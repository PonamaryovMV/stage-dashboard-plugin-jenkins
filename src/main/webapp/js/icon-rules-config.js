/**
 * Option 2 Visual Icon Picker for IconMappingRule rows in Manage Jenkins -> System.
 * CSP-compliant ES6 module using delegated listeners and MutationObserver.
 */
import { ICON_REGISTRY, renderRegistryGlyph } from './icon-registry.js';

const CATEGORIES = [
  { id: 'sec', label: 'Sec / QA', keys: ['sast', 'dast', 'sca', 'shield', 'qualitygate', 'verify', 'sonar', 'trivy', 'vault', 'unittest', 'test', 'playwright', 'cypress', 'selenium', 'jmeter', 'perf'] },
  { id: 'ops', label: 'K8s / Deploy', keys: ['argo', 'kubernetes', 'openshift', 'helm', 'deploy', 'docker', 'terraform', 'ansible', 'approve', 'cleanup'] },
  { id: 'scm', label: 'SCM / Chat', keys: ['git', 'bitbucket', 'gitlab', 'github', 'jira', 'confluence', 'slack', 'telegram', 'notify'] },
  { id: 'infra', label: 'Infra / Obs', keys: ['opentelemetry', 'prometheus', 'grafana', 'apihub', 'cmdb', 'config', 'json', 'db', 'kafka', 'redis', 'nginx', 'nexus', 'artifactory', 'harbor', 'artifact'] },
  { id: 'lang', label: 'Build / Lang', keys: ['build', 'maven', 'gradle', 'java', 'nodejs', 'npm', 'python', 'go', 'dotnet', 'rust', 'cpp', 'default'] }
];

const LABELS = {
  sast: 'SAST', dast: 'DAST', sca: 'SCA', shield: 'Shield', qualitygate: 'QualityGate', verify: 'Verify',
  sonar: 'Sonar', trivy: 'Trivy', vault: 'Vault', unittest: 'UnitTests', test: 'Test',
  playwright: 'Playwright', cypress: 'Cypress', selenium: 'Selenium', jmeter: 'JMeter', perf: 'Perf / k6',
  argo: 'Argo CD', kubernetes: 'Kubernetes', openshift: 'OpenShift', helm: 'Helm', deploy: 'Deploy',
  docker: 'Docker', terraform: 'Terraform', ansible: 'Ansible', approve: 'Approve', cleanup: 'Cleanup',
  git: 'Git', bitbucket: 'Bitbucket', gitlab: 'GitLab', github: 'GitHub', jira: 'Jira',
  confluence: 'Confluence', slack: 'Slack', telegram: 'Telegram', notify: 'Notify',
  opentelemetry: 'OTel', prometheus: 'Prometheus', grafana: 'Grafana', apihub: 'API Hub', cmdb: 'CMDB',
  config: 'Config', json: 'JSON', db: 'DB', kafka: 'Kafka', redis: 'Redis', nginx: 'Nginx',
  nexus: 'Nexus', artifactory: 'Artifactory', harbor: 'Harbor', artifact: 'Artifact',
  build: 'Build', maven: 'Maven', gradle: 'Gradle', java: 'Java', nodejs: 'Node.js', npm: 'NPM',
  python: 'Python', go: 'Go', dotnet: '.NET', rust: 'Rust', cpp: 'C++', default: 'Default'
};

function categoryOf(key) {
  for (const c of CATEGORIES) {
    if (c.keys.includes(key)) return c.id;
  }
  return 'sec';
}

function renderNodeSvg(iconKey, size) {
  const col = 'var(--success, #1ea866)';
  const r = 11.5;
  const cx = 17;
  const cy = 17;
  const glyph = renderRegistryGlyph(ICON_REGISTRY[iconKey] ? iconKey : 'default', cx, cy, r, col);
  return `<svg width="${size}" height="${size}" viewBox="0 0 34 34" aria-hidden="true">
    <circle cx="${cx}" cy="${cy}" r="${r}" fill="var(--card-background, #1b2028)" stroke="${col}" stroke-width="2.1"/>
    ${glyph}
  </svg>`;
}

function syncWrapButton(wrap) {
  const input = wrap.querySelector('input[name$="iconKey"]');
  const preview = wrap.querySelector('[data-icon-preview]');
  const label = wrap.querySelector('[data-icon-label]');
  if (!input || !preview || !label) return;
  const key = (input.value || 'default').trim().toLowerCase();
  if (wrap.dataset.renderedKey === key) return;
  wrap.dataset.renderedKey = key;
  preview.innerHTML = renderNodeSvg(key, 28);
  label.textContent = LABELS[key] || key;
}

