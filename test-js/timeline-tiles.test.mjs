import test from 'node:test';
import assert from 'node:assert/strict';
import { renderTimelineSvg } from '../src/main/webapp/js/timeline-renderer.js';
import { renderTilesHtml } from '../src/main/webapp/js/tiles-renderer.js';

const safeUrl = (u) => (u && u.startsWith('/') ? u : '');

const sampleRun = {
  uid: 'job#10',
  jobFullName: 'fp/app',
  buildNumber: 10,
  durationMillis: 15_000,
  status: 'FAILED',
  stages: [
    {
      nodeId: 'st-0',
      name: 'Build & <Test>',
      status: 'SUCCESS',
      durationMillis: 5000,
      startOffsetMillis: 0
    },
    {
      nodeId: 'st-1',
      name: 'Deploy',
      status: 'FAILED',
      durationMillis: 5000,
      startOffsetMillis: 5000,
      downstream: [
        { jobFullName: 'fp/child', buildNumber: 4, buildDisplayName: 'rel-4', status: 'FAILED', durationMillis: 4000, url: '/job/fp/job/child/4/' }
      ]
    }
  ]
};

test('renderTimelineSvg renders Gantt bars, downstream displayName, and escapes HTML', () => {
  const svg = renderTimelineSvg(sampleRun, safeUrl);
  assert.ok(svg.includes('<svg'));
  assert.ok(svg.includes('Build &amp; &lt;Test&gt;'));
  assert.ok(svg.includes('child rel-4'));
  assert.ok(svg.includes('jfs-timeline-row'));
});

test('renderTilesHtml renders accessible tile cards and escapes HTML', () => {
  const html = renderTilesHtml(sampleRun, safeUrl);
  assert.ok(html.includes('jfs-tiles-wrap'));
  assert.ok(html.includes('Build &amp; &lt;Test&gt;'));
  assert.ok(html.includes('child rel-4'));
  assert.equal(html.includes('<Test>'), false);
});

test('renderTilesHtml emits data-job/data-build attrs (#A1) and valid Argo CD link (#A2)', () => {
  const runWithArgo = {
    ...sampleRun,
    argoStageName: 'Build & <Test>',
    argoCd: {
      appName: 'orders-app',
      serverUrl: 'https://argocd.example.com',
      syncStatus: 'Synced',
      healthStatus: 'Healthy'
    }
  };
  const html = renderTilesHtml(runWithArgo, safeUrl);
  assert.ok(html.includes('data-stage-node="1" data-job="fp/app" data-build="10" data-node-id="st-0"'));
  assert.ok(html.includes('href="https://argocd.example.com/applications/orders-app"'));
  assert.equal(html.includes('<button[^>]*>[^]*<a class="jfs-tile-argo"'), false);
});

test('renderTimelineSvg and renderTilesHtml display Wait/Lock metadata (#A87)', () => {
  const waitRun = {
    uid: 'fp/app#11',
    jobFullName: 'fp/app',
    buildNumber: 11,
    status: 'SUCCESS',
    startTimeMillis: 1000,
    durationMillis: 180_000,
    stages: [
      {
        nodeId: 'st-w',
        name: 'Deploy',
        status: 'SUCCESS',
        startTimeMillis: 1000,
        durationMillis: 180_000,
        pauseMillis: 120_000,
        waitReason: 'lock',
        waitTarget: 'prod-stand'
      }
    ]
  };
  const timeline = renderTimelineSvg(waitRun, safeUrl);
  assert.ok(timeline.includes('Waiting for lock (prod-stand): 2m'));
  assert.ok(timeline.includes('var(--jfs-warn)'));

  const tiles = renderTilesHtml(waitRun, safeUrl);
  assert.ok(tiles.includes('jfs-tile-wait'));
  assert.ok(tiles.includes('🔒 2m · prod-stand'));
});

test('renderTilesHtml renders ABORTED with neutral grey token and stop-square icon (#A94)', () => {
  const abortedRun = {
    uid: 'fp/app#12',
    jobFullName: 'fp/app',
    buildNumber: 12,
    status: 'ABORTED',
    durationMillis: 9000,
    stages: [
      { nodeId: 'st-a', name: 'Build', status: 'ABORTED', durationMillis: 9000 }
    ]
  };
  const tiles = renderTilesHtml(abortedRun, safeUrl);
  assert.ok(tiles.includes('var(--jfs-aborted)'));
  assert.ok(tiles.includes('<rect x="11" y="11" width="10" height="10" rx="2" fill="var(--jfs-aborted)"/>'));
  assert.equal(tiles.includes('var(--jfs-err)'), false);
});
