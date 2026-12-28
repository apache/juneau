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
package org.apache.juneau.marshall.javaprops;

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests the type-directed rule that reads a collapsed value back into an array, collection, map or bean.
 */
class JavaPropsParser_Collapsed_Test extends TestBase {

	private static final JavaPropsParser P = JavaPropsParser.DEFAULT;

	public static class Addr {
		public String city;
		public int zip;
		public Addr() {}
		public Addr(String city, int zip) { this.city = city; this.zip = zip; }
		@Override public boolean equals(Object o) { return o instanceof Addr a && Objects.equals(city, a.city) && zip == a.zip; }
		@Override public int hashCode() { return Objects.hash(city, zip); }
	}

	public static class Shapes {
		public int[] nums;
		public List<Integer> list;
		public Set<String> set;
		public List<List<Integer>> g;
		public Map<String,List<Integer>> m;
		public Addr address;
		public Optional<List<Integer>> opt;
		public List<Addr> history;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Typed reads
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_arrayAndCollections() throws Exception {
		var s = P.read("nums=[1,2]\nlist=[3,4]\nset=['a','b']\ng=[[1,2],[3,4]]\nm={a:[1,2]}\n", Shapes.class);
		assertArrayEquals(new int[]{1, 2}, s.nums);
		assertEquals(List.of(3, 4), s.list);
		assertEquals(Set.of("a", "b"), s.set);
		assertEquals(List.of(List.of(1, 2), List.of(3, 4)), s.g);
		assertEquals(Map.of("a", List.of(1, 2)), s.m);
		assertInstanceOf(Integer.class, s.g.get(0).get(0));
	}

	@Test void a02_beanAndOptional() throws Exception {
		var s = P.read("address={city:'Albany',zip:12207}\nopt=[1,2]\n", Shapes.class);
		assertEquals(new Addr("Albany", 12207), s.address);
		assertEquals(Optional.of(List.of(1, 2)), s.opt);
	}

	@Test void a03_elementsOfExpandedStructures() throws Exception {
		assertArrayEquals(new int[][]{{1, 2}, {3, 4}}, P.read("[0]=[1,2]\n[1]=[3,4]\n", int[][].class));
		assertEquals(List.of(List.of(1, 2), List.of(3, 4)), P.read("[0]=[1,2]\n[1]=[3,4]\n", List.class, List.class, Integer.class));
		assertEquals(new Addr("Albany", 1), P.read("history[0]={city:'Albany',zip:1}\n", Shapes.class).history.get(0));
		assertEquals(Map.of("a", List.of(1)), P.read("m.a=[1]\n", Shapes.class).m);
	}

	@Test void a04_sameAsExpanded() throws Exception {
		var on = JavaPropsSerializer.create().collapseValues().build();
		var s = new Shapes();
		s.nums = new int[]{1, 2};
		s.list = List.of(3);
		s.g = List.of(List.of(1), List.of(2, 3));
		s.m = new LinkedHashMap<>(Map.of("a", List.of(1)));
		s.address = new Addr("Albany", 1);
		s.history = List.of(new Addr("A", 1), new Addr("B", 2));
		var expanded = P.read(JavaPropsSerializer.DEFAULT.write(s), Shapes.class);
		var collapsed = P.read(on.write(s), Shapes.class);
		assertEquals(Json5Serializer_write(expanded), Json5Serializer_write(collapsed));
	}

