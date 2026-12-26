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

/**
 * Node behavioral checks for row grouping: the catalog config, the starting grouping, the header rows, collapse, the
 * "continued" mark, the server request and response, selecting a group, live patches, the saved-filter facet and the
 * address-bar directive.
 */
class ViewsJs_TableGroup_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("table-group.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE, ViewsMixin.SEARCH_JS_RESOURCE, ViewsMixin.URLSTATE_JS_RESOURCE);
		assumeTrue(r != null, "node (or table-group.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Map<?,?> map(Object o) { return (Map<?,?>)o; }
	private static List<?> list(Object o) { return (List<?>)o; }
	private static Map<?,?> m(String key) { return map(report().get(key)); }

	@Test void a01_config() {
		var b = m("b1");
		assertNull(b.get("none"));
		assertEquals(List.of("region", "status"), b.get("cols"));
		assertEquals(List.of("status", "region"), b.get("by"));
		assertEquals(true, b.get("collapsed"));
		assertEquals(false, b.get("count"));
		assertEquals(40, ((Number)b.get("maxGroups")).intValue());
		assertEquals(List.of(0, false, true, 500), list(b.get("defaults")).stream().map(x -> x instanceof Number n ? (Object)n.intValue() : x).toList());
		var clean = map(b.get("clean"));
		assertEquals(List.of("region", "status"), clean.get("by"));
		assertEquals(List.of("desc", "asc"), clean.get("dirs"));
	}

	@Test void a02_startingGrouping() {
		var b = m("b2");
		var cat = map(b.get("fromCatalog"));
		assertEquals(List.of("region"), cat.get("by"));
		assertEquals("[[1,\"asc\"]]", String.valueOf(map(cat.get("fixed")).get("pre")));
		var url = map(b.get("urlWins"));
		assertEquals(List.of("region", "status"), url.get("by"));
		assertEquals("[[1,\"asc\"],[2,\"desc\"]]", String.valueOf(map(url.get("fixed")).get("pre")));
		assertEquals(List.of("status"), map(b.get("filterWins")).get("by"));
		assertEquals(List.of("desc"), map(b.get("filterWins")).get("dirs"));
		var none = map(b.get("noneByDefault"));
		assertEquals(List.of(), none.get("by"));
		assertEquals(true, none.get("fixed"));
		assertEquals(Arrays.asList(null, null), b.get("released"));
	}

	@Test void a03_clientHeaders() {
		var b = m("b3");
		assertEquals("HrrrHrHr", b.get("shape"));
		var hs = list(b.get("headers"));
		assertEquals(3, hs.size());
		var east = map(hs.get(0));
		assertEquals("1", east.get("level"));
		assertEquals("[\"east\"]", east.get("key"));
		assertTrue(String.valueOf(east.get("text")).endsWith("east (3 rows)"));
		assertEquals("true", east.get("expanded"));
		assertEquals("Region: east, 3 rows, expanded", east.get("label"));
		assertEquals("Qty: 7", east.get("aggs"));
		assertEquals("4", east.get("colspan"));
		assertEquals("Region: (none), 1 row, expanded", map(hs.get(2)).get("label"));
		assertEquals("[null]", map(hs.get(2)).get("key"));
	}

	@Test void a04_collapse() {
		var b = m("b4");
		var after = map(b.get("afterCollapse"));
		assertEquals(List.of("1", "2", "3"), after.get("hiddenRows"));
		assertEquals(List.of("[\"east\"]"), after.get("exceptions"));
		assertEquals("false", map(after.get("east")).get("expanded"));
		assertEquals(2, ((Number)b.get("childHidden")).intValue());
		assertEquals(0, ((Number)b.get("reopened")).intValue());
		assertEquals(5, ((Number)b.get("allHidden")).intValue());
		assertEquals(List.of("false", "false", "false"), b.get("topExpanded"));
		assertEquals(0, ((Number)b.get("afterExpandAll")).intValue());
		assertEquals("1221212", b.get("levels"));
	}

	@Test void a05_continued() {
		var b = list(report().get("b5"));
		assertEquals(2, b.size());
		assertEquals(true, list(b.get(0)).get(1));
		assertEquals(false, list(b.get(1)).get(1));
	}

	@Test void a06_server() {
		var b = m("b6");
		assertEquals(List.of("region", "status"), b.get("firstBy"));
		assertEquals("[{\"column\":\"qty\",\"fn\":\"sum\"}]", String.valueOf(b.get("firstAgg")));
		assertEquals("1a,2a,3a", b.get("orderSent"));
		assertNotNull(b.get("again"));
		assertNull(b.get("afterResponse"));
		assertNotNull(b.get("changed"));
		assertNotNull(b.get("forced"));
		assertEquals(3, ((Number)b.get("eastCount")).intValue());
		assertEquals(3, ((Number)b.get("eastNewQty")).intValue());
		var hs = list(b.get("headers"));
		assertEquals("[\"1\",\"\u25be" + "east (3 rows)\",null]", String.valueOf(hs.get(0)));
		assertEquals("[\"2\",\"\u25be" + "new (2 rows)\",\"Qty: 3\"]", String.valueOf(hs.get(1)));
		assertEquals(3, list(b.get("overflow")).size());
		assertTrue(String.valueOf(list(b.get("overflow")).get(0)).endsWith("east"));
		assertEquals(1, list(b.get("tailKeys")).size());
	}

	@Test void a07_selectGroup() {
		var b = m("b7");
		assertEquals(3, ((Number)b.get("n")).intValue());
		assertEquals(true, b.get("hasButton"));
	}

	@Test void a08_liveRows() {
		var b = m("b8");
		assertEquals(true, b.get("stale"));
		assertEquals(1, ((Number)b.get("bumped")).intValue());
		assertEquals(true, b.get("cacheCleared"));
	}

	@Test void a08b_overlappingRequestsApplyOnlyTheLatestDraw() {
		var b = m("b8b");
		var old = map(b.get("afterOld"));
		assertEquals(false, old.get("have"));
		assertEquals(true, old.get("asked"));
		assertEquals(true, b.get("have"));
		assertEquals(false, b.get("asked"));
	}

	@Test void a09_savedFilterFacet() {
		var b = m("b9");
		assertNull(b.get("before"));
		assertEquals(List.of("status"), map(b.get("after")).get("by"));
		assertEquals("{\"pre\":[[2,\"desc\"]]}", b.get("orderCall"));
		assertNull(b.get("back"));
		assertEquals(2, ((Number)b.get("draws")).intValue());
	}

	@Test void a10_directive() {
		var b = m("b10");
		assertEquals("region,we%3Aird%2Cname:desc", b.get("enc"));
		assertEquals("{\"by\":[\"region\",\"we:ird,name\"],\"dirs\":[\"asc\",\"desc\"]}", b.get("round"));
		assertEquals("{\"by\":[\"a\",\"b\"],\"dirs\":[\"asc\",\"asc\"]}", b.get("cap"));
		assertEquals("{\"by\":[\"a\"],\"dirs\":[\"asc\"]}", b.get("dup"));
		assertEquals(List.of(true, true, false), b.get("empty"));
	}

	@Test void a08c_aPartialResponseIsNeverPaintedAsComplete() {
		var b = m("b8c");
		assertEquals(true, b.get("partial"));
		assertTrue(String.valueOf(b.get("cls")).contains("juneau-view-group--partial"), String.valueOf(b.get("cls")));
		assertTrue(String.valueOf(b.get("count")).contains("\u2265"), String.valueOf(b.get("count")));
		assertTrue(String.valueOf(b.get("aggs")).startsWith("\u2248"), String.valueOf(b.get("aggs")));
		assertEquals(true, b.get("note"));
		assertEquals(false, b.get("wholePartial"));
		assertFalse(String.valueOf(b.get("wholeCls")).contains("--partial"), String.valueOf(b.get("wholeCls")));
		assertFalse(String.valueOf(b.get("wholeAggs")).startsWith("\u2248"), String.valueOf(b.get("wholeAggs")));
	}
}
