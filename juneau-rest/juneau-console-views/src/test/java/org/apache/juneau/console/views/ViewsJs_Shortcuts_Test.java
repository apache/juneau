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

import org.junit.jupiter.api.*;

/** Node behavioral checks for {@code JuneauViews.shortcuts} (the keyboard shortcut registry). */
class ViewsJs_Shortcuts_Test {

	private static Map<?,?> r() {
		var r = NodeHarness.report("shortcuts.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or shortcuts.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Object o(String k) { return r().get(k); }
	private static void yes(String...keys) { for (var k : keys) assertEquals(true, r().get(k), k); }
	private static void no(String...keys) { for (var k : keys) assertEquals(false, r().get(k), k); }

	@Test void a01_keySpecsNormalize() {
		var a = new ArrayList<>(Arrays.asList("ctrl+k", "ctrl+k", "ctrl+shift+p", "/", "?", "?", "escape", "ctrl++", " ", "alt+shift+a", "meta+k"));
		a.add(null);
		a.add(null);
		a.add(null);
		a.add(null);
		assertEquals(a, o("normKey"));
		assertEquals(List.of("meta+k", "ctrl+k"), o("normMac"));
		assertEquals(Arrays.asList("ctrl+shift+k", "?", "escape", null), o("eventKey"));
	}

	@Test void b01_matchRunsAndPreventsDefault() {
		yes("matchCtrlK", "matchSlash", "matchEventPassed");
		no("noMatchPlainK", "noMatchMetaOnWindows");
		assertEquals(2, ((Number)o("ranAfterMisses")).intValue());
	}

	@Test void b02_modMapsToMetaOnMac() {
		yes("macMeta");
		no("macCtrl");
		assertEquals(1, ((Number)o("macRan")).intValue());
	}

	@Test void b03_runReturningFalseLeavesEventUnhandled() {
		no("falseUnhandled");
	}

	@Test void c01_alreadyHandledCompositionAndRepeatAreSkipped() {
		yes("preHandledSkipped", "composingSkipped", "repeatSkipped");
	}

	@Test void c02_textEntryTargets() {
		no("inputBare", "inputModNotAllowed", "inputBareOptInStillSkipped", "textareaBare", "selectBare", "editableBare");
		yes("inputModAllowed", "divBare");
	}

	@Test void c03_modalLayers() {
		no("layerBlocks");
		yes("layerGone", "layerAllows", "paletteLayerDoesNotBlock", "popoverDoesNotBlock");
	}

	@Test void c04_whenGate() {
		no("whenFalse");
		yes("whenTrue");
	}

	@Test void d01_conflictIsRefusedWithOneWarning() {
		yes("conflictFirstOk", "conflictSecondRefused", "conflictWarnNames", "refusedEntryDidNotRegisterOtherKeys");
		assertEquals(1, ((Number)o("conflictWarnCount")).intValue());
		assertEquals(List.of("one"), o("conflictListIds"));
	}

	@Test void d02_replaceByIdAndThrowingRun() {
		assertEquals("one2", o("replaceById"));
		yes("replaceOldKeyGone", "throwingRunStillPrevents", "throwingRunWarned");
		assertEquals(List.of(true, false), o("unregister"));
	}

	@Test void e01_listShapeAndCopy() {
		assertEquals(List.of(Map.of("id", "l", "keys", List.of("mod+k", "/"), "descriptionKey", "juneau.palette.open")), o("list"));
		yes("listIsCopy");
	}

	@Test void e02_invalidRegistrationThrows() {
		assertEquals(List.of("E-JS-138", "E-JS-138", "E-JS-138", "E-JS-138", "E-JS-138"), o("invalid"));
	}

	@Test void e03_namespaceIsFrozenAndBoundOnce() {
		yes("frozen");
		// The palette registers its own shortcuts at load, so the single document listener is already bound.
		assertEquals(0, ((Number)o("bindDeltaFirst")).intValue());
		assertEquals(0, ((Number)o("bindDeltaSecond")).intValue());
	}
}
