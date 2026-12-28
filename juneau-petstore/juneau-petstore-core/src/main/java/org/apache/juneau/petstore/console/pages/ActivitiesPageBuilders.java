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
package org.apache.juneau.petstore.console.pages;

import static org.apache.juneau.petstore.auth.PetstoreRoles.*;

import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.console.widgets.*;

/**
 * Builder-only Activities page ({@code /console/activities}): a server-mode table of calls, emails, meetings, notes,
 * tasks and the change log, with the open tasks as the default view and overdue tasks highlighted.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, ActivitiesPageBuilders.<jsm>activities</jsm>(ConsoleWrites.<jsm>roles</jsm>(<jv>req</jv>)));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class ActivitiesPageBuilders {

	/** The number of rows above which an export runs as a background job. */
	public static final long EXPORT_ASYNC_ABOVE = 5000;

	private ActivitiesPageBuilders() {}

	/**
	 * The Activities page.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in; it is the {@code viewer} fact the {@code $me} token resolves against.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec activities(List<String> roles, String user, Labels labels) {
		return PageSpec.create().tab("activities").toolkit("views", "datatables-buttons", "datatables-export")
			.facts(Map.of("viewer", ViewerFacts.of(roles, user)))
			.table(activitiesTable(roles, user, labels), c -> c.title(labels.text("petstore.activities.title")));
	}

	/**
	 * The Activities table: the page builds it, and the query, row and export endpoints reuse it so all of them agree on
	 * columns, labels and limits.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec activitiesTable(List<String> roles, Labels labels) {
		return activitiesTable(roles, null, labels);
	}

	/**
	 * The Activities table for a known viewer: as {@link #activitiesTable(List, Labels)}, plus the "mine" preset when a user is signed in,
	 * because its {@code $me} filter means nothing without one.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec activitiesTable(List<String> roles, String user, Labels labels) {
		var writer = isManager(roles) || roles.contains(REP);
		var ribbon = Ribbons.standard();
		if (writer)
			ribbon.create(RibbonItem.dialog("add-activity").title(labels.text("petstore.activities.add")).symbol("plus")
				.form("/console/activities/form").endpoint("/console/activities").method(Method.POST).onSuccess(OnSuccess.REDRAW));
		var t = TableSpec.create("activities").rowType("Activity").dataMode(DataMode.SERVER).dataUrl("/console/activities/query").rowIdField("id")
			.exportUrl("/console/activities/export").exportAsyncAbove(EXPORT_ASYNC_ABOVE)
			.columnConfig(true)
			.operators(SearchOperatorSet.standard())
			.defaultOrder("at", Sort.DESC)
			.rowClass("overdue", Op.EQ, true, "is-overdue")
			.filterPreset(FilterPreset.create("open-tasks").label(labels.text("petstore.activities.preset.openTasks")).filter("kind", "$eq(TASK)").filter("done", "$eq(false)").sort("dueAt", Sort.ASC))
			.filterPreset(FilterPreset.create("changes").label(labels.text("petstore.activities.preset.changes")).filter("kind", "$eq(CHANGE)").sort("at", Sort.DESC))
			.filterPreset(FilterPreset.create("all").label(labels.text("petstore.activities.preset.all")).sort("at", Sort.DESC))
			.defaultFilter("open-tasks")
			.columns(
				Column.create("id").label(labels.text("petstore.activities.col.id")).searchType(SearchType.NUMERIC),
				Column.create("at").label(labels.text("petstore.activities.col.when")).render("timestamp").searchType(SearchType.TIMESTAMP),
				Column.create("kind").label(labels.text("petstore.activities.col.kind")).render(PillRenders.activityKind()).searchType(SearchType.ENUM),
				Column.create("subject").label(labels.text("petstore.activities.col.subject")).searchType(SearchType.TEXT),
				Column.create("accountName").label(labels.text("petstore.activities.col.account")).searchType(SearchType.TEXT),
				Column.create("dealName").label(labels.text("petstore.activities.col.deal")).searchType(SearchType.TEXT),
				Column.create("actor").label(labels.text("petstore.activities.col.by")).searchType(SearchType.TEXT),
				Column.create("dueAt").label(labels.text("petstore.activities.col.due")).render("date").searchType(SearchType.TIMESTAMP),
				Column.create("done").label(labels.text("petstore.activities.col.done")).searchType(SearchType.BOOLEAN))
			.ribbon(ribbon.export().copy().build());
		if (user != null && ! user.isBlank())
			t.filterPreset(FilterPreset.create("mine").label(labels.text("petstore.activities.preset.mine")).filter("kind", "$eq(TASK)").filter("done", "$eq(false)").filter("actor", "$eq($me)").sort("dueAt", Sort.ASC));
		if (writer)
			t.rowActions(
				RowAction.create("done").label(labels.text("petstore.activities.action.done")).endpoint("/console/activities/{id}/done").method(Method.PUT).onSuccess(OnSuccess.REDRAW)
					.visibleWhen(VisibilityRule.when("canComplete").eq(true)));
		return t;
	}
}
