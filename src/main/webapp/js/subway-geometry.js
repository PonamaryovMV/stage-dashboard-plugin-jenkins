/**
 * Geometry, layout offsets, SVG path builders, and formatting helpers
 * for the Fleet Stages Subway Graph renderer.
 */

import { normalizeStatus, wrapStageLabel, labelExtraAbove } from './icon-pack-c.js';

export const R_REGULAR = 11.5;
export const R_CHILD = 10;
export const R_HUB = 18;
export const ARC_R = 22;
export const FORK_SPAN = ARC_R * 2;
export const DELTA_DOWNSTREAM = 84;
export const PARALLEL_STEP = 78;
export const HALF_ROW = PARALLEL_STEP / 2;
export const MAX_NEST_DEPTH = 5;
export const DEFAULT_PARALLEL_COLLAPSE_THRESHOLD = 6;
export const WAIT_BADGE_THRESHOLD_MS = 5000;

export function hasWaitBadge(stage) {
  if (!stage) return false;
  if (stage.waiting === true) return true;
  const pauseMs = Number(stage.pauseMillis) || 0;
  return pauseMs >= WAIT_BADGE_THRESHOLD_MS;
}

export function hasRunWaitBadge(run) {
  if (!run) return false;
  if (run.waiting === true) return true;
  const pauseMs = Number(run.waitPauseMillis) || 0;
  return pauseMs >= WAIT_BADGE_THRESHOLD_MS;
}

export function runWaitStageObj(run) {
  if (!run) return null;
  return {
    waiting: Boolean(run.waiting),
    pauseMillis: Number(run.waitPauseMillis) || 0,
    waitSinceMillis: Number(run.waitSinceMillis) || 0,
    waitReason: run.waitReason || 'agent',
    waitTarget: run.waitTarget || ''
  };
}

export function waitBadgeLabel(stage) {
  if (!stage) return '';
  const ico = stage.waitReason === 'lock' ? '🔒' : '⏳';
  const dur = formatDuration(Number(stage.pauseMillis) || 0);
  return `${ico} ${dur}${stage.waiting ? '…' : ''}`;
}

export function waitLeadWidth(stage) {
  if (!hasWaitBadge(stage)) return 0;
  const labelLen = waitBadgeLabel(stage).length;
  const targetLen = stage.waitTarget ? Math.min(14, String(stage.waitTarget).trim().length) : 0;
  const maxChars = Math.max(labelLen, targetLen);
  return Math.max(76, Math.min(118, Math.round(maxChars * 5.6 + 34)));
}

export function formatWaitTooltip(stage, i18n = {}) {
  if (!hasWaitBadge(stage)) return '';
  const prefix = stage.waitReason === 'lock'
    ? (i18n['wait.lock'] || 'Waiting for lock')
    : (stage.waitReason === 'agent'
      ? (i18n['wait.agent'] || 'Waiting for agent')
      : (i18n['wait.generic'] || 'Waiting'));
  const target = stage.waitTarget ? ` (${String(stage.waitTarget).trim()})` : '';
  const dur = `${formatDuration(Number(stage.pauseMillis) || 0)}${stage.waiting ? '…' : ''}`;
  return `${prefix}${target}: ${dur}`;
}

export function stageWorkDurationMillis(stage) {
  const total = Number(stage && stage.durationMillis) || 0;
  if (!hasWaitBadge(stage)) return total;
  const pause = Number(stage.pauseMillis) || 0;
  if (total > 0 && total >= pause) return Math.max(0, total - pause);
  return total;
}

export function formatDuration(ms) {
  if (ms === null || ms === undefined || ms < 0) return '—';
  if (ms < 1000) return `${(ms / 1000).toFixed(1)}s`;
  const totalSec = Math.floor(ms / 1000);
  if (totalSec < 60) return `${totalSec}s`;
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  if (min < 60) return sec > 0 ? `${min}m ${String(sec).padStart(2, '0')}s` : `${min}m`;
  const hr = Math.floor(min / 60);
  const remMin = min % 60;
  if (hr < 24) return remMin > 0 ? `${hr}h ${String(remMin).padStart(2, '0')}m` : `${hr}h`;
  const days = Math.floor(hr / 24);
  const remHr = hr % 24;
  return remHr > 0 ? `${days}d ${String(remHr).padStart(2, '0')}h` : `${days}d`;
}

