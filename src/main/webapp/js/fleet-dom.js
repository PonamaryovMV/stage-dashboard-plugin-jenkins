/**
 * DOM construction, URL sanitization, and run signature helpers for Fleet Stages.
 */

import { normalizeStatus } from './icon-pack-c.js';
import { formatDuration, isArgoExpanded, isHubExpanded, renderSubwaySvg } from './subway-renderer.js';
import { DEFAULT_PARALLEL_COLLAPSE_THRESHOLD, hasRunWaitBadge, isParallelGroupExpanded } from './subway-geometry.js';
import { collectActiveWaits } from './fleet-wait-banner.js';
import { renderTilesHtml } from './tiles-renderer.js';
import { renderTimelineSvg } from './timeline-renderer.js';
import { el, makeSvgIcon } from './fleet-log-helpers.js';

export const STATUS_FILTERS = [
  { id: '', label: 'All' },
  { id: 'RUNNING', label: 'Running' },
  { id: 'FAILED', label: 'Failed' },
  { id: 'UNSTABLE', label: 'Unstable' },
  { id: 'SUCCESS', label: 'Success' }
];

export { el };

export function safeJenkinsUrl(rawUrl, rootUrl) {
  if (!rawUrl) return null;
  const trimmed = String(rawUrl).trim();
  if (!trimmed || trimmed.startsWith('//') || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(trimmed)) return null;
  if (trimmed.startsWith('/')) return trimmed;
  const base = String(rootUrl || '').trim().replace(/\/+$/, '');
  if (base && (base.startsWith('//') || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(base))) return null;
  return `${base}/${trimmed.replace(/^\/+/, '')}`;
}

export function safeExternalUrl(rawUrl) {
  if (!rawUrl) return null;
  const trimmed = String(rawUrl).trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
      return parsed.href;
    }
  } catch {
    return null;
  }
  return null;
}

function formatStartTime(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function extractUserFallback(causeSummary) {
  if (!causeSummary) return '';
  const m = /^Started by user\s+(.+)$/i.exec(String(causeSummary).trim());
  return m ? m[1].trim() : '';
}

function stageSig(s, runUid, idxKey, hubOverrides, hubMode, depth = 0) {
  const noteSig = s.note ? `${s.note.title || ''}:${s.note.text || ''}:${s.note.tone || ''}` : '';
  const stDur = normalizeStatus(s.status) === 'RUNNING' ? '' : s.durationMillis;
  const waitSig = s.waiting ? 'W' : ((Number(s.pauseMillis) || 0) >= 5000 ? s.pauseMillis : 0);
  const base = `${s.nodeId}:${s.status}:${s.startTimeMillis || 0}:${stDur}:${s.errorSummary || ''}:${s.nodeName || ''}:${s.description || ''}:${s.overflowCount || 0}:${noteSig}:${waitSig}:${s.waitReason || ''}:${s.waitTarget || ''}`;
  if (depth >= 5) return base;
  const pbs = Array.isArray(s.parallelBranches) ? s.parallelBranches : [];
  const ds = Array.isArray(s.downstream) ? s.downstream : [];
  if (!pbs.length && !ds.length) return base;
  const exp = isHubExpanded(runUid, s, idxKey, hubOverrides, hubMode, depth) ? '1' : '0';
  const pExp = pbs.length > 0 && isParallelGroupExpanded(runUid, s, idxKey, hubOverrides, hubMode) ? '1' : '0';
  const pbSig = pbs.map((pb, pIdx) => `${pb.name || ''}:${pb.status || ''}[${(pb.stages || []).map((cs, cIdx) => stageSig(cs, runUid, `${depth + 1}:${pIdx}:${cIdx}`, hubOverrides, hubMode, depth + 1)).join(',')}]`).join(';');
  const dsSig = ds.map((d) => `${d.buildNumber}:${d.buildDisplayName || ''}:${d.status}:${d.startTimeMillis || 0}:${normalizeStatus(d.status) === 'RUNNING' ? '' : d.durationMillis}:${d.restricted ? 1 : 0}[${(d.stages || []).map((cs, cIdx) => stageSig(cs, runUid, `${depth + 1}:d:${cIdx}`, hubOverrides, hubMode, depth + 1)).join(',')}]`).join(';');
  return `${base}:${exp}:${pExp}(${pbSig})(${dsSig})`;
}

export function computeRunSignature(run, hubOverrides, hubMode = 'auto', viewMode = 'subway', i18n = {}, tilesMode = false, parallelThreshold = DEFAULT_PARALLEL_COLLAPSE_THRESHOLD) {
  const stages = Array.isArray(run.stages) ? run.stages : [];
  const stagePart = stages.map((st, idx) => stageSig(st, run.uid, idx, hubOverrides, hubMode, 0)).join('|');
  const argo = run.argoCd
    ? `${isArgoExpanded(run.uid, hubOverrides, hubMode) ? '1' : '0'}:${run.argoStageName || ''}:${run.argoCd.appName || ''}:${run.argoCd.syncStatus || ''}:${run.argoCd.healthStatus || ''}:${run.argoCd.resourcesHidden ? `1:${run.argoCd.hiddenResourceCount}:${run.argoCd.resourceLimit}` : '0'}:${run.argoCd.error || ''}:${(run.argoCd.resources || []).map((r) => `${r.kind}:${r.name}:${r.syncStatus || ''}:${r.healthStatus || ''}:${r.message || ''}`).join(',')}` : '';
  const tags = run.tags ? Object.entries(run.tags).sort().map(([k, v]) => `${k}=${v}`).join(',') : '';
  const upSig = `${run.upstreamOverflowCount || 0}:${(run.upstream || []).map((u) => `${u.jobFullName || ''}:${u.buildNumber || 0}:${u.buildDisplayName || ''}:${u.status || ''}:${u.restricted ? 1 : 0}`).join(',')}`;
  const testSig = run.testSummary ? `${run.testSummary.total || 0}:${run.testSummary.failed || 0}:${run.testSummary.skipped || 0}` : '';
  const i18nSig = `${i18n['action.stop'] || ''}:${i18n['action.rebuild'] || ''}:${i18n['action.replay'] || ''}:${i18n['action.compare'] || ''}:${i18n['view.subway'] || ''}:${i18n['view.timeline'] || ''}:${i18n['run.queued'] || ''}:${i18n['run.consoleTip'] || ''}:${i18n['run.agentLabel'] || ''}:${i18n['tests.junitLabel'] || ''}:${i18n['argo.collapseTree'] || ''}:${i18n['parallel.passedBranches'] || ''}:${i18n['parallel.skippedBranches'] || ''}:${i18n['parallel.hideBranches'] || ''}:${i18n['wait.agent'] || ''}:${i18n['wait.lock'] || ''}:${i18n['wait.generic'] || ''}:${i18n['wait.work'] || ''}:${i18n['wait.preStageTitle'] || ''}:${i18n['wait.consoleLog'] || ''}`;
  const runDurSig = (run.building || normalizeStatus(run.status) === 'RUNNING') ? '' : run.durationMillis;
  const runWaitPauseSig = run.waiting ? 'W' : ((Number(run.waitPauseMillis) || 0) >= 5000 ? run.waitPauseMillis : 0);
  const runWaitSig = `${runWaitPauseSig}:${run.waitReason || ''}:${run.waitTarget || ''}:${run.waitMessage || ''}:${run.waitSinceMillis || 0}`;
  return `${viewMode}|${tilesMode ? 1 : 0}|${parallelThreshold}|${i18nSig}|${run.status}|${run.building ? 1 : 0}|${run.queued ? 1 : 0}|${run.queueId || ''}|${run.queueWhy || ''}|${runWaitSig}|${run.canAbort ? 1 : 0}|${run.canRebuild ? 1 : 0}|${run.hasParams ? 1 : 0}|${run.startTimeMillis || 0}|${runDurSig}|${run.nodeName || ''}|${run.buildUser || ''}|${run.causeSummary || ''}|${run.gitBranch || ''}|${run.gitBranchUrl || ''}|${run.gitCommitShort || ''}|${run.gitCommitUrl || ''}|${run.sharedLibVersion || ''}|${testSig}|${tags}|${upSig}|${argo}|${stagePart}`;
}

function makeEmptyIcon(kind) {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('width', '24');
  svg.setAttribute('height', '24');
  svg.setAttribute('fill', 'none');
  svg.setAttribute('stroke', 'currentColor');
  svg.setAttribute('stroke-width', '1.8');
  svg.setAttribute('stroke-linecap', 'round');
  svg.setAttribute('stroke-linejoin', 'round');
  svg.setAttribute('aria-hidden', 'true');
  const add = (tag, attrs) => {
    const node = document.createElementNS(ns, tag);
    for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, String(v));
    svg.append(node);
  };
  if (kind === 'all-green') {
    add('circle', { cx: 12, cy: 12, r: 9 });
    add('path', { d: 'M8.5 12.5l2.5 2.5 4.5-5' });
  } else if (kind === 'filtered') {
    add('circle', { cx: 11, cy: 11, r: 7 });
    add('path', { d: 'M20 20l-3.5-3.5' });
    add('path', { d: 'M8.5 11h5', opacity: '0.65' });
  } else if (kind === 'no-job-builds') {
    add('rect', { x: 4, y: 5, width: 16, height: 14, rx: 2 });
    add('path', { d: 'M10 9.5l5 2.5-5 2.5z' });
  } else if (kind === 'error') {
    add('path', { d: 'M12 3L2 20h20L12 3z' });
    add('path', { d: 'M12 10v4' });
    add('circle', { cx: 12, cy: 17, r: 0.8, fill: 'currentColor' });
  } else {
    add('rect', { x: 4, y: 5, width: 16, height: 14, rx: 2 });
    add('path', { d: 'M8 10h8M8 14h5' });
  }
  return svg;
}

