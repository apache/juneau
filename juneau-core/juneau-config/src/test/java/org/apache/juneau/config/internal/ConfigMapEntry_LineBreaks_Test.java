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
package org.apache.juneau.config.internal;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.config.*;
import org.apache.juneau.config.store.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests line break handling when writing {@link ConfigMapEntry} and import cycle handling in the config store.
 */
@SuppressWarnings({
	"resource" // Closeable resources in tests are intentionally unassigned; closing is handled by test infrastructure.
})
class ConfigMapEntry_LineBreaks_Test {

	private static String write(ConfigMapEntry e) throws IOException {
		return e.writeTo(new StringWriter()).toString();
	}

	@Test void a01_keyLineBreakDoesNotStartNewLine() throws Exception {
		var out = write(new ConfigMapEntry("a\nb=extra\nc", "v", null, null));
		assertEquals(1, out.lines().count(), out);
	}

	@Test void a02_commentLineBreakDoesNotStartNewLine() throws Exception {
		var out = write(new ConfigMapEntry("k", "v", "one\ntwo=three\r\nfour", null));
		assertEquals(1, out.lines().count(), out);
		assertTrue(out.contains("# one"));
	}

	@Test void a03_preLineLineBreakDoesNotStartNewLine() throws Exception {
		var out = write(new ConfigMapEntry("k", "v", null, List.of("# x\nsneaky=1")));
		assertEquals(2, out.lines().count(), out);
	}

	@Test void a04_plainEntryUnchanged() throws Exception {
		assertEquals("k = v # c\n", write(new ConfigMapEntry("k", "v", "c", null)));
	}

	@Test void b01_importCycleIsCut() {
		var ms = MemoryStore.create().build();
		ms.write("A", "", "<B>\nx=1");
		ms.write("B", "", "<A>\ny=2");
		var builder = Config.create("A").store(ms);
		var ex = assertThrows(RuntimeException.class, builder::build);
		Throwable t = ex;
		while (t != null && ! (t instanceof ConfigException))
			t = t.getCause();
		assertNotNull(t, "no ConfigException in cause chain");
		assertTrue(t.getMessage().contains("Import loop detected"), t.getMessage());
	}
}
