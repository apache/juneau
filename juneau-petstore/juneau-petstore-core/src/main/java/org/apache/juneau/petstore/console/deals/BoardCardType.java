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
package org.apache.juneau.petstore.console.deals;

import java.util.*;

import org.apache.juneau.console.*;
import org.apache.juneau.marshall.collections.*;

/**
 * The server half of the {@code board} card: a grid of cards in columns (lanes) and rows (swimlanes), moved by drag
 * or by a menu.
 *
 * <p>
 * The JSON5 body names the field that places a card in a column ({@code lane}) and the columns in order
 * ({@code lanes}); the endpoint that answers the grid ({@code dataUrl}); the call that moves a card to another column
 * ({@code move}, whose body must carry the {@code {lane}} token) and, optionally, to another row
 * ({@code swimlaneMove}, whose body must carry {@code {swimlane}}).  A bad body fails the page at render time, so the
 * page fails loudly instead of drawing a broken board.  A good one is returned as {@code {board:{...}}} with the defaults
 * filled in, which the {@code board} handler in {@code petstore-board.js} draws.
 *
 * <p>
 * Nothing here knows what a deal is: the body is a flat JSON rendering of a board definition, and the endpoint, the
 * field names and the labels all come from it.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bftl'>
 * 	&lt;@card id="board" type="board" title="Board"&gt;{lane:'stage', lanes:['LEAD','WON'], dataUrl:'/data', move:{endpoint:'/{id}/stage', body:{stage:'{lane}'}}, card:{title:'name'}}&lt;/@card&gt;
 * </p>
 * <p class='bjava'>
 * 	<jc>// Registered once, on the console's FreeMarker mixin.</jc>
 * 	ConsoleFreemarkerMixin.<jsm>create</jsm>().cardType(<jk>new</jk> BoardCardType()).build();
 * </p>
 */
@SuppressWarnings({
	"java:S1845" // type() returns the public TYPE constant; the shared name is intentional
})
public class BoardCardType implements CardTypeHandler {

	/** The card type name. */
	public static final String TYPE = "board";

	/** The most cards one cell asks for, when the body names no limit. */
	public static final int DEFAULT_LANE_LIMIT = 50;

	/** The most swimlanes drawn before the rest fold into one, when the body names no limit. */
	public static final int DEFAULT_SWIMLANE_LIMIT = 12;

	private static final String LANE_TOKEN = "{lane}";
	private static final String SWIMLANE_TOKEN = "{swimlane}";
	private static final Set<String> AGGREGATES = Set.of("SUM", "COUNT");

	@Override /* CardTypeHandler */
	public String type() {
		return TYPE;
	}

	@Override /* CardTypeHandler */
	public Set<String> acceptedOps() {
		return Set.of("refresh", "set-swimlane");
	}

	@Override /* CardTypeHandler */
	public Set<String> acceptedRoles() {
		return Set.of("refresh");
	}

	@Override /* CardTypeHandler */
	public JsonMap toFragment(CardSource source) {
		var body = source.json();
		var lane = text(source, body, "lane");
		var lanes = lanes(source, body);
		var dataUrl = text(source, body, "dataUrl");
		var board = new JsonMap().append("lane", lane).append("lanes", lanes);
		var aggregate = aggregate(source, body);
		if (aggregate != null)
			board.append("laneAggregate", aggregate);
		board.append("laneLimit", limit(source, body, "laneLimit", DEFAULT_LANE_LIMIT));
		var swimlane = body.get("swimlane");
		if (swimlane != null && ! (swimlane instanceof String s && ! s.isBlank()))
			throw source.error("swimlane '%s' must be a field name.", swimlane);
		board.put("swimlane", swimlane);
		board.append("swimlaneLimit", limit(source, body, "swimlaneLimit", DEFAULT_SWIMLANE_LIMIT));
		board.append("swimlaneCollapsed", Boolean.TRUE.equals(body.get("swimlaneCollapsed")));
		board.append("card", cardDef(source, body));
		board.append("dataUrl", dataUrl);
		board.append("move", move(source, body, "move", LANE_TOKEN, true));
		var swimlaneMove = move(source, body, "swimlaneMove", SWIMLANE_TOKEN, false);
		if (swimlaneMove != null)
			board.append("swimlaneMove", swimlaneMove);
		for (var key : new String[] {"bodyWrap", "moreUrl", "presets", "swimlaneOptions", "labels"})
			if (body.get(key) != null)
				board.append(key, body.get(key));
		return new JsonMap().append("board", board);
	}

