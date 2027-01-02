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
package org.apache.juneau.marshall.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.collections.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swaps.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for nested lists of structs, lists inside structs and byte arrays in the Parquet format.
 */
class ParquetNestedListRoundTrip_Test extends TestBase {

	public static class A {
		public int a;
		public String b;

		public A() {}

		public A(int a, String b) {
			this.a = a;
			this.b = b;
		}
	}

	public static class HoldsA2 {
		public A[][] x;
	}

	public static class HoldsListA2 {
		public List<A[][]> x;
	}

	public static class Row {
		public String name;
		public List<A> items;
	}

	public static class Bytes {
		public byte[] data;
		public byte[][] many;
	}

	private static <T> T roundTrip(T value, java.lang.reflect.Type type, java.lang.reflect.Type... args) throws Exception {
		var bytes = ParquetSerializer.DEFAULT.write(value);
		T parsed = ParquetParser.DEFAULT.read(bytes, type, args);
		assertArrayEquals(bytes, ParquetSerializer.DEFAULT.write(parsed));
		return parsed;
	}

	private static A[][] a2() {
		return new A[][]{{new A(1, "one"), new A(2, "two")}, {}, {new A(3, null)}};
	}

	@Test
	void a01_arrayOfArraysOfBeansInBean() throws Exception {
		var h = new HoldsA2();
		h.x = a2();
		var p = roundTrip(h, HoldsA2.class);
		assertEquals(3, p.x.length);
		assertEquals(2, p.x[0].length);
		assertEquals("two", p.x[0][1].b);
		assertEquals(0, p.x[1].length);
		assertEquals(3, p.x[2][0].a);
	}

	@Test
	void a02_listOfArraysOfBeansInBean() throws Exception {
		var h = new HoldsListA2();
		h.x = new ArrayList<>(Arrays.<A[][]>asList(a2(), new A[][]{{new A(9, "z")}}));
		var p = roundTrip(h, HoldsListA2.class);
		assertEquals(2, p.x.size());
		assertEquals("one", p.x.get(0)[0][0].b);
		assertEquals(9, p.x.get(1)[0][0].a);
	}

	@Test
	void a03_rootArrayOfArraysOfArraysOfBeans() throws Exception {
		var v = new A[][][]{a2(), {{new A(7, "q")}}};
		var p = roundTrip(v, A[][][].class);
		assertEquals(2, p.length);
		assertEquals("q", p[1][0][0].b);
	}

	@Test
	void a04_rootMapOfListsOfNestedArrays() throws Exception {
		var m = new LinkedHashMap<String,List<A[][][]>>();
		m.put("k", new ArrayList<>(Arrays.<A[][][]>asList(new A[][][]{a2(), {{new A(5, "five")}}})));
		Map<String,List<A[][][]>> p = roundTrip(m, Map.class, String.class, List.class, A[][][].class);
		assertEquals("five", p.get("k").get(0)[1][0][0].b);
		assertEquals("two", p.get("k").get(0)[0][0][1].b);
	}

	@Test
	void a05_beanWithListOfBeansRoundTrips() throws Exception {
		var r = new Row();
		r.name = "n";
		r.items = new ArrayList<>(Arrays.asList(new A(1, "x"), new A(2, "y")));
		var p = roundTrip(r, Row.class);
		assertEquals(2, p.items.size());
		assertEquals("y", p.items.get(1).b);
	}

	@Test
	void b01_byteArrays() throws Exception {
		var b = new Bytes();
		b.data = new byte[]{1, 2, 3};
		b.many = new byte[][]{{4, 5}, {}, {6}};
		var p = roundTrip(b, Bytes.class);
		assertArrayEquals(new byte[]{1, 2, 3}, p.data);
		assertEquals(3, p.many.length);
		assertArrayEquals(new byte[]{4, 5}, p.many[0]);
		assertArrayEquals(new byte[]{6}, p.many[2]);
	}

	@Test
	void b02_byteArraysBase64() throws Exception {
		var s = ParquetSerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var pa = ParquetParser.create().binaryFormat(BinaryFormat.BASE64).build();
		var b = new Bytes();
		b.data = new byte[]{1, 2, 3};
		b.many = new byte[][]{{4, 5}, {6}};
		var bytes = s.write(b);
		var p = pa.read(bytes, Bytes.class);
		assertArrayEquals(new byte[]{1, 2, 3}, p.data);
		assertArrayEquals(new byte[]{4, 5}, p.many[0]);
		assertArrayEquals(new byte[]{6}, p.many[1]);
	}

