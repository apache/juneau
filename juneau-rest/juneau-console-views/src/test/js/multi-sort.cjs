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
 * multi-sort.cjs - always-on Node harness for multi-column sorting: the additive cycle, the key limit, the Shift
 * keyboard path, the position numerals and aria-sort on every sorted header, and the sort announcements.  The
 * DataTable here is a small stand-in that holds an order array and fires order.dt / draw.dt on draw().
 *
 *   Usage:  node multi-sort.cjs <path-to-juneau-renders.js> <path-to-juneau-views.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node multi-sort.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const env = makeEnv();
const { NS, I } = loadViews(rendersJsPath, viewsJsPath, env);
const doc = env.document;
const report = {};
const warnings = [];
env.window.console.warn = function (m) { warnings.push(String(m)); };

const TITLES = ['Name', 'Status', 'Owner', 'Age'];

/** Builds a table, DT2-shaped headers and a fake DataTable; wires the header sort chain. */
function build(opts) {
	opts = opts || {};
	const host = doc.createElement('div');
	const table = doc.createElement('table');
	const thead = doc.createElement('thead');
	const tr = doc.createElement('tr');
	thead.appendChild(tr);
	table.appendChild(thead);
	host.appendChild(table);
	doc.body.appendChild(host);
	const headers = TITLES.map(function (t) {
		const th = doc.createElement('th');
		const flex = doc.createElement('div');
		flex.className = 'dt-column-header';
		const title = doc.createElement('span');
		title.className = 'dt-column-title';
		title.textContent = t;
		const order = doc.createElement('span');
		order.className = 'dt-column-order';
		flex.appendChild(title);
		flex.appendChild(order);
		th.appendChild(flex);
		tr.appendChild(th);
		return th;
	});
	const hidden = opts.hidden || [];
	const handlers = {};
	let order = (opts.order || []).map(function (k) { return [k[0], k[1]]; });
	const dt = {
		order: function (o) {
			if (o === undefined) { return order.map(function (k) { return [k[0], k[1]]; }); }
			order = o.map(function (k) { return [k[0], k[1]]; });
			return { draw: function () {
				(handlers['order.dt'] || []).forEach(function (fn) { fn({ target: table }); });
				(handlers['draw.dt'] || []).forEach(function (fn) { fn({ target: table }); });
			} };
		},
		on: function (ev, fn) { handlers[ev] = handlers[ev] || []; handlers[ev].push(fn); },
		column: function (i) {
			return { header: function () { return headers[i]; }, visible: function () { return !hidden.includes(i); }, index: function () { return i; } };
		},
		columns: function () {
			return { every: function (fn) {
				TITLES.forEach(function (t, i) {
					fn.call({ index: function () { return i; }, header: function () { return headers[i]; }, search: function () { return ''; } });
				});
			} };
		}
	};
	const ctx = {
		dataTable: dt,
		viewDef: opts.viewDef || {},
		optsColumns: TITLES.map(function (t, i) { return { data: 'c' + i, title: t, searchable: false, visible: !hidden.includes(i) }; })
	};
	I.wireHeaderSortSearch(table, ctx);
	// Stands in for DataTables 2's own header click handler: it runs after Juneau's capture handler and honours a
	// swallowed (default-prevented) click, then applies the Shift-aware cycle.
	table.addEventListener('click', function (ev) {
		if (ev.defaultPrevented) { return; }
		const c = ev.target.closest('span.dt-column-order');
		if (!c) { return; }
		I.cycleColumnOrder(dt, headers.indexOf(c.closest('th')), !!ev.shiftKey, 8);
	});
	return { table: table, dt: dt, ctx: ctx, headers: headers,
		ctl: function (i) { return headers[i].querySelector('span.dt-column-order'); },
		announcer: function () { return table.__juneauAnnouncerEl ? table.__juneauAnnouncerEl.textContent : null; } };
}

function summary(dt) { return dt.order().map(function (k) { return k[0] + k[1][0]; }).join('+'); }
function click(f, i, shift) {
	const ev = new env.window.MouseEvent('click', { bubbles: true, cancelable: true, shiftKey: !!shift });
	ev.target = f.ctl(i);
	f.table.dispatch('click', ev);       // the table's capture handler runs first, as in a browser
	return ev;
}

// A1 - the additive cycle on the DT1-style control (cycleColumnOrder is the shared core).
(function () {
	const f = build();
	const dt = f.dt;
	I.cycleColumnOrder(dt, 1, false, 8);  report.a1_plainFirst = summary(dt);
	I.cycleColumnOrder(dt, 0, true, 8);   report.a1_addSecond = summary(dt);
	I.cycleColumnOrder(dt, 1, true, 8);   report.a1_flipFirstToDesc = summary(dt);
	I.cycleColumnOrder(dt, 1, true, 8);   report.a1_removeFirst = summary(dt);
	I.cycleColumnOrder(dt, 0, true, 8);   report.a1_soleAscToDesc = summary(dt);
	I.cycleColumnOrder(dt, 0, true, 8);   report.a1_soleDescToAsc = summary(dt);
	I.cycleColumnOrder(dt, 2, false, 8);  report.a1_plainReplaces = summary(dt);
	I.cycleColumnOrder(dt, 2, false, 8);  report.a1_plainDesc = summary(dt);
	I.cycleColumnOrder(dt, 2, false, 8);  report.a1_plainClears = summary(dt);
})();

