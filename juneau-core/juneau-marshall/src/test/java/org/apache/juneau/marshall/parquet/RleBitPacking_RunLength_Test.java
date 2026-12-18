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
package org.apache.juneau.marshall.parquet;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.junit.jupiter.api.*;

/**
 * Tests run-length headers of the RLE/bit-packing hybrid encoding, including runs of 64 or more values and truncated input.
 */
class RleBitPacking_RunLength_Test {

	@Test void a01_longRunRoundTrips() throws Exception {
		var enc = new RleBitPackingEncoder(3);
		for (var i = 0; i < 300; i++)
			enc.writeInt(5);
		for (var i = 0; i < 8; i++)
			enc.writeInt(i);
		var dec = new RleBitPackingDecoder(enc.toByteArray(), 3);
		for (var i = 0; i < 300; i++)
			assertEquals(5, dec.readInt(), "index " + i);
		for (var i = 0; i < 8; i++)
			assertEquals(i, dec.readInt(), "tail " + i);
	}

	@Test void a02_multiByteHeaderDecodes() throws Exception {
		// A run of 200 values: header = 200 << 1 = 400, encoded as the two bytes 0x90 0x03.
		var dec = new RleBitPackingDecoder(new byte[]{(byte)0x90, 0x03, 0x01}, 1);
		for (var i = 0; i < 200; i++)
			assertEquals(1, dec.readInt(), "index " + i);
	}

	@Test void a03_truncatedInputFails() {
		var dec = new RleBitPackingDecoder(new byte[0], 1);
		assertThrows(IOException.class, dec::readInt);
	}

	@Test void a04_truncatedVarintFails() {
		var dec = new RleBitPackingDecoder(new byte[]{(byte)0x80}, 1);
		assertThrows(IOException.class, dec::readInt);
	}

	@Test void a05_multipleBitPackedGroupsInOneRun() throws Exception {
		// Header 0x05 = 2 groups (2 << 1 | 1), bit width 1: two bytes of packed values.
		var dec = new RleBitPackingDecoder(new byte[]{0x05, (byte)0xFF, 0x00}, 1);
		for (var i = 0; i < 8; i++)
			assertEquals(1, dec.readInt(), "first " + i);
		for (var i = 0; i < 8; i++)
			assertEquals(0, dec.readInt(), "second " + i);
	}
}
