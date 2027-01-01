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
package org.apache.juneau.marshall;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.marshall.hjson.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.ini.*;
import org.apache.juneau.marshall.javaprops.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.protobuf.*;
import org.apache.juneau.marshall.prototext.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests that a root class swapped to a bean round-trips through the text and binary formats whose parsers read beans
 * property by property.
 */
class RootSwap_RoundTrip_Test {

	@Marshalled(typeName = "tag")
	public static class Tag {
		public String name;

		public Tag() {
			// Used by the parser.
		}

		public Tag(String name) {
			this.name = name;
		}
	}

	public static class TagDictionary extends BeanDictionaryList {
		private static final long serialVersionUID = 1L;

		public TagDictionary() {
			super(Tag.class);
		}
	}

	public static class Holder {
		private String label;
		private List<Object> items;

		public String getLabel() { return label; }
		public void setLabel(String label) { this.label = label; }

		@MarshalledProp(dictionary = TagDictionary.class)
		public List<Object> getItems() { return items; }
		public void setItems(List<Object> items) { this.items = items; }
	}

	/** A root class whose swapped form carries polymorphic children that need the property's type dictionary. */
	public static class Swapped {
		String label;
		List<Object> items;

		public Swapped(Holder h) {
			label = h.getLabel();
			items = h.getItems();
		}

		public Swapped(String label, Object... items) {
			this.label = label;
			this.items = List.of(items);
		}

		public Holder swap() {
			var h = new Holder();
			h.setLabel(label);
			h.setItems(items);
			return h;
		}
	}

	public static class Plain {
		public String label;
		public int count;
	}

	/** A root class swapped to a flat bean. */
	public static class SimpleSwapped {
		String label;
		int count;

		public SimpleSwapped(Plain p) {
			label = p.label;
			count = p.count;
		}

		public SimpleSwapped(String label, int count) {
			this.label = label;
			this.count = count;
		}

		public Plain swap() {
			var p = new Plain();
			p.label = label;
			p.count = count;
			return p;
		}
	}

	private static void assertSwapped(Swapped s) {
		assertEquals("x", s.label);
		assertEquals(2, s.items.size());
		assertInstanceOf(Tag.class, s.items.get(0));
		assertEquals("a", ((Tag)s.items.get(0)).name);
		assertEquals("b", ((Tag)s.items.get(1)).name);
	}

	private static void roundTrip(WriterSerializer ws, Parser rp) {
		var text = ws.write(new Swapped("x", new Tag("a"), new Tag("b")));
		assertSwapped(rp.read(text, Swapped.class));
	}

	private static void roundTripSimple(Serializer s, Parser p) throws IOException {
		var out = s.write(new SimpleSwapped("y", 7));
		var r = p.read(out, SimpleSwapped.class);
		assertEquals("y", r.label);
		assertEquals(7, r.count);
	}

	@Test void a01_ini() throws IOException {
		roundTrip(IniSerializer.create().addBeanTypes().build(), IniParser.DEFAULT);
		roundTripSimple(IniSerializer.DEFAULT, IniParser.DEFAULT);
	}

	@Test void a02_hjson() throws IOException {
		roundTrip(HjsonSerializer.create().addBeanTypes().useWhitespace().build(), HjsonParser.DEFAULT);
		roundTripSimple(HjsonSerializer.DEFAULT, HjsonParser.DEFAULT);
	}

	@Test void a03_hocon() throws IOException {
		roundTrip(HoconSerializer.create().addBeanTypes().build(), HoconParser.DEFAULT);
		roundTripSimple(HoconSerializer.DEFAULT, HoconParser.DEFAULT);
	}

	@Test void a04_javaProps() throws IOException {
		roundTrip(JavaPropsSerializer.create().addBeanTypes().build(), JavaPropsParser.DEFAULT);
		roundTripSimple(JavaPropsSerializer.DEFAULT, JavaPropsParser.DEFAULT);
	}

	@Test void a08_javaPropsEmptyInnerContainers() {
		var l = List.of(List.of("a"), List.<String>of(), List.of("b"));
		var ls = JavaPropsSerializer.DEFAULT.write(l);
		assertEquals(l, JavaPropsParser.DEFAULT.read(ls, List.class, List.class, String.class));
		var arr = new String[][] {{"a"}, {}, {"b"}};
		var as = JavaPropsSerializer.DEFAULT.write(arr);
		assertArrayEquals(arr, JavaPropsParser.DEFAULT.read(as, String[][].class));
	}

	@Test void a05_protobuf() throws IOException {
		roundTripSimple(ProtobufSerializer.DEFAULT, ProtobufParser.DEFAULT);
	}

	@Test void a06_prototext() throws IOException {
		roundTripSimple(PrototextSerializer.DEFAULT, PrototextParser.DEFAULT);
	}

	@Test void a07_iniMapSwap() {
		// A root swapped to something other than a bean or map is not written in its swapped form.
		var o = new StringSwapped();
		assertThrows(SerializeException.class, () -> IniSerializer.DEFAULT.write(o));
	}

	public static class StringSwapped {
		public StringSwapped() {
			// Used by the serializer.
		}

		@SuppressWarnings("java:S1172") // Unused parameter: the swap machinery requires a String constructor.
		public StringSwapped(String s) {
			// Used by the swap machinery only.
		}

		public String swap() {
			return "s";
		}
	}

	public static class MapSwapped {
		String v;

		public MapSwapped(Map<String,Object> m) {
			v = (String)m.get("v");
		}

		public MapSwapped(String v) {
			this.v = v;
		}

		public Map<String,Object> swap() {
			return Map.of("v", v);
		}
	}

	@Test void a09_iniMapSwapRoundTrip() {
		var out = IniSerializer.DEFAULT.write(new MapSwapped("q"));
		assertEquals("q", IniParser.DEFAULT.read(out, MapSwapped.class).v);
	}

	@Test void a10_nonBeanSwapsKeepExistingHandling() {
		// A root swapped to a string is not treated as a swapped bean: each format keeps its scalar handling.
		assertEquals("_value: \"s\"\n", PrototextSerializer.DEFAULT.write(new StringSwapped()));
		assertEquals("s", HoconSerializer.DEFAULT.write(new StringSwapped()));
		assertEquals("=s\n", JavaPropsSerializer.DEFAULT.write(new StringSwapped()));
		assertNotNull(HoconParser.DEFAULT.read("v", StringSwapped.class));
		assertThrows(ParseException.class, () -> IniParser.DEFAULT.read("a = 1", StringSwapped.class));
		assertThrows(ParseException.class, () -> ProtobufParser.DEFAULT.read(new byte[0], StringSwapped.class));
		assertThrows(ParseException.class, () -> PrototextParser.DEFAULT.read("a: 1", StringSwapped.class));
		assertThrows(SerializeException.class, () -> ProtobufSerializer.DEFAULT.write(new StringSwapped()));
		assertNull(JavaPropsParser.DEFAULT.read("a=1", StringSwapped.class));
		assertEquals("1", String.valueOf(IniParser.DEFAULT.read("a = 1", Map.class).get("a")));
	}
}
