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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.awt.image.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

import org.apache.juneau.commons.inject.Bean;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.dto.Contact;
import org.apache.juneau.petstore.marshall.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.servlet.*;

/**
 * Petstore CRUD REST resource: pets plus the pet-supply CRM (deals with their lines, contacts, accounts and activities).
 *
 * <p>
 * Deployment-agnostic.  Mounted by both {@code juneau-petstore-jetty} and {@code juneau-petstore-springboot} via
 * the {@code @Rest(children=...)} of their root router.
 *
 * <p>
 * Endpoints:
 * <ul>
 * 	<li>{@code GET    /pets}                — list pets
 * 	<li>{@code GET    /pets/{id}}           — get pet
 * 	<li>{@code POST   /pets}                — create pet
 * 	<li>{@code PUT    /pets/{id}}           — update pet
 * 	<li>{@code DELETE /pets/{id}}           — delete pet
 * 	<li>{@code GET    /pets/{id}/photo}     — get pet photo
 * 	<li>{@code PUT    /pets/{id}/photo}     — upload pet photo
 * 	<li>{@code GET|POST /deals}, {@code GET|PUT|DELETE /deals/{id}} — deals (a read embeds the lines)
 * 	<li>{@code PUT    /deals/{id}/stage?stage=&lostReason=}, {@code PUT /deals/{id}/owner?owner=} — move or reassign a deal
 * 	<li>{@code GET|POST /deals/{id}/lines}, {@code PUT|DELETE /deals/{id}/lines/{lineId}} — deal lines
 * 	<li>{@code PUT    /deals/{id}/lines/{lineId}/approve} — approve a line's discount (manager)
 * 	<li>{@code GET|POST /contacts}, {@code GET|PUT|DELETE /contacts/{id}} — contacts
 * 	<li>{@code GET|POST /accounts}, {@code GET|PUT|DELETE /accounts/{id}} — accounts (writes need the manager role)
 * 	<li>{@code GET|POST /activities}, {@code GET /activities/{id}}, {@code PUT /activities/{id}/done} — activities
 * </ul>
 *
 * <h2 class='topic'>Roles</h2>
 * <p>
 * The API checks roles only when a bearer token is present (see {@link StubBearerTokenValidator}).  A request with an
 * unknown token is always a 401.  A request without a token acts as a manager, with the actor <js>"anonymous"</js>,
 * unless {@code petstore.secure} is on, in which case every write is a 401.  A rep may write only the deals and
 * contacts they own, a viewer may not write, and deleting, reassigning, approving a discount and any account write
 * need the manager role.  A rule violation is a 409, and a missing record is a 404.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauPetstore">juneau-petstore</a>
 * </ul>
 */
@Rest(
	path="/petstore",
	title="Petstore",
	description="Apache Juneau petstore sample resource.",
	management=ManagementLevel.DELEGATE_NAME,
	swagger=@Swagger(
		tags={
			@Tag(name="pet", description="Everything about your pets"),
			@Tag(name="deal", description="Sales deals, their lines and discount approval"),
			@Tag(name="contact", description="People at the accounts"),
			@Tag(name="account", description="Businesses that buy pets and supplies"),
			@Tag(name="activity", description="Calls, emails, meetings, notes and tasks")
		}
	)
)
@SuppressWarnings({
	"java:S110", // Inheritance depth acceptable for example/demo code
	"java:S2654" // synchronized guards the lazy standalone fallback, and run() wraps a void store call in a Runnable so errors map to HTTP status in one place.
})
public class PetStoreResource extends BasicRestServlet {

	private static final long serialVersionUID = 1L;

	/**
	 * The shared store, injected from the parent's bean store (the runner registers one seeded {@code PetStore}).
	 * When this resource is mounted standalone (unit tests), {@link #store()} falls back to a classic-rows store.
	 */
	@SuppressWarnings({
		"java:S2226" // the field is set by the framework's @Bean injection after construction, so it cannot be final.
	})
	@Bean
	private transient PetStore store;

	private synchronized PetStore store() {
		if (store == null)
			store = new PetStore();
		return store;
	}

	/** In-memory photo bytes, keyed by pet ID.  Not seeded from JSON — populated only via {@link #putPetPhoto}. */
	private final transient Map<Long,BufferedImage> photos = new ConcurrentHashMap<>();

	//------------------------------------------------------------------------------------------------------------------
	// Pets
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists all pets.
	 *
	 * @return All pets.
	 */
	@RestGet(path="/pets", swagger=@OpSwagger(tags="pet"))
	public Collection<Pet> getPets() {
		return store().getPets();
	}

