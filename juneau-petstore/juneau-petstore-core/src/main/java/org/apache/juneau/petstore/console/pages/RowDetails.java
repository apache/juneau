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

import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.petstore.dto.*;

/**
 * The expandable row details of the console tables, shared by the page builders (which only need the declaration) and
 * the resources that serve them (which pass a real lookup).
 *
 * <p>
 * A bean-backed detail lists its fields explicitly, so the resource that serves it never depends on having been
 * attached to a table.  Each field list equals the columns of the table it opens from, hidden ones included.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// A page builder attaches the declaration; the resource serves it with a store lookup.</jc>
 * 	TableSpec.<jsm>create</jsm>(<js>"pets"</js>).detail(RowDetails.<jsm>pet</jsm>());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Column and field names repeat as inline literals by design.
})
public final class RowDetails {

	private RowDetails() {}

	private static <T> Function<String,T> none() {
		return id -> null;
	}

	/** @return The Pets table detail, for building a page. */
	public static RowDetail pet() {
		return pet(none());
	}

	/**
	 * The Pets table detail: Details, the deals that include this pet and its history.
	 *
	 * @param lookup Finds a pet by row id, or returns <jk>null</jk>.
	 * @return A new detail.
	 */
	public static RowDetail pet(Function<String,Pet> lookup) {
		return RowDetail.fromBean(Pet.class, lookup).basePath("/console/pets").title("{name}").columns(3)
			.section("Details", "id", "name", "species", "status", "price", "tags")
			.label("price", "Price (USD)")
			.tab(DetailTab.table("Deals", dealsView("pets-deals", "/console/pets/deals/rows", Labels.root())).id("deals").scopeParam("petId").countFromRows())
			.tab(DetailTab.table("History", historyView()).id("history").scopeParam("petId").countFromRows());
	}

	/** @return The Sold table detail, for building a page. */
	public static RowDetail soldPet() {
		return soldPet(none());
	}

	/**
	 * The Sold table detail: the columns that table shows.
	 *
	 * @param lookup Finds a pet by row id, or returns <jk>null</jk>.
	 * @return A new detail.
	 */
	public static RowDetail soldPet(Function<String,Pet> lookup) {
		return RowDetail.fromBean(Pet.class, lookup).key("soldPet").basePath("/console/pets").title("{name}").columns(3)
			.section("Details", "id", "name", "species", "price")
			.label("price", "Price (USD)");
	}

	/**
	 * The Accounts table detail, for building a page.
	 *
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(Labels labels) {
		return account(none(), labels);
	}

	/**
	 * The Accounts table detail: Details and the account's contacts, deals and activity.
	 *
	 * @param lookup Finds an account by row id, or returns <jk>null</jk>.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(Function<String,Account> lookup, Labels labels) {
		return RowDetail.fromBean(Account.class, lookup).basePath("/console/accounts").title("{name}").columns(3)
			.section(labels.text("petstore.accounts.tab.details"), "id", "name", "industry", "tier", "city", "region", "owner", "status", "annualRevenue", "lastActivityAt")
			.label("annualRevenue", labels.text("petstore.accounts.col.annualRevenue"))
			.label("lastActivityAt", labels.text("petstore.accounts.col.lastActivity"))
			.tab(DetailTab.table(labels.text("petstore.accounts.tab.contacts"), contactsView(labels)).id("contacts").scopeParam("accountId").countFromRows())
			.tab(DetailTab.table(labels.text("petstore.accounts.tab.deals"), dealsView("account-deals", "/console/accounts/deals/rows", labels)).id("deals").scopeParam("accountId").countFromRows())
			.tab(DetailTab.table(labels.text("petstore.accounts.tab.activity"), activityView("account-activity", "/console/accounts/activities/rows", labels)).id("activity").scopeParam("accountId").countFromRows());
	}

	/**
	 * The Contacts table detail, for building a page.
	 *
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(Labels labels) {
		return contact(none(), labels);
	}

	/**
	 * The Contacts table detail: Details, and the contact's deals and activity.
	 *
	 * <p>
	 * The Details tab leaves out the email address and phone number, which the Contacts table shows by role.
	 *
	 * @param lookup Finds a contact by row id, or returns <jk>null</jk>.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(Function<String,Contact> lookup, Labels labels) {
		return RowDetail.fromBean(Contact.class, lookup).basePath("/console/contacts").title("{firstName} {lastName}").columns(2)
			.section(labels.text("petstore.contacts.tab.details"), "id", "firstName", "lastName", "title", "primary", "owner", "status", "lastContactedAt")
			.label("lastContactedAt", labels.text("petstore.contacts.col.lastContacted"))
			.tab(DetailTab.table(labels.text("petstore.contacts.tab.deals"), dealsView("contact-deals", "/console/contacts/deals/rows", labels)).id("deals").scopeParam("contactId").countFromRows())
			.tab(DetailTab.table(labels.text("petstore.contacts.tab.activity"), activityView("contact-activity", "/console/contacts/activities/rows", labels)).id("activity").scopeParam("contactId").countFromRows());
	}

	/**
	 * The Deals table detail, with the line actions the viewer's roles allow.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail deal(List<String> roles, Labels labels) {
		return deal(none(), roles, labels);
	}

	/**
	 * The Deals table detail: Summary, the deal's lines and its activity.
	 *
	 * @param lookup Finds a deal by row id, or returns <jk>null</jk>.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail deal(Function<String,Deal> lookup, Labels labels) {
		return deal(lookup, List.of(), labels);
	}

	/**
	 * The Deals table detail, with the line actions the viewer's roles allow.
	 *
	 * @param lookup Finds a deal by row id, or returns <jk>null</jk>.
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail deal(Function<String,Deal> lookup, List<String> roles, Labels labels) {
		return RowDetail.fromBean(Deal.class, lookup).basePath("/console/deals").title("{name}").columns(2)
			.section(labels.text("petstore.deals.tab.summary"), "amount", "lineCount", "probability", "stage", "owner", "expectedClose")
			.label("amount", labels.text("petstore.deals.col.amount"))
			.label("lineCount", labels.text("petstore.deals.col.lines"))
			.label("expectedClose", labels.text("petstore.deals.col.expectedClose"))
			.tab(DetailTab.table(labels.text("petstore.lines.title"), DealsPageBuilders.linesTable(roles, labels)).id("lines").scopeParam("dealId").countFromRows())
			.tab(DetailTab.table(labels.text("petstore.deals.tab.activity"), activityView("deal-activity", "/console/deals/activities/rows", labels)).id("activity").scopeParam("dealId").countFromRows());
	}

	/** @return The Pending changes table detail. */
	public static RowDetail change() {
		return RowDetail.inline().title("Change {id}").section("Details", "id", "summary", "author", "state", "message");
	}

	/** @return The Audit table detail. */
	public static RowDetail audit() {
		return RowDetail.inline().title("{action} {entity} {entityId}")
			.section("Details", "id", "at", "actor", "action", "entity", "entityId", "detail");
	}

	/** @return The pet History table detail. */
	public static RowDetail history() {
		return RowDetail.inline().title("{action}").section("Details", "id", "at", "actor", "action", "detail");
	}

	private static TableSpec dealsView(String id, String dataUrl, Labels labels) {
		return TableSpec.create(id).rowType("Deal").dataMode(DataMode.CLIENT).dataUrl(dataUrl)
			.columns(
				Column.create("name").label(labels.text("petstore.deals.col.name")).href("/console/deals/{id}/summary").searchType(SearchType.TEXT),
				Column.create("stage").label(labels.text("petstore.deals.col.stage")).render(PillRenders.dealStage()).searchType(SearchType.ENUM),
				Column.create("amount").label(labels.text("petstore.deals.col.amount")).render(Render.of("decimal").meta("places", 2)).searchType(SearchType.NUMERIC),
				Column.create("owner").label(labels.text("petstore.deals.col.owner")).searchType(SearchType.TEXT),
				Column.create("expectedClose").label(labels.text("petstore.deals.col.expectedClose")).render("date").searchType(SearchType.TEXT));
	}

	private static TableSpec contactsView(Labels labels) {
		return TableSpec.create("account-contacts").rowType("AccountContact").dataMode(DataMode.CLIENT).dataUrl("/console/accounts/contacts/rows")
			.columns(
				Column.create("name").label(labels.text("petstore.contacts.col.name")).searchType(SearchType.TEXT),
				Column.create("title").label(labels.text("petstore.contacts.col.title")).searchType(SearchType.TEXT),
				Column.create("primary").label(labels.text("petstore.contacts.col.primary")).searchType(SearchType.BOOLEAN),
				Column.create("owner").label(labels.text("petstore.contacts.col.owner")).searchType(SearchType.TEXT),
				Column.create("status").label(labels.text("petstore.contacts.col.status")).render(PillRenders.contactStatus()).searchType(SearchType.ENUM));
	}

	static TableSpec activityView(String id, String dataUrl, Labels labels) {
		return TableSpec.create(id).rowType("Activity").dataMode(DataMode.CLIENT).dataUrl(dataUrl)
			.columns(
				Column.create("at").label(labels.text("petstore.activities.col.when")).render("timestamp").searchType(SearchType.TEXT),
				Column.create("kind").label(labels.text("petstore.activities.col.kind")).render(PillRenders.activityKind()).searchType(SearchType.ENUM),
				Column.create("subject").label(labels.text("petstore.activities.col.subject")).searchType(SearchType.TEXT),
				Column.create("actor").label(labels.text("petstore.activities.col.actor")).searchType(SearchType.TEXT),
				Column.create("done").label(labels.text("petstore.activities.col.done")).searchType(SearchType.BOOLEAN));
	}

	private static TableSpec historyView() {
		return TableSpec.create("pets-history").rowType("AuditEntry").dataMode(DataMode.CLIENT).dataUrl("/console/pets/history/rows")
			.columns(
				Column.create("at").label("When").render("timestamp").searchType(SearchType.TEXT),
				Column.create("actor").label("Actor").searchType(SearchType.TEXT),
				Column.create("action").label("Action").render(PillRenders.auditAction()).searchType(SearchType.ENUM),
				Column.create("detail").label("Detail").searchType(SearchType.TEXT));
	}
}
