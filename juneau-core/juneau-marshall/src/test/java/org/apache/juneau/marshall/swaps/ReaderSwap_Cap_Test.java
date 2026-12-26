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
package org.apache.juneau.marshall.swaps;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.junit.jupiter.api.*;

/**
 * Tests for the length cap applied by {@link ReaderSwap}.
 */
class ReaderSwap_Cap_Test {

	@Test
	@SuppressWarnings({
		"resource" // The synthetic reader holds nothing to release.
	})
	void a01_overLimit_fails() {
		var endless = new Reader() {
			@Override public int read(char[] b, int off, int len) {
				return len;
			}
			@Override public void close() {
				// Nothing to release.
			}
		};
		assertThrows(IOException.class, () -> ReaderSwap.read(endless, 1000));
	}

	@Test void a02_withinLimit_reads() throws Exception {
		assertEquals("hello", ReaderSwap.read(new StringReader("hello"), 5));
		assertEquals("hello", ReaderSwap.read(new StringReader("hello"), 0));
		assertNull(ReaderSwap.read(null, 5));
	}

	@Test void a03_defaultCap_is256MiChars() {
		assertEquals(268_435_456L, ReaderSwap.DEFAULT_MAX_CHARS);
	}
}
