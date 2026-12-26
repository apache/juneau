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
 * column-layout-browser.cjs - real-browser prober for column freeze, resize and responsive collapse against REAL
 * DataTables 2: a frozen column stays at the region's start edge while the table scrolls, a drag, the keyboard and a
 * double click resize a column (Escape cancels a drag, a drag never sorts), and a narrow region folds the low
 * priority columns into the row details and returns them when it widens.
 *
 * Never runs in a default build.  Driven by ColumnLayout_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node column-layout-browser.cjs <page.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const SNAP = function (id) {
	const t = document.getElementById(id);
	const region = t.closest('.dt-layout-cell');
	const heads = Array.from(t.querySelectorAll('thead th'));
	const cols = t.querySelector('colgroup[data-juneau-colgroup]');
	const rr = region.getBoundingClientRect();
	const firstRow = t.querySelector('tbody tr');
	const cells = firstRow ? Array.from(firstRow.children) : [];
	const frozenCells = cells.filter(c => c.classList.contains('juneau-col-frozen'));
	const shown = heads.filter(h => !h.classList.contains('juneau-col-collapsed'));
	return {
		frozenAttr: t.dataset.juneauFrozen || '',
		fixed: 'juneauFixed' in t.dataset,
		frozenCount: frozenCells.length,
		frozenPos: frozenCells.length ? getComputedStyle(frozenCells[0]).position : '',
		frozenDelta: frozenCells.length ? Math.round(frozenCells[0].getBoundingClientRect().left - rr.left) : null,
		scrollLeft: region.scrollLeft,
		heads: heads.map(h => h.textContent.trim()).join('|'),
		shownHeads: shown.map(h => h.textContent.trim()).join('|'),
		collapsedCount: heads.filter(h => h.classList.contains('juneau-col-collapsed')).length,
		widths: shown.map(h => Math.round(h.getBoundingClientRect().width)).join(','),
		colWidths: cols ? Array.from(cols.children).map(c => c.style.width || '-').join(',') : '',
		handles: t.querySelectorAll('.juneau-col-resize-handle').length,
		handleAria: (t.querySelector('.juneau-col-resize-handle') || { getAttribute: () => '' }).getAttribute('aria-label'),
		order: window.__tables[id].dt.order().filter(k => k[1]).map(k => k[0] + k[1][0]).join('+'),
		ariaColcount: t.getAttribute('aria-colcount') || '',
		foldHeader: !!t.querySelector('thead th.juneau-view-detail-th'),
		foldOpen: t.querySelectorAll('tbody tr.juneau-view-detail-open').length,
		folded: Array.from(t.querySelectorAll('.juneau-view-folded dt')).map(d => d.textContent).join('|'),
		foldedValues: Array.from(t.querySelectorAll('.juneau-view-folded dd')).map(d => d.textContent.trim()).join('|'),
		childColspan: (t.querySelector('tr.child > td, tbody tr td[colspan]') || { getAttribute: () => '' }).getAttribute('colspan'),
		tableOverflow: region.scrollWidth > region.clientWidth + 1
	};
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) { process.stderr.write('usage: node column-layout-browser.cjs <page.html>\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) { throw new Error('fixture not found: ' + fixture); }
	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage({ viewport: { width: 1200, height: 800 } });
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto(url);
		await page.waitForFunction(() => !!window.__build, null, { timeout: 15000 });
		const report = {};
		const snap = async id => { await page.waitForTimeout(120); return page.evaluate(SNAP, id); };
		const handleBox = async (id, n) => {
			const h = page.locator('#' + id + ' .juneau-col-resize-handle').nth(n);
			await h.scrollIntoViewIfNeeded();
			return h.boundingBox();
		};

		// Freeze: the first column pins to the region's start edge while the table scrolls.
		await page.evaluate(() => window.__build('fz', { freezeColumns: 1 }, 500));
		report.freezeIdle = await snap('fz');
		await page.evaluate(() => { document.getElementById('fz').closest('.dt-layout-cell').scrollLeft = 220; });
		report.freezeScrolled = await snap('fz');
		await page.evaluate(() => window.__build('fz2', { freezeColumns: 2 }, 500));
		report.freezeTwo = await snap('fz2');
		await page.evaluate(() => window.__build('fz3', { freezeColumns: 4 }, 300));
		report.freezeCapped = await snap('fz3');

		// Resize by dragging: the handle moves the column edge, the table stays unsorted, Escape cancels.
		await page.evaluate(() => window.__build('rs', {}, 900));
		report.resizeInitial = await snap('rs');
		let box = await handleBox('rs', 1);
		await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
		await page.mouse.down();
		await page.mouse.move(box.x + box.width / 2 + 60, box.y + box.height / 2, { steps: 4 });
		await page.mouse.up();
		report.resizeDragged = await snap('rs');
		box = await handleBox('rs', 1);
		await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
		await page.mouse.down();
		await page.mouse.move(box.x + box.width / 2 + 80, box.y + box.height / 2, { steps: 4 });
		await page.keyboard.press('Escape');
		await page.mouse.up();
		report.resizeEscaped = await snap('rs');
		// Keyboard on a focused handle.
		await page.locator('#rs .juneau-col-resize-handle').nth(1).focus();
		await page.keyboard.press('ArrowRight');
		report.resizeKeyRight = await snap('rs');
		await page.keyboard.press('Shift+ArrowLeft');
		report.resizeKeyShiftLeft = await snap('rs');
		await page.keyboard.press('Home');
		report.resizeKeyHome = await snap('rs');
		await page.keyboard.press('Enter');
		report.resizeKeyEnter = await snap('rs');
		await page.locator('#rs .juneau-col-resize-handle').nth(0).dblclick();
		report.resizeDblclick = await snap('rs');
		report.resizeHandleRole = await page.evaluate(() => {
			const h = document.querySelector('#rs .juneau-col-resize-handle');
			return h.getAttribute('role') + '|' + h.getAttribute('aria-orientation') + '|' + h.getAttribute('aria-valuemin');
		});
		await page.evaluate(() => window.__build('rg', { keyboardGrid: true }, 900));
		report.gridResizeOn = await snap('rg');

		// Responsive: a narrow region folds the low priority columns, a wide one returns them.
		await page.evaluate(() => window.__build('rp', { responsive: true }, 420));
		report.responsiveNarrow = await snap('rp');
		const toggle = async () => {
			try { await page.locator('#rp tbody tr').first().locator('button.juneau-view-detail-toggle').click({ timeout: 3000 }); return true; } catch (e) { return false; } // NOSONAR javascript:S2486 - a click that times out means the toggle is absent, which the caller reports as false
		};
		report.openClicked = await toggle();
		report.responsiveOpen = await snap('rp');
		report.closeClicked = await toggle();
		report.responsiveClosed = await snap('rp');
		await page.evaluate(() => { document.getElementById('rp').closest('.fx-box').style.width = '1400px'; });
		report.responsiveWide = await snap('rp');
		await page.evaluate(() => { document.getElementById('rp').closest('.fx-box').style.width = '420px'; });
		report.responsiveNarrowAgain = await snap('rp');
		report.announcer = await page.evaluate(() => document.getElementById('rp').__juneauAnnouncerEl?.textContent || '');

		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
