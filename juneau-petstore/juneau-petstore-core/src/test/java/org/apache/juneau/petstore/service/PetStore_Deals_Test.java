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
package org.apache.juneau.petstore.service;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

class PetStore_Deals_Test extends TestBase {

	private static PetStore store() {
		return new PetStore(PetstoreSeed.DEFAULT_CLOCK);
	}

	private static Pet pet(PetStore s, String name, float price, int stock) {
		return s.createPet(new Pet().setName(name).setSpecies(Species.DOG).setPrice(price).setStatus(PetStatus.AVAILABLE).setStock(stock));
	}

	private static Deal deal(PetStore s) {
		return s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("Test deal").setOwner("rep01"), List.of(), "rep01", false);
	}

	private static String conflict(Runnable r) {
		return assertThrows(PetstoreConflictException.class, r::run).getMessage();
	}

	private static DealLine add(PetStore s, Deal d, Pet p, int quantity) {
		return s.addLine(d.getId(), p.getId(), quantity, null, null, "rep01", false);
	}

	//------------------------------------------------------------------------------------------------------------------
	// a - lines and amount
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_amountIsSumOfLines() {
		var s = store();
		var d = deal(s);
		var a = pet(s, "A", 10f, 5);
		var b = pet(s, "B", 5.5f, 5);
		var la = add(s, d, a, 2);
		assertBean(s.getDeal(d.getId()), "amount,lineCount", "20.0,1");
		var lb = add(s, d, b, 1);
		assertBean(s.getDeal(d.getId()), "amount,lineCount", "25.5,2");
		s.updateLine(d.getId(), la.getId(), 3, null, null, "rep01", false);
		assertBean(s.getDeal(d.getId()), "amount,lineCount", "35.5,2");
		s.removeLine(d.getId(), lb.getId(), "rep01");
		assertBean(s.getDeal(d.getId()), "amount,lineCount", "30.0,1");
		assertEquals(30.0, s.getLine(d.getId(), la.getId()).getLineTotal());
	}

	@Test void a02_quantityBelowOneRefused() {
		var s = store();
		var d = deal(s);
		var a = pet(s, "A", 10f, 5);
		assertEquals("Quantity must be at least 1", conflict(() -> add(s, d, a, 0)));
		var l = add(s, d, a, 1);
		assertEquals("Quantity must be at least 1", conflict(() -> s.updateLine(d.getId(), l.getId(), 0, null, null, "rep01", false)));
		assertEquals(1, s.getLine(d.getId(), l.getId()).getQuantity());
	}

	@Test void a03_unitPriceDefaultsToPetPrice() {
		var s = store();
		var d = deal(s);
		var a = pet(s, "A", 10f, 5);
		assertEquals(10.0, add(s, d, a, 1).getUnitPrice());
		var custom = s.addLine(d.getId(), a.getId(), 1, 8.5, null, "rep01", false);
		assertEquals(8.5, custom.getUnitPrice());
	}

	@Test void a04_lineCarriesPetNameAndSpecies() {
		var s = store();
		var d = deal(s);
		var l = add(s, d, pet(s, "Rex", 10f, 1), 1);
		assertBean(l, "petName,species,dealId", "Rex,DOG," + d.getId());
	}

	@Test void a05_defaultUnitPriceIsRoundedPetPrice() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 12.99f, 5);
		var l = add(s, d, p, 1);
		assertEquals(12.99, l.getUnitPrice());
		assertEquals(12.99, l.getLineTotal());
		assertEquals(12.99, s.getDeal(d.getId()).getAmount());
	}

	@Test void a06_unknownPetIs404() {
		var s = store();
		var d = deal(s);
		var dealId = d.getId();
		assertThrows(PetstoreNotFoundException.class, () -> s.addLine(dealId, 99_999, 1, null, null, "rep01", false));
	}

	@Test void a07_linesByDealAndByPetIndexes() {
		var s = store();
		var d1 = deal(s);
		var d2 = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l1 = add(s, d1, p, 1);
		var l2 = add(s, d2, p, 1);
		assertBeans(s.linesByDeal(d1.getId()), "id", String.valueOf(l1.getId()));
		assertBeans(s.linesByPet(p.getId()), "id", String.valueOf(l1.getId()), String.valueOf(l2.getId()));
		s.removeLine(d1.getId(), l1.getId(), "rep01");
		assertBeans(s.linesByPet(p.getId()), "id", String.valueOf(l2.getId()));
		assertEmpty(s.linesByDeal(d1.getId()));
	}

	@Test void a08_createDealWithInitialLinesFollowsDiscountRules() {
		var s = store();
		var p = pet(s, "A", 10f, 5);
		var rep = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("Rep").setOwner("rep01"),
			List.of(new DealLine().setPetId(p.getId()).setQuantity(2).setDiscountPct(20)), "rep01", false);
		assertBean(rep, "lineCount,amount,pendingApprovals,stage,probability", "1,16.0,1,LEAD,10");
		var mgr = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("Mgr").setOwner("mgr01"),
			List.of(new DealLine().setPetId(p.getId()).setQuantity(2).setDiscountPct(20)), "mgr01", true);
		assertBean(mgr, "lineCount,amount,pendingApprovals", "1,16.0,0");
	}

	@Test void a09_createDealWithBadLineCreatesNothing() {
		var s = store();
		var before = s.getDeals().size();
		var p = pet(s, "A", 10f, 5);
		assertEquals("Quantity must be at least 1", conflict(() -> s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("X"),
			List.of(new DealLine().setPetId(p.getId()).setQuantity(1), new DealLine().setPetId(p.getId()).setQuantity(0)), "rep01", false)));
		assertEquals(before, s.getDeals().size());
		var badDeal1 = new Deal().setAccountId(999).setName("X");
		assertThrows(PetstoreNotFoundException.class, () -> s.createDeal(badDeal1, List.of(), "rep01", false));
	}

	@Test void a10_updateDealChangesOnlyFourFields() {
		var s = store();
		var d = deal(s);
		var upd = s.updateDeal(d.getId(), new Deal().setName("Renamed").setContactId(2).setPriority(true).setStage(DealStage.WON)
			.setOwner("rep09").setAccountId(3).setAmount(1.0), "rep01");
		assertBean(upd, "name,contactId,priority,stage,owner,accountId,amount", "Renamed,2,true,LEAD,rep01,1,0.0");
		assertBeans(s.dealsByContact(2), "id", String.valueOf(d.getId()));
		assertEmpty(s.dealsByContact(1).stream().filter(x -> x.getId() == d.getId()).toList());
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - closed deals and stage rules
	//------------------------------------------------------------------------------------------------------------------

	private static Deal wonDeal(PetStore s) {
		var d = deal(s);
		add(s, d, pet(s, "Won", 10f, 1), 1);
		return s.setStage(d.getId(), DealStage.WON, null, "rep01");
	}

	@Test void b01_linesOnWonDealRefused() {
		var s = store();
		var d = wonDeal(s);
		var line = s.linesByDeal(d.getId()).get(0);
		var p = pet(s, "Other", 5f, 1);
		var msg = "Deal " + d.getId() + " is WON; lines cannot change";
		assertEquals(msg, conflict(() -> add(s, d, p, 1)));
		assertEquals(msg, conflict(() -> s.updateLine(d.getId(), line.getId(), 1, null, null, "rep01", false)));
		assertEquals(msg, conflict(() -> s.removeLine(d.getId(), line.getId(), "rep01")));
	}

	@Test void b02_linesOnLostDealRefused() {
		var s = store();
		var d = deal(s);
		s.setStage(d.getId(), DealStage.LOST, "no budget", "rep01");
		var p = pet(s, "Other", 5f, 1);
		assertEquals("Deal " + d.getId() + " is LOST; lines cannot change", conflict(() -> add(s, d, p, 1)));
	}

	@Test void b03_leaveLeadNeedsLine() {
		var s = store();
		var d = deal(s);
		assertEquals("A deal needs at least one line to leave LEAD", conflict(() -> s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep01")));
		assertEquals(DealStage.LEAD, s.getDeal(d.getId()).getStage());
	}

	@Test void b04_lostNeedsReason() {
		var s = store();
		var d = deal(s);
		assertEquals("LOST requires a lost reason", conflict(() -> s.setStage(d.getId(), DealStage.LOST, null, "rep01")));
		assertEquals("LOST requires a lost reason", conflict(() -> s.setStage(d.getId(), DealStage.LOST, " ", "rep01")));
		var lost = s.setStage(d.getId(), DealStage.LOST, "no budget", "rep01");
		assertBean(lost, "stage,lostReason,probability", "LOST,no budget,0");
	}

	@Test void b05_removeLastLinePastLeadRefused() {
		var s = store();
		var d = deal(s);
		var l = add(s, d, pet(s, "A", 10f, 1), 1);
		s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep01");
		assertEquals("A deal needs at least one line to leave LEAD", conflict(() -> s.removeLine(d.getId(), l.getId(), "rep01")));
		assertBean(s.getDeal(d.getId()), "lineCount,amount", "1,10.0");
		// A second line frees the first for removal; at LEAD the last line may go.
		var l2 = add(s, d, pet(s, "B", 5f, 1), 1);
		s.removeLine(d.getId(), l.getId(), "rep01");
		assertBean(s.getDeal(d.getId()), "lineCount", "1");
		assertEquals("A deal needs at least one line to leave LEAD", conflict(() -> s.removeLine(d.getId(), l2.getId(), "rep01")));
		var lead = deal(s);
		var onlyLine = add(s, lead, pet(s, "C", 5f, 1), 1);
		s.removeLine(lead.getId(), onlyLine.getId(), "rep01");
		assertBean(s.getDeal(lead.getId()), "lineCount,amount", "0,0.0");
	}

	@Test void b06_sameStageIsANoOp() {
		var s = store();
		var d = deal(s);
		var before = s.getAudit().size();
		var same = s.setStage(d.getId(), DealStage.LEAD, null, "rep01");
		assertEquals(DealStage.LEAD, same.getStage());
		assertEquals(before, s.getAudit().size());
		assertEmpty(s.activitiesByDeal(d.getId()));
	}

	@Test void b07_unknownDealIs404() {
		var s = store();
		assertThrows(PetstoreNotFoundException.class, () -> s.setStage(99_999, DealStage.LOST, "x", "rep01"));
		assertThrows(PetstoreNotFoundException.class, () -> s.reassignDeal(99_999, "rep02", "rep01"));
		assertThrows(PetstoreNotFoundException.class, () -> s.deleteDeal(99_999, "rep01"));
		assertThrows(PetstoreNotFoundException.class, () -> s.addLine(99_999, 1, 1, null, null, "rep01", false));
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - WON and stock
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_wonDrawsStockAndMarksSold() {
		var s = store();
		var d = deal(s);
		var a = pet(s, "A", 10f, 2);
		var b = pet(s, "B", 10f, 3);
		add(s, d, a, 2);
		add(s, d, b, 1);
		var won = s.setStage(d.getId(), DealStage.WON, null, "rep01");
		assertBean(won, "stage,probability", "WON,100");
		assertBean(s.getPet(a.getId()), "stock,status", "0,SOLD");
		assertBean(s.getPet(b.getId()), "stock,status", "2,AVAILABLE");
		assertEquals(s.clock().instant(), won.getStageChangedAt());
	}

	@Test void c02_wonShortStockChangesNothingAndNamesPets() {
		var s = store();
		var d = deal(s);
		var rex = pet(s, "Rex", 10f, 1);
		var tom = pet(s, "Tom", 10f, 0);
		var ok = pet(s, "Ok", 10f, 5);
		add(s, d, tom, 2);
		add(s, d, rex, 3);
		add(s, d, ok, 1);
		s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep01");
		var auditBefore = s.getAudit().size();
		assertEquals("Not enough stock: Rex (need 3, have 1), Tom (need 2, have 0)", conflict(() -> s.setStage(d.getId(), DealStage.WON, null, "rep01")));
		assertEquals(DealStage.QUALIFIED, s.getDeal(d.getId()).getStage());
		assertEquals(1, s.getPet(rex.getId()).getStock());
		assertEquals(0, s.getPet(tom.getId()).getStock());
		assertEquals(5, s.getPet(ok.getId()).getStock());
		assertEquals(auditBefore, s.getAudit().size());
	}

	@Test void c03_twoLinesSamePetCheckedTogether() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "Rex", 10f, 3);
		add(s, d, p, 2);
		add(s, d, p, 2);
		assertEquals("Not enough stock: Rex (need 4, have 3)", conflict(() -> s.setStage(d.getId(), DealStage.WON, null, "rep01")));
		assertEquals(3, s.getPet(p.getId()).getStock());
	}

	@Test void c04_outOfWonRefused() {
		var s = store();
		var d = wonDeal(s);
		assertEquals("A WON deal cannot change stage", conflict(() -> s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep01")));
		assertEquals("A WON deal cannot change stage", conflict(() -> s.setStage(d.getId(), DealStage.LOST, "x", "rep01")));
		assertEquals(DealStage.WON, s.getDeal(d.getId()).getStage());
	}

	@Test void c05_lostMayReopen() {
		var s = store();
		var d = deal(s);
		add(s, d, pet(s, "A", 10f, 1), 1);
		s.setStage(d.getId(), DealStage.LOST, "no budget", "rep01");
		var reopened = s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep01");
		assertBean(reopened, "stage,probability", "QUALIFIED,25");
		assertNull(reopened.getLostReason());
	}

	@Test void c06_concurrentWonNeverGoesNegative() throws Exception {
		var s = store();
		var p = pet(s, "Rex", 10f, 1);
		var d1 = deal(s);
		var d2 = deal(s);
		add(s, d1, p, 1);
		add(s, d2, p, 1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var start = new CountDownLatch(1);
			var results = new ArrayList<Future<Boolean>>();
			for (var d : List.of(d1, d2))
				results.add(pool.submit(() -> {
					start.await();
					try {
						s.setStage(d.getId(), DealStage.WON, null, "rep01");
						return true;
					} catch (PetstoreConflictException e) {
						return false;
					}
				}));
			start.countDown();
			var wins = 0;
			for (var f : results)
				if (f.get(10, TimeUnit.SECONDS))
					wins++;
			assertEquals(1, wins);
			assertBean(s.getPet(p.getId()), "stock,status", "0,SOLD");
		} finally {
			pool.shutdownNow();
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// d - change activity and audit
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_stageChangeWritesChangeActivityAndAudit() {
		var s = store();
		var d = deal(s);
		add(s, d, pet(s, "A", 10f, 1), 1);
		s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep02");
		s.setStage(d.getId(), DealStage.NEGOTIATION, null, "rep03");
		var acts = s.activitiesByDeal(d.getId());
		assertBeans(acts, "kind,subject,actor,accountId,contactId,dealId",
			"CHANGE,Stage Lead -> Qualified by rep02,rep02,1,1," + d.getId(),
			"CHANGE,Stage Qualified -> Negotiation by rep03,rep03,1,1," + d.getId());
		var last = s.getAudit().get(s.getAudit().size() - 1);
		assertBean(last, "actor,entity,entityId,action,detail", "rep03,Deal," + d.getId() + ",UPDATE,Stage Qualified -> Negotiation");
	}

	@Test void d02_reassignWritesChangeActivity() {
		var s = store();
		var d = deal(s);
		var r = s.reassignDeal(d.getId(), "rep03", "mgr01");
		assertEquals("rep03", r.getOwner());
		assertBeans(s.activitiesByDeal(d.getId()), "kind,subject,actor", "CHANGE,Owner rep01 -> rep03 by mgr01,mgr01");
		var last = s.getAudit().get(s.getAudit().size() - 1);
		assertBean(last, "actor,entity,action", "mgr01,Deal,UPDATE");
	}

	@Test void d03_stageChangeStampsAccountLastActivity() {
		var s = store();
		var d = deal(s);
		add(s, d, pet(s, "A", 10f, 1), 1);
		s.setStage(d.getId(), DealStage.QUALIFIED, null, "rep02");
		assertEquals(s.clock().instant(), s.getAccount(1).getLastActivityAt());
	}

	//------------------------------------------------------------------------------------------------------------------
	// e - line ownership
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_otherDealsLineIs404() {
		var s = store();
		// Classic seed: line 1003 belongs to deal 102, not deal 101.
		assertThrows(PetstoreNotFoundException.class, () -> s.getLine(101, 1003));
		assertThrows(PetstoreNotFoundException.class, () -> s.updateLine(101, 1003, 2, null, null, "rep01", false));
		assertThrows(PetstoreNotFoundException.class, () -> s.removeLine(101, 1003, "rep01"));
		assertThrows(PetstoreNotFoundException.class, () -> s.approveDiscount(101, 1003, "mgr01"));
		assertThrows(PetstoreNotFoundException.class, () -> s.getLine(101, 999_999));
		assertBean(s.getLine(102, 1003), "id,dealId", "1003,102");
		assertSize(2, s.linesByDeal(102));
	}

	//------------------------------------------------------------------------------------------------------------------
	// f - discounts and approval
	//------------------------------------------------------------------------------------------------------------------

	private static DealLine addDiscounted(PetStore s, Deal d, Pet p, int quantity, double discount, String actor, boolean manager) {
		return s.addLine(d.getId(), p.getId(), quantity, null, discount, actor, manager);
	}

	@Test void f01_amountUsesDiscountedTotals() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 9.99f, 10);
		var l1 = s.addLine(d.getId(), p.getId(), 3, null, 12.5, "rep01", false);
		var l2 = s.addLine(d.getId(), p.getId(), 1, null, null, "rep01", false);
		assertEquals(26.22, l1.getLineTotal());
		assertEquals(9.99, l2.getLineTotal());
		assertEquals(36.21, s.getDeal(d.getId()).getAmount());
	}

	@Test void f02_repDiscountAboveLimitIsPending() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 20, "rep01", false);
		assertBean(l, "pendingApproval,discountApproved,approvedBy", "true,false,<null>");
		var atLimit = addDiscounted(s, d, p, 1, 15, "rep01", false);
		assertFalse(atLimit.isPendingApproval());
	}

	@Test void f03_managerDiscountAboveLimitIsApproved() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 20, "mgr01", true);
		assertBean(l, "pendingApproval,discountApproved,approvedBy", "false,true,mgr01");
		var small = addDiscounted(s, d, p, 1, 5, "mgr01", true);
		assertBean(small, "discountApproved,approvedBy", "false,<null>");
	}

	@Test void f04_wonRefusedWhilePendingAndNamesLines() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l1 = addDiscounted(s, d, p, 1, 20, "rep01", false);
		var l2 = addDiscounted(s, d, p, 1, 30, "rep01", false);
		assertEquals("Lines awaiting discount approval: " + l1.getId() + ", " + l2.getId(), conflict(() -> s.setStage(d.getId(), DealStage.WON, null, "rep01")));
		assertEquals(DealStage.LEAD, s.getDeal(d.getId()).getStage());
		assertEquals(5, s.getPet(p.getId()).getStock());
	}

	@Test void f05_approveClearsPendingAndWritesChange() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "Rex", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 20, "rep01", false);
		var approved = s.approveDiscount(d.getId(), l.getId(), "mgr01");
		assertBean(approved, "pendingApproval,discountApproved,approvedBy", "false,true,mgr01");
		assertBeans(s.activitiesByDeal(d.getId()), "kind,subject,actor", "CHANGE,Discount 20% on Rex approved by mgr01,mgr01");
		var last = s.getAudit().get(s.getAudit().size() - 1);
		assertBean(last, "actor,entity,entityId,action", "mgr01,Deal," + d.getId() + ",UPDATE");
		assertDoesNotThrow(() -> s.setStage(d.getId(), DealStage.WON, null, "rep01"));
	}

	@Test void f06_approveNotPendingIs409() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var low = addDiscounted(s, d, p, 1, 10, "rep01", false);
		assertEquals("Line " + low.getId() + " has no discount awaiting approval", conflict(() -> s.approveDiscount(d.getId(), low.getId(), "mgr01")));
		var high = addDiscounted(s, d, p, 1, 20, "mgr01", true);
		assertEquals("Line " + high.getId() + " has no discount awaiting approval", conflict(() -> s.approveDiscount(d.getId(), high.getId(), "mgr01")));
		var pending = addDiscounted(s, d, p, 1, 25, "rep01", false);
		s.setStage(d.getId(), DealStage.LOST, "no budget", "rep01");
		assertEquals("Deal " + d.getId() + " is LOST; lines cannot change", conflict(() -> s.approveDiscount(d.getId(), pending.getId(), "mgr01")));
	}

	@Test void f07_repPriceChangeClearsApproval() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 20, "mgr01", true);
		var changed = s.updateLine(d.getId(), l.getId(), null, 9.0, null, "rep01", false);
		assertBean(changed, "pendingApproval,discountApproved,approvedBy,unitPrice", "true,false,<null>,9.0");
		var l2 = addDiscounted(s, d, p, 1, 20, "mgr01", true);
		var changed2 = s.updateLine(d.getId(), l2.getId(), null, null, 25.0, "rep01", false);
		assertBean(changed2, "pendingApproval,discountApproved", "true,false");
	}

	@Test void f08_quantityChangeKeepsApproval() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 20, "mgr01", true);
		var changed = s.updateLine(d.getId(), l.getId(), 4, null, null, "rep01", false);
		assertBean(changed, "quantity,pendingApproval,discountApproved,approvedBy,lineTotal", "4,false,true,mgr01,32.0");
	}

	@Test void f09_discountOutOfRangeRefused() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		for (var bad : new double[] { -1, 100.01 }) {
			assertEquals("Discount must be between 0 and 100", conflict(() -> addDiscounted(s, d, p, 1, bad, "rep01", false)));
		}
		var l = addDiscounted(s, d, p, 1, 10, "rep01", false);
		for (var bad : new double[] { -1, 100.01 })
			assertEquals("Discount must be between 0 and 100", conflict(() -> s.updateLine(d.getId(), l.getId(), null, null, bad, "rep01", false)));
		assertEquals(10.0, s.getLine(d.getId(), l.getId()).getDiscountPct());
		assertDoesNotThrow(() -> addDiscounted(s, d, p, 1, 100, "mgr01", true));
		assertDoesNotThrow(() -> addDiscounted(s, d, p, 1, 0, "rep01", false));
	}

	@Test void f10_dealPendingApprovalsCount() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l1 = addDiscounted(s, d, p, 1, 20, "rep01", false);
		addDiscounted(s, d, p, 1, 30, "rep01", false);
		addDiscounted(s, d, p, 1, 5, "rep01", false);
		assertEquals(2, s.getDeal(d.getId()).getPendingApprovals());
		s.approveDiscount(d.getId(), l1.getId(), "mgr01");
		assertEquals(1, s.getDeal(d.getId()).getPendingApprovals());
	}

	@Test void f11_unchangedValuesKeepApproval() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = s.addLine(d.getId(), p.getId(), 1, 12.5, 20.0, "mgr01", true);
		var same = s.updateLine(d.getId(), l.getId(), 3, 12.5, 20.0, "rep01", false);
		assertBean(same, "quantity,discountApproved,approvedBy,pendingApproval", "3,true,mgr01,false");
		var sameRounded = s.updateLine(d.getId(), l.getId(), 3, 12.5000001, 20.0, "rep01", false);
		assertBean(sameRounded, "unitPrice,discountApproved,approvedBy", "12.5,true,mgr01");
	}

	@Test void f12_managerEditReapproves() {
		var s = store();
		var d = deal(s);
		var p = pet(s, "A", 10f, 5);
		var l = addDiscounted(s, d, p, 1, 10, "rep01", false);
		var raised = s.updateLine(d.getId(), l.getId(), null, null, 20.0, "rep01", false);
		assertTrue(raised.isPendingApproval());
		var edited = s.updateLine(d.getId(), l.getId(), null, null, 18.0, "mgr02", true);
		assertBean(edited, "discountPct,pendingApproval,discountApproved,approvedBy", "18.0,false,true,mgr02");
		var lowered = s.updateLine(d.getId(), l.getId(), null, null, 10.0, "mgr02", true);
		assertBean(lowered, "pendingApproval,discountApproved,approvedBy", "false,false,<null>");
	}

	//------------------------------------------------------------------------------------------------------------------
	// g - bulk actions
	//------------------------------------------------------------------------------------------------------------------

	private static Deal dealWith(PetStore s, Pet p, int quantity) {
		var d = deal(s);
		add(s, d, p, quantity);
		return d;
	}

	@Test void g01_bulkStageAllOrNothing() {
		var s = store();
		var ok1 = pet(s, "Ok1", 10f, 1);
		var ok2 = pet(s, "Ok2", 10f, 1);
		var rex = pet(s, "Rex", 10f, 1);
		var d1 = dealWith(s, ok1, 1);
		var d2 = dealWith(s, rex, 3);
		var d3 = dealWith(s, ok2, 1);
		var ids = List.of(d1.getId(), d2.getId(), d3.getId());
		var msg = conflict(() -> s.setStages(ids, DealStage.WON, null, "mgr01"));
		assertTrue(msg.contains(String.valueOf(d2.getId())), msg);
		assertTrue(msg.contains("Not enough stock: Rex (need 3, have 1)"), msg);
		for (var id : ids)
			assertEquals(DealStage.LEAD, s.getDeal(id).getStage());
		assertEquals(1, s.getPet(ok1.getId()).getStock());
		assertEquals(1, s.getPet(ok2.getId()).getStock());
		assertEquals(1, s.getPet(rex.getId()).getStock());
		// Without the short deal, everything moves.
		var moved = s.setStages(List.of(d1.getId(), d3.getId()), DealStage.WON, null, "mgr01");
		assertBeans(moved, "id,stage", d1.getId() + ",WON", d3.getId() + ",WON");
		assertEquals(0, s.getPet(ok1.getId()).getStock());
	}

	@Test void g01b_bulkStageSharesStockAcrossDeals() {
		var s = store();
		var rex = pet(s, "Rex", 10f, 1);
		var d1 = dealWith(s, rex, 1);
		var d2 = dealWith(s, rex, 1);
		var msg = conflict(() -> s.setStages(List.of(d1.getId(), d2.getId()), DealStage.WON, null, "mgr01"));
		assertTrue(msg.contains(String.valueOf(d2.getId())), msg);
		assertTrue(msg.contains("Not enough stock: Rex (need 1, have 0)"), msg);
		assertEquals(DealStage.LEAD, s.getDeal(d1.getId()).getStage());
		assertEquals(1, s.getPet(rex.getId()).getStock());
	}

	@Test void g01c_bulkStageNamesEveryRefusedDeal() {
		var s = store();
		var p = pet(s, "A", 10f, 9);
		var won = wonDeal(s);
		var empty = deal(s);
		var fine = dealWith(s, p, 1);
		var msg = conflict(() -> s.setStages(List.of(won.getId(), empty.getId(), fine.getId()), DealStage.QUALIFIED, null, "mgr01"));
		assertTrue(msg.contains(String.valueOf(won.getId())) && msg.contains("A WON deal cannot change stage"), msg);
		assertTrue(msg.contains(String.valueOf(empty.getId())) && msg.contains("A deal needs at least one line to leave LEAD"), msg);
		assertEquals(DealStage.LEAD, s.getDeal(fine.getId()).getStage());
	}

	@Test void g01d_bulkLostAppliesOneReason() {
		var s = store();
		var d1 = deal(s);
		var d2 = deal(s);
		var moved = s.setStages(List.of(d1.getId(), d2.getId()), DealStage.LOST, "no budget", "mgr01");
		assertBeans(moved, "stage,lostReason", "LOST,no budget", "LOST,no budget");
		assertSize(1, s.activitiesByDeal(d1.getId()));
	}

	@Test void g02_bulkReassignUnknownIdChangesNothing() {
		var s = store();
		var d1 = deal(s);
		var d2 = deal(s);
		var ids = List.of(d1.getId(), 99_999L, d2.getId());
		assertThrows(PetstoreNotFoundException.class, () -> s.reassignDeals(ids, "rep05", "mgr01"));
		assertEquals("rep01", s.getDeal(d1.getId()).getOwner());
		assertEquals("rep01", s.getDeal(d2.getId()).getOwner());
		var moved = s.reassignDeals(List.of(d1.getId(), d2.getId()), "rep05", "mgr01");
		assertBeans(moved, "owner", "rep05", "rep05");
		assertSize(1, s.activitiesByDeal(d1.getId()));
	}

	@Test void g03_bulkStageUnknownIdChangesNothing() {
		var s = store();
		var d1 = deal(s);
		var ids = List.of(d1.getId(), 99_999L);
		assertThrows(PetstoreNotFoundException.class, () -> s.setStages(ids, DealStage.LOST, "x", "mgr01"));
		assertEquals(DealStage.LEAD, s.getDeal(d1.getId()).getStage());
	}
}