	private static String Json5Serializer_write(Object o) throws Exception {
		return org.apache.juneau.marshall.json5.Json5Serializer.DEFAULT.write(o);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Targets that keep the text
	//-----------------------------------------------------------------------------------------------------------------

	public static class Texts {
		public String s;
		public Object o;
		public Map<String,Object> m;
		public byte[] bytes;
	}

	@Test void b01_stringTargetStaysText() throws Exception {
		var t = P.read("s=[1,2]\no=[1,2]\nm.k=[1,2]\nbytes=AQID\n", Texts.class);
		assertEquals("[1,2]", t.s);
		assertEquals("[1,2]", t.o);
		assertEquals("[1,2]", t.m.get("k"));
		assertArrayEquals(new byte[]{1, 2, 3}, t.bytes);
	}

	public static class StrCtor {
		public String v;
		public StrCtor() {}
		public StrCtor(String v) { this.v = v; }
	}

	public static class HasStrCtor {
		public StrCtor c;
	}

	@Test void b03_stringCtorBeanKeepsPath() throws Exception {
		assertEquals("plain", P.read("c=plain\n", HasStrCtor.class).c.v);
		assertEquals("x", P.read("c={v:'x'}\n", HasStrCtor.class).c.v);
	}

	public static class Money {
		public String code = "USD";
	}

	public static class MapSwap extends ObjectSwap<Money,Map<String,String>> {
		@Override
		public Map<String,String> swap(MarshallingSession session, Money o) {
			return new LinkedHashMap<>(Map.of("c", o.code));
		}
		@Override
		public Money unswap(MarshallingSession session, Map<String,String> o, ClassMeta<?> hint) {
			var m = new Money();
			m.code = o.get("c");
			return m;
		}
	}

	public static class HasMoney {
		public Money m;
	}

	@Test void b04_swappedTarget() throws Exception {
		var p = JavaPropsParser.create().swaps(MapSwap.class).build();
		assertEquals("EUR", p.read("m={c:'EUR'}\n", HasMoney.class).m.code);
	}

	@Marshalled(typeName="dog")
	public static class Dog extends Animal {}

	@Marshalled(typeName="cat")
	public static class Cat extends Animal {}

	public abstract static class Animal {
		public String name;
	}

	public static class Zoo {
		public Animal pet;
		public List<Animal> pets;
	}

	@Test void b05_typeEntrySelectsSubclass() throws Exception {
		var p = JavaPropsParser.create().beanDictionary(Dog.class, Cat.class).build();
		var z = p.read("pet={_type:'dog',name:'x'}\npets=[{_type:'cat',name:'y'}]\n", Zoo.class);
		assertInstanceOf(Dog.class, z.pet);
		assertInstanceOf(Cat.class, z.pets.get(0));
	}

	public static class Numbers {
		public BigDecimal bd;
		public long l;
		public BigInteger bi;
		public List<BigDecimal> bds;
		public List<Thread.State> states;
	}

	@Test void b06_fidelity() throws Exception {
		var n = P.read("bds=[1.10,2]\nstates=['NEW']\n", Numbers.class);
		assertEquals(new BigDecimal("1.10"), n.bds.get(0));
		assertEquals(Thread.State.NEW, n.states.get(0));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Failures
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_shapeGuard() {
		assertThrows(ParseException.class, () -> P.read("list=abc\n", Shapes.class));
		assertThrows(ParseException.class, () -> P.read("address=abc\n", Shapes.class));
		assertThrows(ParseException.class, () -> P.read("list={a:1}\n", Shapes.class));
		assertThrows(ParseException.class, () -> P.read("address=[1]\n", Shapes.class));
	}

	@Test void c02_malformedJson5() {
		for (var text : List.of("list=[1,2\n", "list=[1,2]x\n", "list=['abc\n")) {
			var e = assertThrows(ParseException.class, () -> P.read(text, Shapes.class), text);
			assertTrue(e.getMessage().contains("Invalid collapsed value"), e.getMessage());
		}
	}

	@Test void c03_depthOverMaxParseDepth() {
		var p = JavaPropsParser.DEFAULT.createSession().maxParseDepth(5).build();
		assertThrows(ParseException.class, () -> p.read("g=[[[[[[[[1]]]]]]]]\n", Shapes.class));
	}

	@Test void c04_lineTooLong() {
		var p = JavaPropsParser.create().maxLineLength(20).build();
		assertThrows(ParseException.class, () -> p.read("list=[1,2,3,4,5,6,7,8,9,10,11,12]\n", Shapes.class));
	}

	@Test void c05_keyPathConflict() {
		var e = assertThrows(ParseException.class, () -> P.read("list=[1]\nlist[0]=1\n", Shapes.class));
		assertTrue(e.getMessage().contains("Key path conflicts"), e.getMessage());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Line handling
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_noDoubleDecoding() throws Exception {
		var s = P.read("set=['[1,2]','{a:1}']\n", Shapes.class);
		assertEquals(Set.of("[1,2]", "{a:1}"), s.set);
	}

	@Test void d02_trimStrings() throws Exception {
		var p = JavaPropsParser.create().trimStrings().build();
		assertEquals(List.of(1, 2), p.read("list =  [1,2]  \n", Shapes.class).list);
	}

	@Test void d03_separatorsAndComments() throws Exception {
		var s = P.read("# one\nlist=[1]\n! two\nnums : [2]\nset ['a']\n", Shapes.class);
		assertEquals(List.of(1), s.list);
		assertArrayEquals(new int[]{2}, s.nums);
		assertEquals(Set.of("a"), s.set);
	}

	@Test void d04_continuationLines() throws Exception {
		assertEquals(List.of(1, 2, 3), P.read("list=[1,\\\n    2,\\\n    3]\n", Shapes.class).list);
	}

	@Test void d05_unicodeEscapesInValue() throws Exception {
		assertEquals(Set.of("caf\u00E9"), P.read("set=['caf\\u00E9']\n", Shapes.class).set);
	}

	@Test void d06_rootCollapsedDocument() throws Exception {
		assertEquals(List.of(1, 2), P.read("=[1,2]\n", List.class, Integer.class));
		assertArrayEquals(new int[]{1, 2}, P.read("=[1,2]\n", int[].class));
		assertEquals("[1,2]", P.read("=[1,2]\n", Object.class));
	}

	@Test void d07_emptyDocumentUnchanged() throws Exception {
		assertEquals(List.of(), P.read("", List.class));
		assertEquals(Map.of(), P.read("", Map.class));
		assertNotNull(P.read("", Shapes.class));
		assertNull(P.read("", String.class));
	}

	public static class OneField {
		public int a;
	}

	public static class HasOne {
		public OneField o;
	}

	@Test void d08_inheritedSettings() throws Exception {
		assertThrows(ParseException.class, () -> P.read("o={a:1,zz:2}\n", HasOne.class));
		var lenient = JavaPropsParser.create().ignoreUnknownBeanProperties().build();
		assertEquals(1, lenient.read("o={a:1,zz:2}\n", HasOne.class).o.a);
	}
}
