import test from 'node:test';
import assert from 'node:assert/strict';
import {
  stripAnsi,
  splitLineTimestamp,
  isErrorOrWarnLine,
  buildDisplayItems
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

test('isErrorOrWarnLine detects error/warn patterns and failed segment status', () => {
  assert.equal(isErrorOrWarnLine('Build succeeded', 'SUCCESS'), false);
  assert.equal(isErrorOrWarnLine('Caused by: NullPointerException', 'SUCCESS'), true);
  assert.equal(isErrorOrWarnLine('anything', 'FAILED'), true);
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
