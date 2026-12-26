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
 * grid-dom.cjs - always-on Node harness for the keyboard grid's DOM binding in juneau-views.js: the roving cell
 * cursor, the ARIA grid roles, the key handling and the opt-out.  The DataTable is a small stand-in that holds the
 * page info and can re-draw the body with brand-new row nodes.
 *
 *   Usage:  node grid-dom.cjs <juneau-renders.js> <juneau-grid.js> <juneau-views.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews, loadScripts } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const [rendersJs, gridJs, viewsJs] = process.argv.slice(2);
if (!rendersJs || !gridJs || !viewsJs) {
	console.error('usage: node grid-dom.cjs <juneau-renders.js> <juneau-grid.js> <juneau-views.js>');
	process.exit(2);
}

const env = makeEnv();
loadScripts([gridJs], env);
const { NS, I } = loadViews(rendersJs, viewsJs, env);
const doc = env.document;
const report = {};

const NOOP = function () { /* no-op */ };
const COLS = ['Name', 'Status'];

function key(k, extra) {
	const ev = { type: 'keydown', key: k, defaultPrevented: false, ...extra };
	ev.preventDefault = function () { ev.defaultPrevented = true; };
	ev.stopPropagation = NOOP;
	return ev;
}

/** One body row: select cell with a checkbox, then a name cell, then a status cell holding a link. */
function bodyRow(id, name) {
	const tr = doc.createElement('tr');
	tr.dataset.juneauRowId = id;
	const sel = doc.createElement('td');
	sel.className = 'juneau-view-select-cell';
	const cb = doc.createElement('input');
	cb.setAttribute('type', 'checkbox');
	cb.className = 'juneau-view-select-checkbox';
	cb.checked = false;
	sel.appendChild(cb);
	const nameCell = doc.createElement('td');
	nameCell.textContent = name;
	const statusCell = doc.createElement('td');
	const a = doc.createElement('a');
	a.setAttribute('href', '#');
	a.textContent = 'open';
	statusCell.appendChild(a);
	[sel, nameCell, statusCell].forEach(function (c) { tr.appendChild(c); });
	return tr;
}

function build(opts) {
	opts = opts || {};
	const region = doc.createElement('div');
	region.className = 'juneau-view-table-scroll';
	const table = doc.createElement('table');
	table.dataset.juneauView = 'v1';
	const thead = doc.createElement('thead');
	const htr = doc.createElement('tr');
	const selTh = doc.createElement('th');
	selTh.className = 'juneau-view-select-th';
	const all = doc.createElement('input');
	all.setAttribute('type', 'checkbox');
	all.className = 'juneau-view-select-all-checkbox';
	all.checked = false;
	selTh.appendChild(all);
	htr.appendChild(selTh);
	const heads = COLS.map(function (t, i) {
		const th = doc.createElement('th');
		th.dataset.dtColumn = String(i + 1);
		const order = doc.createElement('span');
		order.className = 'dt-column-order';
		th.appendChild(order);
		htr.appendChild(th);
		return th;
	});
	thead.appendChild(htr);
	table.appendChild(thead);
	const tbody = doc.createElement('tbody');
	table.appendChild(tbody);
	region.appendChild(table);
	doc.body.appendChild(region);
	['r1', 'r2', 'r3'].forEach(function (id, i) { tbody.appendChild(bodyRow(id, 'name' + i)); });
	const handlers = {};
	const page = { page: 0, pages: opts.pages || 1, start: opts.start || 0, recordsDisplay: opts.total == null ? 3 : opts.total };
	const dt = {
		on: function (ev, fn) { ev.split(' ').forEach(function (e) { handlers[e] = handlers[e] || []; handlers[e].push(fn); }); },
		fire: function (ev) { (handlers[ev] || []).forEach(function (fn) { fn({ target: table }); }); },
		page: Object.assign(function (n) { return { draw: function () { page.page = n; dt.redraw(); } }; }, { info: function () { return page; } }),
		redraw: function (ids) {
			dt.fire('preDraw.dt');
			tbody.replaceChildren();
			(ids || ['r1', 'r2', 'r3']).forEach(function (id, i) { tbody.appendChild(bodyRow(id, 'name' + i)); });
			dt.fire('draw.dt');
		}
	};
	const ctx = {
		viewDef: opts.viewDef || {},
		dataTable: dt,
		selectionState: opts.noSelection ? null : { selected: new Set() },
		optsColumns: [{ _juneau: 'select' }, { data: 'name' }, { data: 'status' }]
	};
	if (opts.hiddenCol) { ctx.optsColumns.push({ data: 'hidden', visible: false }); }
	let tabindexAtScroll = null;
	I.bindKeyboardGrid(table, ctx);
	region.scrollWidth = 500; region.clientWidth = 100;
	I.applyScrollRegionA11y(table, ctx);
	tabindexAtScroll = region.getAttribute('tabindex');
	return { table: table, tbody: tbody, thead: thead, dt: dt, ctx: ctx, region: region, heads: heads, selTh: selTh, all: all,
		page: page, tabindexAtScroll: tabindexAtScroll,
		rows: function () { return tbody.childNodes.filter(function (n) { return n.nodeType === 1; }); },
		cell: function (r, c) { return this.rows()[r].childNodes.filter(function (n) { return n.nodeType === 1; })[c]; },
		press: function (target, k, extra) {
			const ev = key(k, extra);
			ev.target = target;
			table.dispatch('keydown', ev);
			return ev;
		} };
}