function setEmptyIcon(container, kind, toneClass) {
  if (!container) return;
  container.className = `jfs-empty-icon ${toneClass}`;
  container.textContent = '';
  container.append(makeEmptyIcon(kind));
}

export function renderEmptyState(dom, state, opts = {}) {
  const { rootUrl = '', runPage = false, jobMeta = {} } = opts;
  const i18n = state.i18n || {};
  const hasTags = Array.isArray(state.tagTokens) && state.tagTokens.length > 0;
  const hasMine = Boolean(state.mine);
  const hasStatus = Boolean(state.status);
  const hasQuery = Boolean(state.q);
  const hasHideQueued = Boolean(state.hideQueued);
  const hasFilters = hasTags || hasMine || hasStatus || hasQuery || hasHideQueued;

  if (dom.emptyActions) {
    dom.emptyActions.textContent = '';
    if (dom.resetBtn) dom.emptyActions.append(dom.resetBtn);
  }

  if (state.status === 'FAILED' && !hasTags && !hasMine && !hasQuery && !hasHideQueued) {
    setEmptyIcon(dom.emptyIcon, 'all-green', 'is-ok');
    dom.emptyText.textContent = i18n['empty.allGreenTitle'] || 'No failed builds — all pipelines are green!';
    if (dom.emptyDesc) dom.emptyDesc.textContent = i18n['empty.allGreenDesc'] || 'No FAILED or ABORTED runs were found in this scope.';
    dom.resetBtn.classList.add('jfs-hidden');
    if (dom.emptyActions) {
      dom.emptyActions.append(mkBtn(i18n['empty.showAllStatuses'] || 'Show all statuses', 'jfs-btn jfs-btn-primary', { emptyAction: 'clear-status' }));
    }
    dom.emptyBox.classList.remove('jfs-hidden');
    return;
  }

  if (hasFilters) {
    setEmptyIcon(dom.emptyIcon, 'filtered', 'is-muted');
    dom.emptyText.textContent = i18n['empty.noMatch'] || 'No pipeline runs match the active filters.';
    const parts = [];
    if (hasStatus) parts.push(`${i18n['empty.filterStatus'] || 'Status'}: ${state.status}`);
    if (hasMine) parts.push(i18n['btn.myRuns'] || 'My Runs');
    if (hasTags) parts.push(`${i18n['empty.filterTag'] || 'Tags'}: ${state.tagTokens.join(', ')}`);
    if (hasQuery) parts.push(`${i18n['empty.filterSearch'] || 'Search'}: "${state.q}"`);
    if (hasHideQueued) parts.push(i18n['btn.hideQueued'] || 'Hide Queued');
    if (dom.emptyDesc) dom.emptyDesc.textContent = `${i18n['empty.activeFiltersPrefix'] || 'Active filters:'} ${parts.join(' · ')}`;
    dom.resetBtn.classList.remove('jfs-hidden');
    if (dom.emptyActions) {
      if (hasStatus && (hasTags || hasMine || hasQuery || hasHideQueued)) {
        dom.emptyActions.append(mkBtn(i18n['empty.clearStatus'] || 'Clear status filter', 'jfs-btn', { emptyAction: 'clear-status' }));
      } else if (hasQuery && (hasTags || hasMine || hasStatus || hasHideQueued)) {
        dom.emptyActions.append(mkBtn(i18n['empty.clearSearch'] || 'Clear search', 'jfs-btn', { emptyAction: 'clear-search' }));
      } else if (hasMine && (hasTags || hasStatus || hasQuery || hasHideQueued)) {
        dom.emptyActions.append(mkBtn(i18n['empty.clearMine'] || 'Show all runs', 'jfs-btn', { emptyAction: 'clear-mine' }));
      } else if (hasHideQueued && !hasStatus && !hasQuery && !hasMine && !hasTags) {
        dom.emptyActions.append(mkBtn(i18n['empty.showQueued'] || 'Show queued', 'jfs-btn', { emptyAction: 'show-queued' }));
      }
    }
    dom.emptyBox.classList.remove('jfs-hidden');
    return;
  }

  dom.resetBtn.classList.add('jfs-hidden');
  if (jobMeta && jobMeta.jobFullName && !runPage) {
    setEmptyIcon(dom.emptyIcon, 'no-job-builds', 'is-primary');
    dom.emptyText.textContent = i18n['empty.noJobRunsTitle'] || 'This pipeline has no builds yet';
    if (dom.emptyDesc) dom.emptyDesc.textContent = i18n['empty.noJobRunsDesc'] || 'Once the first build starts, live stage progress, durations, and Argo CD status will appear here.';
    if (dom.emptyActions) {
      if (jobMeta.canBuild && jobMeta.jobUrl) {
        dom.emptyActions.append(mkBtn(i18n['empty.startFirstBuild'] || 'Start first build', 'jfs-btn jfs-btn-primary', { emptyAction: 'start-build' }, 'play'));
      }
      if (jobMeta.canConfigure && jobMeta.jobUrl) {
        const cfgHref = safeJenkinsUrl(`${jobMeta.jobUrl.replace(/\/+$/, '')}/configure`, rootUrl);
        if (cfgHref) {
          const cfgLink = el('a', 'jfs-btn', i18n['empty.configurePipeline'] || 'Configure pipeline');
          cfgLink.href = cfgHref;
          dom.emptyActions.append(cfgLink);
        }
      }
      if (!jobMeta.canBuild && !jobMeta.canConfigure) {
        dom.emptyActions.append(mkBtn(i18n['btn.refresh'] || 'Refresh', 'jfs-btn', { emptyAction: 'refresh' }, 'refresh'));
      }
    }
  } else {
    setEmptyIcon(dom.emptyIcon, 'no-builds', 'is-muted');
    dom.emptyText.textContent = i18n['empty.noRuns'] || 'No pipeline runs indexed in this scope yet.';
    if (dom.emptyDesc) dom.emptyDesc.textContent = i18n['empty.noRunsDesc'] || 'Trigger a pipeline or wait for the next indexed run.';
    if (dom.emptyActions) {
      dom.emptyActions.append(mkBtn(i18n['btn.refresh'] || 'Refresh', 'jfs-btn', { emptyAction: 'refresh' }, 'refresh'));
    }
  }
  dom.emptyBox.classList.remove('jfs-hidden');
}

