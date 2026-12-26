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

import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Footer totals in headless Chromium: real jQuery, DataTables and the shipped scripts.  A client table totals the rows
 * it holds, per page and over the filter; a server table sends the totals request with the first draw and a changed
 * filter, and shows what the response carries.  The prober ({@code table-footer-browser.cjs}) prints what it saw; every
 * assertion is here.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=TableFooter_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests`")
class TableFooter_BrowserTest {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("table-footer-browser.cjs");
		var nodeModules = dir.resolve("node_modules");
		var html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "\n"
			+ resource(ViewsMixin.CONFIG_CSS_RESOURCE) + "\n</style></head><body>\n"
			+ "<table id=\"t1\"></table>\n"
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
		var fixture = Files.createDirectories(dir.resolve("fixtures")).resolve("table-footer.html");
		Files.write(fixture, html.getBytes(UTF_8));

		var stdout = dir.resolve("table-footer-stdout.json");
		var stderr = dir.resolve("table-footer-stderr.txt");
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

	@Test void a01_noScriptErrors() {
		assertEquals(List.of(), report.get("errors"), report::toString);
	}

	@Test void a02_clientTotalsPerPageAndOverTheFilter() {
		// Page 1 holds ids 1..10 (sum 55); all 20 rows sum to 210.
		assertEquals("55", ((List<?>)report.get("clientPage1")).get(2), report::toString);
		assertEquals("210", ((List<?>)report.get("clientAll1")).get(2), report::toString);
		assertEquals("Total (this page)", ((List<?>)report.get("clientPage1")).get(0), report::toString);
		assertEquals("Total (all matching rows)", ((List<?>)report.get("clientAll1")).get(0), report::toString);
		// Page 2 holds ids 11..20 (sum 155).
		assertEquals("155", ((List<?>)report.get("clientPage2")).get(2), report::toString);
	}

	@Test void a03_clientTotalFollowsTheFilter() {
		// The even rows are ids 2,4,...,20: sum 110.
		assertEquals("110", ((List<?>)report.get("clientAllEven")).get(2), report::toString);
		assertEquals("Total updated.", report.get("clientAnnounced"), report::toString);
	}

	@Test void a04_everyTotalCellHasAHiddenName() {
		var names = (List<?>)report.get("clientNames");
		assertEquals(4, names.size(), report::toString);
		assertTrue(names.stream().allMatch(n -> n.toString().startsWith("Total")), report::toString);
	}

	@Test void a05_footerIsNotInsideTheBody() {
		assertEquals(0, ((Number)report.get("footInTbody")).intValue(), report::toString);
	}

	@Test void a06_serverFirstRequestAsksForTotalsAndShowsTheResponse() {
		var juneau = (Map<?,?>)report.get("serverFirstRequest");
		assertNotNull(juneau, report::toString);
		assertEquals(List.of(Map.of("column", "qty", "fn", "sum"), Map.of("column", "price", "fn", "avg")), juneau.get("aggregates"), report::toString);
		assertEquals("210", ((List<?>)report.get("serverAll1")).get(2), report::toString);
	}

	@Test void a07_pageDrawKeepsTheTotalsAndDoesNotAskAgain() {
		assertNull(report.get("serverPageRequest"), report::toString);
		assertEquals("210", ((List<?>)report.get("serverAll2")).get(2), report::toString);
	}
}
