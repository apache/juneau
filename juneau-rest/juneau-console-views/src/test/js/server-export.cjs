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
 * server-export.cjs - always-on Node harness for the server-side filtered export client: the ribbon's server export
 * buttons (juneau-ribbon.js), the export envelope, the sync download, the async job following, the error handling,
 * and the accessibility behavior (juneau-views.js).  The ribbon and views scripts run in ONE sandbox over the DOM
 * shim, with scripted fetch / EventSource / URL / AbortController fakes.
 *
 * Usage:  node server-export.cjs <juneau-renders.js> <juneau-views.js> <juneau-ribbon.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeEnv } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
const ribbonJsPath = process.argv[4];
if (!rendersJsPath || !viewsJsPath || !ribbonJsPath) {
	console.error('usage: node server-export.cjs <juneau-renders.js> <juneau-views.js> <juneau-ribbon.js>');
	process.exit(2);
}
const sources = ['renders', 'views', 'ribbon'].map(function (k, i) {
	return fs.readFileSync(path.resolve([rendersJsPath, viewsJsPath, ribbonJsPath][i]), 'utf8');
});

function settle() {
	let p = Promise.resolve();
	for (let i = 0; i < 12; i++) {
		p = p.then(function () { return new Promise(function (r) { setImmediate(r); }); });
	}
	return p;
}

/** A fetch Response stand-in: ok/status, case-insensitive headers.get, text/json/blob. */
function response(status, opts) {
	opts = opts || {};
	const headers = {};
	Object.keys(opts.headers || {}).forEach(function (k) { headers[k.toLowerCase()] = opts.headers[k]; });
	let body = '';
	if (opts.body != null) {
		body = typeof opts.body === 'string' ? opts.body : JSON.stringify(opts.body);
	}
	return {
		ok: status >= 200 && status < 300,
		status: status,
		headers: { get: function (k) { return Object.hasOwn(headers, String(k).toLowerCase()) ? headers[String(k).toLowerCase()] : null; } },
		text: function () { return Promise.resolve(body); },
		json: function () { return Promise.resolve(JSON.parse(body)); },
		blob: function () { return Promise.resolve({ size: body.length, body: body }); }
	};
}

const COLUMNS = [
	{ data: null, _juneau: 'selection' },
	{ data: 'id', name: 'id' },
	{ data: 'name', name: 'name' },
	{ data: 'status', name: 'status', searchable: false },
	{ data: null, _juneau: 'actions' },
	{ data: 'hidden', name: 'hidden' }
];

const SERVER_ITEM = { type: 'export', id: 'export', mode: 'server', formats: ['csv', 'ndjson', 'json'] };

/**
 * Builds one scenario: a fresh env with views + ribbon loaded, a table, a stubbed DataTable, a context with the
 * server export installed, and the ribbon built from `opts.ribbon`.
 */
