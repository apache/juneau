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
 * table-live-rows.cjs - Node harness for the `rows` card role in juneau-views.js (NS.tableBus.rowsRole).
 *
 *   Usage:  node table-live-rows.cjs <juneau-bus.js> <juneau-renders.js> <juneau-views.js> <juneau-ribbon.js> <juneau-search.js>
 *
 * Drives live row frames against a hand-built table ctx and a fake DataTables API with deterministic timers and
 * clock.  Prints ONE JSON object to stdout; every assertion lives in ViewsJs_TableLiveRows_Test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeEnv } = require('./views-dom-shim.cjs');

const scripts = process.argv.slice(2);
if (scripts.length !== 5) {
	console.error('usage: node table-live-rows.cjs <bus> <renders> <views> <ribbon> <search>');
	process.exit(2);
}

const errors = [];
const con = Object.assign(Object.create(console), {
	error: function (...a) { errors.push(a.join(' ')); },
	warn: function (...a) { errors.push('WARN ' + a.join(' ')); }
});
const env = makeEnv();
env.window.console = con;

// Deterministic time: timers fire only inside advance(); Date.now() is the same clock.
let now = 1000000;
let timerSeq = 0;
const timers = new Map();
function fakeSetTimeout(fn, ms) { const id = ++timerSeq; timers.set(id, { at: now + (ms || 0), fn: fn, seq: id }); return id; }
function fakeClearTimeout(id) { timers.delete(id); }
function advance(ms) {
	const end = now + ms;
	for (;;) {
		let next = null;
		timers.forEach(function (t) { if (t.at <= end && (next == null || t.at < next.at || (t.at === next.at && t.seq < next.seq))) next = t; });
		if (!next) {
			break;
		}
		timers.delete(next.seq);
		now = Math.max(now, next.at);
		next.fn();
	}
	now = end;
}
class FakeDate extends Date { static now() { return now; } }

