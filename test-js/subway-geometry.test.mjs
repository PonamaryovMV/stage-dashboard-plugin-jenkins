import test from 'node:test';
import assert from 'node:assert/strict';
import {
  formatDuration,
  formatDownstreamLabel,
  worstStatus,
  parallelOffsets,
  stageHasIssue,
  isHubExpanded,
  stackTrackOffsets,
  measureStageLayout
} from '../src/main/webapp/js/subway-geometry.js';

test('formatDuration formats sub-second, seconds, and minutes cleanly', () => {
  assert.equal(formatDuration(0), '0.0s');
  assert.equal(formatDuration(500), '0.5s');
  assert.equal(formatDuration(12_000), '12s');
  assert.equal(formatDuration(90_000), '1m 30s');
});

test('formatDownstreamLabel prefers custom buildDisplayName when distinct from #N', () => {
  assert.equal(formatDownstreamLabel({ jobFullName: 'fp/child-app', buildNumber: 7 }), 'child-app #7');
  assert.equal(formatDownstreamLabel({ jobFullName: 'fp/child-app', buildNumber: 7, buildDisplayName: '#7' }), 'child-app #7');
  assert.equal(formatDownstreamLabel({ jobFullName: 'fp/child-app', buildNumber: 7, buildDisplayName: 'v1.2.3-rc1' }), 'child-app v1.2.3-rc1');
  assert.equal(formatDownstreamLabel({ jobFullName: 'fp/child-app', restricted: true }), 'Restricted');
});

test('parallelOffsets and stackTrackOffsets keep single branch inline on yMain (dy = 0)', () => {
  assert.deepEqual(parallelOffsets(1), [0]);
  assert.equal(parallelOffsets(2).length, 2);

  const singleTop = stackTrackOffsets([{ above: 18, below: 18 }], true);
  assert.deepEqual(singleTop.dys, [0]);

  const multiTop = stackTrackOffsets([
    { above: 18, below: 18 },
    { above: 18, below: 18 }
  ], true);
  assert.equal(multiTop.dys.length, 2);
  assert.notEqual(multiTop.dys[0], multiTop.dys[1]);
});

test('worstStatus and stageHasIssue detect nested failures', () => {
  assert.equal(worstStatus([{ status: 'SUCCESS' }, { status: 'UNSTABLE' }, { status: 'SKIPPED' }]), 'UNSTABLE');
  assert.equal(worstStatus([{ status: 'UNSTABLE' }, { status: 'FAILED' }]), 'FAILED');

  assert.equal(stageHasIssue({ status: 'SUCCESS', parallelBranches: [] }), false);
  assert.equal(stageHasIssue({
    status: 'SUCCESS',
    parallelBranches: [{ name: 'b1', stages: [{ name: 's1', status: 'FAILED' }] }]
  }), true);
});

test('isHubExpanded honors override, auto-expand on issue/running, and single top-level downstream', () => {
  const overrides = new Map();
  const cleanStage = { nodeId: 'st-1', status: 'SUCCESS', downstream: [{ jobFullName: 'a/b', status: 'SUCCESS' }] };
  assert.equal(isHubExpanded('run-1', cleanStage, 0, overrides, 'auto', 0), true);
  assert.equal(isHubExpanded('run-1', cleanStage, 0, overrides, 'none', 0), false);
  overrides.set('run-1::st-1', false);
  assert.equal(isHubExpanded('run-1', cleanStage, 0, overrides, 'auto', 0), false);
});

test('measureStageLayout computes positive width for nested parallel + downstream', () => {
  const stage = {
    nodeId: 'st-build',
    name: 'Build',
    status: 'SUCCESS',
    parallelBranches: [
      {
        name: 'img-a',
        stages: [
          { nodeId: 'b-a', name: 'Build: img-a', status: 'SUCCESS' },
          { nodeId: 'sca-a', name: 'SCA: img-a', status: 'FAILED' }
        ]
      },
      {
        name: 'img-b',
        stages: [{ nodeId: 'b-b', name: 'Build: img-b', status: 'SUCCESS' }]
      }
    ]
  };
  const layout = measureStageLayout(stage, 'st-build', { run: { uid: 'r1' }, hubOverrides: new Map(), hubMode: 'auto' }, 0);
  assert.ok(layout.leftPad + layout.rightPad > 120);
  assert.ok(layout.above > 0 && layout.below > 0);
});

test('measureStageLayout reserves extra vertical space above for wrapped multi-line stage names', () => {
  const ctx = { run: { uid: 'r2' }, hubOverrides: new Map(), hubMode: 'auto' };
  const shortLayout = measureStageLayout({ nodeId: 's1', name: 'Build', status: 'SUCCESS' }, 's1', ctx, 1);
  const longLayout = measureStageLayout({ nodeId: 's2', name: 'Deploy Application to Production Cluster', status: 'SUCCESS' }, 's2', ctx, 1);
  assert.ok(longLayout.above > shortLayout.above);
});

test('measureStageLayout reserves extra vertical space below for collapsed hub or leaf errorSummary pill', () => {
  const ctx = { run: { uid: 'r3' }, hubOverrides: new Map(), hubMode: 'none' };
  const okHub = measureStageLayout({
    nodeId: 'h1', name: 'Build', status: 'SUCCESS',
    parallelBranches: [{ name: 'a', stages: [{ nodeId: 'a1', name: 'A', status: 'SUCCESS' }] }]
  }, 'h1', ctx, 1);
  const errHub = measureStageLayout({
    nodeId: 'h2', name: 'Build', status: 'FAILED', errorSummary: 'script returned exit code 1',
    parallelBranches: [{ name: 'a', stages: [{ nodeId: 'a1', name: 'A', status: 'FAILED' }] }]
  }, 'h2', ctx, 1);
  assert.ok(errHub.below >= okHub.below + 24, `expected extra below for reason pill (${errHub.below} vs ${okHub.below})`);
});
