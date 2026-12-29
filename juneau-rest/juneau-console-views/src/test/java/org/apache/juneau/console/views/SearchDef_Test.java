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
import org.apache.juneau.http.response.*;
import org.junit.jupiter.api.*;

/** Unit test for {@link SearchDef}, {@link SearchSource} and {@link SearchHit}. */
class SearchDef_Test extends TestBase {

	private static SearchHit hit(String id, String title, String sub) {
		return new SearchHit(id, title, sub, "/x/" + id);
	}

	private static SearchDef def(SearchSource.Finder f) {
		return SearchDef.create().source(SearchSource.of("things", "Things", f)).build();
	}

	@Test void a01_belowMinCharsIsEmptyAndCallsNothing() {
		var called = new int[1];
		var d = def((r, q, l) -> { called[0]++; return List.of(); });
		assertTrue(d.run(null, "a").groups().isEmpty());
		assertTrue(d.run(null, "   a  ").groups().isEmpty());
		assertTrue(d.run(null, null).groups().isEmpty());
		assertEquals(0, called[0]);
	}

	@Test void a02_queryIsTrimmedAndTooLongIs400() {
		var seen = new String[1];
		var d = def((r, q, l) -> { seen[0] = q; return List.of(hit("1", "Acme", null)); });
		d.run(null, "  ac  ");
		assertEquals("ac", seen[0]);
		var tooLong = "a".repeat(101);
		assertThrows(BadRequest.class, () -> d.run(null, tooLong));
		assertDoesNotThrow(() -> d.run(null, "a".repeat(100)));
	}

	@Test void a03_limitClampAndMore() {
		var asked = new int[1];
		var d = SearchDef.create().limit(3).source(SearchSource.of("t", "T", (r, q, l) -> {
			asked[0] = l;
			var out = new ArrayList<SearchHit>();
			for (var i = 0; i < l; i++)
				out.add(hit("" + i, "ac" + i, null));
			return out;
		})).build();
		var g = d.run(null, "ac").groups().get(0);
		assertEquals(4, asked[0]);
		assertEquals(3, g.hits().size());
		assertTrue(g.more());
		g = d.run(null, "ac", 99).groups().get(0);
		assertEquals(3, g.hits().size());
		g = d.run(null, "ac", 0).groups().get(0);
		assertEquals(1, g.hits().size());
	}

	@Test void a04_noMoreWhenWithinLimit() {
		var d = def((r, q, l) -> List.of(hit("1", "Acme", null)));
		var g = d.run(null, "ac").groups().get(0);
		assertFalse(g.more());
		assertFalse(g.toMap().containsKey("more"));
		assertFalse(g.toMap().containsKey("error"));
	}

	@Test void a05_ranking() {
		var d = def((r, q, l) -> List.of(
			hit("sub", "Zed", "has acme inside"),
			hit("in", "Bigacme corp", null),
			hit("word", "The Acme", null),
			hit("pre", "Acme Co", null)));
		var ids = d.run(null, "acme").groups().get(0).hits().stream().map(SearchHit::id).toList();
		assertEquals(List.of("pre", "word", "in", "sub"), ids);
	}

	@Test void a06_failingSourceBecomesErrorGroup() {
		var d = SearchDef.create()
			.source(SearchSource.of("bad", "Bad", (r, q, l) -> { throw new IllegalStateException("boom"); }))
			.source(SearchSource.of("good", "Good", (r, q, l) -> List.of(hit("1", "Acme", null))))
			.build();
		var gs = d.run(null, "ac").groups();
		assertEquals(2, gs.size());
		assertTrue(gs.get(0).error());
		assertTrue(gs.get(0).hits().isEmpty());
		assertEquals(true, gs.get(0).toMap().get("error"));
		assertFalse(gs.get(1).error());
	}

	@Test void a07_emptySourceIsOmitted() {
		var d = def((r, q, l) -> List.of());
		assertTrue(d.run(null, "ac").groups().isEmpty());
	}

	@Test void b01_hitValidation() {
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("", "t", null, "/a"));
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("1", " ", null, "/a"));
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("1", "t", null, "https://x.test/a"));
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("1", "t", null, "//x.test/a"));
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("1", "t", null, "/a/../b"));
		assertThrows(IllegalArgumentException.class, () -> new SearchHit("1", "t", null, "a"));
		assertFalse(new SearchHit("1", "t", null, "/a").toMap().containsKey("subtitle"));
	}

	@Test void b02_builderValidation() {
		var f = (SearchSource.Finder) (r, q, l) -> List.of();
		var b = SearchDef.create();
		assertThrows(IllegalArgumentException.class, b::build);
		assertThrows(IllegalArgumentException.class, () -> b.minChars(0));
		assertThrows(IllegalArgumentException.class, () -> b.minChars(11));
		assertThrows(IllegalArgumentException.class, () -> b.limit(0));
		assertThrows(IllegalArgumentException.class, () -> b.limit(11));
		assertThrows(IllegalArgumentException.class, () -> SearchSource.of("1bad", "L", f));
		assertThrows(IllegalArgumentException.class, () -> SearchSource.of("ok", "", f));
		var sourceB = SearchSource.of("a", "B", f);
		var withA = SearchDef.create().source(SearchSource.of("a", "A", f));
		assertThrows(IllegalArgumentException.class, () -> withA.source(sourceB));
	}

	@Test void a10_headingCanDependOnTheRequest() {
		SearchSource.Finder f = (r, q, l) -> List.of(hit("1", "Acme", null));
		var d = SearchDef.create()
			.source(SearchSource.of("a", "Default", r -> "Localized", f))
			.source(SearchSource.of("b", "Fallback", r -> null, f))
			.source(SearchSource.of("c", "Plain", f))
			.build();
		var labels = d.run(null, "ac").groups().stream().map(SearchGroup::label).toList();
		assertEquals(List.of("Localized", "Fallback", "Plain"), labels);
	}
}
