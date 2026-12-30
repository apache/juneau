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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Contacts "+ Add contact" form's account lookup in the real browser: the account field is a combobox, typing
 * searches {@code /console/accounts/lookup}, the arrow keys and Enter pick a hit, and Confirm posts the picked account's
 * id (not the typed text), closes the dialog and shows the success banner.
 */
@Covers(value="confirm-dialogs", pages="/console/contacts")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreContactLookup_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String TOP = "(() => { const d = document.querySelectorAll('[role=dialog]'); return d[d.length - 1]; })()";
	private static final String ADD = "[...document.querySelectorAll('.juneau-view-ribbon-btn')].find(b => b.getAttribute('aria-label') === '+ Add contact')";
	private static final String FIELD = "(n => document.querySelector('[data-juneau-form-field=' + n + ']'))";
	private static final String INPUT = "document.querySelector('.juneau-view-lookup-input')";
	private static final String OPTIONS = "document.querySelectorAll('.juneau-view-lookup-option')";

	private static final String LAST = "Lookup";

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 8000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** Sets a plain text field's value the way a user's edit does. */
	private static String set(String field, String value) {
		return "(() => { const f = " + FIELD + "('" + field + "'); f.value = '" + value + "';"
			+ " f.dispatchEvent(new Event('input', {bubbles: true})); f.dispatchEvent(new Event('change', {bubbles: true})); })()";
	}

	private static String key(String k) {
		return INPUT + ".dispatchEvent(new KeyboardEvent('keydown', {key: '" + k + "', bubbles: true, cancelable: true}))";
	}

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> form(String name, List<Integer> viewport) {
		return Map.of("name", name, "path", "/console/contacts", "capture", "/console/contacts", "viewport", viewport,
			"actions", List.of(
				wait(ADD + " && !!document.querySelector('#contacts')"),
				eval(ADD + ".click()"),
				wait(INPUT),
				eval("window.__urls = []; const f = window.fetch; window.fetch = (u, ...a) => { window.__urls.push(String(u)); return f(u, ...a); }"),
				eval("window.__role = " + INPUT + ".getAttribute('role')"),
				eval("window.__hiddenBefore = " + FIELD + "('accountId').value"),
				eval("window.__fits = (r => r.left >= 0 && r.right <= window.innerWidth + 1)(" + TOP + ".getBoundingClientRect())"),
				eval(INPUT + ".value = 'a'; " + INPUT + ".dispatchEvent(new Event('input', {bubbles: true}))"),
				wait(OPTIONS + ".length > 0"),
				eval("window.__expanded = " + INPUT + ".getAttribute('aria-expanded')"),
				eval(key("ArrowDown")),
				eval("window.__pickedLabel = " + OPTIONS + "[0].querySelector('.juneau-view-lookup-label').textContent"),
				eval(key("Enter")),
				eval("window.__hiddenAfter = " + FIELD + "('accountId').value; window.__textAfter = " + INPUT + ".value"),
				eval("window.__dialogsAfterPick = document.querySelectorAll('[role=dialog]').length"),
				eval(set("firstName", name)),
				eval(set("lastName", LAST)),
				wait(TOP + ".querySelector('.juneau-view-dialog-confirm')"),
				eval(TOP + ".querySelector('.juneau-view-dialog-confirm').click()"),
				wait("document.querySelector('.juneau-view-ribbon-action-outcome[data-state=success]')")),
			"queries", Map.ofEntries(
				Map.entry("role", "window.__role"),
				Map.entry("hiddenBefore", "window.__hiddenBefore"),
				Map.entry("fits", "window.__fits"),
				Map.entry("expanded", "window.__expanded"),
				Map.entry("hiddenAfter", "window.__hiddenAfter"),
				Map.entry("textAfter", "window.__textAfter"),
				Map.entry("pickedLabel", "window.__pickedLabel"),
				Map.entry("dialogsAfterPick", "window.__dialogsAfterPick"),
				Map.entry("urls", "JSON.stringify(window.__urls)"),
				Map.entry("backdrops", "document.querySelectorAll('.juneau-view-dialog-backdrop').length"),
				Map.entry("banner", "document.querySelector('.juneau-view-ribbon-action-outcome[data-state=success]')?.textContent ?? null")));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("contact-lookup", base, List.of(form("Wide", List.of(1280, 900)), form("Narrow", List.of(420, 800))));
	}

	@SuppressWarnings({
		"unchecked" // requests is a JSON array of {url, method, postData}.
	})
	private static void verify(String name) {
		var c = assertClean(report, name);
		assertEquals("combobox", query(c, "role"));
		assertEquals("", query(c, "hiddenBefore"), "nothing is picked until the user picks");
		assertEquals("true", query(c, "expanded"), "the hits list is open while there are hits");
		assertEquals(Boolean.TRUE, query(c, "fits"), "the form fits the viewport");
		var urls = String.valueOf(query(c, "urls"));
		assertContains("/console/accounts/lookup?q=a&limit=20", urls);
		var hidden = String.valueOf(query(c, "hiddenAfter"));
		assertTrue(! hidden.isBlank() && hidden.chars().allMatch(Character::isDigit), "picking stores the account id: " + hidden);
		assertEquals(query(c, "pickedLabel"), query(c, "textAfter"), "the visible text is the picked account's name");
		assertEquals(1, ((Number)query(c, "dialogsAfterPick")).intValue(), "Enter picks and does not submit or close the dialog");
		var posted = ((List<Map<String,Object>>)c.get("requests")).stream()
			.filter(r -> "POST".equals(r.get("method")) && String.valueOf(r.get("url")).endsWith("/console/contacts")).toList();
		assertSize(1, posted);
		var body = new JsonMap(String.valueOf(posted.get(0).get("postData")));
		var fields = body.containsKey("fields") ? body.getMap("fields") : body;
		assertEquals(hidden, fields.getString("accountId"), "the picked id is what is posted");
		assertEquals(name, fields.getString("firstName"));
		assertEquals(0, ((Number)query(c, "backdrops")).intValue(), "a committed write closes the dialog");
		assertNotNull(query(c, "banner"), "the outcome is the banner under the ribbon");
	}

	@Test void a01_wideViewport() {
		verify("Wide");
	}

	@Test void a02_narrowViewport() {
		verify("Narrow");
	}
}
