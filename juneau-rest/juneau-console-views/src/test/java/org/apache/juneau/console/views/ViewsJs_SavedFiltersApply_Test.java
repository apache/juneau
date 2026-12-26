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
 * Always-on coverage for {@code applyFilterState}/{@code readFilterState} in {@code juneau-views.js}, driven through
 * {@code saved-filters-apply.cjs} (skipped when {@code node} is absent).
 */
class ViewsJs_SavedFiltersApply_Test extends TestBase {

	private static Map<?,?> report;

	@BeforeAll
	static void probeIfNodeAvailable() throws Exception {
		if (! nodeAvailable())
			return;
		var harness = locateHarness();
		if (harness == null)
			return;
		var renders = Files.createTempFile("juneau-renders-", ".js");
		var views = Files.createTempFile("juneau-views-", ".js");
		try (var r = ViewsMixin.class.getResourceAsStream(ViewsMixin.RENDERS_JS_RESOURCE); var v = ViewsMixin.class.getResourceAsStream(ViewsMixin.VIEWS_JS_RESOURCE)) {
			Files.write(renders, r.readAllBytes());
			Files.write(views, v.readAllBytes());
			report = Json.to(runNode(harness, renders, views), Map.class);
		} finally {
			Files.deleteIfExists(renders);
			Files.deleteIfExists(views);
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
		for (var rel : List.of("src/test/js/saved-filters-apply.cjs", "juneau-rest/juneau-console-views/src/test/js/saved-filters-apply.cjs")) {
			var p = Path.of(rel);
			if (Files.isRegularFile(p))
				return p.toAbsolutePath().normalize();
		}
		return null;
	}

	private static String runNode(Path harness, Path renders, Path views) throws Exception {
		var stdout = Files.createTempFile("saved-filters-apply-stdout-", ".json");
		var stderr = Files.createTempFile("saved-filters-apply-stderr-", ".txt");
		try {
			var pb = new ProcessBuilder(List.of("node", harness.toString(), renders.toString(), views.toString())).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
			var p = pb.start();
			if (! p.waitFor(30, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				fail("saved-filters-apply.cjs did not finish within 30s; stderr:\n" + quietRead(stderr));
			}
			if (p.exitValue() != 0)
				fail("saved-filters-apply.cjs exited " + p.exitValue() + "; stderr:\n" + quietRead(stderr));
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
		assumeTrue(report != null, "node not available or saved-filters-apply.cjs not found");
		return report;
	}

	@Test void a01_replaceSemantics_oneDrawOneRequestOneEvent() {
		var r = report();
		assertBean(r, "apply{search,status,petId,order,draws,requests,emits}",
			"{urgent,placed,,[[2,\"desc\"],[0,\"asc\"]],1,1,1}");
	}

	@Test void a02_options_namedAreAppliedUnnamedStay() {
		var r = report();
		assertBean(r, "apply{mine,recent,phase}", "{false,false,b}");
	}

	@Test void a03_defaultEntry_clearsAllAndResetsRibbonToAuthored() {
		var r = report();
		assertBean(r, "reset{search,status,petId,order,mine,recent,phase}", "{,,,[[0,\"asc\"]],false,true,a}");
	}

	@Test void a04_readFilterState_capturesSearchColumnsSort() {
		var r = report();
		assertBean(r, "read{search,status,sort}", "{keep,k,id:asc}");
	}

	@Test void a05_openRace_lateLookupBuildsWithoutItThenAppliesAndFastLookupBuildsWithIt() {
		var r = report();
		assertBean(r, "race{builds,builtWith,boundedMs,before,after}", "{1,<null>,true,old,late}");
		assertBean(r, "raceFast{seen,search}", "{Mine,old}");
		assertBean(r, "raceFail{seen,value}", "{1,<null>}");
	}

	@Test void a06_seedOpenState_mergesKnownOptionsOnlyAndHandsOverTheSeam() {
		var r = report();
		assertBean(r, "seedOpen{mine,phase,search,hasColumns}", "{true,a,s,true}");
	}
}
