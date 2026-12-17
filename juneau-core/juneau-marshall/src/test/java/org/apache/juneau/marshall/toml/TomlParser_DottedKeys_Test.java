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
 * Tests that dotted keys inside inline tables and quoted dotted table-header parts keep their structure.
 */
@SuppressWarnings("unchecked")
class TomlParser_DottedKeys_Test {

	@Test void a01_inlineTable_dottedKey() throws Exception {
		var m = TomlParser.DEFAULT.read("t = { a.b = 1, c = 2 }\n", Map.class);
		var t = (Map<String,Object>)m.get("t");
		assertEquals(2, ((Number)t.get("c")).intValue());
		var a = (Map<String,Object>)t.get("a");
		assertEquals(1, ((Number)a.get("b")).intValue());
	}

	@Test void a02_quotedDottedHeaderPart_notSplit() throws Exception {
		var m = TomlParser.DEFAULT.read("[\"a.b\"]\nx = 1\n", Map.class);
		var t = (Map<String,Object>)m.get("a.b");
		assertNotNull(t, String.valueOf(m));
		assertEquals(1, ((Number)t.get("x")).intValue());
	}
}
