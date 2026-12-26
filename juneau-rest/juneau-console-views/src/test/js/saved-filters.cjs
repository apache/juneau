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
 * saved-filters.cjs - always-on Node harness for the pure saved-filter model in juneau-config.js: capture, the
 * effective entry list, apply plans and the open-order rule.  No DOM, no storage.
 *
 *   Usage:  node saved-filters.cjs <path-to-juneau-config.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test (this script only OBSERVES).
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const configJsPath = process.argv[2];
if (!configJsPath) {
	console.error('usage: node saved-filters.cjs <juneau-config.js>');
	process.exit(2);
}

const source = fs.readFileSync(path.resolve(configJsPath), 'utf8');
const window = {};
vm.runInNewContext(source, { window: window, console: console }, { filename: 'juneau-config.js' }); // NOSONAR javascript:S1523 -- harness evaluates the module's own bundled script, a fixed local file

const C = window.JuneauViews.config;
const out = {};

const view = { schemaVersion: 2, visible: ['a'], order: ['a'], labels: {}, formats: {}, search: [], sort: [], options: {} };
const live = { search: 'urgent', columns: { status: 'placed', petId: '>5' }, sort: [{ column: 'shipDate', dir: 'desc' }], view: view, options: { mine: true } };
const e = C.captureFilterEntry('Mine', live, null);
out.capture = { name: e.name, search: e.filter.search, status: e.filter.columns.status, sort: e.sort[0].column + ':' + e.sort[0].dir, preset: e.preset, mine: e.filter.options.mine };
const emptyCol = C.captureFilterEntry('x', { search: '', columns: { a: '' }, sort: [], view: view }, null);
out.captureDropsEmptyColumns = emptyCol.filter.columns.a === undefined && Object.keys(emptyCol.filter.columns).length === 0;
out.captureOverride = C.captureFilterEntry('@preset/open', live, 'open').preset.id;
out.sortDirCoerced = C.captureFilterEntry('x', { sort: [{ column: 'a', dir: 'bogus' }] }, null).sort[0].dir;

const live3 = { search: '', columns: {}, sort: [{ column: 'shipDate', dir: 'desc' }, { column: 'id', dir: 'asc' }, { column: 'status', dir: 'desc' }], view: view, options: {} };
const e3 = C.captureFilterEntry('Three', live3, null);
out.threeKeyCapture = e3.sort.map(function (k) { return k.column + ':' + k.dir; }).join('+');
out.threeKeyRoundTrip = C.deserializeFilterEntry(JSON.stringify(C.serializeFilterEntry(e3))).sort.map(function (k) { return k.column + ':' + k.dir; }).join('+');
out.threeKeyApply = C.entryToFilterState(e3).order.map(function (k) { return k.column + ':' + k.dir; }).join('+');
const p3 = C.presetToFilterState({ id: 'three', label: 'Three', sort: live3.sort });
out.threeKeyPreset = p3.order.map(function (k) { return k.column + ':' + k.dir; }).join('+');

const presets = [
	{ id: 'open', label: 'Open', filter: { columns: { status: 'placed' }, options: { mine: true } }, sort: [{ column: 'id', dir: 'asc' }], view: { visible: ['id'], order: ['id'] } },
	{ id: 'late', label: 'Late' }
];
const list = C.effectiveFilterList(presets, ['Zed', 'Alpha', '@preset/late']);
out.listOrder = list.map(function (x) { return x.name; }).join('|');
out.listKinds = list.map(function (x) { return x.kind; }).join(',');
out.lateOverridden = list.find(function (x) { return x.name === '@preset/late'; }).overridden;
out.openOverridden = list.find(function (x) { return x.name === '@preset/open'; }).overridden;
out.labels = list[1].label + '|' + list[3].label;

const st = C.entryToFilterState(e);
out.entryState = { search: st.search, status: st.columns.status, order: st.order[0].column, viewSame: st.view === view, reset: st.resetView, mine: st.options.mine };
const ps = C.presetToFilterState(presets[0]);
out.presetState = { status: ps.columns.status, order: ps.order[0].column + ':' + ps.order[0].dir, visible: ps.view.visible.join(','), mine: ps.options.mine, reset: ps.resetView };
const ps2 = C.presetToFilterState(presets[1]);
out.bareState = { search: ps2.search, columns: Object.keys(ps2.columns).length, order: ps2.order, view: ps2.view };
const d = C.defaultFilterState();
out.defaultState = { search: d.search, columns: Object.keys(d.columns).length, order: d.order, reset: d.resetView, view: d.view };

