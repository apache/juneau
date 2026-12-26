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
 * saved-filters-apply.cjs - always-on Node harness for applyFilterState / readFilterState in juneau-views.js:
 * replace semantics, multi-key order, ribbon-default reset, and exactly one draw / request / filter event.
 *
 *   Usage:  node saved-filters-apply.cjs <juneau-renders.js> <juneau-views.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test (this script only OBSERVES).
 */
'use strict';

const path = require('node:path');
const { loadViews, makeEnv } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node saved-filters-apply.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const shimEnv = makeEnv();
shimEnv.realTimers = true;
const { NS, I } = loadViews(rendersJsPath, viewsJsPath, shimEnv);
const out = {};

function makeCtx(names, ribbon) {
	const state = { search: 'old', cols: {}, order: [[0, 'asc']] };
	names.forEach(function (n) { state.cols[n] = ''; });
	const counts = { draws: 0, requests: 0 };
	const cols = names.map(function (n, i) {
		return {
			index: function () { return i; },
			search: function (v) {
				if (arguments.length) { state.cols[n] = v == null ? '' : String(v); return this; }
				return state.cols[n];
			}
		};
	});
	const dt = {
		search: function (v) {
			if (arguments.length) { state.search = String(v); return this; }
			return state.search;
		},
		column: function (i) { return cols[i]; },
		order: function (v) {
			if (arguments.length) { state.order = v; return this; }
			return state.order;
		},
		draw: function () { counts.draws++; return this; }
	};
	const emits = [];
	const ctx = {
		table: null,
		viewDef: { id: 'orders', ribbon: ribbon || [], defaultOrder: [{ data: names[0], dir: 'asc' }] },
		dataTable: dt,
		optsColumns: names.map(function (n) { return { data: n }; }),
		activeState: {},
		clientFiltered: false,
		_filterListeners: [function (p) { emits.push(p); }],
		redraw: function () { counts.requests++; counts.draws++; }
	};
	return { ctx: ctx, state: state, counts: counts, emits: emits };
}

const ribbon = [
	{ type: 'option', id: 'mine', default: false },
	{ type: 'option', id: 'recent', default: true },
	{ type: 'optionGroup', id: 'phase', default: 'a', options: [{ id: 'a' }, { id: 'b' }] }
];

const h = makeCtx(['id', 'status', 'petId'], ribbon);
h.state.search = 'old';
h.state.cols.status = 'x';
h.state.cols.petId = '>5';
h.ctx.activeState = { mine: true, recent: false, phase: 'b' };
I.applyFilterState(h.ctx, {
	search: 'urgent', columns: { status: 'placed', gone: 'zzz' },
	order: [{ column: 'petId', dir: 'desc' }, { column: 'id', dir: 'asc' }, { column: 'nope', dir: 'asc' }],
	options: { mine: false }, view: null, resetView: false
});
out.apply = {
	search: h.state.search, status: h.state.cols.status, petId: h.state.cols.petId,
	order: JSON.stringify(h.state.order), draws: h.counts.draws, requests: h.counts.requests, emits: h.emits.length,
	mine: h.ctx.activeState.mine, recent: h.ctx.activeState.recent, phase: h.ctx.activeState.phase
};

I.applyFilterState(h.ctx, NS.config ? NS.config.defaultFilterState?.() : null);
out.afterNullState = h.state.search;

I.applyFilterState(h.ctx, { search: '', columns: {}, order: null, options: {}, view: null, resetView: true });
out.reset = {
	search: h.state.search, status: h.state.cols.status, petId: h.state.cols.petId,
	order: JSON.stringify(h.state.order),
	mine: h.ctx.activeState.mine, recent: h.ctx.activeState.recent, phase: h.ctx.activeState.phase
};

h.state.search = 'keep';
h.state.cols.status = 'k';
const read = I.readFilterState(h.ctx);
out.read = { search: read.search, status: read.columns.status, sort: read.sort.map(function (k) { return k.column + ':' + k.dir; }).join(',') };
out.defaults = JSON.stringify(I.ribbonAuthoredDefaults(h.ctx.viewDef));

// ---- open race: a lookup later than OPEN_TIMEOUT builds without it, then applies the entry through the filter path ----
(async function () {
	NS.config = NS.config || {};
	NS.config.OPEN_TIMEOUT = 40;
	const open = { name: 'Mine', label: 'Mine', state: { search: 'late', columns: {}, order: null, options: {}, view: null, resetView: false } };
	const lateCtx = makeCtx(['id', 'status'], []);
	lateCtx.ctx.table = null;
	const builds = [];
	let release;
	NS.config.resolveOpenEntryAsync = function () { return new Promise(function (r) { release = function () { r(open); }; }); };
	const started = Date.now();
	await I.openEntryRace({}, lateCtx.ctx, lateCtx.ctx.viewDef, function (o) { builds.push(o); });
	const waited = Date.now() - started;
	const before = lateCtx.state.search;
	release();
	await new Promise(function (r) { setTimeout(r, 10); });
	out.race = { builds: builds.length, builtWith: builds[0], boundedMs: waited < 500, before: before, after: lateCtx.state.search };

	const fastCtx = makeCtx(['id'], []);
	const seen = [];
	NS.config.resolveOpenEntryAsync = function () { return Promise.resolve(open); };
	await I.openEntryRace({}, fastCtx.ctx, fastCtx.ctx.viewDef, function (o) { seen.push(o?.name); });
	out.raceFast = { seen: seen.join(','), search: fastCtx.state.search };

	const failCtx = makeCtx(['id'], []);
	const seen2 = [];
	NS.config.resolveOpenEntryAsync = function () { return Promise.reject(new Error('x')); };
	await I.openEntryRace({}, failCtx.ctx, failCtx.ctx.viewDef, function (o) { seen2.push(o); });
	out.raceFail = { seen: seen2.length, value: seen2[0] };

	const c = makeCtx(['id', 'status'], [{ type: 'option', id: 'mine', default: false }, { type: 'optionGroup', id: 'phase', default: 'a', options: [{ id: 'a' }, { id: 'b' }] }]);
	c.ctx.activeState = { mine: false, phase: 'a' };
	I.seedOpenState(c.ctx, { search: 's', order: [{ column: 'id', dir: 'desc' }], columns: { status: 'x' }, options: { mine: true, phase: 'zz', nope: true } });
	out.seedOpen = { mine: c.ctx.activeState.mine, phase: c.ctx.activeState.phase, nope: c.ctx.activeState.nope, search: c.ctx.initialState.search, hasColumns: !!c.ctx.initialState.columns.status };
	process.stdout.write(JSON.stringify(out));
})();
