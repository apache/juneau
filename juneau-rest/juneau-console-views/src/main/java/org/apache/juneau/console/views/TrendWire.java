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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

import org.apache.juneau.console.widgets.*;

/**
 * The wire rules of a KPI trend value model, shared by the quick-stats {@code trend} item and the dashboard
 * {@code stat} card so the two cannot drift.
 *
 * <p>
 * The value model is {@code value}, {@code series}, {@code prior}, {@code polarity}, {@code text}, {@code sparkline}
 * and {@code tone}.  {@link #problem(Map, boolean)} returns the first rule a body breaks, or <jk>null</jk>.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	String <jv>p</jv> = TrendWire.<jsm>problem</jsm>(<jv>item</jv>, <jk>false</jk>);
 * 	<jk>if</jk> (<jv>p</jv> != <jk>null</jk>)
 * 		<jk>throw new</jk> IllegalStateException(<jv>p</jv>);
 * </p>
 */
@SuppressWarnings({
	"java:S1192" // Repeated literals are contract wire keys; named constants would obscure the contract shape.
})
public final class TrendWire {

	private static final Set<String> VALUE_KEYS = Set.of("value", "series", "prior", "polarity", "text", "sparkline", "tone");

	// Keys the owning item or card carries around the value model.
	private static final Set<String> ITEM_KEYS = Set.of("id", "type", "label");
	private static final Set<String> CARD_KEYS = Set.of("id", "type", "title", "src", "template", "visibleWhen", "subscribes", "publishes", "model", "class", "bare", "sanitize");

	private TrendWire() {}

	/**
	 * Checks a trend value model.
	 *
	 * @param m The item or card body.
	 * @param card <jk>true</jk> for a dashboard card body (its data may arrive later through {@code src}, so
	 * 	the value-or-series rule is skipped and the card's own keys are accepted), <jk>false</jk> for a quick-stats item.
	 * @return The first problem, or <jk>null</jk> when the body is well formed.
	 */
	public static String problem(Map<?,?> m, boolean card) {
		var own = card ? CARD_KEYS : ITEM_KEYS;
		for (var k : m.keySet())
			if (! VALUE_KEYS.contains(String.valueOf(k)) && ! own.contains(String.valueOf(k)))
				return "unknown key '" + k + "'.";
		if (! card && ! hasData(m))
			return "a trend needs a value or series.";
		String p = valueProblem(m);
		if (p == null)
			p = seriesProblem(m.get("series"));
		if (p == null)
			p = priorProblem(m);
		if (p == null)
			p = scalarProblem(m);
		return p;
	}

	/**
	 * Tells whether a body carries data of its own.
	 *
	 * @param m The item or card body.
	 * @return <jk>true</jk> if {@code value} is present or {@code series} is a non-empty list.
	 */
	public static boolean hasData(Map<?,?> m) {
		return m.containsKey("value") || (m.get("series") instanceof List<?> l && ! l.isEmpty());
	}

	private static String valueProblem(Map<?,?> m) {
		if (m.containsKey("value") && ! finite(m.get("value")))
			return "value must be a finite number.";
		return null;
	}

	private static String priorProblem(Map<?,?> m) {
		if (m.containsKey("prior") && nn(m.get("prior")) && ! finite(m.get("prior")))
			return "prior must be a finite number or null.";
		return null;
	}

	private static String scalarProblem(Map<?,?> m) {
		var pol = m.get("polarity");
		if (nn(pol) && ! (pol instanceof String s && List.of("higher", "lower", "neutral").contains(s)))
			return "polarity '" + pol + "' is not one of higher, lower, neutral.";
		if (m.containsKey("text") && ! (m.get("text") instanceof String))
			return "text must be a string.";
		if (m.containsKey("sparkline") && ! (m.get("sparkline") instanceof Boolean))
			return "sparkline must be a boolean.";
		var tone = m.get("tone");
		if (nn(tone) && ! (tone instanceof String t && StatusTone.WIRE_TOKENS.contains(t)))
			return "tone '" + tone + "' is not one of neutral, info, success, warning, error.";
		return null;
	}

	@SuppressWarnings({
		"java:S3776" // One pass over the series applies every element rule; splitting it would only scatter them.
	})
	private static String seriesProblem(Object series) {
		if (series == null)
			return null;
		if (! (series instanceof List<?> list))
			return "series must be an array.";
		if (list.size() > QuickStat.MAX_SERIES_POINTS)
			return "series has more than " + QuickStat.MAX_SERIES_POINTS + " points.";
		var plain = false;
		var timed = false;
		for (var e : list) {
			if (e == null)
				continue;
			if (e instanceof Map<?,?> pt) {
				if (! timedPoint(pt))
					return "a series point object needs a finite 't' and a finite or null 'v'.";
				timed = true;
			} else if (finite(e)) {
				plain = true;
			} else {
				return "a series element must be a finite number, null or a {t,v} object.";
			}
		}
		return plain && timed ? "series must not mix numbers and {t,v} points." : null;
	}

	private static boolean timedPoint(Map<?,?> pt) {
		for (var k : pt.keySet())
			if (! (eq(k, "t") || eq(k, "v")))
				return false;
		return finite(pt.get("t")) && (pt.get("v") == null || finite(pt.get("v")));
	}

	private static boolean finite(Object o) {
		return o instanceof Number n && Double.isFinite(n.doubleValue());
	}
}
