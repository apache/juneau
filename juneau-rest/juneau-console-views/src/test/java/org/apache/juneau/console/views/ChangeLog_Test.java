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
import java.util.*;
import java.util.concurrent.*;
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
	@Test void a09_watermarkAtDroppedBoundaryAnswersEmptyList() {
		var log = ChangeLog.create().maxEntries(2).build();
		log.upsert("1", "a").upsert("2", "b");
		var held = log.watermark();
		log.upsert("3", "c");
		// "1" was dropped; the client holds a watermark at seq 2, which equals droppedThrough only after "2" is dropped too.
		log.upsert("4", "d");
		var atBoundary = log.since(held, "u");
		assertTrue(atBoundary.isPresent());
		assertEquals(2, atBoundary.get().size());
		log.upsert("5", "e");
		assertTrue(log.since(held, "u").isEmpty());
		var edge = ChangeLog.create().maxEntries(1).build();
		edge.upsert("1", "a");
		var w = edge.watermark();
		edge.upsert("2", "b");
		assertEquals(1, edge.since(w, "u").orElseThrow().size());
		var dropped = edge.since(w.replaceAll("\\.\\d+$", ".0"), "u");
		assertTrue(dropped.isEmpty());
	}

	@Test void a10_ageTrimOfEveryEntryKeepsCurrentWatermarkAnswerable() {
		var clk = new Clk();
		var log = ChangeLog.create().maxAge(Duration.ofMinutes(1)).clock(clk).build();
		log.upsert("1", "a").upsert("2", "b");
		var held = log.watermark();
		clk.now.addAndGet(120_000);
		var r = log.since(held, "u");
		assertTrue(r.isPresent());
		assertTrue(r.get().isEmpty());
		log.upsert("3", "c");
		assertEquals(1, log.since(held, "u").orElseThrow().size());
	}

	@Test void a11_removeReachesEveryPrincipal() {
		var log = ChangeLog.create().build();
		var w = log.watermark();
		log.upsertTo("alice"::equals, "1", "secret").remove("1");
		for (var who : new String[] {"alice", "bob", null}) {
			var c = log.since(w, who).orElseThrow();
			assertTrue(c.get(c.size() - 1).remove());
		}
		assertEquals(1, log.since(w, "bob").orElseThrow().size());
	}

	@Test void a12_upsertThenRemoveReplaysInOrder() {
		var log = ChangeLog.create().build();
		var w = log.watermark();
		log.upsertTo(p -> true, "7", "row").remove("7").upsertTo(p -> true, "7", "again");
		var c = log.since(w, "u").orElseThrow();
		assertEquals(3, c.size());
		assertFalse(c.get(0).remove());
		assertTrue(c.get(1).remove());
		assertFalse(c.get(2).remove());
		assertEquals("again", c.get(2).row());
	}

	@Test void a13_concurrentWritersAndReaderLoseNothing() throws Exception {
		var log = ChangeLog.create().maxEntries(100_000).build();
		var w = log.watermark();
		var writers = 4;
		var perWriter = 500;
		var pool = Executors.newFixedThreadPool(writers + 1);
		try {
			var go = new CountDownLatch(1);
			var futures = new ArrayList<Future<?>>();
			for (var t = 0; t < writers; t++) {
				var id = t;
				futures.add(pool.submit(() -> {
					go.await();
					for (var i = 0; i < perWriter; i++)
						log.upsert(id + "-" + i, "r");
					return null;
				}));
			}
			var reads = pool.submit(() -> {
				go.await();
				for (var i = 0; i < 200; i++)
					assertTrue(log.since(w, "u").isPresent());
				return null;
			});
			go.countDown();
			for (var f : futures)
				f.get();
			reads.get();
		} finally {
			pool.shutdownNow();
		}
		var all = log.since(w, "u").orElseThrow();
		assertEquals(writers * perWriter, all.size());
		assertEquals(writers * perWriter, all.stream().map(ChangeSource.Change::key).distinct().count());
	}
}