function mkBtn(text, cls, dataset = {}, iconName = null, tip = null) {
  const btn = el('button', cls);
  btn.type = 'button';
  if (iconName) btn.append(makeSvgIcon(iconName));
  if (text) btn.append(el('span', 'jfs-btn-label', text));
  if (tip) btn.dataset.tip = tip;
  for (const [k, v] of Object.entries(dataset)) btn.dataset[k] = v;
  return btn;
}

export function buildDashboardShell(root, pageTitle, opts = {}) {
  const { compact = false, fullViewHref = null, runPage = false } = opts;
  root.textContent = '';

  const toolbar = el('section', 'jfs-toolbar');
  const headerRow = el('div', 'jfs-header-row');
  const titleWrap = el('div', 'jfs-title-wrap');
  const titleEl = el('h1', 'jfs-title', pageTitle);
  const liveBadge = el('span', 'jfs-live-badge');
  liveBadge.append(el('span', 'jfs-live-dot'));
  const liveText = el('span', null, 'Live 30s');
  liveBadge.append(liveText);
  titleWrap.append(titleEl, liveBadge);

  let fullViewLink = null;
  if (fullViewHref) {
    fullViewLink = el('a', 'jfs-btn jfs-btn-sm', 'Open Fleet View ↗');
    fullViewLink.href = fullViewHref;
    titleWrap.append(fullViewLink);
  }

  const actions = el('div', 'jfs-actions');
  const hubGroup = el('div', 'jfs-btn-group');
  const hubButtons = new Map([
    ['all', mkBtn('Expand All', 'jfs-btn jfs-btn-sm', { hubMode: 'all' }, 'expand', 'Развернуть все ветки и downstream')],
    ['none', mkBtn('Collapse All', 'jfs-btn jfs-btn-sm', { hubMode: 'none' }, 'collapse', 'Свернуть все ветки')],
    ['failed', mkBtn('Only Failed', 'jfs-btn jfs-btn-sm', { hubMode: 'failed' }, 'warn', 'Раскрыть только упавшие и нестабильные ветки')]
  ]);
  for (const b of hubButtons.values()) hubGroup.append(b);

  const zoomGroup = el('div', 'jfs-btn-group jfs-zoom-group');
  const zoomOutBtn = mkBtn('Zoom -', 'jfs-btn jfs-btn-sm', { zoom: 'out' }, 'zoomOut', 'Уменьшить масштаб графа');
  const zoomResetBtn = mkBtn('100%', 'jfs-btn jfs-btn-sm is-active', { zoom: 'reset' }, null, 'Сбросить масштаб до 100%');
  const zoomInBtn = mkBtn('Zoom +', 'jfs-btn jfs-btn-sm', { zoom: 'in' }, 'zoomIn', 'Увеличить масштаб графа');
  const zoomFitBtn = mkBtn('Fit', 'jfs-btn jfs-btn-sm', { zoom: 'fit' }, 'fit', 'Вписать граф по ширине контейнера');
  const tilesBtn = mkBtn('Плитки', 'jfs-btn jfs-btn-sm jfs-tiles-btn', { a11yTiles: 'toggle' }, 'eye', 'Версия для слабовидящих: крупные плитки');
  tilesBtn.setAttribute('aria-pressed', 'false');
  zoomGroup.append(zoomOutBtn, zoomResetBtn, zoomInBtn, zoomFitBtn, tilesBtn);

  const compactBtn = !compact ? mkBtn('Compact', 'jfs-btn jfs-btn-sm', {}, null, 'Компактная плотность карточек') : null;
  const tvBtn = !compact ? mkBtn('TV Mode', 'jfs-btn jfs-btn-sm', {}, 'fit', 'Полноэкранный режим киоска / TV (Esc — выход)') : null;
  const hideQueuedBtn = !runPage ? mkBtn('Скрыть очередь', 'jfs-btn jfs-btn-sm', {}, 'clock', 'Скрыть или показать сборки в очереди') : null;
  if (hideQueuedBtn) hideQueuedBtn.setAttribute('aria-pressed', 'false');
  const pauseBtn = mkBtn('Pause', 'jfs-btn', {}, 'pause', 'Приостановить или возобновить автообновление');
  const refreshBtn = mkBtn('Refresh', 'jfs-btn', {}, 'refresh', 'Обновить список запусков сейчас');
  const hideJobBtn = (compact && !runPage) ? mkBtn('Скрыть', 'jfs-btn jfs-btn-sm', {}, null, 'Скрыть или показать панель Fleet Stages для этой джобы') : null;
  actions.append(hubGroup, zoomGroup);
  if (hideQueuedBtn) actions.append(hideQueuedBtn);
  if (compactBtn) actions.append(compactBtn, tvBtn);
  actions.append(pauseBtn, refreshBtn);
  if (hideJobBtn) actions.append(hideJobBtn);
  headerRow.append(titleWrap, actions);

  const filtersRow = el('div', `jfs-filters-row${runPage ? ' jfs-hidden' : ''}`);
  const tagPicker = el('div', `jfs-tag-picker${runPage ? ' jfs-hidden' : ''}`);
  const tagTriggerBtn = mkBtn('Все теги', 'jfs-btn jfs-tag-trigger', {}, null, 'Фильтр по тегам (простой мультивыбор / расширенный AND, OR, !tag)');
  tagTriggerBtn.setAttribute('aria-expanded', 'false');
  tagTriggerBtn.append(el('span', 'jfs-tag-caret', '▾'));
  const tagPopover = el('div', 'jfs-tag-popover jfs-hidden');
  const tagPopHead = el('div', 'jfs-tag-pop-head');
  const tagUiModes = el('div', 'jfs-btn-group');
  const tagSimpleBtn = mkBtn('Простой', 'jfs-btn jfs-btn-sm is-active', { tagUi: 'simple' });
  const tagAdvBtn = mkBtn('Расширенный', 'jfs-btn jfs-btn-sm', { tagUi: 'advanced' });
  tagUiModes.append(tagSimpleBtn, tagAdvBtn);
  const tagLogicGroup = el('div', 'jfs-btn-group jfs-tag-logic jfs-hidden');
  const tagOrBtn = mkBtn('OR', 'jfs-btn jfs-btn-sm is-active', { tagMode: 'or' }, null, 'Любой из выбранных тегов');
  const tagAndBtn = mkBtn('AND', 'jfs-btn jfs-btn-sm', { tagMode: 'and' }, null, 'Все выбранные теги одновременно');
  tagLogicGroup.append(tagOrBtn, tagAndBtn);
  tagPopHead.append(tagUiModes, tagLogicGroup);
  const tagSearchInput = el('input', 'jfs-search jfs-tag-search');
  tagSearchInput.type = 'search';
  tagSearchInput.placeholder = 'Поиск тега...';
  tagSearchInput.setAttribute('aria-label', 'Поиск тега');
  const tagListEl = el('div', 'jfs-tag-list');
  const tagPopFoot = el('div', 'jfs-tag-pop-foot');
  const tagClearBtn = mkBtn('Сбросить', 'jfs-btn jfs-btn-sm');
  tagPopFoot.append(tagClearBtn);
  tagPopover.append(tagPopHead, tagSearchInput, tagListEl, tagPopFoot);
  tagPicker.append(tagTriggerBtn, tagPopover);

  const pillsWrap = el('div', 'jfs-pills');
  const pillButtons = new Map();
  for (const item of STATUS_FILTERS) {
    const btn = mkBtn(item.label, `jfs-pill${item.id === '' ? ' is-active' : ''}`, { statusFilter: item.id });
    btn.setAttribute('aria-pressed', item.id === '' ? 'true' : 'false');
    pillsWrap.append(btn);
    pillButtons.set(item.id, btn);
  }
  const mineBtn = mkBtn('Мои запуски', 'jfs-pill jfs-mine-pill', {}, 'user', 'Показать только сборки, запущенные текущим пользователем');
  mineBtn.setAttribute('aria-pressed', 'false');
  const latestBtn = !compact
    ? mkBtn('По 1 на джобу', 'jfs-pill', {}, null, 'Показывать только последний билд каждой джобы')
    : null;
  if (latestBtn) latestBtn.setAttribute('aria-pressed', 'false');

  const searchInput = el('input', 'jfs-search');
  searchInput.type = 'search';
  searchInput.placeholder = 'Search АПП, #build, -status:SUCCESS, !tag, regex:... ( / )';
  searchInput.setAttribute('aria-label', 'Search pipelines');

  const presetWrap = el('div', `jfs-preset-wrap${compact ? ' jfs-hidden' : ''}`);
  const presetSelect = el('select', 'jfs-select jfs-preset-select');
  presetSelect.setAttribute('aria-label', 'Пресеты фильтров');
  presetSelect.append(Object.assign(el('option', null, 'Пресеты'), { value: '' }));
  const presetSaveOpenBtn = mkBtn('+ Сохранить', 'jfs-btn jfs-btn-sm', {}, null, 'Сохранить фильтр/regex как пресет');
  const presetDelBtn = mkBtn('Удалить', 'jfs-btn jfs-btn-sm jfs-btn-danger jfs-hidden', {}, null, 'Удалить выбранный пресет');
  presetWrap.append(presetSelect, presetSaveOpenBtn, presetDelBtn);

  const presetEditor = el('div', 'jfs-preset-editor jfs-hidden');
  const presetNameInput = Object.assign(el('input', 'jfs-search jfs-preset-input'), { type: 'text', placeholder: 'Имя пресета...' });
  const presetPatInput = Object.assign(el('input', 'jfs-search jfs-preset-input'), { type: 'text', placeholder: 'Regex паттерн...' });
  const presetConfirmBtn = mkBtn('OK', 'jfs-btn jfs-btn-sm');
  const presetCancelBtn = mkBtn('Отмена', 'jfs-btn jfs-btn-sm');
  presetEditor.append(presetNameInput, presetPatInput, presetConfirmBtn, presetCancelBtn);

  const limitWrap = el('div', 'jfs-limit-wrap');
  limitWrap.dataset.tip = 'Количество отображаемых сборок';
  const limitLabel = el('span', 'jfs-limit-label', 'Сборок');
  const limitSelect = el('select', 'jfs-select jfs-limit-select');
  limitSelect.setAttribute('aria-label', 'Количество отображаемых сборок');
  for (const n of [5, 10, 15, 25, 50, 100]) {
    limitSelect.append(Object.assign(el('option', null, String(n)), { value: String(n) }));
  }
  limitWrap.append(limitLabel, limitSelect);

  filtersRow.append(tagPicker, pillsWrap, mineBtn);
  if (latestBtn) filtersRow.append(latestBtn);
  filtersRow.append(searchInput, limitWrap, presetWrap, presetEditor);
  toolbar.append(headerRow, filtersRow);

  const errorBanner = el('div', 'jfs-error jfs-hidden');
  const errorIcon = el('div', 'jfs-empty-icon is-err');
  errorIcon.append(makeEmptyIcon('error'));
  const errorTitle = el('div', 'jfs-empty-title', '');
  const errorText = el('span', 'jfs-empty-desc', '');
  const retryBtn = mkBtn('Retry', 'jfs-btn jfs-btn-primary');
  errorBanner.append(errorIcon, errorTitle, errorText, retryBtn);

  const waitBanner = el('div', 'jfs-wait-banner jfs-hidden');
  const clusterBanner = el('div', 'jfs-cluster-banner jfs-hidden');
  const runsContainer = el('div', 'jfs-runs');
  const loadMoreWrap = !runPage ? el('div', 'jfs-load-more-wrap jfs-hidden') : null;
  const loadMoreBtn = loadMoreWrap ? mkBtn('Загрузить ещё', 'jfs-btn', {}, 'down') : null;
  if (loadMoreWrap && loadMoreBtn) loadMoreWrap.append(loadMoreBtn);
  const emptyBox = el('div', 'jfs-empty');
  const emptyIcon = el('div', 'jfs-empty-icon is-muted');
  emptyIcon.append(makeEmptyIcon('no-builds'));
  const emptyText = el('div', 'jfs-empty-title', 'Loading Fleet Stages...');
  const emptyDesc = el('span', 'jfs-empty-desc', '');
  const emptyActions = el('div', 'jfs-empty-actions');
  const resetBtn = mkBtn('Reset filters', 'jfs-btn jfs-btn-primary jfs-hidden');
  emptyActions.append(resetBtn);
  emptyBox.append(emptyIcon, emptyText, emptyDesc, emptyActions);

  const tipEl = el('div', 'jfs-tip jfs-hidden');
  tipEl.setAttribute('role', 'tooltip');
  root.append(toolbar, errorBanner, waitBanner, clusterBanner, emptyBox, runsContainer);
  if (loadMoreWrap) root.append(loadMoreWrap);
  root.append(tipEl);

  return {
    fullViewLink, liveBadge, liveText, hubGroup, hubButtons, zoomGroup, zoomOutBtn, zoomResetBtn, zoomInBtn, zoomFitBtn, tilesBtn,
    hideQueuedBtn, compactBtn, tvBtn, pauseBtn, refreshBtn, hideJobBtn, filtersRow,
    tagPicker, tagTriggerBtn, tagPopover, tagSimpleBtn, tagAdvBtn, tagLogicGroup, tagOrBtn, tagAndBtn, tagSearchInput, tagListEl, tagClearBtn,
    pillsWrap, pillButtons, mineBtn, latestBtn, searchInput,
    limitWrap, limitLabel, limitSelect,
    presetSelect, presetSaveOpenBtn, presetDelBtn, presetEditor, presetNameInput, presetPatInput,
    presetConfirmBtn, presetCancelBtn, waitBanner, clusterBanner, errorBanner, errorIcon, errorTitle, errorText, retryBtn,
    runsContainer, loadMoreWrap, loadMoreBtn, emptyBox, emptyIcon, emptyText, emptyDesc, emptyActions, resetBtn, tipEl
  };
}

