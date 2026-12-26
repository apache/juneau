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

import java.io.*;
import java.math.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Low-level Smile writer: token encoders for the wire format, plus the shared name and shared string tables.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * 	<li class='note'>This class is not thread-safe; each serialization session uses its own instance.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to wire-format encoding
})
final class SmileOutputStream {

	/** Capacity of each back-reference table; a full table is cleared and refilled from index 0. */
	static final int TABLE_SIZE = 1024;

	/** Longest UTF-8 byte length of a string value that is eligible for back-referencing. */
	static final int MAX_SHARED_STRING_BYTES = 64;

	private static final int HEADER_SHARED_NAMES = 0x01;
	private static final int HEADER_SHARED_STRINGS = 0x02;
	private static final int HEADER_RAW_BINARY = 0x04;

	private static final int TOKEN_EMPTY_STRING = 0x20;
	private static final int TOKEN_NULL = 0x21;
	private static final int TOKEN_FALSE = 0x22;
	private static final int TOKEN_TRUE = 0x23;
	private static final int TOKEN_INT32 = 0x24;
	private static final int TOKEN_INT64 = 0x25;
	private static final int TOKEN_BIG_INTEGER = 0x26;
	private static final int TOKEN_FLOAT32 = 0x28;
	private static final int TOKEN_FLOAT64 = 0x29;
	private static final int TOKEN_BIG_DECIMAL = 0x2A;
	private static final int TOKEN_LONG_NAME = 0x34;
	private static final int TOKEN_LONG_ASCII = 0xE0;
	private static final int TOKEN_LONG_UNICODE = 0xE4;
	private static final int TOKEN_BINARY_7BIT = 0xE8;
	private static final int TOKEN_BINARY_RAW = 0xFD;
	private static final int TOKEN_END_STRING = 0xFC;
	private static final int TOKEN_START_ARRAY = 0xF8;
	private static final int TOKEN_END_ARRAY = 0xF9;
	private static final int TOKEN_START_OBJECT = 0xFA;
	private static final int TOKEN_END_OBJECT = 0xFB;
	private static final int TOKEN_END_CONTENT = 0xFF;

	@SuppressWarnings({
		"resource" // The stream is owned by the caller; this class only writes to it.
	})
	private final OutputStream os;
	private final boolean sharedNames;
	private final boolean sharedStrings;
	private final boolean rawBinary;

	private final Map<String,Integer> nameTable = new HashMap<>();
	private final Map<String,Integer> stringTable = new HashMap<>();

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.
	 * @param sharedNames Whether property names are back-referenced.
	 * @param sharedStrings Whether short string values are back-referenced.
	 * @param rawBinary Whether binary values are written without the 7-bit safe encoding.
	 */
	SmileOutputStream(OutputStream os, boolean sharedNames, boolean sharedStrings, boolean rawBinary) {
		this.os = os;
		this.sharedNames = sharedNames;
		this.sharedStrings = sharedStrings;
		this.rawBinary = rawBinary;
	}

	/**
	 * Writes the 4-byte document header.
	 *
	 * @throws IOException If the underlying stream fails.
	 */
	void writeHeader() throws IOException {
		os.write(0x3A);
		os.write(0x29);
		os.write(0x0A);
		os.write((sharedNames ? HEADER_SHARED_NAMES : 0) | (sharedStrings ? HEADER_SHARED_STRINGS : 0) | (rawBinary ? HEADER_RAW_BINARY : 0));
	}

	/**
	 * Writes the optional end-of-content marker.
	 *
	 * @throws IOException If the underlying stream fails.
	 */
	void writeEndMarker() throws IOException {
		os.write(TOKEN_END_CONTENT);
	}

	void writeNull() throws IOException {
		os.write(TOKEN_NULL);
	}

	void writeBoolean(boolean v) throws IOException {
		os.write(v ? TOKEN_TRUE : TOKEN_FALSE);
	}

	void writeStartArray() throws IOException {
		os.write(TOKEN_START_ARRAY);
	}

	void writeEndArray() throws IOException {
		os.write(TOKEN_END_ARRAY);
	}

	void writeStartObject() throws IOException {
		os.write(TOKEN_START_OBJECT);
	}

	void writeEndObject() throws IOException {
		os.write(TOKEN_END_OBJECT);
	}

	void writeInt(int v) throws IOException {
		if (v >= -16 && v <= 15) {
			os.write(0xC0 | ((v << 1) ^ (v >> 31)));
		} else {
			os.write(TOKEN_INT32);
			writeVInt(((long)v << 1) ^ (v >> 31));
		}
	}

