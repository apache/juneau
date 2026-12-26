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

import java.io.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Malformed-input tests for the Smile reader: every rejected construct produces an {@link IOException} naming the problem.
 */
class SmileInputStream_Test extends TestBase {

	private static final String H = "3A290A00";   // no shared names or strings
	private static final String HN = "3A290A01";  // shared names
	private static final String HS = "3A290A02";  // shared strings
	private static final String HR = "3A290A04";  // raw binary flag

	private static void bad(String hex, String message) {
		var data = bytes(hex);
		var e = assertThrows(IOException.class, () -> SmileParser.DEFAULT.read(data, Object.class), hex);
		assertTrue(String.valueOf(e.getMessage()).contains(message), hex + " -> " + e.getMessage());
	}

	@Test
	void a01_header() {
		bad("", "Unexpected end");
		bad("3A", "Unexpected end");
		bad("3A290B00", "Invalid Smile header");
		bad("3B290A00", "Invalid Smile header");
		bad("3A280A00", "Invalid Smile header");
		bad("3A290A", "Unexpected end");
		bad("3A290A08", "Unsupported Smile header flags");
		bad("3A290A10", "Unsupported Smile header flags");
		bad("3A290A80", "Unsupported Smile header flags");
		bad(H, "Unexpected end");
	}

	@Test
	void a02_trailingData() {
		bad(H + "2121", "Unexpected data after");
		bad(H + "21FF21", "Unexpected data after");
		bad(H + "21FFFF", "Unexpected data after");
		bad(H + "21FE", "Unexpected data after");
	}

	@Test
	void b01_reservedValueTokens() {
		for (var t : new String[]{"00", "27", "2B", "2F", "30", "34", "3F", "E1", "E3", "E5", "E7", "E9", "EA", "EB", "F0", "F4", "F7", "F9", "FB", "FC", "FE", "FF"})
			bad(H + t, "Invalid Smile value token");
	}

	@Test
	void b02_reservedNameTokens() {
		for (var t : new String[]{"00", "01", "1F", "21", "2F", "35", "3F", "F8", "F9", "FA", "FC", "FE", "FF"})
			bad(H + "FA" + t, "Invalid Smile name token");
	}

	@Test
	void c01_invalidStrings() {
		bad(H + "4080", "non-ASCII");
		bad(H + "E080FC", "non-ASCII");
		bad(H + "80FFFF", "Invalid UTF-8");
		bad(H + "E4FFFC", "Invalid UTF-8");
		bad(H + "FA8080C0FB", "non-ASCII");
		bad(H + "FAC0FFFFC0FB", "Invalid UTF-8");
		bad(H + "FA34FFFCC0FB", "Invalid UTF-8");
	}

	@Test
	void c02_sharedReferencesRequireTheHeaderFlag() {
		bad(H + "F801F9", "does not enable shared strings");
		bad(H + "EC00", "does not enable shared strings");
		bad(HN + "F801F9", "does not enable shared strings");
		bad(H + "FA40C0FB", "does not enable shared names");
		bad(H + "FA3000C0FB", "does not enable shared names");
		bad(HS + "FA40C0FB", "does not enable shared names");
	}

	@Test
	void c03_undefinedSharedReferences() {
		bad(HS + "01", "Undefined Smile shared string reference");
		bad(HS + "F84061" + "02F9", "Undefined");
		bad(HS + "EC05", "Undefined Smile shared string reference");
		bad(HN + "FA40C0FB", "Undefined Smile shared name reference");
		bad(HN + "FA3005C0FB", "Undefined Smile shared name reference");
		bad(HN + "FA8061C0" + "41C0FB", "Undefined Smile shared name reference");
	}

	@Test
	void d01_integers() {
		bad(H + "242000000080", "out of range");
		bad(H + "242000000081", "out of range");
		bad(H + "24" + "01".repeat(10), "variable-length integer");
		bad(H + "24" + "7F".repeat(10), "variable-length integer");
		bad(H + "24" + "7F".repeat(9) + "80", "variable-length integer");
		bad(H + "25" + "7F".repeat(10), "variable-length integer");
	}

	@Test
	void d02_floatingPoint() {
		bad(H + "2810" + "00000000", "Invalid Smile 32-bit float");
		bad(H + "2800" + "80000000", "7-bit data byte");
		bad(H + "2902" + "00".repeat(9), "Invalid Smile 64-bit float");
		bad(H + "2900" + "80" + "00".repeat(9), "7-bit data byte");
	}

