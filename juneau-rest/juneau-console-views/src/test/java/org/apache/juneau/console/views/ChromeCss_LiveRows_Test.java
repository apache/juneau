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

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * {@code juneau-views.css} carries the rules the live-row states and the pending banner rely on.
 */
class ChromeCss_LiveRows_Test extends TestBase {

	private static String css() throws IOException {
		try (var in = ChromeCss_LiveRows_Test.class.getResourceAsStream("/org/apache/juneau/views/juneau-views.css")) {
			assertNotNull(in, "juneau-views.css not found on the test classpath");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_selectorsPresent() throws IOException {
		var css = css();
		for (var sel : List.of(".juneau-row-live {", ".juneau-row-removed {", ".juneau-live-pending {", ".juneau-live-show", ".juneau-sr-only {", "@keyframes juneau-row-live-fade"))
			assertTrue(css.contains(sel), () -> "juneau-views.css is missing " + sel);
	}

	@Test void a02_reducedMotionRemovesTheAnimationButKeepsAMarker() throws IOException {
		var css = css();
		var at = css.indexOf("@media (prefers-reduced-motion: reduce) {\n\t.juneau-row-live {");
		assertTrue(at >= 0, "reduced-motion block for .juneau-row-live");
		var block = css.substring(at, css.indexOf("}\n}", at));
		assertTrue(block.contains("animation: none"), block);
		assertTrue(block.contains("box-shadow: inset 3px 0 0"), "static inline-start bar: " + block);
	}

	@Test void a03_forcedColorsUsesAnOutline() throws IOException {
		var css = css();
		var at = css.indexOf("@media (forced-colors: active) {\n\t.juneau-row-live {");
		assertTrue(at >= 0, "forced-colors block for .juneau-row-live");
		assertTrue(css.substring(at, css.indexOf("}\n}", at)).contains("outline: 2px solid Highlight"));
	}

	@Test void a04_removedLabelIsNotStruckThrough() throws IOException {
		assertTrue(css().contains(".juneau-row-removed .juneau-sr-only"));
	}
}