	void writeLong(long v) throws IOException {
		if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) {
			writeInt((int)v);
		} else {
			os.write(TOKEN_INT64);
			writeVInt((v << 1) ^ (v >> 63));
		}
	}

	void writeBigInteger(BigInteger v) throws IOException {
		var b = v.toByteArray();
		os.write(TOKEN_BIG_INTEGER);
		writeVInt(b.length);
		write7Bit(b);
	}

	void writeFloat(float v) throws IOException {
		var bits = Float.floatToRawIntBits(v);
		os.write(TOKEN_FLOAT32);
		os.write((bits >>> 28) & 0x0F);
		for (var shift = 21; shift >= 0; shift -= 7)
			os.write((bits >>> shift) & 0x7F);
	}

	void writeDouble(double v) throws IOException {
		var bits = Double.doubleToRawLongBits(v);
		os.write(TOKEN_FLOAT64);
		os.write((int)(bits >>> 63));
		for (var shift = 56; shift >= 0; shift -= 7)
			os.write((int)((bits >>> shift) & 0x7F));
	}

	void writeBigDecimal(BigDecimal v) throws IOException {
		var b = v.unscaledValue().toByteArray();
		os.write(TOKEN_BIG_DECIMAL);
		var scale = v.scale();
		writeVInt(((long)scale << 1) ^ (scale >> 31));
		writeVInt(b.length);
		write7Bit(b);
	}

	void writeBinary(byte[] b) throws IOException {
		if (rawBinary) {
			os.write(TOKEN_BINARY_RAW);
			writeVInt(b.length);
			os.write(b);
		} else {
			os.write(TOKEN_BINARY_7BIT);
			writeVInt(b.length);
			write7Bit(b);
		}
	}

	/**
	 * Writes a string value, using a back-reference when enabled and available.
	 *
	 * @param s The string.
	 * @throws IOException If the underlying stream fails.
	 */
	void writeString(String s) throws IOException {
		if (s.isEmpty()) {
			os.write(TOKEN_EMPTY_STRING);
			return;
		}
		var b = s.getBytes(StandardCharsets.UTF_8);
		var shareable = sharedStrings && b.length <= MAX_SHARED_STRING_BYTES;
		if (shareable) {
			var idx = stringTable.get(s);
			if (idx != null) {
				if (idx < 31) {
					os.write(idx + 1);
				} else {
					os.write(0xEC | (idx >> 8));
					os.write(idx & 0xFF);
				}
				return;
			}
			register(stringTable, s);
		}
		var ascii = b.length == s.length();
		var len = b.length;
		if (ascii && len <= 32)
			os.write(0x40 + len - 1);
		else if (ascii && len <= 64)
			os.write(0x60 + len - 33);
		else if (!ascii && len <= 33)
			os.write(0x80 + len - 2);
		else if (!ascii && len <= 64)
			os.write(0xA0 + len - 34);
		else
			os.write(ascii ? TOKEN_LONG_ASCII : TOKEN_LONG_UNICODE);
		os.write(b);
		if (len > 64)
			os.write(TOKEN_END_STRING);
	}

	/**
	 * Writes a property name, using a back-reference when enabled and available.
	 *
	 * @param name The name.
	 * @throws IOException If the underlying stream fails.
	 */
	void writeName(String name) throws IOException {
		if (name.isEmpty()) {
			os.write(TOKEN_EMPTY_STRING);
			return;
		}
		if (sharedNames) {
			var idx = nameTable.get(name);
			if (idx != null) {
				if (idx < 64) {
					os.write(0x40 + idx);
				} else {
					os.write(0x30 + (idx >> 8));
					os.write(idx & 0xFF);
				}
				return;
			}
			register(nameTable, name);
		}
		var b = name.getBytes(StandardCharsets.UTF_8);
		var len = b.length;
		var ascii = len == name.length();
		if (ascii && len <= 64) {
			os.write(0x80 + len - 1);
			os.write(b);
		} else if (!ascii && len <= 56) {
			os.write(0xC0 + len - 2);
			os.write(b);
		} else {
			os.write(TOKEN_LONG_NAME);
			os.write(b);
			os.write(TOKEN_END_STRING);
		}
	}

	/**
	 * Returns the number of entries currently in the shared name table.
	 *
	 * @return The entry count.
	 */
	int sharedNameCount() {
		return nameTable.size();
	}

	/**
	 * Returns the number of entries currently in the shared string table.
	 *
	 * @return The entry count.
	 */
	int sharedStringCount() {
		return stringTable.size();
	}

	private static void register(Map<String,Integer> table, String s) {
		if (table.size() == TABLE_SIZE)
			table.clear();
		table.put(s, table.size());
	}

	/*
	 * Variable-length integer: big-endian 7-bit groups, the final byte carries 6 bits and has its high bit set.
	 */
	private void writeVInt(long v) throws IOException {
		var buf = new byte[10];
		var pos = 10;
		buf[--pos] = (byte)(0x80 | (v & 0x3F));
		v >>>= 6;
		while (v != 0) {
			buf[--pos] = (byte)(v & 0x7F);
			v >>>= 7;
		}
		os.write(buf, pos, 10 - pos);
	}

	/*
	 * 7-bit safe encoding: every 7 input bytes become 8 output bytes; n trailing bytes become n+1 output bytes
	 * whose last byte holds the n remaining bits, right-aligned.
	 */
	private void write7Bit(byte[] b) throws IOException {
		var out = new byte[(b.length / 7) * 8 + (b.length % 7 == 0 ? 0 : b.length % 7 + 1)];
		var o = 0;
		var i = 0;
		while (b.length - i >= 7) {
			var acc = 0L;
			for (var k = 0; k < 7; k++)
				acc = (acc << 8) | (b[i + k] & 0xFF);
			for (var shift = 49; shift >= 0; shift -= 7)
				out[o++] = (byte)((acc >>> shift) & 0x7F);
			i += 7;
		}
		var n = b.length - i;
		if (n > 0) {
			var acc = 0L;
			for (var k = 0; k < n; k++)
				acc = (acc << 8) | (b[i + k] & 0xFF);
			var bits = n * 8;
			for (var k = 0; k < n; k++) {
				bits -= 7;
				out[o++] = (byte)((acc >>> bits) & 0x7F);
			}
			out[o] = (byte)(acc & ((1L << n) - 1));
		}
		os.write(out);
	}
}
