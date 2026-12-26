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
import static org.apache.juneau.bct.BctAssertions.*;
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
 * The real-browser canary for multi-column sorting: real DataTables 2.1.8, the shipped stylesheet and the views
 * runtime.  {@code grid-keyboard-browser.cjs} drives it with headless Chromium, using real Shift+click and Shift+Enter /
 * Shift+Space.
 *
 * <h5 class='section'>Off by default:</h5>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=GridKeyboard_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -pl juneau-rest/juneau-console-views -am test`")
class GridKeyboard_BrowserTest extends TestBase {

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

	@BeforeAll
	static void probe() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("grid-keyboard-browser.cjs");
		var nodeModules = dir.resolve("node_modules");
		var fixture = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "\n</style></head><body>\n"
			+ "<button id=\"before\">before</button><div id=\"host\"></div><button id=\"after\">after</button>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js")) + "\n</script>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js")) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.GRID_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.URLSTATE_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n"
			+ "window.__tables = {};\n"
			+ "window.__build = function (id, n, viewDef) {\n"
			+ "  var host = document.getElementById('host');\n"
			+ "  var table = document.createElement('table'); table.id = id; table.className = 'juneau-view-table';\n"
			+ "  host.appendChild(table);\n"
			+ "  var rows = []; for (var i = 0; i < n; i++) rows.push({ grp: 'g' + (i % 4), name: 'name ' + (i % 7), age: 20 + (i % 5) });\n"
			+ "  var cols = [{data:'grp',title:'Group'},{data:'name',title:'Name'},{data:'age',title:'Age'}];\n"
			+ "  var dt = new DataTable(table, { data: rows, columns: cols, paging: true, pageLength: 5, searching: false, order: [] });\n"
			+ "  var ctx = { viewDef: viewDef || {}, dataTable: dt, optsColumns: cols };\n"
			+ "  table.__juneauCtx = ctx;\n"
			+ "  JuneauViews.init.bindKeyboardGrid(table, ctx);\n"
			+ "  JuneauViews.init.wireHeaderSortSearch(table, ctx);\n"
			+ "  JuneauViews.init.gridRefresh(table, ctx);\n"
			+ "  window.__tables[id] = { dt: dt, ctx: ctx };\n"
			+ "  return true;\n"
			+ "};\n"
			+ "</script>\n"
			+ "</body></html>";
		var fixtureFile = Files.createDirectories(dir.resolve("fixtures")).resolve("grid-keyboard.html");
		Files.write(fixtureFile, fixture.getBytes(UTF_8));
		report = Json.to(run(dir, harness, fixtureFile), Map.class);
	}

	/** Runs the prober, failing with its stderr attached (its exit code alone is not a diagnosis). */
	private static String run(Path dir, Path harness, Path fixture) throws Exception {
		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString());
		var stdout = dir.resolve("grid-keyboard-stdout.json");
		var stderr = dir.resolve("grid-keyboard-stderr.txt");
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

	@SuppressWarnings({
		"unchecked" // The prober report is a JSON-parsed Object tree; sub() casts a known entry to Map<String,Object>
	})
	private static Map<String,Object> sub(String key) {
		var m = (Map<String,Object>) report.get(key);
		assertNotNull(m, () -> "the prober produced no `" + key + "` case: " + report);
		return m;
	}

	@Test void a01_noConsoleOrPageErrors() {
		assertEmpty(report::toString, report.get("jsFailures"));
	}

	@Test void b01_exactlyOneTabStopAndTabEntersTheFirstBodyCell() {
		assertBean(report::toString, sub("afterTab"), "where,stops,role", "tbody:1:0,1,grid");
		assertEquals("grid", sub("initial").get("role"));
	}

	@Test void b02_arrowsHomeEndMoveTheCursor() {
		assertBean(report::toString, sub("down"), "where", "tbody:2:0");
		assertBean(report::toString, sub("right"), "where", "tbody:2:1");
		assertBean(report::toString, sub("end"), "where", "tbody:2:2");
		assertBean(report::toString, sub("home"), "where", "tbody:2:0");
		assertBean(report::toString, sub("ctrlEnd"), "where", "tbody:5:2");
		assertBean(report::toString, sub("ctrlHome"), "where", "thead:0:0");
	}

	@Test void b03_secondTabLeavesTheTable() {
		assertEquals("after", report.get("tabOut"), () -> "" + report);
	}

	@Test void b04_pageKeysChangePage() {
		assertBean(report::toString, sub("pageDown"), "page", "1");
		assertBean(report::toString, sub("pageUp"), "page", "0");
	}

	@Test void b05_enterOnHeaderSortsAndShiftEnterAddsAKey() {
		assertBean(report::toString, sub("sortEnter"), "order", "0a");
		assertBean(report::toString, sub("sortAdd"), "order", "0a+1a");
	}

	@Test void b06_helpOverlayOpensAndEscapeReturnsFocus() {
		assertBean(report::toString, sub("help"), "overlay,overlayFocus", "true,true");
		assertBean(report::toString, sub("helpClosed"), "overlay", "false");
		assertTrue(((String) sub("helpClosed").get("where")).startsWith("t"), () -> "" + report);
	}

	@Test void b07_optOutLeavesNoGridSemantics() {
		assertBean(report::toString, sub("off"), "role", "");
	}
}
