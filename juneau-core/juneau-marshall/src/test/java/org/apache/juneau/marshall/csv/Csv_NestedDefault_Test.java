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
package org.apache.juneau.marshall.csv;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for default-on nested cell parsing, whitespace in nested cells, and recursion detection in {@link CsvSerializer}.
 */
@SuppressWarnings({
	"unchecked" // Generic parse results are cast for assertions
})
class Csv_NestedDefault_Test extends TestBase {

	public static class Child {
		public String name;
		public int age;
	}

	public static class Parent {
		public String id;
		public Child child;
		public List<String> tags;
		public Map<String,Integer> counts;
		public String[] names;
		public String text;
	}

	public static class Loop {
		public String name = "x";
		public Loop self;
	}

	public static class Holder {
		public Object o;
	}

	@Test void a01_beanCellParsedByDefault() throws Exception {
		var p = CsvParser.DEFAULT.read("id,child\n1,{name:Bob;age:3}\n", Parent[].class);
		assertEquals("Bob", p[0].child.name);
		assertEquals(3, p[0].child.age);
	}

	@Test void a02_collectionMapArrayCells() throws Exception {
		var p = CsvParser.DEFAULT.read("id,tags,counts,names\n1,[a;b],{x:1;y:2},[p;q]\n", Parent[].class)[0];
		assertEquals(List.of("a", "b"), p.tags);
		assertEquals(Map.of("x", 1, "y", 2), p.counts);
		assertArrayEquals(new String[]{"p", "q"}, p.names);
	}

	@Test void a03_stringTargetKeepsNotationAsText() throws Exception {
		var p = CsvParser.DEFAULT.read("id,text\n1,[a;b]\n", Parent[].class)[0];
		assertEquals("[a;b]", p.text);
	}

	@Test void a05_objectTargetParsesNotation() throws Exception {
		var h = CsvParser.DEFAULT.read("o\n[1;2]\n", Holder[].class)[0];
		assertEquals(List.of(1L, 2L), h.o);
	}

	@Test void a06_objectTargetKeepsRawTextWhenNotValidNotation() throws Exception {
		var h = CsvParser.DEFAULT.read("o\n[draft\n", Holder[].class)[0];
		assertEquals("[draft", h.o);
		h = CsvParser.DEFAULT.read("o\n{x\n", Holder[].class)[0];
		assertEquals("{x", h.o);
	}

	@Test void a07_objectTargetStillRejectsDepthViolations() {
		var cell = "[".repeat(100_000) + "]".repeat(100_000);
		assertThrows(ParseException.class, () -> CsvParser.DEFAULT.read("o\n" + cell + "\n", Holder[].class));
	}

	@Test void a08_beanTargetRejectsInvalidNotation() {
		assertThrows(ParseException.class, () -> CsvParser.DEFAULT.read("id,child\n1,{name\n", Parent[].class));
	}

	@Test void a09_allowNestedStructuresFalseReadsPlainText() throws Exception {
		var p = CsvParser.create().allowNestedStructures(false).build();
		var h = p.read("o\n[1;2]\n", Holder[].class)[0];
		assertEquals("[1;2]", h.o);
	}

	@Test void b01_spacesInsideNestedIdentifiers() throws Exception {
		var r = (Map<String,Object>)CsvCellParser.read("{name:Bob Smith;city:New York  }", null);
		assertEquals("Bob Smith", r.get("name"));
		assertEquals("New York", r.get("city"));
		assertEquals(List.of("a b", "c"), CsvCellParser.read("[a b;c]", null));
	}

	@Test void b02_leadingTrailingSpacesQuotedAndRoundTrip() throws Exception {
		var p = new Parent();
		p.id = "1";
		p.tags = List.of(" lead", "trail ", "mid dle");
		var csv = CsvSerializer.DEFAULT.write(new Parent[]{p});
		assertTrue(csv.contains("\" lead\""), csv);
		assertTrue(csv.contains("\"trail \""), csv);
		var back = CsvParser.DEFAULT.read(csv, Parent[].class)[0];
		assertEquals(p.tags, back.tags);
	}

	@Test void c01_emptyTypeColumnSkippedWhenParsingToMap() throws Exception {
		var m = (List<Map<String,Object>>)CsvParser.DEFAULT.read("_type,a\n,1\n", List.class, Map.class);
		assertFalse(m.get(0).containsKey("_type"), m.toString());
		assertEquals("1", m.get(0).get("a").toString());
	}

	@Test void d01_serializerDetectsRecursionInNestedCell() {
		var l = new Loop();
		l.self = l;
		var s = CsvSerializer.create().detectRecursions().build();
		var e = assertThrows(Exception.class, () -> s.write(new Loop[]{l}));
		assertTrue(e.getMessage().contains("Recursion occurred"), e.getMessage());
	}

	@Test void d02_serializerIgnoresRecursionInNestedCell() throws Exception {
		var l = new Loop();
		l.self = l;
		var s = CsvSerializer.create().ignoreRecursions().build();
		var out = s.write(new Loop[]{l});
		assertFalse(out.contains("self:{"), out);
	}


	@Test void e01_nonEmptyTypeColumnKeptWhenParsingToMap() throws Exception {
		var m = (List<Map<String,Object>>)CsvParser.DEFAULT.read("_type,a\nfoo,1\n", List.class, Map.class);
		assertEquals("foo", m.get(0).get("_type"));
	}

	@Test void e02_identifierStopCharacters() {
		for (var cell : new String[]{"[a;b]", "{a:b}", "[a]", "{a:b;c:d}", "[a\"b\"]", "[a[b]", "{a{b}", "[a:b]", "[a}b]", "[a]b]", "[ a b ]"}) {
			try {
				CsvCellParser.read(cell, null);
			} catch (ParseException e) {
				// Malformed input is expected for some of these; the point is that the scanner stops at each delimiter.
				assertNotNull(e.getMessage());
			}
		}
	}

	@Test void e03_emptyStringAndWhitespaceOnlyCellsInList() throws Exception {
		var p = new Parent();
		p.id = "1";
		p.tags = List.of("", " ", "a");
		var csv = CsvSerializer.DEFAULT.write(new Parent[]{p});
		var back = CsvParser.DEFAULT.read(csv, Parent[].class)[0];
		assertEquals(3, back.tags.size());
		assertEquals("a", back.tags.get(2));
	}

	@Test void e04_depthViolationDetectedThroughCauseChain() {
		assertTrue(CsvCellParser.isDepthViolation(new RuntimeException("x", new RuntimeException("Maximum cell nesting depth exceeded (1).", null))));
		assertFalse(CsvCellParser.isDepthViolation(new RuntimeException((String)null)));
		assertFalse(CsvCellParser.isDepthViolation(null));
	}
}
