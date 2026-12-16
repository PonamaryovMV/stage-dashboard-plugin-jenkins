import test from 'node:test';
import assert from 'node:assert/strict';
import { renderSubwaySvg } from '../src/main/webapp/js/subway-renderer.js';

const safeUrl = (u) => (u && u.startsWith('/') ? u : '');

test('renderSubwaySvg renders Start and End terminal nodes and escapes XSS in stage names', () => {
  const run = {
    uid: 'job#1',
    status: 'SUCCESS',
    stages: [
      { id: 's1', name: '<script>alert(1)</script>', status: 'SUCCESS', durationMillis: 1200 }
    ]
  };
  const svg = renderSubwaySvg(run, new Map(), safeUrl, 'auto');
  assert.ok(svg.includes('<svg'));
  assert.ok(svg.includes('Start'));
  assert.ok(svg.includes('End'));
  assert.equal(svg.includes('<script>alert(1)</script>'), false);
  assert.ok(svg.includes('&lt;script&gt;alert(1)&lt;/script&gt;'));
});

test('renderSubwaySvg prioritizes UNSTABLE yellow trunk color before SKIPPED stage', () => {
  const run = {
    uid: 'job#2',
    status: 'UNSTABLE',
    stages: [
      { id: 's1', name: 'Test', status: 'UNSTABLE', durationMillis: 1000, errorSummary: 'warn' },
      { id: 's2', name: 'Deploy', status: 'SKIPPED', durationMillis: 0 }
    ]
  };
  const svg = renderSubwaySvg(run, new Map(), safeUrl, 'auto');
  assert.ok(svg.includes('var(--jfs-warn)'));
});

test('renderSubwaySvg renders single-branch parallel inline without fork arc', () => {
  const run = {
    uid: 'job#3',
    status: 'SUCCESS',
    stages: [
      {
        id: 'p1',
        name: 'Parallel',
        status: 'SUCCESS',
        parallelBranches: [
          { name: 'only-branch', stages: [{ id: 'c1', name: 'Unit', status: 'SUCCESS', durationMillis: 500 }] }
        ]
      }
    ]
  };
  const svg = renderSubwaySvg(run, new Map(), safeUrl, 'auto');
  assert.ok(svg.includes('Unit'));
  assert.equal(svg.includes('A 22 22'), false);
});
