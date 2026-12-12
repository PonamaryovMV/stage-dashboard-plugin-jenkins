/**
 * DOM construction, URL sanitization, and run signature helpers for Fleet Stages.
 */

import { normalizeStatus } from './icon-pack-c.js';
import { formatDuration, isHubExpanded, renderSubwaySvg } from './subway-renderer.js';
import { makeSvgIcon } from './fleet-log-helpers.js';

export const STATUS_FILTERS = [
  { id: '', label: 'All' },
  { id: 'RUNNING', label: 'Running' },
  { id: 'FAILED', label: 'Failed' },
  { id: 'UNSTABLE', label: 'Unstable' },
  { id: 'SUCCESS', label: 'Success' }
];

export function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

export function safeJenkinsUrl(rawUrl, rootUrl) {
  if (!rawUrl) return null;
  const trimmed = String(rawUrl).trim();
  if (!trimmed || trimmed.startsWith('//') || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(trimmed)) {
    return null;
  }
  if (trimmed.startsWith('/')) return trimmed;
  const base = String(rootUrl || '').trim().replace(/\/+$/, '');
  if (base && (base.startsWith('//') || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(base))) {
    return null;
  }
  return `${base}/${trimmed.replace(/^\/+/, '')}`;
}

function formatStartTime(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

function stageSig(s) {
  const n = s.note ? `${s.note.tone || ''}:${s.note.title || ''}:${s.note.text || ''}` : '';
  return `${s.nodeId}:${s.status}:${s.durationMillis}:${s.errorSummary || ''}:${s.nodeName || ''}:${n}`;
}

export function computeRunSignature(run, hubOverrides, hubMode = 'auto') {
  const stages = Array.isArray(run.stages) ? run.stages : [];
  const stagePart = stages.map((st, idx) => {
    const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
    const ds = Array.isArray(st.downstream) ? st.downstream : [];
    const exp = (pbs.length || ds.length) ? (isHubExpanded(run.uid, st, idx, hubOverrides, hubMode) ? '1' : '0') : '';
    const pbSig = pbs.map((pb) => {
      const cs = Array.isArray(pb.stages) ? pb.stages.map(stageSig).join(',') : '';
      return `${pb.name || ''}:${pb.status || ''}[${cs}]`;
    }).join(';');
    const dsSig = ds.map((d) => {
      const cs = Array.isArray(d.stages) ? d.stages.map(stageSig).join(',') : '';
      return `${d.buildNumber}:${d.status}:${d.durationMillis}:${d.restricted ? 1 : 0}[${cs}]`;
    }).join(';');
    return `${stageSig(st)}:${st.overflowCount || 0}:${exp}(${pbSig})(${dsSig})`;
  }).join('|');
  return `${run.status}|${run.building ? 1 : 0}|${run.queued ? 1 : 0}|${run.queueId || ''}|${run.queueWhy || ''}|${run.canAbort ? 1 : 0}|${run.canRebuild ? 1 : 0}|${run.durationMillis}|${run.nodeName || ''}|${run.causeSummary || ''}|${run.gitBranch || ''}|${run.gitCommitShort || ''}|${run.sharedLibVersion || ''}|${stagePart}`;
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
  const { compact = false, fullViewHref = null } = opts;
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

  if (fullViewHref) {
    const link = el('a', 'jfs-btn jfs-btn-sm', 'Open Fleet View ↗');
    link.href = fullViewHref;
    titleWrap.append(link);
  }

  const actions = el('div', 'jfs-actions');
  const hubGroup = el('div', 'jfs-btn-group');
  const hubButtons = new Map([
    ['all', mkBtn('Expand All', 'jfs-btn jfs-btn-sm', { hubMode: 'all' }, 'expand', 'Развернуть все ветки и downstream')],
    ['none', mkBtn('Collapse All', 'jfs-btn jfs-btn-sm', { hubMode: 'none' }, 'collapse', 'Свернуть все ветки')],
    ['failed', mkBtn('Only Failed', 'jfs-btn jfs-btn-sm', { hubMode: 'failed' }, 'warn', 'Раскрыть только упавшие и нестабильные ветки')]
  ]);
  for (const b of hubButtons.values()) hubGroup.append(b);

  const zoomGroup = el('div', 'jfs-btn-group');
  const zoomOutBtn = mkBtn('Zoom -', 'jfs-btn jfs-btn-sm', { zoom: 'out' }, 'zoomOut', 'Уменьшить масштаб графа');
  const zoomResetBtn = mkBtn('100%', 'jfs-btn jfs-btn-sm is-active', { zoom: 'reset' }, null, 'Сбросить масштаб до 100%');
  const zoomInBtn = mkBtn('Zoom +', 'jfs-btn jfs-btn-sm', { zoom: 'in' }, 'zoomIn', 'Увеличить масштаб графа');
  const zoomFitBtn = mkBtn('Fit', 'jfs-btn jfs-btn-sm', { zoom: 'fit' }, 'fit', 'Вписать граф по ширине контейнера');
  zoomGroup.append(zoomOutBtn, zoomResetBtn, zoomInBtn, zoomFitBtn);

  const pauseBtn = mkBtn('Pause', 'jfs-btn', {}, 'pause', 'Приостановить или возобновить автообновление');
  const refreshBtn = mkBtn('Refresh', 'jfs-btn', {}, 'refresh', 'Обновить список запусков сейчас');
  actions.append(hubGroup, zoomGroup, pauseBtn, refreshBtn);
  headerRow.append(titleWrap, actions);

  const filtersRow = el('div', 'jfs-filters-row');
  const fpSelect = el('select', `jfs-select${compact ? ' jfs-hidden' : ''}`);
  fpSelect.setAttribute('aria-label', 'Filter by ФП');
  const allOpt = el('option', null, 'All ФП');
  allOpt.value = '';
  fpSelect.append(allOpt);

  const pillsWrap = el('div', 'jfs-pills');
  const pillButtons = new Map();
  for (const item of STATUS_FILTERS) {
    const btn = mkBtn(item.label, `jfs-pill${item.id === '' ? ' is-active' : ''}`, { statusFilter: item.id });
    btn.setAttribute('aria-pressed', item.id === '' ? 'true' : 'false');
    pillsWrap.append(btn);
    pillButtons.set(item.id, btn);
  }

  const searchInput = el('input', 'jfs-search');
  searchInput.type = 'search';
  searchInput.placeholder = 'Search АПП, ФП, #build… ( / )';
  searchInput.setAttribute('aria-label', 'Search pipelines');

  filtersRow.append(fpSelect, pillsWrap, searchInput);
  toolbar.append(headerRow, filtersRow);

  const errorBanner = el('div', 'jfs-error jfs-hidden');
  const errorText = el('span', null, '');
  const retryBtn = mkBtn('Retry', 'jfs-btn');
  errorBanner.append(errorText, retryBtn);

  const runsContainer = el('div', 'jfs-runs');
  const emptyBox = el('div', 'jfs-empty');
  const emptyText = el('span', null, 'Loading Fleet Stages...');
  const resetBtn = mkBtn('Reset filters', 'jfs-btn jfs-hidden');
  emptyBox.append(emptyText, resetBtn);

  const tipEl = el('div', 'jfs-tip jfs-hidden');
  tipEl.setAttribute('role', 'tooltip');
  root.append(toolbar, errorBanner, emptyBox, runsContainer, tipEl);

  return {
    liveBadge, liveText, hubGroup, hubButtons, zoomGroup, zoomResetBtn, zoomFitBtn,
    pauseBtn, refreshBtn, fpSelect, pillsWrap, pillButtons, searchInput,
    errorBanner, errorText, retryBtn, runsContainer, emptyBox, emptyText, resetBtn,
    tipEl
  };
}

export function syncFolderOptions(fpSelect, nextFolders, prevFolders) {
  if (!Array.isArray(nextFolders) || nextFolders.join('\u0000') === prevFolders.join('\u0000')) {
    return null;
  }
  const prev = fpSelect.value;
  fpSelect.textContent = '';
  const allOpt = el('option', null, 'All ФП');
  allOpt.value = '';
  fpSelect.append(allOpt);
  for (const f of nextFolders) {
    const opt = el('option', null, f);
    opt.value = f;
    fpSelect.append(opt);
  }
  fpSelect.value = nextFolders.includes(prev) ? prev : '';
  return { folders: nextFolders.slice(), fp: fpSelect.value };
}

export function buildRunCardElement(run, hubOverrides, rootUrl, hubMode = 'auto') {
  const card = el('article', 'jfs-run-card');
  card.dataset.runUid = run.uid;

  const meta = el('div', 'jfs-run-meta');
  const titleLine = el('div', 'jfs-run-title');
  const st = normalizeStatus(run.status);
  const isQueued = Boolean(run.queued) || st === 'QUEUED';
  const dot = el('span', 'jfs-status-dot');
  dot.dataset.status = st;
  titleLine.append(dot);

  const safeJobUrl = safeJenkinsUrl(run.jobUrl, rootUrl);
  if (safeJobUrl) {
    const appLink = el('a', 'jfs-app-link', run.app || run.jobFullName || 'pipeline');
    appLink.href = safeJobUrl;
    titleLine.append(appLink);
  } else {
    titleLine.append(el('span', 'jfs-app-link', run.app || run.jobFullName || 'pipeline'));
  }

  if (isQueued) {
    titleLine.append(el('span', 'jfs-queued-pill', 'Queued'));
  } else if (run.buildNumber) {
    const safeBuildUrl = safeJenkinsUrl(run.buildUrl, rootUrl);
    const buildLabel = `#${run.buildNumber}`;
    if (safeBuildUrl) {
      const bLink = el('a', 'jfs-build-link', buildLabel);
      bLink.href = safeBuildUrl;
      titleLine.append(bLink);
    } else {
      titleLine.append(el('span', 'jfs-build-link', buildLabel));
    }
  }
  meta.append(titleLine);

  const sub1 = el('div', 'jfs-run-sub', [run.fp, run.sharedLibVersion].filter(Boolean).join(' · ') || run.jobFullName || '');
  meta.append(sub1);

  if (isQueued) {
    const qSub = el('div', 'jfs-run-sub', run.queueWhy || 'Waiting in build queue');
    if (run.queueWhy) qSub.dataset.tip = run.queueWhy;
    meta.append(qSub);
  } else {
    const durStr = run.building ? `${formatDuration(run.durationMillis)}…` : formatDuration(run.durationMillis);
    meta.append(el('div', 'jfs-run-sub jfs-tabular', [formatStartTime(run.startTimeMillis), durStr].filter(Boolean).join(' · ')));
  }

  if (run.gitBranch || run.gitCommitShort) {
    const gitText = [run.gitBranch, run.gitCommitShort].filter(Boolean).join(' @ ');
    const gitLine = el('div', 'jfs-run-sub jfs-run-git', gitText);
    gitLine.dataset.tip = `Git: ${gitText}`;
    meta.append(gitLine);
  }

  if (run.nodeName || run.causeSummary) {
    const infoText = [run.nodeName ? `agent: ${run.nodeName}` : '', run.causeSummary].filter(Boolean).join(' · ');
    const infoLine = el('div', 'jfs-run-sub', infoText);
    infoLine.dataset.tip = infoText;
    meta.append(infoLine);
  }

  if (run.canAbort || run.canRebuild) {
    const actRow = el('div', 'jfs-run-actions');
    if (run.canAbort) {
      actRow.append(mkBtn('Abort', 'jfs-btn jfs-btn-sm jfs-btn-danger', {
        action: 'abort', job: run.jobFullName || '', build: String(run.buildNumber ?? 0), queueId: run.queueId ?? ''
      }));
    }
    if (run.canRebuild) {
      actRow.append(mkBtn('Rebuild', 'jfs-btn jfs-btn-sm', {
        action: 'rebuild', job: run.jobFullName || '', build: String(run.buildNumber ?? 0)
      }));
    }
    meta.append(actRow);
  }

  const mainRow = el('div', 'jfs-run-main');
  const graphWrap = el('div', 'jfs-graph-wrap');
  graphWrap.innerHTML = renderSubwaySvg(run, hubOverrides, (u) => safeJenkinsUrl(u, rootUrl), hubMode);
  mainRow.append(meta, graphWrap);
  card.append(mainRow);
  return card;
}
