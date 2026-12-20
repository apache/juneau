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

import java.util.concurrent.*;

import org.apache.juneau.commons.collections.*;
import org.apache.juneau.microbench.runtime.legacy.*;
import org.openjdk.jmh.annotations.*;

/**
 * Single-key hit-path benchmarks that each build only their own cache, so JIT profiles and class layout are not
 * shared between variants as they are in {@link CacheEvictionBenchmark}.
 *
 * <h5 class='section'>Running:</h5>
 * <pre class='bconsole'>
 * 	$ python3 scripts/microbench.py runtime --include 'CacheEvictionIsolatedBenchmark.*'
 * </pre>
 *
 * @since 10.0.1
 */
public class CacheEvictionIsolatedBenchmark {

	static final int N = 1000;

	static String[] keys() {
		var keys = new String[N];
		for (var i = 0; i < N; i++)
			keys[i] = "key-" + i;
		return keys;
	}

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

	/** Hit path of Legacy, with nothing else built in the same JVM state. */
	@State(Scope.Benchmark)
	@BenchmarkMode(Mode.Throughput)
	@OutputTimeUnit(TimeUnit.MILLISECONDS)
	@Warmup(iterations = 3, time = 1)
	@Measurement(iterations = 5, time = 1)
	@Fork(3)
	public static class Legacy {
		String[] keys;
		LegacyCache<String,Integer> cache;

		/** Builds and fills the cache. */
		@Setup
		public void setup() {
			keys = keys();
			cache = LegacyCache.of(String.class, Integer.class).maxSize(N).build();
			for (var k : keys)
				cache.get(k, () -> 1);
		}

		/** @param c Cursor. @return Value. */
		@Benchmark
		public Integer hit(Cursor c) { return cache.get(keys[c.next()], () -> 1); }
	}

	/** Hit path of ClearAll, with nothing else built in the same JVM state. */
	@State(Scope.Benchmark)
	@BenchmarkMode(Mode.Throughput)
	@OutputTimeUnit(TimeUnit.MILLISECONDS)
	@Warmup(iterations = 3, time = 1)
	@Measurement(iterations = 5, time = 1)
	@Fork(3)
	public static class ClearAll {
		String[] keys;
		Cache<String,Integer> cache;

		/** Builds and fills the cache. */
		@Setup
		public void setup() {
			keys = keys();
			cache = Cache.of(String.class, Integer.class).maxSize(N).build();
			for (var k : keys)
				cache.get(k, () -> 1);
		}

		/** @param c Cursor. @return Value. */
		@Benchmark
		public Integer hit(Cursor c) { return cache.get(keys[c.next()], () -> 1); }
	}

	/** Hit path of Fifo, with nothing else built in the same JVM state. */
	@State(Scope.Benchmark)
	@BenchmarkMode(Mode.Throughput)
	@OutputTimeUnit(TimeUnit.MILLISECONDS)
	@Warmup(iterations = 3, time = 1)
	@Measurement(iterations = 5, time = 1)
	@Fork(3)
	public static class Fifo {
		String[] keys;
		Cache<String,Integer> cache;

		/** Builds and fills the cache. */
		@Setup
		public void setup() {
			keys = keys();
			cache = Cache.of(String.class, Integer.class).maxSize(N).fifo().build();
			for (var k : keys)
				cache.get(k, () -> 1);
		}

		/** @param c Cursor. @return Value. */
		@Benchmark
		public Integer hit(Cursor c) { return cache.get(keys[c.next()], () -> 1); }
	}

	/** Hit path of Clock, with nothing else built in the same JVM state. */
	@State(Scope.Benchmark)
	@BenchmarkMode(Mode.Throughput)
	@OutputTimeUnit(TimeUnit.MILLISECONDS)
	@Warmup(iterations = 3, time = 1)
	@Measurement(iterations = 5, time = 1)
	@Fork(3)
	public static class Clock {
		String[] keys;
		Cache<String,Integer> cache;

		/** Builds and fills the cache. */
		@Setup
		public void setup() {
			keys = keys();
			cache = Cache.of(String.class, Integer.class).maxSize(N).clock().build();
			for (var k : keys)
				cache.get(k, () -> 1);
		}

		/** @param c Cursor. @return Value. */
		@Benchmark
		public Integer hit(Cursor c) { return cache.get(keys[c.next()], () -> 1); }
	}
}
