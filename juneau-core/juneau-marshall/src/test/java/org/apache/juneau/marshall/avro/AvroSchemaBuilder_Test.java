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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.marshall.avro.AvroVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Schema derivation tests: static types, merging of observed data, record merging and naming.
 */
class AvroSchemaBuilder_Test extends TestBase {

	private static String schema(Object o) throws Exception {
		return schemaOf(fixed().write(o));
	}

	private static Object rt(Object o) throws Exception {
		return AvroParser.DEFAULT.read(fixed().write(o), Object.class);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Parent properties
	//------------------------------------------------------------------------------------------------------------------

	public static class A01_Child1 {
		@ParentProperty public Object parent;
		public int v = 1;
	}

	public static class A01_Child2 {
		private Object parent;
		public int v = 2;
		@ParentProperty public Object getParent() { return parent; }
		public void setParent(Object p) { parent = p; }
	}

	public static class A01_Child3 {
		private Object parent;
		public int v = 3;
		public Object getParent() { return parent; }
		@ParentProperty public void setParent(Object p) { parent = p; }
	}

	public static class A01_Parent {
		public List<A01_Child1> c1 = new ArrayList<>();
		public List<A01_Child2> c2 = new ArrayList<>();
		public List<A01_Child3> c3 = new ArrayList<>();
	}

	@Test void a01_parentPropertiesSkipped() throws Exception {
		var s = schema(new A01_Parent());
		assertFalse(s.contains("\"parent\""), s);
		assertNotNull(rt(new A01_Parent()));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Static types
	//------------------------------------------------------------------------------------------------------------------

	public static class B01_Value {
		public final String s;
		public B01_Value(String s) { this.s = s; }
	}

	public static class B01_Swap extends ObjectSwap<B01_Value,String> {
		@Override public String swap(MarshallingSession session, B01_Value o) { return "v:" + o.s; }
		@Override public B01_Value unswap(MarshallingSession session, String f, ClassMeta<?> hint) { return new B01_Value(f.substring(2)); }
	}

	public enum B02_Good { A, B }
	@SuppressWarnings({
		"java:S115" // A$B is deliberately not a valid Avro symbol name
	})
	public enum B02_Odd { A$B, C }
	public enum B02_Text {
		X, Y;
		@Override public String toString() { return "t" + name(); }
	}

	public abstract static class B03_Abstract {}
	public interface B03Iface {}

	public static class B04_Bean {
		public Optional<String> opt = Optional.of("o");
		public Map<String,Integer> map = new TreeMap<>(Map.of("a", 1));
		public List<Integer> list = new ArrayList<>(List.of(1, 2));
		public int[] ints = {1, 2};
		public byte[] bytes = {1, 2, 3};
		public Boolean bool = true;
		public char ch = 'c';
		public short sh = 3;
		public long lng = 4L;
		public float flt = 1.5f;
		public double dbl = 2.5;
		public BigInteger bi = BigInteger.TEN;
		public BigDecimal bd = BigDecimal.ONE;
		public Number num = 5;
		public B02_Good good = B02_Good.B;
		public B02_Odd odd = B02_Odd.C;
		public B02_Text text = B02_Text.Y;
		public Object any = "x";
		public B03_Abstract abs;
		public B03Iface iface;
		public Duration dur = Duration.ofSeconds(3);
		public Instant inst = Instant.ofEpochSecond(1);
	}

	@Test void b01_staticTypes() throws Exception {
		var bytes = fixed().write(new B04_Bean());
		var s = schemaOf(bytes);
		assertTrue(s.contains("B02_Good\""), s);
		assertFalse(s.contains("B02_Odd"), s);
		assertFalse(s.contains("B02_Text"), s);
		var p = AvroParser.DEFAULT.read(bytes, B04_Bean.class);
		assertEquals("o", p.opt.get());
		assertEquals(B02_Good.B, p.good);
		assertEquals(B02_Odd.C, p.odd);
		assertEquals(B02_Text.Y, p.text);
		assertEquals(1, p.map.get("a"));
		assertArrayEquals(new int[] {1, 2}, p.ints);
	}

	public static class B05_Swapped {
		public B01_Value swapped = new B01_Value("sw");
		public List<B01_Value> list = List.of(new B01_Value("l"));
		@SuppressWarnings({
			"resource" // A bean property read by the serializer; the in-memory stream holds nothing to release.
		})
		public InputStream in = new ByteArrayInputStream(new byte[] {9});
	}

	@Test void b05_swappedStaticType() throws Exception {
		var bytes = AvroSerializer.create().swaps(B01_Swap.class).syncMarker(SYNC).build().write(new B05_Swapped());
		var s = schemaOf(bytes);
		assertTrue(s.contains("\"swapped\",\"type\":[\"null\",\"string\"]"), s);
		var o = (Map<?,?>)AvroParser.DEFAULT.read(bytes, Object.class);
		assertEquals("v:sw", o.get("swapped"));
	}

	public static class B06_Nulls {
		public Optional<String> opt;
		public B01_Value swapped;
		public Map<String,Integer> map;
		public List<Integer> list;
		public int[] ints;
		public byte[] bytes;
		@SuppressWarnings({
			"resource" // A bean property read by the serializer; the in-memory stream holds nothing to release.
		})
		public InputStream in;
		public Boolean bool;
		public Character ch;
		public Short sh;
		public Byte by;
		public Integer i;
		public Long lng;
		public Float flt;
		public Double dbl;
		public AtomicInteger ai;
		public AtomicLong al;
		public BigInteger bi;
		public BigDecimal bd;
		public Number num;
		public B02_Good good;
		public B02_Odd odd;
		public B02_Text text;
		public Object any;
		public B03_Abstract abs;
		public B03Iface iface;
		public Duration dur;
		public Instant inst;
		public D01_Bean bean;
		public B04_Bean[] beans;
		public Set<String> set;
	}

	@Test void b07_nullsDeriveStaticSchemas() throws Exception {
		for (var df : DurationFormat.values()) {
			for (var bf : BinaryFormat.values()) {
				var ser = AvroSerializer.create().syncMarker(SYNC).swaps(B01_Swap.class).durationFormat(df).binaryFormat(bf).build();
				var bytes = ser.write(new B06_Nulls());
				var s = schemaOf(bytes);
				assertTrue(s.contains("B06_Nulls\""), s);
				var o = (Map<?,?>)AvroParser.DEFAULT.read(bytes, Object.class);
				assertNull(o.get("dur"));
				// A list of beans with no elements and a null bean element derives the item record statically.
				var l = new ArrayList<Object>();
				l.add(new B06_Nulls());
				l.add(null);
				assertEquals(2, ((List<?>)AvroParser.DEFAULT.read(ser.write(l), Object.class)).size());
			}
		}
	}

	public static class B08_Empty {
		public List<Double> doubles = new ArrayList<>();
		public List<Float> floats = new ArrayList<>();
		public List<Duration> durations = new ArrayList<>();
		public Map<String,Duration> durMap = new TreeMap<>();
		public List<byte[]> blobs = new ArrayList<>();
		public List<InputStream> streams = new ArrayList<>();
		public List<Boolean> bools = new ArrayList<>();
		public List<B02_Good> goods = new ArrayList<>();
		public List<B02_Odd> odds = new ArrayList<>();
		public List<B01_Value> swapped = new ArrayList<>();
		public List<Optional<String>> opts = new ArrayList<>();
		public List<List<Long>> nested = new ArrayList<>();
		public List<Map<String,Short>> maps = new ArrayList<>();
		public List<BigInteger> bigs = new ArrayList<>();
		public List<AtomicLong> atomics = new ArrayList<>();
		public List<B03_Abstract> abstracts = new ArrayList<>();
		public List<B03Iface> ifaces = new ArrayList<>();
		public List<Number> numbers = new ArrayList<>();
		public List<Object> objects = new ArrayList<>();
		public List<String> strings = new ArrayList<>();
		public List<Instant> instants = new ArrayList<>();
		public List<D01_Bean> beans = new ArrayList<>();
	}

	@Test void b08_emptyCollectionsDeriveElementSchemas() throws Exception {
		for (var df : DurationFormat.values()) {
			for (var bf : BinaryFormat.values()) {
				var ser = AvroSerializer.create().syncMarker(SYNC).swaps(B01_Swap.class).durationFormat(df).binaryFormat(bf).build();
				var bytes = ser.write(new B08_Empty());
				var s = schemaOf(bytes);
				var expected = df == DurationFormat.NANOS || df == DurationFormat.MILLIS ? "long" : df == DurationFormat.SECONDS ? "double" : "string";
				assertTrue(s.contains("\"name\":\"durations\",\"type\":[\"null\",{\"type\":\"array\",\"items\":[\"null\",\"" + expected + "\"]}]"), s);
				assertTrue(((Map<?,?>)AvroParser.DEFAULT.read(bytes, Object.class)).containsKey("durMap"));
			}
		}
	}

	@Test void b02_durationFormats() throws Exception {
		for (var f : DurationFormat.values()) {
			var ser = fixed(b -> b.durationFormat(f));
			var s = schemaOf(ser.write(new B04_Bean()));
			assertNotNull(s);
			assertNotNull(AvroParser.create().durationFormat(f).build().read(ser.write(new B04_Bean()), Object.class));
		}
	}

	@Test void b03_binaryFormats() throws Exception {
		for (var f : BinaryFormat.values()) {
			var ser = fixed(b -> b.binaryFormat(f));
			var p = AvroParser.create().binaryFormat(f).build();
			assertArrayEquals(new byte[] {1, 2, 3}, p.read(ser.write(new byte[] {1, 2, 3}), byte[].class));
			assertNotNull(p.read(ser.write(new B04_Bean()), Object.class));
		}
	}

	@Test void b04_optionalAndUnknownTypes() throws Exception {
		assertNotNull(rt(Optional.of(1)));
		rt(Optional.empty());
		var l = new ArrayList<Object>();
		l.add(Optional.of("x"));
		l.add(null);
		assertNotNull(rt(l));
		var m = new LinkedHashMap<String,Object>();
		m.put("a", new B04_Bean());
		m.put("b", null);
		assertNotNull(rt(m));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Merging
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_mixedLists() throws Exception {
		var l = new ArrayList<Object>();
		l.add(1);
		l.add("a");
		l.add(List.of(1));
		l.add(List.of("x"));
		l.add(List.of());
		l.add(Map.of("k", 1));
		l.add(Map.of("k", "v"));
		l.add(null);
		l.add(2.5);
		l.add(true);
		var o = (List<?>)rt(l);
		assertEquals(l.size(), o.size());
		assertEquals(1, ((Number)o.get(0)).intValue());
		assertEquals("a", o.get(1));
		assertNull(o.get(7));
	}

	@Test void c02_nestedMerges() throws Exception {
		var l = new ArrayList<Object>();
		l.add(List.of(1, "a"));
		l.add(List.of(2.5));
		l.add(Arrays.asList(null, 3));
		l.add(Map.of("a", List.of(1)));
		l.add(Map.of("a", List.of("x"), "b", 2));
		l.add(new LinkedHashMap<String,Object>() {{ put("z", null); }});
		var o = (List<?>)rt(l);
		assertEquals(6, o.size());
	}

	@Test void c03_mapsOfMixedValues() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", 1);
		m.put("b", "x");
		m.put("c", null);
		m.put("d", List.of(1, 2));
		m.put("e", List.of("s"));
		m.put("f", Map.of("k", 1));
		m.put("g", Map.of("k", "v"));
		var o = (Map<?,?>)rt(m);
		assertEquals(7, o.size());
		assertNull(o.get("c"));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Records
	//------------------------------------------------------------------------------------------------------------------

	public static class D01_Bean {
		public String a;
		public Integer b;
		public D01_Bean(String a, Integer b) { this.a = a; this.b = b; }
		public D01_Bean() {}
	}

	@Test void d01_differingPropertySets() throws Exception {
		var l = new ArrayList<D01_Bean>();
		l.add(new D01_Bean("x", 1));
		l.add(new D01_Bean(null, 2));
		l.add(new D01_Bean("y", null));
		var o = (List<?>)AvroParser.DEFAULT.read(fixed().write(l), List.class, D01_Bean.class);
		assertEquals("x", ((D01_Bean)o.get(0)).a);
		assertNull(((D01_Bean)o.get(1)).a);
		assertNull(((D01_Bean)o.get(2)).b);
	}

	@Test void d02_differingPropertySetsInObjectList() throws Exception {
		var l = new ArrayList<Object>();
		l.add(new D01_Bean(null, 2));
		l.add(new D01_Bean("y", null));
		l.add(new D01_Bean("z", 3));
		assertEquals(3, ((List<?>)rt(l)).size());
		var l2 = new ArrayList<Object>();
		l2.add(new D01_Bean("y", 1));
		l2.add(new D01_Bean(null, null));
		assertEquals(2, ((List<?>)rt(l2)).size());
	}

	public static class D03_Holder {
		public D01_Bean first = new D01_Bean("a", 1);
		public Object second = new D01_Bean(null, 2);
		public List<Object> others = new ArrayList<>(List.of(new D01_Bean("q", null)));
	}

	@Test void d03_staticThenObservedRecord() throws Exception {
		assertNotNull(AvroParser.DEFAULT.read(fixed().write(new D03_Holder()), D03_Holder.class));
		assertNotNull(rt(new D03_Holder()));
	}

	public static class D04_Bad {
		@SuppressWarnings({
			"java:S116" // a$b is deliberately not a valid Avro name
		})
		public int a$b = 1;
	}

	public static class D05_Sub extends D01_Bean {
		public String extra = "e";
	}

	@Test void d04_names() throws Exception {
		var bad = new D04_Bad();
		assertThrows(SerializeException.class, () -> schema(bad));
		var l = new ArrayList<Object>();
		l.add(new D01_Bean("x", 1));
		l.add(new D05_Sub());
		assertEquals(2, ((List<?>)rt(l)).size());
	}

	@Test void d05_enumsInDataAndLists() throws Exception {
		var l = new ArrayList<Object>();
		l.add(B02_Good.A);
		l.add(B02_Odd.C);
		l.add(B02_Text.X);
		l.add(null);
		var o = (List<?>)rt(l);
		assertEquals(4, o.size());
		assertEquals("A", o.get(0));
		assertEquals("t" + "X", o.get(2));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Names
	//------------------------------------------------------------------------------------------------------------------

	public static class E01_Bean {
		public int a = 1;
	}

	@Test void e01_anonymousAndLocalClasses() {
		var priv = fixed(b -> b.beanClassVisibility(Visibility.PRIVATE));
		class Local extends E01_Bean {}
		var local = new Local();
		var ex2 = assertThrows(SerializeException.class, () -> priv.write(local));
		assertTrue(ex2.getMessage().contains("local classes"), ex2.getMessage());
	}

	@Test void e02_nameCollisionAndInvalidNames() throws Exception {
		var l = new ArrayList<Object>();
		l.add(new Coll_In());
		l.add(new Coll.In());
		var lenient = fixed(b -> b.beanClassVisibility(Visibility.DEFAULT));
		var ex = assertThrows(SerializeException.class, () -> lenient.write(l));
		assertTrue(ex.getMessage().contains("map to the same Avro name"), ex.getMessage());
		var cafe = new Caf\u00e9();
		var ex2 = assertThrows(SerializeException.class, () -> lenient.write(cafe));
		assertTrue(ex2.getMessage().contains("cannot be represented as an Avro name"), ex2.getMessage());
		// An enum whose class has no valid Avro name is written as text.
		var o = (List<?>)AvroParser.DEFAULT.read(lenient.write(new ArrayList<Object>(List.of(Caf\u00e9Enum.A))), Object.class);
		assertEquals("A", o.get(0));
		assertNull(AvroParser.DEFAULT.read(lenient.write(new E03_Holder()), E03_Holder.class).e);
	}

	public static class E03_Holder {
		public Caf\u00e9Enum e;
	}

	@Test void e03_repeatedStaticRecordsAndUnreadableProperties() throws Exception {
		var h = new E04_Holder();
		var s = schema(h);
		assertTrue(s.contains("E04_Inner"), s);
		assertFalse(s.contains("\"parent\""), s);
		assertFalse(s.contains("\"w\""), s);
	}

	public static class E04_Inner {
		@ParentProperty public Object parent;
		public int a;
		private int c;
		public int getC() { return c; }
		public void setC(int c) { this.c = c; }
		public int getD() { return 1; }
		public void setW(@SuppressWarnings("unused") int w) { /* write-only */ }
	}

	public static class E05_Value {
		public E05_Value() { /* no-op */ }
		@Override public String toString() { return "e05"; }
	}

	public static class E05_Swap extends ObjectSwap<E05_Value,Object> {
		@Override public Object swap(MarshallingSession session, E05_Value o) { return o.toString(); }
	}

	public static class E05_Primitives {
		public byte by = 1;
		public short sh = 2;
		public int i = 3;
		public long l = 4;
		public float f = 5;
		public double d = 6;
		public boolean b = true;
		public char c = 'c';
		public AtomicInteger ai = new AtomicInteger(1);
	}

	public static class E05_Holder {
		public E05_Primitives prim;
		public E05_Value value;
		public Stream<String> stream;
	}

	@Test void e05_swapToObjectPrimitivesAndStreams() throws Exception {
		var ser = AvroSerializer.create().syncMarker(SYNC).swaps(E05_Swap.class).build();
		var s = schemaOf(ser.write(new E05_Holder()));
		assertTrue(s.contains("\"name\":\"value\",\"type\":[\"null\",\"string\"]"), s);
		assertTrue(s.contains("\"name\":\"by\",\"type\":\"int\""), s);
		assertTrue(s.contains("\"name\":\"stream\",\"type\":[\"null\",{\"type\":\"array\""), s);
	}

	@Test void e06_primitiveFieldsMergeAcrossInstances() throws Exception {
		var l = new ArrayList<Object>();
		l.add(new E05_Primitives());
		l.add(new E05_Primitives());
		assertEquals(2, ((List<?>)rt(l)).size());
	}

	public static class E04_Holder {
		public E04_Inner one;
		public E04_Inner two;
		public List<E04_Inner> list = new ArrayList<>();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Record merging with and without type names
	//------------------------------------------------------------------------------------------------------------------

	@Marshalled(typeName = "mergeBean")
	public static class F01_Bean {
		public String a = "x";
		public int b = 1;
	}

	public static class F01_StaticFirst {
		public F01_Bean aStatic;
		public List<Object> bObjs = new ArrayList<>(List.of(new F01_Bean()));
	}

	public static class F01_ObjectFirst {
		public List<Object> aObjs = new ArrayList<>(List.of(new F01_Bean()));
		public F01_Bean bPlain = new F01_Bean();
	}

	public static class F01_PlainFirst {
		public F01_Bean aPlain = new F01_Bean();
		public List<Object> bObjs = new ArrayList<>(List.of(new F01_Bean()));
	}

	@Test void f01_recordMergeWithTypeNames() throws Exception {
		var ser = AvroSerializer.create().syncMarker(SYNC).addBeanTypes().addRootType().beanDictionary(F01_Bean.class).build();
		for (var o : new Object[] {new F01_StaticFirst(), new F01_ObjectFirst(), new F01_PlainFirst()}) {
			var bytes = ser.write(o);
			var s = schemaOf(bytes);
			assertTrue(s.contains("\"_type\""), s);
			assertNotNull(AvroParser.create().beanDictionary(F01_Bean.class).build().read(bytes, Object.class));
		}
	}

	@Test void f02_unionMerges() throws Exception {
		var l = new ArrayList<Object>();
		l.add(new int[] {1});
		l.add(new long[] {2});
		l.add(List.of(1));
		l.add(new String[] {"s"});
		l.add(List.of(3.5));
		l.add(Map.of("a", 1));
		l.add(Map.of("a", "b"));
		l.add(new TreeMap<>(Map.of("a", 2L)));
		assertEquals(8, ((List<?>)rt(l)).size());
		var l2 = new ArrayList<Object>();
		l2.add(List.of(1));
		l2.add(new int[] {1});
		assertEquals(2, ((List<?>)rt(l2)).size());
	}
}

class Coll_In {
	public int a = 1;
}

class Coll {
	public static class In {
		public int b = 2;
	}
}

class Caf\u00e9 {
	public int a = 1;
}

enum Caf\u00e9Enum { A }
