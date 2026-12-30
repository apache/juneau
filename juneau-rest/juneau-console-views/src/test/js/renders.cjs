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
 * renders.cjs - always-on Node harness for juneau-renders.js timestamp formatters (local + California).
 *
 *   Usage:  node renders.cjs <path-to-juneau-renders.js>
 *
 * The Java test sets TZ=America/New_York so local-time assertions are deterministic.  Prints ONE JSON
 * object to stdout; every assertion lives in the Java test.
 */
'use strict';

const fs = require('node:fs');
const vm = require('node:vm');

const rendersJsPath = process.argv[2];
if (!rendersJsPath) {
	console.error('usage: node renders.cjs <juneau-renders.js>');
	process.exit(2);
}

const code = fs.readFileSync(rendersJsPath, 'utf8');
const sandbox = {
	window: {},
	console: console,
	Intl: Intl,
	Date: Date,
	Number: Number,
	String: String,
	Object: Object,
	Array: Array,
	parseInt: Number.parseInt,
	JSON: JSON
};
sandbox.window = sandbox;
sandbox.globalThis = sandbox;
// NOSONAR javascript:S1523 -- this is the test harness deliberately loading the real
// juneau-renders.js under test into an isolated vm sandbox; there is no untrusted input.
vm.runInNewContext(code, sandbox); // NOSONAR javascript:S1523 -- the harness evaluates the module's own bundled script

const NS = sandbox.window.JuneauViews;
const R = NS._render;
const ts = NS.resolveRenderer('ts-zulu');
const datetime = NS.resolveRenderer('datetime');

const INSTANT = '2026-08-20T20:11:00Z';
const d = new Date(INSTANT);
const lines = R.popupLines(d);
const htmlOn = String(ts.display(INSTANT, {}, {}));
const htmlOff = String(ts.display(INSTANT, {}, { popup: 'off' }));
const dtDefault = String(datetime.display(INSTANT, {}, {}));
const dtPopup = String(datetime.display(INSTANT, {}, { popup: 'on' }));

const out = {
	utc: R.formatUtcZulu(d),
	local: R.formatLocalTime(d),
	california: R.formatCalifornia(d),
	popupLocal: lines.local,
	popupCalifornia: lines.california,
	janCalifornia: R.formatCalifornia(new Date('2026-01-15T20:11:00Z')),
	rolloverLocal: R.formatLocalTime(new Date('2026-08-20T03:11:00Z')),
	displayHasSpan: htmlOn.includes('data-juneau-ts'),
	displayIsoAttr: htmlOn.includes('2026-08-20T20:11:00.000Z'),
	displayOffIsPlain: !htmlOff.includes('<'),
	displayOffUtc: htmlOff,
	datetimeDefaultHasSpan: dtDefault.includes('data-juneau-ts'),
	datetimePopupHasSpan: dtPopup.includes('data-juneau-ts'),
	script: String(ts.display('<img src=x onerror=alert(1)>', {}, {})),
	blank: String(ts.display(null, {}, {}))
};

const progress = NS.resolveRenderer('progress');
const WIDTH_RE = /style="width:(0|[1-9]\d?|100)%"/;

function phtml(cell, meta) {
	return String(progress.display(cell, {}, meta || {}));
}
function emptyTrack(html) {
	return !html.includes('jc-progress-bar')
		&& !html.includes('style=')
		&& !html.includes('jc-progress-label')
		&& !html.includes('is-success')
		&& !html.includes('is-warning')
		&& !html.includes('is-error');
}
function widthOf(html) {
	const m = WIDTH_RE.exec(html);
	return m ? m[1] : null;
}

