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
 * connection-chip.cjs - drives juneau-connection.js against a fake bridge-state feed and a manual clock: the chip's
 * live / connecting / reconnecting / offline states, the first-connect grace, the countdown tick, ranking across
 * bridges, the per-card stale marker, the header fallbacks and the opt-out.  Prints one JSON report.
 *
 *   Usage:  node connection-chip.cjs <juneau-bus.js> <juneau-connection.js>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeConsoleEnv } = require(path.join(__dirname, 'console-dom-shim.cjs'));
const { fakeClock } = require(path.join(__dirname, 'bus-fake-clock.cjs'));

const busSrc = fs.readFileSync(process.argv[2], 'utf8');
const src = fs.readFileSync(process.argv[3], 'utf8');

/** Builds a page with the given contract and loads bus + chip.  Frames are fed through a fake bridge feed. */
function setup(contract, opts) {
	opts = opts || {};
	const env = makeConsoleEnv();
	const doc = env.document;
	const win = env.window;
	win.window = win;
	win.document = doc;
	const clock = fakeClock();
	const retries = [];
	if (opts.header !== false) {
		const header = doc.createElement('div');
		header.className = 'jc-header';
		doc.body.appendChild(header);
		if (opts.actions !== false) {
			const actions = doc.createElement('div');
			actions.className = 'jc-header-actions';
			header.appendChild(actions);
		}
	}
	const nav = doc.createElement('div');
	nav.className = 'jc-nav';
	doc.body.appendChild(nav);
	const main = doc.createElement('div');
	main.className = 'jc-main';
	doc.body.appendChild(main);
	for (const c of contract.cards || []) {
		const card = doc.createElement('div');
		card.className = c.bare ? 'jc-card-bare' : 'jc-card';
		card.id = c.id;
		if (!c.bare) {
			const t = doc.createElement('h2');
			t.className = 'jc-card-title';
			t.textContent = c.id;
			card.appendChild(t);
		}
		main.appendChild(card);
	}
	win.JuneauConsole = { contract: () => contract };
	const sandbox = { window: win, document: doc, console: { error() {}, log() {}, warn() {} }, Object, Array, String, Math, Date, JSON, Set, Map, Error };
	vm.runInNewContext(busSrc, sandbox, { filename: 'juneau-bus.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	const real = win.JuneauViews.bus;
	real.config.timers = clock.timers;
	const subs = [];
	const last = {};
	const fake = {
		util: real.util,
		config: real.config,
		subscribe(topic, fn) {
			subs.push({ topic, fn });
			if (Object.hasOwn(last, topic)) { fn(last[topic], {}); }
			return () => { const i = subs.findIndex(s => s.fn === fn); if (i >= 0) subs.splice(i, 1); };
		},
		retryBridge(id) { retries.push(id); return true; }
	};
	win.JuneauViews.bus = fake;
	const h = {
		env, doc, win, clock, retries, nav, main,
		frame(id, state, extra) {
			const f = { schemaVersion: 1, id, transport: 'sse', state, attempt: 0, nextRetryMs: null, gap: false, since: clock.timers.now(), ...extra };
			last['bridge:' + id] = f;
			subs.filter(s => s.topic === 'bridge:' + id || s.topic === 'bridge:*').forEach(s => s.fn(f, { topic: 'bridge:' + id }));
		}
	};
	vm.runInNewContext(src, sandbox, { filename: 'juneau-connection.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	return h;
}

const contract = (extra) => ({
	bridges: [{ id: 'feedA', downstream: ['data:*'] }, { id: 'feedB', downstream: ['cmd:t2'] }],
	cards: [
		{ id: 't1', title: 't1', subscribes: [{ topic: 'data:orders', as: 'rows' }] },
		{ id: 't2', title: 't2', subscribes: [] },
		{ id: 't3', title: 't3', subscribes: [{ topic: 'app.other', as: 'x' }] },
		{ id: 'tb', bare: true, subscribes: [{ topic: 'data:orders', as: 'rows' }] }
	],
	...extra
});

const chip = h => h.doc.querySelector('.jc-conn');
const text = n => n ? n.textContent : null;
const visibleText = n => (n ? n.textContent : null);
const stale = (h, id) => h.doc.getElementById(id).querySelector('.jc-stale');

const report = {};

// live: every bridge open
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	const c = chip(h);
	report.live = {
		present: !!c,
		inActions: !!c && c.parentNode.className.includes('jc-header-actions'),
		cls: c ? c.className : null,
		label: text(c),
		hidden: !!c && c.hidden === true,
		noStale: stale(h, 't1') === null
	};
}

// connecting: hidden during the 1500 ms grace, then shown
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'connecting'); h.frame('feedB', 'connecting');
	const early = chip(h);
	report.graceHidden = { earlyHidden: !early || early.hidden === true };
	h.clock.advance(1600);
	const c = chip(h);
	report.graceHidden.lateShown = !!c && c.hidden !== true;
	report.graceHidden.lateClass = c ? c.className : null;
	report.graceHidden.lateLabel = visibleText(c);
}

// reconnecting: countdown in an aria-hidden span, ticks each second, stops when it recovers
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'reconnecting', { attempt: 1, nextRetryMs: 5000 });
	const c = chip(h);
	const first = visibleText(c);
	const hiddenSpan = c.querySelector('[aria-hidden=true]');
	h.clock.advance(2000);
	const afterTwo = visibleText(c);
	report.reconnecting = {
		cls: c.className, first, afterTwo,
		hasAriaHiddenSpan: !!hiddenSpan,
		retryButton: !!c.querySelector('button')
	};
	h.frame('feedA', 'open');
	report.tickStops = { label: text(chip(h)), hidden: chip(h).hidden === true, pendingTimers: h.clock.pending() };
}

