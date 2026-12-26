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
 * juneau-colayout.js - dependency-free pure logic for the table column layout model: frozen column offsets, the
 * frozen-width cap, width clamping, auto-fit sizing and the responsive column priority plan.
 *
 * Nothing here touches the DOM.  The DOM binding (measuring, the colgroup, sticky offsets, the resize handles and the
 * folded row detail) lives in juneau-views.js and calls these functions, so the rules can be tested under Node
 * without a browser.  Attaches to window.JuneauViews.colayout.
 */
(function () {
	"use strict";

	const NS = window.JuneauViews = window.JuneauViews || {};

	/** The most leading cells the stylesheet can freeze. */
	const MAX_FROZEN_CELLS = 8;
	/** The largest share of the scroll region the frozen block may take. */
	const FREEZE_SHARE = 0.5;
	/** The resize floor when a column declares none. */
	const DEFAULT_MIN_WIDTH = 48;
	/** The auto-fit ceiling when a column declares no maximum. */
	const AUTOFIT_CEILING = 600;
	/** Extra room a folded column needs before it comes back, so a width on the threshold does not flicker. */
	const HYSTERESIS = 16;

	function num(v, fallback) {
		return typeof v === "number" && Number.isFinite(v) ? v : fallback;
	}

	/**
	 * Clamps a width into {@code [min, max]}.  A missing {@code min} uses the default floor; a missing {@code max} means
	 * no ceiling.  The result is a whole number of pixels.
	 */
	function clampWidth(px, min, max) {
		const lo = num(min, DEFAULT_MIN_WIDTH);
		let v = Math.round(num(px, lo));
		if (v < lo) {
			v = lo;
		}
		if (typeof max === "number" && Number.isFinite(max) && v > max) {
			v = Math.max(lo, Math.round(max));
		}
		return v;
	}

	/**
	 * The left offset of each of the first {@code count} cells: the running total of the widths before it.
	 *
	 * @param {number[]} widths Cell widths, in px, in column order.
	 * @param {number} count How many leading cells are frozen.
	 * @returns {number[]} {@code count} offsets (fewer when {@code widths} is shorter).
	 */
	function frozenOffsets(widths, count) {
		const out = [];
		let left = 0;
		const n = Math.min(Math.max(0, count | 0), widths.length);
		for (let i = 0; i < n; i++) {
			out.push(left);
			left += num(widths[i], 0);
		}
		return out;
	}

	/**
	 * The largest number of leading cells, at most {@code requested} and at most {@link #MAX_FROZEN_CELLS}, whose total
	 * width stays within the freeze share of the region.  A region of unknown size (0 or less) applies no width cap.
	 */
	function effectiveFrozen(widths, requested, regionPx) {
		const want = Math.min(Math.max(0, requested | 0), MAX_FROZEN_CELLS, widths.length);
		if (!(regionPx > 0)) {
			return want;
		}
		const cap = regionPx * FREEZE_SHARE;
		let total = 0;
		let k = 0;
		while (k < want) {
			total += num(widths[k], 0);
			if (total > cap) {
				break;
			}
			k++;
		}
		return k;
	}

	/**
	 * The priority of each column.  An explicit priority wins.  Otherwise the first column is 1 (never folds) and every
	 * later column takes its 1-based position, so the last column folds first.
	 */
	function resolvePriorities(cols) {
		return cols.map(function (c, i) {
			if (typeof c.priority === "number" && c.priority >= 1) {
				return Math.floor(c.priority);
			}
			return i === 0 ? 1 : i + 1;
		});
	}

	/**
	 * Decides which columns fold into the row detail so the rest fit the region.
	 *
	 * <p>
	 * A column may fold when it is not frozen, is not priority 1 and is not the first column.  The column with the highest
	 * priority number folds first; among equal priorities the later one folds first.  Columns folded by the previous pass
	 * return only when the region has {@link #HYSTERESIS} px to spare.
	 *
	 * @param {{key: string, priority?: number}[]} cols Data columns in display order.
	 * @param {Object<string, number>} widths Width in px by column key.
	 * @param {number} regionPx The scroll region's inline size.
	 * @param {string[]} frozenKeys Keys that never fold.
	 * @param {{reserved?: number, previous?: string[]}} [opts] {@code reserved}: width of cells that never fold (synthetic
	 *     columns); {@code previous}: the collapsed set of the last pass.
	 * @returns {{collapsed: string[]}} The folded keys, in display order.
	 */
	function collapsePlan(cols, widths, regionPx, frozenKeys, opts) {
		const o = opts || {};
		const frozen = new Set(frozenKeys || []);
		const prios = resolvePriorities(cols);
		const info = cols.map(function (c, i) {
			return { key: c.key, index: i, priority: prios[i], width: num(widths[c.key], 0),
				eligible: i > 0 && prios[i] > 1 && !frozen.has(c.key) };
		});
		if (!(regionPx > 0)) {
			return { collapsed: [] };
		}
		const folded = new Set((o.previous || []).filter(function (k) {
			return info.some(function (x) { return x.key === k && x.eligible; });
		}));
		let total = num(o.reserved, 0);
		info.forEach(function (x) { if (!folded.has(x.key)) total += x.width; });
		// Return the most important folded columns first, and only with room to spare.
		const back = info.filter(function (x) { return folded.has(x.key); }).sort(function (a, b) {
			return a.priority - b.priority || a.index - b.index;
		});
		for (const x of back) {
			if (total + x.width + HYSTERESIS > regionPx) {
				break;
			}
			folded.delete(x.key);
			total += x.width;
		}
		// Fold the least important until the rest fit.
		const order = info.filter(function (x) { return x.eligible && !folded.has(x.key); }).sort(function (a, b) {
			return b.priority - a.priority || b.index - a.index;
		});
		for (const x of order) {
			if (total <= regionPx) {
				break;
			}
			folded.add(x.key);
			total -= x.width;
		}
		return { collapsed: info.filter(function (x) { return folded.has(x.key); }).map(function (x) { return x.key; }) };
	}

	/**
	 * The width an auto-fit gives a column: the widest content, clamped to the column's bounds and, with no maximum, to
	 * {@link #AUTOFIT_CEILING}.
	 */
	function autoFitWidth(contentPx, min, max) {
		const ceiling = typeof max === "number" && Number.isFinite(max) ? max : AUTOFIT_CEILING;
		return clampWidth(Math.min(num(contentPx, 0), ceiling), min, ceiling);
	}

	/**
	 * The new width after a keyboard resize step.  Left and Right are logical: in a right-to-left document Left grows.
	 *
	 * @returns {number|null} The new clamped width, or null for a key that does not resize.
	 */
	function keyboardWidth(key, shift, rtl, current, min, max) {
		if (key === "Home") {
			return clampWidth(0, min, max);
		}
		if (key !== "ArrowLeft" && key !== "ArrowRight") {
			return null;
		}
		const step = shift ? 32 : 8;
		const grow = (key === "ArrowRight") !== !!rtl;
		return clampWidth(current + (grow ? step : -step), min, max);
	}

	NS.colayout = Object.freeze({
		MAX_FROZEN_CELLS: MAX_FROZEN_CELLS,
		FREEZE_SHARE: FREEZE_SHARE,
		DEFAULT_MIN_WIDTH: DEFAULT_MIN_WIDTH,
		AUTOFIT_CEILING: AUTOFIT_CEILING,
		HYSTERESIS: HYSTERESIS,
		frozenOffsets: frozenOffsets,
		effectiveFrozen: effectiveFrozen,
		resolvePriorities: resolvePriorities,
		collapsePlan: collapsePlan,
		clampWidth: clampWidth,
		autoFitWidth: autoFitWidth,
		keyboardWidth: keyboardWidth
	});
})();
