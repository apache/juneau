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
 * viewer-token.cjs - Node parity harness for the $me token in juneau-search.js.
 *
 * Runs the shared viewer-token-corpus.json through search.resolveViewer and emits one flag per case id, plus a
 * compile() check that the viewer option reaches the parser.  ViewerToken_Parity_Test runs the same corpus through
 * the Java resolver.
 *
 *   Usage:  node viewer-token.cjs <juneau-search.js> <viewer-token-corpus.json>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');

const context = vm.createContext({ window: {} });
vm.runInContext(fs.readFileSync(process.argv[2], 'utf8'), context, { filename: 'juneau-search.js' }); // NOSONAR javascript:S1523 -- harness evaluates the module's own bundled script, a fixed local file
const S = context.window.JuneauViews?.search;
if (!S || typeof S.resolveViewer !== 'function') {
	console.error('juneau-search.js did not publish search.resolveViewer');
	process.exit(1);
}
const cases = JSON.parse(fs.readFileSync(process.argv[3], 'utf8'));

const report = { caseCount: cases.length, failures: [] };
for (const c of cases) {
	let ok;
	try {
		const out = S.resolveViewer(c.expr, c.viewer);
		ok = c.error === undefined && out === c.expected;
		if (!ok) report.failures.push(c.id + ': got ' + JSON.stringify(out));
	} catch (e) {
		ok = c.error !== undefined && e.code === c.error;
		if (!ok) report.failures.push(c.id + ': threw ' + e.code + ' ' + e.message);
	}
	report[c.id] = ok;
}

// compile() resolves with the viewer option and keeps the unresolved text.
const withViewer = S.compile('$eq($me)', 'text', { viewer: 'rep01' });
report.compileWithViewer = withViewer.ok === true && withViewer.raw === '$eq($me)';
const noViewer = S.compile('$eq($me)', 'text', {});
report.compileWithoutViewer = noViewer.ok === false && noViewer.error?.code === 'UNKNOWN_VIEWER';
report.allPass = report.failures.length === 0 && report.compileWithViewer && report.compileWithoutViewer;
console.log(JSON.stringify(report));
