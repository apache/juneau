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

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.StringLiteralScanner.*;
import org.junit.jupiter.api.*;

/**
 * The ratcheting guard that proves client strings are catalogued: for every shipped {@code juneau-*.js} file, the
 * number of English-looking literals per {@link Group} may neither grow (a new un-catalogued literal) nor stay above
 * its allowance once literals have been migrated (the test names the exact number to lower it to).  Also pins that
 * every file with catalog call sites carries the canonical shim byte-for-byte and that no other file does.
 *
 * <p>
 * Maintainer modes: {@code -Djuneau.stringScan.print=true} prints the current counts as allowlist lines instead of
 * failing; {@code -Djuneau.stringScan.tsv=<path>} writes every counted literal as
 * {@code group<TAB>file<TAB>line<TAB>literal}.
 */
class ShippedJs_StringLiteral_Test extends TestBase {

	/** An allowance for one file and group. */
	record Allow(int count, String reason) {}

	private static final String DEV = "developer diagnostics stay English";

	/** Current allowances, keyed by file name then group.  Only ever lowered. */
	private static final Map<String,Map<Group,Allow>> ALLOWED = new TreeMap<>();

	private static void allow(String file, Group group, int count, String reason) {
		ALLOWED.computeIfAbsent(file, k -> new EnumMap<>(Group.class)).put(group, new Allow(count, reason));
	}

