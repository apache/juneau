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
package org.apache.juneau.petstore.console.accounts;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.views.ConsoleDsl.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.commons.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.dto.Contact;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;

/**
 * The Accounts page: a server-mode table over BeanQuery, the contacts, deals and activity feeds behind the account row
 * detail, and the manager-only create, replace and delete.
 *
 * <p>
 * The page is builder-only.  Each row carries {@code canEdit}, true only for a manager.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// The feed behind the Deals tab of one account row.</jc>
 * 	<ja>@RestGet</ja>(path=<js>"/deals/rows"</js>)
 * 	<jk>public</jk> List&lt;Deal&gt; dealRows(<ja>@Query</ja>(<js>"accountId"</js>) Long <jv>accountId</jv>) {
 * 		<jk>return</jk> store().dealsByAccount(<jv>accountId</jv>);
 * 	}
 * </p>
 */
@Rest(path="/accounts", title="Accounts")
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"java:S1192" // Wire-format keys repeat across the account endpoints.
})
public class AccountsRest extends PetstoreConsolePage implements RowDetailMixin {

	private static final long serialVersionUID = 1L;

	/** The query context over the account rows the table shows. */
	private static final InMemoryBeanQueryContext<Deal> DEAL_QUERY = InMemoryBeanQueryContext.create(Deal.class).build();
	private static final InMemoryBeanQueryContext<AccountView> VIEW_QUERY = InMemoryBeanQueryContext.create(AccountView.class).build();

	/** One contact row of the Contacts tab: no email address or phone number, whatever the viewer's role. */
	public record AccountContact(long id, String name, String title, boolean primary, String owner, ContactStatus status, Instant lastContactedAt) {}

	@SuppressWarnings({
		"java:S1948" // Servlets are nominally Serializable, but these REST resources are never serialized.
	})
	private final RowDetail accountDetail = RowDetails.account(this::lookup, this::store, Labels.root());

	/**
	 * The Accounts page.
	 *
	 * @param req The request.
	 * @return The page.
	 */
	@RestGet(path="/")
	public View page(RestRequest req) {
		return twin(req, AccountsPageBuilders.accounts(ConsoleWrites.roles(req), labels(req)));
	}

	@Override
	public Collection<RowDetail> rowDetails() {
		return List.of(accountDetail);
	}

