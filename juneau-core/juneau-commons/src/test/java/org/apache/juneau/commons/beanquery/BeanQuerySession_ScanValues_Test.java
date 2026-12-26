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
import java.util.stream.*;

import org.apache.juneau.commons.*;
import org.junit.jupiter.api.*;

class BeanQuerySession_ScanValues_Test extends TestBase {

	public static class Item {
		private final int id;
		private final String group;

		Item(int id, String group) {
			this.id = id;
			this.group = group;
		}

		public int getId() { return id; }
		public String getGroup() { return group; }
	}

	private static List<Item> items(int n) {
		return IntStream.range(0, n).mapToObj(i -> new Item(i, i % 3 == 0 ? "a" : "b")).toList();
	}

	@SuppressWarnings({
		"resource" // The session is handed to the caller; an in-memory session holds nothing to release.
	})
	private static InMemoryBeanQuerySession<Item> session(int n) {
		return InMemoryBeanQueryContext.create(Item.class).build().getSession(items(n));
	}

	private static List<Object> scan(BeanQuerySession<Item> s, BeanQuery q, int pageSize, long max, List<Integer> pageSizes) {
		var ids = new ArrayList<Object>();
		s.scanValues(q, pageSize, max, rows -> {
			pageSizes.add(rows.size());
			rows.forEach(r -> ids.add(r.get("id")));
			return true;
		});
		return ids;
	}

	@Test
	void a01_deliversEveryMatchInSortOrderAcrossPages() {
		try (var s = session(10)) {
			var sizes = new ArrayList<Integer>();
			var ids = scan(s, BeanQuery.create().sort("id:desc").view("id").build(), 4, 100, sizes);
			assertEquals(List.of(9, 8, 7, 6, 5, 4, 3, 2, 1, 0), ids);
			assertEquals(List.of(4, 4, 2), sizes);
		}
	}

	@Test
	void a02_ignoresTheContextLimitCap() {
		// 2,500 rows exceeds any default page cap; the scan still reaches the last row.
		try (var s = session(2500)) {
			var ids = scan(s, BeanQuery.create().sort("id").view("id").build(), 1000, 5000, new ArrayList<>());
			assertEquals(2500, ids.size());
			assertEquals(2499, ids.get(2499));
		}
	}

	@Test
	void a03_stopsAtMaxRows() {
		try (var s = session(10)) {
			var sizes = new ArrayList<Integer>();
			var ids = scan(s, BeanQuery.create().sort("id").view("id").build(), 4, 6, sizes);
			assertEquals(List.of(0, 1, 2, 3, 4, 5), ids);
			assertEquals(List.of(4, 2), sizes);
		}
	}

	@Test
	void a04_honorsFilterAndStartPosition() {
		try (var s = session(10)) {
			var ids = scan(s, BeanQuery.create().eq("group", "a").sort("id").view("id").position(1).build(), 2, 100, new ArrayList<>());
			assertEquals(List.of(3, 6, 9), ids);
		}
	}

	@Test
	void a05_sinkCanStopEarly() {
		try (var s = session(10)) {
			var pages = new int[] {0};
			var n = s.scanValues(BeanQuery.create().sort("id").view("id").build(), 3, 100, rows -> ++pages[0] < 2);
			assertEquals(6, n);
			assertEquals(2, pages[0]);
		}
	}

	@Test
	void a06_rejectsBadArguments() {
		try (var s = session(1)) {
			var q = BeanQuery.create().build();
			assertThrows(IllegalArgumentException.class, () -> s.scanValues(q, 0, 1, rows -> true));
			assertThrows(IllegalArgumentException.class, () -> s.scanValues(q, 1, -1, rows -> true));
			assertThrows(IllegalArgumentException.class, () -> s.scanValues(q, 1, 1, null));
		}
	}
}
