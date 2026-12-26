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
package org.apache.juneau.petstore.console.browser;

import static org.apache.juneau.petstore.console.browser.PetstoreBrowser.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.net.http.*;
import java.net.http.HttpResponse.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.apache.juneau.petstore.console.orders.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Orders page's server-side export in the real browser: a click on {@code Export CSV} downloads only the rows the
 * table is filtered to, with the page's column labels as the header, and a large result runs as a background job whose
 * toast offers the same file as a download link.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreServerExport_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	/** A day nothing else in the seed or the other browser tests uses; three orders of our own land on it. */
	private static final String DAY = "2034-02-01";
	private static final String OTHER_DAY = "2034-02-02";
	private static final String PATH = "/console/orders?state=day(" + DAY + ")";
	private static final String CSV_BUTTON = "#orders-body .jc-export-btn[data-export-format=\"csv\"]";
	private static final String ROWS = "document.querySelectorAll('#orders tbody tr[data-juneau-row-id]').length";

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	private static Map<String,Map<String,Object>> report;

	private static void order(String base, String status, String day) throws Exception {
		var req = HttpRequest.newBuilder(URI.create(base + "/petstore/orders")).header("Content-Type", "application/json").header("Accept", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"petId\":1,\"status\":\"" + status + "\",\"shipDate\":\"" + day + "\"}")).build();
		assertEquals(200, HTTP.send(req, BodyHandlers.ofString()).statusCode());
	}

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 20000);
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		order(base, "PLACED", DAY);
		order(base, "PLACED", DAY);
		order(base, "DELIVERED", DAY);
		order(base, "PLACED", OTHER_DAY);

		// Small result: streamed straight to a file.
		var sync = Map.<String,Object>of("name", "sync", "path", PATH, "waitUntil", "load",
			"actions", List.of(wait(ROWS + " === 3"), Map.of("download", CSV_BUTTON, "as", "csv", "timeoutMs", 20000)),
			"queries", Map.of("rows", ROWS));
		var syncReport = runOnDefaultFilter("server-export-sync", base, List.of(sync));

		// Large result: the threshold is lowered through the page's hook so three rows already run as a job.
		OrdersRest.exportSpecHook = t -> t.exportAsyncAbove(1);
		try {
			var async = Map.<String,Object>of("name", "async", "path", PATH, "waitUntil", "load",
				"actions", List.of(wait(ROWS + " === 3"), Map.of("click", CSV_BUTTON),
					wait("!!document.querySelector('.jc-export-toast-download')"),
					Map.of("download", ".jc-export-toast-download", "as", "csv", "timeoutMs", 20000)),
				"queries", Map.of("rows", ROWS));
			var asyncReport = runOnDefaultFilter("server-export-async", base, List.of(async));
			report = new LinkedHashMap<>(syncReport);
			report.putAll(asyncReport);
		} finally {
			OrdersRest.exportSpecHook = null;
		}
	}

	@SuppressWarnings({
		"unchecked" // downloads is a JSON object of {name, bytes, head}.
	})
	private static Map<String,Object> csv(String name) {
		return ((Map<String,Map<String,Object>>)assertClean(report, name).get("downloads")).get("csv");
	}

	private static void assertFilteredFile(Map<String,Object> file) {
		assertTrue(String.valueOf(file.get("name")).startsWith("orders-"), String.valueOf(file.get("name")));
		var lines = String.valueOf(file.get("head")).lines().toList();
		assertEquals("Id,Pet,Ship date,Status,Total (USD),Expedited", lines.get(0));
		assertEquals(3, lines.size() - 1, "only the day's three orders: " + lines);
		for (var line : lines.subList(1, lines.size()))
			assertTrue(line.contains("," + DAY + ","), line);
	}

	@Test void a01_clickingExportCsvDownloadsOnlyTheFilteredRows() {
		assertFilteredFile(csv("sync"));
	}

	@Test void b01_aLargeExportRunsAsAJobAndTheToastLinkDownloadsTheSameFile() {
		assertFilteredFile(csv("async"));
	}
}