	static {
		// <generated>
		allow("juneau-config.js", Group.SINK, 7, "developer diagnostics: typed persistence-error messages and saved-view blob validation reasons carried on thrown errors, plus the \"search\" facet key");
		allow("juneau-config.js", Group.DEVELOPER, 24, DEV);
		allow("juneau-icons.js", Group.DEVELOPER, 4, DEV);
		allow("juneau-icons.js", Group.PROSE, 4, "developer warning text and SVG markup fragments, not user-facing");
		allow("juneau-svg.js", Group.SINK, 6, "event names and a typeof token, not user-facing");
		allow("juneau-svg.js", Group.DEVELOPER, 5, DEV);
		allow("juneau-svg.js", Group.PROSE, 1, "Object.prototype.toString type token");
		allow("juneau-data.js", Group.SINK, 13, "developer diagnostics: the MSG table of data-source error messages and the internal chunk label \"all\", surfaced only through console diagnostics");
		allow("juneau-data.js", Group.DEVELOPER, 68, DEV);
		allow("juneau-data.js", Group.PROSE, 25, "developer diagnostics: registration and contract-violation reasons thrown to the page author, and IndexedDB failure reasons");
		allow("juneau-views.js", Group.SINK, 101, "protocol and data tokens (board view element names, CSS classes and count keys, typeof results, outcome and state names, sort direction, attribute and header names, CSS class and id prefixes, icon names, query-language example filters), plus the shell-contract diagnostics reported to the developer log");
		allow("juneau-views.js", Group.DEVELOPER, 152, DEV);
		allow("juneau-views.js", Group.PROSE, 89, "developer diagnostics: sidecar, contract-version, set-filter, registration, url-state and navigate-refusal messages sent to the developer log, plus CSS selectors, DataTables event names and HTML attribute markup fragments");
		allow("juneau-renders.js", Group.PROSE, 1, "HTML markup fragment around the spark last-value label, not user-facing text");
		allow("juneau-stat.js", Group.DEVELOPER, 1, DEV);
		allow("juneau-stat.js", Group.PROSE, 5, "developer diagnostics: stat-card contract violations and missing-pack messages stay English");
		allow("juneau-ribbon.js", Group.SINK, 1, "typeof token");
		allow("juneau-ribbon.js", Group.DEVELOPER, 15, DEV);
		allow("juneau-helpers.js", Group.DEVELOPER, 29, DEV);
		allow("juneau-regions.js", Group.SINK, 14, "developer diagnostics: contract-version mismatch and mount() argument errors name populators, slot ids and the reserved default, and stay English");
		allow("juneau-regions.js", Group.DEVELOPER, 72, DEV);
		allow("juneau-regions.js", Group.PROSE, 8, "developer diagnostics: ctx.write refusals name the ctx API and the write rules, and stay English");
		allow("juneau-terminal-view.js", Group.SINK, 4, "step state tokens, the details element name and a CSS class, not user-facing text");
		allow("juneau-terminal-view.js", Group.DEVELOPER, 41, DEV);
		allow("juneau-terminal-view.js", Group.PROSE, 27, "developer diagnostics: event-contract violations, E-RV messages and rel attribute tokens stay English");
		allow("juneau-calendar.js", Group.SINK, 4, "view and week-start attribute tokens (month, monday, sunday), not user-read text");
		allow("juneau-calendar.js", Group.DEVELOPER, 9, DEV);
		allow("juneau-calendar.js", Group.PROSE, 5, "malformed-event reasons, logged as developer diagnostics only");
		allow("juneau-console.js", Group.SINK, 14, "element tag names, CSS class names and typeof/data-key tokens; no user-read text");
		allow("juneau-console.js", Group.DEVELOPER, 103, DEV);
		allow("juneau-console.js", Group.PROSE, 9, "console.warn and thrown-error diagnostics, and the context labels passed to link() for developer error messages");
		allow("juneau-charts.js", Group.SINK, 42, "ECharts option tokens, CSS custom-property names, data keys and typeof tags; no user-read text");
		allow("juneau-charts.js", Group.DEVELOPER, 68, DEV);
		allow("juneau-charts.js", Group.PROSE, 9, "registration and tooltip-mode diagnostics routed to the developer log, and the [object Date] type tag");
		allow("juneau-joblog.js", Group.SINK, 5, "job phase and refusal state tokens, not user-facing");
		allow("juneau-joblog.js", Group.DEVELOPER, 21, DEV);
		allow("juneau-switcher.js", Group.DEVELOPER, 6, DEV);
		allow("juneau-strings.js", Group.DEVELOPER, 1, DEV);
		allow("juneau-badges.js", Group.DEVELOPER, 15, DEV);
		allow("juneau-dashboard.js", Group.SINK, 4, "protocol token (element tag, preset key, typeof check)");
		allow("juneau-dashboard.js", Group.DEVELOPER, 23, DEV);
		allow("juneau-dashboard.js", Group.PROSE, 14, "developer warnings: share-link rejection reasons and registry diagnostics stay English");
		allow("juneau-connection.js", Group.SINK, 1, "connection state token, not user-facing");
		allow("juneau-bus.js", Group.SINK, 57, "developer diagnostics: coded E-JS validation errors, bridge transport status details and protocol tokens stay English");
		allow("juneau-bus.js", Group.DEVELOPER, 41, DEV);
		allow("juneau-bus.js", Group.PROSE, 65, "developer diagnostics: topic, bridge and frame validation messages stay English");
		allow("juneau-model.js", Group.SINK, 20, "developer diagnostics: JSON-schema validation findings returned to the page author, plus ribbon and click action id tokens");
		allow("juneau-model.js", Group.DEVELOPER, 31, DEV);
		allow("juneau-model.js", Group.PROSE, 60, "developer diagnostics: model-builder and page-contract validation errors thrown to the page author stay English");
		allow("juneau-search.js", Group.DEVELOPER, 50, DEV);
		allow("juneau-search.js", Group.PROSE, 2, "Object.prototype.toString type token, and a hint appended to code-tagged parse errors that mirror the server resolver");
		allow("juneau-rowcache.js", Group.SINK, 2, "chip state token and a typeof token, not user-facing");
		allow("juneau-rowcache.js", Group.DEVELOPER, 7, DEV);
		allow("juneau-rowcache.js", Group.PROSE, 5, "developer diagnostics: persistence and cache-limit warnings sent to the developer log");
		allow("juneau-urlstate.js", Group.DEVELOPER, 7, DEV);
		allow("juneau-terminal.js", Group.SINK, 1, "typeof token");
		allow("juneau-terminal.js", Group.DEVELOPER, 12, DEV);
		// </generated>
	}

	/** The canonical shim every migrated file declares once. */
	static final String SHIM = String.join("\n",
		"	const t = (id, fb, p) => { const S = (typeof window !== \"undefined\" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };",
		"	const tn = (id, n, fb, p) => { const S = (typeof window !== \"undefined\" ? window : globalThis).JuneauStrings; if (S) { return S.tn(id, n, fb, p); } let s = fb; if (Object(fb) === fb) { s = n === 1 ? fb.one : fb.other; } return subst(s, { count: n, ...p }); };",
		"	const subst = (s, p) => s.replace(/\\{\\{|\\}\\}|\\{([A-Za-z][A-Za-z0-9]*)\\}/g, (m, k) => { if (m === \"{{\") { return \"{\"; } if (m === \"}}\") { return \"}\"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === \"number\" ? p[k].toLocaleString(\"en-US\") : String(p[k]); });",
		"");

