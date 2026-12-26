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
 * table-group-browser.cjs - opt-in Chromium prober for row grouping.
 *
 * Never runs in a default build.  Driven by TableGroup_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node table-group-browser.cjs <fixture.html>
 *
 * Boots a client-mode and a server-mode grouped table from the shipped scripts and prints ONE JSON object: the group
 * headers, the effect of a collapse and an expand, the order the server receives and the groups it answers with.
 * Every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const { chromium } = require('playwright');

const ORIGIN = 'http://localhost:8124';
const sleep = ms => new Promise(r => setTimeout(r, ms));

const REGIONS = ['east', 'west', 'north'];
const ROWS = [];
for (let i = 1; i <= 12; i++) {
		ROWS.push({ id: i, name: 'Row ' + i, region: REGIONS[i % 3], qty: i });
}

const cols = [{ data: 'id', title: 'Id' }, { data: 'name', title: 'Name' },
	{ data: 'region', title: 'Region', groupable: true },
	{ data: 'qty', title: 'Qty', searchType: 'numeric', aggregate: 'sum' }];

const def = mode => ({
	id: 't1', contractVersion: '5', dataMode: mode, dataUrl: '/data', rowIdField: 'id', columns: cols,
	group: { by: ['region'], maxGroups: 50 }
});

const headers = page => page.$$eval('#t1 tbody tr.juneau-view-group', e => e.map(x => x.textContent.replaceAll(/\s+/g, ' ').trim()));
const dataRows = page => page.$$eval('#t1 tbody tr[data-juneau-row-id]', e => e.filter(x => getComputedStyle(x).display !== 'none').length);

async function open(browser, html, mode, requests) {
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
			const byRegionThenId = (a, b) => {
				if (a.region === b.region) return a.id - b.id;
				return a.region < b.region ? -1 : 1;
			};
			const sorted = ROWS.slice().sort(byRegionThenId);
			const rows = sorted.slice(body.start || 0, (body.start || 0) + (body.length || 10));
			const out = { draw: body.draw, recordsTotal: 12, recordsFiltered: 12, data: rows };
			if (body.juneau?.groups) {
				out.groups = REGIONS.slice().sort((a, b) => a.localeCompare(b)).map(r => ({ key: [r], count: 4, aggregates: { qty: ROWS.filter(x => x.region === r).reduce((a, x) => a + x.qty, 0) } }));
				out.groupsMeta = { overflow: false };
			}
			return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(out) });
		}
		return route.fulfill({ status: 404, body: 'none' });
	});
	await page.goto(ORIGIN + '/page.html');
	await page.evaluate(d => window.JuneauViews.init.initTableFromDef(document.getElementById('t1'), d), def(mode));
	await page.waitForSelector('#t1 tbody tr[data-juneau-row-id]', { timeout: 15000 });
	await page.waitForSelector('#t1 tbody tr.juneau-view-group', { timeout: 15000 });
	await sleep(400);
	return { context, page, errors };
}

(async () => {
	const fixture = process.argv[2];
	if (!fixture) { process.stderr.write('usage: node table-group-browser.cjs <fixture.html>\n'); process.exit(2); }
	const html = fs.readFileSync(fixture, 'utf8');
	const browser = await chromium.launch();
	const r = { errors: [] };
	try {
		{ // NOSONAR javascript:S1199 - scopes s, page per case
			const s = await open(browser, html, 'client', []);
			const page = s.page;
			await page.evaluate(() => window.jQuery('#t1').DataTable().page.len(50).draw());
			await sleep(300);
			r.clientHeaders = await headers(page);
			r.clientVisibleRows = await dataRows(page);
			r.clientExpanded = await page.$$eval('#t1 tbody tr.juneau-view-group .juneau-view-group-toggle', e => e.map(x => x.getAttribute('aria-expanded')));
			await page.click('#t1 tbody tr.juneau-view-group .juneau-view-group-toggle');
			await sleep(300);
			r.clientCollapsedExpanded = await page.$$eval('#t1 tbody tr.juneau-view-group .juneau-view-group-toggle', e => e.map(x => x.getAttribute('aria-expanded')));
			r.clientCollapsedVisibleRows = await dataRows(page);
			r.clientFocusKept = await page.evaluate(() => document.activeElement?.classList.contains('juneau-view-group-toggle'));
			r.errors.push(...s.errors);
			await s.context.close();
		}
		{ // NOSONAR javascript:S1199 - scopes requests, s, page per case
			const requests = [];
			const s = await open(browser, html, 'server', requests);
			const page = s.page;
			r.serverHeaders = await headers(page);
			r.serverFirstOrder = requests[0]?.order;
			r.serverFirstGroups = requests[0]?.juneau?.groups;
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
