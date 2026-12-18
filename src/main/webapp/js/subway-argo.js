/**
 * FR-10 Option 3 + Variant 3 (k8sCard) + Option 1B (Compact 2-row Summary Card):
 * Argo CD Live Cluster Inline Tail Extension with expand/collapse toggle.
 */

import { escapeXml } from './icon-pack-c.js';

const NODE_W = 194;
const NODE_H = 42;
const COL_GAP = 36;
const ROW_STEP = 50;

const KIND_TIER = {
  application: 0, service: 1, ingress: 1, deployment: 1, rollout: 1,
  statefulset: 1, daemonset: 1, replicaset: 2, pod: 3
};

function argoStatusColor(status, message) {
  const s = String(status || '').toLowerCase();
  const m = String(message || '').toLowerCase();
  if (s === 'degraded' || s === 'missing' || m.includes('crashloop') || m.includes('oomkilled') || m.includes('err')) {
    return 'var(--jfs-err)';
  }
  if (s === 'outofsync') {
    return 'var(--jfs-warn)';
  }
  if (s === 'progressing' || s === 'suspended' || s === 'running') {
    return 'var(--jfs-primary)';
  }
  if (s === 'healthy' || s === 'synced') return 'var(--jfs-ok)';
  if (s === 'unknown') return 'var(--jfs-warn)';
  return 'var(--jfs-muted)';
}

function effectiveNodeStatus(res) {
  const health = String((res && res.healthStatus) || '').trim();
  const sync = String((res && res.syncStatus) || '').trim();
  return health || sync || 'Unknown';
}

function compactBadgeLabel(res) {
  const msg = String(res.message || '');
  if (/crashloopbackoff/i.test(msg)) return 'CrashLoop';
  if (/oomkilled/i.test(msg)) return 'OOMKilled';
  return effectiveNodeStatus(res).slice(0, 12);
}

