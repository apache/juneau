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
 * copy.cjs - always-on Node harness for copy-as-TSV / copy-as-Markdown / client CSV download: the cell rules, the
 * encoders, the scope order (selection, filtered rows, current page), the row limit, the clipboard paths and the
 * Ctrl/Cmd+C handler.  The table here is a small stand-in; every assertion lives in the Java test.
 *
 *   Usage:  node copy.cjs <path-to-juneau-renders.js> <path-to-juneau-views.js>
 *
 * Prints ONE JSON object to stdout.
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node copy.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

/** A fresh env with the browser surfaces the copy code feature-detects. */
function fresh(opts) {
	opts = opts || {};
	const env = makeEnv();
	env.isSecureContext = opts.secure !== false;
	env.calls = { clip: [], blobs: [], urls: [], revoked: [], exec: [], clicks: [] };
	env.navigator = opts.noClipboard ? {} : { clipboard: { writeText: function (t) {
		if (opts.clipboardThrows) { throw new Error('blocked'); }
		env.calls.clip.push(t);
		return opts.clipboardRejects ? Promise.reject(new Error('denied')) : Promise.resolve();
	} } };
	if (opts.clipboardGetterThrows) { env.navigator = Object.defineProperty({}, 'clipboard', { get: function () { throw new Error('no clipboard'); } }); }
	env.Blob = function Blob(parts, o) { this.parts = parts; this.type = o?.type; env.calls.blobs.push({ text: parts.join(''), type: this.type }); };
	env.URL = { createObjectURL: function () { env.calls.urls.push('blob:x'); return 'blob:x'; }, revokeObjectURL: function (u) { env.calls.revoked.push(u); } };
	env.document.execCommand = function (cmd) {
		const ta = env.body.querySelectorAll('textarea')[0];
		env.calls.exec.push({ cmd: cmd, value: ta ? ta.value : null, readonly: ta ? ta.getAttribute('readonly') : null,
			hidden: ta ? ta.getAttribute('aria-hidden') : null });
		if (opts.execThrows) { throw new Error('refused'); }
		return !opts.execFails;
	};
	const loaded = loadViews(rendersJsPath, viewsJsPath, env);
	env.warnings = [];
	env.window.console.warn = function (m) { env.warnings.push(String(m)); };
	return { env: env, NS: loaded.NS, I: loaded.I, doc: env.document };
}

const COLS = [
	{ data: 'id', title: 'ID' },
	{ data: 'name', title: 'Customer' },
	{ data: 'qty', title: 'Qty' },
	{ data: 'note', title: 'Note' },
	{ data: 'secret', title: 'Secret' }
];
const ROWS = [
	{ id: 1, name: 'Ann', qty: 5, note: '=1+1', secret: 's1' },
	{ id: 2, name: 'Bob', qty: -3, note: 'a|b', secret: 's2' },
	{ id: 3, name: 'Cy, "C"', qty: 7, note: 'two\nlines\ttab', secret: 's3' },
	{ id: 4, name: 'Di', qty: 0, note: null, secret: 's4' }
];

/** A stand-in table: a grid exposing the rows(), column() and on() surface the copy code reads. */
function table(f, opts) {
	opts = opts || {};
	const doc = f.doc;
	const tbl = doc.createElement('table');
	doc.body.appendChild(tbl);
	const all = (opts.rows || ROWS).slice();
	const page = opts.page || all;
	const handlers = {};
	const dt = {
		column: function (i) { return { visible: function () { return !(opts.hiddenIdx || [4]).includes(i); } }; },
		rows: function (sel) {
			const list = sel?.page === 'current' ? page : (opts.filtered || all);
			return { data: function () { return { toArray: function () { return list.slice(); } }; } };
		},
		on: function (ev, fn) { handlers[ev] = handlers[ev] || []; handlers[ev].push(fn); }
	};
	const viewDef = {
		id: 'orders', title: 'Orders',
		columns: [{ data: 'id' }, { data: 'name' }, { data: 'qty', exportFormat: 'number' }, { data: 'note', exportFormat: 'raw' }, { data: 'secret' }],
		ribbon: [{ type: 'export', id: 'copy', mode: 'copy', formats: ['tsv', 'markdown', 'csv'] }],
		...opts.viewDef
	};
	const selected = new Set();
	const snapshots = {};
	(opts.selected || []).forEach(function (id) {
		selected.add(String(id));
		const r = all.find(function (x) { return x.id === id; });
		if (r && !opts.noSnapshot) { snapshots[String(id)] = r; }
	});
	const ctx = {
		table: tbl, viewDef: viewDef, dataTable: dt, clientFiltered: !opts.server,
		optsColumns: COLS.map(function (c) { return { data: c.data, title: '' }; }),
		effectiveColumns: COLS.map(function (c, i) { return { data: c.data, title: opts.titles?.[c.data] || c.title, visible: i !== 4 }; }),
		selectionState: { selected: selected, snapshots: snapshots, rowIdField: 'id' }
	};
	return { ctx: ctx, tbl: tbl, handlers: handlers };
}

