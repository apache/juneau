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

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Node behavioral checks for the footer totals: the total rules, the display formats, the footer DOM, the server request
 * key and the stale and approximate marks.
 */
class ViewsJs_TableFooter_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("table-footer.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE, ViewsMixin.SEARCH_JS_RESOURCE);
		assumeTrue(r != null, "node (or table-footer.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Map<?,?> map(String key) { return (Map<?,?>)report().get(key); }

	@Test void a01_totalRules() {
		var a = map("a1");
		assertEquals("15|number|0", a.get("sum"));
		assertEquals("6|number|0", a.get("avg"));
		assertEquals("-2|number|0", a.get("minNum"));
		assertEquals("7|number|0", a.get("maxNum"));
		assertEquals("2|number|0", a.get("count"));
		assertEquals("null|number|0", a.get("empty"));
		assertEquals("0|number|0", a.get("emptyCount"));
		assertEquals("3|number|1", a.get("skipped"));
		assertEquals("1.2.0|text|0", a.get("minVersion"));
		assertEquals("1.10.0|text|0", a.get("maxVersion"));
		assertEquals(1796292000000L, ((Number)a.get("maxTime")).longValue());
	}

	@Test void a02_compensatedSum() {
		var r = report();
		assertEquals(1, ((Number)r.get("a1_comp")).intValue());
		assertEquals(1, ((Number)r.get("a1_tenths")).intValue());
	}

	@Test void a03_formats() {
		var a = map("a2");
		assertEquals(true, a.get("nullIsNull"));
		assertEquals(a.get("integerRef"), a.get("integer"));
		assertEquals(a.get("percentRef"), a.get("percent"));
		assertEquals(a.get("currencyRef"), a.get("currency"));
		assertEquals("12", a.get("badCurrency"));
		assertEquals("1.2.0", a.get("text"));
		assertEquals(a.get("timeRef"), a.get("time"));
	}

	@Test void a04_clientFooterDom() {
		var a = map("a3");
		assertEquals(1, ((Number)a.get("rows")).intValue());
		assertEquals("filtered", a.get("scope"));
		assertEquals("Total", a.get("labelText"));
		assertEquals("row", a.get("labelScope"));
		assertEquals(6, ((Number)a.get("cellCount")).intValue());
		assertEquals("12", a.get("sumValue"));
		assertEquals("Total: Qty ", a.get("sumName"));
		assertEquals("2", a.get("noteValue"));
		assertNull(a.get("pendingFlag"));
		assertEquals(12, ((Number)a.get("stored")).intValue());
		// A11y contract: every total cell carries a hidden name, so a screen reader hears which total it is.
		assertEquals(true, a.get("allNamed"));
	}

	@Test void a05_scopeBoth() {
		var a = map("a4");
		assertEquals(2, ((Number)a.get("rows")).intValue());
		assertEquals("page", a.get("first"));
		assertEquals("filtered", a.get("second"));
		assertEquals("Total (this page)", a.get("firstLabel"));
		assertEquals("Total (all matching rows)", a.get("secondLabel"));
		assertEquals("5", a.get("pageSum"));
		assertEquals("12", a.get("allSum"));
	}

	@Test void a06_hiddenColumn() {
		var a = map("a5");
		assertEquals(5, ((Number)a.get("cells")).intValue());
		assertEquals(0, ((Number)a.get("th")).intValue());
		assertEquals(5, ((Number)a.get("aggs")).intValue());
	}

	@Test void a07_serverRequestKey() {
		var a = map("a6");
		assertNotNull(a.get("first"));
		assertNotNull(a.get("again"));
		assertNull(a.get("afterResponse"));
		assertNotNull(a.get("changed"));
		assertEquals(5, ((Number)a.get("forcedLen")).intValue());
		assertEquals(true, a.get("busy"));
		assertNull(report().get("a6_page"));
		assertEquals(Map.of("column", "qty", "fn", "sum"), ((List<?>)a.get("first")).get(0));
	}

	@Test void a08_approxAndStale() {
		var a = map("a7");
		assertEquals("Total: Qty ≈ 12 approximate, the first rows only", a.get("before"));
		assertEquals("juneau-view-foot-cell--approx juneau-view-foot-cell--stale", a.get("cls"));
		assertEquals("Total: Qty ≈ 12 approximate, the first rows only, may be out of date", a.get("after"));
	}

	@Test void a09_overlappingRequestsPaintOnlyTheLatestDraw() {
		var a = map("a8");
		assertTrue(String.valueOf(a.get("qty")).contains("2"), String.valueOf(a.get("qty")));
		assertFalse(String.valueOf(a.get("qty")).contains("99"), String.valueOf(a.get("qty")));
		assertEquals(true, a.get("have"));
		var early = map("a8_early");
		assertEquals(false, early.get("have"));
		assertEquals(true, early.get("pending"));
	}

	@Test void a10_aColumnWithSeveralFunctionsReadsItsOwnTotal() {
		var a = map("a9");
		assertTrue(String.valueOf(a.get("withFns")).contains("4242"), String.valueOf(a.get("withFns")));
		assertFalse(String.valueOf(a.get("plain")).contains("4242"), String.valueOf(a.get("plain")));
		assertTrue(String.valueOf(a.get("plain")).contains("1"), String.valueOf(a.get("plain")));
	}
}
