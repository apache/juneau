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

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Keeps the inline English at every {@code t(..)}/{@code tn(..)} call site and the bundled
 * {@code Console.properties} in lock-step: every call-site id exists with identical English, no id has two fallbacks,
 * no bundled id is orphaned, ids are well-formed, plural pairs are complete and used only through {@code tn}, and the
 * missing-key pattern of the JavaScript runtime equals the server's.
 */
class ConsoleStringsParity_Test extends TestBase {

	private static final Pattern ID = Pattern.compile("^[a-z][A-Za-z0-9]*(\\.[a-z][A-Za-z0-9]*)+$");

	private static final String BUNDLE = "../juneau-console/src/main/resources/org/apache/juneau/console/Console.properties";

	private static final String CATALOG_JAVA = "../juneau-console-freemarker/src/main/java/org/apache/juneau/console/freemarker/ConsoleStringCatalog.java";

	/**
	 * Ids seeded ahead of their conversion batch because infrastructure tests exercise them; each leaves this set when
	 * its call site is migrated.  Must be empty when the migration is complete.
	 */
	private static final Set<String> PENDING_SEEDS = Set.of();

	/** One call site: {@code english} is a map of suffix ({@code ""} for t, {@code .one}/{@code .other} for tn) to text. */
	private record Site(String file, int line, String id, boolean plural, Map<String,String> english) {}

	private static Path root() {
		var root = RawContentSinkScanner.locateModuleRoot();
		assertNotNull(root, "could not locate the juneau-console-views module root");
		return root;
	}

	private static Properties bundle() throws IOException {
		var p = new Properties();
		try (var r = Files.newBufferedReader(root().resolve(BUNDLE), StandardCharsets.UTF_8)) {
			p.load(r);
		}
		return p;
	}

	/** Splits the arguments of the call whose opening paren is at {@code open}; returns {@code null} when unbalanced. */
	static List<String> args(String s, int open) {
		var out = new ArrayList<String>();
		var depth = 0;
		var start = open + 1;
		for (var i = open; i < s.length(); i++) {
			var c = s.charAt(i);
			if (c == '"' || c == '\'' || c == '`') {
				for (i++; i < s.length() && s.charAt(i) != c; i++)
					if (s.charAt(i) == '\\') i++;
				continue;
			}
			if (c == '(' || c == '[' || c == '{') depth++;
			else if (c == ')' || c == ']' || c == '}') {
				depth--;
				if (depth == 0) { out.add(s.substring(start, i).trim()); return out; }
			} else if (c == ',' && depth == 1) {
				out.add(s.substring(start, i).trim());
				start = i + 1;
			}
		}
		return null;
	}

