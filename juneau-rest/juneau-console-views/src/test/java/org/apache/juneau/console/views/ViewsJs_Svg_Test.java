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
 * Node behavioral checks of the SVG drawing kit: the safe element tree, scales, ticks, formatting, path builders,
 * series parsing, the accessible summary, the sparkline composite and the pinned export list.  The harness
 * {@code svg.cjs} loads the kit with no DOM and reports {@code "ok"} or the failure message per case.
 */
class ViewsJs_Svg_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("svg.cjs", ViewsMixin.SVG_JS_RESOURCE);
		assumeTrue(r != null, "node (or svg.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static void assertGroup(String prefix) {
		var r = report();
		var seen = 0;
		for (var e : r.entrySet()) {
			var name = (String)e.getKey();
			if (! name.startsWith(prefix))
				continue;
			seen++;
			assertEquals("ok", e.getValue(), name);
		}
		assertTrue(seen > 0, "no harness case starts with " + prefix);
	}

	@Test void a01_treeAndNumbers() {
		assertGroup("a");
	}

	@Test void b01_scales() {
		assertGroup("b");
	}

	@Test void c01_niceTicks() {
		assertGroup("c");
	}

	@Test void d01_paths() {
		assertGroup("d");
	}

	@Test void e01_parseSeries() {
		assertGroup("e");
	}

	@Test void f01_summary() {
		assertGroup("f");
	}

	@Test void g01_sparkline() {
		assertGroup("g");
	}

	@Test void h01_formatting() {
		assertGroup("h");
	}

	@Test void i01_timeTicks() {
		assertGroup("i");
	}

	@Test void j01_themeAndTooltip() {
		assertGroup("j");
	}

	@Test void k01_apiPinAndLoadTwice() {
		assertGroup("k");
	}

	@Test void z01_everyCaseIsCoveredByAGroup() {
		for (var e : report().entrySet())
			assertEquals("ok", e.getValue(), (String)e.getKey());
	}
}
