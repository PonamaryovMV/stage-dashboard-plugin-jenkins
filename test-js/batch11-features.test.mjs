import assert from 'node:assert/strict';
import test from 'node:test';

import { buildRunCardElement, computeRunSignature } from '../src/main/webapp/js/fleet-dom.js';
import { compareBadgeClass, formatSignedDelta, openCompareModal } from '../src/main/webapp/js/fleet-compare-modal.js';
import { renderSubwaySvg } from '../src/main/webapp/js/subway-renderer.js';
import { renderTilesHtml } from '../src/main/webapp/js/tiles-renderer.js';
import { buildGanttRows, renderTimelineSvg } from '../src/main/webapp/js/timeline-renderer.js';
import { createApp } from '../src/main/webapp/js/fleet-app.js';
import { createEvent, installMockDom } from './helpers/mock-dom.mjs';

function flushMicrotasks() {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

test('#A46: buildGanttRows uses real startTimeMillis with gaps and falls back when absent', () => {
  const base = 1_700_000_000_000;
  const runWithTimestamps = {
    uid: 'svc#10',
    jobFullName: 'demo/svc',
    buildNumber: 10,
    startTimeMillis: base,
    durationMillis: 45_000,
    stages: [
      { nodeId: '1', name: 'Build', status: 'SUCCESS', startTimeMillis: base + 1000, durationMillis: 5000 },
      {
        nodeId: '2',
        name: 'Test',
        status: 'SUCCESS',
        startTimeMillis: base + 20_000,
        durationMillis: 25_000,
        downstream: [
          {
            jobFullName: 'demo/e2e',
            displayName: 'e2e',
            buildNumber: 7,
            status: 'SUCCESS',
            startTimeMillis: base + 25_000,
            durationMillis: 15_000
          }
        ]
      }
    ]
  };

  const { rows, totalMs } = buildGanttRows(runWithTimestamps, (u) => u);
  assert.equal(rows[0].startMs, 1000);
  assert.equal(rows[0].durMs, 5000);
  assert.equal(rows[1].startMs, 20_000);
  assert.equal(rows[2].startMs, 25_000);
  assert.equal(totalMs, 45_000);

  const legacyRun = {
    uid: 'svc#9',
    durationMillis: 12_000,
    stages: [
      { nodeId: '1', name: 'A', status: 'SUCCESS', durationMillis: 4000 },
      { nodeId: '2', name: 'B', status: 'SUCCESS', durationMillis: 6000 }
    ]
  };
  const legacy = buildGanttRows(legacyRun, (u) => u);
  assert.equal(legacy.rows[0].startMs, 0);
  assert.equal(legacy.rows[1].startMs, 4000);
  const svg = renderTimelineSvg(runWithTimestamps, (u) => u);
  assert.match(svg, /Build/);
  assert.match(svg, /e2e/);
});

test('#A52: buildRunCardElement renders JUnit test badges and computeRunSignature tracks testSummary', () => {
  const dom = installMockDom();
  try {
    const okRun = {
      uid: 'svc#12',
      app: 'svc',
      jobFullName: 'demo/svc',
      buildNumber: 12,
      buildUrl: '/job/demo/job/svc/12/',
      status: 'SUCCESS',
      durationMillis: 5000,
      testSummary: { total: 142, failed: 0, skipped: 2, passed: 140 },
      stages: []
    };
    const failRun = {
      ...okRun,
      uid: 'svc#13',
      buildNumber: 13,
      status: 'UNSTABLE',
      testSummary: { total: 142, failed: 3, skipped: 1, passed: 138 }
    };

    const sig1 = computeRunSignature(okRun, new Map());
    const sig2 = computeRunSignature({ ...okRun, testSummary: { total: 142, failed: 1, skipped: 2 } }, new Map());
    assert.notEqual(sig1, sig2);

    const okCard = buildRunCardElement(okRun, new Map(), '', 'auto', 'subway', {
      'tests.label': 'Тесты', 'tests.passed': 'пройдено', 'tests.failed': 'упало', 'tests.skipped': 'пропущено'
    });
    const okBadge = okCard.querySelector('.jfs-test-badge');
    assert.ok(okBadge);
    assert.equal(okBadge.classList.contains('is-ok'), true);
    assert.equal(okBadge.textContent, '✓ 142');
    assert.equal(okBadge.href, '/job/demo/job/svc/12/testReport/');
    assert.match(okBadge.dataset.tip, /Тесты: 140 пройдено, 0 упало, 2 пропущено/);

    const failCard = buildRunCardElement(failRun, new Map(), '');
    const failBadge = failCard.querySelector('.jfs-test-badge');
    assert.ok(failBadge);
    assert.equal(failBadge.classList.contains('is-fail'), true);
    assert.equal(failBadge.textContent, '✕ 3 / 142');
  } finally {
    dom.cleanup();
  }
});

test('#A73: Subway and Tiles render ? help icon for stage.description and clicking opens popover without opening log', async () => {
  const run = {
    uid: 'demo/app#21',
    app: 'app',
    jobFullName: 'demo/app',
    buildNumber: 21,
    status: 'SUCCESS',
    durationMillis: 5000,
    stages: [
      {
        nodeId: 'n1',
        name: 'Canary Gate',
        status: 'SUCCESS',
        durationMillis: 3000,
        description: 'Checks canary error rate before full rollout'
      },
      {
        nodeId: 'n2',
        name: 'Cleanup',
        status: 'SUCCESS',
        durationMillis: 1000
      }
    ]
  };

  const subway = renderSubwaySvg(run, new Map(), (u) => u);
  assert.match(subway, /data-stage-help="1"/);
  assert.match(subway, /Checks canary error rate before full rollout/);
  assert.equal((subway.match(/data-stage-help="1"/g) || []).length, 1);

  const tiles = renderTilesHtml(run, (u) => u);
  assert.match(tiles, /class="jfs-tile-help"/);
  assert.match(tiles, /data-stage-help="1"/);

  const dom = installMockDom();
  const prevFetch = globalThis.fetch;
  globalThis.fetch = async () => ({
    ok: true,
    status: 200,
    json: async () => ({ rev: 1, runs: [run], clusters: [], i18n: {} })
  });
  try {
    const app = createApp({ root: dom.root });
    await flushMicrotasks();

    const helpBtn = dom.root.querySelector('[data-stage-help="1"]');
    assert.ok(helpBtn, 'expected ? icon in rendered graph');
    helpBtn.click();

    const pop = dom.document.getElementById('jfs-stage-desc-popover');
    assert.ok(pop, 'expected stage description popover to open');
    assert.match(pop.textContent, /Canary Gate/);
    assert.match(pop.textContent, /Checks canary error rate before full rollout/);
    assert.equal(app.drawers.openDrawers.size, 0, 'clicking ? must not open stage log drawer');

    dom.document.dispatchEvent(createEvent('keydown', { key: 'Escape' }));
    assert.equal(dom.document.getElementById('jfs-stage-desc-popover'), null);
    app.destroy();
  } finally {
    globalThis.fetch = prevFetch;
    dom.cleanup();
  }
});

test('#A50: Compare modal loads lastSuccess and switches to previous build, showing diffs and closing on Escape', async () => {
  assert.equal(formatSignedDelta(0), '0s');
  assert.equal(formatSignedDelta(5000), '+5s');
  assert.equal(formatSignedDelta(-3000), '−3s');
  assert.equal(compareBadgeClass('REGRESSED'), 'is-bad');
  assert.equal(compareBadgeClass('FIXED'), 'is-good');

  const requestedUrls = [];
  const dom = installMockDom();
  const prevFetch = globalThis.fetch;
  globalThis.fetch = async (url) => {
    requestedUrls.push(String(url));
    const isPrev = String(url).includes('mode=previous');
    return {
      ok: true,
      status: 200,
      json: async () => ({
        mode: isPrev ? 'previous' : 'lastSuccess',
        target: { buildNumber: 15, status: 'FAILED', durationMillis: 20_000, gitBranch: 'main', gitCommitShort: 'bbb2222' },
        base: { buildNumber: isPrev ? 14 : 12, status: 'SUCCESS', durationMillis: 10_000, gitBranch: 'main', gitCommitShort: 'aaa1111' },
        durationDeltaMillis: 10_000,
        commitChanged: true,
        branchChanged: false,
        stages: [
          {
            name: 'Build',
            baseStatus: 'SUCCESS',
            targetStatus: 'SUCCESS',
            baseDurationMillis: 4000,
            targetDurationMillis: 10_000,
            durationDeltaMillis: 6000,
            durationDeltaPct: 150,
            changeType: 'SLOWER'
          },
          {
            name: 'Deploy',
            baseStatus: 'SUCCESS',
            targetStatus: 'FAILED',
            baseDurationMillis: 6000,
            targetDurationMillis: 10_000,
            durationDeltaMillis: 4000,
            durationDeltaPct: 67,
            changeType: 'REGRESSED',
            targetErrorSummary: 'Helm timeout'
          }
        ]
      })
    };
  };
  try {
    await openCompareModal({
      compareEndpoint: 'http://jenkins.local/job/demo/fleet-stages/api/compare',
      job: 'demo/svc',
      build: 15,
      i18n: {}
    });

    assert.equal(requestedUrls.length, 1);
    assert.match(requestedUrls[0], /mode=lastSuccess/);
    const modal = dom.root.querySelector('.jfs-modal-wide');
    assert.ok(modal);
    assert.match(modal.textContent, /#12/);
    assert.match(modal.textContent, /#15/);
    assert.match(modal.textContent, /Git changed/);
    assert.match(modal.textContent, /Helm timeout/);

    const prevBtn = modal.querySelector('[data-compare-mode="previous"]');
    prevBtn.click();
    await flushMicrotasks();
    assert.equal(requestedUrls.length, 2);
    assert.match(requestedUrls[1], /mode=previous/);
    assert.match(modal.textContent, /#14/);

    dom.document.dispatchEvent(createEvent('keydown', { key: 'Escape' }));
    assert.equal(dom.root.querySelector('.jfs-modal-wide'), null);
  } finally {
    globalThis.fetch = prevFetch;
    dom.cleanup();
  }
});
