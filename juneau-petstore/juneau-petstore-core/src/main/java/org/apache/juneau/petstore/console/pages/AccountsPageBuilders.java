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

/**
 * Builder-only Accounts page ({@code /console/accounts}): a server-mode table of the customer businesses.
 *
 * <p>
 * Only a manager may write an account, so the create dialog and the edit and delete row actions are left out of the
 * table for every other role.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, AccountsPageBuilders.<jsm>accounts</jsm>(ConsoleWrites.<jsm>roles</jsm>(<jv>req</jv>), <jsm>labels</jsm>(<jv>req</jv>)));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class AccountsPageBuilders {

	private AccountsPageBuilders() {}

	/**
	 * The Accounts page.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return The page spec.
	 */
	public static PageSpec accounts(List<String> roles, Labels labels) {
		return PageSpec.create().tab("accounts").toolkit("views", "datatables-buttons", "datatables-export")
			.facts(Map.of("viewer", Map.of("roles", roles)))
			.table(accountsTable(roles, labels), labels.text("petstore.accounts.title"));
	}

	/**
	 * The Accounts table: the page builds it, and the query, row and export endpoints reuse it so all of them agree on
	 * columns, labels and limits.
	 *
	 * @param roles The viewer's roles.
	 * @param labels The label lookup for the request language.
	 * @return A new table spec.
	 */
	public static TableSpec accountsTable(List<String> roles, Labels labels) {
		var manager = isManager(roles);
		var ribbon = Ribbons.standard().exportButtons("export-copy", "csv");
		if (manager)
			ribbon.create(RibbonItem.dialog("add-account").title(labels.text("petstore.accounts.add")).symbol("plus")
				.form("/console/accounts/form").endpoint("/console/accounts").method(Method.POST).onSuccess(OnSuccess.REDRAW));
		var t = TableSpec.create("accounts").rowType("Account").dataMode(DataMode.SERVER).rowIdField("id").dataUrl("/console/accounts/query")
			.columnConfig(true)
			.operators(SearchOperatorSet.standard())
			.defaultOrder("name", Sort.ASC)
			.filterPreset(FilterPreset.create("all").label(labels.text("petstore.accounts.preset.all")).sort("name", Sort.ASC))
			.filterPreset(FilterPreset.create("gold").label(labels.text("petstore.accounts.preset.gold")).filter("tier", "$eq(GOLD)").sort("name", Sort.ASC))
			.filterPreset(FilterPreset.create("dormant").label(labels.text("petstore.accounts.preset.dormant")).filter("status", "$eq(DORMANT)").sort("name", Sort.ASC))
			.defaultFilter("all")
			.detail(RowDetails.account(labels))
			.columns(
				Column.create("name").label(labels.text("petstore.accounts.col.name")).searchType(SearchType.TEXT),
				Column.create("industry").label(labels.text("petstore.accounts.col.industry")).render(Render.pill().categorical()).searchType(SearchType.ENUM),
				Column.create("tier").label(labels.text("petstore.accounts.col.tier")).render(PillRenders.accountTier()).searchType(SearchType.ENUM),
				Column.create("city").label(labels.text("petstore.accounts.col.city")).searchType(SearchType.TEXT),
				Column.create("region").label(labels.text("petstore.accounts.col.region")).searchType(SearchType.TEXT),
				Column.create("owner").label(labels.text("petstore.accounts.col.owner")).searchType(SearchType.TEXT),
				Column.create("status").label(labels.text("petstore.accounts.col.status")).render(PillRenders.accountStatus()).searchType(SearchType.ENUM),
				Column.create("annualRevenue").label(labels.text("petstore.accounts.col.annualRevenue")).render(Render.of("decimal").meta("places", 2)).searchType(SearchType.NUMERIC)
					.aggregate(Aggregate.SUM).aggregateFormat("currency:USD"),
				Column.create("lastActivityAt").label(labels.text("petstore.accounts.col.lastActivity")).render("timestamp").searchType(SearchType.TEXT))
			.ribbon(ribbon.build());
		if (manager)
			t.rowActions(
				RowAction.create("edit").label(labels.text("petstore.accounts.action.edit")).form("/console/accounts/form?id={id}").present(Present.DIALOG)
					.endpoint("/console/accounts/{id}").method(Method.PUT).onSuccess(OnSuccess.MERGE_ROW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)),
				RowAction.create("delete").label(labels.text("petstore.accounts.action.delete")).endpoint("/console/accounts/{id}").method(Method.DELETE)
					.confirm(labels.text("petstore.accounts.action.deleteConfirm")).confirmLabel(labels.text("petstore.accounts.action.delete")).tone(Tone.DANGER).onSuccess(OnSuccess.REDRAW)
					.visibleWhen(VisibilityRule.when("canEdit").eq(true)));
		return t;
	}
}
