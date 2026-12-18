import test from 'node:test';
import assert from 'node:assert/strict';

import { createApp } from '../src/main/webapp/js/fleet-app.js';
import { computeTooltipPosition, findNextGraphNode, openRebuildModal, syncSubwayRovingTabindex } from '../src/main/webapp/js/fleet-actions.js';
import { renderClusterBanner } from '../src/main/webapp/js/fleet-dom.js';
import { createLogDrawer } from '../src/main/webapp/js/fleet-log.js';
import { installMockDom } from './helpers/mock-dom.mjs';

function flush() {
  return new Promise((resolve) => setTimeout(resolve, 15));
}

function mockFetch(handler) {
  globalThis.fetch = async (url, init = {}) => {
    const res = await handler(String(url), init);
    return { status: 200, ok: true, statusText: 'OK', json: async () => res };
  };
}

function keyEvt(key, extra = {}) {
  return {
    type: 'keydown',
    key,
    shiftKey: false,
    defaultPrevented: false,
    preventDefault() { this.defaultPrevented = true; },
    stopPropagation() {},
    ...extra
  };
}

function makeParallelRun() {
  return {
    uid: 'fp/app-1#42',
    jobFullName: 'fp/app-1',
    app: 'app-1',
    buildNumber: 42,
    status: 'FAILED',
    building: false,
    durationMillis: 9000,
    canRebuild: true,
    hasParams: true,
    stages: [
      { nodeId: '10', name: 'Checkout', status: 'SUCCESS', durationMillis: 1000, iconHint: 'git' },
      {
        nodeId: '20',
        name: 'Tests',
        status: 'FAILED',
        durationMillis: 5000,
        parallelBranches: [
          { name: 'Unit', status: 'SUCCESS', stages: [{ nodeId: '21', name: 'Unit', status: 'SUCCESS', durationMillis: 2000 }] },
          { name: 'Int', status: 'FAILED', stages: [{ nodeId: '22', name: 'Int', status: 'FAILED', durationMillis: 3000 }] }
        ]
      },
      { nodeId: '30', name: 'Deploy', status: 'SKIPPED', durationMillis: 0 }
    ]
  };
}

