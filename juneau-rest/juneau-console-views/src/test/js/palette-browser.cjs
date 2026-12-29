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
 * palette-browser.cjs - real-browser prober for the JuneauViews command palette: dialog and combobox semantics,
 * keyboard model, debounce and abort of the records fetch, stale-response discard, failure and empty states, the
 * recents store, the live region and the two global shortcuts.
 *
 * Never runs in a default build.  It is driven by Palette_BrowserTest, which itself only runs under
 * `mvn -Pjs-tests`.
 *
 *   Usage:  node palette-browser.cjs <page.html>
 *
 * The fetch and the navigation are swapped for controllable fakes through JuneauViews.init, so there is no server.
 * Prints ONE JSON object to stdout.  This script only OBSERVES; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

const PROBE = async function () {
	const NS = window.JuneauViews;
	const I = NS?.init;
	const out = { hasInit: !!I, hasPalette: !!NS?.palette };
	if (!I || !NS.palette) return out;

	const wait = ms => new Promise(r => setTimeout(r, ms));
	const fetches = [];
	I.setPaletteFetch((url, signal) => new Promise((resolve, reject) => {
		const f = { url: url, signal: signal, resolve: resolve, reject: reject, aborted: false };
		if (signal) signal.addEventListener('abort', () => { f.aborted = true; reject(Object.assign(new Error('aborted'), { name: 'AbortError' })); });
		fetches.push(f);
	}));
	const navigated = [];
	I.setPaletteNavigate(h => navigated.push(h));

	const isMac = /Mac/i.test(navigator.platform);
	const key = (target, k, o) => {
		const e = new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true, ...o });
		target.dispatchEvent(e);
		return e.defaultPrevented;
	};
	const modK = () => key(document.activeElement || document.body, 'k', isMac ? { metaKey: true } : { ctrlKey: true });
	const type = (input, v) => { input.value = v; input.dispatchEvent(new Event('input', { bubbles: true })); };
	const dlg = () => document.querySelector('.juneau-palette');
	const input = () => document.querySelector('.juneau-palette-input');
	const opts = () => Array.from(document.querySelectorAll('.juneau-palette [role=option]'));
	const titles = () => opts().map(o => o.querySelector('.juneau-palette-title').textContent);
	const groups = () => Array.from(document.querySelectorAll('.juneau-palette [role=group]')).map(g => document.getElementById(g.getAttribute('aria-labelledby'))?.textContent);
	const activeIdx = () => opts().findIndex(o => o.getAttribute('aria-selected') === 'true');
	const selectedCount = () => opts().filter(o => o.getAttribute('aria-selected') === 'true').length;
	const notes = () => Array.from(document.querySelectorAll('.juneau-palette-note')).map(n => n.textContent);
	const rendered = el => {
		if (!el) return false;
		const r = el.getBoundingClientRect();
		return r.width > 0 && r.height > 0;
	};
	const trigger = document.getElementById('trigger');

	// ---- open: semantics ----
	trigger.focus();
	out.openReturn = NS.palette.open({ returnFocusTo: trigger });
	out.openAgain = NS.palette.open();
	out.clearWhenEmpty = !!document.querySelector('.juneau-palette-clear');
	{
		const d = dlg(), inp = input();
		out.dialog = {
			rendered: rendered(d), role: d.getAttribute('role'), modal: d.getAttribute('aria-modal'),
			name: document.getElementById(d.getAttribute('aria-labelledby'))?.textContent,
			comboRole: inp.getAttribute('role'), expanded: inp.getAttribute('aria-expanded'), autocomplete: inp.getAttribute('aria-autocomplete'),
			controlsRole: document.getElementById(inp.getAttribute('aria-controls'))?.getAttribute('role'),
			inputName: document.getElementById(inp.getAttribute('aria-labelledby'))?.textContent,
			focusIsInput: document.activeElement === inp,
			liveRole: d.querySelector('[role=status]')?.getAttribute('aria-live'),
			kbdDir: Array.from(d.querySelectorAll('kbd')).map(k => k.getAttribute('dir')),
			backdropCount: document.querySelectorAll('.juneau-palette-backdrop').length
		};
		const ids = opts().map(o => o.id);
		out.empty = {
			groups: groups(), titles: titles(), uniqueIds: new Set(ids).size === ids.length && ids.every(Boolean),
			selected: selectedCount(), active: activeIdx(),
			activeDescendant: inp.getAttribute('aria-activedescendant') === opts()[0]?.id,
			noFetch: fetches.length === 0
		};
		const a = opts()[0];
		const cs = getComputedStyle(a);
		out.activeStyle = { outlineStyle: cs.outlineStyle, outlineWidth: cs.outlineWidth };
	}

	// ---- keyboard model ----
	{
		const inp = input();
		const n = opts().length;
		key(inp, 'ArrowDown'); const down1 = activeIdx();
		key(inp, 'ArrowUp'); key(inp, 'ArrowUp'); const wrapUp = activeIdx();
		key(inp, 'ArrowDown'); const wrapDown = activeIdx();
		key(inp, 'End'); const end = activeIdx();
		key(inp, 'Home'); const home = activeIdx();
		out.keys = { n: n, down1: down1, wrapUp: wrapUp, wrapDown: wrapDown, end: end, home: home, selected: selectedCount() };
		opts()[1].dispatchEvent(new MouseEvent('mousemove', { bubbles: true }));
		out.hover = { active: activeIdx(), navigated: navigated.length, stillOpen: !!dlg() };
		const tabPrevented = key(inp, 'Tab');
		out.tabTrapped = { prevented: tabPrevented, focusStays: !!dlg()?.contains(document.activeElement) };
	}

	// ---- typing: debounce, one fetch, grouped results, announce ----
	{
		const inp = input();
		type(inp, 'a');
		await wait(300);
		const belowMin = fetches.length;
		type(inp, 'ac');
		type(inp, 'acm');
		await wait(120);
		const beforeDebounce = fetches.length;
		await wait(200);
		const f = fetches[0];
		out.debounce = { belowMin: belowMin, beforeDebounce: beforeDebounce, afterDebounce: fetches.length, url: f?.url };
		await wait(350);
		out.searching = notes();
		f.resolve({ groups: [
			{ id: 'accounts', label: 'Accounts', hits: [{ id: '1', title: 'Acme Corp', subtitle: 'Berlin', href: '/accounts/1' }, { id: '2', title: 'Acme West', href: '/accounts/2' }], more: true },
			{ id: 'deals', label: 'Deals', hits: [{ id: '9', title: 'Acme renewal', subtitle: 'Open', href: '/deals/9' }] }] });
		await wait(30);
		out.results = { groups: groups(), titles: titles(), notes: notes(), active: activeIdx(), clearVisible: !!document.querySelector('.juneau-palette-clear') };
		await wait(500);
		out.live = document.querySelector('.juneau-palette [role=status]').textContent;
	}

	// ---- stale response discarded; the older request is aborted ----
	{
		const inp = input();
		fetches.length = 0;
		type(inp, 'ab'); await wait(260);
		type(inp, 'abc'); await wait(260);
		const [first, second] = fetches;
		second.resolve({ groups: [{ id: 'accounts', label: 'Accounts', hits: [{ id: '5', title: 'abc new', href: '/accounts/5' }] }] });
		await wait(30);
		first.resolve({ groups: [{ id: 'accounts', label: 'Accounts', hits: [{ id: '4', title: 'ab stale', href: '/accounts/4' }] }] });
		await wait(30);
		out.stale = { count: fetches.length, firstAborted: first.aborted, titles: titles() };
	}

	// ---- failure and empty states ----
	{
		const inp = input();
		fetches.length = 0;
		type(inp, 'zzfail'); await wait(260);
		fetches[0].reject(new Error('boom')); await wait(30);
		out.failure = { notes: notes(), titles: titles() };
		fetches.length = 0;
		type(inp, 'zzempty'); await wait(260);
		fetches[0].resolve({ groups: [] }); await wait(30);
		out.noResults = { notes: notes(), titles: titles(), activeDescendant: inp.hasAttribute('aria-activedescendant') };
		await wait(500);
		out.noResultsLive = document.querySelector('.juneau-palette [role=status]').textContent;
	}

	// ---- clear ----
	document.querySelector('.juneau-palette-clear').click();
	await wait(10);
	out.cleared = { value: input().value, groups: groups(), focusIsInput: document.activeElement === input() };

	// ---- local Go to + Actions, Enter runs and closes, records are remembered ----
	{
		const inp = input();
		type(inp, 'deal'); await wait(10);
		out.local = { groups: groups(), titles: titles() };
		const i = titles().indexOf('Deals');
		for (let k = 0; k < i; k++) key(inp, 'ArrowDown');
		key(inp, 'Enter');
		out.enter = { navigated: navigated.slice(), closed: !dlg(), backdrops: document.querySelectorAll('.juneau-palette-backdrop').length, focusBack: document.activeElement === trigger };
	}

	// ---- action row runs the ribbon button ----
	{
		NS.palette.open({ returnFocusTo: trigger });
		const inp = input();
		type(inp, 'refresh'); await wait(10);
		const rows = opts();
		out.action = { groups: groups(), titles: titles() };
		rows[0].click();
		out.action.clicked = window.__refreshClicks;
		out.action.closed = !dlg();
	}

	// ---- recents appear on an empty query ----
	NS.palette.open({ returnFocusTo: trigger });
	out.recent = { groups: groups(), titles: titles(), stored: !!sessionStorage.getItem(I.paletteRecentKey) };
	key(input(), 'Escape');
	out.escape = { closed: !dlg(), focusBack: document.activeElement === trigger };

	// ---- registered command + when gate at open ----
	{
		let allow = false;
		NS.palette.registerCommand({ id: 'x.cmd', title: 'Run custom thing', when: () => allow, run: () => { window.__custom = (window.__custom || 0) + 1; } });
		NS.palette.open({ returnFocusTo: trigger });
		type(input(), 'custom'); await wait(10);
		const hidden = titles();
		NS.palette.close();
		allow = true;
		NS.palette.open({ returnFocusTo: trigger });
		type(input(), 'custom'); await wait(10);
		const shown = titles();
		key(input(), 'Enter');
		out.command = { hidden: hidden, shown: shown, ran: window.__custom || 0 };
	}

	// ---- global shortcuts: toggle with mod+k, '/' opens unless typing, light dismiss ----
	{
		trigger.focus();
		const p1 = modK();
		const opened = !!dlg();
		const p2 = modK();
		const closed = !dlg();
		out.modK = { prevented: p1 && p2, opened: opened, toggledClosed: closed };
		const field = document.getElementById('field');
		field.focus();
		key(field, '/');
		const slashInField = !!dlg();
		trigger.focus();
		const slashPrevented = key(trigger, '/');
		const slashOpens = !!dlg();
		out.slash = { slashInField: slashInField, prevented: slashPrevented, opens: slashOpens };
		const bd = document.querySelector('.juneau-palette-backdrop');
		bd.click();
		await wait(20);
		out.lightDismiss = { closed: !dlg() };
	}

	// ---- an unsafe href from the server never reaches navigation ----
	NS.palette.open({ returnFocusTo: trigger });
	fetches.length = 0; navigated.length = 0;
	type(input(), 'unsafe'); await wait(260);
	fetches[0].resolve({ groups: [{ id: 'accounts', label: 'Accounts', hits: [{ id: '1', title: 'bad', href: 'javascript:alert(1)' }, { id: '2', title: 'ok', href: '/accounts/2' }] }] });
	await wait(30);
	out.unsafe = { titles: titles() };
	NS.palette.close();

	return out;
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) {
		process.stderr.write('usage: node palette-browser.cjs <page.html>\n');
		process.exit(2);
	}
	if (!fs.existsSync(fixture))
		throw new Error('fixture not found: ' + fixture);

	const browser = await chromium.launch();
	try {
		const page = await browser.newPage();
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto('file://' + path.resolve(fixture));
		await page.evaluate(() => new Promise(requestAnimationFrame));
		const report = await page.evaluate(PROBE);
		report.jsFailures = failures.slice();
		process.stdout.write(JSON.stringify(report, null, 2) + '\n');
	} finally {
		await browser.close();
	}
})().catch(error => {
	process.stderr.write(String(error?.stack || error) + '\n');
	process.exit(1);
});
