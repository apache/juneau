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

/** Node behavioral checks for the {@code edit} renderer and the inline cell editor it drives. */
class ViewsJs_InlineEdit_Test extends TestBase {

	private static Map<?,?> report;

	private static Map<?,?> report() {
		if (report == null)
			report = NodeHarness.report("edit-renderer.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(report != null, "node (or edit-renderer.cjs) not available - behavioral layer skipped");
		return report;
	}

	private static Map<?,?> map(String key) {
		return (Map<?,?>)report().get(key);
	}

	@Test void a01_rendererMarkupIsEscapedAndCarriesTheWiring() {
		assertEquals(Boolean.TRUE, report().get("registered"));
		for (var e : map("markup").entrySet())
			assertEquals(Boolean.TRUE, e.getValue(), () -> "markup." + e.getKey());
		assertEquals(Boolean.TRUE, report().get("noActionPlain"));
		assertEquals(Boolean.TRUE, report().get("specialActionEscaped"));
		assertEquals(Boolean.TRUE, report().get("wrapClass"));
	}

	@Test void b01_visibleWhenHidesTheMissingActionAndTheFailingRow() {
		assertEquals(Boolean.TRUE, report().get("unknownActionHides"));
		assertEquals(Boolean.TRUE, report().get("visibleWhenHides"));
	}

	@Test void b02_enabledWhenDisablesWithTheReasonAndNeverOpens() {
		var d = map("enabledWhenDisables");
		assertEquals(Boolean.TRUE, d.get("disabled"));
		assertEquals("Closed rows cannot be reassigned", d.get("title"));
		assertEquals(Boolean.TRUE, report().get("disabledNoEditor"));
	}

	@Test void c01_enterCommitsTheEditedColumnThroughTheAction() {
		assertEquals(Boolean.TRUE, report().get("opened"));
		assertEquals("old", report().get("prefill"));
		var c = map("commit");
		assertEquals(1, ((Number)c.get("fetches")).intValue());
		assertEquals("/x/7", c.get("url"));
		assertEquals("assign", c.get("action"));
		assertEquals("7", c.get("targetId"));
		assertEquals(Map.of("owner", "new"), c.get("fields"));
		assertEquals(Boolean.TRUE, report().get("closedAfterSuccess"));
		assertEquals("new", report().get("shownValue"));
		assertEquals(1, ((Number)report().get("reloadedAfterSuccess")).intValue());
	}

	@Test void c02_escapeAndUnchangedValueSendNothing() {
		var e = map("escape");
		assertEquals(0, ((Number)e.get("fetches")).intValue());
		assertEquals(Boolean.TRUE, e.get("closed"));
		assertEquals("old", e.get("restored"));
		assertEquals(Boolean.TRUE, e.get("pencilBack"));
		var u = map("unchanged");
		assertEquals(0, ((Number)u.get("fetches")).intValue());
		assertEquals(Boolean.TRUE, u.get("closed"));
	}

	@Test void c03_blurCommits() {
		var b = map("blurCommit");
		assertEquals(1, ((Number)b.get("fetches")).intValue());
		assertEquals(Map.of("owner", "blurred"), b.get("fields"));
	}

	@Test void c04_commitOnAConfirmActionNeverPrompts() {
		var n = map("confirmActionNoPrompt");
		assertEquals(0, ((Number)n.get("enterDialogs")).intValue(), "Enter must not open a confirm dialog");
		assertEquals(0, ((Number)n.get("blurDialogs")).intValue(), "blur must not open a confirm dialog");
		assertEquals(0, ((Number)n.get("afterDialogs")).intValue());
		assertEquals(2, ((Number)n.get("fetches")).intValue());
		assertEquals(List.of(Map.of("owner", "enter-new"), Map.of("owner", "blur-new")), n.get("fields"));
	}

	@Test void d01_failureKeepsTheEditorOpenWithTheErrorInline() {
		var f = map("failure");
		assertEquals(Boolean.TRUE, f.get("stillOpen"));
		assertEquals("Not allowed", f.get("error"));
		assertEquals(Boolean.TRUE, f.get("errorVisible"));
		assertEquals("alert", f.get("role"));
		assertEquals(Boolean.TRUE, f.get("enabled"));
		assertEquals(0, ((Number)f.get("reloads")).intValue());
		assertEquals(1, ((Number)report().get("failureBlurNoResubmit")).intValue(), "blur after a failure must not resubmit");
	}

	@Test void d02_transportRefusalAlsoSurfacesInline() {
		var r = map("refusal");
		assertEquals(Boolean.TRUE, r.get("stillOpen"));
		assertEquals(Boolean.TRUE, r.get("hasMessage"));
	}

	@Test void d03_aSaveStepThatThrowsKeepsTheEditorOpenWithTheReason() {
		var t = map("saveThrows");
		assertEquals(Boolean.TRUE, t.get("stillOpen"));
		assertEquals("redraw broke", t.get("error"));
		assertEquals(Boolean.TRUE, t.get("errorVisible"));
		assertEquals(Boolean.TRUE, t.get("enabled"));
	}

	@Test void d04_aReasonlessRejectionShowsTheGenericMessage() {
		var t = map("saveThrowsNoReason");
		assertEquals(Boolean.TRUE, t.get("stillOpen"));
		assertEquals("The change could not be saved.", t.get("error"));
		assertEquals(Boolean.TRUE, t.get("errorVisible"));
	}

	@Test void e01_selectInputListsTheOptionsAndPrefills() {
		var s = map("select");
		assertEquals("SELECT", s.get("tag"));
		assertEquals(List.of("x", "y", "z"), s.get("options"));
		assertEquals("y", s.get("value"));
	}

	@Test void e02_aNestedTablesPencilIsNotTheParentsToHandle() {
		assertEquals(Boolean.TRUE, report().get("nestedIgnored"));
	}

	@Test void f01_aSavedEditsMessageShowsAsAStatusToastWhenThereIsNoDetailPanel() {
		var m = map("messageNoPanel");
		assertEquals(Boolean.TRUE, m.get("closed"));
		assertEquals(List.of(Map.of("role", "status", "text", "Staged 'Rex'")), m.get("toasts"));
	}

	@Test void f02_aSavedEditsMessageStaysInTheDetailPanelWhenThereIsOne() {
		var m = map("messageWithPanel");
		assertEquals("Staged 'Rex'", m.get("panelText"));
		assertEquals(List.of(), m.get("toasts"));
	}

	@Test void f03_aSavedEditWithNoMessageShowsNoToast() {
		assertEquals(0, ((Number)report().get("noMessageNoToast")).intValue());
	}

	@Test void g01_selectOptionsCanBeValueLabelPairs() {
		var p = map("pairs");
		assertEquals(List.of("a", "b", "c"), p.get("values"));
		assertEquals(List.of("Alpha", "Beta", "c"), p.get("labels"));
		assertEquals("b", p.get("value"));
		var c = map("pairsCommit");
		assertEquals(Map.of("owner", "a"), c.get("fields"), "the value is sent, not the label");
		assertEquals("Alpha", c.get("shown"), "the cell shows the label of the chosen option");
	}

	@Test void g02_aRowsOwnOptionsWinOverTheSharedList() {
		var r = map("rowOptions");
		assertEquals(List.of("LEAD", "QUALIFIED", "PROPOSAL"), r.get("values"), "the current value stays selectable");
		assertEquals("LEAD", r.get("value"));
	}

	@Test void g03_aRowWithNoChoicesHidesThePencil() {
		assertEquals(Boolean.TRUE, report().get("emptyRowOptionsHides"));
		assertEquals(Boolean.TRUE, report().get("emptyRowOptionsNoEditor"));
		assertEquals(Boolean.TRUE, report().get("missingRowFieldFallsBack"));
	}

	@Test void g04_aRefusedSelectEditStaysInline() {
		var r = map("selectRefused");
		assertEquals(Boolean.TRUE, r.get("stillOpen"));
		assertEquals("Only a manager may reassign", r.get("error"));
	}

	@Test void g05_theRendererShowsTheLabelAndNamesTheRowOptionsField() {
		assertEquals(Boolean.TRUE, report().get("pairLabelShown"));
		assertEquals(Boolean.TRUE, report().get("pairValueNotShown"));
		assertEquals(Boolean.TRUE, report().get("optionsFieldAttr"));
	}
}
