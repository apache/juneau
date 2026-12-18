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
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.collections.*;
import org.apache.juneau.microbench.runtime.legacy.*;
import org.openjdk.jmh.annotations.*;

/**
 * Throughput and miss ratio of each eviction policy for working sets smaller and larger than the cache, under
 * uniform and Zipf-distributed access.  The miss ratio is the share of lookups that ran the supplier, and is printed
 * after each iteration.
 *
 * <h5 class='section'>Running:</h5>
 * <pre class='bconsole'>
 * 	$ python3 scripts/microbench.py runtime --include 'CacheEvictionHitRateBenchmark.*'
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
public class CacheEvictionHitRateBenchmark {

	static final int MAX_SIZE = 1000;
	static final int DRAWS = 1 << 16;

	/** Per-thread cursor over the precomputed draws. */
	@State(Scope.Thread)
	public static class Cursor16 {
		int i;
	}

	/** Cache policy under test. */
	@Param({"LEGACY", "CLEAR_ALL", "FIFO", "CLOCK"})
	public String policy;

	/** Working set size as a multiple of the cache size. */
	@Param({"0.5", "1.0", "1.5", "3.0"})
	public double workingSet;

	/** Key distribution. */
	@Param({"UNIFORM", "ZIPF"})
	public String dist;

	String[] draws;
	Function<String,Integer> getter;
	final LongAdder suppliers = new LongAdder();
	final LongAdder ops = new LongAdder();

	/** Builds the cache and the key draws. */
	@Setup
	public void setup() {
		var ws = Math.max(1, (int)(MAX_SIZE * workingSet));
		var names = new String[ws];
		for (var i = 0; i < ws; i++)
			names[i] = "key-" + i;
		var rnd = new Random(1);
		var cum = new double[ws];
		var total = 0d;
		for (var i = 0; i < ws; i++) {
			total += 1d / (i + 1);
			cum[i] = total;
		}
		draws = new String[DRAWS];
		for (var i = 0; i < DRAWS; i++) {
			int idx;
			if ("ZIPF".equals(dist)) {
				var u = rnd.nextDouble() * total;
				var lo = 0;
				var hi = ws - 1;
				while (lo < hi) {
					var mid = (lo + hi) >>> 1;
					if (cum[mid] < u)
						lo = mid + 1;
					else
						hi = mid;
				}
				idx = lo;
			} else {
				idx = rnd.nextInt(ws);
			}
			draws[i] = names[idx];
		}
		Supplier<Integer> s = () -> {
			suppliers.increment();
			return 1;
		};
		switch (policy) {
			case "LEGACY" -> {
				var c = LegacyCache.of(String.class, Integer.class).maxSize(MAX_SIZE).build();
				getter = k -> c.get(k, s);
			}
			case "FIFO" -> {
				var c = Cache.of(String.class, Integer.class).maxSize(MAX_SIZE).fifo().build();
				getter = k -> c.get(k, s);
			}
			case "CLOCK" -> {
				var c = Cache.of(String.class, Integer.class).maxSize(MAX_SIZE).clock().build();
				getter = k -> c.get(k, s);
			}
			default -> {
				var c = Cache.of(String.class, Integer.class).maxSize(MAX_SIZE).build();
				getter = k -> c.get(k, s);
			}
		}
	}

	/** Prints the miss ratio observed during the iteration that just ended. */
	@TearDown(Level.Iteration)
	public void report() {
		var o = ops.sumThenReset();
		var m = suppliers.sumThenReset();
		if (o > 0)
			System.out.printf("%n[miss ratio] policy=%s workingSet=%s dist=%s : %.4f%n", policy, workingSet, dist, (double)m / o);
	}

	/** @param c Cursor. @return Value. */
	@Benchmark
	public Integer run(Cursor16 c) {
		c.i = (c.i + 1) & (DRAWS - 1);
		ops.increment();
		return getter.apply(draws[c.i]);
	}
}
