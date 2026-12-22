import test from 'node:test';
import assert from 'node:assert/strict';
import { createEvent, installMockDom } from './helpers/mock-dom.mjs';
import { createApp } from '../src/main/webapp/js/fleet-app.js';

function makeRun(overrides = {}) {
  return {
    uid: 'fp/app#10',
    jobFullName: 'fp/app',
    jobDisplayName: 'fp/app',
    buildNumber: 10,
    buildDisplayName: '#10',
    status: 'FAILED',
    building: false,
    queued: false,
    durationMillis: 12000,
    startTimeMillis: 1700000000000,
    url: '/job/fp/job/app/10/',
    tags: { ENV: 'prod', TEAM: 'core' },
    canRebuild: true,
    hasParameters: false,
    stages: [
      { nodeId: 'st-1', name: 'Build', status: 'SUCCESS', durationMillis: 4000, startOffsetMillis: 0 },
      {
        nodeId: 'st-2',
        name: 'Deploy',
        status: 'FAILED',
        durationMillis: 8000,
        startOffsetMillis: 4000,
        downstream: [
          { jobFullName: 'fp/child1', buildNumber: 1, status: 'SUCCESS', durationMillis: 2000, url: '/job/fp/job/child1/1/' },
          { jobFullName: 'fp/child2', buildNumber: 2, status: 'FAILED', durationMillis: 3000, url: '/job/fp/job/child2/2/' }
        ]
      }
    ],
    ...overrides
  };
}

