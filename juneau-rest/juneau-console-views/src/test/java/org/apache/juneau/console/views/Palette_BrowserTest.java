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
 * Runs the REAL served {@code juneau-views.js} in a real headless browser and asserts the command palette as a user
 * and assistive technology meet it: the dialog and combobox semantics, the keyboard model, the debounced and
 * abortable records fetch, stale-response handling, failure and empty states, recents, the live region and the two
 * global shortcuts.  The fetch and the navigation are fakes, so no server is involved.
 *
 * <h2 class='section'>Off by default:</h2>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.  It derives its prober ({@code palette-browser.cjs}) from that profile's
 * {@code juneau.jsTests.harness} directory.
 */
@EnabledIfSystemProperty(named=Palette_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
@SuppressWarnings({
	"unchecked" // Browser report values are cast to Map<String,Object>
})
class Palette_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static Map<?,?> report;

	private static final String PAGE = "{\"header\":{\"search\":{\"endpoint\":\"/console/search\",\"minChars\":2,\"limit\":5}},"
		+ "\"nav\":[{\"id\":\"sales\",\"label\":\"Sales\",\"children\":[{\"id\":\"deals\",\"label\":\"Deals\",\"href\":\"/deals\"},"
		+ "{\"id\":\"accounts\",\"label\":\"Accounts\",\"href\":\"/accounts\"}]},{\"id\":\"home\",\"label\":\"Home\",\"href\":\"/\"}]}";

	private static String resource(String path) throws IOException {
		try (var in = ViewsMixin.class.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@BeforeAll
	static void probe() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("palette-browser.cjs");

		var fixture = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>\n"
			+ "<script id=\"juneau-page\" type=\"application/json\">" + PAGE + "</script>\n"
			+ "<style>:root{--jc-focus:#0057d8;--jc-card-bg:#eee;--jc-surface:#fff;--jc-text-muted:#555;--jc-popover-border:#999;"
			+ "--jc-space-1:2px;--jc-space-2:4px;--jc-space-3:8px;--jc-chrome-font-size-1:12px;--jc-chrome-font-size-2:14px;"
			+ "--jc-chrome-control-radius:4px;--jc-chrome-glyph-size:16px}\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "</style>\n"
			+ "<button id=\"trigger\" type=\"button\">Search</button><input id=\"field\" type=\"text\">\n"
			+ "<button class=\"juneau-view-ribbon-btn\" data-juneau-ribbon-id=\"refresh\" type=\"button\" aria-label=\"Refresh\" "
			+ "onclick=\"window.__refreshClicks=(window.__refreshClicks||0)+1\">Refresh</button>\n"
			+ "<script>\n" + resource(ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script></body></html>";
		var fixtureFile = Files.createDirectories(dir.resolve("fixtures")).resolve("palette.html");
		Files.write(fixtureFile, fixture.getBytes(UTF_8));

		report = Json.to(run(dir, harness, fixtureFile), Map.class);
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private static String run(Path dir, Path harness, Path fixture) throws Exception {
		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString());
		var stdout = dir.resolve("palette-stdout.json");
		var stderr = dir.resolve("palette-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (!p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		return Files.readString(stdout);
	}

	private static String quietRead(Path p) {
		try {
			return Files.readString(p);
		} catch (IOException e) {
			return "<unreadable: " + e + ">";
		}
	}

	private static Map<String,Object> sub(String key) {
		return (Map<String,Object>) report.get(key);
	}

	@Test void a01_loadedWithoutConsoleErrors() {
		assertEquals(Boolean.TRUE, report.get("hasInit"), () -> report.toString());
		assertEquals(Boolean.TRUE, report.get("hasPalette"), () -> report.toString());
		assertEquals(List.of(), report.get("jsFailures"), () -> "the runtime logged errors: " + report.get("jsFailures"));
	}

	@Test void b01_dialogAndComboboxSemantics() {
		assertEquals(Boolean.TRUE, report.get("openReturn"));
		assertEquals(Boolean.FALSE, report.get("openAgain"));
		assertEquals(false, report.get("clearWhenEmpty"));
		var d = sub("dialog");
		assertEquals(true, d.get("rendered"));
		assertEquals("dialog", d.get("role"));
		assertEquals("true", d.get("modal"));
		assertEquals("Search and commands", d.get("name"));
		assertEquals("combobox", d.get("comboRole"));
		assertEquals("true", d.get("expanded"));
		assertEquals("list", d.get("autocomplete"));
		assertEquals("listbox", d.get("controlsRole"));
		assertEquals("Search and commands", d.get("inputName"));
		assertEquals(true, d.get("focusIsInput"));
		assertEquals("polite", d.get("liveRole"));
		assertEquals(List.of("ltr", "ltr", "ltr"), d.get("kbdDir"));
		assertEquals(1, ((Number)d.get("backdropCount")).intValue());
	}

	@Test void b02_emptyQueryListsGoToWithOneActiveOption() {
		var e = sub("empty");
		assertEquals(List.of("Go to"), e.get("groups"));
		assertEquals(List.of("Deals", "Accounts", "Home"), e.get("titles"));
		assertEquals(true, e.get("uniqueIds"));
		assertEquals(1, ((Number)e.get("selected")).intValue());
		assertEquals(0, ((Number)e.get("active")).intValue());
		assertEquals(true, e.get("activeDescendant"));
		assertEquals(true, e.get("noFetch"));
		assertNotEquals("none", sub("activeStyle").get("outlineStyle"));
	}

	@Test void c01_keyboardModelWrapsAndKeepsOneSelected() {
		var k = sub("keys");
		assertEquals(3, ((Number)k.get("n")).intValue());
		assertEquals(1, ((Number)k.get("down1")).intValue());
		assertEquals(2, ((Number)k.get("wrapUp")).intValue());
		assertEquals(0, ((Number)k.get("wrapDown")).intValue());
		assertEquals(2, ((Number)k.get("end")).intValue());
		assertEquals(0, ((Number)k.get("home")).intValue());
		assertEquals(1, ((Number)k.get("selected")).intValue());
		var h = sub("hover");
		assertEquals(1, ((Number)h.get("active")).intValue());
		assertEquals(0, ((Number)h.get("navigated")).intValue());
		assertEquals(true, h.get("stillOpen"));
		assertEquals(true, sub("tabTrapped").get("prevented"));
		assertEquals(true, sub("tabTrapped").get("focusStays"));
	}

	@Test void d01_typingDebouncesToOneRequest() {
		var d = sub("debounce");
		assertEquals(0, ((Number)d.get("belowMin")).intValue());
		assertEquals(0, ((Number)d.get("beforeDebounce")).intValue());
		assertEquals(1, ((Number)d.get("afterDebounce")).intValue());
		assertEquals("/console/search?q=acm&limit=5", d.get("url"));
		assertTrue(((List<?>)report.get("searching")).contains("Searching\u2026"));
	}

	@Test void d02_resultsGroupAndAnnounce() {
		var r = sub("results");
		assertEquals(List.of("Accounts", "Deals"), r.get("groups"));
		assertEquals(List.of("Acme Corp", "Acme West", "Acme renewal"), r.get("titles"));
		assertEquals(0, ((Number)r.get("active")).intValue());
		assertEquals(true, r.get("clearVisible"));
		assertTrue(((List<?>)r.get("notes")).contains("More in Accounts"), r::toString);
		assertEquals("3 results", report.get("live"));
	}

	@Test void e01_staleResponseIsDiscardedAndOlderRequestAborted() {
		var s = sub("stale");
		assertEquals(2, ((Number)s.get("count")).intValue());
		assertEquals(true, s.get("firstAborted"));
		assertEquals(List.of("abc new"), s.get("titles"));
	}

	@Test void e02_failureAndEmptyStates() {
		assertTrue(((List<?>)sub("failure").get("notes")).contains("Search is unavailable"));
		assertEquals(List.of(), sub("failure").get("titles"));
		assertEquals(List.of("No results"), sub("noResults").get("notes"));
		assertEquals(false, sub("noResults").get("activeDescendant"));
		assertEquals("No results", report.get("noResultsLive"));
	}

	@Test void f01_clearResetsAndKeepsFocus() {
		var c = sub("cleared");
		assertEquals("", c.get("value"));
		assertEquals(List.of("Go to"), c.get("groups"));
		assertEquals(true, c.get("focusIsInput"));
	}

	@Test void g01_localGroupsAndEnterNavigates() {
		var l = sub("local");
		assertEquals("Go to", ((List<?>)l.get("groups")).get(0));
		assertTrue(((List<?>)l.get("titles")).contains("Deals"));
		var e = sub("enter");
		assertEquals(List.of("/deals"), e.get("navigated"));
		assertEquals(true, e.get("closed"));
		assertEquals(0, ((Number)e.get("backdrops")).intValue());
	}

	@Test void g02_actionRowRunsTheRibbonButton() {
		var a = sub("action");
		assertEquals(List.of("Actions"), a.get("groups"));
		assertEquals(List.of("Refresh"), a.get("titles"));
		assertEquals(1, ((Number)a.get("clicked")).intValue());
		assertEquals(true, a.get("closed"));
	}

	@Test void h01_recentsAndEscape() {
		var r = sub("recent");
		assertEquals(List.of("Recent"), r.get("groups"));
		assertEquals(List.of("Deals"), r.get("titles"));
		assertEquals(true, r.get("stored"));
		assertEquals(true, sub("escape").get("closed"));
		assertEquals(true, sub("escape").get("focusBack"));
	}

	@Test void i01_registeredCommandHonoursItsGate() {
		var c = sub("command");
		assertEquals(List.of(), c.get("hidden"));
		assertEquals(List.of("Run custom thing"), c.get("shown"));
		assertEquals(1, ((Number)c.get("ran")).intValue());
	}

	@Test void j01_globalShortcuts() {
		var m = sub("modK");
		assertEquals(true, m.get("prevented"));
		assertEquals(true, m.get("opened"));
		assertEquals(true, m.get("toggledClosed"));
		var s = sub("slash");
		assertEquals(false, s.get("slashInField"));
		assertEquals(true, s.get("opens"));
		assertEquals(true, s.get("prevented"));
		assertEquals(true, sub("lightDismiss").get("closed"));
	}

	@Test void k01_unsafeHitsAreDropped() {
		assertEquals(List.of("ok"), sub("unsafe").get("titles"));
	}
}
