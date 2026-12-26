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
package org.apache.juneau.console.freemarker;

import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.http.Path;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.test.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.juneau.rest.server.view.*;
import org.apache.juneau.rest.server.view.freemarker.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/**
 * Proves a {@link PageSpec}-built page and the equivalent hand-written FTL page produce the same
 * {@code #juneau-page} contract and the same {@code <template>} set, for every feature the page builder exposes.
 *
 * <p>
 * Each case is one FTL fixture under {@code templates/parity/c3} and one {@link Cases} factory; both render through
 * the shared {@code parity-chrome.ftlh}.  The comparison is {@link PageContractAssert#isTwinOf}: key-sorted JSON (list
 * order is kept, because card, nav and template order is part of what parity must prove), then template ids and
 * stripped template markup.
 *
 * <h5 class='section'>Example:</h5>
 * <p class='bjava'>
 * 	var <jv>ftl</jv> = <jsm>assertPage</jsm>(<jsm>renderFtl</jsm>(<js>"03-table-every-feature"</js>)).isValid();
 * 	var <jv>java</jv> = <jsm>assertPage</jsm>(<jsm>renderSpec</jsm>(<js>"03-table-every-feature"</js>)).isValid();
 * 	<jv>ftl</jv>.isTwinOf(<jv>java</jv>);
 * </p>
 */
@SuppressWarnings({
	"resource" // MockRestClient/RestResponse are closed in try-with-resources; fluent assertStatus returns this.
})
class PageSpec_Parity_Test extends TestBase {

