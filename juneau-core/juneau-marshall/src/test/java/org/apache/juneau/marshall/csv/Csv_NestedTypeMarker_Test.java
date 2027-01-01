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
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the type marker written into nested cell notation, and the escaping of text that looks like notation.
 */
@SuppressWarnings({
	"unchecked" // Generic maps and lists read from untyped cells
})
class Csv_NestedTypeMarker_Test extends TestBase {

	@Marshalled(dictionary = {Circle.class, Square.class})
	public interface Shape {}

	@Marshalled(typeName = "circle")
	public static class Circle implements Shape {
		public int r;
		public String label;

		public Circle() {}

		public Circle(int r) {
			this.r = r;
		}
	}

	@Marshalled(typeName = "square")
	public static class Square implements Shape {
		public int side;
	}

	@Marshalled(dictionary = {Dog.class})
	public abstract static class Animal {
		public String name;
	}

	@Marshalled(typeName = "dog")
	public static class Dog extends Animal {}

	@Marshalled(typeName = "pet", dictionary = {Pet.class})
	public static class Pet {
		public String name;
	}

	public static class Holder {
		public Object item;
		public Shape shape;
		public Circle circle;
		public List<Object> items;
		public Map<String,Object> map;
		public Shape[][] grid;
		public Optional<Object> maybe;
	}

	private static final CsvSerializer SER = CsvSerializer.create().addBeanTypes().beanDictionary(Circle.class, Square.class).build();
	private static final CsvSerializer SER_PLAIN = CsvSerializer.create().beanDictionary(Circle.class, Square.class).build();
	private static final CsvParser PARSER = CsvParser.create().beanDictionary(Circle.class, Square.class).build();

	private static Holder roundTrip(Holder h) throws Exception {
		return PARSER.read(SER.writeToString(h), Holder.class);
	}

	//====================================================================================================
	// a - Marker written and read
	//====================================================================================================

	@Test void a01_beanInObjectProperty() throws Exception {
		var h = new Holder();
		h.item = new Circle(5);
		assertEquals("circle,grid,item,items,map,maybe,shape,_type\n<NULL>,<NULL>,{_type:circle;label:<NULL>;r:5},<NULL>,<NULL>,<NULL>,<NULL>,\n", SER.writeToString(h));
		assertInstanceOf(Circle.class, roundTrip(h).item);
		assertEquals(5, ((Circle)roundTrip(h).item).r);
	}

	@Test void a02_noMarkerWithoutAddBeanTypes() throws Exception {
		var h = new Holder();
		h.item = new Circle(5);
		var csv = SER_PLAIN.writeToString(h);
		assertFalse(csv.contains("_type"), csv);
		var item = (Map<String,Object>)PARSER.read(csv, Holder.class).item;
		assertEquals(5L, item.get("r"));
	}

	@Test void a03_listOfObjectBeans() throws Exception {
		var h = new Holder();
		h.items = new ArrayList<>(List.of(new Circle(1), new Square()));
		var items = roundTrip(h).items;
		assertInstanceOf(Circle.class, items.get(0));
		assertInstanceOf(Square.class, items.get(1));
	}

	@Test void a04_mapOfObjectBeans() throws Exception {
		var h = new Holder();
		h.map = new LinkedHashMap<>();
		h.map.put("a", new Circle(3));
		h.map.put("b", "text");
		var map = roundTrip(h).map;
		assertInstanceOf(Circle.class, map.get("a"));
		assertEquals("text", map.get("b"));
	}

	@Test void a05_interfaceArrays() throws Exception {
		var h = new Holder();
		h.grid = new Shape[][] {{new Circle(1), new Square()}, {new Circle(2)}};
		var grid = roundTrip(h).grid;
		assertInstanceOf(Circle.class, grid[0][0]);
		assertInstanceOf(Square.class, grid[0][1]);
		assertEquals(2, ((Circle)grid[1][0]).r);
	}

	@Test void a06_twoLevelNesting() throws Exception {
		var inner = new Holder();
		inner.item = new Circle(7);
		var outer = new Holder();
		outer.item = inner;
		// Holder is not in the dictionary, so it stays a map, but the circle inside it is restored.
		var parser = CsvParser.create().beanDictionary(Circle.class, Square.class).build();
		var item = (Map<String,Object>)parser.read(SER.writeToString(outer), Holder.class).item;
		assertInstanceOf(Circle.class, item.get("item"));
	}

	@Test void a07_interfaceTypedProperty() throws Exception {
		var h = new Holder();
		h.shape = new Circle(4);
		assertEquals(4, ((Circle)roundTrip(h).shape).r);
	}

	@Test void a08_noMarkerWhenTypesMatch() throws Exception {
		var h = new Holder();
		h.circle = new Circle(9);
		var csv = SER.writeToString(h);
		assertFalse(csv.contains("{_type"), csv);
		assertEquals(9, roundTrip(h).circle.r);
	}

