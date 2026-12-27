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
package org.apache.juneau.console.freemarker;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.cp.*;
import org.junit.jupiter.api.*;

/**
 * The contract {@code strings} delta: only values that differ from English, only ids the page's packs own, and never
 * the JVM default language.
 */
class ConsoleStringCatalog_Test extends TestBase {

	private static final Messages ADOPTER = Messages.of(ConsoleStringCatalog_Test.class, "Adopter");

	private static SortedMap<String,String> delta(String tag, List<String> packs, List<String> prefixes) {
		return ConsoleStringCatalog.delta(tag, packs, false, prefixes, ADOPTER);
	}

	@Test void a01_deltaOnly() {
		assertEquals(Map.of("juneau.dashboard.copyLink", "Copier le lien"), delta("it", List.of("dashboard"), List.of()));
		assertEquals(Map.of(), delta("en", List.of("dashboard"), List.of()));
	}

	@Test void a02_prefixRestriction() {
		assertFalse(delta("it", List.of("dashboard"), List.of()).containsKey("juneau.charts.noData"));
		assertEquals("Pas de donn\u00e9es", delta("it", List.of("charts"), List.of()).get("juneau.charts.noData"));
		// dashboard depends on views and data: the resolved pack list carries those, and their prefixes are included.
		assertEquals("{count} ligne", delta("it", List.of("views", "data", "dashboard"), List.of()).get("juneau.views.rows.one"));
	}

	@Test void a03_adopterPrefixes() {
		assertFalse(delta("it", List.of(), List.of()).containsKey("acme.greeting"));
		assertEquals("Bonjour", delta("it", List.of(), List.of("acme.")).get("acme.greeting"));
	}

	@Test void a04_missingMarkerNeverEmitted() {
		assertFalse(delta("it", List.of("views"), List.of()).containsKey("juneau.views.bad"));
	}

	@Test void a05_juneauNamespaceReserved() {
		var e1 = assertThrows(IllegalArgumentException.class, () -> ConsoleStringCatalog.checkPrefix("juneau."));
		assertTrue(e1.getMessage().contains("juneau."), e1.getMessage());
		assertThrows(IllegalArgumentException.class, () -> ConsoleStringCatalog.checkPrefix("juneau.x."));
		assertThrows(IllegalArgumentException.class, () -> ConsoleStringCatalog.checkPrefix("acme"));
		assertEquals("acme.", ConsoleStringCatalog.checkPrefix("acme."));
	}

	@Test void a06_registryCoverage() {
		var all = new ToolkitPackRegistry().packNames();
		var known = new TreeSet<>(ConsoleStringCatalog.PACK_PREFIXES.keySet());
		known.addAll(ConsoleStringCatalog.NO_STRINGS);
		assertEquals(new TreeSet<>(all), known);
		assertFalse(ConsoleStringCatalog.PACK_PREFIXES.containsKey("badges"));
		assertFalse(ConsoleStringCatalog.PACK_PREFIXES.containsKey("strings"));
		assertEquals(Map.of(), ConsoleStringCatalog.delta("it", List.of(), false, List.of(), null));
	}

	@Test void a07_defaultLocaleTrap() {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);
			// Binding rule: an English request never sees the _de-only key.
			assertFalse(delta("en", List.of(), List.of("acme.")).containsKey("acme.deOnly"));
			// Pins current ResourceBundle behaviour for non-English adopter lookups; see gap G13.
			var it = delta("it", List.of(), List.of("acme."));
			assertEquals("Bonjour", it.get("acme.greeting"));
			assertFalse(it.containsKey("acme.deOnly"), "it has its own adopter bundle, so the German one is not consulted");
		} finally {
			Locale.setDefault(old);
		}
	}

	@Test void a08_keySetTrap() {
		assertTrue(ADOPTER.forLocale(Locale.GERMAN).keySet("juneau.views.").isEmpty(), "keySet(prefix) needs a '.' after the prefix; the catalog filters keySet() instead");
		assertEquals("Ansicht", delta("de", List.of("views"), List.of()).get("juneau.views.x"));
	}

	@Test void a09_idShape_onlyDottedLowerCamelIdsAreEmitted() {
		var out = delta("it", List.of(), List.of("acme."));
		assertEquals("Valido", out.get("acme.shape.okay9"));
		for (var bad : List.of("acme.Upper", "acme.9lead", "acme.under_score", "acme.hy-phen", "acme..empty", "acme.trail."))
			assertFalse(out.containsKey(bad), bad);
	}

	@Test void a10_idShape_lengthLimitIsInclusive() {
		var out = delta("it", List.of(), List.of("acme."));
		var atLimit = "acme." + "a".repeat(75);
		var overLimit = "acme." + "a".repeat(76);
		assertEquals(80, atLimit.length());
		assertEquals("Limite", out.get(atLimit));
		assertFalse(out.containsKey(overLimit));
	}
}
