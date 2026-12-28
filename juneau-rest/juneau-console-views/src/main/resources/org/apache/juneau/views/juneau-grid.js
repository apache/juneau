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
 * juneau-grid.js - dependency-free pure logic for the table keyboard model (cell cursor movement, row range
 * extension, the primary action of a cell, and the key map as data).
 *
 * Nothing here touches the DOM.  The DOM binding (roving tabindex, ARIA, key handling) lives in juneau-views.js and
 * calls these functions, so the rules can be tested under Node without a browser.  Attaches to
 * window.JuneauViews.grid.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = window.JuneauViews = window.JuneauViews || {};

	/**
	 * The key map as data.  The shortcut overlay renders from it, filtered by {@code needs}.
	 * {@code needs} is null (always listed), "selection", "search", "paging", "detail" or "edit".
	 */
	const KEYMAP = Object.freeze([
		{ id: "move", keys: ["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"], get label() { return t("juneau.grid.move", "Move one cell"); }, needs: null },
		{ id: "rowEdge", keys: ["Home", "End"], get label() { return t("juneau.grid.rowEdge", "First or last cell of the row"); }, needs: null },
		{ id: "gridEdge", keys: ["Ctrl+Home", "Ctrl+End"], get label() { return t("juneau.grid.gridEdge", "First or last cell of the table"); }, needs: null },
		{ id: "page", keys: ["PageUp", "PageDown"], get label() { return t("juneau.grid.page", "Previous or next page"); }, needs: "paging" },
		{ id: "primary", keys: ["Enter"], get label() { return t("juneau.grid.primary", "Activate the cell"); }, needs: null },
		{ id: "sortAdd", keys: ["Shift+Enter", "Shift+Space"], get label() { return t("juneau.grid.sortAdd", "Add the column as a sort key (header)"); }, needs: null },
		{ id: "cellMode", keys: ["F2"], get label() { return t("juneau.grid.cellMode", "Work inside the cell"); }, needs: null },
		{ id: "toggleSelect", keys: ["Space"], get label() { return t("juneau.grid.toggleSelect", "Select or clear the row"); }, needs: "selection" },
		{ id: "extendSelect", keys: ["Shift+Space", "Shift+ArrowUp", "Shift+ArrowDown"], get label() { return t("juneau.grid.extendSelect", "Extend the selection"); }, needs: "selection" },
		{ id: "search", keys: ["/"], get label() { return t("juneau.grid.search", "Go to search"); }, needs: "search" },
		{ id: "help", keys: ["?"], get label() { return t("juneau.grid.help", "Show these shortcuts"); }, needs: null },
		{ id: "escape", keys: ["Escape"], get label() { return t("juneau.grid.escape", "Back to the cell"); }, needs: null }
	]);

	function clamp(n, lo, hi) {
		return n < lo ? lo : (n > hi ? hi : n);
	}

	/**
	 * Computes where a navigation key moves the cell cursor.
	 *
	 * @param {string} key The {@code KeyboardEvent.key} value.
	 * @param {{ctrl?: boolean, meta?: boolean, shift?: boolean, alt?: boolean}} mods Modifier state.
	 * @param {{r: number, c: number}} pos The current cell; row 0 is the first header row.
	 * @param {{rows: number, cols: number, headerRows?: number}} dims Total rows (headers included) and columns.
	 * @returns {{r: number, c: number, page: (string|null)}|null} The target, or null when the key is not a
	 *   navigation key (or carries a modifier that is not part of the map).
	 */
	function nextCell(key, mods, pos, dims) {
		const m = mods || {};
		if (m.alt || m.meta) {
			return null;
		}
		const rows = Math.max(0, dims.rows | 0), cols = Math.max(0, dims.cols | 0);
		const hr = Math.min(Math.max(0, (dims.headerRows == null ? 1 : dims.headerRows) | 0), rows);
		const lastR = rows - 1, lastC = cols - 1;
		if (rows === 0 || cols === 0) {
			return isNavKey(key) ? { r: 0, c: 0, page: null } : null;
		}
		const r = clamp(pos.r | 0, 0, lastR), c = clamp(pos.c | 0, 0, lastC);
		const out = function (nr, nc, page) { return { r: nr, c: nc, page: page || null }; };
		if (m.ctrl) {
			if (key === "Home") {
				return out(0, 0);
			}
			if (key === "End") {
				return out(lastR, lastC);
			}
			return null;
		}
		if (m.shift) {
			return null;
		}
		switch (key) {
			case "ArrowUp": return out(Math.max(0, r - 1), c);
			case "ArrowDown": return out(Math.min(lastR, r + 1), c);
			case "ArrowLeft": return out(r, Math.max(0, c - 1));
			case "ArrowRight": return out(r, Math.min(lastC, c + 1));
			case "Home": return out(r, 0);
			case "End": return out(r, lastC);
			case "PageUp": return out(Math.min(hr, lastR), c, "prev");
			case "PageDown": return out(Math.min(hr, lastR), c, "next");
			default: return null;
		}
	}

	function isNavKey(key) {
		return key === "ArrowUp" || key === "ArrowDown" || key === "ArrowLeft" || key === "ArrowRight"
			|| key === "Home" || key === "End" || key === "PageUp" || key === "PageDown";
	}

	/**
	 * The inclusive list of row indexes between an anchor and a target, in ascending order, whichever is larger.
	 *
	 * @param {number} anchorIdx The anchor row index.
	 * @param {number} idx The target row index.
	 * @returns {number[]} The indexes, ascending.
	 */
	function rangeBetween(anchorIdx, idx) {
		const lo = Math.min(anchorIdx, idx), hi = Math.max(anchorIdx, idx);
		const out = [];
		for (let i = lo; i <= hi; i++) {
			out.push(i);
		}
		return out;
	}

	/**
	 * Which action Enter performs on a cell.
	 *
	 * @param {{header?: boolean, kind?: string, sortable?: boolean, controls?: number, editable?: boolean,
	 *   hasDetail?: boolean, ghost?: boolean, shift?: boolean}} cell A description of the cell.  {@code kind} is
	 *   "detail", "select", "actions" or "data".
	 * @returns {string} One of "sort", "sortAdd", "detail", "select", "selectAll", "actions", "control", "edit",
	 *   "none".
	 */
	function primaryAction(cell) {
		const d = cell || {};
		if (d.ghost) {
			return "none";
		}
		if (d.header) {
			if (d.kind === "select") {
				return "selectAll";
			}
			if (d.sortable) {
				return d.shift ? "sortAdd" : "sort";
			}
			return "none";
		}
		if (d.kind === "detail") {
			return "detail";
		}
		if (d.kind === "select") {
			return "select";
		}
		if (d.kind === "actions") {
			return "actions";
		}
		if (d.controls === 1) {
			return "control";
		}
		if (d.editable) {
			return "edit";
		}
		if (d.hasDetail) {
			return "detail";
		}
		return "none";
	}

	NS.grid = {
		KEYMAP: KEYMAP,
		nextCell: nextCell,
		rangeBetween: rangeBetween,
		primaryAction: primaryAction
	};
})();