	private static String text(CardSource source, JsonMap body, String key) {
		var v = body.get(key);
		if (v == null)
			throw source.error("type='%s' requires '%s'.", TYPE, key);
		if (! (v instanceof String s) || s.isBlank())
			throw source.error("%s '%s' must be a non-empty string.", key, v);
		return s;
	}

	private static List<String> lanes(CardSource source, JsonMap body) {
		var v = body.get("lanes");
		if (v == null)
			throw source.error("type='%s' requires 'lanes'.", TYPE);
		if (! (v instanceof List<?> list) || list.isEmpty())
			throw source.error("lanes '%s' must be a non-empty list.", v);
		var seen = new LinkedHashSet<String>();
		for (var o : list) {
			if (! (o instanceof String s) || s.isBlank())
				throw source.error("lanes entry '%s' must be a non-empty string.", o);
			if (! seen.add(s))
				throw source.error("lanes entry '%s' is listed twice.", s);
		}
		return List.copyOf(seen);
	}

	private static Object aggregate(CardSource source, JsonMap body) {
		var v = body.get("laneAggregate");
		if (v == null)
			return null;
		if (! (v instanceof Map<?,?> m))
			throw source.error("laneAggregate '%s' must be an object {fn, field}.", v);
		var fn = String.valueOf(m.get("fn")).toUpperCase(Locale.ROOT);
		if (! AGGREGATES.contains(fn))
			throw source.error("laneAggregate.fn '%s' must be one of: 'COUNT, SUM'.", m.get("fn"));
		var field = m.get("field");
		if (fn.equals("SUM") && ! (field instanceof String s && ! s.isBlank()))
			throw source.error("laneAggregate.fn 'SUM' requires 'field'.");
		var out = new JsonMap().append("fn", fn);
		if (field != null)
			out.append("field", field);
		return out;
	}

	private static int limit(CardSource source, JsonMap body, String key, int def) {
		var v = body.get(key);
		if (v == null)
			return def;
		if (v instanceof Number n) {
			var d = n.doubleValue();
			if (d == Math.rint(d) && d >= 1 && d <= Integer.MAX_VALUE)
				return n.intValue();
		}
		throw source.error("%s '%s' must be a whole number of at least 1.", key, v);
	}

	private static JsonMap cardDef(CardSource source, JsonMap body) {
		var v = body.get("card");
		if (! (v instanceof Map<?,?> m))
			throw source.error("type='%s' requires 'card' (an object with at least 'title').", TYPE);
		if (! (m.get("title") instanceof String t) || t.isBlank())
			throw source.error("card.title '%s' must be a field name.", m.get("title"));
		var out = new JsonMap();
		m.forEach((k, val) -> out.put(String.valueOf(k), val));
		return out;
	}

	/** One move call: {@code endpoint}, an optional {@code method} (default PUT) and a {@code body} that carries the token. */
	private static JsonMap move(CardSource source, JsonMap body, String key, String token, boolean required) {
		var v = body.get(key);
		if (v == null) {
			if (required)
				throw source.error("type='%s' requires '%s'.", TYPE, key);
			return null;
		}
		if (! (v instanceof Map<?,?> m))
			throw source.error("%s '%s' must be an object {endpoint, method, body}.", key, v);
		if (! (m.get("endpoint") instanceof String e) || e.isBlank())
			throw source.error("%s.endpoint '%s' must be a URL.", key, m.get("endpoint"));
		if (! (m.get("body") instanceof Map<?,?> b) || b.values().stream().noneMatch(x -> x instanceof String s && s.contains(token)))
			throw source.error("%s.body must carry the %s token in one of its values.", key, token);
		var out = new JsonMap();
		m.forEach((k, val) -> out.put(String.valueOf(k), val));
		if (out.get("method") == null)
			out.put("method", "PUT");
		return out;
	}
}
