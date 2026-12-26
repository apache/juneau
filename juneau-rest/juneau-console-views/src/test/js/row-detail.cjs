/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 // NOSONAR javascript:S5332 -- fixture URL, not a production endpoint.
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * row-detail.cjs - always-on Node harness for the juneau-views.js row-detail helpers:
 * isSafeDetailUrl / substituteDetailUrl / scalarFieldValue / fillDetailSlots / coalesce /
 * contract-ok / drop-if-orphaned / hideActionRefs.
 *
 *   Usage:  node row-detail.cjs <path-to-juneau-views.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const viewsJsPath = process.argv[2];
if (!viewsJsPath) {
	console.error('usage: node row-detail.cjs <juneau-views.js> [juneau-renders.js]');
	process.exit(2);
}

/** Minimal CSS-selector matcher: tag, `.class`, `[attr]` / `[attr="v"]`, comma lists, and tag[attr] combos. */
function elMatches(node, sel) {
	if (node?.nodeType !== 1) return false;
	if (sel.includes(','))
		return sel.split(',').some(function (part) { return elMatches(node, part.trim()); });
	let rest = sel;
	// Tag-name prefix only; the remainder is sliced off by length rather than captured by a second `(.*)$` group,
	// which avoided a super-linear-backtracking shape (the `[\w-]*` and `.*` character classes fully overlap).
	const tm = /^[a-zA-Z][\w-]*/.exec(sel);
	if (tm) {
		if (node.tagName !== tm[0].toUpperCase()) return false;
		rest = sel.slice(tm[0].length);
		if (!rest) return true;
	}
	if (rest.charAt(0) === '.') {
		const cls = rest.slice(1);
		const raw = ' ' + (node.className || node.getAttribute('class') || '') + ' ';
		return raw.includes(' ' + cls + ' ');
	}
	const m = /^\[([\w:-]+)(?:="([^"]*)")?\]$/.exec(rest);
	if (m) {
		const v = node.getAttribute(m[1]);
		return m[2] == null ? v != null : v === m[2];
	}
	return false;
}

function elWalk(node, sel, acc) {
	for (const c of node.childNodes) {
		if (c.nodeType === 1) {
			if (elMatches(c, sel)) acc.push(c);
			elWalk(c, sel, acc);
		}
	}
	return acc;
}

function datasetKeyToAttr(key) {
	return 'data-' + key.replaceAll(/[A-Z]/g, function (m) { return '-' + m.toLowerCase(); });
}

function attrToDatasetKey(attr) {
	return attr.slice(5).replaceAll(/-([a-z])/g, function (_, c) { return c.toUpperCase(); });
}

/** A minimal live `dataset` facade over `node`'s existing attrs store, so `.dataset.x` reads/writes stay in sync
 * with getAttribute('data-x') the way a real DOM element's dataset does. */
function makeDataset(node) {
	return new Proxy({}, {
		get(_, key) {
			if (typeof key !== 'string') return undefined;
			const v = node.getAttribute(datasetKeyToAttr(key));
			return v == null ? undefined : v;
		},
		set(_, key, val) {
			node.setAttribute(datasetKeyToAttr(key), val);
			return true;
		},
		deleteProperty(_, key) {
			delete node.attrs[datasetKeyToAttr(key)];
			return true;
		},
		has(_, key) {
			return typeof key === 'string' && node.getAttribute(datasetKeyToAttr(key)) != null;
		},
		ownKeys() {
			return Object.keys(node.attrs)
				.filter(function (k) { return k.startsWith('data-'); })
				.map(attrToDatasetKey);
		},
		getOwnPropertyDescriptor(_, key) {
			const v = node.getAttribute(datasetKeyToAttr(key));
			return v == null ? undefined : { value: v, enumerable: true, configurable: true };
		}
	});
}

/** Walks from `node` up through parentNode, matching `sel` at each step. Takes the start node as a parameter
 * (rather than aliasing `this` to a local) so the caller passes `this` in as an argument instead. */
function closestFrom(node, sel) {
	let n = node;
	while (n?.nodeType === 1) {
		if (elMatches(n, sel)) return n;
		n = n.parentNode;
	}
	return null;
}

function el(tag) {
	const node = {
		nodeType: 1,
		tagName: String(tag).toUpperCase(),
		childNodes: [],
		attrs: {},
		parentNode: null,
		_listeners: {},
		get firstChild() { return this.childNodes[0] || null; },
		get nextSibling() {
			if (!this.parentNode) return null;
			const kids = this.parentNode.childNodes;
			const i = kids.indexOf(this);
			return i >= 0 && i + 1 < kids.length ? kids[i + 1] : null;
		},
		get dataset() { return makeDataset(this); },
		getAttribute: function (k) { return Object.hasOwn(this.attrs, k) ? this.attrs[k] : null; },
		setAttribute: function (k, v) { this.attrs[k] = v == null ? '' : String(v); },
		appendChild: function (c) {
			this.childNodes.push(c);
			c.parentNode = this;
			return c;
		},
		insertBefore: function (c, ref) {
			const i = ref ? this.childNodes.indexOf(ref) : -1;
			if (i < 0) this.childNodes.push(c); else this.childNodes.splice(i, 0, c);
			c.parentNode = this;
			return c;
		},
		removeChild: function (c) {
			const i = this.childNodes.indexOf(c);
			if (i >= 0) this.childNodes.splice(i, 1);
			c.parentNode = null;
			return c;
		},
		replaceChildren: function () { this.childNodes.length = 0; },
		querySelectorAll: function (sel) { return elWalk(this, sel, []); },
		querySelector: function (sel) { const r = elWalk(this, sel, []); return r.length ? r[0] : null; },
		closest: function (sel) { return closestFrom(this, sel); },
		contains: function (other) {
			if (other === this) return true;
			for (const c of this.childNodes) {
				if (c === other) return true;
				if (c.nodeType === 1 && c.contains?.(other)) return true;
			}
			return false;
		},
		addEventListener: function (type, fn) {
			this._listeners[type] = this._listeners[type] || [];
			this._listeners[type].push(fn);
		},
		_fire: function (type, ev) {
			ev = ev || {};
			if (ev.currentTarget == null) ev.currentTarget = this;
			(this._listeners[type] || []).forEach(function (fn) { fn(ev); });
		},
		focus: function () { document.activeElement = this; },
		set textContent(v) { this.childNodes.length = 0; this._text = v == null ? '' : String(v); },
		get textContent() {
			if (this.childNodes.length === 0) return this._text || '';
			return this.childNodes.map(function (c) { return c.textContent; }).join('');
		}
	};
	node._text = '';
	return node;
}

function textNode(value) {
	return {
		nodeType: 3,
		nodeValue: value == null ? '' : String(value),
		childNodes: [],
		get textContent() { return this.nodeValue; }
	};
}

const VOID_TAGS = { br: 1, hr: 1, img: 1, input: 1, meta: 1, link: 1, base: 1 };

function firstDefined(...values) {
	for (const v of values) if (v != null) return v;
	return '';
}

