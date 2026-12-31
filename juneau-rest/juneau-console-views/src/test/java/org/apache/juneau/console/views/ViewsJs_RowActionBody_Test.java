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
import org.junit.jupiter.api.*;

/** Node behavioral checks for the {@code body} templates of {@code buildActionRequest}. */
class ViewsJs_RowActionBody_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("build-action-body.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or build-action-body.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Map<?,?> body(String name) {
		return (Map<?,?>)((Map<?,?>)report().get(name)).get("body");
	}

	@Test void a01_flatTokensResolveFromContext() {
		var b = body("flatTokens");
		assertEquals("PROPOSAL", b.get("stage"));
		assertEquals("move", b.get("action"));
	}

	@Test void a02_rowTokenResolvesFromRow() {
		assertEquals("riley", body("rowToken").get("owner"));
	}

	@Test void a03_blankTokenRefuses() {
		assertEquals("empty-substitution", ((Map<?,?>)report().get("blankRefuses")).get("refuse"));
		assertEquals("empty-substitution", ((Map<?,?>)report().get("missingContextRefuses")).get("refuse"));
	}

	@Test void a04_dialogFieldsAlongsideFlat() {
		var b = body("dialogFieldsAlongsideFlat");
		assertEquals("LOST", b.get("stage"));
		assertEquals(Map.of("lostReason", "Budget"), b.get("fields"));
	}

	@Test void a05_actionKeyStaysReserved() {
		assertEquals("move", body("actionKeyStillReserved").get("action"));
		assertEquals("X", body("actionKeyStillReserved").get("stage"));
	}

	@Test void a06_noBodySamePayload() {
		assertEquals(Map.of("action", "move", "targetId", "7"), body("noBody"));
		assertEquals(Map.of("action", "move"), body("noBodyNoContext"));
	}

	@Test void a07_fromTokensAndNoUrlEscaping() {
		var b = body("fromTokens");
		assertEquals("LEAD", b.get("from"));
		assertEquals("riley", b.get("a"));
		assertEquals("sam", b.get("b"));
		assertEquals("A B/C", body("noUrlEscape").get("stage"));
	}
}
