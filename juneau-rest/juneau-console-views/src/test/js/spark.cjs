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
 * spark.cjs - always-on Node harness for the `spark` series cell renderer and the client facet bridge in
 * buildColumnDef.
 *
 *   Usage:  node spark.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js>
 *
 * Prints ONE JSON object to stdout mapping each case name to "ok" or the failure message; the Java test asserts them.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const [svgPath, rendersPath, viewsPath] = process.argv.slice(2);
if (!svgPath || !rendersPath || !viewsPath) {
	console.error('usage: node spark.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

// The kit goes into the env's window first, the way the svg pack loads ahead of the views pack.
const env = makeEnv();
vm.runInNewContext(fs.readFileSync(path.resolve(svgPath), 'utf8'), { window: env.window, console: console }, { filename: 'juneau-svg.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
const { NS } = loadViews(rendersPath, viewsPath, env);
const kit = env.window.JuneauSvg;
const spark = NS.resolveRenderer('spark');

// A second realm with no kit, to check the renderer degrades instead of throwing.
const bare = makeEnv();
const bareNS = loadViews(rendersPath, viewsPath, bare).NS;
const bareSpark = bareNS.resolveRenderer('spark');

const cases = [];
function t(name, fn) { cases.push([name, fn]); }
const show = (d, meta) => String(spark.display(d, {}, meta || {}));

t('a01_rendererRegisteredAndFrozen', () => {
	assert.ok(spark);
	assert.strictEqual(spark.serverFacets, false);
	assert.ok(NS._render.frozenBuiltinIds.includes('spark'));
	assert.ok(NS._render.frozenBuiltinIds.length === 13);
	assert.ok(NS.resolveSinkRenderer('spark'));
});
t('b01_arraySeries', () => {
	const h = show([1, 3, 2]);
	assert.ok(h.startsWith('<svg'), h);
	assert.ok(h.includes('jc-svg-line'));
	assert.ok(h.includes('role="img"'));
	assert.ok(h.includes('Trend, 3 points'));
	assert.ok(!h.includes('<script') && !h.includes('onerror'));
});
t('b02_stringSeries', () => {
	assert.ok(show('1,4,2').includes('Trend, 3 points'));
	assert.ok(show('1 4 2').includes('Trend, 3 points'));
});
t('b03_timedSeries', () => {
	const h = show([{ t: '2026-01-02T00:00:00Z', v: 5 }, { t: '2026-01-01T00:00:00Z', v: 1 }, { t: '2026-01-01T00:00:00Z', v: 2 }, { t: 'nope', v: 9 }]);
	assert.ok(h.includes('Trend, 2 points'), h);
});
t('b04_gapsAndEmpty', () => {
	assert.ok(show([1, null, 3]).includes('Trend, 2 points'));
	for (const d of [[], [null, null], null, undefined, '', 'abc']) {
		assert.strictEqual(show(d), '<span class="spark-empty" aria-label="No data">\u2014</span>', String(d));
	}
});
t('b05_pointCap', () => {
	const big = Array.from({ length: 500 }, (_, i) => i);
	assert.ok(show(big).includes('Trend, 200 points'));
	assert.ok(show(big, { maxPoints: 50 }).includes('Trend, 50 points'));
});
t('c01_meta', () => {
	const h = show([1, 3, 2], { kind: 'area', dots: true, lastDot: true, label: 'Orders', width: 100, height: 30, min: 0, max: 100 });
	assert.ok(h.includes('viewBox="0 0 100 30"'), h);
	assert.ok(h.includes('Orders, 3 points'));
	assert.ok(h.includes('jc-svg-area'));
	assert.ok(h.includes('jc-svg-dot-last') && h.includes('jc-svg-dot-min') && h.includes('jc-svg-dot-max'));
	assert.ok(h.includes('<span class="spark-last" aria-hidden="true">2</span>'), h);
});
t('c02_noLastValueWithoutLastDot', () => {
	assert.ok(!show([1, 3, 2]).includes('spark-last'));
	assert.ok(!show([1, 3, 2], { lastDot: 'false' }).includes('spark-last'));
	assert.ok(show([1, 3, 2], { lastDot: 'true' }).includes('spark-last'));
});
t('c03_clampsAndFallbacks', () => {
	assert.ok(show([1, 2], { width: 1000 }).includes('viewBox="0 0 400 20"'));
	assert.ok(show([1, 2], { height: 1 }).includes('viewBox="0 0 80 8"'));
	assert.ok(show([1, 2], { width: 'wide' }).includes('viewBox="0 0 80 20"'));
	assert.ok(show([1, 2], { kind: 'spline' }).includes('jc-svg-line'));
	assert.ok(show([1, 2], { kind: 'bar' }).includes('jc-svg-bar'));
});
t('c04_labelIsEscaped', () => {
	const h = show([1, 2], { label: '<b>x</b>' });
	assert.ok(!h.includes('<b>'), h);
	assert.ok(h.includes('&lt;b&gt;'));
});
t('d01_facets', () => {
	assert.strictEqual(spark.sort([1, 2, 9]), 9);
	assert.strictEqual(spark.sort('1,2,9'), 9);
	assert.strictEqual(spark.sort([]), null);
	assert.strictEqual(spark.filter([1, 2, 9]), '9');
	assert.strictEqual(spark.filter([]), '');
	assert.strictEqual(spark.type([1]), 'num');
	assert.strictEqual(spark.class(), 'spark-cell juneau-cell-wrap');
});
t('e01_withoutTheKit', () => {
	assert.strictEqual(String(bareSpark.display([1, 2, 3], {}, {})), '3');
	assert.strictEqual(String(bareSpark.display('<i>', {}, {})), '&lt;i&gt;');
	assert.strictEqual(String(bareSpark.display(null, {}, {})), '');
	assert.strictEqual(bareSpark.sort([1, 2], {}, {}), null);
	assert.strictEqual(bareSpark.filter([1, 2], {}, {}), '');
});

// ---- the client facet bridge in buildColumnDef ----
const deps = { parseRenderId: NS.parseRenderId, resolveRenderer: NS.resolveRenderer, warn: function () { /* unknown id not under test */ } };
const build = (col, clientSide) => NS.init.buildColumnDef(col, deps, clientSide);

t('f01_clientTableRunsTheFacets', () => {
	const def = build({ data: 'h', render: 'spark' }, true);
	assert.strictEqual(def.render([1, 2, 9], 'sort', {}), 9);
	assert.strictEqual(def.render([1, 2, 9], 'filter', {}), '9');
	assert.strictEqual(def.render([1, 2, 9], 'type', {}), 'num');
	assert.ok(String(def.render([1, 2, 9], 'display', {})).startsWith('<svg'));
	assert.strictEqual(def.orderable, true);
	assert.strictEqual(def.searchable, true);
});
t('f02_serverTableDefersToTheServer', () => {
	for (const clientSide of [false, undefined]) {
		const def = build({ data: 'h', render: 'spark' }, clientSide);
		const raw = [1, 2, 9];
		assert.strictEqual(def.render(raw, 'sort', {}), raw);
		assert.strictEqual(def.render(raw, 'filter', {}), raw);
		assert.strictEqual(def.orderable, false);
		assert.strictEqual(def.searchable, false);
	}
});
t('f03_authorOrderableFalseStaysFalse', () => {
	for (const clientSide of [true, false]) {
		assert.strictEqual(build({ data: 'h', render: 'spark', orderable: false }, clientSide).orderable, false);
		assert.strictEqual(build({ data: 'h', render: 'spark', searchable: false }, clientSide).searchable, false);
	}
});
t('f04_throwingOrMissingFacetFallsBackToRaw', () => {
	let calls = 0;
	NS.registerRenderer('spark-test-throws', { display: String, sort: () => { calls++; throw new Error('boom'); }, filter: () => undefined });
	const def = build({ data: 'h', render: 'spark-test-throws' }, true);
	assert.strictEqual(def.render('raw', 'sort', {}), 'raw');
	assert.strictEqual(def.render('raw', 'filter', {}), 'raw');
	assert.strictEqual(def.render('raw', 'type', {}), 'raw');
	assert.strictEqual(calls, 1);
});
t('f05_facetNotCalledOnServerTable', () => {
	let calls = 0;
	NS.registerRenderer('spark-test-spy', { display: String, sort: () => { calls++; return 1; } });
	assert.strictEqual(build({ data: 'h', render: 'spark-test-spy' }, false).render('raw', 'sort', {}), 'raw');
	assert.strictEqual(calls, 0);
	assert.strictEqual(build({ data: 'h', render: 'spark-test-spy' }, true).render('raw', 'sort', {}), 1);
	assert.strictEqual(calls, 1);
});
t('f06_progressSortFacetIsLiveOnClientTables', () => {
	const def = build({ data: 'p', render: 'progress' }, true);
	assert.strictEqual(def.render('42', 'sort', {}), 42);
	assert.strictEqual(build({ data: 'p', render: 'progress' }, false).render('42', 'sort', {}), '42');
	assert.strictEqual(build({ data: 'p', render: 'progress' }, false).orderable, true);
});

const report = {};
for (const [name, fn] of cases) {
	try { fn(); report[name] = 'ok'; }
	catch (e) { report[name] = String(e?.message ? e.message : e); }
}
console.log(JSON.stringify(report));
