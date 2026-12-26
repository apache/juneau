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
package org.apache.juneau.console.test;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1192" // Token names and color values repeat across tests and read more clearly inline than as constants.
})
class ContrastMath_Test extends TestBase {

	@Test void a01_blackOnWhiteIs21() {
		assertEquals(21.0, ContrastMath.ratio(ContrastMath.rgb("#000000"), ContrastMath.rgb("#ffffff")), 0.0001);
	}

	@Test void a02_overCompositesAlpha() {
		assertArrayEquals(new double[]{127.5, 127.5, 127.5},
			ContrastMath.over("rgba(255,255,255,0.5)", ContrastMath.rgb("#000000")), 0.0001);
	}

	@Test void a03_eightDigitHexAlpha() {
		var c = ContrastMath.parse("#ffffff80");
		assertEquals(255.0, c[0]);
		assertEquals(128 / 255.0, c[3], 0.0001);
		assertArrayEquals(new double[]{128.0, 128.0, 128.0}, ContrastMath.over("#ffffff80", ContrastMath.rgb("#000000")), 0.0001);
	}

	@Test void a04_rgbRejectsTransparent() {
		assertThrows(IllegalArgumentException.class, () -> ContrastMath.rgb("rgba(0,0,0,0.5)"));
	}

	@Test void a05_unsupportedValueThrows() {
		assertThrows(IllegalArgumentException.class, () -> ContrastMath.parse("not-a-color"));
		assertThrows(IllegalArgumentException.class, () -> ContrastMath.parse(null));
	}

	@Test void a06_resolveFollowsAliases() {
		var m = Map.of("--jc-a", "var(--jc-b)", "--jc-b", "var(--jc-c)", "--jc-c", "#123456");
		assertEquals("#123456", ContrastMath.resolve(m, "--jc-a"));
	}

	@Test void a07_resolveReturnsNullForCycleOrAbsent() {
		var m = Map.of("--jc-a", "var(--jc-b)", "--jc-b", "var(--jc-a)");
		assertNull(ContrastMath.resolve(m, "--jc-a"));
		assertNull(ContrastMath.resolve(m, "--jc-missing"));
	}

	@Test void a08_darkSchemeLayersDarkLayerThenThemeDarkTokens() {
		var light = ContrastMath.scheme(Theme.OPEN, false);
		var dark = ContrastMath.scheme(Theme.OPEN, true);
		assertNotEquals(ContrastMath.resolve(light, "--jc-card-bg"), ContrastMath.resolve(dark, "--jc-card-bg"));
		assertNotNull(ContrastMath.resolve(dark, "--jc-text"));
	}

	@Test void a09_darkLayerIsParsedFromClasspath() {
		assertFalse(ContrastMath.darkLayer().isEmpty());
		assertTrue(ContrastMath.darkLayer().containsKey("--jc-card-bg"));
	}

	@Test void a10_shortHexAndRgbWithoutAlpha() {
		assertArrayEquals(new double[]{255, 255, 255, 1.0}, ContrastMath.parse("#fff"));
		assertArrayEquals(new double[]{1, 2, 3, 1.0}, ContrastMath.parse("rgb(1, 2, 3)"));
	}

	@Test void a11_fourDigitHexCarriesAlpha() {
		var c = ContrastMath.parse("#f008");
		assertArrayEquals(new double[]{255, 0, 0}, new double[]{c[0], c[1], c[2]});
		assertEquals(0x88 / 255.0, c[3], 0.0001);
	}

	@Test void a12_unsupportedAndOutOfRangeValuesThrow() {
		for (var v : new String[]{"red", "hsl(0, 0%, 0%)", "#12345", "rgb(300, 0, 0)", "rgba(0, 0, 0, 1.5)", "rgb(1.2.3, 0, 0)", "rgb(10%, 0, 0)"})
			assertThrows(IllegalArgumentException.class, () -> ContrastMath.parse(v), v);
	}
}
