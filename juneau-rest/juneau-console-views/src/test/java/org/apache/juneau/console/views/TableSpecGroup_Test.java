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
import org.apache.juneau.console.views.TableSpec.*;
import org.junit.jupiter.api.*;

/** Row grouping on {@link TableSpec} and {@link Column}: the card body, the catalog and the {@link TableSpec#validate()} rules. */
class TableSpecGroup_Test extends TestBase {

	private static TableSpec base(DataMode mode, Column...cols) {
		return TableSpec.create("orders").dataUrl("/orders/query").dataMode(mode).rowIdField("id").columns(cols);
	}

	private static Column status() { return Column.create("status").groupable(true); }

	private static String message(TableSpec t) {
		return assertThrows(IllegalStateException.class, t::validate).getMessage();
	}

	@Test void a01_noGroupableColumnEmitsNoGroup() {
		var t = base(DataMode.CLIENT, Column.create("id"));
		assertFalse(t.hasGrouping());
		assertFalse(t.toCardBody().containsKey("group"));
	}

	@Test void a02_groupDefaults() {
		var g = (Map<?,?>)base(DataMode.CLIENT, Column.create("id"), status()).toCardBody().get("group");
		assertFalse(g.containsKey("by"));
		assertFalse(g.containsKey("collapsed"));
		assertFalse(g.containsKey("count"));
		assertEquals(500, g.get("maxGroups"));
	}

	@Test void a03_groupSettingsTravel() {
		var t = base(DataMode.CLIENT, status(), Column.create("region").groupable(true))
			.groupBy("status", "region").groupCollapsedByDefault(true).groupHeaderCount(false).groupMaxGroups(40);
		var g = (Map<?,?>)t.toCardBody().get("group");
		assertEquals(List.of("status", "region"), g.get("by"));
		assertEquals(true, g.get("collapsed"));
		assertEquals(false, g.get("count"));
		assertEquals(40, g.get("maxGroups"));
	}

	@Test void a04_catalogCarriesGroupable() {
		var cols = (List<?>)base(DataMode.CLIENT, Column.create("id"), status()).toCardBody().get("columns");
		assertFalse(((Map<?,?>)cols.get(0)).containsKey("groupable"));
		assertEquals(true, ((Map<?,?>)cols.get(1)).get("groupable"));
	}

	@Test void b01_validGroupingPasses() {
		assertDoesNotThrow(() -> base(DataMode.SERVER, Column.create("id"), status()).groupBy("status").validate());
		assertDoesNotThrow(() -> base(DataMode.CLIENT, Column.create("id"), status()).validate());
	}

	@Test void b02_groupByNeedsAColumnThatExistsAndIsGroupable() {
		assertTrue(message(base(DataMode.CLIENT, status()).groupBy("nope")).contains("not a column"));
		assertTrue(message(base(DataMode.CLIENT, status(), Column.create("id")).groupBy("id")).contains("not groupable"));
	}

	@Test void b03_atMostTwoDistinctColumns() {
		var t = base(DataMode.CLIENT, status(), Column.create("a").groupable(true), Column.create("b").groupable(true));
		assertTrue(message(t.groupBy("status", "a", "b")).contains("at most 2"));
		assertTrue(message(base(DataMode.CLIENT, status()).groupBy("status", "status")).contains("twice"));
	}

	@Test void b04_maxGroupsMustBePositive() {
		assertTrue(message(base(DataMode.CLIENT, status()).groupMaxGroups(0)).contains("groupMaxGroups"));
	}

	@Test void b05_serverModeNeedsRowIdAndRoomInTheSortChain() {
		var noId = TableSpec.create("orders").dataUrl("/orders/query").dataMode(DataMode.SERVER).columns(status());
		assertTrue(message(noId).contains("rowIdField"));
		assertTrue(message(base(DataMode.SERVER, status()).maxSortKeys(2)).contains("maxSortKeys"));
		assertDoesNotThrow(() -> base(DataMode.SERVER, status()).maxSortKeys(3).validate());
	}
}
