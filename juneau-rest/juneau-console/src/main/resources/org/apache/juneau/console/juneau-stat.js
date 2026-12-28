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
 * juneau-stat.js - the stat card (type "stat"): one KPI value with an optional sparkline and a delta against a prior
 * value.  It paints through the same function as the quick-stats trend tile (JuneauViews.trend.paint), so a card and
 * a tile built from the same data cannot differ.  Bad data shows a fail-closed message instead of a half-built tile.
 *
 * Spec:  { type: "stat", id, title?, src?, value?, series? (numbers, nulls or { t, v }), prior? (null = no prior),
 *          polarity? ("higher" | "lower" | "neutral"), sparkline?, text?, tone? }
 * With a src, the fetched JSON object is merged over the spec on render and on every refresh.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });
	var JC = window.JuneauConsole;
	var NS = window.JuneauViews;
	if (JC && typeof JC.cardTypes === "function" && JC.cardTypes().indexOf("stat") >= 0) return;   // loaded twice
	var cards = window.JuneauConsoleCards = window.JuneauConsoleCards || [];
	if (Array.isArray(cards) && cards.some(function (e) { return e && e[0] === "stat"; })) return;   // loaded twice, before the shell drained it (afterwards the queue is the shell's push-only handle)

	var POLARITIES = ["higher", "lower", "neutral"];
	var MAX_POINTS = 200;

	// The reason a stat spec cannot be drawn, or null.  The server checks the same rules; src data skips that check.
	function problem(item) {
		if (item.polarity != null && POLARITIES.indexOf(item.polarity) < 0) return "Stat card: unknown polarity.";
		if (item.series != null && !Array.isArray(item.series)) return "Stat card: series must be an array.";
		if (item.series && item.series.length > MAX_POINTS) return "Stat card: series is longer than " + MAX_POINTS + " points.";
		if (item.value != null && !(typeof item.value === "number" && Number.isFinite(item.value))) return "Stat card: value must be a number.";
		return null;
	}

	class StatCard extends ((NS && NS.model && NS.model.Card) || (JC && JC.Card) || class {}) { // NOSONAR javascript:S2094 - placeholder base until the shell supplies Card
		static lateBase = true;   // the shell puts the Card base under this class if it loaded first

		render() {
			this._paint(this.spec || {});
			return this._load();
		}

		refresh() { return this._load(); }

		_load() {
			var self = this;
			var src = this.spec && this.spec.src;
			if (typeof src !== "string" || src === "") return undefined;
			return Promise.resolve(this.fetchJson(src)).then(function (data) {
				if (data && typeof data === "object" && !Array.isArray(data)) self._paint(Object.assign({}, self.spec, data));
				else self._fail(new Error("Stat card: the source did not return an object."));
			}).catch(function (e) { // NOSONAR javascript:S2486 -- a failed load shows the fail-closed message
				self._fail(e);
			});
		}

		_paint(item) {
			var views = window.JuneauViews;
			var why = problem(item);
			if (!why && !(views && views.trend && window.JuneauSvg)) why = "Stat card needs the views and svg toolkit packs.";
			if (why) {
				this._fail(new Error(why));
				return;
			}
			var label = item.label != null ? item.label : (item.title != null ? item.title : this.spec.id);
			this.el.textContent = "";
			this.el.appendChild(views.trend.paint(Object.assign({}, item, { id: this.spec.id, label: label }), undefined));
		}

		_fail(e) {
			var box = (this.el.ownerDocument || document).createElement("div");
			box.className = "jc-card-error";
			box.setAttribute("role", "alert");
			box.textContent = e && e.message ? e.message : t("juneau.stat.failed", "Stat card failed.");
			this.el.textContent = "";
			this.el.appendChild(box);
		}
	}

	cards.push(["stat", StatCard]);
})();
