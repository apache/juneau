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
import java.util.function.*;

import org.apache.juneau.commons.collections.*;
import org.openjdk.jmh.annotations.*;

/**
 * How well a small set of hot keys survives a flood of unique keys, for each policy.  <c>FIRST_WINS</c> is the
 * pattern used by the existing set-style caches: a size guard followed by <c>putIfAbsent</c>.
 * The hot-key hit ratio is printed after each iteration.
 *
 * <h5 class='section'>Running:</h5>
 * <pre class='bconsole'>
 * 	$ python3 scripts/microbench.py runtime --include 'CacheEvictionFloodBenchmark.*'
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
public class CacheEvictionFloodBenchmark {

	static final int MAX_SIZE = 256;
	static final int HOT = 10;

	/** Cache policy under test. */
	@Param({"FIRST_WINS", "CLEAR_ALL", "FIFO", "CLOCK"})
	public String policy;

	/** Percentage of lookups that use a unique key. */
	@Param({"10", "50"})
	public int floodPercent;

	String[] hot;
	Function<String,Integer> getter;
	final AtomicLong unique = new AtomicLong();
	final LongAdder hotOps = new LongAdder();
	final LongAdder hotMisses = new LongAdder();

	/** Builds the cache and warms the hot keys. */
	@Setup
	public void setup() {
		hot = new String[HOT];
		for (var i = 0; i < HOT; i++)
			hot[i] = "hot-" + i;
		if ("FIRST_WINS".equals(policy)) {
			var map = new ConcurrentHashMap<String,Integer>();
			getter = k -> {
				var v = map.get(k);
				if (v == null) {
					v = miss(k);
					if (map.size() < MAX_SIZE)
						map.putIfAbsent(k, v);
				}
				return v;
			};
		} else {
			var b = Cache.of(String.class, Integer.class).maxSize(MAX_SIZE);
			if ("FIFO".equals(policy))
				b.fifo();
			else if ("CLOCK".equals(policy))
				b.clock();
			var c = b.build();
			getter = k -> c.get(k, () -> miss(k));
		}
		for (var k : hot)
			getter.apply(k);
	}

	/** Counts a miss for hot keys; the same cost on every policy. */
	Integer miss(String k) {
		if (k.charAt(0) == 'h')
			hotMisses.increment();
		return 1;
	}

	/** Prints the hot-key hit ratio observed during the iteration that just ended. */
	@TearDown(Level.Iteration)
	public void report() {
		var o = hotOps.sumThenReset();
		var m = hotMisses.sumThenReset();
		if (o > 0)
			System.out.printf("%n[hot hit ratio] policy=%s flood=%d%% : %.4f%n", policy, floodPercent, 1d - (double)m / o);
	}

	/** @return Value. */
	@Benchmark
	public Integer run() {
		var r = ThreadLocalRandom.current();
		if (r.nextInt(100) < floodPercent)
			return getter.apply("u-" + unique.incrementAndGet());
		var k = hot[r.nextInt(HOT)];
		hotOps.increment();
		var v = getter.apply(k);
		return v;
	}
}
