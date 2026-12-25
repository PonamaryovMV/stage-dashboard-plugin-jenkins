/**
 * Jenkins Fleet Stages Dashboard controller entry point.
 * Bootstraps state, endpoints, DOM shell, and wires poller, reconciler, and controls.
 */

import {
  clampRunLimit, createDrawerManager, fetchPresets,
  readHideQueuedPref, readJobHiddenPref, readLimitPref, readTilesPref, readUrlFilters, readWaitTableOpenPref
} from './fleet-actions.js';
import { createFleetControls } from './fleet-controls.js';
import { buildDashboardShell, renderTagPicker } from './fleet-dom.js';
import { parseLogPermalink } from './fleet-log-helpers.js';
import { createFleetPoller } from './fleet-poller.js';
import { createRunsReconciler } from './fleet-reconcile.js';

export function createApp(options = {}) {
  const root = options.root || (typeof document !== 'undefined' ? document.getElementById('jfs-root') : null);
  if (!root) return null;

  const apiRunsAttr = root.dataset.apiRuns || 'api/runs';
  const apiBaseAttr = apiRunsAttr.replace(/runs$/, '');
  const rootUrl = root.dataset.rootUrl || '';
  const pageTitle = root.dataset.title || 'Fleet Stages';
  const compact = root.dataset.compact === 'true';
  const runPage = root.dataset.runPage === 'true';
  const jobFullName = root.dataset.jobFullName || '';
  const jobMeta = {
    jobFullName,
    jobUrl: root.dataset.jobUrl || '',
    canBuild: root.dataset.canBuild === 'true',
    parameterized: root.dataset.jobParameterized === 'true',
    canConfigure: root.dataset.canConfigure === 'true'
  };
  const defaultLimit = clampRunLimit(root.dataset.limit) || 5;
  const rawThreshold = root.dataset.parallelThreshold;
  const parallelThreshold = (rawThreshold !== undefined && rawThreshold !== '' && Number.isFinite(Number(rawThreshold)))
    ? Math.max(0, Math.min(100, Math.round(Number(rawThreshold))))
    : 6;
  const initFilters = compact
    ? { tagTokens: [], tagMode: 'or', mine: false, latestPerJob: false, hideQueued: null, status: '', q: '', limit: null }
    : readUrlFilters();
  const initialLimit = initFilters.limit || readLimitPref(compact, jobFullName) || defaultLimit;

  const baseDir = window.location.pathname.endsWith('/') ? window.location.pathname : `${window.location.pathname}/`;
  const originBase = window.location.origin + baseDir;
  const endpoints = {
    runs: new URL(apiRunsAttr, originBase),
    stageLog: new URL(`${apiBaseAttr}stage-log`, originBase),
    abort: new URL(`${apiBaseAttr}abort`, originBase),
    rebuild: new URL(`${apiBaseAttr}rebuild`, originBase),
    rebuildParams: new URL(`${apiBaseAttr}rebuild-params`, originBase),
    compare: new URL(`${apiBaseAttr}compare`, originBase),
    presets: new URL(`${apiBaseAttr}presets`, originBase),
    savePreset: new URL(`${apiBaseAttr}save-preset`, originBase),
    delPreset: new URL(`${apiBaseAttr}delete-preset`, originBase)
  };
  const fullViewHref = (!runPage && apiRunsAttr === 'fleet-stages/api/runs')
    ? new URL('fleet-stages/', originBase).pathname : null;

  const dom = buildDashboardShell(root, pageTitle, { compact, fullViewHref, runPage });
  const runsByUid = new Map();
  let state;
  const drawers = createDrawerManager(endpoints.stageLog, runsByUid, () => (state ? state.i18n : {}));
  const initAdv = initFilters.tagMode === 'and' || initFilters.tagTokens.some((t) => t.startsWith('!'));

  state = {
    tagTokens: initFilters.tagTokens,
    tagMode: initFilters.tagMode,
    tagUiMode: initAdv ? 'advanced' : 'simple',
    tagSearch: '',
    mine: initFilters.mine,
    latestPerJob: initFilters.latestPerJob,
    hideQueued: initFilters.hideQueued !== null ? initFilters.hideQueued : readHideQueuedPref(),
    waitFilterLabel: '',
    waitTableOpen: readWaitTableOpenPref(),
    status: initFilters.status,
    q: initFilters.q,
    limit: initialLimit,
    extraRuns: [],
    hasMore: false,
    nextBeforeStartTime: null,
    loadingMore: false,
    paused: false,
    hasRunning: false,
    jobHidden: compact && !runPage && readJobHiddenPref(jobFullName),
    densityCompact: false,
    tvMode: false,
    tilesMode: readTilesPref(),
    i18n: {},
    lastRev: 0,
    tags: [],
    presets: [],
    runsByUid,
    hubOverrides: new Map(),
    viewModes: new Map(),
    hubMode: 'auto',
    parallelThreshold,
    zoom: 1,
    pollTimer: null,
    tickerTimer: null,
    searchTimer: null,
    abortCtrl: null,
    initialLoaded: false,
    authExpired: false,
    pendingPermalink: parseLogPermalink(window.location.search)
  };

  let poller;
  const reconciler = createRunsReconciler({
    rootUrl, runPage, jobMeta, dom, state, drawers,
    onTriggerAction: (btn) => poller.triggerRunAction(btn)
  });
  const ui = {};
  poller = createFleetPoller({
    endpoints, rootUrl, compact, runPage, jobMeta, dom, state, drawers, reconciler, ui
  });
  const controls = createFleetControls({
    root, compact, runPage, jobFullName, defaultLimit, endpoints, rootUrl, dom, state, drawers, reconciler, poller
  });
  Object.assign(ui, controls.ui);
  const unbind = controls.bindEvents();

  if (state.q) dom.searchInput.value = state.q;
  if (!Array.from(dom.limitSelect.options).some((o) => o.value === String(state.limit))) {
    const opt = Object.assign(document.createElement('option'), { value: String(state.limit), textContent: String(state.limit) });
    dom.limitSelect.append(opt);
  }
  dom.limitSelect.value = String(state.limit);
  ui.setStatusFilter(state.status);
  ui.updateMineUi();
  ui.updateLatestUi();
  ui.updateHideQueuedUi();
  ui.updateLoadMoreUi();
  renderTagPicker(dom, state);
  ui.updateLiveBadge();
  ui.updateHubButtons();
  ui.updateTilesUi();
  ui.updateZoomUi();
  ui.applyJobHiddenUi();

  if (!compact) fetchPresets(endpoints.presets.href).then(ui.syncPresetsUi);
  if (!state.jobHidden) poller.fetchRuns();

  return {
    state,
    dom,
    drawers,
    poller,
    reconciler,
    ui,
    destroy() {
      poller.stopTimers();
      unbind();
    }
  };
}

if (typeof document !== 'undefined') {
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => createApp());
  else createApp();
}
