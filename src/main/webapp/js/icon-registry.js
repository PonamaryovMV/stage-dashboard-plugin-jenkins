/**
 * Unified 24x24 SVG icon registry for Jenkins Fleet Stages (61 icons).
 * Rendered via proportional scaling so every glyph fits R_REGULAR (11.5),
 * R_CHILD (10), and R_HUB (18) cleanly.
 */

function buildK8sSvg() {
  const cx = 12, cy = 12, rIn = 3.2, rOut = 7.8;
  let d = '';
  for (let i = 0; i < 7; i += 1) {
    const a = (-Math.PI / 2) + (i * 2 * Math.PI / 7);
    d += `M${(cx + rIn * Math.cos(a)).toFixed(2)} ${(cy + rIn * Math.sin(a)).toFixed(2)}L${(cx + rOut * Math.cos(a)).toFixed(2)} ${(cy + rOut * Math.sin(a)).toFixed(2)} `;
  }
  return `<circle cx="12" cy="12" r="3.2"/><circle cx="12" cy="12" r="7.2" stroke-dasharray="3.2 1.8"/><path d="${d.trim()}"/>`;
}

export const ICON_REGISTRY = Object.freeze({
  // Security & QA
  sast: '<path d="M12 3.5l7.5 3v5.3c0 4.5-3.2 7.8-7.5 9.3-4.3-1.5-7.5-4.8-7.5-9.3V6.5L12 3.5z"/><path d="M9.8 10.5L7.8 12.2l2 1.7 M14.2 10.5l2 1.7-2 1.7 M12.8 9.6l-1.6 5.2"/>',
  dast: '<path d="M12 3.5l7.5 3v5.3c0 4.5-3.2 7.8-7.5 9.3-4.3-1.5-7.5-4.8-7.5-9.3V6.5L12 3.5z"/><path d="M12.6 8.5l-2.6 4h3l-1.6 4"/>',
  sca: '<path d="M12 3.5l7.5 3v5.3c0 4.5-3.2 7.8-7.5 9.3-4.3-1.5-7.5-4.8-7.5-9.3V6.5L12 3.5z"/><path d="M9 12.4l2.1 2.1 4-4.2"/>',
  shield: '<path d="M12 3.5l7.5 3v5.3c0 4.5-3.2 7.8-7.5 9.3-4.3-1.5-7.5-4.8-7.5-9.3V6.5L12 3.5z"/>',
  qualitygate: '<path d="M5 19V7a2 2 0 012-2h10a2 2 0 012 2v12"/><path d="M5 9h14M9 14l2 2 4-4"/>',
  verify: '<rect x="6" y="4.5" width="12" height="15" rx="2"/><path d="M9.5 4.5h5v2h-5z M9 12l2 2 4-4"/>',
  sonar: '<path d="M5 18a13 13 0 0113-13 M8.5 18a9.5 9.5 0 019.5-9.5 M12 18a6 6 0 016-6"/>',
  trivy: '<path d="M12 4l7 3v5c0 4.2-3 7.5-7 8.8C8 19.5 5 16.2 5 12V7l7-3z"/><circle cx="12" cy="11.5" r="2.2"/><path d="M13.6 13.1l2.2 2.2"/>',
  vault: '<rect x="6" y="11" width="12" height="8.5" rx="1.8"/><path d="M8.5 11V8a3.5 3.5 0 017 0v3"/><circle cx="12" cy="15.2" r="1"/>',
  unittest: '<path d="M9 4h6M10 4v5.5L6.5 17a2 2 0 001.8 2.8h7.4A2 2 0 0017.5 17L14 9.5V4"/><path d="M8 14.5h8"/>',
  test: '<path d="M5.5 12.5l4 4.2 9-9.5"/>',
  playwright: '<path d="M4.5 7.5c2.5-1.5 5-1.5 7.5 0v7.5c-2.5 1.5-5 1.5-7.5 0V7.5z"/><path d="M12 9.5c2.5-1.5 5-1.5 7.5 0v7.5c-2.5 1.5-5 1.5-7.5 0"/>',
  cypress: '<circle cx="12" cy="12" r="8"/><path d="M14.5 9.5a3.5 3.5 0 100 5"/>',
  selenium: '<rect x="5" y="5" width="14" height="14" rx="2.5"/><path d="M8.5 12.5l2.2 2.2 4.8-5.2"/>',
  jmeter: '<path d="M4.5 15a7.5 7.5 0 0115 0"/><path d="M12 15l3.5-5"/><path d="M7 18h10"/>',
  perf: '<path d="M5 15a7 7 0 1114 0"/><path d="M12 15l3.8-4.8"/><circle cx="12" cy="15" r="1.2"/>',

  // K8s / Deploy / GitOps
  argo: '<path d="M12 4.5a5 5 0 00-5 5c0 1.8.9 3.3 2.3 4.2-.8 1.4-2.2 2.6-3.8 3.5.6.9 1.6 1.2 2.6.8.7-.3 1.4-.9 1.9-1.6-.2 1.3-.3 2.6.2 3.6h1.1c.2-1.1.3-2.2.7-3.2.4 1 .5 2.1.7 3.2h1.1c.5-1 .4-2.3.2-3.6.5.7 1.2 1.3 1.9 1.6 1 .4 2 .1 2.6-.8-1.6-.9-3-2.1-3.8-3.5A5 5 0 0017 9.5a5 5 0 00-5-5z" fill="currentColor" stroke="none"/><circle cx="10.2" cy="9.5" r="1" fill="var(--jfs-card)" stroke="none"/><circle cx="13.8" cy="9.5" r="1" fill="var(--jfs-card)" stroke="none"/>',
  kubernetes: buildK8sSvg(),
  openshift: '<circle cx="12" cy="12" r="7.5"/><path d="M12 4.5v4M12 15.5v4M6 12h12"/>',
  helm: '<circle cx="12" cy="12" r="4.5"/><path d="M12 4v16M4 12h16M6.3 6.3l11.4 11.4M17.7 6.3L6.3 17.7"/>',
  deploy: '<path d="M12 4c3 2.5 4.5 6 4.5 9.5l-4.5 2.5-4.5-2.5C7.5 10 9 6.5 12 4z"/><circle cx="12" cy="10" r="1.4"/><path d="M7.5 13.5l-2.5 2v2l2.5-1 M16.5 13.5l2.5 2v2l-2.5-1 M10.5 18l1.5 2.5 1.5-2.5"/>',
  docker: '<rect x="4.5" y="10.5" width="15" height="7.5" rx="1.5"/><path d="M7 7h3.5v3.5H7zM12.5 7H16v3.5h-3.5zM9.5 10.5v7.5M14.5 10.5v7.5"/>',
  terraform: '<path d="M5 5.5l4.8 2.8v5.2L5 10.7z M11 9l4.8 2.8V17L11 14.2z M11 15.5l4.8 2.8 M17 5.5l3.2 1.9v5"/>',
  ansible: '<circle cx="12" cy="12" r="8.5"/><path d="M8.6 16.2L12 7.4l3.4 8.8 M9.5 13.7l6 2.5"/>',
  approve: '<circle cx="9" cy="8.5" r="3"/><path d="M4.5 18.5c0-2.8 2-4.5 4.5-4.5 M13 15.5l2.2 2.2 4.5-5"/>',
  cleanup: '<path d="M5.5 7.5h13M7.5 7.5v11.5h9V7.5M9.5 4.5h5"/>',

  // SCM / Trackers / Chat
  git: '<circle cx="7.5" cy="7.5" r="2.2"/><circle cx="7.5" cy="17" r="2.2"/><circle cx="16.5" cy="9.5" r="2.2"/><path d="M7.5 9.7v5.1M16.5 11.7c0 3-2.2 5.3-6.8 5.3"/>',
  bitbucket: '<path d="M5.2 6.5h13.6l-1.9 11H7.1L5.2 6.5z"/><path d="M9.6 10.5h4.8l-.6 3.2h-3.6l-.6-3.2z"/>',
  gitlab: '<path d="M12 19.5L4.8 12.2l2-5.9 2.5 4.9h5.4l2.5-4.9 2 5.9L12 19.5z"/>',
  github: '<path d="M9 19c-4 1.2-4-2-6-2.5m12 4.5v-3.5c0-1 .3-1.6.8-2 2.7-.3 5.5-1.3 5.5-6a4.7 4.7 0 00-1.3-3.2 4.3 4.3 0 00-.1-3.2s-1-.3-3.4 1.2a11.7 11.7 0 00-6.2 0C7.9 2.8 6.9 3.1 6.9 3.1a4.3 4.3 0 00-.1 3.2A4.7 4.7 0 005.5 9.5c0 4.7 2.8 5.7 5.5 6 .5.4.8 1 .8 2V21"/>',
  jira: '<path d="M12 4l6 6-4 4-6-6 4-4z M10 12l4 4-4 4-4-4 4-4z"/>',
  confluence: '<path d="M5.5 14.5c3 3 7 3 11 0l2 3c-5 3.5-10 3.5-14-1l1-2z M18.5 9.5c-3-3-7-3-11 0l-2-3c5-3.5 10-3.5 14 1l-1 2z"/>',
  slack: '<path d="M9 4.5v5a1.5 1.5 0 01-3 0v-5a1.5 1.5 0 013 0z M19.5 9h-5a1.5 1.5 0 010-3h5a1.5 1.5 0 010 3z M15 19.5v-5a1.5 1.5 0 013 0v5a1.5 1.5 0 01-3 0z M4.5 15h5a1.5 1.5 0 010 3h-5a1.5 1.5 0 010-3z"/>',
  telegram: '<path d="M20 5L3.5 11.5l5.5 2 2 5.5 3-3.5 4.5 3.5L20 5z M9 13.5l7-5"/>',
  notify: '<path d="M6.5 14.5h11l-1.5-2.4V9.3a4 4 0 00-8 0v2.8z"/><path d="M10.5 17.8a1.7 1.7 0 003 0"/>',

  // Infra / Observability / Artifacts / API / Config
  opentelemetry: '<path d="M15.5 5.5l3 3-8.5 8.5-3-3 8.5-8.5z M7 14l-2.5 2.5 3 3L10 17 M15.5 5.5l2-2"/>',
  prometheus: '<circle cx="12" cy="12" r="7.5"/><path d="M12 7v4l2-2M9.5 10.5c0-2 5-2 5 0M8 16h8"/>',
  grafana: '<circle cx="12" cy="12" r="4"/><path d="M12 4v3M12 17v3M4 12h3M17 12h3M6.3 6.3l2.2 2.2M15.5 15.5l2.2 2.2M17.7 6.3l-2.2 2.2M8.5 15.5l-2.2 2.2"/>',
  apihub: '<circle cx="12" cy="12" r="2.5"/><circle cx="6" cy="7" r="1.8"/><circle cx="18" cy="7" r="1.8"/><circle cx="12" cy="18.5" r="1.8"/><path d="M7.5 8.2L10 10.5 M16.5 8.2L14 10.5 M12 14.5v2.2"/>',
  cmdb: '<rect x="5" y="5" width="14" height="5" rx="1.2"/><rect x="5" y="13.5" width="14" height="5" rx="1.2"/><circle cx="8" cy="7.5" r="0.8"/><circle cx="8" cy="16" r="0.8"/><path d="M11 7.5h5M11 16h5"/>',
  config: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 00.33 1.82l.06.06a2 2 0 01-2.83 2.83l-.06-.06a1.65 1.65 0 00-1.82-.33 1.65 1.65 0 00-1 1.51V21a2 2 0 01-4 0v-.09A1.65 1.65 0 009 19.4a1.65 1.65 0 00-1.82.33l-.06.06a2 2 0 01-2.83-2.83l.06-.06a1.65 1.65 0 00.33-1.82 1.65 1.65 0 00-1.51-1H3a2 2 0 010-4h.09A1.65 1.65 0 004.6 9a1.65 1.65 0 00-.33-1.82l-.06-.06a2 2 0 012.83-2.83l.06.06a1.65 1.65 0 001.82.33H9a1.65 1.65 0 001-1.51V3a2 2 0 014 0v.09a1.65 1.65 0 001 1.51 1.65 1.65 0 001.82-.33l.06-.06a2 2 0 012.83 2.83l-.06.06a1.65 1.65 0 00-.33 1.82V9a1.65 1.65 0 001.51 1H21a2 2 0 010 4h-.09a1.65 1.65 0 00-1.51 1z"/>',
  json: '<path d="M8.5 5C6.5 5 6 6.2 6 8v2.5c0 1-.8 1.5-1.5 1.5.7 0 1.5.5 1.5 1.5V16c0 1.8.5 3 2.5 3 M15.5 5c2 0 2.5 1.2 2.5 3v2.5c0 1 .8 1.5 1.5 1.5-.7 0-1.5.5-1.5 1.5V16c0 1.8-.5 3-2.5 3"/>',
  db: '<ellipse cx="12" cy="7" rx="6.5" ry="2.6"/><path d="M5.5 7v10c0 1.4 2.9 2.6 6.5 2.6s6.5-1.2 6.5-2.6V7M5.5 12c0 1.4 2.9 2.6 6.5 2.6s6.5-1.2 6.5-2.6"/>',
  kafka: '<circle cx="12" cy="12" r="2.3"/><circle cx="12" cy="5.5" r="1.8"/><circle cx="17.5" cy="15.5" r="1.8"/><circle cx="6.5" cy="15.5" r="1.8"/><path d="M12 7.3v2.4 M13.9 13.3l2 1.2 M10.1 13.3l-2 1.2"/>',
  redis: '<path d="M12 5l7.5 3.2L12 11.4 4.5 8.2 12 5z M4.5 12l7.5 3.2L19.5 12 M4.5 15.8L12 19l7.5-3.2"/>',
  nginx: '<path d="M12 3.8l7 4v8.4l-7 4-7-4V7.8l7-4z"/><path d="M9 15.5v-7l6 7v-7"/>',
  nexus: '<path d="M12 3.5l7.5 4.3v8.4L12 20.5l-7.5-4.3V7.8L12 3.5z"/><path d="M9 15.2V8.8l6 6.4V8.8"/>',
  artifactory: '<path d="M12 3.5l7.5 4.3v8.4L12 20.5l-7.5-4.3V7.8L12 3.5z"/><path d="M8.8 15.5l3.2-7 3.2 7 M10 13.2h4"/>',
  harbor: '<path d="M12 4v3M9 7h6M10 7l-1.5 11h7L14 7M6 19.5c2-1 4-1 6 0s4 1 6 0"/>',
  artifact: '<rect x="5" y="5.5" width="14" height="13" rx="1.8"/><path d="M5 10h14M10 5.5v4.5h4V5.5"/>',

  // Build & Languages
  build: '<path d="M12 4.5l7 3.8v7.4l-7 3.8-7-3.8V8.3L12 4.5z M12 12v7.5 M12 12l7-3.7 M12 12L5 8.3"/>',
  maven: '<path d="M4.8 17V7l4.2 6L13.2 7v10 M13.2 13l5-6v10"/>',
  gradle: '<path d="M17.5 10a5.8 5.8 0 10-1.4 5.8H12v-2.6h6"/>',
  java: '<path d="M7 12h8v3a4 4 0 01-8 0v-3z M15 12.5h1.8a1.5 1.5 0 010 3H15 M9.5 6.5c0 1.5 1.5 1.5 1.5 3 M13 6.5c0 1.5 1.5 1.5 1.5 3"/>',
  nodejs: '<path d="M12 4l7 4v8l-7 4-7-4V8l7-4z"/><path d="M10 14.5v-5l4 5v-5"/>',
  npm: '<path d="M4 7.5h16v9H12v-6h-2v6H4v-9z"/>',
  python: '<path d="M12 4.5c-2.6 0-2.5 1.2-2.5 2.4v1.7h5v.9H7.4c-1.7 0-2.9 1.2-2.9 3.1s1 3.1 2.7 3.1h1.4v-1.7c0-1.5 1.2-2.8 2.9-2.8h3.8c1.4 0 2.4-1.1 2.4-2.4V7c0-1.4-1.1-2.5-2.7-2.5H12z"/>',
  go: '<path d="M4 10h4M3 13h4M12.5 8.5a3.5 3.5 0 100 7 3.5 3.5 0 000-7z M19 8.5a2.5 3.5 0 100 7 2.5 3.5 0 000-7z"/>',
  dotnet: '<path d="M4 15h.01M7.5 15V9l3.5 6V9M13.5 15V9h3M13.5 12h2.5M13.5 15h3M18.5 9h3M20 9v6"/>',
  rust: '<circle cx="12" cy="12" r="7"/><path d="M9.5 15.5v-7h3.5a2 2 0 010 4H9.5 M12.5 12.5l2.5 3"/>',
  cpp: '<path d="M11 8.5a4 4 0 100 7 M14 12h3M15.5 10.5v3 M18.5 12h3M20 10.5v3"/>',
  default: '<path d="M6.5 12.5l3.5 3.5 7.5-8"/>'
});

export const ALLOWED_HINTS = new Set(Object.keys(ICON_REGISTRY));

export function renderRegistryGlyph(hint, x, y, r, color) {
  const svg = ICON_REGISTRY[hint] || ICON_REGISTRY.default;
  const glyphSize = r * 1.18;
  const scale = glyphSize / 24;
  const tx = x - glyphSize / 2;
  const ty = y - glyphSize / 2;
  return `<g transform="translate(${tx.toFixed(2)} ${ty.toFixed(2)}) scale(${scale.toFixed(3)})" style="color:${color}" stroke="${color}" stroke-width="1.9" fill="none" stroke-linecap="round" stroke-linejoin="round">${svg}</g>`;
}
