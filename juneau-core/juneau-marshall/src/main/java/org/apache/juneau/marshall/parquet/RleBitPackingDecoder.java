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

import java.io.*;

/**
 * RLE/Bit-Packing Hybrid decoder for definition/repetition levels and booleans.
 */
@SuppressWarnings({
	"resource" // in is an in-memory ByteArrayInputStream over level bytes; there is no OS resource to close.
})
final class RleBitPackingDecoder {

	private final InputStream in;
	private final int bitWidth;
	private int bitPackedCount;
	private int bitPackedRead;
	private final int[] bitPackedBuffer = new int[8];
	private int rleValue;
	private int rleCount;
	private int bitPackedGroupsLeft;

	RleBitPackingDecoder(byte[] data, int bitWidth) {
		this(new ByteArrayInputStream(data), bitWidth);
	}

	RleBitPackingDecoder(byte[] data, int offset, int length, int bitWidth) {
		this(new ByteArrayInputStream(data, offset, length), bitWidth);
	}

	RleBitPackingDecoder(InputStream in, int bitWidth) {
		this.in = in;
		this.bitWidth = bitWidth;
		this.bitPackedCount = 0;
		this.bitPackedRead = 0;
		this.rleCount = 0;
	}

	int readInt() throws IOException {
		if (bitWidth < 1 || bitWidth > 32)
			throw new IOException("Invalid bit width: " + bitWidth);
		if (rleCount > 0) {
			rleCount--;
			return rleValue;
		}
		if (bitPackedRead < bitPackedCount) {
			return bitPackedBuffer[bitPackedRead++];
		}
		if (bitPackedGroupsLeft > 0) {
			bitPackedGroupsLeft--;
			readBitPackedGroup();
			bitPackedRead = 1;
			return bitPackedBuffer[0];
		}
		var header = readVarint();
		if ((header & 1) == 1) {
			var groups = header >>> 1;
			if (groups < 1 || groups > Integer.MAX_VALUE)
				throw new IOException("Invalid bit-packed run length.");
			bitPackedGroupsLeft = (int)groups - 1;
			readBitPackedGroup();
			bitPackedRead = 1;
			return bitPackedBuffer[0];
		}
		var runLength = header >>> 1;
		if (runLength < 1 || runLength > Integer.MAX_VALUE)
			throw new IOException("Invalid run length.");
		var count = (int)runLength;
		var bytesPerValue = (bitWidth + 7) / 8;
		rleValue = 0;
		for (int i = 0; i < bytesPerValue; i++) {
			var x = in.read();
			if (x >= 0)
				rleValue |= (x & 0xFF) << (i * 8);
		}
		if (bitWidth < 32)
			rleValue &= (1 << bitWidth) - 1;
		rleCount = count - 1;
		return rleValue;
	}

	private void readBitPackedGroup() throws IOException {
		var totalBits = bitWidth * 8;
		var totalBytes = (totalBits + 7) / 8;
		var mask = bitWidth >= 32 ? -1 : (1 << bitWidth) - 1;
		for (int i = 0; i < 8; i++)
			bitPackedBuffer[i] = 0;
		for (int byteIdx = 0; byteIdx < totalBytes; byteIdx++) {
			var b = in.read();
			if (b < 0)
				break;
			for (int bitIdx = 0; bitIdx < 8; bitIdx++) {
				var globalBit = byteIdx * 8 + bitIdx;
				var valIdx = globalBit / bitWidth;
				var valBit = bitWidth - 1 - (globalBit % bitWidth);
				if (((b >> bitIdx) & 1) != 0)
					bitPackedBuffer[valIdx] |= 1 << valBit;
			}
		}
		for (int i = 0; i < 8; i++)
			bitPackedBuffer[i] &= mask;
		bitPackedCount = 8;
		bitPackedRead = 0;
	}

	// Reads an unsigned LEB128 varint (7 data bits per byte, high bit set on continuation bytes).
	private long readVarint() throws IOException {
		var result = 0L;
		for (var shift = 0; shift < 35; shift += 7) {
			var b = in.read();
			if (b < 0)
				throw new EOFException("Unexpected end of RLE/bit-packing data.");
			result |= (b & 0x7FL) << shift;
			if ((b & 0x80) == 0)
				return result;
		}
		throw new IOException("Varint too long.");
	}

	boolean hasNext() throws IOException {
		return rleCount > 0 || bitPackedRead < bitPackedCount || bitPackedGroupsLeft > 0 || in.available() > 0;
	}
}
