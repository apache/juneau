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

import java.nio.file.*;
import java.util.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/**
 * Tests name normalization and default exclusions of {@link BasicFileFinder}.
 */
@SuppressWarnings({
	"resource" // Streams are short-lived test fixtures.
})
class BasicFileFinder_Normalize_Test {

	@TempDir
	Path dir;

	private BasicFileFinder finder(String...exclude) throws Exception {
		Files.createDirectories(dir.resolve("sub"));
		Files.writeString(dir.resolve("sub/a.txt"), "A");
		Files.writeString(dir.resolve("sub/b.class"), "B");
		Files.writeString(dir.resolve("sub/c.properties"), "C");
		var b = FileFinder.create().dir(dir.toString());
		if (exclude.length > 0)
			b.exclude(exclude);
		return (BasicFileFinder)b.build();
	}

	@Test void a01_equivalentSpellings_resolveSameFile() throws Exception {
		var x = finder();
		for (var n : new String[]{"sub/a.txt", "./sub/a.txt", "sub//a.txt", "sub/./a.txt", "/sub/a.txt", "sub\\a.txt"})
			assertTrue(x.getStream(n, null).isPresent(), n);
	}

	@Test void a02_excludePattern_appliesToAlternateSpellings() throws Exception {
		var x = finder("sub/a\\.txt");
		for (var n : new String[]{"sub/a.txt", "./sub/a.txt", "sub//a.txt", "sub/./a.txt", "sub\\a.txt"})
			assertFalse(x.getStream(n, null).isPresent(), n);
	}

	@Test void a03_defaultExclude_hidesClassAndPropertiesFiles() throws Exception {
		var x = finder();
		assertFalse(x.getStream("sub/b.class", Locale.US).isPresent());
		assertFalse(x.getStream("sub/c.properties", null).isPresent());
		assertTrue(x.getStream("sub/a.txt", null).isPresent());
	}

	@Test void a04_explicitExclude_keepsBaseline() throws Exception {
		var x = finder("nothing-matches");
		assertFalse(x.getStream("sub/b.class", null).isPresent());
		assertTrue(x.getStream("sub/a.txt", null).isPresent());
	}

	@Test void a05_excludePattern_appliesToRealPathOfDirectorySegments() throws Exception {
		Files.createDirectories(dir.resolve("private"));
		Files.writeString(dir.resolve("private/secret.txt"), "S");
		var x = (BasicFileFinder)FileFinder.create().dir(dir.toString()).exclude("private/.*").build();
		assertFalse(x.getStream("private/secret.txt", null).isPresent());
		// Alternate spellings of the directory segment that resolve to the same file are excluded as well.
		for (var n : new String[]{"Private/secret.txt", "PRIVATE/secret.txt", "private./secret.txt"})
			assertFalse(x.getStream(n, null).isPresent(), n);
	}
}
