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
 * strings-formatting.cjs - Node harness for the locale-aware formatting of the shipped scripts: the date renderers,
 * the dashboard count and relative time, the chart formatters and the calendar month names, each under the page
 * locales "none" (no JuneauStrings at all), "en", "en-GB", "fr" and "ru".  Every assertion lives in
 * ConsoleStringsFormatting_Test.  Run with TZ=UTC and LC_ALL=en_US.UTF-8 so the browser-locale sites are stable.
 *
 *   Usage:  node strings-formatting.cjs <juneau-strings.js> <juneau-renders.js> <juneau-dashboard.js> <juneau-charts.js> <juneau-calendar.js>
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');
const H = require('./juneau-charts-harness.cjs');

const [stringsPath, rendersPath, dashboardPath, chartsPath, calendarPath] = process.argv.slice(2);
if (!calendarPath) {
	console.error('usage: node strings-formatting.cjs <strings> <renders> <dashboard> <charts> <calendar>');
	process.exit(2);
}
const read = p => fs.readFileSync(p, 'utf8');

const STAMP = '2026-12-20T15:30:00Z';
const LOCALES = ['none', 'en', 'en-GB', 'fr', 'ru'];

/** The runtime for one locale, or undefined for "none" (a page without juneau-strings.js). */
function runtime(loc) {
	if (loc === 'none') return undefined;
	const win = { console, Intl, Object, JSON, String };
	win.window = win;
	vm.runInNewContext(read(stringsPath), win, { filename: 'juneau-strings.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	win.JuneauStrings.install({}, loc);
	return win.JuneauStrings;
}

function renders(S) {
	const sandbox = { console, Intl, Date, Number, String, Object, Array, parseInt: Number.parseInt, JSON };
	sandbox.window = sandbox;
	if (S) sandbox.JuneauStrings = S;
	vm.runInNewContext(read(rendersPath), sandbox, { filename: 'juneau-renders.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	const V = sandbox.window.JuneauViews;
	const r = V._render, d = new Date(STAMP);
	const disp = (id, v, meta) => V.resolveRenderer(id).display(v, {}, meta || {});
	return {
		utcZulu: r.formatUtcZulu(d), localTime: r.formatLocalTime(d), california: r.formatCalifornia(d),
		popup: r.popupLines(d),
		tsZulu: disp('ts-zulu', STAMP, { popup: 'off' }),
		tsZuluPopup: disp('ts-zulu', STAMP),
		date: disp('date', STAMP), dateOnly: disp('date', '2031-03-14'),
		datetime: disp('datetime', STAMP), datetimePopup: disp('datetime', STAMP, { popup: 'on' })
	};
}

function dashboard(S) {
	const ctx = { console: { error() {}, warn() {}, log() {} }, TextEncoder, TextDecoder, btoa, atob, setTimeout() { return 1; }, clearTimeout() {} };
	ctx.window = ctx;
	if (S) ctx.JuneauStrings = S;
	vm.createContext(ctx);
	vm.runInContext(read(dashboardPath), ctx, { filename: 'juneau-dashboard.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	const I = ctx.JuneauDashboard._internals;
	return {
		count: typeof I.count === 'function' ? I.count(1234567) : null,
		ago90s: I.ago(90000), ago2h: I.ago(2 * 3600000), ago1234d: I.ago(1234 * 86400000)
	};
}

async function charts(S) {
	const env = H.load(chartsPath, { window: S ? { JuneauStrings: S } : {} });
	const dims = [{ name: 's', type: 'string' }, { name: 'n', type: 'number' }];
	const f = H.frame(env, dims, [{ s: 'a', n: 1234567.891 }, { s: 'b', n: 2 }]);
	const fnOf = async marker => (await H.runPipeline(env, { id: 'c', option: { tooltip: { renderMode: 'richText', formatter: marker }, series: [] } }, f)).tooltip.formatter;
	const number = await fnOf({ $fn: 'number' });
	const compact = await fnOf({ $fn: 'compact' });
	const percent = await fnOf({ $fn: 'percent' });
	const datetime = await fnOf({ $fn: 'datetime', args: { pattern: 'datetime', utc: true } });
	const explicit = await fnOf({ $fn: 'number', args: { locale: 'de' } });
	const donut = H.snapshot(await H.runPipeline(env, { id: 'c', helper: { kind: 'donut', label: 's', value: 'n', center: 'total' } }, f));
	return {
		number: number(1234567.891), compact: compact(1234567), percent: percent(0.256),
		datetime: datetime(Date.parse(STAMP)), explicitLocaleWins: explicit(1234567.891),
		donutCenter: JSON.stringify(donut.graphic)
	};
}

function calendar(S) {
	const sandbox = { Intl, Date, Object, Array, String, Number, JSON, Promise, console };
	sandbox.window = sandbox;
	if (S) sandbox.JuneauStrings = S;
	vm.runInNewContext(read(calendarPath), sandbox, { filename: 'juneau-calendar.js' }); // NOSONAR javascript:S1523 - loads the shipped script into a vm sandbox for the test
	const P = sandbox.window.JuneauCalendar.pure;
	const has = typeof P.monthName === 'function';
	return {
		month1: has ? P.monthName(1) : null, month12: has ? P.monthName(12) : null,
		weekday0: has ? P.weekdayName(0) : null, weekday1: has ? P.weekdayName(1) : null
	};
}

(async () => {
	const out = {};
	for (const loc of LOCALES) {
		const S = runtime(loc), r = { runtimeLocale: S ? S.locale() : null };
		for (const [name, fn] of [['renders', renders], ['dashboard', dashboard], ['charts', charts], ['calendar', calendar]]) {
			try { r[name] = await fn(S); } catch (e) { r[name] = { crash: String(e?.stack || e) }; }
		}
		out[loc] = r;
	}
	// Reference values from Intl itself, so the Java assertions survive ICU upgrades.
	const d = new Date(STAMP), ref = {};
	for (const loc of ['en-GB', 'fr', 'ru']) {
		ref[loc] = {
			date: new Intl.DateTimeFormat(loc, { year: 'numeric', month: 'short', day: '2-digit' }).format(d),
			datetime: new Intl.DateTimeFormat(loc, { year: 'numeric', month: 'short', day: '2-digit', hour: '2-digit', minute: '2-digit' }).format(d),
			zuluDate: new Intl.DateTimeFormat(loc, { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'UTC' }).format(d),
			zuluTime: new Intl.DateTimeFormat(loc, { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: 'UTC' }).format(d),
			number: new Intl.NumberFormat(loc).format(1234567),
			number1234: new Intl.NumberFormat(loc).format(1234),
			numberFrac: new Intl.NumberFormat(loc, { maximumFractionDigits: 2 }).format(1234567.891),
			month1: new Intl.DateTimeFormat(loc, { month: 'long', timeZone: 'UTC' }).format(new Date(Date.UTC(2000, 0, 1))),
			weekday1: new Intl.DateTimeFormat(loc, { weekday: 'short', timeZone: 'UTC' }).format(new Date(Date.UTC(2000, 0, 3)))
		};
	}
	out.ref = ref;
	process.stdout.write(JSON.stringify(out));
})();
