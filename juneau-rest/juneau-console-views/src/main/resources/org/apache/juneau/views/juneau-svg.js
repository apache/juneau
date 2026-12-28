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
 * juneau-svg.js - dependency-free SVG drawing kit for the Apache Juneau rich-view toolkit.
 *
 * Public API (window.JuneauSvg, JuneauSvg.version === 1): scales, ticks, number and time formatting, path builders,
 * series parsing, accessible summaries, a safe element tree with string and DOM output, and an optional tooltip.
 * During 10.x the exported names and the argument and return shapes are frozen: changes are additive only.  Unknown
 * option keys are ignored.  Functions never throw on bad data (they return the documented safe value); they throw a
 * TypeError only on structural programmer errors (a disallowed tag or attribute name, a non-function callback).
 *
 * Colour comes from CSS (juneau-svg.css), never from inline style.  No markup-string sink is used anywhere in this
 * file: markup is produced only by toString, whose single input path is the allowlisted element tree with every text
 * and attribute value escaped.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });
	const G = typeof window !== "undefined" ? window : globalThis;
	if (G.JuneauSvg) {
		return;   // load-twice guard
	}

	const SVG_NS = "http://www.w3.org/2000/svg";
	const DASH = "–";
	const TAGS = new Set(["svg", "g", "path", "rect", "circle", "line", "polyline", "text", "title", "desc"]);
	const ATTRS = new Set(["d", "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "ry", "width", "height", "points",
		"viewBox", "preserveAspectRatio", "transform", "class", "role", "aria-label", "aria-hidden", "aria-describedby",
		"focusable", "tabindex", "id"]);
	const ATTR_NAME = /^[a-z][a-zA-Z0-9-]*$/;

	// ---- numbers ----
	function num(v, digits) {
		const n = Number(v);
		if (!Number.isFinite(n)) {
			return "0";
		}
		let s = n.toFixed(digits == null ? 2 : digits);
		if (s.includes(".")) {
			s = s.replace(/0+$/, "").replace(/\.$/, "");
		}
		return s === "-0" ? "0" : s;
	}

	// ---- tree ----
	function checkAttr(name) {
		if (ATTRS.has(name)) {
			return;
		}
		if ((name.startsWith("data-") || name.startsWith("aria-")) && ATTR_NAME.test(name)) {
			return;
		}
		throw new TypeError("JuneauSvg.el: attribute '" + name + "' is not allowed.");
	}
	function el(tag, attrs, children) {
		if (!TAGS.has(tag)) {
			throw new TypeError("JuneauSvg.el: tag '" + tag + "' is not allowed.");
		}
		const a = Object.create(null);
		for (const k of Object.keys(attrs || {})) {
			checkAttr(k);
			const v = attrs[k];
			if (v === null || v === undefined || v === false) {
				continue;
			}
			a[k] = v;
		}
		const kids = [];
		if (children) {
			for (const c of children) {
				if (c !== null && c !== undefined && c !== false) {
					kids.push(c);
				}
			}
		}
		return { tag: tag, attrs: a, children: kids };
	}
	function attrText(v) {
		if (typeof v === "number") {
			return num(v);
		}
		if (v === true) {
			return "true";
		}
		return String(v);
	}
	function esc(s) {
		return String(s).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;").replaceAll("'", "&#39;");
	}
	function toString(node) {
		if (typeof node === "string") {
			return esc(node);
		}
		let out = "<" + node.tag;
		for (const k of Object.keys(node.attrs)) {
			out += " " + k + '="' + esc(attrText(node.attrs[k])) + '"';
		}
		out += ">";
		for (const c of node.children) {
			out += toString(c);
		}
		return out + "</" + node.tag + ">";
	}
	function toDom(node, doc) {
		if (typeof node === "string") {
			return doc.createTextNode(node);
		}
		const e = doc.createElementNS(SVG_NS, node.tag);
		for (const k of Object.keys(node.attrs)) {
			e.setAttribute(k, attrText(node.attrs[k]));
		}
		for (const c of node.children) {
			e.appendChild(toDom(c, doc));
		}
		return e;
	}

	// ---- scales ----
	function linear(d0, d1, r0, r1) {
		const span = d1 - d0;
		const f = function (v) {
			if (span === 0 || !Number.isFinite(span)) {
				return (r0 + r1) / 2;
			}
			return r0 + ((v - d0) / span) * (r1 - r0);
		};
		f.invert = function (r) {
			const rs = r1 - r0;
			if (rs === 0 || !Number.isFinite(rs)) {
				return (d0 + d1) / 2;
			}
			return d0 + ((r - r0) / rs) * span;
		};
		f.domain = [d0, d1];
		f.range = [r0, r1];
		return f;
	}
	function toMs(t) {
		if (Object.prototype.toString.call(t) === "[object Date]") {
			return t.getTime();
		}
		if (typeof t === "number") {
			return t;
		}
		if (typeof t === "string") {
			return Date.parse(t);
		}
		return Number.NaN;
	}
	function time(t0, t1, r0, r1) {
		const inner = linear(toMs(t0), toMs(t1), r0, r1);
		const g = function (t) { return inner(toMs(t)); };
		g.invert = inner.invert;
		g.domain = inner.domain;
		g.range = inner.range;
		return g;
	}
	function band(keys, r0, r1, opts) {
		const n = keys.length;
		const p = opts?.padding ?? 0.1;
		const step = n > 0 ? (r1 - r0) / n : 0;
		const bw = step * (1 - p);
		const index = new Map();
		keys.forEach(function (k, i) { index.set(k, i); });
		const f = function (key) {
			return index.has(key) ? r0 + index.get(key) * step + (step - bw) / 2 : Number.NaN;
		};
		f.bandwidth = bw;
		return f;
	}

	// ---- ticks ----
	function niceTicks(min, max, count) {
		if (!Number.isFinite(min) || !Number.isFinite(max)) {
			return [];
		}
		if (min > max) { const t = min; min = max; max = t; }
		if (min === max) {
			return [min];
		}
		const n = count > 0 ? count : 5;
		const raw = (max - min) / n;
		const mag = Math.pow(10, Math.floor(Math.log10(raw)));
		const r = raw / mag;
		let m = 10;
		if (r <= 1) {
			m = 1;
		} else if (r <= 2) {
			m = 2;
		} else if (r <= 5) {
			m = 5;
		}
		const step = m * mag;
		const first = Math.floor(min / step);
		const last = Math.ceil(max / step);
		const out = [];
		for (let i = first; i <= last; i++) {
			out.push(Number((i * step).toPrecision(12)));
		}
		return out;
	}

	// ---- paths ----
	function runs(points) {
		const out = [];
		let cur = [];
		for (const p of points || []) {
			if (Array.isArray(p) && Number.isFinite(p[0]) && p[1] !== null && p[1] !== undefined && Number.isFinite(p[1])) {
				cur.push(p);
			} else if (cur.length) {
				out.push(cur);
				cur = [];
			}
		}
		if (cur.length) {
			out.push(cur);
		}
		return out;
	}
	function pt(p) { return num(p[0]) + " " + num(p[1]); }
	function linePath(points) {
		return runs(points).map(function (r) {
			return r.map(function (p, i) { return (i === 0 ? "M" : "L") + pt(p); }).join(" ");
		}).join(" ");
	}
	function areaPath(points, baseY) {
		return runs(points).filter(function (r) { return r.length > 1; }).map(function (r) {
			const first = r[0], last = r.at(-1);
			return r.map(function (p, i) { return (i === 0 ? "M" : "L") + pt(p); }).join(" ")
				+ " L" + num(last[0]) + " " + num(baseY) + " L" + num(first[0]) + " " + num(baseY) + " Z";
		}).join(" ");
	}
	function barRects(values, o) {
		const out = [];
		const yBase = o.y(o.baseline == null ? 0 : o.baseline);
		(values || []).forEach(function (v, i) {
			if (v === null || v === undefined || !Number.isFinite(v)) {
				return;
			}
			const yy = o.y(v);
			out.push({ i: i, x: o.x(i), y: Math.min(yy, yBase), width: o.x.bandwidth, height: Math.abs(yBase - yy) });
		});
		return out;
	}
	function polar(cx, cy, r, a) { return [cx + r * Math.sin(a), cy - r * Math.cos(a)]; }
	function arcPath(cx, cy, r0, r1, a0, a1) {
		const sweep = a1 - a0;
		if (Math.abs(sweep) >= 2 * Math.PI) {
			const mid = a0 + Math.PI;
			const o0 = polar(cx, cy, r1, a0), o1 = polar(cx, cy, r1, mid);
			let d = "M" + pt(o0) + " A" + num(r1) + " " + num(r1) + " 0 1 1 " + pt(o1)
				+ " A" + num(r1) + " " + num(r1) + " 0 1 1 " + pt(o0) + " Z";
			if (r0 > 0) {
				const i0 = polar(cx, cy, r0, a0), i1 = polar(cx, cy, r0, mid);
				d += " M" + pt(i0) + " A" + num(r0) + " " + num(r0) + " 0 1 0 " + pt(i1)
					+ " A" + num(r0) + " " + num(r0) + " 0 1 0 " + pt(i0) + " Z";
			}
			return d;
		}
		const large = Math.abs(sweep) > Math.PI ? 1 : 0;
		const s0 = polar(cx, cy, r1, a0), s1 = polar(cx, cy, r1, a1);
		let d = "M" + pt(s0) + " A" + num(r1) + " " + num(r1) + " 0 " + large + " 1 " + pt(s1);
		if (r0 > 0) {
			const e1 = polar(cx, cy, r0, a1), e0 = polar(cx, cy, r0, a0);
			d += " L" + pt(e1) + " A" + num(r0) + " " + num(r0) + " 0 " + large + " 0 " + pt(e0) + " Z";
		} else {
			d += " L" + num(cx) + " " + num(cy) + " Z";
		}
		return d;
	}

	// ---- series ----
	function toNumber(v) {
		if (typeof v === "number") {
			return Number.isFinite(v) ? v : null;
		}
		if (typeof v === "string" && v.trim() !== "") { const n = Number(v); return Number.isFinite(n) ? n : null; }
		return null;
	}
	function tokens(input) {
		if (typeof input === "string") {
			const s = input.trim();
			return s === "" ? [] : s.split(/\s*,\s*|\s+/);
		}
		return Array.isArray(input) ? input : [];
	}
	function stats(points, dropped, mode) {
		let valid = 0, first = null, last = null, min = null, max = null, minIndex = null, maxIndex = null;
		points.forEach(function (p, i) {
			if (p.v === null) {
				return;
			}
			valid++;
			if (first === null) {
				first = p.v;
			}
			last = p.v;
			if (min === null || p.v < min) { min = p.v; minIndex = i; }
			if (max === null || p.v > max) { max = p.v; maxIndex = i; }
		});
		return { mode: mode, points: points, count: points.length, valid: valid, first: first, last: last,
			min: min, max: max, minIndex: minIndex, maxIndex: maxIndex, dropped: dropped };
	}
	function parseSeries(input, opts) {
		let cap = opts && Number.isFinite(opts.maxPoints) ? Math.floor(opts.maxPoints) : 200;
		cap = Math.max(2, Math.min(500, cap));
		const items = tokens(input);
		const lead = items.find(function (x) { return x !== null && x !== undefined; });
		const mode = lead !== null && lead !== undefined && typeof lead === "object" ? "time" : "index";
		let dropped = 0;
		let pts = [];
		if (mode === "index") {
			pts = items.map(function (x) { return { v: typeof x === "object" && x !== null ? null : toNumber(x) }; });
		} else {
			const lastAt = new Map();
			const kept = [];
			items.forEach(function (x) {
				if (x === null || typeof x !== "object") { dropped++; return; }
				const t = typeof x.t === "number" ? x.t : (typeof x.t === "string" ? Date.parse(x.t) : Number.NaN);
				if (!Number.isFinite(t)) { dropped++; return; }
				kept.push({ t: t, v: toNumber(x.v) });
			});
			kept.forEach(function (p, i) { lastAt.set(p.t, i); });
			kept.forEach(function (p, i) {
				if (lastAt.get(p.t) === i) {
					pts.push(p);
				} else {
					dropped++;
				}
			});
			pts.sort(function (a, b) { return a.t - b.t; }); // NOSONAR javascript:S4043 -- the sort is stable and runs in place on a private copy
		}
		if (pts.length > cap) { dropped += pts.length - cap; pts = pts.slice(pts.length - cap); }
		pts.forEach(function (p, i) { p.i = i; });
		return stats(pts, dropped, mode);
	}

	// ---- formatting ----
	const nfCache = new Map();
	function nf(locale, o) {
		const key = (locale || "") + "|" + (o.compact ? "c" : "") + "|" + (o.digits == null ? "" : o.digits);
		let f = nfCache.get(key);
		if (!f) {
			const opts = {};
			if (o.compact) {
				opts.notation = "compact";
			}
			if (o.digits != null) {
				opts.maximumFractionDigits = o.digits;
			}
			f = new Intl.NumberFormat(locale || undefined, opts);
			nfCache.set(key, f);
		}
		return f;
	}
	function formatNumber(v, o) {
		const n = typeof v === "number" ? v : toNumber(v);
		if (n === null || !Number.isFinite(n)) {
			return DASH;
		}
		return nf((o || {}).locale, o || {}).format(n);
	}
	function formatTime(t, o) {
		const ms = toMs(t);
		if (!Number.isFinite(ms)) {
			return DASH;
		}
		const opts = o || {};
		const step = Number.isFinite(opts.stepMs) ? opts.stepMs : 86400000;
		let f;
		if (step < 60000) {
			f = { hour: "2-digit", minute: "2-digit", second: "2-digit", hourCycle: "h23" };
		} else if (step < 86400000) {
			f = { hour: "2-digit", minute: "2-digit", hourCycle: "h23" };
		} else if (step < 28 * 86400000) {
			f = { month: "short", day: "numeric" };
		} else if (step < 365 * 86400000) {
			f = { month: "short", year: "numeric" };
		} else {
			f = { year: "numeric" };
		}
		f.timeZone = opts.timeZone || "UTC";
		return new Intl.DateTimeFormat(opts.locale || undefined, f).format(new Date(ms));
	}

	// ---- time ticks ----
	const STEPS = [1000, 5000, 15000, 30000, 60000, 300000, 900000, 1800000, 3600000, 3 * 3600000, 6 * 3600000, 12 * 3600000, 86400000, 2 * 86400000, 7 * 86400000, 14 * 86400000];
	function zoneOffset(ms, tz) {
		if (!tz || tz === "UTC") {
			return 0;
		}
		let p;
		try {
			p = new Intl.DateTimeFormat("en-US", { timeZone: tz, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric",
				hour: "numeric", minute: "numeric", second: "numeric" }).formatToParts(new Date(ms));
		} catch (e) {
			return 0; // a zone name the runtime does not know: ticks fall back to UTC instead of throwing from the chart draw
		}
		const g = function (k) { return Number(p.find(function (x) { return x.type === k; }).value); };
		return Date.UTC(g("year"), g("month") - 1, g("day"), g("hour"), g("minute"), g("second")) - Math.floor(ms / 1000) * 1000;
	}
	function yearStep(years) {
		const mag = Math.pow(10, Math.floor(Math.log10(years)));
		const r = years / mag;
		return mag * (r <= 1.5 ? 1 : (r <= 3.5 ? 2 : (r <= 7.5 ? 5 : 10)));
	}
	function timeTicks(t0, t1, count, o) {
		let a = toMs(t0), b = toMs(t1);
		if (!Number.isFinite(a) || !Number.isFinite(b)) {
			return [];
		}
		if (a > b) { const x = a; a = b; b = x; }
		const want = (b - a) / (count > 0 ? count : 5);
		const off = zoneOffset(a, o?.timeZone ? o.timeZone : "UTC");
		const out = [];
		if (want <= 14 * 86400000) {
			const fixed = STEPS.find(function (s) { return s >= want; });
			const anchor = fixed >= 7 * 86400000 ? 4 * 86400000 : 0; // week steps start on a Monday (1970-01-05)
			for (let t = Math.ceil((a + off - anchor) / fixed) * fixed + anchor - off; t <= b; t += fixed) {
				out.push(t);
			}
			return out;
		}
		const days = want / 86400000;
		const local = new Date(a + off);
		if (days > 400) {
			const years = yearStep(days / 365);
			for (let y = Math.ceil(local.getUTCFullYear() / years) * years; ; y += years) {
				const t = Date.UTC(y, 0, 1) - off;
				if (t > b) {
					break;
				}
				if (t >= a) {
					out.push(t);
				}
			}
			return out;
		}
		const months = days <= 45 ? 1 : (days <= 100 ? 3 : (days <= 200 ? 6 : 12));
		let m = local.getUTCFullYear() * 12 + local.getUTCMonth();
		if (Date.UTC(Math.floor(m / 12), m % 12, 1) < a + off) {
			m++;
		}
		for (m = Math.ceil(m / months) * months; ; m += months) {
			const t = Date.UTC(Math.floor(m / 12), m % 12, 1) - off;
			if (t > b) {
				break;
			}
			out.push(t);
		}
		return out;
	}

	// ---- a11y ----
	function summary(series, o) {
		if (!series || !series.valid) {
			return t("juneau.svg.noData", "No data");
		}
		const fmt = o && typeof o.format === "function" ? o.format : function (v) { return formatNumber(v, {}); };
		const label = o?.label ? String(o.label) : "Trend";
		return [label, series.valid + (series.valid === 1 ? " point" : " points"),
			"from " + fmt(series.first) + " to " + fmt(series.last),
			"minimum " + fmt(series.min), "maximum " + fmt(series.max), "last " + fmt(series.last)].join(", ");
	}

	// ---- composite ----
	const SPARK_TONES = ["success", "warning", "error"];
	function sparkline(series, opts) {
		const o = opts || {};
		const w = Number.isFinite(o.width) ? o.width : 80;
		const h = Number.isFinite(o.height) ? o.height : 20;
		const kind = o.kind === "area" || o.kind === "bar" ? o.kind : "line";
		const pad = 2;
		const label = summary(series, { label: o.label, format: o.format });
		const cls = "jc-svg" + (SPARK_TONES.includes(o.tone) ? " jc-svg-" + o.tone : "");
		const kids = [el("title", null, [o.title ? String(o.title) : label])];
		if (series?.valid > 0) {
			let lo = Number.isFinite(o.min) ? o.min : series.min;
			let hi = Number.isFinite(o.max) ? o.max : series.max;
			if (kind === "bar") {
				if (!Number.isFinite(o.min)) {
					lo = Math.min(0, lo);
				}
				if (!Number.isFinite(o.max)) {
					hi = Math.max(0, hi);
				}
			}
			const y = linear(lo, hi, h - pad, pad);
			const n = series.points.length;
			const timed = series.mode === "time" && n > 1;
			const x = timed ? linear(series.points[0].t, series.points[n - 1].t, pad, w - pad) : null;
			const xs = function (p) { return timed ? x(p.t) : (n > 1 ? pad + (p.i / (n - 1)) * (w - 2 * pad) : w / 2); };
			const pts = series.points.map(function (p) { return [xs(p), p.v === null ? null : y(p.v)]; });
			if (kind === "bar") {
				const bx = band(series.points.map(function (p) { return p.i; }), pad, w - pad, { padding: 0.3 });
				const base = lo > 0 ? lo : (hi < 0 ? hi : 0);
				barRects(series.points.map(function (p) { return p.v; }), { x: bx, y: y, baseline: base }).forEach(function (r) {
					kids.push(el("rect", { class: "jc-svg-bar", x: r.x, y: r.y, width: r.width, height: r.height }));
				});
			} else {
				if (kind === "area") {
					kids.push(el("path", { class: "jc-svg-area", d: areaPath(pts, h - pad) }));
				}
				kids.push(el("path", { class: "jc-svg-line", d: linePath(pts) }));
				runs(pts).forEach(function (r) {
					if (r.length === 1) {
						kids.push(el("circle", { class: "jc-svg-dot", cx: r[0][0], cy: r[0][1], r: 1.5 }));
					}
				});
			}
			const dot = function (i, extra) {
				if (i === null || pts[i][1] === null) {
					return;
				}
				kids.push(el("circle", { class: "jc-svg-dot " + extra, cx: pts[i][0], cy: pts[i][1], r: 2 }));
			};
			if (o.dots) { dot(series.minIndex, "jc-svg-dot-min"); dot(series.maxIndex, "jc-svg-dot-max"); }
			if (o.lastDot) {
				for (let i = pts.length - 1; i >= 0; i--) {
					if (pts[i][1] !== null) {
						dot(i, "jc-svg-dot-last");
						break;
					}
				}
			}
		}
		return el("svg", { class: cls, viewBox: "0 0 " + num(w) + " " + num(h), width: w, height: h, role: "img",
			"aria-label": label, focusable: "false" }, kids);
	}

	// ---- theme ----
	const TOKENS = Object.freeze({
		"--jc-chart-1": "#1b6ac9", "--jc-chart-2": "#e07a1f", "--jc-chart-3": "#2e8540", "--jc-chart-4": "#9b3fb5",
		"--jc-chart-5": "#c23934", "--jc-chart-6": "#0e8a8a", "--jc-chart-7": "#7a6a00", "--jc-chart-8": "#5a5a5a",
		"--jc-chart-bg": "transparent", "--jc-chart-text": "#080707", "--jc-chart-axis": "#dddbda",
		"--jc-chart-grid": "#ececec", "--jc-chart-tooltip-bg": "#ffffff", "--jc-chart-tooltip-text": "#080707",
		"--jc-chart-mark": "#5a5a5a", "--jc-chart-band": "rgba(0, 0, 0, 0.06)", "--jc-chart-heat-low": "#e8f1fb",
		"--jc-chart-heat-high": "#1b6ac9", "--jc-danger": "#c23934", "--jc-success": "#2e8540", "--jc-warn": "#b86e00",
		"--jc-danger-text": "#c23934", "--jc-success-text": "#2e8540"
	});
	function token(name, element) {
		const fallback = TOKENS[name] === undefined ? "" : TOKENS[name];
		if (typeof document === "undefined" || typeof getComputedStyle !== "function") {
			return fallback;
		}
		try {
			const v = getComputedStyle(element || document.documentElement).getPropertyValue(name);
			return v?.trim() ? v.trim() : fallback;
		} catch (e) { return fallback; } // NOSONAR javascript:S2486 -- a style read failure falls back to the table value
	}

	// ---- tooltip (DOM only) ----
	let tipEl = null;
	function ensureTip() {
		if (tipEl?.isConnected) {
			return tipEl;
		}
		tipEl = document.createElement("div");
		tipEl.className = "jc-svg-tip";
		tipEl.setAttribute("role", "tooltip");
		tipEl.id = "jc-svg-tip";
		tipEl.hidden = true;
		document.body.appendChild(tipEl);
		return tipEl;
	}
	const tooltip = Object.freeze({
		attach: function (host, describe) {
			if (typeof describe !== "function") {
				throw new TypeError("JuneauSvg.tooltip.attach: describe must be a function.");
			}
			if (typeof document === "undefined") {
				return function () { /* no DOM, nothing attached */ };
			}
			const show = function (ev) {
				const text = describe(ev || null);
				if (text === null || text === undefined || text === "") {
					return;
				}
				const tip = ensureTip();
				tip.textContent = String(text);
				tip.hidden = false;
				const r = host.getBoundingClientRect();
				tip.style.left = Math.round(r.left + window.scrollX) + "px";
				tip.style.top = Math.round(r.bottom + window.scrollY + 4) + "px";
				host.setAttribute("aria-describedby", tip.id);
			};
			const hide = function () {
				if (tipEl) {
					tipEl.hidden = true;
				}
				host.removeAttribute("aria-describedby");
			};
			const key = function (ev) { if (ev.key === "Escape") hide(); };
			host.addEventListener("mouseover", show);
			host.addEventListener("focusin", show);
			host.addEventListener("mouseout", hide);
			host.addEventListener("focusout", hide);
			host.addEventListener("keydown", key);
			return function () {
				hide();
				["mouseover", "focusin"].forEach(function (n) { host.removeEventListener(n, show); });
				["mouseout", "focusout"].forEach(function (n) { host.removeEventListener(n, hide); });
				host.removeEventListener("keydown", key);
			};
		}
	});

	// ---- BEGIN API ----
	const API = {
		version: 1, NS: SVG_NS,
		el: el, toString: toString, toDom: toDom, num: num,
		linear: linear, time: time, band: band,
		niceTicks: niceTicks, timeTicks: timeTicks,
		formatNumber: formatNumber, formatTime: formatTime,
		linePath: linePath, areaPath: areaPath, barRects: barRects, arcPath: arcPath,
		parseSeries: parseSeries, sparkline: sparkline, summary: summary,
		tokens: TOKENS, token: token, tooltip: tooltip
	};
	// ---- END API ----
	G.JuneauSvg = Object.freeze(API);
})();