	private Account lookup(String id) {
		try {
			return store().getAccount(Long.parseLong(id));
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Server-mode DataTables query over all accounts.
	 *
	 * @param req The request (viewer roles).
	 * @param query The DataTables request.
	 * @return One page of account rows, or a 200 {@code error} envelope for a malformed search expression.
	 */
	@RestPost(path="/query")
	public DataTablesResults<AccountView> query(RestRequest req, @Content DataTablesRequest query) {
		var canEdit = PetstoreRoles.isManager(ConsoleWrites.roles(req));
		var rows = store().getAccounts().stream().map(a -> AccountView.of(a, canEdit)).toList();
		try (var s = VIEW_QUERY.getSession(rows)) {
			return DataTablesQuery.run(query, s);
		} catch (BeanQuerySyntaxException e) {
			// DataTablesQuery maps a bad expression to HTTP 400 by default; the table wants a 200 error envelope it can show.
			return DataTablesResults.error(query.getDraw(), e.getMessage());
		}
	}

	/**
	 * The Contacts tab of the account row detail.
	 *
	 * @param accountId The account id.
	 * @return The account's contacts, by id.
	 * @throws NotFound If {@code accountId} is missing or names no account.
	 */
	@RestGet(path="/contacts/rows")
	public List<AccountContact> scopedContactRows(@Query("accountId") Long accountId) {
		return contactRows(requireScope(accountId));
	}

	/**
	 * The Deals tab of the account row detail.
	 *
	 * @param accountId The account id.
	 * @param stage An optional stage filter expression, for example {@code $not($in(WON,LOST))}; blank keeps every deal.
	 * @return The account's deals, by id.
	 * @throws NotFound If {@code accountId} is missing or names no account.
	 * @throws BadRequest If {@code stage} is not a valid filter expression.
	 */
	@RestGet(path="/deals/rows")
	public List<Deal> scopedDealRows(@Query("accountId") Long accountId, @Query("stage") @Schema(aev=true) String stage) {
		var rows = dealRows(requireScope(accountId));
		if (ib(stage))
			return rows;
		try (var s = DEAL_QUERY.getSession(rows)) {
			return s.find(BeanQuery.create().search("stage", stage).build()).rows();
		} catch (BeanQuerySyntaxException e) {
			throw new BadRequest(e.getMessage());
		}
	}

	/**
	 * @param id The account id.
	 * @return The account's contacts, by id.
	 * @throws NotFound If the account does not exist.
	 */
	@RestGet(path="/{id}/contacts/rows")
	public List<AccountContact> contactRows(@Path("id") long id) {
		require(id);
		return store().contactsByAccount(id).stream().sorted(Comparator.comparingLong(Contact::getId))
			.map(c -> new AccountContact(c.getId(), c.getFirstName() + " " + c.getLastName(), c.getTitle(), c.isPrimary(), c.getOwner(), c.getStatus(), c.getLastContactedAt())).toList();
	}

	/**
	 * @param id The account id.
	 * @return The account's deals, by id.
	 * @throws NotFound If the account does not exist.
	 */
	@RestGet(path="/{id}/deals/rows")
	public List<Deal> dealRows(@Path("id") long id) {
		require(id);
		return store().dealsByAccount(id).stream().sorted(Comparator.comparingLong(Deal::getId)).toList();
	}

	/**
	 * One page of the account's activity timeline, newest first.
	 *
	 * @param req The request; the repeated {@code kind} parameter filters the kinds.
	 * @param id The account id.
	 * @param before The exclusive cursor: the {@code at} of the last entry of the previous page.
	 * @param limit The page size.
	 * @return The page.
	 * @throws NotFound If the account does not exist.
	 * @throws BadRequest If the cursor is malformed.
	 */
	@RestGet(path="/{id}/activities/timeline")
	public TimelinePage activityTimeline(RestRequest req, @Path("id") long id, @Query("before") String before, @Query("limit") Integer limit) {
		require(id);
		return ActivityTimeline.feed(req, store().activitiesByAccount(id), ActivityTimeline.Scope.ACCOUNT, store(), labels(req), before, limit);
	}

	/**
	 * The account search behind the Contacts form's account lookup.
	 *
	 * <p>
	 * Matches the name by case-insensitive substring, and the id as well when {@code q} is all digits.  Hits are sorted by
	 * name.  Any caller who can read accounts may search, the same as {@code /query}.
	 *
	 * @param q The search text; blank returns nothing.
	 * @param limit The most hits to return, clamped to 1..50; 20 when absent.
	 * @return The hits, each carrying the account id as its value, the name as its label (the id when the account has no name), and the industry and city as its detail.
	 */
	@RestGet(path="/lookup")
	public List<LookupHit> lookup(@Query("q") @Schema(aev=true) String q, @Query("limit") Integer limit) {
		if (ib(q))
			return List.of();
		var text = q.trim();
		var needle = text.toLowerCase(Locale.ROOT);
		var digits = text.chars().allMatch(Character::isDigit);
		var max = Math.max(1, Math.min(50, limit == null ? 20 : limit));
		return store().getAccounts().stream()
			.filter(a -> (a.getName() != null && a.getName().toLowerCase(Locale.ROOT).contains(needle)) || (digits && String.valueOf(a.getId()).equals(text)))
			.sorted(Comparator.comparing((Account a) -> a.getName() == null ? "" : a.getName(), String.CASE_INSENSITIVE_ORDER).thenComparingLong(Account::getId))
			.limit(max)
			.map(a -> LookupHit.of(String.valueOf(a.getId()), ib(a.getName()) ? String.valueOf(a.getId()) : a.getName()).withDetail(detail(a)))
			.toList();
	}

	private static String detail(Account a) {
		var parts = new ArrayList<String>();
		if (a.getIndustry() != null)
			parts.add(a.getIndustry().name().charAt(0) + a.getIndustry().name().substring(1).toLowerCase().replace('_', ' '));
		if (! ib(a.getCity()))
			parts.add(a.getCity());
		return parts.isEmpty() ? null : String.join(", ", parts);
	}

	/**
	 * The add/edit dialog form.
	 *
	 * @param req The request (the default owner of a new account).
	 * @param id The account to edit, or <jk>null</jk> to add.
	 * @return The modal.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If {@code id} names no account.
	 */
	@RestGet(path="/form")
	public ModalDef form(RestRequest req, @Query("id") Long id) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var a = id == null ? new Account().setTier(AccountTier.BRONZE).setStatus(AccountStatus.PROSPECT).setOwner(ConsoleWrites.currentUser(req)) : require(id);
		var form = formDef()
			.field(formInput("name", "Name", "text").required().value(a.getName()))
			.field(select("industry", "Industry", AccountIndustry.values(), a.getIndustry(), true))
			.field(select("tier", "Tier", AccountTier.values(), a.getTier(), false))
			.field(formInput("city", "City", "text").value(a.getCity()))
			.field(formInput("region", "Region", "text").value(a.getRegion()))
			.field(formInput("owner", "Owner", "text").value(a.getOwner()))
			.field(select("status", "Status", AccountStatus.values(), a.getStatus(), false))
			.field(formInput("annualRevenue", "Annual revenue (USD)", "text").value(id == null ? "" : String.valueOf(a.getAnnualRevenue())));
		return modalDef(id == null ? labels(req).text("petstore.accounts.dialog.add") : f(labels(req).text("petstore.accounts.dialog.edit"), a.getName())).form(form);
	}

	private static FormDef.Input select(String name, String label, Enum<?>[] values, Enum<?> current, boolean required) {
		var in = formInput(name, label, "select");
		if (required)
			in.required();
		for (var v : values)
			in.option(v.name(), v.name().charAt(0) + v.name().substring(1).toLowerCase().replace('_', ' '));
		if (current != null)
			in.value(current.name());
		return in;
	}

	/**
	 * Creates an account.  Manager only.
	 *
	 * @param req The request (role check, audit actor).
	 * @param body The new account, either as the plain account or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored account.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws BadRequest On a blank name or an invalid body.
	 */
	@RestPost(path="/")
	public ActionResult create(RestRequest req, @Content JsonMap body) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var actor = ConsoleWrites.actor(req);
		var a = toAccount(body);
		if (a.getTier() == null)
			a.setTier(AccountTier.BRONZE);
		if (a.getStatus() == null)
			a.setStatus(AccountStatus.PROSPECT);
		if ((a.getOwner() == null || a.getOwner().isBlank()))
			a.setOwner(ConsoleWrites.author(actor));
		var stored = store().createAccount(a, actor);
		return ActionResult.success(AccountView.of(stored, true)).message(f("Added '%s'", stored.getName()));
	}

