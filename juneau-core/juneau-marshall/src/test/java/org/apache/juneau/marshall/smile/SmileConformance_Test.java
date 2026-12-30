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
package org.apache.juneau.marshall.smile;

import static org.apache.juneau.marshall.smile.SmileVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Byte-level conformance tests: every vector in {@link SmileVectors} was produced once by an independent Smile writer
 * and is committed as literal bytes.  Each vector is decoded to the expected value and, where this serializer's choices
 * match, the value is encoded back to the identical bytes.
 */
@SuppressWarnings({
	"unchecked" // Parser returns Object; cast to Map/List in tests.
})
class SmileConformance_Test extends TestBase {

	private static final SmileSerializer PLAIN = SmileSerializer.create().sharedNames(false).build();
	private static final SmileSerializer NAMES = SmileSerializer.DEFAULT;
	private static final SmileSerializer STRINGS = SmileSerializer.create().sharedStrings().build();
	private static final SmileSerializer RAW = SmileSerializer.create().sharedNames(false).rawBinary().build();

	private static Object decode(String hex) throws Exception {
		return SmileParser.DEFAULT.read(bytes(hex), Object.class);
	}

	private static void roundTrip(String hex, Object expected, SmileSerializer s) throws Exception {
		var actual = decode(hex);
		if (expected instanceof byte[] b)
			assertArrayEquals(b, (byte[])actual, hex);
		else
			assertEquals(expected, actual, hex);
		assertEquals(hex, hex(s.write(expected)), "encode " + hex);
	}

	private static Map<String,Object> map(Object...kv) {
		var m = new LinkedHashMap<String,Object>();
		for (var i = 0; i < kv.length; i += 2)
			m.put((String)kv[i], kv[i + 1]);
		return m;
	}

	private static String sha256(byte[] b) throws Exception {
		return hex(MessageDigest.getInstance("SHA-256").digest(b)).toLowerCase();
	}

	// ================================================================
	// Literals and numbers
	// ================================================================

	@Test
	void a01_literals() throws Exception {
		roundTrip(NULL, null, PLAIN);
		roundTrip(TRUE, true, PLAIN);
		roundTrip(FALSE, false, PLAIN);
		roundTrip(EMPTY_STRING, "", PLAIN);
	}

	@Test
	void a02_smallAndMediumIntegers() throws Exception {
		roundTrip(NUM_0, 0, PLAIN);
		roundTrip(NUM_1, 1, PLAIN);
		roundTrip(NUM_M1, -1, PLAIN);
		roundTrip(NUM_15, 15, PLAIN);
		roundTrip(NUM_M16, -16, PLAIN);
		roundTrip(NUM_16, 16, PLAIN);
		roundTrip(NUM_M17, -17, PLAIN);
		roundTrip(NUM_127, 127, PLAIN);
		roundTrip(NUM_128, 128, PLAIN);
		roundTrip(NUM_65535, 65535, PLAIN);
		roundTrip(INT_MAX, Integer.MAX_VALUE, PLAIN);
		roundTrip(INT_MIN, Integer.MIN_VALUE, PLAIN);
	}

	@Test
	void a03_longs() throws Exception {
		roundTrip(NUM_2_31, 2147483648L, PLAIN);
		roundTrip(NUM_M2_31_1, -2147483649L, PLAIN);
		roundTrip(LONG_MAX, Long.MAX_VALUE, PLAIN);
		roundTrip(LONG_MIN, Long.MIN_VALUE, PLAIN);
	}

	@Test
	void a04_floats() throws Exception {
		roundTrip(FLOAT_0, 0f, PLAIN);
		roundTrip(FLOAT_1_5, 1.5f, PLAIN);
		roundTrip(FLOAT_M3_25, -3.25f, PLAIN);
		roundTrip(FLOAT_MAX, Float.MAX_VALUE, PLAIN);
		assertTrue(Float.isNaN((Float)decode(FLOAT_NAN)));
		assertEquals(FLOAT_NAN, hex(PLAIN.write(Float.NaN)));
	}

