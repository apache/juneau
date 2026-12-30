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
package org.apache.juneau.petstore.console.deals;

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.views.ConsoleDsl.*;

import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.Schema;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.dto.Contact;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.view.*;

/**
 * The Deals page and its endpoints: the server-mode query over the deal rows, the export, the new-deal dialog, the
 * stage moves, the single and bulk reassignments, the live-row frames a write publishes, and the pages of one deal.
 *
 * <p>
 * A stage move goes through the store, which refuses a deal that cannot be won (lines still awaiting discount approval,
 * or not enough stock) and a loss with no reason.  A bulk move or reassignment runs once per idempotency key (a retry gets the first answer) and is all-or-nothing: if the store refuses
 * any deal, no deal changes and the answer is a 409 that names the refused ids.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// Move many deals to a stage; the dialog's choice arrives in the request's fields.</jc>
 * 	<ja>@RestPost</ja>(path=<js>"/bulk/stage"</js>)
 * 	<jk>public</jk> BulkResult bulkStage(RestRequest <jv>req</jv>, <ja>@Content</ja> BulkRequest <jv>body</jv>) { ... }
 * </p>
 */
@Rest(path="/deals", title="Deals")
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"java:S1192" // Route paths and field names repeat as inline literals by design.
})
public class DealsRest extends PetstoreConsolePage implements RowDetailMixin, BusEventsMixin, AsyncJobsMixin {

	private static final long serialVersionUID = 1L;

	/** The topic that carries live row frames to the Deals table. */
	public static final String ROWS_TOPIC = DealsPageBuilders.ROWS_TOPIC;

	/**
	 * Test hook: when set, the export applies it to the table spec (for example to lower the row limit or the size
	 * above which an export runs as a background job).
	 */
	public static final AtomicReference<UnaryOperator<TableSpec>> EXPORT_SPEC_HOOK = new AtomicReference<>();

	/** The query context over the deal rows the table shows. */
	private static final InMemoryBeanQueryContext<DealView> VIEW_QUERY = InMemoryBeanQueryContext.create(DealView.class).build();

	/** The footer totals the Deals table declares, computed over the rows the filter keeps. */
	private static final DataTablesAggregates TOTALS = DealsPageBuilders.dealsTable(List.of(), Labels.root()).aggregateEngine().build();

	/** The open stages, in pipeline order. */
	private static final List<DealStage> OPEN_STAGES = List.of(DealStage.LEAD, DealStage.QUALIFIED, DealStage.PROPOSAL, DealStage.NEGOTIATION);

	@SuppressWarnings({
		"resource" // The bus lives as long as the application; nothing closes it before the JVM exits.
	})
	// The console's own boundary already guards every /console path, so any caller that reaches the bus may read deal rows.
	private static final ServerBus BUS = ServerBus.create(busPolicy().anyCaller().principal(ConsoleWrites::principalOf).downstream(ROWS_TOPIC, false).build());

	private static final RowFrames ROWS = rowFrames(BUS, ROWS_TOPIC);

	private final transient AtomicReference<AsyncJobRegistry> jobs = new AtomicReference<>();

	private final transient ExportLimiter exportLimiter = new ExportLimiter();

	@SuppressWarnings({
		"java:S1948" // Servlets are nominally Serializable, but these REST resources are never serialized.
	})
	private final RowDetail dealDetail = RowDetails.deal(this::lookup, this::store, List.of(), Labels.root());

	@Override
	@SuppressWarnings({
		"java:S2384" // The shared application bus is returned by design; the mixin serves sessions on it.
	})
	public ServerBus serverBus() {
		return BUS;
	}

	@Override
	public Collection<RowDetail> rowDetails() {
		return List.of(dealDetail);
	}

	private Deal lookup(String id) {
		try {
			return store().getDeal(Long.parseLong(id));
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			return null;
		}
	}

	/**
	 * The Deals page.
	 *
	 * @param req The request.
	 * @return The page.
	 */
	@RestGet(path="/")
	public View page(RestRequest req) {
		return twin(req, DealsPageBuilders.deals(ConsoleWrites.roles(req), ConsoleWrites.currentUser(req), labels(req)));
	}

	// ------------------------------------------------------------------------------------------------------------
	// Board
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * The Deals board: the same deals as the table, one card per deal in a column per stage and a row per owner.
	 *
	 * @param req The request.
	 * @return The page.
	 */
	@RestGet(path="/board")
	public View board(RestRequest req) {
		return twin(req, DealsPageBuilders.board(ConsoleWrites.roles(req), ConsoleWrites.currentUser(req), labels(req)));
	}

