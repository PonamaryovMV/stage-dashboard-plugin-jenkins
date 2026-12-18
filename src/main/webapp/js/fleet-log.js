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
  appendRichText, buildDisplayItems, copyTextWithFallback,
  computeVirtualWindow, countSubstringMatches, buildLogPermalink, mergeIncrementalLogData
} from './fleet-log-helpers.js';

const VIRTUAL_THRESHOLD = 400;
const EST_LINE_HEIGHT = 18;
const VIRTUAL_OVERSCAN = 25;

function iconBtn(iconName, label, cls, tip) {
  const btn = el('button', cls);
  btn.type = 'button';
  if (iconName) btn.append(makeSvgIcon(iconName));
  if (label) btn.append(el('span', 'jfs-btn-label', label));
  if (tip) btn.dataset.tip = tip;
  return btn;
}

export function createLogDrawer(opts) {
  const { runUid, stageInfo, onClose, onRequestFull, onDownloadRaw, i18n = {} } = opts;
  const t = (key, fallback) => i18n[key] || fallback;
  const drawer = el('div', 'jfs-log-drawer');
  drawer.dataset.logForUid = runUid;

  const header = el('div', 'jfs-log-header');
  const titleWrap = el('div', 'jfs-log-title-wrap');
  const titleEl = el('span', 'jfs-log-title');
  const durBadge = el('span', 'jfs-log-dur jfs-tabular jfs-hidden');
  titleWrap.append(titleEl, durBadge);

  const controls = el('div', 'jfs-log-controls');
  const newLinesBtn = iconBtn('down', t('log.newLines', 'New lines'), 'jfs-btn jfs-btn-sm jfs-new-lines-btn jfs-hidden', t('log.newLinesTip', 'Scroll to bottom and resume auto-scroll'));
  const jumpErrBtn = iconBtn('jumpErr', t('log.jumpError', 'To error'), 'jfs-btn jfs-btn-sm jfs-btn-danger jfs-hidden', t('log.jumpErrorTip', 'Jump to first error in log'));
  const tsBtn = iconBtn('clock', t('log.hideTime', 'Hide time'), 'jfs-btn jfs-btn-sm is-active', t('log.timeTip', 'Show or hide timestamps'));
  tsBtn.setAttribute('aria-pressed', 'true');
  const errBtn = iconBtn('error', t('log.onlyErrors', 'Only errors'), 'jfs-btn jfs-btn-sm', t('log.onlyErrorsTip', 'Show errors with ±3 context lines'));
  errBtn.setAttribute('aria-pressed', 'false');
  const fullBtn = iconBtn('full', t('log.fullLog', 'Full log'), 'jfs-btn jfs-btn-sm jfs-hidden', t('log.fullLogTip', 'Load full stage log (up to 1 MB)'));
  const downloadBtn = iconBtn('download', t('log.download', '.log'), 'jfs-btn jfs-btn-sm', t('log.downloadTip', 'Download raw stage log (.log)'));
  const copyBtn = iconBtn('copy', t('log.copyLog', 'Copy log'), 'jfs-btn jfs-btn-sm', t('log.copyLogTip', 'Copy visible log to clipboard'));
  const closeBtn = iconBtn('close', '', 'jfs-btn jfs-btn-sm jfs-log-close', t('log.closeTip', 'Close log panel'));
  closeBtn.setAttribute('aria-label', t('log.closeAria', 'Close log'));

  controls.append(newLinesBtn, jumpErrBtn, tsBtn, errBtn, fullBtn, downloadBtn, copyBtn);
  header.append(titleWrap, controls, closeBtn);

  const subbar = el('div', 'jfs-log-subbar');
  const subLeft = el('div', 'jfs-subbar-left');
  const cmdSearchInput = el('input', 'jfs-search jfs-log-col-search');
  cmdSearchInput.type = 'search';
  cmdSearchInput.placeholder = t('log.cmdSearchPlaceholder', 'Filter commands...');
  cmdSearchInput.dataset.tip = t('log.cmdSearchTip', 'Filter commands in the left column');
  cmdSearchInput.setAttribute('aria-label', t('log.cmdSearchPlaceholder', 'Filter commands...'));
  subLeft.append(cmdSearchInput);

  const subRight = el('div', 'jfs-subbar-right');
  const logSearchInput = el('input', 'jfs-search jfs-log-col-search');
  logSearchInput.type = 'search';
  logSearchInput.placeholder = t('log.logSearchPlaceholder', 'Search in log...');
  logSearchInput.dataset.tip = t('log.logSearchTip', 'Search substring in log (Enter — next)');
  logSearchInput.setAttribute('aria-label', t('log.logSearchPlaceholder', 'Search in log...'));
  const matchCountEl = el('span', 'jfs-search-count jfs-tabular jfs-hidden', '0 / 0');
  const prevMatchBtn = iconBtn('up', '', 'jfs-btn jfs-btn-sm jfs-hidden', t('log.prevMatchTip', 'Previous match'));
  const nextMatchBtn = iconBtn('down', '', 'jfs-btn jfs-btn-sm jfs-hidden', t('log.nextMatchTip', 'Next match'));
  subRight.append(logSearchInput, matchCountEl, prevMatchBtn, nextMatchBtn);
  subbar.append(subLeft, subRight);

  const unified = el('div', 'jfs-log-unified');
  drawer.append(header, subbar, unified);

  const state = {
    stageInfo, data: null, dataSig: '', errorMsg: '', loading: true, fullLoaded: false,
    nextByte: null,
    onlyErrors: false, showTimestamps: true, cmdSearch: '', logSearch: '',
    selectedStepId: null, expandedNoise: new Set(),
    plainLinesCache: [], stepLinesMap: new Map(), stepCommandMap: new Map(), marks: [], matchEntries: [], activeMarkIdx: -1,
    virtualPanes: [], lineLookup: new Map(), firstErrorTarget: null,
    highlightedLine: null, pendingTargetLine: stageInfo.targetLine || null,
    autoFollow: true, initialDataApplied: false
  };
  let suppressScroll = false;
  let scrollRaf = 0;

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
    downloadBtn.classList.toggle('jfs-hidden', !(s.job && s.build && s.nodeId && onDownloadRaw));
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

  function createItemNode(item, segStatus, qLower, globalLineNum, activeLocalMarkIdx) {
    if (item.type === 'gap') return el('div', 'jfs-log-gap', '···');
    if (item.type === 'noise') {
      const btn = el('button', 'jfs-noise-toggle', `${t('log.hiddenNoisePrefix', '▸ Hidden')} ${item.count} ${t('log.hiddenNoiseSuffix', 'download lines (show)')}`);
      btn.type = 'button';
      btn.dataset.noiseKey = item.key;
      return btn;
    }
    const lineEl = el('div', 'jfs-log-line');
    if (globalLineNum) lineEl.dataset.lineNum = String(globalLineNum);
    if (state.highlightedLine && globalLineNum === state.highlightedLine) lineEl.classList.add('is-permalink');
    if (/\b(ERROR|FATAL|EXCEPTION|FAILED)\b|^\s*Caused by:/i.test(item.plain) || segStatus === 'FAILED' || segStatus === 'ABORTED') {
      lineEl.classList.add('is-err');
    } else if (/\b(WARN|WARNING)\b/i.test(item.plain) || segStatus === 'UNSTABLE') {
      lineEl.classList.add('is-warn');
    }
    if (globalLineNum) {
      const lnumBtn = el('button', 'jfs-log-lnum jfs-tabular', String(globalLineNum));
      lnumBtn.type = 'button';
      lnumBtn.dataset.copyLine = String(globalLineNum);
      lnumBtn.dataset.tip = t('log.copyLink', 'Copy link to line');
      lineEl.append(lnumBtn);
    }
    const { ts, rest } = splitLineTimestamp(item.raw, globalLineNum || (item.index + 1));
    lineEl.append(el('span', 'jfs-log-ts jfs-tabular', ts));
    let localIdx = 0;
    appendRichText(lineEl, rest, qLower, (m) => {
      if (activeLocalMarkIdx !== -1 && localIdx === activeLocalMarkIdx) m.classList.add('is-active');
      localIdx += 1;
    });
    return lineEl;
  }

  function renderPaneSlice(vp) {
    const uScroll = unified.scrollTop;
    const uHeight = unified.clientHeight || 380;
    const paneTop = vp.container.offsetTop;
    const relScroll = Math.max(0, uScroll - paneTop);
    const viewTopInPane = uScroll > paneTop ? relScroll : 0;
    const visibleHeightInPane = Math.max(0, (uScroll + uHeight) - Math.max(uScroll, paneTop));
    const win = vp.virtualize
      ? computeVirtualWindow(vp.items.length, viewTopInPane, visibleHeightInPane || uHeight, EST_LINE_HEIGHT, VIRTUAL_OVERSCAN)
      : { startIdx: 0, endIdx: vp.items.length, topPx: 0, bottomPx: 0 };

    const activeEntry = state.activeMarkIdx >= 0 ? state.matchEntries[state.activeMarkIdx] : null;
    const activeItemIdx = (activeEntry && activeEntry.paneIdx === vp.paneIdx) ? activeEntry.itemIdx : -1;
    const activeLocalIdx = (activeEntry && activeEntry.paneIdx === vp.paneIdx) ? activeEntry.localMarkIdx : -1;

    vp.topSpacer.style.height = `${win.topPx}px`;
    vp.bottomSpacer.style.height = `${win.bottomPx}px`;
    vp.sliceEl.textContent = '';
    const qLower = state.logSearch.trim().toLowerCase();
    const frag = document.createDocumentFragment();
    for (let i = win.startIdx; i < win.endIdx; i += 1) {
      const item = vp.items[i];
      const gLine = item.type === 'line' ? vp.lineNumbers[i] : 0;
      const localMark = (i === activeItemIdx) ? activeLocalIdx : -1;
      frag.append(createItemNode(item, vp.segStatus, qLower, gLine, localMark));
    }
    vp.sliceEl.append(frag);
  }

  function renderVirtualSlices() {
    for (const vp of state.virtualPanes) {
      renderPaneSlice(vp);
    }
  }

  function scrollToPaneItem(paneIdx, itemIdx, center = true) {
    const vp = state.virtualPanes[paneIdx];
    if (!vp) return;
    if (vp.virtualize) {
      const approxTop = vp.container.offsetTop + itemIdx * EST_LINE_HEIGHT;
      setUnifiedScroll(Math.max(0, approxTop - (center ? (unified.clientHeight || 380) / 2 : 24)));
      renderVirtualSlices();
    }
    const item = vp.items[itemIdx];
    if (item && item.type === 'line') {
      const gLine = vp.lineNumbers[itemIdx];
      const lineEl = vp.sliceEl.querySelector(`[data-line-num="${gLine}"]`);
      if (lineEl) scrollInsideUnified(lineEl, center);
    }
  }

  function updateMatchUi(scrollToActive = false) {
    const q = state.logSearch.trim();
    const total = state.matchEntries.length;
    const showNav = Boolean(q);
    matchCountEl.classList.toggle('jfs-hidden', !showNav);
    prevMatchBtn.classList.toggle('jfs-hidden', !showNav);
    nextMatchBtn.classList.toggle('jfs-hidden', !showNav);
    if (!showNav) return;

    if (total === 0) {
      state.activeMarkIdx = -1;
      matchCountEl.textContent = '0 / 0';
      renderVirtualSlices();
      return;
    }
    if (state.activeMarkIdx < 0 || state.activeMarkIdx >= total) state.activeMarkIdx = 0;
    const cur = state.matchEntries[state.activeMarkIdx];
    matchCountEl.textContent = `${state.activeMarkIdx + 1} / ${total}`;
    if (scrollToActive) {
      scrollToPaneItem(cur.paneIdx, cur.itemIdx, false);
    }
    renderVirtualSlices();
    if (scrollToActive) {
      const activeMark = unified.querySelector('.jfs-log-mark.is-active');
      if (activeMark) scrollInsideUnified(activeMark, false);
    }
  }

  function jumpToFirstError() {
    if (state.firstErrorTarget) {
      scrollToPaneItem(state.firstErrorTarget.paneIdx, state.firstErrorTarget.itemIdx, true);
      return;
    }
    const target = unified.querySelector('.jfs-log-row.is-err-step');
    if (target) scrollInsideUnified(target, true);
  }

  function scrollToLine(lineNum) {
    const loc = state.lineLookup.get(lineNum);
    if (!loc) return false;
    state.highlightedLine = lineNum;
    scrollToPaneItem(loc.paneIdx, loc.itemIdx, true);
    renderVirtualSlices();
    const lineEl = unified.querySelector(`[data-line-num="${lineNum}"]`);
    if (lineEl) scrollInsideUnified(lineEl, true);
    return true;
  }

  function registerPane(container, items, segStatus, lineBase, virtualize) {
    const paneIdx = state.virtualPanes.length;
    const qLower = state.logSearch.trim().toLowerCase();
    const lineNumbers = new Array(items.length).fill(0);
    for (let i = 0; i < items.length; i += 1) {
      const item = items[i];
      if (item.type !== 'line') continue;
      const gLine = lineBase + item.index + 1;
      lineNumbers[i] = gLine;
      state.plainLinesCache.push(item.plain);
      state.lineLookup.set(gLine, { paneIdx, itemIdx: i });
      const isErr = /\b(ERROR|FATAL|EXCEPTION|FAILED)\b|^\s*Caused by:/i.test(item.plain) || segStatus === 'FAILED' || segStatus === 'ABORTED';
      const isWarn = /\b(WARN|WARNING)\b/i.test(item.plain) || segStatus === 'UNSTABLE';
      if ((isErr || isWarn) && !state.firstErrorTarget) {
        state.firstErrorTarget = { paneIdx, itemIdx: i };
      }
      if (qLower) {
        const matchesInLine = countSubstringMatches(item.plain, qLower);
        for (let m = 0; m < matchesInLine; m += 1) {
          state.matchEntries.push({ paneIdx, itemIdx: i, localMarkIdx: m, globalLineNum: gLine });
        }
      }
    }
    const topSpacer = el('div', 'jfs-log-vspacer');
    const sliceEl = el('div', 'jfs-log-vslice');
    const bottomSpacer = el('div', 'jfs-log-vspacer');
    container.append(topSpacer, sliceEl, bottomSpacer);
    state.virtualPanes.push({
      paneIdx, container, topSpacer, sliceEl, bottomSpacer, items, segStatus, lineNumbers, virtualize
    });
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
    state.stepCommandMap.clear();
    state.marks = [];
    state.matchEntries = [];
    state.virtualPanes = [];
    state.lineLookup.clear();
    state.firstErrorTarget = null;

    if (state.loading && !state.data) {
      subbar.classList.add('jfs-hidden');
      jumpErrBtn.classList.add('jfs-hidden');
      const loadingMsg = t('log.loading', 'Loading log...');
      unified.append(el('div', 'jfs-log-empty', s.errorSummary ? `Summary: ${s.errorSummary}\n${loadingMsg}` : loadingMsg));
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

    if (data.truncated && !state.fullLoaded) {
      const truncBanner = el('div', 'jfs-log-trunc-banner');
      truncBanner.append(el('span', 'jfs-log-trunc-text', t('log.truncatedBanner', 'Beginning of log truncated (showing latest 128 KB)')));
      const loadFullBannerBtn = iconBtn('full', t('log.loadFull', 'Load full log'), 'jfs-btn jfs-btn-sm', t('log.fullLogTip', 'Load full stage log (up to 2 MB)'));
      loadFullBannerBtn.dataset.loadFullLog = '1';
      truncBanner.append(loadFullBannerBtn);
      unified.append(truncBanner);
    }

    if (segments.length > 0) {
      const cmdQ = state.cmdSearch.trim().toLowerCase();
      let renderedRows = 0;
      const totalSegLines = segments.reduce((acc, seg) => acc + (Array.isArray(seg.lines) ? seg.lines.length : 0), 0);
      const useVirtual = totalSegLines > VIRTUAL_THRESHOLD;
      let lineBase = 0;
      segments.forEach((seg, idx) => {
        const sid = seg.stepId || String(idx);
        const segLines = Array.isArray(seg.lines) ? seg.lines : [];
        const segLineBase = lineBase;
        lineBase += segLines.length;
        state.stepLinesMap.set(sid, segLines.map(stripAnsi).join('\n'));
        state.stepCommandMap.set(sid, seg.fullCommand || [seg.command, seg.detail].filter(Boolean).join(' ') || 'step');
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

        const stepCopyBtn = iconBtn('copy', '', 'jfs-step-copy-btn', t('log.stepCopyCmdTip', 'Copy command'));
        stepCopyBtn.dataset.copyStepCmd = sid;
        stepCopyBtn.setAttribute('aria-label', t('log.stepCopyCmdTip', 'Copy command'));
        sticky.append(stepBtn, stepCopyBtn);
        stepCell.append(sticky);

        const linesPane = el('div', 'jfs-row-lines');
        if (isDimmed) {
          linesPane.append(el('span', 'jfs-log-muted', t('log.stepHidden', 'Hidden by step filter — click step to show')));
        } else {
          if (segLines.length > 0) {
            const segLogCopyBtn = iconBtn('copy', '', 'jfs-seg-log-copy-btn', t('log.stepCopyTip', 'Copy command log'));
            segLogCopyBtn.dataset.copyStep = sid;
            segLogCopyBtn.setAttribute('aria-label', t('log.stepCopyTip', 'Copy command log'));
            linesPane.append(segLogCopyBtn);
          }
          const items = buildDisplayItems(segLines, segSt, {
            onlyErrors: state.onlyErrors, queryLower: qLower, stepKey: sid, expandedNoise: state.expandedNoise
          });
          if (items.length > 0) registerPane(linesPane, items, segSt, segLineBase, useVirtual);
          else linesPane.append(el('span', 'jfs-log-muted', segLines.length ? t('log.noFilterMatch', '(no matches for active filter)') : t('log.noConsoleOutput', '(no console output for this step)')));
        }
        row.append(stepCell, linesPane);
        unified.append(row);
      });
      if (renderedRows === 0) unified.append(el('div', 'jfs-log-empty', t('log.noCommandsMatch', 'No commands match filter.')));
    } else if (rawLines.length > 0) {
      const items = buildDisplayItems(rawLines, s.stageStatus, {
        onlyErrors: state.onlyErrors, queryLower: qLower, stepKey: 'flat', expandedNoise: state.expandedNoise
      });
      const wrap = el('div', 'jfs-log-flat');
      if (items.length > 0) registerPane(wrap, items, normalizeStatus(s.stageStatus), 0, items.length > VIRTUAL_THRESHOLD);
      else wrap.append(el('div', 'jfs-log-empty', t('log.noLogMatch', 'No matches found in log.')));
      unified.append(wrap);
    } else {
      unified.append(el('div', 'jfs-log-empty', s.errorSummary || t('log.noLines', 'No log lines for this stage.')));
    }

    renderVirtualSlices();
    const hasErrors = Boolean(state.firstErrorTarget || unified.querySelector('.jfs-log-row.is-err-step'));
    jumpErrBtn.classList.toggle('jfs-hidden', !hasErrors);
    updateMatchUi(false);
  }

  unified.addEventListener('click', async (e) => {
    if (e.target.closest('[data-load-full-log]')) {
      state.fullLoaded = true;
      fullBtn.classList.add('jfs-hidden');
      if (onRequestFull) onRequestFull();
      return;
    }
    const lineCopyBtn = e.target.closest('[data-copy-line]');
    if (lineCopyBtn) {
      const lineNum = Number(lineCopyBtn.dataset.copyLine);
      const s = state.stageInfo;
      const link = buildLogPermalink(window.location.href, { job: s.job, build: s.build, nodeId: s.nodeId, line: lineNum });
      const ok = await copyTextWithFallback(link);
      state.highlightedLine = lineNum;
      renderVirtualSlices();
      lineCopyBtn.classList.toggle('is-copied', ok);
      if (ok) lineCopyBtn.dataset.tip = t('log.linkCopied', 'Link copied');
      setTimeout(() => {
        lineCopyBtn.classList.remove('is-copied');
        lineCopyBtn.dataset.tip = t('log.copyLink', 'Copy link to line');
      }, 1200);
      return;
    }
    const copyCmdBtn = e.target.closest('[data-copy-step-cmd]');
    if (copyCmdBtn) {
      const text = state.stepCommandMap.get(copyCmdBtn.dataset.copyStepCmd) || '';
      const ok = await copyTextWithFallback(text);
      copyCmdBtn.classList.toggle('is-copied', ok);
      setTimeout(() => copyCmdBtn.classList.remove('is-copied'), 1200);
      return;
    }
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
      renderVirtualSlices();
      return;
    }
    const stepBtn = e.target.closest('[data-step-id]');
    if (stepBtn) { state.selectedStepId = state.selectedStepId === stepBtn.dataset.stepId ? null : stepBtn.dataset.stepId; renderBody(); }
  });

  unified.addEventListener('scroll', () => {
    if (state.virtualPanes.some((vp) => vp.virtualize)) {
      if (!scrollRaf) {
        scrollRaf = requestAnimationFrame(() => {
          scrollRaf = 0;
          renderVirtualSlices();
        });
      }
    }
    if (suppressScroll || normalizeStatus(state.stageInfo.stageStatus) !== 'RUNNING') return;
    const atBottom = unified.scrollHeight - unified.scrollTop - unified.clientHeight < 28;
    state.autoFollow = atBottom;
    newLinesBtn.classList.toggle('jfs-hidden', atBottom);
  });

  cmdSearchInput.addEventListener('input', () => { state.cmdSearch = cmdSearchInput.value; renderBody(); });
  logSearchInput.addEventListener('input', () => { state.logSearch = logSearchInput.value; state.activeMarkIdx = 0; renderBody(); });
  logSearchInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && state.matchEntries.length > 0) {
      e.preventDefault();
      state.activeMarkIdx = (state.activeMarkIdx + (e.shiftKey ? -1 : 1) + state.matchEntries.length) % state.matchEntries.length;
      updateMatchUi(true);
    }
  });
  prevMatchBtn.addEventListener('click', () => {
    if (!state.matchEntries.length) return;
    state.activeMarkIdx = (state.activeMarkIdx - 1 + state.matchEntries.length) % state.matchEntries.length; updateMatchUi(true);
  });
  nextMatchBtn.addEventListener('click', () => {
    if (!state.matchEntries.length) return;
    state.activeMarkIdx = (state.activeMarkIdx + 1) % state.matchEntries.length; updateMatchUi(true);
  });
  jumpErrBtn.addEventListener('click', jumpToFirstError);
  newLinesBtn.addEventListener('click', () => { state.autoFollow = true; setUnifiedScroll(unified.scrollHeight); renderVirtualSlices(); newLinesBtn.classList.add('jfs-hidden'); });
  tsBtn.addEventListener('click', () => {
    state.showTimestamps = !state.showTimestamps;
    tsBtn.querySelector('.jfs-btn-label').textContent = state.showTimestamps
      ? t('log.hideTime', 'Hide time')
      : t('log.showTime', 'Time');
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
  downloadBtn.addEventListener('click', () => { if (onDownloadRaw) onDownloadRaw(state.stageInfo); });
  copyBtn.addEventListener('click', async () => {
    const ok = await copyTextWithFallback(state.plainLinesCache.join('\n'));
    const lbl = copyBtn.querySelector('.jfs-btn-label');
    lbl.textContent = ok ? t('log.copied', 'Copied ✓') : t('log.copyFailed', 'Copy failed');
    setTimeout(() => { lbl.textContent = t('log.copyLog', 'Copy log'); }, 1500);
  });
  closeBtn.addEventListener('click', () => onClose(runUid));

  renderBody();
  return {
    el: drawer,
    state,
    setStage(nextStageInfo) {
      state.stageInfo = nextStageInfo; state.data = null; state.dataSig = ''; state.errorMsg = '';
      state.loading = true; state.fullLoaded = false; state.nextByte = null; state.selectedStepId = null;
      state.expandedNoise.clear(); state.autoFollow = true; state.initialDataApplied = false;
      state.highlightedLine = null; state.pendingTargetLine = nextStageInfo.targetLine || null;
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
    setData(rawData, { incremental = false } = {}) {
      const prevScroll = unified.scrollTop;
      const isFirst = !state.initialDataApplied;
      let data = rawData;
      if (incremental && data && !data.reset && state.data) {
        const noNewLines = (!data.lines || data.lines.length === 0) && (!data.segments || data.segments.length === 0);
        if (noNewLines) {
          if (Number.isFinite(data.nextByte)) state.nextByte = data.nextByte;
          state.initialDataApplied = true;
          state.loading = false; state.errorMsg = '';
          updateHeaderMeta();
          return;
        }
        data = mergeIncrementalLogData(state.data, data);
      }
      state.nextByte = (data && Number.isFinite(data.nextByte)) ? data.nextByte : null;
      const nextSig = dataSig(data);
      state.initialDataApplied = true;
      state.loading = false; state.errorMsg = ''; state.data = data;
      if (!isFirst && nextSig === state.dataSig) {
        updateHeaderMeta();
        return;
      }
      state.dataSig = nextSig;
      renderBody();
      const targetLine = state.pendingTargetLine;
      if (targetLine && scrollToLine(targetLine)) {
        state.pendingTargetLine = null;
        return;
      }
      const st = normalizeStatus(state.stageInfo.stageStatus);
      if (isFirst && (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE')) {
        jumpToFirstError();
      } else if (st === 'RUNNING' && state.autoFollow) {
        setUnifiedScroll(unified.scrollHeight);
        renderVirtualSlices();
        newLinesBtn.classList.add('jfs-hidden');
      } else if (!isFirst) {
        setUnifiedScroll(prevScroll);
        renderVirtualSlices();
        if (st === 'RUNNING') newLinesBtn.classList.remove('jfs-hidden');
      }
    },
    setError(msg) { state.loading = false; state.errorMsg = msg; renderBody(); }
  };
}
