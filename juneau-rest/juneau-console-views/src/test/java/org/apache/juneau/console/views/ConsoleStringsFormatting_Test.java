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
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

/**
 * Locale-aware formatting of the shipped scripts without a browser: the date renderers, the dashboard count and
 * relative time, the chart formatters and the calendar month and weekday names.  The {@code en} expectations are the
 * outputs the code produced before the page locale was introduced; the other locales are asserted against {@code Intl}
 * computed in the harness, so they survive ICU upgrades.  Runs when node is on PATH.
 */
class ConsoleStringsFormatting_Test extends TestBase {

	private static final String NBSP = "\u00a0";

	private static Map<?,?> report() {
		var r = NodeHarness.report(Map.of("TZ", "UTC", "LC_ALL", "en_US.UTF-8"), "strings-formatting.cjs",
			ConsoleChromeMixin.STRINGS_JS_RESOURCE, ViewsMixin.RENDERS_JS_RESOURCE, ConsoleChromeMixin.DASHBOARD_JS_RESOURCE,
			ConsoleChromeMixin.CHARTS_JS_RESOURCE, ViewsMixin.CALENDAR_JS_RESOURCE);
		assumeTrue(r != null, "node (or strings-formatting.cjs) not available - JS layer skipped");
		return r;
	}

	private static Map<?,?> part(String locale, String section) {
		var s = (Map<?,?>)((Map<?,?>)report().get(locale)).get(section);
		assertNotNull(s, () -> locale + "/" + section + " missing from the harness output");
		assertNull(s.get("crash"), () -> locale + "/" + section + " crashed: " + s.get("crash"));
		return s;
	}

	private static Map<?,?> ref(String locale) {
		return (Map<?,?>)((Map<?,?>)report().get("ref")).get(locale);
	}

	private static final String TS_ATTR = "data-juneau-ts=\"2026-12-20T15:30:00.000Z\">";

	/** The golden English output, captured from the code before the page locale existed. */
	private static void assertEnglishGoldens(String locale) {
		var r = part(locale, "renders");
		assertEquals("12/20/2026" + NBSP + "15:30Z", r.get("utcZulu"), locale);
		assertEquals("3:30 pm", r.get("localTime"), locale);
		assertEquals("12/20/2026" + NBSP + "07:30 am" + NBSP + "PST", r.get("california"), locale);
		assertEquals("Local time: 3:30 pm", ((Map<?,?>)r.get("popup")).get("local"), locale);
		assertEquals("California: 12/20/2026" + NBSP + "07:30 am" + NBSP + "PST", ((Map<?,?>)r.get("popup")).get("california"), locale);
		assertEquals("12/20/2026" + NBSP + "15:30Z", r.get("tsZulu"), locale);
		assertEquals("<span class=\"juneau-ts\" tabindex=\"0\" " + TS_ATTR + "12/20/2026" + NBSP + "15:30Z</span>", r.get("tsZuluPopup"), locale);
		assertEquals("Dec 20, 2026", r.get("date"), locale);
		assertEquals("Mar 14, 2031", r.get("dateOnly"), locale);
		assertEquals("Dec 20, 2026, 03:30 PM", r.get("datetime"), locale);
		assertEquals("<span class=\"juneau-ts\" tabindex=\"0\" " + TS_ATTR + "12/20/2026" + NBSP + "15:30Z</span>", r.get("datetimePopup"), locale);

		var d = part(locale, "dashboard");
		assertEquals("1,234,567", d.get("count"), locale);
		assertEquals("1 min ago", d.get("ago90s"), locale);
		assertEquals("2 h ago", d.get("ago2h"), locale);
		assertEquals("1,234 d ago", d.get("ago1234d"), locale);

		var c = part(locale, "charts");
		assertEquals("1,234,567.89", c.get("number"), locale);
		assertEquals("1.2M", c.get("compact"), locale);
		assertEquals("25.6%", c.get("percent"), locale);
		assertEquals("Dec 20, 2026, 03:30 PM", c.get("datetime"), locale);
		assertEquals("1.234.567,89", c.get("explicitLocaleWins"), locale);
		assertTrue(((String)c.get("donutCenter")).contains("\"text\":\"1,234,569.89\""), locale);

		var cal = part(locale, "calendar");
		assertEquals("January", cal.get("month1"), locale);
		assertEquals("December", cal.get("month12"), locale);
		assertEquals("Sun", cal.get("weekday0"), locale);
		assertEquals("Mon", cal.get("weekday1"), locale);
	}

	@Test void a01_defaultEnglish_withoutJuneauStrings() {
		assertNull(((Map<?,?>)report().get("none")).get("runtimeLocale"));
		assertEnglishGoldens("none");
	}

	@Test void a02_defaultEnglish_withJuneauStrings() {
		assertEquals("en", ((Map<?,?>)report().get("en")).get("runtimeLocale"));
		assertEnglishGoldens("en");
	}

	@Test void a03_englishVariant_keepsFixedZuluShape_butFollowsLocaleOrderElsewhere() {
		var r = part("en-GB", "renders");
		assertEquals("12/20/2026" + NBSP + "15:30Z", r.get("utcZulu"));
		assertEquals("12/20/2026" + NBSP + "15:30Z", r.get("tsZulu"));
		assertEquals("12/20/2026" + NBSP + "07:30 am" + NBSP + "PST", r.get("california"));
		assertEquals(ref("en-GB").get("date"), r.get("date"));
		assertEquals(ref("en-GB").get("datetime"), r.get("datetime"));
		assertEquals("1,234,567", part("en-GB", "dashboard").get("count"));
		assertEquals("January", part("en-GB", "calendar").get("month1"));
	}

	@Test void a04_french() {
		var ref = ref("fr");
		var r = part("fr", "renders");
		var zulu = ref.get("zuluDate") + NBSP + ref.get("zuluTime") + "Z";
		assertEquals(zulu, r.get("utcZulu"));
		assertEquals(zulu, r.get("tsZulu"));
		assertFalse(((String)r.get("utcZulu")).contains(", "), "no comma separator");
		assertTrue(((String)r.get("utcZulu")).endsWith("Z"));
		assertFalse(((String)r.get("california")).contains(", "), "no comma separator");
		assertTrue(((String)r.get("california")).startsWith((String)ref.get("zuluDate")));
		assertEquals(ref.get("date"), r.get("date"));
		assertEquals(ref.get("datetime"), r.get("datetime"));

		var d = part("fr", "dashboard");
		assertEquals(ref.get("number"), d.get("count"));
		assertEquals(ref.get("number1234") + " d ago", d.get("ago1234d"));

		assertEquals(ref.get("numberFrac"), part("fr", "charts").get("number"));
		assertEquals("1.234.567,89", part("fr", "charts").get("explicitLocaleWins"));

		var cal = part("fr", "calendar");
		assertEquals("janvier", cal.get("month1"));
		assertEquals(ref.get("month1"), cal.get("month1"));
		assertEquals(ref.get("weekday1"), cal.get("weekday1"));
	}

	@Test void a05_russian() {
		var ref = ref("ru");
		var cal = part("ru", "calendar");
		assertEquals(ref.get("month1"), cal.get("month1"));
		assertEquals(ref.get("weekday1"), cal.get("weekday1"));
		assertEquals(ref.get("zuluDate") + NBSP + ref.get("zuluTime") + "Z", part("ru", "renders").get("utcZulu"));
		assertEquals(ref.get("number"), part("ru", "dashboard").get("count"));
	}
}