const report = {};
const run = [];            // async scenarios, awaited at the end

// A1 - cell rules: JS type inference when unset, explicit format ids, the guard flag and null.
(function () {
	const f = fresh();
	const c = f.I.copyCell;
	function show(v, fmt) { const r = c(v, fmt); return r.text + '|' + r.guard; }
	report.a1 = {
		numberUnset: show(-5, undefined), boolUnset: show(true, undefined), stringUnset: show('x', undefined),
		nullUnset: show(null, undefined), undefUnset: show(undefined, 'raw'),
		rawNumber: show(-5, 'raw'), rawFormula: show('=SUM(A1)', 'raw'),
		numberFmt: show(-5, 'number'), numberStr: show('12.50', 'number'), plusStr: show('+3', 'number'), minusStr: show('-3', 'number'), spaceStr: show(' -2', 'number'), expStr: show('1e21', 'number'), numberNaN: show(Number.NaN, 'number'),
		boolFmt: show(false, 'bool'), isoFmt: show('2026-12-22T10:15:00Z', 'iso'), unsafe: show('-5', 'unsafe-raw'),
		isoEpoch: show(0, 'iso'), isoMillis: show(1500, 'iso'), isoDate: show(new Date(1797934500000), 'iso'), isoBad: show(Number.NaN, 'iso'), bigNumber: show(1e21, 'number'), smallNumber: show(1e-7, 'number'), negSmall: show(-1.5e-7, 'number'),
		custom: show('+x', 'custom'), object: show({ a: 1 }, undefined), infinity: show(Infinity, undefined)
	};
	report.a1_guard = ['=a', '+a', '-a', '@a', '\ta', '\ra', '\na', ' =a', 'a=', ''].map(function (s) { return f.I.copyGuard(s); });
})();

// A2 - the encoders on one fixture: specials in headers and cells.
(function () {
	const f = fresh();
	const c = f.I.copyCell;
	const labels = ['ID', 'Cus|tomer', '=Qty', 'Note'];
	const rows = [
		[c(1, 'number'), c('Ann', 'raw'), c(5, 'number'), c('=1+1', 'raw')],
		[c(2, 'number'), c('Bob', 'raw'), c(-3, 'number'), c(String.raw`a|b\c`, 'raw')],
		[c(3, 'number'), c('Cy, "C"', 'raw'), c(7, 'number'), c('two\nlines\ttab', 'raw')],
		[c(4, 'number'), c('Di', 'unsafe-raw'), c(true, 'bool'), c(null, 'raw')]
	];
	report.a2_tsv = f.I.copyEncode('tsv', labels, rows);
	report.a2_md = f.I.copyEncode('markdown', labels, rows);
	report.a2_csv = f.I.copyEncode('csv', labels, rows);
	report.a2_empty = [f.I.copyEncode('tsv', ['A'], []), f.I.copyEncode('markdown', ['A'], []), f.I.copyEncode('csv', ['A'], [])];
})();

