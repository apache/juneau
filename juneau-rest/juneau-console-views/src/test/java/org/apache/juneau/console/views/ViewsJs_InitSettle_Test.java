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

/** Node behavioral check that initTable settles a table whose first init step throws as a rejection that clears its pending state. */
class ViewsJs_InitSettle_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("init-settle.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or init-settle.cjs) not available - behavioral layer skipped");
		return r;
	}

	@Test void a01_aThrowingFirstStepRejectsAndClearsThePendingState() {
		var r = report();
		assertEquals(true, r.get("pendingWhileRunning"));
		assertEquals(true, r.get("sharedWhilePending"));
		assertEquals(true, r.get("rejected"));
		assertEquals("boom", r.get("message"));
		assertEquals(true, r.get("pendingCleared"));
		assertEquals(true, r.get("promiseCleared"));
	}
}
