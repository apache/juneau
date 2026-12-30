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
 * form-lookup.cjs - always-on Node harness for the `lookup` FormDef input: the ARIA combobox paint, the 200 ms
 * debounce, cancellation of a stale search, the keyboard model, the hidden value (cleared by editing after a pick),
 * required validation against the hidden value, hostile-label escaping, and the failure / empty / unsafe-URL states.
 *
 *   Usage:  node form-lookup.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews, jsonResponse } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node form-lookup.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

// A manual clock, so the debounce is asserted exactly rather than slept through.
const clock = { now: 0, seq: 0, pending: [] };
const timers = {
	setTimeout: function (fn, ms) { const id = ++clock.seq; clock.pending.push({ id: id, at: clock.now + (ms || 0), fn: fn }); return id; },
	clearTimeout: function (id) { clock.pending = clock.pending.filter(function (t) { return t.id !== id; }); }
};
function tick(ms) {
	clock.now += ms;
	const due = clock.pending.filter(function (t) { return t.at <= clock.now; });
	clock.pending = clock.pending.filter(function (t) { return t.at > clock.now; });
	due.forEach(function (t) { t.fn(); });
}
const flush = function () { return new Promise(function (r) { setImmediate(r); }); };

const env0 = makeEnv();
env0.timers = timers;
const calls = [];
env0.setFetch(function (url) {
	const call = { url: String(url), resolve: null, reject: null };
	call.promise = new Promise(function (res, rej) { call.resolve = res; call.reject = rej; });
	calls.push(call);
	return call.promise;
});
const { env, I } = loadViews(rendersJsPath, viewsJsPath, env0);
const out = { hasInit: !!(I && typeof I.appendDialogForm === 'function' && typeof I.validateDialogForm === 'function') };
if (!out.hasInit) { process.stdout.write(JSON.stringify(out)); process.exit(0); }

const table = env.el('table');
const tr = env.el('tr');
const ctx = { viewDef: { rowActions: [] } };
let seq = 0;

function paint(field) {
	const dialog = env.el('div');
	I.appendDialogForm(dialog, { fields: [Object.assign({ name: 'accountId', type: 'lookup', label: 'Account', lookupUrl: '/console/accounts/lookup' }, field || {})] }, table, tr, ctx, ++seq);
	return {
		dialog: dialog,
		text: dialog.querySelector('.juneau-view-lookup-input'),
		hidden: dialog.querySelector('[data-juneau-form-field="accountId"]'),
		list: dialog.querySelector('.juneau-view-lookup-list'),
		status: dialog.querySelector('.juneau-view-lookup-status'),
		clear: dialog.querySelector('.juneau-view-lookup-clear')
	};
}
function type(c, value) { c.text.value = value; c.text.dispatch('input', { type: 'input' }); }
function key(c, k) {
	const ev = { type: 'keydown', key: k, prevented: false, stopped: false, preventDefault: function () { this.prevented = true; }, stopPropagation: function () { this.stopped = true; } };
	c.text.dispatch('keydown', ev);
	return ev;
}
function options(c) { return c.list.querySelectorAll('.juneau-view-lookup-option'); }
async function search(c, text, hits) {
	type(c, text);
	tick(200);
	const call = calls.at(-1);
	call.resolve(jsonResponse(hits));
	await flush();
	return call;
}
const HITS = [{ value: '1', label: 'Acme Pet Supply', detail: 'Retail, Austin' }, { value: '2', label: 'Acme Feed' }, { value: '3', label: 'Acme Toys' }];

