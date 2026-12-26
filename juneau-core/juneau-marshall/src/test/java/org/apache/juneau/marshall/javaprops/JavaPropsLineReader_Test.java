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
package org.apache.juneau.marshall.javaprops;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.junit.jupiter.api.*;

class JavaPropsLineReader_Test {

	private static List<JavaPropsLineReader.Entry> read(String s, int max) throws IOException {
		var r = new JavaPropsLineReader(new StringReader(s), max);
		var l = new ArrayList<JavaPropsLineReader.Entry>();
		for (var e = r.next(); e != null; e = r.next())
			l.add(e);
		return l;
	}

	private static void assertSameAsJdk(String s) throws IOException {
		var jdk = new Properties();
		jdk.load(new StringReader(s));
		var mine = new LinkedHashMap<String,String>();
		for (var e : read(s, 1 << 20))
			mine.put(e.key(), e.hasValue() ? e.value() : "");
		assertEquals(new HashMap<>(jdk), mine, s);
	}

	@Test void a01_separators() throws IOException {
		for (var s : List.of("a=b", "a:b", "a b", "a = b", "a : b", "  a\t=\tb", "a=b\n", "a=b\r\n", "a=b\rc=d", "a b c"))
			assertSameAsJdk(s);
	}
	@Test void a01b_whitespaceVariants() throws IOException {
		for (var s : List.of("a=1\r", "a=1\rb", "\fa=b", "a\fb", "a\f=\fb", "\\\nx=1"))
			assertSameAsJdk(s);
	}
	@Test void a02_commentsAndBlanks() throws IOException {
		assertSameAsJdk("# c\n! c\n\n   \n  # c\na=1\n#x\\\nb=2");
		assertEquals(2, read("# c\na=1\n!c\\\nb=2\n", 100).size());
	}
	@Test void a03_continuation() throws IOException {
		assertSameAsJdk("a=1\\\n   2\\\n3\nb=x");
		assertSameAsJdk("a=1\\\\\nb=2");           // even backslashes: no continuation
		assertSameAsJdk("k\\\n  ey=v");
	}
	@Test void a04_escapes() throws IOException {
		assertSameAsJdk("a=\\t\\n\\r\\f\\\\\\=\\:\\#\\!\\ x");
		assertSameAsJdk("a\\ b\\=c\\:d=v");
		assertSameAsJdk("a=\\u0041\\u00e9\\u20AC");
		assertSameAsJdk("\\u0061=\\u0062");
		assertSameAsJdk("a=\\q\\z");
	}
	@Test void a05_unicodeRaw() throws IOException {
		assertSameAsJdk("café=€ 😀");
	}
	@Test void a06_emptyValuesAndNullMarker() throws IOException {
		var l = read("a=\nb\nc   \nd =  \n", 100);
		assertEquals(4, l.size());
		assertTrue(l.get(0).hasValue());
		assertEquals("", l.get(0).value());
		assertFalse(l.get(1).hasValue());
		assertFalse(l.get(2).hasValue());
		assertTrue(l.get(3).hasValue());
	}
	@Test void a07_lineNumbers() throws IOException {
		var l = read("# c\n\na=1\nb=2\\\n3\nc=4", 100);
		assertEquals(3, l.get(0).line());
		assertEquals(4, l.get(1).line());
		assertEquals(6, l.get(2).line());
	}
	@Test void a08_malformedUnicode() {
		for (var s : List.of("a=\\u12", "a=\\u12G4", "a\\u=1"))
			assertThrows(IOException.class, () -> read(s, 100), s);
	}
	@Test void a09_lineLengthCap() {
		assertThrows(IOException.class, () -> read("a=" + "x".repeat(50), 20));
		assertThrows(IOException.class, () -> read("a=xxxxxxxx\\\nyyyyyyyyyy\\\nzzzzzzzzzz", 20)); // logical cap
		assertDoesNotThrow(() -> read("a=" + "x".repeat(18), 20));
	}
	@Test void a10_trailingBackslashAtEof() throws IOException {
		assertEquals(1, read("a=1\\", 100).size());
		assertEquals("1", read("a=1\\", 100).get(0).value());
	}
}
