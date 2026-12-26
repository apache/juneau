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
 * svg.cjs - always-on Node harness for the dependency-free SVG drawing kit (juneau-svg.js).
 *
 *   Usage:  node svg.cjs <path-to-juneau-svg.js>
 *
 * The kit is loaded into a bare Node realm (no document), so every pure function is exercised without a DOM.  Prints
 * ONE JSON object to stdout mapping each case name to "ok" or the failure message; the Java test asserts them.
 */
'use strict';

const fs = require('node:fs');
const assert = require('node:assert');

const js = process.argv[2];
if (!js) {
	console.error('usage: node svg.cjs <juneau-svg.js>');
	process.exit(2);
}

// Same realm as the assertions (so TypeError and Array identity checks hold); node has no document, so the kit sees none.
const src = fs.readFileSync(js, 'utf8');
globalThis.window = globalThis;
(0, eval)(src); // NOSONAR javascript:S1523 -- loads the asset under test into this realm
const S = globalThis.JuneauSvg;

const cases = [];
const esc = s => String(s).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;');
const ser = n => n.text !== undefined ? esc(n.text)
	: '<' + n.tag + n.attrs.map(a => ' ' + a[0] + '="' + esc(a[1]) + '"').join('') + '>' + n.kids.map(ser).join('') + '</' + n.tag + '>';

function t(name, fn) { cases.push([name, fn]); }

