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
 * Saved filters end to end in headless Chromium against a real JDK {@link HttpServer}: real DataTables, the real
 * {@code juneau-views.js} / {@code juneau-config.js}, real {@code localStorage} (one http origin across reloads) and
 * real clicks.  The prober ({@code saved-filters-browser.cjs}) covers the authored default filter, last-chosen-wins,
 * Save as, the preset override and its reset, the Default entry, delete, a markup-bearing entry name, and the request count
 * of the first server-mode fetch.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does: {@code mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test}.
 */
@EnabledIfSystemProperty(named=SavedFilters_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class SavedFilters_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	/** An order-like row; a public static class with getters so the bean-query context infers its columns. */
	public static class Row {
		private final int id;
		private final String status;
		private final int petId;
		private final String shipDate;

		Row(int id, String status, int petId, String shipDate) {
			this.id = id;
			this.status = status;
			this.petId = petId;
			this.shipDate = shipDate;
		}

		public int getId() { return id; }
		public String getStatus() { return status; }
		public int getPetId() { return petId; }
		public String getShipDate() { return shipDate; }
	}

	private static List<Row> rows() {
		return List.of(
			new Row(1, "placed", 11, "2026-01-01"), new Row(2, "approved", 12, "2026-01-02"),
			new Row(3, "delivered", 13, "2026-01-03"), new Row(4, "placed", 14, "2026-01-04"),
			new Row(5, "approved", 15, "2026-01-05"), new Row(6, "delivered", 16, "2026-01-06"));
	}

	private static final String PRESETS = "\"filterPresets\":["
		+ "{\"id\":\"open\",\"label\":\"Open\",\"filter\":{\"columns\":{\"status\":\"placed\"}},\"sort\":[{\"column\":\"id\",\"dir\":\"asc\"}]},"
		+ "{\"id\":\"late\",\"label\":\"Late\",\"filter\":{\"columns\":{\"status\":\"approved\"}}}],"
		+ "\"defaultFilter\":\"open\",";

	private final List<String> queryBodies = new CopyOnWriteArrayList<>();

	private HttpServer server;
	private int port;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		port = server.getAddress().getPort();
		var context = InMemoryBeanQueryContext.create(Row.class).columns("id", "status", "petId", "shipDate").build();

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
		server.createContext("/data", ex -> write(ex, "application/json", Json.of(rows())));
		server.createContext("/reset", ex -> {
			queryBodies.clear();
			write(ex, "application/json", "{}");
		});
		server.createContext("/requests", ex -> write(ex, "application/json", Json.of(tl(queryBodies))));
		server.createContext("/server", ex -> {
			try {
				write(ex, "text/html;charset=utf-8", fixturePage("server", "/query"));
			} catch (Exception e) {
				sendFailure(ex, e);
			}
		});
		server.createContext("/client", ex -> {
			try {
				write(ex, "text/html;charset=utf-8", fixturePage("client", "/data"));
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

	/** Load order per the module's own doc comment: renders, views, urlstate, search, pagestate, config. */
	private static String fixturePage(String dataMode, String dataUrl) throws IOException {
		var nodeModules = Path.of(requiredProperty("juneau.jsTests.dir")).resolve("node_modules");
		var jquery = Files.readString(nodeModules.resolve("jquery/dist/jquery.min.js"));
		var dataTablesJs = Files.readString(nodeModules.resolve("datatables.net/js/dataTables.min.js"));
		var meta = "{\"contractVersion\":\"5\",\"id\":\"t1\",\"dataMode\":\"" + dataMode + "\",\"dataUrl\":\"" + dataUrl + "\","
			+ "\"columnConfig\":{}," + PRESETS
			+ "\"columns\":[{\"data\":\"id\",\"title\":\"ID\"},"
			+ "{\"data\":\"status\",\"title\":\"Status\",\"search\":{\"type\":\"enum\",\"operators\":[{\"name\":\"$eq\"}]}},"
			+ "{\"data\":\"petId\",\"title\":\"Pet\"},{\"data\":\"shipDate\",\"title\":\"Shipped\"}]}";
		return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>\n"
			+ resource(ViewsMixin.class, ViewsMixin.VIEWS_CSS_RESOURCE) + "\n"
			+ resource(ViewsMixin.class, ViewsMixin.CONFIG_CSS_RESOURCE)
			+ "\n</style></head><body>\n"
			+ "<table data-juneau-view=\"t1\" id=\"t1\"></table>\n"
			+ "<script type=\"application/json\" id=\"juneau-view:t1\">" + meta + "</script>\n"
			+ "<script>\n" + jquery + "\n</script>\n"
			+ "<script>\n" + dataTablesJs + "\n</script>\n"
			+ "<script>\n" + resource(DataTablesMixin.class, "juneau-datatables.js") + "\n</script>\n"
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
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("saved-filters-browser.cjs");
		var baseUrl = "http://127.0.0.1:" + port + "/";

		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), baseUrl);
		var stdout = dir.resolve("saved-filters-stdout.json");
		var stderr = dir.resolve("saved-filters-stderr.txt");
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

	@Test void a01_authoredDefaultFilter_appliesOnFirstVisit() throws Exception {
		assertBean(report(), "defaultRows,defaultSelected,defaultOptions", "[1,4],Open,[Default,Open,Late]");
	}

	@Test void a02_lastChosenEntry_winsAfterReload_withoutAnEditedMarker() throws Exception {
		assertBean(report(), "lateRows,lateAfterReload,lateSelected,lateActive", "[2,5],[2,5],Late,@preset/late");
	}

	@Test void a03_saveAs_keepsSearchAndSort_andIsActiveAfterReload() throws Exception {
		assertBean(report(), "searchRows,sortedRows,mineActive,mineSelected,mineSearchBox,mineRows",
			"[3,6],[3,6],Mine,Mine,delivered,[3,6]");
	}

	@Test void a04_delete_fallsBackToDefault_andAnnounces() throws Exception {
		assertBean(report(), "afterDeleteActive,deleteAnnounced", "Default,Deleted Mine");
	}

	@Test void a05_overridingAPreset_thenResettingIt() throws Exception {
		assertBean(report(), "overrideActive,overrideSearchBox,resetShownAfterOverride,resetHiddenAfterReset,afterResetSearchBox,afterResetRows",
			"@preset/late,3,true,true,,[2,5]");
	}

	@Test void a06_defaultEntry_opensWithNoFilters() throws Exception {
		assertBean(report(), "defaultEntryRows,defaultEntryActive", "[1,2,3,4,5,6],Default");
	}

	@Test void a07_markupEntryName_rendersAsTextOnly() throws Exception {
		assertBean(report(), "scriptFlag,scriptImgCount", "undefined,0");
	}

	@Test void a08_serverMode_firstRequestCarriesTheOpenFilter() throws Exception {
		var r = report();
		assertBean(r, "serverRows,serverSelected,serverRequestCount", "[1,4],Open,1");
		var raw = r.get("serverFirstRequest");
		var req = raw instanceof Map<?,?> m ? m : Json.to(raw.toString(), Map.class);
		var cols = (List<?>)req.get("columns");
		assertEquals("placed", ((Map<?,?>)((Map<?,?>)cols.get(1)).get("search")).get("value"));
		assertEquals("[{\"column\":0,\"dir\":\"asc\",\"name\":\"\"}]", req.get("order").toString());
	}

	@Test void a09_stateInTheAddress_isInTheFirstRequest_andBeatsTheOpenSort() throws Exception {
		assertBean(report(), "stateRequestCount,stateFirstOrder,stateRows", "1,petId:desc,[4,1]");
	}

	@Test void a10_stateInTheAddress_beatsTheLastChosenEntry_fieldByField_andLeavesThePointer() throws Exception {
		// The address bar's search applies; the entry's own column filter still does, so nothing is left of "delivered" rows.
		assertBean(report(), "precedenceSearchBox,precedenceRows,precedenceActive", "delivered,[],@preset/late");
	}

	@Test void a11_copyLink_roundTripsASpecialCharSearch() throws Exception {
		assertBean(report(), "copyOk,copyCount,copyUrlHasRawHash,copyRoundTripSearch", "true,1,false,a&b#c d%20e\"<f>;)(");
	}

	@Test void a12_aLinkPastTheCap_isRefused_butTheAddressBarIsNotCapped() throws Exception {
		var r = report();
		assertBean(r, "longOk,longReason,longCopyCount", "false,too-long,0");
		assertTrue(((Number)r.get("longAddressLength")).intValue() > 4096, r::toString);
	}

	@Test void a13_twoSortKeys_landInTheAddress() throws Exception {
		assertBean(report(), "multiAddressOne,multiAddress", "?state=sort(petId=asc),?state=sort(petId=asc,shipDate=asc)");
	}
}
