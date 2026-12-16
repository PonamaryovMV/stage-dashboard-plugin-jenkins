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
  if (s === 'FAILED' || s === 'ABORTED') return 'var(--jfs-err)';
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

function renderReasonPill(x, y, r, color, summary) {
  if (!summary) return '';
  const text = String(summary);
  const clipped = text.length > 26 ? text.slice(0, 25) + '…' : text;
  const width = Math.max(76, Math.min(184, clipped.length * 6.1 + 16));
  return `<rect x="${(x - width / 2).toFixed(1)}" y="${(y + r + 18).toFixed(1)}" width="${width.toFixed(1)}" height="17" rx="8.5" fill="${color}" fill-opacity="0.16" stroke="${color}" stroke-opacity="0.6" stroke-width="1.2"/>
    <text x="${x}" y="${(y + r + 29.5).toFixed(1)}" text-anchor="middle" fill="${color}" font-size="9.5" font-weight="600">${escapeXml(clipped)}</text>`;
}

export function renderStageNode(opts) {
  const {
    x, y, r = 11.5, status, iconHint, name, durationText, errorSummary,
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
    if (st === 'FAILED' || st === 'ABORTED') {
      shape += `<circle cx="${bx}" cy="${by}" r="5" fill="var(--jfs-err)" stroke="var(--jfs-card)" stroke-width="1.5"/>
        <path d="M${Number(bx) - 1.8} ${Number(by) - 1.8}l3.6 3.6 M${Number(bx) + 1.8} ${Number(by) - 1.8}l-3.6 3.6" fill="none" stroke="#fff" stroke-width="1.5" stroke-linecap="round"/>`;
    } else if (st === 'UNSTABLE') {
      shape += `<circle cx="${bx}" cy="${by}" r="5" fill="var(--jfs-warn)" stroke="var(--jfs-card)" stroke-width="1.5"/>
        <text x="${bx}" y="${(Number(by) + 2.8).toFixed(1)}" text-anchor="middle" fill="#111" font-size="7.8" font-weight="800">!</text>`;
    }
  }

  const labelSvg = (showName && name)
    ? `<text x="${x}" y="${(y - r - 9).toFixed(1)}" text-anchor="middle" fill="${isAccent ? col : 'var(--jfs-muted)'}" font-size="11" font-weight="${isAccent ? '700' : '500'}">${escapeXml(name)}</text>` : '';
  const durSvg = durationText
    ? `<text x="${x}" y="${(y + r + 13).toFixed(1)}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" class="jfs-tabular" font-family="var(--jfs-font-mono)">${escapeXml(durationText)}</text>` : '';

  return `<g class="jfs-node-hit" data-stage-node="1" data-job="${escapeXml(jobFullName || '')}" data-build="${escapeXml(buildNumber ?? '')}" data-node-id="${escapeXml(nodeId || '')}" data-stage-name="${escapeXml(name || '')}" data-stage-status="${st}" data-stage-duration="${escapeXml(durationText || '')}" data-error-summary="${escapeXml(errorSummary || '')}" data-tip="${escapeXml(tip || '')}" role="button" tabindex="0">
    ${labelSvg}${shape}${durSvg}${renderReasonPill(x, y, r, col, errorSummary)}
  </g>`;
}

export function renderHubNode(opts) {
  const { x, y, hubType = 'argo', status, name, durationText, errorSummary, downstreamCount = 0, expanded = false, hubId, tip } = opts;
  const st = normalizeStatus(status), col = statusColor(st);
  const isErr = st === 'FAILED' || st === 'ABORTED', isWarn = st === 'UNSTABLE';
  let out = `<text x="${x}" y="${y - 31}" text-anchor="middle" fill="${isErr || isWarn || st === 'RUNNING' ? col : 'var(--jfs-fg)'}" font-size="11.5" font-weight="600">${escapeXml(name || '')}</text>`;

  if (st === 'RUNNING') out += `<circle cx="${x}" cy="${y}" r="22" fill="none" stroke="var(--jfs-primary)" stroke-width="2.2" stroke-dasharray="20 44" class="jfs-spin-slow"/>`;
  else if (isErr || isWarn) out += `<circle cx="${x}" cy="${y}" r="22.5" fill="${col}" fill-opacity="0.16"/>`;

  out += `<circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-card)" stroke="${col}" stroke-width="2.2"/><circle cx="${x}" cy="${y}" r="18" fill="${col}" fill-opacity="0.14"/>`;
  if (hubType === 'parallel') {
    out += `<g stroke="${col}" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round"><circle cx="${x - 5.5}" cy="${y}" r="2"/><circle cx="${x + 5}" cy="${y - 4.5}" r="2"/><circle cx="${x + 5}" cy="${y + 4.5}" r="2"/><path d="M${x - 3.5} ${y}h3.5c1.5 0 2-4.5 3-4.5M${x} ${y}c1.5 0 2 4.5 3 4.5"/></g>`;
  } else {
    out += semanticGlyph(hubType, x, y, col, 18);
  }

  if (isErr) {
    out += `<circle cx="${x + 15}" cy="${y + 14}" r="7" fill="var(--jfs-err)" stroke="var(--jfs-card)" stroke-width="1.8"/><path d="M${x + 12.6} ${y + 11.6}l4.8 4.8 M${x + 17.4} ${y + 11.6}l-4.8 4.8" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round"/>`;
  } else if (isWarn) {
    out += `<circle cx="${x + 15}" cy="${y + 14}" r="7" fill="var(--jfs-warn)" stroke="var(--jfs-card)" stroke-width="1.8"/><text x="${x + 15}" y="${y + 17.5}" text-anchor="middle" fill="#111" font-size="9.5" font-weight="800">!</text>`;
  } else if (downstreamCount > 1) {
    out += `<circle cx="${x + 15}" cy="${y + 14}" r="7" fill="var(--jfs-card)" stroke="${col}" stroke-width="1.6"/><text x="${x + 15}" y="${y + 17.2}" text-anchor="middle" fill="${col}" font-size="9" font-weight="700">${downstreamCount}</text>`;
  }

  const durSvg = (!expanded && durationText) ? `<text x="${x}" y="${y + 33}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" class="jfs-tabular" font-family="var(--jfs-font-mono)">${escapeXml(durationText)}</text>` : '';
  return `<g class="jfs-node-hit" data-hub-id="${escapeXml(hubId)}" data-tip="${escapeXml(tip || '')}" role="button" tabindex="0" aria-expanded="${expanded ? 'true' : 'false'}">
    ${out}${durSvg}${!expanded ? renderReasonPill(x, y, 18, col, errorSummary) : ''}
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
