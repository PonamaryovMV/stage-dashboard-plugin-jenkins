import test from 'node:test';
import assert from 'node:assert/strict';
import { installMockDom } from './helpers/mock-dom.mjs';
import { collectActiveWaits, renderWaitBanner } from '../src/main/webapp/js/fleet-wait-banner.js';
import { renderSubwaySvg } from '../src/main/webapp/js/subway-renderer.js';
import { renderTilesHtml } from '../src/main/webapp/js/tiles-renderer.js';
import { renderTimelineSvg } from '../src/main/webapp/js/timeline-renderer.js';
import { createApp } from '../src/main/webapp/js/fleet-app.js';

function flushMicrotasks() {
  return new Promise((resolve) => setTimeout(resolve, 10));
}

test('collectActiveWaits and renderWaitBanner handle multiple executor labels, filtering, and collapse', () => {
  const env = installMockDom();
  try {
    const now = Date.now();
    const runs = [
      {
        uid: 'fp/billing#418',
        app: 'billing-core',
        buildNumber: 418,
        status: 'RUNNING',
        building: true,
        waiting: true,
        waitReason: 'agent',
        waitTarget: 'linux',
        waitMessage: 'Waiting for next available executor on ‘linux’',
        waitPauseMillis: 140000,
        waitSinceMillis: now - 140000,
        stages: []
      },
      {
        uid: 'fp/deploy#112',
        app: 'ingress-deployer',
        buildNumber: 112,
        status: 'RUNNING',
        building: true,
        stages: [
          { nodeId: '1', name: 'Checkout', status: 'SUCCESS', durationMillis: 5000 },
          {
            nodeId: '2',
            name: 'Deploy',
            status: 'RUNNING',
            durationMillis: 90000,
            pauseMillis: 85000,
            waitSinceMillis: now - 85000,
            waitReason: 'agent',
            waitTarget: 'k8s',
            waiting: true
          }
        ]
      }
    ];

    const waits = collectActiveWaits(runs);
    assert.equal(waits.length, 2);
    assert.equal(waits[0].target, 'linux');
    assert.equal(waits[1].target, 'k8s');

    const banner = document.createElement('div');
    const state = { waitFilterLabel: '', waitTableOpen: true, i18n: {} };
    let jumpedUid = null;
    renderWaitBanner(banner, runs, state, { onJumpCard: (uid) => { jumpedUid = uid; } });

    assert.equal(banner.classList.contains('jfs-hidden'), false);
    assert.equal(banner.querySelectorAll('tbody tr').length, 2);
    const k8sChip = banner.querySelector('[data-wait-label="k8s"]');
    assert.ok(k8sChip);
    k8sChip.click();
    assert.equal(state.waitFilterLabel, 'k8s');
    assert.equal(banner.querySelectorAll('tbody tr').length, 1);

    const jumpBtn = banner.querySelector('[data-jump-uid="fp/deploy#112"]');
    assert.ok(jumpBtn);
    jumpBtn.click();
    assert.equal(jumpedUid, 'fp/deploy#112');

    // Empty waits hides the banner completely
    renderWaitBanner(banner, [], state);
    assert.equal(banner.classList.contains('jfs-hidden'), true);
  } finally {
    env.cleanup();
  }
});

test('Subway, Tiles, and Timeline render pre-stage executor wait and post-wait historical lead', () => {
  const preWaitRun = {
    uid: 'fp/billing#1',
    buildUrl: '/job/fp/job/billing/1/',
    status: 'RUNNING',
    building: true,
    waiting: true,
    waitReason: 'agent',
    waitTarget: 'linux',
    waitMessage: 'Waiting for next available executor on ‘linux’',
    waitPauseMillis: 75000,
    waitSinceMillis: Date.now() - 75000,
    stages: []
  };

  const subway = renderSubwaySvg(preWaitRun, new Map(), (u) => u, 'auto', {});
  assert.match(subway, /jfs-wait-empty-rail/);
  assert.match(subway, /linux/);
  assert.match(subway, /Waiting for next available executor/);

  const tiles = renderTilesHtml(preWaitRun, (u) => u);
  assert.match(tiles, /jfs-tile-wait/);
  assert.match(tiles, /linux/);

  const timeline = renderTimelineSvg(preWaitRun, (u) => u);
  assert.match(timeline, /pipeline agent · linux/);

  // Once stages start after >= 5s wait, Subway renders static lead badge before stages[0]
  const startedRun = {
    ...preWaitRun,
    waiting: false,
    stages: [{ nodeId: '10', name: 'Build', status: 'RUNNING', durationMillis: 3000 }]
  };
  const startedSvg = renderSubwaySvg(startedRun, new Map(), (u) => u, 'auto', {});
  assert.match(startedSvg, /jfs-wait-badge/);
  assert.doesNotMatch(startedSvg, /jfs-wait-empty-rail/);
});

test('fleet-app integration: wait banner renders active executor waits and hides when resolved', async () => {
  const env = installMockDom();
  let app;
  try {
    let pollStep = 0;
    globalThis.fetch = async (url) => {
      const s = String(url);
      if (s.includes('/presets')) return { status: 200, ok: true, statusText: 'OK', json: async () => ({ presets: [] }) };
      pollStep += 1;
      const waiting = pollStep === 1;
      return {
        status: 200,
        ok: true,
        statusText: 'OK',
        json: async () => ({
          rev: pollStep,
          hasMore: false,
          hasRunning: true,
          availableTags: [],
          clusters: [],
          runs: [
            {
              uid: 'fp/app#1',
              app: 'app',
              jobFullName: 'fp/app',
              buildNumber: 1,
              status: 'RUNNING',
              building: true,
              queued: false,
              durationMillis: 12000,
              startTimeMillis: Date.now() - 12000,
              waiting,
              waitReason: 'agent',
              waitTarget: 'linux',
              waitMessage: 'Waiting for next available executor on ‘linux’',
              waitPauseMillis: 12000,
              waitSinceMillis: waiting ? Date.now() - 12000 : 0,
              stages: waiting ? [] : [{ nodeId: '1', name: 'Build', status: 'RUNNING', durationMillis: 1000 }]
            }
          ]
        })
      };
    };

    app = createApp();
    await flushMicrotasks();

    assert.equal(app.dom.waitBanner.classList.contains('jfs-hidden'), false);
    assert.equal(app.dom.waitBanner.querySelectorAll('tbody tr').length, 1);
    assert.ok(app.dom.runsContainer.querySelector('.jfs-wait-empty-rail'));

    await app.poller.fetchRuns({ background: true });
    await flushMicrotasks();

    assert.equal(app.dom.waitBanner.classList.contains('jfs-hidden'), true);
    assert.equal(app.dom.runsContainer.querySelector('.jfs-wait-empty-rail'), null);
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});
