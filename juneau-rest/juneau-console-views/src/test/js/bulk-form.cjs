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
 * bulk-form.cjs - real-browser prober for the form of an aggregate-mode bulk action in juneau-views.js: the form is
 * fetched once for the whole selection and painted in the bulk confirm dialog (the pipeline's built-in modal and the
 * fallback modal alike), its values travel as `fields` beside `ids` and `idempotencyKey`, and the ids are read from the
 * live selection when the dialog is confirmed.
 *
 * Never runs in a default build.  Driven by BulkForm_BrowserTest, which itself only runs under `mvn -Pjs-tests`.
 *
 *   Usage:  node bulk-form.cjs <page.html>
 *
 * Mirrors row-selection-bulk.cjs: it drives the exposed bulk helpers against a fabricated DOM plus a stubbed fetch, in
 * headless Chromium.  Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');

/* Runs inside the page. */
const PROBE = async function () {
	const NS = window.JuneauViews;
	const init = NS?.init;
	const out = { hasInit: !!init };
	if (!init) return out;

	const tick = () => new Promise(r => setTimeout(r, 0)); // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
	const flush = async function () { for (let i = 0; i < 12; i++) await tick(); };
	const clearOverlays = function () { // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
		document.querySelectorAll('.juneau-view-bulk-toast, .juneau-view-confirm-modal, .juneau-view-announcer')
			.forEach(function (n) { n.remove(); });
	};

	const FORM_URL = '/x/move-form';
	const FORM = { contractVersion: '3', form: { contractVersion: '3', fields: [
		{ name: 'owner', label: 'Owner', type: 'select', value: 'rep01',
			options: [{ value: 'rep01', label: 'Rep 01' }, { value: 'rep02', label: 'Rep 02' }] }
	] } };
	const action = { id: 'move', label: 'Move', method: 'POST', endpoint: '/x/move', form: FORM_URL, bulkMode: 'aggregate' };

	function makeTable(ids) {
		const table = document.createElement('table');
		table.dataset.juneauView = 'v';
		table.dataset.juneauCsrf = 'tok-xyz';
		table.setAttribute(init.SELECT_ATTR, '1');
		table.setAttribute(init.ROW_ID_FIELD_ATTR, 'id');
		table.setAttribute(init.BULK_ATTR, '1');
		const tbody = document.createElement('tbody');
		const trs = {};
		ids.forEach(function (id) {
			const tr = document.createElement('tr');
			tr.setAttribute(init.ROW_ID_ATTR, id);
			const td = document.createElement('td');
			td.innerHTML = init.selectionCellMarkup(false);
			tr.appendChild(td);
			tbody.appendChild(tr);
			trs[id] = tr;
		});
		table.appendChild(tbody);
		document.body.appendChild(table);
		return { table: table, trs: trs };
	}

	function fixture(n) {
		const ids = Array.from({ length: n }, function (_, i) { return String(i + 1); });
		const dom = makeTable(ids);
		const selectionState = { selected: new Set(ids), rowIdField: 'id', scope: 'persistent',
			labelField: 'name', snapshots: {}, selectableWhen: null };
		ids.forEach(function (id) {
			selectionState.snapshots[id] = { id: id, name: 'Deal ' + id };
			dom.trs[id].querySelector('.juneau-view-select-checkbox').checked = true;
		});
		const ctx = { selectionState: selectionState, bulkToolbar: null,
			dataTable: { ajax: { reload: function () { /* no-op */ } }, on: function () { /* no draw events in this fixture */ } } };
		init.initSelection(dom.table, ctx);
		return { dom: dom, ids: ids, selectionState: selectionState, ctx: ctx };
	}

	/** Deselects a row the way a live-row removal does: unchecks its box and fires the change the selection listens to. */
	function deselect(f, id) { // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
		const cb = f.dom.trs[id].querySelector('.juneau-view-select-checkbox');
		cb.checked = false;
		cb.dispatchEvent(new Event('change', { bubbles: true }));
	}

	async function withFetch(handler, fn) {
		const realFetch = window.fetch;
		const calls = [];
		window.fetch = function (url, opts) {
			const body = opts?.body ? JSON.parse(opts.body) : null;
			const href = typeof url === 'string' ? url : url.href;
			calls.push({ url: href, method: opts?.method || 'GET', body: body });
			return Promise.resolve(handler(href, body)).then(function (r) {
				return {
					ok: r.status >= 200 && r.status < 300, status: r.status,
					headers: { get: function () { return null; } },
					text: function () { return Promise.resolve(typeof r.body === 'string' ? r.body : JSON.stringify(r.body ?? '')); }
				};
			});
		};
		try { await fn(calls); } finally { window.fetch = realFetch; }
		return calls;
	}

	function serve(url) {
		if (url === FORM_URL) return { status: 200, body: FORM };
		return { status: 200, body: { contractVersion: '1', succeeded: ['1', '2', '3'], notFound: [], failed: [] } };
	}

	const modalEl = () => document.querySelector('.juneau-view-confirm-modal'); // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
	const ownerSelect = () => modalEl()?.querySelector('select[data-juneau-form-field]'); // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
	const posts = function (calls) { return calls.filter(function (c) { return c.method === 'POST'; }); }; // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser
	const sorted = function (a) { return a ? a.slice().sort((x, y) => x.localeCompare(y)) : null; }; // NOSONAR javascript:S7721 -- must stay nested: page.evaluate(PROBE) serializes only PROBE's own source into the browser

	// ---- b01) the form is fetched once (no row substitution) and shown in the confirm dialog ----
	{
		clearOverlays();
		const f = fixture(3);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			const sel = ownerSelect();
			out.formShown = {
				modalOpen: !!modalEl(),
				hasOwnerSelect: !!sel,
				optionCount: sel ? sel.options.length : 0,
				formAboveList: !!modalEl()?.querySelector('.juneau-view-bulk-form')
					&& !!(modalEl().querySelector('.juneau-view-bulk-form').compareDocumentPosition(modalEl().querySelector('.juneau-view-confirm-list')) & Node.DOCUMENT_POSITION_FOLLOWING)
			};
			modalEl()?.querySelector('.juneau-view-dialog-cancel')?.click();
			await flush();
		});
		out.formShown.formFetches = calls.filter(function (c) { return c.url === FORM_URL; }).length;
		out.formShown.postsBeforeConfirm = posts(calls).length;
		out.formShown.modalGoneAfterCancel = !modalEl();
	}

	// ---- b02) the values are posted with the ids ----
	{
		clearOverlays();
		const f = fixture(3);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			const sel = ownerSelect();
			sel.value = 'rep02';
			modalEl().querySelector('.juneau-view-dialog-confirm').click();
			await flush();
		});
		const p = posts(calls);
		out.valuesPosted = { postCount: p.length, ids: sorted(p[0]?.body?.ids), fields: p[0]?.body?.fields ?? null,
			hasIdempotencyKey: !!p[0]?.body?.idempotencyKey, url: p[0]?.url ?? null };
	}

	// ---- b03) the selection empties while the dialog is open: nothing is sent and the dialog closes ----
	{
		clearOverlays();
		const f = fixture(2);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			f.ids.forEach(function (id) { deselect(f, id); });
			modalEl().querySelector('.juneau-view-dialog-confirm').click();
			await flush();
		});
		out.selectionEmptied = { postCount: posts(calls).length, modalGone: !modalEl(),
			toastShown: !!document.querySelector('.juneau-view-bulk-toast') };
	}

	// ---- b04) the form fetch fails: the localized message shows ----
	{
		clearOverlays();
		const errors = [];
		const realErr = console.error;
		console.error = function (m) { errors.push(String(m)); };
		try {
			const f = fixture(2);
			const calls = await withFetch(function () { return { status: 500, body: 'boom' }; }, async function () {
				init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
				await flush();
			});
			out.formFetchFailed = { modalOpen: !!modalEl(), postCount: posts(calls).length,
				toastText: document.querySelector('.juneau-view-bulk-toast span')?.textContent ?? null,
				toastRole: document.querySelector('.juneau-view-bulk-toast')?.getAttribute('role') ?? null,
				consoleErrorText: errors.at(-1) ?? null };
		} finally { console.error = realErr; }
	}

	// ---- b05) the fallback modal (no JuneauViews.dialogs) carries the form too ----
	{
		clearOverlays();
		const f = fixture(3);
		const realDialogs = NS.dialogs;
		let removed = false;
		try { removed = delete NS.dialogs; } catch (e) { removed = false; } // NOSONAR javascript:S2486 -- a frozen namespace is reported through `dialogsRemoved`
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			const sel = ownerSelect();
			out.fallbackForm = { dialogsRemoved: removed && !NS.dialogs, hasOwnerSelect: !!sel };
			if (sel) sel.value = 'rep02';
			modalEl()?.querySelector('.juneau-view-dialog-confirm')?.click();
			await flush();
		});
		if (removed) NS.dialogs = realDialogs;
		out.fallbackForm.fields = posts(calls)[0]?.body?.fields ?? null;
		out.fallbackForm.ids = sorted(posts(calls)[0]?.body?.ids);
	}

	// ---- b06) a row is deselected while the dialog is open: only the two still selected are sent ----
	{
		clearOverlays();
		const f = fixture(3);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			deselect(f, '2');
			modalEl().querySelector('.juneau-view-dialog-confirm').click();
			await flush();
		});
		out.selectionChanged = { ids: sorted(posts(calls)[0]?.body?.ids), postCount: posts(calls).length };
	}

	// ---- b07) a required field left empty: submit is blocked, nothing is posted and the dialog stays open ----
	{
		clearOverlays();
		const f = fixture(2);
		const requiredForm = { contractVersion: '3', form: { contractVersion: '3', fields: [
			{ name: 'note', label: 'Note', type: 'text', required: true, value: '' }
		] } };
		const calls = await withFetch(function (url) { return url === FORM_URL ? { status: 200, body: requiredForm } : serve(url); }, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
			modalEl().querySelector('.juneau-view-dialog-confirm').click();
			await flush();
		});
		out.invalidForm = { postCount: posts(calls).length, modalOpen: !!modalEl() };
	}

	// ---- b08) a per-row action with a form ignores the form ----
	{
		clearOverlays();
		const f = fixture(2);
		const perRow = { id: 'move', label: 'Move', method: 'POST', endpoint: '/x/move', form: FORM_URL, bulkMode: 'per_row', confirm: false };
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(perRow, f.dom.table, f.ctx, f.selectionState);
			await flush();
		});
		out.perRowForm = { formFetches: calls.filter(function (c) { return c.url === FORM_URL; }).length, formShown: !!modalEl()?.querySelector('.juneau-view-bulk-form') };
	}

	// ---- b09) a custom confirm renderer is bypassed when the action has a form ----
	{
		clearOverlays();
		const f = fixture(2);
		let customCalls = 0;
		NS.rowActions.registerConfirmRenderer('probe-custom', function () { customCalls++; return Promise.resolve(true); });
		const custom = { ...action, confirmRenderer: 'probe-custom' };
		await withFetch(serve, async function () {
			init.confirmBulkAction(custom, f.dom.table, f.ctx, f.selectionState);
			await flush();
		});
		out.customRenderer = { customCalls: customCalls, hasOwnerSelect: !!ownerSelect() };
	}

	// ---- b10) a second click while the form fetch is in flight opens only one dialog ----
	{
		clearOverlays();
		const f = fixture(2);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			await flush();
		});
		out.doubleClick = { formFetches: calls.filter(function (c) { return c.url === FORM_URL; }).length,
			dialogCount: document.querySelectorAll('.juneau-view-confirm-modal').length };
	}

	// ---- b11) the selection empties while the form is loading: no dialog opens ----
	{
		clearOverlays();
		const f = fixture(2);
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(action, f.dom.table, f.ctx, f.selectionState);
			f.ids.forEach(function (id) { deselect(f, id); });
			await flush();
		});
		out.emptiedDuringFetch = { modalOpen: !!modalEl(), postCount: posts(calls).length };
	}

	// ---- c01) an action with no form still posts exactly {ids, idempotencyKey} ----
	{
		clearOverlays();
		const f = fixture(2);
		const plain = { id: 'abort', label: 'Abort', method: 'POST', endpoint: '/x/abort', bulkMode: 'aggregate' };
		const calls = await withFetch(serve, async function () {
			init.confirmBulkAction(plain, f.dom.table, f.ctx, f.selectionState);
			await flush();
			modalEl().querySelector('.juneau-view-dialog-confirm').click();
			await flush();
		});
		out.noForm = { keys: Object.keys(posts(calls)[0]?.body ?? {}).sort((a, b) => a.localeCompare(b)), fetchCount: calls.length };
	}

	return out;
};

(async () => {
	const [fixture] = process.argv.slice(2);
	if (!fixture) {
		process.stderr.write('usage: node bulk-form.cjs <page.html>\n');
		process.exit(2);
	}
	if (!fs.existsSync(fixture))
		throw new Error('fixture not found: ' + fixture);

	const url = 'file://' + path.resolve(fixture);
	const browser = await chromium.launch();
	try {
		const page = await browser.newPage();
		const failures = [];
		page.on('pageerror', e => failures.push(String(e)));
		page.on('console', m => { if (m.type() === 'error') failures.push(m.text()); });
		await page.goto(url);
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
