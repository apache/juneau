// ***************************************************************************************************************************
// * Licensed to the Apache Software Foundation (ASF) under one or more contributor license agreements.  See the NOTICE file *
// * distributed with this work for additional information regarding copyright ownership.  The ASF licenses this file        *
// * to you under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance            *
// * with the License.  You may obtain a copy of the License at                                                              *
// *                                                                                                                         *
// *  http://www.apache.org/licenses/LICENSE-2.0                                                                             *
// *                                                                                                                         *
// * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an  *
// * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the License for the        *
// * specific language governing permissions and limitations under the License.                                              *
// ***************************************************************************************************************************
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Targeted coverage tests for the type-dispatch branches of {@link IonBinaryParserSession}.
 *
 * <p>Inputs are produced with {@link IonBinarySerializer} so the tests exercise the parser's target-type handling
 * (optionals, swaps, builders, unknown properties, error paths, scalar narrowing, null map keys) rather than the
 * wire format, which is covered by the conformance tests.
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline than as constants.
	"java:S1854", // Dead stores into variables that exist only to be passed through a parser call.
	"java:S2699", // Several tests only assert that a branch is reached without an unexpected exception.
	"unused" // Exception parameters in catch blocks are intentionally unused.
})
class IonBinaryParserSession_Test extends TestBase {

