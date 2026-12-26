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
import org.apache.juneau.console.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Opt-in Chromium canary for the connection chip and the stale marker.  Always-on Node-vm coverage lives in
 * {@link ViewsJs_ConnectionChip_Test}; this class drives the shipped bus, chip script and stylesheet in a real
 * browser, with a scripted bridge that opens, drops and fails on demand.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set (the module's {@code js-tests} Maven profile).
 */
@EnabledIfSystemProperty(named=ConnectionChip_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class ConnectionChip_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static final Map<String,Map<?,?>> REPORTS = new HashMap<>();

	private static String resource(String path) throws IOException {
		try (var in = ConnectionChip_BrowserTest.class.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private static Path fixture(Path dir, boolean header) throws IOException {
		var chrome = header
			? "<div class=\"jc-header\"><div class=\"jc-brand\">Fixture</div><div class=\"jc-header-actions\"><button type=\"button\" id=\"before\">Before</button></div></div>\n"
			: "<div class=\"jc-nav\" id=\"nav\">Nav</div>\n";
		var html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n"
			+ resource("/org/apache/juneau/console/juneau-theme-open.css") + "\n"
			+ resource("/org/apache/juneau/console/chrome.css")
			+ "\n</style></head><body>\n"
			+ chrome
			+ "<main class=\"jc-main\">\n"
			+ "<div id=\"t1\" class=\"jc-card\"><h2 class=\"jc-card-title\">Orders</h2><p>rows</p></div>\n"
			+ "<div id=\"t2\" class=\"jc-card\"><h2 class=\"jc-card-title\">Other</h2><p>rows</p></div>\n"
			+ "</main>\n"
			+ "<script>\n" + resource(ViewsMixin.BUS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n"
			+ "const contract = { bridges: [ { id: 'feedA', downstream: ['app.orders'] } ],\n"
			+ "  cards: [ { id: 't1', title: 'Orders', subscribes: [ { topic: 'app.orders', as: 'rows' } ] }, { id: 't2', title: 'Other', subscribes: [] } ] };\n"
			+ "window.JuneauConsole = { contract: function () { return contract; } };\n"
			+ "</script>\n"
			+ "<script>\n" + resource(ConsoleChromeMixin.CONNECTION_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n"
			+ "window.__conn = { ctx: null, connects: 0, auto: true };\n"
			+ "JuneauViews.bus.attachSource({ id: 'feedA', downstream: ['app.orders'], connect: function (ctx) {\n"
			+ "  window.__conn.ctx = ctx; window.__conn.connects++;\n"
			+ "  if (window.__conn.auto) ctx.state('open');\n"
			+ "  return { close: function () {} };\n"
			+ "} });\n"
			+ "</script>\n"
			+ "</body></html>";
		var file = Files.createDirectories(dir.resolve("fixtures")).resolve(header ? "connection-chip.html" : "connection-chip-nohdr.html");
		Files.write(file, html.getBytes(UTF_8));
		return file;
	}

	private static synchronized Map<?,?> report(String mode) throws Exception {
		var cached = REPORTS.get(mode);
		if (cached != null) return cached;
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("connection-chip-browser.cjs");
		var page = fixture(dir, ! mode.equals("noheader"));

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), page.toString(), mode);
		var stdout = dir.resolve("connection-chip-" + mode + "-stdout.json");
		var stderr = dir.resolve("connection-chip-" + mode + "-stderr.txt");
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

	@Test void a01_liveChipIsQuiet() throws Exception {
		var r = report("header");
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
		same(Boolean.TRUE, r, "chipLiveHidden");
	}

	@Test void a02_reconnectingTextAndColor() throws Exception {
		var r = report("header");
		assertTrue(String.valueOf(r.get("reconnectingText")).matches("Reconnecting in \\d+s"), () -> "reconnectingText in " + r);
		assertNotEquals("rgba(0, 0, 0, 0)", r.get("reconnectingBg"), () -> "amber background in " + r);
	}

	@Test void a03_countdownDecrements() throws Exception {
		var r = report("header");
		var c = (List<?>)r.get("countdown");
		assertTrue(((Number)c.get(1)).intValue() < ((Number)c.get(0)).intValue(), () -> "countdown in " + r);
	}

	@Test void a04_staleMarkerDuringOutageOnly() throws Exception {
		var r = report("header");
		assertTrue(String.valueOf(r.get("staleDuring")).matches("Stale since \\d\\d:\\d\\d"), () -> "staleDuring in " + r);
		assertNull(r.get("staleAfterOpen"), () -> "staleAfterOpen in " + r);
	}

	@Test void a05_statusRoleAndTooltip() throws Exception {
		var r = report("header");
		same("status", r, "statusRole");
		assertTrue(((Number)r.get("ariaHiddenCount")).intValue() >= 1, () -> "aria-hidden countdown in " + r);
		assertTrue(String.valueOf(r.get("tooltip")).contains("feedA: reconnecting"), () -> "tooltip in " + r);
	}

	@Test void a06_offlineRetryByKeyboard() throws Exception {
		var r = report("header");
		assertTrue(String.valueOf(r.get("offlineText")).startsWith("Offline"), () -> "offlineText in " + r);
		same(Boolean.TRUE, r, "retryFocusable");
		assertFalse(String.valueOf(r.get("retryFocusOutline")).startsWith("none"), () -> "focus ring in " + r);
		var c = (List<?>)r.get("connectsAfterRetry");
		assertEquals(((Number)c.get(0)).intValue() + 1, ((Number)c.get(1)).intValue(), () -> "Enter reconnects once: " + r);
		same("Connecting", r, "connectingText");
		same(Boolean.TRUE, r, "chipAfterOpenHidden");
	}

	@Test void a07_noHeaderStrip() throws Exception {
		var r = report("noheader");
		assertEquals(List.of(), r.get("errors"), () -> "page errors: " + r);
		same("hidden", r, "liveStrip");
		same(Boolean.TRUE, r, "noChip");
		same("shown", r, "offlineStrip");
		same(Boolean.TRUE, r, "stripBeforeNav");
		same("hidden", r, "reopenedStrip");
	}

	@Test void a08_reducedMotionHasNoRunningAnimation() throws Exception {
		same(0, report("reduced"), "animations");
	}
}
