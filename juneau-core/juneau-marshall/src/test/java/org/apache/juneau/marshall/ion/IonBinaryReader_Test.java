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
import static org.apache.juneau.marshall.ion.IonVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link IonBinaryReader} driven through {@link IonBinaryParser}.
 *
 * <p>
 * Every byte sequence is derived by hand from the Ion 1.0 specification (see {@link IonVectors}).
 */
@SuppressWarnings({
	"java:S1192" // Duplicated literals read more clearly inline than as constants.
})
class IonBinaryReader_Test extends TestBase {

	private static Object p(String body) throws Exception {
		return IonBinaryParser.DEFAULT.read(bytes(IVM + body), Object.class);
	}

	private static Object raw(String hex) throws Exception {
		return IonBinaryParser.DEFAULT.read(bytes(hex), Object.class);
	}

	private static void bad(String body, String message) {
		var input = bytes(IVM + body);
		assertThrowsWithMessage(IOException.class, message, () -> IonBinaryParser.DEFAULT.read(input, Object.class));
	}

	private static void badRaw(String hex, String message) {
		var input = bytes(hex);
		assertThrowsWithMessage(IOException.class, message, () -> IonBinaryParser.DEFAULT.read(input, Object.class));
	}

	private static String varUInt(int v) {
		return v < 128 ? f("%02X", 0x80 | v) : f("%02X%02X", v >> 7, 0x80 | (v & 0x7F));
	}

	// Type nibble plus a length: inline below 14, otherwise 'E' and a VarUInt.
	private static String hdr(char type, int len) {
		return len < 14 ? type + Integer.toHexString(len).toUpperCase() : type + "E" + varUInt(len);
	}

	private static String ts(String body) {
		return hdr('6', body.length() / 2) + body;
	}

	// A local symbol table (first symbol id 10), optionally appending to the current one.
	private static String table(boolean append, String... symbols) {
		var entries = new StringBuilder();
		for (var s : symbols)
			entries.append(hdr('8', s.length())).append(hex(s.getBytes(StandardCharsets.UTF_8)));
		var fields = (append ? "86" + "7103" : "") + "87" + hdr('B', entries.length() / 2) + entries;
		var st = hdr('D', fields.length() / 2) + fields;
		return hdr('E', 2 + st.length() / 2) + "8183" + st;
	}