// A3 - scope order and the columns: selection, filtered rows, the server page.
(function () {
	const f = fresh();
	function plan(opts, kind) {
		const t = table(f, opts);
		const p = f.I.copyBuild(t.ctx, kind || 'tsv');
		return { scope: p.scope, count: p.count, total: p.total, labels: p.labels, truncated: p.truncated, missing: p.missing,
			ids: p.cells.map(function (r) { return r[0].text; }) };
	}
	report.a3_filtered = plan({ filtered: ROWS.slice(1, 3) });
	report.a3_selection = plan({ selected: [4, 2] });
	report.a3_selectionOffPage = plan({ server: true, page: ROWS.slice(0, 2), selected: [4] });
	report.a3_missing = plan({ selected: [2, 9], noSnapshot: false });
	report.a3_server = plan({ server: true, page: ROWS.slice(0, 2) });
	report.a3_renamed = plan({ titles: { name: 'Buyer' } }).labels;
	report.a3_hiddenExcluded = !report.a3_filtered.labels.includes('Secret');
	// Live rows: a selected row that changed after its snapshot was taken copies the value the table shows now.
	const live = { id: 2, name: 'Bob (live)', qty: 9, note: 'live', secret: 's2' };
	const liveTable = table(f, { server: true, page: [ROWS[0], live], selected: [2, 4] });
	const liveCells = f.I.copyBuild(liveTable.ctx, 'tsv').cells;
	report.a3_liveRow = { names: liveCells.map(function (r) { return r[1].text; }), ids: liveCells.map(function (r) { return r[0].text; }) };
	// Server paging with a sort that moved the row off the page: the snapshot stands in, in selection order.
	const paged = table(f, { server: true, page: [ROWS[3], ROWS[2]], selected: [1, 4] });
	const pagedPlan = f.I.copyBuild(paged.ctx, 'tsv');
	report.a3_serverSortedPage = { scope: pagedPlan.scope, ids: pagedPlan.cells.map(function (r) { return r[0].text; }), missing: pagedPlan.missing };
	// The result text counts rows in the reader's own locale format and keeps the missing-row note.
	report.a3_resultText = {
		one: f.I.copyResultText({ count: 1, truncated: false, missing: 0 }, 'Copied', 'tsv'),
		many: f.I.copyResultText({ count: 3, truncated: false, missing: 2 }, 'Downloaded', 'csv'),
		cut: f.I.copyResultText({ count: 2, total: 5, truncated: true, missing: 0 }, 'Copied', 'markdown')
	};
})();

// A4 - the row limit: default, an explicit value, a bad value (logged once as E-JS-136).
(function () {
	const f = fresh();
	const many = Array.from({ length: 25 }, (_, k) => ({ id: k + 1, name: 'n' + (k + 1), qty: k + 1, note: 'x', secret: 's' }));
	const small = table(f, { rows: many, viewDef: { copyMaxRows: 10 } });
	const p = f.I.copyBuild(small.ctx, 'tsv');
	report.a4_limited = { count: p.count, total: p.total, truncated: p.truncated };
	const bad = table(f, { rows: many, viewDef: { copyMaxRows: 'lots' } });
	const q = f.I.copyBuild(bad.ctx, 'tsv'); f.I.copyBuild(bad.ctx, 'tsv');
	report.a4_bad = { count: q.count, warnings: f.env.warnings.filter(function (w) { return w.includes('E-JS-136'); }).length };
	const zero = table(f, { rows: many, viewDef: { copyMaxRows: 0 } });
	report.a4_zero = f.I.copyBuild(zero.ctx, 'tsv').count;
	const over = table(f, { rows: many, viewDef: { copyMaxRows: 100001 } });
	report.a4_over = f.I.copyBuild(over.ctx, 'tsv').count;
	report.a4_limitFn = [f.I.copyLimit({ viewDef: {} }), f.I.copyLimit({ viewDef: { copyMaxRows: 5 } })];
})();