function cursorOf(f) {
	const g = f.ctx._grid;
	return g ? g.rowKey + '/' + g.colKey : null;
}

// A1 - roles and counts.
(function () {
	const f = build({ total: 3 });
	report.a1_table = [f.table.getAttribute('role'), f.table.getAttribute('aria-rowcount'), f.table.getAttribute('aria-colcount'), f.table.getAttribute('aria-multiselectable')];
	report.a1_rows = [f.thead.childNodes.find(function (n) { return n.nodeType === 1; }).getAttribute('role'), f.rows()[0].getAttribute('role'), f.rows()[2].getAttribute('aria-rowindex')];
	report.a1_cells = [f.selTh.getAttribute('role'), f.cell(0, 1).getAttribute('role')];
	const noSel = build({ noSelection: true });
	report.a1_noSelection = noSel.table.getAttribute('aria-multiselectable');
})();

// A2 - one tab stop: the cursor cell is 0, every other cell and every control inside a cell is -1.
(function () {
	const f = build();
	const tabs = [];
	f.thead.querySelectorAll('th').forEach(function (th) { tabs.push(th.getAttribute('tabindex')); });
	f.rows().forEach(function (tr) { tr.childNodes.forEach(function (c) { if (c.nodeType === 1) tabs.push(c.getAttribute('tabindex')); }); });
	report.a2_cellTabs = tabs.join(',');
	report.a2_linkTab = f.cell(1, 2).querySelector('a').getAttribute('tabindex');
	report.a2_checkboxTab = f.cell(0, 0).querySelector('input').getAttribute('tabindex');
	report.a2_headerCheckboxTab = f.all.getAttribute('tabindex');
	report.a2_scrollRegionTab = f.tabindexAtScroll;
	report.a2_scrollRegionLabel = f.region.getAttribute('aria-label') !== null;
})();

// A3 - arrow movement, focus, and the roving tabindex.
(function () {
	const f = build();
	const start = f.cell(0, 0);
	env.setActive(start);
	f.press(start, 'ArrowDown');
	report.a3_afterDown = cursorOf(f);
	report.a3_focused = env.getActive() === f.cell(1, 0);
	f.press(env.getActive(), 'ArrowRight');
	report.a3_afterRight = cursorOf(f);
	report.a3_tabs = [f.cell(0, 1).getAttribute('tabindex'), f.cell(1, 0).getAttribute('tabindex')].join(',');
	const ev = f.press(env.getActive(), 'ArrowLeft', { altKey: true });
	report.a3_altIgnored = ev.defaultPrevented === false && cursorOf(f) === report.a3_afterRight;
	const x = f.press(env.getActive(), 'x');
	report.a3_unhandledNotPrevented = x.defaultPrevented === false;
})();

// A4 - the cursor follows row identity and column key across a redraw with brand-new nodes.
(function () {
	const f = build();
	f.press(f.cell(0, 0), 'ArrowDown');
	f.press(env.getActive(), 'ArrowDown');
	f.press(env.getActive(), 'ArrowRight');
	report.a4_before = cursorOf(f);
	f.dt.redraw(['r0', 'r3', 'r2', 'r1']);
	report.a4_after = cursorOf(f);
	const cur = f.cell(1, 1);
	report.a4_stampedOnNewNode = cur.getAttribute('tabindex') + '/' + f.cell(0, 1).getAttribute('tabindex');
	f.dt.redraw(['x1']);
	report.a4_rowGone = cursorOf(f);
	report.a4_rowGoneTab = f.cell(0, 0).getAttribute('tabindex');
})();

