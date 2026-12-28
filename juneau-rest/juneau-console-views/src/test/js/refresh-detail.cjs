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
 * refresh-detail.cjs - real-browser, real-server prober for the `refreshDetail` and `navigate` success behaviors of a
 * row action: the REAL juneau-views.js runtime boots a server-mode table whose row detail has a fields tab and a
 * nested-table tab, and the prober clicks row actions and reports what was fetched and what the page shows.
 *
 * Never runs in a default build.  Driven by RefreshDetail_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node refresh-detail.cjs <baseUrl>
 */
'use strict';

const { chromium } = require('playwright');

const ROOT = 'table[data-juneau-view="root"]';
const ROOT_ROW = ROOT + ' > tbody > tr[data-juneau-row-id="1"]';
const NESTED = 'table[data-juneau-view="lines"]';
const NESTED_ROW = NESTED + ' > tbody > tr[data-juneau-row-id="11"]';
const PANEL = ROOT + ' .juneau-view-detail-panel';
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function counts(page, base) {
	return (await page.request.get(base + 'counts')).json();
}

async function waitUntil(pred, ms) {
	const started = Date.now();
	while (Date.now() - started < ms) {
		if (await pred()) return true;
		await sleep(50);
	}
	return false;
}

/** Fails the run, naming the step, when a wait timed out. */
function must(ok, what) {
	if (!ok) throw new Error('timed out waiting for: ' + what);
}

/** Waits until the request counters have not moved for `quietMs`, so a late extra fetch is caught rather than slept past. */
async function stable(page, base, quietMs) {
	let last = JSON.stringify(await counts(page, base));
	let since = Date.now();
	const started = Date.now();
	while (Date.now() - since < quietMs) {
		if (Date.now() - started > 15000) throw new Error('request counters never settled');
		await sleep(50);
		const now = JSON.stringify(await counts(page, base));
		if (now !== last) { last = now; since = Date.now(); }
	}
}

/** Opens the row's action menu and runs the named action from it. */
async function runAction(page, rowSelector, actionId) {
	await page.click(rowSelector + ' .juneau-view-action-trigger');
	await page.click('.juneau-view-action-item[data-action-id="' + actionId + '"]');
}

