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
 * palette.cjs - always-on Node harness for the pure logic behind JuneauViews.palette: ranking, nav flattening,
 * safe-href checks, recents (cap, de-dup, storage key), group building, records URL and response parsing, command
 * registration and the action sources.  DOM-free; the dialog itself is covered by the browser test.
 *
 *   Usage:  node palette.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node palette.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const listeners = { keydown: [] };
let buttons = [];
let pageJson = null;
const document = {
	readyState: 'loading',
	addEventListener: function (type, fn) { listeners[type] = listeners[type] || []; listeners[type].push(fn); },
	querySelectorAll: function (sel) { return sel.includes('juneau-view-ribbon-btn') ? buttons : []; },
	querySelector: function () { return null; },
	getElementById: function (id) { return id === 'juneau-page' && pageJson != null ? { textContent: pageJson } : null; },
	createElement: function () { return { style: {}, dataset: {}, setAttribute: function () {}, appendChild: function () {} }; },
	contains: function () { return true; },
	body: { appendChild: function () {}, querySelectorAll: function () { return []; } }
};
const store = {};
const sessionStorage = { getItem: function (k) { return k in store ? store[k] : null; }, setItem: function (k, v) { store[k] = String(v); } };
const fakeConsole = { log: console.log, error: console.error, warn: function () {} };
const window = { document: document, console: fakeConsole, sessionStorage: sessionStorage };
const sandbox = { window: window, document: document, console: fakeConsole, navigator: { platform: 'Win32' } };
sandbox.globalThis = sandbox;

