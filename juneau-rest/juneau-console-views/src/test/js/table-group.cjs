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
 * table-group.cjs - always-on Node harness for row grouping: the catalog config, the starting grouping, the header
 * rows (count, totals, collapse, continued), two levels, the server request and response, the selection of a group,
 * live patches, and the address-bar directive.  Every assertion lives in the Java test.
 *
 *   Usage:  node table-group.cjs <juneau-renders.js> <juneau-views.js> <juneau-search.js> <juneau-urlstate.js>
 *
 * Prints ONE JSON object to stdout.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const [rendersJsPath, viewsJsPath, searchJsPath, urlStateJsPath] = process.argv.slice(2);
if (!rendersJsPath || !viewsJsPath || !searchJsPath || !urlStateJsPath) {
	console.error('usage: node table-group.cjs <juneau-renders.js> <juneau-views.js> <juneau-search.js> <juneau-urlstate.js>');
	process.exit(2);
}

function fresh() {
	const env = makeEnv();
	const loaded = loadViews(rendersJsPath, viewsJsPath, env, searchJsPath);
	return { env: env, NS: loaded.NS, I: loaded.I, doc: env.document };
}

const COLS = [
	{ data: 'name', title: 'Customer' },
	{ data: 'region', title: 'Region', groupable: true },
	{ data: 'status', title: 'Status', groupable: true },
	{ data: 'qty', title: 'Qty', aggregate: 'sum', searchType: 'numeric' }
];
const ROWS = [
	{ id: 1, name: 'a', region: 'east', status: 'new', qty: 1 },
	{ id: 2, name: 'b', region: 'east', status: 'new', qty: 2 },
	{ id: 3, name: 'c', region: 'east', status: 'done', qty: 4 },
	{ id: 4, name: 'd', region: 'west', status: 'new', qty: 8 },
	{ id: 5, name: 'e', region: null, status: 'new', qty: 16 }
];

/** A stand-in table: DataTables' surface the grouping reads, over rows already in group order. */
function table(f, opts) {
	opts = opts || {};
	const tbl = f.doc.createElement('table');
	const tbody = f.doc.createElement('tbody');
	tbl.appendChild(tbody);
	f.doc.body.appendChild(tbl);
	const all = opts.rows || ROWS;
	const start = opts.start || 0;
	const end = opts.end == null ? all.length : opts.end;
	const nodes = all.map(function (r) {
		const tr = f.doc.createElement('tr');
		tr.dataset.juneauRowId = String(r.id);
		return tr;
	});
	const handlers = {};
	const fixed = [];
	const order = function () { return opts.order || []; };
	order.fixed = function (v) { fixed.push(v); };
	const draws = [];
	const dt = {
		column: function () { return { visible: function () { return true; } }; },
		columns: function () { return { search: function () { return { toArray: function () { return COLS.map(function () { return ''; }); } }; } }; },
		search: function () { return ''; },
		order: order,
		page: { info: function () { return { start: start, end: end }; } },
		rows: function (sel) {
			const page = sel?.page === 'current';
			const idx = [];
			for (let i = page ? start : 0; i < (page ? end : all.length); i++) {
				idx.push(i);
			}
			return {
				indexes: function () { return { toArray: function () { return idx; } }; },
				data: function () { return { toArray: function () { return idx.map(function (i) { return all[i]; }); } }; },
				count: function () { return idx.length; }
			};
		},
		row: function (i) { return { node: function () { return nodes[i]; }, data: function () { return all[i]; }, child: function () { return { each: function () {} }; } }; },
		table: function () { return { container: function () { return null; } }; },
		draw: function () { draws.push(1); },
		on: function (ev, fn) { handlers[ev] = handlers[ev] || []; handlers[ev].push(fn); }
	};
	nodes.slice(start, end).forEach(function (n) { tbody.appendChild(n); });
	const ctx = {
		table: tbl, dataTable: dt, clientFiltered: !opts.server,
		viewDef: { id: 'orders', columns: COLS, ...opts.viewDef },
		optsColumns: COLS.map(function (c) { return { data: c.data }; }),
		effectiveColumns: COLS.map(function (c) { return { data: c.data, title: c.title }; }),
		selectionState: { selected: new Set(), snapshots: {}, rowIdField: 'id' },
		urlExt: opts.urlExt, initialState: opts.initialState
	};
	return { ctx: ctx, tbl: tbl, tbody: tbody, handlers: handlers, fixed: fixed, draws: draws, dt: dt, nodes: nodes };
}

function setup(f, opts) {
	const t = table(f, opts);
	const o = { columns: t.ctx.optsColumns };
	f.I.groupPrepare(t.tbl, t.ctx, o);
	t.opts = o;
	return t;
}