// A5 - runCopy to the clipboard: secure path, rejected write, non-secure fallback, fallback failure.
run.push((async function () {
	const f = fresh();
	const t = table(f, { selected: [1, 2] });
	await f.I.runCopy(t.ctx, 'tsv');
	const toast = f.doc.querySelector('.jc-export-toast');
	report.a5_secure = { clip: f.env.calls.clip.length, text: f.env.calls.clip[0], toast: toast ? toast.querySelector('.jc-export-toast-text').textContent : null,
		announced: t.tbl.__juneauAnnouncerEl ? t.tbl.__juneauAnnouncerEl.textContent : null };

	const g = fresh({ clipboardRejects: true });
	const u = table(g, { selected: [1] });
	await g.I.runCopy(u.ctx, 'markdown');
	report.a5_rejected = { clip: g.env.calls.clip.length, exec: g.env.calls.exec.length, execValue: g.env.calls.exec[0]?.value,
		taLeft: g.doc.querySelectorAll('textarea').length };

	const h = fresh({ secure: false });
	const v = table(h, {});
	const btn = h.doc.createElement('button'); h.doc.body.appendChild(btn); btn.focus();
	await h.I.runCopy(v.ctx, 'tsv');
	const ex = h.env.calls.exec[0] || {};
	report.a5_fallback = { clip: h.env.calls.clip.length, cmd: ex.cmd, readonly: ex.readonly, hidden: ex.hidden, startsWithLabels: String(ex.value).startsWith('ID\tCustomer'),
		taLeft: h.doc.querySelectorAll('textarea').length, focusRestored: h.doc.activeElement === btn,
		toast: h.doc.querySelector('.jc-export-toast-text')?.textContent };

	const k = fresh({ secure: false, execFails: true });
	const w = table(k, {});
	await k.I.runCopy(w.ctx, 'tsv');
	report.a5_failed = { toast: k.doc.querySelector('.jc-export-toast-text')?.textContent,
		error: !!k.doc.querySelector('.juneau-view-bulk-toast-alert') };

	const e = fresh();
	const x = table(e, { filtered: [] });
	await e.I.runCopy(x.ctx, 'tsv');
	report.a5_empty = { clip: e.env.calls.clip.length, toast: e.doc.querySelector('.jc-export-toast-text')?.textContent };

	const m = fresh();
	const y = table(m, { selected: [2, 9], noSnapshot: true });
	await m.I.runCopy(y.ctx, 'tsv');
	report.a5_missingNote = m.doc.querySelector('.jc-export-toast-text')?.textContent;

	const n = fresh();
	const many = Array.from({ length: 25 }, (_, k) => ({ id: k + 1, name: 'n', qty: k + 1, note: 'x', secret: 's' }));
	const z = table(n, { rows: many, viewDef: { copyMaxRows: 10 } });
	await n.I.runCopy(z.ctx, 'tsv');
	report.a5_truncated = n.doc.querySelector('.jc-export-toast-text')?.textContent;
})(),

// A6 - CSV download: one Blob, a text/csv type, a dated filename, no BOM, the CRLF encoding, URL released.
(async function () {
	const f = fresh();
	const t = table(f, { selected: [1, 2] });
	await f.I.runCopy(t.ctx, 'csv');
	const b = f.env.calls.blobs[0] || {};
	report.a6 = { blobs: f.env.calls.blobs.length, type: b.type, text: b.text, noBom: b.text ? b.text.codePointAt(0) !== 0xFEFF : null,
		urls: f.env.calls.urls.length, clip: f.env.calls.clip.length,
		toast: f.doc.querySelector('.jc-export-toast-text')?.textContent };
	const a = f.doc.querySelectorAll('a');
	report.a6_anchorsLeft = a.length;
	report.a6_name = f.I.copyFilename(t.ctx.viewDef, new Date(2026, 11, 22, 9, 5));
	report.a6_nameSanitized = f.I.copyFilename({ title: 'My / Orders: 1' }, new Date(2026, 0, 2, 3, 4));
})(),

// A7 - the Ctrl/Cmd+C handler: installed only for a copy item; guards; teardown.
(async function () {
	function event(tgt, data) {
		return { type: 'copy', target: tgt || null, clipboardData: { set: {}, setData: function (t, v) { this.set[t] = v; } }, defaultPrevented: false,
			preventDefault: function () { this.defaultPrevented = true; } };
	}
	const f = fresh();
	const t = table(f, { selected: [1, 2] });
	f.I.installCopy(t.ctx, t.ctx.viewDef);
	const ev = event(t.tbl); f.env.dispatchDocument('copy', ev);
	report.a7_selected = { prevented: ev.defaultPrevented, text: ev.clipboardData.set['text/plain'] };

	const input = f.doc.createElement('input'); t.tbl.appendChild(input); input.focus();
	const ev2 = event(input); f.env.dispatchDocument('copy', ev2);
	report.a7_inInput = { prevented: ev2.defaultPrevented, set: Object.keys(ev2.clipboardData.set).length };
	f.env.setActive(null);

	f.env.window.getSelection = function () { return { isCollapsed: false, toString: function () { return 'hello'; } }; };
	f.doc.getSelection = f.env.window.getSelection;
	const ev3 = event(t.tbl); f.env.dispatchDocument('copy', ev3);
	report.a7_textSelected = { prevented: ev3.defaultPrevented };
	f.env.window.getSelection = function () { return { isCollapsed: true, toString: function () { return ''; } }; };
	f.doc.getSelection = f.env.window.getSelection;

	const g = fresh();
	const u = table(g, { selected: [] });
	g.I.installCopy(u.ctx, u.ctx.viewDef);
	const ev4 = event(u.tbl); g.env.dispatchDocument('copy', ev4);
	report.a7_noSelection = { prevented: ev4.defaultPrevented };

	const h = fresh();
	const v = table(h, { selected: [1], viewDef: { ribbon: [{ type: 'export', id: 'export', mode: 'server', formats: ['csv'] }] } });
	h.I.installCopy(v.ctx, v.ctx.viewDef);
	const ev5 = event(v.tbl); h.env.dispatchDocument('copy', ev5);
	report.a7_noCopyItem = { prevented: ev5.defaultPrevented, installed: !!v.ctx._copyHandler };

	const w = table(f, { selected: [1] });
	f.I.installCopy(w.ctx, w.ctx.viewDef);
	f.I.releaseCopy(w.ctx);
	const ev6 = event(w.tbl); f.env.dispatchDocument('copy', ev6);
	report.a7_afterRelease = { fromReleased: !w.ctx._copyHandler };
})());

