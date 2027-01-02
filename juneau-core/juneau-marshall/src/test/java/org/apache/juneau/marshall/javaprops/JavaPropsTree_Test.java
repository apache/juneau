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

import java.io.*;
import java.util.*;

import org.junit.jupiter.api.*;

class JavaPropsTree_Test {

	private static Object tree(String... kv) throws IOException {
		var t = new JavaPropsTree();
		for (var i = 0; i < kv.length; i += 2)
			t.put(JavaPropsPath.split(kv[i], 100), kv[i + 1]);
		return t.build();
	}

	@Test void a01_flatMap() throws IOException {
		assertEquals(Map.of("a", "1", "b", "2"), tree("a", "1", "b", "2"));
		assertEquals(List.of("a", "b"), new ArrayList<>(((Map<?,?>)tree("a", "1", "b", "2")).keySet()));
	}
	@Test void a02_nested() throws IOException {
		assertEquals(Map.of("a", Map.of("b", Map.of("c", "1"))), tree("a.b.c", "1"));
	}
	@Test void a03_lists() throws IOException {
		assertEquals(Map.of("a", List.of("x", "y")), tree("a[1]", "y", "a[0]", "x"));
		assertEquals(Map.of("a", List.of(Map.of("n", "1"), Map.of("n", "2"))), tree("a[0].n", "1", "a[1].n", "2"));
		assertEquals(List.of("p", List.of("q")), tree("[0]", "p", "[1][0]", "q"));
	}
	@Test void a04_rootScalar() throws IOException {
		assertEquals("v", tree("", "v"));
	}
	@Test void a05_emptyIsEmptyMap() throws IOException {
		assertEquals(Map.of(), tree());
	}
	@Test void a06_nullLeaf() throws IOException {
		var m = (Map<?,?>)tree("a", null);
		assertTrue(m.containsKey("a"));
		assertNull(m.get("a"));
	}
	@Test void a07_lastWins() throws IOException {
		assertEquals(Map.of("a", "2"), tree("a", "1", "a", "2"));
	}
	@Test void a08_conflicts() {
		assertThrows(IOException.class, () -> tree("a", "1", "a.b", "2"));
		assertThrows(IOException.class, () -> tree("a.b", "2", "a", "1"));
		assertThrows(IOException.class, () -> tree("a[0]", "1", "a.b", "2"));
		assertThrows(IOException.class, () -> tree("a.b", "1", "a[0]", "2"));
		assertThrows(IOException.class, () -> tree("", "1", "a", "2"));
		assertThrows(IOException.class, () -> tree("a[0]", "1", "a", "2"));
	}
	@Test void a09_indexGaps() throws Exception {
		// Unmentioned positions are built as empty placeholders.
		assertEquals(Map.of("a", List.of(Map.of(), "x")), tree("a[1]", "x"));
		assertEquals(Map.of("a", List.of("x", Map.of(), "y")), tree("a[0]", "x", "a[2]", "y"));
		// Several leading unmentioned positions (empty inner lists) are allowed.
		assertEquals(Map.of("a", List.of(Map.of(), Map.of(), "x")), tree("a[2]", "x"));
		// The unmentioned positions cannot outnumber the entries by more than the slack.
		assertThrows(IOException.class, () -> tree("a[999999999]", "x"));
		assertThrows(IOException.class, () -> tree("a[2000]", "x"));
	}
}