export function resolveAvailableTags(data, runs) {
  if (data && Array.isArray(data.availableTags)) {
    return data.availableTags;
  }
  const tagSet = new Set();
  for (const run of Array.isArray(runs) ? runs : []) {
    if (run && run.tags && typeof run.tags === 'object') {
      for (const [key, value] of Object.entries(run.tags)) {
        if (key && value != null && String(value).trim() !== '') {
          tagSet.add(`${key}: ${value}`);
        }
      }
    }
  }
  return Array.from(tagSet).sort();
}

export function renderTagPicker(dom, state) {
  const { tagTokens, tagMode, tagUiMode, tags, i18n } = state;
  const allLabel = i18n['tags.all'] || 'Все теги';
  const lblEl = dom.tagTriggerBtn.querySelector('.jfs-btn-label');
  if (lblEl) {
    if (tagTokens.length === 0) lblEl.textContent = allLabel;
    else if (tagTokens.length === 1) lblEl.textContent = tagTokens[0];
    else lblEl.textContent = `${tagTokens.length} ${tagMode === 'and' ? '· AND' : '· OR'}`;
  }
  dom.tagTriggerBtn.classList.toggle('is-active', tagTokens.length > 0);

  const isAdv = tagUiMode === 'advanced';
  dom.tagSimpleBtn.classList.toggle('is-active', !isAdv);
  dom.tagAdvBtn.classList.toggle('is-active', isAdv);
  dom.tagLogicGroup.classList.toggle('jfs-hidden', !isAdv);
  dom.tagOrBtn.classList.toggle('is-active', tagMode !== 'and');
  dom.tagAndBtn.classList.toggle('is-active', tagMode === 'and');

  const posSet = new Set();
  const negSet = new Set();
  for (const t of tagTokens) {
    if (t.startsWith('!')) negSet.add(t.slice(1));
    else posSet.add(t);
  }
  const allOptions = Array.from(new Set([...tags, ...posSet, ...negSet]));
  const searchNeedle = (state.tagSearch || '').trim().toLowerCase();
  const visibleOptions = searchNeedle
    ? allOptions.filter((tag) => tag.toLowerCase().includes(searchNeedle))
    : allOptions;
  dom.tagListEl.textContent = '';
  if (allOptions.length === 0) {
    dom.tagListEl.append(el('div', 'jfs-tag-empty', i18n['tags.empty'] || 'Теги не найдены'));
    return;
  }
  if (visibleOptions.length === 0) {
    dom.tagListEl.append(el('div', 'jfs-tag-empty', i18n['tags.noMatch'] || 'Совпадений не найдено'));
    return;
  }
  for (const tag of visibleOptions) {
    const isPos = posSet.has(tag);
    const isNeg = negSet.has(tag);
    const row = el('div', `jfs-tag-item${isNeg ? ' is-excluded' : ''}`);
    const label = el('label', 'jfs-tag-check');
    const cb = document.createElement('input');
    cb.type = 'checkbox';
    cb.checked = isPos;
    cb.dataset.tagValue = tag;
    label.append(cb, el('span', 'jfs-tag-name', tag));
    row.append(label);
    if (isAdv || isNeg) {
      const negBtn = el('button', `jfs-tag-neg-btn${isNeg ? ' is-active' : ''}`, '!');
      negBtn.type = 'button';
      negBtn.dataset.tagNeg = tag;
      negBtn.dataset.tip = i18n['tags.excludeTip'] || 'Исключить (!tag)';
      row.append(negBtn);
    }
    dom.tagListEl.append(row);
  }
}

