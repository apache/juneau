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
import org.junit.jupiter.api.*;

/** {@link TimelineEntries}: ordering, cursor, kind filter, page-size clamp and the entry wire type. */
class TimelineEntries_Test extends TestBase {

	private record Src(String id, String at, String kind) {}

	private static TimelineEntries<Src> of(Src...s) {
		return TimelineEntries.of(List.of(s)).entry(x -> TimelineEntry.of(x.id(), x.at(), x.kind(), "t" + x.id()));
	}

	private static List<String> ids(TimelinePage p) {
		return p.entries.stream().map(e -> e.id).toList();
	}

	private static Src[] series(int n) {
		var out = new Src[n];
		for (var i = 0; i < n; i++)
			out[i] = new Src(String.format("%03d", i), "2026-01-01T00:%02d:%02dZ".formatted(i / 60, i % 60), "NOTE");
		return out;
	}

	@Test void a01_newestFirst() {
		var p = of(new Src("1", "2026-01-01T10:00:00Z", "A"), new Src("2", "2026-01-03T10:00:00Z", "A"), new Src("3", "2026-01-02T10:00:00Z", "A")).page(null, 25, null);
		assertEquals(List.of("2", "3", "1"), ids(p));
		assertFalse(p.hasMore);
		assertEquals(3, p.total);
	}

	@Test void a02_tieBrokenByIdDescending() {
		var p = of(new Src("a", "2026-01-01T10:00:00Z", "A"), new Src("c", "2026-01-01T10:00:00Z", "A"), new Src("b", "2026-01-01T10:00:00Z", "A")).page(null, 25, null);
		assertEquals(List.of("c", "b", "a"), ids(p));
	}

	@Test void a03_beforeIsExclusiveAndOmitsTotal() {
		var sut = of(new Src("1", "2026-01-01T10:00:00Z", "A"), new Src("2", "2026-01-02T10:00:00Z", "A"), new Src("3", "2026-01-03T10:00:00Z", "A"));
		var p = sut.page("2026-01-02T10:00:00Z", 25, null);
		assertEquals(List.of("1"), ids(p));
		assertNull(p.total);
	}

	@Test void a04_pageBoundaryNeverSplitsEqualTimes() {
		var sut = of(new Src("1", "2026-01-03T10:00:00Z", "A"), new Src("2", "2026-01-02T10:00:00Z", "A"), new Src("3", "2026-01-02T10:00:00Z", "A"), new Src("4", "2026-01-01T10:00:00Z", "A"));
		var p1 = sut.page(null, 2, null);
		assertEquals(List.of("1", "3", "2"), ids(p1));
		assertTrue(p1.hasMore);
		var p2 = sut.page("2026-01-02T10:00:00Z", 2, null);
		assertEquals(List.of("4"), ids(p2));
		assertFalse(p2.hasMore);
	}

	@Test void a05_kindFilter() {
		var sut = of(new Src("1", "2026-01-01T10:00:00Z", "A"), new Src("2", "2026-01-02T10:00:00Z", "B"), new Src("3", "2026-01-03T10:00:00Z", "C"));
		assertEquals(List.of("2"), ids(sut.page(null, 25, List.of("B"))));
		assertEquals(List.of("3", "2"), ids(sut.page(null, 25, List.of("B", "C"))));
		assertEquals(3, sut.page(null, 25, List.of()).entries.size());
		assertEquals(1, sut.page(null, 25, List.of("B")).total);
	}

	@Test void a06_limitClamp() {
		var sut = of(series(150));
		assertEquals(1, sut.page(null, 0, null).entries.size());
		assertEquals(1, sut.page(null, 1, null).entries.size());
		assertEquals(100, sut.page(null, 100, null).entries.size());
		var p = sut.page(null, 101, null);
		assertEquals(100, p.entries.size());
		assertTrue(p.hasMore);
		assertEquals(150, p.total);
	}

	@Test void a07_hasMoreExactBoundary() {
		var sut = of(series(3));
		assertFalse(sut.page(null, 3, null).hasMore);
		assertTrue(sut.page(null, 2, null).hasMore);
	}

	@Test void a08_emptyList() {
		var p = of().page(null, 25, null);
		assertTrue(p.entries.isEmpty());
		assertFalse(p.hasMore);
		assertEquals(0, p.total);
	}

	@Test void a09_nullBodyAndBlankCursor() {
		var p = of(new Src("1", "2026-01-01T10:00:00Z", "A")).page("  ", 25, null);
		assertNull(p.entries.get(0).bodyHtml);
		assertEquals(1, p.entries.size());
	}

	@Test void a10_badCursorAndMissingMapper() {
		var withMapper = of(new Src("1", "2026-01-01T10:00:00Z", "A"));
		var withoutMapper = TimelineEntries.of(List.of("x"));
		assertThrows(IllegalArgumentException.class, () -> withMapper.page("yesterday", 25, null));
		assertThrows(IllegalArgumentException.class, () -> withoutMapper.page(null, 25, null));
	}

	@Test void a11_mapperMayDropEntries() {
		var p = TimelineEntries.of(List.of(1, 2)).entry(i -> i == 1 ? null : TimelineEntry.of("2", "2026-01-01T10:00:00Z", "A", "x")).page(null, 25, null);
		assertEquals(List.of("2"), ids(p));
	}

	@Test void b01_entryRequiresFields() {
		assertThrows(IllegalArgumentException.class, () -> TimelineEntry.of("", "2026-01-01T10:00:00Z", "A", "x"));
		assertThrows(IllegalArgumentException.class, () -> TimelineEntry.of("1", "2026-01-01T10:00:00Z", "A", null));
	}

	@Test void b02_entryBuilder() {
		var e = TimelineEntry.of("1", "2026-01-01T10:00:00Z", "TASK", "Call back").actor("Pat").bodyHtml("<p>x</p>").href("/x").tone("warning")
			.source("Deal", "/d/1").due("2026-01-02T00:00:00Z", false).action(TimelineEntry.EntryAction.of("done", "Mark done", "/a/1/done", "PUT"));
		assertEquals("Pat", e.actor);
		assertEquals("Deal", e.source.label);
		assertEquals(false, e.done);
		assertEquals("PUT", e.actions.get(0).method);
	}
}
