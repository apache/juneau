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
package org.apache.juneau.petstore.console.search;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.console.views.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.accounts.*;
import org.apache.juneau.petstore.console.contacts.*;
import org.apache.juneau.petstore.console.deals.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.server.*;

/**
 * Builds the {@link SearchDef} behind the console's header search.
 *
 * <p>
 * Each of the four sources reads the same store lookups and the same view beans as the matching table's own query
 * endpoint, so the viewer sees exactly the rows (and the masked values) that table shows.  Matching is a
 * case-insensitive substring test, so the query text is data: {@code %}, {@code _} and quotes match themselves.
 *
 * <p>
 * Accounts and Contacts have no page of their own per row, so their hits open the list with the table's search box
 * filled in ({@code ?state=search(...)}).  Deals and Pets open their summary pages.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// In the console resource, which implements SearchMixin.</jc>
 * 	<ja>@Override</ja> <jk>public</jk> SearchDef searchDef() { <jk>return</jk> PetstoreSearch.<jsm>def</jsm>(<jk>this</jk>::store); }
 * </p>
 */
public final class PetstoreSearch {

	private static final String SEP = " \u00b7 ";

	private PetstoreSearch() {}

	/**
	 * Builds the search definition.
	 *
	 * @param store Supplies the shared store.
	 * @return The definition: Accounts, Deals, Contacts and Pets, in that order.
	 */
	public static SearchDef def(Supplier<PetStore> store) {
		return SearchDef.create().minChars(2).limit(5)
			.source(SearchSource.of("accounts", "Accounts", r -> text(r, "petstore.search.group.accounts"), (r, q, n) -> accounts(store.get(), r, q)))
			.source(SearchSource.of("deals", "Deals", r -> text(r, "petstore.search.group.deals"), (r, q, n) -> deals(store.get(), r, q)))
			.source(SearchSource.of("contacts", "Contacts", r -> text(r, "petstore.search.group.contacts"), (r, q, n) -> contacts(store.get(), r, q)))
			.source(SearchSource.of("pets", "Pets", r -> text(r, "petstore.search.group.pets"), (r, q, n) -> pets(store.get(), r, q)))
			.build();
	}

	private static String text(RestRequest req, String key) {
		return PetstoreConsolePage.labels(req).text(key);
	}

	private static List<SearchHit> accounts(PetStore store, RestRequest req, String q) {
		var labels = PetstoreConsolePage.labels(req);
		var canEdit = PetstoreRoles.isManager(ConsoleWrites.roles(req));
		var out = new ArrayList<SearchHit>();
		store.getAccounts().stream().sorted(Comparator.comparingLong(Account::getId)).map(a -> AccountView.of(a, canEdit)).forEach(a -> {
			if (matches(q, a.name(), a.city()))
				out.add(new SearchHit(String.valueOf(a.id()), a.name(), join(labels, "petstore.search.industry.", a.industry(), a.city()), listHref("/console/accounts", a.name())));
		});
		return out;
	}

	private static List<SearchHit> deals(PetStore store, RestRequest req, String q) {
		var labels = PetstoreConsolePage.labels(req);
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		var out = new ArrayList<SearchHit>();
		store.getDeals().stream().sorted(Comparator.comparingLong(Deal::getId)).forEach(d -> {
			var account = store.getAccount(d.getAccountId());
			var v = DealView.of(d, account == null ? "" : account.getName(), contactName(store, d.getContactId()), roles, user);
			if (matches(q, v.name(), v.accountName()))
				out.add(new SearchHit(String.valueOf(v.id()), v.name(), join(v.accountName(), v.stage() == null ? null : labels.text("petstore.deals.stage." + lower(v.stage().name()))),
					"/console/deals/" + v.id() + "/summary"));
		});
		return out;
	}

	private static List<SearchHit> contacts(PetStore store, RestRequest req, String q) {
		var roles = ConsoleWrites.roles(req);
		var user = ConsoleWrites.currentUser(req);
		var out = new ArrayList<SearchHit>();
		store.getContacts().stream().sorted(Comparator.comparingLong(Contact::getId)).forEach(c -> {
			var account = store.getAccount(c.getAccountId());
			var v = ContactView.of(c, account == null ? "" : account.getName(), roles, user);
			var name = (v.firstName() + " " + v.lastName()).trim();
			// The masked email a viewer sees cannot match, so a viewer finds contacts by name only.
			if (matches(q, v.firstName(), v.lastName(), name, v.email()))
				out.add(new SearchHit(String.valueOf(v.id()), name, join(v.title(), v.accountName()), listHref("/console/contacts", name)));
		});
		return out;
	}

	private static List<SearchHit> pets(PetStore store, RestRequest req, String q) {
		var labels = PetstoreConsolePage.labels(req);
		var out = new ArrayList<SearchHit>();
		store.getPets().stream().sorted(Comparator.comparingLong(Pet::getId)).forEach(p -> {
			var species = p.getSpecies() == null ? null : labels.text("petstore.search.species." + lower(p.getSpecies().name()));
			if (matches(q, p.getName(), species, p.getSpecies() == null ? null : p.getSpecies().name()))
				out.add(new SearchHit(String.valueOf(p.getId()), p.getName(),
					join(species, p.getStatus() == null ? null : labels.text("petstore.search.status." + lower(p.getStatus().name()))), "/console/pets/" + p.getId() + "/summary"));
		});
		return out;
	}

	private static String contactName(PetStore store, long id) {
		var c = store.getContact(id);
		return c == null ? "" : (c.getFirstName() + " " + c.getLastName()).trim();
	}

	private static String join(Labels labels, String prefix, Enum<?> value, String second) {
		return join(value == null ? null : labels.text(prefix + lower(value.name())), second);
	}

	private static String join(String first, String second) {
		if (ib(first))
			return ib(second) ? null : second;
		return ib(second) ? first : first + SEP + second;
	}

	/** A case-insensitive substring test of the query against any of the values. */
	private static boolean matches(String q, String... values) {
		var needle = lower(q);
		for (var v : values)
			if (v != null && lower(v).contains(needle))
				return true;
		return false;
	}

	private static String lower(String s) {
		return s.toLowerCase(Locale.ROOT);
	}

	/** The list page with its search box filled in; the text is escaped the way the page's URL-state codec reads it. */
	static String listHref(String page, String text) {
		var sb = new StringBuilder(page).append("?state=search(");
		for (var ch : text.toCharArray()) {
			if (";(),=%".indexOf(ch) >= 0)
				sb.append("%25").append(String.format("%02X", (int)ch));
			else if ("&#+ ".indexOf(ch) >= 0)
				sb.append('%').append(String.format("%02X", (int)ch));
			else
				sb.append(ch);
		}
		return sb.append(')').toString();
	}
}
