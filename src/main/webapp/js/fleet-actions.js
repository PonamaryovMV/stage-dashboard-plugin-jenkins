/**
 * Zoom, drag-to-pan, and CSRF-protected Jenkins POST action helpers
 * for Fleet Stages (FR-18, FR-20).
 */

import { el } from './fleet-log-helpers.js';
import { createLogDrawer } from './fleet-log.js';
import { openRebuildModal as openRebuildModalImpl } from './fleet-rebuild-modal.js';
import { normalizeStatus } from './icon-pack-c.js';
import { formatDuration } from './subway-renderer.js';

export const ZOOM_STEPS = [0.6, 0.75, 0.9, 1, 1.15, 1.35, 1.6];

export function nextZoomStep(current, delta) {
  const num = typeof current === 'number' ? current : 1;
  let closestIdx = 3;
  let bestDiff = Infinity;
  ZOOM_STEPS.forEach((v, i) => {
    const d = Math.abs(v - num);
    if (d < bestDiff) { bestDiff = d; closestIdx = i; }
  });
  const nextIdx = Math.max(0, Math.min(ZOOM_STEPS.length - 1, closestIdx + delta));
  return ZOOM_STEPS[nextIdx];
}

export function applyZoom(runsContainer, zoomMode, tilesMode = false) {
  const wraps = runsContainer.querySelectorAll('.jfs-graph-wrap');
  const svgUpdates = [];
  const tileUpdates = [];
  for (const wrap of wraps) {
    const tilesWrap = wrap.querySelector('.jfs-tiles-wrap');
    if (tilesMode && tilesWrap) {
      const isFit = zoomMode === 'fit';
      const scale = isFit ? 1 : (Number(zoomMode) || 1);
      tileUpdates.push({ tilesWrap, scale, isFit });
      continue;
    }
    const svg = wrap.querySelector('svg');
    if (!svg) continue;
    let natW = Number(svg.dataset.naturalW);
    let natH = Number(svg.dataset.naturalH);
    if (!natW || !natH) {
      natW = Number(svg.getAttribute('width')) || 480;
      natH = Number(svg.getAttribute('height')) || 124;
      svg.dataset.naturalW = String(natW);
      svg.dataset.naturalH = String(natH);
    }
    const scale = zoomMode === 'fit'
      ? Math.min(1, Math.max(0.35, (wrap.clientWidth - 4) / natW))
      : Number(zoomMode) || 1;
    svgUpdates.push({ svg, w: Math.round(natW * scale), h: Math.round(natH * scale) });
  }
  for (const u of svgUpdates) {
    u.svg.style.width = `${u.w}px`;
    u.svg.style.height = `${u.h}px`;
  }
  for (const t of tileUpdates) {
    t.tilesWrap.style.setProperty('--jfs-tile-scale', String(t.scale));
    t.tilesWrap.classList.toggle('is-fit', t.isFit);
  }
}

export function attachPanHandlers(runsContainer) {
  let panState = null;

  runsContainer.addEventListener('mousedown', (e) => {
    if (e.button !== 0) return;
    if (e.target.closest('[data-stage-help], [data-hub-id], [data-stage-node]')) {
      // Prevent Chromium from focusing SVG <g tabindex="0"> on mouse click,
      // which otherwise snaps .jfs-graph-wrap scrollLeft back to 0.
      e.preventDefault();
      return;
    }
    if (e.target.closest('a, button')) return;
    const wrap = e.target.closest('.jfs-graph-wrap');
    if (!wrap || wrap.scrollWidth <= wrap.clientWidth) return;
    panState = { wrap, startX: e.clientX, startScroll: wrap.scrollLeft };
    wrap.classList.add('is-panning');
    e.preventDefault();
  });

  window.addEventListener('mousemove', (e) => {
    if (!panState) return;
    panState.wrap.scrollLeft = panState.startScroll - (e.clientX - panState.startX);
  });

  window.addEventListener('mouseup', () => {
    if (!panState) return;
    panState.wrap.classList.remove('is-panning');
    panState = null;
  });
}

