/**
 * FR-22 Variant 3: Inline Per-Build Unified Stage Log Drawer.
 * Features: DD.MM.YYYY HH:mm:ss timestamps + toggle, split command/log search
 * with <mark> & ↑/↓ (N/M), Jump to Error, ±3 context lines, per-step copy,
 * clickable http(s) links, noise collapse, smart auto-scroll pause, and icons/tooltips.
 * Zero innerHTML: pure DOM APIs + textContent.
 */

import { normalizeStatus } from './icon-pack-c.js';
import { formatDuration } from './subway-renderer.js';
import {
  el, makeSvgIcon, stripAnsi, splitLineTimestamp,
  appendRichText, buildDisplayItems, copyTextWithFallback
} from './fleet-log-helpers.js';

function iconBtn(iconName, label, cls, tip) {
  const btn = el('button', cls);
  btn.type = 'button';
  if (iconName) btn.append(makeSvgIcon(iconName));
  if (label) btn.append(el('span', 'jfs-btn-label', label));
  if (tip) btn.dataset.tip = tip;
  return btn;
}

export function createLogDrawer(opts) {
  const { runUid, stageInfo, onClose, onRequestFull } = opts;
  const drawer = el('div', 'jfs-log-drawer');
  drawer.dataset.logForUid = runUid;

  const header = el('div', 'jfs-log-header');
  const titleWrap = el('div', 'jfs-log-title-wrap');
  const titleEl = el('span', 'jfs-log-title');
  const durBadge = el('span', 'jfs-log-dur jfs-tabular jfs-hidden');
  titleWrap.append(titleEl, durBadge);

  const controls = el('div', 'jfs-log-controls');
  const newLinesBtn = iconBtn('down', 'Новые строки', 'jfs-btn jfs-btn-sm jfs-new-lines-btn jfs-hidden', 'Прокрутить вниз и возобновить автопрокрутку');
  const jumpErrBtn = iconBtn('jumpErr', 'К ошибке', 'jfs-btn jfs-btn-sm jfs-btn-danger jfs-hidden', 'Перейти к первой ошибке в логе');
  const tsBtn = iconBtn('clock', 'Скрыть время', 'jfs-btn jfs-btn-sm is-active', 'Показать или скрыть метки времени');
  tsBtn.setAttribute('aria-pressed', 'true');
  const errBtn = iconBtn('error', 'Только ошибки', 'jfs-btn jfs-btn-sm', 'Показать ошибки с контекстом ±3 строки');
  errBtn.setAttribute('aria-pressed', 'false');
  const fullBtn = iconBtn('full', 'Весь лог', 'jfs-btn jfs-btn-sm jfs-hidden', 'Загрузить полный лог (до 1 МБ)');
  const copyBtn = iconBtn('copy', 'Скопировать лог', 'jfs-btn jfs-btn-sm', 'Скопировать видимый лог в буфер обмена');
  const closeBtn = iconBtn('close', '', 'jfs-btn jfs-btn-sm jfs-log-close', 'Закрыть панель лога');
  closeBtn.setAttribute('aria-label', 'Закрыть лог');

  controls.append(newLinesBtn, jumpErrBtn, tsBtn, errBtn, fullBtn, copyBtn);
  header.append(titleWrap, controls, closeBtn);

  const subbar = el('div', 'jfs-log-subbar');
  const subLeft = el('div', 'jfs-subbar-left');
  const cmdSearchInput = el('input', 'jfs-search jfs-log-col-search');
  cmdSearchInput.type = 'search';
  cmdSearchInput.placeholder = 'Поиск по командам...';
  cmdSearchInput.dataset.tip = 'Фильтр команд в левой колонке';
  cmdSearchInput.setAttribute('aria-label', 'Поиск по командам');
  subLeft.append(cmdSearchInput);

  const subRight = el('div', 'jfs-subbar-right');
  const logSearchInput = el('input', 'jfs-search jfs-log-col-search');
  logSearchInput.type = 'search';
  logSearchInput.placeholder = 'Поиск в логе...';
  logSearchInput.dataset.tip = 'Поиск подстроки в логе (Enter — далее)';
  logSearchInput.setAttribute('aria-label', 'Поиск в логе');
  const matchCountEl = el('span', 'jfs-search-count jfs-tabular jfs-hidden', '0 / 0');
  const prevMatchBtn = iconBtn('up', '', 'jfs-btn jfs-btn-sm jfs-hidden', 'Предыдущее совпадение');
  const nextMatchBtn = iconBtn('down', '', 'jfs-btn jfs-btn-sm jfs-hidden', 'Следующее совпадение');
  subRight.append(logSearchInput, matchCountEl, prevMatchBtn, nextMatchBtn);
  subbar.append(subLeft, subRight);

  const unified = el('div', 'jfs-log-unified');
  drawer.append(header, subbar, unified);

  const state = {
    stageInfo, data: null, dataSig: '', errorMsg: '', loading: true, fullLoaded: false,
    onlyErrors: false, showTimestamps: true, cmdSearch: '', logSearch: '',
    selectedStepId: null, expandedNoise: new Set(),
    plainLinesCache: [], stepLinesMap: new Map(), marks: [], activeMarkIdx: -1,
    autoFollow: true, initialDataApplied: false
  };
  let suppressScroll = false;

  function setUnifiedScroll(top) {
    suppressScroll = true;
    unified.scrollTop = top;
    requestAnimationFrame(() => { suppressScroll = false; });
  }

  function dataSig(d) {
    if (!d) return '';
    const segs = Array.isArray(d.segments) ? d.segments : [];
    const lines = Array.isArray(d.lines) ? d.lines : [];
    const lastSeg = segs[segs.length - 1];
    const lastSegLines = lastSeg && Array.isArray(lastSeg.lines) ? lastSeg.lines : [];
    return `${d.truncated ? 1 : 0}|${lines.length}|${lines[lines.length - 1] || ''}|${segs.map((s) => `${s.stepId}:${s.status}:${(s.lines || []).length}`).join(',')}|${lastSegLines[lastSegLines.length - 1] || ''}`;
  }

  function updateHeaderMeta() {
    const s = state.stageInfo;
    titleEl.textContent = `${s.job ? `${s.job} #${s.build} → ` : ''}${s.stageName} (${s.stageStatus || 'UNKNOWN'})`;
    durBadge.textContent = s.durationText || '';
    durBadge.classList.toggle('jfs-hidden', !s.durationText);
  }

  function scrollInsideUnified(target, center = false) {
    if (!target || !unified.clientHeight) return;
    const uRect = unified.getBoundingClientRect();
    const tRect = target.getBoundingClientRect();
    const relTop = (tRect.top - uRect.top) + unified.scrollTop;
    if (center) {
      unified.scrollTop = Math.max(0, relTop - (unified.clientHeight - tRect.height) / 2);
    } else if (tRect.top < uRect.top) {
      unified.scrollTop = Math.max(0, relTop - 8);
    } else if (tRect.bottom > uRect.bottom) {
      unified.scrollTop = Math.max(0, relTop - unified.clientHeight + tRect.height + 8);
    }
  }

  function updateMatchUi(scrollToActive = false) {
    const q = state.logSearch.trim();
    const total = state.marks.length;
    const showNav = Boolean(q);
    matchCountEl.classList.toggle('jfs-hidden', !showNav);
    prevMatchBtn.classList.toggle('jfs-hidden', !showNav);
    nextMatchBtn.classList.toggle('jfs-hidden', !showNav);
    if (!showNav) return;

    for (const m of state.marks) m.classList.remove('is-active');
    if (total === 0) { state.activeMarkIdx = -1; matchCountEl.textContent = '0 / 0'; return; }
    if (state.activeMarkIdx < 0 || state.activeMarkIdx >= total) state.activeMarkIdx = 0;
    const cur = state.marks[state.activeMarkIdx];
    cur.classList.add('is-active');
    matchCountEl.textContent = `${state.activeMarkIdx + 1} / ${total}`;
    if (scrollToActive) scrollInsideUnified(cur, false);
  }

  function jumpToFirstError() {
    const target = unified.querySelector('.jfs-log-line.is-err, .jfs-log-line.is-warn, .jfs-log-row.is-err-step');
    if (target) scrollInsideUnified(target, true);
  }

  function appendDisplayItems(container, items, segStatus, offsetBase = 0) {
    const qLower = state.logSearch.trim().toLowerCase();
    const frag = document.createDocumentFragment();
    for (const item of items) {
      if (item.type === 'gap') {
        frag.append(el('div', 'jfs-log-gap', '···'));
        continue;
      }
      if (item.type === 'noise') {
        const btn = el('button', 'jfs-noise-toggle', `▸ Скрыто ${item.count} строк загрузки (показать)`);
        btn.type = 'button';
        btn.dataset.noiseKey = item.key;
        frag.append(btn);
        continue;
      }
      state.plainLinesCache.push(item.plain);
      const lineEl = el('div', 'jfs-log-line');
      if (/\b(ERROR|FATAL|EXCEPTION|FAILED)\b|^\s*Caused by:/i.test(item.plain) || segStatus === 'FAILED' || segStatus === 'ABORTED') {
        lineEl.classList.add('is-err');
      } else if (/\b(WARN|WARNING)\b/i.test(item.plain) || segStatus === 'UNSTABLE') {
        lineEl.classList.add('is-warn');
      }
      const { ts, rest } = splitLineTimestamp(item.raw, offsetBase + item.index + 1);
      lineEl.append(el('span', 'jfs-log-ts jfs-tabular', ts));
      appendRichText(lineEl, rest, qLower, (m) => state.marks.push(m));
      frag.append(lineEl);
    }
    container.append(frag);
  }

  function renderBody() {
    const s = state.stageInfo;
    updateHeaderMeta();

    suppressScroll = true;
    unified.textContent = '';
    requestAnimationFrame(() => { suppressScroll = false; });
    unified.classList.toggle('jfs-hide-ts', !state.showTimestamps);
    state.plainLinesCache = [];
    state.stepLinesMap.clear();
    state.marks = [];

    if (state.loading && !state.data) {
      subbar.classList.add('jfs-hidden');
      jumpErrBtn.classList.add('jfs-hidden');
      unified.append(el('div', 'jfs-log-empty', s.errorSummary ? `Summary: ${s.errorSummary}\nЗагрузка лога...` : 'Загрузка лога...'));
      return;
    }
    if (state.errorMsg && !state.data) {
      subbar.classList.add('jfs-hidden');
      jumpErrBtn.classList.add('jfs-hidden');
      unified.append(el('div', 'jfs-log-empty', state.errorMsg));
      return;
    }

    const data = state.data || {};
    const segments = Array.isArray(data.segments) ? data.segments : [];
    const rawLines = Array.isArray(data.lines) ? data.lines : [];
    const qLower = state.logSearch.trim().toLowerCase();
    fullBtn.classList.toggle('jfs-hidden', !data.truncated || state.fullLoaded);
    subbar.classList.remove('jfs-hidden');
    subLeft.classList.toggle('jfs-hidden', segments.length === 0);

    if (segments.length > 0) {
      const cmdQ = state.cmdSearch.trim().toLowerCase();
      let renderedRows = 0;
      segments.forEach((seg, idx) => {
        const sid = seg.stepId || String(idx);
        const segLines = Array.isArray(seg.lines) ? seg.lines : [];
        state.stepLinesMap.set(sid, segLines.map(stripAnsi).join('\n'));
        if (cmdQ && !`${seg.command || ''} ${seg.detail || ''} ${seg.status || ''}`.toLowerCase().includes(cmdQ)) return;
        renderedRows += 1;

        const segSt = normalizeStatus(seg.status);
        const isErrStep = segSt === 'FAILED' || segSt === 'ABORTED' || segSt === 'UNSTABLE';
        const isSelected = state.selectedStepId === sid;
        const isDimmed = Boolean(state.selectedStepId) && !isSelected;

        const row = el('div', `jfs-log-row${isSelected ? ' is-selected' : ''}${isDimmed ? ' is-dimmed' : ''}${isErrStep ? ' is-err-step' : ''}`);
        const stepCell = el('div', 'jfs-row-step');
        const sticky = el('div', 'jfs-row-step-sticky');
        const stepBtn = el('button', 'jfs-row-step-btn');
        stepBtn.type = 'button';
        stepBtn.dataset.stepId = sid;
        stepBtn.setAttribute('aria-pressed', isSelected ? 'true' : 'false');

        const dot = el('span', 'jfs-step-dot');
        dot.dataset.status = segSt;
        const info = el('span', 'jfs-step-info');
        info.append(
          el('span', 'jfs-step-cmd', seg.command || 'step'),
          el('span', 'jfs-step-sub jfs-tabular', [seg.detail || '', formatDuration(seg.durationMillis)].filter(Boolean).join(' · '))
        );
        stepBtn.append(dot, info);

        const stepCopyBtn = iconBtn('copy', '', 'jfs-step-copy-btn', 'Скопировать лог команды');
        stepCopyBtn.dataset.copyStep = sid;
        sticky.append(stepBtn, stepCopyBtn);
        stepCell.append(sticky);

        const linesPane = el('div', 'jfs-row-lines');
        if (isDimmed) {
          linesPane.append(el('span', 'jfs-log-muted', 'Скрыто фильтром шага — кликните по шагу, чтобы показать'));
        } else {
          const items = buildDisplayItems(segLines, segSt, {
            onlyErrors: state.onlyErrors, queryLower: qLower, stepKey: sid, expandedNoise: state.expandedNoise
          });
          if (items.length > 0) appendDisplayItems(linesPane, items, segSt, 0);
          else linesPane.append(el('span', 'jfs-log-muted', segLines.length ? '(нет совпадений по фильтру)' : '(нет вывода консоли для этого шага)'));
        }
        row.append(stepCell, linesPane);
        unified.append(row);
      });
      if (renderedRows === 0) unified.append(el('div', 'jfs-log-empty', 'Команды по фильтру не найдены.'));
    } else if (rawLines.length > 0) {
      const items = buildDisplayItems(rawLines, s.stageStatus, {
        onlyErrors: state.onlyErrors, queryLower: qLower, stepKey: 'flat', expandedNoise: state.expandedNoise
      });
      const wrap = el('div', 'jfs-log-flat');
      if (items.length > 0) appendDisplayItems(wrap, items, normalizeStatus(s.stageStatus), 0);
      else wrap.append(el('div', 'jfs-log-empty', 'Совпадений в логе не найдено.'));
      unified.append(wrap);
    } else {
      unified.append(el('div', 'jfs-log-empty', s.errorSummary || 'Нет строк лога для этой стадии.'));
    }

    const hasErrors = Boolean(unified.querySelector('.jfs-log-line.is-err, .jfs-log-line.is-warn, .jfs-log-row.is-err-step'));
    jumpErrBtn.classList.toggle('jfs-hidden', !hasErrors);
    updateMatchUi(false);
  }

  unified.addEventListener('click', async (e) => {
    const copyStepBtn = e.target.closest('[data-copy-step]');
    if (copyStepBtn) {
      const text = state.stepLinesMap.get(copyStepBtn.dataset.copyStep) || '';
      const ok = await copyTextWithFallback(text);
      copyStepBtn.classList.toggle('is-copied', ok);
      setTimeout(() => copyStepBtn.classList.remove('is-copied'), 1200);
      return;
    }
    const noiseBtn = e.target.closest('[data-noise-key]');
    if (noiseBtn) {
      const prevScroll = unified.scrollTop;
      state.expandedNoise.add(noiseBtn.dataset.noiseKey);
      renderBody();
      setUnifiedScroll(prevScroll);
      return;
    }
    const stepBtn = e.target.closest('[data-step-id]');
    if (stepBtn) { state.selectedStepId = state.selectedStepId === stepBtn.dataset.stepId ? null : stepBtn.dataset.stepId; renderBody(); }
  });

  unified.addEventListener('scroll', () => {
    if (suppressScroll || normalizeStatus(state.stageInfo.stageStatus) !== 'RUNNING') return;
    const atBottom = unified.scrollHeight - unified.scrollTop - unified.clientHeight < 28;
    state.autoFollow = atBottom;
    newLinesBtn.classList.toggle('jfs-hidden', atBottom);
  });

  cmdSearchInput.addEventListener('input', () => { state.cmdSearch = cmdSearchInput.value; renderBody(); });
  logSearchInput.addEventListener('input', () => { state.logSearch = logSearchInput.value; state.activeMarkIdx = 0; renderBody(); });
  logSearchInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && state.marks.length > 0) {
      e.preventDefault();
      state.activeMarkIdx = (state.activeMarkIdx + (e.shiftKey ? -1 : 1) + state.marks.length) % state.marks.length;
      updateMatchUi(true);
    }
  });
  prevMatchBtn.addEventListener('click', () => {
    if (!state.marks.length) return;
    state.activeMarkIdx = (state.activeMarkIdx - 1 + state.marks.length) % state.marks.length; updateMatchUi(true);
  });
  nextMatchBtn.addEventListener('click', () => {
    if (!state.marks.length) return;
    state.activeMarkIdx = (state.activeMarkIdx + 1) % state.marks.length; updateMatchUi(true);
  });
  jumpErrBtn.addEventListener('click', jumpToFirstError);
  newLinesBtn.addEventListener('click', () => { state.autoFollow = true; setUnifiedScroll(unified.scrollHeight); newLinesBtn.classList.add('jfs-hidden'); });
  tsBtn.addEventListener('click', () => {
    state.showTimestamps = !state.showTimestamps;
    tsBtn.querySelector('.jfs-btn-label').textContent = state.showTimestamps ? 'Скрыть время' : 'Время';
    tsBtn.classList.toggle('is-active', state.showTimestamps);
    tsBtn.setAttribute('aria-pressed', state.showTimestamps ? 'true' : 'false');
    unified.classList.toggle('jfs-hide-ts', !state.showTimestamps);
  });
  errBtn.addEventListener('click', () => {
    state.onlyErrors = !state.onlyErrors;
    errBtn.classList.toggle('is-active', state.onlyErrors);
    errBtn.setAttribute('aria-pressed', state.onlyErrors ? 'true' : 'false');
    renderBody();
  });
  fullBtn.addEventListener('click', () => { state.fullLoaded = true; fullBtn.disabled = true; onRequestFull(state); });
  copyBtn.addEventListener('click', async () => {
    const ok = await copyTextWithFallback(state.plainLinesCache.join('\n'));
    const lbl = copyBtn.querySelector('.jfs-btn-label');
    lbl.textContent = ok ? 'Скопировано ✓' : 'Не удалось';
    setTimeout(() => { lbl.textContent = 'Скопировать лог'; }, 1500);
  });
  closeBtn.addEventListener('click', () => onClose(runUid));

  renderBody();
  return {
    el: drawer,
    state,
    setStage(nextStageInfo) {
      state.stageInfo = nextStageInfo; state.data = null; state.dataSig = ''; state.errorMsg = '';
      state.loading = true; state.fullLoaded = false; state.selectedStepId = null;
      state.expandedNoise.clear(); state.autoFollow = true; state.initialDataApplied = false;
      newLinesBtn.classList.add('jfs-hidden');
      renderBody();
    },
    syncStageInfo(patch) {
      Object.assign(state.stageInfo, patch);
      updateHeaderMeta();
      if (normalizeStatus(state.stageInfo.stageStatus) !== 'RUNNING') {
        newLinesBtn.classList.add('jfs-hidden');
      }
    },
    setData(data) {
      const prevScroll = unified.scrollTop;
      const isFirst = !state.initialDataApplied;
      const nextSig = dataSig(data);
      state.initialDataApplied = true;
      state.loading = false; state.errorMsg = ''; state.data = data;
      if (!isFirst && nextSig === state.dataSig) {
        updateHeaderMeta();
        return;
      }
      state.dataSig = nextSig;
      renderBody();
      const st = normalizeStatus(state.stageInfo.stageStatus);
      if (isFirst && (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE')) {
        jumpToFirstError();
      } else if (st === 'RUNNING' && state.autoFollow) {
        setUnifiedScroll(unified.scrollHeight);
        newLinesBtn.classList.add('jfs-hidden');
      } else if (!isFirst) {
        setUnifiedScroll(prevScroll);
        if (st === 'RUNNING') newLinesBtn.classList.remove('jfs-hidden');
      }
    },
    setError(msg) { state.loading = false; state.errorMsg = msg; renderBody(); }
  };
}