	/**
	 * The grid the board draws: columns, swimlanes and cells with counts and totals, every card as the caller may see it.
	 *
	 * @param req The request (viewer roles).
	 * @param swimlane {@code owner} (the default) or {@code none}.
	 * @param preset One of {@link BoardData#PRESETS}; the default is {@code all}.
	 * @param laneLimit The most cards one cell returns; the default is {@link BoardCardType#DEFAULT_LANE_LIMIT}.
	 * @param swimlaneLimit The most owners drawn before the rest fold into one row; the default is {@link BoardCardType#DEFAULT_SWIMLANE_LIMIT}.
	 * @return {@code {lanes, swimlanes, cells}}.
	 * @throws BadRequest If the swimlane, preset or a limit is not recognized, or {@code mine} is asked for with nobody signed in.
	 * @throws Forbidden If {@code needs-approval} is asked for by someone who is not a manager.
	 */
	@RestGet(path="/board/data")
	public JsonMap boardData(RestRequest req, @Query("swimlane") @Schema(aev=true) String swimlane, @Query("preset") @Schema(aev=true) String preset,
			@Query("laneLimit") @Schema(aev=true) String laneLimit, @Query("swimlaneLimit") @Schema(aev=true) String swimlaneLimit) {
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		var manager = PetstoreRoles.isManager(roles);
		var keep = BoardData.preset(preset, manager, user);
		var options = BoardData.Options.of(swimlane, limit(laneLimit, BoardCardType.DEFAULT_LANE_LIMIT), limit(swimlaneLimit, BoardCardType.DEFAULT_SWIMLANE_LIMIT),
			manager, manager || roles.contains(PetstoreRoles.REP), user);
		var rows = views(req, null, null, null).stream().filter(keep).toList();
		return BoardData.build(rows, options, labels(req));
	}

	private static int limit(String value, int dflt) {
		if (ib(value))
			return dflt;
		try {
			return Integer.parseInt(value.trim());
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw new BadRequest("A limit must be a whole number, not '%s'", value);
		}
	}

	/**
	 * The board's script: the {@code board} card class.
	 *
	 * @param res The response.
	 * @throws IOException If the bundled script can't be read.
	 */
	@RestGet(path="/board/petstore-board.js")
	public void boardScript(RestResponse res) throws IOException {
		asset(res, "petstore-board.js", "text/javascript;charset=utf-8");
	}

	/**
	 * The board's style sheet.
	 *
	 * @param res The response.
	 * @throws IOException If the bundled style sheet can't be read.
	 */
	@RestGet(path="/board/petstore-board.css")
	public void boardStyle(RestResponse res) throws IOException {
		asset(res, "petstore-board.css", "text/css;charset=utf-8");
	}

	@SuppressWarnings("resource") // The response writer is owned by the servlet container.
	private static void asset(RestResponse res, String name, String contentType) throws IOException {
		try (var in = DealsRest.class.getResourceAsStream(name)) {
			if (in == null)
				throw new IllegalStateException("Missing classpath resource '" + name + "' beside " + DealsRest.class.getName());
			res.setContentType(contentType);
			res.getWriter().write(new String(in.readAllBytes(), UTF_8));
		}
	}

	// ------------------------------------------------------------------------------------------------------------
	// Rows, query and export
	// ------------------------------------------------------------------------------------------------------------

	private String accountName(long accountId) {
		var a = store().getAccount(accountId);
		return a == null ? "" : a.getName();
	}

	private String contactName(long contactId) {
		var c = store().getContact(contactId);
		return c == null ? "" : c.getFirstName() + " " + c.getLastName();
	}

	private DealView view(Deal d, List<String> roles, String user) {
		return DealView.of(d, accountName(d.getAccountId()), contactName(d.getContactId()), roles, user);
	}

	private DealView view(RestRequest req, Deal d) {
		return view(d, ConsoleWrites.roles(req), ConsoleWrites.currentUser(req));
	}

	private List<DealView> views(RestRequest req, String day, String start, String end) {
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		var wanted = parseDay(day);
		var from = parseDay(start);
		var to = parseDay(end);
		return store().getDeals().stream()
			.filter(d -> wanted == null || eq(wanted, d.getExpectedClose()))
			.filter(d -> from == null && to == null || inWindow(d.getExpectedClose(), from, to))
			.sorted(Comparator.comparingLong(Deal::getId))
			.map(d -> view(d, roles, user)).toList();
	}

	/** A day is {@code yyyy-mm-dd}, or an ISO date-time whose calendar date counts; blank or malformed is ignored. */
	private static LocalDate parseDay(String value) {
		if (ib(value))
			return null;
		var v = value.trim();
		try {
			return v.length() <= 10 ? LocalDate.parse(v) : OffsetDateTime.parse(v).toLocalDate();
		} catch (@SuppressWarnings("unused") DateTimeParseException e) {
			return null;
		}
	}

	private static boolean inWindow(LocalDate day, LocalDate from, LocalDate to) {
		return day != null && (from == null || ! day.isBefore(from)) && (to == null || ! day.isAfter(to));
	}

	/** Names the pre-filter, so cached totals are never shared between two day or window choices. */
	private static String scope(String day, String start, String end) {
		var sb = new StringBuilder();
		for (var v : new String[] { day, start, end })
			sb.append(v == null ? "~" : v.length() + ":" + v).append(';');
		return sb.toString();
	}

