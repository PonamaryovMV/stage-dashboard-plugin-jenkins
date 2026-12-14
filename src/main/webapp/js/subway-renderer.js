/**
 * Mathematical SVG Subway Graph renderer for Jenkins Fleet Stages.
 * Variant 3 Option C: Upper/Center Deck for Main Trunk + Symmetric Parallel
 * Diamond Fork, and Dedicated Local Sub-Deck Bunker per Downstream Hub.
 */

import { escapeXml, normalizeStatus, statusColor, renderStageNode, renderHubNode } from './icon-pack-c.js';
import { computeArgoTailSize, renderArgoInlineTail } from './subway-argo.js';
import {
  R_REGULAR, R_CHILD, R_HUB, ARC_R, FORK_SPAN, DELTA_DOWNSTREAM, HALF_ROW,
  formatDuration, stageLabelSpan, stepBetweenNames,
  buildTip, worstStatus, isHubExpanded, isArgoExpanded,
  buildBranchPath, computeBranchColumns,
  buildParallelTrackDescriptors, buildDownstreamTrackDescriptors, measureTrackGroup
} from './subway-geometry.js';

export { formatDuration, isHubExpanded, isArgoExpanded };

function buildStageTracks(stage, yMain, ySep, pbGroup) {
  const tracks = [];
  if (pbGroup && Array.isArray(pbGroup.tracks)) {
    for (const pt of pbGroup.tracks) {
      tracks.push({ ...pt, branchY: yMain + pt.dy });
    }
  }

  const dsTracks = buildDownstreamTrackDescriptors(stage.downstream);
  for (let j = 0; j < dsTracks.length; j += 1) {
    const branchY = ySep + 46 + j * DELTA_DOWNSTREAM;
    tracks.push({ ...dsTracks[j], branchY, dy: branchY - yMain, stageLayouts: null });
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

function buildTrackRailSvg(hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext, col, opacity, isRunning, skipSpans) {
  const cls = isRunning ? ' class="jfs-rail-running"' : '';
  const attrs = `fill="none" stroke="${col}" stroke-opacity="${opacity}" stroke-width="3.5" stroke-linejoin="round" stroke-linecap="round"${cls}`;
  if (!skipSpans || skipSpans.length === 0) {
    const d = buildBranchPath(hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext);
    return `<path d="${d}" ${attrs}/>`;
  }
  const dy = branchY - yMain;
  const vertX1 = hubRightX + ARC_R;
  const vertX2 = trackEndX + ARC_R;
  const firstGap = skipSpans[0];
  let out = '';

  let dIn;
  if (dy === 0) {
    dIn = `M ${hubRightX} ${yMain} L ${firstGap.start} ${yMain}`;
  } else if (Math.abs(dy) < FORK_SPAN) {
    dIn = `M ${hubRightX} ${yMain} C ${vertX1} ${yMain}, ${trackStartX - ARC_R} ${branchY}, ${trackStartX} ${branchY} L ${firstGap.start} ${branchY}`;
  } else if (dy > 0) {
    dIn = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 1 ${vertX1} ${yMain + ARC_R} L ${vertX1} ${branchY - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${trackStartX} ${branchY} L ${firstGap.start} ${branchY}`;
  } else {
    dIn = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 0 ${vertX1} ${yMain - ARC_R} L ${vertX1} ${branchY + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${trackStartX} ${branchY} L ${firstGap.start} ${branchY}`;
  }
  out += `<path d="${dIn}" ${attrs}/>`;

  for (let s = 0; s < skipSpans.length; s += 1) {
    const segStart = skipSpans[s].end;
    const isLast = s === skipSpans.length - 1;
    const segEnd = isLast ? trackEndX : skipSpans[s + 1].start;
    if (isLast && hasNext) {
      let dOut;
      if (dy === 0) {
        dOut = `M ${segStart} ${yMain} L ${joinX} ${yMain}`;
      } else if (Math.abs(dy) < FORK_SPAN) {
        dOut = `M ${segStart} ${branchY} L ${trackEndX} ${branchY} C ${vertX2} ${branchY}, ${joinX - ARC_R} ${yMain}, ${joinX} ${yMain}`;
      } else if (dy > 0) {
        dOut = `M ${segStart} ${branchY} L ${trackEndX} ${branchY} A ${ARC_R} ${ARC_R} 0 0 0 ${vertX2} ${branchY - ARC_R} L ${vertX2} ${yMain + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${joinX} ${yMain}`;
      } else {
        dOut = `M ${segStart} ${branchY} L ${trackEndX} ${branchY} A ${ARC_R} ${ARC_R} 0 0 1 ${vertX2} ${branchY + ARC_R} L ${vertX2} ${yMain - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${joinX} ${yMain}`;
      }
      out += `<path d="${dOut}" ${attrs}/>`;
    } else if (segEnd > segStart) {
      out += `<line x1="${segStart}" y1="${branchY}" x2="${segEnd}" y2="${branchY}" ${attrs}/>`;
    }
  }
  return out;
}

function renderTracksBlock(hubX, yMain, tracks, colX, badgeX, badgeW, trackStartX, trackEndX, joinX, hasNext, ctx, safeUrlResolver, depth) {
  const hubRightX = hubX + 20;
  let railsSvg = '', badgesSvg = '', nodesSvg = '', maxY = yMain;

  if (hasNext && !tracks.some((t) => t.dy === 0)) {
    railsSvg += `<line x1="${hubRightX}" y1="${yMain}" x2="${joinX}" y2="${yMain}" stroke="var(--jfs-border)" stroke-width="2" stroke-dasharray="5 5" opacity="0.55"/>`;
  }

  const ordered = tracks.map((t, idx) => ({ t, idx })).sort((a, b) => Math.abs(b.t.dy) - Math.abs(a.t.dy) || b.idx - a.idx);
  for (const { t: tr, idx: i } of ordered) {
    const branchY = tr.branchY !== undefined ? tr.branchY : (yMain + tr.dy);
    if (branchY > maxY) maxY = branchY;
    const dst = normalizeStatus(tr.status);
    const col = statusColor(dst);
    const isRunning = dst === 'RUNNING';

    const skipSpans = [];
    for (let c = 0; c < tr.stages.length; c += 1) {
      const sl = tr.stageLayouts && tr.stageLayouts[c];
      if (sl && sl.expanded && sl.subGroup) {
        skipSpans.push({ start: colX[c] + 20, end: colX[c] + sl.subGroup.relJoinX });
      }
    }
    railsSvg += buildTrackRailSvg(
      hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext,
      col, dst === 'SUCCESS' ? '0.48' : isRunning ? '1' : '0.72', isRunning, skipSpans
    );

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
      const sl = tr.stageLayouts && tr.stageLayouts[c];
      const durText = cst === 'RUNNING' ? `${formatDuration(cs.durationMillis)}…` : formatDuration(cs.durationMillis);

      if (sl && sl.isHub) {
        const hasParallel = Array.isArray(cs.parallelBranches) && cs.parallelBranches.length > 0;
        const pbLen = hasParallel ? cs.parallelBranches.length : 0;
        const dsLen = Array.isArray(cs.downstream) ? cs.downstream.length : 0;
        const count = pbLen + dsLen;
        const hubType = cs.iconHint === 'sca' ? 'sca' : cs.iconHint === 'argo' ? 'argo' : (hasParallel ? 'parallel' : 'argo');
        const unit = hasParallel && dsLen === 0 ? 'branch' : 'build job';
        const tip = buildTip(`${cs.name} (${count} ${unit}${count > 1 ? (unit === 'branch' ? 'es' : 's') : ''})`, cs.status, durText, 'click to toggle branches');
        const hubId = `${ctx.run.uid}::${cs.nodeId || `${depth}:${i}:${c}`}`;

        nodesSvg += renderHubNode({
          x: colX[c], y: branchY, hubType, status: cs.status, name: cs.name,
          durationText: durText, errorSummary: cs.errorSummary,
          downstreamCount: count, expanded: sl.expanded, hubId, tip
        }) + renderStageNoteCallout(colX[c], branchY, R_HUB, cs.note);

        if (sl.expanded && sl.subGroup) {
          const sg = sl.subGroup;
          const subHubRightX = colX[c] + 20;
          const subTrackStartX = subHubRightX + FORK_SPAN;
          const subBadgeX = subTrackStartX + 6;
          const subColX = sg.relColX.map((rx) => colX[c] + rx);
          const subTrackEndX = colX[c] + sg.relTrackEndX;
          const subJoinX = colX[c] + sg.relJoinX;
          const subTracks = sg.tracks.map((st) => ({ ...st, branchY: branchY + st.dy }));
          const subRes = renderTracksBlock(
            colX[c], branchY, subTracks, subColX, subBadgeX, sg.badgeW,
            subTrackStartX, subTrackEndX, subJoinX, true, ctx, safeUrlResolver, depth + 1
          );
          railsSvg += subRes.railsSvg;
          badgesSvg += subRes.badgesSvg;
          nodesSvg += subRes.nodesSvg;
          if (subRes.maxY > maxY) maxY = subRes.maxY;
        }
      } else {
        const cr = (cst === 'FAILED' || cst === 'ABORTED' || cst === 'UNSTABLE' || cst === 'RUNNING') ? 11 : R_CHILD;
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

  return { railsSvg: railsSvg + chevronsSvg, badgesSvg, nodesSvg, maxY };
}

function renderHubBranches(hubX, yMain, ySep, stage, tracks, hasNext, ctx, safeUrlResolver) {
  const hubRightX = hubX + 20;
  const trackStartX = hubRightX + FORK_SPAN;
  const badgeX = trackStartX + 6;
  const maxLabelLen = Math.max(10, ...tracks.map((t) => Math.min(26, t.label.length)));
  const badgeW = Math.max(104, Math.min(188, Math.round(maxLabelLen * 6.5 + 18)));
  const { colX, trackEndX } = computeBranchColumns(tracks, badgeX + badgeW);
  const joinX = trackEndX + FORK_SPAN;
  const overflowCount = stage.overflowCount || 0;
  const dsCount = Array.isArray(stage.downstream) ? stage.downstream.length : 0;

  let bunkersSvg = '', pillSvg = '', bunkerRight = 0;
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

  const block = renderTracksBlock(
    hubX, yMain, tracks, colX, badgeX, badgeW,
    trackStartX, trackEndX, joinX, hasNext, ctx, safeUrlResolver, 1
  );
  let overflowSvg = '';
  if (overflowCount > 0) {
    overflowSvg = `<text x="${badgeX}" y="${block.maxY + 34}" fill="var(--jfs-muted)" font-size="10" font-weight="600">+${Number(overflowCount)} more downstream</text>`;
  }
  return {
    bunkersSvg,
    branchesSvg: block.railsSvg + pillSvg + block.badgesSvg + overflowSvg + block.nodesSvg,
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

  const ctx = { run, hubOverrides, hubMode };
  let maxParallelAbove = 0, maxParallelBelow = 0, hasExpandedDownstream = false, maxDownstreamRows = 0, hasOverflow = false;
  let hasMainNote = false;
  const stageMeta = stages.map((st, idx) => {
    if (st.note && (st.note.text || st.note.title)) hasMainNote = true;
    const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
    const ds = Array.isArray(st.downstream) ? st.downstream : [];
    const isHub = pbs.length > 0 || ds.length > 0;
    const expanded = isHub && isHubExpanded(run.uid, st, idx, hubOverrides, hubMode);
    let pbGroup = null;
    if (expanded) {
      if (pbs.length > 0) {
        pbGroup = measureTrackGroup(buildParallelTrackDescriptors(run, pbs), ctx, 1, true);
        const aboveNeed = Math.max(0, pbGroup.above - HALF_ROW);
        const belowNeed = Math.max(0, pbGroup.below - HALF_ROW);
        if (aboveNeed > maxParallelAbove) maxParallelAbove = aboveNeed;
        if (belowNeed > maxParallelBelow) maxParallelBelow = belowNeed;
      }
      if (ds.length > 0) {
        hasExpandedDownstream = true;
        if (ds.length > maxDownstreamRows) maxDownstreamRows = ds.length;
        if (st.overflowCount > 0) hasOverflow = true;
      }
    }
    return { isHub, expanded, pbGroup };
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
    const { isHub, expanded, pbGroup } = stageMeta[i];
    const hasNext = i < stages.length - 1;
    const durText = normalizeStatus(stage.status) === 'RUNNING' ? `${formatDuration(stage.durationMillis)}…` : formatDuration(stage.durationMillis);
    let stageRightEdge = curX + R_REGULAR + 2;

    if (isHub) {
      if (curX > maxX) maxX = curX;
      const tracks = buildStageTracks(stage, yMain, ySep, pbGroup);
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
        const br = renderHubBranches(curX, yMain, ySep, stage, tracks, hasNext, ctx, safeUrlResolver);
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
