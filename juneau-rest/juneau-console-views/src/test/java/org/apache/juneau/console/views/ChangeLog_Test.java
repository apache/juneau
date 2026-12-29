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

import java.time.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** {@link ChangeLog}: the ring, the watermark and the too-old answer. */
class ChangeLog_Test extends TestBase {

	private static final class Clk extends Clock {
		final AtomicLong now = new AtomicLong(1_000_000L);
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId z) { return this; }
		@Override public Instant instant() { return Instant.ofEpochMilli(now.get()); }
	}

	@Test void a01_emptyLogAnswersEmptyChangeList() {
		var log = ChangeLog.create().build();
		var r = log.since(log.watermark(), "u");
		assertTrue(r.isPresent());
		assertTrue(r.get().isEmpty());
	}

	@Test void a02_changesAfterWatermarkInOrder() {
		var log = ChangeLog.create().build();
		var w = log.watermark();
		log.upsert("1", "row1").remove("2").upsert("3", "row3");
		var c = log.since(w, "u").orElseThrow();
		assertEquals(3, c.size());
		assertFalse(c.get(0).remove());
		assertEquals("1", c.get(0).key());
		assertTrue(c.get(1).remove());
		assertEquals("3", c.get(2).key());
		assertTrue(log.since(log.watermark(), "u").orElseThrow().isEmpty());
	}

	@Test void a03_unknownOrMalformedWatermarkIsTooOld() {
		var log = ChangeLog.create().build();
		assertTrue(log.since(null, "u").isEmpty());
		assertTrue(log.since("nope", "u").isEmpty());
		assertTrue(log.since("other.5", "u").isEmpty());
		assertTrue(log.since(log.watermark().replaceAll("\\.\\d+$", ".x"), "u").isEmpty());
		assertTrue(log.since(log.watermark().replaceAll("\\.\\d+$", ".99"), "u").isEmpty());
	}

	@Test void a04_otherLogRestartIsTooOld() {
		var a = ChangeLog.create().build();
		var b = ChangeLog.create().build();
		assertTrue(b.since(a.watermark(), "u").isEmpty());
	}

	@Test void a05_entryCapDropsOldest() {
		var log = ChangeLog.create().maxEntries(2).build();
		var w0 = log.watermark();
		log.upsert("1", "a");
		var w1 = log.watermark();
		log.upsert("2", "b").upsert("3", "c");
		assertTrue(log.since(w0, "u").isEmpty());
		assertTrue(log.since(w1, "u").isPresent());
		assertEquals(2, log.since(w1, "u").orElseThrow().size());
	}

	@Test void a06_ageCapDropsOld() {
		var clk = new Clk();
		var log = ChangeLog.create().maxAge(Duration.ofMinutes(1)).clock(clk).build();
		var w0 = log.watermark();
		log.upsert("1", "a");
		clk.now.addAndGet(30_000);
		assertEquals(1, log.since(w0, "u").orElseThrow().size());
		clk.now.addAndGet(60_000);
		assertTrue(log.since(w0, "u").isEmpty());
	}

	@Test void a07_audienceFiltersUpserts() {
		var log = ChangeLog.create().build();
		var w = log.watermark();
		log.upsertTo("alice"::equals, "1", "secret").upsert("2", "open");
		assertEquals(2, log.since(w, "alice").orElseThrow().size());
		assertEquals(1, log.since(w, "bob").orElseThrow().size());
		assertEquals(1, log.since(w, null).orElseThrow().size());
	}

	@Test void a08_badBuilderValues() {
		var noEntries = ChangeLog.create().maxEntries(0);
		var noAge = ChangeLog.create().maxAge(Duration.ZERO);
		assertThrows(IllegalArgumentException.class, noEntries::build);
		assertThrows(IllegalArgumentException.class, noAge::build);
	}
}
