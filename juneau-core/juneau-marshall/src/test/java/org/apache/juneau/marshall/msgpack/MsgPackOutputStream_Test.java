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
package org.apache.juneau.marshall.msgpack;

import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Low-level MsgPack {@code writeExt} framing verification (fixext / ext8 / ext16 / ext32 by length).
 */
class MsgPackOutputStream_Test extends TestBase {

	@SuppressWarnings({
		"resource" // writeExt returns the stream (fluent this); the discarded value is os, closed by the try-with-resources.
	})
	private static String enc(int type, byte[] payload) throws IOException {
		var bos = new ByteArrayOutputStream();
		try (var os = new MsgPackOutputStream(bos)) {
			os.writeExt(type, payload);
		}
		return toSpacedHex(bos.toByteArray());
	}

	@Test
	void a01_fixext1() throws Exception {
		assertEquals("D4 05 7F", enc(5, new byte[]{0x7F}));
	}

	@Test
	void a02_fixext2() throws Exception {
		assertEquals("D5 05 01 02", enc(5, new byte[]{1, 2}));
	}

	@Test
	void a03_fixext4() throws Exception {
		assertEquals("D6 05 01 02 03 04", enc(5, new byte[]{1, 2, 3, 4}));
	}

	@Test
	void a04_fixext8() throws Exception {
		assertEquals("D7 05 01 02 03 04 05 06 07 08", enc(5, new byte[]{1, 2, 3, 4, 5, 6, 7, 8}));
	}

	@Test
	void a05_fixext16() throws Exception {
		var p = new byte[16];
		for (var i = 0; i < 16; i++) p[i] = (byte) i;
		assertTrue(enc(5, p).startsWith("D8 05 "));
	}

	@Test
	void a06_ext8_threeBytes() throws Exception {
		// 3 bytes is not a fixext length, so ext8 framing applies.
		assertEquals("C7 03 05 01 02 03", enc(5, new byte[]{1, 2, 3}));
	}

	@Test
	void a07_ext16_257Bytes() throws Exception {
		var p = new byte[257];
		var hex = enc(5, p);
		// C8 = ext16, length is 0x0101, type 0x05, then 257 zero bytes.
		assertTrue(hex.startsWith("C8 01 01 05 "));
	}

	@Test
	void a08_negativeExtType() throws Exception {
		// Type byte is signed; -1 must serialize as 0xFF.
		assertEquals("D4 FF 7F", enc(-1, new byte[]{0x7F}));
	}

	@Test
	void a09_largeNegativeExtType() throws Exception {
		// -128 must serialize as 0x80.
		assertEquals("D4 80 00", enc(-128, new byte[]{0x00}));
	}

	private static String encInt(int v) throws IOException {
		var bos = new ByteArrayOutputStream();
		try (var os = new MsgPackOutputStream(bos)) {
			os.appendInt(v);
		}
		return toSpacedHex(bos.toByteArray());
	}

	private static String encLong(long v) throws IOException {
		var bos = new ByteArrayOutputStream();
		try (var os = new MsgPackOutputStream(bos)) {
			os.appendLong(v);
		}
		return toSpacedHex(bos.toByteArray());
	}

	@Test
	void b01_negativeFixint() throws Exception {
		assertEquals("FF", encInt(-1));
		assertEquals("E0", encInt(-32));
	}

	@Test
	void b02_int8() throws Exception {
		assertEquals("D0 DF", encInt(-33));
		assertEquals("D0 80", encInt(-128));
	}

	@Test
	void b03_int16() throws Exception {
		assertEquals("D1 FF 7F", encInt(-129));
		assertEquals("D1 80 00", encInt(-32768));
	}

	@Test
	void b04_int32() throws Exception {
		assertEquals("D2 FF FF 7F FF", encInt(-32769));
		assertEquals("D2 80 00 00 00", encInt(Integer.MIN_VALUE));
		assertEquals("D2 80 00 00 00", encLong(Integer.MIN_VALUE));
	}

	@Test
	void b05_int64() throws Exception {
		assertEquals("D3 FF FF FF FF 7F FF FF FF", encLong(Integer.MIN_VALUE - 1L));
	}

	@Test
	void b06_positiveBoundaries() throws Exception {
		// Positive values are written as fixint, then int16, then int32 (all valid MessagePack).
		assertEquals("7F", encInt(127));
		assertEquals("D1 00 80", encInt(128));
		assertEquals("D1 00 FF", encInt(255));
		assertEquals("D1 01 00", encInt(256));
		assertEquals("D2 00 00 FF FF", encInt(65535));
		assertEquals("D2 00 01 00 00", encInt(65536));
	}

	@Test
	void b07_roundTrip() throws Exception {
		int[] values = {-1, -32, -33, -128, -129, -32768, -32769, Integer.MIN_VALUE, 0, 127, 128, 255, 256, 32767, 32768, 65535, 65536, Integer.MAX_VALUE};
		for (var v : values) {
			var bytes = MsgPackSerializer.DEFAULT.write(Integer.valueOf(v));
			assertEquals(v, MsgPackParser.DEFAULT.read(bytes, Integer.class), "value " + v);
		}
		var l = Integer.MIN_VALUE - 1L;
		assertEquals(l, MsgPackParser.DEFAULT.read(MsgPackSerializer.DEFAULT.write(Long.valueOf(l)), Long.class));
	}

	@Test
	void c01_bigDecimal_exactBinaryValueOfDouble_accepted() throws Exception {
		var v = new BigDecimal(0.1d);
		var bytes = MsgPackSerializer.DEFAULT.write(v);
		assertEquals(0.1d, MsgPackParser.DEFAULT.read(bytes, Double.class));
	}

	@Test
	void c02_bigDecimal_shortestDecimalFormOfDouble_accepted() throws Exception {
		var bytes = MsgPackSerializer.DEFAULT.write(BigDecimal.valueOf(0.1d));
		assertEquals(0.1d, MsgPackParser.DEFAULT.read(bytes, Double.class));
	}

	@Test
	void c03_bigDecimal_beyondDoublePrecision_rejected() {
		var v = new BigDecimal("0.1000000000000000000000001");
		assertThrows(Exception.class, () -> MsgPackSerializer.DEFAULT.write(v));
	}
}
