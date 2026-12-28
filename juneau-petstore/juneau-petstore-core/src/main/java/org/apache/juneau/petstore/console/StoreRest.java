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
package org.apache.juneau.petstore.console;

import java.util.*;
import java.util.stream.*;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.console.pages.StorePageBuilders.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.rest.server.view.freemarker.*;

/**
 * The Store page, the petstore dashboard, and the feeds its charts, tiles and fragments read.
 *
 * <p>
 * The page is {@code store.ftlh}, with a builder twin at {@code ?builder}.  The feeds are read-only JSON over the
 * live store, and the revenue tile counts days by the store's clock in UTC.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@RestGet</ja>(path=<js>"/"</js>)
 * 	<jk>public</jk> View page() { <jk>return</jk> FreemarkerView.<jsm>of</jsm>(<js>"store.ftlh"</js>); }
 * </p>
 * <p class='bcode'>
 * 	&lt;@page tab="store" toolkit="views"&gt;
 * 	  &lt;@card id="welcome" title="Welcome to the petstore"&gt;&lt;div class="jc-prose"&gt;...&lt;/div&gt;&lt;/@card&gt;
 * 	  &lt;@card type="chart" id="by-status" title="Pets by status" src="/console/store/stats/status"&gt;
 * 	  { kind: 'bar', x: { field: 'status' }, series: [ { field: 'count', label: 'Pets' } ] }
 * 	  &lt;/@card&gt;
 * 	&lt;/@page&gt;
 * </p>
 * <p class='bcode'>
 * 	GET /console/store                   the page
 * 	GET /console/store/recent-deals      the most recently created deals
 * 	GET /console/store/stats/daily       {day, created, won} deals per day
 * 	GET /console/store/stats/revenue     {day, revenue, trend} won deal amount per day
 * 	GET /console/store/stats/pipeline    {stage, count} for each open stage
 * 	GET /console/store/stats/won-species {species, total} won line totals
 * 	GET /console/store/stats/species     {species, count} for each species
 * 	GET /console/store/stats/status      {status, count} for each status
 * 	GET /console/store/stats/pets        {id, name, species, status} for each pet
 * 	GET /console/store/fragments/hours   the opening hours, as markup only
 * </p>
 * <p class='bcode'>
 * 	&lt;@badge id="pending" src="/console/pets/changes/pending" href="/console/pets/changes" refreshMs=60000/&gt;
 * </p>
 */
@Rest(path="/store", title="Store")
@SuppressWarnings({
	"java:S110", // Inheritance depth comes from the BasicRestServlet hierarchy, not this page.
	"java:S1192" // Wire-format keys repeat across the stats endpoints.
})
public class StoreRest extends PetstoreConsolePage {

	private static final long serialVersionUID = 1L;

	private static final int RECENT = 50;

	/**
	 * Renders the Store page.
	 *
	 * @param req The request; {@code ?builder} renders the builder twin.
	 * @return The page view.
	 */
	@RestGet(path="/")
	public View page(RestRequest req) {
		// One aggregation per request; both render paths read the same tiles.
		var qs = QuickStats.of(store());
		if (builder(req))
			return twin(req, StorePageBuilders.store(qs));
		return FreemarkerView.of("store.ftlh")
			.attr("qsAvailable", qs.available()).attr("qsPending", qs.pending()).attr("qsSold", qs.sold()).attr("qsPetTotal", qs.petTotal())
			.attr("qsLead", qs.lead()).attr("qsQualified", qs.qualified()).attr("qsProposal", qs.proposal()).attr("qsNegotiation", qs.negotiation())
			.attr("qsTrendDays", QuickStats.TREND_DAYS).attr("qsCreatedRecently", qs.createdRecently()).attr("qsCreatedTrend", qs.createdTrend())
			.attr("qsRevenueThisWeek", qs.revenueThisWeek()).attr("qsRevenueLastWeek", qs.revenueLastWeek()).attr("qsRevenueTrend", qs.wonTrend());
	}

