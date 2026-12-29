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

import static java.util.Map.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.logging.*;
import java.util.regex.*;

import org.apache.juneau.console.*;
import org.apache.juneau.marshall.cp.*;

/**
 * Builds the {@code strings} delta of a page contract: the client strings whose value for the page locale differs from
 * the bundled English text, limited to the ids the page's loaded packs (plus any adopter-declared prefixes) can ask for.
 */
public final class ConsoleStringCatalog {

	private static final Logger LOG = Logger.getLogger(ConsoleStringCatalog.class.getName());

	private static final Pattern MISSING = Pattern.compile("^\\{![^}]*\\}$");
	private static final int MAX_ID = 80;

	/** Pack name to the catalog id prefixes it owns.  Keep in sync with {@link ToolkitPackRegistry}. */
	static final Map<String,List<String>> PACK_PREFIXES = Map.ofEntries(
		entry("svg", List.of("juneau.svg.")),
		entry("views", List.of("juneau.views.", "juneau.config.", "juneau.ribbon.", "juneau.search.", "juneau.helpers.",
			"juneau.regions.", "juneau.renders.", "juneau.bus.", "juneau.model.", "juneau.icons.", "juneau.urlstate.",
			"juneau.pagestate.", "juneau.terminalView.", "juneau.palette.")),
		entry("data", List.of("juneau.data.")),
		entry("calendar", List.of("juneau.calendar.")),
		entry("datatables-glue", List.of("juneau.datatables.")),
		entry("terminal", List.of("juneau.terminal.")),
		entry("charts", List.of("juneau.charts.")),
		entry("joblog", List.of("juneau.joblog.")),
		entry("dashboard", List.of("juneau.dashboard.")),
		entry("dashboard-layout", List.of("juneau.dashboard.layout.")),
		entry("connection", List.of("juneau.connection.")),
		entry("switcher", List.of("juneau.switcher.")),
		entry("stat", List.of("juneau.stat."))
	);

	/** Packs that carry no console text of their own: vendor libraries, and the row cache, whose chip labels live under the views prefix. */
	static final Set<String> NO_STRINGS = Set.of("jquery", "datatables", "datatables-buttons", "xterm", "echarts", "echarts-gl", "rowcache");

	static final List<String> SHELL_PREFIXES = List.of("juneau.console.");
	static final String BADGES_PREFIX = "juneau.badges.";

	private static final Set<String> WARNED = Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

	private ConsoleStringCatalog() {}

	/**
	 * Validates an adopter string prefix.
	 *
	 * @param prefix The prefix, e.g. {@code petstore.}.
	 * @return The prefix.
	 * @throws IllegalArgumentException If it is malformed or in the reserved {@code juneau.} namespace.
	 */
	static String checkPrefix(String prefix) {
		if (prefix == null || ! prefix.endsWith(".") || ! isDottedLowerCamel(prefix.substring(0, prefix.length() - 1), 1))
			throw iaex("stringPrefixes: '%s' must be dot-separated lower-camel segments ending in '.', e.g. 'acme.'.", prefix);
		if (prefix.startsWith("juneau."))
			throw iaex("stringPrefixes: '%s' is in the reserved 'juneau.' namespace.", prefix);
		return prefix;
	}

	/**
	 * Builds the delta using the bundled console strings.
	 *
	 * @param tag The resolved page locale tag.
	 * @param packs The expanded toolkit pack names the page loads.
	 * @param badges Whether the page writes the badge script.
	 * @param adopterPrefixes Adopter prefixes declared on the page.
	 * @param adopter The adopter's message bundle, or <jk>null</jk>.
	 * @return The delta, sorted by id; empty when nothing differs from English.
	 */
	public static SortedMap<String,String> delta(String tag, Collection<String> packs, boolean badges, Collection<String> adopterPrefixes, Messages adopter) {
		return delta(ConsoleMessages.BUNDLE, tag, packs, badges, adopterPrefixes, adopter);
	}

	@SuppressWarnings({
		"java:S3776" // One pass that merges the root, localized and adopter bundles; splitting it would scatter the precedence rule.
	})
	static SortedMap<String,String> delta(String baseName, String tag, Collection<String> packs, boolean badges, Collection<String> adopterPrefixes, Messages adopter) {
		var out = new TreeMap<String,String>();
		var prefixes = new ArrayList<>(SHELL_PREFIXES);
		for (var p : packs)
			prefixes.addAll(PACK_PREFIXES.getOrDefault(p, List.of()));
		if (badges)
			prefixes.add(BADGES_PREFIX);
		prefixes.addAll(adopterPrefixes);

		var root = ConsoleMessages.load(baseName, Locale.ROOT);
		var loc = ConsoleLocale.bundleLocale(tag);
		var localized = eq(Locale.ROOT, loc) ? root : ConsoleMessages.load(baseName, loc);
		var adopterLoc = adopter == null ? null : adopter.forLocale(loc);

		var keys = new TreeSet<String>(root.keySet());
		keys.addAll(localized.keySet());
		if (adopterLoc != null)
			keys.addAll(adopterLoc.keySet());

		for (var key : keys) {
			if (prefixes.stream().noneMatch(key::startsWith) || ! isCatalogId(key))
				continue;
			String winner = null;
			if (adopterLoc != null && adopterLoc.containsKey(key)) {
				var v = adopterLoc.getString(key);
				if (! MISSING.matcher(v).matches())
					winner = v;
			}
			if (winner == null && localized.containsKey(key))
				winner = localized.getString(key);
			var base = root.containsKey(key) ? root.getString(key) : null;
			if (winner != null && neq(winner, base))
				out.put(key, winner);
		}
		return out;
	}

	private static boolean isCatalogId(String key) {
		if (key.length() <= MAX_ID && isDottedLowerCamel(key, 2))
			return true;
		if (WARNED.add(key))
			LOG.warning(() -> "Client string id '" + key + "' is not a valid catalog id (lower-camel dotted, at most " + MAX_ID + " characters); it is not sent to the page.");
		return false;
	}

	/** Returns whether the text is at least {@code minSegments} dot-separated segments, each a lower-case letter then ASCII letters and digits. */
	private static boolean isDottedLowerCamel(String text, int minSegments) {
		var segs = text.split("\\.", -1);
		if (segs.length < minSegments)
			return false;
		for (var seg : segs) {
			if (seg.isEmpty() || seg.charAt(0) < 'a' || seg.charAt(0) > 'z')
				return false;
			for (var i = 1; i < seg.length(); i++) {
				var c = seg.charAt(i);
				if (! (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'))
					return false;
			}
		}
		return true;
	}
}
