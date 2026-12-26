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
 * init-settle.cjs - always-on Node harness for initTable's settle path.  A table whose first init step throws must end as a
 * rejected promise that clears the pending marker and the cached promise, and a second call while the first is pending
 * must share the first promise.  Every assertion lives in the Java test.
 *
 *   Usage: node init-settle.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const [rendersJsPath, viewsJsPath] = process.argv.slice(2);
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node init-settle.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const env = makeEnv();
const { NS } = loadViews(rendersJsPath, viewsJsPath, env);

// A table whose view id cannot be read: beginInitTable throws on its first statement.
const store = {};
const dataset = new Proxy(store, {
	get(t, k) { if (k === 'juneauView') { throw new Error('boom'); } return t[k]; },
	set(t, k, v) { t[k] = v; return true; },
	deleteProperty(t, k) { delete t[k]; return true; }
});
const table = { dataset: dataset, __juneauInitPromise: null };

const out = {};
(async function () {
	const first = NS.init.initTable(table);
	out.pendingWhileRunning = store.juneauInitPending === '1';
	out.sharedWhilePending = NS.init.initTable(table) === first;
	try {
		await first;
		out.rejected = false;
	} catch (e) {
		out.rejected = true;
		out.message = String(e?.message);
	}
	out.pendingCleared = !('juneauInitPending' in store);
	out.promiseCleared = table.__juneauInitPromise === null;
	console.log(JSON.stringify(out));
})();