export async function getJenkinsCrumb(rootUrl) {
  if (window.crumb && window.crumb.fieldName && window.crumb.value) {
    return { field: window.crumb.fieldName, value: window.crumb.value };
  }
  const base = String(rootUrl || '').trim().replace(/\/+$/, '');
  const crumbUrl = `${base}/crumbIssuer/api/json`;
  try {
    const resp = await fetch(crumbUrl, { method: 'GET', credentials: 'same-origin' });
    if (!resp.ok) return null;
    const data = await resp.json();
    if (data && data.crumbRequestField && data.crumb) {
      return { field: data.crumbRequestField, value: data.crumb };
    }
  } catch (_) {
    // Ignore when CSRF protection is disabled
  }
  return null;
}

export async function postRunAction(endpointUrl, params, rootUrl) {
  const headers = { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8', Accept: 'application/json' };
  const crumb = await getJenkinsCrumb(rootUrl);
  if (crumb) headers[crumb.field] = crumb.value;

  const body = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') body.set(k, String(v));
  }

  const resp = await fetch(endpointUrl, {
    method: 'POST',
    headers,
    body: body.toString(),
    credentials: 'same-origin'
  });
  if (!resp.ok) {
    throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
  }
  return resp.json().catch(() => ({ ok: true }));
}

export function computeTooltipPosition({
  anchorX, anchorY, anchorRect = null,
  tipWidth = 200, tipHeight = 32,
  viewportWidth = 1024, viewportHeight = 768,
  margin = 8, offset = 12
}) {
  const maxLeft = Math.max(margin, viewportWidth - tipWidth - margin);
  const maxTop = Math.max(margin, viewportHeight - tipHeight - margin);
  let left;
  let top;
  if (typeof anchorX === 'number' && typeof anchorY === 'number') {
    left = anchorX + offset;
    if (left + tipWidth > viewportWidth - margin) {
      left = anchorX - tipWidth - offset;
    }
    top = anchorY - tipHeight - offset;
    if (top < margin) {
      top = anchorY + offset + 4;
    }
  } else if (anchorRect) {
    left = anchorRect.left;
    top = anchorRect.top - tipHeight - 8;
    if (top < margin) {
      top = anchorRect.bottom + 8;
    }
  } else {
    left = margin;
    top = margin;
  }
  return {
    left: Math.round(Math.min(maxLeft, Math.max(margin, left))),
    top: Math.round(Math.min(maxTop, Math.max(margin, top)))
  };
}

export function attachTooltipHandlers(root, tipEl) {
  function position(target, clientX, clientY) {
    const tipRect = typeof tipEl.getBoundingClientRect === 'function' ? tipEl.getBoundingClientRect() : null;
    const tipWidth = (tipRect && tipRect.width) || tipEl.offsetWidth || 200;
    const tipHeight = (tipRect && tipRect.height) || tipEl.offsetHeight || 32;
    const anchorRect = typeof clientX === 'number' ? null : target.getBoundingClientRect();
    const pos = computeTooltipPosition({
      anchorX: clientX,
      anchorY: clientY,
      anchorRect,
      tipWidth,
      tipHeight,
      viewportWidth: window.innerWidth || 1024,
      viewportHeight: window.innerHeight || 768
    });
    tipEl.style.left = `${pos.left}px`;
    tipEl.style.top = `${pos.top}px`;
  }

  function show(target, clientX, clientY) {
    const text = target.getAttribute('data-tip');
    if (!text) return;
    tipEl.textContent = text;
    tipEl.classList.remove('jfs-hidden');
    position(target, clientX, clientY);
  }

  root.addEventListener('mouseover', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t, e.clientX, e.clientY); });
  root.addEventListener('mousemove', (e) => {
    if (!tipEl.classList.contains('jfs-hidden')) {
      position(e.target, e.clientX, e.clientY);
    }
  });
  root.addEventListener('mouseout', (e) => { if (e.target.closest('[data-tip]')) tipEl.classList.add('jfs-hidden'); });
  root.addEventListener('focusin', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t); });
  root.addEventListener('focusout', () => tipEl.classList.add('jfs-hidden'));
}

