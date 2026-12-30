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

import static org.apache.juneau.console.views.ConsoleDsl.*;
import static org.apache.juneau.petstore.auth.PetstoreRoles.*;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.petstore.console.activities.*;
import org.apache.juneau.petstore.console.pets.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;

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

	/** The deal-stage filter of an "open" deal: neither won nor lost.  Sent to the feed as the {@code stage} parameter. */
	public static final String OPEN_STAGES = "$not($in(WON,LOST))";

	private static <T> Function<String,T> none() {
		return id -> null;
	}

	/** A store-index counter for a related tab: <jk>null</jk> (no counter, the tab counts its loaded rows) without a store. */
	private static Function<String,Integer> counter(Supplier<PetStore> store, ToIntBiFunction<PetStore,Long> count) {
		if (store == null)
			return null;
		return id -> {
			try {
				return count.applyAsInt(store.get(), Long.parseLong(id));
			} catch (@SuppressWarnings("unused") NumberFormatException e) {
				return null;
			}
		};
	}

	private static DetailTab related(String title, String id, TableSpec child, String foreignKey, Function<String,Integer> counter) {
		var t = DetailTab.related(title, child, foreignKey).id(id);
		return counter == null ? t : t.count(counter);
	}

	private static boolean isOpen(Deal d) {
		return d.getStage() != DealStage.WON && d.getStage() != DealStage.LOST;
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
		return pet(lookup, null);
	}

	/**
	 * The Pets table detail, with the deal count read from the store before the tab opens.
	 *
	 * @param lookup Finds a pet by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows the tab loads.
	 * @return A new detail.
	 */
	public static RowDetail pet(Function<String,Pet> lookup, Supplier<PetStore> store) {
		return RowDetail.fromBean(Pet.class, lookup).basePath("/console/pets").title("{name}").columns(3)
			.section("Details", "id", "name", "species", "status", "price", "tags")
			.label("price", "Price (USD)")
			.tab(related("Deals", "deals", dealsView("pets-deals", "/console/pets/deals/rows", Labels.root(), Labels.root()), "petId",
				counter(store, (st, id) -> (int)st.linesByPet(id).stream().map(DealLine::getDealId).distinct().count())).limit(10))
			.tab(DetailTab.timeline("History", AuditTimeline.def(Labels.root(), "/console/pets/{id}/history/timeline")).id("history").countFromRows());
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
		return account(List.of(), labels);
	}

	/**
	 * The Accounts table detail, for building a page, with the timeline composer the viewer's roles allow.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(List<String> roles, Labels labels) {
		return account(none(), null, roles, labels);
	}

	/**
	 * The Accounts table detail: Details and the account's contacts, deals and activity.
	 *
	 * @param lookup Finds an account by row id, or returns <jk>null</jk>.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(Function<String,Account> lookup, Labels labels) {
		return account(lookup, null, labels);
	}

	/**
	 * The Accounts table detail, with the contact and open-deal counts read from the store before a tab opens.
	 *
	 * <p>
	 * The Contacts and Open deals tabs are related-records tabs: each links to its page, filtered to the account, and
	 * the Open deals tab shows only the deals that are neither won nor lost.
	 *
	 * @param lookup Finds an account by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows each tab loads.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(Function<String,Account> lookup, Supplier<PetStore> store, Labels labels) {
		return account(lookup, store, List.of(), labels);
	}

	/**
	 * The Accounts table detail, with the timeline composer the viewer's roles allow.
	 *
	 * @param lookup Finds an account by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows each tab loads.
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail account(Function<String,Account> lookup, Supplier<PetStore> store, List<String> roles, Labels labels) {
		return RowDetail.fromBean(Account.class, lookup).basePath("/console/accounts").title("{name}").columns(3)
			.section(labels.text("petstore.accounts.tab.details"), "id", "name", "industry", "tier", "city", "region", "owner", "status", "annualRevenue", "lastActivityAt")
			.label("annualRevenue", labels.text("petstore.accounts.col.annualRevenue"))
			.label("lastActivityAt", labels.text("petstore.accounts.col.lastActivity"))
			.tab(related(labels.text("petstore.accounts.tab.contacts"), "contacts", contactsView(labels), "accountId",
				counter(store, (st, id) -> st.contactsByAccount(id).size())).limit(10).viewAll("/console/contacts"))
			.tab(related(labels.text("petstore.accounts.tab.openDeals"), "deals", dealsView("account-deals", "/console/accounts/deals/rows", labels, labels), "accountId",
				counter(store, (st, id) -> (int)st.dealsByAccount(id).stream().filter(RowDetails::isOpen).count())).filter("stage", OPEN_STAGES).limit(10).viewAll("/console/deals"))
			.tab(DetailTab.timeline(labels.text("petstore.accounts.tab.activity"), ActivityTimeline.def(labels, ActivityTimeline.Scope.ACCOUNT, "{id}", "/console/accounts/{id}/activities/timeline", roles)).id("activity").countFromRows());
	}

	/**
	 * The Contacts table detail, for building a page.
	 *
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(Labels labels) {
		return contact(List.of(), labels);
	}

	/**
	 * The Contacts table detail, for building a page, with the timeline composer the viewer's roles allow.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(List<String> roles, Labels labels) {
		return contact(none(), null, roles, labels);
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
		return contact(lookup, null, labels);
	}

	/**
	 * The Contacts table detail, with the deal count read from the store before the tab opens.
	 *
	 * @param lookup Finds a contact by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows the tab loads.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(Function<String,Contact> lookup, Supplier<PetStore> store, Labels labels) {
		return contact(lookup, store, List.of(), labels);
	}

	/**
	 * The Contacts table detail, with the timeline composer the viewer's roles allow.
	 *
	 * @param lookup Finds a contact by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows the tab loads.
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail contact(Function<String,Contact> lookup, Supplier<PetStore> store, List<String> roles, Labels labels) {
		return RowDetail.fromBean(Contact.class, lookup).basePath("/console/contacts").title("{firstName} {lastName}").columns(2)
			.section(labels.text("petstore.contacts.tab.details"), "id", "firstName", "lastName", "title", "primary", "owner", "status", "lastContactedAt")
			.label("lastContactedAt", labels.text("petstore.contacts.col.lastContacted"))
			.tab(related(labels.text("petstore.contacts.tab.deals"), "deals", dealsView("contact-deals", "/console/contacts/deals/rows", labels, labels), "contactId",
				counter(store, (st, id) -> st.dealsByContact(id).size())).limit(10).viewAll("/console/deals"))
			.tab(DetailTab.timeline(labels.text("petstore.contacts.tab.activity"), ActivityTimeline.def(labels, ActivityTimeline.Scope.CONTACT, "{id}", "/console/contacts/{id}/activities/timeline", roles)).id("activity").countFromRows());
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
		return deal(lookup, null, roles, labels);
	}

	/**
	 * The Deals table detail, with the line count read from the store before the tab opens.
	 *
	 * <p>
	 * The Lines tab is a related-records tab that keeps its row actions and its total, and adds the new-line dialog
	 * as its create button.
	 *
	 * @param lookup Finds a deal by row id, or returns <jk>null</jk>.
	 * @param store The store, or <jk>null</jk> to count the rows the tab loads.
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new detail.
	 */
	public static RowDetail deal(Function<String,Deal> lookup, Supplier<PetStore> store, List<String> roles, Labels labels) {
		return RowDetail.fromBean(Deal.class, lookup).basePath("/console/deals").title("{name}").columns(2)
			.section(labels.text("petstore.deals.tab.summary"), "amount", "lineCount", "probability", "stage", "owner", "expectedClose")
			.label("amount", labels.text("petstore.deals.col.amount"))
			.label("lineCount", labels.text("petstore.deals.col.lines"))
			.label("expectedClose", labels.text("petstore.deals.col.expectedClose"))
			.tab(linesTab(labels, store, roles))
			.tab(DetailTab.timeline(labels.text("petstore.deals.tab.activity"), ActivityTimeline.def(labels, ActivityTimeline.Scope.DEAL, "{id}", "/console/deals/{id}/activities/timeline", roles)).id("activity").countFromRows());
	}

	/** The lines tab; writers get the child table's add-line dialog behind a "+ New" button, others see the lines read-only. */
	private static DetailTab linesTab(Labels labels, Supplier<PetStore> store, List<String> roles) {
		var tab = related(labels.text("petstore.lines.title"), "lines", DealsPageBuilders.linesTable(roles, labels), "dealId", counter(store, (st, id) -> st.linesByDeal(id).size()));
		return isManager(roles) || roles.contains(REP) ? tab.create("add-line") : tab;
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

	private static TableSpec dealsView(String id, String dataUrl, Labels labels, LabelSource pillLabels) {
		return tableSpec(id).labels(labels, "petstore.deals").rowType("Deal").dataMode(DataMode.CLIENT).dataUrl(dataUrl)
			.columns(
				column("name").href("/console/deals/{id}/summary").searchType(SearchType.TEXT),
				column("stage").render(PillRenders.dealStage(pillLabels)).searchType(SearchType.ENUM),
				column("amount").render(render("decimal").meta("places", 2)).searchType(SearchType.NUMERIC),
				column("owner").searchType(SearchType.TEXT),
				column("expectedClose").render("date").searchType(SearchType.TEXT));
	}

	private static TableSpec contactsView(Labels labels) {
		return tableSpec("account-contacts").labels(labels, "petstore.contacts").rowType("AccountContact").dataMode(DataMode.CLIENT).dataUrl("/console/accounts/contacts/rows")
			.columns(
				column("name").searchType(SearchType.TEXT),
				column("title").searchType(SearchType.TEXT),
				column("primary").searchType(SearchType.BOOLEAN),
				column("owner").searchType(SearchType.TEXT),
				column("status").render(PillRenders.contactStatus(labels)).searchType(SearchType.ENUM));
	}
}
