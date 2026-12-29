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

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

class PetStore_Crm_Test extends TestBase {

	private static PetStore store() {
		return new PetStore(PetstoreSeed.DEFAULT_CLOCK);
	}

	private static String conflict(Runnable r) {
		return assertThrows(PetstoreConflictException.class, r::run).getMessage();
	}

	private static List<Long> contactIds(List<Contact> rows) {
		return rows.stream().map(Contact::getId).sorted().toList();
	}

	//------------------------------------------------------------------------------------------------------------------
	// a - classic seed
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_classicSeedCounts() {
		var s = store();
		assertSize(9, s.getPets());
		assertSize(3, s.getAccounts());
		assertSize(5, s.getContacts());
		assertSize(3, s.getDeals());
		assertSize(5, s.getDealLines());
		assertSize(5, s.getActivities());
		assertEmpty(s.getAudit());
	}

	@Test void a02_seedDerivedFieldsComputed() {
		var s = store();
		assertBean(s.getDeal(101), "amount,lineCount,pendingApprovals,probability,stage", "84.98,2,0,50,PROPOSAL");
		assertBean(s.getDeal(102), "amount,lineCount,probability", "99.98,2,75");
		assertBean(s.getDeal(103), "amount,lineCount,probability", "99.99,1,10");
		assertBean(s.getLine(101, 1002), "petName,species,lineTotal,discountPct", "Hoppy,RABBIT,44.99,10.0");
		assertBean(s.getPet(1), "stock,name", "1,Mr. Frisky");
	}