(async () => {
	const [base] = process.argv.slice(2);
	if (!base) {
		process.stderr.write('usage: node refresh-detail.cjs <baseUrl>\n');
		process.exit(2);
	}
	const browser = await chromium.launch();
	const diag = [];
	try {
		const page = await browser.newPage();
		const failures = [];
		const warnings = [];
		page.on('console', m => {
			diag.push('console.' + m.type() + ': ' + m.text());
			if (m.type() === 'error') failures.push(m.text());
			if (m.type() === 'warning') warnings.push(m.text());
		});
		page.on('pageerror', e => { diag.push('pageerror: ' + e); failures.push(String(e)); });
		page.on('response', r => { if (!r.ok()) diag.push('response: ' + r.status() + ' ' + r.url()); });

		const report = {};
		try {
			await page.goto(base);
			await page.waitForFunction(() => !!(window.jQuery?.fn?.DataTable && window.JuneauViews), null, { timeout: 15000 });
			await page.waitForSelector(ROOT_ROW, { timeout: 15000 });
			await stable(page, base, 400);

			// 1. The same action on the top-level table (no detail panel): redraw, and nothing else is fetched.
			let before = await counts(page, base);
			await runAction(page, ROOT_ROW, 'bump');
			must(await waitUntil(async () => (await counts(page, base)).query > before.query, 5000), 'top-level redraw fetch');
			await stable(page, base, 600);
			let after = await counts(page, base);
			report.topLevel = { queryDelta: after.query - before.query, detailDelta: after.detail - before.detail };

			// 2. A nested action: expand the row, go to the Lines tab, bump.
			await page.click(ROOT_ROW + ' td.juneau-view-detail-control');
			await page.waitForSelector('[data-juneau-strip-tab="lines"]', { timeout: 10000 });
			await page.click('[data-juneau-strip-tab="lines"]');
			await page.waitForSelector(NESTED_ROW, { timeout: 10000 });
			await stable(page, base, 400);
			before = await counts(page, base);
			await runAction(page, NESTED_ROW, 'bump');
			must(await waitUntil(async () => (await counts(page, base)).detail > before.detail, 8000), 'detail refetch after nested bump');
			await page.waitForSelector(NESTED_ROW, { timeout: 10000 });
			await stable(page, base, 600);
			after = await counts(page, base);
			const state = await page.evaluate(panelSel => {
				const open = document.querySelectorAll('table[data-juneau-view="root"] tr.juneau-view-detail-open').length;
				const sel = document.querySelector(panelSel + ' [data-juneau-strip-tab][aria-selected="true"]');
				const toast = Array.from(document.querySelectorAll('.juneau-view-bulk-toast')).map(t => t.textContent);
				return { panelOpen: open === 1, activeTab: sel ? sel.dataset.juneauStripTab : null, toast: toast };
			}, PANEL);
			report.nested = {
				queryDelta: after.query - before.query,
				detailRefetched: after.detail > before.detail,
				panelOpen: state.panelOpen,
				activeTab: state.activeTab,
				nestedRedrawn: after.lines > before.lines,
				messageVisible: state.toast.some(t => t.includes('Bumped'))
			};
			await page.click(PANEL + ' [data-juneau-strip-tab="summary"]');
			must(await waitUntil(() => page.evaluate(panelSel => !!document.querySelector(panelSel + ' [role="tabpanel"]:not([hidden])'), PANEL), 5000), 'summary tabpanel');
			report.nested.summaryAmount = await page.evaluate(panelSel => {
				const m = /\d+/.exec(document.querySelector(panelSel + ' [role="tabpanel"]:not([hidden])')?.textContent || '');
				return m ? Number(m[0]) : null;
			}, PANEL);

			// 3. navigate to a same-origin target moves the page.
			await page.click(PANEL + ' [data-juneau-strip-tab="lines"]');
			await page.waitForSelector(NESTED_ROW, { timeout: 10000 });
			await runAction(page, NESTED_ROW, 'goOk');
			must(await waitUntil(async () => page.url().endsWith('/fixture/next'), 8000), 'navigate to /fixture/next');
			report.navigate = { url: new URL(page.url()).pathname, nextHits: (await counts(page, base)).next };

			// 4. navigate to another origin is refused: the table redraws and one warning is logged.
			await page.goto(base);
			await page.waitForSelector(ROOT_ROW, { timeout: 15000 });
			await stable(page, base, 400);
			await page.click(ROOT_ROW + ' td.juneau-view-detail-control');
			await page.waitForSelector('[data-juneau-strip-tab="lines"]', { timeout: 10000 });
			await page.click(PANEL + ' [data-juneau-strip-tab="lines"]');
			await page.waitForSelector(NESTED_ROW, { timeout: 10000 });
			await stable(page, base, 400);
			before = await counts(page, base);
			const warnsBefore = warnings.length;
			await runAction(page, NESTED_ROW, 'goBad');
			must(await waitUntil(async () => (await counts(page, base)).lines > before.lines, 8000), 'nested redraw after refused navigate');
			await stable(page, base, 600);
			after = await counts(page, base);
			report.navigateRefused = {
				stayed: new URL(page.url()).pathname === '/',
				linesDelta: after.lines - before.lines,
				warnings: warnings.length - warnsBefore
			};

			// 5. An inline-edit (staged INLINE) action declared refreshDetail inside the nested tab: the parent redraw rebuilds the
			// nested table once, and the editor adds no second fetch of it.
			await page.goto(base);
			await page.waitForSelector(ROOT_ROW, { timeout: 15000 });
			await stable(page, base, 400);
			await page.click(ROOT_ROW + ' td.juneau-view-detail-control');
			await page.waitForSelector('[data-juneau-strip-tab="lines"]', { timeout: 10000 });
			await page.click(PANEL + ' [data-juneau-strip-tab="lines"]');
			await page.waitForSelector(NESTED_ROW + ' .juneau-edit-pencil', { timeout: 10000 });
			await stable(page, base, 400);
			before = await counts(page, base);
			await page.click(NESTED_ROW + ' .juneau-edit-pencil');
			await page.fill(NESTED_ROW + ' .juneau-edit-input', 'renamed line');
			await page.press(NESTED_ROW + ' .juneau-edit-input', 'Enter');
			must(await waitUntil(async () => (await counts(page, base)).renames > before.renames, 8000), 'inline rename request');
			must(await waitUntil(async () => (await counts(page, base)).lines > before.lines, 8000), 'nested refetch after inline rename');
			await stable(page, base, 800);
			after = await counts(page, base);
			report.inlineEdit = {
				renames: after.renames - before.renames,
				linesDelta: after.lines - before.lines,
				queryDelta: after.query - before.query,
				messageVisible: await page.evaluate(() => Array.from(document.querySelectorAll('.juneau-view-bulk-toast')).some(t => t.textContent.includes('Renamed')))
			};
		} catch (error) {
			process.stderr.write('--- prober diagnostics ---\n' + diag.join('\n') + '\n--- end diagnostics ---\n');
			throw error;
		}
		report.jsFailures = failures.slice();
		report.diagnostics = diag.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => {
	process.stderr.write(String(error?.stack || error) + '\n');
	process.exit(1);
});
