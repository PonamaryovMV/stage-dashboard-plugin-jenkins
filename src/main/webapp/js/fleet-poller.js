/**
 * Polling, pagination, live duration ticker, and run action requests (abort/rebuild).
 */

import { applyI18nToShell, openRebuildModal, postRunAction } from './fleet-actions.js';
import { openCompareModal } from './fleet-compare-modal.js';
import { renderClusterBanner, renderTagPicker, resolveAvailableTags } from './fleet-dom.js';
import { formatDuration } from './subway-geometry.js';

export const POLL_RUNNING_MS = 5000;
export const POLL_IDLE_MS = 15000;

export function createFleetPoller({ endpoints, rootUrl, compact, runPage, dom, state, drawers, reconciler, ui }) {
  function syncRunningTicker() {
    const shouldTick = state.hasRunning && !state.paused && !document.hidden && !state.jobHidden;
    if (!shouldTick) {
      if (state.tickerTimer) {
        clearInterval(state.tickerTimer);
        state.tickerTimer = null;
      }
      return;
    }
    if (state.tickerTimer) return;
    state.tickerTimer = setInterval(() => {
      const now = Date.now();
      for (const durEl of dom.runsContainer.querySelectorAll('.jfs-run-dur[data-start-ms]')) {
        const startMs = Number(durEl.dataset.startMs);
        if (Number.isFinite(startMs) && startMs > 0) {
          durEl.textContent = `${formatDuration(Math.max(0, now - startMs))}…`;
        }
      }
    }, 1000);
  }

  function isAuthExpiredResponse(resp) {
    if (!resp) return false;
    if (resp.status === 401 || resp.status === 403) return true;
    const ct = resp.headers && typeof resp.headers.get === 'function' ? (resp.headers.get('content-type') || '') : '';
    return Boolean(resp.ok && ct && !ct.toLowerCase().includes('json') && ct.toLowerCase().includes('html'));
  }

  function isAuthExpiredError(err) {
    return Boolean(err && (err.authExpired || /\bHTTP\s+(401|403)\b/i.test(String(err.message || ''))));
  }

  function setRetryBtnLabel(text) {
    if (!dom.retryBtn) return;
    const lbl = dom.retryBtn.querySelector('.jfs-btn-label') || dom.retryBtn;
    lbl.textContent = text;
  }

  function isRuLocale() {
    const lang = (typeof document !== 'undefined' && document.documentElement && document.documentElement.lang)
      || (typeof navigator !== 'undefined' && navigator.language)
      || '';
    return /^ru\b/i.test(lang);
  }

  function clearErrorBanner() {
    state.authExpired = false;
    dom.errorBanner.classList.add('jfs-hidden');
    dom.errorBanner.classList.remove('is-auth-expired');
    setRetryBtnLabel(state.i18n['btn.retry'] || 'Retry');
  }

  function showErrorBanner(fallbackMessage, err) {
    const authExpired = isAuthExpiredError(err);
    state.authExpired = authExpired;
    dom.errorBanner.classList.toggle('is-auth-expired', authExpired);
    if (authExpired) {
      const ru = isRuLocale();
      dom.errorText.textContent = state.i18n['error.sessionExpired']
        || (ru
          ? 'Сессия авторизации истекла. Обновите страницу, чтобы продолжить.'
          : 'Your session has expired. Reload the page to continue.');
      setRetryBtnLabel(state.i18n['btn.reloadPage'] || (ru ? 'Обновить страницу' : 'Reload page'));
    } else {
      dom.errorText.textContent = fallbackMessage;
      setRetryBtnLabel(state.i18n['btn.retry'] || 'Retry');
    }
    dom.errorBanner.classList.remove('jfs-hidden');
  }

  function scheduleNextPoll() {
    clearTimeout(state.pollTimer);
    if (state.paused || state.jobHidden || state.authExpired || document.hidden || (runPage && state.initialLoaded && !state.hasRunning)) {
      state.pollTimer = null;
      return;
    }
    const delay = state.hasRunning ? POLL_RUNNING_MS : POLL_IDLE_MS;
    state.pollTimer = setTimeout(() => fetchRuns({ background: true }), delay);
  }

  function buildRunsUrl({ background = false, beforeStartTime = null, offset = 0 } = {}) {
    const url = new URL(endpoints.runs.href);
    if (state.tagTokens.length > 0) {
      url.searchParams.set('tag', state.tagTokens.join(','));
      url.searchParams.set('tagMode', state.tagMode);
    }
    if (state.mine) url.searchParams.set('mine', 'true');
    if (state.latestPerJob) url.searchParams.set('latestPerJob', 'true');
    if (state.hideQueued) url.searchParams.set('hideQueued', 'true');
    if (state.status) url.searchParams.set('status', state.status);
    if (state.q) url.searchParams.set('q', state.q);
    url.searchParams.set('limit', String(state.limit));
    if (beforeStartTime) url.searchParams.set('beforeStartTime', String(beforeStartTime));
    if (offset > 0) url.searchParams.set('offset', String(offset));
    if (state.initialLoaded || beforeStartTime || offset > 0) url.searchParams.set('includeI18n', 'false');
    if (background && !beforeStartTime && offset === 0 && state.lastRev > 0) {
      url.searchParams.set('sinceRev', String(state.lastRev));
    }
    return url;
  }

  function mergePageAndExtra(page1Runs) {
    if (state.extraRuns.length === 0) return page1Runs;
    const seen = new Set(page1Runs.map((r) => r.uid));
    return [...page1Runs, ...state.extraRuns.filter((r) => !seen.has(r.uid))];
  }

  async function fetchRuns(opts = {}) {
    if (state.jobHidden) return;
    if (state.abortCtrl) state.abortCtrl.abort();
    const ctrl = new AbortController();
    state.abortCtrl = ctrl;

    const url = buildRunsUrl({ background: opts.background });
    try {
      const resp = await fetch(url.toString(), {
        method: 'GET',
        headers: { Accept: 'application/json' },
        credentials: 'same-origin',
        signal: ctrl.signal
      });
      if (resp.status === 304) {
        ui.updateLiveBadge();
        drawers.liveTail();
        return;
      }
      if (isAuthExpiredResponse(resp)) {
        const authErr = new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
        authErr.authExpired = true;
        throw authErr;
      }
      if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
      const data = await resp.json();
      state.initialLoaded = true;
      const page1Runs = Array.isArray(data.runs) ? data.runs : [];
      if (state.extraRuns.length === 0) {
        state.hasMore = Boolean(data.hasMore);
        state.nextBeforeStartTime = data.nextBeforeStartTime || null;
      }
      const mergedRuns = mergePageAndExtra(page1Runs);
      state.hasRunning = Boolean(data.hasRunning) || state.extraRuns.some((r) => r.building);
      if (Number.isFinite(Number(data.rev))) state.lastRev = Number(data.rev);
      if (data.i18n && Object.keys(data.i18n).length > 0) {
        state.i18n = data.i18n;
        applyI18nToShell(dom, state.i18n, state);
      }
      clearErrorBanner();
      if (!runPage) {
        state.tags = resolveAvailableTags(data, mergedRuns);
        renderTagPicker(dom, state);
      }
      if (!compact) {
        renderClusterBanner(dom.clusterBanner, data.clusters, state.q, state.i18n);
      }
      reconciler.reconcileRuns(mergedRuns);
      if (state.pendingPermalink && drawers.openByPermalink(state.pendingPermalink)) {
        state.pendingPermalink = null;
      }
      ui.updateLoadMoreUi();
      ui.updateLiveBadge();
      syncRunningTicker();
      drawers.liveTail();
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      showErrorBanner(
        `${state.i18n['error.loadRuns'] || 'Failed to load pipeline runs'}: ${err.message || state.i18n['error.network'] || 'Network error'}`,
        err
      );
      if (!state.initialLoaded) dom.emptyBox.classList.add('jfs-hidden');
    } finally {
      if (state.abortCtrl === ctrl) {
        state.abortCtrl = null;
        scheduleNextPoll();
      }
    }
  }

  async function loadMoreRuns() {
    if (state.loadingMore || !state.hasMore || state.jobHidden) return;
    state.loadingMore = true;
    ui.updateLoadMoreUi();
    const curRuns = Array.from(state.runsByUid.values(), (v) => v.run);
    const nonQueuedCount = curRuns.filter((r) => !r.queued).length;
    const url = state.nextBeforeStartTime
      ? buildRunsUrl({ beforeStartTime: state.nextBeforeStartTime })
      : buildRunsUrl({ offset: nonQueuedCount });
    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin' });
      if (isAuthExpiredResponse(resp)) {
        const authErr = new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
        authErr.authExpired = true;
        throw authErr;
      }
      if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
      const data = await resp.json();
      const nextBatch = Array.isArray(data.runs) ? data.runs : [];
      const seen = new Set(curRuns.map((r) => r.uid));
      const added = nextBatch.filter((r) => !seen.has(r.uid));
      state.extraRuns = [...state.extraRuns, ...added];
      state.hasMore = Boolean(data.hasMore) && added.length > 0;
      state.nextBeforeStartTime = data.nextBeforeStartTime || null;
      const allRuns = [...curRuns, ...added];
      if (!runPage) {
        state.tags = resolveAvailableTags(data, allRuns);
        renderTagPicker(dom, state);
      }
      reconciler.reconcileRuns(allRuns);
    } catch (err) {
      showErrorBanner(
        `${state.i18n['error.loadMore'] || 'Failed to load more runs'}: ${err.message || state.i18n['error.network'] || 'Network error'}`,
        err
      );
    } finally {
      state.loadingMore = false;
      ui.updateLoadMoreUi();
    }
  }

  async function triggerRunAction(btn) {
    const action = btn.dataset.action;
    if (action === 'compare') {
      await openCompareModal({
        compareEndpoint: endpoints.compare.href,
        job: btn.dataset.job,
        build: btn.dataset.build,
        i18n: state.i18n,
        onError: (err) => {
          showErrorBanner(
            `${state.i18n['error.actionFailed'] || 'Action failed'} (compare): ${err.message || state.i18n['error.requestFailed'] || 'Request failed'}`,
            err
          );
        }
      });
      return;
    }
    if (action === 'rebuild' && btn.dataset.hasParams === '1') {
      const lbl = btn.querySelector('.jfs-btn-label') || btn;
      const origText = lbl.textContent;
      btn.disabled = true;
      lbl.textContent = state.i18n['rebuild.loading'] || 'Loading parameters...';
      try {
        await openRebuildModal({
          paramsEndpoint: endpoints.rebuildParams.href,
          rebuildEndpoint: endpoints.rebuild.href,
          job: btn.dataset.job,
          build: btn.dataset.build,
          rootUrl,
          i18n: state.i18n,
          onSuccess: () => fetchRuns(),
          onError: (err) => {
            showErrorBanner(
              `${state.i18n['error.actionFailed'] || 'Action failed'} (rebuild): ${err.message || state.i18n['error.requestFailed'] || 'Request failed'}`,
              err
            );
          }
        });
      } finally {
        btn.disabled = false;
        lbl.textContent = origText;
      }
      return;
    }
    const endpoint = action === 'abort' ? endpoints.abort.href : endpoints.rebuild.href;
    const lbl = btn.querySelector('.jfs-btn-label') || btn;
    const origText = lbl.textContent;
    btn.disabled = true;
    lbl.textContent = action === 'abort'
      ? (state.i18n['action.stopping'] || 'Stopping…')
      : (state.i18n['action.starting'] || 'Starting…');
    try {
      await postRunAction(endpoint, { job: btn.dataset.job, build: btn.dataset.build, queueId: btn.dataset.queueId }, rootUrl);
      await fetchRuns();
    } catch (err) {
      showErrorBanner(
        `${state.i18n['error.actionFailed'] || 'Action failed'} (${action}): ${err.message || state.i18n['error.requestFailed'] || 'Request failed'}`,
        err
      );
    } finally {
      btn.disabled = false;
      lbl.textContent = origText;
    }
  }

  function stopTimers() {
    clearTimeout(state.pollTimer);
    state.pollTimer = null;
    clearInterval(state.tickerTimer);
    state.tickerTimer = null;
    clearTimeout(state.searchTimer);
    state.searchTimer = null;
    if (state.abortCtrl) {
      state.abortCtrl.abort();
      state.abortCtrl = null;
    }
  }

  return { syncRunningTicker, scheduleNextPoll, buildRunsUrl, fetchRuns, loadMoreRuns, triggerRunAction, stopTimers };
}
