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
package org.apache.juneau.commons.collections;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.concurrent.atomic.*;

import org.junit.jupiter.api.*;

class CacheEvictor_Test {

	private final LongAdder evictions = new LongAdder();

	private CacheEvictor fifo(int max) {
		return new CacheEvictor(CacheEviction.FIFO, max, true, evictions);
	}

	private CacheEvictor clock(int max) {
		return new CacheEvictor(CacheEviction.CLOCK, max, true, evictions);
	}

	private static void fill(CacheEvictor e, String... keys) {
		for (var k : keys)
			e.putIfAbsent(k, k.hashCode());
	}

	@Test void a01_fifo_evictsOldestAtBound() {
		var e = fifo(3);
		fill(e, "a", "b", "c", "d");
		assertNull(e.get("a"));
		assertNotNull(e.get("b"));
		assertNotNull(e.get("c"));
		assertNotNull(e.get("d"));
		assertEquals(3, e.size());
		assertEquals(1, evictions.sum());
		assertNull(e.checkInvariants());
	}

	@Test void a02_fifo_readsDoNotSaveEntries() {
		var e = fifo(3);
		fill(e, "a", "b", "c");
		e.get("a");
		fill(e, "d");
		assertNull(e.get("a"));
	}

	@Test void a03_maxSizeOne_holdsLatest() {
		var e = fifo(1);
		fill(e, "a", "b", "c");
		assertEquals(1, e.size());
		assertNotNull(e.get("c"));
		assertNull(e.get("a"));
		assertNull(e.checkInvariants());
	}

	@Test void a04_putOnExistingKeyReplacesValueAndKeepsOrder() {
		var e = fifo(3);
		fill(e, "a", "b", "c");
		assertEquals("a".hashCode(), e.put("a", 99));
		assertEquals(99, e.get("a"));
		fill(e, "d");
		assertNull(e.get("a"));      // a was still the oldest
		assertNull(e.checkInvariants());
	}

	@Test void a05_putOfNewKeyIsBounded() {
		var e = fifo(2);
		assertNull(e.put("a", 1));
		assertNull(e.put("b", 2));
		assertNull(e.put("c", 3));
		assertEquals(2, e.size());
		assertNull(e.get("a"));
	}

	@Test void a06_removeLeavesHole_reinsertedKeyIsNewest() {
		var e = fifo(3);
		fill(e, "a", "b", "c");
		assertEquals("b".hashCode(), e.remove("b"));
		fill(e, "b");          // takes ring[hand]: evicts a, b is now newest
		assertNull(e.get("a"));
		fill(e, "x");          // takes the hole, evicts nothing
		assertEquals(3, e.size());
		fill(e, "y");          // evicts c (oldest remaining), not b
		assertNull(e.get("c"));
		assertNotNull(e.get("b"));
		fill(e, "z");          // now b is the oldest
		assertNull(e.get("b"));
		assertNull(e.checkInvariants());
	}

	@Test void a07_clearResetsRing() {
		var e = fifo(3);
		fill(e, "a", "b", "c", "d");
		e.clear();
		assertEquals(0, e.size());
		var before = evictions.sum();
		fill(e, "a", "b", "c");
		assertEquals(before, evictions.sum());   // no eviction after clear
		assertNull(e.checkInvariants());
	}

	@Test void a08_hugeMaxSizeDoesNotAllocateHugeRing() {
		var e = fifo(Integer.MAX_VALUE);
		fill(e, "a");
		assertTrue(e.ringLength() <= 16, "ringLength=" + e.ringLength());
	}

	@Test void a09_ringGrowsByDoublingUpToMaxSize() {
		var e = fifo(100);
		for (var i = 0; i < 100; i++)
			e.putIfAbsent("k" + i, i);
		assertEquals(100, e.ringLength());
		assertEquals(100, e.size());
		assertEquals(0, evictions.sum());
		e.putIfAbsent("one-more", 1);
		assertEquals(100, e.size());
		assertEquals(1, evictions.sum());
		assertNull(e.checkInvariants());
	}

	@Test void a10_removeIfPresent_absentKeyTakesNoLock() {
		var e = fifo(3);
		fill(e, "a");
		var before = e.lockAcquisitions.sum();
		e.removeIfPresent("zzz");
		assertEquals(before, e.lockAcquisitions.sum());
		e.removeIfPresent("a");
		assertEquals(before + 1, e.lockAcquisitions.sum());
		assertEquals(0, e.size());
		assertNull(e.checkInvariants());
	}

	@Test void a11_putIfAbsent_returnsExistingValue() {
		var e = fifo(3);
		assertEquals(1, e.putIfAbsent("a", 1));
		assertEquals(1, e.putIfAbsent("a", 2));
		assertEquals(1, e.size());
	}

	@Test void a12_hitDoesNotTakeLock() {
		var e = fifo(3);
		fill(e, "a");
		var before = e.lockAcquisitions.sum();
		e.get("a");
		e.get("missing");
		assertEquals(before, e.lockAcquisitions.sum());
	}

