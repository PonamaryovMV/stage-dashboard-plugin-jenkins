import test from 'node:test';
import assert from 'node:assert/strict';
import { wrapStageLabel, labelExtraAbove, statusColor, renderStageNode } from '../src/main/webapp/js/icon-pack-c.js';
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

test('wrapStageLabel wraps long stage names into stacked lines and caps at 3 lines', () => {
  assert.deepEqual(wrapStageLabel('Build'), ['Build']);
  assert.deepEqual(wrapStageLabel('Declarative: Checkout SCM'), ['Declarative:', 'Checkout SCM']);
  assert.deepEqual(wrapStageLabel('deploy_production_service_v2'), ['deploy_production_', 'service_v2']);
  const capped = wrapStageLabel('Build, Test, Package and Deploy to Kubernetes Production Cluster');
  assert.equal(capped.length, 3);
  assert.ok(capped[2].endsWith('…'));
  assert.ok(labelExtraAbove('Declarative: Checkout SCM') > 0);
  assert.equal(labelExtraAbove('Build'), 0);
});

test('renderSubwaySvg renders multi-line tspan labels and expands top margin for long stage names', () => {
  const shortSvg = renderSubwaySvg({
    uid: 'job#short',
    status: 'SUCCESS',
    stages: [{ id: 's1', name: 'Build', status: 'SUCCESS', durationMillis: 500 }]
  }, new Map(), safeUrl, 'auto');
  const longSvg = renderSubwaySvg({
    uid: 'job#long',
    status: 'SUCCESS',
    stages: [{ id: 's1', name: 'Build and Push Docker Image to Production Registry', status: 'SUCCESS', durationMillis: 500 }]
  }, new Map(), safeUrl, 'auto');

  assert.equal(shortSvg.includes('<tspan'), false);
  assert.ok(longSvg.includes('<tspan'));
  assert.ok(longSvg.includes('dy="13"'));
  assert.ok(longSvg.includes('data-stage-name="Build and Push Docker Image to Production Registry"'));
  const shortH = Number(shortSvg.match(/height="(\d+)"/)[1]);
  const longH = Number(longSvg.match(/height="(\d+)"/)[1]);
  assert.ok(longH > shortH, `expected taller SVG for wrapped label (${longH} > ${shortH})`);
});

test('renderSubwaySvg splits hub click: circle opens logs (data-stage-node) and +/- pill toggles branches (data-hub-id)', () => {
  const svg = renderSubwaySvg({
    uid: 'job#hub',
    jobFullName: 'AC/app',
    buildNumber: 7,
    status: 'FAILED',
    stages: [{
      nodeId: '18',
      name: 'Build',
      status: 'FAILED',
      durationMillis: 1200,
      parallelBranches: [
        { name: 'api', stages: [{ nodeId: '60', name: 'Build: api', status: 'SUCCESS', durationMillis: 400 }] },
        { name: 'worker', stages: [{ nodeId: '62', name: 'Build: worker', status: 'FAILED', durationMillis: 800 }] }
      ]
    }]
  }, new Map(), safeUrl, 'auto');

  assert.ok(svg.includes('data-stage-node="1" data-job="AC/app" data-build="7" data-node-id="18" data-stage-name="Build"'));
  assert.ok(svg.includes('class="jfs-node-hit jfs-hub-toggle" data-hub-id="job#hub::18"'));
  assert.ok(svg.includes('width="34" height="34" rx="9"'));
});

