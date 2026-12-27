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

import static org.apache.juneau.console.views.ConsoleBrowserFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Trend quick-stat tiles painted in a real page: the group role and the full sentence, the glyph, the delta text and
 * tone classes, the sparkline, the success and error colours, and the forced-colors fallback.
 */
@EnabledIfSystemProperty(named=ConsoleBrowserFixture.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class TrendTile_BrowserTest extends TestBase {

	private static final String SVG_CSS = "/views/juneau-svg.css";

	private static final String PAGE = """
		{"contractVersion":"1","title":"Trends","cards":[
		 {"id":"qs","type":"datatables","table":{"rows":[{"id":1}],"columns":[{"key":"id","label":"Id"}],
		  "quickStats":{"id":"s","items":[
		   {"id":"up","type":"trend","label":"Orders","series":[10,12,15,18],"polarity":"higher"},
		   {"id":"bad","type":"trend","label":"Errors","series":[10,12,15,18],"polarity":"lower"},
		   {"id":"nop","type":"trend","label":"Load","value":5,"prior":null},
		   {"id":"zero","type":"trend","label":"Fresh","value":4,"prior":0},
		   {"id":"flat","type":"trend","label":"Steady","series":[5,6,5],"polarity":"higher"}
		  ]}}}]}
		""";

	private static final String PROBE = """
		(function () {
		  const cs = function (el) { return getComputedStyle(el); };
		  const one = function (id) {
		    const t = document.querySelector('[data-juneau-stat="' + id + '"]');
		    const d = t.querySelector('.jc-stat-delta');
		    const g = d ? d.querySelector('svg') : null;
		    return {
		      role: t.getAttribute('role'), label: t.getAttribute('aria-label'),
		      hasDelta: !!d, deltaClass: d ? d.className : '', deltaText: d ? d.querySelector('.jc-stat-delta-text').textContent : '',
		      deltaColor: d ? cs(d).color : '', glyphHidden: g ? g.getAttribute('aria-hidden') : '',
		      spark: !!t.querySelector('.jc-stat-spark svg'), sparkHidden: t.querySelector('.jc-stat-spark') ? t.querySelector('.jc-stat-spark').getAttribute('aria-hidden') : ''
		    };
		  };
		  const canvasText = document.createElement('span');
		  canvasText.style.color = 'CanvasText';
		  document.body.appendChild(canvasText);
		  window.__probe = { up: one('up'), bad: one('bad'), nop: one('nop'), zero: one('zero'), flat: one('flat'), canvasText: cs(canvasText).color };
		})()
		""";

	private static Map<String,Map<String,Object>> report;

	@BeforeAll
	static void run() throws Exception {
		var svg = "<script>\n" + resource(ViewsMixin.SVG_JS_RESOURCE) + "\n</script>\n";
		var page = contractPage(PAGE, "", svg + viewsPack(), "")
			.replace("</head>", "<link rel=\"stylesheet\" href=\"" + SVG_CSS + "\">\n</head>");
		var ready = "[data-juneau-stat=\"flat\"]";
		report = ConsoleBrowserFixture.create("trendtile")
			.asset(SVG_CSS, resource(ViewsMixin.SVG_CSS_RESOURCE), "text/css")
			.page("light", ORIGIN + "/light", page).waitFor(ready).colorScheme("light").eval(PROBE)
			.page("forced", ORIGIN + "/forced", page).waitFor(ready).colorScheme("light").forcedColors("active").eval(PROBE)
			.run();
	}

	@SuppressWarnings({
		"unchecked" // Casts a parsed JSON value to its known Map shape.
	})
	private static Map<String,Object> tile(String page, String id) {
		return (Map<String,Object>)probe(report.get(page)).get(id);
	}

	@Test void a01_seriesUp_higherIsBetter() {
		var t = tile("light", "up");
		assertEquals("group", t.get("role"));
		assertEquals("Orders: 18, up 80.0 percent from 10, better", t.get("label"));
		assertEquals("+80.0%", t.get("deltaText"), t::toString);
		assertTrue(String.valueOf(t.get("deltaClass")).contains("is-success"), t::toString);
		assertEquals("true", t.get("glyphHidden"));
		assertEquals(Boolean.TRUE, t.get("spark"), t::toString);
		assertEquals("true", t.get("sparkHidden"));
	}

	@Test void a02_seriesUp_lowerIsBetter_isError() {
		var t = tile("light", "bad");
		assertTrue(String.valueOf(t.get("deltaClass")).contains("is-error"), t::toString);
		assertTrue(String.valueOf(t.get("label")).endsWith(", worse"), t::toString);
		assertNotEquals(tile("light", "up").get("deltaColor"), t.get("deltaColor"), "success and error must differ");
	}

	@Test void a03_noPrior_hasNoDelta() {
		var t = tile("light", "nop");
		assertEquals(Boolean.FALSE, t.get("hasDelta"), t::toString);
		assertEquals("Load: 5", t.get("label"));
		assertEquals(Boolean.FALSE, t.get("spark"), "no series means no sparkline");
	}

	@Test void a04_priorZero_isAbsoluteOnly() {
		var t = tile("light", "zero");
		assertEquals("+4", t.get("deltaText"), t::toString);
		assertFalse(String.valueOf(t.get("deltaText")).contains("%"));
	}

	@Test void a05_flat() {
		var t = tile("light", "flat");
		assertEquals("0%", t.get("deltaText"), t::toString);
		assertFalse(String.valueOf(t.get("deltaClass")).contains("is-"), t::toString);
	}

	@Test void a06_forcedColors_deltaUsesSystemColour() {
		var up = tile("forced", "up");
		var bad = tile("forced", "bad");
		var p = probe(report.get("forced"));
		assertEquals(p.get("canvasText"), up.get("deltaColor"), up::toString);
		assertEquals(p.get("canvasText"), bad.get("deltaColor"), bad::toString);
	}
}
