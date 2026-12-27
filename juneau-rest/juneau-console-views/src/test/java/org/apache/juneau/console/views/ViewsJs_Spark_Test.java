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
 * Node behavioral checks of the {@code spark} cell renderer (series parsing, meta, escaping, facets, the no-kit
 * fallback) and of the client facet bridge in {@code buildColumnDef}.  The harness {@code spark.cjs} reports
 * {@code "ok"} or the failure message per case.
 */
class ViewsJs_Spark_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("spark.cjs", ViewsMixin.SVG_JS_RESOURCE, ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or spark.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static void assertGroup(String prefix) {
		var seen = 0;
		for (var e : report().entrySet()) {
			var name = (String)e.getKey();
			if (! name.startsWith(prefix))
				continue;
			seen++;
			assertEquals("ok", e.getValue(), name);
		}
		assertTrue(seen > 0, "no harness case starts with " + prefix);
	}

	@Test void a01_registeredAndFrozen() {
		assertGroup("a");
	}

	@Test void b01_seriesInputs() {
		assertGroup("b");
	}

	@Test void c01_metaAndEscaping() {
		assertGroup("c");
	}

	@Test void d01_facets() {
		assertGroup("d");
	}

	@Test void e01_withoutTheKit() {
		assertGroup("e");
	}

	@Test void f01_clientFacetBridge() {
		assertGroup("f");
	}
}
