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
package org.apache.juneau.console.views;

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.util.Collections;
import java.util.Map;

import org.apache.juneau.*;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.console.ConsoleChromeMixin;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/**
 * Serving smoke + versioned-URL + contract-handshake tests for {@link ViewsMixin}.
 *
 * <p>
 * Option-A coverage (mirrors {@code DataTablesMixin}/{@code ConsoleChromeMixin}'s serving tests): a host composing
 * the mixin exposes each runtime asset at its stable path with a {@code 200} + correct content-type +
 * {@code Cache-Control}; a host without the mixin {@code 404}s the same paths.  The {@code ?v=<buildVersion>}
 * cache-buster and the {@code CONTRACT_VERSION} handshake constant are asserted directly.
 */
@SuppressWarnings({
	"deprecation", // Section b) deliberately exercises the deprecated compatibility mounts for the three relocated widget assets.
	"java:S6126", // Assertion messages concatenate a fixture fragment with a diagnostic; a text block would not improve them.
	"resource" // Closeable test fixtures held in static fields; lifecycle managed by the test/framework, not a real leak.
})
class ViewsMixin_Serving_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Hosts
	//------------------------------------------------------------------------------------------------------------------

	public static class NoMixin extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/items") public String items() { return "items"; }
	}

	@Rest(mixins=ViewsMixin.class)
	public static class WithMixin extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/items") public String items() { return "items"; }
	}


	@Rest(mixins={ViewsMixin.class, DataTablesMixin.class})
	public static class WithDataTablesMixin extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/items") public String items() { return "items"; }
	}

	private static final MockRestClient cNoMixin = MockRestClient.buildLax(NoMixin.class);
	private static final MockRestClient cWithMixin = MockRestClient.buildLax(WithMixin.class);

	/** Extracts a named function's body: from `function <name>(` to the next top-level `\n\t}`. */
	private static String functionBody(String body, String signature) {
		var start = body.indexOf(signature);
		assertTrue(start >= 0, () -> "'" + signature + "' not found:\n" + body);
		var end = body.indexOf("\n\t}", start);
		return body.substring(start, end < 0 ? body.length() : end);
	}


	//------------------------------------------------------------------------------------------------------------------
	// a) Opt-in / back-compat
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_hostWithoutMixin_assetRoutesAre404() throws Exception {
		cNoMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.RENDERS_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.CONFIG_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.CONFIG_CSS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.REGIONS_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.HELPERS_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.DATA_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.RUN_VIEW_JS_PATH).run().assertStatus(404);
	}

	@Test void h01_hostWithoutMixin_iconsJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.ICONS_JS_PATH).run().assertStatus(404);
	}

	@Test void h01a_hostWithoutMixin_searchJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.SEARCH_JS_PATH).run().assertStatus(404);
	}

	@Test void h01a2_hostWithoutMixin_pageStateJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.PAGESTATE_JS_PATH).run().assertStatus(404);
	}

	@Test void h01a3_hostWithoutMixin_urlStateJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.URLSTATE_JS_PATH).run().assertStatus(404);
	}

	@Test void h01a4_hostWithoutMixin_busJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.BUS_JS_PATH).run().assertStatus(404);
	}

	@Test void h01b_hostWithoutMixin_symbolsSvgRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.SYMBOLS_SVG_PATH).run().assertStatus(404);
	}

	@Test void h01d_hostWithoutMixin_symbolsLucideSvgRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.SYMBOLS_LUCIDE_SVG_PATH).run().assertStatus(404);
	}

	@Test void h01c_hostWithoutMixin_symbolsMaterialSvgRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.SYMBOLS_MATERIAL_SVG_PATH).run().assertStatus(404);
	}

	@Test void h02_hostWithoutMixin_configAssetsAre404() throws Exception {
		cNoMixin.get(ViewsMixin.CONFIG_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.CONFIG_CSS_PATH).run().assertStatus(404);
	}

	@Test void a02_hostExistingRoute_unaffectedByMixin() throws Exception {
		cWithMixin.get("/items").accept("application/json").run().assertStatus(200).assertContent().asString().isContains("items");
	}

	//------------------------------------------------------------------------------------------------------------------
	// b) Each asset serves 200 + content-type + Cache-Control + a content substring
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_viewsJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-views.js");
	}

	@Test void b02_ribbonJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-ribbon.js");
	}

	@Test void b02c_colayoutJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.COLAYOUT_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertContent().asString().isContains("juneau-colayout.js");
		cNoMixin.get(ViewsMixin.COLAYOUT_JS_PATH).run().assertStatus(404);
	}

	@Test void b02b_gridJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.GRID_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertContent().asString().isContains("juneau-grid.js");
		cNoMixin.get(ViewsMixin.GRID_JS_PATH).run().assertStatus(404);
	}

	@Test void b02b_svgKit_served() throws Exception {
		cWithMixin.get(ViewsMixin.SVG_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("JuneauSvg");
		cWithMixin.get(ViewsMixin.SVG_CSS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/css")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains(".jc-svg");
		cNoMixin.get(ViewsMixin.SVG_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.SVG_CSS_PATH).run().assertStatus(404);
	}

	@Test void b03_rendersJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.RENDERS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-renders.js");
	}

	@Test void b04_searchJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.SEARCH_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-search.js");
	}

	@Test void b04_rowCacheJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.ROWCACHE_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-rowcache.js");
	}

	@Test void b04a_pageStateJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.PAGESTATE_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-pagestate.js");
	}

	@Test void b04b_urlStateJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.URLSTATE_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-urlstate.js");
	}

	@Test void b04c_busJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.BUS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-bus.js");
	}

	@Test void b04d_modelJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.MODEL_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("JuneauViews");
		cWithMixin.get(ViewsMixin.MODEL_INLINE_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript");
		cNoMixin.get(ViewsMixin.MODEL_JS_PATH).run().assertStatus(404);
	}

	@Test void b12_regionsJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.REGIONS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-regions.js");
	}

	@Test void b13_helpersJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.HELPERS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-helpers.js");
	}

	@Test void b15_terminalViewJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.RUN_VIEW_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("Licensed to the Apache Software Foundation")
			.assertContent().asString().isContains("terminalView");
	}

	@Test void b04_viewsCss_served() throws Exception {
		cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/css")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-views.css");
	}

	@Test void symbol_a01_known() throws Exception {
		var body = cWithMixin.get("/juneau-symbol/paw_print.svg").run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("image/svg+xml")
			.getContent().asString();
		for (var want : new String[]{"<svg", "viewBox=\"0 0 24 24\"", "prefers-color-scheme", "#4a4a4a", "#c8c8c8", "<circle"})
			assertTrue(body.contains(want), want + " missing in " + body);
		assertFalse(body.contains("currentColor") || body.contains("<script"), body);
	}

	@Test void symbol_a03_scriptCheckIsCaseInsensitive() {
		assertTrue(ViewsMixin.hasScript("<g><script>x</script></g>"));
		assertTrue(ViewsMixin.hasScript("<g><SCRIPT>x</SCRIPT></g>"));
		assertTrue(ViewsMixin.hasScript("<g><ScRiPt>x</ScRiPt></g>"));
		assertFalse(ViewsMixin.hasScript("<g><circle r=\"1\"/></g>"));
	}

	@Test void symbol_a02_unknown() throws Exception {
		cWithMixin.get("/juneau-symbol/no_such_thing.svg").run().assertStatus(404);
	}

	@Test void symbol_a03_badName() throws Exception {
		cWithMixin.get("/juneau-symbol/Paw-Print.svg").run().assertStatus(404);
		cWithMixin.get("/juneau-symbol/" + "a".repeat(65) + ".svg").run().assertStatus(404);
	}

	@Test void symbol_a04_cacheHeader() throws Exception {
		cWithMixin.get("/juneau-symbol/paw_print.svg").run().assertStatus(200).assertHeader("Cache-Control").is(ViewsMixin.CACHE_CONTROL);
	}

	@Test void symbol_a05_shippedFallback() throws Exception {
		var body = cWithMixin.get("/juneau-symbol/cancel.svg").run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("<path") && body.contains("<g class=\"f\">") && ! body.contains("currentColor"), body);
	}

	@Test void b05_arbitraryVersionQueryString_stillServes200() throws Exception {
		// The ?v=... cache-buster is a browser cache key, not part of mixin routing - any value still resolves.
		cWithMixin.get(ViewsMixin.VIEWS_JS_PATH + "?v=whatever").run().assertStatus(200);
	}

	@Test void b06_configJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.CONFIG_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-config.js");
	}

	@Test void b07_configCss_served() throws Exception {
		cWithMixin.get(ViewsMixin.CONFIG_CSS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/css")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-config.css");
	}

	/**
	 * The two widget-owned runtime assets have now been <b>relocated</b> into {@code juneau-console-widgets},
	 * beside the bean contracts that drive them, so ownership of the "who ships these bytes" assertion moved with
	 * them to {@code WidgetsMixin_Serving_Test}.  What this module still owes is the compatibility promise: an
	 * application composing only this mixin keeps getting a {@code 200} with the right content type and caching
	 * headers at the same URL it always used.  This is a stricter check than the pre-relocation one it replaces,
	 * because it additionally pins the served body to the widget module's classpath bytes &mdash; so a stale copy
	 * left behind in this module could not satisfy it.
	 */
	@Test void b08_relocatedWidgetAssets_stillServeFromTheDeprecatedViewsMount() throws Exception {
		for (var e : Map.of(
				ViewsMixin.CALENDAR_JS_PATH, "/org/apache/juneau/widgets/juneau-calendar.js",
				ViewsMixin.CALENDAR_CSS_PATH, "/org/apache/juneau/widgets/juneau-calendar.css").entrySet()) {
			var path = e.getKey();
			var served = cWithMixin.get(path).run()
				.assertStatus(200)
				.assertHeader("Content-Type").isContains(path.endsWith(".css") ? "text/css" : "text/javascript")
				.assertHeader("Cache-Control").isContains("max-age")
				.getContent().asBytes();
			assertArrayEquals(widgetClasspathBytes(e.getValue()), served, () -> path + ": served body is not the widget module's bytes");
		}
	}

	/** The compatibility mount is a mount: it only exists where this mixin is composed. */
	@Test void b09_relocatedWidgetAssets_are404WithoutThisMixin() throws Exception {
		cNoMixin.get(ViewsMixin.CALENDAR_JS_PATH).run().assertStatus(404);
		cNoMixin.get(ViewsMixin.CALENDAR_CSS_PATH).run().assertStatus(404);
	}

	/**
	 * The relocated two hash and version through the <b>widget</b> module's asset cache, so this mixin's deprecated
	 * URL for one of them is character-identical to {@code WidgetsMixin}'s URL for it.  Two differently-busted URLs
	 * for one body would make a page composing both mixins cache the same script twice.
	 */
	@Test void b10_relocatedWidgetAssets_carryTheSameCacheBusterAsTheWidgetMixin() throws Exception {
		for (var path : new String[]{
				ViewsMixin.CALENDAR_JS_PATH, ViewsMixin.CALENDAR_CSS_PATH}) {
			var servedBytes = cWithMixin.get(path).run().assertStatus(200).getContent().asBytes();
			var expectedHash = ChecksumUtils.hash8(servedBytes);
			var url = ViewsMixin.viewAssetUrl(path);
			assertTrue(url.endsWith("-" + expectedHash), () -> path + ": expected suffix '-" + expectedHash + "' in '" + url + "'");
			assertEquals(WidgetsMixin.widgetAssetUrl(path), url, () -> path + ": deprecated views URL diverged from the widget mixin's");
		}
	}

	/**
	 * The move must be a move, not a copy.  A duplicated asset would keep every test above green while quietly
	 * shipping two divergent bodies, so this asserts the old coordinates are gone from this module's resources and
	 * that the new coordinates resolve to exactly one classpath entry.
	 */
	@Test void b11_relocatedWidgetAssets_areGoneFromThisModulesResources() throws Exception {
		for (var name : new String[]{"juneau-calendar.js", "juneau-calendar.css"}) {
			assertNull(ViewsMixin.class.getResourceAsStream("/org/apache/juneau/views/" + name),
				() -> name + ": still present at the old views coordinates - the move left a copy behind");
			var found = Collections.list(ViewsMixin.class.getClassLoader().getResources("org/apache/juneau/widgets/" + name));
			assertSize(() -> name + ": expected exactly one classpath entry, found " + found, 1, found);
		}
	}

	/** The standalone chrome and page-cards scripts were deleted in C1; even with this mixin composed, their old URLs are 404. */
	@Test void b12_retiredScripts_are404() throws Exception {
		cWithMixin.get("/juneau-chrome.js").run().assertStatus(404);
		cWithMixin.get("/juneau-page-cards.js").run().assertStatus(404);
	}

	@Test void b16_dataJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.DATA_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("JuneauViews.data");
	}

	private static byte[] widgetClasspathBytes(String resource) throws Exception {
		try (var in = WidgetsMixin.class.getResourceAsStream(resource)) {
			assertNotNull(in, () -> "missing classpath resource: " + resource);
			return in.readAllBytes();
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// c) Versioned asset URL (?v=<buildVersion>) via the viewAssetUrl(...) helper
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_viewAssetUrl_carriesVersionAndContentHashCacheBuster() {
		var v = ViewsMixin.class.getPackage().getImplementationVersion();
		var expectedPrefix = "servlet:" + ViewsMixin.VIEWS_JS_PATH + "?v=" + (v == null ? "dev" : v) + "-";
		var url = ViewsMixin.viewAssetUrl(ViewsMixin.VIEWS_JS_PATH);
		assertTrue(url.startsWith(expectedPrefix), url);
		assertTrue(url.substring(expectedPrefix.length()).matches("[0-9a-f]{8}"), url);
	}

	@Test void c02_viewAssetUrl_worksForEveryAssetPath() {
		for (var path : new String[]{ViewsMixin.VIEWS_JS_PATH, ViewsMixin.RIBBON_JS_PATH, ViewsMixin.GRID_JS_PATH, ViewsMixin.COLAYOUT_JS_PATH, ViewsMixin.RENDERS_JS_PATH, ViewsMixin.VIEWS_CSS_PATH, ViewsMixin.ICONS_JS_PATH, ViewsMixin.SEARCH_JS_PATH, ViewsMixin.PAGESTATE_JS_PATH, ViewsMixin.URLSTATE_JS_PATH, ViewsMixin.BUS_JS_PATH, ViewsMixin.SYMBOLS_SVG_PATH, ViewsMixin.SYMBOLS_MATERIAL_SVG_PATH, ViewsMixin.SYMBOLS_LUCIDE_SVG_PATH, ViewsMixin.REGIONS_JS_PATH, ViewsMixin.HELPERS_JS_PATH, ViewsMixin.RUN_VIEW_JS_PATH, ViewsMixin.CONFIG_JS_PATH, ViewsMixin.CONFIG_CSS_PATH, ViewsMixin.DATA_JS_PATH, ViewsMixin.MODEL_JS_PATH, ViewsMixin.MODEL_INLINE_JS_PATH, ViewsMixin.SVG_JS_PATH, ViewsMixin.SVG_CSS_PATH})
			assertTrue(ViewsMixin.viewAssetUrl(path).contains("?v="), path);
	}

	@Test void c03_viewAssetUrl_contentHash_isStableAcrossCalls_andDiffersAcrossDistinctAssets() {
		// The content-hash cache-buster is computed once from each asset's own bytes - it must be stable
		// across repeated calls (not recomputed per-call) and must differ between distinct assets.
		var url1 = ViewsMixin.viewAssetUrl(ViewsMixin.VIEWS_JS_PATH);
		var url2 = ViewsMixin.viewAssetUrl(ViewsMixin.VIEWS_JS_PATH);
		assertEquals(url1, url2, "hash must be stable across repeated calls");
		assertNotEquals(url1, ViewsMixin.viewAssetUrl(ViewsMixin.RIBBON_JS_PATH), "distinct assets must not collide on their content hash");
	}

	/**
	 * Pins {@link ViewsMixin#viewAssetUrl(String)}'s content-hash suffix against an independently-computed
	 * {@link ChecksumUtils#hash8} of each served asset's actual bytes (fetched over the mock client, not read off
	 * the classpath directly): proves the shared {@code ClasspathAssetCache} helper produces byte-for-byte the same
	 * hash the hand-rolled per-mixin {@code hash8}/{@code contentHash} pair it replaced did, so no served URL's
	 * cache-buster shifted when the hashing moved into a shared class.
	 */
	@Test void c04_viewAssetUrl_contentHash_matchesIndependentlyComputedHash8OfServedBytes() throws Exception {
		for (var path : new String[]{
				ViewsMixin.VIEWS_JS_PATH, ViewsMixin.RIBBON_JS_PATH, ViewsMixin.GRID_JS_PATH, ViewsMixin.COLAYOUT_JS_PATH, ViewsMixin.RENDERS_JS_PATH,
				ViewsMixin.VIEWS_CSS_PATH, ViewsMixin.ICONS_JS_PATH, ViewsMixin.SEARCH_JS_PATH,
				ViewsMixin.PAGESTATE_JS_PATH, ViewsMixin.URLSTATE_JS_PATH, ViewsMixin.BUS_JS_PATH, ViewsMixin.SYMBOLS_SVG_PATH,
				ViewsMixin.SYMBOLS_MATERIAL_SVG_PATH, ViewsMixin.SYMBOLS_LUCIDE_SVG_PATH,
				ViewsMixin.REGIONS_JS_PATH, ViewsMixin.HELPERS_JS_PATH, ViewsMixin.RUN_VIEW_JS_PATH,
				ViewsMixin.CONFIG_JS_PATH, ViewsMixin.CONFIG_CSS_PATH, ViewsMixin.DATA_JS_PATH,
				ViewsMixin.MODEL_JS_PATH, ViewsMixin.MODEL_INLINE_JS_PATH, ViewsMixin.SVG_JS_PATH, ViewsMixin.SVG_CSS_PATH}) {
			var servedBytes = cWithMixin.get(path).run().assertStatus(200).getContent().asBytes();
			var expectedHash = ChecksumUtils.hash8(servedBytes);
			var url = ViewsMixin.viewAssetUrl(path);
			assertTrue(url.endsWith("-" + expectedHash), () -> path + ": expected suffix '-" + expectedHash + "' in '" + url + "'");
		}
	}

	/**
	 * {@link ViewsMixin#DATATABLES_JS_PATH} is named here but served by {@link DataTablesMixin}: its URL is busted
	 * with the datatables module's version and the hash of the bytes that mixin serves, and this mixin alone does
	 * not mount it (a second mount of the same path would fail route registration).  The console
	 * "datatables-glue" pack emits it for every datatables card, so a host with such cards needs
	 * {@code DataTablesMixin} (see {@code PageDirective_Test#a05b_*} and {@code #a05c_*}).
	 */
	@Test void c05_viewAssetUrl_datatablesGlue_bustsDataTablesMixinBytes_notServedHere() throws Exception {
		var served = MockRestClient.buildLax(WithDataTablesMixin.class).get(DataTablesMixin.GLUE_PATH).run()
			.assertStatus(200).getContent().asBytes();
		var v = DataTablesMixin.class.getPackage().getImplementationVersion();
		assertEquals(ViewsMixin.DATATABLES_JS_PATH, DataTablesMixin.GLUE_PATH);
		assertEquals("servlet:" + DataTablesMixin.GLUE_PATH + "?v=" + (v == null ? "dev" : v) + "-" + ChecksumUtils.hash8(served),
			ViewsMixin.viewAssetUrl(ViewsMixin.DATATABLES_JS_PATH));
		cWithMixin.get(ViewsMixin.DATATABLES_JS_PATH).run().assertStatus(404);
	}

	//------------------------------------------------------------------------------------------------------------------
	// d) Contract-version handshake constant
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_contractVersion_isFrozenFive() {
		assertEquals("5", ViewsMixin.CONTRACT_VERSION);
	}

	@Test void d02_viewsJs_bakesInContractVersionHandshake() throws Exception {
		// The initializer must carry the handshake constant so the client can fail-loud on a contractVersion mismatch.
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("JUNEAU_VIEW_CONTRACT_VERSION"), body);
		assertTrue(body.contains("\"" + ViewsMixin.CONTRACT_VERSION + "\""), body);
	}

	/**
	 * Compatibility re-exports for widget envelopes must stay aliased to {@code WidgetsMixin} / the beans,
	 * and must stay distinct from {@link #CONTRACT_VERSION} (VIEW_META).  Behavioral JS coverage of those
	 * runtimes lives in {@code juneau-console-widgets}; this pin is the views leftover.
	 */
	@Test void d03_widgetContractReexports_trackWidgetsMixinAndStayDistinctFromViewMeta() {
		assertEquals(ViewsMixin.HEADER_CONTRACT_VERSION, WidgetsMixin.HEADER_CONTRACT_VERSION);
		assertEquals("1", ViewsMixin.HEADER_CONTRACT_VERSION);
		assertEquals(ViewsMixin.BAR_CONTRACT_VERSION, WidgetsMixin.BAR_CONTRACT_VERSION);
		assertEquals(ViewsMixin.BAR_CONTRACT_VERSION, BarSlot.CONTRACT_VERSION);
		assertEquals("1", ViewsMixin.SLOT_CONTRACT_VERSION);
		assertNotSame(ViewsMixin.CONTRACT_VERSION, ViewsMixin.HEADER_CONTRACT_VERSION);
		assertNotSame(ViewsMixin.CONTRACT_VERSION, ViewsMixin.BAR_CONTRACT_VERSION);
		assertNotSame(ViewsMixin.CONTRACT_VERSION, ViewsMixin.SLOT_CONTRACT_VERSION);
		assertNotEquals(ViewsMixin.CONTRACT_VERSION, ViewsMixin.SLOT_CONTRACT_VERSION);
	}

	//------------------------------------------------------------------------------------------------------------------
	// e) B.6 - juneau-renders.js registry + base juneau-views.css .tag chip
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_rendersJs_hasRegistryAndGenericRenderers() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RENDERS_JS_PATH).run().assertStatus(200).getContent().asString();
		// Concrete API surface (call sites / registered ids), not just the header-comment prose.
		assertTrue(body.contains("registerRenderer("), body);
		assertTrue(body.contains("parseRenderId("), body);
		assertTrue(body.contains("\"ts-zulu\""), body);   // the ts-zulu renderer is actually registered
		assertTrue(body.contains("formatUtcZulu("), body);
		assertTrue(body.contains("formatCalifornia("), body);
		assertTrue(body.contains("America/Los_Angeles"), body);
		assertTrue(body.contains("textContent"), body);   // popup lines must not use innerHTML
		assertTrue(body.contains("createElement"), body);
		assertFalse(body.contains(".innerHTML"), body);
	}

	@Test void e02_viewsCss_hasNeutralTagChip() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var at = body.indexOf(".tag {");
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("border-radius: 3px"), rule);
		assertTrue(rule.contains("font-size: 10px"), rule);
		assertTrue(rule.contains("font-weight: normal"), rule);
		assertTrue(rule.contains("padding: 1px 6px"), rule);
		assertTrue(rule.contains("border-width: 1px"), rule);
		assertTrue(rule.contains("border-style: solid"), rule);
		assertFalse(rule.contains("border: 1px solid"),
			"colourless border shorthand resets chrome border-color to currentColor: " + rule);
		assertFalse(rule.contains("border-radius: 0.75em"), rule);
		assertTrue(body.contains(".juneau-ts-popup {"), body);
		assertTrue(body.contains("position: fixed"), body);
	}

	@Test void e04_viewsCss_hasNeutralRibbonButtonShape() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-ribbon-btn {"), body);
		assertTrue(body.contains("min-width: 32px"), body);
		// The button's height now spends the shared control-height step rather than repeating its literal, so the
		// shape is pinned by asserting BOTH halves - the reference here and the step's declared value - rather
		// than dropping to the reference alone, which would pass even if the step were re-valued.
		assertTrue(body.contains("height: var(--jc-chrome-control-height)"), body);
		// Reference-look follow-up: 31px, not 32px - the reference paging-pill nav buttons/range segment are
		// pinned to `height: 31px`, and that same step now drives every full-height control
		// this toolkit ships (ribbon buttons here, the paging pill, the toolbar search input).
		assertTrue(body.contains("--jc-chrome-control-height: 31px"), body);
		assertTrue(body.contains("display: flex"), body);
		// Geometry only (cascade Rule 1): longhand width/style, never the colour-resetting shorthand, and no face fill.
		var btnStart = body.indexOf(".juneau-view-ribbon-btn {");
		var btn = body.substring(btnStart, body.indexOf("}", btnStart));
		assertTrue(btn.contains("border-width: 1px"), btn);
		assertTrue(btn.contains("border-style: solid"), btn);
		assertFalse(btn.contains("border: "), btn);
		assertFalse(btn.contains("background"), btn);
		assertTrue(body.contains(".juneau-view-ribbon-btn svg {"), body);
		assertTrue(body.contains("fill: currentColor"), body);
	}

	@Test void e03_rendersJs_tagRendererNormalizesCssTokenToMatchConsoleUi() throws Exception {
		// Regression: the `tag` renderer must mirror console-ui's Tag#normalize/TagHtmlRender token algorithm
		// (lowercase both <domain> and <value> into the `.tag.<domain>.<value>` CSS token) so themed chrome.css
		// rules (e.g. `.tag.status.released`) match - a raw "RELEASED" cell must no longer render as an
		// unthemed neutral chip.  Content-substring coverage only: executing this renderer to check its exact
		// lowercased/hyphenated output would need a browser fixture.
		var body = cWithMixin.get(ViewsMixin.RENDERS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("normalizeTagToken("), body);
		var tagRendererStart = body.indexOf("registerRenderer(\"tag\"");
		assertTrue(tagRendererStart >= 0, () -> "tag renderer not found:\n" + body);
		var tagRendererEnd = body.indexOf("registerRenderer(", tagRendererStart + 1);
		var tagRendererRegion = body.substring(tagRendererStart, tagRendererEnd < 0 ? body.length() : tagRendererEnd);
		assertTrue(tagRendererRegion.contains("normalizeTagToken(domain)"), tagRendererRegion);
		assertTrue(tagRendererRegion.contains("normalizeTagToken(value)"), tagRendererRegion);
		// The RAW value (not the normalized token) must still be what the user sees as display text.
		assertTrue(tagRendererRegion.contains("escHtml(value)"), tagRendererRegion);
	}

	//------------------------------------------------------------------------------------------------------------------
	// f) B.7 - juneau-ribbon.js runtime (feature-detected export + column-search-value contribution)
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_ribbonJs_hasFeatureDetectedExportAndParamContribution() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("Buttons"), body);       // feature-detect DataTables Buttons
		assertTrue(body.contains("feature"), body);        // feature-detection markers
		assertTrue(body.contains("columns["), body);       // mirrors RibbonAction.toQueryParams' columns[N][search][value]
	}

	@Test void f02_ribbonJs_rendersIconOnlyButtonsWithAriaLabel() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("setAttribute(\"aria-label\""), body);
		assertTrue(body.contains("stampChromeTip("), body);
		assertTrue(body.contains("resolveButtonIcon("), body);
		assertTrue(body.contains("NS.icons.resolveIcon("), body);
		var buttonFnStart = body.indexOf("function button(");
		assertTrue(buttonFnStart >= 0, () -> "function button( not found:\n" + body);
		var buttonFnEnd = body.indexOf("\n\t}", buttonFnStart);
		var buttonFnBody = body.substring(buttonFnStart, buttonFnEnd < 0 ? body.length() : buttonFnEnd);
		assertTrue(buttonFnBody.contains("stampChromeTip(b, label)"), buttonFnBody);
		assertFalse(buttonFnBody.contains("b.title ="), buttonFnBody);
	}

	@Test void f02b_ribbonJs_stampsIconAppearanceClassWhenRequested() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		var buttonFnStart = body.indexOf("function button(");
		assertTrue(buttonFnStart >= 0, () -> "function button( not found:\n" + body);
		var buttonFnEnd = body.indexOf("\n\t}", buttonFnStart);
		var buttonFnBody = body.substring(buttonFnStart, buttonFnEnd < 0 ? body.length() : buttonFnEnd);
		assertTrue(buttonFnBody.contains("juneau-view-ribbon-btn--icon"), buttonFnBody);
		assertTrue(buttonFnBody.contains("appearance === \"icon\""), buttonFnBody);
	}

	@Test void f03_ribbonJs_exportButtonsTriggerDataTablesButtonsApi() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		var exportStart = body.indexOf("a.type === \"export\"");
		assertTrue(exportStart >= 0, () -> "export branch not found:\n" + body);
		var exportEnd = body.indexOf("if (a.type ===", exportStart + 1);
		var exportRegion = body.substring(exportStart, exportEnd < 0 ? body.length() : exportEnd);
		assertTrue(exportRegion.contains(".button("), exportRegion);
		assertTrue(exportRegion.contains(".trigger("), exportRegion);
		assertFalse(exportRegion.contains(".buttons().container().appendTo(bar)"), exportRegion);
	}

	/**
	 * Control-row layout item 2/5 (single segmented ribbon): the export cluster's buttons, and any two adjacent
	 * actions sharing a {@code group} id, must be wrapped in ONE ".juneau-view-ribbon-group" span via the local
	 * {@code place(el, groupId)} helper - not appended as loose siblings of "bar" (which would render as
	 * individually-bordered buttons rather than one shared-border segmented cluster).
	 */
	@Test void f04_ribbonJs_groupsExportButtonsAndSharedGroupIdActionsIntoOneSegmentedCluster() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		var fnBody = functionBody(body, "function buildRibbon(");
		assertTrue(fnBody.contains("function place("), fnBody);
		assertTrue(fnBody.contains("juneau-view-ribbon-group"), fnBody);
		// Ungrouped icon buttons (export, collapseAll, etc.) share one synthetic cluster so they render as
		// a connected ribbon rather than orphan glyphs.  refresh is excluded from that cluster by default - it is
		// normalized into its own trailing group instead (see normalizeRibbon) - unless it declares an explicit
		// .group() of its own, in which case it joins that group like any other action.
		assertTrue(fnBody.contains("__ungrouped"), fnBody);
		assertTrue(fnBody.contains("place("), fnBody);
		// A divider always closes any open cluster (a divider is a deliberate visual break, not a grouping seam).
		var dividerStart = fnBody.indexOf("a.type === \"divider\"");
		var dividerEnd = fnBody.indexOf("return;", dividerStart);
		assertTrue(fnBody.substring(dividerStart, dividerEnd).contains("openGroup = null"), fnBody);
	}

	/**
	 * The legacy {@code columnSearchToggle} ribbon type (and its hidden per-column search row) is gone, superseded by
	 * the per-column header search icon + popover: neither the ribbon runtime nor the views runtime may
	 * ship the type, its toggle function or its icon-map entry any more.
	 */
	@Test void f05_ribbonJs_noLongerShipsTheLegacyColumnSearchToggle() throws Exception {
		var body = cWithMixin.get(ViewsMixin.RIBBON_JS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains("columnSearchToggle"), body);
		assertFalse(body.contains("toggleColumnSearch"), body);
		assertFalse(body.contains("manage_search"), body);
	}

	//------------------------------------------------------------------------------------------------------------------
	// g) B.8 - juneau-views.js initializer
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_viewsJs_hasInitializerLogic() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("JSON.parse"), body);     // reads the sidecar
		assertTrue(body.contains("serverSide"), body);     // wires server-side ajax mode
		assertTrue(body.contains("createdRow"), body);     // applies rowClassRules
	}

	@Test void g04_viewsJs_columnDefsSetDefaultContentForUndefinedSafety() throws Exception {
		// Regression: a nullable column's value is OMITTED (not null) by the server's JSON serializer, so
		// DataTables' data accessor sees `undefined` and throws "Requested unknown parameter" (datatables.net/tn/4)
		// before any renderer runs.  Every generated column def must set defaultContent so DataTables substitutes
		// that value instead of warning - content-substring coverage only: proving the undefined-safe behavior would
		// mean booting DataTables itself, which the module's browser harness deliberately stubs out rather than loads.
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		var buildColumnDefStart = body.indexOf("function buildColumnDef(");
		assertTrue(buildColumnDefStart >= 0, () -> "buildColumnDef not found:\n" + body);
		var buildColumnDefEnd = body.indexOf("\n\t}", buildColumnDefStart);
		var buildColumnDefBody = body.substring(buildColumnDefStart, buildColumnDefEnd < 0 ? body.length() : buildColumnDefEnd);
		assertTrue(buildColumnDefBody.contains("defaultContent:"), buildColumnDefBody);
	}

	@Test void g05_viewsJs_hasSearchLanguagePolishAndPageSizeVocabulary() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("searchPlaceholder"), body);
		assertTrue(body.contains("\"Search\""), body);
		assertTrue(body.contains("tn(\"juneau.views.rows\", 25,"), body);
		assertTrue(body.contains("tn(\"juneau.views.rows\", 100,"), body);
		assertTrue(body.contains("\"All rows\""), body);
		assertTrue(body.contains("pageLength"), body);
	}



	//------------------------------------------------------------------------------------------------------------------
	// h) Ribbon icons - juneau-icons.js icon registry
	//------------------------------------------------------------------------------------------------------------------

	@Test void h02_iconsJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.ICONS_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-icons.js");
	}

	@Test void h03_iconsJs_hasRegistryAndBundledGlyphs() throws Exception {
		var body = cWithMixin.get(ViewsMixin.ICONS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("registerIcon("), body);
		assertTrue(body.contains("resolveIcon("), body);
		assertTrue(body.contains("juneau-symbols.svg"), body);
		assertTrue(body.contains("juneau-symbols-material.svg"), body);
		assertTrue(body.contains("function pack("), body);
		for (var name : new String[]{
				"content_copy", "csv", "table", "picture_as_pdf", "refresh", "manage_search", "unfold_less",
				"first_page", "chevron_left", "chevron_right", "last_page", "first_page_thin", "chevron_left_thin", "chevron_right_thin", "last_page_thin", "expand_more_thin", "tune", "filter_alt", "expand_more", "sort"})
			assertTrue(body.contains("\"" + name + "\""), () -> "missing bundled glyph '" + name + "':\n" + body);
	}

	@Test void h04_symbolsSvg_served_andKeyFileIsNot() throws Exception {
		cWithMixin.get(ViewsMixin.SYMBOLS_SVG_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("image/svg+xml")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("juneau-sym-copy");
		cWithMixin.get("/juneau-symbols-key.svg").run().assertStatus(404);
	}

	@Test void h04b_symbolsSvg_carriesTrash() throws Exception {
		cWithMixin.get(ViewsMixin.SYMBOLS_SVG_PATH).run().assertStatus(200).assertContent().asString().isContains("id=\"juneau-sym-trash\"");
	}

	/** The detail header tile, the link-action look and the fields-grid separators are token-based rules in the served CSS. */
	@Test void o10_viewsCss_hasHeaderTile_linkAction_andFieldSeparators() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var tile = body.indexOf(".juneau-view-detail-header .juneau-view-detail-icon {");
		assertTrue(tile >= 0, body);
		assertTrue(body.substring(tile, body.indexOf("}", tile)).contains("background: var(--jc-"), body);
		var link = body.indexOf("a.juneau-view-detail-action {");
		assertTrue(link >= 0, body);
		assertTrue(body.substring(link, body.indexOf("}", link)).contains("text-decoration: none"), body);
		var sep = body.indexOf(".juneau-view-detail-fields > .juneau-view-detail-field:last-child {");
		assertTrue(sep >= 0, body);
		assertTrue(body.substring(sep, body.indexOf("}", sep)).contains("border-bottom: 1px solid transparent"), body);
		assertFalse(body.contains("slds"), body);
	}

	@Test void h05_symbolsMaterialSvg_served() throws Exception {
		var body = cWithMixin.get(ViewsMixin.SYMBOLS_MATERIAL_SVG_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("image/svg+xml")
			.assertHeader("Cache-Control").isContains("max-age")
			.getContent().asString();
		assertTrue(body.contains("juneau-sym-copy"), body);
		assertTrue(body.contains("viewBox=\"0 -960 960 960\""), body);
		DualHatGuard.assertClean(body);
		assertFalse(body.contains("icon-overrides"), body);
	}

	@Test void h06_symbolsLucideSvg_served() throws Exception {
		var body = cWithMixin.get(ViewsMixin.SYMBOLS_LUCIDE_SVG_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("image/svg+xml")
			.assertHeader("Cache-Control").isContains("max-age")
			.getContent().asString();
		assertTrue(body.contains("juneau-sym-circle_check"), body);
		DualHatGuard.assertClean(body);
	}

	//------------------------------------------------------------------------------------------------------------------
	// i) viewAssetUrl(RestRequest, path): a real, resolved, browser-fetchable URL (not "servlet:...")
	//------------------------------------------------------------------------------------------------------------------

	/** Echoes the request-aware overload's resolved URL as a plain-text response, for assertion below. */
	@Rest(mixins=ViewsMixin.class)
	public static class AssetUrlHost extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/echo-asset-url") public String echoAssetUrl(RestRequest req) {
			return ViewsMixin.viewAssetUrl(req, ViewsMixin.VIEWS_JS_PATH);
		}
	}

	@Test void i01_requestAwareOverload_resolvesToARealUrl_notAServletPrefixedLiteral() throws Exception {
		var url = MockRestClient.buildLax(AssetUrlHost.class).get("/echo-asset-url").accept("text/plain").run()
			.assertStatus(200).getContent().asString();
		// The whole point of FG-4: the literal "servlet:" scheme must NOT leak into the resolved result - a
		// template-rendering consumer downstream of Juneau's own HTML serializer would otherwise receive it
		// verbatim and fetch nothing.
		assertFalse(url.startsWith("servlet:"), url);
		assertTrue(url.endsWith(ViewsMixin.VIEWS_JS_PATH.substring(1)) || url.contains(ViewsMixin.VIEWS_JS_PATH + "?v="), url);
	}

	@Test void i02_requestAwareOverload_carriesTheSameVersionAndContentHashCacheBuster() throws Exception {
		var url = MockRestClient.buildLax(AssetUrlHost.class).get("/echo-asset-url").accept("text/plain").run()
			.assertStatus(200).getContent().asString();
		var staticForm = ViewsMixin.viewAssetUrl(ViewsMixin.VIEWS_JS_PATH);
		var expectedSuffix = staticForm.substring(staticForm.indexOf("?v="));
		assertTrue(url.endsWith(expectedSuffix), url);
	}

	@Test void i03_requestAwareOverload_resolvesUnderANonRootHostMount() throws Exception {
		var c = MockRestClient.createLax(AssetUrlHost.class).servletPath("/rest/admin").build();
		var url = c.get("/echo-asset-url").accept("text/plain").run().assertStatus(200).getContent().asString();
		assertTrue(url.startsWith("/rest/admin" + ViewsMixin.VIEWS_JS_PATH), url);
	}

	@Test void i04_requestAwareOverload_resolvedUrlIsActuallyFetchableAtThatMount() throws Exception {
		// Round-trip proof: the URL this overload hands a template is not just shaped right - fetching it (minus
		// the query string) against the SAME mount actually serves the asset.
		var c = MockRestClient.createLax(AssetUrlHost.class).servletPath("/rest/admin").build();
		var url = c.get("/echo-asset-url").accept("text/plain").run().assertStatus(200).getContent().asString();
		var pathOnly = url.substring(0, url.indexOf('?'));
		var relative = pathOnly.substring("/rest/admin".length());
		c.get(relative).run().assertStatus(200);
	}

	//------------------------------------------------------------------------------------------------------------------
	// n) Ribbon responsive cleanup (tab/sub-tab scroll, control-row wrap, toolbar wrapper)
	//------------------------------------------------------------------------------------------------------------------

	@Test void n01_viewsCss_tabBarScrollsInsteadOfWraps() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var barStart = body.indexOf(".jc-tab-bar,\n.jc-subtab-bar {");
		assertTrue(barStart >= 0, () -> ".jc-tab-bar,\\n.jc-subtab-bar { not found:\n" + body);
		var barEnd = body.indexOf("}", barStart);
		var barRegion = body.substring(barStart, barEnd);
		assertTrue(barRegion.contains("flex-wrap: nowrap"), barRegion);
		assertTrue(barRegion.contains("overflow-x: auto"), barRegion);
		assertFalse(barRegion.contains("flex-wrap: wrap;"), barRegion);

		var tabStart = body.indexOf(".jc-tab,\n.jc-subtab {");
		assertTrue(tabStart >= 0, () -> ".jc-tab,\\n.jc-subtab { not found:\n" + body);
		var tabEnd = body.indexOf("}", tabStart);
		var tabRegion = body.substring(tabStart, tabEnd);
		assertTrue(tabRegion.contains("flex: 0 0 auto"), tabRegion);
	}

	@Test void n02_viewsJs_wrapsRibbonAndSearchInToolbarRow() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_JS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("function buildToolbarRow("), body);
		assertTrue(body.contains("function findViewWrapper("), body);
		assertTrue(body.contains("juneau-view-toolbar-row"), body);
		assertTrue(body.contains(".querySelector(\".dataTables_filter, .dt-search\""), body);
		assertTrue(body.contains(".dt-container, .dataTables_wrapper"), body);
	}

	@Test void n03_viewsCss_controlRowsWrapAndDividerIsSpacing() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-toolbar-row {"), body);
		var rowStart = body.indexOf(".juneau-view-toolbar-row {");
		var rowEnd = body.indexOf("}", rowStart);
		var rowRegion = body.substring(rowStart, rowEnd);
		assertTrue(rowRegion.contains("flex-wrap: wrap"), rowRegion);
		assertTrue(rowRegion.contains("min-width: 0"), rowRegion);
		assertTrue(rowRegion.contains("overflow-x: visible"), rowRegion);
		assertFalse(rowRegion.contains("flex-wrap: nowrap"), rowRegion);
		assertFalse(rowRegion.contains("overflow-x: auto"), rowRegion);
		// Control-row layout: LEFT cluster + RIGHT cluster, pushed apart so the right cluster stays right-aligned
		// (superseded the old single-cluster "justify-content: flex-start").
		assertTrue(rowRegion.contains("justify-content: space-between"), rowRegion);

		assertTrue(body.contains(".juneau-view-ribbon-divider {"), body);
		var divStart = body.indexOf(".juneau-view-ribbon-divider {");
		var divEnd = body.indexOf("}", divStart);
		var divRegion = body.substring(divStart, divEnd);
		assertFalse(divRegion.contains("border"), divRegion);
	}

	//------------------------------------------------------------------------------------------------------------------
	// o) Control-row layout restructure (LEFT page-controls / RIGHT search+ribbon+refresh clusters)
	//------------------------------------------------------------------------------------------------------------------

	@Test void o01_viewsCss_hasLeftAndRightToolbarClusterShapes() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-toolbar-left,\n.juneau-view-toolbar-right {"), body);
		var start = body.indexOf(".juneau-view-toolbar-left,\n.juneau-view-toolbar-right {");
		var end = body.indexOf("}", start);
		var region = body.substring(start, end);
		assertTrue(region.contains("display: flex"), region);
		assertTrue(region.contains("flex-wrap: wrap"), region);
		assertFalse(region.contains("flex-wrap: nowrap"), region);

		assertTrue(body.contains(".juneau-view-toolbar-right .dataTables_filter,"), body);
		assertTrue(body.contains(".juneau-view-toolbar-right .dt-search {"), body);
		var searchStart = body.indexOf(".juneau-view-toolbar-right .dt-search {");
		var searchEnd = body.indexOf("}", searchStart);
		assertTrue(body.substring(searchStart, searchEnd).contains("display: inline-flex"), body);
	}

	/**
	 * Standard table toolbar (spec section 4): the right cluster hugs the right edge even once it wraps onto its own
	 * line, its ribbon wraps between groups, and a toolbar group never splits.  The ribbon member buttons get no
	 * border colour from this file (cascade Rule 1): a views-side colour rule tied chrome's pressed-toggle accent
	 * on specificity and won on source order.
	 */
	@Test void o12_viewsCss_toolbarGroupsWrapWholeAndRibbonButtonsCarryNoColour() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var right = rule(body, ".juneau-view-toolbar-row > .juneau-view-toolbar-right {");
		assertTrue(right.contains("margin-inline-start: auto"), right);
		assertTrue(right.contains("justify-content: flex-end"), right);
		assertTrue(right.contains("flex: 0 1 auto"), right);
		var bar = rule(body, ".juneau-view-toolbar-right > .juneau-view-ribbon {");
		assertTrue(bar.contains("flex-wrap: wrap"), bar);
		var group = rule(body, ".juneau-view-toolbar-right .juneau-view-ribbon-group {");
		assertTrue(group.contains("flex: none"), group);
		assertTrue(group.contains("white-space: nowrap"), group);
		var search = rule(body, ".juneau-view-toolbar-right .dt-search {");
		assertTrue(search.contains("min-width:"), search);
		assertFalse(body.contains("div.dt-container .juneau-view-ribbon-btn,"), body);
	}

	/** The body of the first rule whose selector text ends with {@code open}. */
	private static String rule(String css, String open) {
		var start = css.indexOf(open);
		assertTrue(start >= 0, () -> "missing rule " + open);
		return css.substring(start, css.indexOf("}", start));
	}

	/**
	 * Control-row layout item 2/5 (single segmented ribbon): the group is one OUTER chrome - member buttons
	 * drop their inner vertical borders (left/right none; first restores left, last restores right) with
	 * rounding only on the outer ends.  A gap or a per-button box border would draw inner outlines.
	 */
	@Test void o02_viewsCss_ribbonGroupCollapsesSharedBordersRoundedOnlyOnOuterEnds() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-ribbon-group { display: inline-flex;"), body);

		assertTrue(body.contains(".juneau-view-ribbon-group .juneau-view-ribbon-btn {"), body);
		var memberStart = body.indexOf(".juneau-view-ribbon-group .juneau-view-ribbon-btn {");
		var memberEnd = body.indexOf("}", memberStart);
		var memberRegion = body.substring(memberStart, memberEnd);
		assertTrue(memberRegion.contains("border-radius: 0"), memberRegion);
		assertTrue(memberRegion.contains("border-inline-start-width: 0"), memberRegion);
		assertTrue(memberRegion.contains("border-inline-start-style: none"), memberRegion);
		assertTrue(memberRegion.contains("border-inline-end-width: 0"), memberRegion);
		assertTrue(memberRegion.contains("border-inline-end-style: none"), memberRegion);
		assertFalse(memberRegion.contains("margin-inline-start: -1px"), memberRegion);

		assertTrue(body.contains(".juneau-view-ribbon-group .juneau-view-ribbon-btn:first-child {"), body);
		assertTrue(body.contains(".juneau-view-ribbon-group .juneau-view-ribbon-btn:last-child {"), body);
		assertTrue(body.contains(".juneau-view-ribbon-group .juneau-view-ribbon-btn:only-child {"), body);
	}

	/**
	 * Regression guard, mirroring the ribbon-group guard: the base group rule above must null
	 * the side borders with LONGHAND width/style only - never a colour-resetting shorthand
	 * ({@code border-left}/{@code border-right}) or an explicit {@code border-*-color} - so this rule's
	 * {@code (0,0,2,0)} specificity never re-wins the border-color fight console-ui's {@code chrome.css} themes
	 * with {@code var(--jc-border)}.  Extends {@code LD-H}'s existing end-cap longhand discipline one rule
	 * earlier, to the base rule those end-caps sit below.
	 */
	@Test void o10_viewsCss_ribbonGroupBaseRuleLeavesBorderColorUnset() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var memberStart = body.indexOf(".juneau-view-ribbon-group .juneau-view-ribbon-btn {");
		var memberEnd = body.indexOf("}", memberStart);
		var memberRegion = body.substring(memberStart, memberEnd);
		assertFalse(memberRegion.contains("border-left:"), memberRegion);
		assertFalse(memberRegion.contains("border-right:"), memberRegion);
		assertFalse(memberRegion.contains("border-left-color"), memberRegion);
		assertFalse(memberRegion.contains("border-right-color"), memberRegion);
		assertFalse(memberRegion.contains("border-color"), memberRegion);

		// The end-cap rules must stay color-free too, so none of them re-opens the fight the base rule stays out of.
		for (var selector : new String[]{
			".juneau-view-ribbon-group .juneau-view-ribbon-btn:first-child {",
			".juneau-view-ribbon-group .juneau-view-ribbon-btn:last-child {",
			".juneau-view-ribbon-group .juneau-view-ribbon-btn:only-child {"
		}) {
			assertTrue(body.contains(selector), body);
			var start = body.indexOf(selector);
			var end = body.indexOf("}", start);
			var region = body.substring(start, end);
			assertFalse(region.contains("border-left:"), region);
			assertFalse(region.contains("border-right:"), region);
			assertFalse(region.contains("border-left-color"), region);
			assertFalse(region.contains("border-right-color"), region);
		}
	}

	/**
	 * Tab-mode strip shape: the SAME {@code .juneau-view-ribbon-group} carries a {@code data-juneau-strip-mode="tab"}
	 * visual variant (floor line under the strip, square bottom corners on the end caps, the active tab overlapping
	 * the divider) reused by multi-section row-details.  The neutral shape lives here; color lives in chrome.css.
	 */
	@Test void o05_viewsCss_ribbonGroupHasTabModeStripVariant() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = ".juneau-view-ribbon-group[data-juneau-strip-mode=\"tab\"]";
		assertTrue(body.contains(sel + " {"), body);
		var start = body.indexOf(sel + " {");
		var region = body.substring(start, body.indexOf("}", start));
		assertTrue(region.contains("border-bottom-width: 1px") && region.contains("border-bottom-style: solid"), region);   // the floor line
		// Scroll, no "more" menu: the inner scroll box scrolls, and strips without one scroll on the group itself.
		var scrollBox = body.indexOf(".juneau-view-tabs-scroll {");
		assertTrue(scrollBox >= 0 && body.substring(scrollBox, body.indexOf("}", scrollBox)).contains("overflow-x: auto"), body);
		var fallback = body.indexOf(sel + ":not(:has(> .juneau-view-tabs-scroll)) {");
		assertTrue(fallback >= 0 && body.substring(fallback, body.indexOf("}", fallback)).contains("overflow-x: auto"), body);
		assertTrue(region.contains("white-space: nowrap"), region);

		// Only the selected tab overlaps the floor line (margin-bottom: -1px); unselected tabs do not.
		var selSel = sel + " .juneau-view-ribbon-btn[aria-selected=\"true\"] {";
		assertTrue(body.contains(selSel), body);
		var selStart = body.indexOf(selSel);
		assertTrue(body.substring(selStart, body.indexOf("}", selStart)).contains("margin-bottom: -1px"), body);

		// Each tab keeps its own rounded top corners; there is no end-cap squaring any more.
		var btnSel = sel + " .juneau-view-ribbon-btn {";
		assertTrue(body.contains(btnSel), body);
		var btnStart = body.indexOf(btnSel);
		assertTrue(body.substring(btnStart, body.indexOf("}", btnStart)).contains("border-radius: 4px 4px 0 0"), body);
		assertFalse(body.contains(sel + " .juneau-view-ribbon-btn:first-child {"), body);
	}

	/** The global folder-tab look: pane-container marker present, the old dialog "folder" nav variant gone. */
	@Test void o05b_folderTabLook() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("[data-juneau-strip-panel]"), body);
		assertFalse(body.contains("data-nav=\"folder\""), body);
	}

	/**
	 * Detail tabs are no longer INDEPENDENT of the generic strip - they are the generic tab-mode strip,
	 * unmodified.  The pill override this used to assert the existence of is what made the two diverge, and
	 * deleting it is the whole of the fix, so what is pinned here is its ABSENCE.
	 *
	 * <p>Absence is asserted against the rule headers rather than against the bare selector, because the
	 * bar-slot host rule below still legitimately starts with that same selector text and would satisfy a naive
	 * {@code contains} check - the reason the original assertion here would have stayed green through the
	 * deletion instead of failing as the change that removed it expected.
	 */
	@Test void o06_viewsCss_hasDetailHeaderAndNoDetailTabOverride() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains(".juneau-view-detail-header {"), body);
		assertTrue(body.contains(".juneau-view-detail-title {"), body);
		assertTrue(body.contains(".juneau-view-detail-icon {"), body);
		var pill = ".juneau-view-ribbon-group.juneau-view-detail-tabs[data-juneau-strip-mode=\"tab\"]";
		assertFalse(body.contains(pill + " {"), body);
		assertFalse(body.contains(pill + " .juneau-view-ribbon-btn"), body);
		// The one detail-tabs selector that survives positions a trailing bar-slot region; it does not repaint
		// the strip.
		assertTrue(body.contains(pill + "[data-juneau-strip-trailed]"), body);
		assertTrue(body.contains(".juneau-sym-flip-x"), body);
	}

	/**
	 * The value-slot variant for a field-hosted {@code fieldGrid} catalog {@code actions} bar.
	 *
	 * <p>
	 * Three things are asserted, and each is load-bearing rather than descriptive.  <b>Placement:</b> the inline
	 * field block is a two-column grid of label then value, so a bar arriving as a third child auto-places under
	 * the LABEL unless a column is named - the one arrangement a value-slot bar exists to rule out.  <b>Margin:</b>
	 * the shared bar rule reserves space beneath itself, which breaks a field row's separator rhythm, so the
	 * variant has to neutralise it. <b>Layering:</b> the variant is a descendant selector on top of the single
	 * shared button recipe, which is what keeps a field bar and a panel bar sharing one treatment instead of
	 * forking into two.
	 */
	@Test void o07_viewsCss_hasFieldHostedActionBarVariant() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = ".juneau-view-detail-field .juneau-view-detail-actions {";
		var at = body.indexOf(sel);
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("grid-column: 2"),
			() -> "without an explicit column the bar auto-places under the label: " + rule);
		assertTrue(rule.contains("margin: 0"),
			() -> "the shared bar's bottom margin has to be neutralised inside a field row: " + rule);
		// The variant must come AFTER the un-prefixed shared rule it narrows, and must not have replaced it.
		var shared = body.indexOf("\n.juneau-view-detail-actions {");
		assertTrue(shared >= 0 && shared < at, body);
		// Layered on the shared button recipe, never a fork of it.
		assertTrue(body.contains(".juneau-view-detail-action {"), body);
		assertTrue(body.contains(".juneau-view-detail-field .juneau-view-detail-action {"), body);
	}

	/**
	 * The one-column override for a field-hosted bar: a {@code STACKED}-layout ancestor and a titled
	 * {@code MARKDOWN} field under {@code INLINE} are the same one-column declaration, so one shared rule resets
	 * the bar back onto column 1 for both shapes instead of letting the two-column {@code o07} variant's
	 * explicit column placement mint an implicit second column.
	 */
	@Test void o08_viewsCss_hasOneColumnFieldActionBarOverride() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = ".juneau-view-detail-fields-inline > .juneau-view-detail-field-markdown .juneau-view-detail-actions {";
		var at = body.indexOf(sel);
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("grid-column: 1"),
			() -> "a one-column ancestor has no second column - the bar must be reset to column 1: " + rule);
		// Shared with the STACKED ancestor via a comma-joined selector, not a private duplicate rule.
		var stackedSel = ".juneau-view-detail-fields-stacked > .juneau-view-detail-field .juneau-view-detail-actions,";
		var stackedAt = body.lastIndexOf(stackedSel, at);
		assertTrue(stackedAt >= 0 && stackedAt < at, body);
		// Must come AFTER the two-column INLINE rule it narrows, so it wins on source order as well as specificity.
		var twoColumn = body.indexOf(".juneau-view-detail-field .juneau-view-detail-actions {");
		assertTrue(twoColumn >= 0 && twoColumn < at, body);
	}

	@Test void o03_viewsCss_noLongerShipsTheLegacyColumnSearchRow() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertFalse(body.contains("juneau-view-columnsearch"), body);
	}

	@Test void o04_viewsCss_hasCompactDataTableDensityAndHairlineGrid() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("padding: 2px 5px"), body);
		// Reference body type: 0.75rem/12px -> 0.8333rem/13.333px. Toolbar stays 12px
		// (unchanged, C0016b) via var(--jc-chrome-font-size-1) rather than this cell-level literal.
		assertTrue(body.contains("font-size: 0.8333rem"), body);
		assertTrue(body.contains("font-weight: normal"), body);
		assertTrue(body.contains("flex-direction: row !important"), body);
		assertTrue(body.contains("content: none"), body);
		assertTrue(body.contains("border-collapse: collapse"), body);
		assertTrue(body.contains("--jc-table-border: #dee2e6"), body);
		var tableSel = "table[data-juneau-view],\ntable.dataTable {";
		var tableAt = body.indexOf(tableSel);
		assertTrue(tableAt >= 0, body);
		var tableRule = body.substring(tableAt, body.indexOf("}", tableAt));
		assertTrue(tableRule.contains("border-top-width: 1px"), tableRule);
		assertTrue(tableRule.contains("border-width: 1px"), tableRule);
		assertTrue(tableRule.contains("border-style: solid"), tableRule);
		assertFalse(tableRule.contains("border: 1px solid"),
			"colourless border shorthand paints the top edge as --jc-text: " + tableRule);
		assertFalse(tableRule.contains("border-top-width: 2px"),
			"table top edge is a 1px gray hairline, not a 2px ink bar: " + tableRule);
	}

	/**
	 * Reference-look pass, issue 1+2 (header): its font-size is its OWN, smaller
	 * step ({@code var(--jc-chrome-font-size-1)}, 0.75rem/12px) rather than the body row's 0.8333rem/13.333px
	 * pin from {@code o04} above. Scoped to the thead cell rule specifically, not the shared table-level
	 * font-size at the top of the file (which stays the body-row size - see {@code o04}'s comment).
	 *
	 * <p>
	 * A later refinement makes the header cell's background EXPLICIT opaque
	 * white, rather than merely unset: a host cannot be assumed never to tint it ambiently the way the reference
	 * rendering happens to avoid. The same refinement reserves a 24px content-box on the header cell's own
	 * {@code line-height} (spending the previously-unspent {@code --jc-space-5} step) so the header row totals
	 * the reference rendered 32px (4+4 padding + 24 content) even on a host whose vendored DataTables build ships
	 * no sort-icon spacer of its own to imply that height.
	 */
	@Test void o04b_viewsCss_headerCellIsWhiteAndUsesSmallerTypeStep() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = "table[data-juneau-view] > thead > tr > th,\n"
			+ "table[data-juneau-view] > thead > tr > td,\n"
			+ "table.dataTable > thead > tr > th,\n"
			+ "table.dataTable > thead > tr > td {";
		var at = body.indexOf(sel);
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("font-size: var(--jc-chrome-font-size-1)"),
			() -> "header type is its own smaller step (reference: 0.75rem/12px), spent via the existing token rather "
				+ "than a duplicate literal: " + rule);
		assertTrue(rule.contains("background-color: var(--jc-table-header-bg, #fff)"),
			() -> "the header cell must be EXPLICIT opaque white, matching the reference white header: " + rule);
		assertTrue(rule.contains("line-height: 1.35") && rule.contains("padding: 2px 5px"),
			() -> "the header row is slim, matching the body cell (2px vertical padding, 1.35 line-height): " + rule);
		assertFalse(rule.contains("font-size: 0.8333rem"),
			() -> "the header must NOT inherit the body row's larger type step: " + rule);
	}

	/**
	 * The reference tables are Bootstrap {@code table-bordered} at {@code #dee2e6}. Header and body
	 * cells carry that 1px grid ({@code --jc-table-border}); expander {@code tr.child} cells do not.
	 */
	@Test void o04c_viewsCss_headerAndBodyCellsHaveDee2e6Grid() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var theadSel = "table[data-juneau-view] > thead > tr > th,\n"
			+ "table[data-juneau-view] > thead > tr > td,\n"
			+ "table.dataTable > thead > tr > th,\n"
			+ "table.dataTable > thead > tr > td {";
		var theadAt = body.indexOf(theadSel);
		assertTrue(theadAt >= 0, body);
		var theadRule = body.substring(theadAt, body.indexOf("}", theadAt));
		// Header cells: no side borders, a light 2px top edge and a dark 1px bottom edge (token-driven).
		assertTrue(theadRule.contains("border-width: 2px 0 1px 0"), theadRule);
		assertTrue(theadRule.contains("var(--jc-table-head-border-top, #e5e5e5) transparent var(--jc-table-head-border-bottom, #6b6b6b) transparent"), theadRule);
		assertFalse(theadRule.contains("border: none"), theadRule);

		var tbodySel = "table[data-juneau-view] > tbody > tr > th,\n"
			+ "table[data-juneau-view] > tbody > tr > td,\n"
			+ "table.dataTable > tbody > tr > th,\n"
			+ "table.dataTable > tbody > tr > td {";
		var tbodyAt = body.indexOf(tbodySel);
		assertTrue(tbodyAt >= 0, body);
		var tbodyRule = body.substring(tbodyAt, body.indexOf("}", tbodyAt));
		assertTrue(tbodyRule.contains("border-inline-start: 1px solid var(--jc-table-border, #dee2e6)"), tbodyRule);
		assertTrue(tbodyRule.contains("border-inline-end: 1px solid var(--jc-table-border, #dee2e6)"), tbodyRule);
		assertTrue(tbodyRule.contains("border-top: none"), tbodyRule);
		assertTrue(tbodyRule.contains("border-bottom: none"), tbodyRule);
		assertFalse(tbodyRule.contains("border: 1px solid var(--jc-table-border, #dee2e6)"),
			() -> "tbody must not restore horizontal cell hairlines via border shorthand: " + tbodyRule);
		assertTrue(tbodyRule.contains("line-height: 1.35"),
			() -> "tbody cells must pin the slim body line-height 1.35 (no min-height on td): " + tbodyRule);
		assertFalse(body.contains(".table-bordered"),
			() -> "do not copy the Bootstrap bordered-table class into Juneau CSS: " + body);
	}

	/**
	 * Linked first-data-column key weight (reference look): the reference {@code .table-key} is {@code font-weight: bold}
	 * (~700). This toolkit uses 600 on the linked cell immediately after the expander (and optional selection)
	 * column — one step lighter — without forcing black ink over hyperlink color.
	 */
	@Test void o04c2_viewsCss_linkedKeyColumnAfterExpanderIsSemibold() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = "table[data-juneau-view] > tbody > tr > td.juneau-view-detail-control + td > a,\n"
			+ "table[data-juneau-view] > tbody > tr > td.juneau-view-detail-control + td.juneau-view-select-cell + td > a,\n"
			+ "table.dataTable > tbody > tr > td.juneau-view-detail-control + td > a,\n"
			+ "table.dataTable > tbody > tr > td.juneau-view-detail-control + td.juneau-view-select-cell + td > a {";
		var at = body.indexOf(sel);
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("font-weight: 600"),
			() -> "linked key column must be semibold (600), one step under the reference .table-key bold/700: " + rule);
	}

	/**
	 * Reference-look pass: the header/body boundary is painted on the first BODY
	 * row's own top edge (mirroring the reference {@code table.dataTable>tbody>tr:first-child>td} exactly), not repeated
	 * on every row.  Colour is {@code --jc-table-rule} / {@code #bbbbbb} — the same stroke as the table floor —
	 * so a later chrome {@code border-color: --jc-table-border} cannot restore {@code #dee2e6} on the seam.
	 */
	@Test void o04d_viewsCss_hasHeaderBodyBoundaryOnFirstRowOnly() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = "table[data-juneau-view] > tbody > tr:first-child:not(.child) > th,\n"
			+ "table[data-juneau-view] > tbody > tr:first-child:not(.child) > td,\n"
			+ "table.dataTable > tbody > tr:first-child:not(.child) > th,\n"
			+ "table.dataTable > tbody > tr:first-child:not(.child) > td {";
		var at = body.indexOf(sel);
		assertTrue(at >= 0, body);
		var rule = body.substring(at, body.indexOf("}", at));
		assertTrue(rule.contains("border-top-width: 1px"), rule);
		assertTrue(rule.contains("border-top-style: solid"), rule);
		assertTrue(rule.contains("border-top-color: var(--jc-table-rule, #bbbbbb)"), rule);
	}

	/**
	 * Summary-view zebra: first data row is {@code #f3f3f3} (CSS odd / stripe token) so it does not blend
	 * into the white header; even rows stay {@code #FFFFFF}. DataTables may stamp the first row {@code even};
	 * inverted {@code tr.even}/{@code tr.odd} plus {@code nth-child} (and {@code nth-child(odd of :not(.child))})
	 * keep visual odd starting at row 1. {@code :not(.child)} keeps the expander row white.
	 */
	@Test void o04e_viewsCss_stripesFirstBodyRowf3f3f3ExcludingChild() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("--jc-table-row-bg: #ffffff;"), body);
		assertTrue(body.contains("--jc-table-stripe-bg: #f3f3f3;"), body);
		var oddSel = "table[data-juneau-view] > tbody > tr:nth-child(odd):not(.child),\n"
			+ "table.dataTable > tbody > tr:nth-child(odd):not(.child) {";
		var oddAt = body.indexOf(oddSel);
		assertTrue(oddAt >= 0, body);
		var oddRule = body.substring(oddAt, body.indexOf("}", oddAt));
		assertTrue(oddRule.contains("background-color: var(--jc-table-stripe-bg, #f3f3f3)"), oddRule);
		assertFalse(oddRule.contains("rgba(0, 0, 0, 0.05)"), oddRule);
		var evenSel = "table[data-juneau-view] > tbody > tr:nth-child(even):not(.child),\n"
			+ "table.dataTable > tbody > tr:nth-child(even):not(.child) {";
		var evenAt = body.indexOf(evenSel);
		assertTrue(evenAt >= 0, body);
		var evenRule = body.substring(evenAt, body.indexOf("}", evenAt));
		assertTrue(evenRule.contains("background-color: var(--jc-table-row-bg, #ffffff)"), evenRule);
		assertTrue(body.contains("nth-child(odd of :not(.child))"),
			() -> "expander child rows must not steal odd/even from data rows: " + body);
		assertTrue(body.contains("tr.even:not(.child)"),
			() -> "DataTables first-row-is-even class must paint the stripe, not white: " + body);
		assertFalse(body.contains("box-shadow: inset 0 0 0 9999px rgba(0, 0, 0, 0.05)"),
			() -> "the 5%-black odd-row wash must not remain: " + body);
	}

	/**
	 * The nine {@code --jc-detail-action-*} defaults must fall back to neutral, not to a brand accent: a themeless
	 * render, or a theme that supplies only a partial palette, still gets a legible button rather than a colour
	 * that reads as "the theme didn't apply". Both the delivered neutrals and the absence of every prior accent
	 * hex are asserted, so re-adding one of those values under a tenth name would still fail this test.
	 */
	@Test void o09_viewsCss_hasNeutralDetailActionDefaults() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var start = body.indexOf("--jc-detail-action-bg:");
		assertTrue(start >= 0, body);
		var end = body.indexOf("}", start);
		var block = body.substring(start, end);
		assertTrue(block.contains("--jc-detail-action-color: #4f4f4f;"), block);
		assertTrue(block.contains("--jc-detail-action-primary-bg: #4f4f4f;"), block);
		assertTrue(block.contains("--jc-detail-action-primary-bg-hover: #333333;"), block);
		assertTrue(block.contains("--jc-detail-action-primary-border: #333333;"), block);
		assertTrue(block.contains("--jc-detail-action-primary-bg-disabled: #8a8a8a;"), block);
		for (var accent : new String[]{"#1a5297", "#005fb2", "#144279", "#93a8c2"})
			assertFalse(block.contains(accent), () -> "accent colour leaked back into the detail-action defaults: " + accent + " in " + block);
	}

	/**
	 * Regression guard, superseded (replaced by a
	 * reference-look follow-up): {@code o11} used to guard the paging-pill's central-segment divider's border
	 * color null-out. That divider is now removed outright rather than recoloured - it was the actual root
	 * cause of a styling defect that repeated console-side band-aids never fixed, since a color/override in
	 * the CONSUMING app cannot zero out a width+style pair the FRAMEWORK's own shipped rule re-asserts. The reference
	 * center range segment has no side border at all, so the menu-button
	 * segment now matches it exactly: no {@code border-right}/{@code border-left} declaration of any kind.
	 */
	@Test void o11_viewsCss_pagingpillMenuwrapHasNoDivider() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		var sel = ".juneau-view-pagingpill-menuwrap {\n	position: relative;";
		assertTrue(body.contains(sel), body);
		var start = body.indexOf(sel);
		var end = body.indexOf("}", start);
		var region = body.substring(start, end);
		assertFalse(region.contains("border-right"), region);
		assertFalse(region.contains("border-left"), region);
	}

	//------------------------------------------------------------------------------------------------------------------
	// p) ViewTable/Detail chrome reference leftovers (toolbar search colour, detail expander opacity)
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * DF-3: the toolbar search input gets a grey control border and grey text at passing contrast, via new
	 * chrome-wide tokens rather than a bare colourless {@code border: 1px solid} - fixing the framework default
	 * so console-ui's own MT-11 fix does not have to fork a second border colour in {@code console.css}.
	 * Also pins {@code appearance:none} so macOS/WebKit UA text-field chrome cannot paint a darker platform
	 * border over the authored token (the Search-vs-ribbon mismatch James reported after the #ced4da retoken).
	 * Selectors are {@code div.dt-container div.dt-search input} (0,2,3) so they beat DataTables'
	 * {@code div.dt-container .dt-search input { border: 1px solid #aaa }} (0,2,2).
	 */
	@Test void p01a_viewsCss_toolbarSearchInputHasGreyBorderAndText() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("--jc-chrome-control-border: var(--jc-control-border, #ced4da);"), body);
		assertTrue(body.contains("--jc-chrome-button-border: var(--jc-chrome-control-border);"), body);
		assertTrue(body.contains("--jc-chrome-disabled-border: var(--jc-chrome-control-border);"), body);
		assertTrue(body.contains("--jc-chrome-control-text: #4f4f4f;"), body);
		assertTrue(body.contains("div.dt-container div.dt-search input,\n"
			+ "div.dataTables_wrapper div.dataTables_filter input {"), body);
		var start = body.indexOf("div.dt-container div.dt-search input,");
		var end = body.indexOf("}", start);
		var region = body.substring(start, end);
		// Cascade Rule 1: chrome.css owns the field's border colour and fill; the ink is this file's ladder token.
		assertTrue(region.contains("border-width: 1px"), region);
		assertTrue(region.contains("border-style: solid"), region);
		assertFalse(region.contains("border: "), region);
		assertFalse(region.contains("border-color"), region);
		assertFalse(region.contains("background"), region);
		assertTrue(region.contains("color: var(--jc-chrome-control-text)"), region);
		assertTrue(region.contains("border-radius: var(--jc-chrome-control-radius)"), region);
		assertTrue(region.contains("appearance: none"), region);
		assertTrue(region.contains("-webkit-appearance: none"), region);
		assertTrue(region.contains("box-shadow: none"), region);
		assertTrue(body.contains("--jc-chrome-control-radius: 3.2px"), body);
	}

	/** DF-3, continued: the toolbar search placeholder colour. */
	@Test void p01b_viewsCss_toolbarSearchInputPlaceholderIsGrey() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("color: var(--jc-placeholder, #b4b5b6)"), body);
		assertTrue(body.contains(".dt-search input::placeholder"), body);
		assertTrue(body.contains(".dt-search input::-webkit-input-placeholder"), body);
	}

	/** DF-3, continued: focusing the toolbar search input draws no outline, glow or offset ring of its own. */
	@Test void p01c_viewsCss_toolbarSearchInputFocusHasNoRing() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("div.dt-container div.dt-search input:focus,"), body);
		assertTrue(body.contains("div.dt-container div.dt-search input:focus-visible,"), body);
		var focusStart = body.indexOf("div.dt-container div.dt-search input:focus,");
		var focusEnd = body.indexOf("}", focusStart);
		var focusRegion = body.substring(focusStart, focusEnd);
		assertTrue(focusRegion.contains("outline: none"), focusRegion);
		assertTrue(focusRegion.contains("box-shadow: none"), focusRegion);
		assertTrue(body.contains("--jc-chrome-control-focus-border: var(--jc-accent);"), body);
		assertFalse(focusRegion.contains("border-color"), focusRegion);
		assertFalse(focusRegion.contains("outline-offset"), focusRegion);
		assertFalse(focusRegion.contains("2px"), focusRegion);
	}

	/**
	 * The expanded-row Detail View is a flush content card: {@code --jc-card-bg} fill, inner padding,
	 * {@code margin: 0}, and child-row cells with {@code padding: 0} so the gray well cannot halo the panel.
	 */
	@Test void p02_viewsCss_detailExpanderSurfaceIsOpaqueContentCard() throws Exception {
		var body = cWithMixin.get(ViewsMixin.VIEWS_CSS_PATH).run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("table[data-juneau-view] > tbody > tr.child,\n"
			+ "table[data-juneau-view] > tbody > tr.child > td,\n"
			+ "table.dataTable > tbody > tr.child,\n"
			+ "table.dataTable > tbody > tr.child > td {"), body);
		var start = body.indexOf("table[data-juneau-view] > tbody > tr.child,");
		var end = body.indexOf("}", start);
		var child = body.substring(start, end);
		assertTrue(child.contains("background-color: var(--jc-card-bg)"), child);
		assertTrue(child.contains("padding: 0"), child);
		assertTrue(child.contains("border: none"), child);

		assertTrue(body.contains(".juneau-view-detail-panel {\n\tmargin: 0;"), body);
		var panelStart = body.indexOf(".juneau-view-detail-panel {\n\tmargin: 0;");
		var panelEnd = body.indexOf("}", panelStart);
		var panel = body.substring(panelStart, panelEnd);
		assertTrue(panel.contains("background-color: var(--jc-card-bg)"), panel);
		assertFalse(panel.contains("background: #fff"), panel);

		assertTrue(body.contains(".juneau-view-detail-panel .jc-card"),
			"nested .jc-card inside the detail panel must be pinned");
		var nestedStart = body.indexOf(".juneau-view-detail-panel .jc-card");
		var nestedEnd = body.indexOf("}", nestedStart);
		var nested = body.substring(nestedStart, nestedEnd);
		assertTrue(nested.contains("margin: 0"), nested);
		assertFalse(nested.contains("padding:"),
			"expanded-row cards inherit content-card padding; this rule must not add a fatter inset: " + nested);
	}

	//------------------------------------------------------------------------------------------------------------------
	// q) views composes the console-ui shell script
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * {@code views} takes a compile-scope dependency on {@code console-ui} so that an application
	 * composing only {@link ViewsMixin} can still serve the console shell at the same stable path
	 * {@link org.apache.juneau.console.ConsoleChromeMixin} uses, without separately composing that mixin.
	 */
	@Test void q01_consoleJs_served() throws Exception {
		cWithMixin.get(ViewsMixin.CONSOLE_JS_PATH).run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("text/javascript")
			.assertHeader("Cache-Control").isContains("max-age")
			.assertContent().asString().isContains("window.JuneauConsole");
	}

	@Test void q03_consoleJsPath_singleSourceOfTruth() {
		assertEquals("/juneau-console.js", ViewsMixin.CONSOLE_JS_PATH);
		assertEquals(ViewsMixin.CONSOLE_JS_PATH, ConsoleChromeMixin.CONSOLE_JS_PATH_UNPREFIXED);
	}

	@Test void q02_hostWithoutMixin_consoleJsRouteIs404() throws Exception {
		cNoMixin.get(ViewsMixin.CONSOLE_JS_PATH).run().assertStatus(404);
	}

}
