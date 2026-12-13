/**
 * Mathematical SVG Subway Graph renderer for Jenkins Fleet Stages.
 * Variant 3 Option C: Upper/Center Deck for Main Trunk + Symmetric Parallel
 * Diamond Fork, and Dedicated Local Sub-Deck Bunker per Downstream Hub.
 */

import { escapeXml, normalizeStatus, statusColor, renderStageNode, renderHubNode } from './icon-pack-c.js';
import { computeArgoTailSize, renderArgoInlineTail } from './subway-argo.js';
import {
  R_REGULAR, R_CHILD, R_HUB, ARC_R, FORK_SPAN, DELTA_DOWNSTREAM,
  formatDuration, stageLabelSpan, stepBetweenNames, shortJobName,
  buildTip, worstStatus, parallelOffsets, isHubExpanded, isArgoExpanded,
  buildBranchPath, computeBranchColumns
} from './subway-geometry.js';

export { formatDuration, isHubExpanded, isArgoExpanded };

function buildStageTracks(run, stage, yMain, ySep) {
  const tracks = [];
  const pbs = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  const pbDys = parallelOffsets(pbs.length);
  for (let i = 0; i < pbs.length; i += 1) {
    const pb = pbs[i];
    const childStages = Array.isArray(pb.stages) ? pb.stages : [];
    tracks.push({
      kind: 'parallel', branchY: yMain + pbDys[i], dy: pbDys[i],
      label: pb.name || 'parallel',
      status: pb.status ? normalizeStatus(pb.status) : worstStatus(childStages),
      durationMillis: pb.durationMillis, buildUrl: null, restricted: false,
      jobFullName: run.jobFullName || '', buildNumber: run.buildNumber ?? '',
      stages: childStages, showAllNames: true
    });
  }

  const dsList = Array.isArray(stage.downstream) ? stage.downstream : [];
  for (let j = 0; j < dsList.length; j += 1) {
    const ds = dsList[j];
    const baseName = ds.displayName || shortJobName(ds.jobFullName);
    const label = ds.restricted
      ? 'Restricted'
      : `↳ ${baseName}${ds.buildNumber ? ` #${ds.buildNumber}` : ''} ↗`;
    const branchY = ySep + 46 + j * DELTA_DOWNSTREAM;
    tracks.push({
      kind: 'downstream', branchY, dy: branchY - yMain, label,
      status: ds.status, durationMillis: ds.durationMillis,
      buildUrl: ds.buildUrl, restricted: Boolean(ds.restricted),
      jobFullName: ds.jobFullName || '', buildNumber: ds.buildNumber ?? '',
      stages: Array.isArray(ds.stages) ? ds.stages : [], showAllNames: false
    });
  }
  return tracks;
}

function noteToneColor(tone) {
  const t = String(tone || 'info').toLowerCase();
  if (t === 'warn' || t === 'warning') return 'var(--jfs-warn)';
  if (t === 'error' || t === 'err') return 'var(--jfs-err)';
  if (t === 'ok' || t === 'success') return 'var(--jfs-ok)';
  return 'var(--jfs-primary)';
}

