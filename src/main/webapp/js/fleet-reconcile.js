/**
 * Run-card DOM reconciliation, scroll/drawer preservation, and graph activation handlers.
 */

import { applyZoom, showStageDescriptionPopover, syncSubwayRovingTabindex } from './fleet-actions.js';
import { buildRunCardElement, computeRunSignature, renderCardGraphHtml } from './fleet-dom.js';
import { formatDuration } from './subway-geometry.js';

function captureScrollPositions(runsByUid) {
  const saved = new Map();
  for (const [uid, entry] of runsByUid.entries()) {
    const wrap = entry.el.querySelector('.jfs-graph-wrap');
    const logUnified = entry.el.querySelector('.jfs-log-unified');
    if ((wrap && (wrap.scrollLeft || wrap.scrollTop)) || (logUnified && (logUnified.scrollTop || logUnified.scrollLeft))) {
      saved.set(uid, {
        left: wrap ? wrap.scrollLeft : 0,
        top: wrap ? wrap.scrollTop : 0,
        logTop: logUnified ? logUnified.scrollTop : 0,
        logLeft: logUnified ? logUnified.scrollLeft : 0
      });
    }
  }
  return saved;
}

function restoreScrollPositions(runsByUid, savedScrolls, preservedLogUids) {
  for (const [uid, pos] of savedScrolls.entries()) {
    const entry = runsByUid.get(uid);
    if (!entry) continue;
    const wrap = entry.el.querySelector('.jfs-graph-wrap');
    if (wrap) {
      wrap.scrollLeft = pos.left;
      wrap.scrollTop = pos.top;
    }
    if (preservedLogUids && preservedLogUids.has(uid)) continue;
    const logUnified = entry.el.querySelector('.jfs-log-unified');
    if (logUnified && (pos.logTop || pos.logLeft)) {
      logUnified.scrollTop = pos.logTop;
      logUnified.scrollLeft = pos.logLeft;
    }
  }
}

