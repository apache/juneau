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
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

import com.sun.net.httpserver.*;

/**
 * Real-browser, real-server canary for the {@code refreshDetail} and {@code navigate} success behaviors: the REAL
 * {@code juneau-views.js} boots a server-mode table whose row detail has a fields tab and a nested-table tab, against a
 * JDK {@link HttpServer} backed by {@link DataTablesQuery#run}.
 *
 * <p>
 * A nested row action declared {@code refreshDetail} must re-fetch the parent rows and the row detail, re-open the
 * detail on the same tab and show the new value on the fields tab; the same action on a top-level table redraws that
 * table and fetches nothing else.  A nested row action declared {@code navigate} moves the page to the result's
 * {@code navigateTo}, and refuses a target that is not same-origin by redrawing instead.  An inline cell edit committed
 * through a {@code refreshDetail} action in the nested table rebuilds that table once, with no extra reload.
 *
 * <h2 class='section'>Off by default:</h2>
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.
 */
@EnabledIfSystemProperty(named=RefreshDetail_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RefreshDetail_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	/** A root-table row. */
	public static class Deal {
		private final int id;
		private final int amount;

		Deal(int id, int amount) {
			this.id = id;
			this.amount = amount;
		}

		public int getId() { return id; }
		public int getAmount() { return amount; }
	}

	/** A nested-table row, scoped to its parent by {@code parentId}. */
	public static class Line {
		private final int id;
		private final int parentId;
		private final String what;

		Line(int id, int parentId, String what) {
			this.id = id;
			this.parentId = parentId;
			this.what = what;
		}

		public int getId() { return id; }
		public int getParentId() { return parentId; }
		public String getWhat() { return what; }
	}

	private final AtomicInteger amount = new AtomicInteger(100);
	private final AtomicInteger queryHits = new AtomicInteger();
	private final AtomicInteger detailHits = new AtomicInteger();
	private final AtomicInteger lineHits = new AtomicInteger();
	private final AtomicInteger nextHits = new AtomicInteger();
	private final AtomicInteger renameHits = new AtomicInteger();

	private HttpServer server;
	private int port;

	private Map<?,?> report;

	@BeforeAll
	void startServer() throws Exception {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		port = server.getAddress().getPort();
		var dealContext = InMemoryBeanQueryContext.create(Deal.class).columns("id", "amount").build();
		var lineContext = InMemoryBeanQueryContext.create(Line.class).columns("id", "parentId", "what").build();

		server.createContext("/query", ex -> {
			try {
				queryHits.incrementAndGet();
				var body = new String(ex.getRequestBody().readAllBytes(), UTF_8);
				String json;
				try (var s = dealContext.getSession(List.of(new Deal(1, amount.get())))) {
					json = Json.of(DataTablesQuery.run(Json.to(body, DataTablesRequest.class), s));
				}
				writeJson(ex, json);
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.createContext("/deal/", ex -> {
			detailHits.incrementAndGet();
			writeJson(ex, "{\"contractVersion\":\"1\",\"fields\":{\"amount\":" + amount.get() + "}}");
		});
		server.createContext("/lines", ex -> {
			try {
				lineHits.incrementAndGet();
				var body = new String(ex.getRequestBody().readAllBytes(), UTF_8);
				String json;
				try (var s = lineContext.getSession(List.of(new Line(11, 1, "first line")))) {
					json = Json.of(DataTablesQuery.run(Json.to(body, DataTablesRequest.class), s));
				}
				writeJson(ex, json);
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.createContext("/bump", ex -> {
			ex.getRequestBody().readAllBytes();
			amount.incrementAndGet();
			writeJson(ex, "{\"contractVersion\":\"1\",\"outcome\":\"success\",\"message\":\"Bumped\"}");
		});
		server.createContext("/rename", ex -> {
			ex.getRequestBody().readAllBytes();
			renameHits.incrementAndGet();
			writeJson(ex, "{\"contractVersion\":\"1\",\"outcome\":\"success\",\"message\":\"Renamed\"}");
		});
		server.createContext("/go", ex -> {
			ex.getRequestBody().readAllBytes();
			var target = ex.getRequestURI().getPath().endsWith("/ok") ? "/fixture/next" : "https://other.example/x";
			writeJson(ex, "{\"contractVersion\":\"1\",\"outcome\":\"success\",\"navigateTo\":\"" + target + "\"}");
		});
		server.createContext("/fixture/next", ex -> {
			nextHits.incrementAndGet();
			writeHtml(ex, "<!DOCTYPE html><html><body>next</body></html>");
		});
		server.createContext("/counts", ex -> writeJson(ex, "{\"query\":" + queryHits.get() + ",\"detail\":" + detailHits.get()
			+ ",\"lines\":" + lineHits.get() + ",\"next\":" + nextHits.get() + ",\"renames\":" + renameHits.get() + ",\"amount\":" + amount.get() + "}"));
		server.createContext("/", ex -> {
			try {
				writeHtml(ex, fixturePage());
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.start();
		report = runHarness();
	}

	@AfterAll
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

	private static void writeJson(HttpExchange ex, String json) throws IOException {
		write(ex, json, "application/json");
	}

	private static void writeHtml(HttpExchange ex, String html) throws IOException {
		write(ex, html, "text/html;charset=utf-8");
	}

	private static void write(HttpExchange ex, String text, String type) throws IOException {
		var bytes = text.getBytes(UTF_8);
		ex.getResponseHeaders().add("Content-Type", type);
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
		var datatablesGlue = resource(DataTablesMixin.class, "juneau-datatables.js");
		var helpersJs = resource(ViewsMixin.class, ViewsMixin.HELPERS_JS_RESOURCE);
		var rendersJs = resource(ViewsMixin.class, ViewsMixin.RENDERS_JS_RESOURCE);
		var viewsJs = resource(ViewsMixin.class, ViewsMixin.VIEWS_JS_RESOURCE);
		var busJs = resource(ViewsMixin.class, ViewsMixin.BUS_JS_RESOURCE);
		var modelJs = resource(ViewsMixin.class, ViewsMixin.MODEL_JS_RESOURCE);

		var bump = "{\"id\":\"bump\",\"label\":\"Bump\",\"method\":\"POST\",\"endpoint\":\"/bump\",\"onSuccess\":\"refreshDetail\"}";
		var goOk = "{\"id\":\"goOk\",\"label\":\"Go\",\"method\":\"POST\",\"endpoint\":\"/go/ok\",\"onSuccess\":\"navigate\"}";
		var goBad = "{\"id\":\"goBad\",\"label\":\"Go elsewhere\",\"method\":\"POST\",\"endpoint\":\"/go/bad\",\"onSuccess\":\"navigate\"}";
		var rename = "{\"id\":\"rename\",\"label\":\"Rename\",\"method\":\"POST\",\"endpoint\":\"/rename\",\"present\":\"inline\",\"onSuccess\":\"refreshDetail\"}";
		var nestedColumns = "[{\"data\":\"id\",\"title\":\"ID\"},{\"data\":\"what\",\"title\":\"What\","
			+ "\"render\":{\"id\":\"edit\",\"meta\":{\"action\":\"rename\",\"column\":\"what\",\"input\":\"text\"}}}]";
		var nestedMeta = "{\"contractVersion\":\"5\",\"id\":\"lines\",\"dataMode\":\"server\",\"dataUrl\":\"/lines\",\"columns\":" + nestedColumns
			+ ",\"rowActions\":[" + bump + "," + goOk + "," + goBad + "," + rename + "]}";
		var nested = "{\"contractVersion\":\"2\",\"parentScopeParam\":\"parentId\",\"view\":{\"id\":\"lines\",\"columns\":" + nestedColumns
			+ "},\"meta\":" + nestedMeta + "}";
		var detail = "{\"contractVersion\":\"1\",\"mode\":\"bean\",\"endpoint\":\"/deal/{id}\",\"tabs\":["
			+ "{\"id\":\"summary\",\"kind\":\"fields\",\"title\":\"Summary\",\"fields\":[\"amount\"]},"
			+ "{\"id\":\"lines\",\"kind\":\"table\",\"title\":\"Lines\",\"nested\":" + nested + "}]}";
		var rootView = "{\"contractVersion\":\"5\",\"id\":\"root\",\"dataMode\":\"server\",\"dataUrl\":\"/query\","
			+ "\"columns\":[{\"data\":\"id\",\"title\":\"ID\"},{\"data\":\"amount\",\"title\":\"Amount\"}],"
			+ "\"rowActions\":[" + bump + "]}";
		var envelope = "{\"contractVersion\":\"1\",\"layout\":\"wide\",\"view\":" + rootView + ",\"detail\":" + detail + "}";

		return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>\n"
			+ "<div data-juneau-csrf=\"tok\"><div id=\"slot\"></div></div>\n"
			+ "<script>\n" + jquery + "\n</script>\n"
			+ "<script>\n" + dataTablesJs + "\n</script>\n"
			+ "<script>\n" + datatablesGlue + "\n</script>\n"
			+ "<script>\n" + rendersJs + "\n</script>\n"
			+ "<script>\n" + viewsJs + "\n</script>\n"
			+ "<script>\n" + busJs + "\n</script>\n"
			+ "<script>\n" + modelJs + "\n</script>\n"
			+ "<script>\n" + helpersJs + "\n</script>\n"
			+ "<script>JuneauViews.init.mountTableSlot(document.getElementById('slot'), " + envelope + ");</script>\n"
			+ "</body></html>";
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private Map<?,?> runHarness() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("refresh-detail.cjs");
		var baseUrl = "http://127.0.0.1:" + port + "/";

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), baseUrl);
		var stdout = dir.resolve("refresh-detail-stdout.json");
		var stderr = dir.resolve("refresh-detail-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (! p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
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

	@Test void a01_topLevelRefreshDetailRedrawsOnlyThatTable() throws Exception {
		var r = report;
		assertEmpty(r::toString, r.get("jsFailures"));
		assertBean(r::toString, r, "topLevel{queryDelta,detailDelta}", "{1,0}");
	}

	@Test void a02_nestedRefreshDetailFetchesParentRowsAndDetailAgain() throws Exception {
		var r = report;
		assertBean(r::toString, r, "nested{queryDelta,detailRefetched}", "{1,true}");
	}

	@Test void a03_detailReopensOnTheSameTabWithTheNestedTableRedrawn() throws Exception {
		var r = report;
		assertBean(r::toString, r, "nested{panelOpen,activeTab,nestedRedrawn}", "{true,lines,true}");
	}

	@Test void a04_fieldsTabShowsTheNewAmount() throws Exception {
		var r = report;
		assertBean(r::toString, r, "nested{summaryAmount}", "{102}");
	}

	@Test void a05_messageIsShownAfterTheDetailIsRebuilt() throws Exception {
		var r = report;
		assertBean(r::toString, r, "nested{messageVisible}", "{true}");
	}

	@Test void a06_inlineEditRefreshDetailFetchesTheNestedTableOnce() throws Exception {
		var r = report;
		assertBean(r::toString, r, "inlineEdit{renames,linesDelta,queryDelta,messageVisible}", "{1,1,1,true}");
	}

	@Test void b01_navigateGoesToTheResultsTarget() throws Exception {
		var r = report;
		assertBean(r::toString, r, "navigate{url,nextHits}", "{/fixture/next,1}");
	}

	@Test void b02_navigateToAnotherOriginRedrawsAndWarnsOnce() throws Exception {
		var r = report;
		assertBean(r::toString, r, "navigateRefused{stayed,linesDelta,warnings}", "{true,1,1}");
	}
}
