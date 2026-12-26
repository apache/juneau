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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.apache.juneau.bct.BctAssertions.assertSize;

import java.io.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link IonBinaryParser}.
 */
class IonBinaryParser_Test extends TestBase {

	@Test
	void d01_readSimpleBean() throws Exception {
		var bytes = IonBinarySerializer.DEFAULT.write(JsonMap.of("name", "Alice", "age", 30));
		var bean = IonBinaryParser.DEFAULT.read(bytes, Person.class);
		assertEquals("Alice", bean.name);
		assertEquals(30, bean.age);
	}

	@Test
	void d02_readNestedBean() throws Exception {
		var outer = JsonMap.of("name", "outer", "child", JsonMap.of("s", "inner", "i", 1, "b", false));
		var bytes = IonBinarySerializer.DEFAULT.write(outer);
		var bean = IonBinaryParser.DEFAULT.read(bytes, IonBinarySerializer_Test.Bean2.class);
		assertEquals("outer", bean.name);
		assertEquals("inner", bean.child.s);
		assertEquals(1, bean.child.i);
		assertFalse(bean.child.b);
	}

	@Test
	void d03_readCollectionOfBeans() throws Exception {
		var list = list(
			JsonMap.of("s", "a", "i", 1, "b", true),
			JsonMap.of("s", "b", "i", 2, "b", false));
		var bytes = IonBinarySerializer.DEFAULT.write(list);
		var parsed = IonBinaryParser.DEFAULT.read(bytes, JsonList.class);
		assertSize(2, parsed);
		assertEquals("a", parsed.getMap(0).getString("s"));
		assertEquals("b", parsed.getMap(1).getString("s"));
	}

	@Test
	void d04_readMapProperty() throws Exception {
		var m = JsonMap.of("data", JsonMap.of("x", 1, "y", 2));
		var bytes = IonBinarySerializer.DEFAULT.write(m);
		var parsed = IonBinaryParser.DEFAULT.read(bytes, JsonMap.class);
		var data = parsed.getMap("data");
		assertEquals(1, data.getInt("x"));
		assertEquals(2, data.getInt("y"));
	}

	@Test
	void d05_readNullValues() throws Exception {
		var m = JsonMap.of("a", 1, "b", null);
		var bytes = IonBinarySerializer.DEFAULT.write(m);
		var parsed = IonBinaryParser.DEFAULT.read(bytes, JsonMap.class);
		assertNull(parsed.get("b"));
	}

	@Test
	void d06_readBooleans() throws Exception {
		assertEquals(false, IonBinaryParser.DEFAULT.read(fromHex("E00100EA10"), Boolean.class));
		assertEquals(true, IonBinaryParser.DEFAULT.read(fromHex("E00100EA11"), Boolean.class));
	}

	@Test
	void d07_readIntegers() throws Exception {
		assertEquals(100, IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(100), Integer.class));
		assertEquals(1000000L, IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(1000000), Long.class));
	}

	@Test
	void d08_readNegativeIntegers() throws Exception {
		assertEquals(-1, IonBinaryParser.DEFAULT.read(fromHex("E00100EA3101"), Integer.class));
		assertEquals(-100, IonBinaryParser.DEFAULT.read(fromHex("E00100EA3164"), Integer.class));
	}

	@Test
	void d09_readFloats() throws Exception {
		var bytes = IonBinarySerializer.DEFAULT.write(1.5);
		assertEquals(1.5, IonBinaryParser.DEFAULT.read(bytes, Double.class), 0.001);
	}

	@Test
	void d10_readStrings() throws Exception {
		assertEquals("hello", IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write("hello"), String.class));
	}

	@Test
	void d11_readBinary() throws Exception {
		var data = new byte[] { 1, 2, 3 };
		var bytes = IonBinarySerializer.DEFAULT.write(data);
		assertArrayEquals(data, IonBinaryParser.DEFAULT.read(bytes, byte[].class));
	}

	@Test
	void d12_readEnums() throws Exception {
		var bytes = IonBinarySerializer.DEFAULT.write(IonBinarySerializer_Test.Size.LARGE);
		assertEquals(IonBinarySerializer_Test.Size.LARGE, IonBinaryParser.DEFAULT.read(bytes, IonBinarySerializer_Test.Size.class));
	}

	@Test
	void d14_readEmptyStructures() throws Exception {
		var emptyList = IonBinaryParser.DEFAULT.read(fromHex("E00100EAB0"), JsonList.class);
		assertTrue(emptyList.isEmpty());
		var emptyMap = IonBinaryParser.DEFAULT.read(fromHex("E00100EAD0"), JsonMap.class);
		assertTrue(emptyMap.isEmpty());
	}

	@Test
	void d16_spacedHexInput() throws Exception {
		assertEquals("v", IonBinaryParser.DEFAULT_SPACED_HEX.read(
			IonBinarySerializer.DEFAULT_SPACED_HEX.write(JsonMap.of("k", "v")), JsonMap.class).getString("k"));
	}

	@Test
	void d17_base64Input() throws Exception {
		assertEquals("v", IonBinaryParser.DEFAULT_BASE64.read(
			IonBinarySerializer.DEFAULT_BASE64.write(JsonMap.of("k", "v")), JsonMap.class).getString("k"));
	}

	@Test
	void d18_readTinyAscii() throws Exception {
		var tagged = fromHex("E00100EA83616263");
		var parsed = IonBinaryParser.DEFAULT.read(tagged, String.class);
		assertEquals("abc", parsed);
	}

	@Test
	void d20_readFromInputStream() throws Exception {
		var bytes = IonBinarySerializer.DEFAULT.write(JsonMap.of("x", 1));
		try (var is = new ByteArrayInputStream(bytes)) {
			var m = IonBinaryParser.DEFAULT.read(is, JsonMap.class);
			assertEquals(1, m.getInt("x"));
		}
	}

	//====================================================================================================
	// Malformed input -- IonBinaryParserSession error-path branches
	//====================================================================================================

	@Test
	void d21_wrongDataTypeForBeanTargetThrows() {
		// "81 01" == a 1-element array [1]; a bean target requires a MAP wire type.
		var ex = assertThrows(Exception.class, ()->IonBinaryParser.DEFAULT.read(fromHex("E00100EAB32101"), Person.class));
		assertTrue(ex.getMessage().contains("Invalid data type"));
	}

	public static class Person {
		public String name;
		public int age;
	}
}