export function stageLabelSpan(name, note = null, errorSummary = null) {
  const lines = wrapStageLabel(name);
  const len = lines.reduce((m, l) => Math.max(m, l.length), 0);
  let span = Math.max(82, Math.min(148, Math.round(len * 6.6 + 22)));
  if (note && (note.text || note.title)) {
    const lineLen = Math.max(
      note.title ? Math.min(28, String(note.title).length) : 0,
      note.text ? Math.min(30, String(note.text).length) : 0
    );
    const noteSpan = Math.min(206, Math.max(118, Math.round(lineLen * 6.0 + 30)));
    span = Math.max(span, noteSpan);
  }
  if (errorSummary) {
    const clippedLen = Math.min(26, String(errorSummary).length);
    const reasonSpan = Math.max(76, Math.min(184, Math.round(clippedLen * 6.1 + 16))) + 10;
    span = Math.max(span, reasonSpan);
  }
  return span;
}

export function stepBetweenNames(nameA, nameB, extra = 0, noteA = null, noteB = null, errA = null, errB = null) {
  return Math.max(82, Math.round((stageLabelSpan(nameA, noteA, errA) + stageLabelSpan(nameB, noteB, errB)) / 2) + extra);
}

export function shortJobName(jobFullName) {
  if (!jobFullName) return 'downstream';
  const parts = String(jobFullName).split('/').filter(Boolean);
  return parts.length ? parts[parts.length - 1] : String(jobFullName);
}

export function formatDownstreamLabel(ds) {
  if (!ds || ds.restricted) return 'Restricted';
  const base = ds.displayName || shortJobName(ds.jobFullName);
  const raw = ds.buildDisplayName ? String(ds.buildDisplayName).trim() : '';
  const defaultNum = ds.buildNumber ? `#${ds.buildNumber}` : '';
  if (raw && raw !== defaultNum) {
    return raw.includes(base) ? raw : `${base} ${raw}`;
  }
  return `${base}${defaultNum ? ` ${defaultNum}` : ''}`;
}

export function buildTip(name, status, durText, extra) {
  const parts = [name || 'Stage', normalizeStatus(status)];
  if (durText && durText !== '—') parts.push(durText);
  if (extra) parts.push(extra);
  return parts.join(' · ');
}

export function worstStatus(items) {
  const sts = items.map((x) => normalizeStatus(x.status));
  if (sts.includes('FAILED')) return 'FAILED';
  if (sts.includes('ABORTED')) return 'ABORTED';
  if (sts.includes('UNSTABLE')) return 'UNSTABLE';
  if (sts.includes('RUNNING')) return 'RUNNING';
  if (sts.length && sts.every((s) => s === 'SKIPPED')) return 'SKIPPED';
  return 'SUCCESS';
}

export function parallelOffsets(count) {
  if (count <= 0) return [];
  if (count === 1) return [0];
  if (count === 2) return [-50, 50];
  const out = [];
  for (let i = 0; i < count; i += 1) {
    out.push(Math.round((i - (count - 1) / 2) * PARALLEL_STEP));
  }
  return out;
}

export function stageHasIssue(stage) {
  if (!stage) return false;
  const isErr = (s) => s === 'FAILED' || s === 'ABORTED' || s === 'UNSTABLE';
  if (isErr(normalizeStatus(stage.status))) return true;
  const pbs = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  if (pbs.some((b) => isErr(normalizeStatus(b.status)) || (b.stages || []).some((c) => stageHasIssue(c)))) {
    return true;
  }
  const dsList = Array.isArray(stage.downstream) ? stage.downstream : [];
  return dsList.some((d) => isErr(normalizeStatus(d.status)));
}

