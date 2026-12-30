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
 * Status chips in a real browser: a French request shows the French chip text on the Accounts page while the chip's CSS
 * class still carries the stored value; an English request shows the English text.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstorePillLabels_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String PAGE = "/console/accounts";
	private static final String READY = "document.querySelectorAll('[data-juneau-pill]').length > 0";
	private static final String CHIPS = "Array.from(document.querySelectorAll('[data-juneau-pill]')).map(c => ({text: c.textContent, cls: c.className}))";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> m(Object...kv) {
		var r = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			r.put((String) kv[i], kv[i + 1]);
		return r;
	}

	private static Map<String,Object> chips(String locale) {
		return m("name", locale, "path", PAGE, "locale", locale,
			"actions", List.of(m("waitFor", READY, "timeoutMs", 15000)),
			"queries", m("chips", CHIPS));
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("pill-labels", base, List.of(chips("fr"), chips("en")));
	}

	private static List<?> chipList(String locale) {
		return (List<?>) query(assertClean(report, locale), "chips");
	}

	@Test void a01_frenchChipsShowFrenchTextAndKeepTheStoredValueInTheClass() {
		var list = chipList("fr");
		assertFalse(list.isEmpty());
		var texts = list.stream().map(c -> String.valueOf(((Map<?,?>) c).get("text"))).toList();
		assertTrue(texts.contains("Or"), () -> "gold tier chip in French: " + texts);
		assertTrue(texts.contains("Argent"), () -> "silver tier chip in French: " + texts);
		assertFalse(texts.contains("Gold") || texts.contains("Silver"), () -> "English tier text in the French page: " + texts);
		assertFalse(texts.contains("GOLD") || texts.contains("SILVER"), () -> "raw tier values leaked into the chips: " + texts);
		for (var c : list) {
			var cls = String.valueOf(((Map<?,?>) c).get("cls")).toLowerCase();
			var text = String.valueOf(((Map<?,?>) c).get("text"));
			if (text.equals("Or"))
				assertTrue(cls.contains("gold"), () -> "class keeps the stored value: " + cls);
		}
	}

	@Test void a02_englishChipsShowEnglishText() {
		var texts = chipList("en").stream().map(c -> String.valueOf(((Map<?,?>) c).get("text"))).toList();
		assertTrue(texts.stream().anyMatch(t -> t.equals("Gold") || t.equals("Silver") || t.equals("Bronze")), () -> "tier chips: " + texts);
		assertFalse(texts.contains("Or"));
	}
}
