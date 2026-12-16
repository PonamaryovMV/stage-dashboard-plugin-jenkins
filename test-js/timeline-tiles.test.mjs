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