function renderPalette(wrap, activeCat) {
  const palette = wrap.querySelector('[data-icon-palette]');
  const input = wrap.querySelector('input[name$="iconKey"]');
  if (!palette || !input) return;
  const currentKey = (input.value || 'default').trim().toLowerCase();
  const catId = activeCat || categoryOf(currentKey);
  const catObj = CATEGORIES.find((c) => c.id === catId) || CATEGORIES[0];

  const tabsHtml = CATEGORIES.map((c) => {
    const active = c.id === catId;
    const style = active
      ? 'background:var(--primary, #0b6aa2);color:#fff;font-weight:600;'
      : 'background:transparent;color:var(--text-color-secondary, #9aa4b2);';
    return `<button type="button" data-picker-cat="${c.id}" style="border:none;border-radius:6px;padding:4px 8px;font-size:11px;cursor:pointer;${style}">${c.label}</button>`;
  }).join('');

  const gridHtml = catObj.keys.map((k) => {
    const selected = k === currentKey;
    const border = selected ? '2px solid var(--primary, #0b6aa2)' : '1px solid var(--input-border, #3a414c)';
    return `<button type="button" data-picker-key="${k}" title="${LABELS[k] || k} (${k})"
      style="display:flex;flex-direction:column;align-items:center;gap:4px;padding:6px 4px;border-radius:6px;border:${border};background:transparent;color:var(--text-color, inherit);cursor:pointer;font-size:11px;">
      ${renderNodeSvg(k, 42)}
      <span style="max-width:68px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${LABELS[k] || k}</span>
    </button>`;
  }).join('');

  palette.innerHTML = `
    <div style="display:flex;flex-wrap:wrap;gap:4px;margin-bottom:8px;padding-bottom:6px;border-bottom:1px solid var(--input-border, #3a414c);">
      ${tabsHtml}
    </div>
    <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(72px,1fr));gap:6px;max-height:240px;overflow-y:auto;">
      ${gridHtml}
    </div>
  `;
}

function closeAllPalettes(exceptWrap) {
  document.querySelectorAll('[data-icon-palette]').forEach((p) => {
    if (!exceptWrap || !exceptWrap.contains(p)) {
      p.classList.remove('is-open');
      const chunk = p.closest('.repeated-chunk');
      if (chunk) chunk.classList.remove('is-palette-open');
    }
  });
}

function refreshAll() {
  document.querySelectorAll('.jfs-icon-picker-wrap').forEach(syncWrapButton);
}

function initPicker() {
  refreshAll();

  document.addEventListener('click', (e) => {
    const btn = e.target.closest('[data-icon-picker-btn]');
    if (btn) {
      const wrap = btn.closest('.jfs-icon-picker-wrap');
      const palette = wrap && wrap.querySelector('[data-icon-palette]');
      if (!palette) return;
      const isOpen = palette.classList.contains('is-open');
      closeAllPalettes(wrap);
      const chunk = wrap.closest('.repeated-chunk');
      if (isOpen) {
        palette.classList.remove('is-open');
        if (chunk) chunk.classList.remove('is-palette-open');
      } else {
        renderPalette(wrap);
        palette.classList.add('is-open');
        if (chunk) chunk.classList.add('is-palette-open');
      }
      return;
    }

    const catBtn = e.target.closest('[data-picker-cat]');
    if (catBtn) {
      const wrap = catBtn.closest('.jfs-icon-picker-wrap');
      if (wrap) renderPalette(wrap, catBtn.dataset.pickerCat);
      return;
    }

    const keyBtn = e.target.closest('[data-picker-key]');
    if (keyBtn) {
      const wrap = keyBtn.closest('.jfs-icon-picker-wrap');
      const input = wrap && wrap.querySelector('input[name$="iconKey"]');
      const palette = wrap && wrap.querySelector('[data-icon-palette]');
      if (input) {
        input.value = keyBtn.dataset.pickerKey;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        wrap.dataset.renderedKey = '';
        syncWrapButton(wrap);
      }
      if (palette) {
        palette.classList.remove('is-open');
        const chunk = palette.closest('.repeated-chunk');
        if (chunk) chunk.classList.remove('is-palette-open');
      }
      return;
    }

    if (!e.target.closest('.jfs-icon-picker-wrap')) {
      closeAllPalettes(null);
    }
  });

  if (typeof MutationObserver === 'function' && document.body) {
    const observer = new MutationObserver(() => refreshAll());
    observer.observe(document.body, { childList: true, subtree: true });
  }
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', initPicker);
} else {
  initPicker();
}
