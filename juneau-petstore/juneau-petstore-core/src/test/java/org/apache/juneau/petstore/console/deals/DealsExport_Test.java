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
package org.apache.juneau.petstore.console.deals;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.locks.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.rest.client.classic.RestResponse;
import org.junit.jupiter.api.*;

/**
 * The Deals page's server-side export: the filtered rows in three file formats, the same pre-filters as the query
 * endpoint, the row ceiling, the background job and its principal-bound download.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsExport_Test extends TestBase {

	private static final String EXPORT = "/console/deals/export";
	private static final String COLUMNS = "[\"id\",\"name\",\"stage\",\"amount\"]";
	private static final String REQUEST = "{\"draw\":1,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"stage\"},{\"data\":\"amount\"}]}";

	@AfterEach void resetHook() {
		DealsRest.EXPORT_SPEC_HOOK.set(null);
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

	private static String day(int n) {
		return LocalDate.of(2040, 1, 1).plusDays(n).toString();
	}

	private static int count(String qs) throws Exception {
		return new JsonMap(client().post("/console/deals/query" + qs, REQUEST).contentType("application/json").run().assertStatus(200).getContent().asString()).getInt("recordsFiltered");
	}

	@Test void a01_csvExportOfTheFilteredDeals() throws Exception {
		newDeal("rep01", "Export One", LocalDate.parse(day(1)));
		var r = export("?day=" + day(1), envelope("csv", COLUMNS, REQUEST), null).assertStatus(200);
		var lines = r.getContent().asString().lines().toList();
		assertEquals("Id,Deal,Stage,Amount (USD)", lines.get(0));
		assertEquals(count("?day=" + day(1)), lines.size() - 1, "one data line per filtered deal");
		assertTrue(lines.get(1).contains("Export One"), lines.get(1));
		assertTrue(r.getStringHeader("Content-Disposition").orElse("").contains("filename=\"deals-"), r.getStringHeader("Content-Disposition").orElse(""));
	}

	@Test void a02_ndjsonAndJsonBodies() throws Exception {
		newDeal("rep01", "Export Two", LocalDate.parse(day(2)));
		var expected = count("?day=" + day(2));
		var nd = export("?day=" + day(2), envelope("ndjson", COLUMNS, REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals(expected, nd.size());
		var first = new JsonMap(nd.get(0));
		assertEquals("Export Two", first.getString("name"));
		assertEquals("LEAD", first.getString("stage"));
		var array = new JsonList(export("?day=" + day(2), envelope("json", COLUMNS, REQUEST), null).assertStatus(200).getContent().asString());
		assertEquals(expected, array.size());
	}

	@Test void a03_dayParamPreFiltersExactlyLikeQuery() throws Exception {
		var in = newDeal("rep01", "Day In", LocalDate.parse(day(3)));
		newDeal("rep01", "Day Out", LocalDate.parse(day(4)));
		var lines = export("?day=" + day(3), envelope("csv", COLUMNS, REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals(1, lines.size() - 1);
		assertTrue(lines.get(1).startsWith(in.getId() + ","), lines.get(1));
		assertEquals(1, count("?day=" + day(3)));
	}

	@Test void a04_unknownColumnIs400() throws Exception {
		export("", envelope("csv", "[\"id\",\"secret\"]", REQUEST), null).assertStatus(400);
	}

	@Test void a05_overTheSpecMaxRowsIs413() throws Exception {
		for (var i = 0; i < 3; i++)
			newDeal("rep01", "Cap " + i, LocalDate.parse(day(5)));
		DealsRest.EXPORT_SPEC_HOOK.set(t -> t.exportMaxRows(2));
		export("?day=" + day(5), envelope("csv", COLUMNS, REQUEST), null).assertStatus(413);
		DealsRest.EXPORT_SPEC_HOOK.set(null);
		export("?day=" + day(5), envelope("csv", COLUMNS, REQUEST), null).assertStatus(200);
	}

	@Test void a06_formulaLookingCellIsGuardedInCsv() throws Exception {
		newDeal("rep01", "=1+1", LocalDate.parse(day(6)));
		var csv = export("?day=" + day(6), envelope("csv", COLUMNS, REQUEST), null).assertStatus(200).getContent().asString();
		assertTrue(csv.contains(",'=1+1,"), csv);
	}

	@Test void a07_moneyColumnExportsAsANumber() throws Exception {
		newDeal("rep01", "Money", LocalDate.parse(day(7)));
		var lines = export("?day=" + day(7), envelope("csv", "[\"id\",\"amount\"]", REQUEST), null).assertStatus(200).getContent().asString().lines().toList();
		assertEquals("Id,Amount (USD)", lines.get(0));
		assertTrue(lines.size() > 1);
		for (var line : lines.subList(1, lines.size())) {
			var cells = line.split(",");
			assertEquals(2, cells.length, line);
			assertTrue(cells[1].matches("-?\\d+(\\.\\d+)?"), line);
		}
	}

	/** Polls until the finished export is downloadable; the job writes its file on a worker thread. */
	private static RestResponse download(String jobId, Principal who) throws Exception {
		for (var i = 0; i < 100; i++) {
			var req = client().get("/console/deals/juneau-jobs/" + jobId + "/download");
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
			newDeal("rep01", "Job " + i, LocalDate.parse(day(8)));
		DealsRest.EXPORT_SPEC_HOOK.set(t -> t.exportAsyncAbove(3));
		var accepted = export("?day=" + day(8), envelope("csv", COLUMNS, REQUEST), user("alice")).assertStatus(202);
		var ref = new JsonMap(accepted.getContent().asString());
		assertTrue(ref.getString("jobId") != null && ! ref.getString("jobId").isEmpty());
		assertEquals(count("?day=" + day(8)), ref.getInt("rowsExpected"));
		var lines = download(ref.getString("jobId"), user("alice")).assertStatus(200).getContent().asString().lines().toList();
		assertEquals("Id,Deal,Stage,Amount (USD)", lines.get(0));
		assertEquals(ref.getInt("rowsExpected"), lines.size() - 1);
	}

	@Test void b02_aDownloadFromAnotherPrincipalIs404() throws Exception {
		for (var i = 0; i < 4; i++)
			newDeal("rep01", "Own " + i, LocalDate.parse(day(9)));
		DealsRest.EXPORT_SPEC_HOOK.set(t -> t.exportAsyncAbove(3));
		var ref = new JsonMap(export("?day=" + day(9), envelope("csv", COLUMNS, REQUEST), user("alice")).assertStatus(202).getContent().asString());
		var id = ref.getString("jobId");
		download(id, user("alice")).assertStatus(200);
		client().get("/console/deals/juneau-jobs/" + id + "/download").userPrincipal(user("bob")).run().assertStatus(404);
		client().get("/console/deals/juneau-jobs/" + id + "/download").run().assertStatus(404);
	}

	@Test void c01_thePageContractCarriesTheExportUrlAndTheServerItem() throws Exception {
		var t = assertPage(page(client(), "/console/deals")).card("deals").getMap("table");
		assertEquals("/console/deals/export", t.getString("exportUrl"));
		JsonMap item = null;
		for (var m : t.getList("ribbon").elements(JsonMap.class))
			if (eq(m.getString("type"), "export") && eq(m.getString("mode"), "server"))
				item = m;
		assertNotNull(item, "the export item is present");
		assertEquals(List.of("csv", "ndjson", "json"), item.getList("formats"));
		assertNull(item.get("buttons"), "the DataTables Buttons export is not offered on this page");
	}
}
