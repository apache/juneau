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
package org.apache.juneau.petstore.console.contacts;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.dto.Contact;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.view.*;

/**
 * The Contacts page: a cached table the browser keeps a private copy of, the live-row frames a write publishes, the deals
 * and activity feeds behind the contact row detail, and the rep-own create, replace and delete.
 *
 * <p>
 * A read-only viewer gets every row with the email address and phone number masked (see {@link ContactView}), on the
 * cached copy, the query endpoint and the live-row frames alike.  A live-row frame is published once per kind of
 * subscriber (see {@link RowAudiences}), so each one gets the row it would get from {@code /rows}: real values and the
 * edit flag for the people who may see and edit them, masked values for everyone else.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// The full set a viewer's cached copy is built from.</jc>
 * 	<ja>@RestGet</ja>(path=<js>"/rows"</js>)
 * 	<jk>public</jk> List&lt;ContactView&gt; rows(RestRequest <jv>req</jv>) {
 * 		<jk>return</jk> views(<jv>req</jv>);
 * 	}
 * </p>
 */
@Rest(path="/contacts", title="Contacts")
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"java:S1192" // Route paths and field names repeat as inline literals by design.
})
public class ContactsRest extends PetstoreConsolePage implements RowDetailMixin, BusEventsMixin {

	private static final long serialVersionUID = 1L;

	/** The topic that carries live row frames to the Contacts table. */
	public static final String ROWS_TOPIC = ContactsPageBuilders.ROWS_TOPIC;

	/** The query context over the contact rows the table shows. */
	private static final InMemoryBeanQueryContext<ContactView> VIEW_QUERY = InMemoryBeanQueryContext.create(ContactView.class).build();

	@SuppressWarnings({
		"resource" // The bus lives as long as the application; nothing closes it before the JVM exits.
	})
	// The console's own boundary already guards every /console path, so any caller that reaches the bus may read contact rows.
	private static final ServerBus BUS = ServerBus.create(BusPolicy.create().anyCaller().principal(ConsoleWrites::principalOf).downstream(ROWS_TOPIC, false).build());

	private static final RowFrames ROWS = RowFrames.create(BUS, ROWS_TOPIC);

	/** What a browser that missed some live frames catches up from; each upsert is logged once per audience kind. */
	private static final ChangeLog CHANGES = ChangeLog.create().maxAge(Duration.ofMinutes(30)).build();

	@Override
	@SuppressWarnings({
		"java:S2384" // The shared application bus is returned by design; the mixin serves sessions on it.
	})
	public ServerBus serverBus() {
		return BUS;
	}

	@SuppressWarnings({
		"java:S1948" // Servlets are nominally Serializable, but these REST resources are never serialized.
	})
	private final RowDetail contactDetail = RowDetails.contact(this::lookup, this::store, Labels.root());

	@Override
	public Collection<RowDetail> rowDetails() {
		return List.of(contactDetail);
	}

	private Contact lookup(String id) {
		try {
			return store().getContact(Long.parseLong(id));
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return null;
		}
	}

	/**
	 * The Contacts page.
	 *
	 * @param req The request.
	 * @return The page.
	 */
	@RestGet(path="/")
	public View page(RestRequest req) {
		return twin(req, ContactsPageBuilders.contacts(ConsoleWrites.roles(req), ConsoleWrites.currentUser(req), labels(req)));
	}

	/** Publishes the contact's current row, each subscriber getting the row it would get from {@code /rows}. */
	private void publish(Contact c) {
		var account = accountName(c.getAccountId());
		RowAudiences.upsert(ROWS, CHANGES, String.valueOf(c.getId()), c.getOwner(), (roles, user) -> ContactView.of(c, account, roles, user).frame());
	}

	private String accountName(long accountId) {
		var a = store().getAccount(accountId);
		return a == null ? "" : a.getName();
	}

	private List<ContactView> views(RestRequest req) {
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		return store().getContacts().stream().sorted(Comparator.comparingLong(Contact::getId))
			.map(c -> ContactView.of(c, accountName(c.getAccountId()), roles, user)).toList();
	}