	@Test void a09_customTypePropertyName() throws Exception {
		var ser = CsvSerializer.create().addBeanTypes().typePropertyName("t").beanDictionary(Circle.class).build();
		var parser = CsvParser.create().typePropertyName("t").beanDictionary(Circle.class).build();
		var h = new Holder();
		h.item = new Circle(2);
		var csv = ser.writeToString(h);
		assertTrue(csv.contains("{t:circle;"), csv);
		assertInstanceOf(Circle.class, parser.read(csv, Holder.class).item);
	}

	@Test void a10_optionalOfBean() throws Exception {
		var h = new Holder();
		h.maybe = Optional.of(new Circle(6));
		var csv = SER.writeToString(h);
		assertTrue(csv.contains("{_type:circle;"), csv);
		assertTrue(csv.contains("<NULL>"), csv);
		h.maybe = Optional.empty();
		assertFalse(SER.writeToString(h).contains("{"), SER.writeToString(h));
	}

	@Test void a11_mapRowsOfBeans() throws Exception {
		var row = new LinkedHashMap<String,Object>();
		row.put("a", new Circle(1));
		row.put("b", 2);
		var csv = SER.writeToString(List.of(row));
		assertTrue(csv.contains("{_type:circle;"), csv);
		var rows = (List<Map<String,Object>>)PARSER.read(csv, List.class, Map.class);
		assertInstanceOf(Circle.class, rows.get(0).get("a"));
	}

	@Test void a12_rootListOfObjects() throws Exception {
		var csv = SER.writeToString(List.of("[a]", "b"));
		assertEquals("value,_type\n\"\"\"[a]\"\"\",\nb,\n", csv);
		var rows = (List<Map<String,Object>>)PARSER.read(csv, List.class, Object.class);
		assertEquals("[a]", rows.get(0).get("value"));
	}

	@Test void a13_quotingWithCommaAndQuote() throws Exception {
		var c = new Circle(1);
		c.label = "a,\"b\"";
		var h = new Holder();
		h.item = c;
		assertEquals("a,\"b\"", ((Circle)roundTrip(h).item).label);
	}

	//====================================================================================================
	// b - Unresolvable markers are left alone
	//====================================================================================================

	@Test void b01_unknownTypeNameStaysMap() throws Exception {
		var item = (Map<String,Object>)PARSER.read("item\n{_type:nope;r:5}\n", Holder.class).item;
		assertEquals("nope", item.get("_type"));
		assertEquals(5L, item.get("r"));
	}

	@Test void b02_nonStringTypeValueIsKept() throws Exception {
		var item = (Map<String,Object>)PARSER.read("item\n{_type:5;r:5}\n", Holder.class).item;
		assertEquals(5L, item.get("_type"));
	}

	@Test void b03_typeNotAssignableToDeclaredTypeIsKept() throws Exception {
		var h = PARSER.read("shape\n{_type:circle;r:5}\n", Holder.class);
		assertInstanceOf(Circle.class, h.shape);
		assertThrows(ParseException.class, () -> PARSER.read("circle\n{_type:square;side:5}\n", Holder.class));
	}

	@Test void b04_emptyTypeColumnOnInterfaceRow() {
		assertThrows(ParseException.class, () -> PARSER.read("r,_type\n5,\n", Shape.class));
	}

	@Test void b05_emptyTypeColumnOnConcreteRow() throws Exception {
		assertEquals(5, PARSER.read("r,_type\n5,\n", Circle.class).r);
	}

	@Test void b06_emptyTypeColumnOnObjectRows() throws Exception {
		var rows = (List<Map<String,Object>>)PARSER.read("value,_type\nc,\na,\n", Object.class);
		assertEquals(Set.of("value"), rows.get(0).keySet());
		var one = (Map<String,Object>)PARSER.read("value,_type\nc,\n", Object.class);
		assertEquals(Set.of("value"), one.keySet());
	}

	//====================================================================================================
	// c - Text that looks like notation
	//====================================================================================================

	private static Object roundTripItem(Object item) throws Exception {
		var h = new Holder();
		h.item = item;
		return roundTrip(h).item;
	}

	@Test void c01_bracketTextStaysString() throws Exception {
		assertEquals("[a;b]", roundTripItem("[a;b]"));
	}

	@Test void c02_braceTextStaysString() throws Exception {
		assertEquals("{x}", roundTripItem("{x}"));
	}

	@Test void c03_quotedTextStaysString() throws Exception {
		assertEquals("\"q\"", roundTripItem("\"q\""));
	}

	@Test void c04_plainTextUnchanged() throws Exception {
		assertEquals("plain", roundTripItem("plain"));
		assertEquals("", CsvCellSerializer.escapeAmbiguous(""));
	}

