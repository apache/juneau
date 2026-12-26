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
 * table-footer-browser.cjs - opt-in Chromium prober for the footer totals.
 *
 * Never runs in a default build.  Driven by TableFooter_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node table-footer-browser.cjs <fixture.html>
 *
 * Boots a client-mode and a server-mode table from the shipped scripts and prints ONE JSON object: the footer cells,
 * the filtered and page totals before and after a search and a page change, and the server request bodies.  Every
 * assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const { chromium } = require('playwright');

const ORIGIN = 'http://localhost:8124';
const sleep = ms => new Promise(r => setTimeout(r, ms));

const ROWS = [];
for (let i = 1; i <= 20; i++) {
		ROWS.push({ id: i, name: (i % 2 ? 'Odd ' : 'Even ') + i, qty: i, price: String(i) + '.50' });
}

const cols = [{ data: 'id', title: 'Id' }, { data: 'name', title: 'Name' },
	{ data: 'qty', title: 'Qty', searchType: 'numeric', aggregate: 'sum' },
	{ data: 'price', title: 'Price', searchType: 'numeric', aggregate: 'avg', aggregateFormat: 'number' }];

const def = (mode, scope) => ({
	id: 't1', contractVersion: '5', dataMode: mode, dataUrl: '/data', rowIdField: 'id', columns: cols,
	footer: { label: 'Total', scope: scope, maxRows: 1000 }
});

const footText = (page, scope) => page.evaluate(s => {
	const tr = document.querySelector('#t1 tfoot tr[data-scope="' + s + '"]');
	return tr ? Array.from(tr.children).map(c => { const v = c.querySelector('.juneau-view-foot-value'); return (v || c).textContent.trim(); }) : null;
}, scope);

async function open(browser, html, mode, scope, requests) {
	const context = await browser.newContext({ viewport: { width: 1280, height: 900 } });
	const page = await context.newPage();
	const errors = [];
	page.on('pageerror', e => errors.push(String(e)));
	page.on('console', m => { if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) errors.push(m.text()); });
	await page.route(ORIGIN + '/**', route => {
		const req = route.request();
		const p = new URL(req.url()).pathname;
		if (p === '/page.html') {
			return route.fulfill({ status: 200, contentType: 'text/html', body: html });
		}
		if (p === '/data' && mode === 'client') {
			return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ROWS) });
		}
		if (p === '/data') {
			const body = JSON.parse(req.postData() || '{}');
			requests.push(body);
			const rows = ROWS.slice(body.start || 0, (body.start || 0) + (body.length || 10));
			const out = { draw: body.draw, recordsTotal: 20, recordsFiltered: 20, data: rows };
			if (body.juneau?.aggregates) {
				out.aggregates = { qty: 210, price: 10.5 };
				out.aggregatesMeta = { rows: 20, truncated: false, skipped: {} };
			}
			return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(out) });
		}
		return route.fulfill({ status: 404, body: 'none' });
	});
	await page.goto(ORIGIN + '/page.html');
	await page.evaluate(d => window.JuneauViews.init.initTableFromDef(document.getElementById('t1'), d), def(mode, scope));
	await page.waitForSelector('#t1 tbody tr[data-juneau-row-id]', { timeout: 15000 });
	await page.waitForSelector('#t1 tfoot tr', { timeout: 15000 });
	await sleep(400);
	return { context, page, errors };
}

(async () => {
	const fixture = process.argv[2];
	if (!fixture) { process.stderr.write('usage: node table-footer-browser.cjs <fixture.html>\n'); process.exit(2); }
	const html = fs.readFileSync(fixture, 'utf8');
	const browser = await chromium.launch();
	const r = { errors: [] };
	try {
		{ // NOSONAR javascript:S1199 - scopes s, page per case
			const s = await open(browser, html, 'client', 'both', []);
			const page = s.page;
			await page.evaluate(() => window.jQuery('#t1').DataTable().page.len(10).draw());
			await sleep(300);
			r.clientPage1 = await footText(page, 'page');
			r.clientAll1 = await footText(page, 'filtered');
			r.clientNames = await page.$$eval('#t1 tfoot td[data-juneau-agg] .juneau-sr-only', e => e.map(x => x.textContent));
			await page.evaluate(() => window.jQuery('#t1').DataTable().page(1).draw(false));
			await sleep(300);
			r.clientPage2 = await footText(page, 'page');
			await page.evaluate(() => window.jQuery('#t1').DataTable().search('Even').draw());
			await sleep(400);
			r.clientAllEven = await footText(page, 'filtered');
			r.clientAnnounced = await page.evaluate(() => document.querySelector('.juneau-view-announcer')?.textContent || null);
			r.footInTbody = await page.$$eval('#t1 tbody tfoot, #t1 tbody .juneau-view-foot-row', e => e.length);
			r.errors.push(...s.errors);
			await s.context.close();
		}
		{ // NOSONAR javascript:S1199 - scopes requests, s, page, n per case
			const requests = [];
			const s = await open(browser, html, 'server', 'filtered', requests);
			const page = s.page;
			r.serverAll1 = await footText(page, 'filtered');
			r.serverFirstRequest = requests[0]?.juneau;
			const n = requests.length;
			await page.evaluate(() => window.jQuery('#t1').DataTable().page(1).draw(false));
			await sleep(500);
			r.serverPageRequest = requests.at(-1) && (requests.at(-1).juneau || null);
			r.serverRequestsAfterPage = requests.length - n;
			r.serverAll2 = await footText(page, 'filtered');
			r.errors.push(...s.errors);
			await s.context.close();
		}
	} catch (e) {
		r.errors.push('prober: ' + (e?.stack || e));
	} finally {
		await browser.close();
	}
	process.stdout.write(JSON.stringify(r));
})();
