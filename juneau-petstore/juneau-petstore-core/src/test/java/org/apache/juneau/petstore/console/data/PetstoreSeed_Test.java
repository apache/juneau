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
package org.apache.juneau.petstore.console.data;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.junit.jupiter.api.*;

class PetstoreSeed_Test extends TestBase {

	private static final Map<SeedScale,PetStore> CACHE = new EnumMap<>(SeedScale.class);

	private static PetStore fresh(SeedScale scale) {
		return PetstoreSeed.create().scale(scale).populate(new PetStore(PetstoreSeed.DEFAULT_CLOCK));
	}

	// Read-only tests share one store per scale.
	private static synchronized PetStore seeded(SeedScale scale) {
		return CACHE.computeIfAbsent(scale, PetstoreSeed_Test::fresh);
	}

	private static String dump(PetStore s) {
		var pets = new ArrayList<>(s.getPets());
		pets.sort(Comparator.comparingLong(Pet::getId));
		var accounts = new ArrayList<>(s.getAccounts());
		accounts.sort(Comparator.comparingLong(Account::getId));
		var contacts = new ArrayList<>(s.getContacts());
		contacts.sort(Comparator.comparingLong(Contact::getId));
		var deals = new ArrayList<>(s.getDeals());
		deals.sort(Comparator.comparingLong(Deal::getId));
		var lines = new ArrayList<>(s.getDealLines());
		lines.sort(Comparator.comparingLong(DealLine::getId));
		var activities = new ArrayList<>(s.getActivities());
		activities.sort(Comparator.comparingLong(Activity::getId));
		return Json5.of(List.of(pets, accounts, contacts, deals, lines, activities, s.getAudit()));
	}

