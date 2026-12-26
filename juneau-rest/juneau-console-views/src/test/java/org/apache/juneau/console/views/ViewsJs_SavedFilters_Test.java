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
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/**
 * Always-on coverage for the pure saved-filter model in {@code juneau-config.js}, driven through
 * {@code saved-filters.cjs} (skipped when {@code node} is absent).
 */
class ViewsJs_SavedFilters_Test extends TestBase {

	private static Map<?,?> report;

	@BeforeAll
	static void probeIfNodeAvailable() throws Exception {
		if (! nodeAvailable())
			return;
		var harness = locateHarness();
		if (harness == null)
			return;
		var configFile = Files.createTempFile("juneau-config-", ".js");
		try (var in = ViewsMixin.class.getResourceAsStream(ViewsJs_ConfigPersistence_Test.CONFIG_JS_RESOURCE)) {
			Files.write(configFile, in.readAllBytes());
			report = Json.to(runNode(harness, configFile), Map.class);
		} finally {
			Files.deleteIfExists(configFile);
		}
	}

	private static boolean nodeAvailable() {
		try {
			var p = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
			if (! p.waitFor(5, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return false;
			}
			return p.exitValue() == 0;
		} catch (Exception e) {
			return false;
		}
	}

	private static Path locateHarness() {
		for (var rel : List.of("src/test/js/saved-filters.cjs", "juneau-rest/juneau-console-views/src/test/js/saved-filters.cjs")) {
			var p = Path.of(rel);
			if (Files.isRegularFile(p))
				return p.toAbsolutePath().normalize();
		}
		return null;
	}

	private static String runNode(Path harness, Path configJs) throws Exception {
		var stdout = Files.createTempFile("saved-filters-stdout-", ".json");
		var stderr = Files.createTempFile("saved-filters-stderr-", ".txt");
		try {
			var pb = new ProcessBuilder(List.of("node", harness.toString(), configJs.toString())).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
			var p = pb.start();
			if (! p.waitFor(30, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				fail("saved-filters.cjs did not finish within 30s; stderr:\n" + quietRead(stderr));
			}
			if (p.exitValue() != 0)
				fail("saved-filters.cjs exited " + p.exitValue() + "; stderr:\n" + quietRead(stderr));
			return Files.readString(stdout, UTF_8);
		} finally {
			Files.deleteIfExists(stdout);
			Files.deleteIfExists(stderr);
		}
	}

	private static String quietRead(Path p) {
		try { return Files.readString(p, UTF_8); }
		catch (IOException e) { return "(unreadable: " + e.getMessage() + ")"; }
	}

	private static Map<?,?> report() {
		assumeTrue(report != null, "node not available or saved-filters.cjs not found");
		return report;
	}

	@Test void a01_capture_buildsEntryAndDropsEmptyColumns() {
		var r = report();
		assertBean(r, "capture{name,search,status,sort,preset,mine},captureDropsEmptyColumns,captureOverride,sortDirCoerced",
			"{Mine,urgent,placed,shipDate:desc,<null>,true},true,open,asc");
	}

	@Test void a01b_threeSortKeys_captureRoundTripAndApplyInOrder() {
		var r = report();
		var expected = "shipDate:desc+id:asc+status:desc";
		assertEquals(expected, r.get("threeKeyCapture"));
		assertEquals(expected, r.get("threeKeyRoundTrip"));
		assertEquals(expected, r.get("threeKeyApply"));
		assertEquals(expected, r.get("threeKeyPreset"));
	}

	@Test void a02_effectiveList_isDefaultThenPresetsThenSortedUserEntries() {
		var r = report();
		assertBean(r, "listOrder,listKinds,lateOverridden,openOverridden,labels",
			"Default|@preset/open|@preset/late|Alpha|Zed,default,preset,preset,user,user,true,false,Open|Alpha");
	}

	@Test void a03_applyPlans_entryPresetDefault() {
		var r = report();
		assertBean(r, "entryState{search,status,order,viewSame,reset,mine},presetState{status,order,visible,mine,reset}",
			"{urgent,placed,shipDate,true,false,true},{placed,id:asc,id,true,false}");
		assertBean(r, "bareState{search,columns,order,view},defaultState{search,columns,order,reset,view}",
			"{,0,<null>,<null>},{,0,<null>,true,<null>}");
	}

	@Test void a04_openOrder_lastChosenThenDefaultFilterThenDefault() {
		var r = report();
		assertBean(r, "openActive,openDangling,openOverrideWins,openNothing,openExplicitDefault",
			"Mine,@preset/open,@preset/open,Default,Default");
		assertBean(r, "openPresetPointer,openUnknownPresetPointer,openUnknownDefaultFilter", "@preset/late,Default,Default");
	}

	@Test void a05_entryBlob_hasNoFourKiloCharCapAndRejectsStaleSchemas() {
		var r = report();
		assertBean(r, "noFourKiloCap,serialized{schema,hasUpdated},roundTrip,staleIsNull,garbageIsNull", "true,{3,true},5999,true,true");
	}

	@Test void a06_nameRules_userPresetOverrideAndReserved() {
		var r = report();
		assertBean(r, "validNames{user,def,presetNoEntry,presetMatch,presetMismatch}", "{true,false,false,true,false}");
	}

	@Test void a07_openLookup_resolvesPointerPresetOverrideAndFallsBackToDefaultSilently() {
		var r = report();
		assertBean(r, "openMine{name,label,search,status}", "{Mine,Mine,urgent,placed}");
		assertBean(r, "openFallbackPreset{name,label,status,order}", "{@preset/open,Open,placed,id}");
		assertBean(r, "openOverride{name,label,search}", "{@preset/open,Open,mine}");
		assertNull(r.get("openDefault"));
		assertNull(r.get("openMissingEntry"));
		assertNull(r.get("openStorageFailure"));
		assertNull(r.get("openNoChooserNoPresets"));
	}
}