	/**
	 * Server-mode DataTables query over all deals.
	 *
	 * <p>
	 * The optional {@code day} query parameter ({@code yyyy-mm-dd}) narrows the deals to those expected to close that
	 * day, and {@code start} and {@code end} (the {@code window} URL-state directive's defaults) to those expected to
	 * close between them, both days included; either bound may be given alone.  A blank or malformed value is ignored.
	 * These combine with each other and with the request's own column filters.
	 *
	 * @param req The request (viewer roles).
	 * @param query The DataTables request.
	 * @param day The day to keep, or {@code null}.
	 * @param start The first close day to keep, or {@code null}.
	 * @param end The last close day to keep, or {@code null}.
	 * @return One page of deal rows, or a 200 {@code error} envelope for a malformed search expression.
	 * @throws BadRequest If a filter uses {@code $me} and nobody is signed in.
	 */
	@RestPost(path="/query")
	public DataTablesResults<DealView> query(RestRequest req, @Content DataTablesRequest query, @Query("day") @Schema(aev=true) String day,
			@Query("start") @Schema(aev=true) String start, @Query("end") @Schema(aev=true) String end) {
		ConsoleWrites.resolveViewer(query, req);
		try (var s = VIEW_QUERY.getSession(views(req, day, start, end))) {
			return TOTALS.attachGroups(query, s, TOTALS.attach(query, s, DataTablesQuery.run(query, s), null, scope(day, start, end)));
		} catch (BeanQuerySyntaxException e) {
			// DataTablesQuery maps a bad expression to HTTP 400 by default; the table wants a 200 error envelope it can show.
			return DataTablesResults.error(query.getDraw(), e.getMessage());
		}
	}

