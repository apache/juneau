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
package org.apache.juneau.marshall.hocon;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for {@link HoconSerializer} and {@link HoconParser}.
 */
@SuppressWarnings({
	"unchecked" // Parser returns Object; cast to Map/bean in tests
})
class HoconRoundTrip_Test extends TestBase {

	@Test
	void c01_simpleBeanRoundTrip() throws Exception {
		Map<String,Object> a = map("name", "Alice", "age", 30, "active", true);
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "name,age,active", "Alice,30,true");
	}

	@Test
	void c02_nestedBeanRoundTrip() throws Exception {
		var addr = new LinkedHashMap<String,Object>();
		addr.put("city", "Boston");
		addr.put("state", "MA");
		var a = new LinkedHashMap<String,Object>();
		a.put("name", "Alice");
		a.put("address", addr);
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "name,address{city,state}", "Alice,{Boston,MA}");
	}

	@Test
	void c03_collectionRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("tags", list("a", "b", "c"));
		a.put("counts", list(1, 2, 3));
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "tags,counts", "[a,b,c],[1,2,3]");
	}

	@Test
	void c04_mapRoundTrip() throws Exception {
		var nested = new LinkedHashMap<String,Object>();
		nested.put("host", "localhost");
		nested.put("port", 8080);
		var a = new LinkedHashMap<String,Object>();
		a.put("name", "app");
		a.put("database", nested);
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "name,database{host,port}", "app,{localhost,8080}");
	}

	@Test
	void c05_enumRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("size", "LARGE");
		a.put("status", "ACTIVE");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "size,status", "LARGE,ACTIVE");
	}

	@Test
	void c06_multilineStringRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("desc", "line1\nline2\nline3");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals("line1\nline2\nline3", b.get("desc"));
	}

	@Test
	void c07_specialCharStringRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("s", "a{b}c:d\"e");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals("a{b}c:d\"e", b.get("s"));
	}

	@Test
	void c08_booleanStringRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("asBoolean", true);
		a.put("asString", "true");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals(true, b.get("asBoolean"));
		assertEquals("true", b.get("asString"));
	}

	@Test
	void c09_numberStringRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("asNumber", 42);
		a.put("asString", "42");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals(42, b.get("asNumber"));
		assertEquals("42", b.get("asString"));
	}

	@Test
	void c10_nullRoundTrip() throws Exception {
		var hocon = "name = x\nmiddle = null";
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals("x", b.get("name"));
		assertNull(b.get("middle"));
	}

	@Test
	void c11_emptyStringRoundTrip() throws Exception {
		var a = new LinkedHashMap<String,Object>();
		a.put("empty", "");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertEquals("", b.get("empty"));
	}

	@Test
	void c12_complexBeanRoundTrip() throws Exception {
		var nested = new LinkedHashMap<String,Object>();
		nested.put("city", "NYC");
		Map<String,Object> a = map("name", "Bob", "age", 25, "active", true, "tags", list("x", "y"), "address", nested, "empty", "");
		var hocon = HoconSerializer.DEFAULT.write(a);
		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(b, "name,age,active,tags,address{city},empty", "Bob,25,true,[x,y],{NYC},");
	}

	@Test
	void c13_parserForbiddenCharsRoundTrip() throws Exception {
		Map<String,Object> a = map("caret", "a^b", "slash", "a\\b", "question", "a?b", "bang", "a!b", "at", "a@b", "star", "a*b", "amp", "a&b");

		var hocon = HoconSerializer.DEFAULT.write(a);
		assertTrue(hocon.contains("caret = \"a^b\""));
		assertTrue(hocon.contains("slash = \"a\\\\b\""));
		assertTrue(hocon.contains("question = \"a?b\""));
		assertTrue(hocon.contains("bang = \"a!b\""));
		assertTrue(hocon.contains("at = \"a@b\""));
		assertTrue(hocon.contains("star = \"a*b\""));
		assertTrue(hocon.contains("amp = \"a&b\""));

		var b = (Map<String,Object>) HoconParser.DEFAULT.read(hocon, Map.class, String.class, Object.class);
		assertBean(
			b,
			"caret,slash,question,bang,at,star,amp",
			"a^b,a\\b,a?b,a!b,a@b,a*b,a&b"
		);
	}

	public static class HoconNonFiniteBean {
		public double pos = Double.POSITIVE_INFINITY;
		public double neg = Double.NEGATIVE_INFINITY;
		public double nan = Double.NaN;
		public float fpos = Float.POSITIVE_INFINITY;
		public float fnan = Float.NaN;
	}

	@Test
	void c90_nonFiniteSerializedAsQuotedText() throws Exception {
		var s = HoconSerializer.DEFAULT.write(map("a", Double.POSITIVE_INFINITY, "b", Double.NEGATIVE_INFINITY, "c", Double.NaN));
		assertTrue(s.contains("\"Infinity\""), s);
		assertTrue(s.contains("\"-Infinity\""), s);
		assertTrue(s.contains("\"NaN\""), s);
	}

	@Test
	void c91_nonFiniteBeanRoundTrip() throws Exception {
		var s = HoconSerializer.DEFAULT.write(new HoconNonFiniteBean());
		var b = HoconParser.DEFAULT.read(s, HoconNonFiniteBean.class);
		assertEquals(Double.POSITIVE_INFINITY, b.pos);
		assertEquals(Double.NEGATIVE_INFINITY, b.neg);
		assertTrue(Double.isNaN(b.nan));
		assertEquals(Float.POSITIVE_INFINITY, b.fpos);
		assertTrue(Float.isNaN(b.fnan));
	}

	@Test
	void c92_nonFiniteMapRoundTripToDouble() throws Exception {
		var s = HoconSerializer.DEFAULT.write(map("a", Double.POSITIVE_INFINITY, "b", Double.NaN));
		var b = (Map<String,Double>) HoconParser.DEFAULT.read(s, Map.class, String.class, Double.class);
		assertEquals(Double.POSITIVE_INFINITY, b.get("a"));
		assertTrue(Double.isNaN(b.get("b")));
	}

	@Test
	void c93_exponentBeyondBigDecimalRangeParsesAsInfinity() throws Exception {
		var b = (Map<String,Object>) HoconParser.DEFAULT.read("{a: 1e99999999999}", Map.class, String.class, Object.class);
		assertEquals(Double.POSITIVE_INFINITY, ((Number)b.get("a")).doubleValue());
	}
}
