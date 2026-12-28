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
 * juneau-connection.js - the header connection-status chip and the per-card stale markers.  It is added to a page
 * that declares at least one bridge, unless the page opts out with PageSpec.connectionStatus(false).
 *
 * All DOM is built with createElement, textContent and setAttribute.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = (window.JuneauConsole = window.JuneauConsole || {});
	if (NS.connection) return;

	const GRACE_MS = 1500;
	const TICK_MS = 1000;

	const doc = window.document;
	const contractFn = NS.contract;
	const contract = typeof contractFn === "function" ? contractFn.call(NS) : null;
	const bus = window.JuneauViews && window.JuneauViews.bus;
	const bridgeDefs = contract && Array.isArray(contract.bridges) ? contract.bridges.filter(function (b) { return b && typeof b.id === "string"; }) : [];

	/** Bridge states in the order they rank: a higher rank wins the chip. */
	const RANK = { live: 0, connecting: 1, reconnecting: 2, offline: 3 };

	function rankOf(state) {
		if (state === "open") return "live";
		if (state === "failed" || state === "closed") return "offline";
		if (state === "reconnecting") return "reconnecting";
		return "connecting";
	}

	function el(tag, cls, text) {
		const n = doc.createElement(tag);
		if (cls) n.className = cls;
		if (text != null) n.textContent = text;
		return n;
	}

	function pad(n) { return n < 10 ? "0" + n : String(n); }

	function clockText(ms) {
		const d = new Date(ms);
		return pad(d.getHours()) + ":" + pad(d.getMinutes());
	}

	if (!contract || contract.connectionStatus === false || !bus || bridgeDefs.length === 0) {
		NS.connection = Object.freeze({ _internals: {} });
		return;
	}

	const timers = function () { return bus.config.timers; };
	const mountedAt = timers().now();

	/** id -> {frame, at, seenOpen, since}: the last bridge frame, when it arrived, and when the bridge first went non-open. */
	const states = Object.create(null);
	for (const b of bridgeDefs) states[b.id] = { frame: null, at: mountedAt, seenOpen: false, since: null };

	let chip = null, detail = null, strip = null, built = null;
	let tickTimer = null, graceTimer = null;

	function stateOf(id) { return states[id].frame ? states[id].frame.state : "connecting"; }

	function overall() {
		let best = "live";
		for (const b of bridgeDefs) {
			const r = rankOf(stateOf(b.id));
			if (RANK[r] > RANK[best]) best = r;
		}
		return best;
	}

	function retryAll() {
		for (const b of bridgeDefs)
			if (stateOf(b.id) !== "open" && typeof bus.retryBridge === "function") bus.retryBridge(b.id);
	}

	function findHost() {
		let actions = doc.querySelector(".jc-header-actions");
		if (actions) return { parent: actions, ref: null, strip: false };
		const header = doc.querySelector(".jc-header");
		if (header) {
			actions = el("div", "jc-header-actions");
			header.appendChild(actions);
			return { parent: actions, ref: null, strip: false };
		}
		const anchor = doc.querySelector(".jc-nav") || doc.querySelector(".jc-main");
		if (anchor && anchor.parentNode) return { parent: anchor.parentNode, ref: anchor, strip: true };
		return null;
	}

	function ensureHost() {
		if (chip || strip) return true;
		const host = findHost();
		if (!host) return false;
		detail = el("span", "jc-conn-detail");
		detail.id = "jc-conn-detail";
		if (host.strip) {
			strip = el("div", "jc-conn-strip");
			strip.setAttribute("role", "status");
			host.parent.insertBefore(strip, host.ref);
			host.parent.insertBefore(detail, host.ref);
		} else {
			chip = el("span", "jc-conn");
			chip.setAttribute("role", "status");
			chip.setAttribute("aria-describedby", detail.id);
			host.parent.insertBefore(chip, host.ref);
			host.parent.insertBefore(detail, host.ref);
		}
		return true;
	}

	function remainingSeconds() {
		let soonest = null;
		for (const b of bridgeDefs) {
			const s = states[b.id];
			if (!s.frame || s.frame.state !== "reconnecting" || typeof s.frame.nextRetryMs !== "number") continue;
			const left = s.at + s.frame.nextRetryMs - timers().now();
			if (soonest === null || left < soonest) soonest = left;
		}
		return soonest === null ? null : Math.max(0, Math.ceil(soonest / 1000));
	}

	function summary() {
		return bridgeDefs.map(function (b) { return b.id + ": " + stateOf(b.id); }).join("; ");
	}

	function paint(node, base, rank, countdown) {
		const key = rank;
		if (built !== key || !node.firstChild) {
			node.replaceChildren();
			node.className = base + " " + base + "--" + rank;
			if (rank === "live") node.appendChild(el("span", base + "-label", t("juneau.connection.live", "Live")));
			else if (rank === "connecting") node.appendChild(el("span", base + "-label", t("juneau.connection.connecting", "Connecting")));
			else if (rank === "reconnecting") {
				node.appendChild(el("span", base + "-label", t("juneau.connection.reconnectingIn", "Reconnecting in") + " "));
				const n = el("span", base + "-count", countdown + "s");
				n.setAttribute("aria-hidden", "true");
				node.appendChild(n);
			} else {
				node.appendChild(el("span", base + "-label", t("juneau.connection.offline", "Offline")));
				const btn = el("button", "jc-conn-retry", t("juneau.connection.retry", "Retry"));
				btn.setAttribute("type", "button");
				btn.setAttribute("aria-label", t("juneau.connection.retryConnection", "Retry connection"));
				btn.addEventListener("click", retryAll);
				node.appendChild(btn);
			}
			built = key;
		} else if (rank === "reconnecting") {
			const n = node.querySelector("." + base + "-count");
			if (n) n.textContent = countdown + "s";
		}
	}

	function renderStale() {
		const topicsOf = function (card) {
			const out = ["cmd:" + card.id];
			for (const s of (Array.isArray(card.subscribes) ? card.subscribes : []))
				if (s && typeof s.topic === "string") out.push(s.topic);
			return out;
		};
		for (const card of (Array.isArray(contract.cards) ? contract.cards : [])) {
			if (!card || typeof card.id !== "string") continue;
			const host = doc.getElementById(card.id);
			if (!host || host.classList.contains("jc-card-bare")) continue;
			const topics = topicsOf(card);
			let since = null;
			for (const b of bridgeDefs) {
				const s = states[b.id];
				if (s.since === null) continue;
				const feeds = (Array.isArray(b.downstream) ? b.downstream : []).some(function (d) {
					return topics.some(function (t) { return bus.util.topicMatches(d, t); });
				});
				if (feeds && (since === null || s.since < since)) since = s.since;
			}
			let mark = host.querySelector(".jc-stale");
			if (since === null) {
				if (mark) mark.remove();
				continue;
			}
			if (!mark) {
				mark = el("div", "jc-stale");
				const title = host.querySelector(".jc-card-title");
				if (title && title.parentNode === host) host.insertBefore(mark, title.nextSibling);
				else host.insertBefore(mark, host.firstChild);
			}
			mark.textContent = t("juneau.connection.staleSince", "Stale since {time}", { time: clockText(since) });
		}
	}

	function schedule(rank) {
		if (tickTimer !== null) { timers().clearTimeout(tickTimer); tickTimer = null; }
		if (rank === "reconnecting" && !doc.hidden)
			tickTimer = timers().setTimeout(function () { tickTimer = null; render(); }, TICK_MS);
	}

	function render() {
		const rank = overall();
		const inGrace = rank === "connecting" && timers().now() - mountedAt < GRACE_MS;
		if (graceTimer !== null) { timers().clearTimeout(graceTimer); graceTimer = null; }
		if (inGrace)
			graceTimer = timers().setTimeout(function () { graceTimer = null; render(); }, GRACE_MS - (timers().now() - mountedAt));
		if (ensureHost()) {
			const countdown = rank === "reconnecting" ? (remainingSeconds() || 0) : 0;
			if (chip) {
				paint(chip, "jc-conn", rank, countdown);
				chip.hidden = inGrace || rank === "live";
				chip.setAttribute("data-jc-tip", summary());
			} else if (strip) {
				paint(strip, "jc-conn-strip", rank, countdown);
				strip.hidden = inGrace || rank === "live";
			}
			detail.textContent = summary();
		}
		renderStale();
		schedule(rank);
	}

	function onFrame(id, frame) {
		const s = states[id];
		if (!s || !frame) return;
		const now = timers().now();
		s.frame = frame;
		s.at = now;
		if (frame.state === "open") {
			s.seenOpen = true;
			s.since = null;
		} else if (s.since === null && (s.seenOpen || frame.state !== "connecting")) {
			s.since = now;
		}
		render();
	}

	for (const b of bridgeDefs)
		bus.subscribe("bridge:" + b.id, function (frame) { onFrame(b.id, frame); });
	doc.addEventListener("visibilitychange", render);
	render();

	NS.connection = Object.freeze({ _internals: { rankOf: rankOf } });
}());