t('a01_versionAndFrozen', () => {
	assert.strictEqual(S.version, 1);
	assert.ok(Object.isFrozen(S));
	assert.ok(Object.isFrozen(S.tooltip));
	assert.strictEqual(S.NS, 'http://www.w3.org/2000/svg');
});
t('a02_num', () => {
	assert.strictEqual(S.num(1.5), '1.5');
	assert.strictEqual(S.num(2), '2');
	assert.strictEqual(S.num(-0), '0');
	assert.strictEqual(S.num(-0.001, 2), '0');
	assert.strictEqual(S.num(Number.NaN), '0');
	assert.strictEqual(S.num(Infinity), '0');
	assert.strictEqual(S.num(3.14159, 3), '3.142');
	assert.strictEqual(S.num(10), '10');
});
t('a03_elAllowsSvgVocabulary', () => {
	const n = S.el('path', { d: 'M0 0', class: 'x', 'data-k': 'v', 'aria-label': 'a' });
	assert.strictEqual(n.tag, 'path');
	assert.strictEqual(S.toString(n), '<path d="M0 0" class="x" data-k="v" aria-label="a"></path>');
});
t('a04_elRejectsDisallowedNames', () => {
	for (const bad of [['script'], ['path', { onclick: 'x' }], ['path', { style: 'x' }], ['path', { href: 'x' }],
		['path', { 'xlink:href': 'x' }], ['path', { src: 'x' }], ['iframe'], ['foreignObject']]) {
		assert.throws(() => S.el(bad[0], bad[1]), TypeError);
	}
});
t('a05_toStringEscapesTextAndAttributeValues', () => {
	const n = S.el('text', { 'aria-label': 'a"b\'<&>' }, ['<img onerror=x>', null, false, 'ok']);
	const s = S.toString(n);
	assert.ok(!s.includes('<img'), s);
	assert.ok(s.indexOf('&lt;img onerror=x&gt;') > 0, s);
	assert.ok(s.indexOf('&quot;') > 0 && s.indexOf('&#39;') > 0 && s.indexOf('&amp;') > 0, s);
});
t('a06_numericAttrsGoThroughNum', () => {
	assert.strictEqual(S.toString(S.el('circle', { cx: 1.23456, cy: 2, r: -0 })), '<circle cx="1.23" cy="2" r="0"></circle>');
});
t('a07_toDomMatchesToString', () => {
	// A minimal element model: enough surface for toDom, serialised with the same escaping rules as toString.
	const doc = {
		createTextNode: text => ({ text }),
		createElementNS: (ns, tag) => ({ ns, tag, attrs: [], kids: [], setAttribute(k, v) { this.attrs.push([k, v]); }, appendChild(c) { this.kids.push(c); } })
	};
	const tree = S.sparkline(S.parseSeries([1, 3, null, 2, '<b>']), { kind: 'area', dots: true, lastDot: true, tone: 'warning', label: 'A&B "q"' });
	assert.strictEqual(ser(S.toDom(tree, doc)), S.toString(tree));
	assert.strictEqual(doc.createElementNS(S.NS, 'g').ns, S.NS);
});
t('b01_linear', () => {
	const f = S.linear(0, 10, 0, 100);
	assert.strictEqual(f(5), 50);
	assert.strictEqual(f.invert(50), 5);
	assert.deepStrictEqual(f.domain, [0, 10]);
	assert.deepStrictEqual(f.range, [0, 100]);
	assert.strictEqual(f(20), 200);
	assert.strictEqual(S.linear(5, 5, 0, 10)(5), 5);
});
t('b02_timeScaleAcceptsMsDateAndIso', () => {
	const f = S.time('2026-01-01T00:00:00Z', Date.parse('2026-01-02T00:00:00Z'), 0, 100);
	assert.strictEqual(f(new Date('2026-01-01T12:00:00Z')), 50);
	assert.strictEqual(S.time('nope', 1, 0, 10)(5), 5);
});
t('b03_band', () => {
	const f = S.band(['a', 'b'], 0, 100, { padding: 0 });
	assert.strictEqual(f('a'), 0);
	assert.strictEqual(f('b'), 50);
	assert.strictEqual(f.bandwidth, 50);
	assert.ok(Number.isNaN(f('zz')));
	const g = S.band(['a', 'b'], 0, 100);
	assert.strictEqual(g.bandwidth, 45);
	assert.strictEqual(g('a'), 2.5);
});
t('c01_niceTicks', () => {
	assert.deepStrictEqual(S.niceTicks(0, 97, 5), [0, 20, 40, 60, 80, 100]);
	assert.deepStrictEqual(S.niceTicks(5, 5), [5]);
	assert.deepStrictEqual(S.niceTicks(10, 0, 5), [0, 2, 4, 6, 8, 10]);
	assert.deepStrictEqual(S.niceTicks(Number.NaN, 1), []);
	assert.deepStrictEqual(S.niceTicks(0, 1, 5), [0, 0.2, 0.4, 0.6, 0.8, 1]);
});
t('d01_linePathGapAndIsolatedPoint', () => {
	assert.strictEqual(S.linePath([[0, 1], [1, 2], [2, null], [3, 4]]), 'M0 1 L1 2 M3 4');
	assert.strictEqual(S.linePath([[0, 1]]), 'M0 1');
	assert.strictEqual(S.linePath([[0, Number.NaN], [1, 5]]), 'M1 5');
	assert.strictEqual(S.linePath([]), '');
	assert.strictEqual(S.linePath(null), '');
});
t('d02_areaPathOneClosedSubpathPerRun', () => {
	assert.strictEqual(S.areaPath([[0, 1], [1, 2], [2, null], [3, 4], [4, 5]], 10), 'M0 1 L1 2 L1 10 L0 10 Z M3 4 L4 5 L4 10 L3 10 Z');
	assert.strictEqual(S.areaPath([[0, 1]], 10), '');
});
t('d03_barRectsNegativesAndGaps', () => {
	const x = S.band([0, 1, 2], 0, 30, { padding: 0 });
	const y = S.linear(-10, 10, 20, 0);
	assert.deepStrictEqual(S.barRects([5, null, -5], { x: x, y: y, baseline: 0 }), [
		{ i: 0, x: 0, y: 5, width: 10, height: 5 },
		{ i: 2, x: 20, y: 10, width: 10, height: 5 }
	]);
});
t('d04_arcPath', () => {
	assert.strictEqual(S.arcPath(10, 10, 0, 10, 0, Math.PI / 2), 'M10 0 A10 10 0 0 1 20 10 L10 10 Z');
	const full = S.arcPath(10, 10, 0, 10, 0, 2 * Math.PI);
	assert.strictEqual(full.split('A').length, 3, full);
	assert.ok(S.arcPath(10, 10, 5, 10, 0, 1).indexOf('A5 5 0 0 0') > 0);
});
t('e01_parseSeriesIndexForms', () => {
	let s = S.parseSeries([3, 4, '5', null, 'x', 9]);
	assert.strictEqual(s.mode, 'index');
	assert.deepStrictEqual(s.points.map(p => p.v), [3, 4, 5, null, null, 9]);
	assert.strictEqual(s.valid, 4);
	assert.strictEqual(s.first, 3);
	assert.strictEqual(s.last, 9);
	assert.strictEqual(s.min, 3);
	assert.strictEqual(s.max, 9);
	assert.strictEqual(s.minIndex, 0);
	assert.strictEqual(s.maxIndex, 5);
	s = S.parseSeries('1,4,,2  7');
	assert.deepStrictEqual(s.points.map(p => p.v), [1, 4, null, 2, 7]);
	assert.strictEqual(S.parseSeries('').count, 0);
	assert.strictEqual(S.parseSeries(42).count, 0);
	assert.strictEqual(S.parseSeries({}).valid, 0);
	assert.strictEqual(S.parseSeries([null, null]).last, null);
});
t('e02_parseSeriesTimeModeSortsDedupesAndDropsBadTimes', () => {
	const s = S.parseSeries([{ t: 3, v: 30 }, { t: 1, v: 10 }, { t: 3, v: 33 }, { t: 'bad', v: 1 }, { t: 2, v: null }, 7]);
	assert.strictEqual(s.mode, 'time');
	assert.deepStrictEqual(s.points.map(p => [p.t, p.v]), [[1, 10], [2, null], [3, 33]]);
	assert.strictEqual(s.dropped, 3);
	assert.strictEqual(s.last, 33);
	const iso = S.parseSeries([{ t: '2026-01-02T00:00:00Z', v: 2 }, { t: '2026-01-01T00:00:00Z', v: 1 }]);
	assert.deepStrictEqual(iso.points.map(p => p.v), [1, 2]);
});
t('e03_parseSeriesKeepsTheMostRecentMaxPoints', () => {
	const arr = [];
	for (let i = 0; i < 500; i++) {
		arr.push(i);
	}
	let s = S.parseSeries(arr);
	assert.strictEqual(s.count, 200);
	assert.strictEqual(s.first, 300);
	assert.strictEqual(s.dropped, 300);
	s = S.parseSeries(arr, { maxPoints: 10 });
	assert.strictEqual(s.count, 10);
	assert.strictEqual(s.last, 499);
});
t('f01_summary', () => {
	const s = S.parseSeries([3, 2, 5, 9]);
	assert.strictEqual(S.summary(s, { format: String }), 'Trend, 4 points, from 3 to 9, minimum 2, maximum 9, last 9');
	assert.strictEqual(S.summary(s, { label: 'Orders' }).startsWith('Orders, 4 points'), true);
	assert.strictEqual(S.summary(S.parseSeries([]), {}), 'No data');
	assert.strictEqual(S.summary(S.parseSeries([7]), { format: String }), 'Trend, 1 point, from 7 to 7, minimum 7, maximum 7, last 7');
});
t('g01_sparklineStructure', () => {
	const n = S.sparkline(S.parseSeries([1, 3, 2, 5]), { kind: 'area', dots: true, lastDot: true, tone: 'success', title: 'T' });
	assert.strictEqual(n.tag, 'svg');
	assert.strictEqual(n.attrs.role, 'img');
	assert.ok(n.attrs['aria-label'].startsWith('Trend, 4 points'));
	assert.ok(n.attrs.class.includes('jc-svg') && n.attrs.class.includes('jc-svg-success'));
	assert.strictEqual(n.attrs.viewBox, '0 0 80 20');
	const s = S.toString(n);
	for (const c of ['jc-svg-area', 'jc-svg-line', 'jc-svg-dot', 'jc-svg-dot-min', 'jc-svg-dot-max', 'jc-svg-dot-last']) {
		assert.ok(s.indexOf(c) > 0, c);
	}
	assert.ok(S.toString(S.sparkline(S.parseSeries([1, 2]), { kind: 'bar' })).indexOf('jc-svg-bar') > 0);
	assert.ok(S.toString(S.sparkline(S.parseSeries([1, null, 2, 3]), {})).indexOf('M') > 0);
});
t('g02_sparklineSurvivesBadData', () => {
	for (const input of [[], [null], 'x', [Number.NaN, Number.NaN], [5]]) {
			assert.doesNotThrow(() => S.toString(S.sparkline(S.parseSeries(input), {})));
	}
	assert.ok(S.toString(S.sparkline(S.parseSeries([5]), {})).indexOf('jc-svg-dot') > 0);
	assert.ok(S.toString(S.sparkline(S.parseSeries([0, 10]), { min: 0, max: 10, height: 20 })).indexOf('d="M2 18 L78 2"') > 0);
	assert.strictEqual(S.sparkline(null, {}).tag, 'svg');
});
t('h01_formatNumber', () => {
	assert.strictEqual(S.formatNumber(1234.5, { locale: 'en-US' }), '1,234.5');
	assert.strictEqual(S.formatNumber(1500, { locale: 'en-US', compact: true }), '1.5K');
	assert.strictEqual(S.formatNumber(Number.NaN, {}), '–');
	assert.strictEqual(S.formatNumber(1.23456, { locale: 'en-US', digits: 2 }), '1.23');
});
t('h02_formatTime', () => {
	const t0 = Date.UTC(2026, 0, 15, 13, 5, 9);
	assert.strictEqual(S.formatTime(t0, { stepMs: 1000, locale: 'en-US' }), '13:05:09');
	assert.strictEqual(S.formatTime(t0, { stepMs: 60000, locale: 'en-US' }), '13:05');
	assert.strictEqual(S.formatTime(t0, { stepMs: 86400000, locale: 'en-US' }), 'Jan 15');
	assert.strictEqual(S.formatTime(t0, { stepMs: 40 * 86400000, locale: 'en-US' }), 'Jan 2026');
	assert.strictEqual(S.formatTime(t0, { stepMs: 400 * 86400000, locale: 'en-US' }), '2026');
	assert.strictEqual(S.formatTime('junk', {}), '–');
});
t('i01_timeTicksFixedStepsAndMonthBoundaryInUtc', () => {
	const a = Date.UTC(2026, 0, 1, 0, 0), b = Date.UTC(2026, 0, 1, 1, 0);
	assert.deepStrictEqual(S.timeTicks(a, b, 4), [0, 15, 30, 45, 60].map(m => a + m * 60000));
	const ticks = S.timeTicks(Date.UTC(2026, 0, 20), Date.UTC(2026, 3, 10), 3);
	assert.deepStrictEqual(ticks.map(x => new Date(x).toISOString()), ['2026-02-01T00:00:00.000Z', '2026-03-01T00:00:00.000Z', '2026-04-01T00:00:00.000Z']);
	assert.deepStrictEqual(S.timeTicks(Number.NaN, 1), []);
	const years = S.timeTicks(Date.UTC(2020, 5, 1), Date.UTC(2030, 5, 1), 5);
	assert.deepStrictEqual(years.map(x => new Date(x).toISOString().slice(0, 10)), ['2022-01-01', '2024-01-01', '2026-01-01', '2028-01-01', '2030-01-01']);
});
t('i02_timeTicksUnknownTimeZoneFallsBackToUtc', () => {
	const a = Date.UTC(2026, 0, 1, 0, 0), b = Date.UTC(2026, 0, 1, 1, 0);
	assert.deepStrictEqual(S.timeTicks(a, b, 4, { timeZone: 'Not/AZone' }), S.timeTicks(a, b, 4));
});
t('j01_tokens', () => {
	assert.strictEqual(S.tokens['--jc-chart-1'], '#1b6ac9');
	assert.ok(Object.isFrozen(S.tokens));
	assert.strictEqual(S.token('--jc-chart-1'), '#1b6ac9');
	assert.strictEqual(S.token('--nope'), '');
});
t('j02_tooltipWithoutDomIsInert', () => {
	assert.throws(() => S.tooltip.attach({}, 'x'), TypeError);
	assert.strictEqual(typeof S.tooltip.attach({}, () => 'x'), 'function');
});
t('k01_apiPin', () => {
	assert.deepStrictEqual(Object.keys(S).sort((a, b) => a.localeCompare(b)), ['NS', 'areaPath', 'arcPath', 'band', 'barRects', 'el', 'formatNumber', 'formatTime',
		'linePath', 'linear', 'niceTicks', 'num', 'parseSeries', 'sparkline', 'summary', 'time', 'timeTicks', 'toDom', 'toString',
		'token', 'tokens', 'tooltip', 'version'].sort((a, b) => a.localeCompare(b)));
	assert.strictEqual(typeof S.tooltip.attach, 'function');
});
t('k02_loadTwiceKeepsTheFirstInstance', () => {
	(0, eval)(src); // NOSONAR javascript:S1523 -- loads the asset under test a second time
	assert.strictEqual(globalThis.JuneauSvg, S);
});

const report = {};
for (const [name, fn] of cases) {
	try { fn(); report[name] = 'ok'; }
	catch (e) { report[name] = String(e?.message ? e.message : e); }
}
console.log(JSON.stringify(report));
