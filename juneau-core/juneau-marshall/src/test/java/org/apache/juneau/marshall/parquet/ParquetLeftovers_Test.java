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
	void b01_mapOfListsPropertyFailsClearly() {
		var in = new ListMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("a", new ArrayList<>(List.of("x", "y")));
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