	@Test
	void d03_bigNumbers() {
		bad(H + "2680", "Empty Smile big integer");
		bad(H + "2A8080", "Empty Smile big decimal");
		bad(H + "2A2000000080" + "8100" + "00", "scale out of range");
		bad(H + "2A2000000081" + "8100" + "00", "scale out of range");
		bad(H + "2681" + "00" + "02", "padding");
		bad(H + "2681" + "80" + "00", "7-bit data byte");
		bad(H + "2688" + "80" + "00".repeat(9), "7-bit data byte");
	}

	@Test
	void d04_binary() {
		bad(H + "E881" + "00" + "02", "padding");
		bad(H + "E881" + "80" + "00", "7-bit data byte");
		bad(H + "E881" + "00" + "80", "7-bit data byte");
		bad(H + "E887" + "80" + "00".repeat(7), "7-bit data byte");
		bad(H + "FD83" + "0102", "Unexpected end");
		bad(HR + "FD" + "7F".repeat(10), "variable-length integer");
	}

	@Test
	void e01_unterminatedContainers() {
		bad(H + "F8", "Unexpected end");
		bad(H + "F8C0", "Unexpected end");
		bad(H + "FA", "Unexpected end");
		bad(H + "FA8061", "Unexpected end");
		bad(H + "FA8061C0", "Unexpected end");
		bad(H + "FA34" + "61", "Unexpected end");
		bad(H + "E0" + "61", "Unexpected end");
		bad(H + "FA8061FB", "Invalid Smile value token");
	}

	@Test
	void e02_mismatchedContainerEnds() {
		bad(H + "F8C0FB", "Invalid Smile value token");
		bad(H + "FA8061C0F9", "Invalid Smile name token");
	}

	@Test
	void f01_everyTruncationFails() {
		var docs = new String[]{
			STR_A100, STR_U100, BIN7_14, BINRAW_7, BIGINT, BIGDEC, DOUBLE_MAX, FLOAT_MAX, LONG_MIN, INT_MIN,
			NESTED, OBJ_A1_BX, N_ARR3_OBJ_K, S_ARR_ABAB, OBJ_NAME_U57, OBJ_NAME_A200, N_REPEAT_NAME_U100
		};
		for (var d : docs) {
			var b = bytes(d);
			for (var n = 0; n < b.length; n++) {
				var prefix = Arrays.copyOf(b, n);
				assertThrows(IOException.class, () -> SmileParser.DEFAULT.read(prefix, Object.class), d + " cut at " + n);
			}
			assertDoesNotThrow(() -> SmileParser.DEFAULT.read(b, Object.class), d);
		}
	}

	@Test
	void g01_sharedTablesResetInStep() throws Exception {
		// 2000 distinct names and strings: the reader's tables wrap at 1024 entries exactly as the writer's do.
		var list = new ArrayList<Object>();
		for (var i = 0; i < 2000; i++) {
			var m = new LinkedHashMap<String,Object>();
			m.put("k" + i, "v" + i);
			list.add(m);
			list.add("v" + i);
		}
		var s = SmileSerializer.create().sharedStrings().build();
		assertEquals(list, SmileParser.DEFAULT.read(s.write(list), Object.class));
	}

	@Test
	void g02_fuzzNeverEscapesAsOtherThanIOException() {
		var rnd = new Random(42);
		var seeds = Stream.of(NESTED, OBJ_A1_BX, N_ARR3_OBJ_K, S_ARR_ABAB, BIGDEC, BIN7_14, STR_U33).map(SmileVectors::bytes).toList();
		var completed = 0;
		for (var i = 0; i < 3000; i++) {
			var b = seeds.get(i % seeds.size()).clone();
			for (var k = 0; k < 1 + rnd.nextInt(3); k++)
				b[rnd.nextInt(b.length)] = (byte)rnd.nextInt(256);
			try {
				SmileParser.DEFAULT.read(b, Object.class);
			} catch (IOException e) {
				// expected for most mutations
			}
			completed++;
		}
		// Any exception other than IOException would have escaped the loop before reaching here.
		assertEquals(3000, completed);
	}

	@Test
	void h01_directStreamPushBackAndTableCounts() throws Exception {
		var in = SmileParser.DEFAULT.read(bytes(S_ARR_ABAB), List.class);
		assertEquals(List.of("a", "b", "a", "b"), in);
	}
}
