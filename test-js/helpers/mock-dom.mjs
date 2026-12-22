/**
 * Minimal zero-dependency DOM & browser environment shim for integration tests.
 */

function toCamel(attr) {
  return attr.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase());
}

function toKebab(prop) {
  return `data-${prop.replace(/[A-Z]/g, (m) => `-${m.toLowerCase()}`)}`;
}

function decodeHtml(str) {
  return String(str)
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'");
}

function parseSimpleSelectorPart(sel) {
  const s = sel.trim();
  const attrs = [];
  let rest = s.replace(/\[([^\]=]+)(?:="([^"]*)")?\]/g, (_, name, val) => {
    attrs.push({ name: name.trim(), val });
    return '';
  });
  let id = null;
  const classes = [];
  rest = rest.replace(/#([a-zA-Z0-9_-]+)/g, (_, m) => { id = m; return ''; });
  rest = rest.replace(/\.([a-zA-Z0-9_-]+)/g, (_, m) => { classes.push(m); return ''; });
  const tag = rest.trim().toUpperCase() || null;
  return { tag, id, classes, attrs };
}

function matchesSingle(el, selectorGroup) {
  const parts = selectorGroup.trim().match(/(?:\[[^\]]*\]|[^\s])+/g) || [];
  if (parts.length === 0) return false;
  const last = parseSimpleSelectorPart(parts[parts.length - 1]);
  if (!matchesPart(el, last)) return false;
  if (parts.length === 1) return true;
  let cur = el.parentElement;
  for (let i = parts.length - 2; i >= 0; i--) {
    const p = parseSimpleSelectorPart(parts[i]);
    while (cur && !matchesPart(cur, p)) cur = cur.parentElement;
    if (!cur) return false;
    cur = cur.parentElement;
  }
  return true;
}

function matchesPart(el, part) {
  if (!el || el.nodeType !== 1) return false;
  if (part.tag && el.tagName !== part.tag) return false;
  if (part.id && el.id !== part.id) return false;
  for (const c of part.classes) {
    if (!el.classList.contains(c)) return false;
  }
  for (const a of part.attrs) {
    if (!el.hasAttribute(a.name)) return false;
    if (a.val !== undefined && el.getAttribute(a.name) !== a.val) return false;
  }
  return true;
}

function matchesSelector(el, selector) {
  return selector.split(',').some((s) => matchesSingle(el, s));
}

function parseHtmlFragment(html, doc) {
  const root = doc.createElement('div');
  const stack = [root];
  const tokenRe = /<(\/?)([a-zA-Z0-9:-]+)([^>]*?)(\/?)>|([^<]+)/g;
  let m;
  while ((m = tokenRe.exec(html)) !== null) {
    if (m[5] !== undefined) {
      const txt = decodeHtml(m[5]);
      if (txt) stack[stack.length - 1]._text += txt;
      continue;
    }
    const isClose = m[1] === '/';
    const tag = m[2];
    const attrStr = m[3] || '';
    const selfClose = m[4] === '/' || tag.toLowerCase() === 'input' || tag.toLowerCase() === 'br';
    if (isClose) {
      if (stack.length > 1) stack.pop();
      continue;
    }
    const el = doc.createElement(tag);
    const attrRe = /([a-zA-Z0-9_:-]+)(?:\s*=\s*"([^"]*)")?/g;
    let am;
    while ((am = attrRe.exec(attrStr)) !== null) {
      el.setAttribute(am[1], am[2] !== undefined ? decodeHtml(am[2]) : '');
    }
    stack[stack.length - 1].append(el);
    if (!selfClose) stack.push(el);
  }
  return root.children;
}

class MockElement {
  constructor(tagName, ownerDocument) {
    this.nodeType = 1;
    this.tagName = tagName.toUpperCase();
    this.ownerDocument = ownerDocument;
    this.parentElement = null;
    this.children = [];
    this._attrs = new Map();
    this._listeners = new Map();
    this._text = '';
    this.value = '';
    this.checked = false;
    this.disabled = false;
    this.scrollLeft = 0;
    this.scrollTop = 0;
    this.clientWidth = 800;
    this.style = {
      _props: new Map(),
      setProperty: (k, v) => this.style._props.set(k, String(v)),
      removeProperty: (k) => this.style._props.delete(k),
      getPropertyValue: (k) => this.style._props.get(k) || ''
    };
    this.classList = {
      _set: () => new Set((this.getAttribute('class') || '').split(/\s+/).filter(Boolean)),
      _save: (set) => this.setAttribute('class', Array.from(set).join(' ')),
      add: (...cls) => { const s = this.classList._set(); cls.forEach((c) => c && s.add(c)); this.classList._save(s); },
      remove: (...cls) => { const s = this.classList._set(); cls.forEach((c) => s.delete(c)); this.classList._save(s); },
      toggle: (c, force) => {
        const s = this.classList._set();
        const next = force !== undefined ? Boolean(force) : !s.has(c);
        if (next) s.add(c); else s.delete(c);
        this.classList._save(s);
        return next;
      },
      contains: (c) => this.classList._set().has(c)
    };
    this.dataset = new Proxy({}, {
      get: (_, prop) => this._attrs.get(toKebab(String(prop))),
      set: (_, prop, val) => { this._attrs.set(toKebab(String(prop)), String(val)); return true; }
    });
  }

