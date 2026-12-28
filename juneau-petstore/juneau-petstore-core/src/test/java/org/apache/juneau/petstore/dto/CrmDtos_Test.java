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
package org.apache.juneau.petstore.dto;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json5.*;
import org.junit.jupiter.api.*;

class CrmDtos_Test extends TestBase {

	private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");

	private static <T> T roundTrip(T bean, Class<T> type) throws Exception {
		return Json5Parser.DEFAULT.read(Json5Serializer.DEFAULT.toString(bean), type);
	}

	@Test void a01_dealStageProbabilities() {
		assertEquals(List.of(10, 25, 50, 75, 100, 0), Arrays.stream(DealStage.values()).map(DealStage::probability).toList());
	}

	@Test void a02_isOpen() {
		assertTrue(DealStage.LEAD.isOpen());
		assertTrue(DealStage.QUALIFIED.isOpen());
		assertTrue(DealStage.PROPOSAL.isOpen());
		assertTrue(DealStage.NEGOTIATION.isOpen());
		assertFalse(DealStage.WON.isOpen());
		assertFalse(DealStage.LOST.isOpen());
		assertTrue(DealStage.WON.isClosed());
		assertTrue(DealStage.LOST.isClosed());
		assertFalse(DealStage.LEAD.isClosed());
	}

	@SuppressWarnings({
		"java:S5961" // One round trip checks every DTO field; splitting it would repeat the same fixture.
	})
	@Test void a03_jsonRoundTrip() throws Exception {
		var account = new Account().setId(7).setName("Happy Paws").setIndustry(AccountIndustry.SHELTER).setTier(AccountTier.GOLD)
			.setCity("Austin").setRegion("TX").setOwner("rep01").setStatus(AccountStatus.ACTIVE).setAnnualRevenue(125000.5)
			.setCreatedAt(T0).setLastActivityAt(T0.plusSeconds(60));
		var account2 = roundTrip(account, Account.class);
		assertEquals(Json5Serializer.DEFAULT.toString(account), Json5Serializer.DEFAULT.toString(account2));
		assertEquals(AccountIndustry.SHELTER, account2.getIndustry());
		assertEquals(T0.plusSeconds(60), account2.getLastActivityAt());

		var contact = new Contact().setId(5).setAccountId(7).setFirstName("Ann").setLastName("Lee").setTitle("Buyer")
			.setEmail("ann.lee@example.org").setPhone("555-0142").setPrimary(true).setOwner("rep02").setStatus(ContactStatus.ACTIVE)
			.setLastContactedAt(T0);
		var contact2 = roundTrip(contact, Contact.class);
		assertEquals(Json5Serializer.DEFAULT.toString(contact), Json5Serializer.DEFAULT.toString(contact2));
		assertTrue(contact2.isPrimary());

		var activity = new Activity().setId(9).setKind(ActivityKind.TASK).setSubject("Call back").setBody("**soon**").setAt(T0)
			.setActor("rep01").setAccountId(7L).setContactId(5L).setDealId(101L).setDueAt(T0.plusSeconds(3600)).setDone(true);
		var activity2 = roundTrip(activity, Activity.class);
		assertEquals(Json5Serializer.DEFAULT.toString(activity), Json5Serializer.DEFAULT.toString(activity2));
		assertEquals(Long.valueOf(5), activity2.getContactId());
		assertEquals(T0.plusSeconds(3600), activity2.getDueAt());

		var line = new DealLine().setId(1001).setDealId(101).setPetId(3).setQuantity(2).setUnitPrice(49.99).setDiscountPct(20)
			.setDiscountApproved(true).setApprovedBy("mgr01").setLineTotal(79.98).setPetName("Hoppy").setSpecies(Species.RABBIT);
		var lineJson = Json5Serializer.DEFAULT.toString(line);
		assertTrue(lineJson.contains("lineTotal"), lineJson);
		assertTrue(lineJson.contains("pendingApproval"), lineJson);
		var line2 = roundTrip(line, DealLine.class);
		assertEquals(1001, line2.getId());
		assertEquals(101, line2.getDealId());
		assertEquals(3, line2.getPetId());
		assertEquals(2, line2.getQuantity());
		assertEquals(49.99, line2.getUnitPrice());
		assertEquals(20.0, line2.getDiscountPct());
		assertTrue(line2.isDiscountApproved());
		assertEquals("mgr01", line2.getApprovedBy());
		assertEquals("Hoppy", line2.getPetName());
		assertEquals(Species.RABBIT, line2.getSpecies());
		assertEquals(0.0, line2.getLineTotal());
		assertFalse(line2.isPendingApproval());

		var deal = new Deal().setId(101).setAccountId(7).setContactId(5).setName("Spring order").setStage(DealStage.NEGOTIATION)
			.setAmount(79.98).setLineCount(1).setProbability(75).setPendingApprovals(1).setExpectedClose(LocalDate.parse("2026-11-15"))
			.setOwner("rep01").setPriority(true).setLostReason("none").setCreatedAt(T0).setStageChangedAt(T0.plusSeconds(5));
		var dealJson = Json5Serializer.DEFAULT.toString(deal);
		for (var name : List.of("amount", "lineCount", "probability", "pendingApprovals"))
			assertTrue(dealJson.contains(name), dealJson);
		var deal2 = roundTrip(deal, Deal.class);
		assertEquals(101, deal2.getId());
		assertEquals(7, deal2.getAccountId());
		assertEquals(5, deal2.getContactId());
		assertEquals("Spring order", deal2.getName());
		assertEquals(DealStage.NEGOTIATION, deal2.getStage());
		assertEquals(LocalDate.parse("2026-11-15"), deal2.getExpectedClose());
		assertEquals("rep01", deal2.getOwner());
		assertTrue(deal2.isPriority());
		assertEquals("none", deal2.getLostReason());
		assertEquals(T0, deal2.getCreatedAt());
		assertEquals(T0.plusSeconds(5), deal2.getStageChangedAt());
		assertEquals(0.0, deal2.getAmount());
		assertEquals(0, deal2.getLineCount());
		assertEquals(0, deal2.getProbability());
		assertEquals(0, deal2.getPendingApprovals());
	}

	@Test void a04_petStockDefaultsToOne() {
		assertEquals(1, new Pet().getStock());
		assertEquals(4, new Pet().setStock(4).getStock());
	}

	@Test void a05_pendingApprovalDerived() {
		assertFalse(new DealLine().setDiscountPct(15.0).isPendingApproval());
		assertTrue(new DealLine().setDiscountPct(15.01).isPendingApproval());
		assertFalse(new DealLine().setDiscountPct(15.01).setDiscountApproved(true).isPendingApproval());
		assertFalse(new DealLine().isPendingApproval());
	}

	@Test void a06_activityKinds() {
		assertEquals(List.of("CALL", "EMAIL", "MEETING", "NOTE", "TASK", "CHANGE"), Arrays.stream(ActivityKind.values()).map(Enum::name).toList());
	}
}
