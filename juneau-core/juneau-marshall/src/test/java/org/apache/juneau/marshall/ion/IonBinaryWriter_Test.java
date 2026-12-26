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

import static org.apache.juneau.marshall.ion.IonVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.util.function.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Byte-exact tests for the Ion binary writer.
 */
class IonBinaryWriter_Test extends TestBase {

	private static String write(Consumer<IonBinaryWriter> c) throws IOException {
		var bos = new ByteArrayOutputStream();
		var w = new IonBinaryWriter(bos);
		c.accept(w);
		w.finish();
		return hex(bos.toByteArray());
	}

	private static void check(String body, Consumer<IonBinaryWriter> c) throws IOException {
		assertEquals(doc(body), write(c));
	}

	@Test void a01_scalars() throws Exception {
		check(BODY_NULL, IonBinaryWriter::writeNull);
		check(BODY_TRUE, w -> w.writeBoolean(true));
		check(BODY_FALSE, w -> w.writeBoolean(false));
		check(BODY_STR_EMPTY, w -> w.writeString(""));
		check(BODY_STR_A, w -> w.writeString("a"));
		check(BODY_STR_14, w -> w.writeString("a".repeat(14)));
		check(BODY_BLOB_0102, w -> w.writeBlob(new byte[]{1, 2}));
	}

	@Test void a02_integers() throws Exception {
		check(BODY_INT_0, w -> w.writeLong(0));
		check(BODY_INT_1, w -> w.writeLong(1));
		check(BODY_INT_NEG1, w -> w.writeLong(-1));
		check(BODY_INT_255, w -> w.writeLong(255));
		check(BODY_INT_256, w -> w.writeLong(256));
		check(BODY_INT_NEG300, w -> w.writeLong(-300));
		check("28" + "7FFFFFFFFFFFFFFF", w -> w.writeLong(Long.MAX_VALUE));
		check("38" + "8000000000000000", w -> w.writeLong(Long.MIN_VALUE));
	}

	@Test void a03_bigIntegers() throws Exception {
		check(BODY_INT_0, w -> w.writeBigInteger(BigInteger.ZERO));
		check("29" + "010000000000000000", w -> w.writeBigInteger(BigInteger.ONE.shiftLeft(64)));
		check("39" + "010000000000000000", w -> w.writeBigInteger(BigInteger.ONE.shiftLeft(64).negate()));
		check("28" + "FFFFFFFFFFFFFFFF", w -> w.writeBigInteger(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)));
		check(BODY_INT_NEG300, w -> w.writeBigInteger(BigInteger.valueOf(-300)));
	}

	@Test void a04_floats() throws Exception {
		check(BODY_FLOAT_1_5, w -> w.writeDouble(1.5));
		check(BODY_FLOAT_0, w -> w.writeDouble(0.0));
		check("48" + "8000000000000000", w -> w.writeDouble(-0.0));
		check("48" + "7FF8000000000000", w -> w.writeDouble(Double.NaN));
		check("48" + "7FF0000000000000", w -> w.writeDouble(Double.POSITIVE_INFINITY));
		check("48" + "FFF0000000000000", w -> w.writeDouble(Double.NEGATIVE_INFINITY));
	}

	@Test void a05_decimals() throws Exception {
		check(BODY_DECIMAL_12345_6789, w -> w.writeBigDecimal(new BigDecimal("12345.6789")));
		check("50", w -> w.writeBigDecimal(BigDecimal.ZERO));
		check("51C3", w -> w.writeBigDecimal(new BigDecimal("0.000")));
		check("5282" + "01", w -> w.writeBigDecimal(new BigDecimal("1E+2")));
		check("5380" + "0080", w -> w.writeBigDecimal(new BigDecimal("128")));
		check("5380" + "8080", w -> w.writeBigDecimal(new BigDecimal("-128")));
		check("5300E4" + "01", w -> w.writeBigDecimal(new BigDecimal("1E+100")));
		check("5340E4" + "01", w -> w.writeBigDecimal(new BigDecimal("1E-100")));
		check("5280" + "85", w -> w.writeBigDecimal(new BigDecimal("-5")));
	}

	@Test void a06_longStrings() throws Exception {
		check("8D" + "61".repeat(13), w -> w.writeString("a".repeat(13)));
		check("8E" + "0180" + "61".repeat(128), w -> w.writeString("a".repeat(128)));
		check("82" + "C3A9", w -> w.writeString("é"));
		check("84" + "F09F9880", w -> w.writeString("😀"));
	}

	@Test void a07_longBlob() throws Exception {
		check("A0", w -> w.writeBlob(new byte[0]));
		check("AE8E" + "00".repeat(14), w -> w.writeBlob(new byte[14]));
	}

	@Test void b01_lists() throws Exception {
		check(BODY_LIST_EMPTY, w -> { w.startList(); w.endList(); });
		check(BODY_LIST_1_2, w -> { w.startList(); w.writeLong(1); w.writeLong(2); w.endList(); });
		check("B2" + "B0" + "B0", w -> { w.startList(); w.startList(); w.endList(); w.startList(); w.endList(); w.endList(); });
		check("BE8E" + "2102".repeat(7), w -> { w.startList(); for (var i = 0; i < 7; i++) w.writeLong(2); w.endList(); });
	}

	@Test void b02_structsWithoutSymbols() throws Exception {
		check(BODY_STRUCT_EMPTY, w -> { w.startStruct(); w.endStruct(); });
	}

	@Test void c01_structWithSymbol() throws Exception {
		assertEquals(DOC_STRUCT_A_1, write(w -> { w.startStruct(); w.writeName("a"); w.writeLong(1); w.endStruct(); }));
	}

	@Test void c02_symbolsReused() throws Exception {
		var s = write(w -> {
			w.startList();
			for (var i = 0; i < 2; i++) {
				w.startStruct();
				w.writeName("a");
				w.writeLong(1);
				w.writeName("b");
				w.writeLong(2);
				w.endStruct();
			}
			w.endList();
		});
		// Symbol table declares a (10) and b (11) once; both structs reuse them.
		assertEquals(IVM + "E9" + "81" + "83" + "D6" + "87" + "B4" + "8161" + "8162" + "BE8E" + "D6" + "8A2101" + "8B2102" + "D6" + "8A2101" + "8B2102", s);
	}

	@Test void c03_nestedContainers() throws Exception {
		var s = write(w -> {
			w.startStruct();
			w.writeName("k");
			w.startList();
			w.startStruct();
			w.endStruct();
			w.endList();
			w.endStruct();
		});
		assertTrue(s.endsWith("D3" + "8A" + "B1" + "D0") || s.endsWith("D3" + "8AB1D0"), s);
	}

	@Test void c04_longStructLength() throws Exception {
		var s = write(w -> {
			w.startStruct();
			for (var i = 0; i < 20; i++) {
				w.writeName("f" + i);
				w.writeLong(1);
			}
			w.endStruct();
		});
		// 20 fields of 3 bytes each = 60 bytes, so the struct header is DE followed by VarUInt 60 (BC).
		assertTrue(s.contains("DEBC8A2101"), s);
	}
}
