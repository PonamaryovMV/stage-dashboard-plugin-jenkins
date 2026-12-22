import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { createEvent, installMockDom } from './helpers/mock-dom.mjs';
import { createApp } from '../src/main/webapp/js/fleet-app.js';
import { computeRunSignature } from '../src/main/webapp/js/fleet-dom.js';
import { createLogDrawer } from '../src/main/webapp/js/fleet-log.js';

function flushMicrotasks(ms = 15) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function makeRunningRun(overrides = {}) {
  return {
    uid: 'fp/app#20',
    jobFullName: 'fp/app',
    jobDisplayName: 'fp/app',
    buildNumber: 20,
    buildDisplayName: '#20',
    status: 'RUNNING',
    building: true,
    queued: false,
    durationMillis: 5000,
    startTimeMillis: 1700000000000,
    url: '/job/fp/job/app/20/',
    canAbort: true,
    stages: [
      { nodeId: 'st-run', name: 'Test', status: 'RUNNING', durationMillis: 5000, startTimeMillis: 1700000000000 }
    ],
    ...overrides
  };
}

test('L1 & L2: 304 triggers liveTail with per-node cursors without full=true loop and skips duplicate in-flight', async () => {
  const env = installMockDom();
  let stageLogCalls = 0;
  let resolveSlowFetch = null;
  let abortedCount = 0;
  const requestedUrls = [];

  globalThis.fetch = async (url, init = {}) => {
    const urlStr = String(url);
    if (urlStr.includes('/api/runs')) {
      if (urlStr.includes('sinceRev=10')) {
        return { status: 304, ok: false, statusText: 'Not Modified', json: async () => ({}) };
      }
      return {
        status: 200, ok: true, statusText: 'OK',
        json: async () => ({ rev: 10, hasRunning: true, runs: [makeRunningRun()] })
      };
    }
    if (urlStr.includes('/api/stage-log')) {
      stageLogCalls += 1;
      requestedUrls.push(urlStr);
      if (stageLogCalls === 1) {
        return {
          status: 200, ok: true, statusText: 'OK',
          json: async () => ({
            lines: [],
            segments: [{ stepId: 'step-1', command: 'sh', detail: 'run', status: 'RUNNING', byteLength: 120, lines: ['initial line'] }],
            nextByte: 120,
            truncated: true,
            hasMore: false
          })
        };
      }
      if (stageLogCalls === 2) {
        return {
          status: 200, ok: true, statusText: 'OK',
          json: async () => ({
            lines: [],
            segments: [{ stepId: 'step-1', command: 'sh', detail: 'run', status: 'RUNNING', byteLength: 240, lines: ['full history line'] }],
            nextByte: 240,
            truncated: false,
            hasMore: false
          })
        };
      }
      return await new Promise((resolve, reject) => {
        if (init.signal) {
          init.signal.addEventListener('abort', () => {
            abortedCount += 1;
            const err = new Error('Aborted');
            err.name = 'AbortError';
            reject(err);
          });
        }
        resolveSlowFetch = () => resolve({
          status: 200, ok: true, statusText: 'OK',
          json: async () => ({
            lines: [],
            segments: [{ stepId: 'step-1', status: 'SUCCESS', byteLength: 300, lines: ['tail line'] }],
            nextByte: 300,
            hasMore: false
          })
        });
      });
    }
    return { status: 200, ok: true, statusText: 'OK', json: async () => ({}) };
  };

  let app;
  try {
    app = createApp();
    await flushMicrotasks();

    const card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#20"]');
    const stageNode = card.querySelector('[data-node-id="st-run"]');
    assert.ok(stageNode);
    stageNode.click();
    await flushMicrotasks();

    // Card gets .has-open-log (F3)
    assert.equal(card.classList.contains('has-open-log'), true);

    // Click Full log -> sets fullLoaded = true and sends full=true once
    const fullBtn = card.querySelector('.jfs-log-drawer .jfs-log-controls .jfs-btn');
    const allBtns = Array.from(card.querySelectorAll('.jfs-log-drawer .jfs-btn'));
    const fullLogBtn = allBtns.find((b) => b.textContent.includes('Full log'));
    assert.ok(fullLogBtn);
    fullLogBtn.dispatchEvent(createEvent('click'));
    await flushMicrotasks();
    assert.ok(requestedUrls[1].includes('full=true'));

    // Now poll returns 304 -> L1 triggers liveTail() -> L2 sends cursors=step-1:240:R WITHOUT full=true
    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();
    assert.equal(stageLogCalls, 3);
    assert.equal(requestedUrls[2].includes('full=true'), false, 'liveTail must NOT re-request full=true when fullLoaded');
    assert.ok(requestedUrls[2].includes('cursors=step-1%3A240%3AR') || requestedUrls[2].includes('cursors=step-1:240:R'));

    // While call #3 is still in-flight, another 304 -> liveTail skips duplicate instead of aborting!
    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();
    assert.equal(stageLogCalls, 3, 'in-flight liveTail should not be duplicated');
    assert.equal(abortedCount, 0, 'in-flight liveTail should not be aborted');

    if (resolveSlowFetch) resolveSlowFetch();
    await flushMicrotasks();
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('F2 & F3: running duration excluded from signature, patched in-place, and drawer scrollTop not overwritten', async () => {
  const env = installMockDom();
  let pollCount = 0;

  globalThis.fetch = async (url) => {
    const urlStr = String(url);
    if (urlStr.includes('/api/runs')) {
      pollCount += 1;
      return {
        status: 200, ok: true, statusText: 'OK',
        json: async () => ({
          rev: pollCount,
          hasRunning: true,
          runs: [makeRunningRun({ durationMillis: pollCount * 5000, stages: [{ nodeId: 'st-run', name: 'Test', status: 'RUNNING', durationMillis: pollCount * 5000, startTimeMillis: 1700000000000 }] })]
        })
      };
    }
    return {
      status: 200, ok: true, statusText: 'OK',
      json: async () => ({ lines: [], segments: [{ stepId: 's1', command: 'sh', status: 'RUNNING', byteLength: 10, lines: ['hello'] }], nextByte: 10 })
    };
  };

  let app;
  try {
    const r1 = makeRunningRun({ durationMillis: 5000 });
    const r2 = makeRunningRun({ durationMillis: 10000 });
    assert.equal(computeRunSignature(r1, new Map()), computeRunSignature(r2, new Map()), 'F2: running durationMillis must not change signature');

    app = createApp();
    await flushMicrotasks();

    const card = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#20"]');
    const mainBefore = card.querySelector('.jfs-run-main');
    const stageNode = card.querySelector('[data-node-id="st-run"]');
    assert.ok(stageNode);
    stageNode.click();
    await flushMicrotasks();

    const unified = card.querySelector('.jfs-log-unified');
    unified.scrollHeight = 1000;
    unified.clientHeight = 380;
    unified.scrollTop = 123;
    unified.dispatchEvent(createEvent('scroll'));

    // Next poll updates durationMillis to 10000ms
    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();

    assert.equal(card.querySelector('.jfs-run-main'), mainBefore, 'F2: .jfs-run-main must not be rebuilt when only running duration changes');
    assert.ok(card.querySelector('.jfs-run-dur').textContent.includes('10s'), 'F2: .jfs-run-dur patched in-place');
    assert.equal(unified.scrollTop, 123, 'F3: restoreScrollPositions must not overwrite scrollTop of mounted drawer');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('F1, F4, P1, U1, U3: in-place incremental append, char virtualization, lazy copy, U1 no red flood, Wrap/Expand toggles', async () => {
  const env = installMockDom();
  try {
    const drawer = createLogDrawer({
      runUid: 'fp/app#30',
      stageInfo: { job: 'fp/app', build: '30', nodeId: '10', stageName: 'Test', stageStatus: 'RUNNING' },
      onClose: () => {},
      i18n: { 'log.wrap': 'Wrap', 'log.expand': 'Expand', 'log.collapse': 'Collapse' }
    });
    env.root.append(drawer.el);

    drawer.setData({
      lines: [],
      segments: [
        { stepId: 's1', command: 'sh', detail: 'echo', status: 'RUNNING', byteLength: 20, lines: ['first line'] }
      ],
      nextByte: 20,
      truncated: false
    });

    const unified = drawer.el.querySelector('.jfs-log-unified');
    const firstLineNode = unified.querySelector('.jfs-log-line');
    assert.ok(firstLineNode);

    // Incremental update appends second line and turns s1 -> FAILED without clearing unified
    drawer.setData({
      lines: [],
      segments: [
        { stepId: 's1', command: 'sh', detail: 'echo', status: 'FAILED', byteLength: 45, lines: ['second normal line', 'ERROR: failed here'] }
      ],
      nextByte: 45,
      truncated: false
    }, { incremental: true });

    const allLines = unified.querySelectorAll('.jfs-log-line');
    assert.equal(allLines.length, 3);
    assert.equal(allLines[0], firstLineNode, 'F1: existing line DOM node must be preserved on incremental update');
    assert.equal(unified.querySelector('.jfs-step-dot').dataset.status, 'FAILED');

    // U1: only ERROR line gets .is-err, normal lines in FAILED step do NOT get .is-err
    assert.equal(allLines[0].classList.contains('is-err'), false);
    assert.equal(allLines[1].classList.contains('is-err'), false);
    assert.equal(allLines[2].classList.contains('is-err'), true);

    // U3: Wrap & Expand toggles
    const btns = Array.from(drawer.el.querySelectorAll('.jfs-log-controls .jfs-btn'));
    const wrapBtn = btns.find((b) => b.textContent.includes('Wrap'));
    const expandBtn = btns.find((b) => b.textContent.includes('Expand'));
    assert.ok(wrapBtn && expandBtn);

    wrapBtn.dispatchEvent(createEvent('click'));
    assert.equal(unified.classList.contains('jfs-no-wrap'), true);
    wrapBtn.dispatchEvent(createEvent('click'));
    assert.equal(unified.classList.contains('jfs-no-wrap'), false);

    expandBtn.dispatchEvent(createEvent('click'));
    assert.equal(unified.classList.contains('is-expanded'), true);
    assert.ok(expandBtn.textContent.includes('Collapse'));

    // F4: char-based virtualization (>32KB triggers virtualize even when lines <= 400)
    const longLine = 'x'.repeat(2000);
    drawer.setData({
      lines: [],
      segments: [{ stepId: 's-big', command: 'sh', status: 'SUCCESS', byteLength: 50000, lines: Array.from({ length: 20 }, () => longLine) }],
      nextByte: 50000
    });
    assert.equal(drawer.state.virtualPanes[0].virtualize, true, 'F4: >32KB totalChars enables virtualization');
  } finally {
    env.cleanup();
  }
});

test('U2: noise collapse label does not say download lines in EN or RU', () => {
  const en = fs.readFileSync(path.resolve('src/main/resources/io/jenkins/plugins/fleetstages/Messages.properties'), 'utf8');
  const ru = fs.readFileSync(path.resolve('src/main/resources/io/jenkins/plugins/fleetstages/Messages_ru.properties'), 'utf8');
  assert.doesNotMatch(en, /log\.hiddenNoiseSuffix=download lines/);
  assert.doesNotMatch(ru, /log\.hiddenNoiseSuffix=строк загрузки/);
  assert.match(en, /log\.hiddenNoiseSuffix=progress\/noise lines/);
  assert.match(ru, /log\.hiddenNoiseSuffix=повторяющихся строк/);
});

test('#A91: per-pane virtualization, off-tail incremental append zero-churn, upward wheel pauses autoFollow, and card identity preserved', async () => {
  const env = installMockDom();
  let poll = 0;
  globalThis.fetch = async (url) => {
    const urlStr = String(url);
    if (urlStr.includes('/api/runs')) {
      poll += 1;
      const stages = [
        { nodeId: 'st-run', name: 'Test', status: poll >= 2 ? 'SUCCESS' : 'RUNNING', durationMillis: 5000, startTimeMillis: 1700000000000 }
      ];
      return { status: 200, ok: true, statusText: 'OK', json: async () => ({ rev: poll, hasRunning: poll < 2, runs: [makeRunningRun({ status: poll >= 2 ? 'SUCCESS' : 'RUNNING', building: poll < 2, stages })] }) };
    }
    return { status: 200, ok: true, statusText: 'OK', json: async () => ({ lines: [], segments: [], nextByte: 0 }) };
  };

  let app;
  try {
    const drawer = createLogDrawer({
      runUid: 'fp/app#91',
      stageInfo: { job: 'fp/app', build: '91', nodeId: '10', stageName: 'DAST', stageStatus: 'RUNNING' },
      onClose: () => {}
    });
    env.root.append(drawer.el);

    const smallLines = Array.from({ length: 10 }, (_, i) => `prep line ${i + 1}`);
    const bigLines = Array.from({ length: 500 }, (_, i) => `scan line ${i + 1}`);
    drawer.setData({
      lines: [],
      segments: [
        { stepId: 's-small', command: 'sh', detail: 'prep', status: 'SUCCESS', byteLength: 200, lines: smallLines },
        { stepId: 's-big', command: 'sh', detail: 'scan', status: 'RUNNING', byteLength: 10000, lines: bigLines }
      ],
      nextByte: 10200,
      truncated: false
    });

    assert.equal(drawer.state.virtualPanes.length, 2);
    assert.equal(drawer.state.virtualPanes[0].virtualize, false, 'short companion step must not be virtualized');
    assert.equal(drawer.state.virtualPanes[1].virtualize, true, 'large step must be virtualized');

    // User wheels up -> autoFollow pauses immediately and New lines button appears
    const unified = drawer.el.querySelector('.jfs-log-unified');
    const wheelUp = createEvent('wheel');
    wheelUp.deltaY = -120;
    unified.dispatchEvent(wheelUp);
    assert.equal(drawer.state.autoFollow, false, 'upward wheel must pause autoFollow immediately');
    const newLinesBtn = drawer.el.querySelector('.jfs-new-lines-btn');
    assert.equal(newLinesBtn.classList.contains('jfs-hidden'), false);

    // Scroll to top of big pane so rendered slice is at the head (not tail)
    unified.scrollTop = 0;
    const bigVp = drawer.state.virtualPanes[1];
    bigVp.renderedStart = 0;
    bigVp.renderedEnd = 50;
    bigVp.hasRendered = true;
    const prevFirstRendered = bigVp.sliceEl.children[0];

    // Incremental append at tail (lines 501..505) while scrolled up must only grow bottomSpacer without clearing sliceEl
    drawer.setData({
      lines: [],
      segments: [{ stepId: 's-big', status: 'RUNNING', byteLength: 10500, lines: ['tail 1', 'tail 2', 'tail 3', 'tail 4', 'tail 5'] }],
      nextByte: 10500,
      truncated: false
    }, { incremental: true });

    assert.equal(bigVp.items.length, 505);
    assert.equal(bigVp.needsSliceSync, false, 'off-tail append must not force slice rebuild');
    assert.equal(bigVp.sliceEl.children[0], prevFirstRendered, 'visible slice DOM nodes must be preserved');

    // Card reconciliation preserves existing card element identity even without an open drawer
    app = createApp();
    await flushMicrotasks();
    const cardBefore = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#20"]');
    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();
    const cardAfter = app.dom.runsContainer.querySelector('[data-run-uid="fp/app#20"]');
    assert.equal(cardAfter, cardBefore, 'reconcileRuns must keep existing .jfs-run-card element mounted to preserve contain-intrinsic-size');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});
