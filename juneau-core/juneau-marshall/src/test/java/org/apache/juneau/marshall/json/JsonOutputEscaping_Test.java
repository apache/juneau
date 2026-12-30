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
package org.apache.juneau.marshall.json;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests JSON output escaping of line separators and the handling of non-finite numbers.
 */
class JsonOutputEscaping_Test extends TestBase {

	@Test void a01_lineSeparators_json() throws Exception {
		var s = "a\u2028b\u2029c";
		var out = JsonSerializer.DEFAULT.write(s);
		assertEquals("\"a\\u2028b\\u2029c\"", out);
		assertEquals(s, JsonParser.DEFAULT.read(out, String.class));
	}

	@Test void a02_lineSeparators_json5() throws Exception {
		var s = "a\u2028b\u2029c";
		var out = Json5Serializer.DEFAULT.write(s);
		assertEquals("'a\\u2028b\\u2029c'", out);
		assertEquals(s, Json5Parser.DEFAULT.read(out, String.class));
	}

	@Test void a03_lineSeparators_mapKey() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("k\u2028", 1);
		var out = JsonSerializer.DEFAULT.write(m);
		assertFalse(out.contains("\u2028"));
		assertEquals(m, JsonParser.DEFAULT.read(out, Map.class));
	}

	@Test void b01_nonFinite_json() throws Exception {
		assertThrows(SerializeException.class, ()->JsonSerializer.DEFAULT.write(Double.NaN));
		assertThrows(SerializeException.class, ()->JsonSerializer.DEFAULT.write(Double.POSITIVE_INFINITY));
		assertThrows(SerializeException.class, ()->JsonSerializer.DEFAULT.write(Float.NEGATIVE_INFINITY));
		assertThrows(SerializeException.class, ()->JsonSerializer.DEFAULT.write(new double[]{1.5, Double.NaN}));
		assertEquals("1.5", JsonSerializer.DEFAULT.write(1.5));
	}
}
