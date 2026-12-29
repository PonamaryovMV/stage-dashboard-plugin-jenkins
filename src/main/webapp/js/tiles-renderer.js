/**
 * Accessible Tile View (Variant B) renderer for Jenkins Fleet Stages.
 * Renders top-level stages, 1st-level parallel branch stacks, and downstream
 * build tiles (without nested downstream stage trees) using Jenkins Design
 * Library color tokens and shape-coded status icons.
 */

import { escapeXml, normalizeStatus, statusColor } from './icon-pack-c.js';
import { safeArgoLink } from './subway-argo.js';
import { formatDownstreamLabel, formatDuration, hasRunWaitBadge, hasWaitBadge, runWaitStageObj, waitBadgeLabel, formatWaitTooltip } from './subway-geometry.js';

const STATUS_LABELS_RU = {
  SUCCESS: 'Успешно',
  FAILED: 'Ошибка',
  UNSTABLE: 'Нестабильно',
  ABORTED: 'Прервано',
  RUNNING: 'Выполняется',
  SKIPPED: 'Пропущено',
  QUEUED: 'В очереди',
  UNKNOWN: 'Неизвестно'
};

function shortJobName(jobFullName) {
  const s = String(jobFullName || '').trim();
  if (!s) return 'downstream';
  const idx = s.lastIndexOf('/');
  return idx >= 0 ? s.slice(idx + 1) : s;
}