	@Test void a03_idsContinuePastSeed() {
		var s = store();
		assertEquals(4, s.createAccount(new Account().setName("A")).getId());
		assertEquals(6, s.createContact(new Contact().setAccountId(1).setLastName("L")).getId());
		assertEquals(104, s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("D"), null, "rep01", false).getId());
		assertEquals(1006, s.addLine(104, 1, 1, null, null, "rep01", false).getId());
		assertEquals(6, s.addActivity(new Activity().setAccountId(1).setSubject("S"), "rep01").getId());
	}

	@Test void a04_seedIndexes() {
		var s = store();
		assertBeans(s.contactsByAccount(1), "id", "1", "2");
		assertBeans(s.contactsByAccount(3), "id", "4", "5");
		assertBeans(s.dealsByAccount(3), "id", "103");
		assertBeans(s.dealsByContact(3), "id", "102");
		assertBeans(s.linesByDeal(102), "id", "1003", "1004");
		assertBeans(s.linesByPet(1), "id", "1001");
		assertBeans(s.activitiesByDeal(101), "id", "1", "2");
		assertBeans(s.activitiesByContact(4), "id", "4", "5");
		assertBeans(s.activitiesByAccount(2), "id", "3");
		assertEmpty(s.contactsByAccount(99));
	}

	@Test void a05_indexListsAreUnmodifiable() {
		var s = store();
		var contacts = s.contactsByAccount(1);
		assertThrows(UnsupportedOperationException.class, contacts::clear);
		var lines = s.linesByDeal(101);
		assertThrows(UnsupportedOperationException.class, lines::clear);
		assertSize(2, s.contactsByAccount(1));
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - accounts
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_accountCrud() {
		var s = store();
		var a = s.createAccount(new Account().setName("Lakeside Pets").setIndustry(AccountIndustry.PET_SHOP).setTier(AccountTier.SILVER)
			.setStatus(AccountStatus.PROSPECT).setOwner("rep02"), "rep02");
		assertBean(a, "id,name,industry,createdAt", "4,Lakeside Pets,PET_SHOP," + PetstoreSeed.DEFAULT_CLOCK.instant());
		assertSame(a, s.getAccount(4));
		var upd = s.updateAccount(4, new Account().setName("Lakeside Pet Supply").setTier(AccountTier.GOLD).setCity("Duluth").setAnnualRevenue(1000), "rep02");
		assertBean(upd, "name,tier,city,industry,owner,status,annualRevenue", "Lakeside Pet Supply,GOLD,Duluth,PET_SHOP,rep02,PROSPECT,1000.0");
		s.deleteAccount(4, "rep02");
		assertNull(s.getAccount(4));
		assertBeans(s.getAudit(), "actor,entity,entityId,action", "rep02,Account,4,CREATE", "rep02,Account,4,UPDATE", "rep02,Account,4,DELETE");
	}

	@Test void b02_accountNeedsNameAndExists() {
		var s = store();
		assertEquals("Account name is required", conflict(() -> s.createAccount(new Account().setName(" "))));
		var badAccount1 = new Account().setName("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.updateAccount(99, badAccount1));
		assertThrows(PetstoreNotFoundException.class, () -> s.deleteAccount(99));
		assertNull(s.getAccount(99));
	}

	@Test void b03_deleteAccountWithContactsAndDealsRefused() {
		var s = store();
		assertEquals("Account 3 has 2 contacts and 1 deal; remove them first", conflict(() -> s.deleteAccount(3)));
		assertNotNull(s.getAccount(3));
	}

	@Test void b04_deleteAccountWithContactsOnlyRefused() {
		var s = store();
		s.deleteDeal(103, "mgr01");
		assertEquals("Account 3 has 2 contacts; remove them first", conflict(() -> s.deleteAccount(3)));
	}

	@Test void b05_deleteAccountWithContactAndDealRefused() {
		var s = store();
		var a = s.createAccount(new Account().setName("Solo"));
		var c = s.createContact(new Contact().setAccountId(a.getId()).setLastName("L"));
		var d = s.createDeal(new Deal().setAccountId(a.getId()).setContactId(c.getId()).setName("D"), null, "rep01", false);
		assertEquals("Contact " + c.getId() + " has 1 deal; reassign or remove it first", conflict(() -> s.deleteContact(c.getId())));
		assertEquals("Account " + a.getId() + " has 1 contact and 1 deal; remove them first", conflict(() -> s.deleteAccount(a.getId())));
		s.deleteDeal(d.getId(), "rep01");
		s.deleteContact(c.getId());
		s.deleteAccount(a.getId());
		assertNull(s.getAccount(a.getId()));
	}

	@Test void b06_deleteAccountRemovesItsActivities() {
		var s = store();
		var a = s.createAccount(new Account().setName("Solo"));
		s.addActivity(new Activity().setAccountId(a.getId()).setKind(ActivityKind.NOTE).setSubject("Hello"), "rep01");
		var total = s.getActivities().size();
		s.deleteAccount(a.getId());
		assertEquals(total - 1, s.getActivities().size());
		assertEmpty(s.activitiesByAccount(a.getId()));
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - contacts
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_contactCrudAndIndex() {
		var s = store();
		var c = s.createContact(new Contact().setAccountId(2).setFirstName("Sam").setLastName("Lee").setEmail("sam@example.org"), "rep02");
		assertBean(c, "id,accountId,status,lastContactedAt", "6,2,ACTIVE,<null>");
		assertBeans(s.contactsByAccount(2), "id", "3", "6");
		assertBeans(s.getAudit(), "entity,action,detail", "Contact,CREATE,Sam Lee");
		s.deleteContact(6, "rep02");
		assertNull(s.getContact(6));
		assertBeans(s.contactsByAccount(2), "id", "3");
	}

	@Test void c02_createContactNeedsAccount() {
		var s = store();
		var badContact2 = new Contact().setAccountId(99).setLastName("L");
		assertThrows(PetstoreNotFoundException.class, () -> s.createContact(badContact2));
		assertSize(5, s.getContacts());
	}

	@Test void c03_updateContactMovesAccountAndFixesIndexes() {
		var s = store();
		var moved = s.updateContact(2, new Contact().setAccountId(2).setLastName("Ortiz"), "rep01");
		assertEquals(2, moved.getAccountId());
		assertEquals(List.of(1L), contactIds(s.contactsByAccount(1)));
		assertEquals(List.of(2L, 3L), contactIds(s.contactsByAccount(2)));
		var badContact3 = new Contact().setAccountId(99);
		assertThrows(PetstoreNotFoundException.class, () -> s.updateContact(2, badContact3, "rep01"));
		assertEquals(2, s.getContact(2).getAccountId());
	}

	@Test void c04_updateContactWritesChange() {
		var s = store();
		var c = s.updateContact(1, new Contact().setEmail("dana@example.org").setPhone("555-0199").setPrimary(true), "rep01");
		assertBean(c, "email,phone,lastName,primary", "dana@example.org,555-0199,Whitfield,true");
		var changes = s.activitiesByContact(1).stream().filter(a -> a.getKind() == ActivityKind.CHANGE).toList();
		assertBeans(changes, "subject,actor,accountId,dealId", "Contact updated (email, phone) by rep01,rep01,1,<null>");
		assertBeans(s.getAudit(), "entity,entityId,action", "Contact,1,UPDATE");
	}

	@Test void c05_updateContactWithNoChangeWritesNothing() {
		var s = store();
		var before = s.getActivities().size();
		s.updateContact(1, new Contact().setEmail("dana.whitfield@example.org").setPrimary(true), "rep01");
		assertEquals(before, s.getActivities().size());
		assertEmpty(s.getAudit());
	}

	@Test void c06_deleteContactWithDealsRefused() {
		var s = store();
		assertEquals("Contact 3 has 1 deal; reassign or remove it first", conflict(() -> s.deleteContact(3)));
		assertNotNull(s.getContact(3));
		s.createDeal(new Deal().setAccountId(2).setContactId(3).setName("Second"), null, "rep02", false);
		assertEquals("Contact 3 has 2 deals; reassign or remove them first", conflict(() -> s.deleteContact(3)));
	}

	@Test void c07_deleteContactRemovesItsActivities() {
		var s = store();
		// Contact 5 has no deals; give it two activities.
		s.addActivity(new Activity().setAccountId(3L).setContactId(5L).setKind(ActivityKind.CALL).setSubject("Call"), "mgr01");
		s.addActivity(new Activity().setAccountId(3L).setContactId(5L).setKind(ActivityKind.NOTE).setSubject("Note"), "mgr01");
		assertSize(2, s.activitiesByContact(5));
		var total = s.getActivities().size();
		s.deleteContact(5, "mgr01");
		assertEquals(total - 2, s.getActivities().size());
		assertEmpty(s.activitiesByContact(5));
		assertBeans(s.contactsByAccount(3), "id", "4");
		// Activities of a different contact on the same account stay.
		assertSize(2, s.activitiesByContact(4));
	}

	//------------------------------------------------------------------------------------------------------------------
	// d - deals and activities
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_dealIndexesFollowCreateUpdateDelete() {
		var s = store();
		var d = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("New"), null, "rep01", false);
		assertBeans(s.dealsByAccount(1), "id", "101", String.valueOf(d.getId()));
		assertBeans(s.dealsByContact(1), "id", "101", String.valueOf(d.getId()));
		s.updateDeal(d.getId(), new Deal().setContactId(2).setName("New"), "rep01");
		assertBeans(s.dealsByContact(1), "id", "101");
		assertBeans(s.dealsByContact(2), "id", String.valueOf(d.getId()));
		s.deleteDeal(d.getId(), "rep01");
		assertBeans(s.dealsByAccount(1), "id", "101");
		assertEmpty(s.dealsByContact(2));
	}

	@Test void d01b_updateDealLogsAChangeActivityOnlyWhenSomethingChanged() {
		var s = store();
		var d = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("New"), null, "rep01", false);
		var before = s.activitiesByDeal(d.getId()).size();
		s.updateDeal(d.getId(), new Deal().setContactId(1).setName("New").setExpectedClose(d.getExpectedClose()).setPriority(d.isPriority()), "rep01");
		assertEquals(before, s.activitiesByDeal(d.getId()).size());
		s.updateDeal(d.getId(), new Deal().setContactId(1).setName("Newer").setExpectedClose(d.getExpectedClose()).setPriority(d.isPriority()), "rep01");
		var acts = s.activitiesByDeal(d.getId());
		assertEquals(before + 1, acts.size());
		assertTrue(acts.stream().anyMatch(a -> a.getKind() == ActivityKind.CHANGE && a.getSubject().startsWith("Deal updated (name)")));
	}

	@Test void d02_deleteDealRemovesLinesAndActivities() {
		var s = store();
		var lineCount = s.getDealLines().size();
		var activityCount = s.getActivities().size();
		s.deleteDeal(101, "rep01");
		assertNull(s.getDeal(101));
		assertEquals(lineCount - 2, s.getDealLines().size());
		assertEquals(activityCount - 2, s.getActivities().size());
		assertEmpty(s.linesByDeal(101));
		assertEmpty(s.linesByPet(1));
		assertEmpty(s.activitiesByDeal(101));
		assertEmpty(s.activitiesByAccount(1));
		assertBeans(s.getAudit(), "entity,entityId,action,detail", "Deal,101,DELETE,Spring adoption drive");
	}

	@Test void d03_createDealChecksAccountContactAndName() {
		var s = store();
		var badDeal4 = new Deal().setAccountId(99).setContactId(1).setName("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.createDeal(badDeal4, null, "rep01", false));
		var badDeal5 = new Deal().setAccountId(1).setContactId(99).setName("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.createDeal(badDeal5, null, "rep01", false));
		assertEquals("Deal name is required", conflict(() -> s.createDeal(new Deal().setAccountId(1).setContactId(1), null, "rep01", false)));
		assertSize(3, s.getDeals());
	}

	@Test void d04_createDealDefaultsOwnerToActorAndTimestamps() {
		var s = store();
		var d = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("x").setStage(DealStage.WON), null, "rep07", false);
		assertBean(d, "owner,stage,createdAt,stageChangedAt", "rep07,LEAD," + PetstoreSeed.DEFAULT_CLOCK.instant() + "," + PetstoreSeed.DEFAULT_CLOCK.instant());
	}

	@Test void d05_addActivityStampsAccountAndContact() {
		var s = store();
		var a = s.addActivity(new Activity().setAccountId(2L).setContactId(3L).setKind(ActivityKind.CALL).setSubject("Check in").setDone(true), "rep02");
		assertBean(a, "id,actor,done,at", "6,rep02,false," + PetstoreSeed.DEFAULT_CLOCK.instant());
		assertEquals(PetstoreSeed.DEFAULT_CLOCK.instant(), s.getAccount(2).getLastActivityAt());
		assertEquals(PetstoreSeed.DEFAULT_CLOCK.instant(), s.getContact(3).getLastContactedAt());
		var note = s.addActivity(new Activity().setAccountId(1L).setContactId(2L).setKind(ActivityKind.NOTE).setSubject("FYI"), "rep01");
		assertNull(s.getContact(2).getLastContactedAt());
		assertEquals(PetstoreSeed.DEFAULT_CLOCK.instant(), s.getAccount(1).getLastActivityAt());
		assertEquals(ActivityKind.NOTE, note.getKind());
	}

	@Test void d06_addActivityChecksReferences() {
		var s = store();
		var badActivity6 = new Activity().setAccountId(99).setSubject("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.addActivity(badActivity6, "rep01"));
		var badActivity7 = new Activity().setAccountId(1).setContactId(99L).setSubject("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.addActivity(badActivity7, "rep01"));
		var badActivity8 = new Activity().setAccountId(1).setDealId(99L).setSubject("x");
		assertThrows(PetstoreNotFoundException.class, () -> s.addActivity(badActivity8, "rep01"));
		assertEquals("Activity subject is required", conflict(() -> s.addActivity(new Activity().setAccountId(1), "rep01")));
		assertSize(5, s.getActivities());
	}

	@Test void d07_completeTask() {
		var s = store();
		var done = s.completeTask(5, "mgr01");
		assertTrue(done.isDone());
		assertBeans(s.getAudit(), "entity,entityId,action", "Activity,5,UPDATE");
		s.completeTask(5, "mgr01");
		assertSize(1, s.getAudit());
		assertEquals("Activity 1 is not a task", conflict(() -> s.completeTask(1, "mgr01")));
		assertThrows(PetstoreNotFoundException.class, () -> s.completeTask(99, "mgr01"));
	}

	@Test void d08_activityIndexesFollowCreateAndDelete() {
		var s = store();
		var a = s.addActivity(new Activity().setAccountId(1L).setContactId(2L).setDealId(101L).setSubject("x"), "rep01");
		assertBeans(s.activitiesByAccount(1), "id", "1", "2", String.valueOf(a.getId()));
		assertBeans(s.activitiesByContact(2), "id", String.valueOf(a.getId()));
		assertBeans(s.activitiesByDeal(101), "id", "1", "2", String.valueOf(a.getId()));
	}

	//------------------------------------------------------------------------------------------------------------------
	// e - load and queries
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_loadPreservesIdsAndRecomputes() {
		var s = store();
		s.load(List.of(), List.of(new Account().setId(50).setName("Loaded")), List.of(new Contact().setId(60).setAccountId(50).setLastName("L")),
			List.of(new Deal().setId(500).setAccountId(50).setContactId(60).setName("Loaded deal").setStage(DealStage.NEGOTIATION)),
			List.of(new DealLine().setId(5000).setDealId(500).setPetId(2).setQuantity(2).setUnitPrice(10).setDiscountPct(20)),
			List.of(new Activity().setId(70).setAccountId(50).setSubject("S")), List.of());
		assertBean(s.getDeal(500), "amount,lineCount,pendingApprovals,probability", "16.0,1,1,75");
		assertBean(s.getLine(500, 5000), "petName,lineTotal", "Kibbles,16.0");
		assertBeans(s.dealsByAccount(50), "id", "500");
		assertEquals(51, s.createAccount(new Account().setName("Next")).getId());
		assertEquals(501, s.createDeal(new Deal().setAccountId(50).setContactId(60).setName("n"), null, "rep01", false).getId());
		assertEmpty(s.getAudit().stream().filter(e -> "Loaded deal".equals(e.getDetail())).toList());
	}

	@Test void e02_loadReplacingARowKeepsIndexesSingle() {
		var s = store();
		s.load(List.of(), List.of(), List.of(new Contact().setId(1).setAccountId(2).setLastName("Moved")), List.of(), List.of(), List.of(), List.of());
		assertEquals(List.of(2L), contactIds(s.contactsByAccount(1)));
		assertEquals(List.of(1L, 3L), contactIds(s.contactsByAccount(2)));
	}

	@Test void e03_queriesSeeCrmRows() {
		var s = store();
		try (var q = s.queryDeals()) {
			assertSize(3, q.find(BeanQuery.create().sort("id").build()).rows());
		}
		try (var q = s.queryAccounts()) {
			assertSize(3, q.find(BeanQuery.create().sort("id").build()).rows());
		}
		try (var q = s.queryContacts()) {
			assertSize(5, q.find(BeanQuery.create().sort("id").build()).rows());
		}
		try (var q = s.queryDealLines()) {
			assertSize(5, q.find(BeanQuery.create().sort("id").build()).rows());
		}
		try (var q = s.queryActivities()) {
			assertSize(5, q.find(BeanQuery.create().sort("id").build()).rows());
		}
	}

	@Test void e04_petUpdateRefreshesLineNames() {
		var s = store();
		var pet = s.getPet(1);
		s.updatePet(new Pet().setId(1).setName("Renamed").setSpecies(pet.getSpecies()).setPrice(pet.getPrice()).setStatus(pet.getStatus()).setStock(1));
		assertEquals("Renamed", s.getLine(101, 1001).getPetName());
	}
}