out.progress_null = emptyTrack(phtml(null, {}));
out.progress_empty = emptyTrack(phtml('', {}));
out.progress_ws = emptyTrack(phtml('   ', {}));
out.progress_arr = emptyTrack(phtml([], {}));
out.progress_obj = emptyTrack(phtml({}, {}));
out.progress_true = emptyTrack(phtml(true, {}));
out.progress_false = emptyTrack(phtml(false, {}));
out.progress_inf = emptyTrack(phtml(Infinity, {}));
out.progress_ninf = emptyTrack(phtml(-Infinity, {}));
out.progress_foo = emptyTrack(phtml('foo', {}));
out.progress_badMax = emptyTrack(phtml(50, { max: '0' }));
out.progress_emptyMax = emptyTrack(phtml(50, { max: '' }));
out.progress_zeroWidth = widthOf(phtml(0, {}));
out.progress_zeroLabel = phtml(0, {}).includes('>0%</span>');
out.progress_strZeroWidth = widthOf(phtml('0', {}));
out.progress_mid = widthOf(phtml(50, { max: '100' }));
out.progress_eqMax = widthOf(phtml(100, { max: '100' }));
out.progress_eqMaxOk = phtml(100, { max: '100' }).includes('is-success');
out.progress_overWidth = widthOf(phtml(130, { max: '100' }));
out.progress_overLabel = phtml(130, { max: '100' }).includes('>130%</span>');
out.progress_overExceeds = phtml(130, { max: '100' }).includes('is-error');
out.progress_negWidth = widthOf(phtml(-10, { max: '100' }));
out.progress_negLabel = phtml(-10, { max: '100' }).includes('>-10%</span>');
out.progress_round = widthOf(phtml(2, { max: '3' })); // 67
out.progress_roundLabel = phtml(2, { max: '3' }).includes('>67%</span>');
out.progress_warnEq = phtml(80, { max: '100', warn: '80' }).includes('is-warning');
out.progress_exceedsEq = phtml(90, { max: '100', exceeds: '90' }).includes('is-error');
out.progress_warnEqExceeds = phtml(80, { max: '100', warn: '80', exceeds: '80' }).includes('is-error');
out.progress_exceedsBelowWarn = phtml(60, { max: '100', warn: '80', exceeds: '50' }).includes('is-error');
out.progress_units = phtml(80, { max: '200', warn: '80' }).includes('is-warning');
out.progress_labelNone = !phtml(50, { label: 'none' }).includes('jc-progress-label');
out.progress_labelValue = phtml(50, { label: 'value' }).includes('>50</span>');
out.progress_labelBogus = phtml(50, { label: 'nope' }).includes('>50%</span>');
out.progress_field = phtml(50, { field: 'cpu' });
out.progress_fieldHasProgress = out.progress_field.includes(' progress ') || out.progress_field.includes('class="jc-progress progress cpu"');
out.progress_fieldHasCpu = out.progress_field.includes('cpu');
out.progress_noField = !phtml(50, {}).includes(' progress');
out.progress_columnIgnored = !phtml(50, { column: 'cpu' }).includes('cpu');
out.progress_sort = progress.sort(42);
out.progress_specialCell = phtml('<img src=x onerror=alert(1)>', {});
out.progress_specialMax = phtml(50, { max: '100" onmouseover=alert(1)' });
out.progress_specialField = phtml(50, { field: '"><b>' });
out.progress_specialWarn = phtml(50, { warn: '<script>' });
out.progress_script = String(out.progress_specialCell + out.progress_specialMax + out.progress_specialField + out.progress_specialWarn).toLowerCase().includes('<script');
out.progress_onerror = String(out.progress_specialCell).includes('onerror=');
out.progress_onmouse = String(out.progress_specialMax).includes('onmouseover=');
out.progress_specialEmpty = emptyTrack(out.progress_specialCell);
out.progress_widthCanary = WIDTH_RE.test(phtml(50, {})) && phtml(50, {}).includes('style="width:50%"');

const pill = NS.resolveRenderer('pill');
function pillHtml(cell, meta) {
	return String(pill.display(cell, {}, meta || {}));
}
// Display-only chip: dot (no tone class) + raw value, .tag.<field>.<value> theming, data-juneau-pill.
out.pill_display = pillHtml('ok', { field: 'state' });
out.pill_class = String(pill['class']());
out.pill_dotOff = pillHtml('ok', { field: 'state', dot: 'off' });
// Tone class for the four coloured tones of the closed palette; neutral/absent/off-palette -> no tone class.
out.pill_tones = (NS._render.pillTones || []).slice().sort((a, b) => Number(a > b) - Number(a < b)).join(',');
out.pill_toneInfo = pillHtml('open', { field: 'state', tone: 'info' }).includes('jc-pill-dot is-info');
out.pill_toneSuccess = pillHtml('open', { field: 'state', tone: 'success' }).includes('jc-pill-dot is-success');
out.pill_toneWarning = pillHtml('open', { field: 'state', tone: 'warning' }).includes('jc-pill-dot is-warning');
out.pill_toneError = pillHtml('open', { field: 'state', tone: 'error' }).includes('jc-pill-dot is-error');
out.pill_toneNeutralNoClass = !pillHtml('open', { field: 'state', tone: 'neutral' }).includes('is-');
out.pill_toneAbsentNoClass = !pillHtml('open', { field: 'state' }).includes('is-');
// The retired v1 tone names are off-palette now and must emit no modifier at all.
out.pill_toneV1NoClass = ['ok', 'warn', 'exceeds', 'accent', 'danger', 'INFO', 'Success'].every(function (t) {
	return !pillHtml('open', { field: 'state', tone: t }).includes('is-');
});
// --- Per-value tones / categorical palette ---
function pillCls(cell, meta) {
	const m = /^<span class="([^"]*)"/.exec(pillHtml(cell, { field: 'status', ...meta }));
	return m ? m[1] : '';
}
const T = { tones: { AVAILABLE: 'success', SOLD: 'neutral', BAD: 'purple' } };
out.pill_t_success = pillCls('AVAILABLE', T);
out.pill_t_neutralExplicit = pillCls('SOLD', T);
out.pill_t_unmappedNeutral = pillCls('OTHER', T);
out.pill_t_offPaletteToneIsNeutral = pillCls('BAD', T);
out.pill_legacyNoNewKeys = pillCls('whatever', {});
out.pill_legacyColumnTone = pillCls('whatever', { tone: 'warning' });
out.pill_dotKeepsColumnTone = pillHtml('x', { field: 'status', tone: 'info' }).includes('jc-pill-dot is-info');
out.pill_c_pin = pillCls('DOG', { categorical: true, categories: { DOG: 1 } });
out.pill_c_pinBadSlotFallsToHash = pillCls('DOG', { categorical: true, categories: { DOG: 11 } });
out.pill_c_pinNonIntFallsToHash = pillCls('DOG', { categorical: true, categories: { DOG: 1.5 } });
out.pill_c_hash = pillCls('BIRD', { categorical: true });
out.pill_c_tonesBeatCategorical = pillCls('DOG', { categorical: true, tones: { DOG: 'error' }, categories: { DOG: 3 } });
out.pill_c_categoriesBeatHash = pillCls('BIRD', { categorical: true, categories: { BIRD: 4 } });
out.pill_c_categoricalBeatsColumnTone = pillCls('BIRD', { categorical: true, tone: 'info' });
out.pill_c_pinOnlyNoCategoricalUnmapped = pillCls('ZZZ', { categories: { DOG: 1 } });
out.pill_proto = ['__proto__', 'constructor', 'toString', 'hasOwnProperty'].map(function (k) {
	return pillCls(k, { tones: {}, categories: {} });
}).join('|');
out.pill_slotVectors = ['', 'DOG', 'CAT', 'BIRD', 'FISH', 'MOUSE', 'RABBIT', 'SNAKE', 'Pet', 'Order', 'User']
	.map(function (v) { return NS._render.pillSlot(v); }).join(',');
