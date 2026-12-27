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
package org.apache.juneau.petstore.console;

import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * A French request gets the French console strings and the adopter's {@code petstore.} strings on every builder page,
 * and an English or header-less request gets the unchanged English page.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
public class PetstoreLocale_ContractTest extends TestBase {

	private static final Pattern HTML_LANG = Pattern.compile("<html lang=\"([^\"]*)\"");
	private static final String DASHBOARD = "/console/dev/dashboard";

	private static MockRestClient client;

	@BeforeAll static void startClient() {
		client = client();
	}

	private record Response(String body, List<String> vary) {}

	private static Response get(String path, String acceptLanguage) throws Exception {
		var req = client.get(path).accept("text/html");
		if (acceptLanguage != null)
			req = req.header("Accept-Language", acceptLanguage);
		var rsp = req.run().assertStatus(200);
		var vary = Arrays.stream(rsp.getHeaders("Vary")).map(h -> h.getValue()).toList();
		return new Response(rsp.getContent().asString(), vary);
	}

	private static String lang(String html) {
		var m = HTML_LANG.matcher(html);
		assertTrue(m.find(), "no <html lang> in the page");
		return m.group(1);
	}

	/** Every page built through {@code twin(..)}: the builder twins and the builder-only pages. */
	static Stream<String> builderPaths() {
		var gapped = PetstoreTwins_Test.GAPS.stream().map(PetstoreTwins_Test.Gap::path).toList();
		var twins = PetstorePages_ContractTest.PAGES.stream().map(PetstorePages_ContractTest.Page::path)
			.filter(x -> ! gapped.contains(x)).map(x -> x + "?builder");
		return Stream.concat(twins, PetstorePages_ContractTest.BUILDER_ONLY.stream());
	}

	@ParameterizedTest(name="{0}")
	@MethodSource("builderPaths")
	void a01_everyBuilderPageCarriesThePrefixInFrench(String path) throws Exception {
		var r = get(path, "fr");
		assertPage(r.body()).isValid().hasLocale("fr").hasString("petstore.greeting", "Bienvenue");
		assertEquals("fr", lang(r.body()));
	}

	@Test void a02_dashboardFrench() throws Exception {
		var r = get(DASHBOARD, "fr");
		assertPage(r.body()).isValid().hasLocale("fr")
			.hasString("juneau.dashboard.copyLink", "Copier le lien")
			.hasString("petstore.greeting", "Bienvenue");
		assertEquals("fr", lang(r.body()));
		var varies = r.vary().stream().filter(v -> v.toLowerCase(Locale.ROOT).contains("accept-language")).toList();
		assertEquals(1, varies.size(), () -> "Vary: " + r.vary());
	}

	@Test void a03_ftlPagesFollowTheRequestLocale() throws Exception {
		for (var p : PetstorePages_ContractTest.PAGES) {
			var r = get(p.path(), "fr");
			assertPage(r.body()).isValid().hasLocale("fr");
			assertEquals("fr", lang(r.body()), p.path());
		}
	}

	@Test void a03b_rtlLanguagesGetDirRtl() throws Exception {
		for (var l : List.of("ar", "he", "ar-SA")) {
			var r = get(DASHBOARD, l);
			assertTrue(Pattern.compile("<html lang=\"" + l + "\" dir=\"rtl\"").matcher(r.body()).find(), l);
		}
		for (var l : new String[]{null, "en", "fr"}) {
			var r = get(DASHBOARD, l);
			assertFalse(r.body().contains("dir=\"rtl\""), String.valueOf(l));
		}
	}

	@Test void a04_noHeaderIsEnglish() throws Exception {
		var r = get(DASHBOARD, null);
		assertPage(r.body()).isValid().hasLocale("en").hasString("juneau.dashboard.copyLink", null).hasString("petstore.greeting", null);
		assertFalse(r.body().contains("\"strings\""), "English carries no strings delta");
		assertEquals("en", lang(r.body()));
	}

	@Test void a05_germanJvmDefaultIsStillEnglish() throws Exception {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);
			var r = get(DASHBOARD, null);
			assertPage(r.body()).isValid().hasLocale("en").hasString("juneau.dashboard.copyLink", null);
			assertFalse(r.body().contains("\"strings\""));
			assertEquals("en", lang(r.body()));
		} finally {
			Locale.setDefault(old);
		}
	}
}