// A8 - accessible names and labels follow the selection and the data mode.
(function () {
	const f = fresh();
	const t = table(f, { selected: [1, 2, 3] });
	const s = table(f, { selected: [1] });
	const none = table(f, { server: true });
	report.a8 = {
		tsvSel: f.I.copyButtonText(t.ctx, 'tsv'), mdSel: f.I.copyButtonText(t.ctx, 'markdown'), csvSel: f.I.copyButtonText(t.ctx, 'csv'),
		one: f.I.copyButtonText(s.ctx, 'tsv'),
		clientNone: f.I.copyButtonText(table(f, {}).ctx, 'tsv'), serverNone: f.I.copyButtonText(none.ctx, 'tsv'), serverCsv: f.I.copyButtonText(none.ctx, 'csv')
	};
})();

// A9 - the copy text on rows with dates, nested values, dotted keys and numeric-looking strings; the Java test
// builds the same values through ExportFormat and the CSV writer and compares byte for byte.
(function () {
	const f = fresh();
	const rows = [
		{ id: 1, when: 1797934500000, epoch: 0, nested: { a: 1, b: [2, 'x'] }, 'flat.key': 'flat', c: { d: 'deep' }, numStr: '+3', plain: 'ok' },
		{ id: 2, when: 1500, epoch: 86400000, nested: [1, 2], 'flat.key': '-x', c: { d: '=1' }, numStr: ' -2', plain: '@at' },
		{ id: 3, when: 'text', epoch: null, nested: null, 'flat.key': null, c: null, numStr: '1e21', plain: '' }
	];
	const cols = [
		{ data: 'id', exportFormat: 'number' }, { data: 'when', exportFormat: 'iso' }, { data: 'epoch', exportFormat: 'iso' },
		{ data: 'nested', exportFormat: 'raw' }, { data: 'flat.key', exportFormat: 'raw' }, { data: 'c.d', exportFormat: 'raw' },
		{ data: 'numStr', exportFormat: 'number' }, { data: 'plain' }
	];
	const t = table(f, { rows: rows, viewDef: { columns: cols }, hiddenIdx: [] });
	t.ctx.optsColumns = cols.map(function (c) { return { data: c.data, title: '' }; });
	t.ctx.effectiveColumns = cols.map(function (c) { return { data: c.data, title: c.data }; });
	const p = f.I.copyBuild(t.ctx, 'csv');
	report.a9 = { csv: f.I.copyEncode('csv', p.labels, p.cells), tsv: f.I.copyEncode('tsv', p.labels, p.cells), labels: p.labels };
	// a responsive-collapsed column is only hidden on screen: it still copies
	const keys = f.I.exportColumnKeys ? f.I.exportColumnKeys(t.ctx) : p.labels;
	report.a9_allKeys = keys.length;
})();

