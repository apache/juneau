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
 * saved-filters-browser.cjs - real-browser, real-server prober for saved filters end to end: real DataTables, the real
 * juneau-views.js / juneau-config.js, real localStorage (same http:// origin across reloads) and real clicks.  It
 * covers the authored default filter, last-chosen-wins, Save as, the preset override and its reset, the Default entry,
 * delete, an entry name that contains markup, the request count of the first server-mode fetch, and the shareable link round trip.
 *
 * Never runs in a default build.  Driven by SavedFilters_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node saved-filters-browser.cjs <baseUrl>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const { chromium } = require('playwright');

const T = 'table[data-juneau-view="t1"]';
const SEL = '.juneau-config-ribbon-filters';
const IDS = (t) => Array.from(document.querySelectorAll(t + ' tbody tr'))
	.filter((tr) => !tr.querySelector('td.dt-empty, td.dataTables_empty'))
	.map((tr) => tr.children[0].textContent.trim());
const SELECTED = (s) => { const e = document.querySelector(s); return e ? e.options[e.selectedIndex].textContent : null; };
const SEARCH_BOX = '.dt-search input, .dataTables_filter input';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function open(page, url) {
	await page.goto(url);
	await page.waitForFunction(() => !!(window.jQuery?.fn?.DataTable && window.JuneauViews), null, { timeout: 15000 });
	await page.waitForSelector(T + ' tbody tr', { timeout: 15000 });
	await sleep(700);
}

async function reload(page) {
	await page.reload();
	await page.waitForFunction(() => !!(window.jQuery?.fn?.DataTable && window.JuneauViews), null, { timeout: 15000 });
	await page.waitForSelector(T + ' tbody tr', { timeout: 15000 });
	await sleep(700);
}

const ids = (page) => page.evaluate(IDS, T);
const selected = (page) => page.evaluate(SELECTED, SEL);
const active = (page) => page.evaluate(async (t) => (await window.JuneauViews.persistence.list(document.querySelector(t))).active, T);

async function dialogSaveAs(page, name) {
	await page.click('.juneau-config-chooser-btn');
	await page.waitForSelector('.juneau-config-saveas', { timeout: 5000 });
	await page.click('.juneau-config-saveas');
	await page.fill('.juneau-config-name-input', name);
	await page.click('.juneau-config-name-ok');
	await page.waitForFunction((n) => document.querySelector('.juneau-config-filter-select')?.value === n, name, { timeout: 5000 });
}

async function closeDialog(page) {
	await page.click('.juneau-config-apply');
	await page.waitForFunction(() => !document.querySelector('.juneau-config-dialog'), null, { timeout: 5000 });
	await sleep(500);
}

async function typeSearch(page, text) {
	await page.fill(SEARCH_BOX, text);
	await sleep(900);
}

(async () => {
	const [baseUrl] = process.argv.slice(2);
	if (!baseUrl) { process.stderr.write('usage: node saved-filters-browser.cjs <baseUrl>\n'); process.exit(2); }
	const browser = await chromium.launch();
	const report = {};
	const failures = [];
	const fresh = async (tag) => {
		const context = await browser.newContext({ viewport: { width: 1280, height: 900 } });
		await context.grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => { /* not every build supports it */ });
		const page = await context.newPage();
		page.on('pageerror', (e) => failures.push(tag + ': ' + String(e)));
		page.on('console', (m) => { if (m.type() === 'error') failures.push(tag + ': ' + m.text()); });
		return { context, page };
	};
	try {
		// 1. The authored defaultFilter applies on a first visit.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('default');
			await open(page, baseUrl + 'client');
			report.defaultRows = await ids(page);
			report.defaultSelected = await selected(page);
			report.defaultOptions = await page.evaluate((s) => Array.prototype.map.call(document.querySelector(s).options, (o) => o.textContent), SEL);
			await context.close();
		}

		// 2. The last chosen entry wins over defaultFilter after a reload.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('last');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, '@preset/late');
			await sleep(900);
			report.lateRows = await ids(page);
			await reload(page);
			report.lateAfterReload = await ids(page);
			report.lateSelected = await selected(page);
			report.lateActive = await active(page);
			await context.close();
		}

		// 3. Save as keeps the search and the sort, and the entry is active again after a reload.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('saveas');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, 'Default');
			await sleep(700);
			await typeSearch(page, 'delivered');
			report.searchRows = await ids(page);
			await page.click(T + ' thead th:nth-child(1) .dt-column-order');
			await sleep(400);
			await page.click(T + ' thead th:nth-child(1) .dt-column-order');
			await sleep(400);
			report.sortedRows = await ids(page);
			await dialogSaveAs(page, 'Mine');
			await closeDialog(page);
			await reload(page);
			report.mineActive = await active(page);
			report.mineSelected = await selected(page);
			report.mineSearchBox = await page.inputValue(SEARCH_BOX);
			report.mineRows = await ids(page);

			// 4b. Delete falls back to Default and announces it.
			await page.click('.juneau-config-chooser-btn');
			await page.waitForSelector('.juneau-config-delete', { timeout: 5000 });
			await page.click('.juneau-config-delete');
			await sleep(500);
			report.afterDeleteActive = await active(page);
			report.deleteAnnounced = await page.evaluate(() => document.querySelector('.juneau-view-announcer')?.textContent ?? '');
			await context.close();
		}

		// 4. Overriding an authored filter, then resetting it.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('override');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, '@preset/late');
			await sleep(700);
			await typeSearch(page, '3');
			await page.click('.juneau-config-chooser-btn');
			await page.waitForSelector('.juneau-config-save', { timeout: 5000 });
			await page.click('.juneau-config-save');
			await sleep(500);
			await closeDialog(page);
			await reload(page);
			report.overrideActive = await active(page);
			report.overrideSearchBox = await page.inputValue(SEARCH_BOX);
			await page.click('.juneau-config-chooser-btn');
			await page.waitForSelector('.juneau-config-reset-preset', { timeout: 5000 });
			report.resetShownAfterOverride = await page.evaluate(() => !document.querySelector('.juneau-config-reset-preset').hidden);
			await page.click('.juneau-config-reset-preset');
			await sleep(700);
			report.resetHiddenAfterReset = await page.evaluate(() => document.querySelector('.juneau-config-reset-preset').hidden);
			await closeDialog(page);
			await reload(page);
			report.afterResetSearchBox = await page.inputValue(SEARCH_BOX);
			report.afterResetRows = await ids(page);
			await context.close();
		}

		// 5. The Default entry opens with no filters.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('defaultEntry');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, 'Default');
			await sleep(900);
			await reload(page);
			report.defaultEntryRows = await ids(page);
			report.defaultEntryActive = await active(page);
			await context.close();
		}

		// 10. An entry name that contains markup renders as text only.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('markup');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, 'Default');
			await sleep(700);
			await typeSearch(page, 'x');
			await dialogSaveAs(page, '<img src=x onerror="window.__x=1">').catch(() => { /* the name may be refused; either is fine */ });
			await sleep(500);
			report.scriptFlag = await page.evaluate(() => typeof window.__x);
			report.scriptImgCount = await page.evaluate(() => document.querySelectorAll('.juneau-config-ribbon-filters img, .juneau-config-filters-bar img').length);
			await context.close();
		}

		// 6. The server-mode first fetch: one request that already carries the open filter.
		{ // NOSONAR javascript:S1199 - scopes context, page, reqs per case
			const { context, page } = await fresh('server');
			await page.request.post(baseUrl + 'reset');
			await open(page, baseUrl + 'server');
			await sleep(1500);
			report.serverRows = await ids(page);
			report.serverSelected = await selected(page);
			const reqs = await (await page.request.get(baseUrl + 'requests')).json();
			report.serverRequestCount = reqs.length;
			report.serverFirstRequest = reqs[0] || null;
			await context.close();
		}

		// 7. ?state= on the server-mode page: the first request already carries the address-bar sort, and not the preset.
		{ // NOSONAR javascript:S1199 - scopes context, page, reqs per case
			const { context, page } = await fresh('serverState');
			await page.request.post(baseUrl + 'reset');
			await open(page, baseUrl + 'server?state=' + encodeURIComponent('sort(petId=desc)'));
			await sleep(1500);
			const reqs = (await (await page.request.get(baseUrl + 'requests')).json()).map((b) => (typeof b === 'string' ? JSON.parse(b) : b));
			report.stateRequestCount = reqs.length;
			report.stateFirstOrder = reqs[0] ? reqs[0].order.map((o) => reqs[0].columns[o.column].data + ':' + o.dir).join(',') : null;
			report.stateFirstStatusSearch = reqs[0] ? reqs[0].columns[1].search.value : null;
			report.stateRows = await ids(page);
			await context.close();
		}

		// 8. ?state= beats the last-chosen entry.
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('precedence');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, '@preset/late');
			await sleep(900);
			await page.goto(baseUrl + 'client?state=' + encodeURIComponent('search(delivered)'));
			await page.waitForSelector(T + ' tbody tr', { timeout: 15000 });
			await sleep(1200);
			report.precedenceRows = await ids(page);
			report.precedenceSearchBox = await page.inputValue(SEARCH_BOX);
			report.precedenceActive = await active(page);
			await context.close();
		}

		// 9. Copy link: a search full of reserved characters round-trips through the address, and a link past the cap is refused.
		{ // NOSONAR javascript:S1199 - scopes context, page, reserved, copied, url, refused per case
			const { context, page } = await fresh('copy');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, 'Default');
			await sleep(700);
			await page.evaluate(() => {
				window.__copied = [];
				Object.defineProperty(window.navigator, 'clipboard', { configurable: true, value: { writeText: (t) => { window.__copied.push(t); return Promise.resolve(); } } });
			});
			const reserved = 'a&b#c d%20e"<f>;)(';
			await typeSearch(page, reserved);
			const copied = await page.evaluate((t) => window.JuneauViews.init.copyShareableUrl(document.querySelector(t), document.querySelector(t).__juneauCtx).then((r) => ({ ok: r.ok, reason: r.reason || null })), T);
			report.copyOk = copied.ok;
			report.copyCount = await page.evaluate(() => window.__copied.length);
			const url = await page.evaluate(() => window.__copied[0] || '');
			report.copyUrlHasRawHash = url.includes('#');
			await page.goto(url);
			await page.waitForSelector(T + ' tbody tr, ' + T + ' td.dt-empty', { timeout: 15000 });
			await sleep(1200);
			report.copyRoundTripSearch = await page.inputValue(SEARCH_BOX);

			await page.evaluate(() => {
				window.__copied = [];
				Object.defineProperty(window.navigator, 'clipboard', { configurable: true, value: { writeText: (t) => { window.__copied.push(t); return Promise.resolve(); } } });
			});
			await page.fill(SEARCH_BOX, 'x'.repeat(5000));
			await sleep(1200);
			const refused = await page.evaluate((t) => window.JuneauViews.init.copyShareableUrl(document.querySelector(t), document.querySelector(t).__juneauCtx).then((r) => ({ ok: r.ok, reason: r.reason || null })), T);
			report.longOk = refused.ok;
			report.longReason = refused.reason;
			report.longCopyCount = await page.evaluate(() => window.__copied.length);
			report.longAddressLength = await page.evaluate(() => window.location.href.length);
			await context.close();
		}

		// 11. Two sort keys land in the address bar (the sort control is the header's order icon).
		{ // NOSONAR javascript:S1199 - scopes context, page per case
			const { context, page } = await fresh('multisort');
			await open(page, baseUrl + 'client');
			await page.selectOption(SEL, 'Default');
			await sleep(700);
			await page.click(T + ' thead th:nth-child(3) .dt-column-order');
			await sleep(500);
			report.multiAddressOne = decodeURIComponent(await page.evaluate(() => window.location.search));
			await page.click(T + ' thead th:nth-child(4) .dt-column-order', { modifiers: ['Shift'] });
			await sleep(900);
			report.multiAddress = decodeURIComponent(await page.evaluate(() => window.location.search));
			report.multiRows = await ids(page);
			await context.close();
		}

		report.jsFailures = failures.slice();
	} finally {
		await browser.close();
	}
	process.stdout.write(JSON.stringify(report, null, 2) + '\n');
})().catch((e) => { process.stderr.write(String(e?.stack || e) + '\n'); process.exit(1); });