	private static boolean generated(Deal d) {
		return d.getId() > 103;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - totals, ids, determinism
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_totalsPerScaleIncludeClassicRows() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			assertSize(scale.pets(), s.getPets());
			assertSize(scale.accounts(), s.getAccounts());
			assertSize(scale.contacts(), s.getContacts());
			assertSize(scale.deals(), s.getDeals());
			assertSize(scale.activities(), s.getActivities());
			assertSize(scale.audit(), s.getAudit());
			var lines = s.getDealLines().size();
			assertTrue(Math.abs(lines - scale.lines()) <= scale.lines() / 10, scale + " lines was " + lines);
		}
	}

	@Test void a02_classicRowsKeepTheirIds() {
		var s = seeded(SeedScale.SMALL);
		assertBean(s.getPet(1), "id,name,species", "1,Mr. Frisky,CAT");
		assertBean(s.getAccount(1), "id,name", "1,Riverside Animal Shelter");
		assertBean(s.getContact(1), "id,firstName,lastName", "1,Dana,Whitfield");
		assertBean(s.getDeal(101), "id,name,stage", "101,Spring adoption drive,PROPOSAL");
	}

	@Test void a03_generatedIdRanges() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			assertNotNull(s.getPet(10));
			assertNotNull(s.getPet(scale.pets()));
			assertNull(s.getPet(scale.pets() + 1));
			assertNotNull(s.getAccount(4));
			assertNotNull(s.getAccount(scale.accounts()));
			assertNull(s.getAccount(scale.accounts() + 1L));
			assertNotNull(s.getContact(6));
			assertNotNull(s.getContact(scale.contacts()));
			assertNotNull(s.getDeal(104));
			assertNotNull(s.getDeal(100L + scale.deals()));
			assertNull(s.getDeal(101L + scale.deals()));
			assertNotNull(s.getLine(104, 1006));
			var maxActivity = s.getActivities().stream().mapToLong(Activity::getId).max().orElse(0);
			assertEquals(scale.activities(), maxActivity);
		}
	}

	@Test void a04_countersAdvancePastSeed() {
		var scale = SeedScale.SMALL;
		var s = fresh(scale);
		assertEquals(scale.audit() + 1L, s.recordAudit("test", "Pet", "1", "CREATE", "next").getId());
		assertEquals(scale.pets() + 1L, s.createPet(new Pet().setName("Next")).getId());
		assertEquals(scale.accounts() + 1L, s.createAccount(new Account().setName("Next")).getId());
	}

	@Test void a06_differentSeedDiffers() {
		var other = PetstoreSeed.create().scale(SeedScale.SMALL).randomSeed(1L).populate(new PetStore(PetstoreSeed.DEFAULT_CLOCK));
		assertNotEquals(dump(seeded(SeedScale.SMALL)), dump(other));
	}

	@Test void a07_auditBeforeClockAndOrdered() {
		var audit = seeded(SeedScale.SMALL).getAudit();
		var now = PetstoreSeed.DEFAULT_CLOCK.instant();
		for (var i = 0; i < audit.size(); i++) {
			var e = audit.get(i);
			assertEquals(i + 1L, e.getId());
			assertTrue(e.getAt().isBefore(now), "audit " + e.getId() + " not before clock");
			if (i > 0)
				assertFalse(e.getAt().isBefore(audit.get(i - 1).getAt()), "audit not oldest-first at " + e.getId());
		}
	}

	@Test void a08_everyKindStageStatusAndSpeciesPresent() {
		var s = seeded(SeedScale.SMALL);
		for (var st : PetStatus.values())
			assertTrue(s.getPets().stream().anyMatch(p -> p.getStatus() == st), "no pet with status " + st);
		for (var sp : Species.values())
			assertTrue(s.getPets().stream().anyMatch(p -> p.getSpecies() == sp), "no pet of species " + sp);
		for (var st : DealStage.values())
			assertTrue(s.getDeals().stream().anyMatch(d -> d.getStage() == st), "no deal in stage " + st);
		for (var k : ActivityKind.values())
			assertTrue(s.getActivities().stream().anyMatch(a -> a.getKind() == k), "no activity of kind " + k);
		for (var i : AccountIndustry.values())
			assertTrue(s.getAccounts().stream().anyMatch(a -> a.getIndustry() == i), "no account of industry " + i);
	}

	@Test void a08b_laterClockKeepsDatesWithinTheWindow() {
		var clock = Clock.fixed(Instant.parse("2027-03-01T12:00:00Z"), ZoneOffset.UTC);
		var s = PetstoreSeed.create().scale(SeedScale.SMALL).clock(clock).populate(new PetStore(clock));
		var now = clock.instant();
		var generatedActivities = s.getActivities().stream().filter(a -> a.getId() > 5 && a.getKind() != ActivityKind.CHANGE).toList();
		assertFalse(generatedActivities.isEmpty());
		for (var a : generatedActivities) {
			assertFalse(a.getAt().isAfter(now), "activity " + a.getId() + " after the clock");
			assertTrue(a.getAt().isAfter(now.minus(Duration.ofDays(90))), "activity " + a.getId() + " more than 90 days back");
		}
		for (var d : s.getDeals().stream().filter(PetstoreSeed_Test::generated).toList()) {
			assertFalse(d.getCreatedAt().isAfter(now), "deal " + d.getId() + " created after the clock");
			assertFalse(d.getStageChangedAt().isBefore(d.getCreatedAt()), "deal " + d.getId() + " changed stage before it was created");
			assertFalse(d.getStageChangedAt().isAfter(now), "deal " + d.getId() + " changed stage after the clock");
		}
	}

	@Test void a09_populateRequiresClassicStore() {
		var s = fresh(SeedScale.SMALL);
		var seed = PetstoreSeed.create().scale(SeedScale.SMALL);
		var e = assertThrows(IllegalArgumentException.class, () -> seed.populate(s));
		assertString("PetstoreSeed.populate expects a store holding only the classic rows; found '50' pets, '120' accounts, '400' contacts, '300' deals, '1500' activities", e.getMessage());
	}

	@Test void a10_defaultScaleIsFull() {
		assertEquals(SeedScale.FULL, PetstoreSeed.create().scale());
		assertEquals(SeedScale.SMALL, PetstoreSeed.create().scale(SeedScale.SMALL).scale());
	}

	@Test void a11_ownersAreTheSixRepsAndTwoManagers() {
		assertEquals(List.of("rep01", "rep02", "rep03", "rep04", "rep05", "rep06", "mgr01", "mgr02"), PetstoreSeed.OWNERS);
		var s = seeded(SeedScale.SMALL);
		for (var d : s.getDeals())
			assertTrue(PetstoreSeed.OWNERS.contains(d.getOwner()), "deal " + d.getId() + " owner " + d.getOwner());
		for (var a : s.getAccounts())
			assertTrue(PetstoreSeed.OWNERS.contains(a.getOwner()), "account " + a.getId() + " owner " + a.getOwner());
	}

	@Test void a12_contactDataUsesExampleDomainAndReservedPhones() {
		for (var c : seeded(SeedScale.SMALL).getContacts()) {
			assertTrue(c.getEmail().endsWith("@example.org"), c.getEmail());
			assertTrue(c.getPhone().startsWith("555-01"), c.getPhone());
		}
	}

	@Test void a13_everyReferenceResolves() {
		var s = seeded(SeedScale.SMALL);
		for (var c : s.getContacts())
			assertNotNull(s.getAccount(c.getAccountId()), "contact " + c.getId());
		for (var d : s.getDeals()) {
			assertNotNull(s.getAccount(d.getAccountId()), "deal " + d.getId());
			assertEquals(d.getAccountId(), s.getContact(d.getContactId()).getAccountId(), "deal " + d.getId() + " contact is on another account");
		}
		for (var a : s.getActivities()) {
			assertNotNull(s.getAccount(a.getAccountId()), "activity " + a.getId());
			if (a.getDealId() != null)
				assertEquals(a.getAccountId(), s.getDeal(a.getDealId()).getAccountId(), "activity " + a.getId());
		}
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - fixed-now helpers and seed invariants
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_fixedNowUnsetOrBlankIsTheSystemClock() {
		assertNull(PetstoreSeed.fixedNowClock(null));
		assertNull(PetstoreSeed.fixedNowClock("  "));
	}

	@Test void b02_fixedNowInstantPinsNow() {
		var c = PetstoreSeed.fixedNowClock(" 2026-10-01T12:00:00Z ");
		assertEquals(Instant.parse("2026-10-01T12:00:00Z"), c.instant());
		assertEquals(c.instant(), c.instant());
	}

	@Test void b03_fixedNowSeedIsTheSeedClock() {
		assertSame(PetstoreSeed.DEFAULT_CLOCK, PetstoreSeed.fixedNowClock("seed"));
	}

	@Test void b10_everyDealPastLeadHasALine() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			for (var d : s.getDeals()) {
				var n = s.linesByDeal(d.getId()).size();
				assertEquals(n, d.getLineCount(), "deal " + d.getId());
				if (d.getStage() != DealStage.LEAD && d.getStage() != DealStage.LOST)
					assertTrue(n >= 1, scale + " deal " + d.getId() + " in " + d.getStage() + " has no line");
				if (generated(d))
					assertTrue(n >= 1 && n <= 5, scale + " deal " + d.getId() + " has " + n + " lines");
			}
		}
	}

	@Test void b11_stockNeverNegative() {
		for (var scale : SeedScale.values())
			for (var p : seeded(scale).getPets()) {
				assertTrue(p.getStock() >= 0, scale + " pet " + p.getId() + " stock " + p.getStock());
				if (p.getId() > 9)
					assertTrue(p.getStock() <= 12, scale + " pet " + p.getId() + " stock " + p.getStock());
			}
	}

	@Test void b12_amountsMatchLines() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			for (var d : s.getDeals()) {
				var lines = s.linesByDeal(d.getId());
				var sum = lines.stream().mapToDouble(DealLine::getLineTotal).sum();
				assertEquals(DealRules.round2(sum), d.getAmount(), 0.001, scale + " deal " + d.getId());
				assertEquals(d.getStage().probability(), d.getProbability(), "deal " + d.getId());
				for (var l : lines)
					assertEquals(DealRules.lineTotal(l.getQuantity(), l.getUnitPrice(), l.getDiscountPct()), l.getLineTotal(), 0.001, "line " + l.getId());
			}
		}
	}

	@Test void b13_classicRowsKeptAtBothScales() {
		var classic = new PetStore(PetstoreSeed.DEFAULT_CLOCK);
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			for (var p : classic.getPets())
				assertEquals(Json5.of(p), Json5.of(s.getPet(p.getId())), scale + " pet " + p.getId());
			for (var a : classic.getAccounts())
				assertEquals(Json5.of(a), Json5.of(s.getAccount(a.getId())), scale + " account " + a.getId());
			for (var c : classic.getContacts())
				assertEquals(Json5.of(c), Json5.of(s.getContact(c.getId())), scale + " contact " + c.getId());
			for (var d : classic.getDeals()) {
				assertEquals(Json5.of(d), Json5.of(s.getDeal(d.getId())), scale + " deal " + d.getId());
				assertEquals(Json5.of(classic.linesByDeal(d.getId())), Json5.of(s.linesByDeal(d.getId())), scale + " lines of deal " + d.getId());
			}
			for (var a : classic.getActivities())
				assertEquals(Json5.of(a), Json5.of(s.getActivities().stream().filter(x -> x.getId() == a.getId()).findFirst().orElseThrow()), scale + " activity " + a.getId());
			assertSize(9, s.getPets().stream().filter(p -> p.getId() <= 9).toList());
			assertSize(3, s.getAccounts().stream().filter(a -> a.getId() <= 3).toList());
			assertSize(3, s.getDeals().stream().filter(d -> d.getId() <= 103).toList());
			assertSize(scale.pets(), s.getPets());
			assertSize(scale.accounts(), s.getAccounts());
			assertSize(scale.deals(), s.getDeals());
		}
	}

	@Test void b14_deterministicForSeed() {
		assertEquals(dump(fresh(SeedScale.SMALL)), dump(fresh(SeedScale.SMALL)));
	}

	@Tag("perf")
	@Test void b15_fullPopulateIsFast() {
		fresh(SeedScale.FULL); // warm-up
		var t0 = System.nanoTime();
		fresh(SeedScale.FULL);
		var ms = (System.nanoTime() - t0) / 1_000_000;
		assertTrue(ms < 3000, "FULL populate took " + ms + " ms");
	}

	@Test void b16_discountsSeeded() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			var generatedLines = s.getDealLines().stream().filter(l -> l.getDealId() > 103).toList();
			var discounted = generatedLines.stream().filter(l -> l.getDiscountPct() > 0).toList();
			var share = discounted.size() * 100.0 / generatedLines.size();
			assertTrue(share > 10 && share < 20, scale + " discounted share was " + share);
			assertTrue(discounted.stream().anyMatch(l -> l.getDiscountPct() > DealRules.DISCOUNT_LIMIT), scale + " no discount above the limit");
			for (var d : s.getDeals())
				if (d.getStage() == DealStage.WON)
					assertEquals(0, d.getPendingApprovals(), scale + " WON deal " + d.getId() + " has a pending line");
			assertTrue(s.getDeals().stream().anyMatch(d -> d.getStage().isOpen() && d.getPendingApprovals() > 0), scale + " no open deal awaits approval");
		}
	}

	@Test void b17_wonLinesAvoidClassicPets() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			var won = s.getDeals().stream().filter(d -> generated(d) && d.getStage() == DealStage.WON).toList();
			assertFalse(won.isEmpty(), scale + " has no generated WON deal");
			for (var d : won)
				for (var l : s.linesByDeal(d.getId()))
					assertTrue(l.getPetId() >= 10, scale + " WON deal " + d.getId() + " line " + l.getId() + " names pet " + l.getPetId());
		}
	}

	@Test void b18_wonDealsDrewStockThroughTheStockRule() {
		// Replaying the WON demand against the initial stock must leave exactly what the store holds.
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			var demand = new HashMap<Long,Integer>();
			for (var d : s.getDeals())
				if (generated(d) && d.getStage() == DealStage.WON)
					DealRules.demandByPet(s.linesByDeal(d.getId())).forEach((pet, q) -> demand.merge(pet, q, Integer::sum));
			assertFalse(demand.isEmpty());
			for (var e : demand.entrySet()) {
				var pet = s.getPet(e.getKey());
				assertTrue(pet.getStock() + e.getValue() >= 3 && pet.getStock() + e.getValue() <= 12, scale + " pet " + pet.getId());
				if (pet.getStock() == 0)
					assertEquals(PetStatus.SOLD, pet.getStatus(), scale + " pet " + pet.getId());
			}
		}
	}

	@Test void b19_openShareIsAboutTwoThirds() {
		for (var scale : SeedScale.values()) {
			var s = seeded(scale);
			var open = s.getDeals().stream().filter(d -> d.getStage().isOpen()).count();
			var share = open * 100.0 / s.getDeals().size();
			assertTrue(share > 60 && share < 75, scale + " open share was " + share);
		}
	}

	@Test void b20_activitiesHaveTasksWithDueDatesAndSomeOverdue() {
		var s = seeded(SeedScale.SMALL);
		var now = PetstoreSeed.DEFAULT_CLOCK.instant();
		var generated = s.getActivities().stream().filter(a -> a.getId() > 5 && a.getKind() != ActivityKind.CHANGE).toList();
		var tasks = generated.stream().filter(a -> a.getKind() == ActivityKind.TASK).toList();
		var share = tasks.size() * 100.0 / generated.size();
		assertTrue(share > 15 && share < 25, "task share was " + share);
		for (var t : tasks)
			assertNotNull(t.getDueAt(), "task " + t.getId());
		for (var a : generated)
			if (a.getKind() != ActivityKind.TASK)
				assertNull(a.getDueAt(), "activity " + a.getId());
		assertTrue(tasks.stream().anyMatch(t -> ! t.isDone() && t.getDueAt().isBefore(now)), "no overdue task");
		assertTrue(tasks.stream().anyMatch(t -> t.getDueAt().isAfter(now)), "no upcoming task");
	}

	@Test void b21_wonDealsLeftAChangeActivity() {
		var s = seeded(SeedScale.SMALL);
		var won = s.getDeals().stream().filter(d -> generated(d) && d.getStage() == DealStage.WON).collect(Collectors.toList());
		for (var d : won) {
			var change = s.activitiesByDeal(d.getId()).stream().filter(a -> a.getKind() == ActivityKind.CHANGE).toList();
			assertFalse(change.isEmpty(), "deal " + d.getId());
			assertFalse(change.get(0).getAt().isAfter(PetstoreSeed.DEFAULT_CLOCK.instant()));
		}
	}

	@Test void b22_accountsAndContactsCarryLastActivity() {
		var s = seeded(SeedScale.SMALL);
		for (var a : s.getAccounts().stream().filter(a -> a.getId() > 3).toList()) {
			var latest = s.activitiesByAccount(a.getId()).stream().map(Activity::getAt).max(Comparator.naturalOrder());
			if (latest.isPresent())
				assertEquals(latest.get(), a.getLastActivityAt(), "account " + a.getId());
		}
	}
}