function headers(t) { return t.tbl.querySelectorAll('tr.juneau-view-group'); }
function head(tr) {
	return {
		level: tr.dataset.juneauGroupLevel ?? null,
		key: tr.dataset.juneauGroupKey ?? null,
		text: tr.querySelector('button.juneau-view-group-toggle').textContent,
		expanded: tr.querySelector('button.juneau-view-group-toggle').getAttribute('aria-expanded'),
		label: tr.querySelector('button.juneau-view-group-toggle').getAttribute('aria-label'),
		aggs: tr.querySelector('.juneau-view-group-aggs') ? tr.querySelector('.juneau-view-group-aggs').textContent : null,
		continued: !!tr.querySelector('.juneau-view-group-continued'),
		colspan: tr.querySelector('th').getAttribute('colspan'),
		hidden: 'juneauGrouphide' in tr.dataset
	};
}

function sortedParams(s) { return { search: { value: s }, columns: [{ search: { value: '' } }], order: [{ column: 1, dir: 'asc' }, { column: 2, dir: 'asc' }, { column: 1, dir: 'desc' }, { column: 3, dir: 'asc' }, { column: 0, dir: 'asc' }] }; }
function drawParams(s, draw) { return { draw: draw, search: { value: s }, columns: [{ search: { value: '' } }], order: [{ column: 1, dir: 'asc' }] }; }

const report = {};

// B1 - the catalog config, and the cleaned grouping.
(function () {
	const f = fresh();
	const C = f.I.groupConfig;
	const cfg = C({ columns: COLS, group: { by: ['status', 'name', 'region', 'qty'], collapsed: true, count: false, maxGroups: 40 } });
	report.b1 = {
		none: C({ columns: [{ data: 'name' }] }),
		cols: cfg.cols.map(function (c) { return c.key; }),
		by: cfg.by, collapsed: cfg.collapsed, count: cfg.count, maxGroups: cfg.maxGroups,
		defaults: (function () { const d = C({ columns: COLS }); return [d.by.length, d.collapsed, d.count, d.maxGroups]; })(),
		clean: f.I.groupClean(cfg, ['region', 'region', 'name', 'status', 'x'], ['desc', 'asc'])
	};
})();

// B2 - the starting grouping: catalog, remembered, saved filter, address bar; orderFixed set before the table exists.
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region'] } } });
	const fromCatalog = { by: t.ctx._group.by, dirs: t.ctx._group.dirs, fixed: t.opts.orderFixed };
	const f2 = fresh();
	const t2 = setup(f2, { viewDef: { group: { by: ['region'] } }, initialState: { group: { by: ['status'], dirs: ['desc'] } }, urlExt: { group: { by: ['region', 'status'], dirs: ['asc', 'desc'] } } });
	const f3 = fresh();
	const t3 = setup(f3, { viewDef: { group: { by: ['region'] } }, initialState: { group: { by: ['status'], dirs: ['desc'] } } });
	const f4 = fresh();
	const t4 = setup(f4, {});
	report.b2 = {
		fromCatalog: fromCatalog,
		urlWins: { by: t2.ctx._group.by, dirs: t2.ctx._group.dirs, fixed: t2.opts.orderFixed },
		filterWins: { by: t3.ctx._group.by, dirs: t3.ctx._group.dirs },
		noneByDefault: { by: t4.ctx._group.by, fixed: t4.opts.orderFixed === undefined },
		released: (function () { f.I.groupRelease(t.tbl, t.ctx); return [t.ctx._group, t.tbl.__juneauGroup]; })()
	};
})();

// B3 - a client table, one level: header per run, count over the whole filtered set, totals, blank key.
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	const hs = headers(t).map(head);
	const rows = t.tbody.childNodes.map(function (n) { return n.dataset.juneauGroupKey ? 'H' : 'r'; }).join('');
	report.b3 = { headers: hs, shape: rows, fixedCalls: t.fixed.length };
})();

// B4 - collapse hides rows and their level-two headers; the choice is remembered per group; collapse all and expand all.
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region', 'status'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	const g = t.ctx._group;
	const east = JSON.stringify(['east']);
	f.I.groupToggle(t.tbl, t.ctx, east);
	const hiddenRows = t.nodes.filter(function (n) { return 'juneauGrouphide' in n.dataset; }).map(function (n) { return n.dataset.juneauRowId; });
	const hs = headers(t).map(head);
	const afterCollapse = { hiddenRows: hiddenRows, exceptions: Array.from(g.exceptions), east: hs.find(function (h) { return h.key === east; }) };
	const childHidden = hs.filter(function (h) { return h.level === '2' && h.hidden; }).length;
	f.I.groupToggle(t.tbl, t.ctx, east);
	const reopened = t.nodes.filter(function (n) { return 'juneauGrouphide' in n.dataset; }).length;
	f.I.groupSetAll(t.tbl, t.ctx, true);
	const allHidden = t.nodes.filter(function (n) { return 'juneauGrouphide' in n.dataset; }).length;
	const topExpanded = headers(t).map(head).filter(function (h) { return h.level === '1'; }).map(function (h) { return h.expanded; });
	f.I.groupSetAll(t.tbl, t.ctx, false);
	report.b4 = {
		afterCollapse: afterCollapse, childHidden: childHidden, reopened: reopened, allHidden: allHidden, topExpanded: topExpanded,
		headerCount: headers(t).length,
		afterExpandAll: t.nodes.filter(function (n) { return 'juneauGrouphide' in n.dataset; }).length,
		levels: headers(t).map(function (h) { return h.dataset.juneauGroupLevel; }).join('')
	};
})();

