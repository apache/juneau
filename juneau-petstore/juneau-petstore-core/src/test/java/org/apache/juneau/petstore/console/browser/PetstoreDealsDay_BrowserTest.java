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
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Deals page's {@code day} URL-state directive in the real browser: {@code ?state=day(YYYY-MM-DD)} filters the
 * server-mode table to the deals expected to close that day, survives a reload, follows a history push and back/forward
 * over it, composes with the ribbon's preset filter, and ignores a malformed value.
 *
 * <p>
 * The {@code window} directive on the same table is covered too: {@code ?state=window(start=...;end=...)} keeps the
 * deals whose expected close falls between the two days (either bound alone is open on the other side), survives a
 * reload, follows history, and composes with {@code day}.
 */
@Covers(value="url-state", pages="/console/deals")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealsDay_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String QUERY = "/console/deals/query";
	private static final String ROW_IDS = "[...document.querySelectorAll('#deals tbody tr[data-juneau-row-id]')].map(tr => tr.getAttribute('data-juneau-row-id')).sort((a, b) => a - b).join(',')";
	private static final String ROW_COUNT = "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]').length";

	private static Map<String,Map<String,Object>> report;

	/** Two far-future days (the seed has no deals there), each carrying deals of our own. */
	private static final String DAY_A = "2033-02-01";
	private static final String DAY_B = "2033-02-02";

	/** Four deals of our own on far-future days: W1 and W2 inside {@code [W1, W3]}, W3 on its edge, W4 outside it. */
	private static final String W1 = "2033-01-10";
	private static final String W2 = "2033-01-12";
	private static final String W3 = "2033-01-14";
	private static final String W4 = "2033-01-20";

	private static String idsA;
	private static String idsB;
	private static String idsW1toW3;
	private static String idsFromW2;
	private static String idsW2;
	private static String idsW4;
	private static Set<String> ours;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 15000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** Waits for the table to show exactly {@code ids}. */
	private static Map<String,Object> showing(String ids) {
		return wait("(() => { try { return " + ROW_IDS + " === '" + ids + "'; } catch (e) { return false; } })()");
	}

	private static String ids(Long... ids) {
		return Arrays.stream(ids).sorted().map(String::valueOf).collect(Collectors.joining(","));
	}

	private static String inWindow(String from, String to) {
		return "window(" + (from == null ? "" : "start=" + from) + (from != null && to != null ? ";" : "") + (to == null ? "" : "end=" + to) + ")";
	}

	private static String search(String day) {
		return "?state=day(" + day + ")";
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var a1 = PetstoreTestServer.addDeal(base, null, "Day A one", DAY_A);
		var a2 = PetstoreTestServer.addDeal(base, null, "Day A two", DAY_A);
		var b1 = PetstoreTestServer.addDeal(base, null, "Day B one", DAY_B);
		var w1 = PetstoreTestServer.addDeal(base, null, "Window one", W1);
		var w2 = PetstoreTestServer.addDeal(base, null, "Window two", W2);
		var w3 = PetstoreTestServer.addDeal(base, null, "Window three", W3);
		var w4 = PetstoreTestServer.addDeal(base, null, "Window four", W4);
		idsA = ids(a1, a2);
		idsB = ids(b1);
		idsW1toW3 = ids(w1, w2, w3);
		idsFromW2 = ids(w2, w3, w4);
		idsW2 = ids(w2);
		idsW4 = ids(w4);
		ours = Stream.of(a1, a2, b1, w1, w2, w3, w4).map(String::valueOf).collect(Collectors.toSet());

		report = run("deals-day", base, List.of(
			Map.of("name", "link", "path", "/console/deals" + search(DAY_A), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(showing(idsA)),
				"queries", Map.of(
					"registered", "window.JuneauViews.urlState.hasDirective('day')",
					"ids", ROW_IDS,
					"search", "location.search")),
			Map.of("name", "none", "path", "/console/deals", "capture", QUERY, "waitUntil", "load",
				"actions", List.of(wait(ROW_COUNT + " > 0")),
				"queries", Map.of("search", "location.search", "count", ROW_COUNT, "ids", ROW_IDS)),
			Map.of("name", "malformed", "path", "/console/deals?state=day(not-a-date)", "capture", QUERY, "waitUntil", "load",
				"actions", List.of(wait(ROW_COUNT + " > 0")),
				"queries", Map.of("search", "location.search", "count", ROW_COUNT, "ids", ROW_IDS)),
			Map.of("name", "impossible", "path", "/console/deals?state=day(2031-02-30)", "capture", QUERY, "waitUntil", "load",
				"actions", List.of(wait(ROW_COUNT + " > 0")),
				"queries", Map.of("count", ROW_COUNT, "ids", ROW_IDS)),
			Map.of("name", "history", "path", "/console/deals" + search(DAY_A), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(
					showing(idsA),
					// The page has no day control, so the push is the one a link would make: a new entry, then the popstate the toolkit listens for.
					eval("history.pushState(null, '', location.pathname + '" + search(DAY_B) + "'); window.dispatchEvent(new PopStateEvent('popstate'));"),
					showing(idsB),
					eval("window.__afterPush = location.search"),
					Map.of("back", true),
					showing(idsA),
					eval("window.__afterBack = location.search"),
					Map.of("forward", true),
					showing(idsB)),
				"queries", Map.of(
					"afterPush", "window.__afterPush",
					"afterBack", "window.__afterBack",
					"search", "location.search",
					"ids", ROW_IDS)),
			Map.of("name", "reload", "path", "/console/deals" + search(DAY_B), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(showing(idsB), Map.of("reload", true), showing(idsB)),
				"queries", Map.of("search", "location.search", "ids", ROW_IDS)),
			// The seeded open preset keeps our lead-stage deals; the Won preset replaces it, and no deal of ours has won.
			Map.of("name", "ribbon", "path", "/console/deals" + search(DAY_A), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(
					showing(idsA),
					Map.of("selectLabel", List.of(".juneau-config-ribbon-filters", "Won")),
					showing("")),
				"queries", Map.of("search", "location.search", "ids", ROW_IDS)),
			Map.of("name", "window", "path", "/console/deals?state=" + inWindow(W1, W3), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(showing(idsW1toW3)),
				"queries", Map.of(
					"registered", "window.JuneauViews.urlState.hasDirective('window')",
					"ids", ROW_IDS,
					"search", "location.search")),
			Map.of("name", "window-open", "path", "/console/deals?state=" + inWindow(W2, null), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(wait("(() => { const ids = " + ROW_IDS + ".split(','); return ['" + String.join("','", idsFromW2.split(",")) + "'].every(i => ids.includes(i)); })()")),
				"queries", Map.of("ids", ROW_IDS)),
			Map.of("name", "window-history", "path", "/console/deals?state=" + inWindow(W1, W3), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(
					showing(idsW1toW3),
					eval("history.pushState(null, '', location.pathname + '?state=" + inWindow(W4, W4) + "'); window.dispatchEvent(new PopStateEvent('popstate'));"),
					showing(idsW4),
					eval("window.__afterPush = location.search"),
					Map.of("back", true),
					showing(idsW1toW3),
					eval("window.__afterBack = location.search"),
					Map.of("forward", true),
					showing(idsW4)),
				"queries", Map.of("afterPush", "window.__afterPush", "afterBack", "window.__afterBack", "search", "location.search", "ids", ROW_IDS)),
			Map.of("name", "window-reload", "path", "/console/deals?state=" + inWindow(W1, W3), "capture", QUERY, "waitUntil", "load",
				"actions", List.of(showing(idsW1toW3), Map.of("reload", true), showing(idsW1toW3)),
				"queries", Map.of("search", "location.search", "ids", ROW_IDS)),
			Map.of("name", "window-day", "path", "/console/deals?state=" + inWindow(W1, W3) + ";day(" + W2 + ")", "capture", QUERY, "waitUntil", "load",
				"actions", List.of(showing(idsW2)),
				"queries", Map.of("ids", ROW_IDS)),
			Map.of("name", "window-bad", "path", "/console/deals?state=window(start=garbage;end=nonsense)", "capture", QUERY, "waitUntil", "load",
				"actions", List.of(wait(ROW_COUNT + " > 0")),
				"queries", Map.of("ids", ROW_IDS))));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the directive
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_directiveIsRegisteredAndALinkFiltersTheTable() {
		var c = assertClean(report, "link");
		assertEquals(true, query(c, "registered"));
		assertEquals(idsA, query(c, "ids"));
		assertDay(DAY_A, query(c, "search"));
	}

	@Test void a02_theRequestCarriesTheDay() {
		var c = assertClean(report, "link");
		assertTrue(urls(c).stream().anyMatch(u -> u.contains("day=" + DAY_A)), () -> urls(c).toString());
	}

	@Test void a03_noDirectiveMeansNoFilter() {
		var c = assertClean(report, "none");
		assertFalse(String.valueOf(query(c, "search")).contains("day("), () -> String.valueOf(query(c, "search")));
		assertTrue(urls(c).stream().noneMatch(u -> u.contains("day=")), () -> urls(c).toString());
		assertNoneOurs(c);
	}

	@Test void a04_malformedValueIsIgnored() {
		var c = assertClean(report, "malformed");
		assertTrue(urls(c).stream().noneMatch(u -> u.contains("day=")), () -> urls(c).toString());
		assertNoneOurs(c);
	}

	@Test void a05_anImpossibleDateIsIgnored() {
		var c = assertClean(report, "impossible");
		assertTrue(urls(c).stream().noneMatch(u -> u.contains("day=")), () -> urls(c).toString());
		assertNoneOurs(c);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - history, reload, ribbon
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_pushBackForwardFollowTheAddress() {
		var c = assertClean(report, "history");
		assertDay(DAY_B, query(c, "afterPush"));
		assertDay(DAY_A, query(c, "afterBack"));
		assertDay(DAY_B, query(c, "search"));
		assertEquals(idsB, query(c, "ids"));
	}

	@Test void b02_reloadKeepsTheDay() {
		var c = assertClean(report, "reload");
		assertDay(DAY_B, query(c, "search"));
		assertEquals(idsB, query(c, "ids"));
	}

	@Test void b03_ribbonPresetAndsWithTheDay() {
		var c = assertClean(report, "ribbon");
		assertEquals("", query(c, "ids"));
		assertDay(DAY_A, query(c, "search"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the window directive
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_windowLinkKeepsTheDealsBetweenTheBounds() {
		var c = assertClean(report, "window");
		assertEquals(true, query(c, "registered"));
		assertEquals(idsW1toW3, query(c, "ids"));
		assertTrue(String.valueOf(query(c, "search")).contains(inWindow(W1, W3)), () -> String.valueOf(query(c, "search")));
		assertTrue(urls(c).stream().anyMatch(u -> u.contains("start=" + W1) && u.contains("end=" + W3)), () -> urls(c).toString());
	}

	@Test void d02_oneBoundIsOpenOnTheOtherSide() {
		var c = assertClean(report, "window-open");
		var shown = Set.of(String.valueOf(query(c, "ids")).split(","));
		assertTrue(shown.containsAll(Set.of(idsFromW2.split(","))), shown.toString());
		assertFalse(shown.contains(idsW1toW3.split(",")[0]), "the deal before the open bound is out: " + shown);
		assertTrue(urls(c).stream().anyMatch(u -> u.contains("start=" + W2) && ! u.contains("end=")), () -> urls(c).toString());
	}

	@Test void d03_pushBackForwardFollowTheAddress() {
		var c = assertClean(report, "window-history");
		assertTrue(String.valueOf(query(c, "afterPush")).contains(inWindow(W4, W4)), () -> String.valueOf(query(c, "afterPush")));
		assertTrue(String.valueOf(query(c, "afterBack")).contains(inWindow(W1, W3)), () -> String.valueOf(query(c, "afterBack")));
		assertTrue(String.valueOf(query(c, "search")).contains(inWindow(W4, W4)), () -> String.valueOf(query(c, "search")));
		assertEquals(idsW4, query(c, "ids"));
	}

	@Test void d04_reloadKeepsTheWindow() {
		var c = assertClean(report, "window-reload");
		assertTrue(String.valueOf(query(c, "search")).contains(inWindow(W1, W3)), () -> String.valueOf(query(c, "search")));
		assertEquals(idsW1toW3, query(c, "ids"));
	}

	@Test void d05_windowAndsWithTheDay() {
		assertEquals(idsW2, query(assertClean(report, "window-day"), "ids"));
	}

	@Test void d06_unusableBoundsAreIgnored() {
		var c = assertClean(report, "window-bad");
		assertNoneOurs(c);
	}

	/** The page shows the unfiltered first page, where none of the far-future deals of ours appear. */
	private static void assertNoneOurs(Map<String,Object> c) {
		var shown = String.valueOf(query(c, "ids"));
		assertFalse(shown.isEmpty(), "the table shows rows");
		for (var id : shown.split(","))
			assertFalse(ours.contains(id), () -> "unfiltered page must not be narrowed to our deals: " + shown);
	}

	/** The address carries {@code day(day)} among whatever other state the page keeps there. */
	private static void assertDay(String day, Object search) {
		assertTrue(String.valueOf(search).contains("day(" + day + ")"), () -> String.valueOf(search));
	}

	@SuppressWarnings({
		"unchecked" // requests is a JSON array of {url, method, postData}.
	})
	private static List<String> urls(Map<String,Object> c) {
		return ((List<Map<String,Object>>) c.get("requests")).stream().map(r -> String.valueOf(r.get("url"))).toList();
	}
}