function nodeCoords(el) {
  const gx = Number(el.dataset && el.dataset.gx);
  const gy = Number(el.dataset && el.dataset.gy);
  if (Number.isFinite(gx) && Number.isFinite(gy)) return { x: gx, y: gy };
  const rect = typeof el.getBoundingClientRect === 'function' ? el.getBoundingClientRect() : { left: 0, top: 0, width: 0, height: 0 };
  return { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 };
}

export function syncSubwayRovingTabindex(container, preferredNode = null) {
  if (!container) return;
  const svgs = container.tagName === 'SVG'
    ? [container]
    : Array.from(container.querySelectorAll('svg'));
  for (const svg of svgs) {
    const nodes = Array.from(svg.querySelectorAll('.jfs-node-hit'));
    if (nodes.length === 0) continue;
    const active = (preferredNode && nodes.includes(preferredNode))
      ? preferredNode
      : (nodes.find((n) => n.getAttribute('tabindex') === '0') || nodes[0]);
    for (const n of nodes) {
      n.setAttribute('tabindex', n === active ? '0' : '-1');
    }
  }
}

export function findNextGraphNode(nodes, current, key) {
  if (!Array.isArray(nodes) || nodes.length === 0 || !current) return null;
  const pts = nodes.map((el) => ({ el, ...nodeCoords(el) }));
  if (key === 'Home') {
    return pts.reduce((best, p) => (p.x < best.x || (p.x === best.x && p.y < best.y) ? p : best), pts[0]).el;
  }
  if (key === 'End') {
    return pts.reduce((best, p) => (p.x > best.x || (p.x === best.x && p.y > best.y) ? p : best), pts[0]).el;
  }
  const cur = pts.find((p) => p.el === current);
  if (!cur) return null;

  let candidates;
  let scoreFn;
  if (key === 'ArrowRight') {
    candidates = pts.filter((p) => p.el !== current && p.x > cur.x + 1);
    scoreFn = (p) => Math.abs(p.y - cur.y) * 3 + (p.x - cur.x);
  } else if (key === 'ArrowLeft') {
    candidates = pts.filter((p) => p.el !== current && p.x < cur.x - 1);
    scoreFn = (p) => Math.abs(p.y - cur.y) * 3 + (cur.x - p.x);
  } else if (key === 'ArrowDown') {
    candidates = pts.filter((p) => p.el !== current && p.y > cur.y + 1);
    scoreFn = (p) => Math.abs(p.x - cur.x) * 3 + (p.y - cur.y);
  } else if (key === 'ArrowUp') {
    candidates = pts.filter((p) => p.el !== current && p.y < cur.y - 1);
    scoreFn = (p) => Math.abs(p.x - cur.x) * 3 + (cur.y - p.y);
  } else {
    return null;
  }
  if (candidates.length === 0) return null;
  let best = candidates[0];
  let bestScore = scoreFn(best);
  for (let i = 1; i < candidates.length; i += 1) {
    const s = scoreFn(candidates[i]);
    if (s < bestScore) {
      best = candidates[i];
      bestScore = s;
    }
  }
  return best.el;
}

const VALID_STATUSES = new Set(['', 'RUNNING', 'FAILED', 'UNSTABLE', 'SUCCESS']);

export function clampRunLimit(val) {
  const n = Math.floor(Number(val));
  if (!Number.isFinite(n) || n < 1) return null;
  return Math.max(1, Math.min(100, n));
}

export function readUrlFilters() {
  const p = new URLSearchParams(window.location.search);
  const st = (p.get('status') || '').toUpperCase();
  const rawTag = p.get('tag') || '';
  const tagTokens = rawTag ? rawTag.split(',').map((s) => s.trim()).filter(Boolean) : [];
  const tagMode = (p.get('tagMode') || '').toLowerCase() === 'and' ? 'and' : 'or';
  const mine = p.get('mine') === '1' || p.get('mine') === 'true';
  const latestPerJob = p.get('latest') === '1' || p.get('latest') === 'true';
  const hideQueued = p.has('hideQueued') ? (p.get('hideQueued') === '1' || p.get('hideQueued') === 'true') : null;
  return {
    tagTokens,
    tagMode,
    mine,
    latestPerJob,
    hideQueued,
    status: VALID_STATUSES.has(st) ? st : '',
    q: p.get('q') || '',
    limit: clampRunLimit(p.get('limit'))
  };
}

