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
package org.apache.juneau.json;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

class JsonStringEscaping_Test extends TestBase {

	@Test void a01_controlCharsAreEscaped() throws Exception {
		var s = JsonSerializer.DEFAULT.serialize("a\u0000b\u0001c\u001fd\u2028e\u2029f");
		assertEquals("\"a\\u0000b\\u0001c\\u001fd\\u2028e\\u2029f\"", s);
	}

	@Test void a02_carriageReturnIsKept() throws Exception {
		var s = JsonSerializer.DEFAULT.serialize("a\r\nb");
		assertEquals("\"a\\r\\nb\"", s);
		assertEquals("a\r\nb", JsonParser.DEFAULT.parse(s, String.class));
	}

	@Test void a03_roundTripControlChars() throws Exception {
		var in = "a\u0000b\u001f\u2028\u2029";
		assertEquals(in, JsonParser.DEFAULT.parse(JsonSerializer.DEFAULT.serialize(in), String.class));
	}

	@Test void b01_nonFiniteNumbersAreValidJson() throws Exception {
		assertEquals("[null,null,null,null,1.5]", JsonSerializer.DEFAULT.serialize(new Object[]{Double.NaN, Double.POSITIVE_INFINITY, Float.NaN, Float.NEGATIVE_INFINITY, 1.5}));
	}
}
