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

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/** {@link QuickStat#trend(String, String)}: the KPI trend item and its wire form. */
class QuickStat_Trend_Test extends TestBase {

	@Test void a01_valueAndSeries_minimalWire() {
		var m = QuickStat.trend("rev", "Revenue").value(1280).series(1100, 1140, 1180, 1250, 1280).toMap();
		var expected = new LinkedHashMap<String,Object>();
		expected.put("id", "rev");
		expected.put("type", "trend");
		expected.put("label", "Revenue");
		expected.put("value", 1280);
		expected.put("series", List.of(1100, 1140, 1180, 1250, 1280));
		assertEquals(expected, new LinkedHashMap<>(m));
	}

	@Test void a02_allOptionsEmitted() {
		var m = QuickStat.trend("err", "Error rate").value(0.8).prior(1.2).polarity(QuickStat.Polarity.LOWER_IS_BETTER)
			.text("0.8%").sparkline(false).tone(QuickStat.Tone.SUCCESS).toMap();
		assertEquals(1.2, m.get("prior"));
		assertEquals("lower", m.get("polarity"));
		assertEquals("0.8%", m.get("text"));
		assertEquals(false, m.get("sparkline"));
		assertEquals("success", m.get("tone"));
	}

	@Test void a03_defaultsOmitted() {
		var m = QuickStat.trend("n", "Nodes").value(12).polarity(QuickStat.Polarity.HIGHER_IS_BETTER).toMap();
		assertFalse(m.containsKey("prior"));
		assertFalse(m.containsKey("polarity"));
		assertFalse(m.containsKey("sparkline"));
		assertFalse(m.containsKey("series"));
	}

	@Test void a04_noPrior_emitsNullKey() {
		var m = QuickStat.trend("n", "Nodes").value(12).series(1, 2).noPrior().toMap();
		assertTrue(m.containsKey("prior"));
		assertNull(m.get("prior"));
	}

	@Test void a05_priorAndNoPrior_lastCallWins() {
		assertEquals(5, QuickStat.trend("n", "N").value(1).noPrior().prior(5).toMap().get("prior"));
		assertNull(QuickStat.trend("n", "N").value(1).prior(5).noPrior().toMap().get("prior"));
	}

	@Test void a06_nullPrior_rejected() {
		var q = QuickStat.trend("n", "N");
		var ex = assertThrows(IllegalArgumentException.class, () -> q.prior(null));
		assertTrue(ex.getMessage().contains("noPrior()"));
	}

	@Test void a07_timedPoints() {
		var t0 = Instant.parse("2026-01-01T00:00:00Z");
		var m = QuickStat.trend("s", "Sessions").point(t0, 5).point(t0.plusSeconds(60), null).toMap();
		var series = (List<?>)m.get("series");
		assertEquals(2, series.size());
		var first = (Map<?,?>)series.get(0);
		assertEquals(t0.toEpochMilli(), first.get("t"));
		assertEquals(5, first.get("v"));
		assertNull(((Map<?,?>)series.get(1)).get("v"));
		assertFalse(m.containsKey("value"));
	}

	@Test void a08_mixingTimedAndPlain_rejected() {
		var q1 = QuickStat.trend("s", "S").series(1, 2);
		assertThrows(IllegalArgumentException.class, () -> q1.point(Instant.EPOCH, 3));
		var q2 = QuickStat.trend("s", "S").point(Instant.EPOCH, 3);
		assertEquals(1, ((List<?>)q2.toMap().get("series")).size());
	}

	@Test void a09_nullElementKept() {
		var m = QuickStat.trend("s", "S").series(Arrays.asList(1, null, 3)).toMap();
		assertEquals(Arrays.asList(1, null, 3), m.get("series"));
	}

	@Test void a10_tooManyPoints_rejected() {
		var big = new ArrayList<Integer>();
		for (var i = 0; i <= QuickStat.MAX_SERIES_POINTS; i++)
			big.add(i);
		var q = QuickStat.trend("s", "S");
		assertThrows(IllegalArgumentException.class, () -> q.series(big));
		var q2 = QuickStat.trend("s", "S");
		for (var i = 0; i < QuickStat.MAX_SERIES_POINTS; i++)
			q2.point(Instant.ofEpochSecond(i), i);
		var overflow = Instant.ofEpochSecond(999);
		assertThrows(IllegalArgumentException.class, () -> q2.point(overflow, 1));
	}

	@Test void a11_noValueNoSeries_rejectedAtBuild() {
		var q = QuickStat.trend("s", "S");
		var ex = assertThrows(IllegalStateException.class, q::toMap);
		assertTrue(ex.getMessage().contains("value or series"));
	}

	@Test void a12_statusTone_accepted() {
		assertEquals("warning", QuickStat.trend("s", "S").value(1).statusTone(StatusTone.WARNING).toMap().get("tone"));
	}

	@Test void a13_blankLabel_rejected() {
		assertThrows(IllegalArgumentException.class, () -> QuickStat.trend("s", ""));
		assertThrows(IllegalArgumentException.class, () -> QuickStat.trend("s", null));
	}

	@Test void a14_nonFiniteValue_rejected() {
		var q = QuickStat.trend("s", "S");
		assertThrows(IllegalArgumentException.class, () -> q.value(Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> q.value(null));
		assertThrows(IllegalArgumentException.class, () -> q.series(1, Double.POSITIVE_INFINITY));
	}

	@Test void a15_wrongKindMethods_rejected() {
		var seg = QuickStat.segmented("s", "S");
		assertThrows(IllegalArgumentException.class, () -> seg.value(1));
		assertThrows(IllegalArgumentException.class, () -> seg.series(1));
		var trend = QuickStat.trend("t", "T");
		assertThrows(IllegalArgumentException.class, () -> trend.segment("a", 1));
		var tile = QuickStat.of("t", "T", 1);
		assertThrows(IllegalArgumentException.class, () -> tile.text("x"));
		assertThrows(IllegalArgumentException.class, tile::toTrendBody);
	}

	@Test void a16_toTrendBody_hasNoItemKeys() {
		var m = QuickStat.trend("s", "S").series(1, 2).toTrendBody();
		assertEquals(Set.of("series"), m.keySet());
	}

	@Test void a17_polarityWireTokens() {
		assertEquals("higher", QuickStat.Polarity.HIGHER_IS_BETTER.wire());
		assertEquals("lower", QuickStat.Polarity.LOWER_IS_BETTER.wire());
		assertEquals("neutral", QuickStat.Polarity.NEUTRAL.wire());
		assertEquals("neutral", QuickStat.trend("s", "S").value(1).polarity(QuickStat.Polarity.NEUTRAL).toMap().get("polarity"));
	}
}
