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
package org.apache.juneau.petstore.console.pets;

import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * P4: one pet at nav depth 4 (Summary with inline edit, Photo, Deals with a selected deal, History).
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class PetDetail_Test extends TestBase {

	private static String html(MockRestClient c, String path, int status) throws Exception {
		return c.get(path).accept("text/html").run().assertStatus(status).getContent().asString();
	}

	private static JsonMap json(MockRestClient c, String path) throws Exception {
		return new JsonMap(c.get(path).accept("application/json").run().assertStatus(200).getContent().asString());
	}

	private static JsonList jsonList(MockRestClient c, String path) throws Exception {
		return new JsonList(c.get(path).accept("application/json").run().assertStatus(200).getContent().asString());
	}

	private static long create(MockRestClient c, String name) throws Exception {
		return new JsonMap(c.post("/console/pets", Json.of(Map.of("name", name, "price", 3))).contentType("application/json").accept("application/json")
			.run().assertStatus(200).getContent().asString()).getMap("row").getLong("id");
	}

	/** @return The first seeded pet that has a deal line: {@code [petId, dealId]}. */
	private static long[] seededDeal(MockRestClient c) throws Exception {
		for (var id = 1; id < 200; id++) {
			var rows = jsonList(c, "/console/pets/" + id + "/deals/rows");
			if (! rows.isEmpty())
				return new long[] { id, rows.getMap(0).getLong("id") };
		}
		throw new AssertionError("No seeded pet has a deal");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - nav depth and tabs
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_bareIdRedirectsToSummary() throws Exception {
		rawClient().get("/console/pets/1").run().assertStatus(303).assertHeader("Location").isContains("/console/pets/1/summary");
	}

	@Test void a02_summaryAtDepthThree() throws Exception {
		assertPage(page(client(), "/console/pets/1/summary")).isValid()
			.hasActiveNav("pets", "p1", "summary")
			.hasNavChildren("pets/p1", "summary", "photo", "deals", "history")
			.hasNavHref("pets/p1/deals", "/console/pets/1/deals")
			.hasTitle("Mr. Frisky")
			.hasCard("pet", "datatables")
			.hasCardKey("pet", "/table/dataUrl", "/console/pets/1/row");
	}

	@Test void a03_dealAtDepthFour() throws Exception {
		var c = client();
		var d = seededDeal(c);
		var pet = "p" + d[0];
		var deal = "d" + d[1];
		var html = page(c, "/console/pets/" + d[0] + "/deals/" + d[1]);
		assertPage(html).isValid()
			.hasActiveNav("pets", pet, "deals", deal)
			.hasNavPath("pets", pet, "deals", deal)
			.hasCardOrder("pet-deals", "deal")
			.hasCard("deal", "html");
	}

	@Test void a04_dealsTabWithNothingSelected() throws Exception {
		assertPage(page(client(), "/console/pets/1/deals")).isValid()
			.hasActiveNav("pets", "p1", "deals")
			.hasNavChildren("pets/p1/deals")
			.hasCardOrder("pet-deals");
	}

	@Test void a05_unknownTab404() throws Exception {
		client().get("/console/pets/1/nope").run().assertStatus(404).assertContent().isContains("Unknown tab 'nope'");
	}

	@Test void a06_literalSegmentsBeatId() throws Exception {
		var c = client();
		assertPage(page(c, "/console/pets/sold")).hasCard("sold", "datatables");
		assertPage(page(c, "/console/pets/changes")).hasCard("changes", "datatables");
		assertPage(page(c, "/console/pets")).hasCard("pets", "datatables");
	}

	@Test void a07_otherPagesHaveNoViewerFacts() throws Exception {
		assertNotContains(() -> "only P4 pages seed the viewer facts", "\"viewer\"", page(client(), "/console/pets"));
	}

	@Test void a08_hostileNameIsEscaped() throws Exception {
		var c = client();
		var name = "</script><img src=x onerror=1>\"'";
		var id = create(c, name);
		// The builder twin hand-builds the photo card's markup, so it is checked too.
		for (var query : List.of("", "?builder"))
			for (var tab : List.of("summary", "photo", "deals")) {
				var path = "/console/pets/" + id + "/" + tab + query;
				var html = page(c, path);
				assertPage(html).isValid().hasTitle(name);
				assertNotContains(() -> "raw markup from the pet name on " + path, "<img src=x", html);
			}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - not found
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_unknownPetRendersNotFoundCard() throws Exception {
		var html = html(client(), "/console/pets/99999/summary", 404);
		assertPage(html).isValid().hasActiveNav("pets").hasCard("not-found", "html");
		assertContains("Unknown pet &#39;99999&#39;", html);
	}

	@Test void b02_unknownDeal404() throws Exception {
		client().get("/console/pets/1/deals/99999").run().assertStatus(404).assertContent().isContains("Unknown deal '99999'");
	}

	@Test void b03_dealOfAnotherPet404() throws Exception {
		var c = client();
		var d = seededDeal(c);
		var other = create(c, "Dealless");
		c.get("/console/pets/" + other + "/deals/" + d[1]).run().assertStatus(404).assertContent().isContains("Unknown deal '" + d[1] + "'");
	}

	@Test void b04_unknownPetBeatsUnknownDeal() throws Exception {
		var html = html(client(), "/console/pets/99999/deals/1", 404);
		assertPage(html).isValid().hasCard("not-found", "html");
		assertContains("Unknown pet &#39;99999&#39;", html);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - R11 inline edit (stage)
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_inlineEditEnvelopeStages() throws Exception {
		// The 'edit' renderer commits {fields:{<column>:value}} through the row action's endpoint.
		var c = client();
		var id = create(c, "Inline");
		var r = new JsonMap(c.post("/console/pets/" + id + "/stage", "{\"action\":\"reprice\",\"targetId\":\"" + id + "\",\"fields\":{\"price\":\"44.5\"}}")
			.contentType("application/json").accept("application/json").run().assertStatus(200).getContent().asString());
		assertBean(r, "outcome,row{petId,field,newValue,state,author}", "success,{" + id + ",price,44.5,PENDING,anonymous}");
		assertBean(json(c, "/petstore/pets/" + id), "name,price", "Inline,3.0");
	}

	@Test void c02_inlineEditEnvelopeTakesExactlyOneField() throws Exception {
		var c = client();
		var id = create(c, "Twofield");
		c.post("/console/pets/" + id + "/stage", "{\"fields\":{\"name\":\"a\",\"price\":\"1\"}}").contentType("application/json").run()
			.assertStatus(400).assertContent().isContains("Exactly one field can be staged at a time; got '2'");
		c.post("/console/pets/" + id + "/stage", "{\"fields\":{}}").contentType("application/json").run()
			.assertStatus(400).assertContent().isContains("Exactly one field can be staged at a time; got '0'");
	}

	@Test void c03_inlineEditEnvelopeValidates() throws Exception {
		var c = client();
		var id = create(c, "Validated");
		c.post("/console/pets/" + id + "/stage", "{\"fields\":{\"price\":\"-1\"}}").contentType("application/json").run()
			.assertStatus(400).assertContent().isContains("Price '-1' must be a non-negative number");
		c.post("/console/pets/99999/stage", "{\"fields\":{\"name\":\"x\"}}").contentType("application/json").run()
			.assertStatus(404).assertContent().isContains("Unknown pet '99999'");
	}

	@Test void c04_summaryEditColumnsUseTheStageActions() throws Exception {
		var t = assertPage(page(client(), "/console/pets/1/summary")).card("pet").getMap("table");
		assertBean(t, "dataMode,rowActions{#{id,endpoint,method}}", "client,{[{rename,/console/pets/{id}/stage,POST},{reprice,/console/pets/{id}/stage,POST},{sell,/console/pets/{id}/sell,POST}]}");
		// present=inline: the pencil edit cell commits them and the row menu omits them (and carry no form).
		// A null form is omitted from the wire, which BCT reports as a missing property rather than null.
		assertFalse(t.getList("rowActions").getMap(0).containsKey("form"));
		assertBean(t.getList("rowActions").getMap(0), "present", "inline");
		// A null form is omitted from the wire, which BCT reports as a missing property rather than null.
		assertFalse(t.getList("rowActions").getMap(1).containsKey("form"));
		assertBean(t.getList("rowActions").getMap(1), "present", "inline");
		var name = t.getList("columns").getMap(1);
		assertBean(name, "key,render{id,meta{action,column}}", "name,{edit,{rename,name}}");
	}

	@Test void c05_stageRejectsAMissingField() throws Exception {
		// A row-menu click with no dialog sends only the action envelope.
		var c = client();
		var id = create(c, "Fieldless");
		for (var body : List.of("{\"action\":\"rename\",\"targetId\":\"" + id + "\"}", "{\"field\":\"\",\"value\":\"x\"}", "{\"fields\":{\" \":\"x\"}}"))
			c.post("/console/pets/" + id + "/stage", body).contentType("application/json").run()
				.assertStatus(400).assertContent().isContains("Missing field to stage");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - R4 visibility, R12 related list, history
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_photoUploadOmittedForNonAdmin() throws Exception {
		var html = page(client(), "/console/pets/1/photo");
		assertPage(html).isValid().hasActiveNav("pets", "p1", "photo").hasCardOrder("photo");
		assertContains("\"viewer\":{\"roles\":[\"manager\"]}", html);
	}

	@Test void d02_photoUploadShownForAdmin() throws Exception {
		var html = client().get("/console/pets/1/photo").accept("text/html").header("Authorization", "Bearer petstore-admin").run()
			.assertStatus(200).getContent().asString();
		assertPage(html).isValid().hasCardOrder("photo", "photo-upload").hasCard("photo-upload", "html")
			.templateContains("photo", "/petstore/pets/1/photo")
			.templateContains("photo-upload", "data-petstore-upload=\"/petstore/pets/1/photo\"");
		assertContains("\"viewer\":{\"roles\":[\"admin\",\"manager\"]}", html);
	}

	private static final String API_TOKEN = "0123456789abcdef".repeat(8);

	private static String adminPhotoPage(String suffix, boolean withToken) throws Exception {
		var r = client().get("/console/pets/1/photo" + suffix).accept("text/html").header("Authorization", "Bearer petstore-admin");
		if (withToken)
			r = r.attribute(PetstoreApiBoundary.TOKEN_ATTRIBUTE, API_TOKEN);
		return r.run().assertStatus(200).getContent().asString();
	}

	// Premise pin, not CSRF evidence: without the boundary's attributes the form renders no token (fails closed).
	@Test void d07_photoUploadFormOmitsTheTokenWithoutTheBoundary() throws Exception {
		for (var suffix : List.of("", "?builder")) {
			var html = adminPhotoPage(suffix, false);
			assertPage(html).isValid().templateContains("photo-upload", "data-petstore-upload=");
			assertNotContains(() -> "api token attribute without the boundary" + suffix, "data-petstore-csrf", html);
		}
	}

	@Test void d08_photoUploadFormCarriesTheApiToken() throws Exception {
		for (var suffix : List.of("", "?builder")) {
			var html = adminPhotoPage(suffix, true);
			assertPage(html).isValid().templateContains("photo-upload", "data-petstore-csrf=\"" + API_TOKEN + "\"");
			// The header name is fixed in petstore.js, not stamped on the page.
			assertNotContains(() -> "header name stamped on the page" + suffix, "data-petstore-csrf-header", html);
		}
	}

	@Test void d03_summaryRowIsThisPet() throws Exception {
		var c = client();
		var list = jsonList(c, "/console/pets/1/row");
		assertSize(1, list);
		assertBean(list.getMap(0), "id,name", "1,Mr. Frisky");
		c.get("/console/pets/99999/row").run().assertStatus(404);
	}

	@Test void a10_dealsTabUsesLinesByPet() throws Exception {
		var c = client();
		var d = seededDeal(c);
		assertPage(page(c, "/console/pets/" + d[0] + "/deals"))
			.hasCardKey("pet-deals", "/table/dataUrl", "/console/pets/" + d[0] + "/deals/rows");
		var rows = jsonList(c, "/console/pets/" + d[0] + "/deals/rows");
		assertTrue(rows.stream().anyMatch(r -> ((JsonMap)r).getLong("id") == d[1]), "the deal with a line for the pet is listed");
		var fresh = create(c, "Lineless");
		assertSize(0, jsonList(c, "/console/pets/" + fresh + "/deals/rows"));
		c.get("/console/pets/99999/deals/rows").run().assertStatus(404);
	}

	@Test void a11_stockFieldShown() throws Exception {
		var html = page(client(), "/console/pets/1/summary");
		assertContains("\"key\":\"stock\"", html);
		var builder = page(client(), "/console/pets/1/summary?builder");
		assertContains("\"stock\"", builder);
	}

	@Test void d06_historyTab() throws Exception {
		var c = client();
		var id = create(c, "Chronicled");
		c.put("/console/pets/" + id, "{\"name\":\"Chronicled\",\"price\":40}").contentType("application/json").run().assertStatus(200);
		assertPage(page(c, "/console/pets/" + id + "/history")).isValid().hasActiveNav("pets", "p" + id, "history").hasCard("history", "html");
		assertContains("data-juneau-timeline", page(c, "/console/pets/" + id + "/history"));
		assertContains("/console/pets/" + id + "/history/timeline", page(c, "/console/pets/" + id + "/history"));
		var page = new JsonMap(c.get("/console/pets/" + id + "/history/timeline").accept("application/json").run().assertStatus(200).getContent().asString());
		assertEquals(2, page.getInt("total"));
		assertEquals(2, page.getList("entries").size());
	}
}
