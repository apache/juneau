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
 * juneau-config.js - opt-in column-configurator persistence + pure config-application layer.
 *
 * This file is loaded AFTER juneau-views.js (a template <script> include the consumer adds - NOT a dynamic
 * fetch) and extends the SAME window.JuneauViews namespace.  A
 * non-configurable table never loads it and pays nothing.
 *
 * Contents:
 *   - async persistence SPI, strict localStorage key codec (enc/dec), localStorage provider.
 *   - pure DOM-free config-application layer - computeEffectiveColumns / validateView / saved-view
 *     (de)serialization / dtIndex (the INDEX MODEL only).
 *   - resolveOpenEntryAsync (awaited, bounded, before first draw) + applyView (programmatic reinit entry point).
 *   - View-tab chooser UI, XSS textContent painting, mountChooser seam.
 *   - ribbon toggle persistence routes through this file's synchronous getItem/setItem
 *     (same exact keys as juneau-ribbon.js; never a Promise).
 *
 * Every provider implements the SAME seven-method async contract (Promise-based):
 * list/load/save/saveAndActivate/setActive/delete/getActive.  Each method
 * takes the LIVE table element as its first argument (never a raw pageId/viewId string).  The localStorage provider
 * is the built-in implementation; a host may install its own through setPersistenceProvider.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = window.JuneauViews = window.JuneauViews || {};

	// ==================================================================================================================
	// PURE LOGIC LAYER  (no DOM, no jQuery, no DataTables, no localStorage/fetch - plain data in, plain data out)
	// ==================================================================================================================

	/**
	 * Blob schema version every saved-view blob carries - lets both backends refuse an unknown/newer shape
	 * deterministically rather than guess at it.
	 */
	const CURRENT_SCHEMA_VERSION = 2;

	/**
	 * Schema version of a saved-filter entry blob.  Distinct from {@link #CURRENT_SCHEMA_VERSION}, which stays the
	 * version of the View Settings page-state blob.
	 */
	const FILTER_SCHEMA_VERSION = 3;

	/** Key fragments of the retired saved-view storage, removed by the one-time sweep. */
	const OLD_VIEWS_INFIX = ".columns.views.";
	const OLD_ACTIVE_SUFFIX = ".columns.active";

	/** Pointer / name prefixes of the two built-in entries: the reset entry and a preset (or its override). */
	const DEFAULT_ENTRY = "Default";
	const PRESET_PREFIX = "@preset/";

	/** The display label of the Default entry; lazy so the catalog is read when the label is shown, not at load. */
	const defaultViewLabel = () => t("juneau.config.defaultView", "Default");

	/** Decoded-name cap - named so JS and the Java mixin reject at the exact same boundary. */
	const MAX_NAME_LEN = 128;

	/**
	 * Encoded key-SEGMENT cap - a DISTINCT number from {@link #MAX_NAME_LEN}: a 128-multibyte-char name can
	 * enc() to far more than 128 bytes, so the encoded cap must be named and checked independently of the decoded
	 * name cap.
	 */
	const MAX_ENCODED_SEGMENT_LEN = 512;

	/**
	 * The localStorage provider's per-(user,page,view)/per-blob/per-user bounds.
	 */
	const LOCALSTORAGE_MAX_VIEWS_PER_SCOPE = 50;      // localStorage provider cap
	const LOCALSTORAGE_MAX_BLOB_BYTES = 64 * 1024;    // localStorage provider cap
	const LOCALSTORAGE_MAX_VIEWS_PER_USER = 500;      // localStorage provider cap

	/** The shell attribute a page host stamps the page id onto - read via closest(...). */
	const PAGE_ID_ATTR = "data-juneau-page";

	/** The attribute juneau-views.js reads a table's own stable view id off (reused here - no new attribute). */
	const VIEW_ID_ATTR = "data-juneau-view";

	const KEY_ROOT = "juneau.view.";

	/** Blank/absent/whitespace-only - mirrors juneau-views.js's own isBlankToken so the two files agree by construction. */
	function isBlank(v) {
		return v == null || String(v).trim() === "";
	}

	/** Builds a typed persistence-SPI error. */
	function typedError(code, message) {
		const e = new Error(message);
		e.code = code;
		return e;
	}

	function malformedError(message) { return typedError("malformed", message); }
	function quotaError(message) { return typedError("quota", message); }
	function unavailableError(message) { return typedError("unavailable", message); }

	/**
	 * Normalizes ANY thrown value into the typed {code,message} shape ("typed failure, never silent
	 * success") - a value already carrying one of the four frozen codes passes through; a native localStorage
	 * quota/private-mode DOMException maps to 'quota'; anything else is 'unavailable' rather than swallowed.
	 */
	function toTypedError(e) {
		if (e?.code === "quota" || e?.code === "unavailable" || e?.code === "network" || e?.code === "malformed")
			return { code: e.code, message: e.message };
		if (e?.name === "QuotaExceededError" || e?.code === 22 || e?.code === 1014)
			return { code: "quota", message: "localStorage quota exceeded or blocked (private mode)" };
		return { code: "unavailable", message: e?.message ? e.message : String(e) };
	}

	/**
	 * Manual, dependency-free UTF-8 byte encoder (deliberately NOT TextEncoder - keeps this pure-logic function
	 * testable/portable with zero Web-API surface, matching the module's Option-B "no DOM/library" convention).
	 * Surrogate pairs are combined via codePointAt/advancing the loop index, so a >0xFFFF code point emits its
	 * correct 4-byte sequence rather than two separate (invalid) 3-byte ones.
	 */
	function utf8Encode(str) {
		const bytes = [];
		for (let i = 0; i < str.length; i++) {
			const code = str.codePointAt(i);
			if (code > 0xFFFF) i++;   // this code point consumed a trailing low surrogate too - skip it
			if (code < 0x80) {
				bytes.push(code);
			} else if (code < 0x800) {
				bytes.push(0xC0 | (code >> 6), 0x80 | (code & 0x3F));
			} else if (code < 0x10000) {
				bytes.push(0xE0 | (code >> 12), 0x80 | ((code >> 6) & 0x3F), 0x80 | (code & 0x3F));
			} else {
				bytes.push(0xF0 | (code >> 18), 0x80 | ((code >> 12) & 0x3F), 0x80 | ((code >> 6) & 0x3F), 0x80 | (code & 0x3F));
			}
		}
		return bytes;
	}

	/** The inverse of {@link #utf8Encode} - rejects (throws a 'malformed' error) any invalid UTF-8 byte sequence. */
	function utf8Decode(bytes) {
		let out = "";
		let i = 0;
		while (i < bytes.length) {
			const b0 = bytes[i];
			let cp, len;
			if (b0 < 0x80) { cp = b0; len = 1; }
			else if ((b0 & 0xE0) === 0xC0) { cp = b0 & 0x1F; len = 2; }
			else if ((b0 & 0xF0) === 0xE0) { cp = b0 & 0x0F; len = 3; }
			else if ((b0 & 0xF8) === 0xF0) { cp = b0 & 0x07; len = 4; }
			else throw malformedError("invalid UTF-8 lead byte in encoded segment");
			if (i + len > bytes.length) throw malformedError("truncated UTF-8 sequence in encoded segment");
			for (let j = 1; j < len; j++) {
				const b = bytes[i + j];
				if ((b & 0xC0) !== 0x80) throw malformedError("invalid UTF-8 continuation byte in encoded segment");
				cp = (cp << 6) | (b & 0x3F);
			}
			out += String.fromCodePoint(cp);
			i += len;
		}
		return out;
	}

	/** The exact allowed raw (never-escaped) segment alphabet - a single ASCII char test. */
	function isSafeSegmentChar(ch) {
		return (ch >= "a" && ch <= "z") || (ch >= "A" && ch <= "Z") || (ch >= "0" && ch <= "9") || ch === "_" || ch === "-";
	}

	function hex2Upper(b) {
		const h = b.toString(16).toUpperCase();
		return h.length < 2 ? "0" + h : h;
	}

	/**
	 * Strict segment encoder.  Percent-encodes every UTF-8 byte OUTSIDE the
	 * alphabet [A-Za-z0-9_-] as "%HH" with UPPERCASE hex - deliberately NOT encodeURIComponent (which leaves
	 * ".", "!", "~", "*", "'", "(", ")" and space unescaped; an unescaped "." would climb this grammar's "."
	 * path separator).  This is the STORAGE-KEY encoder only - never a wire/query-string encoder.
	 */
	function encSegment(s) {
		const str = s == null ? "" : String(s);
		const bytes = utf8Encode(str);
		let out = "";
		for (const b of bytes) {
			const ch = b < 128 ? String.fromCodePoint(b) : null;
			out += (ch != null && isSafeSegmentChar(ch)) ? ch : ("%" + hex2Upper(b));
		}
		return out;
	}

	/**
	 * The exact inverse of {@link #encSegment} - throws a typed 'malformed' error (never a lenient best-effort
	 * decode) on: a "%" not followed by exactly two hex digits, lowercase hex digits (the canon is uppercase), or
	 * any RAW character outside the safe alphabet that was not percent-encoded (a spec-compliant encoder would
	 * never have left it raw, so accepting it here would silently accept a non-canonical key).
	 */
	function decSegment(s) {
		const str = s == null ? "" : String(s);
		const bytes = [];
		let i = 0;
		while (i < str.length) {
			const ch = str.charAt(i);
			if (ch === "%") {
				const hex = str.slice(i + 1, i + 3);
				if (!/^[0-9A-F]{2}$/.test(hex))
					throw malformedError("non-canonical percent-encoding at offset " + i + " in '" + str + "'");
				bytes.push(Number.parseInt(hex, 16));
				i += 3;
			} else {
				if (!isSafeSegmentChar(ch))
					throw malformedError("illegal raw character '" + ch + "' at offset " + i + " in '" + str + "'");
				bytes.push(ch.codePointAt(0));
				i += 1;
			}
		}
		return utf8Decode(bytes);
	}

	/**
	 * Builds the scope segment: {@code enc(pageId)~enc(viewId)} for a page-embedded view, or bare
	 * {@code enc(viewId)} for a standalone one.  The "~" join is outside the allowed segment alphabet, so it can
	 * never appear INSIDE an encoded segment - two encoded segments joined by it can always be split back apart
	 * unambiguously.  Page-qualification is load-bearing (not "view-only for simplicity"): two different pages
	 * embedding a view with the same ViewDef.id would otherwise collide on one shared column-configuration namespace.
	 */
	function scopeKey(pageId, viewId) {
		return isBlank(pageId) ? encSegment(viewId) : (encSegment(pageId) + "~" + encSegment(viewId));
	}

	function viewsPrefixKey(scope) { return KEY_ROOT + scope + ".filters.items."; }
	function viewKeyFor(scope, encodedName) { return viewsPrefixKey(scope) + encodedName; }
	function activeKeyFor(scope) { return KEY_ROOT + scope + ".filters.active"; }

	/** "Default" (case-insensitive) is reserved - it IS the catalog defaults and can never be a saved-view name. */
	function isReservedName(name) {
		return String(name).trim().toLowerCase() === "default";
	}

	/**
	 * The wire-side name check: blank/reserved/too-long - applied to the raw DECODED name.  Deliberately does NOT touch
	 * encSegment/MAX_ENCODED_SEGMENT_LEN - that check is
	 * localStorage-key-specific (see validateNameForLocalStorage below).
	 */
	function validateNameBasic(name) {
		if (name == null) return { ok: false, code: "malformed", message: t("juneau.config.nameNull", "saved-view name must not be null") };
		const s = String(name);
		if (s.trim().length === 0) return { ok: false, code: "malformed", message: t("juneau.config.nameBlank", "saved-view name must not be blank") };
		if (s.length > MAX_NAME_LEN)
			return { ok: false, code: "malformed", message: t("juneau.config.nameTooLong", "saved-view name exceeds MAX_NAME_LEN ({max})", {max: MAX_NAME_LEN}) };
		if (isReservedName(s))
			return { ok: false, code: "malformed", message: t("juneau.config.nameReserved", "'Default' is reserved and cannot be used as a saved-view name") };
		if (s.startsWith(PRESET_PREFIX)) {
			return { ok: false, code: "malformed", message: t("juneau.config.namePrefixReserved", "names starting with '{prefix}' are reserved", {prefix: PRESET_PREFIX}) };
		}
		return { ok: true };
	}

	/**
	 * The name check for an entry about to be stored: a user name passes {@link #validateNameBasic}; a
	 * {@code @preset/<id>} override name passes only when the entry's {@code preset.id} matches that id.
	 */
	function validateEntryName(name, entry) {
		const s = name == null ? "" : String(name);
		if (!s.startsWith(PRESET_PREFIX)) {
			return validateNameBasic(name);
		}
		const id = s.slice(PRESET_PREFIX.length);
		if (id === "" || s.length > MAX_NAME_LEN || entry?.preset?.id !== id) {
			return { ok: false, code: "malformed", message: t("juneau.config.presetIdMismatch", "a preset override must carry the matching preset id") };
		}
		return { ok: true };
	}

	/**
	 * The localStorage-only name check: {@link #validateNameBasic} PLUS the encoded-segment length cap -
	 * the localStorage provider is the one place a name is actually enc()'d into a storage key, so it is the one
	 * place MAX_ENCODED_SEGMENT_LEN can be exceeded independently of MAX_NAME_LEN.
	 */
	function validateNameForLocalStorage(name, entry) {
		const basic = validateEntryName(name, entry);
		if (!basic.ok) return basic;
		const encoded = encSegment(name);
		if (encoded.length > MAX_ENCODED_SEGMENT_LEN)
			return { ok: false, code: "malformed",
				message: t("juneau.config.encodedNameTooLong", "encoded saved-view name exceeds MAX_ENCODED_SEGMENT_LEN ({max})", {max: MAX_ENCODED_SEGMENT_LEN}) };
		return { ok: true, encoded: encoded };
	}

	/**
	 * The dangling-active resolution rule, applied uniformly to EVERY provider's raw list()
	 * result by the public facade below (never duplicated per-provider): if `active` does not name any view
	 * actually present in `views`, the runtime treats it as Default (never an error, never a crash) and flags
	 * `dangling:true` so a caller can surface the required one-time notice.  Covers the concurrent hole "tab A
	 * writes blob X, tab B deletes X, tab A flips active to X": the flip is honored, but this resolution turns
	 * the now-missing X back into Default rather than an empty/broken table.
	 */
	function resolveActiveAgainstViews(active, views, knownPresets) {
		if (active == null) return { name: null, dangling: false };
		if (active === DEFAULT_ENTRY) {
			return { name: active, dangling: false };
		}
		const found = (views || []).some(function (v) { return v?.name === active; });
		if (found) {
			return { name: active, dangling: false };
		}
		if (active.startsWith(PRESET_PREFIX) && (knownPresets || []).includes(active.slice(PRESET_PREFIX.length))) {
			return { name: active, dangling: false };
		}
		return { name: null, dangling: true };
	}

	/** Rejects an unknown/newer blob schemaVersion as 'malformed' - never crashes. */
	function assertSupportedSchema(blob) {
		if (blob?.schemaVersion !== CURRENT_SCHEMA_VERSION)
			throw malformedError("saved-view blob has an unsupported schemaVersion (expected " + CURRENT_SCHEMA_VERSION + ")");
		return blob;
	}

	/**
	 * Parses a saved-filter entry (object or JSON string).  Returns {@code null} for anything that is not a current
	 * schema-3 entry, so a stale or hand-edited blob resolves like a missing one.
	 */
	function deserializeFilterEntry(raw) {
		let blob = raw;
		if (typeof raw === "string") {
			try { blob = JSON.parse(raw); }
			catch (e) { return null; } // NOSONAR javascript:S2486 -- an unparsable entry resolves as missing
		}
		if (blob == null || typeof blob !== "object" || blob.schemaVersion !== FILTER_SCHEMA_VERSION) {
			return null;
		}
		return blob;
	}

	/**
	 * Builds the persisted entry blob: {@code {schemaVersion, name, filter:{search,columns}, sort:[{column,dir}],
	 * view, preset, updatedAt}}.  {@code view} is a full View Settings blob; {@code preset} is null or {@code {id}}.
	 */
	function serializeFilterEntry(entry) {
		const out = {
			schemaVersion: FILTER_SCHEMA_VERSION,
			name: entry?.name == null ? null : String(entry.name),
			filter: {
				search: entry?.filter?.search == null ? "" : String(entry.filter.search),
				columns: { ...entry?.filter?.columns },
				options: { ...entry?.filter?.options }
			},
			sort: Array.isArray(entry?.sort) ? entry.sort.map(function (k) { return { column: String(k.column), dir: String(k.dir) }; }) : [],
			view: entry?.view == null ? null : entry.view,
			preset: entry?.preset?.id == null ? null : { id: String(entry.preset.id) },
			updatedAt: entry?.updatedAt == null ? Date.now() : entry.updatedAt
		};
		const group = compactGroup(entry?.group);
		if (group) {
			out.group = group;
		}
		return out;
	}

	/** Rejects anything that is not a current saved-filter entry as 'malformed'. */
	function assertSupportedEntry(blob) {
		if (blob?.schemaVersion !== FILTER_SCHEMA_VERSION) {
			throw malformedError("saved-filter entry has an unsupported schemaVersion (expected " + FILTER_SCHEMA_VERSION + ")");
		}
		return blob;
	}

	/**
	 * Resolves the enclosing page id: {@code table.closest('[data-juneau-page]')}'s OWN attribute value,
	 * falling back to null (standalone) when there is no page shell.  This is the CONTRACT, not a convenience
	 * read: a host that wants page-qualification must stamp this exact attribute rather than inventing a parallel
	 * one.  HTML-slot nav stamps it on {@code .juneau-page-nav}.
	 */
	function resolvePageId(table) {
		const host = table?.closest ? table.closest("[" + PAGE_ID_ATTR + "]") : null;
		const v = host ? host.dataset.juneauPage : null;
		return isBlank(v) ? null : v;
	}

	/** Resolves the table's own stable view id - reuses the SAME attribute juneau-views.js's initTable reads. */
	function resolveViewId(table) {
		const v = table ? table.dataset.juneauView : null;
		return isBlank(v) ? null : v;
	}

	// ==================================================================================================================
	// PURE CONFIG-APPLICATION LAYER
	// ==================================================================================================================

	/** True when `arr` contains the same value more than once (strict equality). */
	function hasDuplicateEntries(arr) {
		if (!arr || arr.length < 2) return false;
		const seen = Object.create(null);
		for (const v of arr) {
			const k = String(v);
			if (seen[k]) return true;
			seen[k] = true;
		}
		return false;
	}

	/** Catalog → Map<dataKey, column> (first wins if the author somehow duplicated a data key). */
	function catalogByData(catalog) {
		const map = Object.create(null);
		(catalog || []).forEach(function (c) {
			if (c?.data != null && map[c.data] == null) map[c.data] = c;
		});
		return map;
	}

	/** Shallow-copies the own-enumerable keys of `meta` into a fresh object, or returns `undefined` when absent. */
	function copyMeta(meta) {
		if (!meta) return undefined;
		const out = {};
		for (const k in meta) if (Object.hasOwn(meta, k)) out[k] = meta[k];
		return out;
	}

	/** One `popover.fields[]` entry, copied by {@link #copyPopover}. */
	function copyPopoverField(f) {
		if (!f || typeof f !== "object") return f;
		const g = { data: f.data };
		if (f.title != null) g.title = f.title;
		if (f.render != null) {
			if (typeof f.render === "string") {
				g.render = f.render;
			} else {
				g.render = { id: f.render.id };
				if (f.render.meta) g.render.meta = copyMeta(f.render.meta);
			}
		}
		return g;
	}

	function copyPopover(p) {
		if (!p || typeof p !== "object") return p;
		const out = {};
		if (p.title != null) out.title = p.title;
		if (p.fields) out.fields = p.fields.map(copyPopoverField);
		return out;
	}

	/**
	 * Shallow-copies a catalog column into an effective-column model.  Nested `render` / `formats` are copied so a
	 * later format swap cannot mutate the live catalog object the VIEW_META sidecar handed us.
	 */
	function copyCatalogColumn(col) { // NOSONAR javascript:S3776 - one copy over every column facet
		const out = {
			data: col.data,
			orderable: col.orderable,
			searchable: col.searchable,
			pinned: col.pinned,
			defaultVisible: col.defaultVisible
		};
		if (col.name != null) out.name = col.name;
		if (col.title != null) out.title = col.title;
		if (col.href != null) out.href = col.href;
		if (col.className != null) out.className = col.className;
		["width", "minWidth", "maxWidth", "priority"].forEach(function (k) { if (col[k] != null) out[k] = col[k]; });
		if (col.resizable === false) {
			out.resizable = false;
		}
		if (col.formats) out.formats = col.formats.slice();
		if (col.render != null) {
			if (typeof col.render === "string") {
				out.render = col.render;
			} else {
				out.render = { id: col.render.id };
				if (col.render.meta) out.render.meta = copyMeta(col.render.meta);
				if (col.render.popover) out.render.popover = copyPopover(col.render.popover);
			}
		}
		return out;
	}

	/**
	 * Format-swap helper: replace ONLY the renderer id, keeping any existing `meta` (and leaving column
	 * `href` on the column itself — {@link #mergeMeta} in juneau-views.js still folds href into meta at display
	 * time).  Accepts both the wire object form `{id,meta}` and the compact string sugar `"id:field"`.
	 */
	function swapRenderId(render, newId) {
		if (render == null || render === "") return { id: newId };
		if (typeof render === "string") {
			const i = render.indexOf(":");
			if (i < 0) return { id: newId };
			return { id: newId, meta: { field: render.substring(i + 1) } };
		}
		const out = { id: newId };
		if (render.meta) out.meta = copyMeta(render.meta);
		if (render.popover) out.popover = copyPopover(render.popover);
		return out;
	}

	/**
	 * Default visible set when a saved view omits `visible`: each catalog column contributes iff
	 * `defaultVisible !== false`, and pinned columns are always included regardless of defaultVisible.
	 */
	function defaultVisibleKeys(catalog) {
		const out = [];
		(catalog || []).forEach(function (c) {
			if (c?.data == null) return;
			if (c.pinned || c.defaultVisible !== false) out.push(c.data);
		});
		return out;
	}

	/** Resolves `view.order`: explicit order with unknown ids dropped/catalog ids appended, or catalog order when absent. */
	function resolveOrder(view, byData, catalogOrder) {
		if (view.order == null) return { ok: true, order: catalogOrder.slice() };
		if (!Array.isArray(view.order))
			return { ok: false, code: "malformed", message: "saved-view order must be an array" };
		if (hasDuplicateEntries(view.order))
			return { ok: false, code: "malformed", message: "saved-view order contains duplicate column ids" };
		const order = [];
		view.order.forEach(function (id) {
			if (byData[id] != null) order.push(id);
		});
		catalogOrder.forEach(function (id) {
			if (!order.includes(id)) {
				order.push(id);
			}
		});
		return { ok: true, order: order };
	}

	/**
	 * Resolves `view.visible` before the pinned-column / at-least-one-visible repairs: explicit visible ids
	 * with unknowns dropped, or each column's {@code defaultVisible ?? true} when absent.
	 */
	function resolveVisible(view, byData, cols) {
		if (view.visible == null) return { ok: true, visible: defaultVisibleKeys(cols) };
		if (!Array.isArray(view.visible))
			return { ok: false, code: "malformed", message: "saved-view visible must be an array" };
		if (hasDuplicateEntries(view.visible))
			return { ok: false, code: "malformed", message: "saved-view visible contains duplicate column ids" };
		const visible = [];
		view.visible.forEach(function (id) {
			if (byData[id] != null) visible.push(id);
		});
		return { ok: true, visible: visible };
	}

	/** `view.labels` overrides for known columns only (unknown column ids are dropped). */
	function resolveLabels(view, byData) {
		const labels = {};
		if (view.labels && typeof view.labels === "object") {
			for (const k in view.labels) {
				if (Object.hasOwn(view.labels, k) && byData[k] != null)
					labels[k] = view.labels[k];
			}
		}
		return labels;
	}

	/** `view.formats` overrides for known columns, constrained to that column's declared `formats` list. */
	function resolveFormats(view, byData) {
		const formats = {};
		if (view.formats && typeof view.formats === "object") {
			for (const k in view.formats) {
				if (!Object.hasOwn(view.formats, k) || byData[k] == null) continue;
				const fmt = view.formats[k];
				const allowed = byData[k].formats;
				// Constrain to the column's declared formats list — drop (never apply) an undeclared override.
				if (Array.isArray(allowed) && allowed.includes(fmt)) {
					formats[k] = fmt;
				}
			}
		}
		return formats;
	}

	/**
	 * Normalizes the optional {@code widths} facet: a map of column key to pixel width.  Entries whose value is not a
	 * finite positive number are dropped.  Keys for unknown or hidden columns are kept (they are ignored when the layout
	 * is applied), so a width survives a column being hidden and shown again.  Widths are clamped at apply time.
	 */
	function normalizeWidths(raw) {
		const out = {};
		if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
			return out;
		}
		for (const k in raw) {
			if (!Object.hasOwn(raw, k)) {
				continue;
			}
			const v = raw[k];
			if (typeof v === "number" && Number.isFinite(v) && v > 0) {
				out[k] = Math.round(v);
			}
		}
		return out;
	}

	/**
	 * Normalizes the optional {@code frozen} facet: a non-negative integer count of frozen data columns, or
	 * {@code null} when absent or invalid (the table then keeps its authored default).
	 */
	function normalizeFrozen(raw) {
		return (typeof raw === "number" && Number.isInteger(raw) && raw >= 0) ? raw : null;
	}

	/**
	 * Validates / normalizes a saved-view blob against a column catalog:
	 * <ul>
	 *   <li>pinned columns are always visible</li>
	 *   <li>≥1 visible column (repairs an all-hidden blob by forcing the first catalog column visible)</li>
	 *   <li>unknown column ids in visible/order/labels/formats are dropped</li>
	 *   <li>duplicate entries in `visible` OR `order` are rejected ({@code ok:false})</li>
	 *   <li>format overrides not in that column's declared `formats` list are dropped</li>
	 *   <li>absent `visible` ⇒ each column's {@code defaultVisible ?? true}; absent `order` ⇒ catalog order</li>
	 * </ul>
	 * Returns {@code {ok:true, view}} with a normalized blob, or {@code {ok:false, code, message}} on hard reject.
	 * {@code view == null} (the Default) is valid and returns {@code {ok:true, view:null}}.
	 */
	function validateView(view, catalog) {
		if (view == null) return { ok: true, view: null };
		if (typeof view !== "object")
			return { ok: false, code: "malformed", message: "saved view must be a plain object" };

		const cols = catalog || [];
		const byData = catalogByData(cols);
		const catalogOrder = cols.map(function (c) { return c.data; }).filter(function (d) { return d != null; });

		const orderResult = resolveOrder(view, byData, catalogOrder);
		if (!orderResult.ok) return orderResult;
		const order = orderResult.order;

		const visibleResult = resolveVisible(view, byData, cols);
		if (!visibleResult.ok) return visibleResult;
		let visible = visibleResult.visible;

		// Pinned columns are always visible (un-hideable but reorderable).
		cols.forEach(function (c) {
			if (c?.pinned && c.data != null && !visible.includes(c.data)) {
				visible.push(c.data);
			}
		});

		// ≥1 visible — repair an all-hidden blob rather than crash the table.
		if (visible.length === 0 && catalogOrder.length > 0)
			visible = [catalogOrder[0]];

		return {
			ok: true,
			view: {
				schemaVersion: view.schemaVersion != null ? view.schemaVersion : CURRENT_SCHEMA_VERSION,
				visible: visible,
				order: order,
				labels: resolveLabels(view, byData),
				formats: resolveFormats(view, byData),
				widths: normalizeWidths(view.widths),
				frozen: normalizeFrozen(view.frozen)
			}
		};
	}

	/**
	 * Layers a (possibly null = Default) saved view over the catalog to produce the ordered, visibility-tagged,
	 * relabeled, reformatted effective column model.  Runs {@link #validateView} first so unknown
	 * ids are dropped and format overrides are constrained; a hard-reject (duplicate ids) throws a typed
	 * {@code malformed} error for the load path to treat as Default.
	 *
	 * <p>Blank label overrides revert to the catalog {@code title}.  A format swap replaces only the renderer
	 * id — {@code render.meta} and column {@code href} are preserved.
	 */
	function computeEffectiveColumns(catalog, savedView) {
		const cols = catalog || [];
		const validated = validateView(savedView, cols);
		if (!validated.ok) throw malformedError(validated.message);
		const normalized = validated.view;   // null ⇒ Default

		const byData = catalogByData(cols);
		const order = normalized ? normalized.order : cols.map(function (c) { return c.data; });
		const visibleSet = Object.create(null);
		(normalized ? normalized.visible : defaultVisibleKeys(cols)).forEach(function (id) {
			visibleSet[id] = true;
		});
		cols.forEach(function (c) {
			if (c?.pinned && c.data != null) visibleSet[c.data] = true;
		});
		const visibleKeys = Object.keys(visibleSet);
		if (visibleKeys.length === 0 && order.length > 0) visibleSet[order[0]] = true;

		const out = [];
		order.forEach(function (dataKey) {
			const col = byData[dataKey];
			if (!col) return;
			const effective = copyCatalogColumn(col);

			// Label override — blank/whitespace reverts to the catalog title (persistence-only; no wire field).
			if (normalized?.labels && Object.hasOwn(normalized.labels, dataKey)) {
				const override = normalized.labels[dataKey];
				if (override != null && String(override).trim() !== "")
					effective.title = String(override);
				// else leave catalog title (blank-label revert)
			}

			// Format override — id swap only; meta + href preserved via copyCatalogColumn + swapRenderId.
			if (normalized?.formats && Object.hasOwn(normalized.formats, dataKey)) {
				effective.render = swapRenderId(col.render, normalized.formats[dataKey]);
			}

			effective.visible = !!visibleSet[dataKey];
			out.push(effective);
		});
		return out;
	}

	/**
	 * Deserializes a saved-view blob (object or JSON string) into a plain
	 * {@code {schemaVersion, visible, order, labels, formats}}.  Unknown/newer {@code schemaVersion}
	 * rejects as typed {@code malformed} via {@link #assertSupportedSchema}.
	 */
	function deserializeSavedView(raw) {
		let blob = raw;
		if (typeof raw === "string") {
			try { blob = JSON.parse(raw); }
			catch (e) { throw malformedError("saved-view blob is not valid JSON"); } // NOSONAR javascript:S2486 -- the parse failure is rethrown as a typed malformed error
		}
		assertSupportedSchema(blob);
		return {
			schemaVersion: blob.schemaVersion,
			visible: blob.visible == null ? null : Array.prototype.slice.call(blob.visible),
			order: blob.order == null ? null : Array.prototype.slice.call(blob.order),
			labels: (blob.labels && typeof blob.labels === "object") ? { ...blob.labels } : {},
			formats: (blob.formats && typeof blob.formats === "object") ? { ...blob.formats } : {},
			widths: normalizeWidths(blob.widths),
			frozen: normalizeFrozen(blob.frozen)
		};
	}

	/**
	 * Serializes a draft / normalized view into the persisted blob shape:
	 * {@code {schemaVersion, visible, order, labels, formats}}.  Blank label overrides are omitted (they mean
	 * "use catalog title"); empty {@code labels}/{@code formats} objects are still emitted so the schema stays
	 * stable for round-trips.
	 */
	/** Non-blank label overrides only (a blank override means "use catalog title" and is omitted from the blob). */
	function serializeLabels(view) {
		const out = {};
		if (!view?.labels || typeof view.labels !== "object") return out;
		for (const k in view.labels) {
			if (!Object.hasOwn(view.labels, k)) continue;
			const v = view.labels[k];
			if (v != null && String(v).trim() !== "") out[k] = String(v);
		}
		return out;
	}

	/** Format overrides only (nullish values are omitted from the blob). */
	function serializeFormats(view) {
		const out = {};
		if (!view?.formats || typeof view.formats !== "object") return out;
		for (const k in view.formats)
			if (Object.hasOwn(view.formats, k) && view.formats[k] != null) out[k] = view.formats[k];
		return out;
	}

	function serializeSavedView(view) {
		return {
			schemaVersion: CURRENT_SCHEMA_VERSION,
			visible: Array.isArray(view?.visible) ? view.visible.slice() : [],
			order: Array.isArray(view?.order) ? view.order.slice() : [],
			labels: serializeLabels(view),
			formats: serializeFormats(view)
		};
	}

	/**
	 * Builds the ACTUAL DataTables {@code opts.columns} index space:
	 * {@code [expander?] + [selection?] + effectiveColumns(including hidden, in order) + [actions?]}.
	 * Synthetic expander/selection/actions cells use {@code data:null} and a {@code _juneau} marker so they are never
	 * mistaken for a catalog column by {@link #dtIndex}.  Pure / DOM-free.
	 */
	function buildOptsColumnSpace(effectiveColumns, options) {
		const cols = [];
		if (options?.hasRowDetail)
			cols.push({ data: null, _juneau: "detail" });
		if (options?.hasSelection)
			cols.push({ data: null, _juneau: "selection" });
		(effectiveColumns || []).forEach(function (c) {
			cols.push({
				data: c.data,
				visible: c.visible !== false,
				title: c.title
			});
		});
		if (options?.hasActions)
			cols.push({ data: null, _juneau: "actions" });
		return cols;
	}

	/**
	 * The single DataTables index function: index of {@code dataKey} in the ACTUAL {@code opts.columns}
	 * array ({@link #buildOptsColumnSpace}).  Hidden columns stay in the array ({@code visible:false}), so this
	 * is NOT "Nth visible + selection offset".  Returns {@code -1} when the key is absent.
	 *
	 * <p>Load-bearing fixture: {@code [sel, A, B(hidden), C, actions]} → {@code dtIndex('C') === 3} (not 2).
	 */
	function dtIndex(dataKey, optsColumns) {
		if (!optsColumns) return -1;
		return optsColumns.findIndex(function (col) { return col?.data === dataKey; });
	}

	// ==================================================================================================================
	// LOCALSTORAGE PROVIDER  (the zero-config default)
	// ==================================================================================================================

	/**
	 * Builds the zero-config {@code localStorage} persistence provider.  Wraps every operation in a
	 * try/catch that maps a native quota/private-mode failure to the typed 'quota' error, resolves in a
	 * microtask (so a configurable table's compute-before-first-draw handshake, never has to show a
	 * loading placeholder for this provider), and listens for the {@code storage} event so an external tab's
	 * write can be reconciled (last-write-wins) - see {@code watchExternalChanges} below.
	 */
	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: every helper here is deliberately
	// unreachable outside `window.JuneauViews`, and hoisting it past the closing `})()` would leak it globally.
	function requireScope(table) {
		const viewId = resolveViewId(table);
		if (viewId == null)
			throw unavailableError("table has no " + VIEW_ID_ATTR + " id; cannot resolve a persistence scope");
		const pageId = resolvePageId(table);
		return { pageId: pageId, viewId: viewId, scope: scopeKey(pageId, viewId) };
	}

	/** Reads the raw active pointer.  A malformed (undecodable) stored value is passed through un-decoded -
	 *  it will simply never match a real (always-valid) view name, so it naturally resolves to the dangling/
	 *  Default path (resolveActiveAgainstViews) rather than needing a second failure mode here. */
	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function readActiveRaw(scope) {
		const raw = window.localStorage.getItem(activeKeyFor(scope));
		if (raw == null) return null;
		try { return decSegment(raw); } catch (e) { return raw; } // NOSONAR javascript:S2486 -- an undecodable segment falls back to the raw text
	}

	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function writeActiveRaw(scope, name) {
		const key = activeKeyFor(scope);
		if (name == null) window.localStorage.removeItem(key);
		else window.localStorage.setItem(key, encSegment(name));
	}

	/** Every saved view currently under `scope`, decoded - an undecodable key is silently skipped (never crashes). */
	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function listViews(scope) {
		const prefix = viewsPrefixKey(scope);
		const out = [];
		for (let i = 0; i < window.localStorage.length; i++) {
			const k = window.localStorage.key(i);
			if (k?.startsWith(prefix)) {
				try { out.push({ name: decSegment(k.slice(prefix.length)) }); } catch (e) { /* skip unreadable key */ } // NOSONAR javascript:S2486 -- an unreadable key is skipped
			}
		}
		return out;
	}

	/** The per-user AGGREGATE count across every (page,view) scope - a substring scan,
	 *  never a regex, so an attacker-controlled scope/name segment cannot be mistaken for pattern syntax. */
	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function countAllViewsForThisUser() {
		let count = 0;
		for (let i = 0; i < window.localStorage.length; i++) {
			const k = window.localStorage.key(i);
			if (k?.startsWith(KEY_ROOT) && k.indexOf(".filters.items.") > 0) {
				count++;
			}
		}
		return count;
	}

	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function byteLength(str) { return utf8Encode(str).length; }

	/** Runs `fn` synchronously but always returns a settled-in-a-microtask Promise, typed-error on throw. */
	// NOSONAR javascript:S7721 -- must stay inside this file's module IIFE: hoisting past the closing `})()`
	// would leak it globally.
	function localStorageAsAsync(fn) {
		return new Promise(function (resolve, reject) {
			// NOSONAR javascript:S6671 -- toTypedError() deliberately returns the plain {code,message}
			// shape documented at its definition ("typed failure" contract), not an Error subclass;
			// every consumer (in this file and the chooser UI) reads only `.code`/`.message`, and widening
			// this to an Error would risk changing enumerable-property/JSON-serialization behavior for
			// callers outside this file that we cannot fully audit.
			try { resolve(fn()); } catch (e) { reject(toTypedError(e)); } // NOSONAR javascript:S6671 -- typed {code,message} failure contract, not an Error subclass; see above
		});
	}

	/** Enforces the per-blob/per-scope/per-user bounds INSIDE the write op, never as a racy pre-flight. */
	function enforceBounds(scope, name, blob) {
		const json = JSON.stringify(blob);
		if (byteLength(json) > LOCALSTORAGE_MAX_BLOB_BYTES)
			throw quotaError("saved view exceeds the per-blob size cap (" + LOCALSTORAGE_MAX_BLOB_BYTES + " bytes)");
		const existing = listViews(scope);
		const isReplace = existing.some(function (v) { return v.name === name; });
		if (!isReplace && existing.length >= LOCALSTORAGE_MAX_VIEWS_PER_SCOPE)
			throw quotaError("scope already has " + LOCALSTORAGE_MAX_VIEWS_PER_SCOPE + " saved views (MAX_VIEWS_PER_SCOPE)");
		if (!isReplace && countAllViewsForThisUser() >= LOCALSTORAGE_MAX_VIEWS_PER_USER)
			throw quotaError("aggregate saved-view count reached MAX_VIEWS_PER_USER (" + LOCALSTORAGE_MAX_VIEWS_PER_USER + ")");
	}

	function persistBlob(scope, name, blob) {
		const v = validateNameForLocalStorage(name, blob);
		if (!v.ok) throw malformedError(v.message);
		assertSupportedEntry(blob);
		enforceBounds(scope, name, blob);
		window.localStorage.setItem(viewKeyFor(scope, v.encoded), JSON.stringify(blob));
	}

	function createLocalStorageProvider() {

		return {

			list: function (table) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					return { active: readActiveRaw(ctx.scope), views: listViews(ctx.scope) };
				});
			},

			load: function (table, name) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					const v = validateNameForLocalStorage(name, { preset: { id: presetIdOf(name) } });
					if (!v.ok) throw malformedError(v.message);
					const raw = window.localStorage.getItem(viewKeyFor(ctx.scope, v.encoded));
					if (raw == null) return null;
					return deserializeFilterEntry(raw);
				});
			},

			save: function (table, name, blob) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					persistBlob(ctx.scope, name, blob);
				});
			},

			/**
			 * Writes the blob AND flips the active pointer as the single seam method - JS is
			 * single-threaded, so within THIS tab no other script can interleave between the two localStorage
			 * writes below; across tabs, each write is simply the last one to land (last-write-wins), which is
			 * the documented localStorage consistency model.
			 */
			saveAndActivate: function (table, name, blob) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					persistBlob(ctx.scope, name, blob);
					writeActiveRaw(ctx.scope, name);
				});
			},

			setActive: function (table, name) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					if (name == null) { writeActiveRaw(ctx.scope, null); return; }
					if (name !== DEFAULT_ENTRY) {
						const v = validateNameForLocalStorage(name, { preset: { id: presetIdOf(name) } });
						if (!v.ok) {
							throw malformedError(v.message);
						}
					}
					writeActiveRaw(ctx.scope, name);
				});
			},

			"delete": function (table, name) {
				return localStorageAsAsync(function () {
					const ctx = requireScope(table);
					const v = validateNameForLocalStorage(name, { preset: { id: presetIdOf(name) } });
					if (!v.ok) throw malformedError(v.message);
					window.localStorage.removeItem(viewKeyFor(ctx.scope, v.encoded));
				});
			},

			/**
			 * One-time clean-up of the retired saved-view storage: removes every old-infix key, the old active
			 * pointer, and any entry that is not a current schema-3 blob.  Returns {@code {removed: n}}.
			 */
			sweep: function () {
				let removed = 0;
				try {
					const doomed = [];
					for (let i = 0; i < window.localStorage.length; i++) {
						const k = window.localStorage.key(i);
						if (!k?.startsWith(KEY_ROOT)) {
							continue;
						}
						if (k.indexOf(OLD_VIEWS_INFIX) > 0 || k.endsWith(OLD_ACTIVE_SUFFIX)) { doomed.push(k); continue; }
						if (k.indexOf(".filters.items.") > 0 && deserializeFilterEntry(window.localStorage.getItem(k)) == null) {
							doomed.push(k);
						}
					}
					doomed.forEach(function (k) { window.localStorage.removeItem(k); removed++; });
				} catch (e) { /* storage unavailable: a failed sweep must not block the page */ } // NOSONAR javascript:S2486 -- localStorage can throw in private mode; a failed sweep must not block the page
				return { removed: removed };
			},

			/**
			 * Multi-tab reconcile: listens for the native `storage` event and invokes
			 * `onChange` whenever a key under THIS table's scope changed in another tab/window.  Returns an
			 * unsubscribe function.  A later slice's chooser wires this to a "changed in another tab" notice and
			 * a last-write-wins re-read; only the wiring primitive itself lives here.
			 */
			watchExternalChanges: function (table, onChange) {
				const ctx = requireScope(table);
				const scopePrefix = KEY_ROOT + ctx.scope + ".";
				function handler(e) {
					if (e.key?.startsWith(scopePrefix)) onChange({ key: e.key, oldValue: e.oldValue, newValue: e.newValue });
				}
				window.addEventListener("storage", handler);
				return function unwatch() { window.removeEventListener("storage", handler); };
			}
		};
	}

	// ==================================================================================================================
	// PUBLIC API  (the provider-selection seam + the uniform facade both providers are called through)
	// ==================================================================================================================

	let currentProvider = null;
	let lazyDefaultProvider = null;

	/** The preset id a {@code @preset/<id>} name carries, else null - lets name checks pass override names through. */
	function presetIdOf(name) {
		const s = name == null ? "" : String(name);
		return s.startsWith(PRESET_PREFIX) ? s.slice(PRESET_PREFIX.length) : null;
	}

	/** Preset ids the table declares, per scope; lets a {@code @preset/<id>} pointer resolve without an override. */
	const knownPresetsByScope = Object.create(null);

	/** Removed-entry count from the once-per-page sweep, kept until the UI reports it. */
	let pendingSweepNotice = 0;
	let sweepDone = false;

	function runSweepOnce() {
		if (sweepDone) {
			return;
		}
		sweepDone = true;
		const p = activeProvider();
		if (typeof p.sweep === "function") {
			pendingSweepNotice += p.sweep().removed;
		}
	}

	function activeProvider() {
		if (currentProvider) return currentProvider;
		if (!lazyDefaultProvider) lazyDefaultProvider = createLocalStorageProvider();
		return lazyDefaultProvider;
	}

	/** Swaps the active persistence provider - e.g. `JuneauViews.setPersistenceProvider(myProvider)`. */
	NS.setPersistenceProvider = function (provider) {
		currentProvider = provider;
	};

	/** The provider-selection seam: factory for the first-party provider this file ships. */
	NS.persistenceProviders = {
		localStorage: createLocalStorageProvider
	};

	/**
	 * The async persistence facade every consumer (the later chooser/config-application slices) calls through -
	 * delegates to whichever provider is currently active.  `list`/`getActive` uniformly apply the
	 * dangling-active resolution (resolveActiveAgainstViews) here, ONCE, rather than duplicating it inside each
	 * provider - both providers' own list() stays a bare {active,views} read.
	 */
	NS.persistence = {

		list: function (table) {
			runSweepOnce();
			return activeProvider().list(table).then(function (r) {
				const known = knownPresetsByScope[requireScope(table).scope];
				const resolved = resolveActiveAgainstViews(r.active, r.views, known);
				return { active: resolved.name, views: r.views, dangling: resolved.dangling };
			});
		},

		load: function (table, name) { return activeProvider().load(table, name); },

		save: function (table, name, blob) { return activeProvider().save(table, name, blob); },

		saveAndActivate: function (table, name, blob) { return activeProvider().saveAndActivate(table, name, blob); },

		setActive: function (table, name) { return activeProvider().setActive(table, name); },

		"delete": function (table, name) { return activeProvider()["delete"](table, name); },

		/** Declares the preset ids this table authors, so a {@code @preset/<id>} pointer resolves with no override. */
		setKnownPresets: function (table, ids) {
			knownPresetsByScope[requireScope(table).scope] = Array.isArray(ids) ? ids.slice() : [];
		},

		/** The number of old-version entries the sweep removed, returned once and then reset to zero. */
		takeSweepNotice: function () {
			const n = pendingSweepNotice;
			pendingSweepNotice = 0;
			return n;
		},

		/** Convenience: the resolved active-view NAME (or null for Default), derived uniformly from list(). */
		getActive: function (table) {
			return NS.persistence.list(table).then(function (r) { return { name: r.active, dangling: r.dangling }; });
		}
	};

	/**
	 * Synchronous localStorage get/set for ribbon toggle persistence.  Uses the SAME exact keys
	 * {@code juneau-ribbon.js} already documents ({@code juneau.view.<viewId>.ribbon.<optionId>}) — this is not
	 * the saved-view key codec, and these methods MUST stay synchronous (no Promise).  A missing/blocked
	 * store returns {@code null} / no-ops rather than throwing, so a ribbon click cannot become async-broken.
	 */
	NS.persistence.getItem = function (key) {
		try {
			return window.localStorage.getItem(key);
		} catch (e) { return null; /* quota / private mode — ribbon click path stays synchronous and must not throw */ } // NOSONAR javascript:S2486 -- storage quota or private mode must not throw on the synchronous ribbon click path
	};
	NS.persistence.setItem = function (key, value) {
		try {
			window.localStorage.setItem(key, String(value));
		} catch (e) { /* quota / private mode — ribbon click path stays synchronous and must not throw */ } // NOSONAR javascript:S2486 -- storage quota or private mode must not throw on the synchronous ribbon click path
	};

	// Exposed for the pure-logic/source-shape tests and for later slices (chooser UI, config-application layer).
	NS.config = NS.config || {};
	NS.config.CURRENT_SCHEMA_VERSION = CURRENT_SCHEMA_VERSION;
	NS.config.FILTER_SCHEMA_VERSION = FILTER_SCHEMA_VERSION;
	NS.config.serializeFilterEntry = serializeFilterEntry;
	NS.config.deserializeFilterEntry = deserializeFilterEntry;
	NS.config.validateEntryName = validateEntryName;
	NS.config.DEFAULT_ENTRY = DEFAULT_ENTRY;
	NS.config.PRESET_PREFIX = PRESET_PREFIX;
	NS.config.MAX_NAME_LEN = MAX_NAME_LEN;
	NS.config.MAX_ENCODED_SEGMENT_LEN = MAX_ENCODED_SEGMENT_LEN;
	NS.config.LOCALSTORAGE_MAX_VIEWS_PER_SCOPE = LOCALSTORAGE_MAX_VIEWS_PER_SCOPE;
	NS.config.LOCALSTORAGE_MAX_BLOB_BYTES = LOCALSTORAGE_MAX_BLOB_BYTES;
	NS.config.LOCALSTORAGE_MAX_VIEWS_PER_USER = LOCALSTORAGE_MAX_VIEWS_PER_USER;
	NS.config.PAGE_ID_ATTR = PAGE_ID_ATTR;
	NS.config.VIEW_ID_ATTR = VIEW_ID_ATTR;
	NS.config.encSegment = encSegment;
	NS.config.decSegment = decSegment;
	NS.config.scopeKey = scopeKey;
	NS.config.viewsPrefixKey = viewsPrefixKey;
	NS.config.viewKeyFor = viewKeyFor;
	NS.config.activeKeyFor = activeKeyFor;
	NS.config.isReservedName = isReservedName;
	NS.config.validateNameBasic = validateNameBasic;
	NS.config.validateNameForLocalStorage = validateNameForLocalStorage;
	NS.config.resolveActiveAgainstViews = resolveActiveAgainstViews;
	NS.config.assertSupportedSchema = assertSupportedSchema;
	NS.config.resolvePageId = resolvePageId;
	NS.config.resolveViewId = resolveViewId;
	NS.config.createLocalStorageProvider = createLocalStorageProvider;
	// Pure config-application layer + the dtIndex index model.
	NS.config.validateView = validateView;
	NS.config.computeEffectiveColumns = computeEffectiveColumns;
	NS.config.deserializeSavedView = deserializeSavedView;
	NS.config.serializeSavedView = serializeSavedView;
	NS.config.buildOptsColumnSpace = buildOptsColumnSpace;
	NS.config.dtIndex = dtIndex;
	NS.config.swapRenderId = swapRenderId;
	NS.config.copyCatalogColumn = copyCatalogColumn;

	/**
	 * Programmatic Apply entry point (no chooser UI).  Computes effective columns from {@code savedView} and
	 * runs the destroy/reinit transaction via {@code NS.init.buildTable}.  {@code overrides.defaultOrder}, when
	 * present, replaces {@code viewDef.defaultOrder} for this one rebuild (Sort restore - a default ORDER,
	 * not a sortability toggle, so this never touches any column's own {@code orderable} flag).
	 * {@code overrides.searchMembership}, when present, downgrades {@code searchable} on every effective column
	 * absent from it, via {@link #applySearchMembershipToColumns}.
	 */
	function applyView(table, savedView, overrides) {
		const ctx = table?.__juneauCtx;
		if (!ctx?.viewDef) return { ok: false, reason: "not-initialized" };
		if (!NS.init || typeof NS.init.buildTable !== "function") return { ok: false, reason: "no-buildTable" };
		let effective;
		try {
			effective = computeEffectiveColumns(ctx.viewDef.columns || [], savedView);
		} catch (e) {
			return { ok: false, reason: "malformed", message: e?.message };
		}
		if (overrides?.searchMembership != null)
			effective = applySearchMembershipToColumns(effective, overrides.searchMembership);
		const viewDef = overrides?.defaultOrder
			? { ...ctx.viewDef, defaultOrder: overrides.defaultOrder }
			: ctx.viewDef;
		return NS.init.buildTable(table, viewDef, effective, ctx);
	}

	NS.config.applyView = applyView;

	// ==================================================================================================================
	// SAVED FILTERS  (pure model: no DOM, no storage - live state in, entry / list / plan out)
	// ==================================================================================================================

	/** Drops empty column expressions so an entry stores only filters that are actually set. */
	function compactColumns(columns) {
		const out = {};
		if (columns && typeof columns === "object") {
			for (const k of Object.keys(columns)) {
				const v = columns[k];
				if (v != null && String(v) !== "") {
					out[k] = String(v);
				}
			}
		}
		return out;
	}

	/** Copies a sort list to the stored {@code [{column, dir}]} shape. */
	function compactSort(sort) {
		return (Array.isArray(sort) ? sort : []).filter(function (k) { return k?.column != null; })
			.map(function (k) { return { column: String(k.column), dir: k.dir === "desc" ? "desc" : "asc" }; });
	}

	/** Copies a grouping facet to the stored {@code {by, dirs}} shape, or null when it names no column. */
	function compactGroup(group) {
		const by = Array.isArray(group?.by) ? group.by.filter(function (c) { return c != null && String(c) !== ""; }).map(String) : [];
		if (!by.length) {
			return null;
		}
		const dirs = by.map(function (c, i) { return group.dirs?.[i] === "desc" ? "desc" : "asc"; });
		return { by: by, dirs: dirs };
	}

	/**
	 * Builds a saved-filter entry from the live state: {@code live = {search, columns, sort, view, options}}.
	 * {@code presetId} marks an override of an authored preset, or is {@code null} for a user entry.
	 */
	function captureFilterEntry(name, live, presetId) {
		const out = {
			name: name,
			filter: {
				search: live?.search == null ? "" : String(live.search),
				columns: compactColumns(live?.columns),
				options: { ...live?.options }
			},
			sort: compactSort(live?.sort),
			view: live?.view == null ? null : live.view,
			preset: presetId ? { id: String(presetId) } : null,
			updatedAt: Date.now()
		};
		const group = compactGroup(live?.group);
		if (group) {
			out.group = group;
		}
		return out;
	}

	/**
	 * The entries the ribbon select lists, in order: Default, each authored preset, then user entries sorted by name.
	 * A preset's name is {@code @preset/<id>} whether or not the user overrode it; {@code overridden} says if they did.
	 */
	function effectiveFilterList(presets, storedNames) {
		const names = storedNames || [];
		const out = [{ name: DEFAULT_ENTRY, label: defaultViewLabel(), kind: "default", overridden: false }];
		(presets || []).forEach(function (p) {
			const name = PRESET_PREFIX + p.id;
			out.push({ name: name, label: p.label == null ? p.id : String(p.label), kind: "preset", overridden: names.includes(name) });
		});
		names.filter(function (n) { return !String(n).startsWith(PRESET_PREFIX); })
			.sort(function (a, b) { return String(a).localeCompare(String(b)); }) // NOSONAR javascript:S4043 -- sorts a fresh filtered copy, not shared state
			.forEach(function (n) { out.push({ name: n, label: n, kind: "user", overridden: false }); });
		return out;
	}

	/** The apply-plan for a stored entry. */
	function entryToFilterState(entry) {
		return {
			search: entry?.filter?.search == null ? "" : String(entry.filter.search),
			columns: { ...entry?.filter?.columns },
			// An entry saved while the grid sat on its authored order stores no sort; it opens on that order again.
			order: Array.isArray(entry?.sort) && entry.sort.length ? compactSort(entry.sort) : null,
			options: { ...entry?.filter?.options },
			view: entry?.view == null ? null : entry.view,
			group: compactGroup(entry?.group),
			resetView: false
		};
	}

	/** The apply-plan for an authored preset (the nested contract shape). */
	function presetToFilterState(preset) {
		const view = preset?.view;
		return {
			search: preset?.filter?.search == null ? "" : String(preset.filter.search),
			columns: { ...preset?.filter?.columns },
			order: Array.isArray(preset?.sort) && preset.sort.length ? compactSort(preset.sort) : null,
			options: { ...preset?.filter?.options },
			view: view && (Array.isArray(view.visible) || Array.isArray(view.order)) ? { visible: view.visible, order: view.order } : null,
			group: compactGroup(preset?.group),
			resetView: false
		};
	}

	/** The apply-plan of the Default entry: no search, no column filters, the authored order and options, the authored view. */
	function defaultFilterState() {
		return { search: "", columns: {}, order: null, options: {}, view: null, group: null, resetView: true };
	}

	/**
	 * Which entry to open with: the last-chosen pointer when it still resolves, else the authored
	 * {@code defaultFilter}, else Default.  Returns the pointer name ({@code Default}, a user name or
	 * {@code @preset/<id>}).
	 */
	function resolveOpenEntry(input) {
		const names = input?.names || [];
		const presetIds = new Set((input?.presets || []).map(function (p) { return p.id; }));
		const active = input?.active;
		if (active != null) {
			if (active === DEFAULT_ENTRY || names.includes(active)) {
				return active;
			}
			if (String(active).startsWith(PRESET_PREFIX) && presetIds.has(String(active).slice(PRESET_PREFIX.length))) {
				return active;
			}
		}
		const def = input?.defaultFilter;
		if (def != null && presetIds.has(def)) {
			return PRESET_PREFIX + def;
		}
		return DEFAULT_ENTRY;
	}

	NS.config.captureFilterEntry = captureFilterEntry;
	NS.config.effectiveFilterList = effectiveFilterList;
	NS.config.entryToFilterState = entryToFilterState;
	NS.config.presetToFilterState = presetToFilterState;
	NS.config.defaultFilterState = defaultFilterState;
	NS.config.resolveOpenEntry = resolveOpenEntry;

	/** How long the table waits for the open lookup before it builds without it, in milliseconds. */
	NS.config.OPEN_TIMEOUT = 1000;

	/**
	 * Looks up the entry a table opens with, without touching the DOM: the last-chosen pointer when it still resolves,
	 * else the authored {@code defaultFilter}.  Resolves to {@code {name, label, state}} (the apply-plan) or {@code null}
	 * for Default.  Never rejects: a storage failure, a missing or unreadable entry opens as Default.  A table that
	 * authors neither a column chooser nor filter presets has nothing to look up.
	 */
	function resolveOpenEntryAsync(table, viewDef) {
		const presets = Array.isArray(viewDef?.filterPresets) ? viewDef.filterPresets : [];
		if (!NS.persistence || !(viewDef?.columnConfig || presets.length)) {
			return Promise.resolve(null);
		}
		const presetById = function (id) { return presets.find(function (p) { return p.id === id; }); };
		return Promise.resolve().then(function () {
			NS.persistence.setKnownPresets(table, presets.map(function (p) { return p.id; }));
			return NS.persistence.list(table);
		}).then(function (listing) {
			const names = (listing?.views || []).map(function (v) { return v?.name != null ? String(v.name) : String(v); });
			const pick = resolveOpenEntry({ names: names, presets: presets, active: listing?.active, defaultFilter: viewDef.defaultFilter });
			if (pick === DEFAULT_ENTRY) {
				return null;
			}
			const preset = String(pick).startsWith(PRESET_PREFIX) ? presetById(String(pick).slice(PRESET_PREFIX.length)) : null;
			if (preset && !names.includes(pick)) {
				return { name: pick, label: preset.label == null ? preset.id : String(preset.label), state: presetToFilterState(preset) };
			}
			return NS.persistence.load(table, pick).then(function (entry) {
				if (entry == null) {
					return null;
				}
				let label = pick;
				if (preset) {
					label = preset.label == null ? preset.id : String(preset.label);
				}
				return { name: pick, label: label, state: entryToFilterState(entry) };
			});
		}).catch(function () { return null; /* a storage failure opens as Default, silently */ }); // NOSONAR javascript:S2486 -- an unreadable store opens as Default by design
	}
	NS.config.resolveOpenEntryAsync = resolveOpenEntryAsync;

	// ==================================================================================================================
	// VIEW SETTINGS DIALOG  (four tabs — View / Search / Sort / Options)
	// ==================================================================================================================
	//
	// XSS HARD RULE: saved-view names and per-column label overrides are user-controlled and are painted into
	// the chooser AND into DataTables header titles.  This origin holds the CSRF token, so a stored-XSS →
	// token-theft → arbitrary-write chain is in scope.  Paint every user-controlled string with textContent /
	// input.value ONLY — never innerHTML / jQuery html(), including the DataTables column title path.

	// The dialog is the shared frame, so its backdrop carries the shared class (the stack, not the class, keeps the
	// action-dialog sweep away from it); the marker class lets a host or a test find this dialog's backdrop.
	const CHOOSER_BACKDROP_CLASS = "juneau-view-dialog-backdrop";
	const CHOOSER_BACKDROP_CLASS_MARKER = "juneau-config-dialog-backdrop";

	/** Sets el.textContent; the ONLY sanctioned paint path for user-controlled strings. */
	function paintUserText(el, value) {
		if (!el) return;
		el.textContent = value == null ? "" : String(value);
	}

	/** Sets input.value; the ONLY sanctioned paint path for user-controlled strings in form controls. */
	function paintUserInput(el, value) {
		if (!el) return;
		el.value = value == null ? "" : String(value);
	}

	/**
	 * DataTables treats {@code columns.title} as HTML.  Blank every data-column title so a user label
	 * override is never parsed as markup; {@link #paintHeaderTitles} then writes the real label with
	 * {@code textContent}.  The label is kept as the column's {@code ariaTitle} (DataTables writes it into the header's
	 * accessible name, a plain attribute value, never markup) so a sorted header is not left with an empty name.
	 */
	function sanitizeColumnTitlesForDataTables(cols) {
		(cols || []).forEach(function (c) {
			if (!c || c._juneau) {
				return;
			}
			if (c.ariaTitle == null || c.ariaTitle === "") {
				const label = c.title != null && String(c.title).trim() !== "" ? String(c.title) : c.data;
				if (typeof label === "string" && label !== "") {
					c.ariaTitle = label;
				}
			}
			c.title = "";
		});
	}

	/**
	 * Paints DataTables header cells from the effective column model using {@code textContent} only.
	 * Synthetic expander / selection / actions headers are skipped (they are unlabeled by design).
	 */
	function paintHeaderTitles(table, effectiveColumns, ctx) {
		if (!table) return;
		const headRow = table.querySelector("thead tr");
		if (!headRow) return;
		const ths = headRow.children;
		let offset = 0;
		if (typeof headRow.querySelector === "function"
				&& (headRow.querySelector(".juneau-view-detail-th") || headRow.querySelector(".juneau-view-detail-control")))
			offset++;
		if (ctx?.selectionState) offset++;
		// DataTables removes a hidden column's header cell, so only the visible columns have a cell to paint.
		const shown = (effectiveColumns || []).filter(function (col) { return col?.visible !== false; });
		shown.forEach(function (col, i) {
			const th = ths[offset + i];
			if (!th) return;
			const label = (col.title != null && String(col.title).trim() !== "") ? String(col.title) : (col.data || "");
			// Paint into DataTables' own title element so its sort control (and the search icon) survive; a
			// header without one (a plain th) is painted whole.
			const titleEl = typeof th.querySelector === "function" ? th.querySelector(".dt-column-title") : null;
			paintUserText(titleEl || th, label);
		});
	}

	function catalogByDataLocal(catalog) {
		const m = Object.create(null);
		(catalog || []).forEach(function (c) { if (c?.data != null) m[c.data] = c; });
		return m;
	}

	// The Options controls: page size / text wrap / row density / auto-refresh interval.
	const DEFAULT_PAGE_SIZE = 25;
	const DEFAULT_DENSITY = "comfortable";
	const ALLOWED_DENSITIES = ["compact", "comfortable"];
	const ALLOWED_PAGE_SIZES = [10, 25, 50, 100];
	// 0 means "Off" (falsy, same convention viewDef.pollIntervalMs already uses in wireTablePolling).
	// The fixed auto-refresh interval set (decision, 2026-10-01): Off/30s/1m/5m/15m.
	const ALLOWED_AUTO_REFRESH_MS = [0, 30000, 60000, 300000, 900000];

	/** Human label for an {@code ALLOWED_AUTO_REFRESH_MS} value, for the Options tab's <select>. */
	function autoRefreshLabel(ms) {
		switch (ms) {
			case 30000: return t("juneau.config.refresh.seconds30", "30s");
			case 60000: return t("juneau.config.refresh.minute1", "1m");
			case 300000: return t("juneau.config.refresh.minutes5", "5m");
			case 900000: return t("juneau.config.refresh.minutes15", "15m");
			default: return t("juneau.config.refresh.off", "Off");
		}
	}

	/** The Search tab's universe: columns that CAN be searched — they carry search metadata. */
	function searchCapableColumns(catalog) {
		return (catalog || []).filter(function (c) { return c?.data != null && c.search != null; });
	}

	/** The Sort tab's universe: columns that CAN be sorted — {@code orderable !== false}. */
	function sortCapableColumns(catalog) {
		return (catalog || []).filter(function (c) { return c?.data != null && c.orderable !== false; });
	}

	/** Default search MEMBERSHIP — every search-capable column starts with its header popup on. */
	function defaultSearchMembership(catalog) {
		return searchCapableColumns(catalog).map(function (c) { return c.data; });
	}

	/**
	 * Downgrades an effective column's {@code searchable} flag to {@code false} when it is absent from
	 * {@code searchMembership} - never UPGRADES a column the catalog itself marked
	 * {@code searchable: false}, so this can only turn a capable column's header search icon off, never turn an
	 * intrinsically incapable one on.  {@code searchMembership} is {@code null}/{@code undefined}-safe: a missing
	 * list leaves every column's {@code searchable} flag exactly as the catalog declared it (today's unrestricted
	 * behavior), so a caller with no persisted Search facet to restore can pass it through unchanged.
	 */
	function applySearchMembershipToColumns(effectiveColumns, searchMembership) {
		if (searchMembership == null) return effectiveColumns;
		const member = new Set(searchMembership);
		return (effectiveColumns || []).map(function (c) {
			if (c?.data == null || c.searchable === false || member.has(c.data)) return c;
			const copy = {};
			for (const k in c) if (Object.hasOwn(c, k)) copy[k] = c[k];
			copy.searchable = false;
			return copy;
		});
	}

	/**
	 * Intersects a persisted sort list with the given sort-capable key universe, preserving ORDER and each entry's
	 * `dir`.
	 * Unknown columns and duplicate entries are dropped; a malformed `dir` (anything but `"desc"`) coerces to
	 * `"asc"`. A non-array `sortList` returns every capable key in catalog order, ascending — the same "absent
	 * means everything, in catalog order" default {@link #intersectMembership} uses for search.
	 */
	function intersectSortOrder(sortList, capableKeys) {
		if (!Array.isArray(sortList))
			return capableKeys.map(function (k) { return { column: k, dir: "asc" }; });
		const allowed = Object.create(null);
		capableKeys.forEach(function (k) { allowed[k] = true; });
		const out = [];
		const seen = Object.create(null);
		sortList.forEach(function (e) {
			if (e?.column == null) return;
			const key = String(e.column);
			if (!allowed[key] || seen[key]) return;
			seen[key] = true;
			out.push({ column: key, dir: e.dir === "desc" ? "desc" : "asc" });
		});
		return out;
	}

	/** Default sort ORDER: every sort-capable column starts in catalog order, ascending. */
	function defaultSortOrder(catalog, defaultOrder) {
		const capable = sortCapableColumns(catalog).map(function (c) { return c.data; });
		// When the caller supplies the view's declared {@code defaultOrder} ([{data,dir}]), seed from exactly that
		// (intersected with the sort-capable columns) so an untouched Apply never replaces it with "every column".
		if (Array.isArray(defaultOrder)) {
			return intersectSortOrder(defaultOrder.map(function (e) {
				return { column: e?.data, dir: e?.dir };
			}), capable);
		}
		return intersectSortOrder(null, capable);
	}

	/** The view's declared {@code defaultOrder} for draft seeding: always an array (empty when the view declares none). */
	function ctxDefaultOrder(ctx) {
		const d = ctx?.viewDef?.defaultOrder;
		return Array.isArray(d) ? d : [];
	}

	/** Catalog-default draft for {@code ctx}, with the Sort facet seeded from {@code viewDef.defaultOrder}. */
	function defaultDraftForCtx(ctx) {
		return defaultDraftFromCatalog(currentCatalog(ctx), ctxDefaultOrder(ctx));
	}

	/** Framework default Options — page size / wrap / density / auto-refresh, nothing else. */
	function defaultOptions() {
		return { pageSize: DEFAULT_PAGE_SIZE, wrap: false, density: DEFAULT_DENSITY, autoRefreshMs: 0 };
	}

	/** Coerces a persisted/edited Options blob to the exactly-four-field, in-range shape (unknown fields dropped). */
	function normalizeOptions(raw) {
		const out = defaultOptions();
		if (raw && typeof raw === "object") {
			if (ALLOWED_PAGE_SIZES.includes(raw.pageSize)) {
				out.pageSize = raw.pageSize;
			}
			if (typeof raw.wrap === "boolean") out.wrap = raw.wrap;
			if (ALLOWED_DENSITIES.includes(raw.density)) {
				out.density = raw.density;
			}
			if (ALLOWED_AUTO_REFRESH_MS.includes(raw.autoRefreshMs)) {
				out.autoRefreshMs = raw.autoRefreshMs;
			}
		}
		return out;
	}

	/** Intersects a persisted membership array with the given capable-column universe (unknown ids dropped). */
	function intersectMembership(membership, capableKeys) {
		if (!Array.isArray(membership)) return capableKeys.slice();
		const allowed = Object.create(null);
		capableKeys.forEach(function (k) { allowed[k] = true; });
		const out = [];
		membership.forEach(function (k) { if (allowed[k] && !out.includes(k)) out.push(k); });
		return out;
	}

	function defaultDraftFromCatalog(catalog, defaultOrder) {
		const cols = catalog || [];
		const order = [];
		const visible = [];
		cols.forEach(function (c) {
			if (c?.data == null) return;
			order.push(c.data);
			if (c.pinned || c.defaultVisible !== false) visible.push(c.data);
		});
		if (visible.length === 0 && order.length > 0) visible.push(order[0]);
		return {
			visible: visible,
			order: order,
			labels: {},
			formats: {},
			widths: {},
			frozen: null,
			search: defaultSearchMembership(cols),
			sort: defaultSortOrder(cols, defaultOrder),
			options: defaultOptions()
		};
	}

	/**
	 * Overlays a persisted View Settings blob onto a fresh catalog-default draft: the View
	 * facet is validated through {@link #validateView}, and search/sort membership + Options are intersected /
	 * normalized against the current catalog so a stale blob referencing dropped columns degrades gracefully.
	 */
	function draftFromViewSettings(catalog, settings, defaultOrder) {
		const base = defaultDraftFromCatalog(catalog, defaultOrder);
		if (!settings || typeof settings !== "object" || settings.schemaVersion !== CURRENT_SCHEMA_VERSION) return base;
		const validated = validateView(settings, catalog);
		if (validated.ok && validated.view) {
			base.visible = validated.view.visible.slice();
			base.order = validated.view.order.slice();
			base.labels = { ...validated.view.labels };
			base.formats = { ...validated.view.formats };
			base.widths = { ...validated.view.widths };
			base.frozen = validated.view.frozen;
		}
		base.search = intersectMembership(settings.search, defaultSearchMembership(catalog));
		base.sort = Array.isArray(settings.sort)
			? intersectSortOrder(settings.sort, sortCapableColumns(catalog).map(function (c) { return c.data; }))
			: base.sort;
		base.options = normalizeOptions(settings.options);
		return base;
	}

	/**
	 * Reads and validates this table's persisted View Settings exactly once per table lifetime,
	 * memoizing the result on {@code ctx._lastAppliedViewSettings} so neither the dialog's seed block nor the
	 * construction-time restore path (`juneau-views.js` `go()`) re-reads storage, and so the one-time reset
	 * notice (readViewSettings deletes a version-mismatched blob the first time it is seen) cannot fire twice or
	 * get silently skipped by a second, independent read finding nothing left.  Returns {@code {draft, reset}};
	 * {@code draft} is {@code null} when no View Settings blob exists for this table, so the caller can fall back
	 * to its own named-saved-view handling in that case.
	 */
	function resolveLastAppliedViewSettings(table, ctx) {
		if (ctx._lastAppliedViewSettings !== undefined) return ctx._lastAppliedViewSettings;
		const read = readViewSettings(table);
		const result = {
			draft: read.settings != null ? draftFromViewSettings(currentCatalog(ctx), read.settings, ctxDefaultOrder(ctx)) : null,
			reset: read.reset
		};
		ctx._lastAppliedViewSettings = result;
		return result;
	}

	function snapshotDraft(draft) {
		return JSON.stringify({
			visible: draft.visible,
			order: draft.order,
			labels: draft.labels,
			formats: draft.formats,
			widths: draft.widths || {},
			frozen: draft.frozen == null ? null : draft.frozen,
			search: draft.search,
			sort: draft.sort,
			options: draft.options
		});
	}

	/** The View Settings blob persisted on Apply — all seven page-state facets, none of the URL facets. */
	function viewSettingsFromDraft(draft) {
		const out = {
			schemaVersion: CURRENT_SCHEMA_VERSION,
			visible: Array.isArray(draft?.visible) ? draft.visible.slice() : [],
			order: Array.isArray(draft?.order) ? draft.order.slice() : [],
			labels: { ...draft?.labels },
			formats: { ...draft?.formats },
			search: Array.isArray(draft?.search) ? draft.search.slice() : [],
			sort: Array.isArray(draft?.sort) ? draft.sort.map(function (e) { return { column: e.column, dir: e.dir === "desc" ? "desc" : "asc" }; }) : [],
			options: normalizeOptions(draft?.options)
		};
		// The layout facets are optional: a blob only carries them once a width or a freeze count has been chosen.
		const widths = normalizeWidths(draft?.widths);
		if (Object.keys(widths).length) {
			out.widths = widths;
		}
		const frozen = normalizeFrozen(draft?.frozen);
		if (frozen != null) {
			out.frozen = frozen;
		}
		return out;
	}

	// ==================================================================================================================
	// PAGE-STATE STORE BRIDGE
	// ==================================================================================================================

	/** The per-table page-state key View Settings live under (distinct from any page-level namespace). */
	const VIEW_SETTINGS_STATE_KEY = "viewSettings";

	/**
	 * The per-table page-state scope for this table, or {@code null} when the page-state store is absent or the
	 * table has no stable view id.  Keyed on the SAME {@code data-juneau-view} id the saved-view scope uses, so two
	 * tables on one page never clobber each other's View Settings.
	 */
	function pageStateScopeForTable(table) {
		if (!NS.pageState || typeof NS.pageState.table !== "function") return null;
		const viewId = resolveViewId(table);
		if (viewId == null) return null;
		return NS.pageState.table(viewId);
	}

	/**
	 * Reads this table's last-applied View Settings blob. A missing blob reads as {@code {settings:null,
	 * reset:false}}. A present blob whose {@code schemaVersion} does not match {@link #CURRENT_SCHEMA_VERSION} (or
	 * that is not itself a plain object) is discarded outright - deleted from the store, not merely ignored - and
	 * reads as {@code {settings:null, reset:true}}, so the caller can show a one-time reset notice
	 * instead of silently reverting to catalog defaults.
	 */
	function readViewSettings(table) {
		const scope = pageStateScopeForTable(table);
		if (!scope) return { settings: null, reset: false };
		const blob = scope.get(VIEW_SETTINGS_STATE_KEY);
		if (blob == null) return { settings: null, reset: false };
		if (typeof blob !== "object" || blob.schemaVersion !== CURRENT_SCHEMA_VERSION) {
			scope.remove(VIEW_SETTINGS_STATE_KEY);
			return { settings: null, reset: true };
		}
		return { settings: blob, reset: false };
	}

	/** Persists this table's committed View Settings blob on Apply; a no-op when the store is unavailable. */
	function writeViewSettings(table, settings) {
		const scope = pageStateScopeForTable(table);
		if (scope) scope.set(VIEW_SETTINGS_STATE_KEY, settings);
	}

	/**
	 * Open precedence for the shareable URL facet: {@code ?state=} wins for tab / filters /
	 * sort over any store-held live snapshot.  View Settings never go through this path — they stay in the
	 * page-state store ({@link readViewSettings}/{@link writeViewSettings}) and are never encoded in the URL.
	 * Thin wrapper over {@code JuneauViews.urlState.resolveOpenState} so the views runtime and this config
	 * layer share one call site.
	 */
	function resolveShareableOpenState(urlState, storeLiveState) {
		if (NS.urlState && typeof NS.urlState.resolveOpenState === "function")
			return NS.urlState.resolveOpenState(urlState, storeLiveState);
		return (!urlState || NS.urlState?.isEmptyState?.(urlState))
			? (storeLiveState || null) : urlState;
	}

	/**
	 * Copy-link helper for a host: builds the current shareable URL (always with {@code ?state=}, even under
	 * clean-address) and writes it to the clipboard.  The Copy link toolbar button itself is not part of this
	 * function — but the live URL this would copy is the same one the address bar sync maintains.
	 */
	function copyShareLink(table) {
		if (typeof NS.init?.copyShareableUrl === "function")
			return NS.init.copyShareableUrl(table, table?.__juneauCtx);
		if (!NS.urlState || typeof NS.urlState.buildShareUrl !== "function")
			return Promise.resolve({ ok: false, url: "" });
		const url = NS.urlState.buildShareUrl(window.location, { tab: null, filters: [], search: "", sort: [] });
		return NS.urlState.copy(window.navigator, url).then(function (ok) { return { ok: !!ok, url: url }; });
	}

	function visibleCount(draft) {
		return draft?.visible ? draft.visible.length : 0;
	}

	/**
	 * Whether {@code dataKey} may be unchecked.  Pinned columns never; the last remaining visible column never.
	 */
	function canHideColumn(draft, catalog, dataKey) {
		const byData = catalogByDataLocal(catalog);
		const col = byData[dataKey];
		if (col?.pinned) return false;
		if (!draft?.visible) return false;
		if (!draft.visible.includes(dataKey)) {
			return true;
		}
		return visibleCount(draft) > 1;
	}

	function moveColumn(draft, dataKey, delta) {
		if (!draft || !Array.isArray(draft.order)) return false;
		const i = draft.order.indexOf(dataKey);
		if (i < 0) return false;
		const j = i + delta;
		if (j < 0 || j >= draft.order.length) return false;
		const tmp = draft.order[i];
		draft.order[i] = draft.order[j];
		draft.order[j] = tmp;
		return true;
	}

	/** Moves a sort-list entry (keyed by column) by `delta` positions in `draft.sort`; mirrors {@link #moveColumn}. */
	function moveSortEntry(draft, dataKey, delta) {
		if (!draft || !Array.isArray(draft.sort)) return false;
		const i = draft.sort.findIndex(function (e) { return e?.column === dataKey; });
		if (i < 0) return false;
		const j = i + delta;
		if (j < 0 || j >= draft.sort.length) return false;
		const tmp = draft.sort[i];
		draft.sort[i] = draft.sort[j];
		draft.sort[j] = tmp;
		return true;
	}

	function markDirty(ctx) {
		ctx._configDirty = snapshotDraft(ctx._configDraft) !== ctx._configCleanSnapshot;
		refreshChooserDirty(ctx);
	}

	function refreshChooserDirty(ctx) {
		const el = ctx._configDirtyEl;
		if (!el) return;
		el.hidden = !ctx._configDirty;
		paintUserText(el, ctx._configDirty ? t("juneau.config.unsavedChanges", "Unsaved changes") : "");
	}

	function showChooserStatus(ctx, message, isError) {
		const el = ctx._configStatusEl;
		if (!el) return;
		paintUserText(el, message == null ? "" : message);
		el.hidden = !message;
		if (el.classList) el.classList.toggle("juneau-config-status-error", !!isError);
	}

	function clearChooserRefs(ctx) {
		ctx._configBackdrop = null;
		ctx._configDirtyEl = null;
		ctx._configStatusEl = null;
		ctx._configListEl = null;
		ctx._configAvailListEl = null;
		ctx._configFindEl = null;
		ctx._configAvailSelected = null;
		ctx._configSelectEl = null;
		ctx._configResetPresetBtn = null;
		ctx._configErrorEl = null;
		ctx._configNoticeEl = null;
		ctx._configNoticeText = null;
		ctx._configSaveBtn = null;
		ctx._configSaveAsBtn = null;
		ctx._configRenameBtn = null;
		ctx._configDeleteBtn = null;
		ctx._configNameField = null;
		ctx._configNameInput = null;
		ctx._configNameOk = null;
		ctx._configNameMode = null;
		ctx._configSearchListEl = null;
		ctx._configSortListEl = null;
		ctx._configTabButtons = null;
		ctx._configTabBodies = null;
		ctx._configVisibleTabs = null;
		ctx._configResetBtn = null;
		ctx._configDragKey = null;
		ctx._configDragFrom = null;
		ctx._configDetailEl = null;
		ctx._configDetailKey = null;
		ctx._configSavedBar = null;
	}

	/** The facets a saved view carries (columns, order, labels, formats), as one comparable string. */
	function viewFacetKey(draft) {
		return JSON.stringify([draft.visible, draft.order, draft.labels, draft.formats]);
	}

	/**
	 * What the saved-filters selects show: one item per entry (Default, authored presets, user entries), the current one
	 * marked "(edited)" when the live state differs from it.  The ribbon hides its select when only Default exists.
	 */
	function ribbonFiltersModel(presets, storedNames, activeName, edited) {
		const list = effectiveFilterList(presets, storedNames);
		const selected = list.some(function (e) { return e.name === activeName; }) ? activeName : DEFAULT_ENTRY;
		const items = list.map(function (e) {
			return { value: e.name, label: edited && e.name === selected ? t("juneau.config.labelEdited", "{label} (edited)", {label: e.label}) : e.label, overridden: e.overridden, kind: e.kind };
		});
		return { visible: list.length > 1, items: items, selected: selected };
	}

	/**
	 * Closes the View Settings dialog.  It is a layer on the shared dialog stack, so it pops through that stack (whose
	 * dismiss hook clears the refs); a backdrop that never made it onto the stack is detached directly.
	 */
	function closeChooserDialog(ctx) {
		const backdrop = ctx?._configBackdrop;
		if (!backdrop) return;
		if (typeof NS.init?.popLayer === "function") NS.init.popLayer(backdrop);
		if (ctx._configBackdrop === backdrop) {
			backdrop.remove();
			clearChooserRefs(ctx);
		}
	}

	const detailDefaultText = () => t("juneau.config.detail.default", "Click a column to see details.");

	/** One-line facts about a catalog column (plain text; the caller paints it with textContent). */
	function columnDetailText(col) {
		if (!col) return detailDefaultText();
		const facts = [columnName(col), String(col.data)];
		facts.push(col.orderable === false ? t("juneau.config.detail.notSortable", "not sortable") : t("juneau.config.detail.sortable", "sortable"),
		col.search != null || col.searchable !== false ? t("juneau.config.detail.searchable", "searchable") : t("juneau.config.detail.notSearchable", "not searchable"));
		if (Array.isArray(col.formats) && col.formats.length) facts.push(t("juneau.config.detail.formats", "formats: {formats}", {formats: col.formats.join("/")}));
		facts.push(col.defaultVisible === false && !col.pinned ? t("juneau.config.detail.hiddenByDefault", "hidden by default") : t("juneau.config.detail.shownByDefault", "shown by default"));
		if (col.pinned) facts.push(t("juneau.config.pinned", "pinned"));
		let text = facts.join(" \u00b7 ");
		if (col.description) text += " \u2014 " + col.description;
		return text;
	}

	/** Shows the facts for the column {@code dataKey} (or the default hint) in the dialog's detail strip. */
	function paintColumnDetail(ctx, dataKey) {
		const el = ctx._configDetailEl;
		if (!el) return;
		ctx._configDetailKey = dataKey == null ? null : dataKey;
		const col = dataKey == null ? null : currentCatalog(ctx).find(function (c) { return c?.data === dataKey; });
		paintUserText(el, columnDetailText(col));
	}

	function currentCatalog(ctx) {
		return ctx?.viewDef?.columns ? ctx.viewDef.columns : [];
	}

	/** The draft's shown columns, in display order. */
	function selectedColumnKeys(draft) {
		const visible = draft?.visible || [];
		return (draft?.order || []).filter(function (k) { return visible.includes(k); });
	}

	/**
	 * Moves the shown column {@code fromKey} before (or, with {@code after}, after) the shown column {@code toKey}.
	 * Hidden columns keep their relative order behind the shown ones.
	 *
	 * @return false when either key is not shown or they are the same column.
	 */
	function reorderSelectedColumn(draft, fromKey, toKey, after) {
		const seq = selectedColumnKeys(draft);
		const from = seq.indexOf(fromKey);
		if (from < 0 || fromKey === toKey || !seq.includes(toKey)) {
			return false;
		}
		seq.splice(from, 1);
		seq.splice(seq.indexOf(toKey) + (after ? 1 : 0), 0, fromKey);
		const hidden = draft.order.filter(function (k) { return !seq.includes(k); });
		draft.order = seq.concat(hidden);
		return true;
	}

	/** Shows {@code dataKey} as the last selected column.  @return false when it is already shown or unknown. */
	function addColumnToView(draft, dataKey) {
		if (!draft || !Array.isArray(draft.order) || !Array.isArray(draft.visible)) return false;
		if (draft.visible.includes(dataKey) || !draft.order.includes(dataKey)) {
			return false;
		}
		const seq = selectedColumnKeys(draft);
		const rest = draft.order.filter(function (k) { return k !== dataKey && !seq.includes(k); });
		draft.order = seq.concat([dataKey], rest);
		draft.visible.push(dataKey);
		return true;
	}

	/** Repaints both View-tab panes from the draft. */
	function renderChooserColumnList(ctx) {
		renderSelectedColumns(ctx);
		renderAvailableColumns(ctx);
		paintColumnDetail(ctx, ctx._configDetailKey);
	}

	function renderSelectedColumns(ctx) {
		const list = ctx._configListEl;
		if (!list) return;
		while (list.firstChild) list.firstChild.remove();
		const byData = catalogByDataLocal(currentCatalog(ctx));
		const draft = ctx._configDraft;
		selectedColumnKeys(draft).forEach(function (dataKey) {
			const col = byData[dataKey];
			if (col) list.appendChild(buildChooserRow(ctx, col, draft));
		});
	}

	function columnName(col) {
		return col.title || col.data;
	}

	/** Moves the shown column one place up or down (the keyboard alternative to dragging). */
	/** Moves focus to the drag handle of the selected-column row {@code dataKey} (after a repaint). */
	function focusSelectedHandle(ctx, dataKey) {
		const rows = ctx._configListEl?.querySelectorAll?.(".juneau-config-col-row") || [];
		const row = Array.prototype.find.call(rows, function (r) { return r.dataset.col === dataKey; });
		row?.querySelector?.(".juneau-config-col-handle")?.focus?.();
	}

	function nudgeSelectedColumn(ctx, dataKey, delta) {
		const seq = selectedColumnKeys(ctx._configDraft);
		const target = seq[seq.indexOf(dataKey) + delta];
		if (target == null || !reorderSelectedColumn(ctx._configDraft, dataKey, target, delta > 0)) return;
		markDirty(ctx);
		renderSelectedColumns(ctx);
		focusSelectedHandle(ctx, dataKey);
	}

	/**
	 * Applies a drop of the column being dragged.  A column dragged from the Available pane is shown first (appended),
	 * then placed before/after {@code targetKey} when one is given.  Returns whether the draft changed.
	 */
	function dropDraggedColumn(ctx, targetKey, after) {
		const key = ctx._configDragKey;
		const from = ctx._configDragFrom;
		ctx._configDragKey = null;
		ctx._configDragFrom = null;
		if (key == null) return false;
		const draft = ctx._configDraft;
		if (from === "available") {
			const added = addColumnToView(draft, key);
			const moved = targetKey != null && reorderSelectedColumn(draft, key, targetKey, after);
			return added || moved;
		}
		return targetKey != null && reorderSelectedColumn(draft, key, targetKey, after);
	}

	/** The right pane's empty space accepts an Available-row drop and appends it. */
	function wireListDrop(ctx, list) {
		list.addEventListener("dragover", function (e) {
			if (ctx._configDragFrom !== "available") return;
			e.preventDefault?.();
			if (e.dataTransfer) e.dataTransfer.dropEffect = "move";
		});
		list.addEventListener("drop", function (e) {
			if (ctx._configDragKey == null) return;
			e.preventDefault?.();
			const droppedKey = ctx._configDragKey;
			if (dropDraggedColumn(ctx, null, false)) {
				markDirty(ctx);
				renderChooserColumnList(ctx);
				focusSelectedHandle(ctx, droppedKey);
			}
		});
	}

	function wireRowDrag(ctx, row, col) {
		row.setAttribute("draggable", "true");
		row.addEventListener("dragstart", function (e) {
			ctx._configDragKey = col.data;
			ctx._configDragFrom = "selected";
			if (e?.dataTransfer) {
				e.dataTransfer.effectAllowed = "move";
				e.dataTransfer.setData("text/plain", String(col.data));
			}
			row.classList.add("juneau-config-col-dragging");
		});
		row.addEventListener("dragend", function () {
			ctx._configDragKey = null;
			ctx._configDragFrom = null;
			row.classList.remove("juneau-config-col-dragging");
		});
		row.addEventListener("dragover", function (e) {
			if (ctx._configDragKey == null) return;
			e.preventDefault?.();
			if (e.dataTransfer) e.dataTransfer.dropEffect = "move";
		});
		row.addEventListener("drop", function (e) {
			if (ctx._configDragKey == null) return;
			e.preventDefault?.();
			e.stopPropagation?.();
			const rect = typeof row.getBoundingClientRect === "function" ? row.getBoundingClientRect() : null;
			const after = !!rect && typeof e.clientY === "number" && e.clientY > rect.top + rect.height / 2;
			const droppedKey = ctx._configDragKey;
			if (dropDraggedColumn(ctx, col.data, after)) {
				markDirty(ctx);
				renderChooserColumnList(ctx);
				focusSelectedHandle(ctx, droppedKey);
			}
		});
	}

	/**
	 * One selected-column grid row: drag handle, name, label override, format, spacer, remove.  Every user-controlled
	 * string goes through {@code paintUserText} / {@code paintUserInput}.
	 */
	/** A decorative grip glyph (`drag_handle`, falling back to a text bar when the icon registry or DOMParser is absent). */
	function buildGrip() {
		const g = document.createElement("span");
		g.className = "juneau-config-grip";
		g.setAttribute("aria-hidden", "true");
		paintUserText(g, "≡");
		const markup = typeof NS.icons?.resolveIcon === "function" ? NS.icons.resolveIcon("drag_handle") : null;
		paintChooserIcon(g, markup);
		return g;
	}

	/** True unless the table turned column resizing off, which also takes the width controls out of the dialog. */
	function columnResizeOn(ctx) {
		return ctx?.viewDef?.columnResize !== false;
	}

	/** The per-column width box (px).  Blank means automatic; a value that is not a positive whole number clears it. */
	function buildWidthControl(ctx, col, draft) {
		if (!columnResizeOn(ctx)) {
			const none = document.createElement("span");
			none.className = "juneau-config-col-width-none";
			return none;
		}
		const input = document.createElement("input");
		input.type = "number";
		input.min = "1";
		input.step = "1";
		input.className = "juneau-config-col-width";
		input.setAttribute("aria-label", t("juneau.config.columnWidth", "Column width in pixels for {column}", {column: columnName(col)}));
		input.placeholder = t("juneau.config.widthAuto", "auto");
		if (!draft.widths) {
			draft.widths = {};
		}
		if (draft.widths[col.data] != null) {
			input.value = String(draft.widths[col.data]);
		}
		input.addEventListener("input", function () {
			const v = Number.parseInt(input.value, 10);
			if (Number.isFinite(v) && v > 0) {
				draft.widths[col.data] = v;
			} else {
				delete draft.widths[col.data];
			}
			markDirty(ctx);
		});
		return input;
	}

	/** The visible data columns of the draft, in display order. */
	function draftVisibleOrder(draft) {
		return (draft.order || []).filter(function (k) { return draft.visible.includes(k); });
	}

	/** The frozen count the dialog shows: the draft's own choice, else the table's authored default. */
	function effectiveDraftFrozen(ctx, draft) {
		if (draft.frozen != null) {
			return draft.frozen;
		}
		const n = ctx?.viewDef?.freezeColumns;
		return typeof n === "number" && n > 0 ? Math.floor(n) : 0;
	}

	/** The "Freeze up to here" toggle: freezes this column and every visible column before it; pressing it again unfreezes. */
	function buildFreezeControl(ctx, col, draft) {
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-config-col-freeze";
		const pos = draftVisibleOrder(draft).indexOf(col.data) + 1;
		const frozen = effectiveDraftFrozen(ctx, draft);
		btn.setAttribute("aria-pressed", pos > 0 && pos === frozen ? "true" : "false");
		if (pos > 0 && pos <= frozen) {
			btn.classList.add("juneau-config-col-frozen");
		}
		btn.setAttribute("aria-label", t("juneau.config.freezeUpTo", "Freeze columns up to {column}", {column: columnName(col)}));
		btn.disabled = pos === 0;
		paintUserText(btn, t("juneau.config.freeze", "Freeze"));
		btn.addEventListener("click", function () {
			draft.frozen = pos === effectiveDraftFrozen(ctx, draft) ? 0 : pos;
			markDirty(ctx);
			renderChooserColumnList(ctx);
		});
		return btn;
	}

	function buildChooserRow(ctx, col, draft) {
		const row = document.createElement("div");
		row.className = "juneau-config-col-row";
		row.dataset.col = col.data;
		wireRowDrag(ctx, row, col);
		row.addEventListener("click", function () { paintColumnDetail(ctx, col.data); });
		row.addEventListener("focusin", function () { paintColumnDetail(ctx, col.data); });

		const handle = document.createElement("button");
		handle.type = "button";
		handle.className = "juneau-config-col-handle";
		handle.setAttribute("aria-label", t("juneau.config.moveColumn", "Move column {column} (arrow keys)", {column: columnName(col)}));
		handle.appendChild(buildGrip());
		handle.addEventListener("keydown", function (e) {
			const delta = { ArrowUp: -1, ArrowDown: 1 }[e?.key];
			if (!delta) return;
			e.preventDefault?.();
			nudgeSelectedColumn(ctx, col.data, delta);
		});
		row.appendChild(handle);

		const name = document.createElement("span");
		name.className = "juneau-config-col-name";
		paintUserText(name, columnName(col));
		if (col.pinned) {
			const pin = document.createElement("span");
			pin.className = "juneau-config-col-pinned";
			paintUserText(pin, " " + t("juneau.config.pinned", "pinned"));
			name.appendChild(pin);
		}
		row.appendChild(name);

		const label = document.createElement("input");
		label.type = "text";
		label.className = "juneau-config-col-label";
		label.setAttribute("aria-label", t("juneau.config.columnLabel", "Column label for {column}", {column: columnName(col)}));
		paintUserInput(label, draft.labels[col.data] || "");
		label.placeholder = columnName(col);
		label.addEventListener("input", function () {
			const v = label.value;
			if (v == null || String(v).trim() === "") delete draft.labels[col.data];
			else draft.labels[col.data] = String(v);
			markDirty(ctx);
		});
		row.appendChild(label);

		if (Array.isArray(col.formats) && col.formats.length) {
			const sel = document.createElement("select");
			sel.className = "juneau-config-col-format";
			sel.setAttribute("aria-label", t("juneau.config.columnFormat", "Column format for {column}", {column: columnName(col)}));
			const empty = document.createElement("option");
			empty.value = "";
			paintUserText(empty, t("juneau.config.formatDefault", "(default)"));
			sel.appendChild(empty);
			col.formats.forEach(function (fmt) {
				const opt = document.createElement("option");
				opt.value = fmt;
				paintUserText(opt, fmt);
				sel.appendChild(opt);
			});
			sel.value = draft.formats[col.data] || "";
			sel.addEventListener("change", function () {
				if (!sel.value) delete draft.formats[col.data];
				else draft.formats[col.data] = sel.value;
				markDirty(ctx);
			});
			row.appendChild(sel);
		} else {
			const none = document.createElement("span");
			none.className = "juneau-config-col-format-none";
			row.appendChild(none);
		}

		row.appendChild(buildWidthControl(ctx, col, draft));
		row.appendChild(buildFreezeControl(ctx, col, draft));

		const spacer = document.createElement("span");
		spacer.className = "juneau-config-col-spacer";
		row.appendChild(spacer);

		const remove = document.createElement("button");
		remove.type = "button";
		remove.className = "juneau-config-col-remove";
		remove.setAttribute("aria-label", t("juneau.config.removeColumn", "Remove column {column}", {column: columnName(col)}));
		paintUserText(remove, "×");
		remove.disabled = !canHideColumn(draft, currentCatalog(ctx), col.data);
		remove.addEventListener("click", function () {
			if (!canHideColumn(draft, currentCatalog(ctx), col.data)) return;
			draft.visible = draft.visible.filter(function (id) { return id !== col.data; });
			markDirty(ctx);
			renderChooserColumnList(ctx);
		});
		row.appendChild(remove);

		return row;
	}

	/** Fills the Available pane: catalog columns not shown, filtered by the Find text. */
	function renderAvailableColumns(ctx) {
		const list = ctx._configAvailListEl;
		if (!list) return;
		while (list.firstChild) list.firstChild.remove();
		const draft = ctx._configDraft;
		const q = String(ctx._configFindEl?.value || "").trim().toLowerCase();
		const avail = currentCatalog(ctx).filter(function (c) { return c?.data != null && !draft.visible.includes(c.data); });
		const shown = avail.filter(function (c) { return !q || String(columnName(c)).toLowerCase().includes(q); });
		if (!shown.length) {
			const note = document.createElement("div");
			note.className = "juneau-config-empty-note";
			paintUserText(note, avail.length ? t("juneau.config.noMatchingColumns", "No matching columns.") : t("juneau.config.allColumnsShown", "All columns are shown."));
			list.appendChild(note);
			return;
		}
		if (!shown.some(function (c) { return c.data === ctx._configAvailSelected; })) ctx._configAvailSelected = null;
		shown.forEach(function (c, i) {
			list.appendChild(buildAvailableRow(ctx, c, ctx._configAvailSelected == null ? i === 0 : c.data === ctx._configAvailSelected));
		});
	}

	function selectAvailableRow(ctx, row) {
		const list = ctx._configAvailListEl;
		if (!list || !row) return;
		ctx._configAvailSelected = row.dataset.col;
		paintColumnDetail(ctx, row.dataset.col);
		Array.prototype.forEach.call(list.querySelectorAll(".juneau-config-avail"), function (r) {
			const on = r === row;
			r.setAttribute("aria-selected", on ? "true" : "false");
			r.tabIndex = on ? 0 : -1;
		});
		row.focus?.();
	}

	function addAvailableColumn(ctx, dataKey) {
		if (!addColumnToView(ctx._configDraft, dataKey)) return;
		ctx._configAvailSelected = null;
		markDirty(ctx);
		renderChooserColumnList(ctx);
		const next = ctx._configAvailListEl?.querySelector?.(".juneau-config-avail");
		if (next) selectAvailableRow(ctx, next);
	}

	/** One Available row: a single click selects it; a double click or Enter adds it to the view. */
	function buildAvailableRow(ctx, col, tabStop) {
		const row = document.createElement("div");
		row.className = "juneau-config-avail";
		row.dataset.col = col.data;
		row.setAttribute("role", "option");
		row.setAttribute("aria-selected", col.data === ctx._configAvailSelected ? "true" : "false");
		row.tabIndex = tabStop ? 0 : -1;
		row.setAttribute("draggable", "true");
		row.appendChild(buildGrip());
		const rowName = document.createElement("span");
		rowName.className = "juneau-config-avail-name";
		paintUserText(rowName, columnName(col));
		row.appendChild(rowName);
		row.addEventListener("dragstart", function (e) {
			ctx._configDragKey = col.data;
			ctx._configDragFrom = "available";
			if (e?.dataTransfer) {
				e.dataTransfer.effectAllowed = "move";
				e.dataTransfer.setData("text/plain", String(col.data));
			}
		});
		row.addEventListener("dragend", function () {
			ctx._configDragKey = null;
			ctx._configDragFrom = null;
		});
		row.addEventListener("click", function () { selectAvailableRow(ctx, row); });
		row.addEventListener("dblclick", function () { addAvailableColumn(ctx, col.data); });
		row.addEventListener("keydown", function (e) {
			if (e?.key === "Enter") { e.preventDefault?.(); addAvailableColumn(ctx, col.data); return; }
			const delta = { ArrowUp: -1, ArrowDown: 1 }[e?.key];
			if (!delta) return;
			e.preventDefault?.();
			const rows = Array.prototype.slice.call(ctx._configAvailListEl.querySelectorAll(".juneau-config-avail"));
			const target = rows[rows.indexOf(row) + delta];
			if (target) selectAvailableRow(ctx, target);
		});
		return row;
	}

	/** The View tab: Available columns (left) and the selected-columns grid (right). */
	function buildViewTabPanes(ctx, seq) {
		const panes = document.createElement("div");
		panes.className = "juneau-config-view-panes";

		const availPane = document.createElement("div");
		availPane.className = "juneau-config-avail-pane";
		const availTitle = document.createElement("div");
		availTitle.className = "juneau-config-pane-title juneau-config-sr-only";
		availTitle.id = "juneau-config-" + seq + "-avail-title";
		paintUserText(availTitle, t("juneau.config.availableColumns", "Available columns"));
		availPane.appendChild(availTitle);
		const find = document.createElement("input");
		find.type = "search";
		find.className = "juneau-config-find";
		find.placeholder = t("juneau.config.findPlaceholder", "Find...");
		find.setAttribute("aria-label", t("juneau.config.findColumns", "Find columns"));
		find.addEventListener("input", function () { renderAvailableColumns(ctx); });
		ctx._configFindEl = find;
		availPane.appendChild(find);
		const availList = document.createElement("div");
		availList.className = "juneau-config-avail-list";
		availList.setAttribute("role", "listbox");
		availList.setAttribute("aria-labelledby", availTitle.id);
		ctx._configAvailListEl = availList;
		availPane.appendChild(availList);
		panes.appendChild(availPane);

		const selPane = document.createElement("div");
		selPane.className = "juneau-config-sel-pane";
		const head = document.createElement("div");
		head.className = "juneau-config-col-head";
		head.setAttribute("aria-hidden", "true");
		[["handle", ""], ["name", t("juneau.config.header.name", "Name")], ["label", t("juneau.config.header.label", "Label")], ["format", t("juneau.config.header.format", "Format")], ["width", t("juneau.config.header.width", "Width")], ["freeze", t("juneau.config.freeze", "Freeze")], ["spacer", ""], ["remove", ""]].forEach(function (h) {
			const cell = document.createElement("span");
			cell.className = "juneau-config-col-head-" + h[0];
			paintUserText(cell, h[1]);
			head.appendChild(cell);
		});
		selPane.appendChild(head);
		const list = document.createElement("div");
		list.className = "juneau-config-col-list";
		ctx._configListEl = list;
		wireListDrop(ctx, list);
		selPane.appendChild(list);
		panes.appendChild(selPane);
		const wrap = document.createElement("div");
		wrap.className = "juneau-config-view-tab";
		wrap.appendChild(panes);
		if (columnResizeOn(ctx)) {
			const resetWidths = document.createElement("button");
			resetWidths.type = "button";
			resetWidths.className = "juneau-config-reset-widths";
			paintUserText(resetWidths, t("juneau.config.resetColumnWidths", "Reset column widths"));
			resetWidths.addEventListener("click", function () {
				ctx._configDraft.widths = {};
				markDirty(ctx);
				renderChooserColumnList(ctx);
			});
			wrap.appendChild(resetWidths);
		}
		const detail = document.createElement("div");
		detail.className = "juneau-config-detail";
		detail.setAttribute("role", "status");
		detail.setAttribute("aria-live", "polite");
		ctx._configDetailEl = detail;
		paintUserText(detail, detailDefaultText());
		wrap.appendChild(detail);
		return wrap;
	}

	/** The pointer of the active entry; {@code Default} until one is chosen. */
	function activePointer(ctx) {
		return ctx._configActiveName == null ? DEFAULT_ENTRY : String(ctx._configActiveName);
	}

	function filterPresetsOf(ctx) {
		return Array.isArray(ctx?.viewDef?.filterPresets) ? ctx.viewDef.filterPresets : [];
	}

	function presetOfPointer(ctx, pointer) {
		const p = String(pointer);
		if (!p.startsWith(PRESET_PREFIX)) {
			return null;
		}
		const id = p.slice(PRESET_PREFIX.length);
		return filterPresetsOf(ctx).find(function (x) { return x.id === id; }) || null;
	}

	function pointerLabel(ctx, pointer) {
		const preset = presetOfPointer(ctx, pointer);
		if (!preset) {
			return String(pointer);
		}
		return preset.label == null ? preset.id : String(preset.label);
	}

	function listingNames(listing) {
		return (listing?.views || []).map(function (v) { return v?.name != null ? String(v.name) : String(v); });
	}

	function filterMessage(key, a, b) {
		const m = NS.init?.announceMessages?.[key];
		if (typeof m === "function") {
			return m(a, b);
		}
		return m == null ? "" : String(m);
	}

	/** Announces through the table's live region: one announcement per action. */
	function announceFilter(table, message) {
		if (message && typeof NS.init?.announce === "function") {
			NS.init.announce(table, message);
		}
	}

	function sortKey(list) {
		return JSON.stringify((list || []).map(function (e) { return [String(e.column), e.dir === "desc" ? "desc" : "asc"]; }));
	}

	function optionText(v) {
		return v == null ? "" : String(v);
	}

	/**
	 * Whether the live table differs from the active entry: the search text, the column filters, the sort, and the
	 * ribbon options the entry names (Default names every option, at its authored value).  A synchronous compare.
	 */
	function filterEdited(ctx) {
		if (!ctx?.dataTable || typeof NS.init?.readFilterState !== "function") {
			return false;
		}
		const pointer = activePointer(ctx);
		const plan = ctx._configActiveState || (pointer === DEFAULT_ENTRY ? defaultFilterState() : null);
		if (!plan) {
			return false;
		}
		let live;
		try {
			live = NS.init.readFilterState(ctx);
		} catch (e) { // NOSONAR javascript:S2486 -- a table that cannot report its state yet (mid-rebuild) reads as unedited
			return false;
		}
		if (optionText(live.search) !== optionText(plan.search)) {
			return true;
		}
		if (JSON.stringify(compactColumns(live.columns)) !== JSON.stringify(compactColumns(plan.columns))) {
			return true;
		}
		// A plan with no sort means the authored default order, resolved the way the grid resolves it (a view that declares
		// none sorts by its first orderable column).
		const wanted = plan.order || authoredSort(ctx);
		if (sortKey(live.sort) !== sortKey(wanted)) {
			return true;
		}
		if (JSON.stringify(compactGroup(live.group)) !== JSON.stringify(compactGroup(plan.group))) {
			return true;
		}
		const named = { ...plan.options };
		if (pointer === DEFAULT_ENTRY && typeof NS.init?.ribbonAuthoredDefaults === "function") {
			Object.assign(named, NS.init.ribbonAuthoredDefaults(ctx.viewDef));
		}
		return Object.keys(named).some(function (k) {
			return optionText(ctx.activeState?.[k]) !== optionText(named[k]);
		});
	}

	/** The view's authored default sort in capture shape, resolved by the grid's own rule. */
	function authoredSort(ctx) {
		if (typeof NS.init?.resolveOrder !== "function") {
			return ctxDefaultOrder(ctx).map(function (e) { return { column: e.data, dir: e.dir }; });
		}
		return NS.init.resolveOrder(ctx.viewDef, ctx.optsColumns).map(function (pair) {
			const def = (ctx.optsColumns || [])[pair[0]];
			return { column: String(def?.data), dir: pair[1] === "desc" ? "desc" : "asc" };
		});
	}

	function paintFilterSelect(sel, model) {
		if (!sel) return;
		while (sel.firstChild) sel.firstChild.remove();
		model.items.forEach(function (i) {
			const opt = document.createElement("option");
			opt.value = i.value;
			opt.setAttribute("data-name", i.value); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
			opt.setAttribute("data-overridden", i.overridden ? "true" : "false"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
			paintUserText(opt, i.label);
			sel.appendChild(opt);
		});
		sel.value = model.selected;
	}

	/** Repaints both saved-filter selects (ribbon and dialog) from the cached listing, without a storage read. */
	function repaintSavedFilters(ctx) {
		const names = listingNames(ctx._configListing);
		const model = ribbonFiltersModel(filterPresetsOf(ctx), names, activePointer(ctx), filterEdited(ctx));
		if (ctx._configRibbonFiltersEl) {
			paintFilterSelect(ctx._configRibbonFiltersEl, model);
			ctx._configRibbonFiltersEl.hidden = !model.visible;
		}
		paintFilterSelect(ctx._configSelectEl, model);
		refreshSavedBarState(ctx);
	}

	/** Reads the entry list and repaints both selects.  Safe when neither select exists (a no-op). */
	function refreshSavedFilters(ctx, listing) {
		const table = ctx?._configRibbonTable || ctx?.table;
		if (!table || !NS.persistence || !(ctx._configRibbonFiltersEl || ctx._configSelectEl)) {
			return Promise.resolve();
		}
		const read = listing ? Promise.resolve(listing) : NS.persistence.list(table);
		return read.then(function (l) {
			if (ctx._configActiveName === undefined) {
				ctx._configActiveName = l?.active == null ? DEFAULT_ENTRY : l.active;
			}
			ctx._configListing = l;
			repaintSavedFilters(ctx);
		}, function () { /* keeps its last state */ });
	}

	/** Resolves the apply-plan of {@code pointer}: Default, an authored preset (or its override) or a user entry. */
	function planForPointer(table, ctx, pointer) {
		if (pointer === DEFAULT_ENTRY) {
			return Promise.resolve({ state: defaultFilterState(), label: defaultViewLabel() });
		}
		const preset = presetOfPointer(ctx, pointer);
		return NS.persistence.load(table, pointer).then(function (entry) {
			if (entry != null) {
				return { state: entryToFilterState(entry), label: pointerLabel(ctx, pointer) };
			}
			if (preset) {
				return { state: presetToFilterState(preset), label: pointerLabel(ctx, pointer) };
			}
			return null;
		});
	}

	/** Puts the dialog's draft (and the committed View Settings) on the plan's view, so the dialog agrees with the table. */
	function reseedDraftFromPlan(table, ctx, state) {
		let draft = null;
		if (state.view) {
			draft = draftFromViewSettings(currentCatalog(ctx), { schemaVersion: CURRENT_SCHEMA_VERSION, labels: {}, formats: {}, ...state.view }, ctxDefaultOrder(ctx));
		} else if (state.resetView) {
			draft = defaultDraftForCtx(ctx);
		}
		if (!draft) {
			return;
		}
		ctx._configDraft = draft;
		ctx._configCleanSnapshot = snapshotDraft(draft);
		ctx._configAppliedKey = viewFacetKey(draft);
		ctx._configDirty = false;
		writeViewSettings(table, viewSettingsFromDraft(draft));
		if (ctx._configBackdrop) {
			renderConfigTabBodies(ctx);
		}
		refreshChooserDirty(ctx);
	}

	/** Applies the entry {@code pointer} to the table and remembers it as the active one. */
	function chooseFilter(table, ctx, pointer) {
		const generation = (ctx._configChooseGen || 0) + 1;
		ctx._configChooseGen = generation;
		return planForPointer(table, ctx, pointer).then(function (plan) {
			if (ctx._configChooseGen !== generation) {
				return false; // a later pick superseded this one while its entry was loading
			}
			if (!plan) {
				showFilterError(ctx, t("juneau.config.filterUnavailable", "That saved filter is no longer available."));
				return refreshSavedFilters(ctx).then(function () { return false; }); // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
			}
			// The rebuild reads its column layout from here, not from the previous page-state blob.
			if (plan.state.view) {
				const v = draftFromViewSettings(currentCatalog(ctx), { schemaVersion: CURRENT_SCHEMA_VERSION, labels: {}, formats: {}, ...plan.state.view }, ctxDefaultOrder(ctx));
				ctx._layoutDraft = { widths: normalizeWidths(v.widths), frozen: normalizeFrozen(v.frozen) };
			} else if (plan.state.resetView && ctx._configAppliedKey != null) {
				ctx._layoutDraft = { widths: {}, frozen: null };
			}
			if (typeof NS.init?.applyFilterState === "function") {
				NS.init.applyFilterState(ctx, plan.state);
			}
			reseedDraftFromPlan(table, ctx, plan.state);
			ctx._configActiveName = pointer;
			ctx._configActiveState = plan.state;
			showFilterError(ctx, "");
			announceFilter(table, filterMessage("filterApplied", plan.label));
			return Promise.resolve(NS.persistence.setActive(table, pointer))
				.catch(function () { /* the filter itself already applied; remembering it is best-effort */ }) // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
				.then(function () { return refreshSavedFilters(ctx); }) // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
				.then(function () { return true; }); // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
		}, function () {
			if (ctx._configChooseGen !== generation) {
				return false;
			}
			showFilterError(ctx, t("juneau.config.filterUnreadable", "That saved filter could not be read."));
			return refreshSavedFilters(ctx).then(function () { return false; }); // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
		});
	}

	/**
	 * Builds the saved-filters drop-down the ribbon shows right before the gear.  Choosing an entry applies it.
	 * Returns {@code null} when the table turned the control off.
	 */
	function buildSavedFiltersDropdown(table, ctx) {
		if (ctx?.viewDef?.savedFiltersInRibbon === false || !NS.persistence) {
			return null;
		}
		const sel = document.createElement("select");
		sel.className = "juneau-config-ribbon-filters";
		sel.setAttribute("aria-label", t("juneau.config.savedFilters", "Saved filters"));
		sel.hidden = true;
		ctx._configRibbonFiltersEl = sel;
		ctx._configRibbonTable = table;
		sel.addEventListener("change", function () {
			const pointer = sel.value;
			if (!confirmDiscard(ctx)) { repaintSavedFilters(ctx); return; }
			chooseFilter(table, ctx, pointer);
		});
		if (!ctx._configFilterWatch && typeof NS.tableBus?.onFilter === "function") {
			ctx._configFilterWatch = true;
			NS.tableBus.onFilter(ctx, function () { repaintSavedFilters(ctx); });
		}
		const dt = ctx.dataTable;
		if (dt && typeof dt.on === "function" && ctx._configWatchedDt !== dt) {
			ctx._configWatchedDt = dt;
			dt.on("order.dt", function () { repaintSavedFilters(ctx); });
		}
		refreshSavedFilters(ctx);
		return sel;
	}

	/** Save acts on a user entry or an authored preset; Rename and Delete only on a user entry; Reset only on an overridden preset. */
	function refreshSavedBarState(ctx) {
		const pointer = activePointer(ctx);
		const isDefault = pointer === DEFAULT_ENTRY;
		const isPreset = pointer.startsWith(PRESET_PREFIX);
		if (ctx._configRenameBtn) {
			ctx._configRenameBtn.disabled = isDefault || isPreset;
		}
		if (ctx._configDeleteBtn) {
			ctx._configDeleteBtn.disabled = isDefault || isPreset;
		}
		if (ctx._configResetPresetBtn) {
			ctx._configResetPresetBtn.hidden = !(isPreset && listingNames(ctx._configListing).includes(pointer));
		}
	}

	/** Shows {@code message} in the bar's alert line (empty clears it) and flags the name field. */
	function showFilterError(ctx, message) {
		const el = ctx._configErrorEl;
		if (el) {
			paintUserText(el, message == null ? "" : message);
			el.hidden = !message;
		}
		if (ctx._configNameInput) {
			if (message) {
				ctx._configNameInput.setAttribute("aria-invalid", "true");
			} else {
				ctx._configNameInput.removeAttribute("aria-invalid");
			}
		}
	}

	/** Opens the bar's inline name field for "saveas" or "rename". */
	function openNameField(ctx, mode, hint) {
		const field = ctx._configNameField;
		const input = ctx._configNameInput;
		if (!field || !input) return;
		ctx._configNameMode = mode;
		const pointer = activePointer(ctx);
		const current = pointerLabel(ctx, pointer);
		let seed = "";
		if (mode === "rename") {
			seed = current;
		} else if (pointer !== DEFAULT_ENTRY) {
			seed = t("juneau.config.copyName", "{name} copy", {name: current});
		}
		paintUserInput(input, seed);
		paintUserText(ctx._configNameOk, mode === "rename" ? t("juneau.config.rename", "Rename") : t("juneau.config.save", "Save"));
		if (ctx._configSavedBar) ctx._configSavedBar.dataset.naming = "true";
		field.hidden = false;
		showFilterError(ctx, hint || "");
		input.focus?.();
		input.select?.();
	}

	function closeNameField(ctx) {
		const wasOpen = ctx._configNameMode != null;
		if (ctx._configNameField) ctx._configNameField.hidden = true;
		if (ctx._configSavedBar) ctx._configSavedBar.dataset.naming = "false";
		ctx._configNameMode = null;
		showFilterError(ctx, "");
		if (wasOpen) (ctx._configSaveAsBtn || ctx._configSelectEl)?.focus?.();
	}

	/** The entry the live table and the dialog's View Settings draft make, saved under {@code name}. */
	function captureLiveEntry(table, ctx, name, presetId) {
		NS.config.seedChooserDraft(table, ctx);
		const live = typeof NS.init?.readFilterState === "function" ? NS.init.readFilterState(ctx) : {};
		live.view = viewSettingsFromDraft(ctx._configDraft);
		return captureFilterEntry(name, live, presetId);
	}

	/**
	 * Saves the live state under {@code name} (a user name, or {@code @preset/<id>} for a preset override) and makes it
	 * the active entry.  Rejects with the storage error after showing it.
	 */
	function saveFilter(table, ctx, name, presetId) {
		const entry = captureLiveEntry(table, ctx, name, presetId);
		const check = validateEntryName(name, entry);
		if (!check.ok) {
			showFilterError(ctx, check.message);
			return Promise.reject(new Error(check.message));
		}
		return NS.persistence.saveAndActivate(table, name, serializeFilterEntry(entry)).then(function () {
			ctx._configActiveName = name;
			ctx._configActiveState = entryToFilterState(entry);
			ctx._configCleanSnapshot = snapshotDraft(ctx._configDraft);
			ctx._configDirty = false;
			refreshChooserDirty(ctx);
			showFilterError(ctx, "");
			announceFilter(table, filterMessage("filterSaved", pointerLabel(ctx, name)));
			return refreshSavedFilters(ctx);
		}, function (e) {
			const typed = toTypedError(e);
			showFilterError(ctx, typed.code === "quota" ? t("juneau.config.storageQuota", "Storage quota exceeded.") : (typed.message || t("juneau.config.saveFailed", "Save failed.")));
			throw e;
		});
	}

	/** The Save button: overwrites a user entry, writes an override for a preset, and asks for a name on Default. */
	function saveActiveFilter(table, ctx) {
		const pointer = activePointer(ctx);
		if (pointer === DEFAULT_ENTRY) {
			openNameField(ctx, "saveas", t("juneau.config.nameToSave", "Name the filter to save it."));
			return Promise.resolve(false);
		}
		const presetId = pointer.startsWith(PRESET_PREFIX) ? pointer.slice(PRESET_PREFIX.length) : null;
		return saveFilter(table, ctx, pointer, presetId).then(function () { return true; }, function () { return false; });
	}

	/** Deletes the active user entry; the active entry becomes Default and the table keeps its state. */
	function deleteActiveFilter(table, ctx) {
		const name = activePointer(ctx);
		if (name === DEFAULT_ENTRY || name.startsWith(PRESET_PREFIX)) {
			showFilterError(ctx, name === DEFAULT_ENTRY ? t("juneau.config.deleteDefault", "The Default entry cannot be deleted.") : t("juneau.config.deleteAuthored", "An authored filter cannot be deleted; reset it instead."));
			return Promise.resolve(false);
		}
		closeNameField(ctx);
		return NS.persistence["delete"](table, name).then(function () {
			return NS.persistence.setActive(table, DEFAULT_ENTRY);
		}).then(function () {
			ctx._configActiveName = DEFAULT_ENTRY;
			ctx._configActiveState = undefined;
			announceFilter(table, filterMessage("filterDeleted", name));
			return refreshSavedFilters(ctx);
		}).then(function () {
			ctx._configSelectEl?.focus?.();
			return true;
		}, function (e) {
			showFilterError(ctx, toTypedError(e).message || t("juneau.config.deleteFailed", "Delete failed."));
			return false;
		});
	}

	/** Drops the override of the active preset and applies the authored preset again. */
	function resetActivePreset(table, ctx) {
		const pointer = activePointer(ctx);
		const preset = presetOfPointer(ctx, pointer);
		if (!preset) {
			return Promise.resolve(false);
		}
		return NS.persistence["delete"](table, pointer).then(function () {
			const state = presetToFilterState(preset);
			if (typeof NS.init?.applyFilterState === "function") {
				NS.init.applyFilterState(ctx, state);
			}
			reseedDraftFromPlan(table, ctx, state);
			ctx._configActiveName = pointer;
			ctx._configActiveState = state;
			return Promise.resolve(NS.persistence.setActive(table, pointer)).catch(function () { /* best-effort */ }); // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
		}).then(function () {
			announceFilter(table, filterMessage("filterReset", pointerLabel(ctx, pointer)));
			return refreshSavedFilters(ctx);
		}).then(function () { return true; }, function (e) {
			showFilterError(ctx, toTypedError(e).message || t("juneau.config.resetFailed", "Reset failed."));
			return false;
		});
	}

	/**
	 * Renames the user entry {@code oldName} to {@code newName} through the existing persistence calls: save a copy under
	 * the new name, then delete the old one.  When the delete fails the copy is removed again and the old entry stays the
	 * active one, so a failed rename leaves storage as it was.
	 *
	 * @return A promise of true when the rename went through.
	 */
	function renameSavedView(table, ctx, oldName, newName) {
		let ok = false;
		if (String(oldName).startsWith(PRESET_PREFIX)) {
			showFilterError(ctx, t("juneau.config.renameAuthored", "An authored filter cannot be renamed."));
			return Promise.resolve(false);
		}
		return NS.persistence.load(table, oldName).then(function (entry) {
			const copy = { ...entry, name: newName, updatedAt: Date.now() };
			const check = validateEntryName(newName, copy);
			if (!check.ok) {
				throw Object.assign(new Error(check.message), { code: "malformed" });
			}
			return NS.persistence.saveAndActivate(table, newName, serializeFilterEntry(copy));
		}).then(function () {
			return NS.persistence["delete"](table, oldName).then(function () { // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
				ok = true;
				ctx._configActiveName = newName;
				announceFilter(table, filterMessage("filterRenamed", oldName, newName));
			}, function (e) {
				const why = toTypedError(e).message || t("juneau.config.oldEntryNotDeleted", "the old entry could not be deleted");
				return Promise.resolve()
					.then(function () { return NS.persistence["delete"](table, newName); }) // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
					.then(function () { return NS.persistence.setActive(table, oldName); }) // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
					.catch(function () { /* the error below already reports the failed rename */ }) // NOSONAR javascript:S9381 - nested on purpose: the continuation must run after the outer step settles, so flattening would reorder the refresh and persistence calls
					.then(function () {
						ctx._configActiveName = oldName;
						showFilterError(ctx, t("juneau.config.renameFailedWhy", "Rename failed: {reason}", {reason: why}));
					});
			});
		}, function (e) {
			showFilterError(ctx, toTypedError(e).message || t("juneau.config.renameFailed", "Rename failed."));
		}).then(function () {
			return refreshSavedFilters(ctx);
		}).then(function () { return ok; });
	}

	function confirmDiscard(ctx) {
		if (!ctx._configDirty) return true;
		if (typeof NS.config.confirmDiscard === "function")
			return !!NS.config.confirmDiscard();
		if (typeof window.confirm === "function")
			return window.confirm(t("juneau.config.discardChanges", "Discard unsaved changes?"));
		return true;
	}

	function applyDraft(table, ctx) {
		const saved = {
			schemaVersion: CURRENT_SCHEMA_VERSION,
			visible: ctx._configDraft.visible.slice(),
			order: ctx._configDraft.order.slice(),
			labels: { ...ctx._configDraft.labels },
			formats: { ...ctx._configDraft.formats }
		};
		const draft = ctx._configDraft;
		const visible = visibleConfigTabs(ctx.viewDef);
		const tabOn = function (tab) { return visible.includes(tab); };
		// The rebuild reads its column layout from here, because the blob is only written once the apply succeeds.
		ctx._layoutDraft = { widths: normalizeWidths(draft.widths), frozen: normalizeFrozen(draft.frozen) };
		const result = applyView(table, saved, {
			defaultOrder: (tabOn("sort") && draft.sort?.length)
				? draft.sort.map(function (e) { return { data: e.column, dir: e.dir }; })
				: undefined,
			searchMembership: tabOn("search") ? draft.search : undefined
		});
		if (result?.ok) {
			// Apply COMMITS the View Settings to the page-state store so a reload restores them per-table,
			// AND applies search/sort/options to the live grid itself, the same way construction-time
			// restore does - no more "nothing visibly changes until the next reload."
			if (tabOn("options") && typeof NS.init?.applyRestoredOptionsToLiveGrid === "function")
				NS.init.applyRestoredOptionsToLiveGrid(table, ctx, draft.options);
			writeViewSettings(table, viewSettingsFromDraft(ctx._configDraft));
			ctx._configCleanSnapshot = snapshotDraft(ctx._configDraft);
			ctx._configAppliedKey = viewFacetKey(ctx._configDraft);
			ctx._configDirty = false;
			refreshChooserDirty(ctx);
			showChooserStatus(ctx, "", false);
			refreshSavedFilters(ctx);
		} else if (result?.reason === "in-flight") {
			showChooserStatus(ctx, t("juneau.config.finishFirst", "Finish the in-progress action first."), true);
		} else if (result && !result.ok) {
			showChooserStatus(ctx, result.message || t("juneau.config.applyFailed", "Could not apply view."), true);
		}
		return result;
	}

	/** The four View Settings tabs, in header order. */
	const CONFIG_TABS = ["view", "search", "sort", "options"];
	const configTabLabels = () => ({ view: t("juneau.config.tab.view", "View"), search: t("juneau.config.tab.search", "Search"), sort: t("juneau.config.tab.sort", "Sort"), options: t("juneau.config.tab.options", "Options") });

	/** Bumped once per {@code openChooser} call so each dialog's tab/panel ids are unique on the page. */
	let configDialogSeq = 0;

	/** Public JSON key per internal tab id: `columnConfig.tabs` lists these public names. */
	const CONFIG_TAB_PUBLIC_KEYS = { view: "columns", search: "search", sort: "sort", options: "options" };

	/**
	 * Resolves which of the four tabs {@code viewDef.columnConfig} allows.
	 * {@code columnConfig: true} (or any other non-object truthy value - the pre-existing default) means "all four
	 * tabs", in {@link #CONFIG_TABS}'s fixed order regardless of the order names are given in. {@code columnConfig:
	 * {tabs: [...]}} restricts to the named public keys; unknown names are dropped, and an empty or all-unknown
	 * {@code tabs} array falls back to "all four tabs" rather than "no tabs" (an accidental {@code {tabs: []}} must
	 * not silently produce a chooser with nothing in it).
	 */
	function visibleConfigTabs(viewDef) {
		const cc = viewDef?.columnConfig;
		if (!cc || typeof cc !== "object" || !Array.isArray(cc.tabs)) return CONFIG_TABS.slice();
		const wanted = Object.create(null);
		cc.tabs.forEach(function (name) { wanted[name] = true; });
		const out = CONFIG_TABS.filter(function (t) { return wanted[CONFIG_TAB_PUBLIC_KEYS[t]]; });
		return out.length ? out : CONFIG_TABS.slice();
	}

	/**
	 * Shows one tab body and hides the rest, moves the active class onto its button, updates each tab button's
	 * {@code aria-selected} and roving {@code tabindex} (only the active tab is {@code tabindex="0"}; the
	 * rest are {@code tabindex="-1"}, per the WAI-ARIA APG tabs pattern).
	 */
	function selectConfigTab(ctx, name) {
		ctx._configActiveTab = name;
		const buttons = ctx._configTabButtons || {};
		const bodies = ctx._configTabBodies || {};
		(ctx._configVisibleTabs || CONFIG_TABS).forEach(function (t) {
			const btn = buttons[t];
			if (btn?.classList) btn.classList.toggle("juneau-config-tab-active", t === name);
			if (btn) {
				btn.setAttribute("aria-selected", t === name ? "true" : "false");
				btn.tabIndex = t === name ? 0 : -1;
			}
			const body = bodies[t];
			if (body) body.hidden = t !== name;
		});
	}

	/**
	 * One membership checkbox row: a checkbox toggling {@code dataKey}'s presence in the draft's
	 * {@code facetKey} array, plus the (user-controlled) column label painted with {@code textContent} only.
	 */
	function buildMembershipRow(ctx, col, facetKey) {
		const row = document.createElement("div");
		row.className = "juneau-config-member-row";
		row.dataset.col = col.data;

		const cb = document.createElement("input");
		cb.type = "checkbox";
		cb.className = "juneau-config-member-toggle";
		const draftList = ctx._configDraft[facetKey] || (ctx._configDraft[facetKey] = []);
		cb.checked = draftList.includes(col.data);
		cb.setAttribute("aria-label", facetKey === "search" ? t("juneau.config.searchableColumn", "Searchable {column}", {column: col.title || col.data}) : t("juneau.config.sortableColumn", "Sortable {column}", {column: col.title || col.data}));
		cb.addEventListener("change", function () {
			const list = ctx._configDraft[facetKey] || (ctx._configDraft[facetKey] = []);
			if (cb.checked) {
				if (!list.includes(col.data)) {
					list.push(col.data);
				}
			} else {
				ctx._configDraft[facetKey] = list.filter(function (id) { return id !== col.data; });
			}
			markDirty(ctx);
		});
		row.appendChild(cb);

		const name = document.createElement("span");
		name.className = "juneau-config-member-name";
		paintUserText(name, col.title || col.data);
		row.appendChild(name);
		return row;
	}

	/** Fills {@code listEl} with a membership row per capable column; a facet with no capable columns shows a note. */
	function renderMembershipList(ctx, listEl, capableColumns, facetKey) {
		if (!listEl) return;
		while (listEl.firstChild) listEl.firstChild.remove();
		if (!capableColumns.length) {
			const note = document.createElement("div");
			note.className = "juneau-config-empty-note";
			paintUserText(note, facetKey === "search" ? t("juneau.config.noSearchableColumns", "No searchable columns.") : t("juneau.config.noSortableColumns", "No sortable columns."));
			listEl.appendChild(note);
			return;
		}
		capableColumns.forEach(function (col) {
			listEl.appendChild(buildMembershipRow(ctx, col, facetKey));
		});
	}

	/**
	 * One ordered Sort-tab row: a checkbox toggling membership (unchecking removes it from `draft.sort`
	 * entirely - {@link #buildUnsortedRow} re-adds it at the tail when re-checked), an Up/Down reorder pair, and
	 * an Asc/Desc select - all draft-mutating.
	 */
	function buildSortRow(ctx, col, draft, index, count) {
		const row = document.createElement("div");
		row.className = "juneau-config-sort-row";
		row.dataset.col = col.data;

		const cb = document.createElement("input");
		cb.type = "checkbox";
		cb.className = "juneau-config-sort-toggle";
		cb.checked = true;
		cb.setAttribute("aria-label", t("juneau.config.sortableColumn", "Sortable {column}", {column: col.title || col.data}));
		cb.addEventListener("change", function () {
			if (!cb.checked) draft.sort = draft.sort.filter(function (e) { return e.column !== col.data; });
			markDirty(ctx);
			renderSortList(ctx);
		});
		row.appendChild(cb);

		const name = document.createElement("span");
		name.className = "juneau-config-sort-name";
		paintUserText(name, col.title || col.data);
		row.appendChild(name);

		const dirSel = document.createElement("select");
		dirSel.className = "juneau-config-sort-dir";
		dirSel.setAttribute("aria-label", t("juneau.config.sortDirection", "Sort direction for {column}", {column: col.title || col.data}));
		["asc", "desc"].forEach(function (d) {
			const opt = document.createElement("option");
			opt.value = d;
			paintUserText(opt, d === "asc" ? t("juneau.config.ascending", "Ascending") : t("juneau.config.descending", "Descending"));
			dirSel.appendChild(opt);
		});
		const entry = draft.sort.find(function (e) { return e.column === col.data; });
		dirSel.value = entry ? entry.dir : "asc";
		dirSel.addEventListener("change", function () {
			const e = draft.sort.find(function (e2) { return e2.column === col.data; });
			if (e) { e.dir = dirSel.value === "desc" ? "desc" : "asc"; markDirty(ctx); }
		});
		row.appendChild(dirSel);

		const up = document.createElement("button");
		up.type = "button";
		up.className = "jc-btn juneau-config-sort-move";
		paintUserText(up, t("juneau.config.up", "Up"));
		up.setAttribute("aria-label", t("juneau.config.sortPriorityUp", "Move sort priority up {column}", {column: col.title || col.data}));
		up.disabled = index === 0;
		up.addEventListener("click", function () {
			if (moveSortEntry(draft, col.data, -1)) { markDirty(ctx); renderSortList(ctx); }
		});
		row.appendChild(up);

		const down = document.createElement("button");
		down.type = "button";
		down.className = "jc-btn juneau-config-sort-move";
		paintUserText(down, t("juneau.config.down", "Down"));
		down.setAttribute("aria-label", t("juneau.config.sortPriorityDown", "Move sort priority down {column}", {column: col.title || col.data}));
		down.disabled = index === count - 1;
		down.addEventListener("click", function () {
			if (moveSortEntry(draft, col.data, 1)) { markDirty(ctx); renderSortList(ctx); }
		});
		row.appendChild(down);

		return row;
	}

	/** A sort-capable column NOT currently in `draft.sort`: an unchecked row with no reorder/dir controls. */
	function buildUnsortedRow(ctx, col, draft) {
		const row = document.createElement("div");
		row.className = "juneau-config-sort-row juneau-config-sort-row-unsorted";
		row.dataset.col = col.data;

		const cb = document.createElement("input");
		cb.type = "checkbox";
		cb.className = "juneau-config-sort-toggle";
		cb.checked = false;
		cb.setAttribute("aria-label", t("juneau.config.sortableColumn", "Sortable {column}", {column: col.title || col.data}));
		// The table allows only so many stacked sort keys; once the draft holds that many, further columns stay off.
		const limit = typeof NS.init?.sortKeyLimit === "function" ? NS.init.sortKeyLimit(ctx) : 0;
		if (limit > 0 && draft.sort.length >= limit) {
			cb.disabled = true;
			cb.setAttribute("title", t("juneau.config.sortLimit", "At most {limit} sort columns", {limit: limit}));
		}
		cb.addEventListener("change", function () {
			if (cb.checked) draft.sort.push({ column: col.data, dir: "asc" });
			markDirty(ctx);
			renderSortList(ctx);
		});
		row.appendChild(cb);

		const name = document.createElement("span");
		name.className = "juneau-config-sort-name";
		paintUserText(name, col.title || col.data);
		row.appendChild(name);

		return row;
	}

	/**
	 * Fills the Sort tab from the
	 * current draft: `draft.sort` entries first, in their current order, each with reorder + Asc/Desc controls;
	 * then any remaining sort-capable column not yet in the list, unchecked, appended to the tail of `draft.sort`
	 * the moment its checkbox is ticked.
	 */
	function renderSortList(ctx) {
		const list = ctx._configSortListEl;
		if (!list) return;
		while (list.firstChild) list.firstChild.remove();
		const draft = ctx._configDraft;
		const capable = sortCapableColumns(currentCatalog(ctx));
		if (!capable.length) {
			const note = document.createElement("div");
			note.className = "juneau-config-empty-note";
			paintUserText(note, t("juneau.config.noSortableColumns", "No sortable columns."));
			list.appendChild(note);
			return;
		}
		const byData = catalogByDataLocal(capable);
		const inList = draft.sort.filter(function (e) { return byData[e.column]; });
		const remaining = capable.filter(function (c) {
			return inList.every(function (e) { return e.column !== c.data; });
		});
		inList.forEach(function (e, i) {
			list.appendChild(buildSortRow(ctx, byData[e.column], draft, i, inList.length));
		});
		remaining.forEach(function (c) {
			list.appendChild(buildUnsortedRow(ctx, c, draft));
		});
	}

	/** The Options tab body: EXACTLY four controls — page size, text wrap, row density, auto-refresh. */
	function buildOptionsTabBody(ctx) {
		const body = document.createElement("div");
		body.className = "juneau-config-options";
		const opts = ctx._configDraft.options || (ctx._configDraft.options = defaultOptions());

		const pageRow = document.createElement("label");
		pageRow.className = "juneau-config-opt juneau-config-opt-pagesize";
		const pageLbl = document.createElement("span");
		paintUserText(pageLbl, t("juneau.config.pageSize", "Page size"));
		pageRow.appendChild(pageLbl);
		const pageSel = document.createElement("select");
		pageSel.setAttribute("aria-label", t("juneau.config.pageSize", "Page size"));
		ALLOWED_PAGE_SIZES.forEach(function (n) {
			const opt = document.createElement("option");
			opt.value = String(n);
			paintUserText(opt, String(n));
			pageSel.appendChild(opt);
		});
		pageSel.value = String(opts.pageSize);
		pageSel.addEventListener("change", function () {
			const n = Number.parseInt(pageSel.value, 10);
			if (ALLOWED_PAGE_SIZES.includes(n)) { ctx._configDraft.options.pageSize = n; markDirty(ctx); }
		});
		pageRow.appendChild(pageSel);
		body.appendChild(pageRow);

		const wrapRow = document.createElement("label");
		wrapRow.className = "juneau-config-opt juneau-config-opt-wrap";
		const wrapCb = document.createElement("input");
		wrapCb.type = "checkbox";
		wrapCb.setAttribute("aria-label", t("juneau.config.textWrap", "Text wrap"));
		wrapCb.checked = !!opts.wrap;
		wrapCb.addEventListener("change", function () { ctx._configDraft.options.wrap = !!wrapCb.checked; markDirty(ctx); });
		wrapRow.appendChild(wrapCb);
		const wrapLbl = document.createElement("span");
		paintUserText(wrapLbl, t("juneau.config.textWrap", "Text wrap"));
		wrapRow.appendChild(wrapLbl);
		body.appendChild(wrapRow);

		const densRow = document.createElement("label");
		densRow.className = "juneau-config-opt juneau-config-opt-density";
		const densLbl = document.createElement("span");
		paintUserText(densLbl, t("juneau.config.rowDensity", "Row density"));
		densRow.appendChild(densLbl);
		const densSel = document.createElement("select");
		densSel.setAttribute("aria-label", t("juneau.config.rowDensity", "Row density"));
		ALLOWED_DENSITIES.forEach(function (d) {
			const opt = document.createElement("option");
			opt.value = d;
			paintUserText(opt, d === "compact" ? t("juneau.config.densityCompact", "Compact") : t("juneau.config.densityComfortable", "Comfortable"));
			densSel.appendChild(opt);
		});
		densSel.value = opts.density;
		densSel.addEventListener("change", function () {
			if (ALLOWED_DENSITIES.includes(densSel.value)) { ctx._configDraft.options.density = densSel.value; markDirty(ctx); }
		});
		densRow.appendChild(densSel);
		body.appendChild(densRow);

		const refreshRow = document.createElement("label");
		refreshRow.className = "juneau-config-opt juneau-config-opt-autorefresh";
		const refreshLbl = document.createElement("span");
		paintUserText(refreshLbl, t("juneau.config.autoRefresh", "Auto-refresh"));
		refreshRow.appendChild(refreshLbl);
		const refreshSel = document.createElement("select");
		refreshSel.setAttribute("aria-label", t("juneau.config.autoRefresh", "Auto-refresh"));
		ALLOWED_AUTO_REFRESH_MS.forEach(function (ms) {
			const opt = document.createElement("option");
			opt.value = String(ms);
			paintUserText(opt, autoRefreshLabel(ms));
			refreshSel.appendChild(opt);
		});
		refreshSel.value = String(opts.autoRefreshMs);
		refreshSel.addEventListener("change", function () {
			const ms = Number.parseInt(refreshSel.value, 10);
			if (ALLOWED_AUTO_REFRESH_MS.includes(ms)) { ctx._configDraft.options.autoRefreshMs = ms; markDirty(ctx); }
		});
		refreshRow.appendChild(refreshSel);
		body.appendChild(refreshRow);

		return body;
	}

	/** Rebuilds all three new tab bodies' contents from the current draft (called on open AND on Reset). */
	function renderConfigTabBodies(ctx) {
		renderChooserColumnList(ctx);
		const bodies = ctx._configTabBodies || {};
		renderMembershipList(ctx, ctx._configSearchListEl, searchCapableColumns(currentCatalog(ctx)), "search");
		renderSortList(ctx);
		// Options is a fresh control set each render so it reflects the current draft.options.
		const optHost = bodies.options;
		if (optHost) {
			while (optHost.firstChild) optHost.firstChild.remove();
			optHost.appendChild(buildOptionsTabBody(ctx));
		}
	}

	/** Reset to defaults — drafts the catalog defaults; Apply still commits, Cancel abandons. */
	function resetDraftToDefaults(ctx) {
		ctx._configDraft = defaultDraftForCtx(ctx);
		renderConfigTabBodies(ctx);
		markDirty(ctx);
	}

	/**
	 * Seeds {@code ctx._configDraft} once: the last-applied View Settings when present (the memoized read shared with
	 * {@code go()}'s restore), else catalog defaults.  A schemaVersion mismatch (or missing/non-object blob) discards
	 * the whole blob and arms a one-time notice, shown by {@code openChooser}; {@code readViewSettings} deleting the
	 * blob on detection is what makes it "once".  Also takes the clean snapshot the dirty check compares against.
	 */
	function seedChooserDraft(table, ctx) {
		if (ctx._configDraft == null) {
			const resolved = resolveLastAppliedViewSettings(table, ctx);
			ctx._configDraft = resolved.draft != null ? resolved.draft : defaultDraftForCtx(ctx);
			ctx._configResetNotice = !!resolved.reset;
			ctx._configDirty = false;
		}
		if (ctx._configCleanSnapshot == null)
			ctx._configCleanSnapshot = snapshotDraft(ctx._configDraft);
	}

	/**
	 * The toolbar's Reset: puts {@code table} back on the Default entry (columns, sort, search, column filters and ribbon
	 * options) and applies it at once, with no dialog.  Makes Default the active entry (best-effort, like the chooser's
	 * own select) and never touches chooser DOM, so it works whether or not the View Settings dialog was ever opened.
	 *
	 * @return The {@link #applyDraft} result.
	 */
	function resetToDefaultsAndApply(table, ctx) {
		ctx._configDraft = defaultDraftForCtx(ctx);
		ctx._configActiveName = DEFAULT_ENTRY;
		ctx._configActiveState = undefined;
		if (typeof NS.persistence?.setActive === "function") {
			Promise.resolve(NS.persistence.setActive(table, DEFAULT_ENTRY)).catch(function () { /* quota / private mode -
				the reset itself already applied; remembering it across reloads is best-effort */ });
		}
		const result = applyDraft(table, ctx);
		if (result?.ok && typeof NS.init?.applyFilterState === "function") {
			const options = typeof NS.init.ribbonAuthoredDefaults === "function" ? NS.init.ribbonAuthoredDefaults(ctx.viewDef) : {};
			NS.init.applyFilterState(ctx, { ...defaultFilterState(), options: options, resetView: false });
		}
		return result;
	}

	function openChooser(table, ctx) {
		if (ctx._configBackdrop) {
			closeChooserDialog(ctx);
			return;
		}
		// One slot on the shared dialog stack: refused, like any dialog, once the page is at its cap.
		if (typeof NS.init?.dialogLayerCount === "function" && NS.init.dialogLayerCount() >= NS.init.MAX_DIALOG_DEPTH) {
			NS.init.renderDialogDepthRefusal?.(ctx);
			return;
		}
		NS.config.seedChooserDraft(table, ctx);
		ctx._configVisibleTabs = visibleConfigTabs(ctx.viewDef);

		const seq = ++configDialogSeq;
		const dialogIdPrefix = "juneau-config-" + seq + "-";
		const tabIds = {};
		ctx._configVisibleTabs.forEach(function (t) {
			tabIds[t] = { tab: dialogIdPrefix + "tab-" + t, panel: dialogIdPrefix + "panel-" + t };
		});

		const body = document.createElement("div");
		body.className = "juneau-config-body-host";

		const resetBtn = document.createElement("button");
		resetBtn.type = "button";
		resetBtn.className = "jc-btn juneau-config-reset";
		paintUserText(resetBtn, t("juneau.config.resetToDefaults", "Reset to defaults"));
		resetBtn.addEventListener("click", function () { resetDraftToDefaults(ctx); });

		const ui = NS.init.buildDialogOverlay({
			title: t("juneau.config.viewSettings", "View Settings"), titleIcon: "settings", nav: "folder", confirmLabel: t("juneau.config.apply", "Apply"), body: body, leadActions: [resetBtn]
		}, null, table, null, ctx, "config-" + seq);
		const backdrop = ui.backdrop;
		const dialog = ui.dialog;
		backdrop.classList.add(CHOOSER_BACKDROP_CLASS_MARKER);
		dialog.classList.add("juneau-config-dialog");
		const title = dialog.querySelector(".juneau-view-dialog-title");
		title.id = dialogIdPrefix + "title";
		title.classList.add("juneau-config-title");
		dialog.setAttribute("aria-labelledby", title.id);
		ui.confirmBtn.classList.add("juneau-config-apply");
		ui.cancelBtn.classList.add("juneau-config-cancel");
		ctx._configResetBtn = resetBtn;

		body.appendChild(buildSavedFiltersBar(table, ctx, dialogIdPrefix));

		const tabs = document.createElement("div");
		tabs.className = "juneau-view-ribbon-group juneau-view-dialog-sections juneau-config-tabs";
		tabs.dataset.juneauStripMode = "tab";
		tabs.setAttribute("role", "tablist");
		tabs.setAttribute("aria-label", t("juneau.config.viewSettingsSections", "View Settings sections"));
		ctx._configTabButtons = {};
		ctx._configTabBodies = {};
		ctx._configVisibleTabs.forEach(function (t) {
			const btn = document.createElement("button");
			btn.type = "button";
			btn.id = tabIds[t].tab;
			btn.className = "juneau-view-ribbon-btn juneau-config-tab";
			btn.setAttribute("role", "tab");
			btn.setAttribute("aria-controls", tabIds[t].panel);
			btn.setAttribute("aria-selected", "false");
			btn.tabIndex = -1;
			btn.dataset.tab = t;
			paintUserText(btn, configTabLabels()[t]);
			btn.addEventListener("click", function () { selectConfigTab(ctx, t); btn.focus(); });
			ctx._configTabButtons[t] = btn;
			tabs.appendChild(btn);
		});
		// Left/Right/Home/End roving-tabindex keyboard nav (WAI-ARIA APG tabs pattern), reusing the same
		// pure target-index function the detail-view ribbon strip's own tab keydown handler uses.  The
		// wraparound/indexing math runs over the VISIBLE tabs only, so a restricted dialog never lands on, or
		// wraps through, a tab it never built.
		tabs.addEventListener("keydown", function (e) {
			if (!NS.init || typeof NS.init.detailTabTargetIndex !== "function") return;
			const current = ctx._configVisibleTabs.indexOf(ctx._configActiveTab);
			const target = NS.init.detailTabTargetIndex(e.key, current, ctx._configVisibleTabs.length);
			if (target < 0) return;
			e.preventDefault?.();
			const name = ctx._configVisibleTabs[target];
			selectConfigTab(ctx, name);
			ctx._configTabButtons[name]?.focus();
		});
		body.appendChild(tabs);

		const bodies = document.createElement("div");
		bodies.className = "juneau-config-bodies";
		body.appendChild(bodies);

		const panel = function (t) {
			const el = document.createElement("div");
			el.className = "juneau-config-body juneau-config-body-" + t;
			el.id = tabIds[t].panel;
			el.setAttribute("role", "tabpanel");
			el.setAttribute("aria-labelledby", tabIds[t].tab);
			el.hidden = true;
			ctx._configTabBodies[t] = el;
			bodies.appendChild(el);
			return el;
		};
		const visibleTabs = ctx._configVisibleTabs;
		if (visibleTabs.includes("view")) {
			panel("view").appendChild(buildViewTabPanes(ctx, seq));
		}
		if (visibleTabs.includes("search")) {
			// Search tab — membership only; operator editing lives in the header popup.
			const searchList = document.createElement("div");
			searchList.className = "juneau-config-member-list juneau-config-search-list";
			ctx._configSearchListEl = searchList;
			panel("search").appendChild(searchList);
		}
		if (visibleTabs.includes("sort")) {
			// Sort tab — an ordered, directional priority list.
			const sortList = document.createElement("div");
			sortList.className = "juneau-config-member-list juneau-config-sort-list";
			ctx._configSortListEl = sortList;
			panel("sort").appendChild(sortList);
		}
		if (visibleTabs.includes("options")) {
			panel("options");
		}

		const status = document.createElement("div");
		status.className = "juneau-config-status";
		status.setAttribute("role", "status");
		status.setAttribute("aria-live", "polite");
		status.hidden = true;
		ctx._configStatusEl = status;
		body.appendChild(status);

		ui.confirmBtn.addEventListener("click", function () {
			// Apply closes the dialog once the view is applied; a failure stays open with its error showing.
			if (applyDraft(table, ctx)?.ok) closeChooserDialog(ctx);
		});
		const dismiss = function () {
			if (!confirmDiscard(ctx)) return;
			closeChooserDialog(ctx);
		};
		ui.cancelBtn.addEventListener("click", dismiss);
		ui.dismissBtn.addEventListener("click", dismiss);
		backdrop.addEventListener("click", function (e) {
			if (e.target === backdrop) dismiss();
		});

		ctx._configBackdrop = backdrop;
		renderConfigTabBodies(ctx);
		selectConfigTab(ctx, ctx._configVisibleTabs[0]);
		refreshChooserDirty(ctx);
		refreshSavedBarState(ctx);
		if (ctx._configResetNotice) {
			showChooserStatus(ctx, t("juneau.config.settingsReset", "Saved view settings were reset because the table changed."), false);
			ctx._configResetNotice = false;
		}
		// A page-level dialog layer (not the table's own action-dialog stack, which a rebuild on Apply tears down):
		// Escape pops it like any top layer, and focus returns to the opener.
		const opener = typeof document !== "undefined" ? document.activeElement : null;
		document.body.appendChild(backdrop);
		NS.init.pushLayer(backdrop, {
			kind: "dialog", trapFocus: true, lightDismiss: false, detachOnPop: true, returnFocusTo: opener,
			onDismiss: function () {
				if (ctx._configBackdrop !== backdrop) return;
				clearChooserRefs(ctx);
				notifyChooserClosed(ctx);
			}
		});
		ctx._configTabButtons[ctx._configActiveTab]?.focus?.();
		NS.persistence.list(table).then(function (listing) {
			const removed = typeof NS.persistence.takeSweepNotice === "function" ? NS.persistence.takeSweepNotice(table) : 0;
			if (removed && ctx._configNoticeEl && ctx._configNoticeText) {
				paintUserText(ctx._configNoticeText, filterMessage("filtersRemoved", removed));
				ctx._configNoticeEl.hidden = false;
			}
			return refreshSavedFilters(ctx, listing);
		}, function () {
			return refreshSavedFilters(ctx, { views: [] });
		});

	}

	/** Polling holds while the dialog is open; tell the status control it may resume. */
	function notifyChooserClosed(ctx) {
		if (typeof ctx._onPollPausedChange === "function") ctx._onPollPausedChange();
	}

	/**
	 * The saved-filters bar under the header, one row: picker, Save, Save as..., Rename, Delete, Reset to preset (only
	 * for an overridden preset) and the "Unsaved changes" note.  Save as and Rename swap the row for one labelled name
	 * field (in the bar, never a second dialog layer).  Errors show in one alert line the name field points at.
	 */
	function buildSavedFiltersBar(table, ctx, idPrefix) {
		const bar = document.createElement("div");
		bar.className = "juneau-config-filters-bar";
		bar.dataset.naming = "false";
		ctx._configSavedBar = bar;

		const sel = document.createElement("select");
		sel.className = "juneau-config-filter-select";
		sel.setAttribute("aria-label", t("juneau.config.savedFilter", "Saved filter"));
		ctx._configSelectEl = sel;
		sel.addEventListener("change", function () {
			if (!confirmDiscard(ctx)) { repaintSavedFilters(ctx); return; }
			closeNameField(ctx);
			chooseFilter(table, ctx, sel.value);
		});
		bar.appendChild(sel);

		const mkBtn = function (cls, label, onClick) {
			const b = document.createElement("button");
			b.type = "button";
			b.className = cls;
			paintUserText(b, label);
			b.addEventListener("click", onClick);
			bar.appendChild(b);
			return b;
		};
		ctx._configSaveBtn = mkBtn("jc-btn juneau-config-save", t("juneau.config.save", "Save"), function () { saveActiveFilter(table, ctx); });
		ctx._configSaveAsBtn = mkBtn("jc-btn juneau-config-saveas", t("juneau.config.saveAs", "Save as…"), function () { openNameField(ctx, "saveas"); });
		ctx._configRenameBtn = mkBtn("jc-btn juneau-config-rename", t("juneau.config.rename", "Rename"), function () {
			const p = activePointer(ctx);
			if (p !== DEFAULT_ENTRY && !p.startsWith(PRESET_PREFIX)) {
				openNameField(ctx, "rename");
			}
		});
		ctx._configDeleteBtn = mkBtn("jc-btn jc-btn-danger juneau-config-delete", t("juneau.config.delete", "Delete"), function () { deleteActiveFilter(table, ctx); });
		ctx._configResetPresetBtn = mkBtn("jc-btn juneau-config-reset-preset", t("juneau.config.resetToPreset", "Reset to preset"), function () { resetActivePreset(table, ctx); });
		ctx._configResetPresetBtn.hidden = true;

		const dirty = document.createElement("span");
		dirty.className = "juneau-config-dirty";
		dirty.hidden = true;
		ctx._configDirtyEl = dirty;
		bar.appendChild(dirty);

		const field = document.createElement("div");
		field.className = "juneau-config-name-field";
		field.hidden = true;
		const nameLabel = document.createElement("label");
		nameLabel.className = "juneau-config-name-label";
		nameLabel.htmlFor = idPrefix + "name";
		paintUserText(nameLabel, t("juneau.config.filterName", "Filter name"));
		const input = document.createElement("input");
		input.type = "text";
		input.className = "juneau-config-name-input";
		input.id = idPrefix + "name";
		input.maxLength = MAX_NAME_LEN;
		input.placeholder = t("juneau.config.filterName", "Filter name");
		input.setAttribute("aria-describedby", idPrefix + "filters-error");
		const ok = document.createElement("button");
		ok.type = "button";
		ok.className = "jc-btn jc-btn-primary juneau-config-name-ok";
		paintUserText(ok, t("juneau.config.save", "Save"));
		const cancel = document.createElement("button");
		cancel.type = "button";
		cancel.className = "jc-btn juneau-config-name-cancel";
		paintUserText(cancel, t("juneau.config.cancel", "Cancel"));
		const refuse = function (message) {
			showFilterError(ctx, message);
			input.focus?.();
		};
		const submit = function () {
			const name = String(input.value || "").trim();
			const basic = validateNameBasic(name);
			if (!basic.ok) { refuse(basic.message); return; }
			if (ctx._configNameMode === "rename") {
				const oldName = activePointer(ctx);
				if (name === oldName) { closeNameField(ctx); return; }
				if (listingNames(ctx._configListing).includes(name)) { refuse(t("juneau.config.nameExists", "A filter with that name exists; choose another name.")); return; }
				renameSavedView(table, ctx, oldName, name).then(function (renamed) {
					if (renamed) {
						closeNameField(ctx);
					} else {
						input.focus?.();
					}
				});
				return;
			}
			saveFilter(table, ctx, name, null).then(function () { closeNameField(ctx); }, function () {
				input.focus?.(); /* saveFilter already showed the error; the field stays open so the name can be fixed */
			});
		};
		ok.addEventListener("click", submit);
		cancel.addEventListener("click", function () { closeNameField(ctx); });
		input.addEventListener("keydown", function (e) {
			if (e?.key === "Enter") { e.preventDefault?.(); submit(); }
			else if (e?.key === "Escape") { e.preventDefault?.(); e.stopPropagation?.(); closeNameField(ctx); }
		});
		field.appendChild(nameLabel);
		field.appendChild(input);
		field.appendChild(ok);
		field.appendChild(cancel);
		ctx._configNameField = field;
		ctx._configNameInput = input;
		ctx._configNameOk = ok;
		bar.appendChild(field);

		const err = document.createElement("div");
		err.className = "juneau-config-filters-error";
		err.id = idPrefix + "filters-error";
		err.setAttribute("role", "alert");
		err.hidden = true;
		ctx._configErrorEl = err;
		bar.appendChild(err);

		const notice = document.createElement("div");
		notice.className = "juneau-config-filters-notice";
		notice.setAttribute("role", "status");
		notice.hidden = true;
		const noticeText = document.createElement("span");
		const dismiss = document.createElement("button");
		dismiss.type = "button";
		dismiss.className = "jc-btn juneau-config-filters-notice-dismiss";
		dismiss.setAttribute("aria-label", t("juneau.config.dismissNotice", "Dismiss notice"));
		paintUserText(dismiss, t("juneau.config.dismiss", "Dismiss"));
		dismiss.addEventListener("click", function () { notice.hidden = true; ctx._configSelectEl?.focus?.(); });
		notice.appendChild(noticeText);
		notice.appendChild(dismiss);
		ctx._configNoticeEl = notice;
		ctx._configNoticeText = noticeText;
		bar.appendChild(notice);
		return bar;
	}

	/** Resolves the toolbar host the chooser button mounts into, or `null` when there is nowhere to mount it. */
	function resolveChooserHost(table, toolbarRow) {
		if (toolbarRow)
			return toolbarRow.querySelector(".juneau-view-toolbar-right") || toolbarRow;
		const wrapper = table?.parentNode;
		if (!wrapper) return null;
		return wrapper.querySelector(".juneau-view-toolbar-right") || wrapper;
	}

	/**
	 * Replaces `btn`'s text content with the parsed `<svg>` markup, falling back to (leaving) the text label when
	 * `markup` is absent/unparseable - mirrors the "unregistered icon -> render title as text" convention.
	 */
	function paintChooserIcon(btn, markup) {
		if (markup == null || typeof DOMParser !== "function") return;
		try {
			const doc = new DOMParser().parseFromString(markup, "image/svg+xml");
			const svg = doc.documentElement;
			if (svg?.tagName?.toLowerCase() === "svg") {
				btn.textContent = "";
				btn.appendChild(document.importNode ? document.importNode(svg, true) : svg);
			}
		} catch (e) { /* text fallback already applied */ } // NOSONAR javascript:S2486 -- best-effort; text label already painted
	}

	function stampChromeTip(el, text) {
		const t = text == null ? "" : String(text);
		if (t !== "") {
			el.setAttribute("data-jc-tip", t); // NOSONAR javascript:S7761 -- el may be a minimal stub without dataset; the attribute name is pinned by CSS selectors
			el.setAttribute("aria-label", t);
		} else if (typeof el.removeAttribute === "function") {
			el.removeAttribute("data-jc-tip"); // NOSONAR javascript:S7761 -- el may be a minimal stub without dataset; the attribute name is pinned by CSS selectors
		}
		if (typeof el.removeAttribute === "function") el.removeAttribute("title");
		el.title = "";
	}

	/**
	 * Builds the Columns button (not attached) that opens the chooser.  Shared by the toolbar auto-mount and the
	 * ribbon's {@code columnSettings} item so the markup is defined once.  {@code iconName} defaults to the gear.
	 */
	function buildChooserButton(table, ctx, iconName) {
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-ribbon-btn juneau-config-chooser-btn";
		stampChromeTip(btn, t("juneau.config.columns", "Columns"));
		paintUserText(btn, t("juneau.config.columns", "Columns"));
		const markup = typeof NS.icons?.resolveIcon === "function" ? NS.icons.resolveIcon(iconName || "settings") : null;
		paintChooserIcon(btn, markup);
		btn.addEventListener("click", function () { openChooser(table, ctx); });
		return btn;
	}

	/**
	 * Wires the Columns affordance onto the table toolbar when {@code columnConfig} is present.  Called from
	 * {@code constructTable} on first init AND every Apply rebuild.
	 */
	function mountChooser(table, ctx, toolbarRow) {
		if (!ctx?.viewDef?.columnConfig) return;
		const host = resolveChooserHost(table, toolbarRow);
		if (!host) return;
		if (host.querySelector?.(".juneau-config-chooser-btn")) return;

		const views = buildSavedFiltersDropdown(table, ctx);
		if (views) host.appendChild(views);
		host.appendChild(buildChooserButton(table, ctx));

		NS.config.seedChooserDraft(table, ctx);
	}

	NS.config.sanitizeColumnTitlesForDataTables = sanitizeColumnTitlesForDataTables;
	NS.config.paintHeaderTitles = paintHeaderTitles;
	NS.config.paintUserText = paintUserText;
	NS.config.paintUserInput = paintUserInput;
	NS.config.canHideColumn = canHideColumn;
	NS.config.moveColumn = moveColumn;
	NS.config.selectedColumnKeys = selectedColumnKeys;
	NS.config.reorderSelectedColumn = reorderSelectedColumn;
	NS.config.columnDetailText = columnDetailText;
	NS.config.addColumnToView = addColumnToView;
	NS.config.renameSavedView = renameSavedView;
	NS.config.defaultDraftFromCatalog = defaultDraftFromCatalog;
	NS.config.seedChooserDraft = seedChooserDraft;
	NS.config.mountChooser = mountChooser;
	NS.config.buildChooserButton = buildChooserButton;
	NS.config.buildSavedFiltersDropdown = buildSavedFiltersDropdown;
	NS.config.ribbonFiltersModel = ribbonFiltersModel;
	NS.config.refreshSavedFilters = refreshSavedFilters;
	NS.config.chooseFilter = chooseFilter;
	NS.config.saveFilter = saveFilter;
	NS.config.saveActiveFilter = saveActiveFilter;
	NS.config.deleteActiveFilter = deleteActiveFilter;
	NS.config.resetActivePreset = resetActivePreset;
	NS.config.filterEdited = filterEdited;
	NS.config.openChooser = openChooser;
	NS.config.closeChooserDialog = closeChooserDialog;
	NS.config.applyDraft = applyDraft;
	NS.config.CHOOSER_BACKDROP_CLASS = CHOOSER_BACKDROP_CLASS;
	// Four-tab View Settings pure layer + page-state bridge.
	NS.config.CONFIG_TABS = CONFIG_TABS;
	NS.config.searchCapableColumns = searchCapableColumns;
	NS.config.sortCapableColumns = sortCapableColumns;
	NS.config.defaultSearchMembership = defaultSearchMembership;
	NS.config.applySearchMembershipToColumns = applySearchMembershipToColumns;
	NS.config.resolveLastAppliedViewSettings = resolveLastAppliedViewSettings;
	NS.config.defaultSortOrder = defaultSortOrder;
	NS.config.intersectSortOrder = intersectSortOrder;
	NS.config.moveSortEntry = moveSortEntry;
	NS.config.visibleConfigTabs = visibleConfigTabs;
	NS.config.CONFIG_TAB_PUBLIC_KEYS = CONFIG_TAB_PUBLIC_KEYS;
	NS.config.defaultOptions = defaultOptions;
	NS.config.normalizeOptions = normalizeOptions;
	NS.config.snapshotDraft = snapshotDraft;
	NS.config.normalizeWidths = normalizeWidths;
	NS.config.normalizeFrozen = normalizeFrozen;
	NS.config.intersectMembership = intersectMembership;
	NS.config.draftFromViewSettings = draftFromViewSettings;
	NS.config.viewSettingsFromDraft = viewSettingsFromDraft;
	NS.config.readViewSettings = readViewSettings;
	NS.config.writeViewSettings = writeViewSettings;
	NS.config.resolveShareableOpenState = resolveShareableOpenState;
	NS.config.copyShareLink = copyShareLink;
	NS.config.selectConfigTab = selectConfigTab;
	NS.config.resetDraftToDefaults = resetDraftToDefaults;
	NS.config.resetToDefaultsAndApply = resetToDefaultsAndApply;
	// Tables built before this file registered (a shell-first page) are rebuilt now that the chooser exists.
	if (typeof NS.init?.flushLateConfigRebuilds === "function") NS.init.flushLateConfigRebuilds();
})();
