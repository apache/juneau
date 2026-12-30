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
package org.apache.juneau.petstore.console.deals;

import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

/**
 * The grid behind the Deals board: the grouping, totals, limits, presets and per-viewer flags, and a stage move
 * seen from the board.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsBoardData_Test extends TestBase {

	private static final Labels L = Labels.root();
	private static final String DATA = "/console/deals/board/data";

	private static DealView dv(long id, DealStage stage, double amount, String owner, LocalDate close, boolean canMove) {
		return new DealView(id, 1, "Acme", 1, "Pat", "Deal " + id, stage, amount, 1, 10, 0, "", owner, close, false, null, canMove, canMove, canMove, List.of());
	}

	private static BoardData.Options options(String swimlane, int laneLimit, int swimlaneLimit, boolean manager, boolean writer, String user) {
		return BoardData.Options.of(swimlane, laneLimit, swimlaneLimit, manager, writer, user);
	}

	private static JsonMap get(MockRestClient c, String query) throws Exception {
		return new JsonMap(c.get(DATA + query).run().assertStatus(200).getContent().asString());
	}

	private static List<JsonMap> maps(JsonMap m, String key) {
		var out = new ArrayList<JsonMap>();
		for (var e : m.getList(key).elements(JsonMap.class))
			out.add(e);
		return out;
	}

	private static double dbl(JsonMap m, String key) {
		return ((Number)m.get(key)).doubleValue();
	}

	private static int cards(JsonMap grid) {
		return maps(grid, "cells").stream().mapToInt(c -> c.getList("cards").size()).sum();
	}

	private static JsonMap swimlane(JsonMap grid, String id) {
		return maps(grid, "swimlanes").stream().filter(s -> id.equals(s.getString("id"))).findFirst().orElseThrow();
	}

	private static JsonMap cell(JsonMap grid, String lane, String swimlane) {
		return maps(grid, "cells").stream().filter(c -> lane.equals(c.getString("lane")) && swimlane.equals(c.getString("swimlane"))).findFirst().orElseThrow();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - grouping (no server)
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_lanesFollowTheStageOrderAndWonIsLocked() {
		var g = BoardData.build(List.of(), options("owner", 50, 12, true, true, "mgr01"), L);
		var lanes = maps(g, "lanes");
		assertEquals(List.of("LEAD", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST"), lanes.stream().map(l -> l.getString("id")).toList());
		assertEquals(List.of(false, false, false, false, true, false), lanes.stream().map(l -> l.getBoolean("locked")).toList());
	}

	@Test void a02_countsAndTotalsComeFromTheWholeCell() {
		var close = LocalDate.of(2026, 1, 5);
		var views = List.of(dv(1, DealStage.LEAD, 100, "rep01", close, true), dv(2, DealStage.LEAD, 50, "rep01", close, true), dv(3, DealStage.WON, 25, "rep02", close, false));
		var g = BoardData.build(views, options("owner", 1, 12, true, true, "mgr01"), L);
		var c = cell(g, "LEAD", "rep01");
		assertEquals(2, c.getInt("count"));
		assertEquals(150.0, dbl(c, "total"));
		assertEquals(1, c.getList("cards").size());
		assertTrue(c.getBoolean("truncated"));
		assertEquals(150.0, dbl(maps(g, "lanes").get(0), "total"));
		assertEquals(175.0, dbl(swimlane(g, "rep01"), "total") + dbl(swimlane(g, "rep02"), "total"));
	}

	@Test void a03_cardsAreOrderedByCloseDateWithNoneLast() {
		var views = List.of(dv(1, DealStage.LEAD, 1, "rep01", null, true), dv(2, DealStage.LEAD, 1, "rep01", LocalDate.of(2026, 3, 1), true),
			dv(3, DealStage.LEAD, 1, "rep01", LocalDate.of(2026, 2, 1), true));
		var ids = maps(cell(BoardData.build(views, options("owner", 50, 12, true, true, null), L), "LEAD", "rep01"), "cards").stream().map(m -> m.getLong("id")).toList();
		assertEquals(List.of(3L, 2L, 1L), ids);
	}

	@Test void a04_emptyCellsAreStillThere() {
		var g = BoardData.build(List.of(), options("owner", 50, 12, true, true, null), L);
		assertEquals(6 * PetstoreSeed.OWNERS.size(), g.getList("cells").size());
		assertEquals(0, cell(g, "WON", "rep03").getInt("count"));
	}

	@Test void a05_ownersPastTheLimitFoldIntoOther() {
		var views = List.of(dv(1, DealStage.LEAD, 10, "rep01", null, true), dv(2, DealStage.LEAD, 20, "rep06", null, true), dv(3, DealStage.LEAD, 30, "mgr02", null, true));
		var g = BoardData.build(views, options("owner", 50, 2, true, true, null), L);
		assertEquals(List.of("rep01", "rep02", "Other"), maps(g, "swimlanes").stream().map(s -> s.getString("id")).toList());
		var other = swimlane(g, "Other");
		assertTrue(other.getBoolean("other"));
		assertFalse(other.getBoolean("assignable"));
		assertFalse(other.getBoolean("droppable"));
		assertEquals(2, other.getInt("count"));
		assertEquals(50.0, dbl(other, "total"));
		assertEquals(2, cell(g, "LEAD", "Other").getList("cards").size());
	}

	@Test void a06_aDealWithNoOwnerIsUnassigned() {
		var g = BoardData.build(List.of(dv(1, DealStage.LEAD, 10, null, null, true)), options("owner", 50, 12, true, true, null), L);
		var u = swimlane(g, "Unassigned");
		assertTrue(u.getBoolean("unassigned"));
		assertFalse(u.getBoolean("assignable"));
		assertEquals(1, u.getInt("count"));
	}

	@Test void a07_anOwnerOutsideTheSeedGetsARow() {
		var g = BoardData.build(List.of(dv(1, DealStage.LEAD, 10, "zed", null, true)), options("owner", 50, 12, true, true, null), L);
		assertEquals(1, swimlane(g, "zed").getInt("count"));
		assertTrue(swimlane(g, "zed").getBoolean("assignable"));
	}

	@Test void a08_noSwimlanesIsOneRow() {
		var g = BoardData.build(List.of(dv(1, DealStage.LEAD, 10, "rep01", null, true), dv(2, DealStage.WON, 5, "rep02", null, false)), options("none", 50, 12, true, true, null), L);
		assertEquals(1, g.getList("swimlanes").size());
		assertEquals(BoardData.ALL, maps(g, "swimlanes").get(0).getString("id"));
		assertEquals(2, cards(g));
	}

	@Test void a09_whoMayDropWhere() {
		var views = List.of(dv(1, DealStage.LEAD, 10, "rep01", null, true));
		var mgr = BoardData.build(views, options("owner", 50, 12, true, true, "mgr01"), L);
		assertTrue(swimlane(mgr, "rep03").getBoolean("droppable"));
		var rep = BoardData.build(views, options("owner", 50, 12, false, true, "rep01"), L);
		assertTrue(swimlane(rep, "rep01").getBoolean("droppable"));
		assertFalse(swimlane(rep, "rep02").getBoolean("droppable"));
		var viewer = BoardData.build(views, options("owner", 50, 12, false, false, "viewer"), L);
		assertFalse(swimlane(viewer, "rep01").getBoolean("droppable"));
	}

	@Test void a10_badOptions() {
		assertThrows(BadRequest.class, () -> options("column", 1, 1, true, true, null));
		assertThrows(BadRequest.class, () -> options("owner", 0, 1, true, true, null));
		assertThrows(BadRequest.class, () -> options("owner", 1, 0, true, true, null));
	}

	@Test void a11_presets() {
		var close = PetstoreSeed.now().atOffset(ZoneOffset.UTC).toLocalDate();
		var open = dv(1, DealStage.LEAD, 1, "rep01", close, true);
		var won = dv(2, DealStage.WON, 1, "rep01", close.plusMonths(2), false);
		assertTrue(BoardData.preset(null, false, null).test(won));
		assertTrue(BoardData.preset("open", false, null).test(open));
		assertFalse(BoardData.preset("open", false, null).test(won));
		assertTrue(BoardData.preset("mine", false, "rep01").test(open));
		assertFalse(BoardData.preset("mine", false, "rep02").test(open));
		assertTrue(BoardData.preset("closing-this-month", false, null).test(open));
		assertFalse(BoardData.preset("closing-this-month", false, null).test(won));
		assertThrows(BadRequest.class, () -> BoardData.preset("mine", false, null));
		assertThrows(BadRequest.class, () -> BoardData.preset("nope", false, null));
		assertThrows(Forbidden.class, () -> BoardData.preset("needs-approval", false, "rep01"));
		assertFalse(BoardData.preset("needs-approval", true, "mgr01").test(open));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - the endpoint
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_managerSeesEveryDealOnceAndCanDropAnywhere() throws Exception {
		var g = get(as("petstore-manager"), "?laneLimit=100000&swimlaneLimit=100");
		assertEquals(store().getDeals().size(), cards(g));
		for (var s : maps(g, "swimlanes"))
			if (s.getBoolean("assignable"))
				assertTrue(s.getBoolean("droppable"), String.valueOf(s));
	}

	@Test void b02_repDropsOnlyInTheirOwnRow() throws Exception {
		var g = get(as("petstore-rep"), "");
		assertTrue(swimlane(g, "rep01").getBoolean("droppable"));
		assertFalse(swimlane(g, "rep02").getBoolean("droppable"));
		for (var c : maps(g, "cells"))
			for (var card : maps(c, "cards"))
				assertFalse(card.getBoolean("canReassign"), String.valueOf(card));
	}

	@Test void b03_viewerCannotDropOrMove() throws Exception {
		var g = get(as("petstore-viewer"), "");
		for (var s : maps(g, "swimlanes"))
			assertFalse(s.getBoolean("droppable"), String.valueOf(s));
		for (var c : maps(g, "cells"))
			for (var card : maps(c, "cards"))
				assertFalse(card.getBoolean("canChangeStage"), String.valueOf(card));
	}

	@Test void b04_cellLimitTruncates() throws Exception {
		var g = get(as("petstore-manager"), "?laneLimit=1");
		var truncated = maps(g, "cells").stream().filter(c -> c.getBoolean("truncated")).toList();
		assertFalse(truncated.isEmpty());
		for (var c : truncated) {
			assertEquals(1, c.getList("cards").size());
			assertTrue(c.getInt("count") > 1);
		}
	}

	@Test void b05_swimlaneLimitFoldsTheRest() throws Exception {
		var g = get(as("petstore-manager"), "?swimlaneLimit=2");
		assertTrue(swimlane(g, "Other").getBoolean("other"));
		assertEquals(store().getDeals().size(), cards(get(as("petstore-manager"), "?swimlaneLimit=2&laneLimit=100000")));
	}

	@Test void b06_noSwimlanes() throws Exception {
		var g = get(as("petstore-manager"), "?swimlane=none");
		assertEquals(1, g.getList("swimlanes").size());
	}

	@Test void b07_openPresetDropsWonAndLost() throws Exception {
		var g = get(as("petstore-manager"), "?preset=open&laneLimit=100000");
		assertEquals(0, cell(g, "WON", "rep01").getInt("count") + cell(g, "LOST", "rep01").getInt("count"));
		assertEquals(0, maps(g, "lanes").stream().filter(l -> "WON".equals(l.getString("id")) || "LOST".equals(l.getString("id"))).mapToInt(l -> l.getInt("count")).sum());
	}

	@Test void b08_minePresetNeedsAUser() throws Exception {
		client().get(DATA + "?preset=mine").run().assertStatus(400);
		var g = get(as("petstore-manager"), "?preset=mine&laneLimit=100000");
		for (var c : maps(g, "cells"))
			if (! "mgr01".equals(c.getString("swimlane")))
				assertEquals(0, c.getInt("count"));
	}

	@Test void b09_needsApprovalIsForManagers() throws Exception {
		as("petstore-rep").get(DATA + "?preset=needs-approval").run().assertStatus(403);
		var d = newPendingDeal("rep01", "Board Pending");
		var g = get(as("petstore-manager"), "?preset=needs-approval&laneLimit=100000");
		var found = maps(g, "cells").stream().flatMap(c -> maps(c, "cards").stream()).anyMatch(m -> m.getLong("id") == d.getId());
		assertTrue(found);
	}

	@Test void b10_badQueryValues() throws Exception {
		client().get(DATA + "?preset=nope").run().assertStatus(400);
		client().get(DATA + "?swimlane=column").run().assertStatus(400);
		client().get(DATA + "?laneLimit=abc").run().assertStatus(400);
		client().get(DATA + "?laneLimit=0").run().assertStatus(400);
	}

	@Test void b11_aStageMoveShowsOnTheBoard() throws Exception {
		var d = newDeal("rep01", "Board Mover");
		var rep = as("petstore-rep");
		assertTrue(put(rep, "/console/deals/" + d.getId() + "/stage", "{\"stage\":\"QUALIFIED\"}").contains("QUALIFIED"));
		var g = get(rep, "?laneLimit=100000");
		assertFalse(maps(cell(g, "LEAD", "rep01"), "cards").stream().anyMatch(m -> m.getLong("id") == d.getId()));
		assertTrue(maps(cell(g, "QUALIFIED", "rep01"), "cards").stream().anyMatch(m -> m.getLong("id") == d.getId()));
	}

	@Test void b12_anOwnerMoveShowsOnTheBoard() throws Exception {
		var d = newDeal("rep01", "Board Reassign");
		put(as("petstore-manager"), "/console/deals/" + d.getId() + "/owner", "{\"owner\":\"rep02\"}");
		var g = get(as("petstore-manager"), "?laneLimit=100000");
		assertTrue(maps(cell(g, "LEAD", "rep02"), "cards").stream().anyMatch(m -> m.getLong("id") == d.getId()));
	}

	@Test void b13_aRepCannotReassign() throws Exception {
		var d = newDeal("rep01", "Board Rep Reassign");
		as("petstore-rep").put("/console/deals/" + d.getId() + "/owner", "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(403);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - the page
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_boardPageCarriesOneBoardCard() throws Exception {
		var p = assertPage(page(as("petstore-manager"), "/console/deals/board"));
		var card = p.card("deals-board");
		assertEquals("stage", card.getMap("board").getString("lane"));
		assertEquals("/console/deals/board/data", card.getMap("board").getString("dataUrl"));
		assertEquals(6, card.getMap("board").getList("lanes").size());
	}

	@Test void c02_presetsFollowTheViewer() throws Exception {
		var mgr = assertPage(page(as("petstore-manager"), "/console/deals/board")).card("deals-board").getMap("board").getList("presets").toString();
		assertTrue(mgr.contains("needs-approval"), mgr);
		var rep = assertPage(page(as("petstore-rep"), "/console/deals/board")).card("deals-board").getMap("board").getList("presets").toString();
		assertFalse(rep.contains("needs-approval"), rep);
		assertTrue(rep.contains("mine"), rep);
		var anon = assertPage(page(client(), "/console/deals/board")).card("deals-board").getMap("board").getList("presets").toString();
		assertFalse(anon.contains("mine"), anon);
	}

	@Test void c03_scriptAndStyleAreServed() throws Exception {
		var js = client().get("/console/deals/board/petstore-board.js").run().assertStatus(200).getContent().asString();
		assertTrue(js.contains("window.JuneauConsoleCards"));
		var css = client().get("/console/deals/board/petstore-board.css").run().assertStatus(200).getContent().asString();
		assertTrue(css.contains(".jc-board"));
	}

	@Test void c04_everyBoardLabelResolvesInBothLanguages() {
		for (var locale : List.of(Locale.ROOT, Locale.FRENCH)) {
			var labels = Labels.of(Messages.of(PetstoreConsoleResource.class).forLocale(locale));
			var spec = DealsPageBuilders.board(List.of("manager"), "mgr01", labels);
			assertNotNull(spec, String.valueOf(locale));
			assertNotNull(DealsPageBuilders.deals(List.of("manager"), "mgr01", labels), String.valueOf(locale));
		}
	}
}
