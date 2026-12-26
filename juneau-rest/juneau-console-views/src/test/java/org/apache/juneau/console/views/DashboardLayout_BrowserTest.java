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
 * Opt-in Chromium canary for dashboard layout editing.  Always-on Node-vm coverage lives in
 * {@link ConsoleDashboardLayout_Test}; this class drives the real shipped scripts in a real browser, where native
 * drag-and-drop, pointer capture and real storage behave as they do for a viewer.
 *
 * <p>
 * The fixture is a self-contained page (no server): the dashboard script, the layout script and the page-state script
 * are inlined with the console stylesheet, and a stub contract describes one editable dashboard.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set (the module's {@code js-tests} Maven profile).
 */
@EnabledIfSystemProperty(named=DashboardLayout_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class DashboardLayout_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static final Map<String,Map<?,?>> REPORTS = new HashMap<>();

	private static String resource(String path) throws IOException {
		try (var in = DashboardLayout_BrowserTest.class.getResourceAsStream(path)) {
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
		var html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n"
			+ resource("/org/apache/juneau/console/juneau-theme-open.css") + "\n"
			+ resource("/org/apache/juneau/console/chrome.css")
			+ "\n</style>\n"
			+ "<script>\n"
			+ "if (location.search.indexOf('nostorage=1') >= 0) {\n"
			+ "  const thrower = function () { throw new Error('storage unavailable'); };\n"
			+ "  Storage.prototype.setItem = thrower; Storage.prototype.getItem = thrower; Storage.prototype.removeItem = thrower;\n"
			+ "}\n"
			+ "</script></head><body>\n"
			+ "<main class=\"jc-main\">\n"
			+ card("a", "A") + card("b", "B") + card("c", "C") + card("d", "D") + card("share", "Share")
			+ "</main>\n"
			+ "<script>\n"
			+ "const m = /[?&]v=(\\d+)/.exec(location.search);\n"
			+ "const contract = { dashboard: { id: 't', title: 'Layout fixture', grid: 3, editable: true, layoutVersion: m ? Number(m[1]) : 1,\n"
			+ "  rail: { side: 'left', width: 280, sections: [\n"
			+ "    { id: 'q', kind: 'search', label: 'Q' }, { kind: 'card', card: 'share' }, { id: 'x', kind: 'custom', label: 'X' } ] },\n"
			+ "  panels: [ { card: 'a', span: 2 }, { card: 'b', span: 1, required: true }, { card: 'c', span: 1 }, { card: 'd', span: 1 } ] } };\n"
			+ "window.JuneauConsole = { contract: function () { return contract; } };\n"
			+ "</script>\n"
			+ "<script>\n" + resource("/org/apache/juneau/views/juneau-pagestate.js") + "\n</script>\n"
			+ "<script>\n" + resource("/org/apache/juneau/console/juneau-dashboard.js") + "\n</script>\n"
			+ "<script>\n" + resource("/org/apache/juneau/console/juneau-dashboard-layout.js") + "\n</script>\n"
			+ "</body></html>";
		var file = Files.createDirectories(dir.resolve("fixtures")).resolve("dashboard-layout.html");
		Files.write(file, html.getBytes(UTF_8));
		return file;
	}

	private static String card(String id, String title) {
		return "<div id=\"" + id + "\" class=\"jc-card\"><span class=\"jc-card-title\">" + title + "</span></div>\n";
	}

	private static synchronized Map<?,?> report(String mode) throws Exception {
		var cached = REPORTS.get(mode);
		if (cached != null) return cached;
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("dashboard-layout-browser.cjs");
		var page = fixture(dir);

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), page.toString(), mode);
		var stdout = dir.resolve("dashboard-layout-" + mode + "-stdout.json");
		var stderr = dir.resolve("dashboard-layout-" + mode + "-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (!p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		var r = Json.to(Files.readString(stdout), Map.class);
		REPORTS.put(mode, r);
		return r;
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

	//-----------------------------------------------------------------------------------------------------------------
	// Edit mode
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_dragAndDropAndEditing() throws Exception {
		var r = report("edit");
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
		same("a,b,c,d", r, "initial");
		same("true,4", r, "editing");
		same("d,a,b,c", r, "dndPanel");
		same("D moved to position 1 of 4", r, "dndPanelAnnounce");
		same("x,q,share", r, "dndRail");
		same(Boolean.TRUE, r, "panelOnRail");
	}

	@Test void a02_cancelPaths() throws Exception {
		var r = report("edit");
		same(Boolean.TRUE, r, "outsideDrop");
		same("Move cancelled", r, "outsideAnnounce");
		same(Boolean.TRUE, r, "escDrop");
		same("Move cancelled", r, "escDropAnnounce");
	}

	@Test void a02b_escapeCancelsEdgeResize() throws Exception {
		var r = report("edit");
		assertNotEquals(3, ((Number)r.get("resizeEscMid")).intValue(), () -> "the preview should have changed the width: " + r);
		same("3->3", r, "resizeEsc");
		same("Resize cancelled", r, "resizeEscAnnounce");
	}

	@Test void a02c_railDropMarkerHasABoxInsideTheRail() throws Exception {
		var r = report("edit");
		var m = (Map<?,?>)r.get("marker");
		assertNotNull(m, () -> "no marker while dragging over the rail: " + r);
		assertTrue(((Number)m.get("h")).doubleValue() > 0, () -> "marker height in " + r);
		assertTrue(((Number)m.get("w")).doubleValue() > 0, () -> "marker width in " + r);
		same(Boolean.TRUE, m, "inside");
		same("x,q,share", r, "railAfterMarker");
	}

	@Test void a03_edgeResizeAndButtons() throws Exception {
		var r = report("edit");
		same("1->3", r, "resize");
		assertTrue(String.valueOf(r.get("resizeAnnounce")).endsWith("spans 3 of 3 columns"), () -> "resizeAnnounce in " + r);
		same(3, r, "wider");
		same(2, r, "narrower");
		same(Boolean.TRUE, r, "earlierRestores");
	}

	@Test void a04_hideRestoreAndReset() throws Exception {
		var r = report("edit");
		same(0, r, "requiredHasNoHide");
		same(List.of("Restore C"), r, "tray");
		same(0, r, "customizedWhileEditing");
		same("a,b,c,d", r, "afterReset");
		same("Layout reset. Undo available", r, "resetAnnounce");
		same(1, r, "indicatorShown");
		assertTrue(String.valueOf(r.get("savedAfterDone")).contains("\"v\":1"), () -> "savedAfterDone in " + r);
		same("a,b,c,d|0|", r, "headerReset");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Persistence
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_persistsAcrossReload() throws Exception {
		var r = report("persist");
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
		var saved = String.valueOf(r.get("saved"));
		assertTrue(saved.contains("\"hidden\":true") && saved.contains("\"v\":1"), () -> "saved in " + r);
		assertEquals(r.get("orderBefore"), r.get("orderAfterReload"), r::toString);
		same(2, r, "spanDAfterReload");
		same(1, r, "indicatorAfterReload");
		same(List.of("Restore C"), r, "trayAfterReload");
		same("", r, "hash");
	}

	@Test void b02_versionBumpDiscardsSavedLayout() throws Exception {
		var r = report("version");
		assertTrue(String.valueOf(r.get("savedV1")).contains("\"v\":1"), () -> "savedV1 in " + r);
		same("a,b,c,d", r, "orderAfterBump");
		same("", r, "savedAfterBump");
		same(0, r, "indicatorAfterBump");
	}

	@Test void b03_storageUnavailableNote() throws Exception {
		var r = report("nostorage");
		same("Layout won't be saved in this browser.", r, "note");
		same("b,a,c,d", r, "orderEdited");
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
	}
}
