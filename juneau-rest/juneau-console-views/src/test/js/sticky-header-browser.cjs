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
 * sticky-header-browser.cjs - real-browser prober for the sticky table header against REAL DataTables 2: header
 * pinned while a long table scrolls inside its region, the opaque header background, the author override, the
 * scroll reset on sort, print and forced-colors emulation, the nested-table rule and the keyboard stop.
 *
 * Never runs in a default build.  Driven by StickyHeader_BrowserTest under `mvn -Pjs-tests`.
 *
 *   Usage:  node sticky-header-browser.cjs <page.html>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

/** Runs in the page: the shape probe, then one measurement block per spec case. */
const PROBE = async function () {
	const sleep = ms => new Promise(r => setTimeout(r, ms)); // NOSONAR javascript:S7721 - must stay nested: the enclosing probe is serialized into the browser
	const out = {};
	const regionOf = t => t.closest('.dt-layout-row.dt-layout-table > .dt-layout-cell'); // NOSONAR javascript:S7721 - must stay nested: the enclosing probe is serialized into the browser
	const top = el => Math.round(el.getBoundingClientRect().top); // NOSONAR javascript:S7721 - must stay nested: the enclosing probe is serialized into the browser

	// B13 - the DOM shape the child-combinator selector relies on.
	const a = window.__build('a', 200, {});
	const regionA = regionOf(a.table);
	out.shapeRegionFound = !!regionA;
	out.shapeTableIsDirectChild = !!regionA && a.table.parentElement === regionA;
	out.stickyMark = regionA ? regionA.dataset.juneauSticky ?? null : null;

	// B1 - 200 rows scroll inside the region; the header stays at the region's top after scrolling 3000px.
	out.regionClips = getComputedStyle(regionA).overflowY === 'auto';
	out.regionIsShorterThanContent = regionA.scrollHeight > regionA.clientHeight + 10;
	out.regionMaxHeightPx = Math.round(Number.parseFloat(getComputedStyle(regionA).maxHeight));
	out.viewportHeight = window.innerHeight;
	const th0 = a.table.querySelector('thead th');
	const headTopBefore = top(th0);
	regionA.scrollTop = 3000;
	await sleep(100);
	out.scrolled = regionA.scrollTop > 0;
	out.headerPinned = Math.abs(top(th0) - top(regionA)) <= 1 && Math.abs(top(th0) - headTopBefore) <= 1;
	out.thPosition = getComputedStyle(th0).position;

	// B8 - the header background is opaque (rows must not bleed through).
	const bg = getComputedStyle(th0).backgroundColor;
	out.headerBg = bg;
	out.headerOpaque = !/rgba\(.*,\s*0\)$/.test(bg) && bg !== 'transparent';

	// B3 - a sort while scrolled applies and resets the region to the top.
	regionA.scrollTop = 3000;
	await sleep(50);
	a.dt.order([[0, 'desc']]).draw();
	await sleep(100);
	out.sortResetsScroll = regionA.scrollTop === 0;

	// B5 - the region is a keyboard stop with the "scrollable" label, and focus is not hidden under the header.
	out.tabindex = regionA.getAttribute('tabindex');
	out.label = regionA.getAttribute('aria-label');
	out.scrollPaddingTop = regionA.style.getPropertyValue('scroll-padding-top');
	out.headerHeight = Math.round(a.table.querySelector('thead').getBoundingClientRect().height);

	// B4 - an author height wins; false removes the bound.
	const b = window.__build('b', 200, { stickyHeader: '40vh' });
	const regionB = regionOf(b.table);
	out.authorHeightPx = Math.round(regionB.getBoundingClientRect().height);
	out.authorHeightExpected = Math.round(window.innerHeight * 0.4);
	const c = window.__build('c', 200, { stickyHeader: false });
	const regionC = regionOf(c.table);
	out.offMark = regionC.dataset.juneauSticky ?? null;
	out.offNotBounded = regionC.scrollHeight <= regionC.clientHeight + 1;
	out.offThPosition = getComputedStyle(c.table.querySelector('thead th')).position;

	// B6 - a nested table (inside a detail panel) is not sticky and adds no region of its own.
	const n = window.__build('n', 200, {}, true);
	const regionN = regionOf(n.table);
	out.nestedMark = regionN ? regionN.dataset.juneauSticky ?? null : null;
	out.nestedThPosition = getComputedStyle(n.table.querySelector('thead th')).position;

	// B11 - the pinned header stays opaque even when a host sets a translucent header token: a solid base sits under it.
	document.documentElement.style.setProperty('--jc-table-header-bg', 'rgba(0, 0, 0, 0.1)');
	const thA = a.table.querySelector('thead th');
	const csA = getComputedStyle(thA);
	out.opaqueBase = csA.backgroundColor + '|' + (csA.backgroundImage !== 'none');
	document.documentElement.style.removeProperty('--jc-table-header-bg');

	// A short table is not bounded: no scroll, no keyboard stop.
	const s = window.__build('s', 5, {});
	const regionS = regionOf(s.table);
	out.shortNotScrollable = regionS.scrollHeight <= regionS.clientHeight + 1;
	out.shortNoTabindex = regionS.getAttribute('tabindex');

	// B2 - the header's bottom rule stays drawn while scrolled, and the row under it is a body row (not the header).
	regionA.scrollTop = 300;
	await sleep(100);
	out.headerRule = getComputedStyle(th0).boxShadow;
	const hb = th0.getBoundingClientRect();
	const probeX = Math.round(hb.left + 20);
	out.pointAtHeader = document.elementFromPoint(probeX, Math.round(hb.bottom - 3))?.closest('th') ? 'th' : 'other';
	out.pointUnderHeader = document.elementFromPoint(probeX, Math.round(hb.bottom + 3))?.closest('td') ? 'td' : 'other';

	// B4 - the column-search popover opens over the header and is not clipped by (or inside) the scroll region.
	const searchIcon = a.table.querySelector('thead th:nth-child(2) .juneau-view-col-search-icon');
	out.searchIconFound = !!searchIcon;
	if (searchIcon) {
		searchIcon.click();
		await sleep(150);
		const pop = document.querySelector('.juneau-view-col-search-popover');
		out.popoverOpen = !!pop;
		if (pop) {
			out.popoverInsideRegion = regionA.contains(pop);
			const pr = pop.getBoundingClientRect();
			out.popoverAboveHeader = Number(getComputedStyle(pop).zIndex) > Number(getComputedStyle(th0).zIndex);
			const hit = document.elementFromPoint(Math.round(pr.left + pr.width / 2), Math.round(pr.top + 10));
			out.popoverHitIsPopover = !!hit && !!hit.closest('.juneau-view-col-search-popover');
			document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
			await sleep(100);
		}
	}

	// B5 (part) - a focused control that was hidden under the header is scrolled clear of it.
	const bodyCell = a.table.querySelector('tbody tr:nth-child(30) td');
	const btn = document.createElement('button');
	btn.textContent = 'act';
	bodyCell.appendChild(btn);
	regionA.scrollTop = bodyCell.offsetTop;
	await sleep(50);
	btn.focus();
	await sleep(100);
	out.focusClearOfHeader = btn.getBoundingClientRect().top >= th0.getBoundingClientRect().bottom - 1;

	// B11 (fixture form) - redrawing in place (the live-row patch path) keeps the scroll position.
	regionA.scrollTop = 400;
	await sleep(50);
	const beforeTop = regionA.scrollTop;
	a.dt.row(5).data({ id: 'r5', name: 'patched', status: 'Open' }).draw(false);
	a.dt.row.add({ id: 'late', name: 'late', status: 'Open' }).draw(false);
	await sleep(100);
	out.livePatchBefore = beforeTop;
	out.livePatchAfter = regionA.scrollTop;
	out.livePatchKeepsScroll = regionA.scrollTop === beforeTop && beforeTop > 0;

	// B12 - the DT1 fallback: a wrapper-box table gets the same bound, pin and tab stop.
	const dt1Host = document.createElement('div');
	dt1Host.className = 'dataTables_wrapper';
	const dt1 = document.createElement('table');
	dt1.id = 'dt1';
	dt1.className = 'juneau-view-table';
	const head = dt1.createTHead().insertRow();
	['ID', 'Name'].forEach(function (t) { const th = document.createElement('th'); th.textContent = t; head.appendChild(th); });
	const body = dt1.createTBody();
	for (let i = 0; i < 200; i++) { const tr = body.insertRow(); tr.insertCell().textContent = 'r' + i; tr.insertCell().textContent = 'n' + i; }
	dt1Host.appendChild(dt1);
	document.getElementById('host').appendChild(dt1Host);
	JuneauViews.init.ensureTableScroll(dt1, {});
	JuneauViews.init.applyScrollRegionA11y(dt1, { viewDef: {} });
	const box1 = dt1.parentElement;
	out.dt1Box = box1.className;
	out.dt1Mark = box1.dataset.juneauSticky ?? null;
	out.dt1Bounded = box1.scrollHeight > box1.clientHeight + 10;
	out.dt1TabStop = box1.getAttribute('tabindex');
	box1.scrollTop = 500;
	await sleep(100);
	out.dt1HeaderPinned = Math.abs(top(dt1.querySelector('thead th')) - top(box1)) <= 1;

	return out;
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) { process.stderr.write('usage: node sticky-header-browser.cjs <page.html>\n'); process.exit(2); }
	if (!fs.existsSync(fixture)) {
		throw new Error('fixture not found: ' + fixture);
	}
	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage({ viewport: { width: 1000, height: 600 } });
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto(url);
		await page.waitForFunction(() => !!window.__build, null, { timeout: 15000 });
		const report = await page.evaluate(PROBE);

		// B5 - keyboard: Tab to the region, PageDown scrolls it, Tab again leaves it.
		report.keyboard = await (async function () {
			await page.evaluate(function () { const r = document.querySelector('#a').closest('.dt-layout-row.dt-layout-table > .dt-layout-cell'); r.scrollTop = 0; r.focus(); });
			const focused = await page.evaluate(function () { const r = document.querySelector('#a').closest('.dt-layout-row.dt-layout-table > .dt-layout-cell'); return document.activeElement === r; });
			await page.keyboard.press('PageDown');
			await page.waitForTimeout(150);
			const scrolled = await page.evaluate(function () { return document.querySelector('#a').closest('.dt-layout-row.dt-layout-table > .dt-layout-cell').scrollTop > 0; });
			await page.keyboard.press('Tab');
			const left = await page.evaluate(function () { return document.activeElement !== document.querySelector('#a').closest('.dt-layout-row.dt-layout-table > .dt-layout-cell'); });
			return { focused: focused, scrolled: scrolled, left: left };
		})();

		// B9 - print emulation: not sticky, no height bound.
		await page.emulateMedia({ media: 'print' });
		report.print = await page.evaluate(function () {
			const t = document.querySelector('#a');
			const region = t.closest('.dt-layout-row.dt-layout-table > .dt-layout-cell');
			return { thPosition: getComputedStyle(t.querySelector('thead th')).position, maxHeight: getComputedStyle(region).maxHeight };
		});
		await page.emulateMedia({ media: 'screen' });

		// B10 - forced colors: the header uses Canvas and keeps a bottom border.
		await page.emulateMedia({ forcedColors: 'active' });
		report.forced = await page.evaluate(function () {
			const th = document.querySelector('#a thead th');
			const cs = getComputedStyle(th);
			return { bg: cs.backgroundColor, borderBottomWidth: cs.borderBottomWidth, boxShadow: cs.boxShadow };
		});
		await page.emulateMedia({ forcedColors: 'none' });

		// B7 - a narrow viewport keeps the header aligned with the body while scrolled sideways.
		await page.setViewportSize({ width: 320, height: 600 });
		report.narrow = await page.evaluate(async function () {
			const t = document.querySelector('#a');
			const region = t.closest('.dt-layout-row.dt-layout-table > .dt-layout-cell');
			region.scrollLeft = 40; region.scrollTop = 200;
			await new Promise(r => setTimeout(r, 100));
			const th = t.querySelector('thead th');
			const td = t.querySelector('tbody tr td');
			return { headerPinned: Math.abs(th.getBoundingClientRect().top - region.getBoundingClientRect().top) <= 1,
				columnAligned: Math.abs(th.getBoundingClientRect().left - td.getBoundingClientRect().left) <= 1 };
		});
		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => { process.stderr.write(String(error?.stack || error) + '\n'); process.exit(1); });
