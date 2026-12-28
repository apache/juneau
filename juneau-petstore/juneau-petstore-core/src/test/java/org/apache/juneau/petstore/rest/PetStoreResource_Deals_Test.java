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
package org.apache.juneau.petstore.rest;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.settings.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.rest.client.classic.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The deal endpoints of {@link PetStoreResource}.
 *
 * <p>
 * Each test gets its own resource instance, so its own classic-rows store.  Deal 101 (owner rep01, PROPOSAL) carries
 * lines 1001 and 1002, deal 102 (owner rep02, NEGOTIATION) carries 1003 and 1004, and deal 103 (owner mgr01, LEAD)
 * carries 1005.  The classic pets 1-9 each hold one unit of stock.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close; Eclipse JDT @Owning warning is by design.
})
class PetStoreResource_Deals_Test extends TestBase {

	private static final String AUTH = "Authorization";

	private static MockRestClient client() {
		return MockRestClient.buildJsonLax(new PetStoreResource());
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	private static DealLine line(long petId, int quantity, double unitPrice, double discountPct) {
		return new DealLine().setPetId(petId).setQuantity(quantity).setUnitPrice(unitPrice).setDiscountPct(discountPct);
	}

	private static DealWithLines newDeal(String owner, DealLine... lines) {
		var d = new DealWithLines();
		d.setAccountId(1).setContactId(1).setName("Test deal").setOwner(owner);
		return d.setLines(List.of(lines));
	}

	// The derived properties (amount, lineCount, probability, lineTotal) are serialized but ignored when parsed,
	// so tests that check them read the response as a plain map.
	@SuppressWarnings("unchecked")
	private static Map<String,Object> map(RestResponse r) throws Exception {
		return r.getContent().as(Map.class);
	}

	private static double num(Map<String,Object> m, String key) {
		return ((Number)m.get(key)).doubleValue();
	}

	private static void secure(boolean on, ThrowingRunnable r) throws Exception {
		Settings.get().setLocal(ConsoleWrites.SECURE_PROPERTY, String.valueOf(on));
		try {
			r.run();
		} finally {
			Settings.get().unsetLocal(ConsoleWrites.SECURE_PROPERTY);
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - deals
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_postDealWithInitialLines() throws Exception {
		var c = client();
		var body = newDeal("rep01", line(1, 2, 10.0, 0), line(2, 1, 5.5, 0));
		body.setAmount(9999.0).setStage(DealStage.WON);  // derived and system values: ignored
		var created = map(c.post("/deals", body).run().assertStatus(200));
		assertEquals("LEAD", created.get("stage"));
		assertEquals("rep01", created.get("owner"));
		assertEquals(25.5, num(created, "amount"));
		assertEquals(2.0, num(created, "lineCount"));
		assertEquals(10.0, num(created, "probability"));
		assertEquals(2, ((List<?>)created.get("lines")).size());
		var fetched = map(c.get("/deals/" + created.get("id")).run().assertStatus(200));
		assertEquals(25.5, num(fetched, "amount"));
	}

	@Test void a02_getDealEmbedsLines() throws Exception {
		var c = client();
		var d = c.get("/deals/101").run().assertStatus(200).getContent().as(DealWithLines.class);
		assertBean(d, "id,name,stage", "101,Spring adoption drive,PROPOSAL");
		assertEquals(2, d.getLines().size());
		assertList(d.getLines().stream().map(DealLine::getId).toList(), "1001", "1002");
		assertBean(d.getLines().get(1), "discountPct,pendingApproval", "10.0,false");
		c.get("/deals/99999").run().assertStatus(404);
	}

	@Test void a03_listDealsHasNoLines() throws Exception {
		var content = client().get("/deals").run().assertStatus(200).getContent().asString();
		assertTrue(content.contains("Spring adoption drive"), content);
		assertFalse(content.contains("\"lines\""), content);
	}

	@Test void a04_putDealChangesEditableFields() throws Exception {
		var c = client();
		var d = c.put("/deals/103", new Deal().setName("Renamed").setPriority(true)).run().assertStatus(200).getContent().as(DealWithLines.class);
		assertBean(d, "name,priority", "Renamed,true");
		assertEquals(1, d.getLines().size());
		c.put("/deals/99999", new Deal().setName("Ghost")).run().assertStatus(404);
	}

	@Test void a05_deleteDealNeedsManager() throws Exception {
		var c = client();
		c.delete("/deals/101").header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.delete("/deals/101").run().assertStatus(200);
		c.get("/deals/101").run().assertStatus(404);
		c.delete("/deals/101").run().assertStatus(404);
	}

	@Test void a06_stageAndOwner() throws Exception {
		var c = client();
		var d = map(c.put("/deals/101/stage?stage=NEGOTIATION").run().assertStatus(200));
		assertEquals("NEGOTIATION", d.get("stage"));
		assertEquals(DealStage.NEGOTIATION.probability(), num(d, "probability"));
		c.put("/deals/101/stage").run().assertStatus(400);
		c.put("/deals/101/stage?stage=LOST").run().assertStatus(409);
		var lost = c.put("/deals/101/stage?stage=LOST&lostReason=Budget").run().assertStatus(200).getContent().as(DealWithLines.class);
		assertBean(lost, "stage,lostReason", "LOST,Budget");
		var moved = c.put("/deals/101/owner?owner=rep03").run().assertStatus(200).getContent().as(DealWithLines.class);
		assertEquals("rep03", moved.getOwner());
		c.put("/deals/101/owner?owner=").run().assertStatus(400);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - lines
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_addLineThenList() throws Exception {
		var c = client();
		var added = map(c.post("/deals/103/lines", line(4, 2, 0, 0)).run().assertStatus(200));
		assertEquals(103.0, num(added, "dealId"));
		assertEquals(4.0, num(added, "petId"));
		assertEquals(2.0, num(added, "quantity"));
		assertEquals(49.99, num(added, "unitPrice"));
		assertEquals(99.98, num(added, "lineTotal"));
		var lines = c.get("/deals/103/lines").run().assertStatus(200).getContent().as(DealLine[].class);
		assertEquals(2, lines.length);
		assertEquals(199.97, num(map(c.get("/deals/103").run()), "amount"));
		c.get("/deals/99999/lines").run().assertStatus(404);
		c.post("/deals/103/lines", line(4, 0, 0, 0)).run().assertStatus(409);
		c.post("/deals/103/lines", line(99999, 1, 0, 0)).run().assertStatus(404);
	}

	@Test void b02_updateLine() throws Exception {
		var c = client();
		var updated = map(c.put("/deals/103/lines/1005", line(2, 3, 0, 0)).run().assertStatus(200));
		assertEquals(3.0, num(updated, "quantity"));
		assertEquals(99.99, num(updated, "unitPrice"));
		assertEquals(299.97, num(updated, "lineTotal"));
		assertEquals(299.97, num(map(c.get("/deals/103").run()), "amount"));
	}

	@Test void b03_removeLine() throws Exception {
		var c = client();
		c.delete("/deals/101/lines/1002").run().assertStatus(200);
		assertEquals(1, c.get("/deals/101/lines").run().getContent().as(DealLine[].class).length);
		c.delete("/deals/101/lines/1002").run().assertStatus(404);
		c.delete("/deals/101/lines/1001").run().assertStatus(409);  // the last line of a deal past LEAD
	}

	@Test void b04_otherDealsLineIs404() throws Exception {
		var c = client();
		c.put("/deals/101/lines/1003", line(1, 5, 0, 0)).run().assertStatus(404);
		c.delete("/deals/101/lines/1003").run().assertStatus(404);
		c.put("/deals/101/lines/1003/approve").run().assertStatus(404);
		assertEquals(1, c.get("/deals/102/lines").run().getContent().as(DealLine[].class)[0].getQuantity());
		assertEquals(2, c.get("/deals/102/lines").run().getContent().as(DealLine[].class).length);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - stock
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_wonShortStockIs409WithMessage() throws Exception {
		var c = client();
		c.post("/deals/101/lines", line(1, 2, 0, 0)).run().assertStatus(200);
		var msg = c.put("/deals/101/stage?stage=WON").run().assertStatus(409).getContent().asString();
		assertTrue(msg.contains("Mr. Frisky (need 3, have 1)"), msg);
		assertEquals(DealStage.PROPOSAL, c.get("/deals/101").run().getContent().as(DealWithLines.class).getStage());
	}

	@Test void c02_wonDrawsStockDown() throws Exception {
		var c = client();
		c.put("/deals/101/stage?stage=WON").run().assertStatus(200);
		assertEquals(0, c.get("/pets/1").run().getContent().as(Pet.class).getStock());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - roles
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_repTokenOnOtherRepsDealIs403() throws Exception {
		var c = client();
		c.put("/deals/102/stage?stage=QUALIFIED").header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.put("/deals/102", new Deal().setName("Mine now")).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.post("/deals/102/lines", line(1, 1, 0, 0)).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.post("/deals", newDeal("rep02")).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.put("/deals/101/owner?owner=rep01").header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.put("/deals/101/stage?stage=QUALIFIED").header(AUTH, bearer("petstore-rep")).run().assertStatus(200);
		var own = c.post("/deals", newDeal(null)).header(AUTH, bearer("petstore-rep")).run().assertStatus(200).getContent().as(DealWithLines.class);
		assertEquals("rep01", own.getOwner());
	}

	@Test void d02_viewerWriteIs403() throws Exception {
		var c = client();
		c.put("/deals/101/stage?stage=QUALIFIED").header(AUTH, bearer("petstore-viewer")).run().assertStatus(403);
		c.post("/deals", newDeal("viewer")).header(AUTH, bearer("petstore-viewer")).run().assertStatus(403);
		c.get("/deals/101").header(AUTH, bearer("petstore-viewer")).run().assertStatus(200);
	}

	@Test void d03_noTokenActsAsManager() throws Exception {
		var c = client();
		c.put("/deals/102/stage?stage=QUALIFIED").run().assertStatus(200);
		var acts = c.get("/activities").run().getContent().as(Activity[].class);
		assertTrue(Arrays.stream(acts).anyMatch(a -> a.getSubject().contains("anonymous")), "expected a change activity by anonymous");
	}

	@Test void d04_unknownTokenIs401() throws Exception {
		var c = client();
		c.put("/deals/101/stage?stage=QUALIFIED").header(AUTH, bearer("petstore-rep-07")).run().assertStatus(401);
		c.post("/deals", newDeal("rep01")).header(AUTH, bearer("nope")).run().assertStatus(401);
		assertEquals(DealStage.PROPOSAL, c.get("/deals/101").run().getContent().as(DealWithLines.class).getStage());
	}

	@Test void d05_repAccountWriteIs403() throws Exception {
		var c = client();
		c.post("/accounts", new Account().setName("Acme")).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.put("/accounts/1", new Account().setCity("Reno")).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.delete("/accounts/1").header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.post("/accounts", new Account().setName("Acme")).header(AUTH, bearer("petstore-manager")).run().assertStatus(200);
	}

	@Test void d06_secureOnNoTokenWriteIs401() throws Exception {
		secure(true, () -> {
			var c = client();
			c.put("/deals/101/stage?stage=QUALIFIED").run().assertStatus(401);
			c.get("/deals/101").run().assertStatus(200);
			c.put("/deals/101/stage?stage=QUALIFIED").header(AUTH, bearer("petstore-manager")).run().assertStatus(200);
		});
	}

	//-----------------------------------------------------------------------------------------------------------------
	// e - discount approval
	//-----------------------------------------------------------------------------------------------------------------

	@Test void e01_repTwentyPercentIsPending() throws Exception {
		var c = client();
		var l = c.post("/deals/101/lines", line(4, 1, 0, 20)).header(AUTH, bearer("petstore-rep")).run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(l, "discountPct,pendingApproval,discountApproved", "20.0,true,false");
		assertEquals(1.0, num(map(c.get("/deals/101").run()), "pendingApprovals"));
	}

	@Test void e02_repApproveIs403() throws Exception {
		var c = client();
		var l = c.post("/deals/101/lines", line(4, 1, 0, 20)).header(AUTH, bearer("petstore-rep")).run().getContent().as(DealLine.class);
		c.put("/deals/101/lines/" + l.getId() + "/approve").header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		var approved = c.put("/deals/101/lines/" + l.getId() + "/approve").header(AUTH, bearer("petstore-manager-02")).run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(approved, "pendingApproval,approvedBy", "false,mgr02");
		c.put("/deals/101/lines/" + l.getId() + "/approve").header(AUTH, bearer("petstore-manager-02")).run().assertStatus(409);
	}

	@Test void e03_noTokenApproves() throws Exception {
		var c = client();
		var l = c.post("/deals/101/lines", line(4, 1, 0, 20)).header(AUTH, bearer("petstore-rep")).run().getContent().as(DealLine.class);
		var approved = c.put("/deals/101/lines/" + l.getId() + "/approve").run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(approved, "approvedBy,discountApproved", "anonymous,true");
	}

	@Test void e04_wonWithPendingLineIs409() throws Exception {
		var c = client();
		var l = c.post("/deals/101/lines", line(4, 1, 0, 20)).header(AUTH, bearer("petstore-rep")).run().getContent().as(DealLine.class);
		var msg = c.put("/deals/101/stage?stage=WON").run().assertStatus(409).getContent().asString();
		assertTrue(msg.contains("Lines awaiting discount approval: " + l.getId()), msg);
	}

	@Test void e05_discountApprovedIgnoredOnInput() throws Exception {
		var c = client();
		var sent = line(4, 1, 0, 20).setDiscountApproved(true).setApprovedBy("mgr01");
		var l = c.post("/deals/101/lines", sent).header(AUTH, bearer("petstore-rep")).run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(l, "pendingApproval,discountApproved,approvedBy", "true,false,<null>");
		var changed = c.put("/deals/101/lines/" + l.getId(), line(4, 2, 0, 20).setDiscountApproved(true)).header(AUTH, bearer("petstore-rep")).run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(changed, "pendingApproval,discountApproved", "true,false");
	}

	@SuppressWarnings("unchecked")
	@Test void e06_derivedFieldsIgnoredOnInput() throws Exception {
		var c = client();
		var body = newDeal("rep01", line(1, 1, 10.0, 0).setLineTotal(9999.0));
		body.setAmount(5000.0).setPendingApprovals(7).setProbability(90).setLineCount(8);
		var d = map(c.post("/deals", body).run().assertStatus(200));
		assertEquals(10.0, num(d, "amount"));
		assertEquals(0.0, num(d, "pendingApprovals"));
		assertEquals(10.0, num(d, "probability"));
		assertEquals(1.0, num(d, "lineCount"));
		assertEquals(10.0, num((Map<String,Object>)((List<?>)d.get("lines")).get(0), "lineTotal"));
	}

	@Test void e07_managerLineAboveLimitIsApprovedAtOnce() throws Exception {
		var c = client();
		var l = c.post("/deals/101/lines", line(4, 1, 0, 20)).header(AUTH, bearer("petstore-manager")).run().assertStatus(200).getContent().as(DealLine.class);
		assertBean(l, "pendingApproval,approvedBy", "false,mgr01");
	}
}
