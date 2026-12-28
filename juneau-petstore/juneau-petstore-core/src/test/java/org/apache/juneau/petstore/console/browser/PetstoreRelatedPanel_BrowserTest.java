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
 * The related-records panel in the real browser: a contact's Deals tab shows a count badge and a View all link that
 * carries the contact as a filter; a deal's Lines tab keeps its editable table and a "+" button opens the add-line
 * dialog for that deal.
 */
@Covers(value="related-list", pages={"/console/contacts", "/console/deals"})
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreRelatedPanel_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String REP = "petstore-rep";
	private static final String DAY = "2033-04-03";
	private static final String DLG = ".juneau-view-dialog";
	private static final String LINE_ROWS = "document.querySelectorAll('#deals-body .juneau-view-detail-nested tbody tr[data-juneau-row-id]')";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var deal = PetstoreTestServer.addDeal(base, REP, "Related lines", DAY);
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + deal + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":100}", REP);

		var toggleContact = "#contacts-body .juneau-view-detail-toggle";
		var contactActions = List.of(
			wait("document.querySelector('" + toggleContact + "')"),
			Map.<String,Object>of("click", toggleContact + " >> nth=0"),
			wait("document.querySelectorAll('#contacts-body [role=tab]').length >= 2"),
			Map.<String,Object>of("click", "#contacts-body [role=tab] >> nth=1"),
			wait("document.querySelector('#contacts-body .juneau-view-related-viewall')"),
			wait("document.querySelector('#contacts-body .juneau-view-detail-nested tbody tr')"));

		var toggleDeal = "#deals-body .juneau-view-detail-toggle";
		var dealActions = new ArrayList<Map<String,Object>>(List.of(
			wait("document.querySelector('" + toggleDeal + "')"),
			Map.<String,Object>of("click", toggleDeal + " >> nth=0"),
			wait("document.querySelectorAll('#deals-body [role=tab]').length >= 2"),
			Map.<String,Object>of("click", "#deals-body [role=tab] >> nth=1"),
			wait(LINE_ROWS + ".length > 0"),
			wait("document.querySelector('#deals-body [data-juneau-related-create]')"),
			eval("window.__editable = !!document.querySelector('#deals-body .juneau-view-detail-nested [data-juneau-edit=\"edit-quantity\"]')"),
			Map.<String,Object>of("click", "#deals-body [data-juneau-related-create]"),
			wait("document.querySelector('" + DLG + " [data-juneau-form-field=petId]')"),
			eval("(() => { const set = (n, v) => { const f = document.querySelector('" + DLG + " [data-juneau-form-field=' + n + ']'); f.value = v;"
				+ " f.dispatchEvent(new Event('input', {bubbles: true})); f.dispatchEvent(new Event('change', {bubbles: true})); };"
				+ " set('petId', '2'); set('quantity', '1'); set('unitPrice', '50'); })()"),
			Map.<String,Object>of("click", DLG + " .juneau-view-dialog-confirm"),
			wait(LINE_ROWS + ".length === 2")));

		report = run("related-panel", base, List.of(
			Map.of("name", "contact", "path", "/console/contacts",
				"actions", contactActions,
				"queries", Map.of(
					"viewAll", "document.querySelector('#contacts-body .juneau-view-related-viewall').getAttribute('href')",
					"tab", "document.querySelectorAll('#contacts-body [role=tab]')[1].textContent.trim()",
					"hasCreate", "!!document.querySelector('#contacts-body [data-juneau-related-create]')",
					"paging", "!!document.querySelector('#contacts-body .juneau-view-detail-nested .dt-paging:not([hidden])') && getComputedStyle(document.querySelector('#contacts-body .juneau-view-detail-nested .dt-paging')).display !== 'none'")),
			Map.of("name", "deal", "path", "/console/deals?state=day(" + DAY + ")", "headers", Map.of("Authorization", "Bearer " + REP),
				"actions", dealActions,
				"queries", Map.of(
					"editable", "window.__editable",
					"createText", "document.querySelector('#deals-body [data-juneau-related-create]').textContent.trim()",
					"lines", LINE_ROWS + ".length"))));
	}

	@Test void a01_contactDealsTabCarriesACountBadge() {
		var tab = String.valueOf(query(assertClean(report, "contact"), "tab"));
		assertTrue(tab.startsWith("Deals"), tab);
		assertTrue(tab.matches("Deals\\s*\\(\\d+\\)"), () -> "the tab shows a count badge: " + tab);
	}

	@Test void a02_viewAllLinksToTheFilteredDealsPage() {
		var href = String.valueOf(query(assertClean(report, "contact"), "viewAll"));
		assertTrue(href.startsWith("/console/deals?state="), href);
		assertContains("contactId", href);
	}

	@Test void a03_aTableOnlyTabHasNoCreateButtonAndNoPaging() {
		var c = assertClean(report, "contact");
		assertEquals(false, query(c, "hasCreate"));
		assertEquals(false, query(c, "paging"));
	}

	@Test void b01_theLinesTabKeepsItsEditableTable() {
		assertEquals(true, query(assertClean(report, "deal"), "editable"));
	}

	@Test void b02_theNewButtonOpensTheAddLineDialogForThatDeal() {
		var c = assertClean(report, "deal");
		assertEquals(2, ((Number)query(c, "lines")).intValue());
		assertTrue(! String.valueOf(query(c, "createText")).isBlank());
	}
}
