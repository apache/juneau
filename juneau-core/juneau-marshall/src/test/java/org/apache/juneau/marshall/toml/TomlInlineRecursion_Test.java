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

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests that an inline table skipped because of recursion handling still leaves valid TOML.
 */
class TomlInlineRecursion_Test extends TestBase {

	public static class Node {
		public String name = "n";
		public List<List<Node>> grid = new ArrayList<>();
	}

	@Test void a01_ignoredRecursionInNestedArrayWritesEmptyInlineTable() throws Exception {
		var n = new Node();
		n.grid.add(new ArrayList<>(List.of(n)));
		var root = new Node();
		root.grid.add(new ArrayList<>(List.of(n)));
		var out = TomlSerializer.create().ignoreRecursions().build().write(root);
		assertTrue(out.contains("{}") || out.contains("{ }"), out);
		assertNotNull(TomlParser.DEFAULT.read(out, Node.class));
	}
}