	private static String table(String... symbols) {
		return table(false, symbols);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Version marker
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_versionMarker() throws Exception {
		assertEquals(1, raw(IVM + BODY_INT_1));
		assertEquals(1, raw(IVM + IVM + BODY_INT_1));
		badRaw(BODY_INT_1, "Invalid Ion binary version marker");
		badRaw("E00200EA" + BODY_INT_1, "Invalid Ion binary version marker");
		badRaw("E00100EB" + BODY_INT_1, "Invalid Ion binary version marker");
		badRaw("E00101EA" + BODY_INT_1, "Unsupported Ion version 1.1");
		badRaw(IVM + "E00101EA" + BODY_INT_1, "Unsupported Ion version 1.1");
		badRaw("", "Unexpected end of Ion input");
		badRaw("E001", "Unexpected end of Ion input");
		badRaw(IVM, "Unexpected end of Ion input");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Scalars
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_nulls() throws Exception {
		for (var t : "0123456789ABCD".toCharArray())
			assertNull(p(t + "F"), "type " + t);
	}

	@Test void b02_bools() throws Exception {
		assertEquals(true, p(BODY_TRUE));
		assertEquals(false, p(BODY_FALSE));
		bad("12", "Invalid bool length 2");
	}

	@Test void b03_ints() throws Exception {
		assertEquals(0, p(BODY_INT_0));
		assertEquals(1, p(BODY_INT_1));
		assertEquals(-1, p(BODY_INT_NEG1));
		assertEquals(255, p(BODY_INT_255));
		assertEquals(256, p(BODY_INT_256));
		assertEquals(-300, p(BODY_INT_NEG300));
		assertEquals(Integer.MAX_VALUE, p("247FFFFFFF"));
		assertEquals(-Integer.MAX_VALUE, p("347FFFFFFF"));
		assertEquals(Integer.MIN_VALUE, p("3480000000"));
		assertEquals(2147483648L, p("2480000000"));
		assertEquals(4294967296L, p("250100000000"));
		assertEquals(Long.MAX_VALUE, p("287FFFFFFFFFFFFFFF"));
		assertEquals(BigInteger.ONE.shiftLeft(63), p("288000000000000000"));
		assertEquals(BigInteger.ONE.shiftLeft(64), p("29" + "01" + "00".repeat(8)));
		assertEquals(BigInteger.ONE.shiftLeft(72).negate(), p("3A" + "01" + "00".repeat(9)));
		bad("30", "Negative zero integer");
		bad("3100", "Negative zero integer");
		bad("F0", "Invalid Ion type code 0xF");
	}

	@Test void b04_floats() throws Exception {
		assertEquals(0.0, p(BODY_FLOAT_0));
		assertEquals(1.5, p(BODY_FLOAT_1_5));
		assertEquals(1.5, p("443FC00000"));
		assertEquals(Double.POSITIVE_INFINITY, p("487FF0000000000000"));
		assertTrue(Double.isNaN((Double)p("487FF8000000000000")));
		bad("4100", "Invalid float length 1");
		bad("420000", "Invalid float length 2");
	}

	@Test void b05_decimals() throws Exception {
		assertEquals(BigDecimal.ZERO, p("50"));
		assertEquals(new BigDecimal("0.5"), p("52C105"));
		assertEquals(new BigDecimal("-0.5"), p("52C185"));
		assertEquals(new BigDecimal("5E+1"), p("528105"));
		assertEquals(new BigDecimal("12345.6789"), p(BODY_DECIMAL_12345_6789));
		assertEquals(new BigDecimal("0.0"), p("51C1"));
		bad("55" + "0800000080", "Decimal exponent out of range");
		bad("55" + "4800000080", "Decimal exponent out of range");
		bad("5E8C" + "01".repeat(11) + "81", "Ion VarInt too large");
	}

	@Test void b06_strings() throws Exception {
		assertEquals("", p(BODY_STR_EMPTY));
		assertEquals("a", p(BODY_STR_A));
		assertEquals("a".repeat(14), p(BODY_STR_14));
		assertEquals("é", p("82C3A9"));
		assertEquals("😀", p("84F09F9880"));
		bad("81FF", "Invalid UTF-8 in Ion string");
		bad("8E8F" + "FF".repeat(15), "Invalid UTF-8 in Ion string");
	}

	@Test void b07_symbols() throws Exception {
		assertEquals("name", p("7104"));
		assertEquals("name", p("720004"));
		assertEquals("$ion_1_0", p("7102"));
		assertEquals("$ion_shared_symbol_table", p("7109"));
		assertEquals("abc", p(table("abc") + "710A"));
		bad("70", "Symbol id 0 has unknown text");
		bad("710A", "Unknown symbol id 10");
		bad("750000000001", "Invalid symbol id length 5");
		bad("7E8F" + "00".repeat(15), "Invalid symbol id length 15");
	}

	@Test void b08_blobs() throws Exception {
		assertArrayEquals(new byte[]{1, 2}, (byte[])p(BODY_BLOB_0102));
		assertArrayEquals(new byte[]{1, 2}, (byte[])p("920102"));
		assertArrayEquals(new byte[0], (byte[])p("A0"));
		assertArrayEquals(new byte[14], (byte[])p("AE8E" + "00".repeat(14)));
	}

	@Test void b09_varUIntTooLarge() {
		bad("8E" + "01".repeat(10) + "81", "Ion VarUInt too large");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Timestamps
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_timestampPrecisions() throws Exception {
		assertEquals("2007T", p(ts("800FD7")));
		assertEquals("2007-02T", p(ts("800FD782")));
		assertEquals("2007-02-23", p(ts("800FD78297")));
		assertEquals("2007-02-23T12:14-08:00", p(ts("43E00FD78297948E")));
		assertEquals("2007-02-23T12:14:33Z", p(ts("800FD78297" + "8C8E" + "A1")));
		assertEquals("2007-02-23T12:14:33.079Z", p(ts("800FD78297" + "8C8E" + "A1" + "C34F")));
		assertEquals("2007-02-23T12:14:33.005Z", p(ts("800FD78297" + "8C8E" + "A1" + "C305")));
		assertEquals("2007-02-23T12:14:33-00:00", p(ts("C00FD78297" + "8C8E" + "A1")));
		assertEquals("2007-02-23T12:14:33+05:30", p(ts("02CA0FD78297" + "86AC" + "A1")));
		assertEquals("2007-02-23T12:14:33Z", p(ts("800FD78297" + "8C8E" + "A1" + "80")));
	}

	@Test void c02_timestampErrors() {
		bad(ts("80" + "80"), "Invalid timestamp year 0");
		bad(ts("80" + "4E90"), "Invalid timestamp year 10000");
		bad(ts("0BDC" + "0FD7"), "Invalid timestamp offset");
		bad(ts("800FD7" + "80"), "Invalid timestamp month 0");
		bad(ts("800FD7" + "8D"), "Invalid timestamp month 13");
		bad(ts("800FD78297" + "8C"), "Timestamp has an hour without a minute");
		bad(ts("800FD78297" + "988E"), "Invalid timestamp time");
		bad(ts("800FD78297" + "8CBC"), "Invalid timestamp time");
		bad(ts("800FD78297" + "8C8E" + "BC"), "Invalid timestamp second 60");
		bad(ts("800FD7829E" + "8080"), "Invalid timestamp date");
		bad(ts("800FD78297" + "8C8E" + "A1" + "8101"), "Invalid timestamp fraction");
		bad(ts("800FD78297" + "8C8E" + "A1" + "C381"), "Invalid timestamp fraction");
		bad(ts("800FD78297" + "8C8E" + "A1" + "40E5" + "01"), "Invalid timestamp fraction");
		bad(ts("800FD78297" + "8C8E" + "A1" + "C10A"), "Invalid timestamp fraction");
		bad(ts("BC4E8F8C9F97BB"), "Invalid timestamp year 10000");
		bad(ts("FC81818180" + "80"), "Invalid timestamp year 0");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Containers
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_lists() throws Exception {
		assertEquals(List.of(), p(BODY_LIST_EMPTY));
		assertEquals(List.of(1, 2), p(BODY_LIST_1_2));
		assertEquals(List.of(1, 2), p("C42101" + "2102"));
		assertEquals(List.of(List.of()), p("B1B0"));
		assertEquals(Collections.nCopies(14, 0), p("BE8E" + "20".repeat(14)));
		assertEquals(List.of(1), p("B4" + "00" + "2101" + "00"));
		assertEquals(List.of(1), p("B4" + "01FF" + "2101"));
	}

	@Test void d02_structs() throws Exception {
		assertEquals(Map.of(), p(BODY_STRUCT_EMPTY));
		assertEquals(Map.of("name", 1), p("D3" + "84" + "2101"));
		assertEquals(Map.of("name", 1), p(BODY_SORTED_STRUCT));
		assertEquals(Map.of("name", 1), p("D6" + "842101" + "8401FF"));
		assertEquals(Map.of("name", 1), p("D5" + "842101" + "8400"));
		assertEquals(Map.of("a", 1), p(table("a", "b") + "D38A2101"));
		assertEquals(Map.of("b", 1), p(table("a") + table("b") + "D38A2101"));
		assertEquals(Map.of("a", 1, "b", 2), p(table("a") + table(true, "b") + "D68A21018B2102"));
		assertEquals(Map.of("name", Map.of("name", 1)), p("D5" + "84" + "D3842101"));
		assertEquals(Map.of("name", List.of()), p("D2" + "84" + "B0"));
	}

	@Test void d03_longStruct() throws Exception {
		var sb = new StringBuilder();
		var expected = new LinkedHashMap<String,Object>();
		for (var i = 0; i < 5; i++) {
			sb.append("84").append("2101");
			expected.put("name", 1);
		}
		assertEquals(expected, p(hdr('D', 15) + sb));
	}

	@Test void d04_pulls() throws Exception {
		try (var r = reader(bytes(IVM + "D3842101"))) {
			assertEquals(IonKind.START_STRUCT, r.next());
			assertEquals("name", r.nextName());
			assertEquals(IonKind.INT, r.next());
			assertEquals(1, r.value());
			assertNull(r.nextName());
			r.readEnd();
		}
		try (var r = reader(bytes(IVM + "B22101"))) {
			assertEquals(IonKind.START_LIST, r.next());
			assertTrue(r.hasNextElement());
			assertEquals(IonKind.INT, r.next());
			assertFalse(r.hasNextElement());
			r.readEnd();
		}
	}

	@SuppressWarnings({
		"resource" // The reader is returned to the caller, who closes it.
	})
	private static IonBinaryReader reader(byte[] b) throws Exception {
		var r = new IonBinaryReader(new ParserPipe(b));
		r.readHeader();
		return r;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Container and length errors
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_lengthErrors() {
		bad("B4" + "B9" + "2101", "exceeds enclosing container");
		bad("B3" + "03FF", "exceeds enclosing container");
		bad("D2" + "04" + "05", "Container length mismatch");
		bad("D1" + "81" + "84", "Container length mismatch");
		bad("B2" + "8E" + "01", "Container length mismatch");
		bad("D1" + "80", "Invalid sorted struct length");
		bad("D2" + "8F20", "Unknown symbol id 15");
		bad("D2" + "8020", "Symbol id 0 has unknown text");
	}

	@Test void e02_trailingData() throws Exception {
		assertEquals(1, p(BODY_INT_1 + "00"));
		assertEquals(1, p(BODY_INT_1 + "01FF"));
		bad(BODY_INT_1 + BODY_INT_1, "Unexpected data after Ion root value");
		bad(BODY_INT_1 + "0F", "Unexpected data after Ion root value");
		bad(BODY_INT_1 + "E00100EA", "Unexpected data after Ion root value");
		bad(BODY_INT_1 + "0E", "Unexpected end of Ion input");
		bad("00", "Unexpected end of Ion input");
		assertEquals(1, p("00" + BODY_INT_1));
		assertEquals(1, p("01FF" + BODY_INT_1));
	}

	@Test void e03_truncationAtEveryPrefix() {
		var docs = List.of(
			DOC_STRUCT_A_1,
			doc(BODY_LIST_1_2),
			doc(BODY_STR_14),
			doc(BODY_DECIMAL_12345_6789),
			doc(BODY_FLOAT_1_5),
			doc(ts("43E00FD78297948E")),
			doc(BODY_BLOB_0102),
			doc(BODY_ANNOTATED_INT),
			doc(BODY_SORTED_STRUCT)
		);
		for (var d : docs) {
			var all = bytes(d);
			for (var n = 0; n < all.length; n++) {
				var prefix = Arrays.copyOf(all, n);
				assertThrows(IOException.class, () -> IonBinaryParser.DEFAULT.read(prefix, Object.class), "prefix " + n + " of " + d);
			}
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Annotations
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_annotations() throws Exception {
		assertEquals(1, p(BODY_ANNOTATED_INT));
		assertNull(p("E3" + "8184" + "0F"));
		assertEquals(List.of(1), p("E5" + "8184" + "B2" + "2101"));
		assertEquals(Map.of("name", 0), p("E5" + "8184" + "D2" + "8420"));
		assertEquals(1, p("E5" + "82" + "84" + "84" + "2101"));
		assertEquals(List.of(Map.of("name", 0)), p("B6" + "E5" + "8183" + "D2" + "8420"));
		assertEquals(1, p("E4" + "8183" + "2101"));
		assertNull(p("E3" + "8183" + "DF"));
	}

	@Test void f02_annotationErrors() {
		bad("E1" + "00", "Invalid annotation wrapper");
		bad("EF", "Invalid annotation wrapper");
		bad("E3" + "80" + "84" + "0F", "Invalid annotation length");
		bad("E3" + "85" + "84" + "0F", "Invalid annotation length");
		bad("E4" + "81" + "84" + "E3", "Nested annotation wrapper");
		bad("E3" + "81" + "84" + "00", "Padding inside annotation wrapper");
		bad("E5" + "81" + "84" + "2101", "Container length mismatch");
		bad("E5" + "81" + "01" + "84" + "0F", "Container length mismatch");
		bad("E5" + "81" + "84" + "0F" + "00", "Container length mismatch");
		bad("E6" + "81" + "84" + "B1" + "21", "Container length mismatch");
		bad("E4" + "81" + "8F" + "2101", "Unknown symbol id 15");
		bad("E5" + "81" + "83" + "D0" + "00", "Container length mismatch");
		bad("EE" + varUInt(260) + varUInt(257) + "84".repeat(257) + "0F", "Too many annotations (maximum 256)");
	}

	//------------------------------------------------------------------------------------------------------------------
	// Symbol tables
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_symbolTableOtherFields() throws Exception {
		var fields = "88" + "2105"              // max_id
			+ "84" + "11"                         // bool field
			+ "85" + "D1" + "82" + "8420"         // sorted struct field
			+ "85" + "D0"                         // empty struct field
			+ "85" + "DF"                         // null struct field
			+ "86" + "0F"                         // null imports
			+ "86" + "7F"                         // null symbol
			+ "86" + "7104"                       // imports as an unrelated symbol
			+ "87" + "BF"                         // null symbols list
			+ "87" + "2105"                       // symbols as an int
			+ "86" + "BF"                         // null imports list
			+ "8A" + "01" + "FF"                  // padding
			+ "87" + "B3" + "8161" + "80";        // symbols: "a" and ""
		var st = hdr('D', fields.length() / 2) + fields;
		var doc = hdr('E', 2 + st.length() / 2) + "8183" + st;
		assertEquals("a", p(doc + "710A"));
		assertEquals("", p(doc + "710B"));
		bad(doc + "710C", "Unknown symbol id 12");
	}

	@Test void g02_symbolTableErrors() {
		var imports = "86" + "B0" + "87" + "B0";
		var st = hdr('D', imports.length() / 2) + imports;
		bad(hdr('E', 2 + st.length() / 2) + "8183" + st + "0F", "Shared symbol table imports are not supported");
		bad(tableWith("87" + "B2" + "2101"), "Invalid symbol table entry");
		bad(tableWith("87" + "B1" + "8F"), "Invalid symbol table entry");
		bad(tableWith("87" + "B2" + "81FF"), "Invalid UTF-8");
	}

	private static String tableWith(String fields) {
		var st = hdr('D', fields.length() / 2) + fields;
		return hdr('E', 2 + st.length() / 2) + "8183" + st + "0F";
	}

	@Test void g03_maxSymbols() throws Exception {
		var cap = IonBinaryParser.create().maxSymbols(1).build();
		assertEquals("a", cap.read(bytes(IVM + table("a") + "710A"), Object.class));
		var twoSymbols = bytes(IVM + table("a", "b") + "710A");
		assertThrowsWithMessage(IOException.class, "Symbol table size exceeds maximum allowed 1", () -> cap.read(twoSymbols, Object.class));
		var appended = bytes(IVM + table("a") + table(true, "b") + "710A");
		assertThrowsWithMessage(IOException.class, "Symbol table size exceeds maximum allowed 1", () -> cap.read(appended, Object.class));
		var none = IonBinaryParser.create().maxSymbols(0).build();
		assertEquals("b", none.read(bytes(IVM + table("a", "b") + "710B"), Object.class));
	}

	@Test void g04_maxLengthOnSymbol() {
		var cap = IonBinaryParser.create().maxLength(2).build();
		var input = bytes(IVM + table("abc") + "710A");
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(input, Object.class));
	}

	@Test void g05_resetOnVersionMarker() {
		bad(table("a") + "E00100EA" + "710A", "Unknown symbol id 10");
	}
}