	@Test
	void a05_doubles() throws Exception {
		roundTrip(DOUBLE_0, 0d, PLAIN);
		roundTrip(DOUBLE_1_5, 1.5d, PLAIN);
		roundTrip(DOUBLE_M3_25, -3.25d, PLAIN);
		roundTrip(DOUBLE_MAX, Double.MAX_VALUE, PLAIN);
		roundTrip(DOUBLE_MIN, Double.MIN_VALUE, PLAIN);
	}

	@Test
	void a06_bigNumbers() throws Exception {
		var bi = (BigInteger)decode(BIGINT);
		assertTrue(bi.bitLength() > 64);
		assertEquals(BIGINT, hex(PLAIN.write(bi)));
		var bn = (BigInteger)decode(BIGINT_NEG);
		assertEquals(-1, bn.signum());
		assertEquals(BIGINT_NEG, hex(PLAIN.write(bn)));
		var bd = (BigDecimal)decode(BIGDEC);
		assertEquals(BIGDEC, hex(PLAIN.write(bd)));
		var bdn = (BigDecimal)decode(BIGDEC_NEG_SCALE);
		assertTrue(bdn.scale() < 0);
		assertEquals(BIGDEC_NEG_SCALE, hex(PLAIN.write(bdn)));
	}

	// ================================================================
	// Strings
	// ================================================================

	@Test
	void b01_asciiStrings() throws Exception {
		roundTrip(STR_A1, ascii(1), PLAIN);
		roundTrip(STR_A2, ascii(2), PLAIN);
		roundTrip(STR_A32, ascii(32), PLAIN);
		roundTrip(STR_A33, ascii(33), PLAIN);
		roundTrip(STR_A64, ascii(64), PLAIN);
		roundTrip(STR_A65, ascii(65), PLAIN);
		roundTrip(STR_A66, ascii(66), PLAIN);
		roundTrip(STR_A100, ascii(100), PLAIN);
	}

	@Test
	void b02_unicodeStrings() throws Exception {
		roundTrip(STR_U2, uni(2), PLAIN);
		roundTrip(STR_U3, uni(3), PLAIN);
		roundTrip(STR_U32, uni(32), PLAIN);
		roundTrip(STR_U33, uni(33), PLAIN);
		roundTrip(STR_U34, uni(34), PLAIN);
		roundTrip(STR_U64, uni(64), PLAIN);
		roundTrip(STR_U65, uni(65), PLAIN);
		roundTrip(STR_U66, uni(66), PLAIN);
		roundTrip(STR_U100, uni(100), PLAIN);
	}

	@Test
	void b03_sixtyFiveByteUnicodeShortFormIsAcceptedOnRead() throws Exception {
		// 0xBF is the last short-Unicode token (65 bytes); conforming writers use the long form instead, readers accept both.
		var hex = "3A290A00BF" + "C3A9".repeat(32) + "61";
		assertEquals(uni(65), decode(hex));
	}

	// ================================================================
	// Binary
	// ================================================================

	@Test
	void c01_sevenBitBinary() throws Exception {
		roundTrip(BIN7_0, new byte[0], PLAIN);
		for (var n : new int[]{1, 2, 6, 7, 8, 13, 14, 15, 100}) {
			var hex = switch (n) {
				case 1 -> BIN7_1;
				case 2 -> BIN7_2;
				case 6 -> BIN7_6;
				case 7 -> BIN7_7;
				case 8 -> BIN7_8;
				case 13 -> BIN7_13;
				case 14 -> BIN7_14;
				case 15 -> BIN7_15;
				default -> BIN7_100;
			};
			roundTrip(hex, data(n), PLAIN);
		}
	}

	@Test
	void c02_rawBinary() throws Exception {
		roundTrip(BINRAW_0, new byte[0], RAW);
		roundTrip(BINRAW_1, data(1), RAW);
		roundTrip(BINRAW_7, data(7), RAW);
		roundTrip(BINRAW_100, data(100), RAW);
		roundTrip(R_BIN_3, data(3), RAW);
	}

	@Test
	void c03_bothBinaryFormsAcceptedRegardlessOfHeaderFlag() throws Exception {
		// Raw token under a header without the raw flag, and 7-bit token under a header with it.
		assertArrayEquals(data(3), (byte[])decode("3A290A00FD830B3055"));
		assertArrayEquals(data(1), (byte[])decode("3A290A04E8810501"));
	}