	/**
	 * Every contact the caller may see, as the rows the cached table holds.
	 *
	 * @param req The request (viewer roles).
	 * @return The rows, by id.
	 */
	@RestGet(path="/rows")
	public List<ContactView> rows(RestRequest req) {
		return views(req);
	}

	/**
	 * Server-mode DataTables query over all contacts, the fallback for a browser that does not cache the table.
	 *
	 * @param req The request (viewer roles).
	 * @param query The DataTables request.
	 * @return One page of contact rows, or a 200 {@code error} envelope for a malformed search expression.
	 * @throws BadRequest If a filter uses {@code $me} and nobody is signed in.
	 */
	@RestPost(path="/query")
	public DataTablesResults<ContactView> query(RestRequest req, @Content DataTablesRequest query) {
		ConsoleWrites.resolveViewer(query, req);
		try (var s = VIEW_QUERY.getSession(views(req))) {
			return DataTablesQuery.run(query, s);
		} catch (BeanQuerySyntaxException e) {
			// DataTablesQuery maps a bad expression to HTTP 400 by default; the table wants a 200 error envelope it can show.
			return DataTablesResults.error(query.getDraw(), e.getMessage());
		}
	}

	@SuppressWarnings({
		"resource" // The session is closed by CachedRows (ownSession) when each call ends.
	})
	private CachedRows cached(RestRequest req) {
		var roles = ConsoleWrites.roles(req);
		var tag = String.valueOf(ConsoleWrites.currentUser(req)) + '|' + roles;
		return CachedRows.of(VIEW_QUERY.getSession(views(req)), ContactsPageBuilders.contactsTable(roles, labels(req))).ownSession().scope(p -> tag)
			.principal(ConsoleWrites::principalOf).changes(CHANGES);
	}

	/**
	 * What the browser would download to cache the table: the row count, an estimated size, a scope and an epoch.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @return The summary.
	 */
	@RestGet(path="/cache/head")
	public Map<String,Object> cacheHead(RestRequest req, RestResponse res) {
		return cached(req).head(req, res);
	}

	/**
	 * Every row the caller may see, one JSON object per line.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @return {@code null} once the stream is written.
	 * @throws IOException On a write failure.
	 */
	@RestGet(path="/cache/snapshot")
	public Object cacheSnapshot(RestRequest req, RestResponse res) throws IOException {
		return cached(req).snapshot(req, res);
	}

	/**
	 * The changes after a watermark, each row as the caller would get it from {@code /rows}.  A watermark from before a
	 * restart, or older than the change log keeps, answers too old and the browser reloads the table.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @return {@code null} once the stream is written.
	 * @throws IOException On a write failure.
	 */
	@RestGet(path="/cache/since")
	public Object cacheSince(RestRequest req, RestResponse res) throws IOException {
		return cached(req).since(req, res);
	}

	/**
	 * The Deals tab of the contact row detail.
	 *
	 * @param contactId The contact id.
	 * @return The contact's deals, by id.
	 * @throws NotFound If {@code contactId} is missing or names no contact.
	 */
	@RestGet(path="/deals/rows")
	public List<Deal> scopedDealRows(@Query("contactId") Long contactId) {
		return dealRows(requireScope(contactId));
	}

	/**
	 * @param id The contact id.
	 * @return The contact's deals, by id.
	 * @throws NotFound If the contact does not exist.
	 */
	@RestGet(path="/{id}/deals/rows")
	public List<Deal> dealRows(@Path("id") long id) {
		require(id);
		return store().dealsByContact(id).stream().sorted(Comparator.comparingLong(Deal::getId)).toList();
	}

	/**
	 * One page of the contact's activity timeline, newest first.
	 *
	 * @param req The request; the repeated {@code kind} parameter filters the kinds.
	 * @param id The contact id.
	 * @param before The exclusive cursor: the {@code at} of the last entry of the previous page.
	 * @param limit The page size.
	 * @return The page.
	 * @throws NotFound If the contact does not exist.
	 * @throws BadRequest If the cursor is malformed.
	 */
	@RestGet(path="/{id}/activities/timeline")
	public TimelinePage activityTimeline(RestRequest req, @Path("id") long id, @Query("before") String before, @Query("limit") Integer limit) {
		require(id);
		return ActivityTimeline.feed(req, store().activitiesByContact(id), ActivityTimeline.Scope.CONTACT, store(), labels(req), before, limit);
	}

