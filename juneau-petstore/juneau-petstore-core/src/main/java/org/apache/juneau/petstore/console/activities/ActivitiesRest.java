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
package org.apache.juneau.petstore.console.activities;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.http.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.view.*;

/**
 * The Activities page and its endpoints: the server-mode query over the activity rows with their overdue flag, the
 * export (a background job above a size threshold), the create form and the create and complete writes.
 *
 * <p>
 * The change log rows the store writes itself are read-only; only calls, emails, meetings, notes and tasks can be
 * added, and only a task can be marked done, by a manager or by the rep who recorded it.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// An open task, past its due date, shows as an overdue row.</jc>
 * 	<ja>@RestPost</ja>(path=<js>"/query"</js>)
 * 	<jk>public</jk> DataTablesResults&lt;ActivityView&gt; query(RestRequest <jv>req</jv>, <ja>@Content</ja> DataTablesRequest <jv>query</jv>) { ... }
 * </p>
 */
@Rest(path="/activities", title="Activities")
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"java:S1192" // Route paths and field names repeat as inline literals by design.
})
public class ActivitiesRest extends PetstoreConsolePage implements AsyncJobsMixin {

	private static final long serialVersionUID = 1L;

	/** The query context over the activity rows the table shows. */
	private static final InMemoryBeanQueryContext<ActivityView> VIEW_QUERY = InMemoryBeanQueryContext.create(ActivityView.class).build();

	private final transient AtomicReference<AsyncJobRegistry> jobs = new AtomicReference<>();

	private final transient ExportLimiter exportLimiter = new ExportLimiter();

	private List<ActivityView> views(RestRequest req) {
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		var now = PetstoreSeed.now();
		return store().getActivities().stream().sorted(Comparator.comparingLong(Activity::getId))
			.map(a -> ActivityView.of(a, accountName(a.getAccountId()), dealName(a.getDealId()), now, roles, user)).toList();
	}

	private String accountName(long accountId) {
		var a = store().getAccount(accountId);
		return a == null ? "" : a.getName();
	}

	private String dealName(Long dealId) {
		if (dealId == null)
			return "";
		var d = store().getDeal(dealId);
		return d == null ? "" : d.getName();
	}

	/**
	 * The Activities page.
	 *
	 * @param req The request.
	 * @return The page.
	 */
	@RestGet(path="/")
	public View page(RestRequest req) {
		return twin(req, ActivitiesPageBuilders.activities(ConsoleWrites.roles(req), ConsoleWrites.currentUser(req), labels(req)));
	}

	/**
	 * Server-mode DataTables query over all activities.
	 *
	 * @param req The request.
	 * @param query The DataTables request.
	 * @return One page of activity rows, or a 200 {@code error} envelope for a malformed search expression.
	 * @throws BadRequest If a filter uses {@code $me} and nobody is signed in.
	 */
	@RestPost(path="/query")
	public DataTablesResults<ActivityView> query(RestRequest req, @Content DataTablesRequest query) {
		ConsoleWrites.resolveViewer(query, req);
		try (var s = VIEW_QUERY.getSession(views(req))) {
			return DataTablesQuery.run(query, s);
		} catch (BeanQuerySyntaxException e) {
			// DataTablesQuery maps a bad expression to HTTP 400 by default; the table wants a 200 error envelope it can show.
			return DataTablesResults.error(query.getDraw(), e.getMessage());
		}
	}

	/**
	 * Server-side export of the filtered activities.
	 *
	 * <p>
	 * Pre-filters exactly like {@link #query}, then hands the session to {@link TableExport}; the framework adds column
	 * validation, paging, formatting, limits and the background-job path for large results.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @param body The export envelope.
	 * @return {@code null} after a synchronous export (the output stream was already obtained, so nothing else is
	 * 	serialized), or the job reference answered 202.
	 * @throws IOException On a write failure.
	 */
	@RestPost(path="/export")
	@SuppressWarnings({
		"resource" // The session is closed by TableExport (ownSession) when the export ends, which may be on a worker thread after this method returns.
	})
	public Object export(RestRequest req, RestResponse res, @Content ExportRequest body) throws IOException {
		ConsoleWrites.resolveViewer(body.getRequest(), req);
		var spec = ActivitiesPageBuilders.activitiesTable(ConsoleWrites.roles(req), labels(req));
		var session = VIEW_QUERY.getSession(views(req));
		return TableExport.of(session, spec)
			.ownSession()
			.store(exportArtifactStore())
			.registry(asyncJobRegistry())
			.limiter(exportLimiter)
			.run(body, req, res);
	}

