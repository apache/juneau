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

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.marshall.marshaller.*;

/**
 * Runs a Node harness from {@code src/test/js} against the served browser assets and returns the JSON it prints.
 *
 * <p>
 * Shared by the row-cache parity tests.  Assets are written to temp files first, so the harness sees exactly what the
 * server would serve.  {@link #run(String, String...)} returns {@code null} when Node is not on the path, and callers
 * skip in that case.
 */
final class RowCacheNodeHarness {

	private RowCacheNodeHarness() {}

	/** The resource-relative path of the test resources directory for this package. */
	static final String RES = "src/test/resources/org/apache/juneau/console/views/";

	/**
	 * Runs {@code harness} with the given arguments, where an argument starting with {@code asset:} names a
	 * {@link ViewsMixin} classpath resource that is first copied to a temp file, and one starting with {@code file:}
	 * names a path relative to this module.
	 *
	 * @return The parsed JSON the harness printed, or {@code null} when Node or the harness is unavailable.
	 */
	static Map<?,?> run(String harness, String... args) {
		try {
			if (! nodeAvailable())
				return null;
			var script = locate("src/test/js/" + harness);
			if (script == null)
				return null;
			var temps = new ArrayList<Path>();
			var cmd = new ArrayList<String>(List.of("node", script.toString()));
			try {
				for (var a : args) {
					if (a.startsWith("asset:")) {
						var tmp = Files.createTempFile("rowcache-asset-", ".js");
						temps.add(tmp);
						try (var in = ViewsMixin.class.getResourceAsStream(a.substring(6))) {
							assertNotNull(in, a);
							Files.write(tmp, in.readAllBytes());
						}
						cmd.add(tmp.toString());
					} else if (a.startsWith("file:")) {
						var p = locate(a.substring(5));
						if (p == null)
							return null;
						cmd.add(p.toString());
					} else {
						cmd.add(a);
					}
				}
				var stdout = Files.createTempFile("rowcache-stdout-", ".json");
				var stderr = Files.createTempFile("rowcache-stderr-", ".txt");
				temps.add(stdout);
				temps.add(stderr);
				var p = new ProcessBuilder(cmd).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
				if (! p.waitFor(90, TimeUnit.SECONDS)) {
					p.destroyForcibly();
					fail(harness + " did not finish within 90s; stderr:\n" + Files.readString(stderr, UTF_8));
				}
				if (p.exitValue() != 0)
					fail(harness + " exited " + p.exitValue() + "; stderr:\n" + Files.readString(stderr, UTF_8)
						+ "\nstdout:\n" + Files.readString(stdout, UTF_8));
				return Json.to(Files.readString(stdout, UTF_8), Map.class);
			} finally {
				for (var t : temps)
					Files.deleteIfExists(t);
			}
		} catch (IOException | InterruptedException e) {
			throw new AssertionError("could not run " + harness + ": " + e, e);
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
}