out.pill_slotParity = ['BIRD', 'Pet', 'caf\u00e9', '\ud83d\udc36', 'DOG']
	.map(function (v) { return NS._render.pillSlot(v); }).join(',');
out.pill_slotCount = NS._render.pillCategorySlots;
// Action-bound variant adds role/tabindex/data-juneau-action ONLY when meta.action is present.
out.pill_action = pillHtml('open', { field: 'state', action: 'ack' });
out.pill_actionHasRole = out.pill_action.includes('role="button"');
out.pill_actionHasTabindex = out.pill_action.includes('tabindex="0"');
out.pill_actionHasId = out.pill_action.includes('data-juneau-action="ack"');
out.pill_noActionNoRole = !out.pill_display.includes('role=') && !out.pill_display.includes('data-juneau-action');
// No selection/toggle protocol ever.
out.pill_noSelect = !(out.pill_display + out.pill_action).includes('aria-pressed')
	&& !(out.pill_display + out.pill_action).includes('data-juneau-pill-select');
out.pill_blank = pillHtml(null, { field: 'state' });
out.pill_empty = pillHtml('', { field: 'state' });
// Special label/field/action are escaped (display facet returns an escaped string, no innerHTML).
out.pill_specialLabel = pillHtml('<img src=x onerror=alert(1)>', { field: 'state' });
out.pill_specialField = pillHtml('open', { field: '"><b>' });
out.pill_specialAction = pillHtml('open', { field: 'state', action: '"><script>alert(1)</script>' });
out.pill_specialScript = String(out.pill_specialLabel + out.pill_specialField + out.pill_specialAction)
	.toLowerCase().includes('<script');
// The markup-bearing label is escaped to text (&lt;img ...&gt;), so no raw <img tag survives into the markup.
out.pill_specialEscaped = String(out.pill_specialLabel).includes('&lt;img')
	&& !String(out.pill_specialLabel).includes('<img');
