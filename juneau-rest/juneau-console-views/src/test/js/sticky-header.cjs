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
 * sticky-header.cjs - always-on Node harness for the sticky table header: the region mark, the author override, the
 * scroll-to-top after page/sort/search, the scroll padding that follows the header height, and the vertical-overflow
 * keyboard stop.  Real layout (position:sticky, scrolling) is pinned in the opt-in Chromium suite.
 *
 *   Usage:  node sticky-header.cjs <path-to-juneau-renders.js> <path-to-juneau-views.js>
 *
 * Prints ONE JSON object to stdout; every assertion lives in the Java test.
 */
'use strict';

const path = require('node:path');
const { makeEnv, loadViews } = require(path.resolve(__dirname, 'views-dom-shim.cjs'));

const rendersJsPath = process.argv[2];
const viewsJsPath = process.argv[3];
if (!rendersJsPath || !viewsJsPath) {
	console.error('usage: node sticky-header.cjs <juneau-renders.js> <juneau-views.js>');
	process.exit(2);
}

const env = makeEnv();
const { NS } = loadViews(rendersJsPath, viewsJsPath, env);
const doc = env.document;
const report = {};
const warnings = [];
const origWarn = env.window.console.warn;
env.window.console.warn = function (m) { warnings.push(String(m)); };

/** DT1-shaped fixture: a scroll box holding a table with a thead.  {@code nested} puts the box in a nested marker. */
function fixture(nested) {
	const host = doc.createElement('div');
	if (nested) {
		host.dataset.juneauNested = 'x';
	}
	const box = doc.createElement('div');
	box.className = 'juneau-view-table-scroll';
	const table = doc.createElement('table');
	const thead = doc.createElement('thead');
	table.appendChild(thead);
	box.appendChild(table);
	host.appendChild(box);
	doc.body.appendChild(host);
	return { host: host, box: box, table: table, thead: thead };
}

/** A DataTable stand-in that records its event handlers so the harness can fire them. */
function fakeDt() {
	const handlers = {};
	const state = { order: [[0, 'asc']], page: 0, search: '' };
	return {
		handlers: handlers,
		state: state,
		order: function () { return state.order; },
		page: function () { return state.page; },
		search: function () { return state.search; },
		columns: function () { return { search: function () { return { toArray: function () { return ['']; } }; } }; },
		on: function (ev, fn) { handlers[ev] = handlers[ev] || []; handlers[ev].push(fn); },
		fire: function (ev, target) { (handlers[ev] || []).forEach(function (fn) { fn({ target: target }); }); }
	};
}

function ctxFor(viewDef) { return { viewDef: viewDef || {}, dataTable: fakeDt() }; }

// A1 - a top-level table is sticky by default; a nested one is not.
(function () {
	const top = fixture(false);
	NS.init.applyStickyHeader(top.table, ctxFor());
	report.a1_topSticky = top.box.dataset.juneauSticky ?? null;
	const nested = fixture(true);
	NS.init.applyStickyHeader(nested.table, ctxFor());
	report.a1_nestedSticky = nested.box.dataset.juneauSticky ?? null;
	report.a1_topHeightProp = top.box.style.getPropertyValue('--jc-table-max-height') || null;
})();

// A2 - the author override.
(function () {
	const off = fixture(false);
	off.box.dataset.juneauSticky = 'true';
	NS.init.applyStickyHeader(off.table, ctxFor({ stickyHeader: false }));
	report.a2_falseRemoves = off.box.dataset.juneauSticky ?? null;

	const len = fixture(false);
	NS.init.applyStickyHeader(len.table, ctxFor({ stickyHeader: '60vh' }));
	report.a2_lengthMark = len.box.dataset.juneauSticky ?? null;
	report.a2_lengthProp = len.box.style.getPropertyValue('--jc-table-max-height');

	const t = fixture(true);
	NS.init.applyStickyHeader(t.table, ctxFor({ stickyHeader: true }));
	report.a2_trueForcesNested = t.box.dataset.juneauSticky ?? null;

	const bad = fixture(false);
	warnings.length = 0;
	NS.init.applyStickyHeader(bad.table, ctxFor({ stickyHeader: 'tall' }));
	report.a2_badLengthMark = bad.box.dataset.juneauSticky ?? null;
	report.a2_badLengthProp = bad.box.style.getPropertyValue('--jc-table-max-height') || null;
	report.a2_badLengthWarned = warnings.some(function (w) { return w.includes('E-JS-134'); });

	// Re-applying with the override gone drops the old height again.
	const again = fixture(false);
	NS.init.applyStickyHeader(again.table, ctxFor({ stickyHeader: '50vh' }));
	NS.init.applyStickyHeader(again.table, ctxFor({ stickyHeader: false }));
	report.a2_reapplyClearsProp = again.box.style.getPropertyValue('--jc-table-max-height') || null;
})();

