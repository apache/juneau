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
 * The server-side filtered export, driven in a real headless browser against a scripted server: the synchronous
 * download, the asynchronous job (toast, progress, download link, close), cancel, the error messages, and the
 * keyboard and live-region behavior.
 *
 * <p>
 * The real views and ribbon scripts run in Chromium; every server answer (export, job stream, cancel, download) is a
 * stub installed with the browser's request routing, and the grid is a stand-in that exposes the DataTables surface
 * the export reads.
 *
 * <h5 class='section'>Off by default:</h5>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.  It derives its prober ({@code server-export-browser.cjs}) from the profile's
 * {@code juneau.jsTests.harness} directory.
 */
@EnabledIfSystemProperty(named=ServerExport_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class ServerExport_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static final String LIMIT_MESSAGE = "120,431 rows match; export is limited to 100,000. Narrow the filters.";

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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("server-export-browser.cjs");
		var html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n" + resource(ViewsMixin.VIEWS_CSS_RESOURCE)
			+ "\n</style></head><body><div id=\"host\"></div>\n<script>\n"
			+ resource(ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n<script>\n"
			+ resource(ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script>\n<script>\n"
			+ resource(ViewsMixin.RIBBON_JS_RESOURCE)
			+ "\n</script></body></html>";
		var fixture = Files.createDirectories(dir.resolve("fixtures")).resolve("server-export.html");
		Files.write(fixture, html.getBytes(UTF_8));

		var stdout = dir.resolve("server-export-stdout.json");
		var stderr = dir.resolve("server-export-stderr.txt");
		var pb = new ProcessBuilder(List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString()))
			.redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));
		var p = pb.start();
		if (!p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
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

	private static void same(Object expected, String key) {
		assertEquals(expected, report.get(key), () -> key + " in " + report);
	}

	private static Map<?,?> state(String key, int i) {
		return (Map<?,?>)((List<?>)report.get(key)).get(i);
	}

	@Test void a01_sync_oneRequestWithTheLiveStateAndASavedFile() {
		same(1, "syncPostCount");
		same("csv", "syncFormat");
		same(List.of("id", "name", "status"), "syncColumns");
		same("n1", "syncSearch");
		same(-1, "syncLength");
		same("tok-123", "syncRequestToken");
		var name = String.valueOf(report.get("syncFilename"));
		assertTrue(name.matches("^orders-\\d{8}-\\d{6}\\.csv$"), () -> "filename " + name);
		same(List.of(), "syncErrors");
	}

	@Test void a02_sync_buttonsAreBusyDuringTheRequestAndEnabledAfter() {
		for (var i = 0; i < 3; i++) {
			assertEquals(true, state("syncDuring", i).get("disabled"));
			assertEquals("true", state("syncDuring", i).get("busy"));
			assertEquals(false, state("syncAfter", i).get("disabled"));
			assertNull(state("syncAfter", i).get("busy"));
		}
		same(List.of("Exporting", "Export ready"), "syncAnnounced");
	}

	@Test void b01_async_startedToastWithCancelThenADownloadLink() {
		same("Export started: 120,431 rows", "asyncStartedText");
		same(true, "asyncHasCancel");
		for (var i = 0; i < 3; i++) assertEquals(true, state("asyncBusy", i).get("disabled"));
		same("Export ready: 120,431 rows", "asyncReadyText");
		same("/juneau-jobs/j1/download", "asyncHref");
		same(true, "asyncLinkDownloadAttr");
		var disposition = String.valueOf(report.get("asyncDownloadDisposition"));
		assertTrue(disposition.matches("^attachment; filename=\"orders-\\d{8}-\\d{6}\\.csv\"$"), () -> "disposition " + disposition);
		same(List.of(), "asyncErrors");
	}

	@Test void b02_async_toastStaysUntilCloseAndButtonsAreEnabled() {
		same(true, "asyncToastStaysAfterDownload");
		same(true, "asyncToastGoneAfterClose");
		for (var i = 0; i < 3; i++) assertEquals(false, state("asyncAfter", i).get("disabled"));
		same(List.of("Exporting", "Export started", "Export ready, download link available"), "asyncAnnounced");
	}

	@Test void c01_cancel_postsTheCancelUrlWithTheTokenAndReEnablesTheButtons() {
		same("Export cancelled", "cancelText");
		same(1, "cancelPosts");
		same("POST", "cancelMethod");
		same("tok-123", "cancelRequestToken");
		for (var i = 0; i < 3; i++) assertEquals(false, state("cancelAfter", i).get("disabled"));
		same(List.of("Exporting", "Export started", "Export cancelled"), "cancelAnnounced");
		same(List.of(), "cancelErrors");
	}

	@Test void d01_errors_clientErrorsShowTheServerMessage() {
		var errors = (Map<?,?>)report.get("errors");
		var expected = "Export failed: " + LIMIT_MESSAGE;
		for (var status : List.of("413", "429")) {
			var r = (Map<?,?>)errors.get(status);
			assertEquals(expected, r.get("text"), status);
			assertEquals(List.of("Exporting", expected), r.get("announced"), status);
			assertEquals(List.of(), r.get("pageErrors"), status);
		}
	}

	@Test void d02_errors_serverErrorShowsOnlyTheStatusAndRendersNothingFromTheBody() {
		var r = (Map<?,?>)((Map<?,?>)report.get("errors")).get("500");
		assertEquals("Export failed: HTTP 500", r.get("text"));
		assertEquals(0, ((Number)r.get("images")).intValue());
		assertEquals(false, r.get("ran"));
		assertEquals(List.of(), r.get("pageErrors"));
	}

	@Test void d03_errors_buttonsAreEnabledAgainAfterEveryFailure() {
		var errors = (Map<?,?>)report.get("errors");
		for (var status : List.of("413", "429", "500"))
			for (var b : (List<?>)((Map<?,?>)errors.get(status)).get("after"))
				assertEquals(false, ((Map<?,?>)b).get("disabled"), status);
	}

	@Test void e01_a11y_nativeButtonsAndOrderedLiveRegionMessages() {
		assertEquals(List.of("BUTTON:button", "BUTTON:button", "BUTTON:button"), report.get("a11yTags"));
		same(List.of("Exporting", "Export started", "Export ready, download link available"), "a11yAnnounced");
		same("ndjson", "a11yTabTarget");
		same("ndjson", "a11ySpaceFormat");
		assertTrue(String.valueOf(report.get("a11ySpaceDownload")).endsWith(".ndjson"));
	}

	@Test void e02_a11y_focusMovesToTheDownloadLinkOnlyAfterAKeyboardStart() {
		same(true, "a11yFocusOnDownloadAfterKeyboard");
		same(false, "a11yFocusOnDownloadAfterPointer");
		same(List.of(), "a11yErrors");
	}
}
