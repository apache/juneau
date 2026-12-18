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
package org.apache.juneau.microbench.runtime;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.commons.collections.*;
import org.apache.juneau.microbench.runtime.legacy.*;
import org.openjdk.jmh.annotations.*;

/**
 * Hit-path costs of the cache eviction policies, measured against frozen copies of the pre-policy caches.
 *
 * <p>
 * The cache is pre-filled to exactly its maximum size, so every call is a hit.  <c>microbench.py</c> always adds
 * <c>-prof gc</c>; it has no thread option, so run the thread variants by passing JMH's <c>-t</c> through
 * <c>-Dmicrobench.args</c> (see <c>scripts/microbench.md</c>).
 *
 * <h5 class='section'>Running:</h5>
 * <pre class='bconsole'>
 * 	$ python3 scripts/microbench.py runtime --include 'CacheEvictionBenchmark.*'
 * 	$ mvn -pl juneau-integration-tests -Pmicrobench-runtime process-test-classes \
 * 		-Dmicrobench.args="CacheEvictionBenchmark.* -t 4 -prof gc"
 * </pre>
 *
 * @since 10.0.1
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class CacheEvictionBenchmark {

	static final int N = 1000;

	/** Per-thread cursor so threads walk the key space independently. */
	@State(Scope.Thread)
	public static class Cursor {
		int i;

		int next() {
			if (++i == N)
				i = 0;
			return i;
		}
	}

	String[] keys, keys2;
	LegacyCache<String,Integer> legacy;
	Cache<String,Integer> clearAll, fifo, clock;
	LegacyCache2<String,Class<?>,Integer> legacy2;
	Cache2<String,Class<?>,Integer> clearAll2, fifo2, clock2;
	Cache<String[],Integer> clockArray;
	Class<?>[] classes = { String.class, Integer.class, Long.class, Map.class };

	/** Builds and fills every cache variant to its maximum size. */
	@Setup
	@SuppressWarnings({
		"unchecked" // Class literal generic cast for the benchmark's key type
	})
	public void setup() {
		keys = new String[N];
		keys2 = new String[N];
		for (var i = 0; i < N; i++) {
			keys[i] = "key-" + i;
			keys2[i] = "key-" + i + i;
		}
		var cc = (Class<Class<?>>)(Class<?>)Class.class;
		legacy = LegacyCache.of(String.class, Integer.class).maxSize(N).build();
		clearAll = Cache.of(String.class, Integer.class).maxSize(N).build();
		fifo = Cache.of(String.class, Integer.class).maxSize(N).fifo().build();
		clock = Cache.of(String.class, Integer.class).maxSize(N).clock().build();
		legacy2 = LegacyCache2.of(String.class, cc, Integer.class).maxSize(N).build();
		clearAll2 = Cache2.of(String.class, cc, Integer.class).maxSize(N).build();
		fifo2 = Cache2.of(String.class, cc, Integer.class).maxSize(N).fifo().build();
		clock2 = Cache2.of(String.class, cc, Integer.class).maxSize(N).clock().build();
		clockArray = Cache.of(String[].class, Integer.class).maxSize(N).clock().build();
		for (var k : keys) {
			legacy.get(k, () -> 1);
			clearAll.get(k, () -> 1);
			fifo.get(k, () -> 1);
			clock.get(k, () -> 1);
			clockArray.get(new String[]{k}, () -> 1);
		}
		for (var i = 0; i < N; i++) {
			var k = keys2[i];
			var c = classes[i & 3];
			legacy2.get(k, c, () -> 1);
			clearAll2.get(k, c, () -> 1);
			fifo2.get(k, c, () -> 1);
			clock2.get(k, c, () -> 1);
		}
	}

	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hitLegacy(Cursor c) { return legacy.get(keys[c.next()], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hitClearAll(Cursor c) { return clearAll.get(keys[c.next()], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hitFifo(Cursor c) { return fifo.get(keys[c.next()], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hitClock(Cursor c) { return clock.get(keys[c.next()], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hitClockArrayKey(Cursor c) { return clockArray.get(new String[]{keys[c.next()]}, () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hit2Legacy(Cursor c) { var i = c.next(); return legacy2.get(keys2[i], classes[i & 3], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hit2ClearAll(Cursor c) { var i = c.next(); return clearAll2.get(keys2[i], classes[i & 3], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hit2Fifo(Cursor c) { var i = c.next(); return fifo2.get(keys2[i], classes[i & 3], () -> 1); }
	/** @param c Cursor. @return Value. */
	@Benchmark public Integer hit2Clock(Cursor c) { var i = c.next(); return clock2.get(keys2[i], classes[i & 3], () -> 1); }
}
