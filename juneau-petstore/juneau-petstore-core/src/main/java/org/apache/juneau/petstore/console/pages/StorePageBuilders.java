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
import java.util.function.*;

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
	 * The Store page's tiles, aggregated from the store once per request and shared by both render paths.
	 *
	 * <h2 class='section'>Example:</h2>
	 * <p class='bjava'>
	 * 	<jk>var</jk> <jv>qs</jv> = QuickStats.<jsm>of</jsm>(<jv>store</jv>);
	 * </p>
	 *
	 * @param available Available pets.
	 * @param pending Pending pets.
	 * @param sold Sold pets.
	 * @param petTotal All pets, the inventory meter's maximum.
	 * @param lead Deals at the lead stage.
	 * @param qualified Deals at the qualified stage.
	 * @param proposal Deals at the proposal stage.
	 * @param negotiation Deals at the negotiation stage.
	 * @param wonTrend Amount of deals won per day over the last {@link #TREND_DAYS} days, oldest first; the stat card's series.
	 * @param createdTrend Deals created per day over the last {@link #TREND_DAYS} days, oldest first; the trend tile's series.
	 */
	public record QuickStats(long available, long pending, long sold, long petTotal, long lead, long qualified, long proposal, long negotiation,
			List<Double> wonTrend, List<Long> createdTrend) {

		/** The number of days the trend tiles cover. */
		public static final int TREND_DAYS = 14;

		/**
		 * Aggregates the tiles from the store.
		 *
		 * @param store The store.
		 * @return The tiles.
		 */
		public static QuickStats of(PetStore store) {
			var pets = store.getPets();
			var deals = store.getDeals();
			return new QuickStats(count(pets, PetStatus.AVAILABLE), count(pets, PetStatus.PENDING), count(pets, PetStatus.SOLD), pets.size(),
				count(deals, DealStage.LEAD), count(deals, DealStage.QUALIFIED), count(deals, DealStage.PROPOSAL), count(deals, DealStage.NEGOTIATION),
				new ArrayList<>(wonPerDay(store, TREND_DAYS).values()), createdPerDay(store));
		}

		/** The sum of {@link #createdTrend()}: the trend tile's value. */
		public long createdRecently() {
			return createdTrend.stream().mapToLong(Long::longValue).sum();
		}

		/** The stat card's value: the amount of deals won over the last seven days. */
		public double revenueThisWeek() {
			return round(wonTrend.subList(wonTrend.size() - 7, wonTrend.size()).stream().mapToDouble(Double::doubleValue).sum());
		}

		/** The stat card's prior: the amount of deals won over the seven days before those. */
		public double revenueLastWeek() {
			return round(wonTrend.subList(wonTrend.size() - 14, wonTrend.size() - 7).stream().mapToDouble(Double::doubleValue).sum());
		}

		private static double round(double v) {
			return Math.round(v * 100) / 100d;
		}

		/**
		 * The amount of won deals per day, oldest first, ending today.
		 *
		 * <p>
		 * A deal counts on the day it reached the won stage.
		 *
		 * @param store The store.
		 * @param days How many days to cover.
		 * @return Day ({@code yyyy-MM-dd}) to the sum of won deal amounts, in order.
		 */
		public static Map<String,Double> wonPerDay(PetStore store, int days) {
			var totals = new HashMap<String,Double>();
			for (var d : store.getDeals())
				if (d.getStage() == DealStage.WON && d.getStageChangedAt() != null)
					totals.merge(day(d.getStageChangedAt()), d.getAmount(), Double::sum);
			return perDay(store, days, totals, 0d, QuickStats::round);
		}

		/**
		 * The number of won deals per day, oldest first, ending today.
		 *
		 * @param store The store.
		 * @param days How many days to cover.
		 * @return Day ({@code yyyy-MM-dd}) to the number of deals won that day, in order.
		 */
		public static Map<String,Long> wonCountPerDay(PetStore store, int days) {
			var counts = new HashMap<String,Long>();
			for (var d : store.getDeals())
				if (d.getStage() == DealStage.WON && d.getStageChangedAt() != null)
					counts.merge(day(d.getStageChangedAt()), 1L, Long::sum);
			return perDay(store, days, counts, 0L, x -> x);
		}

		/**
		 * The number of created deals per day, oldest first, ending today.
		 *
		 * @param store The store.
		 * @param days How many days to cover.
		 * @return Day ({@code yyyy-MM-dd}) to the number of deals created that day, in order.
		 */
		public static Map<String,Long> createdCountPerDay(PetStore store, int days) {
			var counts = new HashMap<String,Long>();
			for (var d : store.getDeals())
				if (d.getCreatedAt() != null)
					counts.merge(day(d.getCreatedAt()), 1L, Long::sum);
			return perDay(store, days, counts, 0L, x -> x);
		}

		/**
		 * The amount won per species, from the lines of won deals.
		 *
		 * @param store The store.
		 * @return Species name to the sum of won line totals, in species order; species with no won lines are left out.
		 */
		public static Map<String,Double> wonBySpecies(PetStore store) {
			var totals = new EnumMap<Species,Double>(Species.class);
			for (var d : store.getDeals())
				if (d.getStage() == DealStage.WON)
					for (var l : store.linesByDeal(d.getId()))
						if (l.getSpecies() != null)
							totals.merge(l.getSpecies(), l.getLineTotal(), Double::sum);
			var rows = new LinkedHashMap<String,Double>();
			totals.forEach((k, v) -> rows.put(k.name(), round(v)));
			return rows;
		}

		private static <T> Map<String,T> perDay(PetStore store, int days, Map<String,T> byDay, T zero, UnaryOperator<T> fix) {
			var today = LocalDate.ofInstant(store.clock().instant(), ZoneOffset.UTC);
			var rows = new LinkedHashMap<String,T>();
			for (var i = days - 1; i >= 0; i--) {
				var day = today.minusDays(i).toString();
				rows.put(day, fix.apply(byDay.getOrDefault(day, zero)));
			}
			return rows;
		}

		private static String day(Instant at) {
			return LocalDate.ofInstant(at, ZoneOffset.UTC).toString();
		}

		private static List<Long> createdPerDay(PetStore store) {
			return List.copyOf(createdCountPerDay(store, TREND_DAYS).values());
		}

		private static long count(Collection<Pet> pets, PetStatus status) {
			return pets.stream().filter(x -> x.getStatus() == status).count();
		}

		private static long count(Collection<Deal> deals, DealStage stage) {
			return deals.stream().filter(x -> x.getStage() == stage).count();
		}
	}

	/** The store strip: three pet status tiles, the open pipeline by stage, and an inventory meter (a tile when there are no pets). */
	private static QuickStat[] storeQuickStats(QuickStats qs) {
		var inventory = qs.petTotal() > 0
			? QuickStat.meter("inventory", "Inventory", qs.available(), qs.petTotal()).text(qs.available() + " of " + qs.petTotal())
			: QuickStat.of("inventory", "Inventory", "0 of 0");
		return new QuickStat[] {
			QuickStat.of("available", "Available", qs.available()),
			QuickStat.of("pending", "Pending", qs.pending()),
			QuickStat.of("sold", "Sold", qs.sold()),
			QuickStat.segmented("pipeline", "Open pipeline").segment("Lead", qs.lead())
				.segment("Qualified", qs.qualified(), StatusTone.INFO).segment("Proposal", qs.proposal(), StatusTone.INFO)
				.segment("Negotiation", qs.negotiation(), StatusTone.WARNING),
			inventory,
			QuickStat.trend("created-trend", "Created, last " + QuickStats.TREND_DAYS + " days").value(qs.createdRecently()).series(qs.createdTrend())
		};
	}

	/**
	 * P1 Store.
	 *
	 * @param qs The tiles.
	 * @return The page spec.
	 */
	public static PageSpec store(QuickStats qs) {
		return PageSpec.create().tab("store").toolkit("views", "datatables-buttons", "datatables-export").init("/console/dev/cards/petstore-cards.js")
			.html("welcome", "Welcome to the petstore", """
				<div class="jc-prose"><p>Browse pets and deals, and review what changed. Every page here is built from the same
				Juneau console pieces your own app can use.</p>
				<p data-slot="welcome-note">Signed in as a guest.</p></div>""")
			.card(StatDef.create("revenue-stat").title("Revenue, last 7 days").value(qs.revenueThisWeek()).prior(qs.revenueLastWeek()).series(qs.wonTrend()).toCardSpec())
			.card(SwitcherDef.create("store-sw").style(SwitcherDef.STYLE_SLIDER).initialView("recent")
				.view("recent", "Recent deals", v -> v.section(SwitcherCards.table(recentDeals(qs))))
				.view("revenue", "Revenue", v -> v
					.section("chart", "Chart", ChartDef.line("revenue-chart").src("/console/store/stats/revenue")
						.x("day", null, "Day").series("revenue", "Revenue").a11y("Line chart of won deal amounts per day", true).toCardSpec())
					.section("species", "By species", ChartDef.treemap("won-map").src("/console/store/stats/won-species")
						.groupBy("species").label("species").size("total").dataTab().a11y("Treemap of won line totals by species", true).toCardSpec())
					.section("data", "Data", dataCard("revenue-data", "/console/store/stats/revenue", "day", "Day", "revenue", "Revenue").body("columns", revenueColumns()))
					.initialSection("chart"))
				.view("deals", "Deals", v -> v
					.section("chart", "Chart", ChartDef.line("deals-trend").src("/console/store/stats/daily")
						.x("day", null, "Day").series("created", "Created").series("won", "Won", "ok")
						.a11y("Line chart of deals created and won per day", true).toCardSpec())
					.section("data", "Data", dataCard("deals-data", "/console/store/stats/daily", "day", "Day", "created", "Created", "won", "Won"))
					.initialSection("chart"))
				.view("pipeline", "Pipeline", v -> v.section(ChartDef.bar("by-stage").src("/console/store/stats/pipeline")
					.x("stage").series("count", "Deals").dataTab().a11y("Bar chart of open deals by stage", true).toCardSpec()))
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

	/** The Recent deals table: ribbon and the quick-stat strip. */
	private static TableSpec recentDeals(QuickStats qs) {
		return TableSpec.create("stats").rowType("Deal").dataMode(DataMode.CLIENT).dataUrl("/console/store/recent-deals")
				.columns(
					Column.create("name").label("Deal").href("/console/deals/{id}/summary"),
					Column.create("stage").label("Stage").render(PillRenders.dealStage()),
					Column.create("amount").label("Amount (USD)").render(Render.of("decimal").meta("places", 2)),
					Column.create("createdAt").label("Created").render("date"))
				.columnConfig(true)
				.ribbon(Ribbons.standard().exportButtons("export-copy", "csv").exportOptional("excel", "pdf").build())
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
