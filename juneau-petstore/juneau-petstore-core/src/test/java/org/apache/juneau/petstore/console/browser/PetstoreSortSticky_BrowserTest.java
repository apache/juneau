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
 * Multi-key sorting and the sticky header on the Petstore pages, in the real browser: a two-key sort from a link is sent
 * to the server in order, a shared link carries three keys, the saved-filter dropdown restores a sort, and the Audit page's declared height bounds its scroll region.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreSortSticky_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String QUERY = "/console/deals/query";
	private static final String ROWS = "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]').length";
	private static final String NUMERALS = "[...document.querySelectorAll('#deals thead th')].map(h => { const n = h.querySelector('.juneau-view-sort-pos'); return n ? n.textContent : '-'; }).join('')";
	private static final String AMOUNT_SORT = "#deals thead tr:first-child th:has(.dt-column-title:text-is(\"Amount (USD)\")) span.dt-column-order";
	private static final String SCROLLER = "document.querySelector('#deals').closest('.dt-layout-cell')";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 20000);
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var rows = wait(ROWS + " > 0");

		// B4 in server mode: two keys from the link open the table, then Shift+click adds a third.
		var preset = Map.<String,Object>of("name", "preset", "path", "/console/deals?state=sort(stage=asc,expectedClose=desc)", "waitUntil", "load", "capture", QUERY,
			"actions", List.of(rows, Map.of("evaluate", "window.__first = " + NUMERALS),
				Map.of("shiftClick", AMOUNT_SORT), wait(NUMERALS + ".replace(/-/g, '').length === 3")),
			"queries", Map.of("first", "window.__first", "numerals", NUMERALS));

		// B5: three keys in the link survive the load and a reload.
		var link = Map.<String,Object>of("name", "link", "path", "/console/deals?state=sort(stage=asc,expectedClose=desc,name=asc)", "waitUntil", "load", "capture", QUERY,
			"actions", List.of(rows, Map.of("reload", true), rows),
			"queries", Map.of("numerals", NUMERALS));

		// B9: the dropdown restores each preset's sort; an added key marks the filter edited.
		var dropdown = Map.<String,Object>of("name", "dropdown", "path", "/console/deals", "waitUntil", "load",
			"actions", List.of(rows,
				Map.of("selectLabel", List.of(".juneau-config-ribbon-filters", "In negotiation")),
				wait(NUMERALS + ".replace(/-/g, '').length <= 1"),
				Map.of("evaluate", "window.__one = " + NUMERALS),
				Map.of("shiftClick", AMOUNT_SORT),
				wait(NUMERALS + ".replace(/-/g, '').length === 2"),
				Map.of("evaluate", "window.__edited = [...document.querySelectorAll('.juneau-config-ribbon-filters option')].map(o => o.textContent).join('|')"),
				Map.of("selectLabel", List.of(".juneau-config-ribbon-filters", "Won")),
				wait(NUMERALS + ".replace(/-/g, '').length <= 1"),
				Map.of("selectLabel", List.of(".juneau-config-ribbon-filters", "In negotiation")),
				wait(NUMERALS + ".replace(/-/g, '').length <= 1")),
			"queries", Map.of("one", "window.__one", "edited", "window.__edited", "restored", NUMERALS));

		// Sticky header: the default on a long table, and the Audit page's own bound.
		var sticky = Map.<String,Object>of("name", "sticky", "path", "/console/deals", "waitUntil", "load", "viewport", List.of(1280, 800),
			"actions", List.of(rows, wait(SCROLLER + ".scrollHeight > " + SCROLLER + ".clientHeight")),
			"queries", Map.of("bounded", SCROLLER + ".clientHeight <= window.innerHeight",
				"pinned", "getComputedStyle(document.querySelector('#deals thead th')).position"));
		var audit = Map.<String,Object>of("name", "audit", "path", "/console/ops/audit", "waitUntil", "load", "viewport", List.of(1280, 800),
			"actions", List.of(wait("document.querySelector('#audit tbody tr td')")),
			"queries", Map.of("height", "(() => { const c = document.querySelector('#audit').closest('.dt-layout-cell'); return Math.round(c.getBoundingClientRect().height); })()",
				"maxHeight", "(() => { const c = document.querySelector('#audit').closest('.dt-layout-cell'); return getComputedStyle(c).maxHeight; })()"));

		// B6: at twice the pixel density in a narrow window the numeral stays inside its header cell.
		var zoom = Map.<String,Object>of("name", "zoom", "path", "/console/deals?state=sort(accountName=asc,expectedClose=desc,name=asc)", "waitUntil", "load",
			"viewport", List.of(1400, 450), "deviceScaleFactor", 2,
			"actions", List.of(rows),
			"queries", Map.of("fits", "[...document.querySelectorAll('#deals thead th .juneau-view-sort-pos')].every(n => { const h = n.closest('th').getBoundingClientRect(), r = n.getBoundingClientRect(); return r.right <= h.right + 1 && r.left >= h.left - 1; })",
				"count", "document.querySelectorAll('#deals thead th .juneau-view-sort-pos').length"));

		// Two keys by shift-click: numerals 1 and 2 are visible and each sits inside its own header cell.
		var pair = Map.<String,Object>of("name", "pair", "path", "/console/deals?state=sort(stage=asc)", "waitUntil", "load",
			"actions", List.of(rows, Map.of("shiftClick", AMOUNT_SORT), wait(NUMERALS + ".replace(/-/g, '').length === 2")),
			"queries", Map.of("texts", "[...document.querySelectorAll('#deals thead th .juneau-view-sort-pos')].map(n => n.textContent).sort().join(',')",
				"visible", "[...document.querySelectorAll('#deals thead th .juneau-view-sort-pos')].every(n => { const r = n.getBoundingClientRect(); return r.width > 0 && r.height > 0 && getComputedStyle(n).visibility !== 'hidden'; })",
				"inside", "[...document.querySelectorAll('#deals thead th .juneau-view-sort-pos')].every(n => { const h = n.closest('th').getBoundingClientRect(), r = n.getBoundingClientRect(); return r.left >= h.left - 1 && r.right <= h.right + 1 && r.top >= h.top - 1 && r.bottom <= h.bottom + 1; })"));

		report = run("sort-sticky", base, List.of(preset, link, dropdown, sticky, audit, zoom, pair));
	}

	@SuppressWarnings({
		"unchecked" // requests is a JSON array of {url, method, postData}.
	})
	private static List<Map<String,Object>> requests(String name) {
		return (List<Map<String,Object>>) assertClean(report, name).get("requests");
	}

	private static String q(String name, String key) {
		return String.valueOf(query(assertClean(report, name), key));
	}

	private static List<?> lastOrder(String name) throws Exception {
		var reqs = requests(name);
		var body = Json.to((String) reqs.get(reqs.size() - 1).get("postData"), Map.class);
		return (List<?>) body.get("order");
	}

	@Test void a01_linkOpensWithTwoNumeralsAndSendsTwoKeys() throws Exception {
		assertEquals(2, ((List<?>)Json.to((String) requests("preset").get(0).get("postData"), Map.class).get("order")).size());
		assertEquals(2, q("preset", "first").replace("-", "").length());
	}

	@Test void a02_shiftClickAddsAThirdKey() throws Exception {
		assertEquals(3, lastOrder("preset").size());
		assertEquals(3, q("preset", "numerals").replace("-", "").length());
	}

	@Test void b01_threeKeysInTheLinkSurviveALoadAndAReload() throws Exception {
		assertEquals(3, q("link", "numerals").replace("-", "").length());
		assertEquals(3, lastOrder("link").size());
	}

	@Test void c01_dropdownRestoresTheSortAndAnAddedKeyMarksItEdited() {
		assertTrue(q("dropdown", "one").replace("-", "").length() <= 1, q("dropdown", "one"));
		assertTrue(q("dropdown", "edited").contains("(edited)"), q("dropdown", "edited"));
		assertTrue(q("dropdown", "restored").replace("-", "").length() <= 1, q("dropdown", "restored"));
	}

	@Test void d01_dealsHeaderPinsInsideABoundedRegion() {
		assertEquals("true", q("sticky", "bounded"));
		assertEquals("sticky", q("sticky", "pinned"));
	}

	@Test void d02_auditRegionIsBoundedAtFortyViewportHeight() {
		assertEquals("320px", q("audit", "maxHeight"));
		assertTrue(Integer.parseInt(q("audit", "height")) <= 320, q("audit", "height"));
	}

	@Test void f01_numeralsFitAtTwiceThePixelDensityInANarrowWindow() {
		assertEquals("3", q("zoom", "count"));
		assertEquals("true", q("zoom", "fits"));
	}

	@Test void a08_shiftClickedNumeralsOneAndTwoStayInsideTheirHeaderCells() {
		assertEquals("1,2", q("pair", "texts"));
		assertEquals("true", q("pair", "visible"));
		assertEquals("true", q("pair", "inside"));
	}
}
