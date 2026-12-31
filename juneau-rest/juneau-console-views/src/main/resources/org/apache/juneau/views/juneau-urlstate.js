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
 * juneau-urlstate.js - the shareable "Copy link" URL-state codec.
 *
 * A single, dependency-free codec for the ONE opaque query parameter named `state`, whose value uses the Juneau
 * directives tab(...), filter(...), and sort(...) plus any directive a page registers via registerDirective.  It attaches to window.JuneauViews.urlState
 * (mirroring the other dependency-free pre-views globals: the icon registry, the column-search engine, and the
 * page-state store), so it loads as a plain <script> BEFORE juneau-views.js and juneau-config.js, which consume it.
 *
 * What the URL carries:
 *   - the live TAB, the primary table's live FILTERS, and that table's live SORT - primary table only.
 *   - Filter bodies are the RAW column-search language (the same $-DSL as the header search popup).
 * What the URL NEVER carries:
 *   - View Settings (visible columns, labels, format, order, searchable/sortable membership, page size, wrap,
 *     density) - those live in the browser page-state store (juneau-pagestate.js) only.
 *   - Nested / child tables - only the primary table is encoded.
 *
 * Representation: one readable `?state=` parameter, directly in the address bar (no
 * promote-`?h=`-into-a-hash round trip).  The parser tolerates a percent-encoded value too, so a link that some
 * intermediary encoded still restores.
 *
 * The runtime glue (writeToAddressBar / buildShareUrl / copy) takes the browser's history / location / navigator
 * as explicit arguments rather than reaching for the globals, so the whole module is exercisable without a DOM.
 */
