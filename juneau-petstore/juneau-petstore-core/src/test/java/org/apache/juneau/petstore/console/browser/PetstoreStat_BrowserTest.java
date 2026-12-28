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
package org.apache.juneau.petstore.console.browser;

import static org.apache.juneau.petstore.console.browser.PetstoreBrowser.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Store page's trend showcase in the real browser: the revenue stat card paints a delta against the prior week
 * with a sparkline, the quick-stat strip ends with a trend tile that carries its own sparkline and delta, and the
 * Revenue data view's trend column paints one sparkline per row.
 */
@Covers(value="charts", pages="/console/store")
@HookCovers("trend")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreStat_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String TILE = "[data-juneau-stat=\"created-trend\"]";
	private static final String PROBE = "(() => { const tile = document.querySelector('" + TILE + "');"
		+ " const stat = [...document.querySelectorAll('.jc-stat')].filter(e => e.textContent.includes('Revenue, last 7 days'));"
		+ " return { tile: !!tile, tileSpark: !!(tile && tile.querySelector('.jc-stat-spark svg')), tileDelta: !!(tile && tile.querySelector('.jc-stat-delta')),"
		+ " tileLabel: tile ? tile.getAttribute('aria-label') : null, stat: stat.length, statDelta: stat.some(e => !!e.querySelector('.jc-stat-delta')),"
		+ " statSpark: stat.some(e => !!e.querySelector('.jc-stat-spark svg')),"
		+ " cellSparks: document.querySelectorAll('td svg, [role=gridcell] svg').length }; })()";

	private static Map<String,Object> state;

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var report = run("stat", base, List.of(Map.of("name", "store", "waitUntil", "networkidle", "path", "/console/store",
			"actions", List.of(
				Map.of("waitFor", "!!document.querySelector('" + TILE + "')"),
				Map.of("waitFor", "!!window.JuneauConsole.cardApi('store-sw')"),
				Map.of("evaluate", select("store-sw", "revenue.data")),
				Map.of("waitFor", "document.querySelectorAll('td svg').length > 0"),
				Map.of("screenshot", "store-trends.png")),
			"queries", Map.of("state", PROBE))));
		state = castMap(query(assertClean(report, "store"), "state"));
	}

	@SuppressWarnings({
		"unchecked" // state is a JSON object.
	})
	private static Map<String,Object> castMap(Object o) {
		return (Map<String,Object>) o;
	}

	@Test void a01_createdTrendTilePaintsValueSparklineAndDelta() {
		assertEquals(Boolean.TRUE, state.get("tile"));
		assertEquals(Boolean.TRUE, state.get("tileSpark"));
		assertEquals(Boolean.TRUE, state.get("tileDelta"));
	}

	@Test void a02_tileAnnouncesItsTrendInWords() {
		assertTrue(String.valueOf(state.get("tileLabel")).contains("Created"), () -> "label: " + state.get("tileLabel"));
	}

	@Test void a03_revenueStatCardPaintsDeltaAndSparkline() {
		assertEquals(Boolean.TRUE, state.get("statDelta"));
		assertEquals(Boolean.TRUE, state.get("statSpark"));
	}

	@Test void a04_revenueTableDrawsSparkCells() {
		assertTrue(((Number) state.get("cellSparks")).intValue() > 0, () -> "no spark cells: " + state);
	}
}
