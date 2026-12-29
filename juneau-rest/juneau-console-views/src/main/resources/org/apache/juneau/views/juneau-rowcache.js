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
 * juneau-rowcache.js - the browser-side row cache behind a table in "cached" data mode.
 *
 * A cached table is a server-mode table plus a local copy of its rows.  This module owns three things:
 *   - createEngine():     the in-memory query engine.  It answers a DataTables server-side request (column searches,
 *                         global search, multi-column sort, paging) from the local rows, with the same semantics as the
 *                         Java InMemoryBeanQuerySession, and returns null for any request it cannot answer exactly so
 *                         the caller can ask the server instead.
 *   - createStore():      the IndexedDB persistence of a loaded snapshot (database "juneau-rows"), keyed by the
 *                         server-issued scope so one user's copy is never read as another's.
 *   - createController(): the head / snapshot / since protocol, the freshness rules, live-row application, the
 *                         per-request server fallback and the status chip model.
 *
 * Depends on juneau-search.js (the shared column-search expression engine and global-search plan).
 */
(function (root) {
	"use strict";

	const NS = (root.JuneauViews = root.JuneauViews || {});

	const SCHEMA_VERSION = 1;
	const DB_NAME = "juneau-rows";
	const KEY_PREFIX = "rows|";

	function search() {
		const s = NS.search;
		if (s == null || typeof s.compile !== "function" || typeof s.globalSearchPlan !== "function")
			throw new Error("juneau-rowcache.js requires juneau-search.js to be loaded first");
		return s;
	}

	/** The signed-in viewer's identity (page fact `facts.viewer.id`) that the `$me` filter token resolves to, or null. */
	function viewerId() {
		let id = null;
		try { id = root.JuneauConsole?.contract?.()?.facts?.viewer?.id; } catch (e) { id = null; } // NOSONAR javascript:S2486 -- no console page means no viewer
		return id == null || String(id).trim() === "" ? null : String(id);
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Query engine.
	// -----------------------------------------------------------------------------------------------------------------

	// Mirror of java.lang.String.compareToIgnoreCase: per UTF-16 unit, upper-case then lower-case, then length.
	function foldUnit(code, up) {
		const s = String.fromCharCode(code);
		const r = up ? s.toUpperCase() : s.toLowerCase();
		return r.length === 1 ? r.charCodeAt(0) : code;
	}

	function compareIgnoreCase(a, b) {
		const n = Math.min(a.length, b.length);
		for (let i = 0; i < n; i++) {
			const c1 = a.charCodeAt(i);
			const c2 = b.charCodeAt(i);
			if (c1 === c2)
				continue;
			const u1 = foldUnit(c1, true);
			const u2 = foldUnit(c2, true);
			if (u1 === u2)
				continue;
			const l1 = foldUnit(u1, false);
			const l2 = foldUnit(u2, false);
			if (l1 !== l2)
				return l1 - l2;
		}
		return a.length - b.length;
	}

	// Mirror of InMemoryMatch.compareCells (ascending; nulls last).
	function compareCells(a, b, type) {
		const aNull = a == null;
		const bNull = b == null;
		if (aNull && bNull)
			return 0;
		if (aNull)
			return 1;
		if (bNull)
			return -1;
		const v = search().values;
		if (type === "numeric") {
			const x = v.decimalVal(a);
			const y = v.decimalVal(b);
			if (x != null && y != null)
				return x < y ? -1 : (x > y ? 1 : 0);
			if (x != null || y != null)
				return x != null ? -1 : 1;
		} else if (type === "timestamp") {
			const x = v.millisVal(a);
			const y = v.millisVal(b);
			if (x != null && y != null)
				return x < y ? -1 : (x > y ? 1 : 0);
			if (x != null || y != null)
				return x != null ? -1 : 1;
		} else if (type === "version") {
			const sa = String(a);
			const sb = String(b);
			const c = v.cmpVersion(sa, sb);
			if (c != null)
				return c;
			const xa = v.cmpVersion(sa, sa) != null;
			const xb = v.cmpVersion(sb, sb) != null;
			if (xa || xb)
				return xa ? -1 : 1;
		}
		return compareIgnoreCase(String(a), String(b));
	}

	function cellOf(row, key) {
		if (row == null)
			return null;
		let v = row[key];
		if (v === undefined && key.indexOf(".") > 0) {
			v = row;
			for (const part of key.split(".")) {
				if (v == null)
					break;
				v = v[part];
			}
		}
		return v === undefined ? null : v;
	}

	function isBlank(s) {
		return s == null || String(s).trim() === "";
	}

	function hasEntries(o) {
		if (o == null)
			return false;
		return Array.isArray(o) ? o.length > 0 : Object.keys(o).length > 0;
	}

	/**
	 * Creates a query engine.
	 *
	 * @param columns The searchable and sortable columns, `[{key, type}]` with `type` a search-type wire token.
	 * @param rowIdField The row-id field name; it is the final sort key so ties order deterministically.
	 */
	function createEngine(columns, rowIdField) {
		const types = {};
		for (const c of columns || [])
			types[c.key] = search().SearchType ? search().SearchType.fromWire(c.type) : (c.type || null);
		const rowMap = new Map();
		let cached = null;

		function all() {
			if (cached == null)
				cached = Array.from(rowMap.values());
			return cached;
		}

		function keyOf(row) {
			const k = cellOf(row, rowIdField);
			return k == null ? null : String(k);
		}

		const engine = {
			load: function (rows) {
				rowMap.clear();
				cached = null;
				for (const r of rows || []) {
					const k = keyOf(r);
					if (k != null)
						rowMap.set(k, r);
				}
			},
			/** Adds the row, or merges it into the row already held for the key so a field the frame omits keeps its value. */
			upsert: function (key, row) {
				const k = String(key);
				const prev = rowMap.get(k);
				rowMap.set(k, prev && typeof prev === "object" && row && typeof row === "object" ? Object.assign({}, prev, row) : row);
				cached = null;
			},
			remove: function (key) {
				const had = rowMap["delete"](String(key));
				if (had)
					cached = null;
				return had;
			},
			has: function (key) { return rowMap.has(String(key)); },
			get: function (key) { return rowMap.get(String(key)); },
			clear: function () { rowMap.clear(); cached = null; },
			size: function () { return rowMap.size; },
			rows: function () { return all(); },
			/** The first `length` rows from `start`, unfiltered and unsorted. */
			page: function (start, length) {
				const a = all();
				return length < 0 ? a.slice(start) : a.slice(start, start + length);
			},
			/**
			 * Answers a DataTables server-side request, or returns null when this engine cannot answer it exactly
			 * (an unknown column type, a column expression that is invalid or still being typed, an unplanned
			 * global search, a sort column outside the model).
			 */
			query: function (d, nowMs) {
				const S = search();
				const cols = (d && d.columns) || [];
				let list = all();

				const preds = [];
				for (const c of cols) {
					const raw = c && c.search ? c.search.value : null;
					if (isBlank(raw))
						continue;
					if (typeof c.data !== "string")
						return null;
					const type = types[c.data];
					if (type == null)
						return null;
					const comp = S.compile(String(raw), type, { column: c.data, viewer: viewerId() });
					if (comp.empty)
						continue;
					if (!comp.ok)
						return null;
					preds.push({ key: c.data, comp: comp });
				}

				const term = d && d.search ? d.search.value : null;
				let plan = [];
				if (!isBlank(term)) {
					const searchable = [];
					for (const c of cols) {
						if (c && c.searchable !== false && typeof c.data === "string")
							searchable.push({ key: c.data, type: types[c.data] });
					}
					plan = S.globalSearchPlan(String(term), searchable);
					if (plan == null)
						return null;
				}

				const sorts = [];
				const seenSort = {};
				for (const o of (d && d.order) || []) {
					if (o == null)
						return null;
					if (typeof o.dir === "string" && o.dir.trim() === "")
						continue;
					const col = cols[o.column];
					if (col == null)
						continue;
					if (col.orderable === false)
						continue;
					if (typeof col.data !== "string")
						return null;
					if (seenSort[col.data])
						continue;
					seenSort[col.data] = true;
					sorts.push({ key: col.data, type: types[col.data], desc: String(o.dir).toLowerCase() === "desc" });
				}
				if (sorts.length > 0 && !sorts.some(function (s) { return s.key === rowIdField; }))
					sorts.push({ key: rowIdField, type: types[rowIdField], desc: false });

				if (preds.length > 0 || plan.length > 0) {
					list = list.filter(function (row) {
						for (const p of preds) {
							if (!p.comp.test(cellOf(row, p.key), nowMs))
								return false;
						}
						return plan.length === 0 || S.globalSearchMatches(String(term), plan, function (k) { return cellOf(row, k); }, nowMs);
					});
				}
				const filtered = list.length;

				if (sorts.length > 0) {
					list = list.slice();
					list.sort(function (x, y) {
						for (const s of sorts) {
							const c = compareCells(cellOf(x, s.key), cellOf(y, s.key), s.type);
							if (c !== 0)
								return s.desc ? -c : c;
						}
						return 0;
					});
				}

				const start = Math.max(0, d && d.start != null ? d.start : 0);
				const length = d && d.length != null ? d.length : -1;
				return {
					draw: d ? d.draw : undefined,
					recordsTotal: rowMap.size,
					recordsFiltered: filtered,
					data: length < 0 ? list.slice(start) : list.slice(start, start + length)
				};
			}
		};
		return engine;
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Persistence.
	// -----------------------------------------------------------------------------------------------------------------

	function reqP(r) {
		return new Promise(function (resolve, reject) {
			r.onsuccess = function () { resolve(r.result); };
			r.onerror = function () { reject(r.error); };
		});
	}

	function txDone(tx) {
		return new Promise(function (resolve, reject) {
			tx.oncomplete = function () { resolve(); };
			tx.onerror = function () { reject(tx.error); };
			tx.onabort = function () { reject(tx.error); };
		});
	}

	/** An IndexedDB-backed key/value backend; returns null when IndexedDB is unavailable. */
	function createIdbBackend(idb) {
		if (idb == null || typeof idb.open !== "function")
			return null;
		let dbp = null;
		function db() {
			if (dbp == null) {
				dbp = new Promise(function (resolve, reject) {
					const open = idb.open(DB_NAME, 1);
					open.onupgradeneeded = function () {
						open.result.createObjectStore("kv");
					};
					open.onsuccess = function () { resolve(open.result); };
					open.onerror = function () { reject(open.error); };
				});
			}
			return dbp;
		}
		async function store(mode) {
			const d = await db();
			const tx = d.transaction("kv", mode);
			return { tx: tx, os: tx.objectStore("kv") };
		}
		return {
			get: async function (k) {
				const s = await store("readonly");
				return reqP(s.os.get(k));
			},
			put: async function (k, v) {
				const s = await store("readwrite");
				s.os.put(v, k);
				return txDone(s.tx);
			},
			del: async function (k) {
				const s = await store("readwrite");
				s.os["delete"](k);
				return txDone(s.tx);
			},
			keys: async function (prefix) {
				const s = await store("readonly");
				const all = await reqP(s.os.getAllKeys());
				return all.filter(function (k) { return typeof k === "string" && k.indexOf(prefix) === 0; });
			},
			clear: async function () {
				const s = await store("readwrite");
				s.os.clear();
				return txDone(s.tx);
			}
		};
	}

	/** An in-memory backend with the same shape; used when IndexedDB is unavailable or persistence is off. */
	function createMemoryBackend() {
		const m = new Map();
		return {
			get: async function (k) { return m.get(k); },
			put: async function (k, v) { m.set(k, v); },
			del: async function (k) { m["delete"](k); },
			keys: async function (prefix) { return Array.from(m.keys()).filter(function (k) { return k.indexOf(prefix) === 0; }); },
			clear: async function () { m.clear(); }
		};
	}

	/**
	 * Creates the row store over a backend.  A record is a header plus numbered chunks; the header is written last, so
	 * a record whose load was interrupted has no header and is never read.
	 */
	function createStore(backend, chunkRows) {
		const per = Math.max(1, chunkRows || 2000);
		const store = {
			save: async function (key, meta, rows) {
				await store.remove(key);
				const n = Math.ceil(rows.length / per);
				for (let i = 0; i < n; i++)
					await backend.put(key + "#" + i, { rows: rows.slice(i * per, (i + 1) * per) });
				await backend.put(key, Object.assign({}, meta, { complete: true, chunks: n, rowCount: rows.length }));
			},
			load: async function (key) {
				const meta = await backend.get(key);
				if (meta == null || meta.complete !== true)
					return null;
				const rows = [];
				for (let i = 0; i < meta.chunks; i++) {
					const c = await backend.get(key + "#" + i);
					if (c == null)
						return null;
					for (const r of c.rows)
						rows.push(r);
				}
				return rows.length === meta.rowCount ? { meta: meta, rows: rows } : null;
			},
			remove: async function (key) {
				const keys = await backend.keys(key);
				for (const k of keys) {
					if (k === key || k.indexOf(key + "#") === 0)
						await backend.del(k);
				}
			},
			/** Deletes every record whose scope differs from the given one. */
			removeOtherScopes: async function (scope) {
				const keep = KEY_PREFIX + scope + "|";
				for (const k of await backend.keys(KEY_PREFIX)) {
					if (k.indexOf(keep) !== 0)
						await backend.del(k);
				}
			},
			clearAll: function () { return backend.clear(); }
		};
		return store;
	}

	function defaultBackend(persist) {
		if (persist !== false) {
			try {
				const b = createIdbBackend(root.indexedDB);
				if (b != null)
					return b;
			} catch (e) {
				// Falls through to memory.
			}
		}
		return createMemoryBackend();
	}

	/** Deletes every cached row set this browser holds; used on sign-out. */
	function clearAll() {
		const b = createIdbBackend(root.indexedDB);
		return b == null ? Promise.resolve() : b.clear();
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Protocol helpers.
	// -----------------------------------------------------------------------------------------------------------------

	function fnv(str) {
		let h = 0x811c9dc5;
		for (let i = 0; i < str.length; i++) {
			h ^= str.charCodeAt(i);
			h = Math.imul(h, 0x01000193) >>> 0;
		}
		return h.toString(16).padStart(8, "0");
	}

	async function digest(seed, cryptoObj) {
		try {
			if (cryptoObj && cryptoObj.subtle) {
				const buf = await cryptoObj.subtle.digest("SHA-256", new TextEncoder().encode(seed));
				return Array.from(new Uint8Array(buf)).map(function (b) { return b.toString(16).padStart(2, "0"); }).join("").substring(0, 32);
			}
		} catch (e) {
			// Falls through to the plain hash.
		}
		return (fnv(seed) + fnv(seed + "#") + fnv("#" + seed) + fnv(seed.split("").reverse().join(""))).substring(0, 32);
	}

	class HttpError extends Error {
		constructor(status) {
			super("HTTP " + status);
			this.status = status;
		}
	}

	async function readLines(resp, onLine) {
		function emit(text) {
			const t = text.trim();
			if (t !== "")
				onLine(JSON.parse(t));
		}
		if (resp.body && typeof resp.body.getReader === "function") {
			const reader = resp.body.getReader();
			const dec = new TextDecoder();
			let buf = "";
			for (;;) {
				const r = await reader.read();
				buf += dec.decode(r.value || new Uint8Array(), { stream: !r.done });
				let nl = buf.indexOf("\n");
				while (nl >= 0) {
					emit(buf.substring(0, nl));
					buf = buf.substring(nl + 1);
					nl = buf.indexOf("\n");
				}
				if (r.done)
					break;
			}
			emit(buf);
		} else {
			for (const line of (await resp.text()).split("\n"))
				emit(line);
		}
	}

	/** Derives the cache endpoint base from the data URL (sibling "cache" path) unless overridden. */
	function cacheBase(dataUrl, override) {
		if (override)
			return String(override).replace(/\/+$/, "");
		const q = String(dataUrl).split("?")[0];
		const i = q.lastIndexOf("/");
		return (i < 0 ? "" : q.substring(0, i)) + "/cache";
	}

	// -----------------------------------------------------------------------------------------------------------------
	// Controller.
	// -----------------------------------------------------------------------------------------------------------------

	/**
	 * Creates the controller for one cached table.
	 *
	 * @param cfg `{dataUrl, rowIdField, columns:[{key,type}], cache:{maxRows,maxBytes,ttlMs,loadChunkRows,syncTopic,persist,urlStateKeyed,cacheUrl},
	 *   pollIntervalMs, viewSeed, fetch, now, crypto, backend, locks, warn(code,msg), onChange(status), onData(),
	 *   fallback(d, callback, settings)}`.
	 */
	function createController(cfg) {
		const cache = cfg.cache || {};
		const doFetch = cfg.fetch || function (u, o) { return root.fetch(u, o); };
		const now = cfg.now || function () { return Date.now(); };
		const base = cacheBase(cfg.dataUrl, cache.cacheUrl);
		const engine = createEngine(cfg.columns || [], cfg.rowIdField);
		const store = createStore(cfg.backend || defaultBackend(cache.persist), cache.loadChunkRows);
		const state = { phase: "idle", offline: false, syncing: false, fetchedAt: 0, lastSyncAt: 0, watermark: null, scope: null, epoch: null, since: false, ttlMs: 0, headRows: 0 };
		let startP = null;
		let loadP = Promise.resolve();
		let syncP = null;
		let recordKey = null;
		let serverOnly = false;

		function warn(code, msg) {
			if (typeof cfg.warn === "function")
				cfg.warn(code, msg);
		}

		function changed() {
			if (typeof cfg.onChange === "function")
				cfg.onChange(controller.status());
		}

		function setPhase(p) {
			state.phase = p;
			changed();
		}

		function u(path) {
			if (!cfg.query)
				return base + path;
			return base + path + (path.indexOf("?") >= 0 ? "&" : "?") + cfg.query;
		}

		async function getJson(url) {
			const r = await doFetch(url, { credentials: "same-origin", headers: { Accept: "application/json" } });
			if (!r.ok)
				throw new HttpError(r.status);
			return r.json();
		}

		async function getLines(url, onLine) {
			const r = await doFetch(url, { credentials: "same-origin", headers: { Accept: "application/x-ndjson, application/json" } });
			if (!r.ok)
				throw new HttpError(r.status);
			await readLines(r, onLine);
		}

		function freshEnough(meta, head) {
			const ttl = Math.min(cache.ttlMs > 0 ? cache.ttlMs : Number.MAX_SAFE_INTEGER, head.ttlMs > 0 ? head.ttlMs : Number.MAX_SAFE_INTEGER);
			return meta.schemaVersion === SCHEMA_VERSION && meta.epoch === head.epoch && meta.scope === head.scope
				&& now() - meta.fetchedAt <= ttl;
		}

		async function persist(rows) {
			if (cache.persist === false)
				return;
			try {
				await store.save(recordKey, {
					schemaVersion: SCHEMA_VERSION, scope: state.scope, epoch: state.epoch,
					watermark: state.watermark, fetchedAt: state.fetchedAt, lastSeenAt: now()
				}, rows);
			} catch (e) {
				warn("E-JS-138", "row cache could not be persisted (" + (e && e.name ? e.name : e) + "); using memory only");
			}
		}

		async function loadSnapshot(head) {
			setPhase("loading");
			const rows = [];
			let meta = null;
			let end = null;
			await getLines(u("/snapshot"), function (o) {
				if (o.juneauCache === 1)
					meta = o;
				else if (o.juneauCacheEnd === 1)
					end = o;
				else
					rows.push(o);
			});
			if (meta == null || end == null || end.rows !== rows.length)
				throw new Error("incomplete snapshot");
			if (meta.scope !== head.scope || meta.epoch !== head.epoch)
				throw new HttpError(409);
			engine.load(rows);
			state.watermark = meta.watermark;
			state.fetchedAt = now();
			state.lastSyncAt = state.fetchedAt;
			state.offline = false;
			await persist(rows);
			setPhase("ready");
			if (typeof cfg.onData === "function")
				cfg.onData();
		}

		async function bootstrap() {
			let head;
			try {
				head = await getJson(u("/head"));
			} catch (e) {
				if (e instanceof HttpError && (e.status === 401 || e.status === 403))
					await store.clearAll();
				serverOnly = true;
				setPhase("server");
				return;
			}
			if (head == null || head.schemaVersion !== SCHEMA_VERSION
				|| (cache.maxRows > 0 && head.rows > cache.maxRows)
				|| (cache.maxBytes > 0 && head.estimatedBytes > cache.maxBytes)) {
				if (head != null && head.schemaVersion === SCHEMA_VERSION)
					warn("E-JS-138", "table is larger than the cache limits (" + head.rows + " rows); serving from the server");
				serverOnly = true;
				setPhase("server");
				return;
			}
			state.scope = head.scope;
			state.epoch = head.epoch;
			state.since = head.since === true;
			state.ttlMs = head.ttlMs;
			state.headRows = head.rows;
			const viewKey = await digest(cfg.viewSeed || cfg.dataUrl, cfg.crypto || root.crypto);
			recordKey = KEY_PREFIX + head.scope + "|" + viewKey;

			let decide;
			const decided = new Promise(function (resolve) { decide = resolve; });
			const run = async function () {
				try {
					await store.removeOtherScopes(head.scope);
				} catch (e) {
					// A store failure only costs persistence.
				}
				let rec = null;
				if (cache.persist !== false) {
					try {
						rec = await store.load(recordKey);
					} catch (e) {
						rec = null;
					}
				}
				if (rec != null && freshEnough(rec.meta, head)) {
					engine.load(rec.rows);
					state.watermark = rec.meta.watermark;
					state.fetchedAt = rec.meta.fetchedAt;
					state.lastSyncAt = rec.meta.fetchedAt;
					setPhase("ready");
					if (head.watermark !== state.watermark)
						await controller.sync(true);
					decide();
					return;
				}
				// A cold load streams in the background: requests are answered by the server until it finishes.
				setPhase("loading");
				decide();
				await loadSnapshot(head);
				await controller.sync(true);
			};

			const locks = cfg.locks === undefined ? (root.navigator && root.navigator.locks) : cfg.locks;
			const guarded = locks && typeof locks.request === "function" ? locks.request("juneau-rows|" + recordKey, run) : run();
			loadP = guarded.catch(async function (e) {
				if (e instanceof HttpError && (e.status === 401 || e.status === 403))
					await store.clearAll();
				serverOnly = true;
				engine.clear();
				setPhase("server");
			}).then(function () { decide(); });
			await decided;
		}

		const controller = {
			engine: engine,
			store: store,
			/** Starts the load once; later calls return the same promise. */
			start: function () {
				if (startP == null) {
					state.phase = "starting";
					startP = bootstrap();
				}
				return startP;
			},
			status: function () {
				return {
					phase: state.phase, offline: state.offline, syncing: state.syncing, fetchedAt: state.fetchedAt,
					rows: engine.size(), live: cache.syncTopic != null && cache.syncTopic !== "" && !state.offline && state.phase === "ready"
				};
			},
			isReady: function () { return state.phase === "ready"; },
			/** Resolves when the background snapshot load (if any) has finished or failed. */
			whenLoaded: function () { return startP == null ? Promise.resolve() : startP.then(function () { return loadP; }); },
			/** Answers one request from the server, bypassing the local copy. */
			fallbackOnly: function (d, callback, settings) {
				if (typeof cfg.fallback === "function")
					cfg.fallback(d, callback, settings);
			},
			/**
			 * Catches up from the last watermark.  `force` ignores the poll interval.  A too-old cursor, an epoch
			 * change or a server-side failure reloads the snapshot; a network failure marks the copy offline.
			 */
			sync: function (force) {
				if (syncP != null)
					return syncP;
				if (state.phase !== "ready" || !state.since)
					return Promise.resolve();
				syncP = (async function () {
					state.syncing = true;
					changed();
					try {
						const ops = [];
						let meta = null;
						let end = null;
						await getLines(u("/since?watermark=" + encodeURIComponent(state.watermark)), function (o) {
							if (o.juneauCache === 1)
								meta = o;
							else if (o.juneauCacheEnd === 1)
								end = o;
							else
								ops.push(o);
						});
						if (meta == null || end == null)
							throw new Error("incomplete since response");
						if (meta.tooOld === true || meta.epoch !== state.epoch || meta.scope !== state.scope) {
							const head = await getJson(u("/head"));
							state.scope = head.scope;
							state.epoch = head.epoch;
							await loadSnapshot(head);
							return;
						}
						controller.applyOps(ops.map(function (o) { return { remove: o.op === "remove", key: o.key, row: o.row }; }), false);
						state.watermark = meta.watermark;
						state.lastSyncAt = now();
						state.fetchedAt = state.lastSyncAt;
						state.offline = false;
						if (ops.length > 0 && typeof cfg.onData === "function")
							cfg.onData();
					} catch (e) {
						if (e instanceof HttpError && (e.status === 401 || e.status === 403)) {
							await store.clearAll();
							engine.clear();
							serverOnly = true;
							setPhase("server");
						} else if (e instanceof HttpError || (e && e.message === "incomplete since response")) {
							try {
								await loadSnapshot(await getJson(u("/head")));
							} catch (e2) {
								state.offline = true;
							}
						} else {
							state.offline = true;
						}
					} finally {
						state.syncing = false;
						syncP = null;
						changed();
					}
				})();
				return syncP;
			},
			/**
			 * Applies ordered row changes `{remove, key, row}` to the local copy.  Live frames and `since` ops both come
			 * through here; both are idempotent, which is why a live frame is not re-persisted.
			 *
			 * @return The number of rows changed.
			 */
			applyOps: function (ops, notify) {
				let n = 0;
				for (const o of ops) {
					if (o.remove) {
						if (engine.remove(o.key))
							n++;
					} else if (o.row != null) {
						engine.upsert(o.key != null ? o.key : cellOf(o.row, cfg.rowIdField), o.row);
						n++;
					}
				}
				if (n > 0 && notify !== false)
					changed();
				return n;
			},
			/** Drops the local copy and loads again from the server. */
			refresh: async function () {
				if (recordKey != null)
					await store.remove(recordKey);
				engine.clear();
				startP = null;
				syncP = null;
				serverOnly = false;
				await controller.start();
				await controller.whenLoaded();
				if (typeof cfg.onData === "function")
					cfg.onData();
			},
			/**
			 * The DataTables `ajax` function.  Serves from the local copy when it can answer exactly, otherwise asks the
			 * server for that one request.
			 */
			ajax: function (d, callback, settings) {
				function fallback() {
					if (typeof cfg.fallback === "function")
						cfg.fallback(d, callback, settings);
				}
				controller.start().then(async function () {
					if (serverOnly || state.phase !== "ready")
						return fallback();
					const j = d && d.juneau;
					if (j && (hasEntries(j.aggregates) || hasEntries(j.groups)))
						return fallback();
					if (cfg.pollIntervalMs > 0 && now() - state.lastSyncAt >= cfg.pollIntervalMs)
						await controller.sync(false);
					if (state.phase !== "ready")
						return fallback();
					const r = engine.query(d, now());
					return r == null ? fallback() : callback(r);
				}, fallback);
			}
		};
		return controller;
	}

	/** Builds the table-chrome status chip.  Text comes from the labels the page supplies. */
	function mountChip(container, controller, labels, doc) {
		const d = doc || root.document;
		const chip = d.createElement("span");
		chip.className = "juneau-rowcache-chip";
		chip.setAttribute("role", "status");
		const text = d.createElement("span");
		const tick = d.createElement("span");
		tick.setAttribute("aria-hidden", "true");
		chip.appendChild(text);
		chip.appendChild(tick);
		container.appendChild(chip);

		function render(s) {
			let key = "cached";
			if (s.phase === "loading" || s.syncing)
				key = "syncing";
			else if (s.offline)
				key = "offline";
			else if (s.live)
				key = "live";
			chip.setAttribute("data-state", key);
			const mins = s.fetchedAt > 0 ? Math.max(0, Math.floor((Date.now() - s.fetchedAt) / 60000)) : 0;
			text.textContent = typeof labels[key] === "function" ? labels[key](mins) : String(labels[key] == null ? "" : labels[key]);
			tick.textContent = "";
		}
		render(controller.status());
		return { element: chip, render: render };
	}

	NS.rowCache = {
		createEngine: createEngine,
		createStore: createStore,
		createController: createController,
		createMemoryBackend: createMemoryBackend,
		createIdbBackend: createIdbBackend,
		mountChip: mountChip,
		cacheBase: cacheBase,
		compareCells: compareCells,
		clearAll: clearAll
	};
})(typeof window !== "undefined" ? window : globalThis);
