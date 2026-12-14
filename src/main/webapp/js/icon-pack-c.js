/**
 * Icon Pack C ("semantic") vector SVG generators for Jenkins Fleet Stages.
 * Supports 16 stage icon categories + sca/argo/parallel hubs, zero emojis,
 * zero inline event handlers, strict XML escaping.
 */

const ALLOWED_HINTS = new Set([
  'git', 'helm', 'argo', 'docker', 'build', 'db', 'artifact', 'vault',
  'terraform', 'shield', 'test', 'notify', 'approve', 'perf', 'cleanup',
  'sca', 'default'
]);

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

export function semanticGlyph(role, x, y, color) {
  const h = sanitizeIconHint(role);
  if (h === 'git') {
    return `<g stroke="${color}" stroke-width="1.6" fill="none" stroke-linecap="round">
      <circle cx="${x - 3}" cy="${y - 3}" r="1.6"/><circle cx="${x - 3}" cy="${y + 3.5}" r="1.6"/><circle cx="${x + 3}" cy="${y - 1.5}" r="1.6"/>
      <path d="M${x - 3} ${y - 1.4}v3.3M${x + 3} ${y + 0.1}c0 2-1.5 3.4-4.4 3.4"/>
    </g>`;
  }
  if (h === 'helm') {
    return `<g stroke="${color}" stroke-width="1.5" fill="none">
      <circle cx="${x}" cy="${y}" r="3.6"/>
      <path d="M${x} ${y - 5.5}v11M${x - 5.5} ${y}h11M${x - 3.8} ${y - 3.8}l7.6 7.6M${x + 3.8} ${y - 3.8}l-7.6 7.6"/>
    </g>`;
  }
  if (h === 'docker') {
    return `<g stroke="${color}" stroke-width="1.4" fill="none" stroke-linejoin="round">
      <rect x="${x - 4.8}" y="${y - 1.2}" width="9.6" height="5" rx="1"/>
      <path d="M${x - 3} ${y - 3.6}h2.4v2.4h-2.4zM${x + 0.4} ${y - 3.6}h2.4v2.4h-2.4zM${x - 1.6} ${y - 1.2}v5M${x + 1.6} ${y - 1.2}v5"/>
    </g>`;
  }
  if (h === 'build' || h === 'argo') {
    return `<path d="M${x} ${y - 5}l4.5 2.5v5L${x} ${y + 5}l-4.5-2.5v-5L${x} ${y - 5}z M${x} ${y}v5 M${x} ${y}l4.5-2.5 M${x} ${y}l-4.5-2.5" stroke="${color}" stroke-width="1.4" fill="none" stroke-linejoin="round"/>`;
  }
  if (h === 'db') {
    return `<g stroke="${color}" stroke-width="1.45" fill="none">
      <ellipse cx="${x}" cy="${y - 3.5}" rx="4.2" ry="1.8"/>
      <path d="M${x - 4.2} ${y - 3.5}v7c0 1 1.9 1.8 4.2 1.8s4.2-.8 4.2-1.8v-7M${x - 4.2} ${y}c0 1 1.9 1.8 4.2 1.8s4.2-.8 4.2-1.8"/>
    </g>`;
  }
  if (h === 'artifact') {
    return `<g stroke="${color}" stroke-width="1.45" fill="none" stroke-linejoin="round">
      <rect x="${x - 4.5}" y="${y - 4.2}" width="9" height="8.4" rx="1.2"/>
      <path d="M${x - 4.5} ${y - 1.2}h9M${x - 1.4} ${y - 4.2}v3h2.8v-3"/>
    </g>`;
  }
  if (h === 'vault') {
    return `<g stroke="${color}" stroke-width="1.5" fill="none" stroke-linecap="round" stroke-linejoin="round">
      <rect x="${x - 4}" y="${y - 0.8}" width="8" height="5.5" rx="1.2"/>
      <path d="M${x - 2.4} ${y - 0.8}v-2a2.4 2.4 0 014.8 0v2"/>
      <circle cx="${x}" cy="${y + 2}" r="0.8" fill="${color}"/>
    </g>`;
  }
  if (h === 'terraform') {
    return `<g stroke="${color}" stroke-width="1.4" fill="none" stroke-linejoin="round">
      <path d="M${x - 4.8} ${y - 4.2}l3.2 1.8v3.4l-3.2-1.8z M${x - 0.8} ${y - 2}l3.2 1.8v3.4l-3.2-1.8z M${x - 0.8} ${y + 2.2}l3.2 1.8M${x + 3.2} ${y - 4.2}l2.2 1.3v3.2"/>
    </g>`;
  }
  if (h === 'shield' || h === 'sca') {
    return `<path d="M${x} ${y - 5.2}l4.5 1.8v3.2c0 2.7-1.9 4.7-4.5 5.6-2.6-.9-4.5-2.9-4.5-5.6v-3.2L${x} ${y - 5.2}z" stroke="${color}" stroke-width="1.6" fill="none" stroke-linejoin="round"/>`;
  }
  if (h === 'notify') {
    return `<g stroke="${color}" stroke-width="1.5" fill="none" stroke-linecap="round" stroke-linejoin="round">
      <path d="M${x - 3.5} ${y + 1.5}h7l-1-1.6v-1.8a2.5 2.5 0 00-5 0v1.8z"/>
      <path d="M${x - 1} ${y + 3.6}a1.1 1.1 0 002 0"/>
    </g>`;
  }
  if (h === 'approve') {
    return `<g stroke="${color}" stroke-width="1.6" fill="none" stroke-linecap="round" stroke-linejoin="round">
      <circle cx="${x - 2}" cy="${y - 2.4}" r="2"/>
      <path d="M${x - 5} ${y + 4.2}c0-1.9 1.4-3 3-3M${x + 0.8} ${y + 2.4}l1.5 1.5 3-3.4"/>
    </g>`;
  }
  if (h === 'perf') {
    return `<g stroke="${color}" stroke-width="1.6" fill="none" stroke-linecap="round">
      <path d="M${x - 4.6} ${y + 2}a4.8 4.8 0 119.2 0"/>
      <path d="M${x} ${y + 2}l2.6-3.2"/>
      <circle cx="${x}" cy="${y + 2}" r="1" fill="${color}"/>
    </g>`;
  }
  if (h === 'cleanup') {
    return `<g stroke="${color}" stroke-width="1.5" fill="none" stroke-linecap="round" stroke-linejoin="round">
      <path d="M${x - 3.8} ${y - 2.6}h7.6M${x - 2.8} ${y - 2.6}v6.8h5.6v-6.8M${x - 1.4} ${y - 4.4}h2.8"/>
    </g>`;
  }
  return `<path d="M${x - 3.5} ${y + 0.5}l2.2 2.3 4.8-5" stroke="${color}" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"/>`;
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
    if (st === 'FAILED' || st === 'ABORTED') {
      shape += `<path d="M${x - r * 0.3} ${y - r * 0.3}l${r * 0.6} ${r * 0.6} M${x + r * 0.3} ${y - r * 0.3}l-${r * 0.6} ${r * 0.6}" fill="none" stroke="${col}" stroke-width="2.1" stroke-linecap="round"/>`;
    } else if (st === 'UNSTABLE') {
      shape += `<path d="M${x} ${y - r * 0.36}v${r * 0.42} M${x} ${y + r * 0.32}h0.01" fill="none" stroke="${col}" stroke-width="2.2" stroke-linecap="round"/>`;
    } else {
      shape += semanticGlyph(iconHint, x, y, col);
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
  const isErr = st === 'FAILED' || st === 'ABORTED', isWarn = st === 'UNSTABLE', isSca = hubType === 'sca';
  let out = `<text x="${x}" y="${y - 31}" text-anchor="middle" fill="${isErr || isWarn || st === 'RUNNING' ? col : 'var(--jfs-fg)'}" font-size="11.5" font-weight="600">${escapeXml(name || '')}</text>`;

  if (st === 'RUNNING') out += `<circle cx="${x}" cy="${y}" r="22" fill="none" stroke="var(--jfs-primary)" stroke-width="2.2" stroke-dasharray="20 44" class="jfs-spin-slow"/>`;
  else if (isErr || isWarn) out += `<circle cx="${x}" cy="${y}" r="22.5" fill="${col}" fill-opacity="0.16"/>`;

  if (isSca) {
    out += isErr
      ? `<circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-card)"/><circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-err)" fill-opacity="0.16"/><circle cx="${x}" cy="${y}" r="21.5" fill="none" stroke="var(--jfs-err)" stroke-width="2.4"/>`
      : `<circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-primary)"/><circle cx="${x}" cy="${y}" r="21.5" fill="none" stroke="${col}" stroke-width="2.2"/>`;
    const fg = isErr ? 'var(--jfs-err)' : 'var(--jfs-primary-fg)';
    out += `<path d="M${x} ${y - 8}l7 2.8v4.8c0 4-2.9 7-7 8.4-4.1-1.4-7-4.4-7-8.4v-4.8L${x} ${y - 8}z" fill="none" stroke="${fg}" stroke-width="1.9" stroke-linejoin="round"/><path d="M${x - 2.8} ${y + 0.5}l2 2 4-4.2" fill="none" stroke="${fg}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`;
  } else if (hubType === 'parallel') {
    out += `<circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-card)" stroke="${col}" stroke-width="2.2"/><circle cx="${x}" cy="${y}" r="18" fill="${col}" fill-opacity="0.14"/>
      <g stroke="${col}" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round"><circle cx="${x - 5.5}" cy="${y}" r="2"/><circle cx="${x + 5}" cy="${y - 4.5}" r="2"/><circle cx="${x + 5}" cy="${y + 4.5}" r="2"/><path d="M${x - 3.5} ${y}h3.5c1.5 0 2-4.5 3-4.5M${x} ${y}c1.5 0 2 4.5 3 4.5"/></g>`;
  } else {
    out += `<circle cx="${x}" cy="${y}" r="18" fill="var(--jfs-card)" stroke="${col}" stroke-width="2.2"/><circle cx="${x}" cy="${y}" r="18" fill="${col}" fill-opacity="0.14"/>
      <path d="M${x} ${y - 7.5}l6.5 3.7v7.4l-6.5 3.7-6.5-3.7v-7.4l6.5-3.7z" fill="none" stroke="${col}" stroke-width="1.85" stroke-linejoin="round"/><path d="M${x} ${y}v7.4M${x} ${y}l6.5-3.7M${x} ${y}l-6.5-3.7" fill="none" stroke="${col}" stroke-width="1.4" opacity="0.7"/>`;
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
