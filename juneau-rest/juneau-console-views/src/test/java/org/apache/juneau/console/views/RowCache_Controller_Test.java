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
 * Always-on scenarios for the {@code juneau-rowcache.js} controller and store, driven in Node against a scripted
 * fake of the head, snapshot and since endpoints.  Covers the freshness rules, scope isolation, sign-out clearing,
 * size caps, per-request fallback, offline sync and live application.  Skips when Node is unavailable.
 */
class RowCache_Controller_Test extends TestBase {

	private static final List<String> SCENARIOS = List.of(
		"t01_coldLoadPersistsAndServesLocally", "t02_warmStartSkipsSnapshot", "t03_warmStartCatchesUpWithSince",
		"t04_tooOldReloadsSnapshot", "t05_epochChangeIgnoresStoredCopy", "t06_otherScopesAreDeletedAndNeverRead",
		"t07_unauthorizedClearsEverything", "t08_overCapServesFromServerAndWarnsOnce", "t09_expiredCopyIsReloaded",
		"t10_unanswerableRequestsFallBackPerRequest", "t11_networkFailureOnSyncKeepsServingOffline",
		"t12_liveOpsChangeLocalAnswers", "t13_refreshDropsCopyAndReloads", "t14_truncatedSnapshotIsNotUsed",
		"t15_persistFalseWritesNothing", "t16_pollIntervalTriggersSince", "t17_serverDownAtStartFallsBackWithoutClearing",
		"t18_storeIgnoresIncompleteRecord", "t19_requestsDuringColdLoadGoToServer", "t20_liveUpsertKeepsOmittedFields",
		"t21_forcedSyncAfterGapAppliesOpsAndKeepsLocalCopy", "t22_tooOldAfterGapDownloadsExactlyOneSnapshot", "t23_incompleteSinceFallsBackToASnapshot");

	private static Map<?,?> report;

	private static synchronized Map<?,?> report() {
		if (report == null)
			report = run("rowcache-controller.cjs", "asset:" + ViewsMixin.SEARCH_JS_RESOURCE, "asset:" + ViewsMixin.ROWCACHE_JS_RESOURCE);
		assumeTrue(report != null, "node not available - row cache controller layer skipped");
		return report;
	}

	@Test void a01_everyScenarioPasses() {
		var r = report();
		assertEquals((long) SCENARIOS.size(), ((Number) r.get("caseCount")).longValue(), () -> "scenario count drifted: " + r);
		for (var id : SCENARIOS)
			assertEquals(true, r.get(id), () -> "row cache scenario " + id + " failed; failures=" + r.get("failures"));
		assertEquals(true, r.get("allPass"), () -> "row cache failures: " + r.get("failures"));
	}
}
