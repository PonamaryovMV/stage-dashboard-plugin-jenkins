/**
 * Pure DOM helpers for FR-22 log drawer & toolbar icons:
 * DD.MM.YYYY HH:mm:ss timestamp parsing, ANSI + URL + <mark> rendering,
 * ±3 error context slicing, repetitive noise collapsing, clipboard fallback,
 * and inline vector SVG icons (zero innerHTML).
 */

import { normalizeStatus } from './icon-pack-c.js';

const SVG_NS = 'http://www.w3.org/2000/svg';
const SGR_REGEX = /\x1b\[([0-9;]*)m/g;
const CTRL_REGEX = /\x1b\[[0-9;?]*[A-Za-z]/g;
const URL_REGEX = /https?:\/\/[^\s<>"'`\]]+/g;
const ISO_TS_RE = /^\[?(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2})?)\]?\s+/;
const TIME_TS_RE = /^\[?(\d{2}:\d{2}:\d{2}(?:\.\d+)?)\]?\s+/;
export const ERR_LINE_RE = /\b(ERROR|FATAL|EXCEPTION|FAILED)\b|^\s*Caused by:/i;
export const WARN_LINE_RE = /\b(WARN|WARNING)\b/i;
const NOISE_RE = /^\s*(?:\[[^\]]+\]\s*)?(?:Downloading from|Downloaded from|Progress \(|Pulling fs layer|Waiting\b|Verifying Checksum|npm http)\b/i;

const ICON_PATHS = {
  pause: ['M5 3v8M9 3v8'],
  play: ['M4 3l7 4-7 4z'],
  stop: ['M4 4h6v6H4z'],
  edit: ['M9 2.5l2.5 2.5L4.5 12H2V9.5z', 'M7.5 4l2.5 2.5'],
  refresh: ['M11.5 5A4.5 4.5 0 1 0 12 8', 'M12 2.5V5H9.5'],
  expand: ['M3 5l4 4 4-4', 'M3 8.5l4 4 4-4'],
  collapse: ['M3 9l4-4 4 4', 'M3 5.5l4-4 4 4'],
  warn: ['M7 2L1.5 11.5h11L7 2z', 'M7 5.5v3M7 10h.01'],
  zoomIn: ['M6 2.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7z', 'M8.7 8.7L12 12', 'M6 4.5v3M4.5 6h3'],
  zoomOut: ['M6 2.5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7z', 'M8.7 8.7L12 12', 'M4.5 6h3'],
  fit: ['M2 5V2h3M9 2h3v3M12 9v3H9M5 12H2V9'],
  clock: ['M7 2a5 5 0 1 0 0 10 5 5 0 0 0 0-10z', 'M7 4.2V7l2 1.2'],
  error: ['M7 2a5 5 0 1 0 0 10 5 5 0 0 0 0-10z', 'M7 4.5v3M7 9.4h.01'],
  jumpErr: ['M7 2v8M4 7.5L7 10.5l3-3', 'M3 12h8'],
  full: ['M2 3h10M2 6.5h10M2 10h6'],
  copy: ['M5 5h6.5v7H5z', 'M3 9V3h6'],
  download: ['M7 2v7.5M4 7l3 3 3-3', 'M2.5 11.5h9'],
  close: ['M3.5 3.5l7 7M10.5 3.5l-7 7'],
  up: ['M3.5 8.5L7 5l3.5 3.5'],
  down: ['M3.5 5.5L7 9l3.5-3.5'],
  eye: ['M1.5 7s2.2-3.8 5.5-3.8S12.5 7 12.5 7s-2.2 3.8-5.5 3.8S1.5 7 1.5 7z', 'M7 5.2a1.8 1.8 0 1 0 0 3.6 1.8 1.8 0 0 0 0-3.6z'],
  user: ['M7 6.5a2.3 2.3 0 1 0 0-4.6 2.3 2.3 0 0 0 0 4.6z', 'M2.5 12c0-2 2-3.2 4.5-3.2s4.5 1.2 4.5 3.2'],
  wrap: ['M2 3.5h10M2 7h7.5a2 2 0 1 1 0 4H5.5', 'M7 9.5L5.5 11 7 12.5']
};

export function el(tag, className, text) {
  const n = document.createElement(tag);
  if (className) n.className = className;
  if (text !== undefined && text !== null) n.textContent = String(text);
  return n;
}

export function makeSvgIcon(name) {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('viewBox', '0 0 14 14');
  svg.setAttribute('width', '13');
  svg.setAttribute('height', '13');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', 'jfs-btn-ico');
  for (const d of (ICON_PATHS[name] || [])) {
    const p = document.createElementNS(SVG_NS, 'path');
    p.setAttribute('d', d);
    p.setAttribute('fill', 'none');
    p.setAttribute('stroke', 'currentColor');
    p.setAttribute('stroke-width', '1.5');
    p.setAttribute('stroke-linecap', 'round');
    p.setAttribute('stroke-linejoin', 'round');
    svg.append(p);
  }
  return svg;
}

export function stripAnsi(text) {
  return String(text || '').replace(SGR_REGEX, '').replace(CTRL_REGEX, '');
}

function pad2(n) { return String(n).padStart(2, '0'); }

export function formatTimestampLocal(rawIso) {
  const norm = rawIso.includes(' ') && !rawIso.includes('T') ? rawIso.replace(' ', 'T') : rawIso;
  const d = new Date(norm);
  if (Number.isNaN(d.getTime())) return rawIso;
  return `${pad2(d.getDate())}.${pad2(d.getMonth() + 1)}.${d.getFullYear()} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}

export function splitLineTimestamp(rawLine, lineIndex) {
  const str = String(rawLine || '');
  const iso = ISO_TS_RE.exec(str);
  if (iso) return { ts: formatTimestampLocal(iso[1]), rest: str.slice(iso[0].length) };
  const tm = TIME_TS_RE.exec(str);
  if (tm) return { ts: tm[1], rest: str.slice(tm[0].length) };
  return { ts: `#${String(lineIndex).padStart(3, '0')}`, rest: str };
}

export function isErrorOrWarnLine(plain, _segStatus) {
  return ERR_LINE_RE.test(plain) || WARN_LINE_RE.test(plain);
}

function appendMarkedText(parent, text, queryLower, onMark) {
  if (!queryLower) { parent.append(document.createTextNode(text)); return; }
  const lower = text.toLowerCase();
  let pos = 0;
  let idx = lower.indexOf(queryLower, pos);
  while (idx !== -1) {
    if (idx > pos) parent.append(document.createTextNode(text.slice(pos, idx)));
    const mark = el('mark', 'jfs-log-mark', text.slice(idx, idx + queryLower.length));
    parent.append(mark);
    if (onMark) onMark(mark);
    pos = idx + queryLower.length;
    idx = lower.indexOf(queryLower, pos);
  }
  if (pos < text.length) parent.append(document.createTextNode(text.slice(pos)));
}

function appendLinkedAndMarked(parent, text, cls, queryLower, onMark) {
  const wrap = cls ? el('span', cls) : parent;
  URL_REGEX.lastIndex = 0;
  let pos = 0;
  let m;
  while ((m = URL_REGEX.exec(text)) !== null) {
    if (m.index > pos) appendMarkedText(wrap, text.slice(pos, m.index), queryLower, onMark);
    let url = m[0];
    let trailing = '';
    while (url.length > 8 && /[.,;:!?)]$/.test(url)) {
      trailing = url.slice(-1) + trailing;
      url = url.slice(0, -1);
    }
    const a = document.createElement('a');
    a.className = 'jfs-log-link';
    a.href = url;
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    appendMarkedText(a, url, queryLower, onMark);
    wrap.append(a);
    if (trailing) appendMarkedText(wrap, trailing, queryLower, onMark);
    pos = m.index + m[0].length;
  }
  if (pos < text.length) appendMarkedText(wrap, text.slice(pos), queryLower, onMark);
  if (cls) parent.append(wrap);
}

