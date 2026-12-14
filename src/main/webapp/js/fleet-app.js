/**
 * Jenkins Fleet Stages Dashboard controller.
 * Manages tag/status/regex filters, URL sync (FR-25), failure clusters (FR-09),
 * saved presets (FR-12), Compact/TV Mode (FR-28), Subway/Timeline switch (FR-26),
 * i18n (FR-14), SSE live updates (FR-27), per-job collapse (FR-21), and log drawer.
 */

import {
  applyI18nToShell, applyZoom, attachPanHandlers, attachTooltipHandlers,
  clampRunLimit, createDrawerManager, fetchPresets, nextZoomStep,
  postRunAction, readLimitPref, readUrlFilters, writeLimitPref, writeUrlFilters,
  readJobHiddenPref, writeJobHiddenPref
} from './fleet-actions.js';
import {
  buildDashboardShell, buildRunCardElement, computeRunSignature,
  renderClusterBanner, renderTagPicker, syncSelectOptions
} from './fleet-dom.js';
import { makeSvgIcon } from './fleet-log-helpers.js';

const POLL_RUNNING_MS = 5000;
const POLL_IDLE_MS = 15000;

function createApp() {
  const root = document.getElementById('jfs-root');
  if (!root) return;

  const apiRunsAttr = root.dataset.apiRuns || 'api/runs';
  const apiBaseAttr = apiRunsAttr.replace(/runs$/, '');
  const rootUrl = root.dataset.rootUrl || '';
  const pageTitle = root.dataset.title || 'Fleet Stages';
  const compact = root.dataset.compact === 'true';
  const runPage = root.dataset.runPage === 'true';
  const jobFullName = root.dataset.jobFullName || '';
  const defaultLimit = clampRunLimit(root.dataset.limit) || 5;
  const initFilters = compact ? { tagTokens: [], tagMode: 'or', mine: false, latestPerJob: false, status: '', q: '', limit: null } : readUrlFilters();
  const initialLimit = initFilters.limit || readLimitPref(compact, jobFullName) || defaultLimit;

  const baseDir = window.location.pathname.endsWith('/') ? window.location.pathname : `${window.location.pathname}/`;
  const runsEndpoint = new URL(apiRunsAttr, window.location.origin + baseDir);
  const stageLogEndpoint = new URL(`${apiBaseAttr}stage-log`, window.location.origin + baseDir);
  const abortEndpoint = new URL(`${apiBaseAttr}abort`, window.location.origin + baseDir);
  const rebuildEndpoint = new URL(`${apiBaseAttr}rebuild`, window.location.origin + baseDir);
  const presetsEndpoint = new URL(`${apiBaseAttr}presets`, window.location.origin + baseDir);
  const savePresetEndpoint = new URL(`${apiBaseAttr}save-preset`, window.location.origin + baseDir);
  const delPresetEndpoint = new URL(`${apiBaseAttr}delete-preset`, window.location.origin + baseDir);
  const fullViewHref = (!runPage && apiRunsAttr === 'fleet-stages/api/runs')
    ? new URL('fleet-stages/', window.location.origin + baseDir).pathname : null;

  const dom = buildDashboardShell(root, pageTitle, { compact, fullViewHref, runPage });
  const runsByUid = new Map();
  const drawers = createDrawerManager(stageLogEndpoint, runsByUid);
  const initAdv = initFilters.tagMode === 'and' || initFilters.tagTokens.some((t) => t.startsWith('!'));
  const state = {
    tagTokens: initFilters.tagTokens, tagMode: initFilters.tagMode, tagUiMode: initAdv ? 'advanced' : 'simple',
    mine: initFilters.mine, latestPerJob: initFilters.latestPerJob, status: initFilters.status, q: initFilters.q, limit: initialLimit,
    paused: false, hasRunning: false, jobHidden: compact && !runPage && readJobHiddenPref(jobFullName),
    densityCompact: false, tvMode: false, i18n: {}, lastRev: 0,
    tags: [], presets: [], runsByUid, hubOverrides: new Map(), viewModes: new Map(),
    hubMode: 'auto', zoom: 1, pollTimer: null, searchTimer: null, abortCtrl: null, initialLoaded: false
  };

  function updateLiveBadge() {
    dom.liveBadge.classList.remove('is-running', 'is-paused');
    dom.pauseBtn.classList.toggle('is-paused', state.paused);
    dom.pauseBtn.textContent = '';
    const pauseLbl = state.paused ? (state.i18n['btn.resume'] || 'Resume') : (state.i18n['btn.pause'] || 'Pause');
    dom.pauseBtn.append(makeSvgIcon(state.paused ? 'play' : 'pause'), Object.assign(document.createElement('span'), { className: 'jfs-btn-label', textContent: pauseLbl }));
    if (state.paused) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = 'Paused'; }
    else if (document.hidden) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = 'Tab hidden'; }
    else if (runPage && state.initialLoaded && !state.hasRunning) { dom.liveText.textContent = 'Completed'; }
    else if (state.hasRunning) { dom.liveBadge.classList.add('is-running'); dom.liveText.textContent = 'Live 5s'; }
    else { dom.liveText.textContent = 'Live 15s'; }
  }
  function updateHubButtons() { for (const [m, b] of dom.hubButtons.entries()) b.classList.toggle('is-active', state.hubMode === m); }
  function updateZoomUi() {
    const isFit = state.zoom === 'fit';
    dom.zoomFitBtn.classList.toggle('is-active', isFit); dom.zoomResetBtn.classList.toggle('is-active', !isFit);
    const lbl = dom.zoomResetBtn.querySelector('.jfs-btn-label');
    if (lbl) lbl.textContent = isFit ? '100%' : `${Math.round(Number(state.zoom) * 100)}%`;
    applyZoom(dom.runsContainer, state.zoom);
  }
  function syncPresetsUi(nextPresets) {
    const synced = syncSelectOptions(dom.presetSelect, nextPresets, state.presets, state.i18n['presets.label'] || 'Пресеты');
    if (synced) state.presets = synced.items;
    dom.presetDelBtn.classList.toggle('jfs-hidden', !dom.presetSelect.value);
  }

  function applyJobHiddenUi() {
    if (!dom.hideJobBtn) return;
    const hide = state.jobHidden;
    dom.hideJobBtn.querySelector('.jfs-btn-label').textContent = hide ? 'Показать' : 'Скрыть';
    [dom.filtersRow, dom.runsContainer, dom.hubGroup, dom.zoomGroup, dom.pauseBtn, dom.refreshBtn]
      .forEach((node) => node.classList.toggle('jfs-hidden', hide));
    if (hide) {
      dom.errorBanner.classList.add('jfs-hidden'); dom.clusterBanner.classList.add('jfs-hidden'); dom.emptyBox.classList.add('jfs-hidden');
      clearTimeout(state.pollTimer); state.pollTimer = null;
    }
  }

  function reconcileRuns(runs) {
    const savedScrolls = new Map();
    for (const [uid, entry] of state.runsByUid.entries()) {
      const wrap = entry.el.querySelector('.jfs-graph-wrap');
      if (wrap && (wrap.scrollLeft || wrap.scrollTop)) {
        savedScrolls.set(uid, { left: wrap.scrollLeft, top: wrap.scrollTop });
      }
    }

    const nextUids = new Set(runs.map((r) => r.uid));
    for (const [uid, entry] of state.runsByUid.entries()) {
      if (!nextUids.has(uid)) { entry.el.remove(); state.runsByUid.delete(uid); drawers.closeDrawer(uid); }
    }
    runs.forEach((run, index) => {
      const vm = state.viewModes.get(run.uid) || 'subway';
      const sig = computeRunSignature(run, state.hubOverrides, state.hubMode, vm, state.i18n);
      const existing = state.runsByUid.get(run.uid);
      let cardEl;
      if (existing && existing.sig === sig) {
        cardEl = existing.el; existing.run = run;
      } else {
        cardEl = buildRunCardElement(run, state.hubOverrides, rootUrl, state.hubMode, vm, state.i18n, { runPage });
        if (existing) existing.el.replaceWith(cardEl);
        state.runsByUid.set(run.uid, { sig, el: cardEl, run });
        const open = drawers.openDrawers.get(run.uid);
        if (open) cardEl.append(open.drawer.el);
      }
      if (dom.runsContainer.children[index] !== cardEl) {
        dom.runsContainer.insertBefore(cardEl, dom.runsContainer.children[index] || null);
      }
    });

    const hasFilters = Boolean(state.tagTokens.length > 0 || state.mine || state.status || state.q);
    if (runs.length === 0) {
      dom.emptyText.textContent = hasFilters ? 'No pipeline runs match the active filters.' : 'No pipeline runs indexed in this scope yet.';
      dom.resetBtn.classList.toggle('jfs-hidden', !hasFilters);
      dom.emptyBox.classList.remove('jfs-hidden');
    } else {
      dom.emptyBox.classList.add('jfs-hidden');
    }
    applyZoom(dom.runsContainer, state.zoom);

    for (const [uid, pos] of savedScrolls.entries()) {
      const entry = state.runsByUid.get(uid);
      if (!entry) continue;
      const wrap = entry.el.querySelector('.jfs-graph-wrap');
      if (wrap) {
        wrap.scrollLeft = pos.left;
        wrap.scrollTop = pos.top;
      }
    }
  }

  function scheduleNextPoll() {
    clearTimeout(state.pollTimer);
    if (state.paused || state.jobHidden || document.hidden || (runPage && state.initialLoaded && !state.hasRunning)) {
      state.pollTimer = null;
      return;
    }
    const delay = state.hasRunning ? POLL_RUNNING_MS : POLL_IDLE_MS;
    state.pollTimer = setTimeout(() => fetchRuns({ background: true }), delay);
  }

  async function fetchRuns(opts = {}) {
    if (state.jobHidden) return;
    if (state.abortCtrl) state.abortCtrl.abort();
    const ctrl = new AbortController();
    state.abortCtrl = ctrl;

    const url = new URL(runsEndpoint.href);
    if (state.tagTokens.length > 0) {
      url.searchParams.set('tag', state.tagTokens.join(','));
      url.searchParams.set('tagMode', state.tagMode);
    }
    if (state.mine) url.searchParams.set('mine', 'true');
    if (state.latestPerJob) url.searchParams.set('latestPerJob', 'true');
    if (state.status) url.searchParams.set('status', state.status);
    if (state.q) url.searchParams.set('q', state.q);
    url.searchParams.set('limit', String(state.limit));
    if (state.initialLoaded) url.searchParams.set('includeI18n', 'false');
    if (opts.background && !state.hasRunning && state.lastRev > 0) {
      url.searchParams.set('sinceRev', String(state.lastRev));
    }

    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin', signal: ctrl.signal });
      if (resp.status === 304) {
        updateLiveBadge();
        return;
      }
      if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
      const data = await resp.json();
      state.initialLoaded = true;
      state.hasRunning = Boolean(data.hasRunning);
      if (Number.isFinite(Number(data.rev))) state.lastRev = Number(data.rev);
      if (data.i18n && Object.keys(data.i18n).length > 0) { state.i18n = data.i18n; applyI18nToShell(dom, state.i18n, state); }
      dom.errorBanner.classList.add('jfs-hidden');
      if (!compact) {
        state.tags = Array.isArray(data.availableTags) ? data.availableTags : [];
        renderTagPicker(dom, state);
        renderClusterBanner(dom.clusterBanner, data.clusters, state.q);
      }
      reconcileRuns(Array.isArray(data.runs) ? data.runs : []);
      updateLiveBadge();
      drawers.liveTail();
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      dom.errorText.textContent = `Failed to load pipeline runs: ${err.message || 'Network error'}`;
      dom.errorBanner.classList.remove('jfs-hidden');
      if (!state.initialLoaded) dom.emptyBox.classList.add('jfs-hidden');
    } finally {
      if (state.abortCtrl === ctrl) { state.abortCtrl = null; scheduleNextPoll(); }
    }
  }

  async function triggerRunAction(btn) {
    const action = btn.dataset.action, endpoint = action === 'abort' ? abortEndpoint.href : rebuildEndpoint.href;
    const lbl = btn.querySelector('.jfs-btn-label') || btn, origText = lbl.textContent;
    btn.disabled = true; lbl.textContent = action === 'abort' ? 'Остановка…' : 'Запуск…';
    try {
      await postRunAction(endpoint, { job: btn.dataset.job, build: btn.dataset.build, queueId: btn.dataset.queueId }, rootUrl);
      await fetchRuns();
    } catch (err) {
      dom.errorText.textContent = `Action ${action} failed: ${err.message || 'Request failed'}`;
      dom.errorBanner.classList.remove('jfs-hidden');
    } finally { btn.disabled = false; lbl.textContent = origText; }
  }

  const setStatusFilter = (nextStatus) => {
    state.status = nextStatus;
    for (const [id, b] of dom.pillButtons.entries()) {
      b.classList.toggle('is-active', id === state.status);
      b.setAttribute('aria-pressed', id === state.status ? 'true' : 'false');
    }
  };
  const onFiltersChanged = () => { if (!compact) writeUrlFilters({ ...state, defaultLimit }); fetchRuns(); };

  function handleActivate(target) {
    const viewBtn = target.closest('[data-view-mode]');
    if (viewBtn) {
      state.viewModes.set(viewBtn.dataset.uid, viewBtn.dataset.viewMode);
      reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
      return;
    }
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
    if (stageEl) drawers.openInspector(stageEl);
  }

  dom.hubGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-hub-mode]');
    if (!btn) return;
    state.hubMode = state.hubMode === btn.dataset.hubMode ? 'auto' : btn.dataset.hubMode;
    state.hubOverrides.clear(); updateHubButtons();
    reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
  });
  dom.zoomGroup.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-zoom]');
    if (!btn) return;
    const z = btn.dataset.zoom;
    state.zoom = z === 'fit' ? 'fit' : z === 'reset' ? 1 : nextZoomStep(state.zoom, z === 'in' ? 1 : -1);
    updateZoomUi();
  });

  if (dom.compactBtn) dom.compactBtn.addEventListener('click', () => {
    state.densityCompact = !state.densityCompact;
    root.classList.toggle('jfs-density-compact', state.densityCompact);
    dom.compactBtn.classList.toggle('is-active', state.densityCompact);
  });
  if (dom.tvBtn) dom.tvBtn.addEventListener('click', () => {
    state.tvMode = !state.tvMode;
    root.classList.toggle('jfs-kiosk-mode', state.tvMode);
    dom.tvBtn.classList.toggle('is-active', state.tvMode);
    if (state.zoom === 'fit') applyZoom(dom.runsContainer, state.zoom);
  });

  const updateMineUi = () => {
    dom.mineBtn.classList.toggle('is-active', state.mine);
    dom.mineBtn.setAttribute('aria-pressed', state.mine ? 'true' : 'false');
  };
  const updateLatestUi = () => {
    if (!dom.latestBtn) return;
    dom.latestBtn.classList.toggle('is-active', state.latestPerJob);
    dom.latestBtn.setAttribute('aria-pressed', state.latestPerJob ? 'true' : 'false');
  };
  const closeTagPopover = () => {
    dom.tagPopover.classList.add('jfs-hidden');
    dom.tagTriggerBtn.setAttribute('aria-expanded', 'false');
  };
  const setTagToken = (tag, mode) => {
    const filtered = state.tagTokens.filter((t) => t !== tag && t !== `!${tag}`);
    if (mode === 'pos') filtered.push(tag);
    else if (mode === 'neg') filtered.push(`!${tag}`);
    state.tagTokens = filtered;
    renderTagPicker(dom, state);
    onFiltersChanged();
  };

  dom.tagTriggerBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    const hidden = dom.tagPopover.classList.toggle('jfs-hidden');
    dom.tagTriggerBtn.setAttribute('aria-expanded', hidden ? 'false' : 'true');
  });
  dom.tagPopover.addEventListener('click', (e) => e.stopPropagation());
  document.addEventListener('click', (e) => {
    if (!dom.tagPicker.contains(e.target)) closeTagPopover();
  });
  dom.tagSimpleBtn.addEventListener('click', () => { state.tagUiMode = 'simple'; renderTagPicker(dom, state); });
  dom.tagAdvBtn.addEventListener('click', () => { state.tagUiMode = 'advanced'; renderTagPicker(dom, state); });
  dom.tagOrBtn.addEventListener('click', () => {
    state.tagMode = 'or'; renderTagPicker(dom, state);
    if (state.tagTokens.length > 1) onFiltersChanged();
  });
  dom.tagAndBtn.addEventListener('click', () => {
    state.tagMode = 'and'; renderTagPicker(dom, state);
    if (state.tagTokens.length > 1) onFiltersChanged();
  });
  dom.tagListEl.addEventListener('change', (e) => {
    const cb = e.target.closest('input[data-tag-value]');
    if (!cb) return;
    setTagToken(cb.dataset.tagValue, cb.checked ? 'pos' : 'none');
  });
  dom.tagListEl.addEventListener('click', (e) => {
    const negBtn = e.target.closest('[data-tag-neg]');
    if (!negBtn) return;
    const tag = negBtn.dataset.tagNeg;
    const isNeg = state.tagTokens.includes(`!${tag}`);
    setTagToken(tag, isNeg ? 'none' : 'neg');
  });
  dom.tagClearBtn.addEventListener('click', () => {
    state.tagTokens = []; state.tagMode = 'or';
    renderTagPicker(dom, state); onFiltersChanged();
  });
  dom.mineBtn.addEventListener('click', () => { state.mine = !state.mine; updateMineUi(); onFiltersChanged(); });
  if (dom.latestBtn) dom.latestBtn.addEventListener('click', () => { state.latestPerJob = !state.latestPerJob; updateLatestUi(); onFiltersChanged(); });
  dom.limitSelect.addEventListener('change', () => {
    state.limit = clampRunLimit(dom.limitSelect.value) || defaultLimit;
    writeLimitPref(compact, jobFullName, state.limit);
    onFiltersChanged();
  });
  dom.pillsWrap.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-status-filter]');
    if (btn) { setStatusFilter(btn.dataset.statusFilter || ''); onFiltersChanged(); }
  });
  dom.searchInput.addEventListener('input', () => {
    clearTimeout(state.searchTimer);
    state.searchTimer = setTimeout(() => { state.q = dom.searchInput.value.trim(); onFiltersChanged(); }, 220);
  });
  dom.clusterBanner.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-cluster-q]');
    if (!btn) return;
    const nextQ = btn.dataset.clusterQ || '';
    state.q = state.q === nextQ ? '' : nextQ;
    dom.searchInput.value = state.q;
    onFiltersChanged();
  });

  dom.presetSelect.addEventListener('change', () => {
    const id = dom.presetSelect.value;
    dom.presetDelBtn.classList.toggle('jfs-hidden', !id);
    const p = state.presets.find((x) => x.id === id);
    if (p) { state.q = p.pattern.startsWith('regex:') ? p.pattern : `regex:${p.pattern}`; dom.searchInput.value = state.q; onFiltersChanged(); }
  });
  dom.presetSaveOpenBtn.addEventListener('click', () => {
    dom.presetNameInput.value = ''; dom.presetPatInput.value = state.q.replace(/^regex:/, '');
    dom.presetEditor.classList.remove('jfs-hidden'); dom.presetNameInput.focus();
  });
  dom.presetCancelBtn.addEventListener('click', () => dom.presetEditor.classList.add('jfs-hidden'));
  dom.presetConfirmBtn.addEventListener('click', async () => {
    const name = dom.presetNameInput.value.trim(), pattern = dom.presetPatInput.value.trim();
    if (!name || !pattern) return;
    const res = await postRunAction(savePresetEndpoint.href, { name, pattern }, rootUrl).catch(() => null);
    if (res && res.presets) syncPresetsUi(res.presets);
    dom.presetEditor.classList.add('jfs-hidden');
  });
  dom.presetDelBtn.addEventListener('click', async () => {
    const id = dom.presetSelect.value;
    if (!id) return;
    const res = await postRunAction(delPresetEndpoint.href, { id }, rootUrl).catch(() => null);
    dom.presetSelect.value = '';
    if (res && res.presets) syncPresetsUi(res.presets);
  });

  dom.pauseBtn.addEventListener('click', () => {
    state.paused = !state.paused; updateLiveBadge();
    if (state.paused) { clearTimeout(state.pollTimer); state.pollTimer = null; }
    else { fetchRuns(); }
  });
  if (dom.hideJobBtn) dom.hideJobBtn.addEventListener('click', () => {
    state.jobHidden = !state.jobHidden; writeJobHiddenPref(jobFullName, state.jobHidden);
    applyJobHiddenUi();
    if (!state.jobHidden) { fetchRuns(); }
  });
  dom.refreshBtn.addEventListener('click', () => fetchRuns());
  dom.retryBtn.addEventListener('click', () => fetchRuns());
  dom.resetBtn.addEventListener('click', () => {
    state.tagTokens = []; state.tagMode = 'or'; state.mine = false; state.latestPerJob = false; state.q = '';
    dom.searchInput.value = ''; dom.presetSelect.value = '';
    dom.presetDelBtn.classList.add('jfs-hidden');
    renderTagPicker(dom, state); updateMineUi(); updateLatestUi(); setStatusFilter(''); onFiltersChanged();
  });

  dom.runsContainer.addEventListener('click', (e) => handleActivate(e.target));
  dom.runsContainer.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') {
      const hit = e.target.closest('[data-hub-id], [data-stage-node]');
      if (hit) { e.preventDefault(); handleActivate(hit); }
    }
  });
  attachPanHandlers(dom.runsContainer);
  attachTooltipHandlers(root, dom.tipEl);

  window.addEventListener('resize', () => { if (state.zoom === 'fit') applyZoom(dom.runsContainer, state.zoom); });
  document.addEventListener('visibilitychange', () => {
    updateLiveBadge();
    if (document.hidden) { clearTimeout(state.pollTimer); state.pollTimer = null; }
    else if (!state.paused && !state.jobHidden) { fetchRuns({ background: true }); }
  });
  document.addEventListener('keydown', (e) => {
    const tag = e.target && e.target.tagName;
    if (e.key === '/' && tag !== 'INPUT' && tag !== 'TEXTAREA' && tag !== 'SELECT') {
      e.preventDefault(); dom.searchInput.focus(); dom.searchInput.select();
    } else if (e.key === 'Escape') {
      if (!dom.tagPopover.classList.contains('jfs-hidden')) closeTagPopover();
      else if (drawers.openDrawers.size > 0) drawers.closeDrawer(Array.from(drawers.openDrawers.keys()).pop());
      else if (state.tvMode) { state.tvMode = false; root.classList.remove('jfs-kiosk-mode'); if (dom.tvBtn) dom.tvBtn.classList.remove('is-active'); }
      else if (document.activeElement === dom.searchInput && dom.searchInput.value) {
        dom.searchInput.value = ''; state.q = ''; onFiltersChanged();
      }
    }
  });

  if (state.q) dom.searchInput.value = state.q;
  if (!Array.from(dom.limitSelect.options).some((o) => o.value === String(state.limit))) {
    const opt = Object.assign(document.createElement('option'), { value: String(state.limit), textContent: String(state.limit) });
    dom.limitSelect.append(opt);
  }
  dom.limitSelect.value = String(state.limit);
  setStatusFilter(state.status);
  updateMineUi();
  updateLatestUi();
  renderTagPicker(dom, state);
  updateLiveBadge();
  updateHubButtons();
  updateZoomUi();
  applyJobHiddenUi();
  if (!compact) fetchPresets(presetsEndpoint.href).then(syncPresetsUi);
  if (!state.jobHidden) { fetchRuns(); }
}

if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', createApp);
else createApp();