	/** The canonical shim for a file that never calls {@code tn()}: the plural helper is omitted rather than declared unused. */
	static final String SHIM_NO_TN = String.join("\n",
		"	const t = (id, fb, p) => { const S = (typeof window !== \"undefined\" ? window : globalThis).JuneauStrings; return S ? S.t(id, fb, p) : subst(fb, p); };",
		"	const subst = (s, p) => s.replace(/\\{\\{|\\}\\}|\\{([A-Za-z][A-Za-z0-9]*)\\}/g, (m, k) => { if (m === \"{{\") { return \"{\"; } if (m === \"}}\") { return \"}\"; } if (!(p && Object.hasOwn(p, k))) { return m; } return typeof p[k] === \"number\" ? p[k].toLocaleString(\"en-US\") : String(p[k]); });",
		"");

	/** The canonical page-locale accessor, declared once by every file that formats with {@code Intl} (right after the shim). */
	static final String PAGE_LOCALE = "\tconst pageLocale = () => { const S = (typeof window !== \"undefined\" ? window : globalThis).JuneauStrings; return S && !S.isDefaultLocale() ? S.locale() : undefined; };\n";

	/** The canonical fixed-fallback formatting locale: the page locale, else {@code en-US}. */
	static final String FMT_LOCALE = "\tconst fmtLocale = () => pageLocale() || \"en-US\";\n";

	private static Path root() {
		var root = RawContentSinkScanner.locateModuleRoot();
		assertNotNull(root, "could not locate the juneau-console-views module root");
		return root;
	}

	private static String name(String rel) {
		return rel.substring(rel.lastIndexOf('/') + 1);
	}

	private static boolean hasCatalogCalls(String source) {
		return java.util.regex.Pattern.compile("(?<![\\w.$])tn?\\(\\s*\"juneau\\.").matcher(source).find();
	}

	@Test void a01_literalCounts_neverGrow_andNeverStayAboveTheirAllowance() throws Exception {
		var root = root();
		var print = Boolean.getBoolean("juneau.stringScan.print");
		var tsvPath = System.getProperty("juneau.stringScan.tsv");
		var tsv = new StringBuilder();
		var printed = new StringBuilder();
		var failures = new ArrayList<String>();
		for (var rel : RawContentSinkScanner.shippedJsFiles()) {
			var hits = StringLiteralScanner.scan(Files.readString(root.resolve(rel)));
			var file = name(rel);
			for (var h : hits)
				tsv.append(h.group().name().toLowerCase()).append('\t').append(file).append('\t').append(h.line()).append('\t').append(h.literal().replace('\t', ' ').replace('\n', ' ')).append('\n');
			for (var g : Group.values()) {
				var actual = hits.stream().filter(h -> h.group() == g).toList();
				var allow = ALLOWED.getOrDefault(file, Map.of()).get(g);
				var allowed = allow == null ? 0 : allow.count();
				if (print) {
					if (! actual.isEmpty())
						printed.append("\t\tallow(\"").append(file).append("\", Group.").append(g.name()).append(", ").append(actual.size()).append(", ").append(g == Group.DEVELOPER ? "DEV" : "\"not yet migrated\"").append(");\n");
					continue;
				}
				if (actual.size() > allowed) {
					var first = actual.stream().limit(10).map(h -> "    " + file + ":" + h.line() + " " + g + " \"" + h.literal() + "\"").toList();
					failures.add(file + " " + g + ": " + actual.size() + " literals, allowed " + allowed + " (catalog the new literal with t()/tn(), do not raise the allowance). First offenders:\n" + String.join("\n", first));
				} else if (actual.size() < allowed) {
					failures.add(file + " " + g + ": " + actual.size() + " literals, allowed " + allowed + ": lower the ratchet to " + actual.size());
				}
			}
		}
		if (tsvPath != null)
			Files.writeString(Path.of(tsvPath), tsv.toString());
		if (print) {
			System.out.println("STRING-SCAN-ALLOWLIST-BEGIN\n" + printed + "STRING-SCAN-ALLOWLIST-END");
			return;
		}
		assertEquals(List.of(), failures, () -> String.join("\n", failures));
	}

