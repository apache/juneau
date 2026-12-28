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
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.*;

import org.apache.juneau.microservice.*;
import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The viewer token and the select edits on the Deals page in the real browser: the "My open deals" preset shows each
 * signed-in rep its own rows, a rep changes the stage of its own deal in place and has no owner select, a manager
 * reassigns a deal in place, and a viewer has neither select.
 */
@Covers(value="inline-edit", pages="/console/deals")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreViewerSelect_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String DAY = "2034-06-01";
	private static final String INPUT = "#deals-body .juneau-edit-input";

	private static long repOne, repTwo, stageDeal, ownerDeal;
	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	private static String row(long id) {
		return "#deals-body tr[data-juneau-row-id=\"" + id + "\"]";
	}

	/** A JavaScript string literal for a selector. */
	private static String lit(String selector) {
		return "'" + selector.replace("'", "\\'") + "'";
	}

	private static String pencil(long id, String action) {
		return row(id) + " [data-juneau-edit=\"" + action + "\"]";
	}

	private static String has(long id) {
		return "!!document.querySelector(" + lit(row(id)) + ")";
	}

	private static List<Map<String,Object>> pick(long id, String action, String label) {
		return List.of(
			wait("document.querySelector(" + lit(pencil(id, action)) + ")"),
			Map.of("click", pencil(id, action)),
			wait("document.querySelector(" + lit(INPUT) + ")"),
			Map.of("selectLabel", List.of(INPUT, label)),
			Map.of("press", List.of(INPUT, "Enter")),
			wait("!document.querySelector(" + lit(INPUT) + ")"));
	}

	private static Map<String,Object> mine(String name, String token) {
		return Map.of("name", name, "path", "/console/deals?state=day(" + DAY + ")", "headers", Map.of("Authorization", "Bearer " + token),
			"actions", List.of(
				wait(has(repOne) + " && " + has(repTwo)),
				Map.of("selectLabel", List.of(".juneau-config-ribbon-filters", "My open deals")),
				wait("document.querySelectorAll('#deals-body tr[data-juneau-row-id]').length > 0 && !(" + has(repOne) + " && " + has(repTwo) + ")"),
				eval("window.__rows = [...document.querySelectorAll('#deals-body tr[data-juneau-row-id]')].map(r => r.dataset.juneauRowId).join(',')")),
			"queries", Map.of("rows", "window.__rows"));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		repOne = PetstoreTestServer.addDeal(base, "petstore-rep", "Viewer mine one", DAY);
		repTwo = PetstoreTestServer.addDeal(base, "petstore-rep-02", "Viewer mine two", DAY);
		stageDeal = PetstoreTestServer.addDeal(base, "petstore-rep", "Viewer stage", "2034-06-02");
		ownerDeal = PetstoreTestServer.addDeal(base, "petstore-rep", "Viewer owner", "2034-06-03");
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + stageDeal + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":100}", "petstore-rep");

		report = run("viewer-select", base, List.of(
			mine("mine-rep", "petstore-rep"),
			mine("mine-rep-two", "petstore-rep-02"),
			Map.of("name", "stage", "path", "/console/deals?state=day(2034-06-02)", "headers", Map.of("Authorization", "Bearer petstore-rep"),
				"actions", join(
					List.of(eval("window.__ownerPencils = -1"), wait("document.querySelector(" + lit(pencil(stageDeal, "edit-stage")) + ")"),
						eval("window.__ownerPencils = document.querySelectorAll('[data-juneau-edit=\"edit-owner\"]').length")),
					pick(stageDeal, "edit-stage", "QUALIFIED"),
					List.of(wait("document.querySelector(" + lit(row(stageDeal)) + ").textContent.includes('QUALIFIED')"))),
				"queries", Map.of("ownerPencils", "window.__ownerPencils")),
			Map.of("name", "owner", "path", "/console/deals?state=day(2034-06-03)", "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", join(
					pick(ownerDeal, "edit-owner", "rep03"),
					List.of(wait("document.querySelector(" + lit(row(ownerDeal)) + ").textContent.includes('rep03')"))),
				"queries", Map.of("text", "document.querySelector(" + lit(row(ownerDeal)) + ").textContent")),
			Map.of("name", "viewer", "path", "/console/deals?state=day(2034-06-02)", "headers", Map.of("Authorization", "Bearer petstore-viewer"),
				"actions", List.of(wait(has(stageDeal)), eval("window.__pencils = document.querySelectorAll('[data-juneau-edit]').length")),
				"queries", Map.of("pencils", "window.__pencils"))));
	}

	@SafeVarargs
	private static List<Map<String,Object>> join(List<Map<String,Object>>... parts) {
		var all = new ArrayList<Map<String,Object>>();
		for (var p : parts)
			all.addAll(p);
		return all;
	}

	@Test void a01_theMinePresetKeepsTheCallersOwnRows() {
		assertEquals(String.valueOf(repOne), query(assertClean(report, "mine-rep"), "rows"));
		assertEquals(String.valueOf(repTwo), query(assertClean(report, "mine-rep-two"), "rows"));
	}

	@Test void b01_aRepChangesTheStageInPlaceAndHasNoOwnerSelect() {
		var c = assertClean(report, "stage");
		assertEquals(0, ((Number)query(c, "ownerPencils")).intValue());
	}

	@Test void c01_aManagerReassignsInPlace() {
		var c = assertClean(report, "owner");
		assertEquals(true, String.valueOf(query(c, "text")).contains("rep03"));
	}

	@Test void d01_aViewerHasNoSelects() {
		assertEquals(0, ((Number)query(assertClean(report, "viewer"), "pencils")).intValue());
	}
}
