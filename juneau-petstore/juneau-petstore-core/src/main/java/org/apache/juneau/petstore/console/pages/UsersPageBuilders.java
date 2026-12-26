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

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;

/**
 * Builder twin of the Users page (P11, {@code users.ftlh}).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, UsersPageBuilders.<jsm>users</jsm>());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class UsersPageBuilders {

	private UsersPageBuilders() {}

	/**
	 * P11 Users.
	 *
	 * @return The page spec.
	 */
	public static PageSpec users() {
		return PageSpec.create().tab("users").toolkit("views", "datatables-buttons", "datatables-export")
			.table(TableSpec.create("users").rowType("User").dataMode(DataMode.SERVER).dataUrl("/console/users/query")
				.operators(SearchOperatorSet.standard())
				.defaultOrder("username", Sort.ASC)
				.rowIdField("username")
				.detail(RowDetails.user())
				.columns(
					Column.create("username").label("Username").searchType(SearchType.TEXT),
					Column.create("firstName").label("First name").searchType(SearchType.TEXT),
					Column.create("lastName").label("Last name").searchType(SearchType.TEXT),
					Column.create("userStatus").label("Status").render(PillRenders.userStatus()).searchType(SearchType.ENUM))
				.columnConfig(true)
				.ribbon(Ribbons.standard().exportButtons("export-copy", "csv")
					.create(RibbonItem.dialog("add-user").title("+ Add user").symbol("plus")
						.form("/console/users/form").endpoint("/console/users").method(Method.POST).onSuccess(OnSuccess.REDRAW))
					.filter(RibbonItem.optionGroup("userStatus",
						RibbonItem.option("active").title("Active").symbol("user_check").column("userStatus").value("$eq(ACTIVE)"),
						RibbonItem.option("inactive").title("Inactive").symbol("user_x").column("userStatus").value("$eq(INACTIVE)"))
						.title("User status").deselectable(true))
					.exportOptional("excel", "pdf")
					.build())
				.rowActions(
					RowAction.create("edit").label("Edit").form("/console/users/form?username={username}").present(Present.DIALOG)
						.endpoint("/console/users/{username}").method(Method.PUT).onSuccess(OnSuccess.REDRAW),
					RowAction.create("delete").label("Delete").endpoint("/console/users/{username}").method(Method.DELETE)
						.confirm("Delete user '{username}'?").confirmLabel("Delete").tone(Tone.DANGER).onSuccess(OnSuccess.REDRAW)),
				"Users");
	}
}
