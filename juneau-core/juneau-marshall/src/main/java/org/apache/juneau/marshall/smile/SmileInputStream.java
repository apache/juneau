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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.nio.*;
import java.nio.charset.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Low-level Smile reader: header validation, token decoding, and the shared name and shared string tables.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * 	<li class='note'>Wire-declared lengths are bounded by {@link #setMaxLength(int)}, and payloads are read in chunks
 * 		so memory use tracks the bytes actually received rather than the declared length.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Smile">Smile</a>
 * </ul>
 */
final class SmileInputStream extends ParserInputStream {

	/** The kinds of value that can be read. */
	enum Kind {
		NULL, TRUE, FALSE, INT, LONG, BIG_INTEGER, FLOAT, DOUBLE, BIG_DECIMAL, STRING, BINARY, START_ARRAY, START_OBJECT
	}

	private static final int CHUNK_SIZE = 64 * 1024;
	private static final int TABLE_SIZE = SmileOutputStream.TABLE_SIZE;
	private static final int MAX_SHARED_STRING_BYTES = SmileOutputStream.MAX_SHARED_STRING_BYTES;

	private boolean sharedNames;
	private boolean sharedStrings;

	private final String[] names = new String[TABLE_SIZE];
	private int nameCount;
	private final String[] strings = new String[TABLE_SIZE];
	private int stringCount;

	private int pushedBack = -1;
	private Object value;

	/**
	 * Constructor.
	 *
	 * @param pipe The parser input.
	 * @throws IOException Thrown by underlying stream.
	 */
	SmileInputStream(ParserPipe pipe) throws IOException {
		super(pipe);
	}

	@Override /* InputStream */
	public int read() throws IOException {
		if (pushedBack != -1) {
			var b = pushedBack;
			pushedBack = -1;
			return b;
		}
		return super.read();
	}

	private int readByte() throws IOException {
		var b = read();
		if (b == -1)
			throw ioex("Unexpected end of Smile input");
		return b;
	}

	/**
	 * Reads and validates the 4-byte header.
	 *
	 * @throws IOException On a malformed header or truncated input.
	 */
	void readHeader() throws IOException {
		if (readByte() != 0x3A || readByte() != 0x29 || readByte() != 0x0A)
			throw ioex("Invalid Smile header");
		var flags = readByte();
		if ((flags & 0xF8) != 0)
			throw ioex("Unsupported Smile header flags: 0x%02X", flags);
		sharedNames = (flags & 0x01) != 0;
		sharedStrings = (flags & 0x02) != 0;
	}

	/**
	 * Verifies that nothing but an optional end-of-content marker follows the root value.
	 *
	 * @throws IOException If other bytes follow.
	 */
	void readEnd() throws IOException {
		var b = read();
		if (b == -1)
			return;
		if (b == 0xFF && read() == -1)
			return;
		throw ioex("Unexpected data after Smile root value");
	}

	/**
	 * Returns the value read by the last call to {@link #next()}.
	 *
	 * @return The value; <jk>null</jk> for null and container starts.
	 */
	Object value() {
		return value;
	}

	/**
	 * Returns the number of entries in the shared name table.
	 *
	 * @return The entry count.
	 */
	int sharedNameCount() {
		return nameCount;
	}

	/**
	 * Returns the number of entries in the shared string table.
	 *
	 * @return The entry count.
	 */
	int sharedStringCount() {
		return stringCount;
	}

	/**
	 * Reads the next value token and decodes its payload.
	 *
	 * @return The kind of value read.
	 * @throws IOException On malformed or truncated input, or a violated length limit.
	 */
	@SuppressWarnings({
		"java:S3776", // Cognitive complexity acceptable: flat token dispatch.
		"java:S1541" // Cyclomatic complexity acceptable: flat token dispatch.
	})
	Kind next() throws IOException {
		var t = readByte();
		value = null;
		if (t >= 0xC0 && t <= 0xDF) {
			value = zigZagInt(t & 0x1F);
			return Kind.INT;
		}
		if (t >= 0x01 && t <= 0x1F)
			return string(sharedString(t - 1));
		if (t >= 0x40 && t <= 0x7F)
			return string(shortString(t < 0x60 ? t - 0x3F : t - 0x60 + 33, true));
		if (t >= 0x80 && t <= 0xBF)
			return string(shortString(t < 0xA0 ? t - 0x80 + 2 : t - 0xA0 + 34, false));
		switch (t) {
			case 0x20:
				return string("");
			case 0x21:
				return Kind.NULL;
			case 0x22:
				return Kind.FALSE;
			case 0x23:
				return Kind.TRUE;
			case 0x24:
				return readInt32();
			case 0x25:
				value = zigZag(readVInt());
				return Kind.LONG;
			case 0x26:
				return readBigInteger();
			case 0x28:
				return readFloat();
			case 0x29:
				return readDouble();
			case 0x2A:
				return readBigDecimal();
			case 0xE0:
				return string(longString(true));
			case 0xE4:
				return string(longString(false));
			case 0xE8:
				return readBinary(false);
			case 0xFD:
				return readBinary(true);
			case 0xEC, 0xED, 0xEE, 0xEF:
				return string(sharedString(((t & 3) << 8) | readByte()));
			case 0xF8:
				return Kind.START_ARRAY;
			case 0xFA:
				return Kind.START_OBJECT;
			default:
				throw ioex("Invalid Smile value token: 0x%02X", t);
		}
	}

	/**
	 * Checks for the end of an array.
	 *
	 * @param count The number of elements read so far.
	 * @return <jk>true</jk> if another element follows; <jk>false</jk> if the end-of-array token was consumed.
	 * @throws IOException On truncated input or when the element count exceeds the maximum length.
	 */
	boolean hasNextElement(int count) throws IOException {
		checkLength(count, "array");
		var b = readByte();
		if (b == 0xF9)
			return false;
		pushedBack = b;
		return true;
	}

	/**
	 * Reads the next property name.
	 *
	 * @param count The number of properties read so far.
	 * @return The name, or <jk>null</jk> if the end-of-object token was consumed.
	 * @throws IOException On a malformed name token, truncated input, or when the property count exceeds the maximum length.
	 */
	String nextName(int count) throws IOException {
		checkLength(count, "object");
		var t = readByte();
		if (t == 0xFB)
			return null;
		if (t == 0x20)
			return "";
		if (t >= 0x40 && t <= 0x7F)
			return sharedName(t - 0x40);
		if (t >= 0x30 && t <= 0x33)
			return sharedName(((t & 3) << 8) | readByte());
		if (t == 0x34)
			return registerName(utf8(readUntilEndString()));
		if (t >= 0x80 && t <= 0xBF)
			return registerName(ascii(readBytes(t - 0x80 + 1)));
		if (t >= 0xC0 && t <= 0xF7)
			return registerName(utf8(readBytes(t - 0xC0 + 2)));
		throw ioex("Invalid Smile name token: 0x%02X", t);
	}

	private static int zigZagInt(int v) {
		return (v >>> 1) ^ -(v & 1);
	}

	private static long zigZag(long v) {
		return (v >>> 1) ^ -(v & 1);
	}

	private Kind string(String s) {
		value = s;
		return Kind.STRING;
	}

	private String sharedString(int idx) throws IOException {
		if (! sharedStrings)
			throw ioex("Smile shared string reference used but the header does not enable shared strings");
		if (idx >= stringCount)
			throw ioex("Undefined Smile shared string reference: %s", idx);
		return strings[idx];
	}

	private String sharedName(int idx) throws IOException {
		if (! sharedNames)
			throw ioex("Smile shared name reference used but the header does not enable shared names");
		if (idx >= nameCount)
			throw ioex("Undefined Smile shared name reference: %s", idx);
		return names[idx];
	}

	private String registerName(String s) {
		if (sharedNames) {
			if (nameCount == TABLE_SIZE)
				nameCount = 0;
			names[nameCount++] = s;
		}
		return s;
	}

	private String shortString(int len, boolean ascii) throws IOException {
		var b = readBytes(len);
		var s = ascii ? ascii(b) : utf8(b);
		if (sharedStrings && len <= MAX_SHARED_STRING_BYTES) {
			if (stringCount == TABLE_SIZE)
				stringCount = 0;
			strings[stringCount++] = s;
		}
		return s;
	}

	private String longString(boolean ascii) throws IOException {
		var b = readUntilEndString();
		return ascii ? ascii(b) : utf8(b);
	}

	private Kind readInt32() throws IOException {
		var v = zigZag(readVInt());
		if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE)
			throw ioex("Smile 32-bit integer out of range: %s", v);
		value = (int)v;
		return Kind.INT;
	}

	private Kind readBigInteger() throws IOException {
		value = new BigInteger(readBytesLength7("big integer"));
		return Kind.BIG_INTEGER;
	}

	private Kind readBigDecimal() throws IOException {
		var scale = zigZag(readVInt());
		if (scale < Integer.MIN_VALUE || scale > Integer.MAX_VALUE)
			throw ioex("Smile big decimal scale out of range: %s", scale);
		value = new BigDecimal(new BigInteger(readBytesLength7("big decimal")), (int)scale);
		return Kind.BIG_DECIMAL;
	}

	private byte[] readBytesLength7(String what) throws IOException {
		var len = checkLength(readVInt(), what);
		if (len == 0)
			throw ioex("Empty Smile %s payload", what);
		return decode7(readBytes(encodedLength(len)), len);
	}

	private Kind readFloat() throws IOException {
		var first = readByte();
		if (first > 0x0F)
			throw ioex("Invalid Smile 32-bit float encoding");
		var bits = first;
		for (var i = 0; i < 4; i++)
			bits = (bits << 7) | sevenBits();
		value = Float.intBitsToFloat(bits);
		return Kind.FLOAT;
	}

	private Kind readDouble() throws IOException {
		var first = readByte();
		if (first > 1)
			throw ioex("Invalid Smile 64-bit float encoding");
		var bits = (long)first;
		for (var i = 0; i < 9; i++)
			bits = (bits << 7) | sevenBits();
		value = Double.longBitsToDouble(bits);
		return Kind.DOUBLE;
	}

	private int sevenBits() throws IOException {
		var b = readByte();
		if (b > 0x7F)
			throw ioex("Invalid Smile 7-bit data byte: 0x%02X", b);
		return b;
	}

	private Kind readBinary(boolean raw) throws IOException {
		var len = checkLength(readVInt(), "binary");
		value = raw ? readBytes(len) : decode7(readBytes(encodedLength(len)), len);
		return Kind.BINARY;
	}

	private static int encodedLength(int len) {
		return (len / 7) * 8 + (len % 7 == 0 ? 0 : len % 7 + 1);
	}

	/*
	 * Reads a variable-length integer: big-endian 7-bit groups, the final byte carries 6 bits and has its high bit set.
	 */
	private long readVInt() throws IOException {
		var v = 0L;
		for (var i = 0; i < 10; i++) {
			var b = readByte();
			if ((b & 0x80) != 0) {
				if ((v >>> 58) != 0)
					throw invalidVInt();
				return (v << 6) | (b & 0x3F);
			}
			if ((v >>> 57) != 0)
				throw invalidVInt();
			v = (v << 7) | b;
		}
		throw invalidVInt();
	}

	private static IOException invalidVInt() {
		return ioex("Invalid Smile variable-length integer");
	}

	private static byte[] decode7(byte[] enc, int rawLen) throws IOException {
		var out = new byte[rawLen];
		var i = 0;
		var o = 0;
		while (rawLen - o >= 7) {
			var acc = 0L;
			for (var k = 0; k < 8; k++)
				acc = (acc << 7) | check7(enc[i++]);
			for (var shift = 48; shift >= 0; shift -= 8)
				out[o++] = (byte)(acc >>> shift);
		}
		var n = rawLen - o;
		if (n > 0) {
			var acc = 0L;
			for (var k = 0; k < n; k++)
				acc = (acc << 7) | check7(enc[i++]);
			var last = check7(enc[i]);
			if ((last >> n) != 0)
				throw ioex("Invalid Smile 7-bit padding bits");
			acc = (acc << n) | last;
			for (var shift = (n - 1) * 8; shift >= 0; shift -= 8)
				out[o++] = (byte)(acc >>> shift);
		}
		return out;
	}

	private static int check7(byte b) throws IOException {
		if (b < 0)
			throw ioex("Invalid Smile 7-bit data byte: 0x%02X", b & 0xFF);
		return b;
	}

	private static String ascii(byte[] b) throws IOException {
		for (var x : b)
			if (x < 0)
				throw ioex("Invalid non-ASCII byte in Smile ASCII string: 0x%02X", x & 0xFF);
		return new String(b, StandardCharsets.US_ASCII);
	}

	private static String utf8(byte[] b) throws IOException {
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(b)).toString();
		} catch (CharacterCodingException e) {
			throw ioex("Invalid UTF-8 in Smile string");
		}
	}

	/*
	 * Reads exactly n bytes, in chunks so allocation tracks what was actually received.
	 */
	private byte[] readBytes(int n) throws IOException {
		if (n <= CHUNK_SIZE) {
			var b = new byte[n];
			readFully(b, 0, n);
			return b;
		}
		var baos = new ByteArrayOutputStream();
		var chunk = new byte[CHUNK_SIZE];
		var remaining = n;
		while (remaining > 0) {
			var c = Math.min(remaining, CHUNK_SIZE);
			readFully(chunk, 0, c);
			baos.write(chunk, 0, c);
			remaining -= c;
		}
		return baos.toByteArray();
	}

	private void readFully(byte[] b, int off, int len) throws IOException {
		for (var i = 0; i < len; i++)
			b[off + i] = (byte)readByte();
	}

	/*
	 * Reads bytes up to (and consuming) the end-of-string token, bounded by the maximum length.
	 */
	private byte[] readUntilEndString() throws IOException {
		var baos = new ByteArrayOutputStream();
		while (true) {
			var b = readByte();
			if (b == 0xFC)
				return baos.toByteArray();
			checkLength(baos.size() + 1L, "string");
			baos.write(b);
		}
	}
}