function renderStageNoteCallout(x, y, r, note) {
  if (!note || (!note.text && !note.title)) return '';
  const col = noteToneColor(note.tone);
  const title = note.title ? String(note.title).trim() : '';
  const rawText = note.text ? String(note.text).trim() : '';
  const showTitle = title.length > 0;
  const clip = (s, max) => (s.length > max ? `${s.slice(0, max - 1)}…` : s);
  const titleShown = showTitle ? clip(title, 26) : '';
  const textShown = rawText ? clip(rawText, 30) : '';

  const maxChars = Math.max(titleShown.length, textShown.length, 10);
  const boxW = Math.max(112, Math.min(204, Math.round(maxChars * 5.9 + 28)));
  const boxH = showTitle && textShown ? 34 : 22;
  const boxX = Math.round(x - boxW / 2);
  const pointerBaseY = y - r - 23;
  const boxY = pointerBaseY - 6 - boxH;
  const fullTip = [title, rawText].filter(Boolean).join(' — ');

  return `<g class="jfs-note-callout" data-tip="${escapeXml(fullTip)}">
    <rect x="${boxX}" y="${boxY}" width="${boxW}" height="${boxH}" rx="9" fill="var(--jfs-card)" stroke="${col}" stroke-opacity="0.65" stroke-width="1.2"/>
    <rect x="${boxX}" y="${boxY}" width="${boxW}" height="${boxH}" rx="9" fill="${col}" fill-opacity="0.09"/>
    <rect x="${boxX + 4}" y="${boxY + 4}" width="3.5" height="${boxH - 8}" rx="1.75" fill="${col}"/>
    <path d="M${x - 4.5} ${boxY + boxH} Q${x} ${boxY + boxH + 5.5} ${x} ${pointerBaseY} Q${x} ${boxY + boxH + 5.5} ${x + 4.5} ${boxY + boxH}" fill="var(--jfs-card)" stroke="${col}" stroke-opacity="0.65" stroke-width="1.1" stroke-linejoin="round"/>
    ${showTitle && textShown ? `
      <text x="${boxX + 13}" y="${boxY + 13.5}" fill="${col}" font-size="9.5" font-weight="700">${escapeXml(titleShown)}</text>
      <text x="${boxX + 13}" y="${boxY + 26.5}" fill="var(--jfs-fg)" font-size="9.5" font-family="var(--jfs-font-mono)">${escapeXml(textShown)}</text>
    ` : `
      <text x="${boxX + 13}" y="${boxY + 14.5}" fill="${col}" font-size="9.5" font-weight="600">${escapeXml(textShown || titleShown)}</text>
    `}
  </g>`;
}

function renderTrunkSegment(x1, x2, yMain, prevStatus, nextStatus) {
  if (x2 <= x1 + 2) return '';
  const nextSt = normalizeStatus(nextStatus), prevSt = normalizeStatus(prevStatus);
  let stroke = 'var(--jfs-ok)', opacity = '0.45', cls = '', width = 4;
  if (nextSt === 'RUNNING') { stroke = 'var(--jfs-primary)'; opacity = '1'; cls = 'jfs-rail-running'; }
  else if (prevSt === 'FAILED' || prevSt === 'ABORTED' || nextSt === 'SKIPPED') { stroke = 'var(--jfs-border)'; opacity = '0.45'; width = 3; }
  else if (prevSt === 'UNSTABLE') { stroke = 'var(--jfs-warn)'; opacity = '0.55'; }

  let out = `<line x1="${x1}" y1="${yMain}" x2="${x2}" y2="${yMain}" stroke="${stroke}" stroke-opacity="${opacity}" stroke-width="${width}" stroke-linecap="round"${cls ? ` class="${cls}"` : ''}/>`;
  if (x2 - x1 >= 44) {
    const mx = (x1 + x2) / 2;
    out += `<g stroke="var(--jfs-muted)" stroke-width="1.7" fill="none" opacity="0.65" stroke-linecap="round" stroke-linejoin="round"><path d="M${(mx - 4).toFixed(1)} ${yMain - 4.5}l4.5 4.5-4.5 4.5 M${(mx + 2).toFixed(1)} ${yMain - 4.5}l4.5 4.5-4.5 4.5"/></g>`;
  }
  return out;
}

function downstreamBadgeColors(st) {
  if (st === 'FAILED' || st === 'ABORTED') return { stroke: 'var(--jfs-err)', text: 'var(--jfs-err)' };
  if (st === 'UNSTABLE') return { stroke: 'var(--jfs-warn)', text: 'var(--jfs-warn)' };
  if (st === 'RUNNING') return { stroke: 'var(--jfs-primary)', text: 'var(--jfs-primary)' };
  return { stroke: 'var(--jfs-border)', text: 'var(--jfs-muted)' };
}