	@Test void a13_unsynchronizedVariant_worksWithoutLock() {
		var e = new CacheEvictor(CacheEviction.FIFO, 2, false, evictions);
		fill(e, "a", "b", "c");
		assertEquals(2, e.size());
		assertEquals(0, e.lockAcquisitions.sum());
		assertNull(e.checkInvariants());
	}

	@Test void a14_clearAllPolicyIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> new CacheEvictor(CacheEviction.CLEAR_ALL, 3, true, evictions));
	}

	@Test void c01_clock_hitSurvivesNextEviction() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		e.get("a");
		fill(e, "d");
		assertNotNull(e.get("a"));
		assertNull(e.get("b"));
		assertNotNull(e.get("c"));
		assertNotNull(e.get("d"));
		assertNull(e.checkInvariants());
	}

	@Test void c02_clock_allReferenced_firstEntryEvictedAfterOneRevolution() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		e.get("a");
		e.get("b");
		e.get("c");
		fill(e, "d");
		assertNull(e.get("a"));
		assertNotNull(e.get("b"));
		assertNotNull(e.get("c"));
		assertNotNull(e.get("d"));
		assertEquals(1, evictions.sum());
		assertNull(e.checkInvariants());
	}

	@Test void c03_clock_flagIsClearedOnceTheHandPasses() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		e.get("a");
		fill(e, "d");              // a spared (flag cleared), b evicted
		fill(e, "e");              // evicts c (unreferenced)
		assertNull(e.get("c"));
		// get() above did not touch a; its flag is clear, so the next eviction takes it
		fill(e, "f");
		assertNull(e.get("a"));
		assertNull(e.checkInvariants());
	}

	@Test void c04_clock_smallHotRingTerminates() {
		var e = clock(1);
		fill(e, "a");
		e.get("a");
		fill(e, "b");
		assertNull(e.get("a"));
		assertNotNull(e.get("b"));
		assertNull(e.checkInvariants());
	}

	@Test void c05_clock_putOnExistingKeySetsFlagAndReplacesValue() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		assertEquals("a".hashCode(), e.put("a", 99));
		fill(e, "d");
		assertEquals(99, e.get("a"));
		assertNull(e.get("b"));
		assertNull(e.checkInvariants());
	}

	@Test void c06_clock_removeThenReinsert() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		assertEquals("b".hashCode(), e.remove("b"));
		assertNull(e.get("b"));
		fill(e, "b");          // takes ring[hand]: a is unreferenced, so it is evicted; b is now newest
		assertNotNull(e.get("b"));
		assertNull(e.get("a"));
		assertEquals(2, e.size());
		fill(e, "x");          // the hand reaches the hole: taken without evicting
		assertEquals(3, e.size());
		assertEquals(1, evictions.sum());
		assertNull(e.checkInvariants());
	}

	@Test void c07_clock_containsValueSeesThroughSlot() {
		var e = clock(3);
		e.putIfAbsent("a", "va");
		assertTrue(e.containsValue("va"));
		assertFalse(e.containsValue("nope"));
	}

	@Test void c08_clock_putIfAbsentReturnsUnwrappedWinner() {
		var e = clock(3);
		assertEquals("x", e.putIfAbsent("a", "x"));
		assertEquals("x", e.putIfAbsent("a", "y"));
		assertEquals("x", e.get("a"));
	}

	@Test void c09_clock_evictedSlotReaderStillSeesItsOwnValue() {
		var e = clock(1);
		e.putIfAbsent("a", "va");
		var seen = e.get("a");        // value read before eviction
		e.putIfAbsent("b", "vb");     // evicts a
		assertEquals("va", seen);
		assertNull(e.get("a"));
		assertEquals("vb", e.get("b"));
	}

	@Test void c10_clock_sweepStopsAtHoleAfterPassingReferencedEntries() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		fill(e, "d");              // evicts a, hand now at 1 (b)
		e.remove("c");             // hole at index 2
		e.get("b");
		fill(e, "x");              // sweep clears b, stops at the hole, evicts nothing
		assertEquals(1, evictions.sum());
		assertEquals(3, e.size());
		assertNotNull(e.get("b"));
		assertNotNull(e.get("d"));
		assertNotNull(e.get("x"));
		fill(e, "y");              // the gets above referenced d, b and x: one full revolution, then d (at the hand) goes
		assertNull(e.get("d"));
		assertEquals(2, evictions.sum());
		assertEquals(3, e.size());
		assertNull(e.checkInvariants());
	}

	@Test void c11_clock_sweepIsBoundedWhenHittersReReferenceEveryEntry() {
		var e = clock(3);
		fill(e, "a", "b", "c");
		e.get("a");
		e.get("b");
		e.get("c");
		// Worst-case hitters: every flag is set again after each sweep step, so an unbounded sweep would never end.
		e.sweepStepHook = () -> { e.get("a"); e.get("b"); e.get("c"); };
		// Preemptive: an unbounded sweep is a busy loop that a same-thread @Timeout cannot interrupt.
		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> fill(e, "d"));
		e.sweepStepHook = null;
		assertNull(e.get("a"));   // after one revolution the entry at the hand goes regardless of its flag
		assertEquals(1, evictions.sum());
		assertEquals(3, e.size());
		assertNull(e.checkInvariants());
	}
}