export function appendRichText(parent, rawLine, queryLower, onMark) {
  const str = String(rawLine || '');
  let lastIdx = 0, bold = false, fgClass = '';
  SGR_REGEX.lastIndex = 0;
  const emit = (chunk) => {
    const clean = chunk.replace(CTRL_REGEX, '');
    if (!clean) return;
    const cls = [bold ? 'jfs-ansi-bold' : '', fgClass].filter(Boolean).join(' ');
    appendLinkedAndMarked(parent, clean, cls, queryLower, onMark);
  };
  let m;
  while ((m = SGR_REGEX.exec(str)) !== null) {
    if (m.index > lastIdx) emit(str.slice(lastIdx, m.index));
    for (const code of (m[1] || '0').split(';').map((c) => Number(c || 0))) {
      if (code === 0) { bold = false; fgClass = ''; }
      else if (code === 1) bold = true;
      else if (code === 22) bold = false;
      else if (code === 39) fgClass = '';
      else if ((code >= 30 && code <= 37) || (code >= 90 && code <= 97)) fgClass = `jfs-ansi-${code}`;
    }
    lastIdx = SGR_REGEX.lastIndex;
  }
  if (lastIdx < str.length) emit(str.slice(lastIdx));
}

export function buildDisplayItems(lines, segStatus, opts) {
  const { onlyErrors, queryLower, stepKey, expandedNoise } = opts;
  const keep = new Array(lines.length).fill(!onlyErrors);
  if (onlyErrors) {
    let anyMatched = false;
    for (let i = 0; i < lines.length; i += 1) {
      if (isErrorOrWarnLine(stripAnsi(lines[i]), segStatus)) {
        anyMatched = true;
        for (let k = Math.max(0, i - 3); k <= Math.min(lines.length - 1, i + 3); k += 1) keep[k] = true;
      }
    }
    const st = normalizeStatus(segStatus);
    if (!anyMatched && (st === 'FAILED' || st === 'ABORTED') && lines.length > 0) {
      const tailStart = Math.max(0, lines.length - 15);
      for (let k = tailStart; k < lines.length; k += 1) keep[k] = true;
    }
  }

  const filtered = [];
  let prevIdx = -1;
  for (let i = 0; i < lines.length; i += 1) {
    if (!keep[i]) continue;
    const plain = stripAnsi(lines[i]);
    if (queryLower && !plain.toLowerCase().includes(queryLower)) continue;
    if (onlyErrors && prevIdx !== -1 && i > prevIdx + 1) filtered.push({ type: 'gap' });
    filtered.push({ type: 'line', index: i, raw: lines[i], plain });
    prevIdx = i;
  }

  if (queryLower) return filtered;

  const out = [];
  let i = 0;
  while (i < filtered.length) {
    const item = filtered[i];
    if (item.type !== 'line' || !NOISE_RE.test(item.plain) || isErrorOrWarnLine(item.plain, '')) {
      out.push(item);
      i += 1;
      continue;
    }
    let j = i + 1;
    while (j < filtered.length && filtered[j].type === 'line'
      && NOISE_RE.test(filtered[j].plain) && !isErrorOrWarnLine(filtered[j].plain, '')) {
      j += 1;
    }
    const runLen = j - i;
    const noiseKey = `${stepKey}:${item.index}`;
    if (runLen >= 5 && !expandedNoise.has(noiseKey)) {
      out.push({ type: 'noise', key: noiseKey, count: runLen });
    } else {
      for (let k = i; k < j; k += 1) out.push(filtered[k]);
    }
    i = j;
  }
  return out;
}

