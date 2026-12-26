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
 * colayout-pure.cjs - always-on Node harness for the pure column layout logic in juneau-colayout.js: frozen offsets,
 * the frozen-width cap, width clamping, auto-fit, keyboard resize and the responsive priority plan.
 *
 *   Usage:  node colayout-pure.cjs <path-to-juneau-colayout.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const path = require('node:path');
const { loadScripts } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const js = process.argv[2];
if (!js) {
	console.error('usage: node colayout-pure.cjs <juneau-colayout.js>');
	process.exit(2);
}

const { NS } = loadScripts([js]);
const L = NS.colayout;
const report = {};
const cols = function () {
	return [{ key: 'id' }, { key: 'a', priority: 2 }, { key: 'b', priority: 3 }, { key: 'c', priority: 3 }, { key: 'd', priority: 1 }];
};
const w = { id: 100, a: 100, b: 100, c: 100, d: 100 };
const plan = function (region, frozen, opts) { return L.collapsePlan(cols(), w, region, frozen || [], opts).collapsed.join('+'); };

report.a1_offsets = [L.frozenOffsets([30, 100, 80], 3).join(','), L.frozenOffsets([30, 100, 80], 2).join(','), L.frozenOffsets([30], 0).length, L.frozenOffsets([30], 5).join(',')];
report.a2_effectiveFrozen = [
	L.effectiveFrozen([20, 100, 100], 3, 1000), L.effectiveFrozen([20, 100, 100], 3, 400),
	L.effectiveFrozen([20, 100, 100], 3, 240), L.effectiveFrozen([20, 100, 100], 3, 100),
	L.effectiveFrozen([20, 100, 100], 1, 1000), L.effectiveFrozen([20, 100, 100], 3, 0), L.effectiveFrozen([20, 100], 0, 1000)];
report.a3_effectiveFrozenCap8 = L.effectiveFrozen([10, 10, 10, 10, 10, 10, 10, 10, 10, 10], 10, 10000);

report.b1_clamp = [L.clampWidth(10, 48, 300), L.clampWidth(500, 48, 300), L.clampWidth(120.4, 48, 300), L.clampWidth(10), L.clampWidth(900, 48), L.clampWidth('x', 60, 300)];
report.b2_clampMaxBelowMin = L.clampWidth(10, 80, 50);
report.b3_autoFit = [L.autoFitWidth(200, 48, 300), L.autoFitWidth(900, 48), L.autoFitWidth(900, 48, 300), L.autoFitWidth(5, 48), L.autoFitWidth(undefined, 48)];
report.b4_keyboard = [
	L.keyboardWidth('ArrowRight', false, false, 100, 48, 300), L.keyboardWidth('ArrowLeft', false, false, 100, 48, 300),
	L.keyboardWidth('ArrowRight', true, false, 100, 48, 300), L.keyboardWidth('ArrowLeft', false, true, 100, 48, 300),
	L.keyboardWidth('Home', false, false, 100, 60, 300), L.keyboardWidth('ArrowLeft', true, false, 60, 48, 300), L.keyboardWidth('x', false, false, 100, 48, 300)];

report.c1_priorities = L.resolvePriorities([{ key: 'a' }, { key: 'b' }, { key: 'c', priority: 7 }, { key: 'd', priority: 0 }]).join(',');
report.c2_fits = plan(1000);
report.c3_foldsByPriorityThenLater = [plan(450), plan(350), plan(250), plan(150)];
report.c4_neverFirstNeverPriority1 = plan(10);
report.c5_frozenKeepsColumn = plan(450, ['b']);
report.c6_reserved = plan(450, [], { reserved: 60 });
report.c7_hysteresis = [
	plan(515, [], { previous: ['b', 'c'] }), plan(530, [], { previous: ['b', 'c'] }),
	plan(316, [], { previous: ['b', 'c'] }), plan(300, [], { previous: ['b', 'c'] })];
report.c8_previousIneligibleDropped = plan(1000, [], { previous: ['id', 'd', 'zz'] });
report.c9_unknownRegion = plan(0);
report.c10_stableRepeat = (function () {
	const first = L.collapsePlan(cols(), w, 450, [], {}).collapsed;
	return L.collapsePlan(cols(), w, 450, [], { previous: first }).collapsed.join('+') === first.join('+');
})();
report.c11_noMutation = (function () {
	const c = cols();
	L.collapsePlan(c, w, 300, [], {});
	return JSON.stringify(c) === JSON.stringify(cols());
})();
report.d1_frozenApi = Object.isFrozen(L);

console.log(JSON.stringify(report));
