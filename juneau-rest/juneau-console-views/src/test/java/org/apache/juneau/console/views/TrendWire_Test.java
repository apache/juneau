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

import java.util.*;

import org.junit.jupiter.api.*;

/** {@link TrendWire}: the shared wire rules of a trend value model. */
class TrendWire_Test {

	private static Map<String,Object> m(Object...kv) {
		var out = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			out.put((String)kv[i], kv[i + 1]);
		return out;
	}

	private static Map<String,Object> pt(Object t, Object v) {
		return m("t", t, "v", v);
	}

	@Test void a01_validBodies() {
		assertNull(TrendWire.problem(m("id", "a", "type", "trend", "label", "L", "value", 1), false));
		assertNull(TrendWire.problem(m("series", List.of(1, 2, 3)), false));
		assertNull(TrendWire.problem(m("series", Arrays.asList(1, null, 3), "prior", 2, "polarity", "lower", "text", "x", "sparkline", true, "tone", "error"), false));
		assertNull(TrendWire.problem(m("series", List.of(pt(1, 2), pt(2, null))), false));
		assertNull(TrendWire.problem(m("value", 1, "prior", null), false));
	}

	@Test void a02_noValueOrSeries() {
		assertTrue(TrendWire.problem(m("id", "a"), false).contains("value or series"));
		assertTrue(TrendWire.problem(m("series", List.of()), false).contains("value or series"));
		assertNull(TrendWire.problem(m("id", "a"), true));
	}

	@Test void a03_value() {
		assertTrue(TrendWire.problem(m("value", Double.NaN), false).contains("value"));
		assertTrue(TrendWire.problem(m("value", "x"), false).contains("value"));
		assertTrue(TrendWire.problem(m("value", null), false).contains("value"));
	}

	@Test void a04_seriesShape() {
		assertTrue(TrendWire.problem(m("value", 1, "series", "x"), false).contains("array"));
		var big = new ArrayList<Integer>();
		for (var i = 0; i <= QuickStat.MAX_SERIES_POINTS; i++)
			big.add(i);
		assertTrue(TrendWire.problem(m("series", big), false).contains("more than"));
		assertTrue(TrendWire.problem(m("series", List.of(1, "x")), false).contains("series element"));
		assertTrue(TrendWire.problem(m("series", List.of(1, Double.POSITIVE_INFINITY)), false).contains("series element"));
		assertTrue(TrendWire.problem(m("series", List.of(pt("x", 1))), false).contains("'t'"));
		assertTrue(TrendWire.problem(m("series", List.of(pt(1, "x"))), false).contains("'v'"));
		assertTrue(TrendWire.problem(m("series", List.of(m("t", 1, "z", 2))), false).contains("'t'"));
	}

	@Test void a05_mixedForms() {
		assertTrue(TrendWire.problem(m("series", List.of(1, pt(1, 2))), false).contains("mix"));
	}

	@Test void a06_prior() {
		assertTrue(TrendWire.problem(m("value", 1, "prior", "x"), false).contains("prior"));
		assertTrue(TrendWire.problem(m("value", 1, "prior", Double.NaN), false).contains("prior"));
	}

	@Test void a07_scalars() {
		assertTrue(TrendWire.problem(m("value", 1, "polarity", "x"), false).contains("polarity"));
		assertTrue(TrendWire.problem(m("value", 1, "text", 5), false).contains("text"));
		assertTrue(TrendWire.problem(m("value", 1, "sparkline", "yes"), false).contains("sparkline"));
		assertTrue(TrendWire.problem(m("value", 1, "tone", "loud"), false).contains("tone"));
	}

	@Test void a08_unknownKeys() {
		assertTrue(TrendWire.problem(m("value", 1, "bogus", 1), false).contains("'bogus'"));
		assertTrue(TrendWire.problem(m("value", 1, "title", "T"), false).contains("'title'"));
		assertNull(TrendWire.problem(m("value", 1, "title", "T", "src", "/x", "visibleWhen", List.of()), true));
		assertTrue(TrendWire.problem(m("value", 1, "label", "L"), true).contains("'label'"));
		assertTrue(TrendWire.problem(m("value", 1, "bogus", 1), true).contains("'bogus'"));
	}

	@Test void a09_hasData() {
		assertTrue(TrendWire.hasData(m("value", 1)));
		assertTrue(TrendWire.hasData(m("series", List.of(1))));
		assertFalse(TrendWire.hasData(m("series", List.of())));
		assertFalse(TrendWire.hasData(m()));
	}
}
