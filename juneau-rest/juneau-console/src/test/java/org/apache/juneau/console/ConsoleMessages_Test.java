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
 * The bundled string loader: English root bundle, and no fallback to the JVM default locale.
 */
class ConsoleMessages_Test extends TestBase {

	private static final String PROBE = "org.apache.juneau.console.ConsoleProbe";

	@Test void a01_bundledEnglish() {
		assertEquals("Copy link", ConsoleMessages.bundled(Locale.ENGLISH).getString("juneau.dashboard.copyLink"));
		assertEquals("Copy link", ConsoleMessages.bundled(Locale.ROOT).getString("juneau.dashboard.copyLink"));
	}

	/** Fails if the no-fallback Control is dropped or becomes a no-op. */
	@Test void a02_requestedLanguageNeverFallsBackToJvmDefault() {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);

			// Control for the scenario: with a plain getBundle, a French request on a German JVM does see the _de-only key.
			var plain = ResourceBundle.getBundle(PROBE, Locale.FRENCH, ConsoleMessages.class.getClassLoader());
			assertTrue(plain.containsKey("probe.deOnly"), "scenario is vacuous: plain getBundle did not fall back to the JVM default");

			var fr = ConsoleMessages.load(PROBE, Locale.FRENCH);
			assertFalse(fr.containsKey("probe.deOnly"), "French request must not see the German JVM-default bundle");
			assertEquals("Root", fr.getString("probe.root"));

			var de = ConsoleMessages.load(PROBE, Locale.GERMAN);
			assertTrue(de.containsKey("probe.deOnly"));
			assertEquals("Wurzel", de.getString("probe.root"));
		} finally {
			Locale.setDefault(old);
		}
	}

	@Test void a03_bundledConsoleAlsoIgnoresJvmDefault() {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);
			assertEquals("Copy link", ConsoleMessages.bundled(Locale.ITALIAN).getString("juneau.dashboard.copyLink"));
		} finally {
			Locale.setDefault(old);
		}
	}

	@Test void a04_keySetAndContainsKey() {
		var m = ConsoleMessages.bundled(Locale.ROOT);
		assertTrue(m.containsKey("juneau.dashboard.copyLink"));
		assertTrue(m.keySet().contains("juneau.dashboard.copyLink"));
		assertFalse(m.containsKey("juneau.nope.nope"));
	}
}
