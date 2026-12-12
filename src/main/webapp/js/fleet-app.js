/**
 * Jenkins Fleet Stages Dashboard controller.
 * Manages filter state, smart polling, DOM diffing by run.uid,
 * global hub expand/collapse, SVG zoom/pan, delegated tooltips,
 * lazy stage log inspection, and CSRF-safe Abort/Rebuild actions.
 */

import { applyZoom, attachPanHandlers, nextZoomStep, postRunAction } from './fleet-actions.js';
import { buildDashboardShell, buildRunCardElement, computeRunSignature, el } from './fleet-dom.js';

const POLL_RUNNING_MS = 5000;
const POLL_IDLE_MS = 30000;

function createApp() {
  const root = document.getElementById('jfs-root');
  if (!root) return;

  const apiRunsAttr = root.dataset.apiRuns || 'api/runs';
  const apiBaseAttr = apiRunsAttr.replace(/runs$/, '');
  const rootUrl = root.dataset.rootUrl || '';
  const pageTitle = root.dataset.title || 'Fleet Stages';
  const compact = root.dataset.compact === 'true';
  const limit = Number(root.dataset.limit) || (compact ? 15 : 25);

  const baseDir = window.location.pathname.endsWith('/') ? window.location.pathname : `${window.location.pathname}/`;
  const runsEndpoint = new URL(apiRunsAttr, window.location.origin + baseDir);
  const stageLogEndpoint = new URL(`${apiBaseAttr}stage-log`, window.location.origin + baseDir);
  const abortEndpoint = new URL(`${apiBaseAttr}abort`, window.location.origin + baseDir);
  const rebuildEndpoint = new URL(`${apiBaseAttr}rebuild`, window.location.origin + baseDir);

  const fullViewHref = apiRunsAttr === 'fleet-stages/api/runs'
    ? new URL('fleet-stages/', window.location.origin + baseDir).pathname : null;
  const dom = buildDashboardShell(root, pageTitle, { compact, fullViewHref });

  const state = {
    fp: '', status: '', q: '', paused: false, hasRunning: false,
    folders: [], runsByUid: new Map(), hubOverrides: new Map(),
    hubMode: 'auto', zoom: 1,
    pollTimer: null, searchTimer: null, abortCtrl: null, logAbortCtrl: null, initialLoaded: false
  };

  function updateLiveBadge() {
    dom.liveBadge.classList.remove('is-running', 'is-paused');
    dom.pauseBtn.classList.toggle('is-paused', state.paused);
    dom.pauseBtn.textContent = state.paused ? 'Resume' : 'Pause';
    if (state.paused) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = 'Paused'; }
    else if (document.hidden) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = 'Tab hidden'; }
    else if (state.hasRunning) { dom.liveBadge.classList.add('is-running'); dom.liveText.textContent = 'Live 5s'; }
    else { dom.liveText.textContent = 'Live 30s'; }
  }

  function updateHubButtons() {
    for (const [mode, btn] of dom.hubButtons.entries()) {
      btn.classList.toggle('is-active', state.hubMode === mode);
    }
  }

  function updateZoomUi() {
    const isFit = state.zoom === 'fit';
    dom.zoomFitBtn.classList.toggle('is-active', isFit);
    dom.zoomResetBtn.classList.toggle('is-active', !isFit);
    dom.zoomResetBtn.textContent = isFit ? '100%' : `${Math.round(Number(state.zoom) * 100)}%`;
    applyZoom(dom.runsContainer, state.zoom);
  }

  function updateFolderOptions(folders) {
    if (compact || !Array.isArray(folders)) return;
    if (folders.join('\u0000') === state.folders.join('\u0000')) return;
    state.folders = folders.slice();
    const prev = state.fp;
    dom.fpSelect.textContent = '';
    const allOpt = el('option', null, 'All ФП');
    allOpt.value = '';
    dom.fpSelect.append(allOpt);
    for (const f of state.folders) {
      const opt = el('option', null, f);
      opt.value = f;
      dom.fpSelect.append(opt);
    }
    dom.fpSelect.value = state.folders.includes(prev) ? prev : '';
    state.fp = dom.fpSelect.value;
  }

  function reconcileRuns(runs) {
    const nextUids = new Set(runs.map((r) => r.uid));
    for (const [uid, entry] of state.runsByUid.entries()) {
      if (!nextUids.has(uid)) { entry.el.remove(); state.runsByUid.delete(uid); }
    }

    runs.forEach((run, index) => {
      const sig = computeRunSignature(run, state.hubOverrides, state.hubMode);
      const existing = state.runsByUid.get(run.uid);
      let cardEl;
      if (existing && existing.sig === sig) {
        cardEl = existing.el;
        existing.run = run;
      } else {
        cardEl = buildRunCardElement(run, state.hubOverrides, rootUrl, state.hubMode);
        if (existing) existing.el.replaceWith(cardEl);
        state.runsByUid.set(run.uid, { sig, el: cardEl, run });
      }
      const currentAtIdx = dom.runsContainer.children[index];
      if (currentAtIdx !== cardEl) dom.runsContainer.insertBefore(cardEl, currentAtIdx || null);
    });

    const hasFilters = Boolean(state.fp || state.status || state.q);
    if (runs.length === 0) {
      dom.emptyText.textContent = hasFilters ? 'No pipeline runs match the active filters.' : 'No pipeline runs indexed in this scope yet.';
      dom.resetBtn.classList.toggle('jfs-hidden', !hasFilters);
      dom.emptyBox.classList.remove('jfs-hidden');
    } else {
      dom.emptyBox.classList.add('jfs-hidden');
    }
    applyZoom(dom.runsContainer, state.zoom);
  }

  function scheduleNextPoll() {
    clearTimeout(state.pollTimer);
    state.pollTimer = null;
    if (state.paused || document.hidden) return;
    state.pollTimer = setTimeout(fetchRuns, state.hasRunning ? POLL_RUNNING_MS : POLL_IDLE_MS);
  }

  async function fetchRuns() {
    if (state.abortCtrl) state.abortCtrl.abort();
    const ctrl = new AbortController();
    state.abortCtrl = ctrl;

    const url = new URL(runsEndpoint.href);
    if (state.fp) url.searchParams.set('fp', state.fp);
    if (state.status) url.searchParams.set('status', state.status);
    if (state.q) url.searchParams.set('q', state.q);
    url.searchParams.set('limit', String(limit));

    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin', signal: ctrl.signal });
      if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
      const data = await resp.json();
      state.initialLoaded = true;
      state.hasRunning = Boolean(data.hasRunning);
      dom.errorBanner.classList.add('jfs-hidden');
      updateFolderOptions(data.folders);
      reconcileRuns(Array.isArray(data.runs) ? data.runs : []);
      updateLiveBadge();
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      dom.errorText.textContent = `Failed to load pipeline runs: ${err.message || 'Network error'}`;
      dom.errorBanner.classList.remove('jfs-hidden');
      if (!state.initialLoaded) dom.emptyBox.classList.add('jfs-hidden');
    } finally {
      if (state.abortCtrl === ctrl) { state.abortCtrl = null; scheduleNextPoll(); }
    }
  }

  async function openStageInspector(nodeEl) {
    const job = nodeEl.dataset.job || '', build = nodeEl.dataset.build || '', nodeId = nodeEl.dataset.nodeId || '';
    const stageName = nodeEl.dataset.stageName || 'Stage', stageStatus = nodeEl.dataset.stageStatus || '', errorSummary = nodeEl.dataset.errorSummary || '';
    dom.logTitle.textContent = `${job ? `${job} #${build} → ` : ''}${stageName} (${stageStatus})`;
    dom.logBody.textContent = errorSummary ? `Summary: ${errorSummary}\nLoading stage log...` : 'Loading stage log...';
    dom.logPanel.classList.remove('jfs-hidden');
    if (!job || !build || !nodeId) { dom.logBody.textContent = errorSummary || `${stageName} — status ${stageStatus}.`; return; }

    if (state.logAbortCtrl) state.logAbortCtrl.abort();
    const ctrl = new AbortController();
    state.logAbortCtrl = ctrl;
    const url = new URL(stageLogEndpoint.href);
    url.searchParams.set('job', job); url.searchParams.set('build', build); url.searchParams.set('nodeId', nodeId);

    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin', signal: ctrl.signal });
      if (!resp.ok) {
        dom.logBody.textContent = errorSummary ? `Summary: ${errorSummary}\n(Stage log unavailable: HTTP ${resp.status})` : `${stageName} (${stageStatus}) — Stage log unavailable (HTTP ${resp.status}).`;
        return;
      }
      const data = await resp.json();
      const lines = Array.isArray(data.lines) ? data.lines : [];
      dom.logBody.textContent = lines.length
        ? `${data.truncated ? '[Log truncated — showing tail]\n' : ''}${lines.join('\n')}`
        : (errorSummary || `${stageName} — no console output captured for this stage.`);
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      dom.logBody.textContent = errorSummary || `Unable to load stage log: ${err.message || 'Network error'}`;
    }
  }

  async function triggerRunAction(btn) {
    const action = btn.dataset.action;
    const endpoint = action === 'abort' ? abortEndpoint.href : rebuildEndpoint.href;
    const origText = btn.textContent;
    btn.disabled = true;
    btn.textContent = action === 'abort' ? 'Aborting…' : 'Queuing…';
    try {
      await postRunAction(endpoint, { job: btn.dataset.job, build: btn.dataset.build, queueId: btn.dataset.queueId }, rootUrl);
      await fetchRuns();
    } catch (err) {
      dom.errorText.textContent = `Action ${action} failed: ${err.message || 'Request failed'}`;
      dom.errorBanner.classList.remove('jfs-hidden');
    } finally {
      btn.disabled = false;
      btn.textContent = origText;
    }
  }

  function showTooltip(target, clientX, clientY) {
    const text = target.getAttribute('data-tip');
    if (!text) return;
    dom.tipEl.textContent = text;
    dom.tipEl.classList.remove('jfs-hidden');
    const rect = typeof clientX === 'number' ? null : target.getBoundingClientRect();
    dom.tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, typeof clientX === 'number' ? clientX + 12 : rect.left))}px`;
    dom.tipEl.style.top = `${Math.max(8, typeof clientY === 'number' ? clientY - 36 : rect.top - 34)}px`;
  }

  function setStatusFilter(nextStatus) {
    state.status = nextStatus;
    for (const [id, b] of dom.pillButtons.entries()) {
      const active = id === state.status;
      b.classList.toggle('is-active', active);
      b.setAttribute('aria-pressed', active ? 'true' : 'false');
    }
  }

  function handleActivate(target) {
    const actionBtn = target.closest('[data-action]');
    if (actionBtn) { triggerRunAction(actionBtn); return; }
    const hubEl = target.closest('[data-hub-id]');
    if (hubEl) {
      const hubId = hubEl.dataset.hubId, cardEl = hubEl.closest('[data-run-uid]');
      if (!hubId || !cardEl || !state.runsByUid.has(cardEl.dataset.runUid)) return;
      state.hubOverrides.set(hubId, hubEl.getAttribute('aria-expanded') !== 'true');
      reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
      return;
    }
    const stageEl = target.closest('[data-stage-node]');
    if (stageEl) openStageInspector(stageEl);
  }

  dom.hubGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-hub-mode]');
    if (!btn) return;
    state.hubMode = state.hubMode === btn.dataset.hubMode ? 'auto' : btn.dataset.hubMode;
    state.hubOverrides.clear();
    updateHubButtons();
    reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
  });

  dom.zoomGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-zoom]');
    if (!btn) return;
    const z = btn.dataset.zoom;
    if (z === 'fit') state.zoom = 'fit';
    else if (z === 'reset') state.zoom = 1;
    else if (z === 'in') state.zoom = nextZoomStep(state.zoom, 1);
    else if (z === 'out') state.zoom = nextZoomStep(state.zoom, -1);
    updateZoomUi();
  });

  dom.fpSelect.addEventListener('change', () => { state.fp = dom.fpSelect.value; fetchRuns(); });
  dom.pillsWrap.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-status-filter]');
    if (btn) { setStatusFilter(btn.dataset.statusFilter || ''); fetchRuns(); }
  });
  dom.searchInput.addEventListener('input', () => {
    clearTimeout(state.searchTimer);
    state.searchTimer = setTimeout(() => { state.q = dom.searchInput.value.trim(); fetchRuns(); }, 220);
  });
  dom.pauseBtn.addEventListener('click', () => {
    state.paused = !state.paused;
    updateLiveBadge();
    if (state.paused) { clearTimeout(state.pollTimer); state.pollTimer = null; } else fetchRuns();
  });
  dom.refreshBtn.addEventListener('click', fetchRuns);
  dom.retryBtn.addEventListener('click', fetchRuns);
  dom.resetBtn.addEventListener('click', () => {
    state.fp = ''; state.q = ''; dom.fpSelect.value = ''; dom.searchInput.value = '';
    setStatusFilter(''); fetchRuns();
  });
  dom.logCloseBtn.addEventListener('click', () => dom.logPanel.classList.add('jfs-hidden'));

  dom.runsContainer.addEventListener('click', (e) => handleActivate(e.target));
  dom.runsContainer.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      const hit = e.target.closest('[data-hub-id], [data-stage-node]');
      if (hit) { e.preventDefault(); handleActivate(hit); }
    }
  });
  attachPanHandlers(dom.runsContainer);

  root.addEventListener('mouseover', (e) => { const t = e.target.closest('[data-tip]'); if (t) showTooltip(t, e.clientX, e.clientY); });
  root.addEventListener('mousemove', (e) => {
    if (!dom.tipEl.classList.contains('jfs-hidden')) {
      dom.tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, e.clientX + 12))}px`;
      dom.tipEl.style.top = `${Math.max(8, e.clientY - 36)}px`;
    }
  });
  root.addEventListener('mouseout', (e) => { if (e.target.closest('[data-tip]')) dom.tipEl.classList.add('jfs-hidden'); });
  root.addEventListener('focusin', (e) => { const t = e.target.closest('[data-tip]'); if (t) showTooltip(t); });
  root.addEventListener('focusout', () => dom.tipEl.classList.add('jfs-hidden'));

  window.addEventListener('resize', () => { if (state.zoom === 'fit') applyZoom(dom.runsContainer, state.zoom); });
  document.addEventListener('visibilitychange', () => {
    updateLiveBadge();
    if (document.hidden) { clearTimeout(state.pollTimer); state.pollTimer = null; } else if (!state.paused) fetchRuns();
  });
  document.addEventListener('keydown', (e) => {
    const tag = e.target && e.target.tagName;
    if (e.key === '/' && tag !== 'INPUT' && tag !== 'TEXTAREA' && tag !== 'SELECT') {
      e.preventDefault(); dom.searchInput.focus(); dom.searchInput.select();
    } else if (e.key === 'Escape') {
      if (!dom.logPanel.classList.contains('jfs-hidden')) dom.logPanel.classList.add('jfs-hidden');
      else if (document.activeElement === dom.searchInput && dom.searchInput.value) {
        dom.searchInput.value = ''; state.q = ''; fetchRuns();
      }
    }
  });

  updateLiveBadge();
  updateHubButtons();
  updateZoomUi();
  fetchRuns();
}

if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', createApp);
else createApp();
