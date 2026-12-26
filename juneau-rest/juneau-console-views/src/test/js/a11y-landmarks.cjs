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
 * a11y-landmarks.cjs - dependency-free Node harness that mounts each contract in A11Y_FIXTURES (a JSON array of
 * {name, contract, templates?}, where templates is an optional list of {kind: card|slot, id, html}) in the real juneau-console.js shell and reports the landmarks it rendered, in document order, as
 * the same tokens PageContractAssert#predictedLandmarks() produces: banner, navigation:<label>, main, contentinfo.
 * The comparison lives in A11yLandmarkPrediction_Test.
 *
 *   Usage:  A11Y_FIXTURES='[...]' node a11y-landmarks.cjs <juneau-console.js>
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { makeConsoleEnv } = require(path.join(__dirname, 'console-dom-shim.cjs'));

const shellPath = process.argv[2];
if (!shellPath || !process.env.A11Y_FIXTURES) {
	console.error('usage: A11Y_FIXTURES=<json> node a11y-landmarks.cjs <juneau-console.js>');
	process.exit(2);
}
const shellSrc = fs.readFileSync(shellPath, 'utf8');
const fixtures = JSON.parse(process.env.A11Y_FIXTURES);

function load() {
	const env = makeConsoleEnv({});
	const doc = env.document;
	doc.readyState = 'loading';
	const errors = [];
	const sandbox = {
		window: env.window, document: doc,
		console: { error: m => errors.push(String(m)), log: () => {}, warn: () => {} },
		URLSearchParams: env.window.URLSearchParams, CustomEvent: env.window.CustomEvent,
		WeakSet, Map, Set, Promise, JSON, Object, Array, Error, TypeError, String, AbortController,
		localStorage: { getItem: () => null, setItem: () => {}, removeItem: () => {} },
		fetch: () => Promise.reject(new Error('no fetch in harness')),
		setTimeout: fn => fn(), clearTimeout: () => {},
		setInterval: () => 0, clearInterval: () => {}
	};
	env.window.window = env.window;
	env.window.document = doc;
	vm.runInNewContext(shellSrc, sandbox, { filename: 'juneau-console.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	return { doc, errors, JC: sandbox.window.JuneauConsole };
}

const SECTIONING = new Set(['main', 'article', 'section', 'aside']);

/** Walks the rendered tree. A header/footer nested in sectioning content is not a landmark; hidden subtrees are skipped. */
function landmarks(node, out, scoped) {
	for (const c of node.childNodes || []) {
		if (!c?.tagName) continue;
		const tag = c.tagName.toLowerCase();
		const attr = n => (c.getAttribute ? c.getAttribute(n) : null);
		if (c.hidden === true || attr('hidden') != null || attr('aria-hidden') === 'true') continue;
		const role = attr('role');
		if (role === 'banner' || (tag === 'header' && !scoped && !role)) out.push('banner');
		else if (tag === 'nav' || role === 'navigation') out.push('navigation:' + (attr('aria-label') || ''));
		else if (tag === 'main' || role === 'main') out.push('main');
		else if (role === 'contentinfo' || (tag === 'footer' && !scoped && !role)) out.push('contentinfo');
		landmarks(c, out, scoped || SECTIONING.has(tag) || role === 'main');
	}
	return out;
}

const results = fixtures.map(f => {
	const r = load();
	let threw = null;
	for (const t of f.templates || []) {
		const el = r.doc.createElement('template');
		el.setAttribute(t.kind === 'slot' ? 'data-slot' : 'data-card', t.id);
		el.innerHTML = t.html;
		r.doc.body.appendChild(el);
	}
	try {
		r.JC.mount(f.contract, { root: r.doc.body, document: r.doc });
	} catch (e) {
		threw = String(e?.message || e);
	}
	return { name: f.name, threw, errors: r.errors, landmarks: landmarks(r.doc.body, []) };
});

process.stdout.write(JSON.stringify({ results }));