	/** @return The most recently created deals, newest first, for the Recent deals table. */
	@RestGet(path="/recent-deals")
	public List<Deal> recentDeals() {
		return store().getDeals().stream().sorted(Comparator.comparing(Deal::getCreatedAt, Comparator.nullsFirst(Comparator.reverseOrder())).thenComparing(Deal::getId, Comparator.reverseOrder())).limit(RECENT).toList();
	}

	/** @return One row {@code {day, created, won}} per day over the trend window, oldest first. */
	@RestGet(path="/stats/daily")
	public JsonList daily() {
		var created = QuickStats.createdCountPerDay(store(), QuickStats.TREND_DAYS);
		var won = QuickStats.wonCountPerDay(store(), QuickStats.TREND_DAYS);
		var rows = new JsonList();
		created.forEach((day, n) -> rows.add(JsonMap.of("day", day, "created", n, "won", won.get(day))));
		return rows;
	}

	/** @return One row {@code {day, revenue, trend}} per day over the trend window, oldest first; revenue is the sum of the won deal amounts and trend the trailing seven days. */
	@RestGet(path="/stats/revenue")
	public JsonList revenue() {
		var perDay = QuickStats.wonPerDay(store(), QuickStats.TREND_DAYS);
		var days = new ArrayList<>(perDay.keySet());
		var rows = new JsonList();
		for (var i = 0; i < days.size(); i++) {
			var trend = new JsonList();
			for (var j = Math.max(0, i - 6); j <= i; j++)
				trend.add(perDay.get(days.get(j)));
			rows.add(JsonMap.of("day", days.get(i), "revenue", perDay.get(days.get(i)), "trend", trend));
		}
		return rows;
	}

	/** @return One row {@code {stage, count}} per open stage, in pipeline order. */
	@RestGet(path="/stats/pipeline")
	public JsonList pipeline() {
		var counts = store().getDeals().stream().collect(Collectors.groupingBy(Deal::getStage, Collectors.counting()));
		var rows = new JsonList();
		Arrays.stream(DealStage.values()).filter(DealStage::isOpen).forEach(s -> rows.add(JsonMap.of("stage", s.name(), "count", counts.getOrDefault(s, 0L))));
		return rows;
	}

	/** @return One row {@code {species, total}} per species with won lines: the sum of the won line totals. */
	@RestGet(path="/stats/won-species")
	public JsonList wonSpecies() {
		var rows = new JsonList();
		QuickStats.wonBySpecies(store()).forEach((species, total) -> rows.add(JsonMap.of("species", species, "total", total)));
		return rows;
	}

	@RestGet(path="/stats/species")
	public JsonList species() {
		var counts = store().getPets().stream().filter(p -> p.getSpecies() != null).collect(Collectors.groupingBy(Pet::getSpecies, Collectors.counting()));
		var rows = new JsonList();
		Arrays.stream(Species.values()).forEach(s -> rows.add(JsonMap.of("species", s.name(), "count", counts.getOrDefault(s, 0L))));
		return rows;
	}

	/** @return One row {@code {status, count}} per pet status, in enum order. */
	@RestGet(path="/stats/status")
	public JsonList status() {
		var counts = store().getPets().stream().filter(p -> p.getStatus() != null).collect(Collectors.groupingBy(Pet::getStatus, Collectors.counting()));
		var rows = new JsonList();
		Arrays.stream(PetStatus.values()).forEach(s -> rows.add(JsonMap.of("status", s.name(), "count", counts.getOrDefault(s, 0L))));
		return rows;
	}

	/** @return One row {@code {id, name, species, status}} per pet, by id; the treemap groups them and opens the edit dialog from a tile. */
	@RestGet(path="/stats/pets")
	public JsonList pets() {
		var rows = new JsonList();
		store().getPets().stream().sorted(Comparator.comparingLong(Pet::getId)).forEach(p ->
			rows.add(JsonMap.of("id", p.getId(), "name", p.getName(), "species", p.getSpecies() == null ? null : p.getSpecies().name(), "status", p.getStatus() == null ? null : p.getStatus().name())));
		return rows;
	}

	/** @return The store hours as a chrome-free fragment. */
	@RestGet(path="/fragments/hours")
	public View hours() {
		return FreemarkerView.of("fragments/store-hours.ftlh");
	}
}
