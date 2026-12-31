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
package org.apache.juneau.console.views;

import static org.apache.juneau.console.views.ConsoleBrowserFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/** The board view in Chromium: toggle, lanes, cards, show more, drag and keyboard moves, refusal rollback and locked lanes. */
@EnabledIfSystemProperty(named=ConsoleBrowserFixture.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -pl juneau-rest/juneau-console-views -am test` from the repo root")
class BoardView_BrowserTest extends org.apache.juneau.TestBase {

	private static final String PAGE = """
		{"contractVersion":"1","title":"Deals","cards":[
		 {"id":"t1","type":"datatables","table":{
		   "rows":[
		     {"id":"d1","name":"Alpha","stage":"LEAD","owner":"riley","amount":100,"notes":2},
		     {"id":"d2","name":"Bravo","stage":"LEAD","owner":"sam","amount":50,"notes":0},
		     {"id":"d3","name":"Charlie","stage":"LEAD","owner":"riley","amount":25,"notes":0},
		     {"id":"d4","name":"Delta","stage":"QUAL","owner":"sam","amount":10,"notes":0},
		     {"id":"d5","name":"Echo","stage":"WON","owner":"sam","amount":5,"notes":0}],
		   "columns":[{"key":"id","label":"Id"},{"key":"name","label":"Name"},{"key":"stage","label":"Stage"},
		     {"key":"owner","label":"Owner"},{"key":"amount","label":"Amount"},{"key":"notes","label":"Notes"}],
		   "detail":{"mode":"inline","title":"Deal {id}","tabs":[{"id":"main","kind":"fields","title":"Main","fields":["name","stage"]}]},
		   "defaultView":"table","selection":{"rowIdField":"id"},
		   "board":{"lane":"stage","lanes":["LEAD","QUAL","WON"],"laneLimit":2,"lockedLanes":["WON"],
		     "laneAggregate":{"fn":"sum","column":"amount"},"swimlaneLimit":12,"swimlaneCollapsed":false,"swimlaneOrder":"countDesc",
		     "card":{"title":"{name}","subtitle":"{owner}","fields":["amount"],"chips":["owner"],"badge":"notes","menu":[]},
		     "move":{"id":"move","label":"Move","method":"POST","endpoint":"/deals/{id}/stage","body":{"stage":"{lane}"}}}}}]}
		""";

	private static final String PROBE = """
		(async function () {
		  var p = window.__probe = window.__probe || {};
		  try {
		    var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
		    var q = function (s) { return document.querySelector(s); };
		    var qa = function (s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
		    var until = async function (fn) { for (var i = 0; i < 100 && !fn(); i++) await wait(30); };
		    var laneOf = function (id) { var c = q('.juneau-board-card[data-card-id="' + id + '"]'); return c ? c.parentNode.getAttribute('data-lane') : null; };
		    var live = function () { return qa('[aria-live]').map(function (e) { return e.textContent; }).join('|'); };
		    qa('table').forEach(function (t) { t.setAttribute('data-juneau-csrf', 'tok'); });
		    var calls = [];
		    var mode = 'ok';
		    window.fetch = function (url, init) {
		      calls.push({ url: String(url), method: init && init.method, body: init && init.body });
		      return Promise.resolve(mode === 'ok' ? new Response('{"outcome":"success"}', { status: 200 }) : new Response('{"message":"nope"}', { status: 409 }));
		    };
		    p.toggle = !!q('[data-testid=view-toggle]');
		    p.boardHiddenAtStart = q('[data-testid=board]').hidden;
		    q('[data-testid=view-board]').click();
		    await until(function () { return qa('.juneau-board-card').length > 0; });
		    p.boardShown = !q('[data-testid=board]').hidden;
		    p.pressed = q('[data-testid=view-board]').getAttribute('aria-pressed');
		    p.search = location.search;
		    p.leadCards = qa('.juneau-board-cell[data-lane=LEAD] .juneau-board-card').length;
		    p.moreText = q('[data-testid=board-more]') ? q('[data-testid=board-more]').textContent : null;
		    p.laneHead = qa('.juneau-board-lane-head').map(function (h) { return h.textContent; });
		    p.region = q('[data-testid=board]').getAttribute('role');
		    p.cellRole = q('.juneau-board-cell').getAttribute('role');
		    p.cardRole = q('.juneau-board-card').getAttribute('role');
		    p.badge = qa('.juneau-board-card[data-card-id=d1] .juneau-board-badge').length + '/' + qa('.juneau-board-card[data-card-id=d2] .juneau-board-badge').length;
		    q('[data-testid=board-more]').click();
		    await until(function () { return qa('.juneau-board-cell[data-lane=LEAD] .juneau-board-card').length === 3; });
		    p.afterMore = qa('.juneau-board-cell[data-lane=LEAD] .juneau-board-card').length;
		    var dt = function () { var d = new DataTransfer(); return d; };
		    var drag = function (id, lane) {
		      var d = dt();
		      var card = q('.juneau-board-card[data-card-id="' + id + '"]');
		      card.dispatchEvent(new DragEvent('dragstart', { bubbles: true, dataTransfer: d }));
		      var cell = q('.juneau-board-cell[data-lane=' + lane + ']');
		      cell.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: d }));
		      p.lastMark = cell.classList.contains('juneau-board-drop-ok');
		      cell.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: d }));
		    };
		    drag('d1', 'QUAL');
		    await until(function () { return calls.length > 0; });
		    p.dragLaneNow = laneOf('d1');
		    await wait(150);
		    p.dragLane = laneOf('d1');
		    p.dragCall = calls[0] ? calls[0].url + ' ' + calls[0].method + ' ' + calls[0].body : null;
		    p.liveAfterMove = live();
		    p.qualHead = qa('.juneau-board-lane-head')[1].textContent;
		    drag('d2', 'WON');
		    await wait(100);
		    p.lockedCalls = calls.length;
		    p.lockedLane = laneOf('d2');
		    p.liveLocked = live();
		    mode = 'bad';
		    drag('d3', 'QUAL');
		    await until(function () { return calls.length === 2; });
		    await wait(250);
		    p.failedLane = laneOf('d3');
		    p.liveFailed = live();
		    mode = 'ok';
		    var c2 = q('.juneau-board-card[data-card-id=d2]');
		    c2.focus();
		    c2.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }));
		    await wait(120);
		    p.liveKeyPick = live();
		    c2.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true, cancelable: true }));
		    c2.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }));
		    await until(function () { return calls.length === 3; });
		    await wait(250);
		    p.keyLane = laneOf('d2');
		    p.keyCall = calls[2] ? calls[2].body : null;
		    q('.juneau-board-card[data-card-id=d4] .juneau-board-menu-button').click();
		    p.menuRole = q('.juneau-board-menu') ? q('.juneau-board-menu').getAttribute('role') : null;
		    p.menuItems = qa('.juneau-board-menu [role=menuitem]').map(function (e) { return e.textContent; });
		    document.dispatchEvent(new MouseEvent('click', { bubbles: true }));
		    await wait(30);
		    p.menuClosed = !q('.juneau-board-menu');
		    q('.juneau-board-card[data-card-id=d5] .juneau-board-card-title').click();
		    await until(function () { return q('dialog.juneau-detail-dialog'); });
		    p.detailOpen = !!q('dialog.juneau-detail-dialog');
		    q('[data-testid=view-table]').click();
		    await wait(100);
		    p.tableShown = q('#t1-body').offsetParent !== null;
		    p.boardHiddenAgain = q('[data-testid=board]').hidden;
		    p.done = true;
		  } catch (e) { p.err = String(e && e.stack || e); }
		})();
		""";

	private static final String PAGE2 = """
		{"contractVersion":"1","title":"Deals","cards":[
		 {"id":"t1","type":"datatables","table":{
		   "rows":[
		     {"id":"d1","name":"Alpha","stage":"LEAD","owner":"riley"},
		     {"id":"d2","name":"Bravo","stage":"LEAD","owner":"sam"}],
		   "columns":[{"key":"id","label":"Id"},{"key":"name","label":"Name"},{"key":"stage","label":"Stage"},{"key":"owner","label":"Owner"}],
		   "selection":{"rowIdField":"id"},
		   "board":{"lane":"stage","lanes":["LEAD","LOST"],"laneLimit":5,"swimlanes":"owner","swimlaneLimit":12,"swimlaneCollapsed":false,"swimlaneOrder":"keyAsc",
		     "card":{"title":"{name}","fields":[],"chips":[],"menu":[]},
		     "move":{"id":"move","label":"Move","method":"POST","endpoint":"/deals/{id}/stage","body":{"stage":"{lane}"}},
		     "moveConfirm":{"LOST":{"id":"lose","label":"Lose","method":"POST","endpoint":"/deals/{id}/lose","confirm":"Lose this deal?","body":{"stage":"{lane}"}}},
		     "swimlaneMove":{"id":"reassign","label":"Reassign","method":"POST","endpoint":"/deals/{id}/owner","body":{"owner":"{swimlane}"}}}}}]}
		""";

	private static final String PROBE2 = """
		(async function () {
		  var p = window.__probe = window.__probe || {};
		  try {
		    var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
		    var q = function (s) { return document.querySelector(s); };
		    var qa = function (s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
		    var until = async function (fn) { for (var i = 0; i < 100 && !fn(); i++) await wait(30); };
		    var cellOf = function (id) { var c = q('.juneau-board-card[data-card-id="' + id + '"]'); return c ? c.parentNode.getAttribute('data-lane') + '/' + c.parentNode.getAttribute('data-swimlane') : null; };
		    qa('table').forEach(function (t) { t.setAttribute('data-juneau-csrf', 'tok'); });
		    var calls = [];
		    window.fetch = function (url, init) {
		      calls.push({ url: String(url), body: init && init.body });
		      return Promise.resolve(new Response('{"outcome":"success"}', { status: 200 }));
		    };
		    q('[data-testid=view-board]').click();
		    await until(function () { return qa('.juneau-board-card').length === 2; });
		    p.rowHeads = qa('.juneau-board-row-head').map(function (h) { return h.getAttribute('data-swimlane'); });
		    p.start = cellOf('d1');
		    var drag = function (id, lane, swim) {
		      var d = new DataTransfer();
		      q('.juneau-board-card[data-card-id="' + id + '"]').dispatchEvent(new DragEvent('dragstart', { bubbles: true, dataTransfer: d }));
		      var cell = q('.juneau-board-cell[data-lane=' + lane + '][data-swimlane=' + swim + ']');
		      cell.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: d }));
		      cell.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: d }));
		    };
		    drag('d1', 'LEAD', 'sam');
		    await until(function () { return calls.length === 1; });
		    await wait(150);
		    p.swimCell = cellOf('d1');
		    p.swimCall = calls[0] && calls[0].body;
		    drag('d2', 'LOST', 'sam');
		    await until(function () { return q('.juneau-view-dialog-confirm'); });
		    p.dialogOpen = !!q('.juneau-view-dialog-confirm');
		    p.callsBeforeConfirm = calls.length;
		    p.cellWhilePending = cellOf('d2');
		    q('.juneau-view-dialog-confirm').click();
		    await until(function () { return calls.length === 2; });
		    await wait(200);
		    p.confirmCall = calls[1] && (calls[1].url + ' ' + calls[1].body);
		    p.confirmCell = cellOf('d2');
		    drag('d1', 'LOST', 'riley');
		    await until(function () { return q('.juneau-view-dialog-confirm'); });
		    q('.juneau-view-dialog-cancel').click();
		    await wait(200);
		    p.cancelCell = cellOf('d1');
		    p.callsAfterCancel = calls.length;
		    var tog = q('.juneau-board-row-toggle');
		    tog.click();
		    await wait(50);
		    p.collapsedExpanded = q('.juneau-board-row-toggle').getAttribute('aria-expanded');
		    p.done = true;
		  } catch (e) { p.err = String(e && e.stack || e); }
		})();
		""";

	private static final String PAGE3 = """
		{"contractVersion":"1","title":"Deals","cards":[
		 {"id":"t1","type":"datatables","table":{
		   "rows":[
		     {"id":"d1","name":"Alpha","stage":"LEAD","canMove":"yes","amount":10},
		     {"id":"d2","name":"Bravo","stage":"LEAD","canMove":"yes","amount":20},
		     {"id":"d3","name":"Charlie","stage":"QUAL","canMove":"yes","amount":5}],
		   "columns":[{"key":"id","label":"Id"},{"key":"name","label":"Name"},{"key":"stage","label":"Stage"},
		     {"key":"canMove","label":"Can move"},{"key":"amount","label":"Amount"}],
		   "selection":{"rowIdField":"id"},"defaultView":"board",
		   "board":{"lane":"stage","lanes":["LEAD","QUAL"],"laneLimit":5,"laneAggregate":{"fn":"sum","column":"amount"},
		     "swimlaneLimit":12,"swimlaneCollapsed":false,"swimlaneOrder":"countDesc",
		     "card":{"title":"{name}","fields":[],"chips":[],"menu":[]},
		     "move":{"id":"move","label":"Move","method":"POST","endpoint":"/deals/{id}/stage","body":{"stage":"{lane}"},
		       "enabledWhen":[{"field":"canMove","op":"eq","value":"yes","reason":"Not allowed"}]}}}}]}
		""";

	private static final String PROBE3 = """
		(async function () {
		  var p = window.__probe = window.__probe || {};
		  try {
		    var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
		    var q = function (s) { return document.querySelector(s); };
		    var qa = function (s) { return Array.prototype.slice.call(document.querySelectorAll(s)); };
		    var until = async function (fn) { for (var i = 0; i < 100 && !fn(); i++) await wait(30); };
		    var card = function (id) { return q('.juneau-board-card[data-card-id="' + id + '"]'); };
		    var laneOf = function (id) { var c = card(id); return c ? c.parentNode.getAttribute('data-lane') : null; };
		    var heads = function () { return qa('.juneau-board-lane-head').map(function (h) { return h.textContent; }).join('|'); };
		    var live = function () { return qa('[aria-live]').map(function (e) { return e.textContent; }).join('|'); };
		    qa('table').forEach(function (t) { t.setAttribute('data-juneau-csrf', 'tok'); });
		    var t1 = qa('table').filter(function (t) { return t.__juneauCtx; })[0], ctx = t1.__juneauCtx, bus = window.JuneauViews.tableBus;
		    var send = function (op, key, row) { bus.rowsRole(t1, ctx, { schemaVersion: 1, op: op, key: key, row: row }); };
		    var delay = 0;
		    window.fetch = function () { return new Promise(function (r) { setTimeout(function () { r(new Response('{"outcome":"success"}', { status: 200 })); }, delay); }); };
		    await until(function () { return qa('.juneau-board-card').length === 3; });
		    p.startsOnBoard = !q('[data-testid=board]').hidden;
		    p.pressedAtStart = q('[data-testid=view-board]').getAttribute('aria-pressed');
		    p.heads0 = heads();
		    send('upsert', 'd1', { id: 'd1', name: 'Alpha', stage: 'QUAL', canMove: 'yes', amount: 10 });
		    await wait(750);
		    p.movedLane = laneOf('d1');
		    p.heads1 = heads();
		    p.liveClass = card('d1').classList.contains('juneau-row-live');
		    p.liveText1 = live();
		    send('upsert', 'd9', { id: 'd9', name: 'Zulu', stage: 'LEAD', canMove: 'yes', amount: 7 });
		    await wait(750);
		    p.offBoardCard = !!card('d9');
		    p.heads2 = heads();
		    p.pending = !!q('.juneau-live-pending');
		    send('remove', 'd2');
		    await wait(750);
		    p.ghost = card('d2').classList.contains('juneau-row-removed');
		    p.ghostDisabled = card('d2').querySelector('button').disabled;
		    p.ghostLabel = (card('d2').querySelector('.juneau-row-removed-label') || {}).textContent;
		    p.removedText = live();
		    send('upsert', 'd3', { id: 'd3', name: 'Charlie2', stage: 'QUAL', canMove: 'yes', amount: 5 });
		    send('upsert', 'd1', { id: 'd1', name: 'Alpha2', stage: 'QUAL', canMove: 'yes', amount: 10 });
		    await wait(750);
		    p.batchText = live();
		    send('upsert', 'd3', { id: 'd3', name: 'Charlie2', stage: 'QUAL', canMove: 'no', amount: 5 });
		    await wait(750);
		    p.gateDraggable = card('d3').draggable;
		    p.gateBefore = card('d1').draggable;
		    delay = 900;
		    var d = new DataTransfer();
		    card('d1').dispatchEvent(new DragEvent('dragstart', { bubbles: true, dataTransfer: d }));
		    var lead = q('.juneau-board-cell[data-lane=LEAD]');
		    lead.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: d }));
		    lead.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: d }));
		    send('upsert', 'd1', { id: 'd1', name: 'Alpha3', stage: 'LEAD', canMove: 'yes', amount: 10 });
		    await wait(700);
		    p.heldName = card('d1').querySelector('.juneau-board-card-title').textContent;
		    p.heldLane = laneOf('d1');
		    await wait(1500);
		    p.afterName = card('d1').querySelector('.juneau-board-card-title').textContent;
		    p.afterLane = laneOf('d1');
		    p.heads3 = heads();
		    bus.reloadAfterGap(t1, ctx);
		    await wait(300);
		    p.ghostsAfterGap = qa('.juneau-row-removed').length;
		    p.pendingAfterGap = !!q('.juneau-live-pending');
		    p.done = true;
		  } catch (e) { p.err = String(e && e.stack || e); }
		})();
		""";

	private static Map<String,Map<String,Object>> report;

	@BeforeAll
	static void run() throws Exception {
		var views = viewsPack();
		report = ConsoleBrowserFixture.create("board-view")
			.page("b", ORIGIN + "/b", contractPage(PAGE, "", "", views))
			.waitFor("#t1-body tbody td.sorting_1")
			.eval(PROBE)
			.waitFor("body")
			.page("s", ORIGIN + "/s", contractPage(PAGE2, "", "", views))
			.waitFor("#t1-body tbody td.sorting_1")
			.eval(PROBE2)
			.waitFor("body")
			.page("f", ORIGIN + "/f", contractPage(PAGE3, "", "", views))
			.waitFor("#t1-body tbody td.sorting_1")
			.eval(PROBE3)
			.waitFor("body")
			.run();
	}

	private static Map<String,Object> p() {
		var r = report.get("b");
		assertNoShellErrors(r);
		var p = probe(r);
		assertEquals(Boolean.TRUE, p.get("done"), () -> p.get("err") + " " + p);
		return p;
	}

	@Test void a01_toggleShowsTheBoardAndKeepsTheTable() {
		var p = p();
		assertEquals(Boolean.TRUE, p.get("toggle"), p::toString);
		assertEquals(Boolean.TRUE, p.get("boardHiddenAtStart"), p::toString);
		assertEquals(Boolean.TRUE, p.get("boardShown"), p::toString);
		assertEquals("true", p.get("pressed"), p::toString);
		assertTrue(String.valueOf(p.get("search")).contains("view(board)"), p::toString);
		assertEquals(Boolean.TRUE, p.get("tableShown"), p::toString);
		assertEquals(Boolean.TRUE, p.get("boardHiddenAgain"), p::toString);
	}

	@Test void a02_cardsLanesAndShowMore() {
		var p = p();
		assertEquals(2, ((Number)p.get("leadCards")).intValue(), p::toString);
		assertEquals("Show 1 more", p.get("moreText"), p::toString);
		assertEquals(3, ((Number)p.get("afterMore")).intValue(), p::toString);
		assertEquals("1/0", p.get("badge"), p::toString);
	}

	@Test void a03_ariaStructure() {
		var p = p();
		assertEquals("region", p.get("region"), p::toString);
		assertEquals("list", p.get("cellRole"), p::toString);
		assertEquals("listitem", p.get("cardRole"), p::toString);
	}

	@Test void a04_dragMovesAndSendsTheActionBody() {
		var p = p();
		assertEquals("QUAL", p.get("dragLane"), p::toString);
		assertTrue(String.valueOf(p.get("dragCall")).contains("/deals/d1/stage POST"), p::toString);
		assertTrue(String.valueOf(p.get("dragCall")).contains("\"stage\":\"QUAL\""), p::toString);
		assertTrue(String.valueOf(p.get("liveAfterMove")).contains("Alpha moved to QUAL"), p::toString);
	}

	@Test void b01_lockedLaneRefusesAndAnnounces() {
		var p = p();
		assertEquals(1, ((Number)p.get("lockedCalls")).intValue(), p::toString);
		assertEquals("LEAD", p.get("lockedLane"), p::toString);
		assertTrue(String.valueOf(p.get("liveLocked")).contains("Closed"), p::toString);
	}

	@Test void b02_refusedMoveRollsBack() {
		var p = p();
		assertEquals("LEAD", p.get("failedLane"), p::toString);
		assertTrue(String.valueOf(p.get("liveFailed")).contains("The move failed"), p::toString);
	}

	@Test void c01_keyboardPicksUpMovesAndDrops() {
		var p = p();
		assertTrue(String.valueOf(p.get("liveKeyPick")).contains("picked up"), p::toString);
		assertEquals("QUAL", p.get("keyLane"), p::toString);
		assertTrue(String.valueOf(p.get("keyCall")).contains("\"stage\":\"QUAL\""), p::toString);
	}

	@Test void d01_menuAndDetail() {
		var p = p();
		assertEquals("menu", p.get("menuRole"), p::toString);
		assertEquals("Open details", ((List<?>)p.get("menuItems")).get(0), p::toString);
		assertEquals(Boolean.TRUE, p.get("menuClosed"), p::toString);
		assertEquals(Boolean.TRUE, p.get("detailOpen"), p::toString);
	}

	private static Map<String,Object> s() {
		var r = report.get("s");
		assertNoShellErrors(r);
		var p = probe(r);
		assertEquals(Boolean.TRUE, p.get("done"), () -> p.get("err") + " " + p);
		return p;
	}

	@Test void e01_swimlaneMoveSendsTheSwimlaneAction() {
		var p = s();
		assertEquals("riley", ((List<?>)p.get("rowHeads")).get(0), p::toString);
		assertEquals("LEAD/riley", p.get("start"), p::toString);
		assertEquals("LEAD/sam", p.get("swimCell"), p::toString);
		assertTrue(String.valueOf(p.get("swimCall")).contains("\"owner\":\"sam\""), p::toString);
	}

	@Test void e02_confirmMoveWaitsForTheDialogAndCancelRollsBack() {
		var p = s();
		assertEquals(Boolean.TRUE, p.get("dialogOpen"), p::toString);
		assertEquals(1, ((Number)p.get("callsBeforeConfirm")).intValue(), p::toString);
		assertTrue(String.valueOf(p.get("confirmCall")).contains("/deals/d2/lose"), p::toString);
		assertEquals("LOST/sam", p.get("confirmCell"), p::toString);
		assertEquals("LEAD/sam", p.get("cancelCell"), p::toString);
		assertEquals(2, ((Number)p.get("callsAfterCancel")).intValue(), p::toString);
		assertEquals("false", p.get("collapsedExpanded"), p::toString);
	}

	private static Map<String,Object> f() {
		var r = report.get("f");
		assertNoShellErrors(r);
		var p = probe(r);
		assertEquals(Boolean.TRUE, p.get("done"), () -> p.get("err") + " " + p);
		return p;
	}

	@Test void f01_defaultViewBoardStartsOnTheBoard() {
		var p = f();
		assertEquals(Boolean.TRUE, p.get("startsOnBoard"), p::toString);
		assertEquals("true", p.get("pressedAtStart"), p::toString);
	}

	@Test void f02_upsertOnBoardMovesTheCardAndTheTotals() {
		var p = f();
		assertEquals("QUAL", p.get("movedLane"), p::toString);
		assertEquals("LEAD2 / 30|QUAL1 / 5", p.get("heads0"), p::toString);
		assertEquals("LEAD1 / 20|QUAL2 / 15", p.get("heads1"), p::toString);
		assertEquals(Boolean.TRUE, p.get("liveClass"), p::toString);
		assertTrue(String.valueOf(p.get("liveText1")).contains("Alpha updated"), p::toString);
	}

	@Test void f03_upsertOffBoardBumpsTheCountAndHoldsAPendingBanner() {
		var p = f();
		assertEquals(Boolean.FALSE, p.get("offBoardCard"), p::toString);
		assertEquals("LEAD2 / 27|QUAL2 / 15", p.get("heads2"), p::toString);
		assertEquals(Boolean.TRUE, p.get("pending"), p::toString);
	}

	@Test void f04_removeGhostsTheCard() {
		var p = f();
		assertEquals(Boolean.TRUE, p.get("ghost"), p::toString);
		assertEquals(Boolean.TRUE, p.get("ghostDisabled"), p::toString);
		assertTrue(String.valueOf(p.get("ghostLabel")).contains("Bravo removed"), p::toString);
		assertTrue(String.valueOf(p.get("removedText")).contains("Bravo removed"), p::toString);
	}

	@Test void f05_aBatchAnnouncesOnce() {
		var p = f();
		assertTrue(String.valueOf(p.get("batchText")).contains("2 rows updated"), p::toString);
	}

	@Test void f06_aFrameReevaluatesTheMoveGate() {
		var p = f();
		assertEquals(Boolean.FALSE, p.get("gateDraggable"), p::toString);
		assertEquals(Boolean.TRUE, p.get("gateBefore"), p::toString);
	}

	@Test void f07_aFrameDuringAMoveWaitsForIt() {
		var p = f();
		assertEquals("Alpha2", p.get("heldName"), p::toString);
		assertEquals("LEAD", p.get("heldLane"), p::toString);
		assertEquals("Alpha3", p.get("afterName"), p::toString);
		assertEquals("LEAD", p.get("afterLane"), p::toString);
	}

	@Test void f08_aGapReloadsTheBoard() {
		var p = f();
		assertEquals(0, ((Number)p.get("ghostsAfterGap")).intValue(), p::toString);
	}
}
