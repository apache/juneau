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
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

import com.sun.net.httpserver.*;

/**
 * Live row patching in headless Chromium against a real JDK {@link HttpServer}: a real server-mode DataTables table,
 * the real {@code juneau-views.js} and {@code juneau-views.css}, and row frames fed through the shipped {@code rows}
 * role.  The prober ({@code live-rows-browser.cjs}) checks that a patch repaints in place without asking the server
 * again, that the highlight clears, that focus and scroll survive, the removed-row marker, the pending banner and its
 * keyboard Show, batching, a deferred edit, reduced motion and the live region.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does: {@code mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test}.
 */
@EnabledIfSystemProperty(named=LiveRows_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class LiveRows_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	/** An order-like row; a public static class with getters so the bean-query context infers its columns. */
	public static class Row {
		private final int id;
		private final String status;
		private final String name;

		Row(int id, String status, String name) {
			this.id = id;
			this.status = status;
			this.name = name;
		}

		public int getId() { return id; }
		public String getStatus() { return status; }
		public String getName() { return name; }
	}

	private static List<Row> rows() {
		var l = new ArrayList<Row>();
		for (var i = 1; i <= 60; i++)
			l.add(new Row(i, "placed", "Row " + i));
		return l;
	}

	private final List<String> queryBodies = new CopyOnWriteArrayList<>();

	private HttpServer server;
	private int port;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		port = server.getAddress().getPort();
		var context = InMemoryBeanQueryContext.create(Row.class).columns("id", "status", "name").build();

		server.createContext("/query", ex -> {
			try {
				String body;
				try (var in = ex.getRequestBody()) {
					body = new String(in.readAllBytes(), UTF_8);
				}
				queryBodies.add(body);
				String json;
				try (var s = context.getSession(rows())) {
					json = Json.of(DataTablesQuery.run(Json.to(body, DataTablesRequest.class), s));
				}
				write(ex, "application/json", json);
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.createContext("/requests", ex -> write(ex, "application/json", Json.of(tl(queryBodies))));
		server.createContext("/page", ex -> {
			try {
				write(ex, "text/html;charset=utf-8", fixturePage());
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	private static void sendFailure(HttpExchange ex, Exception e) throws IOException {
		var sw = new StringWriter();
		e.printStackTrace(new PrintWriter(sw));
		System.err.println(sw);
		var bytes = sw.toString().getBytes(UTF_8);
		ex.getResponseHeaders().add("Content-Type", "text/plain;charset=utf-8");
		ex.sendResponseHeaders(500, bytes.length);
		try (var os = ex.getResponseBody()) {
			os.write(bytes);
		}
	}

	private static void write(HttpExchange ex, String contentType, String body) throws IOException {
		var bytes = body.getBytes(UTF_8);
		ex.getResponseHeaders().add("Content-Type", contentType);
		ex.sendResponseHeaders(200, bytes.length);
		try (var os = ex.getResponseBody()) {
			os.write(bytes);
		}
	}

	private static String resource(Class<?> anchor, String path) throws IOException {
		try (var in = anchor.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path + " (relative to " + anchor.getName() + ")");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String fixturePage() throws IOException {
		var nodeModules = Path.of(requiredProperty("juneau.jsTests.dir")).resolve("node_modules");
		var jquery = Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js"));
		var dataTablesJs = Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js"));
		var meta = "{\"contractVersion\":\"5\",\"id\":\"t1\",\"dataMode\":\"server\",\"dataUrl\":\"/query\","
			+ "\"columnConfig\":{},"
			+ "\"columns\":[{\"data\":\"id\",\"title\":\"ID\"},{\"data\":\"status\",\"title\":\"Status\"},{\"data\":\"name\",\"title\":\"Name\"}]}";
		return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n"
			+ resource(ViewsMixin.class, ViewsMixin.VIEWS_CSS_RESOURCE) + "\n"
			+ resource(ViewsMixin.class, ViewsMixin.CONFIG_CSS_RESOURCE)
			+ "\n</style></head><body>\n"
			+ "<table data-juneau-view=\"t1\" id=\"t1\" data-juneau-select=\"1\" data-juneau-row-id-field=\"id\"></table>\n"
			+ "<script type=\"application/json\" id=\"juneau-view:t1\">" + meta + "</script>\n"
			+ "<script>\n" + jquery + "\n</script>\n"
			+ "<script>\n" + dataTablesJs + "\n</script>\n"
			+ "<script>\n" + resource(DataTablesMixin.class, "juneau-datatables.js") + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.BUS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.VIEWS_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.URLSTATE_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.SEARCH_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.PAGESTATE_JS_RESOURCE) + "\n</script>\n"
			+ "<script>\n" + resource(ViewsMixin.class, ViewsMixin.CONFIG_JS_RESOURCE) + "\n</script>\n"
			+ "</body></html>";
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private Map<?,?> runHarness() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("live-rows-browser.cjs");
		var baseUrl = "http://127.0.0.1:" + port + "/";

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), baseUrl);
		var stdout = dir.resolve("live-rows-stdout.json");
		var stderr = dir.resolve("live-rows-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (! p.waitFor(4, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 4m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		return Json.to(Files.readString(stdout), Map.class);
	}

	private static String quietRead(Path p) {
		try {
			return Files.readString(p);
		} catch (IOException e) {
			return "<unreadable: " + e + ">";
		}
	}

	/** One prober run serves every assertion below; the first test to need it starts the server and runs it. */
	private static Map<?,?> report;

	private Map<?,?> report() throws Exception {
		if (report == null) {
			report = runHarness();
			assertEquals(List.of(), report.get("jsFailures"), report::toString);
		}
		return report;
	}

	private static void same(Object expected, Map<?,?> r, String key) {
		assertEquals(expected, r.get(key), () -> key + " in " + r);
	}

	@Test void a01_patchRepaintsInPlaceWithoutAskingTheServerAgain() throws Exception {
		var r = report();
		same("shipped", r, "patchedText");
		same(0, r, "patchRequests");
		assertEquals(r.get("rowsBefore"), r.get("rowsAfterPatch"), () -> "row count in " + r);
		assertTrue(String.valueOf(r.get("patchedClass")).contains("juneau-row-live"), () -> "patchedClass in " + r);
	}

	@Test void a02_highlightClearsAfterTheWindow() throws Exception {
		var r = report();
		assertFalse(String.valueOf(r.get("highlightAfter")).contains("juneau-row-live"), () -> "highlightAfter in " + r);
	}

	@Test void a03_focusAndScrollSurviveAPatch() throws Exception {
		var r = report();
		same(120, r, "scrollY");
		same(Boolean.TRUE, r, "focusInSearch");
	}

	@Test void a04_removedRowStaysStruckAndLabelled() throws Exception {
		var r = report();
		assertTrue(String.valueOf(r.get("ghostClass")).contains("juneau-row-removed"), () -> "ghostClass in " + r);
		same("removed", r, "ghostLabel");
		same(0, r, "ghostRequests");
		assertEquals(r.get("rowsBefore"), r.get("rowsAfterGhost"), () -> "row count in " + r);
	}

	@Test void a05_offPageFrameShowsABannerAndKeyboardShowFetchesOnce() throws Exception {
		var r = report();
		same("1 row changed, Show", r, "bannerText");
		same("status", r, "bannerRole");
		same(0, r, "bannerRequests");
		same(Boolean.TRUE, r, "bannerGone");
		same(1, r, "showRequests");
	}

	@Test void a06_framesInOneWindowApplyTogetherAndAreAnnouncedOnce() throws Exception {
		var r = report();
		same(List.of("batch", "batch", "batch", "batch", "batch"), r, "batchTexts");
		same(0, r, "batchDraws");
		same("5 rows updated", r, "liveRegion");
	}

	@Test void a07_aRowBeingEditedIsPatchedOnlyAfterTheEdit() throws Exception {
		var r = report();
		same("placed", r, "editBusyText");
		same("edited", r, "editDoneText");
	}

	@Test void a08_reducedMotionKeepsAStaticMarkerAndNoAnimation() throws Exception {
		var r = (Map<?,?>)report().get("reduced");
		assertNotNull(r, "reduced");
		assertEquals("none", r.get("animationName"), () -> "reduced in " + r);
		assertNotEquals("none", r.get("boxShadow"), () -> "reduced in " + r);
		assertEquals(Boolean.TRUE, r.get("live"), () -> "reduced in " + r);
	}
}
