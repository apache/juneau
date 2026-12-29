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
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The activity timeline in the real browser: a deal's Activity page shows the grouped feed, the chips filter it, a Markdown note paints elements while a note with a script tag paints as text, and a
 * pet's History page paints its audit entries.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreTimeline_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String REP = "petstore-rep";
	private static final String MGR = "petstore-manager";
	private static final String ENTRY = ".juneau-view-timeline-entry";
	private static final String CHIP = ".juneau-view-timeline-chip";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static void note(String base, long deal, String kind, String subject, String body) throws Exception {
		var json = Map.of("timeline", true, "kind", kind, "subject", subject, "body", body);
		PetstoreTestServer.consoleCall(base, "POST", "/console/activities/for/deal/" + deal, Json.of(json), REP);
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var deal = PetstoreTestServer.addDeal(base, REP, "Timeline deal", "2033-05-03");
		note(base, deal, "NOTE", "markdown note", "**bold** text\n\n- first\n- second\n\nSee [the summary](/console/deals/" + deal + "/summary).");
		note(base, deal, "NOTE", "script note", "<script>window.__pwned = true</script> plain words");
		note(base, deal, "CALL", "the call", "rang them");
		var pet = PetstoreTestServer.consoleCall(base, "POST", "/console/pets", "{\"name\":\"Timeline pet\",\"price\":3}", MGR).getMap("row").getLong("id");

		var path = "/console/deals/" + deal + "/activity";
		var loaded = "document.querySelectorAll('" + ENTRY + "').length >= 3";
		report = run("timeline", base, List.of(
			Map.of("name", "feed", "path", path, "headers", Map.of("Authorization", "Bearer " + REP),
				"actions", List.of(
					wait(loaded)),
				"queries", Map.of(
					"entries", "document.querySelectorAll('" + ENTRY + "').length",
					"olderHidden", "!document.querySelector('.juneau-view-timeline-older') || document.querySelector('.juneau-view-timeline-older').hidden",
					"dayHeads", "document.querySelectorAll('.juneau-view-timeline-dayhead').length",
					"chips", "document.querySelectorAll('" + CHIP + "').length",
					"composeButtons", "document.querySelectorAll('.juneau-view-timeline-composebtn').length",
					"pwned", "!!window.__pwned")),
			Map.of("name", "rendering", "path", path, "headers", Map.of("Authorization", "Bearer " + REP),
				"actions", List.of(
					wait(loaded),
					Map.of("evaluate", "[...document.querySelectorAll('" + ENTRY + " .juneau-view-timeline-more')].forEach(b => b.click())")),
				"queries", Map.of(
					"strong", "!![...document.querySelectorAll('" + ENTRY + " strong')].find(e => e.textContent === 'bold')",
					"listItems", "document.querySelectorAll('" + ENTRY + " li').length",
					"link", "(document.querySelector('" + ENTRY + " a[href^=\"/console/deals/\"]') || {}).textContent || ''",
					"scriptElements", "document.querySelectorAll('" + ENTRY + " script').length",
					"pwned", "!!window.__pwned")),
			Map.of("name", "chips", "path", path, "headers", Map.of("Authorization", "Bearer " + REP),
				"actions", List.of(
					wait(loaded),
					Map.of("evaluate", "[...document.querySelectorAll('" + CHIP + "')].find(b => b.textContent.trim() === 'Call').click()"),
					wait("document.querySelectorAll('" + ENTRY + "').length === 1")),
				"queries", Map.of(
					"count", "document.querySelectorAll('" + ENTRY + "').length",
					"text", "document.querySelector('" + ENTRY + "').textContent")),
			Map.of("name", "history", "path", "/console/pets/" + pet + "/history", "headers", Map.of("Authorization", "Bearer " + MGR),
				"actions", List.of(wait("document.querySelectorAll('" + ENTRY + "').length >= 1")),
				"queries", Map.of(
					"count", "document.querySelectorAll('" + ENTRY + "').length",
					"chips", "document.querySelectorAll('" + CHIP + "').length"))));
	}

	// Load older is covered in the views JS harness: the demo store's clock is fixed, so every entry created here shares one instant and a feed never pages.
	@Test void a01_theFeedGroupsByDay() {
		var c = assertClean(report, "feed");
		assertEquals(3, ((Number)query(c, "entries")).intValue());
		assertEquals(true, query(c, "olderHidden"));
		assertTrue(((Number)query(c, "dayHeads")).intValue() >= 1);
		assertEquals(6 + 1, ((Number)query(c, "chips")).intValue());
	}

	@Test void a02_aRepSeesTheComposerButtons() {
		assertEquals(3, ((Number)query(assertClean(report, "feed"), "composeButtons")).intValue());
	}

	@Test void b01_markdownPaintsElementsAndAScriptNotePaintsAsText() {
		var c = assertClean(report, "rendering");
		assertEquals(true, query(c, "strong"));
		assertTrue(((Number)query(c, "listItems")).intValue() >= 2);
		assertEquals("the summary", query(c, "link"));
		assertEquals(0, ((Number)query(c, "scriptElements")).intValue());
		assertEquals(false, query(c, "pwned"));
	}

	@Test void c01_aChipFiltersTheFeed() {
		var c = assertClean(report, "chips");
		assertEquals(1, ((Number)query(c, "count")).intValue());
		assertTrue(String.valueOf(query(c, "text")).contains("the call"));
	}

	@Test void d01_thePetHistoryPaintsItsAuditEntriesWithoutChips() {
		var c = assertClean(report, "history");
		assertTrue(((Number)query(c, "count")).intValue() >= 1);
		assertEquals(0, ((Number)query(c, "chips")).intValue());
	}
}
