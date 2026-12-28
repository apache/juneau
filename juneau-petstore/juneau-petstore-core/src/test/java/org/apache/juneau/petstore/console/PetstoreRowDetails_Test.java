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
import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.RowDetail;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.Json;
import org.apache.juneau.petstore.console.pages.Labels;
import org.apache.juneau.petstore.console.pages.RowDetails;
import org.apache.juneau.petstore.dto.DealStage;
import org.apache.juneau.petstore.dto.Pet;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Expandable row details across the console tables: the bean-backed detail endpoints (200 for a known row, an empty 404
 * for any other), the projection that keeps unexposed properties off the wire, the scoped rows behind the nested-table
 * tabs, and the detail each table's card declares.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class PetstoreRowDetails_Test extends TestBase {

	private static JsonMap json(MockRestClient c, String path, int status) throws Exception {
		return new JsonMap(c.get(path).accept("application/json").run().assertStatus(status).getContent().asString());
	}

	private static JsonList list(MockRestClient c, String path) throws Exception {
		return new JsonList(c.get(path).accept("application/json").run().assertStatus(200).getContent().asString());
	}

	private static List<?> tabIds(RowDetail d) throws Exception {
		return new JsonMap(Json.of(d)).getList("tabs").stream().map(x -> ((Map<?,?>)x).get("id")).toList();
	}

	private static void assertEmpty404(MockRestClient c, String path) throws Exception {
		var r = c.get(path).accept("application/json").run().assertStatus(404);
		assertEquals("{}", r.getContent().asString().replaceAll("\\s", ""), path);
		assertEquals("no-store", r.getStringHeader("Cache-Control").orElse(null), path);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the bean-backed detail endpoints
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_petDetail() throws Exception {
		var m = json(client(), "/console/pets/row-detail/pet/1", 200);
		assertEquals("1", m.getString("contractVersion"));
		var f = m.getMap("fields");
		assertEquals("Mr. Frisky", f.getString("name"));
		assertNotNull(f.get("price"));
	}

	@ParameterizedTest(name="{0}")
	@ValueSource(strings = {
		"/console/pets/row-detail/pet/999999", "/console/pets/row-detail/pet/abc", "/console/pets/row-detail/nope/1"
	})
	void a04_unknownRowIsAnEmpty404(String path) throws Exception {
		assertEmpty404(client(), path);
	}

	@Test void a05_tabsAndCounts() throws Exception {
		var c = client();
		assertEquals("Mr. Frisky", json(c, "/console/pets/row-detail/pet/1/tab/details", 200).getMap("fields").getString("name"));
		var expected = store().linesByPet(1).stream().map(l -> l.getDealId()).distinct().count();
		assertEquals(expected, json(c, "/console/pets/row-detail/pet/1/counts", 200).getMap("counts").getLong("deals")); // the related tab counts from the store index
		assertEmpty404(c, "/console/pets/row-detail/pet/999999/counts");
	}

	@Test void a06_accountDetail() throws Exception {
		var c = client();
		var f = json(c, "/console/accounts/row-detail/account/1", 200).getMap("fields");
		assertNotNull(f.getString("name"));
		assertNull(f.get("canEdit"));
		assertEmpty404(c, "/console/accounts/row-detail/account/999999");
	}

	@Test void a07_accountTabsAreDeclared() throws Exception {
		var tabs = tabIds(RowDetails.account(Labels.root()));
		assertEquals(List.of("details", "contacts", "deals", "activity"), tabs);
		assertEquals(List.of("details", "deals", "activity"), tabIds(RowDetails.contact(Labels.root())));
		assertEquals(List.of("summary", "lines", "activity"), tabIds(RowDetails.deal(List.of(), Labels.root())));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - the scoped rows behind the nested-table tabs
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b02_petHistoryIsScopedToThePet() throws Exception {
		var c = client();
		var rows = list(c, "/console/pets/history/rows?petId=1");
		for (var i = 0; i < rows.size(); i++) {
			assertEquals("Pet", rows.getMap(i).getString("entity"));
			assertEquals("1", rows.getMap(i).getString("entityId"));
		}
	}

	@Test void b03_petDealsAreThoseWithALineForThePet() throws Exception {
		var rows = list(client(), "/console/pets/deals/rows?petId=1");
		assertTrue(rows.size() > 0, "pet 1 is on at least one deal");
		var seen = new HashSet<Object>();
		for (var i = 0; i < rows.size(); i++) {
			var id = rows.getMap(i).getLong("id");
			assertTrue(seen.add(id), "each deal appears once");
			assertTrue(store().linesByDeal(id).stream().anyMatch(l -> l.getPetId() == 1), "deal " + id + " has a line for the pet");
		}
		var lonely = store().createPet(new Pet().setName("No Deals Yet"));
		assertEquals(0, list(client(), "/console/pets/deals/rows?petId=" + lonely.getId()).size());
	}

	@ParameterizedTest(name="{0}")
	@ValueSource(strings = {
		"/console/pets/history/rows?petId=999999", "/console/pets/deals/rows?petId=999999", "/console/pets/deals/rows"
	})
	void b05_unknownParentIs404(String path) throws Exception {
		client().get(path).accept("application/json").run().assertStatus(404);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - the detail each table declares
	//-----------------------------------------------------------------------------------------------------------------

	static Stream<Arguments> tables() {
		return Stream.of(
			Arguments.of("/console/pets", "pets", "/console/pets/row-detail/pet/{id}"),
			Arguments.of("/console/accounts", "accounts", "/console/accounts/row-detail/account/{id}"),
			Arguments.of("/console/pets/sold", "sold", "/console/pets/row-detail/soldPet/{id}"));
	}

	@ParameterizedTest(name="{0}")
	@MethodSource("tables")
	void c01_tableDeclaresItsDetail(String path0, String card, String endpoint) throws Exception {
		for (var suffix : new String[] {"", "?builder"}) {
			var page = path(path0, suffix);
			assertPage(page(client(), page)).isValid().hasCard(card, "datatables")
				.hasCardKey(card, "/table/detail/endpoint", endpoint)
				.hasCardKey(card, "/table/detail/mode", "bean");
		}
	}

	@Test void c02_inlineDetails() throws Exception {
		for (var suffix : new String[] {"", "?builder"}) {
			assertPage(page(client(), path("/console/pets/changes", suffix))).hasCardKey("changes", "/table/detail/mode", "inline");
			assertPage(page(client(), path("/console/ops/audit", suffix))).hasCardKey("audit", "/table/detail/mode", "inline");
			assertPage(page(client(), path("/console/pets/1/history", suffix))).hasCardKey("history", "/table/detail/mode", "inline");
		}
	}

	@Test void c03_detailsCarryTheirNestedTabs() throws Exception {
		var pets = card(page(client(), "/console/pets?builder"), "pets");
		var kinds = pets.getMap("table").getMap("detail").getList("tabs").stream().map(x -> ((Map<?,?>)x).get("id")).toList();
		assertEquals(List.of("details", "deals", "history"), kinds);
	}

	private static String path(String base, String suffix) {
		return base + suffix;
	}

	private static JsonMap card(String html, String id) {
		return assertPage(html).card(id);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - the related-records tabs
	//-----------------------------------------------------------------------------------------------------------------

	private static Map<?,?> tab(RowDetail d, String id) throws Exception {
		return new JsonMap(Json.of(d)).getList("tabs").stream().map(x -> (Map<?,?>)x).filter(t -> id.equals(t.get("id"))).findFirst().orElseThrow();
	}

	@Test void c01_countsComeFromTheStoreIndexes() throws Exception {
		var c = client();
		var open = store().dealsByAccount(1).stream().filter(d -> d.getStage() != DealStage.WON && d.getStage() != DealStage.LOST).count();
		var cid = store().getContacts().iterator().next().getId();
		var did = store().getDeals().iterator().next().getId();
		var acct = json(c, "/console/accounts/row-detail/account/1/counts", 200).getMap("counts");
		assertEquals(store().contactsByAccount(1).size(), acct.getInt("contacts"));
		assertEquals(open, acct.getLong("deals"));
		assertEquals(store().dealsByContact(cid).size(), json(c, "/console/contacts/row-detail/contact/" + cid + "/counts", 200).getMap("counts").getInt("deals"));
		assertEquals(store().linesByDeal(did).size(), json(c, "/console/deals/row-detail/deal/" + did + "/counts", 200).getMap("counts").getInt("lines"));
	}

	@Test void c02_openDealsFeedAppliesTheStageFilter() throws Exception {
		var c = client();
		var all = list(c, "/console/accounts/deals/rows?accountId=1");
		var open = list(c, "/console/accounts/deals/rows?accountId=1&stage=" + URLEncoder.encode(RowDetails.OPEN_STAGES, UTF_8));
		assertTrue(open.size() <= all.size());
		for (var i = 0; i < open.size(); i++)
			assertNotEquals("WON", open.getMap(i).getString("stage"));
		assertEquals(all.stream().filter(x -> !"WON".equals(((Map<?,?>)x).get("stage")) && !"LOST".equals(((Map<?,?>)x).get("stage"))).count(), open.size());
	}

	@Test void c03_relatedTabWire() throws Exception {
		var d = RowDetails.account(Labels.root());
		var deals = tab(d, "deals");
		var related = (Map<?,?>)deals.get("related");
		assertEquals("accountId", related.get("foreignKey"));
		assertEquals("/console/deals", related.get("viewAll"));
		assertEquals(Map.of("stage", RowDetails.OPEN_STAGES), related.get("filters"));
		var nested = (Map<?,?>)deals.get("nested");
		assertEquals("account-deals-in-deals", ((Map<?,?>)nested.get("view")).get("id"));
		assertTrue(((String)((Map<?,?>)nested.get("meta")).get("dataUrl")).startsWith("/console/accounts/deals/rows?stage="));
		assertEquals("Open deals", deals.get("title"));
	}

	@Test void c04_relatedCopyCarriesNoPageState() throws Exception {
		for (var d : List.of(RowDetails.account(Labels.root()), RowDetails.contact(Labels.root()), RowDetails.deal(List.of("manager"), Labels.root()), RowDetails.pet())) {
			for (var t : new JsonMap(Json.of(d)).getList("tabs")) {
				var nested = ((Map<?,?>)t).get("nested");
				if (nested == null)
					continue;
				var n = (Map<?,?>)nested;
				assertNull(n.get("selection"));
				assertNull(n.get("detail"));
				var meta = (Map<?,?>)n.get("meta");
				for (var k : List.of("bulk", "ribbon", "urlState", "exportUrl", "cache"))
					assertNull(meta.get(k), k);
			}
		}
	}

	@Test void c05_linesTabKeepsItsRowActionsAndFooterAndGetsACreateButton() throws Exception {
		var lines = tab(RowDetails.deal(List.of("manager"), Labels.root()), "lines");
		var related = (Map<?,?>)lines.get("related");
		var create = (Map<?,?>)related.get("create");
		assertEquals("add-line", create.get("id"));
		assertEquals("/console/deals/{dealId}/lines/add-form", create.get("form"));
		var meta = (Map<?,?>)((Map<?,?>)lines.get("nested")).get("meta");
		assertNotNull(meta.get("rowActions"));
		assertNotNull(meta.get("footer"), "the SUM(lineTotal) footer stays");
	}
}
