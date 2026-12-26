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

import static org.apache.juneau.console.test.ContrastMath.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.test.*;
import org.junit.jupiter.api.*;

/**
 * Every pill palette text/background pair (status and categorical) must reach WCAG 1.4.3 text contrast, in the light
 * and the dark scheme of every stock theme.
 */
class Theme_PillPalette_ContrastGate_Test extends TestBase {

	private static final double MIN_TEXT = 4.5;

	private static final List<String> NAMES = List.of(
		"green", "blue", "amber", "neutral", "red",
		"cat-1", "cat-2", "cat-3", "cat-4", "cat-5", "cat-6", "cat-7", "cat-8", "cat-9", "cat-10");

	/** The value of one declaration in the shared dark neutral layer. */
	private static String darkLayer(String name) {
		return resolve(ContrastMath.darkLayer(), name);
	}

	private static void assertPairs(Theme theme, boolean dark) {
		var scheme = theme.getName() + (dark ? " dark" : " light");
		for (var n : NAMES) {
			var bg = dark ? darkLayer("--jc-pill-" + n + "-bg") : theme.getTokens().get("--jc-pill-" + n + "-bg");
			var text = dark ? darkLayer("--jc-pill-" + n + "-text") : theme.getTokens().get("--jc-pill-" + n + "-text");
			assertNotNull(bg, () -> scheme + ": no --jc-pill-" + n + "-bg");
			assertNotNull(text, () -> scheme + ": no --jc-pill-" + n + "-text");
			var r = ratio(rgb(text), rgb(bg));
			assertTrue(r >= MIN_TEXT, () -> scheme + ": --jc-pill-" + n + "-text vs -bg is " + String.format("%.2f", r) + ":1");
		}
	}

	@Test void a01_open() { assertPairs(Theme.OPEN, false); assertPairs(Theme.OPEN, true); }
	@Test void a02_gray() { assertPairs(Theme.GRAY, false); assertPairs(Theme.GRAY, true); }
	@Test void a03_lightBrown() { assertPairs(Theme.LIGHT_BROWN, false); assertPairs(Theme.LIGHT_BROWN, true); }
	@Test void a04_lightRed() { assertPairs(Theme.LIGHT_RED, false); assertPairs(Theme.LIGHT_RED, true); }
	@Test void a05_red() { assertPairs(Theme.RED, false); assertPairs(Theme.RED, true); }
}
