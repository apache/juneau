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
package org.apache.juneau.petstore.console.search;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The console's header search: groups, links, matching rules, request-language labels and the per-role visibility
 * that the table queries already apply.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class PetstoreSearch_Test extends TestBase {

	private static final String ALL = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"}]}";
	private static final String[] TOKENS = {"petstore-manager", "petstore-rep", "petstore-viewer"};

	private static MockRestClient as(String token, String lang) {
		var b = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json");
		if (token != null)
			b.header("Authorization", "Bearer " + token);
		if (lang != null)
			b.header("Accept-Language", lang);
		return b.build();
	}

	private static JsonMap search(MockRestClient c, String q) throws Exception {
		return new JsonMap(c.get("/console/search?q=" + URLEncoder.encode(q, StandardCharsets.UTF_8)).run().assertStatus(200).getContent().asString());
	}

	private static JsonMap group(JsonMap r, String id) {
		for (var g : r.getList("groups").elements(JsonMap.class))
			if (id.equals(g.getString("id")))
				return g;
		return null;
	}

	private static List<String> titles(JsonMap r, String id) {
		var g = group(r, id);
		var out = new ArrayList<String>();
		if (g != null)
			for (var h : g.getList("hits").elements(JsonMap.class))
				out.add(h.getString("title"));
		return out;
	}

	private static JsonList rows(MockRestClient c, String table) throws Exception {
		return new JsonMap(c.post("/console/" + table + "/query", ALL).contentType("application/json").run().assertStatus(200).getContent().asString()).getList("data");
	}

	@Test void a01_groupsAreInOrderAndLinked() throws Exception {
		var r = search(as(null, null), "an");
		var ids = new ArrayList<String>();
		for (var g : r.getList("groups").elements(JsonMap.class))
			ids.add(g.getString("id"));
		assertEquals(List.of("accounts", "deals", "contacts", "pets"), ids);
		var deal = group(r, "deals").getList("hits").getMap(0);
		assertEquals("/console/deals/" + deal.getString("id") + "/summary", deal.getString("href"));
		var pet = group(r, "pets").getList("hits").getMap(0);
		assertEquals("/console/pets/" + pet.getString("id") + "/summary", pet.getString("href"));
		assertTrue(group(r, "accounts").getList("hits").getMap(0).getString("href").startsWith("/console/accounts?state=search("));
		assertTrue(group(r, "contacts").getList("hits").getMap(0).getString("href").startsWith("/console/contacts?state=search("));
	}

	@Test void a02_matchingIsCaseInsensitive() throws Exception {
		var c = as(null, null);
		var name = rows(c, "accounts").getMap(0).getString("name");
		assertTrue(titles(search(c, name.toUpperCase(Locale.ROOT)), "accounts").contains(name));
		assertTrue(titles(search(c, name.toLowerCase(Locale.ROOT)), "accounts").contains(name));
	}

	@Test void a03_eachGroupIsLimitedAndFlagsMore() throws Exception {
		var capped = 0;
		for (var q : new String[] {"an", "er", "on", "en", "re", "ar", "in", "te"})
			for (var g : search(as(null, null), q).getList("groups").elements(JsonMap.class)) {
				assertTrue(g.getList("hits").size() <= 5, q);
				if (Boolean.TRUE.equals(g.getBoolean("more"))) {
					capped++;
					assertEquals(5, g.getList("hits").size(), q);
				}
			}
		assertTrue(capped > 0);
	}

	@Test void a04_wildcardsAndQuotesAreData() throws Exception {
		var c = as(null, null);
		for (var q : new String[] {"%%", "__", "'x", "\"x", "a;b", "(x)", "x=y", "x,y", "\\"}) {
			var r = search(c, q);
			for (var g : r.getList("groups").elements(JsonMap.class))
				assertEquals(0, g.getList("hits").size(), q);
		}
	}

	@Test void a05_hrefEscapesTheStateText() {
		// The text is escaped once for the state codec, then the query string escapes the percent signs again.
		assertEquals("/console/accounts?state=search(A%253BB%20%2528C%2529%252C%20D%253DE%20100%2525)", PetstoreSearch.listHref("/console/accounts", "A;B (C), D=E 100%"));
	}

	@Test void b01_frenchLabels() throws Exception {
		var r = search(as(null, "fr"), "an");
		assertEquals("Comptes", group(r, "accounts").getString("label"));
		assertEquals("Affaires", group(r, "deals").getString("label"));
		assertEquals("Animaux", group(r, "pets").getString("label"));
		assertEquals("Accounts", group(search(as(null, null), "an"), "accounts").getString("label"));
	}

	@Test void c01_hitsMatchTheTableRowsForEveryRole() throws Exception {
		for (var token : new String[] {null, TOKENS[0], TOKENS[1], TOKENS[2]}) {
			var c = as(token, null);
			for (var q : new String[] {"an", "co", "ma"}) {
				var r = search(c, q);
				var contactRows = new TreeSet<String>();
				for (var row : rows(c, "contacts").elements(JsonMap.class)) {
					var name = (row.getString("firstName") + " " + row.getString("lastName")).trim();
					if (has(q, row.getString("firstName"), row.getString("lastName"), name, row.getString("email")))
						contactRows.add(name);
				}
				var hits = new TreeSet<>(titles(search(c, q), "contacts"));
				assertTrue(contactRows.containsAll(hits), token + " " + q);
				var accountRows = new TreeSet<String>();
				for (var row : rows(c, "accounts").elements(JsonMap.class))
					if (has(q, row.getString("name"), row.getString("city")))
						accountRows.add(row.getString("name"));
				assertTrue(accountRows.containsAll(titles(r, "accounts")), token + " " + q);
			}
		}
	}

	@Test void c02_aViewersMaskedEmailDoesNotMatch() throws Exception {
		// A manager sees real addresses; a viewer sees them masked, so the same address text finds nothing for a viewer.
		var local = "";
		for (var row : rows(as("petstore-manager", null), "contacts").elements(JsonMap.class)) {
			var email = row.getString("email");
			if (email != null && email.indexOf('@') > 3 && !has(email.substring(0, email.indexOf('@')), row.getString("firstName"), row.getString("lastName"))) {
				local = email.substring(0, email.indexOf('@'));
				break;
			}
		}
		assertFalse(local.isEmpty());
		assertTrue(titles(search(as("petstore-manager", null), local), "contacts").size() > 0);
		assertEquals(0, titles(search(as("petstore-viewer", null), local), "contacts").size());
	}

	private static boolean has(String q, String... values) {
		for (var v : values)
			if (v != null && v.toLowerCase(Locale.ROOT).contains(q))
				return true;
		return false;
	}
}
