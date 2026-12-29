/**
 * Icon Pack C ("semantic") vector SVG generators for Jenkins Fleet Stages.
 * Supports 61 stage icon categories + parallel hub, proportional scaling
 * for R_REGULAR / R_CHILD / R_HUB, unified status coloring, zero inline handlers.
 */
import { ALLOWED_HINTS, renderRegistryGlyph } from './icon-registry.js';

export function escapeXml(value) {
  if (value === null || value === undefined) return '';
  return String(value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function normalizeStatus(status) {
  const s = String(status || '').toUpperCase();
  if (s === 'SUCCESS' || s === 'UNSTABLE' || s === 'FAILED' || s === 'ABORTED'
      || s === 'RUNNING' || s === 'SKIPPED' || s === 'QUEUED') {
    return s;
  }
  if (s === 'IN_PROGRESS' || s === 'PAUSED_PENDING_INPUT') return 'RUNNING';
  return 'UNKNOWN';
}

export function statusColor(status) {
  const s = normalizeStatus(status);
  if (s === 'SUCCESS') return 'var(--jfs-ok)';
  if (s === 'UNSTABLE' || s === 'QUEUED') return 'var(--jfs-warn)';
  if (s === 'FAILED') return 'var(--jfs-err)';
  if (s === 'ABORTED') return 'var(--jfs-aborted)';
  if (s === 'RUNNING') return 'var(--jfs-primary)';
  return 'var(--jfs-muted)';
}

export function sanitizeIconHint(hint) {
  const h = String(hint || 'default').toLowerCase();
  return ALLOWED_HINTS.has(h) ? h : 'default';
}

export function semanticGlyph(role, x, y, color, r = 11.5) {
  return renderRegistryGlyph(sanitizeIconHint(role), x, y, r, color);
}

export const STAGE_LABEL_LINE_HEIGHT = 13;

export function wrapStageLabel(name, maxLineChars = 18, maxLines = 3) {
  const raw = String(name || '').trim().replace(/\s+/g, ' ');
  if (!raw) return [];
  if (raw.length <= maxLineChars) return [raw];

  const tokens = [];
  for (const word of raw.split(' ')) {
    if (word.length <= maxLineChars) {
      tokens.push({ text: word, sep: ' ' });
    } else {
      let cur = '';
      let first = true;
      for (let i = 0; i < word.length; i += 1) {
        const ch = word[i];
        cur += ch;
        const isDelim = ch === '/' || ch === '_' || ch === '-' || ch === ':';
        if (cur.length >= maxLineChars || (isDelim && cur.length >= Math.floor(maxLineChars * 0.45))) {
          tokens.push({ text: cur, sep: first ? ' ' : '' });
          cur = '';
          first = false;
        }
      }
      if (cur) tokens.push({ text: cur, sep: first ? ' ' : '' });
    }
  }

  const lines = [];
  let line = '';
  for (let i = 0; i < tokens.length; i += 1) {
    const { text, sep } = tokens[i];
    const candidate = line ? `${line}${sep}${text}` : text;
    if (candidate.length <= maxLineChars) {
      line = candidate;
    } else {
      if (lines.length === maxLines - 1) {
        const rest = tokens.slice(i).reduce((acc, t) => `${acc}${t.sep}${t.text}`, line);
        lines.push(`${rest.slice(0, maxLineChars - 1).trimEnd()}…`);
        line = '';
        break;
      }
      if (line) lines.push(line);
      line = text;
    }
  }
  if (line) lines.push(line);
  return lines;
}

export function labelExtraAbove(name, lineHeight = STAGE_LABEL_LINE_HEIGHT) {
  const lines = wrapStageLabel(name);
  return lines.length > 1 ? (lines.length - 1) * lineHeight : 0;
}

function renderStageLabelSvg(x, bottomY, name, fill, fontSize, fontWeight, lineHeight = STAGE_LABEL_LINE_HEIGHT) {
  const lines = wrapStageLabel(name);
  if (!lines.length) return '';
  if (lines.length === 1) {
    return `<text x="${x}" y="${bottomY.toFixed(1)}" text-anchor="middle" fill="${fill}" font-size="${fontSize}" font-weight="${fontWeight}">${escapeXml(lines[0])}</text>`;
  }
  const startY = bottomY - (lines.length - 1) * lineHeight;
  const tspans = lines
    .map((line, idx) => `<tspan x="${x}"${idx === 0 ? '' : ` dy="${lineHeight}"`}>${escapeXml(line)}</tspan>`)
    .join('');
  return `<text x="${x}" y="${startY.toFixed(1)}" text-anchor="middle" fill="${fill}" font-size="${fontSize}" font-weight="${fontWeight}">${tspans}</text>`;
}

function renderReasonPill(x, y, r, color, summary) {
  if (!summary) return '';
  const text = String(summary);
  const clipped = text.length > 26 ? text.slice(0, 25) + '…' : text;
  const width = Math.max(76, Math.min(184, clipped.length * 6.1 + 16));
  return `<rect x="${(x - width / 2).toFixed(1)}" y="${(y + r + 18).toFixed(1)}" width="${width.toFixed(1)}" height="17" rx="8.5" fill="${color}" fill-opacity="0.16" stroke="${color}" stroke-opacity="0.6" stroke-width="1.2"/>
    <text x="${x}" y="${(y + r + 29.5).toFixed(1)}" text-anchor="middle" fill="${color}" font-size="9.5" font-weight="600">${escapeXml(clipped)}</text>`;
}

function renderDescriptionBadge(cx, cy, radius, stageName, description) {
  if (!description) return '';
  const text = String(description).trim();
  if (!text) return '';
  const fontSize = radius >= 6 ? '8.5' : '7.6';
  const yOff = radius >= 6 ? 3 : 2.6;
  const label = `${stageName || 'Stage'}: ${text}`;
  return `<g class="jfs-stage-help-hit" data-stage-help="1" data-stage-name="${escapeXml(stageName || 'Stage')}" data-stage-desc="${escapeXml(text)}" data-tip="${escapeXml(text)}" role="button" tabindex="0" aria-label="${escapeXml(label)}">
    <circle cx="${cx.toFixed(1)}" cy="${cy.toFixed(1)}" r="${radius}" fill="var(--jfs-card)" stroke="var(--jfs-primary)" stroke-width="1.4"/>
    <text x="${cx.toFixed(1)}" y="${(cy + yOff).toFixed(1)}" text-anchor="middle" fill="var(--jfs-primary)" font-size="${fontSize}" font-weight="800">?</text>
  </g>`;
}

export function renderStageNode(opts) {
  const {
    x, y, r = 11.5, status, iconHint, name, durationText, errorSummary, description,
    tip, jobFullName, buildNumber, nodeId, showName = true
  } = opts;
  const st = normalizeStatus(status), col = statusColor(st);
  const isAccent = st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE' || st === 'RUNNING';
  let shape = '';

  if (st === 'RUNNING') {
    shape += `<circle cx="${x}" cy="${y}" r="${r + 4}" fill="var(--jfs-primary)" fill-opacity="0.16"/>
      <circle cx="${x}" cy="${y}" r="${r + 3.5}" fill="none" stroke="var(--jfs-primary)" stroke-width="2.2" stroke-dasharray="${(r * 1.8).toFixed(1)} ${(r * 4).toFixed(1)}" class="jfs-spin-slow"/>`;
  } else if (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE') {
    shape += `<circle cx="${x}" cy="${y}" r="${r + 4.5}" fill="${col}" fill-opacity="0.16"/>`;
  }

  if (st === 'SKIPPED') {
    shape += `<circle cx="${x}" cy="${y}" r="${r}" fill="var(--jfs-card)" stroke="var(--jfs-muted)" stroke-opacity="0.45" stroke-width="1.8"/>
      <path d="M${x - 3.5} ${y - 3}l3 3-3 3 M${x + 1} ${y - 3}l3 3-3 3" fill="none" stroke="var(--jfs-muted)" stroke-opacity="0.6" stroke-width="1.6" stroke-linecap="round"/>`;
  } else {
    shape += `<circle cx="${x}" cy="${y}" r="${r}" fill="var(--jfs-card)" stroke="${col}" stroke-width="2.1"/>`;
    shape += semanticGlyph(iconHint, x, y, col, r);
    const bx = (x + r * 0.82).toFixed(1);
    const by = (y + r * 0.76).toFixed(1);
    if (st === 'FAILED') {
      shape += `<circle cx="${bx}" cy="${by}" r="5" fill="var(--jfs-err)" stroke="var(--jfs-card)" stroke-width="1.5"/>
        <path d="M${Number(bx) - 1.8} ${Number(by) - 1.8}l3.6 3.6 M${Number(bx) + 1.8} ${Number(by) - 1.8}l-3.6 3.6" fill="none" stroke="#fff" stroke-width="1.5" stroke-linecap="round"/>`;
    } else if (st === 'ABORTED') {
      shape += `<circle cx="${bx}" cy="${by}" r="5" fill="var(--jfs-aborted)" stroke="var(--jfs-card)" stroke-width="1.5"/>
        <rect x="${(Number(bx) - 1.9).toFixed(1)}" y="${(Number(by) - 1.9).toFixed(1)}" width="3.8" height="3.8" rx="0.7" fill="#fff"/>`;
    } else if (st === 'UNSTABLE') {
      shape += `<circle cx="${bx}" cy="${by}" r="5" fill="var(--jfs-warn)" stroke="var(--jfs-card)" stroke-width="1.5"/>
        <text x="${bx}" y="${(Number(by) + 2.8).toFixed(1)}" text-anchor="middle" fill="#111" font-size="7.8" font-weight="800">!</text>`;
    }
  }

  const labelSvg = (showName && name)
    ? renderStageLabelSvg(x, y - r - 9, name, isAccent ? col : 'var(--jfs-muted)', '11', isAccent ? '700' : '500') : '';
  const durSvg = durationText
    ? `<text x="${x}" y="${(y + r + 13).toFixed(1)}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" class="jfs-tabular" font-family="var(--jfs-font-mono)">${escapeXml(durationText)}</text>` : '';

  const helpSvg = renderDescriptionBadge(x + r * 0.84, y - r * 0.78, 5.5, name, description);
  return `<g class="jfs-node-hit" data-stage-node="1" data-job="${escapeXml(jobFullName || '')}" data-build="${escapeXml(buildNumber ?? '')}" data-node-id="${escapeXml(nodeId || '')}" data-stage-name="${escapeXml(name || '')}" data-stage-status="${st}" data-stage-duration="${escapeXml(durationText || '')}" data-error-summary="${escapeXml(errorSummary || '')}" data-tip="${escapeXml(tip || '')}" data-gx="${Math.round(x)}" data-gy="${Math.round(y)}" role="button" tabindex="0">
    ${labelSvg}${shape}${helpSvg}${durSvg}${renderReasonPill(x, y, r, col, errorSummary)}
  </g>`;
}

export function renderHubNode(opts) {
  const {
    x, y, hubType = 'default', status, name, durationText, errorSummary, description,
    downstreamCount = 0, expanded = false, hubId, tip,
    jobFullName = '', buildNumber = '', nodeId = ''
  } = opts;
  const st = normalizeStatus(status), col = statusColor(st);
  const isErr = st === 'FAILED' || st === 'ABORTED', isWarn = st === 'UNSTABLE';
  let out = renderStageLabelSvg(x, y - 31, name || '', isErr || isWarn || st === 'RUNNING' ? col : 'var(--jfs-fg)', '11.5', '600');

  if (st === 'RUNNING') out += `<rect x="${x - 21}" y="${y - 21}" width="42" height="42" rx="12" fill="none" stroke="var(--jfs-primary)" stroke-width="2.2" class="jfs-hub-pulse"/>`;
  else if (isErr || isWarn) out += `<rect x="${x - 21}" y="${y - 21}" width="42" height="42" rx="12" fill="${col}" fill-opacity="0.14"/>`;

  out += `<rect x="${x - 17}" y="${y - 17}" width="34" height="34" rx="9" fill="var(--jfs-card)" stroke="${col}" stroke-width="2.2"/><rect x="${x - 17}" y="${y - 17}" width="34" height="34" rx="9" fill="${col}" fill-opacity="0.14"/>`;
  if (hubType === 'parallel') {
    out += `<g stroke="${col}" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round"><circle cx="${x - 5.5}" cy="${y}" r="2"/><circle cx="${x + 5}" cy="${y - 4.5}" r="2"/><circle cx="${x + 5}" cy="${y + 4.5}" r="2"/><path d="M${x - 3.5} ${y}h3.5c1.5 0 2-4.5 3-4.5M${x} ${y}c1.5 0 2 4.5 3 4.5"/></g>`;
  } else {
    out += semanticGlyph(hubType, x, y, col, 18);
  }

  const helpSvg = renderDescriptionBadge(x + 15, y - 14, 6.5, name, description);
  const durSvg = (!expanded && durationText) ? `<text x="${x}" y="${y + 33}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" class="jfs-tabular" font-family="var(--jfs-font-mono)">${escapeXml(durationText)}</text>` : '';
  const pillText = expanded ? '−' : `+${downstreamCount || 1}`;
  const pillW = expanded ? 18 : (downstreamCount >= 10 ? 28 : 23);
  const px = x + 9;
  const py = y + 8;
  const pillStroke = isErr || isWarn ? col : (expanded ? 'var(--jfs-muted)' : 'var(--jfs-primary)');
  const pillFillText = isErr || isWarn ? col : (expanded ? 'var(--jfs-fg)' : 'var(--jfs-primary)');
  const toggleTip = expanded ? `Collapse ${name || 'branches'}` : `Expand ${downstreamCount} nested`;

  return `<g class="jfs-hub-group">
    <g class="jfs-node-hit" data-stage-node="1" data-job="${escapeXml(jobFullName || '')}" data-build="${escapeXml(buildNumber ?? '')}" data-node-id="${escapeXml(nodeId || '')}" data-stage-name="${escapeXml(name || '')}" data-stage-status="${st}" data-stage-duration="${escapeXml(durationText || '')}" data-error-summary="${escapeXml(errorSummary || '')}" data-tip="${escapeXml(tip || '')}" data-gx="${Math.round(x)}" data-gy="${Math.round(y)}" role="button" tabindex="0">
      ${out}${helpSvg}${durSvg}${!expanded ? renderReasonPill(x, y, 18, col, errorSummary) : ''}
    </g>
    <g class="jfs-node-hit jfs-hub-toggle" data-hub-id="${escapeXml(hubId)}" data-tip="${escapeXml(toggleTip)}" data-gx="${Math.round(px + pillW / 2)}" data-gy="${Math.round(py + 8)}" role="button" tabindex="0" aria-expanded="${expanded ? 'true' : 'false'}">
      <rect x="${px}" y="${py}" width="${pillW}" height="15" rx="7.5" fill="var(--jfs-card)" stroke="${pillStroke}" stroke-width="1.6"/>
      <text x="${(px + pillW / 2).toFixed(1)}" y="${py + 11}" text-anchor="middle" fill="${pillFillText}" font-size="9.5" font-weight="700" font-family="var(--jfs-font-mono)">${escapeXml(pillText)}</text>
    </g>
  </g>`;
}

export function renderTerminalNode(x, y, label, kind) {
  const glyph = kind === 'start'
    ? `<polygon points="${x - 2},${y - 3.2} ${x + 3.4},${y} ${x - 2},${y + 3.2}" fill="var(--jfs-muted)"/>`
    : `<rect x="${x - 2.6}" y="${y - 2.6}" width="5.2" height="5.2" rx="1" fill="var(--jfs-muted)"/>`;
  return `<g data-tip="${escapeXml(label)}">
    <text x="${x}" y="${y - 14}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" font-weight="600">${escapeXml(label)}</text>
    <circle cx="${x}" cy="${y}" r="8" fill="var(--jfs-card)" stroke="var(--jfs-border)" stroke-width="2"/>
    ${glyph}
  </g>`;
}
