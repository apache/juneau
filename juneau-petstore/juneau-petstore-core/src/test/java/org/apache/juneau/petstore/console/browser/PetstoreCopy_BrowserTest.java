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
 * The Deals page's copy buttons in the real browser. Deals pages through the server, so with nothing selected the
 * labels say "page" and the CSV download holds only the rows on screen.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreCopy_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String ROWS = "document.querySelectorAll('#deals tbody tr[data-juneau-row-id]').length";
	private static final String LABELS = "[...document.querySelectorAll('.jc-copy-btn .jc-copy-label')].map(l => l.textContent).join('|')";
	private static final String CSV_BUTTON = ".jc-copy-btn[data-copy-kind=\"csv\"]";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 20000);
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var page = Map.<String,Object>of("name", "page", "path", "/console/deals", "waitUntil", "load",
			"actions", List.of(wait(ROWS + " > 0"), wait(LABELS + ".length > 0"), Map.of("download", CSV_BUTTON, "as", "csv", "timeoutMs", 20000)),
			"queries", Map.of("labels", LABELS, "rows", ROWS));
		report = runOnDefaultFilter("copy-page", base, List.of(page));
	}

	@Test void a01_serverModeLabelsSayPageWhileNothingIsSelected() {
		var c = assertClean(report, "page");
		assertEquals("Copy page as TSV|Copy page as Markdown|Download page as CSV", query(c, "labels"));
	}

	@SuppressWarnings({
		"unchecked" // downloads is a JSON object of {name, bytes, head}.
	})
	@Test void a02_theCsvDownloadHoldsOnlyTheRowsOnThePage() {
		var c = assertClean(report, "page");
		var file = ((Map<String,Map<String,Object>>)c.get("downloads")).get("csv");
		assertTrue(String.valueOf(file.get("name")).matches("deals-\\d{8}-\\d{4}\\.csv"), String.valueOf(file.get("name")));
		var lines = String.valueOf(file.get("head")).lines().toList();
		assertEquals("Deal,Account,Contact,Stage,Amount (USD),Lines,Probability (%),Approval,Owner,Expected close,Priority", lines.get(0));
		assertEquals(((Number)query(c, "rows")).intValue(), lines.size() - 1);
	}
}
