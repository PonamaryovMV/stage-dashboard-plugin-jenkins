/**
 * Unified executor & lock wait summary banner + active wait collector (Variant 5).
 * Appears above run cards only when at least one running pipeline is waiting for an executor or lock.
 */

import { el } from './fleet-log-helpers.js';
import { formatDuration, formatWaitTooltip } from './subway-geometry.js';

function collectStageWaits(run, stages, out, seen, prefix = '') {
  if (!Array.isArray(stages)) return;
  for (const st of stages) {
    if (!st) continue;
    const name = st.name || 'Stage';
    const fullName = prefix ? `${prefix} › ${name}` : name;
    if (st.waiting === true) {
      const target = String(st.waitTarget || '').trim();
      const reason = st.waitReason || 'agent';
      const dedupeKey = `${run.uid}::${st.nodeId || fullName}::${reason}::${target}`;
      if (!seen.has(dedupeKey)) {
        seen.add(dedupeKey);
        out.push({
          uid: run.uid,
          app: run.app || run.jobFullName || '',
          buildNumber: run.buildNumber ?? 0,
          stageName: fullName,
          reason,
          target,
          message: '',
          pauseMillis: Number(st.pauseMillis) || 0,
          waitSinceMillis: Number(st.waitSinceMillis) || 0,
          isPreStage: false
        });
      }
    }
    if (Array.isArray(st.parallelBranches)) {
      for (const pb of st.parallelBranches) {
        if (!pb) continue;
        const pbPrefix = pb.name ? `${fullName} / ${pb.name}` : fullName;
        collectStageWaits(run, pb.stages, out, seen, pbPrefix);
      }
    }
    if (Array.isArray(st.downstream)) {
      for (const d of st.downstream) {
        if (!d || d.restricted) continue;
        const dsPrefix = d.jobFullName ? `${fullName} → ${d.jobFullName.split('/').pop()}#${d.buildNumber}` : fullName;
        collectStageWaits(run, d.stages, out, seen, dsPrefix);
      }
    }
  }
}

export function collectActiveWaits(runs, i18n = {}) {
  const out = [];
  const seen = new Set();
  const preLabel = i18n['wait.preStage'] || 'pipeline agent';
  for (const run of Array.isArray(runs) ? runs : []) {
    if (!run || run.queued) continue;
    if (run.waiting === true) {
      const target = String(run.waitTarget || '').trim();
      const reason = run.waitReason || 'agent';
      const dedupeKey = `${run.uid}::run::${reason}::${target}`;
      if (!seen.has(dedupeKey)) {
        seen.add(dedupeKey);
        out.push({
          uid: run.uid,
          app: run.app || run.jobFullName || '',
          buildNumber: run.buildNumber ?? 0,
          stageName: preLabel,
          reason,
          target,
          message: run.waitMessage || '',
          pauseMillis: Number(run.waitPauseMillis) || 0,
          waitSinceMillis: Number(run.waitSinceMillis) || 0,
          isPreStage: true
        });
      }
    }
    collectStageWaits(run, run.stages, out, seen, '');
  }
  return out;
}

export function currentWaitMillis(w, now = Date.now()) {
  const since = Number(w && w.waitSinceMillis) || 0;
  const base = Number(w && w.pauseMillis) || 0;
  if (since > 0) return Math.max(base, Math.max(0, now - since));
  return base;
}

function targetChipKey(w) {
  if (w.target) return w.target;
  return w.reason === 'lock' ? 'lock' : 'any';
}

function formatWaitReasonText(w, i18n = {}) {
  if (w.message) return w.message;
  const stageLike = {
    waiting: true,
    pauseMillis: w.pauseMillis,
    waitReason: w.reason,
    waitTarget: w.target
  };
  return formatWaitTooltip(stageLike, i18n).replace(/:\s*[^:]+$/, '') || (i18n['wait.agent'] || 'Waiting for agent');
}

