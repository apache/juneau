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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Deals board in the real browser: a rep's new deal shows in its own row and the manager moves it to another
 * stage through the "Move to" menu, the move is kept after a reload, and a viewer sees the board with no move menus.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealsBoard_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String DAY = "2033-06-01";
	private static final String NAME = "Board browser deal";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** The card for the test deal, found by its title. */
	private static final String CARD = "[...document.querySelectorAll('.jc-board-card')].find(c => c.textContent.includes('" + NAME + "'))";

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var id = PetstoreTestServer.addDeal(base, "petstore-rep", NAME, DAY);
		// A deal needs a line to leave the first stage.
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + id + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":100}", "petstore-rep");

		report = run("deals-board", base, List.of(
			Map.of("name", "manager", "path", "/console/deals/board", "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(
					wait(CARD),
					eval("window.__laneBefore = " + CARD + ".closest('.jc-board-cell').dataset.lane"),
					eval("window.__menus = document.querySelectorAll('.jc-board-menu-button').length"),
					eval(CARD + ".querySelector('.jc-board-menu-button').click()"),
					wait("document.querySelector('.jc-board-menu [role=menuitem]')"),
					eval("document.querySelector('.jc-board-menu [role=menuitem]').click()"),
					wait("(() => { const c = " + CARD + "; return c && c.closest('.jc-board-cell').dataset.lane !== window.__laneBefore; })()")),
				"queries", Map.of("menus", "window.__menus", "before", "window.__laneBefore", "after", CARD + ".closest('.jc-board-cell').dataset.lane",
					"rows", "document.querySelectorAll('.jc-board-row-head').length")),
			Map.of("name", "reload", "path", "/console/deals/board", "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(wait(CARD)),
				"queries", Map.of("lane", CARD + ".closest('.jc-board-cell').dataset.lane")),
			Map.of("name", "viewer", "path", "/console/deals/board", "headers", Map.of("Authorization", "Bearer petstore-viewer"),
				"actions", List.of(wait(CARD)),
				"queries", Map.of("menus", "document.querySelectorAll('.jc-board-menu-button').length", "cards", "document.querySelectorAll('.jc-board-card').length"))));
	}

	@Test void a01_aManagerSeesTheDealAndMovesItWithTheMenu() {
		var c = assertClean(report, "manager");
		assertTrue(((Number)query(c, "menus")).intValue() > 0, "a manager can move cards");
		assertTrue(((Number)query(c, "rows")).intValue() > 0, "swimlane rows render");
		assertNotEquals(query(c, "before"), query(c, "after"));
	}

	@Test void a02_theMoveSurvivesAReload() {
		var c = assertClean(report, "reload");
		var m = assertClean(report, "manager");
		assertEquals(query(m, "after"), query(c, "lane"));
	}

	@Test void b01_aViewerSeesCardsButNoMoveMenus() {
		var c = assertClean(report, "viewer");
		assertEquals(0, ((Number)query(c, "menus")).intValue());
		assertTrue(((Number)query(c, "cards")).intValue() > 0);
	}
}
