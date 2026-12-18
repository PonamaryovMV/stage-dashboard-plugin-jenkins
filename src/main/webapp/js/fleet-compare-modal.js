/**
 * Build Comparison modal (#A50): compares a target build with Last Success or Previous Build,
 * highlighting regressed/fixed/slower/faster stages, Git commit changes, and JUnit test deltas.
 */
import { el, trapFocusTab } from './fleet-log-helpers.js';
import { normalizeStatus } from './icon-pack-c.js';
import { formatDuration } from './subway-geometry.js';

export function formatSignedDelta(deltaMs) {
  const n = Number(deltaMs) || 0;
  if (Math.abs(n) < 500) return '0s';
  const sign = n > 0 ? '+' : '−';
  return `${sign}${formatDuration(Math.abs(n))}`;
}

export function compareBadgeClass(changeType) {
  const t = String(changeType || 'UNCHANGED').toUpperCase();
  if (t === 'REGRESSED' || t === 'SLOWER') return 'is-bad';
  if (t === 'FIXED' || t === 'FASTER') return 'is-good';
  if (t === 'ADDED') return 'is-info';
  if (t === 'REMOVED') return 'is-muted';
  return 'is-neutral';
}

export async function openCompareModal({ compareEndpoint, job, build, i18n = {}, onError }) {
  const prevFocused = typeof document !== 'undefined' ? document.activeElement : null;
  let currentMode = 'lastSuccess';

  const backdrop = el('div', 'jfs-modal-backdrop');
  const modal = el('div', 'jfs-modal jfs-modal-wide');
  modal.setAttribute('role', 'dialog');
  modal.setAttribute('aria-modal', 'true');

  const head = el('div', 'jfs-modal-head');
  const titleEl = el('h2', 'jfs-modal-title', `${i18n['compare.title'] || 'Compare Build'}: ${job} #${build}`);
  titleEl.id = 'jfs-compare-modal-title';
  modal.setAttribute('aria-labelledby', titleEl.id);
  const closeBtn = el('button', 'jfs-btn jfs-btn-sm', '×');
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', i18n['rebuild.cancel'] || 'Close');
  head.append(titleEl, closeBtn);

  const modeBar = el('div', 'jfs-compare-modes');
  const lastSuccessBtn = el('button', 'jfs-btn jfs-btn-sm is-active', i18n['compare.lastSuccess'] || 'With Last Success');
  lastSuccessBtn.type = 'button';
  lastSuccessBtn.dataset.compareMode = 'lastSuccess';
  const prevBtn = el('button', 'jfs-btn jfs-btn-sm', i18n['compare.previous'] || 'With Previous');
  prevBtn.type = 'button';
  prevBtn.dataset.compareMode = 'previous';
  modeBar.append(lastSuccessBtn, prevBtn);

  const body = el('div', 'jfs-modal-body jfs-compare-body');
  const foot = el('div', 'jfs-modal-foot');
  const closeFootBtn = el('button', 'jfs-btn', i18n['compare.close'] || 'Close');
  closeFootBtn.type = 'button';
  foot.append(closeFootBtn);

  modal.append(head, modeBar, body, foot);
  backdrop.append(modal);
  (document.getElementById('jfs-root') || document.body).append(backdrop);

  const close = () => {
    document.removeEventListener('keydown', onKey);
    backdrop.remove();
    if (prevFocused && prevFocused.isConnected && typeof prevFocused.focus === 'function') {
      prevFocused.focus();
    }
  };
  const onKey = (e) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      close();
    } else if (e.key === 'Tab') {
      trapFocusTab(modal, e);
    }
  };
  document.addEventListener('keydown', onKey);
  closeBtn.addEventListener('click', close);
  closeFootBtn.addEventListener('click', close);
  backdrop.addEventListener('click', (e) => { if (e.target === backdrop) close(); });

  function renderComparison(data) {
    body.textContent = '';
    const target = data && data.target;
    const base = data && data.base;
    if (!base) {
      body.append(el('div', 'jfs-compare-empty', i18n['compare.noBaseline'] || 'No baseline build found for comparison.'));
      return;
    }

    const summaryBar = el('div', 'jfs-compare-summary');
    const pairLine = el('div', 'jfs-compare-pair');
    const baseDot = el('span', 'jfs-status-dot');
    baseDot.dataset.status = normalizeStatus(base.status);
    const targetDot = el('span', 'jfs-status-dot');
    targetDot.dataset.status = normalizeStatus(target.status);
    pairLine.append(
      baseDot, el('strong', null, `#${base.buildNumber}`),
      el('span', 'jfs-compare-muted', ` (${formatDuration(base.durationMillis)})`),
      el('span', 'jfs-compare-arrow', ' → '),
      targetDot, el('strong', null, `#${target.buildNumber}`),
      el('span', 'jfs-compare-muted', ` (${formatDuration(target.durationMillis)})`),
      el('span', `jfs-compare-pill ${data.durationDeltaMillis > 2000 ? 'is-bad' : data.durationDeltaMillis < -2000 ? 'is-good' : 'is-neutral'}`, formatSignedDelta(data.durationDeltaMillis))
    );
    summaryBar.append(pairLine);

    if (data.commitChanged || data.branchChanged) {
      const gitRow = el('div', 'jfs-compare-meta-row');
      const baseGit = [base.gitBranch, base.gitCommitShort].filter(Boolean).join(' @ ') || '—';
      const targetGit = [target.gitBranch, target.gitCommitShort].filter(Boolean).join(' @ ') || '—';
      gitRow.append(
        el('span', 'jfs-compare-pill is-info', i18n['compare.gitChanged'] || 'Git changed'),
        el('span', 'jfs-compare-mono', `${baseGit} → ${targetGit}`)
      );
      summaryBar.append(gitRow);
    }

    if ((target.testSummary && target.testSummary.total > 0) || (base.testSummary && base.testSummary.total > 0)) {
      const tFail = target.testSummary ? (Number(target.testSummary.failed) || 0) : 0;
      const bFail = base.testSummary ? (Number(base.testSummary.failed) || 0) : 0;
      const tTot = target.testSummary ? (Number(target.testSummary.total) || 0) : 0;
      const bTot = base.testSummary ? (Number(base.testSummary.total) || 0) : 0;
      const failDiff = tFail - bFail;
      const testRow = el('div', 'jfs-compare-meta-row');
      testRow.append(
        el('span', `jfs-compare-pill ${failDiff > 0 ? 'is-bad' : failDiff < 0 ? 'is-good' : 'is-neutral'}`,
          `${i18n['tests.label'] || 'Tests'}: ${bFail}/${bTot} → ${tFail}/${tTot}`)
      );
      summaryBar.append(testRow);
    }
    body.append(summaryBar);

    const stages = Array.isArray(data.stages) ? data.stages : [];
    const table = el('table', 'jfs-compare-table');
    const thead = document.createElement('thead');
    const htr = document.createElement('tr');
    for (const colTitle of [
      i18n['compare.colStage'] || 'Stage',
      `#${base.buildNumber}`,
      `#${target.buildNumber}`,
      i18n['compare.colDelta'] || 'Delta'
    ]) {
      htr.append(el('th', null, colTitle));
    }
    thead.append(htr);
    table.append(thead);

    const tbody = document.createElement('tbody');
    for (const st of stages) {
      const tr = document.createElement('tr');
      tr.className = `jfs-compare-row ${compareBadgeClass(st.changeType)}`;

      const nameTd = el('td', 'jfs-compare-stage-cell');
      nameTd.append(el('div', 'jfs-compare-stage-name', st.name || 'Stage'));
      if (st.targetErrorSummary) {
        nameTd.append(el('div', 'jfs-compare-stage-err', st.targetErrorSummary));
      }

      const baseTd = el('td', 'jfs-compare-val');
      if (st.baseStatus) {
        const d = el('span', 'jfs-status-dot');
        d.dataset.status = normalizeStatus(st.baseStatus);
        baseTd.append(d, el('span', 'jfs-tabular', formatDuration(st.baseDurationMillis)));
      } else {
        baseTd.append(el('span', 'jfs-compare-muted', '—'));
      }

      const targetTd = el('td', 'jfs-compare-val');
      if (st.targetStatus) {
        const d = el('span', 'jfs-status-dot');
        d.dataset.status = normalizeStatus(st.targetStatus);
        targetTd.append(d, el('span', 'jfs-tabular', formatDuration(st.targetDurationMillis)));
      } else {
        targetTd.append(el('span', 'jfs-compare-muted', '—'));
      }

      const deltaTd = el('td', 'jfs-compare-delta');
      const pctText = st.durationDeltaPct !== null && st.durationDeltaPct !== undefined
        ? ` (${st.durationDeltaPct > 0 ? '+' : ''}${st.durationDeltaPct}%)`
        : '';
      const deltaLabel = st.changeType === 'ADDED' || st.changeType === 'REMOVED'
        ? st.changeType
        : `${formatSignedDelta(st.durationDeltaMillis)}${pctText}`;
      deltaTd.append(el('span', `jfs-compare-pill ${compareBadgeClass(st.changeType)}`, deltaLabel));
      if (st.changeType === 'REGRESSED' || st.changeType === 'FIXED') {
        deltaTd.append(el('span', `jfs-compare-pill ${compareBadgeClass(st.changeType)}`, st.changeType));
      }

      tr.append(nameTd, baseTd, targetTd, deltaTd);
      tbody.append(tr);
    }
    table.append(tbody);
    body.append(table);
  }

  async function loadMode(mode) {
    currentMode = mode;
    lastSuccessBtn.classList.toggle('is-active', mode === 'lastSuccess');
    prevBtn.classList.toggle('is-active', mode === 'previous');
    body.textContent = '';
    body.append(el('div', 'jfs-compare-empty', i18n['compare.loading'] || 'Comparing builds...'));
    const url = new URL(compareEndpoint);
    url.searchParams.set('job', job);
    url.searchParams.set('build', String(build));
    url.searchParams.set('mode', mode);
    try {
      const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin' });
      if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
      const data = await resp.json();
      if (currentMode === mode) renderComparison(data);
    } catch (err) {
      body.textContent = '';
      body.append(el('div', 'jfs-modal-error', err.message || i18n['error.requestFailed'] || 'Request failed'));
      if (onError) onError(err);
    }
  }

  lastSuccessBtn.addEventListener('click', () => loadMode('lastSuccess'));
  prevBtn.addEventListener('click', () => loadMode('previous'));
  closeBtn.focus();
  await loadMode('lastSuccess');
}