	@Test void c05_listStillRoundTripsAsList() throws Exception {
		assertEquals(List.of("a", "b"), roundTripItem(List.of("a", "b")));
	}

	@Test void c06_escapeWrittenWithoutAddBeanTypes() throws Exception {
		var h = new Holder();
		h.item = "[a;b]";
		assertEquals("[a;b]", PARSER.read(SER_PLAIN.writeToString(h), Holder.class).item);
	}

	@Test void c07_incompleteQuotedTextIsKept() throws Exception {
		assertEquals("\"abc", PARSER.read("item\n\"\"\"abc\"\n", Holder.class).item);
		assertEquals("\"a\"b", PARSER.read("item\n\"\"\"a\"\"b\"\n", Holder.class).item);
	}

	@Test void c08_escapedBackslashAndQuote() throws Exception {
		assertEquals("a\"b\\c", PARSER.read("item\n\"\"\"a\\\"\"b\\\\c\"\"\"\n", Holder.class).item);
	}

	@Test void c09_stringTypedPropertyIsNotQuoted() throws Exception {
		var csv = CsvSerializer.create().build().writeToString(List.of(new Circle(1)));
		assertEquals("label,r\n<NULL>,1\n", csv);
		var c = new Circle(1);
		c.label = "[x]";
		assertEquals("label,r\n[x],1\n", CsvSerializer.create().build().writeToString(List.of(c)));
		assertEquals("[x]", ((List<Circle>)PARSER.read("label,r\n[x],1\n", List.class, Circle.class)).get(0).label);
	}

	@Test void c10_depthLimitStillEnforced() {
		var deep = "[".repeat(2000) + "]".repeat(2000);
		assertThrows(ParseException.class, () -> PARSER.read("item\n" + deep + "\n", Holder.class));
	}

	@Test void d01_optionalsInNestedMap() throws Exception {
		var m = new LinkedHashMap<Object,Object>();
		m.put(null, "x");
		m.put("o", Optional.of(new Circle(1)));
		m.put("e", Optional.empty());
		var h = new Holder();
		h.item = m;
		var csv = SER.writeToString(h);
		assertTrue(csv.contains("o:{_type:circle"), csv);
	}

	@Test void d02_optionalPropertyInNestedBean() throws Exception {
		var inner = new Holder();
		inner.maybe = Optional.of(new Circle(2));
		var h = new Holder();
		h.item = inner;
		var csv = SER_PLAIN.writeToString(h);
		assertTrue(csv.contains("maybe:{"), csv);
	}

	@Test void d03_optionalValueInRootMap() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("k", Optional.of("v"));
		m.put("n", Optional.empty());
		var csv = SER.writeToString(List.of(m));
		assertTrue(csv.contains("v"), csv);
	}

	@Test void d04_nonEmptyTypeHeaderOnObjectRows() throws Exception {
		var rows = (List<Map<String,Object>>)PARSER.read("a,_type\n1,nothing\n", List.class, Object.class);
		assertEquals("nothing", rows.get(0).get("_type"));
	}

	@Test void d05_unresolvableTypeOnInterfaceRow() {
		assertThrows(ParseException.class, () -> PARSER.read("r,_type\n5,\n", List.class, Shape.class));
	}

	@Test void d06_shortRowWithTypeColumn() throws Exception {
		var l = (List<Shape>)PARSER.read("r,_type\n3\n", List.class, Circle.class);
		assertEquals(3, ((Circle)l.get(0)).r);
	}

	@Test void d07_danglingBackslashInQuotedText() throws Exception {
		var h = (Holder)PARSER.read("item\n\"\"\"a\\\"\n", Holder.class);
		assertEquals("\"a\\", h.item);
	}

	@Test void d08_stringValuesInRootMap() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("k", "[x]");
		m.put("n", null);
		var csv = SER.writeToString(List.of(m));
		assertTrue(csv.contains("\"[x]\""), csv);
	}

	@Test void d09_nonEmptyTypeHeaderOnObjectRoot() throws Exception {
		var o = (Map<String,Object>)PARSER.read("a,_type\n1,nothing\n", Object.class);
		assertEquals("nothing", o.get("_type"));
	}

	@Test void d10_abstractRowWithoutTypeIsRejected() {
		assertThrows(ParseException.class, () -> PARSER.read("name,_type\nx,\n", List.class, Animal.class));
	}

	@Test void d11_concreteRowWithRegistryAndEmptyType() throws Exception {
		var l = (List<Pet>)PARSER.read("name,_type\nx,\n", List.class, Pet.class);
		assertEquals("x", l.get(0).name);
	}

	@Test void d12_optionalStringValuesInRootMap() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("k", Optional.of("[x]"));
		var csv = SER.writeToString(List.of(m));
		assertTrue(csv.contains("\"[x]\""), csv);
	}
}
