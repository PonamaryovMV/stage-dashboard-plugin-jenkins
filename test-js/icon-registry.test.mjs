import test from 'node:test';
import assert from 'node:assert/strict';
import { ICON_REGISTRY, ALLOWED_HINTS, renderRegistryGlyph } from '../src/main/webapp/js/icon-registry.js';

test('ICON_REGISTRY exposes all expected core icons and renders valid SVG groups', () => {
  assert.ok(Object.keys(ICON_REGISTRY).length >= 60);
  for (const key of ['sast', 'dast', 'sca', 'argo', 'kubernetes', 'deploy', 'build', 'default']) {
    assert.equal(ALLOWED_HINTS.has(key), true, `Missing icon key ${key}`);
  }
  const g = renderRegistryGlyph('argo', 50, 50, 18, '#fff');
  assert.ok(g.startsWith('<g transform='));
  assert.ok(g.includes('stroke="#fff"'));

  const fallback = renderRegistryGlyph('non-existent-icon', 10, 10, 11.5, '#000');
  assert.ok(fallback.includes(ICON_REGISTRY.default));
});
