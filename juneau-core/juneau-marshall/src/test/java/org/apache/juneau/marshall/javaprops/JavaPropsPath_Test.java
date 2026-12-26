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

class JavaPropsPath_Test {

	@Test void a01_splitSimple() throws IOException {
		assertEquals(List.of("a", "b"), JavaPropsPath.split("a.b", 100));
	}
	@Test void a02_splitIndexes() throws IOException {
		assertEquals(List.of("a", 0, "b", 12), JavaPropsPath.split("a[0].b[12]", 100));
		assertEquals(List.of(0, 1), JavaPropsPath.split("[0][1]", 100));
		assertEquals(List.of(0, "x"), JavaPropsPath.split("[0].x", 100));
	}
	@Test void a03_splitEmptyIsRoot() throws IOException {
		assertEquals(List.of(), JavaPropsPath.split("", 100));
	}
	@Test void a04_splitEscapes() throws IOException {
		assertEquals(List.of("a.b", "c[0]", "d\\e"), JavaPropsPath.split("a\\.b.c\\[0\\].d\\\\e", 100));
	}
	@Test void a05_rejectsMalformed() {
		for (var k : List.of("a..b", ".a", "a.", "a[", "a[]", "a[x]", "a[-1]", "a[1", "a[1]b", "a[1234567890]", "a\\", "a.[0]", "a[0].[1]", "a]"))
			assertThrows(IOException.class, () -> JavaPropsPath.split(k, 100), k);
	}
	@Test void a06_rejectsTooDeep() {
		assertThrows(IOException.class, () -> JavaPropsPath.split("a.b.c", 2));
		assertDoesNotThrow(() -> JavaPropsPath.split("a.b", 2));
	}
	@Test void b01_escapeName() {
		assertEquals("a\\.b\\[0\\]\\\\", JavaPropsPath.escapeName("a.b[0]\\"));
		assertEquals("plain", JavaPropsPath.escapeName("plain"));
	}
	@Test void b02_join() {
		assertEquals("a.b[0].c", JavaPropsPath.join(List.of("a", "b", 0, "c")));
		assertEquals("[0].x", JavaPropsPath.join(List.of(0, "x")));
		assertEquals("", JavaPropsPath.join(List.of()));
		assertEquals("a\\.b", JavaPropsPath.join(List.of("a.b")));
	}
	@Test void b03_joinSplitRoundTrip() throws IOException {
		var p = List.<Object>of("x.y", 3, "[z]", "\\", "");
		assertEquals(List.of("x.y", 3, "[z]", "\\"), JavaPropsPath.split(JavaPropsPath.join(p.subList(0, 4)), 100));
	}
}
