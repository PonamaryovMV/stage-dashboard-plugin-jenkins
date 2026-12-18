/**
 * Parameterized Rebuild modal (#15) for Jenkins Fleet Stages.
 */
import { el, trapFocusTab } from './fleet-log-helpers.js';

export async function openRebuildModal({ paramsEndpoint, rebuildEndpoint, job, build, rootUrl, i18n = {}, postRunAction, onSuccess, onError }) {
  const prevFocused = typeof document !== 'undefined' ? document.activeElement : null;
  const url = new URL(paramsEndpoint);
  url.searchParams.set('job', job);
  url.searchParams.set('build', String(build));

  let data;
  try {
    const resp = await fetch(url.toString(), { method: 'GET', headers: { Accept: 'application/json' }, credentials: 'same-origin' });
    if (!resp.ok) throw new Error(`HTTP ${resp.status} ${resp.statusText}`.trim());
    data = await resp.json();
  } catch (err) {
    if (onError) onError(err);
    return;
  }

  const params = Array.isArray(data && data.params) ? data.params : [];
  if (params.length === 0) {
    try {
      await postRunAction(rebuildEndpoint, { job, build }, rootUrl);
      if (onSuccess) await onSuccess();
    } catch (err) {
      if (onError) onError(err);
    }
    return;
  }

  const backdrop = el('div', 'jfs-modal-backdrop');
  const modal = el('div', 'jfs-modal');
  modal.setAttribute('role', 'dialog');
  modal.setAttribute('aria-modal', 'true');

  const head = el('div', 'jfs-modal-head');
  const titleText = `${i18n['rebuild.title'] || 'Rebuild with Parameters'}: ${job} #${build}`;
  const titleEl = el('h2', 'jfs-modal-title', titleText);
  titleEl.id = 'jfs-rebuild-modal-title';
  modal.setAttribute('aria-labelledby', titleEl.id);
  const closeBtn = el('button', 'jfs-btn jfs-btn-sm', '×');
  closeBtn.type = 'button';
  closeBtn.setAttribute('aria-label', i18n['rebuild.cancel'] || 'Cancel');
  head.append(titleEl, closeBtn);

  const form = el('form', 'jfs-modal-form');
  const body = el('div', 'jfs-modal-body');
  const inputs = [];

  for (const p of params) {
    const row = el('div', 'jfs-param-row');
    const lbl = el('label', 'jfs-param-label', p.name);
    let ctrl;
    if (p.type === 'boolean') {
      const wrap = el('label', 'jfs-param-check');
      ctrl = document.createElement('input');
      ctrl.type = 'checkbox';
      ctrl.checked = Boolean(p.value);
      wrap.append(ctrl, el('span', null, p.name));
      row.append(wrap);
    } else if (p.type === 'choice') {
      ctrl = el('select', 'jfs-select jfs-param-input');
      for (const ch of (Array.isArray(p.choices) ? p.choices : [])) {
        ctrl.append(Object.assign(el('option', null, ch), { value: ch }));
      }
      if (p.value !== undefined && p.value !== null) ctrl.value = String(p.value);
      row.append(lbl, ctrl);
    } else if (p.type === 'text') {
      ctrl = el('textarea', 'jfs-search jfs-param-textarea');
      ctrl.rows = 3;
      ctrl.value = p.value ?? '';
      row.append(lbl, ctrl);
    } else {
      ctrl = el('input', 'jfs-search jfs-param-input');
      ctrl.type = p.type === 'password' ? 'password' : 'text';
      ctrl.value = p.type === 'password' ? '' : (p.value ?? '');
      if (p.type === 'password') {
        ctrl.placeholder = p.hasPrevious
          ? (i18n['rebuild.passwordHint'] || 'Оставьте пустым, чтобы сохранить прошлое значение')
          : '';
        ctrl.autocomplete = 'new-password';
      }
      row.append(lbl, ctrl);
    }
    if (p.description) row.append(el('div', 'jfs-param-desc', p.description));
    body.append(row);
    inputs.push({ name: p.name, type: p.type, ctrl });
  }

  const errBox = el('div', 'jfs-modal-error jfs-hidden');
  const foot = el('div', 'jfs-modal-foot');
  const cancelBtn = el('button', 'jfs-btn', i18n['rebuild.cancel'] || 'Отмена');
  cancelBtn.type = 'button';
  const submitBtn = el('button', 'jfs-btn is-active', i18n['rebuild.submit'] || 'Запустить');
  submitBtn.type = 'submit';
  foot.append(cancelBtn, submitBtn);

  form.append(body, errBox, foot);
  modal.append(head, form);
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
  cancelBtn.addEventListener('click', close);
  backdrop.addEventListener('click', (e) => { if (e.target === backdrop) close(); });

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const values = {};
    for (const item of inputs) {
      values[item.name] = item.type === 'boolean' ? item.ctrl.checked : item.ctrl.value;
    }
    submitBtn.disabled = true;
    errBox.classList.add('jfs-hidden');
    try {
      await postRunAction(rebuildEndpoint, { job, build, paramsJson: JSON.stringify(values) }, rootUrl);
      close();
      if (onSuccess) await onSuccess();
    } catch (err) {
      errBox.textContent = err.message || i18n['error.requestFailed'] || 'Request failed';
      errBox.classList.remove('jfs-hidden');
      submitBtn.disabled = false;
    }
  });

  if (inputs[0]) inputs[0].ctrl.focus();
  else submitBtn.focus();
}
