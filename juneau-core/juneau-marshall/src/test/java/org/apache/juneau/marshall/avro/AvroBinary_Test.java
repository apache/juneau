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
package org.apache.juneau.marshall.avro;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Byte-level tests for the Avro binary encoder and decoder, using vectors written out from the Avro specification.
 */
class AvroBinary_Test extends TestBase {

	private static byte[] h(String hex) {
		var s = hex.replace(" ", "");
		var b = new byte[s.length() / 2];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte)Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		return b;
	}

	private static String hex(ByteArrayOutputStream o) {
		var sb = new StringBuilder();
		for (var b : o.toByteArray())
			sb.append(String.format("%02X ", b));
		return sb.toString().trim();
	}

	private static AvroBinaryDecoder dec(String hex) {
		var b = h(hex);
		return new AvroBinaryDecoder(b, 0, b.length, 100);
	}

	private static void enc(String expected, java.util.function.Consumer<AvroBinaryEncoder> c) {
		var o = new ByteArrayOutputStream();
		c.accept(new AvroBinaryEncoder(o));
		assertEquals(expected, hex(o));
	}

	@Test void a01_longVectors() throws Exception {
		enc("00", e -> e.writeLong(0));
		enc("01", e -> e.writeLong(-1));
		enc("02", e -> e.writeLong(1));
		enc("80 01", e -> e.writeLong(64));
		enc("7F", e -> e.writeLong(-64));
		enc("81 01", e -> e.writeLong(-65));
		enc("FF FF FF FF 0F", e -> e.writeInt(Integer.MIN_VALUE));
		enc("FE FF FF FF FF FF FF FF FF 01", e -> e.writeLong(Long.MAX_VALUE));
		enc("FF FF FF FF FF FF FF FF FF 01", e -> e.writeLong(Long.MIN_VALUE));
		assertEquals(0, dec("00").readLong());
		assertEquals(-1, dec("01").readLong());
		assertEquals(64, dec("80 01").readLong());
		assertEquals(-65, dec("81 01").readLong());
		assertEquals(Integer.MIN_VALUE, dec("FF FF FF FF 0F").readInt());
		assertEquals(Long.MAX_VALUE, dec("FE FF FF FF FF FF FF FF FF 01").readLong());
		assertEquals(Long.MIN_VALUE, dec("FF FF FF FF FF FF FF FF FF 01").readLong());
	}

	@Test void a02_floatDoubleBooleanString() throws Exception {
		enc("00 00 C0 3F", e -> e.writeFloat(1.5f));
		enc("00 00 00 00 00 00 F8 3F", e -> e.writeDouble(1.5d));
		enc("01", e -> e.writeBoolean(true));
		enc("00", e -> e.writeBoolean(false));
		enc("06 66 6F 6F", e -> e.writeString("foo"));
		enc("04 01 02", e -> e.writeBytes(new byte[]{1, 2}));
		enc("01 02", e -> e.writeFixed(new byte[]{1, 2}));
		assertEquals(1.5f, dec("00 00 C0 3F").readFloat());
		assertEquals(1.5d, dec("00 00 00 00 00 00 F8 3F").readDouble());
		assertTrue(dec("01").readBoolean());
		assertFalse(dec("00").readBoolean());
		assertEquals("foo", dec("06 66 6F 6F").readString());
		assertArrayEquals(new byte[]{1, 2}, dec("04 01 02").readBytes());
		assertArrayEquals(new byte[]{1, 2}, dec("01 02").readFixed(2));
	}

	@Test void a03_blocks() throws Exception {
		enc("04 06 36 00", e -> { e.startBlock(2); e.writeLong(3); e.writeLong(27); e.endBlocks(); });
		enc("00", e -> { e.startBlock(0); e.endBlocks(); });
		var d = dec("04 06 36 00");
		assertEquals(2, d.readBlockCount(1, 0));
		assertEquals(3, d.readLong());
		assertEquals(27, d.readLong());
		assertEquals(0, d.readBlockCount(1, 2));
		assertEquals(0, d.remaining());
	}

	@Test void a04_negativeBlockCount() throws Exception {
		// -2 items, size 2 bytes
		var d = dec("03 04 06 36 00");
		assertEquals(2, d.readBlockCount(1, 0));
	}

	@Test void b01_readFailures() {
		assertThrows(IOException.class, () -> dec("").readLong());
		assertThrows(IOException.class, () -> dec("80").readLong());
		assertThrows(IOException.class, () -> dec("80 80 80 80 80 80 80 80 80 80 01").readLong());
		assertThrows(IOException.class, () -> dec("FF FF FF FF FF FF FF FF FF 7F").readLong());
		assertThrows(IOException.class, () -> dec("80 80 80 80 20").readInt());
		assertThrows(IOException.class, () -> dec("").readBoolean());
		assertThrows(IOException.class, () -> dec("02").readBoolean());
		assertThrows(IOException.class, () -> dec("00 00").readFloat());
		assertThrows(IOException.class, () -> dec("00 00 00 00").readDouble());
		assertThrows(IOException.class, () -> dec("01").readBytes());
		assertThrows(IOException.class, () -> dec("0A 01").readBytes());
		assertThrows(IOException.class, () -> dec("0A 01").readString());
		assertThrows(IOException.class, () -> dec("04 C3 28").readString());
		assertThrows(IOException.class, () -> dec("").readFixed(1));
	}

	@Test void b02_index() throws Exception {
		assertEquals(1, dec("02").readIndex(2, "Union"));
		assertThrows(IOException.class, () -> dec("04").readIndex(2, "Union"));
		assertThrows(IOException.class, () -> dec("01").readIndex(2, "Union"));
	}

	@Test void b03_blockCountFailures() {
		// Long.MIN_VALUE
		assertThrows(IOException.class, () -> dec("FF FF FF FF FF FF FF FF FF 01").readBlockCount(1, 0));
		// negative count with negative size
		assertThrows(IOException.class, () -> dec("03 01").readBlockCount(1, 0));
		// negative count with size exceeding data
		assertThrows(IOException.class, () -> dec("03 20").readBlockCount(1, 0));
		// over element limit
		assertThrows(IOException.class, () -> dec("D0 01 00").readBlockCount(0, 0));
		assertThrows(IOException.class, () -> dec("04 00").readBlockCount(0, 99));
		// more items than remaining bytes
		assertThrows(IOException.class, () -> dec("0A 00").readBlockCount(1, 0));
		// items with no encoded size are allowed beyond the remaining data
		assertDoesNotThrow(() -> dec("0A 00").readBlockCount(0, 0));
	}

	@Test void c01_strings() throws Exception {
		var s = "héllo 😀";
		var o = new ByteArrayOutputStream();
		new AvroBinaryEncoder(o).writeString(s);
		var b = o.toByteArray();
		assertEquals(s, new AvroBinaryDecoder(b, 0, b.length, 10).readString());
		assertEquals(s.getBytes(StandardCharsets.UTF_8).length * 2, b[0] & 0xFF);
		var withOffset = new byte[b.length + 2];
		System.arraycopy(b, 0, withOffset, 2, b.length);
		assertEquals(s, new AvroBinaryDecoder(withOffset, 2, b.length, 10).readString());
		assertEquals(0, new AvroBinaryDecoder(withOffset, 2, b.length, 10).remaining() - b.length);
		assertNotNull(Arrays.toString(b));
	}
}