test('#A44: i18n localizes shell, cluster banner, live badge, empty state, and log drawer', async () => {
  const ruDict = {
    'status.all': 'Все',
    'btn.pause': 'Пауза',
    'btn.resume': 'Возобновить',
    'btn.tvMode': 'ТВ-режим',
    'btn.exitTv': 'Выйти из ТВ',
    'btn.retry': 'Повторить',
    'btn.resetFilters': 'Сбросить фильтры',
    'presets.save': '+ Сохранить',
    'presets.delete': 'Удалить',
    'search.placeholder': 'Поиск по АПП...',
    'live.paused': 'Пауза',
    'live.idle': 'Опрос 15с',
    'empty.noRuns': 'Запусков нет.',
    'cluster.title': 'Массовые сбои',
    'cluster.hint': 'Клик для фильтра',
    'cluster.affectedApps': 'Затронутые АПП',
    'cluster.appsUnit': 'АПП',
    'log.copyLog': 'Скопировать лог',
    'log.download': '.log',
    'log.downloadTip': 'Скачать сырой лог'
  };
  const env = installMockDom();
  let app;
  try {
    mockFetch((url) => {
      if (url.includes('/presets')) return { presets: [] };
      return { runs: [], hasRunning: false, rev: 1, i18n: ruDict, clusters: [] };
    });
    app = createApp();
    await flush();

    assert.equal(app.dom.searchInput.placeholder, 'Поиск по АПП...');
    assert.equal(app.dom.presetSaveOpenBtn.querySelector('.jfs-btn-label').textContent, '+ Сохранить');
    assert.equal(app.dom.retryBtn.querySelector('.jfs-btn-label').textContent, 'Повторить');
    assert.equal(app.dom.liveText.textContent, 'Опрос 15с');
    assert.equal(app.dom.emptyText.textContent, 'Запусков нет.');

    app.dom.tvBtn.click();
    assert.equal(app.dom.tvBtn.querySelector('.jfs-btn-label').textContent, 'Выйти из ТВ');
    env.document.dispatchEvent(keyEvt('Escape'));
    assert.equal(app.dom.tvBtn.querySelector('.jfs-btn-label').textContent, 'ТВ-режим');

    renderClusterBanner(app.dom.clusterBanner, [{ stageName: 'Deploy', normalizedError: 'timeout', count: 3, apps: ['a', 'b'] }], '', ruDict);
    assert.ok(app.dom.clusterBanner.textContent.includes('Массовые сбои (1)'));
    assert.ok(app.dom.clusterBanner.textContent.includes('3 АПП'));

    const drawer = createLogDrawer({
      runUid: 'u1',
      stageInfo: { job: 'j', build: '1', nodeId: 'n1', stageName: 'Build', stageStatus: 'SUCCESS' },
      onClose: () => {},
      onRequestFull: () => {},
      onDownloadRaw: () => {},
      i18n: ruDict
    });
    assert.ok(drawer.el.textContent.includes('Скопировать лог'));
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('#A60: Rebuild modal traps Tab focus and restores focus on Escape', async () => {
  const env = installMockDom();
  try {
    mockFetch((url) => {
      if (url.includes('rebuild-params')) {
        return {
          params: [
            { name: 'ENV', type: 'string', value: 'stage' },
            { name: 'DRY_RUN', type: 'boolean', value: false }
          ]
        };
      }
      return { ok: true };
    });

    const triggerBtn = env.document.createElement('button');
    env.root.append(triggerBtn);
    triggerBtn.focus();
    assert.equal(env.document.activeElement, triggerBtn);

    await openRebuildModal({
      paramsEndpoint: 'https://ci.example.com/api/rebuild-params',
      rebuildEndpoint: 'https://ci.example.com/api/rebuild',
      job: 'fp/app-1',
      build: '42',
      rootUrl: '',
      i18n: { 'rebuild.title': 'Rebuild', 'rebuild.submit': 'Go', 'rebuild.cancel': 'Cancel' }
    });

    const modal = env.root.querySelector('.jfs-modal');
    assert.ok(modal, 'modal should be mounted');
    const firstInput = modal.querySelector('input.jfs-param-input');
    const submitBtn = modal.querySelector('.jfs-modal-foot button.is-active');
    const closeBtn = modal.querySelector('.jfs-modal-head button');
    assert.equal(env.document.activeElement, firstInput, 'first param input receives focus');

    // Tab on last focusable wraps to first (closeBtn)
    submitBtn.focus();
    env.document.dispatchEvent(keyEvt('Tab', { shiftKey: false }));
    assert.equal(env.document.activeElement, closeBtn);

    // Shift+Tab on first focusable wraps to last (submitBtn)
    env.document.dispatchEvent(keyEvt('Tab', { shiftKey: true }));
    assert.equal(env.document.activeElement, submitBtn);

    // Escape closes modal and restores focus to triggerBtn
    env.document.dispatchEvent(keyEvt('Escape'));
    assert.equal(env.root.querySelector('.jfs-modal'), null);
    assert.equal(env.document.activeElement, triggerBtn);
  } finally {
    env.cleanup();
  }
});

test('#A60: Tag popover traps Tab focus and restores focus to trigger on Escape', async () => {
  const env = installMockDom();
  let app;
  try {
    mockFetch((url) => {
      if (url.includes('/presets')) return { presets: [] };
      return { runs: [], availableTags: ['env: prod'], hasRunning: false, rev: 1 };
    });
    app = createApp();
    await flush();

    app.dom.tagTriggerBtn.click();
    assert.equal(app.dom.tagPopover.classList.contains('jfs-hidden'), false);
    app.dom.tagClearBtn.focus();
    app.dom.tagPopover.dispatchEvent(keyEvt('Tab', { shiftKey: false, target: app.dom.tagClearBtn }));
    assert.equal(env.document.activeElement, app.dom.tagSimpleBtn, 'Tab at end of popover wraps to first focusable');

    env.document.dispatchEvent(keyEvt('Escape'));
    assert.equal(app.dom.tagPopover.classList.contains('jfs-hidden'), true);
    assert.equal(env.document.activeElement, app.dom.tagTriggerBtn, 'Escape restores focus to tag trigger button');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('#A61: Subway graph initializes roving tabindex and supports 2D arrow navigation', async () => {
  const env = installMockDom();
  let app;
  try {
    mockFetch((url) => {
      if (url.includes('/presets')) return { presets: [] };
      return { runs: [makeParallelRun()], hasRunning: false, rev: 1 };
    });
    app = createApp();
    await flush();

    const svg = app.dom.runsContainer.querySelector('.jfs-graph-wrap svg');
    const nodes = Array.from(svg.querySelectorAll('.jfs-node-hit'));
    assert.ok(nodes.length >= 4, `expected >=4 nodes, got ${nodes.length}`);

    const tabZeros = nodes.filter((n) => n.getAttribute('tabindex') === '0');
    assert.equal(tabZeros.length, 1, 'exactly one node per Subway SVG should have tabindex=0');
    assert.equal(tabZeros[0], nodes[0]);

    // Move right from Checkout to Tests hub via ArrowRight on runsContainer
    nodes[0].focus();
    app.dom.runsContainer.dispatchEvent(keyEvt('ArrowRight', { target: nodes[0] }));
    const focused1 = env.document.activeElement;
    assert.notEqual(focused1, nodes[0]);
    assert.equal(focused1.getAttribute('tabindex'), '0');
    assert.equal(nodes[0].getAttribute('tabindex'), '-1');

    // Pure 2D check: ArrowDown from upper parallel branch reaches lower parallel branch
    const upper = { dataset: { gx: '260', gy: '50' } };
    const lower = { dataset: { gx: '260', gy: '120' } };
    const left = { dataset: { gx: '120', gy: '85' } };
    const right = { dataset: { gx: '400', gy: '85' } };
    const all = [left, upper, lower, right];
    assert.equal(findNextGraphNode(all, upper, 'ArrowDown'), lower);
    assert.equal(findNextGraphNode(all, lower, 'ArrowUp'), upper);
    assert.equal(findNextGraphNode(all, left, 'ArrowRight'), upper);
    assert.equal(findNextGraphNode(all, right, 'ArrowLeft'), upper);
    assert.equal(findNextGraphNode(all, right, 'Home'), left);
    assert.equal(findNextGraphNode(all, left, 'End'), right);

    syncSubwayRovingTabindex(svg, nodes[nodes.length - 1]);
    assert.equal(nodes[nodes.length - 1].getAttribute('tabindex'), '0');
    assert.equal(nodes[0].getAttribute('tabindex'), '-1');
  } finally {
    if (app) app.destroy();
    env.cleanup();
  }
});

test('#A63: computeTooltipPosition flips at right and top viewport edges without clipping', () => {
  // Normal pointer position: right & above cursor
  const normal = computeTooltipPosition({
    anchorX: 300, anchorY: 300, tipWidth: 180, tipHeight: 32, viewportWidth: 1000, viewportHeight: 800
  });
  assert.equal(normal.left, 312);
  assert.equal(normal.top, 256);

  // Near right edge: flips to left of cursor
  const nearRight = computeTooltipPosition({
    anchorX: 950, anchorY: 300, tipWidth: 200, tipHeight: 32, viewportWidth: 1000, viewportHeight: 800
  });
  assert.equal(nearRight.left, 738);
  assert.ok(nearRight.left + 200 <= 992, 'tooltip must not clip right edge');

  // Near top edge: flips below cursor so it does not overlap cursor
  const nearTop = computeTooltipPosition({
    anchorX: 300, anchorY: 16, tipWidth: 180, tipHeight: 32, viewportWidth: 1000, viewportHeight: 800
  });
  assert.equal(nearTop.top, 32);
  assert.ok(nearTop.top > 16, 'tooltip must flip below cursor near top edge');

  // Keyboard focus near top edge: flips below anchorRect
  const focusTop = computeTooltipPosition({
    anchorRect: { left: 900, top: 10, bottom: 34 }, tipWidth: 200, tipHeight: 32, viewportWidth: 1000, viewportHeight: 800
  });
  assert.equal(focusTop.top, 42);
  assert.equal(focusTop.left, 792);
});
