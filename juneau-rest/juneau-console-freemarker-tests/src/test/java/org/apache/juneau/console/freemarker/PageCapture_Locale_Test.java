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
package org.apache.juneau.console.freemarker;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * The contract's {@code locale} and {@code strings} keys as {@link PageCapture} emits them.
 */
class PageCapture_Locale_Test extends TestBase {

	@Test void a01_englishHasLocaleNoStrings() {
		var cap = new PageCapture();
		cap.locale("en");
		var json = cap.toContractJson();
		assertTrue(json.contains("\"locale\":\"en\""), json);
		assertFalse(json.contains("\"strings\""), json);
	}

	@Test void a02_defaultLocaleIsEnglish() {
		assertTrue(new PageCapture().toContractJson().contains("\"locale\":\"en\""));
	}

	@Test void a03_deltaEmitted() {
		var cap = new PageCapture();
		cap.locale("fr");
		cap.strings(new TreeMap<>(Map.of("juneau.dashboard.copyLink", "Copier le lien")));
		var json = cap.toContractJson();
		assertTrue(json.contains("\"locale\":\"fr\""), json);
		assertTrue(json.contains("\"juneau.dashboard.copyLink\":\"Copier le lien\""), json);
	}

	@Test void a04_enUsHasLocaleNoStrings() {
		var cap = new PageCapture();
		cap.locale("en-US");
		var json = cap.toContractJson();
		assertTrue(json.contains("\"locale\":\"en-US\""), json);
		assertFalse(json.contains("\"strings\""), json);
	}

	@Test void a05_valueCannotBreakTheIsland() {
		var cap = new PageCapture();
		cap.locale("fr");
		cap.strings(new TreeMap<>(Map.of("juneau.a.b", "</script><b>x")));
		var json = cap.toContractJson();
		assertFalse(json.contains("</script>"), json);
		assertTrue(json.contains("\\u003c/script>"), json);
	}
}