function scenario(opts) {
	opts = opts || {};
	const env = makeEnv();
	const log = { fetches: [], anchors: [], revoked: [], announced: [], errors: [], sources: [], toLocale: [] };
	const sandbox = {
		window: env.window, document: env.document,
		console: { error: function (m) { log.errors.push(String(m)); }, warn: function () {}, log: function () {} },
		setTimeout: function (fn) { if (typeof fn === 'function') { fn(); } return 0; },
		clearTimeout: function () {}, setInterval: function () { return 0; }, clearInterval: function () {},
		Promise: Promise,
		fetch: function (...a) { return env.callFetch(...a); }
	};
	if (!opts.noEventSource) {
		sandbox.EventSource = function FakeEventSource(url) {
			this.url = url; this.closed = false; this._l = {};
			log.sources.push(this);
		};
		sandbox.EventSource.prototype.addEventListener = function (t, fn) { this._l[t] = this._l[t] || []; this._l[t].push(fn); };
		sandbox.EventSource.prototype.close = function () { this.closed = true; };
		sandbox.EventSource.prototype.emit = function (t, data) { (this._l[t] || []).slice().forEach(function (fn) { fn({ data: data }); }); };
	}
	sandbox.AbortController = AbortController;
	sandbox.URL = {
		createObjectURL: function (b) { log.blobs = (log.blobs || []).concat([b]); return 'blob:fake/1'; },
		revokeObjectURL: function (u) { log.revoked.push(u); }
	};
	// An anchor created by the runner records its attributes when clicked.
	const origCreate = env.document.createElement;
	env.document.createElement = function (tag) {
		const n = origCreate(tag);
		if (String(tag).toLowerCase() === 'a') {
			n.click = function () { log.anchors.push({ href: n.getAttribute('href'), download: n.download, rel: n.rel }); };
		}
		return n;
	};
	if (opts.jquery) {
		env.window.jQuery = { fn: { dataTable: { Buttons: function () {} } } };
	}
	vm.runInNewContext(sources[0], sandbox, { filename: 'juneau-renders.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	vm.runInNewContext(sources[1], sandbox, { filename: 'juneau-views.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	vm.runInNewContext(sources[2], sandbox, { filename: 'juneau-ribbon.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	const NS = env.window.JuneauViews;
	const I = NS.init;

	// The table and its live region; every message the live region receives is recorded.
	const wrapper = env.el('div');
	wrapper.className = 'dt-container';
	env.body.appendChild(wrapper);
	const table = env.el('table');
	table.setAttribute('id', 'orders');
	if (opts.csrf !== false) {
		table.dataset.juneauCsrf = 'tok-123';
	}
	wrapper.appendChild(table);
	const announcer = env.el('div');
	env.body.appendChild(announcer);
	let current = '';
	Object.defineProperty(announcer, 'textContent', {
		get: function () { return current; },
		set: function (v) { current = v == null ? '' : String(v); if (current !== '') log.announced.push(current); }
	});
	table.__juneauAnnouncerEl = announcer;

	const state = { search: opts.search || '', order: opts.order || [[1, 'asc']], colSearch: opts.colSearch || {}, hidden: opts.hidden || { 5: true } };
	const dt = {
		search: function () { return state.search; },
		order: function () { return state.order; },
		column: function (i) {
			return {
				visible: function () { return !state.hidden[i]; },
				search: function () { return state.colSearch[i] || ''; }
			};
		}
	};
	const viewDef = {
		id: 'orders', dataMode: 'server', dataUrl: '/orders/data', exportUrl: '/orders/export', exportFilename: 'orders',
		columns: [{ data: 'id' }, { data: 'name' }, { data: 'status' }],
		ribbon: opts.ribbon || [SERVER_ITEM],
		...opts.viewDef
	};
	const ctx = {
		table: table, viewDef: viewDef, dataTable: dt, optsColumns: COLUMNS, activeState: opts.activeState || {},
		redraw: function () {}, nestedScope: opts.nestedScope
	};
	if (opts.urlExt) {
		ctx.urlExt = opts.urlExt;
	}
	I.installServerExport(ctx, viewDef);
	if (opts.noRunner) {
		ctx.runServerExport = undefined;
	}

	env.setFetch(function (url, init) {
		log.fetches.push({ url: url, method: init?.method, headers: init?.headers, body: init?.body });
		const h = opts.fetch || function () {
			return response(200, { headers: { 'Content-Disposition': 'attachment; filename="orders-20261221-101500.csv"; filename*=UTF-8\'\'orders-20261221-101500.csv' }, body: 'id,name\n1,a\n' });
		};
		return Promise.resolve(h(url, init, log.fetches.length));
	});

	const bar = NS.ribbon.build(viewDef, ctx);
	if (bar) {
		wrapper.appendChild(bar);
	}
	function exportButtons() { return bar ? bar.querySelectorAll('.jc-export-btn') : []; }
	function click(format, detail) {
		const b = exportButtons().find(function (x) { return x.dataset.exportFormat === format; });
		if (!b) {
			return false;
		}
		if (detail === 0) {
			b.focus();
		}
		b.dispatch('click', { detail: detail == null ? 1 : detail });
		return true;
	}
	function toast() { return env.body.querySelector('.jc-export-toast'); }
	return { env: env, NS: NS, I: I, ctx: ctx, log: log, bar: bar, viewDef: viewDef, table: table, announcer: announcer,
		buttons: exportButtons, click: click, toast: toast, state: state, sandbox: sandbox };
}

function labelOf(b) { return b.textContent; }
function toastInfo(s) {
	const t = s.toast();
	if (!t) {
		return null;
	}
	const link = t.querySelector('.jc-export-toast-download');
	return {
		text: t.querySelector('.jc-export-toast-text').textContent,
		hasCancel: !!t.querySelector('.jc-export-toast-cancel'),
		downloadHref: link ? link.getAttribute('href') : null,
		hasClose: !!t.querySelector('.juneau-view-bulk-toast-close'),
		role: t.getAttribute('role'),
		childTags: t.childNodes.map(function (c) { return c.tagName; })
	};
}
const STATUS_ROW = JSON.stringify({ contractVersion: undefined });

function resultJson(outcome, row, message) {
	return JSON.stringify({ outcome: outcome, message: message || 'orders-1.csv', row: row });
}
const JOB_202 = { jobId: 'j1', streamUrl: '/juneau-jobs/j1/stream', cancelUrl: '/juneau-jobs/j1/cancel', rowsExpected: 120431 };
const asyncResponse = function () { return response(202, { body: JOB_202 }); };

async function main() {
	const out = {};
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario();
		out.codes = { mode: s.NS.ribbon.EXPORT_MODE_ERROR, origin: s.I.EXPORT_ORIGIN_ERROR };
		out.hasSeams = ['buildServerRequest', 'runServerExport', 'exportColumnKeys', 'installServerExport'].every(function (k) { return typeof s.I[k] === 'function'; });
	}

	// ---- a: ribbon items ----
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario();
		out.a01 = s.buttons().map(function (b) {
			const icon = b.childNodes[0];
			return { format: b.dataset.exportFormat, text: labelOf(b), type: b.type, tag: b.tagName,
				iconAriaHidden: icon.getAttribute('aria-hidden'), iconTag: icon.tagName,
				classes: b.className, ribbonId: b.dataset.juneauRibbonId, disabled: b.disabled };
		});
	}
	{ // NOSONAR javascript:S1199 - scopes s, all per case
		const s = scenario({ jquery: true, ribbon: [{ type: 'export', id: 'export-buttons', mode: 'buttons', buttons: ['export-copy', 'excel'] }] });
		const all = s.bar.querySelectorAll('button');
		out.a02 = {
			serverButtons: s.buttons().length,
			buttons: all.map(function (b) { return { id: b.dataset.juneauRibbonId, disabled: b.disabled }; }),
			e69: s.log.errors.filter(function (m) { return m.includes('E-JS-69'); }).length
		};
	}
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario({ jquery: true, ribbon: [SERVER_ITEM, { type: 'export', id: 'export-buttons', mode: 'buttons', buttons: ['export-copy'] }] });
		out.a03 = {
			serverIds: s.buttons().map(function (b) { return b.dataset.juneauRibbonId; }),
			allIds: s.bar.querySelectorAll('button').map(function (b) { return b.dataset.juneauRibbonId; })
		};
	}
	{ // NOSONAR javascript:S1199 - scopes noMode, weird, mc per case
		const noMode = scenario({ jquery: true, ribbon: [{ type: 'export', buttons: ['export-copy'] }] });
		const weird = scenario({ jquery: true, ribbon: [{ type: 'export', id: 'x', mode: 'weird', buttons: ['export-copy'] }, { type: 'refresh' }] });
		weird.NS.ribbon.build(weird.viewDef, weird.ctx);
		const mc = weird.NS.ribbon.EXPORT_MODE_ERROR;
		out.a04 = {
			noModeButtons: noMode.bar.querySelectorAll('button').map(function (b) { return b.dataset.juneauRibbonId; }),
			noModeErrors: noMode.log.errors.length,
			weirdButtons: weird.bar.querySelectorAll('button').map(function (b) { return b.dataset.juneauRibbonId; }),
			weirdModeErrors: weird.log.errors.filter(function (m) { return m.includes(mc); }).length,
			weirdFlag: weird.ctx.__exportModeWarned === true
		};
	}

	// ---- b: the envelope ----
	{ // NOSONAR javascript:S1199 - scopes s, f, body per case
		const s = scenario({ search: 'foo', order: [[2, 'desc']], colSearch: { 2: '$contains(bar)' } });
		s.click('csv');
		await settle();
		const f = s.log.fetches[0];
		const body = JSON.parse(f.body);
		out.b01 = { count: s.log.fetches.length, method: f.method, url: f.url, format: body.format, columns: body.columns,
			length: body.request.length, draw: body.request.draw, start: body.request.start,
			search: body.request.search, order: body.request.order, colSearchValues: body.request.columns.map(function (c) { return c.search.value; }) };
		out.b02 = { columns: body.columns, requestColumnCount: body.request.columns.length };
	}
	{ // NOSONAR javascript:S1199 - scopes state, s, d, own, env, ownCmp, envCmp per case
		// the table's own hook and the export's envelope agree on the same state
		const state = { search: 'foo', order: [[2, 'desc']], colSearch: { 2: '$contains(bar)' }, activeState: { mine: true },
			viewDef: { ribbon: [SERVER_ITEM, { type: 'option', id: 'mine', title: 'Mine', column: 'status', value: 'open' }] } };
		const s = scenario(state);
		const d = {
			draw: 3, start: 50, length: 25, search: { value: 'foo', regex: false },
			order: [{ column: 2, dir: 'desc' }],
			columns: COLUMNS.map(function (c, i) {
				return { data: typeof c.data === 'string' ? c.data : null, name: c.name || '', searchable: c.searchable !== false, orderable: c.orderable !== false,
					search: { value: i === 2 ? '$contains(bar)' : '', regex: false } };
			})
		};
		// the table's own request for the same state: its request hook is the same merge the export reuses
		const own = structuredClone(s.I.buildServerRequest({ columns: COLUMNS }, s.viewDef,
			{ ribbonActiveState: function () { return s.ctx.activeState; } }, structuredClone(d)));
		s.click('csv');
		await settle();
		const env = JSON.parse(s.log.fetches[0].body).request;
		const ownCmp = structuredClone(own); ['draw', 'start', 'length'].forEach(function (k) { delete ownCmp[k]; });
		const envCmp = structuredClone(env); ['draw', 'start', 'length'].forEach(function (k) { delete envCmp[k]; });
		out.b03 = { equal: JSON.stringify(ownCmp) === JSON.stringify(envCmp), own: ownCmp, envelope: envCmp };
		out.b04 = {
			ownStatusSearch: own.columns[3].search.value, envStatusSearch: env.columns[3].search.value,
			ownColumn2: own.columns[2].search.value, envColumn2: env.columns[2].search.value,
			statusSearchable: env.columns[3].searchable
		};
	}
	{ // NOSONAR javascript:S1199 - scopes s, opts, settings, sent, f per case
		const s = scenario({ activeState: { tag: true, mine: true }, nestedScope: { param: 'parentId', parentId: function () { return 'p-9'; } },
			viewDef: { ribbon: [SERVER_ITEM,
				{ type: 'option', id: 'tag', title: 'Tag', param: 'tag', value: 'x y' },
				{ type: 'option', id: 'mine', title: 'Mine', column: 'status', value: 'open' }] } });
		s.env.window.JuneauDataTables = { ajax: function (url, extra) { return extra; } };
		const opts = s.I.buildOptions(s.viewDef, { ribbonActiveState: function () { return s.ctx.activeState; }, table: s.table, nestedScope: s.ctx.nestedScope });
		const settings = { url: '/orders/data' };
		const sent = {};
		opts.ajax.beforeSend({ setRequestHeader: function (k, v) { sent[k] = v; } }, settings);
		s.click('csv');
		await settle();
		const f = s.log.fetches[0];
		out.b05 = {
			tableUrl: settings.url, exportUrl: f.url, tableHeaders: sent,
			exportRequestTokenHeaders: Object.keys(f.headers).filter(function (k) { return k !== 'Content-Type' && k !== 'Accept'; })
				.reduce(function (m, k) { m[k] = f.headers[k]; return m; }, {}),
			contentType: f.headers['Content-Type'], accept: f.headers.Accept
		};
	}
	{ // NOSONAR javascript:S1199 - scopes bad, missing, origin, standalone per case
		const bad = scenario({ viewDef: { exportUrl: 'https://elsewhere.example/export' } });
		const missing = scenario({ viewDef: { exportUrl: undefined } });
		const origin = bad.I.EXPORT_ORIGIN_ERROR;
		bad.NS.ribbon.build(bad.viewDef, bad.ctx);
		bad.buttons()[0]?.dispatch('click', { detail: 1 });
		await settle();
		const standalone = scenario({ noRunner: true });
		out.b06 = {
			crossOriginUrlOk: bad.ctx.exportUrlOk,
			crossOriginDisabled: bad.buttons().map(function (b) { return b.disabled; }),
			crossOriginTitles: bad.buttons().map(function (b) { return b.getAttribute('title'); }),
			crossOriginErrors: bad.log.errors.filter(function (m) { return m.includes(origin); }).length,
			crossOriginFetches: bad.log.fetches.length,
			missingUrlDisabled: missing.buttons().map(function (b) { return b.disabled; }),
			standaloneDisabled: standalone.buttons().map(function (b) { return b.disabled; }),
			standaloneTitles: standalone.buttons().map(function (b) { return b.getAttribute('title'); })
		};
	}
	out.b07 = {
		mode: out.codes.mode, origin: out.codes.origin,
		modeCount: (sources[1] + '\n' + sources[2]).split('"' + out.codes.mode + '"').length - 1,
		originCount: (sources[1] + '\n' + sources[2]).split('"' + out.codes.origin + '"').length - 1,
		modeAnyCount: (sources[1] + '\n' + sources[2]).split(out.codes.mode).length - 1,
		originAnyCount: (sources[1] + '\n' + sources[2]).split(out.codes.origin).length - 1
	};

	// ---- c: sync ----
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario();
		s.click('csv');
		await settle();
		out.c01 = { anchors: s.log.anchors, revoked: s.log.revoked, announced: s.log.announced, fetches: s.log.fetches.length,
			anchorsInBody: s.env.body.querySelectorAll('a').length, busyAfter: s.ctx.exportBusy };
	}
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario({ fetch: function () { return response(200, { headers: { 'Content-Disposition': String.raw`attachment; filename="..\x"` }, body: 'x' }); } });
		s.click('ndjson');
		await settle();
		out.c02 = { anchors: s.log.anchors };
	}
	{ // NOSONAR javascript:S1199 - scopes release, gate, s, during, fetchesWhileBusy per case
		let release;
		const gate = new Promise(function (r) { release = r; });
		const s = scenario({ fetch: function () { return gate.then(function () { return response(200, { headers: { 'Content-Disposition': 'attachment; filename="a.csv"' }, body: 'x' }); }); } });
		s.click('csv');
		await settle();
		const during = s.buttons().map(function (b) { return { disabled: b.disabled, busy: b.getAttribute('aria-busy') }; });
		s.click('json');   // a second click while busy
		s.buttons().forEach(function (b) { b.dispatch('click', { detail: 1 }); });
		await settle();
		const fetchesWhileBusy = s.log.fetches.length;
		release();
		await settle();
		out.c03 = { during: during, after: s.buttons().map(function (b) { return { disabled: b.disabled, busy: b.getAttribute('aria-busy') }; }) };
		out.c04 = { fetchesWhileBusy: fetchesWhileBusy, fetchesAfter: s.log.fetches.length };
	}

	// ---- d: async ----
	{ // NOSONAR javascript:S1199 - scopes s, es per case
		const s = scenario({ fetch: asyncResponse });
		s.click('csv');
		await settle();
		const es = s.log.sources[0];
		out.d01 = { toast: toastInfo(s), sources: s.log.sources.length, esUrl: es ? es.url : null, announced: s.log.announced.slice(),
			busy: s.buttons().map(function (b) { return b.disabled; }), jobActive: s.ctx.exportJobActive, acceptHeader: s.log.fetches[0].headers.Accept };
		es.emit('progress', 'rows 1000 of 120431');
		es.emit('progress', 'rows 2000 of 120431');
		out.d02 = { toast: toastInfo(s), announcedAfterProgress: s.log.announced.slice() };
		es.emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 120431, bytes: 99, expiresAt: 't' }));
		await settle();
		out.d03a = { toast: toastInfo(s), announced: s.log.announced.slice(), busy: s.buttons().map(function (b) { return b.disabled; }), sourceClosed: es.closed };
	}
	{ // NOSONAR javascript:S1199 - scopes bad per case
		const bad = [];
		for (const url of ['javascript:alert(1)', 'https://elsewhere.example/x', '']) {
			const s = scenario({ fetch: asyncResponse });
			s.click('csv');
			await settle();
			s.log.sources[0].emit('result', resultJson('success', { downloadUrl: url, rows: 1 }));
			await settle();
			bad.push({ url: url, toast: toastInfo(s), announced: s.log.announced.slice(), links: s.env.body.querySelectorAll('a').length });
		}
		out.d03b = bad;
	}
	{ // NOSONAR javascript:S1199 - scopes s, cancel, f, cancelDisabled, noToken per case
		const s = scenario({ fetch: function (url, init, n) { return n === 1 ? asyncResponse() : response(200, { body: '{}' }); } });
		s.click('csv');
		await settle();
		const cancel = s.toast().querySelector('.jc-export-toast-cancel');
		cancel.dispatch('click', { detail: 1 });
		await settle();
		const f = s.log.fetches[1];
		const cancelDisabled = cancel.disabled;
		s.log.sources[0].emit('result', resultJson('cancelled', null, 'cancelled'));
		await settle();
		out.d04 = { url: f.url, method: f.method, body: f.body, headerKeys: Object.keys(f.headers).sort((a, b) => a.localeCompare(b)), requestTokenValue: Object.keys(f.headers).filter(function (k) { return f.headers[k] === 'tok-123'; }),
			cancelDisabled: cancelDisabled, toast: toastInfo(s), announced: s.log.announced.slice(), busy: s.buttons().map(function (b) { return b.disabled; }) };
		const noToken = scenario({ csrf: false, fetch: asyncResponse });
		noToken.click('csv');
		await settle();
		noToken.toast().querySelector('.jc-export-toast-cancel').dispatch('click', { detail: 1 });
		await settle();
		out.d04b = { fetches: noToken.log.fetches.length, announced: noToken.log.announced.slice() };
	}
	{ // NOSONAR javascript:S1199 - scopes s, es, signal, failed, noEs per case
		const s = scenario({ fetch: asyncResponse });
		s.click('csv');
		await settle();
		const es = s.log.sources[0];
		const signal = s.ctx.exportAbort.signal;
		s.I.releaseServerExport(s.ctx);
		await settle();
		out.d05 = { signalAborted: signal.aborted, sourceClosed: es.closed, busyAfter: s.ctx.exportBusy, jobActiveAfter: s.ctx.exportJobActive,
			abortCleared: s.ctx.exportAbort === null, toastGone: s.toast() === null };
		const failed = scenario({ fetch: asyncResponse });
		failed.click('csv');
		await settle();
		failed.log.sources[0].emit('result', resultJson('failure', null, 'disk full'));
		await settle();
		out.d05b = { announced: failed.log.announced.slice(), toast: toastInfo(failed), busy: failed.buttons().map(function (b) { return b.disabled; }) };
		const noEs = scenario({ fetch: asyncResponse, noEventSource: true });
		noEs.click('csv');
		await settle();
		out.d05c = { announced: noEs.log.announced.slice(), busy: noEs.buttons().map(function (b) { return b.disabled; }), toast: toastInfo(noEs) };
	}

	// ---- e: errors ----
	{ // NOSONAR javascript:S1199 - scopes msg, results, plain, long per case
		const msg = '120,431 rows match; export is limited to 100,000. Narrow the filters.';
		const results = {};
		for (const status of [400, 413, 429]) {
			const s = scenario({ fetch: function () { return response(status, { body: { message: msg } }); } });
			s.click('csv');
			await settle();
			results[status] = { toast: toastInfo(s), announced: s.log.announced.slice(), busy: s.buttons().map(function (b) { return b.disabled; }) };
		}
		const plain = scenario({ fetch: function () { return response(413, { body: msg }); } });
		plain.click('csv');
		await settle();
		results.plainText = toastInfo(plain);
		const long = scenario({ fetch: function () { return response(400, { body: { message: 'x'.repeat(500) } }); } });
		long.click('csv');
		await settle();
		results.longLen = toastInfo(long).text.length;
		out.e01 = results;
	}
	{ // NOSONAR javascript:S1199 - scopes trace, s, json200 per case
		const trace = 'java.lang.NullPointerException\n\tat org.example.Secret.run(Secret.java:42)';
		const s = scenario({ fetch: function () { return response(500, { body: trace }); } });
		s.click('csv');
		await settle();
		const json200 = scenario({ fetch: function () { return response(200, { headers: { 'Content-Type': 'application/json' }, body: '{"message":"oops"}' }); } });
		json200.click('csv');
		await settle();
		out.e02 = { toast: toastInfo(s), announced: s.log.announced.slice(), bodyLeaked: s.toast().textContent.includes('Secret') || s.announcer.textContent.includes('Secret'),
			json200Toast: toastInfo(json200), json200Anchors: json200.log.anchors.length };
	}
	{ // NOSONAR javascript:S1199 - scopes s, noCols per case
		const s = scenario({ fetch: function () { return Promise.reject(new Error('Failed to fetch')); } });
		s.click('csv');
		await settle();
		out.e03 = { announced: s.log.announced.slice(), toast: toastInfo(s), busy: s.buttons().map(function (b) { return b.disabled; }), exportBusy: s.ctx.exportBusy };
		const noCols = scenario();
		noCols.state.hidden = { 1: true, 2: true, 3: true, 5: true };
		noCols.click('csv');
		await settle();
		out.e03b = { fetches: noCols.log.fetches.length, announced: noCols.log.announced.slice() };
	}

	// ---- f: accessibility and hardening ----
	{ // NOSONAR javascript:S1199 - scopes kb, link, mouse, marker per case
		const kb = scenario({ fetch: asyncResponse });
		kb.click('csv', 0);
		await settle();
		kb.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		const link = kb.toast().querySelector('.jc-export-toast-download');
		const mouse = scenario({ fetch: asyncResponse });
		const marker = mouse.env.el('button');
		mouse.env.setActive(marker);
		mouse.click('csv', 1);
		await settle();
		mouse.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		out.f01 = { keyboardFlag: kb.ctx.exportKeyboard, keyboardFocused: kb.env.getActive() === link,
			mouseFlag: mouse.ctx.exportKeyboard, mouseFocusUnchanged: mouse.env.getActive() === marker };
	}
	{ // NOSONAR javascript:S1199 - scopes markup, s, j per case
		const markup = '<img src=x onerror=alert(1)>';
		const s = scenario({ fetch: function () { return response(400, { body: { message: markup } }); } });
		s.click('csv');
		await settle();
		const j = scenario({ fetch: asyncResponse });
		j.click('csv');
		await settle();
		j.log.sources[0].emit('progress', markup);
		out.f02 = { text: toastInfo(s).text, imgCount: s.env.body.querySelectorAll('img').length + j.env.body.querySelectorAll('img').length,
			toastChildTags: toastInfo(s).childTags, progressText: toastInfo(j).text, announced: s.log.announced.slice() };
	}
	{ // NOSONAR javascript:S1199 - scopes s, o, sample, viaHook, direct, si per case
		const s = scenario({ search: 'foo', activeState: { mine: true },
			viewDef: { columns: [{ data: 'id' }, { data: 'name' }, { data: 'x' }, { data: 'status' }],
				ribbon: [SERVER_ITEM, { type: 'option', id: 'mine', title: 'Mine', column: 'status', value: 'open' }] } });
		s.env.window.JuneauDataTables = { ajax: function (url, extra) { return extra; } };
		const o = s.I.buildOptions(s.viewDef, { ribbonActiveState: function () { return s.ctx.activeState; } });
		const sample = { draw: 2, start: 0, length: 10, columns: o.columns.map(function (c) {
			return { data: c.data, searchable: c.searchable !== false, search: { value: c.data === 'id' ? '$gt(1)' : '' } };
		}) };
		const viaHook = structuredClone(o.ajax.data(structuredClone(sample)));
		const direct = structuredClone(s.I.buildServerRequest({ columns: o.columns }, s.viewDef,
			{ ribbonActiveState: function () { return s.ctx.activeState; } }, structuredClone(sample)));
		const si = o.columns.findIndex(function (c) { return c.data === 'status'; });
		out.f03 = { same: JSON.stringify(viaHook) === JSON.stringify(direct), statusValue: viaHook.columns[si].search.value, statusSearchable: viaHook.columns[si].searchable,
			idValue: viaHook.columns[0].search.value, drawKept: viaHook.draw, lengthKept: viaHook.length,
			hasUrlHeaderHook: typeof o.ajax.beforeSend === 'function' };
	}

	// ---- g: review follow-ups ----
	{ // NOSONAR javascript:S1199 - scopes s per case
		const s = scenario({ order: [[1, 'asc'], [2, '']] });
		s.click('csv');
		await settle();
		out.g01 = JSON.parse(s.log.fetches[0].body).order || JSON.parse(s.log.fetches[0].body).request?.order || null;
	}
	{ // NOSONAR javascript:S1199 - scopes release, s per case
		let release = null;
		const s = scenario({ fetch: function (url, init, n) {
			if (n === 1) {
				return asyncResponse();
			}
			return new Promise(function (r) { release = function () { r(response(500, { body: '' })); }; });
		} });
		s.click('csv');
		await settle();
		s.toast().querySelector('.jc-export-toast-cancel').dispatch('click', { detail: 1 });
		await settle();
		s.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		release();
		await settle();
		out.g02 = { toast: toastInfo(s) };
	}
	{ // NOSONAR javascript:S1199 - scopes s, cancel per case
		const s = scenario({ fetch: function (url, init, n) { return n === 1 ? asyncResponse() : response(500, { body: '' }); } });
		s.click('csv');
		await settle();
		const cancel = s.toast().querySelector('.jc-export-toast-cancel');
		cancel.dispatch('click', { detail: 1 });
		await settle();
		out.g02b = { toast: toastInfo(s), cancelEnabled: !s.toast().querySelector('.jc-export-toast-cancel').disabled };
	}
	{ // NOSONAR javascript:S1199 - scopes s, bs, during per case
		const s = scenario({ fetch: asyncResponse });
		const bs = s.buttons();
		bs[1]._appDisabled = true;
		bs[1].disabled = true;
		s.click('csv');
		await settle();
		const during = s.buttons().map(function (b) { return b.disabled; });
		s.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		out.g03 = { during: during, after: s.buttons().map(function (b) { return b.disabled; }) };
	}
	{ // NOSONAR javascript:S1199 - scopes s, marker per case
		const s = scenario({ fetch: asyncResponse });
		const marker = s.env.el('input');
		s.click('csv', 0);
		await settle();
		s.env.setActive(marker);
		s.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		out.g04 = { focusStayed: s.env.getActive() === marker };
	}
	{ // NOSONAR javascript:S1199 - scopes s, kept per case
		const s = scenario({ fetch: asyncResponse });
		s.click('csv');
		await settle();
		s.log.sources[0].emit('result', resultJson('success', { downloadUrl: '/juneau-jobs/j1/download', rows: 5 }));
		await settle();
		s.click('csv');
		await settle();
		s.I.releaseServerExport(s.ctx, true);
		const kept = s.env.body.querySelectorAll('.jc-export-toast-download').length;
		s.I.releaseServerExport(s.ctx);
		out.g05 = { keptAfterSecondStartAndRebuildRelease: kept, afterFinalTeardown: s.env.body.querySelectorAll('.jc-export-toast').length };
	}
	process.stdout.write(JSON.stringify(out));
}

main().catch(function (e) {
	process.stdout.write(JSON.stringify({ harnessError: String(e?.stack || e) }));
});
