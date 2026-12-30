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
 * Node behavioral checks for the {@code lookup} form input: the combobox paint, the debounce, stale-response
 * handling, the keyboard model, the hidden value, required validation, escaping, and the failure states.
 */
class ViewsJs_FormLookup_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("form-lookup.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or form-lookup.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static void assertAllTrue(Map<?,?> r, String prefix) {
		var seen = 0;
		for (var e : r.entrySet()) {
			if (e.getKey().toString().startsWith(prefix) && e.getValue() instanceof Boolean) {
				seen++;
				assertEquals(true, e.getValue(), e.getKey().toString());
			}
		}
		assertTrue(seen > 0, "no checks found for " + prefix);
	}

	@Test void a01_paint() {
		var r = report();
		assertAllTrue(r, "paint_");
		assertEquals("combobox", r.get("paint_role"));
		assertEquals("list", r.get("paint_autocomplete"));
		assertEquals("listbox", r.get("paint_listRole"));
		assertEquals("Type to search\u2026", r.get("paint_placeholder"));
	}

	@Test void a02_prefill() {
		var r = report();
		assertEquals("42", r.get("prefill_hidden"));
		assertEquals("Acme Pet Supply", r.get("prefill_text"));
		assertEquals("42", r.get("prefill_noLabelShowsValue"));
		assertEquals(true, r.get("prefill_clearShown"));
	}

	@Test void a03_debounceAndRequestUrl() {
		var r = report();
		assertAllTrue(r, "debounce_");
		assertEquals("/console/accounts/lookup?q=acm&limit=20", r.get("debounce_url"));
		assertEquals("/l?kind=a&q=x%20y&limit=20", r.get("url_existingQuery"));
	}

	@Test void a04_results() {
		var r = report();
		assertAllTrue(r, "results_");
		assertEquals(3, ((Number)r.get("results_count")).intValue());
		assertEquals("Acme Pet Supply", r.get("results_firstLabel"));
		assertEquals("Retail, Austin", r.get("results_firstDetail"));
		assertEquals("option", r.get("results_optionRole"));
		assertEquals(true, r.get("malformed_dropped"));
	}

	@Test void a05_keyboardModel() {
		var r = report();
		assertAllTrue(r, "kb_");
		assertEquals(true, r.get("tab_noChange"));
		assertEquals(true, r.get("enter_noActive"));
	}

	@Test void a06_pickAndHiddenValue() {
		var r = report();
		assertEquals("2", r.get("pick_hidden"));
		assertEquals("Acme Feed", r.get("pick_text"));
		assertEquals("2", r.get("pick_collected"));
		assertEquals(true, r.get("pick_closed"));
		assertEquals(true, r.get("pick_clearShown"));
		assertEquals(true, r.get("edit_clearsHidden"));
		assertEquals(true, r.get("edit_clearHidden"));
		assertAllTrue(r, "clear_");
	}

	@Test void a07_staleAndLateResponsesIgnored() {
		var r = report();
		assertAllTrue(r, "stale_");
		assertEquals(true, r.get("late_ignored"));
		assertEquals(true, r.get("empty_noRequest"));
	}

	@Test void a08_hostileLabelsAreText() {
		var r = report();
		assertEquals("<img src=x onerror=alert(1)>", r.get("hostile_labelText"));
		assertEquals(true, r.get("hostile_noElementChildren"));
	}

	@Test void a09_failureEmptyAndSearchingStates() {
		var r = report();
		assertEquals("Search failed. Try again.", r.get("fail_status"));
		assertEquals("Search failed. Try again.", r.get("http500_status"));
		assertEquals("Search failed. Try again.", r.get("badShape_status"));
		assertAllTrue(r, "fail_");
		assertEquals("No matches", r.get("empty_status"));
		assertEquals(true, r.get("empty_listClosed"));
		assertEquals("Searching\u2026", r.get("searching_status"));
		assertEquals(true, r.get("searching_cleared"));
	}

	@Test void a10_unsafeLookupUrlNeverFetches() {
		assertAllTrue(report(), "unsafe_");
	}

	@Test void a11_requiredValidationUsesHiddenValue() {
		var r = report();
		assertAllTrue(r, "required_");
		assertAllTrue(r, "optional_");
	}

	@Test void a12_typeAllowlist() {
		var r = report();
		assertEquals(true, r.get("type_lookupAllowed"));
		assertEquals(true, r.get("type_bogusRejected"));
	}
}