// tick pauses while the document is hidden
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.doc.hidden = true;
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'reconnecting', { attempt: 1, nextRetryMs: 9000 });
	const before = visibleText(chip(h));
	h.clock.advance(3000);
	report.tickStops.hiddenDoc = { before, after: visibleText(chip(h)) };
}

// offline: failed shows a Retry button that retries every non-open bridge
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'failed', { error: 'E-JS-50' });
	h.frame('feedB', 'closed');
	const c = chip(h);
	const btn = c.querySelector('button');
	btn.dispatch('click', {});
	report.offline = {
		cls: c.className, label: visibleText(c),
		role: c.getAttribute('role'),
		btnLabel: btn.getAttribute('aria-label'),
		retries: h.retries.slice().sort((a, b) => String(a).localeCompare(String(b))).join(',')
	};
}

// rank: offline beats reconnecting beats connecting beats live
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'reconnecting', { attempt: 1, nextRetryMs: 4000 });
	const rec = chip(h).className;
	h.frame('feedB', 'failed');
	const off = chip(h).className;
	h.frame('feedB', 'open');
	const back = chip(h).className;
	report.rank = { rec, off, back };
}

// stale: marker on cards the dropped bridge feeds, never on bare or unrelated cards, gone on recovery
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'reconnecting', { attempt: 1, nextRetryMs: 4000 });
	const s1 = stale(h, 't1');
	const firstText = text(s1);
	const afterTitle = h.doc.getElementById('t1').childNodes[1] === s1;
	h.clock.advance(60000);
	h.frame('feedA', 'failed');
	const sameSince = text(stale(h, 't1')) === firstText;
	const before = { t2: stale(h, 't2') !== null, t3: stale(h, 't3') !== null, tb: stale(h, 'tb') !== null };
	h.frame('feedB', 'closed');
	const t2Now = stale(h, 't2') !== null;
	h.frame('feedA', 'open');
	report.stale = {
		t1Text: firstText, afterTitle, sameSince,
		t2BeforeB: before.t2, t3: before.t3, bare: before.tb, t2AfterB: t2Now,
		clearedOnReopen: stale(h, 't1') === null
	};
}

// status role + tooltip wiring
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract());
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	h.frame('feedA', 'reconnecting', { attempt: 1, nextRetryMs: 4000 });
	const c = chip(h);
	const describedBy = c.getAttribute('aria-describedby');
	report.statusRole = {
		role: c.getAttribute('role'),
		tip: c.dataset.jcTip !== undefined,
		describedBy: !!describedBy,
		listExists: !!describedBy && !!h.doc.getElementById(describedBy)
	};
}

// no header at all: a strip before .jc-nav, shown only while not live
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract(), { header: false });
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	const liveStrip = h.doc.querySelector('.jc-conn-strip');
	const liveHidden = !liveStrip || liveStrip.hidden === true;
	h.frame('feedA', 'failed');
	const strip = h.doc.querySelector('.jc-conn-strip');
	report.noHeader = {
		liveHidden, shown: !!strip && strip.hidden !== true,
		beforeNav: !!strip && strip.parentNode.childNodes.indexOf(strip) < strip.parentNode.childNodes.indexOf(h.nav),
		noChip: chip(h) === null
	};
}

// header without an actions container: one is created under .jc-header
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract(), { actions: false });
	h.frame('feedA', 'open'); h.frame('feedB', 'open');
	h.clock.advance(2000);
	const c = chip(h);
	report.createdActions = { under: !!c && c.parentNode.className.includes('jc-header-actions') && c.parentNode.parentNode.className.includes('jc-header') };
}

// opt-out: connectionStatus:false creates nothing
{ // NOSONAR javascript:S1199 - scopes h per case
	const h = setup(contract({ connectionStatus: false }));
	h.frame('feedA', 'failed'); h.frame('feedB', 'failed');
	h.clock.advance(5000);
	report.disabled = { chip: chip(h) === null, strip: h.doc.querySelector('.jc-conn-strip') === null, stale: stale(h, 't1') === null };
}

process.stdout.write(JSON.stringify(report));
