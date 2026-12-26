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
 * server-export-browser.cjs - real-browser prober for the server-side filtered export: the ribbon's server export
 * buttons drive the real views and ribbon runtimes against a scripted server (page.route), in a real Chromium.
 * Covers the synchronous download, the asynchronous job (toast, progress, download link, close), cancel, the error
 * messages, and the keyboard and live-region behavior.
 *
 * The page is served from a scripted origin so relative export, stream and download URLs are same-origin; the grid is
 * a stand-in exposing the DataTables surface the export reads (search, order, column visibility and search).
 *
 * Never runs in a default build.  Driven by ServerExport_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node server-export-browser.cjs <fixture.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const ORIGIN = 'http://export.test';
const BTN = (f) => '.jc-export-btn[data-export-format="' + f + '"]';
const TOAST = '.jc-export-toast';

const MOUNT = () => {
	const NS = window.JuneauViews;
	const host = document.getElementById('host');
	host.textContent = '';
	window.__announced = [];
	if (window.__observer) {
		window.__observer.disconnect();
	}
	window.__observer = new MutationObserver(() => {
		const el = document.querySelector('.juneau-view-announcer');
		const t = el ? el.textContent : '';
		if (t && window.__announced.at(-1) !== t) {
			window.__announced.push(t);
		}
	});
	window.__observer.observe(document.body, { subtree: true, childList: true, characterData: true });
	const wrapper = document.createElement('div');
	wrapper.className = 'dt-container';
	host.appendChild(wrapper);
	const table = document.createElement('table');
	table.id = 'orders';
	table.dataset.juneauCsrf = 'tok-123';
	wrapper.appendChild(table);
	const columns = [
		{ data: null, _juneau: 'selection' }, { data: 'id', name: 'id' }, { data: 'name', name: 'name' },
		{ data: 'status', name: 'status' }, { data: 'hidden', name: 'hidden' }
	];
	const state = { search: '', order: [[1, 'asc']], hidden: { 4: true } };
	const dt = {
		search: () => state.search, order: () => state.order,
		column: (i) => ({ visible: () => !state.hidden[i], search: () => '' })
	};
	const viewDef = {
		id: 'orders', dataMode: 'server', dataUrl: '/orders/data', exportUrl: '/orders/export', exportFilename: 'orders',
		columns: [{ data: 'id' }, { data: 'name' }, { data: 'status' }],
		ribbon: [{ type: 'export', id: 'export', mode: 'server', formats: ['csv', 'ndjson', 'json'] }]
	};
	const ctx = { table: table, viewDef: viewDef, dataTable: dt, optsColumns: columns, activeState: {}, redraw() { /* none */ } };
	NS.init.installServerExport(ctx, viewDef);
	const bar = NS.ribbon.build(viewDef, ctx);
	wrapper.appendChild(bar);
	window.__state = state;
	window.__ctx = ctx;
};

/** A gate the page.route handler awaits, released from the prober. */
function gate() {
	let release;
	const p = new Promise((r) => { release = r; });
	return { wait: p, release: release };
}

const toastText = (page) => page.evaluate((s) => { const t = document.querySelector(s); return t ? t.querySelector('.jc-export-toast-text').textContent : null; }, TOAST);
const buttonStates = (page) => page.evaluate(() => Array.prototype.map.call(document.querySelectorAll('.jc-export-btn'),
	(b) => ({ disabled: b.disabled, busy: b.getAttribute('aria-busy') })));