// A2 - the key limit: an add past it is refused, an existing key still cycles.
(function () {
	const dt = build().dt;
	dt.order([[0, 'asc'], [1, 'asc']]);
	report.a2_refused = I.cycleColumnOrder(dt, 2, true, 2);
	report.a2_unchanged = summary(dt);
	report.a2_cycleAllowed = I.cycleColumnOrder(dt, 1, true, 2);
	report.a2_cycled = summary(dt);
})();

// A3 - sortKeyLimit: default, valid, and a bad value logged once (E-JS-135).
(function () {
	report.a3_default = I.sortKeyLimit({ viewDef: {} });
	report.a3_valid = I.sortKeyLimit({ viewDef: { maxSortKeys: 3 } });
	warnings.length = 0;
	const bad = { viewDef: { maxSortKeys: 99 } };
	report.a3_badFallsBack = I.sortKeyLimit(bad);
	I.sortKeyLimit(bad);
	report.a3_badWarnedOnce = warnings.filter(function (w) { return w.includes('E-JS-135'); }).length;
})();

// A4 - Shift+Enter / Shift+Space on the sort control reaches the click handlers as a Shift click.
(function () {
	const f = build();
	let seen = null;
	f.ctl(1).addEventListener('click', function (e) { seen = !!e.shiftKey; });
	['Enter', ' '].forEach(function (key, n) {
		seen = null;
		f.ctl(1).dispatch('keydown', { key: key, shiftKey: true, preventDefault: function () { /* no-op */ }, stopPropagation: function () { /* no-op */ } });
		report['a4_shift_' + n] = seen;
	});
	seen = null;
	f.ctl(1).dispatch('keydown', { key: 'Enter', shiftKey: false, preventDefault: function () { /* no-op */ }, stopPropagation: function () { /* no-op */ } });
	report.a4_plain = seen;
})();

// A5 - numerals, aria-sort and the accessible name follow a multi-key order.
(function () {
	const f = build({ order: [[1, 'asc'], [0, 'desc']] });
	I.refreshSortChain(f.table, f.ctx);
	report.a5_pos1 = f.headers[1].dataset.sortPos + '/' + f.headers[1].dataset.sortTotal;
	report.a5_pos2 = f.headers[0].dataset.sortPos + '/' + f.headers[0].dataset.sortTotal;
	report.a5_unsortedPos = f.headers[2].dataset.sortPos || null;
	report.a5_numeral = f.headers[1].querySelector('.juneau-view-sort-pos').textContent;
	report.a5_numeralHidden = f.headers[1].querySelector('.juneau-view-sort-pos').getAttribute('aria-hidden');
	report.a5_ariaSort = [f.headers[1].getAttribute('aria-sort'), f.headers[0].getAttribute('aria-sort'), f.headers[2].getAttribute('aria-sort')];
	report.a5_label = f.ctl(0).getAttribute('aria-label');
	report.a5_unsortedLabel = f.ctl(2).getAttribute('aria-label');
	report.a5_hint = f.ctl(2).getAttribute('title');
	// back to one key: numerals and positions go, aria-sort stays on the sole key, and is cleared elsewhere.
	f.dt.order([[1, 'asc']]).draw();
	report.a5_singleNoNumeral = f.headers[1].querySelector('.juneau-view-sort-pos') === null && f.headers[1].dataset.sortPos === undefined;
	report.a5_singleAria = [f.headers[1].getAttribute('aria-sort'), f.headers[0].getAttribute('aria-sort')];
	// limit 1: no hint.
	const one = build({ viewDef: { maxSortKeys: 1 } });
	report.a5_limitOneNoHint = one.ctl(0).getAttribute('title');
})();

// A6 - announcements after a Shift change, the limit message, and the hidden-column mention.
(function () {
	const f = build({ order: [[1, 'asc']] });
	click(f, 0, true);
	report.a6_added = f.announcer();
	click(f, 0, true);
	report.a6_flipped = f.announcer();
	const g = build({ order: [[0, 'asc'], [1, 'asc']], viewDef: { maxSortKeys: 2 } });
	const ev = click(g, 2, true);
	report.a6_limitMsg = g.announcer();
	report.a6_limitUnchanged = summary(g.dt);
	report.a6_limitSwallowed = ev.defaultPrevented === true;
	const h = build({ order: [[1, 'asc'], [2, 'asc']], hidden: [2] });
	click(h, 0, true);
	report.a6_hidden = h.announcer();
	report.a6_hiddenPos = h.headers[0].dataset.sortPos + '/' + h.headers[0].dataset.sortTotal;
})();

// A7 - limit 1: a Shift-click behaves as a plain click.
(function () {
	const f = build({ order: [[0, 'asc']], viewDef: { maxSortKeys: 1 } });
	click(f, 1, true);
	report.a7_replaced = summary(f.dt);
})();

// A8 - a default order that names more keys than the limit is clamped.
(function () {
	const cols = [{ data: 'a' }, { data: 'b' }, { data: 'c' }];
	const order = [{ data: 'a', dir: 'asc' }, { data: 'b', dir: 'asc' }, { data: 'c', dir: 'desc' }];
	report.a8_clamped = I.resolveOrder({ maxSortKeys: 2, defaultOrder: order }, cols).length;
	report.a8_default = I.resolveOrder({ defaultOrder: order }, cols).length;
})();

process.stdout.write(JSON.stringify(report));
