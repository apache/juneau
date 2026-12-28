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

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that collapsed values are escaped like any other value and stay readable by {@link Properties#load}.
 */
class JavaPropsCollapse_Escaping_Test extends TestBase {

	public static class Strings {
		public List<String> l = List.of("a\\b", "x'y", "x\"y", "k=v", "k:v", "#c", "!c", "  lead", "trail  ", "", "line\nbreak", "tab\there", "café", "😀");
	}

	public static class Backslash {
		public List<String> l = List.of("a\\b");
	}

	public static class Two {
		public List<Integer> a = List.of(1);
		public Map<String,String> b = Map.of("k", "v\nw");
		public String c = "scalar";
	}

	private static JavaPropsSerializer ser(boolean ascii, boolean spaced) {
		return JavaPropsSerializer.create().collapseValues().asciiEscape(ascii).spacedSeparator(spaced).build();
	}

	@Test void a01_escapingMatrix() throws Exception {
		var expected = Json5Serializer.DEFAULT.write(new Strings().l);
		for (var ascii : new boolean[]{false, true}) {
			for (var spaced : new boolean[]{false, true}) {
				var text = ser(ascii, spaced).write(new Strings());
				var p = new Properties();
				p.load(new StringReader(text));
				assertEquals(1, p.size());
				assertEquals(expected, p.getProperty("l"), "ascii=" + ascii + " spaced=" + spaced);
				if (ascii) {
					for (var c : text.toCharArray())
						assertTrue(c <= 0x7E, "char " + (int)c);
				}
			}
		}
	}

	@Test void a02_backslashDoubling() throws Exception {
		var j = Json5Serializer.DEFAULT.write(new Backslash().l);
		assertTrue(j.contains("\\\\"), j);
		var line = ser(false, false).write(new Backslash());
		assertTrue(line.contains("\\\\\\\\"), line);
	}

	@Test void a03_oneLinePerCollapsedValue() throws Exception {
		var text = ser(false, false).write(new Two());
		var lines = text.split("\n", -1);
		assertEquals(4, lines.length);   // a, b, c and the trailing empty string
		assertEquals("", lines[3]);
		assertTrue(lines[1].startsWith("b="));
		assertTrue(lines[1].contains("\\n"), lines[1]);   // the newline inside the value is escaped, not written raw
	}

	@Test void b01_conformancePropertiesLoad() throws Exception {
		var text = ser(false, false).write(new Two());
		var p = new Properties();
		p.load(new StringReader(text));
		assertEquals(Set.of("a", "b", "c"), p.keySet());
		assertEquals("[1]", p.getProperty("a"));
		assertEquals(Json5Serializer.DEFAULT.write(new Two().b), p.getProperty("b"));
		assertEquals("scalar", p.getProperty("c"));
	}

	@Test void b02_conformanceIso88591() throws Exception {
		var text = ser(true, false).write(new Strings());
		assertEquals(text, new String(text.getBytes(ISO_8859_1), ISO_8859_1));
	}

	public static class Big {
		public List<String> l = Collections.nCopies(200_000, "abcde");
	}

	@Test void b03_longValueExceedsParserDefault() throws Exception {
		var text = ser(false, false).write(new Big());
		assertTrue(text.length() > JavaPropsParser.DEFAULT_MAX_LINE_LENGTH);
		var e = assertThrows(ParseException.class, () -> JavaPropsParser.DEFAULT.read(text, Map.class));
		assertTrue(e.getMessage().contains("maxLineLength") || e.getMessage().contains("1048576"), e.getMessage());
		var unlimited = JavaPropsParser.create().maxLineLength(0).build();
		assertEquals(1, ((Map<?,?>)unlimited.read(text, Map.class)).size());
	}
}
