import test from 'node:test';
import assert from 'node:assert/strict';
import {
  stripAnsi,
  splitLineTimestamp,
  isErrorOrWarnLine,
  buildDisplayItems,
  computeVirtualWindow,
  computeVariableVirtualWindow,
  countSubstringMatches,
  buildLogPermalink,
  parseLogPermalink,
  mergeIncrementalLogData
} from '../src/main/webapp/js/fleet-log-helpers.js';

test('stripAnsi removes SGR color codes and control characters', () => {
  assert.equal(stripAnsi('\x1b[31mERROR\x1b[0m failed\x1b[2K'), 'ERROR failed');
});

test('splitLineTimestamp parses ISO timestamp and falls back to line index', () => {
  const tsLine = splitLineTimestamp('2026-12-16T01:02:03Z hello', 1);
  assert.match(tsLine.ts, /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}:\d{2}$/);
  assert.equal(tsLine.rest.trim(), 'hello');

  const noTs = splitLineTimestamp('plain log line', 4);
  assert.equal(noTs.ts, '#004');
  assert.equal(noTs.rest, 'plain log line');
});

test('isErrorOrWarnLine detects error/warn patterns without painting all FAILED step lines red (U1)', () => {
  assert.equal(isErrorOrWarnLine('Build succeeded', 'SUCCESS'), false);
  assert.equal(isErrorOrWarnLine('Caused by: NullPointerException', 'SUCCESS'), true);
  assert.equal(isErrorOrWarnLine('anything', 'FAILED'), false);
  assert.equal(isErrorOrWarnLine('ERROR: boom', 'FAILED'), true);
});

test('buildDisplayItems onlyErrors falls back to last 15 lines of FAILED step when no error line matches (U1)', () => {
  const lines = Array.from({ length: 25 }, (_, i) => `step output ${i + 1}`);
  const items = buildDisplayItems(lines, 'FAILED', {
    onlyErrors: true,
    queryLower: '',
    stepKey: 's-fail',
    expandedNoise: new Set()
  });
  const indices = items.filter((x) => x.type === 'line').map((x) => x.index);
  assert.equal(indices.length, 15);
  assert.equal(indices[0], 10);
  assert.equal(indices[14], 24);
});

test('buildDisplayItems filters onlyErrors with +-3 context and collapses repetitive download noise', () => {
  const lines = [
    'line 0',
    'line 1',
    'line 2',
    'line 3',
    'line 4',
    'ERROR boom',
    'line 6',
    'line 7',
    'line 8',
    'line 9',
    'line 10'
  ];
  const errItems = buildDisplayItems(lines, 'SUCCESS', {
    onlyErrors: true,
    queryLower: '',
    stepKey: 's1',
    expandedNoise: new Set()
  });
  const renderedLineIndices = errItems.filter((x) => x.type === 'line').map((x) => x.index);
  assert.deepEqual(renderedLineIndices, [2, 3, 4, 5, 6, 7, 8]);

  const noiseLines = Array.from({ length: 7 }, (_, i) => `Downloading from central: https://repo/item-${i}.jar`);
  const collapsed = buildDisplayItems(noiseLines, 'SUCCESS', {
    onlyErrors: false,
    queryLower: '',
    stepKey: 's2',
    expandedNoise: new Set()
  });
  assert.ok(collapsed.some((x) => x.type === 'noise' && x.count >= 5));
});

test('computeVirtualWindow slices large lists with overscan and spacers', () => {
  const win = computeVirtualWindow(2000, 1800, 360, 18, 10);
  assert.equal(win.startIdx, 90);
  assert.equal(win.endIdx, 130);
  assert.equal(win.topPx, 90 * 18);
  assert.equal(win.bottomPx, (2000 - 130) * 18);

  const empty = computeVirtualWindow(0, 0, 360, 18, 10);
  assert.deepEqual(empty, { startIdx: 0, endIdx: 0, topPx: 0, bottomPx: 0 });

  // #A91 regression: startIdx and topPx must never exceed totalCount when scrolled far past a short pane
  const past = computeVirtualWindow(12, 2500, 380, 18, 25);
  assert.equal(past.startIdx, 0);
  assert.equal(past.endIdx, 12);
  assert.ok(past.topPx <= 12 * 18);
  const farPast = computeVirtualWindow(12, 50000, 380, 18, 0);
  assert.equal(farPast.startIdx, 12);
  assert.equal(farPast.endIdx, 12);
  assert.equal(farPast.topPx, 12 * 18);
  assert.equal(farPast.bottomPx, 0);
});

