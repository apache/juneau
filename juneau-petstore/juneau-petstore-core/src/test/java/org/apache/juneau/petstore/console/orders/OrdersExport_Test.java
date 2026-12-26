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
package org.apache.juneau.petstore.console.orders;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import java.security.*;
import java.util.*;
import java.util.concurrent.locks.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.rest.client.classic.RestResponse;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The Orders page's server-side export: the filtered rows in three file formats, the same pre-filters as the query
 * endpoint, the row ceiling, the background job and its principal-bound download.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class OrdersExport_Test extends TestBase {

	private static final String EXPORT = "/console/orders/export";
	private static final String COLUMNS = "[\"id\",\"petId\",\"shipDate\",\"status\"]";
	private static final String PLACED_REQUEST = "{\"draw\":1,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"petId\"},{\"data\":\"shipDate\"},{\"data\":\"status\",\"search\":{\"value\":\"$eq(PLACED)\"}}]}";

	private static MockRestClient client() {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	@AfterEach void resetHook() {
		OrdersRest.exportSpecHook = null;
	}

	private static String envelope(String format, String columns, String request) {
		return "{\"format\":\"" + format + "\",\"columns\":" + columns + ",\"request\":" + request + "}";
	}

	private static RestResponse export(String qs, String body, Principal who) throws Exception {
		var req = client().post(EXPORT + qs, body).contentType("application/json");
		if (who != null)
			req = req.userPrincipal(who);
		return req.run();
	}

	private static Principal user(String name) {
		return () -> name;
	}

	private static long newOrder(String status, String shipDate) throws Exception {
		var body = "{\"petId\":1,\"status\":\"" + status + "\"" + (shipDate == null ? "" : ",\"shipDate\":\"" + shipDate + "\"") + "}";
		return new JsonMap(client().post("/petstore/orders", body).contentType("application/json").run().assertStatus(200).getContent().asString()).getLong("id");
	}

	private static int placedCount(String qs) throws Exception {
		var r = new JsonMap(client().post("/console/orders/query" + qs, PLACED_REQUEST).contentType("application/json").run().assertStatus(200).getContent().asString());
		return r.getInt("recordsFiltered");
	}

	@Test void a01_csvExportOfTheFilteredOrders() throws Exception {
		newOrder("PLACED", null);
		var r = export("", envelope("csv", COLUMNS, PLACED_REQUEST), null).assertStatus(200);
		var lines = r.getContent().asString().lines().toList();
		assertEquals("Id,Pet,Ship date,Status", lines.get(0));
		assertEquals(placedCount(""), lines.size() - 1, "one data line per filtered order");
		for (var line : lines.subList(1, lines.size()))
			assertTrue(line.endsWith(",PLACED"), line);
		assertTrue(r.getStringHeader("Content-Disposition").orElse("").contains("filename=\"orders-"), r.getStringHeader("Content-Disposition").orElse(""));
	}

	@Test void a02_ndjsonAndJsonBodies() throws Exception {
		newOrder("PLACED", null);
		var expected = placedCount("");
		var nd = export("", envelope("ndjson", COLUMNS, PLACED_REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals(expected, nd.size());
		var first = new JsonMap(nd.get(0));
		assertEquals("PLACED", first.getString("status"));
		assertTrue(first.containsKey("petId"));
		var array = new JsonList(export("", envelope("json", COLUMNS, PLACED_REQUEST), null).assertStatus(200).getContent().asString());
		assertEquals(expected, array.size());
	}

	@Test void a03_dayParamPreFiltersExactlyLikeQuery() throws Exception {
		var in = newOrder("PLACED", "2032-05-06");
		newOrder("PLACED", "2032-05-07");
		var lines = export("?day=2032-05-06", envelope("csv", COLUMNS, PLACED_REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals(placedCount("?day=2032-05-06"), lines.size() - 1);
		assertEquals(1, lines.size() - 1);
		assertTrue(lines.get(1).startsWith(in + ","), lines.get(1));
	}

	@Test void a04_unknownColumnIs400() throws Exception {
		export("", envelope("csv", "[\"id\",\"secret\"]", PLACED_REQUEST), null).assertStatus(400);
	}

	@Test void a05_overTheSpecMaxRowsIs413() throws Exception {
		for (var i = 0; i < 3; i++)
			newOrder("PLACED", "2032-06-01");
		OrdersRest.exportSpecHook = t -> t.exportMaxRows(2);
		export("?day=2032-06-01", envelope("csv", COLUMNS, PLACED_REQUEST), null).assertStatus(413);
		OrdersRest.exportSpecHook = null;
		export("?day=2032-06-01", envelope("csv", COLUMNS, PLACED_REQUEST), null).assertStatus(200);
	}

	@Test void a06_formulaLookingCellIsGuardedInCsv() throws Exception {
		newOrder("PLACED", "=1+1");
		var csv = export("", envelope("csv", COLUMNS, PLACED_REQUEST), null).assertStatus(200).getContent().asString();
		assertTrue(csv.contains(",'=1+1,"), csv);
	}

	@Test void a07_moneyAndBooleanColumnsExportWithTheirDefaultFormats() throws Exception {
		newOrder("PLACED", null);
		var cols = "[\"id\",\"total\",\"expedited\"]";
		var lines = export("", envelope("csv", cols, PLACED_REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals("Id,Total (USD),Expedited", lines.get(0));
		assertTrue(lines.size() > 1);
		for (var line : lines.subList(1, lines.size())) {
			var cells = line.split(",");
			assertEquals(3, cells.length, line);
			assertTrue(cells[1].matches("-?\\d+(\\.\\d+)?"), line);
			assertTrue(cells[2].matches("true|false|Yes|No|TRUE|FALSE"), line);
		}
	}

	/** Polls until the finished export is downloadable; the job writes its file on a worker thread. */
	private static RestResponse download(String jobId, Principal who) throws Exception {
		for (var i = 0; i < 100; i++) {
			var req = client().get("/console/orders/juneau-jobs/" + jobId + "/download");
			if (who != null)
				req = req.userPrincipal(who);
			var r = req.run();
			if (r.getStatusCode() != 404 || i == 99)
				return r;
			LockSupport.parkNanos(100_000_000L);
		}
		throw isex("unreachable");
	}

	@Test void b01_aLargeExportRunsAsAJobThenDownloads() throws Exception {
		for (var i = 0; i < 4; i++)
			newOrder("PLACED", "2032-07-01");
		OrdersRest.exportSpecHook = t -> t.exportAsyncAbove(3);
		var accepted = export("?day=2032-07-01", envelope("csv", COLUMNS, PLACED_REQUEST), user("alice")).assertStatus(202);
		var ref = new JsonMap(accepted.getContent().asString());
		assertTrue(ref.getString("jobId") != null && ! ref.getString("jobId").isEmpty());
		assertEquals(placedCount("?day=2032-07-01"), ref.getInt("rowsExpected"));
		var file = download(ref.getString("jobId"), user("alice")).assertStatus(200).getContent().asString();
		var lines = file.lines().toList();
		assertEquals("Id,Pet,Ship date,Status", lines.get(0));
		assertEquals(ref.getInt("rowsExpected"), lines.size() - 1);
	}

	@Test void b02_aDownloadFromAnotherPrincipalIs404() throws Exception {
		for (var i = 0; i < 4; i++)
			newOrder("PLACED", "2032-08-01");
		OrdersRest.exportSpecHook = t -> t.exportAsyncAbove(3);
		var ref = new JsonMap(export("?day=2032-08-01", envelope("csv", COLUMNS, PLACED_REQUEST), user("alice")).assertStatus(202).getContent().asString());
		var id = ref.getString("jobId");
		download(id, user("alice")).assertStatus(200);
		client().get("/console/orders/juneau-jobs/" + id + "/download").userPrincipal(user("bob")).run().assertStatus(404);
		client().get("/console/orders/juneau-jobs/" + id + "/download").run().assertStatus(404);
	}

	@Test void c01_thePageContractCarriesTheExportUrlAndTheServerItem() throws Exception {
		var t = assertPage(page(client(), "/console/orders")).card("orders").getMap("table");
		assertEquals("/console/orders/export", t.getString("exportUrl"));
		var ribbon = t.getList("ribbon");
		JsonMap item = null;
		for (var m : ribbon.elements(JsonMap.class))
			if (eq(m.getString("type"), "export") && eq(m.getString("mode"), "server"))
				item = m;
		assertNotNull(item, "the export item is present");
		assertEquals("server", item.getString("mode"));
		assertEquals(List.of("csv", "ndjson", "json"), item.getList("formats"));
		assertNull(item.get("buttons"), "the DataTables Buttons export is not offered on this page");
	}
}
