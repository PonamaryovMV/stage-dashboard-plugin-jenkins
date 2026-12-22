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
  measureStageLayout,
  DEFAULT_PARALLEL_COLLAPSE_THRESHOLD,
  buildHubTrackDescriptors,
  parallelGroupKey,
  isParallelGroupExpanded,
  hasWaitBadge,
  waitBadgeLabel,
  waitLeadWidth,
  formatWaitTooltip,
  stageWorkDurationMillis
} from '../src/main/webapp/js/subway-geometry.js';

test('formatDuration formats sub-second, seconds, minutes, hours, and days cleanly', () => {
  assert.equal(formatDuration(0), '0.0s');
  assert.equal(formatDuration(500), '0.5s');
  assert.equal(formatDuration(12_000), '12s');
  assert.equal(formatDuration(90_000), '1m 30s');
  assert.equal(formatDuration(120_000), '2m');
  assert.equal(formatDuration(3_600_000), '1h');
  assert.equal(formatDuration(3_900_000), '1h 05m');
  assert.equal(formatDuration(25 * 3_600_000), '1d 01h');
  assert.equal(formatDuration(26 * 3_600_000), '1d 02h');
  assert.equal(formatDuration(48 * 3_600_000), '2d');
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

test('buildHubTrackDescriptors groups wide parallel blocks above threshold while keeping priority branches visible', () => {
  const mkBranch = (name, status = 'SUCCESS') => ({
    name,
    status,
    durationMillis: 1000,
    stages: [{ nodeId: `n-${name}`, name, status, durationMillis: 1000 }]
  });
  const stage = {
    nodeId: 'p1',
    name: 'Services',
    status: 'FAILED',
    parallelBranches: [
      mkBranch('svc-1', 'SUCCESS'),
      mkBranch('svc-2', 'FAILED'),
      mkBranch('svc-3', 'SUCCESS'),
      mkBranch('svc-4', 'RUNNING'),
      mkBranch('svc-5', 'SUCCESS'),
      mkBranch('svc-6', 'SUCCESS'),
      mkBranch('svc-7', 'UNSTABLE'),
      mkBranch('svc-8', 'SUCCESS')
    ]
  };

  assert.equal(DEFAULT_PARALLEL_COLLAPSE_THRESHOLD, 6);

  // Exactly at threshold (8 <= 8): no grouping
  const atThreshold = buildHubTrackDescriptors({ uid: 'r1' }, stage, 0, { parallelThreshold: 8 });
  assert.equal(atThreshold.length, 8);
  assert.equal(atThreshold.some((t) => t.kind === 'parallel-summary'), false);

  // Above threshold (8 > 6): 3 priority branches + 1 summary for 5 passed branches
  const collapsed = buildHubTrackDescriptors({ uid: 'r1' }, stage, 0, { parallelThreshold: 6 });
  assert.equal(collapsed.length, 4);
  assert.deepEqual(collapsed.slice(0, 3).map((t) => t.label), ['svc-2', 'svc-4', 'svc-7']);
  const summary = collapsed[3];
  assert.equal(summary.kind, 'parallel-summary');
  assert.equal(summary.count, 5);
  assert.equal(summary.expanded, false);
  assert.equal(summary.allSkipped, false);

  // Threshold 0 disables grouping
  const disabled = buildHubTrackDescriptors({ uid: 'r1' }, stage, 0, { parallelThreshold: 0 });
  assert.equal(disabled.length, 8);

  // Only 1 collapsible branch -> do not collapse a single branch into a summary
  const oneCollapsible = {
    nodeId: 'p2',
    name: 'Mostly Failing',
    status: 'FAILED',
    parallelBranches: [
      mkBranch('f1', 'FAILED'),
      mkBranch('f2', 'FAILED'),
      mkBranch('f3', 'FAILED'),
      mkBranch('f4', 'FAILED'),
      mkBranch('f5', 'FAILED'),
      mkBranch('f6', 'FAILED'),
      mkBranch('ok1', 'SUCCESS')
    ]
  };
  const notCollapsed = buildHubTrackDescriptors({ uid: 'r1' }, oneCollapsible, 0, { parallelThreshold: 6 });
  assert.equal(notCollapsed.length, 7);
  assert.equal(notCollapsed.some((t) => t.kind === 'parallel-summary'), false);

  // Expanded via hubOverrides or hubMode === 'all'
  const overrides = new Map([[parallelGroupKey('r1', stage, 0), true]]);
  const expanded = buildHubTrackDescriptors({ uid: 'r1' }, stage, 0, { parallelThreshold: 6, hubOverrides: overrides });
  assert.equal(expanded.length, 9);
  assert.equal(expanded[8].kind, 'parallel-summary');
  assert.equal(expanded[8].expanded, true);
  assert.equal(isParallelGroupExpanded('r1', stage, 0, new Map(), 'all'), true);
});

test('wait badge geometry helpers gate below threshold and compute net work duration (#A87)', () => {
  assert.equal(hasWaitBadge({ pauseMillis: 4999 }), false);
  assert.equal(waitLeadWidth({ pauseMillis: 4999 }), 0);
  assert.equal(hasWaitBadge({ pauseMillis: 5000, waitReason: 'agent' }), true);
  assert.equal(hasWaitBadge({ pauseMillis: 0, waiting: true, waitReason: 'lock' }), true);

  const agentWait = { pauseMillis: 660_000, durationMillis: 730_000, waitReason: 'agent', waitTarget: 'k8s-prod' };
  assert.equal(waitBadgeLabel(agentWait), '⏳ 11m');
  assert.ok(waitLeadWidth(agentWait) >= 76);
  assert.equal(stageWorkDurationMillis(agentWait), 70_000);
  assert.equal(formatWaitTooltip(agentWait, { 'wait.agent': 'Ожидание агента' }), 'Ожидание агента (k8s-prod): 11m');

  const lockWait = { pauseMillis: 360_000, durationMillis: 480_000, waitReason: 'lock', waitTarget: 'prod-stand', waiting: true };
  assert.equal(waitBadgeLabel(lockWait), '🔒 6m…');
  assert.equal(formatWaitTooltip(lockWait), 'Waiting for lock (prod-stand): 6m…');
});
