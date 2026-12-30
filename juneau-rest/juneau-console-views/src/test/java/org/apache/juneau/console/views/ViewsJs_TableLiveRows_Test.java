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

/**
 * The {@code rows} card role on a datatables card: frame validation, 500 ms batching, in-place patches, removed-row
 * ghosts, the pending banner, the fetch cut-off, the gap reload and deferral while a row is busy.
 * Runs {@code table-live-rows.cjs} through {@link BusHarness}.
 */
class ViewsJs_TableLiveRows_Test extends TestBase {

	static Map<String,Object> report;

	@BeforeAll static void runHarness() {
		report = BusHarness.run("table-live-rows.cjs",
			ViewsMixin.BUS_JS_RESOURCE, ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE, ViewsMixin.RIBBON_JS_RESOURCE, ViewsMixin.SEARCH_JS_RESOURCE);
	}

	@BeforeEach void needsNode() {
		assumeTrue(report != null, "node not on PATH");
		assertNull(report.get("crash"), () -> "harness crashed: " + report.get("crash"));
		assertEquals(true, report.get("hasRowsRole"), "NS.tableBus.rowsRole is not exported");
	}

	@SuppressWarnings("unchecked")
	private static Map<String,Object> m(String key) {
		return (Map<String,Object>)report.get(key);
	}

	private static final String N1 = "{\"id\":\"1\",\"name\":\"n1\"}";

	@Test void a01_badOpIsE130() {
		assertEquals(List.of("[juneau-views] E-JS-130: row frame has an unknown op, schemaVersion or key: {\"schemaVersion\":1,\"op\":\"zap\",\"key\":\"1\"}"), m("badOp").get("errors"));
		assertEquals(N1, m("badOp").get("data"));
		assertEquals(0, m("badOp").get("invalidates"));
	}

	@Test void a02_badVersionIsE130() {
		var e = (List<?>)m("badVersion").get("errors");
		assertEquals(1, e.size());
		assertTrue(e.get(0).toString().startsWith("[juneau-views] E-JS-130:"), e::toString);
		assertEquals(N1, m("badVersion").get("data"));
	}

	@Test void a03_keyMismatchIsE131() {
		assertEquals(List.of("[juneau-views] E-JS-131: row frame key '1' does not match row.id"), m("keyMismatch").get("errors"));
		assertEquals(N1, m("keyMismatch").get("data"));
	}

	@Test void a04_nullPayloadIgnored() {
		assertEquals(List.of(), m("nullIgnored").get("errors"));
		assertEquals(0, m("nullIgnored").get("invalidates"));
	}

	@Test void a05_batchLastWinsAfterWindow() {
		var b = m("batch");
		assertEquals(N1, b.get("early"));
		assertEquals("{\"id\":\"1\",\"name\":\"third\"}", b.get("row1"));
		assertEquals("{\"id\":\"2\",\"name\":\"two\"}", b.get("row2"));
		assertEquals(2, b.get("invalidates"));
		assertEquals("[false]", b.get("draws"));
	}

	@Test void a06_highlightLastsTwoAndAHalfSeconds() {
		var h = m("highlight");
		assertEquals(true, h.get("on"));
		assertEquals(true, h.get("stillOn"));
		assertEquals(true, h.get("off"));
		assertEquals(true, report.get("highlightRestart"));
		assertEquals(true, report.get("highlightRestartEnd"));
	}

	@Test void a06b_omittedFieldsKeepPreviousValues() {
		assertEquals("{\"id\":\"1\",\"name\":\"merged\",\"canEdit\":true}", report.get("mergeOnScreen"));
		assertEquals("{\"id\":\"7\",\"name\":\"held2\",\"canEdit\":true}", report.get("mergeHeld"));
	}

	@Test void a07_serverModePatchesWithoutRedraw() {
		var s = m("serverPatch");
		assertEquals("{\"id\":\"1\",\"name\":\"srv\"}", s.get("data"));
		assertEquals(1, s.get("invalidates"));
		assertEquals(0, s.get("draws"));
		assertEquals(0, s.get("reloads"));
	}

	@Test void a08_ghostRemove() {
		var g = m("ghost");
		assertEquals(true, g.get("cls"));
		assertEquals(true, g.get("disabled"));
		assertEquals("true", g.get("ariaDisabled"));
		assertEquals("removed", g.get("label"));
		assertEquals("juneau-sr-only juneau-row-removed-label", g.get("labelClass"));
		assertEquals("[\"2\"]", g.get("selected"));
		assertEquals(0, g.get("invalidates"));
	}

	@Test void a08b_removedRowLeavesOtherSelectionsAlone() {
		var k = m("selectionKept");
		assertEquals("[\"2\",\"9\"]", k.get("selected"));
		assertEquals("[\"2\",\"9\"]", k.get("snapshotKeys"));
		assertEquals("two-new", k.get("snap2"));
		assertEquals("nine-new", k.get("snap9"));
		var r = m("selectionOffPageRemove");
		assertEquals("[\"2\"]", r.get("selected"));
		assertEquals("[\"2\"]", r.get("snapshotKeys"));
	}

