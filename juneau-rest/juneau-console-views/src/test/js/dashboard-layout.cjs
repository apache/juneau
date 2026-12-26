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
 * dashboard-layout.cjs - dependency-free Node harness for juneau-dashboard-layout.js: the pure layout model (restore,
 * reorder, resize, hide) and the edit-mode controller driven through a fake DOM.  Every assertion lives in
 * ConsoleDashboardLayout_Test.
 *
 *   Usage:  node dashboard-layout.cjs <juneau-dashboard-layout.js>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');
const { makeDom } = require('./dashboard-layout-fakedom.cjs');

const [layoutPath] = process.argv.slice(2);
if (!layoutPath) {
	console.error('usage: node dashboard-layout.cjs <juneau-dashboard-layout.js>');
	process.exit(2);
}
const src = fs.readFileSync(layoutPath, 'utf8');

function load() {
	const timers = [];
	let now = 0;
	const win = {
		JuneauConsole: {},
		listeners: {},
		setTimeout(f, ms) { const t = { f, at: now + ms, id: timers.length + 1, dead: false }; timers.push(t); return t.id; },
		clearTimeout(id) { const t = timers.find(x => x.id === id); if (t) t.dead = true; },
		addEventListener(t, f) { win.listeners[t] = win.listeners[t] || []; win.listeners[t].push(f); },
		console
	};
	win.window = win;
	vm.runInNewContext(src, win, { filename: 'juneau-dashboard-layout.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	return {
		win,
		L: win.JuneauConsole.dashboardLayout,
		tick(ms) { now += ms; timers.filter(t => !t.dead && t.at <= now).forEach(t => { t.dead = true; t.f(); }); },
		fire(t) { (win.listeners[t] || []).forEach(f => f({ type: t })); }
	};
}

const J = JSON.stringify;
const ids = l => l.panels.map(p => p.id + (p.hidden ? '!' : '')).join(',');
const out = {};

function page(opts) {
	opts = opts || {};
	const D = makeDom();
	const root = D.el("div", "jc-dash");
	const header = D.el("div", "jc-dash-header");
	const live = D.el("div", "jc-dash-live");
	const body = D.el("div", "jc-dash-body");
	const rail = D.el("aside", "jc-dash-rail");
	const grid = D.el("div", "jc-dash-grid");
	root.appendChild(header); root.appendChild(live); root.appendChild(body); body.appendChild(rail); body.appendChild(grid);
	const dash = opts.dash || { id: "d", grid: 3, layoutVersion: 1, editable: true,
		panels: [{ card: "a", span: 2 }, { card: "b", span: 1, required: true }, { card: "c", span: 1 }],
		rail: { sections: [{ id: "range", kind: "range" }, { kind: "card", card: "share" }, { id: "q", kind: "search" }] } };
	const cells = dash.panels.map(function (p, i) {
		const el = D.el("div", "jc-dash-panel"); el.dataset.span = String(p.span);
		const host = D.el("div", "jc-card"); host.setAttribute("id", p.card);
		const title = D.el("span", "jc-card-title"); title.textContent = p.card.toUpperCase(); host.appendChild(title);
		el.appendChild(host); grid.appendChild(el);
		el.rect = { left: (i % 2) * 100, top: Math.floor(i / 2) * 50, width: 100, height: 50 };
		return { spec: p, el: el, host: host };
	});
	const sections = (dash.rail?.sections || []).map(function (s, i) {
		const el = D.el("fieldset", "jc-dash-section"); const lg = D.el("legend"); lg.textContent = s.id || s.card; el.appendChild(lg); rail.appendChild(el);
		el.rect = { left: 0, top: i * 40, width: 100, height: 40 };
		return { spec: s, el: el };
	});
	const data = opts.saved === undefined ? {} : { layout: opts.saved };
	const log = { sets: [], removes: [] };
	const store = {
		get: function (k) { return data[k]; },
		set: function (k, v) { if (opts.throwing) { throw new Error("quota"); } if (k === "layout") { log.sets.push(v); } if (!opts.broken) { data[k] = structuredClone(v); } },
		remove: function (k) { if (opts.throwing) { throw new Error("denied"); } if (k === "layout") { log.removes.push(k); } delete data[k]; }
	};
	if (opts.noRail) { rail.remove(); }
	const parts = { root: root, header: header, live: live, body: body, rail: opts.noRail ? null : rail, grid: grid, cells: cells, sections: sections };
	const sanitize = function (v) { return v === undefined ? null : structuredClone(v); };
	return { D: D, doc: D.doc, root: root, header: header, live: live, body: body, rail: rail, grid: grid, cells: cells, sections: sections,
		dash: dash, store: store, data: data, log: log, parts: parts, sanitize: sanitize };
}
// The layout announces on its own region, one turn after the change; a tick(0) lets the message land.
function said(p) { if (p._h) { p._h.tick(0); } return p.root.querySelector(".jc-dash-layout-live").textContent; }
function order(p) { return p.grid.children.filter(function (c) { return c.matches(".jc-dash-panel"); }).map(function (c) { return c.children[0].getAttribute("id"); }).join(","); }
function railOrder(p) { return p.rail.children.filter(function (c) { return c.matches(".jc-dash-section"); }).map(function (c) { return c.children[0].textContent; }).join(","); }
function attachTo(p, extra) {
	const h = load();
	h.L.attach({ doc: p.doc, parts: p.parts, dash: p.dash, store: p.store, sanitize: p.sanitize, ...extra });
	p._h = h;
	return h;
}

// ---- model ----
try {
	out.model = (function () {
		const M = load().L._internals;
		const r = {};
		const dash = { grid: 3, layoutVersion: 2, panels: [{ card: 'a', span: 2 }, { card: 'b', span: 1, required: true }, { card: 'c', span: 1 }],
			rail: { sections: [{ id: 'range', kind: 'range' }, { kind: 'card', card: 'share' }, { id: 'q', kind: 'search' }] } };
		const a = M.authoredFrom(dash);
		r.authored = J(a);
		const base = M.authoredLayout(a);
		r.base = ids(base) + '|' + base.rail.join(',');
		r.clamp = [M.clampSpan(2, 3, 1), M.clampSpan(9, 3, 1), M.clampSpan(0, 3, 1), M.clampSpan(1.5, 3, 7), M.clampSpan('2', 3, 7)].join(',');
		r.toSlot0 = ids(M.moveToSlot(base, 'c', 0));
		r.toSlot1 = ids(M.moveToSlot(base, 'c', 1));
		r.toEnd = ids(M.moveToSlot(base, 'a', 99));
		r.toSame = String(M.moveToSlot(base, 'a', 0));
		r.toSameEnd = String(M.moveToSlot(base, 'c', 99));
		r.toUnknown = String(M.moveToSlot(base, 'zz', 0));
		r.later = ids(M.movePanel(base, 'a', 1));
		r.earlier = ids(M.movePanel(base, 'c', -1));
		r.firstEarlier = String(M.movePanel(base, 'a', -1));
		r.lastLater = String(M.movePanel(base, 'c', 1));
		const hid = M.hidePanel(base, 'c', ['b']);
		r.hide = ids(hid);
		r.hideRequired = String(M.hidePanel(base, 'b', ['b']));
		r.hideTwice = String(M.hidePanel(hid, 'c', ['b']));
		r.restore = ids(M.restorePanel(hid, 'c'));
		r.restoreVisible = String(M.restorePanel(base, 'c'));
		r.skipHiddenOnMove = ids(M.movePanel(M.hidePanel(base, 'b', []), 'a', 1));
		r.position = J(M.positionOf(M.hidePanel(base, 'b', []), 'c'));
		r.wider = J(M.changeSpan(base, 'b', 1, 3).panels[1]);
		r.widerMax = String(M.changeSpan(base, 'a', 1, 3).panels[0].span);
		r.widerOver = String(M.changeSpan(M.changeSpan(base, 'a', 1, 3), 'a', 1, 3));
		r.narrowerMin = String(M.changeSpan(base, 'c', -1, 3));
		r.railUp = M.moveRail(base, 'q', -1).rail.join(',');
		r.railTop = String(M.moveRail(base, 'range', -1));
		r.railToSlot = M.railToSlot(base, 'q', 0).rail.join(',');
		r.railToEnd = M.railToSlot(base, 'range', 9).rail.join(',');
		r.sameTrue = String(M.sameLayout(base, M.authoredLayout(a)));
		r.sameFalse = String(M.sameLayout(base, M.moveToSlot(base, 'c', 0)));
		const g = [{ left: 0, top: 0, width: 100, height: 50 }, { left: 100, top: 0, width: 100, height: 50 }, { left: 0, top: 50, width: 100, height: 50 }];
		r.slotLeftHalf = M.slotAt(g, 10, 10, false);
		r.slotRightHalf = M.slotAt(g, 90, 10, false);
		r.slotSecond = M.slotAt(g, 120, 20, false);
		r.slotNextRow = M.slotAt(g, 10, 60, false);
		r.slotEnd = M.slotAt(g, 180, 90, false);
		r.slotAbove = M.slotAt(g, 500, -5, false);
		const v = [{ left: 0, top: 0, width: 100, height: 40 }, { left: 0, top: 40, width: 100, height: 40 }];
		r.vTop = M.slotAt(v, 5, 10, true);
		r.vMid = M.slotAt(v, 5, 30, true);
		r.vEnd = M.slotAt(v, 5, 100, true);
		const notA = id => id !== 'a';
		r.mountedPosition = J(M.positionOf(base, 'c', notA));
		r.mountedSlot0 = ids(M.moveToSlot(base, 'c', 0, notA));
		r.mountedMove = ids(M.movePanel(base, 'b', 1, notA));
		r.mountedFirstEarlier = String(M.movePanel(base, 'b', -1, notA));
		r.mountedRail = M.moveRail(base, 'range', 1, id => id !== 'share').rail.join(',');
		return r;
	})();
} catch (e) { out.model = { crash: String(e?.stack || e) }; }

// ---- resolve (restore) ----
try {
	out.resolve = (function () {
		const M = load().L._internals;
		const dash = { grid: 3, layoutVersion: 2, panels: [{ card: 'a', span: 2 }, { card: 'b', span: 1, required: true }, { card: 'c', span: 1 }],
			rail: { sections: [{ id: 'range', kind: 'range' }, { id: 'q', kind: 'search' }] } };
		const a = M.authoredFrom(dash);
		const r = {};
		const run = saved => { const x = M.resolveLayout(a, saved); return ids(x.layout) + '|' + x.layout.rail.join(',') + '|' + x.discard + '|' + x.customized; };
		r.none = run(null);
		r.junk = run('nope');
		r.versionMismatch = run({ v: 1, panels: [{ id: 'c', span: 1, hidden: false }], rail: [] });
		r.arrays = run({ v: 2, panels: 'x', rail: [] });
		r.reorder = run({ v: 2, panels: [{ id: 'c', span: 1, hidden: false }, { id: 'a', span: 3, hidden: true }, { id: 'b', span: 1, hidden: false }], rail: ['q', 'range'] });
		r.unknownDropped = run({ v: 2, panels: [{ id: 'zz', span: 1, hidden: false }, { id: 'a', span: 2, hidden: false }], rail: ['nope', 'q'] });
		r.dupDropped = run({ v: 2, panels: [{ id: 'a', span: 2, hidden: false }, { id: 'a', span: 1, hidden: false }], rail: ['q', 'q'] });
		r.newPanelAppended = run({ v: 2, panels: [{ id: 'a', span: 2, hidden: false }], rail: ['range'] });
		r.requiredForcedVisible = run({ v: 2, panels: [{ id: 'b', span: 1, hidden: true }, { id: 'a', span: 2, hidden: false }, { id: 'c', span: 1, hidden: false }], rail: ['range', 'q'] });
		r.spanClamped = M.resolveLayout(a, { v: 2, panels: [{ id: 'a', span: 9, hidden: false }, { id: 'b', span: 0, hidden: false }, { id: 'c', span: 1.5, hidden: false }], rail: [] }).layout.panels.map(p => p.span).join(',');
		r.sameAsAuthoredNotCustomized = run({ v: 2, panels: [{ id: 'a', span: 2, hidden: false }, { id: 'b', span: 1, hidden: false }, { id: 'c', span: 1, hidden: false }], rail: ['range', 'q'] });
		r.missingRail = run({ v: 2, panels: [{ id: 'a', span: 2, hidden: false }], rail: undefined });
		return r;
	})();
} catch (e) { out.resolve = { crash: String(e?.stack || e) }; }

// ---- apply (restore into the DOM) ----
try {
out.apply = (function () {
	const r = {};
	let p = page({ saved: { v: 1, panels: [{ id: "c", span: 3, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "b", span: 1, hidden: false }], rail: ["q", "range", "share"] } });
	attachTo(p);
	r.order = order(p);
	r.railOrder = railOrder(p);
	r.cSpan = p.cells[2].el.dataset.span ?? null;
	r.noWrite = p.log.sets.length;
	p = page({ saved: { v: 1, panels: [{ id: "a", span: 2, hidden: false }, { id: "c", span: 1, hidden: true }, { id: "b", span: 1, hidden: false }], rail: [] } });
	attachTo(p);
	r.hidden = p.cells[2].el.hasAttribute("hidden");
	r.hiddenOthers = p.cells[0].el.hasAttribute("hidden") + "," + p.cells[1].el.hasAttribute("hidden");
	p = page({ saved: { v: 7, panels: [{ id: "c", span: 1, hidden: false }], rail: [] } });
	attachTo(p);
	r.versionOrder = order(p);
	r.versionRemoved = p.log.removes.join(",");
	p = page({});
	attachTo(p);
	r.noneOrder = order(p);
	r.noneRemoved = p.log.removes.length + "/" + p.log.sets.length;
	p = page({ saved: "garbage" });
	attachTo(p);
	r.garbageRemoved = p.log.removes.join(",");
	// a panel whose host never mounted stays out of the way but keeps its saved entry
	p = page({ saved: { v: 1, panels: [{ id: "b", span: 1, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "c", span: 1, hidden: false }], rail: [] } });
	p.cells.splice(0, 1);
	p.parts.cells = p.cells;
	attachTo(p);
	r.missingHost = order(p);
	return r;
})();
} catch (e) { out.apply = { crash: String(e?.stack || e) }; }

// ---- edit mode ----
function btn(p, act, id) { return p.root.querySelectorAll("button[data-act=\"" + act + "\"]").find(function (b) { return b.dataset.id === id; }) || null; }
function click(b) { return b.dispatch("click", {}); }
function toggle(p) { return p.header.querySelector("button.jc-dash-layout-toggle"); }
try {
out.edit = (function () {
	const r = {};
	const p = page({});
	attachTo(p);
	const t = toggle(p);
	r.toggleText = t.textContent;
	r.pressedBefore = t.getAttribute("aria-pressed");
	r.overlaysBefore = p.root.querySelectorAll(".jc-dash-edit").length;
	click(t);
	r.pressedAfter = t.getAttribute("aria-pressed");
	r.toggleTextEditing = t.textContent;
	r.rootEditing = p.root.classList.contains("is-editing");
	r.overlays = p.root.querySelectorAll(".jc-dash-edit").length;
	r.bannerHeading = p.root.querySelector(".jc-dash-edit-banner h3").textContent;
	r.hostInert = p.cells[0].host.hasAttribute("inert");
	r.requiredHasHide = !!btn(p, "hide", "b") + "," + !!btn(p, "hide", "a");
	r.firstEarlierDisabled = btn(p, "earlier", "a").getAttribute("aria-disabled");
	r.firstEarlierLabel = btn(p, "earlier", "a").getAttribute("aria-label");
	r.lastLaterDisabled = btn(p, "later", "c").getAttribute("aria-disabled");
	r.groupLabel = p.root.querySelector(".jc-dash-panel .jc-dash-edit").getAttribute("aria-label");
	click(btn(p, "later", "a"));
	r.afterLater = order(p);
	r.announce = said(p);
	r.focused = p.doc.activeElement && (p.doc.activeElement.dataset.act ?? null) + ":" + (p.doc.activeElement.dataset.id ?? null);
	click(btn(p, "wider", "c"));
	r.spanC = p.cells[2].el.dataset.span ?? null;
	r.announceWider = said(p);
	click(btn(p, "wider", "c"));
	r.widerAtMax = btn(p, "wider", "c").getAttribute("aria-disabled");
	click(btn(p, "narrower", "c"));
	r.spanAfterNarrower = p.cells[2].el.dataset.span ?? null;
	click(btn(p, "rail-down", "range"));
	r.railMoved = railOrder(p);
	r.railAnnounce = said(p);
	click(t);
	r.overlaysAfterDone = p.root.querySelectorAll(".jc-dash-edit").length;
	r.hostInertAfter = p.cells[0].host.hasAttribute("inert");
	r.rootAfterDone = p.root.classList.contains("is-editing");
	return r;
})();
} catch (e) { out.edit = { crash: String(e?.stack || e) }; }

try {
out.persist = (function () {
	const r = {};
	const p = page({});
	const h = attachTo(p);
	click(toggle(p));
	click(btn(p, "later", "a"));
	r.beforeDebounce = p.log.sets.length;
	h.tick(499);
	r.at499 = p.log.sets.length;
	h.tick(1);
	r.at500 = p.log.sets.length;
	r.saved = JSON.stringify(p.data.layout);
	click(btn(p, "later", "a"));
	click(btn(p, "wider", "c"));
	r.coalesced = p.log.sets.length;
	click(toggle(p)); // Done flushes
	r.flushedOnDone = p.log.sets.length;
	// back to authored removes the saved layout
	click(toggle(p));
	click(btn(p, "wider", "c")); click(btn(p, "narrower", "c"));
	h.tick(500);
	const q = page({});
	const h2 = attachTo(q);
	click(toggle(q));
	click(btn(q, "later", "a"));
	click(btn(q, "earlier", "a"));
	h2.tick(500);
	r.backToAuthoredRemoved = q.log.removes.length + "/" + q.log.sets.length;
	// pagehide and visibilitychange flush
	const s = page({});
	const h3 = attachTo(s);
	click(toggle(s));
	click(btn(s, "later", "a"));
	h3.fire("pagehide");
	r.pagehide = s.log.sets.length;
	const u = page({});
	attachTo(u);
	click(toggle(u));
	click(btn(u, "later", "a"));
	u.doc.hidden = true; u.doc.fire("visibilitychange");
	r.visibility = u.log.sets.length;
	return r;
})();
} catch (e) { out.persist = { crash: String(e?.stack || e) }; }

try {
out.narrow = (function () {
	const r = {};
	const p = page({});
	p.root.clientWidth = 600;
	attachTo(p);
	click(toggle(p));
	r.widerDisabled = btn(p, "wider", "a").getAttribute("aria-disabled");
	r.note = !!p.root.querySelector(".jc-dash-edit-banner .jc-dash-note-narrow");
	return r;
})();
} catch (e) { out.narrow = { crash: String(e?.stack || e) }; }

// ---- hide / restore ----
try {
out.hide = (function () {
	const r = {};
	const p = page({});
	attachTo(p);
	click(toggle(p));
	r.trayEmpty = p.root.querySelector(".jc-dash-tray") ? p.root.querySelector(".jc-dash-tray").hasAttribute("hidden") : "none";
	click(btn(p, "hide", "c"));
	r.hiddenAttr = p.cells[2].el.hasAttribute("hidden");
	r.announce = said(p);
	r.trayShown = !p.root.querySelector(".jc-dash-tray").hasAttribute("hidden");
	r.trayItems = p.root.querySelectorAll(".jc-dash-tray button[data-act=\"restore\"]").map(function (b) { return b.textContent; }).join(",");
	r.focusAfterHide = p.doc.activeElement ? (p.doc.activeElement.dataset.act ?? null) + ":" + (p.doc.activeElement.dataset.id ?? null) : "";
	r.laterOnLastVisible = btn(p, "later", "b").getAttribute("aria-disabled");
	click(btn(p, "restore", "c"));
	r.restored = p.cells[2].el.hasAttribute("hidden");
	r.restoreAnnounce = said(p);
	r.trayAfter = p.root.querySelector(".jc-dash-tray").hasAttribute("hidden");
	r.focusAfterRestore = p.doc.activeElement ? (p.doc.activeElement.dataset.act ?? null) + ":" + (p.doc.activeElement.dataset.id ?? null) : "";
	// hiding the last visible panel (no neighbour left) moves focus to the banner heading
	const w = page({ dash: { id: "d", grid: 3, layoutVersion: 1, editable: true, panels: [{ card: "a", span: 2 }, { card: "c", span: 1 }], rail: { sections: [] } } });
	attachTo(w);
	click(toggle(w));
	click(btn(w, "hide", "a"));
	click(btn(w, "hide", "c"));
	r.focusWhenNoNext = w.doc.activeElement?.tagName;
	// saved hidden state restores into the tray
	const q = page({ saved: { v: 1, panels: [{ id: "a", span: 2, hidden: true }, { id: "b", span: 1, hidden: false }, { id: "c", span: 1, hidden: false }], rail: [] } });
	attachTo(q);
	click(toggle(q));
	r.savedTray = q.root.querySelectorAll(".jc-dash-tray button[data-act=\"restore\"]").map(function (b) { return b.textContent; }).join(",");
	r.requiredNoRestore = q.root.querySelectorAll(".jc-dash-tray button[data-id=\"b\"]").length;
	return r;
})();
} catch (e) { out.hide = { crash: String(e?.stack || e) }; }

// ---- reset / undo ----
try {
out.reset = (function () {
	const r = {};
	const p = page({ saved: { v: 1, panels: [{ id: "c", span: 1, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "b", span: 1, hidden: false }], rail: [] } });
	attachTo(p);
	const noteSel = ".jc-dash-customized";
	r.noteShown = !p.header.querySelector(noteSel).hasAttribute("hidden");
	r.noteText = p.header.querySelector(noteSel + " span").textContent;
	click(toggle(p));
	r.noteHiddenWhileEditing = p.header.querySelector(noteSel).hasAttribute("hidden");
	click(p.root.querySelector(".jc-dash-edit-banner button[data-act=\"reset\"]"));
	r.afterReset = order(p);
	r.savedRemoved = p.log.removes.length + "," + String(p.data.layout);
	r.resetNote = p.root.querySelector(".jc-dash-reset-note").hasAttribute("hidden") + "|" + said(p);
	click(p.root.querySelector(".jc-dash-reset-note button[data-act=\"undo\"]"));
	r.afterUndo = order(p);
	r.undoSaved = p.log.sets.length + "," + (p.data.layout ? "yes" : "no");
	r.noteAfterUndoHidden = p.root.querySelector(".jc-dash-reset-note").hasAttribute("hidden");
	// undo is dropped by a later edit
	click(p.root.querySelector(".jc-dash-edit-banner button[data-act=\"reset\"]"));
	click(btn(p, "later", "a"));
	r.undoDroppedByEdit = p.root.querySelector(".jc-dash-reset-note").hasAttribute("hidden");
	// and by leaving edit mode
	click(p.root.querySelector(".jc-dash-edit-banner button[data-act=\"reset\"]"));
	click(toggle(p));
	click(toggle(p));
	r.undoDroppedByDone = p.root.querySelector(".jc-dash-reset-note").hasAttribute("hidden");
	// reset from the header note (not editing) has no undo and leaves the note hidden
	const q = page({ saved: { v: 1, panels: [{ id: "c", span: 1, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "b", span: 1, hidden: false }], rail: [] } });
	attachTo(q);
	click(q.header.querySelector(".jc-dash-customized button[data-act=\"reset\"]"));
	r.headerReset = order(q) + "," + q.header.querySelector(".jc-dash-customized").hasAttribute("hidden");
	// the note appears when an edit makes the layout customized, and disappears when it matches authored again
	const s = page({});
	attachTo(s);
	r.noteHiddenAtStart = s.header.querySelector(".jc-dash-customized").hasAttribute("hidden");
	click(toggle(s));
	click(btn(s, "later", "a"));
	click(toggle(s));
	r.noteAfterEdit = s.header.querySelector(".jc-dash-customized").hasAttribute("hidden");
	return r;
})();
} catch (e) { out.reset = { crash: String(e?.stack || e) }; }

// ---- storage ----
try {
out.storage = (function () {
	const r = {};
	let p = page({});
	attachTo(p);
	click(toggle(p));
	r.workingNote = p.root.querySelector(".jc-dash-note-storage").hasAttribute("hidden");
	r.probeCleaned = Object.keys(p.data).join(",");
	p = page({ broken: true });
	attachTo(p);
	click(toggle(p));
	r.brokenNote = p.root.querySelector(".jc-dash-note-storage").hasAttribute("hidden");
	r.brokenText = p.root.querySelector(".jc-dash-note-storage").textContent;
	click(btn(p, "later", "a"));
	r.stillEdits = order(p);
	return r;
})();
} catch (e) { out.storage = { crash: String(e?.stack || e) }; }

// ---- drag and drop ----
try {
out.dnd = (function () {
	const r = {};
	const dt = function () { return { data: {}, effectAllowed: "", dropEffect: "", setData: function (k, v) { this.data[k] = v; } }; };
	const p = page({});
	const h = attachTo(p);
	click(toggle(p));
	const gripA = p.cells[0].el.querySelector(".jc-dash-grip");
	r.notDraggableAtRest = p.cells[0].el.hasAttribute("draggable");
	gripA.dispatch("pointerdown", {});
	r.draggableWhilePressed = p.cells[0].el.getAttribute("draggable");
	gripA.dispatch("pointerup", {});
	r.draggableAfterUp = p.cells[0].el.hasAttribute("draggable");
	// a drag that did not start from the grip is refused
	const refused = p.cells[0].el.dispatch("dragstart", { dataTransfer: dt() });
	r.refusedWithoutGrip = refused.defaultPrevented;
	// full drag of c onto the left half of a (slot 0)
	p.cells[2].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
	const t1 = dt();
	p.cells[2].el.dispatch("dragstart", { dataTransfer: t1 });
	r.payload = t1.data["text/plain"];
	r.effect = t1.effectAllowed;
	r.draggingClass = p.cells[2].el.classList.contains("is-dragging");
	const over = p.grid.dispatch("dragover", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	r.overAccepted = over.defaultPrevented;
	r.marker = !!p.grid.querySelector(".jc-dash-drop");
	const drop = p.grid.dispatch("drop", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	r.dropHandled = drop.defaultPrevented;
	p.cells[2].el.dispatch("dragend", {});
	r.afterDrop = order(p);
	r.dropAnnounce = said(p);
	r.markerGone = !p.grid.querySelector(".jc-dash-drop");
	r.draggingGone = !p.cells[2].el.classList.contains("is-dragging") && !p.cells[2].el.hasAttribute("draggable");
	// a rail section dragged over the grid is not accepted; a panel over the rail is not accepted
	p.sections[0].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
	p.sections[0].el.dispatch("dragstart", { dataTransfer: dt() });
	r.sectionOverGrid = p.grid.dispatch("dragover", { dataTransfer: dt(), clientX: 10, clientY: 10 }).defaultPrevented;
	r.sectionOverRail = p.rail.dispatch("dragover", { dataTransfer: dt(), clientX: 5, clientY: 100 }).defaultPrevented;
	p.rail.dispatch("drop", { dataTransfer: dt(), clientX: 5, clientY: 100 });
	p.sections[0].el.dispatch("dragend", {});
	r.railAfter = railOrder(p);
	r.railAnnounce = said(p);
	// dragend without a drop (Esc, or released outside the zone) cancels
	const before = order(p);
	p.cells[0].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
	p.cells[0].el.dispatch("dragstart", { dataTransfer: dt() });
	p.grid.dispatch("dragover", { dataTransfer: dt(), clientX: 150, clientY: 120 });
	p.cells[0].el.dispatch("dragend", {});
	r.cancelUnchanged = order(p) === before;
	r.cancelAnnounce = said(p);
	r.cancelMarkerGone = !p.grid.querySelector(".jc-dash-drop");
	r.panelOverRail = (function () {
		p.cells[1].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
		p.cells[1].el.dispatch("dragstart", { dataTransfer: dt() });
		const e = p.rail.dispatch("dragover", { dataTransfer: dt(), clientX: 5, clientY: 5 }).defaultPrevented;
		p.cells[1].el.dispatch("dragend", {});
		return e;
	})();
	// persistence: a drop schedules a save
	h.tick(500);
	r.saved = JSON.stringify(p.data.layout.panels.map(function (x) { return x.id; }));
	return r;
})();
} catch (e) { out.dnd = { crash: String(e?.stack || e) }; }

// ---- edge resize ----
try {
out.resize = (function () {
	const r = {};
	const p = page({});
	const h = attachTo(p);
	click(toggle(p));
	const edge = p.cells[0].el.querySelector(".jc-dash-edge");
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	r.startSpan = p.cells[0].el.dataset.span ?? null;
	edge.dispatch("pointermove", { clientX: 150, pointerId: 1 });
	r.previewWider = p.cells[0].el.dataset.span ?? null;
	edge.dispatch("pointermove", { clientX: 40, pointerId: 1 });
	r.previewNarrower = p.cells[0].el.dataset.span ?? null;
	edge.dispatch("pointermove", { clientX: 400, pointerId: 1 });
	r.previewClamped = p.cells[0].el.dataset.span ?? null;
	edge.dispatch("pointerup", { clientX: 150, pointerId: 1 });
	r.committed = p.cells[0].el.dataset.span ?? null;
	r.announce = said(p);
	h.tick(500);
	r.saved = p.data.layout.panels[0].span;
	// Esc cancels
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	edge.dispatch("pointermove", { clientX: 40, pointerId: 1 });
	p.doc.fire("keydown", { key: "Escape" });
	r.afterEsc = p.cells[0].el.dataset.span ?? null;
	r.escAnnounce = said(p);
	edge.dispatch("pointerup", { clientX: 40, pointerId: 1 });
	r.stillAfterUp = p.cells[0].el.dataset.span ?? null;
	// unchanged span on release is a no-op
	const sets = p.log.sets.length;
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	edge.dispatch("pointerup", { clientX: 100, pointerId: 1 });
	h.tick(500);
	r.noopNoSave = p.log.sets.length === sets;
	// disabled when narrow
	p.root.clientWidth = 600;
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	edge.dispatch("pointermove", { clientX: 400, pointerId: 1 });
	r.narrowIgnored = p.cells[0].el.dataset.span ?? null;
	edge.dispatch("pointerup", { clientX: 400, pointerId: 1 });
	return r;
})();
} catch (e) { out.resize = { crash: String(e?.stack || e) }; }


// ---- dashboard without a rail ----
try {
out.noRail = (function () {
	const r = {};
	const dt = function () { return { data: {}, effectAllowed: "", dropEffect: "", setData: function (k, v) { this.data[k] = v; } }; };
	const p = page({ noRail: true, dash: { id: "d", grid: 3, layoutVersion: 1, editable: true,
		panels: [{ card: "a", span: 2 }, { card: "b", span: 1, required: true }, { card: "c", span: 1 }] } });
	const h = attachTo(p);
	click(toggle(p));
	r.editing = toggle(p).getAttribute("aria-pressed");
	// drag c to the front, then dragend clears the drag state
	p.cells[2].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
	p.cells[2].el.dispatch("dragstart", { dataTransfer: dt() });
	p.grid.dispatch("dragover", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	p.grid.dispatch("drop", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	p.cells[2].el.dispatch("dragend", {});
	r.drop = order(p);
	r.dragCleared = !p.cells[2].el.classList.contains("is-dragging") && !p.cells[2].el.hasAttribute("draggable") && !p.grid.querySelector(".jc-dash-drop");
	// edge resize
	const edge = p.cells[0].el.querySelector(".jc-dash-edge");
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	edge.dispatch("pointermove", { clientX: 150, pointerId: 1 });
	edge.dispatch("pointerup", { clientX: 150, pointerId: 1 });
	r.resize = p.cells[0].el.dataset.span ?? null;
	// pagehide flushes the pending save
	click(btn(p, "later", "a"));
	r.beforeFlush = p.log.sets.length;
	h.fire("pagehide");
	r.afterFlush = p.log.sets.length;
	return r;
})();
} catch (e) { out.noRail = { crash: String(e?.stack || e) }; }

// ---- panels whose host never mounted ----
try {
out.unmounted = (function () {
	const r = {};
	const dt = function () { return { data: {}, effectAllowed: "", dropEffect: "", setData: function (k, v) { this.data[k] = v; } }; };
	const dash = { id: "d", grid: 3, layoutVersion: 1, editable: true,
		panels: [{ card: "x", span: 1 }, { card: "a", span: 1 }, { card: "b", span: 1 }, { card: "c", span: 1 }],
		rail: { sections: [{ id: "range", kind: "range" }, { kind: "card", card: "share" }, { id: "q", kind: "search" }] } };
	const mk = function () {
		const p = page({ dash: dash });
		p.cells[0].el.remove(); // x: its host never mounted
		p.cells.splice(0, 1);
		p.parts.cells = p.cells;
		return p;
	};
	let p = mk();
	attachTo(p);
	click(toggle(p));
	r.earlierDisabled = btn(p, "earlier", "a").getAttribute("aria-disabled");
	r.laterDisabledOnLast = btn(p, "later", "c").getAttribute("aria-disabled");
	click(btn(p, "later", "a"));
	r.later = order(p);
	r.laterAnnounce = said(p);
	// a drop on the left half of the first visible panel lands first among the visible ones
	p = mk();
	attachTo(p);
	click(toggle(p));
	// cells are now a (rect 0), b (rect 1), c (rect 2) in the page's own geometry
	p.cells[2].el.querySelector(".jc-dash-grip").dispatch("pointerdown", {});
	p.cells[2].el.dispatch("dragstart", { dataTransfer: dt() });
	p.grid.dispatch("dragover", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	p.grid.dispatch("drop", { dataTransfer: dt(), clientX: 10, clientY: 10 });
	p.cells[2].el.dispatch("dragend", {});
	r.drop = order(p);
	r.dropAnnounce = said(p);
	// hiding the last visible panel focuses its visible neighbour, not the unmounted one
	p = page({ dash: { id: "d", grid: 3, layoutVersion: 1, editable: true,
		panels: [{ card: "a", span: 1 }, { card: "x", span: 1 }, { card: "c", span: 1 }], rail: { sections: [] } } });
	p.cells[1].el.remove(); // x sits between a and c and never mounted
	p.cells.splice(1, 1);
	p.parts.cells = p.cells;
	attachTo(p);
	click(toggle(p));
	click(btn(p, "hide", "c"));
	const f = p.doc.activeElement;
	r.focusAfterHide = f ? f.tagName + ":" + (f.dataset.id ?? null) : "";
	// the rail: an unmounted card section is skipped by position and announcements
	p = mk();
	p.parts.sections = p.sections.filter(function (s) { return s.spec.card !== "share"; });
	p.sections[1].el.remove();
	attachTo(p);
	click(toggle(p));
	r.railUpDisabled = btn(p, "rail-up", "range").getAttribute("aria-disabled");
	r.railDownDisabled = btn(p, "rail-down", "q").getAttribute("aria-disabled");
	click(btn(p, "rail-down", "range"));
	r.railAnnounce = said(p);
	return r;
})();
} catch (e) { out.unmounted = { crash: String(e?.stack || e) }; }

// ---- review fixes: focus, announcements, delegation, resize, size ----
try {
out.review = (function () {
	const r = {};
	let p = page({});
	let h = attachTo(p);
	r.toggleClass = toggle(p).className;
	click(toggle(p));
	const f = p.doc.activeElement;
	r.focusOnEnter = f ? f.tagName + ":" + (f.className || "") : "";
	r.trayRole = p.root.querySelector(".jc-dash-tray").getAttribute("role");
	// the message lands one turn later, in the layout's own region
	click(btn(p, "later", "a"));
	r.liveBeforeTick = p.root.querySelector(".jc-dash-layout-live").textContent;
	r.liveAfterTick = said(p);
	r.sharedLiveUntouched = p.live.textContent === "";
	r.liveAria = p.root.querySelector(".jc-dash-layout-live").getAttribute("aria-live");
	r.liveCount = p.root.querySelectorAll(".jc-dash-layout-live").length;
	// a button of a card with the same data-act is not ours
	const foreign = p.doc.createElement("button");
	foreign.dataset.act = "reset";
	p.cells[0].host.appendChild(foreign);
	const removes = p.log.removes.length;
	foreign.dispatch("click", {});
	h.tick(500);
	r.foreignIgnored = order(p) === "b,a,c" && p.log.removes.length === removes;
	const unknown = p.doc.createElement("button");
	unknown.dataset.act = "explode";
	p.root.querySelector(".jc-dash-edit-actions").appendChild(unknown);
	r.unknownIgnored = String(unknown.dispatch("click", {}).defaultPrevented);
	// the narrow note and width buttons follow the container width
	p.root.clientWidth = 600;
	h.fire("resize");
	r.narrowOnResize = btn(p, "wider", "a").getAttribute("aria-disabled") + "," + !p.root.querySelector(".jc-dash-note-narrow").hasAttribute("hidden");
	p.root.clientWidth = 1200;
	h.fire("resize");
	r.wideOnResize = btn(p, "wider", "a").getAttribute("aria-disabled");
	// resize: the edge press is default-prevented, Escape is heard on the document and the listener goes away
	const edge = p.cells[2].el.querySelector(".jc-dash-edge");
	const before = p.doc.count("keydown");
	const down = edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	r.edgeDefaultPrevented = down.defaultPrevented;
	r.keyListenerWhileActive = p.doc.count("keydown") - before;
	edge.dispatch("pointermove", { clientX: 190, pointerId: 1 });
	p.doc.fire("keydown", { key: "Escape" });
	r.escSpan = p.cells[2].el.dataset.span ?? null;
	r.escAnnounce = said(p);
	r.keyListenerAfter = p.doc.count("keydown") - before;
	edge.dispatch("pointerup", { clientX: 190, pointerId: 1 });
	r.afterUp = p.cells[2].el.dataset.span ?? null;
	// pressing Done and finishing a resize also drops the listener
	edge.dispatch("pointerdown", { clientX: 100, pointerId: 1, button: 0 });
	edge.dispatch("pointerup", { clientX: 100, pointerId: 1 });
	r.keyListenerAfterUp = p.doc.count("keydown") - before;
	// a nested card's title does not name the panel
	p = page({});
	const nested = p.doc.createElement("div");
	const inner = p.doc.createElement("span");
	inner.className = "jc-card-title"; inner.textContent = "Inner";
	nested.appendChild(inner);
	p.cells[0].host.insertBefore(nested, p.cells[0].host.firstChild);
	attachTo(p);
	click(toggle(p));
	r.groupLabel = p.cells[0].el.querySelector(".jc-dash-edit").getAttribute("aria-label");
	// reset from the header note moves focus to the toggle that stays
	p = page({ saved: { v: 1, panels: [{ id: "c", span: 1, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "b", span: 1, hidden: false }], rail: [] } });
	attachTo(p);
	click(p.header.querySelector(".jc-dash-customized button[data-act=\"reset\"]"));
	r.focusAfterHeaderReset = p.doc.activeElement === toggle(p);
	// an oversize saved value is discarded, measured in UTF-8 bytes
	p = page({ saved: { v: 1, panels: [{ id: "c", span: 1, hidden: false }, { id: "a", span: 2, hidden: false }, { id: "b", span: 1, hidden: false }], rail: [], pad: "€".repeat(1400) } });
	attachTo(p);
	r.oversizeOrder = order(p);
	r.oversizeRemoved = p.log.removes.length;
	const M = load().L._internals;
	r.bytes = [M.byteLength("a"), M.byteLength("é"), M.byteLength("€"), M.byteLength("😀")].join(",");
	return r;
})();
} catch (e) { out.review = { crash: String(e?.stack || e) }; }

// ---- a store that throws ----
try {
out.throwing = (function () {
	const r = {};
	const p = page({ throwing: true });
	const h = attachTo(p);
	click(toggle(p));
	r.note = !p.root.querySelector(".jc-dash-note-storage").hasAttribute("hidden");
	click(btn(p, "later", "a"));
	h.tick(500);              // the debounced save runs against a store that throws
	h.fire("pagehide");
	click(btn(p, "later", "a"));
	click(toggle(p));         // Done flushes
	r.order = order(p);
	click(p.header.querySelector(".jc-dash-customized button[data-act=\"reset\"]")); // a reset removes from the same store
	r.afterReset = order(p);
	return r;
})();
} catch (e) { out.throwing = { crash: String(e?.stack || e) }; }

// ---- harness sections ----

process.stdout.write(J(out));
