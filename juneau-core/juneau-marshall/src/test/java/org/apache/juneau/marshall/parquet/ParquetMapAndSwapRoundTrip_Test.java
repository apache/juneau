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
package org.apache.juneau.marshall.parquet;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.hocon.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for maps of beans and for beans swapped to a string, in Parquet and Hocon.
 */
@SuppressWarnings({
	"unchecked" // Parser returns raw types; explicit casts required for typed assertions
})
public class ParquetMapAndSwapRoundTrip_Test extends TestBase {

	public static class Point {
		public int x;
		public int y;

		public Point() {}

		public Point(int x, int y) {
			this.x = x;
			this.y = y;
		}
	}

	public static class PointSwap extends StringSwap<Point> {
		@Override
		public String swap(MarshallingSession session, Point o) {
			return o.x + "," + o.y;
		}

		@Override
		public Point unswap(MarshallingSession session, String f, ClassMeta<?> hint) {
			var parts = f.split(",");
			return new Point(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
		}
	}

	public static class Holder {
		public Point p;
		public List<Point> l;
	}

	public static class Item {
		public String name;
		public int count;
	}

	public static class ItemMapHolder {
		public Map<String,Item> m;
	}

	private static Item item(String name, int count) {
		var a = new Item();
		a.name = name;
		a.count = count;
		return a;
	}

	private static Holder holder() {
		var h = new Holder();
		h.p = new Point(1, 2);
		h.l = new ArrayList<>(List.of(new Point(3, 4), new Point(5, 6)));
		return h;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Map of beans as the root
	//-----------------------------------------------------------------------------------------------------------------

	@Test
	void a01_rootMapIntegerKeysToBeans() throws Exception {
		var in = new LinkedHashMap<Integer,Item>();
		in.put(1, item("a", 10));
		in.put(2, item("b", 20));
		var bytes = ParquetSerializer.DEFAULT.write(in);
		var out = (Map<Integer,Item>) ParquetParser.DEFAULT.read(bytes, Map.class, Integer.class, Item.class);
		assertEquals(2, out.size());
		assertBean(out.get(1), "name,count", "a,10");
		assertBean(out.get(2), "name,count", "b,20");
	}

	@Test
	void a02_rootMapStringKeysToBeans() throws Exception {
		var in = new LinkedHashMap<String,Item>();
		in.put("x", item("a", 10));
		in.put("y", item("b", 20));
		var bytes = ParquetSerializer.DEFAULT.write(in);
		var out = (Map<String,Item>) ParquetParser.DEFAULT.read(bytes, Map.class, String.class, Item.class);
		assertEquals(2, out.size());
		assertBean(out.get("x"), "name,count", "a,10");
		assertBean(out.get("y"), "name,count", "b,20");
	}

	@Test
	void a03_rootMapWithNullBeanValue() throws Exception {
		var in = new LinkedHashMap<String,Item>();
		in.put("x", item("a", 10));
		in.put("y", null);
		var bytes = ParquetSerializer.DEFAULT.write(in);
		var out = (Map<String,Item>) ParquetParser.DEFAULT.read(bytes, Map.class, String.class, Item.class);
		assertBean(out.get("x"), "name,count", "a,10");
		assertNull(out.get("y"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Bean property holding a map of beans
	//-----------------------------------------------------------------------------------------------------------------

	@Test
	void b01_mapOfBeansProperty() throws Exception {
		var in = new ItemMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("x", item("a", 10));
		in.m.put("y", item("b", 20));
		var bytes = ParquetSerializer.DEFAULT.write(in);
		var out = ParquetParser.DEFAULT.read(bytes, ItemMapHolder.class);
		assertEquals(2, out.m.size());
		assertBean(out.m.get("x"), "name,count", "a,10");
		assertBean(out.m.get("y"), "name,count", "b,20");
	}

	@Test
	void b02_mapOfBeansPropertyWithNullValue() throws Exception {
		var in = new ItemMapHolder();
		in.m = new LinkedHashMap<>();
		in.m.put("x", item("a", 10));
		in.m.put("y", null);
		var bytes = ParquetSerializer.DEFAULT.write(in);
		var out = ParquetParser.DEFAULT.read(bytes, ItemMapHolder.class);
		assertBean(out.m.get("x"), "name,count", "a,10");
		assertTrue(out.m.containsKey("y"));
		assertNull(out.m.get("y"));
	}

	@Test
	void b03_mapOfBeansPropertyInList() throws Exception {
		var a = new ItemMapHolder();
		a.m = new LinkedHashMap<>();
		a.m.put("x", item("a", 1));
		var b = new ItemMapHolder();
		b.m = new LinkedHashMap<>();
		b.m.put("y", item("b", 2));
		b.m.put("z", item("c", 3));
		var bytes = ParquetSerializer.DEFAULT.write(List.of(a, b));
		var out = (List<ItemMapHolder>) ParquetParser.DEFAULT.read(bytes, List.class, ItemMapHolder.class);
		assertEquals(2, out.size());
		assertEquals(1, out.get(0).m.size());
		assertBean(out.get(0).m.get("x"), "name,count", "a,1");
		assertEquals(2, out.get(1).m.size());
		assertBean(out.get(1).m.get("z"), "name,count", "c,3");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Beans swapped to a string, as properties
	//-----------------------------------------------------------------------------------------------------------------

	@Test
	void c01_parquetSwappedBeanProperties() throws Exception {
		var s = ParquetSerializer.create().swaps(PointSwap.class).build();
		var p = ParquetParser.create().swaps(PointSwap.class).build();
		var out = p.read(s.write(holder()), Holder.class);
		assertBean(out.p, "x,y", "1,2");
		assertEquals(2, out.l.size());
		assertBean(out.l.get(1), "x,y", "5,6");
	}

	@Test
	void c02_hoconSwappedBeanProperties() throws Exception {
		var s = HoconSerializer.DEFAULT.copy().swaps(PointSwap.class).build();
		var p = HoconParser.create().swaps(PointSwap.class).build();
		var text = s.write(holder());
		assertTrue(text.contains("1,2"), text);
		var out = p.read(text, Holder.class);
		assertBean(out.p, "x,y", "1,2");
		assertEquals(2, out.l.size());
		assertBean(out.l.get(0), "x,y", "3,4");
	}
}
