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
  computeVariableVirtualWindow, countSubstringMatches, buildLogPermalink, mergeIncrementalLogData,
  ERR_LINE_RE, WARN_LINE_RE
} from './fleet-log-helpers.js';

const VIRTUAL_THRESHOLD = 400;
const VIRTUAL_CHAR_THRESHOLD = 32768;
const SMALL_SEGMENT_LINE_THRESHOLD = 80;
const BASE_LINE_HEIGHT = 17.25;
const VIRTUAL_OVERSCAN = 30;
const VIRTUAL_REUSE_MARGIN = 8;
const SEARCH_DEBOUNCE_MS = 130;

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
  const wrapBtn = iconBtn('wrap', t('log.wrap', 'Wrap'), 'jfs-btn jfs-btn-sm is-active', t('log.wrapTip', 'Toggle line wrapping'));
  wrapBtn.setAttribute('aria-pressed', 'true');
  const expandBtn = iconBtn('expand', t('log.expand', 'Expand'), 'jfs-btn jfs-btn-sm', t('log.expandTip', 'Toggle log panel height'));
  expandBtn.setAttribute('aria-pressed', 'false');
  const errBtn = iconBtn('error', t('log.onlyErrors', 'Only errors'), 'jfs-btn jfs-btn-sm', t('log.onlyErrorsTip', 'Show errors with ±3 context lines'));
  errBtn.setAttribute('aria-pressed', 'false');
  const fullBtn = iconBtn('full', t('log.fullLog', 'Full log'), 'jfs-btn jfs-btn-sm jfs-hidden', t('log.fullLogTip', 'Load full stage log (up to 1 MB)'));
  const downloadBtn = iconBtn('download', t('log.download', '.log'), 'jfs-btn jfs-btn-sm', t('log.downloadTip', 'Download raw stage log (.log)'));
  const copyBtn = iconBtn('copy', t('log.copyLog', 'Copy log'), 'jfs-btn jfs-btn-sm', t('log.copyLogTip', 'Copy visible log to clipboard'));
  const closeBtn = iconBtn('close', '', 'jfs-btn jfs-btn-sm jfs-log-close', t('log.closeTip', 'Close log panel'));
  closeBtn.setAttribute('aria-label', t('log.closeAria', 'Close log'));

  controls.append(newLinesBtn, jumpErrBtn, tsBtn, wrapBtn, expandBtn, errBtn, fullBtn, downloadBtn, copyBtn);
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
    nextByte: null, stepCursors: new Map(),
    onlyErrors: false, showTimestamps: true, wrapLines: true, expandedHeight: false,
    cmdSearch: '', logSearch: '',
    selectedStepId: null, expandedNoise: new Set(),
    stepCommandMap: new Map(), marks: [], matchEntries: [], activeMarkIdx: -1,
    virtualPanes: [], rowByStepId: new Map(), lineLookup: new Map(), firstErrorTarget: null,
    totalSegLines: 0, totalSegChars: 0,
    highlightedLine: null, pendingTargetLine: stageInfo.targetLine || null,
    autoFollow: true, initialDataApplied: false
  };
  let suppressScrollSeq = 0;
  let lastProgrammaticScroll = null;
  let scrollRaf = 0;
  let cmdSearchTimer = null;
  let logSearchTimer = null;

  function beginSuppressScroll() {
    const seq = ++suppressScrollSeq;
    requestAnimationFrame(() => {
      if (suppressScrollSeq === seq) {
        suppressScrollSeq = 0;
        lastProgrammaticScroll = null;
      }
    });
  }

  function setUnifiedScroll(top) {
    beginSuppressScroll();
    unified.scrollTop = top;
    lastProgrammaticScroll = Math.round(unified.scrollTop);
  }

  function pauseAutoFollow() {
    if (normalizeStatus(state.stageInfo.stageStatus) !== 'RUNNING') return;
    if (state.autoFollow) state.autoFollow = false;
    newLinesBtn.classList.remove('jfs-hidden');
  }

  function syncStepCursors(rawData, incremental) {
    if (!incremental || (rawData && rawData.reset)) state.stepCursors.clear();
    const segs = rawData && Array.isArray(rawData.segments) ? rawData.segments : [];
    for (const seg of segs) {
      if (!seg || !seg.stepId) continue;
      const prev = state.stepCursors.get(seg.stepId);
      const byteLength = Number.isFinite(seg.byteLength) ? seg.byteLength : (prev ? prev.byteLength : 0);
      const status = seg.status || (prev ? prev.status : '');
      state.stepCursors.set(seg.stepId, { byteLength, status });
    }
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
      setUnifiedScroll(Math.max(0, relTop - (unified.clientHeight - tRect.height) / 2));
    } else if (tRect.top < uRect.top) {
      setUnifiedScroll(Math.max(0, relTop - 8));
    } else if (tRect.bottom > uRect.bottom) {
      setUnifiedScroll(Math.max(0, relTop - unified.clientHeight + tRect.height + 8));
    }
  }

  function createItemNode(item, segStatus, qLower, globalLineNum, activeLocalMarkIdx) {
    if (item.type === 'gap') return el('div', 'jfs-log-gap', '···');
    if (item.type === 'noise') {
      const btn = el('button', 'jfs-noise-toggle', `${t('log.hiddenNoisePrefix', '▸ Hidden')} ${item.count} ${t('log.hiddenNoiseSuffix', 'progress/noise lines (show)')}`);
      btn.type = 'button';
      btn.dataset.noiseKey = item.key;
      return btn;
    }
    const lineEl = el('div', 'jfs-log-line');
    if (globalLineNum) lineEl.dataset.lineNum = String(globalLineNum);
    if (state.highlightedLine && globalLineNum === state.highlightedLine) lineEl.classList.add('is-permalink');
    if (ERR_LINE_RE.test(item.plain)) {
      lineEl.classList.add('is-err');
    } else if (WARN_LINE_RE.test(item.plain)) {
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

  function getPaneTop(vp) {
    if (unified.clientHeight > 0 && typeof vp.container.getBoundingClientRect === 'function' && typeof unified.getBoundingClientRect === 'function') {
      return Math.max(0, vp.container.getBoundingClientRect().top - unified.getBoundingClientRect().top + unified.scrollTop);
    }
    return vp.container.offsetTop || 0;
  }

  function getPaneContentWidth(container) {
    const cw = container && container.clientWidth > 0 ? container.clientWidth : 0;
    if (cw > 120) return cw - 48;
    const uw = unified.clientWidth > 0 ? unified.clientWidth : 1000;
    const stepCol = container && container.classList && container.classList.contains('jfs-row-lines') ? 224 : 0;
    return Math.max(200, uw - stepCol - 48);
  }

  function estimateItemHeight(item, paneWidth) {
    if (!item || item.type !== 'line') return 24;
    if (!state.wrapLines) return BASE_LINE_HEIGHT;
    const prefixPx = 42 + (state.showTimestamps ? 124 : 0);
    const usablePx = Math.max(120, paneWidth - prefixPx);
    const charsPerRow = Math.max(24, Math.floor(usablePx / 6.9));
    const rawLen = (item.plain || '').length;
    const textLen = Math.max(1, rawLen > 24 && item.plain[4] === '-' && item.plain[7] === '-' ? rawLen - 21 : rawLen);
    const rows = Math.max(1, Math.ceil(textLen / charsPerRow));
    return rows * BASE_LINE_HEIGHT;
  }

  function rebuildOffsets(vp, fromIdx = 0) {
    const n = vp.heights.length;
    if (!vp.offsets || vp.offsets.length !== n + 1) {
      vp.offsets = new Array(n + 1);
      vp.offsets[0] = 0;
      fromIdx = 0;
    }
    let acc = fromIdx > 0 ? vp.offsets[fromIdx] : 0;
    if (fromIdx === 0) vp.offsets[0] = 0;
    for (let i = fromIdx; i < n; i += 1) {
      acc += vp.heights[i];
      vp.offsets[i + 1] = acc;
    }
  }

  function reestimateAllPanes() {
    const prevTop = unified.scrollTop;
    let anchorPane = null;
    let anchorItemIdx = -1;
    for (const vp of state.virtualPanes) {
      if (!vp.virtualize) continue;
      if (!anchorPane) {
        const rel = prevTop - getPaneTop(vp);
        if (rel >= 0 && rel < (vp.offsets[vp.items.length] || 0)) {
          const w = computeVariableVirtualWindow(vp.offsets, rel, unified.clientHeight || 380, 0);
          anchorPane = vp;
          anchorItemIdx = w.visStart;
        }
      }
      const paneW = getPaneContentWidth(vp.container);
      for (let i = 0; i < vp.items.length; i += 1) {
        vp.heights[i] = estimateItemHeight(vp.items[i], paneW);
        vp.measured[i] = 0;
      }
      rebuildOffsets(vp, 0);
      vp.needsSliceSync = true;
    }
    beginSuppressScroll();
    if (anchorPane && anchorItemIdx >= 0 && anchorItemIdx < anchorPane.items.length) {
      setUnifiedScroll(Math.max(0, getPaneTop(anchorPane) + (anchorPane.offsets[anchorItemIdx] || 0)));
    } else {
      lastProgrammaticScroll = Math.round(unified.scrollTop);
    }
    renderVirtualSlices({ force: true, preserveAnchor: false });
    if (state.autoFollow && normalizeStatus(state.stageInfo.stageStatus) === 'RUNNING') {
      setUnifiedScroll(unified.scrollHeight);
    } else {
      lastProgrammaticScroll = Math.round(unified.scrollTop);
    }
  }

  function renderVirtualSlices({ force = false, preserveAnchor = true } = {}) {
    const panes = state.virtualPanes;
    if (panes.length === 0) return;
    const uScroll = unified.scrollTop;
    const uHeight = unified.clientHeight || 380;
    const activeEntry = state.activeMarkIdx >= 0 ? state.matchEntries[state.activeMarkIdx] : null;
    const qLower = state.logSearch.trim().toLowerCase();

    // Read pass: measure all pane offsets before mutating DOM/styles
    const plans = panes.map((vp) => {
      const paneTop = vp.virtualize ? getPaneTop(vp) : 0;
      const relScroll = uScroll - paneTop;
      const win = vp.virtualize
        ? computeVariableVirtualWindow(vp.offsets, relScroll, uHeight, VIRTUAL_OVERSCAN)
        : { startIdx: 0, endIdx: vp.items.length, visStart: 0, visEnd: vp.items.length, topPx: 0, bottomPx: 0 };
      const activeItemIdx = (activeEntry && activeEntry.paneIdx === vp.paneIdx) ? activeEntry.itemIdx : -1;
      const activeLocalIdx = (activeEntry && activeEntry.paneIdx === vp.paneIdx) ? activeEntry.localMarkIdx : -1;
      const queryKey = `${qLower}:${activeItemIdx}:${activeLocalIdx}:${state.highlightedLine || 0}`;
      let shouldSkip = false;
      if (!force && !vp.needsSliceSync && vp.hasRendered && vp.lastQueryKey === queryKey) {
        if (!vp.virtualize) {
          shouldSkip = vp.renderedStart === win.startIdx && vp.renderedEnd === win.endIdx;
        } else if (win.visStart === win.visEnd) {
          shouldSkip = vp.renderedStart === win.startIdx && vp.renderedEnd === win.endIdx;
        } else {
          const coversTop = (vp.renderedStart === 0) || (win.visStart >= vp.renderedStart + VIRTUAL_REUSE_MARGIN);
          const coversBottom = (vp.renderedEnd === vp.items.length) || (win.visEnd <= vp.renderedEnd - VIRTUAL_REUSE_MARGIN);
          shouldSkip = coversTop && coversBottom && vp.renderedStart <= win.visStart && vp.renderedEnd >= win.visEnd;
        }
      }
      return { vp, win, relScroll, activeItemIdx, activeLocalIdx, queryKey, shouldSkip };
    });

    // Write pass: update only panes whose visible slice changed
    const updated = [];
    for (const plan of plans) {
      if (plan.shouldSkip) continue;
      const { vp, win, activeItemIdx, activeLocalIdx, queryKey } = plan;
      vp.topSpacer.style.height = `${Math.round(win.topPx)}px`;
      vp.bottomSpacer.style.height = `${Math.round(win.bottomPx)}px`;
      vp.sliceEl.textContent = '';
      const frag = document.createDocumentFragment();
      for (let i = win.startIdx; i < win.endIdx; i += 1) {
        const item = vp.items[i];
        const gLine = item.type === 'line' ? vp.lineNumbers[i] : 0;
        const localMark = (i === activeItemIdx) ? activeLocalIdx : -1;
        frag.append(createItemNode(item, vp.segStatus, qLower, gLine, localMark));
      }
      vp.sliceEl.append(frag);
      vp.renderedStart = win.startIdx;
      vp.renderedEnd = win.endIdx;
      vp.hasRendered = true;
      vp.lastQueryKey = queryKey;
      vp.needsSliceSync = false;
      if (vp.virtualize) updated.push(plan);
    }

    // Measurement pass: reconcile real wrapped line heights so spacers stay exact
    if (updated.length > 0 && unified.clientHeight > 0) {
      let totalAnchorDelta = 0;
      for (const { vp, win, relScroll } of updated) {
        const children = vp.sliceEl.children;
        let firstChanged = -1;
        let deltaAbove = 0;
        for (let k = 0; k < children.length; k += 1) {
          const idx = win.startIdx + k;
          const h = children[k].offsetHeight;
          if (h > 0 && Math.abs(h - vp.heights[idx]) >= 0.5) {
            if (vp.offsets[idx + 1] <= relScroll) {
              deltaAbove += (h - vp.heights[idx]);
            }
            vp.heights[idx] = h;
            vp.measured[idx] = 1;
            if (firstChanged === -1) firstChanged = idx;
          }
        }
        if (firstChanged !== -1) {
          rebuildOffsets(vp, firstChanged);
          vp.bottomSpacer.style.height = `${Math.round(Math.max(0, vp.offsets[vp.items.length] - vp.offsets[win.endIdx]))}px`;
          if (preserveAnchor && !state.autoFollow && Math.abs(deltaAbove) >= 1) {
            totalAnchorDelta += deltaAbove;
          }
        }
      }
      if (Math.abs(totalAnchorDelta) >= 1) {
        setUnifiedScroll(Math.max(0, unified.scrollTop + totalAnchorDelta));
      }
    }
  }

  function scrollToPaneItem(paneIdx, itemIdx, center = true) {
    const vp = state.virtualPanes[paneIdx];
    if (!vp) return;
    if (vp.virtualize) {
      const approxTop = getPaneTop(vp) + (vp.offsets[itemIdx] ?? itemIdx * BASE_LINE_HEIGHT);
      setUnifiedScroll(Math.max(0, approxTop - (center ? (unified.clientHeight || 380) / 2 : 24)));
      renderVirtualSlices({ force: true, preserveAnchor: false });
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
      pauseAutoFollow();
      scrollToPaneItem(cur.paneIdx, cur.itemIdx, false);
    }
    renderVirtualSlices();
    if (scrollToActive) {
      const activeMark = unified.querySelector('.jfs-log-mark.is-active');
      if (activeMark) scrollInsideUnified(activeMark, false);
    }
  }

  function jumpToFirstError() {
    pauseAutoFollow();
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
    pauseAutoFollow();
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
      state.lineLookup.set(gLine, { paneIdx, itemIdx: i });
      if ((ERR_LINE_RE.test(item.plain) || WARN_LINE_RE.test(item.plain)) && !state.firstErrorTarget) {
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
    const paneW = getPaneContentWidth(container);
    const heights = virtualize ? items.map((it) => estimateItemHeight(it, paneW)) : [];
    const measured = virtualize ? new Array(items.length).fill(0) : [];
    const offsets = [];
    const vp = {
      paneIdx, container, topSpacer, sliceEl, bottomSpacer, items, segStatus, lineNumbers, virtualize,
      heights, measured, offsets, renderedStart: 0, renderedEnd: 0, hasRendered: false, lastQueryKey: '', needsSliceSync: false
    };
    if (virtualize) {
      rebuildOffsets(vp, 0);
      bottomSpacer.style.height = `${Math.round(vp.offsets[items.length] || 0)}px`;
    }
    container.append(topSpacer, sliceEl, bottomSpacer);
    state.virtualPanes.push(vp);
    return vp;
  }

  function ensureFailedStepTailTarget() {
    if (state.firstErrorTarget) return;
    for (const vp of state.virtualPanes) {
      if ((vp.segStatus === 'FAILED' || vp.segStatus === 'ABORTED') && vp.items.length > 0) {
        state.firstErrorTarget = { paneIdx: vp.paneIdx, itemIdx: Math.max(0, vp.items.length - 15) };
        return;
      }
    }
  }

  function buildSegmentRow(seg, idx, segLineBase, useVirtual, qLower) {
    const sid = seg.stepId || String(idx);
    const segLines = Array.isArray(seg.lines) ? seg.lines : [];
    let segChars = 0;
    for (const l of segLines) segChars += String(l || '').length;
    state.stepCommandMap.set(sid, seg.fullCommand || [seg.command, seg.detail].filter(Boolean).join(' ') || 'step');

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
    const subEl = el('span', 'jfs-step-sub jfs-tabular', [seg.detail || '', formatDuration(seg.durationMillis)].filter(Boolean).join(' · '));
    info.append(el('span', 'jfs-step-cmd', seg.command || 'step'), subEl);
    stepBtn.append(dot, info);

    const stepCopyBtn = iconBtn('copy', '', 'jfs-step-copy-btn', t('log.stepCopyCmdTip', 'Copy command'));
    stepCopyBtn.dataset.copyStepCmd = sid;
    stepCopyBtn.setAttribute('aria-label', t('log.stepCopyCmdTip', 'Copy command'));
    sticky.append(stepBtn, stepCopyBtn);
    stepCell.append(sticky);

    const linesPane = el('div', 'jfs-row-lines');
    let vp = null;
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
      if (items.length > 0) vp = registerPane(linesPane, items, segSt, segLineBase, useVirtual);
      else linesPane.append(el('span', 'jfs-log-muted', segLines.length ? t('log.noFilterMatch', '(no matches for active filter)') : t('log.noConsoleOutput', '(no console output for this step)')));
    }
    row.append(stepCell, linesPane);
    state.rowByStepId.set(sid, {
      rowEl: row, dotEl: dot, subEl, linesPaneEl: linesPane,
      paneIdx: vp ? vp.paneIdx : -1, segStatus: segSt,
      detail: seg.detail || '', durationMillis: seg.durationMillis,
      lineBase: segLineBase, lineCount: segLines.length, charCount: segChars, hasCopyBtn: segLines.length > 0
    });
    return row;
  }

  function renderBody({ skipVirtualRender = false } = {}) {
    const s = state.stageInfo;
    updateHeaderMeta();

    beginSuppressScroll();
    unified.textContent = '';
    unified.classList.toggle('jfs-hide-ts', !state.showTimestamps);
    unified.classList.toggle('jfs-no-wrap', !state.wrapLines);
    unified.classList.toggle('is-expanded', state.expandedHeight);
    state.stepCommandMap.clear();
    state.marks = [];
    state.matchEntries = [];
    state.virtualPanes = [];
    state.rowByStepId.clear();
    state.lineLookup.clear();
    state.firstErrorTarget = null;
    state.totalSegLines = 0;
    state.totalSegChars = 0;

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
      let totalSegLines = 0;
      let totalSegChars = 0;
      for (const seg of segments) {
        const lines = Array.isArray(seg.lines) ? seg.lines : [];
        totalSegLines += lines.length;
        for (const l of lines) totalSegChars += String(l || '').length;
      }
      state.totalSegLines = totalSegLines;
      state.totalSegChars = totalSegChars;
      const stageLarge = totalSegLines > VIRTUAL_THRESHOLD;
      let lineBase = 0;
      segments.forEach((seg, idx) => {
        const segLines = Array.isArray(seg.lines) ? seg.lines : [];
        const segLineBase = lineBase;
        lineBase += segLines.length;
        if (cmdQ && !`${seg.command || ''} ${seg.detail || ''} ${seg.status || ''}`.toLowerCase().includes(cmdQ)) {
          const sid = seg.stepId || String(idx);
          state.stepCommandMap.set(sid, seg.fullCommand || [seg.command, seg.detail].filter(Boolean).join(' ') || 'step');
          return;
        }
        let segChars = 0;
        for (const l of segLines) segChars += String(l || '').length;
        const segUseVirtual = segLines.length > VIRTUAL_THRESHOLD
          || segChars > VIRTUAL_CHAR_THRESHOLD
          || (stageLarge && segLines.length > SMALL_SEGMENT_LINE_THRESHOLD);
        renderedRows += 1;
        unified.append(buildSegmentRow(seg, idx, segLineBase, segUseVirtual, qLower));
      });
      if (renderedRows === 0) unified.append(el('div', 'jfs-log-empty', t('log.noCommandsMatch', 'No commands match filter.')));
    } else if (rawLines.length > 0) {
      let totalChars = 0;
      for (const l of rawLines) totalChars += String(l || '').length;
      const items = buildDisplayItems(rawLines, s.stageStatus, {
        onlyErrors: state.onlyErrors, queryLower: qLower, stepKey: 'flat', expandedNoise: state.expandedNoise
      });
      const wrap = el('div', 'jfs-log-flat');
      if (items.length > 0) registerPane(wrap, items, normalizeStatus(s.stageStatus), 0, items.length > VIRTUAL_THRESHOLD || totalChars > VIRTUAL_CHAR_THRESHOLD);
      else wrap.append(el('div', 'jfs-log-empty', t('log.noLogMatch', 'No matches found in log.')));
      unified.append(wrap);
    } else {
      unified.append(el('div', 'jfs-log-empty', s.errorSummary || t('log.noLines', 'No log lines for this stage.')));
    }

    ensureFailedStepTailTarget();
    if (!skipVirtualRender) renderVirtualSlices();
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
      const sid = copyStepBtn.dataset.copyStep;
      const segs = state.data && Array.isArray(state.data.segments) ? state.data.segments : [];
      const seg = segs.find((s, i) => (s.stepId || String(i)) === sid);
      const text = seg && Array.isArray(seg.lines) ? seg.lines.map(stripAnsi).join('\n') : '';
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

  unified.addEventListener('wheel', (e) => {
    if (e.deltaY < 0) pauseAutoFollow();
  }, { passive: true });

  unified.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowUp' || e.key === 'PageUp' || e.key === 'Home') pauseAutoFollow();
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
    if (suppressScrollSeq > 0) {
      if (lastProgrammaticScroll !== null && Math.abs(Math.round(unified.scrollTop) - lastProgrammaticScroll) <= 2) {
        return;
      }
      suppressScrollSeq = 0;
      lastProgrammaticScroll = null;
    }
    if (normalizeStatus(state.stageInfo.stageStatus) !== 'RUNNING') return;
    const atBottom = unified.scrollHeight - unified.scrollTop - unified.clientHeight < 28;
    state.autoFollow = atBottom;
    newLinesBtn.classList.toggle('jfs-hidden', atBottom);
  });

  cmdSearchInput.addEventListener('input', () => {
    clearTimeout(cmdSearchTimer);
    cmdSearchTimer = setTimeout(() => {
      state.cmdSearch = cmdSearchInput.value;
      renderBody();
    }, SEARCH_DEBOUNCE_MS);
  });
  logSearchInput.addEventListener('input', () => {
    clearTimeout(logSearchTimer);
    logSearchTimer = setTimeout(() => {
      state.logSearch = logSearchInput.value;
      state.activeMarkIdx = 0;
      renderBody();
    }, SEARCH_DEBOUNCE_MS);
  });
  logSearchInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      if (logSearchTimer) {
        clearTimeout(logSearchTimer);
        logSearchTimer = null;
        state.logSearch = logSearchInput.value;
        state.activeMarkIdx = 0;
        renderBody();
      }
      if (state.matchEntries.length > 0) {
        e.preventDefault();
        state.activeMarkIdx = (state.activeMarkIdx + (e.shiftKey ? -1 : 1) + state.matchEntries.length) % state.matchEntries.length;
        updateMatchUi(true);
      }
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
  newLinesBtn.addEventListener('click', () => {
    state.autoFollow = true;
    setUnifiedScroll(unified.scrollHeight);
    renderVirtualSlices({ preserveAnchor: false });
    setUnifiedScroll(unified.scrollHeight);
    newLinesBtn.classList.add('jfs-hidden');
  });
  tsBtn.addEventListener('click', () => {
    state.showTimestamps = !state.showTimestamps;
    tsBtn.querySelector('.jfs-btn-label').textContent = state.showTimestamps
      ? t('log.hideTime', 'Hide time')
      : t('log.showTime', 'Time');
    tsBtn.classList.toggle('is-active', state.showTimestamps);
    tsBtn.setAttribute('aria-pressed', state.showTimestamps ? 'true' : 'false');
    unified.classList.toggle('jfs-hide-ts', !state.showTimestamps);
    reestimateAllPanes();
  });
  wrapBtn.addEventListener('click', () => {
    state.wrapLines = !state.wrapLines;
    wrapBtn.classList.toggle('is-active', state.wrapLines);
    wrapBtn.setAttribute('aria-pressed', state.wrapLines ? 'true' : 'false');
    unified.classList.toggle('jfs-no-wrap', !state.wrapLines);
    reestimateAllPanes();
  });
  expandBtn.addEventListener('click', () => {
    state.expandedHeight = !state.expandedHeight;
    expandBtn.classList.toggle('is-active', state.expandedHeight);
    expandBtn.setAttribute('aria-pressed', state.expandedHeight ? 'true' : 'false');
    const lbl = expandBtn.querySelector('.jfs-btn-label');
    if (lbl) lbl.textContent = state.expandedHeight ? t('log.collapse', 'Collapse') : t('log.expand', 'Expand');
    unified.classList.toggle('is-expanded', state.expandedHeight);
    beginSuppressScroll();
    lastProgrammaticScroll = Math.round(unified.scrollTop);
    renderVirtualSlices();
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
    const hasFilter = Boolean(state.onlyErrors || state.cmdSearch.trim() || state.logSearch.trim() || state.selectedStepId);
    let text = '';
    if (hasFilter) {
      const lines = [];
      for (const vp of state.virtualPanes) {
        for (const item of vp.items) {
          if (item.type === 'line') lines.push(item.plain);
        }
      }
      text = lines.join('\n');
    } else if (state.data && Array.isArray(state.data.segments) && state.data.segments.length > 0) {
      const lines = [];
      for (const seg of state.data.segments) {
        if (Array.isArray(seg.lines)) {
          for (const l of seg.lines) lines.push(stripAnsi(l));
        }
      }
      text = lines.join('\n');
    } else if (state.data && Array.isArray(state.data.lines)) {
      text = state.data.lines.map(stripAnsi).join('\n');
    }
    const ok = await copyTextWithFallback(text);
    const lbl = copyBtn.querySelector('.jfs-btn-label');
    lbl.textContent = ok ? t('log.copied', 'Copied ✓') : t('log.copyFailed', 'Copy failed');
    setTimeout(() => { lbl.textContent = t('log.copyLog', 'Copy log'); }, 1500);
  });
  closeBtn.addEventListener('click', () => onClose(runUid));

  function canApplyIncrementalInPlace(rawData, merged, incremental) {
    if (!incremental || !state.initialDataApplied || !rawData || rawData.reset || !state.data || merged.trimmed) return false;
    if (Boolean(merged.truncated) !== Boolean(state.data.truncated)) return false;
    if (state.onlyErrors || state.cmdSearch.trim() || state.logSearch.trim() || state.selectedStepId) return false;
    return Array.isArray(state.data.segments) && state.data.segments.length > 0 && Array.isArray(rawData.segments);
  }

  function applyIncrementalUpdate(rawData) {
    updateHeaderMeta();
    const deltaSegs = rawData.segments || [];
    let addedLines = 0;
    let addedChars = 0;
    for (const dSeg of deltaSegs) {
      const dLines = Array.isArray(dSeg.lines) ? dSeg.lines : [];
      addedLines += dLines.length;
      for (const l of dLines) addedChars += String(l || '').length;
    }
    state.totalSegLines += addedLines;
    state.totalSegChars += addedChars;
    const stageLargeNow = state.totalSegLines > VIRTUAL_THRESHOLD;
    for (const dSeg of deltaSegs) {
      const sid = dSeg.stepId;
      const rowInfo = sid ? state.rowByStepId.get(sid) : null;
      if (!rowInfo || rowInfo.paneIdx < 0) continue;
      const vp = state.virtualPanes[rowInfo.paneIdx];
      if (!vp || vp.virtualize) continue;
      const dLines = Array.isArray(dSeg.lines) ? dSeg.lines : [];
      let dChars = 0;
      for (const l of dLines) dChars += String(l || '').length;
      const nextLines = rowInfo.lineCount + dLines.length;
      const nextChars = (rowInfo.charCount || 0) + dChars;
      if (nextLines > VIRTUAL_THRESHOLD || nextChars > VIRTUAL_CHAR_THRESHOLD || (stageLargeNow && nextLines > SMALL_SEGMENT_LINE_THRESHOLD)) {
        return false;
      }
    }

    let lineBase = 0;
    for (const s of (state.data.segments || [])) {
      lineBase += Array.isArray(s.lines) ? s.lines.length : 0;
    }
    const baseBeforeDelta = Math.max(0, lineBase - addedLines);
    let newLineOffset = baseBeforeDelta;

    for (let i = 0; i < deltaSegs.length; i += 1) {
      const dSeg = deltaSegs[i];
      const sid = dSeg.stepId || String(state.rowByStepId.size + i);
      const rowInfo = state.rowByStepId.get(sid);
      const dLines = Array.isArray(dSeg.lines) ? dSeg.lines : [];
      let dChars = 0;
      for (const l of dLines) dChars += String(l || '').length;

      if (!rowInfo) {
        const mergedSeg = (state.data.segments || []).find((s) => s.stepId === sid) || dSeg;
        const mLines = Array.isArray(mergedSeg.lines) ? mergedSeg.lines : [];
        let mChars = 0;
        for (const l of mLines) mChars += String(l || '').length;
        const segUseVirtual = mLines.length > VIRTUAL_THRESHOLD
          || mChars > VIRTUAL_CHAR_THRESHOLD
          || (stageLargeNow && mLines.length > SMALL_SEGMENT_LINE_THRESHOLD);
        unified.append(buildSegmentRow(mergedSeg, state.rowByStepId.size, newLineOffset, segUseVirtual, ''));
        newLineOffset += dLines.length;
        continue;
      }

      const segSt = normalizeStatus(dSeg.status || rowInfo.segStatus);
      rowInfo.segStatus = segSt;
      rowInfo.dotEl.dataset.status = segSt;
      rowInfo.rowEl.classList.toggle('is-err-step', segSt === 'FAILED' || segSt === 'ABORTED' || segSt === 'UNSTABLE');
      if (dSeg.detail !== undefined) rowInfo.detail = dSeg.detail;
      if (Number.isFinite(dSeg.durationMillis)) rowInfo.durationMillis = dSeg.durationMillis;
      rowInfo.subEl.textContent = [rowInfo.detail || '', formatDuration(rowInfo.durationMillis)].filter(Boolean).join(' · ');

      if (dLines.length === 0) {
        if (rowInfo.paneIdx >= 0) {
          const vp = state.virtualPanes[rowInfo.paneIdx];
          if (vp) vp.segStatus = segSt;
        }
        continue;
      }

      if (!rowInfo.hasCopyBtn) {
        const mutedEl = rowInfo.linesPaneEl.querySelector('.jfs-log-muted');
        if (mutedEl) mutedEl.remove();
        const segLogCopyBtn = iconBtn('copy', '', 'jfs-seg-log-copy-btn', t('log.stepCopyTip', 'Copy command log'));
        segLogCopyBtn.dataset.copyStep = sid;
        segLogCopyBtn.setAttribute('aria-label', t('log.stepCopyTip', 'Copy command log'));
        rowInfo.linesPaneEl.append(segLogCopyBtn);
        rowInfo.hasCopyBtn = true;
      }

      const newItems = buildDisplayItems(dLines, segSt, {
        onlyErrors: false, queryLower: '', stepKey: `${sid}:${rowInfo.lineCount}`, expandedNoise: state.expandedNoise
      });
      const baseForStep = rowInfo.lineBase + rowInfo.lineCount;
      rowInfo.lineCount += dLines.length;
      rowInfo.charCount = (rowInfo.charCount || 0) + dChars;

      if (rowInfo.paneIdx < 0) {
        if (newItems.length > 0) {
          const segUseVirtual = rowInfo.lineCount > VIRTUAL_THRESHOLD
            || rowInfo.charCount > VIRTUAL_CHAR_THRESHOLD
            || (stageLargeNow && rowInfo.lineCount > SMALL_SEGMENT_LINE_THRESHOLD);
          const vp = registerPane(rowInfo.linesPaneEl, newItems, segSt, baseForStep, segUseVirtual);
          rowInfo.paneIdx = vp.paneIdx;
        }
      } else {
        const vp = state.virtualPanes[rowInfo.paneIdx];
        const prevItemCount = vp.items.length;
        vp.segStatus = segSt;
        const paneW = vp.virtualize ? getPaneContentWidth(vp.container) : 0;
        const frag = !vp.virtualize ? document.createDocumentFragment() : null;
        for (const item of newItems) {
          const itemIdx = vp.items.length;
          const adjItem = item.type === 'line' ? { ...item, index: rowInfo.lineCount - dLines.length + item.index } : item;
          vp.items.push(adjItem);
          const gLine = adjItem.type === 'line' ? (rowInfo.lineBase + adjItem.index + 1) : 0;
          vp.lineNumbers.push(gLine);
          if (vp.virtualize) {
            vp.heights.push(estimateItemHeight(adjItem, paneW));
            vp.measured.push(0);
          }
          if (adjItem.type === 'line') {
            state.lineLookup.set(gLine, { paneIdx: vp.paneIdx, itemIdx });
            if ((ERR_LINE_RE.test(adjItem.plain) || WARN_LINE_RE.test(adjItem.plain)) && !state.firstErrorTarget) {
              state.firstErrorTarget = { paneIdx: vp.paneIdx, itemIdx };
            }
          }
          if (frag) frag.append(createItemNode(adjItem, segSt, '', gLine, -1));
        }
        if (frag) {
          vp.sliceEl.append(frag);
          vp.renderedEnd = vp.items.length;
          vp.hasRendered = true;
        } else if (vp.virtualize) {
          rebuildOffsets(vp, prevItemCount);
          const tailVisible = !vp.hasRendered || vp.renderedEnd >= prevItemCount;
          if (tailVisible) {
            vp.needsSliceSync = true;
          } else {
            vp.bottomSpacer.style.height = `${Math.round(Math.max(0, vp.offsets[vp.items.length] - vp.offsets[vp.renderedEnd]))}px`;
          }
        }
      }
      newLineOffset += dLines.length;
    }

    ensureFailedStepTailTarget();
    const hasErrors = Boolean(state.firstErrorTarget || unified.querySelector('.jfs-log-row.is-err-step'));
    jumpErrBtn.classList.toggle('jfs-hidden', !hasErrors);
    return true;
  }

  renderBody();
  return {
    el: drawer,
    state,
    setStage(nextStageInfo) {
      clearTimeout(cmdSearchTimer);
      clearTimeout(logSearchTimer);
      state.stageInfo = nextStageInfo; state.data = null; state.dataSig = ''; state.errorMsg = '';
      state.loading = true; state.fullLoaded = false; state.nextByte = null; state.stepCursors.clear();
      state.selectedStepId = null;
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
      syncStepCursors(rawData, incremental);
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
        data = mergeIncrementalLogData(state.data, data, {
          fullLoaded: state.fullLoaded,
          pauseTrim: !state.autoFollow,
          maxBytes: state.fullLoaded || !state.autoFollow ? 2097152 : 524288,
          maxLines: state.fullLoaded || !state.autoFollow ? 20000 : 5000,
          trimHeadroom: 0.8
        });
      }
      state.nextByte = (data && Number.isFinite(data.nextByte)) ? data.nextByte : null;
      const nextSig = dataSig(data);
      const canInPlace = canApplyIncrementalInPlace(rawData, data, incremental);
      state.initialDataApplied = true;
      state.loading = false; state.errorMsg = ''; state.data = data;
      if (!isFirst && nextSig === state.dataSig) {
        updateHeaderMeta();
        return;
      }
      state.dataSig = nextSig;

      const st = normalizeStatus(state.stageInfo.stageStatus);
      const willAutoFollow = st === 'RUNNING' && state.autoFollow;
      let didInPlace = false;
      if (canInPlace) {
        didInPlace = applyIncrementalUpdate(rawData);
      }
      if (!didInPlace) {
        const hasVirtualHint = (Array.isArray(data.segments) && data.segments.reduce((a, s) => a + (s.lines ? s.lines.length : 0), 0) > VIRTUAL_THRESHOLD);
        renderBody({ skipVirtualRender: Boolean(willAutoFollow && hasVirtualHint) });
      }

      const targetLine = state.pendingTargetLine;
      if (targetLine && scrollToLine(targetLine)) {
        state.pendingTargetLine = null;
        return;
      }
      if (isFirst && (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE')) {
        jumpToFirstError();
      } else if (willAutoFollow) {
        setUnifiedScroll(unified.scrollHeight);
        renderVirtualSlices({ preserveAnchor: false });
        setUnifiedScroll(unified.scrollHeight);
        newLinesBtn.classList.add('jfs-hidden');
      } else if (!isFirst) {
        if (!didInPlace) setUnifiedScroll(prevScroll);
        renderVirtualSlices();
        if (st === 'RUNNING') newLinesBtn.classList.remove('jfs-hidden');
      } else if (didInPlace) {
        renderVirtualSlices();
      }
    },
    setError(msg) { state.loading = false; state.errorMsg = msg; renderBody(); }
  };
}