vm.runInNewContext(fs.readFileSync(path.resolve(rendersJsPath), 'utf8'), sandbox, { filename: 'juneau-renders.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
vm.runInNewContext(fs.readFileSync(path.resolve(viewsJsPath), 'utf8'), sandbox, { filename: 'juneau-views.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test

const NS = window.JuneauViews;
const I = NS.init;
const out = {};
const j = function (v) { return structuredClone(v); };

out.frozen = Object.isFrozen(NS.palette);
out.api = Object.keys(NS.palette).sort(function (a, b) { return a.localeCompare(b); });
out.hookListed = NS.HOOK_NAMESPACES.includes('palette');

// rank: title prefix 0, word prefix 1, contains 2, subtitle 3, none -1; empty query 0; case-insensitive
out.rank = [I.paletteRank('Acme Corp', '', 'acme'), I.paletteRank('The Acme', '', 'ACM'), I.paletteRank('Bigacme', '', 'acme'),
	I.paletteRank('Zed', 'Owner: acme', 'acme'), I.paletteRank('Zed', 'x', 'acme'), I.paletteRank('Zed', 'x', '  ')];

// safe hrefs
out.safe = ['/a/b', 'a/b', '//other.example/x', String.raw`/a\b`, 'javascript:alert(1)', 'https://x.example/', '/a\u0001b', '', null].map(function (h) { return I.paletteSafeNav(h, false); });
out.safeSlash = [I.paletteSafeNav('/a', true), I.paletteSafeNav('a', true)];

// nav flattening: parent chain as subtitle, nodes without href skipped but walked
out.nav = j(I.paletteNavEntries([
	{ id: 'a', label: 'Sales', children: [{ id: 'b', label: 'Deals', href: '/deals' }, { id: 'c', label: 'Bad', href: 'javascript:x' }] },
	{ id: 'd', label: 'Home', href: '/' }, { label: 5 }, null]));

// recents: de-dup on href, newest first, cap 8, unsafe dropped, stored under the documented key
for (let i = 0; i < 10; i++) I.paletteRecentAdd({ type: 'nav', title: 'T' + i, href: '/r/' + i });
I.paletteRecentAdd({ type: 'record', title: 'Again', subtitle: 's', href: '/r/5' });
I.paletteRecentAdd({ type: 'nav', title: 'Bad', href: 'javascript:x' });
const rec = I.paletteRecentRead();
out.recentCount = rec.length;
out.recentFirst = j(rec[0]);
out.recentHrefs = rec.map(function (r) { return r.href; });
out.recentKey = I.paletteRecentKey;
out.recentStored = typeof store[I.paletteRecentKey];
store[I.paletteRecentKey] = '{not json';
out.recentCorrupt = I.paletteRecentRead().length;
delete store[I.paletteRecentKey];

// groups
const nav = [{ type: 'nav', title: 'Deals', subtitle: 'Sales', href: '/deals' }, { type: 'nav', title: 'Accounts', subtitle: '', href: '/accounts' },
	{ type: 'nav', title: 'Reports', subtitle: 'Deals overview', href: '/reports' }];
const actions = [{ type: 'action', title: 'Add deal', subtitle: '', run: function () {} }, { type: 'action', title: 'Export', subtitle: '', run: function () {} }];
const recs = [{ id: 'accounts', label: 'Accounts', hits: [{ type: 'record', title: 'Acme', subtitle: '', href: '/a/1' }], more: true, error: false },
	{ id: 'deals', label: 'Deals', hits: [], more: false, error: true }, { id: 'pets', label: 'Pets', hits: [], more: false, error: false }];
const shape = function (gs) { return gs.map(function (g) { return { id: g.id, n: g.items.length, titles: g.items.map(function (i) { return i.title; }), more: g.more === true, error: g.error === true }; }); };
out.groupsEmptyNoRecent = shape(I.paletteBuildGroups({ query: '', nav: nav, actions: actions, recent: [], records: [] }));
out.groupsEmptyRecent = shape(I.paletteBuildGroups({ query: ' ', nav: nav, actions: actions, recent: [nav[0]], records: [] }));
out.groupsQuery = shape(I.paletteBuildGroups({ query: 'deal', nav: nav, actions: actions, recent: [], records: recs }));
out.groupsQueryRecords = shape(I.paletteBuildGroups({ query: 'ac', nav: nav, actions: actions, recent: [], records: recs }));
const many = []; for (let i = 0; i < 20; i++) many.push({ type: 'nav', title: 'Item ' + i, subtitle: '', href: '/i/' + i });
out.groupsCap = I.paletteBuildGroups({ query: 'item', nav: many, actions: [], recent: [], records: [] })[0].items.length;
out.groupsEmptyCap = I.paletteBuildGroups({ query: '', nav: many, actions: [], recent: [], records: [] })[0].items.length;

// records url + config + parse
const cfg = I.paletteConfig({ header: { search: { endpoint: '/console/search', minChars: 3, limit: 99 } } });
out.cfg = j(cfg);
out.cfgDefaults = j(I.paletteConfig({ header: { search: { endpoint: '/s' } } }));
out.cfgBad = [I.paletteConfig({ header: { search: { endpoint: 'https://x.example/s' } } }), I.paletteConfig({ header: {} }), I.paletteConfig({})];
out.url = I.paletteRecordsUrl({ endpoint: '/console/search', limit: 5 }, "a&b c%'\"");
out.urlWithQuery = I.paletteRecordsUrl({ endpoint: '/s?x=1', limit: 2 }, 'q');
out.parse = j(I.paletteParseGroups({ groups: [
	{ id: 'accounts', label: 'Accounts', hits: [{ id: '1', title: 'Acme', subtitle: 'x', href: '/a/1' }, { id: '2', title: 'Bad', href: 'javascript:1' }, { id: '3', title: 'Rel', href: 'a/b' }, { title: 'noid', href: '/a' }], more: true },
	{ id: 'deals', label: 'Deals', hits: [], error: true }, { label: 'no id' }, 5] }));
out.parseBad = [I.paletteParseGroups(null).length, I.paletteParseGroups({ groups: 'x' }).length];

// contract island + palette availability gates the shortcut
pageJson = JSON.stringify({ header: { search: { endpoint: '/console/search' } }, nav: [{ id: 'a', label: 'Deals', href: '/deals' }] });
out.cfgFromIsland = j(I.paletteConfig());
const keydown = function (key, ctrl) {
	const e = { key: key, ctrlKey: ctrl === true, shiftKey: false, altKey: false, metaKey: false, defaultPrevented: false, target: { tagName: 'BODY' }, preventDefault: function () { this.defaultPrevented = true; } };
	listeners.keydown.forEach(function (fn) { fn(e); });
	return e.defaultPrevented;
};
const registered = NS.shortcuts.list().map(function (s) { return s.id; });
out.shortcutsRegistered = registered.filter(function (id) { return id.indexOf('palette.') === 0; }).sort(function (a, b) { return a.localeCompare(b); });
pageJson = null;
out.noConfigNoHijack = [keydown('k', true), keydown('/')];

// commands: validation, replace, when gating, title keys, unregister
out.cmdInvalid = [];
[{}, { id: 'x' }, { id: 'x', run: function () {} }, { id: '', title: 't', run: function () {} }, null].forEach(function (d) {
	try { NS.palette.registerCommand(d); out.cmdInvalid.push('no-throw'); } catch (e) { out.cmdInvalid.push(String(e.message).slice(0, 8)); }
});
let gate = true;
NS.palette.registerCommand({ id: 'c1', title: 'Command one', run: function () {} });
NS.palette.registerCommand({ id: 'c2', title: 'Command two', when: function () { return gate; }, run: function () {} });
NS.palette.registerCommand({ id: 'c3', title: 'Throws', when: function () { throw new Error('x'); }, run: function () {} });
NS.palette.registerCommand({ id: 'c1', title: 'Command uno', run: function () {} });
const titles = function () { return I.paletteActionEntries().map(function (a) { return a.title; }); };
out.cmdOpen = titles();
gate = false;
out.cmdGated = titles();
out.cmdUnregister = [NS.palette.unregisterCommand('c1'), NS.palette.unregisterCommand('c1')];
out.cmdAfter = titles();

// ribbon actions: skip disabled, hidden, toggles and duplicates; run clicks the button
let clicked = 0;
const btn = function (label, o) {
	o = o || {};
	return { disabled: o.disabled === true, hidden: o.hidden === true, getAttribute: function (n) {
			if (n === 'aria-label') return label;
			return n === 'aria-pressed' && o.pressed ? 'false' : null;
		},
		hasAttribute: function (n) { return n === 'aria-pressed' && o.pressed === true; }, closest: function () { return null; }, textContent: label, click: function () { clicked++; } };
};
buttons = [btn('Refresh'), btn('Off', { disabled: true }), btn('Gone', { hidden: true }), btn('Toggle', { pressed: true }), btn('Refresh'), btn('')];
NS.palette.unregisterCommand('c2'); NS.palette.unregisterCommand('c3');
const acts = I.paletteActionEntries();
out.ribbon = acts.map(function (a) { return a.title; });
acts[0].run();
out.ribbonClicked = clicked;

console.log(JSON.stringify(out));