// A5 - focus survives a redraw that replaced the focused node.
(function () {
	const f = build();
	f.press(f.cell(0, 0), 'ArrowDown');
	f.dt.redraw();
	report.a5_refocused = env.getActive() === f.cell(1, 0);
	env.setActive(doc.body);
	f.dt.redraw();
	report.a5_notStolen = env.getActive() === doc.body;
})();

// A6 - aria-busy brackets a draw; rowcount reflects the filtered total; rowindex follows the page start.
(function () {
	const f = build({ total: 40, start: 10 });
	f.dt.fire('preDraw.dt');
	report.a6_busy = f.table.getAttribute('aria-busy');
	f.dt.fire('draw.dt');
	report.a6_cleared = f.table.getAttribute('aria-busy');
	report.a6_rowcount = f.table.getAttribute('aria-rowcount');
	report.a6_rowindex = f.rows()[0].getAttribute('aria-rowindex') + ',' + f.rows()[2].getAttribute('aria-rowindex');
	const unknown = build({});
	unknown.page.recordsDisplay = undefined;
	unknown.dt.redraw();
	report.a6_unknown = unknown.table.getAttribute('aria-rowcount');
})();

// A7 - Space toggles the row checkbox through a bubbling change; aria-selected mirrors it.
(function () {
	const f = build();
	const seen = [];
	f.table.addEventListener('change', function (e) { seen.push(e.target.checked); });
	const cell = f.cell(0, 0);
	const ev = f.press(cell, ' ');
	report.a7_prevented = ev.defaultPrevented;
	report.a7_checked = f.rows()[0].querySelector('input').checked;
	report.a7_events = seen.join(',');
	report.a7_ariaSelected = f.rows()[0].getAttribute('aria-selected') + ',' + f.rows()[1].getAttribute('aria-selected');
	f.press(cell, ' ');
	report.a7_toggledOff = f.rows()[0].getAttribute('aria-selected');
	const noSel = build({ noSelection: true });
	const e2 = noSel.press(noSel.cell(0, 0), ' ');
	report.a7_noSelectionIgnored = e2.defaultPrevented === false;
})();

// A8 - Shift+Arrow grows a page-scoped range from the anchor and shrinks it again.
(function () {
	const f = build();
	const checked = function () { return f.rows().map(function (r) { return r.querySelector('input').checked ? 1 : 0; }).join(''); };
	f.press(f.cell(0, 0), 'ArrowDown', { shiftKey: true });
	report.a8_afterOne = checked();
	f.press(env.getActive(), 'ArrowDown', { shiftKey: true });
	report.a8_afterTwo = checked();
	f.press(env.getActive(), 'ArrowUp', { shiftKey: true });
	report.a8_shrunk = checked();
	f.press(env.getActive(), 'ArrowDown', { shiftKey: true });
	f.press(env.getActive(), 'ArrowDown', { shiftKey: true });
	report.a8_stopsAtEdge = checked();
})();

// A9 - Enter: sort on a header (Shift adds a key), toggles a checkbox cell, opens a lone control.
(function () {
	const f = build();
	const clicks = [];
	f.heads[0].querySelector('.dt-column-order').addEventListener('click', function (e) { clicks.push(!!e.shiftKey); });
	f.press(f.heads[0], 'Enter');
	f.press(f.heads[0], 'Enter', { shiftKey: true });
	report.a9_sortClicks = clicks.join(',');
	f.press(f.cell(0, 0), 'Enter');
	report.a9_selectEnter = f.rows()[0].querySelector('input').checked;
	let opened = 0;
	f.cell(2, 2).querySelector('a').addEventListener('click', function () { opened++; });
	f.press(f.cell(2, 2), 'Enter');
	report.a9_controlOpened = opened;
	f.press(f.selTh, 'Enter');
	report.a9_selectAll = f.all.checked;
})();

