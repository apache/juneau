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
package org.apache.juneau.marshall.toml;

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.util.*;

import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

/**
 * Numeric-literal edge cases for the Toml serializer and parser: scale preservation, huge exponents, huge keys.
 */
class TomlNumberLiterals_Test {

	public static class Decimals {
		public BigDecimal d;
	}

	private static String ser(Object o) {
		return org.apache.juneau.marshall.marshaller.Toml.of(o);
	}

	private static <T> T parse(String s, Class<T> type, Class<?>... args) {
		return org.apache.juneau.marshall.marshaller.Toml.to(s, type, args);
	}

	private static final List<String> SCALES = List.of("1.10", "2.50", "100.00", "0.0010", "-3.140", "12345678901234567890.1230");

	@Test
	void a01_rootBigDecimalKeepsScale() {
		for (var s : SCALES) {
			var in = new BigDecimal(s);
			assertEquals(in, parse(ser(in), BigDecimal.class), s);
		}
	}

	@Test
	void a02_beanFieldKeepsScale() {
		for (var s : SCALES) {
			var in = new Decimals();
			in.d = new BigDecimal(s);
			assertEquals(in.d, parse(ser(in), Decimals.class).d, s);
		}
	}

	@Test
	void a03_listElementsKeepScale() {
		var in = new ArrayList<BigDecimal>();
		for (var s : SCALES)
			in.add(new BigDecimal(s));
		List<BigDecimal> out = parse(ser(in), List.class, BigDecimal.class);
		assertEquals(in, out);
	}

	@Test
	void a04_mapValuesKeepScale() {
		var in = new LinkedHashMap<String,BigDecimal>();
		for (var s : SCALES)
			in.put("k" + in.size(), new BigDecimal(s));
		Map<String,BigDecimal> out = parse(ser(in), Map.class, String.class, BigDecimal.class);
		assertEquals(in, out);
	}

	@Test
	void a05_untypedReadsStillDoubles() {
		var in = new LinkedHashMap<String,Object>();
		in.put("a", 1.5);
		in.put("b", 2.5);
		in.put("c", List.of(1.5, 2.25));
		Map<String,Object> out = parse(ser(in), Map.class, String.class, Object.class);
		assertEquals(1.5, out.get("a"));
		assertEquals(2.5, out.get("b"));
		assertEquals(List.of(1.5, 2.25), out.get("c"));
		var jm = parse(ser(in), JsonMap.class);
		assertEquals(1.5, jm.get("a"));
		assertEquals(List.of(1.5, 2.25), jm.get("c"));
	}

	@Test
	void a06_hugeExponentDoesNotThrowRawNumberFormatException() {
		for (var s : new String[]{"1e9999999999", "1e-9999999999"}) {
			var out = assertDoesNotThrow(() -> parse(LITERAL.formatted(s), JsonMap.class), s);
			assertInstanceOf(Double.class, out.get("x"), s);
		}
	}

	@Test
	void a07_hugeExponentForBigDecimalTargetIsCleanParseException() {
		assertThrows(org.apache.juneau.marshall.parser.ParseException.class, () -> parse(LITERAL.formatted("1e9999999999"), Decimals.class));
	}

	public static class ObjectMap {
		public Map<String,Object> m;
		public List<Object> l;
	}

	@Test
	void a08_untypedOverflowingFloatKeepsExactDecimal() {
		var jm = parse(LITERAL.formatted("1e999"), JsonMap.class);
		assertEquals(new BigDecimal("1e999"), jm.get("x"));
		assertEquals(Double.POSITIVE_INFINITY, parse(LITERAL.formatted("1e999"), DoubleHolder.class).x);
	}

	public static class DoubleHolder {
		public double x;
	}

	@Test
	void a09_objectValuedMapAndListNeverLeakLiteral() {
		var out = parse("[m]\nk = 1.5\n\n[l]\n", ObjectMap.class);
		assertInstanceOf(Double.class, out.m.get("k"));
		var out2 = parse("l = [1.5, 2.25]\n[m]\nk = 1e999\n", ObjectMap.class);
		assertEquals(List.of(1.5, 2.25), out2.l);
		assertEquals(new BigDecimal("1e999"), out2.m.get("k"));
	}

	private static final String LITERAL = "x = %s";
}
