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

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/** The same eviction scenarios run against Cache2 through Cache5 via a tiny adapter. */
class CacheEviction_AllCaches_Test {

	/** Uniform view over Cache2-Cache5 keyed by one int (the other key parts are constants). */
	interface Probe {
		Integer get(int k, Supplier<Integer> s);
		Integer put(int k, Integer v);
		Integer remove(int k);
		boolean containsKey(int k);
		int size();
		void clear();
		long hits();
		long evictions();
		CacheEviction eviction();
		CacheEvictor evictor();
	}

	static Probe cache2(CacheEviction e, int max) {
		var c = Cache2.of(Integer.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(max).eviction(e).build();
		return new Probe() {
			@Override public Integer get(int k, Supplier<Integer> s) { return c.get(k, "x", s); }
			@Override public Integer put(int k, Integer v) { return c.put(k, "x", v); }
			@Override public Integer remove(int k) { return c.remove(k, "x"); }
			@Override public boolean containsKey(int k) { return c.containsKey(k, "x"); }
			@Override public int size() { return c.size(); }
			@Override public void clear() { c.clear(); }
			@Override public long hits() { return c.getCacheHits(); }
			@Override public long evictions() { return c.getCacheEvictions(); }
			@Override public CacheEviction eviction() { return c.evictionForTest(); }
			@Override public CacheEvictor evictor() { return c.evictorForTest(); }
		};
	}

	static Probe cache3(CacheEviction e, int max) {
		var c = Cache3.of(Integer.class, String.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(max).eviction(e).build();
		return new Probe() {
			@Override public Integer get(int k, Supplier<Integer> s) { return c.get(k, "x", "y", s); }
			@Override public Integer put(int k, Integer v) { return c.put(k, "x", "y", v); }
			@Override public Integer remove(int k) { return c.remove(k, "x", "y"); }
			@Override public boolean containsKey(int k) { return c.containsKey(k, "x", "y"); }
			@Override public int size() { return c.size(); }
			@Override public void clear() { c.clear(); }
			@Override public long hits() { return c.getCacheHits(); }
			@Override public long evictions() { return c.getCacheEvictions(); }
			@Override public CacheEviction eviction() { return c.evictionForTest(); }
			@Override public CacheEvictor evictor() { return c.evictorForTest(); }
		};
	}

	static Probe cache4(CacheEviction e, int max) {
		var c = Cache4.of(Integer.class, String.class, String.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(max).eviction(e).build();
		return new Probe() {
			@Override public Integer get(int k, Supplier<Integer> s) { return c.get(k, "x", "y", "z", s); }
			@Override public Integer put(int k, Integer v) { return c.put(k, "x", "y", "z", v); }
			@Override public Integer remove(int k) { return c.remove(k, "x", "y", "z"); }
			@Override public boolean containsKey(int k) { return c.containsKey(k, "x", "y", "z"); }
			@Override public int size() { return c.size(); }
			@Override public void clear() { c.clear(); }
			@Override public long hits() { return c.getCacheHits(); }
			@Override public long evictions() { return c.getCacheEvictions(); }
			@Override public CacheEviction eviction() { return c.evictionForTest(); }
			@Override public CacheEvictor evictor() { return c.evictorForTest(); }
		};
	}

	static Probe cache5(CacheEviction e, int max) {
		var c = Cache5.of(Integer.class, String.class, String.class, String.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(max).eviction(e).build();
		return new Probe() {
			@Override public Integer get(int k, Supplier<Integer> s) { return c.get(k, "a", "b", "c", "d", s); }
			@Override public Integer put(int k, Integer v) { return c.put(k, "a", "b", "c", "d", v); }
			@Override public Integer remove(int k) { return c.remove(k, "a", "b", "c", "d"); }
			@Override public boolean containsKey(int k) { return c.containsKey(k, "a", "b", "c", "d"); }
			@Override public int size() { return c.size(); }
			@Override public void clear() { c.clear(); }
			@Override public long hits() { return c.getCacheHits(); }
			@Override public long evictions() { return c.getCacheEvictions(); }
			@Override public CacheEviction eviction() { return c.evictionForTest(); }
			@Override public CacheEvictor evictor() { return c.evictorForTest(); }
		};
	}

	static Stream<Arguments> caches() {
		return Stream.of(
			Arguments.of("Cache2", (BiFunction<CacheEviction,Integer,Probe>)CacheEviction_AllCaches_Test::cache2),
			Arguments.of("Cache3", (BiFunction<CacheEviction,Integer,Probe>)CacheEviction_AllCaches_Test::cache3),
			Arguments.of("Cache4", (BiFunction<CacheEviction,Integer,Probe>)CacheEviction_AllCaches_Test::cache4),
			Arguments.of("Cache5", (BiFunction<CacheEviction,Integer,Probe>)CacheEviction_AllCaches_Test::cache5)
		);
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a01_default_clearAll_sameAsToday(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		var c = f.apply(CacheEviction.CLEAR_ALL, 3);
		for (var k = 0; k < 4; k++)
			c.get(k, () -> 1);
		assertEquals(4, c.size());
		c.get(4, () -> 1);
		assertEquals(1, c.size());
		assertEquals(4, c.evictions());
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a02_fifo(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		var c = f.apply(CacheEviction.FIFO, 3);
		for (var k = 0; k < 3; k++)
			c.get(k, () -> 1);
		c.get(0, () -> 1);
		c.get(3, () -> 1);
		assertEquals(3, c.size());
		assertFalse(c.containsKey(0));
		assertEquals(1, c.hits());
		assertEquals(1, c.evictions());
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a03_clock(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		var c = f.apply(CacheEviction.CLOCK, 3);
		for (var k = 0; k < 3; k++)
			c.get(k, () -> 1);
		c.get(0, () -> 1);
		c.get(3, () -> 1);
		assertTrue(c.containsKey(0));
		assertFalse(c.containsKey(1));
		assertEquals(3, c.size());
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a04_putRemoveClear_nullSupplier(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		var c = f.apply(CacheEviction.CLOCK, 2);
		assertNull(c.put(1, 10));
		assertEquals(10, c.put(1, 11));
		assertEquals(11, c.remove(1));
		assertNull(c.get(2, () -> null));
		assertEquals(0, c.size());
		c.put(3, 1);
		c.clear();
		assertEquals(0, c.size());
		assertNull(c.evictor().checkInvariants());
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a05_stress(String name, BiFunction<CacheEviction,Integer,Probe> f) throws Exception {
		for (var policy : new CacheEviction[]{CacheEviction.FIFO, CacheEviction.CLOCK}) {
			var c = f.apply(policy, 32);
			var pool = Executors.newFixedThreadPool(8);
			try {
				var fs = new ArrayList<Future<?>>();
				for (var t = 0; t < 8; t++) {
					var seed = 3L + t;
					fs.add(pool.submit(() -> {
						var r = new Random(seed);
						for (var i = 0; i < 30_000; i++) {
							var k = r.nextInt(128);
							switch (r.nextInt(6)) {
								case 0 -> c.remove(k);
								case 1 -> c.put(k, i);
								default -> c.get(k, () -> 1);
							}
							assertTrue(c.size() <= 32);
						}
					}));
				}
				for (var x : fs)
					x.get();
			} finally {
				pool.shutdownNow();
			}
			assertNull(c.evictor().checkInvariants());
		}
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a06_defaultsAndCounters(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		assertSame(CacheEviction.CLEAR_ALL, f.apply(CacheEviction.CLEAR_ALL, 3).eviction());
		assertSame(CacheEviction.FIFO, f.apply(CacheEviction.FIFO, 3).eviction());
		assertNull(f.apply(CacheEviction.CLEAR_ALL, 3).evictor());
	}

	@Test void b01_explicitWeakWithExplicitEvictionThrows() {
		var b1 = Cache2.of(Integer.class, String.class, Integer.class).weak().fifo();
		assertThrows(IllegalArgumentException.class, b1::build);
		var b2 = Cache3.of(Integer.class, String.class, String.class, Integer.class).clock().cacheMode(CacheMode.WEAK);
		assertThrows(IllegalArgumentException.class, b2::build);
		var b3 = Cache4.of(Integer.class, String.class, String.class, String.class, Integer.class).weak().clock();
		assertThrows(IllegalArgumentException.class, b3::build);
		var b4 = Cache5.of(Integer.class, String.class, String.class, String.class, String.class, Integer.class).fifo().weak();
		assertThrows(IllegalArgumentException.class, b4::build);
	}

	@Test void b02_explicitMaxSizeBelowOneWithExplicitEvictionThrows() {
		var b5 = Cache2.of(Integer.class, String.class, Integer.class).maxSize(0).fifo();
		assertThrows(IllegalArgumentException.class, b5::build);
		var b6 = Cache3.of(Integer.class, String.class, String.class, Integer.class).clock().maxSize(-1);
		assertThrows(IllegalArgumentException.class, b6::build);
		var b7 = Cache4.of(Integer.class, String.class, String.class, String.class, Integer.class).maxSize(0).clock();
		assertThrows(IllegalArgumentException.class, b7::build);
		var b8 = Cache5.of(Integer.class, String.class, String.class, String.class, String.class, Integer.class).fifo().maxSize(0);
		assertThrows(IllegalArgumentException.class, b8::build);
	}

	@Test void b03_noneModeIgnoresEviction() {
		assertSame(CacheEviction.CLEAR_ALL, Cache2.of(Integer.class, String.class, Integer.class).cacheMode(CacheMode.NONE).fifo().build().evictionForTest());
		assertSame(CacheEviction.CLEAR_ALL, Cache5.of(Integer.class, String.class, String.class, String.class, String.class, Integer.class).cacheMode(CacheMode.NONE).clock().build().evictionForTest());
	}

	@Test void b04_threadLocal_perThreadStateAndCleanup() throws Exception {
		var c2 = Cache2.of(Integer.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).fifo().threadLocal().build();
		var c5 = Cache5.of(Integer.class, String.class, String.class, String.class, String.class, Integer.class).cacheMode(CacheMode.FULL).maxSize(2).clock().threadLocal().build();
		for (var k = 0; k < 3; k++) {
			c2.get(k, "x", () -> 1);
			c5.get(k, "a", "b", "c", "d", () -> 1);
		}
		assertEquals(2, c2.size());
		assertEquals(2, c5.size());
		var other = new int[] { -1, -1 };
		var t = new Thread(() -> { other[0] = c2.size(); other[1] = c5.size(); });
		t.start();
		t.join();
		assertEquals(0, other[0]);
		assertEquals(0, other[1]);
		assertEquals(0, c2.evictorForTest().lockAcquisitions.sum());
		c2.cleanup();
		c5.cleanup();
		assertEquals(0, c2.size());
		assertEquals(0, c5.size());
	}

	@ParameterizedTest(name = "{0}") @MethodSource("caches")
	void a07_presentKeyWithNullSupplier_returnsCachedValue(String name, BiFunction<CacheEviction,Integer,Probe> f) {
		var c = f.apply(CacheEviction.FIFO, 3);
		c.put(1, 5);
		assertEquals(5, c.get(1, () -> null));
		assertEquals(1, c.hits());
	}
}
