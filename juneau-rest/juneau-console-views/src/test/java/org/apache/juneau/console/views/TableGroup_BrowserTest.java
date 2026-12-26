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
 * Row grouping in headless Chromium: real jQuery, DataTables and the shipped scripts.  A client table draws one header
 * per group run and collapses a group from its toggle; a server table sends the group columns as a fixed sort and asks
 * for the group summaries.  The prober ({@code table-group-browser.cjs}) prints what it saw; every assertion is here.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=TableGroup_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests`")
class TableGroup_BrowserTest {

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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("table-group-browser.cjs");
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
		var fixture = Files.createDirectories(dir.resolve("fixtures")).resolve("table-group.html");
		Files.write(fixture, html.getBytes(UTF_8));

		var stdout = dir.resolve("table-group-stdout.json");
		var stderr = dir.resolve("table-group-stderr.txt");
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

	@Test void a02_clientDrawsOneHeaderPerGroup() {
		var headers = (List<?>)report.get("clientHeaders");
		assertEquals(3, headers.size(), report::toString);
		assertEquals(12, ((Number)report.get("clientVisibleRows")).intValue(), report::toString);
		assertEquals(List.of("true", "true", "true"), report.get("clientExpanded"), report::toString);
	}

	@Test void a03_collapsingHidesTheGroupRowsAndKeepsFocus() {
		assertEquals(List.of("false", "true", "true"), report.get("clientCollapsedExpanded"), report::toString);
		assertEquals(8, ((Number)report.get("clientCollapsedVisibleRows")).intValue(), report::toString);
		assertEquals(Boolean.TRUE, report.get("clientFocusKept"), report::toString);
	}

	@Test void a04_serverReceivesTheGroupColumnAsAFixedSort() {
		var order = (List<?>)report.get("serverFirstOrder");
		assertNotNull(order, report::toString);
		assertFalse(order.isEmpty(), report::toString);
		assertEquals("2", String.valueOf(((Map<?,?>)order.get(0)).get("column")), report::toString);
	}

	@Test void a05_serverAsksForGroupsAndShowsTheAnswer() {
		var groups = (Map<?,?>)report.get("serverFirstGroups");
		assertNotNull(groups, report::toString);
		assertEquals(List.of("region"), groups.get("by"), report::toString);
		assertEquals(3, ((List<?>)report.get("serverHeaders")).size(), report::toString);
	}
}
