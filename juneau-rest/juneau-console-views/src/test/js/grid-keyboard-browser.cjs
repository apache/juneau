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
 * grid-keyboard-browser.cjs - real-browser prober for the table keyboard model and ARIA grid against REAL
 * DataTables 2: one roving tab stop, arrow / Home / End / Page keys, Enter on a header sorts (Shift+Enter adds a key),
 * the shortcut overlay opens and returns focus, and the opt-out leaves the table untouched.
 *
 * Never runs in a default build.  Driven by GridKeyboard_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node grid-keyboard-browser.cjs <page.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

/** Describes where focus is: row / column of the active cell plus tab-stop bookkeeping for table {@code id}. */
const STATE = function (id) {
	const t = document.getElementById(id);
	const a = document.activeElement;
	const cell = a?.closest ? a.closest('td,th') : null;
	const row = cell ? cell.parentElement : null;
	const rows = Array.from(t.querySelectorAll('tr'));
	return {
		where: cell ? (row.parentElement.tagName.toLowerCase() + ':' + rows.indexOf(row) + ':' + Array.from(row.children).indexOf(cell)) : 'none',
		text: cell ? cell.textContent.trim().slice(0, 12) : '',
		stops: Array.from(t.querySelectorAll('[tabindex="0"]')).length,
		role: t.getAttribute('role') || '',
		overlay: !!document.querySelector('.juneau-view-grid-help'),
		overlayFocus: !!a?.closest?.('.juneau-view-grid-help'),
		order: window.__tables[id].dt.order().filter(k => k[1]).map(k => k[0] + k[1][0]).join('+'),
		page: window.__tables[id].dt.page(),
		announcer: t.__juneauAnnouncerEl?.textContent || ''
	};
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) { process.stderr.write('usage: node grid-keyboard-browser.cjs <page.html>\n'); process.exit(2); }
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
		const state = async id => { await page.waitForTimeout(80); return page.evaluate(STATE, id); };
		const press = async k => { await page.keyboard.press(k); };

		await page.evaluate(() => window.__build('g', 23, {}));
		report.initial = await state('g');

		// Tab from the control before the table lands on exactly one cell.
		await page.focus('#before');
		await press('Tab');
		report.afterTab = await state('g');
		await press('ArrowDown');
		report.down = await state('g');
		await press('ArrowRight');
		report.right = await state('g');
		await press('End');
		report.end = await state('g');
		await press('Home');
		report.home = await state('g');
		await press('Control+End');
		report.ctrlEnd = await state('g');
		await press('Control+Home');
		report.ctrlHome = await state('g');

		// A second Tab leaves the table (one tab stop).
		await press('Tab');
		report.tabOut = await page.evaluate(() => document.activeElement.id);

		// PageDown changes the page; PageUp returns.
		await page.focus('#before');
		await press('Tab');
		await press('PageDown');
		report.pageDown = await state('g');
		await press('PageUp');
		report.pageUp = await state('g');

		// Enter on a header cell sorts; Shift+Enter on another adds a key.
		await press('ArrowUp');
		report.header = await state('g');
		await press('Enter');
		report.sortEnter = await state('g');
		await press('ArrowRight');
		await press('Shift+Enter');
		report.sortAdd = await state('g');

		// The ? overlay opens, takes focus, and Escape returns it to the cell.
		await press('Shift+Slash');
		report.help = await state('g');
		await press('Escape');
		report.helpClosed = await state('g');

		// Opt-out: no roles, no roving tabindex.
		await page.evaluate(() => window.__build('off', 12, { keyboardGrid: false }));
		report.off = await state('off');

		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
