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

import java.net.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests that collapsed values keep the empty, null, swap and settings behavior of the expanded form.
 */
class JavaPropsCollapse_Behavior_Test extends TestBase {

	private static final JavaPropsSerializer ON = JavaPropsSerializer.create().collapseValues().build();

	private static JavaPropsSerializer.Builder on() {
		return JavaPropsSerializer.create().collapseValues();
	}

	private static String j5(Object o) throws Exception {
		return Json5Serializer.DEFAULT.write(o);
	}

	public static class Addr {
		public String city = "Albany";
		public String note = null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Empty containers, nulls, swaps, Optional
	//-----------------------------------------------------------------------------------------------------------------

	public static class Empties {
		public List<String> e1 = List.of();
		public Map<String,String> e2 = Map.of();
		public int[] e3 = {};
	}

	@Test void d01_emptyContainersWriteBrackets() throws Exception {
		assertEquals("e1=[]\ne2={}\ne3=[]\n", ON.write(new Empties()));
		assertEquals("", JavaPropsSerializer.DEFAULT.write(new Empties()));
	}

	public static class Nulls {
		public String s = null;
		public String t = "v";
	}

	@Test void d02_nullProperty() throws Exception {
		assertEquals("t=v\n", ON.write(new Nulls()));
		assertEquals("s\nt=v\n", on().keepNullProperties().build().write(new Nulls()));
	}

	public static class NullElements {
		public List<String> l = Arrays.asList("a", null);
	}

	@Test void d03_nullElementInsideCollapsedList() throws Exception {
		assertEquals("l=['a',null]\n", ON.write(new NullElements()));
	}

	public static class Holder1 {
		public Addr addr = new Addr();
	}

	@Test void d04_nullInsideCollapsedBean() throws Exception {
		assertEquals("addr={city:'Albany'}\n", ON.write(new Holder1()));
		assertEquals("addr={city:'Albany',note:null}\n", on().keepNullProperties().build().write(new Holder1()));
	}

	@Test void d05_trimEmptyCollections() throws Exception {
		var expanded = JavaPropsSerializer.create().trimEmptyCollections().trimEmptyMaps().build();
		var collapsed = on().trimEmptyCollections().trimEmptyMaps().build();
		assertEquals("", expanded.write(new Empties()));
		assertEquals("", collapsed.write(new Empties()));
	}

	public static class Money {
		public String code = "USD";
	}

	public static class MoneySwap extends ObjectSwap<Money,String> {
		@Override
		public String swap(MarshallingSession session, Money o) {
			return "M:" + o.code;
		}
	}

	public static class MapSwap extends ObjectSwap<Money,Map<String,String>> {
		@Override
		public Map<String,String> swap(MarshallingSession session, Money o) {
			return new LinkedHashMap<>(Map.of("c", o.code));
		}
	}

	public static class HasMoney {
		public Money m = new Money();
	}

	@Test void d06_swapToString() throws Exception {
		assertEquals("m=M:USD\n", on().swaps(MoneySwap.class).build().write(new HasMoney()));
	}

	@Test void d07_swapToMap() throws Exception {
		var s = on().swaps(MapSwap.class).build();
		var expected = Json5Serializer.create().swaps(MapSwap.class).build().write(new Money());
		assertEquals("m=" + expected + "\n", s.write(new HasMoney()));
		assertEquals("{c:'USD'}", expected);
	}

	public static class HasBytes {
		public byte[] b = {1, 2, 3};
	}

	@Test void d08_byteArrayStaysOneEntry() throws Exception {
		assertEquals(JavaPropsSerializer.DEFAULT.write(new HasBytes()), ON.write(new HasBytes()));
	}

	public static class HasOptional {
		public Optional<List<Integer>> o = Optional.of(List.of(1, 2));
	}

	public static class HasEmptyOptional {
		public Optional<List<Integer>> o = Optional.empty();
		public String t = "v";
	}

