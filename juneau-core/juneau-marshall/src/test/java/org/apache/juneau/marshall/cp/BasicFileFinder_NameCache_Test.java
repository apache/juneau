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
package org.apache.juneau.marshall.cp;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.nio.file.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/**
 * Tests that the name caches of {@link BasicFileFinder} stay bounded while lookups keep resolving.
 */
@SuppressWarnings({
	"resource" // Streams are short-lived test fixtures.
})
class BasicFileFinder_NameCache_Test {

	@TempDir
	Path tmp;

	@Test void a01_manyNames_stillResolve_cacheBounded() throws Exception {
		var count = BasicFileFinder.MAX_CACHED_NAMES + 200;
		for (var i = 0; i < count; i++)
			Files.writeString(tmp.resolve("f" + i + ".txt"), "v" + i);
		var x = (BasicFileFinder)FileFinder.create().dir(tmp.toString()).caching(100_000).build();
		for (var i = 0; i < count; i++)
			assertTrue(x.getStream("f" + i + ".txt", null).isPresent(), "name " + i);
		assertTrue(x.nameCacheSize() <= BasicFileFinder.MAX_CACHED_NAMES, "size=" + x.nameCacheSize());
	}

	@Test void a03_hotNameSurvivesAfterCapIsReached() throws Exception {
		var count = BasicFileFinder.MAX_CACHED_NAMES + 200;
		Files.writeString(tmp.resolve("hot.txt"), "hot");
		for (var i = 0; i < count; i++)
			Files.writeString(tmp.resolve("f" + i + ".txt"), "v" + i);
		var x = (BasicFileFinder)FileFinder.create().dir(tmp.toString()).caching(100_000).build();
		for (var i = 0; i < BasicFileFinder.MAX_CACHED_NAMES; i++)
			assertTrue(x.getStream("f" + i + ".txt", null).isPresent());
		for (var i = BasicFileFinder.MAX_CACHED_NAMES; i < count; i++) {
			assertTrue(x.getStream("f" + i + ".txt", null).isPresent());
			assertTrue(x.getStream("hot.txt", null).isPresent());
		}
		assertTrue(x.nameCacheSize() <= BasicFileFinder.MAX_CACHED_NAMES, "size=" + x.nameCacheSize());
		assertTrue(x.isNameCachedForTest("hot.txt"));
	}

	@Test void a02_excludeAppliesToRealNameOfLink() throws Exception {
		Files.writeString(tmp.resolve("private.txt"), "v");
		try {
			Files.createSymbolicLink(tmp.resolve("alias.txt"), tmp.resolve("private.txt"));
		} catch (UnsupportedOperationException | IOException e) {
			assumeTrue(false, "symbolic links unavailable");
		}
		var x = FileFinder.create().dir(tmp.toString()).exclude("private\\.txt").build();
		assertFalse(x.getStream("alias.txt", null).isPresent());
	}
}
