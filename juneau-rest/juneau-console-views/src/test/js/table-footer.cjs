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
 * table-footer.cjs - always-on Node harness for the footer totals: the total rules (sum, avg, min, max, count over
 * null, blank and unreadable cells), the compensated sum, the display formats, the footer DOM, the server request
 * key, and the live-patch stale mark.  Every assertion lives in the Java test.
 *
 *   Usage:  node table-footer.cjs <path-to-juneau-renders.js> <path-to-juneau-views.js> <path-to-juneau-search.js>
 *
 * Prints ONE JSON object to stdout.
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
const searchJsPath = process.argv[4];
if (!rendersJsPath || !viewsJsPath || !searchJsPath) {
	console.error('usage: node table-footer.cjs <juneau-renders.js> <juneau-views.js> <juneau-search.js>');
	process.exit(2);
}

function fresh() {
	const env = makeEnv();
	const loaded = loadViews(rendersJsPath, viewsJsPath, env, searchJsPath);
	return { env: env, NS: loaded.NS, I: loaded.I, doc: env.document };
}

const COLS = [
	{ data: 'name', title: 'Customer' },
	{ data: 'qty', title: 'Qty', aggregate: 'sum', searchType: 'numeric' },
	{ data: 'price', title: 'Price', aggregate: 'avg', searchType: 'numeric', aggregateFormat: 'currency:USD' },
	{ data: 'placed', title: 'Placed', aggregate: 'max', searchType: 'timestamp' },
	{ data: 'ver', title: 'Version', aggregate: 'min', searchType: 'version' },
	{ data: 'note', title: 'Note', aggregate: 'count', searchType: 'string' }
];
const ROWS = [
	{ id: 1, name: 'Ann', qty: 5, price: '10.50', placed: '2026-12-01T10:00:00Z', ver: '1.10.0', note: 'a' },
	{ id: 2, name: 'Bob', qty: 7, price: '20.50', placed: '2026-12-03T10:00:00Z', ver: '1.2.0', note: '' },
	{ id: 3, name: 'Cy', qty: null, price: 'n/a', placed: null, ver: null, note: null },
	{ id: 4, name: 'Di', qty: '', price: '', placed: '', ver: '', note: 'd' }
];

/** A stand-in table with the DataTables surface the footer reads. */
function table(f, opts) {
	opts = opts || {};
	const tbl = f.doc.createElement('table');
	f.doc.body.appendChild(tbl);
	const handlers = {};
	const all = opts.rows || ROWS;
	const page = opts.page || all;
	const hidden = opts.hidden || [];
	const dt = {
		column: function (i) { return { visible: function () { return !hidden.includes(i); } }; },
		columns: function () { return { search: function () { return { toArray: function () { return COLS.map(function () { return ''; }); } }; } }; },
		search: function () { return opts.search || ''; },
		rows: function (sel) {
			const list = sel?.page === 'current' ? page : (opts.filtered || all);
			return { data: function () { return { toArray: function () { return list.slice(); } }; }, count: function () { return list.length; } };
		},
		on: function (ev, fn) { handlers[ev] = handlers[ev] || []; handlers[ev].push(fn); }
	};
	const ctx = {
		table: tbl, dataTable: dt, clientFiltered: !opts.server,
		viewDef: { id: 'orders', columns: COLS, footer: { label: 'Total', scope: 'filtered', maxRows: 100000, ...opts.footer } },
		optsColumns: COLS.map(function (c) { return { data: c.data }; }),
		effectiveColumns: COLS.map(function (c) { return { data: c.data, title: c.title }; }),
		selectionState: { selected: new Set(), snapshots: {}, rowIdField: 'id' }
	};
	return { ctx: ctx, tbl: tbl, handlers: handlers };
}

function val(root, key) { return root.querySelector('td[data-juneau-agg="' + key + '"]').querySelector('.juneau-view-foot-value').textContent; }

function show(r) { return r.value + '|' + r.kind + '|' + r.skipped; }
function dtParams(s) { return { search: { value: s }, columns: [{ search: { value: '' } }] }; }
function dtParamsWithDraw(s, draw) { return { draw: draw, search: { value: s }, columns: [{ search: { value: '' } }] }; }

const report = {};

