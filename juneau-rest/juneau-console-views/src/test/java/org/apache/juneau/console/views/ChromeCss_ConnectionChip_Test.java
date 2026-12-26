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
 * {@code chrome.css} carries the rules the connection chip, its no-header strip and the stale marker rely on.
 */
class ChromeCss_ConnectionChip_Test extends TestBase {

	private static String css() throws IOException {
		try (var in = ConsoleChromeMixin.class.getResourceAsStream("/org/apache/juneau/console/chrome.css")) {
			assertNotNull(in, "/org/apache/juneau/console/chrome.css");
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_selectorsPresent() throws IOException {
		var css = css();
		for (var sel : List.of(".jc-conn {", ".jc-conn--connecting", ".jc-conn--reconnecting", ".jc-conn--offline",
			".jc-conn-strip", ".jc-conn-retry", ".jc-conn-detail", ".jc-stale"))
			assertTrue(css.contains(sel), () -> "chrome.css is missing " + sel);
	}

	@Test void a02_hiddenChipStaysHidden() throws IOException {
		assertTrue(css().contains(".jc-conn[hidden]"), "a display rule must not defeat the hidden attribute");
	}

	@Test void a03_retryButtonHasFocusRing() throws IOException {
		assertTrue(css().contains(".jc-conn-retry:focus-visible"));
	}

	@Test void a04_reducedMotionCoversChip() throws IOException {
		var css = css();
		var at = css.indexOf("@media (prefers-reduced-motion: reduce) {\n  .jc-conn,");
		assertTrue(at >= 0, "reduced-motion block for the chip");
	}
}
