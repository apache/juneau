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

import org.apache.juneau.*;
import org.apache.juneau.marshall.cbor.*;
import org.junit.jupiter.api.*;

/**
 * Round-trip tests for negative fixint encoding and for Reader / InputStream value serialization.
 */
class MsgPackBinaryValues_Test extends TestBase {

	@Test
	void a01_negativeSmallInts_roundTrip() throws Exception {
		for (var i = -64; i <= 1; i++) {
			var bytes = MsgPackSerializer.DEFAULT.write(i);
			assertEquals(i, MsgPackParser.DEFAULT.read(bytes, Integer.class), "value " + i);
		}
	}

	@Test
	void a02_negativeFixint_bytes() throws Exception {
		assertEquals("FF", toSpacedHex(MsgPackSerializer.DEFAULT.write(-1)));
		assertEquals("E0", toSpacedHex(MsgPackSerializer.DEFAULT.write(-32)));
		assertEquals("D0 DF", toSpacedHex(MsgPackSerializer.DEFAULT.write(-33)));
		assertEquals("00", toSpacedHex(MsgPackSerializer.DEFAULT.write(0)));
	}

	@Test
	void b01_msgpack_reader() throws Exception {
		var bytes = MsgPackSerializer.DEFAULT.write(new StringReader("hello"));
		assertEquals("A5 68 65 6C 6C 6F", toSpacedHex(bytes));
		assertEquals("hello", MsgPackParser.DEFAULT.read(bytes, String.class));
	}

	@Test
	void b02_msgpack_inputStream() throws Exception {
		var bytes = MsgPackSerializer.DEFAULT.write(new ByteArrayInputStream(new byte[]{1, 2, 3}));
		assertEquals("C4 03 01 02 03", toSpacedHex(bytes));
		assertArrayEquals(new byte[]{1, 2, 3}, MsgPackParser.DEFAULT.read(bytes, byte[].class));
	}

	@Test
	void c01_cbor_reader() throws Exception {
		var bytes = CborSerializer.DEFAULT.write(new StringReader("hello"));
		assertEquals("65 68 65 6C 6C 6F", toSpacedHex(bytes));
		assertEquals("hello", CborParser.DEFAULT.read(bytes, String.class));
	}

	@Test
	void c02_cbor_inputStream() throws Exception {
		var bytes = CborSerializer.DEFAULT.write(new ByteArrayInputStream(new byte[]{1, 2, 3}));
		assertEquals("43 01 02 03", toSpacedHex(bytes));
		assertArrayEquals(new byte[]{1, 2, 3}, CborParser.DEFAULT.read(bytes, byte[].class));
	}
}
