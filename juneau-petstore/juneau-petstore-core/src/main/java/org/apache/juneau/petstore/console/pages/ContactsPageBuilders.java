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
		return PageSpec.create().tab("contacts").toolkit("views", "datatables-buttons", "datatables-export")
			.facts(Map.of("viewer", ViewerFacts.of(roles, user)))
			.topic(TopicDecl.of(ROWS_TOPIC).retain(false).publisher(Publisher.SERVER))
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
		var owner = Column.create("owner").label(labels.text("petstore.contacts.col.owner")).searchType(SearchType.TEXT);
		if (writer)
			owner.render(ownerRender());
		var t = TableSpec.create("contacts").rowType("Contact").dataMode(DataMode.CACHED).cache(CacheDef.create().syncTopic(ROWS_TOPIC))
			.rowIdField("id").dataUrl("/console/contacts/query")
			.columnConfig(true)
			.operators(SearchOperatorSet.standard())
			.defaultOrder("lastName", Sort.ASC)
			.filterPreset(FilterPreset.create("active").label(labels.text("petstore.contacts.preset.active")).filter("status", "$eq(ACTIVE)").sort("lastName", Sort.ASC))
			.filterPreset(FilterPreset.create("primary").label(labels.text("petstore.contacts.preset.primary")).filter("primary", "$eq(true)").sort("lastName", Sort.ASC))
			.filterPreset(FilterPreset.create("all").label(labels.text("petstore.contacts.preset.all")).sort("lastName", Sort.ASC))
			.defaultFilter("active")
			.detail(RowDetails.contact(labels))
			.columns(
				Column.create("firstName").label(labels.text("petstore.contacts.col.firstName")).searchType(SearchType.TEXT),
				Column.create("lastName").label(labels.text("petstore.contacts.col.lastName")).searchType(SearchType.TEXT),
				Column.create("accountName").label(labels.text("petstore.contacts.col.account")).searchType(SearchType.TEXT),
				Column.create("title").label(labels.text("petstore.contacts.col.title")).searchType(SearchType.TEXT),
				Column.create("email").label(labels.text("petstore.contacts.col.email")).searchType(SearchType.TEXT),
				Column.create("phone").label(labels.text("petstore.contacts.col.phone")).searchType(SearchType.TEXT),
				Column.create("primary").label(labels.text("petstore.contacts.col.primary")).searchType(SearchType.BOOLEAN),
				owner,
				Column.create("status").label(labels.text("petstore.contacts.col.status")).render(statusRender(writer)).searchType(SearchType.ENUM),
				Column.create("lastContactedAt").label(labels.text("petstore.contacts.col.lastContacted")).render("timestamp").searchType(SearchType.TEXT))
			.ribbon(ribbon.build());
		if (writer)
			t.rowActions(
				inlineEdit("edit-status", labels), inlineEdit("edit-owner", labels),
				RowAction.create("edit").label(labels.text("petstore.contacts.action.edit")).form("/console/contacts/form?id={id}").present(Present.DIALOG)
					.endpoint("/console/contacts/{id}").method(Method.PUT).onSuccess(OnSuccess.MERGE_ROW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)),
				RowAction.create("delete").label(labels.text("petstore.contacts.action.delete")).endpoint("/console/contacts/{id}").method(Method.DELETE)
					.confirm(labels.text("petstore.contacts.action.deleteConfirm")).confirmLabel(labels.text("petstore.contacts.action.delete")).tone(Tone.DANGER).onSuccess(OnSuccess.REDRAW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		return t;
	}

	/** The owner cell of a writer: a select of the sales owners. */
	private static Render ownerRender() {
		return Render.editSelect("edit-owner", "owner").options(PetstoreSeed.OWNERS.toArray(String[]::new));
	}

	/** The status cell: a select for a writer, the status pill otherwise. */
	private static Render statusRender(boolean writer) {
		return writer ? Render.editSelect("edit-status", "status").options("ACTIVE", "INACTIVE") : PillRenders.contactStatus();
	}

	private static RowAction inlineEdit(String id, Labels labels) {
		return RowAction.create(id).label(labels.text("petstore.contacts.action.edit")).endpoint("/console/contacts/{id}").method(Method.PUT).noConfirm()
			.present(Present.INLINE).onSuccess(OnSuccess.MERGE_ROW).visibleWhen(VisibilityRule.when("canEdit").eq(true));
	}
}
