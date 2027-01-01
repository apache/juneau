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

import org.apache.juneau.*;
import org.apache.juneau.marshall.jcs.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests the opt-in string fallback for non-finite floating-point numbers in the JSON family.
 */
class JsonNumberStringFallback_Test extends TestBase {

	public static class Doubles {
		public double nan = Double.NaN;
		public double posInf = Double.POSITIVE_INFINITY;
		public double negInf = Double.NEGATIVE_INFINITY;
	}

	public static class Floats {
		public float nan = Float.NaN;
		public float inf = Float.POSITIVE_INFINITY;
		public Float boxed = Float.NEGATIVE_INFINITY;
		public Double boxedDouble = Double.NaN;
	}

	public static class IntHolder {
		public int i;
	}

	private static void roundTrip(WriterSerializer s, Parser p) throws Exception {
		var out = s.write(new Doubles());
		var d = p.read(out, Doubles.class);
		assertTrue(Double.isNaN(d.nan));
		assertEquals(Double.POSITIVE_INFINITY, d.posInf);
		assertEquals(Double.NEGATIVE_INFINITY, d.negInf);

		var f = p.read(s.write(new Floats()), Floats.class);
		assertTrue(Float.isNaN(f.nan));
		assertEquals(Float.POSITIVE_INFINITY, f.inf);
		assertEquals(Float.NEGATIVE_INFINITY, f.boxed);
		assertTrue(Double.isNaN(f.boxedDouble));
	}

	@Test void a01_json() throws Exception {
		var s = JsonSerializer.create().numberStringFallback().build();
		assertEquals("{\"nan\":\"NaN\",\"negInf\":\"-Infinity\",\"posInf\":\"Infinity\"}", s.write(new Doubles()));
		roundTrip(s, JsonParser.DEFAULT);
	}

	@Test void a02_jsonl() throws Exception {
		var s = JsonlSerializer.create().numberStringFallback().build();
		assertTrue(s.write(new Doubles()).contains("\"NaN\""));
		roundTrip(s, JsonlParser.DEFAULT);
	}

	@Test void a03_json5l() throws Exception {
		var s = Json5lSerializer.create().numberStringFallback().build();
		assertTrue(s.write(new Doubles()).contains("\"-Infinity\""));
		roundTrip(s, Json5lParser.DEFAULT);
	}

	@Test void a04_jcs() throws Exception {
		var s = JcsSerializer.create().numberStringFallback().build();
		assertEquals("{\"nan\":\"NaN\",\"negInf\":\"-Infinity\",\"posInf\":\"Infinity\"}", s.write(new Doubles()));
		roundTrip(s, JsonParser.DEFAULT);
	}

	@Test void a05_json5KeepsLiterals() throws Exception {
		var s = Json5Serializer.create().numberStringFallback().build();
		assertEquals("{nan:NaN,negInf:-Infinity,posInf:Infinity}", s.write(new Doubles()));
	}

	@Test void a06_defaultStillThrows() {
		var d = new Doubles();
		var off = JsonSerializer.create().numberStringFallback(false).build();
		assertThrows(SerializeException.class, () -> JsonSerializer.DEFAULT.write(d));
		assertThrows(SerializeException.class, () -> JcsSerializer.DEFAULT.write(d));
		assertThrows(SerializeException.class, () -> JsonlSerializer.DEFAULT.write(d));
		assertThrows(SerializeException.class, () -> off.write(d));
	}

	@Test void a07_finiteValuesUnchanged() throws Exception {
		var s = JsonSerializer.create().numberStringFallback().build();
		assertEquals("1.5", s.write(1.5d));
		assertEquals("3", s.write(3));
	}

	@Test void a08_nonNumericTargetRejectsString() {
		assertThrows(ParseException.class, () -> JsonParser.DEFAULT.read("{\"i\":\"NaN\"}", IntHolder.class));
	}

	@Test void a09_untypedTargetReadsString() throws Exception {
		var s = JsonSerializer.create().numberStringFallback().build();
		assertEquals("NaN", JsonParser.DEFAULT.read(s.write(Double.NaN), Object.class));
	}

	@Test void a10_copyKeepsSetting() throws Exception {
		var s = JsonSerializer.create().numberStringFallback().build().copy().build();
		assertEquals("\"NaN\"", s.write(Double.NaN));
	}
}