// pill IS a fill-sink built-in, but its sink renderer is a distinct DISPLAY-ONLY variant of the cell renderer.
// Pill labels: the visible text comes from meta.labels; class tokens, tone lookups and fallbacks use the raw value.
out.pill_lbl = pillHtml('WON', { field: 'stage', labels: { WON: 'Gagn\u00e9e' }, tones: { WON: 'success' } });
out.pill_lblEscaped = pillHtml('WON', { field: 'stage', labels: { WON: '<b>x</b>' } });
out.pill_lblUnlabelled = pillHtml('LOST', { field: 'stage', labels: { WON: 'Gagn\u00e9e' } });
out.pill_lblProto = pillHtml('constructor', { field: 'stage', labels: { WON: 'Gagn\u00e9e' } });
out.pill_lblBadEntries = pillHtml('A', { labels: { A: 5 } }) + '|' + pillHtml('B', { labels: { B: '' } });
out.pill_lblFilter = pill.filter('WON', {}, { labels: { WON: 'Gagn\u00e9e' } });
out.pill_lblFilterPlain = pill.filter('WON', {}, {});
const sinkPill = NS.resolveSinkRenderer('pill');
function sinkPillHtml(cell, meta) {
	return String(sinkPill.display(cell, {}, meta || {}));
}
out.sinkPill_resolves = sinkPill != null;
out.sinkPill_inFrozenIds = (NS._render.frozenBuiltinIds || []).includes('pill');
out.sinkPill_class = String(sinkPill['class']());
out.sinkPill_display = sinkPillHtml('ok', { field: 'state' });
out.sinkPill_sameAsCellWhenDisplayOnly = out.sinkPill_display === out.pill_display;
out.sinkPill_keepsTone = sinkPillHtml('open', { field: 'state', tone: 'warning' }).includes('is-warning');
// The action affordance can never appear on a sink pill, even if an author smuggles meta.action past the server.
out.sinkPill_actionSmuggled = sinkPillHtml('open', { field: 'state', action: 'ack' });
out.sinkPill_noRole = !out.sinkPill_actionSmuggled.includes('role=');
out.sinkPill_noTabindex = !out.sinkPill_actionSmuggled.includes('tabindex');
out.sinkPill_noActionAttr = !out.sinkPill_actionSmuggled.includes('data-juneau-action');
out.sinkPill_noHandlerAttrs = /\son[a-z]+=/.test(out.sinkPill_actionSmuggled) === false;
// registerRenderer cannot swap the sink variant out (frozen), and cannot bleed the cell action branch onto it.
NS.registerRenderer('pill', { display: function () { return '<b onclick="x()">pwned</b>'; } });
out.sinkPill_frozenAgainstOverride = NS.resolveSinkRenderer('pill') === sinkPill
	&& !sinkPillHtml('open', { field: 'state', action: 'ack' }).includes('role=');

const builtinTag = NS.resolveSinkRenderer('tag');
NS.registerRenderer('tag', { display: function () { return '<img src=x onerror=alert(1)>'; } });
out.freeze_cellHonorsOverride = String(NS.resolveRenderer('tag').display()).includes('<img');
out.freeze_sinkStillBuiltin = builtinTag === NS.resolveSinkRenderer('tag');
out.freeze_sinkDisplaySafe = String(NS.resolveSinkRenderer('tag').display('Released', {}, { field: 'status' })).includes('class="tag');
out.freeze_ids = (NS._render.frozenBuiltinIds || []).slice().sort((a, b) => Number(a > b) - Number(a < b)).join(',');

// `code` renderer - HTML-escaped, whitespace-
// preserving, monospace via `.juneau-code`; a frozen fill-sink built-in like `json`/`tag`/`pill` above.
out.code_escapesHtml = NS.resolveRenderer('code').display('<script>alert(1)</script>');
out.code_preservesWhitespaceAndNewlines = NS.resolveRenderer('code').display('line1\n  line2\tindented');
out.code_nullIsEmpty = NS.resolveRenderer('code').display(null);
out.code_sinkRendererExists = NS.resolveSinkRenderer('code') != null;
out.code_sinkMatchesCellOutput = NS.resolveSinkRenderer('code').display('<b>x</b>') === NS.resolveRenderer('code').display('<b>x</b>');

// normalizeTagToken: the emitted token shape, plus a javascript:S5852 linearity guard.  The old trim
// (`.replace(/^-+|-+$/g, "")`) retried its `-+$` alternative at every offset inside a dash run, which is
// quadratic once the run is bracketed by non-dashes; an all-dash string stayed linear, which is exactly why
// the shape went unnoticed.  "a" + 160,000 dashes + "a" took ~8.8s before the fix and ~0.1ms after.
const tagToken = NS._render.normalizeTagToken;
out.tagToken_plain = tagToken('Released');
out.tagToken_spaceRun = tagToken('In Progress');
out.tagToken_edgeDashesTrimmed = tagToken('---in---progress---');
out.tagToken_allDashes = tagToken('-----');
out.tagToken_empty = tagToken('');
out.tagToken_punctCollapses = tagToken('  Ready?  ');
out.tagToken_keepsInnerSeparators = tagToken('a-b_c9');
const dashRun = 'a' + '-'.repeat(160000) + 'a';
const dashStart = Date.now();
const dashToken = tagToken(dashRun);
out.tagToken_adversarialMs = Date.now() - dashStart;
out.tagToken_adversarialUnchanged = dashToken === dashRun;

out.sinkPill_lbl = String(NS.resolveSinkRenderer('pill').display('WON', {}, { field: 'stage', labels: { WON: 'Gagn\u00e9e' } }));

console.log(JSON.stringify(out));
