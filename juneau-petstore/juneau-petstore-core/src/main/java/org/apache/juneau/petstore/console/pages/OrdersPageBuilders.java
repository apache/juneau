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

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.TopicDecl.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;

/**
 * Builder twin of the Orders page (P5, {@code orders.ftlh}).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, OrdersPageBuilders.<jsm>orders</jsm>());
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class OrdersPageBuilders {

	/** The topic that carries live row frames to the Orders table. */
	public static final String ROWS_TOPIC = Topics.custom("petstore", "orders");

	private OrdersPageBuilders() {}

	/**
	 * P5 Orders.
	 *
	 * @return The page spec.
	 */
	public static PageSpec orders() {
		return PageSpec.create().tab("orders").toolkit("views")
			.topic(TopicDecl.of(ROWS_TOPIC).retain(false).publisher(Publisher.SERVER))
			.bridge(BridgeDecl.sse("orders-feed", "servlet:/juneau-bus/session").downstream(ROWS_TOPIC))
			.table(ordersTable(), c -> c.title("Orders").subscribes(Subscription.to(ROWS_TOPIC).as("rows")));
	}

	/**
	 * The Orders table: the page builds it, and the export endpoint reuses it so both agree on columns and limits.
	 *
	 * @return A new table spec.
	 */
	public static TableSpec ordersTable() {
		return TableSpec.create("orders").rowType("Order").dataMode(DataMode.SERVER).dataUrl("/console/orders/query").rowIdField("id").selection(SelectionDef.create("id").selectAll(true).scope(SelectionDef.Scope.PERSISTENT).labelField("id")).exportUrl("/console/orders/export").urlState("day", "window")
				.operators(SearchOperatorSet.standard())
				.freezeColumns(1).columnResize(true).responsive(true)
				.columnConfig(Map.of("tabs", List.of("columns", "sort")))
				.defaultOrder("id", Sort.ASC)
				.filterPreset(FilterPreset.create("needs-approval").label("Needs approval").filter("status", "$eq(PLACED)").sort("id", Sort.ASC))
				.filterPreset(FilterPreset.create("delivered").label("Delivered").filter("status", "$eq(DELIVERED)").sort("shipDate", Sort.DESC))
				.filterPreset(FilterPreset.create("recent").label("Recent").sort("shipDate", Sort.DESC))
				.filterPreset(FilterPreset.create("by-status").label("By status, then newest").sort("status", Sort.ASC).sort("shipDate", Sort.DESC))
				.defaultFilter("needs-approval")
				.detail(RowDetails.order())
				.columns(
					Column.create("id").label("Id").searchType(SearchType.NUMERIC),
					Column.create("petId").label("Pet").href("/console/pets/{petId}/summary").searchType(SearchType.NUMERIC).priority(3),
					Column.create("shipDate").label("Ship date").render("date").searchType(SearchType.TEXT).priority(4),
					Column.create("status").label("Status").render(PillRenders.orderStatus()).searchType(SearchType.ENUM).groupable(true).priority(2),
					Column.create("total").label("Total (USD)").render(Render.of("decimal").meta("places", 2)).searchType(SearchType.NUMERIC).aggregate(Aggregate.SUM).aggregateFormat("currency:USD").priority(5),
					Column.create("expedited").label("Expedited").searchType(SearchType.BOOLEAN).priority(6))
				.ribbon(Ribbons.standard()
					.create(RibbonItem.dialog("new-order").title("+ New order").symbol("plus")
						.form("/console/orders/new-form").endpoint("/console/orders").method(Method.POST).onSuccess(OnSuccess.REDRAW))
					.filter(RibbonItem.optionGroup("status",
						RibbonItem.option("placed").title("Placed").symbol("shopping_cart").column("status").value("$eq(PLACED)"),
						RibbonItem.option("approved").title("Approved").symbol("badge_check").column("status").value("$eq(APPROVED)"),
						RibbonItem.option("delivered").title("Delivered").symbol("truck").column("status").value("$eq(DELIVERED)"))
						.title("Order status").deselectable(true))
					.export()
					.copy()
					.build())
				.rowActions(
					RowAction.create("approve").label("Approve").endpoint("/console/orders/{id}/approve").method(Method.POST).onSuccess(OnSuccess.REDRAW)
						.visibleWhen(VisibilityRule.when("status").eq("PLACED")),
					RowAction.create("deliver").label("Deliver").endpoint("/console/orders/{id}/deliver").method(Method.POST).onSuccess(OnSuccess.REDRAW)
						.visibleWhen(VisibilityRule.when("status").eq("APPROVED")),
					RowAction.create("cancel").label("Cancel").form("/console/orders/{id}/cancel-form").present(Present.DIALOG)
						.endpoint("/console/orders/{id}").method(Method.DELETE).onSuccess(OnSuccess.REDRAW),
					RowAction.create("delete").label("Delete").endpoint("/console/orders/{id}").method(Method.DELETE)
						.confirm("Delete order '{id}'?").confirmLabel("Delete").tone(Tone.DANGER).confirmRenderer("typed").onSuccess(OnSuccess.REDRAW));
	}
}
