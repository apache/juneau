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
package org.apache.juneau.console;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * The shipped translations of {@code Console.properties}: every one has exactly the English ids, keeps every placeholder
 * and markup token, uses only the plural categories its language needs, and is served for the matching request language.
 */
class ConsoleBundles_Test extends TestBase {

	private static final Path DIR = Path.of("src/main/resources/org/apache/juneau/console");
	private static final Pattern TOKEN = Pattern.compile("\\{\\{|\\}\\}|\\{[A-Za-z][A-Za-z0-9]*\\}");
	private static final Pattern MARKUP = Pattern.compile("<[^>]+>|&[#A-Za-z0-9]+;");
	private static final List<String> CATEGORIES = List.of("zero", "one", "two", "few", "many", "other");

	/** The plural categories each language's runtime ({@code Intl.PluralRules}) can select for an integer count, and that we ship. */
	private static final Map<String,Set<String>> PLURALS = Map.ofEntries(
		Map.entry("es", Set.of("one", "other")),
		Map.entry("fr", Set.of("one", "other")),
		Map.entry("de", Set.of("one", "other")),
		Map.entry("pt", Set.of("one", "other")),
		Map.entry("ja", Set.of("other")),
		Map.entry("zh", Set.of("other")),
		Map.entry("zh_TW", Set.of("other")),
		Map.entry("ko", Set.of("other")),
		Map.entry("ru", Set.of("one", "few", "many", "other")),
		Map.entry("ar", Set.of("zero", "one", "two", "few", "many", "other")),
		Map.entry("he", Set.of("one", "two", "other")));

	private static Properties load(Path p) throws IOException {
		var props = new Properties();
		try (var r = Files.newBufferedReader(p, UTF_8)) {
			props.load(r);
		}
		return props;
	}

	private static Properties english() throws IOException {
		return load(DIR.resolve("Console.properties"));
	}

	private static Properties bundle(String lang) throws IOException {
		return load(DIR.resolve("Console_" + lang + ".properties"));
	}

	private static String category(String key) {
		var dot = key.lastIndexOf('.');
		return dot < 0 ? "" : key.substring(dot + 1);
	}

	/** The id with a trailing plural category removed, or the id itself when the English bundle has no plural pair under it. */
	private static String stem(String key, Set<String> pluralStems) {
		var dot = key.lastIndexOf('.');
		if (dot > 0 && CATEGORIES.contains(key.substring(dot + 1)) && pluralStems.contains(key.substring(0, dot)))
			return key.substring(0, dot);
		return key;
	}

	private static Set<String> pluralStems(Properties english) {
		var out = new TreeSet<String>();
		for (var k : english.stringPropertyNames())
			if (k.endsWith(".other") && english.containsKey(k.substring(0, k.length() - 6) + ".one"))
				out.add(k.substring(0, k.length() - 6));
		return out;
	}

	private static List<String> tokens(Pattern p, String v) {
		var out = new ArrayList<String>();
		for (var m = p.matcher(v); m.find();)
			out.add(m.group());
		Collections.sort(out);
		return out;
	}

	@ParameterizedTest @ValueSource(strings={"es", "fr", "de", "pt", "ja", "zh", "zh_TW", "ko", "ru", "ar", "he"})
	void a01_sameIds_placeholders_andPluralCategories(String lang) throws IOException {
		var en = english();
		var tr = bundle(lang);
		var stems = pluralStems(en);
		var allowed = PLURALS.get(lang);
		var problems = new ArrayList<String>();

		// Expected ids: every non-plural English id, plus one id per allowed category for each plural stem.
		var expected = new TreeSet<String>();
		for (var k : en.stringPropertyNames()) {
			var s = stem(k, stems);
			if (! s.equals(k))
				continue;
			expected.add(k);
		}
		for (var s : stems)
			for (var c : allowed)
				expected.add(s + "." + c);

		var actual = new TreeSet<>(tr.stringPropertyNames());
		for (var k : expected)
			if (! actual.contains(k))
				problems.add("missing " + k);
		for (var k : actual)
			if (! expected.contains(k))
				problems.add("unexpected " + k);

		for (var k : actual) {
			var v = tr.getProperty(k);
			if (v.isBlank())
				problems.add("blank " + k);
			if (v.startsWith("{!"))
				problems.add("missing-marker value " + k);
			var s = stem(k, stems);
			var enValue = en.getProperty(s.equals(k) ? k : s + (category(k).equals("one") ? ".one" : ".other"));
			if (enValue == null)
				continue;
			if (! tokens(TOKEN, enValue).equals(tokens(TOKEN, v)))
				problems.add("placeholders differ " + k + ": " + tokens(TOKEN, enValue) + " vs " + tokens(TOKEN, v));
			if (! tokens(MARKUP, enValue).equals(tokens(MARKUP, v)))
				problems.add("markup differs " + k);
		}
		assertTrue(problems.isEmpty(), lang + ": " + String.join("\n", problems));
	}