export function renderWaitBanner(bannerEl, runs, state, handlers = {}) {
  if (!bannerEl) return;
  const i18n = (state && state.i18n) || {};
  const waits = collectActiveWaits(runs, i18n);
  bannerEl.textContent = '';
  if (waits.length === 0) {
    bannerEl.classList.add('jfs-hidden');
    return;
  }

  const now = Date.now();
  const byTarget = new Map();
  let maxAll = 0;
  for (const w of waits) {
    const ms = currentWaitMillis(w, now);
    if (ms > maxAll) maxAll = ms;
    const key = targetChipKey(w);
    const cur = byTarget.get(key) || { count: 0, maxMs: 0 };
    cur.count += 1;
    if (ms > cur.maxMs) cur.maxMs = ms;
    byTarget.set(key, cur);
  }

  if (state.waitFilterLabel && !byTarget.has(state.waitFilterLabel)) {
    state.waitFilterLabel = '';
  }

  const head = el('div', 'jfs-wait-banner-head');
  const titleWrap = el('div', 'jfs-wait-banner-left');
  titleWrap.append(el('span', 'jfs-wait-banner-title', `⏳ ${i18n['wait.queueTitle'] || 'Executor queue'}:`));

  const chipsWrap = el('div', 'jfs-wait-chips');
  const makeChip = (key, labelText, maxMs, isAll) => {
    const active = (state.waitFilterLabel || '') === key;
    const chip = el('button', `jfs-wait-chip${active ? ' is-active' : ''}`);
    chip.type = 'button';
    chip.dataset.waitLabel = key;
    chip.setAttribute('aria-pressed', active ? 'true' : 'false');
    chip.append(
      el('span', 'jfs-wait-chip-name', labelText),
      el('span', 'jfs-wait-chip-max jfs-tabular', `${i18n['wait.maxPrefix'] || 'max'} ${formatDuration(maxMs)}`)
    );
    chip.addEventListener('click', () => {
      state.waitFilterLabel = key;
      if (!state.waitTableOpen && typeof handlers.onToggleOpen === 'function') {
        handlers.onToggleOpen(true);
      } else {
        renderWaitBanner(bannerEl, runs, state, handlers);
      }
      if (typeof handlers.onFilterLabel === 'function') handlers.onFilterLabel(key);
    });
    if (isAll) chip.dataset.waitAll = '1';
    return chip;
  };

  chipsWrap.append(makeChip('', `${i18n['wait.all'] || 'All'} (${waits.length})`, maxAll, true));
  const sortedTargets = Array.from(byTarget.entries()).sort((a, b) => b[1].maxMs - a[1].maxMs);
  for (const [key, meta] of sortedTargets) {
    chipsWrap.append(makeChip(key, `${key} (${meta.count})`, meta.maxMs, false));
  }
  titleWrap.append(chipsWrap);

  const isOpen = state.waitTableOpen !== false;
  const toggleBtn = el('button', 'jfs-btn jfs-btn-sm jfs-wait-toggle',
    isOpen ? `${i18n['wait.collapse'] || 'Collapse'} ▴` : `${i18n['wait.expand'] || 'Expand'} ▾`);
  toggleBtn.type = 'button';
  toggleBtn.setAttribute('aria-expanded', isOpen ? 'true' : 'false');
  toggleBtn.addEventListener('click', () => {
    const next = !(state.waitTableOpen !== false);
    if (typeof handlers.onToggleOpen === 'function') {
      handlers.onToggleOpen(next);
    } else {
      state.waitTableOpen = next;
      renderWaitBanner(bannerEl, runs, state, handlers);
    }
  });

  head.append(titleWrap, toggleBtn);
  bannerEl.append(head);

  if (isOpen) {
    const filtered = waits
      .filter((w) => !state.waitFilterLabel || targetChipKey(w) === state.waitFilterLabel)
      .sort((a, b) => currentWaitMillis(b, now) - currentWaitMillis(a, now));

    const wrap = el('div', 'jfs-wait-table-wrap');
    const table = el('table', 'jfs-wait-table');
    const thead = document.createElement('thead');
    const headRow = document.createElement('tr');
    const cols = [
      i18n['wait.colLabel'] || 'Label / resource',
      i18n['wait.colBuild'] || 'Build',
      i18n['wait.colStage'] || 'Stage',
      i18n['wait.colReason'] || 'Reason',
      i18n['wait.colDuration'] || 'Waiting',
      ''
    ];
    cols.forEach((c, idx) => {
      const th = document.createElement('th');
      th.textContent = c;
      if (idx >= 4) th.className = 'is-right';
      headRow.append(th);
    });
    thead.append(headRow);
    table.append(thead);

    const tbody = document.createElement('tbody');
    for (const w of filtered) {
      const tr = document.createElement('tr');
      const tdLabel = document.createElement('td');
      const key = targetChipKey(w);
      const pill = el('span', `jfs-wait-label-pill${w.reason === 'lock' ? ' is-lock' : ''}`, key);
      tdLabel.append(pill);

      const tdBuild = document.createElement('td');
      tdBuild.className = 'jfs-wait-build-cell';
      tdBuild.append(
        el('span', 'jfs-wait-app', w.app),
        el('span', 'jfs-wait-num', ` #${w.buildNumber}`)
      );

      const tdStage = el('td');
      tdStage.className = 'jfs-wait-stage-cell';
      tdStage.textContent = w.stageName;

      const tdReason = document.createElement('td');
      tdReason.className = 'jfs-wait-reason-cell';
      tdReason.textContent = formatWaitReasonText(w, i18n);

      const tdDur = document.createElement('td');
      tdDur.className = 'is-right';
      const durSpan = el('span', 'jfs-wait-dur jfs-tabular', `${formatDuration(currentWaitMillis(w, now))}…`);
      if (w.waitSinceMillis > 0) durSpan.dataset.waitSince = String(w.waitSinceMillis);
      tdDur.append(durSpan);

      const tdAct = document.createElement('td');
      tdAct.className = 'is-right';
      const jumpBtn = el('button', 'jfs-wait-jump-btn', `${i18n['wait.jumpCard'] || 'To card'} ↓`);
      jumpBtn.type = 'button';
      jumpBtn.dataset.jumpUid = w.uid;
      jumpBtn.addEventListener('click', () => {
        if (typeof handlers.onJumpCard === 'function') handlers.onJumpCard(w.uid);
      });
      tdAct.append(jumpBtn);

      tr.append(tdLabel, tdBuild, tdStage, tdReason, tdDur, tdAct);
      tbody.append(tr);
    }
    table.append(tbody);
    wrap.append(table);
    bannerEl.append(wrap);
  }

  bannerEl.classList.remove('jfs-hidden');
}
