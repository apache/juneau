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
 * Always-on coverage for the saved-filter ribbon select and the dialog actions in {@code juneau-config.js}, driven through
 * {@code saved-filters-ui.cjs} (skipped when {@code node} is absent).
 */
class ViewsJs_SavedFiltersUi_Test extends TestBase {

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
		for (var rel : List.of("src/test/js/saved-filters-ui.cjs", "juneau-rest/juneau-console-views/src/test/js/saved-filters-ui.cjs")) {
			var p = Path.of(rel);
			if (Files.isRegularFile(p))
				return p.toAbsolutePath().normalize();
		}
		return null;
	}

	private static String runNode(Path harness, Path configJs) throws Exception {
		var stdout = Files.createTempFile("saved-filters-ui-stdout-", ".json");
		var stderr = Files.createTempFile("saved-filters-ui-stderr-", ".txt");
		try {
			var pb = new ProcessBuilder(List.of("node", harness.toString(), configJs.toString())).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
			var p = pb.start();
			if (! p.waitFor(30, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				fail("saved-filters-ui.cjs did not finish within 30s; stderr:\n" + quietRead(stderr));
			}
			if (p.exitValue() != 0)
				fail("saved-filters-ui.cjs exited " + p.exitValue() + "; stderr:\n" + quietRead(stderr));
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
		assumeTrue(report != null, "node not available or saved-filters-ui.cjs not found");
		return report;
	}

	@Test void a01_ribbonSelect_listsDefaultAndPresets_andHidesWhenAuthorTurnsItOffOrNothingElseExists() {
		var r = report();
		assertBean(r, "offByAuthor,noPresetsHidden,select{cls,label,hidden,items,value}",
			"true,true,{juneau-config-ribbon-filters,Saved filters,false,Default|@preset/open|@preset/late,Default}");
	}

	@Test void a02_choosingAPreset_appliesRemembersAndAnnouncesOnce() {
		var r = report();
		assertBean(r, "choose{ok,active,setActive,status,order,announced,value}",
			"{true,@preset/open,@preset/open,placed,id:desc,Applied Open orders,@preset/open}");
	}

	@Test void a03_editedMark_followsTheLiveStateAgainstTheActiveEntry() {
		var r = report();
		assertBean(r, "editedAfterChoose,editedAfterTyping,editedLabel", "false,true,Open orders (edited)");
		assertBean(r, "defaultEditedByOption,defaultClean", "true,false");
	}

	@Test void a04_saveOnAPreset_writesAnOverride_andResetDropsIt() {
		var r = report();
		assertBean(r, "savePreset{ok,name,presetId,status,overridden,announced},reset{ok,stored,search,active,announced}",
			"{true,@preset/open,open,placed,true,Saved Open orders},{true,false,,@preset/open,Reset Open orders}");
	}

	@Test void a05_saveAsRenameDelete_workOnUserEntries() {
		var r = report();
		assertBean(r, "saveAs{ok,active,search,hasView,preset},rename{ok,hasOld,name,search,active},del{ok,gone,active,setActive,announced}",
			"{true,Mine,mine,true,<null>},{true,false,Theirs,mine,Theirs},{true,true,Default,Default,Deleted Theirs}");
	}

	@Test void a06_refusals_showAnError_andSaveOnDefaultAsksForAName() {
		var r = report();
		assertBean(r, "refusals{delDefault,refused,savedNothing,errorShown},saveOnDefault{ok,savedNothing}",
			"{false,true,true,true},{false,true}");
	}
}
