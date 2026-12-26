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
 * saved-filters-ui.cjs - always-on Node harness for the saved-filter ribbon select and the dialog's actions in
 * juneau-config.js: the select's items, the edited mark, choosing, Save / Save as / Delete / Rename / Reset to preset
 * and the refusals.  Storage is an in-memory stand-in and the table runtime is stubbed.
 *
 *   Usage:  node saved-filters-ui.cjs <juneau-config.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test (this script only OBSERVES).
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadScripts } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const configJsPath = process.argv[2];
if (!configJsPath) {
	console.error('usage: node saved-filters-ui.cjs <juneau-config.js>');
	process.exit(2);
}

const env = makeEnv();
const { NS } = loadScripts([configJsPath], env);
const C = NS.config;
const out = {};

const store = {};
const calls = { setActive: [], applied: [], announced: [], saved: [], deleted: [] };
let active = null;
NS.persistence = {
	setKnownPresets: function () { /* not needed here */ },
	list: function () {
		return Promise.resolve({ active: active, views: Object.keys(store).map(function (n) { return { name: n }; }), dangling: false });
	},
	load: function (t, n) { return Promise.resolve(Object.hasOwn(store, n) ? structuredClone(store[n]) : null); },
	save: function (t, n, entry) { if (entry.schemaVersion !== 3) { return Promise.reject(new Error('unsupported schemaVersion')); } calls.saved.push(n); store[n] = entry; return Promise.resolve(); },
	saveAndActivate: function (t, n, entry) { if (entry.schemaVersion !== 3) { return Promise.reject(new Error('unsupported schemaVersion')); } calls.saved.push(n); store[n] = entry; active = n; return Promise.resolve(); },
	setActive: function (t, n) { calls.setActive.push(n); active = n; return Promise.resolve(); },
	'delete': function (t, n) { calls.deleted.push(n); delete store[n]; return Promise.resolve(); },
	takeSweepNotice: function () { return 0; }
};

let live = { search: '', columns: {}, sort: [], options: {} };
NS.init = {
	readFilterState: function () { return structuredClone(live); },
	applyFilterState: function (ctx, state) {
		calls.applied.push(state);
		live = { search: state.search, columns: { ...state.columns }, sort: (state.order || []).slice(), options: { ...state.options } };
		ctx.activeState = { ...ctx.activeState, ...state.options };
	},
	ribbonAuthoredDefaults: function () { return { mine: false }; },
	announce: function (t, m) { calls.announced.push(m); },
	announceMessages: {
		filterApplied: function (n) { return 'Applied ' + n; },
		filterSaved: function (n) { return 'Saved ' + n; },
		filterDeleted: function (n) { return 'Deleted ' + n; },
		filterRenamed: function (a, b) { return 'Renamed ' + a + ' to ' + b; },
		filterReset: function (n) { return 'Reset ' + n; }
	}
};

const presets = [
	{ id: 'open', label: 'Open orders', filter: { search: '', columns: { status: 'placed' }, options: { mine: true } }, sort: [{ column: 'id', dir: 'desc' }] },
	{ id: 'late', label: 'Late' }
];
function makeCtx(extra) {
	return {
		viewDef: { id: 'orders', columnConfig: true, filterPresets: presets, defaultOrder: [{ data: 'id', dir: 'asc' }], columns: [{ data: 'id' }, { data: 'status' }] },
		dataTable: {},
		activeState: { mine: false },
		_configDraft: { visible: ['id', 'status'], order: ['id', 'status'], labels: {}, formats: {}, search: [], sort: [], options: {} },
		_configCleanSnapshot: 'x',
		...extra
	};
}
const table = env.el('table');
const names = function (sel) { return Array.prototype.map.call(sel.childNodes, function (o) { return o.dataset.name; }).join('|'); };

