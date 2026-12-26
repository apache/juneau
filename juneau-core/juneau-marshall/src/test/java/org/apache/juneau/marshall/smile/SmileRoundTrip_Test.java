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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.apache.juneau.bct.BctAssertions.assertSize;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for Smile serialization.
 */
class SmileRoundTrip_Test extends TestBase {

	@Test
	void e01_simpleBeanRoundTrip() throws Exception {
		var a = new SmileSerializer_Test.Bean1("x", 42, true);
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, SmileSerializer_Test.Bean1.class);
		assertEquals(a.s, b.s);
		assertEquals(a.i, b.i);
		assertEquals(a.b, b.b);
	}

	@Test
	void e02_nestedBeanRoundTrip() throws Exception {
		var a = new SmileSerializer_Test.Bean2("outer", new SmileSerializer_Test.Bean1("inner", 1, false));
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, SmileSerializer_Test.Bean2.class);
		assertEquals(a.name, b.name);
		assertEquals(a.child.s, b.child.s);
	}

	@Test
	void e03_collectionOfBeansRoundTrip() throws Exception {
		var list = list(new SmileSerializer_Test.Bean1("a", 1, true), new SmileSerializer_Test.Bean1("b", 2, false));
		var bytes = SmileSerializer.DEFAULT.write(list);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonList.class);
		assertSize(2, parsed);
		assertEquals("a", parsed.getMap(0).getString("s"));
		assertEquals("b", parsed.getMap(1).getString("s"));
	}

	@Test
	void e04_mapRoundTrip() throws Exception {
		var m = JsonMap.of("a", 1, "b", "x", "c", list(1, 2, 3));
		var bytes = SmileSerializer.DEFAULT.write(m);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertEquals(1, parsed.getInt("a"));
		assertEquals("x", parsed.getString("b"));
		assertSize(3, parsed.getList("c"));
	}

	@Test
	void e05_allPrimitiveTypesRoundTrip() throws Exception {
		var m = JsonMap.of("i", 1, "l", 2L, "f", 3.0f, "d", 4.0, "b", true, "s", "x");
		var bytes = SmileSerializer.DEFAULT.write(m);
		var p = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertEquals(1, p.getInt("i"));
		assertEquals(2L, p.getLong("l"));
		assertEquals(3.0f, ((Number)p.get("f")).floatValue(), 0.001f);
		assertEquals(4.0, ((Number)p.get("d")).doubleValue(), 0.001);
		assertTrue(p.getBoolean("b"));
		assertEquals("x", p.getString("s"));
	}

	@Test
	void e06_nullRoundTrip() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(null);
		var parsed = SmileParser.DEFAULT.read(bytes, Object.class);
		assertNull(parsed);
	}

	@Test
	void e07_binaryDataRoundTrip() throws Exception {
		var data = new byte[] { 1, 2, 3, 4, 5 };
		var bytes = SmileSerializer.DEFAULT.write(data);
		assertArrayEquals(data, SmileParser.DEFAULT.read(bytes, byte[].class));
	}

	@Test
	void e08_stringEdgeCasesRoundTrip() throws Exception {
		assertEquals("", roundTrip("", String.class));
		assertEquals("\u20AC", roundTrip("\u20AC", String.class));
	}

	@Test
	void e09_integerBoundariesRoundTrip() throws Exception {
		assertEquals(23, roundTrip(23, Integer.class));
		assertEquals(24, roundTrip(24, Integer.class));
		assertEquals(255, roundTrip(255, Integer.class));
		assertEquals(256, roundTrip(256, Integer.class));
	}

	@Test
	void e10_enumRoundTrip() throws Exception {
		assertEquals(SmileSerializer_Test.Size.LARGE, roundTrip(SmileSerializer_Test.Size.LARGE, SmileSerializer_Test.Size.class));
	}

	@Test
	void e12_complexBeanRoundTrip() throws Exception {
		var m = JsonMap.of(
			"name", "test",
			"tags", list("a", "b"),
			"meta", JsonMap.of("x", 1, "y", 2));
		var bytes = SmileSerializer.DEFAULT.write(m);
		var p = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertEquals("test", p.getString("name"));
		assertSize(2, p.getList("tags"));
		assertEquals(1, p.getMap("meta").getInt("x"));
	}

	@Test
	void e13_emptyCollectionsRoundTrip() throws Exception {
		var emptyList = SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(list()), JsonList.class);
		assertTrue(emptyList.isEmpty());
		var emptyMap = SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(JsonMap.ofString("{}")), JsonMap.class);
		assertTrue(emptyMap.isEmpty());
	}

	private static <T> T roundTrip(T o, Class<T> type) throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(o);
		return SmileParser.DEFAULT.read(bytes, type);
	}
}
