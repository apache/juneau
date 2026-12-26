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
 * dashboard-layout-browser.cjs - real-browser prober for dashboard layout editing (juneau-dashboard-layout.js).
 * It drives a self-contained fixture page with Chromium: native drag-and-drop of panels and rail sections, the
 * cancel paths, edge resize with a real mouse, the button equivalents, the hidden tray, reset with undo, and the
 * persistence, version-bump and storage-unavailable behaviours.  Every assertion lives in DashboardLayout_BrowserTest.
 *
 * Never runs in a default build.  Driven by DashboardLayout_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node dashboard-layout-browser.cjs <page.html> [edit|persist|version|nostorage]
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const KEY = 'juneau.pagestate.page.dashboard.t.layout';

(async () => {
	const fixture = process.argv[2];
	const mode = process.argv[3] || 'edit';
	if (!fixture) { process.stderr.write('usage: node dashboard-layout-browser.cjs <page.html> [mode]\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) { throw new Error('fixture not found: ' + fixture); }
	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
		const out = { mode: mode, errors: [] };
		page.on('pageerror', e => out.errors.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') out.errors.push(m.text()); });

		const order = () => page.evaluate(() => Array.from(document.querySelectorAll('.jc-dash-grid > .jc-dash-panel'))
			.filter(p => !p.hidden).map(p => p.querySelector('.jc-card').id).join(','));
		const railOrder = () => page.evaluate(() => Array.from(document.querySelectorAll('.jc-dash-rail > .jc-dash-section')).map(s => {
			const h = s.querySelector('.jc-card');
			const l = s.querySelector('legend');
			if (h) { return h.id; }
			return l ? l.textContent.toLowerCase() : '?';
		}).join(','));
		const span = id => page.evaluate(i => Number(document.getElementById(i).parentElement.dataset.span ?? null), id);
		const live = async () => { await page.waitForTimeout(60); return page.evaluate(() => document.querySelector('.jc-dash-layout-live').textContent); };
		const saved = () => page.evaluate(k => localStorage.getItem(k) || '', KEY);
		const count = sel => page.locator(sel).count();
		const shown = sel => page.locator(sel + ':not([hidden])').count();
		const grip = id => '.jc-dash-panel:has(#' + id + ') .jc-dash-grip';
		const sectionBy = t => '.jc-dash-section:has(> legend:text-is("' + t + '"))';
		const toggle = () => page.click('.jc-dash-layout-toggle');
		const act = (a, id) => page.click('button[data-act=' + a + '][data-id=' + id + ']');
		const open = async suffix => { await page.goto(url + (suffix || '')); await page.waitForSelector('.jc-dash-layout-toggle'); };

		if (mode === 'edit') {
			await open();
			out.initial = await order();
			await toggle();
			out.editing = [await page.getAttribute('.jc-dash-layout-toggle', 'aria-pressed'), await count('.jc-dash-panel > .jc-dash-edit')].join(',');

			// Panel drag and drop onto the left part of the first panel.
			await page.dragAndDrop(grip('d'), '.jc-dash-panel:has(#a)', { targetPosition: { x: 12, y: 20 } });
			out.dndPanel = await order();
			out.dndPanelAnnounce = await live();

			// Rail section drag and drop.
			out.railBefore = await railOrder();
			await page.dragAndDrop(sectionBy('X') + ' .jc-dash-grip', sectionBy('Q'), { targetPosition: { x: 12, y: 4 } });
			out.dndRail = await railOrder();

			// While a rail section is dragged over another one, the drop marker has a real box inside the rail.
			const xg = await page.locator(sectionBy('X') + ' .jc-dash-grip').boundingBox();
			const q = await page.locator(sectionBy('Q')).boundingBox();
			await page.mouse.move(xg.x + xg.width / 2, xg.y + xg.height / 2);
			await page.mouse.down();
			await page.mouse.move(q.x + 12, q.y + 4, { steps: 8 });
			await page.mouse.move(q.x + 14, q.y + 5, { steps: 2 });
			out.marker = await page.evaluate(() => {
				const m = document.querySelector('.jc-dash-rail .jc-dash-drop');
				const r = document.querySelector('.jc-dash-rail');
				if (!m) { return null; }
				const a = m.getBoundingClientRect();
				const b = r.getBoundingClientRect();
				return { h: a.height, w: a.width, inside: a.top >= b.top - 1 && a.bottom <= b.bottom + 1 && a.left >= b.left - 1 && a.right <= b.right + 1 };
			});
			await page.keyboard.press('Escape');
			await page.mouse.up();
			out.railAfterMarker = await railOrder();

			// A panel dropped on the rail is not accepted there.
			const beforeRail = await order();
			await page.dragAndDrop(grip('c'), '.jc-dash-rail', { targetPosition: { x: 20, y: 20 } });
			out.panelOnRail = (await order()) === beforeRail;

			// Cancel: released outside every zone, then Escape mid-drag.
			const beforeCancel = await order();
			await page.dragAndDrop(grip('c'), '.jc-dash-header', { targetPosition: { x: 5, y: 5 } });
			out.outsideDrop = (await order()) === beforeCancel;
			out.outsideAnnounce = await live();
			const g = await page.locator(grip('c')).boundingBox();
			await page.mouse.move(g.x + g.width / 2, g.y + g.height / 2);
			await page.mouse.down();
			await page.mouse.move(g.x + 40, g.y + 40, { steps: 5 });
			await page.keyboard.press('Escape');
			await page.mouse.up();
			out.escDrop = (await order()) === beforeCancel;
			out.escDropAnnounce = await live();

			// Edge resize of c with the real mouse.
			const startSpan = await span('c');
			const edge = await page.locator('.jc-dash-panel:has(#c) .jc-dash-edge').boundingBox();
			const cell = await page.locator('.jc-dash-panel:has(#c)').boundingBox();
			await page.mouse.move(edge.x + edge.width / 2, edge.y + edge.height / 2);
			await page.mouse.down();
			await page.mouse.move(edge.x + edge.width / 2 + cell.width * 2, edge.y + edge.height / 2, { steps: 8 });
			await page.mouse.up();
			out.resize = startSpan + '->' + await span('c');
			out.resizeAnnounce = await live();

			// Escape during an edge resize puts the width back (the key is heard on the document).
			const spanBeforeEsc = await span('c');
			const edge2 = await page.locator('.jc-dash-panel:has(#c) .jc-dash-edge').boundingBox();
			const cell2 = await page.locator('.jc-dash-panel:has(#c)').boundingBox();
			await page.mouse.move(edge2.x + edge2.width / 2, edge2.y + edge2.height / 2);
			await page.mouse.down();
			await page.mouse.move(edge2.x + edge2.width / 2 - cell2.width * 1.5, edge2.y + edge2.height / 2, { steps: 8 });
			out.resizeEscMid = await span('c');
			await page.keyboard.press('Escape');
			await page.mouse.up();
			out.resizeEsc = spanBeforeEsc + '->' + await span('c');
			out.resizeEscAnnounce = await live();

			// Button equivalents.
			await act('wider', 'd'); await act('wider', 'd');
			out.wider = await span('d');
			await act('narrower', 'd');
			out.narrower = await span('d');
			const before = await order();
			await act('later', 'a');
			out.later = await order();
			await act('earlier', 'a');
			out.earlier = await order();
			out.earlierRestores = (await order()) === before;

			// Hide and the restore tray; a required panel has no Hide.
			out.requiredHasNoHide = await count('button[data-act=hide][data-id=b]');
			await act('hide', 'c');
			out.hidden = await order();
			out.tray = await page.locator('.jc-dash-tray button[data-act=restore]').allTextContents();
			await act('restore', 'c');
			out.restored = await order();

			// Reset with Undo, and the customized indicator.
			out.customizedWhileEditing = await shown('.jc-dash-customized');
			await page.click('.jc-dash-edit-actions button[data-act=reset]');
			out.afterReset = await order();
			out.resetAnnounce = await live();
			await page.click('button[data-act=undo]');
			out.afterUndo = await order();
			await toggle();
			out.indicatorShown = await shown('.jc-dash-customized');
			out.savedAfterDone = await saved();

			// Reset from the header.
			await page.click('.jc-dash-customized button[data-act=reset]');
			out.headerReset = [await order(), await shown('.jc-dash-customized'), await saved()].join('|');
		}

		if (mode === 'persist') {
			await open();
			await toggle();
			await act('later', 'a');
			await act('hide', 'c');
			await act('wider', 'd');
			out.orderBefore = await order();
			await toggle();
			out.saved = await saved();
			await page.reload();
			await page.waitForSelector('.jc-dash-layout-toggle');
			out.orderAfterReload = await order();
			out.spanDAfterReload = await span('d');
			out.indicatorAfterReload = await shown('.jc-dash-customized');
			await toggle();
			out.trayAfterReload = await page.locator('.jc-dash-tray button[data-act=restore]').allTextContents();
			out.hash = await page.evaluate(() => location.hash);
			await act('restore', 'c');
			await toggle();
			await page.reload();
			await page.waitForSelector('.jc-dash-layout-toggle');
			out.afterRestoreReload = await order();
		}

		if (mode === 'version') {
			await open('?v=1');
			await toggle();
			await act('later', 'a');
			await toggle();
			out.savedV1 = await saved();
			await open('?v=2');
			out.orderAfterBump = await order();
			out.savedAfterBump = await saved();
			out.indicatorAfterBump = await shown('.jc-dash-customized');
		}

		if (mode === 'nostorage') {
			await open('?nostorage=1');
			await toggle();
			out.note = await page.evaluate(() => {
				const n = document.querySelector('.jc-dash-note-storage');
				return n && !n.hasAttribute('hidden') ? n.textContent : 'hidden';
			});
			await act('later', 'a');
			out.orderEdited = await order();
			await toggle();
		}

		process.stdout.write(JSON.stringify(out) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