out.openActive = C.resolveOpenEntry({ active: 'Mine', names: ['Mine'], presets: presets, defaultFilter: 'open' });
out.openDangling = C.resolveOpenEntry({ active: 'Gone', names: [], presets: presets, defaultFilter: 'open' });
out.openOverrideWins = C.resolveOpenEntry({ active: null, names: ['@preset/open'], presets: presets, defaultFilter: 'open' });
out.openNothing = C.resolveOpenEntry({ active: null, names: [], presets: [], defaultFilter: null });
out.openExplicitDefault = C.resolveOpenEntry({ active: 'Default', names: [], presets: presets, defaultFilter: 'open' });
out.openPresetPointer = C.resolveOpenEntry({ active: '@preset/late', names: [], presets: presets, defaultFilter: null });
out.openUnknownPresetPointer = C.resolveOpenEntry({ active: '@preset/zzz', names: [], presets: presets, defaultFilter: null });
out.openUnknownDefaultFilter = C.resolveOpenEntry({ active: null, names: [], presets: presets, defaultFilter: 'nope' });

const big = C.serializeFilterEntry(C.captureFilterEntry('big', { search: new Array(6000).join('x'), columns: {}, sort: [], view: view }, null));
out.noFourKiloCap = JSON.stringify(big).length > 4096;
out.serialized = { schema: big.schemaVersion, hasUpdated: typeof big.updatedAt === 'number' };
out.roundTrip = C.deserializeFilterEntry(JSON.stringify(big)).filter.search.length;
out.staleIsNull = C.deserializeFilterEntry({ schemaVersion: 2 }) === null;
out.garbageIsNull = C.deserializeFilterEntry('{nope') === null;
out.validNames = {
	user: C.validateEntryName('Mine', null).ok,
	def: C.validateEntryName('default', null).ok,
	presetNoEntry: C.validateEntryName('@preset/open', null).ok,
	presetMatch: C.validateEntryName('@preset/open', { preset: { id: 'open' } }).ok,
	presetMismatch: C.validateEntryName('@preset/open', { preset: { id: 'x' } }).ok
};

// ---- open lookup (stubbed persistence) ----
const P = window.JuneauViews.persistence;
function stub(active, names, entries) {
	P.setKnownPresets = function () {};
	P.list = function () { return Promise.resolve({ active: active, views: names.map(function (n) { return { name: n }; }), dangling: false }); };
	P.load = function (t, n) { return Promise.resolve(entries[n] == null ? null : entries[n]); };
}
const vd = { columnConfig: true, filterPresets: presets, defaultFilter: 'open' };
const entryMine = C.captureFilterEntry('Mine', live, null);
(async function () {
	stub('Mine', ['Mine'], { Mine: entryMine });
	let r = await C.resolveOpenEntryAsync({}, vd);
	out.openMine = { name: r.name, label: r.label, search: r.state.search, status: r.state.columns.status };
	stub(null, [], {});
	r = await C.resolveOpenEntryAsync({}, vd);
	out.openFallbackPreset = { name: r.name, label: r.label, status: r.state.columns.status, order: r.state.order[0].column };
	stub('@preset/open', ['@preset/open'], { '@preset/open': C.captureFilterEntry('@preset/open', { search: 'mine', columns: {} }, 'open') });
	r = await C.resolveOpenEntryAsync({}, vd);
	out.openOverride = { name: r.name, label: r.label, search: r.state.search };
	stub('Default', [], {});
	out.openDefault = await C.resolveOpenEntryAsync({}, vd);
	stub('Gone', ['Gone'], {});
	out.openMissingEntry = await C.resolveOpenEntryAsync({}, vd);
	P.list = function () { return Promise.reject(new Error('boom')); };
	out.openStorageFailure = await C.resolveOpenEntryAsync({}, vd);
	out.openNoChooserNoPresets = await C.resolveOpenEntryAsync({}, {});
	process.stdout.write(JSON.stringify(out));
})();
