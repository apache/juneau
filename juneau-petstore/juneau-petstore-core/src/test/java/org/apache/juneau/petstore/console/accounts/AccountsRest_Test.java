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
package org.apache.juneau.petstore.console.accounts;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The accounts page endpoints: the server-mode query with its per-row edit flag, the contacts, deals and activity feeds
 * behind the row detail, and the manager-only writes.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class AccountsRest_Test extends TestBase {

	private static final String Q = "/console/accounts/query";
	private static final String ALL = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"}]}";
	private static final String PAGE = "{\"draw\":1,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"}]}";

	private static MockRestClient client() {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	private static MockRestClient as(String token) {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer " + token).build();
	}

	private static PetStore store() {
		return PetstoreConsoleFixture.store();
	}

	private static JsonMap query(MockRestClient c, String body) throws Exception {
		return new JsonMap(c.post(Q, body).contentType("application/json").run().assertStatus(200).getContent().asString());
	}

	private static JsonList list(MockRestClient c, String path) throws Exception {
		return new JsonList(c.get(path).run().assertStatus(200).getContent().asString());
	}

	private static String newAccount(String name) {
		return "{\"fields\":{\"name\":\"" + name + "\",\"industry\":\"" + AccountIndustry.values()[0].name() + "\",\"city\":\"Austin\"}}";
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the server-mode query
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_queryPagesAndCounts() throws Exception {
		var r = query(client(), PAGE);
		assertTrue(r.getInt("recordsTotal") >= SeedScale.SMALL.accounts());
		assertSize(10, r.getList("data"));
	}

	@Test void a02_canEditIsTrueOnlyForAManager() throws Exception {
		var mgr = query(as("petstore-manager"), ALL).getList("data").elements(JsonMap.class);
		assertTrue(mgr.iterator().hasNext());
		for (var row : mgr)
			assertEquals(true, row.getBoolean("canEdit"));
		for (var token : new String[] {"petstore-rep", "petstore-viewer"})
			for (var row : query(as(token), ALL).getList("data").elements(JsonMap.class))
				assertEquals(false, row.getBoolean("canEdit"), token);
	}

	@Test void a03_malformedExpressionIs200WithError() throws Exception {
		client().post(Q, "{\"draw\":4,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"tier\",\"search\":{\"value\":\"$nope(x)\"}}]}").contentType("application/json").run()
			.assertStatus(200).assertContent().isContains("\"draw\":4", "\"error\":");
	}

	@Test void a04_columnSearchOnTier() throws Exception {
		var body = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"tier\",\"search\":{\"value\":\"$eq(GOLD)\"}}]}";
		var rows = query(client(), body).getList("data").elements(JsonMap.class);
		assertTrue(rows.iterator().hasNext());
		for (var row : rows)
			assertEquals("GOLD", row.getString("tier"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - the feeds behind the row detail
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_tabRowsMatchTheIndexes() throws Exception {
		var c = client();
		for (var id : new long[] {1L, 2L, 3L}) {
			assertEquals(store().contactsByAccount(id).size(), list(c, "/console/accounts/contacts/rows?accountId=" + id).size());
			assertEquals(store().dealsByAccount(id).size(), list(c, "/console/accounts/deals/rows?accountId=" + id).size());
			assertEquals(store().activitiesByAccount(id).size(), new JsonMap(c.get("/console/accounts/" + id + "/activities/timeline").run().assertStatus(200).getContent().asString()).getInt("total"));
			assertEquals(store().contactsByAccount(id).size(), list(c, "/console/accounts/" + id + "/contacts/rows").size());
		}
	}

	@Test void b02_contactRowsCarryNoEmailOrPhone() throws Exception {
		var rows = list(as("petstore-viewer"), "/console/accounts/contacts/rows?accountId=1");
		for (var i = 0; i < rows.size(); i++) {
			assertFalse(rows.getMap(i).containsKey("email"));
			assertFalse(rows.getMap(i).containsKey("phone"));
		}
	}

	@Test void b03_unknownAccountIs404() throws Exception {
		for (var p : new String[] {"/console/accounts/contacts/rows?accountId=999999", "/console/accounts/deals/rows", "/console/accounts/999999/activities/timeline"})
			client().get(p).run().assertStatus(404);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - the manager-only writes
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_managerCreatesUpdatesAndDeletes() throws Exception {
		var c = as("petstore-manager");
		var created = new JsonMap(c.post("/console/accounts", newAccount("Acct Create Test")).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = created.getMap("row").getLong("id");
		assertNotNull(store().getAccount(id));
		c.put("/console/accounts/" + id, "{\"fields\":{\"name\":\"Acct Renamed\",\"industry\":\"" + AccountIndustry.values()[0].name() + "\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals("Acct Renamed", store().getAccount(id).getName());
		c.delete("/console/accounts/" + id).run().assertStatus(200);
		assertNull(store().getAccount(id));
	}

	@Test void c02_repAndViewerWritesAre403() throws Exception {
		for (var token : new String[] {"petstore-rep", "petstore-viewer"}) {
			var c = as(token);
			c.post("/console/accounts", newAccount("Nope")).contentType("application/json").run().assertStatus(403);
			c.put("/console/accounts/1", newAccount("Nope")).contentType("application/json").run().assertStatus(403);
			c.delete("/console/accounts/1").run().assertStatus(403);
		}
	}

	@Test void c03_blankNameIs400() throws Exception {
		as("petstore-manager").post("/console/accounts", "{\"fields\":{\"name\":\"  \"}}").contentType("application/json").run().assertStatus(400);
	}

	@Test void c04_deleteWithContactsIs409AndKeepsTheAccount() throws Exception {
		var c = as("petstore-manager");
		var created = new JsonMap(c.post("/console/accounts", newAccount("Acct With Contact")).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = created.getMap("row").getLong("id");
		store().createContact(new Contact().setAccountId(id).setFirstName("Ada").setLastName("Lovelace").setOwner("rep01").setStatus(ContactStatus.ACTIVE));
		c.delete("/console/accounts/" + id).run().assertStatus(409);
		assertNotNull(store().getAccount(id));
	}

	@Test void c05_unknownAccountWriteIs404() throws Exception {
		var c = as("petstore-manager");
		c.put("/console/accounts/999999", newAccount("X")).contentType("application/json").run().assertStatus(404);
		c.delete("/console/accounts/999999").run().assertStatus(404);
	}

	private static String dialog(String name, String revenue, String owner) {
		return "{\"fields\":{\"name\":\"" + name + "\",\"industry\":\"" + AccountIndustry.values()[0].name() + "\",\"tier\":\"BRONZE\",\"status\":\"PROSPECT\""
			+ ",\"owner\":\"" + owner + "\",\"annualRevenue\":\"" + revenue + "\"}}";
	}

	private static long createdId(MockRestClient c, String body) throws Exception {
		return new JsonMap(c.post("/console/accounts", body).contentType("application/json").run().assertStatus(200).getContent().asString()).getMap("row").getLong("id");
	}

	@Test void c06_createWithABlankRevenueStoresZero() throws Exception {
		var id = createdId(as("petstore-manager"), dialog("Blank Revenue", "", "rep01"));
		assertEquals(0.0, store().getAccount(id).getAnnualRevenue());
	}

	@Test void c07_createWithARevenueStoresIt() throws Exception {
		var id = createdId(as("petstore-manager"), dialog("Some Revenue", "250000", "rep01"));
		assertEquals(250000.0, store().getAccount(id).getAnnualRevenue());
	}

	@Test void c08_updateWithABlankRevenueKeepsTheOldOne() throws Exception {
		var c = as("petstore-manager");
		var id = createdId(c, dialog("Keep Revenue", "125000", "rep01"));
		c.put("/console/accounts/" + id, dialog("Keep Revenue", "", "rep01")).contentType("application/json").run().assertStatus(200);
		assertEquals(125000.0, store().getAccount(id).getAnnualRevenue());
	}

	@Test void c09_updateWithARevenueReplacesIt() throws Exception {
		var c = as("petstore-manager");
		var id = createdId(c, dialog("Change Revenue", "125000", "rep01"));
		c.put("/console/accounts/" + id, dialog("Change Revenue", "250000", "rep01")).contentType("application/json").run().assertStatus(200);
		assertEquals(250000.0, store().getAccount(id).getAnnualRevenue());
	}

	@Test void c10_updateWithABlankOwnerKeepsTheOwner() throws Exception {
		var c = as("petstore-manager");
		var id = createdId(c, dialog("Keep Owner", "1000", "rep03"));
		c.put("/console/accounts/" + id, dialog("Keep Owner", "1000", "")).contentType("application/json").run().assertStatus(200);
		assertEquals("rep03", store().getAccount(id).getOwner());
	}

	@Test void c11_theFormIsManagerOnly() throws Exception {
		as("petstore-manager").get("/console/accounts/form").run().assertStatus(200);
		for (var token : new String[] {"petstore-rep", "petstore-viewer"})
			as(token).get("/console/accounts/form").run().assertStatus(403);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// e - the lookup behind the contact form's account field
	//-----------------------------------------------------------------------------------------------------------------

	private static final String LOOKUP = "/console/accounts/lookup";

	private static List<JsonMap> maps(JsonList l) {
		var out = new ArrayList<JsonMap>();
		l.elements(JsonMap.class).forEach(out::add);
		return out;
	}

	private static JsonList hits(MockRestClient c, String query) throws Exception {
		return list(c, LOOKUP + query);
	}

	@Test void e01_nameMatchIsCaseInsensitiveContainsAndSortedByName() throws Exception {
		var c = as("petstore-manager");
		createdId(c, dialog("Zzlookup Beta Foods", "1000", "rep03"));
		createdId(c, dialog("Zzlookup Alpha Foods", "1000", "rep03"));
		var r = maps(hits(c, "?q=ZZLOOKUP%20"));
		assertEquals(List.of("Zzlookup Alpha Foods", "Zzlookup Beta Foods"), r.stream().map(h -> h.getString("label")).toList());
		var inner = maps(hits(c, "?q=alpha%20foo"));
		assertSize(1, inner);
		assertEquals("Zzlookup Alpha Foods", inner.get(0).getString("label"));
	}

	@Test void e02_hitCarriesIdValueAndIndustryCityDetail() throws Exception {
		var c = as("petstore-manager");
		var id = createdId(c, dialog("Zzdetail Corp", "1000", "rep03"));
		var h = maps(hits(c, "?q=zzdetail")).get(0);
		assertEquals(String.valueOf(id), h.getString("value"));
		assertEquals("Zzdetail Corp", h.getString("label"));
		assertFalse(h.getString("detail").isBlank());
	}

	@Test void e03_allDigitQueryAlsoMatchesTheId() throws Exception {
		var c = as("petstore-manager");
		var id = createdId(c, dialog("Zzdigits Inc", "1000", "rep03"));
		var r = maps(hits(c, "?q=" + id));
		assertTrue(r.stream().anyMatch(h -> String.valueOf(id).equals(h.getString("value"))));
		// A query with a letter in it never matches by id.
		assertSize(0, hits(c, "?q=" + id + "x"));
	}

	@Test void e04_blankOrMissingQueryReturnsNothing() throws Exception {
		var c = client();
		assertSize(0, hits(c, ""));
		assertSize(0, hits(c, "?q="));
		assertSize(0, hits(c, "?q=%20%20"));
	}

	@Test void e05_limitDefaultsToTwentyAndClampsToOneThroughFifty() throws Exception {
		var c = as("petstore-manager");
		for (var i = 0; i < 55; i++)
			createdId(c, dialog("Zzmany %02d".formatted(i), "1000", "rep03"));
		assertSize(20, hits(c, "?q=zzmany"));
		assertSize(5, hits(c, "?q=zzmany&limit=5"));
		assertSize(1, hits(c, "?q=zzmany&limit=0"));
		assertSize(1, hits(c, "?q=zzmany&limit=-9"));
		assertSize(50, hits(c, "?q=zzmany&limit=500"));
	}

	@Test void e06_anyRoleThatCanReadAccountsMaySearch() throws Exception {
		for (var token : new String[] {"petstore-manager", "petstore-rep", "petstore-viewer"})
			as(token).get(LOOKUP + "?q=a").run().assertStatus(200);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the page
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_frenchPageCarriesTheAccountStrings() throws Exception {
		var html = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept-Language", "fr").build()
			.get("/console/accounts").accept("application/json").run().assertStatus(200).getContent().asString();
		assertTrue(html.contains("petstore.accounts.title"));
	}
}