// B5 - a page that starts inside a group says "continued".
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region'] } }, start: 1, end: 4 });
	f.I.bindGroup(t.tbl, t.ctx);
	report.b5 = headers(t).map(head).map(function (h) { return [h.key, h.continued, h.text]; });
})();

// B6 - the server: request key, trimmed sort, response index, counts, overflow, tail cache for "continued".
(function () {
	const f = fresh();
	const t = setup(f, { server: true, viewDef: { group: { by: ['region', 'status'] }, maxSortKeys: 3 } });
	f.I.bindGroup(t.tbl, t.ctx);
	const g = t.ctx._group;
	const foot = f.I.footColumns(t.ctx.viewDef);
	const first = f.I.groupRequest(g, sortedParams(''), null, foot);
	const orderSent = (function () { const x = sortedParams(''); f.I.groupRequest(g, x, null, foot); return x.order.map(function (o) { return o.column + o.dir[0]; }).join(','); })();
	const again = f.I.groupRequest(g, sortedParams(''), null, foot);
	g.haveResponse = true;
	const afterResponse = f.I.groupRequest(g, sortedParams(''), null, foot);
	const changed = f.I.groupRequest(g, sortedParams('x'), null, foot);
	g.force = true;
	const forced = f.I.groupRequest(g, sortedParams('x'), null, foot);
	const json = { groups: [
		{ key: ['east', 'new'], count: 2, aggregates: { qty: 3 } },
		{ key: ['east', 'done'], count: 1, aggregates: { qty: 4 } },
		{ key: ['west', 'new'], count: 1, aggregates: { qty: 8 } },
		{ key: [null, 'new'], count: 1, aggregates: { qty: 16 } }
	], groupsMeta: { rows: 5, truncated: false, overflow: false } };
	t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, json); });
	f.I.groupPaint(t.tbl, t.ctx);
	const hs = headers(t).map(head);
	const idx = f.I.groupServerIndex(g, json);
	// overflow: no counts, no totals
	const f2 = fresh();
	const t2 = setup(f2, { server: true, viewDef: { group: { by: ['region'] } } });
	f2.I.bindGroup(t2.tbl, t2.ctx);
	t2.handlers['xhr.dt'].forEach(function (h) { h({ target: t2.tbl }, {}, { groups: [], groupsMeta: { rows: 5, truncated: false, overflow: true } }); });
	f2.I.groupPaint(t2.tbl, t2.ctx);
	// tail cache: page 1 ends at 2; the page that starts at 2 inside the same group says continued
	const f3 = fresh();
	const t3 = setup(f3, { server: true, viewDef: { group: { by: ['region'] } }, start: 0, end: 2 });
	f3.I.bindGroup(t3.tbl, t3.ctx);
	const tailKeys = Array.from(t3.ctx._group.tail.keys());
	report.b6 = {
		firstBy: first?.by, firstAgg: first?.aggregates, orderSent: orderSent, again: again, afterResponse: afterResponse, changed: changed?.by,
		forced: forced?.by,
		idxKeys: Array.from(idx.keys()), eastCount: idx.get(JSON.stringify(['east'])).count, eastNewQty: idx.get(JSON.stringify(['east', 'new'])).aggregates.qty,
		headers: hs.map(function (h) { return [h.level, h.text, h.aggs]; }),
		overflow: headers(t2).map(function (h) { return h.querySelector('button.juneau-view-group-toggle').textContent; }),
		tailKeys: tailKeys
	};
})();

// B7 - select a group: the whole filtered group on a client table; the loaded rows on a server table.
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	t.ctx.bulkToolbar = null;
	const n = f.I.groupSelect(t.tbl, t.ctx, JSON.stringify(['east']));
	report.b7 = { n: n, hasButton: !!t.tbl.querySelector('button.juneau-view-group-select') };
})();

