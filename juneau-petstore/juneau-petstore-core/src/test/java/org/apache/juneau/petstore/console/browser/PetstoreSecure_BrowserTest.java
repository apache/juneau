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
import org.apache.juneau.commons.settings.*;
import org.apache.juneau.microservice.*;
import org.apache.juneau.petstore.console.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * P13 in the real browser: the "Try it" buttons get 401 without the demo token, 200 with it, 401 with a wrong one.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreSecure_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static Map<String,Map<String,Object>> report;
	private static Map<String,Map<String,Object>> anonymous;

	private static Map<String,Object> click(String token) {
		return Map.of("name", token, "waitUntil", "networkidle", "path", "/console/dev/secure", "allowFailedLoads", true,
			"actions", List.of(
				Map.of("click", "[data-secure-call=\"" + token + "\"]"),
				Map.of("waitFor", "document.getElementById('secure-result').getAttribute('data-status')")),
			"queries", Map.of(
				"status", "document.getElementById('secure-result').getAttribute('data-status')",
				"text", "document.getElementById('secure-result').textContent"));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("secure", base, List.of(click("none"), click("petstore-rep"), click("wrong-token")));

		// With secure on, a browser that sends no token is a viewer: the Deals rows show, with no write controls.
		Settings.get().setGlobal(ConsoleWrites.SECURE_PROPERTY, "true");
		try {
			anonymous = run("secure-anonymous", base, List.of(Map.of("name", "anonymous", "path", "/console/deals", "allowFailedLoads", true,
				"actions", List.of(Map.of("waitFor", "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]').length > 0", "timeoutMs", 10000)),
				"queries", Map.of(
					"rows", "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]').length",
					"add", "[...document.querySelectorAll('.juneau-view-ribbon-btn')].some(b => b.getAttribute('aria-label') === '+ Add deal')",
					"triggers", "document.querySelectorAll('#deals-body .juneau-view-action-trigger').length"))));
		} finally {
			Settings.get().unsetGlobal(ConsoleWrites.SECURE_PROPERTY);
		}
	}

	@Test void a01_noToken401() {
		assertString("401", query(assertClean(report, "none"), "status"));
	}

	@Test void a02_demoToken200NamesRep01() {
		var c = assertClean(report, "petstore-rep");
		assertString("200", query(c, "status"));
		assertContains("rep01", query(c, "text"));
	}

	@Test void a03_wrongToken401() {
		assertString("401", query(assertClean(report, "wrong-token"), "status"));
	}

	@Test void a10_anonymousSecureOnSeesViewerUi() {
		// The pending-changes badge needs an actor, so with the gate on it logs its own 401; nothing else may be logged.
		var c = anonymous.get("anonymous");
		var failures = (List<?>)c.get("jsFailures");
		assertTrue(failures.stream().allMatch(f -> f.toString().contains("401")), () -> "script errors: " + failures);
		assertTrue(((Number)query(c, "rows")).intValue() > 0, "the deals are readable");
		assertEquals(false, query(c, "add"), "no create dialog");
		assertEquals(0, ((Number)query(c, "triggers")).intValue(), "no row actions");
	}
}
