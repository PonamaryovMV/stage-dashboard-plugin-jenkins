/**
 * Dashboard UI state synchronization, filter/preset controls, and global/toolbar event bindings.
 */

import {
  applyZoom, attachPanHandlers, attachTooltipHandlers, clampRunLimit, findNextGraphNode, nextZoomStep,
  postRunAction, syncSubwayRovingTabindex, writeHideQueuedPref, writeJobHiddenPref, writeLimitPref, writeTilesPref, writeUrlFilters
} from './fleet-actions.js';
import { renderTagPicker, syncSelectOptions } from './fleet-dom.js';
import { makeSvgIcon, trapFocusTab } from './fleet-log-helpers.js';

export function createFleetControls({
  root, compact, runPage, jobFullName, defaultLimit,
  endpoints, rootUrl, dom, state, drawers, reconciler, poller
}) {
  function updateLiveBadge() {
    dom.liveBadge.classList.remove('is-running', 'is-paused');
    dom.pauseBtn.classList.toggle('is-paused', state.paused);
    dom.pauseBtn.textContent = '';
    const pauseLbl = state.paused ? (state.i18n['btn.resume'] || 'Resume') : (state.i18n['btn.pause'] || 'Pause');
    dom.pauseBtn.append(
      makeSvgIcon(state.paused ? 'play' : 'pause'),
      Object.assign(document.createElement('span'), { className: 'jfs-btn-label', textContent: pauseLbl })
    );
    if (state.paused) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = state.i18n['live.paused'] || 'Paused'; }
    else if (document.hidden) { dom.liveBadge.classList.add('is-paused'); dom.liveText.textContent = state.i18n['live.hidden'] || 'Tab hidden'; }
    else if (runPage && state.initialLoaded && !state.hasRunning) { dom.liveText.textContent = state.i18n['live.completed'] || 'Completed'; }
    else if (state.hasRunning) { dom.liveBadge.classList.add('is-running'); dom.liveText.textContent = state.i18n['live.running'] || 'Live 5s'; }
    else { dom.liveText.textContent = state.i18n['live.idle'] || 'Live 15s'; }
  }

  function updateHubButtons() {
    for (const [m, b] of dom.hubButtons.entries()) b.classList.toggle('is-active', state.hubMode === m);
  }

  function updateTilesUi() {
    root.classList.toggle('jfs-tiles-mode', state.tilesMode);
    if (dom.tilesBtn) {
      dom.tilesBtn.classList.toggle('is-active', state.tilesMode);
      dom.tilesBtn.setAttribute('aria-pressed', state.tilesMode ? 'true' : 'false');
    }
  }

  function updateZoomUi() {
    const isFit = state.zoom === 'fit';
    dom.zoomFitBtn.classList.toggle('is-active', isFit);
    dom.zoomResetBtn.classList.toggle('is-active', !isFit);
    const lbl = dom.zoomResetBtn.querySelector('.jfs-btn-label');
    if (lbl) lbl.textContent = isFit ? '100%' : `${Math.round(Number(state.zoom) * 100)}%`;
    applyZoom(dom.runsContainer, state.zoom, state.tilesMode);
  }

  function syncPresetsUi(nextPresets) {
    const synced = syncSelectOptions(dom.presetSelect, nextPresets, state.presets, state.i18n['presets.label'] || 'Пресеты');
    if (synced) state.presets = synced.items;
    dom.presetDelBtn.classList.toggle('jfs-hidden', !dom.presetSelect.value);
  }

  function updateHideQueuedUi() {
    if (!dom.hideQueuedBtn) return;
    dom.hideQueuedBtn.classList.toggle('is-active', state.hideQueued);
    dom.hideQueuedBtn.setAttribute('aria-pressed', state.hideQueued ? 'true' : 'false');
  }

  function updateLoadMoreUi() {
    if (!dom.loadMoreWrap || !dom.loadMoreBtn) return;
    const show = !runPage && !state.jobHidden && (state.hasMore || state.loadingMore);
    dom.loadMoreWrap.classList.toggle('jfs-hidden', !show);
    dom.loadMoreBtn.disabled = state.loadingMore;
    const lbl = dom.loadMoreBtn.querySelector('.jfs-btn-label');
    if (lbl) lbl.textContent = state.loadingMore ? (state.i18n['btn.loadingMore'] || 'Загрузка...') : (state.i18n['btn.loadMore'] || 'Загрузить ещё');
  }

  function applyJobHiddenUi() {
    if (!dom.hideJobBtn) return;
    const hide = state.jobHidden;
    dom.hideJobBtn.querySelector('.jfs-btn-label').textContent = hide
      ? (state.i18n['btn.showJob'] || 'Show')
      : (state.i18n['btn.hideJob'] || 'Hide');
    [dom.filtersRow, dom.runsContainer, dom.hubGroup, dom.zoomGroup, dom.hideQueuedBtn, dom.pauseBtn, dom.refreshBtn, dom.loadMoreWrap]
      .filter(Boolean)
      .forEach((node) => node.classList.toggle('jfs-hidden', hide));
    if (hide) {
      dom.errorBanner.classList.add('jfs-hidden');
      if (dom.waitBanner) dom.waitBanner.classList.add('jfs-hidden');
      dom.clusterBanner.classList.add('jfs-hidden');
      dom.emptyBox.classList.add('jfs-hidden');
      clearTimeout(state.pollTimer);
      state.pollTimer = null;
    } else {
      updateLoadMoreUi();
    }
  }

  function updateMineUi() {
    dom.mineBtn.classList.toggle('is-active', state.mine);
    dom.mineBtn.setAttribute('aria-pressed', state.mine ? 'true' : 'false');
  }

  function updateLatestUi() {
    if (!dom.latestBtn) return;
    dom.latestBtn.classList.toggle('is-active', state.latestPerJob);
    dom.latestBtn.setAttribute('aria-pressed', state.latestPerJob ? 'true' : 'false');
  }

  function setStatusFilter(nextStatus) {
    state.status = nextStatus;
    for (const [id, b] of dom.pillButtons.entries()) {
      b.classList.toggle('is-active', id === state.status);
      b.setAttribute('aria-pressed', id === state.status ? 'true' : 'false');
    }
  }

  function onFiltersChanged() {
    state.extraRuns = [];
    state.hasMore = false;
    state.nextBeforeStartTime = null;
    if (!compact) writeUrlFilters({ ...state, defaultLimit });
    poller.fetchRuns();
  }

  function closeTagPopover({ restoreFocus = false } = {}) {
    if (dom.tagPopover.classList.contains('jfs-hidden')) return;
    dom.tagPopover.classList.add('jfs-hidden');
    dom.tagTriggerBtn.setAttribute('aria-expanded', 'false');
    if (restoreFocus && typeof dom.tagTriggerBtn.focus === 'function') {
      dom.tagTriggerBtn.focus();
    }
  }

  function setTagToken(tag, mode) {
    const filtered = state.tagTokens.filter((t) => t !== tag && t !== `!${tag}`);
    if (mode === 'pos') filtered.push(tag);
    else if (mode === 'neg') filtered.push(`!${tag}`);
    state.tagTokens = filtered;
    renderTagPicker(dom, state);
    onFiltersChanged();
  }

  function bindEvents() {
    const globalAbort = new AbortController();
    const { signal } = globalAbort;

    dom.hubGroup.addEventListener('click', (e) => {
      const btn = e.target.closest('[data-hub-mode]');
      if (!btn) return;
      state.hubMode = state.hubMode === btn.dataset.hubMode ? 'auto' : btn.dataset.hubMode;
      state.hubOverrides.clear();
      updateHubButtons();
      reconciler.reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
    });

    dom.zoomGroup.addEventListener('click', (e) => {
      const tilesToggle = e.target.closest('[data-a11y-tiles]');
      if (tilesToggle) {
        state.tilesMode = !state.tilesMode;
        writeTilesPref(state.tilesMode);
        updateTilesUi();
        reconciler.reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
        return;
      }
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
    if (dom.hideQueuedBtn) dom.hideQueuedBtn.addEventListener('click', () => {
      state.hideQueued = !state.hideQueued;
      writeHideQueuedPref(state.hideQueued);
      updateHideQueuedUi();
      onFiltersChanged();
    });
    if (dom.loadMoreBtn) dom.loadMoreBtn.addEventListener('click', () => poller.loadMoreRuns());
    if (dom.tvBtn) dom.tvBtn.addEventListener('click', () => {
      state.tvMode = !state.tvMode;
      root.classList.toggle('jfs-kiosk-mode', state.tvMode);
      dom.tvBtn.classList.toggle('is-active', state.tvMode);
      const lbl = dom.tvBtn.querySelector('.jfs-btn-label');
      if (lbl) lbl.textContent = state.tvMode ? (state.i18n['btn.exitTv'] || 'Exit TV') : (state.i18n['btn.tvMode'] || 'TV Mode');
      if (state.zoom === 'fit') applyZoom(dom.runsContainer, state.zoom, state.tilesMode);
    });

    dom.tagTriggerBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      const hidden = dom.tagPopover.classList.toggle('jfs-hidden');
      dom.tagTriggerBtn.setAttribute('aria-expanded', hidden ? 'false' : 'true');
      if (!hidden && dom.tagSearchInput && typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(() => dom.tagSearchInput.focus());
      }
    });
    if (dom.tagSearchInput) {
      dom.tagSearchInput.addEventListener('input', () => {
        state.tagSearch = dom.tagSearchInput.value.trim().toLowerCase();
        renderTagPicker(dom, state);
      });
    }
    dom.tagPopover.addEventListener('click', (e) => e.stopPropagation());
    dom.tagPopover.addEventListener('keydown', (e) => {
      if (e.key === 'Tab') trapFocusTab(dom.tagPopover, e);
    });
    document.addEventListener('click', (e) => {
      if (!dom.tagPicker.contains(e.target)) closeTagPopover();
    }, { signal });
    dom.tagSimpleBtn.addEventListener('click', () => { state.tagUiMode = 'simple'; renderTagPicker(dom, state); });
    dom.tagAdvBtn.addEventListener('click', () => { state.tagUiMode = 'advanced'; renderTagPicker(dom, state); });
    dom.tagOrBtn.addEventListener('click', () => {
      state.tagMode = 'or';
      renderTagPicker(dom, state);
      if (state.tagTokens.length > 1) onFiltersChanged();
    });
    dom.tagAndBtn.addEventListener('click', () => {
      state.tagMode = 'and';
      renderTagPicker(dom, state);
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
      state.tagTokens = [];
      state.tagMode = 'or';
      renderTagPicker(dom, state);
      onFiltersChanged();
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
      if (p) {
        state.q = p.pattern.startsWith('regex:') ? p.pattern : `regex:${p.pattern}`;
        dom.searchInput.value = state.q;
        onFiltersChanged();
      }
    });
    dom.presetSaveOpenBtn.addEventListener('click', () => {
      dom.presetNameInput.value = '';
      dom.presetPatInput.value = state.q.replace(/^regex:/, '');
      dom.presetEditor.classList.remove('jfs-hidden');
      dom.presetNameInput.focus();
    });
    dom.presetCancelBtn.addEventListener('click', () => dom.presetEditor.classList.add('jfs-hidden'));
    dom.presetConfirmBtn.addEventListener('click', async () => {
      const name = dom.presetNameInput.value.trim();
      const pattern = dom.presetPatInput.value.trim();
      if (!name || !pattern) return;
      const res = await postRunAction(endpoints.savePreset.href, { name, pattern }, rootUrl).catch(() => null);
      if (res && res.presets) syncPresetsUi(res.presets);
      dom.presetEditor.classList.add('jfs-hidden');
    });
    dom.presetDelBtn.addEventListener('click', async () => {
      const id = dom.presetSelect.value;
      if (!id) return;
      const res = await postRunAction(endpoints.delPreset.href, { id }, rootUrl).catch(() => null);
      dom.presetSelect.value = '';
      if (res && res.presets) syncPresetsUi(res.presets);
    });

    dom.pauseBtn.addEventListener('click', () => {
      state.paused = !state.paused;
      updateLiveBadge();
      poller.syncRunningTicker();
      if (state.paused) { clearTimeout(state.pollTimer); state.pollTimer = null; }
      else { poller.fetchRuns(); }
    });
    if (dom.hideJobBtn) dom.hideJobBtn.addEventListener('click', () => {
      state.jobHidden = !state.jobHidden;
      writeJobHiddenPref(jobFullName, state.jobHidden);
      applyJobHiddenUi();
      if (!state.jobHidden) { poller.fetchRuns(); }
    });
    dom.refreshBtn.addEventListener('click', () => poller.fetchRuns());
    dom.retryBtn.addEventListener('click', () => {
      if (state.authExpired) {
        if (typeof window !== 'undefined' && window.location && typeof window.location.reload === 'function') {
          window.location.reload();
        }
        return;
      }
      poller.fetchRuns();
    });
    dom.resetBtn.addEventListener('click', () => {
      state.tagTokens = [];
      state.tagMode = 'or';
      state.tagSearch = '';
      state.mine = false;
      state.latestPerJob = false;
      state.hideQueued = false;
      writeHideQueuedPref(false);
      state.q = '';
      if (dom.tagSearchInput) dom.tagSearchInput.value = '';
      dom.searchInput.value = '';
      dom.presetSelect.value = '';
      dom.presetDelBtn.classList.add('jfs-hidden');
      renderTagPicker(dom, state);
      updateMineUi();
      updateLatestUi();
      updateHideQueuedUi();
      setStatusFilter('');
      onFiltersChanged();
    });
    dom.emptyBox.addEventListener('click', (e) => {
      const btn = e.target && typeof e.target.closest === 'function' ? e.target.closest('[data-empty-action]') : null;
      if (!btn) return;
      const action = btn.dataset.emptyAction;
      if (action === 'clear-status') {
        setStatusFilter('');
        onFiltersChanged();
      } else if (action === 'clear-search') {
        state.q = '';
        dom.searchInput.value = '';
        dom.presetSelect.value = '';
        dom.presetDelBtn.classList.add('jfs-hidden');
        onFiltersChanged();
      } else if (action === 'clear-mine') {
        state.mine = false;
        updateMineUi();
        onFiltersChanged();
      } else if (action === 'show-queued') {
        state.hideQueued = false;
        writeHideQueuedPref(false);
        updateHideQueuedUi();
        onFiltersChanged();
      } else if (action === 'refresh') {
        poller.fetchRuns();
      } else if (action === 'start-build') {
        poller.triggerFirstBuild(btn);
      }
    });

    dom.runsContainer.addEventListener('click', (e) => reconciler.handleActivate(e.target));
    dom.runsContainer.addEventListener('focusin', (e) => {
      const hit = e.target && typeof e.target.closest === 'function' ? e.target.closest('.jfs-node-hit') : null;
      const svg = hit ? hit.closest('svg') : null;
      if (hit && svg) syncSubwayRovingTabindex(svg, hit);
    });
    dom.runsContainer.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        const hit = e.target.closest('[data-hub-id], [data-stage-node]');
        if (hit) { e.preventDefault(); reconciler.handleActivate(hit); }
        return;
      }
      if (e.key === 'ArrowRight' || e.key === 'ArrowLeft' || e.key === 'ArrowDown' || e.key === 'ArrowUp' || e.key === 'Home' || e.key === 'End') {
        const hit = e.target && typeof e.target.closest === 'function' ? e.target.closest('.jfs-node-hit') : null;
        const svg = hit ? hit.closest('svg') : null;
        if (!hit || !svg) return;
        const next = findNextGraphNode(Array.from(svg.querySelectorAll('.jfs-node-hit')), hit, e.key);
        if (next) {
          e.preventDefault();
          syncSubwayRovingTabindex(svg, next);
          if (typeof next.focus === 'function') next.focus();
        }
      }
    });
    attachPanHandlers(dom.runsContainer);
    attachTooltipHandlers(root, dom.tipEl);

    window.addEventListener('resize', () => {
      if (state.zoom === 'fit') applyZoom(dom.runsContainer, state.zoom, state.tilesMode);
    }, { signal });
    document.addEventListener('visibilitychange', () => {
      updateLiveBadge();
      poller.syncRunningTicker();
      if (document.hidden) { clearTimeout(state.pollTimer); state.pollTimer = null; }
      else if (!state.paused && !state.jobHidden) { poller.fetchRuns({ background: true }); }
    }, { signal });
    document.addEventListener('keydown', (e) => {
      const tag = e.target && e.target.tagName;
      if (e.key === '/' && tag !== 'INPUT' && tag !== 'TEXTAREA' && tag !== 'SELECT') {
        e.preventDefault();
        dom.searchInput.focus();
        dom.searchInput.select();
      } else if (e.key === 'Escape') {
        if (!dom.tagPopover.classList.contains('jfs-hidden')) {
          e.preventDefault();
          closeTagPopover({ restoreFocus: true });
        }
        else if (drawers.openDrawers.size > 0) drawers.closeDrawer(Array.from(drawers.openDrawers.keys()).pop());
        else if (state.tvMode) {
          state.tvMode = false;
          root.classList.remove('jfs-kiosk-mode');
          if (dom.tvBtn) {
            dom.tvBtn.classList.remove('is-active');
            const lbl = dom.tvBtn.querySelector('.jfs-btn-label');
            if (lbl) lbl.textContent = state.i18n['btn.tvMode'] || 'TV Mode';
          }
        } else if (document.activeElement === dom.searchInput && dom.searchInput.value) {
          dom.searchInput.value = '';
          state.q = '';
          onFiltersChanged();
        }
      }
    }, { signal });

    return () => globalAbort.abort();
  }

  return {
    ui: {
      updateLiveBadge, updateHubButtons, updateTilesUi, updateZoomUi, syncPresetsUi,
      updateHideQueuedUi, updateLoadMoreUi, applyJobHiddenUi, updateMineUi, updateLatestUi,
      setStatusFilter, closeTagPopover, setTagToken, onFiltersChanged
    },
    bindEvents
  };
}