export function syncSelectOptions(selectEl, items, prevItems, defaultLabel, desiredVal) {
  const sig = (Array.isArray(items) ? items : []).map((x) => (typeof x === 'string' ? x : `${x.id}:${x.name}`)).join('\u0000');
  const prevSig = prevItems.map((x) => (typeof x === 'string' ? x : `${x.id}:${x.name}`)).join('\u0000');
  if (sig === prevSig) return null;
  const prev = desiredVal !== undefined ? desiredVal : selectEl.value;
  selectEl.textContent = '';
  selectEl.append(Object.assign(el('option', null, defaultLabel), { value: '' }));
  for (const item of items) {
    const val = typeof item === 'string' ? item : item.id;
    const lbl = typeof item === 'string' ? item : item.name;
    selectEl.append(Object.assign(el('option', null, lbl), { value: val }));
  }
  const hasPrev = items.some((x) => (typeof x === 'string' ? x : x.id) === prev);
  selectEl.value = hasPrev ? prev : '';
  return { items: items.slice(), value: selectEl.value };
}

export function renderClusterBanner(bannerEl, clusters, activeQuery = '', i18n = {}) {
  bannerEl.textContent = '';
  if (!Array.isArray(clusters) || clusters.length === 0) {
    bannerEl.classList.add('jfs-hidden');
    return;
  }
  const sorted = [...clusters].sort((a, b) => (Number(b.count) || 0) - (Number(a.count) || 0));
  const maxCount = Math.max(...sorted.map((c) => Number(c.count) || 0), 1);

  const header = el('div', 'jfs-cluster-header');
  const title = el('span', 'jfs-cluster-title');
  title.append(el('span', 'jfs-cluster-dot'), el('span', null, `${i18n['cluster.title'] || 'Mass failures'} (${sorted.length})`));
  header.append(title, el('span', 'jfs-cluster-hint', i18n['cluster.hint'] || 'Sorted by app count · click to filter'));
  bannerEl.append(header);

  for (const c of sorted) {
    const q = c.filterQuery || c.stageName || '';
    const isActive = Boolean(activeQuery && q && activeQuery === q);
    const row = el('button', isActive ? 'jfs-cluster-row is-active' : 'jfs-cluster-row');
    row.type = 'button';
    row.dataset.clusterQ = q;

    const apps = Array.isArray(c.apps) ? c.apps.join(', ') : '';
    const tipParts = [];
    if (c.normalizedError) tipParts.push(c.normalizedError);
    if (apps) tipParts.push(`${i18n['cluster.affectedApps'] || 'Affected apps'}: ${apps}`);
    if (tipParts.length > 0) row.dataset.tip = tipParts.join(' | ');

    const count = Number(c.count) || 0;
    const pct = Math.max(8, Math.round((count / maxCount) * 100));

    const impact = el('div', 'jfs-cluster-impact');
    const track = el('div', 'jfs-cluster-bar-track');
    const fill = el('div', 'jfs-cluster-bar-fill');
    fill.style.width = `${pct}%`;
    track.append(fill);
    impact.append(track, el('span', 'jfs-cluster-count', `${count} ${i18n['cluster.appsUnit'] || 'apps'}`));

    row.append(
      el('span', 'jfs-cluster-stage', c.stageName || ''),
      el('span', 'jfs-cluster-err', c.normalizedError || ''),
      impact
    );
    bannerEl.append(row);
  }
  bannerEl.classList.remove('jfs-hidden');
}

