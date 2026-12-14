/**
 * FR-26: Proportional horizontal Gantt Timeline SVG renderer for a single run.
 * Visualizes stages, parallelBranches, and downstream builds on a relative time axis,
 * with clickable stage bars (data-stage-node) and data-tip tooltips.
 */

import { escapeXml, normalizeStatus, statusColor } from './icon-pack-c.js';
import { formatDuration, shortJobName } from './subway-geometry.js';

function appendStageGanttRows(run, st, stageStart, depth, rows, safeUrlResolver) {
  const pbs = Array.isArray(st.parallelBranches) ? st.parallelBranches : [];
  const dsList = Array.isArray(st.downstream) ? st.downstream : [];
  const isGroup = pbs.length > 0 || dsList.length > 0;
  const stageDur = Math.max(0, Number(st.durationMillis) || 0);
  const childRows = [];
  let maxChildDur = stageDur;

  if (pbs.length > 0 && depth < 4) {
    let maxPb = 0;
    const pbInfo = pbs.map((pb) => {
      const kids = Array.isArray(pb.stages) ? pb.stages : [];
      const sumKids = kids.reduce((acc, k) => acc + Math.max(0, Number(k.durationMillis) || 0), 0);
      const dur = Math.max(0, Number(pb.durationMillis) || sumKids);
      if (dur > maxPb) maxPb = dur;
      const firstFail = kids.find((k) => ['FAILED', 'ABORTED', 'UNSTABLE'].includes(normalizeStatus(k.status))) || kids[0];
      return { pb, kids, dur, firstFail };
    });
    if (maxPb > maxChildDur) maxChildDur = maxPb;
    for (const { pb, kids, dur, firstFail } of pbInfo) {
      const hasComplexKids = kids.length > 1 || kids.some((k) => (k.parallelBranches && k.parallelBranches.length) || (k.downstream && k.downstream.length));
      childRows.push({
        label: `↳ ${pb.name || 'parallel'}`,
        startMs: stageStart,
        durMs: dur,
        status: pb.status || (firstFail ? firstFail.status : st.status),
        kind: hasComplexKids ? 'group' : 'parallel',
        depth: depth + 1,
        critical: maxPb > 0 && dur === maxPb && pbs.length > 1,
        nodeId: firstFail ? firstFail.nodeId : st.nodeId,
        stageName: firstFail ? firstFail.name : (pb.name || st.name),
        jobFullName: run.jobFullName || '',
        buildNumber: run.buildNumber ?? '',
        errorSummary: firstFail ? firstFail.errorSummary : ''
      });
      if (hasComplexKids) {
        let kidCursor = stageStart;
        for (const kid of kids) {
          kidCursor += appendStageGanttRows(run, kid, kidCursor, depth + 2, childRows, safeUrlResolver);
        }
      }
    }
  }

  if (dsList.length > 0 && depth < 4) {
    let maxDs = 0;
    const dsInfo = dsList.map((ds) => {
      const dur = Math.max(0, Number(ds.durationMillis) || 0);
      if (dur > maxDs) maxDs = dur;
      return { ds, dur };
    });
    if (maxDs > maxChildDur) maxChildDur = maxDs;
    for (const { ds, dur } of dsInfo) {
      const base = ds.displayName || shortJobName(ds.jobFullName);
      const label = ds.restricted ? '↳ Restricted' : `↳ ${base}${ds.buildNumber ? ` #${ds.buildNumber}` : ''} ↗`;
      childRows.push({
        label,
        startMs: stageStart,
        durMs: dur,
        status: ds.status,
        kind: 'downstream',
        depth: depth + 1,
        critical: maxDs > 0 && dur === maxDs && dsList.length > 1,
        href: !ds.restricted && ds.buildUrl && safeUrlResolver ? safeUrlResolver(ds.buildUrl) : null
      });
    }
  }

  const effectiveDur = Math.max(stageDur, maxChildDur);
  rows.push({
    label: depth > 0 ? `↳ ${st.name || 'Stage'}` : (st.name || 'Stage'),
    startMs: stageStart,
    durMs: effectiveDur,
    status: st.status,
    kind: isGroup ? 'group' : (depth > 0 ? 'parallel' : 'stage'),
    depth,
    nodeId: st.nodeId || '',
    stageName: st.name || 'Stage',
    jobFullName: run.jobFullName || '',
    buildNumber: run.buildNumber ?? '',
    errorSummary: st.errorSummary || '',
    nodeName: st.nodeName || ''
  });
  for (const cr of childRows) rows.push(cr);
  return effectiveDur;
}

function buildGanttRows(run, safeUrlResolver) {
  const stages = Array.isArray(run && run.stages) ? run.stages : [];
  const rows = [];
  let cursorMs = 0;
  for (const st of stages) {
    cursorMs += appendStageGanttRows(run, st, cursorMs, 0, rows, safeUrlResolver);
  }
  const totalMs = Math.max(Number(run && run.durationMillis) || 0, cursorMs, 1000);
  return { rows, totalMs };
}

