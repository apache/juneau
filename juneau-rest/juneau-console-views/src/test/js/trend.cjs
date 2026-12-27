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
 * trend.cjs - always-on Node harness for the client trend delta (JuneauViews.trend.delta), the trend tile painter
 * (JuneauViews.trend.paint) and the quick-stats strip integration of the "trend" item type.
 *
 *   Usage:  node trend.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js> <juneau-regions.js>
 *
 * Prints ONE JSON object to stdout mapping each case name to "ok" or the failure message; the Java test asserts them.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert');
const H = require(path.resolve(__dirname, 'regions-harness.cjs'));

const [svgPath, rendersPath, viewsPath, regionsPath] = process.argv.slice(2);
if (!svgPath || !rendersPath || !viewsPath || !regionsPath) {
	console.error('usage: node trend.cjs <juneau-svg.js> <juneau-renders.js> <juneau-views.js> <juneau-regions.js>');
	process.exit(2);
}

// The shim has no createElementNS; the kit's toDom needs one, so it makes a plain element with the same tag.
function withNs(env) {
	env.document.createElementNS = function (ns, tag) { return env.document.createElement(tag); };
	return env;
}

function page(withKit) {
	const loaded = H.load(rendersPath, viewsPath, regionsPath);
	withNs(loaded.env);
	if (withKit)
		vm.runInNewContext(fs.readFileSync(path.resolve(svgPath), 'utf8'), { window: loaded.env.window, console: console }, { filename: 'juneau-svg.js' }); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script
	return loaded;
}

const withKit = page(true);
const NS = withKit.NS;
const delta = (item) => NS.trend.delta(item);

function find(node, pred, out) {
	out = out || [];
	if (pred(node)) out.push(node);
	for (const c of node.childNodes || []) find(c, pred, out);
	return out;
}
const byClass = (node, cls) => find(node, (n) => n.nodeType === 1 && (' ' + (n.className || '') + ' ').includes(' ' + cls + ' '));
const textOf = (node) => node.textContent;

const cases = [];
function t(name, fn) { cases.push([name, fn]); }

function row(name, item, direction, tone, text) {
	t('a_delta_' + name, () => {
		const d = delta(item);
		assert.strictEqual(d.hasDelta, true);
		assert.strictEqual(d.direction, direction);
		assert.strictEqual(d.tone, tone);
		assert.strictEqual(d.text, text);
	});
}
function none(name, item) {
	t('a_nodelta_' + name, () => { assert.strictEqual(delta(item).hasDelta, false); });
}

row('seriesOnly', { value: 12, series: [10, 11, 12] }, 'up', 'success', '+20.0%');
row('priorOverride', { value: 12, series: [10, 11, 12], prior: 6 }, 'up', 'success', '+100.0%');
none('noPrior', { value: 12, series: [10, 12], prior: null });
row('priorZero', { value: 5, prior: 0 }, 'up', 'success', '+5');
row('bothZero', { value: 0, prior: 0 }, 'flat', 'neutral', 'no change');
row('negativePrior', { value: -50, prior: -100 }, 'up', 'success', '+50.0%');
row('flatRounding', { value: 100.02, prior: 100 }, 'flat', 'neutral', '0%');
row('polarityLower', { value: 12, prior: 10, polarity: 'lower' }, 'up', 'error', '+20.0%');
row('polarityLowerFalling', { value: 8, prior: 10, polarity: 'lower' }, 'down', 'success', '-20.0%');
row('polarityNeutral', { value: 12, prior: 10, polarity: 'neutral' }, 'up', 'neutral', '+20.0%');
row('seriesWithGaps', { series: [null, 4, null, 6] }, 'up', 'success', '+50.0%');
none('invalidPrior', { value: 5, prior: 'x' });
none('onePoint', { series: [5] });
t('a_onePointCurrent', () => { assert.strictEqual(delta({ series: [5] }).current, 5); });
t('a_noValueNoSeries', () => { assert.strictEqual(delta({}).current, null); assert.strictEqual(delta({}).hasDelta, false); });
t('a_priorValues', () => {
	assert.strictEqual(delta({ series: [null, 4, null, 6] }).prior, 4);
	assert.strictEqual(delta({ value: 12, series: [10, 11, 12], prior: 6 }).prior, 6);
});

const tile = (item) => NS.trend.paint({ id: 'rev', label: 'Revenue', ...item });

