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
 * Behavior of {@code juneau-connection.js}: the header chip, its countdown, ranking across bridges, the stale markers
 * on cards fed by a dropped bridge, and the header fallbacks.  Runs the shipped script under Node with a manual clock,
 * and is skipped when Node is not on PATH.
 */
class ViewsJs_ConnectionChip_Test extends TestBase {

	private static Map<?,?> part(String key) {
		var r = NodeHarness.report("connection-chip.cjs", ViewsMixin.BUS_JS_RESOURCE, ConsoleChromeMixin.CONNECTION_JS_RESOURCE);
		assumeTrue(r != null, "node (or connection-chip.cjs) not available - JS layer skipped");
		var s = r.get(key);
		assertNotNull(s, () -> "section '" + key + "' missing from the harness output");
		return (Map<?,?>)s;
	}

	@Test void a01_live_chipShowsLive() {
		var m = part("live");
		assertEquals(true, m.get("present"));
		assertEquals(true, m.get("inActions"));
		assertEquals("Live", m.get("label"));
		assertEquals(true, m.get("hidden"), "a live chip is quiet");
		assertEquals(true, m.get("noStale"));
	}

	@Test void a02_connecting_hiddenDuringGrace() {
		var m = part("graceHidden");
		assertEquals(true, m.get("earlyHidden"));
		assertEquals(true, m.get("lateShown"));
		assertEquals("Connecting", m.get("lateLabel"));
		assertTrue(((String)m.get("lateClass")).contains("jc-conn--connecting"));
	}

	@Test void a03_reconnecting_countsDown() {
		var m = part("reconnecting");
		assertTrue(((String)m.get("cls")).contains("jc-conn--reconnecting"));
		assertEquals("Reconnecting in 5s", m.get("first"));
		assertEquals("Reconnecting in 3s", m.get("afterTwo"));
		assertEquals(true, m.get("hasAriaHiddenSpan"));
		assertEquals(false, m.get("retryButton"));
	}

	@Test void a04_tickStopsWhenRecoveredOrHidden() {
		var m = part("tickStops");
		assertEquals(true, m.get("hidden"));
		assertEquals(0L, ((Number)m.get("pendingTimers")).longValue());
		var h = (Map<?,?>)m.get("hiddenDoc");
		assertEquals(h.get("before"), h.get("after"));
	}

	@Test void a05_offline_retryButton() {
		var m = part("offline");
		assertTrue(((String)m.get("cls")).contains("jc-conn--offline"));
		var label = m.get("label").toString().trim();
		if (label.endsWith("Retry"))
			label = label.substring(0, label.length() - "Retry".length());
		assertEquals("Offline", label.trim());
		assertEquals("status", m.get("role"));
		assertEquals("Retry connection", m.get("btnLabel"));
		assertEquals("feedA,feedB", m.get("retries"));
	}

	@Test void a06_rank_offlineBeatsReconnecting() {
		var m = part("rank");
		assertTrue(((String)m.get("rec")).contains("jc-conn--reconnecting"));
		assertTrue(((String)m.get("off")).contains("jc-conn--offline"));
		assertTrue(((String)m.get("back")).contains("jc-conn--reconnecting"));
	}

	@Test void a07_stale_markerOnFedCardsOnly() {
		var m = part("stale");
		assertTrue(((String)m.get("t1Text")).matches("Stale since \\d\\d:\\d\\d"), (String)m.get("t1Text"));
		assertEquals(true, m.get("afterTitle"));
		assertEquals(true, m.get("sameSince"));
		assertEquals(false, m.get("t2BeforeB"));
		assertEquals(false, m.get("t3"));
		assertEquals(false, m.get("bare"));
		assertEquals(true, m.get("t2AfterB"));
		assertEquals(true, m.get("clearedOnReopen"));
	}

	@Test void a08_statusRole_andTooltip() {
		var m = part("statusRole");
		assertEquals("status", m.get("role"));
		assertEquals(true, m.get("tip"));
		assertEquals(true, m.get("describedBy"));
		assertEquals(true, m.get("listExists"));
	}

	@Test void a09_noHeader_stripFallback() {
		var m = part("noHeader");
		assertEquals(true, m.get("liveHidden"));
		assertEquals(true, m.get("shown"));
		assertEquals(true, m.get("beforeNav"));
		assertEquals(true, m.get("noChip"));
	}

	@Test void a10_headerWithoutActions_createsOne() {
		assertEquals(true, part("createdActions").get("under"));
	}

	@Test void a11_disabled_createsNothing() {
		var m = part("disabled");
		assertEquals(true, m.get("chip"));
		assertEquals(true, m.get("strip"));
		assertEquals(true, m.get("stale"));
	}
}
