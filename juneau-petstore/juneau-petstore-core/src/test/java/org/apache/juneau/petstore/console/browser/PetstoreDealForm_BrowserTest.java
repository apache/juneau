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
 * The Deals "+ Add deal" form in the real browser: the ribbon item opens one dialog with three sections (account,
 * contact and deal details, first line) and no review step, its Confirm posts every field in one write, closes the
 * dialog, shows the success banner under the ribbon and redraws the table with the new deal.
 */
@Covers(value="confirm-dialogs", pages="/console/deals")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealForm_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String TOP = "(() => { const d = document.querySelectorAll('[role=dialog]'); return d[d.length - 1]; })()";
	private static final String ADD_DEAL = "[...document.querySelectorAll('.juneau-view-ribbon-btn')].find(b => b.getAttribute('aria-label') === '+ Add deal')";
	private static final String FIELD = "(n => document.querySelector('[data-juneau-form-field=' + n + ']'))";
	private static final String ROWS = "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]')";

	private static final String DAY = "2034-05-06";
	private static final String NAME = "Form deal";

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 8000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** Sets a form field's value the way a user's edit does. */
	private static String set(String field, String value) {
		return "(() => { const f = " + FIELD + "('" + field + "'); f.value = '" + value + "';"
			+ " f.dispatchEvent(new Event('input', {bubbles: true})); f.dispatchEvent(new Event('change', {bubbles: true})); })()";
	}

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> form(String name, List<Integer> viewport) {
		return Map.of("name", name, "path", "/console/deals?state=day(" + DAY + ")", "capture", "/console/deals", "viewport", viewport,
			"actions", List.of(
				wait(ADD_DEAL + " && !!document.querySelector('#deals')"),
				eval(ADD_DEAL + ".click()"),
				wait("document.querySelector('[data-juneau-form-field=accountId]')"),
				eval("window.__title = " + TOP + ".querySelector('h2, [class*=title]').textContent"),
				eval("window.__fields = JSON.stringify([..." + TOP + ".querySelectorAll('[data-juneau-form-field]')].map(e => e.getAttribute('data-juneau-form-field')))"),
				eval("window.__dateType = " + FIELD + "('expectedClose').type"),
				eval("window.__dialogs = document.querySelectorAll('[role=dialog]').length"),
				eval("window.__fits = (r => r.left >= 0 && r.right <= window.innerWidth + 1)(" + TOP + ".getBoundingClientRect())"),
				eval(set("accountId", "1")),
				eval(set("contactId", "2")),
				eval(set("name", NAME + " " + name)),
				eval(set("expectedClose", DAY)),
				eval(set("petId", "1")),
				eval(set("quantity", "2")),
				eval(set("unitPrice", "10")),
				wait(TOP + ".querySelector('.juneau-view-dialog-confirm')"),
				eval(TOP + ".querySelector('.juneau-view-dialog-confirm').click()"),
				wait("document.querySelector('.juneau-view-ribbon-action-outcome[data-state=success]') && " + ROWS + ".length > 0"),
				wait("[..." + ROWS + "].some(r => r.textContent.includes('" + NAME + " " + name + "'))")),
			"queries", Map.of(
				"title", "window.__title", "fields", "window.__fields", "dateType", "window.__dateType", "dialogs", "window.__dialogs", "fits", "window.__fits",
				"backdrops", "document.querySelectorAll('.juneau-view-dialog-backdrop').length",
				"banner", "document.querySelector('.juneau-view-ribbon-action-outcome[data-state=success]')?.textContent ?? null",
				"rows", "[..." + ROWS + "].map(r => r.textContent).join('|')",
				"all", "document.body.textContent"));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("deal-form", base, List.of(form("wide", List.of(1280, 900)), form("narrow", List.of(420, 800))));
	}

	@SuppressWarnings({
		"unchecked" // requests is a JSON array of {url, method, postData}.
	})
	private static void verify(String name) {
		var c = assertClean(report, name);
		assertContains("New deal", String.valueOf(query(c, "title")));
		assertEquals("[\"accountId\",\"contactId\",\"name\",\"expectedClose\",\"petId\",\"quantity\",\"unitPrice\"]", query(c, "fields"));
		assertEquals("date", query(c, "dateType"), "the expected close is a native date control");
		assertEquals(1, ((Number)query(c, "dialogs")).intValue(), "one dialog, not a wizard");
		assertTrue(! String.valueOf(query(c, "all")).contains("Review"), "there is no review step");
		assertEquals(Boolean.TRUE, query(c, "fits"), "the form fits the viewport");
		var posted = ((List<Map<String,Object>>)c.get("requests")).stream()
			.filter(r -> "POST".equals(r.get("method")) && String.valueOf(r.get("url")).endsWith("/console/deals")).toList();
		assertSize(1, posted);
		var body = new JsonMap(String.valueOf(posted.get(0).get("postData")));
		var fields = body.containsKey("fields") ? body.getMap("fields") : body;
		assertEquals("1", fields.getString("accountId"));
		assertEquals("2", fields.getString("contactId"));
		assertEquals(NAME + " " + name, fields.getString("name"));
		assertEquals(DAY, fields.getString("expectedClose"));
		assertEquals(0, ((Number)query(c, "backdrops")).intValue(), "a committed write closes the dialog");
		assertNotNull(query(c, "banner"), "the outcome is the banner under the ribbon");
		assertContains(NAME + " " + name, String.valueOf(query(c, "rows")));
	}

	@Test void a01_wideViewport() {
		verify("wide");
	}

	@Test void a02_narrowViewport() {
		verify("narrow");
	}
}
