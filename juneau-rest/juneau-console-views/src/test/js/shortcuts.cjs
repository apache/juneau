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
 * shortcuts.cjs - always-on Node harness for the JuneauViews.shortcuts registry: key normalisation, dispatch rules
 * (modifier mapping, text entry, modal layers, already-handled events, repeat), conflict handling, replace-by-id and
 * list().  DOM/browser-free.
 *
 *   Usage:  node shortcuts.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node shortcuts.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const listeners = { keydown: [] };
const document = {
	readyState: 'loading',
	addEventListener: function (type, fn) { listeners[type] = listeners[type] || []; listeners[type].push(fn); },
	querySelectorAll: function () { return []; },
	querySelector: function () { return null; },
	getElementById: function () { return null; },
	createElement: function () { return { style: {}, dataset: {}, setAttribute: function () {}, appendChild: function () {} }; },
	contains: function () { return true; },
	body: { appendChild: function () {}, querySelectorAll: function () { return []; } }
};
const warnings = [];
const fakeConsole = { log: console.log, error: console.error, warn: function (m) { warnings.push(String(m)); } };
const window = { document: document, console: fakeConsole };
const sandbox = { window: window, document: document, console: fakeConsole, navigator: { platform: 'Win32' } };
sandbox.globalThis = sandbox;

