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

import java.math.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link IonTextReader} driven through {@link IonParser}.
 */
@SuppressWarnings({
	"java:S1192" // Duplicated literals read more clearly inline than as constants.
})
class IonTextReader_Test extends TestBase {

	private static Object t(String text) throws Exception {
		return IonParser.DEFAULT.read(text, Object.class);
	}

	private static void bad(String text, String message) {
		assertThrowsWithMessage(ParseException.class, message, () -> IonParser.DEFAULT.read(text, Object.class));
	}

	private static void badMax(int max, String text, String message) {
		var p = IonParser.create().maxLength(max).build();
		assertThrowsWithMessage(ParseException.class, message, () -> p.read(text, Object.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Input framing
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_framing() throws Exception {
		assertEquals(1, t("\uFEFF1"));
		assertEquals(1, t("  \n\t 1 \n"));
		assertEquals(1, t("$ion_1_0 1"));
		assertEquals(List.of("$ion_1_1"), t("[$ion_1_1]"));
		assertEquals("$ion_1_1", t("a::$ion_1_1"));
		assertEquals("$ion_abc", t("$ion_abc"));
		bad("", "Unexpected end of Ion input");
		bad("   ", "Unexpected end of Ion input");
		bad("$ion_1_0", "Unexpected end of Ion input");
		bad("$ion_1_1 1", "Unsupported Ion version marker '$ion_1_1'");
		bad("$ion_2_0 1", "Unsupported Ion version marker '$ion_2_0'");
		bad("1 2", "Unexpected data after Ion root value");
		bad("1 /", "Unexpected data after Ion root value");
		bad("1 ]", "Unexpected data after Ion root value");
	}

	@Test void a02_comments() throws Exception {
		assertEquals(1, t("// c\n1"));
		assertEquals(1, t("// c\r1"));
		assertEquals(1, t("/* c ** / */ 1"));
		assertEquals(1, t("/**/1"));
		assertEquals(1, t("/*/ x */1"));
		assertEquals(1, t("1 // trailing"));
		assertEquals(1, t("1 /* trailing */"));
		assertEquals(List.of("a", "/", "b"), t("(a / b)"));
		assertEquals(List.of("a", "b"), t("(a /* c */ b)"));
		bad("/* open", "Unterminated comment");
		bad("/ 1", "Unexpected character '/'");
		bad("/", "Unexpected character '/'");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Scalars
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_nullsAndBools() throws Exception {
		assertNull(t("null"));
		for (var type : "null bool int float decimal timestamp symbol string clob blob list sexp struct".split(" "))
			assertNull(t("null." + type), type);
		assertEquals(true, t("true"));
		assertEquals(false, t("false"));
		assertTrue(Double.isNaN((Double)t("nan")));
		bad("null.foo", "Invalid null type 'null.foo'");
		bad("null.", "Invalid identifier start end of input");
		bad("null.1", "Invalid identifier start '1'");
	}

	@Test void b02_ints() throws Exception {
		assertEquals(0, t("0"));
		assertEquals(0, t("-0"));
		assertEquals(-1, t("-1"));
		assertEquals(1000, t("1_000"));
		assertEquals(31, t("0x1F"));
		assertEquals(-31, t("-0x1f"));
		assertEquals(65535, t("0xFF_FF"));
		assertEquals(5, t("0b101"));
		assertEquals(3, t("0B11"));
		assertEquals(-1, t("-0b1"));
		assertEquals(123456789012L, t("123456789012"));
		assertEquals(new BigInteger("123456789012345678901234567890"), t("123456789012345678901234567890"));
		bad("0x", "Invalid number '0x'");
		bad("-0x", "Invalid number '-0x'");
		bad("0x_1", "Invalid number '0x_1'");
		bad("0x1_", "Invalid number '0x1_'");
		bad("0x1__2", "Invalid number '0x1__2'");
		bad("0xg", "Invalid number '0xg'");
		bad("0b2", "Invalid number '0b2'");
		bad("012", "Invalid number '012'");
		bad("1__2", "Invalid number '1__2'");
		bad("1_", "Invalid number '1_'");
		bad("1a", "Invalid number '1a'");
		bad("-", "Unexpected character '-'");
		bad("+1", "Unexpected character '+'");
	}

	@Test void b03_decimalsAndFloats() throws Exception {
		assertEquals(new BigDecimal("1.5"), t("1.5"));
		assertEquals(new BigDecimal("1."), t("1."));
		assertEquals(new BigDecimal("1E+2"), t("1d2"));
		assertEquals(new BigDecimal("1E-2"), t("1D-2"));
		assertEquals(new BigDecimal("1.5E+3"), t("1.5d+3"));
		assertEquals(new BigDecimal("10.01"), t("1_0.0_1"));
		assertEquals(new BigDecimal("-0.5"), t("-0.5"));
		assertEquals(1500.0, t("1.5e3"));
		assertEquals(1.0, t("1e0"));
		assertEquals(-0.015, t("-1.5E-2"));
		assertEquals(Double.POSITIVE_INFINITY, t("+inf"));
		assertEquals(Double.NEGATIVE_INFINITY, t("-inf"));
		assertEquals(List.of(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY), t("[+inf,-inf]"));
		bad("1d", "Invalid number '1d'");
		bad("1e", "Invalid number '1e'");
		bad("1d99999999999", "Invalid decimal '1d99999999999'");
		bad("+infx", "Unexpected character '+'");
		bad("+i", "Unexpected character '+'");
		bad("-iz", "Unexpected character '-'");
	}

	@Test void b04_timestamps() throws Exception {
		assertEquals("2007T", t("2007T"));
		assertEquals("2007-02T", t("2007-02T"));
		assertEquals("2007-02-23", t("2007-02-23"));
		assertEquals("2007-02-23T", t("2007-02-23T"));
		assertEquals("2007-02-23T12:14Z", t("2007-02-23T12:14Z"));
		assertEquals("2007-02-23T12:14:33Z", t("2007-02-23T12:14:33Z"));
		assertEquals("2007-02-23T12:14:33.079-08:00", t("2007-02-23T12:14:33.079-08:00"));
		assertEquals("2007-02-23T12:14:33+05:30", t("2007-02-23T12:14:33+05:30"));
		assertEquals("2007-02-23T12:14:33-00:00", t("2007-02-23T12:14:33-00:00"));
		assertEquals("2008-02-29", t("2008-02-29"));
		bad("0000T", "Invalid timestamp '0000T'");
		bad("2007-13T", "Invalid timestamp '2007-13T'");
		bad("2007-00T", "Invalid timestamp '2007-00T'");
		bad("2007-02-30", "Invalid timestamp '2007-02-30'");
		bad("2007-02-00", "Invalid timestamp '2007-02-00'");
		bad("2007-02-23T24:00Z", "Invalid timestamp");
		bad("2007-02-23T12:60Z", "Invalid timestamp");
		bad("2007-02-23T12:14:60Z", "Invalid timestamp");
		bad("2007-02-23T12:14:33." + "1".repeat(101) + "Z", "Invalid timestamp");
		bad("2007-02-23T12:14:33+24:00", "Invalid timestamp");
		bad("2007-02-23T12:14:33+05:60", "Invalid timestamp");
		bad("2007-02-23T12:14", "Invalid timestamp");
		bad("2007x", "Invalid number '2007x'");
		assertEquals("2007-02-23T12:14:33." + "1".repeat(100) + "Z", t("2007-02-23T12:14:33." + "1".repeat(100) + "Z"));
	}

	@Test void b05_strings() throws Exception {
		assertEquals("abc", t("\"abc\""));
		assertEquals("", t("\"\""));
		assertEquals("\0\u0007\b\t\n\f\r\u000B\"'?\\/", t("\"\\0\\a\\b\\t\\n\\f\\r\\v\\\"\\'\\?\\\\\\/\""));
		assertEquals("A", t("\"\\x41\""));
		assertEquals("\u00e9", t("\"\\u00e9\""));
		assertEquals("\uD83D\uDE00", t("\"\\ud83d\\ude00\""));
		assertEquals("\uD83D\uDE00", t("\"\\U0001F600\""));
		assertEquals("ab", t("\"a\\\nb\""));
		assertEquals("ab", t("\"a\\\r\nb\""));
		assertEquals("ab", t("\"a\\\rb\""));
		assertEquals("\u00e9", t("\"\u00e9\""));
	}

	@Test void b05b_stringErrors() {
		bad("\"\\q\"", "Invalid escape 'q'");
		bad("\"\\", "Invalid escape end of input");
		bad("\"\\x4\"", "Invalid hex digit '\"' in escape");
		bad("\"\\xZZ\"", "Invalid hex digit 'Z' in escape");
		bad("\"\\u12", "Invalid hex digit end of input in escape");
		bad("\"\\u\u00e9\u00e9\u00e9\u00e9\"", "Invalid hex digit U+00E9 in escape");
		bad("\"\\ud83d\"", "Invalid surrogate escape");
		bad("\"\\ude00\"", "Invalid surrogate escape");
		bad("\"\\ud83d\\u0041\"", "Invalid surrogate escape");
		bad("\"\\ud83dx\"", "Invalid surrogate escape");
		bad("\"\\U00110000\"", "Invalid code point in escape");
		bad("\"\\U0000D800\"", "Invalid code point in escape");
		bad("\"abc", "Unterminated string");
		bad("\"a\nb\"", "Unescaped control character U+000A in string");
		bad("\"a\u0001b\"", "Unescaped control character U+0001 in string");
	}

	@Test void b06_longStrings() throws Exception {
		assertEquals("abc", t("'''abc'''"));
		assertEquals("", t("''''''"));
		assertEquals("ab", t("'''a''' '''b'''"));
		assertEquals("ab", t("'''a''' /* x */ // y\n '''b'''"));
		assertEquals("a'b''c", t("'''a'b''c'''"));
		assertEquals("a\nb\tc", t("'''a\nb\tc'''"));
		assertEquals("a\nb", t("'''a\r\nb'''"));
		assertEquals("a\nb", t("'''a\rb'''"));
		assertEquals("a\nb", t("'''a\\nb'''"));
		bad("'''a\u0001b'''", "Unescaped control character U+0001 in string");
		bad("'''abc", "Unterminated string");
		bad("'''a''", "Unterminated string");
		bad("'''a'", "Unterminated string");
		bad("'''a\\", "Invalid escape end of input");
	}

	@Test void b07_symbols() throws Exception {
		assertEquals("abc", t("abc"));
		assertEquals("_a$1", t("_a$1"));
		assertEquals("a b", t("'a b'"));
		assertEquals("", t("''"));
		assertEquals("a", t("'a'"));
		assertEquals("name", t("$4"));
		assertEquals("$ion_shared_symbol_table", t("$9"));
		assertEquals("$12a", t("$12a"));
		assertEquals("$", t("$"));
		bad("$0", "Symbol id $0 is not supported");
		bad("$10", "Unsupported symbol id '$10'");
		bad("$1234", "Unsupported symbol id '$1234'");
		assertEquals("é", t("'é'"));
		bad("'abc", "Unterminated string");
		bad("'a\nb'", "Unescaped control character U+000A in string");
	}

	@Test void b08_unexpectedCharacters() {
		bad("@", "Unexpected character '@'");
		bad("#", "Unexpected character '#'");
		bad("\u00e9", "Unexpected character U+00E9");
		bad("\u0001", "Unexpected character U+0001");
		bad("]", "Unexpected character ']'");
		bad(")", "Unexpected character ')'");
		bad("}", "Unexpected character '}'");
		bad(",", "Unexpected character ','");
		bad("[+]", "Unexpected character '+'");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Annotations
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_annotations() throws Exception {
		assertEquals(1, t("a::1"));
		assertEquals(2, t("a::b::2"));
		assertEquals(1, t("'x y'::1"));
		assertEquals(1, t("a:: 1"));
		assertEquals(1, t("a ::1"));
		assertEquals("b", t("a::b"));
		assertEquals("b c", t("a::'b c'"));
		assertEquals("x", t("a::\"x\""));
		assertEquals(List.of(1), t("a::[1]"));
		assertEquals(Map.of("k", 1), t("a::{k:b::1}"));
		assertEquals(Map.of("k", 1), t("{k:a::1}"));
		assertNull(t("a::null.int"));
		assertEquals("a", t("x::a"));
		bad("a:1", "Unexpected ':'");
		bad("a::", "Annotation without a value");
		bad("[a::]", "Annotation without a value");
		bad("[a::,1]", "Annotation without a value");
		bad("{x:a::}", "Annotation without a value");
		bad("(a::)", "Annotation without a value");
		assertEquals(1, t("a::".repeat(256) + "1"));
		bad("a::".repeat(257) + "1", "Too many annotations (maximum is 256)");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Lobs
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_blobs() throws Exception {
		assertArrayEquals(new byte[]{1, 2}, (byte[])t("{{ AQI= }}"));
		assertArrayEquals(new byte[]{1, 2}, (byte[])t("{{AQI=}}"));
		assertArrayEquals(new byte[]{1, 2}, (byte[])t("{{ AQ\n I= }}"));
		assertArrayEquals(new byte[0], (byte[])t("{{ }}"));
		bad("{{ A*B }}", "Invalid base64 character '*' in blob");
		bad("{{ AQI=", "Unterminated blob");
		bad("{{ A }}", "Invalid base64 in blob");
		bad("{{ AQI= }", "Expected '}}' to end blob");
		badMax(3, "{{ AQIDBAU= }}", "exceeds maximum");
	}

	@Test void d02_clobs() throws Exception {
		assertArrayEquals(new byte[]{'a', 'b', 'c'}, (byte[])t("{{ \"abc\" }}"));
		assertArrayEquals(new byte[]{'a', 'b'}, (byte[])t("{{ '''a''' '''b''' }}"));
		assertArrayEquals(new byte[]{(byte)0xFF, (byte)0xE9}, (byte[])t("{{ \"\\xFF\u00e9\" }}"));
		assertArrayEquals(new byte[0], (byte[])t("{{\"\"}}"));
		bad("{{ 'x' }}", "Invalid clob");
		bad("{{ \"\u20ac\" }}", "Invalid character in clob");
		bad("{{ \"a\" x }}", "Expected '}}' to end blob");
		bad("{{ \"a\" }", "Expected '}}' to end blob");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Containers
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_structs() throws Exception {
		assertEquals(Map.of(), t("{}"));
		assertEquals(Map.of("a", 1, "b", 2), t("{a:1, b:2}"));
		assertEquals(Map.of("a b", 1), t("{ \"a b\" : 1 }"));
		assertEquals(Map.of("a", 1), t("{'a':1}"));
		assertEquals(Map.of("ab", 1), t("{'''a''' '''b''':1}"));
		assertEquals(Map.of("name", 1), t("{$4:1}"));
		assertEquals(Map.of("a", 2), t("{a:1,a:2}"));
		assertEquals(Map.of("a", Map.of("b", List.of(1))), t("{a:{b:[1]}}"));
		assertEquals(Map.of("a", 1), t("{a /*c*/ : /*d*/ 1 /*e*/ }"));
		bad("{a:1,}", "Trailing comma in struct");
		bad("{,}", "Unexpected ',' in struct");
		bad("{a:1 b:2}", "Expected ',' or '}' but found 'b'");
		bad("{a 1}", "Expected ':' after field name but found '1'");
		bad("{a::1}", "Unexpected '::' after field name");
		bad("{1:2}", "Invalid field name start '1'");
		bad("{a:1", "Unterminated struct");
		bad("{", "Unterminated struct");
		bad("{a:1,", "Unterminated struct");
		bad("{a:}", "Unexpected character '}'");
		bad("{a", "Expected ':' after field name but found end of input");
	}

	@Test void e02_lists() throws Exception {
		assertEquals(List.of(), t("[]"));
		assertEquals(List.of(1, 2), t("[1,2]"));
		assertEquals(List.of(1, 2), t("[ 1 , 2 ]"));
		assertEquals(List.of(List.of()), t("[[]]"));
		bad("[1,]", "Trailing comma in list");
		bad("[,]", "Unexpected ',' in list");
		bad("[1 2]", "Expected ',' or ']' but found '2'");
		bad("[1", "Unterminated list");
		bad("[", "Unterminated list");
		bad("[1,", "Unterminated list");
	}

	@Test void e03_sexps() throws Exception {
		assertEquals(List.of(), t("()"));
		assertEquals(List.of("a", "b", 1), t("(a b 1)"));
		assertEquals(List.of("a", "+", "b"), t("(a+b)"));
		assertEquals(List.of("+", -1), t("(+ -1)"));
		assertEquals(List.of("a", ".", "b"), t("(a.b)"));
		assertEquals(List.of(Double.POSITIVE_INFINITY), t("(+inf)"));
		assertEquals(List.of(Double.NEGATIVE_INFINITY), t("(-inf)"));
		assertEquals(List.of("+", "infx"), t("(+infx)"));
		assertEquals(List.of(">=", 1), t("(>= 1)"));
		assertEquals(List.of(List.of("a")), t("((a))"));
		bad("(a", "Unterminated s-expression");
		bad("(", "Unterminated s-expression");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Length limits
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_maxLength() throws Exception {
		badMax(4, "\"abcde\"", "exceeds maximum");
		badMax(4, "'abcde'", "exceeds maximum");
		badMax(4, "'''abcde'''", "exceeds maximum");
		badMax(4, "abcde", "exceeds maximum");
		badMax(4, "123456", "exceeds maximum");
		badMax(4, "(+ <=>=>=)", "exceeds maximum");
		var p = IonParser.create().maxLength(0).build();
		assertEquals("a".repeat(100), p.read("\"" + "a".repeat(100) + "\"", Object.class));
		var q = IonParser.create().maxLength(5).build();
		assertEquals("abcde", q.read("\"abcde\"", Object.class));
	}
}
