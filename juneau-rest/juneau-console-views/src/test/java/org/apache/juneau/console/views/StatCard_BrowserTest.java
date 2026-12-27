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
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * The {@code stat} card in a real console page: it paints the same tile as the quick-stats strip for the same data,
 * loads a {@code src}, and shows a role=alert message when the source fails.
 */
@EnabledIfSystemProperty(named=ConsoleBrowserFixture.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class StatCard_BrowserTest extends TestBase {

	private static final String SVG_CSS = "/views/juneau-svg.css";
	private static final String OK_SRC = "/data/orders.json";

	private static final String PAGE = """
		{"contractVersion":"1","title":"Stats","cards":[
		 {"id":"orders","type":"stat","title":"Orders","series":[10,12,15,18],"polarity":"higher"},
		 {"id":"loaded","type":"stat","title":"Loaded","src":"/data/orders.json"},
		 {"id":"broken","type":"stat","title":"Broken","src":"/data/missing.json"},
		 {"id":"strip","type":"datatables","table":{"rows":[{"id":1}],"columns":[{"key":"id","label":"Id"}],
		  "quickStats":{"id":"s","items":[
		   {"id":"orders","type":"trend","label":"Orders","series":[10,12,15,18],"polarity":"higher"}
		  ]}}}]}
		""";

	private static final String SCRIPT = """
		<script>
		(function () {
		  document.addEventListener('DOMContentLoaded', async function () {
		    var end = Date.now() + 8000;
		    while (Date.now() < end && !(document.querySelector('#loaded [data-juneau-stat]') && document.querySelector('#broken .jc-card-error')
		      && document.querySelectorAll('[data-juneau-stat="orders"]').length >= 2))
		      await new Promise(function (r) { setTimeout(r, 50); });
		    var one = function (sel) {
		      var el = document.querySelector(sel);
		      return el ? { html: el.outerHTML, label: el.getAttribute('aria-label'), role: el.getAttribute('role') } : null;
		    };
		    var card = document.querySelector('#orders [data-juneau-stat]');
		    		    window.__probe = {
		      card: one('#orders [data-juneau-stat]'), strip: one('.jc-quickstats [data-juneau-stat="orders"]'),
		      loaded: one('#loaded [data-juneau-stat]'), error: one('#broken .jc-card-error'),
		      cardDelta: card ? card.querySelector('.jc-stat-delta-text').textContent : null,
		      cardSpark: !!(card && card.querySelector('.jc-stat-spark svg'))
		    };
		    var done = document.createElement('i'); done.id = 'done'; document.body.appendChild(done);
		  });
		})();
		</script>
		""";

	private static Map<String,Map<String,Object>> report;

	@BeforeAll
	static void run() throws Exception {
		var svg = "<script>\n" + resource(ViewsMixin.SVG_JS_RESOURCE) + "\n</script>\n";
		var stat = "<script>\n" + resource(ConsoleChromeMixin.STAT_JS_RESOURCE) + "\n</script>\n";
		var page = contractPage(PAGE, "", svg + viewsPack() + stat + SCRIPT, "")
			.replace("</head>", "<link rel=\"stylesheet\" href=\"" + SVG_CSS + "\">\n</head>");
		report = ConsoleBrowserFixture.create("statcard")
			.asset(SVG_CSS, resource(ViewsMixin.SVG_CSS_RESOURCE), "text/css")
			.asset(OK_SRC, "{\"value\":42,\"prior\":40,\"polarity\":\"higher\"}", "application/json")
			.page("light", ORIGIN + "/light", page).waitFor("#done").colorScheme("light").eval("0")
			.run();
	}

	@SuppressWarnings({
		"unchecked" // Casts a parsed JSON value to its known Map shape.
	})
	private static Map<String,Object> field(String name) {
		return (Map<String,Object>)probe(report.get("light")).get(name);
	}

	@Test void a01_paintsValueDeltaAndSparkline() {
		var p = probe(report.get("light"));
		var c = field("card");
		assertNotNull(c, p::toString);
		assertEquals("group", c.get("role"));
		assertEquals("Orders: 18, up 80.0 percent from 10, better", c.get("label"));
		assertEquals("+80.0%", p.get("cardDelta"));
		assertEquals(Boolean.TRUE, p.get("cardSpark"));
	}

	@Test void a02_sameTileAsTheStrip() {
		var strip = field("strip");
		assertNotNull(strip, () -> probe(report.get("light")).toString());
		assertEquals(strip.get("html"), field("card").get("html"));
	}

	@Test void a03_srcValueIsShown() {
		var l = field("loaded");
		assertNotNull(l, () -> probe(report.get("light")).toString());
		assertEquals("Loaded: 42, up 5.0 percent from 40, better", l.get("label"));
	}

	@Test void a04_failingSrcShowsAlert() {
		var e = field("error");
		assertNotNull(e, () -> probe(report.get("light")).toString());
		assertEquals("alert", e.get("role"));
	}
}