	/**
	 * The add dialog form.
	 *
	 * @param req The request.
	 * @return The modal.
	 * @throws Forbidden If the caller may not add activities.
	 */
	@RestGet(path="/form")
	public ModalDef form(RestRequest req) {
		ConsoleWrites.requireEdit(req, ConsoleWrites.author(ConsoleWrites.actor(req)));
		var kind = FormDef.Input.of("kind", "Kind", "select");
		for (var v : ActivityKind.values())
			if (v != ActivityKind.CHANGE)
				kind.option(v.name(), v.name().charAt(0) + v.name().substring(1).toLowerCase());
		kind.value(ActivityKind.NOTE.name());
		var form = FormDef.create()
			.field(FormDef.Input.of("accountId", "Account id", "text").required())
			.field(kind)
			.field(FormDef.Input.of("subject", "Subject", "text").required())
			.field(FormDef.Input.of("body", "Details", "textarea"))
			.field(FormDef.Input.of("dueAt", "Due date (tasks)", "date"));
		return ModalDef.create(labels(req).text("petstore.activities.dialog.add")).form(form);
	}

	/**
	 * Records an activity as the caller.  A manager or a rep may; a viewer may not.
	 *
	 * @param req The request (role check, audit actor).
	 * @param body The new activity, either as the plain fields or as the dialog envelope {@code {fields:{...}}}.
	 * @return The result toast, carrying the stored row.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller may not add activities.
	 * @throws BadRequest On a missing subject, a bad account id, kind or due date, or the change-log kind.
	 * @throws NotFound If the account does not exist.
	 */
	@RestPost(path="/")
	public ActionResult create(RestRequest req, @Content JsonMap body) {
		var actor = ConsoleWrites.actor(req);
		ConsoleWrites.requireEdit(req, ConsoleWrites.author(actor));
		var f = fields(body);
		var a = new Activity().setSubject(text(f, "subject")).setBody(text(f, "body"));
		if (ib(a.getSubject()))
			throw new BadRequest("Subject is required");
		var account = text(f, "accountId");
		if (ib(account))
			throw new BadRequest("Account id is required");
		try {
			a.setAccountId(Long.parseLong(account.trim()));
		} catch (NumberFormatException e) {
			throw new BadRequest("Invalid account id '%s'", account);
		}
		var kind = text(f, "kind");
		try {
			a.setKind(ib(kind) ? ActivityKind.NOTE : ActivityKind.valueOf(kind.trim().toUpperCase(Locale.ROOT)));
		} catch (IllegalArgumentException e) {
			throw new BadRequest("Invalid kind '%s'", kind);
		}
		if (a.getKind() == ActivityKind.CHANGE)
			throw new BadRequest("A change-log entry cannot be added by hand");
		a.setDueAt(dueAt(text(f, "dueAt")));
		try {
			var stored = store().addActivity(a, actor);
			return ActionResult.success(view(req, stored)).message(f("Added '%s'", stored.getSubject()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		}
	}

	/**
	 * Marks a task done.  A manager, or the rep who recorded it.
	 *
	 * @param req The request.
	 * @param id The activity id.
	 * @return The result toast, carrying the stored row.
	 * @throws Forbidden If the caller may not complete the task.
	 * @throws NotFound If the activity does not exist.
	 * @throws Conflict If the activity is not a task.
	 */
	@RestPut(path="/{id}/done")
	public ActionResult done(RestRequest req, @Path("id") long id) {
		var actor = ConsoleWrites.actor(req);
		var a = store().getActivities().stream().filter(x -> x.getId() == id).findFirst().orElseThrow(() -> new NotFound("Unknown activity '%s'", id));
		ConsoleWrites.requireEdit(req, a.getActor() == null ? "" : ConsoleWrites.author(a.getActor()));
		try {
			var stored = store().completeTask(id, actor);
			return ActionResult.success(view(req, stored)).message(f("Completed '%s'", stored.getSubject()));
		} catch (PetstoreNotFoundException e) {
			throw new NotFound(e.getMessage());
		} catch (PetstoreConflictException e) {
			throw new Conflict(e.getMessage());
		}
	}

	private ActivityView view(RestRequest req, Activity a) {
		return ActivityView.of(a, accountName(a.getAccountId()), dealName(a.getDealId()), PetstoreSeed.now(), ConsoleWrites.roles(req), ConsoleWrites.currentUser(req));
	}

	/** A due date is a plain date (start of that day, UTC) or a full ISO instant. */
	private static Instant dueAt(String value) {
		if (ib(value))
			return null;
		var v = value.trim();
		try {
			return v.length() <= 10 ? LocalDate.parse(v).atStartOfDay(ZoneOffset.UTC).toInstant() : Instant.parse(v);
		} catch (@SuppressWarnings("unused") DateTimeParseException e) {
			throw new BadRequest("Invalid due date '%s'", value);
		}
	}

	/** Unwraps the dialog envelope ({@code fields}) if present; otherwise the body is the activity itself. */
	private static JsonMap fields(JsonMap body) {
		if (body == null)
			throw new BadRequest("Missing activity body");
		JsonMap fields;
		try {
			fields = body.getMap("fields");
		} catch (Exception e) {
			throw new BadRequest("Invalid activity fields: '%s'", e.getMessage());
		}
		if (fields == null && body.get("fields") != null)
			throw new BadRequest("Invalid activity fields: '%s'", body.get("fields"));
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
