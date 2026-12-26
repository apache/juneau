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
 * grid-nextcell.cjs - always-on Node harness for the pure keyboard-grid logic in juneau-grid.js: cell movement,
 * row range extension and the key map.
 *
 *   Usage:  node grid-nextcell.cjs <path-to-juneau-grid.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const path = require('node:path');
const { loadScripts } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const gridJs = process.argv[2];
if (!gridJs) {
	console.error('usage: node grid-nextcell.cjs <juneau-grid.js>');
	process.exit(2);
}

const { NS } = loadScripts([gridJs]);
const G = NS.grid;
const D = { rows: 4, cols: 3, headerRows: 1 };   // row 0 is the header, rows 1..3 are body rows
const t = function (key, mods, r, c, dims) {
	const o = G.nextCell(key, mods, { r: r, c: c }, dims || D);
	return o === null ? null : o.r + ',' + o.c + ',' + (o.page || '-');
};
const report = {};

report.a1_arrows = [t('ArrowDown', {}, 1, 1), t('ArrowUp', {}, 2, 1), t('ArrowRight', {}, 1, 1), t('ArrowLeft', {}, 1, 1)];
report.a2_noWrap = [t('ArrowUp', {}, 0, 1), t('ArrowDown', {}, 3, 1), t('ArrowLeft', {}, 1, 0), t('ArrowRight', {}, 1, 2)];
report.a3_homeEnd = [t('Home', {}, 2, 2), t('End', {}, 2, 0)];
report.a4_ctrlHomeEnd = [t('Home', { ctrl: true }, 2, 2), t('End', { ctrl: true }, 1, 0)];
report.a5_paging = [t('PageUp', {}, 3, 2), t('PageDown', {}, 3, 1)];
report.a6_pagingHeaderRows2 = t('PageDown', {}, 3, 1, { rows: 5, cols: 3, headerRows: 2 });
report.a7_headerReachable = t('ArrowUp', {}, 1, 2);
report.a8_unhandled = [t('a', {}, 1, 1), t('Tab', {}, 1, 1), t('ArrowDown', { alt: true }, 1, 1), t('ArrowDown', { meta: true }, 1, 1),
	t('ArrowDown', { shift: true }, 1, 1), t('ArrowDown', { ctrl: true }, 1, 1), t('Enter', {}, 1, 1)];
report.a9_empty = [t('ArrowDown', {}, 0, 0, { rows: 0, cols: 0, headerRows: 0 }), t('x', {}, 0, 0, { rows: 0, cols: 0, headerRows: 0 })];
report.a10_clamps = t('ArrowDown', {}, 99, 99);
report.a11_noBodyRows = t('PageDown', {}, 0, 1, { rows: 1, cols: 3, headerRows: 1 });
report.a12_defaultHeaderRows = t('PageDown', {}, 2, 0, { rows: 4, cols: 3 });

report.b1_range = [G.rangeBetween(2, 5), G.rangeBetween(5, 2), G.rangeBetween(3, 3)];

report.c1_keymapIds = G.KEYMAP.map(function (k) { return k.id; });
report.c2_keymapFrozen = Object.isFrozen(G.KEYMAP);
report.c3_keymapNeeds = G.KEYMAP.filter(function (k) { return k.needs; }).map(function (k) { return k.id + ':' + k.needs; });
report.c4_keymapShape = G.KEYMAP.every(function (k) { return k.id && Array.isArray(k.keys) && k.keys.length > 0 && typeof k.label === 'string'; });

const P = G.primaryAction;
report.d1_header = [P({ header: true, sortable: true }), P({ header: true, sortable: true, shift: true }), P({ header: true, sortable: false }),
	P({ header: true, kind: 'select' })];
report.d2_synthetic = [P({ kind: 'detail' }), P({ kind: 'select' }), P({ kind: 'actions' })];
report.d3_data = [P({ kind: 'data', controls: 1 }), P({ kind: 'data', controls: 2, editable: true }), P({ kind: 'data', controls: 0, editable: true }),
	P({ kind: 'data', controls: 0, hasDetail: true }), P({ kind: 'data', controls: 3 }), P({ kind: 'data', controls: 0 })];
report.d4_ghost = [P({ kind: 'detail', ghost: true }), P({ header: true, sortable: true, ghost: true })];
report.d5_nullSafe = P(null);

console.log(JSON.stringify(report));
