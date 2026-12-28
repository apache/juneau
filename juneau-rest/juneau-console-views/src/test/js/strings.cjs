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
 * strings.cjs - dependency-free Node harness for juneau-strings.js: substitution, plurals, missing-id fallback, the
 * brace escapes, lazy island reading and the number formatting shared with the per-file shim.  Every assertion lives in
 * ConsoleStrings_Test.
 *
 *   Usage:  node strings.cjs <juneau-strings.js>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');

const [stringsPath] = process.argv.slice(2);
if (!stringsPath) {
	console.error('usage: node strings.cjs <juneau-strings.js>');
	process.exit(2);
}
const src = fs.readFileSync(stringsPath, 'utf8');

/** Canonical per-file shim (identical to the block every migrated shipped script declares). */
const SHIM = [
	'const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };',
	'const tn = (id, n, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; if (S) { return S.tn(id, n, fb, p); } let s = fb; if (Object(fb) === fb) { s = n === 1 ? fb.one : fb.other; } return subst(s, { count: n, ...p }); };',
	String.raw`const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });`
].join('\n');

/** Loads the runtime into a fresh sandbox; page (optional) becomes the #juneau-page island. */
function load(page) {
	const warns = [];
	const win = {
		console: { warn(m) { warns.push(m); } },
		Intl, Object, JSON, String
	};
	win.window = win;
	if (page !== undefined) {
		win.document = { getElementById(id) { return id === 'juneau-page' ? { textContent: JSON.stringify(page) } : null; } };
	}
	vm.runInNewContext(src, win, { filename: 'juneau-strings.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	return { S: win.JuneauStrings, warns };
}

const out = {};
function section(name, fn) {
	try { out[name] = fn(); } catch (e) { out[name] = { crash: String(e?.stack || e) }; }
}

section('fallback', () => {
	const { S, warns } = load();
	const r = {};
	r.plain = S.t('juneau.x.copy', 'Copy link');
	r.param = S.t('juneau.x.sort', 'Sort {column}', { column: 'Name' });
	r.escapes = S.t('juneau.x.esc', '{{Name}}');
	r.unknownParam = S.t('juneau.x.hi', 'Hi {who}');
	r.noFallback = S.t('acme.x.y');
	S.t('acme.x.y');
	r.warnCount = warns.length;
	return r;
});

section('catalog', () => {
	const { S } = load({ locale: 'fr-CA', strings: { 'juneau.x.copy': 'Copier le lien', 'juneau.x.sort': 'Trier {column}', 'juneau.x.bad': '{!juneau.x.bad}' } });
	return {
		t: S.t('juneau.x.copy', 'Copy link'),
		param: S.t('juneau.x.sort', 'Sort {column}', { column: 'Nom' }),
		locale: S.locale(),
		missingFallsBack: S.t('juneau.x.other', 'Copy link'),
		braceBangMarkerIgnored: S.t('juneau.x.bad', 'Copy link')
	};
});

section('plurals', () => {
	const r = {};
	let S = load().S;
	S.install({}, 'en');
	r.enOne = S.tn('juneau.x.rows', 1, '{count} rows', {});
	S.install({ 'juneau.x.rows.one': '{count} row', 'juneau.x.rows.other': '{count} rows' }, 'en');
	r.enOne = S.tn('juneau.x.rows', 1, '{count} rows');
	r.enOther = S.tn('juneau.x.rows', 5, '{count} rows');
	S.install({}, 'en');
	r.enObjectFallbackOne = S.tn('juneau.x.rows', 1, { one: '{count} row', other: '{count} rows' });
	r.enStringFallbackOther = S.tn('juneau.x.rows', 2, '{count} rows');
	S.install({ 'juneau.x.rows.few': '{count} \u0441\u0442\u0440\u043e\u043a\u0438', 'juneau.x.rows.other': '{count} \u0441\u0442\u0440\u043e\u043a' }, 'ru');
	r.ruFew = S.tn('juneau.x.rows', 2, '{count} rows');
	r.ruMany = S.tn('juneau.x.rows', 5, '{count} rows');
	S.install({}, 'fr');
	r.frNumberParam = S.tn('juneau.x.rows', 1234, '{count} rows');
	return r;
});

section('island', () => {
	const r = {};
	r.t = load({ locale: 'fr', strings: { 'juneau.x.hi': 'Bonjour {name}' } }).S.t('juneau.x.hi', 'Hello {name}', { name: 'Zoe' });
	r.locale = load({ locale: 'fr' }).S.locale();
	r.noIslandLocale = load().S.locale();
	return r;
});

section('numbers', () => {
	const r = {};
	const S = load().S;
	S.install({}, 'en');
	r.runtimeEn = S.tn('juneau.x.rows', 1234, '{count} rows');
	const ctx = { Object, String };
	ctx.window = undefined;
	const shim = vm.runInNewContext(SHIM + '\n({ t, tn })', ctx); // NOSONAR javascript:S1523 - evaluates the canonical shim in an isolated sandbox
	r.shimNoCatalog = shim.tn('juneau.x.rows', 1234, { one: '{count} row', other: '{count} rows' });
	r.smallNumberUnchanged = shim.t('juneau.x.row', 'Row {n}', { n: 7 });
	return r;
});

section('order', () => {
	const r = {};
	let L = load();
	L.S.install({ 'juneau.x.copy': 'Copier le lien' }, 'fr');
	r.afterInstall = L.S.t('juneau.x.copy', 'Copy link');
	L = load();
	r.firstCallFreezesEmpty = L.S.t('juneau.x.copy', 'Copy link');
	L.S.install({ 'juneau.x.copy': 'Copier le lien' }, 'fr');
	r.afterLateInstall = L.S.t('juneau.x.copy', 'Copy link');
	return r;
});

console.log(JSON.stringify(out));
