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

import static org.apache.juneau.bct.BctAssertions.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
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
 * The Deals page endpoints: the server-mode query with its presets, grouping and footer totals, the new-deal dialog,
 * the stage moves and the per-row flags the server works out for the caller.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsRest_Test extends TestBase {

	private static final String PAGE = "{\"draw\":1,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"}]}";

	private static String wizard(long accountId, long contactId, String name, String line) {
		return "{\"fields\":{\"accountId\":\"" + accountId + "\",\"contactId\":\"" + contactId + "\",\"name\":\"" + name + "\"" + line + "}}";
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the server-mode query, presets, grouping
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_queryPagesAndCounts() throws Exception {
		var r = query(client(), PAGE);
		assertTrue(r.getInt("recordsTotal") >= 10);
		assertSize(10, r.getList("data"));
	}

	@Test void a02_presetsAreOnThePageAndNeedsApprovalIsForManagersOnly() throws Exception {
		var manager = assertPage(page(as("petstore-manager"), "/console/deals")).card("deals").getMap("table").toString();
		var rep = assertPage(page(as("petstore-rep"), "/console/deals")).card("deals").getMap("table").toString();
		for (var label : new String[] {"Open deals", "Closing this month", "In negotiation", "Won", "Lost"}) {
			assertTrue(manager.contains(label), label);
			assertTrue(rep.contains(label), label);
		}
		assertTrue(manager.contains("Needs approval"));
		assertFalse(rep.contains("Needs approval"));
	}

	@Test void a03_openPresetFilterKeepsOnlyOpenStages() throws Exception {
		var rows = query(client(), where("stage", "$in(LEAD,QUALIFIED,PROPOSAL,NEGOTIATION)")).getList("data").elements(JsonMap.class);
		assertTrue(rows.iterator().hasNext());
		for (var row : rows)
			assertNotEquals("WON", row.getString("stage"));
	}

	@Test void a04_closingThisMonthFilterKeepsADealClosingThisMonth() throws Exception {
		var month = YearMonth.from(PetstoreSeed.now().atOffset(ZoneOffset.UTC));
		var d = newDeal("rep01", "Closing This Month Deal", month.atDay(15));
		var farAway = newDeal("rep01", "Closing Far Away Deal", month.atDay(15).plusYears(5));
		var ids = new ArrayList<Long>();
		for (var row : query(client(), where("expectedClose", "$between(" + month.atDay(1) + "," + month.atEndOfMonth() + ")")).getList("data").elements(JsonMap.class))
			ids.add(row.getLong("id"));
		assertTrue(ids.contains(d.getId()));
		assertFalse(ids.contains(farAway.getId()));
	}

	@Test void a05_groupFooterTotalsAreAskedForAndAnswered() throws Exception {
		var body = "{\"draw\":1,\"length\":5,\"columns\":[{\"data\":\"id\"},{\"data\":\"amount\"}],\"juneau\":{\"aggregates\":[{\"column\":\"amount\",\"fn\":\"sum\"}]}}";
		assertNotEmpty(query(client(), body).getList("aggregates"));
		var groups = "{\"draw\":1,\"length\":5,\"columns\":[{\"data\":\"id\"},{\"data\":\"stage\"}],\"juneau\":{\"groups\":{\"by\":[\"stage\"],\"aggregates\":[{\"column\":\"amount\",\"fn\":\"sum\"}]}}}";
		assertNotEmpty(query(client(), groups).getList("groups"));
		assertFalse(query(client(), PAGE).containsKey("groups"), "no groups unless asked for");
	}

	@Test void a06_malformedExpressionIs200WithError() throws Exception {
		client().post("/console/deals/query", "{\"draw\":4,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"stage\",\"search\":{\"value\":\"$nope(x)\"}}]}").contentType("application/json").run()
			.assertStatus(200).assertContent().isContains("\"draw\":4", "\"error\":");
	}

	@Test void a07_rowsCarryTheAccountAndContactNamesAndNoContactDetails() throws Exception {
		var d = newDeal("rep01", "Named Deal");
		var row = row(client(), d.getId());
		assertNotNull(row);
		var body = query(client(), "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"accountName\"},{\"data\":\"contactName\"},{\"data\":\"email\"},{\"data\":\"phone\"}]}");
		for (var m : body.getList("data").elements(JsonMap.class)) {
			assertTrue(m.containsKey("accountName"));
			assertTrue(m.containsKey("contactName"));
			assertFalse(m.containsKey("email"));
			assertFalse(m.containsKey("phone"));
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - the new-deal dialog
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_wizardCreatesADealWithOneLineAndTheRightAmount() throws Exception {
		var contact = someContact();
		var pet = store().getPet(1);
		var line = ",\"petId\":\"1\",\"quantity\":\"2\",\"unitPrice\":\"\"";
		var created = new JsonMap(as("petstore-rep").post("/console/deals", wizard(contact.getAccountId(), contact.getId(), "Wizard Deal", line)).contentType("application/json").run()
			.assertStatus(200).getContent().asString());
		var row = created.getMap("row");
		var stored = store().getDeal(row.getLong("id"));
		assertNotNull(stored);
		assertEquals(DealStage.LEAD, stored.getStage());
		assertEquals("rep01", stored.getOwner());
		assertEquals(1, stored.getLineCount());
		assertEquals(2 * pet.getPrice(), stored.getAmount(), 0.01);
		assertEquals(1, row.getInt("lineCount"));
	}

	@Test void b02_wizardWithoutALineCreatesAnEmptyDeal() throws Exception {
		var contact = someContact();
		var created = new JsonMap(as("petstore-rep").post("/console/deals", wizard(contact.getAccountId(), contact.getId(), "No Line Deal", "")).contentType("application/json").run()
			.assertStatus(200).getContent().asString());
		assertEquals(0, store().getDeal(created.getMap("row").getLong("id")).getLineCount());
	}

	@Test void b03_aContactOfAnotherAccountIs400() throws Exception {
		var contact = someContact();
		var other = store().getAccounts().stream().filter(a -> a.getId() != contact.getAccountId()).findFirst().orElseThrow();
		as("petstore-rep").post("/console/deals", wizard(other.getId(), contact.getId(), "Mismatch", "")).contentType("application/json").run().assertStatus(400);
	}

	@Test void b03a_updatingToAContactOfAnotherAccountIs400() throws Exception {
		var deal = newDeal("rep01", "Update Mismatch");
		var foreign = store().getContacts().stream().filter(c -> c.getAccountId() != deal.getAccountId()).findFirst().orElseThrow();
		as("petstore-rep").put("/console/deals/" + deal.getId(), "{\"fields\":{\"contactId\":\"" + foreign.getId() + "\"}}").contentType("application/json").run().assertStatus(400);
		assertEquals(deal.getContactId(), store().getDeal(deal.getId()).getContactId());
		var same = store().getContacts().stream().filter(c -> c.getAccountId() == deal.getAccountId()).findFirst().orElseThrow();
		as("petstore-rep").put("/console/deals/" + deal.getId(), "{\"fields\":{\"contactId\":\"" + same.getId() + "\"}}").contentType("application/json").run().assertStatus(200);
	}

	@Test void b04_missingNameAccountOrContactIs400() throws Exception {
		var contact = someContact();
		var c = as("petstore-rep");
		c.post("/console/deals", wizard(contact.getAccountId(), contact.getId(), "  ", "")).contentType("application/json").run().assertStatus(400);
		c.post("/console/deals", "{\"fields\":{\"name\":\"X\",\"contactId\":\"" + contact.getId() + "\"}}").contentType("application/json").run().assertStatus(400);
		c.post("/console/deals", "{\"fields\":{\"name\":\"X\",\"accountId\":\"" + contact.getAccountId() + "\"}}").contentType("application/json").run().assertStatus(400);
	}

	@Test void b05_unknownPetIs404AndNothingIsCreated() throws Exception {
		var contact = someContact();
		var before = store().getDeals().size();
		as("petstore-rep").post("/console/deals", wizard(contact.getAccountId(), contact.getId(), "Bad Pet", ",\"petId\":\"999999\",\"quantity\":\"1\"")).contentType("application/json").run()
			.assertStatus(404);
		assertEquals(before, store().getDeals().size());
	}

	@Test void b06_theNewFormNarrowsTheContactsToTheAccount() throws Exception {
		var contact = someContact();
		var other = store().getContacts().stream().filter(c -> c.getAccountId() != contact.getAccountId()).findFirst().orElseThrow();
		var json = client().get("/console/deals/new-form?accountId=" + contact.getAccountId()).run().assertStatus(200).getContent().asString();
		assertTrue(json.contains("\"label\":\"" + contact.getFirstName() + " " + contact.getLastName() + " ("), json);
		assertFalse(json.contains("\"label\":\"" + other.getFirstName() + " " + other.getLastName() + " ("), json);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - stage moves
	//-----------------------------------------------------------------------------------------------------------------

	private static long changeActivities(long dealId) {
		return store().activitiesByDeal(dealId).stream().filter(a -> a.getKind() == ActivityKind.CHANGE).count();
	}

	@Test void c01_aStageMoveWritesAChangeActivity() throws Exception {
		var d = newDeal("rep01", "Move Me");
		var before = changeActivities(d.getId());
		put(as("petstore-rep"), "/console/deals/" + d.getId() + "/stage", "{\"stage\":\"QUALIFIED\"}");
		assertEquals(DealStage.QUALIFIED, store().getDeal(d.getId()).getStage());
		assertEquals(before + 1, changeActivities(d.getId()));
	}

	@Test void c02_wonWithAPendingLineIs409NamingTheLine() throws Exception {
		var d = newPendingDeal("rep01", "Pending Deal");
		var line = store().linesByDeal(d.getId()).get(0);
		assertTrue(line.isPendingApproval());
		var c = as("petstore-rep");
		var out = c.put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"WON\"}}").contentType("application/json").run().assertStatus(409).getContent().asString();
		assertTrue(out.contains(String.valueOf(line.getId())), out);
		assertEquals(DealStage.LEAD, store().getDeal(d.getId()).getStage());
	}

	@Test void c03_pendingApprovalsIsOnEveryRowAndTheManagerPresetFindsTheDeal() throws Exception {
		var d = newPendingDeal("rep01", "Needs Approval Deal");
		var rows = query(as("petstore-manager"), ALL).getList("data").elements(JsonMap.class);
		for (var m : rows)
			assertTrue(m.containsKey("pendingApprovals"), m.toString());
		var found = new ArrayList<Long>();
		for (var m : query(as("petstore-manager"), where("pendingApprovals", "$gt(0)")).getList("data").elements(JsonMap.class))
			found.add(m.getLong("id"));
		assertTrue(found.contains(d.getId()));
		assertEquals(1, row(as("petstore-manager"), d.getId()).getInt("pendingApprovals"));
	}

	@Test void c04_aLostMoveWithoutAReasonIs409() throws Exception {
		var d = newDeal("rep01", "Lose Me");
		as("petstore-rep").put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"LOST\"}}").contentType("application/json").run().assertStatus(409);
		assertEquals(DealStage.LEAD, store().getDeal(d.getId()).getStage());
		as("petstore-rep").put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"LOST\",\"lostReason\":\"Budget\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals(DealStage.LOST, store().getDeal(d.getId()).getStage());
	}

	@Test void c05_reopeningALostDealAsItsOwnerIs200AndWritesAChangeActivity() throws Exception {
		var d = newDeal("rep01", "Reopen Me");
		store().setStage(d.getId(), DealStage.LOST, "Budget", "console:rep01");
		var before = changeActivities(d.getId());
		as("petstore-rep").put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals(DealStage.QUALIFIED, store().getDeal(d.getId()).getStage());
		assertEquals(before + 1, changeActivities(d.getId()));
	}

	@Test void c06_badOrMissingStageIs400() throws Exception {
		var d = newDeal("rep01", "Bad Stage");
		var c = as("petstore-rep");
		c.put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{\"stage\":\"NOPE\"}}").contentType("application/json").run().assertStatus(400);
		c.put("/console/deals/" + d.getId() + "/stage", "{\"fields\":{}}").contentType("application/json").run().assertStatus(400);
	}

	@Test void c07_stageFormOptionsFollowTheStage() throws Exception {
		var open = newDeal("rep01", "Open Form");
		var lost = newDeal("rep01", "Lost Form");
		store().setStage(lost.getId(), DealStage.LOST, "Budget", "console:rep01");
		var c = as("petstore-rep");
		var openJson = c.get("/console/deals/" + open.getId() + "/stage-form").run().assertStatus(200).getContent().asString();
		assertTrue(openJson.contains("Mark won") && openJson.contains("Mark lost") && openJson.contains("lostReason"), openJson);
		var lostJson = c.get("/console/deals/" + lost.getId() + "/stage-form").run().assertStatus(200).getContent().asString();
		assertFalse(lostJson.contains("Mark won") || lostJson.contains("Mark lost"), lostJson);
		as("petstore-manager").get("/console/deals/" + seeded(DealStage.WON).getId() + "/stage-form").run().assertStatus(409);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the per-row flags
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_aWonRowHasNoStageChangeForAnyone() throws Exception {
		var id = seeded(DealStage.WON).getId();
		for (var token : new String[] {"petstore-manager", "petstore-rep", "petstore-viewer"}) {
			var row = row(as(token), id);
			assertNotNull(row, token);
			assertEquals(false, row.getBoolean("canChangeStage"), token);
		}
	}

	@Test void d02_aLostRowAllowsTheOwnerAndAManagerToReopen() throws Exception {
		var d = newDeal("rep01", "Lost Flags");
		store().setStage(d.getId(), DealStage.LOST, "Budget", "console:rep01");
		assertEquals(true, row(as("petstore-manager"), d.getId()).getBoolean("canChangeStage"));
		assertEquals(true, row(as("petstore-rep"), d.getId()).getBoolean("canChangeStage"));
		assertEquals(false, row(as("petstore-rep-02"), d.getId()).getBoolean("canChangeStage"));
		assertEquals(false, row(as("petstore-viewer"), d.getId()).getBoolean("canChangeStage"));
	}

	@Test void d03_canEditFollowsTheOwner() throws Exception {
		var d = newDeal("rep01", "Edit Flags");
		assertEquals(true, row(as("petstore-rep"), d.getId()).getBoolean("canEdit"));
		assertEquals(false, row(as("petstore-rep-02"), d.getId()).getBoolean("canEdit"));
		assertEquals(true, row(as("petstore-manager"), d.getId()).getBoolean("canEdit"));
		assertEquals(false, row(as("petstore-viewer"), d.getId()).getBoolean("canEdit"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// e - edit, delete, pages and feeds
	//-----------------------------------------------------------------------------------------------------------------

	@Test void e01_editKeepsWhatTheDialogLeavesOut() throws Exception {
		var d = newDeal("rep01", "Edit Me", LocalDate.of(2033, 3, 3));
		put(as("petstore-rep"), "/console/deals/" + d.getId(), "{\"name\":\"Edited\",\"priority\":\"true\"}");
		var stored = store().getDeal(d.getId());
		assertEquals("Edited", stored.getName());
		assertTrue(stored.isPriority());
		assertEquals(LocalDate.of(2033, 3, 3), stored.getExpectedClose());
	}

	@Test void e02_managerDeletesAndARepCannot() throws Exception {
		var d = newDeal("rep01", "Delete Me");
		as("petstore-rep").delete("/console/deals/" + d.getId()).run().assertStatus(403);
		as("petstore-manager").delete("/console/deals/" + d.getId()).run().assertStatus(200);
		assertNull(store().getDeal(d.getId()));
		as("petstore-manager").delete("/console/deals/" + d.getId()).run().assertStatus(404);
	}

	@Test void e03_theBareDealUrlRedirectsToTheSummaryAndTheTabsRender() throws Exception {
		var d = newDeal("rep01", "Page Deal");
		PetstoreConsoleFixture.rawClient().get("/console/deals/" + d.getId()).run().assertStatus(303).assertHeader("Location").isContains("/deals/" + d.getId() + "/summary");
		for (var tab : new String[] {"summary", "lines", "activity"})
			assertPage(client().get("/console/deals/" + d.getId() + "/" + tab + "?builder").accept("text/html").run().assertStatus(200).getContent().asString()).isValid();
		client().get("/console/deals/" + d.getId() + "/nope").run().assertStatus(404);
		client().get("/console/deals/999999/summary").run().assertStatus(404);
	}

	@Test void e04_theRowDetailFeedsMatchTheStore() throws Exception {
		var d = newPendingDeal("rep01", "Feed Deal");
		var c = client();
		var lines = new JsonList(c.get("/console/deals/lines/rows?dealId=" + d.getId()).run().assertStatus(200).getContent().asString());
		assertEquals(store().linesByDeal(d.getId()).size(), lines.size());
		assertEquals(lines.size(), new JsonList(c.get("/console/deals/" + d.getId() + "/lines/rows").run().assertStatus(200).getContent().asString()).size());
		var acts = new JsonList(c.get("/console/deals/activities/rows?dealId=" + d.getId()).run().assertStatus(200).getContent().asString());
		assertEquals(store().activitiesByDeal(d.getId()).size(), acts.size());
		for (var p : new String[] {"/console/deals/lines/rows?dealId=999999", "/console/deals/lines/rows", "/console/deals/999999/activities/rows"})
			c.get(p).run().assertStatus(404);
	}

	@Test void f01_frenchPageCarriesTheDealStrings() throws Exception {
		var html = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept-Language", "fr").build()
			.get("/console/deals").accept("application/json").run().assertStatus(200).getContent().asString();
		assertTrue(html.contains("petstore.deals.title"));
	}
}