export async function copyTextWithFallback(text) {
  if (navigator.clipboard && window.isSecureContext) {
    try { await navigator.clipboard.writeText(text); return true; } catch (_) {}
  }
  const ta = document.createElement('textarea');
  ta.value = text;
  ta.setAttribute('readonly', '');
  ta.style.cssText = 'position:fixed;left:-9999px;top:0;opacity:0;';
  document.body.append(ta);
  ta.focus();
  ta.select();
  ta.setSelectionRange(0, text.length);
  let ok = false;
  try { ok = document.execCommand('copy'); } catch (_) { ok = false; }
  ta.remove();
  return ok;
}

export function computeVirtualWindow(totalCount, relativeScrollTop, viewportHeight, itemHeight = 18, overscan = 25) {
  if (!totalCount || totalCount <= 0) return { startIdx: 0, endIdx: 0, topPx: 0, bottomPx: 0 };
  const h = Math.max(1, itemHeight);
  const viewH = Math.max(h, viewportHeight || 380);
  const relTop = Math.max(0, relativeScrollTop || 0);
  const firstVisible = Math.min(totalCount, Math.floor(relTop / h));
  const visibleCount = Math.ceil(viewH / h);
  const startIdx = Math.max(0, Math.min(totalCount, firstVisible - overscan));
  const endIdx = Math.max(startIdx, Math.min(totalCount, firstVisible + visibleCount + overscan));
  return {
    startIdx,
    endIdx,
    topPx: startIdx * h,
    bottomPx: Math.max(0, (totalCount - endIdx) * h)
  };
}

