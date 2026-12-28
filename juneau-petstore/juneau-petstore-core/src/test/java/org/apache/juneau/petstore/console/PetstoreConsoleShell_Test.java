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
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class PetstoreConsoleShell_Test extends TestBase {

	@Test void a01_storeRendersInChrome() throws Exception {
		assertPage(page(client(), "/console/store"))
			.isValid()
			.hasContractVersion("1")
			.hasActiveNav("store")
			.hasHeaderTitle("Juneau Petstore")
			.hasFooterText("Apache Juneau petstore sample");
	}

	@Test void a02_staticNavTree() throws Exception {
		assertPage(page(client(), "/console/store"))
			.hasNavPath("store").hasNavPath("pets").hasNavPath("deals").hasNavPath("accounts").hasNavPath("contacts")
			.hasNavPath("activities").hasNavPath("ops").hasNavPath("dev").hasNavPath("about")
			.hasNavChildren("pets", "sold", "changes")
			.hasNavChildren("ops", "jobs", "audit")
			.hasNavHref("pets/sold", "/console/pets/sold");
	}

	@Test void a02b_navOrderFollowsTheCrmLayout() throws Exception {
		var html = page(client(), "/console/store");
		var m = Pattern.compile("<script type=\"application/json\" id=\"juneau-page\">(.*?)</script>", Pattern.DOTALL).matcher(html);
		assertTrue(m.find(), "no page contract island");
		var ids = JsonMap.ofString(m.group(1)).getList("nav").stream().map(n -> ((JsonMap)n).getString("id")).toList();
		assertEquals(List.of("store", "pets", "deals", "accounts", "contacts", "activities", "ops", "dev", "about"), ids);
	}

	@Test void a02c_retiredOrderAndUserPagesAre404() throws Exception {
		for (var path : List.of("/console/orders", "/console/users"))
			client().get(path).accept("text/html").run().assertStatus(404);
	}

	@Test void a03_consoleRootRedirectsToStore() throws Exception {
		rawClient().get("/console").run().assertStatus(303).assertHeader("Location").isMatches("*/console/store");
	}

	@Test void a04_unknownConsolePage404() throws Exception {
		client().get("/console/nope").accept("text/html").run().assertStatus(404);
	}

	@Test void a05_everyNavLinkIs200() throws Exception {
		var c = client();
		var nav = assertPage(page(c, "/console/store"));
		var links = new java.util.LinkedHashMap<String,String>();
		links.put("store", "/console/store");
		links.put("ops/jobs", "/console/ops/jobs");
		links.put("ops/audit", "/console/ops/audit");
		for (var f : new String[]{"html", "freemarker", "mustache", "react"})
			links.put("dev/flavors/" + f, "/console/dev/flavors/" + f);
		links.put("pets", "/console/pets");
		links.put("pets/sold", "/console/pets/sold");
		links.put("dev/cards", "/console/dev/cards");
		links.put("deals", "/console/deals");
		links.put("accounts", "/console/accounts");
		links.put("contacts", "/console/contacts");
		links.put("activities", "/console/activities");
		links.forEach(nav::hasNavHref);
		for (var href : links.values())
			c.get(href).accept("text/html").run().assertStatus(200);
	}

	@Test void a06_customCardsPageIsNotAComingSoonStub() throws Exception {
		assertNotContains("Coming soon", page(client(), "/console/dev/cards"));
	}

	@Test void a08_headerUsesPawPrintSymbol() throws Exception {
		var html = client().get("/console/store").accept("text/html").run().assertStatus(200).getContent().asString();
		assertContains("rel=\"icon\"", html);
		assertContains("juneau-symbol/paw_print.svg", html);
		assertContains("paw_print", html);
		assertContains("\"logo\":{\"symbol\":\"paw_print\"", html);
	}

	// The value of the first href="..." attribute whose value contains the needle, or null.
	private static String firstHrefContaining(String html, String needle) {
		var marker = "href=\"";
		for (var at = html.indexOf(marker); at >= 0; at = html.indexOf(marker, at + marker.length())) {
			var end = html.indexOf('"', at + marker.length());
			if (end < 0)
				return null;
			var value = html.substring(at + marker.length(), end);
			if (value.contains(needle))
				return value;
		}
		return null;
	}

	@Test void a09_petPageFaviconResolves() throws Exception {
		var html = client().get("/console/pets/1/summary").accept("text/html").run().assertStatus(200).getContent().asString();
		var href = firstHrefContaining(html, "paw_print");
		org.junit.jupiter.api.Assertions.assertNotNull(href, html.substring(0, Math.min(html.length(), 1500)));
		client().get(href).accept("image/svg+xml").run().assertStatus(200);
	}

	@Test void a07_missingStoreBeanFailsLoudly() {
		var r = new StoreRest();
		var e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, r::store);
		assertContains("No PetStore bean is wired", e.getMessage());
	}
}