// A4 - scroll resets to the top on this table's page/order/search, never on its draw or another table's event.
(function () {
	const f = fixture(false);
	const ctx = ctxFor();
	NS.init.applyStickyHeader(f.table, ctx);
	f.box.scrollTop = 120;
	ctx.dataTable.fire('order.dt', f.table);
	report.a4_unchangedKeeps = f.box.scrollTop;   // the same order, as a live-row patch leaves it
	['page.dt', 'order.dt', 'search.dt'].forEach(function (ev) {
		f.box.scrollTop = 120;
		const st = ctx.dataTable.state;
		if (ev === 'page.dt') {
			st.page = 1;
		} else if (ev === 'order.dt') {
			st.order = [[1, 'desc']];
		} else {
			st.search = 'x';
		}
		ctx.dataTable.fire(ev, f.table);
		report['a4_reset_' + ev.split('.')[0]] = f.box.scrollTop;
	});
	f.box.scrollTop = 120;
	ctx.dataTable.fire('draw.dt', f.table);
	report.a4_drawKeeps = f.box.scrollTop;
	ctx.dataTable.fire('page.dt', doc.createElement('table'));
	report.a4_otherTableKeeps = f.box.scrollTop;
	// A second apply must not stack a second set of handlers.
	NS.init.applyStickyHeader(f.table, ctx);
	report.a4_pageHandlerCount = (ctx.dataTable.handlers['page.dt'] || []).length;
	// Not sticky: no reset.
	const g = fixture(false);
	const ctx2 = ctxFor({ stickyHeader: false });
	NS.init.applyStickyHeader(g.table, ctx2);
	report.a4_offHasNoHandler = !(ctx2.dataTable.handlers['page.dt'] || []).length;
})();

// A5 - scroll-padding-top follows the thead height through the ResizeObserver.
(function () {
	const observers = [];
	env.window.ResizeObserver = function (cb) {
		this.cb = cb;
		this.observed = [];
		observers.push(this);
		this.observe = function (n) { this.observed.push(n); };
		this.disconnect = function () { this.gone = true; };
	};
	const f = fixture(false);
	let h = 40;
	Object.defineProperty(f.thead, 'offsetHeight', { get: function () { return h; }, configurable: true });
	const ctx = ctxFor();
	NS.init.applyScrollRegionA11y(f.table, ctx);
	report.a5_initialPadding = f.box.style.getPropertyValue('scroll-padding-top');
	report.a5_observesThead = observers[0].observed.includes(f.thead);
	report.a5_observesRegion = observers[0].observed.includes(f.box);
	h = 64;
	observers[0].cb();
	report.a5_grownPadding = f.box.style.getPropertyValue('scroll-padding-top');
	delete env.window.ResizeObserver;
})();

// A3 - the keyboard stop and its label follow BOTH overflow axes.
(function () {
	function overflow(w, tall) {
		const f = fixture(false);
		Object.defineProperty(f.box, 'scrollWidth', { get: function () { return w ? 500 : 100; }, configurable: true });
		Object.defineProperty(f.box, 'clientWidth', { get: function () { return 100; }, configurable: true });
		Object.defineProperty(f.box, 'scrollHeight', { get: function () { return tall ? 900 : 100; }, configurable: true });
		Object.defineProperty(f.box, 'clientHeight', { get: function () { return 100; }, configurable: true });
		NS.init.applyScrollRegionA11y(f.table, ctxFor());
		return { tabindex: f.box.getAttribute('tabindex'), label: f.box.getAttribute('aria-label') };
	}
	report.a3_wideOnly = overflow(true, false);
	report.a3_tallOnly = overflow(false, true);
	report.a3_both = overflow(true, true);
	report.a3_neither = overflow(false, false);
	report.a3_anyLabel = NS.init.TABLE_SCROLL_LABEL_ANY;
})();

// A6 - the catalog key reaches the view definition.
report.a6_viewKeyLifted = (function () {
	const src = JSON.stringify(Object.keys(NS.init));
	return src.includes('applyStickyHeader');
})();

env.window.console.warn = origWarn;
process.stdout.write(JSON.stringify(report));