t('b01_sentenceBetter', () => {
	const el = tile({ value: 12, prior: 10 });
	assert.strictEqual(el.getAttribute('role'), 'group');
	assert.strictEqual(el.getAttribute('aria-label'), 'Revenue: 12, up 20.0 percent from 10, better');
});
t('b02_sentenceWorse', () => {
	assert.strictEqual(tile({ value: 8, prior: 10 }).getAttribute('aria-label'), 'Revenue: 8, down 20.0 percent from 10, worse');
});
t('b03_sentenceNeutralAndFlat', () => {
	assert.strictEqual(tile({ value: 12, prior: 10, polarity: 'neutral' }).getAttribute('aria-label'), 'Revenue: 12, up 20.0 percent from 10');
	assert.strictEqual(tile({ value: 0, prior: 0 }).getAttribute('aria-label'), 'Revenue: 0, no change');
	assert.strictEqual(tile({ value: 100.02, prior: 100 }).getAttribute('aria-label'), 'Revenue: 100.02, no change from 100');
});
t('b04_sentenceNoDelta', () => {
	assert.strictEqual(tile({ value: 7 }).getAttribute('aria-label'), 'Revenue: 7');
	assert.strictEqual(tile({}).getAttribute('aria-label'), 'Revenue: \u2013');
});
t('b05_glyphAndDeltaClasses', () => {
	const el = tile({ value: 12, prior: 10 });
	const delta = byClass(el, 'jc-stat-delta')[0];
	assert.ok(delta.className.includes('is-success'));
	const svg = find(delta, (n) => n.tagName === 'SVG')[0];
	assert.strictEqual(svg.getAttribute('aria-hidden'), 'true');
	assert.strictEqual(textOf(byClass(el, 'jc-stat-delta-text')[0]), '+20.0%');
	assert.strictEqual(textOf(byClass(el, 'jc-stat-delta-vs')[0]), 'vs 10');
	assert.ok(!tile({ value: 12, prior: 10, polarity: 'neutral' }).childNodes.some((c) => (c.className || '').includes('is-')));
	assert.ok(byClass(tile({ value: 8, prior: 10 }), 'jc-stat-delta')[0].className.includes('is-error'));
});
t('b06_sparklineOnlyWithTwoPoints', () => {
	assert.strictEqual(byClass(tile({ series: [1, 2, 3] }), 'jc-stat-spark').length, 1);
	assert.strictEqual(byClass(tile({ series: [1, 2, 3] }), 'jc-stat-spark')[0].getAttribute('aria-hidden'), 'true');
	assert.strictEqual(byClass(tile({ series: [5] }), 'jc-stat-spark').length, 0);
	assert.strictEqual(byClass(tile({ series: [1, 2, 3], sparkline: false }), 'jc-stat-spark').length, 0);
	assert.strictEqual(byClass(tile({ value: 3 }), 'jc-stat-spark').length, 0);
});
t('b07_valueUsesAuthorToneNotDeltaTone', () => {
	const value = byClass(tile({ value: 8, prior: 10, tone: 'warning' }), 'jc-stat-value')[0];
	assert.ok(value.className.includes('is-warning'), value.className);
	assert.ok(!byClass(tile({ value: 8, prior: 10 }), 'jc-stat-value')[0].className.includes('is-'));
});
t('b08_textOverridesValue', () => {
	assert.strictEqual(textOf(byClass(tile({ value: 1280, text: '$1.28k' }), 'jc-stat-value')[0]), '$1.28k');
});
t('b09_labelIsText', () => {
	const el = NS.trend.paint({ id: 'x', label: '<b>L</b>', value: 1 });
	assert.strictEqual(textOf(byClass(el, 'jc-stat-label')[0]), '<b>L</b>');
});
t('b10_withoutTheKitDegrades', () => {
	const bare = page(false).NS;
	const el = bare.trend.paint({ id: 'x', label: 'L', value: 5, series: [1, 2, 3] });
	assert.ok(el.className.includes('jc-stat-tile'));
	assert.strictEqual(textOf(byClass(el, 'jc-stat-value')[0]), '5');
});
t('b11_exported', () => {
	assert.ok(Object.isFrozen(NS.trend));
	assert.strictEqual(typeof NS.trend.delta, 'function');
	assert.strictEqual(typeof NS.trend.paint, 'function');
});

async function strip(items) {
	const { env, NS: ns, rec } = page(true);
	const slot = env.el('div');
	slot.id = 'slot';
	env.body.appendChild(slot);
	await Promise.resolve(ns.init.mountTableSlot(slot, {
		contractVersion: ns.SLOT_CONTRACT_VERSION, layout: 'wide',
		view: { contractVersion: ns.CONTRACT_VERSION, id: 'v', columns: [{ data: 'n', title: 'N' }] },
		quickStats: { contractVersion: '1', id: 'qs', items: items }
	}));
	return { slot: slot, rec: rec };
}

const asyncCases = [];
function ta(name, fn) { asyncCases.push([name, fn]); }

ta('c01_stripPaintsTrend', async () => {
	const { slot } = await strip([{ id: 't', type: 'trend', label: 'Revenue', value: 1 }]);
	assert.strictEqual(byClass(slot, 'jc-stat-trend').length, 1);
	assert.ok(byClass(slot, 'jc-quickstats')[0].dataset.juneauQuickstatsContract === '1');
});
ta('c02_trendWithSegmentsOrMaxThrows', async () => {
	for (const extra of [{ segments: [{ count: 1, label: 'a' }] }, { max: 10 }]) {
		const { slot, rec } = await strip([{ id: 't', type: 'trend', label: 'Revenue', value: 1, ...extra }]);
		assert.ok(rec.errorsMatching('does not match its shape').length >= 1);
		assert.strictEqual(byClass(slot, 'jc-stat-trend').length, 0);
	}
});
ta('c03_trendNeedsLabel', async () => {
	const { rec } = await strip([{ id: 't', type: 'trend', value: 1 }]);
	assert.ok(rec.errorsMatching('is malformed').length >= 1);
});
ta('c04_bogusTypeStillThrows', async () => {
	const { rec } = await strip([{ id: 't', type: 'bogus', label: 'x' }]);
	assert.ok(rec.errorsMatching('unknown item type').length >= 1);
});

(async function () {
	const report = {};
	for (const [name, fn] of cases) {
		try { fn(); report[name] = 'ok'; }
		catch (e) { report[name] = String(e?.message ? e.message : e); }
	}
	for (const [name, fn] of asyncCases) {
		try { await fn(); report[name] = 'ok'; } // NOSONAR javascript:S4822 -- the harness records each failure by name
		catch (e) { report[name] = String(e?.message ? e.message : e); }
	}
	console.log(JSON.stringify(report));
})();