const sandbox = {
	window: env.window, document: env.document, console: con, Date: FakeDate,
	setTimeout: fakeSetTimeout, clearTimeout: fakeClearTimeout,
	setInterval: function () { return 0; }, clearInterval: function () { /* no-op */ },
	queueMicrotask: queueMicrotask, Promise: Promise,
	fetch: function () { return Promise.reject(new Error('no network in table-live-rows.cjs')); }
};
scripts.forEach(function (p) {
	// NOSONAR javascript:S1523 -- loading the production sources into a VM sandbox is this harness's mechanism.
	vm.runInNewContext(fs.readFileSync(path.resolve(p), 'utf8'), sandbox, { filename: path.basename(p) }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled scripts
});
const NS = env.window.JuneauViews;
const TB = NS.tableBus;
const J = v => JSON.stringify(v);

// A fake DataTables API over `store` ({data, tr}); `shown` lists the drawn indexes.  Records draws, reloads, adds.
function fakeDt(store, shown, tableEl) {
	const handlers = {};
	const log = { draws: [], reloads: [], invalidates: 0, adds: 0 };
	const dt = {
		log: log,
		on: function (evt, fn) { handlers[evt] ||= []; handlers[evt].push(fn); return dt; },
		fire: function (evt, e, a, b) { (handlers[evt] || []).forEach(function (fn) { fn(e, a, b); }); },
		rows: function (opts) {
			const idxs = opts?.page === 'current' ? shown.slice() : store.map(function (_, i) { return i; });
			return {
				every: function (cb) { idxs.forEach(function (i) { cb.call({ data: function () { return store[i].data; } }, i, 0, 0); }); },
				data: function () { return { toArray: function () { return idxs.map(function (i) { return store[i].data; }); } }; }
			};
		},
		row: function (idx) {
			const r = store[idx];
			return {
				length: r ? 1 : 0,
				node: function () { return r ? r.tr : null; },
				data: function (v) { if (arguments.length === 0) { return r ? r.data : null; } r.data = v; return this; },
				invalidate: function () { log.invalidates++; return this; },
				remove: function () { store.splice(idx, 1); return this; }
			};
		},
		table: function () { return { node: function () { return tableEl; } }; },
		page: { info: function () { return { page: 0, length: 25, pages: 1, recordsDisplay: shown.length }; } },
		draw: function (paging) { log.draws.push(paging === undefined ? null : paging); dt.fire('draw.dt', { target: tableEl }); return dt; },
		ajax: { reload: function (cb, reset) { log.reloads.push(reset === undefined ? null : reset); } }
	};
	dt.row.add = function (data) { log.adds++; const tr = makeTr(data); store.push({ data: data, tr: tr }); return { draw: function () { return dt; } }; };
	return dt;
}

function makeTr(data) {
	const tr = env.el('tr');
	tr.dataset.juneauRowId = String(data.id);
	const td = env.el('td');
	td.textContent = data.name;
	const btn = env.el('button');
	btn.textContent = 'Act';
	td.appendChild(btn);
	tr.appendChild(td);
	tr.cells = [td];
	return tr;
}

// mode: 'server' | 'client'; inline: an inline-rows table (no ajax source).  Rows 1..3 are drawn; 9 exists but is off page.
function makeTable(mode, inline) {
	const host = env.el('div');
	const table = env.el('table');
	table.dataset.juneauView = 'orders';
	const tbody = env.el('tbody');
	table.appendChild(tbody);
	host.appendChild(table);
	env.body.appendChild(host);
	if (inline) {
		table.__juneauRows = [];
	}
	const store = [1, 2, 3, 9].map(function (n) { return { data: { id: String(n), name: 'n' + n }, tr: makeTr({ id: String(n), name: 'n' + n }) }; });
	const shown = [0, 1, 2];
	shown.forEach(function (i) { tbody.appendChild(store[i].tr); });
	const dt = fakeDt(store, shown, table);
	const ctx = {
		table: table, viewDef: { id: 'orders', dataMode: mode, dataUrl: '/api/orders', columns: [{ data: 'id' }, { data: 'name' }], ribbon: [] },
		dataTable: dt, activeState: {}, clientFiltered: mode !== 'server',
		selectionState: { selected: new Set(), rowIdField: 'id', snapshots: {} },
		optsColumns: [], bulkToolbar: { sizes: [], refresh: function (n) { this.sizes.push(n); } }
	};
	table.__juneauCtx = ctx;
	TB.bindTable(table, ctx);
	return { host: host, table: table, tbody: tbody, ctx: ctx, dt: dt, store: store, shown: shown };
}

const up = (key, name, extra) => ({ schemaVersion: 1, op: 'upsert', key: key, row: { id: key, name: name, ...extra } });
const rm = key => ({ schemaVersion: 1, op: 'remove', key: key });
const announcerText = t => { const a = t.table.__juneauAnnouncerEl; return a ? a.textContent : null; };
const trOf = (t, i) => t.store[i].tr;
const hasClass = (tr, c) => tr.classList.contains(c);
function errCount() { return errors.length; }
function bannerOf(x) { const b = x.table.__juneauPendingBanner; return b ? { text: b.textContent, role: b.getAttribute('role'), button: b.querySelector('button') ? b.querySelector('button').tagName : null, buttonText: b.querySelector('button') ? b.querySelector('button').textContent : null } : null; }

(function () {
	const out = { hasRowsRole: typeof TB.rowsRole === 'function' };
	if (!out.hasRowsRole) { process.stdout.write(J(out)); return; }

	// ---- validation ----
	let t = makeTable('server');
	const before = errCount();
	TB.rowsRole(t.table, t.ctx, { schemaVersion: 1, op: 'zap', key: '1' });
	advance(600);
	out.badOp = { errors: errors.slice(before), data: J(t.store[0].data), invalidates: t.dt.log.invalidates };
	errors.length = 0;
	TB.rowsRole(t.table, t.ctx, { schemaVersion: 2, op: 'upsert', key: '1', row: { id: '1', name: 'x' } });
	advance(600);
	out.badVersion = { errors: errors.slice(), data: J(t.store[0].data) };
	errors.length = 0;
	TB.rowsRole(t.table, t.ctx, { schemaVersion: 1, op: 'upsert', key: '1', row: { id: '2', name: 'x' } });
	advance(600);
	out.keyMismatch = { errors: errors.slice(), data: J(t.store[0].data) };
	errors.length = 0;
	TB.rowsRole(t.table, t.ctx, null);
	advance(600);
	out.nullIgnored = { errors: errors.slice(), invalidates: t.dt.log.invalidates };

	// ---- batching, delay, patch ----
	t = makeTable('client');
	TB.rowsRole(t.table, t.ctx, up('1', 'first'));
	TB.rowsRole(t.table, t.ctx, up('1', 'second'));
	TB.rowsRole(t.table, t.ctx, up('1', 'third'));
	TB.rowsRole(t.table, t.ctx, up('2', 'two'));
	advance(499);
	const early = J(t.store[0].data);
	advance(1);
	out.batch = { early: early, row1: J(t.store[0].data), row2: J(t.store[1].data), invalidates: t.dt.log.invalidates, draws: J(t.dt.log.draws) };
	out.highlight = { on: hasClass(trOf(t, 0), 'juneau-row-live') };
	advance(2499);
	out.highlight.stillOn = hasClass(trOf(t, 0), 'juneau-row-live');
	advance(1);
	out.highlight.off = !hasClass(trOf(t, 0), 'juneau-row-live');
	advance(1);
	out.announceBatch = announcerText(t);
	// a second patch restarts the timer rather than duplicating the class
	TB.rowsRole(t.table, t.ctx, up('1', 'again'));
	advance(500);
	advance(2000);
	TB.rowsRole(t.table, t.ctx, up('1', 'again2'));
	advance(500);
	advance(2000);
	out.highlightRestart = hasClass(trOf(t, 0), 'juneau-row-live');
	advance(600);
	out.highlightRestartEnd = !hasClass(trOf(t, 0), 'juneau-row-live');

	// server mode: patched in place with no redraw (a draw there would refetch)
	t = makeTable('server');
	TB.rowsRole(t.table, t.ctx, up('1', 'srv'));
	advance(500);
	out.serverPatch = { data: J(t.store[0].data), invalidates: t.dt.log.invalidates, draws: t.dt.log.draws.length, reloads: t.dt.log.reloads.length };

	// a frame that omits a field keeps that field's earlier value (on screen and when held off page)
	t = makeTable('server');
	t.store[0].data.canEdit = true;
	TB.rowsRole(t.table, t.ctx, up('1', 'merged'));
	advance(500);
	out.mergeOnScreen = J(t.store[0].data);
	TB.rowsRole(t.table, t.ctx, up('7', 'held', { canEdit: true }));
	advance(500);
	TB.rowsRole(t.table, t.ctx, up('7', 'held2'));
	advance(500);
	out.mergeHeld = J(t.ctx._rowFeed.pending.get('7').row);

	// ---- ghost ----
	t = makeTable('client');
	t.ctx.selectionState.selected.add('1');
	t.ctx.selectionState.selected.add('2');
	TB.rowsRole(t.table, t.ctx, rm('1'));
	advance(500);
	const tr1 = trOf(t, 0);
	const btn1 = tr1.querySelector('button');
	out.ghost = {
		cls: hasClass(tr1, 'juneau-row-removed'), disabled: btn1.hasAttribute('disabled'), ariaDisabled: btn1.getAttribute('aria-disabled'),
		label: tr1.querySelector('.juneau-row-removed-label') ? tr1.querySelector('.juneau-row-removed-label').textContent : null,
		labelClass: tr1.querySelector('.juneau-row-removed-label') ? tr1.querySelector('.juneau-row-removed-label').className : null,
		selected: J(Array.from(t.ctx.selectionState.selected)), invalidates: t.dt.log.invalidates
	};
	advance(1);
	out.ghostAnnounce = announcerText(t);
	TB.rowsRole(t.table, t.ctx, up('1', 'back'));
	advance(500);
	out.unGhost = {
		cls: hasClass(tr1, 'juneau-row-removed'), disabled: btn1.hasAttribute('disabled'), ariaDisabled: btn1.getAttribute('aria-disabled'),
		label: tr1.querySelector('.juneau-row-removed-label') != null, data: J(t.store[0].data)
	};
	advance(1);
	out.unGhostAnnounce = announcerText(t);

	// ---- off-screen ----
	t = makeTable('server');
	TB.rowsRole(t.table, t.ctx, rm('77'));
	advance(500);
	out.offscreenRemove = { banner: t.table.__juneauPendingBanner == null, invalidates: t.dt.log.invalidates };

	// no rowIdField: a quiet no-op
	t = makeTable('server');
	delete t.ctx.selectionState.rowIdField;
	errors.length = 0;
	TB.rowsRole(t.table, t.ctx, up('1', 'x'));
	advance(500);
	out.noRowId = { errors: errors.slice(), data: J(t.store[0].data) };

	// ---- announcements ----
	t = makeTable('client');
	TB.rowsRole(t.table, t.ctx, up('1', 'a'));
	advance(500); advance(1);
	out.announceOne = announcerText(t);
	TB.rowsRole(t.table, t.ctx, up('2', 'b'));
	TB.rowsRole(t.table, t.ctx, up('3', 'c'));
	advance(500); advance(1);
	out.announceTwo = announcerText(t);
	TB.rowsRole(t.table, t.ctx, rm('2'));
	TB.rowsRole(t.table, t.ctx, rm('3'));
	advance(500); advance(1);
	out.announceRemoved = announcerText(t);

	// ---- pending banner ----
	t = makeTable('server');
	TB.rowsRole(t.table, t.ctx, up('50', 'new1'));
	TB.rowsRole(t.table, t.ctx, up('51', 'new2'));
	advance(500);
	out.serverBanner = bannerOf(t);
	// off-page but loaded-elsewhere key 9 counts as pending (not on the drawn page)
	TB.rowsRole(t.table, t.ctx, up('9', 'nine'));
	advance(500);
	out.pendingOffPage = bannerOf(t).text;
	// coalesce: the same key twice counts once
	TB.rowsRole(t.table, t.ctx, up('50', 'new1b'));
	advance(500);
	out.pendingCoalesce = bannerOf(t).text;
	// a remove for a pending key drops it; a remove for an unknown key does nothing
	TB.rowsRole(t.table, t.ctx, rm('51'));
	TB.rowsRole(t.table, t.ctx, rm('999'));
	advance(500);
	out.removeCancelsPending = bannerOf(t).text;
	// Show: server reload from page one, banner gone, focus moves into the table
	t.table.__juneauPendingBanner.querySelector('button').dispatch('click');
	out.showServer = { reloads: J(t.dt.log.reloads), banner: t.table.__juneauPendingBanner == null, pending: t.ctx._rowFeed.pending.size,
		focusInTable: t.table.contains ? t.table.contains(env.document.activeElement) : null };

	// inline (client) table: "N new rows", Show folds the rows in memory and never reloads
	t = makeTable('client', true);
	TB.rowsRole(t.table, t.ctx, up('60', 'c1'));
	TB.rowsRole(t.table, t.ctx, up('9', 'nineNew'));
	TB.rowsRole(t.table, t.ctx, up('61', 'c2'));
	advance(500);
	out.clientBanner = bannerOf(t);
	t.table.__juneauPendingBanner.querySelector('button').dispatch('click');
	out.showClient = { adds: t.dt.log.adds, invalidates: t.dt.log.invalidates, reloads: t.dt.log.reloads.length, draws: t.dt.log.draws.length,
		row9: J(t.store[3].data), storeSize: t.store.length, banner: t.table.__juneauPendingBanner == null };

	// ---- fetch cut-off ----
	t = makeTable('server');
	TB.rowsRole(t.table, t.ctx, up('70', 'early'));
	advance(500);                       // pending 70, at = now
	advance(100);
	t.dt.fire('preXhr.dt', { target: t.table });
	advance(50);
	TB.rowsRole(t.table, t.ctx, up('71', 'late'));
	advance(500);                       // pending 71, received after the fetch began
	t.dt.fire('xhr.dt', { target: t.table }, {}, { data: [] });
	out.fetchCutoff = { keys: J(Array.from(t.ctx._rowFeed.pending.keys())), banner: bannerOf(t) ? bannerOf(t).text : null };
	// a failed fetch (no JSON) drops nothing
	t.dt.fire('preXhr.dt', { target: t.table });
	t.dt.fire('xhr.dt', { target: t.table }, {}, null);
	out.fetchFailed = J(Array.from(t.ctx._rowFeed.pending.keys()));

	// ---- gap reload ----
	t = makeTable('server');
	TB.rowsRole(t.table, t.ctx, up('80', 'p'));
	advance(500);
	TB.reloadAfterGap(t.table, t.ctx);
	out.gapReload = { reloads: J(t.dt.log.reloads), pending: t.ctx._rowFeed.pending.size, banner: t.table.__juneauPendingBanner == null };

	// ---- gap reload on a cached table: the catch-up is forced and finishes before the reload ----
	t = makeTable('client');
	const gapLog = [];
	const settle = [];
	t.ctx.rowCache = { sync: function (force) {
		gapLog.push('sync:' + force);
		// NOSONAR javascript:S7739 - the code under test feature-detects a thenable, so this stub must expose then
		return { then: function (ok) { settle.push(ok); return this; } };
	} };
	TB.reloadAfterGap(t.table, t.ctx);
	const reloadsBefore = t.dt.log.reloads.length;
	settle.forEach(function (ok) { ok(); });
	out.gapReloadCached = { sync: J(gapLog), reloadsBeforeSync: reloadsBefore, reloadsAfterSync: t.dt.log.reloads.length, pending: t.ctx._rowFeed.pending.size };
	// a failed catch-up still reloads
	t = makeTable('client');
	const failed = [];
	// NOSONAR javascript:S7739 - the code under test feature-detects a thenable, so this stub must expose then
	t.ctx.rowCache = { sync: function () { return { then: function (ok, bad) { failed.push(bad); return this; } }; } };
	TB.reloadAfterGap(t.table, t.ctx);
	failed.forEach(function (bad) { bad(new Error('x')); });
	out.gapReloadCachedFailed = t.dt.log.reloads.length;
	// a synchronous (non-thenable) answer reloads at once
	t = makeTable('client');
	t.ctx.rowCache = { sync: function () { return undefined; } };
	TB.reloadAfterGap(t.table, t.ctx);
	out.gapReloadCachedSync = t.dt.log.reloads.length;

	// ---- deferral ----
	t = makeTable('client');
	const cell = t.store[0].tr.cells[0];
	cell._juneauEditing = { busy: false };
	TB.rowsRole(t.table, t.ctx, up('1', 'while-editing'));
	TB.rowsRole(t.table, t.ctx, up('2', 'other'));
	advance(500);
	out.deferEditing = { row1: J(t.store[0].data), row2: J(t.store[1].data) };
	delete cell._juneauEditing;
	TB.flushRowFrames(t.table, t.ctx);
	out.deferEditingApplied = J(t.store[0].data);
	// in flight
	t = makeTable('client');
	t.store[1].tr.dataset.juneauInflight = '1';
	TB.rowsRole(t.table, t.ctx, up('2', 'a'));
	advance(500);
	out.deferInFlight = J(t.store[1].data);
	delete t.store[1].tr.dataset.juneauInflight;
	t.dt.draw();
	out.deferInFlightApplied = J(t.store[1].data);
	// last wins while deferred; a newer frame beats the deferred one
	t = makeTable('client');
	t.store[0].tr.cells[0]._juneauEditing = { busy: false };
	TB.rowsRole(t.table, t.ctx, up('1', 'v1'));
	advance(500);
	TB.rowsRole(t.table, t.ctx, up('1', 'v2'));
	advance(500);
	delete t.store[0].tr.cells[0]._juneauEditing;
	TB.flushRowFrames(t.table, t.ctx);
	out.deferLastWins = { data: J(t.store[0].data), invalidates: t.dt.log.invalidates };
	// a remove during an edit ghosts after the edit ends
	t = makeTable('client');
	t.store[0].tr.cells[0]._juneauEditing = { busy: false };
	TB.rowsRole(t.table, t.ctx, rm('1'));
	advance(500);
	out.deferRemoveDuring = hasClass(t.store[0].tr, 'juneau-row-removed');
	delete t.store[0].tr.cells[0]._juneauEditing;
	TB.flushRowFrames(t.table, t.ctx);
	out.deferRemoveAfter = hasClass(t.store[0].tr, 'juneau-row-removed');

	// ---- selection across live row feed: a removed row leaves only itself; an off-page selected row keeps its place ----
	t = makeTable('server');
	const st = t.ctx.selectionState;
	['1', '2', '9'].forEach(function (id) { st.selected.add(id); });
	st.snapshots['1'] = { id: '1', name: 'n1' };
	st.snapshots['2'] = { id: '2', name: 'n2' };
	st.snapshots['9'] = { id: '9', name: 'n9' };
	TB.rowsRole(t.table, t.ctx, rm('1'));
	TB.rowsRole(t.table, t.ctx, up('2', 'two-new'));
	TB.rowsRole(t.table, t.ctx, up('9', 'nine-new'));
	advance(500);
	out.selectionKept = { selected: J(Array.from(st.selected)), snapshotKeys: J(Object.keys(st.snapshots)),
		snap2: st.snapshots['2'].name, snap9: st.snapshots['9'].name };
	TB.rowsRole(t.table, t.ctx, rm('9'));
	advance(500);
	out.selectionOffPageRemove = { selected: J(Array.from(st.selected)), snapshotKeys: J(Object.keys(st.snapshots)) };

	// a ghost row in a nested view table never hides a row of the parent table from a copy
	t = makeTable('client');
	t.ctx.selectionState.snapshots = {};
	const nested = env.el('table');
	nested.dataset.juneauView = 'inner';
	const nbody = env.el('tbody');
	const ntr = makeTr({ id: '2', name: 'inner' });
	ntr.classList.add('juneau-row-removed');
	nbody.appendChild(ntr);
	nested.appendChild(nbody);
	t.store[0].tr.cells[0].appendChild(nested);
	t.ctx.effectiveColumns = [{ data: 'id', title: 'ID' }, { data: 'name', title: 'Name' }];
	t.ctx.optsColumns = [{ data: 'id' }, { data: 'name' }];
	t.dt.column = function () { return { visible: function () { return true; } }; };
	const cp = NS.init.copyBuild(t.ctx, 'tsv');
	out.nestedGhost = J(cp.cells.map(function (r) { return r[0].text; }));

	out.errors = errors.slice();
	process.stdout.write(J(out));
})();