test('renderSubwaySvg draws opaque color-mix rails by priority, splits chevron colors, and hides dashed yMain near center', () => {
  const svg = renderSubwaySvg({
    uid: 'job#rails',
    status: 'FAILED',
    stages: [
      {
        nodeId: '10',
        name: 'Build SCA SAST',
        status: 'FAILED',
        durationMillis: 7000,
        parallelBranches: [
          { name: 'Build', stages: [{ nodeId: '11', name: 'Build', status: 'FAILED', durationMillis: 3000 }] },
          { name: 'SCA', stages: [{ nodeId: '12', name: 'SCA', status: 'SUCCESS', durationMillis: 1000 }] },
          { name: 'UnitTest', stages: [{ nodeId: '13', name: 'UnitTest', status: 'SUCCESS', durationMillis: 1000 }] },
          { name: 'SAST', stages: [{ nodeId: '14', name: 'SAST', status: 'SUCCESS', durationMillis: 1000 }] },
          { name: 'Secret Scan', stages: [{ nodeId: '15', name: 'Secret Scan', status: 'SUCCESS', durationMillis: 1000 }] }
        ]
      },
      { nodeId: '20', name: 'Deploy', status: 'SKIPPED', durationMillis: 0 }
    ]
  }, new Map(), safeUrl, 'auto');

  const okRail = 'stroke="color-mix(in srgb, var(--jfs-ok) 58%, var(--jfs-card))"';
  const errRail = 'stroke="color-mix(in srgb, var(--jfs-err) 85%, var(--jfs-card))"';
  assert.ok(svg.includes(okRail));
  assert.ok(svg.includes(errRail));
  assert.ok(svg.indexOf(errRail) > svg.indexOf(okRail), 'FAILED rail must render after SUCCESS rail');
  assert.equal(svg.includes('stroke-opacity="0.48"'), false);
  assert.equal(svg.includes('stroke-opacity="0.72"'), false);
  assert.ok(svg.includes('<g stroke="var(--jfs-ok)" stroke-width="1.8"'));
  assert.ok(svg.includes('<g stroke="var(--jfs-err)" stroke-width="1.8"'));
  assert.equal(svg.includes('stroke-dasharray="5 5"'), false);
});

