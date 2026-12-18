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

import org.junit.jupiter.api.*;

class CacheDefaults_Test {

	@Test void a01_parseMaxSize_valid() {
		assertEquals(500, CacheDefaults.parseMaxSize("500"));
		assertEquals(500, CacheDefaults.parseMaxSize(" 500 "));
		assertEquals(0, CacheDefaults.parseMaxSize("0"));
	}

	@Test void a02_parseMaxSize_invalidFallsBackTo1000() {
		assertEquals(1000, CacheDefaults.parseMaxSize(null));
		assertEquals(1000, CacheDefaults.parseMaxSize(""));
		assertEquals(1000, CacheDefaults.parseMaxSize("abc"));
		assertEquals(1000, CacheDefaults.parseMaxSize("12.5"));
	}

	private static CacheEviction r(CacheEviction caller, CacheEviction env, CacheMode mode, boolean modeSet, int max, boolean maxSet) {
		return CacheDefaults.resolveEviction(caller, env, mode, modeSet, max, maxSet);
	}

	@Test void b01_noEviction_envDefaultApplies() {
		assertSame(CacheEviction.CLOCK, r(null, CacheEviction.CLOCK, CacheMode.FULL, false, 1000, false));
		assertSame(CacheEviction.CLEAR_ALL, r(null, null, CacheMode.FULL, false, 1000, false));
		assertSame(CacheEviction.CLEAR_ALL, r(null, CacheEviction.CLEAR_ALL, CacheMode.FULL, false, 1000, false));
	}

	@Test void b02_callerValueBeatsEnv() {
		assertSame(CacheEviction.FIFO, r(CacheEviction.FIFO, CacheEviction.CLOCK, CacheMode.FULL, true, 10, true));
		assertSame(CacheEviction.CLEAR_ALL, r(CacheEviction.CLEAR_ALL, CacheEviction.CLOCK, CacheMode.FULL, true, 10, true));
	}

	@Test void b03_noneIgnoresEviction() {
		assertSame(CacheEviction.CLEAR_ALL, r(CacheEviction.CLOCK, null, CacheMode.NONE, true, 10, true));
	}

	@Test void b04_weak_envDefaultIgnored_explicitConflictThrows() {
		assertSame(CacheEviction.CLEAR_ALL, r(null, CacheEviction.CLOCK, CacheMode.WEAK, true, 10, true));
		assertThrows(IllegalArgumentException.class, () -> r(CacheEviction.FIFO, null, CacheMode.WEAK, true, 10, true));
	}

	@Test void b05_weakFromEnv_explicitEvictionFallsBackToClearAll() {
		assertSame(CacheEviction.CLEAR_ALL, r(CacheEviction.CLOCK, null, CacheMode.WEAK, false, 10, true));
	}

	@Test void b06_maxSizeBelowOne() {
		assertThrows(IllegalArgumentException.class, () -> r(CacheEviction.CLOCK, null, CacheMode.FULL, false, 0, true));
		assertSame(CacheEviction.CLEAR_ALL, r(null, CacheEviction.CLOCK, CacheMode.FULL, false, 0, true));    // env eviction, caller maxSize(0)
		assertSame(CacheEviction.CLEAR_ALL, r(CacheEviction.CLOCK, null, CacheMode.FULL, false, 0, false));   // caller eviction, env maxSize 0
		assertSame(CacheEviction.FIFO, r(CacheEviction.FIFO, null, CacheMode.FULL, false, 1, true));
	}
}
