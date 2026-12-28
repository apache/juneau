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

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.dto.*;

/**
 * One activity row of the Activities table.
 *
 * <p>
 * An open task whose due date has passed is flagged {@code overdue}, which the table shows as a highlighted row.  The
 * {@code canComplete} flag says whether the caller may mark the task done, so the row action can hide itself.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>row</jv> = ActivityView.<jsm>of</jsm>(<jv>activity</jv>, <js>"Acme Pets"</js>, <jk>null</jk>, Instant.<jsm>now</jsm>(), <jv>roles</jv>, <js>"rep01"</js>);
 * 	<jc>// row.overdue() is true for an open task past its due date</jc>
 * </p>
 *
 * @param id The activity id.
 * @param at When the activity happened.
 * @param kind The kind.
 * @param subject The subject line.
 * @param accountId The account.
 * @param accountName The account's name, or an empty string if the account is gone.
 * @param contactId The contact, or <jk>null</jk>.
 * @param dealId The deal, or <jk>null</jk>.
 * @param dealName The deal's name, or an empty string when there is no deal.
 * @param actor Who recorded it.
 * @param dueAt The due date of a task, or <jk>null</jk>.
 * @param done Whether a task is done.
 * @param overdue Whether this is an open task past its due date.
 * @param canComplete Whether the caller may mark this task done.
 */
public record ActivityView(long id, Instant at, ActivityKind kind, String subject, long accountId, String accountName, Long contactId, Long dealId,
	String dealName, String actor, Instant dueAt, boolean done, boolean overdue, boolean canComplete) {

	/**
	 * Builds the row for an activity.
	 *
	 * @param a The activity.
	 * @param accountName The name of the activity's account.
	 * @param dealName The name of the activity's deal, or <jk>null</jk>.
	 * @param now The instant a due date is compared with.
	 * @param roles The caller's roles.
	 * @param user The caller's principal name, or <jk>null</jk>.
	 * @return The row.
	 */
	public static ActivityView of(Activity a, String accountName, String dealName, Instant now, List<String> roles, String user) {
		var open = a.getKind() == ActivityKind.TASK && ! a.isDone();
		var overdue = open && a.getDueAt() != null && a.getDueAt().isBefore(now);
		var author = a.getActor() == null ? "" : a.getActor().replaceFirst("^console:?", "");
		var canComplete = open && PetstoreRoles.canEdit(roles, user, author);
		return new ActivityView(a.getId(), a.getAt(), a.getKind(), a.getSubject(), a.getAccountId(), accountName, a.getContactId(), a.getDealId(),
			dealName == null ? "" : dealName, a.getActor(), a.getDueAt(), a.isDone(), overdue, canComplete);
	}
}
