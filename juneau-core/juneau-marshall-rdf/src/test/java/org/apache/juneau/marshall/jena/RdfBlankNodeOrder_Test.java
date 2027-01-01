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
package org.apache.juneau.marshall.jena;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests that blank nodes get repeatable labels, so the emitted statement order is the same on every run, and that
 * unsorted maps are parsed in key order.
 */
class RdfBlankNodeOrder_Test {

	public static class Child {
		public String name;

		public Child() {}

		public Child(String name) {
			this.name = name;
		}
	}

	public static class Parent {
		public Child first;
		public Child second;
		@Rdf(collectionFormat = RdfCollectionFormat.BAG) public List<Child> bag;
		@Rdf(collectionFormat = RdfCollectionFormat.LIST) public List<Child> list;
		@Rdf(collectionFormat = RdfCollectionFormat.LIST) public List<Child> empty;
		public List<Child> seq;
		public Map<String,Child> map;
	}

	private static Parent parent() {
		var p = new Parent();
		p.first = new Child("a");
		p.second = new Child("b");
		p.bag = new ArrayList<>(List.of(new Child("c"), new Child("d")));
		p.list = new ArrayList<>(List.of(new Child("e"), new Child("f")));
		p.empty = new ArrayList<>();
		p.seq = new ArrayList<>(List.of(new Child("g")));
		p.map = new LinkedHashMap<>(Map.of("k", new Child("h")));
		return p;
	}

	private static void assertParsed(Parent x) {
		assertEquals("a", x.first.name);
		assertEquals("b", x.second.name);
		assertEquals(2, x.bag.size());
		assertEquals(List.of("e", "f"), x.list.stream().map(y -> y.name).toList());
		assertEquals(List.of("g"), x.seq.stream().map(y -> y.name).toList());
		assertEquals("h", x.map.get("k").name);
	}

	@Test void a01_labelsAreRepeatable() throws Exception {
		var s = RdfSerializer.create().ntriple().build();
		var out = s.write(parent());
		for (var i = 0; i < 5; i++)
			assertEquals(out, s.write(parent()));
		assertTrue(out.contains("_:Bb0 "), out);
		assertTrue(out.contains("_:Bb1 "), out);
		assertFalse(out.contains("rdf:nodeID=\"0"), out);
	}

	@Test void a02_streamLabelsAreRepeatable() throws Exception {
		var s = RdfStreamSerializer.create().language(Constants.LANG_RDFTHRIFT).build();
		var out = s.write(parent());
		for (var i = 0; i < 5; i++)
			assertArrayEquals(out, s.write(parent()));
	}

	@Test void a03_nestedBeansRoundTrip() throws Exception {
		var s = RdfSerializer.create().ntriple().build();
		var p = RdfParser.create().ntriple().build();
		var out = s.write(parent());
		assertParsed(p.read(out, Parent.class));
	}

	@Test void a04_streamNestedBeansRoundTrip() throws Exception {
		var s = RdfStreamSerializer.create().language(Constants.LANG_RDFTHRIFT).build();
		var p = RdfStreamParser.create().language(Constants.LANG_RDFTHRIFT).build();
		var out = s.write(parent());
		assertParsed(p.read(out, Parent.class));
	}

	@Test void a05_unsortedMapParsedInKeyOrder() throws Exception {
		var in = new HashMap<String,Integer>();
		for (var k : "q w e r t y u i o p".split(" "))
			in.put(k, k.charAt(0) + 0);
		var s = RdfSerializer.create().ntriple().build();
		var p = RdfParser.create().ntriple().build();
		var out = s.write(in);
		Map<String,Integer> m = p.read(out, LinkedHashMap.class, String.class, Integer.class);
		assertEquals(List.of("e", "i", "o", "p", "q", "r", "t", "u", "w", "y"), new ArrayList<>(m.keySet()));
		var ss = RdfStreamSerializer.create().language(Constants.LANG_RDFTHRIFT).build();
		var sp = RdfStreamParser.create().language(Constants.LANG_RDFTHRIFT).build();
		Map<String,Integer> m2 = sp.read(ss.write(in), LinkedHashMap.class, String.class, Integer.class);
		assertEquals(List.of("e", "i", "o", "p", "q", "r", "t", "u", "w", "y"), new ArrayList<>(m2.keySet()));
	}

	@Test void a06_sortedMapTargetKeepsItsOwnOrder() throws Exception {
		var s = RdfSerializer.create().ntriple().build();
		var p = RdfParser.create().ntriple().build();
		Map<String,Integer> m = p.read(s.write(new TreeMap<>(Map.of("b", 2, "a", 1))), TreeMap.class, String.class, Integer.class);
		assertEquals(List.of("a", "b"), new ArrayList<>(m.keySet()));
		var ss = RdfStreamSerializer.create().language(Constants.LANG_RDFTHRIFT).build();
		var sp = RdfStreamParser.create().language(Constants.LANG_RDFTHRIFT).build();
		Map<String,Integer> m2 = sp.read(ss.write(new TreeMap<>(Map.of("b", 2, "a", 1))), TreeMap.class, String.class, Integer.class);
		assertEquals(List.of("a", "b"), new ArrayList<>(m2.keySet()));
	}
}
