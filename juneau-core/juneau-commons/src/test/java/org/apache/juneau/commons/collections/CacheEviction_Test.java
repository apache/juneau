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

import static org.apache.juneau.commons.collections.CacheEviction.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

class CacheEviction_Test {

	@Test void a01_parse_exact() {
		assertSame(FIFO, CacheEviction.parse("FIFO"));
		assertSame(CLOCK, CacheEviction.parse("CLOCK"));
		assertSame(CLEAR_ALL, CacheEviction.parse("CLEAR_ALL"));
	}

	@Test void a02_parse_caseInsensitiveAndTrimmed() {
		assertSame(CLOCK, CacheEviction.parse("clock"));
		assertSame(FIFO, CacheEviction.parse(" Fifo "));
		assertSame(CLEAR_ALL, CacheEviction.parse("clear_all"));
	}

	@Test void a03_parse_nullAndInvalidFallBackToClearAll() {
		assertSame(CLEAR_ALL, CacheEviction.parse(null));
		assertSame(CLEAR_ALL, CacheEviction.parse(""));
		assertSame(CLEAR_ALL, CacheEviction.parse("bogus"));
	}
}
