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

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

class PetStore_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// a — seed loading
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_seededPetsLoaded() {
		var s = new PetStore();
		assertSize(9, s.getPets());
	}

	@Test void a02_seededCrmRowsLoaded() {
		var s = new PetStore();
		assertSize(3, s.getAccounts());
		assertSize(5, s.getContacts());
		assertSize(3, s.getDeals());
		assertSize(5, s.getDealLines());
		assertSize(5, s.getActivities());
	}

	@Test void a04_seededPetByIdHasCorrectShape() {
		var s = new PetStore();
		// First seeded pet — id auto-assigned to 1.
		assertBean(s.getPet(1L), "name,species,price,status", "Mr. Frisky,CAT,39.99,AVAILABLE");
	}

	@Test void a05_seededAccountById() {
		var s = new PetStore();
		assertBean(s.getAccount(1L), "id,name,tier,status", "1,Riverside Animal Shelter,GOLD,ACTIVE");
	}

	@Test void a06_seededDealById() {
		var s = new PetStore();
		assertBean(s.getDeal(101L), "id,accountId,stage,lineCount", "101,1,PROPOSAL,2");
	}

	//------------------------------------------------------------------------------------------------------------------
	// b — pets CRUD
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_createPet_assignsId() {
		var s = new PetStore();
		var p = s.createPet(new Pet().setName("Newpet").setSpecies(Species.DOG).setPrice(10f).setStatus(PetStatus.AVAILABLE));
		assertNotEquals(0L, p.getId());
		assertEquals(p, s.getPet(p.getId()));
	}

	@Test void b02_updatePet_replacesContent() {
		var s = new PetStore();
		var p = s.getPet(1L).setName("Renamed");
		s.updatePet(p);
		assertEquals("Renamed", s.getPet(1L).getName());
	}

	@Test void b03_updatePet_unknownId_throws() {
		var s = new PetStore();
		var ghost = new Pet().setId(99999L).setName("Ghost").setSpecies(Species.CAT).setStatus(PetStatus.AVAILABLE);
		assertThrows(PetstoreNotFoundException.class, () -> s.updatePet(ghost));
	}

	@Test void b04_deletePet_removes() {
		var s = new PetStore();
		s.deletePet(1L);
		assertNull(s.getPet(1L));
	}

	@Test void b04b_isPetOnDeals() {
		var s = new PetStore();
		assertTrue(s.isPetOnDeals(1L));
		assertFalse(s.isPetOnDeals(99999L));
	}

	@Test void b05_deletePet_unknownId_throws() {
		var s = new PetStore();
		assertThrows(PetstoreNotFoundException.class, () -> s.deletePet(99999L));
	}

	@Test void b06_updatePet_keepsStoredStock() {
		var s = new PetStore();
		var d = s.createDeal(new Deal().setAccountId(1).setContactId(1).setName("Sale").setOwner("rep01"), List.of(), "rep01", false);
		s.addLine(d.getId(), 1L, 1, null, null, "rep01", false);
		s.setStage(d.getId(), DealStage.WON, null, "rep01");
		assertEquals(0, s.getPet(1L).getStock());
		s.updatePet(new Pet().setId(1L).setName("Renamed").setSpecies(Species.DOG).setStatus(PetStatus.SOLD));
		assertEquals(0, s.getPet(1L).getStock());
	}

	//------------------------------------------------------------------------------------------------------------------
	// c — pet stock
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_seededPetsHaveStockOfOne() {
		var s = new PetStore();
		s.getPets().forEach(p -> assertEquals(1, p.getStock()));
	}

	@Test void c02_newPetDefaultsToStockOfOne() {
		var s = new PetStore();
		assertEquals(1, s.createPet(new Pet().setName("Stocky").setSpecies(Species.DOG).setPrice(10f).setStatus(PetStatus.AVAILABLE)).getStock());
	}

	@Test void c03_updatePetKeepsStock() {
		var s = new PetStore();
		s.updatePet(s.getPet(1L).setStock(4));
		assertEquals(4, s.getPet(1L).getStock());
	}

	//------------------------------------------------------------------------------------------------------------------
	// e — audit trail
	//------------------------------------------------------------------------------------------------------------------

	private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");

	private static PetStore fixedStore() {
		return new PetStore(Clock.fixed(T0, ZoneOffset.UTC));
	}

	private static Pet newPet(String name) {
		return new Pet().setName(name).setSpecies(Species.DOG).setPrice(10f).setStatus(PetStatus.AVAILABLE);
	}

	@Test void e01_classicSeedWritesNoAudit() {
		assertEmpty(fixedStore().getAudit());
	}

	@Test void e02_createPet_apiActorByDefault() {
		var s = fixedStore();
		var p = s.createPet(newPet("Newpet"));
		assertBeans(s.getAudit(), "id,at,actor,entity,entityId,action,detail",
			"1,2026-10-01T12:00:00Z,api,Pet," + p.getId() + ",CREATE,Newpet");
	}

	@Test void e03_updatePet_consoleActor() {
		var s = fixedStore();
		var p = s.getPet(1).setName("Renamed");
		s.updatePet(p, "console:alice");
		assertBeans(s.getAudit(), "actor,entity,entityId,action,detail", "console:alice,Pet,1,UPDATE,Renamed");
	}

	@Test void e04_deleteDeal_audited() {
		var s = fixedStore();
		s.deleteDeal(101, "api");
		assertBeans(s.getAudit(), "entity,entityId,action", "Deal,101,DELETE");
	}

	@Test void e05_createAccount_audited() {
		var s = fixedStore();
		var a = s.createAccount(new Account().setName("Zed Pets"), "console:admin");
		assertBeans(s.getAudit(), "actor,entity,entityId,action,detail", "console:admin,Account," + a.getId() + ",CREATE,Zed Pets");
	}

	@Test void e06_failedMutationAppendsNothing() {
		var s = fixedStore();
		assertThrows(PetstoreNotFoundException.class, () -> s.deletePet(99_999));
		assertThrows(PetstoreConflictException.class, () -> s.deleteAccount(3));
		assertEmpty(s.getAudit());
	}

	@Test void e07_auditIdsIncrease() {
		var s = fixedStore();
		s.createPet(newPet("A"));
		s.createPet(newPet("B"));
		assertBeans(s.getAudit(), "id,detail", "1,A", "2,B");
	}

	@Test void e08_getAuditIsImmutableSnapshot() {
		var s = fixedStore();
		s.createPet(newPet("A"));
		var snap = s.getAudit();
		s.createPet(newPet("B"));
		assertSize(1, snap);
		var entry = new AuditEntry();
		assertThrows(UnsupportedOperationException.class, () -> snap.add(entry));
	}

	@Test void e09_load_preservesIdsAndBumpsCounters() {
		var s = fixedStore();
		s.load(
			List.of(new Pet().setId(700).setName("Loaded").setSpecies(Species.CAT).setStatus(PetStatus.SOLD)),
			List.of(new Account().setId(900).setName("Loaded account")),
			List.of(),
			List.of(),
			List.of(),
			List.of(),
			List.of(new AuditEntry().setId(40).setAt(T0).setActor("api").setEntity("Pet").setEntityId("700").setAction("CREATE")));
		assertBean(s.getPet(700), "id,name", "700,Loaded");
		assertBean(s.getAccount(900), "id,name", "900,Loaded account");
		assertEquals(701L, s.createPet(newPet("Next")).getId());
		assertEquals(901L, s.createAccount(new Account().setName("Next account")).getId());
		assertBeans(s.getAudit(), "id", "40", "41", "42");
	}

	@Test void e10_recordAudit_public() {
		var s = fixedStore();
		var e = s.recordAudit("job:restock", "Pet", "*", "RESTOCK", "3 per species");
		assertBean(e, "id,actor,action,detail", "1,job:restock,RESTOCK,3 per species");
	}

	@Test void e11_restock_addsPetsAndOneSummaryAudit() {
		var s = new PetStore();
		var before = s.getAudit().size();
		var added = s.restock(new LinkedHashMap<>(Map.of(Species.DOG, 2)), "job:restock");
		assertSize(2, added);
		assertEquals(before + 3, s.getAudit().size());
		var last = s.getAudit().get(s.getAudit().size() - 1);
		assertBean(last, "actor,entity,entityId,action,detail", "job:restock,Job,restock,RESTOCK,2 pets");
	}
}
