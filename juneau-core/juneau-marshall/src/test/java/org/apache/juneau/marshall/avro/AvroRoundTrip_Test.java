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
package org.apache.juneau.marshall.avro;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Smoke and round-trip tests for the Avro serializer and parser.
 */
class AvroRoundTrip_Test extends TestBase {

	public static class Address {
		public String street;
		public int zip;
	}

	public static class Person {
		public String name;
		public int age;
		public Address address;
		public List<String> tags;
		public Map<String,Integer> scores;
		public byte[] data;
		public Long big;
		public double d;
	}

	public enum Color { RED, GREEN }

	public static class Painted {
		public Color color;
		public Color other;
	}

	private static <T> T rt(T o, Class<T> c) throws Exception {
		return AvroParser.DEFAULT.read(AvroSerializer.DEFAULT.write(o), c);
	}

	@Test
	void a01_bean() throws Exception {
		var p = new Person();
		p.name = "Bob";
		p.age = 42;
		p.address = new Address();
		p.address.street = "1 Main";
		p.address.zip = 12345;
		p.tags = List.of("a", "b");
		p.scores = new LinkedHashMap<>();
		p.scores.put("x", 1);
		p.scores.put("y", 2);
		p.data = new byte[] {1, 2, 3};
		p.big = 5000000000L;
		p.d = 1.5;
		var r = rt(p, Person.class);
		assertEquals("Bob", r.name);
		assertEquals(42, r.age);
		assertEquals("1 Main", r.address.street);
		assertEquals(12345, r.address.zip);
		assertEquals(List.of("a", "b"), r.tags);
		assertEquals(p.scores, r.scores);
		assertArrayEquals(p.data, r.data);
		assertEquals(5000000000L, r.big);
		assertEquals(1.5, r.d);
	}

	@Test
	void a02_nulls() throws Exception {
		var r = rt(new Person(), Person.class);
		assertNull(r.name);
		assertNull(r.address);
		assertNull(r.tags);
		assertNull(r.big);
	}

	@Test
	void a03_list() throws Exception {
		var l = new ArrayList<Address>();
		var a = new Address();
		a.street = "s";
		l.add(a);
		var bytes = AvroSerializer.DEFAULT.write(l);
		List<?> r = AvroParser.DEFAULT.read(bytes, List.class, Address.class);
		assertEquals(1, r.size());
		assertEquals("s", ((Address)r.get(0)).street);
		assertEquals(0, ((List<?>)AvroParser.DEFAULT.read(AvroSerializer.DEFAULT.write(new ArrayList<String>()), List.class, String.class)).size());
	}

	@Test
	void a04_scalars() throws Exception {
		assertEquals("hi", rt("hi", String.class));
		assertEquals(5, rt(5, Integer.class));
		assertNull(AvroParser.DEFAULT.read(AvroSerializer.DEFAULT.write(null), Object.class));
	}

	@Test
	void a05_enum() throws Exception {
		var p = new Painted();
		p.color = Color.GREEN;
		var r = rt(p, Painted.class);
		assertEquals(Color.GREEN, r.color);
		assertNull(r.other);
	}

	@Test
	void a06_deflate() throws Exception {
		var s = AvroSerializer.create().codec(AvroCodec.DEFLATE).blockSize(10).build();
		var l = new ArrayList<Address>();
		for (var i = 0; i < 20; i++) {
			var a = new Address();
			a.street = "street" + i;
			a.zip = i;
			l.add(a);
		}
		List<?> r = AvroParser.DEFAULT.read(s.write(l), List.class, Address.class);
		assertEquals(20, r.size());
		assertEquals(19, ((Address)r.get(19)).zip);
	}

	@Test
	void a07_vectorHeader() throws Exception {
		// Spec-derived bytes: magic, metadata map, sync marker, one block of one zigzag varint (5 -> 0x0A), sync marker.
		var b = AvroVectors.fixed().write(5);
		assertArrayEquals(AvroVectors.container("\"int\"", "single", 1, AvroVectors.h("0A")), b);
		assertEquals("4F 62 6A 01", AvroVectors.hex(Arrays.copyOf(b, 4)));
		assertEquals(5, AvroParser.DEFAULT.read(b, Integer.class));
	}
}
