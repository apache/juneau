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
 * juneau-views.js - client initializer for the Apache Juneau rich-view toolkit.
 *
 * On DOMContentLoaded it owns init for every table[data-juneau-view] element: it reads the table's id, finds the
 * matching <script type="application/json" id="juneau-view:<id>"> VIEW_META sidecar, JSON.parses it, and - CRUCIAL -
 * performs a FAIL-LOUD contract-version handshake: if the sidecar's `contractVersion` differs from the baked-in
 * JUNEAU_VIEW_CONTRACT_VERSION, it console.errors, renders a visible in-table banner, and REFUSES to init (rather
 * than silently mis-rendering).  Otherwise it builds the DataTables opts (columns[].render from the renderer
 * registry, serverSide/ajax per dataMode, order from defaultOrder field->index resolution, rowClassRules applied in
 * createdRow) and calls $(table).DataTable(opts), then wires the ribbon.
 *
 * The DataTables library itself (jQuery + DataTables JS/CSS) is not copied into Juneau's jars; the console
 * "datatables-glue" toolkit pack loads it from the WebJars before this script.  The distinct `data-juneau-view` marker guarantees no
 * collision with juneau-datatables.js (which only touches data-juneau-datatable).
 *
 * Everything in the "PURE LOGIC LAYER" is DOM/jQuery/DataTables-free (plain data in, plain data out), per the
 * Option-B architecture check; the "DOM/JQUERY BINDING LAYER" is the thin shim that scans, parses, and binds.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const tn = (id, n, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; if (S) { return S.tn(id, n, fb, p); } let s = fb; if (Object(fb) === fb) { s = n === 1 ? fb.one : fb.other; } return subst(s, { count: n, ...p }); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	// Contract-version handshake: MUST equal ViewDef.CONTRACT_VERSION / ViewsMixin.CONTRACT_VERSION (single source
	// of truth on the server).  The initializer fails loud when a sidecar's contractVersion differs.
	const JUNEAU_VIEW_CONTRACT_VERSION = "5";

	// The typed action-result contract version (ActionResult.CONTRACT_VERSION on the server).  This is a SEPARATE,
	// independently-versioned wire contract from VIEW_META - it is deliberately NOT aliased to
	// JUNEAU_VIEW_CONTRACT_VERSION, so the row-action submit result and the view sidecar version independently.  A
	// 2xx action-result whose contractVersion differs is rendered as a visible, non-optimistic UNKNOWN rather than
	// silently mis-read.
	const JUNEAU_ACTION_RESULT_CONTRACT_VERSION = "1";

	/**
	 * The bulk-mutate-actions contract version (BulkMutateDef.CONTRACT_VERSION on the server; part of the
	 * row-selection/bulk-mutation feature's wire contract).
	 * A THIRD, independently-versioned wire contract - deliberately not aliased to either
	 * JUNEAU_VIEW_CONTRACT_VERSION or JUNEAU_ACTION_RESULT_CONTRACT_VERSION, so a bulk-actions-list revision can
	 * never force a VIEW_META (ViewDef) contract bump (R2/design-doc guard). A sidecar whose contractVersion
	 * differs is refused (fail-loud), leaving row selection itself fully functional - only the bulk toolbar is
	 * withheld, per the two-independent-opt-ins separability guarantee.
	 */
	const JUNEAU_BULK_CONTRACT_VERSION = "2";
	/** BulkResult's OWN wire contract - independent of the bulk-def version above (MUST equal BulkResult.CONTRACT_VERSION). */
	const JUNEAU_BULK_RESULT_CONTRACT_VERSION = "1";

	/** Independently-versioned row-detail expand envelope ({@code RowDetailDef.CONTRACT_VERSION}). */
	const JUNEAU_ROW_DETAIL_CONTRACT_VERSION = "1";

	/**
	 * The nested-table shell contract version (NestedSlot contract "2" on the server).  A FOURTH,
	 * independently-versioned wire contract - deliberately NOT aliased to any of the three above, so a
	 * nested-table shell revision can never force a VIEW_META / row-detail / action-result / bulk contract bump.
	 * A nested-table wrapper whose data-juneau-nested-contract differs is refused (fail-loud), leaving the rest of
	 * the detail panel fully functional - only that one nested table is withheld.
	 */
	const JUNEAU_NESTED_CONTRACT_VERSION = "2";

	/**
	 * The maximum table nesting depth - MUST equal NestedSlot.MAX_NESTED_DEPTH on the server.  The page's root table is
	 * depth 1 and a table inside one of its row-detail panels is depth 2; a nested shell that would sit at depth 3
	 * (i.e. inside a depth-2 table's own detail panel) is a visible refusal here, matching the server's validate().
	 * This is the topology, not a configurable ceiling - there is no author-declared depth on the wire.
	 */
	const MAX_NESTED_DEPTH = 2;

	/**
	 * The slot-envelope contract version ({@code ViewSlot.CONTRACT_VERSION} on the server).  Independently
	 * versioned from VIEW_META {@code "5"} so a slot-delivery revision cannot force every sidecar page to
	 * handshake-fail.
	 */
	const JUNEAU_SLOT_CONTRACT_VERSION = "1";

	/** QuickStats handshake, independently {@code "1"} ({@code QuickStats.CONTRACT_VERSION}). */
	const JUNEAU_QUICKSTATS_CONTRACT_VERSION = "1";

	/**
	 * Nested-table DOM attribute names - MUST equal ViewTable's constants of the same names (NESTED_ATTR,
	 * NESTED_META_ATTR, NESTED_CONTRACT_ATTR, NESTED_SCOPE_PARAM_ATTR) on the server.  A nested table is a
	 * DataTables view inside a row-detail section, scoped to its parent row by merging ONE query parameter (named by
	 * NESTED_SCOPE_PARAM_ATTR) that carries the parent row id (stamped at instantiation into NESTED_PARENT_ID_ATTR).
	 * None of this is part of the VIEW_META wire contract.
	 */
	const NESTED_ATTR = "data-juneau-nested";
	const NESTED_META_ATTR = "data-juneau-nested-meta";
	const NESTED_CONTRACT_ATTR = "data-juneau-nested-contract";
	const NESTED_SCOPE_PARAM_ATTR = "data-juneau-nested-scope-param";
	const NESTED_PARENT_ID_ATTR = "data-juneau-parent-id";
	const NESTED_INIT_ATTR = "data-juneau-nested-init";

	/**
	 * The declarative dialog-form contract version (shared-layer-stack feature): ModalDef.CONTRACT_VERSION / FormDef.CONTRACT_VERSION on
	 * the server, both the SAME value as this one.  Fail-loud ONLY when a form is present: a form-bearing modal-open
	 * envelope whose top-level contractVersion or nested form.contractVersion is missing or does not equal this
	 * baked-in value is a visible refusal and the dialog does NOT open.  A confirm-only modal (no form) may be
	 * unversioned and is NEVER refused on a missing version (h5) - the naive inequality test must not run on that path.
	 *
	 * ONE literal is compared against BOTH versions, so all three constants move together or nothing opens.  "2" adds
	 * the optional FormDef.sections shape (a ribbon strip over one visible pane) alongside the flat fields list.
	 */
	const JUNEAU_DIALOG_FORM_CONTRACT_VERSION = "4";

	/**
	 * Row-selection/bulk-mutation feature's DOM attribute names - MUST equal ViewTable's constants of the same names
	 * (SELECT_ATTR, ROW_ID_FIELD_ATTR, SELECT_ALL_ATTR, BULK_ATTR, BULK_SIDECAR_ID_PREFIX) on the server. Selection
	 * and bulk-mutation are two INDEPENDENT opt-ins: a table carries SELECT_ATTR with or without
	 * BULK_ATTR, but never the reverse (ViewTable.of(..., BulkMutateDef) always stamps both, since a
	 * BulkMutateDef is only constructible against a SelectionDef it requires at compile time).  All of this is
	 * pure DOM-attribute signaling - none of it is part of the VIEW_META wire contract (R2 guard; see
	 * SelectionDef/BulkMutateDef's class javadocs on the server).
	 */
	const SELECT_ATTR = "data-juneau-select";
	const ROW_ID_ATTR = "data-juneau-row-id";
	const ROW_ID_FIELD_ATTR = "data-juneau-row-id-field";
	const SELECT_ALL_ATTR = "data-juneau-select-all";
	const BULK_ATTR = "data-juneau-bulk";
	const BULK_SIDECAR_ID_PREFIX = "juneau-view-bulk:";
	const SELECT_SCOPE_ATTR = "data-juneau-select-scope";
	const SELECT_LABEL_FIELD_ATTR = "data-juneau-select-label-field";
	const SELECTABLE_WHEN_SIDECAR_ID_PREFIX = "juneau-view-selectable-when:";
	const SIDECAR_ID_PREFIX = "juneau-view:";

	/**
	 * Optional enclosing-card `<article>` marker.  A view table hosted inside a card qualifies the table's minted
	 * element id (and its sidecars') by the enclosing card, while `data-juneau-view` stays the AUTHOR's ViewDef.id.
	 * This runtime therefore resolves a sidecar within the enclosing card first, so two cards hosting the same
	 * authored view never cross-wire.  There is no Java card emitter; HTML authors who wrap a table this way stamp
	 * the attribute themselves.
	 */
	const CARD_MARKER = "data-juneau-card";

	// The region container marker - MUST equal RegionDef's REGION_ATTR constant (and juneau-regions.js's copy).
	// Used only at the detail-expand enrolment call site below (expandDetailRow); this file is not itself a
	// region-hosting runtime and never registers with the ready()/registerRuntime() barrier.
	const REGION_MARKER = "data-juneau-region";

	// DT1 table-overflow-wrap discipline: the DT1 single-node wrap (the DT2 dogfood path uses the
	// CSS-only overflow box on the flex .dt-layout-cell instead - see juneau-views.css).
	const TABLE_SCROLL_CLASS = "juneau-view-table-scroll";
	// A generic (Juneau-vocabulary) label applied to the scroll region ONLY when it actually overflows.
	const TABLE_SCROLL_LABEL = () => t("juneau.views.tableScrollHorizontal", "Table, horizontally scrollable");
	// Label for a region that scrolls vertically (alone or together with horizontally).
	const TABLE_SCROLL_LABEL_ANY = () => t("juneau.views.tableScrollable", "Table, scrollable");
	// Sticky header: the region attribute the CSS keys on, the author's length check, and the log code for a bad length.
	const STICKY_ATTR = "data-juneau-sticky";
	const STICKY_LENGTH_RE = /^\d+(\.\d+)?(px|em|rem|vh|dvh|svh|lvh|%)$/;
	const STICKY_LENGTH_ERROR = "E-JS-134";
	const STICKY_DEFAULT_HEIGHT_PROP = "--jc-table-max-height";
	// Multi-column sort: the limit when neither the card nor the URL-state module says otherwise, and the log code for a bad limit.
	const DEFAULT_MAX_SORT_KEYS = 8;
	const SORT_LIMIT_ERROR = "E-JS-135";
	const SORT_POS_CLASS = "juneau-view-sort-pos";
	const SORT_HINT = () => t("juneau.views.sortHint", "Shift-click to add a secondary sort.");
	// Per-cell opt-out from the `.juneau-view-table td` clip/ellipsis default (see ViewTable.CELL_WRAP_CLASS).  Used
	// by the named emitters' `class` facets and by any cell whose content is a panel rather than a line of text.
	const CELL_WRAP_CLASS = "juneau-cell-wrap";
	const ASYNC_STATUS_ATTR = "data-juneau-async-status";

	const NS = window.JuneauViews = window.JuneauViews || {};
	NS.CONTRACT_VERSION = JUNEAU_VIEW_CONTRACT_VERSION;
	NS.ACTION_RESULT_CONTRACT_VERSION = JUNEAU_ACTION_RESULT_CONTRACT_VERSION;
	NS.BULK_CONTRACT_VERSION = JUNEAU_BULK_CONTRACT_VERSION;
	NS.ROW_DETAIL_CONTRACT_VERSION = JUNEAU_ROW_DETAIL_CONTRACT_VERSION;
	NS.NESTED_CONTRACT_VERSION = JUNEAU_NESTED_CONTRACT_VERSION;
	NS.SLOT_CONTRACT_VERSION = JUNEAU_SLOT_CONTRACT_VERSION;

	NS.card = {};

	function liftColumn(col) {
		const out = { ...col };
		if (out.data === undefined && out.key !== undefined) out.data = out.key;
		if (out.title === undefined && out.label !== undefined) out.title = out.label;
		delete out.key;
		delete out.label;
		return out;
	}

	function liftDefaultOrder(order) {
		return (order || []).map(function (o) {
			const out = { ...o };
			if (out.data === undefined && out.key !== undefined) out.data = out.key;
			delete out.key;
			return out;
		});
	}

	// Lifts a catalog bulk block: stamps the bulk contract version and renames author 'mode' to wire 'bulkMode'.
	function liftBulk(bulk) {
		const out = { ...bulk, contractVersion: JUNEAU_BULK_CONTRACT_VERSION };
		if (Array.isArray(bulk.actions))
			out.actions = bulk.actions.map(function (a) {
				if (a?.mode === undefined) return a;
				const b = { ...a, bulkMode: a.mode };
				delete b.mode;
				return b;
			});
		return out;
	}

	// View-level catalog keys copied verbatim onto view (defaultOrder is lifted separately).
	const VIEW_KEYS = ["dataUrl", "rowType", "dataMode", "ribbon", "pollIntervalMs", "pausePollingWhileEditing",
		"columnConfig", "cleanAddress", "primary", "copyLink", "savedFiltersInRibbon", "filterPresets", "defaultFilter", "rowActions", "rowClassRules", "urlState", "columnSearchHelpUrl",
		"exportUrl", "exportAsyncAbove", "exportMaxRows", "exportFilename", "stickyHeader", "maxSortKeys", "copyMaxRows", "keyboardGrid",
		"freezeColumns", "columnResize", "responsive", "footer", "group", "cache"];

	/**
	 * Lift a datatables card's author catalog (`card.table`) into the SLOT_META envelope `paintSlotTable` consumes,
	 * stamping every contract version (slot, view, bulk, detail, quickStats).
	 *
	 * @example
	 * NS.card.liftCatalog('releases', {dataUrl: '/rest/releases/data',
	 *   columns: [{key: 'version', label: 'Version'}], selection: {rowIdField: 'version'}});
	 * // -> {contractVersion:'1', layout:'wide', selection:{rowIdField:'version', selectAll:true, scope:'persistent'},
	 * //     view:{contractVersion:'5', id:'releases', dataUrl:'/rest/releases/data',
	 * //           columns:[{data:'version', title:'Version'}]}}
	 *
	 * @param {string} cardId Becomes view.id.
	 * @param {object} catalog card.table.
	 * @returns {object} SLOT_META.
	 * @throws {Error} "datatables card '<cardId>': <reason>" (E-JS-24) on a shape error Java did not catch.
	 */
	NS.card.liftCatalog = function liftCatalog(cardId, catalog) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
		if (!catalog || typeof catalog !== "object" || Array.isArray(catalog))
			throw new Error("datatables card '" + cardId + "': 'table' must be an object");
		if (!Array.isArray(catalog.columns) || catalog.columns.length === 0)
			throw new Error("datatables card '" + cardId + "': 'columns' must be a non-empty array");
		const hasUrl = typeof catalog.dataUrl === "string" && catalog.dataUrl.trim() !== "";
		const hasRows = catalog.rows != null;
		if (hasUrl === hasRows)
			throw new Error("datatables card '" + cardId + "': requires exactly one of 'dataUrl' or 'rows'");

		const view = { contractVersion: JUNEAU_VIEW_CONTRACT_VERSION, id: cardId };
		for (const k of VIEW_KEYS) if (catalog[k] !== undefined) view[k] = catalog[k];
		view.columns = catalog.columns.map(liftColumn);
		if (catalog.defaultOrder !== undefined) view.defaultOrder = liftDefaultOrder(catalog.defaultOrder);

		const envelope = { contractVersion: JUNEAU_SLOT_CONTRACT_VERSION, layout: catalog.layout || "wide", view: view };
		if (hasRows) envelope.rows = catalog.rows;
		if (catalog.rowIdField !== undefined) envelope.rowIdField = catalog.rowIdField;
		if (catalog.selection !== undefined) {
			const s = catalog.selection;
			const sel = {
				rowIdField: s.rowIdField,
				selectAll: s.selectAll !== false,
				scope: s.scope || "persistent"
			};
			if (s.labelField !== undefined) sel.labelField = s.labelField;
			if (s.selectableWhen !== undefined) sel.selectableWhen = s.selectableWhen;
			envelope.selection = sel;
		}
		if (catalog.bulk !== undefined) envelope.bulk = liftBulk(catalog.bulk);
		if (catalog.detail !== undefined) envelope.detail = { ...catalog.detail, contractVersion: JUNEAU_ROW_DETAIL_CONTRACT_VERSION };
		if (catalog.quickStats !== undefined) envelope.quickStats = { ...catalog.quickStats, contractVersion: JUNEAU_QUICKSTATS_CONTRACT_VERSION };
		return envelope;
	};

	const cardTables = new Map();

	NS.card.mountDatatables = function mountDatatables(card, el, ctx) {
		// The view's table takes view.id === card.id, so the body gets a derived id and the host gives up its own
		// (no duplicate DOM ids).
		const body = ctx.document.createElement("div");
		body.id = card.id + "-body";
		body.className = "jc-card-body";
		body.dataset.juneauLayout = "wide";
		el.dataset.juneauCard = "datatables";
		el.removeAttribute("id");
		el.appendChild(body);

		let envelope;
		let failure = null;
		let work;
		if (card.src) {
			work = ctx.fetchJson(card.src).then(function (json) {
				envelope = json;
			}, function (e) {
				if (!ctx.isAbort(e)) failure = "datatables card '" + card.id + "' src '" + card.src + "' failed: '" + (e && e.message) + "'"; // NOSONAR javascript:S6582 - for a falsy e the message would read "undefined" instead of the value itself
				throw e;
			});
		} else {
			work = Promise.resolve().then(function () {
				envelope = NS.card.liftCatalog(card.id, card.table);
			});
		}
		return work.then(function () {
			return paintSlotTable(body, envelope);
		}).then(function (painted) {
			// A slot-built table is not handed back by the paint; take it from the body it was painted into.
			const table = painted || body.querySelector("table[data-juneau-view]");
			cardTables.set(card.id, { el: body, table: table });
			ctx.onDestroy(function () { cardTables.delete(card.id); });
			return table;
		}, function (e) {
			if (ctx.isAbort(e)) throw e;
			// Card-level (E-JS-24/E-JS-25, and paintSlotTable refusals): paint and log here, and mark the rejection so
			// the shell does not repeat it on the page banner.
			const message = failure || (e?.message) || String(e);
			error(message);
			ctx.paintError(body, new Error(message));
			const reported = new Error(message);
			reported.cardReported = true;
			throw reported;
		});
	};

	NS.card.reload = function reload(cardId) {
		const entry = cardTables.get(cardId);
		if (!entry?.table.__juneauCtx) return Promise.resolve();
		entry.table.__juneauCtx.redraw();
		return Promise.resolve();
	};

	NS.card.teardown = function teardown(cardId) {
		const entry = cardTables.get(cardId);
		if (!entry) return;
		NS.regions.teardownRegionsIn(entry.el);
		cardTables.delete(cardId);
	};

	// ==================================================================================================================
	// PURE LOGIC LAYER  (no DOM, no jQuery, no DataTables)
	// ==================================================================================================================

	/**
	 * Shared page-size vocabulary - a client-side default for this pass (not a new
	 * ViewDef wire field).  Consumed by buildOptions' default pageLength below
	 * AND by the unified paging ribbon's page-size menu (buildPageSizeMenu, below).
	 */
	const PAGE_SIZE_OPTIONS = [
		{ value: 25, get label() { return tn("juneau.views.rows", 25, { one: "{count} row", other: "{count} rows" }); } },
		{ value: 100, get label() { return tn("juneau.views.rows", 100, { one: "{count} row", other: "{count} rows" }); } },
		{ value: -1, get label() { return t("juneau.views.allRows", "All rows"); } }
	];

	/** Resolves a column `data` key to its zero-based index in the view (-1 when absent). */
	function columnIndexOf(viewDef, dataKey) {
		const cols = viewDef.columns || [];
		for (const [i, col] of cols.entries())
			if (col.data === dataKey) return i;
		return -1;
	}

	/**
	 * The live DataTables index of `dataKey` in the ACTUAL `opts.columns` array.  Delegates to the
	 * {@code JuneauViews.config.dtIndex} when juneau-config.js is present; otherwise walks the same array
	 * (the no-config-js seam still has to fix the selection-offset off-by-one).  Returns -1 when absent.
	 */
	function liveDtIndex(dataKey, optsColumns) {
		if (typeof NS.config?.dtIndex === "function")
			return NS.config.dtIndex(dataKey, optsColumns);
		if (!optsColumns) return -1;
		for (const [i, c] of optsColumns.entries())
			if (c?.data === dataKey) return i;
		return -1;
	}

	/**
	 * Resolves `defaultOrder` [{data,dir}] to DataTables' positional `order` [[colIndex, dir]] by field name (m2) -
	 * indices are not pinned server-side, so client-side column reorder stays correct.  Unknown fields are skipped.
	 * When `optsColumns` (the ACTUAL DataTables column array) is supplied, indices go through {@link #liveDtIndex}
	 * so a leading selection column cannot off-by-one the ordered field.  A hidden ordered column is still honored,
	 * whether the catalog hid it ({@code defaultVisible:false}) or the user did, because DataTables can order by an
	 * invisible column.  Only when no entry names a known field does the order fall back to the first visible
	 * orderable column, ascending.
	 */
	function resolveOrder(viewDef, optsColumns) {
		const out = [];
		(viewDef.defaultOrder || []).forEach(function (e) {
			const idx = optsColumns ? liveDtIndex(e.data, optsColumns) : columnIndexOf(viewDef, e.data);
			if (idx < 0) return;
			out.push([idx, e.dir]);
		});
		if (out.length === 0 && optsColumns) {
			for (const [i, c] of optsColumns.entries()) {
				if (c?.data == null || c.visible === false || c.orderable === false) continue;
				out.push([i, "asc"]);
				break;
			}
		}
		// A default order, saved filter or preset can name more keys than the table allows; keep the first ones.
		return out.slice(0, viewSortLimit(viewDef));
	}

	/** Loose value equality that also matches boolean true vs "true", 1 vs "1", etc. (JSON type coercion). */
	function valuesEqual(a, b) {
		return a === b || String(a) === String(b);
	}

	/**
	 * Evaluates a view's rowClassRules against one row, returning the list of CSS classes to add.  op grammar:
	 * eq/ne compare row[field] to the rule value; present/absent test whether row[field] is non-null/non-empty.
	 */
	function evaluateRowClassRules(rules, rowData) {
		const out = [];
		(rules || []).forEach(function (r) {
			const v = rowData ? rowData[r.field] : undefined;
			const present = (v != null && v !== "");
			let match = false;
			switch (r.op) {
				case "eq": match = valuesEqual(v, r.value); break;
				case "ne": match = !valuesEqual(v, r.value); break;
				case "present": match = present; break;
				case "absent": match = !present; break;
				default: break;
			}
			if (match) out.push(r["class"]);
		});
		return out;
	}

	/**
	 * The one prefix rule every same-origin / allowlist URL guard applies to the ORIGINAL string, before anything else
	 * (never normalise and accept): true when the first or last character is a space or control character, or any
	 * character is a backslash, a C0 control character or DEL.  A browser strips leading/trailing C0 and space,
	 * deletes tab/CR/LF anywhere and reads a backslash as a slash, so each of those can turn a value that looks like a
	 * same-origin path into "//host".  The text of this function is identical in every file that carries it
	 * (checked by ViewsJs_SameOriginPath_Test) and mirrors SafePathTemplate.isSameOriginPath.  Callers handle the empty string.
	 */
	function hasUnsafeUrlChars(s) {
		return s.codePointAt(0) <= 32 || s.codePointAt(s.length - 1) <= 32 || /[\\\u0000-\u001f\u007f]/.test(s);
	}

	/**
	 * True when `url` contains a `..` path segment.  The ONE dot-dot predicate in this file - the
	 * read path ({@link #isSafeDetailUrl}) and the row-action write path ({@link #buildActionRequest}) MUST agree,
	 * so neither carries its own copy of the regex and the two can never drift apart.
	 */
	function hasDotDotSegment(url) {
		return /(^|\/)\.\.(\/|$)/.test(url == null ? "" : String(url));
	}

	/**
	 * Whether `endpoint` is a same-origin path template: no `://`, no `//` prefix, no scheme colon-before-slash,
	 * and no `..` path segments.  Mirrors {@code RowDetailDef.isSafeDetailEndpoint}.
	 */
	function isSafeDetailUrl(url) {
		if (url == null || String(url).trim() === "") return false;
		const s = String(url);
		if (hasUnsafeUrlChars(s)) return false;
		if (s.includes("://")) {
			return false;
		}
		if (s.startsWith("//")) return false;
		const colon = s.indexOf(":");
		const slash = s.indexOf("/");
		if (colon >= 0 && (slash < 0 || colon < slash)) return false;
		if (hasDotDotSegment(s)) return false;
		return true;
	}

	/**
	 * True when `url` resolves to the page's own origin.  Relative URLs and same-origin absolute URLs
	 * pass; anything that resolves elsewhere (`https://other/..`, `//other/..`, `javascript:`, `data:`) or does not
	 * parse fails.  Used on the CardEnvelope-supplied `detail.endpoint`, which a template may
	 * have interpolated from untrusted data.  Falls back to a scheme/authority-prefix test where `URL` or
	 * `window.location.origin` is unavailable.
	 */
	function isSameOriginUrl(url) {
		if (url == null) return false;
		const s = String(url).trim();
		if (s === "") return false;
		const loc = window.location;
		if (loc?.origin && loc.href && typeof URL === "function") {
			try { return new URL(s, loc.href).origin === loc.origin; }
			catch (e) { return false; } // NOSONAR javascript:S2486 -- an unparseable URL is treated as cross-origin
		}
		return !/^([a-z][a-z0-9+.-]*:|[\\/]{2}|\/\\)/i.test(s);
	}

	/**
	 * Whether a job URL taken from a response body may be used: exactly a same-origin URL, with none of the characters
	 * that trimming or URL parsing would silently change, so the string checked is the string fetched or streamed.
	 */
	function isTrustedJobUrl(u) {
		return typeof u === "string" && u.trim() !== "" && !hasUnsafeUrlChars(u) && isSameOriginUrl(u);
	}

	/**
	 * The history form of a job's stream URL: the same URL with `lastEventId=0`, so a fresh attach replays the job's
	 * whole log instead of only what arrives from now on.  The same transform as juneau-joblog.js's `historyUrl`, which
	 * keeps its own copy because the page-level card has no views dependency.  Where `URL` is unavailable the query is
	 * edited as text: any existing `lastEventId` is dropped, `lastEventId=0` appended and the fragment dropped (an
	 * EventSource never sends one).  Only ever called on a URL {@link #isTrustedJobUrl} accepted.
	 */
	function jobHistoryUrl(streamUrl) {
		const s = String(streamUrl);
		const loc = window.location;
		if (typeof URL === "function" && loc?.href) {
			const u = new URL(s, loc.href);
			u.searchParams.set("lastEventId", "0");
			return /^[a-z][a-z0-9+.-]*:/i.test(s) ? u.href : u.pathname + u.search;
		}
		const hash = s.indexOf("#");
		const head = hash >= 0 ? s.slice(0, hash) : s;
		const q = head.indexOf("?");
		const path = q >= 0 ? head.slice(0, q) : head;
		const params = q >= 0 ? head.slice(q + 1).split("&").filter(function (p) { return p !== "" && p.split("=")[0] !== "lastEventId"; }) : [];
		params.push("lastEventId=0");
		return path + "?" + params.join("&");
	}

	/**
	 * Substitutes `{id}` via encodeURIComponent and re-checks the result is still a same-origin path.
	 * Returns null when the template or the substituted URL is unsafe.
	 */
	function substituteDetailUrl(template, id) {
		if (!isSafeDetailUrl(template) || id == null) return null;
		const encoded = encodeURIComponent(String(id));
		const url = String(template).split("{id}").join(encoded);
		return isSafeDetailUrl(url) ? url : null;
	}

	/** Coalesce key for an in-flight expand GET: row id + expander generation. */
	function detailCoalesceKey(rowId, generation) {
		return String(rowId) + ":" + generation;
	}

	/**
	 * Whether {@code el} sits inside a `[data-juneau-region]` container that is itself inside {@code scopeEl} - the
	 * subtree-exclusion predicate the framework's own click delegates use to keep their hands off author-drawn DOM.
	 *
	 * <p>Scoped to {@code scopeEl} on purpose rather than testing `closest("[data-juneau-region]")` globally: a
	 * region ancestor ABOVE the scope (a detail panel nested inside some outer card-body region, say) does not make
	 * this panel's own chrome author-drawn, and treating it as if it did would silently disable the framework's
	 * ActionRef bar for every panel that happened to be hosted inside a region.
	 */
	// True when `el` is inside (or IS) a region container that lives within `scopeEl` - i.e. the click landed on
	// author-drawn DOM that a populate owns, not on framework-emitted chrome.
	//
	// `closest` includes `el` itself DELIBERATELY.  An earlier form excluded the self-match (`region !== el`), which
	// protected nothing - the framework's own region container is always a bare <div> from RegionTable.of(), never
	// carrying [data-juneau-action] - while opening a bypass: a populate painting
	// `<button data-juneau-action="x" data-juneau-region="y">` would self-match, be treated as NOT in a region, and
	// have its click routed straight into submitRowAction, which is the exact thing the detail-region isolation exists
	// to prevent.
	//
	// The `scopeEl.contains(region)` bound is equally load-bearing in the other direction: a whole view TABLE may
	// itself be hosted inside a region, and in that case the detail panel's own framework-emitted action buttons
	// must keep working.  Scoping the lookup to the panel means an ancestor region above the table never suppresses
	// them - only a region NESTED INSIDE the panel does.
	function isInRegionSubtree(el, scopeEl) {
		if (!el || !scopeEl || typeof el.closest !== "function") return false;
		const region = el.closest("[data-juneau-region]");
		return !!region && scopeEl.contains(region);
	}

	/** Scalar expand-JSON values become strings; objects/arrays/undefined become "". */
	function scalarFieldValue(v) {
		if (v == null) return "";
		const t = typeof v;
		if (t === "string" || t === "number" || t === "boolean") return String(v);
		return "";
	}

	/** Loud-handshake check for the expand GET envelope. */
	function detailContractOk(body, expected) {
		return !!(body && typeof body === "object" && body.contractVersion === (expected || JUNEAU_ROW_DETAIL_CONTRACT_VERSION));
	}

	/** True when a settled GET must be discarded (child gone or generation mismatch). */
	function shouldDropDetailPayload(childShown, expectedGen, actualGen) {
		return !childShown || expectedGen !== actualGen;
	}

	/**
	 * Resolves a row's STABLE selection id from its data, via the `rowIdField` key the host declared in
	 * its {@code SelectionDef} (carried client-side only via the {@code ROW_ID_FIELD_ATTR} DOM attribute - never
	 * VIEW_META).  Deliberately NEVER a DOM/table index: a poll/sort/page tick reshuffles which data occupies
	 * which row index, but this always resolves to the SAME id for the SAME underlying record.  Returns
	 * `undefined` when `rowData`/`rowIdField` is absent, or when the row data has no such key - callers must
	 * treat that as "this row cannot be selected" rather than inventing a fallback identity (e.g. a DOM index).
	 */
	function rowIdOf(rowData, rowIdField) {
		return (rowData && rowIdField) ? rowData[rowIdField] : undefined;
	}

	/**
	 * The persistence rule: given the currently-selected ids and the ids actually present in the
	 * latest draw (sort/page/poll), returns the subset of `selectedIds` that are STILL present - silently
	 * DROPPING any id that has left the current page/result set, so a selection can never be kept "live" for a
	 * row that is no longer on screen (closing the "bulk action hits the wrong target" case).  Pure - no DOM, no
	 * Set/Map identity assumptions on the caller's side (plain arrays in, plain array out); ids are compared as
	 * strings so a numeric id and its string form are never silently treated as different rows.
	 */
	function pruneSelection(selectedIds, currentIds) {
		const present = {};
		(currentIds || []).forEach(function (id) { if (id != null) present[String(id)] = true; });
		const out = [];
		(selectedIds || []).forEach(function (id) { if (id != null && Object.hasOwn(present, String(id))) out.push(id); });
		return out;
	}

	/**
	 * The default CSRF header name - MUST equal {@code LoopbackBoundary.DEFAULT_CSRF_HEADER} ("X-Csrf-Token") so the
	 * runtime and the server boundary agree by default.  A host may override the name per-table (see
	 * resolveCsrfHeaderName in the binding layer); absent an override the runtime sends this one.
	 */
	const DEFAULT_CSRF_HEADER = "X-Csrf-Token";

	/**
	 * The safe (non-state-changing) HTTP methods - mirrors {@code MethodSafety.SAFE_METHODS}.  A row action bound to
	 * one of these would skip Origin/CSRF/JSON at the server boundary (a CSRF-able write), so the runtime refuses to
	 * issue it.  The Java builder ({@code RowAction.Method}) already makes a safe method unexpressible; this is the
	 * client half of that same safe-method refusal, for a hand-edited or stale sidecar.
	 */
	const SAFE_METHODS = { GET: 1, HEAD: 1, OPTIONS: 1, TRACE: 1 };

	/** Whether a method is safe (GET/HEAD/OPTIONS/TRACE) - null/absent is NOT safe (mirrors MethodSafety.isSafe). */
	function isSafeMethod(method) {
		return !!(method && Object.hasOwn(SAFE_METHODS, String(method).toUpperCase()));
	}

	/**
	 * The single, shared fail-closed token test.  Absent (null/undefined), present-but-empty, and
	 * present-but-WHITESPACE all count as blank - matching the actual control, {@code LoopbackBoundary.check}'s
	 * `presented == null || presented.isBlank()` (NOT `SynchronizerToken.matches`'s `isEmpty`, which would let a
	 * whitespace token through to a confusing server 403).  Client refusal here is defense-against-omission; the
	 * landed server-side {@code LoopbackBoundary} is the real security boundary.
	 */
	function isBlankToken(v) {
		return v == null || String(v).trim() === "";
	}

	/**
	 * Substitutes `{property}` tokens in a RowAction's `endpoint` against the row's own already-fetched data
	 * by delegating to the EXACT SAME `interpolateHref` helper {@code Column.href}'s `linked` renderer
	 * uses (juneau-renders.js; also reused by the row-detail field-grid `href` slot).  Same token grammar (any
	 * `{property}`, not a special-cased `{id}`), same per-value `encodeURIComponent` escaping, and the same
	 * "row lacks the field, or its value is null" -> empty-string substitution - never a throw, never a literal
	 * `{property}` left in the URL.  A template with no `{...}` token round-trips byte-identical (`interpolateHref`'s
	 * `replace` is a no-op without a match), which is the backward-compatibility guarantee for every `endpoint`
	 * declared before this substitution existed.  A `null`/`undefined` endpoint is returned as-is (never
	 * stringified to `"undefined"`/`"null"`).  When `juneau-renders.js` is not on the page (a caller shipping
	 * juneau-views.js alone), this degrades to the endpoint verbatim - the same graceful-degradation shape as
	 * {@link #viewEscAttr} above; the plain-fetch-URL destination means NO extra HTML-attribute escaping layer is
	 * needed here (unlike `Column.href`'s `escAttr(interpolateHref(...))`, which exists only because that result is
	 * written into an `<a href="...">` DOM attribute).
	 */
	function substituteRowActionEndpoint(endpoint, rowData) {
		if (endpoint == null) return endpoint;
		return typeof NS._render?.interpolateHref === "function" ? NS._render.interpolateHref(endpoint, rowData) : endpoint;
	}

	/**
	 * The `{property}` token grammar - MUST stay byte-identical to juneau-renders.js's
	 * `interpolateHref` literal (`/\{([^}]+)\}/g`), or this guard and the substitution itself would disagree about
	 * what counts as a token: a token this regex missed would substitute empty (or stay unresolved) and still be
	 * issued.  Pinned by a source-shape test that compares both literals in the two shipped assets.  Declared
	 * non-global and cloned with the `g` flag per call in {@link #hasBlankSubstitution} - a module-level `/g`
	 * regex shared across `.exec`/`.test` calls carries `lastIndex` state between calls, which is a real bug
	 * source; `.test` against this literal directly (as {@link #hasResidualToken} does) is safe with no `g` flag.
	 */
	// NOSONAR javascript:S8786 -- same rationale as juneau-renders.js's interpolateHref (see its own NOSONAR):
	// `[^}]+` is fed developer-authored `endpoint` templates, never row data, and `[^}]` -> `[^{}]` would change
	// the matched language and break grammar parity with interpolateHref.
	const ROW_ACTION_TOKEN_RE = /\{([^}]+)\}/; // NOSONAR javascript:S8786 -- see the rationale above; `[^}]` -> `[^{}]` would change the language

	/**
	 * True when `template` carries a `{property}` token whose row value is absent, `null`, or blank
	 * Judged on the token INPUTS, not the substituted output string, because
	 * `interpolateHref` returns a plain string with no record of which tokens collapsed to `""` - an output-side
	 * `//`-detector would both false-positive on a template that legitimately contains `//` and false-negative on
	 * a trailing empty segment.  Blankness uses {@link #isBlankToken} (trim-based), a deliberate slight widening
	 * beyond "null/undefined/empty string": a whitespace-only row value is never a real target, and this file's
	 * other fail-closed checks already use the same predicate.
	 */
	function hasBlankSubstitution(template, rowData) {
		if (template == null) return false;
		for (const m of String(template).matchAll(new RegExp(ROW_ACTION_TOKEN_RE, "g"))) // NOSONAR javascript:S5852 -- ROW_ACTION_TOKEN_RE is linear ([^}] cannot match the closing brace); the template is developer-authored
			if (isBlankToken(rowData ? rowData[m[1]] : undefined)) return true;
		return false;
	}

	/**
	 * True when a resolved endpoint still carries an unsubstituted `{property}` token - the
	 * `juneau-renders.js`-absent degradation path, where the row value may be perfectly present but the token was
	 * never replaced at all, so the fired URL is not the one the action's author declared.
	 */
	function hasResidualToken(url) {
		return ROW_ACTION_TOKEN_RE.test(url == null ? "" : String(url));
	}

	/**
	 * The `Accept` header every action write sends: JSON first, because the typed action result is parsed as JSON,
	 * and a low-weight wildcard so an endpoint that cannot produce JSON still answers instead of refusing with a 406.
	 */
	const ACTION_ACCEPT = "application/json, */*;q=0.1";

	/**
	 * Builds the fail-closed row-action request descriptor from a RowAction intent, a token, a header name, and
	 * the row's own data - pure, DOM/fetch-free (plain data in, plain data out) so the fail-closed contract is
	 * unit-testable without a browser.  Returns EITHER a `{refuse:true, reason}` marker (the caller renders a
	 * VISIBLE refusal) OR a ready-to-issue `{url, method, headers, body}`:
	 *   - a missing or SAFE method refuses (`reason:"safe-method"`);
	 *   - a blank/absent/whitespace token refuses (`reason:"missing-token"`) - fail-closed;
	 *   - a blank/absent `action.endpoint` refuses (`reason:"no-endpoint"`), mirrors
	 *     {@link #buildJobCancelRequest}'s `no-cancel-url`;
	 *   - a `{property}` token whose row value is absent/`null`/blank refuses (`reason:"empty-substitution"`) -
	 *     refusing a mutating write against a malformed `/x//y` is the safe default, unlike
	 *     `Column.href`'s rendering use of the SAME `interpolateHref` helper, where empty substitution is correct;
	 *   - a resolved endpoint still carrying an unsubstituted `{property}` token refuses
	 *     (`reason:"unresolved-endpoint"`) - the `juneau-renders.js`-absent degradation must not
	 *     fire a literal-token URL the author never wrote;
	 *   - a resolved endpoint containing a `..` path segment refuses (`reason:"unsafe-endpoint"`) -
	 *     a row value of `..` would otherwise ride `encodeURIComponent` unescaped (`.` is RFC 3986
	 *     unreserved) and browser URL resolution would normalize it to a different, undeclared endpoint;
	 *   - otherwise `url` is `action.endpoint` with any `{property}` token substituted via
	 *     {@link #substituteRowActionEndpoint}, and the body is JSON with the headers carrying
	 *     `Content-Type: application/json` (so the write passes `LoopbackBoundary.isJson`), `Accept` set to
	 *     ACTION_ACCEPT (JSON preferred, since the typed result is parsed as JSON, with a low-weight wildcard fallback
	 *     so an endpoint that cannot produce JSON still answers rather than refusing with a 406) and the CSRF token
	 *     under `headerName` (defaulting to DEFAULT_CSRF_HEADER).
	 *
	 * The four endpoint guards are appended AFTER the two original guards (`b07`'s invariant: a refusal never
	 * reaches substitution work), and are judged against the resolved URL where relevant - which is what closes
	 * the row-less ribbon-dialog seam for free, since every row-less path funnels through this same pure
	 * builder without needing its own guard.
	 *
	 * The optional `extra` object is merged into the JSON body - the declarative-modal submit path uses it to carry
	 * the server-minted `idempotencyKey` and the `targetId`, so a double-click/re-submit/browser-retry all carry the
	 * same key and the server can check the key's `(action, targetId)` binding.  A bare submit (no `extra`) sends
	 * exactly `{action}` as before.  `action` is the one reserved key: an `extra.action` is ignored, so a caller's `extra` can
	 * add fields but can never change which action the request invokes.  Other keys (`targetId`, `idempotencyKey`,
	 * `fields`) are ordinary extras - callers set them deliberately and each call site decides its own precedence.
	 * `rowData` is optional (absent/`null` mirrors a Column-href row with no id: every
	 * `{property}` token substitutes to `""`), so every earlier caller of this pure function keeps working.
	 */
	function buildActionRequest(action, token, headerName, extra, rowData) {
		if (!action || isSafeMethod(action.method) || !action.method)
			return { refuse: true, reason: "safe-method" };
		if (isBlankToken(token))
			return { refuse: true, reason: "missing-token" };
		if (isBlankToken(action.endpoint))
			return { refuse: true, reason: "no-endpoint" };
		if (hasBlankSubstitution(action.endpoint, rowData))
			return { refuse: true, reason: "empty-substitution" };
		const url = substituteRowActionEndpoint(action.endpoint, rowData);
		if (hasResidualToken(url))
			return { refuse: true, reason: "unresolved-endpoint" };
		if (hasDotDotSegment(url) || !isSameOriginUrl(url.replace(/^servlet:(?=\/)/, "")))
			return { refuse: true, reason: "unsafe-endpoint" };
		// Accept: the typed action result is read as JSON, and a server whose default rendering is HTML would otherwise
		// answer with a page that parses as no result at all - a bare success with no outcome shown.  The low-weight
		// wildcard keeps an endpoint that cannot produce JSON working (a bare success) instead of refusing with a 406.
		const headers = { "Content-Type": "application/json", "Accept": ACTION_ACCEPT };
		headers[headerName || DEFAULT_CSRF_HEADER] = token;
		const payload = { action: action.id };
		if (extra) for (const k in extra) if (k !== "action" && Object.hasOwn(extra, k) && extra[k] != null) payload[k] = extra[k];
		return {
			url: url,
			method: action.method,
			headers: headers,
			body: JSON.stringify(payload)
		};
	}

	/** Maps a buildActionRequest refusal reason to the visible message shown in the row-action refusal banner. */
	function actionRefusalMessage(reason) {
		if (reason === "safe-method")
			return t("juneau.views.refusal.safeMethod", "action must use a non-safe method (POST/PUT/PATCH/DELETE)");
		if (reason === "missing-token")
			return t("juneau.views.refusal.missingToken", "no CSRF token available - the page did not supply one, so the request was not sent");
		if (reason === "no-endpoint")
			return t("juneau.views.refusal.noEndpoint", "the action declares no URL to submit to, so the request was not sent");
		if (reason === "empty-substitution")
			return t("juneau.views.refusal.emptySubstitution", "the action's URL could not be completed from this row (a required value is missing), so the request was not sent");
		if (reason === "unresolved-endpoint")
			return t("juneau.views.refusal.unresolvedEndpoint", "the action's URL could not be resolved (its page is missing juneau-renders.js), so the request was not sent");
		if (reason === "unsafe-endpoint")
			return t("juneau.views.refusal.unsafeEndpoint", "the action's URL resolved to an unsafe path, so the request was not sent");
		if (reason === "request-failed")
			return t("juneau.views.refusal.requestFailed", "the request could not be completed");
		if (reason === "untrusted-cancel-url")
			return t("juneau.views.refusal.untrustedCancelUrl", "the job's cancel URL is not on this site, so the cancel request was not sent");
		if (reason === "no-row-id")
			return t("juneau.views.refusal.noRowId", "the row has no id to bind the job to, so the request was not sent");
		if (reason === "row-job-running")
			return t("juneau.views.refusal.rowJobRunning", "a job is already running on this row");
		if (reason === "no-action")
			return t("juneau.views.refusal.noAction", "the job declares no action id, so the request was not sent");
		return t("juneau.views.refusal.refused", "the action was refused");
	}

	/**
	 * The frozen set of typed action-result outcome tokens (ActionResult.Outcome) - the four synchronous outcomes
	 * plus the two async terminal states reserved for the async-SSE-job feature (`cancelled`, `cancelled-after-effect`).  An outcome
	 * token not in this set is normalized to `unknown` (a visible, non-optimistic state - never an optimistic
	 * success).
	 */
	const ACTION_OUTCOMES = {
		"success": 1, "failure": 1, "refusal": 1, "unknown": 1, "cancelled": 1, "cancelled-after-effect": 1
	};

	/** JSON.parse guarded against a null/blank/malformed body - returns the parsed value or null, never throws. */
	function parseJsonSafe(text) {
		if (text == null || text === "") return null;
		try { return JSON.parse(text); } catch (e) { return null; } // NOSONAR javascript:S2486 -- malformed JSON deliberately yields null (documented parseJsonSafe contract)
	}

	/**
	 * Parses a 2xx action-submit body into a typed ActionResult, or null when the body is absent/malformed or does
	 * NOT carry the contract's load-bearing `outcome` discriminator.  A null return means "no typed result was
	 * carried" - the caller treats that as a bare success (the pre-416 behavior) rather than inventing an outcome.
	 */
	function parseActionResult(text) {
		const o = parseJsonSafe(text);
		if (!o || typeof o !== "object" || o.outcome == null) return null;
		return o;
	}

	/**
	 * Normalizes a typed ActionResult's outcome to a known token, mapping anything unrecognized to `unknown` - so an
	 * unknown/garbled outcome renders as a visible non-optimistic state, never as an optimistic success.
	 */
	function normalizeOutcome(result) {
		const o = result?.outcome;
		return (o != null && Object.hasOwn(ACTION_OUTCOMES, o)) ? o : "unknown";
	}

	/**
	 * Parses a 2xx action-submit body into an ASYNC "job accepted" pointer (AsyncJobRef), or null when it is not
	 * one.  Whether an action is asynchronous is a property of the RESPONSE, not the declared RowAction (async-SSE-job feature):
	 * the same POST returns EITHER a terminal ActionResult (has `outcome`) OR this pointer (has `streamUrl`), so no
	 * new RowAction wire field is needed and the two shapes are disjoint.  A job pointer MUST carry a non-blank
	 * `streamUrl` (the SSE capability URL); a body without one is not a job pointer and falls through to the normal
	 * typed-result path.
	 */
	function parseJobStarted(text) {
		const o = parseJsonSafe(text);
		if (!o || typeof o !== "object") return null;
		if (isBlankToken(o.streamUrl)) return null;
		return o;
	}

	/**
	 * Builds the fail-closed cancel-request descriptor for an async job (a non-safe POST to the job's cancelUrl) -
	 * pure, DOM/fetch-free, mirroring buildActionRequest's fail-closed token contract.  Returns EITHER a
	 * `{refuse:true, reason}` marker OR a ready `{url, method:"POST", headers, body}`; the body is an empty JSON
	 * object so the write passes LoopbackBoundary.isJson, and the CSRF token rides `headerName`.  Server-side
	 * cancellation is authoritative (a client cannot be trusted to stop the work); this only asks for it.
	 */
	function buildJobCancelRequest(cancelUrl, token, headerName) {
		if (isBlankToken(cancelUrl))
			return { refuse: true, reason: "no-cancel-url" };
		if (!isTrustedJobUrl(cancelUrl))
			return { refuse: true, reason: "untrusted-cancel-url" };
		if (isBlankToken(token))
			return { refuse: true, reason: "missing-token" };
		const headers = { "Content-Type": "application/json" };
		headers[headerName || DEFAULT_CSRF_HEADER] = token;
		return { url: cancelUrl, method: "POST", headers: headers, body: "{}" };
	}

	/**
	 * Builds a visible, non-optimistic transport-refusal classification for ANY non-2xx action response,
	 * WITHOUT requiring the typed action-result schema.  Prefers the boundary's `X-Request-Boundary` reason header,
	 * then the small `{reason,message}` JSON envelope the LoopbackBoundaryFilter emits, then a status-derived
	 * fallback - so a 403/415/421 (or a missing/malformed body) always maps to a comprehensible named refusal rather
	 * than a generic/empty/silent failure on a security refusal.
	 */
	function transportRefusal(status, boundaryReason, envelope) {
		const code = ! isBlankToken(boundaryReason) ? boundaryReason
			: (envelope?.reason || ("http:" + (status || 0)));
		let message = envelope?.message || null;
		if (isBlankToken(message)) message = transportStatusMessage(status);
		return { code: code, message: message };
	}

	/** A comprehensible fallback message for the transport statuses the LoopbackBoundary answers with. */
	function transportStatusMessage(status) {
		if (status === 403) return t("juneau.views.transport.forbidden", "the request was refused by the server boundary (403)");
		if (status === 415) return t("juneau.views.transport.unsupportedMedia", "the request body was not accepted as JSON (415)");
		if (status === 421) return t("juneau.views.transport.misdirected", "the request was misdirected - Host did not match (421)");
		return t("juneau.views.transport.refused", "the request was refused ({status})", { status: status == null ? t("juneau.views.transport.noStatus", "no status") : status });
	}

	/**
	 * The visible text for a settled action outcome - a pure (data-in/text-out) mapping over every outcome the typed
	 * result can carry AND the transport-refusal case, so no terminal state is silent.  `cls` is
	 * `{outcome, refusalCode, message, replay, transport}`.  The sentence supplies its own closing period, so a trailing
	 * run of periods on the server message is dropped first (other terminal punctuation is left alone).
	 */
	function actionOutcomeMessage(cls) {
		const replay = cls.replay ? " " + t("juneau.views.outcome.replay", "(replay of a previous attempt)") : "";
		const message = cls.message ? String(cls.message).replace(/\.+$/, "") : ""; // NOSONAR javascript:S8786 - linear in practice on short inputs; JS has no possessive quantifiers
		const detail = message ? ": " + message : "";
		switch (cls.outcome) {
			case "success": return t("juneau.views.outcome.done", "Done{detail}{replay}.", { detail: detail, replay: replay });
			case "failure": return t("juneau.views.outcome.failed", "Failed{detail}.", { detail: detail });
			case "refusal": {
				const refusalParams = { code: cls.refusalCode || "unknown", detail: detail };
				return cls.transport
					? t("juneau.views.outcome.requestRefused", "Request refused ({code}){detail}.", refusalParams)
					: t("juneau.views.outcome.refused", "Refused ({code}){detail}.", refusalParams);
			}
			case "cancelled": return t("juneau.views.outcome.cancelled", "Cancelled{detail}.", { detail: detail });
			case "cancelled-after-effect": return t("juneau.views.outcome.cancelledAfterEffect", "Cancelled after a partial effect{detail}.", { detail: detail });
			default: return t("juneau.views.outcome.unknown", "Outcome unknown - the write may or may not have completed{detail}.", { detail: detail });
		}
	}

	/** Whether an action is presented as a modal dialog (`present=dialog`) - the declarative modal/form path. */
	function isDialogAction(action) {
		return action?.present === "dialog";
	}

	/**
	 * Whether an action owes the user a prompt before it submits: it declares a `confirm` text or a `confirmRenderer`.
	 * RowAction#confirm promises that prompt whatever `present` says; a literal `false` (RowAction#noConfirm) never
	 * prompts.
	 */
	function needsConfirmPrompt(action) {
		if (!action || action.confirm === false) return false;
		return !isBlankToken(action.confirm) || !isBlankToken(action.confirmRenderer);
	}

	/**
	 * The one row-action dispatch every activation surface shares (row-action menu, cell pill, detail ActionBar
	 * button, rowActions.run): a present=dialog action opens its dialog; any other action that declares `confirm` or
	 * `confirmRenderer` prompts first through the confirm-only dialog and submits only on Confirm; everything else is
	 * the direct fail-closed submit.  `extra` reaches the submit on both the direct and the confirm-only path (a
	 * present=dialog action opens its own dialog and, as it always has, does not carry it).  On the confirm path the
	 * row's `data-juneau-row-id` replaces any caller-supplied `targetId`; the direct path sends it as given.  On both
	 * paths a caller-supplied `extra.action` is ignored (see {@link #buildActionRequest}): `extra` adds fields only.
	 */
	function dispatchRowAction(action, table, tr, ctx, extra) {
		if (refuseBusyRow(action, table, tr, ctx)) return;
		if (isDialogAction(action)) return openActionDialog(action, table, tr, ctx);
		if (needsConfirmPrompt(action)) return openConfirmOnlyDialog(action, table, tr, ctx, extra);
		return submitRowAction(action, table, tr, ctx, extra);
	}

	/**
	 * The minimum honored polling interval, in milliseconds - mirrors {@code ViewDef.MIN_POLL_INTERVAL_MS}.  The
	 * server is the authoritative clamp (a `pollIntervalMs` value already arriving in VIEW_META has already been
	 * floored there); this client-side copy is defense-in-depth only, so a hand-edited or otherwise-malformed
	 * sidecar can't push this runtime below the floor either.
	 */
	// Deliberately kept as `var` (not `const`): TablePolling_Wiring_Test#a01 pins this exact declaration text as
	// part of the server/client MIN_POLL_INTERVAL_MS parity contract; see that test before touching this line.
	// NOSONAR javascript:S3504 -- the `var` keyword is load-bearing here, not an oversight; a05 of that test
	// asserts on the literal string "var MIN_POLL_INTERVAL_MS = 5000;", so modernizing this declaration breaks
	// the parity contract rather than tidying it.
	var MIN_POLL_INTERVAL_MS = 5000; // NOSONAR javascript:S3504 -- `var` is load-bearing: a test pins this exact declaration text (see above)

	/** Clamps a declared poll interval up to {@link #MIN_POLL_INTERVAL_MS} (mirrors the server-side clamp). */
	function clampPollInterval(ms) {
		return Math.max(ms, MIN_POLL_INTERVAL_MS);
	}

	/**
	 * Formats an elapsed-time duration (milliseconds) as a short staleness-age label ("just now", "5s ago",
	 * "2m ago", "1h ago").  Pure - the caller supplies the already-computed elapsed `ms` rather than this
	 * function reading the clock itself, so it stays independently testable without faking `Date.now()`.
	 */
	function formatStalenessAge(ms) {
		if (ms < 1000) return t("juneau.views.age.justNow", "just now");
		const s = Math.floor(ms / 1000);
		if (s < 60) return t("juneau.views.age.seconds", "{seconds}s ago", { seconds: s });
		const m = Math.floor(s / 60);
		if (m < 60) return t("juneau.views.age.minutes", "{minutes}m ago", { minutes: m });
		const h = Math.floor(m / 60);
		return t("juneau.views.age.hours", "{hours}h ago", { hours: h });
	}

	/** Formats a non-negative integer with thousands separators (e.g. 1463 -> "1,463") for the paging summary. */
	function formatThousands(n) {
		const s = String(Math.trunc(Math.abs(n)));
		let out = "";
		for (let i = 0; i < s.length; i++) {
			if (i > 0 && (s.length - i) % 3 === 0) out += ",";
			out += s.charAt(i);
		}
		return (n < 0 ? "-" : "") + out;
	}

	/**
	 * Builds the compact "n-n of n" paging-summary string from a
	 * DataTables `page.info()`-shaped object - pure, DOM/library-free (`pageInfo` is plain data).  Mirrors
	 * DataTables' own default `language.info` convention (1-based inclusive display range: `start+1` to `end`)
	 * against `recordsDisplay` (the FILTERED count - the same number that default info text's `_TOTAL_`
	 * placeholder shows), falling back to `recordsTotal` if `recordsDisplay` is absent.  An empty result set
	 * (`total` falsy) renders "0-0 of 0" rather than "1-0 of 0".
	 */
	function pagingSummaryText(pageInfo) {
		const total = pageInfo.recordsDisplay != null ? pageInfo.recordsDisplay : pageInfo.recordsTotal;
		if (!total) return "0-0 of 0";
		return (pageInfo.start + 1) + "-" + pageInfo.end + " of " + formatThousands(total);
	}

	/**
	 * Computes the unified paging pill's selected/disabled state from a DataTables `page.info()`-shaped object
	 * - pure, DOM/library-free (`pageInfo` is plain data, never the DataTables API
	 * object itself).  `first`/`previous` disable on the first page; `next`/`last` disable on the last page,
	 * INCLUDING the always-disabled-when-there-is-only-one-page case (`pages === 0`, e.g. an empty result set, is
	 * treated the same as "already on the last page").
	 */
	function pillState(pageInfo, pageLength) {
		const page = pageInfo.page, pages = pageInfo.pages;
		return {
			selectedLength: pageLength,
			firstDisabled: page === 0,
			prevDisabled: page === 0,
			nextDisabled: pages === 0 || page === pages - 1,
			lastDisabled: pages === 0 || page === pages - 1
		};
	}

	/**
	 * Builds one DataTables column definition from a VIEW_META Column, binding its render id to the registry.  In
	 * SERVER mode only the display facet runs (type !== "display" returns the raw value - the server did sort/filter).
	 * An unknown render id warns once and falls back to the raw value (never throws).
	 */
	function buildColumnDef(col, deps, clientSide) {
		const def = {
			data: col.data,
			orderable: col.orderable !== false,
			searchable: col.searchable !== false,
			// The server's JSON serializer omits null-valued properties entirely, so a nullable column is simply
			// ABSENT (undefined) on some rows.  Per datatables.net/tn/4, DataTables' data accessor throws the
			// "Requested unknown parameter" warning for undefined/null cell data unless columns.defaultContent is
			// set - it's only consulted at that data-resolution step, so it never runs (and never suppresses a
			// renderer) when the column's data IS present; present-but-null values still flow into `render` below,
			// which already coerces null to "".
			defaultContent: ""
		};
		if (col.title != null) def.title = col.title;
		if (col.name != null) def.name = col.name;
		if (col.className != null) def.className = col.className;
		if (col.visible === false) def.visible = false;
		// Cell data is escaped text unless the column explicitly opts in to raw HTML with `html: true`.
		if (col.html === true) def.juneauRawHtml = true;

		if (col.render) {
			const spec = deps.parseRenderId(col.render);
			const renderer = deps.resolveRenderer(spec.id);
			if (!renderer) {
				deps.warn("Juneau view: unknown render id '" + spec.id + "' - falling back to raw value.");
			}
			const meta = mergeMeta(spec.meta, col);
			if (spec.id === "pill") {
				const pairs = pillLabelPairs(meta.labels);
				if (pairs) def.juneauPillLabels = pairs;
			}
			// The renderer's `class` facet rides onto the column's cells, which is how the named emitters (progress /
			// pill / tag / linked) carry the `juneau-cell-wrap` opt-out out of the table's clip/ellipsis default.
			// Appended to any author className rather than replacing it, so a column class and a renderer class
			// coexist; a throwing facet is ignored, exactly like a throwing `display`.
			appendRendererClass(def, renderer, meta);
			// A renderer whose value cannot be sorted or searched by the server (e.g. a series cell) is only orderable
			// and searchable when the table sorts and filters on the client.
			if (renderer?.serverFacets === false && clientSide !== true) {
				def.orderable = false;
				def.searchable = false;
			}
		const popover = spec?.popover;
		if (renderer?.display || popover) {
			def.render = function (data, type, rowData) { // NOSONAR javascript:S3776 - cell renderer dispatches on type and format; each branch is a distinct rendering rule
				if (type && type !== "display") {
					// Client-side tables use the renderer's own sort/filter/type facet; server tables defer to the server.
					if (clientSide === true && (type === "sort" || type === "filter" || type === "type") && typeof renderer?.[type] === "function") {
						try {
							const v = renderer[type](data, rowData, meta);
							if (v !== undefined) { return v; }
						} catch (e) { /* NOSONAR javascript:S2486 -- a throwing facet falls back to the raw value, like display */ }
					}
					return data;
				}
				let html = data == null ? "" : String(data);
				if (renderer?.display) {
						try { html = renderer.display(data, rowData, meta); }
						catch (e) { html = escapingTextRender(data, "display"); } // NOSONAR javascript:S2486 -- a throwing renderer falls back to the escaped raw value
						if (html == null) html = "";
						else html = String(html);
					}
					return appendPopoverTrigger(html, col, spec);
				};
			}
		}
		return def;
	}

	/** Escapes a cell value for HTML display; sort/filter/type facets get the raw value. Used for inline `rows` tables. */
	function escapingTextRender(data, type) {
		if (type && type !== "display") return data;
		if (data == null) return "";
		return String(data).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;")
			.replaceAll('"', "&quot;").replaceAll("'", "&#39;");
	}

	/** Whether {@code d} is an inline-`rows` DataTable: it has an ajax namespace like any other, but no source to reload. */
	function isInlineRows(d) {
		const node = typeof d.table === "function" ? d.table().node() : null;
		return !!node && Array.isArray(node.__juneauRows);
	}

	/**
	 * Re-reads a table's data: an ajax reload, or a plain redraw for an inline-`rows` table (which has no ajax source -
	 * a reload there would GET the current page).  `holdPosition` keeps the current page.
	 */
	function reloadTableData(d, holdPosition) {
		footForceNext(d);
		groupForceNext(d);
		if (isInlineRows(d)) { d.draw(holdPosition ? false : undefined); return; }
		if (holdPosition) d.ajax.reload(null, false); else d.ajax.reload();
	}

	/** Appends a renderer's `class` facet to a column def's className (no-op when the facet is absent or throws). */
	function appendRendererClass(def, renderer, meta) {
		if (!renderer || typeof renderer["class"] !== "function") return;
		let cls;
		try { cls = renderer["class"](meta); } catch (e) { return; } // NOSONAR javascript:S2486 -- a throwing class() renderer means no CSS class
		if (cls == null) return;
		cls = String(cls).trim();
		if (!cls) return;
		def.className = def.className ? def.className + " " + cls : cls;
	}

	function viewEscAttr(s) {
		return typeof NS._render?.escAttr === "function" ? NS._render.escAttr(s) : String(s);
	}

	/**
	 * Appends a sibling popover trigger after the renderer's HTML.  Never wraps the renderer output (so a
	 * {@code linked} {@code <a>} is not nested in a button).  Dynamic bits go through escAttr.
	 */
	function appendPopoverTrigger(html, col, spec) {
		const popover = spec?.popover;
		if (!popover) return html;
		const name = popover.title != null && String(popover.title).trim() !== "" ? String(popover.title) : t("juneau.views.details", "Details");
		const colData = col?.data != null ? String(col.data) : "";
		return html + '<button type="button" class="jc-cell-popover-trigger"'
			+ ' aria-expanded="false" aria-haspopup="dialog" aria-label="' + viewEscAttr(name) + '"'
			+ ' data-juneau-popover="1" data-juneau-popover-col="' + viewEscAttr(colData) + '"></button>';
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Pill labels in filters and search.  A pill column may show translated text (`meta.labels`, raw value -> text)
	// while every filter, search term and export stays on the stored value.  So what the user types in the shown
	// language is mapped back to the stored value before it is compiled (client-filtered tables) or sent (server
	// tables).  The map is `juneauPillLabels` on the column def: `[{label, raw}]`, longest label first.
	// ---------------------------------------------------------------------------------------------------------------

	/** The `[{label, raw}]` pairs of a pill's `meta.labels` (own, non-empty string entries that differ from the raw value), or null. */
	function pillLabelPairs(labels) {
		if (!labels || typeof labels !== "object") return null;
		const out = [];
		for (const raw of Object.keys(labels)) {
			const label = labels[raw];
			if (typeof label === "string" && label.trim() !== "" && label.toLowerCase() !== raw.toLowerCase())
				out.push({ label: label.trim(), raw: raw });
		}
		out.sort(function (a, b) { return b.label.length - a.label.length; });
		return out.length ? out : null;
	}

	/**
	 * Replaces each shown label in {@code text} (a column expression or a search term) with its stored value.  Matching is
	 * case-insensitive and whole-token: a label is not replaced inside a longer word, or after a {@code $} (an operator name).
	 * One pass, so a stored value that equals another label is not translated twice.
	 */
	function translatePillLabels(text, pairs) {
		if (text == null || !pairs?.length) return text;
		const byLabel = new Map();
		pairs.forEach(function (p) { byLabel.set(p.label.toLowerCase(), p.raw); });
		const alt = pairs.map(function (p) { return p.label.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"); }).join("|");
		const re = new RegExp("(?<![\\p{L}\\p{N}_$])(?:" + alt + ")(?![\\p{L}\\p{N}_])", "giu");
		return String(text).replace(re, function (m) { return byLabel.has(m.toLowerCase()) ? byLabel.get(m.toLowerCase()) : m; });
	}

	/** Maps the typed search of a server request to stored values: each labelled column's own search, and a global term that is exactly a shown label. */
	function translateServerSearch(opts, d) {
		const cols = opts?.columns || [];
		(d.columns || []).forEach(function (c, i) {
			const pairs = cols[i]?.juneauPillLabels;
			if (pairs && c?.search?.value) c.search.value = translatePillLabels(c.search.value, pairs);
		});
		const term = d.search?.value == null ? "" : String(d.search.value).trim().toLowerCase();
		if (term === "") return;
		for (const def of cols) {
			const hit = (def?.juneauPillLabels || []).find(function (p) { return p.label.toLowerCase() === term; });
			if (hit) {
				d.search.value = hit.raw;
				return;
			}
		}
	}

	/** Merges a column's render.meta with runtime column context (href is needed by the `linked` renderer). */
	function mergeMeta(renderMeta, col) {
		const meta = {};
		if (renderMeta) for (const k in renderMeta) if (Object.hasOwn(renderMeta, k)) meta[k] = renderMeta[k];
		if (col.href != null) meta.href = col.href;
		meta.column = col.data;
		return meta;
	}

	/**
	 * Pure helper: appends `params`' own enumerable keys onto `url` as query-string entries (each key/value through
	 * `encodeURIComponent`), preserving whatever query string `url` already carries.  A `params` with no own keys
	 * returns `url` unchanged.  Used by the server-mode `beforeSend` re-derivation below - the POST/JSON wire
	 * carries `param:`-scoped ribbon options and the nested-scope param as URL query parameters, not JSON-body
	 * fields, so an `@Query`-bound server endpoint keeps working unchanged.
	 */
	function appendQueryParams(url, params) {
		const keys = params ? Object.keys(params) : [];
		if (keys.length === 0) return url;
		const sep = url.includes("?") ? "&" : "?";
		const qs = keys.map(function (k) { return encodeURIComponent(k) + "=" + encodeURIComponent(params[k]); }).join("&");
		return url + sep + qs;
	}

	/**
	 * Builds the DataTables options object from a VIEW_META view.  `deps` supplies the pure renderer-registry hooks
	 * (parseRenderId/resolveRenderer/warn) and the ribbon's live active-toggle-state snapshot
	 * (`ribbonActiveState()`) - the one ribbon input genuinely DOM/localStorage-derived and not computable from
	 * `viewDef` alone.  Everything else about ribbon encoding goes through the shared, pure
	 * `window.JuneauViews.ribbon` functions in `juneau-ribbon.js` that downstream ribbon parity corpora pin
	 * directly, so this file and that corpus cannot drift:
	 * `ribbon.ribbonColumnSearches(viewDef, activeState, optsColumns)` for column-scoped contributions,
	 * `ribbon.ribbonQueryParams(viewDef, activeState)` for `param:`-scoped ones, and `ribbon.mergeColumnSearches` to
	 * AND a column-scoped contribution onto the user's own typed search on that column.
	 *
	 * The serverSide fork (amended by the column-scoped
	 * ribbon fix): server -> serverSide:true + `window.JuneauDataTables.ajax(url, {...})` (the POST/JSON wire), where
	 * `ribbon.ribbonColumnSearches()`'s output is merged into the outgoing JSON body's `columns[i].search.value`
	 * through `ribbon.mergeColumnSearches` (via the `extra.data` hook `JuneauDataTables.ajax` itself calls before
	 * stringifying), while `ribbon.ribbonQueryParams()`'s output and the nested-scope param (if any) are re-derived
	 * onto the request URL on every request through `beforeSend`.  Column-scoped ribbon state is JSON-body-only,
	 * never a URL query parameter the POST-only endpoint cannot see (a column-scoped ribbon filter sent as a
	 * URL param was silently dropped).  Client -> serverSide:false + ajax{dataSrc:""} (a plain GET of a JSON array,
	 * unchanged).
	 *
	 * A missing `window.JuneauDataTables` at server-mode init fails loudly through `deps.warn` - there is no silent
	 * GET fallback to the POST/JSON wire format.  A view with ribbon options but no `window.JuneauViews.ribbon`
	 * loaded (`juneau-ribbon.js` missing) also warns through `deps.warn`, and simply contributes no ribbon filters at
	 * all - it degrades, it does not throw.
	 */
	function buildOptions(viewDef, deps) {
		const opts = {};
		// Catalog-column defs only.  Expander / selection / actions / order are assembled AFTERWARDS from the
		// full `opts.columns` array (see assembleFullColumnArray) so a leading synthetic column cannot off-by-one
		// defaultOrder or the ribbon/search indices.  `deps.effectiveColumns` is the post-chooser model when
		// present; otherwise the sidecar catalog.
		const catalog = deps?.effectiveColumns || viewDef.columns || [];
		// Client-side when the rows are inline or the view is not in server mode (the same split as the data-source branches below).
		const clientSide = Array.isArray(deps?.table?.__juneauRows) || (viewDef.dataMode !== "server" && viewDef.dataMode !== "cached");
		opts.columns = catalog.map(function (c) { return buildColumnDef(c, deps, clientSide); });
		// Text polish: the native search input's label is blanked (searchPlaceholder replaces it
		// as the input's placeholder attribute); the native length-select's language.lengthMenu is deliberately NOT
		// set here - the paging pill hides and replaces that control entirely, so there is nothing left for it
		// to style.
		opts.language = { search: "", searchPlaceholder: "Search" };
		opts.pageLength = Number.isInteger(viewDef.pageLength) && viewDef.pageLength > 0 ? viewDef.pageLength : PAGE_SIZE_OPTIONS[0].value;
		// Disable DataTables' own "Showing X to Y of Z entries" line at the source (rather than CSS-hiding it
		// after the fact) - the unified paging pill (buildPagingPill/buildToolbarRow below) fully replaces it.
		opts.info = false;
		// Only the top header row is orderable.  The column-search row (second thead tr) must not sort.
		opts.orderCellsTop = true;

		const staticRows = deps?.table?.__juneauRows;
		if (Array.isArray(staticRows)) {
			// Inline `rows`: the data is the envelope's own, so there is nothing to fetch.  No `opts.ajax`
			// (a missing url would make DataTables GET the current page and clear the rows).  Every column without a
			// named renderer is forced through a text renderer - DataTables renders cell data as HTML by default.
			opts.serverSide = false;
			opts.data = staticRows;
		} else if (viewDef.dataMode === "server" || viewDef.dataMode === "cached") {
			opts.serverSide = true;
			buildServerAjax(opts, viewDef, deps);
			if (deps?.table) deps.table.__juneauRowCache = null;
			if (viewDef.dataMode === "cached") wrapCachedAjax(opts, viewDef, deps);
		} else {
			opts.serverSide = false;
			opts.ajax = { url: viewDef.dataUrl, dataSrc: "" };
			if (deps?.urlStateParams) opts.ajax.data = function () { return deps.urlStateParams(); };
		}

		// Every column without a renderer is forced through the text renderer in all data modes (inline, ajax and
		// server) - DataTables renders cell data as HTML by default.  `html: true` on a column opts out.
		opts.columns.forEach(function (colDef) {
			if (!colDef.render && !colDef.juneauRawHtml) colDef.render = escapingTextRender;
		});

		// Nested-table parent scoping.  `deps.nestedScope`, present ONLY for a nested table, merges exactly ONE extra
		// query parameter (its declared scope-param name -> the parent row id) into the request in BOTH data modes -
		// as a re-derived URL query parameter in server mode, or into the GET's `data` object in
		// client mode.  The parent id is read through a getter at REQUEST time (off the live data-juneau-parent-id
		// attribute) so the scope stays correct even if the nested table is re-init'd against a different parent
		// row.  This is deliberately nested-only: a top-level view never carries deps.nestedScope.
		if (deps?.nestedScope)
			applyNestedScope(opts, deps.nestedScope);

		opts.createdRow = function (rowEl, rowData) {
			evaluateRowClassRules(viewDef.rowClassRules, rowData).forEach(function (cls) {
				if (cls) rowEl.className += (rowEl.className ? " " : "") + cls;
			});
			// Marks every row as expandable when the view declares a details field list - initDetailsExpander
			// (below) delegates its click listener off this class rather than binding one handler per row.
			if (deps.hasRowDetail) {
				rowEl.className += (rowEl.className ? " " : "") + "juneau-view-detail-row";
			}
		};

		return opts;
	}

	/**
	 * Server-mode half of `buildOptions`: installs `opts.ajax` from
	 * `window.JuneauDataTables.ajax`, with a `data` hook that merges column-scoped ribbon filters into the JSON body
	 * and a `beforeSend` that re-derives the `param:`-scoped ribbon params onto the URL per request.  Leaves
	 * `opts.ajax` unset (and warns) when `juneau-datatables.js` has not loaded.
	 *
	 * Review point: `beforeSend` must only ever read `ribbon.ribbonQueryParams` (plus the nested-scope
	 * param `applyNestedScope` wraps on).  Wiring `ribbon.ribbonColumnSearches` (or any per-column value) into the URL
	 * reintroduces the exact bug this split fixes - a column-scoped filter silently dropped by a body-only endpoint.
	 */
	function buildServerAjax(opts, viewDef, deps) { // NOSONAR javascript:S3776 - one flat decision pass; splitting it would scatter the branches that read best together
		const dt = window.JuneauDataTables;
		const ribbon = NS.ribbon;
		if ((viewDef.ribbon || []).length && !ribbon && deps?.warn) {
			// Loud-but-non-fatal: this view declares ribbon options but juneau-ribbon.js (window.JuneauViews.ribbon)
			// hasn't loaded, so NEITHER ribbon.ribbonColumnSearches NOR ribbon.ribbonQueryParams below can run - the
			// table still works, it just never contributes any ribbon filter to the request.
			deps.warn("Juneau view '" + viewDef.id + "': this view declares ribbon options but juneau-ribbon.js "
				+ "(window.JuneauViews.ribbon) has not loaded - ribbon filters will not reach the server.");
		}
		if (!dt || typeof dt.ajax !== "function") {
			// Loud failure: juneau-datatables.js did not load before juneau-views.js on this
			// page, so there is no POST/JSON wiring available.  opts.ajax is left unset deliberately - DataTables
			// itself then fails loudly on this serverSide table instead of quietly falling back to a GET the
			// POST-only endpoint would reject.
			if (deps?.warn) {
				deps.warn("Juneau view '" + viewDef.id + "': server-mode table requires juneau-datatables.js "
					+ "(window.JuneauDataTables) to load before juneau-views.js on this page.");
			}
			return;
		}
		const activeState = function () { return deps?.ribbonActiveState ? deps.ribbonActiveState() : {}; };
		opts.ajax = dt.ajax(viewDef.dataUrl, {
			dataSrc: "data",
			// Column-scoped ribbon filters: ribbon.ribbonColumnSearches's output is merged into the
			// JSON body, ANDed with any existing per-column user search via ribbon.mergeColumnSearches, BEFORE
			// JuneauDataTables.ajax's own data() stringifies it.  `opts.columns` is read at request time, so it is
			// the full post-assembleFullColumnArray array (live dtIndex), not the catalog-only one built above.
			data: function (d) {
				buildServerRequest(opts, viewDef, deps, d);
				const aggs = deps?.footerAggregates ? deps.footerAggregates(d) : null;
				if (aggs) {
					d.juneau = { ...d.juneau, aggregates: aggs };
				}
				const groups = deps?.groupRequest ? deps.groupRequest(d) : null;
				if (groups) {
					d.juneau = { ...d.juneau, groups: groups };
				}
				return d;
			},
			// URL-only params (any `param:`-scoped ribbon option; applyNestedScope wraps this to add the
			// nested-table parent-scope param) - never a column-scoped one; those go through `data` above.
			beforeSend: function (jqXHR, settings) {
				const extra = { ...(ribbon ? ribbon.ribbonQueryParams(viewDef, activeState()) : {}), ...(deps?.urlStateParams ? deps.urlStateParams() : {}) };
				settings.url = appendQueryParams(viewDef.dataUrl, extra);
				// Send the CSRF token with the server-mode data request, resolved per request exactly as the
				// row-action path does (table attribute first, then the page meta tag); no token, no header.
				const csrf = resolveServerCsrf(deps?.table);
				if (csrf && jqXHR && typeof jqXHR.setRequestHeader === "function")
					jqXHR.setRequestHeader(csrf.headerName, csrf.token);
			}
		});
	}

	/**
	 * Cached-mode half of `buildOptions`: replaces the server-mode `opts.ajax` (already installed by
	 * `buildServerAjax`) with a function that answers from the browser-side row copy in `juneau-rowcache.js` and asks
	 * the server, with the untouched request, for anything the local copy cannot answer exactly.  Leaves the plain
	 * server-mode wiring in place (and warns) when the row-cache module is missing, and for a nested table, whose
	 * parent scope is a server-side filter.  The controller is stashed on the table for the live-row and chip wiring.
	 */
	function wrapCachedAjax(opts, viewDef, deps) {
		const RC = NS.rowCache;
		const serverCfg = opts.ajax;
		if (!serverCfg || typeof serverCfg !== "object" || deps?.nestedScope)
			return;
		if (!RC || typeof RC.createController !== "function" || !NS.search?.compile) {
			if (deps?.warn) {
				deps.warn("Juneau view '" + viewDef.id + "': a cached table requires juneau-rowcache.js and juneau-search.js; "
					+ "serving it from the server.");
			}
			return;
		}
		const cache = viewDef.cache || {};
		const catalog = deps?.effectiveColumns || viewDef.columns || [];
		const columns = catalog.filter(function (c) { return typeof c.data === "string"; })
			.map(function (c) { return { key: c.data, type: c.search?.type ?? null }; });
		const ribbon = NS.ribbon;
		const activeState = function () { return deps?.ribbonActiveState ? deps.ribbonActiveState() : {}; };
		// Request parameters that only the server can apply: ribbon `param:` options and url-state directives.  A cache
		// keyed on url state fetches under the parameters present at start; any other value goes to the server.
		const extraParams = function () {
			return { ...(ribbon ? ribbon.ribbonQueryParams(viewDef, activeState()) : {}), ...(deps?.urlStateParams ? deps.urlStateParams() : {}) };
		};
		const baseline = cache.urlStateKeyed ? JSON.stringify(extraParams()) : "{}";
		const keyed = cache.urlStateKeyed ? extraParams() : {};
		const query = Object.keys(keyed).map(function (k) { return encodeURIComponent(k) + "=" + encodeURIComponent(String(keyed[k])); }).join("&");
		const pristine = new WeakMap();
		const jq = window.jQuery;
		const controller = RC.createController({
			dataUrl: viewDef.dataUrl,
			rowIdField: cache.rowIdField,
			columns: columns,
			cache: cache,
			query: query,
			pollIntervalMs: clampPollInterval(viewDef.pollIntervalMs) || 0,
			viewSeed: [viewDef.dataUrl, cache.rowIdField, columns.map(function (c) { return c.key + ":" + c.type; }).join(","), baseline].join("|"),
			warn: function (code, msg) { warn(code + ": Juneau view '" + viewDef.id + "': " + msg); },
			onChange: function (status) { if (typeof controller.onStatus === "function") controller.onStatus(status); },
			onData: function () { if (typeof controller.redraw === "function") controller.redraw(); },
			fallback: function (d, callback) {
				const original = pristine.get(d) || d;
				const body = typeof serverCfg.data === "function" ? serverCfg.data(original) : original;
				jq.ajax({ ...serverCfg, data: body }).then(callback, function (error_) {
					callback({ draw: original.draw, recordsTotal: 0, recordsFiltered: 0, data: [], error: t("juneau.views.cache.fallbackFailed", "The table could not be loaded ({status}).", { status: error_?.status ?? 0 }) });
				});
			}
		});
		deps.table.__juneauRowCache = controller;
		opts.ajax = function (d, callback, settings) {
			const local = structuredClone(d);
			buildServerRequest(opts, viewDef, deps, local);
			const aggs = deps?.footerAggregates ? deps.footerAggregates(local) : null;
			if (aggs) local.juneau = { ...local.juneau, aggregates: aggs };
			const groups = deps?.groupRequest ? deps.groupRequest(local) : null;
			if (groups) local.juneau = { ...local.juneau, groups: groups };
			pristine.set(local, d);
			if (JSON.stringify(extraParams()) !== baseline) {
				controller.fallbackOnly(local, callback, settings);
				return;
			}
			controller.ajax(local, callback, settings);
		};
	}

	/**
	 * Completes a DataTables request body `d` for a server-mode table: merges column-scoped ribbon filters into the
	 * per-column searches (ANDed with any existing per-column user search via ribbon.mergeColumnSearches).  Shared by
	 * the table's `data` hook and the server export, so an export carries exactly the filters the table shows.
	 * `opts.columns` is read at call time, so it is the full post-assembleFullColumnArray array (live dtIndex), not the
	 * catalog-only one.  Returns `d`.
	 */
	function buildServerRequest(opts, viewDef, deps, d) {
		translateServerSearch(opts, d);
		const ribbon = NS.ribbon;
		if (!ribbon) {
			return d;
		}
		const activeState = deps?.ribbonActiveState ? deps.ribbonActiveState() : {};
		const columnSearches = ribbon.ribbonColumnSearches(viewDef, activeState, opts.columns);
		const userSearch = {};
		(d.columns || []).forEach(function (c, i) {
			if (c?.search?.value) {
				userSearch[i] = c.search.value;
			}
		});
		const merged = ribbon.mergeColumnSearches(userSearch, columnSearches);
		Object.keys(merged).forEach(function (i) {
			d.columns = d.columns || [];
			d.columns[i] = d.columns[i] || {};
			d.columns[i].search = d.columns[i].search || { value: "", regex: false };
			d.columns[i].search.value = merged[i];
		});
		// A ribbon filter may target a column the author marked searchable:false (no search box); the
		// server skips non-searchable columns, so without this the filter would be silently dropped.  The
		// server's own column/operator checks still apply - this flag is not an authorization boundary.
		Object.keys(columnSearches || {}).forEach(function (i) {
			d.columns[i].searchable = true;
		});
		return d;
	}

	/**
	 * Resolves the CSRF token + header name for a server-mode data request: the view table's `data-juneau-csrf`
	 * attribute (via resolveCsrfToken) first, else `meta[name="csrf-token"]`; the header name comes from
	 * resolveCsrfHeaderName (per-table override, else DEFAULT_CSRF_HEADER).  Returns null when no non-blank token
	 * is found, so the caller sends no header.
	 */
	function resolveServerCsrf(table) {
		let token = table ? resolveCsrfToken(table) : null;
		if (isBlankToken(token)) {
			const meta = typeof document === "undefined" ? null : document.querySelector('meta[name="csrf-token"]');
			token = meta ? meta.getAttribute("content") : null;
		}
		if (isBlankToken(token)) return null;
		return { token: token, headerName: table ? resolveCsrfHeaderName(table) : DEFAULT_CSRF_HEADER };
	}

	/**
	 * Merges a nested table's parent-scope parameter into an already-built `opts.ajax`.
	 * `scope` is `{param, parentId}` where `param` is the query-parameter name and `parentId` is a getter (or a
	 * plain value) read at request time.  A null/blank parent id contributes nothing (the request goes out
	 * unscoped rather than with an empty param) - a fail-closed caller withholds init entirely when the parent id
	 * is unknown, so this only guards against a transient blank.  Branches on which ajax shape it was handed: a
	 * server-mode `opts.ajax` (built by `window.JuneauDataTables.ajax`) carries a `beforeSend`, which this wraps to
	 * append the scope param onto the re-derived URL after any ribbon params the prior `beforeSend` already
	 * appended; a client-mode `opts.ajax` has no `beforeSend`, so this wraps (or installs) its `data` contributor
	 * instead, exactly as for a client-mode table.  A missing `opts.ajax` (the server-mode "no JuneauDataTables"
	 * loud-failure
	 * case) is a no-op.  Pure: mutates the passed `opts` and touches no DOM/jQuery.
	 */
	function applyNestedScope(opts, scope) {
		if (!opts?.ajax || !scope?.param) return;
		const parentId = function () {
			const pid = typeof scope.parentId === "function" ? scope.parentId() : scope.parentId;
			return pid != null && String(pid) !== "" ? pid : null;
		};
		if (typeof opts.ajax.beforeSend === "function") {
			const prior = opts.ajax.beforeSend;
			opts.ajax.beforeSend = function (jqXHR, settings) {
				prior(jqXHR, settings);
				const pid = parentId();
				if (pid != null) {
					const p = {};
					p[scope.param] = pid;
					settings.url = appendQueryParams(settings.url, p);
				}
			};
			return;
		}
		const prior = opts.ajax.data;
		opts.ajax.data = function (d) {
			let out = d;
			if (typeof prior === "function") { const r = prior(d); if (r !== undefined) out = r; }
			const pid = parentId();
			if (pid != null) out[scope.param] = pid;
			return out;
		};
	}

	// ==================================================================================================================
	// DOM / JQUERY BINDING LAYER  (thin shim)
	// ==================================================================================================================

	function warn(msg) { if (window.console?.warn) console.warn(msg); }
	function error(msg) { if (window.console?.error) console.error(msg); }

	/**
	 * Builds one icon-only 32px toolbar button under the given `className`.
	 * Deliberately self-contained rather than reusing juneau-ribbon.js's button(...) helper (Design decision #3):
	 * this module's buttons are not RibbonActions and have no built-in-id/symbol-override duality to resolve, so
	 * they resolve their fixed glyph names directly via window.JuneauViews.icons.resolveIcon(...) - the two files
	 * share the icon mechanism without either depending on the other's toolbar-construction logic.  An unknown glyph draws
	 * nothing; the button keeps its aria-label / tooltip, stamped from the label above.
	 */
	function toolbarButton(className, label, iconName, onClick) {
		const b = document.createElement("button");
		b.type = "button";
		b.className = className;
		stampChromeTip(b, label);
		const icons = window.JuneauViews?.icons;
		const markup = icons?.resolveIcon ? icons.resolveIcon(iconName) : null;
		if (markup != null) b.innerHTML = markup;
		b.addEventListener("click", onClick);
		return b;
	}

	/** One paging-ribbon nav segment - see toolbarButton(...). */
	function pagingPillButton(label, iconName, onClick) {
		return toolbarButton("juneau-view-pagingpill-btn", label, iconName, onClick);
	}

	/**
	 * Builds the central "n-n of n" segment of the unified paging ribbon (consolidates
	 * the old standalone page-size <select> INTO this segment rather than keeping it as a separate control).  It
	 * is a WAI-ARIA "menu button": the button's own visible content IS the compact range summary (so it never
	 * shows a redundant "Page size" label), `aria-haspopup="listbox"` + `aria-expanded` mark it as a popup
	 * trigger, and the popup is a `role="listbox"` list with one `role="option"` per `PAGE_SIZE_OPTIONS` entry -
	 * the SAME option set/labels the old <select> offered.  Selecting an option calls the same DataTables
	 * `page.len(n).draw()` API the old <select>'s `change` handler used.
	 *
	 * <p>Keyboard: Enter/Space/ArrowDown on the button opens the popup (focusing its currently-selected option, or
	 * the first one); ArrowUp/ArrowDown move focus between options while open; Enter/Space on a focused option
	 * selects it; Escape closes the popup and returns focus to the button (also true of a plain option click, and
	 * of focus leaving the control entirely).
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function buildPageSizeMenu(ctx) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const wrap = document.createElement("span");
		wrap.className = "juneau-view-pagingpill-menuwrap";

		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-pagingpill-menubtn";
		stampChromeTip(btn, t("juneau.views.rowsPerPage", "Rows per page"));
		btn.setAttribute("aria-haspopup", "listbox");
		btn.setAttribute("aria-expanded", "false");

		const infoEl = document.createElement("span");
		infoEl.className = "juneau-view-pagingpill-info";
		btn.appendChild(infoEl);

		const icons = window.JuneauViews?.icons;
		const caretMarkup = icons?.resolveIcon ? icons.resolveIcon("expand_more_thin") : null;
		const caretEl = document.createElement("span");
		caretEl.className = "juneau-view-pagingpill-caret";
		caretEl.setAttribute("aria-hidden", "true");
		if (caretMarkup != null) caretEl.innerHTML = caretMarkup;
		btn.appendChild(caretEl);

		const menuEl = document.createElement("ul");
		menuEl.className = "juneau-view-pagingpill-menu";
		menuEl.setAttribute("role", "listbox");
		menuEl.hidden = true;

		const options = NS.init.PAGE_SIZE_OPTIONS.map(function (o) {
			const optEl = document.createElement("li");
			optEl.className = "juneau-view-pagingpill-menu-option";
			optEl.setAttribute("role", "option");
			optEl.tabIndex = -1;
			optEl.textContent = o.label;
			optEl.addEventListener("click", function () { selectOption(o.value); });
			menuEl.appendChild(optEl);
			return { value: o.value, el: optEl };
		});

		function indexOfSelected() {
			for (const [i, opt] of options.entries()) if (opt.el.getAttribute("aria-selected") === "true") return i;
			return -1;
		}

		function indexOfFocused() {
			for (const [i, opt] of options.entries()) if (opt.el === document.activeElement) return i;
			return -1;
		}

		function openMenu() {
			menuEl.hidden = false;
			btn.setAttribute("aria-expanded", "true");
			const idx = indexOfSelected();
			options[Math.max(idx, 0)].el.focus();
		}

		function closeMenu(returnFocusToButton) {
			menuEl.hidden = true;
			btn.setAttribute("aria-expanded", "false");
			if (returnFocusToButton) btn.focus();
		}

		function selectOption(value) {
			ctx.dataTable.page.len(value).draw();
			closeMenu(true);
		}

		btn.addEventListener("click", function () {
			if (menuEl.hidden) openMenu(); else closeMenu(false);
		});
		btn.addEventListener("keydown", function (e) {
			if (e.key === "ArrowDown" || e.key === "Enter" || e.key === " ") {
				e.preventDefault();
				openMenu();
			}
		});
		menuEl.addEventListener("keydown", function (e) {
			const idx = indexOfFocused();
			if (e.key === "ArrowDown") {
				e.preventDefault();
				options[(idx + 1) % options.length].el.focus();
			} else if (e.key === "ArrowUp") {
				e.preventDefault();
				options[(idx - 1 + options.length) % options.length].el.focus();
			} else if (e.key === "Enter" || e.key === " ") {
				e.preventDefault();
				if (idx >= 0) selectOption(options[idx].value);
			} else if (e.key === "Escape") {
				e.preventDefault();
				closeMenu(true);
			}
		});
		// Closing on focus-out (rather than only on Escape/selection) covers a mouse click or Tab landing
		// anywhere outside the control - a real menu button must never leave its popup open once focus moves on.
		wrap.addEventListener("focusout", function (e) {
			if (!wrap.contains(e.relatedTarget)) closeMenu(false);
		});

		wrap.appendChild(btn);
		wrap.appendChild(menuEl);

		return {
			el: wrap,
			refresh: function (summaryText, selectedLength) {
				infoEl.textContent = summaryText;
				options.forEach(function (o) {
					o.el.setAttribute("aria-selected", String(o.value) === String(selectedLength) ? "true" : "false");
				});
			}
		};
	}

	/**
	 * Builds the unified paging ribbon - `[First] [Prev] [<range> + page-size menu] [Next] [Last]` - and wires it
	 * to the given DataTables instance.  Called unconditionally from initTable(...) -
	 * every view table gets one, regardless of whether it declares any ribbon actions.  Supersedes BOTH the old
	 * standalone page-size <select> (folded into buildPageSizeMenu's central segment above) AND the old
	 * right-side compact prev/next ribbon (removed entirely) - paging now exists in exactly ONE place.  Returns
	 * the bare pill element only - it no longer touches the DOM itself (buildToolbarRow(...) below owns all
	 * toolbar-row DOM insertion in one place).  There is no native ".dataTables_info"/".dt-info" node to move -
	 * buildOptions(...) sets `info: false`, so DataTables never creates that node in the first place.
	 */
	function buildPagingPill(_viewDef, ctx) {
		const pill = document.createElement("div");
		pill.className = "juneau-view-pagingpill";
		pill.dataset.testid = "paging";

		// draw() defaults to resetPaging=true (DataTables 2.1.8), which would jump back to page 0 after
		// an explicit page("next") / first / previous / last.  false holds the page those calls just set.
		const firstBtn = pagingPillButton(t("juneau.views.firstPage", "First page"), "first_page_thin", function () { ctx.dataTable.page("first").draw(false); });
		const prevBtn = pagingPillButton(t("juneau.views.previousPage", "Previous page"), "chevron_left_thin", function () { ctx.dataTable.page("previous").draw(false); });
		const sizeMenu = buildPageSizeMenu(ctx);
		const nextBtn = pagingPillButton(t("juneau.views.nextPage", "Next page"), "chevron_right_thin", function () { ctx.dataTable.page("next").draw(false); });
		const lastBtn = pagingPillButton(t("juneau.views.lastPage", "Last page"), "last_page_thin", function () { ctx.dataTable.page("last").draw(false); });
		pill.appendChild(firstBtn);
		pill.appendChild(prevBtn);
		pill.appendChild(sizeMenu.el);
		pill.appendChild(nextBtn);
		pill.appendChild(lastBtn);

		function refreshPillState() {
			// A table torn down by an Apply rebuild keeps this draw.dt handler bound to the (reused) <table> element,
			// and the REBUILT DataTable's first synchronous draw fires it before ctx.dataTable is reassigned (client
			// mode) - so the live reference can be transiently null.  Nothing to refresh then: the rebuilt table's
			// own pill wires itself.
			if (!ctx.dataTable) return;
			const info = ctx.dataTable.page.info();
			const st = pillState(info, ctx.dataTable.page.len());
			firstBtn.disabled = st.firstDisabled;
			prevBtn.disabled = st.prevDisabled;
			nextBtn.disabled = st.nextDisabled;
			lastBtn.disabled = st.lastDisabled;
			sizeMenu.refresh(pagingSummaryText(info), st.selectedLength);
		}
		// Guard against a nested table's draw.dt bubbling up the DOM to this parent-table handler (a nested
		// DataTable lives inside the parent's expanded child row): only this table's own draw refreshes its pill.
		ctx.dataTable.on("draw.dt", function (e) { if (e && e.target !== ctx.table) { return; } refreshPillState(); });
		refreshPillState();   // correct initial disabled state before the first draw.dt fires

		return pill;
	}

	/**
	 * Header sort + per-column search icons.  DataTables sorts on a click anywhere in the
	 * {@code th}; we capture-stop that unless the click is on the sort control ({@code span.dt-column-order}
	 * or a DT1 fallback {@code .juneau-view-col-sort-icon}).  Searchable columns get a Juneau {@code search}
	 * glyph that opens a small popover (drawn in-house, not a copy of any third-party icon).  Idempotent per header cell.
	 */
	function wireHeaderSortSearch(table, ctx) {
		if (!table || !ctx?.dataTable) return;
		if (table.dataset.juneauHeaderSortSearch === "1") return;
		table.dataset.juneauHeaderSortSearch = "1";
		table.addEventListener("click", function (e) {
			if (!isOwnTableEvent(table, e)) return;
			const closest = e.target?.closest;
			if (!closest) return;
			const th = closest.call(e.target, "thead tr:first-child th, thead tr:first-child td");
			if (!th || !table.contains(th)) return;
			if (th.classList.contains("juneau-view-select-th")
				|| th.classList.contains("juneau-view-detail-th")
				|| th.classList.contains("juneau-view-actions-th")) return;
			if (closest.call(e.target, "input, button, a, .juneau-view-col-search-icon, .juneau-view-col-sort-icon, span.dt-column-order")) {
				// Any sort-control click (plain or Shift) is announced once the order changes.
				if (closest.call(e.target, "span.dt-column-order, .juneau-view-col-sort-icon")) {
					ctx._sortAnnounce = true;
				}
				if (e.shiftKey) {
					guardShiftSort(table, ctx, e, th);
				}
				return;
			}
			e.stopImmediatePropagation();
			e.preventDefault();
		}, true);
		table.addEventListener("keydown", function (e) {
			if (e.key !== "Enter" && e.key !== " " && e.key !== "Spacebar") return;
			if (!isOwnTableEvent(table, e)) return;
			const th = e.target.closest?.("thead tr:first-child th, thead tr:first-child td");
			if (!th || !table.contains(th)) return;
			if (e.target.closest("input, button, a, .juneau-view-col-search-icon, .juneau-view-col-sort-icon, span.dt-column-order"))
				return;
			e.stopImmediatePropagation();
			e.preventDefault();
		}, true);
		ctx.dataTable.columns().every(function () {
			const col = this; // NOSONAR javascript:S7740 -- DataTables columns().every() binds `this` to the column API; an arrow function cannot receive it
			const header = typeof col.header === "function" ? col.header() : null;
			if (!header) return;
			const def = (ctx.optsColumns || [])[col.index()];
			const isSynthetic = def?.data == null;
			const hidden = def?.visible === false;
			if (hidden) return;
			if (!isSynthetic && def.orderable !== false)
				ensureHeaderSortControl(header, col, ctx.dataTable, ctx, table);
			if (!isSynthetic && def.searchable !== false)
				renderHeaderSearchIcon(header, col, ctx, table);
		});
		wireSortChain(table, ctx);
	}

	/** The sort-key limit a view declares, quietly: its valid {@code maxSortKeys}, otherwise the shared cap. */
	function viewSortLimit(viewDef) {
		const cap = Number(NS.urlState?.MAX_SORT_KEYS) || DEFAULT_MAX_SORT_KEYS;
		const v = viewDef?.maxSortKeys;
		return Number.isInteger(v) && v >= 1 && v <= cap ? v : cap;
	}

	/**
	 * The most sort keys a viewer may stack on {@code ctx}'s table: the card's {@code maxSortKeys} when it is a whole
	 * number from 1 to the shared cap, otherwise the shared cap (the URL-state module's limit, 8).  A bad value is
	 * logged once (E-JS-135) and ignored.
	 */
	function sortKeyLimit(ctx) {
		const cap = Number(NS.urlState?.MAX_SORT_KEYS) || DEFAULT_MAX_SORT_KEYS;
		const v = ctx?.viewDef?.maxSortKeys;
		if (v == null) {
			return cap;
		}
		if (Number.isInteger(v) && v >= 1 && v <= cap) {
			return v;
		}
		if (!ctx._sortLimitWarned) {
			ctx._sortLimitWarned = true;
			console.warn("[juneau-views] " + SORT_LIMIT_ERROR + ": maxSortKeys '" + v + "' is not a whole number from 1 to " + cap + "; using " + cap);
		}
		return cap;
	}

	/**
	 * The sort keys that are really in force.  DataTables 2 keeps a key whose Shift-click cycle reached "none" in
	 * {@code order()} with an empty direction (it sorts nothing); that is not a position in the chain.
	 */
	function activeSortKeys(dt) {
		return (dt.order() || []).filter(function (k) { return k?.[1]; });
	}

	/** The data-column index a header cell sorts, or -1. */
	function sortColumnIndex(th, ctx) {
		const raw = th?.getAttribute?.("data-dt-column");
		if (raw != null && raw !== "" && Number.isInteger(Number(raw))) {
			return Number(raw);
		}
		try {
			const i = ctx?.dataTable?.column?.(th)?.index?.();
			return Number.isInteger(i) ? i : -1;
		} catch (e) { return -1; } // NOSONAR javascript:S2486 -- an unresolvable header simply is not a sort target
	}

	/**
	 * Runs ahead of DataTables' own handler for a Shift-click on a DT2 sort control.  With a limit of 1 the click is
	 * replayed as a plain click (Shift adds nothing).  At the limit, a Shift-click that would ADD a key is swallowed and
	 * announced.  Otherwise the click is swallowed and applied here with the shared cycle (ascending, descending, then
	 * removed), because DataTables 2's own Shift-click cycle leaves an empty placeholder key behind that needs one more
	 * click to clear; the order change is then announced.
	 */
	function guardShiftSort(table, ctx, e, th) {
		const dt = ctx?.dataTable;
		if (!dt || typeof dt.order !== "function") {
			return;
		}
		const sortCtl = e.target.closest?.("span.dt-column-order, .juneau-view-col-sort-icon");
		if (!sortCtl || sortCtl.dataset?.juneauSortOwn === "1") {
			return; // the DT1 control handles Shift itself
		}
		const limit = sortKeyLimit(ctx);
		if (limit <= 1) {
			e.stopImmediatePropagation();
			e.preventDefault();
			sortCtl.dispatchEvent(new window.MouseEvent("click", { bubbles: true, cancelable: true, shiftKey: false }));
			return;
		}
		const idx = sortColumnIndex(th, ctx);
		const current = activeSortKeys(dt);
		const present = current.some(function (k) { return k[0] === idx; });
		if (!present && current.length >= limit) {
			e.stopImmediatePropagation();
			e.preventDefault();
			ctx._sortAnnounce = false;
			announce(table, ANNOUNCE.sortLimit(limit));
			return;
		}
		if (idx < 0) {
			return;
		}
		e.stopImmediatePropagation();
		e.preventDefault();
		ctx._sortAnnounce = true;
		cycleColumnOrder(dt, idx, true, limit);
	}

	/** The title text of column {@code idx} for sort names and announcements. */
	function sortColumnName(ctx, idx) {
		const dt = ctx.dataTable;
		let header = null;
		try { header = dt.column(idx).header(); } catch (e) { /* column gone */ } // NOSONAR javascript:S2486 -- best-effort lookup; the options fall-back below covers it
		const titleText = header?.querySelector?.(".dt-column-title")?.textContent?.trim();
		if (titleText) {
			return titleText;
		}
		const def = (ctx.optsColumns || [])[idx];
		return String(def?.title ?? def?.data ?? t("juneau.views.columnFallback", "column"));
	}

	/**
	 * Brings every sort affordance in line with the live order: position numerals (only with 2+ keys), {@code aria-sort}
	 * on every visible sorted header, and each control's accessible name and hint.  Hidden sorted columns keep their
	 * place in the numbering and are counted in the announcement.  Announces only after a Shift-driven change.
	 */
	function refreshSortChain(table, ctx) {
		const dt = ctx?.dataTable;
		if (!dt || typeof dt.order !== "function" || typeof dt.columns !== "function") {
			return;
		}
		const order = activeSortKeys(dt);
		const total = order.length;
		const limit = sortKeyLimit(ctx);
		let hidden = 0;
		const parts = [];
		order.forEach(function (k) {
			let visible = true;
			try { visible = dt.column(k[0]).visible(); } catch (e) { /* column gone */ } // NOSONAR javascript:S2486 -- an unknown column counts as visible
			if (visible) {
				parts.push(sortColumnName(ctx, k[0]) + " " + (k[1] === "desc" ? "descending" : "ascending"));
			} else {
				hidden++;
			}
		});
		dt.columns().every(function () { // NOSONAR javascript:S3776 - one flat pass over a column header: the add, flip, remove and limit branches read best together
			const col = this; // NOSONAR javascript:S7740 -- DataTables columns().every() binds `this` to the column API
			const th = typeof col.header === "function" ? col.header() : null;
			if (!th?.querySelector) {
				return;
			}
			const idx = col.index();
			const pos = order.findIndex(function (k) { return k?.[0] === idx; });
			if (pos >= 0 && total > 1) {
				th.dataset.sortPos = String(pos + 1);
				th.dataset.sortTotal = String(total);
			} else {
				delete th.dataset.sortPos;
				delete th.dataset.sortTotal;
			}
			const flex = th.querySelector("div.dt-column-header") || th;
			const ctl = th.querySelector("span.dt-column-order");
			let numeral = th.querySelector("." + SORT_POS_CLASS);
			if (pos >= 0 && total > 1 && ctl) {
				if (!numeral) {
					numeral = document.createElement("span");
					numeral.className = SORT_POS_CLASS;
					numeral.setAttribute("aria-hidden", "true");
					flex.insertBefore(numeral, ctl.nextSibling); // NOSONAR javascript:S7768 -- the Node test-harness DOM shim implements insertBefore/appendChild only
				}
				numeral.textContent = String(pos + 1);
			} else if (numeral) {
				numeral.remove();
			}
			if (pos >= 0) {
				th.setAttribute("aria-sort", order[pos][1] === "desc" ? "descending" : "ascending");
				th.dataset.juneauAriaSort = "1";
			} else if (th.dataset.juneauAriaSort === "1") {
				th.removeAttribute("aria-sort");
				delete th.dataset.juneauAriaSort;
			}
			if (ctl) {
				const name = th.querySelector(".dt-column-title")?.textContent?.trim() || t("juneau.views.columnFallback", "column");
				let label = t("juneau.views.sortBy", "Sort {column}", { column: name });
				if (pos >= 0) {
					const desc = order[pos][1] === "desc";
					const ofTotal = total > 1;
					const sortParams = { column: name, position: pos + 1, total: total };
					if (ofTotal) {
						label = desc
							? t("juneau.views.sortByDescPos", "Sort {column}, descending, position {position} of {total}", sortParams)
							: t("juneau.views.sortByAscPos", "Sort {column}, ascending, position {position} of {total}", sortParams);
					} else {
						label = desc
							? t("juneau.views.sortByDesc", "Sort {column}, descending", sortParams)
							: t("juneau.views.sortByAsc", "Sort {column}, ascending", sortParams);
					}
				}
				ctl.setAttribute("aria-label", label);
				if (limit > 1) {
					ctl.setAttribute("title", SORT_HINT());
				} else {
					ctl.removeAttribute("title");
				}
			}
		});
		if (ctx._sortAnnounce) {
			ctx._sortAnnounce = false;
			if (total > 0) {
				announce(table, ANNOUNCE.sortedBy(parts, hidden));
			}
		}
	}

	/** Refreshes the sort affordances now and after every order or draw change of this table's own DataTable. */
	function wireSortChain(table, ctx) {
		const dt = ctx.dataTable;
		if (typeof dt.on === "function" && ctx._sortChainFor !== dt) {
			ctx._sortChainFor = dt;
			const onChange = function (e) {
				if (e?.target && e.target !== table) {
					return;
				}
				refreshSortChain(table, ctx);
			};
			dt.on("order.dt", onChange);
			dt.on("draw.dt", onChange);
		}
		refreshSortChain(table, ctx);
	}

	/** DT2 already emits {@code span.dt-column-order}; DT1 does not, so inject a Juneau sort control. */
	function ensureHeaderSortControl(header, col, dt, ctx, table) {
		const flex = header.querySelector("div.dt-column-header") || header;
		let orderSpan = header.querySelector("span.dt-column-order");
		if (!orderSpan) {
			orderSpan = document.createElement("span");
			orderSpan.className = "dt-column-order juneau-view-col-sort-icon";
			flex.appendChild(orderSpan);
			orderSpan.dataset.juneauSortOwn = "1";
			orderSpan.addEventListener("click", function (e) {
				e.stopPropagation();
				const limit = ctx ? sortKeyLimit(ctx) : DEFAULT_MAX_SORT_KEYS;
				const additive = !!e.shiftKey && limit > 1;
				// Set before the cycle: the draw it triggers runs synchronously and is what consumes the flag.
				if (ctx) {
					ctx._sortAnnounce = true;
				}
				if (!cycleColumnOrder(dt, col.index(), additive, limit)) {
					if (ctx) {
						ctx._sortAnnounce = false;
					}
					if (table) {
						announce(table, ANNOUNCE.sortLimit(limit));
					}
				}
			});
		}
		// Header order is label, search icon, sort control: the sort control is last (right-aligned), so keep
		// DT2's order span (which it appends after the title) at the end of the flex row.
		if (flex.lastChild !== orderSpan) flex.appendChild(orderSpan);
		orderSpan.classList.add("juneau-view-col-sort-icon");
		if (!orderSpan.querySelector("svg")) {
			const markup = window.JuneauViews?.icons?.resolveIcon?.("sort");
			if (markup) orderSpan.insertAdjacentHTML("afterbegin", markup);
		}
		if (!orderSpan.getAttribute("role")) orderSpan.setAttribute("role", "button");
		orderSpan.setAttribute("tabindex", "0");
		const title = header.querySelector(".dt-column-title");
		const name = title?.textContent.trim() || t("juneau.views.columnFallback", "column");
		orderSpan.setAttribute("aria-label", t("juneau.views.sortBy", "Sort {column}", { column: name }));
		if (!orderSpan.dataset.juneauSortKey) {
			orderSpan.dataset.juneauSortKey = "1";
			orderSpan.addEventListener("keydown", function (e) {
				if (e.key !== "Enter" && e.key !== " " && e.key !== "Spacebar") return;
				e.preventDefault();
				e.stopPropagation();
				// A synthetic click carries the Shift state, so Shift+Enter / Shift+Space reaches DataTables (or the
				// DT1 control above) as the additive sort a Shift-click is.
				orderSpan.dispatchEvent(new window.MouseEvent("click", { bubbles: true, cancelable: true, shiftKey: !!e.shiftKey }));
			});
		}
	}

	/**
	 * Cycles the sort of column {@code idx}.  Plain (the default): replaces the order with this one column, ascending,
	 * then descending, then none.  {@code additive} (Shift): adds the column as the lowest-priority key ascending, or
	 * cycles an existing key ascending, then descending, then removes it (a sole key goes back to ascending instead).
	 * Mirrors DataTables 2's Shift-click so both generations behave alike.  Returns {@code false} only when an
	 * additive add is refused because the order already holds {@code max} keys (the order is left alone).
	 */
	function cycleColumnOrder(dt, idx, additive, max) { // NOSONAR javascript:S3776 - one decision table over the DataTables order states, kept in one place
		if (!dt || typeof dt.order !== "function") {
			return false;
		}
		const current = activeSortKeys(dt);
		let pos = -1;
		for (let i = 0; i < current.length; i++) {
			if (current[i]?.[0] === idx) { pos = i; break; }
		}
		const dir = pos >= 0 ? current[pos][1] : null;
		if (!additive) {
			if (dir === "asc") {
				dt.order([[idx, "desc"]]).draw();
			} else if (dir === "desc") {
				dt.order([]).draw();
			} else {
				dt.order([[idx, "asc"]]).draw();
			}
			return true;
		}
		const next = current.map(function (k) { return [k[0], k[1]]; });
		if (pos < 0) {
			if (next.length >= (max || DEFAULT_MAX_SORT_KEYS)) {
				return false;
			}
			next.push([idx, "asc"]);
		} else if (dir === "asc") {
			next[pos][1] = "desc";
		} else if (next.length === 1) {
			next[0][1] = "asc";
		} else {
			next.splice(pos, 1);
		}
		dt.order(next).draw();
		return true;
	}

	function renderHeaderSearchIcon(header, col, ctx, table) {
		if (header.querySelector(".juneau-view-col-search-icon")) return;
		const flex = header.querySelector("div.dt-column-header") || header;
		const icon = document.createElement("span");
		icon.className = "juneau-view-col-search-icon";
		icon.setAttribute("role", "button");
		icon.setAttribute("tabindex", "0");
		icon.setAttribute("aria-label", t("juneau.views.searchThisColumn", "Search this column"));
		icon.dataset.testid = "col-search-icon";
		const markup = window.JuneauViews?.icons?.resolveIcon?.("search");
		if (markup) icon.innerHTML = markup;
		// The magnifying glass sits just left of the sort control, after the title.  With no sort control on the
		// column it becomes the last control instead.
		const orderSpan = flex.querySelector("span.dt-column-order");
		if (orderSpan) flex.insertBefore(icon, orderSpan); else flex.appendChild(icon); // NOSONAR javascript:S7768 - a Java test pins this call text
		// Reflect an already-applied filter (e.g. one restored from saved state or the URL) with the active class.
		const current = getColumnExpr(ctx, col);
		if (current) icon.classList.add("is-active");
		const open = function (e) {
			if (e) { e.preventDefault(); e.stopPropagation(); }
			openColumnSearchPopover(icon, col, ctx, table);
		};
		icon.addEventListener("click", open);
		icon.addEventListener("keydown", function (e) {
			if (e.key !== "Enter" && e.key !== " " && e.key !== "Spacebar") return;
			open(e);
		});
	}

	function closeColumnSearchPopover(ctx) {
		const el = ctx?._colSearchPopover;
		if (!el) return;
		if (ctx) ctx._colSearchPopover = null;
		popLayer(el);
	}

	/**
	 * The per-column {@code search} block ({@code {type, operators}}) the server emitted into VIEW_META for the
	 * column {@code col} maps to, or {@code null} when the column shipped no search metadata.  Resolved by matching
	 * the DataTables column's {@code data} name (from {@code ctx.optsColumns}) against the sidecar catalog
	 * ({@code ctx.viewDef.columns}) - the catalog, not {@code optsColumns}, is where CardEnvelope writes the block.
	 */
	function columnSearchMeta(ctx, col) {
		const def = (ctx?.optsColumns || [])[col.index()];
		const dataName = def?.data != null ? String(def.data) : null;
		if (dataName == null) return null;
		const cols = ctx?.viewDef?.columns || [];
		for (const c of cols) {
			if (c?.data != null && String(c.data) === dataName) return c.search || null;
		}
		return null;
	}

	// ---------------------------------------------------------------------------------------------------------------
	// Client-filtered column-search DSL.  On a table DataTables filters itself (dataMode:'client', or
	// inline `rows`), a column carrying `search` metadata keeps its expression in a per-table store
	// (`ctx._colExprs[data]`) and filters through ONE `column().search.fixed("juneau-dsl", fn)` predicate built from
	// `JuneauViews.search.compile(...)` - the same engine and server-parity semantics as BeanQuery's InMemoryMatch.
	// `col.search()` then stays "", so DataTables' native smart-substring match never sees the expression.  Server
	// mode, columns without metadata, and DataTables builds without `search.fixed` (DT1) keep native `col.search()`
	// byte-for-byte.  Every read/write of a column's expression goes through getColumnExpr/setColumnExpr.
	// ---------------------------------------------------------------------------------------------------------------

	/** The `search.fixed` name the client-mode DSL predicate is installed under on each column. */
	const DSL_FIXED_SEARCH = "juneau-dsl";

	/**
	 * Whether DataTables filters this table's rows itself (no server round trip): recorded as {@code !opts.serverSide}
	 * by constructTable, which covers inline-`rows` tables (forced client-side) as well as {@code dataMode:'client'};
	 * before construction it falls back to the view's {@code dataMode}.
	 */
	function isClientFiltered(ctx) {
		if (typeof ctx?.clientFiltered === "boolean") return ctx.clientFiltered;
		return ctx?.viewDef?.dataMode !== "server";
	}

	/** Whether the column's own `search.operators` list offers `$regex` (so a shared link cannot smuggle one in). */
	function columnAllowsRegex(meta) {
		return Array.isArray(meta?.operators) && meta.operators.some(function (o) { return o?.name === "$regex"; });
	}

	/**
	 * The DSL routing info for {@code col} - {@code {meta, type, data}} - when its expression must be evaluated by the
	 * client-side engine, else {@code null} (native {@code col.search()}): the table is client-filtered, the engine is
	 * loaded, the column shipped `search` metadata with a known type, and DataTables supports {@code search.fixed}.
	 */
	function dslColumnInfo(ctx, col) {
		if (!col || !isClientFiltered(ctx)) return null;
		const S = NS.search;
		if (!S || typeof S.compile !== "function") return null;
		if (typeof col.search !== "function" || typeof col.search.fixed !== "function") return null;
		const meta = columnSearchMeta(ctx, col);
		if (!meta) return null;
		const type = S.SearchType?.fromWire ? S.SearchType.fromWire(meta.type) : null;
		if (!type) return null;
		const def = typeof col.index === "function" ? (ctx.optsColumns || [])[col.index()] : null;
		if (def?.data == null) return null;
		return { meta: meta, type: type, data: String(def.data), labels: def.juneauPillLabels || null };
	}

	/**
	 * The signed-in viewer's identity - the page fact {@code facts.viewer.id} - that the {@code $me} filter token
	 * resolves to, or {@code null} when the page declares none.
	 */
	function viewerId() {
		const id = pageFacts()?.viewer?.id;
		return id == null || String(id).trim() === "" ? null : String(id);
	}

	/**
	 * Compiles {@code raw} for a DSL column with the server's strict rules, against the page's custom-operator
	 * registry and the column's own `$regex` allowance.  A `custom:true` operator the column advertises
	 * with no registered client predicate is rejected, and warned about once per name.
	 */
	function compileColumnExpr(_ctx, info, raw) {
		const c = NS.search.compile(translatePillLabels(raw, info.labels), info.type, { column: info.data, allowRegex: columnAllowsRegex(info.meta), viewer: viewerId() });
		if (!c.ok && c.error?.code === "UNKNOWN_OPERATOR") warnUnregisteredCustoms(info.meta);
		return c;
	}

	const warnedCustomOperators = {};

	function warnUnregisteredCustoms(meta) {
		(meta?.operators || []).forEach(function (o) {
			if (!o?.custom || !o.name || warnedCustomOperators[o.name]) return;
			if (typeof NS.search?.hasCustom === "function" && NS.search.hasCustom(o.name)) return;
			warnedCustomOperators[o.name] = true;
			warn("Juneau view: custom search operator '" + o.name + "' has no client-side predicate - register one with "
				+ "JuneauViews.search.registerCustom(...) to use it on a client-filtered table.");
		});
	}

	/**
	 * A raw-cell reader for column {@code data}, built once per expression: DataTables' own {@code util.get} (dotted
	 * paths) when available, else a plain dotted-path walk.  Reads the row's RAW value, never the rendered/stringified
	 * search data, so the engine sees exactly what the server's InMemoryMatch sees.
	 */
	function rawCellGetter(data) {
		const util = window.jQuery?.fn?.dataTable?.util;
		if (util && typeof util.get === "function") {
			try { return util.get(data); } catch (e) { /* fall through to the dotted-path walk */ } // NOSONAR javascript:S2486 -- documented fallback
		}
		const parts = String(data).split(".");
		return function (row) {
			let v = row;
			for (const p of parts) {
				if (v == null) return undefined;
				v = v[p];
			}
			return v;
		};
	}

	/** The expression currently applied to {@code col}: the per-table store for a DSL column, else {@code col.search()}. */
	function getColumnExpr(ctx, col) {
		const info = dslColumnInfo(ctx, col);
		if (info) {
			const store = ctx._colExprs;
			return store && Object.hasOwn(store, info.data) ? String(store[info.data]) : "";
		}
		return (typeof col?.search === "function" ? col.search() : "") || "";
	}

	/**
	 * Applies {@code expr} to {@code col} WITHOUT drawing.  Returns {@code {ok, error, api}}: {@code api} is the
	 * DataTables chain to {@code draw()} on success.  A DSL column installs (or, for a blank expression, removes) its
	 * {@code search.fixed} predicate and records the expression in {@code ctx._colExprs}; an expression that fails
	 * strict validation is NOT installed ({@code ok:false}, the coded {@code error} explaining why) and the
	 * previously applied filter stays.  Any other column delegates to native {@code col.search(expr)} unchanged.
	 */
	function setColumnExpr(ctx, col, expr) {
		const value = expr == null ? "" : String(expr);
		const info = dslColumnInfo(ctx, col);
		if (!info) return { ok: true, error: null, api: col.search(value) };
		const c = compileColumnExpr(ctx, info, value);
		if (!c.ok) return { ok: false, error: c.error, incomplete: c.incomplete, api: null };
		ctx._colExprs = ctx._colExprs || {};
		if (c.empty) {
			delete ctx._colExprs[info.data];
			return { ok: true, error: null, api: col.search.fixed(DSL_FIXED_SEARCH, null) };
		}
		ctx._colExprs[info.data] = c.raw;
		// one "now" per filter pass, so a relative window such as $gte(-24h) is stable across every row of a draw;
		// refreshed here and on each data reload (xhr.dt, wired in constructTable).
		ctx._searchNow = Date.now();
		const get = rawCellGetter(info.data);
		const fn = function (cellData, rowData) {
			const cell = rowData != null && typeof rowData === "object" ? get(rowData) : cellData;
			return c.test(cell, ctx._searchNow);
		};
		return { ok: true, error: null, api: col.search.fixed(DSL_FIXED_SEARCH, fn) };
	}

	/** Draws after setColumnExpr: the returned chain when it can draw, else the whole table. */
	function drawColumnExpr(ctx, result) {
		if (result?.api && typeof result.api.draw === "function") result.api.draw();
		else if (typeof ctx?.dataTable?.draw === "function") ctx.dataTable.draw();
	}

	// A "$name" that is invoked as a function ("$name(...)").  Anchored on the following "(" so a literal "$5"
	// inside an argument is not mistaken for an operator when checking membership in the column's effective set.
	const COL_SEARCH_OP_RE = /\$[A-Za-z]\w*(?=\s*\()/g;

	/** Every operator "$name" invoked in a raw expression. */
	function usedOperatorNames(raw) {
		const out = [];
		let m;
		COL_SEARCH_OP_RE.lastIndex = 0;
		while ((m = COL_SEARCH_OP_RE.exec(raw)) !== null) out.push(m[0]);
		return out;
	}

	/**
	 * Classifies a draft column-search string against the column's metadata and the JuneauViews.search engine. Returns
	 * {@code {trimmed, dollar, empty, incomplete, rejected}}: {@code dollar} = a leading
	 * {@code $} expression (commit deferred to Enter/Apply); {@code rejected} = an unparseable expression OR one
	 * naming an operator not on the column's effective set (a reject, not a silent rewrite); {@code
	 * incomplete} = a still-being-typed {@code $} draft that must not touch the grid.
	 *
	 * <p>
	 * {@code strict} (optional) is a {@code function (trimmed) -> JuneauViews.search.compile(...)
	 * result} for a client-filtered DSL column: an expression that parses but that the server would reject
	 * (unknown/unregistered operator, wrong arity, operator on the wrong type, bad typed value, disallowed or
	 * over-length {@code $regex}) is then {@code rejected} too, with the engine's coded error in {@code error}.
	 */
	function evaluateColumnSearchDraft(raw, meta, search, strict) {
		const trimmed = (raw || "").trim();
		const dollar = trimmed.charAt(0) === "$";
		// A viewer token is resolved before the draft is classified, so "$eq($me)" reads as a finished expression; with
		// no viewer on the page it is rejected here, with the reason, instead of waiting for the server to refuse it.
		let probe = trimmed;
		let rejected = false;
		let error = null;
		let noViewer = false;
		if (typeof search?.resolveViewer === "function") {
			try { probe = search.resolveViewer(trimmed, viewerId()); } catch (e) { rejected = true; noViewer = true; error = e; } // NOSONAR javascript:S2486 -- the coded error is the reported outcome
		}
		const desc = search && typeof search.parse === "function" ? search.parse(probe) : null;
		rejected = rejected || !!desc?.invalid;
		if (dollar && meta && Array.isArray(meta.operators)) {
			const allowed = {};
			meta.operators.forEach(function (o) { if (o?.name) allowed[o.name] = true; });
			usedOperatorNames(trimmed).forEach(function (n) { if (!allowed[n]) rejected = true; });
		}
		if (!rejected && !desc?.incomplete && trimmed !== "" && typeof strict === "function") {
			const c = strict(trimmed);
			if (c && !c.ok && !c.incomplete) {
				rejected = true;
				error = c.error || null;
			}
		}
		return {
			trimmed: trimmed,
			dollar: dollar,
			empty: trimmed === "",
			incomplete: !noViewer && !!desc?.incomplete,
			rejected: rejected,
			error: error
		};
	}

	/**
	 * Resolves the help text shown for one operator row of the column-search popover.  Server metadata wins (custom
	 * operators always carry help); built-ins fall back to juneau-search.js.  An operator with neither is a contract
	 * break, so it is reported and renders an empty description.
	 *
	 * @param {{name: string, help?: string}} o operator metadata from the column's search block.
	 * @param {?Object} search the juneau-search.js namespace, or null when it is not loaded.
	 * @returns {string}
	 * @example
	 *   operatorHelpText({ name: "$near", help: "Within N units." }, search);  // "Within N units."
	 *   operatorHelpText({ name: "$eq" }, search);                              // juneau-search.js text for $eq
	 */
	function operatorHelpText(o, search) {
		if (o.help != null && String(o.help) !== "") return String(o.help);
		const builtin = search?.SearchOperators?.help?.(o.name);
		if (builtin) return builtin;
		error("column-search popover: no help text for search operator '" + o.name + "'. Custom operators must set help; built-ins need juneau-search.js loaded.");
		return "";
	}

	/**
	 * Worked examples shown in the column-search popover, keyed by the column's search type.  An example is
	 * offered only when every `$operator` it uses is in the column's effective operator set.
	 */
	const COLUMN_SEARCH_EXAMPLES = {
		text: ["err", "$or($eq(OPEN),$eq(CLOSED))"],
		id: ["err", "$or($eq(OPEN),$eq(CLOSED))"],
		numeric: ["$between(1, 100)", "$and($gt(1),$lt(9))"],
		version: ["$prefix(2.1)", "$not($eq(1.0))"],
		timestamp: ["$gt(2026-01-01)", "$between(2026-01-01, 2026-06-30)"],
		enum: ["$eq(OPEN)", "$in(OPEN, CLOSED)"],
		boolean: ["$eq(true)"]
	};

	/** The catalogued examples for `type` that the operator list `operators` can run (possibly empty). */
	function columnSearchExamplesFor(type, operators) {
		const names = new Set((operators || []).map(function (o) { return o?.name; }));
		return (COLUMN_SEARCH_EXAMPLES[type] || []).filter(function (ex) {
			return (ex.match(/\$[a-z]+/g) || []).every(function (n) { return names.has(n); });
		});
	}

	/** Whether a column-search help URL is an absolute http(s) URL or a root-relative path that is safe to link. */
	function isSafeColumnSearchHelpUrl(url) {
		return typeof url === "string" && /^(https?:\/\/|\/)/i.test(url) && isSafeMarkdownHref(url);
	}

	/** Bare-value help per search type, for columns that shipped no search block (the server's wording). */
	const COLUMN_SEARCH_BARE_HELP = {
		get text() { return t("juneau.views.bareHelp.text", "Matches any value containing this text (case-insensitive). Use $eq(...) for an exact, case-sensitive match."); },
		get numeric() { return t("juneau.views.bareHelp.numeric", "Matches a number exactly. Use $gt / $gte / $lt / $lte / $between for a range."); },
		get timestamp() { return t("juneau.views.bareHelp.timestamp", "Matches an exact instant; a bare date means UTC midnight exactly, so for a whole day use $between(d, d+1)."); },
		get boolean() { return t("juneau.views.bareHelp.boolean", "Matches true or false exactly."); }
	};

	/**
	 * The help-only search block for a column that shipped none: its type is read from the column's render id
	 * (date-like renders are timestamps, {@code decimal} is numeric, {@code bool} is boolean, else text) and its
	 * operators are the built-ins for that type.  Display only - what a commit does is unchanged.
	 */
	function fallbackSearchMeta(ctx, col, search) {
		const forType = search?.SearchOperators?.forType;
		if (typeof forType !== "function") return null;
		const def = (ctx?.optsColumns || [])[col.index()];
		const dataName = def?.data != null ? String(def.data) : null;
		const cat = (ctx?.viewDef?.columns || []).find(function (c) { return c?.data != null && String(c.data) === dataName; });
		const render = String(cat?.render ?? "");
		let type = "text";
		if (/^(date|datetime|ts-zulu)\b/.test(render)) type = "timestamp";
		else if (/^decimal\b/.test(render)) type = "numeric";
		else if (/^bool\b/.test(render)) type = "boolean";
		const operators = forType.call(search.SearchOperators, type).map(function (o) {
			return { name: o.name, minArgs: o.minArgs, maxArgs: o.maxArgs, combinator: o.combinator, custom: false };
		});
		return { type: type, operators: operators, bareHelp: COLUMN_SEARCH_BARE_HELP[type] };
	}

	/** Builds one footer button of the column-search popover. */
	function columnSearchButton(suffix, label, primary) {
		const b = document.createElement("button");
		b.type = "button";
		b.className = "juneau-view-col-search-popover-" + suffix + " jc-btn" + (primary ? " jc-btn-primary" : "");
		b.textContent = label;
		return b;
	}

	function openColumnSearchPopover(iconEl, col, ctx, table) { // NOSONAR javascript:S3776 -- one popover assembled in reading order; splitting it would scatter the DOM layout
		closeColumnSearchPopover(ctx);
		const header = typeof col.header === "function" ? col.header() : iconEl.closest("th,td");
		const titleEl = header?.querySelector(".dt-column-title");
		const title = titleEl?.textContent.trim() || t("juneau.views.columnFallbackTitle", "Column");
		const current = getColumnExpr(ctx, col);
		const meta = columnSearchMeta(ctx, col);
		const search = window.JuneauViews?.search;
		// Help is shown for every column; one with no search block gets the built-ins for its inferred type.
		const helpMeta = meta || fallbackSearchMeta(ctx, col, search);
		// Client-filtered DSL column: commits go through the strict server-parity gate.
		const dsl = dslColumnInfo(ctx, col);
		const strict = dsl ? function (t) { return compileColumnExpr(ctx, dsl, t); } : null;
		const el = document.createElement("div");
		el.className = "juneau-view-col-search-popover";
		el.setAttribute("role", "dialog");
		el.setAttribute("aria-label", t("juneau.views.searchColumn", "Search {column}", { column: title }));
		const heading = document.createElement("div");
		heading.className = "juneau-view-col-search-popover-title";
		heading.textContent = title;
		const input = document.createElement("input");
		input.type = "text";
		input.className = "juneau-view-col-search-popover-input";
		input.setAttribute("aria-label", t("juneau.views.searchColumn", "Search {column}", { column: title }));
		input.value = current;
		const status = document.createElement("div");
		status.className = "juneau-view-col-search-popover-status";
		status.setAttribute("role", "status");
		status.setAttribute("aria-live", "polite");
		el.appendChild(heading);
		el.appendChild(input);
		if (helpMeta?.type) {
			const typeLine = document.createElement("div");
			typeLine.className = "juneau-view-col-search-popover-type";
			typeLine.textContent = t("juneau.views.columnType", "Type: {type}", { type: String(helpMeta.type).toUpperCase() });
			el.appendChild(typeLine);
		}
		const instructions = document.createElement("div");
		instructions.className = "juneau-view-col-search-popover-instructions";
		// Per-type bare-value help: what a plain, non-"$operator" value means for a column
		// of this type - sourced straight from `col.search.bareHelp` (SearchType.bareHelp(),
		// serialized onto the catalog), so the wording stays in sync with that type automatically. Rendered BEFORE
		// the per-operator help list below, since a bare value - no "$name(...)" - is the common case. Absent
		// (older catalog, or no search metadata) is a silent no-op.
		if (helpMeta?.bareHelp != null && String(helpMeta.bareHelp) !== "") {
			const bareHelp = document.createElement("div");
			bareHelp.className = "juneau-view-col-search-popover-barehelp";
			bareHelp.textContent = String(helpMeta.bareHelp);
			instructions.appendChild(bareHelp);
		}
		// Operator help: rendered straight from the VIEW_META operator list so a developer's custom
		// operator help shows exactly the way a built-in's does.  Absent when the column shipped no search metadata.
		const hasOperators = !!(helpMeta && Array.isArray(helpMeta.operators) && helpMeta.operators.length);
		const fillOperatorRows = function (host) {
			helpMeta.operators.forEach(function (o) {
				if (!o?.name) return;
				// on a client-filtered table a custom operator is only offered once the page registered its predicate.
				if (dsl && o.custom && !(typeof search?.hasCustom === "function" && search.hasCustom(o.name))) return;
				const row = document.createElement("div");
				row.className = "juneau-view-col-search-popover-help-op";
				const code = document.createElement("code");
				code.textContent = o.name;
				row.appendChild(code);
				const desc = document.createElement("span");
				desc.textContent = operatorHelpText(o, search);
				row.appendChild(desc);
				host.appendChild(row);
			});
		};
		// offset-less dates/date-times are UTC on both engines (server parity), which a local-time user would
		// not guess - say so on a client-filtered timestamp column.
		if (dsl?.type === "timestamp") {
			const tz = document.createElement("div");
			tz.className = "juneau-view-col-search-popover-tzhelp";
			tz.textContent = t("juneau.views.utcHelp", "Dates and times without an offset are UTC (e.g. 2026-10-06 means 2026-10-06T00:00Z).");
			instructions.appendChild(tz);
		}
		el.appendChild(instructions);
		el.appendChild(status);
		let committed = false;
		const setStatus = function (kind, message) {
			el.classList.toggle("is-invalid", kind === "invalid");
			el.classList.toggle("is-incomplete", kind === "incomplete");
			status.textContent = message || "";
		};
		const REJECT_MESSAGE = t("juneau.views.invalidSearch", "Not a valid search for this column.");
		const rejectMessage = function (d) { return d.error?.message ? String(d.error.message) : REJECT_MESSAGE; };
		// Returns false (grid untouched, status shows why) when a DSL column's strict gate refuses the value.
		const applyValue = function (value) {
			const r = setColumnExpr(ctx, col, value);
			if (!r.ok) {
				setStatus("invalid", r.error?.message ? String(r.error.message) : REJECT_MESSAGE);
				return false;
			}
			drawColumnExpr(ctx, r);
			iconEl.classList.toggle("is-active", !!value);
			return true;
		};
		// Typing never filters: it only keeps the status line honest (a reject, or a `$`-draft still being typed).
		// Apply / Enter is the one commit path.
		const onInput = function () {
			const d = evaluateColumnSearchDraft(input.value, meta, search, strict);
			if (d.empty) { setStatus("", ""); return; }
			if (d.rejected) { setStatus("invalid", rejectMessage(d)); return; }
			setStatus(d.dollar && d.incomplete ? "incomplete" : "", "");
		};
		// Enter/Apply commit: empty clears; a `$`-expression must be complete, valid, and use only in-set operators;
		// a bare quick-filter always commits.  A rejected or incomplete `$`-draft leaves the grid untouched.
		const commit = function () {
			const d = evaluateColumnSearchDraft(input.value, meta, search, strict);
			if (d.rejected) { setStatus("invalid", rejectMessage(d)); return; }
			if (d.dollar && d.incomplete) { setStatus("incomplete", t("juneau.views.finishExpression", "Finish the expression to search.")); return; }
			if (!applyValue(d.empty ? "" : d.trimmed)) return;
			committed = true;
			closeColumnSearchPopover(ctx);
		};
		input.addEventListener("input", onInput);
		input.addEventListener("keydown", function (e) {
			if (e.key === "Enter") { e.preventDefault(); e.stopPropagation(); commit(); }
		});
		const footer = document.createElement("div");
		footer.className = "juneau-view-col-search-popover-footer";
		const applyBtn = columnSearchButton("apply", "Apply", true);
		applyBtn.addEventListener("click", commit);
		const cancelBtn = columnSearchButton("cancel", "Cancel", false);
		cancelBtn.addEventListener("click", function () { closeColumnSearchPopover(ctx); });
		const clearBtn = columnSearchButton("clear", "Clear", false);
		clearBtn.addEventListener("click", function () {
			if (!applyValue("")) return;
			committed = true;
			closeColumnSearchPopover(ctx);
		});
		footer.appendChild(applyBtn);
		footer.appendChild(cancelBtn);
		footer.appendChild(clearBtn);
		// "?": a link to the table's documentation when one is configured and safe, otherwise a toggle for the
		// full operator list.
		let moreList = null;
		if (isSafeColumnSearchHelpUrl(ctx?.viewDef?.columnSearchHelpUrl)) {
			const more = document.createElement("a");
			more.className = "juneau-view-col-search-popover-more";
			more.textContent = "?";
			more.setAttribute("href", ctx.viewDef.columnSearchHelpUrl);
			more.setAttribute("target", "_blank");
			more.setAttribute("rel", "noopener");
			more.setAttribute("aria-label", t("juneau.views.searchHelpNewTab", "Search help (opens in a new tab)"));
			footer.appendChild(more);
		} else {
			const more = document.createElement("button");
			more.type = "button";
			more.className = "juneau-view-col-search-popover-more";
			more.textContent = "?";
			more.setAttribute("aria-label", t("juneau.views.showAllOperators", "Show all search operators"));
			more.setAttribute("aria-expanded", "false");
			moreList = document.createElement("div");
			moreList.className = "juneau-view-col-search-popover-more-list";
			moreList.hidden = true;
			if (hasOperators) {
				fillOperatorRows(moreList);
				const examples = columnSearchExamplesFor(helpMeta.type, helpMeta.operators);
				if (examples.length) {
					const exList = document.createElement("div");
					exList.className = "juneau-view-col-search-popover-examples";
					exList.setAttribute("aria-label", t("juneau.views.examples", "Examples"));
					examples.forEach(function (ex) {
						const code = document.createElement("code");
						code.textContent = ex;
						exList.appendChild(code);
					});
					moreList.appendChild(exList);
				}
			}
			more.addEventListener("click", function () {
				const open = moreList.hidden;
				moreList.hidden = !open;
				more.setAttribute("aria-expanded", open ? "true" : "false");
			});
			footer.appendChild(more);
		}
		el.appendChild(footer);
		if (moreList) el.appendChild(moreList);
		ctx._colSearchPopover = el;
		pushLayer(el, {
			kind: "menu", portal: true, lightDismiss: true, trapFocus: false, detachOnPop: true,
			returnFocusTo: iconEl,
			// Esc, Cancel and click-away all leave the applied filter as it was; announce when the box held
			// something that never reached the grid, unless Enter/Apply already committed.
			onDismiss: function () {
				if (ctx._colSearchPopover === el) ctx._colSearchPopover = null;
				if (!committed && input.value.trim() !== String(current).trim())
					announce(table, ANNOUNCE.searchNotApplied(title));
			}
		});
		positionCellPopover(el, iconEl);
		input.focus();
		input.select();
	}

	/** Joins already-localized parts as "a, then b, then c" through the catalog, so the joiner is translatable. */
	function joinThen(parts) {
		return parts.reduce(function (a, b) { return t("juneau.views.announce.thenJoin", "{first}, then {next}", { first: a, next: b }); });
	}

	/**
	 * The live-announcer's message catalog: one small constant map so every announced string is defined
	 * in one place and tests can compare exact text.  A function entry builds a message from its argument.
	 */
	const ANNOUNCE = {
		searchNotApplied: function (title) { return t("juneau.views.announce.searchNotApplied", "Search for '{title}' not applied.", { title: title }); },
		get linkCopied() { return t("juneau.views.announce.linkCopied", "Link copied."); },
		columnsFolded: function (n) { return tn("juneau.views.announce.columnsFolded", n, { one: "{count} column moved to row details", other: "{count} columns moved to row details" }); },
		pageOf: function (n, total) { return t("juneau.views.announce.pageOf", "Page {page} of {total}", { page: n, total: total }); },
		get gridHelpTitle() { return t("juneau.views.announce.gridHelpTitle", "Table keyboard shortcuts"); },
		get gridHelpClose() { return t("juneau.views.close", "Close"); },
		get linkCopyFailed() { return t("juneau.views.announce.linkCopyFailed", "Could not copy link."); },
		get linkTooLong() { return t("juneau.views.announce.linkTooLong", "The link is too long to copy; save the filter instead."); },
		filterApplied: function (name) { return t("juneau.views.announce.filterApplied", "Applied {name}", { name: name }); },
		filterSaved: function (name) { return t("juneau.views.announce.filterSaved", "Saved {name}", { name: name }); },
		filterDeleted: function (name) { return t("juneau.views.announce.filterDeleted", "Deleted {name}", { name: name }); },
		filterRenamed: function (from, to) { return t("juneau.views.announce.filterRenamed", "Renamed {from} to {to}", { from: from, to: to }); },
		filterReset: function (name) { return t("juneau.views.announce.filterReset", "Reset {name} to its preset", { name: name }); },
		rowsUpdated: function (n) { return tn("juneau.views.announce.rowsUpdated", n, { one: "{count} row updated", other: "{count} rows updated" }); },
		rowsRemoved: function (n) { return tn("juneau.views.announce.rowsRemoved", n, { one: "{count} row removed", other: "{count} rows removed" }); },
		sortedBy: function (parts, hidden) {
			const hiddenText = tn("juneau.views.announce.hiddenColumns", hidden, { one: "{count} hidden column", other: "{count} hidden columns" });
			if (parts.length === 0) {
				return t("juneau.views.announce.sortedByHidden", "Sorted by {hidden}.", { hidden: hiddenText });
			}
			if (hidden > 0) {
				return t("juneau.views.announce.sortedByAndHidden", "Sorted by {parts}, and {hidden}.", { parts: joinThen(parts), hidden: hiddenText });
			}
			return t("juneau.views.announce.sortedBy", "Sorted by {parts}.", { parts: joinThen(parts) });
		},
		sortLimit: function (n) { return t("juneau.views.announce.sortLimit", "Sort limit of {limit} columns reached.", { limit: n }); },
		get copyKindCsv() { return t("juneau.views.announce.copyKindCsv", "Download CSV"); },
		get copyKindCsvPage() { return t("juneau.views.announce.copyKindCsvPage", "Download page as CSV"); },
		copyKindLabel: function (name, page) { return page ? t("juneau.views.announce.copyPageAs", "Copy page as {name}", { name: name }) : t("juneau.views.announce.copyAs", "Copy as {name}", { name: name }); },
		copyAria: function (label, n) {
			if (n > 0) {
				return tn("juneau.views.announce.copyAria", n, { one: "{label} ({count} selected row)", other: "{label} ({count} selected rows)" }, { label: label });
			}
			return label;
		},
		copyTruncated: function (verb, count, total) { return t("juneau.views.announce.copyTruncated", "{verb} first {shown} of {total} rows.", { verb: verb, shown: count, total: total }); },
		copyDone: function (verb, count, kindName) { return tn("juneau.views.announce.copyDone", count, { one: "{verb} {count} row as {kind}.", other: "{verb} {count} rows as {kind}." }, { verb: verb, kind: kindName }); },
		copyMissing: function (n) { return " " + tn("juneau.views.announce.copyMissing", n, { one: "{count} selected row was not available.", other: "{count} selected rows were not available." }); },
		get copyEmptyOne() { return t("juneau.views.announce.copyEmptyOne", "The selected row is not available."); },
		copyEmptyMany: function (n) { return tn("juneau.views.announce.copyEmptyMany", n, { one: "{count} selected row is not available.", other: "{count} selected rows are not available." }); },
		get copyEmptyNone() { return t("juneau.views.announce.copyEmptyNone", "Nothing to copy."); },
		get copyFailed() { return t("juneau.views.announce.copyFailed", "Copy failed. Use Download CSV instead."); },
		get verbCopied() { return t("juneau.views.announce.verbCopied", "Copied"); },
		get verbDownloaded() { return t("juneau.views.announce.verbDownloaded", "Downloaded"); },
		exportStarted: function (rows) { return Number.isFinite(rows) ? tn("juneau.views.announce.exportStartedRows", rows, { one: "Export started: {count} row", other: "Export started: {count} rows" }) : t("juneau.views.announce.exportStarted", "Export started"); },
		exportReady: function (rows) { return Number.isFinite(rows) ? tn("juneau.views.announce.exportReadyRows", rows, { one: "Export ready: {count} row", other: "Export ready: {count} rows" }) : t("juneau.views.announce.exportReady", "Export ready"); },
		get exportReadyLink() { return t("juneau.views.announce.exportReadyLink", "Export ready, download link available"); },
		get footLabelPage() { return t("juneau.views.announce.footLabelPage", "(this page)"); },
		get footLabelAll() { return t("juneau.views.announce.footLabelAll", "(all matching rows)"); },
		footCellName: function (label, title) { return label + ": " + title; },
		get footUpdated() { return t("juneau.views.announce.footUpdated", "Total updated."); },
		get footNoValues() { return t("juneau.views.announce.footNoValues", "no values"); },
		get footApprox() { return t("juneau.views.announce.footApprox", "approximate, the first rows only"); },
		get footStale() { return t("juneau.views.announce.footStale", "may be out of date"); },
		get footUnavailable() { return t("juneau.views.announce.footUnavailable", "The server did not return totals."); },
		get groupBarLabel() { return t("juneau.views.announce.groupBarLabel", "Row grouping"); },
		get groupBy() { return t("juneau.views.announce.groupBy", "Group by"); },
		get groupThenBy() { return t("juneau.views.announce.groupThenBy", "Then by"); },
		get groupOff() { return t("juneau.views.announce.groupOff", "No grouping"); },
		get groupNone() { return t("juneau.views.announce.groupNone", "(none)"); },
		groupRows: function (n) { return tn("juneau.views.rows", n, { one: "{count} row", other: "{count} rows" }); },
		groupToggleLabel: function (title, value, rows, expanded) {
			const toggleParams = { title: title, value: value, rows: rows ? ", " + rows : "" };
			return expanded
				? t("juneau.views.announce.groupToggleExpanded", "{title}: {value}{rows}, expanded", toggleParams)
				: t("juneau.views.announce.groupToggleCollapsed", "{title}: {value}{rows}, collapsed", toggleParams);
		},
		get groupContinued() { return t("juneau.views.announce.groupContinued", "(continued)"); },
		groupToggled: function (value, expanded) { return expanded ? t("juneau.views.announce.groupExpanded", "{value} expanded.", { value: value }) : t("juneau.views.announce.groupCollapsed", "{value} collapsed.", { value: value }); },
		groupApplied: function (titles) { return t("juneau.views.announce.groupApplied", "Grouped by {titles}.", { titles: joinThen(titles) }); },
		get groupRemoved() { return t("juneau.views.announce.groupRemoved", "Grouping removed."); },
		groupDirLabel: function (title, desc) { return desc ? t("juneau.views.announce.groupOrderDesc", "Group order for {title}: descending", { title: title }) : t("juneau.views.announce.groupOrderAsc", "Group order for {title}: ascending", { title: title }); },
		get groupCollapseAll() { return t("juneau.views.announce.groupCollapseAll", "Collapse all"); },
		get groupExpandAll() { return t("juneau.views.announce.groupExpandAll", "Expand all"); },
		get groupAllCollapsed() { return t("juneau.views.announce.groupAllCollapsed", "All groups collapsed."); },
		get groupAllExpanded() { return t("juneau.views.announce.groupAllExpanded", "All groups expanded."); },
		get groupSelect() { return t("juneau.views.announce.groupSelect", "Select group"); },
		groupSelectLabel: function (value) { return t("juneau.views.announce.groupSelectLabel", "Select the rows in {value}", { value: value }); },
		groupSelected: function (n, value, loadedOnly) {
			return loadedOnly
				? tn("juneau.views.announce.groupSelectedLoaded", n, { one: "Selected {count} row in {value} (the loaded rows only).", other: "Selected {count} rows in {value} (the loaded rows only)." }, { value: value })
				: tn("juneau.views.announce.groupSelected", n, { one: "Selected {count} row in {value}.", other: "Selected {count} rows in {value}." }, { value: value });
		},
		get groupOverflow() { return t("juneau.views.announce.groupOverflow", "There are too many groups to count, so group totals are not shown."); },
		get groupPartial() { return t("juneau.views.announce.groupPartial", "partial, the first rows only"); },
		get groupPartialWarn() { return t("juneau.views.announce.groupPartialWarn", "Group counts and totals cover only the first rows the server read."); },
		get groupStale() { return t("juneau.views.announce.groupStale", "may be out of date"); },
		get groupUnavailable() { return t("juneau.views.announce.groupUnavailable", "The server did not return group totals."); },
		selectedHidden: function (n, hidden) { return t("juneau.views.announce.selectedHidden", "{selected} selected, {hidden} hidden \u00b7", { selected: n, hidden: hidden }); },
		filtersRemoved: function (n) { return tn("juneau.views.announce.filtersRemoved", n, { one: "{count} saved filter from an older version was removed.", other: "{count} saved filters from an older version were removed." }); }
	};

	/** Locates (or lazily creates) `table`'s live-announcer element, as the DataTables wrapper's next sibling. */
	function announcerElFor(table) {
		if (!table) return null;
		if (table.__juneauAnnouncerEl?.parentNode) return table.__juneauAnnouncerEl;
		const host = table.closest?.(".dt-container, .dataTables_wrapper") || table;
		if (!host.parentNode) return null;
		const el = document.createElement("div");
		el.className = "juneau-view-announcer";
		el.setAttribute("role", "status");
		el.setAttribute("aria-live", "polite");
		el.setAttribute("aria-atomic", "true");
		host.parentNode.insertBefore(el, host.nextSibling);
		table.__juneauAnnouncerEl = el;
		return el;
	}

	/**
	 * Announces {@code message} politely for screen readers on a per-table live region that lives OUTSIDE the popover,
	 * so a popover's own removal can never take the announcement down with it.  Clears the region first
	 * and re-sets it on a fresh tick, so two consecutive identical messages both announce (a no-op `textContent`
	 * write is not observed as a change by assistive tech).
	 */
	function announce(table, message) {
		const el = announcerElFor(table);
		if (!el) return;
		el.textContent = "";
		setTimeout(function () { el.textContent = message; }, 0);
	}

	/** Renders the fail-loud, visible in-table banner used on a contract-version mismatch (or a parse failure). */
	function renderBanner(table, message) {
		let caption = table.createCaption ? table.createCaption() : null;
		if (!caption) {
			caption = document.createElement("caption");
			table.insertBefore(caption, table.firstChild);
		}
		caption.className = "juneau-view-error";
		caption.textContent = message;
	}

	// ==================================================================================================================
	// TABLE OWNERSHIP  (a depth-2 nested table lives INSIDE its parent's row-detail child row, so every delegated
	// listener and every descendant query on a table must first ask "is this node mine, or a nested view's?")
	// ==================================================================================================================

	/** Whether {@code node} is {@code ancestor} or one of its descendants.  Parent-walk (no Node.contains needed). */
	function isInside(ancestor, node) {
		for (let n = node; n; n = n.parentNode) if (n === ancestor) return true;
		return false;
	}

	/** The view {@code <table>} that owns {@code node}, or {@code null} when it sits outside every view table. */
	function owningViewTable(node) {
		return typeof node?.closest === "function" ? node.closest("table[data-juneau-view]") : null;
	}

	/**
	 * Whether {@code table} owns the node {@code e} targeted, i.e. the event did NOT originate inside a nested view
	 * table living in one of {@code table}'s expanded detail panels.
	 *
	 * <p>Every delegated listener bound on a table consults this first: a nested table's click/change bubbles up
	 * through the parent's child-row {@code <td>}, and without the guard the parent would resolve a nested
	 * {@code <tr>} as one of its own rows (opening the parent's action menu for a nested row, adding nested row ids
	 * to the parent's selection, and so on).  Ownerless targets (a portalled layer, a non-DOM test double) are
	 * treated as owned so nothing that worked before this guard stops working.
	 */
	function isOwnTableEvent(table, e) {
		const owner = owningViewTable(e?.target);
		return !owner || owner === table;
	}

	/** {@code root.querySelectorAll(sel)}, minus anything a nested view table inside {@code table} owns. */
	function ownNodes(root, table, sel) {
		if (!root || typeof root.querySelectorAll !== "function") return [];
		const out = [];
		Array.prototype.forEach.call(root.querySelectorAll(sel), function (n) {
			const owner = owningViewTable(n);
			if (!owner || owner === table) out.push(n);
		});
		return out;
	}

	/** {@code table}'s OWN body rows carrying a stamped stable row id - never a nested view table's rows. */
	function ownRowsWithId(table) {
		return ownNodes(table, table, "tbody tr[" + ROW_ID_ATTR + "]");
	}

	/**
	 * The DataTables wrapper that owns native search/length/paging chrome AND is the correct parent for the
	 * unified toolbar row.  DT1 wraps the {@code <table>} directly in {@code .dataTables_wrapper}.  DT2 nests the
	 * table inside {@code .dt-layout-row.dt-layout-table > .dt-layout-cell}, with {@code .dt-search} living in a
	 * *sibling* layout row under {@code .dt-container} — so {@code table.parentNode} is the cell, not the
	 * wrapper, and a querySelector there never finds the search box (it stays on its own row above the paging
	 * pill).  Walks up via {@code Element.closest}; falls back to {@code parentNode} for DT1 / non-DOM test
	 * doubles that have no {@code closest}.
	 */
	function findViewWrapper(table) {
		if (!table) return null;
		if (typeof table.closest === "function") {
			const found = table.closest(".dt-container, .dataTables_wrapper");
			if (found) return found;
		}
		return table.parentNode;
	}

	/**
	 * Puts the search box at the canonical {@code search} slot inside the ribbon bar: ahead of the first group
	 * tagged with a canonical id that sorts after {@code search} (search is first in the canonical order, so every
	 * other canonical group qualifies).  Returns false (search not placed) when the bar has no such group.
	 */
	function placeSearchInRibbon(bar, filterEl) {
		const order = NS.ribbon?.CANONICAL_GROUPS;
		if (!bar || !order) return false;
		const searchRank = order.indexOf("search");
		const tagged = Array.from(bar.childNodes).filter(function (c) { return c.getAttribute?.("data-juneau-group"); });
		const rank = function (c) { return order.indexOf(c.dataset.juneauGroup); };
		const after = tagged.find(function (c) { return rank(c) > searchRank; });
		if (after) {
			after.before(filterEl);
			return true;
		}
		return false;
	}

	/**
	 * Assembles ONE unified toolbar row and inserts it as the FIRST child of `wrapper`, i.e. ABOVE the table.
	 * Per the control-row layout spec: a LEFT cluster (`.juneau-view-toolbar-left`) holding
	 * just the unified paging ribbon (nav + page-size, left-aligned - the only place paging exists), and a RIGHT
	 * cluster (`.juneau-view-toolbar-right`, right-aligned via the row's `space-between`) holding the native
	 * DataTables search box and the ribbon bar (already internally grouped and put in canonical toolbar order by
	 * juneau-ribbon.js).  The search box takes the canonical `search` slot (see {@link #placeSearchInRibbon}); with
	 * no canonically tagged groups it sits ahead of the ribbon as before.  `pill`/`bar` are each optional (a view with no ribbon
	 * actions still gets its pill-only row; a pill is always built by initTable(...) so it is realistically
	 * always present).  Moves DataTables' native ".dataTables_filter"/".dt-search" search box into the right
	 * cluster rather than leaving it in its own DataTables-generated wrapper; degrades gracefully (right cluster
	 * still built from whichever of search/bar exist) when no native search box is found (e.g. searching
	 * disabled).  Caller must pass the real DT wrapper from {@code findViewWrapper(table)}, not
	 * {@code table.parentNode} (which is a nested layout cell under DT2).
	 */
	function buildToolbarRow(wrapper, pill, bar) {
		const filterEl = wrapper.querySelector(".dataTables_filter, .dt-search");
		const row = document.createElement("div");
		row.className = "juneau-view-toolbar-row";

		const left = document.createElement("div");
		left.className = "juneau-view-toolbar-left";
		if (pill) left.appendChild(pill);

		const right = document.createElement("div");
		right.className = "juneau-view-toolbar-right";
		// A ribbon search item leaves a placeholder: the filter box takes its place (or it goes, with no filter box).
		const slots = bar ? Array.from(bar.querySelectorAll('[data-juneau-slot="search"]')) : [];
		const slot = slots[0] || null;
		// Drops every search placeholder, and the group wrapper it leaves empty.
		const dropSlots = function () {
			slots.forEach(function (sl) {
				const g = sl.parentNode;
				sl.remove();
				if (g && g !== bar && g.classList?.contains("juneau-view-ribbon-group") && !(g.children?.length || g.childNodes?.length)) g.remove();
			});
		};
		if (filterEl) {
			const filterInput = filterEl.querySelector("input");
			if (filterInput) filterInput.setAttribute("aria-label", t("juneau.views.searchTable", "Search table"));
			if (slot) {
				filterEl.dataset.juneauRibbonId = slot.dataset.juneauRibbonId || "search";
				slot.parentNode.insertBefore(filterEl, slot);
				dropSlots();
			} else if (!placeSearchInRibbon(bar, filterEl)) right.appendChild(filterEl);
		} else {
			dropSlots();
		}
		if (bar) right.appendChild(bar);

		row.appendChild(left);
		row.appendChild(right);
		wrapper.insertBefore(row, wrapper.firstChild);
		return row;
	}

	/**
	 * Whether `table` currently has a row marked in-flight - a row-action implementation is expected to set
	 * `data-juneau-inflight` (any truthy attribute value) on a `<tr>` while its write is pending.  A poll landing
	 * mid-write must not overwrite that row with the pre-write server view, or the UI would appear to undo the
	 * user's action and then redo it once the write's own result repaints it - so a poll
	 * tick skips its ENTIRE redraw whenever ANY row in this table carries the marker, leaving the table exactly
	 * as-is (stale, but honestly so) until that write settles.
	 *
	 * <p>Scoped to SYNCHRONOUS writes ONLY: it reads `data-juneau-inflight`, NOT the async job marker
	 * (`data-juneau-job`, set by setRowJobRunning).  A long-running async-SSE-job must NOT freeze the whole table's
	 * polling for up to the 120s hard timeout - so it uses the distinct marker this function deliberately ignores.
	 */
	function hasInFlightRow(table) {
		return !!table.querySelector("tbody tr[data-juneau-inflight]");
	}

	/** Whether `table` currently has a row streaming an async job (`data-juneau-job` marker). */
	function hasJobRow(table) {
		return !!table.querySelector("tbody tr[data-juneau-job]");
	}

	/**
	 * Whether `table` currently has an expanded Detail View row.
	 *
	 * <p>Reads the PANEL's presence, not the `.juneau-view-detail-open` marker class on the parent `<tr>`,
	 * and the difference is load-bearing rather than a matter of taste.  Nothing clears that class on
	 * `draw.dt` - only the collapse/toggle click handlers do - while DataTables reuses its `<tr>` nodes across
	 * draws in client-side mode.  So any redraw that is NOT a collapse click (the refresh ribbon button, a sort,
	 * a search, paging) discards the child row and leaves the class behind on a row that no longer has a panel.
	 * Suspending on the class would then suspend this view's polling FOREVER, with the pill sitting on
	 * "Paused - updated 14m ago" - the exact "live but looks frozen" failure this feature exists to avoid.  The
	 * panel is created per expand and discarded by DataTables on redraw, so it cannot go stale that way.
	 *
	 * <p>No `tbody` qualifier, unlike {@link #hasInFlightRow}: a panel is only ever created into a child row by
	 * {@link #expandDetailRow}, so it cannot appear in a `thead`/`tfoot` for the qualifier to exclude - and the
	 * class alone keeps this a single simple selector, which is what lets the shared Node harness shim exercise it.
	 *
	 * <p>Scoped the same way {@link #hasInFlightRow} is - a descendant match inside an open detail panel counts,
	 * so a nested view's open row holds the PARENT's poll too.  That is the wanted reading rather than an
	 * oversight: a parent redraw discards the whole detail panel, nested table and all.  A nested table asking
	 * this question about ITSELF is unaffected: its ancestor panel is not one of its own descendants.
	 */
	function hasOpenDetailRow(table) {
		return !!table.querySelector(".juneau-view-detail-panel");
	}

	/** Whether `el` is still attached; true in an environment whose document has no `contains` (the Node harness). */
	function isAttachedNode(el) {
		if (typeof document === "undefined" || typeof document.contains !== "function") return true;
		return document.contains(el);
	}

	/**
	 * Whether this view currently hosts an open action dialog, read off the `ctx._dialogStack` that
	 * {@link #showActionDialog} already maintains (pushed on open, spliced in the layer's `onDismiss`).
	 *
	 * <p>Each entry must still be attached to count.  `popLayer` runs every `onDismiss` inside a `try`, so a
	 * handler that threw could leave an entry behind; without the attachment check that stale entry would suspend
	 * this view's polling permanently, which is exactly the "live but looks frozen" failure the staleness
	 * indicator exists to prevent.
	 */
	function hasOpenActionDialog(ctx) {
		const stack = ctx?._dialogStack;
		if (! stack?.length) return false;
		for (const el of stack)
			if (isAttachedNode(el)) return true;
		return false;
	}

	/**
	 * Repaints the status dot right now, because something that {@link #isPollSuspended} reads just changed.
	 *
	 * <p>The 1s render tick would repaint anyway, which is why this is only a nicety - but it is the same nicety
	 * the manual toggle already gets, and the gap it closes is the wrong way round to leave open: for up to a
	 * second after a row is expanded the dot still reads "Updated 3s ago" in the `idle` state while ticks are
	 * already being skipped, i.e. a held view briefly claiming to be a live one.  (After a collapse it is the
	 * harmless direction - "Paused" lingering a beat after polling resumed.)
	 *
	 * <p>No-op for every view that never opted in: {@link #initPolling} is what installs the hook.
	 */
	function notifyPollPausedChange(ctx) {
		if (typeof ctx?._onPollPausedChange === "function") ctx._onPollPausedChange();
	}

	/**
	 * Whether this view's poll tick is currently suspended - the THIRD skip condition in {@link #initPolling}'s
	 * `poll()`, alongside `document.hidden` and {@link #hasInFlightRow}.  Two independent sources:
	 *
	 * <ul>
	 * 	<li><b>Manual</b> - `ctx._pollPaused`, flipped by the {@code pausePolling} ribbon toggle
	 * 		(juneau-ribbon.js).  A view that declares no such action never sets the flag.
	 * 	<li><b>Automatic</b> - an editing surface bound to this view is open (an expanded Detail View row, or an
	 * 		action dialog), and ONLY when the view opted in with {@code ViewDef.pausePollingWhileEditing()}.  A poll
	 * 		landing under an open editor collapses the detail row (DataTables' child-row API does not survive a
	 * 		`draw.dt`) and takes any half-typed input with it.
	 * </ul>
	 *
	 * <p>The opt-in gate is load-bearing, not timidity: this file is shared by every Juneau views consumer, and
	 * silently freezing a table that has always redrawn on schedule is a behavior change none of them asked for.
	 * A view that sets neither the flag nor the toggle takes the same two branches it always did - the DOM query
	 * below is not even reached, since the opt-in check short-circuits first.
	 *
	 * <p>The automatic half is deliberately NOT gated on the manual toggle's position (there is no forcing a
	 * refresh out from under an open editor); the manual half is deliberately NOT cleared when an editor closes.
	 *
	 * <p>The manual half is not additionally gated on the view having declared a {@code pausePolling} action,
	 * because `_pollPaused` is a key this feature introduced and only that toggle ever writes: an existing
	 * consumer cannot arrive here with it already set, and the toggle that would set it refuses to render on a
	 * view with no {@code pollIntervalMs}.  Reading the flag unconditionally also keeps the programmatic door
	 * open for a consumer that wants to hold a poll from its own chrome instead of the stock button.
	 */
	function isPollSuspended(table, ctx, viewDef) {
		if (ctx?._pollPaused) return true;
		// Not opt-in: a redraw would destroy an expanded panel whose job is still streaming into it.
		if (hasOpenRunningJobPanel(table)) return true;
		if (! viewDef?.pausePollingWhileEditing) return false;
		// ctx._configBackdrop is the View Settings dialog: neither the detail-row nor the action-dialog
		// check covers it.
		return hasOpenDetailRow(table) || hasOpenActionDialog(ctx) || !!ctx?._configBackdrop;
	}

	/**
	 * Visible Apply-refused notice (teardown step 1).  Never queued; the user re-applies once in-flight / job
	 * markers clear.  Painted with {@code textContent} only.
	 */
	function renderReinitNotice(table, message) {
		const host = table.parentNode || table;
		let el = host.querySelector ? host.querySelector(".juneau-view-reinit-notice") : null;
		if (!el) {
			el = document.createElement("div");
			el.className = "juneau-view-reinit-notice";
			el.setAttribute("role", "alert");
			el.dataset.testid = "reinit-notice";
			// NOSONAR javascript:S7768 -- `table.before(el)` would be equivalent, but the Node test-harness DOM
			// shim (views-dom-shim.cjs) and several raw-mock test doubles under src/test/js implement
			// insertBefore/appendChild only, not `.before()`; converting would break those harnesses.
			if (table.parentNode) table.parentNode.insertBefore(el, table);
			else table.insertBefore(el, table.firstChild);
		}
		el.textContent = message;
	}

	function clearReinitNotice(table) {
		const host = table.parentNode || table;
		const el = host.querySelector ? host.querySelector(".juneau-view-reinit-notice") : null;
		if (el?.parentNode) el.remove();
	}

	/**
	 * Builds the per-table status dot (per-table, never a single page-level indicator).  Starts in the neutral
	 * "idle" state (`idle|refreshing|error|paused`); {@link #initPolling} drives every subsequent update and keeps
	 * the tooltip / accessible description current.  The dot has no visible text.
	 */
	function buildStalenessIndicator() {
		const el = document.createElement("span");
		el.className = "juneau-view-staleness";
		el.dataset.testid = "staleness";
		el.dataset.state = "idle";
		el.setAttribute("role", "img");
		return el;
	}

	/**
	 * Locates the server-emitted {@code <template data-juneau-row-detail>} sibling of `table`.
	 *
	 * <p>ViewTable emits the template next to the {@code <table>}. DataTables 2 then wraps the table in
	 * {@code .dt-container > .dt-layout-cell}, so {@code table.parentNode} is the cell and no longer contains
	 * the template. After wrap, the template is a sibling of {@code .dt-container}; {@link #findViewWrapper}
	 * plus its parent is that host. Before wrap (and in the Node harness), {@code table.parentNode} is the host.
	 *
	 * <p>A table's own template is always a SIBLING, never a descendant, so any candidate found inside {@code table}
	 * belongs to a nested view whose shell was cloned into one of this table's expanded detail panels - it is skipped.
	 * Without that skip a parent table with an open row would resolve its nested table's template as its own (the
	 * cloned nested shell precedes the parent's sibling template in document order).
	 *
	 * <p>A nested table not yet wrapped by DataTables (its own {@code constructTable} runs before {@code new DataTable})
	 * has no {@code .dt-container} of its own, so {@link #findViewWrapper} walks up to the ENCLOSING table's wrapper.
	 * That wrapper is rejected (an outer {@code <table>} sits between it and {@code table}); otherwise the nested table
	 * would resolve the parent's template and grow a bogus expander column.
	 */
	function findRowDetailTemplate(table) {
		if (!table) return null;
		let wrapper = findViewWrapper(table);
		for (let n = table.parentNode; wrapper && n && n !== wrapper; n = n.parentNode)
			if (n.tagName === "TABLE") wrapper = null;
		const host = wrapper?.parentNode && wrapper !== table.parentNode
			? wrapper.parentNode
			: table.parentNode;
		if (typeof host?.querySelectorAll !== "function") return null;
		const cands = host.querySelectorAll("template[data-juneau-row-detail]");
		for (const cand of cands)
			if (!isInside(table, cand)) return cand;
		return null;
	}

	/**
	 * Tag names (uppercase) the markdown slot copier will create.  Everything else is unwrapped (children kept)
	 * except the drop-with-children set in {@link #fillMarkdownSlot}.
	 */
	const MARKDOWN_ALLOWED_TAGS = {
		P: 1, BR: 1, H1: 1, H2: 1, H3: 1, H4: 1, H5: 1, H6: 1,
		UL: 1, OL: 1, LI: 1, PRE: 1, CODE: 1, EM: 1, STRONG: 1, A: 1, BLOCKQUOTE: 1, HR: 1,
		TABLE: 1, THEAD: 1, TBODY: 1, TR: 1, TH: 1, TD: 1, DEL: 1, SUP: 1, SUB: 1
	};

	/** Tags whose children are discarded, not unwrapped (script body must not become text). */
	const MARKDOWN_DROP_TAGS = {
		SCRIPT: 1, STYLE: 1, IFRAME: 1, OBJECT: 1, EMBED: 1, LINK: 1, META: 1, BASE: 1, FORM: 1, INPUT: 1, SVG: 1, IMG: 1
	};

	/**
	 * Whether `t` (already known to start with "/") is a protocol-relative URL: a literal "//host" or a triple-slash
	 * "///host" resolves to a THIRD-PARTY origin, not the same-site absolute path a bare single leading "/" is.  Every
	 * caller has already refused a backslash, tab/CR/LF and every other control character through hasUnsafeUrlChars,
	 * so there is nothing left to normalize here.
	 */
	function isProtocolRelativeUrl(t) {
		return t.charAt(1) === "/";
	}

	/**
	 * Whether `href` is safe to copy onto an {@code <a>}: http(s), mailto, a fragment, or a path (relative or
	 * absolute, but NOT protocol-relative -- see below).  javascript:/data:/vbscript: are rejected by the
	 * explicit prefix check below, but that prefix check is NOT the load-bearing defense against an obfuscated
	 * spelling of one of those schemes (e.g. "java\tscript:", "da\nta:") -- a browser's URL parser strips ASCII
	 * tab/newline/CR before resolving, so a literal prefix match on the un-stripped string can miss it.  What
	 * actually catches that case is the final fallback below: `indexOf(":") < 0`.  An obfuscated scheme still
	 * contains a colon and matches none of the three allowed absolute prefixes, so it still fails closed.  A
	 * future "simplification" that drops this fallback in favor of a longer explicit deny-list would silently
	 * reopen that hole.
	 *
	 * <p>A leading "/" is accepted ONLY when {@link #isProtocolRelativeUrl} says it is not protocol-relative --
	 * a bare "//evil.example/x" resolves to a THIRD-PARTY origin, not the "relative path" a naive check would
	 * accept it as, and the same is true of its backslash/tab/CR/LF/triple-slash-obfuscated equivalents.  This is
	 * a phishing/open-redirect defense, not an XSS one: a protocol-relative URL cannot run JS.
	 */
	function isSafeMarkdownHref(href) {
		if (href == null || hasUnsafeUrlChars(String(href))) return false;
		const t = String(href).trim();
		if (!t) return false;
		const lower = t.toLowerCase();
		if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:"))
			return false;
		if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:"))
			return true;
		if (t.startsWith("#"))
			return true;
		if (t.startsWith("/"))
			return !isProtocolRelativeUrl(t);
		return !lower.includes(":");
	}

	function clearElementChildren(el) {
		if (!el) return;
		if (typeof el.replaceChildren === "function") {
			el.replaceChildren();
			return;
		}
		while (el.firstChild)
			el.firstChild.remove();
	}

	/**
	 * Renders this runtime's one owned async-status paragraph in {@code container}.  The success state removes the
	 * paragraph, leaving caller-owned success content untouched.
	 */
	function renderAsyncStatus(container, state, message) {
		if (!container || typeof container.appendChild !== "function") return null;
		let status = null;
		for (const child of container.childNodes || []) {
			if (child.nodeType === 1 && child.tagName === "P"
				&& child.getAttribute(ASYNC_STATUS_ATTR) !== null && child.getAttribute("role") === "status") {
				status = child;
				break;
			}
		}
		if (state === "ok") {
			status?.remove();
			return null;
		}
		if (!status) {
			status = document.createElement("p");
			status.setAttribute(ASYNC_STATUS_ATTR, "");
			status.setAttribute("role", "status");
			container.appendChild(status);
		}
		clearElementChildren(status);
		if (state === "loading") {
			const spinner = document.createElement("span");
			spinner.className = "juneau-view-spinner";
			spinner.setAttribute("aria-hidden", "true");
			status.appendChild(spinner);
			status.appendChild(document.createTextNode(message == null ? t("juneau.views.loading", "Loading…") : String(message)));
		} else {
			status.textContent = message;
		}
		return status;
	}

	function copyAllowedMarkdownAttrs(from, to) {
		if (!from || !to || typeof to.setAttribute !== "function") return;
		if (from.tagName === "A") {
			const href = typeof from.getAttribute === "function" ? from.getAttribute("href") : null;
			if (isSafeMarkdownHref(href))
				to.setAttribute("href", href);
		}
	}

	/**
	 * Hard cap on the markdown copier's rebuild-tree depth, the same 200 as {@code SANITIZED_HTML_MAX_DEPTH}.  The two
	 * copy functions call each other once per level of nesting, so deeply nested input (thousands of levels of one
	 * allowed tag) would otherwise exhaust the call stack and throw a {@code RangeError}.  Nodes past the cap are
	 * dropped with their subtree.
	 */
	const MARKDOWN_MAX_DEPTH = 200;

	function appendSanitizedMarkdownChild(n, to, doc, depth) {
		if (!n) return;
		if (n.nodeType === 3) {
			const text = n.nodeValue == null ? "" : String(n.nodeValue);
			if (typeof doc?.createTextNode === "function")
				to.appendChild(doc.createTextNode(text));
			return;
		}
		if (n.nodeType !== 1) return;
		if (depth > MARKDOWN_MAX_DEPTH) {
			return;
		}
		const tag = n.tagName ? String(n.tagName).toUpperCase() : "";
		if (MARKDOWN_DROP_TAGS[tag]) return;
		if (!MARKDOWN_ALLOWED_TAGS[tag]) {
			copySanitizedMarkdownChildren(n, to, doc, depth + 1);
			return;
		}
		const dest = doc.createElement(tag.toLowerCase());
		copyAllowedMarkdownAttrs(n, dest);
		copySanitizedMarkdownChildren(n, dest, doc, depth + 1);
		to.appendChild(dest);
	}

	function copySanitizedMarkdownChildren(from, to, doc, depth) {
		if (!from || !to || !from.childNodes) return;
		for (const n of from.childNodes) {
			appendSanitizedMarkdownChild(n, to, doc, depth);
		}
	}

	/**
	 * Paints a markdown field slot from sanitizing-markdown HTML.  Parses with {@code DOMParser} (does not
	 * execute script) and copies allowlisted nodes via {@code createElement}/{@code createTextNode}.  Never
	 * assigns {@code innerHTML}.  Missing {@code DOMParser} fails closed to {@code textContent}.
	 */
	/**
	 * Resolves `document`/`DOMParser`, parses `html` as the content of a `<body>`, and returns that body as `wrap` -
	 * the shared first half of both fillMarkdownSlot and fillRenderSlot.  `unsupported` covers both "no
	 * DOMParser/document available" and "parseFromString threw"; both cases fail closed to the caller's plain-text
	 * fallback.  A conforming parser always yields a body, so a falsy `wrap` is defensive only; it is NOT
	 * "unsupported" - callers leave the already-cleared slot empty in that case.
	 */
	function parseSanitizedHtmlWrap(html) {
		const doc = typeof document !== "undefined" ? document : null;
		let Parser = null;
		if (typeof DOMParser !== "undefined") {
			Parser = DOMParser;
		} else if (typeof window !== "undefined") {
			Parser = window.DOMParser;
		}
		if (!Parser || !doc || typeof doc.createElement !== "function")
			return { doc: doc, wrap: null, unsupported: true };
		let parsed;
		try {
			// An explicit <body> start tag (not a string-wrapped <div>) so a stray end tag in the fragment, like an
			// unbalanced </div>, is ignored by the parser instead of closing the wrapper and dropping the rest.
			parsed = new Parser().parseFromString("<body>" + String(html), "text/html");
		} catch (e) { // NOSONAR javascript:S2486 -- parser failure is reported through the unsupported flag
			return { doc: doc, wrap: null, unsupported: true };
		}
		return { doc: doc, wrap: parsed?.body || null, unsupported: false };
	}

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function fillMarkdownSlot(el, html) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		clearElementChildren(el);
		if (html == null || html === "") return;
		const src = String(html);
		const res = parseSanitizedHtmlWrap(src);
		if (res.unsupported) {
			el.textContent = src;
			return;
		}
		if (!res.wrap) return;
		copySanitizedMarkdownChildren(res.wrap, el, res.doc, 0);
	}

	// ------------------------------------------------------------------------------------------------------
	// SANITIZED_HTML detail-field format
	// ------------------------------------------------------------------------------------------------------
	//
	// The contract (see FieldFormat.SANITIZED_HTML) is caller-sanitizes-first: the value is expected to
	// have already passed a real server-side allowlist sanitizer at the application's own trust boundary.  This
	// is the SECOND, independent gate, not the only one -- if that upstream pass is wrong, a script still must
	// not execute here.
	//
	// It is deliberately NOT an innerHTML sink.  It reuses the same discipline as the markdown painter above:
	// parse into an INERT DOMParser document (no script runs, no subresource loads), then rebuild the subtree
	// with createElement/createTextNode.  Two properties follow structurally rather than by vigilance:
	//   - Attributes are copied by an explicit per-tag allowlist, so `on*` handlers, `srcdoc`, `formaction`,
	//     `style`, `xlink:href` and everything else unnamed cannot survive.  Nothing is copied unless named.
	//   - The value is never serialized back to a string, so there is no parse->serialize->reparse round trip
	//     and therefore none of the mutation-XSS (mXSS) class that such a round trip is prone to.
	//
	// The allowlist is wider than MARKDOWN_ALLOWED_TAGS because the point of this format is full-fidelity rich
	// text: it admits <img> (which markdown drops outright) plus the remaining table and typographic tags.

	/** Tag names (uppercase) the sanitized-HTML copier will create.  Everything else is unwrapped (children kept). */
	const SANITIZED_HTML_ALLOWED_TAGS = {
		P: 1, BR: 1, H1: 1, H2: 1, H3: 1, H4: 1, H5: 1, H6: 1,
		UL: 1, OL: 1, LI: 1, DL: 1, DT: 1, DD: 1, PRE: 1, CODE: 1,
		EM: 1, STRONG: 1, B: 1, I: 1, U: 1, S: 1, DEL: 1, INS: 1, SUP: 1, SUB: 1, SMALL: 1, MARK: 1,
		A: 1, BLOCKQUOTE: 1, HR: 1, SPAN: 1, DIV: 1, IMG: 1,
		TABLE: 1, THEAD: 1, TBODY: 1, TFOOT: 1, TR: 1, TH: 1, TD: 1, CAPTION: 1
	};

	/**
	 * Tags whose children are discarded, not unwrapped.  MARKDOWN_DROP_TAGS minus IMG: an <img> is allowed
	 * content for this format (scheme-checked below), but SCRIPT/STYLE/IFRAME/SVG/form controls are not, and a
	 * script body must not survive as text.
	 */
	const SANITIZED_HTML_DROP_TAGS = {
		SCRIPT: 1, STYLE: 1, IFRAME: 1, OBJECT: 1, EMBED: 1, LINK: 1, META: 1, BASE: 1, FORM: 1, INPUT: 1,
		BUTTON: 1, TEXTAREA: 1, SELECT: 1, OPTION: 1, SVG: 1, MATH: 1, TEMPLATE: 1, NOSCRIPT: 1
	};

	/**
	 * Whether `src` is safe to copy onto an {@code <img>}: http(s), a path (relative or absolute, but NOT
	 * protocol-relative -- see below), or a scheme-less relative URL.  Stricter than isSafeMarkdownHref --
	 * `mailto:` and bare `#fragment` are meaningless for an image, and `data:` is rejected here as it is there
	 * (it would also let one field inline unbounded bytes).  As with isSafeMarkdownHref, the explicit
	 * `javascript:`/`data:`/`vbscript:` prefix check below is backed by a colon-fallback (`indexOf(":") < 0`)
	 * that is the actual load-bearing defense against an obfuscated spelling of one of those schemes (a
	 * browser's URL parser strips ASCII tab/newline/CR before resolving, so a literal prefix match on the
	 * un-stripped string can miss it, but an obfuscated scheme still contains a colon and still fails closed).
	 *
	 * <p>A leading "/" is accepted ONLY when {@link #isProtocolRelativeUrl} says it is not protocol-relative --
	 * a literal "//host/x", its backslash/tab/CR/LF/triple-slash-obfuscated equivalents ("\\host", "/\t/host"),
	 * and a leading-whitespace variant (stripped by `trim()` above, then caught by the same check) all resolve
	 * to a THIRD-PARTY origin, which for an {@code <img>} is a silent tracking-pixel/pixel-leak fetch.
	 */
	function isSafeImageSrc(src) {
		if (src == null || hasUnsafeUrlChars(String(src))) return false;
		const t = String(src).trim();
		if (!t) return false;
		const lower = t.toLowerCase();
		if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:"))
			return false;
		if (lower.startsWith("http://") || lower.startsWith("https://"))
			return true;
		if (t.startsWith("/"))
			return !isProtocolRelativeUrl(t);
		return !t.startsWith("#") && !lower.includes(":");
	}

	/** Copies `name` from `from` to `to` when its value is an integer in [min,max].  Rejects everything else. */
	function copyBoundedIntAttr(from, to, name, min, max) {
		const raw = from.getAttribute(name);
		if (raw == null || raw === "") return;
		if (!/^\d{1,6}$/.test(String(raw).trim())) return;
		const n = Number(String(raw).trim());
		if (!Number.isInteger(n) || n < min || n > max) return;
		to.setAttribute(name, String(n));
	}

	/**
	 * The per-tag attribute allowlist.  Nothing reaches the live DOM that is not named here, so no `on*`
	 * handler, `style`, `id`, `class` or `target` can ride along on an otherwise-allowed tag.
	 */
	function copyAllowedSanitizedHtmlAttrs(from, to) {
		if (!from || !to || typeof to.setAttribute !== "function") return;
		if (typeof from.getAttribute !== "function") return;
		const tag = from.tagName ? String(from.tagName).toUpperCase() : "";
		if (tag === "A") {
			const href = from.getAttribute("href");
			if (isSafeMarkdownHref(href))
				to.setAttribute("href", href);
		} else if (tag === "IMG") {
			const src = from.getAttribute("src");
			// An <img> whose src is rejected keeps its alt text (below) and renders as a broken-image
			// placeholder rather than vanishing -- a dropped image should be visible as a gap, not silent.
			if (isSafeImageSrc(src))
				to.setAttribute("src", src);
			const alt = from.getAttribute("alt");
			if (alt != null)
				to.setAttribute("alt", alt);
			copyBoundedIntAttr(from, to, "width", 1, 100000);
			copyBoundedIntAttr(from, to, "height", 1, 100000);
		} else if (tag === "TH" || tag === "TD") {
			copyBoundedIntAttr(from, to, "colspan", 1, 1000);
			copyBoundedIntAttr(from, to, "rowspan", 1, 1000);
		}
		const title = from.getAttribute("title");
		if (title != null && title !== "")
			to.setAttribute("title", title);
	}

	/**
	 * Hard cap on the copier's rebuild-tree depth.  {@code appendSanitizedHtmlChild}/{@code
	 * copySanitizedHtmlChildren} are mutually recursive, one call frame pair per level of nesting in the
	 * attacker-controlled input; with no cap, a payload nested deep enough (a few thousand levels of a single
	 * allowed tag, e.g. {@code <div>} x N) exhausts the JS call stack and throws an uncaught {@code RangeError}
	 * instead of degrading safely.  200 is deliberately generous for any real document (ordinary rich text
	 * nests at most a few dozen levels deep) while being far below where a stack overflow becomes a risk.
	 * Nodes past this depth are dropped (with their subtree) rather than copied -- fail-closed, matching this
	 * copier's drop-on-unknown discipline elsewhere, not a partial/best-effort copy.
	 */
	const SANITIZED_HTML_MAX_DEPTH = 200;

	function appendSanitizedHtmlChild(n, to, doc, depth) {
		if (!n) return;
		if (n.nodeType === 3) {
			const text = n.nodeValue == null ? "" : String(n.nodeValue);
			if (typeof doc?.createTextNode === "function")
				to.appendChild(doc.createTextNode(text));
			return;
		}
		if (n.nodeType !== 1) return;
		if (depth > SANITIZED_HTML_MAX_DEPTH) return;
		const tag = n.tagName ? String(n.tagName).toUpperCase() : "";
		if (SANITIZED_HTML_DROP_TAGS[tag]) return;
		if (!SANITIZED_HTML_ALLOWED_TAGS[tag]) {
			copySanitizedHtmlChildren(n, to, doc, depth + 1);
			return;
		}
		const dest = doc.createElement(tag.toLowerCase());
		copyAllowedSanitizedHtmlAttrs(n, dest);
		copySanitizedHtmlChildren(n, dest, doc, depth + 1);
		to.appendChild(dest);
	}

	function copySanitizedHtmlChildren(from, to, doc, depth) {
		if (!from || !to || !from.childNodes) return;
		for (const n of from.childNodes) appendSanitizedHtmlChild(n, to, doc, depth);
	}

	/**
	 * Paints a SANITIZED_HTML field slot.  Parses with {@code DOMParser} (does not execute script) and copies
	 * allowlisted nodes via {@code createElement}/{@code createTextNode}.  Never assigns {@code innerHTML}.
	 * Missing {@code DOMParser} fails closed to {@code textContent} -- the value is shown as escaped text rather
	 * than painted unchecked, matching fillMarkdownSlot.
	 */
	function fillSanitizedHtmlSlot(el, html) {
		clearElementChildren(el);
		if (html == null || html === "") return;
		const src = String(html);
		const res = parseSanitizedHtmlWrap(src);
		if (res.unsupported) {
			el.textContent = src;
			return;
		}
		if (!res.wrap) return;
		copySanitizedHtmlChildren(res.wrap, el, res.doc, 0);
	}

	const RENDER_ALLOWED_TAGS = { SPAN: 1, A: 1, CODE: 1, DIV: 1 };

	function copyRenderStyle(from, to) {
		if (typeof from.getAttribute !== "function") return;
		const raw = from.getAttribute("style");
		if (raw == null || raw === "") return;
		// The trailing "%" and ";" must stay bound to their own \s* run.  Written as `\s*%?\s*;?\s*$` the three
		// independent \s* runs can split one whitespace tail in O(n^3) ways, so a non-matching style attribute
		// like "width:1" + 4000 spaces + "x" backtracks for ~10s (javascript:S5852).  This form is linear.
		const m = /^\s*width\s*:\s*([+-]?\d+)\s*(?:%\s*)?(?:;\s*)?$/i.exec(String(raw));
		if (!m) return;
		const n = Number(m[1]);
		if (!Number.isInteger(n) || n < 0 || n > 100) return;
		to.setAttribute("style", "width:" + n + "%");
	}

	function copyAllowedRenderAttrs(from, to) {
		if (!from || !to || typeof to.setAttribute !== "function") return;
		if (typeof from.getAttribute !== "function") return;
		const cls = from.getAttribute("class");
		if (cls) to.setAttribute("class", cls);
		if (from.tagName === "A") {
			const href = from.getAttribute("href");
			if (isSafeMarkdownHref(href))
				to.setAttribute("href", href);
		}
		const title = from.getAttribute("title");
		if (title != null && title !== "")
			to.setAttribute("title", title);
		copyRenderStyle(from, to);
		const tabindex = from.getAttribute("tabindex");
		if (tabindex === "0")
			to.setAttribute("tabindex", "0");
		const ts = from.dataset.juneauTs;
		if (ts) {
			const toDate = NS._render?.toDate;
			if (typeof toDate === "function" && toDate(ts))
				to.dataset.juneauTs = ts;
		}
	}

	function appendSanitizedRenderChild(n, to, doc) {
		if (!n) return;
		if (n.nodeType === 3) {
			const text = n.nodeValue == null ? "" : String(n.nodeValue);
			if (typeof doc?.createTextNode === "function")
				to.appendChild(doc.createTextNode(text));
			return;
		}
		if (n.nodeType !== 1) return;
		const tag = n.tagName ? String(n.tagName).toUpperCase() : "";
		if (MARKDOWN_DROP_TAGS[tag]) return;
		if (!RENDER_ALLOWED_TAGS[tag]) {
			copySanitizedRenderChildren(n, to, doc);
			return;
		}
		const dest = doc.createElement(tag.toLowerCase());
		copyAllowedRenderAttrs(n, dest);
		copySanitizedRenderChildren(n, dest, doc);
		to.appendChild(dest);
	}

	function copySanitizedRenderChildren(from, to, doc) {
		if (!from || !to || !from.childNodes) return;
		for (const n of from.childNodes) appendSanitizedRenderChild(n, to, doc);
	}

	function resolveFillRenderer(id) {
		const sink = typeof NS.resolveSinkRenderer === "function" ? NS.resolveSinkRenderer(id) : null;
		if (sink) return sink;
		const frozen = NS._render?.frozenBuiltinIds;
		if (frozen?.indexOf(id) >= 0)
			return null;
		return typeof NS.resolveRenderer === "function" ? NS.resolveRenderer(id) : null;
	}

	/**
	 * Paints a named-renderer detail-field slot.  Resolves built-ins through the frozen sink lookup, rebuilds
	 * the escaped HTML string through a closed tag/attribute allowlist.  Never assigns innerHTML.
	 */
	function mergeRenderMeta(meta, href) {
		const m = {};
		if (meta && typeof meta === "object") {
			for (const k in meta) if (Object.hasOwn(meta, k)) m[k] = meta[k];
		}
		if (href != null) m.href = href;
		return m;
	}

	function fillRenderSlot(slot, value, id, meta, href, fields) {
		clearElementChildren(slot);
		if (value == null || value === "") return;
		const renderer = resolveFillRenderer(id);
		if (!renderer || typeof renderer.display !== "function") {
			slot.textContent = value;
			return;
		}
		const m = mergeRenderMeta(meta, href);
		let html;
		try { html = renderer.display(value, fields, m); }
		catch (e) { // NOSONAR javascript:S2486 -- a throwing renderer falls back to plain text
			slot.textContent = value;
			return;
		}
		if (html == null || html === "") return;
		const res = parseSanitizedHtmlWrap(html);
		if (res.unsupported) {
			slot.textContent = value;
			return;
		}
		if (!res.wrap) return;
		copySanitizedRenderChildren(res.wrap, slot, res.doc);
	}

	function parseDetailFieldRenderMeta(slot) {
		const metaRaw = slot.getAttribute("data-juneau-field-render-meta"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		if (!metaRaw) return {};
		try {
			const parsed = JSON.parse(metaRaw);
			return parsed && typeof parsed === "object" ? parsed : {};
		} catch (e) {
			warn("juneau-views: malformed data-juneau-field-render-meta JSON: " + e);
			return {};
		}
	}

	// NOSONAR javascript:S7761 -- `slot` here comes from an arbitrary caller-supplied DOM subtree (a
	// row-detail panel, but reachable from server-rendered markup or a test double), and is read via
	// getAttribute rather than assumed to expose the full `.dataset` API.
	function paintDetailFieldSlot(slot, map) {
		const key = slot.getAttribute("data-juneau-field"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		const value = Object.hasOwn(map, key) ? scalarFieldValue(map[key]) : "";
		const renderId = slot.getAttribute("data-juneau-field-render"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		if (renderId) {
			const meta = parseDetailFieldRenderMeta(slot);
			const href = slot.getAttribute("data-juneau-field-render-href"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
			fillRenderSlot(slot, value, renderId, meta, href, map);
		} else {
			const fmt = slot.getAttribute("data-juneau-field-format"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
			if (fmt === "markdown")
				fillMarkdownSlot(slot, value);
			else if (fmt === "sanitizedHtml")
				fillSanitizedHtmlSlot(slot, value);
			else
				slot.textContent = value;
		}
	}

	// NOSONAR javascript:S7761 -- same caller-supplied-DOM rationale as paintDetailFieldSlot above.
	function paintDetailTitleSlot(el, map, allow) {
		const tmpl = el.getAttribute("data-juneau-detail-title-template") || ""; // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		el.textContent = tmpl.replace(/\{(\w+)\}/g, function (_, key) {
			if (!allow?.has(key)) return "";
			return Object.hasOwn(map, key) ? scalarFieldValue(map[key]) : "";
		});
	}

	function titleFieldAllowlist(root) {
		const raw = root?.getAttribute?.("data-juneau-title-fields") ?? null;
		if (raw == null || raw === "") return new Set();
		return new Set(String(raw).split(",").map(function (s) { return s.trim(); }).filter(Boolean));
	}

	/**
	 * Fills `[data-juneau-field]` slots from an expand JSON `fields` map.  TEXT slots (the default, and any
	 * unknown format) use textContent only.  {@code data-juneau-field-format="markdown"} slots use
	 * fillMarkdownSlot and {@code "sanitizedHtml"} slots use fillSanitizedHtmlSlot; both copy allowlisted nodes
	 * and neither assigns innerHTML.  Unknown keys are dropped; missing keys and non-scalars become empty.
	 *
	 * Header `{field}` titles are a separate chrome channel: only keys named on the panel's
	 * `data-juneau-title-fields` allowlist (copied from the template at expand time) are substituted.
	 */
	function fillDetailSlots(root, fields) {
		if (!root?.querySelectorAll) return;
		const map = fields && typeof fields === "object" ? fields : {};
		for (const slot of root.querySelectorAll("[data-juneau-field]")) paintDetailFieldSlot(slot, map);
		const allow = titleFieldAllowlist(root);
		for (const el of root.querySelectorAll("[data-juneau-detail-title]")) paintDetailTitleSlot(el, map, allow);
	}

	/**
	 * Resolves the header icon from the views icon registry (trusted sprite markup, same as ribbon buttons).
	 * Unknown names hide the slot.  Kept out of fillDetailSlots so that function stays a textContent-only sink.
	 */
	function resolveDetailHeaderIcon(root) {
		if (!root || typeof root.querySelector !== "function") return;
		const slot = root.querySelector("[data-juneau-detail-icon]");
		if (!slot) return;
		const name = slot.dataset.juneauDetailIcon;
		const icons = window.JuneauViews?.icons;
		const markup = typeof icons?.resolveIcon === "function" ? icons.resolveIcon(name) : null;
		if (!markup) {
			slot.hidden = true;
			slot.textContent = "";
			return;
		}
		slot.hidden = false;
		slot.innerHTML = markup;  // trusted icon-registry sprite markup only - never user data
	}

	/**
	 * Paints an action's message into the first field slot of the section that owns that action button
	 * (in-tab Diagnose findings).  TEXT slots use textContent; markdown slots use fillMarkdownSlot.  Returns whether
	 * the message was painted anywhere.
	 */
	function paintActionMessageIntoDetail(tr, actionId, message) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const panel = tr?._juneauDetailPanel;
		if (!panel || typeof panel.querySelectorAll !== "function") return false;
		const want = String(actionId == null ? "" : actionId);
		if (!want) return false;
		const buttons = panel.querySelectorAll("[data-juneau-action]");
		let btn = null;
		for (const b of buttons) {
			if (b.dataset.juneauAction === want) { btn = b; break; }
		}
		if (!btn) return false;
		const section = btn.closest ? btn.closest("[data-juneau-detail-section]") : null;
		if (!section || typeof section.querySelector !== "function") return false;
		// A field-hosted bar (fieldGrid catalog actions) paints into its OWN field's slot, not the section's first
		// one -- otherwise a button in the second field would paint a message next to the first.  Section- and
		// header-hosted bars are never inside a `.juneau-view-detail-field` container, so they fall through to
		// the section-wide resolve unchanged.
		const fieldContainer = btn.closest ? btn.closest(".juneau-view-detail-field") : null;
		const slot = fieldContainer && section.contains(fieldContainer)
			? fieldContainer.querySelector("[data-juneau-field]")
			: section.querySelector("[data-juneau-field]");
		if (!slot) return false;
		const value = message == null ? "" : String(message);
		if (slot.dataset.juneauFieldFormat === "markdown")
			fillMarkdownSlot(slot, value);
		else
			slot.textContent = value;
		return true;
	}

	// ==================================================================================================================
	// SHARED STRIP WIDGET - TAB-MODE (sectioned FormDef dialogs; helpers.tabStrip)
	// ==================================================================================================================
	//
	// Row-detail no longer converts stacked sections into a framework strip: a region panel is one empty container
	// and the author paints tabs with JuneauViews.helpers.tabStrip.  buildRibbonStrip remains for sectioned FormDef
	// dialogs (appendSectionedDialogForm) and as the primitive helpers.tabStrip wraps.  The widget carries
	// data-juneau-strip-mode="tab" (visual) + role="tablist" (a11y), keeping the visual mode decoupled from the
	// a11y role.
	//
	// Switching tabs is VISIBILITY ONLY: it toggles the `hidden` flag on panes and never refetches.  Labels are
	// painted with textContent, never innerHTML.

	/**
	 * Roving-tabindex keyboard target: given the pressed key, the current tab index and the tab count, returns the
	 * index to move selection to, or -1 for a key this widget does not handle.  Left/Right wrap; Home/End jump to
	 * the ends.  Pure - no DOM - so the arrow-key contract is unit-checkable.
	 *
	 * <p>Generic: shared by every ribbon-format strip (row-detail sections, in-dialog form sections), not detail-only.
	 * The name is historical - the detail strip was the first caller.
	 */
	function detailTabTargetIndex(key, currentIndex, count) {
		if (count <= 0) return -1;
		if (key === "ArrowRight") return (currentIndex + 1) % count;
		if (key === "ArrowLeft") return (currentIndex - 1 + count) % count;
		if (key === "Home") return 0;
		if (key === "End") return count - 1;
		return -1;
	}

	/**
	 * Selects the tab whose section id === `sectionId` in a built strip: exactly one tab carries
	 * aria-selected="true" + tabindex 0 (the rest -1), and exactly one pane is visible (the rest `hidden`).  `tabs`
	 * is the [{btn, pane, id}] array buildRibbonStrip closes over.  DOM-visibility only - never fetches.
	 *
	 * <p>Generic, like detailTabTargetIndex: the historical name predates the second (in-dialog) caller.
	 */
	function activateDetailTab(tabs, sectionId) {
		if (!tabs) return;
		const want = String(sectionId);
		for (const t of tabs) {
			const match = String(t.id) === want;
			t.btn.setAttribute("aria-selected", match ? "true" : "false");
			t.btn.tabIndex = match ? 0 : -1;
			t.pane.hidden = !match;
		}
	}

	/**
	 * Builds a ribbon-format strip from an ordered list of {id, label, pane} items - the SHARED strip builder, with no
	 * knowledge of row details, dialogs, or where the strip is going to be inserted.
	 *
	 * <p>Given N items it returns an unattached ".juneau-view-ribbon-group[data-juneau-strip-mode=tab][role=tablist]"
	 * whose buttons are role="tab" + aria-selected + aria-controls (the pane id) + a roving tabindex, and it stamps
	 * each pane as role="tabpanel" + aria-labelledby (the tab id) + tabindex="0", `hidden` unless it is the initially
	 * selected one.  Click and Left/Right/Home/End move selection (visibility only - nothing is fetched or
	 * re-created), and `onActivate(id, pane)` fires ONCE per activation, after the pane becomes visible.
	 *
	 * <p>The caller owns everything positional and everything domain-specific: where the strip goes in the document,
	 * how ids are minted, which item starts selected, and any pre-pass over the panes (a row detail hides each
	 * section's stacked title because the tab replaces it; a dialog has no title to hide).  That division is what lets
	 * the row-detail caller keep its exact DOM while a dialog reuses the same keyboard and aria wiring.
	 *
	 * <p>Opens NO layer: a strip is a layout of the surface it sits on.  An in-dialog strip therefore costs nothing
	 * against MAX_DIALOG_DEPTH, and anything a pane's controls open goes through the shared pushLayer stack as usual.
	 *
	 * @param items Ordered [{id, label, pane}]; `pane` may be null for a strip with no panes to toggle.
	 * @param opts {className, testId, tabId(i), paneId(i), activeIndex, onActivate(id, pane)} - all optional.
	 * @return {strip, tabs, activate(id)}, or null when there is nothing to build.
	 */
	// The pane becomes the tabpanel; hide all but the initially-selected one (visibility only).
	function buildRibbonTab(item, i, o, activeIndex) {
		const pane = item.pane;
		const paneId = o.paneId ? o.paneId(i) : ("juneau-strip-pane-" + i);
		const tabId = o.tabId ? o.tabId(i) : ("juneau-strip-tab-" + i);
		const active = i === activeIndex;
		if (pane) {
			pane.id = paneId;
			pane.setAttribute("role", "tabpanel");
			pane.setAttribute("aria-labelledby", tabId);
			pane.setAttribute("tabindex", "0");
			pane.hidden = !active;
		}
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-ribbon-btn";
		btn.id = tabId;
		btn.setAttribute("role", "tab");
		btn.dataset.juneauStripTab = item.id;
		btn.setAttribute("aria-controls", paneId);
		btn.setAttribute("aria-selected", active ? "true" : "false");
		btn.tabIndex = active ? 0 : -1;
		btn.textContent = item.label == null ? "" : String(item.label);   // never innerHTML - labels are plain text
		return { btn: btn, pane: pane, id: item.id };
	}

	// Resolves "the tab index the keyboard should treat as current" - the focused tab if one has focus,
	// else the currently-selected tab, else the first tab.
	function currentRibbonTabIndex(tabs) {
		const focused = (typeof document !== "undefined") ? document.activeElement : null;
		for (const [i, t] of tabs.entries())
			if (t.btn === focused) return i;
		for (const [i, t] of tabs.entries())
			if (t.btn.getAttribute("aria-selected") === "true") return i;
		return 0;
	}

	function buildRibbonStrip(items, opts) {
		if (!items?.length) return null;
		const o = opts || {};
		const activeIndex = o.activeIndex == null ? 0 : o.activeIndex;
		const strip = document.createElement("div");
		strip.className = o.className == null ? "juneau-view-ribbon-group" : o.className;
		strip.dataset.juneauStripMode = "tab";
		strip.setAttribute("role", "tablist");
		if (o.testId != null) strip.dataset.testid = o.testId;

		const tabs = [];
		for (const [i, item] of items.entries()) {
			const tab = buildRibbonTab(item, i, o, activeIndex);
			strip.appendChild(tab.btn);
			tabs.push(tab);
		}

		// Fires the optional onActivate(id, pane) after a tab becomes visible.  The row-detail expander uses it to
		// lazily init a newly-shown pane's nested table (a nested DataTable must never be constructed while its pane
		// is hidden - column widths would compute to zero).
		function notifyActivate(sid) {
			if (typeof o.onActivate !== "function") return;
			for (const t of tabs)
				if (String(t.id) === String(sid)) { o.onActivate(t.id, t.pane); return; }
		}

		strip.addEventListener("click", function (e) {
			const btn = e.target?.closest ? e.target.closest("[role=\"tab\"]") : null;
			if (!btn || (strip.contains && !strip.contains(btn))) return;
			const sid = btn.dataset.juneauStripTab;
			activateDetailTab(tabs, sid);
			notifyActivate(sid);
			if (typeof btn.focus === "function") btn.focus();
		});
		strip.addEventListener("keydown", function (e) {
			if (!e) return;
			const idx = currentRibbonTabIndex(tabs);
			const next = detailTabTargetIndex(e.key, idx, tabs.length);
			if (next < 0) return;
			if (typeof e.preventDefault === "function") e.preventDefault();
			const nextBtn = tabs[next].btn;
			const nsid = nextBtn.dataset.juneauStripTab;
			activateDetailTab(tabs, nsid);
			notifyActivate(nsid);
			if (typeof nextBtn.focus === "function") nextBtn.focus();
		});

		return {
			strip: strip,
			tabs: tabs,
			activate: function (sid) { activateDetailTab(tabs, sid); notifyActivate(sid); }
		};
	}

	// ==================================================================================================================
	// STATUS PROBE GROUP - single-select status chips (enhances server-painted markup; JuneauViews.initProbeGroups)
	// ==================================================================================================================
	//
	// A probe group is server-painted markup: a container carrying data-juneau-probe-group (and class .jc-probe-group)
	// wrapping one or more .jc-probe chips, each carrying a status class (.jc-probe-success / -error / -warning / -neutral) and a
	// visible .jc-probe-dot.  Juneau owns SELECTION only: exactly one probe per group is selected (radiogroup/radio
	// semantics with a roving tabindex), and selecting one clears the rest.  The app keeps the click ACTION (a probe
	// click can re-run the underlying check); re-running only repaints a chip's status class, which must NOT disturb
	// selection - so selection is keyed to each probe's IDENTITY (data-juneau-probe), never its DOM order or status
	// class.  Selecting never changes a probe's status colour (that is chrome.css's .jc-probe-<status> palette).
	//
	// The initially-selected probe is declared in markup (aria-checked="true") and shown on the first paint with no
	// round-trip.  onSelect / the "juneau:probe-select" event fire on a real selection CHANGE only (a click that moves
	// selection, or an arrow key) - never on init, on an imperative select(), or on a no-op re-click of the selected
	// probe.  A disabled probe (.is-disabled or [aria-disabled="true"], reusing the pill disabled look) is skipped by
	// the roving focus and is not selectable.  An empty group is a no-op: nothing is focusable and nothing is selected.

	const PROBE_GROUP_ATTR = "data-juneau-probe-group";
	const PROBE_ID_ATTR = "data-juneau-probe";

	/** The element's class string: the `class` attribute when non-empty, else `className` when it is a string, else "". */
	function classStringOf(el) {
		const attr = typeof el.getAttribute === "function" ? el.getAttribute("class") : null;
		if (attr != null && attr !== "") return attr;
		return typeof el.className === "string" ? el.className : "";
	}

	/** True if a probe is disabled: carries the shared `is-disabled` class or `aria-disabled="true"`. */
	function probeIsDisabled(el) {
		if (!el) return true;
		const cn = classStringOf(el);
		if (cn?.split(/\s+/).includes("is-disabled")) return true;
		return el.getAttribute ? el.getAttribute("aria-disabled") === "true" : false;
	}

	/** The .jc-probe chips this group OWNS - one whose nearest enclosing group is exactly `group` (nested groups keep their own). */
	function probesInGroup(group) {
		const out = [];
		const all = group?.querySelectorAll?.(".jc-probe") ?? [];
		for (const el of all) {
			const owner = el.closest ? el.closest("[" + PROBE_GROUP_ATTR + "]") : group;
			if (owner === group) out.push(el);
		}
		return out;
	}

	/** A probe's stable identity: its authored data-juneau-probe, else an index-derived id stamped once so repaints keep it. */
	function probeIdentity(el, i) {
		const existing = el.getAttribute ? el.getAttribute(PROBE_ID_ATTR) : null;
		if (existing != null && existing !== "") return existing;
		const id = "jc-probe-" + i;
		if (el.setAttribute) el.setAttribute(PROBE_ID_ATTR, id);
		return id;
	}

	/**
	 * Roving-tabindex keyboard target for a probe group: given the pressed key, the current index and a per-probe
	 * `enabled` flag array, returns the index to move selection to, or -1 for a key this widget does not handle (or when
	 * no probe is enabled).  Right/Down step forward, Left/Up step back - both skip disabled probes and wrap; Home/End
	 * jump to the first/last ENABLED probe.  Pure - no DOM - so the arrow-key contract is unit-checkable.
	 */
	function probeTargetIndex(key, currentIndex, enabled) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const n = enabled.length;
		if (n === 0 || !enabled.includes(true)) {
			return -1;
		}
		if (key === "Home") {
			for (let i = 0; i < n; i++) if (enabled[i]) return i;
			return -1;
		}
		if (key === "End") {
			for (let i = n - 1; i >= 0; i--) if (enabled[i]) return i;
			return -1;
		}
		let step = 0;
		if (key === "ArrowRight" || key === "ArrowDown") step = 1;
		else if (key === "ArrowLeft" || key === "ArrowUp") step = -1;
		else return -1;
		let i = currentIndex;
		for (let c = 0; c < n; c++) {
			i = (i + step + n) % n;
			if (enabled[i]) return i;
		}
		return -1;
	}

	/** Reads a probe's stable id attribute, or {@code null} when absent. */
	function idOf(el) { return el?.getAttribute?.(PROBE_ID_ATTR) ?? null; }

	// ---- JuneauViews.bus wraps: probe group + async job ---------------------------------------------------------
	// Additive: each wrap resolves NS.bus at publish time (never at load, so script order cannot matter), is a silent
	// no-op without it, and never throws into its host.

	const BUS_TOPIC_KEY = /^[A-Za-z0-9_.-]{1,128}$/;

	/**
	 * The probe:<key> topic key for a probe group: data-juneau-probe-group's value, else the element id, else null
	 * (that group publishes nothing).  A key outside the topic-key grammar is also null.
	 */
	function probeGroupTopicKey(group) {
		const k = group?.getAttribute?.(PROBE_GROUP_ATTR) || group?.getAttribute?.("id") || null;
		return k && BUS_TOPIC_KEY.test(k) ? k : null;
	}

	/**
	 * Publishes probe:<group> {schemaVersion:1, group, id}.  Called ONLY from enhanceProbeGroup's emit(), which selectId
	 * calls only for a user-driven change - so the default selection, select() and re-clicks never publish.
	 */
	function publishProbeSelection(group, id) {
		const bus = NS.bus;
		const key = probeGroupTopicKey(group);
		if (!bus || !key) return;
		if (!group._juneauProbeBus) {
			const owner = bus.owner("probe:" + key);
			// A page script that already claimed probe:<key> wins: the wrap steps aside (the bus reports the E-JS-49).
			try { owner.claim("probe:" + key); group._juneauProbeBus = { owner: owner }; }
			catch { group._juneauProbeBus = { off: true }; }
		}
		if (group._juneauProbeBus.off) return;
		group._juneauProbeBus.owner.publish("probe:" + key, { schemaVersion: 1, group: key, id: id });
	}

	const JOB_STATE_BY_OUTCOME = { "success": "succeeded", "cancelled": "cancelled", "cancelled-after-effect": "cancelled" };
	const JOB_OWNERS = new Map();   // jobId -> owner | null (null: another owner, e.g. a bridge, holds job:<jobId>)

	/**
	 * Mirrors an async job's lifecycle onto job:<jobId>: "start" -> running, "progress" -> running with the progress
	 * text, "result" -> succeeded / cancelled / failed (+ result).  A stream error publishes nothing: an interrupted
	 * stream says nothing about the job, which may still be running server-side.
	 */
	function publishJobEvent(started, kind, data) {
		const bus = NS.bus;
		const jobId = started?.jobId;
		if (!bus || typeof jobId !== "string" || !BUS_TOPIC_KEY.test(jobId)) return;
		let payload;
		if (kind === "start") payload = { schemaVersion: 1, jobId: jobId, state: "running" };
		else if (kind === "progress") payload = { schemaVersion: 1, jobId: jobId, state: "running", message: String(data) };
		else if (kind === "result") payload = data
			? { schemaVersion: 1, jobId: jobId, state: JOB_STATE_BY_OUTCOME[normalizeOutcome(data)] || "failed", result: data }
			: { schemaVersion: 1, jobId: jobId, state: "failed", message: t("juneau.views.job.noReadableResult", "the job produced no readable result") };
		else return;
		try {
			let owner = JOB_OWNERS.get(jobId);
			if (owner === undefined) {
				owner = bus.owner("job:" + jobId);
				// A job:<id> topic a bridge owns is server-authoritative: the local wrap stays silent.
				try { owner.claim("job:" + jobId); } catch { owner = null; }
				JOB_OWNERS.set(jobId, owner);
			}
			if (owner) owner.publish("job:" + jobId, payload);
		} catch { /* a bus failure must never reach the job stream's host */ }
		if (kind === "result") JOB_OWNERS.delete(jobId);   // terminal: the claim stays on the bus, the map must not grow
	}

	/**
	 * Enhances a server-painted probe group in place: wires radiogroup/radio roles, the roving tabindex, click and
	 * arrow-key selection, and returns an imperative handle {group, getSelected(), select(idOrEl), repaint()}.
	 * Idempotent - a second call on the same group returns the handle from the first (stored on group._juneauProbeCtl).
	 *
	 * @param group The container element carrying data-juneau-probe-group.
	 * @param opts {onSelect(id, probe, group)} - optional; fires on a real selection change only.
	 * @return The control handle, or null when `group` is falsy.
	 */
	function enhanceProbeGroup(group, opts) { // NOSONAR javascript:S3776 - probe-group enhancement wires keyboard, ARIA and bus handling in one closure; splitting would scatter shared state
		if (!group) return null;
		if (group._juneauProbeCtl) return group._juneauProbeCtl;
		const o = opts || {};
		let onSelect = typeof o.onSelect === "function" ? o.onSelect : null;
		let selectedId = null;

		if (group.setAttribute) group.setAttribute("role", "radiogroup");

		function probes() { return probesInGroup(group); }
		function findById(id) {
			if (id == null) return null;
			for (const el of probes()) if (idOf(el) === id) return el;
			return null;
		}

		// Stamp identity + role on each probe once, so selection survives status repaints (identity, not DOM order).
		for (const [i, el] of probes().entries()) {
			probeIdentity(el, i);
			if (el.getAttribute && el.getAttribute("role") !== "radio" && el.setAttribute) el.setAttribute("role", "radio");
		}

		// Repaints aria-checked (by identity) and the roving tabindex: the single tab stop is the selected probe, or the
		// first enabled probe when nothing is selected.  Selection colour is chrome.css's job; this touches only state.
		function paint() { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
			const list = probes();
			const enabled = list.map(function (el) { return !probeIsDisabled(el); });
			let tabStop = -1;
			for (const [i, el] of list.entries()) {
				const checked = idOf(el) === selectedId;
				if (el.setAttribute) el.setAttribute("aria-checked", checked ? "true" : "false");
				if (checked && enabled[i]) tabStop = i;
			}
			if (tabStop < 0) for (let i = 0; i < list.length; i++) if (enabled[i]) { tabStop = i; break; }
			for (const [i, el] of list.entries()) el.tabIndex = (i === tabStop) ? 0 : -1;
		}

		function emit(id) {
			const el = findById(id);
			if (onSelect) onSelect(id, el, group);
			if (typeof group.dispatchEvent === "function" && typeof CustomEvent === "function")
				group.dispatchEvent(new CustomEvent("juneau:probe-select", { detail: { id: id, probe: el, group: group } }));
			// Bus last, so a throwing subscriber can never pre-empt the app's own callback or event.  emit() runs only
			// for a user-driven change (selectId's `changed && notify`), so probe:<group> is never published for the
			// default selection.
			publishProbeSelection(group, id);
		}

		// Selects by identity.  `notify` gates onSelect/the event/the probe:<group> bus message (false for init +
		// imperative select()); an unknown or disabled id is rejected, and re-selecting the current id is a no-op that
		// never notifies.
		function selectId(id, notify) {
			const el = findById(id);
			if (!el || probeIsDisabled(el)) return false;
			const changed = id !== selectedId;
			selectedId = id;
			paint();
			if (changed && notify) emit(id);
			return changed;
		}

		// Initial selection: the first enabled probe marked aria-checked="true" in markup, else the first enabled probe.
		// An empty or all-disabled group leaves nothing selected (paint still clears aria-checked and the tab stop).
		// Named distinctly from the row-selection checkbox initializer so source-shape scanners do not collide.
		(function initProbeSelection() {
			const list = probes();
			if (!list.length) return;
			let initial = null;
			for (const el of list)
				if (!probeIsDisabled(el) && el.getAttribute?.("aria-checked") === "true") { initial = idOf(el); break; }
			if (initial == null)
				for (const el of list) if (!probeIsDisabled(el)) { initial = idOf(el); break; }
			if (initial != null) selectId(initial, false);
			else paint();
		})();

		group.addEventListener("click", function (e) {
			const t = e?.target;
			const el = t?.closest?.(".jc-probe") ?? null;
			if (!el) return;
			const owner = el.closest ? el.closest("[" + PROBE_GROUP_ATTR + "]") : group;
			if (owner !== group) return;          // a click on a nested group's probe is not ours
			if (probeIsDisabled(el)) return;
			selectId(idOf(el), true);              // re-click of the selected probe is a no-op inside selectId
			if (typeof el.focus === "function") el.focus();
		});

		group.addEventListener("keydown", function (e) {
			if (!e) return;
			const list = probes();
			if (!list.length) return;
			const enabled = list.map(function (el) { return !probeIsDisabled(el); });
			let current = -1;
			const focused = (typeof document !== "undefined") ? document.activeElement : null;
			for (const [i, el] of list.entries()) if (el === focused) { current = i; break; }
			if (current < 0) for (const [i, el] of list.entries()) if (idOf(el) === selectedId) { current = i; break; }
			const next = probeTargetIndex(e.key, current, enabled);
			if (next < 0) return;
			if (typeof e.preventDefault === "function") e.preventDefault();
			const nextEl = list[next];
			selectId(idOf(nextEl), true);
			if (typeof nextEl.focus === "function") nextEl.focus();
		});

		const ctl = {
			group: group,
			getSelected: function () { return findById(selectedId); },
			// Imperative selection: never notifies (matches init).  Accepts an id string or a probe element.
			select: function (idOrEl) {
				const id = (typeof idOrEl === "string") ? idOrEl : idOf(idOrEl);
				return selectId(id, false);
			},
			repaint: paint,
			_setOnSelect: function (fn) { onSelect = (typeof fn === "function") ? fn : null; }
		};
		group._juneauProbeCtl = ctl;
		return ctl;
	}

	/** Enhances every probe group under `root` (default: document).  Idempotent per group. */
	function initProbeGroups(root) {
		const scope = root || document;
		const groups = scope.querySelectorAll ? scope.querySelectorAll("[" + PROBE_GROUP_ATTR + "]") : [];
		for (const g of groups) enhanceProbeGroup(g);
	}

	// The detail-hosted bar slot (client-painted; attribute names are shared with the console shell).  DETAIL_BAR_MARKER carries
	// the slot identity; DETAIL_BAR_META finds the id-less sidecar the <template> ships; DETAIL_BAR_SIDECAR_PREFIX is
	// the prefix the console shell's chrome section's readSidecar() concatenates - which is exactly why the minted
	// MARKER is suffix-only, so the prefix is never doubled.
	const DETAIL_BAR_MARKER = "data-juneau-bar-slot";
	const DETAIL_BAR_META = "data-juneau-bar-meta";
	const DETAIL_BAR_SIDECAR_PREFIX = "juneau-bar:";
	// Stamped on the ribbon once a bar slot trails it, so the stylesheet can narrow the ribbon track to its own
	// content and let the two share a line - a styling hook, not a state machine, and no :has() selector needed.
	const STRIP_TRAILED_ATTR = "data-juneau-strip-trailed";

	/** The bar-slot region a detail panel owns directly (never one belonging to a nested table's own panel). */
	function detailBarSlotIn(panel) {
		if (!panel || typeof panel.querySelectorAll !== "function") return null;
		const found = panel.querySelectorAll("[" + DETAIL_BAR_MARKER + "]");
		for (const f of found)
			if (!f.closest || f.closest(".juneau-view-detail-panel") === panel) return f;
		return found.length ? found[0] : null;
	}

	/**
	 * Moves a detail panel's server-painted bar-slot region to the TRAILING position of the ribbon `strip`.
	 *
	 * <p>This step belongs to the DETAIL caller, not to a generic strip builder: the strip is assembled client-side
	 * from a server-painted stack, so a region emitted inside the row-expand {@code <template>} would otherwise be
	 * left behind at the bottom of the panel.  Keeping it a peer function (callable after an author-painted ribbon
	 * rather than baked into a generic strip builder) is deliberate, so a later generic strip builder does not
	 * inherit a detail-only concern.
	 *
	 * <p>IDEMPOTENT: the region is MOVED, never re-created, and a call that finds it already trailing the strip does
	 * nothing - so re-running over the same panel yields no duplicate and no orphan.  With no strip (a single-section
	 * detail has none, and none is synthesized for it) the region is left exactly where the server anchored it.
	 *
	 * @return true when this call actually moved the region.
	 */
	function relocateDetailBarSlot(panel, strip) {
		if (!strip || !panel || typeof panel.insertBefore !== "function") return false;
		const region = detailBarSlotIn(panel);
		if (!region || region === strip) return false;
		if (typeof strip.setAttribute === "function") strip.setAttribute(STRIP_TRAILED_ATTR, "1");
		if (strip.nextSibling === region) return false;          // already trailing the ribbon
		panel.insertBefore(region, strip.nextSibling);
		return true;
	}

	/**
	 * Mints per-row DOM identity on the bar-slot region a just-cloned detail panel carries, and on its id-less
	 * sidecar.
	 *
	 * <p>Two rows can be expanded at once, so the author's {@code BarSlot.id} is not a usable DOM identity: both
	 * clones would answer the same {@code getElementById("juneau-bar:" + authorId)}.  Identity is therefore per
	 * expanded row INSTANCE: the marker becomes {@code "<parentId>:<rowId>"} and the sidecar id becomes
	 * {@code "juneau-bar:<parentId>:<rowId>"}.  The marker is deliberately SUFFIX-ONLY - the console shell's chrome
	 * section reads a sidecar as {@code readSidecar("juneau-bar:", marker)}, so a prefixed marker would double the
	 * prefix.
	 *
	 * <p>{@code parentId} is the parent table's MINTED id (its DOM identity, from viewSidecarKey), not the author
	 * {@code ViewDef.id}, so two cards hosting the same authored view never collide.  The author {@code BarSlot.id}
	 * itself is left untouched; uniqueness is enforced at {@code RowDetailDef} / {@code ModalDef} validate.
	 *
	 * @return The minted suffix, or null when this panel carries no bar slot.
	 */
	function mintDetailBarSlotIdentity(panel, parentId, rowId) {
		const region = detailBarSlotIn(panel);
		if (!region) return null;
		const authorId = region.getAttribute(DETAIL_BAR_MARKER);
		const suffix = (parentId == null ? "" : String(parentId)) + ":" + (rowId == null ? "" : String(rowId));
		region.setAttribute(DETAIL_BAR_MARKER, suffix);
		const sidecars = panel.querySelectorAll("[" + DETAIL_BAR_META + "]");
		for (const s of sidecars)
			if (s.getAttribute(DETAIL_BAR_META) === authorId) {
				s.setAttribute("id", DETAIL_BAR_SIDECAR_PREFIX + suffix);
				break;
			}
		return suffix;
	}

	/**
	 * Collapse-time teardown for a detail bar slot: drops the minted sidecar element id, so once the child row's DOM
	 * is detached no document id lookup can still resolve into it.  The sibling rows' own sidecars are untouched, and
	 * a later re-expand mints a fresh identity onto a fresh clone.
	 */
	function teardownDetailBarSlot(panel) {
		if (!panel || typeof panel.querySelectorAll !== "function") return;
		const sidecars = panel.querySelectorAll("[" + DETAIL_BAR_META + "]");
		for (const s of sidecars)
			if (typeof s.removeAttribute === "function") s.removeAttribute("id");
	}

	/**
	 * Enhances a freshly-INSERTED detail panel's bar slot through the console shell's chrome section
	 * ({@code window.JuneauConsole.chrome}, absorbed from the retired standalone chrome script).
	 *
	 * <p>Chrome scans for bar slots on DOMContentLoaded only, so a slot cloned from a {@code <template>} on
	 * row-expand would never be enhanced.  initAll() is document-wide and idempotent (it shares a wired marker with
	 * wireSafeActions, so re-running cannot double-bind an already-wired page-header control), which makes calling it
	 * again the correct enhance-on-insert seam.  This is DEMAND work only - no timer is started here or there.
	 *
	 * <p>Must run AFTER the panel is in the document (initAll queries the document) and after the relocate step.
	 * A no-op when the panel has no bar slot.  When the panel has one but juneau-console.js is not loaded, the slot
	 * stays un-hydrated and this logs a console.error, because every page that loads the views toolkit must also
	 * load the shell (C1-D5).
	 *
	 * @return true when chrome was asked to re-scan.
	 */
	function enhanceChromeInPanel(panel) {
		if (!detailBarSlotIn(panel)) return false;
		const chrome = typeof window !== "undefined" ? window.JuneauConsole?.chrome : null;
		if (!chrome || typeof chrome.initAll !== "function") {
			window.console?.error?.("[juneau-views] bar slot not hydrated: juneau-console.js is not loaded");
			return false;
		}
		chrome.initAll();
		return true;
	}

	// A pill is a <span role="button">, where the .disabled property is inert - reflect the disabled state
	// via aria-disabled + an .is-disabled class instead (activatePillAction ignores either).
	// NOSONAR javascript:S7761 -- deliberately duck-types the element: hasAttribute is probed for
	// existence first (some lightweight test-harness mocks only implement a dataset facade), falling
	// back to dataset so both real DOM elements and those mocks are recognized uniformly.
	function isActionRefPill(b) {
		return b.getAttribute?.("role") === "button"
			&& (b.hasAttribute ? b.hasAttribute("data-juneau-pill") : b.dataset.juneauPill != null); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
	}

	function setPillDisabledVisual(b, enabled) {
		if (enabled) {
			b.removeAttribute("aria-disabled");
			if (b.classList?.remove) b.classList.remove("is-disabled");
		} else {
			b.setAttribute("aria-disabled", "true");
			if (b.classList?.add) b.classList.add("is-disabled");
		}
	}

	/** Enables or disables ActionRef buttons; SafeAction.COLLAPSE is never touched. */
	function setActionRefEnabled(root, enabled) {
		if (!root?.querySelectorAll) return;
		for (const b of root.querySelectorAll("[data-juneau-action]")) {
			b.disabled = !enabled;
			if (isActionRefPill(b)) setPillDisabledVisual(b, enabled);
		}
	}

	/** Hides ActionRef buttons (404/500 / contract-fail closed) while leaving COLLAPSE in place. */
	function hideActionRefs(root) {
		if (!root?.querySelectorAll) return;
		const buttons = root.querySelectorAll("[data-juneau-action]");
		for (const b of buttons) {
			b.disabled = true;
			b.hidden = true;
		}
	}

	// ==================================================================================================================
	// STATE-CONDITIONAL ACTIONREF RULES
	// ==================================================================================================================
	//
	// An author can gate one ActionRef on the row's own state (`ActionRef.enabledWhen`).  The server stamps the rules
	// onto the button as JSON and emits a hidden sibling node per gated button for the reason text; this pass
	// evaluates them at expand-fill time against the expand GET's `fields` map - the same already-validated payload
	// the field slots are filled from, never the parent DataTables row.
	//
	// Two properties this pass must never break:
	//
	//   DISABLE-ONLY.  It sets `disabled = true` and never `disabled = false`, so it cannot resurrect a button that
	//   setActionRefEnabled is holding disabled mid-lifecycle or that hideActionRefs closed after a failed expand.
	//   It layers ON TOP of that gate rather than competing with it.  There is no hide/show branch: a gated action is
	//   rendered present-but-disabled, never removed, so the bar's contents do not jump between rows.
	//
	//   BOTH REASON CHANNELS, ALWAYS.  `title` serves the pointer user and `aria-describedby` serves assistive tech -
	//   a disabled control's tooltip is unreliable on its own.  Both are set together and cleared together, or a
	//   re-enabled button keeps announcing why it used to be unavailable.

	const ACTION_RULES_ATTR = "data-juneau-action-rules";
	const ACTION_DESC_ATTR = "data-juneau-action-desc";
	const ACTION_DESC_ID_PREFIX = "juneau-action-desc:";

	/**
	 * Reads one button's declared rules.  A malformed attribute warns and gates NOTHING rather than disabling the
	 * button: the rule is presentation only (the server re-reads the row's state and refuses on its own authority),
	 * so the safe direction here is the pre-rule behaviour, not a bar of dead buttons.  The server does not validate the attribute's JSON, so a
	 * malformed value is a toolkit/authoring bug surfaced only by this warning.
	 */
	function parseActionRefRules(btn) {
		const raw = btn.getAttribute(ACTION_RULES_ATTR);
		if (!raw) return [];
		try {
			const parsed = JSON.parse(raw);
			return Array.isArray(parsed) ? parsed : [];
		} catch (e) {
			warn("juneau-views: malformed " + ACTION_RULES_ATTR + " JSON: " + e);
			return [];
		}
	}

	/** Whether one rule matches the expand payload's `fields` map (a matching rule leaves the action offered). */
	function actionRuleMatches(rule, map) {
		if (rule?.field == null) return true;
		// FAIL CLOSED on a field the payload does not carry.  RowDetailDef.validate rejects a rule keyed on an
		// undeclared field at startup, so an absent key here is a broken expand contract rather than a state to
		// interpret - including for `absent`, which tests a field that came back empty, not one that never came.
		if (!Object.hasOwn(map, rule.field)) return false;
		const raw = map[rule.field];
		const present = raw != null && String(raw) !== "";
		switch (rule.op) {
			case "eq": return String(raw) === String(rule.value);
			case "ne": return String(raw) !== String(rule.value);
			case "present": return present;
			case "absent": return !present;
			default: return true;
		}
	}

	/**
	 * The FIRST rule that does not match, in the author's declared order, or null when every rule matches.  Stopping
	 * at the first failure is what makes the author's ordering the priority mechanism - no severity field, no
	 * concatenated reasons, no most-specific-rule heuristic.
	 */
	function firstFailingActionRule(rules, map) {
		for (const r of rules)
			if (!actionRuleMatches(r, map)) return r;
		return null;
	}

	/** This button's hidden reason node: the sibling in the same bar stamped with the same action id. */
	function actionDescNodeFor(btn) {
		const parent = btn.parentNode;
		if (!parent || typeof parent.querySelectorAll !== "function") return null;
		const want = btn.getAttribute("data-juneau-action"); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		for (const n of parent.querySelectorAll("[" + ACTION_DESC_ATTR + "]"))
			if (n.getAttribute(ACTION_DESC_ATTR) === want) return n;
		return null;
	}

	function disableActionRefForRule(btn, rule) {
		btn.disabled = true;
		// A pill's `.disabled` property is inert, so mirror what setActionRefEnabled does for one.
		if (isActionRefPill(btn)) setPillDisabledVisual(btn, false);
		const reason = rule.reason == null ? "" : String(rule.reason);
		btn.setAttribute("title", reason);
		const desc = actionDescNodeFor(btn);
		if (!desc) return;
		desc.textContent = reason;   // textContent only, like the rest of the detail fill path - never innerHTML
		const id = desc.getAttribute("id");
		if (id) btn.setAttribute("aria-describedby", id);
	}

	/** Drops both reason channels.  Deliberately does NOT touch `disabled` - see DISABLE-ONLY above. */
	function clearActionRefRuleReason(btn) {
		if (typeof btn.removeAttribute === "function") {
			btn.removeAttribute("title");
			btn.removeAttribute("aria-describedby");
		}
		const desc = actionDescNodeFor(btn);
		if (desc) desc.textContent = "";
	}

	/**
	 * Evaluates every gated ActionRef under `root` against the expand GET's `fields` map, disabling the ones whose
	 * rules do not match and clearing the reason channels on the ones whose rules do.
	 *
	 * <p>Runs after setActionRefEnabled on the success path, so the lifecycle gate decides whether a button may be
	 * enabled at all and this pass only ever narrows that further.  Re-runs on a post-REDRAW re-expand, which is a
	 * fresh expand GET through the same path.
	 */
	function applyActionRefRules(root, fields) {
		if (!root?.querySelectorAll) return;
		const map = fields && typeof fields === "object" ? fields : {};
		for (const b of root.querySelectorAll("[" + ACTION_RULES_ATTR + "]")) {
			const failing = firstFailingActionRule(parseActionRefRules(b), map);
			if (failing) disableActionRefForRule(b, failing);
			else clearActionRefRuleReason(b);
		}
	}

	/**
	 * Per-row DOM identity for the reason nodes a cloned detail `<template>` carries: one id per gated button,
	 * qualified by the parent table's sidecar key AND the row id, so N simultaneously-expanded rows never point two
	 * buttons' `aria-describedby` at one node.  Same minting discipline as the bar-slot sidecar next door.
	 */
	function mintActionDescIdentity(panel, parentId, rowId) {
		if (!panel || typeof panel.querySelectorAll !== "function") return;
		const suffix = (parentId == null ? "" : String(parentId)) + ":" + (rowId == null ? "" : String(rowId));
		for (const n of panel.querySelectorAll("[" + ACTION_DESC_ATTR + "]"))
			n.setAttribute("id", ACTION_DESC_ID_PREFIX + suffix + ":" + n.getAttribute(ACTION_DESC_ATTR));
	}

	/** Whether `action` is listed in the row menu (a `present="inline"` action is fired from its pill / edit cell only). */
	function isMenuRowAction(action) {
		return action?.present !== "inline";
	}

	/** Whether the view has any action the row menu can list; when none, the actions column and its trigger are omitted. */
	function hasMenuRowActions(viewDef) {
		return !!viewDef?.rowActions?.some(isMenuRowAction);
	}

	function findRowActionById(viewDef, id) {
		const actions = viewDef?.rowActions || [];
		for (const a of actions)
			if (a?.id === id) return a;
		return null;
	}

	// ==================================================================================================================
	// VISIBILITY RULES - declarative hide-when-irrelevant, shared by row actions, detail fields, regions, ribbon items
	// ==================================================================================================================
	//
	// A rule is {field, op, value?} with op one of eq/ne/present/absent/in/contains; a list of rules is an AND.  This
	// is deliberately NOT actionRuleMatches: that evaluator keeps its string-coerced eq and its own fail-closed
	// `absent` for enabledWhen, and changing it would change every existing disabled-with-reason gate.  Here `field`
	// is a dotted path, comparison is strict, and a field absent from the evaluation map fails closed for every op
	// except `absent`.  JuneauViews.rules.test is held to the same corpus as the Java VisibilityRule.test.
	//
	// The evaluation map is the row plus the page's facts under `facts` (row actions, detail fields, regions), or the
	// facts alone (ribbon items).  Hiding is presentation only - the endpoint must still authorize.

	const RULE_FIELD_MISSING = {};

	function ruleValueAt(map, dottedPath) {
		let cur = map;
		for (const part of String(dottedPath).split(".")) {
			if (cur === null || typeof cur !== "object" || !(part in cur)) return RULE_FIELD_MISSING;
			cur = cur[part];
		}
		return cur;
	}

	function isBlankRuleValue(v) {
		return v === null || v === undefined || String(v).trim() === "";
	}

	function visibilityRuleMatches(rule, map) {
		const actual = ruleValueAt(map, rule?.field);
		const missing = actual === RULE_FIELD_MISSING;
		switch (rule?.op) {
			case "eq": return !missing && actual === rule.value;
			case "ne": return !missing && actual !== rule.value;
			case "present": return !missing && !isBlankRuleValue(actual);
			case "absent": return missing || isBlankRuleValue(actual);
			case "in": return !missing && Array.isArray(rule.value) && rule.value.includes(actual);
			case "contains": return !missing && Array.isArray(actual) && actual.includes(rule.value);
			default:
				// E-JS-73: an unknown op hides the element (fail closed) but never throws, so the rest of the table still renders.
				console.error("[juneau-views] E-JS-73: visibleWhen rule on field '" + rule?.field + "' has unknown op '" + rule?.op + "'");
				return false;
		}
	}

	/** True when every rule matches `map`; null/empty matches; a single rule object is a list of one. */
	function evaluateRules(rules, map) {
		if (rules === null || rules === undefined) return true;
		const list = Array.isArray(rules) ? rules : [rules];
		const scope = map && typeof map === "object" ? map : {};
		return list.every(function (r) { return visibilityRuleMatches(r, scope); });
	}

	/** The mounted console page's top-level `facts`, or `{}` when there is no console page or it declares none. */
	function pageFacts() {
		let contract = null;
		try { contract = window.JuneauConsole?.contract?.(); } catch (e) { contract = null; } // NOSONAR javascript:S2486 - the failure is an expected outcome here and the fallback handles it
		const facts = contract?.facts;
		return facts && typeof facts === "object" ? facts : {};
	}

	/** The evaluation map for a row-level element: the row's own fields plus the page facts under `facts`. */
	function rowRuleScope(rowData) {
		return { ...(rowData && typeof rowData === "object" ? rowData : {}), facts: pageFacts() };
	}

	/** Whether `action` is shown for the row; an action with no `visibleWhen` always is. */
	function isRowActionVisible(action, rowData) {
		const rules = action?.visibleWhen;
		// Only null or an empty array is "no gate"; a single rule object is a gate (evaluateRules reads it as a list of one).
		return rules == null || Array.isArray(rules) && !rules.length || evaluateRules(rules, rowRuleScope(rowData));
	}

	// ==================================================================================================================
	// ROWACTION.ENABLEDWHEN - row-state disable-with-reason gate
	// ==================================================================================================================
	//
	// A RowAction can declare `enabledWhen` rules gating it on the row's OWN already-fetched data (never a new
	// server round trip).  This reuses the SAME fail-closed evaluator the detail-panel ActionRef state rules use
	// above (actionRuleMatches / firstFailingActionRule) - never evaluateRowClassRules, which is not fail-closed on
	// a missing key.  Every one of the three RowAction activation surfaces (buildRowActionMenu, activatePillAction,
	// openFormActionDialog) evaluates this per row and re-checks it again right before firing, so a gated-and-failing
	// action can never activate even if its visual disabled state is somehow bypassed.  Disabled, never hidden - both
	// reason channels (native `title` + `aria-describedby`), same convention as the ActionRef rules above.

	const ROW_ACTION_DESC_ATTR = "data-juneau-row-action-desc";
	const ROW_ACTION_DESC_ID_PREFIX = "juneau-row-action-desc:";
	let rowActionDescSeq = 0;

	/**
	 * The FIRST declared `enabledWhen` rule that does not match `rowData`, or null when the action is ungated or
	 * every rule matches.  `rowData` missing/not-an-object evaluates against `{}`, which fails closed on every
	 * field-keyed rule (Object.hasOwn({}, field) is always false) - so a row whose data could not be resolved never
	 * lets a gated action through.
	 */
	function firstFailingRowActionRule(action, rowData) {
		const raw = action?.enabledWhen;
		if (raw == null || Array.isArray(raw) && !raw.length) return null;
		const map = rowData && typeof rowData === "object" ? rowData : {};
		return firstFailingActionRule(Array.isArray(raw) ? raw : [raw], map);
	}

	/** This table's already-fetched data for `tr` via DataTables' own row API (the openCellPopover lookup pattern). */
	function rowDataForTr(ctx, tr) {
		if (!tr && ctx?._rowOverride) return ctx._rowOverride;   // a chart card's click: the clicked point stands in for the row
		const dt = ctx?.dataTable;
		if (!dt || !tr || typeof dt.row !== "function") return null;
		const row = dt.row(tr);
		return typeof row?.data === "function" ? row.data() : null;
	}

	/**
	 * Creates a fresh hidden sibling reason node right after `el` and wires `el`'s `aria-describedby` at it; also
	 * sets `el`'s `title`.  Both reason channels, always - mirrors disableActionRefForRule's convention above.  A
	 * fresh node per call is safe here: every call site re-paints `el` itself on each draw/open, so the old sibling
	 * is discarded with it rather than accumulating.
	 */
	function attachRowActionDescNode(el, reason) {
		const text = reason == null ? "" : String(reason);
		el.setAttribute("title", text);
		const desc = document.createElement("span");
		desc.setAttribute(ROW_ACTION_DESC_ATTR, "1");
		desc.setAttribute("hidden", "hidden");
		const id = ROW_ACTION_DESC_ID_PREFIX + String(++rowActionDescSeq);
		desc.setAttribute("id", id);
		desc.textContent = text;   // textContent only, never innerHTML
		if (el.parentNode) el.parentNode.insertBefore(desc, el.nextSibling);
		el.setAttribute("aria-describedby", id);
	}

	/** Disables a row-action `<button>` (menu item / dialog-action control) for a failing `enabledWhen` rule. */
	function disableRowActionControl(control, reason) {
		control.disabled = true;
		attachRowActionDescNode(control, reason);
	}

	/** Visually disables an action-bound cell pill (no native `disabled`) for a failing `enabledWhen` rule. */
	function disableRowActionPill(pill, reason) {
		setPillDisabledVisual(pill, false);
		attachRowActionDescNode(pill, reason);
	}

	/**
	 * Client-side visual gate for action-bound cell pills, evaluated once per drawn row against the SAME rowData
	 * DataTables just handed `createdRow` - no lookup needed.  Runs from the createdRow hook (assembleFullColumnArray),
	 * alongside stampRowId, so every row action's pills are gated at the same point stampRowId already runs at.
	 */
	function applyRowActionPillGates(rowEl, rowData, viewDef) {
		if (!rowEl || typeof rowEl.querySelectorAll !== "function" || !viewDef?.rowActions?.length) return;
		for (const pill of rowEl.querySelectorAll("[data-juneau-pill][data-juneau-action]")) {
			const action = findRowActionById(viewDef, pill.dataset.juneauAction);
			if (action && !isRowActionVisible(action, rowData)) {
				pill.hidden = true;
				pill.setAttribute("aria-hidden", "true");
				continue;
			}
			const failing = firstFailingRowActionRule(action, rowData);
			if (failing) disableRowActionPill(pill, failing.reason);
		}
		// The menu trigger has nothing to open when every menu-listed action is hidden for this row (inline actions never count).
		const anyVisible = viewDef.rowActions.some(function (a) { return isMenuRowAction(a) && isRowActionVisible(a, rowData); });
		const trigger = rowEl.querySelector(".juneau-view-action-trigger");
		if (trigger && !anyVisible) trigger.hidden = true;
	}

	/**
	 * Gates the pencil of every `edit` renderer cell on the row: hidden when the action it commits through is not
	 * visible for this row (`visibleWhen`), disabled with the failing rule's reason when `enabledWhen` fails.  An
	 * action the view does not declare hides the pencil and is reported once per table draw.
	 */
	function applyInlineEditGates(rowEl, rowData, viewDef) {
		if (!rowEl || typeof rowEl.querySelectorAll !== "function") return;
		for (const pencil of rowEl.querySelectorAll("[data-juneau-edit]")) {
			const action = findRowActionById(viewDef, pencil.dataset.juneauEdit ?? null);
			if (!action || !isRowActionVisible(action, rowData) || editHasNoChoices(pencil, rowData)) {
				pencil.hidden = true;
				continue;
			}
			const failing = firstFailingRowActionRule(action, rowData);
			if (failing) disableRowActionControl(pencil, failing.reason);
		}
	}

	/**
	 * Wires the row-details expander via DataTables' native child-row API.  ONE delegated click listener on
	 * `table` toggles expand, collapse, and ActionRef submit.  Expand GETs the stamped URL; ActionRef buttons
	 * stay disabled until 2xx + loud contract OK.  SafeAction.COLLAPSE works during loading and after failure.
	 *
	 * <p>"Collapse on redraw" needs no extra code here: DataTables' child-row API does not survive a `draw.dt`.
	 */
	// Returns true when the click was a SafeAction.COLLAPSE click (handled here regardless of outcome).
	function handleDetailSafeCollapseClick(e, dt, ctx) {
		const safeBtn = e.target?.closest ? e.target.closest("[data-juneau-safe=\"collapse\"]") : null;
		if (!safeBtn) return false;
		e.preventDefault();
		e.stopPropagation();
		const panel = safeBtn.closest(".juneau-view-detail-panel");
		const parentTr = panel?._juneauParentTr;
		if (!parentTr) return true;
		const row = dt.row(parentTr);
		if (row?.child?.isShown()) {
			// Removal path 1/5: tear down any enrolled regions in this panel
			// BEFORE the child row DOM is discarded, same reason as the nested-DataTables teardown right below -
			// a torn-down region's in-flight fetch is aborted and its bus subscription released while the panel
			// is still attached, never left to leak with the detached nodes.
			abortDetailTabs(panel);
			NS.regions?.teardownRegionsIn(panel);
			// Destroy any nested DataTables in this panel BEFORE the child row DOM is discarded (otherwise
			// their listeners/timers leak with the detached nodes).
			teardownNestedTables(panel);
			teardownDetailBarSlot(panel);
			row.child.hide();
			parentTr.classList.remove("juneau-view-detail-open");
			setDetailToggleExpanded(parentTr, false);
			publishDetail(ctx, parentTr.getAttribute(ROW_ID_ATTR), false, ctx._detailGeneration?.get(parentTr) || 0);
			notifyPollPausedChange(ctx);
			modelTable(owningViewTable(parentTr) || ctx.table)?._rowCollapsed(parentTr);
		}
		return true;
	}

	// Returns true when the click was a detail-panel ActionRef click (handled here regardless of outcome).
	// A cell pill also carries [data-juneau-action] but lives in a body <td>, not a panel - bail BEFORE
	// preventDefault/stopPropagation so its own table-level handler (initRowActions) still fires and the
	// click is not swallowed.
	function handleDetailActionRefClick(e, table, ctx, viewDef) {
		const actionBtn = e.target?.closest ? e.target.closest("[data-juneau-action]") : null;
		if (!actionBtn) return false;
		const panel = actionBtn.closest(".juneau-view-detail-panel");
		const parentTr = panel?._juneauParentTr;
		if (!parentTr) return true;
		// REGION EXCLUSION: the framework does not act on author-drawn DOM.  This delegate is bound at the TABLE
		// level and matches [data-juneau-action] anywhere beneath it - including inside a region container in a
		// detail panel - so a populate that paints its own action button would otherwise have its click routed
		// into submitRowAction, i.e. a POST with no idempotency key and no dialog seam.  A populate that WANTS
		// the library's write path calls ctx.write(...) / showActionDialog(...) explicitly.
		//
		// Return true (handled) rather than false: falling through would reach toggleDetailRow below and could
		// collapse the row out from under the author's own click.  But deliberately WITHOUT preventDefault or
		// stopPropagation - the author's own listener and the element's native behavior are none of our business.
		// Same subtree-exclusion shape activatePanelViews already applies to nested tables and detail panels.
		if (isInRegionSubtree(actionBtn, panel)) return true;
		e.preventDefault();
		e.stopPropagation();
		if (actionBtn.disabled || actionBtn.hidden) return true;
		const action = findRowActionById(viewDef, actionBtn.dataset.juneauAction);
		if (!action) return true;
		// The SAME dispatch the row-action menu / cell-pill paths use: a present=dialog action opens the dialog seam
		// (openActionDialog -> ... -> submitActionDialog), an action with a confirm prompts first, and only the rest
		// submit directly - otherwise the confirmation/form never shows and submitActionDialog's
		// targetId/idempotencyKey attachment is skipped entirely.
		dispatchRowAction(action, table, parentTr, ctx);
		return true;
	}

	/**
	 * Syncs {@code aria-expanded} on the dedicated first-column chevron button after expand/collapse.
	 * The glyphs themselves stay {@code aria-hidden}; the button is the accessible name.
	 */
	function setDetailToggleExpanded(tr, expanded) {
		const btn = tr.querySelector(".juneau-view-detail-toggle");
		if (btn) btn.setAttribute("aria-expanded", expanded ? "true" : "false");
	}

	/**
	 * Expands/collapses a detail row only when the click landed on the first-column chevron
	 * ({@code td.juneau-view-detail-control} / {@code .juneau-view-detail-toggle}).  Clicks on the
	 * ID link, title/status cells, or row background must not toggle.  The chevron is a real
	 * {@code <button>} so Enter/Space still fire a click (and this same path) without a separate
	 * keydown listener.
	 */
	function toggleDetailRow(table, ctx, viewDef, tpl, dt, e) {
		const control = e.target?.closest ? e.target.closest("td.juneau-view-detail-control") : null;
		if (!control) return;
		const tr = control.closest("tr.juneau-view-detail-row");
		if (!tr) return;
		const row = dt.row(tr);
		if (!row?.length) return;
		if (row.child.isShown()) {
			// Removal path 2/5: tear down enrolled regions + nested DataTables before hiding (their child-row
			// DOM is about to be detached).  Region teardown ordered first, matching handleDetailSafeCollapseClick's
			// own collapse branch above.
			if (tr._juneauDetailPanel) {
				abortDetailTabs(tr._juneauDetailPanel);
				NS.regions?.teardownRegionsIn(tr._juneauDetailPanel);
				teardownNestedTables(tr._juneauDetailPanel);
				teardownDetailBarSlot(tr._juneauDetailPanel);
			}
			row.child.hide();
			tr.classList.remove("juneau-view-detail-open");
			setDetailToggleExpanded(tr, false);
			publishDetail(ctx, tr.getAttribute(ROW_ID_ATTR), false, ctx._detailGeneration?.get(tr) || 0);
			notifyPollPausedChange(ctx);
			modelTable(table)?._rowCollapsed(tr);
			gridRefresh(table, ctx);
			return;
		}
		expandDetailRow(table, ctx, viewDef, tpl, dt, tr, row);
	}

	/**
	 * Collapses every currently-open row-detail expansion in {@code table} back down, in one call - the DOM/
	 * DataTables counterpart of {@code RibbonAction.collapseAll()} / {@code juneau-ribbon.js}'s {@code "collapseAll"}
	 * dispatch.
	 *
	 * <p>Table-scoped like every other per-table detail helper here ({@code hasInFlightRow}/{@code hasJobRow}):
	 * {@link #ownNodes} excludes any row a NESTED view table owns, so a nested table's own open child rows are
	 * left untouched - a nested table with its own toolbar needs its own {@code collapseAll} click to collapse
	 * its own children. Mirrors {@link #toggleDetailRow}'s own collapse branch exactly (tear down nested
	 * DataTables + the detail bar slot BEFORE {@code row.child.hide()}, so their listeners/timers do not leak with
	 * the detached child-row DOM) but walks every open row instead of one, and notifies poll-paused state ONCE at
	 * the end rather than per row.
	 */
	function collapseAllDetailRows(table, ctx) {
		const dt = ctx.dataTable;
		if (!dt) return;
		const openRows = ownNodes(table, table, "tbody > tr.juneau-view-detail-open");
		if (!openRows.length) return;
		let collapsedAny = false;
		openRows.forEach(function (tr) {
			const row = dt.row(tr);
			if (!row?.length || !row.child.isShown()) return;
			// Removal path 3/5: same region-teardown-first ordering as toggleDetailRow's own collapse branch.
			if (tr._juneauDetailPanel) {
				abortDetailTabs(tr._juneauDetailPanel);
				NS.regions?.teardownRegionsIn(tr._juneauDetailPanel);
				teardownNestedTables(tr._juneauDetailPanel);
				teardownDetailBarSlot(tr._juneauDetailPanel);
			}
			row.child.hide();
			tr.classList.remove("juneau-view-detail-open");
			setDetailToggleExpanded(tr, false);
			publishDetail(ctx, tr.getAttribute(ROW_ID_ATTR), false, ctx._detailGeneration?.get(tr) || 0);
			modelTable(table)?._rowCollapsed(tr);
			collapsedAny = true;
		});
		if (collapsedAny) notifyPollPausedChange(ctx);
	}

	function initDetailsExpander(table, ctx, viewDef) {
		if (!ctx._detailInflight) ctx._detailInflight = new Map();
		if (!ctx._detailGeneration) ctx._detailGeneration = new WeakMap();

		table.addEventListener("click", function (e) {
			const dt = ctx.dataTable;
			if (!dt) return;
			if (!isOwnTableEvent(table, e)) return;   // a nested table's own expander/collapse/action click
			const tpl = findRowDetailTemplate(table);
			if (!tpl) return;

			if (handleDetailSafeCollapseClick(e, dt, ctx)) return;
			if (handleDetailActionRefClick(e, table, ctx, viewDef)) return;
			toggleDetailRow(table, ctx, viewDef, tpl, dt, e);
		});
	}

	// ==================================================================================================================
	// popupLayerStack (shared-layer-stack feature): ONE shared registry for stacked light-dismiss / modal layers - dialogs, cell
	// popovers, and row-action menus.  Top-layer-only Escape (preventDefault) and outside-click; per-layer focus trap
	// for modals; focus restore on pop.  Cell-anchored layers portal to document.body as position:fixed; the page-size
	// menu (stays position:absolute in the paging pill) and the timestamp popup (initTsPopup / hideTsPopupIfPresent)
	// are deliberately NOT registered here.  The inline z-index (base + rawStackIndex*step) is the ONLY z source of
	// truth for a registered layer.
	// ==================================================================================================================

	/**
	 * The live layer records, bottom -> top.  Each record:
	 * {@code { el, onDismiss, trapFocus, lightDismiss, detachOnPop, returnFocusTo, kind }}.
	 */
	const popupLayerStack = [];

	/**
	 * The modal-over-modal depth cap: an outer dialog plus ONE nested {@code type=action} dialog.  This counts
	 * {@code kind === "dialog"} records ONLY - a dialog + a popover is two stack entries but ONE dialog, and a nested
	 * dialog must still open over them.  Popovers, row-action menus, and the (off-stack) timestamp popup never consume
	 * the cap.  A third dialog push is a visible refusal inside the current top dialog.
	 *
	 * The cap is 2 and is not scheduled to be raised: it is a deliberate interaction limit, not a placeholder waiting
	 * on a follow-on release.  A third stacked dialog has nowhere legible to put its own Escape/focus-restore
	 * affordance, so the answer to "I need more depth" is a sectioned dialog (see the section strip below), not a
	 * deeper stack.
	 */
	const MAX_DIALOG_DEPTH = 2;
	// Page-wide safety ceiling on dialog layers across all hosts; MAX_DIALOG_DEPTH is the per-host stack cap.
	const MAX_PAGE_DIALOG_DEPTH = MAX_DIALOG_DEPTH * 4;

	/**
	 * A monotonic dialog sequence, incremented ONLY on a dialog-kind push, that namespaces the form field element ids
	 * ({@code juneau-dialog-field-<seq>-<name>}).  Stacked dialogs sharing a field name therefore never collide, and
	 * popover / row-action-menu pushes (which do not touch this counter) never shift a dialog's field ids (N-3).
	 */
	let dialogSeq = 0;

	/** Reads a numeric {@code --jc-*} token off {@code :root}; falls back when unavailable (Node shim / missing token). */
	function cssLayerNumber(name, fallback) {
		try {
			if (typeof window !== "undefined" && typeof window.getComputedStyle === "function"
				&& typeof document !== "undefined" && document.documentElement) {
				const v = window.getComputedStyle(document.documentElement).getPropertyValue(name);
				const n = v ? Number.parseInt(String(v).trim(), 10) : Number.NaN;
				if (! Number.isNaN(n)) return n;
			}
		} catch (e) { /* fall through to the fallback */ } // NOSONAR javascript:S2486 -- best-effort lookup; the fallback below is the defined result
		return fallback;
	}

	function layerZBase() { return cssLayerNumber("--jc-dialog-z", 1000); }
	function layerZStep() { return cssLayerNumber("--jc-layer-step", 10); }

	function topLayer() {
		return popupLayerStack.length ? popupLayerStack.at(-1) : null;
	}

	/**
	 * The number of {@code kind === "dialog"} layers currently open (the depth cap counts these, not stack.length).
	 * With a {@code ctx}, only the dialog layers that ctx opened are counted (a ctx that has not opened one yet owns
	 * none); without a ctx, every dialog on the page.
	 */
	function dialogLayerCount(ctx) {
		const own = ctx ? (ctx._dialogStack ?? []) : null;
		let n = 0;
		for (const layer of popupLayerStack)
			if (layer.kind === "dialog" && (own === null || own.includes(layer.el))) n++;
		return n;
	}

	/** True when opening one more dialog for {@code ctx} would exceed its own stack cap or the page-wide ceiling. */
	function dialogDepthExceeded(ctx) {
		return dialogLayerCount(ctx) >= MAX_DIALOG_DEPTH || dialogLayerCount() >= MAX_PAGE_DIALOG_DEPTH;
	}

	function focusablesIn(el) {
		if (! el || typeof el.querySelectorAll !== "function") return [];
		const sel = "a[href],area[href],button:not([disabled]),input:not([disabled]),select:not([disabled])," +
			"textarea:not([disabled]),[tabindex]";
		const out = [];
		Array.prototype.forEach.call(el.querySelectorAll(sel), function (n) {
			if (n.getAttribute?.("tabindex") === "-1") return;
			out.push(n);
		});
		return out;
	}

	/** Focuses the first focusable control in a layer; a form with no focusable control focuses the layer element. */
	function focusFirstInLayer(rec) {
		const f = focusablesIn(rec.el);
		const target = f.length ? f[0] : rec.el;
		if (typeof target?.focus === "function") { try { target.focus(); } catch (e) { /* ignore */ } } // NOSONAR javascript:S2486 -- focus restore is best-effort
	}

	/**
	 * Registers a layer.  When {@code opts.portal !== false} the element is reparented to {@code document.body} and set
	 * {@code position:fixed} (cell-anchored surfaces; a dialog backdrop is already full-viewport).  Records the current
	 * {@code activeElement} (or {@code opts.returnFocusTo}) for focus-restore on pop, stamps the inline z-index and
	 * {@code data-juneau-layer} = raw stack index, and installs the focus trap when {@code opts.trapFocus}.
	 */
	function pushLayer(el, opts) {
		opts = opts || {};
		const rec = {
			el: el,
			onDismiss: typeof opts.onDismiss === "function" ? opts.onDismiss : null,
			trapFocus: !! opts.trapFocus,
			lightDismiss: !! opts.lightDismiss,
			detachOnPop: opts.detachOnPop !== false,
			kind: opts.kind || "layer",
			returnFocusTo: opts.returnFocusTo ||
				((typeof document !== "undefined") ? document.activeElement : null)
		};
		if (opts.portal !== false && typeof document !== "undefined" && document.body) {
			if (el.parentNode !== document.body) document.body.appendChild(el);
			if (el.style) el.style.position = "fixed";
		}
		popupLayerStack.push(rec);
		const idx = popupLayerStack.length - 1;
		if (el.style) el.style.zIndex = String(layerZBase() + idx * layerZStep());
		if (el.dataset) el.dataset.juneauLayer = String(idx);
		bindLayerStackDocumentListeners();
		if (rec.trapFocus) focusFirstInLayer(rec);
		return rec;
	}

	/**
	 * Pops the top layer, or - when {@code el} is given - that layer AND everything stacked above it (never a sibling
	 * BELOW it, so a dialog's backdrop pop does not remove another dialog's backdrop).  A dialog layer's element is the
	 * backdrop, so removing it takes exactly that dialog + its own backdrop.  Restores focus to the lowest removed
	 * layer's {@code returnFocusTo} if it is still in the document.
	 */
	function findLayerIndex(el) {
		for (let i = popupLayerStack.length - 1; i >= 0; i--) if (popupLayerStack[i].el === el) return i;
		return -1;
	}

	function dismissRemovedLayers(removed) {
		for (const rec of removed.slice().reverse()) {
			if (rec.detachOnPop && rec.el?.parentNode) rec.el.remove();
			if (rec.onDismiss) { try { rec.onDismiss(); } catch (e) { /* ignore */ } } // NOSONAR javascript:S2486 -- a throwing onDismiss hook must not block the pop
		}
	}

	function restoreLayerFocus(target) {
		if (typeof target?.focus !== "function") return;
		if (typeof document !== "undefined" && typeof document.contains === "function" && !document.contains(target)) return;
		try { target.focus(); } catch (e) { /* ignore */ } // NOSONAR javascript:S2486 -- focus restore is best-effort
	}

	function popLayer(el) {
		if (! popupLayerStack.length) return;
		let from = popupLayerStack.length - 1;
		if (el) {
			const idx = findLayerIndex(el);
			if (idx < 0) return;   // not a registered layer
			from = idx;
		}
		const removed = popupLayerStack.splice(from);   // [from .. top]
		const restore = removed.length ? removed[0].returnFocusTo : null;
		dismissRemovedLayers(removed);
		restoreLayerFocus(restore);
	}

	/**
	 * Pops a dialog's backdrop layer plus what sits above it that belongs with it: the owning {@code ctx}'s own nested
	 * dialogs and any transient non-dialog layer (menu, popover).  A dialog that another host opened and that happens
	 * to sit higher on the shared stack is left open.  Survivors are re-stamped so z-index tracks their new position.
	 */
	function popDialogLayers(el, ctx) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
		const idx = findLayerIndex(el);
		if (idx < 0) return;
		const own = ctx?._dialogStack;
		const removed = [popupLayerStack[idx]];
		const kept = [];
		let keptDialog = false;   // once another host's dialog stays, the transient layers above it stay with it
		for (let i = idx + 1; i < popupLayerStack.length; i++) {
			const rec = popupLayerStack[i];
			const mine = rec.kind === "dialog" ? own?.includes(rec.el) === true : ! keptDialog;
			if (mine) removed.push(rec);
			else { kept.push(rec); if (rec.kind === "dialog") keptDialog = true; }
		}
		popupLayerStack.splice(idx, popupLayerStack.length - idx, ...kept);
		for (let i = idx; i < popupLayerStack.length; i++) {
			const e = popupLayerStack[i].el;
			if (e?.style) e.style.zIndex = String(layerZBase() + i * layerZStep());
			if (e?.dataset) e.dataset.juneauLayer = String(i);
		}
		dismissRemovedLayers(removed);
		// Another host's modal that is now on top keeps focus: sending it back behind that modal's backdrop would
		// defeat its trap.
		const foreign = foreignTrapLayer(ctx);
		if (foreign) {
			if (! foreign.el.contains?.(document.activeElement)) focusFirstInLayer(foreign);
		} else restoreLayerFocus(removed[0].returnFocusTo);
	}

	/** The top layer when it traps focus and was not opened by {@code ctx} (another host's modal), else null. */
	function foreignTrapLayer(ctx) {
		const top = topLayer();
		return ctx && top?.trapFocus && ctx._dialogStack?.includes(top.el) !== true ? top : null;
	}

	function handleLayerTab(e) {
		const top = topLayer();
		if (!top?.trapFocus) return;
		const f = focusablesIn(top.el);
		if (! f.length) { e.preventDefault(); return; }
		const first = f[0], last = f.at(-1);
		const active = (typeof document !== "undefined") ? document.activeElement : null;
		const inLayer = top.el.contains?.(active);
		const atEdge = e.shiftKey ? (active === first || ! inLayer) : (active === last || ! inLayer);
		if (! atEdge) return;
		e.preventDefault();
		const target = e.shiftKey ? last : first;
		if (typeof target.focus === "function") target.focus();
	}

	let _layerListenersBound = false;
	function bindLayerStackDocumentListeners() {
		if (_layerListenersBound) return;
		if (typeof document === "undefined" || typeof document.addEventListener !== "function") return;
		_layerListenersBound = true;
		// ONE document keydown: Escape pops the TOP layer only (preventDefault); Tab cycles within a trapping top layer.
		document.addEventListener("keydown", function (e) {
			if (! popupLayerStack.length) return;
			if (e.key === "Escape") { e.preventDefault(); popLayer(); return; }
			if (e.key === "Tab") handleLayerTab(e);
		});
		// ONE document pointerdown: an outside click dismisses the TOP layer only, and only when it is light-dismiss.
		document.addEventListener("pointerdown", function (e) {
			const top = topLayer();
			if (!top?.lightDismiss) return;
			const t = e.target;
			if (t && top.el?.contains?.(t)) return;
			popLayer();
		});
	}

	const CELL_POPOVER_ID = "juneau-cell-popover";

	function cellPopoverEl() {
		if (typeof document === "undefined" || typeof document.getElementById !== "function") return null;
		let el = document.getElementById(CELL_POPOVER_ID);
		if (!el && document.body) {
			el = document.createElement("div");
			el.id = CELL_POPOVER_ID;
			el.className = "jc-cell-popover";
			el.setAttribute("role", "dialog");
			el.setAttribute("tabindex", "-1");
			el.style.display = "none";
			el.style.position = "fixed";
			document.body.appendChild(el);
		}
		return el || null;
	}

	function hideTsPopupIfPresent() {
		const ts = (typeof document !== "undefined" && typeof document.getElementById === "function")
			? document.getElementById("juneau-ts-popup") : null;
		if (ts) ts.style.display = "none";
	}

	function currentPopoverTrigger() {
		if (typeof document === "undefined" || !document.querySelector) return null;
		return document.querySelector(".jc-cell-popover-trigger[aria-expanded=\"true\"]");
	}

	/** Hides the (reused) cell-popover element and resets its trigger's expanded state.  Does NOT detach the element. */
	function hidePopoverEl(el, trigger) {
		if (el) {
			el.style.display = "none";
			if (typeof el.replaceChildren === "function") el.replaceChildren();
			else while (el.firstChild) el.firstChild.remove();
		}
		if (trigger) {
			trigger.setAttribute("aria-expanded", "false");
			trigger.removeAttribute("aria-controls");
			if (typeof document.contains === "function" && document.contains(trigger)
				&& typeof trigger.focus === "function")
				trigger.focus();
		}
	}

	function closeCellPopover() {
		// The cell popover reuses ONE element; when registered as a layer, popLayer's onDismiss hides+resets it (the
		// element is kept, detachOnPop:false).  Fall back to a direct hide when it is not on the stack.
		for (const layer of popupLayerStack.slice().reverse()) {
			if (layer.kind === "popover") { popLayer(layer.el); return; }
		}
		const el = (typeof document !== "undefined" && typeof document.getElementById === "function")
			? document.getElementById(CELL_POPOVER_ID) : null;
		hidePopoverEl(el, currentPopoverTrigger());
	}

	function positionCellPopover(el, trigger) {
		if (!el || !trigger || typeof trigger.getBoundingClientRect !== "function") return;
		const rect = trigger.getBoundingClientRect();
		const vw = (typeof window !== "undefined" && window.innerWidth) ? window.innerWidth : 1024;
		const vh = (typeof window !== "undefined" && window.innerHeight) ? window.innerHeight : 768;
		el.style.display = "block";
		const w = el.offsetWidth || 0;
		const h = el.offsetHeight || 0;
		let left = rect.left;
		let top = rect.bottom + 4;
		if (left + w > vw - 4) left = Math.max(4, vw - w - 4);
		if (top + h > vh - 4) top = Math.max(4, rect.top - h - 4);
		if (left < 4) left = 4;
		el.style.left = left + "px";
		el.style.top = top + "px";
	}

	function popoverFieldValue(rowData, key) {
		if (!rowData || key == null || !Object.hasOwn(rowData, key)) return "";
		const v = rowData[key];
		if (v == null) return "";
		return v;
	}

	function paintPopoverTextValue(cell, value) {
		cell.textContent = value == null || value === "" ? "" : String(value);
	}

	function popoverRenderMeta(spec) {
		const meta = {};
		if (spec.meta) {
			for (const k in spec.meta) if (Object.hasOwn(spec.meta, k)) meta[k] = spec.meta[k];
		}
		meta.popup = "off";
		return meta;
	}

	// Resolves DOMParser/document and parses `html`, returning the parsed `<body>` or null when parsing is
	// unsupported/fails - both cases collapse to the same "fall back to plain text" outcome for callers.
	function parsePopoverHtmlBody(html) {
		let Parser = null;
		if (typeof DOMParser !== "undefined") {
			Parser = DOMParser;
		} else if (typeof window !== "undefined") {
			Parser = window.DOMParser;
		}
		const doc = typeof document !== "undefined" ? document : null;
		if (!Parser || !doc) return null;
		try {
			const parsed = new Parser().parseFromString(String(html == null ? "" : html), "text/html");
			return parsed?.body || null;
		} catch (e) {
			// Unsupported/failed parse both fall back to plain text for callers (see doc comment above).
			warn("juneau-views: popover HTML parse failed: " + e);
			return null;
		}
	}

	function popoverBodyIsPlainText(body) {
		for (const k of body.childNodes)
			if (k?.nodeType === 1) return false;
		return true;
	}

	function paintPopoverRenderedValue(cell, field, value, rowData) {
		const spec = typeof NS.parseRenderId === "function" ? NS.parseRenderId(field.render) : field.render;
		const id = spec?.id;
		const renderer = typeof NS.resolveSinkRenderer === "function" ? NS.resolveSinkRenderer(id) : null;
		if (!renderer || typeof renderer.display !== "function") {
			paintPopoverTextValue(cell, value);
			return;
		}
		const meta = popoverRenderMeta(spec);
		let html;
		try { html = renderer.display(value, rowData, meta); }
		catch (e) { // NOSONAR javascript:S2486 -- a throwing renderer falls back to plain text
			paintPopoverTextValue(cell, value);
			return;
		}
		const body = parsePopoverHtmlBody(html);
		if (!body || !popoverBodyIsPlainText(body)) {
			paintPopoverTextValue(cell, value);
			return;
		}
		cell.textContent = body.textContent == null ? "" : String(body.textContent);
	}

	function paintCellPopoverTitle(el, doc, popover) {
		if (popover.title != null && String(popover.title).trim() !== "") {
			const t = doc.createElement("div");
			t.className = "jc-cell-popover-title";
			t.id = CELL_POPOVER_ID + "-title";
			t.textContent = String(popover.title);
			el.appendChild(t);
			el.setAttribute("aria-labelledby", t.id);
		} else {
			el.setAttribute("aria-label", t("juneau.views.details", "Details"));
			el.removeAttribute("aria-labelledby");
		}
	}

	function appendCellPopoverFieldRow(el, doc, f, rowData) {
		if (f?.data == null) return;
		const row = doc.createElement("div");
		row.className = "jc-cell-popover-row";
		const lab = doc.createElement("div");
		lab.className = "jc-cell-popover-label";
		lab.textContent = f.title != null && String(f.title) !== "" ? String(f.title) : String(f.data);
		const val = doc.createElement("div");
		val.className = "jc-cell-popover-value";
		const raw = popoverFieldValue(rowData, f.data);
		if (f.render)
			paintPopoverRenderedValue(val, f, raw, rowData);
		else
			paintPopoverTextValue(val, raw);
		row.appendChild(lab);
		row.appendChild(val);
		el.appendChild(row);
	}

	/**
	 * Fills the cell-popover dialog from row data using createElement/textContent only.  Named so the
	 * raw-HTML scanner can extract it.
	 */
	function fillCellPopover(el, popover, rowData) {
		if (!el) return;
		if (typeof el.replaceChildren === "function") el.replaceChildren();
		else while (el.firstChild) el.firstChild.remove();
		const doc = typeof document !== "undefined" ? document : null;
		if (!doc || typeof doc.createElement !== "function") return;
		paintCellPopoverTitle(el, doc, popover);
		for (const f of (popover.fields || [])) appendCellPopoverFieldRow(el, doc, f, rowData);
	}

	function findPopoverDecl(ctx, viewDef, colData) {
		const cols = (ctx?.effectiveColumns) || (viewDef?.columns) || [];
		for (const c of cols) {
			if (c?.data !== colData) continue;
			const spec = typeof NS.parseRenderId === "function" ? NS.parseRenderId(c.render) : c.render;
			return spec?.popover ?? null;
		}
		return null;
	}

	function openCellPopover(btn, ctx, viewDef) {
		const dt = ctx?.dataTable;
		if (!dt || !btn) return;
		const tr = btn.closest ? btn.closest("tr") : null;
		if (!tr || typeof dt.row !== "function") return;
		const row = dt.row(tr);
		const rowData = typeof row?.data === "function" ? row.data() : null;
		const colData = btn.dataset.juneauPopoverCol;
		const popover = findPopoverDecl(ctx, viewDef, colData);
		if (!popover) return;
		hideTsPopupIfPresent();
		// A previously-open popover is a layer; pop it (onDismiss resets its trigger) before opening the new one.
		closeCellPopover();
		const el = cellPopoverEl();
		if (!el) return;
		fillCellPopover(el, popover, rowData || {});
		btn.setAttribute("aria-expanded", "true");
		btn.setAttribute("aria-controls", CELL_POPOVER_ID);
		positionCellPopover(el, btn);
		if (typeof el.focus === "function") el.focus();
		// Register on the shared stack as a light-dismiss popover.  portal:false (the element already lives in body)
		// and detachOnPop:false (the element is reused): popLayer just hides+resets it via onDismiss.
		pushLayer(el, {
			kind: "popover", portal: false, detachOnPop: false, lightDismiss: true, trapFocus: false,
			returnFocusTo: btn,
			onDismiss: function () { hidePopoverEl(el, btn); }
		});
	}

	// ==================================================================================================================
	// INLINE CELL EDIT (the `edit` renderer): the cell shows the value and a pencil; the pencil swaps the cell to an
	// input that commits through the named row action.
	// ==================================================================================================================

	/** One select option from a string or a `{value, label}` pair; null for anything else. */
	function editOption(o) {
		if (o != null && typeof o === "object") {
			if (o.value == null) return null;
			return { value: String(o.value), label: o.label == null ? String(o.value) : String(o.label) };
		}
		return o == null ? null : { value: String(o), label: String(o) };
	}

	/** Normalizes a list of strings and/or `{value, label}` pairs to `[{value, label}]`. */
	function editOptionList(list) {
		return list.map(editOption).filter(function (o) { return o !== null; });
	}

	/**
	 * Parses the `options` of a `select` edit cell into `[{value, label}]`: an array of strings and/or
	 * `{value, label}` pairs, a JSON array of the same, or a comma-separated string (render meta values are strings).
	 */
	function parseEditOptions(raw) {
		if (Array.isArray(raw)) return editOptionList(raw);
		if (typeof raw !== "string" || raw === "") return [];
		const parsed = parseJsonSafe(raw);
		if (Array.isArray(parsed)) return editOptionList(parsed);
		return editOptionList(raw.split(",").map(function (o) { return o.trim(); }).filter(function (o) { return o !== ""; }));
	}

	/**
	 * The choices a `select` edit offers for one row: the list the row itself carries in the field named by the
	 * pencil's `optionsField` (an empty list means the row offers none), else the shared `options`.  Returns the
	 * `[{value, label}]` list, with `fromRow` telling which source answered.
	 */
	function editOptionsFor(pencil, rowData) {
		const field = pencil.dataset.juneauEditOptionsField ?? null;
		if (field && rowData && Array.isArray(rowData[field]))
			return { options: editOptionList(rowData[field]), fromRow: true };
		return { options: parseEditOptions(pencil.dataset.juneauEditOptions ?? null), fromRow: false };
	}

	/** Whether a select pencil's row has no choice to offer (its own list is empty), so the pencil is not shown. */
	function editHasNoChoices(pencil, rowData) {
		if (pencil.dataset.juneauEditInput !== "select") return false;
		const o = editOptionsFor(pencil, rowData);
		return o.fromRow && o.options.length === 0;
	}

	function buildEditInput(input, options, current) {
		let field;
		if (input === "select" && options.length) {
			field = document.createElement("select");
			// The current value stays selectable even when the list no longer offers it, so an untouched editor commits nothing.
			const list = current === "" || options.some(function (o) { return o.value === current; })
				? options : [{ value: current, label: current }].concat(options);
			for (const o of list) {
				const opt = document.createElement("option");
				opt.value = o.value;
				opt.textContent = o.label;
				field.appendChild(opt);
			}
			field.value = current;
		} else {
			field = document.createElement("input");
			field.type = input === "number" ? "number" : "text";
			field.value = current;
		}
		field.className = "juneau-edit-input";
		return field;
	}

	/** Swaps the pencil's cell into edit mode.  A cell already being edited is left alone. */
	function startInlineEdit(pencil, table, ctx, viewDef) { // NOSONAR javascript:S3776 - inline-edit entry is one state machine over editor kinds, validation and focus; splitting would obscure the flow
		const cell = pencil.closest ? pencil.closest("td") : null;
		const tr = cell?.parentNode;
		if (!cell || !tr || cell._juneauEditing) return;
		const action = findRowActionById(viewDef, pencil.dataset.juneauEdit ?? null);
		const rowData = rowDataForTr(ctx, tr) || {};
		// Re-checked at activation, not only at draw, so a stale or bypassed gate can never open the editor.
		if (!action || !isRowActionVisible(action, rowData) || firstFailingRowActionRule(action, rowData)) return;
		const column = pencil.dataset.juneauEditCol ?? null;
		const current = rowData[column] == null ? "" : String(rowData[column]);
		if (editHasNoChoices(pencil, rowData)) return;
		const choices = editOptionsFor(pencil, rowData).options;
		const field = buildEditInput(pencil.dataset.juneauEditInput ?? null, choices, current);
		field.setAttribute("aria-label", t("juneau.views.editColumn", "Edit {column}", {column: String(column)}));
		const error = document.createElement("span");
		error.className = "juneau-edit-error";
		error.setAttribute("role", "alert");
		error.hidden = true;
		const editor = document.createElement("span");
		editor.className = "juneau-edit-editor";
		editor.appendChild(field);
		editor.appendChild(error);
		const saved = Array.from(cell.childNodes);
		for (const n of saved) n.remove();
		cell.appendChild(editor);
		const state = { busy: false, failed: false, done: false };
		cell._juneauEditing = state;

		function close(newValue) {
			if (state.done) return;
			state.done = true;
			delete cell._juneauEditing;
			if (editor.parentNode === cell) editor.remove();
			for (const n of saved) cell.appendChild(n);
			if (newValue != null) {
				const shown = cell.querySelector(".juneau-edit-value");
				if (shown) shown.textContent = newValue;
			}
			if (gridActive(ctx) && ctx._grid) {
				gridSetCursor(table, ctx, cell, true);
			} else if (typeof pencil.focus === "function") {
				pencil.focus();
			}
			scheduleRowFlush(table, ctx);
		}
		function commit() {
			if (state.busy || state.done) return;
			const value = field.value;
			if (value === current) { close(null); return; }
			state.busy = true;
			state.failed = false;
			field.disabled = true;
			error.hidden = true;
			const fields = {};
			fields[column] = value;
			submitRowActionForOutcome(action, table, tr, ctx, { fields: fields }).then(function (o) {
				state.busy = false;
				field.disabled = false;
				if (o.outcome === "success") {
					const applied = applySuccessBehavior(action, table, tr, ctx, o.result);
					if (o.result?.message && ! applied.painted) showBulkSummaryToast(String(o.result.message), false);   // no detail panel to carry it
					if (! applied.handled && ctx?.dataTable) reloadTableData(ctx.dataTable, true);   // keep the current page
					close(choices.find(function (o) { return o.value === value; })?.label ?? value);
					return;
				}
				state.failed = true;
				error.textContent = o.message || t("juneau.views.edit.saveFailed", "The change could not be saved.");
				error.hidden = false;
				if (typeof field.focus === "function") field.focus();
			}).catch(function (e) {
				state.busy = false;
				field.disabled = false;
				state.failed = true;
				error.textContent = e?.message || t("juneau.views.edit.saveFailed", "The change could not be saved.");
				error.hidden = false;
			});
		}
		field.addEventListener("keydown", function (e) {
			if (e.key === "Enter") { e.preventDefault(); commit(); }
			else if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); if (!state.busy) close(null); }
		});
		// A failed save stays open until the operator retries (Enter) or cancels (Escape); only an untried edit commits on blur.
		field.addEventListener("blur", function () { if (!state.failed) commit(); });
		if (typeof field.focus === "function") field.focus();
	}

	/** ONE delegated listener per table that opens the editor from an `edit` renderer's pencil. */
	function initInlineEdit(table, ctx, viewDef) {
		if (!table || typeof table.addEventListener !== "function" || table._juneauInlineEditBound) return;
		table._juneauInlineEditBound = true;
		table.addEventListener("click", function (e) {
			if (!isOwnTableEvent(table, e)) return;   // a nested table owns its own cells
			const pencil = e.target?.closest ? e.target.closest("[data-juneau-edit]") : null;
			if (!pencil || pencil.disabled || pencil.hidden) return;
			e.preventDefault();
			e.stopPropagation();
			startInlineEdit(pencil, table, ctx, viewDef);
		});
	}

	/**
	 * ONE delegated click listener on the stable table element.  Survives DataTables redraw.  Escape / outside-click
	 * dismissal is owned by the shared {@code popupLayerStack} (the popover registers as a light-dismiss layer on open),
	 * so there are no per-popover document listeners here.
	 */
	function initCellPopover(table, ctx, viewDef) {
		if (!table || typeof table.addEventListener !== "function") return;
		if (table._juneauCellPopoverBound) return;
		table._juneauCellPopoverBound = true;
		table.addEventListener("click", function (e) {
			if (!isOwnTableEvent(table, e)) return;   // a nested table owns its own cell popovers
			const btn = e.target?.closest ? e.target.closest("[data-juneau-popover]") : null;
			if (!btn) return;
			e.preventDefault();
			e.stopPropagation();
			if (btn.getAttribute("aria-expanded") === "true") {
				closeCellPopover();
				return;
			}
			openCellPopover(btn, ctx, viewDef);
		});
	}

	/**
	 * The missing-runtime failure mode, at the detail-panel enrolment site: a `[data-juneau-region]`
	 * node with no `juneau-regions.js` loaded to run it renders loud, not blank.  Duplicated here because no
	 * cross-module JS dependency exists to share it, and this file itself uses its own already-local
	 * `renderAsyncStatus` rather than reaching through `NS.init` for a function this very module defines.
	 */
	function reportRegionsWithoutRuntime(nodes) {
		for (const el of nodes) {
			if (window.console?.error) {
				console.error("juneau-views.js: juneau-regions.js is not loaded; the region '"
					+ (el.getAttribute(REGION_MARKER) || "") + "' cannot populate.");
			}
			el.dataset.juneauRegionState = "error";
			renderAsyncStatus(el, "error", t("juneau.views.region.notPopulated", "This region could not be populated: juneau-regions.js is not loaded."));
		}
	}

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function expandDetailRow(table, ctx, viewDef, tpl, _dt, tr, row, initialTabId) { // NOSONAR javascript:S3776 - one expand sequence sharing the detail context, which also makes S107 inherent
		const gen = (ctx._detailGeneration.get(tr) || 0) + 1;
		ctx._detailGeneration.set(tr, gen);
		const rowId = tr.getAttribute(ROW_ID_ATTR);
		publishDetail(ctx, rowId, true, gen);
		const key = detailCoalesceKey(rowId, gen);

		const panel = document.createElement("div");
		panel.className = "juneau-view-detail-panel";
		panel.dataset.testid = "detail-panel";
		panel.dataset.juneauDetailState = "loading";
		panel._juneauParentTr = tr;
		if (initialTabId != null) panel._juneauInitialTab = String(initialTabId);
		tr._juneauDetailPanel = panel;
		panel.appendChild(tpl.content.cloneNode(true));
		const titleFields = tpl.dataset.juneauTitleFields;
		if (titleFields != null && titleFields !== "")
			panel.dataset.juneauTitleFields = titleFields;
		// The panel's OWN row-id stamp, and the reason it cannot be inherited: DataTables inserts a child row as a
		// SIBLING `<tr>` of `tr`, not as a descendant of it, so nothing inside this panel is beneath the row element
		// that carries `ROW_ID_ATTR`.  Every consumer that resolves a row id by `closest("[data-juneau-row-id]")` -
		// `juneau-regions.js`'s own `readIds`, which feeds `region.ids.rowId` and therefore `substituteDeclaredUrl`'s
		// `{id}` substitution - would otherwise read `null` here and either refuse the fetch or build a `/.../null/...`
		// path.  Stamping the panel re-establishes the containment the child-row insertion breaks.
		//
		// Guarded exactly as `stampRowId` guards its own write: a row with no stable id stamps nothing rather than the
		// string "null", which would be a third state every reader would have to know about.  Such a panel fails
		// closed a few lines below anyway.
		if (rowId != null && String(rowId) !== "") panel.setAttribute(ROW_ID_ATTR, String(rowId));
		// Per-row DOM identity for the shells this clone carries, before anything can look one of them up.
		mintNestedIdentity(panel, rowId, (ctx.nestedDepth || 1) + 1);
		mintDetailBarSlotIdentity(panel, viewSidecarKey(table), rowId);
		mintActionDescIdentity(panel, viewSidecarKey(table), rowId);
		resolveDetailHeaderIcon(panel);
		renderAsyncStatus(panel, "loading").className = "juneau-view-detail-status";
		row.child(panel).show();
		// DataTables wraps the panel in a plain <td colspan> that is a descendant of this .juneau-view-table, so the
		// table's clip/ellipsis cell default would otherwise flatten the whole expanded panel into one nowrap line.
		// The host cell takes the same `juneau-cell-wrap` opt-out an author would use, rather than a second rule.
		if (panel.parentNode?.classList) panel.parentNode.classList.add(CELL_WRAP_CLASS);
		tr.classList.add("juneau-view-detail-open");
		setDetailToggleExpanded(tr, true);
		if (ctx._layout) {
			layoutSyncFold(table, ctx, [tr]);
		}
		gridRefresh(table, ctx);
		// The panel is in the document now, so an opted-in view is already suspending its poll - say so on this
		// click rather than up to a second later, when the pill would still be claiming to be live.
		notifyPollPausedChange(ctx);
		// Enhance-on-insert: only now is the clone in the document, so chrome can find and enhance its bar slot.
		enhanceChromeInPanel(panel);
		const expandedModel = modelTable(table);
		if (expandedModel && !(expandedModel._reopenPending && expandedModel.reattachDetail(rowId, panel, rowDataForTr(ctx, tr))))
			expandedModel._rowExpanded(tr, panel);

		function stillCurrent() {
			return ctx._detailGeneration.get(tr) === gen && row.child.isShown();
		}

		function settleMap() {
			if (ctx._detailInflight) ctx._detailInflight.delete(key);
		}

		function failClosed(kind, message) {
			if (!stillCurrent()) { settleMap(); return; }
			hideActionRefs(panel);
			panel.dataset.juneauDetailState = kind;
			renderAsyncStatus(panel, kind, message);
			settleMap();
		}

		if (rowId == null || String(rowId) === "") {
			failClosed("error", t("juneau.views.detail.noRowId", "this row has no stable id"));
			return;
		}

		const detailModel = DETAIL_MODELS.get(tpl);
		const inline = tpl.dataset.juneauDetailMode === "inline";
		const url = inline ? null : substituteDetailUrl(tpl.dataset.juneauDetailUrl, rowId);
		if (!inline && !url) {
			failClosed("error", t("juneau.views.detail.badUrl", "detail URL is not a same-origin path template"));
			return;
		}

		function handleEnvelope(env) {
			if (!stillCurrent()) { settleMap(); return; }
			if (!env) {
				failClosed("error", t("juneau.views.detail.requestFailed", "the detail request could not be completed"));
				return;
			}
			if (env.status === 404) {
				failClosed("empty", t("juneau.views.detail.gone", "this row is gone"));
				return;
			}
			if (!env.ok) {
				failClosed("error", t("juneau.views.detail.refused", "the detail request was refused ({status})", {status: String(env.status)}));
				return;
			}
			const body = parseJsonSafe(env.text);
			const expected = tpl.dataset.juneauDetailContract || JUNEAU_ROW_DETAIL_CONTRACT_VERSION;
			if (!detailContractOk(body, expected)) {
				const m = t("juneau.views.detail.contractMismatch", "Juneau view '{id}': row-detail contract version mismatch (page='{page}', runtime='{runtime}').",
					{id: viewDef?.id || "", page: String(body?.contractVersion), runtime: String(expected)});
				error(m);
				renderBanner(table, m);
				failClosed("error", m);
				return;
			}
			if (shouldDropDetailPayload(row.child.isShown(), gen, ctx._detailGeneration.get(tr))) {
				settleMap();
				return;
			}
			if (detailModel) {
				const rowData = rowDataForTr(ctx, tr) || {};
				fillDetailSlots(panel, { ...rowData, ...body.fields });
				paintTabbedDetail(panel, ctx, table, tr, detailModel, body, rowData, rowId);
				panel.dataset.juneauDetailState = "ok";
				renderAsyncStatus(panel, "ok");
				modelTable(table)?._rowDetailLoaded(tr);
				settleMap();
				return;
			}
			fillDetailSlots(panel, body.fields);
			setActionRefEnabled(panel, true);
			// Layered on top of the lifecycle gate above, never competing with it: this pass only ever disables.
			applyActionRefRules(panel, body.fields);
			panel.dataset.juneauDetailState = "ok";
			renderAsyncStatus(panel, "ok");
			// Now that the parent detail loaded (2xx + contract OK), init the nested tables that live in a currently
			// VISIBLE pane (in tab mode, only the initially-selected section is visible; a hidden pane's nested table
			// waits for its tab to be activated via the onActivate callback above).  Each nested table runs its OWN
			// independent GET, scoped to this parent row.
			initNestedTablesInVisiblePanes(panel, rowId);
			modelTable(table)?._rowDetailLoaded(tr);
			settleMap();
		}

		// CREATION BEFORE ENROLMENT.  This block used to sit BELOW the enrolment walk, and
		// that ordering was the bug: a row-detail region's `fetchDeclared()` for the panel's own projected endpoint
		// is specified to JOIN this in-flight entry rather than issue a second request, and a region that enrolled
		// (and populated) before the entry existed would find nothing to join and fetch the same URL again - exactly
		// the duplicate request the join exists to eliminate, and unreachable in testing because it depends on
		// ordering rather than on any contract.
		//
		// The motion is smaller than it looks because `stillCurrent` / `settleMap` / `failClosed` / `handleEnvelope`
		// are FUNCTION DECLARATIONS and are therefore hoisted to the top of expandDetailRow's body - callable from
		// here regardless of textual position, which is what lets the fetch move above its own handler.  The one
		// binding that could have been read early is `url`, and it moves WITH the block that reads it.
		if (inline) {
			handleEnvelope({ status: 200, ok: true, text: JSON.stringify({ contractVersion: JUNEAU_ROW_DETAIL_CONTRACT_VERSION, fields: {} }) });
			if (NS.regions) NS.regions.enrolIn(panel);
			return;
		}
		const inflight = ctx._detailInflight;
		let req = inflight.get(key);
		if (!req) {
			req = fetch(url, { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" } })
				.then(function (resp) {
					return readBodyText(resp).then(function (text) {
						return { status: resp.status, ok: resp.ok, text: text };
					});
				});
			inflight.set(key, req);
		}
		req.then(handleEnvelope).catch(function () {
			failClosed("error", t("juneau.views.detail.requestFailed", "the detail request could not be completed"));
		});

		// The join seam a row-detail region reads, stamped on the panel BEFORE enrolment for the same reason the
		// entry itself is created before it.  `juneau-regions.js`'s fetchDeclared consults this (and only this) to
		// decide whether its declared URL is the panel's own; anything else fetches normally.
		panel._juneauDetailJoin = {
			url: url,
			// The map keeps storing the TRANSPORT TRIPLE, because the chrome's own fail-closed branches above need
			// env.status / env.ok.  The transform to the values map is the REGION's, and it memoizes on this seam so
			// the parse happens once per panel rather than once per region.
			payload: function () {
				if (!this._p) this._p = req.then(toValuesMap);
				return this._p;
			}
		};
		// A joined read must never observe a settle the chrome has dropped, so it inherits the chrome's own currency
		// gate: a collapsed-and-reexpanded row's stale envelope resolves nothing into a region that no longer exists.
		function toValuesMap(env) {
			if (!env) return Promise.reject(new Error(t("juneau.views.detail.requestFailed", "the detail request could not be completed")));
			if (env.status === 404) return Promise.reject(emptyKindError(t("juneau.views.detail.gone", "this row is gone")));
			if (!env.ok) return Promise.reject(new Error(t("juneau.views.detail.refused", "the detail request was refused ({status})", {status: String(env.status)})));
			const body = parseJsonSafe(env.text);
			const expected = tpl.dataset.juneauDetailContract || JUNEAU_ROW_DETAIL_CONTRACT_VERSION;
			if (!detailContractOk(body, expected))
				return Promise.reject(new Error("row-detail contract version mismatch"));
			if (!stillCurrent()) return Promise.reject(new Error("this detail panel is no longer current"));
			// The SAME object the chrome projects its {field} titles from, so a title and a region value painted from
			// one expand can never disagree.
			return body.fields;
		}

		// Enrolment call site 3/3, and LAST on purpose: only now is the clone in the document (so a
		// detail-panel region can find its host and its declaration) AND the in-flight entry created (so a region
		// never races the map).  Runtime-agnostic: `enrolIn` itself is
		// idempotent per node and a no-op walk when the template carried no region at all, so this call is
		// unconditional rather than gated on the template being known to have one.
		//
		// One consequence, stated rather than left to be discovered: a panel that FAILS CLOSED enrols NO regions.
		// Both rejections above `return` out of expandDetailRow before reaching here, so a null-row or unsafe-URL
		// panel renders its error state and its region containers stay empty and un-enrolled.  That is the right
		// answer and it is already the rule elsewhere (a card whose refresh handshake was refused enrols nothing),
		// and it matters to the page barrier: such a panel contributes ZERO outstanding regions rather than
		// contributing regions that would never settle.
		if (NS.regions) NS.regions.enrolIn(panel);
		else reportRegionsWithoutRuntime(panel.querySelectorAll("[" + REGION_MARKER + "]"));
	}

	/** An Error carrying the framework's `empty` kind, so a joined region renders the empty state, not a failure. */
	function emptyKindError(message) {
		const e = new Error(message);
		e.juneauKind = "empty";
		return e;
	}

	/**
	 * Wires a table's poll timer + its staleness indicator.  A plain interval fetch - deliberately not a
	 * streaming/SSE transport, which would be an independent mechanism.
	 *
	 * <p>Any successful DataTables draw resets the "last refreshed" clock - whether it was triggered by this
	 * timer, the refresh ribbon button, paging, or a search - because each one really did just complete a fresh
	 * server round trip. Only the timer's OWN tick additionally (a) skips entirely while the tab/page is hidden
	 * (Page Visibility API - no fetch, no cost, while backgrounded), (b) skips entirely while
	 * {@link #hasInFlightRow} is true, and (c) skips entirely while {@link #isPollSuspended} is true (the manual
	 * {@code pausePolling} ribbon toggle, or an open editing surface on a view that opted in). A failed round trip
	 * (a failed `xhr.dt`, `dt-error.dt` or `error.dt`) flips the indicator to a distinct "error" state without touching the last-success timestamp, so
	 * a frozen clock and a broken poll never look identical to a healthy one (the whole point of this function).
	 *
	 * <p>Suspension deliberately stops the FETCH only, never the 1s render tick: the age label has to keep
	 * advancing, because a frozen "Updated 5s ago" is precisely how a broken poll looks. A suspended view says so
	 * ("Paused - updated 42s ago", `data-state="paused"`), and an already-failed poll keeps saying THAT instead -
	 * a pause the operator asked for is the less urgent of the two truths, and suppressing the error state to
	 * announce the pause would hide a real failure behind a deliberate one.
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function initPolling(table, dt, viewDef, indicator, ctx) {
		// A cached table refreshes through its row cache's own change poll; a second timer would only repeat it.
		if (ctx?.rowCache) return;
		const intervalMs = clampPollInterval(viewDef.pollIntervalMs);
		const state = { lastSuccessAt: Date.now(), failed: false, busy: false };

		// Precedence: error > paused > refreshing > idle.
		function render() {
			const age = formatStalenessAge(Date.now() - state.lastSuccessAt);
			const paused = isPollSuspended(table, ctx, viewDef);
			let stateName = "idle";
			let text = t("juneau.views.poll.updated", "Updated {age} \u00b7 refreshes every {seconds}s", {age: age, seconds: Math.round(intervalMs / 1000)});
			if (state.failed) {
				stateName = "error";
				text = t("juneau.views.poll.failed", "Refresh failed - last updated {age}", {age: age});
			} else if (paused) {
				stateName = "paused";
				text = t("juneau.views.poll.paused", "Paused \u2014 updated {age}", {age: age});
			} else if (state.busy) {
				stateName = "refreshing";
				text = t("juneau.views.poll.refreshing", "Refreshing\u2026");
			}
			indicator.dataset.state = stateName;
			indicator.dataset.jcTip = text;
			indicator.setAttribute("aria-label", text);
		}

		// Guard against a nested table's events bubbling up to this parent-table indicator: a nested table's own
		// round trips must not reset (or fail) the parent's staleness clock.
		dt.on("preXhr.dt", function (e) { if (e && e.target !== table) { return; } state.busy = true; render(); });
		dt.on("draw.dt", function (e) { if (e && e.target !== table) { return; } ctx._pollDrawPending = false; state.busy = false; state.lastSuccessAt = Date.now(); state.failed = false; render(); });
		// A failed round trip reaches us three ways, and no single event covers them all (DataTables 2 renamed
		// `error.dt` to `dt-error.dt` and raises it only for a request that completed; a dropped connection raises
		// neither): `xhr.dt` with no JSON is the one signal every failure shares (HTTP error, unparseable body,
		// aborted or refused connection), `dt-error.dt` is DataTables' own report, and `error.dt` is what
		// JuneauDataTables raises for a BeanQuery 400 (and what DataTables 1.x raised).  All three are idempotent.
		function onFailed(e) { if (e && e.target !== table) { return; } ctx._pollDrawPending = false; state.busy = false; state.failed = true; render(); }
		dt.on("error.dt", onFailed);
		dt.on("dt-error.dt", onFailed);
		dt.on("xhr.dt", function (e, _settings, json) { if (json == null) onFailed(e); });

		/**
		 * Whether a draw that is ALREADY on its way back must be thrown away instead of painted.
		 *
		 * <p>Closes the one hole the tick-time guards cannot: a reload that left before the operator expanded a row
		 * still lands, and its draw discards the child row they just opened.  On a 5s tick that is not a corner
		 * case - expanding during the last round trip looks like "expand did nothing", and anything typed in that
		 * window is gone.  Skipping the next tick does not help, because the damage is done by the previous one.
		 *
		 * <p>Three conditions, each load-bearing:
		 * <ul>
		 * 	<li>`_pollDrawPending` - only the TIMER's own reload is discardable.  A refresh the operator asked for,
		 * 		a sort, a page or a search must always paint, including while manually paused.
		 * 	<li>`pausePollingWhileEditing` - opted-in views only, so no existing consumer starts losing draws.
		 * 	<li>an open detail panel - NOT an open dialog.  A dialog is portalled to `document.body`, so a redraw
		 * 		never touched it; only the child row is at risk.
		 * </ul>
		 *
		 * <p>An expanded panel whose row is running a `JuneauViews.jobs` job holds the draw too, opted in or not
		 * (see hasOpenRunningJobPanel).
		 *
		 * <p>Cancelling at `preDraw.dt` rather than aborting the XHR is deliberate: an abort surfaces as `error.dt`
		 * and would paint "Refresh failed" over a refresh that did not fail.  A cancelled draw fires neither event,
		 * so the clock simply keeps climbing - which is the honest reading, since the visible table did NOT update.
		 */
		ctx._shouldCancelPollDraw = function () {
			return !! ctx._pollDrawPending
				&& ((!! viewDef.pausePollingWhileEditing && hasOpenDetailRow(table)) || hasOpenRunningJobPanel(table));
		};

		// Both preDraw.dt handlers consult the SAME predicate, so their binding order stops mattering.  It would
		// otherwise: bindDetailInflightDrawGuards tears down nested tables at preDraw and binds first, so a naive
		// cancel here would leave the still-open panel holding destroyed nested tables.
		dt.on("preDraw.dt", function (e) {
			if (e && e.target !== table) return;
			if (! ctx._shouldCancelPollDraw()) return;
			idleStaleDetailTabs(table);
			ctx._pollDrawPending = false;
			state.busy = false;
			return false;
		});

		// All three guards suppress the NEXT tick; none of them cancels a reload already in flight.  A fetch that
		// left before the editor opened still lands and still redraws, so the first row expansion inside a poll
		// window can lose a detail panel that every subsequent one keeps.  Left as-is on purpose: this is the same
		// residual the pre-existing hasInFlightRow guard has always carried, and closing it means teaching shared
		// code to cancel or discard an in-flight DataTables draw - materially more blast radius across every
		// consumer than the paper cut it removes.  Worth revisiting only if the narrowed window is still a problem
		// in practice.
		function poll() {
			if (document.hidden) return;
			if (hasInFlightRow(table)) return;
			if (isPollSuspended(table, ctx, viewDef)) { idleStaleDetailTabs(table); return; }
			// Marks the reload as timer-originated so ctx._shouldCancelPollDraw can tell it apart from a draw the
			// operator asked for, and discard it if an editor opens before it lands.
			ctx._pollDrawPending = true;
			reloadTableData(dt, true);
		}

		if (ctx?._pollTimers) {
			ctx._pollTimers.forEach(function (id) { clearInterval(id); });
		}
		const pollId = setInterval(poll, intervalMs);
		// The visible age ("5s ago" -> "6s ago" ...) must keep advancing between polls, independent of the data-
		// fetch cadence - a short, fixed, network-free tick keeps the label honest without any extra ajax cost.
		const renderId = setInterval(render, 1000);
		if (ctx) ctx._pollTimers = [pollId, renderId];
		// Late-bound repaint hook for the pausePolling ribbon toggle. constructTable builds the ribbon BEFORE it
		// wires polling, so the toggle cannot capture `render` at build time; it flips ctx._pollPaused and calls
		// back through here so the pill flips on the click rather than up to a second later. Reassigned on every
		// re-init, which is what keeps a rebuilt ribbon talking to the CURRENT indicator rather than a detached one.
		if (ctx) ctx._onPollPausedChange = render;
		render();
	}

	/** The per-row action-menu trigger markup (returned by the synthetic actions column's render). */
	function actionTriggerMarkup() {
		const icons = window.JuneauViews?.icons;
		const glyph = icons?.resolveIcon ? icons.resolveIcon("more_vert") : null;
		const inner = glyph != null ? glyph : "";   // unknown glyph draws nothing (spec U11); aria-label stays
		return '<button type="button" class="juneau-view-action-trigger" aria-haspopup="menu" ' +
			'aria-label="' + viewEscAttr(t("juneau.views.rowActions", "Row actions")) + '">' + inner + '</button>';
	}

	/**
	 * Reads the auto-embedded CSRF token off the view table's `data-juneau-csrf` attribute (stamped by
	 * ViewTable from the LoopbackBoundaryFilter request attribute, or set by the host as an override/fallback).
	 * Returns the raw attribute value (possibly null/blank); isBlankToken(...) is what decides fail-closed, so a
	 * whitespace value is NOT normalized away here - it must reach the same blank test the server boundary uses.
	 */
	// NOSONAR javascript:S7761 -- this function is exported on window.JuneauViews and its doc comment
	// specifically documents a `null` (not `undefined`) return for a missing token; `dataset.juneauCsrf`
	// would return `undefined` instead, changing this public function's documented contract.
	function resolveCsrfToken(table) {
		return table.getAttribute("data-juneau-csrf"); // NOSONAR javascript:S7761 -- the documented contract returns null (not undefined) for a missing token, which .dataset cannot
	}

	/** The per-table CSRF header-name override (`data-juneau-csrf-header`), else the framework default. */
	function resolveCsrfHeaderName(table) {
		const override = table.dataset.juneauCsrfHeader;
		return isBlankToken(override) ? DEFAULT_CSRF_HEADER : override.trim();
	}

	/** Appends the actions column's header cell to <thead> (kept in step with buildOptions' synthetic column). */
	function appendActionsHeaderCell(table) {
		const headRow = table.querySelector("thead tr");
		if (!headRow) return;
		const th = document.createElement("th");
		th.className = "juneau-view-actions-th";
		th.setAttribute("aria-label", t("juneau.views.actions", "Actions"));
		headRow.appendChild(th);
	}

	// ==================================================================================================================
	// ROW SELECTION + BULK MUTATION (row-selection/bulk-mutation feature) - two INDEPENDENT opt-ins, detected purely
	// from DOM
	// attributes ViewTable stamps (SELECT_ATTR / BULK_ATTR) - NEVER from VIEW_META/viewDef.  Enabling selection
	// alone can never surface a bulk-mutate control: hasBulk(...) is only ever consulted from within the
	// `hasSelection(table)` branch of initTable, and BULK_ATTR is only ever stamped by ViewTable when a
	// BulkMutateDef (which itself REQUIRES a WritePermit + a SelectionDef to construct) was supplied.
	// ==================================================================================================================

	/** Whether `table` declares row selection (SelectionDef was supplied to ViewTable.of(...)). */
	function hasSelection(table) {
		return table.getAttribute(SELECT_ATTR) === "1";
	}

	/** Whether `table` declares bulk mutation (BulkMutateDef was supplied to ViewTable.of(...)). */
	function hasBulk(table) {
		return table.getAttribute(BULK_ATTR) === "1";
	}

	/**
	 * Stamps the STABLE row id onto a just-created `<tr>`, read from that row's OWN data via the
	 * `rowIdField` key - never a DOM/table index. A no-op when `rowIdField` is absent (selection not declared) or
	 * the row has no such key (nothing to stamp; that row is simply unselectable). This is where `ROW_ID_ATTR`
	 * ORIGINATES; every reader elsewhere (selection wiring, bulk execution, the declarative-modal path's
	 * `submitActionDialog`) treats it as already-authoritative once stamped.
	 *
	 * <p>One other place writes the attribute, and only ever by COPYING what this function already stamped:
	 * {@link #expandDetailRow} re-stamps the row's id onto the detail panel, because DataTables inserts that panel as
	 * a sibling `<tr>` rather than a descendant, putting it outside the `closest(...)` reach of the row it belongs to.
	 * That write derives its value from this one and never invents an id.
	 */
	function stampRowId(rowEl, rowData, rowIdField) {
		let id;
		if (rowIdField) id = rowIdOf(rowData, rowIdField);
		if (id == null && rowData) {
			if (rowData.id != null) id = rowData.id;
			else if (rowData.name != null) id = rowData.name;
		}
		if (id != null) rowEl.setAttribute(ROW_ID_ATTR, String(id));
	}

	/**
	 * The selection checkbox cell's markup - a bare, unlabeled-by-design checkbox (the row IS its own label).  When
	 * `disabledReason` is set (a failing selectableWhen rule) the box is disabled and carries the reason on both
	 * channels: a `title` and an `aria-describedby` pointing at a screen-reader-only span.
	 */
	function selectionCellMarkup(checked, id, disabledReason) {
		const base = '<input type="checkbox" class="juneau-view-select-checkbox" aria-label="' + viewEscAttr(t("juneau.views.selectRow", "Select row")) + '"';
		if (!disabledReason) return base + (checked ? " checked" : "") + ">";
		const descId = "juneau-view-select-reason-" + viewEscAttr(String(id));
		return base + ' disabled title="' + viewEscAttr(disabledReason) + '" aria-describedby="' + descId + '">' +
			'<span id="' + descId + '" class="juneau-view-select-reason-sr-only">' + viewEscAttr(disabledReason) + "</span>";
	}

	/** Records the latest data of a selected row so a later bulk submit can read it after the row leaves the page. */
	function captureRowSnapshot(selectionState, id, rowData) {
		if (id == null || !rowData) return;
		selectionState.snapshots[String(id)] = rowData;
	}

	/**
	 * Tri-state select-all header: checked when every selectable row on the page is selected, indeterminate when
	 * some but not all are.  Rows failing a selectableWhen rule are not counted.
	 */
	function refreshSelectAllHeaderState(table, ctx) {
		const selectionState = ctx.selectionState;
		if (!selectionState) return;
		if (typeof ctx.refreshCopyButtons === "function") {
			ctx.refreshCopyButtons();
		}
		const allCb = table.querySelector(".juneau-view-select-all-checkbox");
		if (!allCb) return;
		let selectable = 0, selected = 0;
		ownRowsWithId(table).forEach(function (tr) {
			const id = tr.getAttribute(ROW_ID_ATTR);
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			const failing = selectionState.selectableWhen
				? firstFailingActionRule(selectionState.selectableWhen, rowDataForTr(ctx, tr) || {}) : null;
			if (failing || cb?.disabled) return;
			selectable++;
			if (selectionState.selected.has(id)) selected++;
		});
		allCb.checked = selectable > 0 && selected === selectable;
		allCb.indeterminate = selected > 0 && selected < selectable;
	}

	/**
	 * Dual-chevron markup for the dedicated row-expand cell (the .juneau-view-detail-control column).  Collapsed (right)
	 * and expanded (down) glyphs; CSS on {@code .juneau-view-detail-open} swaps which one shows.  An unknown
	 * glyph draws nothing.  A real {@code <button>} so keyboard (Enter/Space)
	 * activates expand without making the rest of the row a click target.
	 */
	function detailsControlCellMarkup() {
		const icons = NS.icons;
		const collapsed = typeof icons?.resolveIcon === "function" ? icons.resolveIcon("chevron_right") : "";
		const expanded = typeof icons?.resolveIcon === "function" ? icons.resolveIcon("expand_more") : "";
		return '<button type="button" class="juneau-view-detail-toggle" aria-label="' + viewEscAttr(t("juneau.views.expandCollapseRow", "Expand or collapse row")) + '" aria-expanded="false">'
			+ '<span class="juneau-view-detail-glyphs" aria-hidden="true">'
			+ '<span class="juneau-view-detail-collapsed">' + (collapsed || "") + '</span>'
			+ '<span class="juneau-view-detail-expanded">' + (expanded || "") + '</span>'
			+ '</span></button>';
	}

	/**
	 * Builds the synthetic, non-orderable/non-searchable LEADING expander column so the chevron never shares a
	 * data cell (a dedicated .juneau-view-detail-control column).
	 */
	function buildDetailsControlColumnDef() {
		return {
			data: null,
			orderable: false,
			searchable: false,
			className: "juneau-view-detail-control",
			defaultContent: detailsControlCellMarkup(),
			title: "",
			width: "20px"
		};
	}

	/**
	 * Builds the synthetic, non-orderable/non-searchable LEADING selection column (mirrors how a declared
	 * rowActions list appends a synthetic TRAILING column in buildOptions) - `selectionState.selected` is a
	 * live `Set` of currently-selected stable row ids, so a redraw always paints each row's checkbox from the
	 * CURRENT selection, never a stale snapshot.
	 */
	function buildSelectionColumnDef(selectionState, _ctx) { // NOSONAR javascript:S1172 -- ctx kept for call-site symmetry
		return {
			data: null,
			orderable: false,
			searchable: false,
			className: "juneau-view-select-cell",
			defaultContent: "",
			title: "",
			render: function (_data, type, rowData) {
				if (type && type !== "display") return "";
				const id = rowIdOf(rowData, selectionState.rowIdField);
				const checked = id != null && selectionState.selected.has(String(id));
				const failing = selectionState.selectableWhen
					? firstFailingActionRule(selectionState.selectableWhen, rowData || {}) : null;
				return selectionCellMarkup(checked, id, failing ? failing.reason : null);
			}
		};
	}

	/**
	 * Wires row selection: per-row checkbox toggle (delegated `change` listener - checkboxes are re-created on
	 * every draw, the table element is not), the optional select-all header checkbox (only when `SelectionDef`
	 * declared `selectAll`), and the off-screen-id-drop persistence rule on every `draw.dt` (sort,
	 * page, or an auto-refresh poll tick).  Select-all is scoped to the CURRENT draw's rows only (the ones actually on
	 * screen) - consistent with the drop rule, it can never reach into an off-screen page.
	 */
	function initSelection(table, ctx) {
		function refresh() {
			if (ctx?.bulkToolbar) ctx.bulkToolbar.refresh(ctx.selectionState.selected.size);
			refreshSelectAllHeaderState(table, ctx);
			emitSelection(table, ctx);
		}

		table.addEventListener("change", function (e) {
			const selectionState = ctx.selectionState;
			if (!selectionState) return;
			if (!isOwnTableEvent(table, e)) return;   // a nested table's checkboxes belong to its own selection
			const allCb = e.target?.closest ? e.target.closest(".juneau-view-select-all-checkbox") : null;
			if (allCb) {
				// Scoped to this table's OWN rows: select-all must never reach into a nested table's rows.
				ownRowsWithId(table).forEach(function (tr) {
					const cb = tr.querySelector(".juneau-view-select-checkbox");
					if (!cb || cb.disabled) return;
					const id = tr.getAttribute(ROW_ID_ATTR);
					cb.checked = allCb.checked;
					if (allCb.checked) {
						selectionState.selected.add(id);
						captureRowSnapshot(selectionState, id, rowDataForTr(ctx, tr));
					} else {
						selectionState.selected.delete(id);
					}
				});
				refresh();
				return;
			}
			const cb = e.target?.closest ? e.target.closest(".juneau-view-select-checkbox") : null;
			if (!cb) return;
			const tr = cb.closest("tr");
			const id = tr ? tr.getAttribute(ROW_ID_ATTR) : null;
			if (id == null) return;
			if (cb.checked) {
				selectionState.selected.add(id);
				captureRowSnapshot(selectionState, id, rowDataForTr(ctx, tr));
			} else {
				selectionState.selected.delete(id);
			}
			refresh();
		});

		// Select-all checkbox element is (re)created per build in ensureSelectAllCheckbox - the listener above is
		// delegated off `table` so it is bound exactly once (listener-lifetime class (a)).
	}

	/**
	 * Per-instance off-screen-id-drop prune (listener-lifetime class (b)).  Re-registered against the freshly
	 * constructed DataTables instance on every buildTable; dies with {@code dt.destroy()}.
	 */
	function bindSelectionPrune(table, ctx) {
		const dt = ctx.dataTable;
		if (!dt || !ctx.selectionState) return;
		dt.on("draw.dt", function (e) {
			// Guard against a nested table's draw.dt bubbling up: the parent's selection prune must ignore it (and
			// ownRowsWithId keeps the scan off the nested table's <tbody> rows, which a plain descendant query
			// inside an expanded detail panel would otherwise pick up).
			if (e && e.target !== table) return;
			const selectionState = ctx.selectionState;
			const rows = ownRowsWithId(table);
			// PERSISTENT (default) keeps off-screen ids across paging/sorting/searching; only PAGE scope drops them.
			if (selectionState.scope === "page") {
				const ids = rows.map(function (tr) { return tr.getAttribute(ROW_ID_ATTR); });
				selectionState.selected = new Set(pruneSelection(Array.from(selectionState.selected), ids));
			}
			rows.forEach(function (tr) {
				const id = tr.getAttribute(ROW_ID_ATTR);
				if (selectionState.selected.has(id)) captureRowSnapshot(selectionState, id, rowDataForTr(ctx, tr));
			});
			refreshSelectAllHeaderState(table, ctx);
			if (ctx.bulkToolbar) ctx.bulkToolbar.refresh(selectionState.selected.size);
			emitSelection(table, ctx);
		});
	}

	/** Ensures the select-all checkbox exists in the (possibly restored) selection header cell.  No listener. */
	function ensureSelectAllCheckbox(table) {
		if (table.getAttribute(SELECT_ALL_ATTR) !== "1") return;
		const th = ownNodes(table, table, ".juneau-view-select-th")[0];
		if (!th) return;
		if (th.querySelector(".juneau-view-select-all-checkbox")) return;
		const allCb = document.createElement("input");
		allCb.type = "checkbox";
		allCb.className = "juneau-view-select-all-checkbox";
		allCb.setAttribute("aria-label", t("juneau.views.selectAllRows", "Select all rows on this page"));
		th.appendChild(allCb);
	}

	/**
	 * Reads and JSON.parses the bulk-actions sidecar (`BULK_SIDECAR_ID_PREFIX + id`) - the independently-versioned
	 * {@code BulkMutateDef} contract, deliberately never merged into VIEW_META (R2 guard).  Returns `null` on a
	 * missing or malformed sidecar (the caller treats that as "no usable bulk config" and withholds the toolbar,
	 * rather than guessing).
	 */
	function readBulkDef(id, table) {
		const sidecar = findSidecarNode(BULK_SIDECAR_ID_PREFIX + id, table);
		if (!sidecar) return null;
		return parseJsonSafe(sidecar.textContent);
	}

	/**
	 * Reads the selectableWhen rules (`SELECTABLE_WHEN_SIDECAR_ID_PREFIX + id`) - an array of the same rule objects
	 * `RowAction.enabledWhen` uses.  Returns `null` when absent, empty, or malformed (a malformed sidecar is warned
	 * about and ignored, so every row stays selectable rather than none).
	 */
	function readSelectableWhen(id, table) {
		const node = table?.__juneauSelectableWhenSidecar || findSidecarNode(SELECTABLE_WHEN_SIDECAR_ID_PREFIX + id, table);
		if (!node) return null;
		const rules = parseJsonSafe(node.textContent);
		if (rules == null) {
			warn("Juneau view '" + id + "': selectableWhen sidecar is not valid JSON; ignoring.");
			return null;
		}
		return Array.isArray(rules) && rules.length ? rules : null;
	}

	/**
	 * Builds the bulk-actions toolbar: "N selected \u00b7 Clear selection" plus the action control - ONE declared action
	 * renders as a single "{label} selected ({count})" button, several render as a `<select aria-label="Bulk action">`
	 * and a Go button that stays disabled until an action is chosen.  The whole toolbar is hidden while nothing is
	 * selected.  Every trigger goes through confirmBulkAction(...) - a bulk write is never one click from firing.
	 * Returns `{el, refresh(count)}`; the caller (wireToolbarRightClusterBulk) places `el` in its own row above the
	 * toolbar row.
	 */
	function buildBulkToolbar(bulkDef, table, ctx, selectionState) { // NOSONAR javascript:S3776 -- one builder for the single/dropdown forms; splitting would scatter the shared refresh closure.
		const actions = bulkDef.actions || [];
		const el = document.createElement("div");
		el.className = "juneau-view-bulk-toolbar";
		el.dataset.testid = "bulk-toolbar";
		el.hidden = true;

		const countEl = document.createElement("span");
		countEl.className = "juneau-view-bulk-count";

		const clearLink = document.createElement("button");
		clearLink.type = "button";
		clearLink.className = "juneau-view-bulk-clear";
		clearLink.textContent = t("juneau.views.bulk.clearSelection", "Clear selection");
		clearLink.addEventListener("click", function () {
			selectionState.selected.clear();
			Array.prototype.forEach.call(table.querySelectorAll(".juneau-view-select-checkbox"), function (cb) { cb.checked = false; });
			refreshSelectAllHeaderState(table, ctx);
			refresh(0);
			emitSelection(table, ctx);
		});

		let actionTrigger = null;
		let goBtn = null;
		if (actions.length === 1) {
			const only = actions[0];
			actionTrigger = document.createElement("button");
			actionTrigger.type = "button";
			actionTrigger.className = "juneau-view-bulk-action-btn";
			actionTrigger.addEventListener("click", function () { confirmBulkAction(only, table, ctx, selectionState); });
		} else if (actions.length > 1) {
			const selectEl = document.createElement("select");
			selectEl.className = "juneau-view-bulk-select";
			selectEl.setAttribute("aria-label", t("juneau.views.bulk.action", "Bulk action"));
			const placeholder = document.createElement("option");
			placeholder.value = "";
			placeholder.textContent = t("juneau.views.bulk.choose", "Choose an action\u2026");
			selectEl.appendChild(placeholder);
			actions.forEach(function (a) {
				const opt = document.createElement("option");
				opt.value = a.id;
				opt.textContent = a.label || a.id;
				selectEl.appendChild(opt);
			});
			goBtn = document.createElement("button");
			goBtn.type = "button";
			goBtn.className = "juneau-view-bulk-go";
			goBtn.textContent = t("juneau.views.bulk.go", "Go");
			goBtn.disabled = true;
			selectEl.addEventListener("change", function () { goBtn.disabled = !selectEl.value; });
			goBtn.addEventListener("click", function () {
				const chosen = actions.find(function (a) { return a.id === selectEl.value; });
				if (chosen) confirmBulkAction(chosen, table, ctx, selectionState);
			});
			actionTrigger = selectEl;
		}

		el.appendChild(countEl);
		el.appendChild(clearLink);
		if (actionTrigger) el.appendChild(actionTrigger);
		if (goBtn) el.appendChild(goBtn);

		function refresh(count) {
			el.hidden = count === 0;
			const hidden = count > 0 ? groupHiddenSelected(table) : 0;
			let summary = "";
			if (count > 0) {
				summary = hidden > 0 ? ANNOUNCE.selectedHidden(count, hidden) : t("juneau.views.bulk.selected", "{count} selected \u00b7", {count: count});
			}
			countEl.textContent = summary;
			clearLink.hidden = count === 0;
			if (actions.length === 1) actionTrigger.textContent = t("juneau.views.bulk.actionSelected", "{label} selected ({count})", {label: actions[0].label || actions[0].id, count: count});
		}
		refresh(selectionState ? selectionState.selected.size : 0);

		return { el: el, refresh: refresh };
	}

	/** Confirm renderers registered by name (see {@link #registerConfirmRenderer}); prototype-less so a name is never inherited. */
	const confirmRenderers = Object.create(null);

	/** Dialog chromes registered by name (see {@link #registerDialogChrome}). */
	const dialogChromes = Object.create(null);

	/** Renderer names that always mean the built-in modal: the bulk path's historical "list" token, and "default". */
	const BUILT_IN_CONFIRM_RENDERERS = { "default": 1, "list": 1 };

	/** The page-default confirm renderer name, set by registering a renderer with {@code {asDefault:true}}. */
	let defaultConfirmRendererName = null;

	/**
	 * Registers a named confirm renderer: {@code fn(modal, request)} paints its own UI and returns a boolean (or a
	 * Promise of one) - true to proceed.  Registering a name twice keeps the first and logs.
	 */
	function registerConfirmRenderer(name, fn, opts) {
		if (typeof fn !== "function" || isBlankToken(name) || Object.hasOwn(BUILT_IN_CONFIRM_RENDERERS, name)) {
			console.error("[juneau-views] " + fmt("confirm renderer '%s' cannot be registered", name));
			return;
		}
		if (confirmRenderers[name]) { console.error("[juneau-views] " + fmt("confirm renderer '%s' is already registered", name)); return; }
		confirmRenderers[name] = fn;
		if (opts?.asDefault) defaultConfirmRendererName = name;
	}

	/** Registers a named dialog chrome: {@code fn(parts, modal)} may restyle the header/footer parts of a dialog. */
	function registerDialogChrome(name, fn) {
		if (typeof fn !== "function" || isBlankToken(name)) {
			console.error("[juneau-views] " + fmt("dialog chrome '%s' cannot be registered", name));
			return;
		}
		if (dialogChromes[name]) { console.error("[juneau-views] " + fmt("dialog chrome '%s' is already registered", name)); return; }
		dialogChromes[name] = fn;
	}

	/** One confirm list entry as text: a string verbatim, a row object by its label field then its id. */
	function confirmItemLabel(item, request) {
		if (typeof item === "string") return item;
		const label = request?.labelField ? item?.[request.labelField] : null;
		return String(label ?? item?.id ?? item?.[request?.rowIdField] ?? "");
	}

	/** The renderer-facing description of a confirm request (everything a custom renderer needs to paint it). */
	function describeConfirm(request) {
		return {
			title: request.title || "",
			body: request.body || null,
			items: (request.items || []).map(function (it) { return confirmItemLabel(it, request); }),
			confirmLabel: request.confirmLabel || "Confirm",
			cancelLabel: request.cancelLabel || "Cancel",
			tone: request.tone || "default"
		};
	}

	/**
	 * The one confirm entry point (`JuneauViews.dialogs.confirm`): picks the renderer (request, then the action's
	 * `confirmRenderer`, then the page default, else the built-in modal) and resolves to whether the user confirmed.
	 * A request carrying a function `action` also has it invoked on confirm, which is the bulk path's contract.
	 * A renderer name that was never registered logs E-JS-71 and rejects without running anything.
	 */
	function confirmPipeline(request) {
		request = request || {};
		const act = request.action;
		const name = request.renderer || (act && typeof act === "object" ? act.confirmRenderer : null) || defaultConfirmRendererName;
		const builtIn = !name || Object.hasOwn(BUILT_IN_CONFIRM_RENDERERS, name);
		const render = builtIn ? null : confirmRenderers[name];
		if (!builtIn && !render) {
			console.error("[juneau-views] E-JS-71: " + fmt("confirm renderer '%s' is not registered", name));
			return Promise.reject(new Error("E-JS-71"));
		}
		const modal = describeConfirm(request);
		// The executor runs synchronously, so the built-in modal is on the layer stack by the time confirm() returns.
		return new Promise(function (resolve) { // NOSONAR javascript:S4634 - the executor runs synchronously and turns a throw from the renderer into a rejection
			resolve(render ? render(modal, request) : buildFallbackConfirmModal({ ...request, ...modal }, null, null));
		})
			.then(function (ok) {
				if (ok !== true) return false;
				if (typeof act === "function" && render) act();
				return true;
			});
	}

	/** True while an aggregate bulk form is being fetched, so a second click cannot open a second dialog. */
	let bulkFormPending = false;

	/**
	 * Gates a bulk action behind the mandatory confirm (an action opts out only with `confirm === false`).  Prefers a
	 * host-provided `JuneauViews.dialogs.confirm(opts)` and otherwise falls back to the built-in modal below.  The rows
	 * shown are the per-id snapshots captured while each row was visible, so an id that has since left the page is still
	 * listed by its label rather than as a bare id.
	 *
	 * An aggregate-mode action with a `form` takes the form path: the form is fetched once (a second click while that
	 * fetch is in flight is ignored), the selection is read again once it arrives (an emptied selection opens nothing),
	 * and the dialog is always shown, even when `confirm === false`, because the form needs somewhere to be filled in.
	 * A form dialog always uses the built-in modal, bypassing any custom confirm renderer, so the form is rendered and
	 * validated before anything is posted.  A per-row action ignores any `form`.
	 */
	function confirmBulkAction(action, table, ctx, selectionState) {
		const ids = Array.from(selectionState.selected);
		if (!ids.length) return;
		const hasForm = action.bulkMode === "aggregate" && !isBlankToken(action.form);
		if (action.confirm === false && !hasForm) {
			runBulkActionDeferred(action, table, ctx, selectionState, ids, null);
			return;
		}
		if (!hasForm) { openBulkConfirm(action, table, ctx, selectionState, ids, null); return; }
		if (bulkFormPending) return;
		bulkFormPending = true;
		loadBulkForm(action, table, ctx).then(function (formEl) {
			bulkFormPending = false;
			const current = Array.from(selectionState.selected);
			if (formEl && current.length) openBulkConfirm(action, table, ctx, selectionState, current, formEl);
		});
	}

	/**
	 * Shows the bulk confirm (the host dialog when one is registered, else the built-in modal), carrying the action's form
	 * element when it has one.  A confirm that carries a form always uses the built-in modal, never a host dialog or a
	 * custom confirm renderer, because only that modal renders and validates the form before the action runs.
	 */
	function openBulkConfirm(action, table, ctx, selectionState, ids, formEl) {
		const rows = ids.map(function (id) { return selectionState.snapshots[id] || { id: id }; });
		const opts = {
			title: String(action.confirmTitle || t("juneau.views.confirm", "Confirm")).replace("{count}", String(ids.length)),
			body: typeof action.confirm === "string" ? action.confirm : null,
			items: rows,
			confirmLabel: action.label || action.id,
			tone: action.tone || "default",
			rows: rows,
			labelField: selectionState.labelField,
			rowIdField: selectionState.rowIdField,
			renderer: action.confirmRenderer || "list",
			form: formEl,
			action: function () { runBulkActionDeferred(action, table, ctx, selectionState, ids, formEl); }
		};
		if (!formEl && window.JuneauViews?.dialogs?.confirm) {
			const pending = window.JuneauViews.dialogs.confirm(opts);
			if (typeof pending?.catch === "function") pending.catch(function () { /* already logged by the pipeline */ }); // NOSONAR javascript:S2486 -- a rejected confirm (unregistered renderer) is logged where it is raised
			return;
		}
		buildFallbackConfirmModal(opts, table, selectionState).catch(function (e) {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.confirmDialogFailed", "bulk confirm dialog failed: '{reason}'", {reason: String(e?.message || e)}), table);
		});
	}

	/**
	 * Fetches an aggregate bulk action's form ONCE for the whole selection (no row substitution) and paints it with the
	 * same form renderer a single-row dialog uses.  Resolves to the element holding the painted inputs, or to null after
	 * reporting `juneau.views.bulk.formFailed` (a refused URL, a failed or unreadable fetch, a contract mismatch, or a
	 * payload with no form).
	 */
	function loadBulkForm(action, table, ctx) {
		function failed() {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.formFailed", "Could not load the form for this action."), table);
			return null;
		}
		const resolved = resolveRowActionFormUrl(action.form, {});
		if (resolved.refuse) return Promise.resolve(failed());
		return fetch(resolved.url, { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" } })
			.then(function (resp) {
				if (!resp?.ok) return failed();
				return readBodyText(resp).then(function (text) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope
					const payload = parseJsonSafe(text);
					if (!payload?.form || payload.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION
						|| payload.form.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION) return failed();
					const host = document.createElement("div");
					host.className = "juneau-view-bulk-form";
					host.dataset.testid = "bulk-form";
					appendDialogForm(host, payload.form, table, null, ctx, ++dialogSeq, payload.childActions ?? null);
					return host;
				});
			})
			.catch(failed);
	}

	/**
	 * Hands a confirmed bulk action to the executor; read at click time so the executor can change independently.  An
	 * aggregate action reads its ids from the live selection now rather than from the snapshot taken when the dialog
	 * opened, and sends nothing when the selection has emptied meanwhile.  The form values are read from `formEl` here too.
	 */
	function runBulkActionDeferred(action, table, ctx, selectionState, ids, formEl) {
		const aggregate = action.bulkMode === "aggregate";
		const current = aggregate ? Array.from(selectionState.selected) : ids;
		if (!current.length) return;
		const fields = formEl ? collectDialogFormFields(formEl) : null;
		runBulkAction(action, table, ctx, selectionState, current, fields).catch(function (e) {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.actionFailed", "bulk action '{id}' failed: '{reason}'", {id: String(action.id), reason: String(e?.message || e)}), table);
		});
	}

	/**
	 * The built-in confirm modal (a real layer on the popup stack: focus-trapped, Esc-dismissable, restored focus).
	 * Lists up to 20 selected rows by `labelField` (falling back to the row id) and summarises the remainder.
	 */
	function buildFallbackConfirmModal(opts, _table, selectionState) { // NOSONAR javascript:S1172 -- table kept for call-site symmetry with the dialogs.confirm path.
		return new Promise(function (resolve) {
			let settled = false;
			function settle(ok) { if (!settled) { settled = true; resolve(ok); } }
			const backdrop = document.createElement("div");
			backdrop.className = "juneau-view-dialog-backdrop juneau-view-confirm-modal juneau-view-confirm-modal-" + opts.tone;
			const dialog = document.createElement("div");
			dialog.className = "juneau-view-dialog";
			dialog.setAttribute("role", "dialog");
			dialog.setAttribute("aria-modal", "true");

			const header = document.createElement("div");
			header.className = "juneau-view-dialog-header";
			const title = document.createElement("h2");
			title.className = "juneau-view-dialog-title";
			title.textContent = opts.title;
			header.appendChild(title);
			const dismissBtn = document.createElement("button");
			dismissBtn.type = "button";
			dismissBtn.className = "juneau-view-dialog-dismiss";
			dismissBtn.setAttribute("aria-label", t("juneau.views.close", "Close"));
			dismissBtn.textContent = "\u00D7";
			dismissBtn.addEventListener("click", function () { settle(false); popLayer(backdrop); });
			header.appendChild(dismissBtn);
			dialog.appendChild(header);

			if (opts.body) {
				const body = document.createElement("p");
				body.textContent = opts.body;
				dialog.appendChild(body);
			}

			if (opts.form) dialog.appendChild(opts.form);

			const cap = 20;
			const items = opts.items || [];
			const list = document.createElement("ul");
			list.className = "juneau-view-confirm-list";
			items.slice(0, cap).forEach(function (row) {
				const li = document.createElement("li");
				li.textContent = typeof row === "string" ? row : confirmItemLabel(row, selectionState || opts);
				list.appendChild(li);
			});
			if (items.length > cap) {
				const more = document.createElement("li");
				more.textContent = t("juneau.views.confirm.more", "\u2026and {count} more", {count: items.length - cap});
				list.appendChild(more);
			}
			if (items.length) dialog.appendChild(list);

			const actions = document.createElement("div");
			actions.className = "juneau-view-dialog-actions";
			const cancelBtn = document.createElement("button");
			cancelBtn.type = "button";
			cancelBtn.className = "juneau-view-dialog-cancel";
			cancelBtn.textContent = opts.cancelLabel || t("juneau.views.cancel", "Cancel");
			cancelBtn.addEventListener("click", function () { settle(false); popLayer(backdrop); });
			const confirmBtn = document.createElement("button");
			confirmBtn.type = "button";
			confirmBtn.className = "juneau-view-dialog-confirm" + (opts.tone === "danger" ? " juneau-view-dialog-confirm-danger" : "");
			confirmBtn.textContent = opts.confirmLabel;
			confirmBtn.addEventListener("click", function () {
				if (opts.form && !validateDialogForm(opts.form, true)) return;   // an invalid bulk form keeps the dialog open
				settle(true);
				popLayer(backdrop);
				if (typeof opts.action === "function") opts.action();
			});
			actions.appendChild(cancelBtn);
			actions.appendChild(confirmBtn);
			dialog.appendChild(actions);

			backdrop.appendChild(dialog);
			// Cancel precedes Confirm in tab order, so it is the first focus target; a danger confirm makes that explicit.
			pushLayer(backdrop, { kind: "dialog", trapFocus: true, lightDismiss: false, detachOnPop: true, onDismiss: function () { settle(false); } });
			if (opts.tone === "danger" && typeof cancelBtn.focus === "function") cancelBtn.focus();
		});
	}

	/** Max per-row bulk writes in flight at once - enough to be quick, few enough not to flood a shared backend. */
	const BULK_PER_ROW_CONCURRENCY = 4;

	/**
	 * The summary line every bulk run ends in: `{label}: {s} succeeded[, {n} not found][, {f} failed (ids: ...)]`.
	 * Counts of zero are omitted for the optional clauses so a clean run reads as just "Abort: 3 succeeded".
	 */
	function buildBulkSummaryMessage(label, succeeded, notFound, failedIds) {
		let msg = t("juneau.views.bulk.summary", "{label}: {succeeded} succeeded", {label: label, succeeded: succeeded});
		if (notFound > 0) msg += ", " + t("juneau.views.bulk.summaryNotFound", "{count} not found", {count: notFound});
		if (failedIds.length > 0) msg += ", " + t("juneau.views.bulk.summaryFailed", "{count} failed (ids: {ids})", {count: failedIds.length, ids: failedIds.join(", ")});
		return msg;
	}

	/**
	 * Shows a bulk run's outcome as a toast: a failure is `role=alert` and sticky with a Close button, a clean run is
	 * `role=status` and dismisses itself after 6 seconds.  Appended to the body so a table redraw can never take it down.
	 */
	function showBulkSummaryToast(message, hasFailure) {
		const toast = document.createElement("div");
		toast.className = "juneau-view-bulk-toast " + (hasFailure ? "juneau-view-bulk-toast-alert" : "juneau-view-bulk-toast-status");
		toast.setAttribute("role", hasFailure ? "alert" : "status");
		const text = document.createElement("span");
		text.textContent = message;
		toast.appendChild(text);
		if (hasFailure) {
			const closeBtn = document.createElement("button");
			closeBtn.type = "button";
			closeBtn.className = "juneau-view-bulk-toast-close";
			closeBtn.textContent = t("juneau.views.close", "Close");
			closeBtn.addEventListener("click", function () { toast.remove(); });
			toast.appendChild(closeBtn);
		}
		document.body.appendChild(toast);
		if (!hasFailure) setTimeout(function () { toast.remove(); }, 6000);
		return toast;
	}

	/** Reports a whole-run bulk failure (E-JS-26 / E-JS-27): a console error carrying the message plus a sticky alert toast, never a page banner. */
	function reportBulkFailure(_code, message, table) {
		error(message);
		showBulkSummaryToast(message, true);
		announce(table, message);
	}

	/**
	 * Submits ONE per-row bulk write for `id` and resolves to its outcome - `"succeeded"`, `"notFound"` (HTTP 404) or
	 * `"failed"` - without touching the row's own outcome UI (the row may be on another page; the run's one summary
	 * toast reports for all of them).  The request is the same fail-closed descriptor the single-row action path uses,
	 * built against the row SNAPSHOT captured while the row was visible, so `{field}` tokens in the endpoint still
	 * resolve for a row that has since left the page.  Never rejects.
	 */
	function submitRowActionForId(action, table, id, rowSnapshot, ctx, extra) {
		const tr = ownRowsWithId(table).find(function (t) { return t.getAttribute(ROW_ID_ATTR) === String(id); });
		const rowData = rowSnapshot || (tr ? rowDataForTr(ctx, tr) : null);
		const req = buildActionRequest(
			action, resolveCsrfToken(table), resolveCsrfHeaderName(table), { targetId: id, ...extra }, rowData);
		if (req.refuse) return Promise.resolve({ status: "failed", message: actionRefusalMessage(req.reason) });
		setRowInFlight(tr, true);
		return fetch(req.url, { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" })
			.then(function (resp) {
				if (resp.status === 404) return { status: "notFound" };
				if (!resp.ok) return { status: "failed", message: t("juneau.views.httpStatus", "HTTP {status}", {status: String(resp.status)}), httpStatus: resp.status };
				return readBodyText(resp).then(function (text) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
					const result = parseActionResult(text);
					// A bare 2xx (no typed result) is a success, exactly as the single-row path treats it.
					if (!result || normalizeOutcome(result) === "success") return { status: "succeeded" };
					return { status: "failed", message: result.message };
				});
			})
			.catch(function (e) { return { status: "failed", message: e?.message }; })
			.then(function (outcome) { setRowInFlight(tr, false); return outcome; });
	}

	/** Idempotency keys of aggregate submits that have not had a final answer yet, by action + table + selection + fields. */
	const pendingBulkKeys = new Map();

	/** Whether the status settles the submit, so the next one is a new request: success, or a 4xx that is not a timeout, a still-running 409 or a 429. */
	function bulkStatusIsFinal(status) {
		return status >= 200 && status < 300 || status >= 400 && status < 500 && status !== 408 && status !== 409 && status !== 429;
	}

	/** One aggregate POST of `{ids, idempotencyKey[, fields]}` (`fields` only when the action has a form); resolves to the parsed BulkResult, or null after reporting E-JS-26/27.  A submit that gets no final answer (network error, 5xx, 408, 409, 429) keeps its key, so the user's retry of the same selection is the same request to the server. */
	async function submitAggregateBulk(action, table, ids, fields) {
		const where = { id: String(action.id), table: String(table.id || table.dataset.juneauView || "") };
		const keyScope = JSON.stringify([where.id, where.table, ids.map(String).sort(), fields || null]);
		let idempotencyKey = pendingBulkKeys.get(keyScope);
		if (idempotencyKey == null) {
			idempotencyKey = typeof crypto !== "undefined" && crypto.randomUUID
				? crypto.randomUUID() : Date.now() + "-" + Math.random(); // NOSONAR javascript:S2245 - not security-sensitive (idempotency-key fallback when crypto.randomUUID is unavailable)
			pendingBulkKeys.set(keyScope, idempotencyKey);
		}
		const req = buildActionRequest(action, resolveCsrfToken(table), resolveCsrfHeaderName(table), null, null);
		if (req.refuse) {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.tableActionFailed", "bulk action '{id}' on table '{table}' failed: '{reason}'", {...where, reason: actionRefusalMessage(req.reason)}), table);
			return null;
		}
		let resp;
		try {
			resp = await fetch(req.url, {
				method: req.method, headers: req.headers, credentials: "same-origin",
				body: JSON.stringify(fields ? { ids: ids, idempotencyKey: idempotencyKey, fields: fields } : { ids: ids, idempotencyKey: idempotencyKey })
			});
		} catch (e) {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.tableActionFailed", "bulk action '{id}' on table '{table}' failed: '{reason}'", {...where, reason: String(e?.message || t("juneau.views.bulk.requestFailed", "request failed"))}), table);
			return null;
		}
		if (bulkStatusIsFinal(resp.status)) pendingBulkKeys.delete(keyScope);
		if (!resp.ok) {
			reportBulkFailure("E-JS-26", t("juneau.views.bulk.tableActionFailed", "bulk action '{id}' on table '{table}' failed: '{reason}'", {...where, reason: t("juneau.views.httpStatus", "HTTP {status}", {status: String(resp.status)})}), table);
			return null;
		}
		const body = parseJsonSafe(await readBodyText(resp));
		if (body?.contractVersion !== JUNEAU_BULK_RESULT_CONTRACT_VERSION || !Array.isArray(body.succeeded) || !Array.isArray(body.notFound) || !Array.isArray(body.failed)) {
			reportBulkFailure("E-JS-27", t("juneau.views.bulk.notBulkResult", "bulk action '{id}' on table '{table}': response is not a BulkResult (contractVersion '{version}')", {...where, version: String(body?.contractVersion)}), table);
			return null;
		}
		return body;
	}

	/** Runs the per-row writes at most BULK_PER_ROW_CONCURRENCY at a time; resolves to `{succeeded, notFound, failed}` id lists. */
	function submitPerRowBulk(action, table, ctx, selectionState, ids) {
		const out = { succeeded: [], notFound: [], failed: [], failedStatus: {} };
		const queue = ids.slice();
		let inFlight = 0;
		return new Promise(function (resolve) {
			// A completion refills the free slots, so no more than BULK_PER_ROW_CONCURRENCY run at once and there is no await inside a loop.
			function pump() {
				while (queue.length && inFlight < BULK_PER_ROW_CONCURRENCY) {
					const id = queue.shift();
					inFlight++;
					submitRowActionForId(action, table, id, selectionState.snapshots[id], ctx, null).then(function (o) {
						out[o.status].push(id);
						if (o.status === "failed") {
							out.failedStatus[id] = o.httpStatus || 0;
						}
						inFlight--;
						pump();
					}, function () {
						out.failed.push(id);   // a write that rejected outright still counts as failed
						out.failedStatus[id] = 0;
						inFlight--;
						pump();
					});
				}
				if (! queue.length && inFlight === 0) {
					resolve(out);
				}
			}
			pump();
		});
	}

	/**
	 * Executes one CONFIRMED bulk action over `ids`.  `bulkMode` "aggregate" sends ONE request carrying every id and
	 * reads a BulkResult back; anything else (the default) is N independent per-row writes at <= 4 in flight.  Either
	 * way the run ends in ONE summary toast (also announced politely), the succeeded and not-found ids leave the
	 * selection while failed ids stay selected for a retry, and the table reloads unless the action says
	 * `onSuccess: "none"`.  A whole-run failure (E-JS-26 transport, E-JS-27 non-BulkResult) leaves the selection intact.
	 */
	async function runBulkAction(action, table, ctx, selectionState, ids, fields) {
		let outcome;
		let failedRows;
		if (action.bulkMode === "aggregate") {
			const body = await submitAggregateBulk(action, table, ids, fields);
			if (!body) return;
			outcome = { succeeded: body.succeeded, notFound: body.notFound, failed: body.failed.map(function (f) { return f.id; }) };
			failedRows = body.failed.map(function (f) { return { id: f.id, status: 0 }; });   // BulkResult.Failure is (id, message): an aggregate failure has no per-id HTTP status
		} else {
			outcome = await submitPerRowBulk(action, table, ctx, selectionState, ids);
			failedRows = outcome.failed.map(function (id) { return { id: id, status: outcome.failedStatus[id] || 0 }; });
		}

		outcome.succeeded.concat(outcome.notFound).forEach(function (id) {
			selectionState.selected.delete(String(id));
			delete selectionState.snapshots[String(id)];
		});
		ownRowsWithId(table).forEach(function (tr) {
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			if (cb && !selectionState.selected.has(tr.getAttribute(ROW_ID_ATTR))) cb.checked = false;
		});
		refreshSelectAllHeaderState(table, ctx);
		if (ctx.bulkToolbar) ctx.bulkToolbar.refresh(selectionState.selected.size);
		emitSelection(table, ctx);

		const message = buildBulkSummaryMessage(action.label || action.id, outcome.succeeded.length, outcome.notFound.length, outcome.failed);
		showBulkSummaryToast(message, outcome.failed.length > 0);
		announce(table, message);
		publishBulk(ctx, action.id, outcome.succeeded.slice(), outcome.notFound.slice(), failedRows);   // after its toast

		// navigate and refreshDetail are not special-cased here: like redraw and mergeRow, they reload the table on the bulk path.
		if (action.onSuccess !== "none" && ctx.dataTable) reloadTableData(ctx.dataTable, true);
	}

	/** Renders a VISIBLE, non-blocking inline error line (anti-silent-degradation) into `container`. */
	function renderInlineError(container, message) {
		const el = document.createElement("div");
		el.className = "juneau-view-error";
		el.setAttribute("role", "alert");
		el.textContent = message;
		container.appendChild(el);
	}

	/**
	 * Issues one row action, FAIL-CLOSED.  Resolves the table's token + header name and this row's own
	 * already-fetched data (rowDataForTr - the SAME lookup the `enabledWhen` gate uses, so no second DataTables
	 * read), asks the pure buildActionRequest(...) for a request descriptor - which substitutes any `{property}`
	 * token in `action.endpoint` against that row data - and:
	 *   - on a refusal marker (safe method, or blank/absent/whitespace token) renders a VISIBLE refusal and sends
	 *     NOTHING - no silent degradation, and never an empty-header request the server would 403;
	 *   - otherwise marks the row in-flight and issues the JSON fetch with the CSRF header, then settles
	 *     the row from the typed ActionResult / transport refusal (declarative-modal path).
	 *
	 * This is the DIRECT submit path (no confirmation dialog); a `present=dialog` action goes through
	 * openActionDialog(...) instead.  The optional `extra` payload (idempotencyKey + targetId) is carried on the
	 * dialog path.  The client refusal is defense-against-omission; the landed server-side LoopbackBoundary is the
	 * real control.
	 */
	function submitRowAction(action, table, tr, ctx, extra) {
		const req = buildActionRequest(
			action, resolveCsrfToken(table), resolveCsrfHeaderName(table), extra, rowDataForTr(ctx, tr));
		if (req.refuse) {
			// Client refusal - the ONE terminal where nothing was even SENT: this guard returns before fetch is ever
			// called, so
			// a held dialog can re-enable Confirm and let the operator retry once the declaration is corrected.
			recordRunOutcome(ctx, { outcome: "refusal", message: actionRefusalMessage(req.reason) });
			if (settleDialogResultHold(ctx, "retryable")) renderHeldResultNotice(ctx, actionRefusalMessage(req.reason));
			else renderActionRefusalFor(tr, action, req.reason, ctx);
			return;
		}
		setRowInFlight(tr, true);
		const release = holdRun(ctx);   // the run stays open until this request has settled, whatever the dialog stack does meanwhile
		fetch(req.url, { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" })
			.then(function (resp) {
				return settleActionResponse(resp, action, table, tr, ctx);
			})
			.catch(function () {
				// A network-level failure is itself a terminal outcome: clear the marker (so polling resumes) and
				// render a visible refusal rather than leaving the row stuck in-flight.
				setRowInFlight(tr, false);
				// Network reject - AMBIGUOUS, not retryable.  fetch rejects on a connection dropped AFTER the request
				// was fully
				// sent and processed, so this does NOT prove the write didn't land; re-enabling Confirm would hand
				// the operator a one-click duplicate of a non-idempotent write.  Terminal + Close-only instead.
				if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, REQUEST_UNCONFIRMED_NOTICE());
				else renderActionRefusalFor(tr, action, "request-failed", ctx);
				recordRunOutcome(ctx, { outcome: "unknown", message: REQUEST_UNCONFIRMED_NOTICE() });   // after the paint: the paint records a refusal, and a lost response is not one
			})
			.then(release, release);
	}

	/**
	 * Like {@link submitRowAction}, but resolves to the outcome instead of painting it into the row: `{outcome, message,
	 * result}` where `outcome` is a normalized outcome token ("success", "failure", "refusal", "unknown", ...).  The
	 * caller owns showing a failure and applying a success (see applySuccessBehavior).  Used by the inline cell editor,
	 * which reports a failure inside the cell it is editing rather than in the row's action banner.
	 */
	function submitRowActionForOutcome(action, table, tr, ctx, extra) {
		const rowId = tr?.getAttribute ? tr.getAttribute(ROW_ID_ATTR) : null;
		const req = buildActionRequest(
			action, resolveCsrfToken(table), resolveCsrfHeaderName(table),
			{ ...(rowId == null ? {} : { targetId: rowId }), ...extra }, rowDataForTr(ctx, tr));
		if (req.refuse) return Promise.resolve({ outcome: "refusal", message: actionRefusalMessage(req.reason) });
		setRowInFlight(tr, true);
		return fetch(req.url, { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" })
			.then(function (resp) {
				setRowInFlight(tr, false);
				if (!resp.ok) {
					const boundary = (typeof resp.headers?.get === "function") ? resp.headers.get("X-Request-Boundary") : null;
					return readBodyText(resp).then(function (text) {
						return { outcome: "refusal", message: transportRefusal(resp.status, boundary, parseJsonSafe(text)).message };
					});
				}
				return readBodyText(resp).then(function (text) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
					const result = parseActionResult(text);
					if (!result) return { outcome: "success", result: null };
					return { outcome: normalizeOutcome(result), message: result.message, result: result };
				});
			}, function () {
				setRowInFlight(tr, false);
				return { outcome: "unknown", message: REQUEST_UNCONFIRMED_NOTICE() };
			});
	}

	/**
	 * Whether `table` currently has a row marked in-flight - see hasInFlightRow above; this is
	 * the setter half.  Marks the `<tr>` in-flight for an OUTSTANDING SYNCHRONOUS WRITE and disables its action
	 * trigger so a double-click cannot issue a second write.  The marker is scoped to synchronous writes
	 * ONLY - a long-running async-SSE-job uses a distinct affordance that does not inhibit table polling,
	 * because initPolling skips the WHOLE table's poll while any row carries this marker.
	 */
	function setRowInFlight(tr, on) {
		if (!tr) return;
		if (on) tr.dataset.juneauInflight = "1";
		else delete tr.dataset.juneauInflight;
		const trigger = tr.querySelector ? tr.querySelector(".juneau-view-action-trigger") : null;
		if (trigger) trigger.disabled = !!on;
	}

	/**
	 * Settles a row from an action-submit response - the declarative-modal / in-flight-marker join point.  It ALWAYS clears the in-flight
	 * marker and re-enables the action FIRST (on success, failure, refusal, unknown, AND a transport refusal), so a
	 * stuck marker can never freeze the whole table's polling; then it renders the outcome:
	 *   - non-2xx  -> a visible TRANSPORT refusal built from `X-Request-Boundary` + the `{reason,message}` envelope,
	 *                 WITHOUT requiring the typed action-result schema;
	 *   - 2xx + typed ActionResult -> success (merge/redraw the row from the authoritative payload), failure,
	 *                 named refusal, or a non-optimistic unknown - every outcome is rendered, none is silent;
	 *   - 2xx + no typed body -> a bare success (the pre-416 behavior: redraw for an onSuccess=redraw action).
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function settleActionResponse(resp, action, table, tr, ctx) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine, so complexity is inherent.
		setRowInFlight(tr, false);   // EVERY terminal outcome clears the marker first - polling must always resume.
		if (! resp) {
			// an absent response does not prove the write didn't land, so `unknown` never re-enables Confirm.
			const o = { outcome: "unknown" };
			recordRunOutcome(ctx, o);
			if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, actionOutcomeMessage(o));
			else renderActionOutcomeFor(tr, o, ctx);
			return;
		}

		if (! resp.ok) {
			const boundaryReason = (typeof resp.headers?.get === "function")
				? resp.headers.get("X-Request-Boundary") : null;
			return readBodyText(resp).then(function (text) {
				const t = transportRefusal(resp.status, boundaryReason, parseJsonSafe(text));
				const o = { outcome: "refusal", transport: true, refusalCode: t.code, message: t.message };
				recordRunOutcome(ctx, o);
				// a boundary/transport refusal is a gate saying no - nothing was written, so retry is safe and
				// is the point.  The hand-off sits INSIDE this callback, next to the paint it replaces: at the
				// arm's outer `return` the refusal text does not exist yet and the notice would race the button.
				if (settleDialogResultHold(ctx, "retryable")) renderHeldResultNotice(ctx, actionOutcomeMessage(o));
				else renderActionOutcomeFor(tr, o, ctx);
			}).catch(function () { settleBodyReadFailure(action, table, tr, ctx); });   // body-read failure
		}

		return readBodyText(resp).then(function (text) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
			// Async-SSE-job feature: an ASYNC action's start POST returns a job pointer (not a terminal result).  The in-flight
			// marker was ALREADY cleared above (first line of settle), so table polling has resumed BEFORE the long
			// job runs - the job then uses the DISTINCT job-running affordance (data-juneau-job), never
			// data-juneau-inflight, so hasInFlightRow/initPolling never freeze the whole table for the job's
			// duration.
			const started = parseJobStarted(text);
			if (started) {
				// CLOSE FIRST, then stream.  The order is load-bearing, not cosmetic - startJobStream paints
				// setRowJobRunning/renderJobProgress into the ROW, so a still-open backdrop would hide the whole
				// progress affordance behind a dialog that can never settle (a job pointer is not a terminal
				// result and can never carry a resultForm), and a throw in stream setup would strand that busy
				// modal permanently over a running job.
				settleDialogResultHold(ctx, "closeCommitted");
				startJobStream(started, action, table, tr, ctx);
				return;
			}
			const result = parseActionResult(text);
			if (! result) {                    // bare 2xx, no typed result -> pre-416 success behavior.
				applySuccessBehavior(action, table, tr, ctx, null);
				recordRunOutcome(ctx, { outcome: "success" });
				// a bare 2xx IS a success carrying no typed body and therefore no resultForm - the matrix's
				// "success, no resultForm" cell.  Whole-stack close, and the row render is left exactly as today
				// (closeCommitted returns false, so nothing downstream is skipped).
				settleDialogResultHold(ctx, "closeCommitted");
				return;
			}
			if (result.contractVersion != null && result.contractVersion !== JUNEAU_ACTION_RESULT_CONTRACT_VERSION) {
				const o = { outcome: "unknown",
					message: t("juneau.views.actionResult.contractMismatch", "action-result contract mismatch (page='{page}', runtime='{runtime}')",
						{page: String(result.contractVersion), runtime: String(JUNEAU_ACTION_RESULT_CONTRACT_VERSION)}) };
				// same family as the contract-mismatch terminal - the mismatch text is carried into the dialog notice
				// verbatim.
				recordRunOutcome(ctx, o);
				if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, actionOutcomeMessage(o));
				else renderActionOutcomeFor(tr, o, ctx);
				return;
			}
			const outcome = normalizeOutcome(result);
			// The typed-outcome terminal is the one with more than one disposition.  Keyed on the hold's ABSENCE rather
			// than on a
			// falsy hand-off return, because closeCommitted also returns false and must emit NO diagnostic.
			const held = ctx?._resultHold != null;
			if (outcome === "success")
				applySuccessBehavior(action, table, tr, ctx, result);
			const o = (outcome === "success")
				? { outcome: "success", replay: !! result.replay, message: result.message }
				: { outcome: outcome, refusalCode: result.refusalCode, message: result.message, replay: !! result.replay };
			recordRunOutcome(ctx, o);
			if (held && outcome === "success" && ! isBlankToken(result.resultForm)) {
				// The RECEIPT branch, and it FETCHES BEFORE IT SETTLES.  Settling here would clear ctx._resultHold
				// before the GET resolves, so every arm inside fetchResultForm would take the layer-gone escape and
				// a committed write with a perfectly good receipt payload would paint no receipt at all, silently.
				fetchResultForm(result.resultForm, action, table, tr, ctx);
				return;
			}
			let disposition = "terminal";
			if (outcome === "success") disposition = "closeCommitted";
			else if (outcome === "refusal") disposition = "retryable";
			if (settleDialogResultHold(ctx, disposition)) renderHeldResultNotice(ctx, actionOutcomeMessage(o));
			else renderActionOutcomeFor(tr, o, ctx);
			// an UNHELD success carrying a resultForm keeps its success banner byte-identical and adds ONE
			// non-alarming diagnostic - a consumer authoring mistake must not make a committed write look failed.
			if (! held && outcome === "success" && ! isBlankToken(result.resultForm))
				renderResultFormIgnored(tr, ctx);
		}).catch(function () { settleBodyReadFailure(action, table, tr, ctx); });   // body-read failure
	}

	/**
	 * The shared terminal for a REJECTED response-body read, on either of settleActionResponse's two
	 * readBodyText(...) chains.  readBodyText is defensive about `resp.text` being absent or throwing
	 * synchronously, but it returns the real {@code Response.text()} promise for a real response, and that
	 * REJECTS on a truncated / aborted body stream, a decode error, or an already-consumed body.  With no handler
	 * such a failure bypasses the transport-refusal terminal on the non-2xx chain and the typed-outcome terminals on
	 * the 2xx chain entirely: no hand-off runs,
	 * ctx._resultHold is never cleared, and a held dialog sits disabled + busy forever.
	 *
	 * <p>Terminal, for the same reason a network reject is: to have a body to read at all the response HEADERS were
	 * already
	 * received, so the request reached the server and the server answered - the write is not provably absent and
	 * Confirm must not re-enable.  Unheld, it falls back to today's honest non-optimistic `unknown` render.
	 */
	function settleBodyReadFailure(_action, _table, tr, ctx) {
		recordRunOutcome(ctx, { outcome: "unknown", message: BODY_UNREADABLE_NOTICE() });
		if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, BODY_UNREADABLE_NOTICE());
		else renderActionOutcomeFor(tr, { outcome: "unknown", message: BODY_UNREADABLE_NOTICE() }, ctx);
	}

	/** Reads a fetch Response body as text, defensively (a stubbed/absent body resolves to "" rather than throwing). */
	function readBodyText(resp) {
		if (typeof resp?.text === "function") {
			try { return Promise.resolve(resp.text()); } catch (e) { return Promise.resolve(""); } // NOSONAR javascript:S2486 -- an unreadable body deliberately reads as empty
		}
		return Promise.resolve("");
	}

	/**
	 * Applies a successful action's onSuccess behavior: `mergeRow` re-renders the row from the result's authoritative
	 * payload, `redraw` reloads the table, `refreshDetail` reloads the row detail that hosts the action's table (see
	 * refreshOwningDetail), and `navigate` moves the page to the result's `navigateTo` when that is a same-origin path
	 * (otherwise it warns once and redraws).  A bare success (no typed result) with onSuccess=redraw still redraws,
	 * preserving the pre-416 direct-submit behavior.
	 *
	 * <p>A ROW-LESS (ribbon-hosted) dialog declaring `mergeRow` has no row to merge into, so it redraws instead:
	 * mergeRowFromResult is never called with a null `tr` (it dereferences it), and a successful row-less write
	 * still shows up in the table rather than silently changing nothing.
	 *
	 * <p>Returns `{painted, handled}`.  `painted` says the result's message is already shown (painted into the row's
	 * detail panel, or, for `refreshDetail`, raised as a toast because the rebuild would wipe a painted message), so a
	 * caller with no other place to show it can fall back to a toast.  `handled` says the behavior already redrew or
	 * moved the page, so a caller that would otherwise reload the table must not fetch it a second time.
	 */
	function applySuccessBehavior(action, _table, tr, ctx, result, quiet) { // NOSONAR javascript:S3776 - success-behavior dispatch: one branch per action result kind
		const refreshing = action.onSuccess === "refreshDetail";
		let painted = false;
		if (! quiet && result?.message) {
			if (refreshing) {
				showBulkSummaryToast(String(result.message), false);   // the detail is rebuilt below, which would wipe a painted message
				painted = true;
			} else {
				painted = paintActionMessageIntoDetail(tr, action?.id, result.message);
			}
		}
		const live = ctx?.redraw && !ctx._released;
		let handled = false;
		if (action.onSuccess === "mergeRow" && result?.row != null && tr) {
			mergeRowFromResult(tr, ctx, result.row);
			handled = true;
		} else if (refreshing) {
			handled = refreshOwningDetail(ctx);
		} else if (action.onSuccess === "navigate") {
			const target = result?.navigateTo;
			if (typeof target === "string" && target.startsWith("/") && ! hasUnsafeUrlChars(target) && isSameOriginUrl(target)) {
				window.location.assign(target);
				handled = true;
			} else {
				warn("Juneau view: a navigate action needs a same-origin navigateTo in its result; the table was redrawn instead.");
				if (live) { ctx.redraw(); handled = true; }
			}
		} else if ((action.onSuccess === "redraw" || (action.onSuccess === "mergeRow" && ! tr)) && live) {
			ctx.redraw();
			handled = true;
		}
		return { painted: painted, handled: handled };
	}

	/**
	 * Reloads the row detail that hosts `ctx`'s table: redraws the PARENT table, whose draw handler re-opens every open
	 * detail row on its active tab from freshly fetched row data (see reopenDetailRows), rebuilding the nested table
	 * as part of that.  No new fetch path.  A table that is not inside a detail panel (or whose parent table is not
	 * initialised) simply redraws itself, as `redraw` does.  The parent is resolved and checked on its own, so a
	 * nested table that has already been released still refreshes through a live parent.  Returns whether anything was
	 * redrawn.
	 */
	function refreshOwningDetail(ctx) {
		const panel = ctx?.table?.closest ? ctx.table.closest(".juneau-view-detail-panel") : null;
		const parentTable = panel?._juneauParentTr ? owningViewTable(panel._juneauParentTr) : null;
		const pctx = parentTable?.__juneauCtx;
		if (pctx?.redraw && ! pctx._released) {
			pctx.redraw();
			return true;
		}
		if (ctx?.redraw && ! ctx._released) {
			ctx.redraw();
			return true;
		}
		return false;
	}

	/**
	 * Re-renders a row from the ActionResult's authoritative row payload (the `MERGE_ROW` case).  Prefers
	 * DataTables' native row API when present; otherwise fires an optional `ctx.mergeRow(tr, rowData)` hook.  Always
	 * stamps `data-juneau-row-merged` on the row so the re-render is observable (and so a host can style a
	 * just-updated row).
	 */
	function mergeRowFromResult(tr, ctx, rowData) {
		let mergedViaDt = false;
		try {
			if (typeof ctx?.dataTable?.row === "function") {
				const row = ctx.dataTable.row(tr);
				if (typeof row?.data === "function") {
					row.data(rowData);
					if (typeof row.draw === "function") row.draw(false);
					mergedViaDt = true;
				}
			}
		} catch (e) { mergedViaDt = false; } // NOSONAR javascript:S2486 -- failure is recorded in mergedViaDt and handled by the mergeRow fallback
		if (! mergedViaDt && typeof ctx?.mergeRow === "function") ctx.mergeRow(tr, rowData);
		if (tr?.dataset) tr.dataset.juneauRowMerged = "1";
	}

	/**
	 * Renders a VISIBLE settled-outcome banner into the row's actions cell (anti-silent-degradation): success gets a
	 * `role=status`, everything else (failure, refusal, transport refusal, cancelled, unknown) gets a `role=alert`.
	 * Distinct from renderRowActionRefusal (which is the pre-flight fail-closed refusal); this is the post-response
	 * outcome.
	 */
	function renderActionOutcome(tr, cls) {
		const cell = tr.querySelector ? (tr.querySelector(".juneau-view-actions-cell") || tr.lastElementChild || tr) : tr;
		let banner = cell.querySelector ? cell.querySelector(".juneau-view-action-outcome") : null;
		if (! banner) {
			banner = document.createElement("div");
			banner.className = "juneau-view-action-outcome";
			banner.dataset.testid = "action-outcome";
			cell.appendChild(banner);
		}
		const state = cls.outcome || "unknown";
		banner.dataset.state = state;
		banner.setAttribute("role", state === "success" ? "status" : "alert");
		banner.textContent = actionOutcomeMessage(cls);
	}

	// ==================================================================================================================
	// ROW-LESS (RIBBON-HOSTED) DIALOG SEAM: the same dialog machinery, with no `tr` behind it
	// ==================================================================================================================

	const RIBBON_BANNER_HOST_CLASS = "juneau-view-ribbon-banner-host";

	/**
	 * The display name for an action in a message: `label` (a RowAction's field), then `title` (a RibbonAction's
	 * field), then the raw `id`.  A RibbonAction carries `title` and no `label`, so before this widening every
	 * ribbon-hosted message fell through to the raw id ("Action 'add-project' not sent: ...").  Widening the READ is
	 * backward-compatible in both directions - a RowAction still resolves through `label` first, and no second name
	 * for one concept is added to either bean.
	 */
	function actionDisplayName(action) {
		return action?.label || action?.title || action?.id;
	}

	/**
	 * This table's OWN toolbar row (the ribbon's host row), ownership-scoped: a nested table's toolbar row lives
	 * INSIDE this table's subtree (in an expanded row-detail panel), so the one that is not inside `table` is ours -
	 * the same discipline stripGeneratedDom already applies when sweeping it.
	 */
	function ownToolbarRow(table) {
		const wrapper = findViewWrapper(table);
		if (! wrapper || typeof wrapper.querySelectorAll !== "function") return null;
		for (const row of wrapper.querySelectorAll(".juneau-view-toolbar-row"))
			if (! isInside(table, row)) return row;
		return null;
	}

	/**
	 * Tells the run tracker on `ctx` (a chart card's action run; see NS.actions) how the run is going.  A no-op on
	 * every ctx that has no tracker, which is every table and ribbon ctx.  The LAST outcome recorded is the one the
	 * run resolves with.
	 */
	function recordRunOutcome(ctx, o) {
		if (typeof ctx?._recordOutcome === "function")
			ctx._recordOutcome({ outcome: o?.outcome || "unknown", message: o?.message });
	}

	/**
	 * Marks one piece of asynchronous work (a submit, a form GET, a confirm prompt) as keeping the tracked run open,
	 * and returns the function that ends it - idempotent, and it checks whether the run has now settled.  Without a
	 * tracker on `ctx` this does nothing.
	 */
	function holdRun(ctx) {
		if (!ctx?._runTracker) return function () { /* nothing is tracking this ctx */ };
		ctx._submitsInFlight++;
		let done = false;
		return function () {
			if (done) return;
			done = true;
			ctx._submitsInFlight--;
			ctx._checkSettle?.();
		};
	}

	/**
	 * Lazily creates this view's RIBBON-ANCHORED banner host - where a row-less dialog's refusals and settled
	 * outcomes render, since there is no row actions cell to put them in.  Anchored immediately after the toolbar
	 * row that holds the ribbon, so the message reads as belonging to the control that opened the dialog.
	 *
	 * <p>Tracked on `ctx` rather than looked up by selector (a re-init's teardown removes it with this table's other
	 * generated DOM); a host whose node is no longer attached is rebuilt rather than reused.  Returns null when
	 * there is nowhere to attach - the caller then renders nothing rather than throwing.
	 */
	function ribbonBannerHost(ctx) {
		const table = ctx?.table;
		if (! table || ctx._released) return null;
		const existing = ctx._ribbonBannerHost;
		if (existing?.parentNode) return existing;
		if (ctx._chartHost) return null;   // a chart card's banner host is made once per run, never rebuilt outside the card
		const row = ownToolbarRow(table);
		const parent = row?.parentNode || findViewWrapper(table);
		if (! parent?.appendChild) return null;
		const host = document.createElement("div");
		host.className = RIBBON_BANNER_HOST_CLASS;
		host.dataset.testid = "ribbon-banner-host";
		if (row?.nextSibling) parent.insertBefore(host, row.nextSibling);
		else parent.appendChild(host);
		ctx._ribbonBannerHost = host;
		return host;
	}

	/** Finds (or creates once) one named banner inside the ribbon-anchored host; null when there is no host. */
	function ribbonBanner(ctx, cls, testid) {
		const host = ribbonBannerHost(ctx);
		if (! host) return null;
		let banner = host.querySelector ? host.querySelector("." + cls) : null;
		if (! banner) {
			banner = document.createElement("div");
			banner.className = cls;
			banner.dataset.testid = testid;
			host.appendChild(banner);
		}
		return banner;
	}

	/** The row-less twin of renderRowActionRefusal: a VISIBLE pre-flight refusal in the ribbon-anchored host. */
	function renderRibbonActionRefusal(ctx, action, reason) {
		const banner = ribbonBanner(ctx, "juneau-view-ribbon-action-refusal", "ribbon-action-refusal");
		if (! banner) return;
		banner.setAttribute("role", "alert");
		banner.textContent = t("juneau.views.refusal.actionNotSent", "Action '{name}' not sent: {reason}.",
			{name: actionDisplayName(action) || t("juneau.views.actionNoun", "action"), reason: actionRefusalMessage(reason)});
	}

	/** The row-less twin of renderActionOutcome: a VISIBLE settled outcome in the ribbon-anchored host. */
	function renderRibbonActionOutcome(ctx, cls) {
		const banner = ribbonBanner(ctx, "juneau-view-ribbon-action-outcome", "ribbon-action-outcome");
		if (! banner) return;
		const state = cls.outcome || "unknown";
		banner.dataset.state = state;
		banner.setAttribute("role", state === "success" ? "status" : "alert");
		banner.textContent = actionOutcomeMessage(cls);
	}

	/**
	 * One job per row: refuses `action` with `row-job-running`, sending nothing and opening no dialog, when the row
	 * already has a pending or running job in ROW_JOBS (a `JuneauViews.jobs` run or another row action's job).  Returns
	 * whether it refused.  A row-less dispatch has no row to be busy and always proceeds.
	 */
	function refuseBusyRow(action, table, tr, ctx) {
		const rowId = tr && typeof tr.getAttribute === "function" ? tr.getAttribute(ROW_ID_ATTR) : null;
		if (! table || isBlankToken(rowId) || ! ROW_JOBS.has(rowJobKey(table, rowId))) return false;
		renderActionRefusalFor(tr, action, "row-job-running", ctx);
		return true;
	}

	/**
	 * Routes a pre-flight refusal to the host that exists: a row's actions cell when there is a row, the
	 * ribbon-anchored host when there is not.  renderRowActionRefusal itself is left dereferencing `tr` unguarded -
	 * a row-less caller must land in the row-less host, not in a null-tolerant version of the row one.
	 */
	function renderActionRefusalFor(tr, action, reason, ctx) {
		recordRunOutcome(ctx, { outcome: "refusal", message: actionRefusalMessage(reason) });
		if (tr) renderRowActionRefusal(tr, action, reason);
		else renderRibbonActionRefusal(ctx, action, reason);
	}

	/** The settled-outcome half of renderActionRefusalFor's routing (renderActionOutcome also dereferences `tr`). */
	function renderActionOutcomeFor(tr, cls, ctx) {
		recordRunOutcome(ctx, cls);
		if (tr) renderActionOutcome(tr, cls);
		else renderRibbonActionOutcome(ctx, cls);
	}

	// ==================================================================================================================
	// ASYNC JOBS (async-SSE-job feature): a long-running job streamed over SSE, with a DISTINCT running affordance
	// ==================================================================================================================

	/**
	 * Marks a row as running a LONG async job (async-SSE-job feature) - deliberately a DIFFERENT attribute
	 * (`data-juneau-job`) from the synchronous in-flight marker (`data-juneau-inflight`).  This is the whole point
	 * of the separate marker: hasInFlightRow (and therefore initPolling) freezes the ENTIRE table's polling while ANY
	 * row
	 * carries `data-juneau-inflight`, which is correct for a short synchronous write but catastrophic for a job
	 * that can run up to the server's 120s hard timeout - it would hide a resurrected incident on a PagerDuty
	 * table for the whole job.  A job therefore NEVER sets `data-juneau-inflight`; it sets this distinct marker,
	 * which hasInFlightRow does NOT read, so the table keeps polling for the entire duration of the job.  The
	 * action trigger is disabled while running so a second job cannot be started on the same row.
	 */
	function setRowJobRunning(tr, on) {
		if (!tr) return;
		if (on) tr.dataset.juneauJob = "1";
		else delete tr.dataset.juneauJob;
		const trigger = tr.querySelector ? tr.querySelector(".juneau-view-action-trigger") : null;
		if (trigger) trigger.disabled = !!on;
	}

	/**
	 * Where an async job paints, for either kind of caller: a table row (the row's actions cell) or a row-less one (the
	 * ribbon-anchored banner host, or a chart card's banner host, which the chart action context presets as the same
	 * ctx slot).  Internal: a null `container()` means there is nowhere to paint, and every method then does nothing
	 * rather than throwing.
	 *
	 * <p>A row marks itself running through {@link #setRowJobRunning}; a row-less host counts its running jobs in
	 * `data-juneau-job` on the container (absent again at zero), so two overlapping jobs do not clear each other's
	 * marker.
	 *
	 * <p>A row host never trusts the `<tr>` it was given: a poll redraw replaces it, so every method paints the row's
	 * CURRENT `<tr>` (see liveRowFor), or the original one when the row is no longer drawn.
	 */
	function jobHostFor(tr, ctx) {
		const live = liveRowFor(tr);
		const host = {
			get row() { return live(); },
			container: function () {
				const r = live();
				if (r) return r.querySelector ? (r.querySelector(".juneau-view-actions-cell") || r.lastElementChild || r) : r;
				return ribbonBannerHost(ctx);
			},
			setRunning: function (on) {
				const r = live();
				if (r) { setRowJobRunning(r, on); return; }
				const c = host.container();
				if (!c?.dataset) return;
				const n = Math.max(0, (Number.parseInt(c.dataset.juneauJob, 10) || 0) + (on ? 1 : -1));
				if (n > 0) c.dataset.juneauJob = String(n);
				else delete c.dataset.juneauJob;
			},
			outcome: function (o) { if (!ctx?._released) renderActionOutcomeFor(live(), o, ctx); },
			refusal: function (action, reason) {
				if (ctx?._released) return;
				const r = live();
				if (r) renderRowActionRefusal(r, action, reason);
				else renderRibbonActionRefusal(ctx, action, reason);
			},
			focusAnchor: function () {
				const r = live();
				if (r) return r.querySelector ? r.querySelector(".juneau-view-action-trigger") : null;
				const chart = ctx?._chartHost;
				if (chart) {
					const plot = chart.querySelector ? chart.querySelector(".jc-chart-plot") : null;
					return plot && chart.isConnected !== false ? plot : null;
				}
				const c = host.container();
				if (c?.setAttribute) c.setAttribute("tabindex", "-1");
				return c;
			}
		};
		return host;
	}

	/**
	 * A resolver for `tr`'s current `<tr>`: `tr` itself while it is still in its view table, else the redrawn row with
	 * the same `data-juneau-row-id`, else `tr`.  Without a table or a row id there is nothing to look up, so it is `tr`.
	 */
	function liveRowFor(tr) {
		if (! tr) return function () { return null; };
		const table = owningViewTable(tr);
		const rowId = typeof tr.getAttribute === "function" ? tr.getAttribute(ROW_ID_ATTR) : null;
		return function () {
			if (! table || isBlankToken(rowId) || isInside(table, tr)) return tr;
			return findRowTr(table, rowId) || tr;
		};
	}

	/** {@code table}'s own drawn `<tr>` whose `data-juneau-row-id` is `rowId`, or null. */
	function findRowTr(table, rowId) {
		for (const n of ownNodes(table, table, "tr[" + ROW_ID_ATTR + "]"))
			if (n.getAttribute(ROW_ID_ATTR) === rowId) return n;
		return null;
	}

	// ------------------------------------------------------------------------------------------------------------------
	// The page's row-job registry: one entry per (view, row id) while a job is pending (key fetch, submit) or running.
	// The map, not the DOM marker, is what "this row is busy" means, because a redraw replaces the <tr>.
	// ------------------------------------------------------------------------------------------------------------------

	const ROW_JOBS = new Map();

	function rowJobKey(table, rowId) {
		return viewSidecarKey(table) + "\u0000" + rowId;
	}

	/** Registers a pending entry for the row, or returns null when one already exists. */
	function reserveRowJob(table, rowId, actionId, paint) {
		const key = rowJobKey(table, rowId);
		if (ROW_JOBS.has(key)) return null;
		const entry = { key: key, sidecar: viewSidecarKey(table), rowId: rowId, action: actionId, state: "pending", started: null,
			paint: paint === "none" ? "none" : "row", cancelUrl: null, cancelling: null };
		// Settles with the job pointer when the entry starts running, or null when it is released first (jobs.pending).
		entry.ready = new Promise(function (resolve) { entry.resolveReady = resolve; });
		ROW_JOBS.set(key, entry);
		return entry;
	}

	/** Marks `entry` running for `started` and wakes every jobs.pending waiter. */
	function startRowJob(entry, started) {
		entry.state = "running";
		entry.started = started;
		// A string copy: a later rewrite of the shared ref (active, handle.job, onStart) must not redirect the cancel.
		entry.cancelUrl = typeof started?.cancelUrl === "string" ? started.cancelUrl : null;
		entry.resolveReady(started);
	}

	/**
	 * Marks the row's entry running for `started`, and hooks the table's redraw so the marker survives it.  A
	 * `JuneauViews.jobs` run passes the entry it reserved (`owned`) and adopts only that one; a row action, which has no
	 * pending phase, registers its own entry and never adopts another's.  Returns the entry, or null for a row-less job,
	 * a row whose entry belongs to a different job, or an owned entry that was released first.
	 */
	function claimRowJob(table, tr, ctx, started, action, owned) {
		const rowId = tr && typeof tr.getAttribute === "function" ? tr.getAttribute(ROW_ID_ATTR) : null;
		if (! table || ! tr || isBlankToken(rowId)) return null;
		let entry = ROW_JOBS.get(rowJobKey(table, rowId));
		if (owned ? entry !== owned : entry) return null;
		if (! entry) {
			entry = reserveRowJob(table, rowId, action?.id ?? null);
			entry.rowAction = true;
		}
		startRowJob(entry, started);
		hookRowJobRedraw(ctx);
		notifyPollPausedChange(ctx);
		return entry;
	}

	/** Drops `entry` if it is still the registered one (idempotent). */
	function releaseRowJob(entry, ctx) {
		if (! entry || ROW_JOBS.get(entry.key) !== entry) return;
		ROW_JOBS.delete(entry.key);
		entry.resolveReady(null);
		notifyPollPausedChange(ctx);
	}

	/** Re-applies `data-juneau-job` to every drawn row of `table` that has a registry entry. */
	function reapplyRowJobMarkers(table) {
		if (! table || ROW_JOBS.size === 0) return;
		const sidecar = viewSidecarKey(table);
		for (const e of ROW_JOBS.values()) {
			if (e.sidecar !== sidecar) continue;
			const tr = findRowTr(table, e.rowId);
			if (tr) setRowJobRunning(tr, true);
		}
	}

	/** Binds reapplyRowJobMarkers to the table's `draw.dt`, once per ctx. */
	function hookRowJobRedraw(ctx) {
		const dt = ctx?.dataTable;
		if (! dt || ctx._jobsDrawHooked || typeof dt.on !== "function") return;
		ctx._jobsDrawHooked = true;
		dt.on("draw.dt", function (e) {
			if (e && ctx.table && e.target !== ctx.table) return;   // a nested table's draw bubbles up
			reapplyRowJobMarkers(ctx.table);
		});
	}

	/**
	 * Whether some row of `table` with a pending or running `JuneauViews.jobs` job has its detail panel expanded and
	 * attached.  Holds the poll timer's draw (isPollSuspended, ctx._shouldCancelPollDraw) for every view, opted in or
	 * not: the draw would destroy the panel the job is streaming into.  A collapsed row's job, a row action's job (it
	 * streams into the row, not the panel) and a job on a row that is not drawn hold nothing.
	 */
	function hasOpenRunningJobPanel(table) {
		if (! table || ROW_JOBS.size === 0) return false;
		const sidecar = viewSidecarKey(table);
		for (const e of ROW_JOBS.values()) {
			if (e.sidecar !== sidecar || e.rowAction) continue;
			const tr = findRowTr(table, e.rowId);
			const panel = tr?._juneauDetailPanel;
			if (panel && tr.classList?.contains("juneau-view-detail-open") && isAttachedNode(panel)) return true;
		}
		return false;
	}

	/** The `JuneauViews.jobs` state of a typed terminal result. */
	function jobStateOf(result) {
		if (! result) return "error";
		if (result.contractVersion != null && result.contractVersion !== JUNEAU_ACTION_RESULT_CONTRACT_VERSION) return "error";
		const outcome = normalizeOutcome(result);
		if (outcome === "refusal") return "refused";
		if (outcome === "failure") return "failed";
		return JOB_STATE_BY_OUTCOME[outcome] || "error";
	}

	/** Calls one `JuneauViews.jobs` hook; a throw is logged (E-JS-113) and never interrupts the job. */
	function callJobHook(hooks, name, arg) {
		const fn = hooks?.[name];
		if (typeof fn !== "function") return;
		try {
			fn(arg);
		} catch (e) {
			console.error("[juneau-views] E-JS-113: " + fmt("jobs hook '%s' threw: %s", name, e?.message || e));
		}
	}

	function endJobHooks(hooks, state, result, error) {
		callJobHook(hooks, "onEnd", Object.freeze({ state: state, result: result ?? null, error: error ?? null }));
	}

	const JOB_KEYS = new WeakMap();
	let jobKeySeq = 0;

	/** The stable per-job key that names a job's progress element: its jobId when that is a legal key, else a minted one. */
	function jobKeyFor(started) {
		if (typeof started?.jobId === "string" && BUS_TOPIC_KEY.test(started.jobId)) return started.jobId;
		let key = JOB_KEYS.get(started);
		if (!key) {
			key = "j" + (++jobKeySeq);
			if (started && typeof started === "object") JOB_KEYS.set(started, key);
		}
		return key;
	}

	/** This job's progress element inside `container`, or null. */
	function findJobProgress(container, key) {
		if (!container?.querySelectorAll) return null;
		for (const el of container.querySelectorAll(".juneau-view-job-progress"))
			if (el.dataset.juneauJobKey === key) return el;
		return null;
	}

	/**
	 * Renders (and updates) this job's VISIBLE, live progress element in the host's container, plus a Cancel button
	 * wired to the job's cancelUrl when that URL is trusted.  One element per job (`data-juneau-job-key`), so two jobs
	 * on one host each keep their own.  The progress text is painted with `textContent` ONLY (never innerHTML) - the
	 * streamed content is customer-adjacent and this origin holds the CSRF token, so a typed/escaped path is the
	 * only safe one (same invariant as the modal fields), and an unchanged text is not rewritten.
	 * Distinct `data-testid`/class from the settled-outcome banner so a running job and a terminal outcome are never
	 * confused.
	 */
	function renderJobProgress(host, started, action, table, text, entry) {
		const cell = host.container();
		if (!cell) return;
		const key = jobKeyFor(started);
		let banner = findJobProgress(cell, key);
		if (! banner) {
			banner = document.createElement("div");
			banner.className = "juneau-view-job-progress";
			banner.dataset.testid = "job-progress";
			banner.dataset.juneauJobKey = key;
			banner.setAttribute("role", "status");
			const msg = document.createElement("span");
			msg.className = "juneau-view-job-progress-msg";
			banner.appendChild(msg);
			if (isTrustedJobUrl(started?.cancelUrl)) {
				const cancel = document.createElement("button");
				cancel.type = "button";
				cancel.className = "juneau-view-job-cancel";
				cancel.textContent = t("juneau.views.cancel", "Cancel");
				cancel.setAttribute("aria-label", t("juneau.views.job.cancelNamed", "Cancel {name}", {name: actionDisplayName(action) || t("juneau.views.job.noun", "job")}));
				cancel.addEventListener("click", function () {
					if (cancel.disabled) return;
					cancel.disabled = true;   // one cancel request per click; only a failed request hands the button back
					const sending = entry ? cancelRowJob(entry, table, host, action) : cancelJob(started, table, host, action);
					sending.then(function (sent) { if (!sent) cancel.disabled = false; });
				});
				banner.appendChild(cancel);
			}
			cell.appendChild(banner);
		}
		const msgEl = banner.querySelector(".juneau-view-job-progress-msg");
		const next = (text == null ? "" : String(text));
		if (msgEl && msgEl.textContent !== next) msgEl.textContent = next;
	}

	/**
	 * Removes one job's live progress element (called when that job settles to a terminal outcome).  If focus was on
	 * the element being removed, it moves to the host's anchor so a keyboard user is not dropped onto the page body.
	 */
	function clearJobProgress(host, started) {
		const el = findJobProgress(host.container(), jobKeyFor(started));
		if (!el?.parentNode) return;
		const hadFocus = typeof el.contains === "function" && el.contains(document.activeElement);
		el.remove();
		if (!hadFocus) return;
		const anchor = host.focusAnchor();
		if (typeof anchor?.focus === "function") anchor.focus();
	}

	/**
	 * Opens the SSE progress stream for a started async job and drives its host through the lifecycle (async-SSE-job feature).
	 * The stream URL ITSELF is the capability (an unguessable >=128-bit token) - a browser EventSource CANNOT set
	 * an X-Csrf-Token header, so unguessability is the access control, not a CSRF header; it is therefore
	 * opened only when it is a same-origin URL, never a URL a response body pointed elsewhere.  `progress`
	 * events update the live element; the single terminal `result` event carries the typed ActionResult and settles
	 * the host (reusing the same normalize/contract-check/render path as a synchronous result, so cancelled /
	 * cancelled-after-effect render via actionOutcomeMessage without any new UI).  A stream error is itself a
	 * non-optimistic terminal outcome.  Throughout, a row carries only the DISTINCT `data-juneau-job` marker, so
	 * the table keeps polling.
	 *
	 * <p>Row-less callers (a ribbon dialog, a chart card) pass `tr == null`; their progress and outcome paint through
	 * the host's own container.  A run tracker on `ctx` counts the job for as long as its stream is open.
	 *
	 * <p>A row job is registered in the row-job registry for as long as its stream is open, so a redraw re-applies its
	 * marker and a second `JuneauViews.jobs` run on the row is refused.
	 *
	 * <p>`opts` (`JuneauViews.jobs`; absent for every other caller, which keeps their behavior unchanged):
	 * <ul>
	 * 	<li>`fromStart` - open the history form of the stream URL (jobHistoryUrl), so the whole log replays.
	 * 	<li>`tolerateReconnect` - an `error` while the source is CONNECTING is the browser reconnecting, not the end.
	 * 	<li>`hooks` - `onStart(ref)`, `onProgress(line)`, `onResult(result)`, `onEnd({state, result, error})`; every
	 * 		return path, early ones included, ends with exactly one `onEnd`.
	 * 	<li>`paint: "none"` - paint nothing (no progress element, no outcome, no detail message); the marker, the run
	 * 		tracker, the source bookkeeping and the bus events stay.
	 * 	<li>`signal` - an AbortSignal that closes the stream (the server job keeps running).
	 * 	<li>`entry` - the row-job registry entry the run reserved; the stream adopts only that one (claimRowJob).
	 * </ul>
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function startJobStream(started, action, table, tr, ctx, opts) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine, so complexity is inherent.
		const o = opts || {};
		const paint = o.paint !== "none";
		const hooks = o.hooks || null;
		if (ctx?._released) {   // the host was released while the start request was in flight: open no stream
			endJobHooks(hooks, "error", null, { reason: "released" });
			return null;
		}
		const host = jobHostFor(tr, ctx);
		if (typeof EventSource === "undefined") {
			// No SSE transport in this browser - a visible, non-optimistic outcome; polling was never frozen.
			if (paint) host.outcome({ outcome: "unknown", message: t("juneau.views.job.noEventSource", "live progress is unavailable in this browser") });
			endJobHooks(hooks, "error", null, { reason: "no-event-source" });
			return null;
		}
		if (!isTrustedJobUrl(started.streamUrl)) {
			if (paint) host.outcome({ outcome: "unknown",
				message: t("juneau.views.job.untrustedStream", "the job started, but its progress URL is not on this site, so progress is not shown") });
			endJobHooks(hooks, "error", null, { reason: "untrusted-stream-url" });
			return null;
		}
		let es;
		try {
			es = o.fromStart ? new EventSource(jobHistoryUrl(started.streamUrl)) : new EventSource(started.streamUrl);
		} catch (e) { // NOSONAR javascript:S2486 - the failure is an expected outcome here and the fallback handles it
			if (paint) host.outcome({ outcome: "unknown", message: t("juneau.views.job.streamOpenFailed", "the progress stream could not be opened") });
			endJobHooks(hooks, "error", null, { reason: "stream-failed" });
			return null;
		}
		host.setRunning(true);
		const entry = claimRowJob(table, tr, ctx, started, action, o.entry);
		if (paint) renderJobProgress(host, started, action, table, "Working\u2026", entry);
		if (ctx?._runTracker) ctx._jobsRunning++;
		const st = { settled: false };
		publishJobEvent(started, "start");
		callJobHook(hooks, "onStart", started);
		function finish(result, fallback) {
			if (st.settled) return false;
			st.settled = true;
			es.close();
			if (ctx?._jobSources) ctx._jobSources.delete(es);
			try {
				host.setRunning(false);
				if (paint) clearJobProgress(host, started);
				if (result) finishJobFromResult(action, table, host, ctx, result, ! paint);
				else if (paint) host.outcome(fallback);
			} finally {
				releaseRowJob(entry, ctx);
				if (ctx?._runTracker) ctx._jobsRunning--;
				ctx?._checkSettle?.();
			}
			return true;
		}
		es.addEventListener("progress", function (e) {
			if (! st.settled) {
				if (paint) {
					renderJobProgress(host, started, action, table, e.data, entry);
					paintActionMessageIntoDetail(host.row, action?.id, e.data);
				}
				publishJobEvent(started, "progress", e.data);
				callJobHook(hooks, "onProgress", e.data);
			}
		});
		es.addEventListener("result", function (e) {
			const result = parseActionResult(e.data);
			const first = ! st.settled;
			finish(result, { outcome: "unknown", message: t("juneau.views.job.noReadableResult", "the job produced no readable result") });
			if (first) publishJobEvent(started, "result", result);   // after finish(): the row has settled before any subscriber reacts
			if (first && hooks) {
				if (result) callJobHook(hooks, "onResult", result);
				endJobHooks(hooks, jobStateOf(result), result, result ? null : { reason: "no-result" });
			}
		});
		es.addEventListener("error", function () {
			if (o.tolerateReconnect && es.readyState === 0) return;   // CONNECTING: the browser is reconnecting
			if (finish(null, { outcome: "unknown", message: t("juneau.views.job.streamInterrupted", "the progress stream was interrupted") }))
				endJobHooks(hooks, "error", null, { reason: "stream-interrupted" });
		});
		if (o.signal && typeof o.signal.addEventListener === "function") {
			const abort = function () {
				if (finish(null, { outcome: "unknown", message: t("juneau.views.job.streamClosed", "the progress stream was closed") }))
					endJobHooks(hooks, "error", null, { reason: "aborted" });
			};
			if (o.signal.aborted) abort();
			else o.signal.addEventListener("abort", abort, { once: true });
		}
		if (ctx && ! st.settled) {
			if (!ctx._jobSources) ctx._jobSources = new Set();
			ctx._jobSources.add(es);
		}
		return es;
	}

	/**
	 * Settles a job host from an async job's terminal ActionResult (the SSE `result` event) - the async twin of
	 * settleActionResponse's 2xx typed branch, reusing the SAME contract-version handshake, outcome normalization,
	 * success behavior and visible-outcome render.  cancelled / cancelled-after-effect are just outcomes here;
	 * actionOutcomeMessage already renders both.  `host` is a job host (see jobHostFor).  `quiet` (a
	 * `paint: "none"` job) applies the success behavior without painting anything.
	 */
	function finishJobFromResult(action, table, host, ctx, result, quiet) {
		const paint = quiet ? function () {} : function (o) { host.outcome(o); };
		if (! result) { paint({ outcome: "unknown" }); return; }
		if (result.contractVersion != null && result.contractVersion !== JUNEAU_ACTION_RESULT_CONTRACT_VERSION) {
			paint({ outcome: "unknown",
				message: t("juneau.views.actionResult.contractMismatch", "action-result contract mismatch (page='{page}', runtime='{runtime}')",
					{page: String(result.contractVersion), runtime: String(JUNEAU_ACTION_RESULT_CONTRACT_VERSION)}) });
			return;
		}
		const outcome = normalizeOutcome(result);
		if (outcome === "success") {
			applySuccessBehavior(action, table, host.row ?? null, ctx, result, quiet);
			paint({ outcome: "success", replay: !! result.replay, message: result.message });
		} else {
			paint({
				outcome: outcome, refusalCode: result.refusalCode, message: result.message, replay: !! result.replay
			});
		}
	}

	// ---- Server-side filtered export ----------------------------------------------------------------------------

	/** Log code for an `exportUrl` that is missing or not on this site. */
	const EXPORT_ORIGIN_ERROR = "E-JS-133";

	/** A server-chosen download filename is used only when it matches this; anything else gets a safe local name. */
	const EXPORT_FILENAME_PATTERN = /^[A-Za-z0-9._-]{1,100}$/;

	/** Longest server message shown for a 400, 413 or 429 export response. */
	const EXPORT_MESSAGE_MAX = 300;

	/**
	 * Wires a table context for server export: records whether `exportUrl` is usable (relative or same-origin),
	 * installs `ctx.runServerExport` for the ribbon's export buttons, and creates the abort controller that closes the
	 * export's progress stream when the table is torn down.  Runs before the ribbon is built.
	 */
	function installServerExport(ctx, viewDef) {
		const wanted = (viewDef.ribbon || []).some(function (a) { return a?.type === "export" && a.mode === "server"; });
		ctx.exportUrlOk = typeof viewDef.exportUrl === "string" && isTrustedJobUrl(viewDef.exportUrl);
		if (wanted && !ctx.exportUrlOk && !ctx.__exportOriginWarned) {
			ctx.__exportOriginWarned = true;
			console.error("[juneau-views] " + EXPORT_ORIGIN_ERROR + ": exportUrl must be set and same-origin");
		}
		ctx.exportBusy = false;
		ctx.exportJobActive = false;
		ctx.exportAbort = typeof AbortController === "function" ? new AbortController() : null;
		ctx.runServerExport = function (format) { runServerExport(ctx, viewDef, format); };
	}

	/** Releases the export's progress stream and busy state (table teardown). */
	function releaseServerExport(ctx, keepToasts) {
		try { if (ctx.exportAbort) ctx.exportAbort.abort(); } catch (e) { /* already aborted */ } // NOSONAR javascript:S2486 -- best-effort cleanup
		ctx.exportAbort = null;
		ctx.exportBusy = false;
		ctx.exportJobActive = false;
		if (keepToasts === true) {
			return; // a rebuild keeps a finished export's toast (and its Download link)
		}
		if (ctx._exportToast?.el?.remove) {
			ctx._exportToast.el.remove();
		}
		ctx._exportToast = null;
		(ctx._exportKept || []).forEach(function (h) { if (h?.el?.remove) h.el.remove(); });
		ctx._exportKept = [];
	}

	/** The data keys of the visible, non-synthetic columns, in display order. */
	function exportColumnKeys(ctx) {
		const dt = ctx?.dataTable;
		const cols = ctx?.optsColumns || [];
		const keys = [];
		if (!dt || typeof dt.column !== "function") {
			return keys;
		}
		cols.forEach(function (c, i) {
			if (!c || c._juneau || typeof c.data !== "string" || c.data === "") {
				return;
			}
			if (dt.column(i).visible()) {
				keys.push(c.data);
			}
		});
		return keys;
	}

	/** The table's live DataTables request (search, order, per-column search) with the paging reset to "everything". */
	function exportRequestSnapshot(ctx) {
		const dt = ctx.dataTable;
		const order = typeof dt?.order === "function" ? (dt.order() || []) : [];
		return {
			draw: 0,
			start: 0,
			length: -1,
			search: { value: typeof dt?.search === "function" ? (dt.search() || "") : "", regex: false },
			// DataTables keeps an entry with an empty direction after a sort is cleared but never sends it; neither do we.
			order: order.filter(function (o) { return o?.[1] === "asc" || o?.[1] === "desc"; }).map(function (o) { return { column: o[0], dir: o[1] }; }),
			columns: (ctx.optsColumns || []).map(function (c, i) {
				return {
					data: typeof c?.data === "string" ? c.data : null,
					name: c?.name || "",
					searchable: c?.searchable !== false,
					orderable: c?.orderable !== false,
					search: { value: typeof dt?.column === "function" ? (dt.column(i).search() || "") : "", regex: false }
				};
			})
		};
	}

	/** The export request: URL (ribbon and URL-state params, nested scope), request headers (including the security token) and JSON body. */
	function buildExportRequest(ctx, viewDef, format, keys) {
		const deps = { ribbonActiveState: function () { return ctx.activeState || {}; } };
		const request = buildServerRequest({ columns: ctx.optsColumns }, viewDef, deps, exportRequestSnapshot(ctx));
		request.length = -1;   // a marker only; the server pages the export itself
		const ribbon = NS.ribbon;
		const extra = { ...(ribbon ? ribbon.ribbonQueryParams(viewDef, ctx.activeState || {}) : {}), ...urlStateRequestParams(ctx) };
		const scope = ctx.nestedScope;
		if (scope?.param) {
			const pid = typeof scope.parentId === "function" ? scope.parentId() : scope.parentId;
			if (pid != null && String(pid) !== "") {
				extra[scope.param] = pid;
			}
		}
		const headers = { "Content-Type": "application/json", "Accept": "application/json" };
		const csrf = resolveServerCsrf(ctx.table);
		if (csrf) {
			headers[csrf.headerName] = csrf.token;
		}
		return {
			url: appendQueryParams(viewDef.exportUrl, extra),
			headers: headers,
			body: JSON.stringify({ format: format, columns: keys, request: request })
		};
	}

	/** The text shown for a failed export response: the server's own message for 400, 413 and 429, else only the status. */
	function exportErrorText(status, text) {
		if (status !== 400 && status !== 413 && status !== 429) {
			return "HTTP " + status;
		}
		let msg = null;
		try {
			const o = JSON.parse(text);
			if (o && typeof o.message === "string") {
				msg = o.message;
			}
		} catch (e) { msg = text; } // NOSONAR javascript:S2486 -- a non-JSON body is used as plain text
		msg = (msg == null ? "" : String(msg)).trim();
		if (msg === "") {
			return "HTTP " + status;
		}
		return msg.length > EXPORT_MESSAGE_MAX ? msg.substring(0, EXPORT_MESSAGE_MAX) : msg;
	}

	/** The download filename: the server's own when it is plain, else the view's `exportFilename` (or id) plus the format's extension. */
	function exportFilenameFrom(contentDisposition, viewDef, format) {
		const cd = typeof contentDisposition === "string" ? contentDisposition : "";
		const star = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(cd);
		const plain = /filename\s*=\s*"?([^";]+)"?/i.exec(cd);
		const candidates = [];
		if (star) {
			try { candidates.push(decodeURIComponent(star[1].trim())); } catch (e) { /* undecodable: ignored */ } // NOSONAR javascript:S2486 -- an undecodable name falls through to the next candidate
		}
		if (plain) {
			candidates.push(plain[1].trim());
		}
		for (const name of candidates) {
			if (EXPORT_FILENAME_PATTERN.test(name)) {
				return name;
			}
		}
		const base = String(viewDef.exportFilename || viewDef.id || "export").replaceAll(/[^A-Za-z0-9._-]/g, "_");
		return (base + "." + String(format).replaceAll(/[^A-Za-z0-9]/g, "")).substring(0, 100);
	}

	/** Saves a blob through a temporary link, then releases its object URL. */
	function saveExportBlob(blob, name) {
		const url = URL.createObjectURL(blob);
		const a = document.createElement("a");
		a.setAttribute("href", url);
		a.download = name;
		a.rel = "noopener";
		document.body.appendChild(a);
		a.click();
		a.remove();
		setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
	}

	/** Disables (or re-enables) every enabled export button and flags it busy for assistive tech. */
	function setExportBusy(ctx, busy) {
		(ctx._exportButtons || []).forEach(function (b) {
			b._exportBusy = busy;
			b.disabled = busy || b._appDisabled === true;   // never re-enable a button the application disabled
			if (busy) {
				b.setAttribute("aria-busy", "true");
			} else {
				b.removeAttribute("aria-busy");
			}
		});
	}

	/**
	 * Shows (replacing any previous) the export toast: text, an optional Cancel button, an optional Download link (only
	 * for an address the caller already trusted), and a Close button.  Built with textContent and setAttribute only.
	 * Returns the toast handle `{el, text, download}`.
	 */
	function showExportToast(ctx, message, opts) {
		const o = opts || {};
		const prev = ctx._exportToast;
		if (prev?.download) {   // an undismissed Download link stays until closed
			ctx._exportKept ||= [];
			ctx._exportKept.push(prev);
		} else if (prev?.el?.remove) {
			prev.el.remove();
		}
		const toast = document.createElement("div");
		toast.className = "juneau-view-bulk-toast jc-export-toast " + (o.error ? "juneau-view-bulk-toast-alert" : "juneau-view-bulk-toast-status");
		toast.setAttribute("role", "group");
		toast.setAttribute("aria-label", t("juneau.views.export.label", "Export"));
		const text = document.createElement("span");
		text.className = "jc-export-toast-text";
		text.textContent = message;
		toast.appendChild(text);
		const handle = { el: toast, text: text, download: null, cancel: null };
		if (typeof o.cancel === "function") {
			const cancelBtn = document.createElement("button");
			cancelBtn.type = "button";
			cancelBtn.className = "jc-export-toast-cancel";
			cancelBtn.textContent = t("juneau.views.cancel", "Cancel");
			cancelBtn.addEventListener("click", function () {
				cancelBtn.disabled = true;
				o.cancel();
			});
			toast.appendChild(cancelBtn);
			handle.cancel = cancelBtn;
		}
		if (typeof o.download === "string") {
			const link = document.createElement("a");
			link.className = "jc-export-toast-download";
			link.setAttribute("href", o.download);
			link.setAttribute("download", "");
			link.rel = "noopener";
			link.textContent = t("juneau.views.download", "Download");
			toast.appendChild(link);
			handle.download = link;
		}
		const closeBtn = document.createElement("button");
		closeBtn.type = "button";
		closeBtn.className = "juneau-view-bulk-toast-close";
		closeBtn.textContent = t("juneau.views.close", "Close");
		closeBtn.addEventListener("click", function () {
			toast.remove();
			if (ctx._exportToast === handle) {
				ctx._exportToast = null;
			}
			if (ctx._exportKept) {
				ctx._exportKept = ctx._exportKept.filter(function (h) { return h !== handle; });
			}
		});
		toast.appendChild(closeBtn);
		document.body.appendChild(toast);
		if (handle.download && ctx.exportKeyboard === true && exportFocusUnmoved(ctx) && typeof handle.download.focus === "function") {
			handle.download.focus();
		}
		ctx._exportToast = handle;
		return handle;
	}

	/**
	 * Whether the keyboard focus is still where the export started: nowhere in particular (the disabled button gave it
	 * up) or on that button.  A user who moved on, say into Search, keeps their focus.
	 */
	function exportFocusUnmoved(ctx) {
		const a = document.activeElement;
		return !a || a === document.body || a === ctx._exportOrigin;
	}

	/** Reports a failed export to the live region and the toast. */
	function failExport(ctx, message) {
		const msg = t("juneau.views.export.failed", "Export failed: {reason}", {reason: String(message)});
		announce(ctx.table, msg);
		showExportToast(ctx, msg, { error: true });
	}

	// ==================================================================================================================
	// COPY AS TSV / MARKDOWN AND CLIENT CSV DOWNLOAD  (the ribbon's `export` item with mode `copy`)
	// ==================================================================================================================

	/** Log code for a `copyMaxRows` that is not a whole number from 1 to {@link COPY_LIMIT_MAX}. */
	const COPY_LIMIT_ERROR = "E-JS-136";
	const COPY_LIMIT_DEFAULT = 10000;
	const COPY_LIMIT_MAX = 100000;
	/** The first characters a spreadsheet reads as a formula; the same set the server's CSV writer guards. */
	const COPY_FORMULA_CHARS = "=+-@\t\n\r";
	const COPY_KIND_NAMES = { tsv: "TSV", markdown: "Markdown", csv: "CSV" };

	/** The text with a single quote in front when its first character would be read as a formula; empty text is unchanged. */
	function copyGuard(text) {
		return text !== "" && COPY_FORMULA_CHARS.includes(text.at(0)) ? "'" + text : text;
	}

	/** A finite number as plain decimal text, never in exponent form. */
	function copyNumberText(n) {
		const s = String(n);
		const e = s.search(/[eE]/);
		if (e < 0) {
			return s;
		}
		const exp = Number(s.substring(e + 1));
		let mantissa = s.substring(0, e);
		const sign = mantissa.startsWith("-") ? "-" : "";
		if (sign) {
			mantissa = mantissa.substring(1);
		}
		const dot = mantissa.indexOf(".");
		const digits = mantissa.replace(".", "");
		const pos = (dot < 0 ? mantissa.length : dot) + exp;
		if (pos <= 0) {
			return sign + "0." + "0".repeat(-pos) + digits;
		}
		if (pos >= digits.length) {
			return sign + digits + "0".repeat(pos - digits.length);
		}
		return sign + digits.substring(0, pos) + "." + digits.substring(pos);
	}

	/** A value as the text of a string cell: strings as they are, objects as compact JSON, anything else its string form. */
	function copyRawText(value) {
		if (typeof value === "string") {
			return value;
		}
		if (value !== null && typeof value === "object") {
			try { return JSON.stringify(value); } catch (e) { return String(value); } // NOSONAR javascript:S2486 -- an unserializable object falls back to its string form
		}
		return String(value);
	}

	/** A date as ISO-8601 in the server's form: whole seconds carry no fraction, anything else the milliseconds. */
	function copyIsoText(date) {
		const text = date.toISOString();
		return text.endsWith(".000Z") ? text.slice(0, -5) + "Z" : text;
	}

	/**
	 * One cell as `{text, guard}`: `guard` says the text is a string cell the formula guard applies to.  Numbers and
	 * booleans are never guarded.  `fmt` is the column's `exportFormat` id; unset infers from the JS value.
	 */
	function copyCell(value, fmt) {
		if (value == null) {
			return { text: "", guard: false };
		}
		const str = function (guard) { return { text: copyRawText(value), guard: guard }; };
		const num = function () {
			if (typeof value === "number") {
				return { text: Number.isFinite(value) ? copyNumberText(value) : "", guard: false };
			}
			return str(true);
		};
		switch (fmt) {
			case "unsafe-raw": return str(false);
			case "raw": case "custom": return str(true);
			case "number": return num();
			case "bool": return typeof value === "boolean" ? { text: String(value), guard: false } : str(true);
			case "iso":
				if (typeof value === "number" || Object.prototype.toString.call(value) === "[object Date]") {
					try { return { text: copyIsoText(new Date(value)), guard: true }; } catch (e) { return str(true); } // NOSONAR javascript:S2486 -- an invalid date falls back to its raw text
				}
				return str(true);
			default:
				if (typeof value === "number") {
					return num();
				}
				if (typeof value === "boolean") {
					return { text: String(value), guard: false };
				}
				return str(true);
		}
	}

	/** The cell text as written to a file or the clipboard: guarded when it is a string cell. */
	function copyCellText(cell) {
		return cell.guard ? copyGuard(cell.text) : cell.text;
	}

	/** Replaces tabs and line breaks inside a TSV field with spaces. */
	function tsv(s) { return s.replaceAll(/\r\n|[\t\r\n]/g, " "); }

	/** Encodes the header labels and cells as TSV, Markdown (a pipe table) or CSV, in the server writer's byte form for CSV. */
	function copyEncode(kind, labels, rows) {
		if (kind === "markdown") {
			const esc = function (s) { return s.replaceAll("\\", String.raw`\\`).replaceAll("|", String.raw`\|`).replaceAll(/\r\n|[\r\n]/g, " "); };
			const lines = ["| " + labels.map(esc).join(" | ") + " |", "| " + labels.map(function () { return "---"; }).join(" | ") + " |"];
			rows.forEach(function (r) { lines.push("| " + r.map(function (c) { return esc(c.text); }).join(" | ") + " |"); });
			return lines.join("\n");
		}
		if (kind === "csv") {
			const field = function (s) { return /[",\r\n]/.test(s) ? "\"" + s.replaceAll("\"", "\"\"") + "\"" : s; };
			let out = labels.map(function (l) { return field(copyGuard(l)); }).join(",") + "\r\n";
			rows.forEach(function (r) { out += r.map(function (c) { return field(copyCellText(c)); }).join(",") + "\r\n"; });
			return out;
		}
		const lines = [labels.map(function (l) { return tsv(copyGuard(l)); }).join("\t")];
		rows.forEach(function (r) { lines.push(r.map(function (c) { return tsv(copyCellText(c)); }).join("\t")); });
		return lines.join("\n");
	}

	/** The most rows one copy takes: the view's `copyMaxRows` when valid, else 10000; a bad value is logged once. */
	function copyLimit(ctx) {
		const v = ctx?.viewDef?.copyMaxRows;
		if (v == null) {
			return COPY_LIMIT_DEFAULT;
		}
		if (Number.isInteger(v) && v >= 1 && v <= COPY_LIMIT_MAX) {
			return v;
		}
		if (ctx && !ctx._copyLimitWarned) {
			ctx._copyLimitWarned = true;
			console.warn("[juneau-views] " + COPY_LIMIT_ERROR + ": copyMaxRows '" + v + "' is not a whole number from 1 to " + COPY_LIMIT_MAX + "; using " + COPY_LIMIT_DEFAULT);
		}
		return COPY_LIMIT_DEFAULT;
	}

	/** The row ids currently struck as removed by a live update (this table's own rows, never a nested table's); they are on the current page, so the DOM knows them. */
	function copyGhostIds(ctx) {
		const out = new Set();
		const t = ctx?.table;
		if (!t || typeof t.querySelectorAll !== "function") {
			return out;
		}
		ownNodes(t, t, "tr." + ROW_GHOST_CLASS).forEach(function (tr) {
			const id = tr.getAttribute(ROW_ID_ATTR);
			if (id != null) {
				out.add(String(id));
			}
		});
		return out;
	}

	/** The rows the table shows: the filtered rows of a client table, the current page of a server table; removed rows left out. */
	function copyShownRows(ctx) {
		const dt = ctx?.dataTable;
		if (!dt || typeof dt.rows !== "function") {
			return [];
		}
		const sel = ctx.clientFiltered === false ? { page: "current" } : { search: "applied", order: "applied" };
		const rows = dt.rows(sel).data().toArray();
		const field = ctx.selectionState?.rowIdField;
		const ghosts = field ? copyGhostIds(ctx) : null;
		return ghosts?.size ? rows.filter(function (r) { return !ghosts.has(String(r?.[field])); }) : rows;
	}

	/** The `exportFormat` id each catalog column carries, by data key. */
	function copyFormatsByKey(ctx) {
		const out = Object.create(null);
		(ctx?.viewDef?.columns || []).forEach(function (c) {
			const k = c?.data ?? c?.key;
			if (typeof k === "string" && typeof c.exportFormat === "string") {
				out[k] = c.exportFormat;
			}
		});
		return out;
	}

	/**
	 * What a copy would take: the selected rows when any are selected, else the filtered rows (client table) or the
	 * current page (server table), cut to {@link copyLimit}.  Returns `{scope, count, total, labels, truncated, missing, cells}`.
	 */
	function copyBuild(ctx, kind) {
		const keys = exportColumnKeys(ctx);
		const catalog = ctx.effectiveColumns || [];
		const labels = keys.map(function (k) {
			const c = catalog.find(function (e) { return e?.data === k; });
			return c?.title != null && String(c.title).trim() !== "" ? String(c.title) : k;
		});
		const formats = copyFormatsByKey(ctx);
		const getters = keys.map(function (k) { return rawCellGetter(k); });
		const sel = ctx.selectionState;
		const shown = copyShownRows(ctx);
		let rows = shown;
		let scope = ctx.clientFiltered === false ? "page" : "filtered";
		let missing = 0;
		if (sel?.selected.size > 0) {
			// Rows come out in the order they were selected: the row as the table shows it now, else the snapshot taken
			// while it was last visible; an id with neither is counted as not available.
			scope = "selection";
			const field = sel.rowIdField;
			const byId = new Map();
			shown.forEach(function (r) { byId.set(String(r?.[field]), r); });
			rows = [];
			sel.selected.forEach(function (id) {
				const row = byId.get(String(id)) || sel.snapshots?.[id];
				if (row) {
					rows.push(row);
				} else {
					missing++;
				}
			});
		}
		const total = rows.length;
		const limit = copyLimit(ctx);
		const truncated = total > limit;
		if (truncated) {
			rows = rows.slice(0, limit);
		}
		const cells = rows.map(function (r) {
			return keys.map(function (k, i) { return copyCell(copyRead(getters[i], r, k), formats[k]); });
		});
		return { kind: kind, scope: scope, count: rows.length, total: total, labels: labels, truncated: truncated, missing: missing, cells: cells };
	}

	/** A cell's raw value: a flat property of that exact name when the row has one, else the dotted path into nested data. */
	function copyRead(getter, row, key) {
		if (row == null) {
			return undefined;
		}
		if (Object.hasOwn(row, key)) {
			return row[key];
		}
		return getter(row);
	}

	/** The download filename: the view's export name, title or id (made plain) plus a local date and time stamp. */
	function copyFilename(viewDef, when) {
		const base = String(viewDef?.exportFilename || viewDef?.title || viewDef?.id || "table").replaceAll(/[^A-Za-z0-9._-]+/g, "_").substring(0, 60);
		const d = when || new Date();
		const p = function (n) { return String(n).padStart(2, "0"); };
		return base + "-" + d.getFullYear() + p(d.getMonth() + 1) + p(d.getDate()) + "-" + p(d.getHours()) + p(d.getMinutes()) + ".csv";
	}

	/** The visible label and the accessible name of a copy button; the name counts the selected rows. */
	function copyButtonText(ctx, kind) {
		const n = ctx?.selectionState?.selected?.size || 0;
		const page = ctx?.clientFiltered === false && n === 0;
		let label;
		if (kind === "csv") {
			label = page ? ANNOUNCE.copyKindCsvPage : ANNOUNCE.copyKindCsv;
		} else {
			label = ANNOUNCE.copyKindLabel(COPY_KIND_NAMES[kind] || String(kind).toUpperCase(), page);
		}
		return { label: label, aria: ANNOUNCE.copyAria(label, n) };
	}

	/** Writes text to the clipboard through an off-screen read-only textarea; true when the browser accepted the copy. */
	function copyViaTextarea(text) {
		try {
			return copyViaTextareaUnsafe(text);
		} catch (e) { // NOSONAR javascript:S2486 -- a refused copy is reported to the user
			return false;
		}
	}

	function copyViaTextareaUnsafe(text) {
		const prev = document.activeElement;
		const ta = document.createElement("textarea");
		ta.value = text;
		ta.setAttribute("readonly", "readonly");
		ta.setAttribute("aria-hidden", "true");
		if (ta.style) {
			ta.style.position = "fixed";
			ta.style.top = "-1000px";
			ta.style.left = "0";
			ta.style.opacity = "0";
		}
		document.body.appendChild(ta);
		if (typeof ta.focus === "function") {
			ta.focus();
		}
		if (typeof ta.select === "function") {
			ta.select();
		}
		let ok = false;
		try { ok = document.execCommand("copy") === true; } catch (e) { ok = false; } // NOSONAR javascript:S2486 -- a refused copy is reported to the user; javascript:S1874 -- execCommand is the only copy fallback where navigator.clipboard is unavailable
		ta.remove();
		if (prev && typeof prev.focus === "function") {
			prev.focus();
		}
		return ok;
	}

	/** Writes text to the clipboard: the async API on a secure page, else (or when it refuses) the textarea route. */
	function copyToClipboard(text) {
		if (asyncClipboardUsable()) {
			// An async wrapper turns a synchronous throw from writeText into a rejection, so both failures take the textarea route.
			return (async function () { return navigator.clipboard.writeText(text); })()
				.then(function () { return true; }, function () { return copyViaTextarea(text); });
		}
		return Promise.resolve(copyViaTextarea(text));
	}

	/** True when the async clipboard API can be tried (a secure page that exposes writeText); a probe that throws means "no". */
	function asyncClipboardUsable() {
		try {
			const secure = typeof isSecureContext !== "undefined" && isSecureContext === true;
			return secure && typeof navigator !== "undefined" && typeof navigator.clipboard?.writeText === "function";
		} catch (e) { // NOSONAR javascript:S2486 -- a probe that throws falls back to the textarea route
			return false;
		}
	}

	/** The result line for a copy or download: the count (or "first N of M"), then a note for selected rows that were not available. */
	function copyResultText(plan, verb, kind) {
		let msg = plan.truncated
			? ANNOUNCE.copyTruncated(verb, plan.count, plan.total)
			: ANNOUNCE.copyDone(verb, plan.count, COPY_KIND_NAMES[kind] || kind);
		if (plan.missing > 0) {
			msg += ANNOUNCE.copyMissing(plan.missing);
		}
		return msg;
	}

	/** The line for a copy that has no rows: nothing to take, or selected rows whose data is no longer available. */
	function copyEmptyText(plan) {
		if (plan.missing === 1) {
			return ANNOUNCE.copyEmptyOne;
		}
		if (plan.missing > 1) {
			return ANNOUNCE.copyEmptyMany(plan.missing);
		}
		return ANNOUNCE.copyEmptyNone;
	}

	/** Tells the live region and the toast what happened. */
	function copyReport(ctx, message, isError) {
		announce(ctx.table, message);
		showExportToast(ctx, message, { error: isError === true });
	}

	/** Copies the rows as TSV or Markdown, or downloads them as CSV, and reports the outcome. */
	async function runCopy(ctx, kind) {
		const plan = copyBuild(ctx, kind);
		if (plan.count === 0) {
			copyReport(ctx, copyEmptyText(plan), false);
			return;
		}
		const text = copyEncode(kind, plan.labels, plan.cells);
		if (kind === "csv") {
			try {
				saveExportBlob(new Blob([text], { type: "text/csv;charset=utf-8" }), copyFilename(ctx.viewDef, new Date()));
			} catch (e) { // NOSONAR javascript:S2486 -- a failed download is reported to the user via copyReport
				copyReport(ctx, t("juneau.views.copy.downloadFailed", "Download failed."), true);
				return;
			}
			copyReport(ctx, copyResultText(plan, ANNOUNCE.verbDownloaded, kind), false);
			return;
		}
		let ok = false;
		try { ok = await copyToClipboard(text); } catch (e) { ok = false; } // NOSONAR javascript:S2486 -- a failed copy is reported to the user
		if (ok) {
			copyReport(ctx, copyResultText(plan, ANNOUNCE.verbCopied, kind), false);
		} else {
			copyReport(ctx, ANNOUNCE.copyFailed, true);
		}
	}

	/**
	 * The element a copy event came from: its target, or the focused element when the browser reports the page itself
	 * (a copy with nothing selected is dispatched at the body, whatever has the focus).
	 */
	function copyEventElement(ev) {
		const target = ev?.target?.nodeType === 1 ? ev.target : null;
		const page = target === document.body || target === document.documentElement;
		if (target && !page) {
			return target;
		}
		return document.activeElement && document.activeElement !== document.body ? document.activeElement : target;
	}

	/** Whether the copy event happened in this table (or its DataTables chrome); another table's or the page's copy is not ours. */
	function copyOwnsEvent(ctx, ev) {
		const el = copyEventElement(ev);
		if (!el || !ctx?.table) {
			return false;
		}
		const owner = owningViewTable(el);
		if (owner && owner !== ctx.table) {
			return false;
		}
		const wrapper = typeof ctx.table.closest === "function" ? ctx.table.closest(".dt-container, .dataTables_wrapper") : null;
		const container = wrapper || ctx.table;
		return typeof container.contains === "function" && container.contains(el);
	}

	/** Whether the focus or the page selection means the user is copying text, not rows. */
	function copyIsTextCopy(ev) {
		const el = copyEventElement(ev);
		if (el && typeof el.tagName === "string") {
			const tag = el.tagName.toLowerCase();
			if (tag === "input" || tag === "textarea" || tag === "select" || el.isContentEditable === true) {
				return true;
			}
			if (typeof el.closest === "function" && el.closest("dialog, [role='dialog'], [popover], [role='menu'], [role='listbox']")) {
				return true;
			}
		}
		const getter = document.getSelection ?? window.getSelection;
		const sel = typeof getter === "function" ? getter.call(document) : null;
		return sel?.isCollapsed === false;
	}

	/**
	 * Wires a table context for copy: `ctx.runCopy(kind)` and `ctx.copyButtonText(kind)` for the ribbon's buttons, and,
	 * when the view has a copy item, a Ctrl/Cmd+C listener that copies the selected rows as TSV (only while the focus
	 * is in this table, and never over a text selection, a form field, a menu or a dialog).  Runs before the ribbon is built.
	 */
	function installCopy(ctx, viewDef) {
		ctx.runCopy = function (kind) { return runCopy(ctx, kind); };
		ctx.copyButtonText = function (kind) { return copyButtonText(ctx, kind); };
		releaseCopy(ctx);
		if (!(viewDef.ribbon || []).some(function (a) { return a?.type === "export" && a.mode === "copy"; })) {
			return;
		}
		ctx._copyHandler = function (ev) {
			if (ev?.defaultPrevented || !ctx.selectionState || ctx.selectionState.selected.size === 0 || !ev?.clipboardData) {
				return;
			}
			if (!copyOwnsEvent(ctx, ev) || copyIsTextCopy(ev)) {
				return;
			}
			const plan = copyBuild(ctx, "tsv");
			if (plan.count === 0) {
				ev.preventDefault();
				copyReport(ctx, copyEmptyText(plan), false);
				return;
			}
			ev.clipboardData.setData("text/plain", copyEncode("tsv", plan.labels, plan.cells));
			ev.preventDefault();
			copyReport(ctx, copyResultText(plan, ANNOUNCE.verbCopied, "tsv"), false);
		};
		document.addEventListener("copy", ctx._copyHandler);
	}

	/** Removes the Ctrl/Cmd+C listener (table teardown). */
	function releaseCopy(ctx) {
		if (ctx._copyHandler) {
			document.removeEventListener("copy", ctx._copyHandler);
		}
		ctx._copyHandler = null;
	}

	/** Follows an accepted export job: toast with Cancel, progress text, then the Download link on success. */
	function followExportJob(ctx, ref) {
		const started = { jobId: ref?.jobId, streamUrl: ref?.streamUrl, cancelUrl: ref?.cancelUrl };
		const rows = Number(ref?.rowsExpected);
		const label = ANNOUNCE.exportStarted(rows);
		ctx.exportJobActive = true;
		let settled = false;
		announce(ctx.table, ANNOUNCE.exportStarted(Number.NaN));
		// A cancel that cannot be sent leaves the running toast in place with Cancel usable again; it never replaces a
		// result that arrived in the meantime.
		let runningToast = null;
		function cancelNotSent(message) {
			if (settled || !runningToast) {
				return;
			}
			if (runningToast.cancel) {
				runningToast.cancel.disabled = false;
			}
			if (runningToast.text) {
				runningToast.text.textContent = message;
			}
			announce(ctx.table, message);
		}
		runningToast = showExportToast(ctx, label, { cancel: function () {
			const csrf = resolveServerCsrf(ctx.table);
			const req = buildJobCancelRequest(started.cancelUrl, csrf ? csrf.token : null, csrf ? csrf.headerName : null);
			if (req.refuse) { cancelNotSent(t("juneau.views.export.cancelNotSent", "The cancel request was not sent; the export is still running.")); return; }
			fetch(req.url, { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" })
				.then(function (resp) { if (resp?.ok === false) cancelNotSent(t("juneau.views.export.cancelFailed", "The cancel request failed; the export is still running.")); },
					function () { cancelNotSent(t("juneau.views.export.cancelFailed", "The cancel request failed; the export is still running.")); });
		} });
		const action = { id: "export", onSuccess: "none" };
		startJobStream(started, action, ctx.table, null, ctx, {
			paint: "none",
			signal: ctx.exportAbort ? ctx.exportAbort.signal : undefined,
			hooks: {
				onProgress: function (data) {
					if (!settled && ctx._exportToast?.text) {
						ctx._exportToast.text.textContent = t("juneau.views.export.progress", "Exporting {progress}", {progress: String(data)});
					}
				},
				onResult: function (result) {
					settled = true;
					const outcome = normalizeOutcome(result);
					if (outcome === "success") {
						const row = result?.row || {};
						const url = row.downloadUrl;
						if (!isTrustedJobUrl(url)) { failExport(ctx, t("juneau.views.export.badDownloadUrl", "unexpected download address")); return; }
						const n = Number(row.rows);
						showExportToast(ctx, ANNOUNCE.exportReady(n), { download: url });
						announce(ctx.table, ANNOUNCE.exportReadyLink);
					} else if (outcome === "cancelled" || outcome === "cancelled-after-effect") {
						showExportToast(ctx, t("juneau.views.export.cancelled", "Export cancelled"), {});
						announce(ctx.table, t("juneau.views.export.cancelled", "Export cancelled"));
					} else {
						failExport(ctx, result?.message ? String(result.message) : t("juneau.views.export.unfinished", "the export did not finish"));
					}
				},
				onEnd: function (x) {
					if (!settled && x?.state === "error" && x?.error?.reason !== "aborted") {
						failExport(ctx, t("juneau.views.export.streamEnded", "the progress stream ended early"));
					}
					ctx.exportJobActive = false;
					ctx.exportBusy = false;
					setExportBusy(ctx, false);
				}
			}
		});
	}

	/** Starts a server export of the table's current filtered, sorted view in the given format. */
	function runServerExport(ctx, viewDef, format) {
		if (ctx.exportBusy) {
			return;
		}
		if (ctx.exportUrlOk === false) {
			return;
		}
		const keys = exportColumnKeys(ctx);
		if (!keys.length) { failExport(ctx, t("juneau.views.export.noColumns", "no columns to export")); return; }
		const req = buildExportRequest(ctx, viewDef, format, keys);
		ctx.exportBusy = true;
		setExportBusy(ctx, true);
		announce(ctx.table, t("juneau.views.export.exporting", "Exporting"));
		fetch(req.url, { method: "POST", headers: req.headers, body: req.body, credentials: "same-origin" }).then(function (res) {
			if (res.status === 202) {
				return res.json().then(function (ref) { followExportJob(ctx, ref); }); // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
			}
			if (!res.ok) {
				return res.text().then(function (t) { throw new Error(exportErrorText(res.status, t)); });
			}
			const cd = res.headers?.get ? res.headers.get("Content-Disposition") : null;
			if (!cd) {
				throw new Error(t("juneau.views.export.unexpectedResponse", "unexpected response"));
			}
			return res.blob().then(function (blob) {
				saveExportBlob(blob, exportFilenameFrom(cd, viewDef, format));
				announce(ctx.table, ANNOUNCE.exportReady(Number.NaN));
			});
		}).catch(function (err) {
			failExport(ctx, err?.message ? err.message : t("juneau.views.export.unknownError", "unknown error"));
		}).then(function () {
			if (!ctx.exportJobActive) { ctx.exportBusy = false; setExportBusy(ctx, false); }
		}).catch(function (err) {
			failExport(ctx, err?.message ? err.message : t("juneau.views.export.unknownError", "unknown error"));   // the busy reset itself threw: still end loud
		});
	}

	/**
	 * Requests cancellation of a running job (fail-closed token-checked POST to the job's cancelUrl).  The SERVER is
	 * authoritative - the terminal cancelled / cancelled-after-effect outcome still arrives over the SSE `result`
	 * event, so this only asks; a blank token or an untrusted or missing cancelUrl renders a visible refusal and sends
	 * nothing.  Resolves true once the request was sent and accepted, false when it was refused or failed.
	 *
	 * <p>`hostOrTr` is a job host, or - the older three-argument form - a row element, which is wrapped.
	 */
	function cancelJob(started, table, hostOrTr, _action, quiet) {
		const host = typeof hostOrTr?.container === "function" ? hostOrTr : jobHostFor(hostOrTr, null);
		const cancelAction = { id: "cancel", label: t("juneau.views.cancel", "Cancel") };
		const req = buildJobCancelRequest(started?.cancelUrl, resolveCsrfToken(table), resolveCsrfHeaderName(table));
		if (req.refuse) {
			if (! quiet) {
				host.refusal(cancelAction, req.reason === "missing-token" || req.reason === "untrusted-cancel-url" ? req.reason : "request-failed");
			}
			return Promise.resolve(false);
		}
		return fetch(req.url, { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" })
			.then(function (resp) {
				if (resp?.ok === false) { if (! quiet) { host.refusal(cancelAction, "request-failed"); } return false; }
				return true;
			}, function () { if (! quiet) { host.refusal(cancelAction, "request-failed"); } return false; });
	}

	/**
	 * The single place a row-job registry entry's cancel is sent.  Resolves false with no I/O when `entry` is no longer
	 * the registered one or is not running.  Concurrent callers share one in-flight request (`entry.cancelling`); an
	 * accepted cancel is not cached (a 2xx can be a redirected login page, and the server answers a repeat idempotently).
	 * Sends to the start-time `entry.cancelUrl` snapshot, never the shared ref, and paints a failure only for a
	 * `paint: "row"` job.  `csrfEl` is the element carrying the request token; `host` is the job host to paint into.
	 */
	function cancelRowJob(entry, csrfEl, host, action) {
		if (! entry || ROW_JOBS.get(entry.key) !== entry || entry.state !== "running") {
			return Promise.resolve(false);
		}
		if (entry.cancelling) {
			return entry.cancelling;
		}
		function clear() { entry.cancelling = null; }
		const sending = cancelJob({ cancelUrl: entry.cancelUrl }, csrfEl, host, action, entry.paint === "none");
		entry.cancelling = sending;
		sending.then(clear, clear);
		return sending;
	}

	/**
	 * Resolves a dialog form-source URL for the confirmation GET: substitutes `{property}` tokens via
	 * {@link #substituteRowActionEndpoint}, then applies the same three malformed-URL guards the write path
	 * uses (blank token value, residual `{...}`, `..` path segment).  Returns either `{refuse:true, reason}` or
	 * `{url}`.  A token-less form is returned byte-identical.  Blank/absent `form` is the caller's confirm-only
	 * local path, not this helper's job.
	 */
	function resolveRowActionFormUrl(form, rowData) {
		if (hasBlankSubstitution(form, rowData)) {
			return { refuse: true, reason: "empty-substitution" };
		}
		const url = substituteRowActionEndpoint(form, rowData);
		if (hasResidualToken(url)) {
			return { refuse: true, reason: "unresolved-endpoint" };
		}
		if (hasDotDotSegment(url)) {
			return { refuse: true, reason: "unsafe-endpoint" };
		}
		return { url };
	}

	/**
	 * Opens a `present=dialog` action's modal overlay (declarative-modal path).  When the action declares a form-source URL, the
	 * modal-open confirmation is a READ-ONLY GET that returns the typed ModalDef JSON (confirmation fields + the
	 * server-minted idempotency key) - it never mutates; its typed fields are painted with `textContent`
	 * (never `innerHTML`, never raw markup).  With no form URL the dialog is a confirm-only prompt
	 * from the declared `confirm` text.  The mutation is the SEPARATE non-safe submit the confirm button issues.
	 *
	 * <p>Also the entry point for a ROW-LESS, ribbon-hosted dialog (`tr == null`): every refusal and
	 * outcome this function renders - on the open path as well as the submit path - is routed through
	 * renderActionRefusalFor / renderActionOutcomeFor, which put it in the row's actions cell when there is a row
	 * and in the ribbon-anchored host when there is not.  A ribbon click otherwise died here, on an open FAILURE,
	 * before the submit path was ever reached.
	 */
	/**
	 * Fills a single-row `confirm` prompt's `{field}` tokens from the row (plain text, unlike the URL-escaped endpoint
	 * substitution).  A token whose row value is absent or blank refuses, as it does for `endpoint`.
	 */
	function resolveConfirmText(text, rowData) {
		if (typeof text !== "string" || !ROW_ACTION_TOKEN_RE.test(text)) {
			return { text: text };
		}
		if (hasBlankSubstitution(text, rowData)) {
			return { refuse: true, reason: "empty-substitution" };
		}
		return { text: text.replaceAll(new RegExp(ROW_ACTION_TOKEN_RE, "g"), function (m, key) { return String(rowData[key]); }) }; // NOSONAR javascript:S5852 -- ROW_ACTION_TOKEN_RE is linear ([^}] cannot match the closing brace)
	}

	/**
	 * The confirm-only (no form URL) dialog.  The prompt is the action's `confirm` text with its `{field}` tokens
	 * filled, else its name.  An action naming a `confirmRenderer` goes through the confirm pipeline and submits only
	 * on a true answer; every other action keeps the built-in dialog, carrying `confirmLabel` and `tone`.
	 */
	function openConfirmOnlyDialog(action, table, tr, ctx, extra) {
		const rowData = rowDataForTr(ctx, tr);
		const resolved = resolveConfirmText(action.confirm, rowData);
		if (resolved.refuse) {
			renderActionRefusalFor(tr, action, resolved.reason, ctx);
			return;
		}
		const modal = { title: resolved.text || actionDisplayName(action) };
		if (isBlankToken(action.confirmRenderer)) {
			showActionDialog(modal, action, table, tr, ctx, extra);
			return;
		}
		// The row, its label field and its id field reach the renderer the same way the bulk path passes them, so a
		// per-row typed confirm can name the row it guards.  A ribbon-hosted dialog has no row: rows is empty.
		const release = holdRun(ctx);   // a renderer-driven prompt has no dialog on this ctx, so the run is held open here
		confirmPipeline({
			title: modal.title,
			confirmLabel: action.confirmLabel || action.label || t("juneau.views.confirm", "Confirm"),
			tone: action.tone,
			rows: rowData ? [rowData] : [],
			labelField: ctx?.selectionState?.labelField ?? (table?.getAttribute?.(SELECT_LABEL_FIELD_ATTR) || null),
			rowIdField: ctx?.selectionState?.rowIdField ?? table?.getAttribute?.(ROW_ID_FIELD_ATTR),
			action: action
		}).then(function (ok) {
			if (ok) {
				submitActionDialog(modal, action, table, tr, ctx, null, extra);
			}
		}).catch(function () { /* already logged by the pipeline; the action does not run */ }) // NOSONAR javascript:S2486 -- the unregistered-renderer rejection is logged where it is raised
			.then(release, release);
	}

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function openActionDialog(action, table, tr, ctx) {
		// v1 depth cap (counts dialog-kind layers): a third dialog is a visible refusal inside the current top dialog.
		if (dialogDepthExceeded(ctx)) { renderDialogDepthRefusal(ctx); return; }
		if (isBlankToken(action.form)) {
			// Confirm-only LOCAL path (no form-source URL): unversioned, and never fail-loud on a missing version.
			// The name read is widened (label, then title, then id) so a ribbon-hosted action - which carries
			// `title` and no `label` - prompts with its own name rather than its raw id.
			openConfirmOnlyDialog(action, table, tr, ctx);
			return;
		}
		const rowData = rowDataForTr(ctx, tr);
		const resolved = resolveRowActionFormUrl(action.form, rowData);
		if (resolved.refuse) {
			renderActionRefusalFor(tr, action, resolved.reason, ctx);
			return;
		}
		const release = holdRun(ctx);   // the run stays open while the form is being fetched
		fetch(resolved.url, { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" } })
			.then(function (resp) {
				if (! resp?.ok) {
					// A non-2xx on the read-only confirmation fetch is itself a visible transport refusal - the
					// modal never opens optimistically on a boundary rejection.
					const boundaryReason = (typeof resp?.headers?.get === "function")
						? resp.headers.get("X-Request-Boundary") : null;
					return readBodyText(resp).then(function (text) {
						const t = transportRefusal(resp?.status ?? 0, boundaryReason, parseJsonSafe(text));
						renderActionOutcomeFor(tr, { outcome: "refusal", transport: true, refusalCode: t.code, message: t.message }, ctx);
					});
				}
				return readBodyText(resp).then(function (text) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
					const payload = parseJsonSafe(text);
					if (! payload) {
						// A form-source GET that did not parse: do NOT optimistically open a title-only dialog once forms
						// exist.  Treat as a form-bearing-expected failure -> visible refusal.
						renderActionRefusalFor(tr, action, "request-failed", ctx);
						return;
					}
					if (payload.form) {
						// Form present -> fail-loud handshake: BOTH the modal top-level and nested form contractVersion
						// must equal the ONE baked-in literal, or a visible refusal and the dialog does not open (h5).
						if (payload.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION
							|| payload.form.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION) {
							renderActionOutcomeFor(tr, { outcome: "refusal",
								message: t("juneau.views.dialogForm.contractMismatch", "dialog-form contract mismatch (modal='{modal}', form='{form}', runtime='{runtime}')",
									{modal: String(payload.contractVersion), form: String(payload.form.contractVersion), runtime: String(JUNEAU_DIALOG_FORM_CONTRACT_VERSION)}) }, ctx);
							return;
						}
					}
					// Confirm-only fetched envelope (no form): may be unversioned; do NOT test contractVersion.
					showActionDialog(payload, action, table, tr, ctx);
				});
			})
			.catch(function () { renderActionRefusalFor(tr, action, "request-failed", ctx); })
			.then(release, release);
	}

	// THIRD bar-slot host: a dialog's ModalDef.barSlot (client-painted; attribute names are shared with the console shell).
	// Unlike the row-detail host, this one travels the wire as JSON - the modal itself IS the fetched payload, with
	// no server-rendered pass to ride into - so the dialog caller paints the region + its id-less dynamic-count
	// sidecar from that JSON in the same shape the row-detail host uses, rather than relocating server-painted markup.  Identity minting,
	// enhance-on-insert, and collapse teardown are NOT reimplemented here: this caller reuses
	// mintDetailBarSlotIdentity / enhanceChromeInPanel / teardownDetailBarSlot verbatim (see showActionDialog below),
	// exactly as spec'd - the shared strip builder never learns ANY bar-slot host exists.
	const DIALOG_BAR_SLOT_CLASS = "juneau-view-dialog-bar-slot";
	const DIALOG_BAR_ANCHOR = "dialog-title";
	const BAR_SLOT_ANCHOR_ATTR = "data-juneau-bar-slot-anchor";
	const BAR_WIDGET_MARKER = "data-juneau-bar-widget";
	const JUNEAU_BAR_SLOT_CONTRACT_VERSION = "1";
	const BAR_BADGE_NS = "bar";
	const BAR_BADGE_ATTR = "data-juneau-badge";
	const BAR_BADGE_TONE_ATTR = "data-juneau-badge-tone";
	const BAR_BADGE_MAX_ATTR = "data-juneau-badge-max";

	/** Clamps a fresh count above `max` to "<max>+", as the console shell's count clamp does.  Pure. */
	function clampDialogBarCount(count, max) {
		if (typeof count !== "number") return "";
		if (typeof max === "number" && count > max) return max + "+";
		return String(count);
	}

	/** True for a BarText-shaped widget: duck-typed on `text` presence, since a BarBadge JSON never carries one. */
	function isDialogBarTextWidget(w) {
		return !! w && typeof w.text === "string";
	}

	/** Paints one BarBadge's count/tone overlay from JSON, matching the row-detail host's badge markup. */
	function buildDialogBarBadgeEl(id, badge) {
		const span = document.createElement("span");
		span.className = "jc-badge";
		span.setAttribute(BAR_BADGE_ATTR, BAR_BADGE_NS + ":" + id);
		// Badge.tone serializes as the enum name (e.g. "WARNING"), so lower-case it to the wire token before the palette check.
		const tone = badge.tone == null ? "" : String(badge.tone).toLowerCase();
		const tones = NS._render?.pillTones;
		if (Array.isArray(tones) && tones.includes(tone)) span.setAttribute(BAR_BADGE_TONE_ATTR, tone);
		if (badge.dot) {
			span.className = "jc-badge jc-badge-dot";
		} else if (typeof badge.count === "number") {
			const max = typeof badge.max === "number" ? badge.max : null;
			if (max != null) span.setAttribute(BAR_BADGE_MAX_ATTR, String(max));
			span.textContent = clampDialogBarCount(badge.count, max);
		}
		if (typeof badge.label === "string" && badge.label !== "") span.setAttribute("aria-label", badge.label);
		return span;
	}

	/** Paints one BarWidget (BarText or BarBadge) from JSON, matching the row-detail host's widget markup. */
	function buildDialogBarWidgetEl(w) {
		if (! w || typeof w.id !== "string" || w.id === "") return null;
		const span = document.createElement("span");
		span.setAttribute(BAR_WIDGET_MARKER, w.id);
		if (isDialogBarTextWidget(w)) {
			span.className = "jc-bar-text";
			span.textContent = w.text;
			return span;
		}
		span.className = "jc-bar-badge";
		if (typeof w.label === "string" && w.label !== "") {
			const label = document.createElement("span");
			label.className = "jc-bar-label";
			label.textContent = w.label;
			span.appendChild(label);
		}
		if (w.badge) span.appendChild(buildDialogBarBadgeEl(w.id, w.badge));
		return span;
	}

	/**
	 * Builds a dialog's bar-slot region + id-less sidecar from the JSON `bar` (a {@code ModalDef.barSlot}), in
	 * the same region + id-less dynamic-count sidecar shape as the row-detail host - {@code createElement}/{@code textContent} only, NEVER
	 * {@code innerHTML} (this is fetched, attacker-influenceable data, the same reasoning
	 * {@code buildDialogOverlay} states for the confirmation fields below).  Returns <jk>null</jk> for a
	 * missing/malformed/empty bar - a peripheral, additive feature failing closed must never block the confirm/cancel
	 * dialog itself from opening.
	 */
	function buildDialogBarSlotRegion(bar) {
		if (! bar || typeof bar.id !== "string" || bar.id === "") return null;
		if (bar.contractVersion !== JUNEAU_BAR_SLOT_CONTRACT_VERSION) return null;
		if (! Array.isArray(bar.widgets) || ! bar.widgets.length) return null;
		const region = document.createElement("div");
		region.className = "jc-bar-slot " + DIALOG_BAR_SLOT_CLASS;
		region.setAttribute(DETAIL_BAR_MARKER, bar.id);
		region.setAttribute(BAR_SLOT_ANCHOR_ATTR, DIALOG_BAR_ANCHOR);
		const badges = {};
		let any = false;
		bar.widgets.forEach(function (w) {
			const el = buildDialogBarWidgetEl(w);
			if (! el) return;
			region.appendChild(el);
			any = true;
			if (! isDialogBarTextWidget(w) && w.badge && typeof w.badge.count === "number")
				badges[BAR_BADGE_NS + ":" + w.id] = w.badge.count;
		});
		if (! any) return null;
		const sidecar = document.createElement("script");
		sidecar.setAttribute("type", "application/json");
		sidecar.setAttribute(DETAIL_BAR_META, bar.id);
		sidecar.textContent = JSON.stringify({ contractVersion: bar.contractVersion, badges: badges });
		return { region: region, sidecar: sidecar };
	}

	/**
	 * Inserts a dialog's bar slot as the immediate next sibling of `anchorEl` (the header row, historically the
	 * title - {@code ANCHOR_DIALOG_TITLE} placement - the dialog OWNS this call site, exactly as the row-detail
	 * caller owns its own ribbon-trailing relocation; the shared strip builder never learns a dialog bar slot
	 * exists), appends its sidecar, and mints its clone-time identity via the SAME
	 * {@code mintDetailBarSlotIdentity} the row-detail host uses - reused verbatim rather than reimplemented.
	 * Two stacked dialogs need the same per-instance identity a cloned detail row does, and `dialogSeq` already
	 * namespaces other per-dialog state (the form field ids), so it namespaces this too.
	 *
	 * @return true when a region was painted, inserted, and minted.
	 */
	function insertDialogBarSlot(dialog, titleEl, bar, seq) {
		const built = buildDialogBarSlotRegion(bar);
		if (! built) return false;
		dialog.insertBefore(built.region, titleEl.nextSibling);
		dialog.appendChild(built.sidecar);
		mintDetailBarSlotIdentity(dialog, "dialog", seq);
		return true;
	}

	/**
	 * Builds a `present=dialog` overlay DOM node (a backdrop + a `role=dialog` box) from a ModalDef, painting the
	 * title and each typed confirmation field with `textContent` ONLY - never `innerHTML`, never raw markup, never a
	 * live-data HTML blob: live/remote data is attacker-influenceable and this origin holds the CSRF
	 * token, so a typed/escaped path is the only safe one here.  The optional header figure is the one exception:
	 * icon-registry sprite markup via {@code buildDialogHeaderFigure} (same as toolbarButton).  Returns the pieces
	 * so the caller can wire buttons.
	 */
	function buildDialogOverlay(modal, action, table, tr, ctx, seq) {
		const backdrop = document.createElement("div");
		backdrop.className = "juneau-view-dialog-backdrop";
		backdrop.dataset.testid = "dialog-backdrop";

		const dialog = document.createElement("div");
		dialog.className = "juneau-view-dialog";
		dialog.setAttribute("role", "dialog");
		dialog.setAttribute("aria-modal", "true");
		dialog.dataset.nav = dialogNavStyle(modal);

		const header = document.createElement("div");
		header.className = "juneau-view-dialog-header";
		const figure = buildDialogHeaderFigure(action, modal);
		if (figure) header.appendChild(figure);
		const title = document.createElement("h2");
		title.className = "juneau-view-dialog-title";
		title.textContent = (modal?.title) || (action?.confirm || action?.label || action?.id) || t("juneau.views.confirm", "Confirm");
		header.appendChild(title);
		const dismissBtn = document.createElement("button");
		dismissBtn.type = "button";
		dismissBtn.className = "juneau-view-dialog-dismiss";
		dismissBtn.setAttribute("aria-label", t("juneau.views.close", "Close"));
		dismissBtn.dataset.testid = "dialog-dismiss";
		dismissBtn.textContent = "\u00D7";
		header.appendChild(dismissBtn);
		dialog.appendChild(header);

		insertDialogBarSlot(dialog, header, modal?.barSlot, seq);

		if (modal?.fields?.length) {
			const dl = document.createElement("dl");
			dl.className = "juneau-view-dialog-fields";
			dl.dataset.testid = "dialog-fields";
			modal.fields.forEach(function (f) {
				const dt = document.createElement("dt");
				dt.textContent = (f?.label != null) ? String(f.label) : "";
				const dd = document.createElement("dd");
				// The ONE line that changed here: the value now goes through the shared kind-aware painter, so a
				// `code` field is monospaced and copyable in the confirmation dialog and in the receipt alike.
				buildModalFieldValueNode(dd, f);
				dl.appendChild(dt);
				dl.appendChild(dd);
			});
			dialog.appendChild(dl);
		}

		// The dialog-scoped child-action catalog rides the form paint as a trailing optional parameter, so a
		// `type=action` input inside this dialog's form can resolve a STACKED step that is not a row action.
		const childCatalog = modal?.childActions ?? null;
		appendDialogForm(dialog, modal?.form, table, tr, ctx, seq, childCatalog);
		// A client-built body (a caller-owned DOM node, never markup) sits where a form would.
		if (modal?.body) dialog.appendChild(modal.body);

		const actions = document.createElement("div");
		actions.className = "juneau-view-dialog-actions";
		// Caller-built lead buttons sit before Cancel; the first one pushes the rest to the end.
		if (Array.isArray(modal?.leadActions)) {
			modal.leadActions.forEach(function (n) { if (n) actions.appendChild(n); });
		}
		const cancelBtn = document.createElement("button");
		cancelBtn.type = "button";
		cancelBtn.className = "juneau-view-dialog-cancel";
		cancelBtn.textContent = t("juneau.views.cancel", "Cancel");
		const confirmBtn = document.createElement("button");
		confirmBtn.type = "button";
		confirmBtn.className = "juneau-view-dialog-confirm";
		confirmBtn.textContent = modal?.confirmLabel || action?.confirmLabel || action?.label || t("juneau.views.confirm", "Confirm");
		if ((modal?.tone || action?.tone) === "danger") {
			confirmBtn.classList.add("juneau-view-dialog-confirm-danger");
			dialog.classList.add("juneau-view-dialog-danger");
		}
		actions.appendChild(cancelBtn);
		actions.appendChild(confirmBtn);
		dialog.appendChild(actions);

		backdrop.appendChild(dialog);
		return { backdrop: backdrop, dialog: dialog, confirmBtn: confirmBtn, cancelBtn: cancelBtn,
			dismissBtn: dismissBtn };
	}

	/**
	 * The dialog's inner-navigation style, stamped as `data-nav` on `.juneau-view-dialog`: "wizard" when the modal
	 * declares steps (steps are the switch; there is no nav value for it), else "folder" for `nav:"folder"`, else
	 * "pill".  An unknown nav value falls back to "pill" silently, so a typo in a fixture logs nothing.
	 */
	function dialogNavStyle(modal) {
		if (dialogSteps(modal).length) return "wizard";
		return modal?.nav === "folder" ? "folder" : "pill";
	}

	/** The modal's usable wizard steps (an entry without an id is dropped). */
	function dialogSteps(modal) {
		return Array.isArray(modal?.steps) ? modal.steps.filter(function (st) { return st?.id != null; }) : [];
	}

	/** Icon name for the optional circular leading glyph on a dialog header; null when none should paint. */
	function dialogHeaderIconName(action) {
		if (action?.icon != null && String(action.icon) !== "") return String(action.icon);
		if (action?.symbol != null && String(action.symbol) !== "") return String(action.symbol);
		if (action?.type === "dialog") return "new";
		return null;
	}

	/**
	 * Optional leading figure on the dialog header.  Markup is ALWAYS from the icon registry (same trusted
	 * innerHTML path as toolbarButton) - never live/remote data.  {@code modal.titleIcon} names the icon when the
	 * dialog has no action.
	 */
	function buildDialogHeaderFigure(action, modal) {
		const titleIcon = (action == null && modal?.titleIcon != null && String(modal.titleIcon) !== "") ? String(modal.titleIcon) : null;
		const name = titleIcon != null ? titleIcon : dialogHeaderIconName(action);
		if (! name) return null;
		const markup = window.JuneauViews?.icons?.resolveIcon ? window.JuneauViews.icons.resolveIcon(name) : null;
		if (! markup) return null;
		const b = document.createElement("span");
		b.className = "juneau-view-dialog-figure" + (titleIcon != null ? " juneau-view-dialog-title-icon" : "");
		b.setAttribute("aria-hidden", "true");
		b.innerHTML = markup;
		return b;
	}

	/**
	 * Whether `type` is a legal FormDef.Input token the client paints (the 9-type allowlist: text, textarea, password,
	 * checkbox, toggle, select, date, lookup, action).  Anything else is skipped so a hostile type token cannot become an element.
	 */
	function isTypedFormInputType(type) {
		return type === "text" || type === "textarea" || type === "password" || type === "checkbox"
			|| type === "toggle" || type === "select" || type === "date" || type === "lookup" || type === "action";
	}

	/** Whether a checkbox/toggle prefill token means "checked": "true" (case-insensitive) or "on" (decision 9). */
	function isCheckedToken(v) {
		if (v == null) return false;
		const s = String(v).trim().toLowerCase();
		return s === "true" || s === "on";
	}

	/**
	 * Paints ONE typed FormDef.Input control into `row` via createElement (never innerHTML).  Dispatches on the frozen
	 * 9-type allowlist - text/textarea (native inputs), password (masked, never pre-filled), checkbox, toggle (checkbox + role=switch), select (native
	 * &lt;select&gt; with &lt;option&gt; text via textContent), date (native date input, yyyy-mm-dd), lookup (an ARIA combobox over a search endpoint, see buildLookupFormControl), action (a &lt;button type=button&gt; that opens a nested
	 * dialog for the named RowAction).  Prefills use `.value` / `.checked`.  Unknown types are skipped (returns null).
	 * A `type=action` whose id is absent from the enclosing view's `rowActions` catalog is painted DISABLED (a visible,
	 * fail-closed refusal at paint time; never a throw).
	 */
	function buildSelectFormControl(f) {
		const control = document.createElement("select");
		for (const o of (f.options || [])) {
			if (o?.value == null) continue;
			const opt = document.createElement("option");
			opt.value = String(o.value);
			opt.textContent = o.label != null ? String(o.label) : String(o.value);
			control.appendChild(opt);
		}
		return control;
	}

	// A masked, write-only input: never pre-filled from the form data (not even on edit or re-open), and the browser
	// is told not to autofill a saved credential into it.
	function buildPasswordFormControl() {
		const control = document.createElement("input");
		control.type = "password";
		control.setAttribute("autocomplete", "new-password");
		return control;
	}

	function buildCheckboxFormControl(type, f) {
		const control = document.createElement("input");
		control.type = "checkbox";
		if (type === "toggle") {
			control.setAttribute("role", "switch");
			control.className = "juneau-view-toggle";
		}
		const on = isCheckedToken(f.value);
		control.checked = on;
		control.setAttribute("aria-checked", on ? "true" : "false");
		control.addEventListener("change", function () {
			control.setAttribute("aria-checked", control.checked ? "true" : "false");
		});
		return control;
	}

	// A `type=action` button: its name/id wiring is entirely its own (no shared tail post-processing), and
	// a missing/non-dialog action id paints DISABLED rather than throwing.  A resolvable action
	// gated-and-failing for this row paints disabled too, with both enabledWhen reason channels.
	function buildActionFormControl(f, table, tr, ctx, row, childCatalog) {
		const control = document.createElement("button");
		control.type = "button";
		control.className = "juneau-view-dialog-form-action";
		control.textContent = f.label != null ? String(f.label) : String(f.name);
		control.name = String(f.name);
		control.dataset.juneauFormField = String(f.name);
		row.appendChild(control);   // attach BEFORE gating: attachRowActionDescNode needs control.parentNode to insert the reason sibling
		const actionId = f.actionId;
		// Resolution order, and the order is the whole security property.  (1) Today's row-action check runs FIRST
		// and unchanged, enabledWhen included, so a served payload can never shadow - and thereby bypass the gating
		// of - a declared row action.  (2) A collision with a NON-dialog row action is a fail-closed miss and the
		// child catalog is NOT consulted, because rescuing it there would be the same shadowing hole through a
		// narrower door (a payload shadowing, say, a gated direct-submit Delete).  (3) Only an id that resolves to
		// nothing today reaches the dialog-scoped catalog - which is exactly the case that fails closed with no
		// signal to its author today.  (4) A miss in both stays today's fail-closed disabled+marked paint.
		if (dialogActionIsOpenable(ctx, actionId)) {
			const target = findRowActionById(ctx?.viewDef, actionId);
			const rowData = rowDataForTr(ctx, tr);
			const failing = firstFailingRowActionRule(target, rowData);
			if (!isRowActionVisible(target, rowData)) control.hidden = true;   // visibleWhen: irrelevant for this row
			else if (failing) disableRowActionControl(control, failing.reason);
		} else if (rowActionIdExists(ctx, actionId) || ! childActionById(childCatalog, actionId)) {
			control.disabled = true;
			control.setAttribute("aria-disabled", "true");
			control.dataset.juneauActionMissing = "1";
		}
		control.addEventListener("click", function () { openFormActionDialog(actionId, table, tr, ctx, childCatalog); });
		return control;
	}

	// A native date input: the browser shows its own format hint; the value in and out is yyyy-mm-dd.
	function buildDateFormControl() {
		const control = document.createElement("input");
		control.type = "date";
		return control;
	}

	/** The debounce, in ms, between the last keystroke in a lookup field and its search request. */
	const LOOKUP_DEBOUNCE_MS = 200;
	/** The number of matches a lookup field asks for (and paints at most). */
	const LOOKUP_LIMIT = 20;

	/** Builds a lookup search URL (`q`, `limit`) from a FormDef `lookupUrl`, or null when that URL is not a safe same-origin path. */
	function buildLookupSearchUrl(lookupUrl, q) {
		if (! isSafeDetailUrl(lookupUrl)) return null;
		const base = String(lookupUrl);
		return base + (base.includes("?") ? "&" : "?") + "q=" + encodeURIComponent(q) + "&limit=" + LOOKUP_LIMIT;
	}

	/** Creates an element with a class name and optional attributes (a lookup-local shorthand). */
	function lookupEl(tag, className, attrs) {
		const e = document.createElement(tag);
		if (className) e.className = className;
		for (const k of Object.keys(attrs || {})) e.setAttribute(k, attrs[k]);
		return e;
	}

	/** Sets one DOM property on a lookup-control element. */
	function lookupSet(el, prop, value) {
		el[prop] = value;
	}

	/**
	 * Paints ONE `type=lookup` FormDef.Input: an ARIA combobox (a text input driving a listbox of matches fetched from
	 * `f.lookupUrl`) plus a hidden input carrying the submitted value.  Everything is createElement/textContent; a hit's
	 * label and detail are never markup.  Returns the HIDDEN input - the control the submit collection, the required
	 * check and the error sibling all key off - and links the visible text input to it as `_juneauProxy` so validation
	 * state and focus land on the element the user can actually see.
	 *
	 * <p>Editing the visible text after a pick clears the hidden value, so a half-typed name can never submit a stale id.
	 * A newer search supersedes an older one (an AbortController when available, and always a sequence check, so a late
	 * stale response is ignored).
	 */
	function buildLookupFormControl(f, row, id) { // NOSONAR javascript:S3776 - one cohesive combobox state machine; splitting it would scatter the shared state
		const wrap = lookupEl("div", "juneau-view-lookup");
		const lkInput = lookupEl("input", "juneau-view-lookup-input", {
			"type": "text", "role": "combobox", "autocomplete": "off", "aria-autocomplete": "list",
			"aria-expanded": "false", "aria-controls": id + "-listbox", "aria-haspopup": "listbox"
		});
		lkInput.id = id;
		lookupSet(lkInput, "placeholder", t("juneau.views.lookup.placeholder", "Type to search…"));
		const lkHidden = lookupEl("input", "juneau-view-lookup-value", { "type": "hidden" });
		lkHidden.id = id + "-value";
		const lkList = lookupEl("ul", "juneau-view-lookup-list", { "role": "listbox" });
		lkList.id = id + "-listbox";
		lkList.hidden = true;
		const lkStatus = lookupEl("div", "juneau-view-lookup-status", { "role": "status", "aria-live": "polite" });
		lkStatus.hidden = true;
		const lkClear = lookupEl("button", "juneau-view-lookup-clear", { "type": "button" });
		lookupSet(lkClear, "textContent", "\u00d7");
		lkClear.setAttribute("aria-label", t("juneau.views.lookup.clear", "Clear selection"));
		lkClear.hidden = true;

		if (f.value != null && String(f.value) !== "") {
			lkHidden.value = String(f.value);
			lkInput.value = f.valueLabel != null ? String(f.valueLabel) : String(f.value);
			lkClear.hidden = false;
		}

		let hits = [];
		let active = -1;
		let seq = 0;
		let timer = null;
		let controller = null;

		function setHidden(v) {
			if (lkHidden.value === v) return;
			lkHidden.value = v;
			lkClear.hidden = v === "";
			lkHidden.dispatchEvent(typeof Event === "function" ? new Event("change") : { type: "change" });   // the plain object is the DOM-less test shim
		}
		function showStatus(msg) { lookupSet(lkStatus, "textContent", msg); lkStatus.hidden = msg === ""; }
		function setActive(i) {
			active = i;
			const lkOpts = lkList.childNodes;
			for (let n = 0; n < lkOpts.length; n++) lkOpts[n].setAttribute("aria-selected", n === i ? "true" : "false");
			if (i >= 0 && lkOpts[i]) lkInput.setAttribute("aria-activedescendant", lkOpts[i].id);
			else lkInput.removeAttribute("aria-activedescendant");
		}
		function close() {
			lkList.hidden = true;
			lkInput.setAttribute("aria-expanded", "false");
			setActive(-1);
		}
		function open() {
			if (! hits.length) return;
			lkList.hidden = false;
			lkInput.setAttribute("aria-expanded", "true");
		}
		function cancelPending() {
			if (timer != null) { clearTimeout(timer); timer = null; }
			seq++;
			if (controller) { try { controller.abort(); } catch (e) { /* already settled */ } controller = null; } // NOSONAR javascript:S2486 -- abort of a settled request is a no-op
		}
		function pick(i) {
			const h = hits[i];
			if (! h) return;
			cancelPending();
			setHidden(String(h.value));
			lkInput.value = String(h.label);
			hits = [];
			lkList.replaceChildren();
			showStatus("");
			close();
		}
		function paintHits() {
			lkList.replaceChildren();
			hits.forEach(function (h, i) {
				const li = lookupEl("li", "juneau-view-lookup-option", { "role": "option", "aria-selected": "false" });
				li.id = id + "-opt-" + i;
				const lkLabel = lookupEl("span", "juneau-view-lookup-label");
				lookupSet(lkLabel, "textContent", String(h.label));
				li.appendChild(lkLabel);
				if (h.detail != null && String(h.detail) !== "") {
					const lkDetail = lookupEl("span", "juneau-view-lookup-detail");
					lookupSet(lkDetail, "textContent", String(h.detail));
					li.appendChild(lkDetail);
				}
				// mousedown (not click) is where focus would leave the input; keep it so blur does not close the list first.
				li.addEventListener("mousedown", function (e) { if (e?.preventDefault) e.preventDefault(); });
				li.addEventListener("click", function () { pick(i); });
				lkList.appendChild(li);
			});
		}
		function search(q) {
			const url = buildLookupSearchUrl(f.lookupUrl, q);
			const mine = ++seq;
			if (url == null) { hits = []; paintHits(); close(); showStatus(t("juneau.views.lookup.error", "Search failed. Try again.")); return; }
			if (controller) { try { controller.abort(); } catch (e) { /* already settled */ } } // NOSONAR javascript:S2486 -- abort of a settled request is a no-op
			controller = typeof AbortController === "function" ? new AbortController() : null;
			showStatus(t("juneau.views.lookup.searching", "Searching…"));
			const init = { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" } };
			if (controller) init.signal = controller.signal;
			fetch(url, init)
				.then(function (resp) {
					if (! resp?.ok) throw new Error();
					return resp.text();
				})
				.then(function (raw) {
					return JSON.parse(raw);
				})
				.then(function (body) {
					if (mine !== seq) return;   // superseded by a newer search or a pick
					if (! Array.isArray(body)) throw new Error();
					hits = body.filter(function (h) { return h?.value != null && h?.label != null; }).slice(0, LOOKUP_LIMIT);
					paintHits();
					if (hits.length) { showStatus(""); open(); }
					else { close(); showStatus(t("juneau.views.lookup.noMatches", "No matches")); }
				})
				.catch(function () {
					if (mine !== seq) return;
					hits = [];
					paintHits();
					close();
					showStatus(t("juneau.views.lookup.error", "Search failed. Try again."));
				});
		}

		lkInput.addEventListener("input", function () {
			setHidden("");   // editing after a pick invalidates it: a half-typed name must not submit a stale id
			cancelPending();
			const q = lkInput.value.trim();
			if (q === "") { hits = []; lkList.replaceChildren(); close(); showStatus(""); return; }
			timer = setTimeout(function () { timer = null; search(q); }, LOOKUP_DEBOUNCE_MS);
		});
		lkInput.addEventListener("keydown", function (e) {
			const key = e?.key;
			const open_ = ! lkList.hidden;
			if (key === "ArrowDown" || key === "ArrowUp") {
				if (! hits.length) return;
				if (e.preventDefault) e.preventDefault();
				if (! open_) open();
				const n = hits.length;
				setActive(key === "ArrowDown" ? Math.min(active + 1, n - 1) : Math.max(active - 1, 0));
			} else if (key === "Enter") {
				if (open_ && active >= 0) { if (e.preventDefault) e.preventDefault(); pick(active); }
			} else if (key === "Escape") {
				if (open_ || ! lkStatus.hidden) {
					if (e.preventDefault) e.preventDefault();
					if (e.stopPropagation) e.stopPropagation();   // close the list, not the dialog
					close();
					showStatus("");
				}
			} else if (key === "Tab") {
				close();   // leave with no change: nothing picked, nothing cleared
			}
		});
		lkInput.addEventListener("blur", function () { close(); });
		lkClear.addEventListener("click", function () {
			cancelPending();
			setHidden("");
			lkInput.value = "";
			hits = [];
			lkList.replaceChildren();
			close();
			showStatus("");
			lkInput.focus();
		});

		wrap.appendChild(lkInput);
		wrap.appendChild(lkHidden);
		wrap.appendChild(lkClear);
		wrap.appendChild(lkList);
		wrap.appendChild(lkStatus);
		row.appendChild(wrap);

		lkHidden.dataset.juneauFormField = String(f.name);
		lkHidden.name = String(f.name);
		if (f.required) {
			lkHidden.setAttribute("aria-required", "true");
			lkInput.setAttribute("aria-required", "true");
		}
		lkHidden._juneauProxy = lkInput;
		return lkHidden;
	}

	function applyTextFormControlPrefill(control, f) {
		if (f.value != null) control.value = String(f.value);
		if (f.maxLength != null) {
			const ml = Number.parseInt(f.maxLength, 10);
			if (! Number.isNaN(ml) && ml > 0) control.maxLength = ml;
		}
		if (f.pattern != null) control.dataset.juneauPattern = String(f.pattern);
	}

	function paintFormControl(row, f, id, table, tr, ctx, childCatalog) { // NOSONAR javascript:S3776 - one flat decision pass; splitting it would scatter the branches that read best together
		const type = (f.type == null || f.type === "") ? "text" : String(f.type);
		if (! isTypedFormInputType(type)) return null;
		// `action` has no shared id/name/value tail below - it wires its own name/dataset and returns early.
		if (type === "action") {
			return buildActionFormControl(f, table, tr, ctx, row, childCatalog);
		}
		// `lookup` paints its own combobox and returns the hidden value input; it owns its ids and name wiring.
		if (type === "lookup") return buildLookupFormControl(f, row, id);
		let control;
		if (type === "textarea") control = document.createElement("textarea");
		else if (type === "select") control = buildSelectFormControl(f);
		else if (type === "checkbox" || type === "toggle") control = buildCheckboxFormControl(type, f);
		else if (type === "password") control = buildPasswordFormControl();
		else if (type === "date") control = buildDateFormControl();
		else { control = document.createElement("input"); control.type = "text"; }

		control.id = id;
		control.name = String(f.name);
		control.dataset.juneauFormField = String(f.name);
		if (f.required) { control.required = true; control.setAttribute("aria-required", "true"); }
		if ((type === "select" || type === "date") && f.value != null) control.value = String(f.value);
		if (type === "text" || type === "textarea") applyTextFormControlPrefill(control, f);
		row.appendChild(control);
		return control;
	}

	/** Whether `actionId` names a present=dialog RowAction on the enclosing view (paint-time catalog check). */
	function dialogActionIsOpenable(ctx, actionId) {
		const catalog = (ctx?.viewDef?.rowActions) || [];
		for (const c of catalog)
			if (c?.id === actionId && isDialogAction(c)) return true;
		return false;
	}

	/**
	 * Resolves `actionId` against this view's RIBBON catalog (`viewDef.ribbon`), returning the `type="dialog"`
	 * action or null.
	 *
	 * <p>A SEPARATE catalog on purpose, rather than widening dialogActionIsOpenable to look in `rowActions` too: a
	 * ribbon action injected into the row-action catalog would also surface in every row's action menu
	 * (buildRowActionMenu) and in the cell-pill activation path (activatePillAction).  Keeping the two catalogs
	 * disjoint is structural - there is no exclusion filter to maintain, and none to forget.
	 */
	function findRibbonDialogAction(ctx, actionId) {
		const catalog = (ctx?.viewDef?.ribbon) || [];
		for (const c of catalog)
			if (c?.type === "dialog" && c?.id === actionId) return c;
		return null;
	}

	/** Whether `actionId` names a `type="dialog"` action on this view's ribbon (the row-less twin of dialogActionIsOpenable). */
	function ribbonDialogActionIsOpenable(ctx, actionId) {
		return findRibbonDialogAction(ctx, actionId) != null;
	}

	/**
	 * Opens a ribbon-hosted dialog: the entry point juneau-ribbon.js's `dialog` branch calls on click.
	 *
	 * <p>Resolves from the ribbon catalog, then hands off to the SAME openActionDialog(...) the row paths use, with
	 * `tr = null` - the whole point of the seam is that the already-reviewed dialog machinery (confirmation GET,
	 * typed fields, optional form, fail-closed CSRF submit, typed-result settling) is reused rather than re-plumbed.
	 * An unresolvable id is a visible refusal in the ribbon-anchored host, never a silent no-op.
	 */
	function openRibbonDialog(actionId, table, ctx) {
		const target = findRibbonDialogAction(ctx, actionId);
		if (! target) {
			const banner = ribbonBanner(ctx, "juneau-view-ribbon-action-refusal", "ribbon-action-refusal");
			if (banner) {
				banner.setAttribute("role", "alert");
				banner.textContent = t("juneau.views.refusal.actionUnavailable", "Action '{id}' is not available.", {id: String(actionId)});
			}
			return;
		}
		openActionDialog(target, table, null, ctx);
	}

	/**
	 * A `type=action` button click: opens a nested dialog for the named RowAction on the enclosing view WITHOUT
	 * closing the parent dialog (pushes a child layer).  A missing / non-dialog action is a visible refusal painted
	 * into the current top dialog - never a throw.  A resolvable action gated-and-failing for this row is
	 * the SAME kind of visible refusal (fresh, fail-closed re-check - never a silent no-op, never a throw): the
	 * button's own disabled state (buildActionFormControl) is defense in depth, not the only gate.
	 */
	function openFormActionDialog(actionId, table, tr, ctx, childCatalog) {
		// A dialog whose write is in flight or already settled into a receipt has no live form to branch FROM, so a
		// stale `type=action` click (a child button the hold could not reach, an enter-key replay) must not stack a
		// child onto a committed layer.  Cheapest correct answer is the no-op: the busy marker is the same one the
		// hold paints, so there is no second piece of state to keep in sync.
		if (topDialogEl()?.dataset?.juneauDialogBusy === "1") return;
		if (! dialogActionIsOpenable(ctx, actionId)) {
			// Fail-closed ordering mirrors buildActionFormControl exactly: a collision with a NON-dialog row action
			// refuses OUTRIGHT rather than falling through to the dialog-scoped catalog, so a served child-action
			// payload can never shadow a declared row action.  See that function's comment for why.
			const child = rowActionIdExists(ctx, actionId) ? null : childActionById(childCatalog, actionId);
			if (! child) { renderDialogActionRefusal(actionId); return; }
			openChildActionDialog(child, table, tr, ctx);
			return;
		}
		let target = null;
		const catalog = (ctx?.viewDef?.rowActions) || [];
		for (const c of catalog) if (c?.id === actionId) { target = c; break; }
		const rowData = rowDataForTr(ctx, tr);
		if (!isRowActionVisible(target, rowData)) { renderDialogActionRefusal(actionId); return; }
		const failing = firstFailingRowActionRule(target, rowData);
		if (failing) { renderDialogActionRefusal(actionId, failing.reason); return; }
		openActionDialog(target, table, tr, ctx);
	}

	/**
	 * Opens a STACKED step declared in the enclosing dialog's own `childActions` catalog.
	 *
	 * <p>Deliberately NOT a RowAction: a child action is reachable only from the form of the dialog that declares it,
	 * so it never surfaces in buildRowActionMenu, never surfaces in the ribbon resolver, and needs no exclusion
	 * filter in either - the same disjoint-catalog argument that keeps the ribbon dialogs out of the row menus.
	 * The ChildAction shape is then adapted to the RowAction shape openActionDialog already takes, so the child rides
	 * the SAME reviewed dialog machinery (confirmation GET, typed fields, optional form, fail-closed CSRF submit,
	 * typed-result settling) rather than a parallel implementation of it.
	 *
	 * <p>`carryDrafts` encodes the PARENT dialog's current form values onto the child's form URL, so a wizard step
	 * can prefill from what the user has typed but not yet submitted.  It is capped, and an over-cap carry is a
	 * visible refusal rather than a silently truncated - and therefore silently wrong - prefill.
	 */
	function openChildActionDialog(child, table, tr, ctx) {
		let resolved = child;
		// The server rejects carryDrafts on a child with no form, so the second half of this guard is defense in
		// depth against a hand-rolled payload - not a shape the validator lets through.
		if (child.carryDrafts && child.form != null) {
			resolved = withDraftQuery(child, collectDialogFormFields(topDialogEl(), true));
			if (! resolved) { renderDialogDraftRefusal(child.id, ctx); return; }
		}
		openActionDialog({
			id: String(resolved.id),
			label: resolved.label == null ? String(resolved.id) : String(resolved.label),
			type: "dialog",
			form: resolved.form == null ? null : String(resolved.form),
			endpoint: resolved.endpoint == null ? null : String(resolved.endpoint),
			method: resolved.method == null ? null : String(resolved.method),
			onSuccess: resolved.onSuccess == null ? null : String(resolved.onSuccess)
		}, table, tr, ctx);
	}

	/**
	 * Paints a visible fail-closed refusal into the current top dialog: a missing/non-dialog action id (no
	 * `reason`), or a resolvable action gated-and-failing for this row (`reason` is the failing enabledWhen rule's
	 * reason text).
	 */
	function renderDialogActionRefusal(actionId, reason) {
		renderTopDialogNotice("juneau-view-dialog-action-refusal", "dialog-action-refusal",
			reason == null
				? t("juneau.views.refusal.actionUnavailable", "Action '{id}' is not available.", {id: String(actionId)})
				: t("juneau.views.refusal.actionUnavailableReason", "Action '{id}' is not available: {reason}.", {id: String(actionId), reason: String(reason)}));
	}

	/** Paints the depth-cap refusal into the CURRENT top dialog, not a row-cell banner behind two backdrops. */
	function renderDialogDepthRefusal(ctx) {
		// The page-wide ceiling tripped for a ctx that is itself under its own cap: say so, and do not paint into a
		// dialog that belongs to another host.
		const text = dialogLayerCount(ctx) < MAX_DIALOG_DEPTH
			? t("juneau.views.dialog.tooMany", "Too many dialogs are open on this page.")
			: t("juneau.views.dialog.depthLimit", "Only {max} stacked dialogs are supported.", {max: MAX_DIALOG_DEPTH});
		recordRunOutcome(ctx, { outcome: "refusal", message: text });
		const cls = "juneau-view-dialog-depth-refusal", testid = "dialog-depth-refusal";
		if (! ctx || ctx._dialogStack?.length) { renderTopDialogNotice(cls, testid, text, ctx); return; }
		const banner = ribbonBanner(ctx, cls, testid);
		if (! banner) return;
		banner.setAttribute("role", "alert");
		banner.textContent = text;
	}

	/** Paints a notice in the top dialog: the owning {@code ctx}'s own top dialog when it has one, else the page's. */
	function renderTopDialogNotice(cls, testid, text, ownerCtx) {
		const top = topLayer();
		const el = ownerCtx?._dialogStack?.at(-1) ?? top?.el;
		const host = (el?.querySelector?.(".juneau-view-dialog")) || el;
		if (! host?.appendChild) return;
		let banner = host.querySelector ? host.querySelector("." + cls) : null;
		if (! banner) {
			banner = document.createElement("div");
			banner.className = cls;
			banner.setAttribute("role", "alert");
			banner.dataset.testid = testid;
			host.appendChild(banner);
		}
		banner.textContent = text;
	}

	/**
	 * Paints the typed FormDef inputs as native label+control rows via createElement (never innerHTML, never the
	 * `form.template` markup sink - that is a server-author reference the client ignores).  Each row: a label bound by
	 * `for` to the control id, the control (via paintFormControl), an optional help hint, and an (initially empty)
	 * per-control error sibling.  Field ids use a dialog-only sequence (`juneau-dialog-field-<seq>-<name>`) so stacked
	 * dialogs with the same field name do not collide and popover layers do not shift ids (N-3).
	 */
	function appendDialogForm(dialog, form, table, tr, ctx, seq, childCatalog) {
		if (!dialog || !form) return;
		// A sectioned form and a flat one are mutually exclusive on the server (FormDef.validate rejects both), so
		// sections win here without needing to reconcile the two.
		if (form.sections?.length) { appendSectionedDialogForm(dialog, form, table, tr, ctx, seq, childCatalog); return; }
		if (!form.fields?.length) return;
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-dialog-form";
		wrap.dataset.testid = "dialog-form";
		form.fields.forEach(function (f) { appendDialogFormRow(wrap, dialog, f, table, tr, ctx, seq, childCatalog); });
		if (wrap.childNodes.length)
			dialog.appendChild(wrap);
	}

	/**
	 * Paints ONE label+control+help+error row for `f` into `host`, wired for inline validation against `dialog`.
	 * A blank name or an off-allowlist type is skipped (nothing appended).  Extracted from appendDialogForm so a
	 * sectioned form paints its rows into a per-section pane with byte-identical row markup.
	 */
	// Attach live references / ids for validation's aria-describedby concatenation (help present at paint;
	// error id added only when invalid).
	function appendDialogFormHelpAndError(row, dialog, control, f, id) {
		let helpId = null;
		if (f.help != null && String(f.help) !== "") {
			const help = document.createElement("div");
			help.className = "juneau-view-dialog-form-help";
			help.id = id + "-help";
			help.dataset.juneauHelp = "1";
			help.textContent = String(f.help);
			row.appendChild(help);
			helpId = help.id;
		}
		const err = document.createElement("div");
		err.className = "juneau-view-dialog-form-error";
		err.id = id + "-error";
		err.dataset.juneauErrorFor = String(f.name);
		err.setAttribute("aria-live", "polite");
		row.appendChild(err);
		control._juneauErrorEl = err;
		control._juneauHelpId = helpId;
		if (helpId) control.setAttribute("aria-describedby", helpId);
		bindControlValidation(dialog, control);
	}

	function appendDialogFormRow(host, dialog, f, table, tr, ctx, seq, childCatalog) { // NOSONAR javascript:S107 -- every parameter is dialog-build context threaded through unchanged; collapsing them into an object would only move the count
		if (f?.name == null || String(f.name) === "") return;
		const type = (f.type == null || f.type === "") ? "text" : String(f.type);
		if (! isTypedFormInputType(type)) return;
		const row = document.createElement("div");
		row.className = "juneau-view-dialog-form-row";
		const id = "juneau-dialog-field-" + String(seq == null ? 0 : seq) + "-" + String(f.name);
		if (type !== "action") {
			const label = document.createElement("label");
			label.setAttribute("for", id);
			label.textContent = f.label != null ? String(f.label) : String(f.name);
			row.appendChild(label);
		}
		const control = paintFormControl(row, f, id, table, tr, ctx, childCatalog);
		if (! control) return;   // unknown type skipped
		if (type !== "action") appendDialogFormHelpAndError(row, dialog, control, f, id);
		host.appendChild(row);
	}

	/**
	 * Paints a SECTIONED FormDef: one ribbon-format strip (built by the shared buildRibbonStrip) over one visible
	 * pane per section, inside the same ".juneau-view-dialog-form" wrapper a flat form uses.
	 *
	 * <p>Every section's rows are painted UP FRONT and only hidden, never re-created, which is what makes a value
	 * typed into one section survive a trip through another and keeps each control's error sibling attached to its own
	 * section.  Field element ids stay the flat form's `juneau-dialog-field-<seq>-<name>` (names are unique across the
	 * whole form, not per section - FormDef.validate enforces that), so validation and collection are unchanged and
	 * see hidden panes too.
	 *
	 * <p>The strip opens NO layer: a sectioned dialog is ONE dialog and consumes exactly one MAX_DIALOG_DEPTH slot,
	 * so a `type=action` control inside a pane still stacks a real nested dialog and still refuses at the cap.
	 */
	function appendSectionedDialogForm(dialog, form, table, tr, ctx, seq, childCatalog) {
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-dialog-form";
		wrap.dataset.testid = "dialog-form";

		const items = [];
		for (const s of form.sections) {
			if (s?.id == null || String(s.id) === "") continue;
			const pane = document.createElement("div");
			pane.className = "juneau-view-dialog-form-section";
			pane.dataset.juneauFormSection = String(s.id);
			const fields = s.fields || [];
			for (const field of fields)
				appendDialogFormRow(pane, dialog, field, table, tr, ctx, seq, childCatalog);
			if (! pane.childNodes.length) continue;   // every field skipped -> no empty tab
			items.push({ id: String(s.id), label: s.label == null ? String(s.id) : String(s.label), pane: pane });
		}
		if (! items.length) return;

		const sseq = String(seq == null ? 0 : seq);
		const built = buildRibbonStrip(items, {
			className: "juneau-view-ribbon-group juneau-view-dialog-sections",
			testId: "dialog-sections",
			tabId: function (i) { return "juneau-dialog-section-tab-" + sseq + "-" + i; },
			paneId: function (i) { return "juneau-dialog-section-pane-" + sseq + "-" + i; }
		});
		wrap.appendChild(built.strip);
		for (const it of items)
			wrap.appendChild(it.pane);
		// Confirm-time validation reveals the owning section before focusing an invalid control in a hidden one.
		wrap._juneauActivateSection = built.activate;
		dialog.appendChild(wrap);
	}

	/**
	 * Reveals the section (or wizard step) that owns `el` when it is currently hidden, so a confirm-time focus lands
	 * on something the user can see.  A no-op for a flat form, and for a control whose section is already showing.
	 */
	function revealDialogSectionFor(el) {
		const stepPane = (typeof el?.closest === "function") ? el.closest("[data-juneau-dialog-step]") : null;
		if (stepPane?.hidden) {
			const dialog = stepPane.closest(".juneau-view-dialog");
			if (typeof dialog?._juneauActivateStep === "function") dialog._juneauActivateStep(stepPane.dataset.juneauDialogStep);
		}
		const pane = (typeof el?.closest === "function") ? el.closest("[data-juneau-form-section]") : null;
		if (! pane?.hidden) return;
		const wrap = (typeof pane.closest === "function") ? pane.closest(".juneau-view-dialog-form") : null;
		const activate = wrap?._juneauActivateSection ?? null;
		if (typeof activate === "function") activate(pane.dataset.juneauFormSection);
	}

	/** Wires per-control blur/input revalidation (advisory, non-alert): keeps the error sibling fresh as the user types. */
	function bindControlValidation(_dialog, control) {
		if (! control || typeof control.addEventListener !== "function") return;
		const revalidate = function () { applyControlValidity(control, validateOneControl(control), false); };
		control.addEventListener("blur", revalidate);
		control.addEventListener("input", revalidate);
		control.addEventListener("change", revalidate);
		if (control._juneauProxy) control._juneauProxy.addEventListener("blur", revalidate);   // a lookup's visible input; the hidden value never blurs
	}

	/**
	 * Client-side inline validation (advisory to the user - the server submit stays fully authoritative).  Per
	 * collectable control: required-empty (checkbox/toggle required = must be checked), `pattern` mismatch and
	 * `maxLength` exceeded.  A `new RegExp` that throws (a Java-only pattern) FAIL-OPENS that one rule (skip it; do not
	 * block submit).  On failure paints `aria-invalid`, refreshes the error sibling and concatenates `aria-describedby`
	 * (help + error); when triggered by confirm, focuses the first invalid control and sets role=alert on its error.
	 * Returns true when the form may submit.
	 */
	function focusFirstInvalidControl(el) {
		revealDialogSectionFor(el);
		const target = el._juneauProxy || el;   // a lookup's hidden value cannot take focus; its visible input can
		if (typeof target.focus === "function") {
			try { target.focus(); } catch (e) { /* ignore */ } // NOSONAR javascript:S2486 -- focus is best-effort
		}
	}

	function validateDialogForm(dialog, fromConfirm) {
		if (!dialog?.querySelectorAll) return true;
		const nodes = dialog.querySelectorAll("[data-juneau-form-field]");
		let firstInvalid = null;
		for (const el of nodes) {
			const tag = el.tagName ? String(el.tagName).toLowerCase() : "";
			if (tag === "button") continue;   // type=action buttons are not values
			const msg = validateOneControl(el);
			applyControlValidity(el, msg, fromConfirm);
			if (msg && ! firstInvalid) firstInvalid = el;
		}
		if (firstInvalid && fromConfirm) focusFirstInvalidControl(firstInvalid);
		return ! firstInvalid;
	}

	/** Validates the `pattern`/`maxLength` rules against a non-blank text-ish control value. */
	function validateTextControlValue(value, max, pat) {
		if (typeof max === "number" && max > 0 && value.length > max)
			return tn("juneau.views.validate.maxLength", max, {one: "Must be at most {count} character.", other: "Must be at most {count} characters."});
		if (pat) {
			let re = null;
			try { re = new RegExp(pat); } catch (e) { re = null; }   // NOSONAR javascript:S2486 -- FAIL-OPEN on a pattern the browser regex engine cannot compile (Java-only syntax)
			if (re && ! re.test(value)) return t("juneau.views.validate.format", "Value is not in the expected format.");
		}
		return null;
	}

	/** Validates one control; returns an error message string, or null when valid. */
	function validateOneControl(el) {
		const tag = el.tagName ? String(el.tagName).toLowerCase() : "";
		const required = !! el.required || (el.getAttribute?.("aria-required") === "true");
		if (tag === "input" && String(el.type).toLowerCase() === "checkbox")
			return (required && ! el.checked) ? t("juneau.views.validate.checked", "This must be checked.") : null;
		const value = el.value != null ? String(el.value) : "";
		if (required && value.trim() === "") return t("juneau.views.validate.required", "This field is required.");
		if (value === "") return null;
		if (tag === "input" && String(el.type).toLowerCase() === "date")
			return isRealIsoDate(value) ? null : t("juneau.views.validate.date", "Enter a valid date (yyyy-mm-dd).");
		return validateTextControlValue(value, el.maxLength, el.dataset?.juneauPattern ?? null);
	}

	/** Whether `v` is a yyyy-mm-dd string naming a real calendar date. */
	function isRealIsoDate(v) {
		if (! /^\d{4}-\d{2}-\d{2}$/.test(v)) return false;
		const d = new Date(v + "T00:00:00Z");
		return ! Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === v;
	}

	function markControlInvalid(el, err, helpId, msg, fromConfirm) {
		el.setAttribute("aria-invalid", "true");
		if (el._juneauProxy) el._juneauProxy.setAttribute("aria-invalid", "true");
		if (err) {
			err.textContent = msg;
			if (fromConfirm) err.setAttribute("role", "alert");
			else err.removeAttribute("role");
		}
		const ids = [];
		if (helpId) ids.push(helpId);
		if (err?.id) ids.push(err.id);
		if (ids.length) {
			el.setAttribute("aria-describedby", ids.join(" "));
			if (el._juneauProxy) el._juneauProxy.setAttribute("aria-describedby", ids.join(" "));
		}
	}

	function markControlValid(el, err, helpId) {
		el.removeAttribute("aria-invalid");
		if (err) { err.textContent = ""; err.removeAttribute("role"); }
		if (helpId) el.setAttribute("aria-describedby", helpId);
		else if (el.removeAttribute) el.removeAttribute("aria-describedby");
		const proxy = el._juneauProxy;
		if (proxy) {
			proxy.removeAttribute("aria-invalid");
			if (helpId) proxy.setAttribute("aria-describedby", helpId);
			else proxy.removeAttribute("aria-describedby");
		}
	}

	/** Applies (or clears) a control's validity: aria-invalid, the error sibling text/role, and aria-describedby. */
	function applyControlValidity(el, msg, fromConfirm) {
		const err = el._juneauErrorEl || null;
		const helpId = el._juneauHelpId || null;
		if (msg) markControlInvalid(el, err, helpId, msg, fromConfirm);
		else markControlValid(el, err, helpId);
	}

	/**
	 * Reads collectable typed form controls from a dialog into a `{ name: value }` map for the submit body: text /
	 * textarea / select via `.value`, checkbox / toggle via `.checked` -> "true"/"false" (unchecked always submits an
	 * explicit "false", never omitted - decision 9).  `type=action` buttons are skipped.  Never reads control
	 * textContent, never innerHTML.
	 */
	function controlStringValue(el) {
		return el.value != null ? String(el.value) : "";
	}

	// Reads one collectable control's submit entry, or null when it carries no submit value (an unnamed
	// node, a `type=action` button, or a tag outside the typed-control allowlist).
	function collectDialogFormFieldEntry(el, skipSecrets) {
		const name = el.dataset?.juneauFormField ?? null;
		if (name == null || name === "") return null;
		const tag = el.tagName ? String(el.tagName).toLowerCase() : "";
		if (tag === "button") return null;   // type=action buttons carry no submit value
		if (tag === "select" || tag === "textarea") return { name: name, value: controlStringValue(el) };
		if (tag !== "input") return null;
		const itype = el.type ? String(el.type).toLowerCase() : "text";
		if (itype === "checkbox") return { name: name, value: el.checked ? "true" : "false" };
		if (skipSecrets && itype === "password") return null;   // a secret never rides a URL (drafts land in logs/history)
		return { name: name, value: controlStringValue(el) };
	}

	function collectDialogFormFields(dialog, skipSecrets) {
		const out = {};
		if (!dialog?.querySelectorAll) return out;
		for (const el of dialog.querySelectorAll("[data-juneau-form-field]")) {
			const entry = collectDialogFormFieldEntry(el, skipSecrets);
			if (entry) out[entry.name] = entry.value;
		}
		return out;
	}

	/** Hands a registered dialog chrome the header/footer parts of a freshly built dialog; a throwing chrome is logged, not fatal. */
	function applyDialogChrome(modal, ui) {
		const parts = {
			dialog: ui.dialog,
			header: ui.dialog.querySelector(".juneau-view-dialog-header"),
			actions: ui.dialog.querySelector(".juneau-view-dialog-actions"),
			confirmBtn: ui.confirmBtn,
			cancelBtn: ui.cancelBtn,
			dismissBtn: ui.dismissBtn
		};
		try { dialogChromes[modal.chrome](parts, modal); }
		catch (e) { console.error("[juneau-views] " + fmt("dialog chrome '%s' threw: %s", modal.chrome, e?.message ?? e)); } // NOSONAR javascript:S2486 -- a throwing chrome must not stop the dialog opening
	}

	/** Paints one wizard step's display fields into `host` (textContent only); nothing when the step declares none. */
	function paintStepFields(host, step) {
		if (! step.fields?.length) return;
		const dl = document.createElement("dl");
		dl.className = "juneau-view-dialog-fields";
		step.fields.forEach(function (f) {
			const dt = document.createElement("dt");
			dt.textContent = (f?.label != null) ? String(f.label) : "";
			const dd = document.createElement("dd");
			buildModalFieldValueNode(dd, f);
			dl.appendChild(dt);
			dl.appendChild(dd);
		});
		host.appendChild(dl);
	}

	/**
	 * Builds the wizard step indicator that replaces the section strip: one numbered mark plus label per step,
	 * joined by bars (CSS).  Not clickable; `paint(index)` marks earlier steps done (a check mark), the current one
	 * active (`aria-current="step"`) and later ones to-do.
	 */
	function buildDialogStepRail(steps) {
		const rail = document.createElement("ol");
		rail.className = "juneau-view-dialog-steps";
		rail.setAttribute("aria-label", t("juneau.views.dialog.steps", "Steps"));
		const items = steps.map(function (st) {
			const li = document.createElement("li");
			li.className = "juneau-view-dialog-step";
			const mark = document.createElement("span");
			mark.className = "juneau-view-dialog-step-mark";
			mark.setAttribute("aria-hidden", "true");
			const label = document.createElement("span");
			label.className = "juneau-view-dialog-step-label";
			label.textContent = st.title == null ? String(st.id) : String(st.title);
			li.appendChild(mark);
			li.appendChild(label);
			rail.appendChild(li);
			return { li: li, mark: mark };
		});
		function paint(index) {
			items.forEach(function (it, i) {
				let state = "todo";
				if (i < index) state = "done";
				else if (i === index) state = "active";
				it.li.dataset.state = state;
				if (i === index) it.li.setAttribute("aria-current", "step");
				else it.li.removeAttribute("aria-current");
				it.mark.textContent = i < index ? "\u2713" : String(i + 1);
			});
		}
		return { rail: rail, paint: paint };
	}

	/**
	 * Turns the dialog `ui` into the scripting handle (`dialogs.open`'s return value) and returns the private state the
	 * confirm wiring needs.  Steps (`modal.steps`) render one at a time with Back and Next under a step rail; the last
	 * step's button is the dialog's own confirm.  Each step owns a pane in the body (`body()` is the current step's
	 * pane), so a control a script puts on one step keeps its value while another is showing and is validated with its
	 * own step.  A script drives dynamic flows through `setStep` / `setConfirmLabel` / `onConfirm`.
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function wireDialogHandle(ui, modal, action, _table, _tr, ctx) { // NOSONAR javascript:S107 -- dialog-build context threaded through unchanged
		const steps = dialogSteps(modal);
		// The last step's label: the dialog's own confirm label when the modal or action names one, else "Finish".
		const finalLabel = (modal?.confirmLabel || action?.confirmLabel || action?.label) ? ui.confirmBtn.textContent : "Finish";
		const state = { confirmHandler: null, cancelHandler: null, submitted: false, proceed: null };
		let stepIndex = steps.length ? 0 : -1;
		let freeStep = null;
		let closedResolve = null;
		const closed = new Promise(function (resolve) { closedResolve = resolve; });
		let backBtn = null;
		let rail = null;
		let bodyEl = null;
		const panes = [];
		if (steps.length) {
			const actions = ui.cancelBtn.parentNode;
			// Wizard footer: Cancel on the left, a spacer, then Back and Next / Finish on the right.
			const spacer = document.createElement("span");
			spacer.className = "juneau-view-dialog-actions-spacer";
			spacer.setAttribute("aria-hidden", "true");
			actions.insertBefore(spacer, ui.confirmBtn);
			backBtn = document.createElement("button");
			backBtn.type = "button";
			backBtn.className = "juneau-view-dialog-back";
			backBtn.textContent = t("juneau.views.dialog.back", "Back");
			backBtn.hidden = true;
			actions.insertBefore(backBtn, ui.confirmBtn);
			backBtn.addEventListener("click", function () { if (stepIndex > 0) { stepIndex--; renderStep(); } });
			rail = buildDialogStepRail(steps);
			const header = ui.dialog.querySelector(".juneau-view-dialog-header");
			ui.dialog.insertBefore(rail.rail, header ? header.nextSibling : ui.dialog.firstChild);
			for (const st of steps) {
				const pane = document.createElement("div");
				pane.className = "juneau-view-dialog-step-pane";
				pane.dataset.juneauDialogStep = String(st.id);
				pane.hidden = true;
				paintStepFields(pane, st);
				bodyHost().appendChild(pane);
				panes.push(pane);
			}
			// Finish-time validation reveals the step that owns the first invalid control (see revealDialogSectionFor).
			ui.dialog._juneauActivateStep = function (id) {
				const i = steps.findIndex(function (st) { return String(st.id) === String(id); });
				if (i >= 0 && i !== stepIndex) { stepIndex = i; renderStep(); }
			};
		}

		// The body element itself; a wizard's step panes live inside it.
		function bodyHost() {
			if (!bodyEl) {
				bodyEl = document.createElement("div");
				bodyEl.className = "juneau-view-dialog-body";
				ui.dialog.insertBefore(bodyEl, ui.cancelBtn.parentNode);
			}
			return bodyEl;
		}

		// What a script paints into: the current step's pane in a wizard, else the body.
		function body() {
			return (stepIndex >= 0 && panes.length) ? panes[stepIndex] : bodyHost();
		}

		function renderStep() {
			const st = steps[stepIndex];
			panes.forEach(function (p, i) { p.hidden = i !== stepIndex; });
			rail.paint(stepIndex);
			const titleEl = ui.dialog.querySelector(".juneau-view-dialog-title");
			if (titleEl && st.title != null) titleEl.textContent = String(st.title);
			const last = stepIndex === steps.length - 1;
			let confirmText = last ? finalLabel : t("juneau.views.dialog.next", "Next");
			if (st.confirmLabel != null) confirmText = String(st.confirmLabel);
			ui.confirmBtn.textContent = confirmText;
			backBtn.hidden = stepIndex === 0;
		}

		if (steps.length) renderStep();

		// Next validates only the current step's pane; the last step's confirm (Finish) validates the whole dialog,
		// every step included, and a hidden step owning the first invalid control is revealed before the focus.
		state.validationScope = function () {
			if (stepIndex >= 0 && stepIndex < steps.length - 1) return panes[stepIndex];
			return ui.dialog;
		};
		state.nextStep = function () {
			if (stepIndex < 0 || stepIndex >= steps.length - 1) return null;
			return function () { stepIndex++; renderStep(); };
		};
		state.dismissed = function () {
			closedResolve(state.submitted ? "submitted" : "cancelled");
			if (!state.submitted && state.cancelHandler) state.cancelHandler();
		};

		ui.fields = function () { return collectDialogFormFields(ui.dialog); };
		ui.body = body;
		ui.step = function () { return stepIndex >= 0 ? steps[stepIndex].id : freeStep; };
		ui.setStep = function (id) {
			const i = steps.findIndex(function (st) { return st.id === id; });
			if (i >= 0) { stepIndex = i; renderStep(); return; }
			if (steps.length) { console.error("[juneau-views] " + fmt("dialog step '%s' is not defined", id)); return; }
			freeStep = id;
		};
		ui.setConfirmLabel = function (label) { ui.confirmBtn.textContent = label == null ? "" : String(label); };
		ui.setCancelLabel = function (label) { ui.cancelBtn.textContent = label == null ? "" : String(label); };
		ui.onConfirm = function (fn) { state.confirmHandler = typeof fn === "function" ? fn : null; };
		ui.onCancel = function (fn) { state.cancelHandler = typeof fn === "function" ? fn : null; };
		ui.submit = function (extra) {
			state.proceed(extra?.fields ?? collectDialogFormFields(ui.dialog));
			return Promise.resolve({});
		};
		ui.close = function () { popDialogLayers(ui.backdrop, ctx); };   // pops this dialog and what is stacked above it that belongs with it, never a sibling below
		ui.closed = closed;
		return state;
	}

	/**
	 * Shows a dialog overlay for an action as a modal layer on the shared {@code popupLayerStack} and wires its confirm
	 * (validate -> submit) / cancel (dismiss) buttons.  The backdrop is pushed as a {@code kind:"dialog"} focus-trapping
	 * layer (portal to body, no light-dismiss): Escape / z-order / focus-restore are owned by the stack.  A dialog-only
	 * {@code seq} namespaces the form field ids.  Confirm runs {@link validateDialogForm} first and only submits when
	 * the client-side form is valid (fail-loud, advisory to the authoritative server submit).  A push that would exceed
	 * the depth cap is a visible refusal inside the current top dialog rather than a new overlay.
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function showActionDialog(modal, action, table, tr, ctx, callerExtra) {
		if (ctx?._released) return null;   // a response that lands after the host was released opens nothing
		if (modal?.chrome && !dialogChromes[modal.chrome]) {
			console.error("[juneau-views] E-JS-72: " + fmt("dialog chrome '%s' is not registered", modal.chrome));
			return null;
		}
		if (dialogDepthExceeded(ctx)) { renderDialogDepthRefusal(ctx); return null; }
		const seq = ++dialogSeq;
		const ui = buildDialogOverlay(modal, action, table, tr, ctx, seq);
		if (modal?.chrome) applyDialogChrome(modal, ui);
		const state = wireDialogHandle(ui, modal, action, table, tr, ctx);
		function close() { popDialogLayers(ui.backdrop, ctx); }
		ui.cancelBtn.addEventListener("click", close);
		if (ui.dismissBtn) ui.dismissBtn.addEventListener("click", close);
		function proceed(fields) {
			// A modal that opted in to hosting its own result KEEPS ITS LAYER and registers a hold instead of
			// closing; the settle then decides that layer's fate from the outcome.  Registration happens BEFORE the
			// submit because the submit's client-refusal terminal can settle synchronously.  The hold is passed
			// ctx-scoped rather than as a submit parameter on purpose: submitActionDialog has no receipt coupling, so
			// The targetId precedence and its tripwire keep covering the only submit path there is.
			// No ctx means no hold registry AND no dialog stack to check liveness against, so it closes as today -
			// the fail-safe direction: today's behavior, not a dialog nothing can ever settle.
			state.submitted = true;
			const release = holdRun(ctx);   // closing the dialog below must not settle a run whose submit has not started yet
			// An unheld STACKED step closes only its own layer here, so remember the parent it sat on: if the write
			// then commits, the settle takes the rest of the stack down too (see settleDialogResultHold).
			const held = modal?.keepOpenOnSubmit && ctx;
			if (ctx) ctx._stackedSubmitParent = held ? null : lockStackedParent(ctx, ui.backdrop);
			if (held) beginDialogResultHold(ui, action, modal, ctx);
			else {
				close();
				// Closing the child restores focus to the parent's child-action button, which the lock just disabled
				// (a disabled control cannot take focus), so park focus on the parent's Cancel instead.
				// (skipped when another host's modal is on top: it owns focus)
				if (! foreignTrapLayer(ctx)) restoreLayerFocus(ctx?._stackedSubmitParent?.cancelBtn);
			}
			try { submitActionDialog(modal, action, table, tr, ctx, fields, callerExtra); }
			finally { release(); }
		}
		ui.confirmBtn.addEventListener("click", function () {
			if (! validateDialogForm(state.validationScope(), true)) return;   // fail-loud client validation before the submit (or a wizard Next)
			const fields = collectDialogFormFields(ui.dialog);
			const advance = state.nextStep();   // null when there is nothing to advance to (no steps, or on the last)
			function go() { if (advance) advance(); else proceed(fields); }
			if (! state.confirmHandler) { go(); return; }
			// onConfirm decides: exactly `true` (or a Promise of it) continues, anything else keeps the dialog as-is.
			const verdict = state.confirmHandler(fields);
			if (typeof verdict?.then === "function") verdict.then(function (ok) { if (ok === true) go(); });
			else if (verdict === true) go();
		});
		state.proceed = proceed;
		if (ctx) {
			if (! ctx._dialogStack) ctx._dialogStack = [];
			ctx._dialogStack.push(ui.backdrop);
			ctx._actionDialog = ui.backdrop;
		}
		pushLayer(ui.backdrop, {
			kind: "dialog", portal: true, trapFocus: true, lightDismiss: false, detachOnPop: true,
			onDismiss: function () {
				teardownDetailBarSlot(ui.dialog);   // reused verbatim from the row-detail host - see insertDialogBarSlot
				if (ctx?._dialogStack) {
					const i = ctx._dialogStack.indexOf(ui.backdrop);
					if (i >= 0) ctx._dialogStack.splice(i, 1);
					ctx._actionDialog = ctx._dialogStack.at(-1) ?? null;
				}
				notifyPollPausedChange(ctx);
				state.dismissed();
				ctx?._checkSettle?.();
			}
		});
		if ((modal?.tone || action?.tone) === "danger" && typeof ui.cancelBtn.focus === "function") ui.cancelBtn.focus();
		notifyPollPausedChange(ctx);
		// Enhance-on-insert for a dialog-hosted bar slot: MUST run after pushLayer has portalled the dialog into the
		// document (initAll() scans document-wide), reusing the SAME chrome entry + shared wired marker the
		// row-detail host's enhanceChromeInPanel already uses.
		enhanceChromeInPanel(ui.dialog);
		return ui;
	}

	/**
	 * Issues the dialog's non-safe submit, carrying the server-minted idempotency key and the row's targetId so the
	 * server can check the key's `(action, targetId)` binding - a double-click / re-submit / browser retry
	 * therefore all carry the SAME key.  Typed FormDef values collected via `.value` ride in `extra.fields`.
	 * The optional `callerExtra` (a rowActions.run caller's `extra`, carried through the confirm-only prompt) seeds the
	 * payload; this function's own `targetId`, `idempotencyKey` and `fields` keys take precedence over it.
	 * Delegates the fail-closed CSRF submit + in-flight marker + typed-result settling to submitRowAction(...).
	 *
	 * <p>The submitted target is the row's id, EXCEPT for a modal that has explicitly opted in with
	 * `selfTargeted` - a key minted with its own value as its bound target, because the dialog that opened it had
	 * no artifact to bind to.  Such a modal sends the key's own value as the target, uniformly
	 * whether or not there is a row: with no row this is the difference between a submit that carries a target and
	 * one that omits it entirely and fails closed on the server's binding check.
	 *
	 * <p>The opt-in gate is the whole point and must NOT be relaxed into an unconditional "key wins over row id"
	 * precedence: this is the one function EVERY `present=dialog` submit goes through, and a dialog that mints an
	 * artifact-bound key (`mint(action, realRowId)`) and sets `idempotencyKey` for that reason - the pattern the
	 * example app's ack form uses - must keep sending the row's real id, or its own binding check becomes vacuous.
	 */
	function submitActionDialog(modal, action, table, tr, ctx, fields, callerExtra) {
		const extra = { ...callerExtra };   // a rowActions.run caller's extra; the dialog's own keys below win
		const targetId = (modal?.selfTargeted && modal?.idempotencyKey != null)
			? modal.idempotencyKey
			: (tr?.dataset?.juneauRowId ?? null);
		if (targetId != null) extra.targetId = targetId;
		if (modal?.idempotencyKey != null) extra.idempotencyKey = modal.idempotencyKey;
		if (fields && typeof fields === "object") {
			const keys = Object.keys(fields);
			if (keys.length) extra.fields = fields;
		}
		submitRowAction(action, table, tr, ctx, extra);
	}

	// ==================================================================================================================
	// THE NON-SUBMITTABLE IN-DIALOG RESULT HOST: one mechanism, terminal by construction
	// ==================================================================================================================
	//
	// A dialog that opted in with ModalDef.keepOpenOnSubmit is NOT closed at confirm-click time; instead its Confirm
	// is disabled, the dialog is marked busy, and a HOLD is registered on ctx.  Every terminal of the submit graph
	// then settles that hold to exactly one of five named dispositions, so a held dialog can always be exited: it
	// either re-enables Confirm, or offers a Close-only surface, or is removed.  There is no fourth state.
	//
	// The hold is registered on `ctx` rather than passed as a callback parameter ON PURPOSE: submitActionDialog is a
	// shared submit seam with its own pinned target-precedence rule, and threading a completion callback through it
	// would couple this feature's diff to that one.  Coupling through ctx._resultHold leaves it with no receipt coupling.
	//
	// WHY THE RESULT HOST IS NOT THE PREVIOUSLY-REJECTED "open a follow-up dialog from the response" shape: the
	// distinguishing property is POSITION RELATIVE TO THE COMMIT, and it is enforced by three independently-testable
	// absences rather than by documentation.  (1) The host never opens a new dialog - it swaps the body of the dialog
	// that is already open, at the same layer depth, so the layer count is unchanged across the swap.  (2) It is
	// reached ONLY after outcome === "success", i.e. only after a committed write, so no pre-commit path can produce
	// it and there is nothing for a dry-run response mode to serve.  (3) The host it paints CANNOT submit -
	// paintDialogReceipt creates no confirm control, references no submit function, and refuses outright to paint a
	// payload that carries a `form`.  A pre-write follow-up step is a different thing entirely: it is a stacked child
	// dialog opened BEFORE submit (Scope B, below), and the two are structurally disjoint.

	/** The in-dialog held-outcome notice: ONE node per dialog, overwritten - never a growing pile of siblings. */
	const DIALOG_RESULT_NOTICE_CLASS = "juneau-view-dialog-result-notice";
	const DIALOG_RESULT_NOTICE_TESTID = "dialog-result-notice";

	/** Network-reject wording: the request WAS sent, so the outcome is ambiguous rather than a plain "try again". */
	const REQUEST_UNCONFIRMED_NOTICE = () =>
		t("juneau.views.notice.requestUnconfirmed", "The request was sent but no response came back.  It may or may not have been applied - re-check before retrying.");

	/** Wording for a body-read failure: headers arrived, so the server answered; only the body was unreadable. */
	const BODY_UNREADABLE_NOTICE = () =>
		t("juneau.views.notice.bodyUnreadable", "The server answered but the response body could not be read.  The action may or may not have been applied.");

	/** the write COMMITTED and only the follow-up read failed - nothing here casts doubt on the write. */
	const RESULT_FORM_UNAVAILABLE_NOTICE = () =>
		t("juneau.views.notice.resultUnavailable", "The action completed, but its result could not be loaded.");

	/** a well-formed payload of the FORBIDDEN shape - a consumer authoring bug, diagnosed as one. */
	const RESULT_FORM_REFUSED_NOTICE = () =>
		t("juneau.views.notice.resultRefused", "The action completed, but its result was not shown: a result form must not carry inputs.");

	/** Paints (or OVERWRITES) the one in-dialog held-outcome notice, through the shared top-dialog notice painter. */
	function renderHeldResultNotice(ctx, text) {
		renderTopDialogNotice(DIALOG_RESULT_NOTICE_CLASS, DIALOG_RESULT_NOTICE_TESTID, text, ctx);
	}

	/** The `.juneau-view-dialog` element of the CURRENT top layer, or null when no layer is open. */
	function topDialogEl() {
		const el = topLayer()?.el;
		return (el?.querySelector?.(".juneau-view-dialog")) || el || null;
	}

	/** Removes a dialog's actions row outright - which detaches Confirm AND its listener, not merely disables it. */
	function removeDialogActionsRow(dialog) {
		if (! dialog?.querySelectorAll) return;
		for (const el of dialog.querySelectorAll(".juneau-view-dialog-actions")) removeEl(el);
	}

	/**
	 * Tears down a COMMITTED write's body before a terminal post-commit surface is painted over it.
	 *
	 * <p>Removing the actions row is not sufficient teardown: the submitted inputs live in a SEPARATE
	 * `.juneau-view-dialog-form` wrapper (and, for a sectioned form, a live section ribbon), which nothing else
	 * here touches and the receipt paint does not repaint.  Without this a receipt would render the server's
	 * result UNDERNEATH the still-populated, still-editable form the operator just submitted - a terminal surface
	 * carrying live inputs for a write that already committed, i.e. the forbidden shape leaking back in through
	 * sloppy teardown rather than through a submit control.  The old field list goes too, since the receipt
	 * repaints one from its own payload and a surviving `dl` would double it.
	 */
	function teardownCommittedWriteBody(dialog) {
		if (! dialog?.querySelectorAll) return;
		for (const el of dialog.querySelectorAll(".juneau-view-dialog-form")) removeEl(el);
		for (const el of dialog.querySelectorAll(".juneau-view-dialog-fields")) removeEl(el);
	}

	/**
	 * The ONE Close-only action row every non-receipt `terminal` surface uses (network reject, contract mismatch,
	 * body-read failure, failure,
	 * unknown outcome, plus the two post-commit cells).  Its only listener is the WHOLE-STACK teardown, so
	 * the operator's exit from a terminal held dialog is identical everywhere and lives in exactly one place.
	 *
	 * <p>Factoring it here is also what makes the terminal dispositions buildable at all: the automatic-teardown
	 * paths are forbidden from calling closeActionDialog themselves, so they delegate their Close button to this
	 * helper.  A Close button the operator has to press is that operator's exit, not an automatic teardown.
	 */
	function appendDialogCloseOnlyRow(dialog, ctx) {
		if (! dialog?.appendChild) return null;
		const actions = document.createElement("div");
		actions.className = "juneau-view-dialog-actions";
		const close = document.createElement("button");
		close.type = "button";
		close.className = "juneau-view-dialog-close";
		close.dataset.testid = "dialog-result-close";
		close.textContent = t("juneau.views.close", "Close");
		close.addEventListener("click", function () { closeActionDialog(ctx); });
		actions.appendChild(close);
		dialog.appendChild(actions);
		return close;
	}

	/**
	 * Registers the click-time hold: disable Confirm, mark the dialog busy, and disable every child-action button
	 * in it - RECORDING which were already disabled, so the re-enable path restores the PRIOR state and can never
	 * enable a child that was gated before the submit started.
	 *
	 * <p>Cancel deliberately stays enabled.  Escape pops the top layer through the shared stack regardless, so the
	 * design has to tolerate "dialog gone before settle" anyway; given that, disabling Cancel would only remove the
	 * operator's obvious exit.  The layer-gone case is handled at settle time.
	 *
	 * <p>Child-action buttons are disabled because the row in-flight marker cannot help here (it disables a trigger
	 * inside a `tr`, and a ribbon-hosted dialog has no row), and because a live child button during the in-flight
	 * parent write lets an operator push a child layer on top of a dialog that is about to be swapped into a
	 * receipt - the parent settles, the body is torn down under a live child, and the operator is typing into a
	 * step whose parent already committed.
	 */
	function beginDialogResultHold(ui, action, modal, ctx) {
		const lock = lockDialogForWrite(ui.backdrop, ui.dialog, ui.confirmBtn);
		lock.action = action;
		lock.modal = modal;
		ctx._resultHold = lock;
	}

	/**
	 * Disables a dialog's Confirm and child-action buttons and marks it busy, returning the record
	 * {@link restoreHeldChildActions} and {@link clearDialogBusyMarker} undo it from.  Child actions that were
	 * already gated are remembered so a restore never enables them.
	 */
	function lockDialogForWrite(backdrop, dialog, confirmBtn) {
		const confirmWasDisabled = confirmBtn?.disabled === true;
		if (confirmBtn) confirmBtn.disabled = true;
		dialog.dataset.juneauDialogBusy = "1";
		const disabledChildren = [];
		if (dialog.querySelectorAll)
			for (const c of dialog.querySelectorAll(".juneau-view-dialog-form-action")) {
				if (c.disabled) { disabledChildren.push(c); continue; }
				c.disabled = true;
				c.setAttribute("aria-disabled", "true");
			}
		return { backdrop: backdrop, dialog: dialog, confirmBtn: confirmBtn, confirmWasDisabled: confirmWasDisabled,
			disabledChildren: disabledChildren };
	}

	/**
	 * Locks the parent an unheld stacked step was opened from for the duration of that step's write, so the write
	 * cannot be confirmed again or stacked on by a new child.  Returns the record to record on the ctx, or null at
	 * the bottom of the stack.  A parent that is already locked keeps its FIRST record, so a second programmatic
	 * submit over it cannot overwrite what the first write's settle needs to undo.
	 */
	function lockStackedParent(ctx, backdrop) {
		const parent = stackedParentOf(ctx, backdrop);
		const dialog = parent?.querySelector ? (parent.querySelector(".juneau-view-dialog") || parent) : null;
		if (! dialog) return null;
		if (dialog.dataset?.juneauDialogBusy === "1")
			return ctx._stackedSubmitParent ?? null;
		const confirmBtn = parent.querySelector(".juneau-view-dialog-confirm");
		const lock = lockDialogForWrite(parent, dialog, confirmBtn);
		lock.cancelBtn = parent.querySelector(".juneau-view-dialog-cancel");
		return lock;
	}

	/** Whether the held dialog's layer is still on this ctx's dialog stack (it is not, after Cancel or Escape). */
	function heldLayerIsLive(ctx, hold) {
		const stack = ctx?._dialogStack;
		return stack?.includes(hold.backdrop) === true;
	}

	/** The layer directly under `backdrop` on this ctx's dialog stack, or null when `backdrop` is the bottom one. */
	function stackedParentOf(ctx, backdrop) {
		const stack = ctx?._dialogStack;
		const i = stack ? stack.indexOf(backdrop) : -1;
		return i > 0 ? stack[i - 1] : null;
	}

	/**
	 * Hands a stacked parent back after its child's write did not commit, mirroring a held dialog.  A `terminal`
	 * disposition (the write may have landed) leaves Confirm and the child actions disabled and swaps the actions row
	 * for a Close-only one; anything else (a refused, never-sent write) restores the parent to its pre-lock state.
	 */
	function unlockStackedParent(lock, disposition, ctx) {
		clearDialogBusyMarker(lock);
		if (disposition === "terminal") {
			removeDialogActionsRow(lock.dialog);
			restoreLayerFocus(appendDialogCloseOnlyRow(lock.dialog, ctx));
			return;
		}
		if (lock.confirmBtn) lock.confirmBtn.disabled = lock.confirmWasDisabled === true;
		restoreHeldChildActions(lock);
		restoreLayerFocus(lock.confirmBtn?.disabled === false ? lock.confirmBtn : lock.cancelBtn);
	}

	/** Drops the busy marker a hold stamped on its dialog. */
	function clearDialogBusyMarker(hold) {
		if (hold?.dialog?.dataset) delete hold.dialog.dataset.juneauDialogBusy;
	}

	/** Restores child-action buttons to their PRE-HOLD state - never enabling one that was already gated. */
	function restoreHeldChildActions(hold) {
		const dialog = hold?.dialog;
		if (! dialog?.querySelectorAll) return;
		const prior = hold.disabledChildren || [];
		for (const c of dialog.querySelectorAll(".juneau-view-dialog-form-action")) {
			if (prior.includes(c)) {
				continue;
			}
			c.disabled = false;
			c.removeAttribute("aria-disabled");
		}
	}

	/**
	 * Settles the registered hold to one named disposition, and reports whether the calling terminal's OWN row /
	 * ribbon painter was superseded.
	 *
	 * <p>The hold is cleared FIRST, which is what guarantees exactly one hand-off per submit even though the
	 * submit graph has nine terminals: they are mutually exclusive paths through one submitRowAction call, and a
	 * second settle on the same hold finds nothing.
	 *
	 * <p>Returns <code>false</code>, having done nothing, when there is no hold at all or when the registered layer
	 * is no longer on the stack (the operator pressed Cancel or Escape mid-flight).  The caller then paints into
	 * the row / ribbon host exactly as it does today, which is what makes leaving Cancel enabled safe.  The one
	 * exception is an UNHELD stacked step's `closeCommitted`: that step closed its own layer at click time and
	 * recorded the parent it sat on (locked while the write was in flight) in `ctx._stackedSubmitParent`, so when that
	 * parent is still on the stack the whole stack is closed (and <code>false</code> returned, so the banner still
	 * paints).  Any other disposition on a parent that is still on the stack unlocks it (a `terminal` one leaves it
	 * Close-only, like a held dialog) and returns <code>true</code>, because the notice belongs in it; a parent that
	 * is gone returns <code>false</code> with nothing unlocked.  The record is cleared on every settle, together
	 * with the hold.
	 *
	 * <p>Returns <code>true</code> for `retryable` / `terminal` / `receipt` - the three dispositions that leave the
	 * dialog ON SCREEN, so the notice belongs in the dialog where the operator can read it and painting the row
	 * banner too would render one outcome twice, once behind a backdrop.  Returns <code>false</code> for
	 * `closeCommitted`, because the dialog is GONE and the row / ribbon banner is then the only surviving signal -
	 * suppressing it there would leave a committed write with no visible confirmation anywhere.
	 *
	 * <p>applySuccessBehavior is never skipped under any disposition; only the BANNER moves.  That is safe for an
	 * open receipt because an onSuccess=redraw is a data reload, not a DOM teardown, and a portalled dialog is a
	 * body-level layer a row repaint cannot remove.
	 */
	function settleDialogResultHold(ctx, disposition) {
		const hold = ctx?._resultHold ?? null;
		const locked = ctx?._stackedSubmitParent ?? null;
		const parent = locked?.backdrop ?? null;
		if (ctx) {
			ctx._resultHold = null;   // cleared FIRST: no terminal may settle the same hold twice
			ctx._stackedSubmitParent = null;
		}
		// An UNHELD stacked step already closed its own layer at click time, so there is no hold - but its committed
		// write still leaves the parent it was opened from standing, stale, unless the stack is closed here too.
		const stackedCommit = disposition === "closeCommitted" && ! hold && parent != null
			&& ctx?._dialogStack?.includes(parent) === true;
		if (! hold && ! stackedCommit && locked) {
			// A stacked write that did not commit: hand the parent back, still open, and let the caller's notice
			// land in it (it is the top layer again) instead of in a banner behind it.  A cancelled parent is gone.
			if (ctx?._dialogStack?.includes(parent) !== true) return false;
			unlockStackedParent(locked, disposition, ctx);
			return true;
		}
		if (! stackedCommit && (! hold || ! heldLayerIsLive(ctx, hold))) return false;
		clearDialogBusyMarker(hold);
		if (disposition === "closeCommitted") {
			// The ONE automatic teardown in the whole graph, and it takes the WHOLE stack: a terminal surface for a
			// committed write must not drop the operator back onto a now-stale parent dialog underneath it.  At
			// depth 1 this is observably identical to popping the single layer.
			closeActionDialog(ctx);
			return false;
		}
		if (disposition === "retryable" || disposition === "release") {
			// `release` is RESERVED and currently passed by nothing - a defined name for "let the caller's UI run,
			// dialog untouched".  It is deliberately NOT the no-hold escape above, which returns false.
			if (hold.confirmBtn) hold.confirmBtn.disabled = false;
			restoreHeldChildActions(hold);
			return true;
		}
		if (disposition === "terminal") {
			// Actions row only.  The form body is left standing on purpose: the non-commit terminals are not
			// confirmed-commit
			// surfaces, so the operator keeps their typed values on screen to copy out before Close.  The two
			// post-commit `terminal` cells run the body teardown themselves, in fetchResultForm.
			removeDialogActionsRow(hold.dialog);
			appendDialogCloseOnlyRow(hold.dialog, ctx);
		}
		return true;
	}

	/**
	 * A result carried a resultForm but its dialog never opted in with keepOpenOnSubmit.
	 *
	 * <p>The write SUCCEEDED, so the success banner is left byte-identical and this adds exactly one non-alarming
	 * `role=status` diagnostic into the SAME outcome host the success already used.  Never a new layer (that is the
	 * forbidden shape), and never a refusal (which would make a successful write look failed for what is purely a
	 * consumer-authoring mistake).  One node, overwritten.
	 */
	function renderResultFormIgnored(tr, ctx) {
		let host;
		if (! tr) host = ribbonBannerHost(ctx);
		else if (tr.querySelector) host = tr.querySelector(".juneau-view-actions-cell") || tr.lastElementChild || tr;
		else host = tr;
		if (! host?.appendChild) return;
		let el = host.querySelector ? host.querySelector(".juneau-view-result-form-ignored") : null;
		if (! el) {
			el = document.createElement("div");
			el.className = "juneau-view-result-form-ignored";
			el.dataset.testid = "result-form-ignored";
			el.setAttribute("role", "status");
			host.appendChild(el);
		}
		el.textContent = t("juneau.views.notice.resultNotShown", "This action returned a result to show, but its dialog did not opt in to staying open (ModalDef.keepOpenOnSubmit), so the result was not shown.");
	}

	/** Whether `kind` is a legal ModalDef.Field display kind (the frozen 2-token allowlist: text, code). */
	function isModalFieldKind(kind) {
		return kind === "text" || kind === "code";
	}

	/**
	 * A guarded clipboard copy button for a `code`-kind field.  Feature-detected, `.catch()`ed, and wrapped so it
	 * can never throw out of a click handler; the `<pre>` beside it stays selectable, so manual copy always works
	 * even where the clipboard API is absent or permission is denied.
	 */
	function buildFieldCopyButton(value) {
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-dialog-field-copy";
		btn.dataset.testid = "dialog-field-copy";
		btn.textContent = t("juneau.views.dialog.copy", "Copy");
		btn.addEventListener("click", function () {
			const clip = (typeof navigator === "undefined") ? null : navigator?.clipboard;
			if (typeof clip?.writeText !== "function") return;
			try { // NOSONAR javascript:S4822 -- the try only guards a synchronous throw from clipboard.writeText; the rejection is handled by the .catch inside
				Promise.resolve(clip.writeText(value)).catch(function () { /* denied - the <pre> stays selectable */ });
			} catch (e) { /* a copy affordance never throws */ } // NOSONAR javascript:S2486 -- a copy affordance never throws
		});
		return btn;
	}

	/**
	 * Paints ONE confirmation field's value into its `<dd>`: plain text by default, and for `kind="code"` a
	 * monospaced `<pre>` plus a copy button.  createElement / textContent ONLY - never innerHTML, for exactly the
	 * reason the whole dialog payload is painted that way (live data is attacker-influenceable and this origin
	 * holds the CSRF token).  An UNRECOGNIZED kind token falls back to `text` rather than being trusted.
	 */
	function buildModalFieldValueNode(dd, f) {
		const value = (f?.value != null) ? String(f.value) : "";
		const kind = (f?.kind == null || f.kind === "") ? "text" : String(f.kind);
		if (! isModalFieldKind(kind) || kind === "text") { dd.textContent = value; return dd; }
		const pre = document.createElement("pre");
		pre.className = "juneau-view-dialog-field-code";
		pre.textContent = value;
		dd.appendChild(pre);
		dd.appendChild(buildFieldCopyButton(value));
		return dd;
	}

	/**
	 * Paints a `<dl>` of typed confirmation fields for the RECEIPT.
	 *
	 * <p>The confirmation overlay keeps its own `dl` shell rather than calling this: its shell is pinned where it
	 * stands, and what actually needed sharing is the per-value painter above (the `kind` dispatch), not the three
	 * lines of `dl` around it.
	 */
	function buildModalFieldList(fields) {
		const dl = document.createElement("dl");
		dl.className = "juneau-view-dialog-fields";
		dl.dataset.testid = "dialog-fields";
		fields.forEach(function (f) {
			const dt = document.createElement("dt");
			dt.textContent = (f?.label != null) ? String(f.label) : "";
			const dd = document.createElement("dd");
			buildModalFieldValueNode(dd, f);
			dl.appendChild(dt);
			dl.appendChild(dd);
		});
		return dl;
	}

	/**
	 * Paints the RECEIPT into the dialog that is already open - the enforcement, and it enforces by ABSENCE.
	 *
	 * <p>This function creates no confirm control, names no submit function, and pushes no layer.  A structural
	 * marker would enforce by veto (a later change can delete the check, and a DOM attribute a fixture can forge);
	 * an absence is what a test can pin cheaply and what a careless edit cannot silently undo.  The
	 * `data-juneau-receipt` stamp is for tests and CSS - it is NOT the enforcement.
	 *
	 * <p>A payload carrying a `form` is refused outright rather than painted read-only or silently stripped: inputs
	 * on a terminal post-commit surface are the forbidden shape arriving through the receipt door, and refusing
	 * loudly makes it a visible authoring bug instead of a silently-degraded surface.  That refusal is the caller's
	 * (fetchResultForm), which never reaches this function for such a payload.
	 */
	function paintDialogReceipt(dialog, modal, ctx) {
		if (! dialog?.appendChild) return false;
		removeDialogActionsRow(dialog);
		teardownCommittedWriteBody(dialog);
		const title = dialog.querySelector ? dialog.querySelector(".juneau-view-dialog-title") : null;
		if (title) title.textContent = isBlankToken(modal?.title) ? t("juneau.views.dialog.done", "Done") : String(modal.title);
		if (modal?.fields?.length)
			dialog.appendChild(buildModalFieldList(modal.fields));
		const actions = document.createElement("div");
		actions.className = "juneau-view-dialog-actions";
		const close = document.createElement("button");
		close.type = "button";
		close.className = "juneau-view-dialog-close";
		close.dataset.testid = "dialog-receipt-close";
		close.textContent = t("juneau.views.close", "Close");
		// The WHOLE stack, not this one layer: a terminal receipt for a committed write must not drop the operator
		// back onto the now-stale parent dialog underneath, showing pre-write values for a write that committed.
		close.addEventListener("click", function () { closeActionDialog(ctx); });
		actions.appendChild(close);
		dialog.appendChild(actions);
		dialog.className = dialog.className + " juneau-view-dialog-receipt";
		dialog.dataset.testid = "dialog-receipt";
		dialog.dataset.juneauReceipt = "1";
		return true;
	}

	/**
	 * Issues the follow-up READ-ONLY receipt GET and routes its four outcomes.
	 *
	 * <p>Three of them are the same terminal - "the write committed, we just could not show you the result":
	 * a non-2xx, an unparseable payload, and a REJECTED promise.  The third arm matters as much as the other two:
	 * without it a single dropped packet on the follow-up read leaves the promise rejected, the terminal unreached,
	 * and Confirm stuck disabled + busy on a write that had ALREADY COMMITTED.
	 *
	 * <p>The fourth is distinct and must stay distinct: a 2xx that parses fine but carries a `form` is a
	 * SUCCESSFUL read of a payload of the forbidden shape.  It shares that disposition, teardown and Close-only
	 * row, but it carries its own wording, because folding a consumer authoring bug into a transport-failure
	 * message hides it.
	 *
	 * <p>No automatic teardown here: every arm ends with the dialog OPEN, and the Close row's listener is the
	 * operator's exit rather than a terminal closing the stack behind their back.
	 */
	function fetchResultForm(url, _action, _table, _tr, ctx) {
		const dialog = ctx?._resultHold?.dialog ?? null;
		function resultFormTerminal(text) {
			teardownCommittedWriteBody(dialog);   // post-commit surface: the submitted inputs come out
			if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, text);
		}
		if (!isTrustedJobUrl(url)) { resultFormTerminal(RESULT_FORM_UNAVAILABLE_NOTICE()); return; }   // a body-supplied URL: same trust as the job URLs
		fetch(url, { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" } })
			.then(function (resp) {
				if (! resp?.ok) { resultFormTerminal(RESULT_FORM_UNAVAILABLE_NOTICE()); return null; }
				return readBodyText(resp).then(function (text) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
					const payload = parseJsonSafe(text);
					if (! payload) { resultFormTerminal(RESULT_FORM_UNAVAILABLE_NOTICE()); return; }
					if (payload.form) { resultFormTerminal(RESULT_FORM_REFUSED_NOTICE()); return; }
					if (! settleDialogResultHold(ctx, "receipt")) return;   // the layer went away mid-GET
					paintDialogReceipt(dialog, payload, ctx);
				});
			})
			.catch(function () {
				// The third arm, written out here rather than delegated: the pin on this function slices from its
				// last `.catch(` to the end and requires the SETTLE inside it, because a `.catch` that merely logs
				// would satisfy a bare "has a catch" check while leaving the hold uncleared on a committed write.
				teardownCommittedWriteBody(dialog);
				if (settleDialogResultHold(ctx, "terminal")) renderHeldResultNotice(ctx, RESULT_FORM_UNAVAILABLE_NOTICE());
			});
	}

	// ==================================================================================================================
	// THE DIALOG-SCOPED CHILD-ACTION CATALOG: reaching a stacked step from inside a dialog
	// ==================================================================================================================
	//
	// A `type=action` input resolves its actionId against ctx.viewDef.rowActions and nothing else, so a stacked
	// Review step inside an already-open dialog has nothing legal to resolve against.  ModalDef.childActions is that
	// missing catalog, and it is DIALOG-SCOPED: it arrives on the per-open payload, so buildRowActionMenu and the
	// ribbon resolver never see it and there is no exclusion filter to maintain (or to forget).
	//
	// It reaches the click site as a TRAILING OPTIONAL parameter threaded through both row-painting paths.  Not
	// stamped on the dialog element (framework state on a DOM node, forgeable from the document), and not looked up
	// from topLayer() at click time (that assumes the button's dialog is topmost - true today, but an assumption a
	// popover push could break).  Threaded and captured in the click closure, it is unforgeable; and because the
	// parameter is trailing and optional, every existing positional call site keeps resolving exactly as today.

	/** The client-side cap on the draft query, measured on the ENCODED value.  See withDraftQuery. */
	const MAX_DRAFT_QUERY_BYTES = 2048;

	/** Resolves `actionId` against a dialog-scoped child catalog, or null. */
	function childActionById(childCatalog, actionId) {
		for (const c of (childCatalog || []))
			if (c?.id === actionId) return c;
		return null;
	}

	/** Whether `actionId` names ANY entry in this view's row-action catalog (dialog-presenting or not). */
	function rowActionIdExists(ctx, actionId) {
		for (const c of ((ctx?.viewDef?.rowActions) || []))
			if (c?.id === actionId) return true;
		return false;
	}

	/**
	 * The byte length of an encoded draft query value.
	 *
	 * <p>The cap is measured on the ENCODED value - the bytes that actually land in the URL, the access log and
	 * the browser's history entry - and not on the raw JSON.  Percent-encoding is up to 3x expansion per byte for
	 * non-ASCII and for the braces / quotes / colons JSON is made of, so a cap applied to the raw string would let
	 * a ~2KB draft become a ~6KB query and blow a server or proxy request-line limit AFTER the client had already
	 * told the operator it was fine: a refusal arriving as an opaque transport error instead of a visible,
	 * actionable one.
	 */
	function draftQueryByteLength(encoded) {
		if (typeof TextEncoder === "function") return new TextEncoder().encode(encoded).length;
		return encoded.length;   // the encoded form is ASCII-only by construction, so the two agree
	}

	/**
	 * A SHALLOW COPY of `childAction` whose form URL already carries the parent's drafts as one `juneauDrafts`
	 * query parameter; null when the encoded value exceeds the cap (the caller then refuses visibly and opens
	 * nothing).
	 *
	 * <p>A copy, rather than a parameter on the dialog opener: the opener is a shared surface with its own pinned
	 * shape, and a descriptor whose `form` is already final needs nothing from it.
	 *
	 * <p>Without this channel a Review step opens EMPTY and loses everything the operator typed.  Drafts land in
	 * access logs and browser history, so no secret may ride here.
	 */
	function withDraftQuery(childAction, drafts) {
		const encoded = encodeURIComponent(JSON.stringify(drafts || {}));
		if (draftQueryByteLength(encoded) > MAX_DRAFT_QUERY_BYTES) return null;
		const copy = {};
		for (const k of Object.keys(childAction)) copy[k] = childAction[k];
		const url = String(childAction.form);
		copy.form = url + (url.includes("?") ? "&" : "?") + "juneauDrafts=" + encoded;
		return copy;
	}

	/** The visible over-cap refusal: the child does not open, and the operator is told why. */
	function renderDialogDraftRefusal(actionId, ctx) {
		renderTopDialogNotice("juneau-view-dialog-action-refusal", "dialog-action-refusal",
			t("juneau.views.refusal.draftTooLarge", "Action '{id}' was not opened: its form draft exceeds {max} bytes.",
				{id: String(actionId), max: String(MAX_DRAFT_QUERY_BYTES)}), ctx);
	}

	/** Renders a VISIBLE row-action refusal (anti-silent-degradation) into the row's actions cell. */
	function renderRowActionRefusal(tr, action, reason) {
		const cell = tr.querySelector(".juneau-view-actions-cell") || tr.lastElementChild || tr;
		let banner = cell.querySelector ? cell.querySelector(".juneau-view-action-refusal") : null;
		if (!banner) {
			banner = document.createElement("div");
			banner.className = "juneau-view-action-refusal";
			banner.setAttribute("role", "alert");
			banner.dataset.testid = "action-refusal";
			cell.appendChild(banner);
		}
		// Widened read (label, then title, then id) so an action carrying only `title` names itself here too.
		const name = actionDisplayName(action) || t("juneau.views.actionNoun", "action");
		banner.textContent = t("juneau.views.refusal.actionNotSent", "Action '{name}' not sent: {reason}.", {name: name, reason: actionRefusalMessage(reason)});
	}

	/**
	 * Builds the row-action menu element (`<ul role="menu">`) from a view's rowActions.  Each item's activation
	 * routes to submitRowAction(...); a safe-method or token-less action still renders (so the menu is honest
	 * about what is declared) but visibly refuses on activation rather than silently doing nothing.
	 *
	 * <p>A `present="inline"` action is never listed: it fires from its cell pill or edit cell only.
	 *
	 * <p>Each item is also gated on `action.enabledWhen` against this row's already-fetched data (rowDataForTr):
	 * a failing item renders present but disabled with both reason channels, never removed from the menu, and its
	 * click handler re-checks the SAME rule fresh before firing so a stale disabled state can never let a gated
	 * action through.
	 */
	function buildRowActionMenu(viewDef, table, tr, ctx) {
		const menu = document.createElement("ul");
		menu.className = "juneau-view-action-menu";
		menu.setAttribute("role", "menu");
		menu.dataset.testid = "action-menu";
		const rowData = rowDataForTr(ctx, tr);
		(viewDef.rowActions || []).forEach(function (action) {
			if (!isRowActionVisible(action, rowData)) return;   // hidden for this row by visibleWhen
			if (action.present === "inline") return;   // present=inline: fired from its pill / edit cell, never listed in the menu
			const li = document.createElement("li");
			li.setAttribute("role", "none");
			const item = document.createElement("button");
			item.type = "button";
			item.className = "juneau-view-action-item";
			item.setAttribute("role", "menuitem");
			item.dataset.actionId = action.id;
			item.textContent = action.label || action.id;
			li.appendChild(item);   // attach BEFORE gating: attachRowActionDescNode needs item.parentNode to insert the reason sibling
			const failing = firstFailingRowActionRule(action, rowData);
			if (failing) disableRowActionControl(item, failing.reason);
			item.addEventListener("click", function () {
				// Fresh, fail-closed re-check: a gated-and-failing action must never fire, even if its disabled
				// state was somehow bypassed or the menu is stale.
				const freshRow = rowDataForTr(ctx, tr);
				if (!isRowActionVisible(action, freshRow) || firstFailingRowActionRule(action, freshRow)) return;
				closeRowActionMenus(table);
				// A present=dialog action opens the modal (confirmation + optional form) before its submit, an
				// action with a confirm prompts first, and everything else is the direct fail-closed submit.
				dispatchRowAction(action, table, tr, ctx);
			});
			menu.appendChild(li);
		});
		return menu;
	}

	/**
	 * Removes any open row-action menu under `table` (single-open invariant).  A menu is a {@code kind:"menu"} light-
	 * dismiss layer (portalled to body), so pop those first (their onDismiss clears the ctx tracking); then defensively
	 * sweep both the table and the document for any menu appended directly to a cell (the buildRowActionMenu harness
	 * path) or otherwise orphaned.  Kept single-param to preserve the teardown call site's signature.
	 */
	function closeRowActionMenus(table) {
		const menus = [];
		for (const layer of popupLayerStack)
			if (layer.kind === "menu") menus.push(layer.el);
		menus.forEach(function (el) { popLayer(el); });
		if (typeof table?.querySelectorAll === "function")
			Array.prototype.forEach.call(table.querySelectorAll(".juneau-view-action-menu"), removeEl);
		if (typeof document !== "undefined" && typeof document.querySelectorAll === "function")
			Array.prototype.forEach.call(document.querySelectorAll(".juneau-view-action-menu"), removeEl);
	}

	/**
	 * Wires the row-action menu via ONE delegated click listener on `table` (rather than one per row): a click on a
	 * row's `.juneau-view-action-trigger` toggles a menu of that view's rowActions for that row.  The menu is portalled
	 * to body as a {@code kind:"menu"} light-dismiss layer (h4-C: cell-anchored surfaces render position:fixed on body)
	 * and positioned under its trigger; Escape / outside-click dismissal is owned by the shared stack.  Mirrors the
	 * details-expander's delegated-listener pattern above.
	 */
	/**
	 * Activates an action-bound cell pill ({@code <span data-juneau-pill role="button" data-juneau-action="<id>">}).
	 * Resolves the row from the pill's {@code <tr>} (as the row-action menu resolves it from the trigger's row), looks
	 * the action up via {@link #findRowActionById}, then takes the SAME confirm / {@code present=dialog} branch the
	 * menu takes ({@link #dispatchRowAction}) - so a pill can
	 * never skip a confirmation or a form dialog.  A disabled pill (capability-gated or already in-flight) is ignored;
	 * a `enabledWhen`-gated-and-failing pill is re-checked fresh here too (defense in depth alongside the visual gate
	 * applyRowActionPillGates already applied at draw time), so a stale disabled state can never let it fire.
	 */
	function activatePillAction(pill, table, viewDef, ctx) {
		if (!pill) return;
		if (pill.getAttribute("aria-disabled") === "true"
			|| pill.classList?.contains?.("is-disabled")) return;
		const action = findRowActionById(viewDef, pill.dataset.juneauAction);
		if (!action) return;
		const tr = pill.closest ? pill.closest("tr") : null;
		if (!tr) return;
		if (tr.dataset?.juneauInflight) return;   // in-flight guard (no double submit)
		const rowData = rowDataForTr(ctx, tr);
		if (!isRowActionVisible(action, rowData)) return;   // a hidden action never fires, even if the pill was un-hidden
		if (firstFailingRowActionRule(action, rowData)) return;
		dispatchRowAction(action, table, tr, ctx);
	}

	function initRowActions(table, viewDef, ctx) {
		table.addEventListener("click", function (e) {
			if (!isOwnTableEvent(table, e)) return;   // a nested table's row actions are its own, not this table's
			// An action-bound cell pill dispatches here (NOT in initDetailsExpander, which binds only when a
			// row-detail template is present); bind no more broadly than [data-juneau-pill] so a menu/ActionBar
			// click is never stolen.
			const pill = e.target?.closest ? e.target.closest("[data-juneau-pill][role=\"button\"]") : null;
			if (pill) { activatePillAction(pill, table, viewDef, ctx); return; }
			const trigger = e.target?.closest ? e.target.closest(".juneau-view-action-trigger") : null;
			if (!trigger) return;
			const tr = trigger.closest("tr");
			if (!tr) return;
			const wasOpen = ctx?._actionMenuTrigger === trigger;
			closeRowActionMenus(table);
			if (wasOpen) return;   // second click on the open menu's trigger closes it (toggle)
			const menu = buildRowActionMenu(viewDef, table, tr, ctx);
			if (ctx) { ctx._actionMenu = menu; ctx._actionMenuTrigger = trigger; }
			pushLayer(menu, {
				kind: "menu", portal: true, lightDismiss: true, trapFocus: false, detachOnPop: true,
				returnFocusTo: trigger,
				onDismiss: function () {
					if (ctx?._actionMenu === menu) { ctx._actionMenu = null; ctx._actionMenuTrigger = null; }
				}
			});
			positionCellPopover(menu, trigger);
		});
		// Keyboard parity for the (non-native) pill button: Enter/Space activate; Space must not scroll the page.
		table.addEventListener("keydown", function (e) {
			if (e.key !== "Enter" && e.key !== " " && e.key !== "Spacebar") return;
			if (!isOwnTableEvent(table, e)) return;
			const pill = e.target?.closest ? e.target.closest("[data-juneau-pill][role=\"button\"]") : null;
			if (!pill) return;
			if (e.preventDefault) e.preventDefault();
			activatePillAction(pill, table, viewDef, ctx);
		});
	}

	function removeEl(el) {
		if (el?.parentNode) el.remove();
	}

	/**
	 * Tears down this ctx's whole dialog stack: snapshot {@code ctx._dialogStack} and pop each backdrop layer (bottom
	 * pop takes its nested children with it), then clear the tracking.  A defensive sweep removes any orphaned
	 * backdrop that was never (or is no longer) a registered layer; a backdrop that is a live layer of another host
	 * is never touched.
	 */
	function closeActionDialog(ctx) {
		if (ctx?._dialogStack?.length) {
			const snapshot = ctx._dialogStack.slice();
			for (let i = snapshot.length - 1; i >= 0; i--) popDialogLayers(snapshot[i], ctx);
			ctx._dialogStack = [];
		}
		const el = ctx?._actionDialog;
		if (el?.parentNode) el.remove();
		if (ctx) ctx._actionDialog = null;
		Array.prototype.forEach.call(document.querySelectorAll(".juneau-view-dialog-backdrop"), function (el) {
			if (findLayerIndex(el) < 0) removeEl(el);
		});
	}

	/**
	 * Removes the chrome THIS table generated.  Every sweep is ownership-scoped: an expanded row-detail panel puts a
	 * nested table's toolbar row and synthetic header cells inside this table's subtree, and a parent teardown must
	 * not strip a nested table's chrome out from under it.
	 */
	function stripGeneratedDom(table) {
		const wrapper = findViewWrapper(table);
		// A nested table's own wrapper is gone by now (destroy() removed it), so the nearest wrapper is the PARENT
		// table's: its toolbar rows are not this table's to strip.
		const nestedInPanel = !!table.closest?.(".juneau-view-detail-panel");
		if (wrapper && !nestedInPanel) {
			// The toolbar row AND the ribbon-anchored banner host that sits under it (a row-less dialog's refusals
			// and outcomes): both are this table's generated siblings in the wrapper, and a stale banner must not
			// survive a re-init.  Same ownership scoping - a nested table's own chrome lives inside `table`.
			[".juneau-view-toolbar-row", "." + RIBBON_BANNER_HOST_CLASS].forEach(function (sel) {
				Array.prototype.forEach.call(wrapper.querySelectorAll(sel), function (el) {
					if (!isInside(table, el)) removeEl(el);
				});
			});
		}
		ownNodes(table, table, "tfoot.juneau-view-foot").forEach(removeEl);
		[
			"thead th.juneau-view-actions-th",
			"thead th.juneau-view-select-th",
			"thead th.juneau-view-detail-th"
		].forEach(function (sel) { ownNodes(table, table, sel).forEach(removeEl); });
	}

	/**
	 * Restores the server-emitted header shell after destroy: re-create the leading expander {@code <th>}
	 * (when a row-detail template is present) and the leading selection {@code <th>} (ViewTable emitted both
	 * on first paint; the server will not re-run) then append the trailing actions {@code <th>} as JS does today.
	 */
	function restoreHeaderShell(table, ctx) {
		const headRow = ownNodes(table, table, "thead tr")[0];
		if (headRow && (findRowDetailTemplate(table) || wantsFoldControl(ctx.viewDef)) && !headRow.querySelector(".juneau-view-detail-th")) {
			const dcTh = document.createElement("th");
			dcTh.className = "juneau-view-detail-th";
			dcTh.setAttribute("aria-label", t("juneau.views.expandHeader", "Expand"));
			headRow.insertBefore(dcTh, headRow.firstChild);
		}
		if (ctx.selectionState) {
			const row = headRow;
			if (row && !row.querySelector(".juneau-view-select-th")) {
				const selTh = document.createElement("th");
				selTh.className = "juneau-view-select-th";
				selTh.setAttribute("aria-label", t("juneau.views.selectHeader", "Select"));
				const after = row.querySelector(".juneau-view-detail-th");
				row.insertBefore(selTh, after ? after.nextSibling : row.firstChild);
			}
		}
		if (hasMenuRowActions(ctx.viewDef)) {
			appendActionsHeaderCell(table);
		}
	}

	function teardownTable(table, ctx, rebuild) {
		// Removal path 5/5: the reinit/destroy path.  First and unguarded - unlike the preDraw.dt
		// guard below, there is no in-flight redraw to protect against here, and every region this table (or any
		// open row-detail panel beneath it) still owns must be torn down before the DataTable instance is
		// destroyed a few lines down, discarding the DOM structure regions were enrolled against.
		NS.regions?.teardownRegionsIn(table);
		if (ctx._pollTimers) {
			ctx._pollTimers.forEach(function (id) { clearInterval(id); });
			ctx._pollTimers = [];
		}
		if (ctx._jobSources) {
			ctx._jobSources.forEach(function (es) {
				try { if (es?.close) es.close(); } catch (e) { /* already closed */ } // NOSONAR javascript:S2486 -- best-effort cleanup; the source may already be closed
			});
			ctx._jobSources.clear();
		}
		releaseServerExport(ctx, rebuild === true);
		releaseCopy(ctx);
		// Auto-refresh timer (Options tab): cleared here so a destroyed table never keeps reloading; Apply re-wires it
		// from the committed draft (applyRestoredOptionsToLiveGrid) after the rebuild.
		if (ctx._autoRefreshTimerId != null) {
			clearInterval(ctx._autoRefreshTimerId);
			ctx._autoRefreshTimerId = null;
		}
		closeActionDialog(ctx);
		closeRowActionMenus(table);
		closeColumnSearchPopover(ctx);
		// a rebuild drops column filters, exactly as it always has for native col.search() (destroy()
		// discards them and nothing re-applies them), so the client-mode DSL store is cleared with them.
		ctx._colExprs = {};
		footRelease(table, ctx);
		groupRelease(table, ctx);
		if (table?.dataset) {
			delete table.dataset.juneauHeaderSortSearch;
			delete table.dataset.juneauUrlStateWired;
		}
		if (ctx._popstateHandler) {
			window.removeEventListener("popstate", ctx._popstateHandler);
			ctx._popstateHandler = null;
		}
		// DT1 table-overflow-wrap discipline: disconnect the scroll-region ResizeObserver before destroy (re-stamped on reconstruct).
		if (ctx._scrollRegionObserver) {
			try { ctx._scrollRegionObserver.disconnect(); } catch (e) { /* already gone */ } // NOSONAR javascript:S2486 -- best-effort cleanup; the observer may already be gone
			ctx._scrollRegionObserver = null;
		}
		teardownColumnLayout(table, ctx);
		if (ctx.dataTable) {
			try { ctx.dataTable.destroy(); } catch (e) { /* already destroyed */ } // NOSONAR javascript:S2486 -- best-effort cleanup; the table may already be destroyed
			ctx.dataTable = null;
		}
		stripGeneratedDom(table);
		// DT1 table-overflow-wrap discipline: remove the DT1 wrap so a reconstruct cannot nest the toolbar inside the
		// overflow box.
		unwrapTableScroll(table);
	}

	/**
	 * Catalog → effective columns.  When juneau-config.js is present, delegates to
	 * {@code computeEffectiveColumns}; otherwise the no-op seam (default catalog columns, all visible).
	 */
	function resolveEffectiveColumns(viewDef, savedView) {
		if (typeof NS.config?.computeEffectiveColumns === "function")
			return NS.config.computeEffectiveColumns(viewDef.columns || [], savedView);
		return (viewDef.columns || []).map(function (c) {
			const copy = {};
			for (const k in c) if (Object.hasOwn(c, k)) copy[k] = c[k];
			copy.visible = true;
			return copy;
		});
	}

	/**
	 * Builds the FULL {@code opts.columns} array FIRST =
	 * {@code [expander?] + [selection?] + effectiveColumns(including hidden, in order) + [actions?]}, THEN derives
	 * {@code opts.order} from {@link #liveDtIndex}.  Do not unshift synthetic columns after {@link #resolveOrder}.
	 */
	function assembleFullColumnArray(opts, viewDef, ctx) {
		const catalogCols = opts.columns || [];
		const cols = [];
		if (ctx.table && findRowDetailTemplate(ctx.table)) {
			const dc = buildDetailsControlColumnDef();
			dc._juneau = "detail";
			cols.push(dc);
		} else if (wantsFoldControl(viewDef)) {
			const fc = buildDetailsControlColumnDef();
			fc._juneau = "fold";
			cols.push(fc);
		}
		if (ctx.selectionState) {
			const sel = buildSelectionColumnDef(ctx.selectionState, ctx);
			sel._juneau = "selection";
			cols.push(sel);
		}
		catalogCols.forEach(function (c) { cols.push(c); });
		if (hasMenuRowActions(viewDef)) {
			cols.push({
				data: null,
				_juneau: "actions",
				orderable: false,
				searchable: false,
				className: "juneau-view-actions-cell",
				defaultContent: "",
				title: "",
				render: function () { return actionTriggerMarkup(); }
			});
		}
		opts.columns = cols;
		const priorCreatedRow = opts.createdRow;
		opts.createdRow = function (rowEl, rowData, index) {
			if (priorCreatedRow) priorCreatedRow(rowEl, rowData, index);
			const field = ctx.selectionState?.rowIdField ?? ctx.table?.getAttribute?.(ROW_ID_FIELD_ATTR) ?? null;
			stampRowId(rowEl, rowData, field);
			applyRowActionPillGates(rowEl, rowData, viewDef);
			applyInlineEditGates(rowEl, rowData, viewDef);
		};
		opts.order = resolveOrder(viewDef, opts.columns);
	}

	/**
	 * DT1 table-overflow-wrap discipline — DT1 single-node wrap.  Gives a DT1 {@code <table>} its own
	 * horizontal-scroll container ({@code .juneau-view-table-scroll}) so a table wider than its card scrolls inside
	 * its own region while the toolbar / paging-pill menu (a sibling lineage) and the page chrome stay put.  No-op on
	 * the DT2 dogfood path: DataTables 2's flex {@code .dt-layout-cell} is ALREADY the scroll box
	 * (CSS-only), so wrapping there would nest a second scroll box (a double scrollbar).
	 *
	 * <p>
	 * Skip-guard order matters: the {@code .dt-layout-cell} DT2 no-op MUST precede the already-wrapped
	 * skip, because a DT2 table's parent is the layout cell, not a {@code .juneau-view-table-scroll}.  Also skips a
	 * table already inside a scroll box so a nested {@code constructTable} (445g) does not double-wrap inner tables.
	 * Moves the existing {@code <table>} node (never clones — DataTables' bindings ride the live node) and
	 * calls {@code columns.adjust()} so header/body re-align against the now-constrained containing block.
	 */
	function ensureTableScroll(table, ctx) {
		if (!table || typeof table.closest !== "function") return;
		// DT2: the flex .dt-layout-cell is the scroll box already — do not double-scroll.
		if (table.closest(".dt-layout-cell")) return;
		// Nested (445g) or a leftover wrap from a prior construct — already inside a scroll box.
		if (table.closest("." + TABLE_SCROLL_CLASS)) return;
		const parent = table.parentNode;
		if (!parent) return;
		const box = document.createElement("div");
		box.className = TABLE_SCROLL_CLASS;
		// NOSONAR javascript:S7768 -- `table.before(box)` would be equivalent, but the Node test-harness DOM
		// shim (views-dom-shim.cjs) implements insertBefore/appendChild only, not `.before()`.
		parent.insertBefore(box, table); // NOSONAR javascript:S7768 -- the Node test-harness DOM shim implements insertBefore/appendChild only, not .before()
		box.appendChild(table);
		if (ctx?.dataTable?.columns) {
			try { ctx.dataTable.columns.adjust(); } catch (e) { /* not yet drawable */ } // NOSONAR javascript:S2486 -- best-effort resize; the table may not be drawable yet
		}
	}

	/**
	 * Paired teardown for {@link #ensureTableScroll}: removes the DT1 wrap and restores the {@code <table>}
	 * to the wrap's former parent, so a {@code destroy()} + reconstruct cannot leave the toolbar nested inside the
	 * overflow box.  No-op on the DT2 path (there is no JS-inserted wrap to remove).
	 */
	function unwrapTableScroll(table) {
		if (!table?.parentNode) return;
		const box = table.parentNode;
		if (!box.className || !(" " + box.className + " ").includes(" " + TABLE_SCROLL_CLASS + " ")) {
			return;
		}
		const grandparent = box.parentNode;
		if (!grandparent) return;
		// NOSONAR javascript:S7768 -- `box.before(table)` would be equivalent, but the Node test-harness DOM
		// shim (views-dom-shim.cjs) implements insertBefore/appendChild only, not `.before()`.
		grandparent.insertBefore(table, box); // NOSONAR javascript:S7768 -- the Node test-harness DOM shim implements insertBefore/appendChild only, not .before()
		box.remove();
	}

	/**
	 * Resolves the table-only scroll region for a11y stamping: the DT1 wrap or the DT2 flex layout cell (scoped —
	 * never a toolbar layout cell).  Returns {@code null} for a non-DOM test double or a bare table.
	 */
	function scrollRegionFor(table) {
		if (!table || typeof table.closest !== "function") return null;
		return table.closest("." + TABLE_SCROLL_CLASS)
			|| table.closest(".dt-layout-row.dt-layout-table > .dt-layout-cell")
			|| null;
	}

	/**
	 * The scroll region that belongs to {@code table} itself: {@link #scrollRegionFor}, unless another table sits between
	 * the two (a table nested in a detail panel lives inside its parent's region and must not restyle it).
	 */
	function ownScrollRegion(table) {
		const region = scrollRegionFor(table);
		if (!region) {
			return null;
		}
		for (let n = table.parentNode; n && n !== region; n = n.parentNode) {
			if (n.tagName === "TABLE") {
				return null;
			}
		}
		return region;
	}

	/**
	 * Resolves whether the sticky header applies to {@code table}, and with which explicit height.  An author value of
	 * {@code false} turns it off, {@code true} keeps the stylesheet default, and a length string sets the height.
	 * With no author value a top-level table is sticky and a nested one is not.  A malformed length is logged
	 * (E-JS-134) and the stylesheet default height is used.  Returns {@code {on, height}} where {@code height} is
	 * {@code null} unless the author gave a valid length.
	 */
	function resolveStickyHeader(table, ctx) {
		const v = ctx?.viewDef?.stickyHeader;
		if (v === false) {
			return { on: false, height: null };
		}
		if (typeof v === "string") {
			if (STICKY_LENGTH_RE.test(v)) {
				return { on: true, height: v };
			}
			console.warn("[juneau-views] " + STICKY_LENGTH_ERROR + ": stickyHeader '" + v + "' is not a length; using the default height");
			return { on: true, height: null };
		}
		if (v === true) {
			return { on: true, height: null };
		}
		return { on: !isNestedTable(table), height: null };
	}

	/**
	 * Marks the table's scroll region sticky (or clears the mark), so the stylesheet pins the header row while a long
	 * table scrolls vertically inside the region.  Only {@code setAttribute} and {@code style.setProperty} are used.
	 * Also arranges the scroll-to-top that follows a page, sort or search change (never a poll or live-row patch).
	 */
	function applyStickyHeader(table, ctx) {
		const region = ownScrollRegion(table);
		if (!region) {
			return;
		}
		const r = resolveStickyHeader(table, ctx);
		if (!r.on) {
			region.removeAttribute(STICKY_ATTR);
			region.style.removeProperty(STICKY_DEFAULT_HEIGHT_PROP);
			region.style.removeProperty("scroll-padding-top");
			return;
		}
		region.setAttribute(STICKY_ATTR, "true");
		if (r.height) {
			region.style.setProperty(STICKY_DEFAULT_HEIGHT_PROP, r.height);
		} else {
			region.style.removeProperty(STICKY_DEFAULT_HEIGHT_PROP);
		}
		const dt = ctx?.dataTable;
		if (dt && typeof dt.on === "function" && ctx._stickyResetFor !== dt) {
			ctx._stickyResetFor = dt;
			// DataTables also fires these events for a redraw that changed nothing the viewer chose (a live-row patch, a
			// poll), so each handler resets only when its own signature moved.
			const signature = function (kind) {
				try {
					if (kind === "order") {
						return JSON.stringify(dt.order());
					}
					if (kind === "page") {
						return String(dt.page());
					}
					// Column filters (the DSL expressions live outside DataTables) and ribbon options also change the rows shown.
					return JSON.stringify([dt.search(), dt.columns().search().toArray(), ctx._colExprs || null, ctx.activeState || null]);
				} catch (e) { return ""; } // NOSONAR javascript:S2486 -- an unreadable signature just means "changed"
			};
			const seen = { order: signature("order"), page: signature("page"), search: signature("search") };
			const resetOn = function (kind) {
				return function (e) {
					if (e?.target && e.target !== table) {
						return;
					}
					const now = signature(kind);
					if (now === seen[kind]) {
						return;
					}
					seen[kind] = now;
					if (region.getAttribute(STICKY_ATTR) === "true") {
						region.scrollTop = 0;
					}
				};
			};
			dt.on("page.dt", resetOn("page"));
			dt.on("order.dt", resetOn("order"));
			dt.on("search.dt", resetOn("search"));
		}
	}

	/** Keeps a focused control from sitting under the sticky header: scroll padding follows the header height. */
	function syncStickyScrollPadding(region, table) {
		if (region.getAttribute(STICKY_ATTR) !== "true") {
			return;
		}
		const thead = table.querySelector?.("thead");
		if (!thead) {
			return;
		}
		const h = thead.offsetHeight || thead.getBoundingClientRect?.().height || 0;
		region.style.setProperty("scroll-padding-top", h + "px");
	}

	// ------------------------------------------------------------------------------------------------------------
	// Keyboard grid: one tab stop per table, a roving cell cursor and the ARIA grid roles.  The key map and the
	// pure cell arithmetic live in juneau-grid.js (NS.grid); this section binds them to a DataTables DOM.  The cursor
	// is remembered as (row id, column key), never as a DOM node, so it survives every redraw.
	// ------------------------------------------------------------------------------------------------------------
	const GRID_CONTROL_SEL = "a, button, input, select, textarea, [role='button']";
	const GRID_TEXT_INPUT_TYPES = new Set(["checkbox", "radio", "button", "submit", "reset", "image", "file", "range", "color"]);

	/** True when the table opted in (the default) and the grid script is loaded. */
	function gridWanted(viewDef) {
		return !!NS.grid && typeof NS.grid.nextCell === "function" && viewDef?.keyboardGrid !== false;
	}

	function gridActive(ctx) {
		return ctx?._gridOn === true;
	}

	function gridElementChildren(node) {
		return Array.prototype.filter.call(node?.childNodes || [], function (c) { return c.nodeType === 1; });
	}

	/** Every cell of a row, collapsed ones included (their DOM position is their column position). */
	function gridAllCells(tr) {
		return gridElementChildren(tr).filter(function (c) { return c.tagName === "TD" || c.tagName === "TH"; });
	}

	function gridCells(tr) {
		return gridElementChildren(tr).filter(function (c) {
			return (c.tagName === "TD" || c.tagName === "TH") && !c.classList.contains(COL_COLLAPSED);
		});
	}

	/** A detail child row or the empty-table row: one cell spanning the table.  Not part of the navigable grid. */
	function gridIsSpanRow(tr) {
		const cells = gridElementChildren(tr);
		return cells.length === 1 && cells[0].hasAttribute?.("colspan") === true;
	}

	/** A row-group header: one spanning cell holding the toggle (and select) buttons.  Navigable, unlike a detail child row. */
	function gridIsGroupRow(tr) {
		return gridIsSpanRow(tr) && tr.classList?.contains(GROUP_ROW_CLASS) === true;
	}

	function gridCellKind(cell) {
		const cl = cell.classList;
		if (cl.contains("juneau-view-detail-control") || cl.contains("juneau-view-detail-th")) {
			return "detail";
		}
		if (cl.contains("juneau-view-select-cell") || cl.contains("juneau-view-select-th")) {
			return "select";
		}
		if (cl.contains("juneau-view-actions-cell") || cl.contains("juneau-view-actions-th")) {
			return "actions";
		}
		return "data";
	}

	function gridColKey(th, pos, ctx) {
		const kind = gridCellKind(th);
		if (kind !== "data") {
			return "__" + kind;
		}
		const di = th.getAttribute("data-dt-column"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		const def = di == null ? null : ctx?.optsColumns?.[Number(di)];
		if (def?.data != null && typeof def.data !== "object") {
			return String(def.data);
		}
		return "#" + pos;
	}

	/** The table's own header rows, navigable body rows and detail child rows, plus its column keys. */
	function gridModel(table, ctx) {
		const head = [], body = [], spans = [];
		const hiddenBefore = new Map();
		let hidden = 0;
		ownNodes(table, table, "tr").forEach(function (tr) {
			const tag = tr.parentNode?.tagName;
			if (tag === "THEAD") { head.push(tr); return; }
			if (tag !== "TBODY") {
				return;
			}
			// A row a collapsed group hides is not part of the grid, and the rows after it count it in their row index.
			if (tr.hasAttribute?.(GROUP_HIDE_ATTR)) {
				if (!gridIsSpanRow(tr)) {
					hidden++;
				}
				return;
			}
			hiddenBefore.set(tr, hidden);
			(gridIsSpanRow(tr) && !gridIsGroupRow(tr) ? spans : body).push(tr);
		});
		const colKeys = head.length ? gridCells(head[0]).map(function (th, i) { return gridColKey(th, i, ctx); }) : [];
		return { head: head, body: body, spans: spans, all: head.concat(body), colKeys: colKeys, hiddenBefore: hiddenBefore };
	}

	function gridRowKey(model, tr) {
		const h = model.head.indexOf(tr);
		if (h >= 0) {
			return "h" + h;
		}
		if (gridIsGroupRow(tr)) {
			return "g" + tr.getAttribute("data-juneau-group-level") + ":" + tr.getAttribute("data-juneau-group-key"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		}
		return tr.getAttribute(ROW_ID_ATTR) || "p" + model.body.indexOf(tr);
	}

	function gridNewState() {
		return { rowKey: null, colKey: null, rowPos: 0, colPos: 0, cell: null, anchor: null, rangeKeys: null,
			pendingFocus: false, hadFocus: false, announcePage: false, cellMode: null, busy: 0, placed: false };
	}

	/** The (row, column) the remembered cursor now points at, falling back to the nearest surviving cell. */
	function gridResolve(model, g) { // NOSONAR javascript:S3776 - one resolution over every grid source
		if (!model.all.length) {
			return null;
		}
		let r = -1;
		if (g.rowKey != null) {
			for (let i = 0; i < model.all.length && r < 0; i++) {
				if (gridRowKey(model, model.all[i]) === g.rowKey) {
					r = i;
				}
			}
		}
		// A row that is gone keeps its position on the page (clamped to the surviving rows) and its column; a page
		// change (no row key) lands on the first body row.
		const lostRow = r < 0 && g.rowKey != null;
		if (r < 0) {
			if (!model.body.length) {
				r = 0;
			} else if (lostRow && !/^h\d+$/.test(g.rowKey)) {
				r = model.head.length + Math.min(Math.max(g.rowPos || 0, 0), model.body.length - 1);
			} else {
				r = model.head.length;
			}
		}
		const cells = gridCells(model.all[r]);
		if (!cells.length) {
			return null;
		}
		let c = g.colKey == null ? -1 : model.colKeys.indexOf(g.colKey);
		if (c < 0) {
			c = g.colKey == null ? 0 : Math.min(Math.max(g.colPos || 0, 0), cells.length - 1);
		}
		c = Math.min(c, cells.length - 1);
		return { r: r, c: c, tr: model.all[r], cell: cells[c] };
	}

	function gridControlsIn(cell) {
		return Array.prototype.filter.call(cell.querySelectorAll(GRID_CONTROL_SEL), function (n) {
			if (n.disabled === true || n.hidden === true || n.getAttribute("aria-disabled") === "true") {
				return false;
			}
			return !(n.tagName === "INPUT" && n.getAttribute("type") === "hidden");
		});
	}

	/** Gives each cell tabindex -1 (the cursor cell 0) and takes the controls inside cells out of the tab order. */
	function gridStamp(table, ctx) {
		const g = ctx._grid;
		const model = gridModel(table, ctx);
		const cur = gridResolve(model, g);
		model.all.forEach(function (tr) {
			gridCells(tr).forEach(function (cell) {
				cell.setAttribute("tabindex", cur && cell === cur.cell ? "0" : "-1");
				Array.prototype.forEach.call(cell.querySelectorAll(GRID_CONTROL_SEL + ", [tabindex]"), function (n) {
					if (n.getAttribute("tabindex") !== "-1") {
						n.setAttribute("tabindex", "-1");
					}
				});
			});
		});
		if (cur) {
			g.cell = cur.cell;
			// With no body rows the cursor sits on a header only by default; remember no row so the first body row
			// takes it once data arrives (unless the user put the cursor on the header themselves).
			const autoHeader = !g.placed && !model.body.length;
			g.rowKey = autoHeader ? null : gridRowKey(model, cur.tr);
			// A group header has one spanning cell: the cursor keeps the column it had for the rows around it.
			if (!gridIsGroupRow(cur.tr)) {
				g.colKey = model.colKeys[cur.c] ?? null;
				g.colPos = cur.c;
			}
			g.rowPos = Math.max(0, cur.r - model.head.length);
		}
		return model;
	}

	function gridPageInfo(ctx) {
		try { return ctx.dataTable?.page?.info?.() || null; } catch (e) { return null; } // NOSONAR javascript:S2486 -- a table mid-teardown has no page info; callers treat null as unknown
	}

	function gridSyncSelected(table, ctx, model) {
		const m = model || gridModel(table, ctx);
		if (!ctx.selectionState) {
			return;
		}
		m.body.forEach(function (tr) {
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			if (cb) {
				tr.setAttribute("aria-selected", cb.checked ? "true" : "false");
			} else {
				tr.removeAttribute("aria-selected");
			}
		});
	}

	/**
	 * Gives the grid an accessible name when the page did not: the view title, else the title of the card it sits in.
	 * A name the page set itself (label, labelledby or caption) is never replaced.
	 */
	function gridNameTable(table, ctx) {
		const own = table.getAttribute("data-juneau-grid-name") === "1"; // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		if (!own && (table.getAttribute("aria-label") || table.getAttribute("aria-labelledby")
				|| gridElementChildren(table).some(function (c) { return c.tagName === "CAPTION"; }))) {
			return;
		}
		let name = ctx.viewDef?.title ? String(ctx.viewDef.title).trim() : "";
		for (let n = table.parentNode; !name && n?.nodeType === 1; n = n.parentNode) {
			if (!n.classList?.contains("jc-card")) {
				continue;
			}
			name = n.querySelector(".jc-card-title")?.textContent.trim() || "";
			break;
		}
		if (!name) {
			return;
		}
		table.setAttribute("aria-label", name);
		table.setAttribute("data-juneau-grid-name", "1"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
	}

	/** Roles and counts of the ARIA grid (applied only while the keyboard grid is on). */
	function gridApplyAria(table, ctx, model) {
		const info = gridPageInfo(ctx);
		const headRows = model.head.length;
		const filtered = info && typeof info.recordsDisplay === "number" ? info.recordsDisplay : -1;
		const base = info && typeof info.start === "number" ? info.start : 0;
		const defs = ctx.optsColumns;
		// Count every header cell, collapsed ones included, so aria-colcount / aria-colindex name real column positions.
		const domCols = model.head.length ? gridAllCells(model.head[0]).length : model.colKeys.length;
		let colTotal = domCols;
		let colMap = null;
		if (Array.isArray(defs) && defs.some(function (d) { return d?.visible === false; })) {
			const visible = [];
			defs.forEach(function (d, i) { if (d?.visible !== false) visible.push(i); });
			if (visible.length === domCols) { colMap = visible; colTotal = defs.length; }
		}
		const indexed = !!colMap || domCols !== model.colKeys.length;
		gridNameTable(table, ctx);
		table.setAttribute("role", "grid");
		table.setAttribute("aria-rowcount", filtered < 0 ? "-1" : String(filtered + headRows));
		table.setAttribute("aria-colcount", String(colTotal));
		if (ctx.selectionState) {
			table.setAttribute("aria-multiselectable", "true");
		}
		let dataRow = 0;
		model.all.forEach(function (tr, r) {
			const isHead = r < headRows;
			tr.setAttribute("role", "row");
			if (!isHead && gridIsGroupRow(tr)) {
				// A group header is a row of the grid but not a record: it takes no row number and spans every column.
				tr.removeAttribute("aria-rowindex");
				gridAllCells(tr).forEach(function (cell) {
					cell.setAttribute("role", "gridcell");
					cell.setAttribute("aria-colspan", String(colTotal));
					cell.removeAttribute("aria-colindex");
				});
				return;
			}
			tr.setAttribute("aria-rowindex", String(isHead ? r + 1 : headRows + base + dataRow + (model.hiddenBefore?.get(tr) ?? 0) + 1));
			if (!isHead) {
				dataRow++;
			}
			gridAllCells(tr).forEach(function (cell, c) {
				if (cell.classList.contains(COL_COLLAPSED)) {
					return;
				}
				cell.setAttribute("role", isHead ? "columnheader" : "gridcell");
				if (indexed) {
					cell.setAttribute("aria-colindex", String((colMap ? colMap[c] : c) + 1));
				} else {
					cell.removeAttribute("aria-colindex");
				}
			});
		});
		model.spans.forEach(function (tr) {
			tr.setAttribute("role", "row");
			gridCells(tr).forEach(function (cell) {
				cell.setAttribute("role", "gridcell");
				cell.setAttribute("aria-colspan", String(colTotal));
			});
		});
		gridSyncSelected(table, ctx, model);
	}

	/** True when keyboard focus is nowhere in particular (or still in this grid), so a redraw may hand it back to the cursor. */
	function gridFocusFree(table) {
		const a = typeof document === "undefined" ? null : document.activeElement;
		if (!a || a === document.body || a === table) {
			return true;
		}
		if (typeof document.contains === "function" && !document.contains(a)) {
			return true; // the focused node was replaced by the redraw
		}
		return !!gridOwnCell(table, a);
	}

	/** Re-stamps the tab order and the ARIA grid after a draw, restoring focus when the redraw took it away. */
	function gridRefresh(table, ctx) {
		if (!gridActive(ctx)) {
			return;
		}
		ctx._grid = ctx._grid || gridNewState();
		const g = ctx._grid;
		const model = gridStamp(table, ctx);
		gridApplyAria(table, ctx, model);
		if (!g.busy) {
			table.removeAttribute("aria-busy");
		}
		if ((g.pendingFocus || g.hadFocus) && gridFocusFree(table) && g.cell && typeof g.cell.focus === "function") {
			g.cell.focus();
		}
		if (g.announcePage) {
			const info = gridPageInfo(ctx);
			if (info) {
				announce(table, ANNOUNCE.pageOf(info.page + 1, info.pages));
			}
		}
		g.pendingFocus = false;
		g.hadFocus = false;
		g.announcePage = false;
	}

	/** The navigable cell {@code node} sits in (or is), or null for anything in a detail panel or a nested table. */
	function gridOwnCell(table, node) {
		for (let n = node; n && n !== table; n = n.parentNode) {
			if (n.tagName !== "TD" && n.tagName !== "TH") {
				continue;
			}
			const tr = n.parentNode;
			const section = tr?.parentNode;
			if (section?.parentNode === table && (section.tagName === "THEAD" || section.tagName === "TBODY") && (!gridIsSpanRow(tr) || gridIsGroupRow(tr))) {
				return n;
			}
		}
		return null;
	}

	function gridCellPos(model, cell) {
		const r = model.all.indexOf(cell.parentNode);
		if (r < 0) {
			return null;
		}
		return { r: r, c: gridCells(cell.parentNode).indexOf(cell) };
	}

	/** Moves the roving cursor to {@code cell}; with {@code focus} also moves keyboard focus and scrolls it into view. */
	function gridSetCursor(table, ctx, cell, focus) {
		const g = ctx._grid;
		const model = gridModel(table, ctx);
		const pos = gridCellPos(model, cell);
		if (!pos) {
			return;
		}
		g.rowKey = gridRowKey(model, model.all[pos.r]);
		g.rowPos = Math.max(0, pos.r - model.head.length);
		if (!gridIsGroupRow(model.all[pos.r])) {
			g.colKey = model.colKeys[pos.c] ?? null;
			g.colPos = pos.c;
		}
		if (g.cell && g.cell !== cell) {
			g.cell.setAttribute("tabindex", "-1");
		}
		cell.setAttribute("tabindex", "0");
		g.cell = cell;
		g.placed = true;
		if (!focus) {
			return;
		}
		cell.focus();
		if (typeof cell.scrollIntoView === "function") {
			cell.scrollIntoView({ block: "nearest", inline: "nearest" });
		}
	}

	function gridIsTextEntry(t) {
		if (!t) {
			return false;
		}
		if (t.isContentEditable === true) {
			return true;
		}
		if (t.tagName === "TEXTAREA" || t.tagName === "SELECT") {
			return true;
		}
		return t.tagName === "INPUT" && !GRID_TEXT_INPUT_TYPES.has((t.getAttribute("type") || "text").toLowerCase());
	}

	function gridFireChange(cb) {
		const Ev = window.Event || window.MouseEvent;
		cb.dispatchEvent(new Ev("change", { bubbles: true }));
	}

	function gridSetChecked(cb, on) {
		if (!cb || cb.disabled === true || cb.checked === on) {
			return false;
		}
		cb.checked = on;
		gridFireChange(cb);
		return true;
	}

	function gridSearchInput(table) {
		const wrapper = findViewWrapper(table);
		const box = wrapper?.querySelector ? wrapper.querySelector(".dt-search, .dataTables_filter") : null;
		return box ? box.querySelector("input") : null;
	}

	/** Pages the table; the draw hook then lands the cursor on the first body row, same column, and announces it. */
	function gridChangePage(_table, ctx, dir) {
		const info = gridPageInfo(ctx);
		if (!info || info.pages <= 1) {
			return;
		}
		const target = dir === "next" ? info.page + 1 : info.page - 1;
		if (target < 0 || target >= info.pages) {
			return;
		}
		const g = ctx._grid;
		g.rowKey = null;
		g.rowPos = 0;
		g.anchor = null;
		g.rangeKeys = null;
		g.pendingFocus = true;
		g.announcePage = true;
		ctx.dataTable.page(target).draw("page");
	}

	function gridDescribe(_table, _ctx, model, pos, cell, shift) {
		const tr = model.all[pos.r];
		const header = pos.r < model.head.length;
		const pencil = header ? null : cell.querySelector("[data-juneau-edit]");
		return {
			header: header,
			kind: gridCellKind(cell),
			shift: shift,
			sortable: header && !!cell.querySelector(".dt-column-order"),
			controls: gridControlsIn(cell).length,
			editable: !!pencil && pencil.hidden !== true,
			hasDetail: !header && !!tr.querySelector(".juneau-view-detail-toggle"),
			ghost: !header && tr.classList.contains(ROW_GHOST_CLASS)
		};
	}

	function gridEnterCellMode(ctx, cell) {
		const controls = gridControlsIn(cell);
		if (!controls.length) {
			return false;
		}
		ctx._grid.cellMode = cell;
		controls[0].focus();
		return true;
	}

	/** Enter on a cell: the cell's one obvious action (see NS.grid.primaryAction). */
	function gridPrimary(table, ctx, model, pos, cell, shift) { // NOSONAR javascript:S3776 - one flat decision pass; splitting it would scatter the branches that read best together
		const tr = model.all[pos.r];
		if (gridIsGroupRow(tr)) {
			tr.querySelector("button.juneau-view-group-toggle")?.click();
			return;
		}
		const desc = gridDescribe(table, ctx, model, pos, cell, shift);
		const act = NS.grid.primaryAction(desc);
		if (act === "sort" || act === "sortAdd") {
			const span = cell.querySelector(".dt-column-order");
			const Ev = window.MouseEvent;
			if (span && Ev) {
				span.dispatchEvent(new Ev("click", { bubbles: true, cancelable: true, shiftKey: act === "sortAdd" }));
			}
		} else if (act === "selectAll" || act === "select") {
			const cb = cell.querySelector(act === "selectAll" ? ".juneau-view-select-all-checkbox" : ".juneau-view-select-checkbox");
			if (cb) {
				gridSetChecked(cb, !cb.checked);
			}
		} else if (act === "detail") {
			tr.querySelector(".juneau-view-detail-toggle")?.click();
		} else if (act === "actions") {
			tr.querySelector(".juneau-view-action-trigger")?.click();
		} else if (act === "control") {
			gridControlsIn(cell)[0]?.click();
		} else if (act === "edit") {
			cell.querySelector("[data-juneau-edit]")?.click();
		} else if (desc.controls > 1) {
			gridEnterCellMode(ctx, cell);
		}
	}

	/** Space / Shift+Space / Shift+Arrow on a body row: toggle the row, or grow a page-scoped range from the anchor. */
	function gridSelect(_table, ctx, model, pos, cell, toR) {
		const g = ctx._grid;
		const headRows = model.head.length;
		if (pos.r < headRows) {
			const all = cell.querySelector(".juneau-view-select-all-checkbox");
			if (!all) {
				return false;
			}
			gridSetChecked(all, !all.checked);
			return true;
		}
		const tr = model.all[pos.r];
		const cb = tr.querySelector(".juneau-view-select-checkbox");
		if (!cb) {
			return false;
		}
		if (toR == null) {
			gridSetChecked(cb, !cb.checked);
			g.anchor = gridRowKey(model, tr);
			g.rangeKeys = null;
			return true;
		}
		if (g.anchor == null) {
			g.anchor = gridRowKey(model, tr);
		}
		let from = model.body.findIndex(function (b) { return gridRowKey(model, b) === g.anchor; });
		if (from < 0) {
			from = pos.r - headRows;
		}
		const idxs = NS.grid.rangeBetween(from, toR - headRows);
		const next = new Set(idxs.map(function (i) { return gridRowKey(model, model.body[i]); }));
		const tracked = g.rangeKeys || new Set();
		model.body.forEach(function (b) {
			const k = gridRowKey(model, b);
			if (tracked.has(k) && !next.has(k)) {
				gridSetChecked(b.querySelector(".juneau-view-select-checkbox"), false);
				tracked.delete(k);
			}
		});
		idxs.forEach(function (i) {
			const rb = model.body[i].querySelector(".juneau-view-select-checkbox");
			if (rb && !rb.checked && gridSetChecked(rb, true)) {
				tracked.add(gridRowKey(model, model.body[i]));
			}
		});
		g.rangeKeys = tracked;
		return true;
	}

	/** A click on a row checkbox: remember it as the range anchor, or with Shift select every row from the anchor to it. */
	function gridCheckboxClick(table, ctx, e) {
		const cb = e.target;
		if (!cb?.classList?.contains("juneau-view-select-checkbox")) {
			return;
		}
		const g = ctx._grid;
		const model = gridModel(table, ctx);
		const tr = gridOwnCell(table, cb)?.parentNode;
		const to = model.body.indexOf(tr);
		if (to < 0) {
			return;
		}
		const from = e.shiftKey && g.anchor != null ? model.body.findIndex(function (b) { return gridRowKey(model, b) === g.anchor; }) : -1;
		if (from < 0) {
			g.anchor = gridRowKey(model, tr);
			g.rangeKeys = null;
			return;
		}
		NS.grid.rangeBetween(from, to).forEach(function (i) {
			gridSetChecked(model.body[i].querySelector(".juneau-view-select-checkbox"), cb.checked);
		});
	}

	function gridHelpFeatures(table, ctx) {
		const info = gridPageInfo(ctx);
		return { paging: info?.pages > 1, selection: !!ctx.selectionState, search: !!gridSearchInput(table) };
	}

	/** The "?" overlay: the key map, filtered to what this table can do.  Text only; closed with Escape or Close. */
	function gridShowHelp(table, ctx, cell) {
		const features = gridHelpFeatures(table, ctx);
		const backdrop = document.createElement("div");
		backdrop.className = "juneau-view-dialog-backdrop juneau-view-grid-help-backdrop";
		const dlg = document.createElement("div");
		dlg.className = "juneau-view-dialog juneau-view-grid-help";
		dlg.setAttribute("role", "dialog");
		dlg.setAttribute("aria-modal", "true");
		dlg.setAttribute("aria-label", ANNOUNCE.gridHelpTitle);
		const header = document.createElement("div");
		header.className = "juneau-view-dialog-header";
		const title = document.createElement("h2");
		title.className = "juneau-view-dialog-title";
		title.textContent = ANNOUNCE.gridHelpTitle;
		header.appendChild(title);
		const list = document.createElement("dl");
		list.className = "juneau-view-grid-help-list";
		NS.grid.KEYMAP.forEach(function (entry) {
			if (entry.needs && !features[entry.needs]) {
				return;
			}
			const dt = document.createElement("dt");
			dt.textContent = entry.keys.join(" / ");
			const dd = document.createElement("dd");
			dd.textContent = entry.label;
			list.appendChild(dt);
			list.appendChild(dd);
		});
		const close = document.createElement("button");
		close.type = "button";
		close.className = "juneau-view-grid-help-close";
		close.textContent = ANNOUNCE.gridHelpClose;
		close.addEventListener("click", function () { popLayer(backdrop); });
		dlg.appendChild(header);
		dlg.appendChild(list);
		dlg.appendChild(close);
		backdrop.appendChild(dlg);
		pushLayer(backdrop, { kind: "dialog", trapFocus: true, lightDismiss: true, returnFocusTo: cell });
	}

	/** Keys pressed while a control inside a cell has focus ("cell mode"): Escape leaves it, Tab cycles several. */
	function gridControlKeydown(_table, ctx, cell, target, e) {
		if (e.key === "Escape") {
			e.preventDefault();
			ctx._grid.cellMode = null;
			cell.focus();
			return;
		}
		if (e.key !== "Tab") {
			return;
		}
		// Tab cycles inside the cell only while cell mode (Enter or F2 on a multi-control cell) is on, so a
		// pointer-focused control never traps keyboard focus.
		if (ctx._grid.cellMode !== cell) {
			return;
		}
		const controls = gridControlsIn(cell);
		const i = controls.indexOf(target);
		if (controls.length < 2 || i < 0) {
			return;
		}
		e.preventDefault();
		controls[(i + (e.shiftKey ? controls.length - 1 : 1)) % controls.length].focus();
	}

	/** Escape inside a detail panel returns focus to the row's cursor cell. */
	function gridPanelKeydown(table, ctx, target, e) {
		if (e.key !== "Escape" || popupLayerStack.length) {
			return;
		}
		let tr = null;
		for (let n = target; n && n !== table; n = n.parentNode) {
			if (n.tagName === "TR" && n.parentNode?.parentNode === table && n.parentNode.tagName === "TBODY" && gridIsSpanRow(n) && !gridIsGroupRow(n)) { tr = n; break; }
		}
		if (!tr) {
			return;
		}
		let prev = tr.previousSibling;
		while (prev && prev.nodeType !== 1) {
			prev = prev.previousSibling;
		}
		if (!prev) {
			return;
		}
		const cells = gridCells(prev);
		const cell = cells[Math.min(ctx._grid.colPos || 0, cells.length - 1)];
		if (!cell) {
			return;
		}
		e.preventDefault();
		gridSetCursor(table, ctx, cell, true);
	}

	function gridCellKeydown(table, ctx, cell, e) { // NOSONAR javascript:S3776 - one key-dispatch table; splitting it would scatter the key map
		const g = ctx._grid;
		const model = gridModel(table, ctx);
		const pos = gridCellPos(model, cell);
		if (!pos) {
			return;
		}
		// A group header's one cell stands in for the remembered column, so moving off it keeps the column.
		if (gridIsGroupRow(model.all[pos.r])) {
			pos.c = Math.min(Math.max(g.colPos || 0, 0), Math.max(model.colKeys.length - 1, 0));
		}
		const mods = { ctrl: !!e.ctrlKey, meta: !!e.metaKey, alt: !!e.altKey, shift: !!e.shiftKey };
		const plain = !mods.ctrl && !mods.meta && !mods.alt;
		const headRows = model.head.length;
		if (plain && e.key === "?") { e.preventDefault(); gridShowHelp(table, ctx, cell); return; }
		if (plain && e.key === "/") {
			const input = gridSearchInput(table);
			if (!input) {
				return;
			}
			e.preventDefault();
			input.focus();
			return;
		}
		if (plain && e.key === "F2") { if (gridEnterCellMode(ctx, cell)) { e.preventDefault(); } return; }
		if (plain && e.key === "Enter") { e.preventDefault(); gridPrimary(table, ctx, model, pos, cell, mods.shift); return; }
		const isSpace = e.key === " " || e.key === "Spacebar";
		if (plain && isSpace && pos.r < headRows && gridCellKind(cell) === "data" && cell.querySelector(".dt-column-order")) {
			// Space on a sortable column header sorts (Shift+Space adds the column), the same as Enter.
			e.preventDefault();
			gridPrimary(table, ctx, model, pos, cell, mods.shift);
			return;
		}
		if (plain && isSpace && ctx.selectionState) {
			const toR = mods.shift && pos.r >= headRows ? pos.r : null;
			if (gridSelect(table, ctx, model, pos, cell, toR)) {
				e.preventDefault();
			}
			return;
		}
		if (plain && mods.shift && (e.key === "ArrowDown" || e.key === "ArrowUp") && ctx.selectionState && pos.r >= headRows) {
			const toR = pos.r + (e.key === "ArrowDown" ? 1 : -1);
			if (toR < headRows || toR >= model.all.length) { e.preventDefault(); return; }
			e.preventDefault();
			if (g.anchor == null) {
				g.anchor = gridRowKey(model, model.all[pos.r]);
			}
			gridSelect(table, ctx, model, pos, cell, toR);
			gridSetCursor(table, ctx, gridCells(model.all[toR])[Math.min(pos.c, gridCells(model.all[toR]).length - 1)], true);
			return;
		}
		const info = gridPageInfo(ctx);
		if ((e.key === "PageUp" || e.key === "PageDown") && !(info?.pages > 1)) { // NOSONAR javascript:S1940 - the opposite operator differs when info or pages is missing; the negation keeps those cases returning early
			return;
		}
		const nx = NS.grid.nextCell(e.key, mods, pos, { rows: model.all.length, cols: model.colKeys.length, headerRows: headRows });
		if (!nx) {
			return;
		}
		e.preventDefault();
		if (nx.page) { gridChangePage(table, ctx, nx.page); return; }
		const cells = gridCells(model.all[nx.r]);
		const target = cells[Math.min(nx.c, cells.length - 1)];
		if (target) {
			gridSetCursor(table, ctx, target, true);
		}
	}

	function gridOnKeydown(table, e) {
		const ctx = table.__juneauGridCtx;
		if (!gridActive(ctx) || !isOwnTableEvent(table, e) || e.defaultPrevented) {
			return;
		}
		const t = e.target;
		if (gridIsTextEntry(t)) {
			return;
		}
		const cell = gridOwnCell(table, t);
		if (!cell) { gridPanelKeydown(table, ctx, t, e); return; }
		if (t !== cell) { gridControlKeydown(table, ctx, cell, t, e); return; }
		gridCellKeydown(table, ctx, cell, e);
	}

	/**
	 * Turns the keyboard grid on for a freshly built table: records the opt-in on {@code ctx} BEFORE the scroll region
	 * recheck runs (so it skips its tab stop), installs the table listeners once (capture phase, ahead of the header
	 * sort handlers) and the per-DataTable draw hooks, then stamps the grid.
	 */
	function bindKeyboardGrid(table, ctx) {
		ctx._gridOn = gridWanted(ctx.viewDef);
		table.__juneauGridCtx = ctx;
		if (!ctx._gridOn) {
			return;
		}
		ctx._grid = ctx._grid || gridNewState();
		if (!table.__juneauGridBound) {
			table.__juneauGridBound = true;
			table.addEventListener("keydown", function (e) { gridOnKeydown(table, e); }, true);
			table.addEventListener("focusin", function (e) {
				const c = table.__juneauGridCtx;
				if (!gridActive(c) || !isOwnTableEvent(table, e)) {
					return;
				}
				const cell = gridOwnCell(table, e.target);
				if (cell && cell !== c._grid.cell) {
					gridSetCursor(table, c, cell, false);
				}
				if (c._grid.cellMode && (e.target === cell || cell !== c._grid.cellMode)) {
					c._grid.cellMode = null;
				}
			});
			table.addEventListener("focusout", function (e) {
				const c = table.__juneauGridCtx;
				if (!gridActive(c) || !c._grid.cellMode) {
					return;
				}
				const to = e.relatedTarget;
				if (!to || !table.contains(to)) {
					c._grid.cellMode = null;
				}
			});
			table.addEventListener("click", function (e) {
				const c = table.__juneauGridCtx;
				if (gridActive(c) && c.selectionState && isOwnTableEvent(table, e)) {
					gridCheckboxClick(table, c, e);
				}
			});
			table.addEventListener("change", function (e) {
				const c = table.__juneauGridCtx;
				if (!gridActive(c) || !isOwnTableEvent(table, e) || !c.selectionState) {
					return;
				}
				gridSyncSelected(table, c);
			});
		}
		const dt = ctx.dataTable;
		if (dt && typeof dt.on === "function") {
			const busy = function (e) { if (!e || e.target === table) table.setAttribute("aria-busy", "true"); };
			dt.on("preDraw.dt preXhr.dt", busy);
			// A request in flight keeps the table busy even if another redraw (a live row patch) finishes first.
			dt.on("preXhr.dt", function (e) { if (!e || e.target === table) ctx._grid.busy++; });
			dt.on("xhr.dt", function (e) { if (!e || e.target === table) ctx._grid.busy = Math.max(0, ctx._grid.busy - 1); });
			dt.on("error.dt dt-error.dt", function (e) {
				if (e && e.target !== table) {
					return;
				}
				ctx._grid.busy = 0;
				table.removeAttribute("aria-busy");
			});
			dt.on("preDraw.dt", function (e) {
				if (e && e.target !== table) {
					return;
				}
				const a = typeof document === "undefined" ? null : document.activeElement;
				ctx._grid.hadFocus = !!a && a !== table && !!gridOwnCell(table, a);
			});
			dt.on("draw.dt", function (e) { if (!e || e.target === table) gridRefresh(table, ctx); });
		}
		gridRefresh(table, ctx);
	}

	/**
	 * Keyboard-reachable scroll region ONLY when it actually overflows (WCAG 2.1.1).  When
	 * {@code scrollWidth > clientWidth} or {@code scrollHeight > clientHeight} the region gets {@code tabindex="0"} +
	 * a generic Juneau-vocabulary label (horizontal-only keeps the horizontal wording, anything vertical says
	 * "scrollable"); otherwise both are removed (an unconditional tab stop on a non-overflowing table is a false
	 * "scrollable" announcement, and a focus ring can inflate {@code documentElement.scrollWidth}).  A
	 * {@code ResizeObserver} keeps it honest and also tracks the header height for the sticky scroll padding; the
	 * observer is stored on {@code ctx} so {@code teardownTable} can disconnect it.  The sticky mark is applied first.
	 */
	function applyScrollRegionA11y(table, ctx) {
		const region = ownScrollRegion(table);
		if (!region) {
			return;
		}
		applyStickyHeader(table, ctx);
		const recheck = function () {
			const wide = (region.scrollWidth || 0) > (region.clientWidth || 0) + 1;
			const tall = (region.scrollHeight || 0) > (region.clientHeight || 0) + 1;
			if (wide || tall) {
				// With the keyboard grid on, the grid is the table's single tab stop; the region keeps only its label.
				if (ctx?._gridOn) {
					region.removeAttribute("tabindex");
				} else if (!region.getAttribute("tabindex")) {
					region.setAttribute("tabindex", "0");
				}
				region.setAttribute("aria-label", tall ? TABLE_SCROLL_LABEL_ANY() : TABLE_SCROLL_LABEL());
			} else {
				region.removeAttribute("tabindex");
				region.removeAttribute("aria-label");
			}
			syncStickyScrollPadding(region, table);
		};
		recheck();
		if (ctx?._scrollRegionObserver) {
			try { ctx._scrollRegionObserver.disconnect(); } catch (e) { /* already gone */ } // NOSONAR javascript:S2486 -- best-effort cleanup; the observer may already be gone
			ctx._scrollRegionObserver = null;
		}
		if (typeof window.ResizeObserver === "function") {
			try {
				const ro = new window.ResizeObserver(recheck);
				ro.observe(region);
				const thead = table.querySelector?.("thead");
				if (thead) {
					ro.observe(thead);
				}
				if (ctx) {
					ctx._scrollRegionObserver = ro;
				}
			} catch (e) { /* observer unavailable — the one-shot recheck above still ran */ } // NOSONAR javascript:S2486 -- documented best-effort fallback; the one-shot recheck already ran
		}
	}

	// ---------------------------------------------------------------------------------------------------------
	// Column layout: freeze, resize and responsive collapse.  The arithmetic lives in the pure juneau-colayout.js
	// module; this section only measures the table, applies the result and persists the widths.  A pass reads
	// first and writes second so a pass never forces more than one layout.
	// ---------------------------------------------------------------------------------------------------------

	const COL_COLLAPSED = "juneau-col-collapsed";
	const COL_FROZEN = "juneau-col-frozen";
	const COL_HANDLE = "juneau-col-resize-handle";
	const COL_RESIZING = "juneau-col-resizing";
	const FOLD_BLOCK = "juneau-view-folded";
	const FOLD_HOST = "juneau-view-fold-host";
	const DETAIL_OPEN_CLASS = "juneau-view-detail-open";
	const COL_FIXED_ATTR = "data-juneau-fixed";
	const COL_FROZEN_ATTR = "data-juneau-frozen";
	const COL_GROUP_ATTR = "data-juneau-colgroup";
	const COL_SAVE_MS = 250;
	const COL_SAMPLE_ROWS = 50;
	const COL_SYNTH_PX = 28;

	/** True when a responsive table without an authored detail template needs its own fold control column. */
	function wantsFoldControl(viewDef) {
		return viewDef?.responsive === true;
	}

	/** The visible DataTables columns in display order, each with its key, kind, header cell and catalog entry. */
	function layoutModel(_table, ctx) {
		const dt = ctx.dataTable;
		const catalog = {};
		(ctx.effectiveColumns || ctx.viewDef?.columns || []).forEach(function (c) {
			if (c?.data != null) {
				catalog[c.data] = c;
			}
		});
		const out = [];
		(ctx.optsColumns || []).forEach(function (def, i) {
			let visible = def.visible !== false;
			let th = null;
			try {
				const col = dt.column(i);
				visible = col.visible();
				th = col.header();
			} catch (e) { /* a column mid-rebuild reports nothing */ } // NOSONAR javascript:S2486 -- best-effort read of a table that may be mid-rebuild
			if (!visible) {
				return;
			}
			const kind = def._juneau || "data";
			let key = "__" + kind;
			if (kind === "data") {
				key = typeof def.data === "string" ? def.data : null;
			}
			out.push({ idx: i, kind: kind, key: key, th: th, def: kind === "data" && key != null ? (catalog[key] || {}) : {}, shown: true, rendered: 0 });
		});
		return out;
	}

	/** The table's own header and body rows (detail child rows and the empty-table row are not part of the grid). */
	function layoutRows(table) {
		const head = [], body = [];
		ownNodes(table, table, "tr").forEach(function (tr) {
			const tag = tr.parentNode?.tagName;
			if (gridIsSpanRow(tr)) {
				return;
			}
			if (tag === "THEAD" || tag === "TFOOT") {
				head.push(tr);
			} else if (tag === "TBODY") {
				body.push(tr);
			}
		});
		return { head: head, body: body };
	}

	/** Every cell of a row, collapsed ones included (position in the row is the column position). */
	function layoutCells(tr) {
		return gridElementChildren(tr).filter(function (c) { return c.tagName === "TD" || c.tagName === "TH"; });
	}

	function layoutMin(entry) {
		const n = Number(entry.def?.minWidth);
		return Number.isFinite(n) && n > 0 ? n : NS.colayout.DEFAULT_MIN_WIDTH;
	}

	function layoutMax(entry) {
		const n = Number(entry.def?.maxWidth);
		return Number.isFinite(n) && n > 0 ? n : null;
	}

	function layoutIsRtl(table) {
		try { return window.getComputedStyle(table).direction === "rtl"; } catch (e) { return false; } // NOSONAR javascript:S2486 -- direction is cosmetic; a table without a computed style is treated as left to right
	}

	function layoutColgroup(table) {
		return Array.prototype.find.call(table.childNodes || [], function (n) {
			return n.nodeType === 1 && n.tagName === "COLGROUP" && n.hasAttribute(COL_GROUP_ATTR); // NOSONAR javascript:S7761 - attribute API kept: the name is a shared constant also used by the setter, and .dataset would need a camelCase mapping of it
		}) || null;
	}

	/** Width of a column for planning: its fixed width once fixed, else its stored, authored or measured content width. */
	function layoutColWidth(st, key) {
		return st.vector?.[key] ?? st.widths[key] ?? st.base[key] ?? st.natural[key] ?? 0;
	}

	/**
	 * Installs the table's layout listeners once.  Called before {@code bindKeyboardGrid} so that a focused resize
	 * handle (or an Alt+Arrow on a header cell) is handled here and never reaches the grid's own key listener.
	 */
	function bindColumnLayoutListeners(table) {
		if (table.__juneauLayoutBound) {
			return;
		}
		table.__juneauLayoutBound = true;
		table.addEventListener("keydown", function (e) { layoutOnKeydown(table, e); }, true);
		table.addEventListener("click", function (e) { layoutOnClick(table, e); });
	}

	function initColumnLayout(table, ctx) { // NOSONAR javascript:S3776 - column layout orchestration is one cohesive sequence; splitting hurts readability
		teardownColumnLayout(table, ctx);
		const colayout = NS.colayout;
		const viewDef = ctx.viewDef || {};
		if (!colayout || !ctx.dataTable) {
			return;
		}
		const resize = viewDef.columnResize !== false;
		const responsive = viewDef.responsive === true;
		let saved = ctx._layoutDraft;
		ctx._layoutDraft = null;
		if (!saved) {
			const blob = NS.config?.readViewSettings?.(table)?.settings;
			if (blob) {
				saved = { widths: NS.config.normalizeWidths(blob.widths), frozen: NS.config.normalizeFrozen(blob.frozen) };
			}
		}
		const authoredFreeze = Number.isInteger(viewDef.freezeColumns) && viewDef.freezeColumns > 0 ? viewDef.freezeColumns : 0;
		const requested = saved?.frozen != null ? saved.frozen : authoredFreeze;
		const base = {};
		(ctx.effectiveColumns || viewDef.columns || []).forEach(function (c) {
			if (c && typeof c.data === "string" && Number.isFinite(Number(c.width)) && Number(c.width) > 0) {
				base[c.data] = Math.round(Number(c.width));
			}
		});
		const widths = resize && saved?.widths ? { ...saved.widths } : {};
		if (!resize && !responsive && !requested && !Object.keys(base).length) {
			return;
		}
		const st = ctx._layout = {
			resize: resize, responsive: responsive, requested: requested, widths: widths, base: base,
			fixed: false, vector: null, collapsed: [], natural: {}, model: null, busy: false,
			scheduled: 0, saveTimer: 0, drag: null, observer: null, onDraw: null
		};
		table.__juneauLayoutCtx = ctx;
		st.onDraw = function (e) {
			if (e && e.target !== table) {
				return;
			}
			layoutPass(table, ctx);
		};
		ctx.dataTable.on("draw.dt", st.onDraw);
		const region = scrollRegionFor(table);
		if (region && typeof window.ResizeObserver === "function") {
			try {
				st.observer = new window.ResizeObserver(function () { layoutSchedule(table, ctx); });
				st.observer.observe(region);
			} catch (e) { st.observer = null; } // NOSONAR javascript:S2486 -- without an observer the pass still runs on every draw
		}
		layoutPass(table, ctx);
	}

	function layoutSchedule(table, ctx) {
		const st = ctx._layout;
		if (!st || st.scheduled) {
			return;
		}
		const run = function () { st.scheduled = 0; layoutPass(table, ctx); };
		st.scheduled = typeof window.requestAnimationFrame === "function" ? window.requestAnimationFrame(run) : setTimeout(run, 0);
	}

	/** Applies a toggle to the cell at {@code p} of every row, and to the matching {@code <col>}. */
	function layoutEachCell(rows, p, fn) {
		rows.head.concat(rows.body).forEach(function (tr) {
			const cell = layoutCells(tr)[p];
			if (cell) {
				fn(cell);
			}
		});
	}

	function layoutPass(table, ctx) { // NOSONAR javascript:S3776 - one read pass then one write pass share local state
		const st = ctx._layout, colayout = NS.colayout;
		if (!st || !ctx.dataTable || st.busy || !table.isConnected) {
			return;
		}
		st.busy = true;
		try {
			const region = scrollRegionFor(table);
			const regionPx = region ? region.clientWidth : 0;
			const model = st.model = layoutModel(table, ctx);
			const rows = layoutRows(table);
			const sample = rows.body.slice(0, COL_SAMPLE_ROWS);
			const hasRows = sample.length > 0;
			const sampleCells = sample.map(layoutCells);
			let cap = Infinity;
			if (!st.fixed && sampleCells.length) {
				const probe = sampleCells[0].find(function (c) { return c.tagName === "TD"; });
				const mw = probe ? Number.parseFloat(window.getComputedStyle(probe).maxWidth) : Number.NaN;
				if (Number.isFinite(mw)) {
					cap = mw;
				}
			}
			// ---- read
			model.forEach(function (e, p) {
				e.shown = !e.th?.classList.contains(COL_COLLAPSED);
				e.rendered = e.shown && e.th ? e.th.getBoundingClientRect().width : 0;
				if (e.kind !== "data" || e.key == null || !e.shown || !e.th) {
					return;
				}
				let w = layoutIntrinsicWidth(e.th);
				sampleCells.forEach(function (cells) { if (cells[p]) w = Math.max(w, Math.min(layoutIntrinsicWidth(cells[p]), cap)); });
				if (w > 0) {
					st.natural[e.key] = Math.ceil(w);
				}
			});
			const dataEntries = model.filter(function (e) { return e.kind === "data" && e.key != null; });
			const stored = function (key) { return st.widths[key] ?? st.base[key]; };
			// ---- fix the layout (measure, then fix) once there is something to measure
			const wantFixed = st.requested > 0 || !!st.drag || dataEntries.some(function (e) { return stored(e.key) != null; });
			if (wantFixed && !st.fixed && hasRows) {
				layoutFix(table, st, model);
			}
			// ---- responsive plan
			let collapsed = st.collapsed;
			if (st.responsive && regionPx > 0 && hasRows) {
				const synth = model.filter(function (e) { return e.kind !== "data" && e.kind !== "fold" && e.shown; });
				const hasFold = model.some(function (e) { return e.kind === "fold"; });
				const reserved = synth.reduce(function (a, e) { return a + (st.vector?.[e.key] || e.rendered || COL_SYNTH_PX); }, hasFold ? COL_SYNTH_PX : 0);
				const widths = {};
				dataEntries.forEach(function (e) { widths[e.key] = layoutColWidth(st, e.key); });
				const frozenKeys = dataEntries.slice(0, Math.max(0, st.requested)).map(function (e) { return e.key; });
				collapsed = colayout.collapsePlan(dataEntries.map(function (e) { return { key: e.key, priority: e.def.priority }; }),
					widths, regionPx, frozenKeys, { reserved: reserved, previous: st.collapsed }).collapsed;
			}
			const cg = layoutColgroup(table);
			const colEls = cg ? Array.prototype.filter.call(cg.childNodes, function (n) { return n.nodeType === 1; }) : [];
			// ---- write: collapse
			const hadGridFocus = gridActive(ctx) && typeof document !== "undefined" && !!document.activeElement
				&& document.activeElement !== table && !!gridOwnCell(table, document.activeElement);
			model.forEach(function (e, p) {
				let hide = e.kind === "data" && e.key != null && collapsed.includes(e.key);
				if (e.kind === "fold") {
					hide = collapsed.length === 0;
				}
				e.shown = !hide;
				layoutEachCell(rows, p, function (cell) { cell.classList.toggle(COL_COLLAPSED, hide); });
				if (colEls[p]) {
					colEls[p].classList.toggle(COL_COLLAPSED, hide);
				}
			});
			const grew = collapsed.length > st.collapsed.length;
			const changed = collapsed.length !== st.collapsed.length || collapsed.some(function (k) { return !st.collapsed.includes(k); });
			st.collapsed = collapsed;
			// ---- write: frozen cells
			layoutApplyFrozen(table, st, model, rows, regionPx);
			// ---- write: colgroup widths and handles
			if (st.fixed) {
				layoutWriteColgroup(table, st, model);
			}
			layoutSyncHandles(table, ctx, model);
			layoutSyncFold(table, ctx, null);
			layoutSyncAria(table, st, model, rows, ctx);
			layoutSyncFoldToggles(table, ctx, rows);
			if (changed && gridActive(ctx) && ctx._grid) {
				// Hidden cells drop out of the keyboard grid: re-stamp it, handing focus to the nearest surviving cell.
				ctx._grid.hadFocus = ctx._grid.hadFocus || hadGridFocus;
				gridRefresh(table, ctx);
			}
			if (grew) {
				announce(table, ANNOUNCE.columnsFolded(collapsed.length));
			}
		} finally {
			st.busy = false;
		}
	}

	/** Switches to a fixed layout using the widths the browser just laid out, with stored or authored widths on top. */
	function layoutFix(table, st, model) {
		const vector = {};
		model.forEach(function (e) {
			if (e.key == null) {
				return;
			}
			let w;
			if (e.kind === "data") {
				w = st.widths[e.key] ?? st.base[e.key] ?? (e.rendered || st.natural[e.key] || layoutMin(e) * 2);
				const max = layoutMax(e);
				w = NS.colayout.clampWidth(w, layoutMin(e), max == null ? Infinity : max);
			} else {
				w = e.rendered > 0 ? e.rendered : COL_SYNTH_PX;
			}
			vector[e.key] = Math.round(w);
		});
		st.vector = vector;
		st.fixed = true;
		table.setAttribute(COL_FIXED_ATTR, "");
	}

	function layoutWriteColgroup(table, st, model) {
		let cg = layoutColgroup(table);
		if (!cg) {
			cg = document.createElement("colgroup");
			cg.setAttribute(COL_GROUP_ATTR, "");
			const first = Array.prototype.find.call(table.childNodes, function (n) { return n.nodeType === 1 && n.tagName !== "CAPTION"; });
			table.insertBefore(cg, first || null);
		}
		while (cg.firstChild) {
			cg.firstChild.remove();
		}
		model.forEach(function (e) {
			const col = document.createElement("col");
			const w = e.key == null ? null : st.vector[e.key];
			if (w) {
				col.style.width = w + "px";
			}
			if (!e.shown) {
				col.classList.add(COL_COLLAPSED);
			}
			cg.appendChild(col);
		});
		// A trailing filler absorbs the space the fixed columns do not use, so a narrowed column leaves a gap
		// instead of stretching its neighbours.
		cg.appendChild(document.createElement("col"));
	}

	function layoutApplyFrozen(table, st, model, rows, regionPx) { // NOSONAR javascript:S3776 - column layout orchestration is one cohesive sequence; splitting hurts readability
		const colayout = NS.colayout;
		let frozen = [], offsets = [], total = 0;
		if (st.requested > 0 && st.fixed) {
			const shown = model.filter(function (e) { return e.shown; });
			const lead = [];
			for (const e of shown) {
				if (e.kind === "data") {
					break;
				}
				lead.push(e);
			}
			const cells = lead.concat(shown.filter(function (e) { return e.kind === "data"; }).slice(0, st.requested));
			const widths = cells.map(function (e) { return (e.key != null && st.vector[e.key]) || e.rendered; });
			let n = colayout.effectiveFrozen(widths, cells.length, regionPx);
			if (n <= lead.length) {
				n = 0;
			}
			frozen = cells.slice(0, n);
			offsets = colayout.frozenOffsets(widths, n);
			if (n > 0) {
				total = offsets[n - 1] + (widths[n - 1] || 0);
			}
		}
		model.forEach(function (e, p) {
			const at = frozen.indexOf(e);
			layoutEachCell(rows, p, function (cell) {
				if (at >= 0) {
					cell.classList.add(COL_FROZEN);
					cell.style.setProperty("--jc-fz-left", offsets[at] + "px");
				} else if (cell.classList.contains(COL_FROZEN)) {
					cell.classList.remove(COL_FROZEN);
					cell.style.removeProperty("--jc-fz-left");
				}
			});
		});
		const region = scrollRegionFor(table);
		if (region) {
			if (frozen.length) {
				region.style.setProperty("scroll-padding-inline-start", total + "px");
			} else {
				region.style.removeProperty("scroll-padding-inline-start");
			}
		}
		if (frozen.length) {
			table.setAttribute(COL_FROZEN_ATTR, String(frozen.length));
			table.style.setProperty("--jc-fz-total", total + "px");
			table.style.setProperty("--jc-region-w", regionPx + "px");
		} else {
			table.removeAttribute(COL_FROZEN_ATTR);
			table.style.removeProperty("--jc-fz-total");
			table.style.removeProperty("--jc-region-w");
		}
		st.frozenCount = frozen.length;
	}

	function layoutSyncHandles(table, ctx, model) {
		const st = ctx._layout;
		const on = st.resize;
		table.toggleAttribute?.("data-juneau-resizable", on);
		model.forEach(function (e) {
			if (!e.th) {
				return;
			}
			const resizable = on && e.kind === "data" && e.key != null && e.def.resizable !== false && e.shown;
			let handle = Array.prototype.find.call(e.th.childNodes, function (n) { return n.nodeType === 1 && n.classList.contains(COL_HANDLE); });
			if (!resizable) {
				if (handle) {
					removeEl(handle);
				}
				return;
			}
			if (!handle) {
				handle = layoutBuildHandle(table, ctx, e);
			}
			if (handle.parentNode !== e.th) {
				e.th.appendChild(handle);
			}
			handle._juneauKey = e.key;
			const w = st.vector?.[e.key] ?? e.rendered;
			handle.setAttribute("aria-valuenow", String(Math.round(w)));
			handle.setAttribute("aria-valuemin", String(layoutMin(e)));
			const max = layoutMax(e);
			if (max != null) {
				handle.setAttribute("aria-valuemax", String(max));
			} else {
				handle.removeAttribute("aria-valuemax");
			}
		});
	}

	function layoutEntryFor(ctx, key) {
		return (ctx._layout?.model || []).find(function (e) { return e.key === key; }) || null;
	}

	/** Click guard on a resize handle: keeps the click from reaching the header sort control. */
	function layoutStopPropagation(e) {
		e.stopPropagation();
	}

	function layoutBuildHandle(table, ctx, entry) {
		const handle = document.createElement("div");
		handle.className = COL_HANDLE;
		handle.setAttribute("role", "separator");
		handle.setAttribute("aria-orientation", "vertical");
		handle.setAttribute("aria-label", t("juneau.views.resizeColumn", "Resize {column}", {column: entry.def.title || entry.th?.textContent?.trim() || entry.key}));
		handle.setAttribute("tabindex", "-1");
		handle.addEventListener("click", layoutStopPropagation);
		handle.addEventListener("dblclick", function (e) {
			e.stopPropagation();
			layoutAutoFit(table, ctx, handle._juneauKey);
		});
		handle.addEventListener("pointerdown", function (e) { layoutBeginDrag(table, ctx, handle, e); });
		return handle;
	}

	/**
	 * Width a cell needs for its own content, independent of how far the table currently stretches it (a cell's
	 * {@code scrollWidth} never drops below its rendered width, so it cannot be used to measure or shrink).  Sums
	 * the text runs and replaced elements (icons, images, form controls) plus the cell padding and borders.
	 */
	function layoutIntrinsicWidth(cell) {
		let w = 0;
		const range = document.createRange();
		const walker = document.createTreeWalker(cell, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
		let n = walker.nextNode();
		while (n) {
			if (n.nodeType === 3) {
				if (n.nodeValue.trim()) {
					range.selectNodeContents(n);
					w += range.getBoundingClientRect().width;
				}
			} else if (!n.ownerSVGElement && /^(svg|img|input|select|canvas|progress|meter)$/i.test(n.tagName)) {
				w += n.getBoundingClientRect().width;
			}
			n = walker.nextNode();
		}
		if (w <= 0) {
			return 0;
		}
		const cs = window.getComputedStyle(cell);
		const pad = (Number.parseFloat(cs.paddingLeft) || 0) + (Number.parseFloat(cs.paddingRight) || 0)
			+ (Number.parseFloat(cs.borderLeftWidth) || 0) + (Number.parseFloat(cs.borderRightWidth) || 0);
		return w + pad + 4;
	}

	/** Content width of a column: the widest of its header and the sampled body cells, unclipped. */
	function layoutContentWidth(table, ctx, entry) {
		const rows = layoutRows(table);
		const p = ctx._layout.model.indexOf(entry);
		let w = entry.th ? layoutIntrinsicWidth(entry.th) : 0;
		rows.body.slice(0, COL_SAMPLE_ROWS).forEach(function (tr) {
			const c = layoutCells(tr)[p];
			if (c) {
				w = Math.max(w, layoutIntrinsicWidth(c));
			}
		});
		return w;
	}

	/** Makes sure the table is in fixed layout; false when there are no rows to measure yet. */
	function layoutEnsureFixed(table, ctx) {
		const st = ctx._layout;
		if (st.fixed) {
			return true;
		}
		const rows = layoutRows(table);
		if (!rows.body.length) {
			return false;
		}
		st.model = layoutModel(table, ctx);
		st.model.forEach(function (e) {
			e.rendered = e.th && !e.th.classList.contains(COL_COLLAPSED) ? e.th.getBoundingClientRect().width : 0;
		});
		layoutFix(table, st, st.model);
		layoutWriteColgroup(table, st, st.model);
		return true;
	}

	function layoutSetWidth(table, ctx, key, px, commit) {
		const st = ctx._layout;
		const entry = layoutEntryFor(ctx, key);
		if (!st || !entry) {
			return;
		}
		const max = layoutMax(entry);
		const w = Math.round(NS.colayout.clampWidth(px, layoutMin(entry), max == null ? Infinity : max));
		st.vector[key] = w;
		const cg = layoutColgroup(table);
		const col = cg ? Array.prototype.filter.call(cg.childNodes, function (n) { return n.nodeType === 1; })[st.model.indexOf(entry)] : null;
		if (col) {
			col.style.width = w + "px";
		}
		if (commit) {
			st.widths[key] = w;
			layoutScheduleSave(table, ctx);
		}
		layoutSchedule(table, ctx);
	}

	function layoutAutoFit(table, ctx, key) {
		const st = ctx._layout;
		if (!st?.resize || !layoutEnsureFixed(table, ctx)) {
			return;
		}
		const entry = layoutEntryFor(ctx, key);
		if (!entry) {
			return;
		}
		const max = layoutMax(entry);
		layoutSetWidth(table, ctx, key, NS.colayout.autoFitWidth(layoutContentWidth(table, ctx, entry) + 2, layoutMin(entry), max), true);
	}

	function layoutBeginDrag(table, ctx, handle, e) { // NOSONAR javascript:S3776 - one flat decision pass; splitting it would scatter the branches that read best together
		const st = ctx._layout;
		if (!st || e.button !== 0 || st.drag) {
			return;
		}
		const key = handle._juneauKey;
		if (!layoutEnsureFixed(table, ctx)) {
			return;
		}
		e.preventDefault();
		e.stopPropagation();
		const drag = st.drag = { key: key, startX: e.clientX, lastX: e.clientX, startW: st.vector[key], rtl: layoutIsRtl(table), raf: 0, pid: e.pointerId };
		try { handle.setPointerCapture(e.pointerId); } catch (err) { /* the pointer may already be gone */ } // NOSONAR javascript:S2486 -- capture is an enhancement; the document-level fallbacks below still end the drag
		handle.classList.add(COL_RESIZING);
		const widthAt = function () { return drag.startW + (drag.lastX - drag.startX) * (drag.rtl ? -1 : 1); };
		const apply = function () { drag.raf = 0; layoutSetWidth(table, ctx, key, widthAt(), false); };
		const move = function (ev) {
			drag.lastX = ev.clientX;
			if (!drag.raf) {
				drag.raf = typeof window.requestAnimationFrame === "function" ? window.requestAnimationFrame(apply) : setTimeout(apply, 0);
			}
		};
		const finish = function (commit) {
			handle.removeEventListener("pointermove", move);
			handle.removeEventListener("pointerup", up);
			handle.removeEventListener("pointercancel", cancel);
			document.removeEventListener("keydown", esc, true);
			try { handle.releasePointerCapture(drag.pid); } catch (err) { /* already released */ } // NOSONAR javascript:S2486 -- release is best effort
			handle.classList.remove(COL_RESIZING);
			if (drag.raf) {
				if (typeof window.cancelAnimationFrame === "function") {
					window.cancelAnimationFrame(drag.raf);
				}
				drag.raf = 0;
			}
			st.drag = null;
			if (commit) {
				layoutSetWidth(table, ctx, key, widthAt(), true);
			} else {
				layoutSetWidth(table, ctx, key, drag.startW, false);
			}
		};
		const up = function () { finish(true); };
		const cancel = function () { finish(false); };
		const esc = function (ev) {
			if (ev.key !== "Escape") {
				return;
			}
			ev.preventDefault();
			ev.stopPropagation();
			finish(false);
		};
		handle.addEventListener("pointermove", move);
		handle.addEventListener("pointerup", up);
		handle.addEventListener("pointercancel", cancel);
		document.addEventListener("keydown", esc, true);
	}

	/** Keys on a focused handle, or Alt+Arrow / Alt+Home / Alt+Enter on a header cell when the keyboard grid owns the arrows. */
	function layoutOnKeydown(table, e) { // NOSONAR javascript:S3776 - column layout orchestration is one cohesive sequence; splitting hurts readability
		const ctx = table.__juneauLayoutCtx;
		const st = ctx?._layout;
		if (!st?.resize || !isOwnTableEvent(table, e)) {
			return;
		}
		const t = e.target;
		let key = null;
		if (t?.classList?.contains(COL_HANDLE)) {
			key = t._juneauKey;
		} else if (e.altKey && t?.tagName === "TH" && t.parentNode?.parentNode?.tagName === "THEAD") {
			const entry = (st.model || []).find(function (m) { return m.th === t; });
			key = entry?.kind === "data" ? entry.key : null;
		}
		if (key == null) {
			return;
		}
		const entry = layoutEntryFor(ctx, key);
		if (!entry) {
			return;
		}
		let act = null;
		if (e.key === "Enter") {
			act = "fit";
		} else if (e.key === "Home" || e.key === "ArrowLeft" || e.key === "ArrowRight") {
			act = "move";
		}
		if (!act) {
			return;
		}
		if (!layoutEnsureFixed(table, ctx)) {
			return;
		}
		e.preventDefault();
		e.stopImmediatePropagation();
		if (act === "fit") { layoutAutoFit(table, ctx, key); return; }
		const max = layoutMax(entry);
		const w = NS.colayout.keyboardWidth(e.key, e.shiftKey, layoutIsRtl(table), st.vector[key], layoutMin(entry), max == null ? Infinity : max);
		if (w != null) {
			layoutSetWidth(table, ctx, key, w, true);
		}
	}

	function layoutScheduleSave(table, ctx) {
		const st = ctx._layout;
		if (!st) {
			return;
		}
		if (st.saveTimer) {
			clearTimeout(st.saveTimer);
		}
		st.saveTimer = setTimeout(function () { st.saveTimer = 0; layoutSaveNow(table, ctx); }, COL_SAVE_MS);
	}

	/** Writes the user's column widths into the table's View Settings blob, keeping every other facet as it was. */
	function layoutSaveNow(table, ctx) {
		const st = ctx._layout, cfg = NS.config;
		if (!st || typeof cfg?.writeViewSettings !== "function") {
			return;
		}
		const widths = cfg.normalizeWidths(st.widths);
		const blob = { ...(cfg.readViewSettings(table).settings || { schemaVersion: 2 }) };
		if (Object.keys(widths).length) {
			blob.widths = widths;
		} else {
			delete blob.widths;
		}
		cfg.writeViewSettings(table, blob);
		if (ctx._configDraft) {
			ctx._configDraft.widths = { ...widths };
			if (!ctx._configDirty && typeof cfg.snapshotDraft === "function") {
				ctx._configCleanSnapshot = cfg.snapshotDraft(ctx._configDraft);
			}
		}
	}

	function layoutSyncAria(table, st, model, rows, ctx) {
		// The keyboard grid owns the column counts and indexes (it counts collapsed columns as real positions).
		if (gridActive(ctx)) {
			return;
		}
		const shown = model.filter(function (e) { return e.shown; });
		if (!st.collapsed.length) {
			table.removeAttribute("aria-colcount");
			rows.head.concat(rows.body).forEach(function (tr) {
				layoutCells(tr).forEach(function (c) { c.removeAttribute("aria-colindex"); });
			});
			return;
		}
		table.setAttribute("aria-colcount", String(shown.length));
		rows.head.concat(rows.body).forEach(function (tr) {
			const cells = layoutCells(tr);
			let n = 0;
			model.forEach(function (e, p) {
				if (e.shown && cells[p]) {
					cells[p].setAttribute("aria-colindex", String(++n));
				}
			});
		});
	}

	/** Builds the block of collapsed columns shown above a row's detail: one label and value per collapsed column. */
	function layoutBuildFold(st, tr) {
		const dl = document.createElement("dl");
		dl.className = FOLD_BLOCK;
		const cells = layoutCells(tr);
		st.model.forEach(function (e, p) {
			if (e.kind !== "data" || !st.collapsed.includes(e.key) || !cells[p]) {
				return;
			}
			const group = document.createElement("div");
			const dt = document.createElement("dt");
			dt.textContent = String(e.def.title ?? e.th?.textContent?.trim() ?? e.key);
			const dd = document.createElement("dd");
			Array.prototype.forEach.call(cells[p].childNodes, function (n) {
				const copy = n.cloneNode(true);
				if (copy.nodeType === 1) {
					copy.removeAttribute("id");
					Array.prototype.forEach.call(copy.querySelectorAll("[id]"), function (x) { x.removeAttribute("id"); });
				}
				dd.appendChild(copy);
			});
			group.appendChild(dt);
			group.appendChild(dd);
			dl.appendChild(group);
		});
		return dl;
	}

	/** Brings the folded block (and the child row's colspan) of the open rows in line with the collapsed set. */
	function layoutSyncFold(table, ctx, onlyRows) {
		const st = ctx._layout;
		if (!st?.model) {
			return;
		}
		const rows = onlyRows || ownNodes(table, table, "tbody > tr").filter(function (tr) {
			return tr.classList.contains(DETAIL_OPEN_CLASS);
		});
		const shownCount = st.model.filter(function (e) { return e.shown; }).length;
		rows.forEach(function (tr) {
			const child = tr.nextElementSibling;
			if (!child || !gridIsSpanRow(child)) {
				return;
			}
			const td = child.firstElementChild;
			td.colSpan = Math.max(1, shownCount);
			Array.prototype.filter.call(td.children, function (c) { return c.classList.contains(FOLD_BLOCK); }).forEach(removeEl);
			if (st.collapsed.length) {
				td.insertBefore(layoutBuildFold(st, tr), td.firstChild);
			}
		});
	}

	/** An open fold-only row whose child row a redraw discarded no longer reads as open. */
	function layoutSyncFoldToggles(table, _ctx, rows) {
		if (findRowDetailTemplate(table)) {
			return;
		}
		rows.body.forEach(function (tr) {
			if (!tr.classList.contains(DETAIL_OPEN_CLASS)) {
				return;
			}
			const child = tr.nextElementSibling;
			if (child && gridIsSpanRow(child)) {
				return;
			}
			tr.classList.remove(DETAIL_OPEN_CLASS);
			setDetailToggleExpanded(tr, false);
		});
	}

	/** The fold column's own chevron: shows or hides a child row holding just the folded columns. */
	function layoutOnClick(table, e) {
		const ctx = table.__juneauLayoutCtx;
		const st = ctx?._layout;
		if (!st || findRowDetailTemplate(table) || !isOwnTableEvent(table, e)) {
			return;
		}
		const btn = e.target?.closest?.(".juneau-view-detail-toggle");
		const tr = btn?.closest?.("tr");
		if (!btn || !tr || tr.parentNode?.tagName !== "TBODY" || !wantsFoldControl(ctx.viewDef)) {
			return;
		}
		const row = ctx.dataTable.row(tr);
		if (!row || typeof row.child !== "function") {
			return;
		}
		if (row.child.isShown()) {
			row.child.hide();
			tr.classList.remove(DETAIL_OPEN_CLASS);
			setDetailToggleExpanded(tr, false);
			return;
		}
		const host = document.createElement("div");
		host.className = FOLD_HOST;
		row.child(host).show();
		if (host.parentNode?.classList) {
			host.parentNode.classList.add(CELL_WRAP_CLASS);
		}
		tr.classList.add(DETAIL_OPEN_CLASS);
		setDetailToggleExpanded(tr, true);
		layoutSyncFold(table, ctx, [tr]);
		gridRefresh(table, ctx);
	}

	/** Removes everything the column layout added: observers, timers, listeners, colgroup, classes and attributes. */
	function teardownColumnLayout(table, ctx) { // NOSONAR javascript:S3776 - column layout orchestration is one cohesive sequence; splitting hurts readability
		const st = ctx._layout;
		if (st) {
			if (st.saveTimer) { clearTimeout(st.saveTimer); st.saveTimer = 0; layoutSaveNow(table, ctx); }
			if (st.observer) { try { st.observer.disconnect(); } catch (e) { /* already gone */ } } // NOSONAR javascript:S2486 -- best-effort cleanup
			if (st.scheduled) {
				if (typeof window.cancelAnimationFrame === "function") {
					window.cancelAnimationFrame(st.scheduled);
				}
				clearTimeout(st.scheduled);
			}
			if (st.onDraw && ctx.dataTable?.off) { try { ctx.dataTable.off("draw.dt", st.onDraw); } catch (e) { /* destroyed */ } } // NOSONAR javascript:S2486 -- best-effort cleanup
		}
		ctx._layout = null;
		if (!table?.querySelectorAll) {
			return;
		}
		removeEl(layoutColgroup(table));
		["data-juneau-fixed", COL_FROZEN_ATTR, "data-juneau-resizable", "aria-colcount"].forEach(function (a) { table.removeAttribute(a); });
		["--jc-fz-total", "--jc-region-w"].forEach(function (p) { table.style.removeProperty(p); });
		scrollRegionFor(table)?.style.removeProperty("scroll-padding-inline-start");
		ownNodes(table, table, "." + COL_HANDLE + ", dl." + FOLD_BLOCK).forEach(removeEl);
		ownNodes(table, table, "." + COL_COLLAPSED + ", ." + COL_FROZEN + ", [aria-colindex]").forEach(function (c) {
			c.classList.remove(COL_COLLAPSED, COL_FROZEN);
			c.style.removeProperty("--jc-fz-left");
			c.removeAttribute("aria-colindex");
		});
	}

	function bindDetailInflightDrawGuards(table, ctx) {
		// Guard against a nested table's draw.dt bubbling up (see the paging/poll/prune guards): only this
		// parent table's own draw clears its in-flight detail set.
		ctx.dataTable.on("draw.dt", function (e) {
			if (e && e.target !== table) {
				return;
			}
			if (ctx._detailInflight) {
				ctx._detailInflight.clear();
			}
		});
		// Before a parent redraw destroys its child rows (sort/search/page/poll), tear down any nested tables
		// living inside still-open detail panels.  preDraw.dt fires while the child-row DOM still exists; draw.dt
		// is too late (DataTables has already discarded the child rows, so the nested DataTable instances would
		// leak their listeners/timers).  Guarded so a nested table's own preDraw never triggers this.
		ctx.dataTable.on("preDraw.dt", function (e) {
			if (e && e.target !== table) return;
			// A draw initPolling is about to cancel must not be torn down for: the child rows are staying, and
			// tearing down now would leave the still-open panel holding dead nested tables.  Same predicate the
			// cancelling handler uses, so it does not matter which of the two jQuery runs first.
			if (ctx._shouldCancelPollDraw?.()) return;
			// Removal path 4/5: enrolled regions inside a still-open detail panel share the nested-table's own
			// fate here - a redraw this handler does NOT cancel is about to discard the child-row DOM, so any
			// region living in it is torn down in the same guarded branch, right before the nested-table teardown
			// it has always run alongside.
			NS.regions?.teardownRegionsIn(table);
			teardownNestedTables(table);
		});
	}

	function wireSelectionAndBulkToolbar(table, ctx) {
		ensureSelectAllCheckbox(table);
		bindSelectionPrune(table, ctx);
		ctx.bulkToolbar = ctx._bulkDef ? buildBulkToolbar(ctx._bulkDef, table, ctx, ctx.selectionState) : null;
	}

	function wireToolbarLeftCluster(toolbarRow, ctx) {
		if (!toolbarRow) return;
		const leftCluster = toolbarRow.querySelector(".juneau-view-toolbar-left");
		if (!leftCluster) return;
		if (!ctx.bulkToolbar && ctx._bulkError) renderInlineError(leftCluster, ctx._bulkError);
	}

	/** Places the bulk toolbar in its own row directly above the toolbar row, so showing it never shifts the toolbar's controls sideways. */
	function wireToolbarRightClusterBulk(toolbarRow, ctx) {
		if (!toolbarRow || !ctx.bulkToolbar) return;
		toolbarRow.parentNode?.insertBefore(ctx.bulkToolbar.el, toolbarRow);
	}

	function wireRowCacheChip(_table, ctx, toolbarRow) {
		const controller = ctx.rowCache;
		const RC = NS.rowCache;
		if (!controller || !RC || typeof RC.mountChip !== "function" || !toolbarRow) return;
		const rightCluster = toolbarRow.querySelector(".juneau-view-toolbar-right") || toolbarRow;
		let group = rightCluster.querySelector('[data-juneau-group="status"]');
		if (!group) {
			group = document.createElement("span");
			group.className = "juneau-view-ribbon-group";
			group.dataset.juneauGroup = "status";
			rightCluster.appendChild(group);
		}
		const labels = {
			live: t("juneau.views.cache.live", "Live"),
			cached: function (mins) { return t("juneau.views.cache.cachedAgo", "Cached {n} min ago", { n: mins }); },
			syncing: t("juneau.views.cache.syncing", "Syncing"),
			offline: t("juneau.views.cache.offline", "Cached (offline)")
		};
		const chip = RC.mountChip(group, controller, labels, document);
		controller.onStatus = chip.render;
		const refresh = document.createElement("button");
		refresh.type = "button";
		refresh.className = "juneau-rowcache-refresh";
		refresh.textContent = t("juneau.views.cache.refresh", "Refresh data");
		refresh.addEventListener("click", function () { controller.refresh(); });
		group.appendChild(refresh);
	}

	function wireTablePolling(table, ctx, viewDef, toolbarRow) {
		if (!viewDef.pollIntervalMs || !toolbarRow || ctx.rowCache) return;
		const staleness = buildStalenessIndicator();
		const rightCluster = toolbarRow.querySelector(".juneau-view-toolbar-right");
		// The dot lives in the `status` group, ahead of the pause/play button when the ribbon rendered one (a
		// declared pausePolling item).  A view may poll with no ribbon at all, so the group is created against the
		// CLUSTER when the ribbon did not.
		if (rightCluster) {
			let group = rightCluster.querySelector('[data-juneau-group="status"]');
			if (! group) {
				group = document.createElement("span");
				group.className = "juneau-view-ribbon-group";
				group.dataset.juneauGroup = "status";
				rightCluster.appendChild(group);
			}
			group.insertBefore(staleness, group.firstChild);
		}
		initPolling(table, ctx.dataTable, viewDef, staleness, ctx);
	}

	/** Converts a restored Sort facet's ordered {@code {column,dir}[]} into the `viewDef.defaultOrder` shape
	 * {@link #resolveOrder} already understands - a pure mapping, no DataTables dependency. */
	function defaultOrderFromSort(sortList) {
		return (sortList || []).map(function (e) { return { data: e.column, dir: e.dir }; });
	}

	/**
	 * Applies a restored Options facet (page size / text wrap / row density / auto-refresh)
	 * to an already-constructed live grid.  Runs AFTER `buildTable` returns, from both `initTableFromDef`'s
	 * construction-time restore and `applyDraft`'s Apply handler, so the two paths share one definition of what
	 * "Options restore" means.  `options` absent, or `ctx.dataTable` not yet set, is a no-op.
	 */
	function applyRestoredOptionsToLiveGrid(table, ctx, options) {
		if (!options || !ctx.dataTable) return;
		const page = ctx.dataTable.page;
		// Only nudge (and redraw) when the live page length actually differs, so a default-sized restore in
		// server mode does not cost an extra data request.
		if (options.pageSize != null && typeof page?.len === "function" && page.len() !== options.pageSize)
			page.len(options.pageSize).draw(false);
		if (table.classList) {
			table.classList.toggle("juneau-view-wrap", !!options.wrap);
			table.classList.toggle("juneau-view-density-comfortable", options.density === "comfortable");
		}
		wireAutoRefresh(table, ctx, options.autoRefreshMs);
	}

	/**
	 * Wires the operator-chosen auto-refresh interval - independent of
	 * {@code viewDef.pollIntervalMs}'s own {@link #initPolling} timer, so turning one on never disturbs the
	 * other.  Reuses only the generic pieces of that timer: {@link #hasInFlightRow} (never paint over a draw
	 * already in flight) and {@link #isPollSuspended} with a synthetic {@code {pausePollingWhileEditing: true}}
	 * stand-in viewDef, so a dialog open / row expanded pauses this the same way it pauses a declared poll.
	 * Tab-hidden is handled the same way {@code initPolling}'s own tick does - a plain {@code document.hidden}
	 * check, no suspension predicate involved.  {@code autoRefreshMs} of {@code 0} (Off, the default) clears any
	 * existing timer and wires nothing new - idempotent, so this is safe to call again on every Apply.
	 */
	function wireAutoRefresh(table, ctx, autoRefreshMs) {
		if (ctx._autoRefreshTimerId != null) {
			clearInterval(ctx._autoRefreshTimerId);
			ctx._autoRefreshTimerId = null;
		}
		if (!autoRefreshMs) return;
		const syntheticViewDef = { pausePollingWhileEditing: true };
		ctx._autoRefreshTimerId = setInterval(function () {
			if (document.hidden) return;
			if (!ctx.dataTable) return;
			if (hasInFlightRow(table)) return;
			if (isPollSuspended(table, ctx, syntheticViewDef)) return;
			reloadTableData(ctx.dataTable, true);
		}, autoRefreshMs);
	}

	// ==================================================================================================================
	// SHAREABLE URL STATE
	// ==================================================================================================================

	/**
	 * Whether {@code table} is the page's shareable primary. Nested tables never
	 * qualify. An explicit {@code view.primary === true} / {@code data-juneau-primary} wins; {@code primary:false}
	 * opts out; otherwise the first non-nested {@code table[data-juneau-view]} on the page is primary.
	 */
	function isShareablePrimaryTable(table, viewDef) {
		if (!table) return false;
		if (table.getAttribute?.(NESTED_INIT_ATTR) === "1") return false;
		if (typeof table.closest === "function"
			&& (table.closest("[" + NESTED_ATTR + "]") || table.closest(".juneau-view-detail-panel")))
			return false;
		if (viewDef?.primary === false) return false;
		if (viewDef?.primary === true) return true;
		const ds = table.dataset || {};
		if (ds.juneauPrimary === "true" || ds.juneauPrimary === "1") return true;
		if (ds.juneauPrimary === "false" || ds.juneauPrimary === "0") return false;
		const tables = document.querySelectorAll("table[data-juneau-view]");
		for (const t of tables) {
			if (t.getAttribute?.(NESTED_INIT_ATTR) === "1") continue;
			if (typeof t.closest === "function"
				&& (t.closest("[" + NESTED_ATTR + "]") || t.closest(".juneau-view-detail-panel")))
				continue;
			return t === table;
		}
		return false;
	}

	/**
	 * Whether {@code table} gets a Copy-link toolbar button (framework parity - {@code copyShareableUrl} existed
	 * with no button to trigger it). Shown by default on the page's PRIMARY view: {@code viewDef.primary === true}
	 * explicitly, or, when {@code primary} is unset, when this is the page's only non-nested view table. NOT
	 * {@link #isShareablePrimaryTable}'s own "first wins" fallback for an unset primary with SEVERAL tables - that
	 * tie-break is fine for picking which table silently drives the address bar, but wrong for a VISIBLE button:
	 * several equally-ranked tables with none marked primary get NO button, not an arbitrary one. Two independent
	 * opt-outs: {@code viewDef.primary === false}, and the Copy-link-specific {@code viewDef.copyLink === false}
	 * (for a primary view that still wants no Copy-link button).
	 */
	function isCopyLinkVisible(table, viewDef) {
		if (!table) return false;
		if (viewDef?.copyLink === false) return false;
		if (viewDef?.primary === false) return false;
		if (isNestedTable(table)) {
			return false;
		}
		if (viewDef?.primary === true) return true;
		let topLevelCount = 0;
		const tables = document.querySelectorAll("table[data-juneau-view]");
		for (const t of tables) {
			if (isNestedTable(t)) {
				continue;
			}
			topLevelCount++;
		}
		return topLevelCount === 1;
	}

	/**
	 * The one definition of a nested table: initialised through the nested path (the {@code NESTED_INIT_ATTR} stamp),
	 * or sitting inside a nested-table host or a row-detail panel.  Shared by the copy-link and sticky-header rules.
	 */
	function isNestedTable(table) {
		if (!table) {
			return false;
		}
		if (table.getAttribute?.(NESTED_INIT_ATTR) === "1") {
			return true;
		}
		return typeof table.closest === "function"
			&& !!(table.closest("[" + NESTED_ATTR + "]") || table.closest(".juneau-view-detail-panel"));
	}

	/** Drops any `?query` / `#fragment` tail and trailing slashes from an href (linear scan - no backtracking regex). */
	function stripQueryAndTrailingSlashes(href) {
		const cut = href.search(/[?#]/);
		let end = cut >= 0 ? cut : href.length;
		while (end > 0 && href.charAt(end - 1) === "/") end--;
		return href.slice(0, end);
	}

	/** Live Page Tab id for the shareable URL, or {@code null} when the page has no tab signal. */
	function readLiveShareTab() { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const meta = typeof document.querySelector === "function"
			? document.querySelector('meta[name="page-tab"]') : null;
		if (meta?.getAttribute) {
			const c = meta.getAttribute("content");
			if (c != null && String(c) !== "") return String(c);
		}
		const cur = typeof document.querySelector === "function"
			? document.querySelector('.juneau-page-nav [aria-current="page"]') : null;
		if (cur) {
			const named = cur.getAttribute?.("data-juneau-tab") || cur.getAttribute?.("data-tab");
			if (named) return String(named);
			const href = cur.getAttribute?.("href");
			if (href) {
				const parts = stripQueryAndTrailingSlashes(String(href)).split("/");
				const last = parts.at(-1);
				if (last) return last;
			}
		}
		if (NS.pageState && typeof NS.pageState.page === "function") {
			const t = NS.pageState.page("share").get("tab");
			if (t != null && String(t) !== "") return String(t);
		}
		return null;
	}

	/** Collects the live shareable facets (tab / primary-table filters / primary-table sort) — never View Settings. */
	function collectLiveUrlState(_table, ctx) {
		const filters = [];
		const cols = ctx?.optsColumns || [];
		const dt = ctx?.dataTable;
		if (dt && typeof dt.columns === "function") {
			dt.columns().every(function () {
				const col = this; // NOSONAR javascript:S7740 -- DataTables columns().every() binds `this` to the column API; an arrow function cannot receive it
				const def = cols[col.index()];
				if (def?.data == null) return;
				const expr = getColumnExpr(ctx, col);
				if (String(expr) !== "") filters.push({ column: String(def.data), expr: String(expr) });
			});
		}
		const sort = [];
		if (dt && typeof dt.order === "function") {
			const order = dt.order() || [];
			order.forEach(function (pair) {
				const def = cols[pair?.[0]];
				if (def?.data != null && pair[1]) {
					sort.push({ column: String(def.data), dir: String(pair[1]) });
				}
			});
			// A table sitting at its authored default order adds nothing to the address.
			const authored = ctx?.viewDef ? resolveOrder(ctx.viewDef, cols) : [];
			if (sort.length === authored.length && sort.every(function (k, i) {
				return k.column === String(cols[authored[i][0]]?.data) && k.dir === authored[i][1];
			})) {
				sort.length = 0;
			}
		}
		const search = dt && typeof dt.search === "function" ? String(dt.search() || "") : "";
		return { tab: readLiveShareTab(), filters: filters, search: search, sort: sort, ext: { ...ctx?.urlExt } };
	}

	/**
	 * Registers the built-in directives a view's {@code urlState} config names and seeds {@code ctx.urlExt} from the
	 * address bar, so the FIRST data request already carries the deep-linked params. Primary table only; idempotent.
	 */
	function prepareUrlStateDirectives(table, viewDef, ctx) {
		const U = NS.urlState;
		if (!U || typeof U.registerDirective !== "function" || ctx._urlDirectivesPrepared) return;
		if (!isShareablePrimaryTable(table, viewDef)) {
			return;
		}
		const grouping = groupConfig(viewDef) != null;
		if (!viewDef?.urlState && !grouping) {
			return;
		}
		ctx._urlDirectivesPrepared = true;
		const wanted = { ...viewDef.urlState };
		if (grouping && !wanted.group) {
			wanted.group = {};
		}
		for (const name of Object.keys(wanted)) {
			const factory = U.builtins?.[name];
			if (typeof factory !== "function" || U.hasDirective(name)) continue;
			U.registerDirective(name, factory(wanted[name] || {}));
		}
		const fromUrl = typeof U.readFromSearch === "function" ? U.readFromSearch(window.location.search) : null;
		ctx.urlExt = { ...fromUrl?.ext };
		announceUrlStateStatus(table, ctx);
	}

	/** Merges every registered directive's {@code toParams} over the live {@code ctx.urlExt}. */
	function urlStateRequestParams(ctx) {
		const out = {};
		const U = NS.urlState;
		for (const name of Object.keys(ctx?.urlExt || {})) {
			const codec = U?.directiveCodec?.(name);
			if (typeof codec?.toParams === "function") Object.assign(out, codec.toParams(ctx.urlExt[name]));
		}
		return out;
	}

	/** Announces a directive's {@code statusMessage} (e.g. the {@code ids} cap) through the table's live region. */
	function announceUrlStateStatus(table, ctx) {
		const U = NS.urlState;
		for (const name of Object.keys(ctx?.urlExt || {})) {
			const msg = U?.directiveCodec?.(name)?.statusMessage?.(ctx.urlExt[name]);
			if (msg) announce(table, msg);
		}
	}

	/** Runs each registered directive's {@code apply(value, table)} against the current {@code ctx.urlExt}. */
	function applyUrlStateDirectives(table, ctx) {
		const U = NS.urlState;
		for (const name of Object.keys(ctx?.urlExt || {})) {
			const codec = U?.directiveCodec?.(name);
			if (typeof codec?.apply !== "function") continue;
			try { codec.apply(ctx.urlExt[name], table); } catch (e) { error("[juneau-views] E-JS-68: url-state directive '" + name + "' apply failed: " + (e?.message || e)); }
		}
	}

	/**
	 * Sets (or, with a null/empty value, clears) one registered {@code ?state=} directive on a live table: updates the
	 * address bar (replaceState, honoring clean-address) and refetches with the new request params.
	 *
	 * @example
	 *   NS.urlState.setDirective(tableEl, "window", { start: "2026-10-01T00:00:00Z", end: "2026-10-02T00:00:00Z" });
	 */
	function setUrlStateDirective(tableEl, name, value) {
		const ctx = tableEl?.__juneauCtx;
		const U = NS.urlState;
		if (!ctx || !U?.hasDirective?.(name)) {
			error("[juneau-views] E-JS-67: url-state directive '" + name + "' is not registered for this table");
			return false;
		}
		ctx.urlExt = ctx.urlExt || {};
		if (value == null) delete ctx.urlExt[name]; else ctx.urlExt[name] = value;
		syncShareableUrlState(tableEl, ctx);
		announceUrlStateStatus(tableEl, ctx);
		if (ctx.dataTable) reloadTableData(ctx.dataTable);
		return true;
	}

	/**
	 * The initial-state seam.  Seeds DataTables' own constructor options (global search, order and, in server mode,
	 * per-column searches) from {@code ctx.initialState} - or, on the primary table, from the address bar - so the
	 * FIRST data request already carries them and no second request follows.  What it seeded is recorded on
	 * {@code ctx._seeded} so {@link #applyShareableOpenState} does not apply it again.  The seed is consumed here:
	 * a later rebuild starts from its own state.  A client-mode column filter is never seeded (the DSL engine
	 * installs it after construction); neither is an address-bar column filter (it is gated for incomplete input).
	 */
	function seedInitialState(table, opts, viewDef, ctx) { // NOSONAR javascript:S3776 - one seeding order over every state source
		let init = ctx.initialState;
		ctx.initialState = null;
		ctx._seeded = null;
		if (!ctx._urlStateOpenApplied && isShareablePrimaryTable(table, viewDef)) {
			// The address bar wins over an opening saved filter, field by field.
			const U = NS.urlState;
			const fromUrl = typeof U?.readFromSearch === "function" ? U.readFromSearch(window.location.search) : null;
			if (fromUrl && !(typeof U.isEmptyState === "function" && U.isEmptyState(fromUrl))) {
				const hasSearch = fromUrl.search != null && String(fromUrl.search) !== "";
				const hasSort = Array.isArray(fromUrl.sort) && fromUrl.sort.length > 0;
				init = {
					...init,
					search: hasSearch ? fromUrl.search : init?.search,
					order: hasSort ? fromUrl.sort : init?.order
				};
				// A column the address bar also filters is the address bar's to apply, after construction.
				if (init.columns && Array.isArray(fromUrl.filters) && fromUrl.filters.length) {
					const urlKeys = new Set(fromUrl.filters.map(function (f) { return f?.column; }));
					init.columns = Object.fromEntries(Object.entries(init.columns).filter(function (e) { return !urlKeys.has(e[0]); }));
				}
			}
		}
		if (!init) {
			return;
		}
		const seeded = { search: false, order: false, columns: [] };
		if (init.search != null && String(init.search) !== "") {
			opts.search = { search: String(init.search) };
			seeded.search = true;
		}
		const pairs = Array.isArray(init.order) ? orderPairsFromSort(init.order, opts.columns).slice(0, viewSortLimit(viewDef)) : [];
		if (pairs.length) {
			opts.order = pairs;
			seeded.order = true;
		}
		if (opts.serverSide && init.columns && typeof init.columns === "object") {
			// DataTables reads an initial column search from the top-level searchCols array (one slot per column).
			const searchCols = Array.isArray(opts.searchCols) ? opts.searchCols.slice() : [];
			while (searchCols.length < opts.columns.length) {
				searchCols.push(null);
			}
			Object.keys(init.columns).forEach(function (key) {
				const idx = liveDtIndex(key, opts.columns);
				const expr = init.columns[key];
				if (idx < 0 || expr == null || String(expr) === "") {
					return;
				}
				searchCols[idx] = { search: String(expr) };
				seeded.columns.push(key);
			});
			if (seeded.columns.length) {
				opts.searchCols = searchCols;
			}
		}
		ctx._seeded = seeded;
	}

	/**
	 * Applies an open {@code ?state=} payload to the live grid. Incomplete / rejected filter expressions are
	 * skipped so a bad link cannot blank the grid. Does not touch View Settings (columns / membership / options).
	 * Each filter is checked against its column's own `search` metadata (operator membership); on a client-filtered
	 * DSL column it must also pass the strict server-parity gate, which skips a `$regex` the column
	 * does not offer or one over the server's pattern-length cap, so a crafted link cannot hang the tab.
	 */
	function applyShareableOpenState(_table, ctx, state) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		if (!state || !ctx?.dataTable) return;
		const U = NS.urlState;
		if (U && typeof U.isEmptyState === "function" && U.isEmptyState(state)) return;

		if (state.tab != null && String(state.tab) !== "") {
			if (NS.pageState && typeof NS.pageState.page === "function")
				NS.pageState.page("share").set("tab", String(state.tab));
			const tabId = String(state.tab);
			// Never build a selector from `?state=` input: enumerate the constant-shaped selector and compare
			// dataset.juneauStripTab by plain string equality instead of concatenating tabId into the selector text.
			let btn = null;
			if (typeof document.querySelectorAll === "function") {
				const candidates = document.querySelectorAll('[role="tab"][data-juneau-strip-tab]');
				for (const c of candidates) {
					if (c?.dataset?.juneauStripTab === tabId) { btn = c; break; }
				}
			}
			if (btn && typeof btn.click === "function") {
				try { btn.click(); } catch (e) { /* host tab strip unavailable */ } // NOSONAR javascript:S2486 -- the host tab strip may be unavailable
			}
			try {
				if (typeof CustomEvent === "function")
					document.dispatchEvent(new CustomEvent("juneau:share-tab", { detail: { tab: tabId } }));
			} catch (error_) { /* CustomEvent unavailable in the harness */ } // NOSONAR javascript:S2486 -- CustomEvent is unavailable in some harnesses
		}

		const cols = ctx.optsColumns || [];
		const search = NS.search;
		const filters = state.filters || [];
		const seeded = ctx._seeded || { search: false, order: false, columns: [] };
		let touched = false;
		for (const f of filters) {
			if (f?.column == null || f.expr == null || String(f.expr) === "") continue;
			if (seeded.columns.includes(String(f.column))) {
				continue;
			}
			const expr = String(f.expr);
			let colIdx = -1;
			for (let c = 0; c < cols.length; c++) {
				if (cols[c]?.data != null && String(cols[c].data) === String(f.column)) {
					colIdx = c;
					break;
				}
			}
			if (colIdx < 0) continue;
			const api = ctx.dataTable.column(colIdx);
			if (!api || typeof api.search !== "function") continue;
			// Incomplete / invalid $-DSL must not blank the grid.
			const dsl = dslColumnInfo(ctx, api);
			const strict = dsl ? function (t) { return compileColumnExpr(ctx, dsl, t); } : null;
			const draft = evaluateColumnSearchDraft(expr, columnSearchMeta(ctx, api), search, strict);
			if (draft.incomplete || draft.rejected) continue;
			if (setColumnExpr(ctx, api, expr).ok) {
				touched = true;
				const header = typeof api.header === "function" ? api.header() : null;
				const icon = header?.querySelector?.(".juneau-view-col-search-icon");
				icon?.classList?.add("is-active");
			}
		}

		if (!seeded.search && state.search != null && String(state.search) !== "" && typeof ctx.dataTable.search === "function") {
			ctx.dataTable.search(String(state.search));
			touched = true;
		}
		let sortKeys = [];
		if (!seeded.order) {
			if (Array.isArray(state.sort)) {
				sortKeys = state.sort;
			} else if (state.sort) {
				sortKeys = [state.sort];
			}
		}
		const orderPairs = [];
		for (const key of sortKeys) {
			if (key?.column == null || key.dir == null) {
				continue;
			}
			let sortIdx = -1;
			for (let c = 0; c < cols.length; c++) {
				if (cols[c]?.data != null && String(cols[c].data) === String(key.column)) {
					sortIdx = c;
					break;
				}
			}
			if (sortIdx >= 0) {
				orderPairs.push([sortIdx, String(key.dir) === "desc" ? "desc" : "asc"]);
			}
		}
		if (orderPairs.length && typeof ctx.dataTable.order === "function") {
			ctx.dataTable.order(orderPairs.slice(0, sortKeyLimit(ctx)));
			touched = true;
		}
		if (touched && typeof ctx.dataTable.draw === "function") {
			ctx.dataTable.draw(false);
		}
	}

	/** Sync the address bar to the live shareable state (no-op under clean-address). */
	function syncShareableUrlState(table, ctx) {
		const U = NS.urlState;
		if (!U || typeof U.writeToAddressBar !== "function") return false;
		const clean = typeof U.cleanAddressEnabled === "function"
			? U.cleanAddressEnabled(ctx?.viewDef, table)
			: false;
		if (typeof U.syncPage === "function") {
			U.syncPage({ clean: clean });
		}
		if (!isShareablePrimaryTable(table, ctx?.viewDef)) {
			return false;
		}
		const state = collectLiveUrlState(table, ctx);
		return U.writeToAddressBar(window.history, window.location, state, { clean: clean });
	}

	/**
	 * Builds (and optionally copies) the shareable URL for the primary table — always carries {@code ?state=} even
	 * under clean-address. Hosts call this for Copy link.
	 */
	function buildShareableUrl(table, ctx) {
		const U = NS.urlState;
		if (!U || typeof U.buildShareUrl !== "function") return "";
		const c = ctx || table.__juneauCtx;
		return U.buildShareUrl(window.location, collectLiveUrlState(table, c));
	}

	function copyShareableUrl(table, ctx) {
		const U = NS.urlState;
		const url = buildShareableUrl(table, ctx);
		if (!U || typeof U.copy !== "function") return Promise.resolve({ ok: false, url: url });
		// The 4,096-character cap bounds the copied link only; the address bar and saved filters are not capped.
		if (typeof U.MAX_SHARE_URL_LENGTH === "number" && url.length > U.MAX_SHARE_URL_LENGTH) {
			return Promise.resolve({ ok: false, url: url, reason: "too-long" });
		}
		return U.copy(window.navigator, url).then(function (ok) { return { ok: !!ok, url: url }; });
	}

	/**
	 * Wires the Copy-link toolbar affordance beside the Columns gear, mirroring {@code NS.config.mountChooser}'s
	 * own DOM-construction pattern (same {@code .juneau-view-ribbon-btn} base class, same icon-then-text-fallback
	 * painting, same tooltip stamping) so the two buttons look and behave alike. Duplicates that module's tiny
	 * {@code paintChooserIcon} inline rather than importing it - this module and {@code juneau-config.js} are
	 * independently loadable, and a page with no {@code columnConfig} never loads the latter at all. Routed through
	 * {@code NS.init.copyShareableUrl} (the exported reference), so a test harness can spy this call. Idempotent:
	 * called from {@code constructTable} on first init AND every Apply rebuild, and a second call never duplicates
	 * the button.
	 */
	function mountCopyLinkButton(table, ctx, toolbarRow) {
		if (!ctx?.viewDef) return;
		const host = toolbarRow
			? (toolbarRow.querySelector(".juneau-view-toolbar-right") || toolbarRow)
			: (table.parentNode && (table.parentNode.querySelector(".juneau-view-toolbar-right") || table.parentNode));
		if (!host) return;
		if (host.querySelector?.(".juneau-view-copylink-btn")) return;
		const btn = buildCopyLinkButton(table, ctx);
		if (btn) host.appendChild(btn);
	}

	/**
	 * Builds the Copy-link button (not attached), or null when it should not show: no view, the visibility rule
	 * ({@link #isCopyLinkVisible}) says no, or there is no URL-state module to copy from.  Shared by the auto-mount
	 * and the ribbon's {@code linkButton} item so the markup is defined once.
	 */
	function buildCopyLinkButton(table, ctx) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		if (!ctx?.viewDef) return null;
		if (!isCopyLinkVisible(table, ctx.viewDef)) return null;
		// No URL-state module -> nothing to copy; don't render a button that can only fail.
		if (!NS.urlState || typeof NS.urlState.buildShareUrl !== "function") return null;

		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-ribbon-btn juneau-view-copylink-btn";
		stampChromeTip(btn, t("juneau.views.copyLink", "Copy link"));
		btn.textContent = t("juneau.views.copyLink", "Copy link");
		const markup = typeof NS.icons?.resolveIcon === "function" ? NS.icons.resolveIcon("link") : null;
		if (markup != null && typeof DOMParser === "function") {
			try {
				const doc = new DOMParser().parseFromString(markup, "image/svg+xml");
				const svg = doc.documentElement;
				if (svg?.tagName?.toLowerCase() === "svg") {
					btn.textContent = "";
					btn.appendChild(document.importNode ? document.importNode(svg, true) : svg);
				}
			} catch (e) { /* text fallback already applied */ } // NOSONAR javascript:S2486 -- documented best-effort fallback; the text label is already painted
		}
		btn.addEventListener("click", function () {
			NS.init.copyShareableUrl(table, ctx).then(function (result) {
				let message = ANNOUNCE.linkCopied;
				if (!result.ok) {
					message = result.reason === "too-long" ? ANNOUNCE.linkTooLong : ANNOUNCE.linkCopyFailed;
				}
				announce(table, message);
			}).catch(function () {
				announce(table, ANNOUNCE.linkCopyFailed);
			});
		});
		return btn;
	}

	/**
	 * Wires live address-bar sync and open precedence for the primary table. Nested / non-primary
	 * tables are a no-op. Idempotent per table.
	 */
	function wireShareableUrlState(table, ctx) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		if (!table || !ctx?.dataTable) return;
		if (!isShareablePrimaryTable(table, ctx.viewDef)) return;
		if (table.dataset?.juneauUrlStateWired === "1") return;
		if (table.dataset) table.dataset.juneauUrlStateWired = "1";

		const U = NS.urlState;
		if (!U) return;

		// apply ?state= once per table lifetime (not again on every View-Settings Apply rebuild).
		if (!ctx._urlStateOpenApplied) {
			ctx._urlStateOpenApplied = true;
			const fromUrl = typeof U.readFromSearch === "function" ? U.readFromSearch(window.location.search) : null;
			const resolve = (typeof NS.config?.resolveShareableOpenState === "function")
				? NS.config.resolveShareableOpenState
				: U.resolveOpenState;
			const openState = typeof resolve === "function" ? resolve(fromUrl, null) : fromUrl;
			if (openState && !(typeof U.isEmptyState === "function" && U.isEmptyState(openState)))
				applyShareableOpenState(table, ctx, openState);
		}

		const onLiveChange = function (e) {
			if (e?.target && e.target !== table) return;
			syncShareableUrlState(table, ctx);
		};
		if (typeof ctx.dataTable.on === "function") {
			ctx.dataTable.on("order.dt", onLiveChange);
			ctx.dataTable.on("search.dt", onLiveChange);
		}
		// Reflect the post-open state once (skipped under clean-address).
		syncShareableUrlState(table, ctx);
		applyUrlStateDirectives(table, ctx);
		// Back / Forward: re-read the registered directives from the address bar, re-apply them, and refetch.
		if (U.directiveNames?.().length && typeof window.addEventListener === "function") {
			ctx._popstateHandler = function () {
				const st = U.readFromSearch(window.location.search);
				ctx.urlExt = { ...st?.ext };
				announceUrlStateStatus(table, ctx);
				applyUrlStateDirectives(table, ctx);
				if (ctx.dataTable) reloadTableData(ctx.dataTable);
			};
			window.addEventListener("popstate", ctx._popstateHandler);
		}
	}

	/**
	 * Client mode only: installs a DataTables {@code ext.search} filter, scoped to {@code table}, that applies the
	 * active column-scoped ribbon options through {@code NS.ribbon.clientRowFilter}.  Defines
	 * {@code ctx.refreshRibbonRowFilter}, which ctx.redraw calls before drawing.  The filter is removed when the
	 * DataTable is destroyed (re-init installs a fresh one).  No-op for a ribbon with no column-scoped entries.
	 *
	 * @param {HTMLTableElement} table the table element.
	 * @param {object} viewDef the view definition.
	 * @param {object} ctx the table context (activeState, optsColumns).
	 * @example
	 *   installClientRibbonFilter(table, viewDef, ctx);   // before $(table).DataTable(opts)
	 *   ctx.activeState["dropped-only"] = true; ctx.redraw();   // only DROPPED rows remain visible
	 */
	function installClientRibbonFilter(table, viewDef, ctx) {
		const $ = window.jQuery;
		const columnScoped = (viewDef.ribbon || []).some(function (a) {
			return (a.type === "option" && a.column != null)
				|| (a.type === "optionGroup" && (a.options || []).some(function (o) { return o.column != null; }));
		});
		if (!columnScoped) return;
		if (!NS.search?.createEngine || !NS.ribbon?.clientRowFilter) {
			error("Juneau view '" + viewDef.id + "': client-mode ribbon options need juneau-search.js and juneau-ribbon.js loaded; ribbon filters are not applied.");
			return;
		}
		const typedColumns = function () {
			return (ctx.optsColumns || []).map(function (c) {
				const def = (viewDef.columns || []).find(function (v) { return v.data === c?.data; });
				return { data: c?.data, type: def?.search?.type };
			});
		};
		ctx.refreshRibbonRowFilter = function () {
			const merged = NS.ribbon.mergeColumnSearches({}, NS.ribbon.ribbonColumnSearches(viewDef, ctx.activeState, ctx.optsColumns));
			ctx._ribbonRowFilter = NS.ribbon.clientRowFilter(merged, typedColumns(), NS.search.createEngine);
		};
		const filter = function (settings, _searchData, _dataIndex, rowData) {
			if (settings.nTable !== table) return true;
			return ctx._ribbonRowFilter ? ctx._ribbonRowFilter(rowData) : true;
		};
		$.fn.dataTable.ext.search.push(filter);
		$(table).one("destroy.dt", function () {
			const i = $.fn.dataTable.ext.search.indexOf(filter);
			if (i >= 0) $.fn.dataTable.ext.search.splice(i, 1);
		});
		ctx.refreshRibbonRowFilter();
	}

	function constructTable(table, viewDef, effectiveColumns, ctx) { // NOSONAR javascript:S3776 - the table construction sequence; its steps share local state
		const $ = window.jQuery;
		restoreHeaderShell(table, ctx);
		restoreFooterShell(table);
		clearReinitNotice(table);

		const deps = {
			parseRenderId: NS.parseRenderId,
			resolveRenderer: NS.resolveRenderer,
			warn: warn,
			effectiveColumns: effectiveColumns,
			hasRowDetail: !!findRowDetailTemplate(table),
			// The ribbon's live active-toggle state, read at REQUEST time; buildOptions turns it into body column
			// searches / URL params through window.JuneauViews.ribbon.
			ribbonActiveState: function () { return ctx.activeState || {}; },
			// Present ONLY for a nested table (set by prepareNestedTable); a top-level view leaves it undefined so
			// buildOptions merges no parent-scope parameter.
			nestedScope: ctx.nestedScope,
			// The view table, so a server-mode data request can carry the CSRF token (read per request).
			table: table,
			// Request params contributed by registered ?state= directives (window / ids / day), read at REQUEST time.
			urlStateParams: function () { return urlStateRequestParams(ctx); },
			// The footer totals a server-mode request asks for (or null when the last totals still stand), read at REQUEST time.
			footerAggregates: function (d) { return footRequestAggregates(table.__juneauFoot, d, urlStateRequestParams(ctx)); },
			// The row grouping a server-mode request asks for (or null when the last group totals still stand), read at REQUEST time.
			groupRequest: function (d) { return groupRequest(table.__juneauGroup, d, urlStateRequestParams(ctx), footColumns(viewDef)); }
		};
		prepareUrlStateDirectives(table, viewDef, ctx);

		const opts = buildOptions(viewDef, deps);
		assembleFullColumnArray(opts, viewDef, ctx);
		footPrepare(table, ctx);
		groupPrepare(table, ctx, opts);
		ctx.optsColumns = opts.columns;
		ctx.effectiveColumns = effectiveColumns;
		seedInitialState(table, opts, viewDef, ctx);
		// the one switch for client-side DSL evaluation - DataTables filters this table itself
		// (dataMode:'client', or inline `rows`, which forces serverSide:false whatever the dataMode says).
		ctx.clientFiltered = !opts.serverSide;

		// DataTables treats column.title as HTML.  When juneau-config.js is present, strip titles from the
		// opts array and paint header text with textContent after boot so a user label override cannot XSS.
		if (NS.config && typeof NS.config.sanitizeColumnTitlesForDataTables === "function")
			NS.config.sanitizeColumnTitlesForDataTables(opts.columns);

		if (ctx.clientFiltered) installClientRibbonFilter(table, viewDef, ctx);
		ctx.rowCache = table.__juneauRowCache || null;
		ctx.dataTable = $(table).DataTable(opts);
		if (ctx.rowCache) ctx.rowCache.redraw = function () { if (ctx.dataTable) ctx.dataTable.draw(false); };
		// re-anchor relative-duration column filters ($gte(-24h)) on every data reload.
		if (ctx.clientFiltered && typeof ctx.dataTable.on === "function")
			ctx.dataTable.on("xhr.dt", function () { ctx._searchNow = Date.now(); });
		if (NS.config && typeof NS.config.paintHeaderTitles === "function")
			NS.config.paintHeaderTitles(table, effectiveColumns, ctx);
		bindColumnLayoutListeners(table);
		bindKeyboardGrid(table, ctx);
		wireHeaderSortSearch(table, ctx);
		// The header wiring adds sort controls with their own tab stops; fold them into the single grid stop.
		gridRefresh(table, ctx);
		if (ctx._detailInflight) bindDetailInflightDrawGuards(table, ctx);
		bindModelDrawHooks(table, ctx);
		bindFooter(table, ctx);
		bindGroup(table, ctx);
		ctx.redraw = function () {
			const d = ctx.dataTable;
			if (!d) return;
			// This draw is the operator's, not the timer's - clear the marker so a poll still in flight cannot make
			// ctx._shouldCancelPollDraw swallow a refresh that was explicitly asked for.
			ctx._pollDrawPending = false;
			if (ctx.refreshRibbonRowFilter) ctx.refreshRibbonRowFilter();
			if (d.ajax) reloadTableData(d); else d.draw();
		};
		ctx.collapseAllDetailRows = function () { collapseAllDetailRows(table, ctx); };

		if (ctx.selectionState) wireSelectionAndBulkToolbar(table, ctx);

		const pill = buildPagingPill(viewDef, ctx);
		ctx.hasRowDetail = deps.hasRowDetail;
		installServerExport(ctx, viewDef);
		installCopy(ctx, viewDef);
		const bar = NS.ribbon?.build ? NS.ribbon.build(viewDef, ctx) : null;

		const wrapper = findViewWrapper(table);
		const toolbarRow = wrapper ? buildToolbarRow(wrapper, pill, bar) : null;
		// The search item's handle follows the filter box that took its slot (or goes when there is none).
		if (bar && ctx._ribbonOwns?.search) {
			const mt = NS.tables && typeof NS.tables.handle === "function" ? NS.tables.handle(table) : null;
			const searchDecl = (viewDef.ribbon || []).find(function (r) { return r?.type === "search"; });
			const sh = mt?.ribbon?.item(searchDecl?.id != null ? String(searchDecl.id) : "search");
			const fe = toolbarRow?.querySelector(".dataTables_filter, .dt-search");
			if (sh) { if (fe) sh._attach(fe); else sh._destroy(); }
		}

		wireToolbarLeftCluster(toolbarRow, ctx);
		wireTablePolling(table, ctx, viewDef, toolbarRow);
		wireRowCacheChip(table, ctx, toolbarRow);

		// Chooser affordance: no-op when juneau-config.js is absent (v4 JS without the opt-in file).
		if (viewDef.columnConfig && typeof NS.config?.mountChooser === "function" && !ctx._ribbonOwns?.columnSettings)
			NS.config.mountChooser(table, ctx, toolbarRow);

		// Last, so the bulk toolbar row is inserted once the toolbar row is fully built.
		wireToolbarRightClusterBulk(toolbarRow, ctx);

		// Copy-link affordance (framework parity): independent of columnConfig - shown by default on the page's
		// primary view (isCopyLinkVisible), with its own opt-outs (viewDef.primary === false / copyLink === false).
		if (!ctx._ribbonOwns?.linkButton) mountCopyLinkButton(table, ctx, toolbarRow);

		// Shareable URL facet: live address-bar sync + open restore for the primary table.
		// View Settings stay in the page-state store; this never writes them into ?state=.
		wireShareableUrlState(table, ctx);

		// DT1 table-overflow-wrap discipline: DT1 gets its own JS-inserted scroll box (no-op on DT2 — the flex
		// .dt-layout-cell already scrolls via CSS), then the scroll region gets an overflow-detected tabindex.
		ensureTableScroll(table, ctx);
		applyScrollRegionA11y(table, ctx);
		initColumnLayout(table, ctx);
		bindTable(table, ctx);
	}

	/**
	 * Re-runnable DataTable constructor.  First construct skips teardown; Apply / programmatic rebuild runs the
	 * 9-step teardown first.  Single-slot latest-wins mutex: a second Apply while running replaces
	 * {@code ctx._reinitPending} and never starts a concurrent teardown.
	 */
	function buildTable(table, viewDef, effectiveColumns, ctx) {
		const $ = window.jQuery;
		if (!$?.fn?.DataTable) return { ok: false, reason: "no-datatables" };

		if (ctx._reinitRunning) {
			ctx._reinitPending = { viewDef: viewDef, effectiveColumns: effectiveColumns };
			return { ok: true, coalesced: true };
		}

		const already = !!$?.fn?.dataTable?.isDataTable?.(table);
		if (already) {
			if (hasInFlightRow(table) || hasJobRow(table) || ctx.exportJobActive === true || ctx.exportBusy === true) {
				renderReinitNotice(table, t("juneau.views.finishInProgress", "Finish the in-progress action first."));
				return { ok: false, reason: "in-flight" };
			}
			ctx._reinitRunning = true;
			teardownTable(table, ctx, true);
		}

		try {
			constructTable(table, viewDef, effectiveColumns, ctx);
			return { ok: true };
		} finally {
			if (already) {
				ctx._reinitRunning = false;
				if (ctx._reinitPending) {
					const pending = ctx._reinitPending;
					ctx._reinitPending = null;
					buildTable(table, pending.viewDef, pending.effectiveColumns, ctx);
				}
			}
		}
	}

	// ==================================================================================================================
	// NESTED TABLES  (a DataTables view inside a row-detail section, scoped to its parent row, capped at depth 2)
	// ==================================================================================================================

	/**
	 * Finds a nested table's VIEW_META sidecar within its wrapper.  Unlike a top-level view (whose sidecar carries a
	 * minted {@code id="juneau-view:<id>"} and is found via getElementById), a nested sidecar carries NO html id (a
	 * {@code <template>} clone would collide) and is instead a SIBLING of the nested {@code <table>} tagged with
	 * {@code data-juneau-nested-meta="<viewId>"}.  Matches on that attribute; falls back to the first meta node in
	 * the wrapper so a mint-time id/attr skew degrades to "wrong-but-present" rather than a silent no-init.
	 */
	function findNestedSidecar(wrap, id) {
		if (!wrap || typeof wrap.querySelectorAll !== "function") return null;
		const cands = wrap.querySelectorAll("[" + NESTED_META_ATTR + "]");
		for (const cand of cands)
			if (cand.getAttribute(NESTED_META_ATTR) === id) return cand;
		return cands.length ? cands[0] : null;
	}

	/**
	 * This wrapper's table depth: the page's root table is depth 1, so a lone nested wrapper is depth 2 and a nested
	 * wrapper reached through another nested wrapper (i.e. cloned into a depth-2 table's own detail panel) is depth 3.
	 */
	function nestedTableDepth(wrap) {
		let enclosing = 0;
		for (let n = wrap; n; n = n.parentNode)
			if (n.nodeType === 1 && n.getAttribute?.(NESTED_ATTR) === "1")
				enclosing++;
		return enclosing + 1;
	}

	/**
	 * Constructs ONE nested DataTables view from its wrapper.  Idempotent: a wrapper already inited (its table carries
	 * {@code data-juneau-nested-init}) is skipped.  Fail-loud + fail-closed on a depth violation, a contract mismatch,
	 * or a malformed/absent sidecar - it renders a banner (or logs) and withholds just this one table, never throwing
	 * into the caller's detail-panel flow.
	 *
	 * <p>A depth-2 nested table runs the SAME init path a root table runs - row detail, cell popovers, row actions,
	 * and (when the server stamped {@code SELECT_ATTR}) its own live selection state.  Two affordances are clamped off
	 * instead, because they belong to the enclosing table alone: {@code columnConfig} (the column chooser and its
	 * column configuration) and {@code pollIntervalMs} (a nested table refreshes with its parent, not on its own
	 * timer).  A nested mutating action rides the token the server painted onto this table from the enclosing
	 * response; a token-less nested table refuses visibly rather than submitting.  The parent-row scope is applied by
	 * seeding {@code ctx.nestedScope}, which buildOptions merges into the request in both data modes (a re-derived
	 * URL query parameter in server mode, the GET's data object in client mode).
	 */
	function prepareNestedTable(wrap, parentId) {
		if (!wrap || typeof wrap.querySelector !== "function") return;
		const table = wrap.querySelector("table[data-juneau-view]");
		if (!table || table.getAttribute(NESTED_INIT_ATTR) === "1") return;

		const depth = nestedTableDepth(wrap);
		if (depth > MAX_NESTED_DEPTH) {
			const m = "Juneau nested table: nesting depth " + depth + " exceeds the maximum of " + MAX_NESTED_DEPTH +
				". Refusing to init.";
			error(m);
			renderBanner(table, m);
			return;
		}

		const nestedContract = wrap.getAttribute(NESTED_CONTRACT_ATTR);
		if (nestedContract !== JUNEAU_NESTED_CONTRACT_VERSION) {
			const m = "Juneau nested table: shell contract version mismatch (page='" + nestedContract +
				"', runtime='" + JUNEAU_NESTED_CONTRACT_VERSION + "'). Refusing to init - reload to clear a stale cached script.";
			error(m);
			renderBanner(table, m);
			return;
		}

		const id = table.dataset.juneauView;
		const sidecar = findNestedSidecar(wrap, id);
		if (!sidecar) { error("Juneau nested table '" + id + "': missing nested sidecar; refusing to init."); return; }

		let viewDef;
		try {
			viewDef = JSON.parse(sidecar.textContent);
		} catch (e) { // NOSONAR javascript:S2486 -- the failure is reported via error() just below
			error("Juneau nested table '" + id + "': malformed nested sidecar; refusing to init.");
			renderBanner(table, "Juneau nested table '" + id + "': malformed configuration.");
			return;
		}

		if (viewDef.contractVersion !== JUNEAU_VIEW_CONTRACT_VERSION) {
			const m = "Juneau nested table '" + id + "': view contract version mismatch (page='" +
				viewDef.contractVersion + "', runtime='" + JUNEAU_VIEW_CONTRACT_VERSION + "'). Refusing to init.";
			error(m);
			renderBanner(table, m);
			return;
		}

		const $ = window.jQuery;
		if (!$?.fn?.DataTable) {
			warn("Juneau nested table '" + id + "': jQuery/DataTables not present; cannot bind.");
			return;
		}

		// Parent-only affordances (defensive - the server already forbids columnConfig on a nested view).  rowActions
		// and details are deliberately NOT nulled: a depth-2 nested table is a full view.
		viewDef.columnConfig = null;
		viewDef.pollIntervalMs = null;

		table.setAttribute(NESTED_PARENT_ID_ATTR, parentId == null ? "" : String(parentId));
		const scopeParam = wrap.getAttribute(NESTED_SCOPE_PARAM_ATTR) || "parentId";
		// Live selection state, read from the attributes the server stamped on THIS table (never from VIEW_META) -
		// exactly as a root table reads them.  Bulk mutation is deliberately not consulted: it stays on the parent.
		const selectionState = hasSelection(table)
			? {
				selected: new Set(),
				rowIdField: table.getAttribute(ROW_ID_FIELD_ATTR),
				scope: table.getAttribute(SELECT_SCOPE_ATTR) || "persistent",
				labelField: table.getAttribute(SELECT_LABEL_FIELD_ATTR) || null,
				selectableWhen: readSelectableWhen(id, table),
				snapshots: {}
			}
			: null;

		const ctx = {
			table: table,
			viewDef: viewDef,
			dataTable: null,
			_dialogStack: [],
			activeState: NS.ribbon?.loadPersistedState ? NS.ribbon.loadPersistedState(viewDef) : {},
			selectionState: selectionState,
			nested: true,
			nestedDepth: depth,
			nestedScope: {
				param: scopeParam,
				// Read at REQUEST time off the live attribute so a re-init against a different parent stays correct.
				parentId: function () { return table.getAttribute(NESTED_PARENT_ID_ATTR); }
			},
			_jobSources: new Set(),
			_pollTimers: [],
			_reinitPending: null,
			_reinitRunning: false,
			redraw: function () {
				const d = ctx.dataTable;
				if (!d) return;
				if (ctx.refreshRibbonRowFilter) ctx.refreshRibbonRowFilter();
				if (d.ajax) reloadTableData(d); else d.draw();
			}
		};
		table.__juneauCtx = ctx;
		table.setAttribute(NESTED_INIT_ATTR, "1");

		// The parent table's init path, in the same order (see beginInitTable) - minus the bulk branch.
		if (findRowDetailTemplate(table))
			initDetailsExpander(table, ctx, viewDef);
		initCellPopover(table, ctx, viewDef);
		initInlineEdit(table, ctx, viewDef);
		if (viewDef.rowActions?.length)
			initRowActions(table, viewDef, ctx);
		if (selectionState)
			initSelection(table, ctx);

		const effective = resolveEffectiveColumns(viewDef, null);
		buildTable(table, viewDef, effective, ctx);
	}

	/** columns.adjust() an already-inited nested table (needed after its pane transitions from hidden to visible). */
	function adjustNestedColumns(table) {
		const ctx = table?.__juneauCtx;
		if (ctx?.dataTable?.columns)
			try { ctx.dataTable.columns.adjust(); } catch (e) { /* not yet drawable */ } // NOSONAR javascript:S2486 -- best-effort resize; the table may not be drawable yet
	}

	/**
	 * Inits (or, if already inited, re-measures) every nested table within a single now-visible pane.  Called from
	 * the detail strip's tab-activation callback: a nested table constructed while its pane was hidden would compute
	 * zero-width columns, so a hidden pane's table waits here for its tab to be shown.
	 */
	function activateNestedTablesInPane(pane, parentId) {
		if (!pane || typeof pane.querySelectorAll !== "function") return;
		const wraps = pane.querySelectorAll("[" + NESTED_ATTR + "]");
		Array.prototype.forEach.call(wraps, function (wrap) {
			const table = wrap.querySelector("table[data-juneau-view]");
			if (table?.getAttribute(NESTED_INIT_ATTR) === "1")
				adjustNestedColumns(table);
			else
				prepareNestedTable(wrap, parentId);
		});
	}

	/**
	 * Inits nested tables that live in a currently-VISIBLE detail pane (called once, right after the parent detail
	 * GET succeeds).  A nested table inside a hidden tab pane is deliberately left for its tab's activation.
	 */
	function initNestedTablesInVisiblePanes(panel, parentId) {
		if (!panel || typeof panel.querySelectorAll !== "function") return;
		const wraps = panel.querySelectorAll("[" + NESTED_ATTR + "]");
		Array.prototype.forEach.call(wraps, function (wrap) {
			const sec = typeof wrap.closest === "function" ? wrap.closest("[data-juneau-detail-section]") : null;
			if (sec?.hidden) return;   // hidden tab pane - defer to tab activation
			prepareNestedTable(wrap, parentId);
		});
	}

	/**
	 * Destroys every inited nested DataTable within {@code root} (a detail panel or a whole parent table subtree).
	 * Called before the parent's child-row DOM is discarded - on collapse, on re-expand, and (via preDraw.dt) on any
	 * parent redraw - so nested DataTable instances never leak their listeners with the detached nodes.  Clears the
	 * init marker so a subsequent re-expand rebuilds cleanly.
	 *
	 * <p>DEPTH-FIRST: the query returns document order (a table before any table inside its own open detail panel),
	 * so the sweep runs in REVERSE - every descendant table is destroyed before the table whose panel holds it, and a
	 * descendant's timers/ajax handles can never be orphaned by its ancestor's destroy.
	 */
	function teardownNestedTables(root) {
		if (!root || typeof root.querySelectorAll !== "function") return;
		const tables = root.querySelectorAll("table[data-juneau-view][" + NESTED_INIT_ATTR + "]");
		for (let i = tables.length - 1; i >= 0; i--) {
			const t = tables[i];
			const ctx = t.__juneauCtx;
			if (ctx) {
				try { teardownTable(t, ctx); } catch (e) { /* already gone */ } // NOSONAR javascript:S2486 -- best-effort teardown; the table may already be gone
				t.__juneauCtx = null;
			}
			t.removeAttribute(NESTED_INIT_ATTR);
		}
	}

	/**
	 * Mints per-row DOM identity on the nested shells a just-cloned detail panel carries.
	 *
	 * <p>The server emits a nested {@code <table>} and its VIEW_META sidecar with NO html {@code id} (a
	 * {@code <template>} clone would collide the moment a second row expands), and {@code data-juneau-view} stays the
	 * author's {@code ViewDef.id} - so it is NOT unique either.  Identity is therefore per expanded row INSTANCE and
	 * minted here, qualified by the parent row id and the table's depth: {@code <viewId>:<parentRowId>:<depth>}, with
	 * the sidecar taking the same suffix under the usual {@code juneau-view:} prefix.  Because the suffix is always
	 * present, a nested sidecar can never shadow a page-level {@code juneau-view:<viewId>} lookup for a root table
	 * that happens to share the author id.
	 *
	 * <p>Runtime lookups on a nested table must still be scoped to the enclosing panel (that is what
	 * {@link #findNestedSidecar} and the ownership helpers do); the minted ids exist for the DOM's own uniqueness
	 * rules, testability, and a11y references - never as a document-wide selector seam.
	 */
	function mintNestedIdentity(panel, parentRowId, depth) {
		if (!panel || typeof panel.querySelectorAll !== "function") return;
		const suffix = ":" + (parentRowId == null ? "" : String(parentRowId)) + ":" + depth;
		Array.prototype.forEach.call(panel.querySelectorAll("[" + NESTED_ATTR + "]"), function (wrap) {
			const table = wrap.querySelector("table[data-juneau-view]");
			if (!table) return;
			const id = table.dataset.juneauView + suffix;
			table.setAttribute("id", id);
			const sidecar = findNestedSidecar(wrap, table.dataset.juneauView);
			if (sidecar) sidecar.setAttribute("id", "juneau-view:" + id);
		});
	}

	/**
	 * The sidecar KEY for a top-level table: the element id the server minted onto the table, which is the author's
	 * {@code ViewDef.id} for a standalone table but is qualified by the enclosing card (and grid, when the grid
	 * assembled it) for a table hosted in a card - so two cards hosting the same authored view carry two distinct
	 * sidecars.  Falls back to the {@code data-juneau-view} author id when a table carries no minted id at all.
	 */
	function viewSidecarKey(table) {
		const minted = table.getAttribute("id");
		return minted?.length ? minted : table.dataset.juneauView;
	}

	/**
	 * Resolves a sidecar node by element id, preferring a lookup SCOPED to the enclosing card {@code <article>} and
	 * falling back to the document only for a table that is not in a card.  The scoped branch is what keeps a card's
	 * table reading its own configuration even if a page elsewhere happens to mint a colliding id.
	 */
	function findSidecarNode(elementId, table) {
		const card = typeof table?.closest === "function" ? table.closest("[" + CARD_MARKER + "]") : null;
		if (typeof card?.querySelector === "function") {
			const scoped = card.querySelector("[id=\"" + elementId + "\"]");
			if (scoped) return scoped;
		}
		return typeof document !== "undefined" && typeof document.getElementById === "function"
			? document.getElementById(elementId) : null;
	}

	// Parses + validates the view's JSON sidecar; a malformed sidecar or a contract-version mismatch paints a
	// visible banner and refuses to init, returning null.
	function loadTableViewDef(table, id, sidecar) {
		let viewDef;
		try {
			viewDef = JSON.parse(sidecar.textContent);
		} catch (e) { // NOSONAR javascript:S2486 -- the failure is reported via error() just below
			error("Juneau view '" + id + "': malformed JSON sidecar; refusing to init.");
			renderBanner(table, "Juneau view '" + id + "': malformed configuration.");
			return null;
		}
		if (viewDef.contractVersion !== JUNEAU_VIEW_CONTRACT_VERSION) {
			const m = "Juneau view '" + id + "': contract version mismatch (page='" + viewDef.contractVersion +
				"', runtime='" + JUNEAU_VIEW_CONTRACT_VERSION + "'). Refusing to init - reload to clear a stale cached script.";
			error(m);
			renderBanner(table, m);
			return null;
		}
		return viewDef;
	}

	function initTableWidgets(table, ctx, viewDef) {
		if (findRowDetailTemplate(table)) initDetailsExpander(table, ctx, viewDef);
		initCellPopover(table, ctx, viewDef);
		initInlineEdit(table, ctx, viewDef);
		if (viewDef.rowActions?.length) initRowActions(table, viewDef, ctx);
	}

	function resolveTableBulkDef(ctx, key, table, id) { // NOSONAR javascript:S1481 -- bulk-def seam; kept for source-scan tests.
		if (!hasBulk(table)) return;
		const bulkDef = readBulkDef(key, table);
		if (!bulkDef) {
			ctx._bulkError = "Juneau view '" + id + "': missing or malformed bulk-actions sidecar; bulk mutation withheld.";
			error(ctx._bulkError);
		} else if (bulkDef.contractVersion !== JUNEAU_BULK_CONTRACT_VERSION) {
			ctx._bulkError = "Juneau view '" + id + "': bulk-actions contract version mismatch (page='" +
				bulkDef.contractVersion + "', runtime='" + JUNEAU_BULK_CONTRACT_VERSION + "'); bulk mutation withheld.";
			error(ctx._bulkError);
		} else {
			ctx._bulkDef = bulkDef;
		}
	}

	/**
	 * Inits a table from an already-loaded VIEW_META object.  Assumes CSRF/selection/bulk attrs, wrapper
	 * layout, optional detail {@code <template>}, and optional QuickStats are already stamped.
	 * {@code extras.bulk} is the envelope bulk object (slot path) or the sidecar parse (HTML path); mismatch
	 * withholds bulk only.
	 */
	function initTableFromDef(table, viewDef, extras) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
		extras = extras || {};
		const $ = window.jQuery;
		if ($?.fn?.dataTable?.isDataTable(table)) return;
		if (configDeferred.has(table)) return;
		const id = table.dataset.juneauView;
		if (viewDef?.contractVersion !== JUNEAU_VIEW_CONTRACT_VERSION) {
			const m = "Juneau view '" + id + "': contract version mismatch (page='" +
				(viewDef?.contractVersion) + "', runtime='" + JUNEAU_VIEW_CONTRACT_VERSION
				+ "'). Refusing to init - reload to clear a stale cached script.";
			error(m);
			renderBanner(table, m);
			return;
		}

		if (!$?.fn?.DataTable) {
			warn("Juneau view '" + id + "': jQuery/DataTables not present; cannot bind.");
			return;
		}

		const activeState = NS.ribbon?.loadPersistedState ? NS.ribbon.loadPersistedState(viewDef) : {};
		const selectionState = hasSelection(table)
			? {
				selected: new Set(),
				rowIdField: table.getAttribute(ROW_ID_FIELD_ATTR),
				scope: table.getAttribute(SELECT_SCOPE_ATTR) || "persistent",
				labelField: table.getAttribute(SELECT_LABEL_FIELD_ATTR) || null,
				selectableWhen: readSelectableWhen(id, table),
				snapshots: {}
			}
			: null;

		const ctx = {
			table: table,
			viewDef: viewDef,
			dataTable: null,
			_dialogStack: [],
			activeState: activeState,
			selectionState: selectionState,
			_jobSources: new Set(),
			_pollTimers: [],
			_reinitPending: null,
			_reinitRunning: false,
			redraw: function () {
				const d = ctx.dataTable;
				if (!d) return;
				if (ctx.refreshRibbonRowFilter) ctx.refreshRibbonRowFilter();
				if (d.ajax) reloadTableData(d); else d.draw();
			}
		};
		table.__juneauCtx = ctx;
		ctx.bus = findBus(table);

		initTableWidgets(table, ctx, viewDef);

		if (selectionState) {
			initSelection(table, ctx);
			if (hasBulk(table)) {
				const bulkDef = extras.bulk;
				if (!bulkDef) {
					ctx._bulkError = "Juneau view '" + id + "': missing or malformed bulk-actions sidecar; bulk mutation withheld.";
					error(ctx._bulkError);
				} else if (bulkDef.contractVersion !== JUNEAU_BULK_CONTRACT_VERSION) {
					ctx._bulkError = "Juneau view '" + id + "': bulk-actions contract version mismatch (page='" +
						bulkDef.contractVersion + "', runtime='" + JUNEAU_BULK_CONTRACT_VERSION + "'); bulk mutation withheld.";
					error(ctx._bulkError);
				} else {
					ctx._bulkDef = bulkDef;
				}
			}
		}

		function go(open) {
			// The opening saved filter's own view snapshot, when it has one, is the preferred restore source; else the
			// per-table View Settings blob (the one `applyDraft` writes on EVERY Apply) is.  A facet whose tab is hidden
			// by `columnConfig: {tabs:[...]}` is never restored from it, even if a (possibly stale) blob for it exists.
			// Gated on columnConfig: a table without the chooser never applies (or deletes) a stored blob.  The
			// `reset` flag rides on the memoized result and is surfaced by the chooser's single seed point
			// (mountChooser -> ctx._configResetNotice), so go() need not consume it.
			const resolved = (viewDef.columnConfig && typeof NS.config?.resolveLastAppliedViewSettings === "function")
				? NS.config.resolveLastAppliedViewSettings(table, ctx)
				: { draft: null, reset: false };
			const visible = (typeof NS.config?.visibleConfigTabs === "function")
				? NS.config.visibleConfigTabs(viewDef)
				: ["view", "search", "sort", "options"];
			const tabOn = function (tab) { return visible.includes(tab); };
			// The entry the table opens with brings its own view snapshot, which wins over the page-state blob.
			const openView = open?.state?.view || null;
			const draft = openView || resolved.draft;
			const viewSaved = (draft && tabOn("view")) ? draft : null;
			ctx._layoutDraft = viewSaved;
			if (open?.state) {
				seedOpenState(ctx, open.state, open.name);
			}
			let effective = resolveEffectiveColumns(viewDef, viewSaved);
			let effectiveViewDef = viewDef;
			if (draft && tabOn("sort") && draft.sort?.length)
				effectiveViewDef = { ...viewDef, defaultOrder: defaultOrderFromSort(draft.sort) };
			if (draft?.search && tabOn("search") && typeof NS.config?.applySearchMembershipToColumns === "function") {
				effective = NS.config.applySearchMembershipToColumns(effective, draft.search);
			}
			// Routed through the NS.init export (rather than the closed-over `buildTable` reference directly) so
			// a test harness can observe this call the same way it already observes applyView's.
			NS.init.buildTable(table, effectiveViewDef, effective, ctx);
			if (draft?.options && tabOn("options")) {
				applyRestoredOptionsToLiveGrid(table, ctx, draft.options);
			}
			if (open?.state) {
				finishOpenState(ctx, open);
			}
		}

		const lookup = function () { return openEntryRace(table, ctx, viewDef, go); };
		const wantsLookup = viewDef.columnConfig || (Array.isArray(viewDef.filterPresets) && viewDef.filterPresets.length);
		if (wantsLookup && typeof NS.config?.resolveOpenEntryAsync === "function") {
			return lookup();
		}
		if (wantsLookup) {
			return deferUntilConfig(table, lookup, function () { go(null); });
		}
		go(null);
	}

	/**
	 * Merges the opening entry's ribbon options into the table's own state BEFORE the grid is built, so the first
	 * request already carries them, and hands its search / sort / column filters to the initial-state seam.  Options
	 * this table lacks are skipped.  Nothing is persisted: opening an entry does not rewrite the ribbon's stored choices.
	 */
	function seedOpenState(ctx, state, name) {
		Object.keys(state.options || {}).forEach(function (id) {
			const item = ribbonOptionItem(ctx.viewDef, id);
			if (!item) {
				return;
			}
			const v = state.options[id];
			if (item.type === "optionGroup" && v != null && !(item.options || []).some(function (o) { return o.id === v; })) {
				return;
			}
			ctx.activeState[id] = item.type === "option" ? !!v : v;
		});
		ctx.initialState = { search: state.search, order: state.order, columns: state.columns };
		if (name != null) {
			ctx._configActiveName = name;
		}
		ctx._configActiveState = state;
	}

	/**
	 * After the grid exists: column filters the seam did not seed (client mode, where the DSL engine installs them)
	 * go in through one in-memory draw, and the open is announced.
	 */
	function finishOpenState(ctx, open) {
		const seeded = ctx._seeded?.columns || [];
		const rest = {};
		Object.keys(open.state.columns || {}).forEach(function (k) {
			if (!seeded.includes(k) && liveDtIndex(k, ctx.optsColumns) >= 0) {
				rest[k] = open.state.columns[k];
			}
		});
		if (ctx.dataTable && Object.keys(rest).length) {
			applyFilterPatch(ctx.table, ctx, { columns: rest }, true);
		}
	}

	/**
	 * Waits for the open lookup, but never longer than {@code NS.config.OPEN_TIMEOUT}.  A lookup that is late builds the
	 * table without it; the entry then applies through the normal filter path once it arrives, and is announced.
	 */
	function openEntryRace(table, ctx, viewDef, go) {
		const lookup = NS.config.resolveOpenEntryAsync(table, viewDef);
		return new Promise(function (resolve) {
			let settled = false;
			const timer = setTimeout(function () {
				if (settled) {
					return;
				}
				settled = true;
				resolve(null);
			}, NS.config.OPEN_TIMEOUT || 1000);
			lookup.then(function (open) {
				if (settled) {
					if (open?.state && ctx.dataTable) {
						ctx._configActiveName = open.name;
						ctx._configActiveState = open.state;
						applyFilterState(ctx, open.state);
						if (typeof NS.config?.refreshSavedFilters === "function") {
							NS.config.refreshSavedFilters(ctx);
						}
						announce(table, ANNOUNCE.filterApplied(open.label));
					}
					return;
				}
				settled = true;
				clearTimeout(timer);
				resolve(open);
			}, function () {
				if (settled) {
					return;
				}
				settled = true;
				clearTimeout(timer);
				resolve(null);
			});
		}).then(go);
	}

	const configDeferred = new Map();

	/**
	 * Holds a {@code columnConfig} table whose build must wait for juneau-config.js (a shell-first page renders the
	 * card as soon as this script registers it, before the next script in the pack has run).  {@code withConfig} runs
	 * once when the config layer registers; {@code withoutConfig} runs if it never does, once the document has finished
	 * parsing, so a views-only page still renders (every column, no chooser).  Whichever fires first wins.
	 */
	function deferUntilConfig(table, withConfig, withoutConfig) {
		return new Promise(function (resolve, reject) {
			let fired = false;
			const fire = function (run) {
				if (fired) return;
				fired = true;
				configDeferred.delete(table);
				try { resolve(run()); } catch (err) { reject(err); }
			};
			configDeferred.set(table, function () { fire(withConfig); });
			if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", function () { fire(withoutConfig); });
			else setTimeout(function () { fire(withoutConfig); }, 0);
		});
	}

	/** Builds, with the config layer, every table that was waiting for juneau-config.js. */
	function flushLateConfigRebuilds() {
		if (typeof NS.config?.resolveOpenEntryAsync !== "function") {
			return;
		}
		for (const run of Array.from(configDeferred.values())) run();
	}

	function beginInitTable(table) {
		const id = table.dataset.juneauView;
		const key = viewSidecarKey(table);
		const sidecar = findSidecarNode(SIDECAR_ID_PREFIX + key, table);
		if (!sidecar) { error("Juneau view '" + id + "': missing JSON sidecar; refusing to init."); return; }

		const viewDef = loadTableViewDef(table, id, sidecar);
		if (!viewDef) return;
		const extras = {};
		if (hasBulk(table)) extras.bulk = readBulkDef(key, table);
		return initTableFromDef(table, viewDef, extras);
	}

	function renderSlotBanner(slot, message) {
		if (!slot) return;
		slot.textContent = "";
		const p = document.createElement("p");
		p.className = "juneau-view-error";
		p.textContent = message;
		slot.appendChild(p);
	}

	function fetchSlotEnvelope(url) {
		const fetchFn = window.fetch || fetch;
		return fetchFn(url, { credentials: "same-origin", headers: { Accept: "application/json" } })
			.then(function (resp) {
				if (!resp?.ok)
					throw new Error("Juneau slot: envelope GET failed (" + (resp?.status) + ").");
				return resp.text();
			})
			.then(function (text) {
				try {
					return JSON.parse(text);
				} catch (e) {
					throw new Error("Juneau slot: malformed JSON envelope.", { cause: e });
				}
			});
	}

	/**
	 * Builds the table widget into an empty slot from a URL or inline SLOT_META envelope, then inits it.
	 * Handshake / fetch failures paint a banner in {@code slot} and reject so the mount caller can log.
	 */
	function mountTableSlot(slot, tableValue) {
		slot.textContent = "";
		const loaded = typeof tableValue === "string" ? fetchSlotEnvelope(tableValue) : Promise.resolve(tableValue);
		return loaded.then(function (envelope) {
			return paintSlotTable(slot, envelope);
		}).catch(function (err) {
			const message = String(err?.message ? err.message : err);
			error(message);
			renderSlotBanner(slot, message);
		});
	}

	function paintSlotTable(slot, envelope) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		if (!envelope || typeof envelope !== "object")
			throw new Error("Juneau slot: envelope is not an object.");
		if (envelope.contractVersion !== JUNEAU_SLOT_CONTRACT_VERSION) {
			throw new Error("Juneau slot: contract version mismatch (page='" + envelope.contractVersion
				+ "', runtime='" + JUNEAU_SLOT_CONTRACT_VERSION + "'). Refusing to init.");
		}
		const viewDef = envelope.view;
		if (!viewDef || typeof viewDef !== "object")
			throw new Error("Juneau slot: missing view.");
		if (!viewDef.id || String(viewDef.id).trim() === "")
			throw new Error("Juneau slot: view.id is blank.");
		if (viewDef.contractVersion !== JUNEAU_VIEW_CONTRACT_VERSION) {
			throw new Error("Juneau view '" + viewDef.id + "': contract version mismatch (page='" +
				viewDef.contractVersion + "', runtime='" + JUNEAU_VIEW_CONTRACT_VERSION + "'). Refusing to init.");
		}
		const colliding = document.querySelector("table[data-juneau-view=\"" + viewDef.id + "\"]");
		if (colliding)
			throw new Error("Juneau slot: view.id '" + viewDef.id + "' collides with an existing table.");

		const extras = {};
		let bulkOk = true;
		if (envelope.bulk) {
			if (envelope.bulk.contractVersion !== JUNEAU_BULK_CONTRACT_VERSION) {
				error("Juneau view '" + viewDef.id + "': bulk-actions contract version mismatch; bulk mutation withheld.");
				bulkOk = false;
			} else extras.bulk = envelope.bulk;
		}

		let detail = envelope.detail;
		if (detail && detail.contractVersion !== JUNEAU_ROW_DETAIL_CONTRACT_VERSION) {
			error("Juneau view '" + viewDef.id + "': detail contract version mismatch; detail panel withheld.");
			detail = null;
		}

		let quickStats = envelope.quickStats;
		if (quickStats && quickStats.contractVersion !== JUNEAU_QUICKSTATS_CONTRACT_VERSION) {
			error("Juneau view '" + viewDef.id + "': QuickStats contract version mismatch; strip withheld.");
			quickStats = null;
		}

		const wrapper = document.createElement("div");
		wrapper.dataset.juneauLayout = envelope.layout || "wide";
		wrapper.dataset.juneauSlotTable = "1";

		if (quickStats) wrapper.appendChild(paintQuickStats(quickStats));

		const staticRows = Array.isArray(envelope.rows) && !viewDef.dataUrl ? envelope.rows : null;
		const table = buildSlotTableEl(viewDef, envelope.selection, detail, staticRows ? null : envelope.rows);
		// Rows-only table: the whole row objects are handed to DataTables as `opts.data` (buildOptions), so
		// `selection.rowIdField`, `{id}` tokens and rowClassRules see typed values and non-column fields.
		if (staticRows) table.__juneauRows = staticRows;
		copyRequestTokenOntoTable(slot, table);
		if (envelope.selection) {
			table.setAttribute(SELECT_ATTR, "1");
			table.setAttribute(ROW_ID_FIELD_ATTR, envelope.selection.rowIdField);
			table.setAttribute(SELECT_ALL_ATTR, envelope.selection.selectAll === false ? "0" : "1");
			stampSelectionExtras(table, viewDef.id, envelope.selection);
		} else if (envelope.rowIdField) {
			table.setAttribute(ROW_ID_FIELD_ATTR, envelope.rowIdField);
		}
		if (envelope.bulk && bulkOk)
			table.setAttribute(BULK_ATTR, "1");
		wrapper.appendChild(table);

		if (detail) wrapper.appendChild(buildDetailTemplate(detail, table));

		slot.appendChild(wrapper);
		return Promise.resolve(initTableFromDef(table, viewDef, extras));
	}

	/**
	 * Stamps the persistent-selection attributes (scope, label field) and the selectableWhen sidecar from a
	 * selection envelope onto `table`.  The sidecar is a sibling `<script type="application/json">` placed right
	 * before the table so a card-scoped lookup finds it; it is skipped when the envelope declares no rules.
	 */
	function stampSelectionExtras(table, id, selection) {
		if (selection.scope) table.setAttribute(SELECT_SCOPE_ATTR, String(selection.scope));
		if (selection.labelField) table.setAttribute(SELECT_LABEL_FIELD_ATTR, String(selection.labelField));
		if (!Array.isArray(selection.selectableWhen) || !selection.selectableWhen.length) return;
		const sidecar = document.createElement("script");
		sidecar.type = "application/json";
		sidecar.id = SELECTABLE_WHEN_SIDECAR_ID_PREFIX + id;
		sidecar.textContent = JSON.stringify(selection.selectableWhen);
		table.__juneauSelectableWhenSidecar = sidecar;
	}

	function copyRequestTokenOntoTable(slot, table) {
		const ancestor = typeof slot.closest === "function" ? slot.closest("[data-juneau-csrf]") : null;
		if (!ancestor) return;
		const token = ancestor.dataset.juneauCsrf;
		if (token == null || token === "") return;
		table.dataset.juneauCsrf = token;
		const header = ancestor.dataset.juneauCsrfHeader;
		if (header != null && header !== "")
			table.dataset.juneauCsrfHeader = header;
	}

	function buildSlotTableEl(viewDef, selection, detail, rows) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const table = document.createElement("table");
		table.id = viewDef.id;
		table.dataset.juneauView = viewDef.id;
		table.className = "juneau-view-table";
		const thead = document.createElement("thead");
		const tr = document.createElement("tr");
		if (detail) {
			const th = document.createElement("th");
			th.className = "juneau-view-detail-th";
			th.setAttribute("aria-label", t("juneau.views.expandHeader", "Expand"));
			tr.appendChild(th);
		}
		if (selection) {
			const th = document.createElement("th");
			th.className = "juneau-view-select-th";
			th.setAttribute("aria-label", t("juneau.views.selectHeader", "Select"));
			tr.appendChild(th);
		}
		const cols = viewDef.columns || [];
		for (const c of cols) {
			const th = document.createElement("th");
			th.textContent = c.title == null || c.title === "" ? c.data : c.title;
			tr.appendChild(th);
		}
		thead.appendChild(tr);
		table.appendChild(thead);
		if (rows?.length) {
			const tbody = document.createElement("tbody");
			for (const row of rows) {
				const bodyTr = document.createElement("tr");
				if (detail) {
					const td = document.createElement("td");
					td.className = "juneau-view-detail-control";
					bodyTr.appendChild(td);
				}
				if (selection) {
					const td = document.createElement("td");
					td.className = "juneau-view-select-cell";
					bodyTr.appendChild(td);
				}
				for (const col of cols) {
					const td = document.createElement("td");
					const v = row ? row[col.data] : null;
					td.textContent = v == null ? "" : String(v);
					bodyTr.appendChild(td);
				}
				tbody.appendChild(bodyTr);
			}
			table.appendChild(tbody);
		}
		return table;
	}

	function paintQuickStats(stats) {
		if (!stats || !Array.isArray(stats.items))
			throw new Error("Juneau QuickStats: missing items.");
		const strip = document.createElement("div");
		strip.className = "jc-quickstats";
		strip.setAttribute("data-juneau-quickstats", stats.id); // NOSONAR javascript:S7761 -- querySelector pins literal data-juneau-quickstats
		strip.dataset.juneauQuickstatsContract = JUNEAU_QUICKSTATS_CONTRACT_VERSION;
		for (const item of stats.items)
			strip.appendChild(paintQuickStatItem(item));
		return strip;
	}

	// Resolves the item's kind (an explicit type wins and must fit the shape; otherwise segments -> segmented,
	// own max -> meter, else tile) and fails closed on anything ambiguous, because src= envelopes reach the
	// client without any server-side check.
	function paintQuickStatItem(item) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
		if (!item || typeof item !== "object")
			throw new Error("Juneau QuickStats: unknown item type.");
		const hasSegments = Object.hasOwn(item, "segments");
		const hasMax = Object.hasOwn(item, "max");
		let kind;
		if (item.type == null) {
			if (hasSegments && hasMax)
				throw new Error("Juneau QuickStats: item '" + item.id + "' has both segments and max.");
			if (hasSegments) kind = "segmented";
			else kind = hasMax ? "meter" : "tile";
		} else {
			if (!["tile", "meter", "segmented", "trend"].includes(item.type))
				throw new Error("Juneau QuickStats: unknown item type '" + item.type + "'.");
			kind = item.type;
			let fits;
			if (kind === "tile" || kind === "trend") fits = !hasSegments && !hasMax;
			else if (kind === "meter") fits = hasMax && !hasSegments;
			else fits = hasSegments && !hasMax;
			if (!fits)
				throw new Error("Juneau QuickStats: item '" + item.id + "' type '" + kind + "' does not match its shape.");
		}
		if (kind === "segmented")
			return paintStatSegments(item);
		if (kind === "trend") {
			// The label names the trend tile for assistive technology, so a missing one is malformed.
			if (typeof item.label !== "string" || item.label.trim() === "")
				throw new Error("Juneau QuickStats: item '" + item.id + "' is malformed.");
			return paintTrend(item, undefined);
		}
		if (kind === "meter")
			return paintStatBar(item);
		return paintStatTile(item);
	}

	// ---- trend (KPI) tile: shared by the quick-stats strip and the dashboard stat card ----
	function trendNum(v) { return typeof v === "number" && Number.isFinite(v) ? v : null; }

	// The delta of a trend item against its prior value (an explicit prior, else the first valid series point).  Pure
	// data in, plain object out; bad data yields no delta rather than an exception.
	function trendDelta(item, locale) { // NOSONAR javascript:S3776 - trend formatting branches on direction, unit and locale; splitting it would obscure the flow
		const kit = window.JuneauSvg;
		const series = kit.parseSeries(item.series == null ? [] : item.series, { maxPoints: 200 });
		const current = trendNum(item.value) !== null ? item.value : series.last;
		const out = { current: current, series: series, hasDelta: false };
		if (current === null)
			return out;
		let prior = null;
		if (Object.hasOwn(item, "prior")) prior = trendNum(item.prior); // null (no prior) or invalid: no delta
		else if (series.valid >= 2) prior = series.first; // window change across the sparkline
		if (prior === null)
			return out;
		const abs = current - prior;
		const pct = prior === 0 ? null : (abs / Math.abs(prior)) * 100;
		let direction = "flat";
		if (abs > 0) direction = "up";
		else if (abs < 0) direction = "down";
		if (pct !== null && Math.abs(pct) < 0.05)
			direction = "flat";
		const polarity = item.polarity === "lower" || item.polarity === "neutral" ? item.polarity : "higher";
		let tone = "neutral";
		if (direction !== "flat" && polarity !== "neutral")
			tone = (direction === "up") === (polarity === "higher") ? "success" : "error";
		let sign = "";
		if (direction === "up") sign = "+";
		else if (direction === "down") sign = "-";
		let text;
		if (direction === "flat") text = pct === null && abs === 0 ? t("juneau.views.trend.noChange", "no change") : "0%";
		else if (pct === null) text = sign + kit.formatNumber(Math.abs(abs), { locale: locale });
		else text = sign + Math.abs(pct).toFixed(1) + "%";
		Object.assign(out, { hasDelta: true, prior: prior, abs: abs, pct: pct, direction: direction, tone: tone, text: text, polarity: polarity });
		return out;
	}

	const TREND_GLYPH = { up: "M2 9 L6 3 L10 9 Z", down: "M2 3 L6 9 L10 3 Z", flat: "M2 5 H10 V7 H2 Z" };

	// The sentence read for the whole tile: label, value, and the move against the prior (better/worse only when the
	// polarity says which direction is good).
	function trendSentence(item, valueText, d, fmt) {
		let sentence = (item.label == null ? "" : String(item.label)) + ": " + valueText;
		if (!d.hasDelta)
			return sentence;
		if (d.direction === "flat")
			return sentence + ", " + (d.pct === null && d.abs === 0 ? t("juneau.views.trend.noChange", "no change") : t("juneau.views.trend.noChangeFrom", "no change from {prior}", { prior: fmt(d.prior) }));
		const amount = d.pct === null ? fmt(Math.abs(d.abs)) : d.text.slice(1).replace("%", "") + " percent";
		sentence += ", " + d.direction + " " + amount + " from " + fmt(d.prior);
		if (d.polarity !== "neutral")
			sentence += d.tone === "success" ? ", better" : ", worse";
		return sentence;
	}

	function paintTrendDelta(kit, d, fmt) {
		const delta = document.createElement("div");
		delta.className = "jc-stat-delta" + (d.tone === "neutral" ? "" : " is-" + d.tone);
		delta.appendChild(kit.toDom(kit.el("svg", { "class": "jc-svg jc-svg-glyph", viewBox: "0 0 12 12", width: 12, height: 12, "aria-hidden": "true", focusable: "false" },
			[kit.el("path", { d: TREND_GLYPH[d.direction] })]), document));
		const txt = document.createElement("span");
		txt.className = "jc-stat-delta-text";
		txt.textContent = d.text;
		delta.appendChild(txt);
		const vs = document.createElement("span");
		vs.className = "jc-stat-delta-vs";
		vs.textContent = t("juneau.views.trend.vsPrior", "vs {prior}", { prior: fmt(d.prior) });
		delta.appendChild(vs);
		return delta;
	}

	function paintTrend(item, locale) {
		const kit = window.JuneauSvg;
		if (!kit)
			return paintStatTile(item); // the svg pack is not loaded: a plain tile with the value as text
		const d = trendDelta(item, locale);
		const fmt = function (v) { return kit.formatNumber(v, { locale: locale }); };
		let valueText;
		if (typeof item.text === "string" && item.text !== "") valueText = item.text;
		else if (d.current === null) valueText = "\u2013";
		else valueText = fmt(d.current);
		const div = document.createElement("div");
		div.className = "jc-stat jc-stat-tile jc-stat-trend";
		div.dataset.juneauStat = item.id == null ? "" : String(item.id);
		div.setAttribute("role", "group");
		const label = document.createElement("span");
		label.className = "jc-stat-label";
		label.textContent = item.label == null ? "" : String(item.label);
		const row = document.createElement("div");
		row.className = "jc-stat-trend-row";
		const value = document.createElement("span");
		value.className = toneClass("jc-stat-value", item.tone);
		value.textContent = valueText;
		row.appendChild(value);
		if (d.series.valid >= 2 && item.sparkline !== false) {
			const spark = document.createElement("span");
			spark.className = "jc-stat-spark";
			spark.setAttribute("aria-hidden", "true");
			spark.appendChild(kit.toDom(kit.sparkline(d.series, { width: 64, height: 24, tone: d.hasDelta && d.tone !== "neutral" ? d.tone : undefined }), document));
			row.appendChild(spark);
		}
		div.appendChild(label);
		div.appendChild(row);
		if (d.hasDelta)
			div.appendChild(paintTrendDelta(kit, d, fmt));
		div.setAttribute("aria-label", trendSentence(item, valueText, d, fmt));
		return div;
	}

	// Fail-closed, matching the pill renderer: a tone not in NS._render.pillTones (exported by juneau-renders.js) is
	// dropped, i.e. no is-* class is emitted.  "neutral" is in the palette but is also emitted with no is-* class.
	// Case-sensitive on purpose: QuickStats tones are wire tokens and must match the pill renderer exactly.
	function toneClass(base, tone) {
		const t = tone == null ? "" : String(tone);
		const tones = NS._render?.pillTones;
		return t === "neutral" || !Array.isArray(tones) || !tones.includes(t) ? base : base + " is-" + t;
	}

	function paintStatTile(item) {
		const div = document.createElement("div");
		div.className = "jc-stat jc-stat-tile";
		div.dataset.juneauStat = item.id;
		const label = document.createElement("span");
		label.className = "jc-stat-label";
		label.textContent = item.label == null ? "" : String(item.label);
		const value = document.createElement("span");
		value.className = toneClass("jc-stat-value", item.tone);
		value.textContent = item.value == null ? "" : String(item.value);
		div.appendChild(label);
		div.appendChild(value);
		return div;
	}

	// A meter: one value against a known max.  The fill is sized through CSSOM (CSP style-src safe), and the
	// whole tile is read once through role="meter"; warning, error and over-limit are also spelled out in
	// aria-valuetext so they are never conveyed by colour alone.
	function paintStatBar(item) {
		const max = item.max;
		const value = item.value;
		if (typeof max !== "number" || !Number.isFinite(max) || max <= 0
				|| typeof value !== "number" || !Number.isFinite(value) || value < 0)
			throw new Error("Juneau QuickStats: item '" + item.id + "' is malformed.");
		// The label names the meter for assistive technology, so a missing one is malformed.
		if (typeof item.label !== "string" || item.label.trim() === "")
			throw new Error("Juneau QuickStats: item '" + item.id + "' is malformed.");
		const labelText = item.label;
		const pct = Math.max(0, Math.min(100, Math.round((value * 100) / max)));
		const over = value > max;
		const shown = typeof item.text === "string" && item.text.trim() !== "" ? item.text : value + " / " + max;
		let valueText = shown;
		if (over)
			valueText = t("juneau.views.quickStats.overLimit", "{value}, over limit", {value: valueText});
		if (item.tone === "warning" || item.tone === "error")
			valueText += ", " + item.tone;
		const div = document.createElement("div");
		div.className = over ? "jc-stat jc-stat-bar is-over" : "jc-stat jc-stat-bar";
		div.dataset.juneauStat = item.id;
		if (over)
			div.dataset.juneauOver = "true";
		div.setAttribute("role", "meter");
		div.setAttribute("aria-label", labelText);
		div.setAttribute("aria-valuemin", "0");
		div.setAttribute("aria-valuemax", String(max));
		div.setAttribute("aria-valuenow", String(Math.min(value, max)));
		div.setAttribute("aria-valuetext", valueText);
		const label = document.createElement("span");
		label.className = "jc-stat-label";
		label.setAttribute("aria-hidden", "true");
		label.textContent = labelText;
		const track = document.createElement("span");
		track.className = item.tone === "error" ? "jc-stat-track is-error" : "jc-stat-track";
		track.setAttribute("aria-hidden", "true");
		const fill = document.createElement("span");
		fill.className = toneClass("jc-stat-fill", item.tone);
		fill.style.width = pct + "%";
		if (value > 0)
			fill.style.minWidth = "2px";
		track.appendChild(fill);
		const val = document.createElement("span");
		val.className = "jc-stat-value";
		val.setAttribute("aria-hidden", "true");
		val.textContent = shown;
		div.appendChild(label);
		div.appendChild(track);
		div.appendChild(val);
		return div;
	}

	// A segmented tile: a proportional bar (one fill per non-zero count, sized through CSSOM) plus a legend
	// with every segment, zeros included.  The legend is the accessible content; the bar is decorative.
	// Untoned segments take positional chart colours, counted among untoned segments only.
	function paintStatSegments(item) { // NOSONAR javascript:S3776 - branching mirrors the behavior being implemented; splitting it would obscure the flow
		const segs = item.segments;
		if (!Array.isArray(segs) || segs.length === 0)
			throw new Error("Juneau QuickStats: item '" + item.id + "' is malformed.");
		// The label names the group for assistive technology, so a missing one is malformed.
		if (typeof item.label !== "string" || item.label.trim() === "")
			throw new Error("Juneau QuickStats: item '" + item.id + "' is malformed.");
		const labelText = item.label;
		const div = document.createElement("div");
		div.className = "jc-stat jc-stat-segments";
		div.dataset.juneauStat = item.id;
		div.setAttribute("role", "group");
		div.setAttribute("aria-label", labelText);
		const label = document.createElement("span");
		label.className = "jc-stat-label";
		label.setAttribute("aria-hidden", "true");
		label.textContent = labelText;
		const bar = document.createElement("span");
		bar.className = "jc-stat-segbar";
		bar.setAttribute("aria-hidden", "true");
		div.appendChild(label);
		div.appendChild(bar);
		let untoned = 0;
		for (const raw of segs) {
			const s = raw && typeof raw === "object" ? raw : {};
			const toned = toneClass("jc-stat-segment", s.tone);
			const colour = toned === "jc-stat-segment" ? "is-c" + Math.min(++untoned, 8) : toned.slice("jc-stat-segment ".length);
			const count = typeof s.count === "number" && Number.isFinite(s.count) && s.count > 0 ? s.count : 0;
			if (count > 0) {
				const fill = document.createElement("span");
				fill.className = "jc-stat-segfill " + colour;
				fill.style.flexGrow = String(count);
				bar.appendChild(fill);
			}
			const seg = document.createElement("span");
			seg.className = "jc-stat-segment " + colour;
			const swatch = document.createElement("span");
			swatch.className = "jc-stat-swatch";
			swatch.setAttribute("aria-hidden", "true");
			const countEl = document.createElement("span");
			countEl.className = "jc-stat-segment-count";
			countEl.textContent = s.count == null ? "" : String(s.count);
			const segLabel = document.createElement("span");
			segLabel.className = "jc-stat-segment-label";
			segLabel.textContent = s.label == null ? "" : String(s.label);
			seg.appendChild(swatch);
			seg.appendChild(countEl);
			seg.appendChild(segLabel);
			div.appendChild(seg);
		}
		return div;
	}

	function buildDetailTemplate(detail, _parentTable) { // NOSONAR javascript:S3776 - one template builder; splitting it would scatter the tab wiring
		const tpl = document.createElement("template");
		tpl.dataset.juneauRowDetail = "1";
		tpl.dataset.juneauDetailContract = detail.contractVersion || JUNEAU_ROW_DETAIL_CONTRACT_VERSION;
		if (detail.endpoint) {
			if (isSameOriginUrl(detail.endpoint))
				tpl.dataset.juneauDetailUrl = detail.endpoint;
			else
				warn("Juneau view: detail.endpoint '" + detail.endpoint + "' is not same-origin; detail fetches skipped.");
		}
		// Title allowlist = the region's declared titleFields UNION the {key} placeholders the header title itself
		// names.  Only named keys are ever allowlisted, so other endpoint fields still cannot leak into the title.
		const titleKeys = new Set(detail.region?.titleFields ?? []);
		if (typeof detail.title === "string")
			for (const m of detail.title.matchAll(/\{(\w+)\}/g)) titleKeys.add(m[1]);
		if (titleKeys.size)
			tpl.dataset.juneauTitleFields = Array.from(titleKeys).join(",");
		// Expand clones tpl.content (expandDetailRow). Chromium's template.appendChild
		// leaves that fragment empty - the HTML parser is what fills .content. Paint
		// into the fragment the expander clones, never the template element's light DOM.
		const dest = tpl.content;
		const tabbed = Array.isArray(detail.tabs);
		if (detail.tabs !== undefined && !tabbed)
			error("Juneau view: detail.tabs must be an array; the tab strip is withheld.");
		if (tabbed) {
			tpl.dataset.juneauDetailMode = detail.mode || "bean";
			DETAIL_MODELS.set(tpl, detail);
		}
		if (detail.title || detail.icon || (tabbed && Array.isArray(detail.actions) && detail.actions.length))
			dest.appendChild(buildDetailHeader(detail));
		if (tabbed) {
			const shell = document.createElement("div");
			shell.dataset.juneauDetailTabs = "";
			dest.appendChild(shell);
		} else if (detail.region)
			dest.appendChild(buildDetailRegion(detail.region));
		if (detail.barSlot && detail.region) {
			const painted = paintDetailBarSlot(detail.barSlot, "section-title");
			if (painted) {
				dest.appendChild(painted.region);
				dest.appendChild(painted.sidecar);
			}
		}
		return tpl;
	}

	function buildDetailHeader(detail) {
		const header = document.createElement("div");
		header.className = "juneau-view-detail-header";
		header.dataset.juneauDetailHeader = "1";
		if (detail.icon) {
			const icon = document.createElement("span");
			icon.dataset.juneauDetailIcon = detail.icon;
			icon.className = "juneau-view-detail-icon";
			header.appendChild(icon);
		}
		if (detail.title) {
			const h2 = document.createElement("h2");
			h2.textContent = detail.title;
			h2.dataset.juneauDetailTitle = "1";
			h2.dataset.juneauDetailTitleTemplate = detail.title;
			h2.className = "juneau-view-detail-title";
			header.appendChild(h2);
		}
		return header;
	}

	function buildDetailRegion(region) {
		const d = document.createElement("div");
		d.className = "juneau-region";
		d.setAttribute("data-juneau-region", region.id); // NOSONAR javascript:S7761 -- test shims + source-scan pins literal data-juneau-region
		d.dataset.juneauRegionContract = "1";
		d.dataset.juneauRegionType = region.type || "row-detail";
		if (region.populate)
			d.dataset.juneauRegionPopulate = region.populate;
		const declared = {};
		if (region.dataUrl) declared.dataUrl = region.dataUrl;
		// Catalog region params (for example a row-detail terminal-view region) reach readDeclaredDescriptor.
		if (region.params && typeof region.params === "object" && !Array.isArray(region.params))
			declared.params = region.params;
		// RegionDef.config (a job-log region's submit/detail/output) reaches readDeclaredDescriptor as ctx.declared.config.
		if (region.config && typeof region.config === "object" && !Array.isArray(region.config))
			declared.config = region.config;
		if (region.chart && typeof region.chart === "object" && !Array.isArray(region.chart))
			declared.chart = region.chart;
		d.dataset.juneauRegionDeclared = JSON.stringify(declared);
		return d;
	}

	/** The tab model of each tabbed detail template (kept off the DOM: it is data, not an attribute). */
	const DETAIL_MODELS = new WeakMap();

	/** Appends the VIEW_META sidecar a nested table needs next to its table, tagged so findNestedSidecar finds it. */
	function appendNestedSidecar(wrap, nested) {
		if (!nested?.meta || !nested.view) return;
		const sc = document.createElement("script");
		sc.type = "application/json";
		sc.setAttribute(NESTED_META_ATTR, String(nested.view.id));
		sc.textContent = JSON.stringify(nested.meta);
		wrap.appendChild(sc);
	}

	/**
	 * The "View all" href of a related tab: the child page, opened on a shareable `state` filter that holds the
	 * foreign key (and the tab's own filters).  Null when the tab declares no page or the codec is not loaded.
	 */
	function relatedViewAllHref(related, parentId) {
		const us = NS.urlState;
		if (!related?.viewAll || parentId == null || typeof us?.encode !== "function") return null;
		const filters = [{ column: related.foreignKey, expr: String(parentId) }];
		const extra = related.filters || {};
		for (const k of Object.keys(extra)) filters.push({ column: k, expr: String(extra[k]) });
		return related.viewAll + us.buildSearch("", us.encode({ filters: filters }));
	}

	/**
	 * The create dialog of a related tab, aimed at the open row: a `{foreignKey}` token in the form or endpoint URL
	 * is replaced by the parent id, and a form URL with no such token gets `foreignKey=<id>` as a query parameter
	 * so the form can prefill the field.  Returns a copy; the wire object is left alone.
	 */
	function relatedCreateAction(related, parentId) {
		const fk = related.foreignKey, token = "{" + fk + "}", id = encodeURIComponent(String(parentId));
		const a = { ...related.create };
		const hadToken = typeof a.form === "string" && a.form.includes(token);
		for (const k of ["form", "endpoint"])
			if (typeof a[k] === "string") a[k] = a[k].split(token).join(id);
		if (!hadToken && typeof a.form === "string" && a.form !== "") {
			const q = {};
			q[fk] = parentId;
			a.form = appendQueryParams(a.form, q);
		}
		return a;
	}

	/** Paints the strip above a related tab's table: the create button and the "View all" link. */
	function paintRelatedHeader(pane, wrap, tab, parentId) {
		const rel = tab.related;
		const hasCreate = !!rel.create, href = relatedViewAllHref(rel, parentId);
		if (!hasCreate && !href) return;
		const bar = document.createElement("div");
		bar.className = "juneau-view-related-bar";
		if (hasCreate) {
			const btn = document.createElement("button");
			btn.type = "button";
			btn.className = "juneau-view-ribbon-btn juneau-view-related-create";
			btn.dataset.juneauRelatedCreate = String(rel.create.id);
			btn.textContent = "+ " + (rel.create.title || rel.create.label || t("juneau.views.related.new", "New"));
			btn.addEventListener("click", function () {
				const nt = pane.querySelector("table[data-juneau-view]");
				const ctx = nt?.__juneauCtx;
				if (!ctx) return;
				openActionDialog(relatedCreateAction(rel, parentId), nt, null, ctx);
			});
			bar.appendChild(btn);
		}
		if (href) {
			const a = document.createElement("a");
			a.className = "juneau-view-related-viewall";
			a.href = href;
			a.textContent = t("juneau.views.related.viewAll", "View all");
			bar.appendChild(a);
		}
		wrap.before(bar);
	}

	/** Splits a camelCase / snake_case property name into capitalised words. */
	function humaniseFieldName(name) {
		const words = String(name).replaceAll(/([a-z0-9])([A-Z])/g, "$1 $2").replaceAll(/[_-]+/g, " ").trim();
		return words === "" ? String(name) : words.charAt(0).toUpperCase() + words.slice(1);
	}

	/** Substitutes {id} and {property} tokens from row data, URL-encoded; null when the result is not a same-origin path. */
	function substituteHeaderHref(template, rowId, rowData) {
		if (typeof template !== "string" || !template.startsWith("/") || template.startsWith("//")) return null;
		const url = template.replaceAll(/\{(\w+)\}/g, function (_, key) {
			if (key === "id") return encodeURIComponent(String(rowId));
			const v = rowData && Object.hasOwn(rowData, key) ? rowData[key] : null;
			return v == null || typeof v === "object" ? "" : encodeURIComponent(String(v));
		});
		return url.startsWith("/") && !url.startsWith("//") && isSameOriginUrl(url) ? url : null;
	}

	function detailActionContent(el, a) {
		const markup = a.icon && NS.icons?.resolveIcon ? NS.icons.resolveIcon(a.icon) : null;
		if (markup) {
			const icon = document.createElement("span");
			icon.className = "juneau-view-ribbon-icon";
			icon.setAttribute("aria-hidden", "true");
			icon.innerHTML = markup;
			el.appendChild(icon);
		}
		if (a.label) {
			const t = document.createElement("span");
			t.textContent = String(a.label);
			el.appendChild(t);
			if (markup) el.setAttribute("aria-label", String(a.label));
		}
	}

	/**
	 * Paints the header action union into the panel header: a link becomes an anchor, a row-action a button that runs
	 * the shared row-action dispatch against the parent table captured at expand time.  Handler entries are painted
	 * by the model layer.
	 */
	function paintDetailHeaderActions(panel, detail, table, tr, ctx, rowData, rowId) { // NOSONAR javascript:S3776 - one flat decision pass; splitting it would scatter the branches that read best together
		let header = panel.querySelector(".juneau-view-detail-header");
		const list = Array.isArray(detail.actions) ? detail.actions : [];
		if (!list.length) return;
		if (!header) {
			header = document.createElement("div");
			header.className = "juneau-view-detail-header";
			panel.insertBefore(header, panel.firstChild);
		}
		const box = document.createElement("div");
		box.className = "juneau-view-detail-actions juneau-model-actions";
		for (const a of list) {
			if (!a || typeof a !== "object") continue;
			const type = a.type || (a.href ? "link" : "row-action");
			if (type === "link") {
				const href = substituteHeaderHref(a.href, rowId, rowData);
				if (!href) { warn("Juneau view: detail link action '" + a.id + "' has an unsafe href; skipped."); continue; }
				const link = document.createElement("a");
				link.className = "juneau-view-ribbon-btn juneau-view-detail-action";
				link.href = href;
				link.dataset.juneauDetailLinkId = String(a.id);
				detailActionContent(link, a);
				box.appendChild(link);
			} else if (type === "row-action") {
				const btn = document.createElement("button");
				btn.type = "button";
				btn.className = "juneau-view-ribbon-btn juneau-view-detail-action";
				btn.dataset.juneauDetailHeaderAction = String(a.id);
				detailActionContent(btn, a);
				btn.addEventListener("click", function (e) {
					e.preventDefault();
					e.stopPropagation();
					dispatchRowAction(a, table, tr, ctx);
				});
				box.appendChild(btn);
			}
		}
		if (box.childNodes.length) header.appendChild(box);
	}

	/** A tab failed to load: an error status plus a Retry that rebuilds only this tab and hands focus back to its button. */
	function paintTabError(panel, tab, pane, tabCtx, err) {
		if (tabCtx?.signal?.aborted || err?.name === "AbortError") return;
		clearElementChildren(pane);
		renderAsyncStatus(pane, "error", err?.message ? String(err.message) : t("juneau.views.detail.wentWrong", "Something went wrong."));
		const retry = document.createElement("button");
		retry.type = "button";
		retry.className = "juneau-view-ribbon-btn juneau-view-detail-retry";
		retry.textContent = t("juneau.views.detail.retry", "Retry");
		retry.addEventListener("click", function (e) {
			e.preventDefault();
			e.stopPropagation();
			panel._juneauStrip?.reset(tab.id);
			const btn = panel.querySelector('[data-juneau-strip-tab="' + String(tab.id).replaceAll('"', "") + '"]');
			if (btn && typeof btn.focus === "function") btn.focus();
		});
		pane.appendChild(retry);
	}

	/** Aborts every in-flight tab fetch of a detail panel (collapse, redraw). */
	function abortDetailTabs(panel) {
		if (panel?._juneauTabsAbort) panel._juneauTabsAbort.abort();
	}

	/** A poll tick was skipped with panels open: non-active refreshOnPoll tabs go idle so they refetch on activation. */
	function idleStaleDetailTabs(table) {
		for (const panel of table.querySelectorAll(".juneau-view-detail-panel")) {
			const strip = panel._juneauStrip, detail = panel._juneauDetail;
			if (!strip || !detail || !Array.isArray(detail.tabs)) continue;
			const active = strip.activeId();
			for (const t of detail.tabs) if (t.refreshOnPoll && t.id !== active) strip.reset(t.id);
		}
	}

	/** Resolves the value map for a fields tab: row data underneath, the detail response on top. */
	function detailValues(panel) {
		return { ...panel._juneauRowData, ...panel._juneauValues };
	}

	function paintFieldsTab(panel, detail, tab, pane, ctx, body) {
		const H = NS.helpers;
		const values = detailValues(panel);
		const bean = (body?.meta?.labels) || {};
		const labels = { ...bean, ...detail.labels };
		const catalog = ctx?.viewDef?.columns || [];
		function describe(name) {
			const field = { data: name, label: Object.hasOwn(labels, name) ? labels[name] : null };
			const col = catalog.find(function (c) { return c?.data === name; });
			if (field.label == null) field.label = col?.title != null && col.title !== "" ? col.title : humaniseFieldName(name);
			if (col?.render) field.render = col.render;
			if (col?.href) field.href = col.href;
			return field;
		}
		const names = Array.isArray(tab.fields) ? tab.fields : [];
		const columns = tab.columns || detail.columns;
		const grouped = new Set();
		const sections = [];
		for (const g of tab.groups || []) {
			const gf = (g.fields || []).filter(function (n) { return names.includes(n); });
			gf.forEach(function (n) { grouped.add(n); });
			if (gf.length) sections.push({ title: g.title, fields: gf });
		}
		const rest = names.filter(function (n) { return !grouped.has(n); });
		if (rest.length) sections.push({ title: null, fields: rest });
		const anyValue = names.some(function (n) { const v = values[n]; return v != null && v !== ""; });
		clearElementChildren(pane);
		if (!anyValue) {
			const p = document.createElement("p");
			p.className = "juneau-view-detail-empty";
			p.textContent = t("juneau.views.detail.none", "No details available.");
			pane.appendChild(p);
			return;
		}
		for (const sec of sections) {
			if (sec.title) {
				const h = document.createElement("h3");
				h.className = "juneau-view-detail-group-title";
				h.textContent = String(sec.title);
				pane.appendChild(h);
			}
			pane.appendChild(H.fieldGrid(sec.fields.map(describe), { values: values, columns: columns }));
		}
	}

	function fetchTabFields(_panel, detail, tab, rowId, signal) {
		const base = substituteDetailUrl(detail.endpoint, rowId);
		if (!base) return Promise.reject(new Error("detail URL is not a same-origin path template"));
		return fetch(base + "/tab/" + encodeURIComponent(tab.id), { method: "GET", credentials: "same-origin", headers: { "Accept": "application/json" }, signal: signal })
			.then(function (resp) {
				return readBodyText(resp).then(function (text) {
					if (!resp.ok) throw new Error("the detail request was refused (" + resp.status + ")");
					const body = parseJsonSafe(text);
					if (!detailContractOk(body, "1")) throw new Error("row-detail contract version mismatch");
					return body;
				});
			});
	}

	/** Client tab renderers by name; written by {@code JuneauViews.detail.register}. */
	const detailRenderers = new Map();

	function registerDetailRenderer(name, fn) {
		if (typeof name !== "string" || name.trim() === "") {
			error("JuneauViews.detail.register: the renderer name must be a non-blank string.");
			return;
		}
		if (typeof fn !== "function") {
			error("JuneauViews.detail.register: renderer '" + name + "' must be a function.");
			return;
		}
		detailRenderers.set(name, fn);
	}

	/** The two helpers a client renderer may use; frozen so a renderer cannot widen them. */
	function detailHelpers() {
		return Object.freeze({ fieldGrid: NS.helpers?.fieldGrid, renderAsyncStatus: renderAsyncStatus });
	}

	/** A same-origin JSON GET for a client renderer: {id} substituted, the table's CSRF header, contract checked. */
	function detailFetch(table, rowId, signal, url, opts) {
		const target = substituteDetailUrl(url, rowId);
		if (!target) return Promise.reject(new Error("the request URL is not a same-origin path"));
		const headers = { ...opts?.headers, "Accept": "application/json" };
		const token = resolveCsrfToken(table);
		if (!isBlankToken(token)) headers[resolveCsrfHeaderName(table)] = token;
		const init = { method: opts?.method || "GET", credentials: "same-origin", headers: headers, signal: signal };
		if (opts?.body != null) init.body = opts.body;
		return fetch(target, init).then(function (resp) {
			return readBodyText(resp).then(function (text) {
				if (!resp.ok) throw new Error("the request was refused (" + resp.status + ")");
				const body = parseJsonSafe(text);
				if (body == null) throw new Error("the response was not JSON");
				if (!detailContractOk(body, "1")) throw new Error("response contract version mismatch");
				return body;
			});
		});
	}

	function runClientTab(panel, _ctx, table, tab, pane, tabCtx, rowId) {
		const name = tab.renderer || tab.id;
		const fn = detailRenderers.get(name);
		clearElementChildren(pane);
		if (!fn) {
			renderAsyncStatus(pane, "error", t("juneau.views.detail.rendererNotRegistered", "Renderer '{name}' is not registered", {name: name}));
			return undefined;
		}
		let handle = modelTabHandle(table, rowId, tab.id);
		if (!handle) handle = { id: tab.id, kind: "detailtab" };
		if (!Object.hasOwn(handle, "helpers")) Object.defineProperty(handle, "helpers", { value: detailHelpers(), writable: false, configurable: false, enumerable: true });
		let failed = false;
		const data = Object.freeze({
			row: { ...panel._juneauRowData },
			rowId: rowId,
			pane: pane,
			signal: tabCtx.signal,
			refresh: tabCtx.reason || "initial",
			fetch: function (url, opts) { return detailFetch(table, rowId, tabCtx.signal, url, opts); },
			fail: function (err) { failed = true; paintTabError(panel, tab, pane, tabCtx, err && typeof err === "object" && "message" in err ? err : new Error(String(err))); },
			invalidate: function () { if (typeof panel.invalidateTab === "function") panel.invalidateTab(tab.id); }
		});
		renderAsyncStatus(pane, "loading");
		const done = function () {
			if (tabCtx.signal?.aborted || failed) return;
			renderAsyncStatus(pane, "ok");
			if (!pane.childNodes.length && tab.emptyText) renderAsyncStatus(pane, "empty", tab.emptyText);
		};
		const r = fn(handle, data);
		if (r && typeof r.then === "function") return r.then(done);
		done();
		return undefined;
	}

	/** The tab kinds a row detail understands; pinned against the Java enum by a parity test. */
	const JUNEAU_DETAIL_TAB_KINDS = Object.freeze(["fields", "table", "chart", "client", "calendar", "timeline"]);

	function populateTab(panel, ctx, table, detail, tab, pane, tabCtx, rowId, body) { // NOSONAR javascript:S3776 - one switch over the tab kinds sharing the detail paint context, which also makes S107 inherent
		switch (tab.kind) {
			case "fields": {
				const names = Array.isArray(tab.fields) ? tab.fields : [];
				const have = detailValues(panel);
				const missing = names.some(function (n) { return !Object.hasOwn(have, n); });
				if (detail.mode === "bean" && detail.endpoint && missing) {
					renderAsyncStatus(pane, "loading");
					return fetchTabFields(panel, detail, tab, rowId, tabCtx.signal).then(function (b) {
						if (tabCtx.signal?.aborted) return;
						panel._juneauValues = Object.assign(panel._juneauValues || {}, b.fields || {});
						paintFieldsTab(panel, detail, tab, pane, ctx, b);
					});
				}
				paintFieldsTab(panel, detail, tab, pane, ctx, body);
				return undefined;
			}
			case "table": {
				if (!tab.nested) throw new Error("table tab '" + tab.id + "' has no nested table");
				const wrap = buildNestedSlot(tab.nested, table);
				appendNestedSidecar(wrap, tab.nested);
				clearElementChildren(pane);
				pane.appendChild(wrap);
				if (tab.related) {
					wrap.classList.add("juneau-view-related");
					if (tab.related.limit) wrap.classList.add("juneau-view-related-limited");
					paintRelatedHeader(pane, wrap, tab, rowId);
				}
				initNestedTablesInVisiblePanes(pane, rowId);
				if (tab.count === "rows" && window.jQuery) {
					const nt = pane.querySelector("table");
					if (nt) window.jQuery(nt).on("xhr.dt", function (_e, _settings, json) {
						if (json == null || !panel._juneauStrip) return;
						let total = json.recordsTotal;
						if (total == null) total = Array.isArray(json.data) ? json.data.length : null;
						if (total != null) panel._juneauStrip.setLabel(tab.id, tab.title + " (" + total + ")");
					});
				}
				return undefined;
			}
			case "chart": {
				if (!tab.region) throw new Error("chart tab '" + tab.id + "' has no region");
				clearElementChildren(pane);
				pane.appendChild(buildDetailRegion(tab.region));
				if (NS.regions) NS.regions.enrolIn(pane);
				else reportRegionsWithoutRuntime(pane.querySelectorAll("[" + REGION_MARKER + "]"));
				return undefined;
			}
			case "client":
				return runClientTab(panel, ctx, table, tab, pane, tabCtx, rowId);
			case "calendar":
				return paintCalendarTab(tab, pane, rowId);
			case "timeline":
				return paintTimelineTab(panel, tab, pane, tabCtx, rowId);
			default:
				clearElementChildren(pane);
				renderAsyncStatus(pane, "error", t("juneau.views.detail.unknownTabKind", "Unknown tab kind '{kind}'.", {kind: tab.kind}));
				return undefined;
		}
	}

	/** Paints a calendar tab: the calendar runtime builds the DOM from the tab's definition and then initialises it. */
	function paintCalendarTab(tab, pane, rowId) {
		clearElementChildren(pane);
		const cal = window.JuneauCalendar;
		if (!tab.calendar || !cal || typeof cal.build !== "function") {
			renderAsyncStatus(pane, "error", t("juneau.views.detail.calendarUnavailable", "The calendar runtime is not loaded."));
			return undefined;
		}
		const root = cal.build(tab.calendar, rowId);
		pane.appendChild(root);
		cal.initInstance(root);
		return undefined;
	}

	// ==================================================================================================================
	// TIMELINE: a newest-first activity feed grouped by day, with kind chips, "Load older" paging and a composer
	// ==================================================================================================================

	/** The closed tone palette a timeline entry may carry (the same five tokens as StatusTone). */
	const TIMELINE_TONES = Object.freeze(["info", "success", "warning", "error", "neutral"]);

	/** The same-origin URL of a timeline template: `{id}` substituted for a row, refused when still present without one. */
	function timelineUrl(template, rowId) {
		if (template == null) return null;
		if (rowId != null) return substituteDetailUrl(template, rowId);
		const s = String(template);
		return !s.includes("{id}") && isSafeDetailUrl(s) ? s : null;
	}

	/** Where a timeline reads its CSRF token: the nearest stamped element, else any on the page, else the meta tag. */
	function timelineCsrf(host) {
		let el = host?.closest ? host.closest("[data-juneau-csrf]") : null;
		if (!el && typeof document !== "undefined") el = document.querySelector("[data-juneau-csrf]");
		let token = el?.dataset?.juneauCsrf ?? null;
		let headerName = el?.dataset?.juneauCsrfHeader;
		if (isBlankToken(token) && typeof document !== "undefined") {
			const meta = document.querySelector('meta[name="csrf-token"]');
			token = meta ? meta.getAttribute("content") : null;
		}
		if (isBlankToken(token)) return null;
		return { token: token, headerName: isBlankToken(headerName) ? DEFAULT_CSRF_HEADER : headerName.trim() };
	}

	/** A JSON request for the timeline: `{ok, status, body}` once answered; rejects on a network failure. */
	function timelineRequest(url, method, host, payload, signal) {
		const headers = { "Accept": "application/json" };
		if (method !== "GET") {
			const csrf = timelineCsrf(host);
			if (!csrf) return Promise.reject(new Error(t("juneau.views.refusal.missingToken", "no CSRF token available - the page did not supply one, so the request was not sent")));
			headers["Content-Type"] = "application/json";
			headers[csrf.headerName] = csrf.token;
		}
		const init = { method: method, credentials: "same-origin", headers: headers };
		if (payload != null) init.body = JSON.stringify(payload);
		if (signal) init.signal = signal;
		return fetch(url, init).then(function (resp) {
			return readBodyText(resp).then(function (text) {
				return { ok: resp.ok, status: resp.status, body: parseJsonSafe(text) };
			});
		});
	}

	function timelineDayKey(d) { return d.getFullYear() + "-" + (d.getMonth() + 1) + "-" + d.getDate(); }

	function timelineDayLabel(d) {
		const now = new Date();
		if (timelineDayKey(d) === timelineDayKey(now)) return t("juneau.views.timeline.today", "Today");
		const y = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
		if (timelineDayKey(d) === timelineDayKey(y)) return t("juneau.views.timeline.yesterday", "Yesterday");
		return d.toLocaleDateString(undefined, { weekday: "long", year: "numeric", month: "long", day: "numeric" });
	}

	/** "3 hours ago" within a week, else a short date. */
	function timelineRelative(d) {
		const diff = d.getTime() - Date.now();
		const abs = Math.abs(diff);
		const units = [["day", 86400000], ["hour", 3600000], ["minute", 60000]];
		if (abs < 7 * 86400000 && typeof Intl !== "undefined" && Intl.RelativeTimeFormat) {
			const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: "auto" });
			for (const u of units) if (abs >= u[1]) return rtf.format(Math.trunc(diff / u[1]), u[0]);
			return rtf.format(0, "second");
		}
		return d.toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
	}

	function timelineTime(iso, prefix) {
		const d = new Date(iso);
		if (Number.isNaN(d.getTime())) return null;
		const el = document.createElement("time");
		el.setAttribute("datetime", d.toISOString());
		el.title = d.toLocaleString();
		el.textContent = (prefix ? prefix + " " : "") + timelineRelative(d);
		return el;
	}

	function timelineSafeHref(href) {
		return typeof href === "string" && href.startsWith("/") && !href.startsWith("//") && isSafeDetailUrl(href) && isSameOriginUrl(href);
	}

	function timelineLink(text, href, className) {
		const safe = timelineSafeHref(href);
		const el = document.createElement(safe ? "a" : "span");
		el.className = className;
		el.textContent = String(text);
		if (safe) el.setAttribute("href", href);
		return el;
	}

	/** Paints a body through the markdown allowlist copier, then hardens its links. */
	function paintTimelineBody(host, html) {
		fillMarkdownSlot(host, html);
		for (const a of host.querySelectorAll("a")) {
			a.setAttribute("rel", "noopener noreferrer");
			const href = a.getAttribute("href") || "";
			if (!href.startsWith("/") && !href.startsWith("#")) a.setAttribute("target", "_blank");
		}
	}

	/** A decorative icon span for a registry glyph name; an unknown or missing name leaves it empty. */
	function timelineIcon(name, className) {
		const icon = document.createElement("span");
		icon.className = className;
		icon.setAttribute("aria-hidden", "true");
		const markup = name && NS.icons?.resolveIcon ? NS.icons.resolveIcon(name) : null;
		if (markup) icon.innerHTML = markup;  // trusted icon-registry sprite markup only - never user data
		return icon;
	}

	function timelineToneOf(entry, kindDef) {
		if (TIMELINE_TONES.includes(entry.tone)) return entry.tone;
		return kindDef && TIMELINE_TONES.includes(kindDef.tone) ? kindDef.tone : null;
	}

	/** Builds one entry's list item.  Titles, labels and actors go through textContent; only bodyHtml is markup. */
	function buildTimelineEntry(st, entry) {
		const kindDef = st.kindMap.get(entry.kind) || null;
		const compact = !!kindDef?.compact;
		const li = document.createElement("li");
		li.className = "juneau-view-timeline-entry";
		li.dataset.kind = String(entry.kind ?? "");
		li.dataset.entryId = String(entry.id ?? "");
		li.tabIndex = -1;
		if (compact) li.classList.add("is-compact");
		const tone = timelineToneOf(entry, kindDef);
		if (tone) li.classList.add("is-" + tone);
		if (entry.done === true) li.classList.add("is-done");
		li.appendChild(timelineIcon(kindDef?.icon, "juneau-view-timeline-icon"));
		const main = document.createElement("div");
		main.className = "juneau-view-timeline-main";
		const head = document.createElement("div");
		head.className = "juneau-view-timeline-head";
		head.appendChild(timelineLink(entry.title ?? "", entry.href, "juneau-view-timeline-title"));
		if (entry.source?.label) {
			const tag = timelineLink(t("juneau.views.timeline.fromSource", "from {label}", { label: String(entry.source.label) }), entry.source.href, "juneau-view-timeline-source");
			head.appendChild(tag);
		}
		main.appendChild(head);
		const meta = document.createElement("div");
		meta.className = "juneau-view-timeline-meta";
		if (entry.actor) {
			const who = document.createElement("span");
			who.className = "juneau-view-timeline-actor";
			who.textContent = String(entry.actor);
			meta.appendChild(who);
		}
		const when = timelineTime(entry.at);
		if (when) meta.appendChild(when);
		main.appendChild(meta);
		if (entry.dueAt) appendTimelineDue(meta, entry);
		if (!compact && entry.bodyHtml) main.appendChild(buildTimelineBody(entry.bodyHtml));
		if (Array.isArray(entry.actions) && entry.actions.length && entry.done !== true) main.appendChild(buildTimelineActions(st, entry));
		li.appendChild(main);
		return li;
	}

	function appendTimelineDue(meta, entry) {
		const due = timelineTime(entry.dueAt, t("juneau.views.timeline.due", "Due"));
		if (due) meta.appendChild(due);
		const d = new Date(entry.dueAt);
		if (entry.done !== true && !Number.isNaN(d.getTime()) && d.getTime() < Date.now()) {
			const pill = document.createElement("span");
			pill.className = "juneau-view-timeline-overdue";
			pill.textContent = t("juneau.views.timeline.overdue", "Overdue");
			meta.appendChild(pill);
		}
	}

	function buildTimelineBody(html) {
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-timeline-bodywrap";
		const body = document.createElement("div");
		body.className = "juneau-view-timeline-body is-collapsed";
		paintTimelineBody(body, html);
		wrap.appendChild(body);
		wrap._juneauBody = body;
		return wrap;
	}

	/** Adds the Show more toggle to every collapsed body that really overflows (run once the entries are attached). */
	function armTimelineBodies(root) {
		for (const body of root.querySelectorAll(".juneau-view-timeline-body.is-collapsed")) {
			const wrap = body.parentNode;
			if (wrap.querySelector(".juneau-view-timeline-more")) continue;
			const overflow = body.clientHeight > 0 ? body.scrollHeight > body.clientHeight + 1 : (body.textContent || "").length > 240;
			if (!overflow) { body.classList.remove("is-collapsed"); continue; }
			const btn = document.createElement("button");
			btn.type = "button";
			btn.className = "juneau-view-timeline-more";
			let open = false;
			const paint = function () {
				body.classList.toggle("is-collapsed", !open);
				btn.setAttribute("aria-expanded", String(open));
				btn.textContent = open ? t("juneau.views.timeline.showLess", "Show less") : t("juneau.views.timeline.showMore", "Show more");
			};
			btn.addEventListener("click", function () {
				open = !open;
				paint();
			});
			paint();
			wrap.appendChild(btn);
		}
	}

	function buildTimelineActions(st, entry) {
		const bar = document.createElement("div");
		bar.className = "juneau-view-timeline-actions";
		for (const a of entry.actions) {
			if (!a?.id || !a.label || !a.endpoint || !isSafeDetailUrl(a.endpoint) || !a.method || isSafeMethod(a.method)) continue;
			const btn = document.createElement("button");
			btn.type = "button";
			btn.className = "juneau-view-timeline-action";
			btn.dataset.actionId = String(a.id);
			btn.textContent = String(a.label);
			btn.addEventListener("click", function () {
				btn.disabled = true;
				timelineRequest(a.endpoint, String(a.method).toUpperCase(), st.root, {}, st.signal).then(function (r) {
					if (!r.ok) throw new Error(timelineMessage(r.body, r.status));
					return st.load(true);
				}).catch(function (err) {
					btn.disabled = false;
					renderAsyncStatus(st.status, "error", err?.message || t("juneau.views.timeline.loadFailed", "The timeline could not be loaded."));
				});
			});
			bar.appendChild(btn);
		}
		return bar;
	}

	function timelineMessage(body, status) {
		const text = body ? body.message : null;
		if (text && typeof text === "string") return text;
		return t("juneau.views.timeline.requestFailed", "The request was refused ({status}).", { status: status });
	}

	/** The day group a new entry belongs in: the last (or, for a prepend, the first) group when the day matches, else a new one. */
	function timelineGroupFor(st, d, atTop) {
		const key = timelineDayKey(d);
		const edge = atTop ? st.feed.firstElementChild : st.feed.lastElementChild;
		if (edge?.dataset.day === key) return edge.querySelector("ol");
		const li = document.createElement("li");
		li.className = "juneau-view-timeline-day";
		li.dataset.day = key;
		const h = document.createElement("h3");
		h.className = "juneau-view-timeline-dayhead";
		h.textContent = timelineDayLabel(d);
		const ol = document.createElement("ol");
		ol.className = "juneau-view-timeline-entries";
		li.appendChild(h);
		li.appendChild(ol);
		if (atTop) st.feed.insertBefore(li, st.feed.firstChild);
		else st.feed.appendChild(li);
		return ol;
	}

	function appendTimelineEntries(st, entries) {
		let first = null;
		for (const e of entries) {
			if (!e || e.id == null || e.at == null) continue;
			const d = new Date(e.at);
			if (Number.isNaN(d.getTime())) continue;
			const li = buildTimelineEntry(st, e);
			timelineGroupFor(st, d, false).appendChild(li);
			first = first || li;
			st.count++;
			st.cursor = e.at;
		}
		armTimelineBodies(st.feed);
		return first;
	}

	function prependTimelineEntry(st, e) {
		const d = new Date(e.at);
		if (Number.isNaN(d.getTime())) return null;
		const li = buildTimelineEntry(st, e);
		const ol = timelineGroupFor(st, d, true);
		ol.insertBefore(li, ol.firstChild);
		st.count++;
		if (st.total != null) { st.total++; st.onTotal?.(st.total); }
		armTimelineBodies(st.feed);
		renderAsyncStatus(st.empty, "ok");
		st.empty.hidden = true;
		return li;
	}

	function syncTimelineMore(st, hasMore) {
		st.hasMore = hasMore === true;
		st.more.hidden = !st.hasMore;
		st.more.disabled = false;
	}

	function buildTimelineChips(st) {
		const group = document.createElement("div");
		group.className = "juneau-view-timeline-chips";
		group.setAttribute("role", "group");
		group.setAttribute("aria-label", t("juneau.views.timeline.filter", "Filter by kind"));
		const chips = [];
		function sync() {
			for (const c of chips) c.btn.setAttribute("aria-pressed", c.kind === null ? String(st.kinds.size === 0) : String(st.kinds.has(c.kind)));
		}
		function add(kind, label) {
			const btn = document.createElement("button");
			btn.type = "button";
			btn.className = "juneau-view-timeline-chip";
			btn.textContent = label;
			btn.addEventListener("click", function () {
				if (kind === null) st.kinds.clear();
				else if (st.kinds.has(kind)) st.kinds.delete(kind);
				else st.kinds.add(kind);
				sync();
				st.load(true);
			});
			chips.push({ kind: kind, btn: btn });
			group.appendChild(btn);
		}
		add(null, t("juneau.views.timeline.all", "All"));
		for (const k of st.kindMap.keys()) add(k, st.kindLabels[k] || k);
		sync();
		return group;
	}

	function openTimelineComposer(st, action) {
		const formUrl = timelineUrl(action.form, st.rowId);
		if (!formUrl) return;
		const opener = document.activeElement;
		timelineRequest(formUrl, "GET", st.root, null, st.signal).then(function (r) {
			const payload = r.body;
			if (!r.ok || !payload?.form || payload.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION
				|| payload.form.contractVersion !== JUNEAU_DIALOG_FORM_CONTRACT_VERSION)
				throw new Error(timelineMessage(payload, r.status));
			showTimelineComposer(st, action, payload, opener);
		}).catch(function (err) {
			renderAsyncStatus(st.status, "error", err?.message || t("juneau.views.timeline.loadFailed", "The timeline could not be loaded."));
		});
	}

	function showTimelineComposer(st, action, payload, opener) {
		const seq = ++dialogSeq;
		const modal = { title: payload.title || action.label, form: payload.form, confirmLabel: action.label };
		const ui = buildDialogOverlay(modal, action, null, null, null, seq);
		const err = document.createElement("p");
		err.className = "juneau-view-dialog-error";
		err.setAttribute("role", "alert");
		err.hidden = true;
		ui.dialog.insertBefore(err, ui.dialog.querySelector(".juneau-view-dialog-actions"));
		function close() { popLayer(ui.backdrop); }
		ui.cancelBtn.addEventListener("click", close);
		ui.dismissBtn.addEventListener("click", close);
		ui.confirmBtn.addEventListener("click", function () {
			if (!validateDialogForm(ui.dialog, true)) return;
			const fields = collectDialogFormFields(ui.dialog);
			const url = timelineUrl(action.endpoint, st.rowId);
			if (!url) return;
			ui.confirmBtn.disabled = true;
			err.hidden = true;
			timelineRequest(url, String(action.method || "POST").toUpperCase(), st.root, { ...fields, timeline: true }, st.signal).then(function (r) {
				if (!r.ok) throw new Error(timelineMessage(r.body, r.status));
				const row = r.body?.row;
				close();
				if (row?.id != null && row.at != null && st.kinds.size === 0) {
					const li = prependTimelineEntry(st, row);
					if (li) li.focus();
				} else {
					st.load(true);
				}
				opener?.focus?.();
			}).catch(function (e) {
				ui.confirmBtn.disabled = false;
				err.textContent = e?.message || t("juneau.views.refusal.requestFailed", "the request could not be completed");
				err.hidden = false;
			});
		});
		pushLayer(ui.backdrop, { kind: "dialog", portal: true, trapFocus: true, lightDismiss: false, detachOnPop: true });
	}

	/**
	 * Paints a timeline into `host`.  `spec` is the TimelineDef wire map; `rowId` the parent row id, or null for a
	 * page-level timeline (whose URLs then carry no `{id}`).  `opts.signal` aborts in-flight requests and `opts.onTotal`
	 * hears the total count of the first page.  Returns a promise of the first load (it never rejects).
	 */
	function paintTimeline(host, spec, rowId, opts) {
		clearElementChildren(host);
		const root = document.createElement("div");
		root.className = "juneau-view-timeline";
		host.appendChild(root);
		const st = {
			root: root, spec: spec, rowId: rowId, signal: opts?.signal || null, onTotal: opts?.onTotal || null,
			kinds: new Set(), kindMap: new Map(), kindLabels: {}, cursor: null, count: 0, total: null, hasMore: false,
			loading: false, token: 0
		};
		for (const k of Array.isArray(spec?.kinds) ? spec.kinds : []) {
			if (k?.id) {
				st.kindMap.set(String(k.id), k);
				st.kindLabels[k.id] = k.label || String(k.id);
			}
		}
		const pageSize = Number.isInteger(spec?.pageSize) && spec.pageSize > 0 ? spec.pageSize : 25;
		const compose = Array.isArray(spec?.compose) ? spec.compose : [];
		if (compose.length) {
			const bar = document.createElement("div");
			bar.className = "juneau-view-timeline-compose";
			for (const a of compose) {
				const btn = document.createElement("button");
				btn.type = "button";
				btn.className = "juneau-view-timeline-composebtn";
				btn.dataset.actionId = String(a.id);
				if (a.icon) btn.appendChild(timelineIcon(a.icon, "juneau-view-timeline-composeicon"));
				const txt = document.createElement("span");
				txt.textContent = String(a.label);
				btn.appendChild(txt);
				btn.addEventListener("click", function () { openTimelineComposer(st, a); });
				bar.appendChild(btn);
			}
			root.appendChild(bar);
		}
		if (spec?.filterChips === true && st.kindMap.size) root.appendChild(buildTimelineChips(st));
		st.feed = document.createElement("ol");
		st.feed.className = "juneau-view-timeline-feed";
		root.appendChild(st.feed);
		st.empty = document.createElement("div");
		st.empty.className = "juneau-view-timeline-empty";
		st.empty.hidden = true;
		st.empty.textContent = spec?.emptyText || t("juneau.views.timeline.empty", "No activity yet.");
		root.appendChild(st.empty);
		st.more = document.createElement("button");
		st.more.type = "button";
		st.more.className = "juneau-view-timeline-older";
		st.more.hidden = true;
		st.more.textContent = t("juneau.views.timeline.loadOlder", "Load older");
		root.appendChild(st.more);
		st.status = document.createElement("div");
		st.status.className = "juneau-view-timeline-status";
		root.appendChild(st.status);
		function url(reset) {
			const base = timelineUrl(spec?.endpoint, rowId);
			if (!base) return null;
			const q = ["limit=" + pageSize];
			if (!reset && st.cursor) q.push("before=" + encodeURIComponent(st.cursor));
			for (const k of st.kinds) q.push("kind=" + encodeURIComponent(k));
			return base + (base.includes("?") ? "&" : "?") + q.join("&");
		}
		st.load = function (reset) {
			const target = url(reset);
			if (!target) {
				renderAsyncStatus(st.status, "error", t("juneau.views.timeline.loadFailed", "The timeline could not be loaded."));
				return Promise.resolve();
			}
			if (reset) {
				st.token++;
				clearElementChildren(st.feed);
				st.cursor = null;
				st.count = 0;
				st.empty.hidden = true;
				syncTimelineMore(st, false);
			} else if (st.loading) {
				return Promise.resolve();
			}
			const mine = st.token;
			st.loading = true;
			st.more.disabled = true;
			renderAsyncStatus(st.status, "loading");
			return timelineRequest(target, "GET", root, null, st.signal).then(function (r) {
				if (mine !== st.token || st.signal?.aborted) return;
				if (!r.ok || !Array.isArray(r.body?.entries)) throw new Error("E-TIMELINE-001 bad response");
				const before = st.count;
				const first = appendTimelineEntries(st, r.body.entries);
				if (r.body.total != null) { st.total = r.body.total; st.onTotal?.(st.total); }
				syncTimelineMore(st, r.body.hasMore);
				renderAsyncStatus(st.status, "ok");
				st.empty.hidden = st.count !== 0;
				if (!reset && before > 0 && first) first.focus();
			}).catch(function (e) {
				if (mine !== st.token || st.signal?.aborted || e?.name === "AbortError") return;
				renderAsyncStatus(st.status, "error", t("juneau.views.timeline.loadFailed", "The timeline could not be loaded."));
				st.more.disabled = false;
			}).finally(function () {
				if (mine === st.token) st.loading = false;
			});
		};
		st.more.addEventListener("click", function () { st.load(false); });
		return st.load(true);
	}

	/** Paints a timeline tab; the tab label's count follows the feed's total when the tab asks for `count: "rows"`. */
	function paintTimelineTab(panel, tab, pane, tabCtx, rowId) {
		clearElementChildren(pane);
		if (!tab.timeline) {
			renderAsyncStatus(pane, "error", t("juneau.views.timeline.loadFailed", "The timeline could not be loaded."));
			return undefined;
		}
		const onTotal = tab.count === "rows" ? function (n) {
			if (panel._juneauStrip) panel._juneauStrip.setLabel(tab.id, tab.title + " (" + n + ")");
		} : null;
		return paintTimeline(pane, tab.timeline, rowId, { signal: tabCtx.signal, onTotal: onTotal });
	}

	/** Paints every not-yet-painted page-level timeline card under `scope` from its `data-juneau-timeline` definition. */
	function initTimelines(scope) {
		const root = scope || document;
		for (const el of root.querySelectorAll("[data-juneau-timeline]")) {
			if (el.dataset.juneauTimelineWired === "1") continue;
			el.dataset.juneauTimelineWired = "1";
			const def = parseJsonSafe(el.dataset.juneauTimeline ?? null);
			if (def && typeof def === "object") paintTimeline(el, def, null, null);
		}
	}

	/** The model RowDetail handle of a row, or null when the object model is not loaded or the row has none. */
	function modelDetailHandle(table, rowId) {
		const r = rowId == null ? null : modelTable(table)?.row(String(rowId));
		return r?.detail || null;
	}

	function modelTabHandle(table, rowId, tabId) {
		return modelDetailHandle(table, rowId)?.tab(tabId) || null;
	}

	/** Builds the tab strip for a tabbed detail panel once its first payload (or the inline row) is in hand. */
	function paintTabbedDetail(panel, ctx, table, tr, detail, body, rowData, rowId) { // NOSONAR javascript:S107 - the detail paint context is already one flat argument list
		const shell = panel.querySelector("[data-juneau-detail-tabs]");
		if (!shell) return;
		panel._juneauRowData = rowData || {};
		panel._juneauValues = body?.fields && typeof body.fields === "object" ? body.fields : {};
		const ac = new AbortController();
		panel._juneauTabsAbort = ac;
		paintDetailHeaderActions(panel, detail, table, tr, ctx, rowData, rowId);
		const headHandle = modelDetailHandle(table, rowId);
		if (headHandle) {
			// Handler entries of the header actions are painted by the model layer, into the header line.
			headHandle._hooks = Object.assign(headHandle._hooks || {}, {
				refresh: function () {
					const dt = ctx.dataTable, row = dt?.row ? dt.row(tr) : null, tpl = findRowDetailTemplate(table);
					if (!row?.length || !tpl || !row.child.isShown()) return;
					const active = panel._juneauStrip ? panel._juneauStrip.activeId() : null;
					const mt = modelTable(table);
					abortDetailTabs(panel);
					NS.regions?.teardownRegionsIn(panel);
					teardownNestedTables(panel);
					teardownDetailBarSlot(panel);
					row.child.hide();
					// The row is closed for a moment: say so on the bus.  The model handles are kept (reattachDetail
					// below), so the model's collapsed bookkeeping is deliberately not run.
					tr.classList.remove("juneau-view-detail-open");
					setDetailToggleExpanded(tr, false);
					publishDetail(ctx, tr.getAttribute(ROW_ID_ATTR), false, ctx._detailGeneration?.get(tr) || 0);
					if (mt) mt._reopenPending = true;
					try { expandDetailRow(table, ctx, ctx.viewDef, tpl, dt, tr, row, active); }
					finally { if (mt) mt._reopenPending = false; }
				}
			});
			headHandle._paintActions();
		}
		if (!NS.helpers?.tabStrip) {
			renderAsyncStatus(shell, "error", t("juneau.views.detail.tabHelpersMissing", "The tab helpers are not loaded."));
			return;
		}
		const counts = body?.counts && typeof body.counts === "object" ? body.counts : {};
		const facts = { ...rowData, ...panel._juneauValues };
		const visible = detail.tabs.filter(function (t) {
			return !(t.visibleWhen && NS.rules?.testRow && !NS.rules.testRow(t.visibleWhen, facts));
		});
		if (!visible.length) {
			renderAsyncStatus(shell, "empty", t("juneau.views.detail.none", "No details available."));
			return;
		}
		const tabs = visible.map(function (t) {
			const n = counts[t.id];
			return {
				id: t.id,
				label: n == null ? t.title : t.title + " (" + n + ")",
				lazy: true,
				populate: function (pane, tabCtx) {
					const fail = function (err) { paintTabError(panel, t, pane, tabCtx, err); };
					let r;
					const loaded = function () {
						if (tabCtx.signal?.aborted) return;
						const th = modelTabHandle(table, rowId, t.id);
						if (th) th._fire("loaded", { count: counts[t.id] });
					};
					try { r = populateTab(panel, ctx, table, detail, t, pane, tabCtx, rowId, body); } catch (err) { fail(err); return undefined; }
					if (r && typeof r.then === "function") return r.then(function () { loaded(); }, fail);
					loaded();
					return r;
				}
			};
		});
		const remembered = panel._juneauInitialTab || ctx._rememberedTab;
		const active = remembered && visible.some(function (t) { return t.id === remembered; }) ? remembered : null;
		const seen = new Set();
		const noCache = detail.cache === "none";
		let wrapper = null;
		wrapper = NS.helpers.tabStrip(tabs, {
			mode: "tab", signal: ac.signal, active: active,
			onReset: function (_id, pane) { NS.regions?.teardownRegionsIn(pane); teardownNestedTables(pane); },
			onActivate: function (id) {
				ctx._rememberedTab = id;
				const dh = modelDetailHandle(table, rowId);
				if (dh) dh._activeId = id;
				modelTabHandle(table, rowId, id)?._fire("activated", {});
				// cache "none": every activation after the first rebuilds the tab.
				if (noCache && seen.has(id) && wrapper) wrapper.juneauTabs.reset(id);
				seen.add(id);
			}
		});
		seen.add(wrapper.juneauTabs.activeId());
		const dhandle = modelDetailHandle(table, rowId);
		if (dhandle) {
			dhandle._hooks = Object.assign(dhandle._hooks || {}, { activateTab: function (id) { wrapper.juneauTabs.activate(id); } });
		}
		panel._juneauStrip = wrapper.juneauTabs;
		panel._juneauDetail = detail;
		panel.invalidateTab = function (id) { if (isAttachedNode(panel)) panel._juneauStrip.reset(id); };
		panel.invalidateAll = function () { if (isAttachedNode(panel)) panel._juneauStrip.resetAll(); };
		shell.appendChild(wrapper);
	}

	function paintDetailBarSlot(bar, anchor) {
		if (!bar || typeof bar.id !== "string" || bar.id === "") return null;
		if (bar.contractVersion && bar.contractVersion !== "1") return null;
		const built = buildDialogBarSlotRegion(bar);
		if (!built) return null;
		built.region.className = "jc-bar-slot juneau-view-detail-bar-slot";
		built.region.dataset.juneauBarSlotAnchor = anchor;
		return built;
	}

	function buildNestedSlot(nested, parentTable) { // NOSONAR javascript:S1481 -- nested-slot seam; do not delete.
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-detail-nested";
		wrap.dataset.juneauNested = "1";
		wrap.dataset.juneauNestedContract = nested.contractVersion || JUNEAU_NESTED_CONTRACT_VERSION;
		wrap.dataset.juneauNestedScopeParam = nested.parentScopeParam || "parentId";
		const v = nested.view || {};
		if (nested.contractVersion && nested.contractVersion !== JUNEAU_NESTED_CONTRACT_VERSION) {
			error("Juneau nested table '" + v.id + "': contract version mismatch; nested table withheld.");
			return wrap;
		}
		const table = document.createElement("table");
		table.dataset.juneauView = v.id;
		table.className = "juneau-view-table";
		const csrf = parentTable?.dataset.juneauCsrf;
		if (csrf) table.dataset.juneauCsrf = csrf;
		const csrfHeader = parentTable?.dataset.juneauCsrfHeader;
		if (csrfHeader) table.dataset.juneauCsrfHeader = csrfHeader;
		if (nested.selection) {
			table.setAttribute(SELECT_ATTR, "1");
			table.setAttribute(ROW_ID_FIELD_ATTR, nested.selection.rowIdField);
			table.setAttribute(SELECT_ALL_ATTR, nested.selection.selectAll === false ? "0" : "1");
			stampSelectionExtras(table, v.id, nested.selection);
		}
		const thead = document.createElement("thead");
		const tr = document.createElement("tr");
		const nestedDetail = nested.detail;
		if (nestedDetail) {
			const th = document.createElement("th");
			th.className = "juneau-view-detail-th";
			th.setAttribute("aria-label", t("juneau.views.expandHeader", "Expand"));
			tr.appendChild(th);
		}
		if (nested.selection) {
			const th = document.createElement("th");
			th.className = "juneau-view-select-th";
			th.setAttribute("aria-label", t("juneau.views.selectHeader", "Select"));
			tr.appendChild(th);
		}
		const cols = v.columns || [];
		for (const col of cols) {
			const th = document.createElement("th");
			th.textContent = col.title == null || col.title === "" ? col.data : col.title;
			tr.appendChild(th);
		}
		thead.appendChild(tr);
		table.appendChild(thead);
		wrap.appendChild(table);
		if (nestedDetail) wrap.appendChild(buildDetailTemplate(nestedDetail, table));
		return wrap;
	}

	/**
	 * ALWAYS returns a thenable.  Overlapping calls while {@code data-juneau-init-pending} is set return the SAME
	 * in-flight promise (not a fresh resolve, not a second init).  Flag + stash are cleared on settle
	 * (success OR failure).
	 */
	function initTable(table) {
		if (table.__juneauInitPromise) return table.__juneauInitPromise;
		const $ = window.jQuery;
		if ($?.fn?.dataTable?.isDataTable(table)) return Promise.resolve();

		let proceed, fail;
		const p = new Promise(function (res, rej) { proceed = res; fail = rej; });
		table.__juneauInitPromise = p;
		table.dataset.juneauInitPending = "1";

		function settleOk(v) {
			delete table.dataset.juneauInitPending;
			table.__juneauInitPromise = null;
			proceed(v);
		}
		function settleErr(err) {
			delete table.dataset.juneauInitPending;
			table.__juneauInitPromise = null;
			fail(err);
		}

		// The async wrapper runs beginInitTable synchronously; a synchronous throw becomes a rejection and settles through settleErr.
		(async function () { return beginInitTable(table); })().then(settleOk, settleErr);
		return p;
	}

	/**
	 * Inits every table[data-juneau-view] on the page, EXCEPT one scoped inside a [data-juneau-page] ancestor.
	 * A host that stamps that attribute around lazy/hidden tables owns first-init via `initTable` /
	 * `initTableFromDef` (HTML-slot `JuneauViews.regions.mount` uses the latter) rather than the eager
	 * DOMContentLoaded scan below - DataTables mis-sizes columns initialized inside a display:none panel.
	 * A standalone page with no page-id ancestor is unaffected - every one of its tables is still inited
	 * exactly as before.  HTML-slot nav stamps `data-juneau-page` on the nav itself, not around tables.
	 *
	 * Also skipped: a table inside a [data-juneau-slot-table] wrapper (built by `mountTableSlot`).  Slot tables carry no
	 * `juneau-view:<id>` sidecar - the card envelope is their definition - and `paintSlotTable` already inits them, so
	 * a scan that raced the slot mount would only log "missing JSON sidecar" for a table that is being set up correctly.
	 */
	function initAll() {
		const tables = document.querySelectorAll("table[data-juneau-view]");
		Array.prototype.forEach.call(tables, function (t) {
			if (t.closest?.("[data-juneau-page]")) return;
			// Skip tables built into a slot by mountTableSlot: they carry no sidecar (the envelope is their definition)
			// and paintSlotTable already inits them, so a scan that races the slot mount would only log a missing sidecar.
			if (t.closest?.("[data-juneau-slot-table]")) return;
			// Skip nested tables (a table inside a row-detail section).  They init lazily - after the
			// parent detail GET succeeds and their pane is visible (see prepareNestedTable) - never on this eager
			// page-load scan.  At DOMContentLoaded a nested table is still inert inside its <template> and is not
			// matched here anyway; this guard covers a nested table already cloned into an open panel.
			if (t.closest?.("[" + NESTED_ATTR + "]") || t.closest?.(".juneau-view-detail-panel")) return;
			initTable(t);
		});
		// Server-painted status probe groups are standalone chrome (not tied to a table); enhance them page-wide.
		initProbeGroups(document);
	}

	// HTML-slot page nav is author markup, not a runtime: the current section/child already carry
	// aria-current="page", CSS styles that attribute, and clicks are ordinary hrefs (full page load).

	// ==================================================================================================================
	// Instant cursor tooltip (icon-only ribbon / paging / helper-button chrome)
	//
	// Native `title` waits about a second and lives in the browser's own bubble.  Icon-only paging
	// chevrons, ribbon glyphs, and the paging "Rows per page" menu stamp `data-jc-tip` at emit
	// (never `title`) so the compact `.jc-tip` is the only hover box.  This helper:
	//   - installs one set of document listeners (survives table redraws that replace buttons)
	//   - also promotes leftover `title` onto `data-jc-tip` on first hover inside ribbon/paging/
	//     toolbar/helper-btn hosts (pin-lag / third-party buttons); `aria-label` is left alone
	//   - paints one floating `.jc-tip` node with the label as plain text (never HTML)
	//   - does not promote titles on form fields, or on nodes outside those hosts (so a
	//     delayed native title on a random page control stays native)
	// ==================================================================================================================

	const JC_TIP_ID = "jc-cursor-tip";
	const JC_TIP_OFFSET = 12;
	const JC_TIP_CHROME = {
		"juneau-view-pagingpill": true,
		"juneau-view-pagingpill-btn": true,
		"juneau-view-pagingpill-menubtn": true,
		"juneau-view-ribbon-group": true,
		"juneau-view-ribbon-btn": true,
		"juneau-view-toolbar-row": true,
		"juneau-view-toolbar-left": true,
		"juneau-view-toolbar-right": true,
		"juneau-view-detail-actions": true,
		"juneau-view-helper-btn": true,
		"juneau-view-helper-btn-row": true
	};

	let cursorTipBound = false;

	function isFormFieldTag(el) {
		const tag = el?.tagName ? String(el.tagName).toUpperCase() : "";
		return tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || tag === "OPTION";
	}

	function hasChromeTipClass(el) {
		if (!el) return false;
		const cn = classStringOf(el);
		if (!cn) return false;
		const parts = cn.split(/\s+/);
		for (const part of parts) {
			if (JC_TIP_CHROME[part]) return true;
		}
		return false;
	}

	/**
	 * Accessible name + custom cursor tip, never a native `title` (browsers cannot style that
	 * bubble; it is taller than the compact tooltip used here).
	 */
	function stampChromeTip(el, text) {
		const t = text == null ? "" : String(text);
		if (t !== "") {
			el.dataset.jcTip = t;
			el.setAttribute("aria-label", t);
		} else {
			delete el.dataset.jcTip;
		}
		clearNativeTitle(el);
	}

	function inChromeHost(el) {
		let n = el;
		while (n?.nodeType === 1) {
			if (hasChromeTipClass(n)) return true;
			n = n.parentNode;
		}
		return false;
	}

	function readTitle(el) {
		if (!el) return "";
		const attr = typeof el.getAttribute === "function" ? el.getAttribute("title") : null;
		if (attr != null && String(attr) !== "") return String(attr);
		if (el.title != null && String(el.title) !== "") return String(el.title);
		return "";
	}

	function clearNativeTitle(el) {
		if (typeof el.removeAttribute === "function") el.removeAttribute("title");
		el.title = "";
	}

	function promoteTitle(el, text) {
		el.dataset.jcTip = text;
		clearNativeTitle(el);
	}

	function elementFromEventTarget(t) {
		if (!t) return null;
		if (t.nodeType === 1) return t;
		return t.parentNode?.nodeType === 1 ? t.parentNode : null;
	}

	/**
	 * Resolves the tooltip host for a hover target: an ancestor with {@code data-jc-tip} (explicit),
	 * or a titled node inside ribbon/paging/toolbar chrome whose {@code title} is then moved onto
	 * {@code data-jc-tip}.  Form fields never qualify.
	 */
	function cursorTipHost(t) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
		const start = elementFromEventTarget(t);
		if (!start) return null;

		let n = start;
		while (n?.nodeType === 1) {
			if (isFormFieldTag(n)) return null;
			const explicit = typeof n.getAttribute === "function" ? n.getAttribute("data-jc-tip") : null; // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
			if (explicit != null) return String(explicit).trim() === "" ? null : n;
			n = n.parentNode;
		}

		n = start;
		while (n?.nodeType === 1) {
			if (isFormFieldTag(n)) return null;
			const title = readTitle(n);
			if (title && inChromeHost(n)) {
				promoteTitle(n, title);
				return n;
			}
			n = n.parentNode;
		}
		return null;
	}

	function cursorTipEl() {
		if (typeof document === "undefined" || typeof document.getElementById !== "function") return null;
		let el = document.getElementById(JC_TIP_ID);
		if (!el && document.body) {
			el = document.createElement("div");
			el.id = JC_TIP_ID;
			el.className = "jc-tip";
			el.setAttribute("role", "tooltip");
			el.style.display = "none";
			document.body.appendChild(el);
		}
		return el || null;
	}

	function cursorTipPosition(el, x, y) {
		if (!el) return;
		const vw = (typeof window !== "undefined" && window.innerWidth) ? window.innerWidth : 1024;
		const vh = (typeof window !== "undefined" && window.innerHeight) ? window.innerHeight : 768;
		const w = el.offsetWidth || 0;
		const h = el.offsetHeight || 0;
		let left = x + JC_TIP_OFFSET;
		let top = y + JC_TIP_OFFSET;
		if (left + w > vw - 4) left = Math.max(4, x - JC_TIP_OFFSET - w);
		if (top + h > vh - 4) top = Math.max(4, y - JC_TIP_OFFSET - h);
		el.style.left = left + "px";
		el.style.top = top + "px";
	}

	function cursorTipHide() {
		const el = (typeof document !== "undefined" && typeof document.getElementById === "function")
			? document.getElementById(JC_TIP_ID) : null;
		if (el) el.style.display = "none";
	}

	function cursorTipShow(text, x, y) {
		const content = text == null ? "" : String(text);
		if (content.trim() === "") { cursorTipHide(); return; }
		const el = cursorTipEl();
		if (!el) return;
		el.textContent = content;
		el.style.display = "block";
		cursorTipPosition(el, x, y);
	}

	/**
	 * Installs (once) the document listeners that drive the cursor tooltip.  DOM-guarded and
	 * idempotent; safe to call from tests after the automatic bootstrap has already run.
	 */
	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function initCursorTooltip() {
		if (cursorTipBound) return;
		if (typeof document === "undefined" || typeof document.addEventListener !== "function") return;
		cursorTipBound = true;
		document.addEventListener("mouseover", function (e) {
			const host = cursorTipHost(e.target);
			if (host) cursorTipShow(host.getAttribute("data-jc-tip") || "", e.clientX, e.clientY); // NOSONAR javascript:S7761 -- reads are deliberately attribute-based; this file's duck-typed/test-shim DOM does not guarantee the .dataset API (see the notes above)
		});
		document.addEventListener("mousemove", function (e) {
			const el = document.getElementById(JC_TIP_ID);
			if (!el || el.style.display === "none") return;
			if (cursorTipHost(e.target)) cursorTipPosition(el, e.clientX, e.clientY);
			else cursorTipHide();
		});
		document.addEventListener("mouseout", function (e) {
			const host = cursorTipHost(e.target);
			if (!host) return;
			const to = e.relatedTarget;
			if (to && typeof host.contains === "function" && host.contains(to)) return;
			cursorTipHide();
		});
	}

	// ==================================================================================================================
	// BUS BINDING
	// ==================================================================================================================

	/**
	 * The datatables card type's message-bus surface: the five framework topics a table owns (selection:, filter:,
	 * redraw:, detail:, bulk:), the cmd:<id> ops it handles, and the {@code filter} subscription role.
	 *
	 * <p>A table finds its bus through its console card host ({@link #findBus}); a table on a plain page has
	 * {@code ctx.bus === null}, every publisher is a no-op, and the ops still run - the ribbon calls
	 * {@link #applyCmd} directly there.
	 *
	 * <p>Option filters are never DataTables column searches.  In CLIENT mode an option is a row predicate:
	 * {@code ctx.refreshRibbonRowFilter} rebuilds it from {@code ctx.activeState} and a {@code draw()} applies it.  In
	 * SERVER mode {@code ctx.redraw()} reloads, and the request derives the options from {@code ctx.activeState}.
	 *
	 * <p>{@code detail:<id>} reports a panel the user or an op opens or closes.  A redraw (sort, search or page)
	 * discards every open panel without publishing {@code expanded:false}, because DataTables drops child rows on
	 * {@code draw.dt}; a subscriber that tracks open rows should clear them on {@code redraw:<id>}.
	 *
	 * @example
	 * // Any card, script or ribbon item filters the `changes` table; it applies the patch, redraws, then publishes
	 * // the resulting state itself (the one-writer rule):
	 * JuneauViews.bus.publish('cmd:changes', {schemaVersion: 1, op: 'set-filter', options: {age: 'new'}, columns: {owner: 'jb'}});
	 * JuneauViews.bus.subscribe('filter:changes', function (f) {
	 *   console.log(f.search, f.columns, f.options);   // {search: '', columns: {owner: 'jb'}, options: {age: 'new', ...}}
	 * });
	 * // A plain (non-console) page drives the same op without a bus:
	 * const t = document.querySelector('table[data-juneau-view="changes"]');
	 * JuneauViews.tableBus.applyCmd(t, t.__juneauCtx, {schemaVersion: 1, op: 'reload', resetPaging: true});
	 */

	/** Rows carried in selection:<id> before rowsTruncated is set; a card's selectionRowsCap overrides it. */
	const SELECTION_ROWS_CAP = 200;

	/** The cmd:<id> ops the datatables type handles.  The shell owns `refresh` for every type. */
	const TABLE_OP_IMPLS = {
		"reload": function (_table, ctx, cmd) {
			const d = ctx.dataTable;
			if (!d) return;
			ctx._pollDrawPending = false;   // the operator's draw, not the poll timer's (see ctx.redraw)
			reloadTableData(d, cmd.resetPaging !== true);
		},
		"clear-selection": function (table, ctx) { setSelection(table, ctx, []); },
		"select": function (table, ctx, cmd) { setSelection(table, ctx, Array.isArray(cmd.ids) ? cmd.ids : []); },
		"set-filter": function (table, ctx, cmd) { applyFilterPatch(table, ctx, cmd); },
		"pause-polling": function (_table, ctx) { setPollPaused(ctx, true); },
		"resume-polling": function (_table, ctx) { setPollPaused(ctx, false); },
		"collapse-all": function (_table, ctx) {
			if (typeof ctx.collapseAllDetailRows === "function") ctx.collapseAllDetailRows();
		}
	};
	const TABLE_OPS = Object.keys(TABLE_OP_IMPLS);

	// ---- pure ----

	function selectionPayload(viewId, prevIds, ids, rowFor, cap) {
		const prev = new Set(prevIds || []);
		const now = new Set(ids);
		const limit = cap > 0 ? cap : SELECTION_ROWS_CAP;
		const out = {
			schemaVersion: 1, viewId: viewId, ids: ids.slice(),
			rows: ids.slice(0, limit).map(function (id) { return rowFor(id); }),
			added: ids.filter(function (id) { return !prev.has(id); }),
			removed: (prevIds || []).filter(function (id) { return !now.has(id); }),
			count: ids.length
		};
		if (ids.length > limit) out.rowsTruncated = true;
		return out;
	}

	/** Only non-empty columns appear, keys sorted so two equal filters serialize identically. */
	function filterPayload(viewId, search, columns, options) {
		const cols = {};
		Object.keys(columns || {}).sort((a, b) => (a < b ? -1 : Number(a > b))).forEach(function (k) {
			const v = columns[k];
			if (v != null && v !== "") cols[k] = String(v);
		});
		return { schemaVersion: 1, viewId: viewId, search: search || "", columns: cols, options: { ...options } };
	}

	function redrawPayload(viewId, info, nested) {
		return {
			schemaVersion: 1, viewId: viewId, rowCount: info.recordsDisplay,
			page: { index: info.page, size: info.length, total: info.pages }, nested: !!nested
		};
	}

	function detailPayload(viewId, rowId, expanded, generation) {
		return { schemaVersion: 1, viewId: viewId, rowId: rowId, expanded: !!expanded, generation: generation };
	}

	function bulkPayload(viewId, action, succeeded, notFound, failed) {
		return { schemaVersion: 1, viewId: viewId, action: action, succeeded: succeeded, notFound: notFound, failed: failed };
	}

	/** Every declared ribbon option/optionGroup id with its current value (false / null when off). */
	function optionState(viewDef, activeState) {
		const state = activeState || {};
		const out = {};
		(viewDef.ribbon || []).forEach(function (a) {
			if (a.type === "option") out[a.id] = !!state[a.id];
			else if (a.type === "optionGroup") out[a.id] = state[a.id] == null ? null : state[a.id];
		});
		return out;
	}

	/**
	 * The framework topics a datatables card publishes without declaring them.  The same rule as the Java
	 * {@code DatatablesCardType.implicitTopics}: a card with no {@code dataUrl} (its columns come from a catalog,
	 * which this runs before knowing) gets all five; one with a {@code dataUrl} gets only the optional topics it sets.
	 */
	function implicitTopics(card) {
		const id = card.id;
		const view = card.table && typeof card.table === "object" ? card.table : card;
		const all = view.dataUrl == null;
		const out = [];
		if (all || view.selection != null) out.push("selection:" + id);
		out.push("filter:" + id, "redraw:" + id);
		if (all || view.detail != null) out.push("detail:" + id);
		if (all || view.bulk != null) out.push("bulk:" + id);
		return out;
	}

	// ---- binding ----

	/** The bus handle a card host carries; built by the datatables card handler from the shell's card context. */
	function cardBus(card, cardCtx) {
		const topics = new Set(implicitTopics(card));
		const has = function (family) { return topics.has(family + ":" + card.id); };
		return {
			cardId: card.id,
			publish: function (topic, payload) { return cardCtx.publish(topic, payload); },
			subscribe: function (topic, fn, opts) { return cardCtx.subscribe(topic, fn, opts); },
			selectionRowsCap: card.selectionRowsCap,
			topics: { selection: has("selection"), detail: has("detail"), bulk: has("bulk") }
		};
	}

	/** The nearest ancestor's __juneauBus, or null.  Stops at an enclosing view table: nested tables never publish. */
	function findBus(table) {
		let n = table?.parentNode;
		while (n) {
			if (n.__juneauBus) return n.__juneauBus;
			if (n.tagName === "TABLE") return null;
			n = n.parentNode;
		}
		return null;
	}

	function publishOn(ctx, family, payload) {
		if (ctx.bus) ctx.bus.publish(family + ":" + ctx.bus.cardId, payload);
	}

	function cardIdOf(ctx) { return ctx.bus ? ctx.bus.cardId : ctx.viewDef.id; }

	function busError(code, message) {
		if (NS.bus?.BusError) return new NS.bus.BusError(code, message);
		const e = new Error(code + ": " + message);
		e.code = code;
		return e;
	}

	function ribbonOptionItem(viewDef, id) {
		return (viewDef.ribbon || []).find(function (a) {
			return (a.type === "option" || a.type === "optionGroup") && a.id === id;
		}) || null;
	}

	/** The current page's row data by id: the rows a `select` may pick (the same drop rule as bindSelectionPrune). */
	function loadedRowsById(ctx) {
		const out = new Map();
		const field = ctx.selectionState?.rowIdField;
		const dt = ctx.dataTable;
		if (!dt || !field) return out;
		dt.rows({ page: "current" }).data().toArray().forEach(function (r) {
			if (r?.[field] != null) out.set(String(r[field]), r);
		});
		return out;
	}

	/** A JSON copy of one selected row: the selection snapshot when present, else the loaded row, else {id}. */
	function rowSnapshot(ctx, id) {
		const data = ctx.selectionState.snapshots?.[id] || loadedRowsById(ctx).get(id);
		return data == null ? { id: id } : JSON.parse(JSON.stringify(data)); // NOSONAR javascript:S7784 - JSON round-trip deliberately normalizes to plain JSON
	}

	function readFilter(ctx) {
		const dt = ctx.dataTable;
		const columns = {};
		(ctx.optsColumns || []).forEach(function (c, i) {
			if (typeof c?.data !== "string") return;
			const v = getColumnExpr(ctx, dt.column(i));   // a DSL column's expression lives in ctx._colExprs, not col.search()
			if (v) columns[c.data] = v;
		});
		return filterPayload(ctx.viewDef.id, dt.search(), columns, optionState(ctx.viewDef, ctx.activeState));
	}

	/** Publishes filter:<id> (and feeds onFilter listeners) only when it differs from the last value sent. */
	function emitFilter(ctx) {
		if (!ctx.dataTable) return;
		if (!ctx.bus && !ctx._filterListeners?.length) return;
		const payload = readFilter(ctx);
		const json = JSON.stringify(payload);
		if (json === ctx._lastFilterJson) return;
		ctx._lastFilterJson = json;
		(ctx._filterListeners || []).slice().forEach(function (fn) { fn(payload); });
		publishOn(ctx, "filter", payload);
	}

	function emitRedraw(ctx) {
		if (!ctx.bus || !ctx.dataTable) return;
		publishOn(ctx, "redraw", redrawPayload(ctx.viewDef.id, ctx.dataTable.page.info(), !!ctx.nestedScope));
	}

	/** Publishes selection:<id> when the selected ids (in selection order) changed since the last publish. */
	function emitSelection(table, ctx) {
		if (gridActive(ctx) && ctx.selectionState) {
			gridSyncSelected(table, ctx);
		}
		const bus = ctx?.bus;
		if (!bus?.topics.selection || !ctx.selectionState) return;
		const ids = Array.from(ctx.selectionState.selected);
		const prev = ctx._busSelectionIds;
		if (prev?.length === ids.length && prev.every(function (id, i) { return id === ids[i]; })) return;
		ctx._busSelectionIds = ids;
		publishOn(ctx, "selection", selectionPayload(ctx.viewDef.id, prev, ids,
			function (id) { return rowSnapshot(ctx, id); }, bus.selectionRowsCap));
	}

	function publishDetail(ctx, rowId, expanded, generation) {
		if (ctx?.bus?.topics.detail) publishOn(ctx, "detail", detailPayload(ctx.viewDef.id, rowId, expanded, generation));
	}

	function publishBulk(ctx, action, succeeded, notFound, failed) {
		if (ctx?.bus?.topics.bulk) publishOn(ctx, "bulk", bulkPayload(ctx.viewDef.id, action, succeeded, notFound, failed));
	}

	/** Registers a local filter listener (the ribbon uses it on a page with no bus).  Returns the unregister. */
	function onFilter(ctx, fn) {
		ctx._filterListeners = ctx._filterListeners || [];
		ctx._filterListeners.push(fn);
		return function () {
			const i = ctx._filterListeners.indexOf(fn);
			if (i >= 0) ctx._filterListeners.splice(i, 1);
		};
	}

	/** Replaces the selection with `ids`, limited to selectable rows on the current page (bindSelectionPrune's drop rule). */
	function setSelection(table, ctx, ids) {
		const st = ctx.selectionState;
		if (!st) return;
		const loaded = loadedRowsById(ctx);
		const blocked = new Set();
		ownRowsWithId(table).forEach(function (tr) {
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			if (cb?.disabled) blocked.add(tr.getAttribute(ROW_ID_ATTR));
		});
		st.selected = new Set(ids.map(String).filter(function (id) { return loaded.has(id) && !blocked.has(id); }));
		if (st.snapshots) {
			Object.keys(st.snapshots).forEach(function (id) { if (!st.selected.has(id)) delete st.snapshots[id]; });
			st.selected.forEach(function (id) { st.snapshots[id] = loaded.get(id); });
		}
		ownRowsWithId(table).forEach(function (tr) {
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			if (cb) cb.checked = st.selected.has(tr.getAttribute(ROW_ID_ATTR));
		});
		refreshSelectAllHeaderState(table, ctx);
		if (ctx.bulkToolbar) ctx.bulkToolbar.refresh(st.selected.size);
		emitSelection(table, ctx);
	}

	function setPollPaused(ctx, paused) {
		ctx._pollPaused = paused;
		notifyPollPausedChange(ctx);
	}

	/**
	 * The set-filter op: options -> activeState (+ persist), then search/columns, then ONE redraw, then
	 * filter:<id>.  CLIENT mode rebuilds the ribbon row filter and draws in memory; SERVER mode reloads, so the
	 * request derivation carries the options.  A column goes through setColumnExpr, so a client-filtered column with
	 * search metadata installs its DSL predicate and an expression the engine rejects is logged and not applied.
	 *
	 * <p>{@code quiet} skips an option or column this table lacks without logging (the filter role, whose source
	 * payload is foreign and expected to carry extras).  Returns the option ids and column keys it applied.
	 */
	function applyFilterPatch(_table, ctx, patch, quiet) {
		const viewDef = ctx.viewDef;
		const dt = ctx.dataTable;
		const applied = { options: [], columns: [] };
		const refuse = function (message) { if (!quiet) error("Juneau view '" + viewDef.id + "': " + message + "; ignored."); };
		Object.keys(patch.options || {}).forEach(function (id) {
			const item = ribbonOptionItem(viewDef, id);
			if (!item) {
				refuse("set-filter names unknown ribbon option '" + id + "'");
				return;
			}
			const v = patch.options[id];
			if (item.type === "optionGroup" && v != null && !(item.options || []).some(function (o) { return o.id === v; })) {
				refuse("optionGroup '" + id + "' has no member '" + v + "'");
				return;
			}
			ctx.activeState[id] = item.type === "option" ? !!v : v;
			// A deselected group persists "" (never "null"), so the deselect survives a reload instead of the old member returning.
			if (item.persist && NS.ribbon?.persist) {
				if (ctx.activeState[id] != null) NS.ribbon.persist(viewDef, id, ctx.activeState[id]);
				else if (item.type === "optionGroup") NS.ribbon.persist(viewDef, id, "");
			}
			applied.options.push(id);
		});
		if (!dt) return applied;
		if (patch.search != null) dt.search(String(patch.search));
		if (Object.hasOwn(patch, "order")) {
			const pairs = Array.isArray(patch.order) && patch.order.length
				? orderPairsFromSort(patch.order, ctx.optsColumns)
				: resolveOrder(viewDef, ctx.optsColumns);   // null (or nothing resolvable) means the authored default order
			if (typeof dt.order === "function") {
				dt.order(pairs);
			}
		}
		Object.keys(patch.columns || {}).forEach(function (key) {
			const idx = liveDtIndex(key, ctx.optsColumns);
			if (idx < 0) {
				refuse("set-filter names unknown column '" + key + "'");
				return;
			}
			const v = patch.columns[key];
			const res = setColumnExpr(ctx, dt.column(idx), v == null ? "" : String(v));
			if (res.ok) applied.columns.push(key);
			else error("Juneau view '" + viewDef.id + "': set-filter column '" + key + "' rejected: " + (res.error?.message || "invalid expression") + "; ignored.");
		});
		if (ctx.clientFiltered) {
			if (ctx.refreshRibbonRowFilter) ctx.refreshRibbonRowFilter();
			dt.draw();
		} else {
			ctx.redraw();
		}
		emitFilter(ctx);
		return applied;
	}

	/** Maps a {@code [{column, dir}]} sort to DataTables {@code [[index, dir]]} pairs; a column the table lacks is dropped. */
	function orderPairsFromSort(sort, optsColumns) {
		const pairs = [];
		(sort || []).forEach(function (k) {
			const idx = liveDtIndex(k?.column, optsColumns);
			if (idx >= 0) {
				pairs.push([idx, k.dir === "desc" ? "desc" : "asc"]);
			}
		});
		return pairs;
	}

	/** Every ribbon option/optionGroup at its authored default (false for an option, the {@code default} member or null for a group). */
	function ribbonAuthoredDefaults(viewDef) {
		const out = {};
		(viewDef.ribbon || []).forEach(function (a) {
			if (a.type === "option") {
				out[a.id] = a.default === true;
			} else if (a.type === "optionGroup") {
				out[a.id] = a.default != null && (a.options || []).some(function (o) { return o.id === a.default; }) ? a.default : null;
			}
		});
		return out;
	}

	/**
	 * Applies a saved-filter plan ({@code {search, columns, order, options, view, resetView}}) with REPLACE semantics:
	 * every column filter currently set but not named is cleared, a column the table no longer has is ignored, and
	 * {@code order:null} means the authored default order.  Ribbon options not named stay as the user has them unless
	 * {@code resetView} (the Default entry), which returns every ribbon option to its authored default.  A
	 * {@code view} snapshot is applied first (it rebuilds the grid), then the filter patch makes the one redraw, one
	 * request and one filter:&lt;id&gt; event.
	 */
	function applyFilterState(ctx, state) {
		const table = ctx.table;
		const st = state || {};
		if (st.view && NS.config?.applyView && table) {
			NS.config.applyView(table, st.view);
			if (st.view.options && typeof NS.init?.applyRestoredOptionsToLiveGrid === "function") {
				NS.init.applyRestoredOptionsToLiveGrid(table, ctx, st.view.options);
			}
		} else if (st.resetView && ctx._configAppliedKey != null && NS.config?.applyView && table) {
			NS.config.applyView(table, null);
		}
		if (!ctx.dataTable) {
			return { options: [], columns: [] };
		}
		const cols = {};
		Object.keys(readFilter(ctx).columns || {}).forEach(function (k) { cols[k] = null; });
		Object.keys(st.columns || {}).forEach(function (k) {
			if (liveDtIndex(k, ctx.optsColumns) >= 0) {
				cols[k] = st.columns[k];
			}
		});
		const options = st.resetView ? { ...ribbonAuthoredDefaults(ctx.viewDef), ...st.options } : { ...st.options };
		groupApplyState(table, ctx, st.group ?? null);
		return applyFilterPatch(table, ctx, {
			search: st.search == null ? "" : st.search,
			columns: cols,
			order: Array.isArray(st.order) ? st.order : null,
			options: options
		}, true);
	}

	/** The live filter in capture shape: {@code {search, columns, sort:[{column,dir}], options}}. */
	function readFilterState(ctx) {
		const f = readFilter(ctx);
		const sort = [];
		const order = typeof ctx.dataTable?.order === "function" ? (ctx.dataTable.order() || []) : [];
		order.forEach(function (pair) {
			const def = (ctx.optsColumns || [])[pair?.[0]];
			if (def?.data != null && pair[1]) {
				sort.push({ column: String(def.data), dir: pair[1] === "desc" ? "desc" : "asc" });
			}
		});
		const state = { search: f.search, columns: f.columns, sort: sort, options: f.options };
		const group = groupReadState(ctx);
		if (group?.by.length) {
			state.group = group;
		}
		return state;
	}

	/** Runs one cmd:<id> payload against a table.  An op this type does not handle is E-JS-48. */
	function applyCmd(table, ctx, cmd) {
		const op = Object.hasOwn(TABLE_OP_IMPLS, cmd?.op) ? TABLE_OP_IMPLS[cmd.op] : null;
		if (!op)
			throw busError("E-JS-48", "card '" + cardIdOf(ctx) + "' (type 'datatables') has no op '" + cmd?.op + "'");
		return op(table, ctx, cmd);
	}

	/**
	 * The `filter` role: a filter:-shaped payload, or `map`ped fields whose targets are dotted
	 * ("columns.region", "options.age", "search"), applied as a set-filter patch.  An option or column this table
	 * lacks is skipped quietly (the source is foreign).  The role remembers which columns and options it last applied;
	 * one the next payload no longer carries is cleared, so a cleared source column clears this table's, while a
	 * filter the table's own user set is never touched.  A cleared source (null) leaves this table's filter alone.
	 */
	function filterRole(table, ctx, payload) {
		if (payload == null) return;
		const patch = {};
		Object.keys(payload).forEach(function (k) {
			const dot = k.indexOf(".");
			const head = dot < 0 ? k : k.slice(0, dot);
			if (head !== "search" && head !== "columns" && head !== "options") return;
			if (dot < 0) { patch[k] = payload[k]; return; }
			patch[head] = { ...patch[head] };
			patch[head][k.slice(dot + 1)] = payload[k];
		});
		const prev = ctx._roleApplied || { options: [], columns: [] };
		["options", "columns"].forEach(function (head) {
			prev[head].forEach(function (key) {
				if (patch[head] && Object.hasOwn(patch[head], key)) return;
				patch[head] = { ...patch[head] };
				patch[head][key] = null;
			});
		});
		const applied = applyFilterPatch(table, ctx, patch, true);
		ctx._roleApplied = {   // a key this pass cleared is no longer the role's to remember
			options: applied.options.filter(function (k) { return patch.options[k] != null; }),
			columns: applied.columns.filter(function (k) { return patch.columns[k] != null; })
		};
	}

	/**
	 * Called at the end of every constructTable (first build and every rebuild): binds redraw:/filter: to the fresh
	 * DataTables instance's draw.dt and publishes the table's starting filter: and selection:.  An inline-rows table
	 * has no ajax load, so its first draw already happened before this bind and its starting redraw: goes out here.
	 */
	function bindTable(table, ctx) {
		const dt = ctx.dataTable;
		if (!dt) return;
		ctx._lastFilterJson = null;
		if (typeof dt.on === "function") {
			dt.on("draw.dt", function (e) {
				if (e && e.target !== table) return;   // a nested table's draw bubbles up; it is not this table's
				emitRedraw(ctx);
				emitFilter(ctx);
				if (ctx._rowFeed?.deferred.size) {
					flushRowFrames(table, ctx);
				}
			});
			dt.on("preXhr.dt", function (e) { if (!e || e.target === table) noteFetchStart(ctx); });
			dt.on("xhr.dt", function (e, _settings, json) { if ((!e || e.target === table) && json != null) noteFetchDone(table, ctx); });
		}
		if (isInlineRows(dt)) {
			emitRedraw(ctx);
		}
		emitFilter(ctx);
		emitSelection(table, ctx);
	}

	/**
	 * Re-publishes a live table's filter:<id> and redraw:<id> even when unchanged: a View Settings restore that changed
	 * options on the live grid WITHOUT a rebuild calls this so linked cards follow.  It has no production caller yet; it is
	 * the hook for restoring saved state.  A rebuild (applyView / applyDraft
	 * -> buildTable) does not need it: constructTable's bindTable already publishes.
	 */
	function publishState(table) {
		const ctx = table?.__juneauCtx;
		if (!ctx?.dataTable) {
			return;
		}
		ctx._lastFilterJson = null;
		emitFilter(ctx);
		emitRedraw(ctx);
	}

	/** The datatables card handler's `ops`: each cmd:<id> op, resolved against the card's mounted view table. */
	function cardOps() {
		const out = {};
		TABLE_OPS.forEach(function (op) {
			out[op] = function (cmd, card, el) {
				const table = el.querySelector("table[data-juneau-view]");
				if (!table?.__juneauCtx) {
					throw busError("E-JS-48", "card '" + card.id + "' (type 'datatables') cannot run op '" + op + "' before its table is mounted");
				}
				return applyCmd(table, table.__juneauCtx, cmd);
			};
		});
		return out;
	}

	function cardFilterRole(payload, _meta, _card, el) {
		const table = el.querySelector("table[data-juneau-view]");
		if (table?.__juneauCtx) {
			filterRole(table, table.__juneauCtx, payload);
		}
	}

	// ==================================================================================================================
	// Live rows: the `rows` card role.  A frame is {schemaVersion:1, op:"upsert"|"remove", key, row?}.  Frames are
	// batched for ROW_FRAME_WINDOW_MS (last frame per key wins), then applied once: an on-screen row is patched in place
	// (upsert) or ghosted (remove); any other key is held as a pending change behind a "Show" banner.
	// ==================================================================================================================
	const ROW_FRAME_WINDOW_MS = 500;
	const ROW_HIGHLIGHT_MS = 2500;
	const ROW_GHOST_CLASS = "juneau-row-removed";
	const ROW_LIVE_CLASS = "juneau-row-live";
	const ROW_GHOST_LABEL_CLASS = "juneau-row-removed-label";

	/** The per-table live-row state: queued frames, pending off-screen changes, deferred (busy-row) frames. */
	function rowFrameState(ctx) {
		ctx._rowFeed ||= { queue: new Map(), timer: null, pending: new Map(), deferred: new Map(), fetchStartedAt: 0 };
		return ctx._rowFeed;
	}

	/** Returns the checked frame, or null after logging E-JS-130 (shape) or E-JS-131 (key does not match the row). */
	function checkRowFrame(frame, idField) {
		if (frame?.schemaVersion !== 1 || (frame.op !== "upsert" && frame.op !== "remove") || frame.key == null || frame.key === "") {
			console.error("[juneau-views] E-JS-130: row frame has an unknown op, schemaVersion or key: " + JSON.stringify(frame));
			return null;
		}
		if (frame.op === "upsert" && (!frame.row || typeof frame.row !== "object" || String(frame.row[idField]) !== String(frame.key))) {
			console.error("[juneau-views] E-JS-131: row frame key '" + frame.key + "' does not match row." + idField);
			return null;
		}
		return { op: frame.op, key: String(frame.key), row: frame.row };
	}

	/** The `rows` role: validates one frame and queues it for the next batch.  A table with no rowIdField ignores frames. */
	function rowsRole(table, ctx, payload) {
		if (payload == null) {
			return;
		}
		const idField = ctx.selectionState?.rowIdField;
		if (!idField) {
			return;
		}
		const f = checkRowFrame(payload, idField);
		if (!f) {
			return;
		}
		const st = rowFrameState(ctx);
		st.queue.delete(f.key);   // last wins, and a re-sent key moves to the back
		st.queue.set(f.key, f);
		if (st.timer == null) {
			st.timer = setTimeout(function () { st.timer = null; flushRowFrames(table, ctx); }, ROW_FRAME_WINDOW_MS);
		}
	}

	/** The DataTables row index of the drawn row with `key`, or -1. */
	function onScreenIndex(ctx, key) {
		const idField = ctx.selectionState.rowIdField;
		let found = -1;
		ctx.dataTable.rows({ page: "current" }).every(function (idx) {
			const d = this.data();
			if (d && String(d[idField]) === key) {
				found = idx;
			}
		});
		return found;
	}

	/** Marks a patched row for ROW_HIGHLIGHT_MS; a row already marked has its timer restarted instead. */
	function highlightRow(tr) {
		tr.classList.add(ROW_LIVE_CLASS);
		clearTimeout(tr._juneauLiveTimer);
		tr._juneauLiveTimer = setTimeout(function () { tr.classList.remove(ROW_LIVE_CLASS); tr._juneauLiveTimer = null; }, ROW_HIGHLIGHT_MS);
	}

	/** Strikes a removed row in place: disables its actions, labels it for screen readers, drops it from the selection. */
	function ghostRow(table, ctx, tr, key) {
		tr.classList.add(ROW_GHOST_CLASS);
		tr.querySelectorAll("button, input, a[data-juneau-action]").forEach(function (c) {
			c.setAttribute("disabled", "");
			c.setAttribute("aria-disabled", "true");
		});
		if (!tr.querySelector("." + ROW_GHOST_LABEL_CLASS)) {
			const s = document.createElement("span");
			s.className = "juneau-sr-only " + ROW_GHOST_LABEL_CLASS;
			s.textContent = t("juneau.views.rowRemoved", "removed");
			(tr.cells?.[0] || tr).appendChild(s);
		}
		dropSelectedKey(table, ctx, key);
	}

	/**
	 * Takes one row id out of the selection and leaves every other selected row (on this page or another) as it was:
	 * a removed row is gone, the rest of the selection is untouched.
	 */
	function dropSelectedKey(table, ctx, key) {
		const st = ctx.selectionState;
		if (!st?.selected.has(key)) {
			return;
		}
		st.selected.delete(key);
		if (st.snapshots) {
			delete st.snapshots[key];
		}
		ownRowsWithId(table).forEach(function (tr) {
			if (tr.getAttribute(ROW_ID_ATTR) !== key) {
				return;
			}
			const cb = tr.querySelector(".juneau-view-select-checkbox");
			if (cb) {
				cb.checked = false;
			}
		});
		refreshSelectAllHeaderState(table, ctx);
		if (ctx.bulkToolbar) {
			ctx.bulkToolbar.refresh(st.selected.size);
		}
		emitSelection(table, ctx);
	}

	function unGhostRow(tr) {
		tr.classList.remove(ROW_GHOST_CLASS);
		tr.querySelectorAll("[aria-disabled]").forEach(function (c) { c.removeAttribute("disabled"); c.removeAttribute("aria-disabled"); });
		tr.querySelector("." + ROW_GHOST_LABEL_CLASS)?.remove();
	}

	/** Whether `idx`'s row is being edited inline or has a write in flight: such a row is never patched under the user. */
	function rowBusy(dt, idx) {
		const tr = dt.row(idx).node();
		if (!tr) {
			return false;
		}
		if (tr.hasAttribute("data-juneau-inflight")) { // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
			return true;
		}
		return Array.from(tr.cells || []).some(function (c) { return !!c._juneauEditing; });
	}

	/** Applies every queued (and deferred) frame once. */
	function flushRowFrames(table, ctx) {
		const st = rowFrameState(ctx);
		const dt = ctx.dataTable;
		if (!dt) {
			return;
		}
		st.deferred.forEach(function (f, k) { if (!st.queue.has(k)) st.queue.set(k, f); });
		st.deferred.clear();
		const ops = Array.from(st.queue.values());
		st.queue.clear();
		if (ctx.rowCache) {
			// A cached table answers from its local copy: apply the ops there and redraw, so the page, sort and filters
			// stay consistent without per-row patching.
			ops.forEach(function (f) {
				if (f.op === "remove") dropSelectedKey(table, ctx, f.key);
				else if (f.row && ctx.selectionState?.selected.has(f.key)) captureRowSnapshot(ctx.selectionState, f.key, f.row);
			});
			ctx.rowCache.applyOps(ops.map(function (f) { return { remove: f.op === "remove", key: f.key, row: f.row }; }), true);
			dt.draw(false);
			announce(table, ANNOUNCE.rowsUpdated(ops.length));
			return;
		}
		let updated = 0, removed = 0, patched = false;
		ops.forEach(function (f) {
			const idx = onScreenIndex(ctx, f.key);
			if (idx < 0) {
				// A selected row that is not on screen keeps its place in the selection, with its latest data for a copy.
				if (f.op === "remove") {
					dropSelectedKey(table, ctx, f.key);
				} else if (f.row && ctx.selectionState?.selected.has(f.key)) {
					captureRowSnapshot(ctx.selectionState, f.key, f.row);
				}
				notePending(table, ctx, f);
				return;
			}
			if (st.pending.delete(f.key)) {
				pendingBanner(table, ctx);
			}
			if (rowBusy(dt, idx)) {
				st.deferred.set(f.key, f);
				return;
			}
			const row = dt.row(idx);
			const tr = row.node();
			if (f.op === "remove") {
				if (tr) {
					ghostRow(table, ctx, tr, f.key);
				}
				removed++;
				return;
			}
			if (tr?.classList.contains(ROW_GHOST_CLASS)) {
				unGhostRow(tr);
			}
			if (ctx.selectionState?.selected.has(f.key)) {
				captureRowSnapshot(ctx.selectionState, f.key, f.row);
			}
			row.data({ ...row.data(), ...f.row });
			row.invalidate();
			patched = true;
			updated++;
			if (tr) {
				highlightRow(tr);
			}
		});
		// invalidate() rewrites the drawn cells.  Only a client-side table needs the redraw (a patch can change a row's
		// sort or filter position); a server-side draw would refetch, which a patch must never do.
		if (patched) {
			groupBump(ctx);
		}
		if (patched && ctx.clientFiltered !== false) {
			dt.draw(false);
		}
		if (patched || removed) {
			gridRefresh(table, ctx);
			footAfterPatch(table, ctx);
			groupAfterPatch(table, ctx);
		}
		if (updated) {
			announce(table, ANNOUNCE.rowsUpdated(updated));
		}
		if (removed) {
			announce(table, ANNOUNCE.rowsRemoved(removed));
		}
	}

	/** Re-runs the flush soon, e.g. when an inline edit closes and a deferred frame can land. */
	function scheduleRowFlush(table, ctx) {
		const st = ctx?._rowFeed;
		if (st?.deferred.size) {
			setTimeout(function () { flushRowFrames(table, ctx); }, 0);
		}
	}

	/** Shows, updates or removes the "N rows changed, Show" banner above the table. */
	function pendingBanner(table, ctx) {
		const st = rowFrameState(ctx);
		let b = table.__juneauPendingBanner;
		if (st.pending.size === 0) {
			b?.remove();
			table.__juneauPendingBanner = null;
			return;
		}
		if (!b) {
			b = document.createElement("div");
			b.className = "juneau-live-pending";
			b.setAttribute("role", "status");
			const host = table.closest?.(".dt-container, .dataTables_wrapper") || table;
			host.parentNode.insertBefore(b, host);
			table.__juneauPendingBanner = b;
		}
		while (b.firstChild) {
			b.firstChild.remove();
		}
		const n = st.pending.size;
		b.appendChild(document.createTextNode((isInlineRows(ctx.dataTable)
			? tn("juneau.views.live.newRows", n, {one: "{count} new row", other: "{count} new rows"})
			: tn("juneau.views.live.rowsChanged", n, {one: "{count} row changed,", other: "{count} rows changed,"})) + " "));
		const show = document.createElement("button");
		show.type = "button";
		show.className = "juneau-live-show";
		show.textContent = t("juneau.views.live.show", "Show");
		show.addEventListener("click", function () { showPending(table, ctx); });
		b.appendChild(show);
	}

	/** Holds an off-screen frame: an upsert joins the pending set, a remove cancels a pending key (else it is ignored). */
	function notePending(table, ctx, f) {
		const st = rowFrameState(ctx);
		if (f.op === "remove") {
			if (!st.pending.delete(f.key)) {
				return;
			}
		} else {
			const held = st.pending.get(f.key);
			st.pending.set(f.key, { op: "upsert", row: { ...held?.row, ...f.row }, at: Date.now() });
		}
		pendingBanner(table, ctx);
	}

	/** The index of `key` anywhere in the table's data (not only the drawn page), or -1. */
	function dataIndexOf(ctx, key) {
		const idField = ctx.selectionState.rowIdField;
		let found = -1;
		ctx.dataTable.rows().every(function (idx) {
			const d = this.data();
			if (d && String(d[idField]) === key) {
				found = idx;
			}
		});
		return found;
	}

	/** The banner's Show: reloads a server table from page one, or folds the held rows into an inline table. */
	function showPending(table, ctx) {
		const st = rowFrameState(ctx);
		const dt = ctx.dataTable;
		if (isInlineRows(dt)) {
			st.pending.forEach(function (op, key) {
				const idx = dataIndexOf(ctx, key);
				if (idx >= 0) {
					dt.row(idx).data({ ...dt.row(idx).data(), ...op.row }).invalidate();
				} else {
					dt.row.add(op.row);
				}
			});
			st.pending.clear();
			dt.draw();
		} else {
			st.pending.clear();
			reloadTableData(dt, false);
		}
		pendingBanner(table, ctx);
		const target = Array.prototype.find.call(table.querySelectorAll("tbody tr"), function (tr) { return !tr.classList?.contains(GROUP_ROW_CLASS); }) || table.querySelector("caption") || table;
		if (target !== table && !target.hasAttribute("tabindex")) {
			target.setAttribute("tabindex", "-1");
		}
		target.focus?.();
	}

	/** Called as a data fetch starts: frames received before this instant are covered by what the fetch returns. */
	function noteFetchStart(ctx) {
		rowFrameState(ctx).fetchStartedAt = Date.now();
	}

	/** Called when a fetch completes: drops every pending change that arrived before that fetch began. */
	function noteFetchDone(table, ctx) {
		const st = rowFrameState(ctx);
		st.pending.forEach(function (op, key) { if (op.at < st.fetchStartedAt) st.pending.delete(key); });
		pendingBanner(table, ctx);
	}

	/**
	 * A reconnect gap lost frames: forget every held change, catch a cached table up from its change log, then reload the
	 * table in place.  The catch-up is forced, so a gap shorter than the table's poll interval is caught too; a table with
	 * no change log answers at once and reloads from its local copy.
	 */
	function reloadAfterGap(table, ctx) {
		const st = rowFrameState(ctx);
		st.queue.clear();
		st.deferred.clear();
		st.pending.clear();
		pendingBanner(table, ctx);
		const reload = function () {
			if (ctx.dataTable) {
				reloadTableData(ctx.dataTable, true);
			}
		};
		const caught = typeof ctx.rowCache?.sync === "function" ? ctx.rowCache.sync(true) : null;
		if (typeof caught?.then === "function") {
			caught.then(reload, reload);
		} else {
			reload();
		}
	}

	NS.tableBus = {
		SELECTION_ROWS_CAP: SELECTION_ROWS_CAP,
		OPS: TABLE_OPS,
		// pure
		selectionPayload: selectionPayload,
		filterPayload: filterPayload,
		redrawPayload: redrawPayload,
		detailPayload: detailPayload,
		bulkPayload: bulkPayload,
		optionState: optionState,
		implicitTopics: implicitTopics,
		// binding
		cardBus: cardBus,
		findBus: findBus,
		bindTable: bindTable,
		publishState: publishState,
		applyCmd: applyCmd,
		filterRole: filterRole,
		onFilter: onFilter,
		emitFilter: emitFilter,
		emitSelection: emitSelection,
		publishDetail: publishDetail,
		publishBulk: publishBulk,
		cardOps: cardOps,
		cardFilterRole: cardFilterRole,
		// live rows
		rowsRole: rowsRole,
		flushRowFrames: flushRowFrames,
		reloadAfterGap: reloadAfterGap
	};

	/** The cmd:<id> op wire names mapped to the DatatablesCard method that runs each. */
	const DATATABLES_OPS = {};
	TABLE_OPS.forEach(function (op) { DATATABLES_OPS[op] = "op$" + op; });

	/** The datatables card: a view table in a card, with the page-bus filter role and the table cmd ops. */
	class DatatablesCard extends (NS.model?.Card || window.JuneauConsole?.Card || class {}) { // NOSONAR javascript:S2094 - an inert fallback base for when no Card base has loaded
		static lateBase = true;   // the shell puts the Card base under this class if it loaded first
		static roles = { filter: "filter", rows: "rows" };
		static ops = DATATABLES_OPS;
		static implicitTopics(spec) { return implicitTopics(spec); }

		render() {
			this.el.__juneauBus = cardBus(this.spec, this);   // read by initTableFromDef's findBus
			return NS.card.mountDatatables(this.spec, this.el, this);
		}
		refresh() { return NS.card.reload(this.spec.id); }
		destroy() {
			(this._gapUnsubs || []).forEach(function (u) { u(); });
			this._gapUnsubs = null;
			NS.card.teardown(this.spec.id);
			if (this.el) delete this.el.__juneauBus;
		}

		/** Re-draws the card's table. */
		reload() { return NS.card.reload(this.spec.id); }
		/** The ids of the rows currently selected in the card's table. */
		selection() {
			const st = cardTables.get(this.spec.id)?.table?.__juneauCtx?.selectionState;
			return st ? Array.from(st.selected) : [];
		}

		filter(payload) {
			const table = this.el.querySelector("table[data-juneau-view]");
			if (table?.__juneauCtx) filterRole(table, table.__juneauCtx, payload);
		}

		/** The `rows` role: one live row frame, and (once) a reload whenever a bridge feeding the role reports a gap. */
		rows(payload) {
			const table = this.el.querySelector("table[data-juneau-view]");
			if (!table?.__juneauCtx) {
				return;
			}
			this._wireRowGaps();
			rowsRole(table, table.__juneauCtx, payload);
		}
		_wireRowGaps() {
			if (this._gapUnsubs) {
				return;
			}
			this._gapUnsubs = [];
			const topics = (this.spec.subscribes || []).filter(function (sub) { return sub.as === "rows"; }).map(function (sub) { return sub.topic; });
			const contract = window.JuneauConsole?.contract?.() || {};
			(contract.bridges || []).forEach((b) => {
				const feeds = (b.downstream || []).some(function (pat) { return topics.some(function (t) { return NS.bus.util.topicMatches(pat, t); }); });
				if (!feeds) {
					return;
				}
				this._gapUnsubs.push(NS.bus.subscribe("bridge:" + b.id, (fr) => {
					if (fr?.gap !== true) {
						return;
					}
					const table = this.el?.querySelector("table[data-juneau-view]");
					if (table?.__juneauCtx) {
						reloadAfterGap(table, table.__juneauCtx);
					}
				}, { retained: false }));
			});
		}
		_runOp(op, cmd) {
			const table = this.el.querySelector("table[data-juneau-view]");
			if (!table?.__juneauCtx)
				throw busError("E-JS-48", "card '" + this.spec.id + "' (type 'datatables') cannot run op '" + op + "' before its table is mounted");
			return applyCmd(table, table.__juneauCtx, cmd);
		}
	}
	TABLE_OPS.forEach(function (op) {
		DatatablesCard.prototype[DATATABLES_OPS[op]] = function (cmd) { return this._runOp(op, cmd); };
	});
	NS.DatatablesCard = DatatablesCard;

	window.JuneauConsoleCards ||= [];
	window.JuneauConsoleCards.push(["datatables", DatatablesCard]);

	// ==================================================================================================================
	// PUBLIC API + bootstrap
	// ==================================================================================================================

	NS.init = {
		PAGE_SIZE_OPTIONS: PAGE_SIZE_OPTIONS,
		columnIndexOf: columnIndexOf,
		resolveOrder: resolveOrder,
		valuesEqual: valuesEqual,
		evaluateRowClassRules: evaluateRowClassRules,
		formatThousands: formatThousands,
		pagingSummaryText: pagingSummaryText,
		pillState: pillState,
		buildColumnDef: buildColumnDef,
		mergeMeta: mergeMeta,
		buildOptions: buildOptions,
		// Server export seams (the ribbon's buttons reach the runner through ctx.runServerExport).
		buildServerRequest: buildServerRequest,
		translatePillLabels: translatePillLabels,
		installServerExport: installServerExport,
		releaseServerExport: releaseServerExport,
		runServerExport: runServerExport,
		exportColumnKeys: exportColumnKeys,
		// Copy as TSV / Markdown and the client CSV download.
		copyCell: copyCell,
		footScan: footScan,
		footFormat: footFormat,
		footConfig: footConfig,
		footRequestAggregates: footRequestAggregates,
		footBuild: footBuild,
		footPaint: footPaint,
		footPrepare: footPrepare,
		bindFooter: bindFooter,
		groupPrepare: groupPrepare,
		bindGroup: bindGroup,
		groupConfig: groupConfig,
		groupToggle: groupToggle,
		groupSet: groupSet,
		groupSetAll: groupSetAll,
		groupSelect: groupSelect,
		groupPaint: groupPaint,
		groupRequest: groupRequest,
		groupServerIndex: groupServerIndex,
		groupClean: groupClean,
		groupReadState: groupReadState,
		groupApplyState: groupApplyState,
		groupBump: groupBump,
		groupAfterPatch: groupAfterPatch,
		groupRelease: groupRelease,
		groupClear: groupClear,
		footColumns: footColumns,
		copyGuard: copyGuard,
		copyEncode: copyEncode,
		copyLimit: copyLimit,
		copyBuild: copyBuild,
		copyFilename: copyFilename,
		copyButtonText: copyButtonText,
		copyResultText: copyResultText,
		runCopy: runCopy,
		installCopy: installCopy,
		releaseCopy: releaseCopy,
		COPY_LIMIT_ERROR: COPY_LIMIT_ERROR,
		EXPORT_ORIGIN_ERROR: EXPORT_ORIGIN_ERROR,
		initAll: initAll,
		// ?state= directive hook behind NS.urlState.setDirective (the codec module has no live table).
		setUrlStateDirective: setUrlStateDirective,
		urlStateRequestParams: urlStateRequestParams,
		prepareUrlStateDirectives: prepareUrlStateDirectives,
		// Previously private - exposed so a host (HTML-slot `regions.mount`, or any lazy panel) can init one
		// specific view's table on demand.  Always returns a thenable; overlapping calls coalesce on the in-flight
		// promise (data-juneau-init-pending).  Already idempotent (isDataTable guard), so re-entry after the
		// DOMContentLoaded scan has already run is always safe.
		initTable: initTable,
		initTableFromDef: initTableFromDef,
		mountTableSlot: mountTableSlot,
		buildTable: buildTable,
		flushLateConfigRebuilds: flushLateConfigRebuilds,
		liveDtIndex: liveDtIndex,
		assembleFullColumnArray: assembleFullColumnArray,
		restoreHeaderShell: restoreHeaderShell,
		teardownTable: teardownTable,
		// DT1 table-overflow-wrap discipline (DT1 wrap) - exposed for the Node harness.
		ensureTableScroll: ensureTableScroll,
		unwrapTableScroll: unwrapTableScroll,
		// Scroll-region a11y - exposed so the Node harness can drive the overflowing/not-overflowing fork
		// directly (the shim cannot lay out, but it can carry scrollWidth/clientWidth as plain properties).
		scrollRegionFor: scrollRegionFor,
		applyScrollRegionA11y: applyScrollRegionA11y,
		applyStickyHeader: applyStickyHeader,
		isNestedTable: isNestedTable,
		get TABLE_SCROLL_LABEL() { return TABLE_SCROLL_LABEL(); },
		get TABLE_SCROLL_LABEL_ANY() { return TABLE_SCROLL_LABEL_ANY(); },
		beginInitTable: beginInitTable,
		// Card-hosted identity: the minted sidecar key and the card-scoped sidecar lookup built on it.
		viewSidecarKey: viewSidecarKey,
		findSidecarNode: findSidecarNode,
		// Exposed for manual verification.
		buildPagingPill: buildPagingPill,
		buildPageSizeMenu: buildPageSizeMenu,
		initCursorTooltip: initCursorTooltip,
		// Header sort + per-column search glyphs - exposed for the node harness + manual verification.
		wireHeaderSortSearch: wireHeaderSortSearch,
		bindKeyboardGrid: bindKeyboardGrid,
		bindColumnLayoutListeners: bindColumnLayoutListeners,
		initColumnLayout: initColumnLayout,
		teardownColumnLayout: teardownColumnLayout,
		gridRefresh: gridRefresh,
		gridModel: gridModel,
		gridWanted: gridWanted,
		ensureHeaderSortControl: ensureHeaderSortControl,
		renderHeaderSearchIcon: renderHeaderSearchIcon,
		openColumnSearchPopover: openColumnSearchPopover,
		closeColumnSearchPopover: closeColumnSearchPopover,
		cycleColumnOrder: cycleColumnOrder,
		sortKeyLimit: sortKeyLimit,
		viewSortLimit: viewSortLimit,
		refreshSortChain: refreshSortChain,
		announce: announce,
		columnSearchMeta: columnSearchMeta,
		evaluateColumnSearchDraft: evaluateColumnSearchDraft,
		isClientFiltered: isClientFiltered,
		getColumnExpr: getColumnExpr,
		setColumnExpr: setColumnExpr,
		// Shareable URL facet — exposed for the node harness + host Copy link.
		isShareablePrimaryTable: isShareablePrimaryTable,
		announceMessages: ANNOUNCE,
		isCopyLinkVisible: isCopyLinkVisible,
		mountCopyLinkButton: mountCopyLinkButton,
		buildCopyLinkButton: buildCopyLinkButton,
		collectLiveUrlState: collectLiveUrlState,
		applyShareableOpenState: applyShareableOpenState,
		syncShareableUrlState: syncShareableUrlState,
		wireShareableUrlState: wireShareableUrlState,
		buildShareableUrl: buildShareableUrl,
		copyShareableUrl: copyShareableUrl,
		buildToolbarRow: buildToolbarRow,
		// Table polling + visible staleness indicator - exposed for manual verification.
		MIN_POLL_INTERVAL_MS: MIN_POLL_INTERVAL_MS,
		clampPollInterval: clampPollInterval,
		formatStalenessAge: formatStalenessAge,
		hasInFlightRow: hasInFlightRow,
		hasJobRow: hasJobRow,
		hasOpenDetailRow: hasOpenDetailRow,
		hasOpenActionDialog: hasOpenActionDialog,
		isPollSuspended: isPollSuspended,
		defaultOrderFromSort: defaultOrderFromSort,
		applyRestoredOptionsToLiveGrid: applyRestoredOptionsToLiveGrid,
		applyFilterState: applyFilterState,
		openEntryRace: openEntryRace,
		seedOpenState: seedOpenState,
		seedInitialState: seedInitialState,
		readFilterState: readFilterState,
		ribbonAuthoredDefaults: ribbonAuthoredDefaults,
		wireAutoRefresh: wireAutoRefresh,
		buildStalenessIndicator: buildStalenessIndicator,
		initPolling: initPolling,
		// Row-details expander - exposed for manual verification.
		JUNEAU_ROW_DETAIL_CONTRACT_VERSION: JUNEAU_ROW_DETAIL_CONTRACT_VERSION,
		isSafeDetailUrl: isSafeDetailUrl,
		substituteDetailUrl: substituteDetailUrl,
		scalarFieldValue: scalarFieldValue,
		isSafeMarkdownHref: isSafeMarkdownHref,
		isSafeImageSrc: isSafeImageSrc,
		fillMarkdownSlot: fillMarkdownSlot,
		fillSanitizedHtmlSlot: fillSanitizedHtmlSlot,
		fillRenderSlot: fillRenderSlot,
		fillDetailSlots: fillDetailSlots,
		resolveDetailHeaderIcon: resolveDetailHeaderIcon,
		paintActionMessageIntoDetail: paintActionMessageIntoDetail,
		detailTabTargetIndex: detailTabTargetIndex,
		activateDetailTab: activateDetailTab,
		buildRibbonStrip: buildRibbonStrip,
		// Status probe groups - single-select status chips; exposed for the node harness + manual verification.
		probeTargetIndex: probeTargetIndex,
		probeIsDisabled: probeIsDisabled,
		probesInGroup: probesInGroup,
		enhanceProbeGroup: enhanceProbeGroup,
		probeGroupTopicKey: probeGroupTopicKey,
		publishJobEvent: publishJobEvent,
		initProbeGroups: initProbeGroups,
		relocateDetailBarSlot: relocateDetailBarSlot,
		mintDetailBarSlotIdentity: mintDetailBarSlotIdentity,
		teardownDetailBarSlot: teardownDetailBarSlot,
		enhanceChromeInPanel: enhanceChromeInPanel,
		findRowDetailTemplate: findRowDetailTemplate,
		detailCoalesceKey: detailCoalesceKey,
		detailContractOk: detailContractOk,
		shouldDropDetailPayload: shouldDropDetailPayload,
		setActionRefEnabled: setActionRefEnabled,
		hideActionRefs: hideActionRefs,
		actionRuleMatches: actionRuleMatches,
		firstFailingActionRule: firstFailingActionRule,
		applyActionRefRules: applyActionRefRules,
		mintActionDescIdentity: mintActionDescIdentity,
		initDetailsExpander: initDetailsExpander,
		bindModelDrawHooks: bindModelDrawHooks,
		collapseAllDetailRows: collapseAllDetailRows,
		buildDetailsControlColumnDef: buildDetailsControlColumnDef,
		detailsControlCellMarkup: detailsControlCellMarkup,
		// Nested tables inside a row-detail section - exposed for the node harness + manual verification.
		JUNEAU_NESTED_CONTRACT_VERSION: JUNEAU_NESTED_CONTRACT_VERSION,
		MAX_NESTED_DEPTH: MAX_NESTED_DEPTH,
		applyNestedScope: applyNestedScope,
		relatedViewAllHref: relatedViewAllHref,
		relatedCreateAction: relatedCreateAction,
		findNestedSidecar: findNestedSidecar,
		nestedTableDepth: nestedTableDepth,
		prepareNestedTable: prepareNestedTable,
		mintNestedIdentity: mintNestedIdentity,
		adjustNestedColumns: adjustNestedColumns,
		activateNestedTablesInPane: activateNestedTablesInPane,
		initNestedTablesInVisiblePanes: initNestedTablesInVisiblePanes,
		buildDetailTemplate: buildDetailTemplate,
		appendNestedSidecar: appendNestedSidecar,
		detailTabKinds: JUNEAU_DETAIL_TAB_KINDS,
		paintTimeline: paintTimeline,
		initTimelines: initTimelines,
		paintTimelineTab: paintTimelineTab,
		populateTab: populateTab,
		idleStaleDetailTabs: idleStaleDetailTabs,
		reopenDetailRows: reopenDetailRows,
		teardownNestedTables: teardownNestedTables,
		// Table ownership (a nested table lives inside its parent's child row) - exposed for the node harness.
		isInside: isInside,
		owningViewTable: owningViewTable,
		isOwnTableEvent: isOwnTableEvent,
		ownRowsWithId: ownRowsWithId,
		fillCellPopover: fillCellPopover,
		initCellPopover: initCellPopover,
		initInlineEdit: initInlineEdit,
		applyInlineEditGates: applyInlineEditGates,
		closeCellPopover: closeCellPopover,
		appendPopoverTrigger: appendPopoverTrigger,
		// Row actions + fail-closed CSRF submit - exposed for manual verification and the fail-closed canary.
		DEFAULT_CSRF_HEADER: DEFAULT_CSRF_HEADER,
		isSafeMethod: isSafeMethod,
		isBlankToken: isBlankToken,
		substituteRowActionEndpoint: substituteRowActionEndpoint,
		buildActionRequest: buildActionRequest,
		actionRefusalMessage: actionRefusalMessage,
		resolveCsrfToken: resolveCsrfToken,
		resolveCsrfHeaderName: resolveCsrfHeaderName,
		buildRowActionMenu: buildRowActionMenu,
		submitRowAction: submitRowAction,
		initRowActions: initRowActions,
		activatePillAction: activatePillAction,
		findRowActionById: findRowActionById,
		firstFailingRowActionRule: firstFailingRowActionRule,
		rowDataForTr: rowDataForTr,
		applyRowActionPillGates: applyRowActionPillGates,
		// Declarative modal + typed action-result + in-flight lifecycle (declarative-modal path) - exposed for the canary
		// and manual verification.
		ACTION_RESULT_CONTRACT_VERSION: JUNEAU_ACTION_RESULT_CONTRACT_VERSION,
		parseActionResult: parseActionResult,
		normalizeOutcome: normalizeOutcome,
		transportRefusal: transportRefusal,
		actionOutcomeMessage: actionOutcomeMessage,
		isDialogAction: isDialogAction,
		setRowInFlight: setRowInFlight,
		settleActionResponse: settleActionResponse,
		mergeRowFromResult: mergeRowFromResult,
		renderActionOutcome: renderActionOutcome,
		openActionDialog: openActionDialog,
		buildDialogOverlay: buildDialogOverlay,
		// Dialog-hosted bar slot (the THIRD named host) - exposed for manual verification and the node harness.
		buildDialogBarSlotRegion: buildDialogBarSlotRegion,
		insertDialogBarSlot: insertDialogBarSlot,
		appendDialogForm: appendDialogForm,
		collectDialogFormFields: collectDialogFormFields,
		isTypedFormInputType: isTypedFormInputType,
		showActionDialog: showActionDialog,
		submitActionDialog: submitActionDialog,
		closeActionDialog: closeActionDialog,
		closeRowActionMenus: closeRowActionMenus,
		// Complex forms + nested popups / shared layer stack (shared-layer-stack feature) - exposed for the canary and harnesses.
		JUNEAU_DIALOG_FORM_CONTRACT_VERSION: JUNEAU_DIALOG_FORM_CONTRACT_VERSION,
		MAX_DIALOG_DEPTH: MAX_DIALOG_DEPTH,
		MAX_PAGE_DIALOG_DEPTH: MAX_PAGE_DIALOG_DEPTH,
		paintFormControl: paintFormControl,
		isCheckedToken: isCheckedToken,
		validateDialogForm: validateDialogForm,
		openFormActionDialog: openFormActionDialog,
		dialogActionIsOpenable: dialogActionIsOpenable,
		// Row-less (ribbon-hosted) dialog seam - openRibbonDialog is what juneau-ribbon.js's `dialog` branch calls.
		actionDisplayName: actionDisplayName,
		findRibbonDialogAction: findRibbonDialogAction,
		ribbonDialogActionIsOpenable: ribbonDialogActionIsOpenable,
		openRibbonDialog: openRibbonDialog,
		ribbonBannerHost: ribbonBannerHost,
		renderRibbonActionRefusal: renderRibbonActionRefusal,
		renderRibbonActionOutcome: renderRibbonActionOutcome,
		renderActionRefusalFor: renderActionRefusalFor,
		renderActionOutcomeFor: renderActionOutcomeFor,
		renderDialogActionRefusal: renderDialogActionRefusal,
		renderDialogDepthRefusal: renderDialogDepthRefusal,
		// In-dialog result receipt + dialog-scoped child-action catalog - exposed for the harnesses.
		MAX_DRAFT_QUERY_BYTES: MAX_DRAFT_QUERY_BYTES,
		isModalFieldKind: isModalFieldKind,
		buildModalFieldValueNode: buildModalFieldValueNode,
		buildModalFieldList: buildModalFieldList,
		beginDialogResultHold: beginDialogResultHold,
		settleDialogResultHold: settleDialogResultHold,
		settleBodyReadFailure: settleBodyReadFailure,
		appendDialogCloseOnlyRow: appendDialogCloseOnlyRow,
		paintDialogReceipt: paintDialogReceipt,
		fetchResultForm: fetchResultForm,
		renderResultFormIgnored: renderResultFormIgnored,
		childActionById: childActionById,
		rowActionIdExists: rowActionIdExists,
		withDraftQuery: withDraftQuery,
		openChildActionDialog: openChildActionDialog,
		pushLayer: pushLayer,
		popLayer: popLayer,
		topLayer: topLayer,
		dialogLayerCount: dialogLayerCount,
		dialogDepthExceeded: dialogDepthExceeded,
		renderHeldResultNotice: renderHeldResultNotice,
		renderDialogDraftRefusal: renderDialogDraftRefusal,
		// Async jobs + SSE streaming (async-SSE-job feature) - exposed for the canary and manual verification.  The job-running
		// affordance (setRowJobRunning) is DISTINCT from the synchronous in-flight marker: it never freezes polling.
		parseJobStarted: parseJobStarted,
		buildJobCancelRequest: buildJobCancelRequest,
		setRowJobRunning: setRowJobRunning,
		renderJobProgress: renderJobProgress,
		clearJobProgress: clearJobProgress,
		startJobStream: startJobStream,
		finishJobFromResult: finishJobFromResult,
		cancelJob: cancelJob,
		cancelRowJob: cancelRowJob,
		rowJobEntryFor: function (table, rowId) { return ROW_JOBS.get(rowJobKey(table, rowId)) || null; },
		// Row jobs (JuneauViews.jobs) - exposed for the harness.
		jobHistoryUrl: jobHistoryUrl,
		jobHostFor: jobHostFor,
		hasOpenRunningJobPanel: hasOpenRunningJobPanel,
		rowOfElement: rowOfElement,
		substituteJobUrl: substituteJobUrl,
		jobStateOf: jobStateOf,
		// Row selection + bulk mutation (row-selection/bulk-mutation feature) - two independent opt-ins - exposed for the canary and manual
		// verification.  BULK_CONTRACT_VERSION is exposed above (NS.BULK_CONTRACT_VERSION) alongside the other two
		// independently-versioned contracts.
		SELECT_ATTR: SELECT_ATTR,
		ROW_ID_ATTR: ROW_ID_ATTR,
		ROW_ID_FIELD_ATTR: ROW_ID_FIELD_ATTR,
		SELECT_ALL_ATTR: SELECT_ALL_ATTR,
		BULK_ATTR: BULK_ATTR,
		BULK_SIDECAR_ID_PREFIX: BULK_SIDECAR_ID_PREFIX,
		rowIdOf: rowIdOf,
		pruneSelection: pruneSelection,
		hasSelection: hasSelection,
		hasBulk: hasBulk,
		stampRowId: stampRowId,
		selectionCellMarkup: selectionCellMarkup,
		captureRowSnapshot: captureRowSnapshot,
		refreshSelectAllHeaderState: refreshSelectAllHeaderState,
		readSelectableWhen: readSelectableWhen,
		buildSelectionColumnDef: buildSelectionColumnDef,
		initSelection: initSelection,
		bindSelectionPrune: bindSelectionPrune,
		ensureSelectAllCheckbox: ensureSelectAllCheckbox,
		readBulkDef: readBulkDef,
		buildBulkToolbar: buildBulkToolbar,
		confirmBulkAction: confirmBulkAction,
		buildFallbackConfirmModal: buildFallbackConfirmModal,
		wireToolbarRightClusterBulk: wireToolbarRightClusterBulk,
		runBulkAction: runBulkAction,
		submitRowActionForId: submitRowActionForId,
		buildBulkSummaryMessage: buildBulkSummaryMessage,
		showBulkSummaryToast: showBulkSummaryToast,
		renderInlineError: renderInlineError,
		renderAsyncStatus: renderAsyncStatus,
		normalizeShortcutKey: normalizeShortcutKey,
		shortcutKeyOfEvent: shortcutKeyOfEvent
	};

	// ==================================================================================================================
	// SANCTIONED HOOKS - thin wrappers over the internals above.  Every namespace here is frozen; nothing outside one
	// of these namespaces (or NS.init, which is deprecated) is public API.
	// ==================================================================================================================

	/** Substitutes each {@code %s} in {@code msg} with the next argument. */
	function fmt(msg, ...args) {
		let i = 0;
		return String(msg).replaceAll("%s", () => String(args[i++]));
	}

	/** The nearest body `<tr>` enclosing `el` (a `tbody tr`, not a header row), or null. */
	function closestBodyRow(el) {
		let tr = el.closest("tr");
		while (tr && tr.parentNode?.tagName !== "TBODY")
			tr = typeof tr.parentNode?.closest === "function" ? tr.parentNode.closest("tr") : null;
		return tr;
	}

	/**
	 * The row `el` belongs to: `{tr, panel}`.  An element inside an expanded detail panel belongs to the panel's
	 * PARENT row (`panel._juneauParentTr`), not to the child row DataTables wraps the panel in; an element inside a
	 * nested view table's own row, within that panel, still belongs to the nested row.  `panel` is set only when the
	 * parent row was taken from it.  The one resolver for hookContextOf and `JuneauViews.jobs`.
	 */
	function rowOfElement(el) {
		if (typeof el?.closest !== "function") return { tr: null, panel: null };
		const cand = closestBodyRow(el);
		const panel = el.closest(".juneau-view-detail-panel");
		if (panel?._juneauParentTr && (! cand || isInside(cand, panel))) return { tr: panel._juneauParentTr, panel: panel };
		return { tr: cand, panel: null };
	}

	/**
	 * Resolves the row context (table, tr, row, viewDef) for any element inside a view table row or its row-detail
	 * panel.  Walks up via owningViewTable first; when that misses (the element lives inside a portalled row-detail
	 * panel), falls back to the panel's _juneauParentTr back-reference.
	 */
	function hookContextOf(el) {
		if (!el) return null;
		let table = owningViewTable(el);
		let tr = null;
		if (table) {
			tr = rowOfElement(el).tr;
			table = tr ? owningViewTable(tr) : null;
		} else {
			const panel = typeof el.closest === "function" ? el.closest("[data-juneau-row-detail]") : null;
			tr = panel?._juneauParentTr || null;
			table = tr ? owningViewTable(tr) : null;
		}
		if (!table || !tr) return null;
		const ctx = table.__juneauCtx;
		if (!ctx) return null;
		return { table: table, tr: tr, row: rowDataForTr(ctx, tr) || {}, viewDef: ctx.viewDef || {} };
	}

	/** The live-table members the model Table delegates to (its own commands run through the table bus). */
	function tableImpl(el, ctx) {
		const cmd = function (c) { return applyCmd(el, ctx, { schemaVersion: 1, ...c }); };
		return {
			element: el,
			dataTable: ctx.dataTable,
			viewDef: ctx.viewDef,
			contextOf: function (tr) { return { table: el, tr: tr, row: rowDataForTr(ctx, tr) || {}, viewDef: ctx.viewDef }; },
			reload: function (opts) { if (ctx.dataTable) ctx.dataTable.ajax.reload(null, opts?.resetPaging === true); },
			selection: function () { return Array.from(ctx.selectionState?.selected || []); },
			select: function (ids) { return cmd({ op: "select", ids: ids }); },
			clearSelection: function () { return cmd({ op: "clear-selection" }); },
			setFilter: function (patch) { return cmd({ op: "set-filter", ...patch }); },
			pausePolling: function () { return cmd({ op: "pause-polling" }); },
			resumePolling: function () { return cmd({ op: "resume-polling" }); },
			collapseAll: function () { return collapseAllDetailRows(el, ctx); },
			rowCount: function () { return ctx.dataTable?.rows ? ctx.dataTable.rows().count() : 0; },
			toggleRow: function (tr) {
				const control = tr?.querySelector ? tr.querySelector("td.juneau-view-detail-control") : null;
				if (control && ctx.dataTable) toggleDetailRow(el, ctx, ctx.viewDef, findRowDetailTemplate(el), ctx.dataTable, { target: control });
			}
		};
	}

	/** The model Table for a mounted view table, or null when the object model is not loaded. */
	function modelTable(el) {
		const ctx = el?.__juneauCtx;
		const T = NS.model?.Table;
		return ctx && T && typeof T.fromContext === "function" ? T.fromContext(el, tableImpl(el, ctx)) : null;
	}

	/** The table-handle shape returned by {@code tables.ready} / {@code tables.handle}: the model Table when loaded. */
	function hookTableHandleFor(el) {
		const mt = modelTable(el);
		if (mt) return mt;
		const ctx = el.__juneauCtx;
		return {
			element: el,
			dataTable: ctx.dataTable,
			viewDef: ctx.viewDef,
			contextOf: function (tr) { return { table: el, tr: tr, row: rowDataForTr(ctx, tr) || {}, viewDef: ctx.viewDef }; }
		};
	}

	/** Re-opens, by row id, the detail panels that were open before a redraw; a row that is gone stays closed. */
	function reopenDetailRows(table, ctx, _mt, rows) {
		const list = ctx._reopenList || [];
		ctx._reopenList = [];
		const tpl = list.length ? findRowDetailTemplate(table) : null;
		const dt = ctx.dataTable;
		if (!tpl || !dt) return;
		for (const o of list) {
			const n = rows.find(function (r) { return r.key === String(o.rowId); });
			if (!n) continue;
			const row = dt.row(n.el);
			if (!row?.length) continue;
			if (row.child.isShown()) { abortDetailTabs(n.el._juneauDetailPanel); row.child.hide(); }
			expandDetailRow(table, ctx, ctx.viewDef, tpl, dt, n.el, row, o.activeTabId);
		}
	}


	// ==================================================================================================================
	// FOOTER TOTALS  (a column's `aggregate` adds a total to a `<tfoot>`: a client table computes it over the rows it
	// holds, a server table asks for it with the data request and shows what the response carries)
	// ==================================================================================================================

	/** Above this many matching rows a client total is computed on the next tick, so the draw itself stays quick. */
	const FOOT_DEFER_ROWS = 20000;
	const FOOT_ROW_CLASS = "juneau-view-foot-row";
	const FOOT_DASH = "–";
	const FOOT_FNS = new Set(["sum", "avg", "min", "max", "count"]);

	/** The columns of `viewDef` that carry a footer total, as `{key, fn, type, format}`. */
	function footColumns(viewDef) {
		const out = [];
		(viewDef?.columns || []).forEach(function (c) {
			const key = c?.data ?? c?.key;
			if (typeof key === "string" && FOOT_FNS.has(c.aggregate)) {
				out.push({ key: key, fn: c.aggregate, type: c.searchType ?? null, format: c.aggregateFormat ?? null });
			}
		});
		return out;
	}

	/** The footer config a catalog declares, or null: `{label, scope, maxRows, cols}`. */
	function footConfig(viewDef) {
		const cols = footColumns(viewDef);
		if (cols.length === 0) {
			return null;
		}
		const f = viewDef.footer || {};
		return { label: f.label || t("juneau.views.footer.total", "Total"), scope: f.scope || "filtered", maxRows: f.maxRows || 100000, cols: cols };
	}

	/** A compensated (Neumaier) sum, so adding many decimals does not drift. */
	function footCompensatedSum(nums) {
		let sum = 0;
		let comp = 0;
		for (const x of nums) {
			const t = sum + x;
			if (Math.abs(sum) >= Math.abs(x)) {
				comp += (sum - t) + x;
			} else {
				comp += (x - t) + sum;
			}
			sum = t;
		}
		return sum + comp;
	}

	/**
	 * One total over `cells`: `{value, kind, skipped}`.  `kind` is "number", "time" (epoch millis) or "text"; `value` is
	 * null when no cell counted.  Null and blank cells never count; a cell that cannot be read as the column's type is
	 * skipped and counted.  `type` is the column's search type; reading is the filter's own (NS.search.values).
	 */
	function footScan(fn, type, cells) { // NOSONAR javascript:S3776 - one scan over the total kinds
		const V = NS.search?.values;
		const isBlank = V?.isBlankCell ?? function (c) { return c == null || String(c).trim() === ""; };
		const present = cells.filter(function (c) { return !isBlank(c); });
		if (fn === "count") {
			return { value: present.length, kind: "number", skipped: 0 };
		}
		let kind = "number";
		let reader = V?.decimalVal ?? Number.parseFloat;
		if (type === "timestamp") { kind = "time"; reader = V?.millisVal ?? Date.parse; }
		else if (type === "version") { kind = "text"; reader = String; }
		const read = present.map(function (c) { return { cell: c, n: reader(c) }; });
		const ok = read.filter(function (r) { return r.n != null && !Number.isNaN(r.n); });
		const skipped = read.length - ok.length;
		if (ok.length === 0) {
			return { value: null, kind: kind, skipped: skipped };
		}
		if (fn === "sum" || fn === "avg") {
			const total = footCompensatedSum(ok.map(function (r) { return r.n; }));
			return { value: fn === "sum" ? total : total / ok.length, kind: "number", skipped: skipped };
		}
		const cmp = kind === "text" ? function (a, b) { return V?.cmpVersion ? V.cmpVersion(a.n, b.n) : 0; } : function (a, b) { return a.n - b.n; };
		let best = ok[0];
		for (const r of ok) {
			const c = cmp(r, best);
			if (c != null && (fn === "min" ? c < 0 : c > 0)) {
				best = r;
			}
		}
		return { value: kind === "text" ? String(best.n) : best.n, kind: kind, skipped: skipped };
	}

	/** A total as display text in the reader's own locale; null when the total has no value.  `format` is the column's `aggregateFormat`. */
	function footFormat(res, format) {
		if (res?.value == null) {
			return null;
		}
		const fmt = format || ""; // NOSONAR javascript:S7760 - callers pass null for an unset format, which a default parameter would not replace
		if (res.kind === "text") {
			return String(res.value);
		}
		if (res.kind === "time") {
			const when = new Date(res.value);
			if (fmt === "date") {
				return when.toLocaleDateString();
			}
			return when.toLocaleString();
		}
		if (fmt === "integer") {
			return Number(res.value).toLocaleString(undefined, { maximumFractionDigits: 0 });
		}
		if (fmt === "percent") {
			return Number(res.value).toLocaleString(undefined, { style: "percent", maximumFractionDigits: 2 });
		}
		if (fmt.startsWith("currency:")) {
			try {
				return Number(res.value).toLocaleString(undefined, { style: "currency", currency: fmt.substring(9) });
			} catch (e) { /* an unknown currency code falls back to the plain number */ } // NOSONAR javascript:S2486 -- falls back to the plain number format below
		}
		return Number(res.value).toLocaleString(undefined, { maximumFractionDigits: 6 });
	}

	/**
	 * The server's total for a column: the entry for its own function when the response carries every function for the
	 * column (`functions`), else the single total the column's key holds.
	 */
	function footServerValue(col, aggregates, functions) {
		const own = functions?.[col.key];
		if (own && Object.hasOwn(own, col.fn)) {
			return own[col.fn];
		}
		return aggregates?.[col.key];
	}

	/** A server total as a result: the number, an ISO time for a timestamp column, else the text. */
	function footFromServer(col, v) {
		if (v == null) {
			return { value: null, kind: "number" };
		}
		if (typeof v === "number") {
			return { value: v, kind: "number" };
		}
		if (col.type === "timestamp") {
			const t = Date.parse(String(v));
			if (!Number.isNaN(t)) {
				return { value: t, kind: "time" };
			}
		}
		return { value: String(v), kind: "text" };
	}

	/** The rows a scope covers: the current page, or every row the filter keeps; rows the live feed removed are left out. */
	function footRows(ctx, scope) {
		const dt = ctx.dataTable;
		if (!dt || typeof dt.rows !== "function") {
			return [];
		}
		const sel = scope === "page" ? { page: "current" } : { search: "applied" };
		const rows = dt.rows(sel).data().toArray();
		const field = ctx.selectionState?.rowIdField;
		const ghosts = field ? copyGhostIds(ctx) : null;
		return ghosts?.size ? rows.filter(function (r) { return !ghosts.has(String(r?.[field])); }) : rows;
	}

	/** Every column's total over `rows`, by key. */
	function footTotals(cols, rows) {
		const out = Object.create(null);
		cols.forEach(function (c) {
			const getter = rawCellGetter(c.key);
			out[c.key] = footScan(c.fn, c.type, rows.map(function (r) { return copyRead(getter, r, c.key); }));
		});
		return out;
	}

	/** Removes a leftover generated footer; a rebuild builds a fresh one. */
	function restoreFooterShell(table) {
		ownNodes(table, table, "tfoot.juneau-view-foot").forEach(removeEl);
	}

	/** The row label for a scope: the footer label, plus which rows it covers when the footer shows both. */
	function footRowLabel(f, scope) {
		if (f.cfg.scope !== "both") {
			return f.cfg.label;
		}
		return f.cfg.label + " " + (scope === "page" ? ANNOUNCE.footLabelPage : ANNOUNCE.footLabelAll);
	}

	/** The title shown for a column key. */
	function footColumnTitle(ctx, key) {
		const c = (ctx.effectiveColumns || []).find(function (e) { return e?.data === key; });
		return c?.title != null && String(c.title).trim() !== "" ? String(c.title) : key;
	}

	/** (Re)builds the footer's rows and cells for the visible columns, then paints them. */
	function footBuild(table, ctx) {
		const f = ctx._foot;
		const dt = ctx.dataTable;
		restoreFooterShell(table);
		const byKey = new Map(f.cfg.cols.map(function (c) { return [c.key, c]; }));
		const visible = [];
		(ctx.optsColumns || []).forEach(function (c, i) {
			if (dt.column(i).visible()) {
				visible.push(typeof c?.data === "string" ? c.data : null);
			}
		});
		const labelAt = visible.findIndex(function (k) { return k != null && !byKey.has(k); });
		const tfoot = document.createElement("tfoot");
		tfoot.className = "juneau-view-foot";
		(f.cfg.scope === "both" ? ["page", "filtered"] : [f.cfg.scope]).forEach(function (scope) {
			const tr = document.createElement("tr");
			tr.className = FOOT_ROW_CLASS;
			tr.setAttribute("data-scope", scope); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
			const label = footRowLabel(f, scope);
			visible.forEach(function (key, i) {
				const col = key == null ? null : byKey.get(key);
				const cell = document.createElement(i === labelAt ? "th" : "td");
				if (i === labelAt) {
					cell.setAttribute("scope", "row");
					cell.textContent = label;
				} else if (col) {
					cell.setAttribute("data-juneau-agg", col.key); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
					const name = document.createElement("span");
					name.className = "juneau-sr-only";
					name.textContent = ANNOUNCE.footCellName(label, footColumnTitle(ctx, col.key)) + " ";
					const value = document.createElement("span");
					value.className = "juneau-view-foot-value";
					cell.appendChild(name);
					cell.appendChild(value);
				}
				tr.appendChild(cell);
			});
			tfoot.appendChild(tr);
		});
		table.appendChild(tfoot);
		f.tfoot = tfoot;
		footPaint(table, ctx);
	}

	/** Writes every total cell from the stored results: the value, a dash and "no values" when there is none, an approximate or stale mark. */
	function footPaint(_table, ctx) {
		const f = ctx._foot;
		const tfoot = f?.tfoot;
		if (!tfoot) {
			return;
		}
		if (f.pending) {
			tfoot.setAttribute("aria-busy", "true");
		} else {
			tfoot.removeAttribute("aria-busy");
		}
		const byKey = new Map(f.cfg.cols.map(function (c) { return [c.key, c]; }));
		Array.prototype.forEach.call(tfoot.querySelectorAll("tr." + FOOT_ROW_CLASS), function (tr) {
			const scope = tr.getAttribute("data-scope"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
			const results = f.values[scope] || {};
			const marked = scope === "filtered";
			Array.prototype.forEach.call(tr.querySelectorAll("td[data-juneau-agg]"), function (td) {
				const col = byKey.get(td.getAttribute("data-juneau-agg")); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
				const value = td.querySelector(".juneau-view-foot-value");
				if (!col || !value) {
					return;
				}
				while (value.firstChild) {
					value.firstChild.remove();
				}
				const text = footFormat(results[col.key], col.format);
				const approx = marked && f.approx && text != null;
				const stale = marked && f.stale;
				value.appendChild(document.createTextNode((approx ? "≈ " : "") + (text ?? FOOT_DASH)));
				const notes = [];
				if (text == null) {
					notes.push(ANNOUNCE.footNoValues);
				}
				if (approx) {
					notes.push(ANNOUNCE.footApprox);
				}
				if (stale) {
					notes.push(ANNOUNCE.footStale);
				}
				if (notes.length) {
					const note = document.createElement("span");
					note.className = "juneau-sr-only";
					note.textContent = " " + notes.join(", ");
					value.appendChild(note);
				}
				td.className = (approx ? "juneau-view-foot-cell--approx " : "") + (stale ? "juneau-view-foot-cell--stale" : "");
				if (!td.className.trim()) {
					td.removeAttribute("class");
				}
			});
		});
	}

	/** The filter the user has in place, as text: it changes when a total over the filtered rows has to be recomputed. */
	function footSignature(ctx) {
		const dt = ctx.dataTable;
		try {
			return JSON.stringify([dt.search(), dt.columns().search().toArray(), ctx._colExprs || null, ctx.activeState || null]);
		} catch (e) { return ""; } // NOSONAR javascript:S2486 -- an unreadable signature just means "changed"
	}

	/** Computes the client-side totals now (page and, for a client table, filtered), paints, and announces a user filter change. */
	function footRun(table, ctx, filterChanged) {
		const f = ctx._foot;
		if (!f || ctx._foot !== f || !ctx.dataTable) {
			return;
		}
		const scopes = f.cfg.scope === "both" ? ["page", "filtered"] : [f.cfg.scope];
		scopes.forEach(function (scope) {
			if (scope === "filtered" && ctx.clientFiltered === false) {
				return;
			}
			f.values[scope] = footTotals(f.cfg.cols, footRows(ctx, scope));
		});
		if (ctx.clientFiltered !== false) { f.stale = false; f.approx = false; }
		f.pending = f.pending && ctx.clientFiltered === false;
		footPaint(table, ctx);
		if (filterChanged) {
			announce(table, ANNOUNCE.footUpdated);
		}
	}

	/** After a draw: recompute, deferring a very large client set to the next tick. */
	function footOnDraw(table, ctx) {
		const f = ctx._foot;
		if (!f) {
			return;
		}
		const sig = footSignature(ctx);
		const filterChanged = f.drawSig != null && f.drawSig !== sig;
		f.drawSig = sig;
		const big = ctx.clientFiltered !== false && f.cfg.scope !== "page" && ctx.dataTable.rows({ search: "applied" }).count() > FOOT_DEFER_ROWS;
		if (!big) { footRun(table, ctx, filterChanged); return; }
		const token = ++f.token;
		f.pending = true;
		footPaint(table, ctx);
		setTimeout(function () {
			if (f.token === token) {
				footRun(table, ctx, filterChanged);
			}
		}, 0);
	}

	/** After a live-row patch: a client table redraws (and so recomputes); a server table recomputes its page and marks its filtered total stale. */
	function footAfterPatch(table, ctx) {
		const f = ctx._foot;
		if (!f || ctx.clientFiltered !== false) {
			return;
		}
		f.stale = true;
		footRun(table, ctx, false);
	}

	/** Flags the next server request to carry totals again (a poll, a refresh or a Show). */
	function footForceNext(d) {
		try {
			const f = d?.table?.()?.node?.()?.__juneauFoot;
			if (f) {
				f.force = true;
			}
		} catch (e) { /* not a DataTables API object: nothing to flag */ } // NOSONAR javascript:S2486 -- best-effort flag
	}

	/**
	 * The totals a server data request asks for, or null when the last totals still stand: a request carries them on the
	 * first draw, on a reload, and when the filter in `d` (search, column searches, request params) changed; a sort or
	 * page draw keeps the totals it has.
	 */
	function footRequestAggregates(f, d, params) {
		if (!f || f.cfg.scope === "page") {
			return null;
		}
		const sig = JSON.stringify([d?.search?.value ?? "", (d?.columns || []).map(function (c) { return c?.search?.value ?? ""; }), params ?? null]);
		if (!f.force && f.haveResponse && f.sentSig === sig) {
			return null;
		}
		f.sentSig = sig;
		f.sentDraw = d?.draw ?? null;
		f.force = false;
		f.pending = true;
		f.asked = true;
		if (f.tfoot) {
			f.tfoot.setAttribute("aria-busy", "true");
		}
		return f.cfg.cols.map(function (c) { return { column: c.key, fn: c.fn }; });
	}

	/**
	 * Whether a server response answers an older request than the one whose totals are awaited: DataTables echoes the
	 * request's `draw`, so a response with a different draw than the request that asked for the totals is not painted.
	 */
	function answersOlderRequest(sentDraw, json) {
		return sentDraw != null && json?.draw != null && Number(json.draw) !== Number(sentDraw);
	}

	/** Creates the footer state before the DataTable exists, so the very first server request already reads it. */
	function footPrepare(table, ctx) {
		footRelease(table, ctx);
		const cfg = footConfig(ctx.viewDef);
		if (!cfg) {
			return;
		}
		ctx._foot = { cfg: cfg, values: { page: {}, filtered: {} }, approx: false, stale: false, pending: false, force: false, sentSig: null, sentDraw: null, haveResponse: false, asked: false, drawSig: null, token: 0, tfoot: null };
		table.__juneauFoot = ctx._foot;
	}

	/** Builds the footer DOM and wires its draw, visibility and response events (the state came from footPrepare). */
	function bindFooter(table, ctx) {
		const f = ctx._foot;
		const dt = ctx.dataTable;
		if (!f || !dt || typeof dt.on !== "function") {
			return;
		}
		const cfg = f.cfg;
		const own = function (e) { return !e || e.target === table; };
		footBuild(table, ctx);
		dt.on("column-visibility.dt", function (e) { if (own(e) && ctx._foot === f) footBuild(table, ctx); });
		if (ctx.clientFiltered === false) {
			dt.on("xhr.dt", function (e, _settings, json) {
				if (!own(e) || ctx._foot !== f) {
					return;
				}
				if (answersOlderRequest(f.sentDraw, json)) {
					return;
				}
				f.pending = false;
				if (json?.aggregates) {
					const filtered = Object.create(null);
					cfg.cols.forEach(function (c) { filtered[c.key] = footFromServer(c, footServerValue(c, json.aggregates, json.aggregatesMeta?.functions)); });
					f.values.filtered = filtered;
					f.approx = json.aggregatesMeta?.truncated === true;
					f.stale = false;
					f.haveResponse = true;
				} else if (f.asked) {
					f.asked = false;
					warn(ANNOUNCE.footUnavailable);
				}
			});
			dt.on("error.dt", function (e) {
				if (!own(e) || ctx._foot !== f) {
					return;
				}
				f.pending = false;
				f.sentSig = null;
				footPaint(table, ctx);
			});
		}
		dt.on("draw.dt", function (e) { if (own(e) && ctx._foot === f) footOnDraw(table, ctx); });
		footOnDraw(table, ctx);
	}

	/** Drops the footer state; pending deferred work sees the changed token and does nothing. */
	function footRelease(table, ctx) {
		if (ctx._foot) {
			ctx._foot.token++;
		}
		ctx._foot = null;
		if (table) {
			table.__juneauFoot = null;
		}
	}

	// ==================================================================================================================
	// ROW GROUPING  (a column marked `groupable` can head a group: rows with the same value sit together under a header
	// row that carries a count and the footer-style totals.  The grouping columns are a fixed sort that comes before
	// the viewer's own sort, so a group is always one run of rows.)
	// ==================================================================================================================

	const GROUP_ROW_CLASS = "juneau-view-group";
	const GROUP_HIDE_ATTR = "data-juneau-grouphide";
	const GROUP_MAX_EXCEPTIONS = 200;
	const GROUP_MAX_LEVELS = 2;
	const GROUP_ERROR = "E-JS-137";
	const GROUP_STATE_KEY = "group";
	const GROUP_JOIN = " · ";

	/** The grouping a catalog declares, or null when no column is groupable: `{cols, by, collapsed, count, maxGroups}`. */
	function groupConfig(viewDef) {
		const cols = [];
		(viewDef?.columns || []).forEach(function (c) {
			const key = c?.data ?? c?.key;
			if (typeof key === "string" && c.groupable === true) {
				cols.push({ key: key, title: c.title ?? key });
			}
		});
		if (cols.length === 0) {
			return null;
		}
		const g = viewDef.group || {};
		const known = new Set(cols.map(function (c) { return c.key; }));
		const by = (Array.isArray(g.by) ? g.by : []).filter(function (k) { return known.has(k); });
		const max = Number(g.maxGroups);
		return {
			cols: cols,
			by: Array.from(new Set(by)).slice(0, GROUP_MAX_LEVELS),
			collapsed: g.collapsed === true,
			count: g.count !== false,
			maxGroups: Number.isInteger(max) && max > 0 ? max : 500
		};
	}

	/** `by` and `dirs` cut down to groupable, distinct columns (at most two), with one direction each. */
	function groupClean(cfg, by, dirs) {
		const known = new Set(cfg.cols.map(function (c) { return c.key; }));
		const outBy = [];
		const outDirs = [];
		(Array.isArray(by) ? by : []).forEach(function (k, i) {
			if (!known.has(k) || outBy.includes(k) || outBy.length >= GROUP_MAX_LEVELS) {
				return;
			}
			outBy.push(k);
			outDirs.push(dirs?.[i] === "desc" ? "desc" : "asc");
		});
		return { by: outBy, dirs: outDirs };
	}

	/** The page-state scope that remembers a table's grouping. */
	function groupStore(table) {
		const id = table?.dataset?.juneauView ?? table?.getAttribute?.("data-juneau-view");
		if (id == null || id === "" || typeof NS.pageState?.table !== "function") {
			return null;
		}
		return NS.pageState.table(id);
	}

	/** The fixed sort that keeps each group's rows together, as DataTables `orderFixed`. */
	function groupFixedOrder(g, optsColumns) {
		const pre = [];
		g.by.forEach(function (k, i) {
			const idx = liveDtIndex(k, optsColumns);
			if (idx >= 0) {
				pre.push([idx, g.dirs[i] === "desc" ? "desc" : "asc"]);
			}
		});
		return { pre: pre };
	}

	/**
	 * Creates the grouping state before the DataTable exists (so the first request already sorts by the group columns).
	 * The starting grouping is the address bar's, else an opening saved filter's, else the one this browser remembers,
	 * else the one the catalog authors.
	 */
	function groupPrepare(table, ctx, opts) {
		groupRelease(table, ctx);
		const cfg = groupConfig(ctx.viewDef);
		if (!cfg) {
			return;
		}
		const store = groupStore(table);
		const saved = store?.get(GROUP_STATE_KEY);
		const fromUrl = ctx.urlExt?.[GROUP_STATE_KEY];
		const fromFilter = ctx.initialState?.group;
		let start = { by: cfg.by, dirs: cfg.by.map(function () { return "asc"; }) };
		let exceptions = [];
		let collapsed = cfg.collapsed;
		if (fromUrl) {
			start = fromUrl;
		} else if (fromFilter) {
			start = fromFilter;
		} else if (saved && Array.isArray(saved.by)) {
			start = saved;
			collapsed = saved.collapsed === true;
			exceptions = Array.isArray(saved.exceptions) ? saved.exceptions : [];
		}
		const clean = groupClean(cfg, start.by, start.dirs);
		const g = {
			cfg: cfg, by: clean.by, dirs: clean.dirs, defaultCollapsed: collapsed, exceptions: new Set(exceptions.map(String)),
			server: null, overflow: false, partial: false, stale: false, haveResponse: false, asked: false, sentSig: null, sentDraw: null, force: false,
			seq: 0, cache: null, tail: new Map(), tailSig: null, bar: null, store: store, limit: viewSortLimit(ctx.viewDef)
		};
		ctx._group = g;
		table.__juneauGroup = g;
		if (opts && g.by.length) {
			opts.orderFixed = groupFixedOrder(g, opts.columns);
		}
	}

	/** Drops the grouping state and its controls. */
	function groupRelease(table, ctx) {
		const g = ctx?._group;
		if (g?.bar?.parentNode) {
			g.bar.remove();
		}
		if (g?.onClick && table?.removeEventListener) {
			table.removeEventListener("click", g.onClick);
		}
		if (ctx) {
			ctx._group = null;
		}
		if (table) {
			table.__juneauGroup = null;
		}
	}

	/** Puts the group columns first in the DataTable's fixed sort (no draw). */
	function groupApplyOrder(ctx) {
		const g = ctx._group;
		const dt = ctx.dataTable;
		if (!g || typeof dt?.order?.fixed !== "function") {
			return;
		}
		dt.order.fixed(groupFixedOrder(g, ctx.optsColumns));
	}

	/** One cell of the group key: null for a blank cell, else its text. */
	function groupCell(getter, row, key) {
		const v = copyRead(getter, row, key);
		const blank = NS.search?.values?.isBlankCell;
		const isBlank = typeof blank === "function" ? blank(v) : (v == null || String(v).trim() === "");
		return isBlank ? null : String(v);
	}

	/** A row's key values, one per grouping column. */
	function groupParts(g, row) {
		return g.by.map(function (k) { return groupCell(rawCellGetter(k), row, k); });
	}

	/** The key of the first `level` columns, as a string that names the group. */
	function groupKey(parts, level) {
		return JSON.stringify(parts.slice(0, level));
	}

	function groupIsCollapsed(g, key) {
		return g.defaultCollapsed ? !g.exceptions.has(key) : g.exceptions.has(key);
	}

	/** The rows and counts of a client table, by group key, over the rows the filter keeps in display order. */
	function groupClientData(ctx) {
		const g = ctx._group;
		const dt = ctx.dataTable;
		const sig = [g.seq, footSignature(ctx), JSON.stringify(g.by), JSON.stringify(g.dirs), JSON.stringify(dt.order()), dt.rows().count()].join("|");
		if (g.cache?.sig === sig) {
			return g.cache;
		}
		const list = dt.rows({ order: "current", search: "applied" }).data().toArray();
		const ghosts = ctx.selectionState?.rowIdField ? copyGhostIds(ctx) : new Set();
		const field = ctx.selectionState?.rowIdField;
		const groups = new Map();
		const parts = list.map(function (row) { return groupParts(g, row); });
		list.forEach(function (row, i) {
			if (field && ghosts.has(String(row?.[field]))) {
				return;
			}
			for (let level = 1; level <= g.by.length; level++) {
				const key = groupKey(parts[i], level);
				let e = groups.get(key);
				if (!e) { e = { rows: [], totals: null }; groups.set(key, e); }
				e.rows.push(row);
			}
		});
		g.cache = { sig: sig, list: list, parts: parts, groups: groups };
		return g.cache;
	}

	/** The server's group counts and totals, by group key (level-one keys carry a count only when two columns group). */
	function groupServerIndex(g, json) {
		const out = new Map();
		const total = g.by.length;
		(json?.groups || []).forEach(function (e) {
			const key = Array.isArray(e?.key) ? e.key.map(function (k) { return k == null ? null : String(k); }) : [];
			if (key.length !== total) {
				return;
			}
			const full = groupKey(key, total);
			out.set(full, { count: Number(e.count) || 0, aggregates: e.aggregates || null, functions: e.functions || null });
			if (total === 2) {
				const top = groupKey(key, 1);
				const prev = out.get(top) || { count: 0, aggregates: null };
				prev.count += Number(e.count) || 0;
				out.set(top, prev);
			}
		});
		return out;
	}

	/** The columns whose totals a group header shows (the footer's). */
	function groupAggColumns(ctx) {
		return footColumns(ctx.viewDef);
	}

	/** The header's totals as text, "Title: value" pairs; the server supplies them for the deepest level only. */
	function groupAggText(_table, ctx, key, level) {
		const g = ctx._group;
		const cols = groupAggColumns(ctx);
		if (cols.length === 0) {
			return "";
		}
		let results = null;
		if (ctx.clientFiltered === false) {
			if (level !== g.by.length) {
				return "";
			}
			const e = g.server?.get(key);
			if (!e?.aggregates) {
				return "";
			}
			results = Object.create(null);
			cols.forEach(function (c) { results[c.key] = footFromServer(c, footServerValue(c, e.aggregates, e.functions)); });
		} else {
			const e = groupClientData(ctx).groups.get(key);
			if (!e) {
				return "";
			}
			if (!e.totals) {
				e.totals = footTotals(cols, e.rows);
			}
			results = e.totals;
		}
		const out = [];
		cols.forEach(function (c) {
			const text = footFormat(results[c.key], c.format);
			if (text != null) {
				out.push(footColumnTitle(ctx, c.key) + ": " + text);
			}
		});
		return out.join(GROUP_JOIN);
	}

	/** The number of rows in a group, or -1 when unknown (server overflow, or no response yet). */
	function groupCount(ctx, key) {
		const g = ctx._group;
		if (ctx.clientFiltered === false) {
			if (g.overflow || !g.server) {
				return -1;
			}
			return g.server.get(key)?.count ?? -1;
		}
		return groupClientData(ctx).groups.get(key)?.rows.length ?? -1;
	}

	/** The label of a key value: the value, or "(none)" for a blank one. */
	function groupValueText(v) {
		return v == null ? ANNOUNCE.groupNone : v;
	}

	/** The class list of a group header row: its level, plus the stale and partial markers. */
	function groupHeaderClass(g, spec) {
		let cls = GROUP_ROW_CLASS + " " + GROUP_ROW_CLASS + "--l" + spec.level;
		if (g.stale) {
			cls += " " + GROUP_ROW_CLASS + "--stale";
		}
		if (g.partial) {
			cls += " " + GROUP_ROW_CLASS + "--partial";
		}
		return cls;
	}

	/** The row-count text of a header ("" when counts are off or unknown); a partial result is a lower bound, so it reads "\u2265 n". */
	function groupRowsText(g, spec) {
		if (spec.count < 0 || ! g.cfg.count) {
			return "";
		}
		return (g.partial ? "\u2265 " : "") + ANNOUNCE.groupRows(spec.count);
	}

	/** The prefix for aggregate text: a partial result is approximate, so it reads "\u2248 ". */
	function groupApproxPrefix(g) {
		return g.partial ? "\u2248 " : "";
	}

	/** Builds one group header row. */
	function groupBuildHeader(table, ctx, spec) {
		const g = ctx._group;
		const tr = document.createElement("tr");
		tr.className = groupHeaderClass(g, spec);
		tr.setAttribute("data-juneau-group-key", spec.key); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		tr.setAttribute("data-juneau-group-level", String(spec.level)); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		const th = document.createElement("th");
		th.setAttribute("scope", "colgroup");
		th.setAttribute("colspan", String(spec.span));
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-group-toggle";
		btn.setAttribute("aria-expanded", spec.collapsed ? "false" : "true");
		const title = footColumnTitle(ctx, g.by[spec.level - 1]);
		const value = groupValueText(spec.parts[spec.level - 1]);
		const rows = groupRowsText(g, spec);
		btn.setAttribute("aria-label", ANNOUNCE.groupToggleLabel(title, value, rows, !spec.collapsed));
		const chevron = document.createElement("span");
		chevron.className = "juneau-view-group-chevron";
		chevron.setAttribute("aria-hidden", "true");
		chevron.textContent = spec.collapsed ? "▸" : "▾";
		const label = document.createElement("span");
		label.className = "juneau-view-group-label";
		label.textContent = value;
		btn.appendChild(chevron);
		btn.appendChild(label);
		if (rows) {
			const count = document.createElement("span");
			count.className = "juneau-view-group-count";
			count.textContent = " (" + rows + ")";
			btn.appendChild(count);
		}
		th.appendChild(btn);
		const aggs = groupAggText(table, ctx, spec.key, spec.level);
		if (aggs) {
			const a = document.createElement("span");
			a.className = "juneau-view-group-aggs";
			a.textContent = groupApproxPrefix(g) + aggs;
			th.appendChild(a);
		}
		if (spec.continued) {
			const c = document.createElement("span");
			c.className = "juneau-view-group-continued";
			c.textContent = ANNOUNCE.groupContinued;
			th.appendChild(c);
		}
		if ((g.stale || g.partial) && spec.level === g.by.length) {
			const s = document.createElement("span");
			s.className = "juneau-sr-only";
			s.textContent = " " + (g.partial ? ANNOUNCE.groupPartial : ANNOUNCE.groupStale);
			th.appendChild(s);
		}
		if (ctx.selectionState) {
			const sel = document.createElement("button");
			sel.type = "button";
			sel.className = "juneau-view-group-select";
			sel.textContent = ANNOUNCE.groupSelect;
			sel.setAttribute("aria-label", ANNOUNCE.groupSelectLabel(value));
			th.appendChild(sel);
		}
		tr.appendChild(th);
		return tr;
	}

	/** The nodes of a row that a collapse hides: the row and its open detail row. */
	function groupRowNodes(dt, idx) {
		const row = dt.row(idx);
		const out = [];
		const node = row.node();
		if (node) {
			out.push(node);
		}
		try {
			const child = typeof row.child === "function" ? row.child() : null;
			if (child && typeof child.each === "function") {
				child.each(function () { out.push(this); });
			}
		} catch (e) { /* no detail row to hide */ } // NOSONAR javascript:S2486 -- a row with no child is simply not hidden twice
		return out;
	}

	/** Takes every group header out and shows every hidden row again. */
	function groupClear(table) {
		ownNodes(table, table, "tr." + GROUP_ROW_CLASS).forEach(removeEl);
		ownNodes(table, table, "[" + GROUP_HIDE_ATTR + "]").forEach(function (n) { n.removeAttribute(GROUP_HIDE_ATTR); });
	}

	/** The count of visible columns, which a header row spans. */
	function groupSpan(ctx) {
		const dt = ctx.dataTable;
		let n = 0;
		(ctx.optsColumns || []).forEach(function (_c, i) { if (dt.column(i).visible()) n++; });
		return Math.max(n, 1);
	}

	/** The key values of the row before the current page's first row, when they are known. */
	function groupPreviousParts(_table, ctx, info) {
		const g = ctx._group;
		if (!info || info.start <= 0) {
			return null;
		}
		if (ctx.clientFiltered === false) {
			return g.tail.get(info.start) ?? null;
		}
		return groupClientData(ctx).parts[info.start - 1] ?? null;
	}

	/** Paints the group headers into the current page and hides the rows of collapsed groups. */
	function groupPaint(table, ctx) {
		const g = ctx._group;
		const dt = ctx.dataTable;
		if (!g || !dt) {
			return;
		}
		groupClear(table);
		if (g.by.length === 0) { gridRefresh(table, ctx); return; }
		const server = ctx.clientFiltered === false;
		const sig = footSignature(ctx) + JSON.stringify(dt.order());
		if (server && g.tailSig !== sig) { g.tail.clear(); g.tailSig = sig; }
		const info = dt.page.info();
		const span = groupSpan(ctx);
		const idxs = dt.rows({ page: "current" }).indexes().toArray();
		let prev = groupPreviousParts(table, ctx, info);
		let first = true;
		let last = null;
		idxs.forEach(function (idx) {
			const nodes = groupRowNodes(dt, idx);
			if (!nodes.length) {
				return;
			}
			const parts = groupParts(g, dt.row(idx).data());
			let hidden = false;
			for (let level = 1; level <= g.by.length; level++) {
				const key = groupKey(parts, level);
				const same = prev != null && groupKey(prev, level) === key;
				const collapsed = groupIsCollapsed(g, key);
				if (!same || first) {
					const header = groupBuildHeader(table, ctx, { level: level, key: key, parts: parts, span: span, count: groupCount(ctx, key), collapsed: collapsed, continued: same });
					if (hidden) {
						header.setAttribute(GROUP_HIDE_ATTR, "1");
					}
					nodes[0].parentNode.insertBefore(header, nodes[0]);
				}
				if (collapsed) {
					hidden = true;
				}
			}
			if (hidden) {
				nodes.forEach(function (n) { n.setAttribute(GROUP_HIDE_ATTR, "1"); });
			}
			prev = parts;
			last = parts;
			first = false;
		});
		if (server && last && info) {
			g.tail.set(info.end, last);
		}
		gridRefresh(table, ctx);
		ctx.bulkToolbar?.refresh(ctx.selectionState ? ctx.selectionState.selected.size : 0);
	}

	/** How many selected rows a collapsed group hides on this page. */
	function groupHiddenSelected(table) {
		let n = 0;
		ownNodes(table, table, "tr[" + GROUP_HIDE_ATTR + "]").forEach(function (tr) {
			if (tr.querySelector?.(".juneau-view-select-checkbox")?.checked) {
				n++;
			}
		});
		return n;
	}

	/** Finds a group header by key. */
	function groupHeaderFor(table, key) {
		return ownNodes(table, table, "tr." + GROUP_ROW_CLASS).find(function (tr) { return tr.getAttribute("data-juneau-group-key") === key; }) ?? null; // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
	}

	/** Writes the grouping to this browser's page state. */
	function groupPersist(_table, ctx) {
		const g = ctx._group;
		if (!g?.store) {
			return;
		}
		g.store.set(GROUP_STATE_KEY, { by: g.by, dirs: g.dirs, collapsed: g.defaultCollapsed, exceptions: Array.from(g.exceptions).slice(0, GROUP_MAX_EXCEPTIONS) });
	}

	/** Expands or collapses one group (the viewer's action: it is remembered and announced). */
	function groupToggle(table, ctx, key) {
		const g = ctx._group;
		if (!g || typeof key !== "string") {
			return;
		}
		if (g.exceptions.has(key)) {
			g.exceptions.delete(key);
		} else if (g.exceptions.size < GROUP_MAX_EXCEPTIONS) {
			g.exceptions.add(key);
		}
		groupPersist(table, ctx);
		groupPaint(table, ctx);
		const header = groupHeaderFor(table, key);
		const btn = header?.querySelector("button.juneau-view-group-toggle");
		if (btn?.focus) {
			btn.focus();
		}
		const parts = JSON.parse(key);
		announce(table, ANNOUNCE.groupToggled(groupValueText(parts.at(-1)), !groupIsCollapsed(g, key)));
	}

	/** Collapses or expands every group. */
	function groupSetAll(table, ctx, collapsed) {
		const g = ctx._group;
		if (!g) {
			return;
		}
		g.defaultCollapsed = collapsed === true;
		g.exceptions.clear();
		groupPersist(table, ctx);
		groupPaint(table, ctx);
		announce(table, collapsed ? ANNOUNCE.groupAllCollapsed : ANNOUNCE.groupAllExpanded);
	}

	/** Adds the rows of a group to the selection (a server table can only know the rows it has loaded). */
	function groupSelect(table, ctx, key) {
		const g = ctx._group;
		const st = ctx.selectionState;
		if (!g || !st) {
			return 0;
		}
		const field = st.rowIdField;
		const level = JSON.parse(key).length;
		let rows;
		if (ctx.clientFiltered === false) {
			rows = ctx.dataTable.rows({ page: "current" }).data().toArray().filter(function (r) { return groupKey(groupParts(g, r), level) === key; });
		} else {
			rows = groupClientData(ctx).groups.get(key)?.rows ?? [];
		}
		const ids = rows.map(function (r) { return r?.[field]; }).filter(function (id) { return id != null; }).map(String);
		setSelection(table, ctx, Array.from(st.selected).concat(ids));
		const parts = JSON.parse(key);
		announce(table, ANNOUNCE.groupSelected(ids.length, groupValueText(parts.at(-1)), ctx.clientFiltered === false));
		return ids.length;
	}

	/** Changes the grouping columns.  `by` is up to two groupable column keys; an empty list removes grouping. */
	function groupSet(table, ctx, by, dirs, opts) {
		const g = ctx._group;
		const dt = ctx.dataTable;
		if (!g || !dt) {
			return false;
		}
		const quiet = opts?.quiet === true;
		const clean = groupClean(g.cfg, by, dirs);
		g.by = clean.by;
		g.dirs = clean.dirs;
		g.exceptions = new Set();
		g.defaultCollapsed = opts?.collapsed == null ? g.cfg.collapsed : opts.collapsed === true;
		g.seq++;
		g.cache = null;
		g.server = null;
		g.overflow = false;
		g.partial = false;
		g.stale = false;
		g.haveResponse = false;
		g.sentSig = null;
		g.tail.clear();
		groupApplyOrder(ctx);
		groupSyncBar(table, ctx);
		if (!quiet) {
			groupPersist(table, ctx);
			if (ctx._urlDirectivesPrepared && NS.urlState?.hasDirective?.(GROUP_STATE_KEY)) {
				ctx.urlExt = ctx.urlExt || {};
				if (g.by.length) {
					ctx.urlExt[GROUP_STATE_KEY] = { by: g.by.slice(), dirs: g.dirs.slice() };
				} else {
					delete ctx.urlExt[GROUP_STATE_KEY];
				}
				syncShareableUrlState(table, ctx);
			}
			announce(table, g.by.length ? ANNOUNCE.groupApplied(g.by.map(function (k) { return footColumnTitle(ctx, k); })) : ANNOUNCE.groupRemoved);
		}
		if (ctx.clientFiltered === false) {
			reloadTableData(dt);
		} else {
			dt.draw();
		}
		return true;
	}

	/** The grouping in saved-filter shape. */
	function groupReadState(ctx) {
		const g = ctx._group;
		if (!g) {
			return null;
		}
		const same = JSON.stringify(g.by) === JSON.stringify(g.cfg.by) && g.dirs.every(function (d) { return d === "asc"; });
		// The catalog's own grouping is the baseline, so it is not a saved facet (applying none returns to it).
		return same ? null : { by: g.by.slice(), dirs: g.dirs.slice() };
	}

	/** Applies a saved filter's grouping (null returns to the catalog's own). */
	function groupApplyState(table, ctx, state) {
		const g = ctx._group;
		if (!g) {
			return;
		}
		const wanted = state?.by ? state : { by: g.cfg.by, dirs: g.cfg.by.map(function () { return "asc"; }) };
		const clean = groupClean(g.cfg, wanted.by, wanted.dirs);
		if (JSON.stringify(clean) === JSON.stringify({ by: g.by, dirs: g.dirs })) {
			return;
		}
		groupSet(table, ctx, clean.by, clean.dirs, { quiet: true });
	}

	/** Makes `<option>`s for the groupable columns. */
	function groupFillSelect(select, cfg, chosen, skip) {
		while (select.firstChild) {
			select.firstChild.remove();
		}
		const none = document.createElement("option");
		none.value = "";
		none.textContent = ANNOUNCE.groupOff;
		select.appendChild(none);
		cfg.cols.forEach(function (c) {
			if (c.key === skip) {
				return;
			}
			const o = document.createElement("option");
			o.value = c.key;
			o.textContent = String(c.title);
			select.appendChild(o);
		});
		select.value = chosen ?? "";
	}

	/** Brings the controls in line with the grouping. */
	function groupSyncBar(_table, ctx) {
		const g = ctx._group;
		const bar = g?.bar;
		if (!bar) {
			return;
		}
		const first = bar.querySelector("select.juneau-view-group-by1");
		const second = bar.querySelector("select.juneau-view-group-by2");
		groupFillSelect(first, g.cfg, g.by[0], g.by[1]);
		groupFillSelect(second, g.cfg, g.by[1], g.by[0]);
		second.parentNode.hidden = g.by.length === 0;
		Array.prototype.forEach.call(bar.querySelectorAll("button.juneau-view-group-dir"), function (b, i) {
			const desc = g.dirs[i] === "desc";
			b.hidden = !g.by[i];
			b.setAttribute("aria-pressed", desc ? "true" : "false");
			b.textContent = desc ? "↓" : "↑";
			b.setAttribute("aria-label", ANNOUNCE.groupDirLabel(footColumnTitle(ctx, g.by[i] ?? ""), desc));
		});
		Array.prototype.forEach.call(bar.querySelectorAll("button.juneau-view-group-all"), function (b) { b.disabled = g.by.length === 0; });
	}

	/** Builds the control bar above the table. */
	function groupBuildBar(table, ctx) {
		const g = ctx._group;
		const bar = document.createElement("div");
		bar.className = "juneau-view-group-bar";
		bar.setAttribute("role", "group");
		bar.setAttribute("aria-label", ANNOUNCE.groupBarLabel);
		const read = function () {
			const by = [bar.querySelector("select.juneau-view-group-by1").value, bar.querySelector("select.juneau-view-group-by2").value].filter(function (v) { return v !== ""; });
			return by;
		};
		const change = function () { groupSet(table, ctx, read(), g.dirs); };
		[["juneau-view-group-by1", ANNOUNCE.groupBy], ["juneau-view-group-by2", ANNOUNCE.groupThenBy]].forEach(function (spec, i) {
			const wrap = document.createElement("label");
			wrap.className = "juneau-view-group-field";
			const text = document.createElement("span");
			text.textContent = spec[1];
			const select = document.createElement("select");
			select.className = spec[0];
			select.addEventListener("change", change);
			wrap.appendChild(text);
			wrap.appendChild(select);
			bar.appendChild(wrap);
			const dir = document.createElement("button");
			dir.type = "button";
			dir.className = "juneau-view-group-dir";
			dir.addEventListener("click", function () {
				const dirs = g.dirs.slice();
				dirs[i] = dirs[i] === "desc" ? "asc" : "desc";
				groupSet(table, ctx, g.by, dirs, { collapsed: g.defaultCollapsed });
			});
			bar.appendChild(dir);
		});
		[[ANNOUNCE.groupCollapseAll, true], [ANNOUNCE.groupExpandAll, false]].forEach(function (spec) {
			const b = document.createElement("button");
			b.type = "button";
			b.className = "juneau-view-group-all";
			b.textContent = spec[0];
			b.addEventListener("click", function () { groupSetAll(table, ctx, spec[1]); });
			bar.appendChild(b);
		});
		g.bar = bar;
		let container = null;
		try { container = ctx.dataTable.table().container(); } catch (e) { container = null; } // NOSONAR javascript:S2486 -- no container (a test double): the bar goes before the table
		const host = container?.parentNode ? container : table;
		host.parentNode?.insertBefore(bar, host);
		groupSyncBar(table, ctx);
	}

	/** The click handler for the header buttons (delegated, so a repaint needs no rebinding). */
	function groupOnClick(table, ctx, e) {
		if (!isOwnTableEvent(table, e)) {
			return;
		}
		const target = e?.target;
		const toggle = target?.closest?.("button.juneau-view-group-toggle");
		const select = target?.closest?.("button.juneau-view-group-select");
		const btn = toggle ?? select;
		if (!btn) {
			return;
		}
		const key = btn.closest("tr")?.getAttribute("data-juneau-group-key"); // NOSONAR javascript:S7761 - attribute API kept: null-vs-undefined and kebab-case names are part of the contract
		if (key == null) {
			return;
		}
		if (toggle) {
			groupToggle(table, ctx, key);
		} else {
			groupSelect(table, ctx, key);
		}
	}

	/** Flags the next server request to ask for group totals again. */
	function groupForceNext(d) {
		try {
			const g = d?.table?.()?.node?.()?.__juneauGroup;
			if (g) {
				g.force = true;
			}
		} catch (e) { /* not a DataTables API object: nothing to flag */ } // NOSONAR javascript:S2486 -- best-effort flag
	}

	/**
	 * What a server data request adds for grouping, or null when the group totals it has still stand.  It also trims the
	 * request's sort to the view's limit with the group columns first and no column twice.
	 */
	function groupRequest(g, d, params, footCols) {
		if (!g || g.by.length === 0) {
			return null;
		}
		const seen = new Set();
		const order = [];
		(d?.order || []).forEach(function (o) {
			if (seen.has(o?.column)) {
				return;
			}
			seen.add(o?.column);
			order.push(o);
		});
		if (d) {
			d.order = order.slice(0, g.limit);
		}
		const sig = JSON.stringify([d?.search?.value ?? "", (d?.columns || []).map(function (c) { return c?.search?.value ?? ""; }), params ?? null, g.by]);
		if (!g.force && g.haveResponse && g.sentSig === sig) {
			return null;
		}
		g.sentSig = sig;
		g.sentDraw = d?.draw ?? null;
		g.force = false;
		g.asked = true;
		return { by: g.by.slice(), aggregates: footCols.map(function (c) { return { column: c.key, fn: c.fn }; }) };
	}

	/** Wires the grouping's controls and events (the state came from groupPrepare). */
	function bindGroup(table, ctx) {
		const g = ctx._group;
		const dt = ctx.dataTable;
		if (!g || !dt || typeof dt.on !== "function") {
			return;
		}
		const own = function (e) { return !e || e.target === table; };
		groupBuildBar(table, ctx);
		g.onClick = function (e) { groupOnClick(table, ctx, e); };
		table.addEventListener("click", g.onClick);
		if (ctx.clientFiltered === false) {
			dt.on("xhr.dt", function (e, _settings, json) {
				if (!own(e) || ctx._group !== g || g.by.length === 0) {
					return;
				}
				if (answersOlderRequest(g.sentDraw, json)) {
					return;
				}
				if (json?.groups || json?.groupsMeta) {
					g.asked = false;
					g.overflow = json.groupsMeta?.overflow === true;
					g.partial = json.groupsMeta?.partial === true || json.groupsMeta?.truncated === true;
					g.server = groupServerIndex(g, json);
					g.haveResponse = true;
					g.stale = false;
					if (g.overflow) {
						warn("[juneau-views] " + GROUP_ERROR + ": " + ANNOUNCE.groupOverflow);
					} else if (g.partial) {
						warn("[juneau-views] " + GROUP_ERROR + ": " + ANNOUNCE.groupPartialWarn);
					}
				} else if (g.asked) {
					g.asked = false;
					warn(ANNOUNCE.groupUnavailable);
				}
			});
			dt.on("error.dt", function (e) {
				if (own(e) && ctx._group === g) {
					g.sentSig = null;
				}
			});
		} else {
			dt.on("xhr.dt", function (e) { if (own(e) && ctx._group === g) { g.seq++; g.cache = null; } });
		}
		dt.on("draw.dt", function (e) { if (own(e) && ctx._group === g) groupPaint(table, ctx); });
		dt.on("column-visibility.dt", function (e) { if (own(e) && ctx._group === g) groupPaint(table, ctx); });
		groupPaint(table, ctx);
	}

	/** Before a live-row patch redraws a client table: its group counts and totals are out of date. */
	function groupBump(ctx) {
		const g = ctx._group;
		if (!g) {
			return;
		}
		g.seq++;
		g.cache = null;
	}

	/** After a live-row patch: a server table marks its group totals possibly out of date; either repaints. */
	function groupAfterPatch(table, ctx) {
		const g = ctx._group;
		if (!g || g.by.length === 0) {
			return;
		}
		if (ctx.clientFiltered === false) {
			g.stale = true;
		}
		groupPaint(table, ctx);
	}

	/**
	 * Binds the object model to this table's draw cycle: before a draw its row handles are detached (positional ones
	 * destroyed), after it they are re-made for the rows now present, and a data load fires the table's loaded event.
	 * Bound on the table's OWN DataTable only; a nested table's bubbling events are ignored.
	 */
	function bindModelDrawHooks(table, ctx) {
		const dt = ctx.dataTable;
		if (!dt || typeof dt.on !== "function" || ctx._modelDrawBound) return;
		ctx._modelDrawBound = true;
		const own = function (e) { return !e || e.target === table; };
		const rowsNow = function () {
			// DataTables data rows only (they carry _DT_RowIndex).  A header, footer or empty-state tr is resolved through the
			// nearest [data-dt-row] ancestor, which for a table nested in a detail panel is the parent's child row - an index
			// this table may not hold, so row().data() throws.
			return ownNodes(table, table, "tr").filter(function (tr) {
				return tr.parentNode && tr._DT_RowIndex !== undefined && !tr.classList?.contains(FOOT_ROW_CLASS) && !tr.classList?.contains(GROUP_ROW_CLASS) && !tr.querySelector("." + "juneau-view-detail-panel");
			}).map(function (tr) {
				const k = tr.getAttribute(ROW_ID_ATTR);
				return { key: k != null && k !== "" ? k : null, el: tr, data: rowDataForTr(ctx, tr) };
			});
		};
		let loadedOnce = false;
		dt.on("preDraw.dt", function (e) {
			if (!own(e)) return;
			if (ctx._shouldCancelPollDraw?.()) return;
			const mt = modelTable(table);
			ctx._reopenList = [];
			for (const tr of ownNodes(table, table, "tbody > tr.juneau-view-detail-open")) {
				const panel = tr._juneauDetailPanel;
				const id = tr.getAttribute(ROW_ID_ATTR);
				if (id == null || id === "") continue;
				ctx._reopenList.push({ rowId: id, activeTabId: panel?._juneauStrip ? panel._juneauStrip.activeId() : null });
				abortDetailTabs(panel);
			}
			ctx._reopenOwned = !!mt && ctx._reopenList.length > 0 && !mt._reopenPending;
			if (ctx._reopenOwned) mt._reopenPending = true;
			mt?._beginDraw();
		});
		dt.on("draw.dt", function (e) {
			if (!own(e)) return;
			const mt = modelTable(table);
			if (!mt) return;
			try {
				const rows = rowsNow();
				mt._endDraw(rows);
				reopenDetailRows(table, ctx, mt, rows);
			} finally {
				if (ctx._reopenOwned) { mt._reopenPending = false; ctx._reopenOwned = false; }
			}
			if (!loadedOnce && Array.isArray(table.__juneauRows)) { loadedOnce = true; mt._fire("loaded", { count: dt.rows().count() }); }
		});
		dt.on("xhr.dt", function (e, _settings, json) {
			if (!own(e) || json == null) return;
			loadedOnce = true;
			const mt = modelTable(table);
			if (mt) mt._fire("loaded", { count: json.recordsTotal != null ? json.recordsTotal : dt.rows().count() });
		});
	}

	/** The element a CSRF lookup should read: the owning view table of {@code el}, else {@code el} itself. */
	function hookCsrfTable(el) {
		return el ? (owningViewTable(el) || el) : null;
	}

	// ==================================================================================================================
	// JuneauViews.actions: run a RowAction from outside any table (a chart card's click), through the table machinery
	// ==================================================================================================================
	//
	// A chart card has no row and no DataTable, but the action machinery needs only a handful of things from its ctx:
	// a place to paint (the banner host), the clicked point as the row's data (the `_rowOverride` seam in
	// rowDataForTr), a catalog to resolve a dialog's child actions against (`viewDef.rowActions`), and a redraw
	// callback.  This builds that ctx per card host and runs the SAME dispatchRowAction every table surface runs, so
	// confirm prompts, dialogs, stacked steps, result receipts, async jobs and every refusal are the table's own code
	// rather than a second copy.  The one new piece is the run tracker, which turns "the dialog stack, the in-flight
	// requests and the running jobs are all quiet" into a single resolved promise.

	/** The per-host action ctx, so a card's second run reuses the first run's dialog stack and job sources. */
	const ACTION_HOSTS = new WeakMap();
	const ACTION_DUPLICATES_WARNED = new WeakMap();
	const CHART_ACTION_BANNER_CLASS = "jc-chart-action-banner";

	function isActionObject(a) {
		return a !== null && typeof a === "object" && !Array.isArray(a);
	}

	/** Warns, once per host and id, that a catalog lists the same id twice (the first entry is the one used). */
	function warnDuplicateOnce(host, id) {
		let seen = ACTION_DUPLICATES_WARNED.get(host);
		if (!seen) { seen = new Set(); ACTION_DUPLICATES_WARNED.set(host, seen); }
		if (seen.has(id)) return;
		seen.add(id);
		console.warn("[juneau-views] " + fmt("action catalog lists '%s' more than once; the first entry is used", id));
	}

	/**
	 * The ordered action list for a run: the triggering action first, then the catalog's usable entries.  An id that
	 * was already taken is dropped (the first entry wins), so the button a dialog paints and the action its click
	 * opens always name the same entry.
	 */
	function chartActionList(host, action, catalog) {
		const seen = new Set([action.id]);
		const entries = [];
		for (const e of Array.isArray(catalog) ? catalog : []) {
			if (!isActionObject(e) || typeof e.id !== "string" || !e.id.trim()) continue;
			if (seen.has(e.id)) { warnDuplicateOnce(host, e.id); continue; }
			seen.add(e.id);
			entries.push(e);
		}
		return Object.freeze([action].concat(entries));
	}

	/** (Re)builds the ctx for one run on `host`; the dialog stack and job sources persist across runs. */
	function chartActionCtx(host, action, row, onRedraw, catalog) {
		let ctx = ACTION_HOSTS.get(host);
		if (!ctx) {
			ctx = { _dialogStack: [], _jobSources: new Set(), _runTracker: true, _running: false, _settled: true };
			ACTION_HOSTS.set(host, ctx);
		}
		ctx.table = host;
		ctx._chartHost = host;
		ctx._rowOverride = Object.freeze({ ...row });
		ctx.redraw = typeof onRedraw === "function" ? onRedraw : function () { /* no redraw callback was given */ };
		ctx.viewDef = Object.freeze({ rowActions: chartActionList(host, action, catalog) });
		if (ctx._ribbonBannerHost?.parentNode !== host) {
			const banner = document.createElement("div");
			banner.className = RIBBON_BANNER_HOST_CLASS + " " + CHART_ACTION_BANNER_CLASS;
			banner.dataset.testid = "chart-action-banner";
			host.appendChild(banner);
			ctx._ribbonBannerHost = banner;
		}
		return ctx;
	}

	/**
	 * Runs `go` and returns a promise that resolves, exactly once, with the run's outcome once the run is quiet: no
	 * dialog open on this ctx, no request in flight (including a form fetch or a confirm prompt waiting on its
	 * renderer) and no job still streaming.  The outcome is the last one the run recorded, or `cancelled` when the run
	 * recorded none (the operator dismissed a dialog, or a confirm prompt was declined).
	 */
	function startRun(ctx, go) {
		ctx._outcome = null;
		ctx._submitsInFlight = 0;
		ctx._jobsRunning = 0;
		ctx._settled = false;
		ctx._running = true;
		const promise = new Promise(function (resolve) { ctx._resolveRun = resolve; });
		ctx._recordOutcome = function (o) { if (!ctx._settled) ctx._outcome = o; };
		ctx._checkSettle = function () {
			if (ctx._settled || ctx._dialogStack?.length || ctx._submitsInFlight > 0 || ctx._jobsRunning > 0) return;
			ctx._settled = true;
			ctx._running = false;
			ctx._resolveRun(ctx._outcome || { outcome: "cancelled" });
		};
		try { go(); }
		catch (e) { ctx._recordOutcome({ outcome: "unknown", message: t("juneau.views.refusal.couldNotStart", "the action could not be started") }); } // NOSONAR javascript:S2486 - the failure is an expected outcome here and the fallback handles it
		ctx._checkSettle();
		return promise;
	}

	/** Paints a refusal the ribbon-anchored banner host shows verbatim (no "not sent" wording): a rule gate's text. */
	function paintBannerRefusalText(ctx, text) {
		const banner = ribbonBanner(ctx, "juneau-view-ribbon-action-refusal", "ribbon-action-refusal");
		if (!banner) return;
		banner.setAttribute("role", "alert");
		banner.textContent = text;
	}

	/**
	 * The same visibleWhen / enabledWhen gates the table surfaces apply, evaluated against the clicked point.  A
	 * failing gate is a visible refusal that sends nothing and records `refusal`.  Parity with the table surfaces, not
	 * a security gate: the endpoint still authorizes.
	 */
	function passesRuleGates(action, ctx) {
		const row = ctx._rowOverride;
		const name = actionDisplayName(action) || t("juneau.views.actionNoun", "action");
		let text = null;
		if (!isRowActionVisible(action, row)) {
			text = t("juneau.views.actionNotAvailableForItem", "{name} is not available for this item", {name: name});
		} else {
			const failing = firstFailingRowActionRule(action, row);
			if (failing) text = isBlankToken(failing.reason) ? t("juneau.views.actionNotAvailableForItem", "{name} is not available for this item", {name: name}) : String(failing.reason);
		}
		if (text == null) return true;
		recordRunOutcome(ctx, { outcome: "refusal", message: text });
		paintBannerRefusalText(ctx, text);
		return false;
	}

	/**
	 * Ends a host's action surface: closes its job streams, closes its dialogs (only when it has any, so a table's
	 * dialog on the same page is never touched), removes its banner host and settles a still-pending run as
	 * `unknown` without painting anything.  A host that never ran an action is a no-op.
	 */
	function releaseActionHost(host) {
		const ctx = host ? ACTION_HOSTS.get(host) : null;
		if (!ctx) return;
		ACTION_HOSTS.delete(host);
		ctx._released = true;
		ctx._jobSources.forEach(function (es) { try { es.close(); } catch (e) { /* already closed */ } }); // NOSONAR javascript:S2486 -- teardown is best-effort
		ctx._jobSources.clear();
		if (!ctx._settled) {
			ctx._settled = true;
			ctx._running = false;
			ctx._resolveRun?.({ outcome: "unknown" });
		}
		if (ctx._dialogStack?.length) closeActionDialog(ctx);
		const banner = ctx._ribbonBannerHost;
		if (banner?.parentNode) banner.remove();
		ctx._ribbonBannerHost = null;
	}

	NS.actions = Object.freeze({
		/**
		 * Runs `action` for a chart card's click: `opts.host` is the card element, `opts.row` the clicked point (the
		 * row the action's `{token}` substitutions and rule gates read), `opts.extra` extra body fields for a direct
		 * send, `opts.onRedraw` called when the action asks for a redraw, and `opts.catalog` the actions a dialog may
		 * open.  Resolves with `{outcome, message}` once the run is quiet.
		 */
		run: function (action, opts) {
			const o = opts || {};
			const host = o.host;
			if (!isActionObject(action) || !host || typeof host.closest !== "function")
				return Promise.resolve({ outcome: "refusal", message: t("juneau.views.refusal.hostMissing", "the action or its host is missing") });
			const csrfEl = host.closest("[data-juneau-csrf]") || document.body;
			if (ACTION_HOSTS.get(host)?._running)   // checked BEFORE the ctx is rebuilt: a refused run must not swap the live run's row or catalog
				return Promise.resolve({ outcome: "refusal", message: t("juneau.views.refusal.alreadyRunning", "an action is already running on this card") });
			const ctx = chartActionCtx(host, action, o.row, o.onRedraw, o.catalog);
			const banner = ctx._ribbonBannerHost;
			while (banner.firstChild) banner.firstChild.remove();   // the last run's messages do not outlive it
			return startRun(ctx, function () {
				if (!passesRuleGates(action, ctx)) return;
				dispatchRowAction(action, csrfEl, null, ctx, o.extra || {});
			});
		},
		release: releaseActionHost
	});

	NS.rowActions = Object.freeze({
		contextOf: hookContextOf,
		find: function (viewDefOrEl, actionId) {
			const viewDef = viewDefOrEl?.rowActions ? viewDefOrEl : hookContextOf(viewDefOrEl)?.viewDef;
			return findRowActionById(viewDef, actionId);
		},
		isDialog: isDialogAction,
		run: function (el, actionId, opts) {
			const rc = hookContextOf(el);
			if (!rc) {
				console.error("[juneau-views] " + fmt("rowActions.run: element is not inside a view table row"));
				return Promise.reject(new Error("E-JS-74"));
			}
			const action = findRowActionById(rc.viewDef, actionId);
			if (!action) {
				console.error("[juneau-views] " + fmt("row action '%s' not found on view '%s'", actionId, rc.viewDef.id || ""));
				return Promise.reject(new Error("E-JS-70"));
			}
			const ctx = rc.table.__juneauCtx;
			return Promise.resolve(dispatchRowAction(action, rc.table, rc.tr, ctx, opts?.extra || {}));
		},
		open: function (action, rc) { return openActionDialog(action, rc.table, rc.tr, rc.table.__juneauCtx); },
		submit: function (action, rc, extra) { return submitRowAction(action, rc.table, rc.tr, rc.table.__juneauCtx, extra || {}); },
		submitForOutcome: function (action, rc, extra) { return submitRowActionForOutcome(action, rc.table, rc.tr, rc.table.__juneauCtx, extra || {}); },
		registerConfirmRenderer: registerConfirmRenderer
	});

	NS.dialogs = Object.freeze({
		// opts.action (a row action, or the id of one on the row's view) is what a confirming dialog submits; without it
		// a confirm has nothing to send and the dialog is a pure prompt.
		open: function (modal, rc, opts) {
			const a = opts?.action;
			const action = typeof a === "string" ? findRowActionById(rc.viewDef, a) : (a ?? null);
			return showActionDialog(modal, action, rc.table, rc.tr, rc.table.__juneauCtx);
		},
		confirm: confirmPipeline,
		registerChrome: registerDialogChrome,
		depth: dialogLayerCount
	});

	NS.probeSelection = Object.freeze({
		enhance: enhanceProbeGroup,
		initAll: function (root) {
			for (const g of ownNodes(root || document, null, "[data-juneau-probe-group]")) enhanceProbeGroup(g);
		}
	});

	NS.tables = Object.freeze({
		columnIndex: function (tableOrDt, dataKey) {
			const dt = typeof tableOrDt?.row === "function" ? tableOrDt : tableOrDt?.__juneauCtx?.dataTable;
			return liveDtIndex(dataKey, dt ? dt.columns().header().toArray() : null);
		},
		ready: function (el) {
			return new Promise(function (resolve) {
				(function poll() {
					if (el.__juneauCtx?.dataTable) resolve(hookTableHandleFor(el));
					else setTimeout(poll, 20);
				})();
			});
		},
		handle: function (el) { return el?.__juneauCtx ? hookTableHandleFor(el) : null; },
		reload: function (el, opts) {
			const dt = el?.__juneauCtx?.dataTable;
			if (dt) dt.ajax.reload(null, opts?.resetPaging === true);
		}
	});

	NS.status = Object.freeze({ render: renderAsyncStatus });
	NS.trend = Object.freeze({ delta: trendDelta, paint: paintTrend });
	NS.csrf = Object.freeze({
		token: function (el) { const t = hookCsrfTable(el); return t ? resolveCsrfToken(t) : null; },
		headerName: function (el) { const t = hookCsrfTable(el); return t ? resolveCsrfHeaderName(t) : DEFAULT_CSRF_HEADER; },
		headers: function (el) {
			const t = hookCsrfTable(el);
			const token = t ? resolveCsrfToken(t) : null;
			if (isBlankToken(token)) return {};
			return { [resolveCsrfHeaderName(t)]: token };
		}
	});
	NS.rules = Object.freeze({
		test: evaluateRules,
		facts: pageFacts,
		/** Tests `rules` against `row` merged with the page facts under `facts` (the row-level evaluation map). */
		testRow: function (rules, row) { return evaluateRules(rules, rowRuleScope(row)); }
	});
	NS.details = Object.freeze({ fillSlots: fillDetailSlots });
	NS.detail = Object.freeze({ register: registerDetailRenderer });
	NS.html = Object.freeze({
		// NS._render (juneau-renders.js) is a sibling <script>; never assume load order.
		esc: function (s) { return typeof NS._render?.escHtml === "function" ? NS._render.escHtml(s) : String(s ?? ""); },
		escAttr: viewEscAttr
	});

	// ==================================================================================================================
	// JuneauViews.jobs: run a row-bound async job from any element in a row or its detail panel
	// ==================================================================================================================

	/** Keys fetched from a keyUrl and not yet answered by the server, by row, action and key URL (§ key lifecycle). */
	const JOB_KEY_CACHE = new Map();

	/** Rejects with E-JS-109 after logging it. */
	function jobKeyError(detail) {
		console.error("[juneau-views] E-JS-109: " + fmt("jobs key endpoint: %s", detail));
		return new Error("E-JS-109");
	}

	function abortError() {
		const e = new Error("aborted");
		e.name = "AbortError";
		return e;
	}

	/**
	 * Where a job for `el` runs: its row (rowOfElement), owning table, ctx and row id, its CSRF source, and the job
	 * host.  `refuse` is a refusal reason when the row cannot be resolved.  Never reads a row id from row data.
	 */
	function resolveJobTarget(el) {
		const r = rowOfElement(el);
		const tr = r.tr && typeof r.tr.getAttribute === "function" && (r.panel || r.tr.hasAttribute?.(ROW_ID_ATTR) !== false) ? r.tr : null;
		const t = { tr: tr, panel: r.panel, table: null, ctx: null, rowId: null, csrfEl: null, refuse: null };
		if (tr) {
			t.table = owningViewTable(tr);
			t.ctx = t.table?.__juneauCtx || null;
			const rowId = (r.panel || tr).getAttribute(ROW_ID_ATTR);
			if (! t.ctx || isBlankToken(rowId) || (r.panel && tr.getAttribute(ROW_ID_ATTR) !== rowId)) t.refuse = "no-row-id";
			else t.rowId = String(rowId);
		} else {
			t.table = owningViewTable(el);
			t.ctx = t.table?.__juneauCtx || null;
		}
		const tableToken = t.table ? resolveCsrfToken(t.table) : null;
		t.csrfEl = ! isBlankToken(tableToken) ? t.table : (el.closest("[data-juneau-csrf]") || t.table);
		return t;
	}

	function jobCsrf(t) {
		const token = t.csrfEl ? (t.csrfEl.dataset.juneauCsrf ?? null) : null;
		const override = t.csrfEl?.dataset?.juneauCsrfHeader;
		return { token: token, headerName: isBlankToken(override) ? DEFAULT_CSRF_HEADER : override.trim() };
	}

	/**
	 * Substitutes `{id}` (and only `{id}`) in a job URL template with the encoded row id: `{url}` or `{refuse,
	 * reason}`.  A row-less call has no id, so its template must carry no token at all.
	 */
	function substituteJobUrl(template, rowId) {
		if (isBlankToken(template)) return { refuse: true, reason: "no-endpoint" };
		const t = String(template);
		if (hasResidualToken(t.replaceAll('{id}', ''))) return { refuse: true, reason: "unresolved-endpoint" };
		if (t.includes("{id}") && isBlankToken(rowId)) return { refuse: true, reason: "empty-substitution" };
		const url = substituteDetailUrl(t, rowId == null ? "" : rowId);
		if (! url || hasDotDotSegment(url) || ! isSameOriginUrl(url)) return { refuse: true, reason: "unsafe-endpoint" };
		return { url: url };
	}

	/** POSTs the key endpoint and checks its answer (contract, action, row, non-blank key). */
	function requestJobKey(url, action, rowId, csrf, signal) {
		if (signal?.aborted) return Promise.reject(abortError());
		const headers = { "Content-Type": "application/json", "Accept": "application/json" };
		headers[csrf.headerName] = csrf.token;
		const init = { method: "POST", headers: headers, body: "{}", credentials: "same-origin" };
		if (signal) init.signal = signal;
		return fetch(url, init).then(function (resp) {
			if (signal?.aborted) throw abortError();
			if (! resp || resp.ok === false) throw jobKeyError(fmt("'%s' answered %s", url, resp?.status ?? 0));
			return readBodyText(resp);
		}).then(function (text) {
			if (signal?.aborted) throw abortError();
			const o = parseJsonSafe(text);
			if (! o || typeof o !== "object") throw jobKeyError(fmt("'%s' did not answer a JSON object", url));
			if (o.contractVersion !== "1") throw jobKeyError(fmt("contractVersion '%s' is not '1'", o.contractVersion));
			if (o.action !== action) throw jobKeyError(fmt("action '%s' is not '%s'", o.action, action));
			if (rowId != null && o.targetId !== rowId) throw jobKeyError(fmt("targetId '%s' is not this row's id", o.targetId));
			if (typeof o.idempotencyKey !== "string" || o.idempotencyKey.trim() === "") throw jobKeyError("no idempotencyKey");
			return o.idempotencyKey;
		});
	}

	/**
	 * `JuneauViews.jobs.run`: see the views docs ("Row jobs").  Guards run synchronously, before any I/O: the row
	 * resolves, the registry has no entry for it (one is registered now, as pending), the URLs substitute, and a CSRF
	 * token exists.  Then the key (given, cached or fetched), the submit, and the settle: a job pointer streams through
	 * startJobStream; a typed result settles at once; anything else is an error.
	 */
	function runRowJob(spec) { // NOSONAR javascript:S3776 -- encodes the job lifecycle state machine; complexity is inherent.
		const s = spec || {};
		const hooks = s.hooks || {};
		const paint = s.paint === "none" ? "none" : "row";
		const signal = s.signal || null;
		const el = s.el;
		const trigger = s.trigger || null;
		const envelope = s.envelope === "action" ? "action" : "flat";
		const st = { settled: false, started: null, entry: null };
		let resolveDone;
		const done = new Promise(function (resolve) { resolveDone = resolve; });
		const handle = Object.freeze({
			done: done,
			cancel: function () {
				if (! st.started || ! st.host) return Promise.resolve(false);
				if (st.entry) return cancelRowJob(st.entry, st.cancelTable, st.host, st.action);
				return cancelJob(st.started, st.cancelTable, st.host, st.action, paint === "none");
			},
			get job() { return st.started; }
		});
		if (trigger) trigger.disabled = true;
		function end(state, result, error) {
			if (st.settled) return;
			st.settled = true;
			if (trigger) trigger.disabled = false;
			releaseRowJob(st.entry, st.ctx);
			const out = Object.freeze({ state: state, result: result ?? null, error: error ?? null });
			callJobHook(hooks, "onEnd", out);
			resolveDone(out);
		}
		function refuse(reason) {
			if (paint === "row" && st.host) st.host.refusal(st.action, reason);
			end("refused", null, { reason: reason });
		}
		if (typeof el?.closest !== "function") { end("error", null, { reason: "no-element" }); return handle; }

		const t = resolveJobTarget(el);
		st.ctx = t.ctx;
		st.host = jobHostFor(t.tr && ! t.refuse ? t.tr : null, t.ctx);
		const actionId = isBlankToken(s.action) ? null : String(s.action);
		const declared = actionId ? findRowActionById(t.ctx?.viewDef, actionId) : null;
		st.action = { id: actionId || "job", label: declared?.label, method: String(s.method || "POST").toUpperCase() };
		if (t.refuse) { refuse(t.refuse); return handle; }
		if (! t.tr && envelope === "action" && ! isBlankToken(s.keyUrl)) { refuse("no-row-id"); return handle; }
		if (t.tr) {
			st.entry = reserveRowJob(t.table, t.rowId, actionId, paint);
			if (! st.entry) { refuse("row-job-running"); return handle; }
			notifyPollPausedChange(t.ctx);
		}
		if (envelope === "action" && ! actionId) { refuse("no-action"); return handle; }
		const ep = substituteJobUrl(s.endpoint, t.rowId);
		if (ep.refuse) { refuse(ep.reason); return handle; }
		st.action.endpoint = ep.url;
		let keyUrl = null;
		if (s.idempotencyKey == null && ! isBlankToken(s.keyUrl)) {
			const k = substituteJobUrl(s.keyUrl, t.rowId);
			if (k.refuse) { refuse(k.reason); return handle; }
			keyUrl = k.url;
		}
		const csrf = jobCsrf(t);
		if (isBlankToken(csrf.token)) { refuse("missing-token"); return handle; }
		st.cancelTable = t.csrfEl;

		// The card stops hearing from a job whose element left the page or whose registry entry is no longer its own;
		// the job itself keeps running, and active() can reattach to it.
		function alive() {
			if (el.isConnected === false || ! isAttachedNode(el)) return false;
			// Released by this job's own settle (the stream's onResult fires after it) still counts as ours.
			const cur = st.entry ? ROW_JOBS.get(st.entry.key) : null;
			return ! cur || cur === st.entry;
		}
		function liveHook(name) { return function (arg) { if (alive()) callJobHook(hooks, name, arg); }; }
		let cacheKey = null;
		if (keyUrl) {
			const entryKey = st.entry ? st.entry.key : "";
			cacheKey = entryKey + "\u0000" + st.action.id + "\u0000" + keyUrl;
		}

		Promise.resolve().then(function () {
			if (signal?.aborted) throw abortError();
			if (s.idempotencyKey != null) return String(s.idempotencyKey);
			if (! keyUrl) return null;
			const cached = JOB_KEY_CACHE.get(cacheKey);
			if (cached) return cached;
			return requestJobKey(keyUrl, actionId, t.rowId, csrf, signal).then(function (key) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
				JOB_KEY_CACHE.set(cacheKey, key);
				return key;
			});
		}).then(function (key) {
			if (signal?.aborted) throw abortError();
			if (! alive()) { end("error", null, { reason: "detached" }); return null; }
			const fields = typeof s.fields === "function" ? s.fields() : (s.fields || {});
			let extras;
			if (envelope === "action") extras = { targetId: t.rowId ?? key, idempotencyKey: key, fields: fields };
			else extras = { ...fields, idempotencyKey: key };
			const req = buildActionRequest(st.action, csrf.token, csrf.headerName, extras, { id: t.rowId });
			if (req.refuse) { refuse(req.reason); return null; }
			const init = { method: req.method, headers: req.headers, body: req.body, credentials: "same-origin" };
			if (signal) init.signal = signal;
			return fetch(req.url, init).then(function (resp) { // NOSONAR javascript:S9381 - nested on purpose: the inner promise carries the response in scope and its outcome must settle before the outer step continues; flattening would reorder events
				if (cacheKey) JOB_KEY_CACHE.delete(cacheKey);   // the server answered: this key is spent either way
				return readBodyText(resp).then(function (text) { return { resp: resp, text: text }; });
			}, function (e) {
				// No answer: the key is kept, so a retry dedups on the server.
				if (signal?.aborted || e?.name === "AbortError") throw abortError();
				if (paint === "row") st.host.outcome({ outcome: "unknown", message: t("juneau.views.refusal.requestFailed", "the request could not be completed") });
				end("error", null, { reason: "request-failed" });
				return null;
			});
		}).then(function (answered) {
			if (! answered || st.settled) return;
			const resp = answered.resp;
			const ok = resp?.ok !== false;
			const started = ok ? parseJobStarted(answered.text) : null;
			if (started) {
				st.started = started;
				if (st.entry) startRowJob(st.entry, started);
				const streamHooks = {
					onStart: liveHook("onStart"),
					onProgress: liveHook("onProgress"),
					onResult: liveHook("onResult"),
					onEnd: function (x) { end(x.state, x.result, x.error); }
				};
				startJobStream(started, st.action, t.tr ? t.table : t.csrfEl, t.tr, t.ctx,
					{ hooks: streamHooks, paint: paint, fromStart: true, tolerateReconnect: true, signal: signal, entry: st.entry });
				return;
			}
			const result = parseActionResult(answered.text);
			if (result) {
				callJobHook(hooks, "onResult", result);
				if (paint === "row") finishJobFromResult(st.action, t.table, st.host, t.ctx, result);
				end(jobStateOf(result), result, null);
				return;
			}
			const status = resp?.status ?? 0;
			if (paint === "row") st.host.outcome({ outcome: "unknown" });
			end("error", null, { reason: ok ? "no-result" : "http:" + status, status: status });
		}).catch(function (e) {
			if (e?.name === "AbortError") end("error", null, { reason: "aborted" });
			else end("error", null, { reason: e?.message === "E-JS-109" ? "key-refused" : "request-failed", code: e?.message });
		});
		return handle;
	}

	NS.jobs = Object.freeze({
		run: runRowJob,
		/** The checked key for `el`'s row from `keyUrl` (`{id}` substituted): `Promise<string>`, E-JS-109 on a bad answer. */
		fetchKey: function (opts) {
			const o = opts || {};
			if (typeof o.el?.closest !== "function") return Promise.reject(new Error("E-JS-109"));
			const t = resolveJobTarget(o.el);
			if (t.refuse || ! t.tr) return Promise.reject(jobKeyError("the element is not inside a view table row"));
			const k = substituteJobUrl(o.keyUrl, t.rowId);
			if (k.refuse) return Promise.reject(jobKeyError(fmt("keyUrl refused (%s)", k.reason)));
			const csrf = jobCsrf(t);
			if (isBlankToken(csrf.token)) return Promise.reject(jobKeyError("no CSRF token"));
			return requestJobKey(k.url, o.action, t.rowId, csrf, o.signal || null);
		},
		/** The running job's ref for `el`'s row and `action` (null when none, or when it is still pending). */
		active: function (el, action) {
			if (typeof el?.closest !== "function") return null;
			const t = resolveJobTarget(el);
			if (t.refuse || ! t.tr) return null;
			const e = ROW_JOBS.get(rowJobKey(t.table, t.rowId));
			if (e?.state !== "running" || ! e.started) return null;
			if (action != null && e.action !== action) return null;
			return e.started;
		},
		/**
		 * Cancels the running job on `el`'s row (filtered by `action` as in `active`): `Promise<boolean>`, true once the
		 * cancel POST was answered ok.  Takes no URL or token; sends to the URL the server returned when the job started,
		 * with the row's CSRF token.  Resolves false with no I/O for no row, no running entry, an action mismatch, a
		 * pending entry, or a blank token / missing or untrusted cancel URL.  The outcome still arrives on the stream.
		 */
		cancel: function (el, action) {
			if (typeof el?.closest !== "function") return Promise.resolve(false);
			const tg = resolveJobTarget(el);
			if (tg.refuse || ! tg.tr) return Promise.resolve(false);
			const e = ROW_JOBS.get(rowJobKey(tg.table, tg.rowId));
			if (e?.state !== "running") return Promise.resolve(false);
			if (action != null && e.action !== action) return Promise.resolve(false);
			return cancelRowJob(e, tg.csrfEl, jobHostFor(tg.tr, tg.ctx), { id: e.action || "job", label: t("juneau.views.cancel", "Cancel") });
		},
		/**
		 * For a job on `el`'s row and `action` that is still pending (key fetch or submit), a `Promise` of its ref once
		 * it starts, or of null when it ends first; null when no such job is pending.
		 */
		pending: function (el, action) {
			if (typeof el?.closest !== "function") return null;
			const t = resolveJobTarget(el);
			if (t.refuse || ! t.tr) return null;
			const e = ROW_JOBS.get(rowJobKey(t.table, t.rowId));
			if (e?.state !== "pending") return null;
			if (action != null && e.action !== action) return null;
			return e.ready;
		}
	});

	// ==================================================================================================================
	// Keyboard shortcut registry.  ONE document keydown listener (bound on first registration) dispatches to the
	// registered entries.  It never fires for an event that something nearer already handled (defaultPrevented: the
	// table grid calls preventDefault for the keys it owns), for composition or key repeat, for a text-entry target
	// (unless the entry opts in and its key carries a modifier), or while a modal layer other than the palette is open
	// (unless the entry opts in).  First registration wins a key; a second claimant is refused with one console.warn.
	// ==================================================================================================================

	/** The registered shortcut entries, in registration order. */
	const SHORTCUTS = [];
	let _shortcutsBound = false;

	function shortcutsIsMac() {
		if (typeof navigator === "undefined" || ! navigator) return false;
		const p = navigator.userAgentData?.platform || navigator.platform || "";
		return /mac|iphone|ipad/i.test(String(p));
	}

	/** True for a single printable character that is not a letter or digit (where Shift only produces the character). */
	function isShiftProducedChar(key) {
		return key.length === 1 && ! /[\p{L}\p{N}]/u.test(key);
	}

	/** Joins a modifier set and a key into the canonical string; modifiers are always in alt, ctrl, meta, shift order. */
	function shortcutCanon(mods, key) {
		const out = [];
		for (const m of ["alt", "ctrl", "meta", "shift"])
			if (mods.has(m) && ! (m === "shift" && isShiftProducedChar(key))) out.push(m);
		out.push(key);
		return out.join("+");
	}

	/**
	 * Normalizes a key spec ("mod+k", "Ctrl+Shift+P", "/", "?") to its canonical string, or null for an invalid spec.
	 * {@code mod} is Meta on macOS and Ctrl elsewhere.  The key is lowercased; {@code esc} and {@code space} are aliases.
	 */
	function normalizeShortcutKey(spec) {
		if (typeof spec !== "string" || ! spec.length) return null;
		const mods = new Set();
		// A trailing "+" is the plus key itself ("ctrl++"); otherwise the last "+" splits modifiers from the key.
		const plus = spec === "+" || spec.endsWith("++");
		const cut = plus ? spec.length - 1 : spec.lastIndexOf("+");
		let key = plus ? "+" : spec.slice(cut + 1);
		if (cut > 0) {
			for (const raw of spec.slice(0, plus ? cut - 1 : cut).split("+")) {
				const m = raw.trim().toLowerCase();
				if (m === "mod") mods.add(shortcutsIsMac() ? "meta" : "ctrl");
				else if (m === "ctrl" || m === "control") mods.add("ctrl");
				else if (m === "alt" || m === "option") mods.add("alt");
				else if (m === "meta" || m === "cmd" || m === "command") mods.add("meta");
				else if (m === "shift") mods.add("shift");
				else return null;
			}
		}
		key = key.trim().toLowerCase();
		if (key === "esc") key = "escape";
		else if (key === "space") key = " ";
		if (! key.length) return null;
		return shortcutCanon(mods, key);
	}

	/** The canonical string of a keydown event, in the same form as {@link normalizeShortcutKey}. */
	function shortcutKeyOfEvent(e) {
		if (typeof e?.key !== "string" || ! e.key.length) return null;
		const mods = new Set();
		if (e.altKey) mods.add("alt");
		if (e.ctrlKey) mods.add("ctrl");
		if (e.metaKey) mods.add("meta");
		if (e.shiftKey) mods.add("shift");
		return shortcutCanon(mods, e.key.toLowerCase());
	}

	function isTextEntryTarget(el) {
		if (! el) return false;
		const tag = String(el.tagName || "").toLowerCase();
		return tag === "input" || tag === "textarea" || tag === "select" || el.isContentEditable === true;
	}

	/** True when a modal layer other than the palette is on the shared layer stack. */
	function modalLayerBlocksShortcuts() {
		for (const layer of popupLayerStack)
			if (layer.trapFocus && layer.kind !== "palette") return true;
		return false;
	}

	function onShortcutKeydown(e) {
		if (e.defaultPrevented || e.isComposing || e.repeat) return;
		const key = shortcutKeyOfEvent(e);
		if (key === null) return;
		const hasModifier = !! (e.ctrlKey || e.altKey || e.metaKey);
		const inText = isTextEntryTarget(e.target);
		const modal = modalLayerBlocksShortcuts();
		for (const entry of SHORTCUTS) {
			if (! entry.canon.includes(key)) continue;
			if (inText && ! (entry.allowInInput && hasModifier)) continue;
			if (modal && ! entry.allowInLayer) continue;
			if (entry.when) {
				let ok = true;
				try { ok = entry.when(); } catch (err) { ok = false; } // NOSONAR javascript:S2486 -- a throwing gate means "not now"
				if (! ok) continue;
			}
			let handled = true;
			try { handled = entry.run(e) !== false; } catch (err) { console.warn("juneau shortcut '" + entry.id + "' failed", err); } // NOSONAR javascript:S2486 -- one failing entry must not break the page's keyboard
			if (! handled) continue;
			e.preventDefault();
			return;
		}
	}

	function bindShortcutListener() {
		if (_shortcutsBound) return;
		if (typeof document === "undefined" || typeof document.addEventListener !== "function") return;
		_shortcutsBound = true;
		document.addEventListener("keydown", onShortcutKeydown);
	}

	function unregisterShortcut(id) {
		const i = SHORTCUTS.findIndex(function (s) { return s.id === id; });
		if (i < 0) return false;
		SHORTCUTS.splice(i, 1);
		return true;
	}

	function registerShortcut(def) {
		if (typeof def?.id !== "string" || ! def.id.length || typeof def.run !== "function") throw new Error("E-JS-138");
		const raw = Array.isArray(def.keys) ? def.keys.slice() : [def.keys];
		const canon = raw.map(normalizeShortcutKey);
		if (! canon.length || canon.includes(null)) throw new Error("E-JS-138");
		unregisterShortcut(def.id);
		for (const other of SHORTCUTS) {
			const clash = canon.find(function (k) { return other.canon.includes(k); });
			if (clash !== undefined) {
				console.warn("juneau shortcut '" + def.id + "' not registered: key '" + clash + "' already belongs to '" + other.id + "'");
				return false;
			}
		}
		SHORTCUTS.push({
			id: def.id, keys: raw, canon: canon, descriptionKey: def.descriptionKey || null,
			allowInInput: def.allowInInput === true, allowInLayer: def.allowInLayer === true,
			when: typeof def.when === "function" ? def.when : null, run: def.run
		});
		bindShortcutListener();
		return true;
	}

	NS.shortcuts = Object.freeze({
		/**
		 * Registers a shortcut: {@code {id, keys, descriptionKey, allowInInput, allowInLayer, when, run}}.  Registering an
		 * id again replaces that entry.  Returns false (and warns once) when a key already belongs to another entry;
		 * throws {@code E-JS-138} for a missing id, a missing {@code run} or an unparseable key.
		 */
		register: registerShortcut,
		/** Removes the entry with this id; true if one was removed. */
		unregister: unregisterShortcut,
		/** The entries as {@code [{id, keys, descriptionKey}]}, in registration order. */
		list: function () {
			return SHORTCUTS.map(function (s) { return { id: s.id, keys: s.keys.slice(), descriptionKey: s.descriptionKey }; });
		}
	});

	// ------------------------------------------------------------------------------------------------
	// Command palette
	// ------------------------------------------------------------------------------------------------

	const PALETTE_RECENT_KEY = "juneau.palette.recent";
	const PALETTE_RECENT_MAX = 8;
	const PALETTE_LOCAL_MAX = 8;
	const PALETTE_DEBOUNCE_MS = 200;
	const PALETTE_SEARCHING_MS = 300;
	const PALETTE_ANNOUNCE_MS = 400;
	const PALETTE_COMMANDS = new Map();
	let paletteState = null;
	let paletteIdSeq = 0;
	let paletteFetchImpl = function (url, signal) {
		return fetch(url, { headers: { Accept: "application/json" }, credentials: "same-origin", signal: signal })
			.then(function (r) { if (! r.ok) throw new Error("E-JS-139: search failed " + r.status); return r.json(); });
	};
	let paletteNavigateImpl = function (href) { window.location.assign(href); };

	/**
	 * Ranks a row against a query: 0 title prefix, 1 word prefix in the title, 2 title contains, 3 subtitle contains;
	 * -1 when nothing matches.  An empty query ranks everything 0.  Matches the order the server applies to records.
	 */
	function paletteRank(title, subtitle, q) {
		const needle = String(q || "").trim().toLowerCase();
		if (! needle) return 0;
		const ti = String(title || "").toLowerCase();
		if (ti.startsWith(needle)) return 0;
		if (ti.split(/[^\p{L}\p{N}]+/u).some(function (w) { return w.startsWith(needle); })) return 1;
		if (ti.includes(needle)) return 2;
		return String(subtitle || "").toLowerCase().includes(needle) ? 3 : -1;
	}

	/** A same-origin relative path: no scheme, no protocol-relative form, no backslash or control character. */
	function paletteSafeNav(href, requireSlash) {
		if (typeof href !== "string" || ! href) return false;
		if (href.startsWith("//") || href.includes("\\")) return false;
		if (/[\u0000-\u001f\u007f]/.test(href)) return false;
		if (/^[A-Za-z][A-Za-z0-9+.-]*:/.test(href)) return false;
		return ! requireSlash || href.startsWith("/");
	}

	/** Flattens the contract's {@code nav} tree to {@code [{title, subtitle, href}]}; the subtitle is the parent chain. */
	function paletteNavEntries(nav) {
		const out = [];
		(function walk(nodes, parents) {
			if (! Array.isArray(nodes)) return;
			nodes.forEach(function (n) {
				if (! n || typeof n.label !== "string") return;
				if (typeof n.href === "string" && paletteSafeNav(n.href)) {
					out.push({ type: "nav", title: n.label, subtitle: parents.join(" / "), href: n.href });
				}
				walk(n.children, parents.concat([n.label]));
			});
		})(nav, []);
		return out;
	}

	function paletteRecentRead() {
		try {
			const raw = window.sessionStorage?.getItem(PALETTE_RECENT_KEY);
			const arr = raw ? JSON.parse(raw) : [];
			return (Array.isArray(arr) ? arr : []).filter(function (e) {
				return e && typeof e.title === "string" && paletteSafeNav(e.href);
			}).slice(0, PALETTE_RECENT_MAX);
		} catch (e) { return []; } // NOSONAR javascript:S2486 -- storage may be blocked; recents are optional
	}

	function paletteRecentAdd(item) {
		if (! item?.href || ! paletteSafeNav(item.href)) return;
		const next = [{ type: item.type === "record" ? "record" : "nav", title: item.title, subtitle: item.subtitle || "", href: item.href }]
			.concat(paletteRecentRead().filter(function (e) { return e.href !== item.href; })).slice(0, PALETTE_RECENT_MAX);
		try { window.sessionStorage?.setItem(PALETTE_RECENT_KEY, JSON.stringify(next)); } catch (e) { /* ignore */ } // NOSONAR javascript:S2486 -- storage may be blocked; recents are optional
	}

	/** Reads {@code header.search} from the contract island; null when the page has none or it is unusable. */
	function paletteContract() {
		try {
			const node = document.getElementById("juneau-page");
			return node ? JSON.parse(node.textContent || "null") : null;
		} catch (e) { return null; } // NOSONAR javascript:S2486 -- a missing or malformed island means no config
	}

	/** Keeps an integer in 1..10, else the default. */
	function clamp(v, d) { return Number.isInteger(v) && v >= 1 && v <= 10 ? v : d; }

	function paletteConfig(contract) {
		const s = (contract === undefined ? paletteContract() : contract)?.header?.search;
		if (! s || ! paletteSafeNav(s.endpoint, true)) return null;
		return { endpoint: s.endpoint, minChars: clamp(s.minChars, 2), limit: clamp(s.limit, 5) };
	}

	function paletteRecordsUrl(cfg, q) {
		return cfg.endpoint + (cfg.endpoint.includes("?") ? "&" : "?") + "q=" + encodeURIComponent(q) + "&limit=" + cfg.limit;
	}

	/** Validates the server's {@code {groups:[...]}} and returns only well-formed groups and hits. */
	function paletteParseGroups(json) {
		const out = [];
		if (! Array.isArray(json?.groups)) return out;
		json.groups.forEach(function (g) {
			if (! g || typeof g.id !== "string" || typeof g.label !== "string") return;
			const hits = [];
			(Array.isArray(g.hits) ? g.hits : []).forEach(function (h) {
				if (h && typeof h.id === "string" && typeof h.title === "string" && paletteSafeNav(h.href, true)) {
					hits.push({ type: "record", title: h.title, subtitle: typeof h.subtitle === "string" ? h.subtitle : "", href: h.href });
				}
			});
			out.push({ id: g.id, label: g.label, hits: hits, more: g.more === true, error: g.error === true });
		});
		return out;
	}

	function paletteLocalGroup(items, q) {
		const ranked = [];
		items.forEach(function (it, i) {
			const r = paletteRank(it.title, it.subtitle, q);
			if (r >= 0) ranked.push({ it: it, r: r, i: i });
		});
		ranked.sort(function (a, b) { return a.r - b.r || a.i - b.i; });
		return ranked.slice(0, PALETTE_LOCAL_MAX).map(function (x) { return x.it; });
	}

	/**
	 * Builds the visible groups for a model {@code {query, nav, actions, recent, records}} in the order Recent, Go to,
	 * Actions, Records.  An empty query shows Recent, or the first Go to entries when there are none.
	 */
	function paletteBuildGroups(model) {
		const q = String(model.query || "").trim();
		const groups = [];
		if (! q) {
			if (model.recent.length) groups.push({ id: "recent", label: t("juneau.palette.group.recent", "Recent"), items: model.recent.slice(0, PALETTE_RECENT_MAX) });
			else if (model.nav.length) groups.push({ id: "goto", label: t("juneau.palette.group.goto", "Go to"), items: model.nav.slice(0, PALETTE_LOCAL_MAX) });
			return groups;
		}
		const nav = paletteLocalGroup(model.nav, q);
		if (nav.length) groups.push({ id: "goto", label: t("juneau.palette.group.goto", "Go to"), items: nav });
		const act = paletteLocalGroup(model.actions, q);
		if (act.length) groups.push({ id: "actions", label: t("juneau.palette.group.actions", "Actions"), items: act });
		(model.records || []).forEach(function (g) {
			if (g.hits.length || g.error) groups.push({ id: "rec-" + g.id, label: g.label, items: g.hits, more: g.more, error: g.error });
		});
		return groups;
	}

	function paletteRegisterCommand(def) {
		const title = def && (typeof def.title === "string" ? def.title : null);
		const titleKey = def && typeof def.titleKey === "string" ? def.titleKey : null;
		if (! def || typeof def.id !== "string" || ! def.id || typeof def.run !== "function" || (! title && ! titleKey)) {
			throw new Error("E-JS-140: palette command needs id, run and title or titleKey");
		}
		PALETTE_COMMANDS.set(def.id, { id: def.id, title: title, titleKey: titleKey, when: typeof def.when === "function" ? def.when : null, run: def.run });
		return true;
	}

	/** Actions available now: enabled, visible ribbon buttons that are not toggles, then registered commands. */
	function paletteActionEntries() {
		const out = [];
		const seen = new Set();
		Array.prototype.forEach.call(document.querySelectorAll(".juneau-view-ribbon-btn[data-juneau-ribbon-id]"), function (btn) {
			if (btn.disabled || btn.hidden || btn.getAttribute("aria-disabled") === "true" || btn.hasAttribute("aria-pressed")) return;
			if (btn.closest("[hidden]")) return;
			const title = (btn.getAttribute("aria-label") || btn.dataset?.jcTip || btn.textContent || "").trim();
			if (! title || seen.has(title)) return;
			seen.add(title);
			out.push({ type: "action", title: title, subtitle: "", run: function () { btn.click(); } });
		});
		PALETTE_COMMANDS.forEach(function (c) {
			let ok = true;
			if (c.when) { try { ok = c.when() !== false; } catch (e) { ok = false; } } // NOSONAR javascript:S2486 -- a throwing gate hides the command
			if (! ok) return;
			const title = c.titleKey ? t(c.titleKey, c.title || c.id) : c.title;
			if (seen.has(title)) return;
			seen.add(title);
			out.push({ type: "action", title: title, subtitle: "", run: c.run });
		});
		return out;
	}

	function pe(tag, cls, text) {
		const e = document.createElement(tag);
		if (cls) e.className = cls;
		if (text != null) e.textContent = text;
		return e;
	}

	function paletteAbort(st) {
		if (st.abort) { try { st.abort.abort(); } catch (e) { /* ignore */ } st.abort = null; } // NOSONAR javascript:S2486 -- abort is best-effort
		st.seq++;
	}

	function paletteClearTimers(st) {
		clearTimeout(st.timers.debounce);
		clearTimeout(st.timers.searching);
		clearTimeout(st.timers.announce);
	}

	function paletteScheduleRecords(st) {
		clearTimeout(st.timers.debounce);
		clearTimeout(st.timers.searching);
		paletteAbort(st);
		const q = st.query.trim();
		st.searching = false;
		if (! st.cfg || q.length < st.cfg.minChars) { st.records = { status: "idle", groups: [] }; return; }
		st.records = { status: "wait", groups: [] };
		st.timers.debounce = setTimeout(function () { paletteFetchRecords(st, q); }, PALETTE_DEBOUNCE_MS);
	}

	function paletteFetchRecords(st, q) {
		if (paletteState !== st) return;
		const seq = ++st.seq;
		st.records = { status: "loading", groups: [] };
		st.timers.searching = setTimeout(function () {
			if (paletteState === st && seq === st.seq && st.records.status === "loading") { st.searching = true; paletteRender(st); }
		}, PALETTE_SEARCHING_MS);
		const ac = typeof AbortController === "function" ? new AbortController() : null;
		st.abort = ac;
		let p;
		try { p = Promise.resolve(paletteFetchImpl(paletteRecordsUrl(st.cfg, q), ac ? ac.signal : undefined)); }
		catch (e) { p = Promise.reject(e); }
		p.then(function (json) {
			if (paletteState !== st || seq !== st.seq) return;
			clearTimeout(st.timers.searching);
			st.searching = false;
			st.records = { status: "ok", groups: paletteParseGroups(json) };
			paletteRender(st);
		}, function (err) {
			if (paletteState !== st || seq !== st.seq || err?.name === "AbortError") return;
			clearTimeout(st.timers.searching);
			st.searching = false;
			st.records = { status: "error", groups: [] };
			paletteRender(st);
		});
	}

	function paletteItemKey(it) { return it ? (it.type + "|" + (it.href || it.title)) : null; }

	function paletteSetActive(st, idx, scroll) {
		const prev = st.items[st.active];
		if (prev?.el) { prev.el.setAttribute("aria-selected", "false"); prev.el.classList.remove("juneau-palette-active"); }
		st.active = idx;
		const cur = st.items[idx];
		if (cur?.el) {
			cur.el.setAttribute("aria-selected", "true");
			cur.el.classList.add("juneau-palette-active");
			st.input.setAttribute("aria-activedescendant", cur.el.id);
			if (scroll && typeof cur.el.scrollIntoView === "function") cur.el.scrollIntoView({ block: "nearest" });
		} else st.input.removeAttribute("aria-activedescendant");
	}

	function paletteRender(st) {
		if (paletteState !== st) return;
		const keep = paletteItemKey(st.items[st.active]?.item);
		const groups = paletteBuildGroups({ query: st.query, nav: st.nav, actions: st.actions, recent: paletteRecentRead(), records: st.records.groups });
		const list = st.list;
		while (list.firstChild) list.firstChild.remove();
		st.items = [];
		groups.forEach(function (g, gi) {
			const grp = pe("div", "juneau-palette-group");
			grp.setAttribute("role", "group");
			const hid = "juneau-palette-grp-" + st.uid + "-" + gi;
			const label = g.label;
			const head = pe("div", "juneau-palette-group-label", label);
			head.id = hid;
			grp.setAttribute("aria-labelledby", hid);
			grp.appendChild(head);
			g.items.forEach(function (it) {
				const row = pe("div", "juneau-palette-option");
				row.id = "juneau-palette-opt-" + st.uid + "-" + st.items.length;
				row.setAttribute("role", "option");
				row.setAttribute("aria-selected", "false");
				row.appendChild(pe("span", "juneau-palette-title", it.title));
				if (it.subtitle) row.appendChild(pe("span", "juneau-palette-sub", it.subtitle));
				const entry = { item: it, el: row };
				row.addEventListener("mousemove", function () { const i = st.items.indexOf(entry); if (i >= 0 && i !== st.active) paletteSetActive(st, i, false); });
				row.addEventListener("click", function () { paletteRun(st, it); });
				grp.appendChild(row);
				st.items.push(entry);
			});
			if (g.error) grp.appendChild(pe("div", "juneau-palette-note", t("juneau.palette.unavailable", "Search is unavailable")));
			if (g.more) grp.appendChild(pe("div", "juneau-palette-note", t("juneau.palette.moreIn", "More in {label}", { label: g.label })));
			list.appendChild(grp);
		});
		const q = st.query.trim();
		const settled = st.records.status === "idle" || st.records.status === "ok" || st.records.status === "error";
		if (q && st.records.status === "error") list.appendChild(pe("div", "juneau-palette-note juneau-palette-note-error", t("juneau.palette.unavailable", "Search is unavailable")));
		if (q && st.searching && st.records.status === "loading") list.appendChild(pe("div", "juneau-palette-note", t("juneau.palette.searching", "Searching\u2026")));
		if (q && ! st.items.length && settled && st.records.status !== "error") list.appendChild(pe("div", "juneau-palette-note", t("juneau.palette.noResults", "No results")));
		let idx = -1;
		if (keep) idx = st.items.findIndex(function (e) { return paletteItemKey(e.item) === keep; });
		if (idx < 0 && st.items.length) idx = 0;
		st.active = -1;
		paletteSetActive(st, idx, false);
		// Only in the DOM while there is text to clear, so an empty palette has the input as its single tab stop.
		if (st.query && ! st.clear.parentNode) st.input.parentNode.appendChild(st.clear);
		else if (! st.query && st.clear.parentNode) st.clear.remove();
		if (q && settled) paletteAnnounce(st);
	}

	function paletteAnnounce(st) {
		clearTimeout(st.timers.announce);
		st.timers.announce = setTimeout(function () {
			if (paletteState !== st) return;
			const n = st.items.length;
			st.live.textContent = n ? tn("juneau.palette.resultsCount", n, { one: "{count} result", other: "{count} results" }) : t("juneau.palette.noResults", "No results");
		}, PALETTE_ANNOUNCE_MS);
	}

	function paletteRun(st, item) {
		if (paletteState !== st) return;
		closePalette();
		if (item.type !== "action") paletteRecentAdd(item);
		if (item.href) { paletteNavigateImpl(item.href); return; }
		try { item.run(); } catch (e) { console.warn("E-JS-141: palette action failed", e); }
	}

	function paletteMove(st, delta) {
		const n = st.items.length;
		if (! n) return;
		let base = st.active;
		if (base < 0) {
			base = delta > 0 ? -1 : 0;
		}
		paletteSetActive(st, (base + delta + n) % n, true);
	}

	function paletteOnKeydown(st, e) {
		if (e.isComposing) return;
		switch (e.key) {
			case "ArrowDown": e.preventDefault(); paletteMove(st, 1); break;
			case "ArrowUp": e.preventDefault(); paletteMove(st, -1); break;
			case "Home": if (st.items.length) { e.preventDefault(); paletteSetActive(st, 0, true); } break;
			case "End": if (st.items.length) { e.preventDefault(); paletteSetActive(st, st.items.length - 1, true); } break;
			case "Enter": {
				e.preventDefault();
				const cur = st.items[st.active];
				if (cur) paletteRun(st, cur.item);
				break;
			}
			default: break;
		}
	}

	function closePalette() {
		const st = paletteState;
		if (! st) return false;
		popLayer(st.backdrop);
		return true;
	}

	function paletteCleanup(st) {
		paletteClearTimers(st);
		paletteAbort(st);
		if (st.backdrop.parentNode) st.backdrop.remove();
		if (paletteState === st) paletteState = null;
	}

	function openPalette(opts) {
		if (paletteState || typeof document === "undefined" || ! document.body) return false;
		const contract = paletteContract();
		const uid = ++paletteIdSeq;
		const backdrop = pe("div", "juneau-view-dialog-backdrop juneau-palette-backdrop");
		const dlg = pe("div", "juneau-view-dialog juneau-palette");
		dlg.setAttribute("role", "dialog");
		dlg.setAttribute("aria-modal", "true");
		const titleId = "juneau-palette-title-" + uid;
		dlg.setAttribute("aria-labelledby", titleId);
		const title = pe("h2", "juneau-sr-only", t("juneau.palette.title", "Search and commands"));
		title.id = titleId;
		const field = pe("div", "juneau-palette-field");
		const glyph = pe("span", "juneau-palette-glyph");
		glyph.setAttribute("aria-hidden", "true");
		const markup = NS.icons?.resolveIcon?.("search");
		if (markup) glyph.innerHTML = markup; // NOSONAR -- trusted icon markup from the bundled resolver
		const listId = "juneau-palette-list-" + uid;
		const input = pe("input", "juneau-palette-input");
		input.type = "text";
		input.setAttribute("role", "combobox");
		input.setAttribute("aria-expanded", "true");
		input.setAttribute("aria-controls", listId);
		input.setAttribute("aria-autocomplete", "list");
		input.setAttribute("aria-labelledby", titleId);
		input.setAttribute("autocomplete", "off");
		input.setAttribute("spellcheck", "false");
		input.placeholder = t("juneau.palette.placeholder", "Search or type a command");
		const clear = pe("button", "juneau-palette-clear", "\u00d7");
		clear.type = "button";
		clear.setAttribute("aria-label", t("juneau.palette.clear", "Clear search"));
		field.appendChild(glyph);
		field.appendChild(input);
		const list = pe("div", "juneau-palette-list");
		list.id = listId;
		list.setAttribute("role", "listbox");
		list.setAttribute("aria-labelledby", titleId);
		const foot = pe("div", "juneau-palette-footer");
		[["\u2191\u2193", t("juneau.palette.hint.move", "to move")], ["\u21b5", t("juneau.palette.hint.open", "to open")], ["Esc", t("juneau.palette.hint.close", "to close")]].forEach(function (h) {
			const span = pe("span", "juneau-palette-hint");
			const kbd = pe("kbd", null, h[0]);
			kbd.setAttribute("dir", "ltr");
			span.appendChild(kbd);
			span.appendChild(document.createTextNode(" " + h[1]));
			foot.appendChild(span);
		});
		const live = pe("div", "juneau-sr-only");
		live.setAttribute("role", "status");
		live.setAttribute("aria-live", "polite");
		dlg.appendChild(title);
		dlg.appendChild(field);
		dlg.appendChild(list);
		dlg.appendChild(foot);
		dlg.appendChild(live);
		backdrop.appendChild(dlg);
		const st = {
			uid: uid, backdrop: backdrop, input: input, list: list, clear: clear, live: live, query: "", active: -1, items: [],
			cfg: paletteConfig(contract), nav: paletteNavEntries(contract?.nav), actions: paletteActionEntries(),
			records: { status: "idle", groups: [] }, searching: false, abort: null, seq: 0, timers: {}
		};
		paletteState = st;
		document.body.appendChild(backdrop);
		pushLayer(backdrop, {
			kind: "palette", trapFocus: true, lightDismiss: true, portal: false,
			returnFocusTo: opts?.returnFocusTo || (typeof document !== "undefined" ? document.activeElement : null),
			onDismiss: function () { paletteCleanup(st); }
		});
		backdrop.addEventListener("click", function (e) { if (e.target === backdrop) closePalette(); });
		input.addEventListener("input", function () { st.query = input.value; paletteScheduleRecords(st); paletteRender(st); });
		input.addEventListener("keydown", function (e) { paletteOnKeydown(st, e); });
		clear.addEventListener("mousedown", function (e) { e.preventDefault(); });
		clear.addEventListener("click", function () { input.value = ""; st.query = ""; paletteScheduleRecords(st); paletteRender(st); input.focus(); });
		list.addEventListener("mousedown", function (e) { e.preventDefault(); });
		paletteRender(st);
		input.focus();
		return true;
	}

	NS.shortcuts.register({
		id: "palette.open.mod", keys: "mod+k", descriptionKey: "juneau.palette.open", allowInInput: true,
		when: function () { return paletteConfig() !== null || paletteState !== null; },
		run: function () { if (! closePalette()) openPalette(); }
	});
	NS.shortcuts.register({
		id: "palette.open", keys: "/", descriptionKey: "juneau.palette.open",
		when: function () { return paletteConfig() !== null; },
		run: function () { openPalette(); }
	});

	NS.palette = Object.freeze({
		/** Opens the palette; false when it is already open. {@code opts.returnFocusTo} names the element to refocus on close. */
		open: openPalette,
		/** Closes the palette; false when it is not open. */
		close: closePalette,
		/** Registers an extra command: {@code {id, title|titleKey, when, run}}.  Replaces the entry with the same id. */
		registerCommand: paletteRegisterCommand,
		/** Removes the command with this id; true if one was removed. */
		unregisterCommand: function (id) { return PALETTE_COMMANDS.delete(id); }
	});

	Object.assign(NS.init, {
		paletteRank: paletteRank, paletteSafeNav: paletteSafeNav, paletteNavEntries: paletteNavEntries,
		paletteBuildGroups: paletteBuildGroups, paletteParseGroups: paletteParseGroups, paletteConfig: paletteConfig,
		paletteRecordsUrl: paletteRecordsUrl, paletteRecentAdd: paletteRecentAdd, paletteRecentRead: paletteRecentRead,
		paletteActionEntries: paletteActionEntries, paletteRecentKey: PALETTE_RECENT_KEY,
		setPaletteFetch: function (fn) { paletteFetchImpl = fn; },
		setPaletteNavigate: function (fn) { paletteNavigateImpl = fn; }
	});

	/**
	 * The public hook namespaces this script assigns, in one frozen list: every frozen object namespace that
	 * `juneau-views.js` itself puts on `JuneauViews` is listed here (constants such as the `*_CONTRACT_VERSION`
	 * strings, unfrozen helpers, and this array are not hook namespaces; frozen members attached by other scripts
	 * are not covered).  A consumer's coverage test iterates this instead of a hand-written list, and the hooks
	 * test fails when a frozen namespace is added or removed here without updating it.
	 */
	NS.HOOK_NAMESPACES = Object.freeze(["actions", "rowActions", "dialogs", "probeSelection", "tables", "status",
		"csrf", "rules", "details", "html", "jobs", "detail", "trend", "shortcuts", "palette"]);

	initCursorTooltip();
	if (document.readyState === "loading") {
		document.addEventListener("DOMContentLoaded", initAll);
	} else {
		initAll();
	}
})();