vm.runInNewContext(fs.readFileSync(path.resolve(rendersJsPath), 'utf8'), sandbox, { filename: 'juneau-renders.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
vm.runInNewContext(fs.readFileSync(path.resolve(viewsJsPath), 'utf8'), sandbox, { filename: 'juneau-views.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test

const NS = window.JuneauViews;
const out = {};

/** Dispatches a fake keydown to every document keydown listener; returns the event (for defaultPrevented). */
function press(init) {
	const e = { key: '', ctrlKey: false, metaKey: false, altKey: false, shiftKey: false, repeat: false,
		isComposing: false, target: { tagName: 'BODY' }, defaultPrevented: false, ...init };
	e.preventDefault = function () { e.defaultPrevented = true; };
	for (const fn of listeners.keydown.slice()) fn(e);
	return e;
}

function reset() {
	for (const s of NS.shortcuts.list()) NS.shortcuts.unregister(s.id);
	warnings.length = 0;
}

const norm = NS.init.normalizeShortcutKey;

// Normalisation
out.normKey = [norm('mod+k'), norm('Ctrl+K'), norm('shift+ctrl+p'), norm('/'), norm('?'), norm('shift+?'), norm('Esc'),
	norm('ctrl++'), norm('space'), norm('alt+Shift+A'), norm('cmd+k'), norm(''), norm('hyper+k'), norm(null), norm('a+')];
sandbox.navigator = { platform: 'MacIntel' };
out.normMac = [norm('mod+k'), norm('ctrl+k')];
sandbox.navigator = { platform: 'Win32' };
out.eventKey = [NS.init.shortcutKeyOfEvent({ key: 'K', ctrlKey: true, shiftKey: true }), NS.init.shortcutKeyOfEvent({ key: '?', shiftKey: true }),
	NS.init.shortcutKeyOfEvent({ key: 'Escape' }), NS.init.shortcutKeyOfEvent({ key: '' })];

// Match + preventDefault + run receives the event
reset();
let ran = 0, seen = null;
const before = listeners.keydown.length;
NS.shortcuts.register({ id: 'a', keys: ['mod+k', '/'], descriptionKey: 'k.a', run: function (e) { ran++; seen = e; } });
out.bindDeltaFirst = listeners.keydown.length - before;
NS.shortcuts.register({ id: 'a2', keys: 'ctrl+q', run: function () { } });
out.bindDeltaSecond = listeners.keydown.length - before;
NS.shortcuts.unregister('a2');
out.matchCtrlK = press({ key: 'k', ctrlKey: true }).defaultPrevented;
out.matchRan = ran;
out.matchEventPassed = seen?.key === 'k';
out.matchSlash = press({ key: '/' }).defaultPrevented;
out.noMatchPlainK = press({ key: 'k' }).defaultPrevented;
out.noMatchMetaOnWindows = press({ key: 'k', metaKey: true }).defaultPrevented;
out.ranAfterMisses = ran;

// mod on macOS resolves at registration
reset();
sandbox.navigator = { platform: 'MacIntel' };
ran = 0;
NS.shortcuts.register({ id: 'm', keys: 'mod+k', run: function () { ran++; } });
out.macMeta = press({ key: 'k', metaKey: true }).defaultPrevented;
out.macCtrl = press({ key: 'k', ctrlKey: true }).defaultPrevented;
out.macRan = ran;
sandbox.navigator = { platform: 'Win32' };

// run returning false leaves the event unhandled
reset();
NS.shortcuts.register({ id: 'f', keys: 'x', run: function () { return false; } });
out.falseUnhandled = press({ key: 'x' }).defaultPrevented;

// already handled by something nearer (the grid)
reset();
ran = 0;
NS.shortcuts.register({ id: 'g', keys: '/', run: function () { ran++; } });
out.preHandledSkipped = press({ key: '/', defaultPrevented: true }).defaultPrevented === true && ran === 0;

// composition and repeat
out.composingSkipped = press({ key: '/', isComposing: true }).defaultPrevented === false && ran === 0;
out.repeatSkipped = press({ key: '/', repeat: true }).defaultPrevented === false && ran === 0;

// text entry
reset();
ran = 0;
NS.shortcuts.register({ id: 'bare', keys: '/', run: function () { ran++; } });
NS.shortcuts.register({ id: 'mod', keys: 'mod+k', allowInInput: true, run: function () { ran++; } });
NS.shortcuts.register({ id: 'modNo', keys: 'mod+j', run: function () { ran++; } });
NS.shortcuts.register({ id: 'bareIn', keys: 'q', allowInInput: true, run: function () { ran++; } });
const inp = { tagName: 'INPUT' };
out.inputBare = press({ key: '/', target: inp }).defaultPrevented;
out.inputModAllowed = press({ key: 'k', ctrlKey: true, target: inp }).defaultPrevented;
out.inputModNotAllowed = press({ key: 'j', ctrlKey: true, target: inp }).defaultPrevented;
out.inputBareOptInStillSkipped = press({ key: 'q', target: inp }).defaultPrevented;
out.textareaBare = press({ key: '/', target: { tagName: 'TEXTAREA' } }).defaultPrevented;
out.selectBare = press({ key: '/', target: { tagName: 'SELECT' } }).defaultPrevented;
out.editableBare = press({ key: '/', target: { tagName: 'DIV', isContentEditable: true } }).defaultPrevented;
out.divBare = press({ key: '/', target: { tagName: 'DIV' } }).defaultPrevented;

// modal layers
reset();
ran = 0;
NS.shortcuts.register({ id: 'plain', keys: 'z', run: function () { ran++; } });
NS.shortcuts.register({ id: 'layerOk', keys: 'y', allowInLayer: true, run: function () { ran++; } });
function fakeLayer() { return { style: {}, dataset: {}, parentNode: null, contains: function () { return false; }, querySelectorAll: function () { return []; }, remove: function () {} }; }
const dlg = fakeLayer();
NS.init.pushLayer(dlg, { kind: 'dialog', trapFocus: true, portal: false });
out.layerBlocks = press({ key: 'z' }).defaultPrevented;
out.layerAllows = press({ key: 'y' }).defaultPrevented;
NS.init.popLayer(dlg);
out.layerGone = press({ key: 'z' }).defaultPrevented;
const pal = fakeLayer();
NS.init.pushLayer(pal, { kind: 'palette', trapFocus: true, portal: false });
out.paletteLayerDoesNotBlock = press({ key: 'z' }).defaultPrevented;
NS.init.popLayer(pal);
const pop = fakeLayer();
NS.init.pushLayer(pop, { kind: 'popover', lightDismiss: true, portal: false });
out.popoverDoesNotBlock = press({ key: 'z' }).defaultPrevented;
NS.init.popLayer(pop);

// when gate
reset();
let gate = false;
NS.shortcuts.register({ id: 'w', keys: 'w', when: function () { return gate; }, run: function () { } });
out.whenFalse = press({ key: 'w' }).defaultPrevented;
gate = true;
out.whenTrue = press({ key: 'w' }).defaultPrevented;

// conflicts, replace-by-id, first match wins, throwing run
reset();
const order = [];
const r1 = NS.shortcuts.register({ id: 'one', keys: ['a', 'b'], run: function () { order.push('one'); } });
const r2 = NS.shortcuts.register({ id: 'two', keys: ['c', 'A'], run: function () { order.push('two'); } });
out.conflictFirstOk = r1;
out.conflictSecondRefused = r2 === false;
out.conflictWarnCount = warnings.length;
out.conflictWarnNames = warnings[0]?.includes("'two'") && warnings[0]?.includes("'one'");
out.conflictListIds = NS.shortcuts.list().map(function (s) { return s.id; });
press({ key: 'c' });
out.refusedEntryDidNotRegisterOtherKeys = order.length === 0;
NS.shortcuts.register({ id: 'one', keys: 'd', run: function () { order.push('one2'); } });
press({ key: 'a' });
press({ key: 'd' });
out.replaceById = order.join(',');
out.replaceOldKeyGone = NS.shortcuts.list().length === 1;
NS.shortcuts.register({ id: 'boom', keys: 'e', run: function () { throw new Error('x'); } });
out.throwingRunStillPrevents = press({ key: 'e' }).defaultPrevented;
out.throwingRunWarned = warnings.some(function (w) { return w.includes("'boom'"); });
out.unregister = [NS.shortcuts.unregister('one'), NS.shortcuts.unregister('one')];

// list() shape and defensive copy
reset();
NS.shortcuts.register({ id: 'l', keys: ['mod+k', '/'], descriptionKey: 'juneau.palette.open', run: function () { } });
const lst = NS.shortcuts.list();
out.list = structuredClone(lst);
lst[0].keys.push('zzz');
out.listIsCopy = NS.shortcuts.list()[0].keys.length === 2;

// invalid registration
reset();
function throws(f) { try { f(); return null; } catch (e) { return e.message; } }
out.invalid = [throws(function () { NS.shortcuts.register({ keys: 'a', run: function () { } }); }),
	throws(function () { NS.shortcuts.register({ id: 'x', keys: 'a' }); }),
	throws(function () { NS.shortcuts.register({ id: 'x', keys: 'hyper+a', run: function () { } }); }),
	throws(function () { NS.shortcuts.register({ id: 'x', keys: [], run: function () { } }); }),
	throws(function () { NS.shortcuts.register(null); })];

// the namespace is frozen
out.frozen = Object.isFrozen(NS.shortcuts);

process.stdout.write(JSON.stringify(out));
