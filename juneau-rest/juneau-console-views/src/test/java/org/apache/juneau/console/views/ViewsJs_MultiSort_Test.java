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
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Node behavioral checks for multi-column sorting: the additive cycle, the key limit, the Shift keyboard path, the
 * position numerals and {@code aria-sort} on every sorted header, and the sort announcements.
 */
class ViewsJs_MultiSort_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("multi-sort.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or multi-sort.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_additiveCycle() {
		assertBean(report(),
			"a1_plainFirst,a1_addSecond,a1_flipFirstToDesc,a1_removeFirst,a1_soleAscToDesc,a1_soleDescToAsc,a1_plainReplaces,a1_plainDesc,a1_plainClears",
			"1a,1a+0a,1d+0a,0a,0d,0a,2a,2d,");
	}

	@Test void a02_limitRefusesAddButAllowsCycle() {
		assertBean(report(), "a2_refused,a2_unchanged,a2_cycleAllowed,a2_cycled", "false,0a+1a,true,0a+1d");
	}

	@Test void a03_sortKeyLimit() {
		assertBean(report(), "a3_default,a3_valid,a3_badFallsBack,a3_badWarnedOnce", "8,3,8,1");
	}

	@Test void a04_shiftKeyboardReachesClick() {
		assertBean(report(), "a4_shift_0,a4_shift_1,a4_plain", "true,true,false");
	}

	@Test void a05_numeralsAriaSortAndNames() {
		var r = report();
		assertBean(r, "a5_pos1,a5_pos2,a5_unsortedPos,a5_numeral,a5_numeralHidden,a5_singleNoNumeral,a5_limitOneNoHint",
			"1/2,2/2,<null>,1,true,true,<null>");
		assertEquals(List.of("ascending", "descending"), ((List<?>)r.get("a5_ariaSort")).subList(0, 2));
		assertNull(((List<?>)r.get("a5_ariaSort")).get(2));
		assertEquals("Sort Name, descending, position 2 of 2", r.get("a5_label"));
		assertEquals("Sort Owner", r.get("a5_unsortedLabel"));
		assertEquals("Shift-click to add a secondary sort.", r.get("a5_hint"));
		assertEquals("ascending", ((List<?>)r.get("a5_singleAria")).get(0));
		assertNull(((List<?>)r.get("a5_singleAria")).get(1));
	}

	@Test void a06_announcements() {
		var r = report();
		assertEquals("Sorted by Status ascending, then Name ascending.", r.get("a6_added"));
		assertEquals("Sorted by Status ascending, then Name descending.", r.get("a6_flipped"));
		assertEquals("Sort limit of 2 columns reached.", r.get("a6_limitMsg"));
		assertEquals("0a+1a", r.get("a6_limitUnchanged"));
		assertEquals(true, r.get("a6_limitSwallowed"));
		assertEquals("Sorted by Status ascending, then Name ascending, and 1 hidden column.", r.get("a6_hidden"));
		assertEquals("3/3", r.get("a6_hiddenPos"));
	}

	@Test void a07_limitOneTreatsShiftAsPlain() {
		assertBean(report(), "a7_replaced", "1a");
	}

	@Test void a08_defaultOrderIsClampedToTheKeyLimit() {
		assertBean(report(), "a8_clamped,a8_default", "2,3");
	}
}
