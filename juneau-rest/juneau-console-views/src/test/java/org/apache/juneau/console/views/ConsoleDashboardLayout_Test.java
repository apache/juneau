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
 * The dashboard layout editor {@code juneau-dashboard-layout.js} without a browser: the pure layout model (restore,
 * reorder, resize, hide, drop slots) and the edit-mode controller driven through a small fake DOM.  Runs when node is
 * on PATH.
 */
class ConsoleDashboardLayout_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("dashboard-layout.cjs", ConsoleChromeMixin.DASHBOARD_LAYOUT_JS_RESOURCE);
		assumeTrue(r != null, "node (or dashboard-layout.cjs) not available - JS layer skipped");
		return r;
	}

	private static Map<?,?> part(String key) {
		var s = (Map<?,?>)report().get(key);
		assertNotNull(s, () -> "section '" + key + "' missing from the harness output");
		assertNull(s.get("crash"), () -> "section '" + key + "' crashed: " + s.get("crash"));
		return s;
	}

	@Test void a01_model_authoredAndBase() {
		var m = part("model");
		var authored = (String)m.get("authored");
		assertTrue(authored.contains("\"id\":\"b\",\"span\":1,\"required\":true"), authored);
		assertTrue(authored.contains("\"version\":2"), authored);
		assertEquals("a,b,c|range,share,q", m.get("base"));
		assertEquals("2,3,1,7,7", m.get("clamp"));
	}

	@Test void a02_model_reorder() {
		var m = part("model");
		assertEquals("c,a,b", m.get("toSlot0"));
		assertEquals("a,c,b", m.get("toSlot1"));
		assertEquals("b,c,a", m.get("toEnd"));
		assertEquals("null", m.get("toSame"));
		assertEquals("null", m.get("toSameEnd"));
		assertEquals("null", m.get("toUnknown"));
		assertEquals("b,a,c", m.get("later"));
		assertEquals("a,c,b", m.get("earlier"));
		assertEquals("null", m.get("firstEarlier"));
		assertEquals("null", m.get("lastLater"));
		assertEquals("b!,c,a", m.get("skipHiddenOnMove"));
		assertEquals("{\"pos\":1,\"count\":2}", m.get("position"));
	}

	@Test void a03_model_hideRestoreResize() {
		var m = part("model");
		assertEquals("a,b,c!", m.get("hide"));
		assertEquals("null", m.get("hideRequired"));
		assertEquals("null", m.get("hideTwice"));
		assertEquals("a,b,c", m.get("restore"));
		assertEquals("null", m.get("restoreVisible"));
		assertEquals("{\"id\":\"b\",\"span\":2,\"hidden\":false}", m.get("wider"));
		assertEquals("3", m.get("widerMax"));
		assertEquals("null", m.get("widerOver"));
		assertEquals("null", m.get("narrowerMin"));
	}

	@Test void a04_model_rail() {
		var m = part("model");
		assertEquals("range,q,share", m.get("railUp"));
		assertEquals("null", m.get("railTop"));
		assertEquals("q,range,share", m.get("railToSlot"));
		assertEquals("share,q,range", m.get("railToEnd"));
		assertEquals("true", m.get("sameTrue"));
		assertEquals("false", m.get("sameFalse"));
	}

	@Test void a05_model_dropSlots() {
		var m = part("model");
		assertEquals(0, m.get("slotLeftHalf"));
		assertEquals(1, m.get("slotRightHalf"));
		assertEquals(1, m.get("slotSecond"));
		assertEquals(2, m.get("slotNextRow"));
		assertEquals(3, m.get("slotEnd"));
		assertEquals(0, m.get("slotAbove"));
		assertEquals(0, m.get("vTop"));
		assertEquals(1, m.get("vMid"));
		assertEquals(2, m.get("vEnd"));
	}

	@Test void b01_resolve_fallbacks() {
		var r = part("resolve");
		assertEquals("a,b,c|range,q|false|false", r.get("none"));
		assertEquals("a,b,c|range,q|false|false", r.get("junk"));
		assertEquals("a,b,c|range,q|true|false", r.get("versionMismatch"));
		assertEquals("a,b,c|range,q|false|false", r.get("arrays"));
		assertEquals("a,b,c|range,q|false|false", r.get("missingRail"));
		assertEquals("a,b,c|range,q|false|false", r.get("sameAsAuthoredNotCustomized"));
		assertEquals("a,b,c|range,q|false|false", r.get("newPanelAppended"));
	}

	@Test void b02_resolve_merge() {
		var r = part("resolve");
		assertEquals("c,a!,b|q,range|false|true", r.get("reorder"));
		assertEquals("a,b,c|q,range|false|true", r.get("unknownDropped"));
		assertEquals("a,b,c|q,range|false|true", r.get("dupDropped"));
		assertEquals("b,a,c|range,q|false|true", r.get("requiredForcedVisible"));
		assertEquals("3,1,1", r.get("spanClamped"));
	}

	@Test void c01_apply_restoresOrderSpanAndHidden() {
		var r = part("apply");
		assertEquals("c,a,b", r.get("order"));
		assertEquals("q,range,share", r.get("railOrder"));
		assertEquals("3", r.get("cSpan"));
		assertEquals(0, r.get("noWrite"));
		assertEquals(true, r.get("hidden"));
		assertEquals("false,false", r.get("hiddenOthers"));
	}

	@Test void c02_apply_fallbacksAndCleanup() {
		var r = part("apply");
		assertEquals("a,b,c", r.get("versionOrder"));
		assertEquals("layout", r.get("versionRemoved"));
		assertEquals("a,b,c", r.get("noneOrder"));
		assertEquals("0/0", r.get("noneRemoved"));
		// A saved value that is not an object falls back to the authored layout and is left for the next save to replace.
		assertEquals("", r.get("garbageRemoved"));
		// Only the cells the controller knows are moved; the unknown first cell is left behind them.
		assertEquals("b,c,a", r.get("missingHost"));
	}

	@Test void d01_edit_toggleBannerAndControls() {
		var r = part("edit");
		assertEquals("Edit layout", r.get("toggleText"));
		assertEquals("false", r.get("pressedBefore"));
		assertEquals(0, r.get("overlaysBefore"));
		assertEquals("true", r.get("pressedAfter"));
		assertEquals("Done", r.get("toggleTextEditing"));
		assertEquals(true, r.get("rootEditing"));
		// Three panels and three rail sections each get an overlay group.
		assertEquals(6, r.get("overlays"));
		assertEquals("Editing layout", r.get("bannerHeading"));
		assertEquals(true, r.get("hostInert"));
		assertEquals("false,true", r.get("requiredHasHide"));
		assertEquals("true", r.get("firstEarlierDisabled"));
		assertEquals("Move A earlier, already first", r.get("firstEarlierLabel"));
		assertEquals("true", r.get("lastLaterDisabled"));
		assertEquals("A", r.get("groupLabel"));
	}

	@Test void d02_edit_buttonsMoveResizeAndAnnounce() {
		var r = part("edit");
		assertEquals("b,a,c", r.get("afterLater"));
		assertEquals("A moved to position 2 of 3", r.get("announce"));
		assertEquals("later:a", r.get("focused"));
		assertEquals("2", r.get("spanC"));
		assertEquals("C now spans 2 of 3 columns", r.get("announceWider"));
		assertEquals("true", r.get("widerAtMax"));
		assertEquals("2", r.get("spanAfterNarrower"));
		assertEquals("share,range,q", r.get("railMoved"));
		assertEquals("range moved to position 2 of 3", r.get("railAnnounce"));
	}

	@Test void d03_edit_doneTearsDown() {
		var r = part("edit");
		assertEquals(0, r.get("overlaysAfterDone"));
		assertEquals(false, r.get("hostInertAfter"));
		assertEquals(false, r.get("rootAfterDone"));
	}

	@Test void d04_persist_debouncedAndFlushed() {
		var r = part("persist");
		assertEquals(0, r.get("beforeDebounce"));
		assertEquals(0, r.get("at499"));
		assertEquals(1, r.get("at500"));
		assertTrue(((String)r.get("saved")).contains("\"v\":1"), String.valueOf(r.get("saved")));
		assertEquals(1, r.get("coalesced"));
		assertEquals(2, r.get("flushedOnDone"));
		assertEquals("1/0", r.get("backToAuthoredRemoved"));
		assertEquals(1, r.get("pagehide"));
		assertEquals(1, r.get("visibility"));
	}

	@Test void d05_narrow_disablesWidthAndNotes() {
		var r = part("narrow");
		assertEquals("true", r.get("widerDisabled"));
		assertEquals(true, r.get("note"));
	}

	@Test void e01_hide_trayAndFocus() {
		var r = part("hide");
		assertEquals(true, r.get("trayEmpty"));
		assertEquals(true, r.get("hiddenAttr"));
		assertEquals("C hidden. 1 hidden panel", r.get("announce"));
		assertEquals(true, r.get("trayShown"));
		assertEquals("Restore C", r.get("trayItems"));
		assertEquals("earlier:b", r.get("focusAfterHide"));
		assertEquals("true", r.get("laterOnLastVisible"));
		assertEquals("H3", r.get("focusWhenNoNext"));
	}

	@Test void e02_restore_andSavedHidden() {
		var r = part("hide");
		assertEquals(false, r.get("restored"));
		assertEquals("C restored", r.get("restoreAnnounce"));
		assertEquals(true, r.get("trayAfter"));
		assertEquals("earlier:c", r.get("focusAfterRestore"));
		assertEquals("Restore A", r.get("savedTray"));
		assertEquals(0, r.get("requiredNoRestore"));
	}

	@Test void f01_reset_andUndo() {
		var r = part("reset");
		assertEquals(true, r.get("noteShown"));
		assertEquals("Layout customized", r.get("noteText"));
		assertEquals(true, r.get("noteHiddenWhileEditing"));
		assertEquals("a,b,c", r.get("afterReset"));
		assertEquals("1,undefined", r.get("savedRemoved"));
		assertEquals("false|Layout reset. Undo available", r.get("resetNote"));
		assertEquals("c,a,b", r.get("afterUndo"));
		assertEquals("1,yes", r.get("undoSaved"));
		assertEquals(true, r.get("noteAfterUndoHidden"));
	}

	@Test void f02_undo_droppedAndIndicator() {
		var r = part("reset");
		assertEquals(true, r.get("undoDroppedByEdit"));
		assertEquals(true, r.get("undoDroppedByDone"));
		assertEquals("a,b,c,true", r.get("headerReset"));
		assertEquals(true, r.get("noteHiddenAtStart"));
		assertEquals(false, r.get("noteAfterEdit"));
	}

	@Test void g01_storage_probeAndNote() {
		var r = part("storage");
		assertEquals(true, r.get("workingNote"));
		assertEquals("", r.get("probeCleaned"));
		assertEquals(false, r.get("brokenNote"));
		assertEquals("Layout won't be saved in this browser.", r.get("brokenText"));
		assertEquals("b,a,c", r.get("stillEdits"));
	}

	@Test void h01_dnd_gripArmsAndDropReorders() {
		var r = part("dnd");
		assertEquals(false, r.get("notDraggableAtRest"));
		assertEquals("true", r.get("draggableWhilePressed"));
		assertEquals(false, r.get("draggableAfterUp"));
		assertEquals(true, r.get("refusedWithoutGrip"));
		assertEquals("c", r.get("payload"));
		assertEquals("move", r.get("effect"));
		assertEquals(true, r.get("draggingClass"));
		assertEquals(true, r.get("overAccepted"));
		assertEquals(true, r.get("marker"));
		assertEquals(true, r.get("dropHandled"));
		assertEquals("c,a,b", r.get("afterDrop"));
		assertEquals("C moved to position 1 of 3", r.get("dropAnnounce"));
		assertEquals(true, r.get("markerGone"));
		assertEquals(true, r.get("draggingGone"));
		assertEquals("[\"c\",\"a\",\"b\"]", r.get("saved"));
	}

	@Test void h02_dnd_zonesAndCancel() {
		var r = part("dnd");
		assertEquals(false, r.get("sectionOverGrid"));
		assertEquals(true, r.get("sectionOverRail"));
		assertEquals("share,q,range", r.get("railAfter"));
		assertEquals("range moved to position 3 of 3", r.get("railAnnounce"));
		assertEquals(true, r.get("cancelUnchanged"));
		assertEquals("Move cancelled", r.get("cancelAnnounce"));
		assertEquals(true, r.get("cancelMarkerGone"));
		assertEquals(false, r.get("panelOverRail"));
	}

	@Test void i01_resize_snapsAndCommits() {
		var r = part("resize");
		assertEquals("2", r.get("startSpan"));
		assertEquals("3", r.get("previewWider"));
		assertEquals("1", r.get("previewNarrower"));
		assertEquals("3", r.get("previewClamped"));
		assertEquals("3", r.get("committed"));
		assertEquals("A now spans 3 of 3 columns", r.get("announce"));
		assertEquals(3, r.get("saved"));
	}

	@Test void i02_resize_cancelNoopAndNarrow() {
		var r = part("resize");
		assertEquals("3", r.get("afterEsc"));
		assertEquals("Resize cancelled", r.get("escAnnounce"));
		assertEquals("3", r.get("stillAfterUp"));
		assertEquals(true, r.get("noopNoSave"));
		assertEquals("3", r.get("narrowIgnored"));
	}

	@Test void a04_model_mountedPredicate() {
		var m = part("model");
		assertEquals("{\"pos\":1,\"count\":2}", m.get("mountedPosition"));
		assertEquals("a,c,b", m.get("mountedSlot0"));   // slot 0 is before the first mounted panel (b is mounted, a is not)
		assertEquals("a,c,b", m.get("mountedMove"));
		assertEquals("null", m.get("mountedFirstEarlier"));
		assertEquals("share,q,range", m.get("mountedRail"));
	}

	@Test void j01_noRail_attachesFully() {
		var r = part("noRail");
		assertEquals("true", r.get("editing"));
		assertEquals("c,a,b", r.get("drop"));
		assertEquals(true, r.get("dragCleared"));
		assertEquals("3", r.get("resize"));
		assertEquals(0, r.get("beforeFlush"));
		assertEquals(1, r.get("afterFlush"));
	}

	@Test void j02_unmountedPanelsAreNotCounted() {
		var r = part("unmounted");
		assertEquals("true", r.get("earlierDisabled"));
		assertEquals("true", r.get("laterDisabledOnLast"));
		assertEquals("b,a,c", r.get("later"));
		assertEquals("A moved to position 2 of 3", r.get("laterAnnounce"));
		assertEquals("c,a,b", r.get("drop"));
		assertEquals("C moved to position 1 of 3", r.get("dropAnnounce"));
		assertEquals("BUTTON:a", r.get("focusAfterHide"));
		assertEquals("true", r.get("railUpDisabled"));
		assertEquals("true", r.get("railDownDisabled"));
		assertEquals("range moved to position 2 of 2", r.get("railAnnounce"));
	}

	@Test void k01_focusAnnouncementsAndDelegation() {
		var r = part("review");
		assertEquals("jc-dash-btn jc-dash-layout-toggle", r.get("toggleClass"));
		assertEquals("H3:jc-dash-edit-title", r.get("focusOnEnter"));
		assertEquals("group", r.get("trayRole"));
		assertEquals("", r.get("liveBeforeTick"));
		assertEquals("A moved to position 2 of 3", r.get("liveAfterTick"));
		assertEquals(true, r.get("sharedLiveUntouched"));
		assertEquals("polite", r.get("liveAria"));
		assertEquals(1, r.get("liveCount"));
		assertEquals(true, r.get("foreignIgnored"));
		assertEquals("false", r.get("unknownIgnored"));
		assertEquals("A", r.get("groupLabel"));
		assertEquals(true, r.get("focusAfterHeaderReset"));
	}

	@Test void k02_widthFollowsContainer() {
		var r = part("review");
		assertEquals("true,true", r.get("narrowOnResize"));
		assertEquals("false", r.get("wideOnResize"));
	}

	@Test void k03_resizeEscapeIsHeardOnTheDocument() {
		var r = part("review");
		assertEquals(true, r.get("edgeDefaultPrevented"));
		assertEquals(1, r.get("keyListenerWhileActive"));
		assertEquals("1", r.get("escSpan"));
		assertEquals("Resize cancelled", r.get("escAnnounce"));
		assertEquals(0, r.get("keyListenerAfter"));
		assertEquals("1", r.get("afterUp"));
		assertEquals(0, r.get("keyListenerAfterUp"));
	}

	@Test void k04_payloadMeasuredInUtf8Bytes() {
		var r = part("review");
		assertEquals("1,2,3,4", r.get("bytes"));
		assertEquals("a,b,c", r.get("oversizeOrder"));
		assertEquals(1, r.get("oversizeRemoved"));
	}

	@Test void k05_throwingStoreNeverEscapes() {
		var r = part("throwing");
		assertEquals(true, r.get("note"));
		assertEquals("b,c,a", r.get("order"));
		assertEquals("a,b,c", r.get("afterReset"));
	}
}
