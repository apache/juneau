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
 * copy-browser.cjs - opt-in Chromium prober for copy as TSV / Markdown and client CSV download.
 *
 * Never runs in a default build.  Driven by Copy_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node copy-browser.cjs <fixture.html>
 *
 * Boots real client-mode DataTables tables from the shipped scripts on a secure origin (localhost) and a non-secure one
 * (copy.test), clicks the real ribbon buttons and prints ONE JSON object describing the clipboard, toast, download and
 * network traffic.  Every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const { chromium } = require('playwright');

const SECURE = 'http://localhost:8123';
const PLAIN = 'http://copy.test';
const sleep = ms => new Promise(r => setTimeout(r, ms));

const NOTES = { 3: '=1+1|x', 4: 'a,b' };
const ROWS = [];
for (let i = 1; i <= 20; i++)
	ROWS.push({ id: i, name: 'Row ' + i, note: NOTES[i] ?? 'n' + i });

const defFor = max => ({
	id: 't1', contractVersion: '5', dataMode: 'client', dataUrl: '/data', copyMaxRows: max,
	columns: [{ data: 'id', title: 'Id' }, { data: 'name', title: 'Name' }, { data: 'note', title: 'Note' }],
	ribbon: [{ type: 'export', id: 'copy', group: 'export', mode: 'copy', formats: ['tsv', 'markdown', 'csv'] }]
});

const BTN = k => '.jc-copy-btn[data-copy-kind="' + k + '"]';
const TOAST = '.jc-export-toast-text';
const toastText = page => page.evaluate(s => { const t = document.querySelector(s); return t ? t.textContent : null; }, TOAST);
const clip = page => page.evaluate(() => navigator.clipboard.readText());

async function open(browser, html, origin, opts) {
	const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, acceptDownloads: true });
	if (opts.grant) { await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: origin }); }
	const page = await context.newPage();
	const errors = [];
	const requests = [];
	page.on('pageerror', e => errors.push(String(e)));
	page.on('console', m => { if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) errors.push(m.text()); });
	page.on('request', r => requests.push(r.url()));
	await page.route(origin + '/**', route => {
		const p = new URL(route.request().url()).pathname;
		if (p === '/page.html') { return route.fulfill({ status: 200, contentType: 'text/html', body: html }); }
		if (p === '/data') { return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ROWS) }); }
		return route.fulfill({ status: 404, body: 'none' });
	});
	await page.goto(origin + '/page.html');
	await page.evaluate(def => {
		const t = document.getElementById('t1');
		window.JuneauViews.init.initTableFromDef(t, def);
	}, defFor(opts.max));
	await page.waitForSelector('#t1 tbody tr[data-juneau-row-id]', { timeout: 15000 });
	await page.waitForSelector(BTN('tsv'), { timeout: 15000 });
	await sleep(300);
	return { context, page, errors, requests };
}

