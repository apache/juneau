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
 * The Petstore language switcher in a real browser: following a language link on the Themes page re-renders the
 * console in that language, the choice sticks for the next page through the cookie, and a right-to-left language flips
 * the document direction.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreLanguage_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String PAGE_STATE = "(() => ({ lang: document.documentElement.lang, dir: document.documentElement.dir }))()";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> m(Object...kv) {
		var r = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			r.put((String) kv[i], kv[i + 1]);
		return r;
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("language", base, List.of(
			m("name", "list", "path", "/console/dev/themes", "waitUntil", "networkidle",
				"queries", m("links", "document.querySelectorAll('a[href*=\"?lang=\"]').length")),
			m("name", "fr", "path", "/console/dev/themes?lang=fr", "waitUntil", "networkidle",
				"actions", List.of(m("goto", "/console/store")),
				"queries", m("state", PAGE_STATE)),
			m("name", "ar", "path", "/console/store?lang=ar", "waitUntil", "networkidle",
				"queries", m("state", PAGE_STATE)),
			m("name", "unoffered", "path", "/console/store?lang=tlh", "waitUntil", "networkidle",
				"queries", m("state", PAGE_STATE))));
	}

	@Test void a01_everyOfferedLanguageIsLinked() {
		assertEquals(11, ((Number) query(assertClean(report, "list"), "links")).intValue());
	}

	@Test void a02_frenchChoiceSticksToTheNextPage() {
		assertEquals("fr", ((Map<?,?>) query(assertClean(report, "fr"), "state")).get("lang"));
	}

	@Test void a03_arabicFlipsTheDocumentDirection() {
		var s = (Map<?,?>) query(assertClean(report, "ar"), "state");
		assertEquals("ar", s.get("lang"));
		assertEquals("rtl", s.get("dir"));
	}

	@Test void a04_unofferedLanguageIsIgnored() {
		assertEquals("en", ((Map<?,?>) query(assertClean(report, "unoffered"), "state")).get("lang"));
	}
}
