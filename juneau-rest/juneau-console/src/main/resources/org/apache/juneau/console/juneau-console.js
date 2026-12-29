/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * Juneau console shell. Renders a page contract (see juneau-page.schema.json) into header, nav,
 * main cards, and footer. Auto-mounts synchronously from <script id="juneau-page"> when loaded.
 *
 * Inline <script> elements inside <template data-card|data-slot> run once, in document order, when the
 * template is inserted. External <script src> elements inside templates are not order-guaranteed; load
 * those through <@page init=> or <@scripts> instead.
 *
 * @example
 * // Register a card type before the shell auto-mounts (load your script BEFORE juneau-console.js),
 * // or mount manually in a test harness:
 * class KpiCard extends JuneauViews.model.Card {
 *   render() { this.el.textContent = this.spec.title + ': ' + this.spec.value; }
 * }
 * JuneauConsole.registerCard('kpi', KpiCard);
 * JuneauConsole.mount(contract, { root: document.body, document });
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const SUPPORTED_CONTRACT_VERSIONS = Object.freeze(["1"]);
	const SUPPORTED_MODEL_VERSIONS = Object.freeze(["1"]);
	const TYPE_RE = /^[a-z][a-z0-9-]{0,31}$/;
	const FATAL = new Set(["E-JS-1", "E-JS-2", "E-JS-3", "E-JS-5", "E-JS-6", "E-JS-7", "E-JS-11", "E-JS-12",
		"E-JS-20", "E-JS-21", "E-JS-23", "E-JS-46", "E-JS-114", "E-JS-115", "E-JS-120", "E-JS-122", "E-JS-123", "E-JS-124", "E-JS-126", "E-JS-127"]);
	const MSG = {
		"E-JS-1": "missing or unparseable <script id=\"juneau-page\">: '%s'",
		"E-JS-2": "unsupported page contract version '%s'; this shell supports '%s'",
		"E-JS-2-renamed": "page contract key 'version' was renamed to 'contractVersion'; regenerate the page with a current Juneau",
		"E-JS-3": "%s references template '%s', but no <template data-%s=\"%s\"> exists",
		"E-JS-4": "card '%s' has unknown type '%s'; registered types: '%s'",
		"E-JS-5": "activeNav '%s' is not a path in the nav tree (failed at '%s')",
		"E-JS-6": "duplicate %s id '%s'",
		"E-JS-7": "duplicate <template data-%s=\"%s\">",
		"E-JS-8": "card '%s' (type '%s') handler threw: '%s'",
		"E-JS-9": "unsafe href '%s' on %s '%s'",
		"E-JS-10": "datatables card '%s' needs JuneauViews.regions; load the views toolkit",
		"E-JS-11": "JuneauConsole.mount called twice on the same root",
		"E-JS-12": "card type '%s' is already registered",
		"E-JS-14": "terminal-view card '%s' needs JuneauViews.terminalView; load the views toolkit",
		"E-JS-20": "card type '%s' must match /^[a-z][a-z0-9-]{0,31}$/",
		"E-JS-21": "card type '%s': registerCard now takes a JuneauViews.model.Card subclass (class X extends JuneauViews.model.Card { render() {...} }); the object form was removed",
		"E-JS-21-method": "card type '%s': static roles/ops '%s' names a method that does not exist: %s",
		"E-JS-22": "card '%s' is not mounted",
		"E-JS-23": "JuneauConsoleCards entry '%s' is not a [type, handler] pair",
		"E-JS-41": "card '%s' subscribes to '%s', which is declared publisher=script, but no page script declared it by DOMContentLoaded",
		"E-JS-41-source": "data source '%s' subscribes to '%s', which is declared publisher=script, but no page script declared it by DOMContentLoaded",
		"E-JS-46": "page wires topics but juneau-bus.js is not loaded",
		"E-JS-48": "card '%s' (type '%s') has no op '%s'",
		"E-JS-51": "map path '%s' in card '%s' resolved to a non-scalar",
		"E-JS-83": "card '%s' %s resolved to a URL that is not a same-origin path: '%s'",
		"E-JS-84": "fetchJson refused a URL that is not a same-origin URL or path: '%s'",
		"E-JS-106": "page has data sources but juneau-data.js is not loaded",
		"E-JS-114": "handler name '%s' is invalid: use ns.name (lower-case first letter per segment, at least one dot)",
		"E-JS-115": "handler '%s' is already registered",
		"E-JS-116": "handler '%s' is not registered (declare the script that registers it in the page scripts)",
		"E-JS-117": "handle '%s' is detached; the call was ignored",
		"E-JS-118": "handler '%s' on '%s' threw: %s",
		"E-JS-119": "inline handler on '%s': %s",
		"E-JS-120": "modelVersion '%s' is not supported (supported: %s)",
		"E-JS-121": "%s: %s",
		"E-JS-122": "handler '%s' must be a function",
		"E-JS-123": "handler name '%s' uses the reserved juneau.* namespace",
		"E-JS-124": "page script '%s' failed to load: %s",
		"E-JS-125": "page uses the client object model but juneau-model.js is not loaded",
		"E-JS-126": "card '%s': switchers cannot be nested",
		"E-JS-127": "nested card id '%s' is already in use",
		"E-JS-128": "invalid symbol name '%s' on %s '%s'"
	};

	class JuneauConsoleError extends Error {
		constructor(code, msg) {
			super(msg);
			this.name = "JuneauConsoleError";
			this.code = code;
		}
	}

	const handlers = new Map();              // type -> {render, refresh, destroy}
	const mountedRoots = new WeakSet();
	const cardState = new Map();              // id -> {card, el, type, handler, ctx, destroyed, ...}
	const pendingByType = new Map();          // type -> [{card, host, state}]
	// Page bus.  Banner codes go to the page banner, inline codes onto the card they name.
	const BUS_BANNER_CODES = Object.freeze(["E-JS-52", "E-JS-53", "E-JS-56", "E-JS-57"]);
	const BUS_INLINE_CODES = new Set(["E-JS-41", "E-JS-44", "E-JS-47", "E-JS-48", "E-JS-49", "E-JS-51"]);
	const defaultEmptyText = () => t("juneau.console.nothingSelected", "Nothing selected.");
	const loadingText = () => t("juneau.console.loading", "Loading\u2026");
	let busState = "waiting";   // "waiting" until DOMContentLoaded, then "started" or "absent"
	const busQueue = [];        // {state, fn}: ctx.publish / ctx.subscribe calls made before DOMContentLoaded
	let busPainter = null;      // the bus.onError registration, made once per page
	let mounted = null;   // { contract, cards: Map<id, frozen card> }

	function fmt(msg, ...args) {
		let i = 0;
		return msg.replace(/%s/g, () => String(args[i++]));
	}

	// Card visibility: the page's top-level `facts` tested by the card's `visibleWhen` rule (one rule object, or a
	// list that must all match).  Presentation only.  This is a deliberate small twin of JuneauViews.rules.test,
	// because the shell must decide before any card handler (and possibly before the views toolkit) has loaded;
	// both are held to one shared corpus.  A field absent from the facts fails closed, except for `absent`.
	const FACT_MISSING = {};
	function factAt(facts, path) {
		let cur = facts;
		for (const part of String(path).split(".")) {
			if (cur === null || typeof cur !== "object" || !(part in cur)) return FACT_MISSING;
			cur = cur[part];
		}
		return cur;
	}
	function blankFact(v) { return v === null || v === undefined || String(v).trim() === ""; }
	function factRuleMatches(rule, facts) {
		const actual = factAt(facts, rule && rule.field);
		const missing = actual === FACT_MISSING;
		switch (rule && rule.op) {
			case "eq": return !missing && actual === rule.value;
			case "ne": return !missing && actual !== rule.value;
			case "present": return !missing && !blankFact(actual);
			case "absent": return missing || blankFact(actual);
			case "in": return !missing && Array.isArray(rule.value) && rule.value.includes(actual);
			case "contains": return !missing && Array.isArray(actual) && actual.includes(rule.value);
			default:
				console.error("[juneau-console] " + fmt("visibleWhen rule on field '%s' has unknown op '%s'", rule && rule.field, rule && rule.op));
				return false;
		}
	}
	function cardVisible(card, facts) {
		const w = card.visibleWhen;
		if (w === undefined || w === null) return true;
		const rules = Array.isArray(w) ? w : [w];
		return rules.every(r => factRuleMatches(r, facts));
	}

	// Every loud failure: one banner listing all failures, console.error, and a throw for fatal codes.
	function fail(doc, msgKey, ...args) {
		const msg = fmt(MSG[msgKey], ...args);
		const code = msgKey.replace(/-(renamed|method)$/, "");
		paintBanner(doc, code, msg);
		console.error("[juneau-console] " + msg);
		if (FATAL.has(code))
			throw new JuneauConsoleError(code, msg);
	}

	// Like fail(), but hands back the error it built instead of throwing it: the caller decides when to throw.
	function failCode(msgKey, ...args) {
		const msg = fmt(MSG[msgKey], ...args);
		const code = msgKey.replace(/-(renamed|method)$/, "");
		paintBanner(window.document, code, msg);
		console.error("[juneau-console] " + msg);
		return new JuneauConsoleError(code, msg);
	}

	// The page banner (the contract-error channel); the bus painter writes to it too.
	function paintBanner(doc, code, msg) {
		const body = doc.body;
		let banner = body && body.querySelector(".jc-console-error");
		if (body && !banner) {
			banner = doc.createElement("div");
			banner.className = "jc-console-error";
			banner.setAttribute("role", "alert");
			body.insertBefore(banner, body.firstChild);
		}
		// One item per distinct error: a page-level failure (E-JS-46) reaches here once per card.
		if (banner && !Array.from(banner.querySelectorAll(".jc-console-error-item")).some(i => i.getAttribute("data-juneau-error") === code && i.textContent === msg)) {
			const item = doc.createElement("div");
			item.className = "jc-console-error-item";
			item.setAttribute("data-juneau-error", code);
			item.textContent = msg;
			banner.appendChild(item);
		}
	}

	/**
	 * The one prefix rule every same-origin / allowlist URL guard applies to the ORIGINAL string, before anything else
	 * (never normalise and accept): true when the first or last character is a space or control character, or any
	 * character is a backslash, a C0 control character or DEL.  A browser strips leading/trailing C0 and space,
	 * deletes tab/CR/LF anywhere and reads a backslash as a slash, so each of those can turn a value that looks like a
	 * same-origin path into "//host".  The text of this function is identical in every file that carries it
	 * (checked by ViewsJs_SameOriginPath_Test) and mirrors SafePathTemplate.isSameOriginPath.  Callers handle the empty string.
	 */
	function hasUnsafeUrlChars(s) {
		return s.codePointAt(0) <= 32 || s.codePointAt(s.length - 1) <= 32 || /[\\\u0000-\u001f\u007f]/.test(s);
	}

	/**
	 * Whether `t` (already known to start with "/") is a protocol-relative URL: a literal "//host" or a triple-slash
	 * "///host" resolves to a THIRD-PARTY origin, not the same-site absolute path a bare single leading "/" is.  Every
	 * caller has already refused a backslash, tab/CR/LF and every other control character through hasUnsafeUrlChars,
	 * so there is nothing left to normalize here.
	 */
	function isProtocolRelativeUrl(t) {
		return t.charAt(1) === "/";
	}

	/**
	 * Whether `href` is safe to copy onto an href/src attribute: http(s), mailto, a fragment, or a path
	 * (relative or absolute, but NOT protocol-relative - see {@link isProtocolRelativeUrl}). A value with a backslash,
	 * a control character, or a leading/trailing space is refused outright by {@link hasUnsafeUrlChars} before
	 * anything else, so an obfuscated spelling such as "java\tscript:" never gets this far. javascript:/data:/
	 * vbscript: are then rejected by the explicit prefix check below, and the final `indexOf(":") < 0` fallback
	 * fails closed for any other scheme - it matches none of the three allowed absolute prefixes. A leading "/" is
	 * accepted ONLY when {@link isProtocolRelativeUrl} says it is not protocol-relative - a bare "//evil.example/x"
	 * resolves to a THIRD-PARTY origin, not the "relative path" a naive check would accept it as (a
	 * phishing/open-redirect defense, not an XSS one - a protocol-relative URL cannot run JS). Mirrors
	 * juneau-views.js's isSafeMarkdownHref; duplicated rather than imported for the same
	 * module-graph reason as {@link isProtocolRelativeUrl} above.
	 */
	function isSafeHref(href) {
		if (typeof href !== "string" || hasUnsafeUrlChars(href)) return false;
		const t = href.trim();
		if (!t) return false;
		const lower = t.toLowerCase();
		if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:"))
			return false;
		if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:"))
			return true;
		if (t.charAt(0) === "#")
			return true;
		if (t.charAt(0) === "/")
			return !isProtocolRelativeUrl(t);
		return lower.indexOf(":") < 0;
	}

	// The directory the views toolkit scripts load from; the sprite files are served beside juneau-icons.js.
	// Null when the page carries no juneau-icons.js: there is then no known sprite location (a guess would resolve
	// against the page's own directory, which is wrong on a nested route).
	function spriteBase(doc) {
		for (const script of doc.querySelectorAll("script")) {
			const m = /^(.*\/)?juneau-icons\.js(\?.*)?$/.exec(script.getAttribute("src") || "");
			if (m) return m[1] || "";
		}
		return null;
	}

	function el(doc, tag, cls) {
		const e = doc.createElement(tag);
		if (cls) e.className = cls;
		return e;
	}

	function link(doc, l, cls, where) {
		const a = el(doc, "a", cls);
		if (!isSafeHref(l.href)) {
			fail(doc, "E-JS-9", l.href, where, l.label);
			return null;
		}
		a.setAttribute("href", l.href);
		if (l.title) a.setAttribute("title", l.title);
		if (l.target) a.setAttribute("target", l.target);
		if (l.target === "_blank") a.setAttribute("rel", "noopener");
		a.textContent = l.label;
		return a;
	}

	function indexTemplates(doc, root) {
		const byCard = new Map(), bySlot = new Map();
		for (const t of root.querySelectorAll("template")) {
			const card = t.getAttribute("data-card"), slot = t.getAttribute("data-slot");
			if (card != null) {
				if (byCard.has(card)) fail(doc, "E-JS-7", "card", card);
				byCard.set(card, t);
			}
			if (slot != null) {
				if (bySlot.has(slot)) fail(doc, "E-JS-7", "slot", slot);
				bySlot.set(slot, t);
			}
		}
		return { byCard, bySlot };
	}

	function clone(doc, tpl) {
		return doc.importNode(tpl.content, true);
	}

	function checkIds(doc, c) {
		(function walk(nodes) {
			const seen = new Set();
			for (const n of nodes || []) {
				if (seen.has(n.id)) fail(doc, "E-JS-6", "nav", n.id);
				seen.add(n.id);
				walk(n.children);
			}
		})(c.nav);
		const cards = new Set();
		for (const card of c.cards || []) {
			if (cards.has(card.id)) fail(doc, "E-JS-6", "card", card.id);
			cards.add(card.id);
		}
	}

	function walkPath(nav, ids) {
		let level = nav || [];
		for (const id of ids) {
			const n = level.find(x => x.id === id);
			if (!n) return id;
			level = n.children || [];
		}
		return null;
	}

	function checkRefs(doc, c, tpl) {
		for (const scope of ["header", "footer"]) {
			const slots = (c[scope] && c[scope].slots) || {};
			for (const name of Object.keys(slots))
				if (!tpl.bySlot.has(slots[name]))
					fail(doc, "E-JS-3", scope + ".slots." + name, slots[name], "slot", slots[name]);
		}
		for (const card of c.cards || [])
			if (card.template != null && !tpl.byCard.has(card.template))
				fail(doc, "E-JS-3", "card '" + card.id + "'", card.template, "card", card.template);
	}

	// Segment-wise longest prefix; every query param in the href must match; ties go deeper, then first.
	function prefixMatch(nav, loc) {
		const path = (loc && loc.pathname) || "/";
		const params = new URLSearchParams((loc && loc.search) || "");
		let best = null, bestLen = -1;
		(function walk(nodes, trail) {
			for (const n of nodes || []) {
				const t = trail.concat(n.id);
				if (n.href) {
					const len = matchLen(n.href, path, params);
					if (len >= 0 && (len > bestLen || (len === bestLen && t.length > best.length))) {
						best = t;
						bestLen = len;
					}
				}
				walk(n.children, t);
			}
		})(nav, []);
		return best;
	}

	function segs(p) {
		return p.split("/").filter(s => s.length > 0);
	}

	function matchLen(href, path, params) {
		const q = href.indexOf("?");
		const hp = q < 0 ? href : href.slice(0, q);
		const hq = q < 0 ? "" : href.slice(q + 1);
		if (!hp.startsWith("/") || hp.startsWith("//")) return -1;
		const hs = segs(hp), ps = segs(path);
		if (hs.length > ps.length) return -1;
		for (let i = 0; i < hs.length; i++)
			if (hs[i] !== ps[i]) return -1;
		for (const [k, v] of new URLSearchParams(hq))
			if (params.get(k) !== v) return -1;
		return hs.length;
	}

	// A nav row wider than the viewport scrolls sideways.  The row is focusable (so the keyboard can scroll it), shows an
	// edge fade on each side that has more tabs (data-overflow-start / data-overflow-end, drawn in chrome.css), and
	// starts with the active tab in view.
	function wireNavOverflow(r) {
		r.setAttribute("tabindex", "0");
		const update = () => {
			const max = r.scrollWidth - r.clientWidth;
			r.setAttribute("data-overflow-start", max > 1 && r.scrollLeft > 1 ? "true" : "false");
			r.setAttribute("data-overflow-end", max > 1 && r.scrollLeft < max - 1 ? "true" : "false");
		};
		const settle = () => {
			const a = r.querySelector("[aria-current=page]");
			if (a && r.scrollWidth > r.clientWidth) r.scrollLeft = Math.max(0, a.offsetLeft - (r.clientWidth - a.offsetWidth) / 2);
			update();
		};
		r.addEventListener("scroll", update, { passive: true });
		if (typeof ResizeObserver === "function") new ResizeObserver(update).observe(r);
		if (typeof requestAnimationFrame === "function") requestAnimationFrame(settle);
	}

	function renderNav(doc, c, active) {
		if (!c.nav || c.nav.length === 0) return null;
		const nav = el(doc, "nav", "juneau-page-nav");
		if (c.navLayout === "vertical") nav.setAttribute("data-juneau-nav-layout", "vertical");
		const label = (c.header && c.header.title) || c.title;
		if (label) nav.setAttribute("aria-label", label);
		const row = (nodes, rowCls, linkCls, depth) => {
			const r = el(doc, "div", rowCls);
			let selected = null;
			for (const n of nodes) {
				const a = n.href ? link(doc, n, linkCls, "nav") : el(doc, "a", linkCls);
				if (!a) continue;
				if (!n.href) a.textContent = n.label;
				a.setAttribute("data-juneau-nav-id", n.id);
				if (active[depth] === n.id) {
					a.setAttribute("aria-current", "page");
					selected = n;
				}
				r.appendChild(a);
			}
			nav.appendChild(r);
			wireNavOverflow(r);
			return selected;
		};
		let sel = row(c.nav, "juneau-page-nav-sections", "juneau-page-nav-section", 0);
		for (let depth = 1; sel && sel.children && sel.children.length; depth++)
			sel = row(sel.children, "juneau-page-nav-children", "juneau-page-nav-child", depth);
		return nav;
	}

	// ---- Color scheme ----------------------------------------------------------------------------------------------
	// The pre-paint script in the page head sets data-jc-scheme on the root element. This section keeps it current
	// afterwards (OS changes, other tabs, the header control) and tells the page through juneau:theme-changed.
	// The visitor's stored choice counts only on pages that opt in with data-jc-scheme-toggle, like the head script.

	const SCHEME_KEY = "juneau-console:scheme";
	const schemeWired = new WeakSet();

	function schemeValue(v) {
		return v === "light" || v === "dark" ? v : null;
	}

	function readStoredScheme() {
		try {
			return schemeValue(window.localStorage.getItem(SCHEME_KEY));
		} catch (e) {
			return null;
		}
	}

	// stored is the visitor's choice (null for none); pass undefined to read it from storage.
	function resolveScheme(doc, stored) {
		const root = doc.documentElement;
		let s = null;
		if (root.hasAttribute("data-jc-scheme-toggle")) s = stored === undefined ? readStoredScheme() : stored;
		if (!s) s = schemeValue(root.getAttribute("data-jc-scheme-pin"));
		if (!s) {
			try {
				s = window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
			} catch (e) {
				s = "light";
			}
		}
		return s;
	}

	function syncSchemeControls(doc) {
		const chosen = doc.documentElement.hasAttribute("data-jc-scheme-toggle") ? readStoredScheme() || "auto" : "auto";
		for (const group of doc.querySelectorAll(".jc-scheme-toggle"))
			for (const b of group.querySelectorAll("button[role=radio]")) {
				const on = b.getAttribute("data-scheme") === chosen;
				b.setAttribute("aria-checked", on ? "true" : "false");
				b.setAttribute("tabindex", on ? "0" : "-1");
			}
	}

	// Sets the effective scheme and, only when it differs from the current one, announces the change.
	function applyScheme(doc, stored) {
		const next = resolveScheme(doc, stored);
		const root = doc.documentElement;
		const was = root.getAttribute("data-jc-scheme") || "light";
		root.setAttribute("data-jc-scheme", next);
		if (next !== was) doc.dispatchEvent(new CustomEvent("juneau:theme-changed", { detail: { scheme: next, theme: paletteName(doc) } }));
	}

	// ---- Theme selector --------------------------------------------------------------------------------------------
	// Independent of the scheme: the server's palette is the default, a stored pick (validated against the
	// data-jc-themes allow-list) overrides it, and "Page default" clears the pick. The head script applies a stored
	// pick before first paint; this section keeps the control and the palette link in step afterwards.

	const THEME_KEY = "juneau-console:theme";
	const PALETTE_RE = /juneau-theme-([a-z0-9-]+)\.css/;

	function themeLink(doc) {
		return doc.querySelector("link[data-jc-theme-link]");
	}

	function themeNames(doc) {
		return (doc.documentElement.getAttribute("data-jc-themes") || "").split(" ").filter(Boolean);
	}

	function hrefTheme(href) {
		const m = PALETTE_RE.exec(String(href || ""));
		return m ? m[1] : null;
	}

	// The palette now in effect (null when the page links none).
	function paletteName(doc) {
		const l = themeLink(doc);
		return l ? hrefTheme(l.getAttribute("href")) : null;
	}

	function readStoredTheme(doc) {
		try {
			const t = window.localStorage.getItem(THEME_KEY);
			return t && themeNames(doc).includes(t) ? t : null;
		} catch (e) {
			return null;
		}
	}

	function themeLabel(name) {
		return name.charAt(0).toUpperCase() + name.slice(1).replace(/-/g, " ");
	}

	// Points the palette link at a theme (null restores the page default) and announces it once the sheet has loaded.
	function chooseTheme(doc, name) {
		const l = themeLink(doc);
		if (!l) return;
		const current = l.getAttribute("href");
		if (!l.hasAttribute("data-jc-theme-default")) l.setAttribute("data-jc-theme-default", current);
		const base = l.getAttribute("data-jc-theme-default");
		try {
			if (name) window.localStorage.setItem(THEME_KEY, name);
			else window.localStorage.removeItem(THEME_KEY);
		} catch (e) {
			// storage is unavailable: the pick lasts for this page only
		}
		const next = name ? base.replace(PALETTE_RE, "juneau-theme-" + name + ".css") : base;
		if (next === current) return;
		// Announce once the new sheet is in effect. Some browsers skip the load event when a loaded link is re-pointed,
		// so the sheet itself is polled as well, and a slow or failed fetch still announces after a bounded wait.
		let done = false;
		let timer = null;
		const announce = function () {
			if (done) return;
			done = true;
			l.removeEventListener("load", announce);
			l.removeEventListener("error", announce);
			if (timer) window.clearInterval(timer);
			doc.dispatchEvent(new CustomEvent("juneau:theme-changed", {
				detail: { scheme: doc.documentElement.getAttribute("data-jc-scheme") || "light", theme: hrefTheme(next) }
			}));
		};
		l.addEventListener("load", announce);
		l.addEventListener("error", announce);
		let waited = 0;
		timer = window.setInterval(function () {
			waited += 50;
			if (waited >= 3000 || (l.sheet && l.sheet.href === l.href)) announce();
		}, 50);
		l.setAttribute("href", next);
	}

	// A labelled select: "Page default" first, then each allowed theme.
	function buildThemeControl(doc) {
		const wrap = el(doc, "label", "jc-theme-select");
		const text = el(doc, "span", "jc-theme-select-label");
		text.textContent = t("juneau.console.theme", "Theme");
		const sel = el(doc, "select");
		sel.setAttribute("aria-label", t("juneau.console.theme", "Theme"));
		const def = el(doc, "option");
		def.value = "";
		def.textContent = t("juneau.console.pageDefault", "Page default");
		sel.appendChild(def);
		for (const n of themeNames(doc)) {
			const o = el(doc, "option");
			o.value = n;
			o.textContent = themeLabel(n);
			sel.appendChild(o);
		}
		sel.value = readStoredTheme(doc) || "";
		sel.addEventListener("change", function () { chooseTheme(doc, sel.value || null); });
		wrap.appendChild(text);
		wrap.appendChild(sel);
		return wrap;
	}

	function wireScheme(doc) {
		if (schemeWired.has(doc)) return;
		schemeWired.add(doc);
		try {
			const mq = window.matchMedia("(prefers-color-scheme: dark)");
			if (mq && typeof mq.addEventListener === "function")
				mq.addEventListener("change", function () { applyScheme(doc); });
		} catch (e) {
			// no media-query support: the scheme stays as the head script left it
		}
		if (doc.documentElement.hasAttribute("data-jc-scheme-toggle") && typeof window.addEventListener === "function")
			window.addEventListener("storage", function (ev) {
				if (ev.key !== null && ev.key !== SCHEME_KEY) return;
				applyScheme(doc, ev.key === null ? null : schemeValue(ev.newValue));
				syncSchemeControls(doc);
			});
	}

	function chooseScheme(doc, choice) {
		try {
			if (choice === "auto") window.localStorage.removeItem(SCHEME_KEY);
			else window.localStorage.setItem(SCHEME_KEY, choice);
		} catch (e) {
			// storage is unavailable: the choice cannot persist, so the scheme stays as it was
		}
		applyScheme(doc);
		syncSchemeControls(doc);
	}

	// The Auto / Light / Dark radio group, wired. Arrow keys move and select, Home and End jump.
	function buildSchemeControl(doc) {
		wireScheme(doc);
		// Where the head script did not run, this brings the page in line with the control; otherwise it changes nothing.
		applyScheme(doc);
		const group = el(doc, "div", "jc-scheme-toggle");
		group.setAttribute("role", "radiogroup");
		group.setAttribute("aria-label", t("juneau.console.colorScheme", "Color scheme"));
		const pinned = !!schemeValue(doc.documentElement.getAttribute("data-jc-scheme-pin"));
		const buttons = [];
		for (const [value, label] of [["auto", t("juneau.console.schemeAuto", "Auto")], ["light", t("juneau.console.schemeLight", "Light")], ["dark", t("juneau.console.schemeDark", "Dark")]]) {
			const b = el(doc, "button");
			b.setAttribute("type", "button");
			b.setAttribute("role", "radio");
			b.setAttribute("data-scheme", value);
			if (value === "auto") b.setAttribute("title", pinned ? t("juneau.console.followAppDefault", "Follow app default") : t("juneau.console.followSystem", "Follow system"));
			b.textContent = label;
			b.addEventListener("click", function () { chooseScheme(doc, value); });
			buttons.push(b);
			group.appendChild(b);
		}
		group.addEventListener("keydown", function (ev) {
			const at = buttons.indexOf(doc.activeElement);
			if (at < 0) return;
			let to;
			if (ev.key === "ArrowRight" || ev.key === "ArrowDown") to = (at + 1) % buttons.length;
			else if (ev.key === "ArrowLeft" || ev.key === "ArrowUp") to = (at + buttons.length - 1) % buttons.length;
			else if (ev.key === "Home") to = 0;
			else if (ev.key === "End") to = buttons.length - 1;
			else return;
			ev.preventDefault();
			buttons[to].focus();
			chooseScheme(doc, buttons[to].getAttribute("data-scheme"));
		});
		const chosen = doc.documentElement.hasAttribute("data-jc-scheme-toggle") ? readStoredScheme() || "auto" : "auto";
		for (const b of buttons) {
			const on = b.getAttribute("data-scheme") === chosen;
			b.setAttribute("aria-checked", on ? "true" : "false");
			b.setAttribute("tabindex", on ? "0" : "-1");
		}
		return group;
	}

	function hasHeader(h) {
		const s = h.slots || {};
		return !!(h.title || h.subtitle || h.logo || (h.links && h.links.length) || h.userMenu || s.brand || s.actions || s.replace || h.search);
	}

	function paletteApi() {
		const w = typeof window !== "undefined" ? window : null;
		return w?.JuneauViews?.palette || null;
	}

	// The header's search trigger: a button that opens the views command palette.  Its visible text is also its
	// accessible name (the key hint is hidden from assistive technology, which hears the shortcut from
	// aria-keyshortcuts).  The palette script may load after this one, so while the page is still parsing the check
	// is deferred; with no palette the trigger is removed and one warning is logged.
	function buildSearchTrigger(doc) {
		const btn = el(doc, "button", "jc-header-search");
		btn.setAttribute("type", "button");
		btn.setAttribute("aria-haspopup", "dialog");
		btn.setAttribute("aria-keyshortcuts", "Control+K Meta+K");
		const icon = el(doc, "span", "jc-header-search-icon");
		icon.setAttribute("aria-hidden", "true");
		const svg = doc.createElementNS("http://www.w3.org/2000/svg", "svg");
		svg.setAttribute("viewBox", "0 0 24 24");
		svg.setAttribute("fill", "none");
		svg.setAttribute("stroke", "currentColor");
		svg.setAttribute("stroke-width", "2");
		svg.setAttribute("stroke-linecap", "round");
		const circle = doc.createElementNS("http://www.w3.org/2000/svg", "circle");
		circle.setAttribute("cx", "11");
		circle.setAttribute("cy", "11");
		circle.setAttribute("r", "7");
		const stem = doc.createElementNS("http://www.w3.org/2000/svg", "path");
		stem.setAttribute("d", "m20 20-3.5-3.5");
		svg.appendChild(circle);
		svg.appendChild(stem);
		icon.appendChild(svg);
		const label = el(doc, "span", "jc-header-search-label");
		label.textContent = t("juneau.palette.open", "Search");
		const kbd = el(doc, "kbd", "jc-header-search-kbd");
		kbd.setAttribute("aria-hidden", "true");
		kbd.setAttribute("dir", "ltr");
		const plat = (typeof navigator !== "undefined" && (navigator.userAgentData?.platform || navigator.platform)) || "";
		kbd.textContent = /Mac|iPhone|iPad/i.test(plat) ? "\u2318K" : "Ctrl K";
		btn.appendChild(icon);
		btn.appendChild(label);
		btn.appendChild(kbd);
		btn.addEventListener("click", () => { paletteApi()?.open({ returnFocusTo: btn }); });
		return btn;
	}

	function attachSearchTrigger(doc, actions, before) {
		const btn = buildSearchTrigger(doc);
		actions.insertBefore(btn, before || null);
		const check = () => {
			if (paletteApi()) return;
			if (btn.parentNode) btn.parentNode.removeChild(btn);
			console.warn("[juneau-console] header.search not drawn: juneau-views.js (the command palette) is not on the page");
		};
		if (paletteApi()) return;
		if (doc.readyState === "loading") onReady(doc, check);
		else check();
	}

	function renderHeader(doc, c, tpl) {
		const h = c.header || {};
		if (!hasHeader(h)) return null;
		const s = h.slots || {};
		if (s.replace) return clone(doc, tpl.bySlot.get(s.replace));
		const header = el(doc, "header", "jc-header");
		if (s.brand) {
			const brand = el(doc, "div", "jc-brand");
			brand.appendChild(clone(doc, tpl.bySlot.get(s.brand)));
			header.appendChild(brand);
		} else if (h.title || h.subtitle || h.logo) {
			const logo = h.logo || {};
			let brand;
			if (logo.href && isSafeHref(logo.href)) {
				brand = el(doc, "a", "jc-brand");
				brand.setAttribute("href", logo.href);
			} else {
				if (logo.href) fail(doc, "E-JS-9", logo.href, "header", "logo");
				brand = el(doc, "div", "jc-brand");
			}
			if (logo.symbol) {
				const drawSymbol = (base, first) => {
					if (!/^[a-z0-9_]{1,64}$/.test(logo.symbol)) {
						fail(doc, "E-JS-128", logo.symbol, "header", "logo");
						return;
					}
					const mark = el(doc, "div", "jc-logo jc-logo-symbol");
					mark.setAttribute("role", "img");
					mark.setAttribute("aria-label", logo.alt || h.title || "");
					const svg = doc.createElementNS("http://www.w3.org/2000/svg", "svg");
					svg.setAttribute("viewBox", "0 0 24 24");
					svg.setAttribute("aria-hidden", "true");
					const use = doc.createElementNS("http://www.w3.org/2000/svg", "use");
					use.setAttribute("href", base + "juneau-symbols-lucide.svg#juneau-sym-" + logo.symbol);
					svg.appendChild(use);
					mark.appendChild(svg);
					if (first) brand.insertBefore(mark, brand.firstChild);
					else brand.appendChild(mark);
				};
				const warnMissing = () => console.warn("[juneau-console] header logo symbol '" + logo.symbol + "' not drawn: the page has no juneau-icons.js script, so the sprite location is unknown");
				const base = spriteBase(doc);
				if (base !== null) drawSymbol(base, false);
				else if (doc.readyState === "loading") {
					// The shell mounts while the page is still parsing, so a toolkit script listed after it is not in the DOM yet.
					onReady(doc, () => {
						const late = spriteBase(doc);
						if (late === null) warnMissing();
						else drawSymbol(late, true);
					});
				} else warnMissing();
			}
			if (logo.src) {
				if (isSafeHref(logo.src)) {
					const img = el(doc, "div", "jc-logo jc-logo-image");
					img.setAttribute("role", "img");
					img.setAttribute("aria-label", logo.alt || h.title || "");
					img.setAttribute("style", "background-image:url('" + logo.src.replace(/['\\()\s]/g, encodeURIComponent) + "')");
					brand.appendChild(img);
				} else {
					fail(doc, "E-JS-9", logo.src, "header", "logo");
				}
			}
			if (h.logo && !logo.symbol && !logo.src) {
				const mark = el(doc, "div", "jc-logo jc-logo-default");
				mark.setAttribute("role", "img");
				mark.setAttribute("aria-label", logo.alt || h.title || "");
				brand.appendChild(mark);
			}
			if (h.title) {
				const t = el(doc, "span", "jc-brand-title");
				t.textContent = h.title;
				brand.appendChild(t);
			}
			if (h.subtitle) {
				const t = el(doc, "span", "jc-brand-subtitle");
				t.textContent = h.subtitle;
				brand.appendChild(t);
			}
			header.appendChild(brand);
		}
		const schemeToggle = doc.documentElement.hasAttribute("data-jc-scheme-toggle");
		const themeSelector = doc.documentElement.hasAttribute("data-jc-theme-selector") && !!themeLink(doc);
		if ((h.links && h.links.length) || s.actions || h.userMenu || schemeToggle || themeSelector || h.search) {
			const actions = el(doc, "div", "jc-header-actions");
			for (const l of h.links || []) {
				const a = link(doc, l, "jc-header-link", "header link");
				if (a) actions.appendChild(a);
			}
			if (s.actions) actions.appendChild(clone(doc, tpl.bySlot.get(s.actions)));
			if (h.search) attachSearchTrigger(doc, actions, null);
			if (themeSelector) actions.appendChild(buildThemeControl(doc));
			if (schemeToggle) actions.appendChild(buildSchemeControl(doc));
			if (h.userMenu) actions.appendChild(renderUserMenu(doc, h.userMenu));
			header.appendChild(actions);
		}
		return header;
	}

	let menuSeq = 0;

	// Fallback (no-views-stack) user menus, tracked so a SINGLE delegated keydown listener per document (see
	// wireFallbackEscape) can close whichever one is open, instead of renderUserMenu adding one doc-level listener
	// per call - which would otherwise accumulate without bound across repeated mounts sharing one document.
	const fallbackMenus = new Set();
	const fallbackEscapeWired = new WeakSet();

	function wireFallbackEscape(doc) {
		if (fallbackEscapeWired.has(doc)) return;
		fallbackEscapeWired.add(doc);
		doc.addEventListener("keydown", function (ev) {
			if (ev.key !== "Escape" || hasViewsStack()) return;
			for (const entry of fallbackMenus)
				if (entry.doc === doc && entry.trigger.getAttribute("aria-expanded") === "true") {
					entry.trigger.setAttribute("aria-expanded", "false");
					entry.list.style.display = "none";
				}
		});
	}

	// The trigger/list pair the chrome section's wireMenus() already understands (Behavior.MENU shape), plus a
	// local open/close fallback used only when the JuneauViews layer stack is absent.
	function renderUserMenu(doc, um) {
		const wrap = el(doc, "div", "jc-user-menu");
		const id = "jc-user-menu-" + (++menuSeq);
		const trigger = el(doc, "button", "jc-avatar");
		trigger.setAttribute("type", "button");
		trigger.setAttribute("aria-haspopup", "menu");
		trigger.setAttribute("aria-expanded", "false");
		trigger.setAttribute("aria-controls", id);
		trigger.setAttribute("aria-label", um.label);
		trigger.setAttribute("data-juneau-behavior", "menu");
		if (um.avatar && isSafeHref(um.avatar)) {
			const img = el(doc, "img", "jc-avatar-img");
			img.setAttribute("src", um.avatar);
			img.setAttribute("alt", "");
			trigger.appendChild(img);
		}
		const initials = el(doc, "span", "jc-avatar-initials");
		initials.textContent = um.initials || um.label.slice(0, 1).toUpperCase();
		trigger.appendChild(initials);
		const list = el(doc, "div", "jc-menu");
		list.id = id;
		list.setAttribute("role", "menu");
		list.style.display = "none";
		for (const item of um.items || []) {
			const a = link(doc, item, "jc-menu-item", "userMenu item");
			if (!a) continue;
			a.setAttribute("role", "menuitem");
			list.appendChild(a);
		}
		wrap.appendChild(trigger);
		wrap.appendChild(list);
		trigger.addEventListener("click", function (ev) {
			if (hasViewsStack()) return;   // the chrome section's wireMenus() owns it
			ev.preventDefault();
			const open = trigger.getAttribute("aria-expanded") === "true";
			trigger.setAttribute("aria-expanded", open ? "false" : "true");
			list.style.display = open ? "none" : "";
		});
		fallbackMenus.add({ doc, trigger, list });
		wireFallbackEscape(doc);
		return wrap;
	}

	function hasViewsStack() {
		const v = window.JuneauViews && window.JuneauViews.init;
		return !!(v && typeof v.pushLayer === "function" && typeof v.popLayer === "function");
	}

	function renderFooter(doc, c, tpl) {
		const f = c.footer;
		if (!f) return null;
		const footer = el(doc, "footer", "jc-page-footer");
		if (f.text != null) {
			const ftpl = doc.createElement("template");
			ftpl.innerHTML = f.text;
			footer.appendChild(doc.importNode(ftpl.content, true));
		}
		else if (f.slots && f.slots.content) footer.appendChild(clone(doc, tpl.bySlot.get(f.slots.content)));
		for (const l of f.links || []) {
			const a = link(doc, l, "jc-footer-link", "footer link");
			if (a) footer.appendChild(a);
		}
		return footer;
	}

	function onReady(doc, fn) {
		if (doc.readyState === "loading") doc.addEventListener("DOMContentLoaded", fn);
		else fn();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Card base class
	//-----------------------------------------------------------------------------------------------------------------

	// The minimal Card base: render/refresh/destroy plus the former per-card context members, delegating to the
	// context the shell built for the card.  juneau-model.js builds JuneauViews.model.Card on top of it; a page
	// without the views pack uses it as-is.  this.el and this.spec are plain own properties the shell assigns
	// before render().
	class ShellCard {
		constructor() { this._ctx = null; }
		get document() { return this._ctx.document; }
		get signal() { return this._ctx.signal; }
		template(name) { return this._ctx.template(name); }
		fail(msg) { return this._ctx.fail(msg); }
		onReady(fn) { return this._ctx.onReady(fn); }
		fetchJson(url, opts) { return this._ctx.fetchJson(url, opts); }
		isAbort(e) { return this._ctx.isAbort(e); }
		paintLoading(target) { return this._ctx.paintLoading(target); }
		paintError(...args) { return this._ctx.paintError(...args); }
		every(ms, fn, opts) { return this._ctx.every(ms, fn, opts); }
		prefs(ns) { return this._ctx.prefs(ns); }
		onDestroy(fn) { return this._ctx.onDestroy(fn); }
		announce(text) { return this._ctx.announce(text); }
		publish(topic, payload, opts) { return this._ctx.publish(topic, payload, opts); }
		subscribe(topic, fn, opts) { return this._ctx.subscribe(topic, fn, opts); }
		refresh() { return this._ctx.refresh(); }
		// Mounts another card inside this one: `card` is a card spec, `hostEl` the element it goes into, and
		// `opts.parent` an optional model handle the new card is added under.  The nested card is a full card (its own
		// bus topics, `cardApi` entry and lifecycle) that is destroyed with this one.  Returns the nested card.
		renderNested(card, hostEl, opts) { return mountNestedCard(this, card, hostEl, opts || {}); }
		render() { throw new Error("render() is required"); }
		destroy() { /* optional */ }
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Built-in card types
	//-----------------------------------------------------------------------------------------------------------------

	// The default (`sanitize` not false) path of an html card's `src` fragment: the markup is rebuilt node by node through the
	// views attribute-allowlist sanitizer (JuneauViews.init.fillSanitizedHtmlSlot, the one the SANITIZED_HTML detail
	// format uses) instead of being inserted as served.  The sanitizer clears the element it fills, so it fills a scratch
	// div whose children are then moved onto the card, which keeps the card title.  Without the views toolkit there is
	// no sanitizer to run, so it fails closed (nothing is painted) rather than falling back to the raw insert.
	function paintSanitizedFragment(doc, host, text) {
		const fill = window.JuneauViews?.init?.fillSanitizedHtmlSlot;
		if (typeof fill !== "function")
			throw new Error("html card sanitizing needs JuneauViews; load the views toolkit");
		const scratch = doc.createElement("div");
		fill(scratch, text);
		while (scratch.firstChild) host.appendChild(scratch.firstChild);
	}

	// Puts an html card's content in place of what the card showed before, so a refresh replaces it rather than adding
	// a second copy.  The card title stays; a bare card's content is swapped between its anchors.  A host the card has
	// moved on from is painted as it was: the write goes nowhere.
	function paintHtml(doc, card, el0, paint) {
		const state = cardState.get(card.id);
		if (!state || state.el !== el0) return paint(el0);
		if (state.anchor) {
			const end = state.anchor.end.parentNode;
			// Still being built, off the page (the first render at mount): nothing is there to replace.
			if (!end || end === el0) return paint(el0);
			return paintOnCard(doc, state, null, paint);
		}
		clearBody(el0);
		return paint(el0);
	}

	// Starts any widget runtime whose markup an html card just inserted (scanned from the document, since a bare card's
	// content sits between anchors rather than under the card element).  Today that is the calendar: its emitted
	// markup is inert until JuneauCalendar.initAll(scope) runs over it, and initAll is idempotent per calendar.  A page
	// that did not load the calendar toolkit simply keeps the inert markup.  The timeline card works the same way
	// through JuneauViews.init.initTimelines.
	function initWidgets(scope) {
		const cal = window.JuneauCalendar;
		if (cal && typeof cal.initAll === "function") cal.initAll(scope);
		const views = window.JuneauViews?.init;
		if (views && typeof views.initTimelines === "function") views.initTimelines(scope);
	}

	// Whether a fetched response's final URL is on the page's own origin.
	function isFinalUrlSameOrigin(url) {
		return typeof url === "string" && url.startsWith(window.location.origin + "/");
	}

	class HtmlCard extends ShellCard {
		render() {
			const card = this.spec, el0 = this.el, doc0 = this.document;
			if (card.template != null) {
				const node = this.template(card.template);
				paintHtml(this.document, card, el0, h => h.appendChild(node));
				this.onReady(function () { initWidgets(doc0); });
				return;
			}
			// A src that still has {tokens} (a bare card renders before its params arrive) is not fetched; the params render is.
			if (typeof card.src === "string" && HAS_TOKEN_RE.test(card.src)) return;
			if (!isSafeHref(card.src) || /^https?:/i.test(card.src) && !card.src.startsWith(window.location.origin + "/"))
				this.fail("src '" + card.src + "' is not same-origin");
			const doc = this.document;
			// A response that was redirected, or whose final URL is off this origin, is refused: the same-origin check above is on the requested URL only.
			fetch(card.src, { credentials: "same-origin", redirect: "follow" })
				.then(r => {
					if (r.redirected && !isFinalUrlSameOrigin(r.url)) return Promise.reject(new Error("src '" + card.src + "' redirected off this origin"));
					return r.ok ? r.text() : Promise.reject(new Error("HTTP " + r.status));
				})
				.then(text => {
					if (card.sanitize !== false) {
						// The fragment can arrive while the views scripts further down the page have not run yet; wait for the
						// page to be ready before looking for the sanitizer.
						this.onReady(function () {
							try {
								paintHtml(doc, card, el0, h => paintSanitizedFragment(doc, h, text));
								initWidgets(doc);
							} catch (e) {
								fail(doc, "E-JS-8", card.id, card.type, e && e.message);
							}
						});
						return;
					}
					const tpl = doc.createElement("template");
					tpl.innerHTML = text;
					paintHtml(doc, card, el0, h => h.appendChild(doc.importNode(tpl.content, true)));
					this.onReady(function () { initWidgets(doc0); });
				})
				.catch(e => fail(doc, "E-JS-8", card.id, card.type, e.message));
		}
	}

	// Terminal-view bridge: mounts JuneauViews.terminalView once per card on DOMContentLoaded; the cleanup is discarded (no card teardown).
	class TerminalViewCard extends ShellCard {
		render() {
			const card = this.spec, el0 = this.el, doc = this.document;
			const body = doc.createElement("div");
			body.id = card.id + "-body";
			body.className = "jc-card-body";
			el0.setAttribute("data-juneau-card", "terminal-view");
			el0.appendChild(body);
			const terminalView = card.terminalView && typeof card.terminalView === "object" && !Array.isArray(card.terminalView) ? card.terminalView : {};
			this.onReady(function () {
				const rv = window.JuneauViews && window.JuneauViews.terminalView;
				if (!rv || typeof rv.mount !== "function") {
					fail(doc, "E-JS-14", card.id);
					return;
				}
				try {
					rv.mount(body, Object.assign({}, terminalView), {});
				} catch (e) {
					fail(doc, "E-JS-8", card.id, card.type, e && e.message);
				}
			});
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Mount
	//-----------------------------------------------------------------------------------------------------------------

	const DEFAULT_CSRF_HEADER = "X-Csrf-Token";

	function csrfHeaders(doc, method) {
		if (method === "GET" || method === "HEAD") return {};
		const token = doc.body && doc.body.getAttribute("data-juneau-csrf");
		if (!token) return {};
		const name = (doc.body.getAttribute("data-juneau-csrf-header") || DEFAULT_CSRF_HEADER);
		const h = {};
		h[name] = token;
		return h;
	}

	let announceRegion = null;

	function announce(doc, text) {
		if (window.JuneauViews && window.JuneauViews.announce && typeof window.JuneauViews.announce === "function") {
			window.JuneauViews.announce(text);
			return;
		}
		if (!announceRegion || announceRegion.ownerDocument !== doc) {
			announceRegion = el(doc, "div", "jc-sr-announce");
			announceRegion.setAttribute("role", "status");
			announceRegion.setAttribute("aria-live", "polite");
			announceRegion.style.position = "absolute";
			announceRegion.style.left = "-9999px";
			doc.body.appendChild(announceRegion);
		}
		announceRegion.textContent = "";
		announceRegion.textContent = text;
	}

	function paintLoading(doc, target) {
		const t = target || doc.body;
		while (t.firstChild) t.removeChild(t.firstChild);
		const p = el(doc, "div", "jc-card-loading");
		p.setAttribute("role", "status");
		p.textContent = loadingText();
		t.appendChild(p);
	}

	function paintError(doc, target, err) {
		const t = target || doc.body;
		while (t.firstChild) t.removeChild(t.firstChild);
		const p = el(doc, "div", "jc-card-error");
		p.setAttribute("role", "alert");
		p.textContent = (err && err.message) || String(err);
		t.appendChild(p);
	}

	function isAbort(err) {
		return !!err && (err.name === "AbortError" || err.code === 20);
	}

	// A same-origin path, or an absolute http(s) URL on this page's origin (the job-log card hands its cancel URL over
	// in that form).  Anything with a backslash, control character or edge space is refused before the origin compare.
	function isSafeFetchUrl(url) {
		if (isSafeChromeEndpoint(url)) return true;
		if (typeof url !== "string" || !url || hasUnsafeUrlChars(url)) return false;
		try {
			const u = new URL(url);
			return (u.protocol === "http:" || u.protocol === "https:") && u.origin === window.location.origin;
		} catch (e) {
			return false;
		}
	}

	function makeFetchJson(doc, state) {
		return function fetchJson(url, init) {
			if (!isSafeFetchUrl(url)) {
				const msg = fmt(MSG["E-JS-84"], url);
				console.error("[juneau-console] E-JS-84 " + msg);
				return Promise.reject(new Error("E-JS-84 " + msg));
			}
			if (state.inflight) state.inflight.abort();
			const controller = new AbortController();
			state.inflight = controller;
			const opts = Object.assign({ credentials: "same-origin" }, init);
			const method = (opts.method || "GET").toUpperCase();
			opts.method = method;
			// Ask for JSON explicitly: a content-negotiating endpoint answers the browser's default */* with HTML.
			opts.headers = Object.assign({ Accept: "application/json" }, init && init.headers, csrfHeaders(doc, method));
			opts.signal = controller.signal;
			return fetch(url, opts).then(function (r) {
				if (state.inflight === controller) state.inflight = null;
				// Only a SyntaxError means the body is not JSON.  The body read can also fail after the headers: an abort,
				// or a transport TypeError when a navigation tears the page down mid-body.  Neither is an empty result.
				if (r.ok) return r.json ? r.json().catch(function (e) {
					if (e && e.name === "SyntaxError") return null;
					if (isAbort(e)) throw e;
					throw new Error(t("juneau.console.requestFailed", "Request failed"));
				}) : null;
				const parsed = r.json ? r.json().catch(function (e) {
					if (isAbort(e)) throw e;
					return null;
				}) : Promise.resolve(null);
				return parsed.then(function (body) {
					const msg = (body && body.message) || t("juneau.console.httpStatus", "HTTP {status}", { status: String(r.status) });
					throw new Error(msg);
				});
			}, function (e) {
				if (state.inflight === controller) state.inflight = null;
				if (isAbort(e)) throw e;
				throw new Error(t("juneau.console.requestFailed", "Request failed"));
			});
		};
	}

	function makeEvery(doc, state) {
		const validMs = n => typeof n === "number" && isFinite(n) && n > 0;
		return function every(ms, fn, opts) {
			if (!validMs(ms)) {
				// A non-positive or non-numeric period would make setInterval spin; refuse and hand back an inert handle.
				console.warn("[juneau-console] ctx.every ignored: period must be a positive finite number of milliseconds");
				return { stop: function () {}, setMs: function () {} };
			}
			const pauseWhen = opts && opts.pauseWhen;
			let msRef = ms;
			const tick = function () {
				if (state.destroyed) return;
				if (doc.hidden) return;
				if (pauseWhen && pauseWhen()) return;
				fn();
			};
			let id = setInterval(tick, msRef);
			let stopped = false;
			const handle = {
				stop: function () { stopped = true; clearInterval(id); state.intervals.delete(handle); },
				// Re-arms at the new period; tick() keeps gating on destroyed / hidden / pauseWhen, so a paused or hidden
				// card still skips until resumed.  A stopped or destroyed handle ignores the change.
				setMs: function (n) {
					if (stopped || state.destroyed) return;
					if (!validMs(n)) return;
					msRef = n;
					clearInterval(id);
					id = setInterval(tick, msRef);
				}
			};
			state.intervals.add(handle);
			return handle;
		};
	}

	function makePrefs(id) {
		return function prefs(namespace) {
			const ns = namespace ? (id + ":" + namespace) : id;
			const key = k => "juneau-card:" + ns + ":" + k;
			return {
				get: function (k, dflt) {
					try {
						const raw = localStorage.getItem(key(k));
						if (raw == null) return dflt;
						return JSON.parse(raw);
					} catch (e) {
						return dflt;
					}
				},
				set: function (k, v) {
					try {
						localStorage.setItem(key(k), JSON.stringify(v));
					} catch (e) {
						// unavailable or quota-exceeded storage never throws into card code
					}
				},
				remove: function (k) {
					try {
						localStorage.removeItem(key(k));
					} catch (e) {
						// as above
					}
				}
			};
		};
	}

	function buildCtx(doc, state, templateFn) {
		return {
			document: doc,
			template: templateFn,
			fail: msg => { throw new Error(msg); },
			onReady: fn => onReady(doc, fn),
			fetchJson: makeFetchJson(doc, state),
			isAbort: isAbort,
			paintLoading: target => paintOnCard(doc, state, target, t => paintLoading(doc, t)),
			// paintError(err) or paintError(target, err).
			paintError: (target, err) => {
				if (err === undefined && target instanceof Error) { err = target; target = null; }
				paintOnCard(doc, state, target, t => paintError(doc, t, err));
			},
			every: makeEvery(doc, state),
			prefs: namespace => makePrefs(state.card.id)(namespace),
			onDestroy: fn => { state.destroyCallbacks.push(fn); },
			announce: text => announce(doc, text),
			signal: state.controller.signal,
			publish: (topic, payload, opts) => viaBus(doc, state, own => own.publish(topic, payload, opts)),
			subscribe: (topic, fn, opts) => subscribeVia(doc, state, topic, fn, opts),
			refresh: () => refreshCard(state.card.id)
		};
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Page bus: card:<id>, cmd:<id>, declared roles, ctx.publish
	//-----------------------------------------------------------------------------------------------------------------

	const TOKEN_RE = /\{([A-Za-z0-9_.-]+)\}/g;
	const HAS_TOKEN_RE = /\{[A-Za-z0-9_.-]+\}/;

	function arr(v) { return Array.isArray(v) ? v : []; }
	function tableView(card) { return card.table && typeof card.table === "object" ? card.table : card; }
	function ribbonOf(card) { return arr(tableView(card).ribbon); }

	// The card's bus owner, created on first use: every shell write for the card goes through it.
	function ownerFor(state) {
		if (!state.bus) state.bus = window.JuneauViews.bus.owner(state.card.id);
		return state.bus;
	}

	// Runs fn(owner) now once the bus is up, at DOMContentLoaded while it may still load, else E-JS-46.
	function viaBus(doc, state, fn) {
		if (state.destroyed) return undefined;    // a late ctx call from a dead card must not mint a never-disposed owner
		if (busState === "started") return fn(ownerFor(state));
		if (busState === "waiting") {
			busQueue.push({ state: state, fn: fn });
			return undefined;
		}
		fail(doc, "E-JS-46");
	}

	// ctx.subscribe: the unsubscribe works before and after the bus starts; a re-render calls it (renderOffs).
	function subscribeVia(doc, state, topic, fn, opts) {
		let off = null, cancelled = false;
		viaBus(doc, state, function (own) { if (!cancelled) off = own.subscribe(topic, fn, opts); });
		const unsubscribe = function () {
			cancelled = true;
			if (off) off();
			off = null;
		};
		state.renderOffs.push(unsubscribe);
		return unsubscribe;
	}

	function lifecycle(state) {
		const p = { schemaVersion: 1, id: state.card.id, type: state.type, state: state.phase };
		if (state.error) p.error = state.error;
		return p;
	}

	// Tracks the card's phase from mount on; publishes card:<id> once the card is wired.
	function setPhase(state, phase, error) {
		state.phase = phase;
		state.error = phase === "failed" ? error : null;
		if (state.wired) state.bus.publish("card:" + state.card.id, lifecycle(state));
	}

	function unwireCard(state) {
		setPhase(state, "destroyed");
		if (state.bus) state.bus.dispose();    // clears card:<id> and every implicit topic
	}

	function paramsSubs(card) { return arr(card.subscribes).filter(s => s && s.as === "params"); }

	function hasTokens(card) {
		return [card.src, card.dataUrl, tableView(card).dataUrl].some(u => typeof u === "string" && HAS_TOKEN_RE.test(u));
	}

	function awaitingParams(state) { return paramsSubs(state.origCard).length > 0 && hasTokens(state.card); }

	function fill(url, params) {
		return url.replace(TOKEN_RE, (m, k) => Object.hasOwn(params, k) ? encodeURIComponent(String(params[k])) : m);
	}

	// The contract card with every resolvable {token} in src / dataUrl / table.dataUrl filled in.
	function resolveCard(card, params) {
		const out = Object.assign({}, card);
		if (typeof card.src === "string") out.src = fill(card.src, params);
		if (typeof card.dataUrl === "string") out.dataUrl = fill(card.dataUrl, params);
		if (card.table && typeof card.table === "object" && typeof card.table.dataUrl === "string")
			out.table = Object.assign({}, card.table, { dataUrl: fill(card.table.dataUrl, params) });
		return Object.freeze(out);
	}

	function urlKey(card) { return JSON.stringify([card.src, card.dataUrl, tableView(card).dataUrl]); }

	// Everything but the title: the card element itself stays, so its id, listeners and place on the page do too.
	function clearBody(host) {
		for (const n of Array.from(host.childNodes))
			if (!(n.classList && n.classList.contains("jc-card-title"))) host.removeChild(n);
	}

	// A bare html card has no element of its own: its host is a DocumentFragment that is empty once appended to the
	// page.  A pair of comment nodes brackets its content on the page instead; clearing removes what lies between
	// them and new content goes in before the end one.
	function clearCard(state) {
		const a = state.anchor;
		if (!a) return clearBody(state.el);
		const parent = a.end.parentNode;
		if (!parent || a.start.parentNode !== parent) return;
		for (let n = a.start.nextSibling; n && n !== a.end && n.parentNode === parent; n = a.start.nextSibling) parent.removeChild(n);
	}

	// An anchored card whose end anchor has left the page has nowhere to put anything: the write is dropped.
	function appendToCard(state, node) {
		const a = state.anchor;
		if (!a) return state.el.appendChild(node);
		if (a.end.parentNode) a.end.parentNode.insertBefore(node, a.end);
	}

	// The host an anchored card's handler writes to.  It is a DocumentFragment, empty once the page has taken its
	// content, so its appendChild is redirected to the anchor: a handler that writes later (a fetch settling, a
	// refresh) still lands on the page.  A host the card has moved on from (re-rendered or unrendered) writes nowhere.
	// Only appendChild is redirected: a handler writing to a bare host must use appendChild (insertBefore, innerHTML,
	// reading childNodes and the like act on the empty fragment).
	function bindBare(state, host) {
		const own = host.appendChild;
		host.appendChild = function (node) {
			const end = state.anchor.end;
			if (!end.parentNode || end.parentNode === host) return own.call(host, node);    // still being built, off the page
			if (state.el !== host) return node;                                               // superseded: dropped
			return end.parentNode.insertBefore(node, end);
		};
		state.el = host;
		return host;
	}

	// Paints into `target`, or into the card itself when there is none.  An anchored card is painted off to the side and
	// swapped in between its anchors, so the anchors themselves are never cleared.
	function paintOnCard(doc, state, target, paint) {
		if (target || !state.anchor) return paint(target || state.el);
		const scratch = doc.createDocumentFragment();
		paint(scratch);
		clearCard(state);
		appendToCard(state, scratch);
	}

	function paintAwaiting(doc, state) {
		clearCard(state);
		const sub = paramsSubs(state.origCard).find(s => typeof s.emptyText === "string");
		const p = el(doc, "div", "jc-card-empty");
		p.setAttribute("role", "status");
		p.textContent = sub ? sub.emptyText : defaultEmptyText();
		appendToCard(state, p);
	}

	// Undoes one render: its ctx.subscribe calls, ctx.every timers, in-flight fetch and the handler's own state.
	// ctx.onDestroy callbacks belong to the card's lifetime and wait for destroyCard.
	function unrender(doc, state) {
		state.renderSeq = (state.renderSeq || 0) + 1;
		for (const off of state.renderOffs.splice(0)) off();
		for (const h of Array.from(state.intervals)) h.stop();
		if (state.inflight) state.inflight.abort();
		if (state.rendered) {
			state.rendered = false;
			settle(doc, state, () => callDestroy(state));
		}
		clearCard(state);
		if (state.anchor) state.el = doc.createDocumentFragment();    // the old host is superseded: a late write to it is dropped
	}

	// The first resolved src / dataUrl / table.dataUrl that is not a same-origin path, as {what, url}; null when all are fine.
	// A {token} that fills to "" turns "/{id}/x" into "//x", a protocol-relative URL to another host.
	function unsafeResolved(card) {
		const urls = [["src", card.src], ["dataUrl", card.dataUrl], ["table.dataUrl", tableView(card).dataUrl]];
		for (const [what, u] of urls)
			if (typeof u === "string" && !isSafeFetchUrl(u)) return { what: what, url: u };
		return null;
	}

	function applyParams(doc, state) {
		const next = resolveCard(state.origCard, state.params);
		const key = urlKey(next);
		if (key === state.paramsKey) return;
		state.paramsKey = key;
		unrender(doc, state);
		setPhase(state, "pending");
		const bad = hasTokens(next) ? null : unsafeResolved(next);
		if (bad) {
			state.card = state.origCard;
			return paintCardError(doc, state, "E-JS-83", fmt(MSG["E-JS-83"], state.origCard.id, bad.what, bad.url));
		}
		if (hasTokens(next)) {
			state.card = state.origCard;
			paintAwaiting(doc, state);
			return;
		}
		state.card = next;
		if (!state.anchor) return renderCard(doc, next, state.el, state, state.handler, false);
		// A bare card renders into a fresh host whose writes go to the anchor.
		renderCard(doc, next, bindBare(state, doc.createDocumentFragment()), state, state.handler, true);
	}

	// {value} for a usable message, {empty: true} for a clear or a missing path, {bad: path} for E-JS-51.
	function mapped(bus, sub, payload, scalar) {
		if (payload == null) return { empty: true };
		if (!sub.map || typeof sub.map !== "object") return { value: payload };
		const value = {};
		for (const target of Object.keys(sub.map)) {
			const v = bus.util.resolvePath(payload, sub.map[target]);
			if (v == null) return { empty: true };
			if (scalar && typeof v === "object") return { bad: sub.map[target] };
			value[target] = v;
		}
		return { value: value };
	}

	function onParams(doc, bus, state, sub, payload) {
		if (state.destroyed) return;
		const m = mapped(bus, sub, payload, true);
		if (m.bad) return paintCardError(doc, state, "E-JS-51", fmt(MSG["E-JS-51"], m.bad, state.card.id));
		if (m.empty) {
			if (sub.whenEmpty === "keep") return;
			for (const k of Object.keys(sub.map || {})) delete state.params[k];
		} else {
			Object.assign(state.params, m.value);
		}
		applyParams(doc, state);
	}

	// Card lifetime subscriptions: owner-bound, so destroyCard's dispose() ends them.
	function wireSubscription(doc, bus, state, sub) {
		const own = ownerFor(state);
		if (sub.as === "refresh") {
			own.subscribe(sub.topic, () => shellRefresh(state), { retained: false });
		} else if (sub.as === "params") {
			own.subscribe(sub.topic, payload => onParams(doc, bus, state, sub, payload));
		} else {
			const role = Object.hasOwn(state.handler.roles, sub.as) ? state.handler.roles[sub.as] : null;
			if (typeof role !== "string") return;    // E-JS-47, already reported by bus.wiring.validate
			own.subscribe(sub.topic, function (payload, meta) {
				const m = mapped(bus, sub, payload, false);
				if (m.empty && sub.whenEmpty === "keep") return;
				settle(doc, state, () => ensureInstance(state)[role](m.empty ? null : m.value, meta));
			});
		}
	}

	function shellRefresh(state) {
		if (state.destroyed || !state.handler || awaitingParams(state)) return;
		refreshCard(state.card.id);
	}

	// A cmd refresh on a card that reads a data: topic reloads that source first; the card then redraws from the handle
	// the source publishes.  Only the cmd path forwards: a card-level refresh subscription, ctx.refresh and refreshCard
	// just redraw from the current handle, so a timer that should reload a source subscribes the source itself.
	function forwardRefresh(doc, state, cmd) {
		const src = state.card.source;
		if (typeof src !== "string" || src.indexOf("data:") !== 0) return;
		const clearCache = !!(cmd.options && cmd.options.clearCache);
		guarded(doc, state.card.id, () => ownerFor(state).publish("cmd:" + src.slice(5),
			{ schemaVersion: 1, op: "refresh", options: { clearCache: clearCache } }));
	}

	function onCmd(doc, state, cmd) {
		if (state.destroyed || !state.handler || !cmd || typeof cmd.op !== "string") return;
		if (cmd.op === "refresh") {
			forwardRefresh(doc, state, cmd);
			return shellRefresh(state);
		}
		if (awaitingParams(state)) {
			console.warn("[juneau-console] card '" + state.card.id + "' is waiting for its params; op '" + cmd.op + "' ignored");
			return;
		}
		const op = Object.hasOwn(state.handler.ops, cmd.op) ? state.handler.ops[cmd.op] : undefined;
		if (typeof op !== "string")
			return paintCardError(doc, state, "E-JS-48", fmt(MSG["E-JS-48"], state.card.id, state.type, cmd.op));
		return settle(doc, state, () => ensureInstance(state)[op](cmd));
	}

	// A handler call the shell makes for the bus: a throw or a rejection is E-JS-8, like render's.
	function settle(doc, state, fn) {
		let r;
		try {
			r = fn();
		} catch (e) {
			fail(doc, "E-JS-8", state.card.id, state.type, e && e.message);
			return;
		}
		if (r && typeof r.then === "function")
			r.then(null, e => fail(doc, "E-JS-8", state.card.id, state.type, e && e.message));
	}

	// An inline bus error: appended to the card, so the card's own content stays.  A bare card has no element
	// of its own, so its errors go to the page banner.
	function paintCardError(doc, state, code, msg, logged) {
		if (!logged) console.error("[juneau-console] " + msg);
		const host = state && state.el;
		if (!host || host.nodeType !== 1) return paintBanner(doc, code, msg);
		const slot = el(doc, "div", "jc-card-bus-error");
		slot.setAttribute("data-juneau-error", code);
		paintError(doc, slot, { message: msg });
		host.appendChild(slot);
	}

	// bus.onError: the bus has already logged the error; this only paints it.
	function routeBusError(doc, err) {
		const d = err.detail || {};
		if (d.banner || BUS_BANNER_CODES.includes(err.code)) return paintBanner(doc, err.code, err.message);
		const state = BUS_INLINE_CODES.has(err.code) && d.paintOn != null ? cardState.get(d.paintOn) : null;
		if (state) paintCardError(doc, state, err.code, err.message, true);
	}

	// A BusError the shell itself catches (declare, claim, a buffered ctx call) is painted like a reported one.
	function guarded(doc, paintOn, fn) {
		try {
			return fn();
		} catch (e) {
			const code = (e && e.code) || "E-JS-8";
			const d = (e && e.detail) || {};
			console.error("[juneau-console] " + (e && e.message));
			const state = d.banner || BUS_BANNER_CODES.includes(code) ? null : cardState.get(d.paintOn != null ? d.paintOn : paintOn);
			if (state) paintCardError(doc, state, code, e.message, true);
			else paintBanner(doc, code, e && e.message);
		}
	}

	function paintWiringProblems(doc, problems) {
		for (const p of problems) {
			const state = p.card != null ? cardState.get(p.card) : null;
			if (state) {
				paintCardError(doc, state, p.code, p.message);
			} else {
				console.error("[juneau-console] " + p.message);
				paintBanner(doc, p.code, p.message);
			}
		}
	}

	// One DataSource or Derived per contract.dataSources entry, created by juneau-data.js.  E-JS-106 (not fatal) when
	// that script is missing or predates data sources.
	function bootDataSources(doc, contract) {
		const data = window.JuneauViews && window.JuneauViews.data;
		if (!data || typeof data.boot !== "function") return fail(doc, "E-JS-106");
		guarded(doc, null, () => data.boot(contract));
	}

	// Every card spec on the page: the contract's own plus, depth first, the specs a card type reports through its
	// static nestedCards(spec) (a switcher's view cards), so bus declarations and validation see them before they are built.
	function allCards(contract) {
		const out = [];
		const walk = list => {
			for (const c of arr(list)) {
				if (!c || typeof c !== "object") continue;
				out.push(c);
				const cls = cardClass(c.type);
				if (cls && typeof cls.nestedCards === "function") {
					let nested = [];
					try { nested = arr(cls.nestedCards(c)); } catch (e) { console.error("[juneau-console] nestedCards of '" + c.id + "' threw: " + (e && e.message)); } // NOSONAR javascript:S2486 -- reported, the walk goes on
					walk(nested);
				}
			}
		};
		walk(contract.cards);
		return out;
	}

	function wiresTopics(contract) {
		if (arr(contract.topics).length || arr(contract.bridges).length || arr(contract.dataSources).length)
			return true;
		return allCards(contract).some(c => arr(c.publishes).length || arr(c.subscribes).length
			|| ribbonOf(c).some(i => i && (i.target != null || i.type === "publish")));
	}

	// The card-type table bus.wiring.validate reads: roles and ops a type accepts, and its implicit topics.
	function cardTypeTable() {
		const out = {};
		for (const [type, h] of handlers) out[type] = { roles: Object.keys(h.roles), ops: Object.keys(h.ops), implicit: h.cls && !h.hasImplicit ? undefined : h.implicit };
		return out;
	}

	// The contract as the bus validator should see it: its cards plus every nested card spec.
	function withNestedCards(contract) {
		return Object.assign({}, contract, { cards: allCards(contract) });
	}

	function startBus(doc, bus, contract) {
		busState = "started";
		if (!busPainter) busPainter = bus.onError(err => routeBusError(doc, err));
		for (const t of arr(contract.topics))
			if (t && t.publisher !== "script")
				guarded(doc, null, () => {
					if (!bus.util.parseTopic(t.topic, { pattern: true }).framework) bus.declare(t.topic, { retain: t.retain, by: "contract" });
				});
		for (const c of allCards(contract))
			for (const p of arr(c.publishes))
				guarded(doc, c.id, () => bus.declare(p.topic, { retain: p.retain, by: c.id }));
	}

	// Claims and publishes one card's own topics (card:<id>, cmd:<id>, implicit topics).
	function wireOne(doc, bus, state) {
		const id = state.card.id;
		guarded(doc, id, () => {
			const own = ownerFor(state);
			own.claim("card:" + id);
			state.wired = true;
			own.publish("card:" + id, lifecycle(state));
			// echo: the card's own ribbon publishes cmd:<own id> too, and a self-echo would swallow it.
			// A handler that publishes cmd:<own id> again loops; the bus hop/drain cap bounds it.
			own.subscribe("cmd:" + id, cmd => onCmd(doc, state, cmd), { echo: true });
		});
		if (!state.handler) return;
		let implicit = [];
		guarded(doc, id, () => { implicit = arr(state.handler.implicit(state.origCard)); });
		for (const t of implicit)
			guarded(doc, id, () => {
				const p = bus.util.parseTopic(t);
				if (p.framework && p.kind !== "command") ownerFor(state).claim(t);
			});
	}

	// Subscribes one card to the topics its spec lists.
	function wireSubs(doc, bus, state) {
		if (!state.handler || state.subsWired) return;
		state.subsWired = true;
		for (const sub of arr(state.origCard.subscribes))
			if (sub && typeof sub.topic === "string")
				guarded(doc, state.card.id, () => wireSubscription(doc, bus, state, sub));
	}

	// Pass 1 claims and publishes every card's own topics; pass 2 subscribes.  A retained value that a
	// subscription replays into a role can then never race a claim.  The cards are the contract's plus every
	// nested card already built, whether or not its type reports it through nestedCards.
	function wireCards(doc, bus, contract) {
		const seen = new Set();
		const live = [];
		const add = s => { if (s && !s.destroyed && !s.wired && !seen.has(s)) { seen.add(s); live.push(s); } };
		for (const c of allCards(contract)) add(cardState.get(c.id));
		for (const s of cardState.values()) if (s.nestedParent) add(s);
		for (const state of live) wireOne(doc, bus, state);
		for (const state of live) wireSubs(doc, bus, state);
	}

	function flushBusQueue(doc) {
		for (const q of busQueue.splice(0))
			if (!q.state.destroyed) guarded(doc, q.state.card.id, () => q.fn(ownerFor(q.state)));
	}

	// E-JS-41 at runtime: a publisher=script topic no page script declared by DOMContentLoaded, reported on each card or
	// data source that subscribes to it.
	function checkScriptTopics(doc, bus, contract) {
		const declared = new Set(bus.topics().filter(t => t.declared).map(t => t.topic));
		for (const t of arr(contract.topics)) {
			if (!t || t.publisher !== "script" || declared.has(t.topic)) continue;
			for (const c of arr(contract.cards))
				for (const s of arr(c.subscribes))
					if (s && bus.util.topicMatches(t.topic, s.topic))
						paintCardError(doc, cardState.get(c.id), "E-JS-41", fmt(MSG["E-JS-41"], c.id, s.topic));
			// A data source has no card, so paintCardError banners it (and logs it).
			for (const d of arr(contract.dataSources))
				for (const s of arr(d.subscribes))
					if (s && bus.util.topicMatches(t.topic, s.topic))
						paintCardError(doc, null, "E-JS-41", fmt(MSG["E-JS-41-source"], d.id, s.topic));
		}
	}

	function pageBase(doc) {
		return doc.baseURI || (window.location.href) || (window.location.origin + (window.location.pathname || "/"));
	}

	function shellNonce(doc) {
		for (const s of doc.querySelectorAll("script[src]")) {
			const src = s.getAttribute("src") || "";
			if (src.indexOf("juneau-console") >= 0) return s.getAttribute("nonce");
		}
		return null;
	}

	// Same-origin page scripts named by contract.scripts, appended one after the other (each waits for the previous
	// one's load), skipping any already on the page.  Resolves when all are present; a failure is painted as E-JS-124 (not thrown), and the sweep and bus phase still run.
	function loadPageScripts(doc, contract) {
		const base = pageBase(doc);
		const nonce = shellNonce(doc);
		let chain = Promise.resolve();
		for (const url of arr(contract.scripts)) {
			chain = chain.then(() => new Promise((resolve, reject) => {
				if (!isSafeFetchUrl(url)) return reject(new Error("not same-origin"));
				const absUrl = new URL(url, base);
				if (absUrl.origin !== window.location.origin) return reject(new Error("not same-origin"));
				const abs = absUrl.href;
				// A malformed src on an unrelated script is simply not a match.
				const have = Array.from(doc.querySelectorAll("script[src]")).some(s => {
					try { return new URL(s.getAttribute("src"), base).href === abs; } catch (e) { return false; }
				});
				if (have) return resolve();
				const sc = doc.createElement("script");
				sc.setAttribute("src", url);
				if (nonce) sc.setAttribute("nonce", nonce);
				sc.addEventListener("load", () => resolve());
				sc.addEventListener("error", () => reject(new Error("load error")));
				(doc.head || doc.body).appendChild(sc);
			})).catch(e => { failCode("E-JS-124", url, e && e.message); });   // painted, not thrown: the sweep and bus phase still run
		}
		return chain;
	}

	// Hands the built tree to the model so handler references resolve; a no-op without juneau-model.js.
	function resolveModelHandlers(doc, contract) {
		if (!modelNeeded) return;
		const model = window.JuneauViews && window.JuneauViews.model;
		// The shell mounts before juneau-model.js has run on a served page, so the tree is built here, once the model exists.
		if (model && lateAttach && typeof model.attachContract === "function") {
			const a = lateAttach;
			lateAttach = null;
			model.attachContract(a.contract, a.cardState, a.root);
			for (const [id, ok] of lateSettled) if (typeof model.cardSettled === "function") model.cardSettled(id, ok);
			lateSettled.clear();
		}
		if (model && typeof model.resolveHandlers === "function") model.resolveHandlers(doc, contract);
		else if (lateAttach) {
			const usesBlocks = hasModelBlock(lateAttach.contract);
			lateAttach = null;
			lateSettled.clear();
			if (usesBlocks) fail(doc, "E-JS-125");   // model blocks and handler subscriptions would otherwise be dropped silently
		}
	}

	// Calls a JuneauViews.model entry point when juneau-model.js is loaded; a page without it works unchanged.
	// The model is consulted only for a contract that uses it (a model block, scripts, inline opt-in or pre-built
	// handles), so a page without the views toolkit never touches window.JuneauViews on this path.
	let modelNeeded = false;
	let lateAttach = null;               // {contract, cardState, root} when the model was not loaded at mount time
	const lateSettled = new Map();       // card id -> mounted?, settled before the late attach
	function contractUsesModel(contract, opts) {
		if (opts && opts.instances) return true;
		if (!contract || typeof contract !== "object") return false;
		return contract.modelVersion !== undefined || contract.allowInlineHandlers === true
			|| (Array.isArray(contract.scripts) && contract.scripts.length > 0) || hasModelBlock(contract);
	}
	function modelCall(name, ...args) {
		if (!modelNeeded) return undefined;
		const model = window.JuneauViews && window.JuneauViews.model;
		if (model && typeof model[name] === "function") return model[name](...args);
		return undefined;
	}

	function runPagePhase(doc, contract) {
		for (const [type, list] of pendingByType) {
			if (!handlers.has(type)) {
				for (const pending of list) {
					if (type === "datatables") fail(doc, "E-JS-10", pending.card.id);
					else fail(doc, "E-JS-4", pending.card.id, type, Array.from(handlers.keys()).join(", "));
					dispatchCardEvent(pending.host, "juneau:card-failed", { id: pending.card.id, type: type, code: type === "datatables" ? "E-JS-10" : "E-JS-4", error: MSG[type === "datatables" ? "E-JS-10" : "E-JS-4"] });
				}
				pendingByType.delete(type);
			}
		}
		resolveModelHandlers(doc, contract);
		runBusPhase(doc, contract);
	}

	// After the pending sweep, so card:<id> starts from each card's settled phase.  The bus is read
	// here and nowhere earlier: on a <@console> page this script loads before juneau-bus.js and auto-mounts
	// synchronously, so JuneauViews.bus does not exist yet while mount() runs.
	function runBusPhase(doc, contract) {
		const bus = window.JuneauViews && window.JuneauViews.bus;
		if (!bus) {
			busState = "absent";
			if (wiresTopics(contract) || busQueue.length) fail(doc, "E-JS-46");
			return;
		}
		startBus(doc, bus, contract);
		paintWiringProblems(doc, bus.wiring.validate(withNestedCards(contract), cardTypeTable()));
		// ---- bus: bridges attach here ----
		// Server bridges: one stock source per contract bridges[] entry.  attachBridges detaches them all on
		// pagehide; a bad entry is E-JS-52 on the page banner, through the error painter registered above.
		if (Array.isArray(contract.bridges) && contract.bridges.length) bus.wiring.attachBridges(contract);
		// Data sources boot after the bridges are attached and before the cards are wired.
		if (arr(contract.dataSources).length) bootDataSources(doc, contract);
		wireCards(doc, bus, contract);
		flushBusQueue(doc);
		checkScriptTopics(doc, bus, contract);
	}

	// True when the contract (or any card, table, ribbon item, detail or tab in it) carries a `model` block or a
	// handler subscription, so it needs a supported modelVersion.
	function hasModelBlock(v) {
		if (Array.isArray(v)) return v.some(hasModelBlock);
		if (!v || typeof v !== "object") return false;
		if (Object.hasOwn(v, "model") && v.model && typeof v.model === "object") return true;
		if (Array.isArray(v.subscribes) && v.subscribes.some(s => s && typeof s === "object" && s.handler != null)) return true;
		for (const k of ["cards", "table", "ribbon", "detail", "tabs"])
			if (hasModelBlock(v[k])) return true;
		return false;
	}

	function modelVersionOk(doc, contract) {
		if (contract.modelVersion === undefined && !hasModelBlock(contract)) return;
		if (!SUPPORTED_MODEL_VERSIONS.includes(contract.modelVersion))
			fail(doc, "E-JS-120", contract.modelVersion === undefined ? "(missing)" : String(contract.modelVersion), SUPPORTED_MODEL_VERSIONS.join(", "));
	}

	function mount(contract, opts) {
		const doc = (opts && opts.document) || window.document;
		const root = (opts && opts.root) || doc.body;
		if (mountedRoots.has(root)) fail(doc, "E-JS-11");
		mountedRoots.add(root);
		modelNeeded = contractUsesModel(contract, opts);
		modelCall("mountStarting");
		lateAttach = null;
		lateSettled.clear();

		if (!contract || typeof contract !== "object") fail(doc, "E-JS-1", "not an object");
		// Diagnostic only: a leftover pre-rename 'version' key is named in the message but never read for behavior.
		if (contract.contractVersion === undefined && contract.version !== undefined)
			fail(doc, "E-JS-2-renamed");
		if (!SUPPORTED_CONTRACT_VERSIONS.includes(contract.contractVersion))
			fail(doc, "E-JS-2", contract.contractVersion, SUPPORTED_CONTRACT_VERSIONS.join(", "));
		modelVersionOk(doc, contract);

		const tpl = indexTemplates(doc, root);
		checkIds(doc, contract);
		let active = contract.activeNav || [];
		let source = active.length ? "contract" : "none";
		if (active.length) {
			const failedAt = walkPath(contract.nav, active);
			if (failedAt != null) fail(doc, "E-JS-5", active.join("/"), failedAt);
		}
		checkRefs(doc, contract, tpl);
		if (!active.length) {
			const m = prefixMatch(contract.nav, window.location);
			if (m) {
				active = m;
				source = "prefix";
			}
		}

		const anchor = root.querySelector("#juneau-page");
		const before = anchor && anchor.parentNode === root ? anchor : root.firstChild;
		const insert = node => { if (node) root.insertBefore(node, before); };

		const header = renderHeader(doc, contract, tpl);
		const nav = renderNav(doc, contract, active);
		// The banner slot sits between the header and the nav (inside .jc-chrome when chrome is on), the
		// position the pre-main region held before the shell drew the chrome.
		const hs = (contract.header && contract.header.slots) || {};
		const banner = hs.banner ? clone(doc, tpl.bySlot.get(hs.banner)) : null;
		if (contract.header && contract.header.chrome) {
			const chrome = el(doc, "div", "jc-chrome");
			if (header) chrome.appendChild(header);
			if (banner) chrome.appendChild(banner);
			if (nav) chrome.appendChild(nav);
			insert(chrome);
		} else {
			insert(header);
			insert(banner);
			insert(nav);
		}
		const main = el(doc, "main", "jc-main");
		insert(main);
		insert(renderFooter(doc, contract, tpl));

		const result = { activeNav: active.slice(), activeNavSource: source, cards: {} };
		const frozenCards = new Map();
		const templateFn = id => {
			const t = tpl.byCard.get(id);
			if (!t) throw new Error("no <template data-card=\"" + id + "\">");
			return clone(doc, t);
		};
		const facts = contract.facts && typeof contract.facts === "object" ? contract.facts : {};
		for (const card of contract.cards || []) {
			if (!cardVisible(card, facts)) continue;   // hidden by its visibleWhen rule: never mounted, never fetched
			frozenCards.set(card.id, Object.freeze(Object.assign({}, card)));
			const bare = card.type === "html" && card.bare === true;
			// Any other type with bare keeps its host element but drops the card chrome and title.
			const chromeless = card.type !== "html" && card.bare === true;
			let host;
			if (bare) {
				host = doc.createDocumentFragment();
			} else {
				host = el(doc, "div", chromeless ? "jc-card-bare" : "jc-card");
				host.id = card.id;
				// Adopter classes follow the built-in one; only well-formed tokens are applied.
				if (typeof card.class === "string")
					for (const t of card.class.split(/\s+/))
						if (/^[A-Za-z_-][A-Za-z0-9_-]*$/.test(t)) host.classList.add(t);
				if (card.title && !chromeless) {
					const t = el(doc, "h2", "jc-card-title");
					t.textContent = card.title;
					host.appendChild(t);
				}
			}
			const state = {
				card: card, el: host, type: card.type, handler: null, ctx: null,
				controller: new AbortController(), inflight: null,
				intervals: new Set(), destroyCallbacks: [],
				destroyed: false, refreshing: null, refreshQueued: false,
				origCard: card, phase: "pending", error: null, bus: null, wired: false, subsWired: false, rendered: false,
				nestedIds: [], nestedParent: null,
				params: {}, paramsKey: null, renderOffs: [], anchor: null,
				instance: (opts && opts.instances && Object.hasOwn(opts.instances, card.id) && opts.instances[card.id]) || null
			};
			if (bare) {
				state.anchor = { start: doc.createComment("juneau-card " + card.id), end: doc.createComment("/juneau-card " + card.id) };
				host.appendChild(state.anchor.start);
				bindBare(state, host);
			}
			state.ctx = buildCtx(doc, state, templateFn);
			cardState.set(card.id, state);
			const handler = handlers.get(card.type);
			if (!handler) {
				if (!bare) host.setAttribute("data-juneau-card-pending", "");
				// Appended, not paintLoading(host): that clears the host and would drop the card title.
				const loading = el(doc, "div", "jc-card-loading");
				loading.setAttribute("role", "status");
				loading.textContent = loadingText();
				host.appendChild(loading);
				const list = pendingByType.get(card.type) || [];
				list.push({ card: card, host: host, state: state });
				if (bare) host.appendChild(state.anchor.end);
				pendingByType.set(card.type, list);
				result.cards[card.id] = bare ? host.firstElementChild || null : host;
				main.appendChild(host);
				continue;
			}
			state.handler = handler;
			renderCard(doc, card, host, state, handler, bare);
			if (bare) host.appendChild(state.anchor.end);
			result.cards[card.id] = bare ? host.firstElementChild || null : host;
			main.appendChild(host);
		}

		// Page scripts first (they may register card types and handlers), then the unknown-type sweep, then handler
		// resolution, then the bus phase.  Without scripts the whole sequence stays synchronous.
		onReady(doc, function () {
			if (!arr(contract.scripts).length) return runPagePhase(doc, contract);
			loadPageScripts(doc, contract).then(() => runPagePhase(doc, contract)).catch(e => {
				// A fatal failure already painted its banner; anything else is logged and stops the page phase.
				if (!(e instanceof JuneauConsoleError)) console.error("[juneau-console] " + (e && e.message));
			});
		});

		if (modelNeeded && modelCall("attachContract", contract, cardState, root) === undefined) lateAttach = { contract: contract, cardState: cardState, root: root };

		for (const t of tpl.byCard.values()) t.parentNode && t.parentNode.removeChild(t);
		for (const t of tpl.bySlot.values()) t.parentNode && t.parentNode.removeChild(t);

		mounted = { contract: deepFreeze(contract), cards: frozenCards };
		const ev = new CustomEvent("juneau:console-mounted", { detail: result });
		doc.dispatchEvent(ev);
		onReady(doc, function () { chrome.initAll(); });
		return result;
	}

	function deepFreeze(o) {
		if (o && typeof o === "object" && !Object.isFrozen(o)) {
			Object.freeze(o);
			for (const k of Object.keys(o)) deepFreeze(o[k]);
		}
		return o;
	}

	function dispatchCardEvent(host, type, detail) {
		const state = cardState.get(detail.id);
		// A throwing phase publish is reported, never allowed to skip the DOM event below.
		if (state && !state.destroyed) {
			guarded(window.document, detail.id, () => {
				if (type === "juneau:card-mounted") setPhase(state, "mounted");
				else setPhase(state, "failed", { code: detail.code || "E-JS-8", message: String(detail.error) });
			});
		}
		if (lateAttach) lateSettled.set(detail.id, type === "juneau:card-mounted");
		else modelCall("cardSettled", detail.id, type === "juneau:card-mounted");
		// A bare html card's host is a DocumentFragment, which cannot dispatch; its event goes to the document.
		const target = host && typeof host.dispatchEvent === "function" ? host : window.document;
		target.dispatchEvent(new CustomEvent(type, { detail: detail, bubbles: true }));
	}

	// A handler that already painted and logged a card-level error rejects with err.cardReported = true: the card
	// still fails (juneau:card-failed), but the page banner does not repeat it as E-JS-8.
	function handlerFailed(doc, card, host, e) {
		if (!(e && e.cardReported === true)) fail(doc, "E-JS-8", card.id, card.type, e && e.message);
		dispatchCardEvent(host, "juneau:card-failed", { id: card.id, type: card.type, error: e && e.message });
	}

	function renderCard(doc, card, host, state, handler, bare) {
		if (host.hasAttribute && host.hasAttribute("data-juneau-card-pending")) {
			host.removeAttribute("data-juneau-card-pending");
			for (const c of Array.from(host.childNodes)) if (c.className === "jc-card-loading") host.removeChild(c);
		}
		// A bare card never paints the awaiting state at mount: it renders at once, and the first params change replaces it.
		if (!bare && awaitingParams(state)) {
			state.paramsKey = urlKey(state.card);
			paintAwaiting(doc, state);
			return;
		}
		state.rendered = true;
		const seq = state.renderSeq = (state.renderSeq || 0) + 1;    // unrender bumps it: a settle from an older render is stale
		let settled;
		try {
			settled = Promise.resolve(callRender(state, card, host, handler));
		} catch (e) {
			handlerFailed(doc, card, host, e);
			return;
		}
		settled.then(function () {
			if (state.renderSeq !== seq) return;
			dispatchCardEvent(host, "juneau:card-mounted", { id: card.id, type: card.type, el: host });
		}, function (e) {
			if (state.renderSeq !== seq) return;
			handlerFailed(doc, card, host, e);
		});
	}

	// The card's instance (class-form registrations), created once per card: it gets the card's context, element and
	// frozen spec.  render() and the lifecycle calls refresh el/spec before each call.
	function ensureInstance(state) {
		if (!state.instance) {
			state.instance = new state.handler.cls();
			modelCall("adoptCard", state.card.id, state.instance);
		}
		state.instance._ctx = state.ctx;
		state.instance._ownerFor = () => ownerFor(state);   // a model handle reuses the card's own bus owner
		state.instance.el = state.el;
		state.instance.spec = frozenSpec(state.card);
		return state.instance;
	}

	function frozenSpec(card) {
		return Object.isFrozen(card) ? card : deepFreeze(Object.assign({}, card));
	}

	function callRender(state, card, host, handler) {
		const inst = ensureInstance(state);
		inst.el = host;
		inst.spec = frozenSpec(card);
		return inst.render();
	}

	function callRefresh(state) {
		return ensureInstance(state).refresh();
	}

	function callDestroy(state) {
		if (state.instance) return state.instance.destroy();
	}

	// The default refresh of a class card: undo the render and run it again.
	function rerender(doc, state) {
		unrender(doc, state);
		if (!state.anchor) return renderCard(doc, state.card, state.el, state, state.handler, false);
		renderCard(doc, state.card, bindBare(state, doc.createDocumentFragment()), state, state.handler, true);
	}

	// Every lateBase class that registered, as [type, Class]: those still on the plain shell Card are moved onto the
	// model Card when it loads.
	const lateBuiltins = [];

	function classHandler(type, Class) {
		const doc = window.document;
		const roles = Class.roles && typeof Class.roles === "object" ? Class.roles : {};
		const ops = Class.ops && typeof Class.ops === "object" ? Class.ops : {};
		for (const map of [roles, ops])
			for (const key of Object.keys(map))
				if (typeof Class.prototype[map[key]] !== "function")
					fail(doc, "E-JS-21-method", type, key, map[key]);
		const hasImplicit = typeof Class.implicitTopics === "function";
		return {
			cls: Class,
			roles: roles,
			ops: ops,
			publishes: [],
			hasImplicit: hasImplicit,
			defaultRefresh: Class.prototype.refresh === ShellCard.prototype.refresh,
			implicit: card => hasImplicit ? arr(Class.implicitTopics(card)) : []
		};
	}

	/**
	 * Normalizes a card-type registration: a class extending the Card base.  A class may declare its page-bus surface
	 * through static members:
	 *   static roles         {as: "methodName"}   the custom `as` values its cards accept in `subscribes`; the method gets (payload, meta)
	 *   static ops           {op: "methodName"}   the cmd:<id> ops it handles; the method gets the whole cmd; 'refresh' is always the shell's
	 *   static implicitTopics(spec) -> [topic]    topics the card publishes without listing them
	 *
	 * @example
	 * class GaugeCard extends JuneauConsole.Card {
	 *   static roles = { highlight: "highlight" };
	 *   static ops = { reset: "reset" };
	 *   render() {
	 *     return this.fetchJson(this.spec.src).then(v => { this.el.textContent = String(v.value); });
	 *   }
	 *   highlight(payload, meta) { this.el.classList.toggle("jc-hot", !!(payload && payload.hot)); }
	 *   reset(cmd) { return this.refresh(); }
	 * }
	 * JuneauConsole.registerCard("gauge", GaugeCard);
	 */
	function normalizeHandler(type, handler) {
		const doc = window.document;
		if (typeof type !== "string" || !TYPE_RE.test(type)) fail(doc, "E-JS-20", type);
		// A built-in card script that loaded before the shell had no Card base to extend: it flags its class, and the
		// base is put under it here (the model Card when the model is loaded, else the shell's own).
		if (typeof handler === "function" && handler.lateBase === true) lateBuiltins.push([type, handler]);
		if (typeof handler === "function" && handler.lateBase === true && !(handler.prototype instanceof ShellCard)) {
			const M = window.JuneauViews && window.JuneauViews.model && window.JuneauViews.model.Card;
			const Base = M && M.prototype instanceof ShellCard ? M : ShellCard;
			Object.setPrototypeOf(handler, Base);
			Object.setPrototypeOf(handler.prototype, Base.prototype);
		}
		if (typeof handler === "function" && handler.prototype instanceof ShellCard) return classHandler(type, handler);
		fail(doc, "E-JS-21", type);
	}

	// Installs a built-in class card without the duplicate check.
	function installBuiltin(type, Class) {
		handlers.set(type, classHandler(type, Class));
	}

	function registerCard(type, handler) {
		const doc = window.document;
		const normalized = normalizeHandler(type, handler);
		if (handlers.has(type)) fail(doc, "E-JS-12", type);
		handlers.set(type, normalized);
		const list = pendingByType.get(type);
		if (list && list.length) {
			pendingByType.delete(type);
			for (const pending of list) {
				pending.state.handler = normalized;
				renderCard(doc, pending.card, pending.host, pending.state, normalized, false);
			}
		}
	}

	function register(entry) {
		const doc = window.document;
		if (!Array.isArray(entry) || entry.length !== 2) fail(doc, "E-JS-23", JSON.stringify(entry));
		registerCard(entry[0], entry[1]);
	}

	function drainCardQueue() {
		const existing = Array.isArray(window.JuneauConsoleCards) ? window.JuneauConsoleCards.slice() : [];
		for (const entry of existing) register(entry);
		window.JuneauConsoleCards = { push: function (entry) { register(entry); } };
	}

	function refreshCard(id) {
		const state = cardState.get(id);
		if (!state || state.destroyed) throw new JuneauConsoleError("E-JS-22", fmt(MSG["E-JS-22"], id));
		if (awaitingParams(state)) return Promise.resolve();    // nothing is rendered yet; the params render comes first
		if (state.refreshing) {
			state.refreshQueued = true;
			return state.refreshing;
		}
		state.refreshing = runRefresh(state).then(function () {
			const again = state.refreshQueued;
			state.refreshing = null;
			state.refreshQueued = false;
			if (again) return refreshCard(id);
		});
		return state.refreshing;
	}

	function runRefresh(state) {
		const doc = window.document;
		if (state.handler.defaultRefresh) {
			rerender(doc, state);
			return Promise.resolve();
		}
		let settled;
		try {
			settled = Promise.resolve(callRefresh(state));
		} catch (e) {
			handlerFailed(doc, state.card, state.el, e);
			return Promise.resolve();
		}
		return settled.then(function () {
			dispatchCardEvent(state.el, "juneau:card-mounted", { id: state.card.id, type: state.card.type, el: state.el });
		}, function (e) {
			handlerFailed(doc, state.card, state.el, e);
		});
	}

	function destroyCard(id) {
		const state = cardState.get(id);
		if (!state || state.destroyed) throw new JuneauConsoleError("E-JS-22", fmt(MSG["E-JS-22"], id));
		state.destroyed = true;
		for (const cid of state.nestedIds.slice()) {
			const child = cardState.get(cid);
			if (child && !child.destroyed) destroyCard(cid);
		}
		for (const h of Array.from(state.intervals)) h.stop();
		if (state.inflight) state.inflight.abort();
		state.controller.abort();
		try {
			if (state.rendered) {
				settle(window.document, state, () => callDestroy(state));
			}
		} finally {
			try {
				for (const cb of state.destroyCallbacks) cb();
			} finally {
				unwireCard(state);
				if (state.nestedParent) releaseNested(state);
			}
		}
	}

	// A destroyed nested card leaves the registry (its id is free again), its parent's list and its parent handle.
	function releaseNested(state) {
		const id = state.card.id;
		if (cardState.get(id) === state) cardState.delete(id);
		const parent = cardState.get(state.nestedParent);
		if (parent) parent.nestedIds = parent.nestedIds.filter(x => x !== id);
		const inst = state.instance;
		if (inst && inst._parent) {
			inst._parent._children = inst._parent._children.filter(c => c !== inst);
			inst._parent = null;
		}
	}

	// Mounts `card` inside the card `parentInst`: the same state, context, render and bus wiring as a top-level card,
	// hosted in `hostEl`, aborted and destroyed with its parent.
	function mountNestedCard(parentInst, card, hostEl, opts) {
		const doc = window.document;
		if (!card || typeof card.id !== "string" || card.id === "" || typeof card.type !== "string")
			throw new TypeError("renderNested: a card needs a string id and a string type");
		if (card.type === "switcher") fail(doc, "E-JS-126", card.id);
		const live = cardState.get(card.id);
		if (live && !live.destroyed) fail(doc, "E-JS-127", card.id);
		const pstate = parentInst && parentInst.spec ? cardState.get(parentInst.spec.id) : null;
		if (!pstate || pstate.destroyed) throw new JuneauConsoleError("E-JS-22", fmt(MSG["E-JS-22"], parentInst && parentInst.spec && parentInst.spec.id));
		const handler = handlers.get(card.type);
		if (!handler) {
			fail(doc, "E-JS-4", card.id, card.type, Array.from(handlers.keys()).join(", "));
			return null;
		}
		const host = el(doc, "div", "jc-card");
		host.id = card.id;
		if (pstate.type === "switcher") host.setAttribute("data-juneau-in-switcher", "");
		if (typeof card.class === "string")
			for (const t of card.class.split(/\s+/))
				if (/^[A-Za-z_-][A-Za-z0-9_-]*$/.test(t)) host.classList.add(t);
		if (card.title) {
			const t = el(doc, "h2", "jc-card-title");
			t.textContent = card.title;
			host.appendChild(t);
		}
		const state = {
			card: card, el: host, type: card.type, handler: handler, ctx: null,
			controller: new AbortController(), inflight: null,
			intervals: new Set(), destroyCallbacks: [],
			destroyed: false, refreshing: null, refreshQueued: false,
			origCard: card, phase: "pending", error: null, bus: null, wired: false, subsWired: false, rendered: false,
			nestedIds: [], nestedParent: pstate.card.id,
			params: {}, paramsKey: null, renderOffs: [], anchor: null, instance: null
		};
		state.ctx = buildCtx(doc, state, () => { throw new Error("a nested card cannot use a page template"); });
		cardState.set(card.id, state);
		pstate.nestedIds.push(card.id);
		pstate.controller.signal.addEventListener("abort", () => state.controller.abort(), { once: true });
		hostEl.appendChild(host);
		const inst = ensureInstance(state);
		if (opts.parent && typeof opts.parent._addChecked === "function") {
			try {
				opts.parent._addChecked(inst);
			} catch (e) {
				destroyCard(card.id);
				throw e;
			}
		}
		renderCard(doc, card, host, state, handler, false);
		const bus = window.JuneauViews && window.JuneauViews.bus;
		if (busState === "started" && bus) {
			const declared = new Set(bus.topics().filter(t => t.declared).map(t => t.topic));
			for (const p of arr(card.publishes))
				if (p && !declared.has(p.topic)) guarded(doc, card.id, () => bus.declare(p.topic, { retain: p.retain, by: card.id }));
			wireOne(doc, bus, state);
			wireSubs(doc, bus, state);
		}
		return inst;
	}

	function cardApi(id) {
		const state = cardState.get(id);
		if (!state || state.destroyed) throw new JuneauConsoleError("E-JS-22", fmt(MSG["E-JS-22"], id));
		return state.instance || null;
	}

	// The registered class of a card type, or undefined (unknown type, or a type still in the legacy form).
	function cardClass(type) {
		const h = handlers.get(type);
		return h && h.cls ? h.cls : undefined;
	}

	function cardTypes() {
		return Array.from(handlers.keys()).sort();
	}

	// ---- chrome section: absorbed from the retired standalone chrome script ----

	// Contract-version handshakes: each MUST equal its server constant (AppHeaderDef.CONTRACT_VERSION /
	// BarSlot.CONTRACT_VERSION), surfaced as ViewsMixin.HEADER_CONTRACT_VERSION / ViewsMixin.BAR_CONTRACT_VERSION.
	// Two distinct constants: a bar-envelope revision must never force a header-sidecar bump, or vice-versa.
	const JUNEAU_HEADER_CONTRACT_VERSION = "1";
	const JUNEAU_BAR_CONTRACT_VERSION = "1";

	// DOM attribute names - MUST equal the attribute names used by juneau-views.js.
	const HEADER_MARKER = "data-juneau-app-header";
	const BAR_SLOT_MARKER = "data-juneau-bar-slot";
	const ACTION_MARKER = "data-juneau-header-action";
	const BEHAVIOR_ATTR = "data-juneau-behavior";
	const SAFE_ATTR = "data-juneau-safe";
	const ICON_ATTR = "data-juneau-icon";
	const BADGE_ATTR = "data-juneau-badge";
	const BADGE_MAX_ATTR = "data-juneau-badge-max";
	const AVATAR_MARKER = "data-juneau-avatar";
	const REFRESH_ATTR = "data-juneau-refresh";
	// A menu trigger's aria-controls points at its .jc-menu list; a marker records that a trigger is already wired.
	const MENU_CLASS = "jc-menu";
	const MENU_ITEM_CLASS = "jc-menu-item";
	const MENU_WIRED_ATTR = "data-juneau-menu-wired";
	const MENU_ITEMS_WIRED_ATTR = "data-juneau-menu-items-wired";
	// The ONE marker wireSafeActions and initAll share, so re-running initAll (the enhance-on-insert path a cloned
	// row-detail bar slot needs) can never bind a second click handler onto an already-wired SAFE action.  The avatar
	// image fallback carries the same guard for the same reason.
	const SAFE_WIRED_ATTR = "data-juneau-safe-wired";
	const AVATAR_WIRED_ATTR = "data-juneau-avatar-wired";
	const HEADER_SIDECAR_PREFIX = "juneau-header:";
	const BAR_SIDECAR_PREFIX = "juneau-bar:";

	// The CustomEvent a SAFE control dispatches for the host to act on (no built-in navigation, no new token type).
	const SAFE_EVENT = "juneau:chrome-safe";

	// SAFE host-dispatch token format - MUST equal the server SAFE_TOKEN pattern (HeaderAction / MenuItem):
	// a lowercase letter then up to 63 more lowercase-alnum-or-hyphen chars.  Defense-in-depth re-check.
	const SAFE_TOKEN_RE = /^[a-z][a-z0-9-]{0,63}$/;

	// ==================================================================================================================
	// PURE LOGIC LAYER  (no DOM)
	// ==================================================================================================================

	/**
	 * Client-side endpoint re-check before any demand-refresh fetch: same-origin AND non-templated - rejects an
	 * absolute URL ("scheme://"), a protocol-relative "//host", any "scheme:" prefix, a ".." path segment, and any
	 * "{...}" template placeholder.  Matches the Java same-origin rule the chrome beans validate() with; a chrome
	 * region is never row-scoped, so a "{id}" template is meaningless here and is rejected.
	 */
	function isSafeChromeEndpoint(path) {
		if (typeof path !== "string" || path.length === 0 || hasUnsafeUrlChars(path)) return false;
		if (path.indexOf("{") >= 0) return false;                 // no template placeholder
		if (path.indexOf("://") >= 0) return false;               // absolute URL
		if (path.startsWith("//")) return false;                  // protocol-relative
		const colon = path.indexOf(":");
		const slash = path.indexOf("/");
		if (colon >= 0 && (slash < 0 || colon < slash)) return false;   // "scheme:" before any slash (javascript:, servlet:)
		if (path === ".." || path.indexOf("../") >= 0 || path.indexOf("/..") >= 0) return false;
		return true;
	}

	/** True when a SAFE host-dispatch token is format-valid (mirrors the server SAFE_TOKEN pattern). */
	function isSafeToken(token) {
		return typeof token === "string" && SAFE_TOKEN_RE.test(token);
	}

	/** Fail-loud handshake predicate: a sidecar/refresh envelope's contractVersion must equal the baked-in expected value. */
	function envelopeContractOk(env, expected) {
		return typeof env === "object" && env?.contractVersion === expected;
	}

	/**
	 * Clamps a fresh count above `max` to "<max>+" (display text), as the views bar-slot painter does
	 * - so a demand-refresh re-paints the same clamped label.  Pure.
	 */
	function clampCount(count, max) {
		if (typeof count !== "number") return "";
		if (typeof max === "number" && count > max) return max + "+";
		return String(count);
	}

	/** Extracts the {namespaced-id -> count} map from a sidecar/refresh envelope; returns {} for a shapeless envelope. */
	function envelopeBadges(env) {
		return typeof env === "object" && env?.badges && typeof env.badges === "object" ? env.badges : {};
	}

	// ==================================================================================================================
	// DOM BINDING LAYER
	// ==================================================================================================================

	/** Resolves an icon glyph from the shared juneau-icons.js registry, or null when the registry/name is absent. */
	function resolveIconMarkup(name) {
		const icons = window.JuneauViews?.icons;
		return icons?.resolveIcon?.(name) ?? null;
	}

	/**
	 * Hydrates every [data-juneau-icon] action's empty .jc-icon span with its trusted first-party registry SVG.  This
	 * is an HTML-insertion sink whose trust basis is code provenance, not content provenance: the markup is
	 * registry-owned (juneau-icons.js), never request/response/app text - a different basis than renderFooter's and
	 * htmlCard's sinks, which trust server-template/config-authored content (also never request data, but
	 * author-supplied rather than code-shipped).
	 */
	function hydrateIcons(root) {
		if (!root || !root.querySelectorAll) return;
		const hosts = root.querySelectorAll("[" + ICON_ATTR + "]");
		for (const host of hosts) {
			const glyph = resolveIconMarkup(host.getAttribute(ICON_ATTR));
			if (!glyph) continue;
			const iconSpan = host.querySelector(".jc-icon");
			if (iconSpan) iconSpan.innerHTML = glyph;             // trusted registry markup only - the icon-registry sink
		}
	}

	/**
	 * Applies a fresh {namespaced-id -> count} map to a region's count badges via textContent only (never innerHTML):
	 * a badge whose id is absent from the map is left untouched, a non-numeric value is skipped, and a numeric value
	 * is re-clamped with the badge's own data-juneau-badge-max so it matches the server label.  Dot badges carry no
	 * count and are never in the map, so they are never rewritten.
	 */
	function applyCounts(root, counts) {
		if (!root || !root.querySelectorAll || !counts || typeof counts !== "object") return;
		const badges = root.querySelectorAll("[" + BADGE_ATTR + "]");
		for (const b of badges) {
			const id = b.getAttribute(BADGE_ATTR);
			if (!Object.hasOwn(counts, id)) continue;
			const raw = counts[id];
			if (typeof raw !== "number") continue;
			const maxAttr = b.getAttribute(BADGE_MAX_ATTR);
			const max = maxAttr != null ? Number.parseInt(maxAttr, 10) : null;
			b.textContent = clampCount(raw, max);                 // textContent only - a fresh count never reaches innerHTML
		}
	}

	/** Reads and JSON-parses a region's data-only sidecar (by "<prefix><id>" element id); returns null when absent/unparseable. */
	function readSidecar(prefix, id) {
		if (!window.document || !window.document.getElementById) return null;
		const el = window.document.getElementById(prefix + id);
		if (!el) return null;
		try {
			return JSON.parse(el.textContent);
		} catch (e) {
			return null;                                          // malformed/absent sidecar JSON - callers treat a null sidecar as "no sidecar"
		}
	}

	/**
	 * Resolves the ONE shared layer stack (window.JuneauViews.init, juneau-views.js) or null when views is not
	 * loaded.  This runtime NEVER defines pushLayer/popLayer of its own: it is strictly a client of
	 * the shared stack, so a chrome menu shares the same z-index / Escape / light-dismiss depth as views dialogs.
	 */
	function viewsLayerStack() {
		const views = window.JuneauViews?.init;
		return typeof views?.pushLayer === "function" && typeof views?.popLayer === "function" ? views : null;
	}

	/**
	 * chrome-local positioner: sets top/left (and shows) an ALREADY-portalled menu node under its trigger.  views'
	 * pushLayer already reparented it to body and set position:fixed; this only computes the cell-anchored offset (with
	 * a light viewport clamp), never re-parents.  positionCellPopover is not exported by views, so chrome carries this
	 * tiny helper rather than reaching into the views internals.
	 */
	function positionMenuUnderTrigger(menu, trigger) {
		if (!menu || !menu.style || !trigger || typeof trigger.getBoundingClientRect !== "function") return;
		const rect = trigger.getBoundingClientRect();
		const vw = (typeof window !== "undefined" && window.innerWidth) ? window.innerWidth : 1024;
		menu.style.display = "block";
		const w = menu.offsetWidth || 0;
		let left = rect.left;
		const top = rect.bottom + 4;
		if (left + w > vw - 4) left = Math.max(4, vw - w - 4);
		if (left < 4) left = 4;
		menu.style.left = left + "px";
		menu.style.top = top + "px";
	}

	/** Resolves a trigger's aria-controls'd .jc-menu list node (compared by id via getElementById, never interpolated). */
	function menuForTrigger(trigger) {
		const id = trigger?.getAttribute ? trigger.getAttribute("aria-controls") : null;
		if (!id || typeof document === "undefined" || typeof document.getElementById !== "function") return null;
		const el = document.getElementById(id);
		return el?.classList && Array.prototype.indexOf.call(el.classList, MENU_CLASS) >= 0 ? el : null;
	}

	// Single-open tracking: chrome menus are one-at-a-time (a new open closes any other), matching the row-action menus.
	let openMenuRec = null;

	/**
	 * Wires SAFE .jc-menu-item buttons in a list to dispatch the SAME host CustomEvent a top-level SAFE action uses
	 * (from the owning TRIGGER, which stays in the header, so the event bubbles through the header even though the list
	 * is portalled to body), then close the menu.  A format-invalid token is refused loud (hand-edited attribute only).
	 * LINK items are plain same-origin anchors (native navigation) - closing the menu on their click keeps no orphan
	 * open if navigation is intercepted.  Dividers are inert.  Idempotent per list.
	 */
	function wireMenuItems(menu, trigger, root) {
		if (!menu || !menu.querySelectorAll || menu.getAttribute(MENU_ITEMS_WIRED_ATTR) === "1") return;
		menu.setAttribute(MENU_ITEMS_WIRED_ATTR, "1");
		const safeItems = menu.querySelectorAll("." + MENU_ITEM_CLASS + "[" + SAFE_ATTR + "]");
		for (const item of safeItems) {
			const token = item.getAttribute(SAFE_ATTR);
			if (!isSafeToken(token)) {
				window.console?.error?.(
					"juneau-console.js: refusing to wire SAFE menu item with malformed token '" + token + "'.");
				continue;
			}
			if (!item.addEventListener) continue;
			item.addEventListener("click", function (ev) {
				ev?.preventDefault?.();
				dispatchSafe(trigger, token, root);
				closeMenu();
			});
		}
		const links = menu.querySelectorAll("a." + MENU_ITEM_CLASS);
		for (const link of links)
			if (link.addEventListener) link.addEventListener("click", function () { closeMenu(); });
	}

	/** Opens a trigger's menu on the shared views stack (no stack / no list -> inert, never a fake disclosure). */
	function openMenu(trigger, root) {
		const views = viewsLayerStack();
		const menu = menuForTrigger(trigger);
		if (!views || !menu) return;
		wireMenuItems(menu, trigger, root);
		views.pushLayer(menu, {
			kind: "menu", portal: true, lightDismiss: true, trapFocus: false, detachOnPop: false,
			returnFocusTo: trigger,
			onDismiss: function () {
				trigger.setAttribute?.("aria-expanded", "false");
				if (menu.style) menu.style.display = "none";
				if (openMenuRec?.menu === menu) openMenuRec = null;
			}
		});
		positionMenuUnderTrigger(menu, trigger);
		trigger.setAttribute?.("aria-expanded", "true");
		openMenuRec = { trigger: trigger, menu: menu };
	}

	/** Closes the open chrome menu (if any) by popping its layer off the shared views stack; onDismiss resets ARIA. */
	function closeMenu() {
		const views = viewsLayerStack();
		if (views && openMenuRec) views.popLayer(openMenuRec.menu);
	}

	/** Toggles a trigger's menu: a re-click on the open trigger closes it; opening one first closes any other. */
	function toggleMenu(trigger, root) {
		if (openMenuRec?.trigger === trigger) { closeMenu(); return; }
		if (openMenuRec) closeMenu();
		openMenu(trigger, root);
	}

	/**
	 * Wires each enabled Behavior.MENU trigger (header action or avatar chip) to toggle its .jc-menu list on the shared
	 * views layer stack.  Idempotent per trigger.  A trigger with no resolvable list / no views stack stays inert.
	 */
	function wireMenus(root) {
		if (!root || !root.querySelectorAll) return;
		const triggers = root.querySelectorAll("[" + BEHAVIOR_ATTR + "='menu']");
		for (const trigger of triggers) {
			if (trigger.getAttribute(MENU_WIRED_ATTR) === "1" || !trigger.addEventListener) continue;
			trigger.setAttribute(MENU_WIRED_ATTR, "1");
			(function (t) {
				t.addEventListener("click", function (ev) {
					ev?.preventDefault?.();
					toggleMenu(t, root);
				});
			})(trigger);
		}
	}

	/**
	 * Wires an avatar's image so a broken same-origin image falls back to the hidden initials chip (no dead avatar).
	 * Idempotent per image (AVATAR_WIRED_ATTR), so a re-scan cannot stack error handlers.
	 */
	function wireAvatarFallback(root) {
		if (!root || !root.querySelectorAll) return;
		const avatars = root.querySelectorAll("[" + AVATAR_MARKER + "]");
		for (const avatar of avatars) {
			const img = avatar.querySelector("img.jc-avatar-img");
			if (!img || !img.addEventListener) continue;
			if (img.getAttribute(AVATAR_WIRED_ATTR) === "1") continue;
			img.setAttribute(AVATAR_WIRED_ATTR, "1");
			img.addEventListener("error", function () {
				img.hidden = true;
				const initials = avatar.querySelector(".jc-avatar-initials");
				if (initials) initials.hidden = false;
			});
		}
	}

	/**
	 * Wires each fully-functional SAFE action to dispatch a bubbling CustomEvent the host listens for; the host does
	 * the work (there is no built-in navigation and no new token type).  A format-invalid token is refused loud - it
	 * can only be a hand-edited attribute, since the server already format-validates it.  This selects only top-level
	 * SAFE actions (data-juneau-header-action + behavior=safe); MENU triggers are wired separately by wireMenus, and
	 * SAFE items INSIDE a menu list by wireMenuItems.  LINK actions are plain anchors needing no wiring.
	 *
	 * Idempotent per action, guarded by SAFE_WIRED_ATTR - the marker this function SHARES with initAll.  initAll is
	 * now re-entrant on purpose (a row-detail bar slot cloned from a <template> is only enhanceable after insert), so
	 * without the shared marker a second scan would bind a second handler and one click would fire twice.
	 */
	function wireSafeActions(root) {
		if (!root || !root.querySelectorAll) return;
		const actions = root.querySelectorAll("[" + ACTION_MARKER + "][" + BEHAVIOR_ATTR + "='safe']");
		for (const el of actions) {
			const token = el.getAttribute(SAFE_ATTR);
			if (!isSafeToken(token)) {
				window.console?.error?.(
					"juneau-console.js: refusing to wire SAFE action with malformed token '" + token + "'.");
				continue;
			}
			if (!el.addEventListener) continue;
			if (el.getAttribute(SAFE_WIRED_ATTR) === "1") continue;
			el.setAttribute(SAFE_WIRED_ATTR, "1");
			el.addEventListener("click", function (ev) {
				ev?.preventDefault?.();
				dispatchSafe(el, token, root);
			});
		}
	}

	/** Dispatches the SAFE CustomEvent (bubbling) carrying the token, action id and its region root. */
	function dispatchSafe(el, token, root) {
		if (typeof window.CustomEvent !== "function" || !el.dispatchEvent) return;
		el.dispatchEvent(new window.CustomEvent(SAFE_EVENT, {
			bubbles: true,
			detail: { token: token, actionId: el.getAttribute(ACTION_MARKER), root: root }
		}));
	}

	/**
	 * Demand-refresh (no poller): fetches a region's data-juneau-refresh endpoint once, and on a contract-OK envelope
	 * re-applies its counts.  Returns a Promise<boolean> (false when there is no endpoint, it is unsafe, the fetch
	 * fails, or the handshake fails - a bad envelope never paints stale/foreign data).
	 */
	function refresh(root) {
		if (!root || !root.getAttribute) return Promise.resolve(false);
		const url = root.getAttribute(REFRESH_ATTR);
		if (!url || !isSafeChromeEndpoint(url)) return Promise.resolve(false);
		const expected = root.getAttribute(HEADER_MARKER) != null
			? JUNEAU_HEADER_CONTRACT_VERSION : JUNEAU_BAR_CONTRACT_VERSION;
		return window.fetch(url, { method: "GET", credentials: "same-origin", cache: "no-store" })
			.then(function (r) { return r.json(); })
			.then(function (env) {
				if (!envelopeContractOk(env, expected)) return false;
				applyCounts(root, envelopeBadges(env));
				return true;
			})
			.catch(function () { return false; });
	}

	/** Enhances one app-header: handshake, icon hydration, avatar fallback, SAFE wiring, initial-count apply. */
	function initHeader(header) {
		const id = header.getAttribute(HEADER_MARKER);
		const sidecar = readSidecar(HEADER_SIDECAR_PREFIX, id);
		if (sidecar && !envelopeContractOk(sidecar, JUNEAU_HEADER_CONTRACT_VERSION)) {
			window.console?.error?.(
				"juneau-console.js: app-header contract mismatch (sidecar '" + sidecar.contractVersion
				+ "' != runtime '" + JUNEAU_HEADER_CONTRACT_VERSION + "'); leaving header un-enhanced.");
			return null;
		}
		hydrateIcons(header);
		wireAvatarFallback(header);
		wireSafeActions(header);
		wireMenus(header);
		if (sidecar) applyCounts(header, envelopeBadges(sidecar));
		return { root: header, refresh: function () { return refresh(header); } };
	}

	/** Enhances one bar slot: handshake + initial-count apply (bar widgets carry no icons or controls). */
	function initBarSlot(bar) {
		const id = bar.getAttribute(BAR_SLOT_MARKER);
		const sidecar = readSidecar(BAR_SIDECAR_PREFIX, id);
		if (sidecar && !envelopeContractOk(sidecar, JUNEAU_BAR_CONTRACT_VERSION)) {
			window.console?.error?.(
				"juneau-console.js: bar-slot contract mismatch (sidecar '" + sidecar.contractVersion
				+ "' != runtime '" + JUNEAU_BAR_CONTRACT_VERSION + "'); leaving bar slot un-enhanced.");
			return null;
		}
		if (sidecar) applyCounts(bar, envelopeBadges(sidecar));
		return { root: bar, refresh: function () { return refresh(bar); } };
	}

	/**
	 * DOMContentLoaded entry: enhance every app-header, then every bar slot (a bar id can repeat per sub-tab bar).
	 *
	 * Also the ENHANCE-ON-INSERT entry: the scan is document-wide, so a bar slot cloned from a row-detail
	 * {@code <template>} and inserted after load is picked up by simply calling this again (juneau-views.js does,
	 * once per expanded row).  Re-entrancy is safe because every binding step is marker-guarded - SAFE_WIRED_ATTR for
	 * SAFE actions (shared with wireSafeActions), AVATAR_WIRED_ATTR, MENU_WIRED_ATTR - and the remaining work
	 * (handshake, icon hydration, count apply) is idempotent by construction.  Still no poller: this only ever runs
	 * when something asks it to.
	 */
	function initAll() {
		const out = { headers: [], bars: [] };
		const headers = window.document.querySelectorAll("[" + HEADER_MARKER + "]");
		for (const header of headers) {
			const ctl = initHeader(header);
			if (ctl) out.headers.push(ctl);
		}
		const bars = window.document.querySelectorAll("[" + BAR_SLOT_MARKER + "]");
		for (const bar of bars) {
			const ctl = initBarSlot(bar);
			if (ctl) out.bars.push(ctl);
		}
		return out;
	}

	const chrome = Object.freeze({
		initAll: initAll,
		initBarSlot: initBarSlot,
		initHeader: initHeader,
		refresh: refresh,
		isSafeChromeEndpoint: isSafeChromeEndpoint,
		SAFE_EVENT: SAFE_EVENT,
		readSidecar: readSidecar,
		JUNEAU_BAR_CONTRACT_VERSION: JUNEAU_BAR_CONTRACT_VERSION
	});

	installBuiltin("html", HtmlCard);
	installBuiltin("terminal-view", TerminalViewCard);

	// Re-creates the built-in class cards as subclasses of the model Card (called by juneau-model.js once it
	// has defined that class), so they are model handles too.  Returns the new classes by type.
	function rebindBuiltins(ModelCard) {
		const out = {};
		for (const [type, Old] of [["html", HtmlCard], ["terminal-view", TerminalViewCard]]) {
			const Rebound = class extends ModelCard { render() { return Old.prototype.render.call(this); } };
			installBuiltin(type, Rebound);
			out[type] = Rebound;
		}
		// Every lateBase class still directly on the plain shell Card moves onto the model Card (idempotent).
		for (const [type, Class] of lateBuiltins) {
			if (Class.prototype instanceof ModelCard || Object.getPrototypeOf(Class.prototype) !== ShellCard.prototype) continue;
			Object.setPrototypeOf(Class, ModelCard);
			Object.setPrototypeOf(Class.prototype, ModelCard.prototype);
			if (handlers.get(type) && handlers.get(type).cls === Class) installBuiltin(type, Class);
			out[type] = Class;
		}
		return out;
	}

	window.JuneauConsole = {
		SUPPORTED_CONTRACT_VERSIONS: SUPPORTED_CONTRACT_VERSIONS,
		JuneauConsoleError: JuneauConsoleError,
		mount: mount,
		registerCard: registerCard,
		Card: ShellCard,
		failCode: failCode,
		rebindBuiltins: rebindBuiltins,
		refreshCard: refreshCard,
		destroyCard: destroyCard,
		cardApi: cardApi,
		cardTypes: cardTypes,
		cardClass: cardClass,
		BUS_BANNER_CODES: BUS_BANNER_CODES,
		contract: () => mounted ? mounted.contract : null,
		card: id => mounted ? mounted.cards.get(id) || null : null,
		chrome: chrome,
		// The Auto / Light / Dark color-scheme control, wired, for pages whose header the stock shell does not render
		// (no header, or a replaced one). Append the returned element wherever it belongs.
		schemeControl: buildSchemeControl
	};

	{
		// Wire only where a real document element exists; other hosts (and minimal test stubs) leave the scheme as the head script set it.
		const schemeDoc = window.document;
		const schemeRoot = schemeDoc && schemeDoc.documentElement;
		if (schemeRoot && typeof schemeRoot.hasAttribute === "function" && schemeRoot.hasAttribute("data-jc-scheme")) {
			wireScheme(schemeDoc);
			applyScheme(schemeDoc);
		}
	}

	// Drain after the built-ins and the export: a queued built-in type hits E-JS-12, and queued handlers may use JuneauConsole.
	drainCardQueue();

	// Auto-mount, synchronously.
	const doc = window.document;
	const island = doc && doc.getElementById("juneau-page");
	if (island) {
		let contract;
		try {
			contract = JSON.parse(island.textContent);
		} catch (e) {
			fail(doc, "E-JS-1", e.message);
		}
		mount(contract, { root: island.parentNode, document: doc });
	} else if (doc && doc.querySelector("template[data-card], template[data-slot]")) {
		fail(doc, "E-JS-1", "no #juneau-page island");
	}
	if (!island && doc) onReady(doc, function () { chrome.initAll(); });
})();
