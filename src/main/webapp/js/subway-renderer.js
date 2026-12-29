/**
 * Mathematical SVG Subway Graph renderer for Jenkins Fleet Stages.
 * Variant 3 Option C: Upper/Center Deck for Main Trunk + Symmetric Parallel
 * Diamond Fork, and Dedicated Local Sub-Deck Bunker per Downstream Hub.
 */

import { escapeXml, normalizeStatus, statusColor, renderStageNode, renderHubNode, renderTerminalNode, labelExtraAbove } from './icon-pack-c.js';
import { computeArgoTailSize, renderArgoInlineTail } from './subway-argo.js';
import {
  R_REGULAR, R_CHILD, R_HUB, ARC_R, FORK_SPAN, HALF_ROW,
  DEFAULT_PARALLEL_COLLAPSE_THRESHOLD,
  formatDuration, formatDownstreamLabel, stageLabelSpan, stepBetweenNames,
  buildTip, worstStatus, isHubExpanded, isArgoExpanded,
  buildBranchPath, computeBranchColumns, trackBadgeWidth,
  buildHubTrackDescriptors, formatParallelSummaryLabel, parallelSummaryPillWidth, measureTrackGroup,
  hasRunWaitBadge, hasWaitBadge, runWaitStageObj, waitBadgeLabel, waitLeadWidth, formatWaitTooltip, stageWorkDurationMillis
} from './subway-geometry.js';

export { formatDuration, isHubExpanded, isArgoExpanded };

function buildStageTracks(yMain, trackGroup) {
  if (!trackGroup || !Array.isArray(trackGroup.tracks)) return [];
  return trackGroup.tracks.map((t) => ({ ...t, branchY: yMain + t.dy }));
}

function noteToneColor(tone) {
  const t = String(tone || 'info').toLowerCase();
  if (t === 'warn' || t === 'warning') return 'var(--jfs-warn)';
  if (t === 'error' || t === 'err') return 'var(--jfs-err)';
  if (t === 'ok' || t === 'success') return 'var(--jfs-ok)';
  return 'var(--jfs-primary)';
}

