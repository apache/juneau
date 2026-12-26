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

/** Node behavioral checks of the pure keyboard-grid logic: movement, ranges, key map and primary actions. */
class ViewsJs_GridLogic_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("grid-nextcell.cjs", ViewsMixin.GRID_JS_RESOURCE);
		assumeTrue(r != null, "node (or grid-nextcell.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_arrowsMoveOneCell() {
		assertBean(report(), "a1_arrows", "[2,1,-,1,1,-,1,2,-,1,0,-]");
	}

	@Test void a02_noWrapAtEdges() {
		assertBean(report(), "a2_noWrap", "[0,1,-,3,1,-,1,0,-,1,2,-]");
	}

	@Test void a03_homeEndStayInRow() {
		assertBean(report(), "a3_homeEnd", "[2,0,-,2,2,-]");
	}

	@Test void a04_ctrlHomeEndReachGridCorners() {
		assertBean(report(), "a4_ctrlHomeEnd", "[0,0,-,3,2,-]");
	}

	@Test void a05_pageKeysSignalPageAndLandOnFirstBodyRow() {
		assertBean(report(), "a5_paging", "[1,2,prev,1,1,next]");
		assertBean(report(), "a6_pagingHeaderRows2", "2,1,next");
		assertBean(report(), "a12_defaultHeaderRows", "1,0,next");
	}

	@Test void a06_headerRowIsReachable() {
		assertBean(report(), "a7_headerReachable", "0,2,-");
	}

	@Test void a07_unhandledKeysAndModifiersReturnNull() {
		assertBean(report(), "a8_unhandled", "[<null>,<null>,<null>,<null>,<null>,<null>,<null>]");
	}

	@Test void a08_emptyGridAndClamping() {
		assertBean(report(), "a9_empty", "[0,0,-,<null>]");
		assertBean(report(), "a10_clamps", "3,2,-");
		assertBean(report(), "a11_noBodyRows", "0,1,next");
	}

	@Test void b01_rangeIsInclusiveAndOrdered() {
		assertBean(report(), "b1_range", "[[2,3,4,5],[2,3,4,5],[3]]");
	}

	@Test void c01_keyMapIsFrozenDataWithOverlayFields() {
		assertBean(report(), "c1_keymapIds", "[move,rowEdge,gridEdge,page,primary,sortAdd,cellMode,toggleSelect,extendSelect,search,help,escape]");
		assertBean(report(), "c2_keymapFrozen,c4_keymapShape", "true,true");
		assertBean(report(), "c3_keymapNeeds", "[page:paging,toggleSelect:selection,extendSelect:selection,search:search]");
	}

	@Test void d01_primaryActionRules() {
		assertBean(report(), "d1_header", "[sort,sortAdd,none,selectAll]");
		assertBean(report(), "d2_synthetic", "[detail,select,actions]");
		assertBean(report(), "d3_data", "[control,edit,edit,detail,none,none]");
		assertBean(report(), "d4_ghost", "[none,none]");
		assertBean(report(), "d5_nullSafe", "none");
	}
}