export function safeArgoLink(serverUrl, appName) {
  if (!serverUrl || !appName) return null;
  const s = String(serverUrl).trim();
  const firstApp = String(appName).split(',').map((x) => x.trim()).find(Boolean);
  if (!firstApp || !/^https?:\/\/[^\s"'<>]+$/i.test(s)) return null;
  return `${s.replace(/\/+$/, '')}/applications/${encodeURIComponent(firstApp)}`;
}

function safeArgoResourceLink(serverUrl, fallbackAppName, res) {
  if (!serverUrl || !res) return null;
  const s = String(serverUrl).trim();
  if (!/^https?:\/\/[^\s"'<>]+$/i.test(s)) return null;
  const base = s.replace(/\/+$/, '');
  const kind = String(res.kind || '').trim();
  const name = String(res.name || '').trim();
  const owningApp = String(res.appName || '').trim()
    || String(fallbackAppName || '').split(',').map((x) => x.trim()).find(Boolean);
  if (kind.toLowerCase() === 'application') {
    const targetApp = name || owningApp;
    return targetApp ? `${base}/applications/${encodeURIComponent(targetApp)}` : null;
  }
  if (!owningApp) return null;
  const appUrl = `${base}/applications/${encodeURIComponent(owningApp)}`;
  const ns = String(res.namespace || '').trim();
  if (kind && name && ns) {
    const group = String(res.group || '').trim();
    return `${appUrl}?node=${encodeURIComponent(`${group}/${kind}/${ns}/${name}`)}`;
  }
  return appUrl;
}

function groupIntoColumns(argoCd) {
  const raw = Array.isArray(argoCd.resources) ? argoCd.resources : [];
  const rootNames = new Set(String(argoCd.appName || '').split(',').map((s) => s.trim()).filter(Boolean));
  const appNodes = raw.filter((r) => String(r.kind || '').toLowerCase() === 'application');
  const hasAppParent = appNodes.some((a) => Array.isArray(a.parentUids) && a.parentUids.length > 0);
  const hasChildApp = appNodes.some((a) => !rootNames.has(String(a.name || '').trim()));
  const isAppOfApps = appNodes.length > 1 && (hasAppParent || (rootNames.size > 0 && hasChildApp));

  const tiers = isAppOfApps ? [[], [], [], [], []] : [[], [], [], []];
  for (const r of raw) {
    const k = String(r.kind || '').toLowerCase();
    if (k === 'application') {
      const hasParent = Array.isArray(r.parentUids) && r.parentUids.length > 0;
      const isRoot = !isAppOfApps || (!hasParent && (rootNames.size === 0 || rootNames.has(String(r.name || '').trim())));
      tiers[isRoot ? 0 : 1].push(r);
    } else {
      const base = k in KIND_TIER ? KIND_TIER[k] : 1;
      tiers[isAppOfApps ? base + 1 : base].push(r);
    }
  }
  if (tiers[0].length === 0 && argoCd.appName) {
    tiers[0].push({
      kind: 'Application', name: argoCd.appName,
      healthStatus: argoCd.healthStatus || argoCd.syncStatus || 'Unknown',
      message: argoCd.error || ''
    });
  }
  return tiers.filter((col) => col.length > 0);
}

function hexPoints(cx, cy, r) {
  const pts = [];
  for (let i = 0; i < 6; i += 1) {
    const a = (Math.PI / 3) * i - Math.PI / 2;
    pts.push(`${(cx + r * Math.cos(a)).toFixed(1)},${(cy + r * Math.sin(a)).toFixed(1)}`);
  }
  return pts.join(' ');
}

export function computeArgoTailSize(argoCd, expanded = true) {
  if (!argoCd || (!argoCd.appName && (!Array.isArray(argoCd.resources) || argoCd.resources.length === 0))) {
    return { halfH: 0, boxH: 0, cols: [] };
  }
  if (!expanded) return { halfH: 26, boxH: 52, cols: [] };
  const cols = groupIntoColumns(argoCd);
  const maxRows = Math.max(1, ...cols.map((c) => c.length));
  const boxH = Math.max(76, maxRows * ROW_STEP + 38);
  return { halfH: Math.ceil(boxH / 2), boxH, cols };
}

function renderCollapsedArgoCard(argoCd, anchorX, yMain, boxX, hubId, headerTip, headerColor, i18n = {}) {
  const syncText = String(argoCd.syncStatus || 'Unknown');
  const healthText = String(argoCd.healthStatus || 'Unknown');
  const syncCol = argoStatusColor(syncText, '');
  const resCount = Array.isArray(argoCd.resources) ? argoCd.resources.length : 0;
  const appLabel = String(argoCd.appName || 'argo-app');
  const row1Raw = `ARGO · ${appLabel}`;
  const row1 = row1Raw.length > 26 ? `${row1Raw.slice(0, 25)}…` : row1Raw;

  const syncW = Math.max(44, Math.round(syncText.length * 5.7 + 12));
  const healthW = Math.max(48, Math.round(healthText.length * 5.7 + 12));
  const tailText = argoCd.resourcesHidden
    ? `${argoCd.hiddenResourceCount} res (>${argoCd.resourceLimit})`
    : (argoCd.error && resCount === 0 ? 'error' : `${resCount} res`);
  const row2W = syncW + 5 + healthW + 8 + tailText.length * 5.8;
  const boxW = Math.max(204, Math.round(Math.max(row1.length * 6.5 + 38, row2W + 24)));
  const boxH = 52;
  const boxY = Math.round(yMain - 26);

  let svg = `<line x1="${anchorX}" y1="${yMain}" x2="${boxX}" y2="${yMain}" stroke="${headerColor}" stroke-width="2" stroke-dasharray="5 4" stroke-opacity="0.75"/>`;
  svg += `<path d="M${boxX - 6} ${yMain - 4}l5 4-5 4" fill="none" stroke="${headerColor}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`;
  const expandHint = i18n['argo.clickToExpand'] || 'click to expand';
  svg += `<g class="jfs-node-hit" data-hub-id="${escapeXml(hubId)}" data-gx="${Math.round(boxX + boxW / 2)}" data-gy="${Math.round(yMain)}" role="button" tabindex="0" aria-expanded="false" data-tip="${escapeXml(`${headerTip} · ${expandHint}`)}">
    <rect x="${boxX}" y="${boxY}" width="${boxW}" height="${boxH}" rx="8" fill="var(--jfs-card)" stroke="${headerColor}" stroke-opacity="0.65" stroke-width="1.4"/>
    <text x="${boxX + 11}" y="${boxY + 19}" fill="var(--jfs-fg)" font-size="10.5" font-weight="700">${escapeXml(row1)}</text>
    <text x="${boxX + boxW - 14}" y="${boxY + 19}" text-anchor="middle" fill="${headerColor}" font-size="11" font-weight="700">▸</text>
    <rect x="${boxX + 11}" y="${boxY + 26}" width="${syncW}" height="17" rx="8.5" fill="${syncCol}" fill-opacity="0.16"/>
    <text x="${boxX + 11 + syncW / 2}" y="${boxY + 37.5}" text-anchor="middle" fill="${syncCol}" font-size="8.8" font-weight="700">${escapeXml(syncText)}</text>
    <rect x="${boxX + 16 + syncW}" y="${boxY + 26}" width="${healthW}" height="17" rx="8.5" fill="${headerColor}" fill-opacity="0.16"/>
    <text x="${boxX + 16 + syncW + healthW / 2}" y="${boxY + 37.5}" text-anchor="middle" fill="${headerColor}" font-size="8.8" font-weight="700">${escapeXml(healthText)}</text>
    <text x="${boxX + boxW - 10}" y="${boxY + 37.5}" text-anchor="end" fill="${argoCd.error && resCount === 0 ? 'var(--jfs-err)' : 'var(--jfs-muted)'}" font-size="9.5" font-family="var(--jfs-font-mono)" font-weight="600">${escapeXml(tailText)}</text>
  </g>`;
  return { svg, rightX: boxX + boxW, bottomY: boxY + boxH };
}

export function renderArgoInlineTail(argoCd, anchorX, yMain, minBoxX, opts = {}) {
  const { expanded = true, hubId = '', i18n = {} } = opts;
  const { boxH, cols } = computeArgoTailSize(argoCd, expanded);
  if (!boxH) return { svg: '', rightX: 0, bottomY: 0 };

  const boxX = Math.max(anchorX + 34, minBoxX);
  const syncText = argoCd.syncStatus || 'Unknown';
  const healthText = argoCd.healthStatus || 'Unknown';
  const headerColor = argoStatusColor(healthText, argoCd.error);
  const cluster = argoCd.clusterName || argoCd.envName || '';
  const hiddenNote = argoCd.resourcesHidden
    ? `${argoCd.hiddenResourceCount} res hidden (limit ${argoCd.resourceLimit})`
    : '';
  const headerTip = [argoCd.appName, cluster ? `cluster: ${cluster}` : '', `${syncText} / ${healthText}`, argoCd.revision ? `rev: ${argoCd.revision}` : '', hiddenNote, argoCd.error || ''].filter(Boolean).join(' · ');

  if (!expanded) {
    return renderCollapsedArgoCard(argoCd, anchorX, yMain, boxX, hubId, headerTip, headerColor, i18n);
  }

  const headerText = `LIVE CLUSTER · ${argoCd.appName || 'argo-app'} · ${syncText}/${healthText}${argoCd.resourcesHidden ? ` · ${argoCd.hiddenResourceCount} res (>${argoCd.resourceLimit})` : ''}`;
  const pillW = Math.max(196, Math.round(headerText.length * 6.2 + 24));
  const colsW = cols.length > 0 ? cols.length * NODE_W + (cols.length - 1) * COL_GAP : 240;
  const boxW = Math.max(pillW + 48, colsW + 32);
  const boxY = Math.round(yMain - boxH / 2);
  const startNodeX = boxX + 16;

  let svg = `<line x1="${anchorX}" y1="${yMain}" x2="${boxX}" y2="${yMain}" stroke="${headerColor}" stroke-width="2" stroke-dasharray="5 4" stroke-opacity="0.75"/>`;
  svg += `<path d="M${boxX - 6} ${yMain - 4}l5 4-5 4" fill="none" stroke="${headerColor}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`;
  svg += `<rect x="${boxX}" y="${boxY}" width="${boxW}" height="${boxH}" rx="12" fill="var(--jfs-bg)" fill-opacity="0.65" stroke="${headerColor}" stroke-opacity="0.55" stroke-dasharray="4 3" stroke-width="1.5"/>`;

  const argoHref = safeArgoLink(argoCd.serverUrl, argoCd.appName);
  const pillInner = `<g data-tip="${escapeXml(headerTip)}">
    <rect x="${boxX + 14}" y="${boxY - 11}" width="${pillW}" height="22" rx="6" fill="var(--jfs-card)" stroke="${headerColor}" stroke-opacity="0.8" stroke-width="1.3"/>
    <text x="${boxX + 14 + pillW / 2}" y="${boxY + 3.5}" text-anchor="middle" fill="${headerColor}" font-size="9.5" font-weight="700" letter-spacing="0.03em">${escapeXml(headerText)}</text>
  </g>`;
  svg += argoHref ? `<a href="${escapeXml(argoHref)}" target="_blank" rel="noopener noreferrer">${pillInner}</a>` : pillInner;
  const collapseTip = i18n['argo.collapseTree'] || 'Collapse Argo CD resource tree';
  svg += `<g class="jfs-node-hit" data-hub-id="${escapeXml(hubId)}" data-gx="${Math.round(boxX + boxW - 16)}" data-gy="${Math.round(boxY)}" role="button" tabindex="0" aria-expanded="true" data-tip="${escapeXml(collapseTip)}">
    <rect x="${boxX + boxW - 26}" y="${boxY - 11}" width="20" height="22" rx="6" fill="var(--jfs-card)" stroke="${headerColor}" stroke-opacity="0.8" stroke-width="1.3"/>
    <text x="${boxX + boxW - 16}" y="${boxY + 3.5}" text-anchor="middle" fill="${headerColor}" font-size="11" font-weight="700">▾</text>
  </g>`;

  if (argoCd.error && (!argoCd.resources || argoCd.resources.length === 0)) {
    svg += `<text x="${boxX + 16}" y="${yMain + 4}" fill="var(--jfs-err)" font-size="10.5" font-weight="600">${escapeXml(String(argoCd.error).slice(0, 56))}</text>`;
    return { svg, rightX: boxX + boxW, bottomY: boxY + boxH };
  }

  const placed = cols.map((col, cIdx) => {
    const x = startNodeX + cIdx * (NODE_W + COL_GAP);
    const colH = col.length * ROW_STEP - (ROW_STEP - NODE_H);
    const topY = boxY + 22 + Math.max(0, (boxH - 32 - colH) / 2);
    return col.map((res, rIdx) => ({ res, x, y: Math.round(topY + rIdx * ROW_STEP) }));
  });

  let edgesSvg = '';
  for (let c = 0; c < placed.length - 1; c += 1) {
    const leftNodes = placed[c];
    for (const rn of placed[c + 1]) {
      const parents = Array.isArray(rn.res.parentUids) && rn.res.parentUids.length
        ? leftNodes.filter((ln) => rn.res.parentUids.some((uid) => ln.res.uid === uid || (ln.res.name && String(uid).includes(ln.res.name))))
        : [];
      const fallback = leftNodes.find((ln) => /deployment|statefulset|daemonset|application/i.test(ln.res.kind || ''))
        || leftNodes[Math.min(leftNodes.length - 1, Math.floor(leftNodes.length / 2))];
      const edgeCol = argoStatusColor(effectiveNodeStatus(rn.res), rn.res.message);
      for (const ln of (parents.length ? parents : [fallback])) {
        const x1 = ln.x + NODE_W, y1 = ln.y + NODE_H / 2, x2 = rn.x, y2 = rn.y + NODE_H / 2, mx = (x1 + x2) / 2;
        edgesSvg += `<path d="M${x1} ${y1} C${mx} ${y1}, ${mx} ${y2}, ${x2} ${y2}" fill="none" stroke="${edgeCol}" stroke-opacity="0.55" stroke-width="1.6"/>`;
      }
    }
  }

  let nodesSvg = '';
  for (const col of placed) {
    for (const { res, x, y } of col) {
      const healthTextRaw = String(res.healthStatus || '').trim();
      const syncTextRaw = String(res.syncStatus || '').trim();
      const primaryStatus = effectiveNodeStatus(res);
      const colCss = argoStatusColor(primaryStatus, res.message);
      const isErr = colCss === 'var(--jfs-err)';
      const hasBothStatuses = Boolean(healthTextRaw && syncTextRaw);
      const healthBadge = compactBadgeLabel(res);
      const syncBadge = syncTextRaw.slice(0, 12);
      const badgeW = hasBothStatuses
        ? Math.max(54, Math.min(80, Math.round(Math.max(healthBadge.length, syncBadge.length) * 5.2 + 12)))
        : Math.max(52, Math.min(82, Math.round(healthBadge.length * 5.6 + 14)));
      const badgeX = x + NODE_W - badgeW - 7;
      const textX = x + 29;
      const maxNameChars = Math.max(7, Math.floor((badgeX - textX - 6) / 5.7));
      const rawName = String(res.name || '');
      const nameTrim = rawName.length > maxNameChars ? `${rawName.slice(0, maxNameChars - 1)}…` : rawName;
      const nodeHref = safeArgoResourceLink(argoCd.serverUrl, argoCd.appName, res);
      const statusSummary = [syncTextRaw, healthTextRaw].filter(Boolean).join(' / ') || 'Unknown';
      const baseTip = `${res.kind || 'Resource'} ${rawName} · ${statusSummary}${res.message ? ` — ${res.message}` : ''}`;
      const tip = nodeHref ? `${baseTip} · Открыть в Argo CD` : baseTip;
      const syncColCss = argoStatusColor(syncTextRaw, '');
      const badgesSvg = hasBothStatuses
        ? `<rect x="${badgeX}" y="${y + 4}" width="${badgeW}" height="15" rx="7.5" fill="${syncColCss}" fill-opacity="0.18"/>
           <text x="${badgeX + badgeW / 2}" y="${y + 14.3}" text-anchor="middle" fill="${syncColCss}" font-size="8.2" font-weight="700">${escapeXml(syncBadge)}</text>
           <rect x="${badgeX}" y="${y + 22}" width="${badgeW}" height="15" rx="7.5" fill="${colCss}" fill-opacity="0.18"/>
           <text x="${badgeX + badgeW / 2}" y="${y + 32.3}" text-anchor="middle" fill="${colCss}" font-size="8.2" font-weight="700">${escapeXml(healthBadge)}</text>`
        : `<rect x="${badgeX}" y="${y + 12}" width="${badgeW}" height="18" rx="9" fill="${colCss}" fill-opacity="0.18"/>
           <text x="${badgeX + badgeW / 2}" y="${y + 24.2}" text-anchor="middle" fill="${colCss}" font-size="8.8" font-weight="700">${escapeXml(healthBadge)}</text>`;

      const nodeGroup = `<g data-tip="${escapeXml(tip)}">
        <rect x="${x}" y="${y}" width="${NODE_W}" height="${NODE_H}" rx="8" fill="${isErr ? colCss : 'var(--jfs-card)'}" fill-opacity="${isErr ? '0.09' : '1'}" stroke="${colCss}" stroke-opacity="${isErr ? '0.75' : '0.6'}" stroke-width="1.35"/>
        <polygon points="${hexPoints(x + 15, y + 21, 7.5)}" fill="var(--jfs-primary)" fill-opacity="0.18" stroke="var(--jfs-primary)" stroke-width="1.35" stroke-linejoin="round"/>
        <text x="${textX}" y="${y + 17}" fill="var(--jfs-fg)" font-size="10.5" font-weight="700">${escapeXml(res.kind || 'Resource')}</text>
        <text x="${textX}" y="${y + 31}" fill="var(--jfs-muted)" font-size="9.5" font-family="var(--jfs-font-mono)">${escapeXml(nameTrim)}</text>
        ${badgesSvg}
      </g>`;
      nodesSvg += nodeHref
        ? `<a href="${escapeXml(nodeHref)}" target="_blank" rel="noopener noreferrer" class="jfs-argo-node-link">${nodeGroup}</a>`
        : nodeGroup;
    }
  }
  return { svg: svg + edgesSvg + nodesSvg, rightX: boxX + boxW, bottomY: boxY + boxH };
}
