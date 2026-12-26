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
 * The real-browser canary for column freeze, resize and responsive collapse: real DataTables 2.1.8, the shipped
 * stylesheet and the views runtime.  {@code column-layout-browser.cjs} drives it with headless Chromium, using real
 * pointer drags, key presses and region resizes.
 *
 * <h5 class='section'>Off by default:</h5>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=ColumnLayout_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -pl juneau-rest/juneau-console-views -am test`")
class ColumnLayout_BrowserTest extends TestBase {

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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("column-layout-browser.cjs");
		var nodeModules = dir.resolve("node_modules");
		var fixture = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "\n</style></head><body>\n"
			+ "<div id=\"host\"></div>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js")) + "\n</script>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js")) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.GRID_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.COLAYOUT_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.URLSTATE_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n"
			+ "window.__tables = {};\n"
			+ "window.__build = function (id, viewDef, widthPx) {\n"
			+ "  var host = document.getElementById('host');\n"
			+ "  var region = document.createElement('div'); region.className = 'fx-box'; region.style.width = widthPx + 'px';\n"
			+ "  var table = document.createElement('table'); table.id = id; table.className = 'juneau-view-table';\n"
			+ "  region.appendChild(table); host.appendChild(region);\n"
			+ "  var rows = []; for (var i = 0; i < 12; i++) rows.push({ name: 'Name number ' + i, city: 'City ' + (i % 5), email: 'person' + i + '@example.org',\n"
			+ "    phone: '555-01' + (10 + i), notes: 'Some longer notes text ' + i, region: 'Region ' + (i % 3) });\n"
			+ "  var cat = [{data:'name',title:'Name'},{data:'city',title:'City'},{data:'email',title:'Email'},\n"
			+ "    {data:'phone',title:'Phone'},{data:'notes',title:'Notes'},{data:'region',title:'Region'}];\n"
			+ "  var vd = Object.assign({}, viewDef || {});\n"
			+ "  var cols = cat.slice();\n"
			+ "  if (vd.responsive) cols.unshift({ data: null, _juneau: 'fold', orderable: false, searchable: false, className: 'juneau-view-detail-control',\n"
			+ "    defaultContent: '<button type=\"button\" class=\"juneau-view-detail-toggle\" aria-label=\"Expand or collapse row\" aria-expanded=\"false\"><span class=\"juneau-view-detail-glyphs\"><span class=\"juneau-view-detail-collapsed\"><svg viewBox=\"0 0 12 12\"><rect width=\"12\" height=\"12\"/></svg></span><span class=\"juneau-view-detail-expanded\"><svg viewBox=\"0 0 12 12\"><rect width=\"12\" height=\"12\"/></svg></span></span></button>', title: '' });\n"
			+ "  var dt = new DataTable(table, { data: rows, columns: cols, paging: false, searching: false, order: [] });\n"
			+ "  var ctx = { viewDef: vd, dataTable: dt, optsColumns: cols, effectiveColumns: cat };\n"
			+ "  table.__juneauCtx = ctx;\n"
			+ "  JuneauViews.init.bindColumnLayoutListeners(table);\n"
			+ "  JuneauViews.init.bindKeyboardGrid(table, ctx);\n"
			+ "  JuneauViews.init.wireHeaderSortSearch(table, ctx);\n"
			+ "  JuneauViews.init.gridRefresh(table, ctx);\n"
			+ "  JuneauViews.init.initColumnLayout(table, ctx);\n"
			+ "  window.__tables[id] = { dt: dt, ctx: ctx };\n"
			+ "  return true;\n"
			+ "};\n"
			+ "</script>\n"
			+ "</body></html>";
		var fixtureFile = Files.createDirectories(dir.resolve("fixtures")).resolve("column-layout.html");
		Files.write(fixtureFile, fixture.getBytes(UTF_8));
		report = Json.to(run(dir, harness, fixtureFile), Map.class);
	}

	/** Runs the prober, failing with its stderr attached (its exit code alone is not a diagnosis). */
	private static String run(Path dir, Path harness, Path fixture) throws Exception {
		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString());
		var stdout = dir.resolve("column-layout-stdout.json");
		var stderr = dir.resolve("column-layout-stderr.txt");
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

	private static int px(String key, int index) {
		return Integer.parseInt(((String)sub(key).get("widths")).split(",")[index]);
	}

	@Test void b01_freezeKeepsTheFirstColumnAtTheStartEdge() {
		var idle = sub("freezeIdle");
		assertEquals("1", idle.get("frozenAttr"));
		assertEquals(1, idle.get("frozenCount"));
		assertEquals("sticky", idle.get("frozenPos"));
		assertEquals(Boolean.TRUE, idle.get("tableOverflow"));
		var scrolled = sub("freezeScrolled");
		assertEquals(220, scrolled.get("scrollLeft"));
		assertEquals(0, scrolled.get("frozenDelta"));
		assertEquals(2, sub("freezeTwo").get("frozenCount"));
	}

	@Test void b02_freezeIsCappedAtHalfTheRegion() {
		assertEquals(1, sub("freezeCapped").get("frozenCount"));
	}

	@Test void c01_dragResizesAndEscapeCancels() {
		assertEquals(Boolean.FALSE, sub("resizeInitial").get("fixed"));
		assertTrue(px("resizeDragged", 1) > px("resizeInitial", 1) + 40, () -> "drag did not widen: " + sub("resizeDragged"));
		assertEquals(px("resizeDragged", 1), px("resizeEscaped", 1));
		assertEquals("", sub("resizeDragged").get("order"));
	}

	@Test void c02_keyboardResizesTheFocusedHandle() {
		var before = px("resizeEscaped", 1);
		assertEquals(before + 8, px("resizeKeyRight", 1));
		assertEquals(before + 8 - 32, px("resizeKeyShiftLeft", 1));
		assertEquals(48, px("resizeKeyHome", 1));
		assertEquals("separator|vertical|48", report.get("resizeHandleRole"));
	}

	@Test void c03_doubleClickAutoFitsToTheContent() {
		assertTrue(px("resizeDblclick", 0) < px("resizeKeyEnter", 0), () -> "auto-fit did not shrink: " + sub("resizeDblclick"));
	}

	@Test void c04_resizeOnTheKeyboardGridLeavesTheTableUnfixedUntilUsed() {
		assertEquals(Boolean.FALSE, sub("gridResizeOn").get("fixed"));
		assertEquals(6, sub("gridResizeOn").get("handles"));
	}

	@Test void d01_narrowRegionFoldsTheLowPriorityColumns() {
		var n = sub("responsiveNarrow");
		assertEquals(2, n.get("collapsedCount"));
		assertEquals("|Name|City|Email|Phone", n.get("shownHeads"));
		// The count covers every column, folded ones included; the folded cells are simply absent from the grid.
		assertEquals("7", n.get("ariaColcount"));
	}

	@Test void d02_foldedValuesShowInTheRowDetailAndColspanFollows() {
		assertEquals(Boolean.TRUE, report.get("openClicked"));
		var o = sub("responsiveOpen");
		assertEquals("Notes|Region", o.get("folded"));
		assertEquals("Some longer notes text 0|Region 0", o.get("foldedValues"));
		assertEquals("5", o.get("childColspan"));
		assertEquals(1, o.get("foldOpen"));
		assertEquals(Boolean.TRUE, report.get("closeClicked"));
		assertEquals(0, sub("responsiveClosed").get("foldOpen"));
	}

	@Test void d03_wideRegionReturnsTheColumnsAndNarrowFoldsAgainTheSame() {
		assertEquals("Name|City|Email|Phone|Notes|Region", sub("responsiveWide").get("shownHeads"));
		assertEquals("7", sub("responsiveWide").get("ariaColcount"));
		assertEquals(sub("responsiveNarrow").get("shownHeads"), sub("responsiveNarrowAgain").get("shownHeads"));
		assertEquals("2 columns moved to row details", report.get("announcer"));
	}
}