function flushMicrotasks() {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

function createFetchMock(routes) {
  const calls = [];
  globalThis.fetch = async (url, init = {}) => {
    const urlStr = String(url);
    calls.push({ url: urlStr, method: init.method || 'GET', headers: init.headers || {}, body: init.body });
    const res = await routes(urlStr, init, calls);
    if (res && res.status === 304) {
      return { status: 304, ok: false, statusText: 'Not Modified', json: async () => ({}) };
    }
    if (res && res.status >= 400) {
      return { status: res.status, ok: false, statusText: res.statusText || 'Error', json: async () => res.body || {} };
    }
    return {
      status: 200,
      ok: true,
      statusText: 'OK',
      json: async () => res
    };
  };
  return calls;
}

test('fleet-app integration: initial fetch renders run cards, tags, and preserves cards on 304', async () => {
  const env = installMockDom();
  let app;
  try {
    const run1 = makeRun();
    let revCalls = 0;
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [{ id: 'p1', name: 'Prod', pattern: 'fp/.*' }] };
      if (url.includes('/api/runs')) {
        revCalls += 1;
        if (url.includes('sinceRev=7')) return { status: 304 };
        return {
          rev: 7,
          hasMore: false,
          hasRunning: false,
          availableTags: ['ENV: prod', 'TEAM: core'],
          runs: [run1],
          clusters: []
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.state.lastRev, 7);
    assert.equal(app.dom.runsContainer.children.length, 1);
    const card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    assert.ok(card, 'Run card should be rendered in DOM');
    assert.equal(app.dom.presetSelect.options.length, 2, 'Preset option should be populated');
    assert.deepEqual(app.state.tags, ['ENV: prod', 'TEAM: core']);

    await app.poller.fetchRuns({ background: true });
    assert.equal(revCalls, 2);
    assert.ok(calls.some((c) => c.url.includes('sinceRev=7')));
    assert.equal(app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]'), card, '304 must preserve exact DOM card node');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: status pills, tag picker AND/negation, URL sync, and Reset', async () => {
  const env = installMockDom();
  let app;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) {
        return {
          rev: 1,
          hasMore: false,
          hasRunning: false,
          availableTags: ['ENV: prod', 'TEAM: core'],
          runs: [makeRun()],
          clusters: []
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    // Click FAILED status pill
    const failedPill = app.dom.pillButtons.get('FAILED');
    assert.ok(failedPill);
    failedPill.click();
    await flushMicrotasks();

    assert.equal(app.state.status, 'FAILED');
    assert.equal(failedPill.getAttribute('aria-pressed'), 'true');
    assert.ok(env.getCurrentUrl().searchParams.get('status') === 'FAILED', 'URL should sync status=FAILED');
    assert.ok(calls.some((c) => c.url.includes('status=FAILED')));

    // Open tag picker, select first tag, switch to AND, negate second tag
    app.dom.tagTriggerBtn.click();
    assert.equal(app.dom.tagPopover.classList.contains('jfs-hidden'), false);
    const firstCb = app.dom.tagListEl.querySelector('input[data-tag-value="ENV: prod"]');
    assert.ok(firstCb);
    firstCb.checked = true;
    firstCb.dispatchEvent(createEvent('change'));
    await flushMicrotasks();

    app.dom.tagAdvBtn.click();
    app.dom.tagAndBtn.click();
    const negBtn = app.dom.tagListEl.querySelector('[data-tag-neg="TEAM: core"]');
    assert.ok(negBtn);
    negBtn.click();
    await flushMicrotasks();

    assert.deepEqual(app.state.tagTokens, ['ENV: prod', '!TEAM: core']);
    assert.equal(app.state.tagMode, 'and');
    assert.ok(calls.some((c) => c.url.includes('tagMode=and') && decodeURIComponent(c.url).includes('!TEAM')));

    // Reset filters
    app.dom.resetBtn.click();
    await flushMicrotasks();
    assert.equal(app.state.status, '');
    assert.deepEqual(app.state.tagTokens, []);
    assert.equal(env.getCurrentUrl().searchParams.get('status'), null);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: view switch, hub toggle, stage inspector drawer preservation, and Escape close', async () => {
  const env = installMockDom();
  let app;
  try {
    let runRev = 1;
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) {
        return {
          rev: runRev++,
          hasMore: false,
          hasRunning: false,
          runs: [makeRun({ durationMillis: runRev === 2 ? 12000 : 13000 })],
          clusters: []
        };
      }
      if (url.includes('/api/stage-log')) {
        return {
          stageName: 'Build',
          status: 'SUCCESS',
          durationMillis: 4000,
          lines: ['[INFO] compiling...', '[INFO] done'],
          segments: []
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    let card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    // Switch view mode to timeline and back to subway
    const timelineBtn = card.querySelector('[data-view-mode="timeline"]');
    assert.ok(timelineBtn);
    timelineBtn.click();
    assert.equal(app.state.viewModes.get('fp/app#10'), 'timeline');
    card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    assert.ok(card.querySelector('.jfs-timeline-row'), 'Timeline SVG rows should render');

    const subwayBtn = card.querySelector('[data-view-mode="subway"]');
    subwayBtn.click();
    assert.equal(app.state.viewModes.get('fp/app#10'), 'subway');
    card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');

    // Toggle hub expand/collapse
    const hubEl = card.querySelector('[data-hub-id]');
    assert.ok(hubEl);
    const wasExpanded = hubEl.getAttribute('aria-expanded') === 'true';
    hubEl.click();
    assert.equal(app.state.hubOverrides.get(hubEl.dataset.hubId), !wasExpanded);

    // Click stage node to open log drawer
    const stageNode = card.querySelector('[data-stage-node]');
    assert.ok(stageNode);
    stageNode.click();
    await flushMicrotasks();

    const drawerEl = card.querySelector('.jfs-log-drawer');
    assert.ok(drawerEl, 'Log drawer should mount inside run card');
    assert.equal(app.drawers.openDrawers.size, 1);

    // Trigger background refresh with changed duration -> drawer element must remain mounted
    await app.poller.fetchRuns();
    await flushMicrotasks();
    assert.equal(card.querySelector('.jfs-log-drawer'), drawerEl, 'Reconcile must preserve open drawer DOM node');

    // Escape closes the open drawer
    env.document.dispatchEvent(createEvent('keydown', { key: 'Escape', target: env.document.body }));
    assert.equal(app.drawers.openDrawers.size, 0);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: rebuild action sends Jenkins-Crumb and Load More appends runs', async () => {
  const env = installMockDom();
  let app;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/crumbIssuer/api/json')) {
        return { crumbRequestField: 'Jenkins-Crumb', crumb: 'test-crumb-123' };
      }
      if (url.includes('/api/rebuild')) return { ok: true };
      if (url.includes('/api/runs') && url.includes('beforeStartTime=')) {
        return {
          rev: 2,
          hasMore: false,
          hasRunning: false,
          runs: [makeRun({ uid: 'fp/app#9', buildNumber: 9, buildDisplayName: '#9', startTimeMillis: 1699999900000 })]
        };
      }
      if (url.includes('/api/runs')) {
        return {
          rev: 2,
          hasMore: true,
          nextBeforeStartTime: 1700000000000,
          hasRunning: false,
          runs: [makeRun()]
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    // Load More
    assert.equal(app.dom.loadMoreWrap.classList.contains('jfs-hidden'), false);
    app.dom.loadMoreBtn.click();
    await flushMicrotasks();
    assert.equal(app.dom.runsContainer.children.length, 2, 'Load More should append second run card');
    assert.equal(app.dom.loadMoreWrap.classList.contains('jfs-hidden'), true, 'Load More hides when hasMore=false');

    // Rebuild action
    const rebuildBtn = app.dom.runsContainer.querySelector('[data-action="rebuild"]');
    assert.ok(rebuildBtn);
    rebuildBtn.click();
    await flushMicrotasks();

    const postCall = calls.find((c) => c.url.includes('/api/rebuild') && c.method === 'POST');
    assert.ok(postCall, 'POST /api/rebuild should be called');
    assert.equal(postCall.headers['Jenkins-Crumb'], 'test-crumb-123');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: API error shows error banner and Pause toggles live badge', async () => {
  const env = installMockDom();
  let app;
  try {
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) return { status: 500, statusText: 'Internal Server Error' };
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.dom.errorBanner.classList.contains('jfs-hidden'), false, 'Error banner should be visible on HTTP 500');
    assert.ok(app.dom.errorText.textContent.includes('HTTP 500'));

    app.dom.pauseBtn.click();
    assert.equal(app.state.paused, true);
    assert.equal(app.dom.liveText.textContent, 'Paused');
    assert.ok(app.dom.liveBadge.classList.contains('is-paused'));
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: HTTP 403 shows friendly session-expired banner, stops polling, and reloads on button click', async () => {
  const env = installMockDom();
  let app;
  let reloaded = false;
  let phase = 1;
  try {
    env.window.location.reload = () => { reloaded = true; };
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) {
        if (phase === 1) {
          return {
            rev: 1,
            hasMore: false,
            hasRunning: false,
            runs: [makeRun()],
            i18n: {
              'error.sessionExpired': 'Сессия авторизации истекла. Обновите страницу, чтобы продолжить.',
              'btn.reloadPage': 'Обновить страницу',
              'btn.retry': 'Повторить'
            }
          };
        }
        return { status: 403, statusText: 'Forbidden' };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    phase = 2;
    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();

    assert.equal(app.state.authExpired, true);
    assert.equal(app.state.pollTimer, null, 'Polling must pause when session is expired');
    assert.equal(app.dom.errorBanner.classList.contains('jfs-hidden'), false);
    assert.equal(app.dom.errorBanner.classList.contains('is-auth-expired'), true);
    assert.equal(
      app.dom.errorText.textContent,
      'Сессия авторизации истекла. Обновите страницу, чтобы продолжить.'
    );
    const retryLbl = app.dom.retryBtn.querySelector('.jfs-btn-label') || app.dom.retryBtn;
    assert.equal(retryLbl.textContent, 'Обновить страницу');

    app.dom.retryBtn.click();
    assert.equal(reloaded, true, 'Clicking reload button must call window.location.reload()');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: clicking .jfs-parallel-summary toggles wide parallel branches in-place', async () => {
  const env = installMockDom({ dataset: { parallelThreshold: '4' } });
  let app;
  try {
    const branches = Array.from({ length: 6 }, (_, idx) => ({
      name: `svc-${idx + 1}`,
      status: idx === 0 ? 'FAILED' : 'SUCCESS',
      durationMillis: 800,
      stages: [{ nodeId: `b-${idx}`, name: `svc-${idx + 1}`, status: idx === 0 ? 'FAILED' : 'SUCCESS', durationMillis: 800 }]
    }));
    const wideRun = makeRun({
      status: 'FAILED',
      stages: [{
        nodeId: '50',
        name: 'Fanout',
        status: 'FAILED',
        durationMillis: 2000,
        parallelBranches: branches
      }]
    });
    createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/runs')) {
        return { rev: 1, hasMore: false, hasRunning: false, runs: [wideRun], clusters: [] };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.state.parallelThreshold, 4);
    const card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    const summaryEl = card.querySelector('.jfs-parallel-summary');
    assert.ok(summaryEl, 'Wide parallel block should render summary pill');
    assert.equal(summaryEl.getAttribute('aria-expanded'), 'false');
    assert.equal(card.innerHTML.includes('data-stage-name="svc-6"'), false);

    summaryEl.click();
    assert.equal(app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]'), card, 'Card element must stay mounted');
    const expandedSummary = card.querySelector('.jfs-parallel-summary');
    assert.ok(expandedSummary);
    assert.equal(expandedSummary.getAttribute('aria-expanded'), 'true');
    assert.equal(card.innerHTML.includes('data-stage-name="svc-6"'), true);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});