export function renderCardGraphHtml(run, hubOverrides, rootUrl, hubMode = 'auto', viewMode = 'subway', tilesMode = false, i18n = {}, opts = {}) {
  const safeFn = (u) => safeJenkinsUrl(u, rootUrl);
  if (viewMode === 'timeline') return renderTimelineSvg(run, safeFn);
  if (tilesMode) return renderTilesHtml(run, safeFn);
  return renderSubwaySvg(run, hubOverrides, safeFn, hubMode, i18n, opts);
}

export function buildRunCardElement(run, hubOverrides, rootUrl, hubMode = 'auto', viewMode = 'subway', i18n = {}, opts = {}) {
  const { runPage = false, tilesMode = false, parallelThreshold } = opts;
  const card = el('article', runPage ? 'jfs-run-card jfs-run-card-graph-only' : 'jfs-run-card');
  card.dataset.runUid = run.uid;

  const viewSwitch = el('div', 'jfs-view-switch');
  const subBtn = el('button', `jfs-view-btn${viewMode !== 'timeline' ? ' is-active' : ''}`, i18n['view.subway'] || 'Subway');
  subBtn.type = 'button'; subBtn.dataset.viewMode = 'subway'; subBtn.dataset.uid = run.uid;
  const tlBtn = el('button', `jfs-view-btn${viewMode === 'timeline' ? ' is-active' : ''}`, i18n['view.timeline'] || 'Timeline');
  tlBtn.type = 'button'; tlBtn.dataset.viewMode = 'timeline'; tlBtn.dataset.uid = run.uid;
  viewSwitch.append(subBtn, tlBtn);

  if (runPage) {
    const graphWrap = el('div', 'jfs-graph-wrap');
    graphWrap.innerHTML = renderCardGraphHtml(run, hubOverrides, rootUrl, hubMode, viewMode, tilesMode, i18n);
    const bar = el('div', 'jfs-run-page-bar');
    bar.append(viewSwitch);
    if (!run.queued && Number(run.buildNumber) > 1 && run.jobFullName) {
      bar.append(mkBtn(i18n['action.compare'] || 'Compare', 'jfs-btn jfs-btn-sm', {
        action: 'compare', job: run.jobFullName, build: String(run.buildNumber)
      }, null, i18n['action.compareTip'] || 'Compare with Last Success or Previous build'));
    }
    card.append(bar, graphWrap);
    return card;
  }

  const st = normalizeStatus(run.status);
  const isQueued = Boolean(run.queued) || st === 'QUEUED';
  const safeJobUrl = safeJenkinsUrl(run.jobUrl, rootUrl);
  const safeBuildUrl = safeJenkinsUrl(run.buildUrl, rootUrl);

  const meta = el('div', 'jfs-run-meta');

  const spine = el('div', 'jfs-spine');
  spine.dataset.status = isQueued ? 'QUEUED' : st;
  if (hasRunWaitBadge(run) && run.waiting && (!Array.isArray(run.stages) || run.stages.length === 0)) {
    spine.dataset.wait = '1';
  }
  spine.append(el('div', 'jfs-spine-seg s1'), el('div', 'jfs-spine-seg s2'), el('div', 'jfs-spine-seg s3'));

  // Section 1: Identity (full-width job title, #build + status pill, Git)
  const idBox = el('div', 'jfs-bento-box jfs-bento-s1');
  const titleWrap = el('div', 'jfs-title-wrap');
  const appLabel = run.app || run.jobFullName || 'pipeline';
  if (safeJobUrl) {
    const appLink = el('a', 'jfs-app-link', appLabel);
    appLink.href = safeJobUrl;
    if (run.jobFullName && run.jobFullName !== appLabel) appLink.dataset.tip = run.jobFullName;
    titleWrap.append(appLink);
  } else {
    const appSpan = el('span', 'jfs-app-link', appLabel);
    if (run.jobFullName && run.jobFullName !== appLabel) appSpan.dataset.tip = run.jobFullName;
    titleWrap.append(appSpan);
  }
  idBox.append(titleWrap);

  const idMetaRow = el('div', 'jfs-id-meta-row');
  if (!isQueued && run.buildNumber) {
    const buildLabel = `#${run.buildNumber}`;
    if (safeBuildUrl) {
      const bLink = el('a', 'jfs-build-link', buildLabel);
      bLink.href = `${safeBuildUrl.replace(/\/+$/, '')}/console`;
      bLink.dataset.tip = i18n['run.consoleTip'] || 'Console Output';
      idMetaRow.append(bLink);
    } else {
      idMetaRow.append(el('span', 'jfs-build-link', buildLabel));
    }
  }

  const pillStatus = isQueued ? 'QUEUED' : st;
  const pillLabel = isQueued ? (i18n['run.queued'] || 'QUEUED').toUpperCase() : pillStatus;
  const statusPill = el('span', 'jfs-status-pill', pillLabel);
  statusPill.dataset.status = pillStatus;
  idMetaRow.append(statusPill);
  idBox.append(idMetaRow);

  if (run.gitBranch || run.gitCommitShort) {
    const gitRow = el('div', 'jfs-git-row');
    if (run.gitBranch) {
      const branchLabel = `⎇ ${run.gitBranch}`;
      const safeBranchUrl = safeExternalUrl(run.gitBranchUrl);
      const branchEl = safeBranchUrl
        ? Object.assign(el('a', 'jfs-git-branch', branchLabel), {
            href: safeBranchUrl,
            target: '_blank',
            rel: 'noopener noreferrer'
          })
        : el('span', 'jfs-git-branch', branchLabel);
      branchEl.dataset.tip = `Git: ${run.gitBranch}`;
      gitRow.append(branchEl);
    }
    if (run.gitCommitShort) {
      const shaLabel = `@ ${run.gitCommitShort}`;
      const safeCommitUrl = safeExternalUrl(run.gitCommitUrl);
      const shaEl = safeCommitUrl
        ? Object.assign(el('a', 'jfs-git-sha', shaLabel), {
            href: safeCommitUrl,
            target: '_blank',
            rel: 'noopener noreferrer'
          })
        : el('span', 'jfs-git-sha', shaLabel);
      shaEl.dataset.tip = `Commit: ${run.gitCommitShort}`;
      gitRow.append(shaEl);
    }
    idBox.append(gitRow);
  }

  // Section 2: Hero Duration + Start Time + Build User + Agent + JUnit Bar + Tags
  const statsBox = el('div', 'jfs-bento-box jfs-bento-s2');
  const heroRow = el('div', 'jfs-row-between jfs-hero-row');
  if (isQueued) {
    heroRow.append(el('div', 'jfs-hero-dur is-queued', i18n['run.queued'] || 'Queued'));
    statsBox.append(heroRow);
    const qSub = el('div', 'jfs-queue-why', run.queueWhy || i18n['run.waitingInQueue'] || 'Waiting in build queue');
    if (run.queueWhy) qSub.dataset.tip = run.queueWhy;
    statsBox.append(qSub);
  } else {
    const durStr = run.building ? `${formatDuration(run.durationMillis)}…` : formatDuration(run.durationMillis);
    const durEl = el('div', `jfs-run-dur jfs-hero-dur${(run.building || st === 'RUNNING') ? ' is-running' : ''}`, durStr);
    if (run.building && run.startTimeMillis > 0) durEl.dataset.startMs = String(run.startTimeMillis);
    heroRow.append(durEl);
    const startStr = formatStartTime(run.startTimeMillis);
    if (startStr) {
      heroRow.append(el('span', 'jfs-start-time', startStr));
    }
    statsBox.append(heroRow);
  }

  const userText = (run.buildUser && String(run.buildUser).trim()) || extractUserFallback(run.causeSummary);
  if (userText) {
    const userRow = el('div', 'jfs-user-row');
    userRow.append(makeSvgIcon('user'), el('span', 'jfs-user-name', userText));
    statsBox.append(userRow);
  }

  if (run.nodeName) {
    const agentRow = el('div', 'jfs-agent-row');
    agentRow.append(
      el('span', 'jfs-meta-label', `${i18n['run.agentLabel'] || 'Agent'}:`),
      el('span', 'jfs-agent-name', run.nodeName)
    );
    statsBox.append(agentRow);
  }

  const activeWaits = !isQueued ? collectActiveWaits([run], i18n) : [];
  if (activeWaits.length > 0) {
    const w = activeWaits[0];
    const wTarget = w.target || (w.reason === 'lock' ? 'lock' : 'executor');
    const wPrefix = w.reason === 'lock' ? '🔒' : '⏳';
    const waitBadge = el('div', 'jfs-run-wait-pill');
    waitBadge.append(
      el('span', null, `${wPrefix} ${i18n['wait.waitingLabel'] || 'Waiting'}: `),
      el('strong', 'jfs-run-wait-target', wTarget)
    );
    if (w.message) waitBadge.dataset.tip = w.message;
    statsBox.append(waitBadge);
  }

  if (run.testSummary && Number(run.testSummary.total) > 0) {
    const tTotal = Number(run.testSummary.total) || 0;
    const tFailed = Number(run.testSummary.failed) || 0;
    const tSkipped = Number(run.testSummary.skipped) || 0;
    const tPassed = Math.max(0, tTotal - tFailed - tSkipped);
    const hasFail = tFailed > 0;
    const passPct = Math.round((tPassed / tTotal) * 100);
    const failPct = hasFail ? Math.max(4, Math.round((tFailed / tTotal) * 100)) : 0;
    const tip = `${i18n['tests.label'] || 'Tests'}: ${tPassed} ${i18n['tests.passed'] || 'passed'}, ${tFailed} ${i18n['tests.failed'] || 'failed'}, ${tSkipped} ${i18n['tests.skipped'] || 'skipped'}`;

    const junitCls = `jfs-junit-box jfs-test-badge ${hasFail ? 'is-fail' : 'is-ok'}`;
    const junitEl = safeBuildUrl
      ? Object.assign(el('a', junitCls), {
          href: `${safeBuildUrl.replace(/\/+$/, '')}/testReport/`,
          target: '_blank',
          rel: 'noopener noreferrer'
        })
      : el('span', junitCls);
    junitEl.dataset.tip = tip;

    const head = el('div', 'jfs-junit-head');
    head.append(el('strong', null, i18n['tests.junitLabel'] || 'JUnit tests'));
    const counts = el('span', 'jfs-junit-counts');
    counts.append(el('span', 'jfs-junit-pass', `${tPassed}✓`));
    if (tFailed > 0) counts.append(el('span', 'jfs-junit-fail', ` ${tFailed}✕`));
    if (tSkipped > 0) counts.append(el('span', 'jfs-junit-skip', ` ${tSkipped}⏭`));
    head.append(counts);

    const bar = el('div', 'jfs-junit-bar');
    const passSeg = el('div', 'jfs-junit-bar-pass');
    passSeg.style.width = `${passPct}%`;
    bar.append(passSeg);
    if (failPct > 0) {
      const failSeg = el('div', 'jfs-junit-bar-fail');
      failSeg.style.width = `${failPct}%`;
      bar.append(failSeg);
    }

    junitEl.append(head, bar);
    statsBox.append(junitEl);
  }

  if (run.tags && Object.keys(run.tags).length > 0) {
    const tagsRow = el('div', 'jfs-tags-row');
    for (const [k, v] of Object.entries(run.tags)) {
      const chip = el('span', 'jfs-tag-chip');
      chip.append(el('span', 'jfs-tag-key', `${k}:`), document.createTextNode(` ${v}`));
      chip.dataset.tip = `FLEET_TAG_${k}=${v}`;
      tagsRow.append(chip);
    }
    statsBox.append(tagsRow);
  }

  // Section 3: Controls
  const controlsBox = el('div', 'jfs-bento-controls jfs-bento-s3');
  controlsBox.append(viewSwitch);

  const canCompare = !isQueued && Number(run.buildNumber) > 1 && Boolean(run.jobFullName);
  if (run.canAbort || run.canRebuild || canCompare) {
    const actRow = el('div', 'jfs-run-actions jfs-actions-grid');
    if (run.canAbort) {
      actRow.append(mkBtn(i18n['action.stop'] || 'Stop', 'jfs-btn jfs-btn-sm jfs-btn-stop', {
        action: 'abort', job: run.jobFullName || '', build: String(run.buildNumber ?? 0), queueId: run.queueId ?? ''
      }, 'stop', i18n['action.stopTip'] || 'Stop running build'));
    }
    if (run.canRebuild) {
      actRow.append(mkBtn(i18n['action.rebuild'] || 'Rebuild', 'jfs-btn jfs-btn-sm', {
        action: 'rebuild', job: run.jobFullName || '', build: String(run.buildNumber ?? 0),
        hasParams: run.hasParams ? '1' : ''
      }, 'refresh', run.hasParams
        ? (i18n['action.rebuildParamsTip'] || 'Rebuild with parameters')
        : (i18n['action.rebuildTip'] || 'Rebuild in 1 click with the same parameters')));
      if (safeBuildUrl) {
        const replayLink = el('a', 'jfs-btn jfs-btn-sm jfs-btn-link');
        replayLink.href = `${safeBuildUrl.replace(/\/+$/, '')}/replay/`;
        replayLink.target = '_blank';
        replayLink.rel = 'noopener noreferrer';
        replayLink.dataset.tip = i18n['action.replayTip'] || 'Open Jenkins Replay page for this build';
        replayLink.append(makeSvgIcon('edit'), el('span', 'jfs-btn-label', i18n['action.replay'] || 'Replay'));
        actRow.append(replayLink);
      }
    }
    if (canCompare) {
      actRow.append(mkBtn(i18n['action.compare'] || 'Compare', 'jfs-btn jfs-btn-sm', {
        action: 'compare', job: run.jobFullName || '', build: String(run.buildNumber)
      }, null, i18n['action.compareTip'] || 'Compare with Last Success or Previous build'));
    }
    actRow.dataset.count = String(actRow.children.length);
    controlsBox.append(actRow);
  }

  meta.append(spine, idBox, statsBox, controlsBox);

  const mainRow = el('div', 'jfs-run-main');
  const graphWrap = el('div', 'jfs-graph-wrap');
  graphWrap.innerHTML = renderCardGraphHtml(run, hubOverrides, rootUrl, hubMode, viewMode, tilesMode, i18n, { parallelThreshold });
  mainRow.append(meta, graphWrap);
  card.append(mainRow);
  return card;
}