	private static byte[] d(Object o) throws Exception {
		return IonBinarySerializer.DEFAULT.write(o);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Optional targets.
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_optionalOfString() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d("x"), Optional.class, String.class);
		assertEquals(Optional.of("x"), o);
	}

	@Test void a02_optionalRaw() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d("x"), Optional.class);
		assertEquals(Optional.of("x"), o);
	}

	@Test void a03_optionalNull() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d(null), Optional.class, String.class);
		assertEquals(Optional.empty(), o);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Builder and swap targets.
	//------------------------------------------------------------------------------------------------------------------

	public static class B01_Pojo {
		public int a;
		boolean createdByBuilder;

		public B01_Pojo(B01_Builder x) {
			if (x != null)
				a = x.a;
		}

		public static B01_Builder create() {
			return new B01_Builder();
		}
	}

	public static class B01_Builder {
		public int a;

		public B01_Pojo build() {
			var x = new B01_Pojo(this);
			x.createdByBuilder = true;
			return x;
		}
	}

	@Test void b01_beanCreatedByBuilder() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d(JsonMap.of("a", 7)), B01_Pojo.class);
		assertEquals(7, o.a);
		assertTrue(o.createdByBuilder);
	}

	public static class B02_Value {
		public final String s;
		public B02_Value(String s) { this.s = s; }
	}

	public static class B02_Swap extends ObjectSwap<B02_Value,String> {
		@Override public String swap(MarshallingSession session, B02_Value o) { return "v:" + o.s; }
		@Override public B02_Value unswap(MarshallingSession session, String f, ClassMeta<?> hint) { return new B02_Value(f.substring(2)); }
	}

	@Test void b02_objectSwapRoundTrip() throws Exception {
		var s = IonBinarySerializer.create().swaps(B02_Swap.class).build();
		var p = IonBinaryParser.create().swaps(B02_Swap.class).build();
		var o = p.read(s.write(new B02_Value("hi")), B02_Value.class);
		assertEquals("hi", o.s);
	}

	@Test void b03_objectSwapNullValue() throws Exception {
		var p = IonBinaryParser.create().swaps(B02_Swap.class).build();
		assertNull(p.read(d(null), B02_Value.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Bean properties: type-name property, unknown properties, setter failures.
	//------------------------------------------------------------------------------------------------------------------

	public static class C01_Bean {
		public String x;
	}

	@Test void c01_beanTypePropertyIsSkipped() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d(JsonMap.of("_type", "C01_Bean", "x", "hello")), C01_Bean.class);
		assertEquals("hello", o.x);
	}

	@Test void c02_unknownPropertyIgnored() throws Exception {
		var p = IonBinaryParser.create().ignoreUnknownBeanProperties().build();
		assertEquals("hello", p.read(d(JsonMap.of("x", "hello", "y", "world")), C01_Bean.class).x);
	}

	@Test void c03_unknownPropertyThrows() throws Exception {
		var input = d(JsonMap.of("x", "hello", "y", "world"));
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, C01_Bean.class));
	}

	public static class C04_Bean {
		private String x;
		public String getX() { return x; }
		public void setX(String x) { throw new IllegalStateException("boom"); }
	}

	@Test void c04_setterThrows() throws Exception {
		var input = d(JsonMap.of("x", "hello"));
		assertThrows(Exception.class, () -> IonBinaryParser.DEFAULT.read(input, C04_Bean.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Null map keys.
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_genericMapNullKey() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put(null, "v");
		var o = (Map<?,?>)IonBinaryParser.DEFAULT.read(d(m), Object.class);
		assertTrue(o.containsKey(null));
		assertEquals("v", o.get(null));
	}

	@Test void d02_typedMapNullKey() throws Exception {
		var m = new LinkedHashMap<String,String>();
		m.put(null, "v");
		var o = (Map<?,?>)IonBinaryParser.DEFAULT.read(d(m), Map.class, String.class, String.class);
		assertTrue(o.containsKey(null));
		assertEquals("v", o.get(null));
	}

	@Test void d03_customNullKeyString() throws Exception {
		var m = new LinkedHashMap<String,String>();
		m.put(null, "v");
		var s = IonBinarySerializer.create().nullKeyString("~").build();
		var p = IonBinaryParser.create().nullKeyString("~").build();
		var o = (Map<?,?>)p.read(s.write(m), Map.class, String.class, String.class);
		assertEquals("v", o.get(null));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Target/value mismatches.
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_beanFromArray() throws Exception {
		var input = d(new int[] {1});
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, C01_Bean.class));
	}

	@Test void e02_mapFromArray() throws Exception {
		var input = d(new int[] {1});
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, HashMap.class));
	}

	@Test void e03_collectionFromInt() throws Exception {
		var input = d(1);
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, ArrayList.class));
	}

	@Test void e04_arrayFromInt() throws Exception {
		var input = d(1);
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, int[].class));
	}

	public static class E05_StringCtor {
		final String value;
		public E05_StringCtor(String s) { this.value = s; }
	}

	@Test void e05_stringConstructibleFromString() throws Exception {
		assertEquals("abc", IonBinaryParser.DEFAULT.read(d("abc"), E05_StringCtor.class).value);
	}

	@Test void e06_stringConstructibleFromInt() throws Exception {
		var input = d(1);
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, E05_StringCtor.class));
	}

	@Test void e07_stringConstructibleFromObjectNotInstantiable() throws Exception {
		var input = d(JsonMap.of("a", 1));
		var ex = assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, E05_StringCtor.class));
		assertTrue(ex.getMessage().contains("could not be instantiated"));
	}

	@Test void e08_stringConstructibleFromObjectWithTypeProperty() throws Exception {
		// A map carrying the type-name property that does not resolve to the target type is rejected.
		var input = d(JsonMap.of("_type", "Unknown"));
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, E05_StringCtor.class));
	}

	@Test void e09_nullIntoStringConstructible() throws Exception {
		assertNull(IonBinaryParser.DEFAULT.read(d(null), E05_StringCtor.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Collections and arrays.
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_listInterfaceFromArray() throws Exception {
		var l = IonBinaryParser.DEFAULT.read(d(new int[] {1, 2, 3}), List.class, Integer.class);
		assertEquals(List.of(1, 2, 3), l);
	}

	@Test void f02_arrayListFromArray() throws Exception {
		var l = IonBinaryParser.DEFAULT.read(d(new int[] {1, 2, 3}), ArrayList.class, Integer.class);
		assertSize(3, l);
	}

	@Test void f03_collectionFromObject() throws Exception {
		// An untyped map cannot be cast to a list.
		var input = d(JsonMap.of("k", 1));
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, JsonList.class));
	}

	@Test void f04_intArrayFromArray() throws Exception {
		assertArrayEquals(new int[] {1, 2, 3}, IonBinaryParser.DEFAULT.read(d(new int[] {1, 2, 3}), int[].class));
	}

	@Test void f05_stringArrayFromArray() throws Exception {
		assertArrayEquals(new String[] {"a", "b"}, IonBinaryParser.DEFAULT.read(d(new String[] {"a", "b"}), String[].class));
	}

	@Test void f06_arrayFromObject() throws Exception {
		var input = d(JsonMap.of("k", 1));
		assertThrows(ParseException.class, () -> IonBinaryParser.DEFAULT.read(input, Object[].class));
	}

	@Test void f07_argsFromArray() throws Exception {
		var s = IonBinaryParser.DEFAULT.getSession();
		var args = s.readArgs(d(new Object[] {1, "hello"}), new Type[] {int.class, String.class});
		assertEquals(2, args.length);
		assertEquals(1, args[0]);
		assertEquals("hello", args[1]);
	}

	@Test void f08_argsFromObject() throws Exception {
		var s = IonBinaryParser.DEFAULT.getSession();
		var input = d(JsonMap.of("k", 1));
		var e = assertThrows(ParseException.class, () -> s.readArgs(input, new Type[] {int.class}));
		assertFalse(e.getMessage().contains("ClassCastException"), e.getMessage());
	}

	@Test void f09_argsFromInt() throws Exception {
		var s = IonBinaryParser.DEFAULT.getSession();
		var input = d(1);
		assertThrows(ParseException.class, () -> s.readArgs(input, new Type[] {int.class}));
	}

	@Test void f10_nestedArrays() throws Exception {
		var list = IonBinaryParser.DEFAULT.read(d(new int[][] {{1, 2}, {3, 4}}), JsonList.class);
		assertSize(2, list);
		assertSize(2, list.getList(0));
	}

	@Test void f11_genericArrayAndObject() throws Exception {
		var o = IonBinaryParser.DEFAULT.read(d(List.of(1, JsonMap.of("a", "b"))), Object.class);
		assertInstanceOf(List.class, o);
		assertSize(2, o);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Scalars.
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_character() throws Exception {
		assertEquals('c', IonBinaryParser.DEFAULT.read(d("c"), Character.class));
	}

	@Test void g02_booleanTarget() throws Exception {
		assertEquals(true, IonBinaryParser.DEFAULT.read(d(true), Boolean.class));
		assertEquals(false, IonBinaryParser.DEFAULT.read(d(false), Boolean.class));
	}

	@Test void g03_byteArrayRaw() throws Exception {
		assertArrayEquals(new byte[] {1, 2, 3}, IonBinaryParser.DEFAULT.read(d(new byte[] {1, 2, 3}), byte[].class));
	}

	@Test void g04_byteArrayFromBase64String() throws Exception {
		var s = IonBinarySerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var p = IonBinaryParser.create().binaryFormat(BinaryFormat.BASE64).build();
		assertArrayEquals(new byte[] {1, 2, 3}, p.read(s.write(new byte[] {1, 2, 3}), byte[].class));
	}

	@Test void g05_byteArrayFromBinaryWhileFormatSet() throws Exception {
		var p = IonBinaryParser.create().binaryFormat(BinaryFormat.BASE64).build();
		assertArrayEquals(new byte[] {1, 2, 3}, p.read(d(new byte[] {1, 2, 3}), byte[].class));
	}

	@Test void g06_stringWhileBinaryFormatSet() throws Exception {
		var p = IonBinaryParser.create().binaryFormat(BinaryFormat.BASE64).build();
		assertEquals("abc", p.read(d("abc"), String.class));
	}

	@Test void g07_narrowNumbers() throws Exception {
		assertEquals((short)5, IonBinaryParser.DEFAULT.read(d(5), Short.class));
		assertEquals(5L, IonBinaryParser.DEFAULT.read(d(5), Long.class));
		assertEquals(5.0f, IonBinaryParser.DEFAULT.read(d(5), Float.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Interface (proxy) beans.
	//------------------------------------------------------------------------------------------------------------------

	public interface I01Bean {
		String getName();
		void setName(String name);
	}

	@Test void h01_proxyBeanFromObject() throws Exception {
		var b = IonBinaryParser.DEFAULT.read(d(JsonMap.of("name", "Bob")), I01Bean.class);
		assertEquals("Bob", b.getName());
	}
}