	/**
	 * The add/edit dialog form.  It carries the stored email address and phone number, so only a caller who may edit
	 * the contact may open it.
	 *
	 * @param req The request (the default owner of a new contact).
	 * @param id The contact to edit, or <jk>null</jk> to add.
	 * @return The modal.
	 * @throws NotFound If {@code id} names no contact.
	 * @throws Forbidden If the caller may not edit the contact, or may not add one.
	 */
	@RestGet(path="/form")
	public ModalDef form(RestRequest req, @Query("id") Long id) {
		var user = ConsoleWrites.currentUser(req);
		var c = id == null ? new Contact().setStatus(ContactStatus.ACTIVE).setOwner(user) : require(id);
		ConsoleWrites.requireEdit(req, id == null ? user : c.getOwner());
		var l = labels(req);
		var status = FormDef.Input.of("status", l.text("petstore.contacts.field.status"), "select");
		for (var v : ContactStatus.values())
			status.option(v.name(), v.name().charAt(0) + v.name().substring(1).toLowerCase());
		status.value(c.getStatus().name());
		var primary = FormDef.Input.of("primary", l.text("petstore.contacts.field.primary"), "checkbox");
		if (c.isPrimary())
			primary.value("true");
		var account = FormDef.Input.of("accountId", l.text("petstore.contacts.field.account"), "lookup")
			.lookupUrl("/console/accounts/lookup").help(l.text("petstore.contacts.field.account.placeholder")).required();
		if (id != null)
			account.value(String.valueOf(c.getAccountId())).valueLabel(accountName(c.getAccountId()));
		var form = FormDef.create()
			.field(account)
			.field(FormDef.Input.of("firstName", l.text("petstore.contacts.field.firstName"), "text").required().value(c.getFirstName()))
			.field(FormDef.Input.of("lastName", l.text("petstore.contacts.field.lastName"), "text").required().value(c.getLastName()))
			.field(FormDef.Input.of("title", l.text("petstore.contacts.field.title"), "text").value(c.getTitle()))
			.field(FormDef.Input.of("email", l.text("petstore.contacts.field.email"), "text").value(c.getEmail()))
			.field(FormDef.Input.of("phone", l.text("petstore.contacts.field.phone"), "text").value(c.getPhone()))
			.field(FormDef.Input.of("owner", l.text("petstore.contacts.field.owner"), "text").value(c.getOwner()))
			.field(status)
			.field(primary);
		return ModalDef.create(id == null ? l.text("petstore.contacts.dialog.add") : f(l.text("petstore.contacts.dialog.edit"), c.getFirstName(), c.getLastName())).form(form);
	}

