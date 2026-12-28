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
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Deals page for each role in the real browser: a rep sees the new-deal button and the edit and stage row actions
 * on its own deal but no bulk bar, a manager also gets the delete action and the bulk bar, and a viewer sees the rows
 * with no write controls at all.  A manager reassigns two selected deals to another rep and both rows show it.
 */
@Covers(value="bulk-select", pages={"/console/deals", "/console/activities"})
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealsRoles_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String DAY_MENU = "2033-05-01";
	private static final String DAY_BULK = "2033-05-02";
	private static final String DLG = "[role=dialog]";

	private static long menuDeal, bulkOne, bulkTwo;
	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	private static String row(long id) {
		return "#deals-body tr[data-juneau-row-id='" + id + "']";
	}

	private static final String ADD_DEAL = "[...document.querySelectorAll('.juneau-view-ribbon-btn')].some(b => b.getAttribute('aria-label') === '+ Add deal')";
	private static final String CHECKBOXES = "document.querySelectorAll('#deals-body .juneau-view-select-checkbox').length";

	/** One role's view of the menu deal: whether the add button shows, the row menu's actions and the checkbox count. */
	private static Map<String,Object> role(String name, String token, boolean menu) {
		var actions = new ArrayList<Map<String,Object>>();
		actions.add(wait("document.querySelector(\"" + row(menuDeal) + "\")"));
		actions.add(eval("window.__add = " + ADD_DEAL));
		actions.add(eval("window.__checkboxes = " + CHECKBOXES));
		actions.add(eval("window.__triggers = document.querySelectorAll(\"" + row(menuDeal) + " .juneau-view-action-trigger\").length"));
		if (menu) {
			actions.add(Map.of("click", row(menuDeal) + " .juneau-view-action-trigger"));
			actions.add(wait("document.querySelector('.juneau-view-action-item')"));
			actions.add(eval("window.__menu = [...document.querySelectorAll('.juneau-view-action-item')].map(b => b.dataset.actionId)"));
		}
		return Map.of("name", name, "path", "/console/deals?state=day(" + DAY_MENU + ")", "headers", Map.of("Authorization", "Bearer " + token),
			"actions", actions,
			"queries", Map.of("add", "window.__add", "checkboxes", "window.__checkboxes", "triggers", "window.__triggers", "menu", "window.__menu ?? []"));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		menuDeal = PetstoreTestServer.addDeal(base, "petstore-rep", "Roles menu", DAY_MENU);
		bulkOne = PetstoreTestServer.addDeal(base, "petstore-rep", "Roles bulk one", DAY_BULK);
		bulkTwo = PetstoreTestServer.addDeal(base, "petstore-rep", "Roles bulk two", DAY_BULK);

		var select = "(r => r.querySelector('.juneau-view-select-checkbox').click())(document.querySelector(\"" + row(bulkOne) + "\"))";
		var selectTwo = "(r => r.querySelector('.juneau-view-select-checkbox').click())(document.querySelector(\"" + row(bulkTwo) + "\"))";
		report = run("deals-roles", base, List.of(
			role("rep", "petstore-rep", true),
			role("manager", "petstore-manager", true),
			role("viewer", "petstore-viewer", false),
			Map.of("name", "reassign", "path", "/console/deals?state=day(" + DAY_BULK + ")", "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(
					wait("document.querySelector(\"" + row(bulkOne) + "\") && document.querySelector(\"" + row(bulkTwo) + "\")"),
					eval(select),
					eval(selectTwo),
					wait("document.querySelector('.juneau-view-bulk-toolbar:not([hidden]) .juneau-view-bulk-select')"),
					eval("window.__bulk = [...document.querySelectorAll('.juneau-view-bulk-select option')].map(o => o.value + ':' + o.textContent.trim())"),
					eval("(() => { const s = document.querySelector('.juneau-view-bulk-select'); s.value = 'reassign'; s.dispatchEvent(new Event('change', {bubbles: true})); })()"),
					Map.of("click", ".juneau-view-bulk-go"),
					wait("document.querySelector('" + DLG + " [data-juneau-form-field=owner]')"),
					Map.of("selectLabel", List.of(DLG + " [data-juneau-form-field=owner]", "rep02")),
					Map.of("click", DLG + " .juneau-view-dialog-confirm"),
					wait("[\"" + row(bulkOne) + "\", \"" + row(bulkTwo) + "\"].every(s => document.querySelector(s)?.textContent.includes('rep02'))")),
				"queries", Map.of("bulk", "window.__bulk", "rowOne", "document.querySelector(\"" + row(bulkOne) + "\").textContent", "rowTwo", "document.querySelector(\"" + row(bulkTwo) + "\").textContent"))));
	}

	@Test void a01_aRepSeesAddAndEditAndStageButNoBulkBar() {
		var c = assertClean(report, "rep");
		assertEquals(true, query(c, "add"));
		assertList(query(c, "menu"), "edit", "stage");
		assertEquals(0, ((Number)query(c, "checkboxes")).intValue(), "a rep has no selection column");
	}

	@Test void b01_aManagerSeesDeleteAndTheBulkBar() {
		var c = assertClean(report, "manager");
		assertEquals(true, query(c, "add"));
		assertList(query(c, "menu"), "edit", "stage", "delete");
		assertTrue(((Number)query(c, "checkboxes")).intValue() > 0, "a manager can select rows");
	}

	@Test void c01_aViewerSeesNoWriteControls() {
		var c = assertClean(report, "viewer");
		assertEquals(false, query(c, "add"));
		assertEquals(0, ((Number)query(c, "triggers")).intValue(), "no row actions");
		assertEquals(0, ((Number)query(c, "checkboxes")).intValue(), "no selection column");
	}

	@Test void d01_aManagerReassignsTwoSelectedDeals() {
		var c = assertClean(report, "reassign");
		assertContains("reassign", String.valueOf(query(c, "bulk")));
		assertContains("move-stage", String.valueOf(query(c, "bulk")));
		assertContains("rep02", String.valueOf(query(c, "rowOne")));
		assertContains("rep02", String.valueOf(query(c, "rowTwo")));
	}
}
