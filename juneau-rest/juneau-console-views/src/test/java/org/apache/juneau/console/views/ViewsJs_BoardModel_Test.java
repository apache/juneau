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
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Node behavioral checks for the pure board functions: model, requests, local grouping, drop planning. */
class ViewsJs_BoardModel_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("board-model.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or board-model.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Map<?,?> map(String name) {
		return (Map<?,?>)report().get(name);
	}

	private static List<?> list(Map<?,?> m, String key) {
		return (List<?>)m.get(key);
	}

	private static List<?> list(String name) {
		return (List<?>)report().get(name);
	}

	private static Map<?,?> at(List<?> l, int i) {
		return (Map<?,?>)l.get(i);
	}

	@Test void a01_laneOrderAndOther() {
		var m = map("laneOrderAndOther");
		var lanes = list(m, "lanes");
		assertEquals(4, lanes.size());
		assertEquals(List.of("LEAD", "WON", "LOST"), lanes.subList(0, 3).stream().map(l -> ((Map<?,?>)l).get("id")).toList());
		assertEquals(2, at(lanes, 0).get("count"));
		assertEquals(Boolean.TRUE, at(lanes, 1).get("locked"));
		var other = at(lanes, 3);
		assertEquals(Boolean.TRUE, other.get("other"));
		assertEquals(Boolean.TRUE, other.get("locked"));
		assertEquals(5, other.get("count"));
		assertEquals("Other", other.get("label"));
		assertNull(other.get("id"));
	}

	@Test void a02_swimlaneOrderModes() {
		assertEquals(List.of("b", "c", "a", "Unassigned"), list("swimCountDesc"));
		assertEquals(List.of("a", "b", "c", "Unassigned"), list("swimKeyAsc"));
		assertEquals(List.of("c:3", "zed:0", "b:5", "a:1", "Unassigned:2"), list("swimDeclared"));
	}

	@Test void a03_foldPastLimit() {
		var m = map("foldPastLimit");
		var sl = list(m, "swimlanes");
		assertEquals(4, sl.size());
		var other = at(sl, 3);
		assertEquals(Boolean.TRUE, other.get("other"));
		assertEquals(7 + 6, other.get("count"));
		assertEquals(40, m.get("laneCount"));
		assertEquals(List.of("LEAD|s0", "LEAD|s1", "LEAD|s2"), m.get("cellKeys"));
	}

	@Test void a04_unassigned() {
		var r = map("unassigned");
		assertNull(r.get("id"));
		assertEquals(Boolean.TRUE, r.get("unassigned"));
		assertEquals("Unassigned", r.get("label"));
	}

	@Test void a05_totalsFromAggregates() {
		assertEquals(List.of("LEAD:2:150.5", "WON:1:10", "LOST:0:0"), list("totalsFromAggregates"));
		assertEquals(List.of("LEAD:2", "WON:0", "LOST:0"), list("totalsWithoutAggregate"));
	}

	@Test void a06_emptyBoardStillHasLanes() {
		assertEquals(List.of("LEAD:0", "WON:0", "LOST:0"), list("emptyBoard"));
	}

	@Test void a07_partialFlag() {
		assertEquals(List.of(true, true, true, false), list("partialFlag"));
	}

	@Test void a08_localGroupsMatchServerShape() {
		var g = list("localGroups");
		assertEquals(3, g.size());
		var first = at(g, 0);
		assertEquals(List.of("LEAD", "a"), first.get("key"));
		assertEquals(2, first.get("count"));
		assertEquals(Map.of("amount", 15), first.get("aggregates"));
		assertEquals(1, list(first, "rows").size());
		assertEquals(Boolean.TRUE, first.get("rowsTruncated"));
		var wonUnassigned = at(g, 1);
		assertEquals(Arrays.asList("WON", null), wonUnassigned.get("key"));
		var model = map("localGroupsModel");
		assertEquals(3, list(model, "lanes").size() - 0);
	}

	@Test void a09_groupRequest() {
		var r = map("groupRequest");
		assertEquals(List.of("stage", "owner"), r.get("by"));
		assertEquals(List.of(Map.of("column", "amount", "fn", "sum")), r.get("aggregates"));
		assertEquals(Map.of("limit", 25, "offset", 25), r.get("rows"));
		assertEquals(Map.of("0", List.of("LEAD", "WON", "LOST"), "1", List.of("a")), r.get("complete"));
		var flat = map("groupRequestFlat");
		assertEquals(List.of("stage"), flat.get("by"));
		assertEquals(List.of(), flat.get("aggregates"));
		assertEquals(Map.of("limit", 50, "offset", 0), flat.get("rows"));
	}

	@Test void a10_cellFilterUsesBlankTokenForNull() {
		assertEquals(List.of(Map.of("column", "stage", "value", "$eq(LEAD)"), Map.of("column", "owner", "value", "$blank()")), list("cellFilter"));
		assertEquals(List.of(Map.of("column", "stage", "value", "$eq(LEAD)")), list("cellFilterFlat"));
	}

	@Test void a11_dropPlanRefusals() {
		assertEquals(Boolean.FALSE, map("lockedFrom").get("ok"));
		assertEquals("juneau.views.board.locked", map("lockedFrom").get("key"));
		assertEquals("juneau.views.board.locked", map("lockedTo").get("key"));
		assertEquals("juneau.views.board.locked", map("fromOther").get("key"));
		assertEquals("Needs approval", map("disabledWithReason").get("reason"));
		assertEquals(Boolean.FALSE, map("swimMoveMissing").get("ok"));
		assertEquals(Boolean.FALSE, map("swimToUnassigned").get("ok"));
	}

	@Test void a12_dropPlanSteps() {
		assertEquals(Boolean.TRUE, map("sameCell").get("noop"));
		assertEquals(List.of(), map("sameCell").get("steps"));
		var two = map("twoStep");
		assertEquals(List.of("lane:lose", "swimlane:reassign"), two.get("kinds"));
		assertEquals(Map.of("lane", "LOST", "fromLane", "LEAD"), list(two, "ctx").get(0));
		assertEquals(Map.of("swimlane", "b", "fromSwimlane", "a", "lane", "LOST"), list(two, "ctx").get(1));
		assertEquals("lose", map("confirmChosenLost").get("action"));
		assertEquals(Boolean.TRUE, map("confirmChosenLost").get("confirm"));
	}

	@Test void a13_cellOfAndAdjust() {
		var c = list("cellOf");
		assertEquals("LEAD", at(c, 0).get("lane"));
		assertEquals("LOST", at(c, 1).get("lane"));
		assertNull(c.get(2));
		assertEquals(List.of("LEAD:1:100", "WON:0:0", "LOST:2:55"), list("adjusted"));
		assertEquals(List.of("LEAD|:1:100", "LOST|:2:55"), list("adjustedCells"));
		assertEquals(Boolean.TRUE, report().get("adjustAvgStale"));
	}
}
