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
package org.apache.juneau.petstore.console.deals;

import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

/**
 * The viewer token and the inline select edits on the Deals page: {@code $me} in a filter, the "mine" preset,
 * the stage and owner selects, and the {@code canReassign} flag that gates the owner select.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsViewer_Test extends TestBase {

	private static final String MANAGER = "petstore-manager";
	private static final String REP = "petstore-rep";
	private static final String REP_02 = "petstore-rep-02";
	private static final String VIEWER = "petstore-viewer";

	private static String table(String token) throws Exception {
		return assertPage(page(as(token), "/console/deals")).card("deals").getMap("table").toString();
	}

	private static List<String> owners(String token, String expression) throws Exception {
		var seen = new LinkedHashSet<String>();
		for (var m : query(as(token), where("owner", expression)).getList("data").elements(JsonMap.class))
			seen.add(m.getString("owner"));
		return List.copyOf(seen);
	}

	//------------------------------------------------------------------------------------------------------------------
	// a - canReassign
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_onlyAManagerMayReassign() {
		assertTrue(PetstoreRoles.canReassign(List.of(PetstoreRoles.MANAGER)));
		assertTrue(PetstoreRoles.canReassign(PetstoreRoles.forUser("admin", true)));
		assertFalse(PetstoreRoles.canReassign(List.of(PetstoreRoles.REP)));
		assertFalse(PetstoreRoles.canReassign(List.of(PetstoreRoles.VIEWER)));
		assertFalse(PetstoreRoles.canReassign(List.of()));
	}

	@Test void a02_theRowFlagFollowsTheRoleNotTheOwner() throws Exception {
		var d = newDeal("rep01", "Reassign Flag");
		assertEquals(true, rowFlag(MANAGER, d, "canReassign"));
		assertEquals(false, rowFlag(REP, d, "canReassign"), "the owner may edit the deal but not reassign it");
		assertEquals(false, rowFlag(VIEWER, d, "canReassign"));
	}

	private static Boolean rowFlag(String token, Deal d, String flag) throws Exception {
		var cols = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"canReassign\"},{\"data\":\"stageOptions\"}]}";
		for (var m : query(as(token), cols).getList("data").elements(JsonMap.class))
			if (m.getLong("id") == d.getId())
				return m.getBoolean(flag);
		return null;
	}

	@Test void a03_stageOptionsAreOpenStagesForAWriterAndEmptyOtherwise() throws Exception {
		var cols = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"stage\"},{\"data\":\"stageOptions\"}]}";
		var won = seeded(DealStage.WON);
		var open = newDeal("rep01", "Options Open");
		for (var m : query(as(MANAGER), cols).getList("data").elements(JsonMap.class)) {
			if (m.getLong("id") == won.getId())
				assertTrue(m.getList("stageOptions").isEmpty(), "a won deal cannot move");
			if (m.getLong("id") == open.getId())
				assertEquals(List.of("LEAD", "QUALIFIED", "PROPOSAL", "NEGOTIATION"), List.copyOf(m.getList("stageOptions")));
		}
		for (var m : query(as(VIEWER), cols).getList("data").elements(JsonMap.class))
			assertTrue(m.getList("stageOptions").isEmpty(), "a viewer gets no choices");
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - $me in a filter
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_meIsTheCallersOwnDeals() throws Exception {
		newDeal("rep01", "Mine One");
		newDeal("rep02", "Mine Two");
		assertEquals(List.of("rep01"), owners(REP, "$eq($me)"));
		assertEquals(List.of("rep02"), owners(REP_02, "$eq($me)"));
	}

	@Test void b02_meWithNoTokenIs400() throws Exception {
		client().post("/console/deals/query", where("owner", "$eq($me)")).contentType("application/json").run().assertStatus(400);
	}

	@Test void b03_aFilterWithNoTokenStillRunsWithNoViewer() throws Exception {
		client().post("/console/deals/query", where("owner", "$eq(rep01)")).contentType("application/json").run().assertStatus(200);
	}

	@Test void b04_theEscapedFormIsAnOrdinaryValue() throws Exception {
		assertEquals(List.of(), owners(REP, "$eq($$me)"));
	}

	@Test void b05_exportResolvesTheViewerToo() throws Exception {
		newDeal("rep01", "Export Mine");
		newDeal("rep02", "Export Other");
		var body = "{\"format\":\"csv\",\"columns\":[\"name\",\"owner\"],\"request\":" + where("owner", "$eq($me)") + "}";
		var csv = as(REP).post("/console/deals/export", body).contentType("application/json").run().assertStatus(200).getContent().asString();
		assertTrue(csv.contains("Export Mine"), csv);
		assertFalse(csv.contains("Export Other"), csv);
		client().post("/console/deals/export", body).contentType("application/json").run().assertStatus(400);
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - the page: facts, preset, selects
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_theViewerFactCarriesTheIdAndName() throws Exception {
		var t = page(as(REP), "/console/deals").toString();
		assertTrue(t.contains("\"viewer\""), "the facts carry a viewer");
		assertTrue(t.contains("rep01"), t);
	}

	@Test void c02_theMinePresetIsOfferedToASignedInCaller() throws Exception {
		assertTrue(table(REP).contains("My open deals"));
		assertTrue(table(MANAGER).contains("My open deals"));
		assertFalse(assertPage(page(client(), "/console/deals")).card("deals").getMap("table").toString().contains("My open deals"), "no one is signed in, so $me has no meaning");
	}

	@Test void c03_theStageSelectBelongsToWriters() throws Exception {
		assertTrue(table(REP).contains("edit-stage"));
		assertTrue(table(MANAGER).contains("edit-stage"));
		assertFalse(table(VIEWER).contains("edit-stage"));
	}

	@Test void c04_theOwnerSelectBelongsToManagers() throws Exception {
		assertTrue(table(MANAGER).contains("edit-owner"));
		assertFalse(table(REP).contains("edit-owner"));
		assertFalse(table(VIEWER).contains("edit-owner"));
	}

	//------------------------------------------------------------------------------------------------------------------
	// d - the writes behind the selects
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_aRepMovesItsOwnDealWithTheFieldsShape() throws Exception {
		var d = newDeal("rep01", "Select Stage");
		as(REP).put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals(DealStage.QUALIFIED, store().getDeal(d.getId()).getStage());
	}

	@Test void d02_aRepCannotMoveSomeoneElsesDeal() throws Exception {
		var d = newDeal("rep01", "Select Stage Refused");
		as(REP_02).put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(403);
		assertEquals(DealStage.LEAD, store().getDeal(d.getId()).getStage());
	}

	@Test void d03_aRepCannotReassignEvenItsOwnDeal() throws Exception {
		var d = newDeal("rep01", "Select Owner Refused");
		as(REP).put("/console/deals/" + d.getId() + "/owner", "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(403);
		assertEquals("rep01", store().getDeal(d.getId()).getOwner());
	}

	@Test void d04_aManagerReassignsWithTheFieldsShape() throws Exception {
		var d = newDeal("rep01", "Select Owner");
		as(MANAGER).put("/console/deals/" + d.getId() + "/owner", "{\"fields\":{\"owner\":\"rep03\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals("rep03", store().getDeal(d.getId()).getOwner());
	}
}