	/**
	 * Creates a contact.  A rep or a manager may; a manager may name any owner, a rep only itself.
	 *
	 * @param req The request (role check, audit actor).
	 * @param body The new contact, either as the plain contact or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored row.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller may not own the contact.
	 * @throws BadRequest On a missing name, a bad account id or status, or an invalid body.
	 * @throws NotFound If the account does not exist.
	 */
	@RestPost(path="/")
	public ActionResult create(RestRequest req, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var fields = fields(body);
		var c = toContact(fields);
		if (c.getAccountId() == 0)
			throw new BadRequest("Account id is required");
		if (ib(c.getFirstName()) || ib(c.getLastName()))
			throw new BadRequest("First and last name are required");
		if (ib(c.getOwner()))
			c.setOwner(ConsoleWrites.author(actor));
		ConsoleWrites.requireEdit(req, c.getOwner());
		try {
			var stored = store().createContact(c, actor);
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Added '%s %s'", stored.getFirstName(), stored.getLastName()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Replaces a contact.  A manager, or the rep who owns it.  A field left out of the body keeps its value.
	 *
	 * @param req The request.
	 * @param id The contact id.
	 * @param body The new state, either as the plain contact or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored row.
	 * @throws Forbidden If the caller may not edit the contact, or move it to another owner.
	 * @throws NotFound If the contact, or the account it moves to, does not exist.
	 * @throws BadRequest On a bad account id or status.
	 */
	@RestPut(path="/{id}")
	public ActionResult update(RestRequest req, @Path("id") long id, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var old = require(id);
		ConsoleWrites.requireEdit(req, old.getOwner());
		var fields = fields(body);
		var patch = toContact(fields);
		if (! fields.containsKey("primary"))
			patch.setPrimary(old.isPrimary());
		if (! ib(patch.getOwner()) && neq(patch.getOwner(), old.getOwner()))
			ConsoleWrites.requireEdit(req, patch.getOwner());
		try {
			var stored = store().updateContact(id, patch, actor);
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Saved '%s %s'", stored.getFirstName(), stored.getLastName()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Deletes a contact and its activities.  A manager, or the rep who owns it.
	 *
	 * @param req The request.
	 * @param id The contact id.
	 * @return The result toast.
	 * @throws Forbidden If the caller may not edit the contact.
	 * @throws NotFound If the contact does not exist.
	 * @throws Conflict If the contact still has deals.
	 */
	@RestDelete(path="/{id}")
	public ActionResult delete(RestRequest req, @Path("id") long id) {
		var actor = ConsoleWrites.actor(req);
		var c = require(id);
		ConsoleWrites.requireEdit(req, c.getOwner());
		try {
			store().deleteContact(id, actor);
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
		ROWS.remove(String.valueOf(id));
		CHANGES.remove(String.valueOf(id));
		return ActionResult.success(null).message(f("Deleted '%s %s'", c.getFirstName(), c.getLastName()));
	}

	private ContactView view(RestRequest req, Contact c) {
		return ContactView.of(c, accountName(c.getAccountId()), ConsoleWrites.roles(req), ConsoleWrites.currentUser(req));
	}

	private long requireScope(Long contactId) {
		if (contactId == null)
			throw new NotFound("Missing contact");
		return require(contactId).getId();
	}

	/**
	 * @param id The contact id.
	 * @return The live contact.
	 * @throws NotFound If it does not exist.
	 */
	protected Contact require(long id) {
		var c = store().getContact(id);
		if (c == null)
			throw new NotFound("Unknown contact '%s'", id);
		return c;
	}

	/** Unwraps the dialog envelope ({@code fields}) if present; otherwise the body is the contact itself. */
	private static JsonMap fields(JsonMap body) {
		if (body == null)
			throw new BadRequest("Missing contact body");
		JsonMap fields;
		try {
			fields = body.getMap("fields");
		} catch (Exception e) {
			throw new BadRequest("Invalid contact fields: '%s'", e.getMessage());
		}
		if (fields == null && body.get("fields") != null)
			throw new BadRequest("Invalid contact fields: '%s'", body.get("fields"));
		return fields != null ? fields : body;
	}

	/** Reads the contact fields a dialog or an API client sends; a field left out stays unset. */
	private static Contact toContact(JsonMap f) {
		var c = new Contact().setFirstName(text(f, "firstName")).setLastName(text(f, "lastName")).setTitle(text(f, "title"))
			.setEmail(text(f, "email")).setPhone(text(f, "phone")).setOwner(text(f, "owner")).setPrimary(eq("true", text(f, "primary")) || eq("on", text(f, "primary")));
		var account = text(f, "accountId");
		if (! ib(account)) {
			try {
				c.setAccountId(Long.parseLong(account.trim()));
			} catch (NumberFormatException e) {
				throw new BadRequest("Invalid account id '%s'", account);
			}
		}
		var status = text(f, "status");
		if (! ib(status)) {
			try {
				c.setStatus(ContactStatus.valueOf(status.trim().toUpperCase(Locale.ROOT)));
			} catch (IllegalArgumentException e) {
				throw new BadRequest("Invalid status '%s'", status);
			}
		}
		return c;
	}

	private static String text(JsonMap f, String name) {
		var v = f.get(name);
		return v == null ? null : String.valueOf(v);
	}
}