(async function () {
	// --- paint: ARIA combobox + hidden value, label bound to the visible input ------------------------------
	let c = paint({ required: true });
	out.paint_hiddenIsFormField = c.hidden?.dataset?.juneauFormField === 'accountId';
	out.paint_role = c.text.getAttribute('role');
	out.paint_expandedFalse = c.text.getAttribute('aria-expanded') === 'false';
	out.paint_controls = c.text.getAttribute('aria-controls') === c.list.id;
	out.paint_autocomplete = c.text.getAttribute('aria-autocomplete');
	out.paint_listRole = c.list.getAttribute('role');
	out.paint_labelForText = c.dialog.querySelector('label').getAttribute('for') === c.text.id;
	out.paint_requiredOnHidden = c.hidden.getAttribute('aria-required') === 'true';
	out.paint_placeholder = c.text.placeholder;
	out.paint_listHidden = c.list.hidden === true;

	// --- prefill: value + valueLabel -----------------------------------------------------------------------
	c = paint({ value: '42', valueLabel: 'Acme Pet Supply' });
	out.prefill_hidden = c.hidden.value;
	out.prefill_text = c.text.value;
	out.prefill_clearShown = c.clear.hidden === false;
	c = paint({ value: '42' });
	out.prefill_noLabelShowsValue = c.text.value;

	// --- debounce: three keystrokes, one request, only after 200 ms of quiet --------------------------------
	c = paint();
	calls.length = 0;
	type(c, 'a'); tick(100); type(c, 'ac'); tick(100); type(c, 'acm');
	tick(199);
	out.debounce_noneBefore200 = calls.length === 0;
	tick(1);
	out.debounce_oneRequest = calls.length === 1;
	out.debounce_url = calls[0]?.url;
	calls[0].resolve(jsonResponse(HITS));
	await flush();

	// --- results painted with textContent; options + detail --------------------------------------------------
	out.results_count = options(c).length;
	out.results_firstLabel = options(c)[0].querySelector('.juneau-view-lookup-label').textContent;
	out.results_firstDetail = options(c)[0].querySelector('.juneau-view-lookup-detail').textContent;
	out.results_secondNoDetail = options(c)[1].querySelector('.juneau-view-lookup-detail') == null;
	out.results_optionRole = options(c)[0].getAttribute('role');
	out.results_listShown = c.list.hidden === false && c.text.getAttribute('aria-expanded') === 'true';

	// --- keyboard: arrows move, Enter picks, Esc closes (and keeps the dialog open) ---------------------------
	const down1 = key(c, 'ArrowDown');
	out.kb_down1Prevented = down1.prevented;
	out.kb_active0 = options(c)[0].getAttribute('aria-selected') === 'true' && c.text.getAttribute('aria-activedescendant') === options(c)[0].id;
	key(c, 'ArrowDown');
	out.kb_active1 = options(c)[1].getAttribute('aria-selected') === 'true' && options(c)[0].getAttribute('aria-selected') === 'false';
	key(c, 'ArrowUp');
	out.kb_backTo0 = options(c)[0].getAttribute('aria-selected') === 'true';
	key(c, 'ArrowDown'); key(c, 'ArrowDown'); key(c, 'ArrowDown');
	out.kb_clampedAtEnd = options(c)[2].getAttribute('aria-selected') === 'true';
	const esc = key(c, 'Escape');
	out.kb_escClosesList = c.list.hidden === true && c.text.getAttribute('aria-expanded') === 'false';
	out.kb_escStopsPropagation = esc.stopped === true && esc.prevented === true;
	const escAgain = key(c, 'Escape');
	out.kb_escWhenClosedPassesThrough = escAgain.stopped === false && escAgain.prevented === false;
	key(c, 'ArrowDown');
	out.kb_reopens = c.list.hidden === false;
	key(c, 'ArrowDown');
	const enter = key(c, 'Enter');
	out.kb_enterPrevented = enter.prevented;
	out.pick_hidden = c.hidden.value;
	out.pick_text = c.text.value;
	out.pick_closed = c.list.hidden === true;
	out.pick_clearShown = c.clear.hidden === false;
	out.pick_collected = I.collectDialogFormFields(c.dialog, false).accountId;

	// --- editing after a pick clears the hidden value ----------------------------------------------------------
	type(c, 'Acme Feedx');
	out.edit_clearsHidden = c.hidden.value === '' && I.collectDialogFormFields(c.dialog, false).accountId === '';
	out.edit_clearHidden = c.clear.hidden === true;
	tick(200);
	calls.at(-1).resolve(jsonResponse([]));
	await flush();

	// --- Tab leaves with no change -------------------------------------------------------------------------------
	c = paint();
	await search(c, 'acm', HITS);
	key(c, 'ArrowDown'); key(c, 'Enter');
	const before = c.hidden.value;
	key(c, 'Tab');
	out.tab_noChange = c.hidden.value === before && before === '1';

	// --- Enter with no active row does nothing -------------------------------------------------------------------
	c = paint();
	await search(c, 'acm', HITS);
	const enterNone = key(c, 'Enter');
	out.enter_noActive = c.hidden.value === '' && enterNone.prevented === false;

	// --- a stale response is ignored (newer request supersedes) --------------------------------------------------
	c = paint();
	calls.length = 0;
	type(c, 'ab'); tick(200);
	type(c, 'abc'); tick(200);
	out.stale_twoRequests = calls.length === 2;
	calls[1].resolve(jsonResponse([{ value: '9', label: 'Fresh' }]));
	await flush();
	calls[0].resolve(jsonResponse([{ value: '8', label: 'Stale' }]));
	await flush();
	out.stale_onlyFresh = options(c).length === 1 && options(c)[0].querySelector('.juneau-view-lookup-label').textContent === 'Fresh';

	// --- a response arriving after a pick/clear is ignored ---------------------------------------------------------
	c = paint();
	calls.length = 0;
	type(c, 'ab'); tick(200);
	c.clear.dispatch('click', { type: 'click' });
	calls[0].resolve(jsonResponse([{ value: '8', label: 'Late' }]));
	await flush();
	out.late_ignored = options(c).length === 0 && c.list.hidden === true;

	// --- clearing the text cancels the pending search and closes -----------------------------------------------------
	c = paint();
	calls.length = 0;
	type(c, 'ab'); type(c, '');
	tick(500);
	out.empty_noRequest = calls.length === 0;

	// --- hostile labels stay text -------------------------------------------------------------------------------------
	c = paint();
	await search(c, 'x', [{ value: '1', label: '<img src=x onerror=alert(1)>', detail: '<b>d</b>' }]);
	const lab = options(c)[0].querySelector('.juneau-view-lookup-label');
	out.hostile_labelText = lab.textContent;
	out.hostile_noElementChildren = options(c)[0].querySelectorAll('img').length === 0 && options(c)[0].querySelectorAll('b').length === 0;

	// --- hits without a value or label are dropped ---------------------------------------------------------------------
	c = paint();
	await search(c, 'x', [{ label: 'no value' }, { value: '5' }, { value: '6', label: 'ok' }]);
	out.malformed_dropped = options(c).length === 1;

	// --- failed fetch: message, typed text kept ---------------------------------------------------------------------------
	c = paint();
	type(c, 'zzz'); tick(200);
	calls.at(-1).reject(new Error('boom'));
	await flush();
	out.fail_status = c.status.textContent;
	out.fail_statusShown = c.status.hidden === false;
	out.fail_textKept = c.text.value === 'zzz';
	out.fail_listClosed = c.list.hidden === true;

	// --- HTTP error and non-array body are failures too -------------------------------------------------------------------
	c = paint();
	type(c, 'q'); tick(200);
	calls.at(-1).resolve(jsonResponse('nope', { status: 500 }));
	await flush();
	out.http500_status = c.status.textContent;
	c = paint();
	type(c, 'q'); tick(200);
	calls.at(-1).resolve(jsonResponse({ not: 'array' }));
	await flush();
	out.badShape_status = c.status.textContent;

	// --- empty result -----------------------------------------------------------------------------------------------------------
	c = paint();
	await search(c, 'nomatch', []);
	out.empty_status = c.status.textContent;
	out.empty_listClosed = c.list.hidden === true;

	// --- searching state -----------------------------------------------------------------------------------------------------------
	c = paint();
	type(c, 'ab'); tick(200);
	out.searching_status = c.status.textContent;
	calls.at(-1).resolve(jsonResponse(HITS));
	await flush();
	out.searching_cleared = c.status.hidden === true;

	// --- an unsafe lookupUrl never reaches fetch -------------------------------------------------------------------------------------
	for (const bad of ['http://evil.example/x', '//evil.example/x', '/a/../b', 'javascript:alert(1)']) {
		c = paint({ lookupUrl: bad });
		const n = calls.length;
		type(c, 'ab'); tick(200);
		out['unsafe_' + bad.replaceAll(/\W+/g, '_')] = calls.length === n && c.status.textContent.length > 0;
	}
	// a URL that already carries a query keeps it
	c = paint({ lookupUrl: '/l?kind=a' });
	type(c, 'x y'); tick(200);
	out.url_existingQuery = calls.at(-1).url;
	calls.at(-1).resolve(jsonResponse([]));
	await flush();

	// --- required validation reads the hidden value, focuses the visible input --------------------------------------------------------
	c = paint({ required: true });
	out.required_blocksEmpty = I.validateDialogForm(c.dialog, true) === false;
	out.required_hiddenInvalid = c.hidden.getAttribute('aria-invalid') === 'true';
	out.required_textInvalid = c.text.getAttribute('aria-invalid') === 'true';
	out.required_focusOnText = env.getActive() === c.text;
	out.required_errorShown = c.dialog.querySelector('[data-juneau-error-for="accountId"]').textContent.length > 0;
	await search(c, 'acm', HITS);
	key(c, 'ArrowDown'); key(c, 'Enter');
	out.required_okAfterPick = I.validateDialogForm(c.dialog, true) === true;
	out.required_textValid = c.text.getAttribute('aria-invalid') == null;
	// half-typed text without a pick is still invalid
	type(c, 'Acme half');
	out.required_halfTypedInvalid = I.validateDialogForm(c.dialog, true) === false;

	// --- a non-required empty lookup submits the empty value ---------------------------------------------------------------------------
	c = paint();
	out.optional_valid = I.validateDialogForm(c.dialog, true) === true;
	out.optional_collectedEmpty = I.collectDialogFormFields(c.dialog, false).accountId === '';

	// --- clear button ----------------------------------------------------------------------------------------------------------------------
	c = paint({ value: '42', valueLabel: 'Acme' });
	c.clear.dispatch('click', { type: 'click' });
	out.clear_resets = c.hidden.value === '' && c.text.value === '' && c.clear.hidden === true;
	out.clear_focusesText = env.getActive() === c.text;

	// --- isTypedFormInputType admits lookup, nothing else new --------------------------------------------------------------------------------
	out.type_lookupAllowed = I.isTypedFormInputType('lookup') === true;
	out.type_bogusRejected = I.isTypedFormInputType('combobox') === false;

	process.stdout.write(JSON.stringify(out));
})().catch(function (e) { console.error(e?.stack || e); process.exit(1); });
