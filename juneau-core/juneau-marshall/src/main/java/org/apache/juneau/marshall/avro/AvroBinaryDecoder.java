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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Avro binary datum reader over one in-memory block.
 *
 * <p>
 * Every length and count read from the data is checked against the bytes remaining before anything is allocated.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
final class AvroBinaryDecoder {

	private static final String EOF = "Unexpected end of data";

	private final byte[] buf;
	private int pos;
	private final int limit;
	private final int maxElements;

	/**
	 * Constructor.
	 *
	 * @param buf The data.
	 * @param off The offset of the first byte.
	 * @param len The number of bytes.
	 * @param maxElements The maximum number of items allowed in one array or map.
	 */
	AvroBinaryDecoder(byte[] buf, int off, int len, int maxElements) {
		this.buf = buf;
		this.pos = off;
		this.limit = off + len;
		this.maxElements = maxElements;
	}

	/**
	 * Returns the number of unread bytes.
	 *
	 * @return The number of unread bytes.
	 */
	int remaining() {
		return limit - pos;
	}

	/**
	 * Reads an Avro long.
	 *
	 * @return The value.
	 * @throws IOException If the data is truncated or the varint is out of range.
	 */
	long readLong() throws IOException {
		long v = 0;
		for (var shift = 0; shift < 70; shift += 7) {
			if (pos >= limit)
				throw ioex(EOF);
			var b = buf[pos++];
			v |= (long)(b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				if (shift == 63 && (b & 0x7E) != 0)
					throw ioex("Varint out of range");
				return (v >>> 1) ^ -(v & 1);
			}
		}
		throw ioex("Varint too long");
	}

	/**
	 * Reads an Avro int.
	 *
	 * @return The value.
	 * @throws IOException If the data is truncated or the value is out of the int range.
	 */
	int readInt() throws IOException {
		var v = readLong();
		if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE)
			throw ioex("Int out of range: %s", v);
		return (int)v;
	}

	/**
	 * Reads an Avro boolean.
	 *
	 * @return The value.
	 * @throws IOException If the data is truncated or the byte is not 0 or 1.
	 */
	boolean readBoolean() throws IOException {
		if (pos >= limit)
			throw ioex(EOF);
		var b = buf[pos++];
		if (b != 0 && b != 1)
			throw ioex("Invalid boolean byte: %s", b);
		return b == 1;
	}

	/**
	 * Reads an Avro float.
	 *
	 * @return The value.
	 * @throws IOException If the data is truncated.
	 */
	float readFloat() throws IOException {
		need(4);
		var v = ByteBuffer.wrap(buf, pos, 4).order(ByteOrder.LITTLE_ENDIAN).getFloat();
		pos += 4;
		return v;
	}

	/**
	 * Reads an Avro double.
	 *
	 * @return The value.
	 * @throws IOException If the data is truncated.
	 */
	double readDouble() throws IOException {
		need(8);
		var v = ByteBuffer.wrap(buf, pos, 8).order(ByteOrder.LITTLE_ENDIAN).getDouble();
		pos += 8;
		return v;
	}

	/**
	 * Reads Avro bytes.
	 *
	 * @return The value.
	 * @throws IOException If the length is negative or exceeds the remaining data.
	 */
	byte[] readBytes() throws IOException {
		return readFixed(checkedLength());
	}

	/**
	 * Reads a fixed number of raw bytes.
	 *
	 * @param len The number of bytes.
	 * @return The bytes.
	 * @throws IOException If the data is truncated.
	 */
	byte[] readFixed(int len) throws IOException {
		need(len);
		var out = Arrays.copyOfRange(buf, pos, pos + len);
		pos += len;
		return out;
	}

	/**
	 * Reads an Avro string, which must be valid UTF-8.
	 *
	 * @return The value.
	 * @throws IOException If the length is invalid or the bytes are not valid UTF-8.
	 */
	String readString() throws IOException {
		var len = checkedLength();
		need(len);
		var decoder = StandardCharsets.UTF_8.newDecoder()
			.onMalformedInput(CodingErrorAction.REPORT)
			.onUnmappableCharacter(CodingErrorAction.REPORT);
		try {
			var s = decoder.decode(ByteBuffer.wrap(buf, pos, len)).toString();
			pos += len;
			return s;
		} catch (CharacterCodingException e) {
			throw ioex(e, "Invalid UTF-8 in string");
		}
	}

	/**
	 * Reads the index of a union branch or enum symbol, checking it against the number of choices.
	 *
	 * @param count The number of branches or symbols.
	 * @param what A description of what is being read, used in the error message.
	 * @return The index.
	 * @throws IOException If the index is out of range.
	 */
	int readIndex(int count, String what) throws IOException {
		var i = readLong();
		if (i < 0 || i >= count)
			throw ioex("%s index out of range: %s", what, i);
		return (int)i;
	}

	/**
	 * Reads the next array or map block header and returns the item count.
	 *
	 * <p>
	 * A negative count (which carries a byte size) is converted to its absolute value.
	 * The count must not push the total over the element limit, and when each item needs at least one byte, it must fit
	 * in the remaining data.
	 *
	 * @param minItemBytes The minimum encoded size of one item (0 for items that encode to nothing).
	 * @param alreadyRead The number of items read from earlier blocks of the same array or map.
	 * @return The number of items in the block; 0 at the end of the array or map.
	 * @throws IOException If the header is invalid.
	 */
	long readBlockCount(int minItemBytes, long alreadyRead) throws IOException {
		var n = readLong();
		if (n == 0)
			return 0;
		if (n < 0) {
			if (n == Long.MIN_VALUE)
				throw ioex("Invalid block count");
			n = -n;
			var size = readLong();
			if (size < 0 || size > remaining())
				throw ioex("Invalid block size: %s", size);
		}
		if (n > maxElements || alreadyRead > maxElements - n)
			throw ioex("Collection size exceeds maximum allowed %s", maxElements);
		if (minItemBytes > 0 && n > remaining() / minItemBytes)
			throw ioex("Block count %s exceeds remaining data", n);
		return n;
	}

	private int checkedLength() throws IOException {
		var len = readLong();
		if (len < 0)
			throw ioex("Invalid length (negative): %s", len);
		if (len > remaining())
			throw ioex("Length %s exceeds remaining data %s", len, remaining());
		return (int)len;
	}

	private void need(int n) throws IOException {
		if (n > remaining())
			throw ioex(EOF);
	}
}
