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

import static org.apache.juneau.console.freemarker.FreemarkerDsl.*;
import static org.apache.juneau.petstore.auth.PetstoreRoles.*;

import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.TopicDecl.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.petstore.console.data.*;

/**
 * Builder-only Contacts page ({@code /console/contacts}): a cached table of the people at the customer accounts.
 *
 * <p>
 * The browser keeps a private copy of the rows and patches it from live-row frames on {@link #ROWS_TOPIC}.  A viewer
 * gets the table without the create dialog and the edit and delete row actions.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, ContactsPageBuilders.<jsm>contacts</jsm>(ConsoleWrites.<jsm>roles</jsm>(<jv>req</jv>)));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class ContactsPageBuilders {

	/** The topic that carries live row frames to the Contacts table and keeps its cached copy current. */
	public static final String ROWS_TOPIC = Topics.custom("petstore", "contacts");

	private ContactsPageBuilders() {}

	/**
	 * The Contacts page.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec contacts(List<String> roles, String user, Labels labels) {
		return pageSpec().tab("contacts").toolkit("views", "datatables-buttons", "datatables-export")
			.facts(Map.of("viewer", ViewerFacts.of(roles, user)))
			.topic(topicDecl(ROWS_TOPIC).retain(false).publisher(Publisher.SERVER))
			.bridge(BridgeDecl.sse("contacts-feed", "servlet:/juneau-bus/session").downstream(ROWS_TOPIC))
			.table(contactsTable(roles, labels), c -> c.title(labels.text("petstore.contacts.title")).subscribes(Subscription.to(ROWS_TOPIC).as("rows")));
	}

	/**
	 * The Contacts table: the page builds it, and the query, row and export endpoints reuse it so all of them agree on
	 * columns, labels and limits.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec contactsTable(List<String> roles, Labels labels) {
		var writer = isManager(roles) || roles.contains(REP);
		var ribbon = Ribbons.standard().exportButtons("export-copy", "csv");
		if (writer)
			ribbon.create(RibbonItem.dialog("add-contact").title(labels.text("petstore.contacts.add")).symbol("plus")
				.form("/console/contacts/form").endpoint("/console/contacts").method(Method.POST).onSuccess(OnSuccess.REDRAW));
		var owner = column("owner").searchType(SearchType.TEXT);
		if (writer)
			owner.render(ownerRender());
		var t = tableSpec("contacts").labels(labels, "petstore.contacts").rowType("Contact").dataMode(DataMode.CACHED).cache(cacheDef().syncTopic(ROWS_TOPIC)).pollIntervalMs(5_000)
			.rowIdField("id").dataUrl("/console/contacts/query")
			.columnConfig(true)
			.operators(SearchOperatorSet.standard())
			.defaultOrder("lastName", Sort.ASC)
			.filterPreset(filterPreset("active").filter("status", "$eq(ACTIVE)").sort("lastName", Sort.ASC))
			.filterPreset(filterPreset("primary").filter("primary", "$eq(true)").sort("lastName", Sort.ASC))
			.filterPreset(filterPreset("all").sort("lastName", Sort.ASC))
			.defaultFilter("active")
			.detail(RowDetails.contact(roles, labels))
			.columns(
				column("accountId").searchType(SearchType.NUMERIC).defaultVisible(false),
				column("firstName").searchType(SearchType.TEXT),
				column("lastName").searchType(SearchType.TEXT),
				column("accountName").labelKey("account").searchType(SearchType.TEXT),
				column("title").searchType(SearchType.TEXT),
				column("email").searchType(SearchType.TEXT),
				column("phone").searchType(SearchType.TEXT),
				column("primary").searchType(SearchType.BOOLEAN),
				owner,
				column("status").render(statusRender(writer, labels)).searchType(SearchType.ENUM),
				column("lastContactedAt").labelKey("lastContacted").render("timestamp").searchType(SearchType.TEXT))
			.ribbon(ribbon.build());
		if (writer)
			t.rowActions(
				inlineEdit("edit-status"), inlineEdit("edit-owner"),
				rowAction("edit").form("/console/contacts/form?id={id}").present(Present.DIALOG)
					.endpoint("/console/contacts/{id}").method(Method.PUT).onSuccess(OnSuccess.MERGE_ROW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)),
				rowAction("delete").endpoint("/console/contacts/{id}").method(Method.DELETE)
					.confirm(labels.text("petstore.contacts.action.deleteConfirm")).confirmLabel(labels.text("petstore.contacts.action.delete")).tone(Tone.DANGER).onSuccess(OnSuccess.REDRAW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		return t;
	}

	/** The owner cell of a writer: a select of the sales owners. */
	private static Render ownerRender() {
		return Render.editSelect("edit-owner", "owner").options(PetstoreSeed.OWNERS.toArray(String[]::new));
	}

	/** The status cell: a select for a writer, the status pill otherwise. */
	private static Render statusRender(boolean writer, Labels labels) {
		return writer ? Render.editSelect("edit-status", "status").options("ACTIVE", "INACTIVE") : PillRenders.contactStatus(labels);
	}

	private static RowAction inlineEdit(String id) {
		return rowAction(id).labelKey("edit").endpoint("/console/contacts/{id}").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canEdit").eq(true));
	}
}
