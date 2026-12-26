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

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

class CacheEvictor_Concurrency_Test {

	private static final int MAX = 32;
	private static final int KEYS = MAX * 4;

	private static void stop(ExecutorService pool) throws InterruptedException {
		pool.shutdownNow();
		assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS), "worker threads did not stop");
	}

	@ParameterizedTest
	@EnumSource(value = CacheEviction.class, names = {"FIFO", "CLOCK"})
	@Timeout(120)
	void a01_stress_sizeBoundAndInvariants(CacheEviction policy) throws Exception {
		var evictions = new LongAdder();
		var e = new CacheEvictor(policy, MAX, true, evictions);
		var threads = 16;
		var opsPerThread = 100_000;
		var overshoot = new AtomicInteger();
		var running = new AtomicBoolean(true);
		var pool = Executors.newFixedThreadPool(threads + 1);
		try {
			var sampler = pool.submit(() -> {
				while (running.get())
					overshoot.accumulateAndGet(e.size(), Math::max);
			});
			var futures = new ArrayList<Future<?>>();
			for (var t = 0; t < threads; t++) {
				var seed = 42L + t;
				futures.add(pool.submit(() -> {
					var r = new Random(seed);
					for (var i = 0; i < opsPerThread; i++) {
						var k = "k" + r.nextInt(KEYS);
						switch (r.nextInt(10)) {
							case 0, 1, 2, 3 -> { if (e.get(k) == null) e.putIfAbsent(k, k); }
							case 4, 5 -> e.get(k);
							case 6 -> e.put(k, k);
							case 7 -> e.remove(k);
							case 8 -> e.removeIfPresent(k);
							default -> e.putIfAbsent(k, k);
						}
					}
				}));
			}
			for (var f : futures)
				f.get();
			running.set(false);
			sampler.get();
		} finally {
			running.set(false);
			stop(pool);
		}
		assertTrue(overshoot.get() <= MAX, "size exceeded maxSize: " + overshoot.get());
		assertNull(e.checkInvariants());
		assertTrue(e.size() <= MAX);
	}

	@ParameterizedTest
	@EnumSource(value = CacheEviction.class, names = {"FIFO", "CLOCK"})
	@Timeout(60)
	void a02_sameKeyMissedByManyThreads_oneEntry(CacheEviction policy) throws Exception {
		var e = new CacheEvictor(policy, MAX, true, new LongAdder());
		var threads = 16;
		var start = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(threads);
		try {
			var futures = new ArrayList<Future<Object>>();
			for (var t = 0; t < threads; t++) {
				var mine = "v" + t;
				futures.add(pool.submit(() -> { start.await(); return e.putIfAbsent("same", mine); }));
			}
			start.countDown();
			var winners = new HashSet<>();
			for (var f : futures)
				winners.add(f.get());
			assertEquals(1, winners.size(), "every thread must see the same stored value");
		} finally {
			stop(pool);
		}
		assertEquals(1, e.size());
		assertNull(e.checkInvariants());
	}

	@ParameterizedTest
	@EnumSource(value = CacheEviction.class, names = {"FIFO", "CLOCK"})
	@Timeout(30)
	void a03_hitCompletesWhileLockIsHeld_insertBlocksUntilRelease(CacheEviction policy) throws Exception {
		var e = new CacheEvictor(policy, MAX, true, new LongAdder());
		e.putIfAbsent("a", 1);
		var lock = e.lockForTest();
		var done = new AtomicBoolean();
		var t = new Thread(() -> { e.putIfAbsent("b", 2); done.set(true); });
		lock.lock();
		try {
			assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertEquals(1, e.get("a")));
			t.start();
			t.join(300);
			assertFalse(done.get(), "insert must wait for the lock");
		} finally {
			lock.unlock();
		}
		t.join(5000);
		assertTrue(done.get());
		assertEquals(2, e.get("b"));
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 2, 4})
	@Timeout(60)
	void a04_clockSweepTerminatesWithHotEntriesAndConcurrentHitters(int max) throws Exception {
		var e = new CacheEvictor(CacheEviction.CLOCK, max, true, new LongAdder());
		var running = new AtomicBoolean(true);
		var pool = Executors.newFixedThreadPool(8);
		var hitters = new ArrayList<Future<?>>();
		try {
			for (var t = 0; t < 8; t++) {
				hitters.add(pool.submit(() -> {
					var i = 0;
					while (running.get()) {
						var k = "h" + (i++ & 3);
						if (e.get(k) == null)
							e.putIfAbsent(k, k);
					}
				}));
			}
			assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
				for (var i = 0; i < 20_000; i++)
					e.putIfAbsent("new" + i, i);
			});
			running.set(false);
			for (var f : hitters)
				f.get();
		} finally {
			running.set(false);
			stop(pool);
		}
		assertNull(e.checkInvariants());
		assertTrue(e.size() <= max);
	}

	@ParameterizedTest
	@EnumSource(value = CacheEviction.class, names = {"FIFO", "CLOCK"})
	@Timeout(60)
	void a05_putVersusEvictionRace_noMapEntryWithoutRingSlot(CacheEviction policy) throws Exception {
		var e = new CacheEvictor(policy, 8, true, new LongAdder());
		var running = new AtomicBoolean(true);
		var pool = Executors.newFixedThreadPool(8);
		try {
			var rewriters = new ArrayList<Future<?>>();
			var evictors = new ArrayList<Future<?>>();
			for (var t = 0; t < 4; t++) {
				rewriters.add(pool.submit(() -> {
					var i = 0;
					while (running.get())
						e.put("p" + (i++ & 7), i);     // rewrite existing keys
				}));
			}
			for (var t = 0; t < 4; t++) {
				var base = t * 1_000_000;
				evictors.add(pool.submit(() -> {
					for (var i = 0; i < 50_000; i++)
						e.putIfAbsent("n" + (base + i), i);   // force evictions
					return null;
				}));
			}
			// The rewriters run for as long as the evicting inserts do, so the two overlap for the whole race.
			for (var f : evictors)
				f.get();
			running.set(false);
			for (var f : rewriters)
				f.get();
		} finally {
			running.set(false);
			stop(pool);
		}
		assertNull(e.checkInvariants());
		assertTrue(e.size() <= 8);
	}

	@ParameterizedTest
	@EnumSource(value = CacheEviction.class, names = {"FIFO", "CLOCK"})
	@Timeout(60)
	void a06_evictionCounterIsExact(CacheEviction policy) throws Exception {
		var evictions = new LongAdder();
		var e = new CacheEvictor(policy, 16, true, evictions);
		var threads = 8;
		var perThread = 5_000;
		var pool = Executors.newFixedThreadPool(threads);
		try {
			var futures = new ArrayList<Future<?>>();
			for (var t = 0; t < threads; t++) {
				var base = t * 1_000_000;
				futures.add(pool.submit(() -> {
					for (var i = 0; i < perThread; i++)
						e.putIfAbsent("u" + (base + i), i);   // all keys unique, so every insert after the 16th evicts
				}));
			}
			for (var f : futures)
				f.get();
		} finally {
			stop(pool);
		}
		assertEquals((long)threads * perThread - 16, evictions.sum());
		assertEquals(16, e.size());
		assertNull(e.checkInvariants());
	}
}