	/**
	 * Retrieves a pet by ID.
	 *
	 * @param id The pet ID.
	 * @return The pet.
	 * @throws NotFound If no pet with the given ID exists.
	 */
	@RestGet(path="/pets/{id}", swagger=@OpSwagger(tags="pet"))
	public Pet getPet(@Path("id") long id) {
		var pet = store().getPet(id);
		if (pet == null)
			throw new NotFound("Pet not found: id=%s", id);
		return pet;
	}

	/**
	 * Creates a new pet.
	 *
	 * @param pet The pet to create.
	 * @return The created pet (with assigned ID).
	 */
	@RestPost(path="/pets", swagger=@OpSwagger(tags="pet"))
	public Pet createPet(@Content Pet pet) {
		return store().createPet(pet);
	}

	/**
	 * Updates an existing pet.
	 *
	 * @param id The pet ID.
	 * @param pet The replacement pet body.
	 * @return The updated pet.
	 * @throws NotFound If no pet with the given ID exists.
	 */
	@RestPut(path="/pets/{id}", swagger=@OpSwagger(tags="pet"))
	public Pet updatePet(@Path("id") long id, @Content Pet pet) {
		pet.setId(id);
		try {
			return store().updatePet(pet);
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Deletes a pet by ID.
	 *
	 * @param id The pet ID.
	 * @throws NotFound If no pet with the given ID exists.
	 * @throws Conflict If a deal still has a line for the pet.
	 */
	@RestDelete(path="/pets/{id}", swagger=@OpSwagger(tags="pet"))
	public void deletePet(@Path("id") long id) {
		if (store().isPetOnDeals(id))
			throw new Conflict("Pet %s is on a deal; remove it from the deal first", id);
		try {
			store().deletePet(id);
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Retrieves the uploaded photo for a pet.
	 *
	 * @param id The pet ID.
	 * @return The photo image.
	 * @throws NotFound If no pet with the given ID exists, or no photo has been uploaded for it.
	 */
	@RestGet(path="/pets/{id}/photo", serializers=PetPhotoSerializer.class, swagger=@OpSwagger(tags="pet"))
	public BufferedImage getPetPhoto(@Path("id") long id) {
		if (store().getPet(id) == null)
			throw new NotFound("Pet not found: id=%s", id);
		var image = photos.get(id);
		if (image == null)
			throw new NotFound("No photo uploaded for pet: id=%s", id);
		return image;
	}

	/**
	 * Uploads a photo for a pet.
	 *
	 * <p>
	 * On success, also updates the pet's {@link Pet#getPhoto() photo} field to point back at this endpoint.
	 *
	 * @param id The pet ID.
	 * @param image The photo image.
	 * @return OK.
	 * @throws NotFound If no pet with the given ID exists.
	 */
	@RestPut(path="/pets/{id}/photo", parsers=PetPhotoParser.class, swagger=@OpSwagger(tags="pet"))
	public Ok putPetPhoto(@Path("id") long id, @Content BufferedImage image) {
		var pet = store().getPet(id);
		if (pet == null)
			throw new NotFound("Pet not found: id=%s", id);
		photos.put(id, image);
		pet.setPhoto("/petstore/pets/" + id + "/photo");
		return Ok.INSTANCE;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Deals
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists all deals.
	 *
	 * @return All deals, without their lines.
	 */
	@RestGet(path="/deals", swagger=@OpSwagger(tags="deal"))
	public Collection<Deal> getDeals() {
		return store().getDeals();
	}

	/**
	 * Retrieves a deal, with its lines.
	 *
	 * @param id The deal ID.
	 * @return The deal.
	 * @throws NotFound If no deal with the given ID exists.
	 */
	@RestGet(path="/deals/{id}", swagger=@OpSwagger(tags="deal"))
	public DealWithLines getDeal(@Path("id") long id) {
		return withLines(requireDeal(id));
	}

	/**
	 * Creates a deal in stage {@code LEAD}, with optional first lines.
	 *
	 * <p>
	 * Any amount, stage or other derived value in the body is ignored.  A blank owner becomes the caller.
	 *
	 * @param req The request.
	 * @param body The deal, with an optional {@code lines} array of {@code petId}, {@code quantity} and optionally
	 * 	{@code unitPrice} and {@code discountPct}.
	 * @return The created deal, with its lines.
	 * @throws NotFound If the account, contact or a pet does not exist.
	 * @throws Conflict If a rule is violated.
	 */
	@RestPost(path="/deals", swagger=@OpSwagger(tags="deal"))
	public DealWithLines createDeal(RestRequest req, @Content DealWithLines body) {
		var actor = actor(req);
		var owner = ib(body.getOwner()) ? actor : body.getOwner();
		ConsoleWrites.requireEdit(req, owner);
		var deal = new Deal().setAccountId(body.getAccountId()).setContactId(body.getContactId()).setName(body.getName())
			.setExpectedClose(body.getExpectedClose()).setPriority(body.isPriority()).setOwner(owner);
		var lines = body.getLines().stream().map(l -> new DealLine().setPetId(l.getPetId()).setQuantity(l.getQuantity())
			.setUnitPrice(l.getUnitPrice()).setDiscountPct(l.getDiscountPct())).toList();
		return withLines(call(() -> store().createDeal(deal, lines, actor, isManager(req))));
	}

	/**
	 * Updates a deal's name, contact, expected close date and priority.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param body The new values.
	 * @return The updated deal, with its lines.
	 * @throws NotFound If the deal or the new contact does not exist.
	 */
	@RestPut(path="/deals/{id}", swagger=@OpSwagger(tags="deal"))
	public DealWithLines updateDeal(RestRequest req, @Path("id") long id, @Content Deal body) {
		var d = requireDeal(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		return withLines(call(() -> store().updateDeal(id, body, actor(req))));
	}

	/**
	 * Deletes a deal with its lines and activities.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @throws NotFound If the deal does not exist.
	 */
	@RestDelete(path="/deals/{id}", swagger=@OpSwagger(tags="deal"))
	public void deleteDeal(RestRequest req, @Path("id") long id) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		run(() -> store().deleteDeal(id, actor(req)));
	}

	/**
	 * Moves a deal to a stage.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param stage The target stage.
	 * @param lostReason The reason, required for {@code LOST}.
	 * @return The deal, with its lines.
	 * @throws NotFound If the deal does not exist.
	 * @throws Conflict If the move is refused, for example because stock is short or a discount awaits approval.
	 */
	@RestPut(path="/deals/{id}/stage", swagger=@OpSwagger(tags="deal"))
	public DealWithLines setStage(RestRequest req, @Path("id") long id, @Query("stage") DealStage stage, @Query("lostReason") String lostReason) {
		if (stage == null)
			throw new BadRequest("Query parameter 'stage' is required");
		var d = requireDeal(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		return withLines(call(() -> store().setStage(id, stage, lostReason, actor(req))));
	}

	/**
	 * Changes the owner of a deal.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param owner The new owner.
	 * @return The deal, with its lines.
	 * @throws NotFound If the deal does not exist.
	 * @throws Conflict If the owner is blank.
	 */
	@RestPut(path="/deals/{id}/owner", swagger=@OpSwagger(tags="deal"))
	public DealWithLines setOwner(RestRequest req, @Path("id") long id, @Query("owner") String owner) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		return withLines(call(() -> store().reassignDeal(id, owner, actor(req))));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Deal lines
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists the lines of a deal.
	 *
	 * @param id The deal ID.
	 * @return The lines, in the order they were added.
	 * @throws NotFound If the deal does not exist.
	 */
	@RestGet(path="/deals/{id}/lines", swagger=@OpSwagger(tags="deal"))
	public List<DealLine> getLines(@Path("id") long id) {
		requireDeal(id);
		return store().linesByDeal(id);
	}

	/**
	 * Adds a line to an open deal.
	 *
	 * <p>
	 * Only the pet, quantity, unit price and discount in the body are used.  A unit price of 0 means the pet's price.
	 * A discount above 15 percent awaits approval unless a manager adds the line.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param line The line.
	 * @return The new line.
	 * @throws NotFound If the deal or pet does not exist.
	 * @throws Conflict If a rule is violated.
	 */
	@RestPost(path="/deals/{id}/lines", swagger=@OpSwagger(tags="deal"))
	public DealLine addLine(RestRequest req, @Path("id") long id, @Content DealLine line) {
		var d = requireDeal(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		return call(() -> store().addLine(id, line.getPetId(), line.getQuantity(), unset(line.getUnitPrice()), line.getDiscountPct(), actor(req), isManager(req)));
	}

	/**
	 * Changes a line of an open deal.
	 *
	 * <p>
	 * A quantity or unit price of 0 leaves the stored value as it is.  The discount is always taken from the body, so
	 * send the line's current discount to keep it.  Resending the current price and discount is not a change, so a
	 * quantity-only edit keeps a discount approval.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param lineId The line ID.
	 * @param line The new values.
	 * @return The line.
	 * @throws NotFound If the deal does not exist, or the line does not exist on that deal.
	 * @throws Conflict If a rule is violated.
	 */
	@RestPut(path="/deals/{id}/lines/{lineId}", swagger=@OpSwagger(tags="deal"))
	public DealLine updateLine(RestRequest req, @Path("id") long id, @Path("lineId") long lineId, @Content DealLine line) {
		var d = requireDeal(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		return call(() -> store().updateLine(id, lineId, line.getQuantity() == 0 ? null : line.getQuantity(), unset(line.getUnitPrice()), line.getDiscountPct(), actor(req), isManager(req)));
	}

	/**
	 * Removes a line from an open deal.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param lineId The line ID.
	 * @throws NotFound If the deal does not exist, or the line does not exist on that deal.
	 * @throws Conflict If the deal is closed, or the line is the last one of a deal past {@code LEAD}.
	 */
	@RestDelete(path="/deals/{id}/lines/{lineId}", swagger=@OpSwagger(tags="deal"))
	public void removeLine(RestRequest req, @Path("id") long id, @Path("lineId") long lineId) {
		var d = requireDeal(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		run(() -> store().removeLine(id, lineId, actor(req)));
	}

	/**
	 * Approves the discount on a line.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The deal ID.
	 * @param lineId The line ID.
	 * @return The line.
	 * @throws NotFound If the deal does not exist, or the line does not exist on that deal.
	 * @throws Conflict If the deal is closed, or the line has no discount awaiting approval.
	 */
	@RestPut(path="/deals/{id}/lines/{lineId}/approve", swagger=@OpSwagger(tags="deal"))
	public DealLine approveDiscount(RestRequest req, @Path("id") long id, @Path("lineId") long lineId) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		return call(() -> store().approveDiscount(id, lineId, actor(req)));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Contacts
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists all contacts.
	 *
	 * @return All contacts.
	 */
	@RestGet(path="/contacts", swagger=@OpSwagger(tags="contact"))
	public Collection<Contact> getContacts() {
		return store().getContacts();
	}

	/**
	 * Retrieves a contact.
	 *
	 * @param id The contact ID.
	 * @return The contact.
	 * @throws NotFound If no contact with the given ID exists.
	 */
	@RestGet(path="/contacts/{id}", swagger=@OpSwagger(tags="contact"))
	public Contact getContact(@Path("id") long id) {
		var c = store().getContact(id);
		if (c == null)
			throw new NotFound("Contact not found: id=%s", id);
		return c;
	}

	/**
	 * Creates a contact.  A blank owner becomes the caller.
	 *
	 * @param req The request.
	 * @param contact The contact.
	 * @return The created contact.
	 * @throws NotFound If the account does not exist.
	 */
	@RestPost(path="/contacts", swagger=@OpSwagger(tags="contact"))
	public Contact createContact(RestRequest req, @Content Contact contact) {
		var actor = actor(req);
		if (ib(contact.getOwner()))
			contact.setOwner(actor);
		ConsoleWrites.requireEdit(req, contact.getOwner());
		return call(() -> store().createContact(contact, actor));
	}

	/**
	 * Updates a contact.  Changing its owner needs the manager role.
	 *
	 * @param req The request.
	 * @param id The contact ID.
	 * @param patch The new values.
	 * @return The contact.
	 * @throws NotFound If the contact, or the account it moves to, does not exist.
	 */
	@RestPut(path="/contacts/{id}", swagger=@OpSwagger(tags="contact"))
	public Contact updateContact(RestRequest req, @Path("id") long id, @Content Contact patch) {
		var c = getContact(id);
		ConsoleWrites.requireEdit(req, c.getOwner());
		if (! ib(patch.getOwner()) && ! eq(patch.getOwner(), c.getOwner()))
			ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		return call(() -> store().updateContact(id, patch, actor(req)));
	}

	/**
	 * Deletes a contact and its activities.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The contact ID.
	 * @throws NotFound If the contact does not exist.
	 * @throws Conflict If the contact still has deals.
	 */
	@RestDelete(path="/contacts/{id}", swagger=@OpSwagger(tags="contact"))
	public void deleteContact(RestRequest req, @Path("id") long id) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		run(() -> store().deleteContact(id, actor(req)));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Accounts
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists all accounts.
	 *
	 * @return All accounts.
	 */
	@RestGet(path="/accounts", swagger=@OpSwagger(tags="account"))
	public Collection<Account> getAccounts() {
		return store().getAccounts();
	}

	/**
	 * Retrieves an account.
	 *
	 * @param id The account ID.
	 * @return The account.
	 * @throws NotFound If no account with the given ID exists.
	 */
	@RestGet(path="/accounts/{id}", swagger=@OpSwagger(tags="account"))
	public Account getAccount(@Path("id") long id) {
		var a = store().getAccount(id);
		if (a == null)
			throw new NotFound("Account not found: id=%s", id);
		return a;
	}

	/**
	 * Creates an account.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param account The account.
	 * @return The created account.
	 * @throws Conflict If the name is blank.
	 */
	@RestPost(path="/accounts", swagger=@OpSwagger(tags="account"))
	public Account createAccount(RestRequest req, @Content Account account) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		return call(() -> store().createAccount(account, actor(req)));
	}

	/**
	 * Updates an account.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The account ID.
	 * @param patch The new values.
	 * @return The account.
	 * @throws NotFound If the account does not exist.
	 */
	@RestPut(path="/accounts/{id}", swagger=@OpSwagger(tags="account"))
	public Account updateAccount(RestRequest req, @Path("id") long id, @Content Account patch) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		return call(() -> store().updateAccount(id, patch, actor(req)));
	}

	/**
	 * Deletes an account.  Needs the manager role.
	 *
	 * @param req The request.
	 * @param id The account ID.
	 * @throws NotFound If the account does not exist.
	 * @throws Conflict If the account still has contacts or deals.
	 */
	@RestDelete(path="/accounts/{id}", swagger=@OpSwagger(tags="account"))
	public void deleteAccount(RestRequest req, @Path("id") long id) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		run(() -> store().deleteAccount(id, actor(req)));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Activities
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Lists all activities.
	 *
	 * @return All activities.
	 */
	@RestGet(path="/activities", swagger=@OpSwagger(tags="activity"))
	public Collection<Activity> getActivities() {
		return store().getActivities();
	}

	/**
	 * Retrieves an activity.
	 *
	 * @param id The activity ID.
	 * @return The activity.
	 * @throws NotFound If no activity with the given ID exists.
	 */
	@RestGet(path="/activities/{id}", swagger=@OpSwagger(tags="activity"))
	public Activity getActivity(@Path("id") long id) {
		return store().getActivities().stream().filter(a -> a.getId() == id).findFirst().orElseThrow(() -> new NotFound("Activity not found: id=%s", id));
	}

	/**
	 * Adds an activity.  The caller is recorded as its actor.  Viewers may not write.
	 *
	 * @param req The request.
	 * @param activity The activity.
	 * @return The stored activity.
	 * @throws NotFound If the account, contact or deal does not exist.
	 * @throws Conflict If the subject is blank.
	 */
	@RestPost(path="/activities", swagger=@OpSwagger(tags="activity"))
	public Activity addActivity(RestRequest req, @Content Activity activity) {
		var actor = actor(req);
		ConsoleWrites.requireEdit(req, actor);
		return call(() -> store().addActivity(activity, actor));
	}

	/**
	 * Marks a task done.  Viewers may not write.
	 *
	 * @param req The request.
	 * @param id The activity ID.
	 * @return The activity.
	 * @throws NotFound If the activity does not exist.
	 * @throws Conflict If the activity is not a task.
	 */
	@RestPut(path="/activities/{id}/done", swagger=@OpSwagger(tags="activity"))
	public Activity completeTask(RestRequest req, @Path("id") long id) {
		var actor = actor(req);
		ConsoleWrites.requireEdit(req, actor);
		return call(() -> store().completeTask(id, actor));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Helpers
	//------------------------------------------------------------------------------------------------------------------

	// The write gate and audit actor: the bare user, or "anonymous" without a token.  A 401 when the gate is on and the token is missing or unknown.
	private static String actor(RestRequest req) {
		return ConsoleWrites.author(ConsoleWrites.actor(req));
	}

	private static boolean isManager(RestRequest req) {
		return PetstoreRoles.isManager(ConsoleWrites.roles(req));
	}

	// A unit price of 0 on the wire means not set.
	private static Double unset(double unitPrice) {
		return unitPrice == 0 ? null : unitPrice;
	}

	private Deal requireDeal(long id) {
		var d = store().getDeal(id);
		if (d == null)
			throw new NotFound("Deal not found: id=%s", id);
		return d;
	}

	private DealWithLines withLines(Deal d) {
		return DealWithLines.of(d, store().linesByDeal(d.getId()));
	}

	// The one place the service's rule violations become HTTP errors, so no endpoint forgets one.
	private static <T> T call(Supplier<T> action) {
		try {
			return action.get();
		} catch (PetstoreNotFoundException e) {
			throw new NotFound("%s", e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict("%s", e.getMessage());
		}
	}

	private static void run(Runnable action) {
		call(() -> {
			action.run();
			return null;
		});
	}
}
