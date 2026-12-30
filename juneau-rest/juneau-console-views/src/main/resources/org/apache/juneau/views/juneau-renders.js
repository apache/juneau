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
 * juneau-renders.js - dependency-free cell-renderer registry for the Apache Juneau rich-view toolkit.
 *
 * A pure, library-free registry mapping render ids (per the VIEW_META render grammar) to cell-render functions.  Each
 * renderer is an object with up to five orthogonal facets DataTables asks a column for:
 *
 *     { display(cellData, rowData, meta), sort(...), filter(...), type(...), class(cellData, rowData, meta) }
 *
 * In the MVP SERVER data mode only `display` + `class` are live - the server does sort/filter/type via
 * DataTablesQuery (BeanQuery adapter), so those facets are inert (they become live only in client-side mode).  The registry
 * contract still defines all four for forward-compatibility.
 *
 * Everything in the "PURE LOGIC LAYER" below is a pure (cellData, rowData, meta) -> string/class function with NO
 * dependency on jQuery, DataTables, or the DOM - so it is unit-checkable (Option B: jsdom + node:test) and
 * Option-B-portable without pulling in the caller-provided libs.  Generic renderers use only built-in
 * Intl.DateTimeFormat / Date - NO date library (no moment/dayjs/luxon), bundled or caller-provided.
 *
 * The `tag` renderer emits the shared `.tag.<domain>.<value>` class-name contract that console-ui OWNS; this module
 * ships only the dependency-free base `.tag` chip (juneau-views.css, neutral/no colors) and takes NO dependency on
 * console-ui - its palette themes the same classes when present.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });
	const pageLocale = () => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S && !S.isDefaultLocale() ? S.locale() : undefined; };
	const fmtLocale = () => pageLocale() || "en-US";

	const NS = window.JuneauViews = window.JuneauViews || {};

	// ==================================================================================================================
	// PURE LOGIC LAYER  (no DOM, no jQuery, no DataTables)
	// ==================================================================================================================

	const registry = NS._renderers = NS._renderers || {};

	/**
	 * Registers (or overrides) a renderer under `id`.  `def` is `{display?, sort?, filter?, type?, class?}`; a bare
	 * function is treated as the `display` facet.  Apps extend the registry via window.JuneauViews.registerRenderer.
	 */
	function registerRenderer(id, def) {
		registry[id] = (typeof def === "function") ? { display: def } : (def || {});
		return registry[id];
	}

	/** Looks up a renderer by id; returns null when unknown (callers warn + fall back to the raw value). */
	function resolveRenderer(id) {
		return Object.hasOwn(registry, id) ? registry[id] : null;
	}

	/**
	 * Parses a render reference into the canonical `{id, meta?}` form (VIEW_META render grammar).  Accepts either the
	 * already
	 * canonical object, or the `"id:field"` string sugar where everything after the FIRST colon becomes meta.field.
	 */
	function parseRenderId(spec) {
		if (spec == null) return null;
		if (typeof spec === "object") return spec;
		const i = spec.indexOf(":");
		if (i < 0) return { id: spec };
		return { id: spec.substring(0, i), meta: { field: spec.substring(i + 1) } };
	}

	// --- escaping helpers (pure) ---------------------------------------------------------------------------------

	function escHtml(s) {
		return String(s)
			.replaceAll("&", "&amp;")
			.replaceAll("<", "&lt;")
			.replaceAll(">", "&gt;")
			.replaceAll('"', "&quot;")
			.replaceAll("'", "&#39;");
	}

	function escAttr(s) {
		return escHtml(s);
	}

	/** Interpolates a `{property}` URL template against a row, URL-encoding each substituted value. */
	// NOSONAR javascript:S8786 -- `[^}]+` never matches `}`, so a single unterminated `{` plus non-`}` is linear
	// (the previously cited 500KB input). The quadratic input is repeated `{` (~5s at n=80,000). The regex is left
	// as-is: `[^}]` → `[^{}]` would change the matched language, and this is fed developer-authored `meta.href`,
	// never row data.
	function interpolateHref(template, rowData) {
		return String(template).replace(/\{([^}]+)\}/g, function (m, key) { // NOSONAR javascript:S5852 -- `[^}]+` cannot match `}`, so matching is linear; template is developer-authored
			const v = rowData ? rowData[key] : undefined;
			return v == null ? "" : encodeURIComponent(String(v));
		});
	}

	/**
	 * Normalizes a raw string to the `.tag.<domain>.<value>` CSS token, mirroring console-ui's
	 * `org.apache.juneau.console.Tag#normalize` lowercasing step exactly: plain (locale-insensitive)
	 * lowercasing, equivalent to Java's `raw.toLowerCase(Locale.ROOT)`.  `Tag#normalize` then fail-closed REJECTs
	 * (`IllegalArgumentException`) unless the lowercased result full-string-matches `^[a-z0-9_-]+$`; this renderer
	 * cannot reject a data value outright (a cell must always render *something*), so instead of throwing, any
	 * run of characters outside `[a-z0-9_-]` (e.g. whitespace) collapses to a single "-", with leading/trailing
	 * hyphens trimmed - keeping the emitted token inside the same `^[a-z0-9_-]+$` shape the server enforces.
	 * KEEP THIS IN SYNC WITH `Tag#normalize` / `TagHtmlRender#getContent`'s token algorithm.
	 */
	// NOSONAR javascript:S8786 -- the surviving replace() pattern is a single quantified atom over a negated
	// class, so a match never has to backtrack; it is linear even against a 300,000-character adversarial input.
	function normalizeTagToken(raw) {
		const collapsed = String(raw)
			.toLowerCase()
			.replace(/[^a-z0-9_-]+/g, "-");
		// Trimmed by index walk rather than `.replace(/^-+|-+$/g, "")`: that pattern's `-+$` alternative retries at
		// every offset inside a dash run, which is quadratic whenever the run is bracketed by non-dashes (an
		// all-dash string is linear, which is why the shape hid for so long).  "a" + 80,000 dashes + "a" stalled
		// for ~2.2s (javascript:S5852).  This walk is linear and yields exactly the same string.
		let i = 0;
		let j = collapsed.length;
		while (i < j && collapsed.codePointAt(i) === 45) i++;
		while (j > i && collapsed.codePointAt(j - 1) === 45) j--;
		return collapsed.slice(i, j);
	}

	/** Coerces a cell value to a Date, accepting epoch millis, numeric strings, and ISO/parseable date strings. */
	function toDate(cellData) {
		if (cellData == null || cellData === "") return null;
		if (cellData instanceof Date) return Number.isNaN(cellData.getTime()) ? null : cellData;
		if (typeof cellData === "number") { const dn = new Date(cellData); return Number.isNaN(dn.getTime()) ? null : dn; }
		const s = String(cellData);
		if (/^\d+$/.test(s)) { const de = new Date(Number(s)); return Number.isNaN(de.getTime()) ? null : de; }
		const d = new Date(s);
		return Number.isNaN(d.getTime()) ? null : d;
	}

	const CALIFORNIA_TZ = "America/Los_Angeles";

	/**
	 * UTC cell text: {@code MM/DD/YYYY HH:MMZ} (24-hour, seconds dropped, Z glued to the minutes).  The date/time
	 * gap is U+00A0 so the value does not wrap mid-cell.
	 */
	function formatUtcZulu(d) {
		if (!englishLocale()) return dateAndTime(d, "UTC", false) + "Z";
		const utc = new Intl.DateTimeFormat("en-US", {
			year: "numeric", month: "2-digit", day: "2-digit",
			hour: "2-digit", minute: "2-digit", hour12: false, timeZone: "UTC"
		}).format(d);
		return utc.replace(", ", "\u00a0") + "Z";
	}

	/** True when the fixed English {@code MM/DD/YYYY} shape applies: the page locale is English (default or any {@code en-*}). */
	function englishLocale() {
		return /^en(-|$)/i.test(fmtLocale());
	}

	/** Date and time in the page locale's own order, joined by U+00A0 (never a locale-specific separator). */
	function dateAndTime(d, timeZone, hour12) {
		const loc = fmtLocale();
		const date = new Intl.DateTimeFormat(loc, { year: "numeric", month: "2-digit", day: "2-digit", timeZone }).format(d);
		const time = new Intl.DateTimeFormat(loc, { hour: "2-digit", minute: "2-digit", hour12, timeZone }).format(d);
		return date + "\u00a0" + time;
	}

	/**
	 * Browser-local companion: {@code h:mm am|pm} when the local calendar date matches UTC, otherwise
	 * {@code MM/DD/YYYY h:mm am|pm} so a day-rollover is not ambiguous.
	 */
	function formatLocalTime(d) {
		const time = new Intl.DateTimeFormat(fmtLocale(), {
			hour: "numeric", minute: "2-digit", hour12: true
		}).format(d).toLowerCase();
		const dateOpts = { year: "numeric", month: "2-digit", day: "2-digit" };
		const localDate = new Intl.DateTimeFormat(fmtLocale(), dateOpts).format(d);
		const utcDate = new Intl.DateTimeFormat(fmtLocale(), { ...dateOpts, timeZone: "UTC" }).format(d);
		return localDate === utcDate ? time : localDate + " " + time;
	}

	/**
	 * California ({@code America/Los_Angeles}) text: {@code MM/DD/YYYY hh:mm am|pm} plus a DST-correct
	 * {@code PDT}/{@code PST} suffix.  Hour is zero-padded ({@code 01:11 pm}).
	 */
	function formatCalifornia(d) {
		const base = (englishLocale() ? new Intl.DateTimeFormat("en-US", {
			year: "numeric", month: "2-digit", day: "2-digit",
			hour: "2-digit", minute: "2-digit", hour12: true, timeZone: CALIFORNIA_TZ
		}).format(d).replace(", ", "\u00a0") : dateAndTime(d, CALIFORNIA_TZ, true)).toLowerCase();
		const tzPart = new Intl.DateTimeFormat(englishLocale() ? "en-US" : fmtLocale(), { timeZone: CALIFORNIA_TZ, timeZoneName: "short" })
			.formatToParts(d).find(function (p) { return p.type === "timeZoneName"; });
		return tzPart ? base + "\u00a0" + tzPart.value : base;
	}

	function popupLines(d) {
		return { local: t("juneau.renders.localTime", "Local time: {time}", { time: formatLocalTime(d) }), california: t("juneau.renders.californiaTime", "California: {time}", { time: formatCalifornia(d) }) };
	}

	/** {@code meta.popup} of {@code off}/{@code false}/{@code 0}/{@code no} disables; any other value enables. */
	function popupOn(meta, defaultOn) {
		if (meta?.popup == null || meta.popup === "") return defaultOn;
		const v = String(meta.popup).toLowerCase();
		return v !== "off" && v !== "false" && v !== "0" && v !== "no";
	}

	function zuluDisplay(cellData, withPopup) {
		const d = toDate(cellData);
		if (!d) return cellData == null ? "" : escHtml(cellData);
		const text = formatUtcZulu(d);
		if (!withPopup) return escHtml(text);
		return '<span class="juneau-ts" tabindex="0" data-juneau-ts="' + escAttr(d.toISOString()) + '">'
			+ escHtml(text) + "</span>";
	}

	// --- generic renderers (pure) --------------------------------------------------------------------------------
	// SERVER mode: display + class only.  Unknown-id policy (skip + warn) lives in the consumer (juneau-views.js).

	registerRenderer("date", {
		display: function (cellData) {
			// A date-only string names a calendar day, not an instant: parse and format it in UTC so the day is the
			// same in every zone.  Real instants (Date, epoch, date-times) stay in the browser's local zone.
			const trimmed = typeof cellData === "string" ? cellData.trim() : "";
			const dateOnly = /^\d{4}-\d{2}-\d{2}$/.test(trimmed);
			const d = dateOnly ? new Date(trimmed) : toDate(cellData);
			if (!d || Number.isNaN(d.getTime())) return cellData == null ? "" : escHtml(cellData);
			const opts = { year: "numeric", month: "short", day: "2-digit" };
			if (dateOnly) opts.timeZone = "UTC";
			return escHtml(new Intl.DateTimeFormat(pageLocale(), opts).format(d));
		},
		sort: function (cellData) { const d = toDate(cellData); return d ? d.getTime() : cellData; }
	});

	registerRenderer("datetime", {
		// Locale cell by default.  {@code meta.popup=on} opts into the same Zulu cell + local/California popup as
		// {@code ts-zulu} (Column.render(Render.of("datetime").meta("popup", "on"))).
		display: function (cellData, rowData, meta) {
			if (popupOn(meta, false)) return zuluDisplay(cellData, true);
			const d = toDate(cellData);
			if (!d) return cellData == null ? "" : escHtml(cellData);
			return escHtml(new Intl.DateTimeFormat(pageLocale(), {
				year: "numeric", month: "short", day: "2-digit", hour: "2-digit", minute: "2-digit"
			}).format(d));
		},
		sort: function (cellData) { const d = toDate(cellData); return d ? d.getTime() : cellData; }
	});

	registerRenderer("ts-zulu", {
		// UTC {@code MM/DD/YYYY HH:MMZ} cell; hover/focus popup of browser-local + California time (default on).
		// Column.render("ts-zulu"); disable with Render.of("ts-zulu").meta("popup", "off").
		display: function (cellData, rowData, meta) {
			return zuluDisplay(cellData, popupOn(meta, true));
		},
		sort: function (cellData) { const d = toDate(cellData); return d ? d.getTime() : cellData; }
	});

	registerRenderer("bool", {
		display: function (cellData) {
			if (cellData == null || cellData === "") return "";
			const truthy = (cellData === true || cellData === 1 || cellData === "true" || cellData === "1" || cellData === "yes");
			return truthy ? "Yes" : "No";
		}
	});

	registerRenderer("linked", {
		// Consumes the column's `href` {property} template (merged into meta by the initializer); no template -> text.
		display: function (cellData, rowData, meta) {
			if (cellData == null) return "";
			const text = String(cellData);
			const href = meta?.href;
			if (!href) return escHtml(text);
			return '<a href="' + escAttr(interpolateHref(href, rowData)) + '">' + escHtml(text) + "</a>";
		},
		// A link is an affordance, not prose: opt its cell out of the clip/ellipsis default so the anchor text stays
		// whole and clickable.  `linked` has no cell class of its own, so the opt-out IS its class facet.
		"class": function () { return "juneau-cell-wrap"; }
	});

	registerRenderer("truncate", {
		display: function (cellData, rowData, meta) {
			if (cellData == null) return "";
			const s = String(cellData);
			const max = meta?.length ? Number.parseInt(meta.length, 10) : 64;
			if (max <= 0 || s.length <= max) return escHtml(s);
			return '<span title="' + escAttr(s) + '">' + escHtml(s.substring(0, max)) + "\u2026</span>";
		}
	});

	registerRenderer("json", {
		display: function (cellData) {
			if (cellData == null) return "";
			let s;
			// A circular/BigInt/etc. value that JSON.stringify refuses: fall back to the plain string form.
			try { s = JSON.stringify(cellData); } catch (e) { s = String(cellData); } // NOSONAR javascript:S2486 -- an unserializable cell falls back to String()
			return "<code>" + escHtml(s) + "</code>";
		}
	});

	// Minimal `code` renderer for source text -
	// plain-text, HTML-escaped, whitespace-preserving, monospace via the `.juneau-code` class (juneau-views.css).
	// Intentionally NO language hint / syntax-highlighting param on this first pass (see the corresponding
	// board item's design-fork note); a future `meta.lang` can be layered on without changing this shape.
	registerRenderer("code", {
		display: function (cellData) {
			if (cellData == null) return "";
			return '<pre class="juneau-code"><code>' + escHtml(String(cellData)) + "</code></pre>";
		}
	});

	registerRenderer("decimal", {
		display: function (cellData, rowData, meta) {
			if (cellData == null || cellData === "") return "";
			const n = Number(cellData);
			if (Number.isNaN(n)) return escHtml(cellData);
			const places = meta?.places != null ? Number.parseInt(meta.places, 10) : 2;
			return escHtml(n.toFixed(places >= 0 ? places : 2));
		},
		sort: function (cellData) { const n = Number(cellData); return Number.isNaN(n) ? cellData : n; }
	});

	registerRenderer("tag", {
		// Emits the shared `.tag.<domain>.<value>` chip; <domain> = meta.field (the column key), <value> = the
		// cell.  Both CSS tokens are normalized via normalizeTagToken() to mirror console-ui's
		// Tag#normalize/TagHtmlRender token algorithm (lowercase, non-[a-z0-9_-] runs -> "-") so themed
		// chrome.css rules (e.g. `.tag.status.released`) match; the RAW value is kept as the display text.
		display: function (cellData, rowData, meta) {
			if (cellData == null || cellData === "") return "";
			const value = String(cellData);
			const domain = meta?.field ? String(meta.field) : "";
			const domainToken = normalizeTagToken(domain);
			const valueToken = normalizeTagToken(value);
			const cls = "tag" + (domainToken ? " " + domainToken : "") + (valueToken ? " " + valueToken : "");
			return '<span class="' + escAttr(cls) + '">' + escHtml(value) + "</span>";
		},
		// `juneau-cell-wrap` opts the cell out of the clip/ellipsis default - a tag chip is a fixed-size affordance
		// that must not be ellipsised, and a multi-tag cell needs to wrap.
		"class": function () { return "tag-cell juneau-cell-wrap"; }
	});

	function progressUnknown(cellData) {
		if (cellData == null) return true;
		if (typeof cellData === "string" && cellData.trim() === "") return true;
		if (typeof cellData !== "number" && typeof cellData !== "string") return true;
		return !Number.isFinite(Number(cellData));
	}

	function progressMax(meta) {
		if (meta?.max == null) return { ok: true, value: 100 };
		if (String(meta.max).trim() === "") return { ok: false };
		const n = Number(meta.max);
		if (!Number.isFinite(n) || n <= 0) return { ok: false };
		return { ok: true, value: n };
	}

	function progressThreshold(meta, key) {
		if (meta?.[key] == null || meta[key] === "") return null;
		const n = Number(meta[key]);
		return Number.isFinite(n) ? n : null;
	}

	// The bar state is painted with the status-tone names: below the warn threshold is "success", at or above it
	// "warning", and at or above the exceeds threshold (or over max) "error".
	function progressStateClass(actual, max, warn, exceeds) {
		if (actual > max) return "is-error";
		if (exceeds != null && actual >= exceeds) return "is-error";
		if (warn != null && actual >= warn) return "is-warning";
		return "is-success";
	}

	function progressBarWidth(pct) {
		if (pct < 0) return 0;
		if (pct > 100) return 100;
		return pct;
	}

	registerRenderer("progress", {
		display: function (cellData, rowData, meta) {
			const fieldToken = meta?.field ? normalizeTagToken(meta.field) : "";
			const outerClass = "jc-progress" + (fieldToken ? " progress " + fieldToken : "");
			const maxParsed = progressMax(meta);
			if (progressUnknown(cellData) || !maxParsed.ok)
				return '<span class="' + escAttr(outerClass) + '"></span>';
			const actual = Number(cellData);
			const max = maxParsed.value;
			const pct = Math.round((actual / max) * 100);
			const barWidth = progressBarWidth(pct);
			const warn = progressThreshold(meta, "warn");
			const exceeds = progressThreshold(meta, "exceeds");
			const state = progressStateClass(actual, max, warn, exceeds);
			let labelMode = meta?.label != null && meta.label !== "" ? String(meta.label) : "percent";
			if (labelMode !== "none" && labelMode !== "value" && labelMode !== "percent")
				labelMode = "percent";
			const bar = '<span class="jc-progress-bar ' + state + '" style="width:' + barWidth + '%"></span>';
			let label = "";
			if (labelMode !== "none") {
				const text = labelMode === "value" ? String(cellData) : String(pct) + "%";
				label = '<span class="jc-progress-label">' + escHtml(text) + "</span>";
			}
			return '<span class="' + escAttr(outerClass) + '">' + bar + label + "</span>";
		},
		sort: function (cellData) {
			const n = Number(cellData);
			return Number.isFinite(n) ? n : cellData;
		},
		// `juneau-cell-wrap` opts the cell out of the clip/ellipsis default - a progress bar is a sized box, and
		// clipping it with an ellipsis would truncate the bar rather than any text.
		"class": function () { return "progress-cell juneau-cell-wrap"; }
	});

	// --- spark renderer -----------------------------------------------------------------------------------------
	// A series cell (array, comma/space-separated string, or array of {t,v}) drawn as a sparkline by the SVG kit.  The
	// display facet returns the kit's serialized (escaped) markup; sort / filter / type give a client-side table the
	// series' last value.  `serverFacets: false` marks it as unsortable and unsearchable by the server (see buildColumnDef).
	function sparkNum(v, lo, hi, dflt) {
		const n = Number(v);
		return Number.isFinite(n) ? Math.max(lo, Math.min(hi, n)) : dflt;
	}
	function sparkFlag(v) {
		return v === true || v === "true";
	}
	function sparkBound(v) {
		return v == null || v === "" ? undefined : Number(v);
	}
	function sparkSeries(kit, cellData, meta) {
		return kit.parseSeries(cellData, { maxPoints: sparkNum(meta?.maxPoints, 2, 500, 200) });
	}
	registerRenderer("spark", {
		serverFacets: false,
		display: function (cellData, rowData, meta) {
			const kit = window.JuneauSvg;
			if (!kit) {
				const tail = Array.isArray(cellData) ? cellData.at(-1) : cellData;
				return escHtml(tail == null ? "" : String(tail));
			}
			const series = sparkSeries(kit, cellData, meta);
			if (series.valid === 0) return '<span class="spark-empty" aria-label="' + escHtml(t("juneau.renders.noData", "No data")) + '">\u2014</span>';
			const kind = meta?.kind === "area" || meta?.kind === "bar" ? meta.kind : "line";
			const label = meta?.label != null && String(meta.label) !== "" ? String(meta.label) : undefined;
			const lastDot = sparkFlag(meta?.lastDot);
			const svg = kit.toString(kit.sparkline(series, {
				kind: kind, dots: sparkFlag(meta?.dots), lastDot: lastDot,
				width: sparkNum(meta?.width, 16, 400, 80), height: sparkNum(meta?.height, 8, 80, 20),
				min: sparkBound(meta?.min), max: sparkBound(meta?.max), label: label
			}));
			if (lastDot) return svg + ' <span class="spark-last" aria-hidden="true">' + escHtml(kit.formatNumber(series.last, {})) + "</span>";
			return svg;
		},
		sort: function (cellData, rowData, meta) {
			const kit = window.JuneauSvg;
			return kit ? sparkSeries(kit, cellData, meta).last : null;
		},
		filter: function (cellData, rowData, meta) {
			const kit = window.JuneauSvg;
			if (!kit) return "";
			const last = sparkSeries(kit, cellData, meta).last;
			return last === null ? "" : kit.formatNumber(last, {});
		},
		type: function () { return "num"; },
		"class": function () { return "spark-cell juneau-cell-wrap"; }
	});

	const frozenBuiltins = Object.create(null);
	const BUILTIN_RENDER_IDS = [
		"bool", "code", "date", "datetime", "decimal", "json", "linked", "progress", "spark", "tag", "truncate", "ts-zulu"
	];
	// Fill-sink built-ins whose sink renderer is a distinct, hand-registered variant of the cell renderer rather than
	// a frozen snapshot of it (see the `pill` block below).  Part of the frozen id set, absent from the snapshot pass.
	const SINK_VARIANT_RENDER_IDS = ["pill"];
	(function snapshotFrozenBuiltins() {
		for (const id of BUILTIN_RENDER_IDS) {
			const def = registry[id];
			if (!def) continue;
			frozenBuiltins[id] = Object.freeze({ ...def });
		}
	})();

	/** Sink-only lookup: built-in functions frozen at load; `registerRenderer` cannot replace these. */
	function resolveSinkRenderer(id) {
		return Object.hasOwn(frozenBuiltins, id) ? frozenBuiltins[id] : null;
	}

	// --- pill renderer -------------------------------------------------------------------------------------------
	// A status chip = leading dot + label, themed by the same shared `.tag.<domain>.<value>` classes the `tag`
	// renderer emits (so consumer palettes theme pills for free) plus one structural `.jc-pill-dot` span.  Display
	// only by default; on the CELL path `meta.action` (a ViewDef.rowActions id) opts into action-binding: the
	// renderer stamps `role="button" tabindex="0" data-juneau-action="<id>"` and the EXISTING table-level row-action
	// handler (juneau-views.js) dispatches - no handler is bound here, no second action protocol.  The display facet
	// returns an escaped string (like `tag`); it never assigns innerHTML.
	//
	// `meta.labels` (raw value -> text, resolved per request on the server) replaces only the VISIBLE text; the stored
	// value still drives the class tokens, tone and the filter/search facets, which also carry the label.
	//
	// `meta.tone` is the closed five-value status palette below - the same names QuickStats paints with, so one tone
	// name is one colour across the toolkit.  This is NOT the `progress` renderer's `warn`/`exceeds` meta, which are
	// numeric THRESHOLDS rather than tones and share no vocabulary with this map.
	const PILL_TONES = { info: 1, success: 1, warning: 1, error: 1, neutral: 1 };

	// `neutral` on the DOT (the column-wide `meta.tone`) deliberately emits NO modifier, exactly as before.  An
	// off-palette value also emits nothing: the palette is closed and enforced here, on the client.
	function pillToneClass(tone) {
		return tone && tone !== "neutral" && Object.hasOwn(PILL_TONES, tone) ? " is-" + tone : "";
	}

	// Categorical palette: ten slots (`--jc-pill-cat-1-*` .. `--jc-pill-cat-10-*`).  The size is part of the colour
	// contract: changing it recolours every categorical value.
	const PILL_CATEGORY_SLOTS = 10;

	// FNV-1a, 32-bit, over the UTF-16 code units of the exact string (no case folding, no trimming), then a 1-based
	// slot.  PillPalette.slot in Java is the same function; a parity test pins both.
	function pillSlot(value) {
		let h = 0x811c9dc5;
		const s = String(value);
		for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 0x01000193); // NOSONAR javascript:S7758 - the hash runs over UTF-16 code units, matching the Java twin
		return ((h >>> 0) % PILL_CATEGORY_SLOTS) + 1;
	}

	// The class that paints the pill span itself.  First hit wins: an explicit per-value tone, an explicit slot pin,
	// the hashed slot, then the column-wide tone (back-compat).  A column that uses `tones`/`categories` renders an
	// unmapped value as a neutral chip; a pure legacy pill (none of the new keys) paints nothing.  Lookups use
	// Object.hasOwn so `__proto__`/`constructor` values are inert.
	function pillClassFor(value, meta) {
		const tones = meta?.tones, cats = meta?.categories;
		if (tones && typeof tones === "object" && Object.hasOwn(tones, value) && Object.hasOwn(PILL_TONES, tones[value]))
			return " is-" + tones[value];
		if (cats && typeof cats === "object" && Object.hasOwn(cats, value)) {
			const n = cats[value];
			if (Number.isInteger(n) && n >= 1 && n <= PILL_CATEGORY_SLOTS) return " is-cat-" + n;
		}
		if (meta?.categorical === true) return " is-cat-" + pillSlot(value);
		if (meta?.tone && Object.hasOwn(PILL_TONES, String(meta.tone)) && meta.tone !== "neutral") return " is-" + meta.tone;
		return (tones || cats) ? " is-neutral" : "";
	}

	// The chip text for a value: `meta.labels[value]` when the server shipped a non-empty string for it, else the raw value.
	// Only the visible text uses it; class tokens, tone/category lookups and the row data keep the stored value.
	function pillText(value, meta) {
		const labels = meta?.labels;
		if (labels && typeof labels === "object" && Object.hasOwn(labels, value)
			&& typeof labels[value] === "string" && labels[value] !== "") return labels[value];
		return value;
	}

	function pillMarkup(cellData, meta, allowAction) {
		if (cellData == null || cellData === "") return "";
		const value = String(cellData);
		const domain = meta?.field ? String(meta.field) : "";
		const domainToken = normalizeTagToken(domain);
		const valueToken = normalizeTagToken(value);
		const cls = "jc-pill tag" + (domainToken ? " " + domainToken : "") + (valueToken ? " " + valueToken : "")
			+ pillClassFor(value, meta);
		const toneClass = pillToneClass(meta?.tone ? String(meta.tone) : "");
		const dot = (meta?.dot === "off")
			? ""
			: '<span class="jc-pill-dot' + toneClass + '" aria-hidden="true"></span>';
		const action = allowAction && meta?.action ? String(meta.action) : "";
		const actionAttrs = action
			? ' role="button" tabindex="0" data-juneau-action="' + escAttr(action) + '"'
			: "";
		return '<span class="' + escAttr(cls) + '" data-juneau-pill' + actionAttrs + '>' + dot + escHtml(pillText(value, meta)) + "</span>";
	}

	registerRenderer("pill", {
		display: function (cellData, rowData, meta) { return pillMarkup(cellData, meta, true); },
		// Client-side global search matches the stored value and, on a labelled column, the shown text too.
		filter: function (cellData, rowData, meta) {
			if (cellData == null || cellData === "") return "";
			const value = String(cellData), text = pillText(value, meta);
			return text === value ? value : value + " " + text;
		},
		// `juneau-cell-wrap` opts the cell out of the clip/ellipsis default - a pill is a chip affordance, and a
		// multi-pill cell needs to wrap rather than ellipsise.
		"class": function () { return "pill-cell juneau-cell-wrap"; }
	});

	// `edit:<actionId>`: the cell shows the value and a pencil button.  juneau-views.js owns the behavior: it gates the
	// pencil on the action's visibleWhen/enabledWhen and, on click, swaps the cell to an input that commits through the
	// action.  meta: `action` (or the `:<actionId>` sugar), `input` (`text` | `number` | `select`), `options` for select
	// (strings or `{value, label}` pairs), `optionsField` (the row field holding that row's own select list).
	registerRenderer("edit", {
		display: function (cellData, rowData, meta) {
			const action = meta?.action ?? meta?.field;
			const raw = cellData == null ? "" : String(cellData);
			if (!action) return escHtml(raw);
			const input = meta?.input === "number" || meta?.input === "select" ? meta.input : "text";
			let options = "";
			if (meta?.options != null) options = Array.isArray(meta.options) ? JSON.stringify(meta.options) : String(meta.options);
			// A select whose shared options carry labels shows the label of the current value, as the editor does.
			let value = raw;
			if (input === "select" && Array.isArray(meta?.options)) {
				const hit = meta.options.find(function (o) { return o != null && typeof o === "object" && String(o.value) === raw; });
				if (hit?.label != null) value = String(hit.label);
			}
			const optionsField = input === "select" && meta?.optionsField ? String(meta.optionsField) : "";
			return '<span class="juneau-edit-cell"><span class="juneau-edit-value">' + escHtml(value) + "</span>"
				+ '<button type="button" class="juneau-edit-pencil" aria-label="' + escAttr(t("juneau.renders.edit", "Edit")) + '" data-juneau-edit="' + escAttr(action) + '"'
				+ ' data-juneau-edit-col="' + escAttr(meta?.column ?? "") + '" data-juneau-edit-input="' + input + '"'
				+ (options ? ' data-juneau-edit-options="' + escAttr(options) + '"' : "")
				+ (optionsField ? ' data-juneau-edit-options-field="' + escAttr(optionsField) + '"' : "") + "></button></span>";
		},
		"class": function () { return "juneau-cell-wrap"; }
	});

	// The fill-sink variant of `pill`, registered straight into the frozen set rather than snapshotted from the
	// registry above: a sink pill is unconditionally DISPLAY-ONLY.  A fill sink has no rowActions in scope, so it can
	// never emit `role="button"`/`tabindex`/`data-juneau-action` even if an author smuggles a `meta.action` past the
	// server's fail-closed check.  Registered here (not via BUILTIN_RENDER_IDS) precisely so `registerRenderer("pill")`
	// cannot replace it and so the cell variant's action branch cannot leak onto the sink path.
	const sinkPill = {
		display: function (cellData, rowData, meta) { return pillMarkup(cellData, meta, false); },
		"class": function () { return "pill-cell juneau-cell-wrap"; }
	};
	frozenBuiltins["pill"] = Object.freeze(sinkPill);

	// ==================================================================================================================
	// TIMESTAMP POPUP  (datetime-renderer-owned; 445c CellPopover can generalize later)
	// Two-line floating box: local browser time + California.  Built with createElement/textContent only — never
	// innerHTML — so a hostile ISO/label cannot become markup.  Delegated on document so DataTables re-renders
	// keep working.  Cursor-follows on hover; keyboard focus anchors under the cell.
	// ==================================================================================================================

	const TS_POPUP_ID = "juneau-ts-popup";
	const TS_POPUP_OFFSET = 12;

	function tsHost(t) {
		return typeof t?.closest === "function" ? t.closest("[data-juneau-ts]") : null;
	}

	function tsPopupEl() {
		if (typeof document === "undefined" || typeof document.getElementById !== "function") return null;
		let el = document.getElementById(TS_POPUP_ID);
		if (!el && document.body) {
			el = document.createElement("div");
			el.id = TS_POPUP_ID;
			el.className = "juneau-ts-popup";
			el.setAttribute("role", "tooltip");
			el.style.display = "none";
			document.body.appendChild(el);
		}
		return el || null;
	}

	function tsPopupFill(el, d) {
		el.replaceChildren();
		const lines = popupLines(d);
		const local = document.createElement("div");
		local.textContent = lines.local;
		const california = document.createElement("div");
		california.textContent = lines.california;
		el.appendChild(local);
		el.appendChild(california);
	}

	function tsPopupPosition(el, x, y) {
		if (!el) return;
		const vw = (typeof window !== "undefined" && window.innerWidth) ? window.innerWidth : 1024;
		const vh = (typeof window !== "undefined" && window.innerHeight) ? window.innerHeight : 768;
		const w = el.offsetWidth || 0;
		const h = el.offsetHeight || 0;
		let left = x + TS_POPUP_OFFSET;
		let top = y + TS_POPUP_OFFSET;
		if (left + w > vw - 4) left = Math.max(4, x - TS_POPUP_OFFSET - w);
		if (top + h > vh - 4) top = Math.max(4, y - TS_POPUP_OFFSET - h);
		el.style.left = left + "px";
		el.style.top = top + "px";
	}

	function tsPopupShow(host, x, y) {
		const d = toDate(host.dataset.juneauTs);
		if (!d) return;
		const el = tsPopupEl();
		if (!el) return;
		tsPopupFill(el, d);
		el.style.display = "block";
		tsPopupPosition(el, x, y);
	}

	function tsPopupHide() {
		const el = (typeof document !== "undefined" && typeof document.getElementById === "function")
			? document.getElementById(TS_POPUP_ID) : null;
		if (el) el.style.display = "none";
	}

	function initTsPopup() {
		if (typeof document === "undefined" || typeof document.addEventListener !== "function") return;
		if (document._juneauTsPopupBound) return;
		document._juneauTsPopupBound = true;
		document.addEventListener("mouseover", function (e) {
			const host = tsHost(e.target);
			if (host) tsPopupShow(host, e.clientX, e.clientY);
		});
		document.addEventListener("mousemove", function (e) {
			const el = document.getElementById(TS_POPUP_ID);
			if (!el || el.style.display === "none") return;
			if (tsHost(e.target)) tsPopupPosition(el, e.clientX, e.clientY);
			else tsPopupHide();
		});
		document.addEventListener("mouseout", function (e) {
			const host = tsHost(e.target);
			if (!host) return;
			const to = e.relatedTarget;
			if (to && typeof host.contains === "function" && host.contains(to)) return;
			tsPopupHide();
		});
		document.addEventListener("focusin", function (e) {
			const host = tsHost(e.target);
			if (!host || typeof host.getBoundingClientRect !== "function") return;
			const rect = host.getBoundingClientRect();
			tsPopupShow(host, rect.left, rect.bottom);
		});
		document.addEventListener("focusout", function (e) {
			const host = tsHost(e.target);
			if (!host) return;
			const to = e.relatedTarget;
			if (to && typeof host.contains === "function" && host.contains(to)) return;
			tsPopupHide();
		});
		document.addEventListener("keydown", function (e) {
			if (e.key === "Escape") tsPopupHide();
		});
	}

	if (typeof document !== "undefined") initTsPopup();

	// ==================================================================================================================
	// PUBLIC API
	// ==================================================================================================================

	NS.registerRenderer = registerRenderer;
	NS.resolveRenderer = resolveRenderer;
	NS.resolveSinkRenderer = resolveSinkRenderer;
	NS.parseRenderId = parseRenderId;
	// Exposed for reuse by the initializer + Option-B unit tests.
	NS._render = NS._render || {};
	NS._render.escHtml = escHtml;
	NS._render.escAttr = escAttr;
	NS._render.interpolateHref = interpolateHref;
	NS._render.toDate = toDate;
	NS._render.normalizeTagToken = normalizeTagToken;
	NS._render.formatUtcZulu = formatUtcZulu;
	NS._render.formatLocalTime = formatLocalTime;
	NS._render.formatCalifornia = formatCalifornia;
	NS._render.popupLines = popupLines;
	// The closed status palette, exposed so a test can pin the exact five names rather than probe them one chip at a
	// time (and catch a sixth being smuggled in).
	NS._render.pillTones = Object.keys(PILL_TONES);
	NS._render.pillCategorySlots = PILL_CATEGORY_SLOTS;
	NS._render.pillSlot = pillSlot;
	// `pill`'s sink renderer is a hand-registered display-only variant rather than a snapshot of the cell renderer,
	// so it is appended here instead of living in BUILTIN_RENDER_IDS (which drives snapshotFrozenBuiltins).
	NS._render.frozenBuiltinIds = BUILTIN_RENDER_IDS.concat(SINK_VARIANT_RENDER_IDS);
})();
