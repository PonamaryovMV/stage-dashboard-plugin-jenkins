import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveAvailableTags } from '../src/main/webapp/js/fleet-dom.js';

test('resolveAvailableTags prefers server availableTags over returned runs', () => {
  const data = {
    availableTags: ['ENV: prod', 'ENV: staging']
  };
  const runs = [{ tags: { ENV: 'staging' } }];
  assert.deepEqual(resolveAvailableTags(data, runs), ['ENV: prod', 'ENV: staging']);
});

test('resolveAvailableTags falls back to extracting sorted tags from runs when availableTags is absent', () => {
  const runs = [
    { tags: { TEAM: 'payments', ENV: 'prod' } },
    { tags: { ENV: 'staging', TEAM: 'payments' } },
    { tags: null },
    {}
  ];
  assert.deepEqual(resolveAvailableTags({}, runs), [
    'ENV: prod',
    'ENV: staging',
    'TEAM: payments'
  ]);
});
