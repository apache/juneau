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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

/**
 * Edge case tests for Ion.
 */
class IonEdgeCases_Test extends TestBase {

	@Test
	void h01_maxPositiveInt() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(Integer.MAX_VALUE);
		assertEquals(Integer.MAX_VALUE, IonParser.DEFAULT.read(bytes, Integer.class));
		bytes = IonSerializer.DEFAULT.write(Long.MAX_VALUE);
		assertEquals(Long.MAX_VALUE, IonParser.DEFAULT.read(bytes, Long.class));
	}

	@Test
	void h02_minNegativeInt() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(Integer.MIN_VALUE);
		assertEquals(Integer.MIN_VALUE, IonParser.DEFAULT.read(bytes, Integer.class));
	}

	@Test
	void h03_floatSpecialValues() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(Float.NaN);
		var f = IonParser.DEFAULT.read(bytes, Float.class);
		assertTrue(Float.isNaN(f));
		assertEquals(Float.POSITIVE_INFINITY, IonParser.DEFAULT.read(IonSerializer.DEFAULT.write(Float.POSITIVE_INFINITY), Float.class));
		assertEquals(Float.NEGATIVE_INFINITY, IonParser.DEFAULT.read(IonSerializer.DEFAULT.write(Float.NEGATIVE_INFINITY), Float.class));
	}

	@Test
	void h04_doubleSpecialValues() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(Double.NaN);
		var d = IonParser.DEFAULT.read(bytes, Double.class);
		assertTrue(Double.isNaN(d));
	}

	@Test
	void h05_veryLongString() throws Exception {
		var s = "x".repeat(1000);
		var bytes = IonSerializer.DEFAULT.write(s);
		assertEquals(s, IonParser.DEFAULT.read(bytes, String.class));
	}

	@Test
	void h09_emptyBinaryData() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(new byte[0]);
		var parsed = IonParser.DEFAULT.read(bytes, byte[].class);
		assertEquals(0, parsed.length);
	}

	@Test
	void h10_unicodeEdgeCases() throws Exception {
		var s = "\uD83D\uDE00";
		var bytes = IonSerializer.DEFAULT.write(s);
		assertEquals(s, IonParser.DEFAULT.read(bytes, String.class));
	}

	@Test
	void h12_optionalProperties() throws Exception {
		var m = JsonMap.of("x", o(42));
		var bytes = IonSerializer.DEFAULT.write(m);
		var parsed = IonParser.DEFAULT.read(bytes, JsonMap.class);
		assertNotNull(parsed.get("x"));
	}

	@Test
	void h14_zeroLengthInput() throws Exception {
		var bytes = IonSerializer.DEFAULT.write(null);
		var parsed = IonParser.DEFAULT.read(bytes, Object.class);
		assertNull(parsed);
	}
}
