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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

class TomlSerializer_Test {

	@Test
	void a01_simpleBean() {
		Map<String,Object> m = map("host", "localhost", "port", 8080, "debug", true);

		String toml = TomlSerializer.DEFAULT.write(m);
		assertNotNull(toml);
		assertTrue(toml.contains("host = \"localhost\""));
		assertTrue(toml.contains("port = 8080"));
		assertTrue(toml.contains("debug = true"));
	}

	@Test
	void a02_collectionOfStrings() {
		var m = new LinkedHashMap<String,Object>();
		m.put("tags", List.of("web", "api", "rest"));

		String toml = TomlSerializer.DEFAULT.write(m);
		assertNotNull(toml);
		assertTrue(toml.contains("[\"web\", \"api\", \"rest\"]") || toml.contains("tags = ["));
	}

	@Test
	void a03_nestedBean() {
		var db = new LinkedHashMap<String,Object>();
		db.put("host", "localhost");
		db.put("port", 5432);
		var config = new LinkedHashMap<String,Object>();
		config.put("name", "myapp");
		config.put("database", db);

		String toml = TomlSerializer.DEFAULT.write(config);
		assertNotNull(toml);
		assertTrue(toml.contains("name = \"myapp\""));
		assertTrue(toml.contains("[database]"));
		assertTrue(toml.contains("host = \"localhost\""));
		assertTrue(toml.contains("port = 5432"));
	}

	public static class OptionalBean {
		public String host = "localhost";
		public int port = 8080;
	}

	@Test
	void a04_rootOptionalBean() {
		var toml = TomlSerializer.DEFAULT.write(Optional.of(new OptionalBean()));
		assertFalse(toml.contains("Optional["), toml);
		assertFalse(toml.contains("@"), toml);
		assertTrue(toml.contains("host = \"localhost\""), toml);
		assertTrue(toml.contains("port = 8080"), toml);
		assertEquals(TomlSerializer.DEFAULT.write(new OptionalBean()), toml);
	}

	@Test
	void a05_rootOptionalScalar() {
		var toml = TomlSerializer.DEFAULT.write(Optional.of("abc"));
		assertEquals(TomlSerializer.DEFAULT.write("abc"), toml);
	}

	@Test
	void a06_rootOptionalList() {
		var toml = TomlSerializer.DEFAULT.write(Optional.of(List.of("a", "b")));
		assertEquals(TomlSerializer.DEFAULT.write(List.of("a", "b")), toml);
	}

	@Test
	void a07_rootOptionalEmpty() {
		assertEquals(TomlSerializer.DEFAULT.write(null), TomlSerializer.DEFAULT.write(Optional.empty()));
	}

}
