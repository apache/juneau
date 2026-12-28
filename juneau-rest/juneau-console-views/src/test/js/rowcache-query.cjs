/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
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
 * rowcache-query.cjs - always-on Node parity harness for the juneau-rowcache.js query engine.
 *
 * Loads the served juneau-search.js and juneau-rowcache.js assets into one vm sandbox, then runs the shared
 * rowcache-corpus.json corpus that RowCacheCorpus_Test pins against the server-side engine.  Every case expands its
 * request shorthand into a DataTables request exactly as the Java side does, and the browser engine must return the
 * same row ids and recordsFiltered, or return null where the corpus marks the request "fallback" (so the server
 * answers it).
 *
 *   Usage:  node rowcache-query.cjs <juneau-search.js> <juneau-rowcache.js> <rowcache-corpus.json>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');

const [searchPath, rowcachePath, corpusPath] = process.argv.slice(2);
if (!searchPath || !rowcachePath || !corpusPath) {
	console.error('usage: node rowcache-query.cjs <juneau-search.js> <juneau-rowcache.js> <rowcache-corpus.json>');
	process.exit(2);
}

const context = vm.createContext({ window: {} });
for (const [path, name] of [[searchPath, 'juneau-search.js'], [rowcachePath, 'juneau-rowcache.js']])
	vm.runInContext(fs.readFileSync(path, 'utf8'), context, { filename: name }); // NOSONAR javascript:S1523 -- harness evaluates the module's own bundled script, a fixed local file
const RC = context.window.JuneauViews?.rowCache;
if (!RC || typeof RC.createEngine !== 'function') {
	console.error('juneau-rowcache.js did not publish window.JuneauViews.rowCache');
	process.exit(1);
}

const corpus = JSON.parse(fs.readFileSync(corpusPath, 'utf8'));
const columns = corpus.columns.map(c => ({ key: c.key, type: c.type.toLowerCase() }));
const report = {};
const failures = [];

function toRequest(req) {
	const keys = corpus.columns.map(c => c.key);
	const colSearch = req.columns || {};
	for (const k of Object.keys(colSearch))
		if (!keys.includes(k))
			keys.push(k);
	const notOrderable = req.notOrderable || [];
	return {
		draw: 1,
		start: req.start ?? 0,
		length: req.length ?? -1,
		search: { value: req.global ?? '' },
		columns: keys.map(k => ({ data: k, searchable: true, orderable: !notOrderable.includes(k), search: { value: colSearch[k] ?? '' } })),
		order: (req.order || []).map(o => ({ column: keys.indexOf(o[0]), dir: o[1] }))
	};
}

for (const kase of corpus.cases) {
	const engine = RC.createEngine(columns, corpus.rowIdField);
	engine.load(structuredClone(corpus.rows));
	let pass;
	let detail;
	try {
		const r = engine.query(toRequest(kase.request), 0);
		if (kase.fallback) {
			pass = r === null;
			detail = r;
		} else {
			const ids = r === null ? null : r.data.map(x => x[corpus.rowIdField]);
			pass = r !== null && JSON.stringify(ids) === JSON.stringify(kase.ids)
				&& r.recordsFiltered === kase.filtered && r.recordsTotal === corpus.rows.length;
			detail = { ids, filtered: r?.recordsFiltered };
		}
	} catch (e) {
		pass = false;
		detail = String(e?.stack || e);
	}
	report[kase.id] = pass;
	if (!pass)
		failures.push({ id: kase.id, got: detail, want: kase.fallback ? 'fallback' : kase.ids });
}

// $me resolves against the viewer fact: it matches like the literal id, a different viewer matches its own rows, and with no viewer the
// engine declines the request so the server answers it (and rejects it).
{
	const engine = RC.createEngine(columns, corpus.rowIdField);
	engine.load(structuredClone(corpus.rows));
	const ask = (expr) => engine.query(toRequest({ columns: { name: expr } }), 0);
	const ids = (r) => (r === null ? null : r.data.map(x => x[corpus.rowIdField]));
	context.window.JuneauConsole = { contract: () => ({ facts: { viewer: { id: 'alpha' } } }) };
	const literal = ids(ask('$eqic(alpha)'));
	report.viewerMatchesLiteral = literal !== null && literal.length > 0 && JSON.stringify(ids(ask('$eqic($me)'))) === JSON.stringify(literal);
	context.window.JuneauConsole = { contract: () => ({ facts: { viewer: { id: 'Bravo' } } }) };
	report.viewerFollowsTheViewer = JSON.stringify(ids(ask('$eqic($me)'))) === JSON.stringify(ids(ask('$eqic(Bravo)'))) && ids(ask('$eqic($me)')).length > 0;
	context.window.JuneauConsole = { contract: () => ({ facts: {} }) };
	report.noViewerFallsBack = ask('$eqic($me)') === null;
	delete context.window.JuneauConsole;
}

report.caseCount = corpus.cases.length;
report.allPass = failures.length === 0;
report.failures = failures;
console.log(JSON.stringify(report));
