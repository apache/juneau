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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.junit.jupiter.api.*;

/** {@link BoardDef}, {@link BoardCard} and their wiring into {@link TableSpec}. */
class BoardDef_Test extends TestBase {

	private static RowAction move() {
		return RowAction.create("move-stage").method(RowAction.Method.PUT).endpoint("/deals/{id}/stage").body("stage", "{lane}");
	}

	private static BoardDef board() {
		return BoardDef.create("stage")
			.lanes("LEAD", "WON", "LOST")
			.card(BoardCard.create().title("{name}"))
			.move(move());
	}

	private static TableSpec table() {
		return TableSpec.create("deals").dataUrl("/d").rowIdField("id").dataMode(TableSpec.DataMode.CLIENT)
			.columns(
				Column.create("id"),
				Column.create("name"),
				Column.create("stage").groupable(true),
				Column.create("owner").groupable(true),
				Column.create("amount").searchType(SearchType.NUMERIC),
				Column.create("label"));
	}

	private static IllegalArgumentException fails(BoardDef b) {
		var t = table();
		return assertThrows(IllegalArgumentException.class, () -> b.validate(t));
	}

	private static void assertMentions(IllegalArgumentException e, String property) {
		assertTrue(e.getMessage().contains(property), e.getMessage());
	}

	@Test void a01_defaults() {
		var m = board().toCardBody();
		assertEquals(50, m.get("laneLimit"));
		assertEquals(12, m.get("swimlaneLimit"));
		assertEquals(false, m.get("swimlaneCollapsed"));
		assertEquals("countDesc", m.get("swimlaneOrder"));
		assertFalse(m.containsKey("swimlanes"));
		assertFalse(m.containsKey("lockedLanes"));
		assertFalse(m.containsKey("laneAggregate"));
		assertDoesNotThrow(() -> board().validate(table()));
	}

	@Test void a02_laneNotColumn() {
		var b = BoardDef.create("nope").lanes("A").card(BoardCard.create().title("t"));
		var t = table();
		assertMentions(assertThrows(IllegalArgumentException.class, () -> b.validate(t)), "BoardDef.lane");
	}

	@Test void a03_laneNotGroupable() {
		var b = BoardDef.create("name").lanes("A").card(BoardCard.create().title("t"));
		var t = table();
		assertMentions(assertThrows(IllegalArgumentException.class, () -> b.validate(t)), "BoardDef.lane");
	}

	@Test void a04_swimlanesRules() {
		assertMentions(fails(board().swimlanes("stage")), "BoardDef.swimlanes");
		assertMentions(fails(board().swimlanes("label")), "BoardDef.swimlanes");
		assertMentions(fails(board().swimlaneMove(RowAction.create("m").method(RowAction.Method.PUT).endpoint("/x").body("o", "{swimlane}"))), "BoardDef.swimlaneMove");
		assertMentions(fails(board().swimlaneValues("a")), "BoardDef.swimlaneValues");
		assertMentions(fails(board().swimlanes("owner").swimlaneOrder(BoardDef.SwimlaneOrder.DECLARED)), "BoardDef.swimlaneOrder");
		assertDoesNotThrow(() -> board().swimlanes("owner").swimlaneValues("a").swimlaneOrder(BoardDef.SwimlaneOrder.DECLARED).validate(table()));
	}

	@Test void a05_lanesRules() {
		assertMentions(fails(board().lanes()), "BoardDef.lanes");
		assertMentions(fails(board().lanes("A", "A")), "BoardDef.lanes");
		assertMentions(fails(board().lanes("A", " ")), "BoardDef.lanes");
		assertMentions(fails(board().lockedLanes("X")), "BoardDef.lockedLanes");
		assertMentions(fails(board().laneLabels(Map.of("X", "x"))), "BoardDef.laneLabels");
	}

	@Test void a06_limits() {
		assertMentions(fails(board().laneLimit(0)), "BoardDef.laneLimit");
		assertMentions(fails(board().laneLimit(501)), "BoardDef.laneLimit");
		assertMentions(fails(board().swimlaneLimit(0)), "BoardDef.swimlaneLimit");
		assertMentions(fails(board().swimlaneLimit(101)), "BoardDef.swimlaneLimit");
		assertDoesNotThrow(() -> board().laneLimit(500).swimlaneLimit(100).validate(table()));
	}

	@Test void a07_laneAggregate() {
		assertDoesNotThrow(() -> board().laneAggregate(Aggregate.SUM, "amount").validate(table()));
		assertDoesNotThrow(() -> board().laneAggregate(Aggregate.COUNT, null).validate(table()));
		assertMentions(fails(board().laneAggregate(Aggregate.SUM, "label")), "BoardDef.laneAggregate");
		assertMentions(fails(board().laneAggregate(Aggregate.SUM, "nope")), "BoardDef.laneAggregate");
		assertMentions(fails(board().laneAggregate(Aggregate.AVG, "label")), "BoardDef.laneAggregate");
	}

