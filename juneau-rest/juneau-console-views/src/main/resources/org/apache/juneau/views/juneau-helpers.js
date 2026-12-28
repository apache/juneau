/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with this work for additional
 * information regarding copyright ownership.  The ASF licenses this file to You under the Apache
 * License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied.  See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * juneau-helpers.js - the paint library for a `data-juneau-region` populator.
 *
 * Namespaced `JuneauViews.helpers.*`, published onto the same `window.JuneauViews` namespace
 * `juneau-views.js` and `juneau-regions.js` create.  `ctx.helpers` (juneau-regions.js's `buildCtx`) is
 * a bare pass-through of `NS.helpers`, so a populator sees this object with no wiring of its own once this
 * script has loaded.
 *
 * LOAD ORDER IS A CONTRACT, NOT A PREFERENCE (see ViewsMixin#HELPERS_JS_PATH): this file MUST load after
 * juneau-views.js (whose format copiers, renderer-slot filler and async-status painter it reuses) and after
 * juneau-regions.js (a page of purely custom regions can load the bus/primitive without the paint library).
 *
 * THIRTEEN HELPERS:
 *   fieldGrid, kvTable, button, buttonRow, text, pill, icon         - promoted (export work)
 *   jobButton                                                       - a button that runs a row job (JuneauViews.jobs)
 *   tabStrip                                                        - promoted AND WIDENED (lazy per-tab
 *                                                                     populate, fill-once, contained throws)
 *   dataPane, recordTable                                           - net-new
 *   dateRange, dropdown, filterBuilder                               - net-new controls
 *   editableField, toast                                            - net-new (editable detail leaf + error toast)
 *
 * INVARIANTS, enforced by this file's own shape as much as by the source scan:
 *   - Pure data -> DOM.  No fetch (dataPane's `load` is an author-supplied thunk; this file never
 *     constructs a URL or calls `fetch` itself), no bus, no PAGE-GLOBAL state.
 *   - The one amendment: a helper MAY hold per-instance state confined to the node it returned
 *     (tabStrip's fill-once bookkeeping; editableField's view/edit/dirty/error; fieldGrid's coordinator).
 *     That state lives in a closure captured by the returned node's event listeners - never in a
 *     module-level Map/Set/WeakMap/counter.
 *   - No HTML-string sink, ever (R16).  Every helper builds with `createElement`/`textContent`.  The one
 *     exception is `icon()`, which paints TRUSTED icon-registry sprite markup only, exactly as
 *     `resolveDetailHeaderIcon` already does in juneau-views.js.
 *   - Themable by class, not by inline style.  `fieldGrid`'s `columns` option stamps
 *     `.juneau-view-detail-fields-cols-N` (what `juneau-views.css` keys off) and also sets the CSS custom
 *     property `--juneau-view-detail-columns`.  It never writes an inline `grid-template-columns`.
 *   - The second named exception: `toast()` is the only helper that writes under `document.body`.  It finds
 *     or replaces a single `.jc-toast` via `document.querySelector`, appends that ephemeral node to
 *     `document.body`, and stores its dismiss timer on the node itself - never a module-level registry.
 */
(function () {
	"use strict";
	const t = (id, fb, p) => { const S = (typeof window !== "undefined" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };
	const subst = (s, p) => s.replace(/\{\{|\}\}|\{([A-Za-z][A-Za-z0-9]*)\}/g, (m, k) => { if (m === "{{") { return "{"; } if (m === "}}") { return "}"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === "number" ? p[k].toLocaleString("en-US") : String(p[k]); });

	const NS = window.JuneauViews = window.JuneauViews || {};

	if (!NS.init) {
		// Loud rather than a blank container: a populator that reaches for ctx.helpers before this asset
		// has loaded gets a named error at the first call, not a silent `undefined.fieldGrid is not a
		// function` three stack frames away.
		throw new Error("JuneauViews.helpers: juneau-views.js must be loaded before juneau-helpers.js.");
	}

	const I = NS.init;

	// ================================================================================================
	// SMALL SHARED UTILITIES (pure; no module-level mutable state)
	// ================================================================================================

	function clear(el) {
		if (!el) return;
		if (typeof el.replaceChildren === "function") { el.replaceChildren(); return; }
		while (el.firstChild) el.firstChild.remove();
	}

	function isPlainObject(v) {
		return v != null && typeof v === "object" && !Array.isArray(v);
	}

	function copyPlain(src) {
		const out = {};
		if (!isPlainObject(src)) return out;
		const keys = Object.keys(src);
		for (const item of keys) out[item] = src[item];
		return out;
	}

	function hasClass(el, name) {
		return (" " + (el.className || "") + " ").includes(" " + name + " ");
	}

	function setClass(el, name, on) {
		if (!el) return;
		if (on) {
			if (!hasClass(el, name)) el.className = el.className ? el.className + " " + name : name;
			return;
		}
		if (hasClass(el, name))
			el.className = (" " + el.className + " ").split(" " + name + " ").join(" ").trim();
	}

	/** Interpolates a `{key}` URL template against a flat values map, then scheme-checks the result. */
	function substituteFieldHref(template, values) {
		if (template == null) return null;
		const map = isPlainObject(values) ? values : {};
		// NOSONAR javascript:S8786 -- `[^}]+` cannot match `}`; same analysis as interpolateHref in juneau-renders.js; the template is developer-authored, never row data.
		const url = String(template).replace(/\{([^}]+)\}/g, function (m, key) { // NOSONAR javascript:S5852 -- `[^}]+` cannot match `}`, so matching is linear; template is developer-authored
			const v = Object.hasOwn(map, key) ? map[key] : undefined;
			return v == null ? "" : encodeURIComponent(String(v));
		});
		return I.isSafeDetailUrl(url) ? url : null;
	}

	function defaultEmptyNode() {
		const p = document.createElement("p");
		p.className = "juneau-view-helper-empty";
		p.textContent = t("juneau.helpers.noData", "No data.");
		return p;
	}

	/**
	 * Whether a `load`/`fetchDeclared`-style resolution counts as EMPTY: null,
	 * undefined, an array of length 0, or an object with zero own enumerable keys.  A values map that
	 * legitimately has no keys and an envelope are different things, but `dataPane`'s contract forbids the
	 * latter outright (never a `{contractVersion,fields}` envelope), so this predicate is safe as written.
	 */
	function isEmptyResolution(data) {
		if (data == null) return true;
		if (Array.isArray(data)) return data.length === 0;
		if (typeof data === "object") return Object.keys(data).length === 0;
		return false;
	}

	/** Abort reasons are DOMExceptions named "AbortError" (the behaviour this file builds against). */
	function isAbortError(err) {
		return err?.name === "AbortError";
	}

	/**
	 * Whether a rejection carries the framework's "empty" kind (a 404 is a
	 * REJECTION carrying this kind).  No declarative default has landed yet (that is the
	 * `fetchDeclared`), so there is no existing runtime convention for this to match; `dataPane`'s own
	 * contract is `err.kind === "empty"`, which an author's `load` thunk sets before rejecting (e.g. on a
	 * 404 response).  Documented here rather than assumed.
	 */
	function isEmptyKindError(err) {
		return err?.kind === "empty";
	}

	function appendAll(el, nodeOrNodes) {
		if (nodeOrNodes == null) return;
		if (Array.isArray(nodeOrNodes)) {
			for (const item of nodeOrNodes) appendAll(el, item);
			return;
		}
		el.appendChild(nodeOrNodes);
	}

	// ================================================================================================
	// text / pill / icon - leaf nodes
	// ================================================================================================

	function text(value) {
		return document.createTextNode(value == null ? "" : String(value));
	}

	// Closed tone vocabulary for this helper: the status-tone subset shared with the `pill` renderer's `meta.tone`
	// (juneau-renders.js: info/success/warning/error/neutral), so one tone name is one colour across the toolkit.
	const PILL_TONES = { success: 1, warning: 1, error: 1, neutral: 1 };

	function pill(value, tone) {
		const span = document.createElement("span");
		span.className = "juneau-view-helper-pill";
		const dot = document.createElement("span");
		dot.className = "juneau-view-helper-pill-dot" + (tone && Object.hasOwn(PILL_TONES, tone) ? " juneau-view-helper-pill-dot--" + tone : "");
		dot.setAttribute("aria-hidden", "true");
		const label = document.createElement("span");
		label.className = "juneau-view-helper-pill-label";
		label.textContent = value == null ? "" : String(value);
		span.appendChild(dot);
		span.appendChild(label);
		return span;
	}

	function icon(name) {
		const span = document.createElement("span");
		span.className = "juneau-view-helper-icon";
		span.setAttribute("aria-hidden", "true");
		const icons = window.JuneauViews?.icons;
		const markup = icons && typeof icons.resolveIcon === "function" ? icons.resolveIcon(name) : null;
		if (!markup) { span.hidden = true; return span; }
		span.innerHTML = markup; // trusted icon-registry sprite markup only - never user data
		return span;
	}

	// ================================================================================================
	// button / buttonRow
	// ================================================================================================

	function button(spec) {
		spec = spec || {};
		const appearance = spec.appearance;
		if (appearance != null && appearance !== "" && appearance !== "chrome" && appearance !== "icon")
			throw new TypeError("JuneauViews.helpers: button(spec) appearance must be \"icon\" or \"chrome\" (or omitted).");
		const btn = document.createElement("button");
		btn.type = "button";
		btn.className = "juneau-view-helper-btn"
			+ (spec.tone ? " juneau-view-helper-btn--" + spec.tone : "")
			+ (appearance === "icon" ? " juneau-view-helper-btn--icon" : "");
		if (spec.id != null) btn.id = spec.id;
		const canClick = typeof spec.onClick === "function" && !spec.disabled;
		btn.disabled = !canClick;
		if (!canClick) btn.setAttribute("aria-disabled", "true");
		if (spec.icon) btn.appendChild(icon(spec.icon));
		const label = document.createElement("span");
		label.className = "juneau-view-helper-btn-label";
		label.textContent = spec.label == null ? "" : String(spec.label);
		btn.appendChild(label);
		if (canClick) btn.addEventListener("click", function (e) { spec.onClick(e); });
		return btn;
	}

	function buttonRow(specs) {
		if (!Array.isArray(specs))
			throw new TypeError("JuneauViews.helpers: buttonRow(specs) requires specs to be an array.");
		const row = document.createElement("div");
		row.className = "juneau-view-helper-btn-row";
		row.setAttribute("role", "group");
		for (const item of specs) row.appendChild(button(item));
		return row;
	}

	/**
	 * A button that runs a row-bound job through `JuneauViews.jobs.run` with this button as both `el` and `trigger`,
	 * so the button is disabled until the job ends and resolves its row like the job-log region does.  `spec` is a
	 * `jobs.run` spec plus `label` and `appearance`; `spec.fields` may be an object or a `() => object` read at click.
	 * `JuneauViews.jobs` is looked up at click, so load order does not matter; when it is absent the click logs
	 * E-JS-111 and sends nothing.  The key lifecycle (fetch on first need, reuse until the server answers) is the
	 * jobs runtime's; this helper keeps no state of its own.
	 */
	function jobButton(spec) {
		spec = spec || {};
		const btn = button({
			label: spec.label,
			appearance: spec.appearance,
			tone: spec.tone,
			icon: spec.icon,
			onClick: function () {
				const jobs = window.JuneauViews?.jobs;
				if (typeof jobs?.run !== "function") {
					console.error("[juneau-helpers] E-JS-111: jobButton needs JuneauViews.jobs (juneau-views.js); nothing was sent.");
					return;
				}
				const run = { ...spec, el: btn, trigger: btn };
				delete run.label;
				delete run.appearance;
				delete run.tone;
				delete run.icon;
				jobs.run(run);
			}
		});
		btn.classList.add("juneau-view-helper-job-btn");
		return btn;
	}

	function buildFieldActionBar(actionsSpec, fieldData, onAction) {
		const items = Array.isArray(actionsSpec) ? actionsSpec : [];
		const bar = document.createElement("div");
		bar.className = "juneau-view-helper-field-actions";
		bar.setAttribute("role", "group");
		for (const itemsEntry of items) {
			const a = itemsEntry;
			bar.appendChild(button({
				id: a.id,
				label: a.label,
				appearance: a.appearance,
				onClick: typeof onAction === "function" ? function (id) { return function () { onAction(id, fieldData); }; }(a.id) : null
			}));
		}
		return bar;
	}

	// ================================================================================================
	// toast(message, opts) - the only helper that writes under document.body.  One ephemeral `.jc-toast`
	// node, found by class query and reused rather than stacked.  Dismiss timer lives on the node.
	// ================================================================================================

	function toast(message, opts) {
		opts = opts || {};
		const tone = opts.tone === "error" || opts.tone === "success" || opts.tone === "info" ? opts.tone : "info";
		const timeoutMs = opts.timeoutMs == null ? 4000 : Number(opts.timeoutMs);
		const text = message == null ? "" : String(message);
		if (!document.body) return;

		let node = document.querySelector(".jc-toast");
		if (!node) {
			node = document.createElement("div");
			node.addEventListener("click", function () { dismissToast(node); });
			node.addEventListener("keydown", function (e) {
				if (e.key === "Escape" || e.key === "Esc") dismissToast(node);
			});
		}
		let toneClass = " is-info";
		if (tone === "error") toneClass = " is-error";
		else if (tone === "success") toneClass = " is-success";
		node.className = "jc-toast" + toneClass;
		node.setAttribute("role", tone === "error" ? "alert" : "status");
		node.textContent = text;
		if (!node.parentNode) document.body.appendChild(node);
		if (node._jcToastTimer) clearTimeout(node._jcToastTimer);
		if (timeoutMs > 0) {
			node._jcToastTimer = setTimeout(function () { dismissToast(node); }, timeoutMs);
		}
	}

	function dismissToast(node) {
		if (!node) return;
		if (node._jcToastTimer) {
			clearTimeout(node._jcToastTimer);
			node._jcToastTimer = null;
		}
		node.remove();
	}

	function saveErrorMessage(err) {
		if (err != null && typeof err === "object" && typeof err.message === "string" && err.message)
			return err.message;
		if (err == null) return t("juneau.helpers.saveFailed", "Save failed.");
		return String(err);
	}

	function selectOptionLabel(options, value) {
		if (!Array.isArray(options)) return value == null ? "" : String(value);
		for (const option of options) {
			if (String(option.value) === String(value))
				return option.label != null ? String(option.label) : String(option.value);
		}
		return value == null ? "" : String(value);
	}

	// ================================================================================================
	// editableField(opts) - one Detail Subview value as view-or-edit.  UI state lives in this closure.
	// Persistence is the consumer's `onSave` thunk; this helper never fetches.
	// ================================================================================================

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function editableField(opts) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent
		opts = opts || {};
		if (typeof opts.onSave !== "function")
			throw new TypeError("JuneauViews.helpers: editableField(opts) requires opts.onSave to be a function.");
		const type = opts.type == null || opts.type === "" ? "text" : String(opts.type);
		if (type !== "text" && type !== "select" && type !== "checkbox")
			throw new TypeError("JuneauViews.helpers: editableField(opts) unknown type '" + type + "'.");
		if (type === "select" && (!Array.isArray(opts.options) || opts.options.length === 0))
			throw new TypeError("JuneauViews.helpers: editableField(opts) type 'select' requires a non-empty options array.");

		const options = opts.options;
		const multiline = type === "text" && !!opts.multiline;
		const persist = type !== "checkbox" && opts.persist === "explicit" ? "explicit" : "blur";
		const onSave = opts.onSave;
		const label = opts.label == null ? "" : String(opts.label);
		const name = opts.name == null ? "" : String(opts.name);
		const disabled = !!opts.disabled;
		let displayValue = opts.displayValue != null ? String(opts.displayValue) : null;
		let committed = !!opts.value;
		if (type !== "checkbox") committed = opts.value == null ? "" : String(opts.value);

		const root = document.createElement("div");
		root.className = "jc-editable-field";
		const errorId = "jc-editable-field-error-" + Math.random().toString(36).slice(2, 10); // NOSONAR javascript:S2245 -- non-crypto instance id, not a security token.
		let mode = "view";
		let control = null;
		let pencil = null;
		let errorEl = null;
		let saveBtn = null;
		let cancelBtn = null;
		let valueAtOpen = committed;
		let errorText = "";
		let saveGen = 0;
		let inFlight = null;

		function swallow(p) { // NOSONAR javascript:S7721 -- must stay nested: in-flight save bookkeeping is per-field closure state.
			if (p && typeof p.then === "function") p.then(function () {}, function () {});
			return p;
		}

		function viewLabel() {
			if (displayValue != null) return displayValue;
			if (type === "select") return selectOptionLabel(options, committed);
			return committed == null ? "" : String(committed);
		}

		function readControl() { // NOSONAR javascript:S3800 -- returns the control value (boolean for checkbox, string otherwise); callers normalise
			if (!control) return committed;
			if (type === "checkbox") return !!control.checked;
			return control.value == null ? "" : String(control.value);
		}

		function isDirty() {
			const cur = readControl();
			if (type === "checkbox") return !!cur !== !!valueAtOpen;
			return String(cur) !== String(valueAtOpen);
		}

		function clearError() {
			errorText = "";
			setClass(root, "is-error", false);
			errorEl?.remove();
			errorEl = null;
			if (control) {
				control.removeAttribute("aria-invalid");
				control.removeAttribute("aria-describedby");
			}
		}

		function showError(msg) {
			errorText = msg;
			setClass(root, "is-error", true);
			if (!errorEl) {
				errorEl = document.createElement("div");
				errorEl.className = "jc-editable-field-error";
				errorEl.id = errorId;
				errorEl.setAttribute("role", "alert");
				root.appendChild(errorEl);
			}
			errorEl.textContent = msg;
			if (control) {
				control.setAttribute("aria-invalid", "true");
				control.setAttribute("aria-describedby", errorId);
			}
		}

		function setSaving(on) {
			if (on) {
				mode = "saving";
				setClass(root, "is-saving", true);
				root.setAttribute("aria-busy", "true");
				if (control) control.disabled = true;
				if (saveBtn) saveBtn.disabled = true;
				if (cancelBtn) cancelBtn.disabled = true;
				return;
			}
			setClass(root, "is-saving", false);
			root.removeAttribute("aria-busy");
			if (control) control.disabled = !!disabled;
			if (saveBtn) saveBtn.disabled = false;
			if (cancelBtn) cancelBtn.disabled = false;
			if (mode === "saving") mode = type === "checkbox" ? "view" : "edit";
		}

		function applySaved(submitted, result) { // NOSONAR javascript:S3800 -- returns the control value (boolean for checkbox, string otherwise); callers normalise
			if (result == null) return type === "checkbox" ? !!submitted : String(submitted);
			if (type === "checkbox") return !!result;
			return String(result);
		}

		function startSave(next) {
			if (inFlight) return inFlight;
			saveGen++;
			const gen = saveGen;
			setSaving(true);
			inFlight = Promise.resolve()
				.then(function () { return onSave(next); })
				.then(function (result) {
					if (gen !== saveGen) return;
					inFlight = null;
					committed = applySaved(next, result);
					displayValue = null;
					clearError();
					if (type === "checkbox") {
						setSaving(false);
						mode = "view";
						control.checked = committed;
						if (control.focus) control.focus();
						return;
					}
					mode = "view";
					renderView();
					if (pencil?.focus) pencil.focus();
				}, function (err) {
					if (gen !== saveGen) throw err;
					inFlight = null;
					const msg = saveErrorMessage(err);
					toast(msg, { tone: "error" });
					if (type === "checkbox") {
						control.checked = committed;
						setSaving(false);
						mode = "view";
						showError(msg);
						if (control.focus) control.focus();
						throw err;
					}
					setSaving(false);
					mode = "edit";
					showError(msg);
					if (control?.focus) control.focus();
					throw err;
				});
			return inFlight;
		}

		function requestSaveFromControl() {
			if (mode === "saving") return inFlight || Promise.resolve();
			if (mode !== "edit") return Promise.resolve();
			if (!isDirty()) {
				cancelEdit();
				return Promise.resolve();
			}
			return startSave(readControl());
		}

		function cancelEdit() {
			if (type === "checkbox") return;
			if (mode === "saving") return;
			saveGen++;
			inFlight = null;
			clearError();
			mode = "view";
			renderView();
			if (pencil?.focus) pencil.focus();
		}

		function onControlKeydown(e) {
			if (mode === "saving") return;
			const key = e.key;
			if (key === "Escape" || key === "Esc") {
				if (e.preventDefault) e.preventDefault();
				cancelEdit();
				return;
			}
			if (key !== "Enter") return;
			if (!control || control.tagName === "TEXTAREA" || control.tagName === "SELECT") return;
			if (e.preventDefault) e.preventDefault();
			swallow(requestSaveFromControl());
		}

		function onControlInput() {
			if (errorText) clearError();
		}

		function buildTextOrSelect(value) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent
			let el;
			if (type === "select") {
				el = document.createElement("select");
				for (const optionsEntry of options) {
					const o = optionsEntry;
					const opt = document.createElement("option");
					opt.value = o.value == null ? "" : String(o.value);
					opt.textContent = o.label != null ? String(o.label) : String(o.value);
					el.appendChild(opt);
				}
				el.value = value == null ? "" : String(value);
			} else if (multiline) {
				el = document.createElement("textarea");
				el.value = value == null ? "" : String(value);
			} else {
				el = document.createElement("input");
				el.type = "text";
				el.value = value == null ? "" : String(value);
			}
			el.className = "jc-editable-field-input";
			el.setAttribute("aria-label", label);
			if (name) el.name = name;
			el.addEventListener("keydown", onControlKeydown);
			el.addEventListener("input", onControlInput);
			el.addEventListener("change", onControlInput);
			return el;
		}

		function enterEdit() {
			if (type === "checkbox" || disabled) return;
			if (mode === "edit" || mode === "saving") return;
			valueAtOpen = committed;
			mode = "edit";
			renderEdit();
			if (control?.focus) control.focus();
		}

		function renderView() {
			clear(root);
			control = null;
			errorEl = null;
			saveBtn = null;
			cancelBtn = null;
			setClass(root, "is-editing", false);
			setClass(root, "is-saving", false);
			setClass(root, "is-error", false);
			root.removeAttribute("aria-busy");

			const view = document.createElement("div");
			view.className = "jc-editable-field-view";
			const valueNode = document.createElement("span");
			if (typeof opts.paintView === "function") opts.paintView(valueNode, committed);
			else valueNode.textContent = viewLabel();
			view.appendChild(valueNode);

			pencil = document.createElement("button");
			pencil.type = "button";
			pencil.className = "jc-editable-field-pencil";
			pencil.setAttribute("aria-label", t("juneau.helpers.editLabel", "Edit {label}", { label: label }));
			pencil.title = t("juneau.helpers.editLabel", "Edit {label}", { label: label });
			pencil.disabled = !!disabled;
			pencil.appendChild(icon("edit"));
			pencil.addEventListener("click", function (e) {
				if (e?.preventDefault) e.preventDefault();
				if (disabled) return;
				if (typeof opts.onRequestOpen === "function") swallow(opts.onRequestOpen(root));
				else enterEdit();
			});
			view.appendChild(pencil);
			root.appendChild(view);
		}

		function renderEdit() {
			clear(root);
			errorEl = null;
			setClass(root, "is-editing", true);
			setClass(root, "is-saving", false);
			setClass(root, "is-error", false);
			root.removeAttribute("aria-busy");

			control = buildTextOrSelect(committed);
			root.appendChild(control);

			if (persist === "explicit") {
				const actions = document.createElement("div");
				actions.className = "jc-editable-field-explicit-actions";
				saveBtn = button({ label: t("juneau.helpers.save", "Save"), onClick: function () { swallow(requestSaveFromControl()); } });
				cancelBtn = button({ label: t("juneau.helpers.cancel", "Cancel"), onClick: function () { cancelEdit(); } });
				actions.appendChild(saveBtn);
				actions.appendChild(cancelBtn);
				root.appendChild(actions);
			} else {
				saveBtn = null;
				cancelBtn = null;
			}
		}

		function renderCheckbox() {
			control = document.createElement("input");
			control.type = "checkbox";
			control.className = "jc-editable-field-input";
			control.checked = committed;
			control.disabled = !!disabled;
			control.setAttribute("aria-label", label);
			if (name) control.name = name;
			control.addEventListener("change", function () {
				if (disabled || mode === "saving") {
					control.checked = committed;
					return;
				}
				if (errorText) clearError();
				valueAtOpen = committed;
				swallow(startSave(!!control.checked));
			});
			root.appendChild(control);
		}

		root.addEventListener("focusout", function (e) {
			if (persist !== "blur" || type === "checkbox") return;
			if (mode !== "edit") return;
			const rel = e?.relatedTarget;
			if (rel && root.contains(rel)) return;
			swallow(requestSaveFromControl());
		});

		root._jcEditable = {
			requestOpen: function () { enterEdit(); },
			requestCommitOrCancel: function () {
				if (type === "checkbox") return inFlight || Promise.resolve();
				if (mode === "view") return Promise.resolve();
				if (mode === "saving") return inFlight || Promise.resolve();
				return requestSaveFromControl();
			}
		};

		if (type === "checkbox") renderCheckbox();
		else renderView();
		return root;
	}

	// ================================================================================================
	// kvTable(pairs, opts) - an ad-hoc two-column table.  `pairs` accepts an array of [k,v] tuples, an
	// array of {key,value} objects, or a plain object map (own-enumerable insertion order).  Nothing
	// else - a loud argument error rather than the silent-empty-paint defect this was minted to close.
	// ================================================================================================

	function normalizePairs(pairs) {
		if (Array.isArray(pairs)) {
			return pairs.map(function (item) {
				if (Array.isArray(item) && item.length === 2) return [item[0], item[1]];
				if (isPlainObject(item) && Object.hasOwn(item, "key")) return [item.key, item.value];
				throw new TypeError("JuneauViews.helpers: kvTable(pairs, opts) - each array entry must be a "
					+ "[key, value] tuple or a {key, value} object.");
			});
		}
		if (isPlainObject(pairs)) return Object.keys(pairs).map(function (k) { return [k, pairs[k]]; });
		throw new TypeError("JuneauViews.helpers: kvTable(pairs, opts) requires an array of pairs or a plain object map.");
	}

	function kvTable(pairs, opts) {
		opts = opts || {};
		const rows = normalizePairs(pairs);
		const table = document.createElement("table");
		table.className = "juneau-view-helper-kv-table";
		if (opts.caption) {
			const caption = document.createElement("caption");
			caption.textContent = opts.caption;
			table.appendChild(caption);
		}
		const tbody = document.createElement("tbody");
		for (const rowsEntry of rows) {
			const tr = document.createElement("tr");
			const th = document.createElement("th");
			th.scope = "row";
			th.textContent = rowsEntry[0] == null ? "" : String(rowsEntry[0]);
			const td = document.createElement("td");
			td.textContent = I.scalarFieldValue(rowsEntry[1]);
			tr.appendChild(th);
			tr.appendChild(td);
			tbody.appendChild(tr);
		}
		table.appendChild(tbody);
		return table;
	}

	// ================================================================================================
	// fieldGrid(fields, opts) - the catalog+values join.  `fields` is PROVENANCE-AGNOSTIC: a
	// projected declarative catalog and an author-declared JS literal (row-detail) are the same
	// shape and this function does not know or care which it was handed.
	// ================================================================================================

	/**
	 * Resolves `field.render` with an optional PER-CALL override (`opts.renderers`), then paints through
	 * the SAME `fillRenderSlot` copier `paintDetailFieldSlot` uses today - so an overridden renderer gets
	 * the identical never-innerHTML sanitize-and-copy discipline as a globally-registered one, rather than
	 * a second, helper-local implementation of it.
	 *
	 * Implementation detail (a judgment call, not a specified rule):
	 * `fillRenderSlot` always resolves against the GLOBAL renderer registry and takes no resolver
	 * parameter, so a per-call override is applied by temporarily registering it under the same id via the
	 * existing public `NS.registerRenderer`/`NS.resolveRenderer` pair, then restoring whatever was there
	 * (or an inert `{}` stub when nothing was) in a `finally`.  This is synchronous and non-reentrant-safe
	 * for the ordinary case (a renderer's own `display` never itself calls back into `fieldGrid`), reuses
	 * only already-exported functions, and never assigns a `NS.*` member from this file - the swap is
	 * restored before this call returns, so no page-global state survives past a single fill.
	 */
	function fillRenderSlotWithOverride(slot, value, renderId, meta, href, values, renderers) {
		const override = renderers && Object.hasOwn(renderers, renderId) ? renderers[renderId] : null;
		if (!override) {
			I.fillRenderSlot(slot, value, renderId, meta, href, values);
			return;
		}
		const prior = NS.resolveRenderer(renderId);
		NS.registerRenderer(renderId, override);
		try {
			I.fillRenderSlot(slot, value, renderId, meta, href, values);
		} finally {
			NS.registerRenderer(renderId, prior);
		}
	}

	function paintFieldValue(slot, field, values, renderers) {
		const scalar = I.scalarFieldValue(Object.hasOwn(values, field.data) ? values[field.data] : undefined);
		if (field.render) {
			const renderHref = field.href ? substituteFieldHref(field.href, values) : null;
			fillRenderSlotWithOverride(slot, scalar, field.render, field.renderMeta || null, renderHref, values, renderers);
			return scalar;
		}
		if (field.format === "markdown") I.fillMarkdownSlot(slot, scalar);
		else if (field.format === "sanitizedHtml") I.fillSanitizedHtmlSlot(slot, scalar);
		else slot.textContent = scalar;
		return scalar;
	}

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function fieldGrid(fields, opts) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent
		if (!Array.isArray(fields))
			throw new TypeError("JuneauViews.helpers: fieldGrid(fields, opts) requires fields to be an array of field descriptions.");
		opts = opts || {};
		const values = isPlainObject(opts.values) ? opts.values : {};

		let anyEditable = false;
		let fi;
		for (fi = 0; fi < fields.length; fi++) {
			if (!isPlainObject(fields[fi]) || fields[fi].data == null)
				throw new TypeError("JuneauViews.helpers: fieldGrid(fields, opts) - field " + fi + " requires a `data` key.");
			if (fields[fi].editable) anyEditable = true;
		}
		if (anyEditable && typeof opts.onFieldSave !== "function")
			throw new TypeError("JuneauViews.helpers: fieldGrid(fields, opts) requires opts.onFieldSave when a field is editable.");

		const gridValues = anyEditable ? copyPlain(values) : values;
		const editableLeaves = [];

		function openEditable(leaf) {
			const pending = [];
			for (const editableLeave of editableLeaves) {
				const other = editableLeave;
				if (other === leaf) continue;
				if (!hasClass(other, "is-editing") && !hasClass(other, "is-saving")) continue;
				pending.push(other._jcEditable.requestCommitOrCancel());
			}
			if (pending.length === 0) {
				leaf._jcEditable.requestOpen();
				return Promise.resolve();
			}
			return Promise.all(pending).then(function () { leaf._jcEditable.requestOpen(); });
		}

		function paintViewSlot(slot, field, map) {
			clear(slot);
			paintFieldValue(slot, field, map, opts.renderers);
			if (!field.render && field.href) {
				const url = substituteFieldHref(field.href, map);
				if (url) {
					const a = document.createElement("a");
					a.href = url;
					while (slot.firstChild) a.appendChild(slot.firstChild);
					slot.appendChild(a);
				}
			}
		}

		const grid = document.createElement("dl");
		grid.className = "juneau-view-detail-fields juneau-view-detail-fields-inline juneau-view-helper-field-grid";
		if (opts.columns != null) {
			const n = Number(opts.columns);
			if (n >= 1 && n === Math.floor(n)) {
				grid.className += " juneau-view-detail-fields-cols-" + n;
				grid.style.setProperty("--juneau-view-detail-columns", String(n));
			}
		}

		for (const fieldsEntry of fields) {
			const field = fieldsEntry;
			// visibleWhen: tested against the values map plus the page facts under `facts`; presentation only.
			if (field.visibleWhen && typeof NS.rules?.testRow === "function" && !NS.rules.testRow(field.visibleWhen, values)) continue;

			const item = document.createElement("div");
			item.className = "juneau-view-detail-field" + (field.span ? " juneau-view-detail-field-span-" + field.span : "");

			const title = document.createElement("div");
			title.className = "juneau-view-detail-field-title";
			title.textContent = field.label != null ? field.label : field.data;
			item.appendChild(title);

			const valueWrap = document.createElement("dd");
			valueWrap.className = "juneau-view-detail-field-value";

			const slot = document.createElement("span");
			slot.className = "juneau-view-detail-field-value-slot";
			slot.setAttribute("data-juneau-field", field.data); // NOSONAR javascript:S7761 -- querySelector pins literal data-juneau-field

			if (field.editable) {
				const fieldType = field.type || "text";
				const emptyValue = fieldType === "checkbox" ? false : "";
				const raw = Object.hasOwn(gridValues, field.data) ? gridValues[field.data] : emptyValue;
				const leafOpts = {
					value: raw,
					type: fieldType,
					multiline: !!field.multiline,
					options: field.options,
					persist: field.persist || opts.persist || "blur",
					label: field.label != null ? field.label : String(field.data),
					onSave: (function (f) {
						return function (next) { return opts.onFieldSave(f.data, next, f); };
					})(field),
					onRequestOpen: function (leafNode) { return openEditable(leafNode); }
				};
				if (field.render || field.format || field.href) {
					leafOpts.paintView = (function (f) {
						return function (viewSlot, v) {
							gridValues[f.data] = v;
							paintViewSlot(viewSlot, f, gridValues);
						};
					})(field);
				}
				const leaf = editableField(leafOpts);
				slot.appendChild(leaf);
				editableLeaves.push(leaf);
				valueWrap.appendChild(slot);
			} else {
				paintFieldValue(slot, field, gridValues, opts.renderers);

				let valueNode = slot;
				if (!field.render && field.href) {
					const url = substituteFieldHref(field.href, gridValues);
					if (url) {
						const a = document.createElement("a");
						a.href = url;
						a.appendChild(slot);
						valueNode = a;
					}
				}
				valueWrap.appendChild(valueNode);
			}

			if (field.actions) valueWrap.appendChild(buildFieldActionBar(field.actions, field.data, opts.onAction));

			item.appendChild(valueWrap);
			grid.appendChild(item);
		}
		return grid;
	}

	// ================================================================================================
	// recordTable(catalog, rows, opts) - STATIC, READ-ONLY.  Not a DataTable.
	//
	// Scope: the design flags a per-row `actions` extension ("routed to
	// opts.onAction") as an OPEN fork - "that fork is open and should be confirmed before build."  This
	// build does NOT implement it: doing so would mean presuming an answer to a question the design
	// itself says is still open, rather than a documented, test-normative call.  v1 ships catalog+rows
	// rendering, the empty state, and `opts.caption`; `actions`/`onAction` are left for whichever child
	// picks it up once it is confirmed.
	// ================================================================================================

	function recordTable(catalog, rows, opts) { // NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent
		if (!Array.isArray(catalog))
			throw new TypeError("JuneauViews.helpers: recordTable(catalog, rows, opts) requires catalog to be an array.");
		if (!Array.isArray(rows))
			throw new TypeError("JuneauViews.helpers: recordTable(catalog, rows, opts) requires rows to be an array.");
		opts = opts || {};

		if (rows.length === 0) return typeof opts.empty === "function" ? opts.empty() : defaultEmptyNode();

		const columns = catalog.filter(function (f) { return !f.span; });

		const table = document.createElement("table");
		table.className = "juneau-view-helper-record-table";
		if (opts.caption) {
			const caption = document.createElement("caption");
			caption.textContent = opts.caption;
			table.appendChild(caption);
		}

		const thead = document.createElement("thead");
		const headRow = document.createElement("tr");
		for (const column of columns) {
			const th = document.createElement("th");
			th.scope = "col";
			th.textContent = column.label != null ? column.label : column.data;
			headRow.appendChild(th);
		}
		thead.appendChild(headRow);
		table.appendChild(thead);

		const tbody = document.createElement("tbody");
		for (const rowsEntry of rows) {
			const rowValues = isPlainObject(rowsEntry) ? rowsEntry : {};
			const tr = document.createElement("tr");
			for (const field of columns) {
				const td = document.createElement("td");
				paintFieldValue(td, field, rowValues, null);
				if (!field.render && field.href) {
					const url = substituteFieldHref(field.href, rowValues);
					if (url) {
						const a = document.createElement("a");
						a.href = url;
						while (td.firstChild) a.appendChild(td.firstChild);
						td.appendChild(a);
					}
				}
				tr.appendChild(td);
			}
			tbody.appendChild(tr);
		}
		table.appendChild(tbody);
		return table;
	}

	// ================================================================================================
	// dataPane(spec) - the fetch -> status -> paint algorithm, factored out of the descriptor
	// Returns a `populate` function: fn(paneEl, tabCtx) -> Promise<void>.
	// ================================================================================================

	function dataPane(spec) {
		if (!spec || typeof spec.load !== "function")
			throw new TypeError("JuneauViews.helpers: dataPane(spec) requires spec.load to be a function.");
		if (typeof spec.render !== "function")
			throw new TypeError("JuneauViews.helpers: dataPane(spec) requires spec.render to be a function.");

		return function (paneEl, tabCtx) {
			clear(paneEl);
			if (typeof spec.loading === "function") appendAll(paneEl, spec.loading());
			else I.renderAsyncStatus(paneEl, "loading");

			return Promise.resolve()
				.then(function () { return spec.load(tabCtx); })
				.then(
					function (data) {
						clear(paneEl);
						if (isEmptyResolution(data)) { appendAll(paneEl, typeof spec.empty === "function" ? spec.empty() : defaultEmptyNode()); return; }
						appendAll(paneEl, spec.render(data, tabCtx));
					},
					function (err) {
						if (isAbortError(err)) return; // silent: the row collapsed, nothing failed - paint nothing further
						clear(paneEl);
						if (isEmptyKindError(err)) { appendAll(paneEl, typeof spec.empty === "function" ? spec.empty() : defaultEmptyNode()); return; }
						if (typeof spec.error === "function") appendAll(paneEl, spec.error(err));
						else I.renderAsyncStatus(paneEl, "error", err?.message ? String(err.message) : t("juneau.helpers.somethingWentWrong", "Something went wrong."));
					}
				);
			// Never touches the REGION's own status: a pane is
			// not a region, and this function's whole DOM footprint is `paneEl` and nothing above it.
		};
	}

	// ================================================================================================
	// tabStrip(tabs, opts) - PROMOTED AND WIDENED.  ONE node returned: the strip plus its pane
	// container.  Backward-compatible: `tabStrip([{id,label,pane}])` with no opts is unchanged.
	// ================================================================================================

	function validateTabs(tabs, panesOn) {
		if (!Array.isArray(tabs) || tabs.length === 0)
			throw new TypeError("JuneauViews.helpers: tabStrip(tabs, opts) requires a non-empty array of tab entries.");
		const seen = {};
		for (let i = 0; i < tabs.length; i++) {
			const t = tabs[i];
			if (t?.id == null || t.label == null)
				throw new TypeError("JuneauViews.helpers: tabStrip entry " + i + " requires an id and a label.");
			const id = String(t.id);
			if (Object.hasOwn(seen, id))
				throw new TypeError("JuneauViews.helpers: tabStrip has a duplicate tab id \"" + id + "\".");
			seen[id] = true;
			const hasPane = Object.hasOwn(t, "pane") && t.pane != null;
			const hasPopulate = typeof t.populate === "function";
			if (panesOn !== false && hasPane === hasPopulate)
				throw new TypeError("JuneauViews.helpers: tabStrip entry \"" + id + "\" must supply EXACTLY ONE of `pane` or `populate`.");
		}
	}

	function firstEnabledIndex(tabs) {
		for (let i = 0; i < tabs.length; i++) {
			if (!tabs[i].disabled) return i;
		}
		return 0;
	}

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function tabStrip(tabs, opts) { // NOSONAR javascript:S3776 - one flat strip builder; splitting it would scatter the tab bookkeeping
		opts = opts || {};
		const panesOn = opts.panes !== false;   // false: a selector only, no pane per tab (the caller owns the display)
		validateTabs(tabs, panesOn);
		const mode = opts.mode === "ribbon" ? "ribbon" : "tab";
		const signal = opts.signal || null;
		// A per-CALL random id, not a module-level counter: unique across co-existing strips without any
		// state that outlives this call (the purity scan rejects a module-level counter
		// exactly like `detailStripSeq`).
		const instanceId = "juneau-helper-tabstrip-" + Math.random().toString(36).slice(2, 10); // NOSONAR javascript:S2245 -- non-crypto instance id, not a security token.

		const strip = document.createElement("div");
		strip.className = "juneau-view-ribbon-group juneau-view-helper-tabstrip";
		strip.dataset.juneauStripMode = mode;
		// In tab mode the buttons sit in an inner scroll box so the strip itself never clips the selected tab's
		// one-pixel overlap onto the panel; the box is then the tablist.  Ribbon mode keeps the strip as the tablist.
		let list = strip;
		if (mode === "tab") {
			list = document.createElement("div");
			list.className = "juneau-view-tabs-scroll";
			strip.setAttribute("role", "presentation");
			strip.appendChild(list);
		}
		list.setAttribute("role", "tablist");
		if (opts.ariaLabel) list.setAttribute("aria-label", String(opts.ariaLabel));

		const paneContainer = document.createElement("div");
		paneContainer.className = "juneau-view-helper-tabstrip-panes";

		let activeIndex = 0;
		if (opts.active != null) {
			for (let ai = 0; ai < tabs.length; ai++) {
				if (String(tabs[ai].id) === String(opts.active) && !tabs[ai].disabled) {
					activeIndex = ai;
					break;
				}
			}
		} else {
			activeIndex = firstEnabledIndex(tabs);
		}
		const activeId = String(tabs[activeIndex].id);

		const entries = [];
		let tabCount = entries.length;   // per call, not module state

		// Builds one tab (button, and in pane mode its pane) and appends it; the initial tabs and any added later
		// go through here, so a late tab behaves exactly like an original one.
		function addTab(t) {
			const i = tabCount++;
			const id = String(t.id);
			const hasPane = Object.hasOwn(t, "pane") && t.pane != null;
			const hasPopulate = typeof t.populate === "function";

			const btn = document.createElement("button");
			btn.type = "button";
			btn.id = instanceId + "-tab-" + i;
			btn.className = "juneau-view-ribbon-btn";
			btn.setAttribute("role", "tab");
			btn.dataset.juneauStripTab = id;
			btn.dataset.tabId = id;
			const isActive = id === activeId;
			btn.setAttribute("aria-selected", isActive ? "true" : "false");
			btn.tabIndex = isActive ? 0 : -1;
			if (t.disabled) { btn.disabled = true; btn.setAttribute("aria-disabled", "true"); }
			const labelSpan = document.createElement("span");
			labelSpan.textContent = t.label;
			btn.appendChild(labelSpan);

			let pane = null;
			if (panesOn) {
				pane = document.createElement("div");
				pane.id = instanceId + "-panel-" + i;
				pane.setAttribute("role", "tabpanel");
				pane.setAttribute("aria-labelledby", btn.id);
				pane.className = "juneau-view-helper-tabstrip-pane";
				pane.hidden = !isActive;
				btn.setAttribute("aria-controls", pane.id);
				if (hasPane) pane.appendChild(t.pane);
				paneContainer.appendChild(pane);
			} else if (opts.controls) {
				btn.setAttribute("aria-controls", String(opts.controls));
			}
			list.appendChild(btn);

			const entry = {
				id: id, btn: btn, pane: pane, disabled: !!t.disabled,
				filled: hasPane || !panesOn, populate: hasPopulate ? t.populate : null,
				lazy: hasPopulate ? (t.lazy !== false) : false,
				token: 0, ac: null, labelSpan: labelSpan
			};
			entries.push(entry);
			return entry;
		}
		tabs.forEach(addTab);

		function runPopulate(entry, reason) {
			if (entry.filled || !entry.populate) return;
			if (signal?.aborted) return; // rule 5: abort prevents any not-yet-run populate from running
			entry.filled = true; // set BEFORE awaiting: fill-once holds even if activation races the async populate
			const token = ++entry.token;
			const ac = new AbortController();
			entry.ac = ac;
			if (signal) {
				const onAbort = function () { ac.abort(); };
				signal.addEventListener("abort", onAbort, { once: true });
				ac.signal.addEventListener("abort", function () { signal.removeEventListener("abort", onAbort); }, { once: true });
			}
			const tabCtx = { tabId: entry.id, reason: reason, signal: ac.signal };
			const paintError = function (err) {
				if (token !== entry.token) return; // a reset superseded this run: its failure is stale
				I.renderAsyncStatus(entry.pane, "error", err?.message ? String(err.message) : t("juneau.helpers.somethingWentWrong", "Something went wrong."));
			};
			let result;
			try {
				result = entry.populate(entry.pane, tabCtx);
			} catch (err) {
				paintError(err);
				return;
			}
			if (result && typeof result.then === "function") result.then(function () {}, paintError);
		}

		// Build-time pass: the eagerly-opened tab (whichever is active) always populates now, with
		// reason:"initial" - and so does any OTHER tab whose author opted out of laziness (`lazy:false`).
		// Every remaining lazy, non-active tab waits for its first activation (reason:"activate").
		entries.forEach(function (entry) {
			if (entry.filled) return;
			if (entry.id === activeId || !entry.lazy) runPopulate(entry, "initial");
		});

		let currentId = activeId;
		function activate(id, reason) {
			let target = null;
			for (const item of entries) {
				if (item.id === id) { target = item; break; }
			}
			if (!target || target.disabled) return;
			entries.forEach(function (e) {
				const isTarget = e === target;
				e.btn.setAttribute("aria-selected", isTarget ? "true" : "false");
				e.btn.tabIndex = isTarget ? 0 : -1;
				if (e.pane) e.pane.hidden = !isTarget;
			});
			currentId = target.id;
			runPopulate(target, "activate");
			if (typeof opts.onActivate === "function") opts.onActivate(target.id, target.pane, reason || "activate");
		}

		list.addEventListener("click", function (e) {
			const btn = e.target && typeof e.target.closest === "function" ? e.target.closest("[role=\"tab\"]") : null;
			if (!btn || (typeof list.contains === "function" && !list.contains(btn)) || btn.disabled) return;
			activate(btn.dataset.juneauStripTab, "click");
			if (typeof btn.focus === "function") btn.focus();
		});

		list.addEventListener("keydown", function (e) {
			if (!e) return;
			let idx = -1;
			for (let i = 0; i < entries.length; i++) {
				if (entries[i].btn.getAttribute("aria-selected") === "true") { idx = i; break; }
			}
			const naive = I.detailTabTargetIndex(e.key, idx, entries.length);
			if (naive < 0) return;
			// Home/End land on a fixed end; ArrowLeft/Right land adjacent - either way, if that seat is
			// disabled, keep stepping in the SAME direction the key implies (wrapping) rather than declaring
			// defeat after one hop, so a disabled tab at either end of the strip can never trap the roving
			// tabindex on itself.
			const forward = (e.key === "ArrowRight" || e.key === "End");
			let next = naive;
			let guard = 0;
			while (entries[next].disabled && guard < entries.length) {
				next = forward ? (next + 1) % entries.length : (next - 1 + entries.length) % entries.length;
				guard++;
			}
			if (entries[next].disabled) return; // every tab in the strip is disabled - nothing to activate
			if (typeof e.preventDefault === "function") e.preventDefault();
			activate(entries[next].id, "click");
			if (typeof entries[next].btn.focus === "function") entries[next].btn.focus();
		});

		const wrapper = document.createElement("div");
		wrapper.className = "juneau-view-helper-tabstrip-wrapper";
		wrapper.appendChild(strip);
		if (panesOn) {
			wrapper.appendChild(paneContainer);
			// The panes are a bordered panel the selected tab joins (the folder-tab look keys off this marker).
			if (mode === "tab") wrapper.dataset.juneauStripPanel = "";
		}
		function resetEntry(entry) {
			if (!entry.populate || !entry.pane) return; // a static pane has nothing to rebuild
			entry.token++;
			if (entry.ac) entry.ac.abort();
			entry.ac = null;
			if (typeof opts.onReset === "function") {
				try { opts.onReset(entry.id, entry.pane); } catch (err) { /* a failed release must not block the rebuild */ } // NOSONAR javascript:S2486 -- best-effort release; the rebuild proceeds
			}
			entry.pane.textContent = "";
			entry.filled = false;
			if (entry.id === currentId) runPopulate(entry, "reset");
		}
		function findEntry(id) {
			for (const e of entries) if (e.id === id) return e;
			return null;
		}
		wrapper.juneauTabs = Object.freeze({
			activate: function (id) { activate(String(id), "activate"); },
			activeId: function () { return currentId; },
			addTab: function (t) {
				if (t?.id == null || t.label == null) throw new TypeError("JuneauViews.helpers: tabStrip.addTab requires an id and a label.");
				const id = String(t.id);
				if (entries.some(function (e) { return e.id === id; }))
					throw new TypeError("JuneauViews.helpers: tabStrip has a duplicate tab id \"" + id + "\".");
				return addTab(t) && undefined;
			},
			reset: function (id) {
				const e = findEntry(String(id));
				if (e) resetEntry(e);
			},
			resetAll: function () { entries.slice().forEach(resetEntry); },
			setLabel: function (id, text) {
				const e = findEntry(String(id));
				if (e?.labelSpan) e.labelSpan.textContent = String(text);
			}
		});
		if (opts.activateInitial === true && typeof opts.onActivate === "function") {
			const first = entries.find(function (e) { return e.id === activeId; });
			opts.onActivate(activeId, first ? first.pane : null, "initial");
		}
		return wrapper;
	}

	// ================================================================================================
	// dateRange(spec, onChange) - net-new control
	// ================================================================================================

	function dateRange(spec, onChange) {
		spec = spec || {};
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-helper-daterange";
		wrap.setAttribute("role", "group");
		if (spec.groupLabel) wrap.setAttribute("aria-label", String(spec.groupLabel));

		function makeField(labelText, key) {
			const label = document.createElement("label");
			label.className = "juneau-view-helper-daterange-field";
			const span = document.createElement("span");
			span.className = "juneau-view-helper-daterange-label";
			span.textContent = labelText;
			const input = document.createElement("input");
			input.type = "date";
			if (spec[key]) input.value = spec[key];
			if (spec.min) input.min = spec.min;
			if (spec.max) input.max = spec.max;
			label.appendChild(span);
			label.appendChild(input);
			return { label: label, input: input };
		}

		const fromField = makeField(spec.fromLabel || "From", "from");
		const toField = makeField(spec.toLabel || "To", "to");

		const status = document.createElement("p");
		status.className = "juneau-view-helper-daterange-status";
		status.setAttribute("role", "status");

		function fire() {
			const range = { from: fromField.input.value || null, to: toField.input.value || null };
			status.textContent = "";
			if (range.from && range.to && range.from > range.to) {
				status.textContent = t("juneau.helpers.dateRangeInvalid", "The from date must not be after the to date.");
				return;
			}
			if (typeof onChange === "function") onChange(range);
		}
		fromField.input.addEventListener("change", fire);
		toField.input.addEventListener("change", fire);

		wrap.appendChild(fromField.label);
		wrap.appendChild(toField.label);
		wrap.appendChild(status);
		return wrap;
	}

	// ================================================================================================
	// dropdown(spec, onChange) - net-new control
	// ================================================================================================

	function dropdown(spec, onChange) {
		spec = spec || {};
		if (!Array.isArray(spec.options))
			throw new TypeError("JuneauViews.helpers: dropdown(spec, onChange) requires spec.options to be an array.");
		const wrap = document.createElement("div");
		wrap.className = "juneau-view-helper-dropdown";
		const label = document.createElement("label");
		label.className = "juneau-view-helper-dropdown-label";
		const labelText = document.createElement("span");
		labelText.textContent = spec.label == null ? "" : String(spec.label);
		const select = document.createElement("select");
		if (spec.multiple) select.multiple = true;
		for (const optionsEntry of spec.options) {
			const o = optionsEntry;
			const opt = document.createElement("option");
			opt.value = o.value;
			opt.textContent = o.label != null ? o.label : String(o.value);
			select.appendChild(opt);
		}
		if (!spec.multiple && spec.value != null) select.value = spec.value;
		select.addEventListener("change", function () {
			if (typeof onChange !== "function") return;
			onChange(select.value);
		});
		label.appendChild(labelText);
		label.appendChild(select);
		wrap.appendChild(label);
		return wrap;
	}

	// ================================================================================================
	// filterBuilder(spec, onChange) - net-new control
	// ================================================================================================

	// NOSONAR javascript:S3776 -- encodes a views/widgets state machine; complexity is inherent.
	function filterBuilder(spec, onChange) {
		spec = spec || {};
		if (!Array.isArray(spec.fields) || spec.fields.length === 0)
			throw new TypeError("JuneauViews.helpers: filterBuilder(spec, onChange) requires a non-empty spec.fields array.");

		let predicates = Array.isArray(spec.initial) ? spec.initial.slice() : [];

		function fieldOps(fieldData) {
			for (const field of spec.fields) {
				if (field.data === fieldData && Array.isArray(field.ops)) return field.ops;
			}
			return [{ value: "eq", label: t("juneau.helpers.opIs", "is") }, { value: "neq", label: t("juneau.helpers.opIsNot", "is not") }, { value: "contains", label: t("juneau.helpers.opContains", "contains") }];
		}

		const fieldSelect = document.createElement("select");
		for (const field of spec.fields) {
			const fo = document.createElement("option");
			fo.value = field.data;
			fo.textContent = field.label || field.data;
			fieldSelect.appendChild(fo);
		}

		const opSelect = document.createElement("select");
		function rebuildOps() {
			clear(opSelect);
			const ops = fieldOps(fieldSelect.value);
			for (const op of ops) {
				const oo = document.createElement("option");
				oo.value = op.value;
				oo.textContent = op.label;
				opSelect.appendChild(oo);
			}
		}
		rebuildOps();
		fieldSelect.addEventListener("change", rebuildOps);

		const valueInput = document.createElement("input");
		valueInput.type = "text";

		const chipRow = document.createElement("div");
		chipRow.className = "juneau-view-helper-filterbuilder-chips";

		function fieldLabelOf(fieldData) {
			for (const item of spec.fields) {
				if (item.data === fieldData) return item.label || item.data;
			}
			return fieldData;
		}
		function opLabelOf(fieldData, opValue) {
			const ops = fieldOps(fieldData);
			for (const item of ops) {
				if (item.value === opValue) return item.label;
			}
			return opValue;
		}

		function removePredicate(idx) {
			predicates = predicates.filter(function (_, j) { return j !== idx; });
			renderChips();
			if (typeof onChange === "function") onChange(predicates.slice());
		}

		function renderChips() {
			clear(chipRow);
			predicates.forEach(function (p, i) {
				const chip = document.createElement("span");
				chip.className = "juneau-view-helper-filterbuilder-chip";
				const textSpan = document.createElement("span");
				textSpan.textContent = fieldLabelOf(p.field) + " " + opLabelOf(p.field, p.op) + " " + p.value;
				chip.appendChild(textSpan);
				chip.appendChild(button({
					label: t("juneau.helpers.remove", "Remove"),
					onClick: function () { removePredicate(i); }
				}));
				chipRow.appendChild(chip);
			});
		}
		renderChips();

		const addBtn = button({
			label: t("juneau.helpers.addFilter", "Add filter"),
			onClick: function () {
				predicates = predicates.concat([{ field: fieldSelect.value, op: opSelect.value, value: valueInput.value }]);
				renderChips();
				valueInput.value = "";
				if (typeof onChange === "function") onChange(predicates.slice());
			}
		});

		const row = document.createElement("div");
		row.className = "juneau-view-helper-filterbuilder-row";
		row.appendChild(fieldSelect);
		row.appendChild(opSelect);
		row.appendChild(valueInput);
		row.appendChild(addBtn);

		const wrap = document.createElement("div");
		wrap.className = "juneau-view-helper-filterbuilder";
		wrap.appendChild(row);
		wrap.appendChild(chipRow);
		return wrap;
	}

	// ================================================================================================
	// EXPORTS
	// ================================================================================================

	NS.helpers = {
		fieldGrid: fieldGrid,
		kvTable: kvTable,
		button: button,
		buttonRow: buttonRow,
		jobButton: jobButton,
		tabStrip: tabStrip,
		dataPane: dataPane,
		recordTable: recordTable,
		dateRange: dateRange,
		dropdown: dropdown,
		filterBuilder: filterBuilder,
		editableField: editableField,
		toast: toast,
		text: text,
		pill: pill,
		icon: icon
	};
})();