function renderHubBranches(hubX, yMain, ySep, stage, tracks, hasNext, safeUrlResolver) {
  const hubRightX = hubX + 20;
  const trackStartX = hubRightX + FORK_SPAN;
  const badgeX = trackStartX + 6;
  const maxLabelLen = Math.max(10, ...tracks.map((t) => Math.min(26, t.label.length)));
  const badgeW = Math.max(104, Math.min(188, Math.round(maxLabelLen * 6.5 + 18)));
  const { colX, trackEndX } = computeBranchColumns(tracks, badgeX + badgeW);
  const joinX = trackEndX + FORK_SPAN;
  const overflowCount = stage.overflowCount || 0;
  const dsCount = Array.isArray(stage.downstream) ? stage.downstream.length : 0;

  let bunkersSvg = '', railsSvg = '', pillSvg = '', badgesSvg = '', nodesSvg = '', maxY = yMain, bunkerRight = 0;
  if (dsCount > 0) {
    const hubColor = statusColor(normalizeStatus(stage.status));
    const pillText = `DOWNSTREAM · ${stage.name || 'Stage'} (${dsCount})`;
    const pillW = Math.max(140, Math.round(pillText.length * 6.4 + 22));
    const boxX = hubRightX + 2;
    const boxW = Math.max((joinX - 10) - boxX, pillW + 32);
    bunkerRight = boxX + boxW;
    const boxY = ySep - 6;
    const boxH = 46 + (dsCount - 1) * DELTA_DOWNSTREAM + 50 + (overflowCount > 0 ? 22 : 0);
    bunkersSvg = `<rect x="${boxX}" y="${boxY}" width="${boxW}" height="${boxH}" rx="12" fill="var(--jfs-bg)" fill-opacity="0.88" stroke="${hubColor}" stroke-opacity="0.55" stroke-width="1.5"/>`;
    pillSvg = `<g aria-hidden="true">
      <rect x="${boxX + 16}" y="${boxY - 11}" width="${pillW}" height="22" rx="6" fill="var(--jfs-card)" stroke="${hubColor}" stroke-opacity="0.75" stroke-width="1.3"/>
      <text x="${boxX + 16 + pillW / 2}" y="${boxY + 3.5}" text-anchor="middle" fill="${hubColor}" font-size="9.5" font-weight="700" letter-spacing="0.04em">${escapeXml(pillText)}</text>
    </g>`;
  }

  if (hasNext && !tracks.some((t) => t.dy === 0)) {
    railsSvg += `<line x1="${hubRightX}" y1="${yMain}" x2="${joinX}" y2="${yMain}" stroke="var(--jfs-border)" stroke-width="2" stroke-dasharray="5 5" opacity="0.55"/>`;
  }

  const ordered = tracks.map((t, idx) => ({ t, idx })).sort((a, b) => Math.abs(b.t.dy) - Math.abs(a.t.dy) || b.idx - a.idx);
  for (const { t: tr, idx: i } of ordered) {
    const branchY = tr.branchY;
    if (branchY > maxY) maxY = branchY;
    const dst = normalizeStatus(tr.status);
    const col = statusColor(dst);
    const isRunning = dst === 'RUNNING';
    const d = buildBranchPath(hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext);
    railsSvg += `<path d="${d}" fill="none" stroke="${col}" stroke-opacity="${dst === 'SUCCESS' ? '0.48' : isRunning ? '1' : '0.72'}" stroke-width="3.5" stroke-linejoin="round" stroke-linecap="round"${isRunning ? ' class="jfs-rail-running"' : ''}/>`;

    const badgeText = tr.label.length > 26
      ? (tr.kind === 'downstream' ? `${tr.label.slice(0, 23)}… ↗` : `${tr.label.slice(0, 25)}…`)
      : tr.label;
    const badgeTip = tr.restricted ? 'Restricted downstream job (no READ permission)'
      : buildTip(tr.label, tr.status, formatDuration(tr.durationMillis), tr.kind === 'parallel' ? 'parallel branch' : 'open downstream build');
    const safeHref = !tr.restricted && tr.buildUrl && safeUrlResolver ? safeUrlResolver(tr.buildUrl) : null;
    const { stroke: badgeStroke, text: badgeFillText } = tr.kind === 'downstream'
      ? downstreamBadgeColors(dst)
      : { stroke: dst === 'SUCCESS' ? 'var(--jfs-border)' : col, text: dst === 'FAILED' || dst === 'ABORTED' ? 'var(--jfs-err)' : dst === 'SUCCESS' ? 'var(--jfs-muted)' : 'var(--jfs-fg)' };

    const badgeInner = `<g data-tip="${escapeXml(badgeTip)}">
      <rect x="${badgeX}" y="${branchY - 12}" width="${badgeW}" height="24" rx="6" fill="var(--jfs-bg)" stroke="${badgeStroke}" stroke-opacity="0.7" stroke-width="1.5"/>
      <text x="${(badgeX + badgeW / 2).toFixed(1)}" y="${branchY + 3.5}" text-anchor="middle" fill="${badgeFillText}" font-size="10.5" font-family="var(--jfs-font-mono)" font-weight="600">${escapeXml(badgeText)}</text>
    </g>`;
    badgesSvg += safeHref ? `<a href="${escapeXml(safeHref)}" target="_blank" rel="noopener noreferrer">${badgeInner}</a>` : badgeInner;

    for (let c = 0; c < tr.stages.length; c += 1) {
      const cs = tr.stages[c];
      const cst = normalizeStatus(cs.status);
      const cr = (cst === 'FAILED' || cst === 'ABORTED' || cst === 'UNSTABLE' || cst === 'RUNNING') ? 11 : R_CHILD;
      const durText = cst === 'RUNNING' ? `${formatDuration(cs.durationMillis)}…` : formatDuration(cs.durationMillis);
      const nestedDs = Array.isArray(cs.downstream) ? cs.downstream.length : 0;
      const tipParts = [cs.nodeName ? `node: ${cs.nodeName}` : '', nestedDs > 0 ? `${nestedDs} downstream` : '', cs.errorSummary || ''].filter(Boolean).join(' · ');
      nodesSvg += renderStageNode({
        x: colX[c], y: branchY, r: cr, status: cs.status, iconHint: cs.iconHint,
        name: cs.name, durationText: durText, errorSummary: cs.errorSummary,
        tip: buildTip(cs.name, cs.status, durText, tipParts),
        jobFullName: tr.jobFullName, buildNumber: tr.buildNumber, nodeId: cs.nodeId || '',
        showName: tr.showAllNames || i === 0 || cst !== 'SUCCESS'
      }) + renderStageNoteCallout(colX[c], branchY, cr, cs.note);
    }
  }

  const vertX1 = hubRightX + ARC_R, vertX2 = trackEndX + ARC_R;
  const chevCol = statusColor(worstStatus(tracks));
  const maxPosDy = Math.max(0, ...tracks.map((t) => t.dy));
  const maxNegDy = Math.max(0, ...tracks.map((t) => -t.dy));
  let chevronsSvg = `<g stroke="${chevCol}" stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round">`;
  if (maxPosDy >= 58) {
    const cy = yMain + 36;
    chevronsSvg += `<path d="M${vertX1 - 4.5} ${cy}l4.5 4.5 4.5-4.5 M${vertX1 - 4.5} ${cy + 6}l4.5 4.5 4.5-4.5"/>`;
    if (hasNext) chevronsSvg += `<path d="M${vertX2 - 4.5} ${cy + 10}l4.5-4.5 4.5 4.5 M${vertX2 - 4.5} ${cy + 4}l4.5-4.5 4.5 4.5"/>`;
  }
  if (maxNegDy >= 58) {
    const cy = yMain - 36;
    chevronsSvg += `<path d="M${vertX1 - 4.5} ${cy}l4.5-4.5 4.5 4.5 M${vertX1 - 4.5} ${cy - 6}l4.5-4.5 4.5 4.5"/>`;
    if (hasNext) chevronsSvg += `<path d="M${vertX2 - 4.5} ${cy - 10}l4.5 4.5 4.5-4.5 M${vertX2 - 4.5} ${cy - 4}l4.5 4.5 4.5-4.5"/>`;
  }
  chevronsSvg += '</g>';

  if (overflowCount > 0) {
    badgesSvg += `<text x="${badgeX}" y="${maxY + 34}" fill="var(--jfs-muted)" font-size="10" font-weight="600">+${Number(overflowCount)} more downstream</text>`;
  }
  return {
    bunkersSvg,
    branchesSvg: railsSvg + chevronsSvg + pillSvg + badgesSvg + nodesSvg,
    endX: hasNext ? joinX : trackEndX,
    bunkerRight
  };
}

