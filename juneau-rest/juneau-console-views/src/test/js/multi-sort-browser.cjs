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
 * multi-sort-browser.cjs - real-browser prober for multi-column sorting against REAL DataTables 2: Shift-click and
 * Shift+Enter / Shift+Space add sort keys, position numerals and aria-sort follow, the key limit is announced, and
 * focus stays on the sort control.
 *
 * Never runs in a default build.  Driven by MultiSort_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node multi-sort-browser.cjs <page.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

/** Reads the sort state of table {@code id} as plain data. */
const STATE = function (id) {
	const t = document.getElementById(id);
	const dt = window.__tables[id].dt;
	const heads = Array.from(t.querySelectorAll('thead th'));
	return {
		order: dt.order().filter(k => k[1]).map(k => k[0] + k[1][0]).join('+'),
		pos: heads.map(h => h.dataset.sortPos || '-').join(''),
		numerals: heads.map(h => { const n = h.querySelector('.juneau-view-sort-pos'); return n ? n.textContent : '-'; }).join(''),
		aria: heads.map(h => h.getAttribute('aria-sort') ? h.getAttribute('aria-sort')[0] : '-').join(''),
		focusIsSortControl: !!document.activeElement?.classList.contains('dt-column-order'),
		firstRows: Array.from(t.querySelectorAll('tbody tr')).slice(0, 6).map(tr => Array.from(tr.children).map(td => td.textContent).join('|')),
		announcer: t.__juneauAnnouncerEl?.textContent || ''
	};
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) { process.stderr.write('usage: node multi-sort-browser.cjs <page.html>\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) { throw new Error('fixture not found: ' + fixture); }
	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage({ viewport: { width: 1000, height: 700 } });
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto(url);
		await page.waitForFunction(() => !!window.__build, null, { timeout: 15000 });
		const report = {};
		const ctl = (id, col) => '#' + id + ' thead th:nth-child(' + (col + 1) + ') span.dt-column-order';
		const state = async id => { await page.waitForTimeout(80); return page.evaluate(STATE, id); };

		await page.evaluate(() => window.__build('m', 60, {}));

		// B1 - a Shift-click on a second header adds a key (columns: 0 Group, 1 Name, 2 Age).
		await page.click(ctl('m', 0));
		report.afterPlain = await state('m');
		await page.click(ctl('m', 1), { modifiers: ['Shift'] });
		report.afterShiftAdd = await state('m');
		// B6 - a numeral does not wrap or overflow its header cell (measured while two keys show their numerals).
		report.numeralFits = await page.evaluate(function () {
			const t = document.getElementById('m');
			const pos = Array.from(t.querySelectorAll('thead th .juneau-view-sort-pos'));
			return pos.length > 0 && pos.every(function (n) {
				const th = n.closest('th');
				const flex = th.querySelector('.dt-column-header') || th;
				return flex.scrollWidth <= flex.clientWidth + 1 && th.scrollWidth <= th.clientWidth + 1;
			});
		});
		// B3 - cycling the first key in place keeps its position, a third click removes it.
		await page.click(ctl('m', 0), { modifiers: ['Shift'] });
		report.afterShiftFlip = await state('m');
		await page.click(ctl('m', 0), { modifiers: ['Shift'] });
		report.afterShiftRemove = await state('m');
		// A plain click replaces the whole chain.
		await page.click(ctl('m', 2));
		report.afterPlainReplace = await state('m');

		// B2/B10 - the keyboard: Shift+Enter adds a key, plain Enter replaces; focus stays on the control.
		await page.evaluate(() => window.__tables.m.dt.order([[0, 'asc']]).draw());
		await page.focus(ctl('m', 1));
		await page.keyboard.press('Shift+Enter');
		report.keyShiftEnter = await state('m');
		await page.focus(ctl('m', 2));
		await page.keyboard.press('Shift+Space');
		report.keyShiftSpace = await state('m');
		await page.focus(ctl('m', 1));
		await page.keyboard.press('Enter');
		report.keyPlainEnter = await state('m');

		// B7 - the limit: a third key past maxSortKeys 2 is refused and announced.
		await page.evaluate(() => window.__build('lim', 60, { maxSortKeys: 2 }));
		await page.click(ctl('lim', 0));
		await page.click(ctl('lim', 1), { modifiers: ['Shift'] });
		await page.click(ctl('lim', 2), { modifiers: ['Shift'] });
		report.limit = await state('lim');

		// maxSortKeys 1: Shift adds nothing.
		await page.evaluate(() => window.__build('one', 60, { maxSortKeys: 1 }));
		await page.click(ctl('one', 0));
		await page.click(ctl('one', 1), { modifiers: ['Shift'] });
		report.limitOne = await state('one');

		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
