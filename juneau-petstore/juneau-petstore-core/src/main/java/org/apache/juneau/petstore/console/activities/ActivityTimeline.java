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

import static org.apache.juneau.console.views.ConsoleDsl.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;

/**
 * Turns activities into timeline entries and builds the timeline definition the Activity tabs and pages share.
 *
 * <p>
 * An account feed shows the account's own activities together with those of its contacts and deals, each tagged with its
 * origin.  A contact feed tags the deal an entry belongs to, and a deal feed needs no tag.  A task that is still open
 * carries a Mark done action when the caller may complete it.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	TimelinePage <jv>page</jv> = ActivityTimeline.<jsm>page</jsm>(<jv>store</jv>.activitiesByDeal(12), ActivityTimeline.Scope.<jsf>DEAL</jsf>, <jv>ctx</jv>, <jk>null</jk>, 25, List.<jsm>of</jsm>());
 * </p>
 */
public final class ActivityTimeline {

	/** Which record a feed belongs to. */
	public enum Scope {
		/** The feed of an account. */
		ACCOUNT("account"),
		/** The feed of a contact. */
		CONTACT("contact"),
		/** The feed of a deal. */
		DEAL("deal");

		private final String token;

		Scope(String token) {
			this.token = token;
		}

		/** @return The path token used in the composer endpoint. */
		public String token() {
			return token;
		}
	}

	/**
	 * What a feed needs from the request.
	 *
	 * @param store The store, for origin tags.
	 * @param roles The caller's roles.
	 * @param user The caller's principal name, or <jk>null</jk>.
	 * @param labels The label lookup for the request language.
	 */
	public record Context(PetStore store, List<String> roles, String user, Labels labels) {}

	private ActivityTimeline() {}

	/**
	 * Builds one page of a feed.
	 *
	 * @param source The activities of the record, in any order.
	 * @param scope Which record the feed belongs to.
	 * @param ctx The request context.
	 * @param before The exclusive cursor from the previous page, or <jk>null</jk>.
	 * @param limit The page size, or <jk>null</jk> for the default.
	 * @param kinds The kinds to keep; empty keeps all.
	 * @return The page.
	 * @throws IllegalArgumentException If the cursor is malformed.
	 */
	public static TimelinePage page(List<Activity> source, Scope scope, Context ctx, String before, Integer limit, Collection<String> kinds) {
		return timelineEntries(source).entry(a -> entry(a, scope, ctx)).page(before, limit == null ? TimelineEntries.DEFAULT_LIMIT : limit, kinds);
	}

	/**
	 * Answers a feed request: the page of the given activities for the caller.
	 *
	 * @param req The request; the repeated {@code kind} query parameter filters the kinds.
	 * @param source The activities of the record.
	 * @param scope Which record the feed belongs to.
	 * @param store The store.
	 * @param labels The label lookup for the request language.
	 * @param before The exclusive cursor from the previous page, or <jk>null</jk>.
	 * @param limit The page size, or <jk>null</jk> for the default.
	 * @return The page.
	 * @throws BadRequest If the cursor is malformed.
	 */
	public static TimelinePage feed(RestRequest req, List<Activity> source, Scope scope, PetStore store, Labels labels, String before, Integer limit) {
		try {
			return page(source, scope, new Context(store, ConsoleWrites.roles(req), ConsoleWrites.currentUser(req), labels), before, limit, kinds(req));
		} catch (IllegalArgumentException e) {
			throw new BadRequest(e.getMessage());
		}
	}

	/**
	 * Reads the repeated {@code kind} query parameter.
	 *
	 * @param req The request.
	 * @return The requested kinds; empty for all.
	 */
	public static List<String> kinds(RestRequest req) {
		var kinds = new ArrayList<String>();
		req.getQueryParams().getAll("kind").forEach(p -> kinds.add(p.getValue()));
		return kinds;
	}

