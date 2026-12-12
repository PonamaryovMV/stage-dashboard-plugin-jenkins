/**
 * Geometry, layout offsets, SVG path builders, and formatting helpers
 * for the Fleet Stages Subway Graph renderer.
 */

import { normalizeStatus } from './icon-pack-c.js';

export const R_REGULAR = 11.5;
export const R_CHILD = 10;
export const R_HUB = 18;
export const ARC_R = 22;
export const FORK_SPAN = ARC_R * 2;
export const DELTA_DOWNSTREAM = 84;
export const PARALLEL_STEP = 78;

export function formatDuration(ms) {
  if (ms === null || ms === undefined || ms < 0) return '—';
  if (ms < 1000) return `${(ms / 1000).toFixed(1)}s`;
  const totalSec = Math.floor(ms / 1000);
  if (totalSec < 60) return `${totalSec}s`;
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  if (min < 60) return sec > 0 ? `${min}m ${String(sec).padStart(2, '0')}s` : `${min}m`;
  const hr = Math.floor(min / 60);
  return `${hr}h ${String(min % 60).padStart(2, '0')}m`;
}

export function stageLabelSpan(name, note = null) {
  const len = name ? String(name).length : 0;
  let span = Math.max(82, Math.min(148, Math.round(len * 6.6 + 22)));
  if (note && (note.text || note.title)) {
    const lineLen = Math.max(
      note.title ? Math.min(28, String(note.title).length) : 0,
      note.text ? Math.min(30, String(note.text).length) : 0
    );
    const noteSpan = Math.min(206, Math.max(118, Math.round(lineLen * 6.0 + 30)));
    span = Math.max(span, noteSpan);
  }
  return span;
}

export function stepBetweenNames(nameA, nameB, extra = 0, noteA = null, noteB = null) {
  return Math.max(82, Math.round((stageLabelSpan(nameA, noteA) + stageLabelSpan(nameB, noteB)) / 2) + extra);
}

export function shortJobName(jobFullName) {
  if (!jobFullName) return 'downstream';
  const parts = String(jobFullName).split('/').filter(Boolean);
  return parts.length ? parts[parts.length - 1] : String(jobFullName);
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
  if (count === 1) return [DELTA_DOWNSTREAM];
  if (count === 2) return [-50, 50];
  const out = [];
  for (let i = 0; i < count; i += 1) {
    out.push(Math.round((i - (count - 1) / 2) * PARALLEL_STEP));
  }
  return out;
}

export function isHubExpanded(runUid, stage, idx, hubOverrides, hubMode = 'auto') {
  const hubKey = `${runUid}::${stage.nodeId || idx}`;
  if (hubOverrides && hubOverrides.has(hubKey)) return hubOverrides.get(hubKey);
  if (hubMode === 'all') return true;
  if (hubMode === 'none') return false;
  const st = normalizeStatus(stage.status);
  const pbs = Array.isArray(stage.parallelBranches) ? stage.parallelBranches : [];
  const dsList = Array.isArray(stage.downstream) ? stage.downstream : [];
  if (hubMode === 'failed') {
    const isErr = (s) => s === 'FAILED' || s === 'ABORTED' || s === 'UNSTABLE';
    return isErr(st) || pbs.some((b) => isErr(normalizeStatus(b.status)) || (b.stages || []).some((c) => isErr(normalizeStatus(c.status))))
      || dsList.some((d) => isErr(normalizeStatus(d.status)));
  }
  if (pbs.length > 0) return true;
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

export function computeBranchColumns(tracks, badgeEndX) {
  const maxCols = Math.max(0, ...tracks.map((t) => t.stages.length));
  if (maxCols === 0) return { colX: [], trackEndX: badgeEndX + 24 };
  const colX = [];
  const firstPad = Math.max(34, ...tracks.map((t) => (t.stages[0]
    ? Math.round(stageLabelSpan(t.stages[0].name, t.stages[0].note) / 2) + 8 : 34)));
  colX.push(badgeEndX + firstPad);
  for (let c = 1; c < maxCols; c += 1) {
    const step = Math.max(82, ...tracks.map((t) => (t.stages[c] && t.stages[c - 1]
      ? stepBetweenNames(t.stages[c - 1].name, t.stages[c].name, 0, t.stages[c - 1].note, t.stages[c].note) : 82)));
    colX.push(colX[c - 1] + step);
  }
  const tailPad = Math.max(28, ...tracks.map((t) => {
    const last = t.stages[t.stages.length - 1];
    return last ? Math.round(stageLabelSpan(last.name, last.note) / 2) + 8 : 28;
  }));
  return { colX, trackEndX: colX[colX.length - 1] + tailPad };
}