	@Test void d09_optional() throws Exception {
		assertEquals("o=[1,2]\n", ON.write(new HasOptional()));
		assertEquals(JavaPropsSerializer.DEFAULT.write(new HasEmptyOptional()), ON.write(new HasEmptyOptional()));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Settings inheritance
	//-----------------------------------------------------------------------------------------------------------------

	public static class Unsorted {
		public Set<String> set = new LinkedHashSet<>(List.of("b", "a"));
		public Map<String,Integer> map = new LinkedHashMap<>(new TreeMap<>(Map.of("z", 1, "a", 2)).descendingMap());
	}

	@Test void e01_sortCollections() throws Exception {
		assertTrue(on().sortCollections().build().write(new Unsorted()).contains("set=['a','b']"));
		assertTrue(ON.write(new Unsorted()).contains("set=['b','a']"));
	}

	@Test void e02_sortMaps() throws Exception {
		var text = on().sortMaps().build().write(new Unsorted());
		assertTrue(text.contains("map={a:2,z:1}"), text);
		assertTrue(ON.write(new Unsorted()).contains("map={z:1,a:2}"));
	}

	public static class Padded {
		public List<String> l = List.of(" a ");
	}

	@Test void e03_trimStrings() throws Exception {
		assertEquals("l=['a']\n", on().trimStrings().build().write(new Padded()));
		assertEquals("l=[' a ']\n", ON.write(new Padded()));
	}

	public static class HasDates {
		public List<Date> dates = List.of(new Date(0));
	}

	@Test void e05_dateFormatAndSwap() throws Exception {
		var s = on().dateFormat(DateFormat.ISO_INSTANT).swaps(MoneySwap.class).build();
		var ref = Json5Serializer.create().dateFormat(DateFormat.ISO_INSTANT).swaps(MoneySwap.class).build();
		assertEquals("dates=" + ref.write(List.of(new Date(0))) + "\n", s.write(new HasDates()));
	}

	public static class HasUris {
		public List<URI> uris = List.of(URI.create("/a/b"));
	}

	@Test void e06_uriResolution() throws Exception {
		var ctx = UriContext.of("http://host:80", "/ctx", "/path", "/info");
		var expanded = JavaPropsSerializer.create().uriResolution(UriResolution.ABSOLUTE).uriContext(ctx).build();
		var collapsed = on().uriResolution(UriResolution.ABSOLUTE).uriContext(ctx).build();
		var e = expanded.write(new HasUris());
		var c = collapsed.write(new HasUris());
		assertEquals("uris[0]=http://host:80/a/b\n", e);
		assertEquals("uris=['http://host:80/a/b']\n", c);
	}

	@Marshalled(typeName="dog")
	public static class Dog extends Animal {}

	@Marshalled(typeName="cat")
	public static class Cat extends Animal {}

	public abstract static class Animal {
		public String name = "n";
	}

	public static class Zoo {
		public Animal pet = new Dog();
		public List<Animal> pets = List.of(new Dog(), new Cat());
		public Dog dog = new Dog();
	}

	@Test void e07_addBeanTypes() throws Exception {
		var expanded = JavaPropsSerializer.create().addBeanTypes().beanDictionary(Dog.class, Cat.class).build().write(new Zoo());
		assertTrue(expanded.contains("pet._type=dog"), expanded);
		assertFalse(expanded.contains("dog._type"), expanded);
		var collapsed = on().addBeanTypes().beanDictionary(Dog.class, Cat.class).build().write(new Zoo());
		assertTrue(collapsed.contains("pet={_type:'dog',name:'n'}"), collapsed);
		assertTrue(collapsed.contains("dog={name:'n'}"), collapsed);
		assertTrue(collapsed.contains("pets=[{_type:'dog',name:'n'},{_type:'cat',name:'n'}]"), collapsed);
	}

	@Test void e08_addRootTypeNotOnEveryChild() throws Exception {
		var collapsed = on().addRootType().beanDictionary(Dog.class, Cat.class).build().write(new Zoo());
		assertTrue(collapsed.contains("dog={name:'n'}"), collapsed);
	}

	public static class Deep {
		public Map<String,Object> m = new LinkedHashMap<>(Map.of("a", new LinkedHashMap<>(Map.of("b", new LinkedHashMap<>(Map.of("c", 1))))));
	}

	@Test void e09_maxDepth() throws Exception {
		var text = on().maxDepth(3).build().write(new Deep());
		assertNotNull(text);
		assertTrue(text.startsWith("m="));
	}

	public static class Node {
		public String name = "n";
		public Node self;
		public Node() { self = this; }
	}

	public static class HasNode {
		public Node node = new Node();
	}

	@Test void e10_cycleThroughAncestor() {
		var detect = on().detectRecursions().build();
		assertThrows(Exception.class, () -> detect.write(new HasNode()));
	}

	@Test void e10b_ignoreRecursions() throws Exception {
		var ignore = on().detectRecursions().ignoreRecursions().build();
		assertEquals("node={name:'n'}\n", ignore.write(new HasNode()));
	}

	@Test void e11_sessionOverrides() throws Exception {
		var s = ON.createSession().sortCollections(true).build();
		assertTrue(s.write(new Unsorted()).contains("set=['a','b']"));
	}
}
