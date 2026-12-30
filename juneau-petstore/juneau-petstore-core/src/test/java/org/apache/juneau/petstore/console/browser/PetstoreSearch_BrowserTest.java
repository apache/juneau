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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The header search and the command palette in the real browser: the trigger's attributes, the two shortcuts and where
 * they work, opening a record hit from the keyboard, the page's own actions by role, recents, the narrow-screen trigger
 * and the color-scheme command.
 */
@Covers(value="search-palette", pages={"/console/store", "/console/accounts", "/console/deals"})
@HookCovers({"palette", "shortcuts"})
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreSearch_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String TRIGGER = ".jc-header-search";
	private static final String INPUT = ".juneau-palette-input";
	private static final String PALETTE = "document.querySelector('.juneau-palette')";
	private static final String NO_PALETTE = "!document.querySelector('.juneau-palette')";
	private static final String OPTIONS = "[...document.querySelectorAll('.juneau-palette-option')]";

	/** A keydown on the focused element, with the platform's modifier for {@code mod}. */
	private static String key(String k, boolean mod) {
		return "(() => { const mac = /Mac/i.test(navigator.platform); (document.activeElement || document.body).dispatchEvent(new KeyboardEvent('keydown', { key: '" + k
			+ "', bubbles: true, cancelable: true" + (mod ? ", metaKey: mac, ctrlKey: !mac" : "") + " })); })()";
	}

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** An account name the search itself returns, so the case needs no seeded name. */
	private static final String ACCOUNT_NAME =
		"(async () => { const r = await fetch('/console/search?q=an', { headers: { 'Accept': 'application/json' } });"
		+ " window.__acct = (await r.json()).groups.find(g => g.id === 'accounts').hits[0].title; })()";

	private static Map<String,Map<String,Object>> report;

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("search", base, List.of(
			Map.of("name", "trigger", "waitUntil", "networkidle", "path", "/console/store",
				"actions", List.of(
					wait("document.querySelector('" + TRIGGER + "')"),
					eval("window.__attrs = [document.querySelector('" + TRIGGER + "').getAttribute('aria-haspopup'), document.querySelector('" + TRIGGER + "').getAttribute('aria-keyshortcuts')]"),
					Map.of("click", TRIGGER),
					wait(PALETTE),
					eval("window.__focus = document.activeElement.className"),
					Map.of("press", List.of(INPUT, "Escape")),
					wait(NO_PALETTE),
					eval("window.__back = document.activeElement.className")),
				"queries", Map.of("attrs", "window.__attrs", "focus", "window.__focus", "back", "window.__back")),
			Map.of("name", "shortcuts", "waitUntil", "networkidle", "path", "/console/store",
				"actions", List.of(
					wait("document.querySelector('" + TRIGGER + "')"),
					eval(key("k", true)),
					wait(PALETTE),
					eval("window.__modK = true"),
					Map.of("press", List.of(INPUT, "Escape")),
					wait(NO_PALETTE),
					eval(key("/", false)),
					wait(PALETTE),
					Map.of("press", List.of(INPUT, "Escape")),
					wait(NO_PALETTE),
					// A slash typed into a text field is text, not a shortcut.
					eval("(() => { const i = document.createElement('input'); i.id = 'probe-field'; i.type = 'text'; document.body.appendChild(i); i.focus(); })()"),
					eval(key("/", false)),
					eval("window.__slashInField = !!document.querySelector('.juneau-palette')"),
					// The mod shortcut works inside a field.
					eval(key("k", true)),
					wait(PALETTE),
					eval("window.__modKInField = true")),
				"queries", Map.of("modK", "window.__modK === true", "slashInField", "window.__slashInField", "modKInField", "window.__modKInField === true")),
			Map.of("name", "open-record", "waitUntil", "networkidle", "path", "/console/store",
				"actions", List.of(
					wait("document.querySelector('" + TRIGGER + "')"),
					eval(ACCOUNT_NAME),
					wait("window.__acct"),
					eval(key("k", true)),
					wait(PALETTE),
					eval("(() => { const i = document.querySelector('" + INPUT + "'); i.value = window.__acct; i.dispatchEvent(new Event('input', { bubbles: true })); })()"),
					wait(OPTIONS + ".some(o => o.querySelector('.juneau-palette-title')?.textContent === window.__acct)"),
					eval("sessionStorage.setItem('probe.groups', [...document.querySelectorAll('.juneau-palette-group-label')].map(g => g.textContent.trim()).join('|'))"),
					// Down until the account's own entry is the active one, then Enter.
					eval("(() => { for (let n = 0; n < 30; n++) { const a = document.querySelector('.juneau-palette-active .juneau-palette-title'); if (a && a.textContent === window.__acct) return; "
						+ "document.querySelector('" + INPUT + "').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true })); } })()"),
					Map.of("press", List.of(INPUT, "Enter")),
					wait("location.pathname === '/console/accounts'")),
				"queries", Map.of("path", "location.pathname", "search", "location.search", "groups", "sessionStorage.getItem('probe.groups')")),
			Map.of("name", "dialog-open", "path", "/console/deals", "headers", Map.of("Authorization", "Bearer petstore-rep"),
				"actions", List.of(
					wait("document.querySelector('.juneau-view-ribbon-btn[aria-label=\"+ Add deal\"]')"),
					Map.of("click", ".juneau-view-ribbon-btn[aria-label=\"+ Add deal\"]"),
					wait("document.querySelector('.juneau-view-dialog')"),
					eval(key("k", true)),
					eval("window.__inDialog = !!document.querySelector('.juneau-palette')")),
				"queries", Map.of("palette", "window.__inDialog")),
			role("rep", "petstore-rep"), role("manager", "petstore-manager"), role("viewer", "petstore-viewer"),
			Map.of("name", "narrow", "waitUntil", "networkidle", "path", "/console/store", "viewport", List.of(420, 800),
				"actions", List.of(wait("document.querySelector('" + TRIGGER + "')")),
				"queries", Map.of("label", "getComputedStyle(document.querySelector('" + TRIGGER + " .jc-header-search-label')).position",
					"kbd", "getComputedStyle(document.querySelector('" + TRIGGER + " .jc-header-search-kbd')).display",
					"name", "document.querySelector('" + TRIGGER + "').getAttribute('aria-label') || document.querySelector('" + TRIGGER + "').textContent.trim()")),
			Map.of("name", "scheme", "waitUntil", "networkidle", "path", "/console/store",
				"actions", List.of(
					wait("document.querySelector('.jc-scheme-toggle button[data-scheme]')"),
					eval("window.__before = document.documentElement.getAttribute('data-jc-scheme')"),
					eval(key("k", true)),
					wait(PALETTE),
					Map.of("fill", List.of(INPUT, "toggle color")),
					wait(OPTIONS + ".some(o => /Toggle color scheme/.test(o.textContent))"),
					eval("(() => { const o = " + OPTIONS + ".find(o => /Toggle color scheme/.test(o.textContent)); o.click(); })()"),
					wait("document.documentElement.getAttribute('data-jc-scheme') !== window.__before")),
				"queries", Map.of("before", "window.__before", "after", "document.documentElement.getAttribute('data-jc-scheme')"))));
	}

	/** The palette's action entries on the Deals page for one role. */
	private static Map<String,Object> role(String name, String token) {
		return Map.of("name", name, "path", "/console/deals", "headers", Map.of("Authorization", "Bearer " + token),
			"actions", List.of(
				wait("document.querySelector('.juneau-view-ribbon-btn')"),
				eval(key("k", true)),
				wait(PALETTE),
				Map.of("fill", List.of(INPUT, "add deal")),
				eval("window.__titles = " + OPTIONS + ".map(o => o.querySelector('.juneau-palette-title')?.textContent)")),
			"queries", Map.of("titles", "window.__titles"));
	}

	@Test void a01_theTriggerAnnouncesItselfAndFocusReturns() {
		var c = assertClean(report, "trigger");
		assertList(query(c, "attrs"), "dialog", "Control+K Meta+K");
		assertContains("juneau-palette-input", String.valueOf(query(c, "focus")));
		assertContains("jc-header-search", String.valueOf(query(c, "back")));
	}

	@Test void b01_theShortcutsOpenOutsideFieldsAndModKWorksInside() {
		var c = assertClean(report, "shortcuts");
		assertEquals(true, query(c, "modK"));
		assertEquals(false, query(c, "slashInField"));
		assertEquals(true, query(c, "modKInField"));
	}

	@Test void c01_aRecordHitOpensFromTheKeyboard() {
		var c = assertClean(report, "open-record");
		assertEquals("/console/accounts", query(c, "path"));
		// The page-tab directive now precedes the search directive, so don't assume search is the first one.
		assertContains("state=", String.valueOf(query(c, "search")));
		assertContains("search(", String.valueOf(query(c, "search")));
		assertContains("Accounts", String.valueOf(query(c, "groups")));
	}

	@Test void d01_theShortcutDoesNotFireOverADialog() {
		assertEquals(false, query(assertClean(report, "dialog-open"), "palette"));
	}

	@Test void e01_addDealIsListedForARepAndManagerButNotAViewer() {
		assertContains("+ Add deal", String.valueOf(query(assertClean(report, "rep"), "titles")));
		assertContains("+ Add deal", String.valueOf(query(assertClean(report, "manager"), "titles")));
		assertTrue(! String.valueOf(query(assertClean(report, "viewer"), "titles")).contains("Add deal"));
	}

	@Test void f01_theNarrowTriggerKeepsOnlyItsSymbolAndAName() {
		var c = assertClean(report, "narrow");
		assertEquals("absolute", query(c, "label"));
		assertEquals("none", query(c, "kbd"));
		assertTrue(! String.valueOf(query(c, "name")).isBlank());
	}

	@Test void g01_theSchemeCommandSwitchesTheScheme() {
		var c = assertClean(report, "scheme");
		assertNotEquals(String.valueOf(query(c, "before")), String.valueOf(query(c, "after")));
	}
}
