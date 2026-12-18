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
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.collections.*;
import org.openjdk.jmh.annotations.*;

/**
 * Four threads on a very small CLOCK cache: each thread reads one of <c>maxSize</c> hot keys, and every 64th call
 * inserts a unique key that forces an eviction sweep.
 *
 * <h5 class='section'>Running:</h5>
 * <pre class='bconsole'>
 * 	$ python3 scripts/microbench.py runtime --include 'CacheEvictionSmallRingBenchmark.*'
 * </pre>
 *
 * @since 10.0.1
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@Threads(4)
public class CacheEvictionSmallRingBenchmark {

	/** Per-thread call counter. */
	@State(Scope.Thread)
	public static class Calls {
		int n;
	}

	/** Cache size. */
	@Param({"1", "2", "4"})
	public int maxSize;

	String[] hot;
	Cache<String,Integer> cache;
	final AtomicLong unique = new AtomicLong();

	/** Builds the cache and the hot keys. */
	@Setup
	public void setup() {
		hot = new String[maxSize];
		for (var i = 0; i < maxSize; i++)
			hot[i] = "hot-" + i;
		cache = Cache.of(String.class, Integer.class).maxSize(maxSize).clock().build();
		for (var k : hot)
			cache.get(k, () -> 1);
	}

	/** @param c Calls. @return Value. */
	@Benchmark
	public Integer run(Calls c) {
		c.n++;
		if ((c.n & 63) == 0)
			return cache.get("u-" + unique.incrementAndGet(), () -> 1);
		return cache.get(hot[c.n % maxSize], () -> 1);
	}
}
