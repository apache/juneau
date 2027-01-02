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
package org.apache.juneau.marshall.json5l;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests how Json5l rows of an array of arrays pick their expected type.
 *
 * <p>
 * Each row is written with the element type of the runtime array class, so the same values written from an
 * <c>Object[][]</c> carry a type name on every bean while a typed array of arrays does not.
 */
class Json5lArrayOfArray_Test extends TestBase {

	@Marshalled(typeName="item")
	public static class Item {
		public String name;

		public Item() {}
		public Item(String name) {
			this.name = name;
		}
	}

	private static WriterSerializer serializer() {
		return Json5lSerializer.create().addBeanTypes().addRootType().beanDictionary(Item.class).build();
	}

	@Test
	void a01_typedArrayOfArrays_noTypeNames() throws Exception {
		var in = new Item[][]{{new Item("a"), new Item("b")}, {}, {new Item("c")}};
		var s = serializer().write(in);
		assertFalse(s.contains("_type"), s);
		var out = Json5lParser.create().beanDictionary(Item.class).build().read(s, Item[][].class);
		assertEquals(3, out.length);
		assertEquals(0, out[1].length);
		assertEquals("c", out[2][0].name);
		assertEquals(s, serializer().write(out));
	}

	@Test
	void a02_objectArrayOfArrays_typeNamesFromRuntimeType() throws Exception {
		var in = new Object[][]{{new Item("a")}, {}, {new Item("c")}};
		var s = serializer().write(in);
		assertTrue(s.contains("\"_type\":\"item\"") || s.contains("_type:'item'") || s.contains("_type: 'item'"), s);
		var out = Json5lParser.create().beanDictionary(Item.class).build().read(s, Item[][].class);
		assertEquals(3, out.length);
		assertEquals(0, out[1].length);
		assertEquals("a", out[0][0].name);
		// Once parsed into a typed array of arrays, the type names are no longer needed.
		assertFalse(serializer().write(out).contains("_type"));
	}
}