	/**
	 * Replaces an account.  Manager only.  A field left out of the body keeps its value.
	 *
	 * @param req The request.
	 * @param id The account id.
	 * @param body The new state, either as the plain account or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored account.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If the account does not exist.
	 */
	@RestPut(path="/{id}")
	public ActionResult update(RestRequest req, @Path("id") long id, @Content JsonMap body) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var actor = ConsoleWrites.actor(req);
		var old = require(id);
		var patch = toAccount(body);
		var src = body.getMap("fields") != null ? body.getMap("fields") : body;
		if (blank(src.get("annualRevenue")))
			patch.setAnnualRevenue(old.getAnnualRevenue());
		if (blank(src.get("owner")))
			patch.setOwner(old.getOwner());
		try {
			var stored = store().updateAccount(id, patch, actor);
			return ActionResult.success(AccountView.of(stored, true)).message(f("Saved '%s'", stored.getName()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Deletes an account.  Manager only.
	 *
	 * @param req The request.
	 * @param id The account id.
	 * @return The result toast.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If the account does not exist.
	 * @throws Conflict If the account still has contacts or deals.
	 */
	@RestDelete(path="/{id}")
	public ActionResult delete(RestRequest req, @Path("id") long id) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var actor = ConsoleWrites.actor(req);
		var a = require(id);
		try {
			store().deleteAccount(id, actor);
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
		return ActionResult.success(null).message(f("Deleted '%s'", a.getName()));
	}

	private long requireScope(Long accountId) {
		if (accountId == null)
			throw new NotFound("Missing account");
		return require(accountId).getId();
	}

	/**
	 * @param id The account id.
	 * @return The live account.
	 * @throws NotFound If it does not exist.
	 */
	protected Account require(long id) {
		var a = store().getAccount(id);
		if (a == null)
			throw new NotFound("Unknown account '%s'", id);
		return a;
	}

	/** Whether a dialog value is absent or blank. */
	private static boolean blank(Object value) {
		return value == null || value.toString().isBlank();
	}

	/** Unwraps the dialog envelope ({@code fields}) if present; otherwise the body is the account itself. */
	private static Account toAccount(JsonMap body) {
		var fields = body.getMap("fields");
		var src = fields != null ? new JsonMap(fields) : body;
		if (blank(src.get("annualRevenue")))
			src.remove("annualRevenue");
		try {
			var a = Json.to(Json.of(src), Account.class);
			if ((a.getName() == null || a.getName().isBlank()))
				throw new BadRequest("Name must not be blank");
			if (Double.isNaN(a.getAnnualRevenue()) || Double.isInfinite(a.getAnnualRevenue()) || a.getAnnualRevenue() < 0)
				throw new BadRequest("Annual revenue '%s' must be a non-negative number", a.getAnnualRevenue());
			return a;
		} catch (ParseException e) {
			throw new BadRequest("Invalid account: '%s'", e.getMessage());
		}
	}
}
