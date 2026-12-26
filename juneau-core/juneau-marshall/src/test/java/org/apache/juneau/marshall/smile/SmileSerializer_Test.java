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
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.apache.juneau.bct.BctAssertions.assertSize;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link SmileSerializer}.
 */
class SmileSerializer_Test extends TestBase {

	private static void test(Object input, String expected) throws Exception {
		var b = SmileSerializer.DEFAULT.write(input);
		assertEquals("3A 29 0A 01 " + expected, toSpacedHex(b));
	}

	@Test
	void a01_scalarEncodings() throws Exception {
		test(null, "21");
		test(false, "22");
		test(true, "23");
		test(0, "C0");
		test(1, "C2");
		test(-1, "C1");
		test(23, "24 AE");
		test(24, "24 B0");
		test("", "20");
		test("a", "40 61");
		test(ints(), "F8 F9");
		test(ints(1, 2, 3), "F8 C2 C4 C6 F9");
		test(JsonMap.ofString("{}"), "FA FB");
		for (var n : new long[] {100, 1000, 1000000, -100, 5000000000L})
			assertEquals(n, ((Number)SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(n), Object.class)).longValue());
		assertEquals(1.1, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(1.1), Double.class), 0.0);
	}

	public static class Person {
		public String name = "John Smith";
		public int age = 21;
		public Person() {}
		public Person(String name, int age) { this.name = name; this.age = age; }
	}

	@Test
	void a02_simpleBean() throws Exception {
		var a = new Person();
		var bytes = SmileSerializer.DEFAULT.write(a);
		assertNotNull(bytes);
		assertTrue(bytes.length > 0);
		var parsed = SmileParser.DEFAULT.read(bytes, Person.class);
		assertEquals(a.name, parsed.name);
		assertEquals(a.age, parsed.age);
	}

	@Test
	void a03_roundTrip() throws Exception {
		var a = new Person("Alice", 30);
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, Person.class);
		assertEquals("Alice", b.name);
		assertEquals(30, b.age);
	}

	@Test
	void c01_simpleBean() throws Exception {
		var a = new Bean1("x", 42, true);
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, Bean1.class);
		assertEquals("x", b.s);
		assertEquals(42, b.i);
		assertTrue(b.b);
	}

	@Test
	void c02_nestedBean() throws Exception {
		var a = new Bean2("outer", new Bean1("inner", 1, false));
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, Bean2.class);
		assertEquals("outer", b.name);
		assertEquals("inner", b.child.s);
		assertEquals(1, b.child.i);
		assertFalse(b.child.b);
	}

	@Test
	void c03_collectionOfBeans() throws Exception {
		var list = list(new Bean1("a", 1, true), new Bean1("b", 2, false));
		var bytes = SmileSerializer.DEFAULT.write(list);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonList.class);
		assertSize(2, parsed);
		assertEquals("a", parsed.getMap(0).getString("s"));
		assertEquals("b", parsed.getMap(1).getString("s"));
	}

	@Test
	void c04_mapProperty() throws Exception {
		var m = JsonMap.of("x", 1, "y", "z");
		var bytes = SmileSerializer.DEFAULT.write(m);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertEquals(1, parsed.getInt("x"));
		assertEquals("z", parsed.getString("y"));
	}

	@Test
	void c05_nullValues() throws Exception {
		var m = JsonMap.of("a", 1, "b", null, "c", "x");
		var bytes = SmileSerializer.DEFAULT.write(m);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertEquals(1, parsed.getInt("a"));
		assertNull(parsed.get("b"));
		assertEquals("x", parsed.getString("c"));
	}

	@Test
	void c06_booleanValues() throws Exception {
		test(false, "22");
		test(true, "23");
	}

	@Test
	void c07_integerValues() throws Exception {
		test(0, "C0");
		test(-1, "C1");
		assertEquals(255, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(255), Integer.class));
		assertEquals(-255, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(-255), Integer.class));
	}

	@Test
	void c08_floatValues() throws Exception {
		test(0.0f, "28 00 00 00 00 00");
		assertEquals(1.5, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(1.5), Double.class), 0.0);
	}

	@Test
	void c09_stringValues() throws Exception {
		test("", "20");
		test("hello", "44 68 65 6C 6C 6F");
	}

	@Test
	void c10_binaryValues() throws Exception {
		var data = new byte[] { 1, 2, 3 };
		var bytes = SmileSerializer.DEFAULT.write(data);
		assertEquals("3A 29 0A 01 E8 83 00 40 40 03", toSpacedHex(bytes));
		var parsed = SmileParser.DEFAULT.read(bytes, byte[].class);
		assertArrayEquals(data, parsed);
	}

	@Test
	void c11_enumValues() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(Size.LARGE);
		assertEquals("3A 29 0A 01 44 4C 41 52 47 45", toSpacedHex(bytes));
		var parsed = SmileParser.DEFAULT.read(bytes, Size.class);
		assertEquals(Size.LARGE, parsed);
	}

	@Test
	void c12_objectSwaps() throws Exception {
		var s = SmileSerializer.create().swaps(LowercaseStringSwap.class).build();
		var bytes = s.write("SWAPPED");
		var p = SmileParser.create().swaps(LowercaseStringSwap.class).build();
		var parsed = p.read(bytes, String.class);
		assertEquals("swapped", parsed);
	}

	@Test
	void c13_emptyBean() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(JsonMap.ofString("{}"));
		assertEquals("3A 29 0A 01 FA FB", toSpacedHex(bytes));
		var parsed = SmileParser.DEFAULT.read(bytes, JsonMap.class);
		assertTrue(parsed.isEmpty());
	}

	@Test
	void c14_emptyCollections() throws Exception {
		test(ints(), "F8 F9");
		test(JsonMap.ofString("{}"), "FA FB");
	}

	@Test
	void c15_typeName() throws Exception {
		var s = SmileSerializer.create().addBeanTypesSmile().addRootType().keepNullProperties().build();
		var bytes = s.write(new Bean1("x", 1, true));
		assertNotNull(bytes);
		assertTrue(bytes.length > 0);
		var parsed = SmileParser.DEFAULT.read(bytes, Bean1.class);
		assertEquals("x", parsed.s);
		assertEquals(1, parsed.i);
	}

	@Test
	void c16_deeplyNestedBean() throws Exception {
		var a = new NestedBean("a", new NestedBean("b", new NestedBean("c", null)));
		var bytes = SmileSerializer.DEFAULT.write(a);
		var b = SmileParser.DEFAULT.read(bytes, NestedBean.class);
		assertEquals("a", b.name);
		assertEquals("b", b.child.name);
		assertEquals("c", b.child.child.name);
		assertNull(b.child.child.child);
	}

	@Test
	void c17_collectionOfStrings() throws Exception {
		test(list("a", "b", "c"), "F8 40 61 40 62 40 63 F9");
	}

	@Test
	void c18_collectionOfNumbers() throws Exception {
		var list = list(1, 2.5, 3);
		var bytes = SmileSerializer.DEFAULT.write(list);
		var parsed = SmileParser.DEFAULT.read(bytes, JsonList.class);
		assertSize(3, parsed);
		assertEquals(1, parsed.getInt(0));
		assertEquals(2.5, ((Number)parsed.get(1)).doubleValue(), 0.001);
		assertEquals(3, parsed.getInt(2));
	}

	@Test
	void c19_spacedHexOutput() throws Exception {
		assertEquals(1, SmileParser.DEFAULT_SPACED_HEX.read(
			SmileSerializer.DEFAULT_SPACED_HEX.write(JsonMap.of("a", 1)), JsonMap.class).getInt("a"));
	}

	@Test
	void c20_base64Output() throws Exception {
		assertEquals(1, SmileParser.DEFAULT_BASE64.read(
			SmileSerializer.DEFAULT_BASE64.write(JsonMap.of("a", 1)), JsonMap.class).getInt("a"));
	}

	@Test
	void c21_spacedHexByteArrayPropertyHonorsBinaryFormat() throws Exception {
		var bean = new BeanWithBytes();
		var defaultOut = SmileSerializer.DEFAULT.write(bean);
		var spacedHexOut = SmileSerializer.DEFAULT_SPACED_HEX.write(bean);
		assertFalse(Arrays.equals(defaultOut, spacedHexOut), "SpacedHex output should differ from the native binary output");
		var parsed = SmileParser.DEFAULT_SPACED_HEX.read(spacedHexOut, BeanWithBytes.class);
		assertArrayEquals(bean.data, parsed.data);
	}

	@Test
	void c22_base64ByteArrayPropertyHonorsBinaryFormat() throws Exception {
		var bean = new BeanWithBytes();
		var defaultOut = SmileSerializer.DEFAULT.write(bean);
		var base64Out = SmileSerializer.DEFAULT_BASE64.write(bean);
		assertFalse(Arrays.equals(defaultOut, base64Out), "Base64 output should differ from the native binary output");
		var parsed = SmileParser.DEFAULT_BASE64.read(base64Out, BeanWithBytes.class);
		assertArrayEquals(bean.data, parsed.data);
	}

	@Test
	void c23_spacedHexTopLevelByteArrayHonorsBinaryFormat() throws Exception {
		var data = new byte[] { 1, 2, 3 };
		var defaultOut = SmileSerializer.DEFAULT.write(data);
		var spacedHexOut = SmileSerializer.DEFAULT_SPACED_HEX.write(data);
		assertFalse(Arrays.equals(defaultOut, spacedHexOut), "SpacedHex output should differ from the native binary output");
		var parsed = SmileParser.DEFAULT_SPACED_HEX.read(spacedHexOut, byte[].class);
		assertArrayEquals(data, parsed);
	}

	/** Bean with a single byte[] property, used to exercise the MarshalledPropertyPostProcessor bean-property path. */
	public static class BeanWithBytes {
		public byte[] data = { 1, 2, 3 };
	}

	public static class Bean1 {
		public String s;
		public int i;
		public boolean b;
		public Bean1() {}
		public Bean1(String s, int i, boolean b) { this.s = s; this.i = i; this.b = b; }
	}

	public static class Bean2 {
		public String name;
		public Bean1 child;
		public Bean2() {}
		public Bean2(String name, Bean1 child) { this.name = name; this.child = child; }
	}

	public static class NestedBean {
		public String name;
		public NestedBean child;
		public NestedBean() {}
		public NestedBean(String name, NestedBean child) { this.name = name; this.child = child; }
	}


	enum Size { SMALL, MEDIUM, LARGE }

	public static class LowercaseStringSwap extends ObjectSwap<String,String> {
		@Override
		public String swap(MarshallingSession session, String o) { return o == null ? null : o.toLowerCase(); }
		@Override
		public String unswap(MarshallingSession session, String o, ClassMeta<?> hint, String attrName) { return o; }
	}
}
