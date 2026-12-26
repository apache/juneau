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

/** Node behavioral check that the markdown painter caps its rebuild depth like the sanitized-HTML painter. */
class ViewsJs_MarkdownDepth_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("markdown-depth.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or markdown-depth.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_aDeeplyNestedTreeIsCopiedOnlyToTheCap() {
		var r = report();
		assertEquals(false, r.get("threw"));
		assertEquals(true, r.get("dropped"));
		var depth = ((Number)r.get("depth")).intValue();
		assertTrue(depth >= 200 && depth <= 201, () -> "depth " + depth);   // The cap is 200; the slot root may count as one more.
	}
}
