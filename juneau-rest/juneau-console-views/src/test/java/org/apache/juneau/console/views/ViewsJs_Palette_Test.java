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

/** Node behavioral checks for the pure logic behind {@code JuneauViews.palette}. */
class ViewsJs_Palette_Test {

	private static Map<?,?> r() {
		var r = NodeHarness.report("palette.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or palette.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Object o(String k) { return r().get(k); }

	@Test void a01_namespaceIsFrozenAndListed() {
		assertEquals(true, o("frozen"));
		assertEquals(true, o("hookListed"));
		assertEquals(List.of("close", "open", "registerCommand", "unregisterCommand"), o("api"));
	}

	@Test void b01_rankingOrder() {
		assertEquals(List.of(0, 1, 2, 3, -1, 0), o("rank"));
	}

	@Test void b02_safeHrefs() {
		assertEquals(List.of(true, true, false, false, false, false, false, false, false), o("safe"));
		assertEquals(List.of(true, false), o("safeSlash"));
	}

	@Test void c01_navFlattensWithParentChain() {
		var nav = (List<?>)o("nav");
		assertEquals(2, nav.size());
		assertEquals("Sales", ((Map<?,?>)nav.get(0)).get("subtitle"));
		assertEquals("/deals", ((Map<?,?>)nav.get(0)).get("href"));
		assertEquals("/", ((Map<?,?>)nav.get(1)).get("href"));
	}

	@Test void d01_recentsCapDedupAndKey() {
		assertEquals(8, ((Number)o("recentCount")).intValue());
		assertEquals("/r/5", ((Map<?,?>)o("recentFirst")).get("href"));
		assertEquals(List.of("/r/5", "/r/9", "/r/8", "/r/7", "/r/6", "/r/4", "/r/3", "/r/2"), o("recentHrefs"));
		assertEquals("juneau.palette.recent", o("recentKey"));
		assertEquals("string", o("recentStored"));
		assertEquals(0, ((Number)o("recentCorrupt")).intValue());
	}

	@Test void e01_groupsEmptyQuery() {
		var g = (List<?>)o("groupsEmptyNoRecent");
		assertEquals("goto", ((Map<?,?>)g.get(0)).get("id"));
		assertEquals(3, ((Number)((Map<?,?>)g.get(0)).get("n")).intValue());
		var h = (List<?>)o("groupsEmptyRecent");
		assertEquals("recent", ((Map<?,?>)h.get(0)).get("id"));
		assertEquals(1, h.size());
	}

	@Test void e02_groupsOrderAndLocalFilter() {
		var g = (List<?>)o("groupsQuery");
		assertEquals(List.of("goto", "actions", "rec-accounts", "rec-deals"), g.stream().map(x -> ((Map<?,?>)x).get("id")).toList());
		assertEquals(List.of("Deals", "Reports"), ((Map<?,?>)g.get(0)).get("titles"));
		assertEquals(true, ((Map<?,?>)g.get(2)).get("more"));
		assertEquals(true, ((Map<?,?>)g.get(3)).get("error"));
		var q = (List<?>)o("groupsQueryRecords");
		assertEquals(List.of("goto", "rec-accounts", "rec-deals"), q.stream().map(x -> ((Map<?,?>)x).get("id")).toList());
	}

	@Test void e03_localGroupsCapAtEight() {
		assertEquals(8, ((Number)o("groupsCap")).intValue());
		assertEquals(8, ((Number)o("groupsEmptyCap")).intValue());
	}

	@Test void f01_configFromContract() {
		assertEquals(Map.of("endpoint", "/console/search", "minChars", 3, "limit", 5), o("cfg"));
		assertEquals(Map.of("endpoint", "/s", "minChars", 2, "limit", 5), o("cfgDefaults"));
		assertEquals(Arrays.asList(null, null, null), o("cfgBad"));
		assertEquals("/console/search", ((Map<?,?>)o("cfgFromIsland")).get("endpoint"));
	}

	@Test void f02_recordsUrlEncodesQuery() {
		assertEquals("/console/search?q=a%26b%20c%25'%22&limit=5", o("url"));
		assertEquals("/s?x=1&q=q&limit=2", o("urlWithQuery"));
	}

	@Test void f03_parseKeepsOnlyWellFormedGroupsAndHits() {
		var p = (List<?>)o("parse");
		assertEquals(2, p.size());
		assertEquals(1, ((List<?>)((Map<?,?>)p.get(0)).get("hits")).size());
		assertEquals(true, ((Map<?,?>)p.get(0)).get("more"));
		assertEquals(true, ((Map<?,?>)p.get(1)).get("error"));
		assertEquals(List.of(0, 0), o("parseBad"));
	}

	@Test void g01_shortcutsRegisteredButGatedOnConfig() {
		assertEquals(List.of("palette.open", "palette.open.mod"), o("shortcutsRegistered"));
		assertEquals(List.of(false, false), o("noConfigNoHijack"));
	}

	@Test void h01_commandsValidateGateAndUnregister() {
		assertEquals(List.of("E-JS-140", "E-JS-140", "E-JS-140", "E-JS-140", "E-JS-140"), o("cmdInvalid"));
		assertEquals(List.of("Command uno", "Command two"), o("cmdOpen"));
		assertEquals(List.of("Command uno"), o("cmdGated"));
		assertEquals(List.of(true, false), o("cmdUnregister"));
	}

	@Test void i01_ribbonActionsSkipDisabledHiddenTogglesAndDuplicates() {
		assertEquals(List.of("Refresh"), o("ribbon"));
		assertEquals(1, ((Number)o("ribbonClicked")).intValue());
	}
}