	/** Returns the value of a double-quoted JS string literal, or {@code null} if {@code lit} is not exactly one. */
	static String unquote(String lit) {
		if (lit.length() < 2 || lit.charAt(0) != '"' || lit.charAt(lit.length() - 1) != '"')
			return null;
		var sb = new StringBuilder();
		for (var i = 1; i < lit.length() - 1; i++) {
			var c = lit.charAt(i);
			if (c == '"') return null;
			if (c == '\\' && i + 1 < lit.length() - 1) {
				var n = lit.charAt(++i);
				switch (n) {
					case 'n' -> sb.append('\n');
					case 't' -> sb.append('\t');
					case 'u' -> { sb.append((char)Integer.parseInt(lit.substring(i + 1, i + 5), 16)); i += 4; }
					default -> sb.append(n);
				}
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	private static int lineOf(String s, int idx) {
		var line = 1;
		for (var i = 0; i < idx; i++) if (s.charAt(i) == '\n') line++;
		return line;
	}

	private static final Pattern CALL = Pattern.compile("(?<![\\w.$])(tn?)\\(\\s*\"(juneau\\.[^\"]*)\"");

	private static List<Site> sites(List<String> problems) throws IOException {
		var root = root();
		var out = new ArrayList<Site>();
		for (var rel : RawContentSinkScanner.shippedJsFiles()) {
			var file = rel.substring(rel.lastIndexOf('/') + 1);
			if (file.equals("juneau-strings.js"))
				continue;
			var src = Files.readString(root.resolve(rel));
			for (var m = CALL.matcher(src); m.find();) {
				var plural = m.group(1).equals("tn");
				var a = args(src, m.end(1));
				var where = file + ":" + lineOf(src, m.start());
				if (a == null || a.size() < (plural ? 3 : 2)) { problems.add(where + " cannot parse the call arguments of " + m.group(2)); continue; }
				var english = new LinkedHashMap<String,String>();
				var fb = a.get(plural ? 2 : 1);
				if (! plural) {
					var v = unquote(fb);
					if (v == null) { problems.add(where + " " + m.group(2) + ": the fallback must be a plain string literal, found " + fb); continue; }
					english.put("", v);
				} else if (fb.startsWith("{")) {
					for (var kv : Pattern.compile("(one|other)\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\")").matcher(fb).results().toList()) {
						var v = unquote(kv.group(2));
						if (v == null) { problems.add(where + " " + m.group(2) + ": bad plural fallback " + kv.group(2)); continue; }
						english.put("." + kv.group(1), v);
					}
					if (! english.containsKey(".one") || ! english.containsKey(".other"))
						problems.add(where + " " + m.group(2) + ": the plural fallback object needs both one and other");
				} else {
					var v = unquote(fb);
					if (v == null) { problems.add(where + " " + m.group(2) + ": the fallback must be a string literal or {one, other}, found " + fb); continue; }
					english.put(".other", v);
				}
				out.add(new Site(file, lineOf(src, m.start()), m.group(2), plural, english));
			}
		}
		return out;
	}

	@Test void a01_everyCallSite_matchesTheBundledEnglish() throws Exception {
		var problems = new ArrayList<String>();
		var bundle = bundle();
		var seen = new HashMap<String,String>();
		for (var s : sites(problems)) {
			if (! ID.matcher(s.id()).matches() || s.id().length() > 80)
				problems.add(s.file() + ":" + s.line() + " malformed id " + s.id());
			if (! s.plural() && (s.id().endsWith(".one") || s.id().endsWith(".other")))
				problems.add(s.file() + ":" + s.line() + " plural id " + s.id() + " used through t(), use tn()");
			for (var e : s.english().entrySet()) {
				var key = s.id() + e.getKey();
				var bundled = bundle.getProperty(key);
				if (bundled == null)
					problems.add(s.file() + ":" + s.line() + " " + key + " is not in Console.properties");
				else if (! bundled.equals(e.getValue()))
					problems.add(s.file() + ":" + s.line() + " " + key + " differs: call site \"" + e.getValue() + "\" vs bundle \"" + bundled + "\"");
				var prior = seen.put(key, e.getValue());
				if (prior != null && ! prior.equals(e.getValue()))
					problems.add(s.file() + ":" + s.line() + " " + key + " has two different fallbacks: \"" + prior + "\" and \"" + e.getValue() + "\"");
			}
		}
		assertEquals(List.of(), problems, () -> String.join("\n", problems));
	}

	@Test void a02_everyBundledId_isUsed_andPluralPairsAreComplete() throws Exception {
		var problems = new ArrayList<String>();
		var used = new HashSet<String>();
		for (var s : sites(problems))
			for (var suffix : s.english().keySet())
				used.add(s.id() + suffix);
		var bundle = bundle();
		for (var key : new TreeSet<>(bundle.stringPropertyNames())) {
			if (! used.contains(key) && ! PENDING_SEEDS.contains(key))
				problems.add("orphan id in Console.properties (no call site): " + key);
			if (! ID.matcher(key).matches() || key.length() > 80)
				problems.add("malformed id in Console.properties: " + key);
			if (key.endsWith(".one") && ! bundle.containsKey(key.substring(0, key.length() - 4) + ".other"))
				problems.add(key + " has no .other");
			if (key.endsWith(".other") && ! bundle.containsKey(key.substring(0, key.length() - 6) + ".one"))
				problems.add(key + " has no .one");
		}
		assertEquals(List.of(), problems, () -> String.join("\n", problems));
	}

	@Test void a03_pendingSeeds_areStillOrphans() throws Exception {
		var problems = new ArrayList<String>();
		var used = new HashSet<String>();
		for (var s : sites(problems))
			for (var suffix : s.english().keySet())
				used.add(s.id() + suffix);
		for (var seed : PENDING_SEEDS)
			assertFalse(used.contains(seed), () -> seed + " now has a call site: remove it from PENDING_SEEDS");
	}

	@Test void a04_missingKeyPattern_isTheSameOnBothSides() throws Exception {
		var root = root();
		var js = Files.readString(root.resolve("../juneau-console/src/main/resources/org/apache/juneau/console/juneau-strings.js"));
		var jm = Pattern.compile("const MISSING = /(.*)/;").matcher(js);
		assertTrue(jm.find(), "MISSING pattern not found in juneau-strings.js");
		var java = Files.readString(root.resolve(CATALOG_JAVA));
		var km = Pattern.compile("MISSING = Pattern\\.compile\\(\"(.*)\"\\);").matcher(java);
		assertTrue(km.find(), "MISSING pattern not found in ConsoleStringCatalog.java");
		var javaRegex = km.group(1).replace("\\\\", "\\");
		assertEquals(javaRegex, jm.group(1).replace("\\{", "\\{"), "the {!key} marker pattern differs between juneau-strings.js and ConsoleStringCatalog");
	}
}