export function renderTimelineSvg(run, safeUrlResolver) {
  const { rows, totalMs } = buildGanttRows(run, safeUrlResolver);
  if (rows.length === 0) {
    const msg = (run && (run.queued || normalizeStatus(run.status) === 'QUEUED'))
      ? `Queued${run.queueWhy ? `: ${String(run.queueWhy).slice(0, 64)}` : '...'}`
      : 'No timeline data recorded for this run.';
    return `<svg viewBox="0 0 420 76" width="420" height="76" role="img" aria-label="No timeline">
      <text x="16" y="42" fill="var(--jfs-muted)" font-size="12">${escapeXml(msg)}</text>
    </svg>`;
  }

  const leftW = 228;
  const chartW = 540;
  const rightPad = 96;
  const svgW = leftW + chartW + rightPad;
  const rowH = 28;
  const topPad = 24;
  const svgH = topPad + rows.length * rowH + 14;

  let gridSvg = '';
  for (let i = 0; i <= 5; i += 1) {
    const frac = i / 5;
    const x = Math.round(leftW + frac * chartW);
    const tLabel = formatDuration(Math.round(totalMs * frac));
    gridSvg += `<line x1="${x}" y1="${topPad - 4}" x2="${x}" y2="${svgH - 8}" stroke="var(--jfs-border)" stroke-width="1" stroke-dasharray="3 3"/>
      <text x="${x}" y="14" text-anchor="middle" fill="var(--jfs-muted)" font-size="10" class="jfs-tabular" font-family="var(--jfs-font-mono)">${escapeXml(tLabel)}</text>`;
  }

  let rowsSvg = '';
  rows.forEach((r, idx) => {
    const y = topPad + idx * rowH;
    const st = normalizeStatus(r.status);
    const col = statusColor(st);
    const barX = Math.round(leftW + (r.startMs / totalMs) * chartW);
    const barW = Math.max(8, Math.round((r.durMs / totalMs) * chartW));
    const isGroup = r.kind === 'group';
    const isDs = r.kind === 'downstream';
    const isChild = r.kind === 'parallel' || isDs;

    if (idx % 2 === 1) {
      rowsSvg += `<rect x="0" y="${y}" width="${svgW}" height="${rowH}" rx="4" fill="var(--jfs-surface-subtle)" fill-opacity="0.55"/>`;
    }

    const labelTrim = r.label.length > 28 ? `${r.label.slice(0, 27)}…` : r.label;
    const labelCol = (st === 'FAILED' || st === 'ABORTED' || st === 'UNSTABLE') ? col
      : isDs ? 'var(--jfs-primary)' : isChild ? 'var(--jfs-muted)' : 'var(--jfs-fg)';
    const durText = formatDuration(r.durMs);
    const tip = [r.label, st, durText, r.nodeName ? `node: ${r.nodeName}` : '', r.errorSummary || ''].filter(Boolean).join(' · ');

    const labelX = 8 + Math.min(3, r.depth || (isChild ? 1 : 0)) * 12;
    let rowContent = `<rect x="0" y="${y}" width="${svgW}" height="${rowH}" rx="4" fill="transparent"/>`
      + `<text x="${labelX}" y="${y + 18}" fill="${labelCol}" font-size="${isChild ? '11' : '11.5'}" font-weight="${isGroup || !isChild ? '600' : '500'}">${escapeXml(labelTrim)}</text>`;
    if (isGroup) {
      rowContent += `<rect x="${barX}" y="${y + 9}" width="${barW}" height="10" rx="5" fill="${col}" fill-opacity="0.22" stroke="${col}" stroke-opacity="0.55" stroke-width="1"/>
        <text x="${barX + barW + 8}" y="${y + 18}" fill="${col}" font-size="10.5" class="jfs-tabular" font-family="var(--jfs-font-mono)" font-weight="600">${escapeXml(durText)}</text>`;
    } else {
      const dash = isDs ? ' stroke="var(--jfs-primary)" stroke-width="1.2" stroke-dasharray="4 2"' : '';
      const cls = st === 'RUNNING' ? ' class="jfs-rail-running"' : '';
      rowContent += `<rect x="${barX}" y="${y + 5}" width="${barW}" height="18" rx="5" fill="${col}" fill-opacity="${r.critical ? '0.85' : '0.45'}"${dash}${cls}/>
        <text x="${barX + barW + 8}" y="${y + 18}" fill="${r.critical ? col : 'var(--jfs-muted)'}" font-size="10.5" class="jfs-tabular" font-family="var(--jfs-font-mono)" font-weight="${r.critical ? '700' : '500'}">${escapeXml(durText)}${r.critical ? ' ★' : ''}</text>`;
    }

    if (r.href) {
      rowsSvg += `<a class="jfs-timeline-row" href="${escapeXml(r.href)}" target="_blank" rel="noopener noreferrer" data-tip="${escapeXml(tip)}">${rowContent}</a>`;
    } else if (r.nodeId) {
      rowsSvg += `<g class="jfs-timeline-row" data-stage-node="1" data-job="${escapeXml(r.jobFullName)}" data-build="${escapeXml(r.buildNumber)}" data-node-id="${escapeXml(r.nodeId)}" data-stage-name="${escapeXml(r.stageName)}" data-stage-status="${st}" data-stage-duration="${escapeXml(durText)}" data-error-summary="${escapeXml(r.errorSummary || '')}" data-tip="${escapeXml(tip)}" role="button" tabindex="0">${rowContent}</g>`;
    } else {
      rowsSvg += `<g data-tip="${escapeXml(tip)}">${rowContent}</g>`;
    }
  });

  return `<svg viewBox="0 0 ${svgW} ${svgH}" width="${svgW}" height="${svgH}" role="img" aria-label="Pipeline timeline">${gridSvg}${rowsSvg}</svg>`;
}