const announced = (page) => page.evaluate(() => window.__announced.slice());
const sse = (events) => events.map((e) => 'event: ' + e[0] + '\ndata: ' + e[1] + '\n\n').join('');

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) { process.stderr.write('usage: node server-export-browser.cjs <fixture.html>\n'); process.exit(2); }
	const html = fs.readFileSync(path.resolve(fixture), 'utf8');
	const browser = await chromium.launch();
	const report = {};
	try {
		async function open(handlers) {
			const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, acceptDownloads: true });
			const page = await context.newPage();
			const errors = [];
			page.on('pageerror', (e) => errors.push(String(e)));
			page.on('console', (m) => { if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) errors.push(m.text()); });
			await page.route(ORIGIN + '/**', async (route) => {
				const url = new URL(route.request().url());
				if (url.pathname === '/page.html') {
					return route.fulfill({ status: 200, contentType: 'text/html', body: html });
				}
				const h = handlers[url.pathname];
				if (h) {
					return h(route, route.request());
				}
				return route.fulfill({ status: 404, body: 'none' });
			});
			await page.goto(ORIGIN + '/page.html');
			await page.evaluate(MOUNT);
			await page.waitForSelector(BTN('csv'));
			return { context, page, errors };
		}
		const csvHeaders = { 'Content-Disposition': 'attachment; filename="orders-20261221-101500.csv"', 'Content-Type': 'text/csv' };
		const asyncStart = { jobId: 'j1', streamUrl: '/juneau-jobs/j1/stream', cancelUrl: '/juneau-jobs/j1/cancel', rowsExpected: 120431 };
		const successResult = JSON.stringify({ outcome: 'success', message: 'orders-1.csv',
			row: { downloadUrl: '/juneau-jobs/j1/download', rows: 120431, bytes: 99, expiresAt: '2026-12-22T00:00:00Z' } });

		// ---- sync ----
		{ // NOSONAR javascript:S1199 - scopes posts, hold, context, page, errors, dl, download, body per case
			const posts = [];
			const hold = gate();
			const { context, page, errors } = await open({
				'/orders/export': async (route, req) => {
					posts.push({ method: req.method(), headers: req.headers(), body: req.postData() });
					await hold.wait;
					return route.fulfill({ status: 200, headers: csvHeaders, body: 'id,name\n1,n1\n' });
				}
			});
			await page.evaluate(() => { window.__state.search = 'n1'; });
			const dl = page.waitForEvent('download');
			await page.click(BTN('csv'));
			await page.waitForFunction(() => document.querySelector('.jc-export-btn').disabled);
			report.syncDuring = await buttonStates(page);
			hold.release();
			const download = await dl;
			report.syncFilename = download.suggestedFilename();
			await page.waitForFunction(() => !document.querySelector('.jc-export-btn').disabled);
			report.syncAfter = await buttonStates(page);
			report.syncPostCount = posts.length;
			const body = JSON.parse(posts[0].body);
			report.syncFormat = body.format;
			report.syncColumns = body.columns;
			report.syncSearch = body.request.search.value;
			report.syncLength = body.request.length;
			report.syncRequestToken = posts[0].headers['x-csrf-token'];
			report.syncAnnounced = await announced(page);
			report.syncErrors = errors;
			await context.close();
		}

		// ---- async ----
		{ // NOSONAR javascript:S1199 - scopes streamGate, context, page, errors per case
			const streamGate = gate();
			const { context, page, errors } = await open({
				'/orders/export': (route) => route.fulfill({ status: 202, contentType: 'application/json', body: JSON.stringify(asyncStart) }),
				'/juneau-jobs/j1/stream': async (route) => {
					await streamGate.wait;
					return route.fulfill({ status: 200, contentType: 'text/event-stream',
						body: sse([['progress', 'rows 60000 of 120431'], ['result', successResult]]) });
				},
				'/juneau-jobs/j1/download': (route) => route.fulfill({ status: 200,
					headers: { 'Content-Disposition': 'attachment; filename="orders-20261221-101500.csv"', 'Content-Type': 'text/csv' }, body: 'id\n1\n' })
			});
			await page.click(BTN('csv'));
			await page.waitForSelector(TOAST);
			await page.waitForFunction((s) => document.querySelector(s + ' .jc-export-toast-text').textContent.startsWith('Export started'), TOAST);
			report.asyncStartedText = await toastText(page);
			report.asyncHasCancel = (await page.$(TOAST + ' .jc-export-toast-cancel')) !== null;
			report.asyncBusy = await buttonStates(page);
			streamGate.release();
			await page.waitForSelector(TOAST + ' .jc-export-toast-download');
			report.asyncReadyText = await toastText(page);
			report.asyncHref = await page.getAttribute(TOAST + ' .jc-export-toast-download', 'href');
			// The link carries the download attribute; the browser's download manager bypasses request routing, so the
			// link's target is fetched from the page to prove the stub answers it as an attachment.
			report.asyncLinkDownloadAttr = await page.evaluate((s) => document.querySelector(s + ' .jc-export-toast-download').hasAttribute('download'), TOAST);
			report.asyncDownloadDisposition = await page.evaluate(async (u) => {
				const res = await fetch(u, { credentials: 'same-origin' });
				return res.headers.get('Content-Disposition');
			}, report.asyncHref);
			await page.click(TOAST + ' .jc-export-toast-download').catch(() => {});
			report.asyncToastStaysAfterDownload = (await page.$(TOAST)) !== null;
			report.asyncAfter = await buttonStates(page);
			await page.click(TOAST + ' .juneau-view-bulk-toast-close');
			report.asyncToastGoneAfterClose = (await page.$(TOAST)) === null;
			report.asyncAnnounced = await announced(page);
			report.asyncErrors = errors;
			await context.close();
		}

		// ---- cancel ----
		{ // NOSONAR javascript:S1199 - scopes streamGate, cancels, context, page, errors per case
			const streamGate = gate();
			const cancels = [];
			const { context, page, errors } = await open({
				'/orders/export': (route) => route.fulfill({ status: 202, contentType: 'application/json', body: JSON.stringify(asyncStart) }),
				'/juneau-jobs/j1/stream': async (route) => {
					await streamGate.wait;
					return route.fulfill({ status: 200, contentType: 'text/event-stream',
						body: sse([['result', JSON.stringify({ outcome: 'cancelled', message: 'cancelled' })]]) });
				},
				'/juneau-jobs/j1/cancel': (route, req) => {
					cancels.push({ method: req.method(), headers: req.headers() });
					streamGate.release();
					return route.fulfill({ status: 200, contentType: 'application/json', body: '{}' });
				}
			});
			await page.click(BTN('csv'));
			await page.waitForSelector(TOAST + ' .jc-export-toast-cancel');
			await page.click(TOAST + ' .jc-export-toast-cancel');
			await page.waitForFunction((s) => document.querySelector(s + ' .jc-export-toast-text').textContent === 'Export cancelled', TOAST);
			report.cancelText = await toastText(page);
			report.cancelPosts = cancels.length;
			report.cancelMethod = cancels[0].method;
			report.cancelRequestToken = cancels[0].headers['x-csrf-token'];
			await page.waitForFunction(() => !document.querySelector('.jc-export-btn').disabled);
			report.cancelAfter = await buttonStates(page);
			report.cancelAnnounced = await announced(page);
			report.cancelErrors = errors;
			await context.close();
		}

		// ---- errors ----
		{ // NOSONAR javascript:S1199 - scopes limit, cases per case
			const limit = '120,431 rows match; export is limited to 100,000. Narrow the filters.';
			const cases = {
				413: (route) => route.fulfill({ status: 413, contentType: 'application/json', body: JSON.stringify({ message: limit }) }),
				429: (route) => route.fulfill({ status: 429, contentType: 'text/plain', body: limit }),
				500: (route) => route.fulfill({ status: 500, contentType: 'text/html', body: '<html><body><img src=x onerror="window.__ran=1"></body></html>' })
			};
			report.errors = {};
			for (const status of Object.keys(cases)) {
				const { context, page, errors } = await open({ '/orders/export': cases[status] });
				await page.click(BTN('csv'));
				await page.waitForSelector(TOAST);
				report.errors[status] = {
					text: await toastText(page),
					images: await page.evaluate(() => document.querySelectorAll('img').length),
					ran: await page.evaluate(() => window.__ran === 1),
					after: await buttonStates(page),
					announced: await announced(page),
					pageErrors: errors
				};
				await context.close();
			}
		}

		// ---- accessibility ----
		{ // NOSONAR javascript:S1199 - scopes streamGate, exports, context, page, errors, dl, download, gate2, second per case
			const streamGate = gate();
			const exports = [];
			const { context, page, errors } = await open({
				'/orders/export': (route, req) => {
					exports.push(JSON.parse(req.postData()).format);
					return exports.length === 1
						? route.fulfill({ status: 202, contentType: 'application/json', body: JSON.stringify(asyncStart) })
						: route.fulfill({ status: 200, headers: { 'Content-Disposition': 'attachment; filename="orders-20261221-101500.ndjson"' }, body: '{"id":1}\n' });
				},
				'/juneau-jobs/j1/stream': async (route) => {
					await streamGate.wait;
					return route.fulfill({ status: 200, contentType: 'text/event-stream', body: sse([['result', successResult]]) });
				}
			});
			report.a11yTags = await page.evaluate(() => Array.prototype.map.call(document.querySelectorAll('.jc-export-btn'), (b) => b.tagName + ':' + b.type));
			await page.focus(BTN('csv'));
			await page.keyboard.press('Enter');
			await page.waitForSelector(TOAST + ' .jc-export-toast-cancel');
			streamGate.release();
			await page.waitForSelector(TOAST + ' .jc-export-toast-download');
			report.a11yFocusOnDownloadAfterKeyboard = await page.evaluate(() => document.activeElement?.classList.contains('jc-export-toast-download'));
			report.a11yAnnounced = await announced(page);
			// Tab moves between the native buttons; Space starts the next format.
			await page.focus(BTN('csv'));
			await page.keyboard.press('Tab');
			report.a11yTabTarget = await page.evaluate(() => document.activeElement?.dataset.exportFormat ?? null);
			const dl = page.waitForEvent('download');
			await page.keyboard.press('Space');
			const download = await dl;
			report.a11ySpaceFormat = exports[1];
			report.a11ySpaceDownload = download.suggestedFilename();
			await context.close();

			// A pointer start leaves the focus where it was.
			const gate2 = gate();
			const second = await open({
				'/orders/export': (route) => route.fulfill({ status: 202, contentType: 'application/json', body: JSON.stringify(asyncStart) }),
				'/juneau-jobs/j1/stream': async (route) => {
					await gate2.wait;
					return route.fulfill({ status: 200, contentType: 'text/event-stream', body: sse([['result', successResult]]) });
				}
			});
			await second.page.click(BTN('csv'));
			await second.page.waitForSelector(TOAST + ' .jc-export-toast-cancel');
			gate2.release();
			await second.page.waitForSelector(TOAST + ' .jc-export-toast-download');
			report.a11yFocusOnDownloadAfterPointer = await second.page.evaluate(() => document.activeElement?.classList.contains('jc-export-toast-download'));
			report.a11yErrors = errors.concat(second.errors);
			await second.context.close();
		}
	} finally {
		await browser.close();
	}
	process.stdout.write(JSON.stringify(report, null, 2) + '\n');
})().catch((e) => { process.stderr.write(String(e?.stack || e) + '\n'); process.exit(1); });
