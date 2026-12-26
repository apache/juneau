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

/** Node behavioral checks of the pure column layout logic: frozen offsets, width clamps and the responsive plan. */
class ViewsJs_ColayoutPure_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("colayout-pure.cjs", ViewsMixin.COLAYOUT_JS_RESOURCE);
		assumeTrue(r != null, "node (or colayout-pure.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_offsetsAreRunningTotals() {
		assertBean(report(), "a1_offsets", "[0,30,130,0,30,0,0]");
	}

	@Test void a02_effectiveFrozenShrinksWithTheRegion() {
		assertBean(report(), "a2_effectiveFrozen", "[3,2,2,1,1,3,0]");
		assertBean(report(), "a3_effectiveFrozenCap8", "8");
	}

	@Test void b01_clampAndAutoFit() {
		assertBean(report(), "b1_clamp", "[48,300,120,48,900,60]");
		assertBean(report(), "b2_clampMaxBelowMin", "80");
		assertBean(report(), "b3_autoFit", "[200,600,300,48,48]");
	}

	@Test void b02_keyboardResizeIsLogical() {
		assertBean(report(), "b4_keyboard", "[108,92,132,108,60,48,<null>]");
	}

	@Test void c01_priorityDefaults() {
		assertBean(report(), "c1_priorities", "1,2,7,4");
	}

	@Test void c02_foldOrderIsPriorityThenLaterColumn() {
		assertBean(report(), "c2_fits", "");
		assertBean(report(), "c3_foldsByPriorityThenLater", "[c,b+c,a+b+c,a+b+c]");
	}

	@Test void c03_protectedColumnsNeverFold() {
		assertBean(report(), "c4_neverFirstNeverPriority1", "a+b+c");
		assertBean(report(), "c5_frozenKeepsColumn", "c");
		assertBean(report(), "c6_reserved", "b+c");
	}

	@Test void c04_hysteresisKeepsAColumnFoldedUntilThereIsRoom() {
		assertBean(report(), "c7_hysteresis", "[c,,b+c,b+c]");
		assertBean(report(), "c8_previousIneligibleDropped", "");
		assertBean(report(), "c9_unknownRegion", "");
		assertBean(report(), "c10_stableRepeat,c11_noMutation,d1_frozenApi", "true,true,true");
	}
}