function shapeIconSvg(status, size = 32) {
  const st = normalizeStatus(status);
  const col = statusColor(st);
  const fill = `color-mix(in srgb, ${col} 15%, var(--jfs-card))`;
  if (st === 'SUCCESS') {
    return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico">
      <circle cx="16" cy="16" r="13.5" fill="${fill}" stroke="${col}" stroke-width="2.7"/>
      <path d="M9.8 16.4l4.2 4.2L22.6 12" fill="none" stroke="${col}" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>`;
  }
  if (st === 'FAILED') {
    return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico">
      <polygon points="10,2.5 22,2.5 29.5,10 29.5,22 22,29.5 10,29.5 2.5,22 2.5,10" fill="${fill}" stroke="${col}" stroke-width="2.7" stroke-linejoin="round"/>
      <path d="M11 11l10 10M21 11l-10 10" stroke="${col}" stroke-width="3.2" stroke-linecap="round"/>
    </svg>`;
  }
  if (st === 'ABORTED') {
    return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico">
      <circle cx="16" cy="16" r="13.5" fill="${fill}" stroke="${col}" stroke-width="2.7"/>
      <rect x="11" y="11" width="10" height="10" rx="2" fill="${col}"/>
    </svg>`;
  }
  if (st === 'UNSTABLE' || st === 'QUEUED') {
    return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico">
      <polygon points="16,2.5 30,27.5 2,27.5" fill="${fill}" stroke="${col}" stroke-width="2.7" stroke-linejoin="round"/>
      <path d="M16 11v7.5" stroke="${col}" stroke-width="3.2" stroke-linecap="round"/>
      <circle cx="16" cy="23" r="1.9" fill="${col}"/>
    </svg>`;
  }
  if (st === 'RUNNING') {
    return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico is-running">
      <polygon points="8.5,3.5 23.5,3.5 29.5,16 23.5,28.5 8.5,28.5 2.5,16" fill="${fill}" stroke="${col}" stroke-width="2.7" stroke-linejoin="round"/>
      <polygon points="13,10 23,16 13,22" fill="${col}"/>
    </svg>`;
  }
  return `<svg width="${size}" height="${size}" viewBox="0 0 32 32" aria-hidden="true" class="jfs-tile-ico">
    <rect x="3" y="5.5" width="26" height="21" rx="5" fill="${fill}" stroke="${col}" stroke-width="2.3" stroke-dasharray="4 3"/>
    <path d="M10 16h12" stroke="${col}" stroke-width="3" stroke-linecap="round"/>
  </svg>`;
}

function arrowHtml(status) {
  const col = statusColor(status);
  return `<div class="jfs-tile-arrow" aria-hidden="true" style="--tile-col:${col}">
    <svg width="26" height="22" viewBox="0 0 26 22">
      <line x1="2" y1="11" x2="19" y2="11" stroke="currentColor" stroke-width="3" stroke-linecap="round"/>
      <polyline points="14,5 22,11 14,17" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>
  </div>`;
}

function resolveArgoAnchorIndex(stages, argoStageName) {
  const needle = String(argoStageName || '').trim().toLowerCase();
  if (needle) {
    for (let i = stages.length - 1; i >= 0; i -= 1) {
      if (String(stages[i].name || '').trim().toLowerCase() === needle) return i;
    }
  }
  for (let i = stages.length - 1; i >= 0; i -= 1) {
    if (/argo/i.test(stages[i].name || '')) return i;
  }
  return -1;
}

function formatArgoLine(argoCd, safeUrlResolver) {
  if (!argoCd) return '';
  const app = argoCd.appName || 'Argo CD';
  const sync = argoCd.syncStatus || '';
  const health = argoCd.healthStatus || '';
  const text = argoCd.error
    ? `Argo CD: ${argoCd.error}`
    : `Argo CD: ${[app, sync, health].filter(Boolean).join(' · ')}`;
  const argoLink = safeArgoLink(argoCd.serverUrl, argoCd.appName);
  const safeHref = argoLink || (argoCd.appUrl && safeUrlResolver ? safeUrlResolver(argoCd.appUrl) : null);
  if (safeHref) {
    return `<a class="jfs-tile-argo" href="${escapeXml(safeHref)}" target="_blank" rel="noopener noreferrer">${escapeXml(text)} ↗</a>`;
  }
  return `<div class="jfs-tile-argo">${escapeXml(text)}</div>`;
}

function renderStageTile(stage, opts = {}) {
  const { run, argoHtml = '', compact = false } = opts;
  const st = normalizeStatus(stage.status);
  const col = statusColor(st);
  const dur = formatDuration(stage.durationMillis);
  const label = STATUS_LABELS_RU[st] || st;
  const name = stage.name || 'Stage';
  const noteText = stage.note ? [stage.note.title, stage.note.text].filter(Boolean).join(': ') : '';
  const errText = stage.errorSummary || '';
  const descText = stage.description ? String(stage.description).trim() : '';
  const nodeId = stage.nodeId ? String(stage.nodeId) : '';
  const canOpenLog = Boolean(run && run.jobFullName && run.buildNumber && nodeId);

  const attrs = canOpenLog
    ? `data-stage-node="1" data-job="${escapeXml(run.jobFullName)}" data-build="${escapeXml(run.buildNumber)}" data-node-id="${escapeXml(nodeId)}" data-stage-name="${escapeXml(name)}" data-stage-status="${st}" data-stage-duration="${escapeXml(dur)}" data-error-summary="${escapeXml(errText)}"`
    : '';
  const hasNestedInteractive = canOpenLog && (argoHtml.includes('<a ') || Boolean(descText));
  const tag = (canOpenLog && !hasNestedInteractive) ? 'button' : 'div';
  const interactiveAttrs = hasNestedInteractive
    ? ' role="button" tabindex="0"'
    : (canOpenLog ? ' type="button"' : '');
  const aria = `${name}, ${label}, ${dur}`;
  const helpBtn = descText
    ? `<button type="button" class="jfs-tile-help" data-stage-help="1" data-stage-name="${escapeXml(name)}" data-stage-desc="${escapeXml(descText)}" data-tip="${escapeXml(descText)}" aria-label="${escapeXml(`${name}: ${descText}`)}">?</button>`
    : '';
  const waitHtml = hasWaitBadge(stage)
    ? `<div class="jfs-tile-wait" data-tip="${escapeXml(formatWaitTooltip(stage))}">${escapeXml(waitBadgeLabel(stage))}${stage.waitTarget ? ` · ${escapeXml(String(stage.waitTarget).trim())}` : ''}</div>`
    : '';

  return `<${tag}${interactiveAttrs} class="jfs-tile${compact ? ' is-compact' : ''}${canOpenLog ? ' is-clickable' : ''}" style="--tile-col:${col}" aria-label="${escapeXml(aria)}" ${attrs}>
    <div class="jfs-tile-top">
      ${shapeIconSvg(st, compact ? 28 : 32)}
      <span class="jfs-tile-dur jfs-tabular">${escapeXml(dur)}</span>
      ${helpBtn}
    </div>
    <div class="jfs-tile-name">${escapeXml(name)}</div>
    ${waitHtml}
    ${noteText ? `<div class="jfs-tile-note">${escapeXml(noteText)}</div>` : ''}
    ${argoHtml}
    ${errText ? `<div class="jfs-tile-err">${escapeXml(errText)}</div>` : ''}
  </${tag}>`;
}

function renderDownstreamTile(ds, safeUrlResolver, compact = false) {
  const st = normalizeStatus(ds.status);
  const col = statusColor(st);
  const dur = formatDuration(ds.durationMillis);
  const title = ds.restricted
    ? 'Нет доступа (Restricted)'
    : `↳ ${formatDownstreamLabel(ds)}`;
  const href = !ds.restricted && safeUrlResolver ? safeUrlResolver(ds.buildUrl) : null;
  const tag = href ? 'a' : 'div';
  const hrefAttr = href ? ` href="${escapeXml(href)}"` : '';
  const label = STATUS_LABELS_RU[st] || st;

  return `<${tag}${hrefAttr} class="jfs-tile jfs-tile-ds${compact ? ' is-compact' : ''}${href ? ' is-clickable' : ''}" style="--tile-col:${col}" aria-label="${escapeXml(`${title}, ${label}, ${dur}`)}">
    <div class="jfs-tile-top">
      ${shapeIconSvg(st, compact ? 28 : 32)}
      <span class="jfs-tile-dur jfs-tabular">${escapeXml(dur)}</span>
    </div>
    <div class="jfs-tile-name">${escapeXml(title)}${href ? ' ↗' : ''}</div>
  </${tag}>`;
}

function renderParallelGroup(stage, run, safeUrlResolver) {
  const branches = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  const dur = formatDuration(stage.durationMillis);
  const branchItems = branches.map((pb) => {
    const pStages = Array.isArray(pb.stages) ? pb.stages : [];
    const firstNode = pStages.find((s) => s.nodeId) || pStages[0] || {};
    const errStage = pStages.find((s) => s.errorSummary);
    const noteStage = pStages.find((s) => s.note);
    const pbDs = pStages.flatMap((s) => (Array.isArray(s.downstream) ? s.downstream : []));
    const branchCard = renderStageTile({
      name: pb.name || 'Branch',
      status: pb.status || firstNode.status || 'UNKNOWN',
      durationMillis: pb.durationMillis ?? firstNode.durationMillis ?? 0,
      nodeId: firstNode.nodeId || '',
      errorSummary: errStage ? errStage.errorSummary : '',
      note: noteStage ? noteStage.note : null
    }, { run, compact: true });
    if (pbDs.length === 0) return branchCard;
    return pbDs.map((ds) => renderDownstreamTile(ds, safeUrlResolver, true)).join('');
  }).join('');

  return `<div class="jfs-tile-parallel">
    <div class="jfs-tile-parallel-head">
      <span class="jfs-tile-parallel-title">${escapeXml(stage.name || 'Parallel')} · ${branches.length}</span>
      <span class="jfs-tile-parallel-dur jfs-tabular">${escapeXml(dur)}</span>
    </div>
    <div class="jfs-tile-parallel-list">${branchItems}</div>
  </div>`;
}

export function renderTilesHtml(run, safeUrlResolver) {
  const stages = Array.isArray(run && run.stages) ? run.stages : [];
  if (stages.length === 0) {
    if (run && hasRunWaitBadge(run) && run.waiting) {
      const lead = runWaitStageObj(run);
      const dur = `${formatDuration(Number(run.waitPauseMillis) || 0)}…`;
      const target = run.waitTarget ? ` · ${String(run.waitTarget).trim()}` : '';
      return `<div class="jfs-tiles-wrap"><div class="jfs-tile" style="--tile-col:var(--jfs-warn)">
        <div class="jfs-tile-top">${shapeIconSvg('QUEUED', 30)}<span class="jfs-tile-dur jfs-tabular">${escapeXml(dur)}</span></div>
        <div class="jfs-tile-name">${escapeXml(run.waitReason === 'lock' ? 'Waiting for lock' : 'Waiting for executor')}</div>
        <div class="jfs-tile-wait">${escapeXml(`${waitBadgeLabel(lead)}${target}`)}</div>
        ${run.waitMessage ? `<div class="jfs-tile-note">${escapeXml(run.waitMessage)}</div>` : ''}
      </div></div>`;
    }
    const isQueued = Boolean(run && (run.queued || normalizeStatus(run.status) === 'QUEUED'));
    const msg = isQueued
      ? `В очереди${run.queueWhy ? `: ${run.queueWhy}` : '...'}`
      : 'Нет данных об этапах для этого запуска.';
    return `<div class="jfs-tiles-wrap"><div class="jfs-tile" style="--tile-col:${statusColor(isQueued ? 'QUEUED' : 'SKIPPED')}">
      <div class="jfs-tile-top">${shapeIconSvg(isQueued ? 'QUEUED' : 'SKIPPED', 30)}</div>
      <div class="jfs-tile-name">${escapeXml(msg)}</div>
    </div></div>`;
  }

  const argoAnchorIdx = run && run.argoCd ? resolveArgoAnchorIndex(stages, run.argoStageName) : -1;
  const blocks = [];

  stages.forEach((st, idx) => {
    const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
    const ds = Array.isArray(st.downstream) ? st.downstream : [];
    const argoHtml = (idx === argoAnchorIdx && run.argoCd) ? formatArgoLine(run.argoCd, safeUrlResolver) : '';

    if (pbs.length > 0) {
      blocks.push({ status: st.status, html: renderParallelGroup(st, run, safeUrlResolver) });
    } else if (ds.length > 0) {
      const dsHtml = ds.map((d) => renderDownstreamTile(d, safeUrlResolver, false)).join(arrowHtml(st.status));
      const overflow = st.overflowCount > 0 ? `<span class="jfs-tile-overflow">+${Number(st.overflowCount)}</span>` : '';
      blocks.push({ status: st.status, html: `${dsHtml}${overflow}` });
    } else {
      blocks.push({ status: st.status, html: renderStageTile(st, { run, argoHtml }) });
    }
  });

  if (run && run.argoCd && argoAnchorIdx < 0) {
    blocks.push({
      status: run.argoCd.healthStatus === 'Degraded' ? 'FAILED' : 'SUCCESS',
      html: `<div class="jfs-tile" style="--tile-col:var(--jfs-primary)">
        <div class="jfs-tile-top">${shapeIconSvg('RUNNING', 30)}</div>
        <div class="jfs-tile-name">Argo CD</div>
        ${formatArgoLine(run.argoCd, safeUrlResolver)}
      </div>`
    });
  }

  const rowHtml = blocks.map((b, i) => (i < blocks.length - 1 ? `${b.html}${arrowHtml(b.status)}` : b.html)).join('');
  return `<div class="jfs-tiles-wrap">${rowHtml}</div>`;
}