	@Rest(mixins=FreemarkerMixin.class, renderResponseStackTraces="true")
	public static class Host extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public FreemarkerMixin freemarker() {
			return ConsoleFreemarkerMixin.create().basePath("/templates/")
				.chromeTemplate("parity/c3/parity-chrome.ftlh").cardType(new KpiCardType()).cardType(new MeterCardType()).build();
		}
		@RestGet(path="/ftl/{name}")
		public FreemarkerView ftl(@Path String name) {
			return FreemarkerView.of("parity/c3/" + name + ".ftlh");
		}
		@RestGet(path="/spec/{name}")
		public View spec(@Path String name, RestRequest req) {
			var f = CASES.get(name);
			if (f == null)
				throw new IllegalArgumentException("No such case: '" + name + "'.");
			return f.apply(req);
		}
	}

	private static final Map<String,Function<RestRequest,View>> CASES = Map.ofEntries(
		Map.entry("01-tab-only", Cases::tabOnly),
		Map.entry("02-html-cards-and-segments", Cases::htmlCardsAndSegments),
		Map.entry("03-table-every-feature", Cases::tableEveryFeature),
		Map.entry("04-ribbon-every-type", Cases::ribbonEveryType),
		Map.entry("05-detail-plus-region", Cases::detailPlusRegion),
		Map.entry("06-rowclass-every-op", Cases::rowClassEveryOp),
		Map.entry("07-row-actions-enabled-when", Cases::rowActionsEnabledWhen),
		Map.entry("08-searchable-column-operators", Cases::searchableColumnOperators),
		Map.entry("09-server-data-mode", Cases::serverDataMode),
		Map.entry("10-quick-stats", Cases::quickStats),
		Map.entry("11-card-ref", Cases::cardRefMiddle),
		Map.entry("12-unplaced-appended", Cases::cardRefUnplacedAppend),
		Map.entry("13-navunder-depth3", Cases::navUnderDepth3),
		Map.entry("14-theme", Cases::theme),
		Map.entry("15-custom-card-type", Cases::customCardType),
		Map.entry("16-csrf-body-attrs", Cases::csrfBodyAttrs),
		Map.entry("17-badge-vs-directive", Cases::badgeVsDirective),
		Map.entry("18-facts-deep-merge", Cases::factsDeepMerge),
		Map.entry("19-visible-when-passthrough", Cases::visibleWhenPassthrough),
		Map.entry("20-theme-inherit", Cases::themeInherit),
		Map.entry("22-custom-card-shaped", Cases::customCardShaped),
		Map.entry("23-custom-card-invalid", Cases::customCardInvalid),
		Map.entry("24-custom-card-markup", Cases::customCardMarkup),
		Map.entry("25-quick-stats-segmented-meter", Cases::quickStatsSegmentedMeter),
		Map.entry("27-quick-stats-builder-edge", Cases::quickStatsBuilderEdge),
		Map.entry("28-saved-filters-off", Cases::savedFiltersOff),
		Map.entry("29-sticky-header-and-sort-keys", Cases::stickyHeaderAndSortKeys),
		Map.entry("31-keyboard-grid-off", Cases::keyboardGridOff),
		Map.entry("30-copy-and-export-format", Cases::copyAndExportFormat),
		Map.entry("32-column-layout", Cases::columnLayout),
		Map.entry("33-footer-totals", Cases::footerTotals),
		Map.entry("34-grouping", Cases::grouping));

	private static String get(String path) throws Exception {
		try (var c = MockRestClient.buildLax(Host.class); var rsp = c.get(path).run()) {
			var body = rsp.getContent().asString();
			assertEquals(200, rsp.getStatusCode(), () -> path + ": " + body);
			return body;
		}
	}

	private static void assertParity(String ftlFixture, String specCase, Consumer<PageContractAssert> javaGuard) throws Exception {
		var ftl = assertPage(get("/ftl/" + ftlFixture)).isValid();
		var java = assertPage(get("/spec/" + specCase)).isValid();
		javaGuard.accept(java);  // Non-vacuity: the Java side really produced the thing being compared.
		try {
			ftl.isTwinOf(java);
		} catch (AssertionError e) {
			throw new AssertionError("case '" + specCase + "' (ftl vs java): " + e.getMessage(), e);
		}
	}

	private static void assertParity(String caseName, Consumer<PageContractAssert> javaGuard) throws Exception {
		assertParity(caseName, caseName, javaGuard);
	}

	/** A guard for a table case: the Java side has card {@code id} of type datatables, with the given key present. */
	private static Consumer<PageContractAssert> table(String id, String... tableKeys) {
		return a -> {
			a.hasCard(id, "datatables");
			for (var k : tableKeys)
				assertNotNull(a.card(id).getMap("table").get(k), () -> "Java table '" + id + "' has no '" + k + "'");
		};
	}

	/** Java templates carry no unresolved {@code ref=}, and the cards are in the stated order. */
	private static Consumer<PageContractAssert> placed(String... order) {
		return a -> {
			a.hasCardOrder(order);
			a.templates().forEach((k, v) -> assertFalse(java.util.regex.Pattern.compile("<@card[^>]*\bref=").matcher(v).find(), () -> "template '" + k + "' has an unresolved ref: " + v));
		};
	}

	@Test void case01_tabOnly() throws Exception { assertParity("01-tab-only", a -> a.hasActiveNav("activity", "today")); }
	@Test void case02_htmlCardsAndSegments() throws Exception { assertParity("02-html-cards-and-segments", a -> a.hasCardOrder("jc-seg-1", "intro")); }
	@Test void case03_tableEveryFeature() throws Exception { assertParity("03-table-every-feature", table("slo", "columns", "ribbon", "rowClassRules", "rowActions", "detail", "defaultOrder")); }
	@Test void case04_ribbonEveryType() throws Exception { assertParity("04-ribbon-every-type", table("t", "ribbon")); }
	@Test void case05_detailPlusRegion() throws Exception { assertParity("05-detail-plus-region", table("t", "detail")); }
	@Test void case06_rowClassEveryOp() throws Exception { assertParity("06-rowclass-every-op", table("t", "rowClassRules")); }
	@Test void case07_rowActionsEnabledWhen() throws Exception { assertParity("07-row-actions-enabled-when", table("t", "rowActions")); }
	@Test void case08_searchableColumnOperators() throws Exception { assertParity("08-searchable-column-operators", table("t", "columns")); }
	@Test void case09_serverDataMode() throws Exception { assertParity("09-server-data-mode", table("t", "dataMode")); }
	@Test void case30_copyAndExportFormat() throws Exception { assertParity("30-copy-and-export-format", table("t", "copyMaxRows", "ribbon", "columns")); }
	@Test void case28_savedFiltersOff() throws Exception { assertParity("28-saved-filters-off", table("t", "savedFiltersInRibbon")); }
	@Test void case29_stickyHeaderAndSortKeys() throws Exception { assertParity("29-sticky-header-and-sort-keys", table("t", "stickyHeader", "maxSortKeys")); }
	@Test void case31_keyboardGridOff() throws Exception { assertParity("31-keyboard-grid-off", table("t", "keyboardGrid")); }
	@Test void case32_columnLayout() throws Exception { assertParity("32-column-layout", table("t", "freezeColumns", "columnResize", "responsive", "columns")); }
	@Test void case34_grouping() throws Exception { assertParity("34-grouping", table("t", "group", "columns")); }
	@Test void case33_footerTotals() throws Exception { assertParity("33-footer-totals", table("t", "footer", "columns")); }
	@Test void case10_quickStats() throws Exception { assertParity("10-quick-stats", table("t", "quickStats")); }
	@Test void case11_cardRefMiddle() throws Exception { assertParity("11-card-ref-allftl", "11-card-ref", placed("jc-seg-1", "slo", "jc-seg-2")); }
	@Test void case12_unplacedAppendOrder() throws Exception { assertParity("12-unplaced-appended-allftl", "12-unplaced-appended", placed("jc-seg-1", "first", "second")); }
	@Test void case13_navUnderDepth3() throws Exception { assertParity("13-navunder-depth3", a -> a.hasActiveNav("fleet", "instances", "i-1", "logs")); }
	@Test void case14_theme() throws Exception { assertParity("14-theme", a -> a.hasTheme("light-red")); }
	@Test void case15_customCardType() throws Exception { assertParity("15-custom-card-type", a -> a.hasCard("slo-trend", "kpi")); }
	@Test void case16_csrfBodyAttrs() throws Exception { assertParity("16-csrf-body-attrs", a -> {}); var html = get("/spec/16-csrf-body-attrs"); assertTrue(html.contains("data-app-flag") && html.contains("tok-123"), html); }
	@Test void case17_badgeVsDirective() throws Exception { assertParity("17-badge-vs-directive", a -> assertNotNull(a.contract().getMap("header").get("badges"), "header.badges")); }
	@Test void case18_factsDeepMerge() throws Exception { assertParity("18-facts-deep-merge", a -> assertNotNull(a.contract().get("facts"), "facts")); }
	@Test void case20_themeInherit() throws Exception { assertParity("20-theme-inherit", a -> assertEquals("open", a.contract().getMap("theme").get("name"))); }
	@Test void case19_visibleWhenPassthrough() throws Exception { assertParity("19-visible-when-passthrough", table("t", "rowActions", "detail")); }

	@Test void case22_customCardShapedByHandler() throws Exception {
		assertParity("22-custom-card-shaped", a -> {
			a.hasCard("load", "meter");
			assertEquals(Map.of("value", 3, "max", 4), a.card("load").getMap("meter"));
			assertNull(a.card("load").get("value"), "the authored body is replaced by the handler's fragment");
		});
	}

	@Test void case24_customCardJsonMarkup_isTheBodyNotATemplate() throws Exception {
		assertParity("22-custom-card-shaped", "24-custom-card-markup", a -> {
			assertEquals(Map.of("value", 3, "max", 4), a.card("load").getMap("meter"));
			assertNull(a.card("load").get("template"), "JSON markup is the handler's body, not a template");
		});
	}

	@Test void case23_invalidCustomCard_refusedWithTheTemplateMessage() throws Exception {
		var msg = "<@card id='load'> type='meter' requires a numeric 'value'.";
		var ftl = getFailing("/ftl/23-custom-card-invalid");
		var java = getFailing("/spec/23-custom-card-invalid");
		assertTrue(ftl.contains(msg), ftl);
		assertTrue(java.contains(msg), java);
	}

	@Test void case25_quickStatsSegmentedMeter() throws Exception {
		assertParity("25-quick-stats-segmented-meter", a -> {
			table("t", "quickStats").accept(a);
			var items = (List<?>)((Map<?,?>)a.card("t").getMap("table").get("quickStats")).get("items");
			assertEquals("meter", ((Map<?,?>)items.get(0)).get("type"));
			assertEquals("segmented", ((Map<?,?>)items.get(1)).get("type"));
			assertEquals(4, ((List<?>)((Map<?,?>)items.get(1)).get("segments")).size());
		});
	}

	/**
	 * PageSpec has no raw-body route for a datatables card (the builders refuse an off-palette tone first), so the
	 * Java-side half of this twin hands the same body map straight to the card-type handler.
	 */
	@Test void case26_invalidQuickStats_refusedWithTheSameMessage() throws Exception {
		var msg = "<@card id='t'> quickStats item 'orders' segment 2: tone 'accent' is not one of neutral, info, success, warning, error.";
		var ftl = getFailing("/ftl/26-quick-stats-invalid");
		assertTrue(ftl.contains(msg), ftl);
		var body = Map.of("dataUrl", "/rest/t/data", "columns", List.of(Map.of("key", "id", "label", "Id")),
			"quickStats", Map.of("id", "store", "items", List.of(
				Map.of("id", "orders", "type", "segmented", "label", "Orders", "segments", List.of(
					Map.of("label", "Placed", "count", 3), Map.of("label", "Approved", "count", 5, "tone", "accent"))))));
		var target = new DatatablesCardType();
		var arg = org.apache.juneau.console.CardSource.create("datatables", "t").bodyMap(body).build();
		var ex = assertThrows(IllegalArgumentException.class,
			() -> target.toFragment(arg));
		assertEquals(msg, ex.getMessage());
	}

	/** Java-only: what the builders emit for edge values (boolean value, null tile label, zero meter value, neutral segment) is schema-valid. */
	@Test void case27_quickStatsBuilderEdge_passesSchema() throws Exception {
		var a = assertPage(get("/spec/27-quick-stats-builder-edge")).isValid();
		assertEquals(4, ((List<?>)((Map<?,?>)a.card("t").getMap("table").get("quickStats")).get("items")).size());
	}

	/** GETs {@code path}, expecting the render to fail, and returns the error body. */
	private static String getFailing(String path) throws Exception {
		try (var c = MockRestClient.buildLax(Host.class); var rsp = c.get(path).run()) {
			var body = rsp.getContent().asString();
			assertNotEquals(200, rsp.getStatusCode(), () -> path + " rendered: " + body);
			return body;
		}
	}

	/** The {@code data-toolkit-*} asset tags of a page, in document order. */
	private static List<String> toolkitTags(String html) {
		return html.lines().filter(l -> l.contains("data-toolkit-js") || l.contains("data-toolkit-css")).map(String::strip).toList();
	}

	@Test void case21_toolkitAssets_builtPageEmitsTheSameTagsAsPageDirective() throws Exception {
		var ftl = toolkitTags(get("/ftl/03-table-every-feature"));
		var java = toolkitTags(get("/spec/03-table-every-feature"));
		assertFalse(ftl.isEmpty(), "the FTL page emits toolkit tags (non-vacuity)");
		assertTrue(ftl.stream().anyMatch(t -> t.contains("juneau-views.js")), ftl::toString);
		assertEquals(ftl, java);
		assertEquals(ftl.size(), new HashSet<>(ftl).size(), () -> "<@page> assets emitted twice: " + ftl);
		assertEquals(java.size(), new HashSet<>(java).size(), () -> "assets emitted twice: " + java);
	}

	/** The Java side of every case.  Every method leaves {@code template(...)} unset (the chrome runs
	 * {@code <@console>} directly) except {@link #cardRefMiddle} and {@link #cardRefUnplacedAppend}, where a page
	 * template is the only way to place a built card. */
	static final class Cases {
		private Cases() {}

		private static final SearchOperatorSet STD = SearchOperatorSet.standard();

		static View tabOnly(RestRequest req) {
			return PageSpec.create().tab("activity/today").view(req);
		}

		static View htmlCardsAndSegments(RestRequest req) {
			return PageSpec.create()
				// jc-seg-1 is the id the FTL side auto-generates for its first bare segment.
				.html("jc-seg-1", "<p class=\"free-segment\">A bare segment, auto-carded.</p>", c -> c.bare(true))
				.html("intro", "Welcome &mdash; this is an explicit html card.")
				.view(req);
		}

		static View tableEveryFeature(RestRequest req) {
			var t = TableSpec.create("slo")
				.dataUrl("/rest/slo/data")
				.defaultOrder("pod", TableSpec.Sort.ASC)
				.columns(
					Column.create("pod").label("Pod").className("ssc-id-cell"),
					Column.create("incidentKey").label("Incident").render("linked").href("{incidentUrl}"),
					Column.create("rootCause").label("Root cause").defaultVisible(false))
				.ribbon(RibbonItem.refresh(), RibbonItem.exportButtons("export-copy", "csv"))
				.rowClass("analysisState", Op.EQ, "degraded", "row-degraded")
				.rowActions(RowAction.create("analyze").label("Analyze pod")
					.endpoint("/rest/slo/analyze").method(RowAction.Method.POST))
				.detail(RowDetail.create("/rest/slo/data/{id}").title("{pod}")
					.region(RegionDef.create("slo-detail").populate("slo-detail").lazy(false)));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View ribbonEveryType(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/rest/t/export")
				.ribbon(
					RibbonItem.refresh(),
					RibbonItem.export("csv", "ndjson"),
					RibbonItem.exportButtons("export-copy", "csv", "print"),
					RibbonItem.collapseAll(),
					RibbonItem.pausePolling(),
					RibbonItem.resetDefaults(),
					RibbonItem.search(),
					RibbonItem.linkButton(),
					RibbonItem.columnSettings(),
					RibbonItem.dialog("add").title("Add repo").form("/rest/t/add-modal")
						.endpoint("/rest/t/new").method(RowAction.Method.POST).onSuccess(RowAction.OnSuccess.REDRAW));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View detailPlusRegion(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.detail(RowDetail.create("/rest/t/data/{id}").title("{id}").icon("search")
					.region(RegionDef.create("t-detail").populate("t-detail").lazy(false)));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View rowClassEveryOp(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.rowClass("state", Op.EQ, "degraded", "row-degraded")
				.rowClass("state", Op.NE, "ok", "row-not-ok")
				.rowClass("owner", Op.PRESENT, "row-owned")
				.rowClass("owner", Op.ABSENT, "row-unowned");
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View rowActionsEnabledWhen(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.rowActions(RowAction.create("close").label("Close").endpoint("/rest/t/close").method(RowAction.Method.POST)
					.enabledWhen("state", Op.NE, "closed", "Already closed"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View searchableColumnOperators(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data")
				.columns(Column.create("state").label("State").searchType(SearchType.ENUM)
					.operators(SearchOperatorSet.of(STD.get("$eq"), STD.get("$ne"), STD.get("$in"))));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View serverDataMode(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").dataMode(TableSpec.DataMode.SERVER)
				.columns(Column.create("id").label("Id"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View savedFiltersOff(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").savedFiltersInRibbon(false)
				.columns(Column.create("id").label("Id"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View copyAndExportFormat(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").copyMaxRows(5000).ribbon(List.of(RibbonItem.copy("tsv", "markdown")))
				.columns(Column.create("id").label("Id").exportFormat(ExportFormat.NUMBER));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View keyboardGridOff(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").keyboardGrid(false)
				.columns(Column.create("id").label("Id"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View columnLayout(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").freezeColumns(1).columnResize(false).responsive(true)
				.columns(Column.create("id").label("Id").width(120).minWidth(60).maxWidth(300),
					Column.create("note").label("Note").priority(3).resizable(false));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View footerTotals(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").dataMode(TableSpec.DataMode.CLIENT).footerLabel("Sum").footerScope(FooterScope.BOTH).aggregateMaxRows(500)
				.columns(Column.create("id").label("Id"),
					Column.create("qty").label("Qty").searchType(SearchType.NUMERIC).aggregate(Aggregate.SUM).aggregateFormat("integer"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View grouping(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").dataMode(TableSpec.DataMode.CLIENT).groupBy("status").groupCollapsedByDefault(true).groupHeaderCount(false).groupMaxGroups(100)
				.columns(Column.create("id").label("Id"),
					Column.create("status").label("Status").groupable(true));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View stickyHeaderAndSortKeys(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").stickyHeader("60vh").maxSortKeys(3)
				.columns(Column.create("id").label("Id"));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View quickStats(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.quickStats("work-unavailable",
					QuickStat.of("unavailable", "Work data", "unavailable").tone(QuickStat.Tone.ERROR));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View quickStatsSegmentedMeter(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.quickStats("store",
					QuickStat.meter("inventory", "Inventory", 12, 40).text("12 of 40").statusTone(StatusTone.SUCCESS),
					QuickStat.segmented("orders", "Orders").segment("Placed", 3).segment("Approved", 5, StatusTone.INFO)
						.segment("Delivered", 9, StatusTone.SUCCESS).segment("Returned", 0, StatusTone.NEUTRAL));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View quickStatsBuilderEdge(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.quickStats("s", QuickStat.of("a", null, true), QuickStat.of("b", "B", null), QuickStat.meter("m", "M", 0, 2),
					QuickStat.segmented("g", "G").segment("x", 1, StatusTone.NEUTRAL));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}

		static View cardRefMiddle(RestRequest req) {
			return PageSpec.create().template("parity/c3/11-card-ref.ftlh")
				.html("slo", "An inline card, placed exactly where the Java side places it with ref=.").view(req);
		}

		static View cardRefUnplacedAppend(RestRequest req) {
			return PageSpec.create().template("parity/c3/12-unplaced-appended.ftlh")
				.html("first", "first").html("second", "second").view(req);
		}

		static View navUnderDepth3(RestRequest req) {
			return PageSpec.create().tab("fleet/instances/i-1/logs")
				.navUnder("fleet/instances", n -> {
					var i1 = n.add("i-1", "i-1", "/fleet/instances/i-1");
					i1.add("overview", "Overview", "/fleet/instances/i-1");
					i1.add("logs", "Logs", "/fleet/instances/i-1/logs");
				}).view(req);
		}

		static View theme(RestRequest req) {
			return PageSpec.create().theme("light-red").view(req);
		}

		static View themeInherit(RestRequest req) {
			return PageSpec.create().view(req);
		}

		static View customCardType(RestRequest req) {
			return PageSpec.create().card(CardSpec.of("kpi", "slo-trend").title("Alerts per day").body("value", 42)).view(req);
		}

		static View customCardShaped(RestRequest req) {
			return PageSpec.create().card(CardSpec.of("meter", "load").title("Load").cssClass("wide").body("value", 3).body("max", 4)).view(req);
		}

		static View customCardMarkup(RestRequest req) {
			return PageSpec.create().card(CardSpec.of("meter", "load").title("Load").cssClass("wide"), "{value: 3, max: 4}").view(req);
		}

		static View customCardInvalid(RestRequest req) {
			return PageSpec.create().card(CardSpec.of("meter", "load").title("Load").body("max", 4)).view(req);
		}

		static View csrfBodyAttrs(RestRequest req) {
			return PageSpec.create().csrf("tok-123", "X-CSRF").bodyAttr("data-app-flag", "on").view(req);
		}

		static View badgeVsDirective(RestRequest req) {
			return PageSpec.create()
				.badge(BadgeDef.create("health").src("/rest/health").refreshMs(30_000)).view(req);
		}

		static View factsDeepMerge(RestRequest req) {
			return PageSpec.create().facts(Map.of("build", Map.of("version", "1.0"))).view(req);
		}

		static View visibleWhenPassthrough(RestRequest req) {
			var t = TableSpec.create("t").dataUrl("/rest/t/data").columns(Column.create("id").label("Id"))
				.rowActions(RowAction.create("close").label("Close").endpoint("/rest/t/close").method(RowAction.Method.POST)
					.tone(RowAction.Tone.DANGER).confirmLabel("Really close?").confirmRenderer("markdown")
					.visibleWhen(VisibilityRule.when("state").ne("closed")))
				.detail(RowDetail.create("/rest/t/data/{id}").title("{id}")
					.region(RegionDef.create("t-detail").populate("t-detail").lazy(false)
						.visibleWhen(VisibilityRule.when("viewer.roles").contains("oncall"))));
			return PageSpec.create().toolkit("views").table(t).view(req);
		}
	}
}