// A1 - the total rules over one column.
(function () {
	const S = fresh().I.footScan;
	report.a1 = {
		sum: show(S('sum', 'numeric', [5, 7, null, '', '3'])),
		avg: show(S('avg', 'numeric', [5, 7, null, ''])),
		minNum: show(S('min', 'numeric', [5, -2, 7])),
		maxNum: show(S('max', 'numeric', [5, -2, 7])),
		count: show(S('count', 'string', ['a', '', null, 'b', '  '])),
		empty: show(S('sum', 'numeric', [null, '', ' '])),
		emptyCount: show(S('count', 'string', [])),
		skipped: show(S('sum', 'numeric', [1, 'x', 2])),
		maxTime: S('max', 'timestamp', ['2026-12-01T10:00:00Z', '2026-12-03T10:00:00Z']).value,
		minVersion: show(S('min', 'version', ['1.10.0', '1.2.0', null])),
		maxVersion: show(S('max', 'version', ['1.10.0', '1.2.0']))
	};
	// Compensated sum: a plain left-to-right sum of these loses the 1.
	const big = [1e16, 1, -1e16];
	report.a1_comp = S('sum', 'numeric', big).value;
	let tenths = [];
	for (let i = 0; i < 10; i++) {
		tenths.push(0.1);
	}
	report.a1_tenths = S('sum', 'numeric', tenths).value;
})();

// A2 - display formats.
(function () {
	const F = fresh().I.footFormat;
	report.a2 = {
		nullIsNull: F({ value: null, kind: 'number' }, null) === null,
		integer: F({ value: 1234.6, kind: 'number' }, 'integer'),
		integerRef: (1235).toLocaleString(undefined, { maximumFractionDigits: 0 }),
		percent: F({ value: 0.256, kind: 'number' }, 'percent'),
		percentRef: (0.256).toLocaleString(undefined, { style: 'percent', maximumFractionDigits: 2 }),
		currency: F({ value: 1234.5, kind: 'number' }, 'currency:USD'),
		currencyRef: (1234.5).toLocaleString(undefined, { style: 'currency', currency: 'USD' }),
		badCurrency: F({ value: 12, kind: 'number' }, 'currency:???'),
		text: F({ value: '1.2.0', kind: 'text' }, null),
		time: F({ value: Date.parse('2026-12-03T10:00:00Z'), kind: 'time' }, 'datetime'),
		timeRef: new Date(Date.parse('2026-12-03T10:00:00Z')).toLocaleString()
	};
})();

// A3 - client footer DOM: one row, label cell, values, hidden names, dash for no value.
(function () {
	const f = fresh();
	const t = table(f);
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const tfoot = t.tbl.querySelector('tfoot.juneau-view-foot');
	const rows = tfoot.querySelectorAll('tr.juneau-view-foot-row');
	const tr = rows[0];
	const label = tr.querySelector('th');
	const sum = tr.querySelector('td[data-juneau-agg="qty"]');
	const note = tr.querySelector('td[data-juneau-agg="note"]');
	report.a3 = {
		rows: rows.length, scope: tr.dataset.scope ?? null,
		labelText: label.textContent, labelScope: label.getAttribute('scope'),
		cellCount: tr.childNodes.length,
		sumValue: sum.querySelector('.juneau-view-foot-value').textContent,
		sumName: sum.querySelector('.juneau-sr-only').textContent,
		noteValue: note.querySelector('.juneau-view-foot-value').textContent,
		pendingFlag: tfoot.getAttribute('aria-busy'),
		stored: t.ctx._foot.values.filtered.qty.value,
		allNamed: tfoot.querySelectorAll('td[data-juneau-agg]').every(function (td) { const n = td.querySelector('.juneau-sr-only'); return !!n && n.textContent.trim().length > 0; })
	};
})();

// A4 - scope both: page row first, labels say which rows.
(function () {
	const f = fresh();
	const t = table(f, { footer: { scope: 'both' }, page: ROWS.slice(0, 1) });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const rows = t.tbl.querySelectorAll('tr.juneau-view-foot-row');
	report.a4 = {
		rows: rows.length,
		first: rows[0].dataset.scope ?? null, second: rows[1].dataset.scope ?? null,
		firstLabel: rows[0].querySelector('th').textContent, secondLabel: rows[1].querySelector('th').textContent,
		pageSum: val(rows[0], 'qty'),
		allSum: val(rows[1], 'qty')
	};
})();

// A5 - a hidden column leaves the footer; the label moves with the first unaggregated visible column.
(function () {
	const f = fresh();
	const t = table(f, { hidden: [0] });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const tr = t.tbl.querySelector('tr.juneau-view-foot-row');
	report.a5 = { cells: tr.childNodes.length, th: tr.querySelectorAll('th').length, aggs: tr.querySelectorAll('td[data-juneau-agg]').length };
})();

