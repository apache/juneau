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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.views.*;
import org.junit.jupiter.api.*;

class StatDef_Test extends TestBase {

	private static String msg(Runnable r) {
		return assertThrows(IllegalStateException.class, r::run).getMessage();
	}

	@Test void a01_seriesCard() {
		var m = StatDef.create("orders").title("Orders").series(10, 12, 15, 18)
			.polarity(QuickStat.Polarity.HIGHER_IS_BETTER).text("per day").toCardSpec().toMap();
		assertEquals("stat", m.get("type"));
		assertEquals("orders", m.get("id"));
		assertEquals("Orders", m.get("title"));
		assertEquals("per day", m.get("text"));
		assertEquals(4, ((List<?>)m.get("series")).size());
	}

	@Test void a02_bodyMatchesQuickStatTrendKeyForKey() {
		var q = QuickStat.trend("orders", "orders").series(1, 2, 3).prior(2).polarity(QuickStat.Polarity.LOWER_IS_BETTER).toTrendBody();
		var m = StatDef.create("orders").series(1, 2, 3).prior(2).polarity(QuickStat.Polarity.LOWER_IS_BETTER).toCardSpec().toMap();
		for (var e : q.entrySet())
			assertEquals(e.getValue(), m.get(e.getKey()), e.getKey());
	}

	@Test void a03_srcOnly() {
		var m = StatDef.create("load").src("/x/load").toCardSpec().toMap();
		assertEquals("/x/load", m.get("src"));
	}

	@Test void a04_noDataNoSrc() {
		assertEquals("StatDef 'x': needs a value, a series or a src.", msg(() -> StatDef.create("x").toCardSpec()));
	}

	@Test void a05_invalidSeriesRefused() {
		var d = StatDef.create("x").value(1).polarity(QuickStat.Polarity.HIGHER_IS_BETTER);
		assertEquals("x", d.toCardSpec().toMap().get("id"));
		var bare = StatDef.create("x");
		assertThrows(IllegalArgumentException.class, () -> bare.series(1, Double.NaN));
	}

	@Test void a06_blankId() {
		assertThrows(IllegalArgumentException.class, () -> StatDef.create(" "));
	}

	@Test void a07_compilesInDashboard() {
		var spec = StatDef.create("orders").series(1, 2, 3).toCardSpec();
		assertEquals("stat", spec.toMap().get("type"));
	}
}
