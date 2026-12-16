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
    if (e.target.closest('[data-hub-id], [data-stage-node]')) {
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

export function attachTooltipHandlers(root, tipEl) {
  function show(target, clientX, clientY) {
    const text = target.getAttribute('data-tip');
    if (!text) return;
    tipEl.textContent = text;
    tipEl.classList.remove('jfs-hidden');
    const rect = typeof clientX === 'number' ? null : target.getBoundingClientRect();
    const x = typeof clientX === 'number' ? clientX + 12 : rect.left;
    const y = typeof clientY === 'number' ? clientY - 36 : rect.top - 34;
    tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, x))}px`;
    tipEl.style.top = `${Math.max(8, y)}px`;
  }

  root.addEventListener('mouseover', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t, e.clientX, e.clientY); });
  root.addEventListener('mousemove', (e) => {
    if (!tipEl.classList.contains('jfs-hidden')) {
      tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, e.clientX + 12))}px`;
      tipEl.style.top = `${Math.max(8, e.clientY - 36)}px`;
    }
  });
  root.addEventListener('mouseout', (e) => { if (e.target.closest('[data-tip]')) tipEl.classList.add('jfs-hidden'); });
  root.addEventListener('focusin', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t); });
  root.addEventListener('focusout', () => tipEl.classList.add('jfs-hidden'));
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
  const pillMap = { '': 'status.all', RUNNING: 'status.running', FAILED: 'status.failed', UNSTABLE: 'status.unstable', SUCCESS: 'status.success' };
  for (const [id, btn] of dom.pillButtons.entries()) setLbl(btn, pillMap[id]);
  setLbl(dom.hubButtons.get('all'), 'btn.expandAll');
  setLbl(dom.hubButtons.get('none'), 'btn.collapseAll');
  setLbl(dom.hubButtons.get('failed'), 'btn.onlyFailed');
  setLbl(dom.zoomFitBtn, 'btn.fit');
  setLbl(dom.tilesBtn, 'btn.tiles');
  if (dom.tilesBtn && i18n['btn.tilesTip']) dom.tilesBtn.dataset.tip = i18n['btn.tilesTip'];
  setLbl(dom.refreshBtn, 'btn.refresh');
  setLbl(dom.compactBtn, 'btn.compact');
  setLbl(dom.tvBtn, 'btn.tvMode');
  setLbl(dom.hideQueuedBtn, 'btn.hideQueued');
  if (dom.hideQueuedBtn && i18n['btn.hideQueuedTip']) dom.hideQueuedBtn.dataset.tip = i18n['btn.hideQueuedTip'];
  setLbl(dom.loadMoreBtn, state.loadingMore ? 'btn.loadingMore' : 'btn.loadMore');
  setLbl(dom.pauseBtn, state.paused ? 'btn.resume' : 'btn.pause');
  setLbl(dom.mineBtn, 'btn.myRuns');
  setLbl(dom.latestBtn, 'btn.latestPerJob');
  setLbl(dom.tagSimpleBtn, 'tags.simple');
  setLbl(dom.tagAdvBtn, 'tags.advanced');
  setLbl(dom.tagClearBtn, 'tags.clear');
  if (dom.tagSearchInput && i18n['tags.searchPlaceholder']) {
    dom.tagSearchInput.placeholder = i18n['tags.searchPlaceholder'];
    dom.tagSearchInput.setAttribute('aria-label', i18n['tags.searchPlaceholder']);
  }
  if (dom.presetSelect.firstChild && i18n['presets.label']) dom.presetSelect.firstChild.textContent = i18n['presets.label'];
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

export function openRebuildModal(opts) {
  return openRebuildModalImpl({ ...opts, postRunAction });
}

export function createDrawerManager(stageLogEndpoint, runsByUid) {
  const openDrawers = new Map();

  function closeDrawer(runUid) {
    const entry = openDrawers.get(runUid);
    if (!entry) return;
    if (entry.abortCtrl) entry.abortCtrl.abort();
    entry.drawer.el.remove();
    openDrawers.delete(runUid);
  }

  async function fetchDrawerLog(runUid, full = false) {
    const entry = openDrawers.get(runUid);
    if (!entry) return;
    const { stageInfo } = entry.drawer.state;
    if (!stageInfo.job || !stageInfo.build || !stageInfo.nodeId) {
      entry.drawer.setData({ lines: stageInfo.errorSummary ? [stageInfo.errorSummary] : [], segments: [], truncated: false });
      return;
    }
    if (entry.abortCtrl) entry.abortCtrl.abort();
    const ctrl = new AbortController();
    entry.abortCtrl = ctrl;
    const url = new URL(stageLogEndpoint.href);
    url.searchParams.set('job', stageInfo.job);
    url.searchParams.set('build', stageInfo.build);
    url.searchParams.set('nodeId', stageInfo.nodeId);
    if (full || entry.drawer.state.fullLoaded) url.searchParams.set('full', 'true');

    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin', signal: ctrl.signal });
      if (!resp.ok) {
        entry.drawer.setError(stageInfo.errorSummary
          ? `Summary: ${stageInfo.errorSummary}\n(Stage log unavailable: HTTP ${resp.status})`
          : `Stage log unavailable (HTTP ${resp.status}).`);
        return;
      }
      entry.drawer.setData(await resp.json());
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      entry.drawer.setError(stageInfo.errorSummary || `Unable to load stage log: ${err.message || 'Network error'}`);
    } finally {
      if (entry.abortCtrl === ctrl) entry.abortCtrl = null;
    }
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
    let entry = openDrawers.get(runUid);
    if (!entry) {
      const drawer = createLogDrawer({ runUid, stageInfo, onClose: closeDrawer, onRequestFull: () => fetchDrawerLog(runUid, true) });
      entry = { drawer, abortCtrl: null };
      openDrawers.set(runUid, entry);
      cardEl.append(drawer.el);
    } else {
      entry.drawer.setStage(stageInfo);
      if (entry.drawer.el.parentElement !== cardEl) cardEl.append(entry.drawer.el);
    }
    fetchDrawerLog(runUid, false);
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
        fetchDrawerLog(uid, entry.drawer.state.fullLoaded);
      }
    }
  }

  return { openDrawers, closeDrawer, openInspector, liveTail };
}
