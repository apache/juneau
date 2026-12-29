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
package org.apache.juneau.marshall.prototext;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests that {@link PrototextSerializer} writes root values that are not beans (lists, arrays, maps and scalars)
 * and that {@link PrototextParser} reads them back.
 *
 * <p>
 * Unlike the binary protobuf format, the text format has no requirement for a message root, so these shapes are
 * supported by wrapping non-map roots in a <c>_value</c> field.
 */
class PrototextNonBeanRoots_Test {

	public static class Item {
		public String name = "a";
		public int count = 1;
	}

	@Test
	void a01_rootList() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(List.of(1, 2));
		assertTrue(s.contains("_value: [1, 2]"), s);
		assertEquals(List.of(1, 2), PrototextParser.DEFAULT.read(s, List.class, Integer.class));
	}

	@Test
	void a02_rootPrimitiveArray() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(new int[]{1, 2});
		assertTrue(s.contains("_value: [1, 2]"), s);
		assertArrayEquals(new int[]{1, 2}, PrototextParser.DEFAULT.read(s, int[].class));
	}

	@Test
	void a03_rootStringArray() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(new String[]{"a", "b"});
		assertArrayEquals(new String[]{"a", "b"}, PrototextParser.DEFAULT.read(s, String[].class));
	}

	@Test
	void a04_rootMap() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(Map.of("k", "v"));
		assertTrue(s.contains("k: \"v\""), s);
		assertEquals(Map.of("k", "v"), PrototextParser.DEFAULT.read(s, Map.class));
	}

	@Test
	void a05_rootScalars() throws Exception {
		var s = PrototextSerializer.DEFAULT.write("text");
		assertTrue(s.contains("_value: \"text\""), s);
		assertEquals("text", PrototextParser.DEFAULT.read(s, String.class));
		assertEquals(42, PrototextParser.DEFAULT.read(PrototextSerializer.DEFAULT.write(42), Integer.class));
	}

	@Test
	void a06_rootListOfBeans() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(List.of(new Item(), new Item()));
		List<Item> l = PrototextParser.DEFAULT.read(s, List.class, Item.class);
		assertEquals(2, l.size());
		assertEquals("a", l.get(0).name);
		assertEquals(1, l.get(1).count);
	}

	@Test
	void a07_rootEmptyList() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(List.of());
		assertEquals(List.of(), PrototextParser.DEFAULT.read(s, List.class));
	}

	@Test
	void a08_rootMapOfBeans() throws Exception {
		var s = PrototextSerializer.DEFAULT.write(Map.of("k", new Item()));
		Map<String,Item> m = PrototextParser.DEFAULT.read(s, Map.class, String.class, Item.class);
		assertEquals(Item.class, m.get("k").getClass());
		assertEquals("a", m.get("k").name);
	}

	public static class Holder {
		public Map<String,Item> items = new LinkedHashMap<>();
	}

	@Test
	void a09_beanPropertyMapOfBeans() throws Exception {
		var h = new Holder();
		h.items.put("k", new Item());
		var s = PrototextSerializer.DEFAULT.write(h);
		var h2 = PrototextParser.DEFAULT.read(s, Holder.class);
		assertEquals(Item.class, h2.items.get("k").getClass());
		assertEquals(1, h2.items.get("k").count);
	}
}