// A10 - cell mode: F2 focuses the first control, Escape returns to the cell, Tab cycles several controls.
(function () {
	const f = build();
	const cell = f.cell(1, 2);
	const second = doc.createElement('button');
	second.setAttribute('type', 'button');
	cell.appendChild(second);
	I.gridRefresh(f.table, f.ctx);
	f.press(cell, 'F2');
	report.a10_f2 = env.getActive() === cell.querySelector('a');
	const tab = f.press(env.getActive(), 'Tab');
	report.a10_tabCycles = env.getActive() === second && tab.defaultPrevented;
	f.press(env.getActive(), 'Tab');
	report.a10_tabWraps = env.getActive() === cell.querySelector('a');
	const esc = f.press(env.getActive(), 'Escape');
	report.a10_escape = env.getActive() === cell && esc.defaultPrevented;
	const lone = f.cell(0, 2);
	f.press(lone, 'F2');
	const t2 = f.press(env.getActive(), 'Tab');
	report.a10_loneControlTabIsNative = t2.defaultPrevented === false;
})();

// A11 - Home/End/Ctrl+Home and PageDown through the real key map.
(function () {
	const f = build({ pages: 3 });
	f.press(f.cell(0, 0), 'End');
	report.a11_end = cursorOf(f);
	f.press(env.getActive(), 'Home');
	report.a11_home = cursorOf(f);
	f.press(env.getActive(), 'End', { ctrlKey: true });
	report.a11_ctrlEnd = cursorOf(f);
	f.press(env.getActive(), 'ArrowDown');
	f.press(env.getActive(), 'PageDown');
	report.a11_page = f.page.page;
	report.a11_pageCursor = cursorOf(f);
	report.a11_pageFocus = env.getActive() === f.cell(0, 2);
	report.a11_announced = f.table.__juneauAnnouncerEl ? f.table.__juneauAnnouncerEl.textContent : null;
	f.press(env.getActive(), 'PageUp');
	f.press(env.getActive(), 'PageUp');
	report.a11_pageFloor = f.page.page;
	const single = build({ pages: 1 });
	const ev = single.press(single.cell(0, 0), 'PageDown');
	report.a11_singlePageIgnored = ev.defaultPrevented === false;
})();

// A12 - "/" focuses the search box when there is one; text entry is never intercepted.
(function () {
	const f = build();
	const wrap = doc.createElement('div');
	wrap.className = 'dt-container';
	f.table.parentNode.parentNode.appendChild(wrap);
	const noInput = f.press(f.cell(0, 0), '/');
	report.a12_noSearchIgnored = noInput.defaultPrevented === false;
	const search = doc.createElement('div');
	search.className = 'dt-search';
	const input = doc.createElement('input');
	input.setAttribute('type', 'search');
	search.appendChild(input);
	wrap.appendChild(search);
	// the view wrapper is looked up from the table; place the table inside it for this check
	wrap.appendChild(f.table.parentNode);
	const ev = f.press(f.cell(0, 0), '/');
	report.a12_focused = env.getActive() === input && ev.defaultPrevented;
	const typing = f.press(input, 'ArrowDown');
	report.a12_textEntryUntouched = typing.defaultPrevented === false;
})();

// A13 - opt-out: no roles, no roving tabindex, the scroll region keeps its tab stop, no key handling.
(function () {
	const f = build({ viewDef: { keyboardGrid: false } });
	report.a13_on = f.ctx._gridOn;
	report.a13_role = f.table.getAttribute('role');
	report.a13_cellTab = f.cell(0, 1).getAttribute('tabindex');
	report.a13_linkTab = f.cell(0, 2).querySelector('a').getAttribute('tabindex');
	report.a13_scrollTab = f.tabindexAtScroll;
	const ev = f.press(f.cell(0, 0), 'ArrowDown');
	report.a13_keyIgnored = ev.defaultPrevented === false;
})();

// A14 - the grid is a no-op until juneau-grid.js is loaded.
report.a14_wantedWithGrid = I.gridWanted({});
report.a14_wantedOptOut = I.gridWanted({ keyboardGrid: false });

// A15 - hidden columns: aria-colcount counts them, aria-colindex skips them.
(function () {
	const f = build({ hiddenCol: true });
	report.a15_colcount = f.table.getAttribute('aria-colcount');
})();

// A16 - the grid leaves aria-sort alone across a draw (the sort chain owns it).
(function () {
	const f = build();
	f.heads[0].setAttribute('aria-sort', 'ascending');
	f.dt.redraw();
	report.a16_ariaSortSurvives = f.heads[0].getAttribute('aria-sort');
})();

