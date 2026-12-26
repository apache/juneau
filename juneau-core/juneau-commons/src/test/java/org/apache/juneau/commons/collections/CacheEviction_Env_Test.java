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

import org.junit.jupiter.api.*;

class CacheEviction_Env_Test {

	// Every case forks its own JVM; they are started together once so the class pays for one JVM start-up, not eight.
	private static final Map<String,Future<Map<String,String>>> FORKS = new ConcurrentHashMap<>();
	private static ExecutorService pool;

	private static void fork(String name, Map<String,String> props, String... args) {
		FORKS.put(name, pool.submit(() -> ForkedJvm.run(props, CacheForkProbe.class, args)));
	}

	private static Map<String,String> result(String name) throws Exception {
		return FORKS.get(name).get();
	}

	@BeforeAll static void startForks() {
		pool = Executors.newFixedThreadPool(8);
		fork("a01", Map.of("juneau.cache.maxSize", "500"));
		fork("a02", Map.of("juneau.cache.mode", "bogus", "juneau.cache.maxSize", "notAnInt"));
		fork("a03", Map.of("juneau.cache.mode", "none"));
		fork("b01", Map.of(), "eviction");
		fork("b02", Map.of("juneau.cache.eviction", "clock"), "eviction");
		fork("b03", Map.of("juneau.cache.eviction", "bogus"), "eviction");
		fork("b04", Map.of("juneau.cache.eviction", "CLOCK", "juneau.cache.maxSize", "0"), "eviction");
		fork("b05", Map.of("juneau.cache.maxSize", "500", "juneau.cache.eviction", "CLOCK"));
	}

	@AfterAll static void stopForks() {
		pool.shutdownNow();
	}

	@Test void a01_startupLoop_classInfoCacheGetsConfiguredMaxSize() throws Exception {
		var r = result("a01");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("500", r.get("probeMaxSize"), r.get("raw"));
		assertEquals("500", r.get("classInfoCacheMaxSize"), r.get("raw"));
	}

	@Test void a02_invalidModeAndMaxSize_fallBackToDefaults() throws Exception {
		var r = result("a02");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("1000", r.get("probeMaxSize"), r.get("raw"));
	}

	@Test void a03_lowercaseMode_isAccepted() throws Exception {
		var r = result("a03");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("true", r.get("disableCaching"), r.get("raw"));
	}

	@Test void b01_defaultEvictionIsClearAll() throws Exception {
		var r = result("b01");
		assertEquals("0", r.get("exit"), r.get("raw"));
		for (var k : List.of("cache", "cache2", "cache3", "cache4", "cache5", "weak", "zero"))
			assertEquals("CLEAR_ALL", r.get(k), k + "\n" + r.get("raw"));
	}

	@Test void b02_lowercaseEnvValueIsAccepted_andWeakAndZeroFallBack() throws Exception {
		var r = result("b02");
		assertEquals("0", r.get("exit"), r.get("raw"));
		for (var k : List.of("cache", "cache2", "cache3", "cache4", "cache5"))
			assertEquals("CLOCK", r.get(k), k + "\n" + r.get("raw"));
		assertEquals("CLEAR_ALL", r.get("weak"), r.get("raw"));
		assertEquals("CLEAR_ALL", r.get("zero"), r.get("raw"));
	}

	@Test void b03_invalidEnvValueFallsBackAndDoesNotKillClassInit() throws Exception {
		var r = result("b03");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("CLEAR_ALL", r.get("cache"), r.get("raw"));
	}

	@Test void b04_envClockWithEnvMaxSizeZero_fallsBackToClearAll() throws Exception {
		var r = result("b04");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("CLEAR_ALL", r.get("cache"), r.get("raw"));
	}

	@Test void b05_staticInitRecursion_envClockAndMaxSize() throws Exception {
		var r = result("b05");
		assertEquals("0", r.get("exit"), r.get("raw"));
		assertEquals("500", r.get("classInfoCacheMaxSize"), r.get("raw"));
	}
}
