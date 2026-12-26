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
package org.apache.juneau.marshall.httppart;

import static org.apache.juneau.BasicTestUtils.*;

import java.math.*;

import org.apache.juneau.commons.httppart.*;
import org.junit.jupiter.api.*;

/**
 * Tests that long and big-integer values are compared against numeric bounds without being narrowed to int.
 */
class HttpPartSchema_LongBound_Test {

	// 2^32 + 100: its low 32 bits equal 100.
	private static final long WRAPS_TO_100 = 4294967396L;

	@Test void a01_maximum_long_notNarrowed() {
		var s = HttpPartSchema.create().tInteger().maximum(100).build();
		assertThrowsWithMessage(SchemaValidationException.class, "Maximum value exceeded.", ()->s.validateOutput(WRAPS_TO_100));
	}

	@Test void a02_maximum_bigInteger_notNarrowed() {
		var s = HttpPartSchema.create().tInteger().maximum(100).build();
		assertThrowsWithMessage(SchemaValidationException.class, "Maximum value exceeded.", ()->s.validateOutput(BigInteger.valueOf(WRAPS_TO_100)));
	}

	@Test void a03_minimum_long_notNarrowed() {
		var s = HttpPartSchema.create().tInteger().minimum(100).build();
		assertThrowsWithMessage(SchemaValidationException.class, "Minimum value not met.", ()->s.validateOutput(-4294967196L));
	}

	@Test void a04_minimum_bigInteger_notNarrowed() {
		var s = HttpPartSchema.create().tInteger().minimum(100).build();
		assertThrowsWithMessage(SchemaValidationException.class, "Minimum value not met.", ()->s.validateOutput(BigInteger.valueOf(-4294967196L)));
	}

	@Test void a05_boundaryValuesStillAccepted() throws Exception {
		var max = HttpPartSchema.create().tInteger().maximum(100).build();
		max.validateOutput(100L);
		max.validateOutput(BigInteger.valueOf(100));
		var min = HttpPartSchema.create().tInteger().minimum(100).build();
		min.validateOutput(100L);
		min.validateOutput(BigInteger.valueOf(100));
	}
}