	@Test void a08_cardRequired() {
		var noCard = BoardDef.create("stage").lanes("A");
		var t = table();
		assertMentions(assertThrows(IllegalArgumentException.class, () -> noCard.validate(t)), "BoardDef.card");
		assertMentions(fails(board().card(BoardCard.create().title("t").chip("nope"))), "BoardCard");
		var bare = BoardCard.create();
		assertThrows(IllegalArgumentException.class, () -> bare.title(" "));
	}

	@Test void a09_moveRules() {
		assertMentions(fails(board().move(RowAction.create("m").endpoint("/x").body("stage", "{lane}"))), "BoardDef.move");
		assertMentions(fails(board().move(RowAction.create("m").method(RowAction.Method.PUT).body("stage", "{lane}"))), "BoardDef.move");
		assertMentions(fails(board().move(RowAction.create("m").method(RowAction.Method.PUT).endpoint("/x"))), "BoardDef.move");
		assertMentions(fails(board().moveConfirm("NOPE", move())), "BoardDef.moveConfirm");
		assertDoesNotThrow(() -> board().moveConfirm("LOST", RowAction.create("lose").method(RowAction.Method.PUT).endpoint("/x")).validate(table()));
	}

	@Test void a10_needsRowId() {
		var noId = TableSpec.create("deals").dataUrl("/d").dataMode(TableSpec.DataMode.CLIENT)
			.columns(Column.create("stage").groupable(true));
		var b = board();
		var e = assertThrows(IllegalArgumentException.class, () -> b.validate(noId));
		assertMentions(e, "rowIdField");
	}

	@Test void a10b_cardMenuLinkActionPasses() {
		assertDoesNotThrow(() -> board().card(BoardCard.create().title("{name}").menu(RowAction.link("open", "/deals/{id}"))).validate(table()));
		assertMentions(fails(board().card(BoardCard.create().title("{name}").menu(RowAction.create("bare")))), "BoardCard.menu");
	}

	@Test void a11_copyIsIndependent() {
		var b = board().lockedLanes("WON");
		var c = b.copy();
		b.lanes("X").lockedLanes("X").laneLimit(7);
		assertEquals(c.toCardBody().get("lanes"), List.of("LEAD", "WON", "LOST"));
		assertEquals(50, c.toCardBody().get("laneLimit"));
		assertEquals(List.of("WON"), c.toCardBody().get("lockedLanes"));
	}

	@Test void a12_tableStoresCopy() {
		var b = board();
		var t = table().board(b);
		b.laneLimit(9);
		assertEquals(50, ((Map<?,?>)t.toCardBody().get("board")).get("laneLimit"));
		assertNull(t.board(null).toCardBody().get("board"));
	}

	@Test void a13_defaultViewNeedsBoard() {
		var t = table().defaultView(TableSpec.View.BOARD);
		assertThrows(IllegalStateException.class, t::validate);
		assertDoesNotThrow(() -> table().board(board()).defaultView(TableSpec.View.BOARD).validate());
	}

	@Test void a14_wireShape() {
		var t = table().board(board().laneAggregate(Aggregate.SUM, "amount").swimlanes("owner")
			.moveConfirm("LOST", RowAction.create("lose").method(RowAction.Method.PUT).endpoint("/x")))
			.defaultView(TableSpec.View.BOARD);
		var body = t.toCardBody();
		var m = (Map<?,?>)body.get("board");
		assertEquals("stage", m.get("lane"));
		assertEquals(Map.of("fn", "sum", "column", "amount"), m.get("laneAggregate"));
		assertEquals("owner", m.get("swimlanes"));
		assertEquals("board", body.get("defaultView"));
		var mv = (Map<?,?>)m.get("move");
		assertEquals("move-stage", mv.get("id"));
		assertEquals(Map.of("stage", "{lane}"), mv.get("body"));
		assertTrue(((Map<?,?>)m.get("moveConfirm")).containsKey("LOST"));
	}

	@Test void a15_serverModeNeedsSortKeys() {
		var t = TableSpec.create("deals").dataUrl("/d").rowIdField("id").dataMode(TableSpec.DataMode.SERVER).maxSortKeys(2)
			.columns(Column.create("id"), Column.create("name"), Column.create("stage").groupable(true));
		assertMentions(fails(t, board()), "maxSortKeys");
		t.maxSortKeys(3);
		assertDoesNotThrow(() -> board().validate(t));
		assertDoesNotThrow(() -> table().board(board()).validate());
	}

	@Test void a16_labelsResolveLikeRowActions() {
		var m = new HashMap<String,String>();
		m.put("p.action.move-stage", "Move");
		var t = table().board(board()).labels(m::get, "p");
		assertFalse(t.unresolvedLabelKeys().contains("p.action.move-stage"));
		var bare = table().board(board()).labels(k -> null, "p");
		assertTrue(bare.unresolvedLabelKeys().contains("p.action.move-stage"));
	}

	private static IllegalArgumentException fails(TableSpec t, BoardDef b) {
		return assertThrows(IllegalArgumentException.class, () -> b.validate(t));
	}
}