(function () {
	'use strict';
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = window.JuneauViews = window.JuneauViews || {};
	const STATE_PARAM = 'state';

	function isBlank(v) { return v == null || String(v) === ''; }

	// -------------------------------------------------------------------------------------------------------------
	// Directive registry: tab/filter/sort are built in; a page may add more (the built-ins `window`, `ids` and `day` below).
	// -------------------------------------------------------------------------------------------------------------

	const RESERVED_DIRECTIVES = { tab: true, filter: true, search: true, sort: true };
	const MAX_SORT_KEYS = 8;
	const DIRECTIVE_NAME_RE = /^[a-z][a-zA-Z0-9]{0,31}$/;
	const registry = Object.create(null);
	const directiveOrder = []; // registration order, so encodeState appends ext directives deterministically

	/**
	 * Registers a `?state=` directive beyond the built-in tab/filter/sort.
	 *
	 * <p>
	 * `codec` is `{ parse(body) -> value, serialize(value) -> body, isEmpty?(value), toParams?(value) -> object,
	 * apply?(value, table) }`.  `parse` and `serialize` must be inverses; build bodies with {@link encodeArg} so a value
	 * carrying the grammar's own separators round-trips.  A reserved, malformed, or already-registered name logs
	 * E-JS-67 and the directive simply does not exist.
	 *
	 * @example
	 *   NS.urlState.registerDirective('view', { parse: String, serialize: String });
	 */
	function registerDirective(name, codec) {
		if (RESERVED_DIRECTIVES[name] || ! DIRECTIVE_NAME_RE.test(String(name)) || registry[name]
			|| ! codec || typeof codec.parse !== 'function' || typeof codec.serialize !== 'function') {
			console.error('[juneau-urlstate] E-JS-67: url-state directive \'' + name + '\' is reserved, malformed, or already registered');
			return false;
		}
		registry[name] = { codec: codec };
		directiveOrder.push(name);
		return true;
	}

	/** Whether a directive is registered under `name` (built-in tab/filter/sort are not registry entries). */
	function hasDirective(name) { return !! registry[name]; }

	/** The registered codec for `name`, or null. */
	function directiveCodec(name) { return registry[name] ? registry[name].codec : null; }

	const pageSources = Object.create(null);

	/**
	 * Registers a page-level source for an already-registered directive: `syncPage` asks `getFn()` for the directive's
	 * current value and writes it to the address bar.  A name that is not a registered directive, a non-function, or a
	 * second source for the same name logs E-JS-67 and returns false.
	 */
	function registerPageSource(name, getFn) {
		if (! registry[name] || typeof getFn !== 'function' || pageSources[name]) {
			console.error('[juneau-urlstate] E-JS-67: page source \'' + name + '\' is not a registered directive, is not a function, or is already registered');
			return false;
		}
		pageSources[name] = getFn;
		return true;
	}

	/** The registered directive names, in registration order. */
	function directiveNames() { return directiveOrder.slice(); }

	/** Percent-encodes the characters the directive grammar is sensitive to, so a codec body always parses. */
	function encodeArg(s) {
		return String(s == null ? '' : s).replaceAll(/[;(),=%]/g, function (c) { return '%' + c.codePointAt(0).toString(16).toUpperCase(); });
	}

	/** Decodes an {@link encodeArg} value; a malformed %-sequence is kept as-is. */
	function decodeArg(s) {
		try { return decodeURIComponent(String(s)); } catch (e) { return String(s); } // NOSONAR javascript:S2486 -- a malformed %-sequence keeps the raw text
	}

	/** Whether a registered directive's value is empty (so it is omitted from the encoded state). */
	function extValueEmpty(codec, value) {
		return codec.isEmpty ? !! codec.isEmpty(value) : (value == null || value === '');
	}

	/** Built-in `window` directive: body `start=<iso>;end=<iso>`, either half optional; `params` renames the request params. */
	function windowDirectiveCodec(cfg) {
		const params = (cfg?.params) || {};
		const startParam = params.start || 'start';
		const endParam = params.end || 'end';
		return {
			parse: function (body) {
				const out = {};
				for (const part of String(body || '').split(';')) {
					const eq = part.indexOf('=');
					if (eq <= 0) continue;
					const k = part.substring(0, eq);
					if (k === 'start' || k === 'end') out[k] = decodeArg(part.substring(eq + 1));
				}
				return out;
			},
			serialize: function (v) {
				const out = [];
				if (v?.start) out.push('start=' + encodeArg(v.start));
				if (v?.end) out.push('end=' + encodeArg(v.end));
				return out.join(';');
			},
			isEmpty: function (v) { return ! v || (! v.start && ! v.end); },
			toParams: function (v) {
				const out = {};
				if (v?.start) out[startParam] = v.start;
				if (v?.end) out[endParam] = v.end;
				return out;
			}
		};
	}

	/** Built-in `ids` directive: body `a,b,c`; trims, drops blanks, dedupes, and caps at `max` (default 200). */
	function idsDirectiveCodec(cfg) {
		const param = cfg?.param || 'ids';
		const max = cfg?.max || 200;
		function normalize(raw) {
			const seen = Object.create(null);
			const ids = [];
			for (const part of String(raw || '').split(',')) {
				const v = decodeArg(part).trim();
				if (v === '') continue;
				if (seen[v] || ids.length >= max) continue;
				seen[v] = true;
				ids.push(v);
			}
			return { ids: ids, truncated: hasDroppedBeyondCap(raw, ids, max) };
		}
		return {
			parse: function (body) { return normalize(body); },
			serialize: function (v) { return (v?.ids || []).map(encodeArg).join(','); },
			isEmpty: function (v) { return ! v?.ids || v.ids.length === 0; },
			toParams: function (v) {
				const out = {};
				out[param] = (v?.ids || []).join(',');
				return out;
			},
			statusMessage: function (v) { return v?.truncated ? t("juneau.urlstate.showingFirstIds", "Showing the first {max} ids", { max: max }) : null; }
		};
	}

	/** Built-in `group` directive: body `region,status:desc`; at most two columns, each with an optional `:desc`. */
	function groupDirectiveCodec() {
		return {
			parse: function (body) {
				const by = [];
				const dirs = [];
				for (const part of String(body || '').split(',')) {
					const bits = part.split(':');
					const name = decodeArg(bits[0]).trim();
					if (name === '' || by.includes(name) || by.length >= 2) {
						continue;
					}
					by.push(name);
					dirs.push(bits[1] === 'desc' ? 'desc' : 'asc');
				}
				return { by: by, dirs: dirs };
			},
			serialize: function (v) {
				return (v?.by || []).map(function (name, i) {
					return encodeArg(name).replaceAll(':', '%3A') + (v.dirs?.[i] === 'desc' ? ':desc' : '');
				}).join(',');
			},
			isEmpty: function (v) { return ! v?.by || v.by.length === 0; }
		};
	}

	/**
	 * Built-in `view` directive: body `table` or `board`, which of a card's two views is showing.  The card's own
	 * default (`cfg.defaultView`) is the empty value, so the address bar stays clean until the operator switches away.
	 */
	function viewDirectiveCodec(cfg) {
		const fallback = cfg?.defaultView === 'board' ? 'board' : 'table';
		return {
			parse: function (body) {
				const v = decodeArg(String(body || '')).trim();
				return v === 'board' || v === 'table' ? v : null;
			},
			serialize: function (v) { return encodeArg(v); },
			isEmpty: function (v) { return v == null || v === '' || v === fallback; }
		};
	}

	function realDay(text) {
		const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(text);
		if (! m) return null;
		const d = new Date(0);
		d.setUTCFullYear(+m[1], +m[2] - 1, +m[3]); // not Date.UTC: it maps years 0-99 to 1900-1999
		return d.getUTCFullYear() === +m[1] && d.getUTCMonth() === +m[2] - 1 && d.getUTCDate() === +m[3] ? text : null;
	}

	/**
	 * Built-in `day` directive: body `YYYY-MM-DD`, one calendar day sent as a single request param (`param`, default `day`).
	 * A body that is not a real calendar date parses to nothing, so the directive is dropped from the address bar and no
	 * param is sent.
	 */
	function dayDirectiveCodec(cfg) {
		const param = cfg?.param || 'day';
		return {
			parse: function (body) { return realDay(decodeArg(String(body || '')).trim()); },
			serialize: function (v) { return encodeArg(v); },
			isEmpty: function (v) { return v == null || v === ''; },
			toParams: function (v) {
				const out = {};
				if (v) out[param] = v;
				return out;
			}
		};
	}

	/** Whether any distinct non-blank id in `raw` was left out of `kept` purely because of the cap (dupes do not count). */
	function hasDroppedBeyondCap(raw, kept, max) {
		if (kept.length < max) return false;
		const keptSet = Object.create(null);
		for (const k of kept) keptSet[k] = true;
		for (const part of String(raw || '').split(',')) {
			const v = decodeArg(part).trim();
			if (v !== '' && ! keptSet[v]) return true;
		}
		return false;
	}

	// -------------------------------------------------------------------------------------------------------------
	// Codec: {tab, filters:[{column,expr}], search, sort:[{column,dir}]} <-> "tab(x);filter(col=expr);search(text);sort(col=dir,col2=dir)"
	// -------------------------------------------------------------------------------------------------------------

	/** Normalizes a sort value (array of `{column,dir}`, one such object, or null) to the usable keys, in order. */
	function sortList(sort) {
		let list = [];
		if (Array.isArray(sort)) {
			list = sort;
		} else if (sort) {
			list = [sort];
		}
		return list.filter(function (k) { return k && ! isBlank(k.column) && ! isBlank(k.dir); });
	}

	/**
	 * Encodes global search text for a `search(...)` body.  The grammar's own separators are {@link encodeArg}-escaped
	 * (with `%` doubled, as for registered directives, because {@link decodeState} percent-decodes the whole string once);
	 * the characters a query string would corrupt (`&`, `#`, `+`, space) are then percent-escaped singly so they decode
	 * back to themselves.
	 */
	function encodeSearchBody(text) {
		return queryEscape(encodeArg(text));
	}

	/**
	 * Makes text safe to sit inside the `state` query value: `%` is doubled (because {@link decodeState} percent-decodes
	 * the whole string once) and `&`, `#`, `+` and space are percent-escaped singly, so they decode back to themselves.
	 */
	function queryEscape(text) {
		return String(text).replaceAll('%', '%25')
			.replaceAll(/[&#+ ]/g, function (c) { return '%' + c.codePointAt(0).toString(16).toUpperCase().padStart(2, '0'); });
	}

	/**
	 * Encodes a live-state object into the `state` value.  Empty/blank facets are omitted; an empty state -> "".
	 *
	 * <p>
	 * The column NAME (the clause key) is escaped via the shared ClauseParser grammar so a name carrying the grammar's
	 * own separators (comma or equals) round-trips; the filter EXPRESSION and the sort direction are the value and are
	 * spliced RAW - a raw $-expression must never be escaped (its commas live inside its own parentheses), exactly as
	 * {@code ClauseParser.escape}/{@code DataTablesQuery} treat the value server-side.
	 */
	function encodeState(state) {
		if (!state) return '';
		const parts = [];
		if (! isBlank(state.tab))
			parts.push('tab(' + encodeSearchBody(state.tab) + ')');
		const filters = state.filters || [];
		for (const f of filters) {
			if (f && ! isBlank(f.column) && ! isBlank(f.expr))
				parts.push('filter(' + queryEscape(clauseEscape(String(f.column)) + '=' + f.expr) + ')');
		}
		if (typeof state.search === 'string' && state.search !== '') {
			parts.push('search(' + encodeSearchBody(state.search) + ')');
		}
		const sortClauses = sortList(state.sort).slice(0, MAX_SORT_KEYS)
			.map(function (k) { return clauseEscape(String(k.column)) + '=' + k.dir; });
		if (sortClauses.length > 0) {
			parts.push('sort(' + sortClauses.join(',') + ')');
		}
		const ext = state.ext || {};
		for (const extName of directiveOrder) {
			if (! (extName in ext)) continue;
			const codec = registry[extName].codec;
			if (extValueEmpty(codec, ext[extName])) continue;
			// '%' is doubled so decodeState's one whole-string percent-decode leaves the codec's own %XX escapes intact.
			parts.push(extName + '(' + String(codec.serialize(ext[extName])).replaceAll('%', '%25') + ')');
		}
		return parts.join(';');
	}

	// -------------------------------------------------------------------------------------------------------------
	// ClauseParser grammar (JS mirror of org.apache.juneau.commons.beanquery.ClauseParser) - the SAME grammar the
	// one `search` string and the one `opts` string use server-side.  A filter body is a list of `key=value` clauses:
	//   - top-level commas (outside parentheses) separate clauses; a comma inside parens is protected ($in(A,B));
	//   - the FIRST UNESCAPED `=` in a clause splits key from value (later `=` stay verbatim in the value);
	//   - backslash escapes decode to literals: \, -> comma, \= -> equals, \\ -> backslash, \$ -> dollar (any other
	//     \ is left as-is); a LEADING $ in a key is escaped on encode so it is never misread as a function-call token.
	// This is deliberately NOT a second grammar: it is a byte-for-byte port of the Java rules so the client and the
	// server read a `?state=` filter body identically.
	// -------------------------------------------------------------------------------------------------------------

	/** Escapes a single key so it can be spliced into a clause without changing its meaning (mirror of ClauseParser.escape). */
	function clauseEscape(s) {
		if (s == null) return s;
		let sb = '';
		for (let i = 0; i < s.length; i++) {
			const c = s.charAt(i);
			// A leading '$' and any of the grammar's own separators (backslash, comma, equals) get one escaping backslash.
			if ((i === 0 && c === '$') || c === '\\' || c === ',' || c === '=') sb += '\\';
			sb += c;
		}
		return sb;
	}

	/** Appends one escape sequence: \, / \= / \\ / \$ collapse; any other following char keeps the backslash. */
	function appendUnescaped(buf, c) {
		if (c === ',' || c === '=' || c === '\\' || c === '$') return buf + c;
		return buf + '\\' + c;
	}

	/** Whether `s` contains an unescaped `=` (gate for sort bodies; mirrors the prior indexOfUnescapedEquals > 0 check). */
	function hasUnescapedEquals(s) {
		let escaped = false;
		for (let i = 0; i < s.length; i++) {
			const c = s.charAt(i);
			if (escaped) escaped = false;
			else if (c === '\\') escaped = true;
			else if (c === '=') return true;
		}
		return false;
	}

	/**
	 * ClauseParser state machine (mirror of Java ClauseParser.parse).  Returns an ordered list of
	 * `{ key, value }` (key stripped; blank keys omitted).
	 *
	 * S1: Reading key (looking for unescaped '=' or top-level ',' or end).
	 * S2: Saw '\', next char is a key literal.
	 * S3: Reading value (looking for top-level ',' or end); '(' / ')' adjust depth.
	 * S4: Saw '\', next char is a value literal.
	 */
	function parseClauses(s) { // NOSONAR javascript:S3776 -- URL state parsing; complexity is inherent
		const out = [];
		if (s == null || s === '') return out;
		const S1 = 1, S2 = 2, S3 = 3, S4 = 4;
		let state = S1, key = '', value = '', depth = 0;
		const len = s.length;

		function putClause() {
			const k = key.trim();
			if (k !== '') out.push({ key: k, value: value });
			key = '';
			value = '';
			depth = 0;
		}

		for (let i = 0; i <= len; i++) {
			const end = i === len;
			const c = end ? ',' : s.charAt(i); // Synthetic comma flushes the final clause.

			if (state === S1) {
				if (end || (c === ',' && depth === 0)) {
					putClause();
				} else if (c === '\\') {
					state = S2;
				} else if (c === '=') {
					state = S3;
				} else {
					if (c === '(') depth++;
					else if (c === ')' && depth > 0) depth--;
					key += c;
				}
			} else if (state === S2) {
				if (end) {
					key += '\\';
					putClause();
				} else {
					key = appendUnescaped(key, c);
					state = S1;
				}
			} else if (state === S3) {
				if (end || (c === ',' && depth === 0)) {
					putClause();
					state = S1;
				} else if (c === '\\') {
					state = S4;
				} else {
					if (c === '(') depth++;
					else if (c === ')' && depth > 0) depth--;
					value += c;
				}
			} else if (state === S4) {
				if (end) {
					value += '\\';
					putClause();
				} else {
					value = appendUnescaped(value, c);
					state = S3;
				}
			}
		}
		return out;
	}

	/**
	 * Decodes a `state` value into a live-state object.  An unknown directive (e.g. a host-app `subview`) is dropped, so
	 * nested-table or View-Settings state can never leak in.  Always returns an object (never null); read
	 * emptiness via {@link isEmptyState}.
	 *
	 * <p>
	 * State machine over the directive stream (top-level `;` separators; parentheses protect nested `;`):
	 * S1: Reading directive name (looking for '(' or top-level ';' / end).
	 * S2: Reading directive body inside balanced parentheses.
	 * S3: After a matching `)`, only whitespace is allowed until `;` / end (else the directive is dropped — same
	 *     as the prior {@code parseDirective} requirement that the token end with `)`).
	 * S4: Discarding until the next top-level `;` after a malformed directive.
	 */
	function decodeState(str) { // NOSONAR javascript:S3776 -- URL state parsing; complexity is inherent
		const state = { tab: null, filters: [], search: '', sort: [], ext: {} };
		if (str == null) return state;
		let raw = String(str);
		if (raw.includes('%')) {
			try { raw = decodeURIComponent(raw); } catch (e) { /* keep raw on a malformed %-sequence */ } // NOSONAR javascript:S2486 -- a malformed %-sequence keeps the raw text
		}

		const S1 = 1, S2 = 2, S3 = 3, S4 = 4;
		let st = S1, name = '', body = '', depth = 0, pendingName = '', pendingBody = '';
		const len = raw.length;

		function applyDirective(n, b) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
			n = n.trim();
			if (n === '') return;
			if (n === 'tab') {
				state.tab = decodeArg(b);
			} else if (n === 'filter') {
				// Filter body: ClauseParser clauses; keep only non-empty column+expr pairs (URL-state contract).
				const clauses = parseClauses(b);
				for (const clause of clauses) {
					const column = clause.key;
					const expr = clause.value;
					if (column !== '' && expr !== '') state.filters.push({ column: column, expr: expr });
				}
			} else if (n === 'search') {
				state.search = decodeArg(b);
			} else if (n === 'sort') {
				// Require an unescaped '=' (a bare `col` is not a sort directive); every clause is one key, in order.
				if (! hasUnescapedEquals(b)) return;
				for (const clause of parseClauses(b)) {
					if (clause.key !== '' && clause.value !== '' && state.sort.length < MAX_SORT_KEYS) {
						state.sort.push({ column: clause.key, dir: clause.value });
					}
				}
			} else if (registry[n]) {
				try {
					state.ext[n] = registry[n].codec.parse(b);
				} catch (e) {
					// E-JS-68: the directive is dropped; tab/filter/sort already decoded are kept.
					console.error('[juneau-urlstate] E-JS-68: url-state directive \'' + n + '\' could not be parsed: ' + (e?.message || e));
				}
			}
			// An unregistered directive name is dropped.
		}

		function flushPending() {
			if (pendingName !== '' || pendingBody !== '')
				applyDirective(pendingName, pendingBody);
			pendingName = '';
			pendingBody = '';
		}

		function clearAll() {
			name = '';
			body = '';
			depth = 0;
			pendingName = '';
			pendingBody = '';
		}

		for (let i = 0; i <= len; i++) {
			const end = i === len;
			const c = end ? ';' : raw.charAt(i); // Synthetic ';' flushes a trailing directive.

			if (st === S1) {
				if (end || c === ';') {
					clearAll();
				} else if (c === '(') {
					st = S2;
					depth = 1;
					body = '';
				} else {
					name += c;
				}
			} else if (st === S2) {
				if (end) {
					// Unclosed paren - drop (prior parseDirective required a trailing ')').
					clearAll();
					st = S1;
				} else if (c === '(') {
					depth++;
					body += c;
				} else if (c === ')') {
					depth--;
					if (depth === 0) {
						pendingName = name;
						pendingBody = body;
						name = '';
						body = '';
						st = S3;
					} else {
						body += c;
					}
				} else {
					body += c;
				}
			} else if (st === S3) {
				if (end || c === ';') {
					flushPending();
					clearAll();
					st = S1;
				} else if (c === ' ' || c === '\t' || c === '\n' || c === '\r') {
					// Whitespace between ')' and ';' is tolerated the same way token.trim() was.
				} else {
					// Junk after ')' — drop the whole directive (prior parseDirective null).
					clearAll();
					st = S4;
				}
			} else if (st === S4) {
				if (end || c === ';') {
					clearAll();
					st = S1;
				}
			}
		}
		return state;
	}

	/** Whether a decoded state carries no tab, no filters, and no sort (i.e. nothing to restore); registered directives count too. */
	function isEmptyState(state) {
		if (! state) return true;
		if (! isBlank(state.tab) || (state.filters?.length > 0)
			|| (typeof state.search === 'string' && state.search !== '') || sortList(state.sort).length > 0) {
			return false;
		}
		const ext = state.ext || {};
		for (const name of Object.keys(ext)) {
			const codec = registry[name]?.codec;
			if (codec && ! extValueEmpty(codec, ext[name])) return false;
		}
		return true;
	}

	// -------------------------------------------------------------------------------------------------------------
	// Query-string plumbing (pure string work; no globals)
	// -------------------------------------------------------------------------------------------------------------

	/** Reads and decodes the `state` parameter out of a location.search string, or null when it is absent. */
	function readFromSearch(search) {
		if (search == null) return null;
		let s = String(search);
		if (s.startsWith('?')) s = s.substring(1);
		if (s === '') return null;
		const parts = s.split('&');
		const prefix = STATE_PARAM + '=';
		for (const part of parts) {
			if (part.startsWith(prefix)) return decodeState(part.substring(prefix.length));
		}
		return null;
	}

	/** Rebuilds a search string, replacing (or dropping, when `encoded` is empty) the `state` param and keeping the rest. */
	function buildSearch(existingSearch, encoded) {
		let s = existingSearch == null ? '' : String(existingSearch);
		if (s.startsWith('?')) s = s.substring(1);
		const kept = [];
		const prefix = STATE_PARAM + '=';
		if (s !== '') {
			const parts = s.split('&');
			for (const part of parts) {
				if (part !== '' && ! part.startsWith(prefix)) kept.push(part);
			}
		}
		if (encoded && encoded !== '') kept.push(prefix + encoded);
		return kept.length ? '?' + kept.join('&') : '';
	}

	// -------------------------------------------------------------------------------------------------------------
	// Runtime glue (history / location / navigator passed in, so this is testable without a browser)
	// -------------------------------------------------------------------------------------------------------------

	/**
	 * Syncs the live address bar to the current state via history.replaceState.  A
	 * no-op (returning false) under the clean-address option, or when history/location are unusable - the
	 * address bar then stays clean while the user works, and only Copy link carries the state.
	 */
	function writeToAddressBar(history, location, state, opts) {
		if (opts?.clean) return false;
		if (typeof history?.replaceState !== 'function' || ! location) return false;
		const newSearch = buildSearch(location.search, encodeState(state));
		const path = (location.pathname || '') + newSearch + (location.hash || '');
		try { history.replaceState(history.state || null, '', path); } catch (e) { return false; } // NOSONAR javascript:S2486 -- replaceState can throw (sandboxed frames); report false
		return true;
	}

	/**
	 * Writes every page source's current value into the address bar, keeping the rest of the live state (tab, filters,
	 * sort, other directives, other query params).  A null or empty value drops that directive.  Under the clean-address
	 * option ({@code opts.clean}) the address bar is left alone, as for {@link writeToAddressBar}.
	 */
	function syncPage(opts) {
		if (! Object.keys(pageSources).length) return false;
		if (opts?.clean) {
			return false;
		}
		const state = readFromSearch(window.location?.search) || decodeState('');
		state.ext = state.ext || {};
		for (const name of Object.keys(pageSources)) {
			const value = pageSources[name]();
			if (value == null || extValueEmpty(registry[name].codec, value)) delete state.ext[name];
			else state.ext[name] = value;
		}
		return writeToAddressBar(window.history, window.location, state, { clean: false });
	}

	/** The live address bar's parsed value for the registered directive `name`, or undefined when absent or unregistered. */
	function currentDirective(name) {
		if (! registry[name]) return undefined;
		const state = readFromSearch(window.location?.search);
		return state?.ext && name in state.ext ? state.ext[name] : undefined;
	}

	/**
	 * Builds the full shareable URL for the current state - ALWAYS carrying `?state=` even under the clean-address
	 * option (that is the whole point of Copy link: the clipboard URL restores state even when the address bar did
	 * not show it).
	 */
	function buildShareUrl(location, state) {
		if (! location) return '';
		const newSearch = buildSearch(location.search, encodeState(state));
		return (location.origin || '') + (location.pathname || '') + newSearch + (location.hash || '');
	}

	/** The longest Copy-link URL, in characters of the final URL.  It bounds the link only, never saving or the address bar. */
	const MAX_SHARE_URL_LENGTH = 4096;

	/**
	 * Like {@link buildShareUrl}, but refuses a final URL longer than {@link MAX_SHARE_URL_LENGTH}:
	 * {@code {ok, url, reason}}, where {@code reason} is {@code 'too-long'} when it was refused.
	 */
	function buildShareUrlChecked(location, state) {
		const url = buildShareUrl(location, state);
		if (url.length > MAX_SHARE_URL_LENGTH) {
			return { ok: false, url: url, reason: 'too-long' };
		}
		return { ok: true, url: url, reason: null };
	}

	/** Writes `text` to the clipboard via the async Clipboard API; resolves false (never throws) where it is absent/denied. */
	function copy(navigatorLike, text) {
		try {
			if (typeof navigatorLike?.clipboard?.writeText === 'function')
				return Promise.resolve(navigatorLike.clipboard.writeText(text)).then(function () { return true; }, function () { return false; });
		} catch (e) { /* fall through to the resolved-false path */ } // NOSONAR javascript:S2486 -- falls through to the resolved-false path
		return Promise.resolve(false);
	}

	/**
	 * Whether the primary datatable opted into the clean-address option.  Read from the view's
	 * VIEW_META `cleanAddress` boolean, or the host table's `data-juneau-clean-address="true"` attribute.
	 */
	function cleanAddressEnabled(view, table) {
		if (view?.cleanAddress === true) return true;
		const attr = table?.dataset?.juneauCleanAddress ?? null;
		return attr === 'true' || attr === '1';
	}

	/**
	 * Open precedence: `?state=` WINS over the browser store for tab / filters / sort.  It does
	 * NOT replace the recipient's saved View Settings - those are a separate store facet this codec never touches, so
	 * "wins" here means only "which tab/filter/sort object the caller applies to the live grid".
	 */
	function resolveOpenState(urlState, storeState) {
		return (! isEmptyState(urlState)) ? urlState : (storeState || null);
	}

	NS.urlState = {
		STATE_PARAM: STATE_PARAM,
		encode: encodeState,
		decode: decodeState,
		isEmptyState: isEmptyState,
		readFromSearch: readFromSearch,
		buildSearch: buildSearch,
		writeToAddressBar: writeToAddressBar,
		buildShareUrl: buildShareUrl,
		buildShareUrlChecked: buildShareUrlChecked,
		MAX_SHARE_URL_LENGTH: MAX_SHARE_URL_LENGTH,
		MAX_SORT_KEYS: MAX_SORT_KEYS,
		copy: copy,
		cleanAddressEnabled: cleanAddressEnabled,
		resolveOpenState: resolveOpenState,
		registerDirective: registerDirective,
		hasDirective: hasDirective,
		registerPageSource: registerPageSource,
		syncPage: syncPage,
		currentDirective: currentDirective,
		directiveCodec: directiveCodec,
		directiveNames: directiveNames,
		encodeArg: encodeArg,
		decodeArg: decodeArg,
		builtins: { window: windowDirectiveCodec, ids: idsDirectiveCodec, day: dayDirectiveCodec, group: groupDirectiveCodec, view: viewDirectiveCodec },
		// Needs a live table, which this DOM-free module never has: delegates to juneau-views.js at call time, so
		// either script load order works.
		setDirective: function (tableEl, name, value) {
			const run = NS.init?.setUrlStateDirective;
			if (typeof run !== 'function') {
				console.error('[juneau-urlstate] E-JS-67: setDirective needs juneau-views.js loaded');
				return false;
			}
			return run(tableEl, name, value);
		}
	};
})();
