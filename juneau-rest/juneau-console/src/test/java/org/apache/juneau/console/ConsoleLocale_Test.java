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
package org.apache.juneau.console;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Header-to-tag resolution: absent or unusable headers resolve to {@code en}, never the JVM default.
 */
class ConsoleLocale_Test extends TestBase {

	@Test void a01_resolveHeader() {
		assertEquals("en", ConsoleLocale.resolve((String)null));
		assertEquals("en", ConsoleLocale.resolve(""));
		assertEquals("en", ConsoleLocale.resolve("*"));
		assertEquals("en", ConsoleLocale.resolve("und"));
		assertEquals("en-US", ConsoleLocale.resolve("en-US,en;q=0.9"));
		assertEquals("fr-CA", ConsoleLocale.resolve("fr-CA, fr;q=0.8, en;q=0.5"));
		assertEquals("fr", ConsoleLocale.resolve("en;q=0.2, fr;q=0.9"));
		assertEquals("zh-Hans-CN", ConsoleLocale.resolve("zh-Hans-CN"));
		assertEquals("en", ConsoleLocale.resolve("fr;q=0"));
	}

	@Test void a02_neverTheJvmDefault() {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);
			assertEquals("en", ConsoleLocale.resolve((String)null));
			assertEquals("en", ConsoleLocale.resolve("<script>alert(1)</script>"));
		} finally {
			Locale.setDefault(old);
		}
	}

	@Test void a03_hostileHeaders() {
		for (var h : List.of("<script>", "en;q=abc", "xx-@@", "e", "abcdefghi", "en-", "en_US", "x-private", "a".repeat(10_000), "en-US,".repeat(5_000)))
			assertTrue(ConsoleLocale.isValidTag(ConsoleLocale.resolve(h)), h.length() > 40 ? "long header" : h);
		assertEquals("en", ConsoleLocale.resolve("<script>"));
		assertEquals("en", ConsoleLocale.resolve("abcdefghi"));
		assertEquals("en", ConsoleLocale.resolve("a".repeat(10_000)));
	}

	@Test void a04_schemaPatternAgrees() {
		for (var s : List.of("en", "fr", "fr-CA", "zh-Hans-CN", "es-419"))
			assertTrue(ConsoleLocale.isValidTag(s), s);
		for (var s : List.of("", "e", "<x>", "en_US", "abcdefghi", "en-"))
			assertFalse(ConsoleLocale.isValidTag(s), s);
	}

	@Test void a05_adopterLookupLocale() {
		assertEquals(Locale.ROOT, ConsoleLocale.bundleLocale("en"));
		assertEquals(Locale.forLanguageTag("fr-CA"), ConsoleLocale.bundleLocale("fr-CA"));
	}
}
