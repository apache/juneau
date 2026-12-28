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

import static org.apache.juneau.console.views.RowCacheNodeHarness.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Always-on parity check that the browser query engine in {@code juneau-rowcache.js} answers every case of the shared
 * {@code rowcache-corpus.json} exactly as the server-side engine does ({@code RowCacheCorpus_Test}), and declines the
 * requests it cannot answer.  Skips when Node is unavailable.
 */
class RowCache_Query_Test extends TestBase {

	private static Map<?,?> report;

	private static synchronized Map<?,?> report() {
		if (report == null)
			report = run("rowcache-query.cjs", "asset:" + ViewsMixin.SEARCH_JS_RESOURCE, "asset:" + ViewsMixin.ROWCACHE_JS_RESOURCE,
				"file:" + RES + "rowcache-corpus.json");
		assumeTrue(report != null, "node not available - row cache parity layer skipped");
		return report;
	}

	@Test void a01_everyCorpusCaseMatchesTheServerEngine() {
		var r = report();
		assertEquals(true, r.get("allPass"), () -> "row cache parity failures: " + r.get("failures"));
		assertEquals(29L, ((Number) r.get("caseCount")).longValue());
	}

	@Test void b01_meResolvesAgainstTheViewerFact() {
		var r = report();
		assertEquals(true, r.get("viewerMatchesLiteral"));
		assertEquals(true, r.get("viewerFollowsTheViewer"));
	}

	@Test void b02_meWithNoViewerLeavesTheRequestToTheServer() {
		assertEquals(true, report().get("noViewerFallsBack"));
	}
}
