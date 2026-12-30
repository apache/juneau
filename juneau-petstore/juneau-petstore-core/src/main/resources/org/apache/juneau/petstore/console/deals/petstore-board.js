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
 * Board card: a grid of cards in columns (lanes) and rows (swimlanes), moved by drag, keyboard or menu.
 *
 * The class knows no deal, stage or owner names.  Everything it needs arrives in the card's board definition (see
 * BoardCardType): the field that places a card in a column, the columns, the endpoint that answers the grid, the
 * calls a move makes, the field names of the card face and the interface strings.  Every permission is a per-card
 * flag or a per-swimlane flag the server computed, so the browser applies no role rule of its own.
 *
 * The helpers marked "reusable" below take plain values, so a later card kind can lift them as they are.
 */
(function () {
	'use strict';

	var queue = (window.JuneauConsoleCards = window.JuneauConsoleCards || []);
	var Base = (window.JuneauViews && window.JuneauViews.model && window.JuneauViews.model.Card)
		|| (window.JuneauConsole && window.JuneauConsole.Card) || class {};

	// ------------------------------------------------------------------------------------------------------
	// Reusable helpers: plain values in, plain values out.
	// ------------------------------------------------------------------------------------------------------

	// Replaces each {name} in a string with vars[name].  Other text is kept as written.
	function subst(text, vars) {
		return String(text).replace(/\{(\w+)\}/g, function (m, k) { return Object.prototype.hasOwnProperty.call(vars, k) ? String(vars[k]) : m; });
	}

	// Replaces the tokens in every string value of a body object; non-string values are kept.
	function substBody(body, vars) {
		var out = {};
		Object.keys(body).forEach(function (k) {
			var v = body[k];
			out[k] = typeof v === 'string' ? subst(v, vars) : v;
		});
		return out;
	}

	// The money text for an amount.
	function fmtMoney(n, currency) {
		try {
			return new Intl.NumberFormat(undefined, { style: 'currency', currency: currency || 'USD', maximumFractionDigits: 0 }).format(Number(n) || 0);
		} catch (e) {
			return String(Math.round(Number(n) || 0));
		}
	}

	// The date text for a yyyy-mm-dd string, or '' for none.
	function fmtDate(iso) {
		if (!iso) return '';
		var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(iso));
		if (!m) return String(iso);
		return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
	}

	// The order of cards in a cell: by date ascending with none last, then by id.
	function cardOrder(def) {
		return function (a, b) {
			var da = a[def.date] || '', db = b[def.date] || '';
			if (da !== db) return !da ? 1 : !db ? -1 : (da < db ? -1 : 1);
			return Number(a[def.id]) - Number(b[def.id]);
		};
	}

	// The cell of a grid, or null.
	function findCell(data, lane, swimlane) {
		for (var i = 0; i < data.cells.length; i++)
			if (data.cells[i].lane === lane && data.cells[i].swimlane === swimlane) return data.cells[i];
		return null;
	}

	function findBy(list, id) {
		for (var i = 0; i < list.length; i++) if (list[i].id === id) return list[i];
		return null;
	}

	// Adds a card's share to the column, row and cell it belongs to (negative to remove).
	function adjust(data, lane, swimlane, dCount, dTotal) {
		var l = findBy(data.lanes, lane), s = findBy(data.swimlanes, swimlane), c = findCell(data, lane, swimlane);
		[l, s, c].forEach(function (x) { if (x) { x.count += dCount; x.total += dTotal; } });
	}

	// Whether a card may be dropped on a cell, and what the drop would change.  Returns null when it may not.
	// 'from' is {lane, swimlane}; 'to' is the same; 'flat' says the grid has one row.
	function dropPlan(board, data, card, from, to, flat) {
		var def = board.card, lane = findBy(data.lanes, to.lane), row = findBy(data.swimlanes, to.swimlane);
		if (!lane || !row) return null;
		var laneChange = to.lane !== from.lane, rowChange = !flat && to.swimlane !== from.swimlane;
		if (!laneChange && !rowChange) return null;
		if (laneChange && !card[def.canMove]) return null;
		if (rowChange) {
			if (!board.swimlaneMove || !card[def.canSwimlane] || !row.assignable || !row.droppable) return null;
		}
		return { laneChange: laneChange, rowChange: rowChange };
	}

	// ------------------------------------------------------------------------------------------------------
	// The card
	// ------------------------------------------------------------------------------------------------------

	class BoardCard extends Base {
		static lateBase = true;
		static ops = { 'set-swimlane': 'setSwimlane' };

		render() {
			var cfg = this.spec.board;
			this.cfg = cfg;
			this.L = cfg.labels || {};
			var opts = cfg.swimlaneOptions || [];
			this.state = { swimlane: cfg.swimlane ? (opts[0] ? opts[0].id : cfg.swimlane) : 'none', preset: 'all', data: null, collapsed: {}, pick: null };
			this.chain = Promise.resolve();
			this.root = this.bodyEl();
			this.root.replaceChildren();
			this.paintLoading(this.root);
			return this.enqueue(this.load.bind(this, true));
		}

		refresh() { return this.enqueue(this.load.bind(this, false)); }

		setSwimlane(cmd) {
			var v = cmd && (cmd.value || cmd.swimlane);
			if (!v) return Promise.resolve();
			this.state.swimlane = String(v);
			return this.enqueue(this.load.bind(this, false));
		}

		bodyEl() {
			var id = this.spec.id + '-body', b = null;
			for (var i = 0; i < this.el.children.length && !b; i++) if (this.el.children[i].id === id) b = this.el.children[i];
			if (!b) {
				b = document.createElement('div');
				b.id = id;
				b.className = 'jc-card-body';
				this.el.appendChild(b);
			}
			return b;
		}

		text(key, vars) { return subst(this.L[key] != null ? this.L[key] : key, vars || {}); }

		// Everything that talks to the server runs one at a time, because the card base aborts a request when the
		// next one starts on the same card.
		enqueue(fn) {
			var run = this.chain.then(fn, fn);
			this.chain = run.catch(function () { /* each caller handles its own failure */ });
			return run;
		}

		// ---- data ----

		load(first) {
			var self = this, cfg = this.cfg, st = this.state;
			var url = new URL(cfg.dataUrl, window.location.href);
			url.searchParams.set('swimlane', st.swimlane);
			url.searchParams.set('preset', st.preset);
			url.searchParams.set('laneLimit', String(cfg.laneLimit));
			url.searchParams.set('swimlaneLimit', String(cfg.swimlaneLimit));
			return this.fetchJson(url.pathname + url.search).then(function (d) {
				st.data = d;
				self.paint(first);
			}, function (err) {
				if (self.isAbort(err)) return;
				if (first || !st.data) self.paintError(self.root, err);
				else self.announce(self.text('failed', { message: err && err.message ? err.message : String(err) }));
				// A rejected preset falls back to 'all' and reloads, so the menu and the cards agree.  The guard in
				// preset404 is false once the preset is 'all', so this cannot loop.
				if (!first && preset404(err, st)) { st.preset = 'all'; return self.load(false); }
			});
		}

		// ---- painting ----

		paint(keepFocus) {
			var self = this, cfg = this.cfg, st = this.state, data = st.data;
			var focusKey = this.focusKey();
			var flat = st.swimlane === 'none';
			var root = this.root;
			root.replaceChildren();
			root.className = 'jc-card-body jc-board';
			root.setAttribute('role', 'group');
			root.setAttribute('aria-label', (this.spec.title || '') + '');
			root.appendChild(this.controls());
			var grid = document.createElement('div');
			grid.className = 'jc-board-grid';
			grid.style.gridTemplateColumns = 'repeat(' + data.lanes.length + ', minmax(15rem, 1fr))';
			data.lanes.forEach(function (lane) { grid.appendChild(self.laneHead(lane)); });
			data.swimlanes.forEach(function (row) {
				if (!flat) grid.appendChild(self.rowHead(row));
				if (!flat && st.collapsed[row.id]) return;
				data.lanes.forEach(function (lane) { grid.appendChild(self.cellEl(findCell(data, lane.id, row.id), lane, row, flat)); });
			});
			root.appendChild(grid);
			this.restoreFocus(focusKey);
		}

		controls() {
			var self = this, cfg = this.cfg, st = this.state;
			var bar = document.createElement('div');
			bar.className = 'jc-board-controls';
			var opts = cfg.swimlaneOptions || [];
			if (opts.length) bar.appendChild(this.select('swimlane', opts, st.swimlane, function (v) { st.swimlane = v; self.enqueue(self.load.bind(self, false)); }));
			var presets = cfg.presets || [];
			if (presets.length) bar.appendChild(this.select('preset', presets, st.preset, function (v) { st.preset = v; self.enqueue(self.load.bind(self, false)); }));
			var btn = document.createElement('button');
			btn.type = 'button';
			btn.className = 'jc-board-refresh';
			btn.textContent = this.text('refresh');
			btn.addEventListener('click', function () { self.refresh(); });
			bar.appendChild(btn);
			return bar;
		}

		select(key, options, value, onChange) {
			var wrap = document.createElement('label');
			wrap.className = 'jc-board-control';
			var span = document.createElement('span');
			span.textContent = this.text(key);
			var sel = document.createElement('select');
			sel.setAttribute('data-board-control', key);
			options.forEach(function (o) {
				var op = document.createElement('option');
				op.value = o.id;
				op.textContent = o.label;
				if (o.id === value) op.selected = true;
				sel.appendChild(op);
			});
			sel.addEventListener('change', function () { onChange(sel.value); });
			wrap.append(span, sel);
			return wrap;
		}

		aggregateText(x) {
			var agg = this.cfg.laneAggregate;
			if (!agg) return String(x.count);
			return agg.fn === 'SUM' ? x.count + ' / ' + fmtMoney(x.total, this.cfg.card.currency) : String(x.count);
		}

		laneLabel(id) { return (this.L.lanes && this.L.lanes[id]) || id; }

		laneHead(lane) {
			var h = document.createElement('div');
			h.className = 'jc-board-lane-head';
			h.setAttribute('data-lane', lane.id);
			var t = document.createElement('span');
			t.className = 'jc-board-lane-title';
			t.textContent = this.laneLabel(lane.id);
			var n = document.createElement('span');
			n.className = 'jc-board-lane-total';
			n.textContent = this.aggregateText(lane);
			h.append(t, n);
			return h;
		}

		rowHead(row) {
			var self = this, st = this.state;
			var h = document.createElement('div');
			h.className = 'jc-board-row-head';
			h.setAttribute('data-swimlane', row.id);
			var b = document.createElement('button');
			b.type = 'button';
			var open = !st.collapsed[row.id];
			b.setAttribute('aria-expanded', String(open));
			b.setAttribute('aria-label', this.text(open ? 'collapse' : 'expand') + ': ' + row.label);
			b.textContent = (open ? '\u25BE ' : '\u25B8 ') + row.label;
			b.addEventListener('click', function () { st.collapsed[row.id] = open; self.paint(true); });
			var n = document.createElement('span');
			n.className = 'jc-board-row-total';
			n.textContent = this.aggregateText(row);
			h.append(b, n);
			return h;
		}

		cellEl(cell, lane, row, flat) {
			var self = this, cfg = this.cfg, def = cfg.card;
			var el = document.createElement('div');
			el.className = 'jc-board-cell';
			el.setAttribute('role', 'list');
			el.setAttribute('data-lane', lane.id);
			el.setAttribute('data-swimlane', row.id);
			el.setAttribute('aria-label', this.laneLabel(lane.id) + (flat ? '' : ', ' + row.label));
			if (!cell || !cell.cards.length) {
				var e = document.createElement('p');
				e.className = 'jc-board-empty';
				e.textContent = this.text('empty');
				el.appendChild(e);
			} else {
				cell.cards.forEach(function (c) { el.appendChild(self.cardEl(c, lane, row, flat)); });
			}
			if (cell && cell.truncated) {
				var more = document.createElement(cfg.moreUrl ? 'a' : 'p');
				more.className = 'jc-board-more';
				if (cfg.moreUrl) more.href = cfg.moreUrl;
				more.textContent = this.text('more', { n: cell.count - cell.cards.length });
				el.appendChild(more);
			}
			el.addEventListener('dragover', function (ev) { self.dragOver(ev, el, lane, row, flat); });
			el.addEventListener('dragleave', function () { el.classList.remove('jc-board-drop-ok'); });
			el.addEventListener('drop', function (ev) { self.drop(ev, el, lane, row, flat); });
			return el;
		}

		cardEl(c, lane, row, flat) {
			var self = this, def = this.cfg.card;
			var el = document.createElement('div');
			el.className = 'jc-board-card';
			el.setAttribute('role', 'listitem');
			el.setAttribute('data-card-id', String(c[def.id]));
			el.tabIndex = -1;
			var locked = this.laneLocked(lane.id);
			var movable = !locked && (c[def.canMove] || (c[def.canSwimlane] && !!this.cfg.swimlaneMove));
			if (movable) {
				el.draggable = true;
				el.addEventListener('dragstart', function (ev) {
					self.drag = { card: c, from: { lane: lane.id, swimlane: row.id } };
					el.classList.add('jc-board-dragging');
					ev.dataTransfer.effectAllowed = 'move';
					ev.dataTransfer.setData('text/plain', String(c[def.id]));
				});
				el.addEventListener('dragend', function () { self.drag = null; el.classList.remove('jc-board-dragging'); self.clearDropMarks(); });
			}
			if (locked) el.setAttribute('aria-description', this.text('locked'));
			var title = document.createElement('a');
			title.className = 'jc-board-card-title';
			title.href = subst(this.cfg.card.href || '#', { id: encodeURIComponent(String(c[def.id])) });
			title.textContent = c[def.title] == null ? '' : String(c[def.title]);
			el.appendChild(title);
			if (def.subtitle && c[def.subtitle]) el.appendChild(this.line('jc-board-card-sub', String(c[def.subtitle])));
			var meta = document.createElement('div');
			meta.className = 'jc-board-card-meta';
			if (def.amount) meta.appendChild(this.chip('jc-board-amount', fmtMoney(c[def.amount], def.currency)));
			if (def.date && c[def.date]) meta.appendChild(this.chip('jc-board-date', fmtDate(c[def.date])));
			if (def.owner && c[def.owner]) meta.appendChild(this.chip('jc-board-owner', String(c[def.owner])));
			if (def.priority && c[def.priority]) {
				var p = this.chip('jc-board-priority', '\u2605');
				p.setAttribute('role', 'img');
				p.setAttribute('aria-label', this.text('priority'));
				meta.appendChild(p);
			}
			if (def.badge && Number(c[def.badge]) > 0) {
				var bd = this.chip('jc-board-badge', String(c[def.badge]));
				bd.setAttribute('aria-label', this.text('approvals', { n: c[def.badge] }));
				bd.title = this.text('approvals', { n: c[def.badge] });
				meta.appendChild(bd);
			}
			el.appendChild(meta);
			if (movable) el.appendChild(this.menuButton(c, lane, row, flat));
			el.addEventListener('keydown', function (ev) { self.keydown(ev, el, c, lane, row, flat, movable); });
			return el;
		}

		line(cls, text) {
			var p = document.createElement('div');
			p.className = cls;
			p.textContent = text;
			return p;
		}

		chip(cls, text) {
			var s = document.createElement('span');
			s.className = cls;
			s.textContent = text;
			return s;
		}

		laneLocked(id) {
			var l = findBy(this.state.data.lanes, id);
			return !!(l && l.locked);
		}

		// ---- the "Move to" menu ----

		menuButton(c, lane, row, flat) {
			var self = this, def = this.cfg.card;
			var b = document.createElement('button');
			b.type = 'button';
			b.className = 'jc-board-menu-button';
			b.setAttribute('aria-haspopup', 'menu');
			b.setAttribute('aria-label', this.text('moveTo') + ': ' + (c[def.title] == null ? '' : c[def.title]));
			b.textContent = '\u22EF';
			b.addEventListener('click', function (ev) { ev.stopPropagation(); self.openMenu(b, c, lane, row, flat); });
			b.addEventListener('keydown', function (ev) { ev.stopPropagation(); });
			return b;
		}

		openMenu(anchor, c, lane, row, flat) {
			var self = this, data = this.state.data, from = { lane: lane.id, swimlane: row.id };
			this.closeMenu();
			var menu = document.createElement('div');
			menu.className = 'jc-board-menu';
			menu.setAttribute('role', 'menu');
			var groups = [{ key: 'stage', items: data.lanes.filter(function (l) { return l.id !== lane.id && dropPlan(self.cfg, data, c, from, { lane: l.id, swimlane: row.id }, true); }).map(function (l) { return { label: self.laneLabel(l.id), to: { lane: l.id, swimlane: row.id } }; }) }];
			if (!flat) groups.push({ key: 'owner', items: data.swimlanes.filter(function (s) { return s.id !== row.id && dropPlan(self.cfg, data, c, from, { lane: lane.id, swimlane: s.id }, false); }).map(function (s) { return { label: s.label, to: { lane: lane.id, swimlane: s.id } }; }) });
			groups.forEach(function (g) {
				if (!g.items.length) return;
				var h = document.createElement('div');
				h.className = 'jc-board-menu-group';
				h.setAttribute('role', 'presentation');
				h.textContent = self.text('moveTo') + ' \u2013 ' + self.text(g.key);
				menu.appendChild(h);
				g.items.forEach(function (it) {
					var mi = document.createElement('button');
					mi.type = 'button';
					mi.setAttribute('role', 'menuitem');
					mi.textContent = it.label;
					mi.addEventListener('click', function () { self.closeMenu(); self.move(c, from, it.to, flat); });
					menu.appendChild(mi);
				});
			});
			if (!menu.children.length) return;
			menu.addEventListener('keydown', function (ev) {
				var items = Array.prototype.slice.call(menu.querySelectorAll('[role=menuitem]')), i = items.indexOf(document.activeElement);
				if (ev.key === 'Escape') { ev.preventDefault(); self.closeMenu(); anchor.focus(); }
				else if (ev.key === 'ArrowDown') { ev.preventDefault(); items[(i + 1) % items.length].focus(); }
				else if (ev.key === 'ArrowUp') { ev.preventDefault(); items[(i - 1 + items.length) % items.length].focus(); }
			});
			anchor.parentNode.appendChild(menu);
			this.menu = menu;
			var first = menu.querySelector('[role=menuitem]');
			if (first) first.focus();
			this.outside = function (ev) { if (!menu.contains(ev.target) && ev.target !== anchor) self.closeMenu(); };
			document.addEventListener('click', this.outside, true);
		}

		closeMenu() {
			if (this.menu && this.menu.parentNode) this.menu.parentNode.removeChild(this.menu);
			this.menu = null;
			if (this.outside) document.removeEventListener('click', this.outside, true);
			this.outside = null;
		}

		// ---- drag and drop ----

		clearDropMarks() {
			var marked = this.root.querySelectorAll('.jc-board-drop-ok');
			for (var i = 0; i < marked.length; i++) marked[i].classList.remove('jc-board-drop-ok');
		}

		dragOver(ev, el, lane, row, flat) {
			if (!this.drag) return;
			var plan = dropPlan(this.cfg, this.state.data, this.drag.card, this.drag.from, { lane: lane.id, swimlane: row.id }, flat);
			if (!plan) { el.classList.remove('jc-board-drop-ok'); return; }
			ev.preventDefault();
			ev.dataTransfer.dropEffect = 'move';
			el.classList.add('jc-board-drop-ok');
		}

		drop(ev, el, lane, row, flat) {
			el.classList.remove('jc-board-drop-ok');
			if (!this.drag) return;
			var d = this.drag, to = { lane: lane.id, swimlane: row.id };
			if (!dropPlan(this.cfg, this.state.data, d.card, d.from, to, flat)) return;
			ev.preventDefault();
			this.drag = null;
			this.move(d.card, d.from, to, flat);
		}

		// ---- keyboard ----

		cardsOf(cellEl) { return Array.prototype.slice.call(cellEl.querySelectorAll('.jc-board-card')); }

		keydown(ev, el, c, lane, row, flat, movable) {
			var self = this, st = this.state, pick = st.pick;
			if (pick && pick.id === c[this.cfg.card.id]) {
				if (ev.key === 'Escape') { ev.preventDefault(); st.pick = null; this.announce(this.text('cancelled')); return; }
				if (ev.key === 'Enter' || ev.key === ' ') {
					ev.preventDefault();
					st.pick = null;
					if (pick.to.lane === pick.from.lane && pick.to.swimlane === pick.from.swimlane) { this.announce(this.text('cancelled')); return; }
					this.move(c, pick.from, pick.to, flat);
					return;
				}
				var dir = { ArrowRight: [1, 0], ArrowLeft: [-1, 0], ArrowDown: [0, 1], ArrowUp: [0, -1] }[ev.key];
				if (dir) {
					ev.preventDefault();
					this.pickStep(pick, c, dir, flat);
				}
				return;
			}
			if ((ev.key === 'Enter' || ev.key === ' ') && ev.target === el && movable) {
				ev.preventDefault();
				st.pick = { id: c[this.cfg.card.id], from: { lane: lane.id, swimlane: row.id }, to: { lane: lane.id, swimlane: row.id } };
				this.announce(this.text('pickedUp', { name: c[this.cfg.card.title] }));
				return;
			}
			if (ev.target !== el) return;
			var cell = el.parentNode, list = this.cardsOf(cell), i = list.indexOf(el);
			if (ev.key === 'ArrowDown' && list[i + 1]) { ev.preventDefault(); this.focusCard(list[i + 1]); }
			else if (ev.key === 'ArrowUp' && list[i - 1]) { ev.preventDefault(); this.focusCard(list[i - 1]); }
			else if (ev.key === 'ArrowRight' || ev.key === 'ArrowLeft') {
				ev.preventDefault();
				var step = ev.key === 'ArrowRight' ? 1 : -1, next = cell;
				for (var k = 0; k < this.state.data.lanes.length; k++) {
					next = step > 0 ? next.nextElementSibling : next.previousElementSibling;
					if (!next || !next.classList.contains('jc-board-cell')) break;
					var cs = this.cardsOf(next);
					if (cs.length) { this.focusCard(cs[Math.min(i, cs.length - 1)]); break; }
				}
			}
		}

		focusCard(el) {
			var all = this.root.querySelectorAll('.jc-board-card');
			for (var i = 0; i < all.length; i++) all[i].tabIndex = -1;
			el.tabIndex = 0;
			el.focus();
		}

		// Moves the pick-up target one step to the next place the card may be dropped, and says where it is.
		pickStep(pick, c, dir, flat) {
			var data = this.state.data, self = this;
			var li = data.lanes.findIndex(function (l) { return l.id === pick.to.lane; });
			var si = data.swimlanes.findIndex(function (s) { return s.id === pick.to.swimlane; });
			var nl = li, ns = si;
			for (var n = 0; n < Math.max(data.lanes.length, data.swimlanes.length); n++) {
				nl += dir[0];
				ns += dir[1];
				if (nl < 0 || ns < 0 || nl >= data.lanes.length || ns >= data.swimlanes.length) return;
				var to = { lane: data.lanes[nl].id, swimlane: data.swimlanes[ns].id };
				var same = to.lane === pick.from.lane && to.swimlane === pick.from.swimlane;
				if (same || dropPlan(this.cfg, data, c, pick.from, to, flat)) {
					pick.to = to;
					var row = data.swimlanes[ns];
					this.announce(this.laneLabel(to.lane) + (flat ? '' : ', ' + row.label));
					return;
				}
			}
		}

		// ---- moves ----

		// Moves a card: first the column (stage) call, then the row (owner) call, as the plan asks.  The grid changes
		// at once and goes back if the first call is refused; if the second is refused the first stays.
		move(c, from, to, flat) {
			var self = this, cfg = this.cfg, def = cfg.card, st = this.state;
			var plan = dropPlan(cfg, st.data, c, from, to, flat);
			if (!plan) return Promise.resolve();
			var reasonField = plan.laneChange && cfg.move.confirmForm ? cfg.move.confirmForm[to.lane] : null;
			var ask = reasonField ? this.askReason(reasonField) : Promise.resolve(null);
			return ask.then(function (reason) {
				if (reasonField && reason == null) { self.announce(self.text('cancelled')); return null; }
				return self.enqueue(function () { return self.doMove(c, from, to, plan, reasonField, reason); });
			});
		}

		doMove(c, from, to, plan, reasonField, reason) {
			var self = this, cfg = this.cfg, def = cfg.card, st = this.state;
			var snapshot = JSON.parse(JSON.stringify(st.data));
			this.applyLocal(c, from, to);
			this.paint(true);
			var vars = { id: encodeURIComponent(String(c[def.id])) };
			var call = function (spec, tokens, extra) {
				var body = Object.assign(substBody(spec.body, tokens), extra || {});
				if (cfg.bodyWrap) { var w = {}; w[cfg.bodyWrap] = body; body = w; }
				return self.fetchJson(subst(spec.endpoint, vars), { method: spec.method || 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
			};
			var first = plan.laneChange ? call(cfg.move, { lane: to.lane }, reasonField ? (function () { var o = {}; o[reasonField] = reason; return o; })() : null) : Promise.resolve(null);
			return first.then(function () {
				if (!plan.rowChange) return null;
				return call(cfg.swimlaneMove, { swimlane: to.swimlane }).catch(function (err) { err.secondStep = true; throw err; });
			}).then(function () {
				self.announce(self.text('droppedOn', { name: c[def.title], place: self.laneLabel(to.lane) + (st.swimlane === 'none' ? '' : ', ' + (findBy(st.data.swimlanes, to.swimlane) || {}).label) }));
				return self.load(false);
			}, function (err) {
				if (self.isAbort(err)) return null;
				if (!err.secondStep) { st.data = snapshot; self.paint(true); }
				self.announce(self.text('failed', { message: err && err.message ? err.message : String(err) }));
				return err.secondStep ? self.load(false) : null;
			});
		}

		// Moves the card in the model and keeps every count and total right.
		applyLocal(c, from, to) {
			var def = this.cfg.card, data = this.state.data, amt = Number(c[def.amount]) || 0;
			var src = findCell(data, from.lane, from.swimlane), dst = findCell(data, to.lane, to.swimlane);
			if (!src || !dst) return;
			src.cards = src.cards.filter(function (x) { return x[def.id] !== c[def.id]; });
			adjust(data, from.lane, from.swimlane, -1, -amt);
			var moved = Object.assign({}, c);
			moved[this.cfg.lane] = to.lane;
			if (def.owner && to.swimlane !== from.swimlane && this.state.swimlane !== 'none') moved[def.owner] = to.swimlane;
			dst.cards.push(moved);
			dst.cards.sort(cardOrder(def));
			adjust(data, to.lane, to.swimlane, 1, amt);
		}

		// A reason dialog for a column that needs one.  Resolves to the text, or null when cancelled.
		askReason(field) {
			var self = this;
			return new Promise(function (resolve) {
				var dlg = document.createElement('dialog');
				dlg.className = 'jc-board-dialog';
				var form = document.createElement('form');
				form.method = 'dialog';
				var label = document.createElement('label');
				label.textContent = self.text(field);
				var ta = document.createElement('textarea');
				ta.name = field;
				ta.required = true;
				ta.rows = 3;
				label.appendChild(ta);
				var ok = document.createElement('button');
				ok.type = 'submit';
				ok.value = 'ok';
				ok.textContent = self.text('confirm');
				var no = document.createElement('button');
				no.type = 'button';
				no.textContent = self.text('cancel');
				no.addEventListener('click', function () { dlg.close('cancel'); });
				form.append(label, ok, no);
				dlg.appendChild(form);
				dlg.addEventListener('close', function () {
					var v = dlg.returnValue === 'ok' ? ta.value.trim() : null;
					dlg.remove();
					resolve(v ? v : null);
				});
				document.body.appendChild(dlg);
				dlg.showModal();
				ta.focus();
			});
		}

		// ---- focus ----

		focusKey() {
			var a = document.activeElement;
			var c = a && a.closest && a.closest('.jc-board-card');
			return c && this.root.contains(c) ? c.getAttribute('data-card-id') : null;
		}

		restoreFocus(key) {
			var target = key ? this.root.querySelector('.jc-board-card[data-card-id="' + key.replace(/"/g, '') + '"]') : null;
			if (!target) target = this.root.querySelector('.jc-board-card');
			if (target) target.tabIndex = 0;
			if (key && target && target.getAttribute('data-card-id') === key) target.focus({ preventScroll: true });
		}

		destroy() {
			this.closeMenu();
			if (super.destroy) super.destroy();
		}
	}

	// A preset the server refuses (a manager-only one after a role change, say) falls back to 'all'.
	function preset404(err, st) {
		return st.preset !== 'all' && err && /preset/i.test(String(err.message || ''));
	}

	queue.push(['board', BoardCard]);
})();