	@Test void a08c_nestedTableGhostDoesNotHideParentRow() {
		assertEquals("[\"1\",\"2\",\"3\",\"9\"]", report.get("nestedGhost"));
	}

	@Test void a09_upsertUnGhosts() {
		var u = m("unGhost");
		assertEquals(false, u.get("cls"));
		assertEquals(false, u.get("disabled"));
		assertNull(u.get("ariaDisabled"));
		assertEquals(false, u.get("label"));
		assertEquals("{\"id\":\"1\",\"name\":\"back\"}", u.get("data"));
	}

	@Test void a10_offscreenRemoveIgnored() {
		assertEquals(true, m("offscreenRemove").get("banner"));
		assertEquals(0, m("offscreenRemove").get("invalidates"));
	}

	@Test void a11_noRowIdFieldIsQuietNoOp() {
		assertEquals(List.of(), m("noRowId").get("errors"));
		assertEquals(N1, m("noRowId").get("data"));
	}

	@Test void a12_announcements() {
		assertEquals("1 row updated", report.get("announceOne"));
		assertEquals("2 rows updated", report.get("announceTwo"));
		assertEquals("2 rows removed", report.get("announceRemoved"));
		assertEquals("1 row removed", report.get("ghostAnnounce"));
	}

	@Test void b01_serverBanner() {
		var b = m("serverBanner");
		assertEquals("2 rows changed, Show", b.get("text"));
		assertEquals("status", b.get("role"));
		assertEquals("BUTTON", b.get("button"));
		assertEquals("Show", b.get("buttonText"));
	}

	@Test void b02_offPageKeyIsPendingAndCoalesces() {
		assertEquals("3 rows changed, Show", report.get("pendingOffPage"));
		assertEquals("3 rows changed, Show", report.get("pendingCoalesce"));
	}

	@Test void b03_removeCancelsPending() {
		assertEquals("2 rows changed, Show", report.get("removeCancelsPending"));
	}

	@Test void b04_showReloadsServerTableFromPageOne() {
		var s = m("showServer");
		assertEquals("[null]", s.get("reloads"));
		assertEquals(true, s.get("banner"));
		assertEquals(0, s.get("pending"));
		assertEquals(true, s.get("focusInTable"));
	}

	@Test void b05_clientBannerAndShowFoldInMemory() {
		var b = m("clientBanner");
		assertEquals("3 new rows Show", b.get("text"));
		var s = m("showClient");
		assertEquals(2, s.get("adds"));
		assertEquals(1, s.get("invalidates"));
		assertEquals(0, s.get("reloads"));
		assertEquals(1, s.get("draws"));
		assertEquals("{\"id\":\"9\",\"name\":\"nineNew\"}", s.get("row9"));
		assertEquals(6, s.get("storeSize"));
		assertEquals(true, s.get("banner"));
	}

	@Test void b06_fetchCutoffDropsOlderPending() {
		assertEquals("[\"71\"]", m("fetchCutoff").get("keys"));
		assertEquals("1 row changed, Show", m("fetchCutoff").get("banner"));
		assertEquals("[\"71\"]", report.get("fetchFailed"));
	}

	@Test void b07_gapReloadHoldsPositionAndClearsPending() {
		var g = m("gapReload");
		assertEquals("[false]", g.get("reloads"));
		assertEquals(0, g.get("pending"));
		assertEquals(true, g.get("banner"));
	}

	@Test void b08_gapReloadOnACachedTableCatchesUpBeforeReloading() {
		var g = m("gapReloadCached");
		assertEquals("[\"sync:true\"]", g.get("sync"));
		assertEquals(0, g.get("reloadsBeforeSync"));
		assertEquals(1, g.get("reloadsAfterSync"));
		assertEquals(0, g.get("pending"));
		assertEquals(1, report.get("gapReloadCachedFailed"));
		assertEquals(1, report.get("gapReloadCachedSync"));
	}

	@Test void c01_editingRowIsDeferredThenApplied() {
		var d = m("deferEditing");
		assertEquals(N1, d.get("row1"));
		assertEquals("{\"id\":\"2\",\"name\":\"other\"}", d.get("row2"));
		assertEquals("{\"id\":\"1\",\"name\":\"while-editing\"}", report.get("deferEditingApplied"));
	}

	@Test void c02_inFlightRowIsDeferredUntilNextDraw() {
		assertEquals("{\"id\":\"2\",\"name\":\"n2\"}", report.get("deferInFlight"));
		assertEquals("{\"id\":\"2\",\"name\":\"a\"}", report.get("deferInFlightApplied"));
	}

	@Test void c03_deferredKeepsLastFrame() {
		var d = m("deferLastWins");
		assertEquals("{\"id\":\"1\",\"name\":\"v2\"}", d.get("data"));
		assertEquals(1, d.get("invalidates"));
	}

	@Test void c04_removeDuringEditGhostsAfter() {
		assertEquals(false, report.get("deferRemoveDuring"));
		assertEquals(true, report.get("deferRemoveAfter"));
	}

	@Test void z01_noUnexpectedErrors() {
		assertEquals(List.of(), report.get("errors"));
	}
}
