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

/** Node behavioral check of the timeline client: paging, filtering, grouping and the body allowlist. */
class ViewsJs_Timeline_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("timeline.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or timeline.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static int n(Map<?,?> r, String key) {
		return ((Number)r.get(key)).intValue();
	}

	@Test void a01_wiring() {
		var r = report();
		assertEquals(true, r.get("kindsHasTimeline"));
		assertEquals(true, r.get("hasPopulateTab"));
		assertEquals(true, r.get("hasApi"));
	}

	@Test void a02_firstPageGroupsByDayAndOffersOlder() {
		var r = report();
		assertEquals("/console/deals/12/activities/timeline?limit=2", r.get("firstUrl"));
		assertEquals(2, n(r, "entriesAfterFirst"));
		assertEquals(1, n(r, "dayGroups"));
		assertEquals(5, n(r, "chipCount"));
		assertEquals(true, r.get("olderVisible"));
		assertEquals(1, n(r, "actionButtons"));
		assertEquals(1, n(r, "overdue"));
	}

	@Test void a03_bodiesGoThroughTheAllowlist() {
		var r = report();
		assertEquals(0, n(r, "scripts"));
		assertEquals(0, n(r, "imgs"));
		assertEquals(0, n(r, "badHrefs"));
		assertEquals(true, r.get("goodLinkRel"));
		assertEquals("<b>Tom</b> <script>x</script>", r.get("firstTitleText"));
	}

	@Test void a04_loadOlderUsesTheCursor() {
		var r = report();
		assertTrue(((String)r.get("olderUrl")).contains("before="), () -> "" + r.get("olderUrl"));
		assertEquals(4, n(r, "entriesAfterOlder"));
		assertEquals(true, r.get("olderHiddenAfter"));
		assertEquals(0, n(r, "compactBodies"));
	}

	@Test void a05_kindFilterReloads() {
		var r = report();
		var url = (String)r.get("filterUrl");
		assertTrue(url.contains("kind=TASK") && !url.contains("before="), () -> url);
		assertEquals(1, n(r, "pressed"));
	}

	@Test void a06_unsafeEndpointIsNotFetched() {
		var r = report();
		assertEquals(false, r.get("badEndpointFetched"));
		assertEquals(true, r.get("badEndpointStatus"));
	}
}
