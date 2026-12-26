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
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.utils.*;
import org.junit.jupiter.api.*;

class Cache_Eviction_Test {

	@Test void a01_defaultIsClearAll() {
		var c = Cache.of(String.class, Integer.class).build();
		assertSame(CacheEviction.CLEAR_ALL, c.evictionForTest());
	}

	@Test void a02_builderMethods() {
		assertSame(CacheEviction.FIFO, Cache.of(String.class, Integer.class).fifo().build().evictionForTest());
		assertSame(CacheEviction.CLOCK, Cache.of(String.class, Integer.class).clock().build().evictionForTest());
		assertSame(CacheEviction.FIFO, Cache.of(String.class, Integer.class).eviction(CacheEviction.FIFO).build().evictionForTest());
	}

	@Test void a03_noneIgnoresEviction() {
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.NONE).fifo().build();
		assertSame(CacheEviction.CLEAR_ALL, c.evictionForTest());
	}

	@Test void a04_explicitWeakWithExplicitEvictionThrows_inEitherOrder() {
		var b1 = Cache.of(String.class, Integer.class).weak().fifo();
		assertThrows(IllegalArgumentException.class, b1::build);
		var b2 = Cache.of(String.class, Integer.class).clock().cacheMode(CacheMode.WEAK);
		assertThrows(IllegalArgumentException.class, b2::build);
	}

	@Test void a05_explicitMaxSizeBelowOneWithExplicitEvictionThrows() {
		var b3 = Cache.of(String.class, Integer.class).maxSize(0).fifo();
		assertThrows(IllegalArgumentException.class, b3::build);
		var b4 = Cache.of(String.class, Integer.class).clock().maxSize(-5);
		assertThrows(IllegalArgumentException.class, b4::build);
	}

	@Test void a06_clearAllAcceptsAnyMaxSize() {
		assertSame(CacheEviction.CLEAR_ALL, Cache.of(String.class, Integer.class).maxSize(0).build().evictionForTest());
	}

	@Test void a07_maxSizeOneIsValid() {
		assertSame(CacheEviction.CLOCK, Cache.of(String.class, Integer.class).maxSize(1).clock().build().evictionForTest());
	}

	@Test void b01_getCacheHitsReturnsLong() throws Exception {
		assertEquals(long.class, Cache.class.getMethod("getCacheHits").getReturnType());
	}

	@Test void b02_missesAndEvictionsCounted_clearAll() {
		var c = Cache.of(String.class, Integer.class).maxSize(3).build();
		for (var k : new String[]{"a", "b", "c", "d"})
			c.get(k, () -> 1);                 // size reaches 4 (maxSize + 1); no eviction yet
		assertEquals(0, c.getCacheEvictions());
		assertEquals(4, c.missesForTest());
		c.get("e", () -> 1);                   // size 4 > 3: clears 4 entries
		assertEquals(4, c.getCacheEvictions());
		assertEquals(5, c.missesForTest());
		c.get("e", () -> 1);
		assertEquals(1, c.getCacheHits());
		c.clear();                             // explicit clear does not count
		assertEquals(4, c.getCacheEvictions());
	}

	@Test void b03_clearAllReturnsInsertRaceWinner() throws Exception {
		var c = Cache.of(String.class, String.class).build();
		var inSupplier = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var slow = new AtomicReference<String>();
		var t = new Thread(() -> slow.set(c.get("k", () -> {
			inSupplier.countDown();
			try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
			return "loser";
		})));
		t.start();
		inSupplier.await();
		assertEquals("winner", c.get("k", () -> "winner"));
		release.countDown();
		t.join();
		assertEquals("winner", slow.get());
	}

	private static Cache<String,Integer> cache(CacheEviction e, int max) {
		return Cache.of(String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(max).eviction(e).build();
	}

	@Test void c01_clearAllBehaviourUnchanged() {
		var c = cache(CacheEviction.CLEAR_ALL, 3);
		for (var k : new String[]{"a", "b", "c", "d"})
			c.get(k, () -> 1);
		assertEquals(4, c.size());
		c.get("e", () -> 1);
		assertEquals(1, c.size());
	}

	@Test void c02_fifoEvictsOldestAndStaysWithinBound() {
		var c = cache(CacheEviction.FIFO, 3);
		for (var k : new String[]{"a", "b", "c"})
			c.get(k, () -> 1);
		c.get("a", () -> 1);                       // hit; FIFO ignores it
		c.get("d", () -> 1);
		assertEquals(3, c.size());
		assertFalse(c.containsKey("a"));
		assertTrue(c.containsKey("d"));
		assertEquals(1, c.getCacheEvictions());
		assertEquals(1, c.getCacheHits());
	}

	@Test void c03_clockKeepsReadEntry() {
		var c = cache(CacheEviction.CLOCK, 3);
		for (var k : new String[]{"a", "b", "c"})
			c.get(k, () -> 1);
		c.get("a", () -> 1);
		c.get("d", () -> 1);
		assertTrue(c.containsKey("a"));
		assertFalse(c.containsKey("b"));
		assertEquals(3, c.size());
	}

	@Test void c04_getWithDefaultSupplier() {
		var c = Cache.of(String.class, Integer.class).maxSize(2).clock().supplier(String::length).build();
		assertEquals(3, c.get("abc"));
		assertEquals(3, c.get("abc"));
		assertEquals(1, c.getCacheHits());
		assertEquals(1, c.missesForTest());
	}

	@Test void c05_arrayAndNullKeys() {
		var c = Cache.of(String[].class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).fifo().build();
		c.get(new String[]{"a"}, () -> 1);
		c.get(new String[]{"a"}, () -> 2);                  // content-equal: hit
		assertEquals(1, c.getCacheHits());
		c.get(null, () -> 3);
		c.get(null, () -> 4);                               // null key cached and hit
		assertEquals(2, c.getCacheHits());
		c.get(new String[]{"z"}, () -> 5);                  // evicts the array key that holds "a"
		assertFalse(c.containsKey(new String[]{"a"}));
		assertEquals(2, c.size());
		assertEquals(3, c.get(null, () -> 99));             // null key survived
	}

	@Test void c06_putRemoveClearContainsValue() {
		var c = cache(CacheEviction.CLOCK, 2);
		assertNull(c.put("a", 1));
		assertNull(c.put("b", 2));
		assertNull(c.put("c", 3));                          // bounded: evicts
		assertEquals(2, c.size());
		assertEquals(3, c.put("c", 33));
		assertTrue(c.containsValue(33));
		assertEquals(33, c.remove("c"));
		assertNull(c.put("x", null));                       // put of null is a remove
		c.clear();
		assertEquals(0, c.size());
		assertTrue(c.isEmpty());
	}

	@Test void c07_nullSupplierResult_notCached_andRemovesExisting_withoutLockWhenAbsent() {
		var c = cache(CacheEviction.FIFO, 3);
		var locks = c.evictorForTest().lockAcquisitions;
		assertNull(c.get("x", () -> null));
		assertEquals(0, c.size());
		assertEquals(0, locks.sum());                       // absent key: no lock
		var before = new AtomicLong();
		assertNull(c.get("y", () -> { c.put("y", 1); before.set(locks.sum()); return null; }));   // inserted during the supplier: removed under the lock
		assertFalse(c.containsKey("y"));
		assertTrue(locks.sum() > before.get());
	}

	@Test void c08_hitTakesNoLock() {
		var c = cache(CacheEviction.CLOCK, 3);
		c.get("a", () -> 1);
		var lock = c.evictorForTest().lockForTest();
		lock.lock();
		try {
			assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertEquals(1, c.get("a", () -> 9)));
		} finally {
			lock.unlock();
		}
	}

	@Test void c09_threadLocal_perThreadStateAndCleanup() throws Exception {
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).fifo().threadLocal().build();
		c.get("a", () -> 1);
		c.get("b", () -> 1);
		c.get("c", () -> 1);
		assertEquals(2, c.size());
		var other = new AtomicInteger(-1);
		var t = new Thread(() -> other.set(c.size()));
		t.start();
		t.join();
		assertEquals(0, other.get());
		assertEquals(0, c.evictorForTest().lockAcquisitions.sum());   // no lock in thread-local mode
		c.cleanup();
		assertEquals(0, c.size());
	}

	@Test void c10_noneModeStillBypasses() {
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.NONE).fifo().build();
		var n = new AtomicInteger();
		c.get("a", n::incrementAndGet);
		c.get("a", n::incrementAndGet);
		assertEquals(2, n.get());
	}

	@Test void c12_clock_threadLocal() throws Exception {
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(3).clock().threadLocal().build();
		for (var k : new String[]{"a", "b", "c"})
			c.get(k, () -> 1);
		c.get("a", () -> 1);
		c.get("d", () -> 1);
		assertTrue(c.containsKey("a"));
		assertFalse(c.containsKey("b"));
		assertEquals(3, c.size());
		var other = new AtomicInteger(-1);
		var t = new Thread(() -> other.set(c.size()));
		t.start();
		t.join();
		assertEquals(0, other.get());
		assertEquals(0, c.evictorForTest().lockAcquisitions.sum());
		assertNull(c.evictorForTest().checkInvariants());
	}

	@Test void c13_supplierThrows_evictingPath_leavesNoEntryAndNoLock() {
		for (var policy : new CacheEviction[]{CacheEviction.FIFO, CacheEviction.CLOCK}) {
			var c = cache(policy, 2);
			assertThrows(IllegalStateException.class, () -> c.get("a", () -> { throw new IllegalStateException("boom"); }));
			assertFalse(c.containsKey("a"));
			assertEquals(0, c.size());
			assertFalse(c.evictorForTest().lockForTest().isLocked());
			assertEquals(5, c.get("a", () -> 5));
		}
	}

	@Test void c14_fifoPutReplacingExistingKey_noEvictionRingOrderUnchanged() {
		var c = cache(CacheEviction.FIFO, 3);
		for (var k : new String[]{"a", "b", "c"})
			c.get(k, () -> 1);
		assertEquals(1, c.put("a", 10));                    // replace: no eviction
		assertEquals(0, c.getCacheEvictions());
		assertEquals(3, c.size());
		c.get("d", () -> 1);                                // "a" is still the oldest
		assertFalse(c.containsKey("a"));
		assertTrue(c.containsKey("b"));
		assertEquals(1, c.getCacheEvictions());
		assertNull(c.evictorForTest().checkInvariants());
	}

	@Test void c15_getWithDefaultSupplier_threadLocalEvicting() {
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).fifo().threadLocal().supplier(String::length).build();
		assertEquals(3, c.get("abc"));
		assertEquals(3, c.get("abc"));
		assertEquals(1, c.getCacheHits());
		assertEquals(1, c.missesForTest());
		assertEquals(2, c.get("ab"));
		assertEquals(1, c.get("a"));                        // evicts "abc"
		assertFalse(c.containsKey("abc"));
		assertEquals(2, c.size());
	}

	@Test void c16_logOnExit_messageText() throws Exception {
		var id = "evictionLogTest";
		var c = Cache.of(String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).fifo().logOnExit(id).build();
		c.get("a", () -> 1);
		c.get("a", () -> 1);
		c.get("b", () -> 1);
		c.get("c", () -> 1);
		var f = SystemUtils.class.getDeclaredField("SHUTDOWN_MESSAGES");
		f.setAccessible(true);
		@SuppressWarnings("unchecked")
		var messages = (List<Supplier<String>>)f.get(null);
		var found = messages.stream().map(Supplier::get).filter(m -> m.startsWith(id + ":")).findFirst().orElse(null);
		assertEquals(id + ":  hits=1, misses=3, evictions=1", found);
	}

	@Test @Timeout(120) void c11_stress_boundAndInvariants() throws Exception {
		for (var policy : new CacheEviction[]{CacheEviction.FIFO, CacheEviction.CLOCK}) {
			var c = cache(policy, 32);
			var gets = new AtomicLong();
			var worst = new AtomicInteger();
			var running = new AtomicBoolean(true);
			var pool = Executors.newFixedThreadPool(17);
			try {
				var sampler = pool.submit(() -> { while (running.get() && ! Thread.currentThread().isInterrupted()) worst.accumulateAndGet(c.size(), Math::max); });
				var fs = new ArrayList<Future<?>>();
				for (var t = 0; t < 16; t++) {
					var seed = 7L + t;
					fs.add(pool.submit(() -> {
						var r = new Random(seed);
						for (var i = 0; i < 50_000; i++) {
							var k = "k" + r.nextInt(128);
							switch (r.nextInt(8)) {
								case 0 -> c.remove(k);
								case 1 -> c.put(k, i);
								case 2 -> { gets.incrementAndGet(); c.get(k, () -> null); }
								default -> { gets.incrementAndGet(); c.get(k, () -> 1); }
							}
						}
					}));
				}
				for (var f : fs)
					f.get();
				running.set(false);
				sampler.get();
			} finally {
				running.set(false);
				pool.shutdownNow();
			}
			assertTrue(worst.get() <= 32, policy + " size " + worst.get());
			assertNull(c.evictorForTest().checkInvariants());
			assertEquals(gets.get(), c.getCacheHits() + c.missesForTest(), policy + " hits + misses vs gets");
		}
	}
}
