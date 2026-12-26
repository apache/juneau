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
 * Tests bit width validation and the 32-bit width mask in {@link RleBitPackingDecoder}.
 */
class RleBitPacking_BitWidth_Test {

	@Test void a01_widthZeroRejected() {
		assertThrows(IOException.class, () -> new RleBitPackingDecoder(new byte[]{2, 0}, 0).readInt());
	}

	@Test void a02_widthNegativeRejected() {
		assertThrows(IOException.class, () -> new RleBitPackingDecoder(new byte[]{2, 0}, -1).readInt());
	}

	@Test void a03_widthAbove32Rejected() {
		assertThrows(IOException.class, () -> new RleBitPackingDecoder(new byte[]{2, 0}, 33).readInt());
		assertThrows(IOException.class, () -> new RleBitPackingDecoder(new byte[]{2, 0}, 255).readInt());
	}

	@Test void a04_width32RleValueKeepsAllBits() throws IOException {
		var enc = new RleBitPackingEncoder(32);
		for (var i = 0; i < 8; i++)
			enc.writeInt(0x7ABCDEF1);
		var dec = new RleBitPackingDecoder(enc.toByteArray(), 32);
		for (var i = 0; i < 8; i++)
			assertEquals(0x7ABCDEF1, dec.readInt(), "index " + i);
	}

	@Test void a05_width32BitPackedKeepsAllBits() throws IOException {
		var enc = new RleBitPackingEncoder(32);
		var values = new int[]{1, 0x12345678, 0x7FFFFFFF, 3, 0x40000000, 5, 0x00FF00FF, 7};
		for (var v : values)
			enc.writeInt(v);
		var dec = new RleBitPackingDecoder(enc.toByteArray(), 32);
		for (var i = 0; i < values.length; i++)
			assertEquals(values[i], dec.readInt(), "index " + i);
	}
}
