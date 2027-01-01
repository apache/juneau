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
package org.apache.juneau.marshall.prototext;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.apache.juneau.bct.BctAssertions.assertSize;

import java.math.*;
import java.util.*;

import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for PrototextSerializer and PrototextParser.
 */
class PrototextRoundTrip_Test {

	@Test
	void a01_simpleBeanRoundTrip() {
		var a = JsonMap.of("s", "hello", "n", 42, "b", true, "x", 3.14);
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("hello", b.get("s"));
		assertEquals(42L, b.get("n"));
		assertEquals(true, b.get("b"));
		assertEquals(3.14, ((Number) b.get("x")).doubleValue(), 1e-6);
	}

	@Test
	void a02_nestedBeanRoundTrip() {
		var inner = new LinkedHashMap<String,Object>();
		inner.put("city", "Boston");
		inner.put("state", "MA");
		var a = new LinkedHashMap<String,Object>();
		a.put("name", "Alice");
		a.put("address", inner);

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("Alice", b.get("name"));
		var addr = b.getMap("address");
		assertNotNull(addr);
		assertEquals("Boston", addr.get("city"));
		assertEquals("MA", addr.get("state"));
	}

	@Test
	void a03_collectionOfBeansRoundTrip() {
		var a1 = new LinkedHashMap<String,Object>();
		a1.put("host", "alpha");
		a1.put("port", 8080);
		var a2 = new LinkedHashMap<String,Object>();
		a2.put("host", "beta");
		a2.put("port", 8081);
		var a = JsonMap.of("servers", List.of(a1, a2));

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		var list = b.getList("servers");
		assertNotNull(list);
		assertSize(2, list);
		assertEquals("alpha", ((Map<?,?>) list.get(0)).get("host"));
		assertEquals("beta", ((Map<?,?>) list.get(1)).get("host"));
	}

	@Test
	void a04_collectionOfStringsRoundTrip() {
		var a = JsonMap.of("tags", List.of("a", "b", "c"));
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals(List.of("a", "b", "c"), b.getList("tags"));
	}

	@Test
	void a05_mapRoundTrip() {
		var a = new LinkedHashMap<String,Object>();
		a.put("env", new LinkedHashMap<>(Map.of("PATH", "/usr/bin", "HOME", "/home")));

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		var env = b.getMap("env");
		assertNotNull(env);
		assertEquals("/usr/bin", env.get("PATH"));
		assertEquals("/home", env.get("HOME"));
	}

	@Test
	void a06_enumRoundTrip() {
		var a = JsonMap.of("level", "INFO");
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("INFO", b.get("level"));
	}

	@Test
	void a07_stringEscapingRoundTrip() {
		var a = JsonMap.of("s", "a\nb\tc");
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("a\nb\tc", b.get("s"));
	}

	@Test
	void a08_booleanRoundTrip() {
		var a = JsonMap.of("t", true, "f", false);
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals(true, b.get("t"));
		assertEquals(false, b.get("f"));
	}

	@Test
	void a09_numericEdgeCases() {
		var a = JsonMap.of("i", Integer.MAX_VALUE, "l", Long.MAX_VALUE, "d", 3.14159265358979);
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals((long) Integer.MAX_VALUE, b.get("i"));
		assertEquals(Long.MAX_VALUE, b.get("l"));
		assertEquals(3.14159265358979, ((Number) b.get("d")).doubleValue(), 1e-10);
	}

	@Test
	void a10_complexBeanRoundTrip() {
		var inner = JsonMap.of("x", 1);
		var a = new JsonMap();
		a.put("name", "test");
		a.put("count", 42);
		a.put("tags", List.of("a", "b"));
		a.put("nested", inner);

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("test", b.get("name"));
		assertEquals(42L, b.get("count"));
		assertEquals(List.of("a", "b"), b.getList("tags"));
		assertEquals(1L, b.getMap("nested").get("x"));
	}

	@Test
	void a11_objectSwapRoundTrip() {
		var ser = PrototextSerializer.create().binaryFormat(BinaryFormat.BASE64).build();
		var a = JsonMap.of("data", new byte[] { 0x0a, 0x05, (byte) 0xff });
		var proto = ser.write(a);
		assertTrue(proto.contains("data"));
		assertFalse(proto.contains("\\x"), "Base64 swap should produce base64, not hex escape");
	}

	@Test
	void a12_emptyCollectionsRoundTrip() {
		var a = JsonMap.of("tags", List.of());
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		var list = b.getList("tags");
		assertNotNull(list);
		assertTrue(list.isEmpty());
	}

	@Test
	void a13_nullableReferenceRoundTrip() {
		Map<String,Object> a = map("s", "x", "n", 1, "nullStr", null, "nullInt", null);

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("x", b.get("s"));
		assertEquals(1L, b.get("n"));
		assertNull(b.get("nullStr"));
		assertNull(b.get("nullInt"));
	}

	@Test
	void a14_topLevelScalarLimitation() {
		var a = "bare";
		var proto = toPrototext(a);
		var b = fromPrototext(proto, String.class);
		assertEquals("bare", b);
	}

	@Test
	void a15_untypedJsonMapRoundTrip() {
		var inner = JsonMap.of("k", "v");
		var a = new JsonMap();
		a.put("s", "hello");
		a.put("n", 42);
		a.put("b", true);
		a.put("nest", inner);
		a.put("list", List.of(1, 2, 3));

		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("hello", b.get("s"));
		assertEquals(42L, b.get("n"));
		assertEquals(true, b.get("b"));
		assertEquals("v", b.getMap("nest").get("k"));
		assertSize(3, b.getList("list"));
	}

