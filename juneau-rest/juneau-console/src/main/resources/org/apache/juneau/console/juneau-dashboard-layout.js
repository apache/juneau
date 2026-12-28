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
 * juneau-dashboard-layout.js - per-viewer layout editing for a console dashboard (contract.dashboard.editable).  It is
 * added to a page only by a dashboard that opts in, and loads after juneau-dashboard.js, which hands it the built grid
 * and rail.  A dashboard that does not opt in never requests this file.
 *
 *   JuneauConsole.dashboardLayout.attach(ctx)
 *
 * All DOM is built with createElement, textContent and setAttribute.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const tn = (id, n, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; if (S) { return S.tn(id, n, fb, p); } let s = fb; if (Object(fb) === fb) { s = n === 1 ? fb.one : fb.other; } return subst(s, { count: n, ...p }); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = (window.JuneauConsole = window.JuneauConsole || {});
	if (NS.dashboardLayout) return;

	const MAX_PAYLOAD = 4096;

	function isObj(v) { return v !== null && typeof v === "object" && !Array.isArray(v); }

	// ---------------------------------------------------------------- model (pure, no DOM)

	/** The author's arrangement, read from the contract's dashboard object. */
	function authoredFrom(d) {
		const rail = (d.rail && d.rail.sections) || [];
		return {
			grid: d.grid || 2,
			version: d.layoutVersion || 1,
			panels: (d.panels || []).map(function (p) { return { id: p.card, span: p.span || 1, required: !!p.required }; }),
			rail: rail.map(function (s) { return s.id || s.card; })
		};
	}

	function authoredLayout(a) {
		return {
			panels: a.panels.map(function (p) { return { id: p.id, span: p.span, hidden: false }; }),
			rail: a.rail.slice()
		};
	}

	function copy(l) {
		return { panels: l.panels.map(function (p) { return { id: p.id, span: p.span, hidden: !!p.hidden }; }), rail: l.rail.slice() };
	}

	function sameLayout(x, y) { return JSON.stringify(copy(x)) === JSON.stringify(copy(y)); }

	/** An integer span from 1 to grid; anything else gives the fallback. */
	function clampSpan(v, grid, fallback) {
		if (typeof v !== "number" || !Number.isInteger(v)) return fallback;
		return Math.max(1, Math.min(grid, v));
	}

	/**
	 * Merges a saved layout over the authored one.  Returns {layout, discard, customized}; discard is true when the
	 * saved layout belongs to another layout version and should be deleted.
	 */
	function resolveLayout(a, saved) {
		const base = authoredLayout(a);
		const keep = function (discard) { return { layout: base, discard: discard, customized: false }; };
		if (!isObj(saved)) return keep(false);
		if (saved.v !== a.version) return keep(true);
		if (!Array.isArray(saved.panels)) return keep(false);
		if (saved.rail !== undefined && !Array.isArray(saved.rail)) return keep(false);
		const byId = {};
		a.panels.forEach(function (p) { byId[p.id] = p; });
		const seen = {};
		const panels = [];
		saved.panels.forEach(function (s) {
			if (!isObj(s) || !Object.prototype.hasOwnProperty.call(byId, s.id) || seen[s.id]) return;
			seen[s.id] = true;
			const au = byId[s.id];
			panels.push({ id: s.id, span: clampSpan(s.span, a.grid, au.span), hidden: au.required ? false : s.hidden === true });
		});
		a.panels.forEach(function (p) { if (!seen[p.id]) panels.push({ id: p.id, span: p.span, hidden: false }); });
		const known = {};
		a.rail.forEach(function (id) { known[id] = true; });
		const rail = [];
		const railSeen = {};
		(saved.rail || []).forEach(function (id) {
			if (typeof id === "string" && known[id] && !railSeen[id]) { railSeen[id] = true; rail.push(id); }
		});
		a.rail.forEach(function (id) { if (!railSeen[id]) rail.push(id); });
		const layout = { panels: panels, rail: rail };
		return { layout: layout, discard: false, customized: !sameLayout(layout, base) };
	}

	function allMounted() { return true; }

	/** The panels a viewer can see and place: not hidden, and (when a predicate is given) their host mounted. */
	function visibleIds(l, mounted) {
		const m = mounted || allMounted;
		return l.panels.filter(function (p) { return !p.hidden && m(p.id); }).map(function (p) { return p.id; });
	}

	function positionOf(l, id, mounted) {
		const v = visibleIds(l, mounted);
		const i = v.indexOf(id);
		return i < 0 ? null : { pos: i, count: v.length };
	}

	/**
	 * Moves panel id so it sits before the slot-th other visible panel (slot at or past the count means the end).  A
	 * panel whose host never mounted is not counted.  Returns a new layout, or null when nothing would change.  This is
	 * the one reorder primitive: the buttons, and the drop handler, all call it.
	 */
	function moveToSlot(l, id, slot, mounted) {
		const m = mounted || allMounted;
		const from = l.panels.findIndex(function (p) { return p.id === id; });
		if (from < 0 || l.panels[from].hidden || !m(id)) return null;
		const next = copy(l);
		const entry = next.panels.splice(from, 1)[0];
		const others = next.panels.filter(function (p) { return !p.hidden && m(p.id); });
		if (slot >= others.length) next.panels.push(entry);
		else next.panels.splice(next.panels.indexOf(others[Math.max(0, slot)]), 0, entry);
		return sameLayout(l, next) ? null : next;
	}

	/** One step earlier (dir -1) or later (dir 1) among the visible panels. */
	function movePanel(l, id, dir, mounted) {
		const at = positionOf(l, id, mounted);
		if (!at) return null;
		const to = at.pos + dir;
		if (to < 0 || to >= at.count) return null;
		return moveToSlot(l, id, dir < 0 ? at.pos - 1 : at.pos + 1, mounted);
	}

	function changeSpan(l, id, delta, grid) {
		const i = l.panels.findIndex(function (p) { return p.id === id; });
		if (i < 0) return null;
		const to = Math.max(1, Math.min(grid, l.panels[i].span + delta));
		if (to === l.panels[i].span) return null;
		const next = copy(l);
		next.panels[i].span = to;
		return next;
	}

	function setSpan(l, id, span, grid) {
		const i = l.panels.findIndex(function (p) { return p.id === id; });
		if (i < 0) return null;
		const to = Math.max(1, Math.min(grid, span));
		if (to === l.panels[i].span) return null;
		const next = copy(l);
		next.panels[i].span = to;
		return next;
	}

	function hidePanel(l, id, requiredIds) {
		const i = l.panels.findIndex(function (p) { return p.id === id; });
		if (i < 0 || l.panels[i].hidden || requiredIds.indexOf(id) >= 0) return null;
		const next = copy(l);
		next.panels[i].hidden = true;
		return next;
	}

	function restorePanel(l, id) {
		const i = l.panels.findIndex(function (p) { return p.id === id; });
		if (i < 0 || !l.panels[i].hidden) return null;
		const next = copy(l);
		next.panels[i].hidden = false;
		return next;
	}

	function railToSlot(l, id, slot, mounted) {
		const m = mounted || allMounted;
		const from = l.rail.indexOf(id);
		if (from < 0 || !m(id)) return null;
		const next = copy(l);
		next.rail.splice(from, 1);
		const others = next.rail.filter(m);
		if (slot >= others.length) next.rail.push(id);
		else next.rail.splice(next.rail.indexOf(others[Math.max(0, slot)]), 0, id);
		return sameLayout(l, next) ? null : next;
	}

	function moveRail(l, id, dir, mounted) {
		const list = l.rail.filter(mounted || allMounted);
		const at = list.indexOf(id);
		const to = at + dir;
		if (at < 0 || to < 0 || to >= list.length) return null;
		return railToSlot(l, id, dir < 0 ? at - 1 : at + 1, mounted);
	}

	/**
	 * Which slot a pointer at (x, y) means, given the rects of the other items in order.  The grid reads left to
	 * right, top to bottom; a vertical list (the rail) splits each item at its middle.
	 */
	function slotAt(rects, x, y, vertical) {
		for (let i = 0; i < rects.length; i++) {
			const r = rects[i];
			if (vertical) {
				if (y < r.top + r.height / 2) return i;
			} else {
				if (y < r.top) return i;
				if (y <= r.top + r.height && x < r.left + r.width / 2) return i;
			}
		}
		return rects.length;
	}

	// ---------------------------------------------------------------- controller

	const SAVE_DELAY = 500;
	const KEY = "layout";
	const ACTIONS = ["toggle", "reset", "undo", "earlier", "later", "wider", "narrower", "hide", "restore", "rail-up", "rail-down"];

	function make(doc, tag, cls, text) {
		const e = doc.createElement(tag);
		if (cls) e.className = cls;
		if (text !== undefined) e.textContent = text;
		return e;
	}

	function button(doc, label, act, id, cls) {
		const b = make(doc, "button", "jc-dash-btn" + (cls ? " " + cls : ""), label);
		b.setAttribute("type", "button");
		b.setAttribute("data-act", act);
		if (id !== undefined) b.setAttribute("data-id", id);
		return b;
	}

	/** The UTF-8 size of a string, the measure the payload cap is stated in. */
	function byteLength(text) {
		let n = 0;
		for (let i = 0; i < text.length; i++) {
			const c = text.charCodeAt(i);
			if (c < 0x80) n += 1;
			else if (c < 0x800) n += 2;
			else if (c >= 0xD800 && c <= 0xDBFF) { n += 4; i++; }
			else n += 3;
		}
		return n;
	}

	/** Runs a store call; the store is a convenience, so a throwing one is treated as an absent one. */
	function guarded(fn) {
		try {
			return fn();
		} catch (e) { // NOSONAR javascript:S2486 -- an unusable store only means the layout will not be saved
			return undefined;
		}
	}

	/** True when the page-state store keeps what it is given; the store itself stays silent when it cannot. */
	function storageWorks(store) {
		const probe = "layout-probe";
		const token = String(Date.now()) + String(Math.random());
		try {
			store.set(probe, { t: token });
			const back = store.get(probe);
			store.remove(probe);
			return !!back && back.t === token;
		} catch (e) { // NOSONAR javascript:S2486 -- an unusable store only means the layout will not be saved
			return false;
		}
	}

	function attach(ctx) {
		const doc = ctx.doc;
		const parts = ctx.parts;
		const dash = ctx.dash;
		const store = ctx.store;
		const authored = authoredFrom(dash);
		const authoredBase = authoredLayout(authored);
		const requiredIds = authored.panels.filter(function (p) { return p.required; }).map(function (p) { return p.id; });
		const cells = {};
		(parts.cells || []).forEach(function (c) { if (c.host) cells[c.spec.card] = c; });
		const sections = {};
		const panelMounted = function (id) { return !!cells[id]; };
		const sectionMounted = function (id) { return !!sections[id]; };
		(parts.sections || []).forEach(function (s) { sections[s.spec.id || s.spec.card] = s; });
		const railAnchor = parts.sections && parts.sections.length ? parts.sections[0].el.previousSibling : null;
		const st = { layout: authoredBase, editing: false, undo: null, timer: 0, dirty: false };

		// The saved layout is read once, here, when the script attaches.  A change another tab saves afterwards is not
		// picked up until this page reloads, and the next save from this page replaces it.
		function load() {
			const raw = guarded(function () { return store.get(KEY); });
			if (raw === undefined || raw === null) return;
			if (byteLength(JSON.stringify(raw)) > MAX_PAYLOAD) { guarded(function () { store.remove(KEY); }); return; }
			const saved = ctx.sanitize(raw);
			const r = resolveLayout(authored, saved);
			if (saved === null || r.discard) guarded(function () { store.remove(KEY); });
			st.layout = r.layout;
		}

		function persistNow() {
			if (st.timer) { window.clearTimeout(st.timer); st.timer = 0; }
			if (!st.dirty) return;
			st.dirty = false;
			if (sameLayout(authoredBase, st.layout)) { guarded(function () { store.remove(KEY); }); return; }
			const payload = { v: authored.version, panels: st.layout.panels, rail: st.layout.rail };
			if (byteLength(JSON.stringify(payload)) > MAX_PAYLOAD) { guarded(function () { store.remove(KEY); }); return; }
			guarded(function () { store.set(KEY, payload); });
		}

		function schedule() {
			st.dirty = true;
			if (st.timer) window.clearTimeout(st.timer);
			st.timer = window.setTimeout(persistNow, SAVE_DELAY);
		}

		function applyDom() {
			const grid = parts.grid;
			let prev = null;
			st.layout.panels.forEach(function (p) {
				const c = cells[p.id];
				if (!c) return;
				const el = c.el;
				const want = prev ? prev.nextSibling : grid.firstChild;
				if (el.parentNode !== grid || want !== el) grid.insertBefore(el, want);
				el.setAttribute("data-span", String(p.span));
				if (p.hidden) el.setAttribute("hidden", ""); else el.removeAttribute("hidden");
				prev = el;
			});
			let rprev = null;
			st.layout.rail.forEach(function (id) {
				const s = sections[id];
				if (!s) return;
				const want = rprev ? rprev.nextSibling : (railAnchor ? railAnchor.nextSibling : parts.rail.firstChild);
				if (s.el.parentNode !== parts.rail || want !== s.el) parts.rail.insertBefore(s.el, want);
				rprev = s.el;
			});
		}

		load();
		applyDom();

		const isNarrow = ctx.isNarrow || function () { const w = parts.root.clientWidth; return w > 0 && w < 900; };
		const pressed = { key: "" };
		let toggleBtn = null;
		let storageOk = null;
		let banner = null;

		function titleOf(id) {
			const c = cells[id];
			const t = c ? cardTitle(c.host) : null;
			if (t && t.textContent) return t.textContent;
			const s = sections[id];
			if (s) { const lg = s.el.querySelector ? s.el.querySelector("legend") : null; if (lg && lg.textContent) return lg.textContent; }
			return id;
		}

		/** The card's own title: its direct .jc-card-title child, so a card nested inside it cannot lend its title. */
		function cardTitle(host) {
			const kids = host.children || [];
			for (let i = 0; i < kids.length; i++) if (kids[i].matches && kids[i].matches(".jc-card-title")) return kids[i];
			return null;
		}

		// A region of its own, so a message cannot be dropped by (or drop) the dashboard's status announcements.  Clearing
		// first and writing on the next turn makes a repeated message announce again.
		const live = make(doc, "span", "jc-dash-layout-live");
		live.setAttribute("aria-live", "polite");
		parts.header.appendChild(live);
		let announceTimer = 0;
		function announce(msg) {
			live.textContent = "";
			if (announceTimer) window.clearTimeout(announceTimer);
			announceTimer = window.setTimeout(function () {
				announceTimer = 0;
				live.textContent = msg;
			}, 0);
		}

		function restoreFocus() {
			if (!pressed.key) return;
			const k = pressed.key.split(":");
			const found = Array.prototype.slice.call(parts.root.querySelectorAll("button[data-act=\"" + k[0] + "\"]")).filter(function (b) { return b.getAttribute("data-id") === k[1]; })[0];
			if (found) found.focus();
		}

		/** Applies a changed layout: DOM, debounced save, button state, announcement, then focus back on the pressed button. */
		function commit(next, key, messageFn) {
			if (!next) return;
			st.layout = next;
			st.undo = null;
			showResetNote(false);
			pressed.key = key || "";
			applyDom();
			schedule();
			refresh();
			syncNote();
			if (messageFn) announce(messageFn());
			restoreFocus();
		}

		function spansMessage(id) { return t("juneau.dashboard.layout.spans", "{title} now spans {span} of {columns} columns", { title: titleOf(id), span: spanOf(id), columns: authored.grid }); }

		function spanOf(id) { return st.layout.panels.filter(function (p) { return p.id === id; })[0].span; }

		function act(name, id) {
			const k = name + ":" + id;
			if (name === "earlier" || name === "later") {
				commit(movePanel(st.layout, id, name === "earlier" ? -1 : 1, panelMounted), k, function () {
					const at = positionOf(st.layout, id, panelMounted);
					return t("juneau.dashboard.layout.movedTo", "{title} moved to position {position} of {total}", { title: titleOf(id), position: at.pos + 1, total: at.count });
				});
			} else if (name === "wider" || name === "narrower") {
				commit(changeSpan(st.layout, id, name === "wider" ? 1 : -1, authored.grid), k, function () {
					return spansMessage(id);
				});
			} else if (name === "rail-up" || name === "rail-down") {
				commit(moveRail(st.layout, id, name === "rail-up" ? -1 : 1, sectionMounted), k, function () {
					const list = st.layout.rail.filter(sectionMounted);
					return t("juneau.dashboard.layout.movedTo", "{title} moved to position {position} of {total}", { title: titleOf(id), position: list.indexOf(id) + 1, total: list.length });
				});
			} else if (name === "hide") {
				const before = visibleNeighbour(id);
				const next = hidePanel(st.layout, id, requiredIds);
				commit(next, "", function () {
					const n = hiddenCount();
					return tn("juneau.dashboard.layout.hidden", n, { one: "{title} hidden. {count} hidden panel", other: "{title} hidden. {count} hidden panels" }, { title: titleOf(id) });
				});
				if (next) focusAfterHide(before);
			} else if (name === "restore") {
				commit(restorePanel(st.layout, id), "earlier:" + id, function () { return t("juneau.dashboard.layout.restoredPanel", "{title} restored", { title: titleOf(id) }); });
			} else if (name === "reset") {
				reset();
			} else if (name === "undo") {
				undo();
			}
		}

		function hiddenCount() { return st.layout.panels.filter(function (p) { return p.hidden && cells[p.id]; }).length; }

		function visibleNeighbour(id) {
			const v = visibleIds(st.layout, panelMounted);
			const i = v.indexOf(id);
			return v[i + 1] || v[i - 1] || null;
		}

		function focusAfterHide(neighbour) {
			if (neighbour) {
				const c = cells[neighbour];
				const first = c && c.overlay ? c.overlay.querySelector("button") : null;
				if (first) { first.focus(); return; }
			}
			const h = banner ? banner.querySelector("h3") : null;
			if (h) h.focus();
		}

		function showResetNote(on) {
			const n = banner ? banner.querySelector(".jc-dash-reset-note") : null;
			if (!n) return;
			if (on) n.removeAttribute("hidden"); else n.setAttribute("hidden", "");
		}

		/** Back to the authored arrangement at once; while editing, Undo stays available until the next edit. */
		function reset() {
			if (sameLayout(authoredBase, st.layout)) return;
			const prev = st.layout;
			st.layout = authoredLayout(authored);
			st.dirty = false;
			if (st.timer) { window.clearTimeout(st.timer); st.timer = 0; }
			guarded(function () { store.remove(KEY); });
			applyDom();
			if (st.editing) {
				st.undo = prev;
				refresh();
				showResetNote(true);
				announce(t("juneau.dashboard.layout.resetUndo", "Layout reset. Undo available"));
			} else {
				announce(t("juneau.dashboard.layout.resetDone", "Layout reset"));
			}
			syncNote();
			// The header note that held the pressed button is gone now; focus moves to the toggle that stays.
			if (!st.editing && toggleBtn) toggleBtn.focus();
		}

		function undo() {
			if (!st.undo) return;
			st.layout = st.undo;
			st.undo = null;
			applyDom();
			st.dirty = true;
			persistNow();
			refresh();
			showResetNote(false);
			announce(t("juneau.dashboard.layout.restored", "Layout restored"));
			syncNote();
		}

		function buildControls() {
			Object.keys(cells).forEach(function (id) {
				const c = cells[id];
				const g = make(doc, "div", "jc-dash-edit");
				g.setAttribute("role", "group");
				g.setAttribute("aria-label", titleOf(id));
				const grip = make(doc, "span", "jc-dash-grip");
				grip.setAttribute("aria-hidden", "true");
				g.appendChild(grip);
				g.appendChild(button(doc, t("juneau.dashboard.layout.earlierButton", "Earlier"), "earlier", id));
				g.appendChild(button(doc, t("juneau.dashboard.layout.laterButton", "Later"), "later", id));
				g.appendChild(button(doc, t("juneau.dashboard.layout.widerButton", "Wider"), "wider", id));
				g.appendChild(button(doc, t("juneau.dashboard.layout.narrowerButton", "Narrower"), "narrower", id));
				if (requiredIds.indexOf(id) < 0) g.appendChild(button(doc, t("juneau.dashboard.layout.hideButton", "Hide"), "hide", id));
				const edge = make(doc, "span", "jc-dash-edge");
				edge.setAttribute("aria-hidden", "true");
				g.appendChild(edge);
				c.el.appendChild(g);
				c.host.setAttribute("inert", "");
				c.overlay = g;
			});
			Object.keys(sections).forEach(function (id) {
				const s = sections[id];
				const g = make(doc, "div", "jc-dash-edit jc-dash-edit-section");
				g.setAttribute("role", "group");
				g.setAttribute("aria-label", titleOf(id));
				const grip = make(doc, "span", "jc-dash-grip");
				grip.setAttribute("aria-hidden", "true");
				g.appendChild(grip);
				g.appendChild(button(doc, t("juneau.dashboard.layout.upButton", "Up"), "rail-up", id));
				g.appendChild(button(doc, t("juneau.dashboard.layout.downButton", "Down"), "rail-down", id));
				s.el.appendChild(g);
				s.overlay = g;
			});
		}

		function destroyControls() {
			Object.keys(cells).forEach(function (id) { const c = cells[id]; if (c.overlay) { c.overlay.remove(); c.overlay = null; } c.host.removeAttribute("inert"); });
			Object.keys(sections).forEach(function (id) { const s = sections[id]; if (s.overlay) { s.overlay.remove(); s.overlay = null; } });
		}

		function setLabel(b, label, disabled, why) {
			b.setAttribute("aria-label", disabled ? t("juneau.dashboard.layout.disabledLabel", "{label}, {reason}", { label: label, reason: why }) : label);
			if (disabled) b.setAttribute("aria-disabled", "true"); else b.setAttribute("aria-disabled", "false");
		}

		function refresh() {
			if (!st.editing) return;
			const narrow = isNarrow();
			st.layout.panels.forEach(function (p) {
				const c = cells[p.id];
				if (!c || !c.overlay) return;
				const at = positionOf(st.layout, p.id, panelMounted);
				const name = titleOf(p.id);
				const q = function (a) { return c.overlay.querySelector("button[data-act=\"" + a + "\"]"); };
				setLabel(q("earlier"), t("juneau.dashboard.layout.moveEarlier", "Move {title} earlier", { title: name }), !at || at.pos === 0, t("juneau.dashboard.layout.alreadyFirst", "already first"));
				setLabel(q("later"), t("juneau.dashboard.layout.moveLater", "Move {title} later", { title: name }), !at || at.pos === at.count - 1, t("juneau.dashboard.layout.alreadyLast", "already last"));
				setLabel(q("wider"), t("juneau.dashboard.layout.makeWider", "Make {title} wider", { title: name }), narrow || p.span >= authored.grid, narrow ? t("juneau.dashboard.layout.widthNarrow", "width applies on wider screens") : t("juneau.dashboard.layout.alreadyWidest", "already the widest"));
				setLabel(q("narrower"), t("juneau.dashboard.layout.makeNarrower", "Make {title} narrower", { title: name }), narrow || p.span <= 1, narrow ? t("juneau.dashboard.layout.widthNarrow", "width applies on wider screens") : t("juneau.dashboard.layout.alreadyNarrowest", "already the narrowest"));
				const hide = q("hide");
				if (hide) hide.setAttribute("aria-label", t("juneau.dashboard.layout.hideTitle", "Hide {title}", { title: name }));
			});
			const railList = st.layout.rail.filter(sectionMounted);
			railList.forEach(function (id, i) {
				const s = sections[id];
				if (!s || !s.overlay) return;
				const name = titleOf(id);
				setLabel(s.overlay.querySelector("button[data-act=\"rail-up\"]"), t("juneau.dashboard.layout.moveUp", "Move {title} up", { title: name }), i === 0, t("juneau.dashboard.layout.alreadyFirst", "already first"));
				setLabel(s.overlay.querySelector("button[data-act=\"rail-down\"]"), t("juneau.dashboard.layout.moveDown", "Move {title} down", { title: name }), i === railList.length - 1, t("juneau.dashboard.layout.alreadyLast", "already last"));
			});
			const tray = banner ? banner.querySelector(".jc-dash-tray") : null;
			if (tray) {
				Array.prototype.slice.call(tray.children).forEach(function (c) { if (c.matches("button")) c.remove(); });
				const hid = st.layout.panels.filter(function (p) { return p.hidden && cells[p.id]; });
				hid.forEach(function (p) { tray.appendChild(button(doc, t("juneau.dashboard.layout.restoreTitle", "Restore {title}", { title: titleOf(p.id) }), "restore", p.id)); });
				if (hid.length) tray.removeAttribute("hidden"); else tray.setAttribute("hidden", "");
			}
			if (banner) {
				const note = banner.querySelector(".jc-dash-note-narrow");
				if (note) { if (narrow) note.removeAttribute("hidden"); else note.setAttribute("hidden", ""); }
			}
		}

		function buildBanner() {
			banner = make(doc, "div", "jc-dash-edit-banner");
			banner.setAttribute("role", "region");
			banner.setAttribute("aria-label", t("juneau.dashboard.layout.layoutEditing", "Layout editing"));
			const h = make(doc, "h3", "jc-dash-edit-title", t("juneau.dashboard.layout.editing", "Editing layout"));
			h.setAttribute("tabindex", "-1");
			banner.appendChild(h);
			banner.appendChild(make(doc, "p", "jc-dash-edit-help", t("juneau.dashboard.layout.help", "Drag a panel by its handle, or use the buttons on each panel. Your layout is saved in this browser.")));
			const narrow = make(doc, "p", "jc-dash-note jc-dash-note-narrow", t("juneau.dashboard.layout.widthNote", "Width applies on wider screens."));
			narrow.setAttribute("hidden", "");
			banner.appendChild(narrow);
			const sto = make(doc, "p", "jc-dash-note jc-dash-note-storage", t("juneau.dashboard.layout.notSaved", "Layout won't be saved in this browser."));
			if (storageOk === null) storageOk = storageWorks(store);
			if (storageOk) sto.setAttribute("hidden", "");
			banner.appendChild(sto);
			const tray = make(doc, "div", "jc-dash-tray");
			tray.setAttribute("role", "group");
			tray.setAttribute("aria-label", t("juneau.dashboard.layout.hiddenPanels", "Hidden panels"));
			tray.appendChild(make(doc, "span", "jc-dash-tray-label", t("juneau.dashboard.layout.hiddenPanels", "Hidden panels")));
			banner.appendChild(tray);
			const bar = make(doc, "div", "jc-dash-edit-actions");
			bar.appendChild(button(doc, t("juneau.dashboard.layout.resetLayout", "Reset layout"), "reset", undefined, "jc-dash-link"));
			bar.appendChild(button(doc, t("juneau.dashboard.layout.done", "Done"), "toggle", undefined, "jc-dash-done"));
			banner.appendChild(bar);
			const resetNote = make(doc, "p", "jc-dash-reset-note");
			resetNote.setAttribute("hidden", "");
			resetNote.appendChild(make(doc, "span", "", t("juneau.dashboard.layout.resetNote", "Layout reset.")));
			resetNote.appendChild(button(doc, t("juneau.dashboard.layout.undo", "Undo"), "undo", undefined, "jc-dash-link"));
			banner.appendChild(resetNote);
			parts.root.insertBefore(banner, parts.body);
		}

		function setEditing(on) {
			if (st.editing === on) return;
			st.editing = on;
			toggleBtn.setAttribute("aria-pressed", on ? "true" : "false");
			toggleBtn.textContent = on ? t("juneau.dashboard.layout.done", "Done") : t("juneau.dashboard.layout.editLayout", "Edit layout");
			if (on) {
				parts.root.classList.add("is-editing");
				buildControls();
				buildBanner();
				refresh();
				announce(t("juneau.dashboard.layout.editing", "Editing layout"));
				const heading = banner.querySelector("h3");
				if (heading) heading.focus();
			} else {
				persistNow();
				st.undo = null;
				parts.root.classList.remove("is-editing");
				destroyControls();
				if (banner) { banner.remove(); banner = null; }
				toggleBtn.focus();
			}
			syncNote();
		}

		function syncNote() {
			const on = !st.editing && !sameLayout(authoredBase, st.layout);
			if (on) customized.removeAttribute("hidden"); else customized.setAttribute("hidden", "");
		}

		toggleBtn = button(doc, t("juneau.dashboard.layout.editLayout", "Edit layout"), "toggle", undefined, "jc-dash-layout-toggle");
		toggleBtn.setAttribute("aria-pressed", "false");
		parts.header.appendChild(toggleBtn);
		const customized = make(doc, "span", "jc-dash-customized");
		customized.setAttribute("hidden", "");
		customized.appendChild(make(doc, "span", "", t("juneau.dashboard.layout.customized", "Layout customized")));
		customized.appendChild(button(doc, t("juneau.dashboard.layout.resetLayout", "Reset layout"), "reset", undefined, "jc-dash-link"));
		parts.header.insertBefore(customized, toggleBtn);
		syncNote();

		// Only the controls this script builds react: the toggle, the header note, the banner and the per-item overlays.
		function ownControl(b) {
			for (let n = b; n && n !== parts.root; n = n.parentNode) {
				if (n === toggleBtn || n === customized || n === banner || (n.matches && n.matches(".jc-dash-edit"))) return true;
			}
			return false;
		}

		parts.root.addEventListener("click", function (e) {
			let b = e.target;
			while (b && b !== parts.root && !(b.getAttribute && b.getAttribute("data-act"))) b = b.parentNode;
			if (!b || b === parts.root || !b.getAttribute || !ownControl(b)) return;
			const name = b.getAttribute("data-act");
			if (ACTIONS.indexOf(name) < 0) return;
			if (b.getAttribute("aria-disabled") === "true") return;
			if (name === "toggle") setEditing(!st.editing);
			else act(name, b.getAttribute("data-id"));
		});

		const drag = { kind: "", id: "", slot: -1, dropped: false, marker: null };

		function itemOf(node, cls) {
			for (let n = node; n && n !== parts.root; n = n.parentNode) if (n.matches && n.matches(cls)) return n;
			return null;
		}

		function idOfCell(el) { return Object.keys(cells).filter(function (id) { return cells[id].el === el; })[0] || null; }
		function idOfSection(el) { return Object.keys(sections).filter(function (id) { return sections[id].el === el; })[0] || null; }

		function clearDrag() {
			if (drag.marker) { drag.marker.remove(); drag.marker = null; }
			const c = drag.kind === "panel" ? cells[drag.id] : sections[drag.id];
			if (c) { c.el.classList.remove("is-dragging"); c.el.removeAttribute("draggable"); }
			drag.kind = ""; drag.id = ""; drag.slot = -1;
		}

		function othersRects(kind) {
			if (kind === "panel") {
				return st.layout.panels.filter(function (p) { return !p.hidden && p.id !== drag.id && cells[p.id]; }).map(function (p) { return cells[p.id].el.getBoundingClientRect(); });
			}
			return st.layout.rail.filter(function (id) { return id !== drag.id && sections[id]; }).map(function (id) { return sections[id].el.getBoundingClientRect(); });
		}

		function showMarker(kind, slot, rects, zone) {
			if (!drag.marker) { drag.marker = make(doc, "div", kind === "panel" ? "jc-dash-drop" : "jc-dash-drop jc-dash-drop-row"); drag.marker.setAttribute("aria-hidden", "true"); zone.appendChild(drag.marker); }
			const z = zone.getBoundingClientRect();
			const m = drag.marker;
			if (kind === "panel") {
				const at = slot < rects.length ? rects[slot] : rects[rects.length - 1];
				const x = slot < rects.length ? at.left : at.left + at.width;
				m.style.left = Math.round(x - z.left) + "px";
				m.style.top = Math.round(at.top - z.top) + "px";
				m.style.height = Math.round(at.height) + "px";
			} else {
				const at = slot < rects.length ? rects[slot] : rects[rects.length - 1];
				const y = slot < rects.length ? at.top : at.top + at.height;
				m.style.left = "0px";
				m.style.top = Math.round(y - z.top) + "px";
				m.style.width = Math.round(z.width) + "px";
			}
		}

		function slotFor(kind, e) {
			const rects = othersRects(kind);
			return { slot: slotAt(rects, e.clientX, e.clientY, kind === "section"), rects: rects };
		}

		// The grip arms dragging for one press only, so card content keeps its normal pointer behaviour.
		function arm(e) {
			const g = e.target;
			if (!st.editing || !g.matches || !g.matches(".jc-dash-grip")) return;
			const cell = itemOf(g, ".jc-dash-panel") || itemOf(g, ".jc-dash-section");
			if (cell) cell.setAttribute("draggable", "true");
		}
		function disarm(e) {
			const g = e.target;
			if (!g || !g.matches || !g.matches(".jc-dash-grip")) return;
			const cell = itemOf(g, ".jc-dash-panel") || itemOf(g, ".jc-dash-section");
			if (cell && !drag.kind) cell.removeAttribute("draggable");
		}
		parts.root.addEventListener("pointerdown", arm);
		parts.root.addEventListener("mousedown", arm);
		parts.root.addEventListener("pointerup", disarm);
		parts.root.addEventListener("pointercancel", disarm);

		parts.root.addEventListener("dragstart", function (e) {
			const panel = itemOf(e.target, ".jc-dash-panel");
			const section = panel ? null : itemOf(e.target, ".jc-dash-section");
			const el = panel || section;
			if (!st.editing || !el || el.getAttribute("draggable") !== "true") { e.preventDefault(); return; }
			drag.kind = panel ? "panel" : "section";
			drag.id = panel ? idOfCell(el) : idOfSection(el);
			drag.dropped = false;
			el.classList.add("is-dragging");
			if (e.dataTransfer) { e.dataTransfer.setData("text/plain", drag.id); e.dataTransfer.effectAllowed = "move"; }
		});

		function over(kind, zone) {
			zone.addEventListener("dragover", function (e) {
				if (drag.kind !== kind) return; // the other zone's item: not a drop target
				e.preventDefault();
				if (e.dataTransfer) e.dataTransfer.dropEffect = "move";
				const s = slotFor(kind, e);
				drag.slot = s.slot;
				if (s.rects.length) showMarker(kind, s.slot, s.rects, zone);
			});
			zone.addEventListener("dragleave", function (e) {
				if (drag.kind !== kind || (e.relatedTarget && zone.contains(e.relatedTarget))) return;
				if (drag.marker) { drag.marker.remove(); drag.marker = null; }
			});
			zone.addEventListener("drop", function (e) {
				if (drag.kind !== kind) return;
				e.preventDefault();
				const s = slotFor(kind, e);
				drag.dropped = true;
				const id = drag.id;
				if (kind === "panel") {
					commit(moveToSlot(st.layout, id, s.slot, panelMounted), "", function () {
						const at = positionOf(st.layout, id, panelMounted);
						return t("juneau.dashboard.layout.movedTo", "{title} moved to position {position} of {total}", { title: titleOf(id), position: at.pos + 1, total: at.count });
					});
				} else {
					commit(railToSlot(st.layout, id, s.slot, sectionMounted), "", function () {
						const list = st.layout.rail.filter(sectionMounted);
						return t("juneau.dashboard.layout.movedTo", "{title} moved to position {position} of {total}", { title: titleOf(id), position: list.indexOf(id) + 1, total: list.length });
					});
				}
			});
		}
		over("panel", parts.grid);
		if (parts.rail) over("section", parts.rail); // a dashboard without a rail has no section zone

		parts.root.addEventListener("dragend", function () {
			if (!drag.kind) return;
			const dropped = drag.dropped;
			clearDrag();
			if (!dropped) announce(t("juneau.dashboard.layout.moveCancelled", "Move cancelled"));
		});

		const rs = { id: "", x0: 0, start: 0, unit: 0, span: 0, active: false };

		// Escape is heard on the document: during a press the focus is usually outside the dashboard.
		function onResizeKey(e) { if (e.key === "Escape") endResize(false); }

		function endResize(commitIt) {
			if (!rs.active) return;
			rs.active = false;
			doc.removeEventListener("keydown", onResizeKey);
			const c = cells[rs.id];
			if (!commitIt) {
				c.el.setAttribute("data-span", String(rs.start));
				announce(t("juneau.dashboard.layout.resizeCancelled", "Resize cancelled"));
				return;
			}
			const next = setSpan(st.layout, rs.id, rs.span, authored.grid);
			if (next) {
				commit(next, "", function () { return spansMessage(rs.id); });
			} else {
				c.el.setAttribute("data-span", String(rs.start));
			}
		}

		parts.root.addEventListener("pointerdown", function (e) {
			if (!st.editing || isNarrow()) return;
			const edge = e.target;
			if (!edge.matches || !edge.matches(".jc-dash-edge")) return;
			const cell = itemOf(edge, ".jc-dash-panel");
			const id = cell ? idOfCell(cell) : null;
			if (!id) return;
			e.preventDefault();
			const start = spanOf(id);
			doc.addEventListener("keydown", onResizeKey);
			rs.id = id; rs.x0 = e.clientX; rs.start = start; rs.span = start; rs.active = true;
			rs.unit = Math.max(1, cell.getBoundingClientRect().width / start);
			if (edge.setPointerCapture && e.pointerId !== undefined) edge.setPointerCapture(e.pointerId);
		});
		parts.root.addEventListener("pointermove", function (e) {
			if (!rs.active) return;
			const to = Math.max(1, Math.min(authored.grid, Math.round(rs.start + (e.clientX - rs.x0) / rs.unit)));
			rs.span = to;
			cells[rs.id].el.setAttribute("data-span", String(to));
		});
		parts.root.addEventListener("pointerup", function () { endResize(true); });
		parts.root.addEventListener("pointercancel", function () { endResize(false); });

		// The width buttons depend on the container's width, so they follow it when it crosses the narrow threshold.
		let wasNarrow = isNarrow();
		function onSize() {
			const now = isNarrow();
			if (now === wasNarrow) return;
			wasNarrow = now;
			refresh();
		}
		window.addEventListener("resize", onSize);
		if (typeof window.ResizeObserver === "function") new window.ResizeObserver(onSize).observe(parts.root);

		const api = { state: st, applyDom: applyDom, schedule: schedule, persistNow: persistNow };
		window.addEventListener("pagehide", persistNow);
		doc.addEventListener("visibilitychange", function () { if (doc.hidden) persistNow(); });
		return api;
	}

	NS.dashboardLayout = Object.freeze({
		attach: attach,
		_internals: Object.freeze({
			authoredFrom: authoredFrom, authoredLayout: authoredLayout, sameLayout: sameLayout, clampSpan: clampSpan,
			resolveLayout: resolveLayout, positionOf: positionOf, moveToSlot: moveToSlot, movePanel: movePanel,
			changeSpan: changeSpan, setSpan: setSpan, hidePanel: hidePanel, restorePanel: restorePanel,
			moveRail: moveRail, railToSlot: railToSlot, slotAt: slotAt, byteLength: byteLength, MAX_PAYLOAD: MAX_PAYLOAD
		})
	});
})();
