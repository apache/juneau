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
package org.apache.juneau.marshall.toml;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests that {@link TomlSerializer} writes the contents of an {@link Optional} the same way the other serializers do.
 */
class TomlOptional_Test {

	public static class A {
		public Optional<String> present = Optional.of("w");
		public Optional<String> empty = Optional.empty();
		public String plain = "p";
	}

	public static class B {
		public String name = "n";
	}

	public static class C {
		public Optional<B> bean = Optional.of(new B());
		public Optional<Integer> num = Optional.of(7);
		public OptionalInt oi = OptionalInt.of(3);
		public OptionalInt oiEmpty = OptionalInt.empty();
	}

	public static class D {
		public List<Optional<String>> list = List.of(Optional.of("x"), Optional.of("y"));
		public Map<String,Optional<String>> map = new LinkedHashMap<>(Map.of("k", Optional.of("v")));
	}

	@Test
	void a01_presentValueIsUnwrappedAndEmptyIsOmitted() {
		var toml = TomlSerializer.DEFAULT.write(new A());
		assertTrue(toml.contains("present = \"w\""), toml);
		assertTrue(toml.contains("plain = \"p\""), toml);
		assertFalse(toml.contains("Optional"), toml);
		assertFalse(toml.contains("empty"), toml);
	}

	@Test
	void a02_emptyIsWrittenAsNullWhenNullsAreKept() {
		var toml = TomlSerializer.create().keepNullProperties().build().write(new A());
		assertTrue(toml.contains("present = \"w\""), toml);
		assertTrue(toml.contains("empty = \"<NULL>\""), toml);
		assertFalse(toml.contains("Optional"), toml);
	}

	@Test
	void a03_beanAndNumberAndPrimitiveOptionals() {
		var toml = TomlSerializer.DEFAULT.write(new C());
		assertFalse(toml.contains("Optional"), toml);
		assertTrue(toml.contains("num = 7"), toml);
		assertTrue(toml.contains("oi = 3"), toml);
		assertTrue(toml.contains("name = \"n\""), toml);
		assertFalse(toml.contains("oiEmpty"), toml);
	}

	@Test
	void a04_collectionElementsAndMapValues() {
		var toml = TomlSerializer.DEFAULT.write(new D());
		assertFalse(toml.contains("Optional"), toml);
		assertTrue(toml.contains("[\"x\", \"y\"]"), toml);
		assertTrue(toml.contains("k = \"v\""), toml);
	}

	@Test
	void a05_rawMapWithOptionalValues() {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", Optional.of("v"));
		m.put("b", Optional.empty());
		var toml = TomlSerializer.DEFAULT.write(m);
		assertEquals("a = \"v\"\n", toml);
	}

	@Test
	void a06_rootOptional() {
		assertEquals("_value = \"v\"\n", TomlSerializer.DEFAULT.write(Optional.of("v")));
	}

	@Test
	void b01_presentValueRoundTrips() throws Exception {
		var toml = TomlSerializer.DEFAULT.write(new A());
		var a = TomlParser.DEFAULT.read(toml, A.class);
		assertEquals(Optional.of("w"), a.present);
		assertEquals("p", a.plain);
	}
}
