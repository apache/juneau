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

class JavaPropsWriter_Test {

	private static String w(boolean ascii, boolean spaced, String k, String v) throws IOException {
		var sw = new StringWriter();
		new JavaPropsWriter(sw, ascii, spaced).entry(k, v);
		return sw.toString();
	}

	@Test void a01_plain() throws IOException {
		assertEquals("a.b=c\n", w(false, false, "a.b", "c"));
		assertEquals("a.b = c\n", w(false, true, "a.b", "c"));
	}
	@Test void a02_keyEscapes() throws IOException {
		assertEquals("a\\ b\\=c\\:d\\#e\\!f=v\n", w(false, false, "a b=c:d#e!f", "v"));
		assertEquals("a\\\\b=v\n", w(false, false, "a\\b", "v"));
	}
	@Test void a03_valueEscapes() throws IOException {
		assertEquals("k=\\ lead\\ttab\\nnl\\r\\f\\\\\n", w(false, false, "k", " lead\ttab\nnl\r\f\\"));
		assertEquals("k=a b c\n", w(false, false, "k", "a b c"));
		assertEquals("k=\\u0001\\u007F\n", w(false, false, "k", "\u0001\u007f"));
	}
	@Test void a04_unicode() throws IOException {
		assertEquals("k=café\n", w(false, false, "k", "café"));
		assertEquals("k=caf\\u00E9\\uD83D\\uDE00\n", w(true, false, "k", "café😀"));
	}
	@Test void a05_nullWritesKeyOnly() throws IOException {
		assertEquals("k\n", w(false, false, "k", null));
	}
	@Test void a06_roundTripThroughJdk() throws IOException {
		var cases = List.of("", " ", "  x  ", "a=b", "\\", "line1\nline2", "café € 😀", "\u0000\u001f", "#not a comment", "!x");
		for (var ascii : new boolean[]{false, true}) {
			for (var v : cases) {
				var line = w(ascii, false, "k e:y", v);
				var p = new Properties();
				p.load(new StringReader(line));
				assertEquals(v, p.getProperty("k e:y"), "ascii=" + ascii + " value=[" + v + "]");
			}
		}
	}
	@Test void a07_emptyKey() throws IOException {
		assertEquals("=v\n", w(false, false, "", "v"));
	}
}