(async function () {
	out.offByAuthor = C.buildSavedFiltersDropdown(table, makeCtx({ viewDef: { savedFiltersInRibbon: false } })) === null;

	const ctx = makeCtx();
	ctx.table = table;
	const sel = C.buildSavedFiltersDropdown(table, ctx);
	await C.refreshSavedFilters(ctx);
	out.select = { cls: sel.className, label: sel.getAttribute('aria-label'), hidden: sel.hidden, items: names(sel), value: sel.value };

	out.noPresetsHidden = await (async function () {
		const c2 = makeCtx({ viewDef: { id: 'x', columnConfig: true } });
		const s2 = C.buildSavedFiltersDropdown(table, c2);
		await C.refreshSavedFilters(c2);
		return s2.hidden;
	})();

	// choosing a preset applies its plan, makes it active, remembers it and announces once
	const chose = await C.chooseFilter(table, ctx, '@preset/open');
	out.choose = { ok: chose, active: ctx._configActiveName, setActive: calls.setActive.join(','), status: calls.applied[0].columns.status,
		order: calls.applied[0].order[0].column + ':' + calls.applied[0].order[0].dir, announced: calls.announced.join('|'), value: sel.value };

	out.editedAfterChoose = C.filterEdited(ctx);
	live.search = 'extra';
	out.editedAfterTyping = C.filterEdited(ctx);
	await C.refreshSavedFilters(ctx);
	out.editedLabel = sel.childNodes[1].textContent;
	live.search = '';

	// Save on a preset writes an override
	const saved = await C.saveActiveFilter(table, ctx);
	out.savePreset = { ok: saved, name: calls.saved[0], presetId: store['@preset/open'].preset.id, status: store['@preset/open'].filter.columns.status,
		overridden: sel.childNodes[1].dataset.overridden ?? null, announced: calls.announced.at(-1) };

	// Reset to preset drops the override and applies the authored plan again
	live.search = 'drift';
	const reset = await C.resetActivePreset(table, ctx);
	out.reset = { ok: reset, stored: Object.hasOwn(store, '@preset/open'), search: live.search, active: ctx._configActiveName,
		announced: calls.announced.at(-1) };

	// Save as a user entry, then rename and delete it
	live.search = 'mine';
	const savedAs = await C.saveFilter(table, ctx, 'Mine', null).then(function () { return true; }, function () { return false; });
	out.saveAs = { ok: savedAs, active: ctx._configActiveName, search: store.Mine.filter.search, hasView: store.Mine.view != null, preset: store.Mine.preset };
	const renamed = await C.renameSavedView(table, ctx, 'Mine', 'Theirs');
	out.rename = { ok: renamed, hasOld: Object.hasOwn(store, 'Mine'), name: store.Theirs.name, search: store.Theirs.filter.search, active: ctx._configActiveName };
	const deleted = await C.deleteActiveFilter(table, ctx);
	out.del = { ok: deleted, gone: !Object.hasOwn(store, 'Theirs'), active: ctx._configActiveName, setActive: calls.setActive.at(-1),
		announced: calls.announced.at(-1) };

	// refusals: Default cannot be deleted; a reserved name is refused with an error line and nothing is saved
	ctx._configErrorEl = env.el('div');
	const before = calls.saved.length;
	const delDefault = await C.deleteActiveFilter(table, ctx);
	const refused = await C.saveFilter(table, ctx, '@preset/nope', null).then(function () { return false; }, function () { return true; });
	out.refusals = { delDefault: delDefault, refused: refused, savedNothing: calls.saved.length === before, errorShown: ctx._configErrorEl.textContent.length > 0 };

	// Save on Default asks for a name instead of saving
	ctx._configActiveName = 'Default';
	const saveDefault = await C.saveActiveFilter(table, ctx);
	out.saveOnDefault = { ok: saveDefault, savedNothing: calls.saved.length === before };

	// the Default plan names every ribbon option at its authored value
	ctx._configActiveState = undefined;
	live = { search: '', columns: {}, sort: [{ column: 'id', dir: 'asc' }], options: {} };
	ctx.activeState = { mine: true };
	out.defaultEditedByOption = C.filterEdited(ctx);
	ctx.activeState = { mine: false };
	out.defaultClean = C.filterEdited(ctx);

	process.stdout.write(JSON.stringify(out));
}()).catch(function (e) { process.stdout.write(JSON.stringify({ crash: String(e?.stack || e) })); });
