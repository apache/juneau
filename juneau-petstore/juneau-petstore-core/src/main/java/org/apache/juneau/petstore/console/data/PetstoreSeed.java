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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;

/**
 * Deterministic demo data for the petstore console: pets, accounts, contacts, deals with their lines, activities and
 * audit rows, generated from a fixed {@link Random} seed and a fixed {@link Clock} so tests and screenshots are repeatable.
 *
 * <p>
 * The classic rows a {@code new PetStore()} loads (pets 1-9, accounts 1-3, contacts 1-5, deals 101-103 with their lines
 * and five activities) stay first with their ids; generated rows follow.  Every count in a {@link SeedScale} is a
 * total that includes the classic rows.  Both runners seed this way on startup.
 *
 * <p>
 * Each generated WON deal is built open and then moved to WON through {@link PetStore#setStage}, so the stock rule
 * applies to seeded data exactly as it does to live data.  Its lines draw only from generated pets with enough stock
 * left.  When no pet of the account's usual species has enough, the deal stays open in NEGOTIATION instead.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Default seed, scale and clock (what the runners use).</jc>
 * 	PetStore <jv>store</jv> = PetstoreSeed.<jsm>create</jsm>().populate(<jk>new</jk> PetStore());
 *
 * 	<jc>// A tenth of the rows, as the tests use.</jc>
 * 	PetStore <jv>small</jv> = PetstoreSeed.<jsm>create</jsm>().scale(SeedScale.<jsf>SMALL</jsf>).populate(<jk>new</jk> PetStore());
 *
 * 	<jc>// A different but still repeatable data set.</jc>
 * 	PetStore <jv>other</jv> = PetstoreSeed.<jsm>create</jsm>()
 * 		.randomSeed(42L)
 * 		.clock(Clock.<jsm>fixed</jsm>(Instant.<jsm>parse</jsm>(<js>"2027-01-01T00:00:00Z"</js>), ZoneOffset.<jsf>UTC</jsf>))
 * 		.populate(<jk>new</jk> PetStore());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Repeated region names are demo data values; constants would obscure the table.
})
public final class PetstoreSeed {

	/** Default random seed. */
	public static final long DEFAULT_SEED = 20261004L;

	/** Default clock: fixed at 2026-10-01T12:00:00Z, UTC. */
	public static final Clock DEFAULT_CLOCK = Clock.fixed(Instant.parse("2026-10-01T12:00:00Z"), ZoneOffset.UTC);

	/** Environment variable that pins the petstore's "now"; see {@link #fixedNowClock()}. */
	public static final String FIXED_NOW_ENV = "PETSTORE_FIXED_NOW";

	/** The record owners: six sales reps and two managers. */
	public static final List<String> OWNERS = List.of("rep01", "rep02", "rep03", "rep04", "rep05", "rep06", "mgr01", "mgr02");

	private static final int CLASSIC_PETS = 9;
	private static final int CLASSIC_ACCOUNTS = 3;
	private static final int CLASSIC_CONTACTS = 5;
	private static final int CLASSIC_DEALS = 3;
	private static final int CLASSIC_LINES = 5;
	private static final int CLASSIC_ACTIVITIES = 5;
	private static final int MINUTES_90_DAYS = 90 * 24 * 60;

	private static final String[] NAMES = {
		"Biscuit", "Pepper", "Mango", "Nori", "Juniper", "Clover", "Pickle", "Waffles", "Sprout", "Maple",
		"Pebble", "Olive", "Tofu", "Ziggy", "Hazel", "Basil", "Comet", "Dot", "Fig", "Rusty"
	};
	private static final String[] FIRST = { "Ana", "Ben", "Cleo", "Dev", "Eli", "Fay", "Gus", "Hana", "Ivo", "Jo", "Kai", "Lena", "Milo", "Nia", "Omar", "Pia" };
	private static final String[] LAST = { "Abbott", "Brooks", "Chen", "Diaz", "Evans", "Fischer", "Gray", "Hale", "Ito", "Jensen", "Khan", "Lopez" };
	private static final String[] TITLES = { "Owner", "Operations Manager", "Purchasing Lead", "Veterinarian", "Office Manager", "Adoption Coordinator", "Buyer" };
	private static final String[] PLACE = { "Riverside", "Maple", "Harbor", "Summit", "Cedar", "Willow", "Lakeview", "Sunset", "Pine", "Oak", "Meadow", "Bayview" };
	private static final String[] CITIES = { "Portland", "Austin", "Burlington", "Denver", "Raleigh", "Madison", "Tucson", "Savannah", "Boise", "Albany" };
	private static final String[] REGIONS = { "West", "South", "Northeast", "West", "South", "Midwest", "West", "South", "West", "Northeast" };
	private static final String[] DEAL_NAMES = {
		"Spring adoption drive", "Stock refresh", "Waiting-room tank", "Quarterly restock", "Grooming add-on", "Rescue partnership", "Starter kit order", "Seasonal display"
	};
	private static final String[] LOST_REASONS = { "Price", "Chose a competitor", "No budget this year", "Timing", "No response" };
	private static final String[] OPEN_SUBJECTS = {
		"Intro call", "Follow-up call", "Sent a quote", "Sent product list", "Site visit", "Pricing review", "Left a voicemail", "Checked the delivery date"
	};
	private static final String[] TASK_SUBJECTS = { "Send a revised quote", "Confirm delivery date", "Call back", "Share the care guide", "Prepare the contract" };
	private static final String[] ENTITIES = { "Pet", PetStore.ENTITY_ACCOUNT, PetStore.ENTITY_CONTACT, PetStore.ENTITY_DEAL };
	private static final String[] ACTIONS = { "CREATE", "UPDATE", "DELETE" };
	private static final int[] LINE_COUNT_WEIGHTS = { 22, 32, 28, 11, 7 };
	private static final double[] DISCOUNTS = { 5, 10, 15, 20, 25 };
	private static final DealStage[] OPEN_STAGES = { DealStage.LEAD, DealStage.QUALIFIED, DealStage.PROPOSAL, DealStage.NEGOTIATION };
	private static final int[] OPEN_STAGE_WEIGHTS = { 30, 25, 25, 20 };

	private long seed = DEFAULT_SEED;
	private Clock clock = DEFAULT_CLOCK;
	private SeedScale scale = SeedScale.FULL;

	private PetstoreSeed() {}

	/** @return A new seed builder with the default seed, scale and clock. */
	public static PetstoreSeed create() {
		return new PetstoreSeed();
	}

	/**
	 * @param value The {@link Random} seed.
	 * @return This object.
	 */
	public PetstoreSeed randomSeed(long value) {
		seed = value;
		return this;
	}

	/**
	 * @param value How many rows to generate.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public PetstoreSeed scale(SeedScale value) {
		scale = Objects.requireNonNull(value, "value");
		return this;
	}

	/** @return How many rows this builder generates.  {@link SeedScale#FULL} unless set. */
	public SeedScale scale() {
		return scale;
	}

	/**
	 * The clock the {@value #FIXED_NOW_ENV} environment variable pins "now" to, so screenshots of the day-relative store
	 * and jobs pages repeat from run to run.
	 *
	 * @return The clock, or <jk>null</jk> when the variable is unset, meaning the system clock.
	 */
	public static Clock fixedNowClock() {
		return fixedNowClock(System.getenv(FIXED_NOW_ENV));
	}

	/** @return The pinned "now" when {@value #FIXED_NOW_ENV} is set, else the current instant. */
	public static Instant now() {
		var c = fixedNowClock();
		return c == null ? Instant.now() : c.instant();
	}

	/**
	 * @param value The variable's value: an ISO-8601 instant such as {@code 2026-10-01T12:00:00Z}, {@code seed} for
	 * 	{@link #DEFAULT_CLOCK}, or <jk>null</jk> or blank for none.
	 * @return The clock it pins "now" to, or <jk>null</jk> for none.
	 */
	static Clock fixedNowClock(String value) {
		if (ib(value))
			return null;
		var v = value.trim();
		return "seed".equals(v) ? DEFAULT_CLOCK : Clock.fixed(Instant.parse(v), ZoneOffset.UTC);
	}

	/**
	 * @param value The clock that dates deals, activities and audit rows.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public PetstoreSeed clock(Clock value) {
		clock = Objects.requireNonNull(value, "value");
		return this;
	}

	/**
	 * Adds the generated rows to a store that holds only the classic rows.
	 *
	 * @param store A freshly constructed store.
	 * @return The same store, for chaining.
	 * @throws IllegalArgumentException If the store already holds more than the classic rows.
	 */
	public PetStore populate(PetStore store) {
		var existing = store.getPets().size();
		if (existing > CLASSIC_PETS || store.getAccounts().size() > CLASSIC_ACCOUNTS || store.getContacts().size() > CLASSIC_CONTACTS
			|| store.getDeals().size() > CLASSIC_DEALS || store.getDealLines().size() > CLASSIC_LINES || store.getActivities().size() > CLASSIC_ACTIVITIES)
			throw iaex("PetstoreSeed.populate expects a store holding only the classic rows; found '%s' pets, '%s' accounts, '%s' contacts, '%s' deals, '%s' activities",
				existing, store.getAccounts().size(), store.getContacts().size(), store.getDeals().size(), store.getActivities().size());
		new Run(store).generate();
		return store;
	}

	// One population run: holds the random source and the rows generated so far.
	@SuppressWarnings({
		"java:S2140", // The fraction of a duration is drawn with nextDouble; a different draw would change the seeded data.
		"java:S2245", // Demo seed data only; a fixed-seed Random is required for repeatability and is not security-sensitive.
		"java:S3776" // The generators are flat sequences of draws; their order fixes the seeded data, so they are not split.
	})
	private final class Run {
		private final PetStore store;
		private final Random r = new Random(seed);
		private final Instant now = clock.instant();
		private final Species[] species = Species.values();

		private final List<Pet> pets = new ArrayList<>();
		private final List<Account> accounts = new ArrayList<>();
		private final List<Contact> contacts = new ArrayList<>();
		private final List<Deal> deals = new ArrayList<>();
		private final List<DealLine> lines = new ArrayList<>();

		private final Map<Species,List<Pet>> petsBySpecies = new EnumMap<>(Species.class);
		private final Map<Species,List<Pet>> wonPool = new EnumMap<>(Species.class);
		private final Map<Long,List<Contact>> contactsByAccount = new HashMap<>();
		private final Map<Long,List<Deal>> dealsByAccount = new HashMap<>();
		private final Map<Long,Instant> wonChangedAt = new HashMap<>();
		private int[] stockLeft;

		Run(PetStore store) {
			this.store = store;
		}

		void generate() {
			genPets();
			genAccountsAndContacts();
			genDeals();
			var wonActivities = settleWonDeals();
			var activities = new ArrayList<>(wonActivities);
			genActivities(activities);
			store.load(pets, accounts, contacts, deals, lines, activities, genAudit());
		}

		private int petIdMax() {
			return scale.pets();
		}

		private void genPets() {
			for (var p : store.getPets())
				petsBySpecies.computeIfAbsent(p.getSpecies(), k -> new ArrayList<>()).add(p);
			petsBySpecies.values().forEach(l -> l.sort(Comparator.comparingLong(Pet::getId)));
			for (long id = CLASSIC_PETS + 1L; id <= petIdMax(); id++) {
				var sp = species[(int)(id % species.length)];
				var status = petStatus(r.nextInt(10));
				var pet = new Pet().setId(id).setSpecies(sp).setStatus(status)
					.setName(NAMES[r.nextInt(NAMES.length)] + " " + id)
					.setPrice(5 + r.nextInt(9_500) / 100f)
					.setTags(List.of(sp.name().toLowerCase(Locale.ROOT)))
					.setStock(3 + r.nextInt(10));
				pets.add(pet);
				petsBySpecies.computeIfAbsent(sp, k -> new ArrayList<>()).add(pet);
				if (status != PetStatus.SOLD)
					wonPool.computeIfAbsent(sp, k -> new ArrayList<>()).add(pet);
			}
			stockLeft = new int[petIdMax() + 1];
			for (var p : pets)
				stockLeft[(int)p.getId()] = p.getStock();
		}

		private void genAccountsAndContacts() {
			var industries = AccountIndustry.values();
			var firstId = CLASSIC_ACCOUNTS + 1L;
			for (var id = firstId; id <= scale.accounts(); id++) {
				var industry = industries[r.nextInt(industries.length)];
				var city = r.nextInt(CITIES.length);
				var roll = r.nextInt(100);
				var created = now.minus(Duration.ofDays(30L + r.nextInt(370))).minusSeconds(r.nextInt(86_400));
				accounts.add(new Account().setId(id).setName(PLACE[r.nextInt(PLACE.length)] + " " + noun(industry) + " " + id)
					.setIndustry(industry).setTier(tierOf(roll))
					.setCity(CITIES[city]).setRegion(REGIONS[city]).setOwner(OWNERS.get(r.nextInt(OWNERS.size())))
					.setStatus(statusOf(roll % 20))
					.setAnnualRevenue(50_000 + 1_000.0 * r.nextInt(2_000)).setCreatedAt(created));
			}
			var newAccounts = accounts.size();
			var firstContact = CLASSIC_CONTACTS + 1L;
			for (var k = 0; k < scale.contacts() - CLASSIC_CONTACTS; k++) {
				var primary = k < newAccounts;
				var account = primary ? accounts.get(k) : accounts.get(r.nextInt(newAccounts));
				var first = FIRST[r.nextInt(FIRST.length)];
				var last = LAST[r.nextInt(LAST.length)];
				var id = firstContact + k;
				var contact = new Contact().setId(id).setAccountId(account.getId()).setFirstName(first).setLastName(last)
					.setTitle(TITLES[r.nextInt(TITLES.length)])
					.setEmail((first + "." + last + "." + id + "@example.org").toLowerCase(Locale.ROOT)).setPhone(f("555-01%02d", id % 100))
					.setPrimary(primary).setOwner(account.getOwner())
					.setStatus(r.nextInt(10) == 0 ? ContactStatus.INACTIVE : ContactStatus.ACTIVE);
				contacts.add(contact);
				contactsByAccount.computeIfAbsent(account.getId(), x -> new ArrayList<>()).add(contact);
			}
		}

		private static AccountTier tierOf(int roll) {
			if (roll < 15)
				return AccountTier.GOLD;
			return roll < 50 ? AccountTier.SILVER : AccountTier.BRONZE;
		}

		private static AccountStatus statusOf(int bucket) {
			if (bucket < 12)
				return AccountStatus.ACTIVE;
			return bucket < 17 ? AccountStatus.PROSPECT : AccountStatus.DORMANT;
		}

		private static String noun(AccountIndustry industry) {
			return switch (industry) {
				case SHELTER -> "Animal Shelter";
				case BREEDER -> "Breeders";
				case VET_CLINIC -> "Vet Clinic";
				case PET_SHOP -> "Pet Shop";
				case GROOMER -> "Grooming";
			};
		}

		private Species speciesOf(Account a) {
			return species[(int)(a.getId() % species.length)];
		}

		private void genDeals() {
			var nextLine = 1000L + CLASSIC_LINES + 1;
			var newDeals = scale.deals() - CLASSIC_DEALS;
			for (var k = 0; k < newDeals; k++) {
				var id = 100L + CLASSIC_DEALS + 1 + k;
				var account = accounts.get(r.nextInt(accounts.size()));
				var accountContacts = contactsByAccount.get(account.getId());
				var contact = accountContacts.get(r.nextInt(accountContacts.size()));
				var owner = r.nextInt(5) == 0 ? OWNERS.get(r.nextInt(OWNERS.size())) : account.getOwner();
				var stage = pickStage();
				var created = now.minus(Duration.ofDays(10L + r.nextInt(190))).minusSeconds(r.nextInt(86_400));
				var changed = stage == DealStage.LEAD ? created : created.plusSeconds((long)(Duration.between(created, now).getSeconds() * r.nextDouble()));
				var n = lineCount();
				var drawn = stage == DealStage.WON ? wonLines(account, n) : List.<DealLine>of();
				if (stage == DealStage.WON && drawn.isEmpty())
					stage = DealStage.NEGOTIATION;
				var dealLines = drawn.isEmpty() ? openLines(account, n) : drawn;
				var deal = new Deal().setId(id).setAccountId(account.getId()).setContactId(contact.getId())
					.setName(DEAL_NAMES[r.nextInt(DEAL_NAMES.length)] + " " + id).setStage(stage == DealStage.WON ? DealStage.NEGOTIATION : stage)
					.setOwner(owner).setPriority(r.nextInt(10) == 0).setCreatedAt(created).setStageChangedAt(changed)
					.setExpectedClose(LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(r.nextInt(120) - 20L));
				if (stage == DealStage.LOST)
					deal.setLostReason(LOST_REASONS[r.nextInt(LOST_REASONS.length)]);
				if (stage == DealStage.WON)
					wonChangedAt.put(id, changed);
				deals.add(deal);
				dealsByAccount.computeIfAbsent(account.getId(), x -> new ArrayList<>()).add(deal);
				for (var line : dealLines) {
					line.setId(nextLine++).setDealId(id);
					lines.add(line);
				}
			}
		}

		private DealStage pickStage() {
			if (r.nextInt(3) < 2) {
				var roll = r.nextInt(100);
				var sum = 0;
				for (var i = 0; i < OPEN_STAGES.length; i++) {
					sum += OPEN_STAGE_WEIGHTS[i];
					if (roll < sum)
						return OPEN_STAGES[i];
				}
				return DealStage.NEGOTIATION;
			}
			return r.nextInt(10) < 6 ? DealStage.WON : DealStage.LOST;
		}

		private int lineCount() {
			var roll = r.nextInt(100);
			var sum = 0;
			for (var i = 0; i < LINE_COUNT_WEIGHTS.length; i++) {
				sum += LINE_COUNT_WEIGHTS[i];
				if (roll < sum)
					return i + 1;
			}
			return LINE_COUNT_WEIGHTS.length;
		}

		private int quantity() {
			var roll = r.nextInt(100);
			if (roll < 70)
				return 1;
			return roll < 95 ? 2 : 3;
		}

		// Lines for a deal that stays open or is lost: any pet of the account's species, classic pets included.
		private List<DealLine> openLines(Account account, int n) {
			var pool = petsBySpecies.get(speciesOf(account));
			var out = new ArrayList<DealLine>();
			for (var i = 0; i < n; i++)
				out.add(line(pool.get(r.nextInt(pool.size())), quantity(), false));
			return out;
		}

		// Lines for a WON deal: distinct generated pets whose remaining stock covers the line; empty when one cannot be found.
		private List<DealLine> wonLines(Account account, int n) {
			var pool = wonPool.getOrDefault(speciesOf(account), List.of());
			var out = new ArrayList<DealLine>();
			var used = new HashSet<Long>();
			if (pool.isEmpty())
				return List.of();
			for (var i = 0; i < n; i++) {
				var qty = quantity();
				var start = r.nextInt(pool.size());
				Pet found = null;
				for (var k = 0; k < pool.size() && found == null; k++) {
					var candidate = pool.get((start + k) % pool.size());
					if (! used.contains(candidate.getId()) && stockLeft[(int)candidate.getId()] >= qty)
						found = candidate;
				}
				if (found == null) {
					for (var l : out)
						stockLeft[(int)l.getPetId()] += l.getQuantity();
					return List.of();
				}
				stockLeft[(int)found.getId()] -= qty;
				used.add(found.getId());
				out.add(line(found, qty, true));
			}
			return out;
		}

		// About 15% of lines carry a discount; above the limit it needs approval, which a WON deal always has.
		private DealLine line(Pet pet, int qty, boolean approveAbove) {
			var line = new DealLine().setPetId(pet.getId()).setQuantity(qty).setUnitPrice(DealRules.round2(pet.getPrice()));
			if (r.nextInt(100) < 15) {
				var discount = DISCOUNTS[r.nextInt(DISCOUNTS.length)];
				line.setDiscountPct(discount);
				if (discount > DealRules.DISCOUNT_LIMIT && (approveAbove || r.nextBoolean()))
					line.setDiscountApproved(true).setApprovedBy(r.nextBoolean() ? "mgr01" : "mgr02");
			}
			return line;
		}

		// Moves the deals drawn as WON through the store's own stage rule, on a scratch store that holds the generated rows
		// so the real store gets no audit or activity from it.  Returns the CHANGE activities that produced, dated at the stage change.
		private List<Activity> settleWonDeals() {
			var scratch = new PetStore(clock);
			scratch.load(pets, accounts, contacts, deals, lines, List.of(), List.of());
			for (var d : deals)
				if (wonChangedAt.containsKey(d.getId())) {
					scratch.setStage(d.getId(), DealStage.WON, null, d.getOwner());
					d.setStageChangedAt(wonChangedAt.get(d.getId()));
				}
			var produced = new ArrayList<Activity>();
			for (var a : scratch.getActivities())
				if (a.getId() > CLASSIC_ACTIVITIES) {
					a.setAt(wonChangedAt.get(a.getDealId()));
					produced.add(a);
				}
			produced.sort(Comparator.comparingLong(Activity::getId));
			// The scratch store stamped these accounts' last-activity times with its own clock; the real store re-derives them.
			accounts.forEach(a -> a.setLastActivityAt(null));
			contacts.forEach(c -> c.setLastContactedAt(null));
			return produced;
		}

		private void genActivities(List<Activity> out) {
			var nextId = CLASSIC_ACTIVITIES + 1L + out.size();
			var count = scale.activities() - CLASSIC_ACTIVITIES - out.size();
			var kinds = new ActivityKind[] { ActivityKind.CALL, ActivityKind.EMAIL, ActivityKind.MEETING, ActivityKind.NOTE, ActivityKind.TASK };
			var kindEdges = new int[] { 25, 50, 60, 80, 100 };
			for (var i = 0; i < count; i++) {
				var account = accounts.get(r.nextInt(accounts.size()));
				var accountContacts = contactsByAccount.get(account.getId());
				var accountDeals = dealsByAccount.get(account.getId());
				var deal = accountDeals != null && r.nextInt(10) < 6 ? accountDeals.get(r.nextInt(accountDeals.size())) : null;
				Long contactId = null;
				if (deal != null)
					contactId = deal.getContactId();
				else if (r.nextInt(10) < 7)
					contactId = accountContacts.get(r.nextInt(accountContacts.size())).getId();
				var roll = r.nextInt(100);
				var kind = kinds[0];
				for (var k = 0; k < kinds.length; k++)
					if (roll < kindEdges[k]) {
						kind = kinds[k];
						break;
					}
				var a = new Activity().setId(nextId++).setKind(kind).setActor(account.getOwner()).setAccountId(account.getId())
					.setContactId(contactId).setDealId(deal == null ? null : deal.getId());
				var at = now.minus(Duration.ofMinutes(1L + r.nextInt(MINUTES_90_DAYS - 1)));
				if (kind == ActivityKind.TASK) {
					a.setSubject(TASK_SUBJECTS[r.nextInt(TASK_SUBJECTS.length)]);
					if (r.nextInt(100) < 35) {
						at = now.minus(Duration.ofHours(r.nextInt(240)));
						a.setDueAt(now.plus(Duration.ofHours(24L + r.nextInt(30 * 24)))).setDone(false);
					} else {
						a.setDueAt(at.plus(Duration.ofHours(24L + r.nextInt(14 * 24)))).setDone(r.nextInt(100) < 45);
					}
				} else {
					a.setSubject(OPEN_SUBJECTS[r.nextInt(OPEN_SUBJECTS.length)]);
					if (r.nextInt(3) == 0)
						a.setBody("Notes from the " + kind.name().toLowerCase(Locale.ROOT) + " on " + at.atZone(ZoneOffset.UTC).toLocalDate() + ".");
				}
				out.add(a.setAt(at));
			}
		}

		private List<AuditEntry> genAudit() {
			var stamps = new ArrayList<Instant>();
			for (var i = 0; i < scale.audit(); i++)
				stamps.add(now.minus(Duration.ofMinutes(1L + r.nextInt(MINUTES_90_DAYS))));
			stamps.sort(Comparator.naturalOrder());
			var audit = new ArrayList<AuditEntry>();
			for (var i = 0; i < scale.audit(); i++) {
				var kind = r.nextInt(ENTITIES.length);
				var entityId = switch (kind) {
					case 0 -> 1 + r.nextInt(scale.pets());
					case 1 -> 1 + r.nextInt(scale.accounts());
					case 2 -> 1 + r.nextInt(scale.contacts());
					default -> 101 + r.nextInt(scale.deals());
				};
				var actor = r.nextInt(4) == 0 ? PetStore.ACTOR_API : "console:" + OWNERS.get(r.nextInt(OWNERS.size()));
				audit.add(new AuditEntry().setId(i + 1L).setAt(stamps.get(i)).setActor(actor)
					.setEntity(ENTITIES[kind]).setEntityId(String.valueOf(entityId)).setAction(ACTIONS[r.nextInt(ACTIONS.length)]));
			}
			return audit;
		}
	}

	private static PetStatus petStatus(int roll) {
		if (roll < 6)
			return PetStatus.AVAILABLE;
		return roll < 8 ? PetStatus.PENDING : PetStatus.SOLD;
	}
}
