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
 * colayout-config-blob.cjs - always-on Node harness for the optional width and frozen facets of the View Settings blob in
 * juneau-config.js: round trip, tolerance of blobs without the facets, dropping of invalid values, widths for hidden
 * columns, embedding in a saved-filter entry, and the blob size.
 *
 *   Usage:  node colayout-config-blob.cjs <path-to-juneau-config.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const configJsPath = process.argv[2];
if (!configJsPath) {
	console.error('usage: node colayout-config-blob.cjs <juneau-config.js>');
	process.exit(2);
}

const source = fs.readFileSync(path.resolve(configJsPath), 'utf8');
const window = {};
vm.runInNewContext(source, { window: window, console: console }, { filename: 'juneau-config.js' }); // NOSONAR javascript:S1523 -- harness evaluates the module's own bundled script, a fixed local file

const C = window.JuneauViews.config;
const out = {};
const catalog = [{ data: 'a', title: 'A' }, { data: 'b', title: 'B' }, { data: 'c', title: 'C' }];

const d0 = C.defaultDraftFromCatalog(catalog, []);
out.defaults = JSON.stringify(d0.widths) + '|' + d0.frozen;

const draft = C.defaultDraftFromCatalog(catalog, []);
draft.widths = { a: 120.4, b: 200 };
draft.frozen = 2;
const blob = C.viewSettingsFromDraft(draft);
out.blob = JSON.stringify(blob.widths) + '|' + blob.frozen + '|' + blob.schemaVersion;

const back = C.draftFromViewSettings(catalog, structuredClone(blob), []);
out.roundTrip = JSON.stringify(back.widths) + '|' + back.frozen;

const legacy = { schemaVersion: 2, visible: ['a', 'b'], order: ['a', 'b', 'c'], labels: {}, formats: {}, search: [], sort: [], options: {} };
const lb = C.draftFromViewSettings(catalog, legacy, []);
out.legacy = JSON.stringify(lb.widths) + '|' + lb.frozen + '|' + lb.visible.join('+');

const bad = { ...legacy, widths: { a: 'wide', b: -5, c: 90, d: Number.NaN, e: null }, frozen: 'two' };
const bb = C.draftFromViewSettings(catalog, bad, []);
out.invalid = JSON.stringify(bb.widths) + '|' + bb.frozen;

const badShape = { ...legacy, widths: [1, 2], frozen: -3 };
const bs = C.draftFromViewSettings(catalog, badShape, []);
out.invalidShape = JSON.stringify(bs.widths) + '|' + bs.frozen;
out.fractionalFrozen = C.draftFromViewSettings(catalog, { ...legacy, frozen: 1.5 }, []).frozen;
out.frozenZero = C.draftFromViewSettings(catalog, { ...legacy, frozen: 0 }, []).frozen;

const hidden = { ...legacy, visible: ['a'], widths: { b: 150, zz: 77 } };
const hb = C.draftFromViewSettings(catalog, hidden, []);
out.hiddenKeysKept = JSON.stringify(hb.widths);

const d1 = C.defaultDraftFromCatalog(catalog, []);
const d2 = C.defaultDraftFromCatalog(catalog, []);
d2.widths = { a: 100 };
const d3 = C.defaultDraftFromCatalog(catalog, []);
d3.frozen = 1;
const snap = C.snapshotDraft;
out.dirtyDistinguishes = (snap(d1) !== snap(d2)) + ',' + (snap(d1) !== snap(d3)) + ',' + (snap(d1) === snap(C.defaultDraftFromCatalog(catalog, [])));

const entry = C.captureFilterEntry('Layout', { search: '', columns: {}, sort: [], view: blob, options: {} }, null);
const ser = C.deserializeFilterEntry(JSON.stringify(C.serializeFilterEntry(entry)));
out.entryEmbeds = JSON.stringify(ser.view.widths) + '|' + ser.view.frozen;

const many = C.defaultDraftFromCatalog(catalog, []);
many.widths = {};
for (let i = 0; i < 40; i++) { many.widths['column' + i] = 100 + i; }
many.frozen = 3;
out.blobBytes = JSON.stringify(C.viewSettingsFromDraft(many)).length < 65536;

const dsv = C.deserializeSavedView(JSON.stringify({ ...legacy, widths: { a: 50, b: 'x' }, frozen: 1 }));
out.deserialize = JSON.stringify(dsv.widths) + '|' + dsv.frozen;

console.log(JSON.stringify(out));