// A10 - who owns a copy shortcut, the layers it never takes over, the not-available line and the clipboard failures.
run.push((async function () {
	function event(tgt) {
		return { type: 'copy', target: tgt || null, clipboardData: { set: {}, setData: function (t, v) { this.set[t] = v; } }, defaultPrevented: false,
			preventDefault: function () { this.defaultPrevented = true; } };
	}
	const toastOf = function (f) { return f.doc.querySelector('.jc-export-toast-text')?.textContent; };

	// two tables: the copy goes to the table the focus is in, and to no other
	const f = fresh();
	const t1 = table(f, { selected: [1] });
	const t2 = table(f, { selected: [2] });
	f.I.installCopy(t1.ctx, t1.ctx.viewDef);
	f.I.installCopy(t2.ctx, t2.ctx.viewDef);
	const inT2 = event(t2.tbl); f.env.dispatchDocument('copy', inT2);
	const outside = event(f.env.body); f.env.dispatchDocument('copy', outside);
	const noTarget = event(null); f.env.setActive(null); f.env.dispatchDocument('copy', noTarget);
	const inT1 = event(t1.tbl); f.env.dispatchDocument('copy', inT1);
	report.a10_owner = {
		t2Prevented: inT2.defaultPrevented, t2Text: inT2.clipboardData.set['text/plain'],
		outsidePrevented: outside.defaultPrevented, noTargetPrevented: noTarget.defaultPrevented,
		t1Prevented: inT1.defaultPrevented, t1Text: inT1.clipboardData.set['text/plain']
	};

	// a nested view table inside the first one owns its own copy events
	const inner = f.doc.createElement('table');
	inner.dataset.juneauView = 'inner';
	const cell = f.doc.createElement('td');
	inner.appendChild(cell);
	t1.tbl.appendChild(inner);
	const inInner = event(cell); f.env.dispatchDocument('copy', inInner);
	report.a10_nested = { prevented: inInner.defaultPrevented };

	// an event that something else already handled is left alone
	const handled = event(t1.tbl); handled.defaultPrevented = true; f.env.dispatchDocument('copy', handled);
	report.a10_alreadyHandled = { set: Object.keys(handled.clipboardData.set).length };

	// a menu or a listbox inside the table keeps its own copy; so does a selection whose text reads empty
	const menu = f.doc.createElement('div'); menu.setAttribute('role', 'menu');
	const item = f.doc.createElement('button'); menu.appendChild(item); t1.tbl.appendChild(menu);
	const inMenu = event(item); f.env.dispatchDocument('copy', inMenu);
	const list = f.doc.createElement('div'); list.setAttribute('role', 'listbox');
	const opt = f.doc.createElement('div'); list.appendChild(opt); t1.tbl.appendChild(list);
	const inList = event(opt); f.env.dispatchDocument('copy', inList);
	f.env.window.getSelection = function () { return { isCollapsed: false, toString: function () { return ''; } }; };
	f.doc.getSelection = f.env.window.getSelection;
	const emptyText = event(t1.tbl); f.env.dispatchDocument('copy', emptyText);
	report.a10_layers = { menu: inMenu.defaultPrevented, listbox: inList.defaultPrevented, emptySelection: emptyText.defaultPrevented };

	// selected rows whose data is gone: the shortcut says so instead of staying silent, and the button says the same
	const g = fresh();
	const m1 = table(g, { selected: [9], noSnapshot: true });
	g.I.installCopy(m1.ctx, m1.ctx.viewDef);
	const ev = event(m1.tbl); g.env.dispatchDocument('copy', ev);
	report.a10_missingShortcut = { prevented: ev.defaultPrevented, set: Object.keys(ev.clipboardData.set).length, toast: toastOf(g) };
	const h = fresh();
	const m2 = table(h, { selected: [8, 9], noSnapshot: true });
	await h.I.runCopy(m2.ctx, 'tsv');
	report.a10_missingButton = toastOf(h);

	// a clipboard that throws: before the call, as the call, or in the fallback
	const a = fresh({ clipboardThrows: true });
	await a.I.runCopy(table(a, { selected: [1] }).ctx, 'tsv');
	report.a10_throwsSync = { exec: a.env.calls.exec.length, toast: toastOf(a) };
	const b = fresh({ clipboardGetterThrows: true });
	await b.I.runCopy(table(b, { selected: [1] }).ctx, 'tsv');
	report.a10_throwsGetter = { exec: b.env.calls.exec.length, toast: toastOf(b) };
	const c = fresh({ clipboardRejects: true, execThrows: true });
	await c.I.runCopy(table(c, { selected: [1] }).ctx, 'tsv');
	report.a10_throwsFallback = { toast: toastOf(c), error: !!c.doc.querySelector('.juneau-view-bulk-toast-alert') };
})());

Promise.all(run).then(function () {
	process.stdout.write(JSON.stringify(report));
}, function (e) {
	console.error(String(e?.stack || e));
	process.exit(1);
});