	/**
	 * Server-side export of the filtered deals.
	 *
	 * <p>
	 * Pre-filters exactly like {@link #query}, then hands the session to {@link TableExport}; the framework adds column
	 * validation, paging, formatting, limits and the background-job path for large results.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @param body The export envelope.
	 * @param day The day to keep, or {@code null}.
	 * @param start The first close day to keep, or {@code null}.
	 * @param end The last close day to keep, or {@code null}.
	 * @return {@code null} after a synchronous export (the output stream was already obtained, so nothing else is
	 * 	serialized), or the job reference answered 202.
	 * @throws IOException On a write failure.
	 */
	@RestPost(path="/export")
	@SuppressWarnings({
		"resource" // The session is closed by TableExport (ownSession) when the export ends, which may be on a worker thread after this method returns.
	})
	public Object export(RestRequest req, RestResponse res, @Content ExportRequest body, @Query("day") @Schema(aev=true) String day,
			@Query("start") @Schema(aev=true) String start, @Query("end") @Schema(aev=true) String end) throws IOException {
		ConsoleWrites.resolveViewer(body.getRequest(), req);
		var spec = DealsPageBuilders.dealsTable(ConsoleWrites.roles(req), labels(req));
		var hook = EXPORT_SPEC_HOOK.get();
		if (hook != null)
			spec = hook.apply(spec);
		var session = VIEW_QUERY.getSession(views(req, day, start, end));
		return TableExport.of(session, spec)
			.ownSession()
			.store(exportArtifactStore())
			.registry(asyncJobRegistry())
			.limiter(exportLimiter)
			.run(body, req, res);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Forms
	// ------------------------------------------------------------------------------------------------------------

	private static String label(Labels labels, DealStage s) {
		return labels.text("petstore.deals.stage." + s.name().toLowerCase());
	}

	/**
	 * The new-deal dialog: the account, then the contact, then the first line.
	 *
	 * <p>
	 * The optional {@code accountId} narrows the contact choices to that account's contacts.
	 *
	 * @param req The request.
	 * @param accountId The account whose contacts to offer, or <jk>null</jk> for every contact.
	 * @return The modal.
	 * @throws Forbidden If the caller may not add deals.
	 */
	@RestGet(path="/new-form")
	public ModalDef newForm(RestRequest req, @Query("accountId") Long accountId) {
		ConsoleWrites.requireEdit(req, ConsoleWrites.author(ConsoleWrites.actor(req)));
		var account = formInput("accountId", "Account", "select").required();
		store().getAccounts().stream().sorted(Comparator.comparing(Account::getName)).forEach(a -> account.option(String.valueOf(a.getId()), a.getName()));
		if (accountId != null)
			account.value(String.valueOf(accountId));
		var contact = formInput("contactId", "Contact", "select").required();
		store().getContacts().stream().filter(c -> accountId == null || c.getAccountId() == accountId)
			.sorted(Comparator.comparingLong(Contact::getId))
			.forEach(c -> contact.option(String.valueOf(c.getId()), f("%s %s (%s)", c.getFirstName(), c.getLastName(), accountName(c.getAccountId()))));
		var pet = formInput("petId", "Pet", "select");
		store().getPets().stream().sorted(Comparator.comparingLong(Pet::getId)).forEach(p -> pet.option(String.valueOf(p.getId()), p.getName()));
		var form = formDef()
			.section(formSection("account", "Account").field(account))
			.section(formSection("contact", "Contact").field(contact)
				.field(formInput("name", "Deal name", "text").required())
				.field(formInput("expectedClose", "Expected close", "date")))
			.section(formSection("line", "First line").field(pet)
				.field(formInput("quantity", "Quantity", "text").value("1"))
				.field(formInput("unitPrice", "Unit price (blank for the pet's price)", "text")));
		return modalDef(labels(req).text("petstore.deals.dialog.new")).nav(ModalDef.NAV_FOLDER).form(form);
	}

	/**
	 * The edit dialog.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @return The modal.
	 * @throws NotFound If the deal does not exist.
	 * @throws Forbidden If the caller may not edit the deal.
	 */
	@RestGet(path="/{id}/edit-form")
	public ModalDef editForm(RestRequest req, @Path("id") long id) {
		var d = require(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		var contact = formInput("contactId", "Contact", "select").required().value(String.valueOf(d.getContactId()));
		store().contactsByAccount(d.getAccountId()).stream().sorted(Comparator.comparingLong(Contact::getId))
			.forEach(c -> contact.option(String.valueOf(c.getId()), c.getFirstName() + " " + c.getLastName()));
		var priority = formInput("priority", "Priority", "checkbox");
		if (d.isPriority())
			priority.value("true");
		var form = formDef()
			.field(formInput("name", "Deal name", "text").required().value(d.getName()))
			.field(contact)
			.field(formInput("expectedClose", "Expected close", "date").value(d.getExpectedClose() == null ? "" : d.getExpectedClose().toString()))
			.field(priority);
		return modalDef(f(labels(req).text("petstore.deals.dialog.edit"), d.getName())).form(form);
	}

	/**
	 * The stage dialog.  An open deal may move to another open stage, be marked won, or be marked lost with a reason; a
	 * lost deal may be reopened to an open stage.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @return The modal.
	 * @throws NotFound If the deal does not exist.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws Conflict If the deal is won (a won deal's stage no longer changes).
	 */
	@RestGet(path="/{id}/stage-form")
	public ModalDef stageForm(RestRequest req, @Path("id") long id) {
		var d = require(id);
		ConsoleWrites.requireEdit(req, d.getOwner());
		if (d.getStage() == DealStage.WON)
			throw new Conflict("Deal '%s' is won; its stage no longer changes", d.getName());
		var stage = formInput("stage", "Stage", "select").required();
		for (var s : OPEN_STAGES)
			if (s != d.getStage())
				stage.option(s.name(), label(labels(req), s));
		var form = formDef().field(stage);
		if (d.getStage() != DealStage.LOST) {
			stage.option(DealStage.WON.name(), labels(req).text("petstore.deals.stage.markWon"));
			stage.option(DealStage.LOST.name(), labels(req).text("petstore.deals.stage.markLost"));
			form.field(formInput("lostReason", "Reason (when lost)", "text"));
		}
		return modalDef(f(labels(req).text("petstore.deals.dialog.stage"), d.getName())).form(form);
	}

	/**
	 * The bulk reassign dialog.
	 *
	 * @param req The request.
	 * @return The modal.
	 * @throws Forbidden If the caller is not a manager.
	 */
	@RestGet(path="/bulk/owner-form")
	public ModalDef bulkOwnerForm(RestRequest req) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var owner = formInput("owner", "New owner", "select").required();
		PetstoreSeed.OWNERS.forEach(o -> owner.option(o, o));
		return modalDef(labels(req).text("petstore.deals.dialog.reassign")).form(formDef().field(owner));
	}

	/**
	 * The bulk stage dialog.  Won is not offered: a deal is won one at a time, after its lines are approved.
	 *
	 * @param req The request.
	 * @return The modal.
	 * @throws Forbidden If the caller is not a manager.
	 */
	@RestGet(path="/bulk/stage-form")
	public ModalDef bulkStageForm(RestRequest req) {
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var stage = formInput("stage", "Stage", "select").required();
		for (var s : List.of(DealStage.QUALIFIED, DealStage.PROPOSAL, DealStage.NEGOTIATION, DealStage.LOST))
			stage.option(s.name(), label(labels(req), s));
		return modalDef(labels(req).text("petstore.deals.dialog.moveStage")).form(formDef().field(stage).field(formInput("lostReason", "Reason (when lost)", "text")));
	}

	// ------------------------------------------------------------------------------------------------------------
	// Writes
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Creates a deal, with its first line when a pet is given.  A rep or a manager may; the caller owns the new deal.
	 *
	 * @param req The request (role check, audit actor).
	 * @param body The new deal, either as the plain fields or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored row.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller may not add deals.
	 * @throws BadRequest On a missing name, account or contact, a contact of another account, or a bad number or date.
	 * @throws NotFound If the account, the contact or the pet does not exist.
	 * @throws Conflict If a rule is violated, for example a line quantity of 0.
	 */
	@RestPost(path="/")
	public ActionResult create(RestRequest req, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var owner = ConsoleWrites.author(actor);
		ConsoleWrites.requireEdit(req, owner);
		var f = fields(body);
		var d = new Deal().setName(text(f, "name")).setOwner(owner).setAccountId(id(f, "accountId")).setContactId(id(f, "contactId"))
			.setExpectedClose(date(text(f, "expectedClose")));
		if (ib(d.getName()))
			throw new BadRequest("Name is required");
		if (d.getAccountId() == 0)
			throw new BadRequest("Account is required");
		if (d.getContactId() == 0)
			throw new BadRequest("Contact is required");
		var contact = store().getContact(d.getContactId());
		if (contact != null && contact.getAccountId() != d.getAccountId())
			throw new BadRequest("Contact '%s' does not belong to account '%s'", d.getContactId(), d.getAccountId());
		List<DealLine> lines = null;
		var petId = id(f, "petId");
		if (petId != 0) {
			var quantity = id(f, "quantity");
			var line = new DealLine().setPetId(petId).setQuantity((int)(quantity == 0 ? 1 : quantity));
			var price = text(f, "unitPrice");
			if (! ib(price))
				line.setUnitPrice(number("unit price", price));
			lines = List.of(line);
		}
		try {
			var stored = store().createDeal(d, lines, actor, ConsoleWrites.roles(req).contains(PetstoreRoles.MANAGER));
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Added '%s'", stored.getName()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	/**
	 * Edits a deal's name, contact, expected close and priority.  A manager, or the rep who owns it.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @param body The new state, either as the plain fields or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored row.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws NotFound If the deal or the new contact does not exist.
	 * @throws BadRequest On a bad number or date, or a contact of another account.
	 * @throws Conflict If a rule is violated.
	 */
	@RestPut(path="/{id}")
	public ActionResult update(RestRequest req, @Path("id") long id, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var old = require(id);
		ConsoleWrites.requireEdit(req, old.getOwner());
		var f = fields(body);
		var patch = new Deal().setName(text(f, "name")).setContactId(id(f, "contactId")).setExpectedClose(date(text(f, "expectedClose")))
			.setPriority(f.containsKey("priority") ? truthy(text(f, "priority")) : old.isPriority());
		if (! f.containsKey("expectedClose"))
			patch.setExpectedClose(old.getExpectedClose());
		if (patch.getContactId() != 0) {
			var contact = store().getContact(patch.getContactId());
			if (contact != null && contact.getAccountId() != old.getAccountId())
				throw new BadRequest("Contact '%s' does not belong to account '%s'", patch.getContactId(), old.getAccountId());
		}
		try {
			var stored = store().updateDeal(id, patch, actor);
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Saved '%s'", stored.getName()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	/**
	 * Moves a deal to a stage.  A manager, or the rep who owns it.  Moving to lost needs a reason; moving to won needs
	 * every line approved and enough stock; a lost deal may be reopened to an open stage.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @param body {@code {fields:{stage, lostReason}}} or the plain fields.
	 * @return The result toast, carrying the stored row.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws NotFound If the deal does not exist.
	 * @throws BadRequest If the stage is missing or unknown.
	 * @throws Conflict If a rule is violated.
	 */
	@RestPut(path="/{id}/stage")
	public ActionResult stage(RestRequest req, @Path("id") long id, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var old = require(id);
		ConsoleWrites.requireEdit(req, old.getOwner());
		var f = fields(body);
		var target = stageOf(text(f, "stage"));
		try {
			var stored = store().setStage(id, target, text(f, "lostReason"), actor);
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Moved '%s' to %s", stored.getName(), stored.getStage()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	/**
	 * Reassigns a deal to another owner.  Managers only.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @param body {@code {fields:{owner}}} or the plain fields.
	 * @return The result toast, carrying the stored row.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If the deal does not exist.
	 * @throws BadRequest If the owner is missing or unknown.
	 */
	@RestPut(path="/{id}/owner")
	public ActionResult owner(RestRequest req, @Path("id") long id, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		require(id);
		var owner = ownerOf(text(fields(body), "owner"));
		try {
			var stored = store().reassignDeal(id, owner, actor);
			publish(stored);
			return ActionResult.success(view(req, stored)).message(f("Reassigned '%s' to %s", stored.getName(), owner));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	/**
	 * Deletes a deal with its lines.  Managers only.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @return The result toast.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If the deal does not exist.
	 * @throws Conflict If the store refuses the delete.
	 */
	@RestDelete(path="/{id}")
	public ActionResult delete(RestRequest req, @Path("id") long id) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var d = require(id);
		try {
			store().deleteDeal(id, actor);
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
		ROWS.remove(String.valueOf(id));
		return ActionResult.success(null).message(f("Deleted '%s'", d.getName()));
	}

	/**
	 * Reassigns the selected deals to one owner.  Managers only; all or nothing.
	 *
	 * @param req The request.
	 * @param body {@code {ids, fields:{owner}}}.
	 * @return The per-id outcome.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws BadRequest If the ids are missing or not numbers, or the owner is missing or unknown.
	 * @throws Conflict If a deal does not exist or the store refuses the change; no deal changes and the message names the ids.
	 * 	Also if a request with the same key is still running.
	 * @throws UnprocessableEntity If the key was used for a different request.
	 */
	@RestPost(path="/bulk/owner")
	public BulkResult bulkOwner(RestRequest req, @Content BulkRequest body) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var ids = ids(body);
		var owner = ownerOf(bulkField(body, "owner"));
		return bulkOnce(req, "deals/bulk-owner", body, () -> {
			try {
				var stored = store().reassignDeals(ids, owner, actor);
				stored.forEach(this::publish);
				return BulkResult.create().succeeded(ids.stream().distinct().map(String::valueOf).toArray(String[]::new)).build();
			} catch (PetstoreNotFoundException | PetstoreConflictException e) {
				throw new Conflict(e.getMessage());
			}
		});
	}

	/**
	 * Moves the selected deals to one open stage, or to lost.  Managers only; all or nothing.  Won is not accepted here.
	 *
	 * @param req The request.
	 * @param body {@code {ids, fields:{stage, lostReason}}}.
	 * @return The per-id outcome.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws BadRequest If the ids are missing or not numbers, or the stage is missing, unknown or won.
	 * @throws Conflict If a deal does not exist or the store refuses the move for any deal; no deal changes and the message names the ids.
	 * 	Also if a request with the same key is still running.
	 * @throws UnprocessableEntity If the key was used for a different request.
	 */
	@RestPost(path="/bulk/stage")
	public BulkResult bulkStage(RestRequest req, @Content BulkRequest body) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		var ids = ids(body);
		var target = stageOf(bulkField(body, "stage"));
		if (target == DealStage.WON)
			throw new BadRequest("A deal is won one at a time, not in bulk");
		return bulkOnce(req, "deals/bulk-stage", body, () -> {
			try {
				var stored = store().setStages(ids, target, bulkField(body, "lostReason"), actor);
				stored.forEach(this::publish);
				return BulkResult.create().succeeded(ids.stream().distinct().map(String::valueOf).toArray(String[]::new)).build();
			} catch (PetstoreNotFoundException | PetstoreConflictException e) {
				throw new Conflict(e.getMessage());
			}
		});
	}

	// ------------------------------------------------------------------------------------------------------------
	// Pages and row detail feeds
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * The bare deal URL; lands on the first tab.
	 *
	 * @param req The request.
	 * @param id The deal id.
	 * @return A 303 to {@code /console/deals/{id}/summary}.
	 */
	@RestGet(path="/{id}")
	public SeeOther detail(RestRequest req, @Path("id") long id) {
		return new SeeOther().setLocation(req.getUriResolver().resolve("servlet:/" + id + "/summary"));
	}

	/**
	 * One tab of the deal page.
	 *
	 * @param req The request (viewer roles).
	 * @param id The deal id.
	 * @param tab {@code summary}, {@code lines} or {@code activity}.
	 * @return The tab page.
	 * @throws NotFound If the deal does not exist or the tab is unknown.
	 */
	@RestGet(path="/{id}/{tab}")
	public View detailTab(RestRequest req, @Path("id") long id, @Path("tab") String tab) {
		if (! List.of("summary", "lines", "activity").contains(tab))
			throw new NotFound("Unknown tab '%s'", tab);
		var d = require(id);
		return twin(req, DealsPageBuilders.deal(d, tab, ConsoleWrites.roles(req), labels(req)));
	}

	/**
	 * @param id The deal id.
	 * @param req The request (viewer roles).
	 * @return The summary card's single row: this deal, as a one-element list.
	 * @throws NotFound If the deal does not exist.
	 */
	@RestGet(path="/{id}/row")
	public List<DealView> row(RestRequest req, @Path("id") long id) {
		return List.of(view(req, require(id)));
	}

	/**
	 * The Lines tab of the deal row detail.
	 *
	 * @param req The request (viewer roles).
	 * @param dealId The deal id.
	 * @return The deal's lines, by id.
	 * @throws NotFound If {@code dealId} is missing or names no deal.
	 */
	@RestGet(path="/lines/rows")
	public List<LineView> scopedLineRows(RestRequest req, @Query("dealId") Long dealId) {
		return lineRows(req, requireScope(dealId));
	}

	/**
	 * @param req The request (viewer roles).
	 * @param id The deal id.
	 * @return The deal's lines, by id.
	 * @throws NotFound If the deal does not exist.
	 */
	@RestGet(path="/{id}/lines/rows")
	public List<LineView> lineRows(RestRequest req, @Path("id") long id) {
		var d = require(id);
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		return store().linesByDeal(id).stream().sorted(Comparator.comparingLong(DealLine::getId)).map(l -> LineView.of(d, l, roles, user)).toList();
	}

	// ------------------------------------------------------------------------------------------------------------
	// Line writes
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * The add-line dialog: a pet that is in stock, a quantity and an optional unit price.
	 *
	 * @param req The request.
	 * @param dealId The deal id.
	 * @return The modal.
	 * @throws NotFound If the deal does not exist.
	 * @throws Forbidden If the caller may not edit the deal.
	 */
	@RestGet(path="/{dealId}/lines/add-form")
	public ModalDef addLineForm(RestRequest req, @Path("dealId") long dealId) {
		var d = require(dealId);
		ConsoleWrites.requireEdit(req, d.getOwner());
		var pet = formInput("petId", "Pet", "select").required();
		store().getPets().stream().filter(p -> p.getStock() > 0).sorted(Comparator.comparingLong(Pet::getId))
			.forEach(p -> pet.option(String.valueOf(p.getId()), f("%s (USD %.2f, %s in stock)", p.getName(), DealRules.round2(p.getPrice()), p.getStock())));
		var form = formDef()
			.field(pet)
			.field(formInput("quantity", "Quantity", "text").value("1"))
			.field(formInput("unitPrice", "Unit price (blank for the pet's price)", "text"))
			.field(formInput("discountPct", "Discount (%)", "text"));
		return modalDef(f("Add a line to '%s'", d.getName())).form(form);
	}

	/**
	 * Adds a line to a deal.  A manager, or the rep who owns it.
	 *
	 * @param req The request.
	 * @param dealId The deal id.
	 * @param body {@code {fields:{petId, quantity, unitPrice, discountPct}}} or the plain fields.
	 * @return The result toast, carrying the new line row.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws NotFound If the deal or the pet does not exist.
	 * @throws BadRequest If the pet is missing or a number is malformed.
	 * @throws Conflict If a rule is violated, for example a discount above 100 or a won deal.
	 */
	@RestPost(path="/{dealId}/lines")
	public ActionResult addLine(RestRequest req, @Path("dealId") long dealId, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var d = require(dealId);
		ConsoleWrites.requireEdit(req, d.getOwner());
		var f = fields(body);
		var petId = id(f, "petId");
		if (petId == 0)
			throw new BadRequest("Pet is required");
		var quantity = wholeNumber(f, "quantity");
		var line = mapped(() -> store().addLine(dealId, petId, quantity == null ? 1 : quantity, decimal(f, "unitPrice"), decimal(f, "discountPct"), actor, PetstoreRoles.isManager(ConsoleWrites.roles(req))));
		publish(dealId);
		return ActionResult.success(LineView.of(require(dealId), line, ConsoleWrites.roles(req), ConsoleWrites.currentUser(req))).message(f("Added '%s'", line.getPetName()));
	}

	/**
	 * Changes the quantity, unit price or discount of a line.  A manager, or the rep who owns the deal.
	 *
	 * <p>
	 * A field that is absent or blank is left as it is, and a field sent with its current value is not a change.
	 *
	 * @param req The request.
	 * @param dealId The deal id.
	 * @param id The line id.
	 * @param body {@code {fields:{quantity, unitPrice, discountPct}}} or the plain fields.
	 * @return The result toast, carrying the stored line row.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws NotFound If the deal does not exist, or the line is not one of its lines.
	 * @throws BadRequest If a number is malformed.
	 * @throws Conflict If a rule is violated, for example a won deal.
	 */
	@RestPut(path="/{dealId}/lines/{id}")
	public ActionResult updateLine(RestRequest req, @Path("dealId") long dealId, @Path("id") long id, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		var d = require(dealId);
		ConsoleWrites.requireEdit(req, d.getOwner());
		var f = fields(body);
		var line = mapped(() -> store().updateLine(dealId, id, wholeNumber(f, "quantity"), decimal(f, "unitPrice"), decimal(f, "discountPct"), actor, PetstoreRoles.isManager(ConsoleWrites.roles(req))));
		publish(dealId);
		return ActionResult.success(LineView.of(require(dealId), line, ConsoleWrites.roles(req), ConsoleWrites.currentUser(req))).message(f("Saved '%s'", line.getPetName()));
	}

	/**
	 * Removes a line from a deal.  A manager, or the rep who owns it.  The last line of a deal past the lead stage stays.
	 *
	 * @param req The request.
	 * @param dealId The deal id.
	 * @param id The line id.
	 * @return The result toast.
	 * @throws Forbidden If the caller may not edit the deal.
	 * @throws NotFound If the deal does not exist, or the line is not one of its lines.
	 * @throws Conflict If a rule is violated, for example the last line of a qualified deal.
	 */
	@RestDelete(path="/{dealId}/lines/{id}")
	public ActionResult removeLine(RestRequest req, @Path("dealId") long dealId, @Path("id") long id) {
		var actor = ConsoleWrites.actor(req);
		var d = require(dealId);
		ConsoleWrites.requireEdit(req, d.getOwner());
		var line = mapped(() -> store().getLine(dealId, id));
		mapped(() -> {
			store().removeLine(dealId, id, actor);
			return null;
		});
		publish(dealId);
		return ActionResult.success(null).message(f("Removed '%s'", line.getPetName()));
	}

	/**
	 * Approves the discount of a line.  Managers only.
	 *
	 * @param req The request.
	 * @param dealId The deal id.
	 * @param id The line id.
	 * @return The result toast, carrying the stored line row.
	 * @throws Forbidden If the caller is not a manager.
	 * @throws NotFound If the deal does not exist, or the line is not one of its lines.
	 * @throws Conflict If the line has no discount awaiting approval, or the deal is won or lost.
	 */
	@RestPut(path="/{dealId}/lines/{id}/approve")
	public ActionResult approveLine(RestRequest req, @Path("dealId") long dealId, @Path("id") long id) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireRole(req, PetstoreRoles.MANAGER);
		require(dealId);
		var line = mapped(() -> store().approveDiscount(dealId, id, actor));
		publish(dealId);
		return ActionResult.success(LineView.of(require(dealId), line, ConsoleWrites.roles(req), ConsoleWrites.currentUser(req))).message(f("Approved the discount on '%s'", line.getPetName()));
	}

	/**
	 * One page of the deal's activity timeline, newest first.
	 *
	 * @param req The request; the repeated {@code kind} parameter filters the kinds.
	 * @param id The deal id.
	 * @param before The exclusive cursor: the {@code at} of the last entry of the previous page.
	 * @param limit The page size.
	 * @return The page.
	 * @throws NotFound If the deal does not exist.
	 * @throws BadRequest If the cursor is malformed.
	 */
	@RestGet(path="/{id}/activities/timeline")
	public TimelinePage activityTimeline(RestRequest req, @Path("id") long id, @Query("before") String before, @Query("limit") Integer limit) {
		require(id);
		return ActivityTimeline.feed(req, store().activitiesByDeal(id), ActivityTimeline.Scope.DEAL, store(), labels(req), before, limit);
	}

	// ------------------------------------------------------------------------------------------------------------
	// Helpers
	// ------------------------------------------------------------------------------------------------------------

	/**
	 * Publishes the current row of a deal to the live-row topic.  Call it after any write to the deal or to one of its
	 * lines.
	 *
	 * @param dealId The deal id.
	 */
	protected void publish(long dealId) {
		var d = store().getDeal(dealId);
		if (d == null)
			ROWS.remove(String.valueOf(dealId));
		else
			publish(d);
	}

	private void publish(Deal d) {
		RowAudiences.upsert(ROWS, String.valueOf(d.getId()), d.getOwner(), (roles, user) -> view(d, roles, user).frame());
	}

	/**
	 * @param id The deal id.
	 * @return The live deal.
	 * @throws NotFound If it does not exist.
	 */
	protected Deal require(long id) {
		var d = store().getDeal(id);
		if (d == null)
			throw new NotFound("Unknown deal '%s'", id);
		return d;
	}

	/** Runs a store write, answering a missing pet or line as 404 and a broken rule as 409. */
	private static <T> T mapped(Supplier<T> write) {
		try {
			return write.get();
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	/** A whole number, or <jk>null</jk> when absent or blank. */
	private static Integer wholeNumber(JsonMap f, String name) {
		var v = text(f, name);
		if (ib(v))
			return null;
		var n = number(name, v);
		if (n != Math.rint(n) || n > Integer.MAX_VALUE || n < Integer.MIN_VALUE)
			throw new BadRequest("Invalid %s '%s'", name, v);
		return (int)n;
	}

	/** A decimal number, or <jk>null</jk> when absent or blank. */
	private static Double decimal(JsonMap f, String name) {
		var v = text(f, name);
		return ib(v) ? null : number(name, v);
	}

	private long requireScope(Long dealId) {
		if (dealId == null)
			throw new NotFound("Missing deal");
		return require(dealId).getId();
	}

	private static List<Long> ids(BulkRequest body) {
		if (body == null || body.ids == null || body.ids.isEmpty())
			throw new BadRequest("Missing 'ids'");
		try {
			return body.ids.stream().map(s -> Long.parseLong(s.trim())).toList();
		} catch (NumberFormatException e) {
			throw new BadRequest("Invalid deal id: '%s'", e.getMessage());
		}
	}

	private static String bulkField(BulkRequest body, String name) {
		var v = body.fields == null ? null : body.fields.get(name);
		return v == null ? null : String.valueOf(v);
	}

	private static DealStage stageOf(String value) {
		if (ib(value))
			throw new BadRequest("Stage is required");
		try {
			return DealStage.valueOf(value.trim().toUpperCase(Locale.ROOT));
		} catch (@SuppressWarnings("unused") IllegalArgumentException e) {
			throw new BadRequest("Invalid stage '%s'", value);
		}
	}

	private static String ownerOf(String value) {
		if (ib(value))
			throw new BadRequest("Owner is required");
		var v = value.trim();
		if (! PetstoreSeed.OWNERS.contains(v))
			throw new BadRequest("Unknown owner '%s'", value);
		return v;
	}

	private static LocalDate date(String value) {
		if (ib(value))
			return null;
		try {
			return LocalDate.parse(value.trim());
		} catch (@SuppressWarnings("unused") DateTimeParseException e) {
			throw new BadRequest("Invalid date '%s'", value);
		}
	}

	private static double number(String what, String value) {
		try {
			var n = Double.parseDouble(value.trim());
			if (Double.isNaN(n) || Double.isInfinite(n))
				throw new BadRequest("Invalid %s '%s'", what, value);
			return n;
		} catch (@SuppressWarnings("unused") NumberFormatException e) {
			throw new BadRequest("Invalid %s '%s'", what, value);
		}
	}

	/** An id or a count: absent or blank is 0; a whole number is read from either a text or a JSON number. */
	private static long id(JsonMap f, String name) {
		var v = text(f, name);
		if (ib(v))
			return 0;
		var n = number(name, v);
		if (n != Math.rint(n))
			throw new BadRequest("Invalid %s '%s'", name, v);
		return (long)n;
	}

	private static boolean truthy(String value) {
		return eq("true", value) || eq("on", value);
	}

	/** Unwraps the dialog envelope ({@code fields}) if present; otherwise the body is the deal itself. */
	private static JsonMap fields(JsonMap body) {
		if (body == null)
			throw new BadRequest("Missing deal body");
		JsonMap fields;
		try {
			fields = body.getMap("fields");
		} catch (Exception e) {
			throw new BadRequest("Invalid deal fields: '%s'", e.getMessage());
		}
		if (fields == null && body.get("fields") != null)
			throw new BadRequest("Invalid deal fields: '%s'", body.get("fields"));
		return fields != null ? fields : body;
	}

	private static String text(JsonMap f, String name) {
		var v = f.get(name);
		return v == null ? null : String.valueOf(v);
	}

	@Override /* AsyncJobsMixin */
	@SuppressWarnings({
		"java:S2654", // The registry starts a scheduler thread, so it must be created exactly once.
		"resource" // The registry is returned to the caller and closed by closeJobs() when the resource is destroyed.
	})
	public AsyncJobRegistry asyncJobRegistry() {
		var j = jobs.get();
		if (j == null) {
			synchronized (this) {
				j = jobs.get();
				if (j == null) {
					j = new AsyncJobRegistry();
					jobs.set(j);
				}
			}
		}
		return j;
	}

	/** Stops the registry's timeout scheduler when the resource is destroyed. */
	@RestDestroy
	@SuppressWarnings({
		"resource" // The registry is closed explicitly; a null check keeps a never-created registry from being created here.
	})
	public void closeJobs() {
		var j = jobs.get();
		if (j != null)
			j.close();
	}
}
