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
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests that the default CSV serializer never leaks Object.toString() text for nested values and gives a clear error for mixed-subclass lists.
 */
class Csv_NestedValues_Test extends TestBase {

	public static class Inner {
		public String x = "a";
		public int y = 1;
	}

	public static class Outer {
		public String name = "n";
		public Inner inner = new Inner();
		public String[] tags = {"t1", "t2"};
		public int[][] grid = {{1, 2}, {3}};
		public List<Inner> items = List.of(new Inner());
	}

	public static class Swapped {
		public String v = "hidden";
	}

	public static class SwappedSwap extends StringSwap<Swapped> {
		@Override
		public String swap(MarshallingSession session, Swapped o) {
			return "swapped:" + o.v;
		}
	}

	public static class HasSwapped {
		public Swapped s = new Swapped();
	}

	@Test void a01_nestedBean_noToStringLeak() throws Exception {
		var r = CsvSerializer.DEFAULT.write(new Outer());
		assertFalse(r.contains("@"), "Leaked toString: " + r);
		assertFalse(r.contains("$"), "Leaked class name: " + r);
		assertEquals("grid,inner,items,name,tags\n[[1;2];[3]],{x:a;y:1},[{x:a;y:1}],n,[t1;t2]\n".replace("\"", ""), r.replace("\"", ""));
	}

	@Test void a02_nestedValues_stable() throws Exception {
		assertEquals(CsvSerializer.DEFAULT.write(new Outer()), CsvSerializer.DEFAULT.write(new Outer()));
	}

	@Test void a03_swappedProperty() throws Exception {
		var r = CsvSerializer.create().swaps(SwappedSwap.class).build().write(new HasSwapped());
		assertEquals("s\nswapped:hidden\n", r);
	}

	@Test void a04_mapWithBeanValues() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("k", new Inner());
		m.put("a", new String[]{"p", "q"});
		var r = CsvSerializer.DEFAULT.write(List.of(m));
		assertFalse(r.contains("@"), "Leaked toString: " + r);
	}

	public static class Animal {
		public String name = "x";
	}

	public static class Dog extends Animal {
		public boolean indoor = true;
	}

	public static class Cat extends Animal {
		public int lives = 9;
	}

	@Test void b01_mixedSubclasses_clearError() {
		var l = new ArrayList<Animal>();
		l.add(new Dog());
		l.add(new Cat());
		var e = assertThrows(SerializeException.class, () -> CsvSerializer.DEFAULT.write(l));
		var msg = e.getMessage() + " " + (e.getCause() == null ? "" : e.getCause().getMessage());
		assertTrue(msg.contains("Dog") && msg.contains("Cat"), "Message should name both types: " + msg);
		assertTrue(msg.toLowerCase().contains("column") || msg.toLowerCase().contains("same"), "Message should explain cause: " + msg);
	}
}
