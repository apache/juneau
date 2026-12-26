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
 * live-rows-browser.cjs - opt-in Chromium prober for live row patching on a real server-mode DataTables table.
 *
 * Never runs in a default build.  Driven by LiveRows_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node live-rows-browser.cjs <baseUrl>
 *
 * Feeds row frames through the shipped rows role and reports what the table did: whether the server was asked again,
 * what was painted, the highlight, the removed-row marker, the pending banner, batching and the live region.
 */
'use strict';

const { chromium } = require('playwright');

const T = 'table[data-juneau-view="t1"]';
const sleep = ms => new Promise(r => setTimeout(r, ms));

const frame = (key, status) => ({ schemaVersion: 1, op: 'upsert', key: String(key), row: { id: Number(key), status: status, name: 'Row ' + key } });
const drop = key => ({ schemaVersion: 1, op: 'remove', key: String(key) });

async function open(page, url) {
	await page.goto(url);
	await page.waitForFunction(() => !!(window.jQuery?.fn?.DataTable && window.JuneauViews), null, { timeout: 15000 });
	await page.waitForSelector(T + ' tbody tr', { timeout: 15000 });
	await sleep(700);
}

const send = (page, f) => page.evaluate(x => {
	const t = document.querySelector('table[data-juneau-view="t1"]');
	window.JuneauViews.tableBus.rowsRole(t, t.__juneauCtx, x);
}, f);

const requests = async (page, base) => (await (await page.request.get(base + 'requests')).json()).length;
const cellText = (page, id) => page.evaluate(i => {
	const t = document.querySelector('table[data-juneau-view="t1"]');
	const col = Array.from(t.querySelectorAll('thead th')).findIndex(h => h.textContent.trim() === 'Status');
	const tr = t.querySelector('tbody tr[data-juneau-row-id="' + i + '"]');
	return tr ? tr.children[col].textContent.trim() : null;
}, id);
const rowClasses = (page, id) => page.evaluate(i => {
	const tr = document.querySelector('table[data-juneau-view="t1"] tbody tr[data-juneau-row-id="' + i + '"]');
	return tr ? tr.className : null;
}, id);

(async () => {
	const [base] = process.argv.slice(2);
	if (!base) {
		process.stderr.write('usage: node live-rows-browser.cjs <baseUrl>\n');
		process.exit(2);
	}
	const browser = await chromium.launch();
	const report = {};
	try {
		const page = await (await browser.newContext({ viewport: { width: 1000, height: 500 } })).newPage();
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await open(page, base + 'page');

		// patchInPlace: a frame for a drawn row repaints the cell and never asks the server again (R1).
		const before = await requests(page, base);
		report.rowsBefore = await page.$$eval(T + ' tbody tr', r => r.length);
		await send(page, frame(3, 'shipped'));
		await sleep(900);
		report.patchedText = await cellText(page, 3);
		report.patchRequests = (await requests(page, base)) - before;
		report.rowsAfterPatch = await page.$$eval(T + ' tbody tr', r => r.length);
		report.patchedClass = await rowClasses(page, 3);

		// highlightClears: the marker is gone after the window.
		await sleep(2800);
		report.highlightAfter = await rowClasses(page, 3);

		// scrollAndFocusKept: the search box keeps focus and the page keeps its scroll through a patch.
		await page.evaluate(() => { document.body.style.minHeight = '2000px'; document.querySelector('.dt-search input, .dataTables_filter input').focus(); window.scrollTo(0, 120); });
		await send(page, frame(5, 'shipped'));
		await sleep(900);
		report.scrollY = await page.evaluate(() => Math.round(window.scrollY));
		report.focusInSearch = await page.evaluate(() => !!document.activeElement?.closest('.dt-search, .dataTables_filter'));

		// ghostRemove: a removed row stays in place, struck and labelled; the table is not redrawn.
		const beforeGhost = await requests(page, base);
		await send(page, drop(4));
		await sleep(900);
		report.ghostClass = await rowClasses(page, 4);
		report.ghostLabel = await page.evaluate(() => document.querySelector('table[data-juneau-view="t1"] tr.juneau-row-removed .juneau-row-removed-label')?.textContent ?? null);
		report.ghostRequests = (await requests(page, base)) - beforeGhost;
		report.rowsAfterGhost = await page.$$eval(T + ' tbody tr', r => r.length);

		// batching: five frames inside one window apply together, announced once.
		await page.evaluate(() => { window.__draws = 0; window.jQuery('table[data-juneau-view="t1"]').on('draw.dt', () => { window.__draws++; }); });
		for (const k of [6, 7, 8, 9, 10]) await send(page, frame(k, 'batch'));
		await sleep(900);
		report.batchTexts = [];
		for (const k of [6, 7, 8, 9, 10]) report.batchTexts.push(await cellText(page, k));
		report.batchDraws = await page.evaluate(() => window.__draws);
		await sleep(100);
		report.liveRegion = await page.evaluate(() => document.querySelector('.juneau-view-announcer')?.textContent ?? null);

		// editDeferred: a row being edited is not patched; it lands once the edit is over.
		await page.evaluate(() => {
			const t = document.querySelector('table[data-juneau-view="t1"]');
			const col = Array.from(t.querySelectorAll('thead th')).findIndex(h => h.textContent.trim() === 'Status');
			t.querySelector('tbody tr[data-juneau-row-id="2"]').cells[col]._juneauEditing = {};
		});
		await send(page, frame(2, 'edited'));
		await sleep(900);
		report.editBusyText = await cellText(page, 2);
		await page.evaluate(() => {
			const t = document.querySelector('table[data-juneau-view="t1"]');
			const col = Array.from(t.querySelectorAll('thead th')).findIndex(h => h.textContent.trim() === 'Status');
			delete t.querySelector('tbody tr[data-juneau-row-id="2"]').cells[col]._juneauEditing;
			window.jQuery(t).trigger('draw.dt');
		});
		await sleep(300);
		report.editDoneText = await cellText(page, 2);

		// serverBanner: a frame for a row that is not drawn is announced, not fetched; Show by keyboard is one refetch.
		const beforeBanner = await requests(page, base);
		await send(page, frame(55, 'elsewhere'));
		await sleep(900);
		report.bannerText = await page.evaluate(() => document.querySelector('.juneau-live-pending')?.textContent.replace(/\s+/g, ' ').trim() ?? null);
		report.bannerRole = await page.evaluate(() => document.querySelector('.juneau-live-pending')?.getAttribute('role') ?? null);
		report.bannerRequests = (await requests(page, base)) - beforeBanner;
		await page.focus('.juneau-live-pending .juneau-live-show');
		await page.keyboard.press('Enter');
		await sleep(1200);
		report.bannerGone = await page.evaluate(() => !document.querySelector('.juneau-live-pending'));
		report.showRequests = (await requests(page, base)) - beforeBanner;

		// reducedMotion: no running animation, but the updated row still carries a static marker.
		await page.emulateMedia({ reducedMotion: 'reduce' });
		await send(page, frame(12, 'calm'));
		await sleep(900);
		report.reduced = await page.evaluate(() => {
			const tr = document.querySelector('table[data-juneau-view="t1"] tbody tr[data-juneau-row-id="12"]');
			const cs = tr ? getComputedStyle(tr) : null;
			return cs ? { animationName: cs.animationName, boxShadow: cs.boxShadow, live: tr.classList.contains('juneau-row-live') } : null;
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