export function createRunsReconciler({ rootUrl, runPage, dom, state, drawers, onTriggerAction }) {
  function reconcileRuns(runs) {
    const savedScrolls = captureScrollPositions(state.runsByUid);
    const preservedLogUids = new Set();

    const nextUids = new Set(runs.map((r) => r.uid));
    for (const [uid, entry] of state.runsByUid.entries()) {
      if (!nextUids.has(uid)) {
        entry.el.remove();
        state.runsByUid.delete(uid);
        drawers.closeDrawer(uid);
      }
    }

    runs.forEach((run, index) => {
      const vm = state.viewModes.get(run.uid) || 'subway';
      const sig = computeRunSignature(run, state.hubOverrides, state.hubMode, vm, state.i18n, state.tilesMode);
      const existing = state.runsByUid.get(run.uid);
      let cardEl;
      if (existing && existing.sig === sig) {
        cardEl = existing.el;
        existing.run = run;
        if (run.building) {
          const durEl = cardEl.querySelector('.jfs-run-dur');
          if (durEl) {
            durEl.textContent = `${formatDuration(run.durationMillis)}…`;
            if (run.startTimeMillis > 0) durEl.dataset.startMs = String(run.startTimeMillis);
          }
        }
        const open = drawers.openDrawers.get(run.uid);
        if (open && open.drawer.el.parentElement === existing.el) {
          preservedLogUids.add(run.uid);
        }
      } else {
        cardEl = buildRunCardElement(run, state.hubOverrides, rootUrl, state.hubMode, vm, state.i18n, { runPage, tilesMode: state.tilesMode });
        syncSubwayRovingTabindex(cardEl);
        const open = drawers.openDrawers.get(run.uid);
        const drawerEl = open && open.drawer.el;
        if (existing && drawerEl && drawerEl.parentElement === existing.el) {
          // Keep existing card and drawer mounted so .jfs-log-unified scroll & input focus are never reset.
          preservedLogUids.add(run.uid);
          for (const child of Array.from(existing.el.children)) {
            if (child !== drawerEl) child.remove();
          }
          while (cardEl.firstElementChild) existing.el.insertBefore(cardEl.firstElementChild, drawerEl);
          cardEl = existing.el;
        } else {
          if (existing) existing.el.replaceWith(cardEl);
          if (open) {
            cardEl.classList.add('has-open-log');
            cardEl.append(drawerEl);
          }
        }
        state.runsByUid.set(run.uid, { sig, el: cardEl, run });
      }
      if (dom.runsContainer.children[index] !== cardEl) {
        dom.runsContainer.insertBefore(cardEl, dom.runsContainer.children[index] || null);
      }
    });

    const hasFilters = Boolean(state.tagTokens.length > 0 || state.mine || state.status || state.q);
    if (runs.length === 0) {
      dom.emptyText.textContent = hasFilters
        ? (state.i18n['empty.noMatch'] || 'No pipeline runs match the active filters.')
        : (state.i18n['empty.noRuns'] || 'No pipeline runs indexed in this scope yet.');
      dom.resetBtn.classList.toggle('jfs-hidden', !hasFilters);
      dom.emptyBox.classList.remove('jfs-hidden');
    } else {
      dom.emptyBox.classList.add('jfs-hidden');
    }
    applyZoom(dom.runsContainer, state.zoom, state.tilesMode);

    if (savedScrolls.size > 0) {
      restoreScrollPositions(state.runsByUid, savedScrolls, preservedLogUids);
      if (typeof requestAnimationFrame === 'function') {
        requestAnimationFrame(() => restoreScrollPositions(state.runsByUid, savedScrolls, preservedLogUids));
      }
    }
  }

  function handleHubToggle(hubEl) {
    const hubId = hubEl.dataset.hubId;
    const cardEl = hubEl.closest('[data-run-uid]');
    const uid = cardEl && cardEl.dataset.runUid;
    const entry = uid ? state.runsByUid.get(uid) : null;
    if (!hubId || !entry) return;

    const wrap = entry.el.querySelector('.jfs-graph-wrap');
    const prevScrollLeft = wrap ? wrap.scrollLeft : 0;
    const prevScrollTop = wrap ? wrap.scrollTop : 0;
    const hubOffsetX = wrap ? (hubEl.getBoundingClientRect().left - wrap.getBoundingClientRect().left) : null;

    const wasFocused = typeof document !== 'undefined' && document.activeElement === hubEl;
    state.hubOverrides.set(hubId, hubEl.getAttribute('aria-expanded') !== 'true');
    const vm = state.viewModes.get(uid) || 'subway';
    if (!wrap) {
      reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
      return;
    }

    wrap.innerHTML = renderCardGraphHtml(entry.run, state.hubOverrides, rootUrl, state.hubMode, vm, state.tilesMode, state.i18n);
    const newHub = Array.from(wrap.querySelectorAll('[data-hub-id]')).find((el) => el.dataset.hubId === hubId) || null;
    syncSubwayRovingTabindex(wrap, newHub);
    if (wasFocused && newHub && typeof newHub.focus === 'function') newHub.focus();
    entry.sig = computeRunSignature(entry.run, state.hubOverrides, state.hubMode, vm, state.i18n, state.tilesMode);
    applyZoom(entry.el, state.zoom, state.tilesMode);

    const restoreHubScroll = () => {
      if (!wrap.isConnected) return;
      let targetLeft = prevScrollLeft;
      if (hubOffsetX !== null) {
        const newHub = Array.from(wrap.querySelectorAll('[data-hub-id]')).find((el) => el.dataset.hubId === hubId);
        if (newHub) {
          const curOffsetX = newHub.getBoundingClientRect().left - wrap.getBoundingClientRect().left;
          targetLeft = Math.max(0, wrap.scrollLeft + (curOffsetX - hubOffsetX));
        }
      }
      wrap.scrollLeft = targetLeft;
      wrap.scrollTop = prevScrollTop;
    };
    restoreHubScroll();
    if (typeof requestAnimationFrame === 'function') {
      requestAnimationFrame(restoreHubScroll);
    }
  }

  function handleActivate(target) {
    const helpBtn = target.closest('[data-stage-help]');
    if (helpBtn) {
      showStageDescriptionPopover(helpBtn, helpBtn.dataset.stageName || '', helpBtn.dataset.stageDesc || '', state.i18n);
      return;
    }
    const viewBtn = target.closest('[data-view-mode]');
    if (viewBtn) {
      state.viewModes.set(viewBtn.dataset.uid, viewBtn.dataset.viewMode);
      reconcileRuns(Array.from(state.runsByUid.values(), (v) => v.run));
      return;
    }
    const actionBtn = target.closest('[data-action]');
    if (actionBtn) {
      onTriggerAction(actionBtn);
      return;
    }
    const hubEl = target.closest('[data-hub-id]');
    if (hubEl) {
      handleHubToggle(hubEl);
      return;
    }
    if (target.closest('a')) return;
    const stageEl = target.closest('[data-stage-node]');
    if (stageEl) drawers.openInspector(stageEl);
  }

  return { reconcileRuns, handleActivate };
}