	/**
	 * Maps one activity.
	 *
	 * @param a The activity.
	 * @param scope Which record the feed belongs to.
	 * @param ctx The request context.
	 * @return The entry.
	 */
	public static TimelineEntry entry(Activity a, Scope scope, Context ctx) {
		var at = a.getAt() == null ? Instant.EPOCH : a.getAt();
		var kind = a.getKind() == null ? ActivityKind.NOTE : a.getKind();
		var subject = a.getSubject() == null || a.getSubject().isBlank() ? kind.name() : a.getSubject();
		var e = timelineEntry(String.valueOf(a.getId()), at.toString(), kind.name(), subject);
		var author = a.getActor() == null ? "" : a.getActor().replaceFirst("^console:?", "");
		if (! author.isEmpty())
			e.actor(author);
		if (kind != ActivityKind.CHANGE)
			e.bodyHtml(PetstoreMarkdown.toHtml(a.getBody()));
		if (kind == ActivityKind.TASK) {
			if (a.getDueAt() != null)
				e.due(a.getDueAt().toString(), a.isDone());
			if (! a.isDone() && PetstoreRoles.canEdit(ctx.roles(), ctx.user(), author))
				e.action(timelineEntryAction("done", ctx.labels().text("petstore.timeline.markDone"), "/console/activities/" + a.getId() + "/done", "PUT"));
		}
		source(a, scope, ctx.store(), e);
		return e;
	}

	private static void source(Activity a, Scope scope, PetStore store, TimelineEntry e) {
		if (scope != Scope.DEAL && a.getDealId() != null) {
			var d = store.getDeal(a.getDealId());
			if (d != null)
				e.source(d.getName(), "/console/deals/" + d.getId());
			return;
		}
		if (scope == Scope.ACCOUNT && a.getContactId() != null) {
			var c = store.getContact(a.getContactId());
			if (c != null)
				e.source(c.getFirstName() + " " + c.getLastName(), null);
		}
	}

	/**
	 * The timeline definition of an Activity tab or card.
	 *
	 * @param labels The label lookup for the request language.
	 * @param scope Which record the feed belongs to.
	 * @param idToken The record id in the endpoints: <js>"{id}"</js> for a row detail tab, or the literal id for a page.
	 * @param feed The feed endpoint.
	 * @param roles The caller's roles; the composer shows only for a manager or a rep.
	 * @return The definition.
	 */
	public static TimelineDef def(Labels labels, Scope scope, String idToken, String feed, List<String> roles) {
		var def = timelineDef(feed)
			.kind("CALL", "user_check", StatusTone.INFO)
			.kind("EMAIL", "push", StatusTone.INFO)
			.kind("MEETING", "shapes", StatusTone.INFO)
			.kind("NOTE", "edit")
			.kind("TASK", "circle_check", StatusTone.WARNING)
			.kind("CHANGE", "refresh")
			.compactKinds("CHANGE")
			.filterChips(true)
			.pageSize(25)
			.emptyText(labels.text("petstore.timeline.empty"));
		for (var k : ActivityKind.values())
			def.kindLabel(k.name(), labels.text("petstore.timeline.kind." + k.name().toLowerCase(Locale.ROOT)));
		if (PetstoreRoles.isManager(roles) || roles.contains(PetstoreRoles.REP)) {
			var endpoint = "/console/activities/for/" + scope.token() + "/" + idToken;
			def.compose(
				compose("note", labels.text("petstore.timeline.addNote"), "edit", "NOTE", endpoint),
				compose("call", labels.text("petstore.timeline.logCall"), "user_check", "CALL", endpoint),
				compose("task", labels.text("petstore.timeline.addTask"), "circle_check", "TASK", endpoint));
		}
		return def;
	}

	private static RowAction compose(String id, String label, String icon, String kind, String endpoint) {
		return RowAction.create(id).label(label).icon(icon).endpoint(endpoint).form("/console/activities/form?scoped=true&kind=" + kind);
	}
}