  get id() { return this.getAttribute('id') || ''; }
  set id(v) { this.setAttribute('id', v); }
  get className() { return this.getAttribute('class') || ''; }
  set className(v) { this.setAttribute('class', v); }
  get firstElementChild() { return this.children[0] || null; }
  get options() { return this.children.filter((c) => c.tagName === 'OPTION'); }
  get isConnected() {
    let cur = this;
    while (cur) {
      if (cur === this.ownerDocument.body) return true;
      cur = cur.parentElement;
    }
    return false;
  }

  get textContent() {
    if (this.children.length === 0) return this._text;
    return this._text + this.children.map((c) => c.textContent).join('');
  }
  set textContent(v) {
    this.children = [];
    this._text = v == null ? '' : String(v);
  }

  get innerHTML() {
    return this.children.map((c) => c.outerHTML).join('') || this._text;
  }
  set innerHTML(html) {
    this.children = [];
    this._text = '';
    if (!html) return;
    const parsed = parseHtmlFragment(String(html), this.ownerDocument);
    this.append(...parsed);
  }
  get outerHTML() {
    const attrs = Array.from(this._attrs.entries()).map(([k, v]) => ` ${k}="${v}"`).join('');
    return `<${this.tagName.toLowerCase()}${attrs}>${this.innerHTML}</${this.tagName.toLowerCase()}>`;
  }

  setAttribute(k, v) { this._attrs.set(k, String(v)); }
  getAttribute(k) { return this._attrs.has(k) ? this._attrs.get(k) : null; }
  hasAttribute(k) { return this._attrs.has(k); }
  removeAttribute(k) { this._attrs.delete(k); }

  append(...nodes) {
    for (const n of nodes) {
      if (n == null) continue;
      if (typeof n === 'string') { this._text += n; continue; }
      if (n.nodeType === 3) { this._text += n.textContent; continue; }
      if (n.nodeType === 11) {
        for (const ch of [...n.children]) this.append(ch);
        continue;
      }
      if (n.parentElement) n.remove();
      n.parentElement = this;
      this.children.push(n);
    }
  }
  prepend(...nodes) {
    for (let i = nodes.length - 1; i >= 0; i--) {
      const n = nodes[i];
      if (n == null || typeof n === 'string') continue;
      if (n.parentElement) n.remove();
      n.parentElement = this;
      this.children.unshift(n);
    }
  }
  insertBefore(newNode, refNode) {
    if (newNode.parentElement) newNode.remove();
    newNode.parentElement = this;
    if (!refNode) { this.children.push(newNode); return newNode; }
    const idx = this.children.indexOf(refNode);
    if (idx === -1) this.children.push(newNode);
    else this.children.splice(idx, 0, newNode);
    return newNode;
  }
  remove() {
    if (!this.parentElement) return;
    const idx = this.parentElement.children.indexOf(this);
    if (idx !== -1) this.parentElement.children.splice(idx, 1);
    this.parentElement = null;
  }
  replaceWith(newNode) {
    if (!this.parentElement) return;
    const p = this.parentElement;
    const idx = p.children.indexOf(this);
    if (newNode.parentElement) newNode.remove();
    newNode.parentElement = p;
    if (idx !== -1) p.children.splice(idx, 1, newNode);
    this.parentElement = null;
  }

  contains(other) {
    let cur = other;
    while (cur) {
      if (cur === this) return true;
      cur = cur.parentElement;
    }
    return false;
  }
  closest(selector) {
    let cur = this;
    while (cur) {
      if (matchesSelector(cur, selector)) return cur;
      cur = cur.parentElement;
    }
    return null;
  }
  querySelectorAll(selector) {
    const out = [];
    const walk = (node) => {
      for (const c of node.children) {
        if (matchesSelector(c, selector)) out.push(c);
        walk(c);
      }
    };
    walk(this);
    return out;
  }
  querySelector(selector) {
    return this.querySelectorAll(selector)[0] || null;
  }

