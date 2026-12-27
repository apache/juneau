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
package org.apache.juneau.console.views;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * The client string runtime {@code juneau-strings.js} without a browser: English fallbacks, substitution and brace
 * escapes, catalog lookup, plurals, lazy island reading and number formatting.  Runs when node is on PATH.
 */
class ConsoleStrings_Test extends TestBase {

	private static final String STRINGS_JS = "/org/apache/juneau/console/juneau-strings.js";

	private static Map<?,?> part(String key) {
		var r = NodeHarness.report("strings.cjs", STRINGS_JS);
		assumeTrue(r != null, "node (or strings.cjs) not available - JS layer skipped");
		var s = (Map<?,?>)r.get(key);
		assertNotNull(s, () -> "section '" + key + "' missing from the harness output");
		assertNull(s.get("crash"), () -> "section '" + key + "' crashed: " + s.get("crash"));
		return s;
	}

	@Test void a01_fallbackAndSubstitution() {
		var m = part("fallback");
		assertEquals("Copy link", m.get("plain"));
		assertEquals("Sort Name", m.get("param"));
		assertEquals("{Name}", m.get("escapes"));
		assertEquals("Hi {who}", m.get("unknownParam"));
		assertEquals("[acme.x.y]", m.get("noFallback"));
		assertEquals(1, ((Number)m.get("warnCount")).intValue());
	}

	@Test void a02_catalog() {
		var m = part("catalog");
		assertEquals("Copier le lien", m.get("t"));
		assertEquals("Trier Nom", m.get("param"));
		assertEquals("fr-CA", m.get("locale"));
		assertEquals("Copy link", m.get("missingFallsBack"));
		assertEquals("Copy link", m.get("braceBangMarkerIgnored"));
	}

	@Test void a03_plurals() {
		var m = part("plurals");
		assertEquals("1 row", m.get("enOne"));
		assertEquals("5 rows", m.get("enOther"));
		assertEquals("1 row", m.get("enObjectFallbackOne"));
		assertEquals("2 rows", m.get("enStringFallbackOther"));
		assertEquals("2 \u0441\u0442\u0440\u043e\u043a\u0438", m.get("ruFew"));
		assertEquals("5 \u0441\u0442\u0440\u043e\u043a", m.get("ruMany"));
	}

	@Test void a04_island() {
		var m = part("island");
		assertEquals("Bonjour Zoe", m.get("t"));
		assertEquals("fr", m.get("locale"));
		assertEquals("en", m.get("noIslandLocale"));
	}

	@Test void a05_numbers() {
		var m = part("numbers");
		assertEquals("1,234 rows", m.get("runtimeEn"));
		assertEquals("1,234 rows", m.get("shimNoCatalog"));
		assertEquals("Row 7", m.get("smallNumberUnchanged"));
	}

	@Test void a06_installOrder() {
		var m = part("order");
		assertEquals("Copier le lien", m.get("afterInstall"));
		assertEquals("Copy link", m.get("firstCallFreezesEmpty"));
		assertEquals("Copier le lien", m.get("afterLateInstall"));
	}
}