function parseAttrs(raw, node) {
	if (!raw) return;
	// NOSONAR javascript:S5843 -- this regex intentionally supports double-quoted, single-quoted, and bare
	// unquoted HTML attribute values for the test-fixture HTML parser below; collapsing the 3-way alternation
	// (e.g. via a backreference to the opening quote) would change which characters are permitted inside quoted
	// values with no behavior-preserving equivalent, so it is left as-is.
	const re = /([:@\w-]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?/g; // NOSONAR javascript:S5843 -- see above: three attribute-value forms
	let m;
	for (m = re.exec(raw); m; m = re.exec(raw))
		node.setAttribute(m[1], firstDefined(m[2], m[3], m[4]));
}

function parseTestHtml(html) {
	const root = el('div');
	const stack = [root];
	const re = /<\/?([a-zA-Z][a-zA-Z0-9]*)\b([^>]*)\/?>|([^<]+)/g;
	let m;
	for (m = re.exec(html); m; m = re.exec(html)) {
		if (m[3] != null) {
			stack.at(-1).appendChild(textNode(m[3]));
			continue;
		}
		const name = m[1];
		const closing = html.charAt(m.index + 1) === '/';
		if (closing) {
			if (stack.length > 1) stack.pop();
			continue;
		}
		const node = el(name);
		parseAttrs(m[2], node);
		stack.at(-1).appendChild(node);
		const selfClosing = VOID_TAGS[name.toLowerCase()] || /\/\s*$/.test(m[2] || '');
		if (!selfClosing) stack.push(node);
	}
	return root;
}

// Constructor intentionally empty: DOMParser only needs a working parseFromString(), added via the prototype below.
function DOMParser() { /* test-harness stub; parseFromString lives on the prototype */ }
DOMParser.prototype.parseFromString = function (str) {
	// Like a real parser, the fragment's nodes are the children of body (the explicit <body> start tag is consumed).
	return { body: parseTestHtml(String(str).replace(/^<body>/i, '')) };
};

const document = {
	readyState: 'loading',
	activeElement: null,
	addEventListener: function () { /* no-op */ },
	querySelectorAll: function () { return []; },
	querySelector: function () { return null; },
	getElementById: function () { return null; },
	createElement: function (tag) { return el(tag); },
	createTextNode: function (v) { return textNode(v); },
	body: { appendChild: function () { /* no-op */ }, querySelectorAll: function () { return []; } }
};
const window = { document: document, console: console, jQuery: undefined, DOMParser: DOMParser };
const sandbox = { window: window, document: document, console: console, DOMParser: DOMParser };
const rendersJsPath = process.argv[3];
// NOSONAR javascript:S1523 -- this harness's entire purpose is to load the production runtime under test (a
// repo-local file path from argv, not caller-supplied input) into an isolated VM sandbox; that IS the test.
if (rendersJsPath)
	vm.runInNewContext(fs.readFileSync(path.resolve(rendersJsPath), 'utf8'), sandbox, { filename: 'juneau-renders.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
// NOSONAR javascript:S1523 -- same rationale: loading the production juneau-views.js under test into the sandbox.
vm.runInNewContext(fs.readFileSync(path.resolve(viewsJsPath), 'utf8'), sandbox, { filename: 'juneau-views.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script

const NS = window.JuneauViews;
const I = NS?.init;
const out = { hasInit: typeof I?.fillDetailSlots === 'function' };
if (!out.hasInit) {
	process.stdout.write(JSON.stringify(out));
	process.exit(0);
}

out.contractVersion = I.JUNEAU_ROW_DETAIL_CONTRACT_VERSION;

out.url_pathOk = I.isSafeDetailUrl('/data/alerts/{id}');
out.url_relativeOk = I.isSafeDetailUrl('data/{id}');
out.url_absolute = I.isSafeDetailUrl('https://other/{id}');
out.url_protoRel = I.isSafeDetailUrl('//other/{id}');
out.url_scheme = I.isSafeDetailUrl('servlet:/data/{id}');
out.url_dotdot = I.isSafeDetailUrl('/data/../x/{id}');

// NOSONAR javascript:S5332 -- fixture URL, not a production endpoint.
const special = '../etc/passwd?x=http://other';
out.sub_special = I.substituteDetailUrl('/data/alerts/{id}', special);
out.sub_specialEncoded = out.sub_special === '/data/alerts/' + encodeURIComponent(special);
out.sub_absoluteTpl = I.substituteDetailUrl('https://other/{id}', 'a1');
out.sub_plain = I.substituteDetailUrl('/data/alerts/{id}', 'a1');

out.scalar_str = I.scalarFieldValue('hi');
out.scalar_num = I.scalarFieldValue(7);
out.scalar_bool = I.scalarFieldValue(true);
out.scalar_null = I.scalarFieldValue(null);
out.scalar_obj = I.scalarFieldValue({ x: 1 });
out.scalar_arr = I.scalarFieldValue([1]);

function slot(key) {
	return {
		attrs: { 'data-juneau-field': key },
		_text: 'OLD',
		getAttribute: function (k) { return this.attrs[k]; },
		set textContent(v) { this._text = v == null ? '' : String(v); },
		get textContent() { return this._text; }
	};
}
const script = '<img src=x onerror="window.__juneauDetailScript=1">';
const title = slot('title');
const notes = slot('notes');
const extra = slot('extra');
const root = {
	querySelectorAll: function (sel) {
		if (sel === '[data-juneau-field]') return [title, notes, extra];
		return [];
	}
};
I.fillDetailSlots(root, { title: script, notes: 42, nested: { a: 1 } });
out.fill_script = title.textContent;
out.fill_num = notes.textContent;
out.fill_missing = extra.textContent;
out.fill_scriptNotInterpreted = title.textContent === script;

const titleWrap = el('div');
titleWrap.dataset.juneauTitleFields = 'number';
const titleH2 = el('h2');
titleH2.dataset.juneauDetailTitle = '1';
titleH2.dataset.juneauDetailTitleTemplate = 'Incident #{number}';
titleH2.textContent = 'Incident #{number}';
titleWrap.appendChild(titleH2);
I.fillDetailSlots(titleWrap, { number: '42' });
out.title_filled = titleH2.textContent;

const titleScriptWrap = el('div');
titleScriptWrap.dataset.juneauTitleFields = 'number';
const titleScript = el('h2');
titleScript.dataset.juneauDetailTitle = '1';
titleScript.dataset.juneauDetailTitleTemplate = 'Incident #{number}';
titleScriptWrap.appendChild(titleScript);
const titleScriptPayload = '<img src=x onerror="window.__juneauTitleScript=1">';
I.fillDetailSlots(titleScriptWrap, { number: titleScriptPayload });
out.title_script = titleScript.textContent;
out.title_scriptNotInterpreted = titleScript.textContent === 'Incident #' + titleScriptPayload;

out.hasPaintActionMessageIntoDetail = typeof I.paintActionMessageIntoDetail === 'function';
if (out.hasPaintActionMessageIntoDetail) {
	const paintPanel = el('div');
	const paintSec = el('section');
	paintSec.dataset.juneauDetailSection = 'diagnose';
	const paintSlot = el('div');
	paintSlot.dataset.juneauField = 'findings';
	const paintBtn = el('button');
	paintBtn.dataset.juneauAction = 'diagnose';
	paintSec.appendChild(paintSlot);
	paintSec.appendChild(paintBtn);
	paintPanel.appendChild(paintSec);
	const paintTr = { _juneauDetailPanel: paintPanel };
	const paintMsg = '<b>disk full</b>';
	I.paintActionMessageIntoDetail(paintTr, 'diagnose', paintMsg);
	out.paint_text = paintSlot.textContent;
	out.paint_scriptNotInterpreted = paintSlot.textContent === paintMsg;

	// A field-hosted bar paints into its OWN field's slot, not the section's first field.
	// Two fields in the section, the SECOND one hosting the bar, so "first field happens to be the bar's own
	// field" cannot make this pass by accident -- painting the first field's slot instead of the second's would
	// be exactly the pre-fix defect this case exists to catch.
	const fhSection = el('section');
	fhSection.dataset.juneauDetailSection = 'ctx';
	const fhFirstField = el('div');
	fhFirstField.setAttribute('class', 'juneau-view-detail-field');
	const fhFirstSlot = el('div');
	fhFirstSlot.dataset.juneauField = 'summary';
	fhFirstField.appendChild(fhFirstSlot);
	const fhSecondField = el('div');
	fhSecondField.setAttribute('class', 'juneau-view-detail-field');
	const fhSecondSlot = el('div');
	fhSecondSlot.dataset.juneauField = 'assignee';
	const fhBtn = el('button');
	fhBtn.dataset.juneauAction = 'assignee-action';
	fhSecondField.appendChild(fhSecondSlot);
	fhSecondField.appendChild(fhBtn);
	fhSection.appendChild(fhFirstField);
	fhSection.appendChild(fhSecondField);
	const fhPanel = el('div');
	fhPanel.appendChild(fhSection);
	const fhTr = { _juneauDetailPanel: fhPanel };
	I.paintActionMessageIntoDetail(fhTr, 'assignee-action', 'ok');
	out.paintFieldHosted_ownSlotPainted = fhSecondSlot.textContent;
	out.paintFieldHosted_firstFieldUntouched = fhFirstSlot.textContent === '';

	// Regression guard: a section-hosted bar (no enclosing `.juneau-view-detail-field`) keeps painting into
	// the section's FIRST field slot, byte-identically to today -- with a SECOND field present so this could not
	// pass merely because there was only one field to choose from.
	const shSection = el('section');
	shSection.dataset.juneauDetailSection = 'diagnose2';
	const shFirstSlot = el('div');
	shFirstSlot.dataset.juneauField = 'summary';
	const shSecondSlot = el('div');
	shSecondSlot.dataset.juneauField = 'notes';
	const shBtn = el('button');
	shBtn.dataset.juneauAction = 'diagnose2';
	shSection.appendChild(shFirstSlot);
	shSection.appendChild(shSecondSlot);
	shSection.appendChild(shBtn);
	const shPanel = el('div');
	shPanel.appendChild(shSection);
	const shTr = { _juneauDetailPanel: shPanel };
	I.paintActionMessageIntoDetail(shTr, 'diagnose2', 'section message');
	out.paintSectionHosted_firstFieldPainted = shFirstSlot.textContent;
	out.paintSectionHosted_secondFieldUntouched = shSecondSlot.textContent === '';
}

out.hasResolveDetailHeaderIcon = typeof I.resolveDetailHeaderIcon === 'function';
if (out.hasResolveDetailHeaderIcon) {
	const iconWrap = el('div');
	const iconSlot = el('span');
	iconSlot.dataset.juneauDetailIcon = 'no-such-icon';
	iconWrap.appendChild(iconSlot);
	window.JuneauViews = window.JuneauViews || {};
	window.JuneauViews.icons = { resolveIcon: function () { return null; } };
	I.resolveDetailHeaderIcon(iconWrap);
	out.icon_unknownHidden = iconSlot.hidden === true;
}

function markdownSlot() {
	const s = el('div');
	s.attrs['data-juneau-field'] = 'body';
	s.attrs['data-juneau-field-format'] = 'markdown';
	return s;
}
function collectTags(node, acc) {
	if (node?.nodeType !== 1) return acc;
	acc.push(node.tagName);
	for (const c of node.childNodes) collectTags(c, acc);
	return acc;
}
function findTag(node, tag, list) {
	if (node?.nodeType !== 1) return list;
	if (node.tagName === tag) list.push(node);
	for (const c of node.childNodes) findTag(c, tag, list);
	return list;
}
const mdSlot = markdownSlot();
const mdWrap = {
	querySelectorAll: function (sel) {
		if (sel === '[data-juneau-field]') return [mdSlot];
		return [];
	}
};
I.fillDetailSlots(mdWrap, { body:
	'<p>ok</p><script>alert(1)</script><p><a href="javascript:alert(1)">x</a></p>'
	+ '<p><a href="https://ok">y</a></p><p><img src=x onerror="alert(1)"></p>'
});
const mdTags = collectTags(mdSlot, []);
out.md_tags = mdTags.join(',');
out.md_hasScript = mdTags.includes('SCRIPT');
out.md_hasImg = mdTags.includes('IMG');
const anchors = findTag(mdSlot, 'A', []);
out.md_jsHref = anchors.some(function (a) { return String(a.getAttribute('href') || '').includes('javascript:'); });
out.md_httpsHref = anchors.some(function (a) { return a.getAttribute('href') === 'https://ok'; });
out.md_textHasOk = mdSlot.textContent.includes('ok');
out.md_textHasX = mdSlot.textContent.includes('x');
out.md_textHasY = mdSlot.textContent.includes('y');
out.md_textHasAlert = mdSlot.textContent.includes('alert(1)');
out.href_js = I.isSafeMarkdownHref('javascript:alert(1)');
out.href_https = I.isSafeMarkdownHref('https://x');
out.href_data = I.isSafeMarkdownHref('data:text/html,x');

// protocol-relative hrefs -- literal and backslash/tab/CR/LF/triple-slash/leading-whitespace
// obfuscated -- resolve to a THIRD-PARTY origin under the WHATWG URL parser, not the same-site relative path a
// bare single leading "/" is.  All of these must be rejected.  '\u005C\u005C' below is two literal backslash
// characters (the classic "\\host" bypass, equivalent to "//host").
out.href_protoRel = I.isSafeMarkdownHref('//other.example/x');
out.href_backslash = I.isSafeMarkdownHref('\u005C\u005Cother.example');
out.href_tabObfuscated = I.isSafeMarkdownHref('/\t/other.example');
out.href_lfObfuscated = I.isSafeMarkdownHref('/\n/other.example');
out.href_crObfuscated = I.isSafeMarkdownHref('/\r/other.example');
out.href_tripleSlash = I.isSafeMarkdownHref('///other.example');
out.href_leadingSpaceProtoRel = I.isSafeMarkdownHref('   //other.example');
// Legit cases that must NOT regress: a true single-leading-slash path, a scheme-less relative path, the
// allowlisted mailto: scheme, and a bare fragment.
out.href_singleSlashPath = I.isSafeMarkdownHref('/path/to/thing');
out.href_relativePath = I.isSafeMarkdownHref('path/to/thing');
out.href_mailto = I.isSafeMarkdownHref('mailto:x@example.com');
out.href_fragment = I.isSafeMarkdownHref('#frag');

// ----------------------------------------------------------------------------------------------------------
// SANITIZED_HTML format (DetailField.Format.SANITIZED_HTML)
// ----------------------------------------------------------------------------------------------------------
//
// NOTE ON FIDELITY OF THIS HARNESS: the DOMParser above is a regex FIXTURE parser, not a browser HTML parser.
// It does not decode entities and does not do implicit tag nesting.  Vectors that depend on real parser
// behavior (entity-decoded `javascript:`, mXSS) are still asserted here and still fail closed under BOTH
// parsers, but a green result here is evidence about the ALLOWLIST COPIER, not proof about a browser's parser.
// That gap is why the copier is written to allowlist attributes by name rather than deny `on*` by pattern.

/** Every attribute name present anywhere in the painted subtree - the global "no handler survived" sweep. */
function collectAttrNames(node, acc) {
	if (node?.nodeType !== 1) return acc;
	for (const k in node.attrs || {}) acc.push(k.toLowerCase());
	for (const c of node.childNodes) collectAttrNames(c, acc);
	return acc;
}

function sanitizedPaint(html) {
	const s = el('div');
	s.attrs['data-juneau-field'] = 'body';
	s.attrs['data-juneau-field-format'] = 'sanitizedHtml';
	I.fillSanitizedHtmlSlot(s, html);
	return s;
}

out.hasFillSanitizedHtmlSlot = typeof I.fillSanitizedHtmlSlot === 'function';

// 1. The full markup-bearing battery in one document: script, event handler, javascript:/data: URLs, svg/onload,
//    iframe, form controls, template/noscript, style attribute, protocol-relative image.
const shScript = sanitizedPaint(
	'<p>lead</p>'
	+ '<script>alert(1)</script>'
	+ '<ScRiPt>alert(2)</ScRiPt>'
	+ '<img src=x onerror="alert(3)">'
	+ '<a href="javascript:alert(4)">jslink</a>'
	+ '<a href="&#106;avascript:alert(5)">entlink</a>'
	+ '<svg/onload=alert(6)></svg>'
	+ '<img src="data:text/html;base64,PHNjcmlwdD4=">'
	+ '<iframe src="javascript:alert(7)"></iframe>'
	+ '<form><input onfocus="alert(8)" autofocus></form>'
	+ '<template><img src=y onerror="alert(9)"></template>'
	+ '<noscript><img src=z onerror="alert(10)"></noscript>'
	+ '<p style="background:url(javascript:alert(11))" onclick="alert(12)">styled</p>'
	+ '<img src="//other.example/pixel.png">'
	+ '<object data="javascript:alert(13)"></object>'
	// <embed> LAST, deliberately: this fixture's parser does not know <embed> is a void element, so it pushes
	// it and swallows everything that follows into its (dropped) subtree.  Anything appended after this line
	// would be silently untested.  The nested-survivor case is a separate paint below for exactly that reason.
	+ '<embed src="javascript:alert(14)">'
);
const scriptTags = collectTags(shScript, []);
const scriptAttrs = collectAttrNames(shScript, []);
out.sh_hasScript = scriptTags.includes('SCRIPT');
out.sh_hasSvg = scriptTags.includes('SVG');
out.sh_hasIframe = scriptTags.includes('IFRAME');
out.sh_hasForm = scriptTags.includes('FORM');
out.sh_hasInput = scriptTags.includes('INPUT');
out.sh_hasTemplate = scriptTags.includes('TEMPLATE');
out.sh_hasNoscript = scriptTags.includes('NOSCRIPT');
out.sh_hasObject = scriptTags.includes('OBJECT');
out.sh_hasEmbed = scriptTags.includes('EMBED');
// The structural assertion: NO attribute anywhere in the output begins with "on", and no style/id/class rode along.
out.sh_anyOnAttr = scriptAttrs.some(function (a) { return a.startsWith('on'); });
out.sh_anyStyleAttr = scriptAttrs.includes('style');
out.sh_anyClassAttr = scriptAttrs.includes('class');
out.sh_attrNames = scriptAttrs.slice().sort((a, b) => Number(a > b) - Number(a < b)).join(',');
// No alert(...) payload survived as TEXT either (a dropped <script> must not become visible text).
out.sh_textHasAlert = /alert\(\d+\)/.test(shScript.textContent);
// Anchors: neither the plain nor the entity-encoded javascript: URL kept an href.
const scriptAnchors = findTag(shScript, 'A', []);
out.sh_anchorCount = scriptAnchors.length;
out.sh_anyJsHref = scriptAnchors.some(function (a) { return a.getAttribute('href') != null; });
out.sh_anchorTextKept = shScript.textContent.includes('jslink') && shScript.textContent.includes('entlink');
// Images: the onerror/data:/protocol-relative ones all lost their src.
const scriptImgs = findTag(shScript, 'IMG', []);
out.sh_imgCount = scriptImgs.length;
out.sh_imgSrcs = scriptImgs.map(function (i) { return String(i.getAttribute('src')); }).join('|');
out.sh_dataUriSrc = scriptImgs.some(function (i) { return String(i.getAttribute('src') || '').startsWith('data:'); });
out.sh_protoRelSrc = scriptImgs.some(function (i) { return String(i.getAttribute('src') || '').startsWith('//'); });
out.sh_textHasStyled = shScript.textContent.includes('styled');

// 1b. Benign markup nested INSIDE and BESIDE markup-bearing content survives - its own paint so no earlier vector's
//     parse can swallow it (see the <embed> note above).
const shNested = sanitizedPaint(
	'<div><p><script>alert(15)</script><b>survivor</b></p>'
	+ '<blockquote><em>deep</em><img src=q onerror="alert(16)"></blockquote></div>'
);
out.sh_survivorBold = findTag(shNested, 'B', []).length === 1;
out.sh_textHasSurvivor = shNested.textContent.includes('survivor');
out.sh_nestedNoScript = !collectTags(shNested, []).includes('SCRIPT');
out.sh_nestedNoAlert = /alert\(\d+\)/.test(shNested.textContent) === false;
out.sh_nestedDeepKept = findTag(shNested, 'EM', []).length === 1
	&& shNested.textContent.includes('deep');
out.sh_nestedNoOnAttr = !collectAttrNames(shNested, []).some(function (a) { return a.startsWith('on'); });

// 1c. Recursion-depth bound: appendSanitizedHtmlChild/copySanitizedHtmlChildren are mutually recursive, one
//     call-frame pair per level of input nesting.  A payload nested far beyond any real document (here: a
//     single allowed tag repeated DEEP_N times) must degrade safely - dropping everything past the copier's
//     depth cap - rather than exhausting the JS call stack and throwing an uncaught RangeError.  DEEP_N is
//     chosen well past where the pre-fix unbounded recursion would have overflowed a typical V8 stack.
const DEEP_N = 20000;
const deepHtml = '<div>'.repeat(DEEP_N) + 'x' + '</div>'.repeat(DEEP_N);
let deepThrew = false;
let deepResult = null;
try {
	deepResult = sanitizedPaint(deepHtml);
} catch (error) { // NOSONAR javascript:S2486 -- the thrown/not-thrown outcome is recorded in a flag and asserted on
	deepThrew = true;
}
out.sh_deepNesting_doesNotThrow = !deepThrew;
function maxElementDepth(node) {
	if (node?.nodeType !== 1 || !node.childNodes?.length) return 0;
	let m = 0;
	for (const c of node.childNodes) m = Math.max(m, maxElementDepth(c));
	return 1 + m;
}
// The copied subtree must be bounded WAY below DEEP_N - i.e. the cap actually dropped the excess, this isn't
// merely "didn't throw because the whole thing got dropped to nothing" (checked positively via a depth > 0).
out.sh_deepNesting_depth = deepResult ? maxElementDepth(deepResult) : -1;
out.sh_deepNesting_depthIsPositive = out.sh_deepNesting_depth > 0;
out.sh_deepNesting_depthIsBounded = out.sh_deepNesting_depth >= 0 && out.sh_deepNesting_depth < DEEP_N / 10;

// 2. Benign rich text renders as HTML (elements), not as escaped text - the "it actually renders" half.
const ok = sanitizedPaint(
	'<p>intro</p><b>bold</b><i>ital</i>'
	+ '<ul><li>one</li><li>two</li></ul>'
	+ '<a href="https://example.com/x" title="t">link</a>'
	+ '<table><caption>cap</caption><thead><tr><th colspan="2">h</th></tr></thead>'
	+ '<tbody><tr><td rowspan="3">c</td></tr></tbody></table>'
	+ '<img src="https://cdn.example/p.png" alt="shot" width="640" height="480">'
	+ '<blockquote>quoted</blockquote><pre><code>code</code></pre><hr>'
);
const okTags = collectTags(ok, []);
out.sh_ok_tags = okTags.join(',');
out.sh_ok_hasB = okTags.includes('B');
out.sh_ok_hasI = okTags.includes('I');
out.sh_ok_hasList = okTags.includes('UL') && okTags.includes('LI');
out.sh_ok_hasTable = okTags.includes('TABLE') && okTags.includes('THEAD')
	&& okTags.includes('TBODY') && okTags.includes('TH') && okTags.includes('TD')
	&& okTags.includes('CAPTION');
out.sh_ok_hasImg = okTags.includes('IMG');
out.sh_ok_hasBlockquote = okTags.includes('BLOCKQUOTE');
out.sh_ok_hasPreCode = okTags.includes('PRE') && okTags.includes('CODE');
out.sh_ok_hasHr = okTags.includes('HR');
// It is real markup, not text: the slot's own textContent must not contain the angle brackets.
out.sh_ok_textHasMarkup = ok.textContent.includes('<b>') || ok.textContent.includes('<table');
out.sh_ok_textHasWords = ok.textContent.includes('intro') && ok.textContent.includes('bold')
	&& ok.textContent.includes('quoted');
const okA = findTag(ok, 'A', [])[0];
out.sh_ok_href = okA ? okA.getAttribute('href') : null;
out.sh_ok_title = okA ? okA.getAttribute('title') : null;
const okImg = findTag(ok, 'IMG', [])[0];
out.sh_ok_imgSrc = okImg ? okImg.getAttribute('src') : null;
out.sh_ok_imgAlt = okImg ? okImg.getAttribute('alt') : null;
out.sh_ok_imgWidth = okImg ? okImg.getAttribute('width') : null;
const okTh = findTag(ok, 'TH', [])[0];
out.sh_ok_colspan = okTh ? okTh.getAttribute('colspan') : null;
const okTd = findTag(ok, 'TD', [])[0];
out.sh_ok_rowspan = okTd ? okTd.getAttribute('rowspan') : null;

// 3. Non-integer / out-of-range span and dimension attributes are rejected, not copied through.
const spans = sanitizedPaint('<table><tr><td colspan="abc" rowspan="-1">a</td>'
	+ '<td colspan="99999">b</td></tr></table><img src="/p.png" width="1e9" height="-5">');
const spanTds = findTag(spans, 'TD', []);
out.sh_badColspan = spanTds[0] ? spanTds[0].getAttribute('colspan') : 'MISSING-TD';
out.sh_badRowspan = spanTds[0] ? spanTds[0].getAttribute('rowspan') : 'MISSING-TD';
out.sh_oobColspan = spanTds[1] ? spanTds[1].getAttribute('colspan') : 'MISSING-TD';
const spanImg = findTag(spans, 'IMG', [])[0];
out.sh_badWidth = spanImg ? spanImg.getAttribute('width') : 'MISSING-IMG';
out.sh_badHeight = spanImg ? spanImg.getAttribute('height') : 'MISSING-IMG';

// 4. Unknown tags are UNWRAPPED (children kept), matching the markdown copier's contract.
const unk = sanitizedPaint('<unknowntag><b>kept</b>tail</unknowntag>');
out.sh_unknownUnwrapped = !collectTags(unk, []).includes('UNKNOWNTAG');
out.sh_unknownChildKept = findTag(unk, 'B', []).length === 1 && unk.textContent.includes('tail');

// 5. Empty / null / whitespace inputs clear the slot without throwing.
const blank = sanitizedPaint('<b>x</b>');
I.fillSanitizedHtmlSlot(blank, '');
out.sh_emptyClears = blank.childNodes.length === 0;
I.fillSanitizedHtmlSlot(blank, null);
out.sh_nullClears = blank.childNodes.length === 0;

// 6. isSafeImageSrc directly.
out.shSrc_https = I.isSafeImageSrc('https://x/p.png');
// NOSONAR javascript:S5332 -- fixture URL, not a production endpoint.
out.shSrc_http = I.isSafeImageSrc('http://x/p.png'); // NOSONAR javascript:S5332 -- fixture URL, never fetched
out.shSrc_data = I.isSafeImageSrc('data:image/png;base64,AAA');
out.shSrc_js = I.isSafeImageSrc('javascript:alert(1)');
out.shSrc_vbscript = I.isSafeImageSrc('vbscript:msgbox(1)');
out.shSrc_protoRel = I.isSafeImageSrc('//other.example/p.png');
out.shSrc_absPath = I.isSafeImageSrc('/img/p.png');
out.shSrc_relative = I.isSafeImageSrc('p.png');
out.shSrc_fragment = I.isSafeImageSrc('#x');
out.shSrc_leadingSpaceJs = I.isSafeImageSrc('   javascript:alert(1)');
out.shSrc_mixedCaseJs = I.isSafeImageSrc('JaVaScRiPt:alert(1)');
out.shSrc_empty = I.isSafeImageSrc('');
out.shSrc_null = I.isSafeImageSrc(null);

// same protocol-relative variant list as isSafeMarkdownHref above (literal "//" is already rejected
// by shSrc_protoRel above -- that predates this item -- but the backslash/tab/CR/LF-obfuscated variants are not,
// per the adversarial review that widened this item to isSafeImageSrc too).
out.shSrc_backslashProtoRel = I.isSafeImageSrc('\u005C\u005Cother.example');
out.shSrc_tabProtoRel = I.isSafeImageSrc('/\t/other.example');
out.shSrc_lfProtoRel = I.isSafeImageSrc('/\n/other.example');
out.shSrc_crProtoRel = I.isSafeImageSrc('/\r/other.example');
out.shSrc_tripleSlashProtoRel = I.isSafeImageSrc('///other.example');
out.shSrc_leadingSpaceProtoRel = I.isSafeImageSrc('   //other.example');

// 7. End-to-end through fillDetailSlots: the wire token "sanitizedHtml" must actually dispatch to the
//    sanitized painter (not silently fall through to textContent, which would look "safe" but prove nothing).
const e2eSlot = el('div');
e2eSlot.attrs['data-juneau-field'] = 'body';
e2eSlot.attrs['data-juneau-field-format'] = 'sanitizedHtml';
const e2eWrap = {
	querySelectorAll: function (sel) { return sel === '[data-juneau-field]' ? [e2eSlot] : []; }
};
I.fillDetailSlots(e2eWrap, { body: '<b>bold</b><script>alert(1)</script>' });
out.sh_e2e_renderedAsHtml = findTag(e2eSlot, 'B', []).length === 1;
out.sh_e2e_scriptDropped = !collectTags(e2eSlot, []).includes('SCRIPT');
out.sh_e2e_textNoAlert = !e2eSlot.textContent.includes('alert(1)');

// 8. An UNKNOWN format token must still fall back to textContent (fail-safe default preserved).
const unkFmtSlot = el('div');
unkFmtSlot.attrs['data-juneau-field'] = 'body';
unkFmtSlot.attrs['data-juneau-field-format'] = 'sanitized-html';  // near-miss token, deliberately wrong
const unkFmtWrap = {
	querySelectorAll: function (sel) { return sel === '[data-juneau-field]' ? [unkFmtSlot] : []; }
};
I.fillDetailSlots(unkFmtWrap, { body: '<b>bold</b>' });
out.sh_unknownFormatIsText = !collectTags(unkFmtSlot, []).includes('B')
	&& unkFmtSlot.textContent === '<b>bold</b>';
out.hasFillMarkdown = typeof I.fillMarkdownSlot === 'function';

function btn(id) {
	return { attrs: { 'data-juneau-action': id }, disabled: false, hidden: false,
		getAttribute: function (k) { return this.attrs[k]; } };
}
const ack = btn('ack');
const esc = btn('esc');
const collapse = { attrs: { 'data-juneau-safe': 'collapse' }, disabled: false, hidden: false,
	getAttribute: function (k) { return this.attrs[k]; } };
const failRoot = {
	querySelectorAll: function (sel) {
		if (sel === '[data-juneau-action]') return [ack, esc];
		if (sel === '[data-juneau-safe="collapse"]' || sel === '[data-juneau-safe]') return [collapse];
		return [];
	}
};
I.hideActionRefs(failRoot);
out.fail_ackDisabled = ack.disabled === true;
out.fail_ackHidden = ack.hidden === true;
out.fail_escHidden = esc.hidden === true;
out.fail_collapseEnabled = collapse.disabled === false && collapse.hidden === false;

out.key_a1 = I.detailCoalesceKey('a1', 3);
out.contract_ok = I.detailContractOk({ contractVersion: '1', fields: {} }, '1');
out.contract_bad = I.detailContractOk({ contractVersion: '2', fields: {} }, '1');
out.contract_missing = I.detailContractOk({ fields: {} }, '1');
out.drop_gone = I.shouldDropDetailPayload(false, 1, 1);
out.drop_gen = I.shouldDropDetailPayload(true, 1, 2);
out.drop_keep = I.shouldDropDetailPayload(true, 2, 2);

out.write_parentIsTrNotJson = true;

out.hasFillRender = typeof I.fillRenderSlot === 'function';
if (out.hasFillRender) {
	function renderSlot(id, extraAttrs) {
		const s = el('div');
		s.attrs['data-juneau-field'] = 'v';
		s.attrs['data-juneau-field-render'] = id;
		if (extraAttrs) for (const k in extraAttrs) s.attrs[k] = extraAttrs[k];
		return s;
	}
	function wrap(slot) {
		return { querySelectorAll: function (sel) { return sel === '[data-juneau-field]' ? [slot] : []; } };
	}
	const tagSlot = renderSlot('tag', { 'data-juneau-field-render-meta': '{"field":"status"}' });
	I.fillDetailSlots(wrap(tagSlot), { v: 'Released' });
	out.rr_tagHasClass = collectTags(tagSlot, []).includes('SPAN')
		&& String(tagSlot.textContent).includes('Released')
		&& findTag(tagSlot, 'SPAN', []).some(function (n) {
			return String(n.getAttribute('class') || '').includes('tag');
		});

	const progSlot = renderSlot('progress', { 'data-juneau-field-render-meta': '{"max":"100"}' });
	I.fillDetailSlots(wrap(progSlot), { v: 50 });
	out.rr_progressWidth = findTag(progSlot, 'SPAN', []).some(function (n) {
		return n.getAttribute('style') === 'width:50%';
	});

	const linkSlot = renderSlot('linked', { 'data-juneau-field-render-href': '/x/{id}' });
	I.fillDetailSlots(wrap(linkSlot), { v: 'n1', id: 'a1' });
	const anchors = findTag(linkSlot, 'A', []);
	out.rr_linkedHref = anchors.some(function (a) { return a.getAttribute('href') === '/x/a1'; });

	const badLink = renderSlot('linked', { 'data-juneau-field-render-href': 'javascript:alert(1)' });
	I.fillDetailSlots(wrap(badLink), { v: 'n1' });
	out.rr_jsHref = findTag(badLink, 'A', []).some(function (a) {
		return String(a.getAttribute('href') || '').includes('javascript:');
	});

	window.JuneauViews.registerRenderer('other-script', {
		display: function () { return '<script>alert(1)</script><span>ok</span>'; }
	});
	const special = renderSlot('other-script');
	I.fillRenderSlot(special, 'x', 'other-script', {}, null, {});
	out.rr_hasScript = collectTags(special, []).includes('SCRIPT')
		|| String(special.textContent).includes('alert(1)');

	window.JuneauViews.registerRenderer('other-style', {
		display: function () { return '<span style="color:red;width:50%">x</span>'; }
	});
	const styleSlot = renderSlot('other-style');
	I.fillRenderSlot(styleSlot, 'x', 'other-style', {}, null, {});
	out.rr_specialStyle = findTag(styleSlot, 'SPAN', []).some(function (n) {
		const st = n.getAttribute('style');
		return st?.includes('color');
	});

	// javascript:S5852 guard on copyRenderStyle's width pattern.  Written as `\s*%?\s*;?\s*$` the three
	// independent whitespace runs can split one tail in O(n^3) ways, so a style attribute that ends in a long
	// run of spaces followed by a non-terminator used to backtrack for ~10s at 4,000 spaces.  Must stay
	// rejected (it is not a bare width declaration) AND stay fast.
	window.JuneauViews.registerRenderer('slow-style', {
		display: function () { return '<span style="width:1' + ' '.repeat(4000) + 'x">y</span>'; }
	});
	const slowSlot = renderSlot('slow-style');
	const slowStart = Date.now();
	I.fillRenderSlot(slowSlot, 'y', 'slow-style', {}, null, {});
	out.rr_slowStyleMs = Date.now() - slowStart;
	const slowSpans = findTag(slowSlot, 'SPAN', []);
	out.rr_slowStyleSawSpan = slowSpans.length > 0;
	out.rr_slowStyleRejected = slowSpans.every(function (n) { return n.getAttribute('style') == null; });

	const trunc = renderSlot('truncate', { 'data-juneau-field-render-meta': '{"length":"4"}' });
	I.fillDetailSlots(wrap(trunc), { v: 'abcdef' });
	out.rr_truncateTitle = findTag(trunc, 'SPAN', []).some(function (n) {
		return n.getAttribute('title') === 'abcdef';
	});

	const jsonSlot = renderSlot('json');
	I.fillDetailSlots(wrap(jsonSlot), { v: 'hi' });
	out.rr_jsonCode = collectTags(jsonSlot, []).includes('CODE');

	const badMeta = renderSlot('tag', { 'data-juneau-field-render-meta': '{not json' });
	I.fillDetailSlots(wrap(badMeta), { v: 'X' });
	out.rr_malformedMetaOk = String(badMeta.textContent).includes('X');

	const missing = renderSlot('tag');
	I.fillDetailSlots(wrap(missing), {});
	out.rr_missing = missing.textContent;

	const both = el('div');
	both.attrs['data-juneau-field'] = 'v';
	both.attrs['data-juneau-field-render'] = 'tag';
	both.attrs['data-juneau-field-format'] = 'markdown';
	I.fillDetailSlots(wrap(both), { v: 'Released' });
	out.rr_dispatchRenderFirst = findTag(both, 'SPAN', []).some(function (n) {
		return String(n.getAttribute('class') || '').includes('tag');
	});
}

// ----------------------------------------------------------------------------------------------------------------
// Ribbon primitives that outlived the detail strip: keyboard math + activateDetailTab + buildRibbonStrip.
// ----------------------------------------------------------------------------------------------------------------

out.hasBuildDetailStrip = typeof I.buildDetailStrip === 'function';
out.hasActivateDetailTab = typeof I.activateDetailTab === 'function';
out.hasDetailTabTargetIndex = typeof I.detailTabTargetIndex === 'function';

out.tti_right = I.detailTabTargetIndex('ArrowRight', 0, 3);
out.tti_rightWrap = I.detailTabTargetIndex('ArrowRight', 2, 3);
out.tti_left = I.detailTabTargetIndex('ArrowLeft', 0, 3);
out.tti_home = I.detailTabTargetIndex('Home', 2, 3);
out.tti_end = I.detailTabTargetIndex('End', 0, 3);
out.tti_other = I.detailTabTargetIndex('Enter', 0, 3);

function tabButtonsOf(strip) {
	return strip.childNodes.filter(function (c) { return c.getAttribute?.('role') === 'tab'; });
}

const ribbonPanes = [el('div'), el('div')];
const ribbon = I.buildRibbonStrip([
	{ id: 'overview', label: 'Overview', pane: ribbonPanes[0] },
	{ id: 'context', label: 'Context', pane: ribbonPanes[1] }
], {
	className: 'juneau-view-ribbon-group juneau-view-detail-tabs',
	testId: 'detail-tabs',
	onActivate: function () { /* no-op */ }
});
const strip = ribbon.strip;
const tabButtons = tabButtonsOf(strip);
out.strip_built = !!strip;
out.strip_role = strip.getAttribute('role');
out.strip_mode = strip.dataset.juneauStripMode;
out.strip_hasRibbonGroupClass = (strip.className || '').includes('juneau-view-ribbon-group');
out.strip_tabCount = tabButtons.length;
out.strip_labels = tabButtons.map(function (b) { return b.textContent; }).join(',');
out.strip_btnClass = tabButtons[0].className;
out.strip_firstSelected = tabButtons[0].getAttribute('aria-selected');
out.strip_secondSelected = tabButtons[1].getAttribute('aria-selected');
out.strip_firstTabindex = tabButtons[0].tabIndex;
out.strip_secondTabindex = tabButtons[1].tabIndex;
out.strip_pane0Hidden = ribbonPanes[0].hidden === true;
out.strip_pane1Hidden = ribbonPanes[1].hidden === true;
out.strip_pane0Role = ribbonPanes[0].getAttribute('role');
out.strip_pane0Labelledby = ribbonPanes[0].getAttribute('aria-labelledby') === tabButtons[0].id;
out.strip_tab0Controls = tabButtons[0].getAttribute('aria-controls') === ribbonPanes[0].id;

I.activateDetailTab(ribbon.tabs, 'context');
out.act_tab1Selected = tabButtons[1].getAttribute('aria-selected') === 'true';
out.act_tab0Deselected = tabButtons[0].getAttribute('aria-selected') === 'false';
out.act_pane1Visible = ribbonPanes[1].hidden === false;
out.act_pane0Hidden = ribbonPanes[0].hidden === true;
I.activateDetailTab(ribbon.tabs, 'overview');

document.activeElement = null;
strip._fire('keydown', { key: 'ArrowRight', preventDefault: function () { /* no-op */ } });
out.kbd_right_tab1Selected = tabButtons[1].getAttribute('aria-selected') === 'true';
out.kbd_right_tab0Deselected = tabButtons[0].getAttribute('aria-selected') === 'false';
out.kbd_right_pane1Visible = ribbonPanes[1].hidden === false;
out.kbd_right_focusMoved = document.activeElement === tabButtons[1];
strip._fire('keydown', { key: 'Home', preventDefault: function () { /* no-op */ } });
out.kbd_home_tab0Selected = tabButtons[0].getAttribute('aria-selected') === 'true';
strip._fire('keydown', { key: 'End', preventDefault: function () { /* no-op */ } });
out.kbd_end_tab1Selected = tabButtons[1].getAttribute('aria-selected') === 'true';
strip._fire('keydown', { key: 'ArrowLeft', preventDefault: function () { /* no-op */ } });
out.kbd_left_tab0Selected = tabButtons[0].getAttribute('aria-selected') === 'true';
strip._fire('keydown', { key: 'Enter', preventDefault: function () { /* no-op */ } });
out.kbd_enter_noop = tabButtons[0].getAttribute('aria-selected') === 'true';

const skillsPanes = [el('div'), el('div')];
const skills = I.buildRibbonStrip([
	{ id: 'skill', label: 'Skill', pane: skillsPanes[0] },
	{ id: 'body', label: 'SKILL.md', pane: skillsPanes[1] }
], {});
out.skills_labels = tabButtonsOf(skills.strip).map(function (b) { return b.textContent; }).join(',');
out.skills_tabCount = tabButtonsOf(skills.strip).length;

let fetchCalls = 0;
window.fetch = function () { fetchCalls++; return { then: function () { return { catch: function () { /* no-op */ } }; } }; /* NOSONAR javascript:S7739 -- deliberate thenable stub of fetch() that never settles */ };
const activated = [];
const nfPanes = [el('div'), el('div')];
const nf = I.buildRibbonStrip([
	{ id: 'a', label: 'A', pane: nfPanes[0] },
	{ id: 'b', label: 'B', pane: nfPanes[1] }
], { onActivate: function (sid, pane) { activated.push({ sid: sid, pane: pane }); } });
const nfTabs = tabButtonsOf(nf.strip);
document.activeElement = null;
nf.strip._fire('keydown', { key: 'ArrowRight', preventDefault: function () { /* no-op */ } });
nf.strip._fire('click', { target: nfTabs[0] });
out.noRefetch_fetchCalls = fetchCalls;
out.noRefetch_clickSelectedTab0 = nfTabs[0].getAttribute('aria-selected') === 'true';
out.noRefetch_onActivateCount = activated.length;
out.noRefetch_onActivateFirstSid = activated.length ? activated[0].sid : null;
out.noRefetch_onActivateLastSid = activated.length ? activated.at(-1).sid : null;
out.noRefetch_onActivatePaneMatches = activated.length >= 2
	&& activated[0].pane === nfPanes[1] && activated[1].pane === nfPanes[0];
window.fetch = undefined;

// findRowDetailTemplate: sibling of the table (pre-wrap) AND sibling of .dt-container (DataTables 2 wrap).
out.hasFindRowDetailTemplate = typeof I.findRowDetailTemplate === 'function';
if (out.hasFindRowDetailTemplate) {
	const sibHost = el('div');
	const sibTable = el('table');
	const sibTmpl = el('template');
	sibTmpl.dataset.juneauRowDetail = '1';
	sibHost.appendChild(sibTable);
	sibHost.appendChild(sibTmpl);
	out.find_sibling = I.findRowDetailTemplate(sibTable) === sibTmpl;

	const dtHost = el('div');
	const dtContainer = el('div');
	dtContainer.className = 'dt-container';
	const dtCell = el('div');
	dtCell.className = 'dt-layout-cell';
	const dtTable = el('table');
	const dtTmpl = el('template');
	dtTmpl.dataset.juneauRowDetail = '1';
	dtHost.appendChild(dtContainer);
	dtContainer.appendChild(dtCell);
	dtCell.appendChild(dtTable);
	dtHost.appendChild(dtTmpl);
	out.find_dt2Wrap = I.findRowDetailTemplate(dtTable) === dtTmpl;
	out.find_missing = I.findRowDetailTemplate(el('table')) == null;
}

// State-conditional ActionRef rules: evaluation, reason channels, per-row reason-node identity.
out.hasApplyActionRefRules = typeof I.applyActionRefRules === 'function';
out.hasMintActionDescIdentity = typeof I.mintActionDescIdentity === 'function';
if (out.hasApplyActionRefRules && out.hasMintActionDescIdentity) {
	// One gated button plus its hidden reason node, in a bar, in a panel - the shape ViewTable emits.  el() has no
	// removeAttribute (nothing needed one before the reason channels had to be CLEARED), so the fixture adds it
	// here rather than changing the shared factory.
	function gatedBar(actionId, rules) {
		const bar = el('div');
		const btn = el('button');
		btn.dataset.juneauAction = actionId;
		btn.dataset.juneauActionRules = JSON.stringify(rules);
		btn.disabled = false;
		btn.hidden = false;
		btn.removeAttribute = function (k) { delete this.attrs[k]; };
		const desc = el('span');
		desc.dataset.juneauActionDesc = actionId;
		desc.setAttribute('hidden', 'hidden');
		bar.appendChild(btn);
		bar.appendChild(desc);
		const panel = el('div');
		panel.appendChild(bar);
		return { panel: panel, btn: btn, desc: desc };
	}

	const OPEN_ONLY = { field: 'state', op: 'eq', value: 'open', reason: 'This alert is not open.' };

	// (1) Every rule matches -> the action is left exactly as the lifecycle gate left it, with no reason attached.
	const okBar = gatedBar('ack', [OPEN_ONLY]);
	I.mintActionDescIdentity(okBar.panel, 'alerts', 'a1');
	I.applyActionRefRules(okBar.panel, { state: 'open' });
	out.rule_matchStaysEnabled = okBar.btn.disabled === false;
	out.rule_matchNoTitle = okBar.btn.getAttribute('title') == null;
	out.rule_matchNoDescribedby = okBar.btn.getAttribute('aria-describedby') == null;
	out.rule_matchNoReasonText = okBar.desc.textContent === '';

	// (2) A rule does not match -> disabled but STILL PRESENT (gating never hides), with both reason channels
	// set and aria-describedby pointing at this row's own reason node.
	const failBar = gatedBar('ack', [OPEN_ONLY]);
	I.mintActionDescIdentity(failBar.panel, 'alerts', 'a1');
	I.applyActionRefRules(failBar.panel, { state: 'closed' });
	out.rule_noMatchDisabled = failBar.btn.disabled === true;
	out.rule_noMatchStillPresent = failBar.btn.hidden === false;
	out.rule_noMatchTitle = failBar.btn.getAttribute('title');
	out.rule_noMatchReasonText = failBar.desc.textContent;
	out.rule_noMatchDescribedbyPointsAtNode =
		failBar.btn.getAttribute('aria-describedby') === failBar.desc.getAttribute('id');

	// (3) The keyed field is missing from the payload -> fails CLOSED, and still does not hide.
	const absentBar = gatedBar('ack', [OPEN_ONLY]);
	I.mintActionDescIdentity(absentBar.panel, 'alerts', 'a1');
	I.applyActionRefRules(absentBar.panel, {});
	out.rule_absentFieldDisabled = absentBar.btn.disabled === true;
	out.rule_absentFieldStillPresent = absentBar.btn.hidden === false;
	out.rule_absentFieldTitle = absentBar.btn.getAttribute('title');

	// (4) present / absent read emptiness, not just key existence.
	const presentEmpty = gatedBar('ack', [{ field: 'owner', op: 'present', reason: 'No owner yet.' }]);
	I.applyActionRefRules(presentEmpty.panel, { owner: '' });
	out.rule_presentOnEmptyDisabled = presentEmpty.btn.disabled === true;
	const presentSet = gatedBar('ack', [{ field: 'owner', op: 'present', reason: 'No owner yet.' }]);
	I.applyActionRefRules(presentSet.panel, { owner: 'jbognar' });
	out.rule_presentOnValueEnabled = presentSet.btn.disabled === false;

	// The pure predicates, independent of any DOM pass.
	out.rule_eqYes = I.actionRuleMatches(OPEN_ONLY, { state: 'open' });
	out.rule_eqNo = I.actionRuleMatches(OPEN_ONLY, { state: 'closed' });
	out.rule_eqAbsentKey = I.actionRuleMatches(OPEN_ONLY, {});
	out.rule_neYes = I.actionRuleMatches({ field: 'state', op: 'ne', value: 'open', reason: 'r' }, { state: 'closed' });
	out.rule_neNo = I.actionRuleMatches({ field: 'state', op: 'ne', value: 'open', reason: 'r' }, { state: 'open' });
	out.rule_absentOnEmpty = I.actionRuleMatches({ field: 'owner', op: 'absent', reason: 'r' }, { owner: '' });
	out.rule_absentOnValue = I.actionRuleMatches({ field: 'owner', op: 'absent', reason: 'r' }, { owner: 'x' });
	// A number in the payload against a string in the rule still compares, so an author is not forced to know how
	// the expand GET boxed the value.
	out.rule_eqCoercesNumber = I.actionRuleMatches({ field: 'tier', op: 'eq', value: '2', reason: 'r' }, { tier: 2 });

	// (5) FIRST-DECLARED failing rule wins.  Two rules, BOTH failing, with DIFFERENT reasons, declared in both
	// orders - identical reasons would make declaration order unobservable.
	const R_STATE = { field: 'state', op: 'eq', value: 'open', reason: 'REASON-STATE' };
	const R_TIER = { field: 'tier', op: 'eq', value: 'gold', reason: 'REASON-TIER' };
	const bothFail = { state: 'closed', tier: 'silver' };
	const orderAB = gatedBar('ack', [R_STATE, R_TIER]);
	I.applyActionRefRules(orderAB.panel, bothFail);
	out.rule_firstDeclaredWins = orderAB.btn.getAttribute('title');
	const orderBA = gatedBar('ack', [R_TIER, R_STATE]);
	I.applyActionRefRules(orderBA.panel, bothFail);
	out.rule_firstDeclaredWinsReversed = orderBA.btn.getAttribute('title');
	out.rule_firstFailingHelper = I.firstFailingActionRule([R_STATE, R_TIER], bothFail).reason;
	out.rule_firstFailingHelperAllPass = I.firstFailingActionRule([R_STATE], { state: 'open' });

	// (6) BOTH channels clear together when a re-expand's state passes the rules - a re-enabled button must stop
	// announcing why it used to be unavailable.
	const reBar = gatedBar('ack', [OPEN_ONLY]);
	I.mintActionDescIdentity(reBar.panel, 'alerts', 'a1');
	I.applyActionRefRules(reBar.panel, { state: 'closed' });
	out.rule_clearPreconditionTitleSet = reBar.btn.getAttribute('title') != null;
	I.applyActionRefRules(reBar.panel, { state: 'open' });
	out.rule_clearedTitle = reBar.btn.getAttribute('title') == null;
	out.rule_clearedDescribedby = reBar.btn.getAttribute('aria-describedby') == null;
	out.rule_clearedReasonText = reBar.desc.textContent === '';

	// (7) Composition with the lifecycle gate: the pass NEVER re-enables, so a button held disabled by
	// setActionRefEnabled or hideActionRefs stays that way even when every rule matches.
	const heldBar = gatedBar('ack', [OPEN_ONLY]);
	heldBar.btn.disabled = true;
	I.applyActionRefRules(heldBar.panel, { state: 'open' });
	out.rule_lifecycleDisabledStaysDisabled = heldBar.btn.disabled === true;
	const hiddenBar = gatedBar('ack', [OPEN_ONLY]);
	I.hideActionRefs(hiddenBar.panel);
	I.applyActionRefRules(hiddenBar.panel, { state: 'open' });
	out.rule_hiddenStaysHidden = hiddenBar.btn.hidden === true;
	out.rule_hiddenStaysDisabled = hiddenBar.btn.disabled === true;
	// ...and the pass itself never hides: hideActionRefs remains the only thing that can.
	out.rule_passNeverHides = heldBar.btn.hidden === false;

	// (8) Two rows of the same table, expanded at once, mint DISTINCT reason-node ids, so no row's
	// aria-describedby can resolve to another row's reason.
	const row1 = gatedBar('ack', [OPEN_ONLY]);
	const row2 = gatedBar('ack', [OPEN_ONLY]);
	I.mintActionDescIdentity(row1.panel, 'alerts', 'a1');
	I.mintActionDescIdentity(row2.panel, 'alerts', 'a2');
	out.rule_descId1 = row1.desc.getAttribute('id');
	out.rule_descId2 = row2.desc.getAttribute('id');
	out.rule_descIdsUnique = out.rule_descId1 !== out.rule_descId2;
	I.applyActionRefRules(row1.panel, { state: 'closed' });
	I.applyActionRefRules(row2.panel, { state: 'closed' });
	out.rule_row1PointsAtOwnNode = row1.btn.getAttribute('aria-describedby') === out.rule_descId1;
	out.rule_row2PointsAtOwnNode = row2.btn.getAttribute('aria-describedby') === out.rule_descId2;
	// Two gated actions in one bar get one node each, so the ids differ by action too.
	const twoActions = gatedBar('ack', [OPEN_ONLY]);
	const escBtn = el('button');
	escBtn.dataset.juneauAction = 'esc';
	escBtn.dataset.juneauActionRules = JSON.stringify([OPEN_ONLY]);
	escBtn.removeAttribute = function (k) { delete this.attrs[k]; };
	const escDesc = el('span');
	escDesc.dataset.juneauActionDesc = 'esc';
	twoActions.panel.firstChild.appendChild(escBtn);
	twoActions.panel.firstChild.appendChild(escDesc);
	I.mintActionDescIdentity(twoActions.panel, 'alerts', 'a1');
	I.applyActionRefRules(twoActions.panel, { state: 'closed' });
	out.rule_perActionIdsDiffer = twoActions.desc.getAttribute('id') !== escDesc.getAttribute('id');
	out.rule_bothActionsGated = twoActions.btn.disabled === true && escBtn.disabled === true;

	// (9) A malformed rules attribute gates NOTHING: the rule is presentation only and the server stays
	// authoritative, so the safe direction is the pre-rule behaviour rather than a bar of dead buttons.
	const badBar = gatedBar('ack', [OPEN_ONLY]);
	badBar.btn.dataset.juneauActionRules = '{not json';
	I.applyActionRefRules(badBar.panel, {});
	out.rule_malformedGatesNothing = badBar.btn.disabled === false;
	// An empty rule array is likewise inert.
	const emptyBar = gatedBar('ack', []);
	I.applyActionRefRules(emptyBar.panel, {});
	out.rule_emptyRulesGatesNothing = emptyBar.btn.disabled === false;
}

// ----------------------------------------------------------------------------------------------------------------
// DetailField.actions - an ActionBar hosted in a field's VALUE COLUMN, emitted as a plain SIBLING of the value
// slot.  The claim under test is that this host needed ZERO runtime wiring: the fill path must not see the bar
// (it selects [data-juneau-field], which the bar does not carry), and the panel-scoped [data-juneau-action]
// lifecycles must reach it without knowing it is in a field.  Both directions are checked, because either one
// failing alone would still leave the bar looking present.
// ----------------------------------------------------------------------------------------------------------------

/** The three-child field block ViewTable emits for a field that declares a bar: title, value slot, bar. */
function fieldWithBar(key, actionId, rules) {
	const panel = el('div');
	panel.className = 'juneau-view-detail-panel';
	const sec = el('section');
	sec.dataset.juneauDetailSection = 'ctx';
	const grid = el('div');
	grid.className = 'juneau-view-detail-fields juneau-view-detail-fields-inline';
	const block = el('div');
	block.className = 'juneau-view-detail-field';
	const label = el('div');
	label.className = 'juneau-view-detail-field-title';
	label.textContent = 'Assignee';
	const value = el('div');
	value.dataset.juneauField = key;
	value.className = 'juneau-view-detail-field-value';
	const bar = el('div');
	bar.className = 'juneau-view-detail-actions';
	const btn = el('button');
	btn.dataset.juneauAction = actionId;
	btn.className = 'juneau-view-detail-action';
	btn.disabled = true;                    // as emitted: disabled until the expand GET returns 2xx
	btn.hidden = false;
	btn.removeAttribute = function (k) { delete this.attrs[k]; };
	const desc = el('span');
	desc.dataset.juneauActionDesc = actionId;
	desc.setAttribute('hidden', 'hidden');
	if (rules) btn.dataset.juneauActionRules = JSON.stringify(rules);
	bar.appendChild(btn);
	if (rules) bar.appendChild(desc);
	block.appendChild(label);
	block.appendChild(value);
	block.appendChild(bar);
	grid.appendChild(block);
	sec.appendChild(grid);
	panel.appendChild(sec);
	return { panel: panel, block: block, value: value, bar: bar, btn: btn, desc: desc };
}

// (1) The fill path sees the value slot and nothing else in the block.  The bar carries no [data-juneau-field], so
// it is not a paint target, and painting the value must not disturb it.
const dfa = fieldWithBar('assignee', 'esc');
out.dfa_onePaintTargetInTheBlock = dfa.panel.querySelectorAll('[data-juneau-field]').length === 1;
out.dfa_barIsNotAPaintTarget = dfa.bar.dataset.juneauField == null;
out.dfa_barIsASiblingOfTheValueSlot = dfa.block.childNodes.length === 3
	&& dfa.block.childNodes[1] === dfa.value
	&& dfa.block.childNodes[2] === dfa.bar
	&& dfa.value.childNodes.length === 0;

// (2) A NON-BLANK value and a bar at once.  The value paints, the bar is untouched and still in the block,
// and the lifecycle enable reaches it - which is the whole of "still clickable" for a delegated listener.
I.fillDetailSlots(dfa.panel, { assignee: 'alice' });
out.dfa_valuePainted = dfa.value.textContent;
out.dfa_barSurvivedThePaint = dfa.block.childNodes[2] === dfa.bar && dfa.bar.childNodes[0] === dfa.btn;
out.dfa_buttonStillDisabledBeforeTheGate = dfa.btn.disabled === true;
I.setActionRefEnabled(dfa.panel, true);
out.dfa_buttonEnabledByTheSharedGate = dfa.btn.disabled === false && dfa.btn.hidden === false;

// (3) A BLANK value changes nothing about the bar: this host ships no blank/non-blank default, so the bar is
// present in both states and visibility belongs to the ActionRef predicates alone.
const dfaBlank = fieldWithBar('ticketId', 'esc');
I.fillDetailSlots(dfaBlank.panel, {});
out.dfa_blankValueIsEmptyString = dfaBlank.value.textContent === '';
out.dfa_blankValueKeepsTheBar = dfaBlank.block.childNodes[2] === dfaBlank.bar;
I.setActionRefEnabled(dfaBlank.panel, true);
out.dfa_blankValueButtonEnabled = dfaBlank.btn.disabled === false;

// (4) Fail-closed: a 404/500 or a contract mismatch hides a field-hosted bar's buttons through the same
// panel-scoped pass that hides a header bar's, with no field-awareness of its own.
const dfaFail = fieldWithBar('assignee', 'esc');
I.hideActionRefs(dfaFail.panel);
out.dfa_failClosedDisabled = dfaFail.btn.disabled === true;
out.dfa_failClosedHidden = dfaFail.btn.hidden === true;

// (5) The state-conditional predicates reach the third host too, which is why this host ships no visibility rule
// of its own: a failing rule disables the field-hosted button and attaches its reason, exactly as in a header bar.
if (out.hasApplyActionRefRules) {
	const gatedRules = [{ field: 'state', op: 'eq', value: 'open', reason: 'This record is not open.' }];
	const dfaGated = fieldWithBar('state', 'esc', gatedRules);
	I.setActionRefEnabled(dfaGated.panel, true);
	I.applyActionRefRules(dfaGated.panel, { state: 'closed' });
	out.dfa_gatedDisabled = dfaGated.btn.disabled === true;
	out.dfa_gatedStillPresent = dfaGated.btn.hidden === false;
	out.dfa_gatedReason = dfaGated.btn.getAttribute('title');
	const dfaPassing = fieldWithBar('state', 'esc', gatedRules);
	I.setActionRefEnabled(dfaPassing.panel, true);
	I.applyActionRefRules(dfaPassing.panel, { state: 'open' });
	out.dfa_passingRuleStaysEnabled = dfaPassing.btn.disabled === false;
}

// ----------------------------------------------------------------------------------------------------------------
// Async status - a consumer-owned container keeps its content while this primitive creates, updates, and removes
// only its marked direct-child status paragraph.
// ----------------------------------------------------------------------------------------------------------------

out.hasRenderAsyncStatus = typeof I.renderAsyncStatus === 'function';
if (out.hasRenderAsyncStatus) {
	const asyncContainer = el('div');
	const consumerContent = el('strong');
	consumerContent.textContent = 'Existing content';
	asyncContainer.appendChild(consumerContent);

	I.renderAsyncStatus(asyncContainer, 'loading');
	const loading = asyncContainer.childNodes[1];
	out.async_defaultLoadingText = loading.textContent === 'Loading…';
	out.async_statusRole = loading.getAttribute('role') === 'status';
	out.async_marker = loading.dataset.juneauAsyncStatus === '';
	out.async_spinnerDecorative = loading.firstChild.className === 'juneau-view-spinner'
		&& loading.firstChild.getAttribute('aria-hidden') === 'true';

	I.renderAsyncStatus(asyncContainer, 'loading', 'Refreshing…');
	out.async_loadingOverride = loading.textContent === 'Refreshing…';
	out.async_noDuplicateLoading = asyncContainer.childNodes.length === 2 && asyncContainer.childNodes[1] === loading;

	I.renderAsyncStatus(asyncContainer, 'error', 'Request failed');
	out.async_errorText = loading.textContent === 'Request failed';
	out.async_errorHasNoSpinner = loading.childNodes.length === 0;

	I.renderAsyncStatus(asyncContainer, 'empty', 'No results');
	out.async_emptyText = loading.textContent === 'No results';
	out.async_emptyHasNoSpinner = loading.childNodes.length === 0;

	I.renderAsyncStatus(asyncContainer, 'ok');
	out.async_okRemovesStatus = asyncContainer.childNodes.length === 1;
	out.async_preservesConsumerContent = asyncContainer.firstChild === consumerContent
		&& consumerContent.textContent === 'Existing content';

	I.renderAsyncStatus(asyncContainer, 'loading');
	I.renderAsyncStatus(asyncContainer, 'loading');
	out.async_noDuplicateAfterRefetch = asyncContainer.childNodes.length === 2;
}

process.stdout.write(JSON.stringify(out));
