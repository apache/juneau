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
package org.apache.juneau.commons.beanquery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.commons.*;
import org.junit.jupiter.api.*;

class BeanQuerySession_Group_Test extends TestBase {

	public static class Deal {
		private final int id;
		private final String stage;
		private final String owner;
		private final double amount;

		Deal(int id, String stage, String owner, double amount) {
			this.id = id;
			this.stage = stage;
			this.owner = owner;
			this.amount = amount;
		}

		public int getId() { return id; }
		public String getStage() { return stage; }
		public String getOwner() { return owner; }
		public double getAmount() { return amount; }
	}

	private static List<Deal> deals() {
		return List.of(
			new Deal(1, "LEAD", "riley", 10),
			new Deal(2, "LEAD", "riley", 30),
			new Deal(3, "LEAD", "sam", 20),
			new Deal(4, "WON", "sam", 100),
			new Deal(5, "WON", null, 5),
			new Deal(6, "WON", "", 7));
	}

	@SuppressWarnings({
		"resource" // The session is handed to the caller; an in-memory session holds nothing to release.
	})
	private static InMemoryBeanQuerySession<Deal> session(List<Deal> rows) {
		return InMemoryBeanQueryContext.create(Deal.class).build().getSession(rows);
	}

	private static BeanQuery q() {
		return BeanQuery.create().sort("id").build();
	}

	private static Group<?> find(Grouped<?> g, Object...key) {
		return g.groups().stream().filter(x -> x.key().equals(Arrays.asList(key))).findFirst().orElseThrow(() -> new AssertionError("No group " + Arrays.asList(key)));
	}

