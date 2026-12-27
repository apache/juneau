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
 * The page locale in a real browser: a French request shows the translated dashboard chrome, a locale-formatted row
 * count and {@code <html lang="fr">}; an English request shows English; the pseudo-locale brackets the catalogued chrome.
 */
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreLocale_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String PAGE = "/console/dev/dashboard";
	private static final String STATUS = "(document.querySelector('.jc-dash-status-line') || {textContent: ''}).textContent";
	private static final String READY = "/^\\[?\\d/.test(" + STATUS + ")";
	private static final String ACTIONS = "Array.from(document.querySelectorAll('.jc-dash-actions button')).map(b => b.textContent)";
	private static final String ROW_COUNT = "(() => { const first = " + STATUS + ".split(' ')[0]; const n = Number(first.replace(/\\D/g, ''));"
		+ " return {shown: first, expected: new Intl.NumberFormat(document.documentElement.lang).format(n)}; })()";

	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> m(Object...kv) {
		var r = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			r.put((String) kv[i], kv[i + 1]);
		return r;
	}

	private static Map<String,Object> chrome(String locale) {
		return m("name", locale, "path", PAGE, "locale", locale,
			"actions", List.of(m("waitFor", READY, "timeoutMs", 15000)),
			"queries", m(
				"lang", "document.documentElement.lang",
				"navigatorLanguage", "navigator.language",
				"actions", ACTIONS,
				"refreshOptions", "document.querySelector('.jc-dash-refresh > button:not(:first-child)').getAttribute('aria-label')",
				"status", STATUS,
				"rowCount", ROW_COUNT,
				"greeting", "JuneauStrings.t('petstore.greeting', 'Welcome')",
				"contractLocale", "JSON.parse(document.getElementById('juneau-page').textContent).locale"));
	}

	@SuppressWarnings("unchecked")
	private static List<String> actions(Map<String,Object> c) {
		return (List<String>) query(c, "actions");
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		report = run("locale", base, List.of(chrome("fr"), chrome("en"), chrome("xx")));
	}

	@Test void a01_frenchChromeAndLang() {
		var c = assertClean(report, "fr");
		assertEquals("fr", query(c, "lang"));
		assertEquals("fr", query(c, "contractLocale"));
		assertTrue(actions(c).contains("Copier le lien"), () -> "actions: " + actions(c));
		assertTrue(actions(c).contains("Actualiser"), () -> "actions: " + actions(c));
		assertEquals("Bienvenue", query(c, "greeting"));
		assertTrue(((String) query(c, "status")).contains("lignes"), () -> "status: " + query(c, "status"));
	}

	@Test void a02_rowCountUsesTheLocaleNumberFormat() {
		var n = (Map<?,?>) query(assertClean(report, "fr"), "rowCount");
		assertEquals(n.get("expected"), n.get("shown"));
	}

	@Test void a03_englishRequestShowsEnglish() {
		var c = assertClean(report, "en");
		assertEquals("en", query(c, "lang"));
		assertEquals("en", query(c, "contractLocale"));
		assertTrue(actions(c).contains("Copy link"), () -> "actions: " + actions(c));
		assertTrue(actions(c).contains("Refresh"), () -> "actions: " + actions(c));
		assertEquals("Welcome", query(c, "greeting"));
		assertTrue(((String) query(c, "status")).contains("rows"), () -> "status: " + query(c, "status"));
	}

	@Test void a04_pseudoLocaleBracketsTheCataloguedChrome() {
		var c = assertClean(report, "xx");
		assertEquals("xx", query(c, "lang"));
		assertEquals("xx", query(c, "contractLocale"));
		// A label with no letters (the menu caret) is a symbol, not text.
		var labels = actions(c).stream().filter(x -> x.chars().anyMatch(Character::isLetter)).toList();
		assertEquals(3, labels.size(), () -> "actions: " + actions(c));
		for (var text : labels)
			assertTrue(text.startsWith("[") && text.endsWith("]"), () -> "not catalogued: '" + text + "' in " + actions(c));
		var aria = (String) query(c, "refreshOptions");
		assertTrue(aria.startsWith("[") && aria.endsWith("]"), () -> "not catalogued: '" + aria + "'");
	}
}
