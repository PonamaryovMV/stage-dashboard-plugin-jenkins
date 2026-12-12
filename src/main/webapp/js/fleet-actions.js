/**
 * Zoom, drag-to-pan, and CSRF-protected Jenkins POST action helpers
 * for Fleet Stages (FR-18, FR-20).
 */

export const ZOOM_STEPS = [0.6, 0.75, 0.9, 1, 1.15, 1.35, 1.6];

export function nextZoomStep(current, delta) {
  const num = typeof current === 'number' ? current : 1;
  let closestIdx = 3;
  let bestDiff = Infinity;
  ZOOM_STEPS.forEach((v, i) => {
    const d = Math.abs(v - num);
    if (d < bestDiff) { bestDiff = d; closestIdx = i; }
  });
  const nextIdx = Math.max(0, Math.min(ZOOM_STEPS.length - 1, closestIdx + delta));
  return ZOOM_STEPS[nextIdx];
}

export function applyZoom(runsContainer, zoomMode) {
  const wraps = runsContainer.querySelectorAll('.jfs-graph-wrap');
  for (const wrap of wraps) {
    const svg = wrap.querySelector('svg');
    if (!svg) continue;
    let natW = Number(svg.dataset.naturalW);
    let natH = Number(svg.dataset.naturalH);
    if (!natW || !natH) {
      natW = Number(svg.getAttribute('width')) || 480;
      natH = Number(svg.getAttribute('height')) || 124;
      svg.dataset.naturalW = String(natW);
      svg.dataset.naturalH = String(natH);
    }
    const scale = zoomMode === 'fit'
      ? Math.min(1, Math.max(0.35, (wrap.clientWidth - 4) / natW))
      : Number(zoomMode) || 1;
    svg.style.width = `${Math.round(natW * scale)}px`;
    svg.style.height = `${Math.round(natH * scale)}px`;
  }
}

export function attachPanHandlers(runsContainer) {
  let panState = null;

  runsContainer.addEventListener('mousedown', (e) => {
    if (e.button !== 0) return;
    if (e.target.closest('a, button, [data-hub-id], [data-stage-node]')) return;
    const wrap = e.target.closest('.jfs-graph-wrap');
    if (!wrap || wrap.scrollWidth <= wrap.clientWidth) return;
    panState = { wrap, startX: e.clientX, startScroll: wrap.scrollLeft };
    wrap.classList.add('is-panning');
    e.preventDefault();
  });

  window.addEventListener('mousemove', (e) => {
    if (!panState) return;
    panState.wrap.scrollLeft = panState.startScroll - (e.clientX - panState.startX);
  });

  window.addEventListener('mouseup', () => {
    if (!panState) return;
    panState.wrap.classList.remove('is-panning');
    panState = null;
  });
}

export async function getJenkinsCrumb(rootUrl) {
  if (window.crumb && window.crumb.fieldName && window.crumb.value) {
    return { field: window.crumb.fieldName, value: window.crumb.value };
  }
  const base = String(rootUrl || '').trim().replace(/\/+$/, '');
  const crumbUrl = `${base}/crumbIssuer/api/json`;
  try {
    const resp = await fetch(crumbUrl, { method: 'GET', credentials: 'same-origin' });
    if (!resp.ok) return null;
    const data = await resp.json();
    if (data && data.crumbRequestField && data.crumb) {
      return { field: data.crumbRequestField, value: data.crumb };
    }
  } catch (_) {
    // Ignore when CSRF protection is disabled
  }
  return null;
}

export async function postRunAction(endpointUrl, params, rootUrl) {
  const headers = { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8', Accept: 'application/json' };
  const crumb = await getJenkinsCrumb(rootUrl);
  if (crumb) headers[crumb.field] = crumb.value;

  const body = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') body.set(k, String(v));
  }

  const resp = await fetch(endpointUrl, {
    method: 'POST',
    headers,
    body: body.toString(),
    credentials: 'same-origin'
  });
  if (!resp.ok) {
    throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
  }
  return resp.json().catch(() => ({ ok: true }));
}

export function attachTooltipHandlers(root, tipEl) {
  function show(target, clientX, clientY) {
    const text = target.getAttribute('data-tip');
    if (!text) return;
    tipEl.textContent = text;
    tipEl.classList.remove('jfs-hidden');
    const rect = typeof clientX === 'number' ? null : target.getBoundingClientRect();
    const x = typeof clientX === 'number' ? clientX + 12 : rect.left;
    const y = typeof clientY === 'number' ? clientY - 36 : rect.top - 34;
    tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, x))}px`;
    tipEl.style.top = `${Math.max(8, y)}px`;
  }

  root.addEventListener('mouseover', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t, e.clientX, e.clientY); });
  root.addEventListener('mousemove', (e) => {
    if (!tipEl.classList.contains('jfs-hidden')) {
      tipEl.style.left = `${Math.min(window.innerWidth - 350, Math.max(8, e.clientX + 12))}px`;
      tipEl.style.top = `${Math.max(8, e.clientY - 36)}px`;
    }
  });
  root.addEventListener('mouseout', (e) => { if (e.target.closest('[data-tip]')) tipEl.classList.add('jfs-hidden'); });
  root.addEventListener('focusin', (e) => { const t = e.target.closest('[data-tip]'); if (t) show(t); });
  root.addEventListener('focusout', () => tipEl.classList.add('jfs-hidden'));
}
