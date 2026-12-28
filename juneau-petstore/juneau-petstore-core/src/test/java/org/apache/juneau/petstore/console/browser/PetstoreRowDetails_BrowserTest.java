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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * Expandable row details in the real browser: a Pets row expands into a tabbed panel (Details, Deals, History),
 * selecting a nested-table tab shows its pane, a Deals row expands into Summary, Lines and Activity, and a Contacts row
 * into Details, Deals and Activity.
 */
@Covers(value={"related-list"}, pages={"/console/pets","/console/deals","/console/contacts"})
@HookCovers("details")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreRowDetails_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String TABS = "[...document.querySelectorAll('%s [role=tab]')].map(t => t.textContent.trim().replace(/\\s*(\\(\\d+\\)|\\d+)$/, ''))";
	private static final String SELECTED = "[...document.querySelectorAll('%s [role=tab]')].filter(t => t.getAttribute('aria-selected') === 'true').map(t => t.textContent.trim().replace(/\\s*(\\(\\d+\\)|\\d+)$/, ''))";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> expand(String name, String path, String body, String second) {
		var toggle = body + " .juneau-view-detail-toggle";
		return Map.of("name", name, "path", path,
			"actions", List.of(
				Map.of("waitFor", "document.querySelector('" + toggle + "')"),
				Map.of("click", toggle),
				Map.of("waitFor", "document.querySelectorAll('" + body + " [role=tab]').length >= 2"),
				Map.of("evaluate", "sessionStorage.setItem('first', JSON.stringify(" + String.format(SELECTED, body) + "))"),
				Map.of("click", body + " [role=tab] >> nth=1"),
				Map.of("waitFor", "document.querySelector('" + body + " [role=tab][aria-selected=true]')?.textContent.includes('" + second + "')")),
			"queries", Map.of("tabs", String.format(TABS, body), "first", "JSON.parse(sessionStorage.getItem('first'))", "selected", String.format(SELECTED, body)));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("row-details", base, List.of(
			expand("pets", "/console/pets", "#pets-body", "Deals"),
			expand("deals", "/console/deals", "#deals-body", "Lines"),
			expand("contacts", "/console/contacts", "#contacts-body", "Deals")));
	}

	@Test void a01_petRowExpandsIntoThreeTabs() {
		var c = assertClean(report, "pets");
		assertList(query(c, "tabs"), "Details", "Deals", "History");
		assertList(query(c, "first"), "Details");
	}

	@Test void a02_selectingTheDealsTabSwitchesPane() {
		assertList(query(assertClean(report, "pets"), "selected"), "Deals");
	}

	@Test void b01_dealRowExpandsIntoSummaryLinesAndActivity() {
		var c = assertClean(report, "deals");
		assertList(query(c, "tabs"), "Summary", "Lines", "Activity");
		assertList(query(c, "selected"), "Lines");
	}

	@Test void c01_contactRowExpandsIntoDetailsDealsAndActivity() {
		var c = assertClean(report, "contacts");
		assertList(query(c, "tabs"), "Details", "Deals", "Activity");
		assertList(query(c, "selected"), "Deals");
	}
}
