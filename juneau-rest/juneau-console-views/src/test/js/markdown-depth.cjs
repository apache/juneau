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
 * markdown-depth.cjs - always-on Node harness for the markdown painter's rebuild-depth cap.  A parsed tree nested far
 * beyond any real document must be copied only down to the cap, without exhausting the call stack.  Every assertion
 * lives in the Java test.
 *
 *   Usage: node markdown-depth.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const [rendersJsPath, viewsJsPath] = process.argv.slice(2);
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node markdown-depth.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const DEEP_N = 20000;
const env = makeEnv();

// A stand-in parser that returns a body holding DEEP_N nested blockquotes (built iteratively, so the harness itself
// does not recurse) with one text leaf at the bottom.
env.window.DOMParser = function () { /* stub */ };
env.window.DOMParser.prototype.parseFromString = function () {
	const body = env.document.createElement('body');
	let cur = body;
	for (let i = 0; i < DEEP_N; i++) {
		const n = env.document.createElement('blockquote');
		cur.appendChild(n);
		cur = n;
	}
	cur.appendChild(env.document.createTextNode('leaf'));
	return { body: body };
};

const { I } = loadViews(rendersJsPath, viewsJsPath, env);

function maxElementDepth(root) {
	let best = 0;
	const stack = [[root, 0]];
	while (stack.length) {
		const [n, d] = stack.pop();
		best = Math.max(best, d);
		for (const c of n.childNodes) { if (c.nodeType === 1) { stack.push([c, d + 1]); } }
	}
	return best;
}

const slot = env.document.createElement('div');
const out = {};
try {
	I.fillMarkdownSlot(slot, '<blockquote>x');
	out.threw = false;
} catch (e) { // NOSONAR javascript:S2486 -- the outcome is recorded and asserted on
	out.threw = true;
}
out.depth = maxElementDepth(slot);
out.dropped = out.depth < DEEP_N;
process.stdout.write(JSON.stringify(out));