	@Test void a02_allowanceEntries_pointAtScannedFiles_andCarryReasons() {
		var scanned = new HashSet<String>();
		for (var rel : RawContentSinkScanner.shippedJsFiles())
			scanned.add(name(rel));
		for (var e : ALLOWED.entrySet()) {
			assertTrue(scanned.contains(e.getKey()), () -> "allowance for a file that is not scanned: " + e.getKey());
			for (var a : e.getValue().values()) {
				assertTrue(a.count() > 0, () -> "zero allowance must be removed: " + e.getKey());
				assertFalse(a.reason().isBlank(), () -> "allowance needs a reason: " + e.getKey());
			}
		}
	}

	@Test void a04_allowanceReasons_areNeverPlaceholders() {
		var placeholders = List.of("not yet migrated", "batches in progress", "replaced by Intl in the formatting task");
		var problems = new ArrayList<String>();
		for (var e : ALLOWED.entrySet())
			for (var a : e.getValue().entrySet()) {
				var key = e.getKey() + ":" + a.getKey();
				if (placeholders.stream().anyMatch(a.getValue().reason()::contains))
					problems.add(key + " has a placeholder reason: " + a.getValue().reason());
			}
		assertEquals(List.of(), problems, () -> String.join("\n", problems));
	}

	@Test void a03_shim_isByteIdenticalWhereCatalogCallsExist_andAbsentElsewhere() throws Exception {
		var root = root();
		var problems = new ArrayList<String>();
		for (var rel : RawContentSinkScanner.shippedJsFiles()) {
			var file = name(rel);
			if (file.equals("juneau-strings.js"))
				continue;
			var src = Files.readString(root.resolve(rel));
			var calls = hasCatalogCalls(src);
			var full = src.contains(SHIM);
			var lean = src.contains(SHIM_NO_TN);
			var shim = full || lean;
			var usesTn = java.util.regex.Pattern.compile("(?<![\\w.$])tn\\(").matcher(src.replace(SHIM, "")).find();
			if (calls && ! shim)
				problems.add(file + " calls t()/tn() but does not carry the canonical shim exactly");
			if (! calls && shim)
				problems.add(file + " carries the shim but has no catalog call sites");
			if (full && ! usesTn)
				problems.add(file + " carries the full shim but never calls tn(); use the shim without tn");
			if (lean && usesTn)
				problems.add(file + " calls tn() but carries the shim without tn");
			if (calls && (src.indexOf(SHIM) != src.lastIndexOf(SHIM) || src.indexOf(SHIM_NO_TN) != src.lastIndexOf(SHIM_NO_TN)))
				problems.add(file + " declares the shim more than once");
			if (src.contains("JuneauStrings.") && ! (file.equals("juneau-renders.js") || shim && src.indexOf("JuneauStrings.") == src.indexOf(").JuneauStrings;") + 3 || false) && src.replace(SHIM, "").replace(SHIM_NO_TN, "").contains("JuneauStrings."))
				problems.add(file + " calls JuneauStrings directly outside the shim");
		}
		assertEquals(List.of(), problems, () -> String.join("\n", problems));
	}

	@Test void a05_localeAccessors_areCanonicalWhereUsed_andAbsentElsewhere() throws Exception {
		var root = root();
		var problems = new ArrayList<String>();
		for (var rel : RawContentSinkScanner.shippedJsFiles()) {
			var file = name(rel);
			if (file.equals("juneau-strings.js"))
				continue;
			var src = Files.readString(root.resolve(rel));
			var declared = src.replace(PAGE_LOCALE, "").replace(FMT_LOCALE, "");
			for (var acc : List.of("pageLocale", "fmtLocale")) {
				var canonical = acc.equals("pageLocale") ? PAGE_LOCALE : FMT_LOCALE;
				var uses = declared.contains(acc + "()") || acc.equals("pageLocale") && src.contains(FMT_LOCALE);
				var count = src.split(Pattern.quote(canonical), -1).length - 1;
				if (uses && count != 1)
					problems.add(file + " uses " + acc + "() but does not declare the canonical " + acc + " exactly once");
				if (! uses && count != 0)
					problems.add(file + " declares " + acc + " but never uses it");
				if (declared.contains("const " + acc + " "))
					problems.add(file + " declares a non-canonical " + acc);
			}
			if (src.contains("fmtLocale()") && ! src.contains(PAGE_LOCALE))
				problems.add(file + " uses fmtLocale() without the canonical pageLocale");
		}
		assertEquals(List.of(), problems, () -> String.join("\n", problems));
	}
}
