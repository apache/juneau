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
package org.apache.juneau.petstore.console;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * The English and French petstore bundles stay in step: a key in the English bundle has a French value, and a French
 * key is one the console, a petstore page or a test actually looks up.
 *
 * <p>
 * Every label the CRM pages show is a bundle key, so the English bundle carries the text and the French bundle
 * translates it.  The one exception is {@code petstore.greeting}, which only French defines.
 */
class PetstoreBundleParity_Test extends TestBase {

	private static final String BASE = "/org/apache/juneau/petstore/console/PetstoreConsoleResource.properties";
	private static final String FRENCH = "/org/apache/juneau/petstore/console/PetstoreConsoleResource_fr.properties";
	private static final String GREETING = "petstore.greeting";

	private static Properties load(String resource) throws IOException {
		var p = new Properties();
		try (var in = PetstoreBundleParity_Test.class.getResourceAsStream(resource)) {
			assertNotNull(in, "Missing bundle " + resource);
			p.load(new InputStreamReader(in, StandardCharsets.ISO_8859_1));
		}
		return p;
	}

	/** The module directory, found from where this class was loaded (target/test-classes), not from the working directory. */
	private static Path moduleDir() throws Exception {
		var dir = Path.of(PetstoreBundleParity_Test.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		return dir.getParent().getParent();
	}

	/** The main sources of the module: the pages, resources and templates that look the keys up. */
	private static String sources() throws Exception {
		var sb = new StringBuilder();
		try (var files = Files.walk(moduleDir().resolve("src/main"))) {
			for (var f : files.filter(Files::isRegularFile).filter(f -> isSource(f.toString())).toList())
				sb.append(Files.readString(f, StandardCharsets.UTF_8)).append('\n');
		}
		return sb.toString();
	}

	private static final String[] CONVENTION_MARKERS = {".col.", ".preset.", ".action."};

	private static boolean isSource(String name) {
		return name.endsWith(".java") || name.endsWith(".js") || name.endsWith(".ftlh");
	}

	/** Splits a convention key at its last marker into the table prefix and the segment, or returns {@code null}. */
	private static String[] splitConventionKey(String key) {
		var at = -1;
		var len = 0;
		for (var marker : CONVENTION_MARKERS) {
			var i = key.lastIndexOf(marker);
			if (i > at) {
				at = i;
				len = marker.length();
			}
		}
		if (at < 1 || at + len >= key.length())
			return null;
		return new String[] { key.substring(0, at), key.substring(at + len) };
	}

	/**
	 * Whether the page sources look a bundle key up.
	 *
	 * <p>
	 * A key is live when its quoted text, or its quoted prefix up to the last dot, appears in the sources.  A
	 * convention key ({@code <prefix>.col.<seg>}, {@code .preset.} or {@code .action.}) is also live when the sources
	 * contain the quoted table prefix and the quoted segment, because a table passes the prefix once and each element
	 * its id or label key.
	 */
	static boolean isLive(String key, String src) {
		var prefix = key.substring(0, key.lastIndexOf('.') + 1);
		if (src.contains("\"" + key + "\"") || src.contains("\"" + prefix + "\""))
			return true;
		var parts = splitConventionKey(key);
		return parts != null && src.contains("\"" + parts[0] + "\"") && src.contains("\"" + parts[1] + "\"");
	}

	@Test void a02b_conventionKeyAccepted() {
		var src = "labels(l, \"petstore.contacts\") column(\"firstName\") x.labelKey(\"lastContacted\")";
		assertTrue(isLive("petstore.contacts.col.firstName", src));
		assertTrue(isLive("petstore.contacts.col.lastContacted", src));
		assertFalse(isLive("petstore.contacts.col.unusedThing", src));
		assertFalse(isLive("petstore.other.col.firstName", src));
	}

	@Test void a01_everyBaseKeyHasFrench() throws IOException {
		var base = load(BASE);
		var fr = load(FRENCH);
		assertFalse(base.isEmpty(), "The English bundle carries the CRM labels");
		var missing = base.stringPropertyNames().stream().filter(k -> fr.getProperty(k, "").isBlank()).sorted().toList();
		assertTrue(missing.isEmpty(), "Base keys with no French value: " + missing);
	}

	@Test void a02_noOrphanKeys() throws Exception {
		var base = load(BASE);
		var fr = load(FRENCH);
		var console = ResourceBundle.getBundle("org.apache.juneau.console.Console", Locale.ROOT);
		var src = sources();
		var keys = new TreeSet<String>(base.stringPropertyNames());
		keys.addAll(fr.stringPropertyNames());
		var orphans = new ArrayList<String>();
		for (var key : keys) {
			var known = GREETING.equals(key) || key.startsWith("juneau.") && console.containsKey(key) || isLive(key, src);
			if (! known)
				orphans.add(key);
		}
		assertTrue(orphans.isEmpty(), "Bundle keys that no page, template or console string looks up: " + orphans);
	}

	@Test void a03_frenchValuesAreNotBlank() throws IOException {
		var fr = load(FRENCH);
		var blank = fr.stringPropertyNames().stream().filter(k -> fr.getProperty(k).isBlank()).sorted().toList();
		assertTrue(blank.isEmpty(), "French keys with a blank value: " + blank);
	}
}