function renderStageNoteCallout(x, y, r, note, labelExtra = 0) {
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
  const pointerBaseY = y - r - 23 - labelExtra;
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

const R_TERMINAL = 8;

function renderNeutralRail(x1, x2, yMain) {
  if (x2 <= x1 + 2) return '';
  return `<line x1="${x1}" y1="${yMain}" x2="${x2}" y2="${yMain}" stroke="var(--jfs-border)" stroke-opacity="0.7" stroke-width="3" stroke-linecap="round"/>`;
}

function renderWaitLeadSegment(x1, x2, y, stage, i18n = {}) {
  if (x2 <= x1 + 2 || !hasWaitBadge(stage)) return '';
  const cls = stage.waiting ? ' class="jfs-wait-rail-active"' : '';
  const rail = `<line x1="${x1}" y1="${y}" x2="${x2}" y2="${y}" stroke="var(--jfs-warn)" stroke-opacity="0.88" stroke-width="3" stroke-dasharray="5 4" stroke-linecap="round"${cls}/>`;
  const label = waitBadgeLabel(stage);
  const pillW = Math.max(54, Math.min(96, Math.round(label.length * 6.0 + 18)));
  const mx = Math.round((x1 + x2) / 2);
  const px = Math.round(mx - pillW / 2);
  const tip = formatWaitTooltip(stage, i18n);
  const rawTarget = stage.waitTarget ? String(stage.waitTarget).trim() : '';
  const targetShown = rawTarget.length > 14 ? `${rawTarget.slice(0, 13)}…` : rawTarget;
  const targetSvg = targetShown
    ? `<text x="${mx}" y="${y + 20}" text-anchor="middle" fill="var(--jfs-muted)" font-size="8.5" font-family="var(--jfs-font-mono)">${escapeXml(targetShown)}</text>`
    : '';
  return `${rail}<g class="jfs-wait-badge" data-tip="${escapeXml(tip)}">
    <rect x="${px}" y="${y - 9}" width="${pillW}" height="18" rx="9" fill="var(--jfs-card)" stroke="var(--jfs-warn)" stroke-opacity="0.88" stroke-width="1.4"/>
    <text x="${mx}" y="${y + 3.2}" text-anchor="middle" fill="var(--jfs-warn)" font-size="9.5" font-family="var(--jfs-font-mono)" font-weight="700">${escapeXml(label)}</text>
    ${targetSvg}
  </g>`;
}

function renderTrunkSegment(x1, x2, yMain, prevStatus, nextStatus) {
  if (x2 <= x1 + 2) return '';
  const nextSt = normalizeStatus(nextStatus), prevSt = normalizeStatus(prevStatus);
  let stroke = 'var(--jfs-ok)', opacity = '0.45', cls = '', width = 4;
  if (nextSt === 'RUNNING') { stroke = 'var(--jfs-primary)'; opacity = '1'; cls = 'jfs-rail-running'; }
  else if (prevSt === 'ABORTED' || nextSt === 'ABORTED') { stroke = 'var(--jfs-aborted)'; opacity = '0.72'; width = 3.5; }
  else if (prevSt === 'FAILED') { stroke = 'var(--jfs-border)'; opacity = '0.45'; width = 3; }
  else if (prevSt === 'UNSTABLE') { stroke = 'var(--jfs-warn)'; opacity = '0.55'; }
  else if (nextSt === 'SKIPPED') { stroke = 'var(--jfs-border)'; opacity = '0.45'; width = 3; }

  let out = `<line x1="${x1}" y1="${yMain}" x2="${x2}" y2="${yMain}" stroke="${stroke}" stroke-opacity="${opacity}" stroke-width="${width}" stroke-linecap="round"${cls ? ` class="${cls}"` : ''}/>`;
  if (x2 - x1 >= 44) {
    const mx = (x1 + x2) / 2;
    out += `<g stroke="var(--jfs-muted)" stroke-width="1.7" fill="none" opacity="0.65" stroke-linecap="round" stroke-linejoin="round"><path d="M${(mx - 4).toFixed(1)} ${yMain - 4.5}l4.5 4.5-4.5 4.5 M${(mx + 2).toFixed(1)} ${yMain - 4.5}l4.5 4.5-4.5 4.5"/></g>`;
  }
  return out;
}

function downstreamBadgeColors(st) {
  if (st === 'FAILED') return { stroke: 'var(--jfs-err)', text: 'var(--jfs-err)' };
  if (st === 'ABORTED') return { stroke: 'var(--jfs-aborted)', text: 'var(--jfs-aborted)' };
  if (st === 'UNSTABLE') return { stroke: 'var(--jfs-warn)', text: 'var(--jfs-warn)' };
  if (st === 'RUNNING') return { stroke: 'var(--jfs-primary)', text: 'var(--jfs-primary)' };
  return { stroke: 'var(--jfs-border)', text: 'var(--jfs-muted)' };
}

function railPriority(st) {
  if (st === 'RUNNING') return 5;
  if (st === 'FAILED') return 4;
  if (st === 'UNSTABLE') return 3;
  if (st === 'ABORTED') return 2;
  if (st === 'SUCCESS') return 1;
  return 0;
}

function railStrokeColor(st, col) {
  if (st === 'RUNNING') return col;
  const pct = st === 'FAILED' ? 85 : st === 'UNSTABLE' ? 78 : st === 'ABORTED' ? 68 : st === 'SUCCESS' ? 58 : 52;
  return `color-mix(in srgb, ${col} ${pct}%, var(--jfs-card))`;
}

function buildTrackRailSvg(hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext, col, isRunning, skipSpans, splitAt = null) {
  const cls = isRunning ? ' class="jfs-rail-running"' : '';
  const attrs = `fill="none" stroke="${col}" stroke-width="3.5" stroke-linejoin="round" stroke-linecap="round"${cls}`;
  const hasSplit = Boolean(splitAt && Number.isFinite(splitAt.x) && splitAt.afterColor);
  if (hasSplit) {
    const splitX = splitAt.x;
    const afterAttrs = `fill="none" stroke="${splitAt.afterColor}" stroke-width="3.5" stroke-linejoin="round" stroke-linecap="round"`;
    const dy = branchY - yMain;
    const vertX1 = hubRightX + ARC_R;
    const vertX2 = trackEndX + ARC_R;
    let out = '';

    let dIn;
    if (dy === 0) {
      dIn = `M ${hubRightX} ${yMain} L ${trackStartX} ${yMain}`;
    } else if (Math.abs(dy) < FORK_SPAN) {
      dIn = `M ${hubRightX} ${yMain} C ${vertX1} ${yMain}, ${trackStartX - ARC_R} ${branchY}, ${trackStartX} ${branchY}`;
    } else if (dy > 0) {
      dIn = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 1 ${vertX1} ${yMain + ARC_R} L ${vertX1} ${branchY - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${trackStartX} ${branchY}`;
    } else {
      dIn = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 0 ${vertX1} ${yMain - ARC_R} L ${vertX1} ${branchY + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${trackStartX} ${branchY}`;
    }
    out += `<path d="${dIn}" ${attrs}/>`;

    const spans = [];
    let cursor = trackStartX;
    for (const gap of (skipSpans || [])) {
      if (gap.start > cursor) spans.push([cursor, Math.min(gap.start, trackEndX)]);
      cursor = Math.max(cursor, gap.end);
    }
    if (cursor < trackEndX) spans.push([cursor, trackEndX]);

    for (const [s, e] of spans) {
      if (e <= splitX) {
        out += `<line x1="${s}" y1="${branchY}" x2="${e}" y2="${branchY}" ${attrs}/>`;
      } else if (s >= splitX) {
        out += `<line x1="${s}" y1="${branchY}" x2="${e}" y2="${branchY}" ${afterAttrs}/>`;
      } else {
        out += `<line x1="${s}" y1="${branchY}" x2="${splitX}" y2="${branchY}" ${attrs}/>`;
        out += `<line x1="${splitX}" y1="${branchY}" x2="${e}" y2="${branchY}" ${afterAttrs}/>`;
      }
    }

    if (hasNext) {
      let dOut;
      if (dy === 0) {
        dOut = `M ${trackEndX} ${yMain} L ${joinX} ${yMain}`;
      } else if (Math.abs(dy) < FORK_SPAN) {
        dOut = `M ${trackEndX} ${branchY} C ${vertX2} ${branchY}, ${joinX - ARC_R} ${yMain}, ${joinX} ${yMain}`;
      } else if (dy > 0) {
        dOut = `M ${trackEndX} ${branchY} A ${ARC_R} ${ARC_R} 0 0 0 ${vertX2} ${branchY - ARC_R} L ${vertX2} ${yMain + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${joinX} ${yMain}`;
      } else {
        dOut = `M ${trackEndX} ${branchY} A ${ARC_R} ${ARC_R} 0 0 1 ${vertX2} ${branchY + ARC_R} L ${vertX2} ${yMain - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${joinX} ${yMain}`;
      }
      out += `<path d="${dOut}" ${afterAttrs}/>`;
    }
    return out;
  }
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

  if (hasNext && !tracks.some((t) => Math.abs(t.dy) < 24)) {
    railsSvg += `<line x1="${hubRightX}" y1="${yMain}" x2="${joinX}" y2="${yMain}" stroke="var(--jfs-border)" stroke-width="2" stroke-dasharray="5 5" opacity="0.55"/>`;
  }

  const ordered = tracks
    .map((t, idx) => ({ t, idx }))
    .sort((a, b) => railPriority(normalizeStatus(a.t.status)) - railPriority(normalizeStatus(b.t.status)) || Math.abs(b.t.dy) - Math.abs(a.t.dy) || b.idx - a.idx);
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
    let railCol = tr.kind === 'parallel-summary' && tr.expanded ? 'var(--jfs-border)' : railStrokeColor(dst, col);
    let splitAt = null;
    if (tr.kind !== 'parallel-summary' && Array.isArray(tr.stages) && tr.stages.length > 0) {
      let abortIdx = tr.stages.findIndex((s) => normalizeStatus(s.status) === 'ABORTED');
      if (abortIdx === -1 && dst === 'ABORTED') {
        abortIdx = tr.stages.findIndex((s) => normalizeStatus(s.status) === 'SKIPPED');
      }
      if (abortIdx > 0) {
        const preStatus = worstStatus(tr.stages.slice(0, abortIdx));
        railCol = railStrokeColor(preStatus, statusColor(preStatus));
        const prevLayout = tr.stageLayouts && tr.stageLayouts[abortIdx - 1];
        const splitX = (prevLayout && prevLayout.expanded && prevLayout.subGroup)
          ? (colX[abortIdx - 1] + prevLayout.subGroup.relJoinX)
          : colX[abortIdx - 1];
        splitAt = { x: splitX, afterColor: railStrokeColor('ABORTED', statusColor('ABORTED')) };
      }
    }
    railsSvg += buildTrackRailSvg(
      hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext,
      railCol,
      splitAt && dst === 'ABORTED' ? false : isRunning,
      skipSpans,
      splitAt
    );

    if (tr.kind === 'parallel-summary') {
      const pillX = badgeX;
      const pillW = tr.pillW || parallelSummaryPillWidth(tr, ctx.i18n);
      const label = formatParallelSummaryLabel(tr, ctx.i18n);
      const names = Array.isArray(tr.branchNames) ? tr.branchNames : [];
      const preview = names.slice(0, 8).join(', ') + (names.length > 8 ? `… (+${names.length - 8})` : '');
      const tip = tr.expanded ? label : (preview ? `${label}: ${preview}` : label);
      const strokeCol = tr.expanded ? 'var(--jfs-border)' : col;
      const textCol = tr.expanded ? 'var(--jfs-muted)' : 'var(--jfs-fg)';
      nodesSvg += `<g class="jfs-node-hit jfs-parallel-summary" data-hub-id="${escapeXml(tr.groupKey)}" data-gx="${Math.round(pillX + pillW / 2)}" data-gy="${Math.round(branchY)}" data-tip="${escapeXml(tip)}" role="button" tabindex="0" aria-expanded="${tr.expanded ? 'true' : 'false'}" aria-label="${escapeXml(label)}">
      <rect class="jfs-summary-box" x="${pillX}" y="${branchY - 13}" width="${pillW}" height="26" rx="13" fill="var(--jfs-card)" stroke="${strokeCol}" stroke-opacity="0.8" stroke-width="1.5"/>
      <circle cx="${pillX + 12}" cy="${branchY}" r="4" fill="${col}"/>
      <text x="${pillX + 22}" y="${branchY + 3.5}" fill="${textCol}" font-size="10.5" font-weight="600">${escapeXml(label)}</text>
    </g>`;
      continue;
    }

    const trBadgeW = tr.kind === 'parallel' ? trackBadgeWidth(tr) : badgeW;
    if (trBadgeW > 0) {
      const badgeText = tr.label.length > 26
        ? (tr.kind === 'downstream' ? `${tr.label.slice(0, 23)}… ↗` : `${tr.label.slice(0, 25)}…`)
        : tr.label;
      const badgeTip = tr.restricted ? 'Restricted downstream job (no READ permission)'
        : buildTip(tr.label, tr.status, formatDuration(tr.durationMillis), tr.kind === 'parallel' ? 'parallel branch' : 'open downstream build');
      const safeHref = !tr.restricted && tr.buildUrl && safeUrlResolver ? safeUrlResolver(tr.buildUrl) : null;
      const { stroke: badgeStroke, text: badgeFillText } = tr.kind === 'downstream'
        ? downstreamBadgeColors(dst)
        : { stroke: dst === 'SUCCESS' ? 'var(--jfs-border)' : col, text: dst === 'FAILED' ? 'var(--jfs-err)' : dst === 'ABORTED' ? 'var(--jfs-aborted)' : dst === 'SUCCESS' ? 'var(--jfs-muted)' : 'var(--jfs-fg)' };

      const badgeInner = `<g data-tip="${escapeXml(badgeTip)}">
      <rect x="${badgeX}" y="${branchY - 12}" width="${trBadgeW}" height="24" rx="6" fill="var(--jfs-bg)" stroke="${badgeStroke}" stroke-opacity="0.7" stroke-width="1.5"/>
      <text x="${(badgeX + trBadgeW / 2).toFixed(1)}" y="${branchY + 3.5}" text-anchor="middle" fill="${badgeFillText}" font-size="10.5" font-family="var(--jfs-font-mono)" font-weight="600">${escapeXml(badgeText)}</text>
    </g>`;
      badgesSvg += safeHref ? `<a href="${escapeXml(safeHref)}" target="_blank" rel="noopener noreferrer">${badgeInner}</a>` : badgeInner;
    }

    for (let c = 0; c < tr.stages.length; c += 1) {
      const cs = tr.stages[c];
      const cst = normalizeStatus(cs.status);
      const sl = tr.stageLayouts && tr.stageLayouts[c];
      const csHasWait = hasWaitBadge(cs);
      const csWorkMs = csHasWait ? stageWorkDurationMillis(cs) : cs.durationMillis;
      const durText = cst === 'RUNNING' ? `${formatDuration(csWorkMs)}…` : formatDuration(csWorkMs);
      const csWaitTip = csHasWait ? formatWaitTooltip(cs, ctx.i18n) : '';

      if (sl && sl.isHub) {
        const hasParallel = Array.isArray(cs.parallelBranches) && cs.parallelBranches.length > 0;
        const pbLen = hasParallel ? cs.parallelBranches.length : 0;
        const dsLen = Array.isArray(cs.downstream) ? cs.downstream.length : 0;
        const count = pbLen + dsLen;
        const hubType = (cs.iconHint && cs.iconHint !== 'default') ? cs.iconHint : (hasParallel ? 'parallel' : 'default');
        const unit = hasParallel && dsLen === 0 ? 'branch' : 'build job';
        const hubExtra = [`${count} ${unit}${count > 1 ? (unit === 'branch' ? 'es' : 's') : ''}`, csWaitTip, 'click circle for logs'].filter(Boolean).join(' · ');
        const tip = buildTip(cs.name, cs.status, durText, hubExtra);
        const hubId = `${ctx.run.uid}::${cs.nodeId || `${depth}:${i}:${c}`}`;

        if (csHasWait) {
          const wLen = waitLeadWidth(cs);
          badgesSvg += renderWaitLeadSegment(colX[c] - R_HUB - wLen + 10, colX[c] - R_HUB - 2, branchY, cs, ctx.i18n);
        }
        nodesSvg += renderHubNode({
          x: colX[c], y: branchY, hubType, status: cs.status, name: cs.name,
          durationText: durText, errorSummary: cs.errorSummary, description: cs.description,
          downstreamCount: count, expanded: sl.expanded, hubId, tip,
          jobFullName: tr.jobFullName, buildNumber: tr.buildNumber, nodeId: cs.nodeId || ''
        }) + renderStageNoteCallout(colX[c], branchY, R_HUB, cs.note, labelExtraAbove(cs.name));

        if (sl.expanded && sl.subGroup) {
          const sg = sl.subGroup;
          const subHubRightX = colX[c] + 20;
          const subTrackStartX = subHubRightX + (sg.forkSpan || FORK_SPAN);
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
        const tipParts = [cs.nodeName ? `node: ${cs.nodeName}` : '', csWaitTip, nestedDs > 0 ? `${nestedDs} downstream` : '', cs.errorSummary || ''].filter(Boolean).join(' · ');
        if (csHasWait) {
          const wLen = waitLeadWidth(cs);
          badgesSvg += renderWaitLeadSegment(colX[c] - cr - wLen + 10, colX[c] - cr - 2, branchY, cs, ctx.i18n);
        }
        nodesSvg += renderStageNode({
          x: colX[c], y: branchY, r: cr, status: cs.status, iconHint: cs.iconHint,
          name: cs.name, durationText: durText, errorSummary: cs.errorSummary, description: cs.description,
          tip: buildTip(cs.name, cs.status, durText, tipParts),
          jobFullName: tr.jobFullName, buildNumber: tr.buildNumber, nodeId: cs.nodeId || '',
          showName: tr.showAllNames || i === 0 || cst !== 'SUCCESS'
        }) + renderStageNoteCallout(colX[c], branchY, cr, cs.note, labelExtraAbove(cs.name));
      }
    }
  }

  const vertX1 = hubRightX + ARC_R, vertX2 = trackEndX + ARC_R;
  const maxPosDy = Math.max(0, ...tracks.map((t) => t.dy));
  const maxNegDy = Math.max(0, ...tracks.map((t) => -t.dy));
  const chevAttrs = 'stroke-width="1.8" fill="none" stroke-linecap="round" stroke-linejoin="round"';
  let chevronsSvg = '';
  if (maxPosDy >= 58) {
    const posCol = statusColor(worstStatus(tracks.filter((t) => t.dy > 0)));
    const cy = yMain + 36;
    chevronsSvg += `<g stroke="${posCol}" ${chevAttrs}>`;
    chevronsSvg += `<path d="M${vertX1 - 4.5} ${cy}l4.5 4.5 4.5-4.5 M${vertX1 - 4.5} ${cy + 6}l4.5 4.5 4.5-4.5"/>`;
    if (hasNext) chevronsSvg += `<path d="M${vertX2 - 4.5} ${cy + 10}l4.5-4.5 4.5 4.5 M${vertX2 - 4.5} ${cy + 4}l4.5-4.5 4.5 4.5"/>`;
    chevronsSvg += '</g>';
  }
  if (maxNegDy >= 58) {
    const negCol = statusColor(worstStatus(tracks.filter((t) => t.dy < 0)));
    const cy = yMain - 36;
    chevronsSvg += `<g stroke="${negCol}" ${chevAttrs}>`;
    chevronsSvg += `<path d="M${vertX1 - 4.5} ${cy}l4.5-4.5 4.5 4.5 M${vertX1 - 4.5} ${cy - 6}l4.5-4.5 4.5 4.5"/>`;
    if (hasNext) chevronsSvg += `<path d="M${vertX2 - 4.5} ${cy - 10}l4.5 4.5 4.5-4.5 M${vertX2 - 4.5} ${cy - 4}l4.5 4.5 4.5-4.5"/>`;
    chevronsSvg += '</g>';
  }

  return { railsSvg: railsSvg + chevronsSvg, badgesSvg, nodesSvg, maxY };
}

function renderHubBranches(hubX, yMain, stage, tracks, hasNext, ctx, safeUrlResolver) {
  const hubRightX = hubX + 20;
  const isInlineSingle = tracks.length === 1 && tracks[0].dy === 0;
  const forkSpan = isInlineSingle ? 14 : FORK_SPAN;
  const trackStartX = hubRightX + forkSpan;
  const badgeX = trackStartX + 6;
  const badgeW = Math.max(0, ...tracks.map(trackBadgeWidth));
  const { colX, trackEndX } = computeBranchColumns(tracks, badgeW > 0 ? badgeX + badgeW : trackStartX, badgeX);
  const joinX = trackEndX + forkSpan;
  const overflowCount = stage.overflowCount || 0;

  const block = renderTracksBlock(
    hubX, yMain, tracks, colX, badgeX, badgeW,
    trackStartX, trackEndX, joinX, hasNext, ctx, safeUrlResolver, 1
  );
  let overflowSvg = '';
  if (overflowCount > 0) {
    overflowSvg = `<text x="${badgeX}" y="${block.maxY + 34}" fill="var(--jfs-muted)" font-size="10" font-weight="600">+${Number(overflowCount)} more downstream</text>`;
  }
  return {
    branchesSvg: block.railsSvg + block.badgesSvg + overflowSvg + block.nodesSvg,
    endX: hasNext ? joinX : trackEndX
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

function renderUpstreamPrefix(run, yMain, safeUrlResolver) {
  const list = Array.isArray(run && run.upstream) ? run.upstream : [];
  if (list.length === 0) return { svg: '', startX: 24 };
  let x = 12;
  let svg = '';
  const overflow = Number(run.upstreamOverflowCount) || 0;
  if (overflow > 0) {
    const w = 34;
    svg += `<g data-tip="${escapeXml(`+${overflow} more upstream`)}">
      <rect x="${x}" y="${yMain - 11}" width="${w}" height="22" rx="11" fill="var(--jfs-bg)" stroke="var(--jfs-border)" stroke-width="1.3" stroke-dasharray="3 2"/>
      <text x="${x + w / 2}" y="${yMain + 3.5}" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" font-family="var(--jfs-font-mono)" font-weight="600">+${overflow}</text>
    </g>
    <line x1="${x + w}" y1="${yMain}" x2="${x + w + 12}" y2="${yMain}" stroke="var(--jfs-border)" stroke-width="2" stroke-dasharray="4 3"/>`;
    x += w + 12;
  }
  for (const up of list) {
    const st = normalizeStatus(up.status);
    const col = statusColor(st);
    const { stroke, text } = up.restricted
      ? { stroke: 'var(--jfs-border)', text: 'var(--jfs-muted)' }
      : downstreamBadgeColors(st);
    const rawLbl = up.restricted ? 'Restricted' : formatDownstreamLabel(up);
    const shown = rawLbl.length > 22 ? `${rawLbl.slice(0, 21)}…` : rawLbl;
    const w = Math.max(76, Math.min(168, Math.round(shown.length * 6.2 + 24)));
    const tip = up.restricted
      ? 'Restricted upstream job (no READ permission)'
      : buildTip(up.jobFullName || rawLbl, st, formatDuration(up.durationMillis), 'upstream build');
    const safeHref = !up.restricted && up.buildUrl && safeUrlResolver ? safeUrlResolver(up.buildUrl) : null;
    const pill = `<g data-tip="${escapeXml(tip)}">
      <rect x="${x}" y="${yMain - 11}" width="${w}" height="22" rx="11" fill="var(--jfs-bg)" stroke="${stroke}" stroke-opacity="0.75" stroke-width="1.4" stroke-dasharray="4 2"/>
      <circle cx="${x + 10}" cy="${yMain}" r="3.5" fill="${col}"/>
      <text x="${x + 18}" y="${yMain + 3.5}" fill="${text}" font-size="10" font-family="var(--jfs-font-mono)" font-weight="600">${escapeXml(shown)}</text>
    </g>`;
    svg += safeHref ? `<a href="${escapeXml(safeHref)}" target="_blank" rel="noopener noreferrer">${pill}</a>` : pill;
    svg += `<line x1="${x + w}" y1="${yMain}" x2="${x + w + 14}" y2="${yMain}" stroke="var(--jfs-border)" stroke-width="2" stroke-dasharray="4 3"/>`;
    x += w + 14;
  }
  return { svg, startX: x + R_TERMINAL + 2 };
}

export function renderSubwaySvg(run, hubOverrides, safeUrlResolver, hubMode = 'auto', i18n = {}, opts = {}) {
  const stages = Array.isArray(run && run.stages) ? run.stages : [];
  if (stages.length === 0) {
    if (run && hasRunWaitBadge(run) && run.waiting) {
      const leadStage = runWaitStageObj(run);
      const leadW = Math.max(96, waitLeadWidth(leadStage));
      const startX = 32;
      const endRailX = startX + R_TERMINAL + leadW + 18;
      const svgW = endRailX + 18;
      const yMain = 42;
      const railSvg = `<svg viewBox="0 0 ${svgW} 84" width="${svgW}" height="84" role="img" aria-label="${escapeXml(formatWaitTooltip(leadStage, i18n))}">
        ${renderWaitLeadSegment(startX + R_TERMINAL + 2, endRailX - 7, yMain, leadStage, i18n)}
        ${renderTerminalNode(startX, yMain, 'Start', 'start')}
        <circle cx="${endRailX}" cy="${yMain}" r="7" fill="var(--jfs-card)" stroke="var(--jfs-warn)" stroke-width="2"/>
      </svg>`;
      const targetTxt = run.waitTarget ? String(run.waitTarget).trim() : '';
      const titleTxt = run.waitReason === 'lock'
        ? (i18n['wait.lock'] || 'Waiting for lock')
        : (i18n['wait.preStageTitle'] || 'Waiting for available executor');
      const reasonTxt = run.waitMessage || formatWaitTooltip(leadStage, i18n);
      const durTxt = `${formatDuration(Number(run.waitPauseMillis) || 0)}…`;
      const sinceAttr = run.waitSinceMillis > 0 ? ` data-wait-since="${escapeXml(run.waitSinceMillis)}"` : '';
      const safeBuildUrl = safeUrlResolver && run.buildUrl ? safeUrlResolver(run.buildUrl) : null;
      const logHref = safeBuildUrl ? `${safeBuildUrl.replace(/\/+$/, '')}/console` : null;
      const logBtn = logHref
        ? `<a class="jfs-btn jfs-btn-sm jfs-btn-link" href="${escapeXml(logHref)}" target="_blank" rel="noopener noreferrer">${escapeXml(i18n['wait.consoleLog'] || 'Console')}</a>`
        : '';
      return `<div class="jfs-wait-empty-rail">
        ${railSvg}
        <div class="jfs-wait-empty-card">
          <div class="jfs-wait-empty-info">
            <div class="jfs-wait-empty-head">
              <span class="jfs-wait-empty-title">⏳ ${escapeXml(titleTxt)}</span>
              ${targetTxt ? `<span class="jfs-wait-label-pill">${escapeXml(targetTxt)}</span>` : ''}
            </div>
            <div class="jfs-wait-empty-msg">${escapeXml(reasonTxt)}</div>
          </div>
          <div class="jfs-wait-empty-actions">
            <span class="jfs-wait-dur jfs-tabular"${sinceAttr}>${escapeXml(durTxt)}</span>
            ${logBtn}
          </div>
        </div>
      </div>`;
    }
    const emptyMsg = (run && (run.queued || normalizeStatus(run.status) === 'QUEUED'))
      ? `Queued${run.queueWhy ? `: ${String(run.queueWhy).slice(0, 64)}` : '...'}`
      : 'No stage graph data recorded for this run.';
    return `<svg viewBox="0 0 420 112" width="420" height="112" role="img" aria-label="No stages">
      <text x="16" y="60" fill="var(--jfs-muted)" font-size="12">${escapeXml(emptyMsg)}</text>
    </svg>`;
  }

  const rawThr = opts && opts.parallelThreshold;
  const parallelThreshold = (rawThr !== undefined && rawThr !== null && rawThr !== '' && Number.isFinite(Number(rawThr)))
    ? Math.max(0, Number(rawThr))
    : DEFAULT_PARALLEL_COLLAPSE_THRESHOLD;
  const ctx = { run, hubOverrides, hubMode, i18n, parallelThreshold };
  let maxParallelAbove = 0, maxParallelBelow = 0, hasOverflow = false;
  let mainAboveNeed = 58;
  const stageMeta = stages.map((st, idx) => {
    const lblExtra = labelExtraAbove(st.name);
    const hasNote = Boolean(st.note && (st.note.text || st.note.title));
    const need = (hasNote ? 92 : 58) + lblExtra;
    if (need > mainAboveNeed) mainAboveNeed = need;
    const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
    const ds = Array.isArray(st.downstream) ? st.downstream : [];
    const isHub = pbs.length > 0 || ds.length > 0;
    const expanded = isHub && isHubExpanded(run.uid, st, idx, hubOverrides, hubMode, 0);
    let trackGroup = null;
    if (expanded) {
      const descriptors = buildHubTrackDescriptors(run, st, idx, ctx);
      if (descriptors.length > 0) {
        trackGroup = measureTrackGroup(descriptors, ctx, 1, true);
        const aboveNeed = Math.max(0, trackGroup.above - HALF_ROW);
        const belowNeed = Math.max(0, trackGroup.below - HALF_ROW);
        if (aboveNeed > maxParallelAbove) maxParallelAbove = aboveNeed;
        if (belowNeed > maxParallelBelow) maxParallelBelow = belowNeed;
      }
      if (st.overflowCount > 0) hasOverflow = true;
    }
    return { isHub, expanded, trackGroup };
  });

  const argoExpanded = run && run.argoCd ? isArgoExpanded(run.uid, hubOverrides, hubMode) : true;
  const argoHalfH = run && run.argoCd ? computeArgoTailSize(run.argoCd, argoExpanded).halfH : 0;
  const yMain = Math.max(mainAboveNeed, maxParallelAbove + 52, argoHalfH + 20);
  const upPrefix = renderUpstreamPrefix(run, yMain, safeUrlResolver);
  const startX = upPrefix.startX;
  const firstRadius = stageMeta[0].isHub ? R_HUB : R_REGULAR;
  const firstErr = !stageMeta[0].expanded ? stages[0].errorSummary : null;
  const firstLeadStage = hasWaitBadge(stages[0]) ? stages[0] : (hasRunWaitBadge(run) ? runWaitStageObj(run) : null);
  const firstWaitW = firstLeadStage ? waitLeadWidth(firstLeadStage) : 0;
  let curX = Math.max(
    startX + R_TERMINAL + firstRadius + 28 + firstWaitW,
    startX + Math.round(stageLabelSpan(stages[0].name, stages[0].note, firstErr) / 2) + 10 + firstWaitW
  );
  let maxX = curX, lastRightEdge = curX, argoRightX = 0, argoBottomY = 0;
  let trunkSvg = upPrefix.svg + (firstLeadStage
    ? renderWaitLeadSegment(startX + R_TERMINAL + 2, curX - firstRadius - 2, yMain, firstLeadStage, i18n)
    : renderNeutralRail(startX + R_TERMINAL + 2, curX - firstRadius - 2, yMain));
  let branchesSvg = '', nodesSvg = renderTerminalNode(startX, yMain, 'Start', 'start'), argoSvg = '';
  const argoAnchorIndex = (run && run.argoCd) ? resolveArgoAnchorIndex(stages, run.argoStageName) : -1;

  for (let i = 0; i < stages.length; i += 1) {
    const stage = stages[i];
    const { isHub, expanded, trackGroup } = stageMeta[i];
    const hasNext = i < stages.length - 1;
    const stHasWait = hasWaitBadge(stage);
    const stWorkMs = stHasWait ? stageWorkDurationMillis(stage) : stage.durationMillis;
    const durText = normalizeStatus(stage.status) === 'RUNNING' ? `${formatDuration(stWorkMs)}…` : formatDuration(stWorkMs);
    const waitTip = stHasWait ? formatWaitTooltip(stage, i18n) : '';
    let stageRightEdge = curX + R_REGULAR + 2;

    if (isHub) {
      if (curX > maxX) maxX = curX;
      const tracks = buildStageTracks(yMain, trackGroup);
      const hasParallel = Array.isArray(stage.parallelBranches) && stage.parallelBranches.length > 0;
      const totalCount = (hasParallel ? stage.parallelBranches.length : 0) + (Array.isArray(stage.downstream) ? stage.downstream.length : 0);
      const hubType = (stage.iconHint && stage.iconHint !== 'default') ? stage.iconHint : (hasParallel ? 'parallel' : 'default');
      const unit = hasParallel && (!stage.downstream || !stage.downstream.length) ? 'branch' : 'build job';
      const hubExtra = [`${totalCount} ${unit}${totalCount > 1 ? (unit === 'branch' ? 'es' : 's') : ''}`, waitTip, 'click circle for logs'].filter(Boolean).join(' · ');
      const tip = buildTip(stage.name, stage.status, durText, hubExtra);

      nodesSvg += renderHubNode({
        x: curX, y: yMain, hubType, status: stage.status, name: stage.name,
        durationText: durText, errorSummary: stage.errorSummary, description: stage.description,
        downstreamCount: totalCount, expanded, hubId: `${run.uid}::${stage.nodeId || i}`, tip,
        jobFullName: run.jobFullName || '', buildNumber: run.buildNumber ?? '', nodeId: stage.nodeId || ''
      }) + renderStageNoteCallout(curX, yMain, R_HUB, stage.note, labelExtraAbove(stage.name));

      if (expanded) {
        const br = renderHubBranches(curX, yMain, stage, tracks, true, ctx, safeUrlResolver);
        branchesSvg += br.branchesSvg;
        if (br.endX > maxX) maxX = br.endX;
        stageRightEdge = br.endX;
      } else stageRightEdge = curX + R_HUB + 2;
    } else {
      const stageExtra = [stage.nodeName ? `node: ${stage.nodeName}` : '', waitTip, stage.errorSummary || ''].filter(Boolean).join(' · ');
      nodesSvg += renderStageNode({
        x: curX, y: yMain, r: R_REGULAR, status: stage.status, iconHint: stage.iconHint,
        name: stage.name, durationText: durText, errorSummary: stage.errorSummary, description: stage.description,
        tip: buildTip(stage.name, stage.status, durText, stageExtra),
        jobFullName: run.jobFullName || '', buildNumber: run.buildNumber ?? '', nodeId: stage.nodeId || ''
      }) + renderStageNoteCallout(curX, yMain, R_REGULAR, stage.note, labelExtraAbove(stage.name));
      if (curX > maxX) maxX = curX;
    }

    lastRightEdge = stageRightEdge;
    if (i === argoAnchorIndex) {
      const minBoxX = Math.max(stageRightEdge + 14, maxX + 18);
      const argoTail = renderArgoInlineTail(run.argoCd, stageRightEdge, yMain, minBoxX, { expanded: argoExpanded, hubId: `${run.uid}::argo`, i18n });
      argoSvg = argoTail.svg;
      argoRightX = argoTail.rightX;
      argoBottomY = argoTail.bottomY;
      lastRightEdge = argoTail.rightX;
      if (argoTail.rightX > maxX) maxX = argoTail.rightX;
      if (hasNext) {
        const nextStage = stages[i + 1];
        const nextIsHub = stageMeta[i + 1].isHub;
        const nextErr = !stageMeta[i + 1].expanded ? nextStage.errorSummary : null;
        const nextWaitW = waitLeadWidth(nextStage);
        const nextX = argoTail.rightX + Math.max(46, Math.round(stageLabelSpan(nextStage.name, nextStage.note, nextErr) / 2) + 14) + nextWaitW;
        const nextLeftEdge = nextX - (nextIsHub ? R_HUB : R_REGULAR) - 2;
        trunkSvg += hasWaitBadge(nextStage)
          ? renderWaitLeadSegment(argoTail.rightX, nextLeftEdge, yMain, nextStage, i18n)
          : renderTrunkSegment(argoTail.rightX, nextLeftEdge, yMain, stage.status, nextStage.status);
        curX = nextX;
      }
    } else if (hasNext) {
      const nextStage = stages[i + 1];
      const nextIsHub = stageMeta[i + 1].isHub;
      const curErr = !expanded ? stage.errorSummary : null;
      const nextErr = !stageMeta[i + 1].expanded ? nextStage.errorSummary : null;
      const nextWaitW = waitLeadWidth(nextStage);
      const nextX = (isHub && expanded)
        ? stageRightEdge + Math.max(34, Math.round(stageLabelSpan(nextStage.name, nextStage.note, nextErr) / 2) + 8) + nextWaitW
        : curX + stepBetweenNames(stage.name, nextStage.name, (isHub ? 8 : (nextIsHub ? 4 : 0)) + nextWaitW, stage.note, nextStage.note, curErr, nextErr);
      const nextLeftEdge = nextX - (nextIsHub ? R_HUB : R_REGULAR) - 2;
      trunkSvg += hasWaitBadge(nextStage)
        ? renderWaitLeadSegment(stageRightEdge, nextLeftEdge, yMain, nextStage, i18n)
        : renderTrunkSegment(stageRightEdge, nextLeftEdge, yMain, stage.status, nextStage.status);
      curX = nextX;
    }
  }

  const endX = Math.max(lastRightEdge + R_TERMINAL + 28, maxX + R_TERMINAL + 28);
  trunkSvg += renderNeutralRail(lastRightEdge, endX - R_TERMINAL - 2, yMain);
  nodesSvg += renderTerminalNode(endX, yMain, 'End', 'end');
  const svgWidth = Math.max(480, Math.ceil(Math.max(endX + 42, argoRightX + 24)));
  const baseHeight = yMain + Math.max(66, maxParallelBelow + 58 + (hasOverflow ? 22 : 0));
  const svgHeight = Math.max(baseHeight, argoBottomY + 18);

  return `<svg viewBox="0 0 ${svgWidth} ${svgHeight}" width="${svgWidth}" height="${svgHeight}" role="img" aria-label="Pipeline stages">
    ${trunkSvg}${branchesSvg}${nodesSvg}${argoSvg}
  </svg>`;
}
