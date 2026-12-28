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
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/**
 * Parity of the {@code $me} viewer token: {@link SearchExpressionParser#resolveViewer(String, String)} and
 * {@code search.resolveViewer} in {@code juneau-search.js} must produce the same text, or raise the same error code, for
 * every case of the shared {@code viewer-token-corpus.json}.
 *
 * <p>
 * The Java half always runs.  The JS half runs the Node harness {@code src/test/js/viewer-token.cjs} and skips when Node
 * is not available.
 */
class ViewerToken_Parity_Test extends TestBase {

	private static final String HARNESS = "viewer-token.cjs";
	private static final String CORPUS = "viewer-token-corpus.json";
	private static Map<?,?> cached;
	private static boolean failed;

	@SuppressWarnings({
		"unchecked" // The cast of the parsed JSON corpus is safe because the corpus file is a JSON array of objects.
	})
	private static List<Map<String,Object>> cases() {
		try (var in = ViewerToken_Parity_Test.class.getResourceAsStream(CORPUS)) {
			assertNotNull(in, CORPUS);
			return (List<Map<String,Object>>) (List<?>) Json.to(new String(in.readAllBytes(), UTF_8), List.class);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@Test void a01_javaResolverMatchesCorpus() {
		for (var c : cases()) {
			var id = (String) c.get("id");
			var expr = (String) c.get("expr");
			var viewer = (String) c.get("viewer");
			if (c.containsKey("error")) {
				var e = assertThrows(BeanQuerySyntaxException.class, () -> SearchExpressionParser.resolveViewer(expr, viewer), id);
				assertEquals(BeanQuerySyntaxException.Code.valueOf((String) c.get("error")), e.code(), id);
			} else {
				assertEquals(c.get("expected"), SearchExpressionParser.resolveViewer(expr, viewer), id);
			}
		}
	}

	@Test void a02_resolvedTextParsesInTheServerEngine() {
		// A resolved expression must be a valid search, whatever the viewer id holds.
		for (var viewer : List.of("rep01", "a\"b", "a$b", "Zo\u00eb", "x,y", "(z)")) {
			var resolved = SearchExpressionParser.resolveViewer("$eq($me)", viewer);
			assertDoesNotThrow(() -> SearchExpressionParser.parse(resolved, SearchOperatorSet.standard()), resolved);
		}
	}

	@Test void b01_jsResolverMatchesCorpus() {
		var r = report();
		var ids = cases().stream().map(c -> (String) c.get("id")).toList();
		assertEquals((long) ids.size(), ((Number) r.get("caseCount")).longValue(), () -> "harness case count differs: " + r);
		for (var id : ids)
			assertEquals(true, r.get(id), () -> "viewer-token case " + id + " diverged; failures=" + r.get("failures"));
		assertEquals(true, r.get("compileWithViewer"), "compile() with a viewer");
		assertEquals(true, r.get("compileWithoutViewer"), "compile() without a viewer is rejected");
		assertEquals(true, r.get("allPass"), () -> "failures: " + r.get("failures"));
	}

	private static Map<?,?> report() {
		var r = run();
		assumeTrue(r != null, "node not available or " + HARNESS + " not found - JS layer skipped");
		return r;
	}

	private static synchronized Map<?,?> run() {
		if (failed)
			return null;
		if (cached != null)
			return cached;
		try {
			if (!nodeAvailable())
				return markUnavailable();
			var harness = locate("src/test/js/" + HARNESS);
			var corpus = locate("src/test/resources/org/apache/juneau/console/views/" + CORPUS);
			if (harness == null || corpus == null)
				return markUnavailable();
			cached = Json.to(exec(harness, corpus), Map.class);
			return cached;
		} catch (Exception e) {
			throw new AssertionError("could not run " + HARNESS + ": " + e, e);
		}
	}

	private static Map<?,?> markUnavailable() {
		failed = true;
		return null;
	}

	private static String exec(Path harness, Path corpus) throws Exception {
		var search = Files.createTempFile("juneau-search-", ".js");
		var stdout = Files.createTempFile("viewer-token-stdout-", ".json");
		var stderr = Files.createTempFile("viewer-token-stderr-", ".txt");
		try {
			try (var in = ViewsMixin.class.getResourceAsStream(ViewsMixin.SEARCH_JS_RESOURCE)) {
				assertNotNull(in, ViewsMixin.SEARCH_JS_RESOURCE);
				Files.writeString(search, new String(in.readAllBytes(), UTF_8), UTF_8);
			}
			var p = new ProcessBuilder(List.of("node", harness.toString(), search.toString(), corpus.toString()))
				.redirectOutput(stdout.toFile())
				.redirectError(stderr.toFile())
				.start();
			if (!p.waitFor(60, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				fail(HARNESS + " did not finish within 60s; stderr:\n" + quietRead(stderr));
			}
			if (p.exitValue() != 0)
				fail(HARNESS + " exited " + p.exitValue() + "; stderr:\n" + quietRead(stderr) + "\nstdout:\n" + quietRead(stdout));
			return Files.readString(stdout, UTF_8);
		} finally {
			for (var f : List.of(search, stdout, stderr))
				Files.deleteIfExists(f);
		}
	}

	private static boolean nodeAvailable() {
		try {
			var p = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
			if (!p.waitFor(5, TimeUnit.SECONDS)) {
				p.destroyForcibly();
				return false;
			}
			return p.exitValue() == 0;
		} catch (Exception e) {
			return false;
		}
	}

	private static Path locate(String relToModule) {
		var basedir = System.getProperty("basedir");
		if (basedir != null) {
			var p = Path.of(basedir, relToModule);
			if (Files.isRegularFile(p))
				return p.toAbsolutePath().normalize();
		}
		for (var rel : List.of(relToModule, "juneau-rest/juneau-console-views/" + relToModule)) {
			var p = Path.of(rel);
			if (Files.isRegularFile(p))
				return p.toAbsolutePath().normalize();
		}
		return null;
	}

	private static String quietRead(Path p) {
		try { return Files.readString(p, UTF_8); }
		catch (IOException e) { return "(unreadable: " + e.getMessage() + ")"; }
	}
}
