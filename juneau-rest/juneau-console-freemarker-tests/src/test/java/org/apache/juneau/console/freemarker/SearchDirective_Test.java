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

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.test.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.rest.server.view.freemarker.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the {@code <@search>} directive: lowering to the contract's {@code header.search} member and its rejections.
 */
@SuppressWarnings({
	"resource" // MockRestClient/RestResponse are closed in try-with-resources; fluent assertStatus returns this.
})
class SearchDirective_Test extends TestBase {

	@Rest(mixins=FreemarkerMixin.class, renderResponseStackTraces="true")
	public static class Host extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public FreemarkerMixin freemarker() {
			return ConsoleFreemarkerMixin.create().basePath("/templates/").chromeTemplate("admin/console-chrome-bare.ftlh").build();
		}
		@RestGet(path="/ok") public View r0() { return FreemarkerView.of("admin/search-ok.ftlh"); }
		@RestGet(path="/options") public View r1() { return FreemarkerView.of("admin/search-options.ftlh"); }
		@RestGet(path="/none") public View r2() { return FreemarkerView.of("admin/search-none.ftlh"); }
		@RestGet(path="/noendpoint") public View r3() { return FreemarkerView.of("admin/search-no-endpoint.ftlh"); }
		@RestGet(path="/offsite") public View r4() { return FreemarkerView.of("admin/search-offsite.ftlh"); }
		@RestGet(path="/scheme") public View r5() { return FreemarkerView.of("admin/search-scheme.ftlh"); }
		@RestGet(path="/badlimit") public View r6() { return FreemarkerView.of("admin/search-bad-limit.ftlh"); }
		@RestGet(path="/badnumber") public View r7() { return FreemarkerView.of("admin/search-bad-number.ftlh"); }
		@RestGet(path="/twice") public View r8() { return FreemarkerView.of("admin/search-twice.ftlh"); }
		@RestGet(path="/unknown") public View r9() { return FreemarkerView.of("admin/search-unknown.ftlh"); }
	}

	static String ok(String path) throws Exception {
		try (var c = MockRestClient.buildLax(Host.class); var rsp = c.get(path).run()) {
			rsp.assertStatus(200);
			return rsp.getContent().asString();
		}
	}

	static void fails(String path, String message) throws Exception {
		try (var c = MockRestClient.buildLax(Host.class); var rsp = c.get(path).run()) {
			rsp.assertStatus(500);
			var body = rsp.getContent().asString();
			assertTrue(body.contains(message), () -> body);
		}
	}

	private static JsonMap header(String path) throws Exception {
		return (JsonMap)PageContractAssert.assertPage(ok(path)).contract().get("header");
	}

	@Test void a01_endpointOnly() throws Exception {
		var s = (JsonMap)header("/ok").get("search");
		assertEquals("/console/search", s.getString("endpoint"));
		assertFalse(s.containsKey("minChars"));
		assertFalse(s.containsKey("limit"));
	}

	@Test void a02_withOptions() throws Exception {
		var s = (JsonMap)header("/options").get("search");
		assertEquals(3, s.getInt("minChars"));
		assertEquals(7, s.getInt("limit"));
	}

	@Test void a03_absentWithoutDirective() throws Exception {
		var contract = PageContractAssert.assertPage(ok("/none")).contract();
		var h = contract.get("header");
		assertTrue(h == null || ! ((JsonMap)h).containsKey("search"), contract::toString);
	}

	@Test void b01_endpointRequired() throws Exception {
		fails("/noendpoint", "<@search> requires endpoint=.");
	}

	@Test void b02_endpointMustBeSameOriginPath() throws Exception {
		fails("/offsite", "same-origin path");
		fails("/scheme", "same-origin path");
	}

	@Test void b03_numbersAreRangeChecked() throws Exception {
		fails("/badlimit", "limit must be 1 to 10");
		fails("/badnumber", "minChars= must be a whole number");
	}

	@Test void b04_onlyOncePerPage() throws Exception {
		fails("/twice", "only once per page");
	}

	@Test void b05_unknownAttributeRejected() throws Exception {
		fails("/unknown", "foo");
	}
}
