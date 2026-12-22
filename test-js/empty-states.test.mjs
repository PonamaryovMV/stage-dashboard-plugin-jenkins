import test from 'node:test';
import assert from 'node:assert/strict';
import { installMockDom } from './helpers/mock-dom.mjs';
import { createApp } from '../src/main/webapp/js/fleet-app.js';

function flushMicrotasks() {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

function createFetchMock(routes) {
  const calls = [];
  globalThis.fetch = async (url, init = {}) => {
    const urlStr = String(url);
    calls.push({ url: urlStr, method: init.method || 'GET', headers: init.headers || {}, body: init.body });
    const res = await routes(urlStr, init, calls);
    if (res && res.status >= 400) {
      return { status: res.status, ok: false, statusText: res.statusText || 'Error', json: async () => res.body || {} };
    }
    return {
      status: res && res.status ? res.status : 200,
      ok: true,
      statusText: 'OK',
      json: async () => res || {}
    };
  };
  return calls;
}

test('empty-states (#A89): filtered empty state shows active filters, secondary clear button, and resets hideQueued', async () => {
  const env = installMockDom();
  let app;
  try {
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) return { rev: 1, hasMore: false, hasRunning: false, runs: [], clusters: [] };
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    app.state.status = 'FAILED';
    app.state.q = 'payment-v2';
    app.state.hideQueued = true;
    app.reconciler.reconcileRuns([]);

    assert.equal(app.dom.emptyBox.classList.contains('jfs-hidden'), false);
    assert.ok(app.dom.emptyDesc.textContent.includes('FAILED'));
    assert.ok(app.dom.emptyDesc.textContent.includes('payment-v2'));
    assert.equal(app.dom.resetBtn.classList.contains('jfs-hidden'), false);

    const clearStatusBtn = app.dom.emptyBox.querySelector('[data-empty-action="clear-status"]');
    assert.ok(clearStatusBtn, 'Contextual clear-status button should be rendered');
    clearStatusBtn.click();
    await flushMicrotasks();
    assert.equal(app.state.status, '');
    assert.equal(app.state.q, 'payment-v2');

    // Only hideQueued active -> show-queued exit button
    app.state.q = '';
    app.state.hideQueued = true;
    app.reconciler.reconcileRuns([]);
    const showQueuedBtn = app.dom.emptyBox.querySelector('[data-empty-action="show-queued"]');
    assert.ok(showQueuedBtn, 'Contextual show-queued button should appear when only hideQueued hides runs');
    showQueuedBtn.click();
    await flushMicrotasks();
    assert.equal(app.state.hideQueued, false);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('empty-states (#A89): FAILED=0 shows all-green state and returns to all statuses', async () => {
  const env = installMockDom();
  let app;
  try {
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) return { rev: 2, hasMore: false, hasRunning: false, runs: [], clusters: [] };
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    app.ui.setStatusFilter('FAILED');
    app.reconciler.reconcileRuns([]);

    assert.equal(app.dom.emptyBox.classList.contains('jfs-hidden'), false);
    assert.ok(app.dom.emptyIcon.classList.contains('is-ok'));
    assert.equal(app.dom.resetBtn.classList.contains('jfs-hidden'), true);

    const showAllBtn = app.dom.emptyBox.querySelector('[data-empty-action="clear-status"]');
    assert.ok(showAllBtn, 'Show all statuses button should be rendered');
    showAllBtn.click();
    await flushMicrotasks();
    assert.equal(app.state.status, '');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('empty-states (#A89): job page with no builds shows Start first build (POST with crumb) and Configure link', async () => {
  const env = installMockDom({
    dataset: {
      compact: 'true',
      jobFullName: 'fp/new-app'
    }
  });
  const rootEl = env.document.getElementById('jfs-root');
  rootEl.dataset.jobUrl = 'job/fp/job/new-app/';
  rootEl.dataset.canBuild = 'true';
  rootEl.dataset.jobParameterized = 'false';
  rootEl.dataset.canConfigure = 'true';
  let app;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/crumbIssuer/')) return { crumbRequestField: 'Jenkins-Crumb', crumb: 'crumb-xyz' };
      if (url.includes('/build?delay=0sec')) return { status: 201 };
      if (url.includes('/api/runs')) return { rev: 3, hasMore: false, hasRunning: false, runs: [], clusters: [] };
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.dom.emptyBox.classList.contains('jfs-hidden'), false);
    assert.ok(app.dom.emptyIcon.classList.contains('is-primary'));

    const startBtn = app.dom.emptyBox.querySelector('[data-empty-action="start-build"]');
    assert.ok(startBtn, 'Start first build button should be present when canBuild=true');
    const cfgLink = app.dom.emptyBox.querySelector('a.jfs-btn');
    assert.ok(cfgLink && cfgLink.href.endsWith('/job/fp/job/new-app/configure'));

    startBtn.click();
    await flushMicrotasks();

    const buildCall = calls.find((c) => c.url.includes('/job/fp/job/new-app/build?delay=0sec') && c.method === 'POST');
    assert.ok(buildCall, 'Clicking Start first build must POST /build?delay=0sec');
    assert.equal(buildCall.headers['Jenkins-Crumb'], 'crumb-xyz');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('empty-states (#A89): HTTP 503 with zero cached runs shows empty-card error and retries on click', async () => {
  const env = installMockDom();
  let app;
  let attempt = 0;
  try {
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) {
        attempt += 1;
        if (attempt === 1) return { status: 503, statusText: 'Service Unavailable' };
        return { rev: 4, hasMore: false, hasRunning: false, runs: [], clusters: [] };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.dom.errorBanner.classList.contains('jfs-hidden'), false);
    assert.equal(app.dom.errorBanner.classList.contains('is-empty-card'), true);
    assert.ok(app.dom.errorText.textContent.includes('HTTP 503'));

    app.dom.retryBtn.click();
    await flushMicrotasks();

    assert.equal(attempt, 2);
    assert.equal(app.dom.errorBanner.classList.contains('jfs-hidden'), true);
    assert.equal(app.dom.emptyBox.classList.contains('jfs-hidden'), false);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});
