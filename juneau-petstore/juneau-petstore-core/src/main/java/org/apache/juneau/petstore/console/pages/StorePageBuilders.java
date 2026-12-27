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

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.console.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.views.RowAction.*;
import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.console.widgets.*;

/**
 * Builder twin of the Store page (P1, {@code store.ftlh}).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> <jsm>twin</jsm>(<jv>req</jv>, StorePageBuilders.<jsm>store</jsm>(QuickStats.<jsm>of</jsm>(store())));
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Page-definition ids and labels repeat as inline literals by design.
})
public final class StorePageBuilders {

	private StorePageBuilders() {}

	/**
	 * The Store page's quick-stat tiles, shared by both render paths.
	 *
	 * <h2 class='section'>Example:</h2>
	 * <p class='bjava'>
	 * 	<jk>var</jk> <jv>qs</jv> = QuickStats.<jsm>of</jsm>(<jv>store</jv>);
	 * </p>
	 *
	 * @param available Available pets.
	 * @param pending Pending pets.
	 * @param sold Sold pets.
	 * @param ordersPlaced Placed orders.
	 * @param ordersApproved Approved orders.
	 * @param ordersDelivered Delivered orders.
	 * @param petTotal All pets, the inventory meter's maximum.
	 * @param deliveredTrend Delivered orders per day over the last {@link #TREND_DAYS} days, oldest first; the trend tile's series.
	 * @param revenueTrend Revenue per day over the last {@link #TREND_DAYS} days, oldest first; the stat card's series.
	 */
	public record QuickStats(long available, long pending, long sold, long ordersPlaced, long ordersApproved, long ordersDelivered, long petTotal,
			List<Long> deliveredTrend, List<Double> revenueTrend) {

		/** The number of days the delivered-orders trend tile covers. */
		public static final int TREND_DAYS = 14;

		/**
		 * Counts the tiles from the store.
		 *
		 * @param store The store.
		 * @return The tiles.
		 */
		public static QuickStats of(PetStore store) {
			var pets = store.getPets();
			var orders = store.getOrders();
			return new QuickStats(count(pets, PetStatus.AVAILABLE), count(pets, PetStatus.PENDING), count(pets, PetStatus.SOLD),
				count(orders, OrderStatus.PLACED), count(orders, OrderStatus.APPROVED), count(orders, OrderStatus.DELIVERED), pets.size(),
				deliveredPerDay(store, orders), new ArrayList<>(revenuePerDay(store, TREND_DAYS).values()));
		}

		/** The sum of {@link #deliveredTrend()}: the trend tile's value. */
		public long deliveredRecently() {
			return deliveredTrend.stream().mapToLong(Long::longValue).sum();
		}

		/** The stat card's value: revenue over the last seven days. */
		public double revenueThisWeek() {
			return round(revenueTrend.subList(revenueTrend.size() - 7, revenueTrend.size()).stream().mapToDouble(Double::doubleValue).sum());
		}

		/** The stat card's prior: revenue over the seven days before those. */
		public double revenueLastWeek() {
			return round(revenueTrend.subList(revenueTrend.size() - 14, revenueTrend.size() - 7).stream().mapToDouble(Double::doubleValue).sum());
		}

		private static double round(double v) {
			return Math.round(v * 100) / 100d;
		}

		/**
		 * Revenue from delivered orders per day, oldest first, ending today.
		 *
		 * @param store The store.
		 * @param days How many days to cover.
		 * @return Day ({@code yyyy-MM-dd}) to revenue, in order.
		 */
		public static Map<String,Double> revenuePerDay(PetStore store, int days) {
			var today = LocalDate.ofInstant(store.clock().instant(), ZoneOffset.UTC);
			var totals = new HashMap<String,Double>();
			for (var o : store.getOrders()) {
				if (o.getStatus() == OrderStatus.DELIVERED) {
					var p = store.getPet(o.getPetId());
					if (p != null)
						totals.merge(o.getShipDate(), (double)p.getPrice(), Double::sum);
				}
			}
			var rows = new LinkedHashMap<String,Double>();
			for (var i = days - 1; i >= 0; i--) {
				var day = today.minusDays(i).toString();
				rows.put(day, round(totals.getOrDefault(day, 0d)));
			}
			return rows;
		}

		private static List<Long> deliveredPerDay(PetStore store, Collection<Order> orders) {
			var today = LocalDate.ofInstant(store.clock().instant(), ZoneOffset.UTC);
			var byDay = new HashMap<String,Long>();
			for (var o : orders)
				if (o.getStatus() == OrderStatus.DELIVERED)
					byDay.merge(o.getShipDate(), 1L, Long::sum);
			var days = new ArrayList<Long>();
			for (var i = TREND_DAYS - 1; i >= 0; i--)
				days.add(byDay.getOrDefault(today.minusDays(i).toString(), 0L));
			return List.copyOf(days);
		}

		private static long count(Collection<Pet> pets, PetStatus status) {
			return pets.stream().filter(x -> x.getStatus() == status).count();
		}

		private static long count(Collection<Order> orders, OrderStatus status) {
			return orders.stream().filter(x -> x.getStatus() == status).count();
		}
	}

	/** The store strip: three status tiles, an order breakdown, and an inventory meter (a tile when there are no pets). */
	private static QuickStat[] storeQuickStats(QuickStats qs) {
		var inventory = qs.petTotal() > 0
			? QuickStat.meter("inventory", "Inventory", qs.available(), qs.petTotal()).text(qs.available() + " of " + qs.petTotal())
			: QuickStat.of("inventory", "Inventory", "0 of 0");
		return new QuickStat[] {
			QuickStat.of("available", "Available", qs.available()),
			QuickStat.of("pending", "Pending", qs.pending()),
			QuickStat.of("sold", "Sold", qs.sold()),
			QuickStat.segmented("orders", "Orders").segment("Placed", qs.ordersPlaced())
				.segment("Approved", qs.ordersApproved(), StatusTone.INFO).segment("Delivered", qs.ordersDelivered(), StatusTone.SUCCESS),
			inventory,
			QuickStat.trend("delivered-trend", "Delivered, last " + QuickStats.TREND_DAYS + " days").value(qs.deliveredRecently()).series(qs.deliveredTrend())
		};
	}

	/**
	 * P1 Store.
	 *
	 * @param qs The quick-stat tiles.
	 * @return The page spec.
	 */
	public static PageSpec store(QuickStats qs) {
		return PageSpec.create().tab("store").toolkit("views", "datatables-buttons", "datatables-export").init("/console/dev/cards/petstore-cards.js")
			.html("welcome", "Welcome to the petstore", """
				<div class="jc-prose"><p>Browse pets, place orders and review what changed. Every page here is built from the same
				Juneau console pieces your own app can use.</p>
				<p data-slot="welcome-note">Signed in as a guest.</p></div>""")
			.card(StatDef.create("revenue-stat").title("Revenue, last 7 days").value(qs.revenueThisWeek()).prior(qs.revenueLastWeek()).series(qs.revenueTrend()).toCardSpec())
			.card(SwitcherDef.create("store-sw").style(SwitcherDef.STYLE_SLIDER).initialView("recent")
				.view("recent", "Recent orders", v -> v.section(SwitcherCards.table(recentOrders(qs))))
				.view("revenue", "Revenue", v -> v
					.section("chart", "Chart", ChartDef.line("revenue-chart").src("/console/store/stats/revenue")
						.x("day", null, "Day").series("revenue", "Revenue").a11y("Line chart of revenue per day", true).toCardSpec())
					.section("data", "Data", dataCard("revenue-data", "/console/store/stats/revenue", "day", "Day", "revenue", "Revenue").body("columns", revenueColumns()))
					.initialSection("chart"))
				.view("orders", "Orders", v -> v
					.section("chart", "Chart", ChartDef.line("orders-trend").src("/console/store/stats/daily")
						.x("day", null, "Day").series("placed", "Placed").series("delivered", "Delivered", "ok")
						.onClickHref("/console/orders?state=day({day})").a11y("Line chart of orders placed and delivered per day", true).toCardSpec())
					.section("data", "Data", dataCard("orders-data", "/console/store/stats/daily", "day", "Day", "placed", "Placed", "delivered", "Delivered"))
					.initialSection("chart"))
				.view("pets", "Pets", v -> v
					.section("species", "Species", ChartDef.donut("by-species").src("/console/store/stats/species")
						.label("species").value("count").center("total").dataTab().a11y("Donut chart of pets by species", true).toCardSpec())
					.section("status", "Status", ChartDef.bar("by-status").src("/console/store/stats/status")
						.x("status").series("count", "Pets").dataTab().a11y("Bar chart of pets by status", true).toCardSpec())
					.section("treemap", "Treemap", ChartDef.treemap("pets-map").src("/console/store/stats/pets")
						.groupBy("species", "status").label("name")
						.colorBy("status", ChartDef.legendItem("AVAILABLE", "Available", "ok"),
							ChartDef.legendItem("PENDING", "Pending", "warning"),
							ChartDef.legendItem("SOLD", "Sold", null))
						.tileFields("id", "name", "species", "status")
						.onClickAction(PetsPageBuilders.editPetAction(OnSuccess.REDRAW)).dataTab().a11y("Treemap of pets grouped by species and status", true).toCardSpec())
					.initialSection("species"))
				.view("hours", "Store hours", v -> v.section(CardSpec.html("hours").title("Store hours").src("/console/store/fragments/hours")))
				.toCardSpec());
	}

	/** The Recent orders table: ribbon, row details and the quick-stat strip. */
	private static TableSpec recentOrders(QuickStats qs) {
		return TableSpec.create("stats").rowType("Order").dataMode(DataMode.CLIENT).dataUrl("/console/store/recent-orders")
				.detail(RowDetails.order())
				.columns(
					Column.create("id").label("Order").href("/console/pets/{petId}/orders/{id}"),
					Column.create("petId").label("Pet").href("/console/pets/{petId}/summary"),
					Column.create("shipDate").label("Ship date").render("date"),
					Column.create("status").label("Status").render(PillRenders.orderStatus()))
				.columnConfig(true)
				.ribbon(Ribbons.standard().exportButtons("export-copy", "csv")
					.create(RibbonItem.dialog("new-order").title("+ New order").symbol("plus")
						.form("/console/orders/new-form").endpoint("/console/orders").method(Method.POST).onSuccess(OnSuccess.REDRAW))
					.exportOptional("excel", "pdf")
					.build())
				.quickStats("store", storeQuickStats(qs));
	}

	/** The revenue data columns: the day, the revenue and a spark cell drawn from the trailing seven days. */
	private static List<Map<String,Object>> revenueColumns() {
		return List.of(
			new LinkedHashMap<>(Map.of("key", "day", "label", "Day")),
			new LinkedHashMap<>(Map.of("key", "revenue", "label", "Revenue")),
			new LinkedHashMap<>(Map.of("key", "trend", "label", "7-day trend", "render", Map.of("id", "spark"))));
	}

	/** A datatables card for a nested switcher view: client-side rows from {@code dataUrl}, one plain column per {@code key,label} pair. */
	private static CardSpec dataCard(String id, String dataUrl, String...keyLabelPairs) {
		var columns = new ArrayList<Map<String,Object>>();
		for (var i = 0; i < keyLabelPairs.length; i += 2)
			columns.add(new LinkedHashMap<>(Map.of("key", keyLabelPairs[i], "label", keyLabelPairs[i + 1])));
		return CardSpec.of("datatables", id).body("dataMode", "client").body("dataUrl", dataUrl).body("columns", columns);
	}
}
