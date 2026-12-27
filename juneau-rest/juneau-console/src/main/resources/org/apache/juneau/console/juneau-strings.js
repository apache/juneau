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
 * juneau-strings.js - client string catalog: JuneauStrings.t / tn / locale / install.  No dependencies.
 * Reads the "locale" and "strings" keys of the #juneau-page JSON island lazily, on first use.  The server resolves the
 * request locale and delivers only the strings that differ from the English call-site defaults.
 */
(function (root) {
	"use strict";

	// Messages.getString returns "{!key}" for a missing key; the server uses the same pattern.
	const MISSING = /^\{![^}]*\}$/;
	const warned = {};
	let strings = null;                       // id -> raw string, null until loaded
	let loc = null;
	let rules = null;

	function load() {
		if (strings) return;
		strings = {};
		loc = "en";
		try {
			const doc = root.document;
			const el = doc?.getElementById("juneau-page");
			const page = el ? JSON.parse(el.textContent) : null;
			if (page) {
				if (typeof page.locale === "string") loc = page.locale;
				if (page.strings && typeof page.strings === "object") {
					for (const k of Object.keys(page.strings)) {
						if (typeof page.strings[k] === "string" && !MISSING.test(page.strings[k])) strings[k] = page.strings[k];
					}
				}
			}
		} catch (e) { /* no catalog: the English call-site fallbacks apply */ }
	}

	function pluralRules() {
		if (!rules) {
			try { rules = new Intl.PluralRules(loc); } catch (e) { rules = new Intl.PluralRules("en"); }
		}
		return rules;
	}

	function fmtNum(n) {
		try { return new Intl.NumberFormat(loc).format(n); } catch (e) { return String(n); }
	}

	function subst(s, p) {
		return s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, function (m, k) {
			if (m === "{{") return "{";
			if (m === "}}") return "}";
			if (!p || !Object.prototype.hasOwnProperty.call(p, k)) return m;
			const v = p[k];
			return typeof v === "number" ? fmtNum(v) : String(v);
		});
	}

	function missing(id) {
		if (!warned[id]) {
			warned[id] = true;
			if (root.console?.warn) root.console.warn("juneau: missing string id " + id);
		}
		return "[" + id + "]";
	}

	function has(id) { return Object.prototype.hasOwnProperty.call(strings, id); }

	function t(id, fallback, params) {
		load();
		const raw = has(id) ? strings[id] : fallback;
		return raw == null ? missing(id) : subst(raw, params);
	}

	function tn(id, count, fallback, params) {
		load();
		const p = Object.assign({ count: count }, params);
		const cat = pluralRules().select(count);
		let raw;
		if (has(id + "." + cat)) raw = strings[id + "." + cat];
		else if (has(id + ".other")) raw = strings[id + ".other"];
		else if (typeof fallback === "string") raw = fallback;
		else if (fallback && typeof fallback === "object") raw = fallback[cat] ?? fallback.other;   // call sites ship one/other only
		return raw == null ? missing(id) : subst(raw, p);
	}

	/** True when the page locale is the default English: callers then keep their own English formatting locale. */
	function isDefaultLocale() { load(); return loc === "en"; }

	function install(map, locale) {
		strings = {};
		loc = locale || "en";
		rules = null;
		for (const k of Object.keys(map || {})) {
			if (typeof map[k] === "string" && !MISSING.test(map[k])) strings[k] = map[k];
		}
	}

	root.JuneauStrings = { t: t, tn: tn, install: install, locale: function () { load(); return loc; }, isDefaultLocale: isDefaultLocale };
})(typeof window === "undefined" ? globalThis : window);
