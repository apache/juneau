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
package org.apache.juneau.console.freemarker;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.rest.server.view.freemarker.*;
import org.junit.jupiter.api.*;

/**
 * Request-driven {@code <html lang>} and the single combined {@code Vary: Accept-Language} header.
 */
@SuppressWarnings({
	"resource" // MockRestClient/RestResponse are closed in try-with-resources; fluent assertStatus returns this.
})
class ConsoleDirective_LocaleHeaders_Test extends TestBase {

	@Rest(mixins=FreemarkerMixin.class, renderResponseStackTraces="true")
	public static class Host extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public FreemarkerMixin freemarker() {
			return ConsoleFreemarkerMixin.create()
				.basePath("/templates/")
				.chromeTemplate("admin/console-chrome.ftlh")
				.build();
		}
		@RestGet(path="/naked")
		public View naked() {
			return FreemarkerView.of("admin/page-naked.ftlh");
		}
		@RestGet(path="/vary")
		public View vary(RestResponse res) {
			res.getHttpServletResponse().setHeader("Vary", "Accept-Encoding, Origin");
			return FreemarkerView.of("admin/page-naked.ftlh");
		}
		@RestGet(path="/vary-star")
		public View varyStar(RestResponse res) {
			res.getHttpServletResponse().setHeader("Vary", "*");
			return FreemarkerView.of("admin/page-naked.ftlh");
		}
		@RestGet(path="/vary-present")
		public View varyPresent(RestResponse res) {
			res.getHttpServletResponse().setHeader("Vary", "accept-language, Origin");
			return FreemarkerView.of("admin/page-naked.ftlh");
		}
	}

	private record Page(String body, List<String> vary) {}

	private static Page get(String path, String acceptLanguage) throws Exception {
		try (var c = MockRestClient.buildLax(Host.class)) {
			var call = c.get(path);
			if (acceptLanguage != null)
				call.header("Accept-Language", acceptLanguage);
			try (var rsp = call.run()) {
				rsp.assertStatus(200);
				return new Page(rsp.getContent().asString(), Arrays.stream(rsp.getHeaders("Vary")).map(h -> h.getValue()).toList());
			}
		}
	}

	private static String lang(String body) {
		var m = Pattern.compile("<html lang=\"([^\"]*)\"").matcher(body);
		assertTrue(m.find(), body);
		return m.group(1);
	}

	@Test void a01_langFollowsHeader() throws Exception {
		var p = get("/naked", "fr-CA");
		assertEquals("fr-CA", lang(p.body()));
		assertTrue(p.body().contains("\"locale\":\"fr-CA\""), p.body());
		assertEquals(List.of("Accept-Language"), p.vary());
	}

	@Test void a02_noHeaderIsEnglishEvenOnAGermanJvm() throws Exception {
		var old = Locale.getDefault();
		try {
			Locale.setDefault(Locale.GERMAN);
			var p = get("/naked", null);
			assertEquals("en", lang(p.body()));
			assertTrue(p.body().contains("\"locale\":\"en\""), p.body());
			assertEquals(List.of("Accept-Language"), p.vary());
		} finally {
			Locale.setDefault(old);
		}
	}

	@Test void a03_hostileHeadersStillRender() throws Exception {
		for (var h : List.of("<script>alert(1)</script>", "a".repeat(10_000), "*", "en;q=abc", "xx-@@")) {
			var l = lang(get("/naked", h).body());
			assertTrue(l.matches("[A-Za-z0-9-]+"), l);
		}
	}

	@Test void a04_varyIsOneCombinedField() throws Exception {
		var p = get("/vary", "fr");
		assertEquals(List.of("Accept-Encoding, Origin, Accept-Language"), p.vary());
	}

	@Test void a05_varyStarUntouchedAndNoDuplicate() throws Exception {
		assertEquals(List.of("*"), get("/vary-star", "fr").vary());
		assertEquals(List.of("accept-language, Origin"), get("/vary-present", "fr").vary());
	}
}
