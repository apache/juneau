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
 * config-persistence.cjs - real-browser prober for the juneau-config.js client-side persistence SPI: the
 * localStorage provider (real Web Storage, not a Node shim).
 *
 * Never runs in a default build.  It is driven by ConfigPersistence_BrowserTest, which itself only runs under
 * `mvn -Pjs-tests`; see that class's javadoc and the profile comment in this module's pom.xml.
 *
 *   Usage:  node config-persistence.cjs <page.html>
 *
 * Loads <page.html> - a self-contained fixture the Java test writes from the REAL served juneau-views.js +
 * juneau-config.js - in headless Chromium, then, entirely inside the page, exercises the async persistence
 * facade (NS.persistence) against REAL window.localStorage (Node has no Web Storage API, so this is the one
 * place localStorage-provider behavior can be proven end-to-end).  Prints ONE JSON object to stdout.
 *
 * DIVISION OF LABOUR (mirrors row-actions.cjs): this script only OBSERVES; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

/*
 * Runs inside the page.  window.JuneauViews.persistence/config are populated by the real juneau-config.js the
 * fixture loaded.  Returns a plain, JSON-serializable report; every step is awaited in order so later steps can
 * rely on earlier ones' effects.
 */
const PROBE = async function () {
	const NS = window.JuneauViews;
	const out = { hasConfig: !!(NS?.config && NS.persistence) };
	if (!out.hasConfig) return out;

	// NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) ships only PROBE's own source into the
	// browser context, so a helper hoisted to this file's Node module scope would be undefined in the page and
	// break every caller below.
	function makeTable(pageId, viewId) { // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) ships only the probe's own source into the browser context
		const page = document.createElement('div');
		page.dataset.juneauPage = pageId;
		const table = document.createElement('table');
		table.dataset.juneauView = viewId;
		page.appendChild(table);
		document.body.appendChild(page);
		return table;
	}

	// A current (schema 3) saved-filter entry; the marker is stored in the filter so a load can be told apart.
	function entry(name, marker, presetId) { // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) ships only the probe's own source into the browser context
		return NS.config.serializeFilterEntry({ name: name, filter: { search: marker, columns: {} }, sort: [], view: null, preset: presetId ? { id: presetId } : null });
	}

	// ---- a) localStorage provider round trip (real Web Storage) ----
	NS.setPersistenceProvider(NS.persistenceProviders.localStorage());
	const tableA = makeTable('reportsA', 'orders');

	out.a_listEmpty = await NS.persistence.list(tableA);
	await NS.persistence.save(tableA, 'My View', entry('My View', 'x'));
	out.a_listAfterSave = await NS.persistence.list(tableA);
	out.a_loaded = await NS.persistence.load(tableA, 'My View');
	await NS.persistence.setActive(tableA, 'My View');
	out.a_activeAfterSetActive = await NS.persistence.getActive(tableA);
	await NS.persistence.delete(tableA, 'My View');
	out.a_activeAfterDelete = await NS.persistence.getActive(tableA);   // dangling -> Default
	await NS.persistence.saveAndActivate(tableA, 'Second View', entry('Second View', 'y'));
	out.a_activeAfterSaveAndActivate = await NS.persistence.getActive(tableA);

	// Two tables sharing a view id under different pages must not collide.
	const tableB = makeTable('reportsB', 'orders');
	out.a_otherPageScopeIsIndependent = await NS.persistence.list(tableB);

	// A reserved/blank name rejects with a typed 'malformed' error (never a thrown raw Error, never a silent no-op).
	try {
		await NS.persistence.save(tableA, 'Default', entry('Default', 'z'));
		out.a_reservedNameRejection = { threw: false };
	} catch (error) {
		out.a_reservedNameRejection = { threw: true, code: error.code };
	}

	// ---- b) localStorage per-scope quota (MAX_VIEWS_PER_SCOPE = 50) ----
	const tableC = makeTable('quotaPage', 'quotaView');
	for (let i = 0; i < NS.config.LOCALSTORAGE_MAX_VIEWS_PER_SCOPE; i++)
		await NS.persistence.save(tableC, 'v' + i, entry('v' + i, 'q'));
	try {
		await NS.persistence.save(tableC, 'oneTooMany', entry('oneTooMany', 'q'));
		out.b_overQuota = { threw: false };
	} catch (error) {
		out.b_overQuota = { threw: true, code: error.code };
	}

	// ---- b2) entry blob v3, pointers, name rules, sweep ----
	const tableE = makeTable('filtersPage', 'filtersView');
	const scopeE = NS.config.scopeKey('filtersPage', 'filtersView');
	await NS.persistence.save(tableE, 'Mine', entry('Mine', 'a'));
	const mineKeys = Object.keys(localStorage).filter(function (k) { return k.includes(scopeE + '.filters.items.'); });
	out.e_storedUnderNewInfix = mineKeys.length === 1;
	out.e_entrySchema = JSON.parse(localStorage.getItem(mineKeys[0])).schemaVersion;
	out.e_versions = { filter: NS.config.FILTER_SCHEMA_VERSION, settings: NS.config.CURRENT_SCHEMA_VERSION };
	await NS.persistence.setActive(tableE, 'Default');
	out.e_defaultPointer = (await NS.persistence.getActive(tableE)).name;
	await NS.persistence.setActive(tableE, '@preset/open');
	out.e_presetPointerUnknown = (await NS.persistence.getActive(tableE)).name;
	NS.persistence.setKnownPresets(tableE, ['open']);
	out.e_presetPointerKnown = (await NS.persistence.getActive(tableE)).name;
	await NS.persistence.save(tableE, '@preset/open', entry('@preset/open', 'o', 'open'));
	out.e_overrideListed = (await NS.persistence.list(tableE)).views.map(function (v) { return v.name; }).includes('@preset/open');
	async function rejects(fn) { try { await fn(); return false; } catch (error) { return error.code === 'malformed'; } } // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) ships only the probe's own source
	out.e_overrideIdMismatchRejected = await rejects(function () { return NS.persistence.save(tableE, '@preset/open', entry('@preset/open', 'o', 'other')); });
	out.e_userPresetNameRejected = await rejects(function () { return NS.persistence.save(tableE, '@preset/zzz', entry('@preset/zzz', 'o')); });
	await NS.persistence.setActive(tableE, 'Gone');
	out.e_danglingUserName = await NS.persistence.getActive(tableE);

	const sweepProvider = NS.persistenceProviders.localStorage();
	localStorage.setItem('juneau.view.' + scopeE + '.columns.views.Old', JSON.stringify({ schemaVersion: 2, visible: [] }));
	localStorage.setItem('juneau.view.' + scopeE + '.columns.active', 'Old');
	localStorage.setItem('juneau.view.' + scopeE + '.filters.items.Stale', JSON.stringify({ schemaVersion: 2 }));
	out.e_sweep = sweepProvider.sweep();
	out.e_afterSweep = {
		oldViewGone: localStorage.getItem('juneau.view.' + scopeE + '.columns.views.Old') === null,
		oldActiveGone: localStorage.getItem('juneau.view.' + scopeE + '.columns.active') === null,
		staleGone: localStorage.getItem('juneau.view.' + scopeE + '.filters.items.Stale') === null,
		mineKept: (await NS.persistence.list(tableE)).views.some(function (v) { return v.name === 'Mine'; })
	};
	out.e_secondSweep = sweepProvider.sweep();

	// ---- c) cross-tab storage-event reconcile (localStorage provider only) ----
	const lsProvider = NS.persistenceProviders.localStorage();
	const tableD = makeTable('watchPage', 'watchView');
	const seen = [];
	const unwatch = lsProvider.watchExternalChanges(tableD, function (change) { seen.push(change.key); });
	// A real cross-tab write never fires 'storage' in the SAME document that wrote it, so this dispatches the
	// native event by hand to simulate what another tab's write would deliver to this one.
	window.dispatchEvent(new StorageEvent('storage', { key: 'juneau.view.' + NS.config.scopeKey('watchPage', 'watchView') + '.filters.items.someKey', oldValue: null, newValue: '{}' }));
	window.dispatchEvent(new StorageEvent('storage', { key: 'juneau.view.SOME-OTHER-SCOPE.filters.items.someKey', oldValue: null, newValue: '{}' }));
	unwatch();
	window.dispatchEvent(new StorageEvent('storage', { key: 'juneau.view.' + NS.config.scopeKey('watchPage', 'watchView') + '.filters.items.afterUnwatch', oldValue: null, newValue: '{}' }));
	out.c_storageEventsSeen = seen;

	return out;
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) {
		process.stderr.write('usage: node config-persistence.cjs <page.html>\n');
		process.exit(2);
	}
	if (!fs.existsSync(fixture))
		throw new Error('fixture not found: ' + fixture);

	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage();
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto(url);
		await page.evaluate(() => new Promise(requestAnimationFrame));
		const report = await page.evaluate(PROBE);

		// ---- f) page-state View Settings survive a REAL page reload ----
		// The localStorage-backed page-state store is the ONLY facet that can be proven to outlive a reload, and a
		// reload is the ONLY way to prove it (a same-page re-read cannot distinguish persistence from an in-memory
		// cache).  Write two view ids' committed blobs, reload, then prove a fresh read restores exactly the first
		// and leaves the second independent; a table with no view id has no scope and reads back null.
		await page.evaluate(() => {
			const NS = window.JuneauViews;
			const tbl = (viewId) => { const t = document.createElement('table'); t.dataset.juneauView = viewId; document.body.appendChild(t); return t; };
			NS.config.writeViewSettings(tbl('reloadView'), { schemaVersion: 2, visible: ['a', 'b'], order: ['a', 'b'], labels: {}, formats: {}, search: ['a'], sort: [{ column: 'b', dir: 'asc' }], options: { pageSize: 50, wrap: true, density: 'compact' } });
			NS.config.writeViewSettings(tbl('otherView'), { schemaVersion: 2, visible: ['z'], order: ['z'], labels: {}, formats: {}, search: [], sort: [], options: { pageSize: 10, wrap: false, density: 'comfortable' } });
		});
		await page.reload();
		await page.evaluate(() => new Promise(requestAnimationFrame));
		report.f_reload = await page.evaluate(() => {
			const NS = window.JuneauViews;
			const tbl = (viewId) => { const t = document.createElement('table'); t.dataset.juneauView = viewId; document.body.appendChild(t); return t; };
			const noId = document.createElement('table');
			document.body.appendChild(noId);
			return {
				hasPageState: !!(NS.pageState && typeof NS.pageState.table === 'function'),
				restored: NS.config.readViewSettings(tbl('reloadView')).settings,
				other: NS.config.readViewSettings(tbl('otherView')).settings,
				absent: NS.config.readViewSettings(tbl('neverWritten')).settings,
				noId: NS.config.readViewSettings(noId).settings
			};
		});

		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => {
	process.stderr.write(String(error?.stack || error) + '\n');
	process.exit(1);
});