	// ================================================================
	// Containers and names
	// ================================================================

	@Test
	void d01_containers() throws Exception {
		roundTrip(EMPTY_OBJECT, map(), PLAIN);
		roundTrip(OBJ_A1, map("a", 1), PLAIN);
		roundTrip(OBJ_A1_BX, map("a", 1, "b", "x"), PLAIN);
		roundTrip(EMPTY_ARRAY, List.of(), PLAIN);
		roundTrip(ARR_1_2, List.of(1, 2), PLAIN);
		roundTrip(NESTED, List.of(List.of(1), List.of(2, List.of(3))), PLAIN);
		roundTrip(OBJ_EMPTY_NAME, map("", 1), PLAIN);
	}

	@Test
	void d02_asciiNames() throws Exception {
		roundTrip(OBJ_NAME_A1, map(ascii(1), 1), PLAIN);
		roundTrip(OBJ_NAME_A64, map(ascii(64), 1), PLAIN);
		roundTrip(OBJ_NAME_A65, map(ascii(65), 1), PLAIN);
		roundTrip(OBJ_NAME_A66, map(ascii(66), 1), PLAIN);
		roundTrip(OBJ_NAME_A200, map(ascii(200), 1), PLAIN);
	}

	@Test
	void d03_unicodeNames() throws Exception {
		roundTrip(OBJ_NAME_U2, map(uni(2), 1), PLAIN);
		roundTrip(OBJ_NAME_U56, map(uni(56), 1), PLAIN);
		roundTrip(OBJ_NAME_U57, map(uni(57), 1), PLAIN);
		roundTrip(OBJ_NAME_U58, map(uni(58), 1), PLAIN);
		roundTrip(OBJ_NAME_U59, map(uni(59), 1), PLAIN);
		roundTrip(OBJ_NAME_U100, map(uni(100), 1), PLAIN);
	}

	@Test
	void d04_fiftySevenByteUnicodeNameShortFormIsAcceptedOnRead() throws Exception {
		// 0xF7 is the last short-Unicode name token (57 bytes); conforming writers use the long form instead.
		var hex = "3A290A00FAF7" + "C3A9".repeat(28) + "61" + "C2FB";
		assertEquals(map(uni(57), 1), decode(hex));
	}

	// ================================================================
	// Shared names
	// ================================================================

	@Test
	void e01_sharedNames() throws Exception {
		roundTrip(N_OBJ_A1, map("a", 1), NAMES);
		var l = List.of(map("k", 0), map("k", 1), map("k", 2));
		roundTrip(N_ARR3_OBJ_K, l, NAMES);
	}

	@Test
	void e02_longNamesAreSharedToo() throws Exception {
		// The vectors write the same long name twice in one object (second use is a reference); a Map keeps the last value.
		for (var v : new String[][]{{N_REPEAT_NAME_A65, ascii(65)}, {N_REPEAT_NAME_A200, ascii(200)}, {N_REPEAT_NAME_U58, uni(58)}, {N_REPEAT_NAME_U100, uni(100)}})
			assertEquals(map(v[1], 2), decode(v[0]));
		// The writer registers long names too: the second object refers to the name instead of repeating it.
		var name = ascii(200);
		var b = NAMES.write(List.of(map(name, 1), map(name, 2)));
		assertTrue(b.length < 2 * name.length());
		assertEquals(List.of(map(name, 1), map(name, 2)), SmileParser.DEFAULT.read(b, Object.class));
	}

	@Test
	void e02b_nameLengthBoundariesAreSharedLikeTheReferenceWriter() throws Exception {
		// The reference writer back-references names of any length (see e02), so the 64/65 byte boundary that applies
		// to string values does not apply to names.  Each case: first use written in full, second use a one-byte reference.
		for (var name : new String[]{ascii(64), ascii(65), uni(32), uni(35), uni(70)}) {
			var b = NAMES.write(List.of(map(name, 1), map(name, 2)));
			var nameBytes = name.getBytes(StandardCharsets.UTF_8).length;
			assertTrue(b.length < 2 * nameBytes, "name of " + nameBytes + " bytes was repeated in full");
			assertEquals(List.of(map(name, 1), map(name, 2)), SmileParser.DEFAULT.read(b, Object.class));
		}
	}