test('computeVariableVirtualWindow maps variable-height wrapped lines without exceeding totalHeight (#A91)', () => {
  // 10 items: alternating 18px and 72px -> total = 5*18 + 5*72 = 450px
  const offsets = [0];
  for (let i = 0; i < 10; i += 1) offsets.push(offsets[i] + (i % 2 === 0 ? 18 : 72));
  const mid = computeVariableVirtualWindow(offsets, 120, 100, 1);
  assert.equal(mid.visStart, 3); // [90..108]=idx2, [108..180]=idx3 -> contains 120
  assert.equal(mid.startIdx, 2);
  assert.ok(mid.endIdx >= mid.visEnd);
  assert.equal(mid.topPx, offsets[mid.startIdx]);
  assert.equal(mid.bottomPx, 450 - offsets[mid.endIdx]);

  // Completely above viewport: must stay pinned to totalHeight (never runaway)
  const above = computeVariableVirtualWindow(offsets, 99999, 380, 30);
  assert.deepEqual(above, { startIdx: 10, endIdx: 10, visStart: 10, visEnd: 10, topPx: 450, bottomPx: 0 });

  // Completely below viewport: renders empty slice with bottomPx = totalHeight
  const below = computeVariableVirtualWindow(offsets, -600, 380, 30);
  assert.deepEqual(below, { startIdx: 0, endIdx: 0, visStart: 0, visEnd: 0, topPx: 0, bottomPx: 450 });
});

test('countSubstringMatches counts case-insensitive occurrences', () => {
  assert.equal(countSubstringMatches('Error: first error and ERROR', 'error'), 3);
  assert.equal(countSubstringMatches('hello world', ''), 0);
});

test('buildLogPermalink and parseLogPermalink round-trip job, build, nodeId, and line', () => {
  const link = buildLogPermalink('https://ci.example.com/fleet-stages/?status=FAILED', {
    job: 'AC/FP-1/app',
    build: 42,
    nodeId: '15',
    line: 128
  });
  const parsed = parseLogPermalink(new URL(link).search);
  assert.deepEqual(parsed, { job: 'AC/FP-1/app', build: '42', nodeId: '15', line: 128 });
  assert.equal(parseLogPermalink('?status=FAILED'), null);
});

test('mergeIncrementalLogData appends lines/segments and honors reset=true', () => {
  const existing = {
    lines: ['l1'],
    segments: [{ stepId: 's1', status: 'RUNNING', durationMillis: 100, lines: ['l1'] }],
    nextByte: 10,
    hasMore: false,
    reset: false
  };
  const merged = mergeIncrementalLogData(existing, {
    lines: ['l2', 'l3'],
    segments: [
      { stepId: 's1', fullCommand: 'sh mvn test', status: 'SUCCESS', durationMillis: 250, lines: ['l2'] },
      { stepId: 's2', fullCommand: 'echo done', status: 'RUNNING', durationMillis: 10, lines: ['l3'] }
    ],
    nextByte: 30,
    hasMore: false,
    reset: false
  });
  assert.deepEqual(merged.lines, ['l1', 'l2', 'l3']);
  assert.equal(merged.segments.length, 2);
  assert.deepEqual(merged.segments[0].lines, ['l1', 'l2']);
  assert.equal(merged.segments[0].fullCommand, 'sh mvn test');
  assert.equal(merged.segments[1].fullCommand, 'echo done');
  assert.equal(merged.segments[0].status, 'SUCCESS');
  assert.equal(merged.nextByte, 30);

  const resetDelta = { lines: ['fresh'], segments: [], nextByte: 5, reset: true };
  assert.equal(mergeIncrementalLogData(existing, resetDelta), resetDelta);
});

test('mergeIncrementalLogData enforces rolling buffer cap and sets truncated/trimmed (P3)', () => {
  const existing = {
    lines: [],
    segments: [{ stepId: 's1', status: 'RUNNING', lines: ['line-1', 'line-2', 'line-3'] }],
    nextByte: 20,
    hasMore: false,
    reset: false
  };
  const merged = mergeIncrementalLogData(existing, {
    lines: [],
    segments: [{ stepId: 's1', status: 'RUNNING', lines: ['line-4', 'line-5'] }],
    nextByte: 40,
    hasMore: false,
    reset: false
  }, { maxLines: 3, maxBytes: 1024 });
  assert.deepEqual(merged.segments[0].lines, ['line-3', 'line-4', 'line-5']);
  assert.equal(merged.truncated, true);
  assert.equal(merged.trimmed, true);

  // #A91: pauseTrim lifts cap while reading so earlier lines are not deleted under the user
  const kept = mergeIncrementalLogData(existing, {
    lines: [],
    segments: [{ stepId: 's1', status: 'RUNNING', lines: ['line-4', 'line-5'] }],
    nextByte: 40,
    hasMore: false,
    reset: false
  }, { pauseTrim: true });
  assert.equal(kept.trimmed, false);
  assert.equal(kept.segments[0].lines.length, 5);
});
