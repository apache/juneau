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
package org.apache.juneau.marshall.parquet;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parquet.ParquetMapAndSwapRoundTrip_Test.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for less common Parquet shapes: swapped roots, maps of lists, and null first map values.
 */
@SuppressWarnings({
	"unchecked" // Parser returns raw types; explicit casts required for typed assertions
})
public class ParquetLeftovers_Test extends TestBase {

	public static class ListMapHolder {
		public Map<String,List<String>> m;
	}

	public static class ValueMapHolder {
		public Map<String,Integer> m;
	}

	@Test
	void a01_swappedBeanRoot() throws Exception {
		var s = ParquetSerializer.create().swaps(PointSwap.class).build();
		var p = ParquetParser.create().swaps(PointSwap.class).build();
		var out = p.read(s.write(new Point(1, 2)), Point.class);
		assertNotNull(out);
		assertBean(out, "x,y", "1,2");
	}

	@Test
	void b01_mapOfListsPropertyRoundTrips() throws Exception {
		var in = new ListMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("a", new ArrayList<>(List.of("x", "y")));
		in.m.put("b", new ArrayList<>());
		in.m.put("c", null);
		in.m.put("d", new ArrayList<>(Arrays.asList("p", null, "q")));
		var out = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), ListMapHolder.class);
		assertEquals(in.m, out.m);
	}

	public static class MapListRow {
		public String id;
		public Map<String,List<Integer>> counts;
		public Map<String,String[]> tags;
		public String last;
	}

	private static MapListRow row(String id, Map<String,List<Integer>> counts, Map<String,String[]> tags) {
		var r = new MapListRow();
		r.id = id;
		r.counts = counts;
		r.tags = tags;
		r.last = "end-" + id;
		return r;
	}

	@Test
	void b03_mapOfListsRowsStayAligned() throws Exception {
		var rows = new ArrayList<MapListRow>();
		rows.add(row("r1", new LinkedHashMap<>(Map.of("a", List.of(1, 2, 3))), new LinkedHashMap<>(Map.of("t", new String[]{"u", "v"}))));
		rows.add(row("r2", null, null));
		rows.add(row("r3", new LinkedHashMap<>(), new LinkedHashMap<>()));
		var m4 = new LinkedHashMap<String,List<Integer>>();
		m4.put("x", Arrays.asList(7, null));
		m4.put("y", List.of());
		m4.put("z", List.of(9));
		rows.add(row("r4", m4, new LinkedHashMap<>(Map.of("k", new String[0]))));
		var bytes = ParquetSerializer.DEFAULT.write(rows);
		var o = (List<MapListRow>) ParquetParser.DEFAULT.read(bytes, List.class, MapListRow.class);
		assertEquals(4, o.size());
		assertEquals("r1", o.get(0).id);
		assertEquals(rows.get(0).counts, o.get(0).counts);
		assertArrayEquals(new String[]{"u", "v"}, o.get(0).tags.get("t"));
		assertEquals("end-r1", o.get(0).last);
		assertEquals("r2", o.get(1).id);
		assertNull(o.get(1).counts);
		assertNull(o.get(1).tags);
		assertEquals("end-r2", o.get(1).last);
		assertEquals("r3", o.get(2).id);
		assertEquals(Map.of(), o.get(2).counts);
		assertEquals(Map.of(), o.get(2).tags);
		assertEquals("r4", o.get(3).id);
		assertEquals(m4, o.get(3).counts);
		assertEquals(0, o.get(3).tags.get("k").length);
		assertEquals("end-r4", o.get(3).last);
	}

	public static class NestedMapListHolder {
		public ListMapHolder inner;
	}

	@Test
	void b04_mapOfListsBelowRootPropertyFailsClearly() {
		var in = new NestedMapListHolder();
		in.inner = new ListMapHolder();
		in.inner.m = new LinkedHashMap<>();
		in.inner.m.put("a", new ArrayList<>(List.of("x")));
		var e = assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(in));
		assertTrue(e.getMessage().contains("map values of collection or array type"), e.getMessage());
	}

	public static class OptionalListMapHolder {
		public Map<String,Optional<List<String>>> m;
	}

	@Test
	void b02_mapOfOptionalListsPropertyFailsClearly() {
		var in = new OptionalListMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("a", Optional.of(new ArrayList<>(List.of("x", "y"))));
		var e = assertThrows(SerializeException.class, () -> ParquetSerializer.DEFAULT.write(in));
		assertTrue(e.getMessage().contains("map values of collection or array type"), e.getMessage());
	}

	public static class OptionalStringMapHolder {
		public Map<String,Optional<String>> m;
	}

	@Test
	void b03_mapOfOptionalStringsRoundTrips() throws Exception {
		var in = new OptionalStringMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("a", Optional.of("x"));
		in.m.put("b", Optional.empty());
		in.m.put("c", Optional.of("z"));
		var out = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), OptionalStringMapHolder.class);
		assertEquals(3, out.m.size());
		assertEquals(Optional.of("x"), out.m.get("a"));
		assertTrue(out.m.get("b") == null || out.m.get("b").isEmpty());
		assertEquals(Optional.of("z"), out.m.get("c"));
	}

	@Test
	void c01_nullFirstMapValue() throws Exception {
		var in = new ValueMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("a", null);
		in.m.put("b", 5);
		var out = ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), ValueMapHolder.class);
		assertTrue(out.m.containsKey("a"));
		assertNull(out.m.get("a"));
		assertEquals(5, out.m.get("b"));
	}

	@Test
	void c02_nullFirstKeyValuePairValue() throws Exception {
		var in = new LinkedHashMap<Integer,Integer>();
		in.put(1, null);
		in.put(2, 5);
		var out = (Map<Integer,Integer>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), Map.class, Integer.class, Integer.class);
		assertTrue(out.containsKey(1));
		assertNull(out.get(1));
		assertEquals(5, out.get(2));
	}

	@Test
	void c03_nullFirstRootMapValue() throws Exception {
		var in = new LinkedHashMap<String,Integer>();
		in.put("a", null);
		in.put("b", 5);
		var out = (Map<String,Integer>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), Map.class, String.class, Integer.class);
		assertEquals(5, out.get("b"));
	}

	public static class Person {
		public String name;
		public int age;
		public Person() { /* bean */ }
		public Person(String name, int age) { this.name = name; this.age = age; }
	}

	@Test
	void d01_leadingNullRowKeepsBeanColumns() throws Exception {
		var in = new ArrayList<Person>();
		in.add(null);
		in.add(new Person("Ann", 30));
		var out = (List<Person>) ParquetParser.DEFAULT.read(ParquetSerializer.DEFAULT.write(in), List.class, Person.class);
		var last = out.get(out.size() - 1);
		assertEquals("Ann", last.name);
		assertEquals(30, last.age);
	}
}
