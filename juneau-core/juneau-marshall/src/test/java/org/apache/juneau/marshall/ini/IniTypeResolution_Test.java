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
 * WITHOUT WARRANTIES OR CONDITIONS FOR A PARTICULAR PURPOSE.  See the
 * License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.juneau.marshall.ini;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for the Ini serializer and parser covering type-name resolution, builder-created beans,
 * recursion handling and untyped nested values.
 */
class IniTypeResolution_Test extends TestBase {

	@Marshalled(dictionary={A.class})
	public interface IA {}

	@Marshalled(typeName="A")
	public static class A implements IA {
		public int a;
	}

	public static class Holder {
		public List<IA> items;
		public IA single;
		public Map<String,IA> byName;
	}

	public static class Node {
		public String name;
		public Node child;
	}

	public static class Built {
		public int a;
		boolean createdByBuilder;

		public Built(BuiltBuilder x) {
			if (x != null)
				a = x.a;
		}

		public static BuiltBuilder create() {
			return new BuiltBuilder();
		}
	}

	public static class BuiltBuilder {
		public int a;

		public Built build() {
			var x = new Built(this);
			x.createdByBuilder = true;
			return x;
		}
	}

	private static A a(int n) {
		var x = new A();
		x.a = n;
		return x;
	}

	@Test void a01_rootTypeNameSelectsConcreteBean() throws Exception {
		var out = IniSerializer.create().addBeanTypes().addRootType().build().write(a(7));
		var result = IniParser.DEFAULT.read(out, IA.class);
		assertInstanceOf(A.class, result);
		assertEquals(7, ((A)result).a);
	}

	@Test void a02_nestedTypedValuesRoundTrip() throws Exception {
		var h = new Holder();
		h.items = new ArrayList<>(List.of(a(1), a(2)));
		h.single = a(3);
		h.byName = new LinkedHashMap<>();
		h.byName.put("x", a(4));
		var out = IniSerializer.create().addBeanTypes().addRootType().build().write(h);
		var r = IniParser.DEFAULT.read(out, Holder.class);
		assertInstanceOf(A.class, r.items.get(0));
		assertEquals(2, ((A)r.items.get(1)).a);
		assertInstanceOf(A.class, r.single);
		assertEquals(3, ((A)r.single).a);
		assertInstanceOf(A.class, r.byName.get("x"));
	}

	@Test void a03_builderCreatedBean() throws Exception {
		var b = new Built(null);
		b.a = 5;
		var out = IniSerializer.create().build().write(b);
		var r = IniParser.DEFAULT.read(out, Built.class);
		assertEquals(5, r.a);
		assertTrue(r.createdByBuilder);
	}

	@Test void a04_recursionDetected() {
		var n = new Node();
		n.name = "n";
		n.child = n;
		var s = IniSerializer.create().detectRecursions().build();
		var e = assertThrows(Exception.class, () -> s.write(n));
		assertTrue(e.getMessage().contains("Recursion occurred"), e.getMessage());
	}

	@Test void a05_recursionIgnored() throws Exception {
		var n = new Node();
		n.name = "n";
		n.child = n;
		var s = IniSerializer.create().detectRecursions().ignoreRecursions().build();
		assertNotNull(s.write(n));
	}

	public static class Grid {
		public A[][] cells;
		public List<A[]> rows;
	}

	@Test void a06_typeNameNotAssignableToDeclaredTypeIsIgnored() throws Exception {
		var out = IniSerializer.create().addBeanTypes().addRootType().build().write(a(2));
		var r = IniParser.create().ignoreUnknownBeanProperties().build().read(out, Node.class);
		assertNotNull(r);
		assertNull(r.child);
	}

	@Test void a07_unknownTypeNameKeepsDeclaredType() throws Exception {
		var out = IniSerializer.create().addBeanTypes().addRootType().build().write(a(9)).replace("A", "Zzz");
		var r = IniParser.DEFAULT.read(out, A.class);
		assertEquals(9, r.a);
	}

	@Test void a08_nestedArraysRoundTrip() throws Exception {
		var g = new Grid();
		g.cells = new A[][]{{a(1), a(2)}, {a(3)}};
		g.rows = new ArrayList<>(List.<A[]>of(new A[]{a(4)}));
		var out = IniSerializer.create().build().write(g);
		var r = IniParser.DEFAULT.read(out, Grid.class);
		assertEquals(2, r.cells.length);
		assertEquals(2, r.cells[0][1].a);
		assertEquals(3, r.cells[1][0].a);
		assertEquals(4, r.rows.get(0)[0].a);
	}

	@Test void a09_quotedAndEmptyTypeValues() throws Exception {
		var r = IniParser.DEFAULT.read("_type = 'A'\na = 3", IA.class);
		assertInstanceOf(A.class, r);
		assertEquals(3, ((A)r).a);
		var r2 = IniParser.DEFAULT.read("_type = \"\"\na = 4", A.class);
		assertEquals(4, r2.a);
		var r3 = IniParser.DEFAULT.read("_type = '\na = 5", A.class);
		assertEquals(5, r3.a);
	}

	@Test void a10_numericLiteralsInUntypedMapValues() throws Exception {
		@SuppressWarnings("unchecked")
		var r = (Map<String,Object>)IniParser.DEFAULT.read("[m]\ni = 5\nd = 1.5\ns = abc", Map.class, String.class, Object.class);
		@SuppressWarnings("unchecked")
		var m = (Map<String,Object>)r.get("m");
		assertEquals(5L, m.get("i"));
		assertEquals(1.5d, m.get("d"));
		assertEquals("abc", m.get("s"));
	}
}