	@Test
	void b03_listOfByteArraysAndMapOfByteArrays() throws Exception {
		var s = ParquetSerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var pa = ParquetParser.create().binaryFormat(BinaryFormat.BASE64).build();
		var l = new ArrayList<byte[]>(Arrays.asList(new byte[]{1}, new byte[]{2, 3}));
		List<byte[]> pl = pa.read(s.write(l), List.class, byte[].class);
		assertArrayEquals(new byte[]{2, 3}, pl.get(1));
		var m = new LinkedHashMap<String,byte[]>();
		m.put("a", new byte[]{7, 8});
		Map<String,byte[]> pm = pa.read(s.write(m), Map.class, String.class, byte[].class);
		assertArrayEquals(new byte[]{7, 8}, pm.get("a"));
	}

	public static class ValueOnly {
		public String value;

		public ValueOnly() {}

		public ValueOnly(String value) {
			this.value = value;
		}
	}

	public static class HoldsValues {
		public List<ValueOnly> items;
	}

	public static class Names {
		public List<List<String>> names;
	}

	public static class Unrelated {
		public String z;
	}

	@Test
	void d01_listOfListsOfStrings() throws Exception {
		var h = new Names();
		h.names = new ArrayList<>(Arrays.asList(new ArrayList<>(Arrays.asList("a", "b")), new ArrayList<>(Arrays.asList("c"))));
		var p = roundTrip(h, Names.class);
		assertEquals(2, p.names.size());
		assertEquals("b", p.names.get(0).get(1));
	}

	@Test
	void d02_untypedTargetKeepsValueWrapperColumns() throws Exception {
		var h = new HoldsValues();
		h.items = new ArrayList<>(Arrays.asList(new ValueOnly("x"), new ValueOnly("y")));
		var bytes = ParquetSerializer.DEFAULT.write(h);
		List<?> p = ParquetParser.DEFAULT.read(bytes, List.class, JsonMap.class);
		assertEquals(1, p.size());
	}

	@Test
	void d03_nestedStructTargetNotABean() throws Exception {
		var h = new HoldsA2();
		h.x = a2();
		var bytes = ParquetSerializer.DEFAULT.write(h);
		List<?> p = ParquetParser.DEFAULT.read(bytes, List.class, JsonMap.class);
		assertEquals(1, p.size());
	}

	@Test
	void d04_nestedStructPropertyUnknownToTarget() throws Exception {
		var h = new HoldsA2();
		h.x = a2();
		var bytes = ParquetSerializer.DEFAULT.write(h);
		var pa = ParquetParser.create().ignoreUnknownBeanProperties().build();
		var p = pa.read(bytes, Unrelated.class);
		assertNotNull(p);
	}