export function computeVariableVirtualWindow(offsets, relativeScrollTop, viewportHeight, overscan = 30) {
  const n = offsets && offsets.length > 0 ? offsets.length - 1 : 0;
  if (n <= 0) return { startIdx: 0, endIdx: 0, visStart: 0, visEnd: 0, topPx: 0, bottomPx: 0 };
  const totalHeight = offsets[n];
  const viewH = Math.max(1, viewportHeight || 380);
  const relTop = Number.isFinite(relativeScrollTop) ? relativeScrollTop : 0;
  const relBottom = relTop + viewH;

  if (relTop >= totalHeight) {
    return { startIdx: n, endIdx: n, visStart: n, visEnd: n, topPx: totalHeight, bottomPx: 0 };
  }
  if (relBottom <= 0) {
    return { startIdx: 0, endIdx: 0, visStart: 0, visEnd: 0, topPx: 0, bottomPx: totalHeight };
  }

  let lo = 0;
  let hi = n;
  const clampedTop = Math.max(0, relTop);
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (offsets[mid + 1] <= clampedTop) lo = mid + 1;
    else hi = mid;
  }
  const visStart = Math.min(n, lo);

  lo = visStart;
  hi = n;
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (offsets[mid] < relBottom) lo = mid + 1;
    else hi = mid;
  }
  const visEnd = Math.max(visStart, Math.min(n, lo));

  const startIdx = Math.max(0, Math.min(n, visStart - overscan));
  const endIdx = Math.max(startIdx, Math.min(n, visEnd + overscan));
  return {
    startIdx,
    endIdx,
    visStart,
    visEnd,
    topPx: offsets[startIdx],
    bottomPx: Math.max(0, totalHeight - offsets[endIdx])
  };
}

export function countSubstringMatches(text, queryLower) {
  if (!queryLower || !text) return 0;
  const lower = String(text).toLowerCase();
  let count = 0;
  let pos = 0;
  let idx = lower.indexOf(queryLower, pos);
  while (idx !== -1) {
    count += 1;
    pos = idx + queryLower.length;
    idx = lower.indexOf(queryLower, pos);
  }
  return count;
}

export function buildLogPermalink(baseHref, { job, build, nodeId, line }) {
  const url = new URL(baseHref);
  url.searchParams.set('logJob', String(job || ''));
  url.searchParams.set('logBuild', String(build || ''));
  url.searchParams.set('logNode', String(nodeId || ''));
  url.searchParams.set('logLine', String(line || 1));
  return url.toString();
}

export function parseLogPermalink(searchStr) {
  const p = new URLSearchParams(searchStr || '');
  const job = p.get('logJob') || '';
  const build = p.get('logBuild') || '';
  const nodeId = p.get('logNode') || '';
  const line = Number(p.get('logLine') || 0);
  if (!job || !build || !nodeId || !Number.isFinite(line) || line < 1) return null;
  return { job, build, nodeId, line: Math.floor(line) };
}

