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
package org.apache.juneau.petstore.console.pets;

import static org.apache.juneau.console.views.ConsoleDsl.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;

/**
 * Turns the audit rows of one pet into timeline entries, and builds the timeline definition of the pet History tab.
 *
 * <p>
 * Every entry is a one-line change record: its kind is the audit action, its title the action with the recorded detail,
 * and its tone follows the action.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	TimelinePage <jv>page</jv> = AuditTimeline.<jsm>page</jsm>(<jv>store</jv>.getAudit(), <js>"7"</js>, <jk>null</jk>, 25, List.<jsm>of</jsm>());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Audit action names repeat as inline literals by design.
})
public final class AuditTimeline {

	private AuditTimeline() {}

	/**
	 * Builds one page of a pet's history.
	 *
	 * @param audit The audit trail, any order; rows for other entities are ignored.
	 * @param petId The pet id.
	 * @param before The exclusive cursor from the previous page, or <jk>null</jk>.
	 * @param limit The page size, or <jk>null</jk> for the default.
	 * @param kinds The actions to keep; empty keeps all.
	 * @return The page.
	 * @throws IllegalArgumentException If the cursor is malformed.
	 */
	public static TimelinePage page(List<AuditEntry> audit, String petId, String before, Integer limit, Collection<String> kinds) {
		var rows = audit.stream().filter(x -> "Pet".equals(x.getEntity()) && petId.equals(x.getEntityId())).toList();
		return timelineEntries(rows).entry(AuditTimeline::entry).page(before, limit == null ? TimelineEntries.DEFAULT_LIMIT : limit, kinds);
	}

	/**
	 * Answers a history request.
	 *
	 * @param req The request; the repeated {@code kind} query parameter filters the actions.
	 * @param audit The audit trail.
	 * @param petId The pet id.
	 * @param before The exclusive cursor from the previous page, or <jk>null</jk>.
	 * @param limit The page size, or <jk>null</jk> for the default.
	 * @return The page.
	 * @throws BadRequest If the cursor is malformed.
	 */
	public static TimelinePage feed(RestRequest req, List<AuditEntry> audit, long petId, String before, Integer limit) {
		try {
			return page(audit, String.valueOf(petId), before, limit, ActivityTimeline.kinds(req));
		} catch (IllegalArgumentException e) {
			throw new BadRequest(e.getMessage());
		}
	}

	private static TimelineEntry entry(AuditEntry a) {
		var action = a.getAction() == null || a.getAction().isBlank() ? "UPDATE" : a.getAction();
		var detail = a.getDetail() == null || a.getDetail().isBlank() ? "" : " " + a.getDetail();
		var e = timelineEntry(String.valueOf(a.getId()), (a.getAt() == null ? Instant.EPOCH : a.getAt()).toString(), action, action + detail);
		if (a.getActor() != null && ! a.getActor().isBlank())
			e.actor(a.getActor().replaceFirst("^console:?", ""));
		return e;
	}

	/**
	 * The timeline definition of the pet History tab and card.
	 *
	 * @param labels The label lookup for the request language.
	 * @param feed The feed endpoint.
	 * @return The definition: compact entries, no filter chips and no composer.
	 */
	public static TimelineDef def(Labels labels, String feed) {
		var def = timelineDef(feed)
			.kind("CREATE", "plus", StatusTone.SUCCESS)
			.kind("UPDATE", "edit", StatusTone.INFO)
			.kind("DELETE", "trash", StatusTone.ERROR)
			.compactKinds("CREATE", "UPDATE", "DELETE")
			.pageSize(25)
			.emptyText(labels.text("petstore.timeline.history.empty"));
		for (var k : new String[] {"CREATE", "UPDATE", "DELETE"})
			def.kindLabel(k, labels.text("petstore.timeline.audit." + k.toLowerCase(Locale.ROOT)));
		return def;
	}
}
