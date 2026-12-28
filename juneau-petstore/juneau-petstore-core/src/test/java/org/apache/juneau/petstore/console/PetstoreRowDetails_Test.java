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
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.RowDetail;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.Json;
import org.apache.juneau.petstore.console.pages.Labels;
import org.apache.juneau.petstore.console.pages.RowDetails;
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
		assertTrue(json(c, "/console/pets/row-detail/pet/1/counts", 200).getMap("counts").isEmpty()); // the nested tabs count their own rows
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
}