// B8 - live rows: a client patch bumps the cache; a server patch marks the totals out of date.
(function () {
	const f = fresh();
	const t = setup(f, { server: true, viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, { groups: [{ key: ['east'], count: 3, aggregates: { qty: 7 } }], groupsMeta: { rows: 5, truncated: false, overflow: false } }); });
	f.I.groupAfterPatch(t.tbl, t.ctx);
	const stale = headers(t).some(function (h) { return (h.className || '').includes('juneau-view-group--stale'); });
	const f2 = fresh();
	const t2 = setup(f2, { viewDef: { group: { by: ['region'] } } });
	f2.I.bindGroup(t2.tbl, t2.ctx);
	const seq = t2.ctx._group.seq;
	f2.I.groupBump(t2.ctx);
	report.b8 = { stale: stale, bumped: t2.ctx._group.seq - seq, cacheCleared: t2.ctx._group.cache === null };
})();

// B8b - overlapping requests: a response to an older draw is not applied.
(function () {
	const f = fresh();
	const t = setup(f, { server: true, viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	const g = t.ctx._group;
	const foot = f.I.footColumns(t.ctx.viewDef);
	f.I.groupRequest(g, drawParams('', 1), null, foot);
	f.I.groupRequest(g, drawParams('x', 2), null, foot);
	const fire = function (json) { t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, json); }); };
	fire({ draw: 1, groups: [{ key: ['east'], count: 9, aggregates: { qty: 1 } }], groupsMeta: { rows: 9, truncated: false, overflow: false } });
	const afterOld = { have: g.haveResponse, asked: g.asked };
	fire({ draw: 2, groups: [{ key: ['east'], count: 2, aggregates: { qty: 1 } }], groupsMeta: { rows: 2, truncated: false, overflow: false } });
	report.b8b = { afterOld: afterOld, have: g.haveResponse, asked: g.asked };
})();

// B9 - saved filter facet and applying it.
(function () {
	const f = fresh();
	const t = setup(f, { viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	const before = f.I.groupReadState(t.ctx);
	f.I.groupApplyState(t.tbl, t.ctx, { by: ['status'], dirs: ['desc'] });
	const after = f.I.groupReadState(t.ctx);
	const orderCall = JSON.stringify(t.fixed.at(-1));
	f.I.groupApplyState(t.tbl, t.ctx, null);
	report.b9 = { before: before, after: after, orderCall: orderCall, back: f.I.groupReadState(t.ctx), draws: t.draws.length };
})();

// B10 - the address-bar directive.
(function () {
	const env = makeEnv();
	const loaded = loadViews(rendersJsPath, viewsJsPath, env, searchJsPath);
	vm.runInNewContext(fs.readFileSync(path.resolve(urlStateJsPath), 'utf8'), { window: env.window, console: { error: function () {}, warn: function () {}, log: function () {} } }, { filename: 'juneau-urlstate.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	const C = loaded.NS.urlState.builtins.group();
	const enc = C.serialize({ by: ['region', 'we:ird,name'], dirs: ['asc', 'desc'] });
	report.b10 = {
		enc: enc,
		round: JSON.stringify(C.parse(enc)),
		cap: JSON.stringify(C.parse('a,b,c')),
		dup: JSON.stringify(C.parse('a,a:desc')),
		empty: [C.isEmpty({ by: [] }), C.isEmpty(null), C.isEmpty({ by: ['a'], dirs: ['asc'] })]
	};
})();

// B8c - a partial server response (the scan stopped at its cap) is never painted as complete; functions pick the column's own total.
(function () {
	const f = fresh();
	const t = setup(f, { server: true, viewDef: { group: { by: ['region'] } } });
	f.I.bindGroup(t.tbl, t.ctx);
	t.handlers['xhr.dt'].forEach(function (h) { h({ target: t.tbl }, {}, { groups: [{ key: ['east'], count: 3, aggregates: { qty: 7 }, functions: { qty: { sum: 70 } } }], groupsMeta: { rows: 3, truncated: true, overflow: false, partial: true } }); });
	f.I.groupPaint(t.tbl, t.ctx);
	const h = headers(t)[0];
	const whole = fresh();
	const w = setup(whole, { server: true, viewDef: { group: { by: ['region'] } } });
	whole.I.bindGroup(w.tbl, w.ctx);
	w.handlers['xhr.dt'].forEach(function (x) { x({ target: w.tbl }, {}, { groups: [{ key: ['east'], count: 3, aggregates: { qty: 7 } }], groupsMeta: { rows: 3, truncated: false, overflow: false, partial: false } }); });
	whole.I.groupPaint(w.tbl, w.ctx);
	const wh = headers(w)[0];
	report.b8c = {
		partial: t.ctx._group.partial, cls: h.className, count: h.querySelector('.juneau-view-group-count').textContent,
		aggs: h.querySelector('.juneau-view-group-aggs').textContent, note: h.textContent.includes('partial'),
		wholePartial: w.ctx._group.partial, wholeCls: wh.className, wholeAggs: wh.querySelector('.juneau-view-group-aggs').textContent
	};
})();

console.log(JSON.stringify(report));