export function writeUrlFilters({ tagTokens = [], tagMode = 'or', mine = false, latestPerJob = false, hideQueued = false, status, q, limit, defaultLimit = 5 }) {
  if (!window.history || !window.history.replaceState) return;
  const url = new URL(window.location.href);
  if (tagTokens.length > 0) url.searchParams.set('tag', tagTokens.join(',')); else url.searchParams.delete('tag');
  if (tagTokens.length > 0 && tagMode === 'and') url.searchParams.set('tagMode', 'and'); else url.searchParams.delete('tagMode');
  if (mine) url.searchParams.set('mine', '1'); else url.searchParams.delete('mine');
  if (latestPerJob) url.searchParams.set('latest', '1'); else url.searchParams.delete('latest');
  if (hideQueued) url.searchParams.set('hideQueued', '1'); else url.searchParams.delete('hideQueued');
  if (status) url.searchParams.set('status', status); else url.searchParams.delete('status');
  if (q) url.searchParams.set('q', q); else url.searchParams.delete('q');
  if (limit && limit !== defaultLimit) url.searchParams.set('limit', String(limit)); else url.searchParams.delete('limit');
  window.history.replaceState(null, '', url.toString());
}

export function readLimitPref(compact, jobFullName) {
  const key = compact && jobFullName ? `jfs-run-limit:${jobFullName}` : 'jfs-run-limit';
  try { return clampRunLimit(window.localStorage.getItem(key)); } catch (_) { return null; }
}

export function writeLimitPref(compact, jobFullName, limit) {
  const key = compact && jobFullName ? `jfs-run-limit:${jobFullName}` : 'jfs-run-limit';
  try { window.localStorage.setItem(key, String(limit)); } catch (_) {}
}

