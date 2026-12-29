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

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * The shell draws the header search trigger only when the contract carries {@code header.search}, and opens the
 * palette through the public {@code JuneauViews.palette} surface.  The rendered trigger and its behavior are
 * covered end-to-end by the Petstore search browser test; this pins the wiring in the shell script.
 */
class ConsoleShell_SearchTrigger_Test extends TestBase {

	private static String shell() throws IOException {
		try (var in = ConsoleShell_SearchTrigger_Test.class.getResourceAsStream("/org/apache/juneau/console/juneau-console.js")) {
			assertNotNull(in, "juneau-console.js");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String chrome() throws IOException {
		try (var in = ConsoleShell_SearchTrigger_Test.class.getResourceAsStream("/org/apache/juneau/console/chrome.css")) {
			assertNotNull(in, "chrome.css");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_triggerIsGatedOnHeaderSearch() throws Exception {
		var js = shell();
		assertTrue(js.contains("if (h.search) attachSearchTrigger("), "The trigger must be attached only when header.search is present");
		assertTrue(js.contains("|| h.search"), "header.search must count as header content");
	}

	@Test void a02_triggerOpensThePublicPalette() throws Exception {
		var js = shell();
		assertTrue(js.contains("?.open({ returnFocusTo"), "The trigger must call JuneauViews.palette.open");
		assertTrue(js.contains("aria-haspopup"), "The trigger announces that it opens a dialog");
		assertTrue(js.contains("aria-keyshortcuts"), "The trigger announces its shortcut");
	}

	@Test void a03_triggerHasStylesWithNarrowAndCoarseLayouts() throws Exception {
		var css = chrome();
		assertTrue(css.contains(".jc-header-search {"), "base rule");
		assertTrue(css.contains(".jc-header-search:focus-visible"), "focus ring");
		assertTrue(css.contains(".jc-header-search-label"), "label rule (hidden when narrow)");
		assertTrue(css.contains(".jc-header-search-kbd"), "key hint rule");
	}
}
