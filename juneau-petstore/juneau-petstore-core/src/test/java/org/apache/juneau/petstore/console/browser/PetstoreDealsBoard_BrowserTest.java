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
 * The Deals board in the real browser: the table's board view, with a rep's new deal in its own row and the manager
 * moving it to another stage through the "Move to" menu, the move kept after a reload, the board and the table
 * switching by the URL, a card opening its detail dialog, and a viewer seeing the board with no move menus.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealsBoard_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String DAY = "2033-06-01";
	private static final String NAME = "Board browser deal";
	private static final String BOARD = "/console/deals?state=view(board)";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** The card for the test deal, found by its title. */
	private static final String CARD = "[...document.querySelectorAll('.juneau-board-card')].find(c => c.textContent.includes('" + NAME + "'))";

	private static final String LANE = CARD + ".closest('.juneau-board-cell').getAttribute('data-lane')";

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var id = PetstoreTestServer.addDeal(base, "petstore-rep", NAME, DAY);
		// A deal needs a line to leave the first stage.
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + id + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":100}", "petstore-rep");

		report = run("deals-board", base, List.of(
			Map.of("name", "manager", "path", BOARD, "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(
					wait(CARD),
					eval("window.__laneBefore = " + LANE),
					eval("window.__menus = document.querySelectorAll('.juneau-board-menu-button').length"),
					eval(CARD + ".querySelector('.juneau-board-menu-button').click()"),
					wait("document.querySelector('.juneau-board-menu [role=menuitem]')"),
					eval("[...document.querySelectorAll('.juneau-board-menu [role=menuitem]')].find(i => i.textContent.includes('Qualified')).click()"),
					wait("(() => { const c = " + CARD + "; return c && c.closest('.juneau-board-cell').getAttribute('data-lane') === 'QUALIFIED'; })()")),
				"queries", Map.of("menus", "window.__menus", "before", "window.__laneBefore", "after", LANE,
					"rows", "document.querySelectorAll('.juneau-board-row-head').length")),
			Map.of("name", "reload", "path", BOARD, "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(wait(CARD)),
				"queries", Map.of("lane", LANE)),
			Map.of("name", "toggle", "path", BOARD, "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(
					wait(CARD),
					eval("document.querySelector('[data-view=table]').click()"),
					wait("[...document.querySelectorAll('.juneau-board-card')].every(c => c.offsetParent === null)"),
					eval("window.__tableUrl = location.search"),
					eval("document.querySelector('[data-view=board]').click()"),
					wait(CARD)),
				"queries", Map.of("tableUrl", "window.__tableUrl", "boardUrl", "location.search")),
			Map.of("name", "detail", "path", BOARD, "headers", Map.of("Authorization", "Bearer petstore-manager"),
				"actions", List.of(
					wait(CARD),
					eval(CARD + ".focus()"),
					eval(CARD + ".dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', bubbles: true}))"),
					wait("document.querySelector('dialog[open]')")),
				"queries", Map.of("dialog", "document.querySelectorAll('dialog[open]').length")),
			Map.of("name", "viewer", "path", BOARD, "headers", Map.of("Authorization", "Bearer petstore-viewer"),
				"actions", List.of(
					wait(CARD),
					eval(CARD + ".querySelector('.juneau-board-menu-button')?.click()"),
					wait("document.querySelector('.juneau-board-menu [role=menuitem]')")),
				"queries", Map.of("moves", "[...document.querySelectorAll('.juneau-board-menu [role=menuitem]')].filter(i => i.textContent.includes('Qualified')).length",
					"items", "document.querySelectorAll('.juneau-board-menu [role=menuitem]').length",
					"cards", "document.querySelectorAll('.juneau-board-card').length"))));
	}

	@Test void a01_aManagerSeesTheDealAndMovesItWithTheMenu() {
		var c = assertClean(report, "manager");
		assertTrue(((Number)query(c, "menus")).intValue() > 0, "a manager can move cards");
		assertTrue(((Number)query(c, "rows")).intValue() > 0, "swimlane rows render");
		assertNotEquals(query(c, "before"), query(c, "after"));
		assertEquals("QUALIFIED", query(c, "after"));
	}

	@Test void a02_theMoveSurvivesAReload() {
		var c = assertClean(report, "reload");
		assertEquals("QUALIFIED", query(c, "lane"));
	}

	@Test void a03_theViewSwitchesByTheUrl() {
		var c = assertClean(report, "toggle");
		assertFalse(String.valueOf(query(c, "tableUrl")).contains("view(board)"), String.valueOf(query(c, "tableUrl")));
		assertTrue(String.valueOf(query(c, "boardUrl")).contains("view(board)"), String.valueOf(query(c, "boardUrl")));
	}

	@Test void a04_enterOnACardOpensTheDetailDialog() {
		var c = assertClean(report, "detail");
		assertEquals(1, ((Number)query(c, "dialog")).intValue());
	}

	@Test void b01_aViewerSeesCardsButNoMoveItems() {
		var c = assertClean(report, "viewer");
		assertEquals(0, ((Number)query(c, "moves")).intValue());
		assertTrue(((Number)query(c, "cards")).intValue() > 0);
	}
}