export async function fetchPresets(presetsUrl) {
  try {
    const resp = await fetch(presetsUrl, { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin' });
    if (!resp.ok) return [];
    const data = await resp.json();
    return Array.isArray(data.presets) ? data.presets : [];
  } catch (_) {
    return [];
  }
}

export function applyI18nToShell(dom, i18n, state) {
  if (!i18n || typeof i18n !== 'object') return;
  const setLbl = (btn, key) => {
    if (!btn || !i18n[key]) return;
    const lbl = btn.querySelector('.jfs-btn-label');
    if (lbl) lbl.textContent = i18n[key];
  };
  const setTip = (el, key) => {
    if (el && i18n[key]) el.dataset.tip = i18n[key];
  };
  const pillMap = { '': 'status.all', RUNNING: 'status.running', FAILED: 'status.failed', UNSTABLE: 'status.unstable', SUCCESS: 'status.success' };
  for (const [id, btn] of dom.pillButtons.entries()) setLbl(btn, pillMap[id]);
  if (dom.fullViewLink && i18n['link.openFleet']) dom.fullViewLink.textContent = i18n['link.openFleet'];
  setLbl(dom.hubButtons.get('all'), 'btn.expandAll');
  setTip(dom.hubButtons.get('all'), 'btn.expandAllTip');
  setLbl(dom.hubButtons.get('none'), 'btn.collapseAll');
  setTip(dom.hubButtons.get('none'), 'btn.collapseAllTip');
  setLbl(dom.hubButtons.get('failed'), 'btn.onlyFailed');
  setTip(dom.hubButtons.get('failed'), 'btn.onlyFailedTip');
  setTip(dom.zoomOutBtn, 'btn.zoomOutTip');
  setTip(dom.zoomResetBtn, 'btn.zoomResetTip');
  setTip(dom.zoomInBtn, 'btn.zoomInTip');
  setLbl(dom.zoomFitBtn, 'btn.fit');
  setTip(dom.zoomFitBtn, 'btn.fitTip');
  setLbl(dom.tilesBtn, 'btn.tiles');
  setTip(dom.tilesBtn, 'btn.tilesTip');
  setLbl(dom.refreshBtn, 'btn.refresh');
  setTip(dom.refreshBtn, 'btn.refreshTip');
  setLbl(dom.compactBtn, 'btn.compact');
  setTip(dom.compactBtn, 'btn.compactTip');
  setLbl(dom.tvBtn, state.tvMode ? 'btn.exitTv' : 'btn.tvMode');
  setTip(dom.tvBtn, 'btn.tvModeTip');
  setLbl(dom.hideQueuedBtn, 'btn.hideQueued');
  setTip(dom.hideQueuedBtn, 'btn.hideQueuedTip');
  setLbl(dom.loadMoreBtn, state.loadingMore ? 'btn.loadingMore' : 'btn.loadMore');
  setLbl(dom.pauseBtn, state.paused ? 'btn.resume' : 'btn.pause');
  setTip(dom.pauseBtn, 'btn.pauseTip');
  setLbl(dom.hideJobBtn, state.jobHidden ? 'btn.showJob' : 'btn.hideJob');
  setTip(dom.hideJobBtn, 'btn.hideJobTip');
  setLbl(dom.mineBtn, 'btn.myRuns');
  setTip(dom.mineBtn, 'btn.myRunsTip');
  setLbl(dom.latestBtn, 'btn.latestPerJob');
  setTip(dom.latestBtn, 'btn.latestPerJobTip');
  setTip(dom.tagTriggerBtn, 'tags.triggerTip');
  setLbl(dom.tagSimpleBtn, 'tags.simple');
  setLbl(dom.tagAdvBtn, 'tags.advanced');
  setTip(dom.tagOrBtn, 'tags.orTip');
  setTip(dom.tagAndBtn, 'tags.andTip');
  setLbl(dom.tagClearBtn, 'tags.clear');
  if (dom.tagSearchInput && i18n['tags.searchPlaceholder']) {
    dom.tagSearchInput.placeholder = i18n['tags.searchPlaceholder'];
    dom.tagSearchInput.setAttribute('aria-label', i18n['tags.searchPlaceholder']);
  }
  if (dom.searchInput && i18n['search.placeholder']) {
    dom.searchInput.placeholder = i18n['search.placeholder'];
    dom.searchInput.setAttribute('aria-label', i18n['search.placeholder']);
  }
  if (dom.presetSelect) {
    if (i18n['presets.ariaLabel']) dom.presetSelect.setAttribute('aria-label', i18n['presets.ariaLabel']);
    if (dom.presetSelect.firstChild && i18n['presets.label']) dom.presetSelect.firstChild.textContent = i18n['presets.label'];
  }
  setLbl(dom.presetSaveOpenBtn, 'presets.save');
  setTip(dom.presetSaveOpenBtn, 'presets.saveTip');
  setLbl(dom.presetDelBtn, 'presets.delete');
  setTip(dom.presetDelBtn, 'presets.deleteTip');
  if (dom.presetNameInput && i18n['presets.namePlaceholder']) dom.presetNameInput.placeholder = i18n['presets.namePlaceholder'];
  if (dom.presetPatInput && i18n['presets.patternPlaceholder']) dom.presetPatInput.placeholder = i18n['presets.patternPlaceholder'];
  setLbl(dom.presetCancelBtn, 'rebuild.cancel');
  setLbl(dom.retryBtn, state.authExpired ? 'btn.reloadPage' : (state.runsByUid.size === 0 ? 'btn.retryNow' : 'btn.retry'));
  setLbl(dom.resetBtn, 'btn.resetFilters');
  if (!state.initialLoaded && dom.emptyText && i18n['empty.loading']) {
    dom.emptyText.textContent = i18n['empty.loading'];
  }
  if (dom.limitLabel && i18n['limit.label']) dom.limitLabel.textContent = i18n['limit.label'];
  if (dom.limitWrap && i18n['limit.tip']) {
    dom.limitWrap.dataset.tip = i18n['limit.tip'];
    if (dom.limitSelect) dom.limitSelect.setAttribute('aria-label', i18n['limit.tip']);
  }
}

export function readJobHiddenPref(jobFullName) {
  if (!jobFullName) return false;
  try { return window.localStorage.getItem(`jfs-hide-job:${jobFullName}`) === '1'; } catch (_) { return false; }
}

export function writeJobHiddenPref(jobFullName, hidden) {
  if (!jobFullName) return;
  try { window.localStorage.setItem(`jfs-hide-job:${jobFullName}`, hidden ? '1' : '0'); } catch (_) {}
}

export function readTilesPref() {
  try { return window.localStorage.getItem('jfs-tiles-mode') === '1'; } catch (_) { return false; }
}

export function writeTilesPref(enabled) {
  try { window.localStorage.setItem('jfs-tiles-mode', enabled ? '1' : '0'); } catch (_) {}
}

export function readHideQueuedPref() {
  try { return window.localStorage.getItem('jfs-hide-queued') === '1'; } catch (_) { return false; }
}

export function writeHideQueuedPref(hidden) {
  try { window.localStorage.setItem('jfs-hide-queued', hidden ? '1' : '0'); } catch (_) {}
}

export function readWaitTableOpenPref() {
  try { return window.localStorage.getItem('jfs-wait-table-open') !== '0'; } catch (_) { return true; }
}

export function writeWaitTableOpenPref(open) {
  try { window.localStorage.setItem('jfs-wait-table-open', open ? '1' : '0'); } catch (_) {}
}

export function openRebuildModal(opts) {
  return openRebuildModalImpl({ ...opts, postRunAction });
}

export function createDrawerManager(stageLogEndpoint, runsByUid, getI18n = () => ({})) {
  const openDrawers = new Map();

  function closeDrawer(runUid) {
    const entry = openDrawers.get(runUid);
    if (!entry) return;
    if (entry.abortCtrl) entry.abortCtrl.abort();
    const card = entry.drawer.el.parentElement;
    entry.drawer.el.remove();
    if (card && card.classList) card.classList.remove('has-open-log');
    openDrawers.delete(runUid);
  }

  const rawLogEndpoint = new URL(stageLogEndpoint.href.replace(/stage-log$/, 'stage-log-raw'));

  function downloadRawLog(stageInfo) {
    if (!stageInfo || !stageInfo.job || !stageInfo.build || !stageInfo.nodeId) return;
    const url = new URL(rawLogEndpoint.href);
    url.searchParams.set('job', stageInfo.job);
    url.searchParams.set('build', stageInfo.build);
    url.searchParams.set('nodeId', stageInfo.nodeId);
    const a = document.createElement('a');
    a.href = url.toString();
    a.download = '';
    a.style.display = 'none';
    document.body.append(a);
    a.click();
    a.remove();
  }

  function buildCursorsParam(stepCursors) {
    if (!stepCursors || stepCursors.size === 0) return '';
    const parts = [];
    for (const [sid, cur] of stepCursors.entries()) {
      const len = Number.isFinite(cur.byteLength) ? cur.byteLength : 0;
      const isR = normalizeStatus(cur.status) === 'RUNNING';
      parts.push(isR ? `${sid}:${len}:R` : `${sid}:${len}`);
    }
    return parts.join(',');
  }

  async function fetchDrawerLog(runUid, requestFull = false) {
    const entry = openDrawers.get(runUid);
    if (!entry) return;
    const { stageInfo } = entry.drawer.state;
    if (!stageInfo.job || !stageInfo.build || !stageInfo.nodeId) {
      entry.drawer.setData({ lines: stageInfo.errorSummary ? [stageInfo.errorSummary] : [], segments: [], truncated: false });
      return;
    }
    const reqKey = `${stageInfo.job}|${stageInfo.build}|${stageInfo.nodeId}`;
    if (entry.abortCtrl && entry.inFlightKey === reqKey && !requestFull) {
      return;
    }
    if (entry.abortCtrl) entry.abortCtrl.abort();
    const ctrl = new AbortController();
    entry.abortCtrl = ctrl;
    entry.inFlightKey = reqKey;
    const url = new URL(stageLogEndpoint.href);
    url.searchParams.set('job', stageInfo.job);
    url.searchParams.set('build', stageInfo.build);
    url.searchParams.set('nodeId', stageInfo.nodeId);
    if (requestFull) url.searchParams.set('full', 'true');
    const cursorsStr = buildCursorsParam(entry.drawer.state.stepCursors);
    const hasCursor = Boolean(cursorsStr) || entry.drawer.state.nextByte !== null;
    const isIncremental = !requestFull
      && hasCursor
      && normalizeStatus(stageInfo.stageStatus) === 'RUNNING';
    if (isIncremental) {
      if (cursorsStr) url.searchParams.set('cursors', cursorsStr);
      if (entry.drawer.state.nextByte !== null) url.searchParams.set('startByte', String(entry.drawer.state.nextByte));
    }

    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin', signal: ctrl.signal });
      if (!resp.ok) {
        const i18n = getI18n() || {};
        const unavail = i18n['log.unavailable'] || 'Stage log unavailable';
        entry.drawer.setError(stageInfo.errorSummary
          ? `Summary: ${stageInfo.errorSummary}\n(${unavail}: HTTP ${resp.status})`
          : `${unavail} (HTTP ${resp.status}).`);
        return;
      }
      entry.drawer.setData(await resp.json(), { incremental: isIncremental });
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      const i18n = getI18n() || {};
      const loadErr = i18n['log.loadError'] || 'Unable to load stage log';
      entry.drawer.setError(stageInfo.errorSummary || `${loadErr}: ${err.message || i18n['error.network'] || 'Network error'}`);
    } finally {
      if (entry.abortCtrl === ctrl) {
        entry.abortCtrl = null;
        entry.inFlightKey = null;
      }
    }
  }

  function openStageWithInfo(cardEl, runUid, stageInfo, requestFull = false) {
    let entry = openDrawers.get(runUid);
    if (!entry) {
      const drawer = createLogDrawer({
        runUid, stageInfo, onClose: closeDrawer,
        onRequestFull: () => fetchDrawerLog(runUid, true),
        onDownloadRaw: downloadRawLog,
        i18n: getI18n() || {}
      });
      entry = { drawer, abortCtrl: null, inFlightKey: null };
      openDrawers.set(runUid, entry);
      cardEl.classList.add('has-open-log');
      cardEl.append(drawer.el);
    } else {
      entry.drawer.setStage(stageInfo);
      cardEl.classList.add('has-open-log');
      if (entry.drawer.el.parentElement !== cardEl) cardEl.append(entry.drawer.el);
    }
    if (requestFull) entry.drawer.state.fullLoaded = true;
    fetchDrawerLog(runUid, requestFull);
  }

  function openInspector(nodeEl) {
    const cardEl = nodeEl.closest('[data-run-uid]');
    if (!cardEl) return;
    const runUid = cardEl.dataset.runUid;
    const stageInfo = {
      job: nodeEl.dataset.job || '', build: nodeEl.dataset.build || '', nodeId: nodeEl.dataset.nodeId || '',
      stageName: nodeEl.dataset.stageName || 'Stage', stageStatus: nodeEl.dataset.stageStatus || '',
      durationText: nodeEl.dataset.stageDuration || '', errorSummary: nodeEl.dataset.errorSummary || ''
    };
    openStageWithInfo(cardEl, runUid, stageInfo, false);
  }

  function openByPermalink(permalink) {
    if (!permalink) return false;
    for (const [uid, runEntry] of runsByUid.entries()) {
      const run = runEntry && runEntry.run;
      if (!run) continue;
      const stage = findStageInTree(run.stages, permalink.nodeId, permalink.job, permalink.build, run.jobFullName, run.buildNumber);
      if (stage && runEntry.el) {
        const stageInfo = {
          job: permalink.job, build: String(permalink.build), nodeId: permalink.nodeId,
          stageName: stage.name || 'Stage', stageStatus: stage.status || '',
          durationText: stage.durationMillis ? formatDuration(stage.durationMillis) : '',
          errorSummary: stage.errorSummary || '',
          targetLine: permalink.line
        };
        openStageWithInfo(runEntry.el, uid, stageInfo, true);
        return true;
      }
    }
    return false;
  }

  function findStageInTree(stages, targetNodeId, targetJob, targetBuild, curJob, curBuild) {
    if (!Array.isArray(stages)) return null;
    const sameRun = (!targetJob || targetJob === curJob) && (!targetBuild || String(targetBuild) === String(curBuild ?? ''));
    for (const s of stages) {
      if (sameRun && s.nodeId === targetNodeId) return s;
      if (Array.isArray(s.parallelBranches)) {
        for (const pb of s.parallelBranches) {
          const hit = findStageInTree(pb.stages, targetNodeId, targetJob, targetBuild, curJob, curBuild);
          if (hit) return hit;
        }
      }
      if (Array.isArray(s.downstream)) {
        for (const d of s.downstream) {
          const hit = findStageInTree(d.stages, targetNodeId, targetJob, targetBuild, d.jobFullName, d.buildNumber);
          if (hit) return hit;
        }
      }
    }
    return null;
  }

  function liveTail() {
    for (const [uid, entry] of openDrawers.entries()) {
      const run = runsByUid.get(uid)?.run;
      const info = entry.drawer.state.stageInfo;
      const wasRunning = normalizeStatus(info.stageStatus) === 'RUNNING';
      const fresh = run ? findStageInTree(run.stages, info.nodeId, info.job, info.build, run.jobFullName, run.buildNumber) : null;
      if (fresh) {
        entry.drawer.syncStageInfo({
          stageStatus: fresh.status || info.stageStatus,
          durationText: fresh.durationMillis ? formatDuration(fresh.durationMillis) : info.durationText,
          errorSummary: fresh.errorSummary || info.errorSummary
        });
      } else if (run && !run.building && wasRunning) {
        entry.drawer.syncStageInfo({ stageStatus: run.status || 'UNKNOWN' });
      }
      if (wasRunning) {
        fetchDrawerLog(uid, false);
      }
    }
  }

  return { openDrawers, closeDrawer, openInspector, openByPermalink, liveTail };
}

let activeDescPopoverCleanup = null;

/**
 * Displays a floating popover explaining what a pipeline stage does (#A73).
 */
export function showStageDescriptionPopover(anchorEl, stageName, description, i18n = {}) {
  if (typeof document === 'undefined' || !description) return;
  if (activeDescPopoverCleanup) {
    const prevAnchor = activeDescPopoverCleanup.anchor;
    activeDescPopoverCleanup.close();
    if (prevAnchor === anchorEl) return;
  }

  const pop = el('div', 'jfs-stage-desc-popover');
  pop.id = 'jfs-stage-desc-popover';
  pop.setAttribute('role', 'dialog');
  pop.setAttribute('aria-label', `${i18n['stage.descTitle'] || 'Stage description'}: ${stageName || ''}`);

  const head = el('div', 'jfs-stage-desc-head');
  head.append(el('strong', 'jfs-stage-desc-title', stageName || 'Stage'));
  const closeBtn = el('button', 'jfs-btn jfs-btn-sm jfs-stage-desc-close', '×');
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', i18n['rebuild.cancel'] || 'Close');
  head.append(closeBtn);

  const body = el('div', 'jfs-stage-desc-body', description);
  pop.append(head, body);
  (document.getElementById('jfs-root') || document.body).append(pop);

  const rect = typeof anchorEl?.getBoundingClientRect === 'function' ? anchorEl.getBoundingClientRect() : null;
  const pos = computeTooltipPosition({
    anchorRect: rect,
    tipWidth: pop.offsetWidth || 280,
    tipHeight: pop.offsetHeight || 84,
    viewportWidth: window.innerWidth || 1024,
    viewportHeight: window.innerHeight || 768
  });
  pop.style.left = `${pos.left}px`;
  pop.style.top = `${pos.top}px`;

  const close = ({ restoreFocus = false } = {}) => {
    document.removeEventListener('click', onDocClick, true);
    document.removeEventListener('keydown', onKey);
    pop.remove();
    activeDescPopoverCleanup = null;
    if (restoreFocus && anchorEl && anchorEl.isConnected && typeof anchorEl.focus === 'function') {
      anchorEl.focus();
    }
  };
  const onDocClick = (e) => {
    if (!pop.contains(e.target) && e.target !== anchorEl && !anchorEl?.contains?.(e.target)) {
      close();
    }
  };
  const onKey = (e) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      close({ restoreFocus: true });
    }
  };
  closeBtn.addEventListener('click', () => close({ restoreFocus: true }));
  document.addEventListener('click', onDocClick, true);
  document.addEventListener('keydown', onKey);
  activeDescPopoverCleanup = { anchor: anchorEl, close };
}
