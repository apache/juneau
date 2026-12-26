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

import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Node behavioral checks of the keyboard grid's DOM binding: ARIA roles and counts, the roving tab stop, cursor
 * identity across redraws, key handling, selection ranges, cell mode, paging, the search shortcut and the opt-out.
 */
class ViewsJs_GridDom_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("grid-dom.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.GRID_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or grid-dom.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_rolesAndCounts() {
		var r = report();
		assertBean(r, "a1_table", "[grid,4,3,true]");
		assertBean(r, "a1_rows", "[row,row,4]");
		assertBean(r, "a1_cells", "[columnheader,gridcell]");
		assertBean(r, "a1_noSelection", "<null>");
	}

	@Test void a02_singleTabStop() {
		var r = report();
		assertBean(r, "a2_cellTabs", "-1,-1,-1,0,-1,-1,-1,-1,-1,-1,-1,-1");
		assertBean(r, "a2_linkTab,a2_checkboxTab,a2_headerCheckboxTab", "-1,-1,-1");
		assertBean(r, "a2_scrollRegionTab,a2_scrollRegionLabel", "<null>,true");
	}

	@Test void a03_arrowsMoveTheRovingCursor() {
		var r = report();
		assertBean(r, "a3_afterDown,a3_focused,a3_afterRight,a3_tabs", "r2/__select,true,r2/name,-1,-1");
		assertBean(r, "a3_altIgnored,a3_unhandledNotPrevented", "true,true");
	}

	@Test void a04_cursorFollowsRowIdentityAcrossRedraws() {
		var r = report();
		assertBean(r, "a4_before,a4_after,a4_stampedOnNewNode", "r3/name,r3/name,0/-1");
		assertBean(r, "a4_rowGone,a4_rowGoneTab", "x1/name,-1");
	}

	@Test void a05_focusSurvivesRedrawOnlyWhenTheTableHadIt() {
		var r = report();
		assertBean(r, "a5_refocused,a5_notStolen", "true,true");
	}

	@Test void a06_busyRowcountAndRowindex() {
		var r = report();
		assertBean(r, "a6_busy,a6_cleared,a6_rowcount,a6_rowindex,a6_unknown", "true,<null>,41,12,14,-1");
	}

	@Test void a07_spaceTogglesSelectionAndMirrorsAriaSelected() {
		var r = report();
		assertBean(r, "a7_prevented,a7_checked,a7_events,a7_ariaSelected,a7_toggledOff,a7_noSelectionIgnored",
			"true,true,true,true,false,false,true");
	}

	@Test void a08_shiftArrowGrowsAndShrinksTheRange() {
		var r = report();
		assertBean(r, "a8_afterOne,a8_afterTwo,a8_shrunk,a8_stopsAtEdge", "110,111,110,111");
	}

	@Test void a09_enterRunsThePrimaryAction() {
		var r = report();
		assertBean(r, "a9_sortClicks,a9_selectEnter,a9_controlOpened,a9_selectAll", "false,true,true,1,true");
	}

	@Test void a10_cellModeCyclesSeveralControls() {
		var r = report();
		assertBean(r, "a10_f2,a10_tabCycles,a10_tabWraps,a10_escape,a10_loneControlTabIsNative", "true,true,true,true,true");
	}

	@Test void a11_homeEndAndPaging() {
		var r = report();
		assertBean(r, "a11_end,a11_home,a11_ctrlEnd", "r1/status,r1/__select,r3/status");
		assertBean(r, "a11_page,a11_pageCursor,a11_pageFocus,a11_announced,a11_pageFloor", "1,r1/status,true,Page 2 of 3,0");
		assertBean(r, "a11_singlePageIgnored", "true");
	}

	@Test void a12_slashFocusesSearchAndTextEntryIsLeftAlone() {
		var r = report();
		assertBean(r, "a12_noSearchIgnored,a12_focused,a12_textEntryUntouched", "true,true,true");
	}

	@Test void a13_optOutLeavesMarkupAndTabOrderUnchanged() {
		var r = report();
		assertBean(r, "a13_on,a13_role,a13_cellTab,a13_linkTab,a13_scrollTab,a13_keyIgnored", "false,<null>,<null>,<null>,0,true");
	}

	@Test void a14_wantedHonoursOptOut() {
		var r = report();
		assertBean(r, "a14_wantedWithGrid,a14_wantedOptOut", "true,false");
	}

	@Test void a15_hiddenColumnsAreCountedInColcount() {
		assertBean(report(), "a15_colcount", "4");
	}

	@Test void a16_gridLeavesAriaSortAlone() {
		assertBean(report(), "a16_ariaSortSurvives", "ascending");
	}

	@Test void a17_roleButtonIsAControlAndTabIsTrappedOnlyInCellMode() {
		var r = report();
		assertBean(r, "a17_roleButtonFocused,a17_tabNativeOutsideCellMode", "true,true");
	}

	@Test void a18_spaceOnASortableHeaderSorts() {
		var r = report();
		assertBean(r, "a18_spaceSorts", "false,true/true");
	}

	@Test void a19_shiftClickOnARowCheckboxSelectsTheRange() {
		var r = report();
		assertBean(r, "a19_range", "111");
	}

	@Test void a20_editActionIsScopedToItsCell() {
		var r = report();
		assertBean(r, "a20_otherCellHasNoEdit", "true");
	}

	@Test void a21_emptyBodyCursorMovesToTheFirstRowWhenDataArrives() {
		var r = report();
		assertBean(r, "a21_emptyThenData", "null/__select|n1/__select");
	}

	@Test void a22_busyStaysUntilEveryRequestHasFinished() {
		var r = report();
		assertBean(r, "a22_busy", "true/null");
	}

	@Test void a23_groupHeaderRowsAreNavigable() {
		var r = report();
		assertBean(r, "a23_onGroup,a23_enter,a23_buttonTab,a23_rowindex", "g0:k/__select,1/true,-1,,3");
		assertBean(r, "a23_afterGroup", "r2/__select");
	}
}
