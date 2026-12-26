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
 * The real-browser canary for the sticky table header: real DataTables 2.1.8, the shipped stylesheet and the views
 * runtime.  {@code sticky-header-browser.cjs} drives it with headless Chromium.
 *
 * <p>
 * Pins what a fake DOM cannot: the header stays at the top of its scroll region while a long table scrolls, the
 * header background is opaque, an author height or {@code false} is honoured, a sort while scrolled resets the region,
 * nested tables stay unpinned, print drops the bound and forced-colors keeps a visible rule.
 *
 * <h5 class='section'>Off by default:</h5>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=StickyHeader_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -pl juneau-rest/juneau-console-views -am test`")
class StickyHeader_BrowserTest extends TestBase {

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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("sticky-header-browser.cjs");
		var nodeModules = dir.resolve("node_modules");
		var fixture = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE) + "\n</style></head><body>\n"
			+ "<div id=\"host\"></div>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js")) + "\n</script>\n"
			+ "<script>\n" + Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js")) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.URLSTATE_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n"
			+ "window.__build = function (id, n, viewDef, nested) {\n"
			+ "  var host = document.getElementById('host');\n"
			+ "  var wrap = document.createElement('div');\n"
			+ "  if (nested) wrap.className = 'juneau-view-detail-panel';\n"
			+ "  var table = document.createElement('table'); table.id = id; table.className = 'juneau-view-table';\n"
			+ "  wrap.appendChild(table); host.appendChild(wrap);\n"
			+ "  var rows = []; for (var i = 0; i < n; i++) rows.push({ id: 'r' + i, name: 'name ' + i, status: i % 3 ? 'Open' : 'Closed' });\n"
			+ "  var cols = [{data:'id',title:'ID'},{data:'name',title:'Name'},{data:'status',title:'Status'}];\n"
			+ "  var dt = new DataTable(table, { data: rows, columns: cols, paging: false, searching: false });\n"
			+ "  var ctx = { viewDef: viewDef || {}, dataTable: dt, optsColumns: cols };\n"
			+ "  table.__juneauCtx = ctx;\n"
			+ "  JuneauViews.init.wireHeaderSortSearch(table, ctx);\n"
			+ "  JuneauViews.init.applyScrollRegionA11y(table, ctx);\n"
			+ "  return { table: table, dt: dt, ctx: ctx };\n"
			+ "};\n"
			+ "</script>\n"
			+ "</body></html>";
		var fixtureFile = Files.createDirectories(dir.resolve("fixtures")).resolve("sticky-header.html");
		Files.write(fixtureFile, fixture.getBytes(UTF_8));
		report = Json.to(run(dir, harness, fixtureFile), Map.class);
	}

	/** Runs the prober, failing with its stderr attached (its exit code alone is not a diagnosis). */
	private static String run(Path dir, Path harness, Path fixture) throws Exception {
		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString());
		var stdout = dir.resolve("sticky-header-stdout.json");
		var stderr = dir.resolve("sticky-header-stderr.txt");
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

	@Test void b13_domShapeTableIsDirectChildOfRegion() {
		assertBean(report::toString, report, "shapeRegionFound,shapeTableIsDirectChild", "true,true");
	}

	@Test void b01_headerStaysPinnedWhileTheRegionScrolls() {
		assertBean(report::toString, report, "stickyMark,regionClips,regionIsShorterThanContent,scrolled,headerPinned,thPosition",
			"true,true,true,true,true,sticky");
		assertTrue(((Number)report.get("regionMaxHeightPx")).intValue() <= ((Number)report.get("viewportHeight")).intValue() * 3 / 4 + 1,
			() -> "the default bound is 75 percent of the viewport: " + report);
	}

	@Test void b08_headerBackgroundIsOpaque() {
		assertEquals(Boolean.TRUE, report.get("headerOpaque"), () -> "header background: " + report.get("headerBg"));
	}

	@Test void b03_sortWhileScrolledResetsTheRegion() {
		assertEquals(Boolean.TRUE, report.get("sortResetsScroll"), () -> "" + report);
	}

	@Test void b05_regionIsAKeyboardStopAndHeaderHeightFeedsScrollPadding() {
		assertEquals("0", report.get("tabindex"));
		assertEquals("Table, scrollable", report.get("label"));
		assertEquals(report.get("headerHeight") + "px", report.get("scrollPaddingTop"), () -> "" + report);
	}

	@Test void b04_authorHeightWinsAndFalseRemovesTheBound() {
		var got = ((Number)report.get("authorHeightPx")).intValue();
		var want = ((Number)report.get("authorHeightExpected")).intValue();
		assertTrue(Math.abs(got - want) <= 2, () -> "40vh region height " + got + " vs " + want);
		assertBean(report::toString, report, "offMark,offNotBounded,offThPosition", "<null>,true,static");
	}

	@Test void b06_nestedTableIsNotSticky() {
		assertBean(report::toString, report, "nestedMark,nestedThPosition", "<null>,static");
	}

	@Test void c01_shortTableIsNotBoundedAndNotAKeyboardStop() {
		assertBean(report::toString, report, "shortNotScrollable,shortNoTabindex", "true,<null>");
	}

	@Test void b09_printDropsStickyAndTheBound() {
		assertBean(report::toString, sub("print"), "thPosition,maxHeight", "static,none");
	}

	@Test void b10_forcedColorsKeepsAVisibleRule() {
		var m = sub("forced");
		assertNotEquals("0px", m.get("borderBottomWidth"), () -> "" + m);
	}

	@Test void b11_headerStaysOpaqueWithATranslucentToken() {
		var v = String.valueOf(report.get("opaqueBase"));
		assertTrue(v.endsWith("|true") && !v.startsWith("rgba(0, 0, 0, 0)"), v);
	}

	@Test void b07_narrowViewportKeepsHeaderAlignedWhileScrolledSideways() {
		assertBean(report::toString, sub("narrow"), "headerPinned,columnAligned", "true,true");
	}

	@Test void c01_headerRuleStaysDrawnAndBodyRowSitsUnderIt() {
		assertNotEquals("none", String.valueOf(report.get("headerRule")), report::toString);
		assertBean(report::toString, report, "pointAtHeader,pointUnderHeader", "th,td");
	}

	@Test void c02_searchPopoverIsNotClippedAndDrawsAboveTheHeader() {
		assertBean(report::toString, report, "searchIconFound,popoverOpen,popoverInsideRegion,popoverHitIsPopover", "true,true,false,true");
	}

	@Test void c03_keyboardScrollsTheRegionAndATabLeavesIt() {
		assertBean(report::toString, sub("keyboard"), "focused,scrolled,left", "true,true,true");
		assertEquals(Boolean.TRUE, report.get("focusClearOfHeader"), report::toString);
	}

	@Test void c04_redrawInPlaceKeepsTheScrollPosition() {
		assertEquals(Boolean.TRUE, report.get("livePatchKeepsScroll"), report::toString);
	}

	@Test void c05_dt1WrapperPathGetsTheSameBoundPinAndTabStop() {
		assertBean(report::toString, report, "dt1Mark,dt1Bounded,dt1TabStop,dt1HeaderPinned", "true,true,0,true");
		assertTrue(String.valueOf(report.get("dt1Box")).contains("juneau-view-table-scroll"), report::toString);
	}
}