(async () => {
	const fixture = process.argv[2];
	if (!fixture) { process.stderr.write('usage: node copy-browser.cjs <fixture.html>\n'); process.exit(2); }
	const html = fs.readFileSync(fixture, 'utf8');
	const browser = await chromium.launch();
	const r = { errors: [] };
	try {
		// ---- secure origin: TSV, Markdown, selection, key copy, CSV, network ----
		{ // NOSONAR javascript:S1199 - scopes s and page per case
			const s = await open(browser, html, SECURE, { grant: true });
			const page = s.page;
			r.labelsBefore = await page.$$eval('.jc-copy-label', l => l.map(x => x.textContent));
			await page.click(BTN('tsv'));
			await page.waitForFunction(t => document.querySelector(t), TOAST);
			r.tsvToast = await toastText(page);
			r.tsvClip = await clip(page);
			r.focusAfterClick = await page.evaluate(() => document.activeElement?.dataset.copyKind ?? null);
			r.announced = await page.evaluate(() => document.querySelector('.juneau-view-announcer')?.textContent || null);

			await page.click(BTN('markdown'));
			await sleep(300);
			r.mdToast = await toastText(page);
			r.mdClip = await clip(page);

			// selection across two pages
			await page.click('#t1 tbody tr[data-juneau-row-id="1"] .juneau-view-select-cell input');
			await page.click('#t1 tbody tr[data-juneau-row-id="2"] .juneau-view-select-cell input');
			await page.evaluate(() => window.jQuery('#t1').DataTable().page(1).draw(false));
			await sleep(300);
			await page.click('#t1 tbody tr[data-juneau-row-id="12"] .juneau-view-select-cell input');
			r.labelsSelected = await page.$$eval('.jc-copy-label', l => l.map(x => x.textContent));
			r.ariaSelected = await page.$eval(BTN('tsv'), b => b.getAttribute('aria-label'));
			await page.click(BTN('tsv'));
			await sleep(300);
			r.selToast = await toastText(page);
			r.selClip = await clip(page);

			// Ctrl+C with focus on the table copies the rows; in the search box it stays a text copy
			await page.evaluate(() => { const b = document.querySelector('#t1 tbody'); b.tabIndex = -1; b.focus(); });
			await page.evaluate(() => navigator.clipboard.writeText('sentinel'));
			await page.keyboard.press('ControlOrMeta+C');
			await sleep(400);
			r.keyClip = await clip(page);
			const search = await page.$('input[type="search"]');
			if (search) {
				await search.fill('abc');
				await search.evaluate(el => el.select());
				await page.keyboard.press('ControlOrMeta+C');
				await sleep(300);
				r.searchClip = await clip(page);
			}

			// CSV download of the same selection
			const dl = page.waitForEvent('download');
			await page.click(BTN('csv'));
			const d = await dl;
			r.csvName = d.suggestedFilename();
			const path = await d.path();
			const buf = fs.readFileSync(path);
			r.csvFirstBytes = Array.from(buf.slice(0, 3));
			r.csvText = buf.toString('utf8');
			await sleep(300);
			r.csvToast = await toastText(page);

			r.requestUrls = s.requests.map(u => u.replace(SECURE, ''));
			r.errors.push(...s.errors);
			await s.context.close();
		}

		// ---- Ctrl+C with the focus outside the table leaves the clipboard alone; a clipboard that throws still copies ----
		{ // NOSONAR javascript:S1199 - scopes s and page per case
			const s = await open(browser, html, SECURE, { grant: true });
			const page = s.page;
			await page.click('#t1 tbody tr[data-juneau-row-id="1"] .juneau-view-select-cell input');
			await page.evaluate(() => {
				const b = document.createElement('button');
				b.id = 'outside';
				b.textContent = 'outside';
				document.body.appendChild(b);
				b.focus();
				return navigator.clipboard.writeText('sentinel');
			});
			await page.keyboard.press('ControlOrMeta+C');
			await sleep(400);
			r.outsideClip = await clip(page);
			r.outsideToast = await toastText(page);

			await page.evaluate(() => {
				Object.defineProperty(navigator, 'clipboard', { configurable: true, get() { throw new Error('blocked'); } });
				window.__throwFallback = [];
				document.addEventListener('copy', e => { window.__throwFallback.push(e.target.tagName); }, true);
			});
			await page.click(BTN('tsv'));
			await sleep(400);
			r.throwToast = await toastText(page);
			r.throwFallback = await page.evaluate(() => window.__throwFallback);
			r.errors.push(...s.errors);
			await s.context.close();
		}

		// ---- hidden column and ghosted row ----
		{ // NOSONAR javascript:S1199 - scopes s and page per case
			const s = await open(browser, html, SECURE, { grant: true });
			const page = s.page;
			await page.evaluate(() => window.jQuery('#t1').DataTable().columns().every(function () {
				if (window.jQuery(this.header()).text().trim() === 'Note') { this.visible(false); }
			}));
			await sleep(200);
			await page.click(BTN('tsv'));
			await sleep(300);
			r.hiddenClip = await clip(page);
			await page.evaluate(() => {
				const t = document.getElementById('t1');
				window.JuneauViews.tableBus.rowsRole(t, t.__juneauCtx, { schemaVersion: 1, op: 'remove', key: '2' });
			});
			await sleep(1500);
			r.ghostClass = await page.evaluate(() => { const tr = document.querySelector('#t1 tbody tr[data-juneau-row-id="2"]'); return tr ? tr.className : null; });
			await page.click(BTN('tsv'));
			await sleep(300);
			r.ghostToast = await toastText(page);
			r.ghostClip = await clip(page);
			r.errors.push(...s.errors);
			await s.context.close();
		}

		// ---- copyMaxRows 5 ----
		{ // NOSONAR javascript:S1199 - scopes s and page per case
			const s = await open(browser, html, SECURE, { grant: true, max: 5 });
			await s.page.click(BTN('tsv'));
			await sleep(300);
			r.maxToast = await toastText(s.page);
			r.maxClip = await clip(s.page);
			r.errors.push(...s.errors);
			await s.context.close();
		}

		// ---- non-secure origin: textarea fallback ----
		{ // NOSONAR javascript:S1199 - scopes s and page per case
			const s = await open(browser, html, PLAIN, { grant: false });
			const page = s.page;
			await page.evaluate(() => {
				window.__fallback = [];
				document.addEventListener('copy', e => { window.__fallback.push({ tag: e.target.tagName, value: e.target.value ?? null }); }, true);
			});
			r.plainSecure = await page.evaluate(() => window.isSecureContext);
			await page.click(BTN('tsv'));
			await sleep(400);
			r.plainToast = await toastText(page);
			r.plainFallback = await page.evaluate(() => window.__fallback);
			r.plainTextareasLeft = await page.$$eval('textarea[aria-hidden="true"]', t => t.length);
			r.errors.push(...s.errors);
			await s.context.close();
		}
	} finally {
		await browser.close();
	}
	process.stdout.write(JSON.stringify(r));
})().catch(e => { process.stderr.write(String(e?.stack || e) + '\n'); process.exit(1); });