function resolveArgoAnchorIndex(stages, argoStageName) {
  const needle = String(argoStageName || '').trim().toLowerCase();
  if (needle) {
    for (let i = stages.length - 1; i >= 0; i -= 1) if (String(stages[i].name || '').trim().toLowerCase() === needle) return i;
  }
  for (let i = stages.length - 1; i >= 0; i -= 1) if (/argo/i.test(stages[i].name || '')) return i;
  return stages.length - 1;
}

export function renderSubwaySvg(run, hubOverrides, safeUrlResolver, hubMode = 'auto') {
  const stages = Array.isArray(run && run.stages) ? run.stages : [];
  if (stages.length === 0) {
    const emptyMsg = (run && (run.queued || normalizeStatus(run.status) === 'QUEUED'))
      ? `Queued${run.queueWhy ? `: ${String(run.queueWhy).slice(0, 64)}` : '...'}`
      : 'No stage graph data recorded for this run.';
    return `<svg viewBox="0 0 420 112" width="420" height="112" role="img" aria-label="No stages">
      <text x="16" y="60" fill="var(--jfs-muted)" font-size="12">${escapeXml(emptyMsg)}</text>
    </svg>`;
  }

  let maxParallelAbove = 0, maxParallelBelow = 0, hasExpandedDownstream = false, maxDownstreamRows = 0, hasOverflow = false;
  let hasMainNote = false;
  const stageMeta = stages.map((st, idx) => {
    if (st.note && (st.note.text || st.note.title)) hasMainNote = true;
    const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
    const ds = Array.isArray(st.downstream) ? st.downstream : [];
    const isHub = pbs.length > 0 || ds.length > 0;
    const expanded = isHub && isHubExpanded(run.uid, st, idx, hubOverrides, hubMode);
    if (expanded) {
      const hasParallelTopNote = pbs.some((pb) => Array.isArray(pb.stages) && pb.stages.some((cs) => cs.note && (cs.note.text || cs.note.title)));
      for (const dy of parallelOffsets(pbs.length)) {
        const extra = (dy < 0 && hasParallelTopNote) ? 42 : 0;
        if (dy < 0 && (-dy + extra) > maxParallelAbove) maxParallelAbove = -dy + extra;
        if (dy > 0 && dy > maxParallelBelow) maxParallelBelow = dy;
      }
      if (ds.length > 0) {
        hasExpandedDownstream = true;
        if (ds.length > maxDownstreamRows) maxDownstreamRows = ds.length;
        if (st.overflowCount > 0) hasOverflow = true;
      }
    }
    return { isHub, expanded };
  });

  const argoExpanded = run && run.argoCd ? isArgoExpanded(run.uid, hubOverrides, hubMode) : true;
  const argoHalfH = run && run.argoCd ? computeArgoTailSize(run.argoCd, argoExpanded).halfH : 0;
  const yMain = Math.max(58, maxParallelAbove + 52, hasMainNote ? 92 : 58, argoHalfH + 20);
  const ySep = yMain + Math.max(66, maxParallelBelow + 48);
  let curX = Math.max(56, Math.round(stageLabelSpan(stages[0].name, stages[0].note) / 2) + 10);
  let maxX = curX, maxBunkerRight = 0, argoRightX = 0, argoBottomY = 0;
  let bunkersSvg = '', trunkSvg = '', branchesSvg = '', nodesSvg = '', argoSvg = '';
  const argoAnchorIndex = (run && run.argoCd) ? resolveArgoAnchorIndex(stages, run.argoStageName) : -1;

  for (let i = 0; i < stages.length; i += 1) {
    const stage = stages[i];
    const { isHub, expanded } = stageMeta[i];
    const hasNext = i < stages.length - 1;
    const durText = normalizeStatus(stage.status) === 'RUNNING' ? `${formatDuration(stage.durationMillis)}…` : formatDuration(stage.durationMillis);
    let stageRightEdge = curX + R_REGULAR + 2;

    if (isHub) {
      if (curX > maxX) maxX = curX;
      const tracks = buildStageTracks(run, stage, yMain, ySep);
      const hasParallel = Array.isArray(stage.parallelBranches) && stage.parallelBranches.length > 0;
      const hubType = stage.iconHint === 'sca' ? 'sca' : stage.iconHint === 'argo' ? 'argo' : (hasParallel ? 'parallel' : 'argo');
      const unit = hasParallel && (!stage.downstream || !stage.downstream.length) ? 'branch' : 'build job';
      const tip = buildTip(`${stage.name} (${tracks.length} ${unit}${tracks.length > 1 ? (unit === 'branch' ? 'es' : 's') : ''})`, stage.status, durText, 'click to toggle branches');

      nodesSvg += renderHubNode({
        x: curX, y: yMain, hubType, status: stage.status, name: stage.name,
        durationText: durText, errorSummary: stage.errorSummary,
        downstreamCount: tracks.length, expanded, hubId: `${run.uid}::${stage.nodeId || i}`, tip
      }) + renderStageNoteCallout(curX, yMain, R_HUB, stage.note);

      if (expanded) {
        const br = renderHubBranches(curX, yMain, ySep, stage, tracks, hasNext, safeUrlResolver);
        bunkersSvg += br.bunkersSvg; branchesSvg += br.branchesSvg;
        if (br.endX > maxX) maxX = br.endX;
        if (br.bunkerRight > maxBunkerRight) maxBunkerRight = br.bunkerRight;
        stageRightEdge = br.endX;
      } else stageRightEdge = curX + R_HUB + 2;
    } else {
      const stageExtra = [stage.nodeName ? `node: ${stage.nodeName}` : '', stage.errorSummary || ''].filter(Boolean).join(' · ');
      nodesSvg += renderStageNode({
        x: curX, y: yMain, r: R_REGULAR, status: stage.status, iconHint: stage.iconHint,
        name: stage.name, durationText: durText, errorSummary: stage.errorSummary,
        tip: buildTip(stage.name, stage.status, durText, stageExtra),
        jobFullName: run.jobFullName || '', buildNumber: run.buildNumber ?? '', nodeId: stage.nodeId || ''
      }) + renderStageNoteCallout(curX, yMain, R_REGULAR, stage.note);
      if (curX > maxX) maxX = curX;
    }

    if (i === argoAnchorIndex) {
      const minBoxX = Math.max(stageRightEdge + 14, maxX + 18, maxBunkerRight + 24);
      const argoTail = renderArgoInlineTail(run.argoCd, stageRightEdge, yMain, minBoxX, { expanded: argoExpanded, hubId: `${run.uid}::argo` });
      argoSvg = argoTail.svg;
      argoRightX = argoTail.rightX;
      argoBottomY = argoTail.bottomY;
      if (argoTail.rightX > maxX) maxX = argoTail.rightX;
      if (hasNext) {
        const nextIsHub = stageMeta[i + 1].isHub;
        const nextX = argoTail.rightX + Math.max(46, Math.round(stageLabelSpan(stages[i + 1].name, stages[i + 1].note) / 2) + 14);
        trunkSvg += renderTrunkSegment(argoTail.rightX, nextX - (nextIsHub ? R_HUB : R_REGULAR) - 2, yMain, stage.status, stages[i + 1].status);
        curX = nextX;
      }
    } else if (hasNext) {
      const nextIsHub = stageMeta[i + 1].isHub;
      const nextX = (isHub && expanded)
        ? stageRightEdge + Math.max(34, Math.round(stageLabelSpan(stages[i + 1].name, stages[i + 1].note) / 2) + 8)
        : curX + stepBetweenNames(stage.name, stages[i + 1].name, isHub ? 8 : (nextIsHub ? 4 : 0), stage.note, stages[i + 1].note);
      trunkSvg += renderTrunkSegment(stageRightEdge, nextX - (nextIsHub ? R_HUB : R_REGULAR) - 2, yMain, stage.status, stages[i + 1].status);
      curX = nextX;
    }
  }

  const baseRight = Math.max(maxX + 96, maxBunkerRight + 24);
  const svgWidth = Math.max(480, Math.ceil(Math.max(baseRight, argoRightX + 24)));
  const baseHeight = hasExpandedDownstream
    ? (ySep - 6) + 46 + (maxDownstreamRows - 1) * DELTA_DOWNSTREAM + 50 + (hasOverflow ? 22 : 0) + 18
    : yMain + Math.max(66, maxParallelBelow + 58);
  const svgHeight = Math.max(baseHeight, argoBottomY + 18);

  return `<svg viewBox="0 0 ${svgWidth} ${svgHeight}" width="${svgWidth}" height="${svgHeight}" role="img" aria-label="Pipeline stages">
    ${bunkersSvg}${trunkSvg}${branchesSvg}${nodesSvg}${argoSvg}
  </svg>`;
}
