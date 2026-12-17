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

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that dotted keys and table headers are bounded in depth.
 */
class TomlParser_KeyDepth_Test {

	public static class Node {
		public Node a;
		public int x;
	}

	private static String dotted(int n) {
		return "a" + ".a".repeat(n - 1);
	}

	@Test void a01_dottedKey_tooDeep_rejected() {
		var toml = dotted(100_000) + " = 1\n";
		assertThrows(ParseException.class, () -> TomlParser.DEFAULT.read(toml, Map.class));
	}

	@Test void a02_tableHeader_tooDeep_rejected() {
		var toml = "[" + dotted(100_000) + "]\nx = 1\n";
		assertThrows(ParseException.class, () -> TomlParser.DEFAULT.read(toml, Map.class));
	}

	@Test void a03_dottedKey_withinLimit_parses() throws Exception {
		var toml = dotted(50) + " = 1\n";
		assertNotNull(TomlParser.DEFAULT.read(toml, Map.class));
	}

	@Test void a04_conversionDepth_respectsConfiguredLimit() {
		var session = TomlParserSession.create(TomlParser.DEFAULT).maxParseDepth(10).build();
		var toml = dotted(50) + ".x = 1\n";
		assertThrows(ParseException.class, () -> session.read(toml, Node.class));
	}
}