test('renderSubwaySvg omits redundant Declarative parallel branch badges and fits multi-stage parallel badges to text', () => {
  const dedupSvg = renderSubwaySvg({
    uid: 'job#dedup',
    status: 'SUCCESS',
    stages: [{
      nodeId: '10',
      name: 'Build SCA SAST',
      status: 'SUCCESS',
      durationMillis: 2000,
      parallelBranches: [
        { name: 'UnitTest', stages: [{ nodeId: '11', name: 'UnitTest', status: 'SUCCESS', durationMillis: 1000 }] },
        { name: 'SAST', stages: [{ nodeId: '12', name: 'SAST', status: 'SUCCESS', durationMillis: 1000 }] }
      ]
    }]
  }, new Map(), safeUrl, 'auto');

  assert.equal(dedupSvg.includes('parallel branch'), false);
  const dedupW = Number(dedupSvg.match(/viewBox="0 0 (\d+)/)[1]);

  const multiSvg = renderSubwaySvg({
    uid: 'job#multi',
    status: 'SUCCESS',
    stages: [{
      nodeId: '10',
      name: 'Build',
      status: 'SUCCESS',
      durationMillis: 2000,
      parallelBranches: [
        {
          name: 'api',
          stages: [
            { nodeId: '11', name: 'Build: api', status: 'SUCCESS', durationMillis: 500 },
            { nodeId: '12', name: 'SCA: api', status: 'SUCCESS', durationMillis: 500 }
          ]
        },
        {
          name: 'frontend-gateway-service',
          stages: [
            { nodeId: '13', name: 'Build: web', status: 'SUCCESS', durationMillis: 500 },
            { nodeId: '14', name: 'SCA: web', status: 'SUCCESS', durationMillis: 500 }
          ]
        }
      ]
    }]
  }, new Map(), safeUrl, 'auto');

  assert.ok(multiSvg.includes('parallel branch'));
  assert.ok(multiSvg.includes('width="56" height="24" rx="6"'), 'short thread badge should fit own text');
  assert.ok(multiSvg.includes('width="174" height="24" rx="6"'), 'long thread badge should fit own text');
  assert.ok(dedupW < 500, `expected compact width without duplicate badges (got ${dedupW})`);
});

test('renderSubwaySvg spaces adjacent stages with errorSummary so reason pills never overlap horizontally', () => {
  const svg = renderSubwaySvg({
    uid: 'job#pills',
    status: 'FAILED',
    stages: [{
      nodeId: '10',
      name: 'Run Pipe2',
      status: 'FAILED',
      durationMillis: 5000,
      downstream: [{
        jobFullName: 'fleet-demo/demo-logs-and-errors',
        buildNumber: 2,
        status: 'FAILED',
        durationMillis: 4000,
        stages: [
          { nodeId: '11', name: 'Build & Prep', status: 'SUCCESS', durationMillis: 2000 },
          { nodeId: '12', name: 'Warn & Unstable', status: 'UNSTABLE', durationMillis: 1000, errorSummary: 'script returned exit code 1' },
          { nodeId: '13', name: 'Deploy & Fail', status: 'FAILED', durationMillis: 800, errorSummary: 'script returned exit code 2' }
        ]
      }]
    }]
  }, new Map(), safeUrl, 'auto');

  const pillRects = [...svg.matchAll(/<rect x="([\d.]+)" y="[\d.]+" width="([\d.]+)" height="17" rx="8\.5"/g)]
    .map((m) => ({ x: Number(m[1]), w: Number(m[2]) }));
  assert.equal(pillRects.length, 2);
  assert.ok(pillRects[0].x + pillRects[0].w + 4 <= pillRects[1].x,
    `expected gap between reason pills: [${pillRects[0].x}..${pillRects[0].x + pillRects[0].w}] vs ${pillRects[1].x}`);
});

test('renderSubwaySvg collapses wide parallel blocks into compact summary pill and expands on override', () => {
  const mkBranch = (name, status = 'SUCCESS') => ({
    name,
    status,
    durationMillis: 900,
    stages: [{ nodeId: `n-${name}`, name, status, durationMillis: 900 }]
  });
  const run = {
    uid: 'job#wide',
    status: 'FAILED',
    stages: [{
      nodeId: '20',
      name: 'Microservices',
      status: 'FAILED',
      durationMillis: 5000,
      parallelBranches: [
        mkBranch('svc-auth', 'SUCCESS'),
        mkBranch('svc-billing', 'FAILED'),
        mkBranch('svc-catalog', 'SUCCESS'),
        mkBranch('svc-cart', 'SUCCESS'),
        mkBranch('svc-orders', 'RUNNING'),
        mkBranch('svc-search', 'SUCCESS'),
        mkBranch('svc-notify', 'SUCCESS'),
        mkBranch('svc-audit', 'SUCCESS'),
        mkBranch('svc-gateway', 'SUCCESS')
      ]
    }]
  };

  const collapsedSvg = renderSubwaySvg(run, new Map(), safeUrl, 'auto', {
    'parallel.passedBranches': 'успешных веток',
    'parallel.hideBranches': 'Скрыть'
  }, { parallelThreshold: 6 });

  assert.ok(collapsedSvg.includes('jfs-parallel-summary'));
  assert.ok(collapsedSvg.includes('+7 успешных веток ▾'));
  assert.ok(collapsedSvg.includes('svc-billing'));
  assert.ok(collapsedSvg.includes('svc-orders'));
  assert.equal(collapsedSvg.includes('data-stage-name="svc-gateway"'), false);
  assert.ok(collapsedSvg.includes('aria-expanded="false"'));

  const overrides = new Map([['job#wide::20::pgroup', true]]);
  const expandedSvg = renderSubwaySvg(run, overrides, safeUrl, 'auto', {
    'parallel.passedBranches': 'успешных веток',
    'parallel.hideBranches': 'Скрыть'
  }, { parallelThreshold: 6 });

  assert.ok(expandedSvg.includes('Скрыть 7 успешных веток ▴'));
  assert.ok(expandedSvg.includes('data-stage-name="svc-gateway"'));
  assert.ok(expandedSvg.includes('aria-expanded="true"'));

  const collapsedH = Number(collapsedSvg.match(/height="(\d+)"/)[1]);
  const expandedH = Number(expandedSvg.match(/height="(\d+)"/)[1]);
  assert.ok(collapsedH < expandedH, `expected collapsed SVG (${collapsedH}) shorter than expanded (${expandedH})`);

  // All-SUCCESS collapse renders single inline summary pill (dy = 0)
  const allOkRun = {
    uid: 'job#allok',
    status: 'SUCCESS',
    stages: [{
      nodeId: '21',
      name: 'AllOk',
      status: 'SUCCESS',
      durationMillis: 2000,
      parallelBranches: Array.from({ length: 8 }, (_, idx) => mkBranch(`ok-${idx}`, 'SUCCESS'))
    }]
  };
  const allOkSvg = renderSubwaySvg(allOkRun, new Map(), safeUrl, 'auto', {}, { parallelThreshold: 6 });
  assert.ok(allOkSvg.includes('+8 passed branches ▾'));
});

test('renderSubwaySvg renders Wait/Lock badges and net work duration for stages above threshold (#A87)', () => {
  const run = {
    uid: 'job#wait',
    status: 'RUNNING',
    stages: [
      { nodeId: '1', name: 'Checkout', status: 'SUCCESS', durationMillis: 15_000, pauseMillis: 2_000, waitReason: 'agent' },
      { nodeId: '2', name: 'Build', status: 'SUCCESS', durationMillis: 730_000, pauseMillis: 660_000, waitReason: 'agent', waitTarget: 'k8s-prod' },
      { nodeId: '3', name: 'Deploy', status: 'RUNNING', durationMillis: 360_000, pauseMillis: 360_000, waitReason: 'lock', waitTarget: 'prod-stand', waiting: true }
    ]
  };
  const svg = renderSubwaySvg(run, new Map(), safeUrl, 'auto');
  assert.ok(svg.includes('jfs-wait-badge'));
  assert.ok(svg.includes('⏳ 11m'));
  assert.ok(svg.includes('k8s-prod'));
  assert.ok(svg.includes('1m 10s'));
  assert.ok(svg.includes('🔒 6m…'));
  assert.ok(svg.includes('prod-stand'));
  assert.ok(svg.includes('jfs-wait-rail-active'));
  assert.equal(svg.includes('⏳ 2s'), false);
});

test('ABORTED uses neutral grey token, stop-square badge, and switches rail from green to grey at cancellation (#A94)', () => {
  assert.equal(statusColor('ABORTED'), 'var(--jfs-aborted)');

  const nodeSvg = renderStageNode({
    x: 40, y: 40, r: 11.5, status: 'ABORTED', iconHint: 'build', name: 'esiadapter', durationText: '8s'
  });
  assert.ok(nodeSvg.includes('var(--jfs-aborted)'));
  assert.ok(nodeSvg.includes('width="3.8" height="3.8" rx="0.7" fill="#fff"'));
  assert.equal(nodeSvg.includes('var(--jfs-err)'), false);

  const trunkSvg = renderSubwaySvg({
    uid: 'job#abort-trunk',
    status: 'ABORTED',
    stages: [
      { nodeId: '1', name: 'Checkout', status: 'SUCCESS', durationMillis: 1000 },
      { nodeId: '2', name: 'Build', status: 'ABORTED', durationMillis: 8000 },
      { nodeId: '3', name: 'Deploy', status: 'SKIPPED', durationMillis: 0 }
    ]
  }, new Map(), safeUrl, 'auto');
  assert.ok(trunkSvg.includes('stroke="var(--jfs-aborted)"'));
  assert.equal(trunkSvg.includes('var(--jfs-err)'), false);

  const nestedSvg = renderSubwaySvg({
    uid: 'job#abort-nested',
    status: 'ABORTED',
    stages: [{
      nodeId: '1',
      name: 'BuildAndDeploy',
      status: 'ABORTED',
      durationMillis: 26_000,
      downstream: [{
        jobFullName: 'fleet/child',
        buildNumber: 9,
        status: 'ABORTED',
        durationMillis: 25_000,
        stages: [
          { nodeId: 'c1', name: 'Output Parameters', status: 'SUCCESS', durationMillis: 300 },
          { nodeId: 'c2', name: 'Checkout Project', status: 'SUCCESS', durationMillis: 2000 },
          {
            nodeId: 'c3',
            name: 'Build',
            status: 'ABORTED',
            durationMillis: 8000,
            parallelBranches: [
              { name: 'esiadapter', stages: [{ nodeId: 'p1', name: 'esiadapter', status: 'ABORTED', durationMillis: 8000 }] }
            ]
          },
          { nodeId: 'c4', name: 'Update Vars', status: 'SKIPPED', durationMillis: 0 },
          { nodeId: 'c5', name: 'Deploy', status: 'SKIPPED', durationMillis: 0 }
        ]
      }]
    }]
  }, new Map(), safeUrl, 'auto');

  const okRail = 'stroke="color-mix(in srgb, var(--jfs-ok) 58%, var(--jfs-card))"';
  const abortedRail = 'stroke="color-mix(in srgb, var(--jfs-aborted) 68%, var(--jfs-card))"';
  assert.ok(nestedSvg.includes(okRail), 'prefix stages before abort must have green rail');
  assert.ok(nestedSvg.includes(abortedRail), 'stages from abort onward must have grey rail');
  assert.equal(nestedSvg.includes('var(--jfs-err)'), false, 'ABORTED graph must not use red error token');
});
