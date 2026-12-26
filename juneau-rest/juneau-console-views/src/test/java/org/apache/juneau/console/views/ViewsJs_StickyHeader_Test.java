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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Source-shape and Node behavioral checks for the sticky table header: the scroll-region mark, the author override,
 * the scroll-to-top after a page, sort or search change, the scroll padding that follows the header height, and the
 * keyboard stop that now follows vertical overflow too.
 */
class ViewsJs_StickyHeader_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("sticky-header.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or sticky-header.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static String viewsJs() throws IOException {
		try (var in = ViewsMixin.class.getResourceAsStream(ViewsMixin.VIEWS_JS_RESOURCE)) {
			assertNotNull(in, () -> "missing classpath resource: " + ViewsMixin.VIEWS_JS_RESOURCE);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@Test void a01_topLevelStickyByDefault_nestedNot() {
		assertBean(report(), "a1_topSticky,a1_nestedSticky,a1_topHeightProp", "true,<null>,<null>");
	}

	@Test void a02_authorOverride() {
		assertBean(report(),
			"a2_falseRemoves,a2_lengthMark,a2_lengthProp,a2_trueForcesNested,a2_badLengthMark,a2_badLengthProp,a2_badLengthWarned,a2_reapplyClearsProp",
			"<null>,true,60vh,true,true,<null>,true,<null>");
	}

	@Test void a03_keyboardStopFollowsBothAxes() {
		var r = report();
		assertBean(r, "a3_anyLabel", "Table, scrollable");
		assertEquals("0", ((Map<?,?>)r.get("a3_wideOnly")).get("tabindex"));
		assertEquals("Table, horizontally scrollable", ((Map<?,?>)r.get("a3_wideOnly")).get("label"));
		assertEquals("0", ((Map<?,?>)r.get("a3_tallOnly")).get("tabindex"));
		assertEquals("Table, scrollable", ((Map<?,?>)r.get("a3_tallOnly")).get("label"));
		assertEquals("Table, scrollable", ((Map<?,?>)r.get("a3_both")).get("label"));
		assertNull(((Map<?,?>)r.get("a3_neither")).get("tabindex"));
		assertNull(((Map<?,?>)r.get("a3_neither")).get("label"));
	}

	@Test void a04_scrollResetsOnPageOrderSearchOnly() {
		assertBean(report(),
			"a4_unchangedKeeps,a4_reset_page,a4_reset_order,a4_reset_search,a4_drawKeeps,a4_otherTableKeeps,a4_pageHandlerCount,a4_offHasNoHandler",
			"120,0,0,0,120,120,1,true");
	}

	@Test void a05_scrollPaddingFollowsHeaderHeight() {
		assertBean(report(), "a5_initialPadding,a5_observesThead,a5_observesRegion,a5_grownPadding",
			"40px,true,true,64px");
	}

	@Test void a06_catalogKeysLifted() throws Exception {
		var body = viewsJs();
		assertTrue(body.contains("\"stickyHeader\", \"maxSortKeys\""), "VIEW_KEYS must list stickyHeader and maxSortKeys");
	}
}
