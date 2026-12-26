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
import java.util.stream.*;

import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Copy as TSV or Markdown and client CSV download in headless Chromium: real jQuery, DataTables and the shipped
 * scripts, real ribbon buttons, a real clipboard on a secure origin and the textarea fallback on a plain one.  The
 * prober ({@code copy-browser.cjs}) prints what it saw; every assertion is here.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=Copy_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests`")
class Copy_BrowserTest {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static final String HEADER = "Id\tName\tNote";

	private static Map<?,?> report;

	private static String resource(String path) throws IOException {
		try (var in = ViewsMixin.class.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private static String script(String body) {
		return "<script>\n" + body + "\n</script>\n";
	}

	@BeforeAll
	static void probe() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("copy-browser.cjs");
		var nodeModules = dir.resolve("node_modules");
		var html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "\n"
			+ resource(ViewsMixin.CONFIG_CSS_RESOURCE) + "\n</style></head><body>\n"
			+ "<table id=\"t1\" data-juneau-select=\"1\" data-juneau-row-id-field=\"id\"></table>\n"
			+ script(Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js")))
			+ script(Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js")))
			+ script(resource(ViewsMixin.DATATABLES_JS_RESOURCE))
			+ script(resource(ViewsMixin.BUS_JS_RESOURCE))
			+ script(resource(ViewsMixin.RENDERS_JS_RESOURCE))
			+ script(resource(ViewsMixin.VIEWS_JS_RESOURCE))
			+ script(resource(ViewsMixin.URLSTATE_JS_RESOURCE))
			+ script(resource(ViewsMixin.SEARCH_JS_RESOURCE))
			+ script(resource(ViewsMixin.PAGESTATE_JS_RESOURCE))
			+ script(resource(ViewsMixin.CONFIG_JS_RESOURCE))
			+ script(resource(ViewsMixin.RIBBON_JS_RESOURCE))
			+ "</body></html>";
		var fixture = Files.createDirectories(dir.resolve("fixtures")).resolve("copy.html");
		Files.write(fixture, html.getBytes(UTF_8));

		var stdout = dir.resolve("copy-stdout.json");
		var stderr = dir.resolve("copy-stderr.txt");
		var pb = new ProcessBuilder(List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString()))
			.redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));
		var p = pb.start();
		if (! p.waitFor(4, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 4m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		report = Json.to(Files.readString(stdout), Map.class);
	}

	private static String quietRead(Path p) {
		try {
			return Files.readString(p);
		} catch (IOException e) {
			return "<unreadable: " + e + ">";
		}
	}

	private static String str(String key) {
		return String.valueOf(report.get(key));
	}

	private static List<String> lines(String key) {
		return List.of(str(key).split("\n", -1));
	}

	@Test void a01_noScriptErrors() {
		assertEquals(List.of(), report.get("errors"), report::toString);
	}

	@Test void a02_tsvCopiesEveryFilteredRowWithGuardedCells() {
		var l = lines("tsvClip");
		assertEquals(HEADER, l.get(0), report::toString);
		assertEquals(21, l.size(), report::toString);
		assertEquals("3\tRow 3\t'=1+1|x", l.get(3), report::toString);
		assertEquals("4\tRow 4\ta,b", l.get(4), report::toString);
		assertEquals("Copied 20 rows as TSV.", str("tsvToast"));
	}

	@Test void a03_markdownEscapesPipesAndHasASeparator() {
		var l = lines("mdClip");
		assertEquals("| Id | Name | Note |", l.get(0), report::toString);
		assertTrue(l.get(1).startsWith("| ---"), report::toString);
		assertTrue(l.stream().anyMatch(x -> x.contains("\\|")), report::toString);
		assertEquals("Copied 20 rows as Markdown.", str("mdToast"));
	}

	@Test void a04_selectionAcrossPagesWinsAndTheButtonsSayHowManyAreSelected() {
		assertEquals(List.of("1\tRow 1\tn1", "2\tRow 2\tn2", "12\tRow 12\tn12"), lines("selClip").subList(1, 4), report::toString);
		assertEquals(4, lines("selClip").size(), report::toString);
		assertEquals("Copied 3 rows as TSV.", str("selToast"));
		assertEquals(report.get("labelsBefore"), report.get("labelsSelected"), report::toString);
		assertEquals("Copy as TSV (3 selected rows)", str("ariaSelected"));
	}

	@Test void a05_ctrlCCopiesRowsOnTheTableButNotInTheSearchBox() {
		assertTrue(str("keyClip").startsWith(HEADER), report::toString);
		assertEquals("abc", str("searchClip"), report::toString);
	}

	@Test void a05b_ctrlCOutsideTheTableIsLeftToTheBrowser() {
		assertEquals("sentinel", str("outsideClip"), report::toString);
		assertEquals("null", str("outsideToast"), report::toString);
	}

	@Test void a05c_aClipboardThatThrowsFallsBackToTheTextarea() {
		assertEquals("Copied 1 row as TSV.", str("throwToast"), report::toString);
		assertEquals(List.of("TEXTAREA"), report.get("throwFallback"), report::toString);
	}

	@Test void a06_csvDownloadHasNoBomUsesCrlfAndGuardsCells() {
		var csvName = str("csvName");
		// Suffix check on a fixed-length tail: a leading ".+" before the date stamp would backtrack super-linearly.
		var suffixLength = "-yyyyMMdd-HHmm.csv".length();
		assertTrue(csvName.length() > suffixLength && csvName.substring(csvName.length() - suffixLength).matches("-\\d{8}-\\d{4}\\.csv"), report::toString);
		assertNotEquals("[239, 187, 191]", String.valueOf(report.get("csvFirstBytes")), report::toString);
		var csv = str("csvText");
		assertTrue(csv.startsWith("Id,Name,Note\r\n"), report::toString);
		assertTrue(csv.endsWith("\r\n"), report::toString);
		assertEquals("Downloaded 3 rows as CSV.", str("csvToast"));
	}

	@Test void a07_hiddenColumnsAreLeftOut() {
		assertEquals("Id\tName", lines("hiddenClip").get(0), report::toString);
	}

	@Test void a08_ghostedRowsAreLeftOut() {
		assertTrue(str("ghostClass").contains("juneau-row-removed"), report::toString);
		assertEquals(20, lines("ghostClip").size(), report::toString);
		assertFalse(lines("ghostClip").stream().anyMatch(x -> x.startsWith("2\t")), report::toString);
		assertEquals("Copied 19 rows as TSV.", str("ghostToast"));
	}

	@Test void a09_copyMaxRowsTruncatesAndSaysSo() {
		assertEquals("Copied first 5 of 20 rows.", str("maxToast"));
		assertEquals(6, lines("maxClip").size(), report::toString);
	}

	@Test void a10_plainOriginFallsBackToTheOffscreenTextarea() {
		assertFalse((Boolean)report.get("plainSecure"), report::toString);
		var f = (List<?>)report.get("plainFallback");
		assertEquals(1, f.size(), report::toString);
		var first = (Map<?,?>)f.get(0);
		assertEquals("TEXTAREA", first.get("tag"), report::toString);
		assertTrue(String.valueOf(first.get("value")).startsWith(HEADER), report::toString);
		assertEquals("Copied 20 rows as TSV.", str("plainToast"));
		assertEquals(0, ((Number)report.get("plainTextareasLeft")).intValue(), report::toString);
	}

	@Test void a11_noButtonsJszipOrPdfmakeIsRequested() {
		for (var u : (List<?>)report.get("requestUrls"))
			assertFalse(Stream.of("buttons", "jszip", "pdfmake").anyMatch(String.valueOf(u).toLowerCase(Locale.ROOT)::contains), () -> u + " in " + report);
	}

	@Test void a12_focusStaysOnTheButtonAndTheResultIsAnnounced() {
		assertEquals("tsv", report.get("focusAfterClick"), report::toString);
		assertEquals("Copied 20 rows as TSV.", str("announced"));
	}
}