	@Test
	void a16_dateTimeRoundTrip() {
		var a = JsonMap.of(
			"instant", "2012-12-21T12:34:56Z",
			"localDate", "2012-12-21",
			"timeout", "PT1H30M"
		);
		var proto = toPrototext(a);
		var b = fromPrototext(proto, JsonMap.class);
		assertEquals("2012-12-21T12:34:56Z", b.get("instant"));
		assertEquals("2012-12-21", b.get("localDate"));
		assertEquals("PT1H30M", b.get("timeout"));
	}

	public static class BigNumbers {
		public BigDecimal d;
		public BigInteger i;
		public BigInteger neg;
		public BigDecimal negD;
	}

	@Test
	void a20_bigNumbersRoundTripExactly() {
		var in = new BigNumbers();
		in.d = new BigDecimal("12345678901234567890.123");
		in.i = new BigInteger("123456789012345678901234567890");
		in.neg = new BigInteger("-123456789012345678901234567890");
		in.negD = new BigDecimal("-0.1234567890123456789012345");
		var proto = toPrototext(in);
		assertTrue(proto.contains("12345678901234567890.123"), proto);
		assertTrue(proto.contains("123456789012345678901234567890"), proto);
		var out = fromPrototext(proto, BigNumbers.class);
		assertEquals(in.d, out.d);
		assertEquals(in.i, out.i);
		assertEquals(in.neg, out.neg);
		assertEquals(in.negD, out.negD);
	}

	@Test
	void a21_smallBigNumbersStillParse() {
		var in = new BigNumbers();
		in.d = new BigDecimal("1.5");
		in.i = BigInteger.valueOf(42);
		var out = fromPrototext(toPrototext(in), BigNumbers.class);
		assertEquals(0, in.d.compareTo(out.d));
		assertEquals(in.i, out.i);
	}

	// Helpers keep the marshaller reference fully-qualified (the simple name Prototext is shadowed by the @Prototext annotation in this package).

	private static String toPrototext(Object o) {
		return org.apache.juneau.marshall.marshaller.Prototext.of(o);
	}

	public static class ToStringSwap extends StringSwap<Surrogate> {
		@Override
		public String swap(MarshallingSession session, Surrogate o) { return "S:" + o.name; }
		@Override
		public Surrogate unswap(MarshallingSession session, String f, ClassMeta<?> hint, String attrName) { return new Surrogate(f.substring(2)); }
	}

	@Swap(ToStringSwap.class)
	public static class Surrogate {
		public String name;
		public Surrogate() { /* bean */ }
		public Surrogate(String name) { this.name = name; }
	}

	public static class Holder {
		public Surrogate one;
		public List<Surrogate> many;
		public Holder() { /* bean */ }
	}

	@Test
	void a30_beanToStringSwapPropertyAndElementRoundTrip() {
		var a = new Holder();
		a.one = new Surrogate("x");
		a.many = List.of(new Surrogate("y"), new Surrogate("z"));
		var b = fromPrototext(toPrototext(a), Holder.class);
		assertEquals("x", b.one.name);
		assertEquals(2, b.many.size());
		assertEquals("y", b.many.get(0).name);
		assertEquals("z", b.many.get(1).name);
	}

	public static class Item {
		public String name;
		public Item() { /* bean */ }
		public Item(String name) { this.name = name; }
	}

	public static class ItemLists {
		public List<Item> items;
		public Item[] array;
		public List<List<Item>> grid;
	}

	@Test
	void a31_emptyNestedArrayRowRoundTrips() {
		var in = new Item[][]{{new Item("a")}, {}, {new Item("b")}};
		var proto = toPrototext(in);
		assertTrue(proto.contains("_value {_value: []\n}"), proto);
		var out = org.apache.juneau.marshall.marshaller.Prototext.to(proto, Item[][].class);
		assertEquals(3, out.length);
		assertEquals(0, out[1].length);
		assertEquals("b", out[2][0].name);
	}

	@Test
	void a32_emptyNestedListOfBeansRoundTrips() {
		var in = new ItemLists();
		in.grid = List.of(List.of(new Item("a")), List.of());
		var out = fromPrototext(toPrototext(in), ItemLists.class);
		assertEquals(2, out.grid.size());
		assertEquals(0, out.grid.get(1).size());
	}

	@Test
	void a33_emptyBeanCollectionPropertiesAreWrittenAsEmptyLists() {
		var in = new ItemLists();
		in.items = new ArrayList<>();
		in.array = new Item[0];
		var proto = toPrototext(in);
		assertTrue(proto.contains("items: []"), proto);
		assertTrue(proto.contains("array: []"), proto);
		var out = fromPrototext(proto, ItemLists.class);
		assertNotNull(out.items);
		assertEquals(0, out.items.size());
		assertEquals(0, out.array.length);
	}

	@Test
	void a34_emptyStreamOfBeansIsWrittenAsEmptyList() {
		var proto = toPrototext(java.util.stream.Stream.<Item>empty());
		assertTrue(proto.contains("_value: []"), proto);
	}

	public static class ItemIterable implements Iterable<Item> {
		private final List<Item> items;
		public ItemIterable(Item...items) { this.items = List.of(items); }
		@Override public Iterator<Item> iterator() { return items.iterator(); }
	}

	@Test
	void a35_iterableOfBeansIsWrittenAsRepeatedMessages() {
		var proto = toPrototext(new ItemIterable(new Item("a"), new Item("b")));
		assertTrue(proto.contains("name: \"a\"") && proto.contains("name: \"b\""), proto);
		assertTrue(toPrototext(new ItemIterable()).contains("_value: []"));
	}

	private static <T> T fromPrototext(String input, Class<T> type) {
		return org.apache.juneau.marshall.marshaller.Prototext.to(input, type);
	}
}
