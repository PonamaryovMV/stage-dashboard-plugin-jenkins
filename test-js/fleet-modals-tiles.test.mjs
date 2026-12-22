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
    buildUrl: '/job/fp/job/app/10/',
    tags: { ENV: 'prod', TEAM: 'core' },
    canRebuild: true,
    hasParams: false,
    stages: [
      { nodeId: 'st-1', name: 'Build', status: 'SUCCESS', durationMillis: 4000, startOffsetMillis: 0 },
      {
        nodeId: 'st-2',
        name: 'Deploy',
        status: 'FAILED',
        durationMillis: 8000,
        startOffsetMillis: 4000,
        downstream: [
          { jobFullName: 'fp/child1', buildNumber: 1, status: 'SUCCESS', durationMillis: 2000, url: '/job/fp/job/child1/1/' }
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

test('fleet-app integration: parameterized rebuild modal submits paramsJson, handles empty params, and shows errors', async () => {
  const env = installMockDom();
  let app;
  let paramsMode = 'full';
  let failRebuild = false;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/crumbIssuer/api/json')) {
        return { crumbRequestField: 'Jenkins-Crumb', crumb: 'crumb-rebuild-1' };
      }
      if (url.includes('/api/rebuild-params')) {
        if (paramsMode === 'empty') return { params: [] };
        return {
          params: [
            { name: 'TAG', type: 'string', value: 'v1.0', description: 'Release tag' },
            { name: 'DRY_RUN', type: 'boolean', value: false },
            { name: 'ENV', type: 'choice', choices: ['dev', 'prod'], value: 'dev' },
            { name: 'NOTES', type: 'text', value: 'initial' },
            { name: 'TOKEN', type: 'password', hasPrevious: true }
          ]
        };
      }
      if (url.includes('/api/rebuild')) {
        if (failRebuild) return { status: 500, statusText: 'Internal Server Error' };
        return { ok: true };
      }
      if (url.includes('/api/runs')) {
        return { rev: 1, hasMore: false, hasRunning: false, runs: [makeRun({ hasParams: true })], clusters: [] };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    const rebuildBtn = app.dom.runsContainer.querySelector('[data-action="rebuild"]');
    assert.ok(rebuildBtn);
    assert.equal(rebuildBtn.dataset.hasParams, '1');
    rebuildBtn.click();
    await flushMicrotasks();

    assert.ok(calls.some((c) => c.url.includes('/api/rebuild-params') && c.url.includes('job=fp%2Fapp') && c.url.includes('build=10')));
    const modal = env.document.body.querySelector('.jfs-modal[role="dialog"]');
    assert.ok(modal, 'Rebuild modal should mount');

    const textInputs = modal.querySelectorAll('input.jfs-param-input');
    assert.equal(textInputs.length, 2, 'Should render string and password inputs');
    assert.equal(textInputs[1].type, 'password');
    assert.ok(textInputs[1].placeholder.length > 0, 'Password with hasPrevious should have placeholder');
    textInputs[0].value = 'v2.0';
    textInputs[1].value = 'secret-xyz';

    const checkbox = modal.querySelector('.jfs-param-check input');
    assert.ok(checkbox);
    checkbox.checked = true;

    const select = modal.querySelector('select.jfs-param-input');
    assert.ok(select);
    select.value = 'prod';

    const textarea = modal.querySelector('textarea.jfs-param-textarea');
    assert.ok(textarea);
    textarea.value = 'updated notes';

    const form = modal.querySelector('.jfs-modal-form');
    form.dispatchEvent(createEvent('submit'));
    await flushMicrotasks();

    const postCall = calls.find((c) => c.url.includes('/api/rebuild') && c.method === 'POST');
    assert.ok(postCall, 'POST /api/rebuild should be sent');
    assert.equal(postCall.headers['Jenkins-Crumb'], 'crumb-rebuild-1');
    const bodyParams = new URLSearchParams(String(postCall.body));
    assert.equal(bodyParams.get('job'), 'fp/app');
    assert.equal(bodyParams.get('build'), '10');
    assert.deepEqual(JSON.parse(bodyParams.get('paramsJson')), {
      TAG: 'v2.0',
      DRY_RUN: true,
      ENV: 'prod',
      NOTES: 'updated notes',
      TOKEN: 'secret-xyz'
    });
    assert.equal(env.document.body.querySelector('.jfs-modal-backdrop'), null, 'Modal should close after submit');
    assert.ok(calls.filter((c) => c.url.includes('/api/runs')).length >= 2, 'Runs should refresh after rebuild');

    // Empty params bypasses modal and submits directly
    paramsMode = 'empty';
    rebuildBtn.click();
    await flushMicrotasks();
    assert.equal(env.document.body.querySelector('.jfs-modal-backdrop'), null);
    assert.equal(calls.filter((c) => c.url.includes('/api/rebuild') && c.method === 'POST').length, 2);

    // Failed submit keeps modal open, displays error, re-enables submit, and closes on Escape
    paramsMode = 'full';
    failRebuild = true;
    rebuildBtn.click();
    await flushMicrotasks();
    const errModal = env.document.body.querySelector('.jfs-modal[role="dialog"]');
    assert.ok(errModal);
    const submitBtn = errModal.querySelector('.jfs-modal-foot .jfs-btn.is-active');
    errModal.querySelector('.jfs-modal-form').dispatchEvent(createEvent('submit'));
    await flushMicrotasks();

    const errBox = errModal.querySelector('.jfs-modal-error');
    assert.equal(errBox.classList.contains('jfs-hidden'), false);
    assert.ok(errBox.textContent.includes('500'));
    assert.equal(submitBtn.disabled, false);

    env.document.dispatchEvent(createEvent('keydown', { key: 'Escape' }));
    assert.equal(env.document.body.querySelector('.jfs-modal-backdrop'), null);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: compare modal opens from card button, switches mode, closes on Escape, and reports errors', async () => {
  const env = installMockDom();
  let app;
  let failCompare = false;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/compare')) {
        if (failCompare) return { status: 500, statusText: 'Internal Server Error' };
        if (url.includes('mode=previous')) {
          return { target: { buildNumber: 10, status: 'FAILED', durationMillis: 12000 }, base: null };
        }
        return {
          target: {
            buildNumber: 10,
            status: 'FAILED',
            durationMillis: 12000,
            gitBranch: 'main',
            gitCommitShort: 'def5678',
            testSummary: { total: 20, failed: 2 }
          },
          base: {
            buildNumber: 8,
            status: 'SUCCESS',
            durationMillis: 9000,
            gitBranch: 'main',
            gitCommitShort: 'abc1234',
            testSummary: { total: 20, failed: 0 }
          },
          durationDeltaMillis: 3000,
          commitChanged: true,
          branchChanged: false,
          stages: [
            {
              name: 'Deploy',
              baseStatus: 'SUCCESS',
              baseDurationMillis: 5000,
              targetStatus: 'FAILED',
              targetDurationMillis: 8000,
              durationDeltaMillis: 3000,
              durationDeltaPct: 60,
              changeType: 'REGRESSED',
              targetErrorSummary: 'Exit code 1'
            }
          ]
        };
      }
      if (url.includes('/api/runs')) {
        return {
          rev: 1,
          hasMore: false,
          hasRunning: false,
          runs: [
            makeRun({ uid: 'fp/app#1', buildNumber: 1, buildDisplayName: '#1' }),
            makeRun({ uid: 'fp/app#10', buildNumber: 10, buildDisplayName: '#10' })
          ],
          clusters: []
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    const card1 = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#1"]');
    assert.equal(card1.querySelector('[data-action="compare"]'), null, 'Build #1 must not render compare button');

    const card10 = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    const compareBtn = card10.querySelector('[data-action="compare"]');
    assert.ok(compareBtn, 'Build #10 should render compare button');

    compareBtn.click();
    await flushMicrotasks();

    assert.ok(calls.some((c) => c.url.includes('/api/compare') && c.url.includes('mode=lastSuccess')));
    const modal = env.document.body.querySelector('.jfs-modal.jfs-modal-wide');
    assert.ok(modal, 'Wide compare modal should mount');
    assert.ok(modal.querySelector('.jfs-compare-table'), 'Stage diff table should render');
    assert.ok(modal.textContent.includes('abc1234 → def5678') || modal.textContent.includes('def5678'));
    assert.ok(modal.textContent.includes('0/20 → 2/20'));
    assert.ok(modal.textContent.includes('REGRESSED'));

    const prevBtn = modal.querySelector('[data-compare-mode="previous"]');
    assert.ok(prevBtn);
    prevBtn.click();
    await flushMicrotasks();

    assert.ok(calls.some((c) => c.url.includes('/api/compare') && c.url.includes('mode=previous')));
    assert.ok(modal.querySelector('.jfs-compare-empty'), 'Empty baseline message should render when base is null');

    env.document.dispatchEvent(createEvent('keydown', { key: 'Escape' }));
    assert.equal(env.document.body.querySelector('.jfs-modal-backdrop'), null);

    failCompare = true;
    compareBtn.click();
    await flushMicrotasks();
    assert.equal(app.dom.errorBanner.classList.contains('jfs-hidden'), false, 'Compare error should show error banner');
    assert.ok(app.dom.errorText.textContent.includes('500'));
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: Tiles mode toggle renders tiles, clicking stage tile opens log drawer, and toggling off restores Subway', async () => {
  const env = installMockDom();
  let app;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/api/stage-log')) {
        return {
          stageName: 'Build',
          status: 'SUCCESS',
          durationMillis: 4000,
          lines: ['[INFO] tile log line'],
          segments: []
        };
      }
      if (url.includes('/api/runs')) {
        return { rev: 1, hasMore: false, hasRunning: false, runs: [makeRun()], clusters: [] };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    assert.ok(app.dom.tilesBtn);
    app.dom.tilesBtn.click();
    assert.equal(app.state.tilesMode, true);
    assert.equal(app.dom.tilesBtn.getAttribute('aria-pressed'), 'true');
    assert.equal(env.window.localStorage.getItem('jfs-tiles-mode'), '1');

    const card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    const tilesWrap = card.querySelector('.jfs-tiles-wrap');
    assert.ok(tilesWrap, 'Tiles container should render inside card');

    const tileStage = tilesWrap.querySelector('[data-stage-node]');
    assert.ok(tileStage, 'Stage tile should have data-stage-node');
    tileStage.click();
    await flushMicrotasks();

    assert.ok(card.querySelector('.jfs-log-drawer'), 'Clicking stage tile should open log drawer');
    const logCall = calls.find((c) => c.url.includes('/api/stage-log'));
    assert.ok(logCall);
    assert.ok(logCall.url.includes('job=fp%2Fapp'));
    assert.ok(logCall.url.includes('build=10'));
    assert.ok(logCall.url.includes('nodeId=st-1'));

    app.dom.tilesBtn.click();
    assert.equal(app.state.tilesMode, false);
    assert.equal(card.querySelector('.jfs-tiles-wrap'), null, 'Tiles container should be replaced when toggled off');
    assert.ok(card.querySelector('svg[aria-label="Pipeline stages"]'), 'Subway SVG should render when tiles mode is off');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('fleet-app integration: Bento C live card renders metadata and transitions from RUNNING to ABORTED on Stop', async () => {
  const env = installMockDom();
  let app;
  let aborted = false;
  let rev = 1;
  try {
    const calls = createFetchMock((url) => {
      if (url.includes('/presets')) return { presets: [] };
      if (url.includes('/crumbIssuer/api/json')) {
        return { crumbRequestField: 'Jenkins-Crumb', crumb: 'crumb-abort-1' };
      }
      if (url.includes('/api/abort')) {
        aborted = true;
        return { ok: true };
      }
      if (url.includes('/api/runs')) {
        return {
          rev: rev++,
          hasMore: false,
          hasRunning: !aborted,
          runs: [
            makeRun({
              status: aborted ? 'ABORTED' : 'RUNNING',
              building: !aborted,
              canAbort: !aborted,
              canRebuild: true,
              buildUser: 'Alice',
              nodeName: 'agent-1',
              gitBranch: 'main',
              gitCommitShort: 'abc1234',
              testSummary: { total: 10, failed: 1, skipped: 0 }
            })
          ],
          clusters: []
        };
      }
      return {};
    });

    app = createApp();
    await flushMicrotasks();

    let card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    assert.ok(card.querySelector('.jfs-spine[data-status="RUNNING"]'));
    assert.equal(card.querySelector('.jfs-user-name')?.textContent, 'Alice');
    assert.equal(card.querySelector('.jfs-agent-name')?.textContent, 'agent-1');
    assert.ok(card.querySelector('.jfs-junit-box.is-fail'));

    const abortBtn = card.querySelector('[data-action="abort"]');
    assert.ok(abortBtn, 'RUNNING build should render Stop button');
    abortBtn.click();
    await flushMicrotasks();

    const abortCall = calls.find((c) => c.url.includes('/api/abort') && c.method === 'POST');
    assert.ok(abortCall, 'POST /api/abort should be called');
    assert.equal(abortCall.headers['Jenkins-Crumb'], 'crumb-abort-1');
    const abortBody = new URLSearchParams(String(abortCall.body));
    assert.equal(abortBody.get('job'), 'fp/app');
    assert.equal(abortBody.get('build'), '10');

    card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#10"]');
    assert.ok(card.querySelector('.jfs-spine[data-status="ABORTED"]'), 'Card spine should transition to ABORTED');
    assert.equal(card.querySelector('[data-action="abort"]'), null, 'Stop button should disappear after abort');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});