	@Test
	void e03_seventyNamesUseTwoByteReferences() throws Exception {
		var o = new ArrayList<Object>();
		for (var r = 0; r < 2; r++) {
			var m = new LinkedHashMap<String,Object>();
			for (var i = 0; i < 70; i++)
				m.put("n" + i, 0);
			o.add(m);
		}
		var b = NAMES.write(o);
		assertEquals(N_NAMES_70_SHA256, sha256(b));
		assertEquals(o, SmileParser.DEFAULT.read(b, Object.class));
	}

	@Test
	void e04_nameTableResetsWhenFull() throws Exception {
		var first = new LinkedHashMap<String,Object>();
		for (var i = 0; i < 1100; i++)
			first.put("n" + i, 0);
		var second = new LinkedHashMap<String,Object>();
		for (var i : new int[]{0, 1050, 1099, 1023, 1024, 5})
			second.put("n" + i, 1);
		var o = List.of(first, second);
		var b = NAMES.write(o);
		assertEquals(N_NAMES_RESET_SHA256, sha256(b));
		assertEquals(o, SmileParser.DEFAULT.read(b, Object.class));
	}

	// ================================================================
	// Shared strings
	// ================================================================

	@Test
	void f01_sharedStringValues() throws Exception {
		roundTrip(S_ARR_ABAB, List.of("a", "b", "a", "b"), STRINGS);
	}

	@Test
	void f02_onlyShortStringsAreShared() throws Exception {
		roundTrip(S_REPEAT_A64, List.of(ascii(64), ascii(64)), STRINGS);
		roundTrip(S_REPEAT_A65, List.of(ascii(65), ascii(65)), STRINGS);
		roundTrip(S_REPEAT_U64, List.of(uni(64), uni(64)), STRINGS);
		roundTrip(S_REPEAT_U65, List.of(uni(65), uni(65)), STRINGS);
	}

	@Test
	void f03_seventyStringsUseLongReferences() throws Exception {
		var o = new ArrayList<Object>();
		for (var i = 0; i < 70; i++)
			o.add("v" + (i % 35));
		var b = STRINGS.write(o);
		assertEquals(S_STRINGS_70_SHA256, sha256(b));
		assertEquals(o, SmileParser.DEFAULT.read(b, Object.class));
	}

	@Test
	void f04_stringTableResetsWhenFull() throws Exception {
		var o = new ArrayList<Object>();
		for (var i = 0; i < 1100; i++)
			o.add("s" + i);
		for (var i : new int[]{0, 1050, 1099, 1023, 1024, 5, 1099})
			o.add("s" + i);
		var b = STRINGS.write(o);
		assertEquals(S_STRINGS_RESET_SHA256, sha256(b));
		assertEquals(o, SmileParser.DEFAULT.read(b, Object.class));
	}

	// ================================================================
	// Header and end marker
	// ================================================================

	@Test
	void g01_headerFlags() throws Exception {
		assertEquals("3A290A00", hex(PLAIN.write(null)).substring(0, 8));
		assertEquals("3A290A01", hex(NAMES.write(null)).substring(0, 8));
		assertEquals("3A290A03", hex(SmileSerializer.create().sharedStrings().build().write(null)).substring(0, 8));
		assertEquals("3A290A04", hex(RAW.write(null)).substring(0, 8));
	}

	@Test
	void g02_endMarker() throws Exception {
		var s = SmileSerializer.create().endMarker().build();
		assertEquals("3A290A01C2FF", hex(s.write(1)));
		assertEquals(1, SmileParser.DEFAULT.read(bytes("3A290A01C2FF"), Object.class));
		assertEquals(1, SmileParser.DEFAULT.read(bytes("3A290A01C2"), Object.class));
	}

	@Test
	void g03_jsonObjectSample() throws Exception {
		var m = (Map<String,Object>)SmileParser.DEFAULT.read(bytes(OBJ_A1_BX), Object.class);
		assertEquals(1, m.get("a"));
		assertEquals("x", m.get("b"));
	}
}