// A6 - server request: the key goes with the first request and a changed filter, not with a sort or page.
(function () {
	const f = fresh();
	const t = table(f, { server: true });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const foot = t.tbl.__juneauFoot;
	const R = f.I.footRequestAggregates;
	const first = R(foot, dtParams(''), null);
	const again = R(foot, dtParams(''), null);
	foot.haveResponse = true;
	const afterResponse = R(foot, dtParams(''), null);
	const changed = R(foot, dtParams('ann'), null);
	foot.force = true;
	const forced = R(foot, dtParams('ann'), null);
	report.a6 = { first: first, again: again, afterResponse: afterResponse, changed: changed, forcedLen: forced?.length, busy: foot.pending };
	const f2 = fresh();
	const t2 = table(f2, { server: true, footer: { scope: 'page' } });
	f2.I.footPrepare(t2.tbl, t2.ctx);
	f2.I.bindFooter(t2.tbl, t2.ctx);
	report.a6_page = f2.I.footRequestAggregates(t2.tbl.__juneauFoot, dtParams(''), null);
})();

// A7 - server response fills the filtered total; a truncated scan shows approx; a live patch marks it stale.
(function () {
	const f = fresh();
	const t = table(f, { server: true });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	t.handlers['xhr.dt'].forEach(function (h) {
		h({ target: t.tbl }, {}, { aggregates: { qty: 12, price: 15.5, placed: '2026-12-03T10:00:00Z', ver: '1.2.0', note: 2 }, aggregatesMeta: { rows: 4, truncated: true, skipped: 0 } });
	});
	f.I.footPaint(t.tbl, t.ctx);
	const cell = function (k) { return t.tbl.querySelector('td[data-juneau-agg="' + k + '"]'); };
	const before = cell('qty').textContent;
	t.ctx._foot.stale = true;
	f.I.footPaint(t.tbl, t.ctx);
	report.a7 = { before: before, cls: cell('qty').getAttribute('class'), after: cell('qty').textContent, ver: cell('ver').querySelector('.juneau-view-foot-value').textContent };
})();

// A8 - overlapping requests: a response to an older draw never paints, the latest draw's response does.
(function () {
	const f = fresh();
	const t = table(f, { server: true });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const foot = t.tbl.__juneauFoot;
	f.I.footRequestAggregates(foot, dtParamsWithDraw('', 1), null);
	f.I.footRequestAggregates(foot, dtParamsWithDraw('ann', 2), null);
	const fire = function (json) { t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, json); }); };
	fire({ draw: 2, aggregates: { qty: 2 }, aggregatesMeta: { truncated: false } });
	fire({ draw: 1, aggregates: { qty: 99 }, aggregatesMeta: { truncated: false } });
	report.a8 = { qty: JSON.stringify(foot.values.filtered.qty), have: foot.haveResponse, pending: foot.pending };
	const f2 = fresh();
	const t2 = table(f2, { server: true });
	f2.I.footPrepare(t2.tbl, t2.ctx);
	f2.I.bindFooter(t2.tbl, t2.ctx);
	const foot2 = t2.tbl.__juneauFoot;
	f2.I.footRequestAggregates(foot2, dtParamsWithDraw('', 1), null);
	f2.I.footRequestAggregates(foot2, dtParamsWithDraw('ann', 2), null);
	t2.handlers['xhr.dt'].forEach(function (h) { h({ target: t2.tbl }, {}, { draw: 1, aggregates: { qty: 99 }, aggregatesMeta: { truncated: false } }); });
	report.a8_early = { have: foot2.haveResponse, pending: foot2.pending };
})();

// A9 - when a column carries several functions the footer reads its own function's total.
(function () {
	const f = fresh();
	const t = table(f, { server: true });
	f.I.footPrepare(t.tbl, t.ctx);
	f.I.bindFooter(t.tbl, t.ctx);
	const col = t.ctx._foot.cfg.cols.find(function (c) { return c.key === 'qty'; });
	const functions = { qty: {} };
	functions.qty[col.fn] = 4242;
	t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, { aggregates: { qty: 1 }, aggregatesMeta: { truncated: false, functions: functions } }); });
	const withFns = JSON.stringify(t.ctx._foot.values.filtered.qty);
	t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, { aggregates: { qty: 1 }, aggregatesMeta: { truncated: false } }); });
	report.a9 = { withFns: withFns, plain: JSON.stringify(t.ctx._foot.values.filtered.qty) };
})();

console.log(JSON.stringify(report));