export function mergeIncrementalLogData(existing, delta, opts = {}) {
  if (!existing || !delta || delta.reset) return delta;
  const pauseTrim = Boolean(opts.pauseTrim);
  const maxBytes = Number.isFinite(opts.maxBytes) ? opts.maxBytes : (opts.fullLoaded || pauseTrim ? 2097152 : 131072);
  const maxLines = Number.isFinite(opts.maxLines) ? opts.maxLines : (opts.fullLoaded || pauseTrim ? 20000 : 2000);
  const headroom = (Number.isFinite(opts.trimHeadroom) && opts.trimHeadroom > 0 && opts.trimHeadroom < 1) ? opts.trimHeadroom : 1;
  const targetLines = Math.max(1, Math.floor(maxLines * headroom));
  const targetBytes = Math.max(1, Math.floor(maxBytes * headroom));
  const nextLines = Array.isArray(existing.lines) ? existing.lines.slice() : [];
  if (Array.isArray(delta.lines) && delta.lines.length > 0) {
    nextLines.push(...delta.lines);
  }
  const nextSegments = Array.isArray(existing.segments)
    ? existing.segments.map((s) => ({ ...s, lines: Array.isArray(s.lines) ? s.lines.slice() : [] }))
    : [];
  const segById = new Map();
  for (const s of nextSegments) {
    if (s.stepId) segById.set(s.stepId, s);
  }
  if (Array.isArray(delta.segments)) {
    for (const dSeg of delta.segments) {
      const prev = dSeg.stepId ? segById.get(dSeg.stepId) : null;
      if (prev) {
        if (Array.isArray(dSeg.lines) && dSeg.lines.length > 0) prev.lines.push(...dSeg.lines);
        if (dSeg.fullCommand && !prev.fullCommand) prev.fullCommand = dSeg.fullCommand;
        if (dSeg.status) prev.status = dSeg.status;
        if (Number.isFinite(dSeg.durationMillis)) prev.durationMillis = dSeg.durationMillis;
        if (Number.isFinite(dSeg.byteLength)) prev.byteLength = dSeg.byteLength;
      } else {
        const clone = { ...dSeg, lines: Array.isArray(dSeg.lines) ? dSeg.lines.slice() : [] };
        nextSegments.push(clone);
        if (clone.stepId) segById.set(clone.stepId, clone);
      }
    }
  }

  let trimmed = false;
  if (nextSegments.length > 0) {
    let totalLines = 0;
    let totalBytes = 0;
    for (const s of nextSegments) {
      for (const l of s.lines) {
        totalLines += 1;
        totalBytes += String(l || '').length + 1;
      }
    }
    if (totalLines > maxLines || (totalLines > 1 && totalBytes > maxBytes)) {
      while (nextSegments.length > 0 && (totalLines > targetLines || (totalLines > 1 && totalBytes > targetBytes))) {
        const first = nextSegments[0];
        if (!first.lines || first.lines.length === 0) {
          if (nextSegments.length > 1) nextSegments.shift();
          else break;
          continue;
        }
        const removed = first.lines.shift();
        totalLines -= 1;
        totalBytes -= String(removed || '').length + 1;
        trimmed = true;
        if (first.lines.length === 0 && nextSegments.length > 1) nextSegments.shift();
      }
    }
  } else if (nextLines.length > 0) {
    let totalBytes = 0;
    for (const l of nextLines) totalBytes += String(l || '').length + 1;
    if (nextLines.length > maxLines || (nextLines.length > 1 && totalBytes > maxBytes)) {
      while (nextLines.length > targetLines || (nextLines.length > 1 && totalBytes > targetBytes)) {
        const removed = nextLines.shift();
        totalBytes -= String(removed || '').length + 1;
        trimmed = true;
      }
    }
  }

  return {
    ...existing,
    lines: nextLines,
    segments: nextSegments,
    nextByte: Number.isFinite(delta.nextByte) ? delta.nextByte : existing.nextByte,
    hasMore: Boolean(delta.hasMore),
    truncated: Boolean(existing.truncated || delta.truncated || trimmed),
    trimmed,
    reset: false
  };
}

const FOCUSABLE_SELECTOR = 'button, a[href], input, select, textarea, [tabindex]';

export function getFocusableElements(container) {
  if (!container || typeof container.querySelectorAll !== 'function') return [];
  return Array.from(container.querySelectorAll(FOCUSABLE_SELECTOR)).filter((node) => {
    if (node.disabled) return false;
    if (node.getAttribute('tabindex') === '-1') return false;
    if (typeof node.closest === 'function' && node.closest('.jfs-hidden')) return false;
    return true;
  });
}

export function trapFocusTab(container, e) {
  if (!e || e.key !== 'Tab' || !container) return false;
  const focusables = getFocusableElements(container);
  if (focusables.length === 0) {
    e.preventDefault();
    return true;
  }
  const first = focusables[0];
  const last = focusables[focusables.length - 1];
  const active = document.activeElement;
  const inside = typeof container.contains === 'function' ? container.contains(active) : false;
  if (e.shiftKey) {
    if (!inside || active === first) {
      e.preventDefault();
      last.focus();
      return true;
    }
  } else if (!inside || active === last) {
    e.preventDefault();
    first.focus();
    return true;
  }
  return false;
}
