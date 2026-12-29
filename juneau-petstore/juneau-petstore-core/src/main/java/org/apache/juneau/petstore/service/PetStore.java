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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.petstore.service.DealRules.*;

import java.io.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.petstore.dto.*;

/**
 * In-memory {@link Pet}/{@link Account}/{@link Contact}/{@link Deal}/{@link DealLine}/{@link Activity} store seeded from
 * classpath JSON5L.
 *
 * <p>
 * Backed by {@link ConcurrentHashMap}s; IDs auto-assign via {@link AtomicLong}s starting from the highest seeded ID
 * plus one (or {@code 1} if no seeds existed).  Seed files live on the classpath at
 * {@code petstore/init/{Pets,Accounts,Contacts,Deals,Activities}.json5l} and are loaded on construction.  Deals carry
 * their lines in an embedded {@code lines} array.
 *
 * <p>
 * Every CRM write (accounts, contacts, deals, lines, activities) and every pet write holds the store lock, so the
 * rules that span several rows, such as drawing down stock when a deal is won, are atomic.  Reads do not lock.
 *
 * <p>
 * This is a sample/demo store — there is no persistence, no transactions, and no replication.  Restart wipes
 * state back to the seeded baseline (and clears the audit trail).
 *
 * <p>
 * Every successful create, update or delete is recorded in the audit trail; see {@link #getAudit()}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauPetstore">juneau-petstore</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Audit-detail prefixes repeat by design.
	"resource" // Returns an owned session; the caller closes it.
})
public class PetStore {

	private static final String ACTION_CREATE = "CREATE";
	private static final String ACTION_UPDATE = "UPDATE";
	private static final String ACTION_DELETE = "DELETE";

	/** Audit entity name for deals; deal line changes are audited as deal updates. */
	public static final String ENTITY_DEAL = "Deal";

	/** Audit entity name for contacts. */
	public static final String ENTITY_CONTACT = "Contact";

	/** Audit entity name for accounts. */
	public static final String ENTITY_ACCOUNT = "Account";

	/** Audit entity name for activities. */
	public static final String ENTITY_ACTIVITY = "Activity";

	private static final String SEED_PETS = "petstore/init/Pets.json5l";
	private static final String SEED_ACCOUNTS = "petstore/init/Accounts.json5l";
	private static final String SEED_CONTACTS = "petstore/init/Contacts.json5l";
	private static final String SEED_DEALS = "petstore/init/Deals.json5l";
	private static final String SEED_ACTIVITIES = "petstore/init/Activities.json5l";

	/** Actor recorded for mutations made through the {@code /petstore} API. */
	public static final String ACTOR_API = "api";

	/** The most pets {@link #restock} adds for one species in one call. */
	public static final int MAX_RESTOCK_PER_SPECIES = 1000;

	/** Query context over pets; {@code tags} and {@code photo} are not searchable. */
	public static final InMemoryBeanQueryContext<Pet> PET_QUERY = InMemoryBeanQueryContext.create(Pet.class).exclude("tags", "photo").build();

	/** Query context over accounts. */
	public static final InMemoryBeanQueryContext<Account> ACCOUNT_QUERY = InMemoryBeanQueryContext.create(Account.class).build();

	/** Query context over contacts. */
	public static final InMemoryBeanQueryContext<Contact> CONTACT_QUERY = InMemoryBeanQueryContext.create(Contact.class).build();

	/** Query context over deals. */
	public static final InMemoryBeanQueryContext<Deal> DEAL_QUERY = InMemoryBeanQueryContext.create(Deal.class).build();

	/** Query context over deal lines. */
	public static final InMemoryBeanQueryContext<DealLine> DEAL_LINE_QUERY = InMemoryBeanQueryContext.create(DealLine.class).build();

	/** Query context over activities. */
	public static final InMemoryBeanQueryContext<Activity> ACTIVITY_QUERY = InMemoryBeanQueryContext.create(Activity.class).build();

	/** Query context over the audit trail. */
	public static final InMemoryBeanQueryContext<AuditEntry> AUDIT_QUERY = InMemoryBeanQueryContext.create(AuditEntry.class).build();

	/** Query context over staged changes. */
	public static final InMemoryBeanQueryContext<PendingChange> CHANGE_QUERY = InMemoryBeanQueryContext.create(PendingChange.class).build();

	private final Map<Long,Pet> pets = new ConcurrentHashMap<>();
	private final Map<Long,Account> accounts = new ConcurrentHashMap<>();
	private final Map<Long,Contact> contacts = new ConcurrentHashMap<>();
	private final Map<Long,Deal> deals = new ConcurrentHashMap<>();
	private final Map<Long,DealLine> lines = new ConcurrentHashMap<>();
	private final Map<Long,Activity> activities = new ConcurrentHashMap<>();

	// Indexes, each kept in step with its entity map by the put/remove helpers below.
	private final Map<Long,List<DealLine>> linesByDealIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<DealLine>> linesByPetIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Contact>> contactsByAccountIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Deal>> dealsByAccountIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Deal>> dealsByContactIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Activity>> activitiesByAccountIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Activity>> activitiesByContactIdx = new ConcurrentHashMap<>();
	private final Map<Long,List<Activity>> activitiesByDealIdx = new ConcurrentHashMap<>();

	private final AtomicLong nextPetId = new AtomicLong();
	private final AtomicLong nextAccountId = new AtomicLong();
	private final AtomicLong nextContactId = new AtomicLong();
	private final AtomicLong nextDealId = new AtomicLong();
	private final AtomicLong nextLineId = new AtomicLong();
	private final AtomicLong nextActivityId = new AtomicLong();

	private final Clock clock;
	private final List<AuditEntry> audit = new CopyOnWriteArrayList<>();
	private final AtomicLong nextAuditId = new AtomicLong();
	private final PendingChanges pendingChanges = new PendingChanges(this);

	/**
	 * Constructor using the system UTC clock.
	 *
	 * <p>
	 * Eagerly loads the bundled classpath seed data.  Seeding writes no audit.
	 */
	public PetStore() {
		this(Clock.systemUTC());
	}

	/**
	 * Constructor.
	 *
	 * @param clock The clock used to timestamp audit entries, deals and activities.  Must not be <jk>null</jk>.
	 */
	public PetStore(Clock clock) {
		this.clock = Objects.requireNonNull(clock, "clock");
		var seededPets = loadList(SEED_PETS, Pet.class);
		var maxPetId = 0L;
		for (var p : seededPets) {
			if (p.getId() == 0L)
				p.setId(++maxPetId);
			else
				maxPetId = Math.max(maxPetId, p.getId());
			pets.put(p.getId(), p);
		}
		nextPetId.set(maxPetId);

		var seededDeals = loadDeals(SEED_DEALS);
		loadRows(l(), loadList(SEED_ACCOUNTS, Account.class), loadList(SEED_CONTACTS, Contact.class), seededDeals.deals(), seededDeals.lines(),
			loadList(SEED_ACTIVITIES, Activity.class), l());
	}

	/** @return The clock this store timestamps with. */
	public Clock clock() { return clock; }

	private static <T> List<T> loadList(String resourcePath, Class<T> elementType) {
		var loader = PetStore.class.getClassLoader();
		try (var in = loader.getResourceAsStream(resourcePath)) {
			if (in == null)
				return l();
			try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				return Json5l.DEFAULT.read(reader, List.class, elementType);
			}
		} catch (Exception e) {
			throw brex(e, "Failed to load petstore seed resource '%s'", resourcePath);
		}
	}

	private record SeedDeals(List<Deal> deals, List<DealLine> lines) {}

	// Deals carry their lines in an embedded 'lines' array; split each row into a Deal and its DealLines.
	private static SeedDeals loadDeals(String resourcePath) {
		var seededDeals = new ArrayList<Deal>();
		var seededLines = new ArrayList<DealLine>();
		for (var row : loadList(resourcePath, JsonMap.class)) {
			var embedded = row.remove("lines");
			var deal = Json5.DEFAULT.read(Json5.DEFAULT.write(row), Deal.class);
			seededDeals.add(deal);
			if (embedded != null) {
				List<DealLine> parsed = Json5.DEFAULT.read(Json5.DEFAULT.write(embedded), List.class, DealLine.class);
				for (var line : parsed)
					seededLines.add(line.setDealId(deal.getId()));
			}
		}
		return new SeedDeals(seededDeals, seededLines);
	}

	private static PetstoreConflictException conflict(String message) {
		return new PetstoreConflictException("%s", message);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Pets
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Returns all pets.
	 *
	 * @return All pets, in arbitrary order.  Never <jk>null</jk>.
	 */
	public Collection<Pet> getPets() {
		// Return an immutable snapshot so callers can't mutate the backing store through the returned collection.
		return List.copyOf(pets.values());
	}

	/**
	 * Returns a pet by ID.
	 *
	 * @param id The pet ID.
	 * @return The pet, or <jk>null</jk> if not found.
	 */
	public Pet getPet(long id) {
		return pets.get(id);
	}

	/**
	 * Creates a new pet.
	 *
	 * <p>
	 * Assigns the next available ID, ignoring any caller-supplied ID.
	 *
	 * @param pet The pet to create.  Must not be <jk>null</jk>.
	 * @return The created pet (same instance, with assigned ID).
	 */
	public Pet createPet(Pet pet) {
		return createPet(pet, ACTOR_API);
	}

	/**
	 * Creates a pet and records a {@code CREATE} audit entry.
	 *
	 * @param pet The pet.  Its ID is overwritten.  Must not be <jk>null</jk>.
	 * @param actor Who is creating it, e.g. {@code "console:alice"}.
	 * @return The stored pet.
	 */
	public Pet createPet(Pet pet, String actor) {
		return addPet(pet, actor, null);
	}

	private Pet addPet(Pet pet, String actor, LongFunction<String> nameFromId) {
		if (pet == null)
			throw iaex("Pet must not be null");
		synchronized (this) {
			var id = nextPetId.incrementAndGet();
			pet.setId(id);
			if (nameFromId != null)
				pet.setName(nameFromId.apply(id));
			pets.put(id, pet);
			recordAudit(actor, "Pet", String.valueOf(id), ACTION_CREATE, pet.getName());
			return pet;
		}
	}

	/**
	 * Adds a batch of available pets, one per requested count, and records one summary {@code RESTOCK} audit entry.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>var</jk> <jv>added</jv> = <jv>store</jv>.restock(Map.<jsm>of</jsm>(Species.<jsf>DOG</jsf>, 2, Species.<jsf>CAT</jsf>, 1), <js>"job:restock"</js>);
	 * 	<jc>// 3 new pets named "DOG #101", "DOG #102", "CAT #103" (species + store-unique id), plus one RESTOCK audit entry.</jc>
	 * </p>
	 *
	 * @param perSpecies How many pets of each species to add.  Must not be <jk>null</jk>; each count must be
	 * 	{@code 0..}{@link #MAX_RESTOCK_PER_SPECIES}.
	 * @param actor Who is restocking, e.g. {@code "job:restock:console:alice"}.
	 * @return The created pets.
	 * @throws IllegalArgumentException If the map, a species, or a count is null, negative, or above the cap.  Nothing is added.
	 */
	public List<Pet> restock(Map<Species,Integer> perSpecies, String actor) {
		if (perSpecies == null)
			throw iaex("PerSpecies must not be null");
		perSpecies.forEach((species, count) -> {
			if (species == null)
				throw iaex("Species must not be null");
			if (count == null || count < 0 || count > MAX_RESTOCK_PER_SPECIES)
				throw iaex("Count for '%s' must be between 0 and %s", species, MAX_RESTOCK_PER_SPECIES);
		});
		var created = new ArrayList<Pet>();
		perSpecies.forEach((species, count) -> {
			for (var i = 0; i < count; i++)
				created.add(addPet(new Pet().setSpecies(species).setPrice(9.99f).setStatus(PetStatus.AVAILABLE), actor, id -> species + " #" + id));
		});
		recordAudit(actor, "Job", "restock", "RESTOCK", created.size() + " pets");
		return created;
	}

	/**
	 * Updates an existing pet.
	 *
	 * @param pet The pet to update.  Must not be <jk>null</jk>; must carry an ID matching an existing pet.
	 * @return The updated pet.
	 * @throws PetstoreNotFoundException If no pet with the given ID exists.
	 */
	public Pet updatePet(Pet pet) {
		return updatePet(pet, ACTOR_API);
	}

	/**
	 * Replaces a pet and records an {@code UPDATE} audit entry.
	 *
	 * <p>
	 * Deal lines for the pet pick up its new name and species.
	 *
	 * <p>
	 * The stored stock is kept whatever the supplied pet carries, because stock changes only through the deal rules.
	 *
	 * @param pet The pet.  Must not be <jk>null</jk>.
	 * @param actor Who is updating it.
	 * @return The stored pet.
	 * @throws PetstoreNotFoundException If no pet with the given ID exists.
	 */
	public Pet updatePet(Pet pet, String actor) {
		if (pet == null)
			throw iaex("Pet must not be null");
		synchronized (this) {
			if (! pets.containsKey(pet.getId()))
				throw new PetstoreNotFoundException("Pet not found: id=" + pet.getId());
			pet.setStock(pets.get(pet.getId()).getStock());
			pets.put(pet.getId(), pet);
			for (var line : idxGet(linesByPetIdx, pet.getId()))
				refreshLine(line);
			recordAudit(actor, "Pet", String.valueOf(pet.getId()), ACTION_UPDATE, pet.getName());
			return pet;
		}
	}

	/**
	 * Whether any deal line names a pet.
	 *
	 * @param id The pet ID.
	 * @return <jk>true</jk> if at least one deal line refers to the pet.
	 */
	public boolean isPetOnDeals(long id) {
		return ! idxGet(linesByPetIdx, id).isEmpty();
	}

	/**
	 * Deletes a pet by ID.
	 *
	 * @param id The pet ID.
	 * @throws PetstoreNotFoundException If no pet with the given ID exists.
	 */
	public void deletePet(long id) {
		deletePet(id, ACTOR_API);
	}

	/**
	 * Deletes a pet and records a {@code DELETE} audit entry.
	 *
	 * <p>
	 * Deal lines that name the pet are left as they are, so they keep a pet ID that no longer resolves.
	 *
	 * @param id The pet ID.
	 * @param actor Who is deleting it.
	 * @throws PetstoreNotFoundException If no pet with the given ID exists.
	 */
	public void deletePet(long id, String actor) {
		synchronized (this) {
			var removed = pets.remove(id);
			if (removed == null)
				throw new PetstoreNotFoundException("Pet not found: id=" + id);
			recordAudit(actor, "Pet", String.valueOf(id), ACTION_DELETE, removed.getName());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Accounts
	//------------------------------------------------------------------------------------------------------------------

	/** @return All accounts, in arbitrary order.  Never <jk>null</jk>. */
	public Collection<Account> getAccounts() {
		return List.copyOf(accounts.values());
	}

	/**
	 * Returns an account by ID.
	 *
	 * @param id The account ID.
	 * @return The account, or <jk>null</jk> if not found.
	 */
	public Account getAccount(long id) {
		return accounts.get(id);
	}

	/**
	 * Creates an account.
	 *
	 * @param account The account.  Its ID and creation time are assigned.  Must carry a name.
	 * @return The stored account.
	 * @throws PetstoreConflictException If the name is blank.
	 */
	public Account createAccount(Account account) {
		return createAccount(account, ACTOR_API);
	}

	/**
	 * Creates an account and records a {@code CREATE} audit entry.
	 *
	 * @param account The account.  Its ID and creation time are assigned.  Must carry a name.
	 * @param actor Who is creating it.
	 * @return The stored account.
	 * @throws PetstoreConflictException If the name is blank.
	 */
	public Account createAccount(Account account, String actor) {
		if (account == null)
			throw iaex("Account must not be null");
		if (ib(account.getName()))
			throw conflict("Account name is required");
		synchronized (this) {
			account.setId(nextAccountId.incrementAndGet()).setCreatedAt(clock.instant()).setLastActivityAt(null);
			accounts.put(account.getId(), account);
			recordAudit(actor, ENTITY_ACCOUNT, String.valueOf(account.getId()), ACTION_CREATE, account.getName());
			return account;
		}
	}

	/**
	 * Updates an account.
	 *
	 * @param id The account ID.
	 * @param patch The new values.  A null name, text or enum value leaves the stored value as it is; the annual
	 * 	revenue is replaced, so a null clears it.
	 * @return The stored account.
	 * @throws PetstoreNotFoundException If the account does not exist.
	 */
	public Account updateAccount(long id, Account patch) {
		return updateAccount(id, patch, ACTOR_API);
	}

	/**
	 * Updates an account and records an {@code UPDATE} audit entry.
	 *
	 * @param id The account ID.
	 * @param patch The new values.  A null name, text or enum value leaves the stored value as it is; the annual
	 * 	revenue is replaced, so a null clears it.
	 * @param actor Who is updating it.
	 * @return The stored account.
	 * @throws PetstoreNotFoundException If the account does not exist.
	 */
	public Account updateAccount(long id, Account patch, String actor) {
		if (patch == null)
			throw iaex("Account must not be null");
		synchronized (this) {
			var a = requireAccount(id);
			if (! ib(patch.getName()))
				a.setName(patch.getName());
			if (patch.getIndustry() != null)
				a.setIndustry(patch.getIndustry());
			if (patch.getTier() != null)
				a.setTier(patch.getTier());
			if (patch.getCity() != null)
				a.setCity(patch.getCity());
			if (patch.getRegion() != null)
				a.setRegion(patch.getRegion());
			if (patch.getOwner() != null)
				a.setOwner(patch.getOwner());
			if (patch.getStatus() != null)
				a.setStatus(patch.getStatus());
			a.setAnnualRevenue(patch.getAnnualRevenue());
			recordAudit(actor, ENTITY_ACCOUNT, String.valueOf(id), ACTION_UPDATE, a.getName());
			return a;
		}
	}

	/**
	 * Deletes an account.
	 *
	 * @param id The account ID.
	 * @throws PetstoreNotFoundException If the account does not exist.
	 * @throws PetstoreConflictException If the account still has contacts or deals.
	 */
	public void deleteAccount(long id) {
		deleteAccount(id, ACTOR_API);
	}

	/**
	 * Deletes an account and records a {@code DELETE} audit entry.
	 *
	 * <p>
	 * Activities that name only the account are deleted with it.
	 *
	 * @param id The account ID.
	 * @param actor Who is deleting it.
	 * @throws PetstoreNotFoundException If the account does not exist.
	 * @throws PetstoreConflictException If the account still has contacts or deals.
	 */
	public void deleteAccount(long id, String actor) {
		synchronized (this) {
			var a = requireAccount(id);
			var contactCount = idxGet(contactsByAccountIdx, id).size();
			var dealCount = idxGet(dealsByAccountIdx, id).size();
			if (contactCount > 0 || dealCount > 0) {
				var parts = new ArrayList<String>();
				if (contactCount > 0)
					parts.add(count(contactCount, "contact"));
				if (dealCount > 0)
					parts.add(count(dealCount, "deal"));
				throw conflict("Account " + id + " has " + String.join(" and ", parts) + "; remove them first");
			}
			for (var act : idxGet(activitiesByAccountIdx, id))
				dropActivity(act);
			accounts.remove(id);
			recordAudit(actor, ENTITY_ACCOUNT, String.valueOf(id), ACTION_DELETE, a.getName());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Contacts
	//------------------------------------------------------------------------------------------------------------------

	/** @return All contacts, in arbitrary order.  Never <jk>null</jk>. */
	public Collection<Contact> getContacts() {
		return List.copyOf(contacts.values());
	}

	/**
	 * Returns a contact by ID.
	 *
	 * @param id The contact ID.
	 * @return The contact, or <jk>null</jk> if not found.
	 */
	public Contact getContact(long id) {
		return contacts.get(id);
	}

	/**
	 * Creates a contact.
	 *
	 * @param contact The contact.  Its ID is assigned; a missing status becomes {@link ContactStatus#ACTIVE}.
	 * @return The stored contact.
	 * @throws PetstoreNotFoundException If the contact's account does not exist.
	 */
	public Contact createContact(Contact contact) {
		return createContact(contact, ACTOR_API);
	}

	/**
	 * Creates a contact and records a {@code CREATE} audit entry.
	 *
	 * @param contact The contact.  Its ID is assigned; a missing status becomes {@link ContactStatus#ACTIVE}.
	 * @param actor Who is creating it.
	 * @return The stored contact.
	 * @throws PetstoreNotFoundException If the contact's account does not exist.
	 */
	public Contact createContact(Contact contact, String actor) {
		if (contact == null)
			throw iaex("Contact must not be null");
		synchronized (this) {
			requireAccount(contact.getAccountId());
			contact.setId(nextContactId.incrementAndGet()).setLastContactedAt(null);
			if (contact.getStatus() == null)
				contact.setStatus(ContactStatus.ACTIVE);
			putContact(contact);
			recordAudit(actor, ENTITY_CONTACT, String.valueOf(contact.getId()), ACTION_CREATE, contactName(contact));
			return contact;
		}
	}

	/**
	 * Updates a contact.
	 *
	 * @param id The contact ID.
	 * @param patch The new values.  A null text or enum value leaves the stored value as it is; the primary flag is
	 * 	replaced; a non-zero account ID moves the contact to that account.
	 * @return The stored contact.
	 * @throws PetstoreNotFoundException If the contact, or the account it moves to, does not exist.
	 */
	public Contact updateContact(long id, Contact patch) {
		return updateContact(id, patch, ACTOR_API);
	}

	/**
	 * Updates a contact, records an {@code UPDATE} audit entry and, when anything changed, a {@code CHANGE} activity
	 * that names the changed fields.
	 *
	 * <p>
	 * Moving a contact to another account does not move its existing activities, which stay indexed under the old
	 * account, and does not change the account of its deals.
	 *
	 * @param id The contact ID.
	 * @param patch The new values.  A null text or enum value leaves the stored value as it is; the primary flag is
	 * 	replaced; a non-zero account ID moves the contact to that account.
	 * @param actor Who is updating it.
	 * @return The stored contact.
	 * @throws PetstoreNotFoundException If the contact, or the account it moves to, does not exist.
	 */
	public Contact updateContact(long id, Contact patch, String actor) {
		if (patch == null)
			throw iaex("Contact must not be null");
		synchronized (this) {
			var c = requireContact(id);
			var moveTo = patch.getAccountId() != 0 && patch.getAccountId() != c.getAccountId() ? requireAccount(patch.getAccountId()) : null;
			var changed = new ArrayList<String>();
			if (differs(c.getFirstName(), patch.getFirstName())) {
				c.setFirstName(patch.getFirstName());
				changed.add("first name");
			}
			if (differs(c.getLastName(), patch.getLastName())) {
				c.setLastName(patch.getLastName());
				changed.add("last name");
			}
			if (differs(c.getTitle(), patch.getTitle())) {
				c.setTitle(patch.getTitle());
				changed.add("title");
			}
			if (differs(c.getEmail(), patch.getEmail())) {
				c.setEmail(patch.getEmail());
				changed.add("email");
			}
			if (differs(c.getPhone(), patch.getPhone())) {
				c.setPhone(patch.getPhone());
				changed.add("phone");
			}
			if (differs(c.getOwner(), patch.getOwner())) {
				c.setOwner(patch.getOwner());
				changed.add("owner");
			}
			if (differs(c.getStatus(), patch.getStatus())) {
				c.setStatus(patch.getStatus());
				changed.add("status");
			}
			if (c.isPrimary() != patch.isPrimary()) {
				c.setPrimary(patch.isPrimary());
				changed.add("primary");
			}
			if (moveTo != null) {
				idxRemove(contactsByAccountIdx, c.getAccountId(), c);
				c.setAccountId(moveTo.getId());
				idxAdd(contactsByAccountIdx, c.getAccountId(), c);
				changed.add("account");
			}
			if (! changed.isEmpty()) {
				logActivity(ActivityKind.CHANGE, "Contact updated (" + String.join(", ", changed) + ") by " + actor, actor, c.getAccountId(), c.getId(), null);
				recordAudit(actor, ENTITY_CONTACT, String.valueOf(id), ACTION_UPDATE, contactName(c));
			}
			return c;
		}
	}

	/**
	 * Deletes a contact.
	 *
	 * @param id The contact ID.
	 * @throws PetstoreNotFoundException If the contact does not exist.
	 * @throws PetstoreConflictException If the contact still has deals.
	 */
	public void deleteContact(long id) {
		deleteContact(id, ACTOR_API);
	}

	/**
	 * Deletes a contact and its activities, and records a {@code DELETE} audit entry.
	 *
	 * @param id The contact ID.
	 * @param actor Who is deleting it.
	 * @throws PetstoreNotFoundException If the contact does not exist.
	 * @throws PetstoreConflictException If the contact still has deals.
	 */
	public void deleteContact(long id, String actor) {
		synchronized (this) {
			var c = requireContact(id);
			var dealCount = idxGet(dealsByContactIdx, id).size();
			if (dealCount > 0)
				throw conflict("Contact " + id + " has " + count(dealCount, "deal") + "; reassign or remove " + (dealCount == 1 ? "it" : "them") + " first");
			for (var act : idxGet(activitiesByContactIdx, id))
				dropActivity(act);
			dropContact(c);
			recordAudit(actor, ENTITY_CONTACT, String.valueOf(id), ACTION_DELETE, contactName(c));
		}
	}

	private static String contactName(Contact c) {
		return ((c.getFirstName() == null ? "" : c.getFirstName()) + " " + (c.getLastName() == null ? "" : c.getLastName())).strip();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Deals
	//------------------------------------------------------------------------------------------------------------------

	/** @return All deals, in arbitrary order.  Never <jk>null</jk>. */
	public Collection<Deal> getDeals() {
		return List.copyOf(deals.values());
	}

	/**
	 * Returns a deal by ID.
	 *
	 * @param id The deal ID.
	 * @return The deal, or <jk>null</jk> if not found.
	 */
	public Deal getDeal(long id) {
		return deals.get(id);
	}

	/**
	 * Creates a deal as {@code ACTOR_API}, without manager rights.
	 */
	public Deal createDeal(Deal deal, List<DealLine> newLines) {
		return createDeal(deal, newLines, ACTOR_API, false);
	}

	/**
	 * Creates a deal in stage {@link DealStage#LEAD}, with optional initial lines.
	 *
	 * <p>
	 * Any stage, amount or other derived value on the supplied deal is ignored.  The initial lines follow the same
	 * quantity, price and discount rules as {@link #addLine}; if any line is refused, nothing is created.  Because
	 * {@link DealLine#getUnitPrice()} is a primitive, an initial line with a unit price of 0 means unset and takes the
	 * pet's price, whereas {@code addLine} and {@code updateLine} accept an explicit 0.
	 *
	 * @param deal The deal.  Needs an existing account and contact and a name; a blank owner becomes the actor.
	 * @param newLines The initial lines, or <jk>null</jk> for none.  Each needs a pet, a quantity, and optionally a
	 * 	unit price and discount.
	 * @param actor Who is creating it.
	 * @param byManager Whether the actor may approve discounts above {@link DealRules#DISCOUNT_LIMIT}.
	 * @return The stored deal.
	 * @throws PetstoreNotFoundException If the account, contact or a pet does not exist.
	 * @throws PetstoreConflictException If a rule is violated.
	 */
	public Deal createDeal(Deal deal, List<DealLine> newLines, String actor, boolean byManager) {
		if (deal == null)
			throw iaex("Deal must not be null");
		synchronized (this) {
			requireAccount(deal.getAccountId());
			requireContact(deal.getContactId());
			if (ib(deal.getName()))
				throw conflict("Deal name is required");
			var prepared = new ArrayList<DealLine>();
			if (newLines != null)
				for (var in : newLines)
					prepared.add(prepareLine(in.getPetId(), in.getQuantity(), in.getUnitPrice() == 0 ? null : in.getUnitPrice(), in.getDiscountPct(), actor, byManager));
			var now = clock.instant();
			deal.setId(nextDealId.incrementAndGet()).setStage(DealStage.LEAD).setLostReason(null).setCreatedAt(now).setStageChangedAt(now);
			if (ib(deal.getOwner()))
				deal.setOwner(actor);
			putDeal(deal);
			for (var line : prepared) {
				line.setId(nextLineId.incrementAndGet()).setDealId(deal.getId());
				putLine(line);
			}
			recompute(deal);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(deal.getId()), ACTION_CREATE, deal.getName());
			return deal;
		}
	}

	/**
	 * Updates a deal as {@code ACTOR_API}.
	 */
	public Deal updateDeal(long id, Deal patch) {
		return updateDeal(id, patch, ACTOR_API);
	}

	/**
	 * Updates the editable fields of a deal: name, contact, expected close date and priority.
	 *
	 * @param id The deal ID.
	 * @param patch The new values.  A blank name or zero contact ID leaves the stored value as it is; the expected
	 * 	close date and priority are replaced.  Every other field is ignored.
	 * @param actor Who is updating it.
	 * @return The stored deal.
	 * @throws PetstoreNotFoundException If the deal, or the new contact, does not exist.
	 */
	public Deal updateDeal(long id, Deal patch, String actor) {
		if (patch == null)
			throw iaex("Deal must not be null");
		synchronized (this) {
			var d = requireDeal(id);
			var newContact = patch.getContactId() != 0 && patch.getContactId() != d.getContactId() ? requireContact(patch.getContactId()) : null;
			var changed = new ArrayList<String>();
			if (! ib(patch.getName()) && ! eq(d.getName(), patch.getName())) {
				d.setName(patch.getName());
				changed.add("name");
			}
			if (newContact != null) {
				idxRemove(dealsByContactIdx, d.getContactId(), d);
				d.setContactId(newContact.getId());
				idxAdd(dealsByContactIdx, d.getContactId(), d);
				changed.add("contact");
			}
			if (! eq(d.getExpectedClose(), patch.getExpectedClose()))
				changed.add("expected close");
			if (d.isPriority() != patch.isPriority())
				changed.add("priority");
			d.setExpectedClose(patch.getExpectedClose()).setPriority(patch.isPriority());
			if (! changed.isEmpty())
				logActivity(ActivityKind.CHANGE, "Deal updated (" + String.join(", ", changed) + ") by " + actor, actor, d.getAccountId(), d.getContactId(), d.getId());
			recordAudit(actor, ENTITY_DEAL, String.valueOf(id), ACTION_UPDATE, d.getName());
			return d;
		}
	}

	/**
	 * Moves a deal to a stage as {@code ACTOR_API}.
	 */
	public Deal setStage(long id, DealStage stage, String lostReason) {
		return setStage(id, stage, lostReason, ACTOR_API);
	}

	/**
	 * Moves a deal to a stage.
	 *
	 * <p>
	 * Moving to the stage the deal is already in changes nothing.  Moving to {@link DealStage#WON} draws each pet's
	 * stock down by the quantity on the deal's lines, marking a pet {@link PetStatus#SOLD} when its stock reaches 0.
	 * It is refused, with nothing changed, if a line awaits discount approval or the stock is short.
	 *
	 * @param id The deal ID.
	 * @param stage The target stage.
	 * @param lostReason The reason, required for {@link DealStage#LOST}.
	 * @param actor Who is moving it.
	 * @return The deal.
	 * @throws PetstoreNotFoundException If the deal does not exist.
	 * @throws PetstoreConflictException If the move is refused.
	 */
	public Deal setStage(long id, DealStage stage, String lostReason, String actor) {
		if (stage == null)
			throw iaex("Stage must not be null");
		synchronized (this) {
			var d = requireDeal(id);
			if (d.getStage() == stage)
				return d;
			checkMove(d, stage, lostReason, null);
			applyStage(d, stage, lostReason, actor);
			return d;
		}
	}

	/**
	 * Moves several deals to a stage as {@code ACTOR_API}.
	 */
	public List<Deal> setStages(List<Long> ids, DealStage stage, String lostReason) {
		return setStages(ids, stage, lostReason, ACTOR_API);
	}

	/**
	 * Moves several deals to one stage, all or none.
	 *
	 * <p>
	 * Every deal is checked first, with the stock demand of all the deals moving to {@link DealStage#WON} summed
	 * together.  If any deal is refused, one conflict names every refused deal and nothing changes.  Deals already in
	 * the stage are left alone.
	 *
	 * @param ids The deal IDs.  Duplicates count once.
	 * @param stage The target stage.
	 * @param lostReason The reason, required for {@link DealStage#LOST}.
	 * @param actor Who is moving them.
	 * @return The deals, in the order given.
	 * @throws PetstoreNotFoundException If any deal does not exist.
	 * @throws PetstoreConflictException If any move is refused.
	 */
	public List<Deal> setStages(List<Long> ids, DealStage stage, String lostReason, String actor) {
		if (stage == null)
			throw iaex("Stage must not be null");
		synchronized (this) {
			var found = requireDeals(ids);
			var reserve = new HashMap<Long,Integer>();
			var refused = new ArrayList<String>();
			var movers = new ArrayList<Deal>();
			for (var d : found) {
				if (d.getStage() == stage)
					continue;
				try {
					checkMove(d, stage, lostReason, reserve);
					movers.add(d);
				} catch (PetstoreConflictException e) {
					refused.add(d.getId() + " (" + e.getMessage() + ")");
				}
			}
			if (! refused.isEmpty())
				throw conflict("Deals not changed: " + String.join("; ", refused));
			for (var d : movers)
				applyStage(d, stage, lostReason, actor);
			return found;
		}
	}

	/**
	 * Changes the owner of a deal as {@code ACTOR_API}.
	 */
	public Deal reassignDeal(long id, String owner) {
		return reassignDeal(id, owner, ACTOR_API);
	}

	/**
	 * Changes a deal's owner and writes a {@code CHANGE} activity.
	 *
	 * @param id The deal ID.
	 * @param owner The new owner.
	 * @param actor Who is reassigning it.
	 * @return The deal.
	 * @throws PetstoreNotFoundException If the deal does not exist.
	 * @throws PetstoreConflictException If the owner is blank.
	 */
	public Deal reassignDeal(long id, String owner, String actor) {
		synchronized (this) {
			var d = requireDeal(id);
			checkOwner(owner);
			applyOwner(d, owner, actor);
			return d;
		}
	}

	/**
	 * Changes the owner of several deals as {@code ACTOR_API}.
	 */
	public List<Deal> reassignDeals(List<Long> ids, String owner) {
		return reassignDeals(ids, owner, ACTOR_API);
	}

	/**
	 * Changes the owner of several deals, all or none.
	 *
	 * @param ids The deal IDs.  Duplicates count once.
	 * @param owner The new owner.
	 * @param actor Who is reassigning them.
	 * @return The deals, in the order given.
	 * @throws PetstoreNotFoundException If any deal does not exist; nothing changes.
	 * @throws PetstoreConflictException If the owner is blank.
	 */
	public List<Deal> reassignDeals(List<Long> ids, String owner, String actor) {
		synchronized (this) {
			var found = requireDeals(ids);
			checkOwner(owner);
			for (var d : found)
				applyOwner(d, owner, actor);
			return found;
		}
	}

	/**
	 * Deletes a deal as {@code ACTOR_API}.
	 */
	public void deleteDeal(long id) {
		deleteDeal(id, ACTOR_API);
	}

	/**
	 * Deletes a deal with its lines and activities, and records a {@code DELETE} audit entry.
	 *
	 * <p>
	 * Stock drawn down when the deal was won is not returned.
	 *
	 * @param id The deal ID.
	 * @param actor Who is deleting it.
	 * @throws PetstoreNotFoundException If the deal does not exist.
	 */
	public void deleteDeal(long id, String actor) {
		synchronized (this) {
			var d = requireDeal(id);
			for (var line : idxGet(linesByDealIdx, id))
				dropLine(line);
			for (var act : idxGet(activitiesByDealIdx, id))
				dropActivity(act);
			dropDeal(d);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(id), ACTION_DELETE, d.getName());
		}
	}

	private void checkOwner(String owner) {
		if (ib(owner))
			throw conflict("Owner is required");
	}

	private void applyOwner(Deal d, String owner, String actor) {
		if (eq(d.getOwner(), owner))
			return;
		var text = "Owner " + d.getOwner() + " -> " + owner;
		d.setOwner(owner);
		logActivity(ActivityKind.CHANGE, text + " by " + actor, actor, d.getAccountId(), d.getContactId(), d.getId());
		recordAudit(actor, ENTITY_DEAL, String.valueOf(d.getId()), ACTION_UPDATE, text);
	}

	private List<Deal> requireDeals(List<Long> ids) {
		var unique = new LinkedHashSet<Long>(ids == null ? List.of() : ids);
		var missing = unique.stream().filter(i -> ! deals.containsKey(i)).map(String::valueOf).toList();
		if (! missing.isEmpty())
			throw new PetstoreNotFoundException("Deals not found: " + String.join(", ", missing));
		return unique.stream().map(deals::get).toList();
	}

	// Throws if the deal may not move to 'stage'.  With a non-null 'reserve' (stock still unclaimed per pet, filled lazily),
	// a WON move claims its demand from it, so a batch of deals shares the stock.
	private void checkMove(Deal d, DealStage stage, String lostReason, Map<Long,Integer> reserve) {
		checkTransition(d.getStage(), stage, d.getLineCount(), lostReason);
		if (stage != DealStage.WON)
			return;
		var dealLines = idxGet(linesByDealIdx, d.getId());
		var pending = dealLines.stream().filter(DealLine::isPendingApproval).map(l -> String.valueOf(l.getId())).toList();
		if (! pending.isEmpty())
			throw conflict("Lines awaiting discount approval: " + String.join(", ", pending));
		var demand = demandByPet(dealLines);
		var shortages = new ArrayList<String>();
		for (var e : demand.entrySet()) {
			var pet = pets.get(e.getKey());
			var have = reserve == null ? stockOf(pet) : reserve.computeIfAbsent(e.getKey(), k -> stockOf(pet));
			if (e.getValue() > have)
				shortages.add((pet == null ? "pet #" + e.getKey() : pet.getName()) + " (need " + e.getValue() + ", have " + have + ")");
		}
		if (! shortages.isEmpty())
			throw conflict("Not enough stock: " + String.join(", ", shortages));
		if (reserve != null)
			demand.forEach((petId, qty) -> reserve.merge(petId, -qty, Integer::sum));
	}

	private static int stockOf(Pet pet) {
		return pet == null ? 0 : pet.getStock();
	}

	// Applies a checked move.
	private void applyStage(Deal d, DealStage stage, String lostReason, String actor) {
		var from = d.getStage();
		if (stage == DealStage.WON) {
			for (var e : demandByPet(idxGet(linesByDealIdx, d.getId())).entrySet()) {
				var pet = pets.get(e.getKey());
				if (pet == null)
					continue;
				pet.setStock(pet.getStock() - e.getValue());
				if (pet.getStock() <= 0)
					pet.setStatus(PetStatus.SOLD);
			}
		}
		d.setStage(stage).setStageChangedAt(clock.instant()).setProbability(stage.probability()).setLostReason(stage == DealStage.LOST ? lostReason.strip() : null);
		var text = "Stage " + capitalize(from) + " -> " + capitalize(stage);
		logActivity(ActivityKind.CHANGE, text + " by " + actor, actor, d.getAccountId(), d.getContactId(), d.getId());
		recordAudit(actor, ENTITY_DEAL, String.valueOf(d.getId()), ACTION_UPDATE, text);
	}

	private static String capitalize(DealStage stage) {
		return stage.name().charAt(0) + stage.name().substring(1).toLowerCase();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Deal lines
	//------------------------------------------------------------------------------------------------------------------

	/** @return All deal lines, in arbitrary order.  Never <jk>null</jk>. */
	public Collection<DealLine> getDealLines() {
		return List.copyOf(lines.values());
	}

	/**
	 * Returns the lines of a deal.
	 *
	 * @param dealId The deal ID.
	 * @return An unmodifiable list, in the order the lines were added; empty if there are none.
	 */
	public List<DealLine> linesByDeal(long dealId) {
		return idxGet(linesByDealIdx, dealId);
	}

	/**
	 * Returns a line of a deal.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @return The line.
	 * @throws PetstoreNotFoundException If the line does not exist or belongs to another deal.
	 */
	public DealLine getLine(long dealId, long lineId) {
		var line = lines.get(lineId);
		if (line == null || line.getDealId() != dealId)
			throw new PetstoreNotFoundException("Line not found: id=" + lineId + " deal=" + dealId);
		return line;
	}

	/**
	 * Adds a line to an open deal as {@code ACTOR_API}.
	 */
	public DealLine addLine(long dealId, long petId, int quantity, Double unitPrice, Double discountPct, boolean byManager) {
		return addLine(dealId, petId, quantity, unitPrice, discountPct, ACTOR_API, byManager);
	}

	/**
	 * Adds a line to an open deal.
	 *
	 * <p>
	 * The unit price defaults to the pet's price.  A discount above {@link DealRules#DISCOUNT_LIMIT} percent awaits
	 * approval unless a manager adds the line.
	 *
	 * @param dealId The deal ID.
	 * @param petId The pet ID.
	 * @param quantity The quantity, at least 1.
	 * @param unitPrice The unit price, or <jk>null</jk> for the pet's price.
	 * @param discountPct The discount in percent, or <jk>null</jk> for none.
	 * @param actor Who is adding it.
	 * @param byManager Whether the actor may approve discounts above the limit.
	 * @return The new line.
	 * @throws PetstoreNotFoundException If the deal or pet does not exist.
	 * @throws PetstoreConflictException If a rule is violated, including a won or lost deal.
	 */
	public DealLine addLine(long dealId, long petId, int quantity, Double unitPrice, Double discountPct, String actor, boolean byManager) {
		synchronized (this) {
			var d = requireDeal(dealId);
			requireOpen(d);
			var line = prepareLine(petId, quantity, unitPrice, discountPct, actor, byManager);
			line.setId(nextLineId.incrementAndGet()).setDealId(dealId);
			putLine(line);
			recompute(d);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(dealId), ACTION_UPDATE, "Line " + line.getId() + " added");
			return line;
		}
	}

	/**
	 * Changes a line of an open deal as {@code ACTOR_API}.
	 */
	public DealLine updateLine(long dealId, long lineId, Integer quantity, Double unitPrice, Double discountPct, boolean byManager) {
		return updateLine(dealId, lineId, quantity, unitPrice, discountPct, ACTOR_API, byManager);
	}

	/**
	 * Changes a line of an open deal.
	 *
	 * <p>
	 * A field counts as changed only when its value differs (money is compared in cents).  A change to the price or
	 * discount clears any approval, then a manager's change that leaves the discount above the limit approves it.  A
	 * quantity-only change keeps the approval as it is.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @param quantity The new quantity, at least 1, or <jk>null</jk> to leave it.
	 * @param unitPrice The new unit price, or <jk>null</jk> to leave it.
	 * @param discountPct The new discount in percent, or <jk>null</jk> to leave it.
	 * @param actor Who is changing it.
	 * @param byManager Whether the actor may approve discounts above the limit.
	 * @return The line.
	 * @throws PetstoreNotFoundException If the deal or line does not exist.
	 * @throws PetstoreConflictException If a rule is violated, including a won or lost deal.
	 */
	public DealLine updateLine(long dealId, long lineId, Integer quantity, Double unitPrice, Double discountPct, String actor, boolean byManager) {
		synchronized (this) {
			var d = requireDeal(dealId);
			requireOpen(d);
			var line = getLine(dealId, lineId);
			if (quantity != null && quantity < 1)
				throw conflict("Quantity must be at least 1");
			var newDiscount = discountPct == null ? line.getDiscountPct() : roundDiscount(discountPct);
			var newPrice = unitPrice == null ? line.getUnitPrice() : roundPrice(unitPrice);
			var moneyChanged = Double.compare(newDiscount, line.getDiscountPct()) != 0 || Double.compare(newPrice, line.getUnitPrice()) != 0;
			if (quantity != null)
				line.setQuantity(quantity);
			line.setDiscountPct(newDiscount).setUnitPrice(newPrice);
			if (moneyChanged)
				applyApproval(line, actor, byManager);
			refreshLine(line);
			recompute(d);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(dealId), ACTION_UPDATE, "Line " + lineId + " changed");
			return line;
		}
	}

	/**
	 * Removes a line from an open deal as {@code ACTOR_API}.
	 */
	public void removeLine(long dealId, long lineId) {
		removeLine(dealId, lineId, ACTOR_API);
	}

	/**
	 * Removes a line from an open deal.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @param actor Who is removing it.
	 * @throws PetstoreNotFoundException If the deal or line does not exist.
	 * @throws PetstoreConflictException If the deal is won or lost, or the line is the last one of a deal past {@link DealStage#LEAD}.
	 */
	public void removeLine(long dealId, long lineId, String actor) {
		synchronized (this) {
			var d = requireDeal(dealId);
			requireOpen(d);
			var line = getLine(dealId, lineId);
			if (d.getStage() != DealStage.LEAD && d.getLineCount() <= 1)
				throw conflict("A deal needs at least one line to leave LEAD");
			dropLine(line);
			recompute(d);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(dealId), ACTION_UPDATE, "Line " + lineId + " removed");
		}
	}

	/**
	 * Approves the discount on a line as {@code ACTOR_API}.
	 */
	public DealLine approveDiscount(long dealId, long lineId) {
		return approveDiscount(dealId, lineId, ACTOR_API);
	}

	/**
	 * Approves the discount on a line, and writes a {@code CHANGE} activity.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @param actor The approving manager.
	 * @return The line.
	 * @throws PetstoreNotFoundException If the deal or line does not exist.
	 * @throws PetstoreConflictException If the deal is won or lost, or the line has no discount awaiting approval.
	 */
	public DealLine approveDiscount(long dealId, long lineId, String actor) {
		synchronized (this) {
			var d = requireDeal(dealId);
			var line = getLine(dealId, lineId);
			requireOpen(d);
			if (! line.isPendingApproval())
				throw conflict("Line " + lineId + " has no discount awaiting approval");
			line.setDiscountApproved(true).setApprovedBy(actor);
			recompute(d);
			var text = "Discount " + percent(line.getDiscountPct()) + "% on " + line.getPetName() + " approved by " + actor;
			logActivity(ActivityKind.CHANGE, text, actor, d.getAccountId(), d.getContactId(), dealId);
			recordAudit(actor, ENTITY_DEAL, String.valueOf(dealId), ACTION_UPDATE, "Line " + lineId + " discount approved");
			return line;
		}
	}

	private static String percent(double value) {
		return value == Math.rint(value) ? String.valueOf((long)value) : String.valueOf(value);
	}

	private static void requireOpen(Deal d) {
		if (d.getStage().isClosed())
			throw conflict("Deal " + d.getId() + " is " + d.getStage() + "; lines cannot change");
	}

	private static double roundDiscount(double discountPct) {
		checkDiscount(discountPct);
		return round2(discountPct);
	}

	private static double roundPrice(double unitPrice) {
		if (Double.isNaN(unitPrice) || unitPrice < 0)
			throw conflict("Unit price must not be negative");
		return round2(unitPrice);
	}

	// Validates and builds an unsaved line; the caller assigns its id and deal.
	private DealLine prepareLine(long petId, int quantity, Double unitPrice, Double discountPct, String actor, boolean byManager) {
		if (quantity < 1)
			throw conflict("Quantity must be at least 1");
		var pet = requirePet(petId);
		var discount = discountPct == null ? 0.0 : roundDiscount(discountPct);
		var price = unitPrice == null ? round2(pet.getPrice()) : roundPrice(unitPrice);
		var line = new DealLine().setPetId(petId).setQuantity(quantity).setUnitPrice(price).setDiscountPct(discount);
		applyApproval(line, actor, byManager);
		refreshLine(line);
		return line;
	}

	// A manager's write that leaves the discount above the limit approves it; any other write leaves it unapproved.
	private static void applyApproval(DealLine line, String actor, boolean byManager) {
		if (byManager && line.getDiscountPct() > DISCOUNT_LIMIT)
			line.setDiscountApproved(true).setApprovedBy(actor);
		else
			line.setDiscountApproved(false).setApprovedBy(null);
	}

	// Brings a line's derived fields up to date: the pet's name and species, and the line total.
	private void refreshLine(DealLine line) {
		var pet = pets.get(line.getPetId());
		if (pet != null)
			line.setPetName(pet.getName()).setSpecies(pet.getSpecies());
		line.setLineTotal(lineTotal(line.getQuantity(), line.getUnitPrice(), line.getDiscountPct()));
	}

	// Brings a deal's derived fields up to date from its lines and stage.
	private void recompute(Deal d) {
		var dealLines = idxGet(linesByDealIdx, d.getId());
		var sum = 0.0;
		var pending = 0;
		for (var line : dealLines) {
			sum += line.getLineTotal();
			if (line.isPendingApproval())
				pending++;
		}
		d.setAmount(round2(sum)).setLineCount(dealLines.size()).setPendingApprovals(pending).setProbability(d.getStage().probability());
	}

	//------------------------------------------------------------------------------------------------------------------
	// Activities
	//------------------------------------------------------------------------------------------------------------------

	/** @return All activities, in arbitrary order.  Never <jk>null</jk>. */
	public Collection<Activity> getActivities() {
		return List.copyOf(activities.values());
	}

	/**
	 * Adds an activity as {@code ACTOR_API}.
	 */
	public Activity addActivity(Activity activity) {
		return addActivity(activity, ACTOR_API);
	}

	/**
	 * Adds an activity, and records a {@code CREATE} audit entry.
	 *
	 * <p>
	 * The actor is recorded on the activity, a missing kind becomes {@link ActivityKind#NOTE}, a missing time becomes
	 * now and the activity starts not done.  It stamps the account's last-activity time, and for a call, email or
	 * meeting the contact's last-contacted time.
	 *
	 * @param activity The activity.  Needs a subject and an existing account; its contact and deal, if set, must exist.
	 * @param actor Who is adding it.
	 * @return The stored activity.
	 * @throws PetstoreNotFoundException If the account, contact or deal does not exist.
	 * @throws PetstoreConflictException If the subject is blank.
	 */
	public Activity addActivity(Activity activity, String actor) {
		if (activity == null)
			throw iaex("Activity must not be null");
		synchronized (this) {
			requireAccount(activity.getAccountId());
			if (activity.getContactId() != null)
				requireContact(activity.getContactId());
			if (activity.getDealId() != null)
				requireDeal(activity.getDealId());
			if (ib(activity.getSubject()))
				throw conflict("Activity subject is required");
			if (activity.getKind() == null)
				activity.setKind(ActivityKind.NOTE);
			if (activity.getAt() == null)
				activity.setAt(clock.instant());
			activity.setId(nextActivityId.incrementAndGet()).setActor(actor).setDone(false);
			putActivity(activity);
			recordAudit(actor, ENTITY_ACTIVITY, String.valueOf(activity.getId()), ACTION_CREATE, activity.getSubject());
			return activity;
		}
	}

	/**
	 * Marks a task done as {@code ACTOR_API}.
	 */
	public Activity completeTask(long id) {
		return completeTask(id, ACTOR_API);
	}

	/**
	 * Marks a task done, and records an {@code UPDATE} audit entry.
	 *
	 * @param id The activity ID.
	 * @param actor Who completed it.
	 * @return The activity.  Completing a done task changes nothing.
	 * @throws PetstoreNotFoundException If the activity does not exist.
	 * @throws PetstoreConflictException If the activity is not a task.
	 */
	public Activity completeTask(long id, String actor) {
		synchronized (this) {
			var a = activities.get(id);
			if (a == null)
				throw new PetstoreNotFoundException("Activity not found: id=" + id);
			if (a.getKind() != ActivityKind.TASK)
				throw conflict("Activity " + id + " is not a task");
			if (! a.isDone()) {
				a.setDone(true);
				recordAudit(actor, ENTITY_ACTIVITY, String.valueOf(id), ACTION_UPDATE, "Task done: " + a.getSubject());
			}
			return a;
		}
	}

	// Writes the system-generated CHANGE (or other) activity for a write that already holds the store lock.  Writes no audit.
	private Activity logActivity(ActivityKind kind, String subject, String actor, long accountId, Long contactId, Long dealId) {
		var a = new Activity().setId(nextActivityId.incrementAndGet()).setKind(kind).setSubject(subject).setAt(clock.instant()).setActor(actor)
			.setAccountId(accountId).setContactId(contactId).setDealId(dealId);
		putActivity(a);
		return a;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Indexes
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the lines that name a pet.
	 *
	 * @param petId The pet ID.
	 * @return An unmodifiable list; empty if there are none.
	 */
	public List<DealLine> linesByPet(long petId) {
		return idxGet(linesByPetIdx, petId);
	}

	/**
	 * Returns the contacts of an account.
	 *
	 * @param accountId The account ID.
	 * @return An unmodifiable list; empty if there are none.
	 */
	public List<Contact> contactsByAccount(long accountId) {
		return idxGet(contactsByAccountIdx, accountId);
	}

	/**
	 * Returns the deals of an account.
	 *
	 * @param accountId The account ID.
	 * @return An unmodifiable list; empty if there are none.
	 */
	public List<Deal> dealsByAccount(long accountId) {
		return idxGet(dealsByAccountIdx, accountId);
	}

	/**
	 * Returns the deals that name a contact.
	 *
	 * @param contactId The contact ID.
	 * @return An unmodifiable list; empty if there are none.
	 */
	public List<Deal> dealsByContact(long contactId) {
		return idxGet(dealsByContactIdx, contactId);
	}

	/**
	 * Returns the activities of an account.
	 *
	 * @param accountId The account ID.
	 * @return An unmodifiable list, oldest first; empty if there are none.
	 */
	public List<Activity> activitiesByAccount(long accountId) {
		return idxGet(activitiesByAccountIdx, accountId);
	}

	/**
	 * Returns the activities that name a contact.
	 *
	 * @param contactId The contact ID.
	 * @return An unmodifiable list, oldest first; empty if there are none.
	 */
	public List<Activity> activitiesByContact(long contactId) {
		return idxGet(activitiesByContactIdx, contactId);
	}

	/**
	 * Returns the activities that name a deal.
	 *
	 * @param dealId The deal ID.
	 * @return An unmodifiable list, oldest first; empty if there are none.
	 */
	public List<Activity> activitiesByDeal(long dealId) {
		return idxGet(activitiesByDealIdx, dealId);
	}

	private static <V> void idxAdd(Map<Long,List<V>> index, long key, V value) {
		index.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(value);
	}

	private static <V> void idxRemove(Map<Long,List<V>> index, long key, V value) {
		var list = index.get(key);
		if (list != null)
			list.removeIf(x -> x == value);
	}

	private static <V> List<V> idxGet(Map<Long,List<V>> index, long key) {
		var list = index.get(key);
		return list == null ? List.of() : List.copyOf(list);
	}

	// The put/drop helpers are the only code that touches an entity map and its indexes, so the two stay in step.

	private void putContact(Contact c) {
		var old = contacts.put(c.getId(), c);
		if (old != null)
			idxRemove(contactsByAccountIdx, old.getAccountId(), old);
		idxAdd(contactsByAccountIdx, c.getAccountId(), c);
	}

	private void dropContact(Contact c) {
		contacts.remove(c.getId());
		idxRemove(contactsByAccountIdx, c.getAccountId(), c);
	}

	private void putDeal(Deal d) {
		var old = deals.put(d.getId(), d);
		if (old != null) {
			idxRemove(dealsByAccountIdx, old.getAccountId(), old);
			idxRemove(dealsByContactIdx, old.getContactId(), old);
		}
		idxAdd(dealsByAccountIdx, d.getAccountId(), d);
		idxAdd(dealsByContactIdx, d.getContactId(), d);
	}

	private void dropDeal(Deal d) {
		deals.remove(d.getId());
		idxRemove(dealsByAccountIdx, d.getAccountId(), d);
		idxRemove(dealsByContactIdx, d.getContactId(), d);
	}

	private void putLine(DealLine line) {
		var old = lines.put(line.getId(), line);
		if (old != null) {
			idxRemove(linesByDealIdx, old.getDealId(), old);
			idxRemove(linesByPetIdx, old.getPetId(), old);
		}
		idxAdd(linesByDealIdx, line.getDealId(), line);
		idxAdd(linesByPetIdx, line.getPetId(), line);
	}

	private void dropLine(DealLine line) {
		lines.remove(line.getId());
		idxRemove(linesByDealIdx, line.getDealId(), line);
		idxRemove(linesByPetIdx, line.getPetId(), line);
	}

	private void putActivity(Activity a) {
		var old = activities.put(a.getId(), a);
		if (old != null)
			unindexActivity(old);
		idxAdd(activitiesByAccountIdx, a.getAccountId(), a);
		if (a.getContactId() != null)
			idxAdd(activitiesByContactIdx, a.getContactId(), a);
		if (a.getDealId() != null)
			idxAdd(activitiesByDealIdx, a.getDealId(), a);
		touch(a);
	}

	private void dropActivity(Activity a) {
		activities.remove(a.getId());
		unindexActivity(a);
	}

	private void unindexActivity(Activity a) {
		idxRemove(activitiesByAccountIdx, a.getAccountId(), a);
		if (a.getContactId() != null)
			idxRemove(activitiesByContactIdx, a.getContactId(), a);
		if (a.getDealId() != null)
			idxRemove(activitiesByDealIdx, a.getDealId(), a);
	}

	// An activity stamps its account's last-activity time, and for a call, email or meeting its contact's last-contacted time.
	private void touch(Activity a) {
		var at = a.getAt();
		if (at == null)
			return;
		var account = accounts.get(a.getAccountId());
		if (account != null && (account.getLastActivityAt() == null || at.isAfter(account.getLastActivityAt())))
			account.setLastActivityAt(at);
		var kind = a.getKind();
		if (a.getContactId() != null && (kind == ActivityKind.CALL || kind == ActivityKind.EMAIL || kind == ActivityKind.MEETING)) {
			var contact = contacts.get(a.getContactId());
			if (contact != null && (contact.getLastContactedAt() == null || at.isAfter(contact.getLastContactedAt())))
				contact.setLastContactedAt(at);
		}
	}

	private Pet requirePet(long id) {
		var p = pets.get(id);
		if (p == null)
			throw new PetstoreNotFoundException("Pet not found: id=" + id);
		return p;
	}

	private Account requireAccount(long id) {
		var a = accounts.get(id);
		if (a == null)
			throw new PetstoreNotFoundException("Account not found: id=" + id);
		return a;
	}

	private Contact requireContact(long id) {
		var c = contacts.get(id);
		if (c == null)
			throw new PetstoreNotFoundException("Contact not found: id=" + id);
		return c;
	}

	private Deal requireDeal(long id) {
		var d = deals.get(id);
		if (d == null)
			throw new PetstoreNotFoundException("Deal not found: id=" + id);
		return d;
	}

	private static <T> boolean differs(T current, T next) {
		return next != null && ! eq(current, next);
	}

	private static String count(int n, String noun) {
		return n + " " + noun + (n == 1 ? "" : "s");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Audit
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the audit trail.
	 *
	 * @return An immutable snapshot, oldest first.  Never <jk>null</jk>.
	 */
	public List<AuditEntry> getAudit() {
		return List.copyOf(audit);
	}

	/**
	 * Appends an audit entry stamped with this store's clock.
	 *
	 * <p>
	 * Public so console operations that are not plain CRUD (restock, apply/discard pending changes) are audited too.
	 *
	 * @param actor Who did it.
	 * @param entity The entity kind.
	 * @param entityId The entity id.
	 * @param action The action.
	 * @param detail A short detail, or <jk>null</jk>.
	 * @return The new entry.
	 */
	public AuditEntry recordAudit(String actor, String entity, String entityId, String action, String detail) {
		// Id assignment and append are one step so the trail stays in id order under concurrent writes.
		synchronized (audit) {
			var e = new AuditEntry().setId(nextAuditId.incrementAndGet()).setAt(clock.instant())
				.setActor(actor).setEntity(entity).setEntityId(entityId).setAction(action).setDetail(detail);
			audit.add(e);
			return e;
		}
	}

	/**
	 * Returns the staging area for console inline edits (pet detail to Pending changes).
	 *
	 * @return The pending-changes staging area.  Never <jk>null</jk>.
	 */
	public PendingChanges pendingChanges() {
		return pendingChanges;
	}

	/**
	 * Bulk-loads rows with their ids preserved, writing no audit and checking no rules.  Used by {@code PetstoreSeed}.
	 *
	 * <p>
	 * Id counters advance past the highest loaded id, so later creates never collide.  Derived values (line totals,
	 * pet names on lines, deal amounts, line counts, pending approvals and probabilities) are recomputed from the
	 * loaded rows.
	 *
	 * @param newPets Pets to add or replace.
	 * @param newAccounts Accounts to add or replace.
	 * @param newContacts Contacts to add or replace.
	 * @param newDeals Deals to add or replace.
	 * @param newLines Deal lines to add or replace.
	 * @param newActivities Activities to add or replace.
	 * @param newAudit Audit rows to append, in order.
	 */
	public synchronized void load(Collection<Pet> newPets, Collection<Account> newAccounts, Collection<Contact> newContacts, Collection<Deal> newDeals,
		Collection<DealLine> newLines, Collection<Activity> newActivities, Collection<AuditEntry> newAudit) {
		loadRows(newPets, newAccounts, newContacts, newDeals, newLines, newActivities, newAudit);
	}

	private void loadRows(Collection<Pet> newPets, Collection<Account> newAccounts, Collection<Contact> newContacts, Collection<Deal> newDeals,
		Collection<DealLine> newLines, Collection<Activity> newActivities, Collection<AuditEntry> newAudit) {
		for (var p : newPets) {
			pets.put(p.getId(), p);
			nextPetId.accumulateAndGet(p.getId(), Math::max);
		}
		for (var a : sortedById(newAccounts, Account::getId)) {
			accounts.put(a.getId(), a);
			nextAccountId.accumulateAndGet(a.getId(), Math::max);
		}
		for (var c : sortedById(newContacts, Contact::getId)) {
			putContact(c);
			nextContactId.accumulateAndGet(c.getId(), Math::max);
		}
		for (var d : sortedById(newDeals, Deal::getId)) {
			if (d.getStage() == null)
				d.setStage(DealStage.LEAD);
			putDeal(d);
			nextDealId.accumulateAndGet(d.getId(), Math::max);
		}
		for (var line : sortedById(newLines, DealLine::getId)) {
			putLine(line);
			nextLineId.accumulateAndGet(line.getId(), Math::max);
		}
		for (var a : sortedById(newActivities, Activity::getId)) {
			putActivity(a);
			nextActivityId.accumulateAndGet(a.getId(), Math::max);
		}
		lines.values().forEach(this::refreshLine);
		deals.values().forEach(this::recompute);
		synchronized (audit) {
			for (var a : newAudit) {
				audit.add(a);
				nextAuditId.accumulateAndGet(a.getId(), Math::max);
			}
		}
	}

	private static <T> List<T> sortedById(Collection<T> rows, ToLongFunction<T> id) {
		var sorted = new ArrayList<>(rows);
		sorted.sort(Comparator.comparingLong(id));
		return sorted;
	}

	//------------------------------------------------------------------------------------------------------------------
	// BeanQuery views
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Opens a query session over a snapshot of the pets.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>try</jk> (<jk>var</jk> <jv>s</jv> = <jv>store</jv>.queryPets()) {
	 * 		<jk>return</jk> DataTablesQuery.<jsm>run</jsm>(<jv>req</jv>, <jv>s</jv>);
	 * 	}
	 * </p>
	 *
	 * @return A new session; close it.
	 */
	public InMemoryBeanQuerySession<Pet> queryPets() { return PET_QUERY.getSession(getPets()); }

	/** @return A new session over a snapshot of the accounts; close it. */
	public InMemoryBeanQuerySession<Account> queryAccounts() { return ACCOUNT_QUERY.getSession(getAccounts()); }

	/** @return A new session over a snapshot of the contacts; close it. */
	public InMemoryBeanQuerySession<Contact> queryContacts() { return CONTACT_QUERY.getSession(getContacts()); }

	/** @return A new session over a snapshot of the deals; close it. */
	public InMemoryBeanQuerySession<Deal> queryDeals() { return DEAL_QUERY.getSession(getDeals()); }

	/** @return A new session over a snapshot of the deal lines; close it. */
	public InMemoryBeanQuerySession<DealLine> queryDealLines() { return DEAL_LINE_QUERY.getSession(getDealLines()); }

	/** @return A new session over a snapshot of the activities; close it. */
	public InMemoryBeanQuerySession<Activity> queryActivities() { return ACTIVITY_QUERY.getSession(getActivities()); }

	/** @return A new session over a snapshot of the audit trail; close it. */
	public InMemoryBeanQuerySession<AuditEntry> queryAudit() { return AUDIT_QUERY.getSession(getAudit()); }

	/** @return A new session over a snapshot of the staged changes; close it. */
	public InMemoryBeanQuerySession<PendingChange> queryPendingChanges() { return CHANGE_QUERY.getSession(pendingChanges.list()); }
}