	@Test
	void e01_mismatchedListShapesFail() throws Exception {
		var cols = new LinkedHashMap<String,Object>();
		cols.put("list.element.a", new ArrayList<>(Arrays.asList(1, 2)));
		cols.put("list.element.b", new ArrayList<>(Arrays.asList(1)));
		var session = ParquetParser.DEFAULT.createSession().build();
		var m = ParquetParserSession.class.getDeclaredMethod("assembleListNode", Map.class, int.class, int.class);
		m.setAccessible(true);
		var e = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> m.invoke(session, cols, 0, 2));
		assertTrue(e.getCause() instanceof ParseException);
	}

	public static class Optionals {
		public List<Optional<String>> x;
	}

	public static class Inner {
		public List<ValueOnly> items;
	}

	public static class Outer {
		public Object in;
	}

	@Test
	void d05_listOfOptionalsIsNotTreatedAsStructs() throws Exception {
		var h = new Optionals();
		h.x = new ArrayList<>(Arrays.asList(Optional.of("a"), Optional.of("b")));
		var bytes = ParquetSerializer.DEFAULT.write(h);
		var p = ParquetParser.DEFAULT.read(bytes, Optionals.class);
		assertNotNull(p);
	}

	@Test
	void d06_structListUnderUntypedProperty() throws Exception {
		var inner = new Inner();
		inner.items = new ArrayList<>(Arrays.asList(new ValueOnly("x"), new ValueOnly("y")));
		var o = new Outer();
		o.in = inner;
		var bytes = ParquetSerializer.DEFAULT.write(o);
		var p = ParquetParser.DEFAULT.read(bytes, Outer.class);
		assertNotNull(p);
	}

	public static class Holder {
		public List<A> items;
	}

	public static class AllNullable {
		public String a;
		public Integer b;
	}

	private static List<A> listOf(A... a) {
		return new ArrayList<>(Arrays.asList(a));
	}

	@Test
	void f01_rootListLeadingNull() throws Exception {
		List<A> p = roundTrip(listOf(null, new A(1, "x"), new A(2, "y")), List.class, A.class);
		assertEquals(3, p.size());
		assertNull(p.get(0));
		assertEquals("x", p.get(1).b);
		assertEquals(2, p.get(2).a);
	}

	@Test
	void f02_rootListMiddleAndTrailingNull() throws Exception {
		List<A> p = roundTrip(listOf(new A(1, "x"), null, new A(2, "y"), null), List.class, A.class);
		assertEquals(4, p.size());
		assertEquals("x", p.get(0).b);
		assertNull(p.get(1));
		assertEquals(2, p.get(2).a);
		assertNull(p.get(3));
	}

	@Test
	void f03_beanPropertyListWithNulls() throws Exception {
		var h = new Holder();
		h.items = listOf(null, new A(1, "x"), null, new A(2, null), null);
		var p = roundTrip(h, Holder.class);
		assertEquals(5, p.items.size());
		assertNull(p.items.get(0));
		assertEquals("x", p.items.get(1).b);
		assertNull(p.items.get(2));
		assertEquals(2, p.items.get(3).a);
		assertNull(p.items.get(4));
	}

	@Test
	void f04_beanPropertyListOnlyNulls() throws Exception {
		var h = new Holder();
		h.items = listOf(null, null);
		var p = roundTrip(h, Holder.class);
		assertEquals(2, p.items.size());
		assertNull(p.items.get(0));
		assertNull(p.items.get(1));
	}

	@Test
	void f05_allNullPropertiesBeanInList() throws Exception {
		var n = new AllNullable();
		var x = new AllNullable();
		x.a = "v";
		var h = new ArrayList<AllNullable>(Arrays.asList(x, n, null));
		List<AllNullable> p = roundTrip(h, List.class, AllNullable.class);
		assertEquals(3, p.size());
		assertEquals("v", p.get(0).a);
		assertNull(p.get(2));
		assertNotNull(p.get(1));
		assertNull(p.get(1).a);
	}

	public static class HoldsAllNullable {
		public List<AllNullable> items;
	}

	@Test
	void f08_allNullBeanInBeanPropertyListReadsAsNull() throws Exception {
		var h = new HoldsAllNullable();
		h.items = new ArrayList<>(Arrays.asList(new AllNullable(), null));
		var p = roundTrip(h, HoldsAllNullable.class);
		assertEquals(2, p.items.size());
		assertNull(p.items.get(0));
		assertNull(p.items.get(1));
	}

	public static class Clash {
		@SuppressWarnings("java:S116") // The field name is the name of the null marker column.
		public String _null;
	}

	@Test
	void f09_nullRowColumnNameClash() {
		var l = new ArrayList<Clash>(Arrays.asList(new Clash(), null));
		assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(l));
		assertNotNull(ParquetSerializer.DEFAULT.write(new ArrayList<>(Arrays.asList(new Clash()))));
	}

	@Test
	void f06_rootArrayWithNulls() throws Exception {
		var p = roundTrip(new A[]{null, new A(1, "x"), null}, A[].class);
		assertEquals(3, p.length);
		assertNull(p[0]);
		assertEquals("x", p[1].b);
		assertNull(p[2]);
	}

	@Test
	void f07_rootBeanWithAllNullPropertiesStaysABean() throws Exception {
		var p = roundTrip(new AllNullable(), AllNullable.class);
		assertNotNull(p);
		assertNull(p.a);
	}

	public static class OptBytes {
		public Optional<byte[]> data;
		public Map<String,Optional<byte[]>> map;
	}

	@Test
	void b04_optionalByteArraysBase64() throws Exception {
		var s = ParquetSerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var pa = ParquetParser.create().binaryFormat(BinaryFormat.BASE64).build();
		var b = new OptBytes();
		b.data = Optional.of(new byte[]{1, 2, 3});
		b.map = new LinkedHashMap<>();
		b.map.put("a", Optional.of(new byte[]{4, 5}));
		var p = pa.read(s.write(b), OptBytes.class);
		assertArrayEquals(new byte[]{1, 2, 3}, p.data.get());
		assertArrayEquals(new byte[]{4, 5}, p.map.get("a").get());
	}

	@Test
	void b05_optionalByteArraysDefaultFormat() throws Exception {
		var b = new OptBytes();
		b.data = Optional.of(new byte[]{1, 2, 3});
		var p = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(b), OptBytes.class);
		assertArrayEquals(new byte[]{1, 2, 3}, p.data.get());
	}
}