export function isHubExpanded(runUid, stage, idx, hubOverrides, hubMode = 'auto', depth = 0) {
  const hubKey = `${runUid}::${stage.nodeId || idx}`;
  if (hubOverrides && hubOverrides.has(hubKey)) return hubOverrides.get(hubKey);
  if (hubMode === 'all') return true;
  if (hubMode === 'none') return false;
  const st = normalizeStatus(stage.status);
  const pbs = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  const dsList = Array.isArray(stage.downstream) ? stage.downstream : [];
  if (hubMode === 'failed') {
    return stageHasIssue(stage);
  }
  if (pbs.length > 0) return true;
  if (depth === 0 && dsList.length === 1) return true;
  if (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE' || st === 'RUNNING') return true;
  return dsList.some((ds) => {
    const dst = normalizeStatus(ds.status);
    return dst === 'FAILED' || dst === 'ABORTED' || dst === 'UNSTABLE' || dst === 'RUNNING';
  });
}

export function isArgoExpanded(runUid, hubOverrides, hubMode = 'auto') {
  const key = `${runUid}::argo`;
  if (hubOverrides && hubOverrides.has(key)) return hubOverrides.get(key);
  if (hubMode === 'none' || hubMode === 'collapse') return false;
  if (hubMode === 'all' || hubMode === 'expand') return true;
  return true;
}

export function parallelGroupKey(runUid, stage, fallbackKey) {
  return `${runUid}::${(stage && stage.nodeId) || fallbackKey}::pgroup`;
}

export function isParallelGroupExpanded(runUid, stage, fallbackKey, hubOverrides, hubMode = 'auto') {
  const key = parallelGroupKey(runUid, stage, fallbackKey);
  if (hubOverrides && hubOverrides.has(key)) return Boolean(hubOverrides.get(key));
  if (hubMode === 'all') return true;
  return false;
}

function isParallelBranchPriority(tr) {
  const st = normalizeStatus(tr && tr.status);
  if (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE' || st === 'RUNNING') return true;
  const stages = Array.isArray(tr && tr.stages) ? tr.stages : [];
  return stages.some((s) => stageHasIssue(s) || normalizeStatus(s && s.status) === 'RUNNING');
}

export function formatParallelSummaryLabel(tr, i18n = {}) {
  const unit = tr && tr.allSkipped
    ? (i18n['parallel.skippedBranches'] || 'skipped branches')
    : (i18n['parallel.passedBranches'] || 'passed branches');
  const count = Number(tr && tr.count) || 0;
  if (tr && tr.expanded) {
    return `${i18n['parallel.hideBranches'] || 'Hide'} ${count} ${unit} ▴`;
  }
  return `+${count} ${unit} ▾`;
}

export function parallelSummaryPillWidth(tr, i18n = {}) {
  const label = formatParallelSummaryLabel(tr, i18n);
  return Math.max(132, Math.min(248, Math.round(label.length * 6.3 + 32)));
}

export function buildBranchPath(hubRightX, yMain, branchY, trackStartX, trackEndX, joinX, hasNext) {
  const dy = branchY - yMain;
  const vertX1 = hubRightX + ARC_R;
  const vertX2 = trackEndX + ARC_R;

  if (dy === 0) {
    return `M ${hubRightX} ${yMain} L ${hasNext ? joinX : trackEndX} ${yMain}`;
  }
  if (Math.abs(dy) < FORK_SPAN) {
    let d = `M ${hubRightX} ${yMain} C ${vertX1} ${yMain}, ${trackStartX - ARC_R} ${branchY}, ${trackStartX} ${branchY} L ${trackEndX} ${branchY}`;
    if (hasNext) d += ` C ${vertX2} ${branchY}, ${joinX - ARC_R} ${yMain}, ${joinX} ${yMain}`;
    return d;
  }
  if (dy > 0) {
    let d = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 1 ${vertX1} ${yMain + ARC_R} L ${vertX1} ${branchY - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${trackStartX} ${branchY} L ${trackEndX} ${branchY}`;
    if (hasNext) d += ` A ${ARC_R} ${ARC_R} 0 0 0 ${vertX2} ${branchY - ARC_R} L ${vertX2} ${yMain + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${joinX} ${yMain}`;
    return d;
  }
  let d = `M ${hubRightX} ${yMain} A ${ARC_R} ${ARC_R} 0 0 0 ${vertX1} ${yMain - ARC_R} L ${vertX1} ${branchY + ARC_R} A ${ARC_R} ${ARC_R} 0 0 1 ${trackStartX} ${branchY} L ${trackEndX} ${branchY}`;
  if (hasNext) d += ` A ${ARC_R} ${ARC_R} 0 0 1 ${vertX2} ${branchY + ARC_R} L ${vertX2} ${yMain - ARC_R} A ${ARC_R} ${ARC_R} 0 0 0 ${joinX} ${yMain}`;
  return d;
}

export function computeBranchColumns(tracks, badgeEndX, summaryStartX = badgeEndX) {
  const maxCols = Math.max(0, ...tracks.map((t) => t.stages.length));
  const summaryMinEnd = Math.max(
    0,
    ...tracks
      .filter((t) => t && t.kind === 'parallel-summary')
      .map((t) => summaryStartX + (t.pillW || 160) + 12)
  );
  if (maxCols === 0) return { colX: [], trackEndX: Math.max(badgeEndX + 24, summaryMinEnd) };
  const colX = [];
  const firstPad = Math.max(34, ...tracks.map((t) => {
    const sl = t.stageLayouts && t.stageLayouts[0];
    if (sl) return sl.leftPad;
    const waitW = t.stages[0] ? waitLeadWidth(t.stages[0]) : 0;
    return t.stages[0] ? Math.round(stageLabelSpan(t.stages[0].name, t.stages[0].note, t.stages[0].errorSummary) / 2) + 8 + waitW : 34;
  }));
  colX.push(badgeEndX + firstPad);
  for (let c = 1; c < maxCols; c += 1) {
    const step = Math.max(82, ...tracks.map((t) => {
      if (!t.stages[c] || !t.stages[c - 1]) return 82;
      const prevL = t.stageLayouts && t.stageLayouts[c - 1];
      const curL = t.stageLayouts && t.stageLayouts[c];
      const curWait = waitLeadWidth(t.stages[c]);
      if (prevL && prevL.expanded) {
        return prevL.rightPad + (curL ? curL.leftPad : (40 + curWait)) + 12;
      }
      return stepBetweenNames(
        t.stages[c - 1].name, t.stages[c].name, curWait,
        t.stages[c - 1].note, t.stages[c].note,
        t.stages[c - 1].errorSummary, t.stages[c].errorSummary
      );
    }));
    colX.push(colX[c - 1] + step);
  }
  let trackEndX = Math.max(badgeEndX + 24, summaryMinEnd);
  for (const t of tracks) {
    if (!t.stages.length) continue;
    const lastIdx = t.stages.length - 1;
    const lastL = t.stageLayouts && t.stageLayouts[lastIdx];
    const tailPad = lastL
      ? lastL.rightPad
      : Math.round(stageLabelSpan(t.stages[lastIdx].name, t.stages[lastIdx].note, t.stages[lastIdx].errorSummary) / 2) + 8;
    const endX = colX[lastIdx] + tailPad;
    if (endX > trackEndX) trackEndX = endX;
  }
  return { colX, trackEndX };
}

export function buildParallelTrackDescriptors(run, parallelBranches) {
  const pbs = Array.isArray(parallelBranches) ? parallelBranches : [];
  return pbs.map((pb) => {
    const childStages = Array.isArray(pb.stages) ? pb.stages : [];
    return {
      kind: 'parallel',
      label: pb.name || 'parallel',
      status: pb.status ? normalizeStatus(pb.status) : worstStatus(childStages),
      durationMillis: pb.durationMillis,
      buildUrl: null,
      restricted: false,
      jobFullName: run.jobFullName || '',
      buildNumber: run.buildNumber ?? '',
      stages: childStages,
      showAllNames: true
    };
  });
}

export function buildDownstreamTrackDescriptors(downstream) {
  const dsList = Array.isArray(downstream) ? downstream : [];
  return dsList.map((ds) => {
    const label = ds.restricted
      ? 'Restricted'
      : `↳ ${formatDownstreamLabel(ds)} ↗`;
    return {
      kind: 'downstream',
      label,
      status: ds.status,
      durationMillis: ds.durationMillis,
      buildUrl: ds.buildUrl,
      restricted: Boolean(ds.restricted),
      jobFullName: ds.jobFullName || '',
      buildNumber: ds.buildNumber ?? '',
      stages: Array.isArray(ds.stages) ? ds.stages : [],
      showAllNames: true
    };
  });
}

export function buildHubTrackDescriptors(run, stage, fallbackKey, ctx = {}) {
  let parallelTracks = buildParallelTrackDescriptors(run, stage && stage.parallelBranches);
  const downstreamTracks = buildDownstreamTrackDescriptors(stage && stage.downstream);
  const rawThreshold = ctx && ctx.parallelThreshold;
  const threshold = (rawThreshold !== undefined && rawThreshold !== null && rawThreshold !== '' && Number.isFinite(Number(rawThreshold)))
    ? Math.max(0, Number(rawThreshold))
    : DEFAULT_PARALLEL_COLLAPSE_THRESHOLD;

  if (threshold > 0 && parallelTracks.length > threshold) {
    const priorityTracks = [];
    const collapsibleTracks = [];
    for (const tr of parallelTracks) {
      if (isParallelBranchPriority(tr)) priorityTracks.push(tr);
      else collapsibleTracks.push(tr);
    }
    if (collapsibleTracks.length >= 2) {
      const expanded = isParallelGroupExpanded(run && run.uid, stage, fallbackKey, ctx.hubOverrides, ctx.hubMode);
      const allSkipped = collapsibleTracks.every((t) => normalizeStatus(t.status) === 'SKIPPED');
      const maxDur = collapsibleTracks.reduce((m, t) => Math.max(m, Number(t.durationMillis) || 0), 0);
      const summary = {
        kind: 'parallel-summary',
        groupKey: parallelGroupKey(run && run.uid, stage, fallbackKey),
        expanded,
        count: collapsibleTracks.length,
        allSkipped,
        branchNames: collapsibleTracks.map((t) => t.label),
        status: worstStatus(collapsibleTracks),
        durationMillis: maxDur > 0 ? maxDur : null,
        stages: [],
        showAllNames: false
      };
      summary.pillW = parallelSummaryPillWidth(summary, ctx.i18n);
      parallelTracks = expanded ? [...parallelTracks, summary] : [...priorityTracks, summary];
    }
  }
  return [...parallelTracks, ...downstreamTracks];
}

export function stackTrackOffsets(measuredTracks, isTopLevel = false) {
  const n = measuredTracks.length;
  if (n === 0) return { dys: [], above: HALF_ROW, below: HALF_ROW };
  if (n === 1) {
    const t = measuredTracks[0];
    return { dys: [0], above: t.above, below: t.below };
  }
  if (n === 2 && measuredTracks[0].below <= 50 && measuredTracks[1].above <= 50) {
    const d0 = -50;
    const d1 = 50;
    return {
      dys: [d0, d1],
      above: Math.max(HALF_ROW, -d0 + measuredTracks[0].above),
      below: Math.max(HALF_ROW, d1 + measuredTracks[1].below)
    };
  }
  const totalH = measuredTracks.reduce((sum, t) => sum + t.above + t.below, 0);
  let cur = -totalH / 2;
  const dys = [];
  let maxAbove = HALF_ROW;
  let maxBelow = HALF_ROW;
  for (const t of measuredTracks) {
    const dy = Math.round(cur + t.above);
    dys.push(dy);
    cur += t.above + t.below;
    if (-dy + t.above > maxAbove) maxAbove = -dy + t.above;
    if (dy + t.below > maxBelow) maxBelow = dy + t.below;
  }
  return { dys, above: maxAbove, below: maxBelow };
}

export function isRedundantParallelBadge(tr) {
  return Boolean(
    tr && tr.kind === 'parallel'
    && Array.isArray(tr.stages) && tr.stages.length === 1
    && String(tr.stages[0].name || '').trim() === String(tr.label || '').trim()
  );
}

export function trackBadgeWidth(tr) {
  if (!tr || tr.kind === 'parallel-summary' || isRedundantParallelBadge(tr)) return 0;
  const shownLen = Math.min(26, String(tr.label || '').length);
  return Math.max(56, Math.min(188, Math.round(shownLen * 6.5 + 18)));
}

export function measureStageLayout(stage, fallbackKey, ctx, depth) {
  const pbs = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  const ds = Array.isArray(stage.downstream) ? stage.downstream : [];
  const isHub = depth < MAX_NEST_DEPTH && (pbs.length > 0 || ds.length > 0);
  const expanded = isHub && isHubExpanded(ctx.run.uid, stage, fallbackKey, ctx.hubOverrides, ctx.hubMode, depth);
  const noteAbove = (stage.note && (stage.note.text || stage.note.title)) ? 42 : 0;
  const labelAbove = labelExtraAbove(stage.name);
  const reasonBelow = (!expanded && stage.errorSummary) ? (isHub ? 28 : 22) : 0;
  const halfSpan = Math.round(stageLabelSpan(stage.name, stage.note, !expanded ? stage.errorSummary : null) / 2);
  const waitLead = waitLeadWidth(stage);

  if (!expanded) {
    const pad = halfSpan + (isHub ? 12 : 8);
    return {
      isHub,
      expanded: false,
      above: HALF_ROW + noteAbove + labelAbove,
      below: HALF_ROW + reasonBelow,
      leftPad: Math.max(pad, waitLead + (isHub ? 22 : 16)),
      rightPad: pad,
      subGroup: null
    };
  }

  const subTracks = buildHubTrackDescriptors(ctx.run, stage, fallbackKey, ctx);
  const subGroup = measureTrackGroup(subTracks, ctx, depth + 1, false);
  const isInlineSingle = subGroup.tracks.length === 1 && subGroup.tracks[0].dy === 0;
  const forkSpan = isInlineSingle ? 14 : FORK_SPAN;
  const hubRightOffset = 20;
  const trackStartOffset = hubRightOffset + forkSpan;
  const badgeEndOffset = subGroup.badgeW > 0 ? trackStartOffset + 6 + subGroup.badgeW : trackStartOffset;
  const { colX: relColX, trackEndX: relTrackEndX } = computeBranchColumns(subGroup.tracks, badgeEndOffset, trackStartOffset + 6);
  const relJoinX = relTrackEndX + forkSpan;

  return {
    isHub: true,
    expanded: true,
    above: Math.max(HALF_ROW + noteAbove + labelAbove, subGroup.above),
    below: Math.max(HALF_ROW, subGroup.below),
    leftPad: Math.max(halfSpan + 12, 34, waitLead + 22),
    rightPad: relJoinX,
    subGroup: {
      ...subGroup,
      forkSpan,
      relColX,
      relTrackEndX,
      relJoinX
    }
  };
}

export function measureTrackGroup(trackDescriptors, ctx, depth, isTopLevel = false) {
  const badgeW = Math.max(0, ...trackDescriptors.map(trackBadgeWidth));
  const measured = trackDescriptors.map((t, tIdx) => {
    if (t && t.kind === 'parallel-summary') {
      return { ...t, stageLayouts: [], above: 24, below: 24 };
    }
    const stageLayouts = t.stages.map((cs, sIdx) =>
      measureStageLayout(cs, `${depth}:${tIdx}:${sIdx}`, ctx, depth));
    let above = HALF_ROW;
    let below = HALF_ROW;
    for (const sl of stageLayouts) {
      if (sl.above > above) above = sl.above;
      if (sl.below > below) below = sl.below;
    }
    return { ...t, stageLayouts, above, below };
  });
  const { dys, above, below } = stackTrackOffsets(measured, isTopLevel);
  for (let i = 0; i < measured.length; i += 1) {
    measured[i].dy = dys[i];
  }
  return { tracks: measured, badgeW, above, below };
}
