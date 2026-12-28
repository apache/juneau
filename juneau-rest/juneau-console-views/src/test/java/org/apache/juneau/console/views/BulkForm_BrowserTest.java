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

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/**
 * Real-browser canary for the form of an {@code aggregate}-mode bulk action: the REAL served {@code juneau-views.js}
 * fetches the action's form once for the whole selection, paints it in the bulk confirm dialog (through the dialog
 * pipeline and through the built-in fallback modal), posts the values as {@code fields} beside the ids, and reads the
 * ids from the live selection when the dialog is confirmed.
 *
 * <p>
 * Disabled unless the {@value #GATE} system property is set, which only the module's opt-in {@code js-tests} Maven
 * profile does.  The prober ({@code bulk-form.cjs}) is derived from the profile's {@code juneau.jsTests.harness}
 * directory, so no pom change is needed.
 */
@EnabledIfSystemProperty(named=BulkForm_BrowserTest.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -f juneau-rest/juneau-console-views/pom.xml test`")
class BulkForm_BrowserTest extends TestBase {

	/** System property the {@code js-tests} profile sets to enable this class. */
	static final String GATE = "juneau.jsTests";

	private static Map<?,?> report;

	private static String resource(String path) throws IOException {
		try (var in = ViewsMixin.class.getResourceAsStream(path)) {
			assertNotNull(in, () -> "missing classpath resource: " + path);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	@BeforeAll
	static void probe() throws Exception {
		var dir = Path.of(requiredProperty("juneau.jsTests.dir"));
		var harness = Path.of(requiredProperty("juneau.jsTests.harness")).getParent().resolve("bulk-form.cjs");

		var fixture = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>\n<script>\n"
			+ resource(ViewsMixin.RENDERS_JS_RESOURCE) + "\n</script>\n<script>\n"
			+ resource(ViewsMixin.VIEWS_JS_RESOURCE)
			+ "\n</script></body></html>";
		var fixtureFile = Files.createDirectories(dir.resolve("fixtures")).resolve("bulk-form.html");
		Files.write(fixtureFile, fixture.getBytes(UTF_8));

		report = Json.to(run(dir, harness, fixtureFile), Map.class);
	}

	private static String requiredProperty(String name) {
		var v = System.getProperty(name);
		assertNotNull(v, () -> "-D" + name + " not set; the js-tests profile is responsible for providing it");
		return v;
	}

	private static String run(Path dir, Path harness, Path fixture) throws Exception {
		var cmd = List.of(System.getProperty("juneau.jsTests.node", "node"), harness.toString(), fixture.toString());
		var stdout = dir.resolve("bulk-form-stdout.json");
		var stderr = dir.resolve("bulk-form-stderr.txt");
		var pb = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile());
		pb.environment().put("NODE_PATH", dir.resolve("node_modules").toString());
		pb.environment().put("PLAYWRIGHT_BROWSERS_PATH", requiredProperty("juneau.jsTests.browsers"));

		var p = pb.start();
		if (! p.waitFor(3, TimeUnit.MINUTES)) {
			p.destroyForcibly();
			fail("prober did not finish within 3m; stderr:\n" + quietRead(stderr));
		}
		assertEquals(0, p.exitValue(), () -> "prober exited non-zero; stderr:\n" + quietRead(stderr));
		return Files.readString(stdout);
	}

	private static String quietRead(Path p) {
		try {
			return Files.readString(p);
		} catch (IOException e) {
			return "<unreadable: " + e + ">";
		}
	}

	@Test void a01_runtimeLoadedWithoutScriptErrors() {
		assertEquals(Boolean.TRUE, report.get("hasInit"), () -> report.toString());
		assertEmpty(report::toString, report.get("jsFailures"));
	}

	@Test void b01_formShownInConfirm() {
		assertBean(report::toString, report, "formShown{modalOpen,hasOwnerSelect,optionCount,formAboveList,formFetches,postsBeforeConfirm,modalGoneAfterCancel}",
			"{true,true,2,true,1,0,true}");
	}

	@Test void b02_valuesPostedWithIds() {
		assertBean(report::toString, report, "valuesPosted{postCount,ids,fields,hasIdempotencyKey,url}", "{1,[1,2,3],{owner=rep02},true,/x/move}");
	}

	@Test void b03_selectionEmptiedWhileOpen() {
		assertBean(report::toString, report, "selectionEmptied{postCount,modalGone,toastShown}", "{0,true,false}");
	}

	@Test void b04_formFetchFailureReported() {
		assertBean(report::toString, report, "formFetchFailed{modalOpen,postCount,toastText,toastRole}",
			"{false,0,Could not load the form for this action.,alert}");
		var logged = (String)((Map<?,?>)report.get("formFetchFailed")).get("consoleErrorText");
		assertTrue(logged != null && logged.contains("Could not load the form for this action."), () -> report.toString());
	}

	@Test void b05_fallbackModalCarriesForm() {
		assertBean(report::toString, report, "fallbackForm{dialogsRemoved,hasOwnerSelect,fields,ids}", "{true,true,{owner=rep02},[1,2,3]}");
	}

	@Test void b06_selectionChangedWhileOpen() {
		assertBean(report::toString, report, "selectionChanged{ids,postCount}", "{[1,3],1}");
	}

	@Test void b07_invalidFormBlocksSubmit() {
		assertBean(report::toString, report, "invalidForm{postCount,modalOpen}", "{0,true}");
	}

	@Test void b08_perRowActionIgnoresForm() {
		assertBean(report::toString, report, "perRowForm{formFetches,formShown}", "{0,false}");
	}

	@Test void b09_formBypassesCustomRenderer() {
		assertBean(report::toString, report, "customRenderer{customCalls,hasOwnerSelect}", "{0,true}");
	}

	@Test void b10_secondClickOpensOneDialog() {
		assertBean(report::toString, report, "doubleClick{formFetches,dialogCount}", "{1,1}");
	}

	@Test void b11_selectionEmptiedDuringFetchOpensNothing() {
		assertBean(report::toString, report, "emptiedDuringFetch{modalOpen,postCount}", "{false,0}");
	}

	@Test void c01_actionWithoutFormPostsOnlyIdsAndKey() {
		assertBean(report::toString, report, "noForm{keys,fetchCount}", "{[idempotencyKey,ids],1}");
	}
}
