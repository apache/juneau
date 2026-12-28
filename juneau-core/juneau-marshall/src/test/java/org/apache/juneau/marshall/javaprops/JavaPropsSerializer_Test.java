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

import org.junit.jupiter.api.*;

class JavaPropsSerializer_Test {

	public static class Address { public String city = "Albany"; public int zip = 12207; }
	public static class Person {
		public String name = "Ann Lee";
		public List<String> tags = List.of("a", "b");
		public Address address = new Address();
		public List<Address> history = List.of(new Address());
		public Map<String,Integer> scores = new LinkedHashMap<>(Map.of("x.y", 1));
	}

	@Test void a01_bean() throws Exception {
		var s = JavaPropsSerializer.DEFAULT.write(new Person());
		assertEquals(String.join("\n",
			"address.city=Albany",
			"address.zip=12207",
			"history[0].city=Albany",
			"history[0].zip=12207",
			"name=Ann Lee",
			"scores.x\\\\.y=1",
			"tags[0]=a",
			"tags[1]=b", ""), s);
	}
	@Test void a02_rootScalarAndList() throws Exception {
		assertEquals("=hello\n", JavaPropsSerializer.DEFAULT.write("hello"));
		assertEquals("[0]=1\n[1]=2\n", JavaPropsSerializer.DEFAULT.write(List.of(1, 2)));
		assertEquals("[0].a=1\n", JavaPropsSerializer.DEFAULT.write(List.of(Map.of("a", 1))));
	}
	@Test void a03_nullHandling() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("b", "x");
		assertEquals("b=x\n", JavaPropsSerializer.DEFAULT.write(m));
		assertEquals("a\nb=x\n", JavaPropsSerializer.create().keepNullProperties().build().write(m));
	}
	@Test void a04_options() throws Exception {
		assertEquals("a = caf\\u00E9\n", JavaPropsSerializer.create().asciiEscape().spacedSeparator().build().write(Map.of("a", "café")));
		assertEquals("a=café\n", JavaPropsSerializer.DEFAULT.write(Map.of("a", "café")));
	}
	@Test void a05_emptyContainersOmitted() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("e1", List.of());
		m.put("e2", Map.of());
		m.put("k", "v");
		assertEquals("k=v\n", JavaPropsSerializer.DEFAULT.write(m));
	}
	@Test void a06_emptyKeyRejected() {
		Map<String,String> m = Map.of("", "v", "a", "b");
		assertThrows(Exception.class, () -> JavaPropsSerializer.DEFAULT.write(m));
	}
	@Test void a07_cycleDetected() {
		var m = new LinkedHashMap<String,Object>();
		m.put("self", m);
		var s = JavaPropsSerializer.create().detectRecursions().build();
		assertThrows(Exception.class, () -> s.write(m));
	}
	@Test void a08_cacheKey() {
		assertSame(JavaPropsSerializer.create().asciiEscape().build(), JavaPropsSerializer.create().asciiEscape().build());
		assertNotSame(JavaPropsSerializer.create().asciiEscape().build(), JavaPropsSerializer.create().build());
		assertNotSame(JavaPropsSerializer.create().spacedSeparator().build(), JavaPropsSerializer.create().build());
		assertNotSame(JavaPropsSerializer.create().collapseValues().build(), JavaPropsSerializer.create().build());
	}
	@Test void a09_producesMediaTypes() {
		assertEquals("text/x-java-properties", JavaPropsSerializer.DEFAULT.getResponseContentType().toString());
		assertTrue(JavaPropsSerializer.DEFAULT.getMediaTypeRanges().toString().contains("text/properties"));
	}

	public static class Address2 {
		public String street;
		public int zip;
	}

	public static class Person2 {
		public String name;
		public int age;
		public boolean active;
		public Address2 address;
		public List<Address2> history;
		public List<String> tags;
		public Date born;
		public byte[] data;
	}

	private static Person2 person() {
		var p = new Person2();
		p.name = "Al ice";
		p.age = 30;
		p.active = true;
		p.address = new Address2();
		p.address.street = "1 Main";
		p.address.zip = 12345;
		p.history = new ArrayList<>();
		var h = new Address2();
		h.street = "2 Elm";
		h.zip = 99;
		p.history.add(h);
		p.tags = List.of("a", "b=c");
		p.born = new Date(0);
		p.data = new byte[]{1,2,3};
		return p;
	}

	@Test
	void b01_serializeBean() throws Exception {
		var s = JavaPropsSerializer.DEFAULT.write(person());
		System.out.println(s);
		assertTrue(s.contains("name=Al\\ ice") || s.contains("name=Al ice"));
		assertTrue(s.contains("address.street=1 Main"));
		assertTrue(s.contains("history[0].zip=99"));
		assertTrue(s.contains("tags[1]=b\\=c") || s.contains("tags[1]=b=c"));
	}

	@Test
	void b02_roundTripBean() throws Exception {
		var s = JavaPropsSerializer.DEFAULT.write(person());
		var p = JavaPropsParser.DEFAULT.read(s, Person2.class);
		assertEquals("Al ice", p.name);
		assertEquals(30, p.age);
		assertTrue(p.active);
		assertEquals("1 Main", p.address.street);
		assertEquals(12345, p.address.zip);
		assertEquals(99, p.history.get(0).zip);
		assertEquals(List.of("a", "b=c"), p.tags);
		assertEquals(new Date(0), p.born);
		assertArrayEquals(new byte[]{1,2,3}, p.data);
	}

	@Test
	void b03_roundTripMap() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a.b", "x");
		m.put("c", List.of("1", "2"));
		var s = JavaPropsSerializer.DEFAULT.write(m);
		System.out.println(s);
		var m2 = JavaPropsParser.DEFAULT.read(s, Map.class, String.class, Object.class);
		assertEquals("{a.b=x, c=[1, 2]}", m2.toString());
	}
}
