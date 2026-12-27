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
 * stat-card.cjs - always-on Node harness for the stat card (juneau-stat.js): registration, the shared painter, the
 * fail-closed message, src loading and refresh, and the load-twice guard.
 *
 *   Usage:  node stat-card.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js> <juneau-stat.js>
 *
 * Prints ONE JSON object to stdout mapping each case name to "ok" or the failure message; the Java test asserts them.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const [svgPath, rendersPath, viewsPath, statPath] = process.argv.slice(2);
if (!svgPath || !rendersPath || !viewsPath || !statPath) {
	console.error('usage: node stat-card.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js> <juneau-stat.js>');
	process.exit(2);
}
const statSrc = fs.readFileSync(path.resolve(statPath), 'utf8');

function world(withKit) {
	const env = makeEnv();
	env.document.createElementNS = function (ns, tag) { return env.document.createElement(tag); };
	if (withKit)
		vm.runInNewContext(fs.readFileSync(path.resolve(svgPath), 'utf8'), { window: env.window, console: console }, { filename: 'juneau-svg.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	const { NS } = loadViews(rendersPath, viewsPath, env);
	const sandbox = { window: env.window, document: env.document, console: console, Promise: Promise, Object: Object, Array: Array, Number: Number, Error: Error };
	const load = () => vm.runInNewContext(statSrc, sandbox, { filename: 'juneau-stat.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	load();
	return { env: env, NS: NS, load: load };
}

function card(w, spec, fetchJson) {
	const Stat = w.env.window.JuneauConsoleCards.find((e) => e[0] === 'stat')[1];
	const inst = new Stat();
	inst.spec = spec;
	inst.el = w.env.document.createElement('div');
	inst.fetchJson = fetchJson || (() => Promise.reject(new Error('no src expected')));
	return inst;
}

const byClass = (node, cls) => {
	const out = [];
	(function walk(n) {
		if (n.nodeType === 1 && (' ' + (n.className || '') + ' ').includes(' ' + cls + ' ')) out.push(n);
		for (const c of n.childNodes || []) walk(c);
	})(node);
	return out;
};
// A structural dump of a subtree, so two paints can be compared without serializer support in the shim.
function dump(n) {
	if (n.nodeType === 3) return JSON.stringify(n.textContent);
	const attrs = Object.keys(n.attrs || {}).sort((a, b) => a.localeCompare(b)).map((k) => k + '=' + n.attrs[k]).join(',');
	return n.tagName + '.' + (n.className || '') + '[' + attrs + ']{' + (n.childNodes || []).map(dump).join('|') + '}';
}

const cases = [];
function t(name, fn) { cases.push([name, fn]); }

t('a01_registersOnce', () => {
	const w = world(true);
	const reg = () => w.env.window.JuneauConsoleCards.filter((e) => e[0] === 'stat').length;
	assert.strictEqual(reg(), 1);
	w.load();
	assert.strictEqual(reg(), 1);
});
t('a02_queuedEntryBlocksSecondRegistration', () => {
	const w = world(true);
	const win = w.env.window;
	// Before the shell drains the queue, a second load finds the entry already queued and leaves it alone.
	delete win.JuneauConsole;
	w.load();
	assert.strictEqual(win.JuneauConsoleCards.filter((e) => e[0] === 'stat').length, 1);
});
t('a03_nonArrayQueueDoesNotThrow', () => {
	const w = world(true);
	const win = w.env.window;
	// After the shell takes over, the queue is a push-only handle (not an Array); the load-twice guard must not call array methods on it.
	const pushed = [];
	win.JuneauConsoleCards = { push: (e) => pushed.push(e) };
	delete win.JuneauConsole;
	assert.doesNotThrow(() => w.load());
	assert.strictEqual(pushed.length, 1);
	assert.strictEqual(pushed[0][0], 'stat');
});
t('b01_sameDomAsTheSharedPainter', async () => {
	const w = world(true);
	const data = { value: 1280, series: [1, 2, 3, 4], prior: 1138, polarity: 'higher' };
	const c = card(w, { type: 'stat', id: 'rev', title: 'Revenue', ...data });
	await c.render();
	assert.strictEqual(c.el.childNodes.length, 1);
	assert.strictEqual(dump(c.el.childNodes[0]), dump(w.NS.trend.paint({ id: 'rev', label: 'Revenue', ...data })));
});
t('c01_invalidDataFailsClosed', async () => {
	const w = world(true);
	for (const bad of [{ series: 'x' }, { polarity: 'bogus' }, { value: 'nan' }, { series: new Array(201).fill(1) }]) {
		const c = card(w, { type: 'stat', id: 's', title: 'S', ...bad });
		await c.render();
		const box = byClass(c.el, 'jc-card-error')[0];
		assert.ok(box, JSON.stringify(bad));
		assert.strictEqual(box.getAttribute('role'), 'alert');
		assert.ok(box.textContent.startsWith('Stat card'), box.textContent);
	}
});
t('c02_missingToolkitFailsClosed', async () => {
	const w = world(false);
	const c = card(w, { type: 'stat', id: 's', title: 'S', value: 1 });
	await c.render();
	assert.strictEqual(byClass(c.el, 'jc-card-error').length, 1);
	const w2 = world(true);
	delete w2.env.window.JuneauViews.trend;
	const c2 = card(w2, { type: 'stat', id: 's', title: 'S', value: 1 });
	await c2.render();
	assert.strictEqual(byClass(c2.el, 'jc-card-error').length, 1);
});
t('d01_srcLoadsOnRenderAndRefresh', async () => {
	const w = world(true);
	const calls = [];
	let n = 0;
	const c = card(w, { type: 'stat', id: 'rev', title: 'Revenue', src: '/data/rev' }, (url) => {
		calls.push(url);
		n++;
		return Promise.resolve({ value: n * 10, prior: 5 });
	});
	await c.render();
	assert.deepStrictEqual(calls, ['/data/rev']);
	assert.strictEqual(byClass(c.el, 'jc-stat-value')[0].textContent, '10');
	await c.refresh();
	assert.deepStrictEqual(calls, ['/data/rev', '/data/rev']);
	assert.strictEqual(byClass(c.el, 'jc-stat-value')[0].textContent, '20');
});
t('d02_srcFailureFailsClosed', async () => {
	const w = world(true);
	const c = card(w, { type: 'stat', id: 'rev', title: 'Revenue', src: '/data/rev' }, () => Promise.reject(new Error('down')));
	await c.render();
	assert.strictEqual(byClass(c.el, 'jc-card-error')[0].textContent, 'down');
	const c2 = card(w, { type: 'stat', id: 'rev', title: 'Revenue', src: '/data/rev' }, () => Promise.resolve([1]));
	await c2.render();
	assert.strictEqual(byClass(c2.el, 'jc-card-error').length, 1);
});
t('d03_noSrcRefreshIsANoOp', async () => {
	const w = world(true);
	const c = card(w, { type: 'stat', id: 'rev', title: 'Revenue', value: 1 });
	await c.render();
	assert.strictEqual(c.refresh(), undefined);
});

(async function () {
	const report = {};
	for (const [name, fn] of cases) {
		try { await fn(); report[name] = 'ok'; } // NOSONAR javascript:S4822 -- the harness records each failure by name
		catch (e) { report[name] = String(e?.message ? e.message : e); }
	}
	console.log(JSON.stringify(report));
})();