// A17 - a role=button control is reachable by F2; Tab is trapped only while a cell is in cell mode.
(function () {
	const f = build();
	const cell = f.cell(1, 1);
	const pseudo = doc.createElement('span');
	pseudo.setAttribute('role', 'button');
	cell.appendChild(pseudo);
	const second = doc.createElement('button');
	second.setAttribute('type', 'button');
	cell.appendChild(second);
	I.gridRefresh(f.table, f.ctx);
	f.press(cell, 'F2');
	report.a17_roleButtonFocused = env.getActive() === pseudo;
	f.press(env.getActive(), 'Escape');
	// Focus went back to the cell, so a Tab from the first control (focus placed there directly) is native.
	const tab = f.press(pseudo, 'Tab');
	report.a17_tabNativeOutsideCellMode = tab.defaultPrevented === false;
})();

// A18 - Space and Shift+Space on a sortable header sort; Shift+Space adds a key.
(function () {
	const f = build();
	const clicks = [];
	f.heads[0].querySelector('.dt-column-order').addEventListener('click', function (e) { clicks.push(!!e.shiftKey); });
	const plain = f.press(f.heads[0], ' ');
	f.press(f.heads[0], ' ', { shiftKey: true });
	report.a18_spaceSorts = clicks.join(',') + '/' + plain.defaultPrevented;
})();

// A19 - a plain click on a row checkbox sets the anchor and Shift+click selects the range from it.
(function () {
	const f = build();
	const boxes = function () { return f.rows().map(function (r) { return r.querySelector('input'); }); };
	const click = function (cb, shift) {
		cb.checked = !cb.checked;
		f.table.dispatch('click', { type: 'click', target: cb, shiftKey: !!shift, defaultPrevented: false, preventDefault: NOOP, stopPropagation: NOOP });
	};
	click(boxes()[0], false);
	click(boxes()[2], true);
	report.a19_range = boxes().map(function (b) { return b.checked ? 1 : 0; }).join('');
})();

// A20 - the edit action is looked up inside the cell, never on a sibling cell of the row.
(function () {
	const f = build();
	const sibling = doc.createElement('button');
	sibling.dataset.juneauEdit = '1';
	f.cell(0, 2).appendChild(sibling);
	I.gridRefresh(f.table, f.ctx);
	report.a20_otherCellHasNoEdit = f.cell(0, 1).querySelector('[data-juneau-edit]') === null;
})();

// A21 - a collapsed column is counted in aria-colcount, and a redraw into an empty body keeps a header cursor that moves to the first row.
(function () {
	const f = build();
	f.dt.redraw([]);
	const empty = cursorOf(f);
	f.dt.redraw(['n1', 'n2']);
	report.a21_emptyThenData = empty + '|' + cursorOf(f);
	report.a21_colcount = f.table.getAttribute('aria-colcount');
})();

// A22 - aria-busy stays until every overlapping request has finished.
(function () {
	const f = build();
	f.dt.fire('preXhr.dt');
	f.dt.fire('preXhr.dt');
	f.dt.fire('xhr.dt');
	f.dt.redraw();
	const stillBusy = f.table.getAttribute('aria-busy');
	f.dt.fire('xhr.dt');
	f.dt.redraw();
	report.a22_busy = stillBusy + '/' + f.table.getAttribute('aria-busy');
})();

// A23 - a group header row is a navigable grid row: arrows reach it, Enter toggles it, its buttons are not tab stops,
// and it takes no record number.
(function () {
	const f = build();
	const gr = doc.createElement('tr');
	gr.className = 'juneau-view-group';
	gr.dataset.juneauGroupKey = 'k';
	gr.dataset.juneauGroupLevel = '0';
	const th = doc.createElement('th');
	th.setAttribute('colspan', '3');
	const tog = doc.createElement('button');
	tog.className = 'juneau-view-group-toggle';
	let toggled = 0;
	tog.addEventListener('click', function () { toggled++; });
	th.appendChild(tog);
	gr.appendChild(th);
	f.tbody.insertBefore(gr, f.rows()[1]);
	I.gridRefresh(f.table, f.ctx);
	f.press(f.cell(0, 1), 'ArrowDown');
	report.a23_onGroup = cursorOf(f);
	const ent = f.press(th, 'Enter');
	report.a23_enter = toggled + '/' + ent.defaultPrevented;
	report.a23_buttonTab = tog.getAttribute('tabindex');
	report.a23_rowindex = [gr.getAttribute('aria-rowindex'), f.rows()[2].getAttribute('aria-rowindex')].join(',');
	f.press(th, 'ArrowDown');
	report.a23_afterGroup = cursorOf(f);
})();

process.stdout.write(JSON.stringify(report));
