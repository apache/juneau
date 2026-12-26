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
import org.apache.juneau.console.*;
import org.junit.jupiter.api.*;

/**
 * {@code chrome.css} carries the rules the dashboard layout editor relies on: hidden panels, the edit overlays, the
 * drop marker, the banner and tray, and a reduced-motion block.
 */
class ChromeCss_DashboardLayout_Test extends TestBase {

	private static String css() throws IOException {
		try (var in = ConsoleChromeMixin.class.getResourceAsStream("/org/apache/juneau/console/chrome.css")) {
			assertNotNull(in, "/org/apache/juneau/console/chrome.css");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_selectorsPresent() throws IOException {
		var css = css();
		for (var sel : List.of(".jc-dash-panel[hidden]", ".jc-dash-section[hidden]", ".jc-dash-edit", ".jc-dash-grip",
			".jc-dash-edge", ".jc-dash-edit-banner", ".jc-dash-tray", ".jc-dash-drop", ".is-dragging", ".jc-dash-customized",
			".jc-dash-layout-toggle", ".is-editing"))
			assertTrue(css.contains(sel), () -> "chrome.css is missing " + sel);
	}

	@Test void a02_reducedMotionCoversPanels() throws IOException {
		var css = css();
		var at = css.indexOf("@media (prefers-reduced-motion: reduce) {\n  .jc-dash-panel");
		assertTrue(at >= 0, "reduced-motion block for .jc-dash-panel");
	}

	@Test void a03_railMarkerHasAHeightAndAPositionedParent() throws IOException {
		var css = css();
		assertTrue(css.contains(".jc-dash-drop-row {"), "the section drop marker needs its own height");
		var rail = css.indexOf(".jc-dash-rail {");
		assertTrue(rail >= 0, ".jc-dash-rail rule");
		assertTrue(css.substring(rail, css.indexOf("}", rail)).contains("position: relative"), "the rail anchors the marker");
		assertTrue(css.contains(".jc-dash-layout-live"), "the layout's live region is visually hidden");
	}
}
