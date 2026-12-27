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

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Opt-in Chromium proof that the client string catalog works in a real browser: the French delta in the
 * {@code #juneau-page} island is applied by {@code t}, {@code tn} picks plural forms with the browser's
 * {@code Intl.PluralRules}, missing ids fall back to the call-site English, a {@code </script>}-escaped value parses, and
 * the runtime never touches {@code document.documentElement.lang} (the server owns it).
 *
 * <p>
 * The fixture is a self-contained page (no server).  Disabled unless the {@value #GATE} system property is set (the
 * module's {@code js-tests} Maven profile).
 */
@EnabledIfSystemProperty(named=StringsLocale_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class StringsLocale_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static Map<?,?> report;

	private static String resource(String path) throws IOException {
		try (var in = StringsLocale_BrowserTest.class.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private static Path fixture(Path dir) throws IOException {
		var island = "{\"locale\":\"fr\",\"strings\":{"
			+ "\"juneau.x.y\":\"Fran\\u00e7ais\","
			+ "\"juneau.x.greet\":\"Bonjour {name}\","
			+ "\"juneau.x.rows.one\":\"{count} ligne\","
			+ "\"juneau.x.rows.other\":\"{count} lignes\","
			+ "\"juneau.x.escaped\":\"a <\\/script> b\"}}";
		var html = "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"></head><body>\n"
			+ "<script type=\"application/json\" id=\"juneau-page\">" + island + "</script>\n"
			+ "<script>\n" + resource("/org/apache/juneau/console/juneau-strings.js") + "\n</script>\n"
			+ "</body></html>";
		var file = Files.createDirectories(dir.resolve("fixtures")).resolve("strings-locale.html");
		Files.write(file, html.getBytes(UTF_8));
		return file;
	}

	private static synchronized Map<?,?> report() throws Exception {
		if (report != null) return report;
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("strings-browser.cjs");
		var page = fixture(dir);

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), page.toString());
		var stdout = dir.resolve("strings-locale-stdout.json");
		var stderr = dir.resolve("strings-locale-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (!p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		report = Json.to(Files.readString(stdout), Map.class);
		return report;
	}

	private static String quietRead(Path p) {
		try {
			return Files.readString(p);
		} catch (IOException e) {
			return "<unreadable: " + e + ">";
		}
	}

	private static void same(Object expected, Map<?,?> r, String key) {
		assertEquals(expected, r.get(key), () -> key + " in " + r);
	}

	@Test void a01_runtimeLoadsWithoutPageErrors() throws Exception {
		var r = report();
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
		same(Boolean.TRUE, r, "present");
		same("fr", r, "locale");
		same(Boolean.FALSE, r, "isDefault");
	}

	@Test void a02_translatedAndParameterised() throws Exception {
		var r = report();
		same("Fran\u00e7ais", r, "translated");
		same("Bonjour Zoe", r, "param");
	}

	@Test void a03_pluralsUseIntlPluralRules() throws Exception {
		var r = report();
		same("one,other", r, "categories");
		same("1 ligne", r, "one");
		same("2 lignes", r, "other");
	}

	@Test void a04_missingIdsFallBackToEnglish() throws Exception {
		var r = report();
		same("English only", r, "missing");
		same("1 thing", r, "missingPlural");
	}

	@Test void a05_scriptCloseEscapedValueParses() throws Exception {
		same("a </script> b", report(), "escaped");
	}

	@Test void a06_runtimeLeavesDocumentLangAlone() throws Exception {
		same("en", report(), "lang");
	}
}
