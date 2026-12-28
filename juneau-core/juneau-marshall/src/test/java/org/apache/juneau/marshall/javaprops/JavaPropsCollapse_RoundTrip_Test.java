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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json5.*;
import org.junit.jupiter.api.*;

/**
 * Round trips with collapsing enabled must give the same model as the expanded form.
 */
class JavaPropsCollapse_RoundTrip_Test extends TestBase {

	public static class Item {
		public String name;
		public List<String> tags;
		public int[] counts;
		public Item() {}
		public Item(String name, List<String> tags, int[] counts) { this.name = name; this.tags = tags; this.counts = counts; }
	}

	public static class Order {
		public String id;
		public Item main;
		public List<Item> items;
		public Map<String,List<Integer>> index;
		public String tricky;
	}

	private static Order sample() {
		var o = new Order();
		o.id = "o1";
		o.main = new Item("m", List.of("a", "b"), new int[]{1, 2});
		o.items = List.of(new Item("x", List.of("p"), new int[]{3}), new Item("y", List.of("q"), new int[]{4}));
		o.index = new LinkedHashMap<>();
		o.index.put("k", List.of(1, 2, 3));
		o.tricky = "a=b: c\\d\n[not collapsed]";
		return o;
	}

	private static String j(Object o) throws Exception {
		return Json5Serializer.DEFAULT.write(o);
	}

	@Test void r01_flagOnRoundTrip() throws Exception {
		var text = JavaPropsSerializer.create().collapseValues().build().write(sample());
		assertEquals(j(sample()), j(JavaPropsParser.DEFAULT.read(text, Order.class)));
	}

	@Test void r02_flagOffRoundTrip() throws Exception {
		var text = JavaPropsSerializer.DEFAULT.write(sample());
		assertEquals(j(sample()), j(JavaPropsParser.DEFAULT.read(text, Order.class)));
	}

	@Test void r03_collapsedAndExpandedAgree() throws Exception {
		var on = JavaPropsParser.DEFAULT.read(JavaPropsSerializer.create().collapseValues().build().write(sample()), Order.class);
		var off = JavaPropsParser.DEFAULT.read(JavaPropsSerializer.DEFAULT.write(sample()), Order.class);
		assertEquals(j(off), j(on));
	}

	@Test void r04_collapsedIsFewerLines() throws Exception {
		var on = JavaPropsSerializer.create().collapseValues().build().write(sample());
		var off = JavaPropsSerializer.DEFAULT.write(sample());
		assertTrue(on.lines().count() < off.lines().count());
		assertTrue(on.contains("main={counts:[1,2],name:'m',tags:['a','b']}"), on);
	}

	@Test void r05_emptiesSurviveOnlyWhenCollapsed() throws Exception {
		var o = new Item("e", List.of(), new int[0]);
		var on = JavaPropsParser.DEFAULT.read(JavaPropsSerializer.create().collapseValues().build().write(o), Item.class);
		assertEquals(List.of(), on.tags);
		assertEquals(0, on.counts.length);
		var off = JavaPropsParser.DEFAULT.read(JavaPropsSerializer.DEFAULT.write(o), Item.class);
		assertNull(off.tags);
	}
}