	/** Drops the leading license comment block (and the blank line after it). */
	private static List<String> withoutLicense(List<String> lines) {
		var i = 0;
		while (i < lines.size() && lines.get(i).startsWith("# *"))
			i++;
		while (i < lines.size() && lines.get(i).isBlank())
			i++;
		return lines.subList(i, lines.size());
	}

	@ParameterizedTest @ValueSource(strings={"es", "fr", "de", "pt", "ja", "zh", "zh_TW", "ko", "ru", "ar", "he"})
	void a02_sameOrderAndMachineGeneratedHeader(String lang) throws IOException {
		var lines = withoutLicense(Files.readAllLines(DIR.resolve("Console_" + lang + ".properties"), UTF_8));
		assertTrue(lines.get(0).startsWith("# Machine-generated translation"), lang);
		var en = withoutLicense(Files.readAllLines(DIR.resolve("Console.properties"), UTF_8));
		var enSections = en.stream().filter(l -> l.startsWith("#")).toList();
		var trSections = lines.stream().skip(1).filter(l -> l.startsWith("#")).toList();
		assertEquals(enSections, trSections, lang + ": section comments");
		var enOrder = en.stream().filter(l -> ! l.startsWith("#") && ! l.isBlank()).map(l -> l.substring(0, l.indexOf(' '))).filter(k -> ! category(k).equals("one") && ! category(k).equals("other")).toList();
		var trOrder = lines.stream().filter(l -> ! l.startsWith("#") && ! l.isBlank()).map(l -> l.substring(0, l.indexOf(' '))).filter(k -> ! CATEGORIES.contains(category(k))).toList();
		assertEquals(enOrder, trOrder, lang + ": non-plural ids in source order");
	}

	/** The request language a browser sends resolves to the bundle, including regional and legacy tags. */
	@ParameterizedTest
	@CsvSource({"es,es", "es-MX,es", "fr-CA,fr", "de-AT,de", "pt-BR,pt", "pt-PT,pt", "ja-JP,ja", "zh-CN,zh", "zh-Hans-CN,zh", "zh-TW,zh_TW", "zh-Hant,zh_TW", "zh-Hant-HK,zh_TW", "zh-HK,zh_TW", "zh-Hans-TW,zh", "ko-KR,ko", "ru-RU,ru", "ar-SA,ar", "he,he", "he-IL,he", "iw,he"})
	void a03_acceptLanguageResolvesToBundle(String header, String lang) throws IOException {
		var tag = ConsoleLocale.resolve(header);
		var msgs = ConsoleMessages.bundled(ConsoleLocale.bundleLocale(tag));
		var tr = bundle(lang);
		var key = "juneau.dashboard.copyLink";
		assertEquals(tr.getProperty(key), msgs.getString(key), header);
		assertNotEquals(english().getProperty(key), msgs.getString(key), header);
	}

	@Test void a04_unsupportedLanguageStaysEnglish() throws IOException {
		var key = "juneau.dashboard.copyLink";
		assertEquals(english().getProperty(key), ConsoleMessages.bundled(ConsoleLocale.bundleLocale(ConsoleLocale.resolve("it-IT"))).getString(key));
	}

	@Test void a05_isRtl() {
		for (var t : List.of("ar", "ar-SA", "he", "he-IL", "iw", "fa", "ur-PK", "AR"))
			assertTrue(ConsoleLocale.isRtl(t), t);
		for (var t : List.of("en", "fr-CA", "ja", "zh-Hans-CN", "es", "ru", "arn", "hex"))
			assertFalse(ConsoleLocale.isRtl(t), t);
		assertFalse(ConsoleLocale.isRtl(null));
	}
}
