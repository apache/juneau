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
/*
 * timeline.cjs - always-on Node harness for the timeline client.  Paints a feed through a stubbed fetch and a stub
 * HTML parser holding hostile markup, then reports what ended up in the DOM.  Every assertion lives in the Java test.
 *
 *   Usage: node timeline.cjs <juneau-renders.js> <juneau-views.js>
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews, jsonResponse } = require(path.join(__dirname, 'views-dom-shim.cjs'));

const [rendersJsPath, viewsJsPath] = process.argv.slice(2);
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node timeline.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const env = makeEnv();
const doc = env.document;

// A stand-in parser: whatever the entry body says, the "parsed" tree holds a paragraph, a list, a script, an image
// with a handler and two links (one unsafe).
env.window.DOMParser = function () { /* stub */ };
env.window.DOMParser.prototype.parseFromString = function () {
	const body = doc.createElement('body');
	function add(parent, tag, text, attrs) {
		const n = doc.createElement(tag);
		if (text != null) n.appendChild(doc.createTextNode(text));
		for (const k of Object.keys(attrs || {})) n.setAttribute(k, attrs[k]);
		parent.appendChild(n);
		return n;
	}
	const p = add(body, 'p', 'hello ');
	add(p, 'strong', 'bold');
	add(p, 'a', 'good', { href: '/console/deals/12/summary' });
	add(p, 'a', 'bad', { href: 'javascript:alert(1)' });
	add(body, 'script', 'alert(1)');
	add(body, 'img', null, { src: 'x', onerror: 'alert(1)' });
	const ul = add(body, 'ul');
	add(ul, 'li', 'one');
	return { body: body };
};

const { I, NS } = loadViews(rendersJsPath, viewsJsPath, env);

const requests = [];
const now = new Date();
const iso = function (daysAgo) { return new Date(now.getTime() - daysAgo * 86400000).toISOString(); };
const pages = [
	{ entries: [
		{ id: 'a3', at: iso(0), kind: 'NOTE', title: '<b>Tom</b> <script>x</script>', actor: 'ann', bodyHtml: '<p>ignored by stub</p>', href: '/console/activities/3' },
		{ id: 'a2', at: iso(0.01), kind: 'TASK', title: 'Call back', actor: 'bob', dueAt: iso(2), done: false,
			actions: [{ id: 'done', label: 'Mark done', endpoint: '/console/activities/2/complete', method: 'POST' }] }
	], hasMore: true, total: 4 },
	{ entries: [
		{ id: 'a1', at: iso(3), kind: 'CHANGE', title: 'Stage changed', source: { label: 'Deal 12', href: '/console/deals/12' } },
		{ id: 'a0', at: iso(3.1), kind: 'CALL', title: 'Intro call' }
	], hasMore: false }
];
env.setFetch(function (url) {
	requests.push(String(url));
	const u = String(url);
	const page = u.includes('before=') ? pages[1] : pages[0];
	return Promise.resolve(jsonResponse(page));
});

const def = {
	endpoint: '/console/deals/{id}/activities/timeline', pageSize: 2, filterChips: true,
	kinds: [{ id: 'NOTE', icon: 'note' }, { id: 'TASK', tone: 'warning' }, { id: 'CALL' }, { id: 'CHANGE', compact: true }]
};

function tick() { return new Promise(function (r) { setImmediate(r); }); }
async function settle() { for (let i = 0; i < 6; i++) { await tick(); } }

function count(root, sel) { return root.querySelectorAll(sel).length; }

(async function main() {
	const out = {};
	out.kindsHasTimeline = I.detailTabKinds.includes('timeline');
	out.hasPopulateTab = typeof I.populateTab === 'function';
	out.hasApi = typeof I.initTimelines === 'function';

	const host = doc.createElement('div');
	doc.body.appendChild(host);
	await I.paintTimeline(host, def, '12', null);
	await settle();
	out.firstUrl = requests[0];
	out.entriesAfterFirst = count(host, '.juneau-view-timeline-entry');
	out.dayGroups = count(host, '.juneau-view-timeline-day');
	out.chipCount = count(host, '.juneau-view-timeline-chip');
	out.olderVisible = host.querySelector('.juneau-view-timeline-older').hidden === false;
	out.scripts = count(host, 'script');
	out.imgs = count(host, 'img');
	out.badHrefs = host.querySelectorAll('a').filter(function (a) { return /^javascript:/i.test(a.getAttribute('href') || ''); }).length;
	out.goodLinkRel = host.querySelectorAll('.juneau-view-timeline-body').some(function (b) {
		return b.querySelectorAll('a').some(function (a) { return a.getAttribute('rel') === 'noopener noreferrer'; });
	});
	out.firstTitleText = host.querySelector('.juneau-view-timeline-title').textContent;
	out.overdue = count(host, '.juneau-view-timeline-overdue');
	out.actionButtons = count(host, '.juneau-view-timeline-action');

	host.querySelector('.juneau-view-timeline-older').click();
	await settle();
	out.olderUrl = requests[1];
	out.entriesAfterOlder = count(host, '.juneau-view-timeline-entry');
	out.olderHiddenAfter = host.querySelector('.juneau-view-timeline-older').hidden === true;
	out.compactBodies = host.querySelectorAll('.juneau-view-timeline-entry').filter(function (e) {
		return e.className.split(' ').includes('is-compact') && e.querySelector('.juneau-view-timeline-body');
	}).length;

	const chips = host.querySelectorAll('.juneau-view-timeline-chip');
	chips[2].click();   // TASK
	await settle();
	out.filterUrl = requests.at(-1);
	out.pressed = host.querySelectorAll('.juneau-view-timeline-chip').filter(function (c) { return c.getAttribute('aria-pressed') === 'true'; }).length;

	// A feed with no endpoint reports an error instead of fetching.
	const bad = doc.createElement('div');
	const before = requests.length;
	await I.paintTimeline(bad, { endpoint: 'https://elsewhere.example/x', kinds: [] }, null, null);
	out.badEndpointFetched = requests.length !== before;
	out.badEndpointStatus = count(bad, '[role="status"]') > 0;

	process.stdout.write(JSON.stringify(out));
})().catch(function (e) { console.error(e?.stack || e); process.exit(1); });