	@Test
	void a01_oneField_countsPerKey() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage"));
			assertEquals(2, g.groups().size());
			assertEquals(3, find(g, "LEAD").count());
			assertEquals(3, find(g, "WON").count());
			assertEquals(6, g.rowsScanned());
			assertFalse(g.truncated());
			assertFalse(g.overflow());
		}
	}

	@Test
	void a02_twoFields_crossKeys() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage", "owner"));
			assertEquals(2, find(g, "LEAD", "riley").count());
			assertEquals(1, find(g, "LEAD", "sam").count());
			assertEquals(1, find(g, "WON", "sam").count());
			assertEquals(2, find(g, "WON", (Object)null).count());
			assertEquals(2, find(g, "LEAD", "riley").key().size());
		}
	}

	@Test
	void a03_nullAndBlankKeysBecomeNullKey() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage", "owner"));
			var blank = find(g, "WON", (Object)null);
			assertEquals(2, blank.count());
			assertEquals(4, g.groups().size());
		}
	}

	@Test
	void a04_completeEmitsZeroCountGroups() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage").complete(0, List.of("LEAD", "LOST", "WON")).rows(5));
			var lost = find(g, "LOST");
			assertEquals(0, lost.count());
			assertTrue(lost.rows().isEmpty());
			assertEquals(3, g.groups().size());
			assertEquals("LEAD", g.groups().get(0).key().get(0));  // Seeded order.
		}
	}

	@Test
	void a04b_completeCrossProduct() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage", "owner").complete(0, List.of("LEAD", "LOST")).complete(1, List.of("riley", "kim")));
			assertEquals(7, g.groups().size());  // Four seeded, three more met in the data.
			assertEquals(2, find(g, "LEAD", "riley").count());
			assertEquals(0, find(g, "LEAD", "kim").count());
			assertEquals(0, find(g, "LOST", "riley").count());
			assertEquals(1, find(g, "LEAD", "sam").count());
			assertEquals(List.of("LEAD", "riley"), g.groups().get(0).key());
		}
	}

	@Test
	void a05_rowsLimitOffsetAndSortOrder() {
		try (var s = session(deals())) {
			var query = BeanQuery.create().sortDesc("amount").build();
			var g = s.group(query, GroupBy.by("stage").rows(2));
			var won = find(g, "WON");
			assertEquals(List.of(4, 6), ids(won));  // 100 then 7; 5 is cut.
			assertTrue(won.rowsTruncated());
			var next = find(s.group(query, GroupBy.by("stage").rows(2).rowsOffset(2)), "WON");
			assertEquals(List.of(5), ids(next));
			assertFalse(next.rowsTruncated());
			assertEquals(3, next.count());
		}
	}

	private static List<Object> ids(Group<?> g) {
		return g.rows().stream().map(r -> r.get("id")).toList();
	}

	@Test
	void a06_rowsZeroMeansNoMemberRows() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage"));
			for (var x : g.groups()) {
				assertTrue(x.rows().isEmpty());
				assertFalse(x.rowsTruncated());
				assertNull(x.reduced());
			}
		}
	}

	@Test
	void a07_maxGroupsOverflow() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage", "owner").maxGroups(2));
			assertTrue(g.overflow());
			assertEquals(2, g.groups().size());
		}
	}

	@Test
	void a07b_maxGroupsDropsOnlyTheExtraKey() {
		var rows = List.of(new Deal(1, "A", "x", 1), new Deal(2, "B", "x", 2), new Deal(3, "A", "x", 3));
		try (var s = session(rows)) {
			var g = s.group(q(), GroupBy.by("stage").maxGroups(1));
			assertTrue(g.overflow());
			assertEquals(1, g.groups().size());
			assertEquals(2, find(g, "A").count());
		}
	}

	@Test
	void a08_maxRowsTruncated() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage").maxRows(3));
			assertTrue(g.truncated());
			assertEquals(3, g.rowsScanned());
			var all = s.group(q(), GroupBy.by("stage").maxRows(6));
			assertFalse(all.truncated());
		}
	}

	@Test
	void a09_reduceAccumulator() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage").reduce(() -> new double[1], (a, r) -> a[0] += (Double)r.get("amount")));
			assertEquals(60.0, find(g, "LEAD").reduced() instanceof double[] d ? d[0] : -1);
			assertEquals(112.0, find(g, "WON").reduced() instanceof double[] d ? d[0] : -1);
		}
	}

	@Test
	void a10_filterApplied_limitAndPositionIgnored() {
		try (var s = session(deals())) {
			var query = BeanQuery.create().eq("stage", "LEAD").sort("id").build();
			query.setLimit(1);
			query.setPosition(1);
			var g = s.group(query, GroupBy.by("owner").rows(10));
			assertEquals(2, g.groups().size());
			assertEquals(2, find(g, "riley").count());
			assertEquals(1, find(g, "sam").count());
			assertEquals(1, query.getPosition());  // The caller's query is not changed.
		}
	}

	@Test
	void a11_emptyMatchSet() {
		try (var s = session(deals())) {
			var query = BeanQuery.create().eq("stage", "NOPE").build();
			var g = s.group(query, GroupBy.by("stage"));
			assertTrue(g.groups().isEmpty());
			assertEquals(0, g.rowsScanned());
			var seeded = s.group(query, GroupBy.by("stage").complete(0, List.of("LEAD")));
			assertEquals(1, seeded.groups().size());
			assertEquals(0, seeded.groups().get(0).count());
		}
	}

	@Test
	void a12_specValidation() {
		assertThrows(IllegalArgumentException.class, GroupBy::by);
		assertThrows(IllegalArgumentException.class, () -> GroupBy.by(" "));
		assertThrows(IllegalArgumentException.class, () -> GroupBy.by("a", "a"));
		var spec = GroupBy.by("a");
		var none = List.of();
		assertThrows(IllegalArgumentException.class, () -> spec.rows(-1));
		assertThrows(IllegalArgumentException.class, () -> spec.rowsOffset(-1));
		assertThrows(IllegalArgumentException.class, () -> spec.complete(5, none));
		assertThrows(IllegalArgumentException.class, () -> spec.maxGroups(0));
		assertThrows(IllegalArgumentException.class, () -> spec.maxRows(-1));
	}

	@Test
	void a13_memberRowsCarryEveryColumnWhenViewUnset() {
		try (var s = session(deals())) {
			var g = s.group(q(), GroupBy.by("stage").rows(1));
			var row = find(g, "LEAD").rows().get(0);
			assertEquals(1, row.get("id"));
			assertEquals("riley", row.get("owner"));
		}
	}
}
