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

/*
 * dashboard-layout-fakedom.cjs - a minimal DOM for dashboard-layout.cjs: enough tree, attributes, classes, events and
 * compound selectors for the layout controller.
 */
'use strict';

function parseSel(sel) {
	const text = sel.trim();
	const tag = /^[a-zA-Z0-9]*/.exec(text)[0];
	const rest = text.slice(tag.length);
	const out = { tag: tag.toUpperCase(), classes: [], attrs: [] };
	const token = /\.([\w-]+)|\[([\w-]+)(?:="([^"]*)")?\]/y;
	let pos = 0;
	while (pos < rest.length) {
		token.lastIndex = pos;
		const x = token.exec(rest);
		if (!x) { throw new Error('fakedom: unsupported selector ' + sel); }
		if (x[1]) { out.classes.push(x[1]); }
		else { out.attrs.push([x[2], x[3]]); }
		pos = token.lastIndex;
	}
	return out;
}

// Splits a selector on whitespace that sits outside [...] (so quoted attribute values may hold spaces).
function splitChain(sel) {
	const parts = [];
	let depth = 0, cur = '';
	for (const ch of sel.trim()) {
		if (ch === '[') { depth++; }
		else if (ch === ']' && depth > 0) { depth--; }
		if (depth === 0 && /\s/.test(ch)) {
			if (cur) { parts.push(cur); }
			cur = '';
		} else { cur += ch; }
	}
	if (cur) { parts.push(cur); }
	return parts;
}

function makeDom() {
	const state = { active: null };
	class El {
		constructor(tag) {
			this.tagName = String(tag).toUpperCase();
			this.children = [];
			this.parentNode = null;
			this.attrs = {};
			this.listeners = {};
			this._text = '';
			this.style = {};
			this.clientWidth = 1200;
			this.rect = { left: 0, top: 0, width: 100, height: 50 };
		}
		get className() { return this.attrs['class'] || ''; }
		set className(v) { this.attrs['class'] = String(v); }
		get classList() {
			const list = () => this.className.split(/\s+/).filter(Boolean);
			return {
				add: (c) => { if (!list().includes(c)) this.className = list().concat(c).join(' '); },
				remove: (c) => { this.className = list().filter(x => x !== c).join(' '); },
				contains(c) { return list().includes(c); },
				toggle(c, on) {
					const has = list().includes(c), want = on === undefined ? !has : !!on;
					if (want && !has) { this.add(c); }
					if (!want && has) { this.remove(c); }
					return want;
				}
			};
		}
		get firstChild() { return this.children[0] || null; }
		get nextSibling() { if (!this.parentNode) { return null; } const a = this.parentNode.children; return a[a.indexOf(this) + 1] || null; }
		get previousSibling() { if (!this.parentNode) { return null; } const a = this.parentNode.children; return a[a.indexOf(this) - 1] || null; }
		get textContent() { return this.children.length ? this.children.map(c => c.textContent).join('') : this._text; }
		set textContent(v) { this.children.forEach(c => { c.parentNode = null; }); this.children = []; this._text = String(v); }
		setAttribute(k, v) { this.attrs[k] = String(v); }
		getAttribute(k) { return Object.hasOwn(this.attrs, k) ? this.attrs[k] : null; }
		removeAttribute(k) { delete this.attrs[k]; }
		hasAttribute(k) { return Object.hasOwn(this.attrs, k); }
		/** Live `data-*` view, like the real `dataset` (camelCase prop <-> kebab-case `data-` attribute). */
		get dataset() {
			const attr = prop => 'data-' + prop.replaceAll(/[A-Z]/g, c => '-' + c.toLowerCase());
			return new Proxy({}, {
				get: (t, prop) => (typeof prop === 'string' && this.hasAttribute(attr(prop))) ? this.attrs[attr(prop)] : undefined,
				set: (t, prop, value) => { this.setAttribute(attr(prop), value); return true; },
				deleteProperty: (t, prop) => { this.removeAttribute(attr(prop)); return true; },
				has: (t, prop) => typeof prop === 'string' && this.hasAttribute(attr(prop))
			});
		}
		get hidden() { return this.hasAttribute('hidden'); }
		appendChild(c) { return this.insertBefore(c, null); }
		insertBefore(c, ref) {
			c.remove();
			const i = ref ? this.children.indexOf(ref) : -1;
			if (i < 0) { this.children.push(c); } else { this.children.splice(i, 0, c); }
			c.parentNode = this;
			return c;
		}
		removeChild(c) { const i = this.children.indexOf(c); if (i >= 0) { this.children.splice(i, 1); } c.parentNode = null; return c; }
		remove() { if (this.parentNode) this.parentNode.removeChild(this); } // NOSONAR javascript:S7762 - this is the remove() implementation; calling remove() here would recurse
		contains(n) { for (let x = n; x; x = x.parentNode) { if (x === this) { return true; } } return false; }
		addEventListener(t, f) { this.listeners[t] = this.listeners[t] || []; this.listeners[t].push(f); }
		removeEventListener(t, f) { this.listeners[t] = (this.listeners[t] || []).filter(x => x !== f); }
		dispatch(t, props) {
			const ev = { type: t, target: this, defaultPrevented: false, preventDefault() { this.defaultPrevented = true; }, stopPropagation() {}, ...props };
			for (let n = ev.target; n; n = n.parentNode) {
				ev.currentTarget = n;
				(n.listeners[t] || []).slice().forEach(f => f(ev));
			}
			return ev;
		}
		getBoundingClientRect() { const r = this.rect; return { left: r.left, top: r.top, width: r.width, height: r.height, right: r.left + r.width, bottom: r.top + r.height }; }
		focus() { state.active = this; }
		matches(sel) {
			const s = parseSel(sel);
			if (s.tag && s.tag !== this.tagName) { return false; }
			const cl = new Set(this.className.split(/\s+/));
			if (!s.classes.every(c => cl.has(c))) { return false; }
			return s.attrs.every(a => (a[1] === undefined ? this.hasAttribute(a[0]) : this.getAttribute(a[0]) === a[1]));
		}
		querySelectorAll(sel) {
			const out = [];
			// Descendant combinators ("a b") are supported; the last compound must match the element and each earlier one an ancestor.
			const chain = splitChain(sel);
			const last = chain.pop();
			const within = (c) => {
				let a = c.parentNode;
				for (let i = chain.length - 1; i >= 0; i--) {
					while (a && a !== this.parentNode && !a.matches(chain[i])) { a = a.parentNode; }
					if (!a || a === this.parentNode) { return false; }
					a = a.parentNode;
				}
				return true;
			};
			(function walk(n) { n.children.forEach(c => { if (c.matches(last) && within(c)) { out.push(c); } walk(c); }); })(this);
			return out;
		}
		querySelector(sel) { return this.querySelectorAll(sel)[0] || null; }
	}
	const doc = {
		listeners: {},
		hidden: false,
		createElement(t) { return new El(t); },
		addEventListener(t, f) { doc.listeners[t] = doc.listeners[t] || []; doc.listeners[t].push(f); },
		removeEventListener(t, f) { doc.listeners[t] = (doc.listeners[t] || []).filter(x => x !== f); },
		fire(t, props) { (doc.listeners[t] || []).slice().forEach(f => f({ type: t, ...props })); },
		count(t) { return (doc.listeners[t] || []).length; },
		get activeElement() { return state.active; }
	};
	return { El, doc, el(t, cls) { const e = new El(t); if (cls) { e.className = cls; } return e; } };
}

module.exports = { makeDom };