  addEventListener(type, fn, opts) {
    if (!this._listeners.has(type)) this._listeners.set(type, []);
    this._listeners.get(type).push(fn);
    if (opts && opts.signal) {
      opts.signal.addEventListener('abort', () => this.removeEventListener(type, fn), { once: true });
    }
  }
  removeEventListener(type, fn) {
    const arr = this._listeners.get(type);
    if (!arr) return;
    const idx = arr.indexOf(fn);
    if (idx !== -1) arr.splice(idx, 1);
  }
  dispatchEvent(ev) {
    ev.target = ev.target || this;
    let cur = this;
    while (cur && !ev._stopped) {
      ev.currentTarget = cur;
      const list = cur._listeners.get(ev.type) || [];
      for (const fn of [...list]) fn.call(cur, ev);
      cur = cur.parentElement;
    }
    if (!ev._stopped && this.ownerDocument && this.ownerDocument._listeners) {
      const docList = this.ownerDocument._listeners.get(ev.type) || [];
      for (const fn of [...docList]) fn.call(this.ownerDocument, ev);
    }
  }
  click() {
    this.dispatchEvent(createEvent('click'));
  }
  focus() { this.ownerDocument.activeElement = this; }
  select() {}
  getBoundingClientRect() { return { left: 100, top: 50, right: 200, bottom: 80, width: 100, height: 30 }; }
  getBBox() { return { x: 0, y: 0, width: 400, height: 120 }; }
}

export function createEvent(type, props = {}) {
  return {
    type,
    ...props,
    _stopped: false,
    defaultPrevented: false,
    stopPropagation() { this._stopped = true; },
    preventDefault() { this.defaultPrevented = true; }
  };
}

export function installMockDom({ url = 'http://jenkins.local/job/fleet-demo/fleet-stages/', dataset = {} } = {}) {
  const prev = {
    document: globalThis.document,
    window: globalThis.window,
    fetch: globalThis.fetch,
    requestAnimationFrame: globalThis.requestAnimationFrame
  };

  let currentUrl = new URL(url);
  const storage = new Map();
  const doc = {
    readyState: 'complete',
    hidden: false,
    activeElement: null,
    _listeners: new Map(),
    createElement(tag) { return new MockElement(tag, doc); },
    createElementNS(_, tag) { return new MockElement(tag, doc); },
    createTextNode(text) { return { nodeType: 3, textContent: text == null ? '' : String(text) }; },
    createDocumentFragment() {
      const frag = new MockElement('#fragment', doc);
      frag.nodeType = 11;
      return frag;
    },
    getElementById(id) { return doc.body.querySelector(`#${id}`); },
    addEventListener(type, fn, opts) {
      if (!doc._listeners.has(type)) doc._listeners.set(type, []);
      doc._listeners.get(type).push(fn);
      if (opts && opts.signal) {
        opts.signal.addEventListener('abort', () => doc.removeEventListener(type, fn), { once: true });
      }
    },
    removeEventListener(type, fn) {
      const arr = doc._listeners.get(type);
      if (!arr) return;
      const idx = arr.indexOf(fn);
      if (idx !== -1) arr.splice(idx, 1);
    },
    dispatchEvent(ev) {
      ev.target = ev.target || doc.body;
      const list = doc._listeners.get(ev.type) || [];
      for (const fn of [...list]) fn.call(doc, ev);
    }
  };
  doc.body = new MockElement('body', doc);

  const root = doc.createElement('div');
  root.id = 'jfs-root';
  root.dataset.apiRuns = dataset.apiRuns || 'api/runs';
  root.dataset.rootUrl = dataset.rootUrl !== undefined ? dataset.rootUrl : '';
  root.dataset.title = dataset.title || 'Fleet Stages';
  root.dataset.limit = dataset.limit || '5';
  if (dataset.compact) root.dataset.compact = 'true';
  if (dataset.runPage) root.dataset.runPage = 'true';
  if (dataset.jobFullName) root.dataset.jobFullName = dataset.jobFullName;
  if (dataset.parallelThreshold !== undefined) root.dataset.parallelThreshold = String(dataset.parallelThreshold);
  doc.body.append(root);

  const winListeners = new Map();
  const win = {
    innerWidth: 1280,
    innerHeight: 800,
    location: new Proxy({ reload() {} }, {
      get: (target, prop) => (prop in target ? target[prop] : currentUrl[prop])
    }),
    history: {
      replaceState(_, __, nextUrl) {
        currentUrl = new URL(nextUrl, currentUrl.origin);
      }
    },
    localStorage: {
      getItem: (k) => (storage.has(k) ? storage.get(k) : null),
      setItem: (k, v) => storage.set(k, String(v)),
      removeItem: (k) => storage.delete(k)
    },
    addEventListener(type, fn, opts) {
      if (!winListeners.has(type)) winListeners.set(type, []);
      winListeners.get(type).push(fn);
      if (opts && opts.signal) {
        opts.signal.addEventListener('abort', () => win.removeEventListener(type, fn), { once: true });
      }
    },
    removeEventListener(type, fn) {
      const arr = winListeners.get(type);
      if (!arr) return;
      const idx = arr.indexOf(fn);
      if (idx !== -1) arr.splice(idx, 1);
    }
  };

  globalThis.document = doc;
  globalThis.window = win;
  globalThis.requestAnimationFrame = (cb) => { cb(); return 1; };

  return {
    document: doc,
    window: win,
    root,
    getCurrentUrl: () => currentUrl,
    cleanup() {
      globalThis.document = prev.document;
      globalThis.window = prev.window;
      globalThis.fetch = prev.fetch;
      globalThis.requestAnimationFrame = prev.requestAnimationFrame;
    }
  };
}
