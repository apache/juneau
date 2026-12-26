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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.BasicTestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Additional lexical edge cases for the Ion text reader.
 */
class IonTextReaderEdges_Test extends TestBase {

	private static Object t(String text) throws Exception {
		return IonParser.DEFAULT.read(text, Object.class);
	}

	private static void bad(String text, String message) {
		assertThrowsWithMessage(ParseException.class, message, () -> IonParser.DEFAULT.read(text, Object.class));
	}

	private static void bad(String text) {
		assertThrows(ParseException.class, () -> IonParser.DEFAULT.read(text, Object.class));
	}

	@Test void a01_operatorsOnlyInSexp() throws Exception {
		bad("!", "Unexpected character");
		bad("[!]", "Unexpected character");
		bad("{a:!}", "Unexpected character");
		assertEquals(List.of("+", "-"), ((List<?>)t("(+ -)")).stream().map(Object::toString).toList());
	}

	@Test void a02_numberShapes() throws Exception {
		bad("1a23-1", "Invalid number");
		bad("-2007-02-23", "Invalid number");
		bad("12345x");
		assertEquals(255, t("0xFF"));
		assertEquals(255, t("0XFF"));
		assertEquals(3, t("0b11"));
		assertEquals(3, t("0B11"));
		assertEquals(-255, t("-0xFF"));
		assertEquals(-255, t("-0XFF"));
		assertEquals(-3, t("-0b11"));
		assertEquals(-3, t("-0B11"));
		assertEquals(255, t("0xF_F"));
		bad("0x_1", "Invalid number");
		bad("0x1_", "Invalid number");
		bad("0x1__2", "Invalid number");
		bad("0b12");
		assertEquals(0.0, t("0e0"));
		assertEquals(-0.0, t("-0e0"));
		bad("0d1x");
	}

	@Test void a03_quoteBoundaries() throws Exception {
		bad("'");
		assertEquals("", t("''"));
		bad("'''");
		bad("''''");
		bad("'' x");
		bad("''x");
		bad("{{ ''");
		bad("{{ '''");
		bad("{{ ''x");
		bad("{{ ' }}");
		bad("{'");
		bad("{''");
		bad("{'''");
		bad("{''x");
		bad("{'a'");
	}

	@Test void a04_surrogateEscapes() throws Exception {
		assertEquals("\uD83D\uDE00", t("\"\\uD83D\\uDE00\""));
		bad("\"\\uDC00\"", "Invalid surrogate escape");
		bad("\"\\uD800x\"", "Invalid surrogate escape");
		bad("\"\\uD800\\n\"", "Invalid surrogate escape");
		bad("\"\\uD800\\u0041\"", "Invalid surrogate escape");
		bad("\"\\uD800\\uD800\"", "Invalid surrogate escape");
	}

	@Test void a05_blobAlphabetAndWhitespace() throws Exception {
		assertArrayEquals(new byte[] {(byte)0xFB, (byte)0xFF, (byte)0xBF, 0x3F}, (byte[])t("{{ +/+/Pw== }}"));
		assertArrayEquals(new byte[] {1, 2, 3}, (byte[])t("{{\fAQ\u000BID\r\t\n}}"));
		bad("{{ A! }}", "Invalid base64 character");
		bad("{{ A-B }}", "Invalid base64 character");
		bad("{{ AQID", "Unterminated blob");
	}

	@Test void a06_topLevelWhitespace() throws Exception {
		assertEquals(1, t("\f1"));
		assertEquals(1, t("\u000B1"));
		assertEquals(1, t("\r1"));
		assertEquals(1, t("\t1"));
		assertEquals(1, t("1\f"));
	}

	@Test void a07_moreBranches() throws Exception {
		bad("(\u007F)");
		bad("(,)");
		bad("1-23-1", "Invalid number");
		bad("{@:1}");
		bad("{`:1}");
		bad("{|:1}");
		bad("{[:1}");
		assertEquals("\uE000", t("\"\\uE000\""));
		bad("\"\\uD800\\uE000\"", "Invalid surrogate escape");
		bad("{{ A~ }}", "Invalid base64 character");
		bad("{{ A: }}", "Invalid base64 character");
		bad("{{ A@ }}", "Invalid base64 character");
		bad("{{ A[ }}", "Invalid base64 character");
		bad("{{ A` }}", "Invalid base64 character");
	}

	@Test void a08_identsAndDigitsInBlob() throws Exception {
		assertEquals(List.of("Abc", "_x", "Z9"), t("[Abc,_x,Z9]"));
		assertArrayEquals(new byte[] {(byte)0xD7, (byte)0x6D, (byte)0xF8}, (byte[])t("{{ 1234 }}"));
	}
}
