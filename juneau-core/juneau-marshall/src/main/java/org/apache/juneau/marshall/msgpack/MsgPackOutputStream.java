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

import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.marshall.msgpack.DataType.*;

import java.io.*;
import java.math.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized output stream for serializing MessagePack streams.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>
 * 		This class is not intended for external use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/MessagePackSupport">MessagePack</a>

 * </ul>
 */
@SuppressWarnings({
	"java:S127", // The UTF-8 length/write loops advance i again to consume the low surrogate of a surrogate pair.
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S4349", // write(byte[],int,int) is intentionally omitted; MsgPack writes single structured bytes via write(int); bulk array writes are not part of this protocol API
	"resource" // OutputStream resource managed by calling code
})
public class MsgPackOutputStream extends OutputStream {

	private final OutputStream os;
	private final BinaryTracer tracer;

	private static final long L2X31 = ((long)(1 << 30)) * 2;
	private static final long L2X32 = L2X31 * 2;

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.
	 */
	protected MsgPackOutputStream(OutputStream os) {
		this(os, null, 0);
	}

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 * @param startOffset The offset of the first byte this stream will write, in the tracer's output.
	 */
	protected MsgPackOutputStream(OutputStream os, BinaryTracer tracer, long startOffset) {
		this.os = tracer == null ? os : tracer.wrap(os, startOffset);
		this.tracer = tracer;
	}

	/**
	 * Returns <jk>true</jk> if this stream reports a trace.
	 *
	 * @return <jk>true</jk> if this stream reports a trace.
	 */
	boolean isTracing() {
		return tracer != null;
	}

	/**
	 * Arms the role and label for the next token.  Does nothing when tracing is off.
	 *
	 * @param role The role of the next token.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void label(BinaryRole role, String label) {
		if (tracer != null)
			tracer.label(role, label);
	}

	/**
	 * Reports any bytes written since the last token.  Does nothing when tracing is off.
	 */
	void finishTrace() {
		if (tracer != null)
			tracer.finish();
	}

	private long begin() {
		return tracer == null ? 0 : tracer.begin();
	}

	private MsgPackOutputStream end(long start, BinaryKind kind, String detail, String value) {
		if (tracer != null)
			tracer.end(start, kind, detail, value);
		return this;
	}

	@Override /* Overridden from OutputStream */
	public void write(int b) {
		try {
			os.write(b);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	private static int getUtf8ByteLength(CharSequence cs) {
		var count = 0;
		for (int i = 0, len = cs.length(); i < len; i++) {
			var ch = cs.charAt(i);
			if (ch <= 0x7F) {
				count++;
			} else if (ch <= 0x7FF) {
				count += 2;
			} else if (Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(cs.charAt(i + 1))) {
				count += 4;
				++i;
			} else {
				// BMP char, or an unpaired surrogate emitted as U+FFFD (3 bytes) to match String.getBytes(UTF_8).
				count += 3;
			}
		}
		return count;
	}

	
	private int writeUtf8To(CharSequence in) {
		var count = 0;
		for (int i = 0, len = in.length(); i < len; i++) {
			var c = (in.charAt(i) & 0xFFFF);
			if (c <= 0x7F) {
				write((byte)(c & 0xFF));
				count++;
			} else if (c <= 0x7FF) {
				write((byte)(0xC0 + ((c >> 6) & 0x1F)));
				write((byte)(0x80 + (c & 0x3F)));
				count += 2;
			} else if (c >= 0xD800 && c <= 0xDBFF && i + 1 < len && Character.isLowSurrogate(in.charAt(i + 1))) {
				int jchar2 = in.charAt(++i) & 0xFFFF;
				int n = (c << 10) + jchar2 + 0xFCA02400;
				write((byte)(0xF0 + ((n >> 18) & 0x07)));
				write((byte)(0x80 + ((n >> 12) & 0x3F)));
				write((byte)(0x80 + ((n >> 6) & 0x3F)));
				write((byte)(0x80 + (n & 0x3F)));
				count += 4;
			} else if (c >= 0xD800 && c <= 0xDFFF) {
				// Unpaired surrogate -> U+FFFD replacement char (matches String.getBytes(UTF_8) and the
				// length predicted by getUtf8ByteLength).  Prevents reading past the end of the input (G9).
				write((byte)0xEF);
				write((byte)0xBF);
				write((byte)0xBD);
				count += 3;
			} else {
				write((byte)(0xE0 + ((c >> 12) & 0x0F)));
				write((byte)(0x80 + ((c >> 6) & 0x3F)));
				write((byte)(0x80 + (c & 0x3F)));
				count += 3;
			}
		}
		return count;
	}

	/**
	 * Same as {@link #write(int)}.
	 */
	MsgPackOutputStream append(byte b) {
		try {
			os.write(b);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
		return this;
	}

	/**
	 * Same as {@link #write(byte[])}.
	 */
	MsgPackOutputStream append(byte[] b) {
		try {
			os.write(b);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
		return this;
	}

	/**
	 * Appends one byte to the stream.
	 */
	MsgPackOutputStream append1(int i) {
		try {
			os.write(i);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
		return this;
	}

	/**
	 * Appends two bytes to the stream.
	 */
	MsgPackOutputStream append2(int i) {
		return append1(i >> 8).append1(i);
	}

	/**
	 * Appends four bytes to the stream.
	 */
	MsgPackOutputStream append4(int i) {
		return append1(i >> 24).append1(i >> 16).append1(i >> 8).append1(i);
	}

	/**
	 * Appends eight bytes to the stream.
	 */
	MsgPackOutputStream append8(long l) {
		return append1((int)(l >> 56)).append1((int)(l >> 48)).append1((int)(l >> 40)).append1((int)(l >> 32)).append1((int)(l >> 24)).append1((int)(l >> 16)).append1((int)(l >> 8)).append1((int)(l));
	}

	/**
	 * Appends a MsgPack {@code ext} field (typed binary) to the stream.
	 *
	 * <p>
	 * Selects the smallest framing that fits the payload length: fixext1/2/4/8/16 for the five
	 * exact lengths, else ext8 / ext16 / ext32 with a length prefix; the type byte and payload
	 * are appended after the framing header.
	 *
	 * @param type The {@code ext} type byte (signed; range {@code -128..127}).
	 * @param payload The {@code ext} payload bytes.
	 * @return This stream.
	 */
	MsgPackOutputStream writeExt(int type, byte[] payload) {
		var t = begin();
		writeExtBytes(type, payload);
		return end(t, BinaryKind.EXTENSION, "ext(" + type + ")", tracer == null ? null : BinaryTracer.bytes(payload));
	}

	private void writeExtBytes(int type, byte[] payload) {
		var n = payload.length;
		switch (n) {
			case 1: append1(FIXEXT1).append1(type).append(payload); return;
			case 2: append1(FIXEXT2).append1(type).append(payload); return;
			case 4: append1(FIXEXT4).append1(type).append(payload); return;
			case 8: append1(FIXEXT8).append1(type).append(payload); return;
			case 16: append1(FIXEXT16).append1(type).append(payload); return;
			default: break;
		}
		if (n < (1 << 8))
			append1(EXT8).append1(n).append1(type).append(payload);
		else if (n < (1 << 16))
			append1(EXT16).append2(n).append1(type).append(payload);
		else
			append1(EXT32).append4(n).append1(type).append(payload);
	}

	/**
	 * Appends a binary field to the stream.
	 */
	MsgPackOutputStream appendBinary(byte[] b) {
		var t = begin();
		appendBinaryBytes(b);
		if (tracer == null)
			return this;
		var d = binName(b.length);
		return end(t, BinaryKind.BINARY, d + "(" + b.length + ")", BinaryTracer.bytes(b));
	}

	private MsgPackOutputStream appendBinaryBytes(byte[] b) {
		// bin 8 stores a byte array whose length is up to (2^8)-1 bytes:
		// +--------+--------+========+
		// |  0xc4  |XXXXXXXX|  data  |
		// +--------+--------+========+
		//
		// bin 16 stores a byte array whose length is up to (2^16)-1 bytes:
		// +--------+--------+--------+========+
		// |  0xc5  |YYYYYYYY|YYYYYYYY|  data  |
		// +--------+--------+--------+========+
		//
		// bin 32 stores a byte array whose length is up to (2^32)-1 bytes:
		// +--------+--------+--------+--------+--------+========+
		// |  0xc6  |ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|  data  |
		// +--------+--------+--------+--------+--------+========+
		//
		// where
		// * XXXXXXXX is a 8-bit unsigned integer which represents N
		// * YYYYYYYY_YYYYYYYY is a 16-bit big-endian unsigned integer which represents N
		// * ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ is a 32-bit big-endian unsigned integer which represents N
		// * N is the length of data

		if (b.length < (1 << 8))
			return append1(BIN8).append1(b.length).append(b);
		if (b.length < (1 << 16))
			return append1(BIN16).append2(b.length).append(b);
		return append1(BIN32).append4(b.length).append(b);
	}

	/**
	 * Appends a binary field to the stream.
	 */
	MsgPackOutputStream appendBinary(InputStream is) {
		var baos = new ByteArrayOutputStream();
		pipe(is, baos, x -> {
			throw new SerializeException(x);
		});
		return appendBinary(baos.toByteArray());
	}

	/**
	 * Appends a boolean to the stream.
	 */
	MsgPackOutputStream appendBoolean(boolean b) {
		var t = begin();
		append1(b ? TRUE : FALSE);
		return end(t, BinaryKind.BOOLEAN, String.valueOf(b), null);
	}

	/**
	 * Appends a double to the stream.
	 */
	MsgPackOutputStream appendDouble(double d) {
		// FLOAT64      = 0xCB,  //   float 64       11001011     0xcb
		var t = begin();
		append1(FLOAT64).append8(Double.doubleToLongBits(d));
		return end(t, BinaryKind.FLOAT, "float64", tracer == null ? null : String.valueOf(d));
	}

	/**
	 * Appends a float to the stream.
	 */
	MsgPackOutputStream appendFloat(float f) {
		// FLOAT32      = 0xCA,  //   float 32       11001010     0xca
		var t = begin();
		append1(FLOAT32).append4(Float.floatToIntBits(f));
		return end(t, BinaryKind.FLOAT, "float32", tracer == null ? null : String.valueOf(f));

	}

	/**
	 * Appends an integer to the stream.
	 */
	@SuppressWarnings({
		"java:S125" // MsgPack format type byte reference - documentation, not commented-out code
	})
	MsgPackOutputStream appendInt(int i) {
		var t = begin();
		appendIntBytes(i);
		if (tracer == null)
			return this;
		return end(t, BinaryKind.INTEGER, intName(i), String.valueOf(i));
	}

	private static String binName(int length) {
		if (length < (1 << 8))
			return "bin8";
		return length < (1 << 16) ? "bin16" : "bin32";
	}

	private static String intName(int i) {
		if (i >= 0) {
			if (i < (1 << 7))
				return "fixint";
			if (i < (1 << 8))
				return "uint8";
			return i < (1 << 16) ? "uint16" : "uint32";
		}
		if (i >= -32)
			return "fixint";
		if (i >= -(1 << 7))
			return "int8";
		return i >= -(1 << 15) ? "int16" : "int32";
	}

	private static String strName(int length) {
		if (length < 32)
			return "fixstr";
		if (length < (1 << 8))
			return "str8";
		return length < (1 << 16) ? "str16" : "str32";
	}

	private MsgPackOutputStream appendIntBytes(int i) {
		// POSFIXINT_L  = 0x00,  pos fixint     0xxxxxxx     0x00 - 0x7f
		// POSFIXINT_U  = 0x7F
		// UINT8        = 0xCC   uint 8         11001100     0xcc
		// UINT16       = 0xCD   uint 16        11001101     0xcd
		// UINT32       = 0xCE   uint 32        11001110     0xce
		// UINT64       = 0xCF   uint 64        11001111     0xcf
		// INT8         = 0xD0   int 8          11010000     0xd0
		// INT16        = 0xD1   int 16         11010001     0xd1
		// INT32        = 0xD2   int 32         11010010     0xd2
		// INT64        = 0xD3   int 64         11010011     0xd3
		// NEGFIXINT_L  = 0xE0   neg fixint     111xxxxx     0xe0 - 0xff
		// NEGFIXINT_U  = 0xFF
		if (i >= 0) {
			if (i < (1 << 7))
				return append1(i);
			if (i < (1 << 8))
				return append1(UINT8).append1(i);
			if (i < (1 << 16))
				return append1(UINT16).append2(i);
			return append1(UINT32).append4(i);
		}
		if (i >= -32)
			return append((byte)i);
		if (i >= -(1 << 7))
			return append1(INT8).append1(i);
		if (i >= -(1 << 15))
			return append1(INT16).append2(i);
		return append1(INT32).append4(i);
	}

	/**
	 * Appends a long to the stream.
	 */
	MsgPackOutputStream appendLong(long l) {
		if (l >= L2X31 && l < L2X32) {
			var t = begin();
			append1(UINT32).append4((int)l);
			return end(t, BinaryKind.INTEGER, "uint32", String.valueOf(l));
		}
		if (l < L2X31 && l >= -L2X31)
			return appendInt((int)l);
		var t = begin();
		if (l >= 0) {
			append1(UINT64).append8(l);
			return end(t, BinaryKind.INTEGER, "uint64", String.valueOf(l));
		}
		append1(INT64).append8(l);
		return end(t, BinaryKind.INTEGER, "int64", String.valueOf(l));
	}

	/**
	 * Appends a NULL flag to the stream.
	 */
	MsgPackOutputStream appendNull() {
		var t = begin();
		append1(NIL);
		return end(t, BinaryKind.NULL, "nil", null);
	}

	/**
	 * Appends a generic Number to the stream.
	 */
	MsgPackOutputStream appendNumber(Number n) {
		var c = n.getClass();
		if (c == Integer.class || c == Short.class || c == Byte.class || c == AtomicInteger.class)
			return appendInt(n.intValue());
		if (c == Long.class || c == AtomicLong.class)
			return appendLong(n.longValue());
		if (c == Float.class)
			return appendFloat(n.floatValue());
		if (c == Double.class)
			return appendDouble(n.doubleValue());
		if (c == BigInteger.class)
			return appendBigInteger((BigInteger)n);
		if (c == BigDecimal.class)
			return appendBigDecimal((BigDecimal)n);
		return appendInt(0);
	}

	/**
	 * Appends a {@link BigDecimal} to the stream as a 64-bit float.
	 *
	 * <p>
	 * Values that cannot be represented exactly as a double throw a {@link SerializeException}
	 * rather than silently losing precision.
	 *
	 * @param value The value to append.  Must not be <jk>null</jk>.
	 * @return This stream.
	 */
	MsgPackOutputStream appendBigDecimal(BigDecimal value) {
		reqnn("value", value);
		if (! fitsDouble(value))
			throw new SerializeException("BigDecimal value '%s' is outside the precision supported by MessagePack float types (64-bit).", value);
		return appendDouble(value.doubleValue());
	}

	/**
	 * Returns <jk>true</jk> if the number is a {@link BigDecimal} or {@link BigInteger} that MessagePack numbers cannot hold.
	 *
	 * @param n The number.  Must not be <jk>null</jk>.
	 * @return <jk>true</jk> if writing the number as a MessagePack number would throw.
	 */
	static boolean isUnrepresentable(Number n) {
		if (n instanceof BigDecimal bd)
			return ! fitsDouble(bd);
		if (n instanceof BigInteger bi)
			return ! fitsInt64(bi);
		return false;
	}

	@SuppressWarnings({
		"java:S2111" // new BigDecimal(double) is intended: it is the exact binary expansion of the double, which a BigDecimal holding that exact value must be accepted as
	})
	private static boolean fitsDouble(BigDecimal value) {
		var d = value.doubleValue();
		return ! Double.isInfinite(d) && (new BigDecimal(d).compareTo(value) == 0 || BigDecimal.valueOf(d).compareTo(value) == 0);
	}

	private static boolean fitsInt64(BigInteger value) {
		return value.bitLength() < 64 || (value.signum() > 0 && value.bitLength() == 64);
	}

	/**
	 * Appends a {@link BigInteger} to the stream without loss of magnitude.
	 *
	 * <p>
	 * Values within signed {@code long} range are emitted via {@link #appendLong(long)}; positive values in
	 * {@code [2^63, 2^64-1]} are emitted as an unsigned 64-bit integer (UINT64).  Values outside the 64-bit
	 * range cannot be represented by any MessagePack integer type and throw a {@link SerializeException}
	 * rather than silently truncating (G4).
	 *
	 * @param value The value to append.  Must not be <jk>null</jk>.
	 * @return This stream.
	 */
	MsgPackOutputStream appendBigInteger(BigInteger value) {
		reqnn("value", value);
		if (value.bitLength() < 64)
			return appendLong(value.longValue());
		if (value.signum() > 0 && value.bitLength() == 64)
		{
			var t = begin();
			append1(UINT64).append8(value.longValue());
			return end(t, BinaryKind.INTEGER, "uint64", value.toString());
		}
		throw new SerializeException("BigInteger value '%s' is outside the range supported by MessagePack integer types (64-bit).", value);
	}

	/**
	 * Appends a string to the stream.
	 */
	MsgPackOutputStream appendString(CharSequence cs) {

		// fixstr stores a byte array whose length is up to 31 bytes:
		// +--------+========+
		// |101XXXXX|  data  |
		// +--------+========+
		//
		// str 8 stores a byte array whose length is up to (2^8)-1 bytes:
		// +--------+--------+========+
		// |  0xd9  |YYYYYYYY|  data  |
		// +--------+--------+========+
		//
		// str 16 stores a byte array whose length is up to (2^16)-1 bytes:
		// +--------+--------+--------+========+
		// |  0xda  |ZZZZZZZZ|ZZZZZZZZ|  data  |
		// +--------+--------+--------+========+
		//
		// str 32 stores a byte array whose length is up to (2^32)-1 bytes:
		// +--------+--------+--------+--------+--------+========+
		// |  0xdb  |AAAAAAAA|AAAAAAAA|AAAAAAAA|AAAAAAAA|  data  |
		// +--------+--------+--------+--------+--------+========+
		// where
		// * XXXXX is a 5-bit unsigned integer which represents N
		// * YYYYYYYY is a 8-bit unsigned integer which represents N
		// * ZZZZZZZZ_ZZZZZZZZ is a 16-bit big-endian unsigned integer which represents N
		// * AAAAAAAA_AAAAAAAA_AAAAAAAA_AAAAAAAA is a 32-bit big-endian unsigned integer which represents N
		// * N is the length of data

		var t = begin();
		int length = getUtf8ByteLength(cs);
		if (length < 32)
			append1(0xA0 + length);
		else if (length < (1 << 8))
			append1(STR8).append1(length);
		else if (length < (1 << 16))
			append1(STR16).append2(length);
		else
			append1(STR32).append4(length);

		int length2 = writeUtf8To(cs);

		if (length != length2)
			throw new SerializeException("Unexpected length.  Expected=%s, Actual=%s", length, length2);

		if (tracer == null)
			return this;
		var d = strName(length);
		return end(t, BinaryKind.STRING, d + "(" + length + ")", BinaryTracer.text(cs));
	}

	/**
	 * Appends an array data type flag to the stream.
	 */
	MsgPackOutputStream startArray(int size) {
		// fixarray stores an array whose length is up to 15 elements:
		// +--------+~~~~~~~~~~~~~~~~~+
		// |1001XXXX|    N objects    |
		// +--------+~~~~~~~~~~~~~~~~~+
		//
		// array 16 stores an array whose length is up to (2^16)-1 elements:
		// +--------+--------+--------+~~~~~~~~~~~~~~~~~+
		// |  0xdc  |YYYYYYYY|YYYYYYYY|    N objects    |
		// +--------+--------+--------+~~~~~~~~~~~~~~~~~+
		//
		// array 32 stores an array whose length is up to (2^32)-1 elements:
		// +--------+--------+--------+--------+--------+~~~~~~~~~~~~~~~~~+
		// |  0xdd  |ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|    N objects    |
		// +--------+--------+--------+--------+--------+~~~~~~~~~~~~~~~~~+
		//
		// where
		// * XXXX is a 4-bit unsigned integer which represents N
		// * YYYYYYYY_YYYYYYYY is a 16-bit big-endian unsigned integer which represents N
		// * ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ is a 32-bit big-endian unsigned integer which represents N
		//     N is the size of a array

		return head(size, false, size);
	}

	/**
	 * Writes an array head and reports it as an array whose children are reported separately (by a merged fork).
	 *
	 * @param size The number of elements.
	 * @return This stream.
	 */
	MsgPackOutputStream startArrayHead(int size) {
		return head(size, false, 0);
	}

	/**
	 * Writes a map head and reports it as a map whose children are reported separately (by a merged fork).
	 *
	 * @param size The number of entries.
	 * @return This stream.
	 */
	MsgPackOutputStream startMapHead(int size) {
		return head(size, true, 0);
	}

	@SuppressWarnings({
		"java:S3776" // Three size classes times map/array make the branching inherent to the header encoding.
	})
	private MsgPackOutputStream head(int size, boolean map, int children) {
		var t = begin();
		String d;
		if (size < 16) {
			append1((map ? 0x80 : 0x90) + size);
			d = map ? "fixmap" : "fixarray";
		} else if (size < (1 << 16)) {
			append1(map ? MAP16 : ARRAY16).append2(size);
			d = map ? "map16" : "array16";
		} else {
			append1(map ? MAP32 : ARRAY32).append4(size);
			d = map ? "map32" : "array32";
		}
		if (tracer != null)
			tracer.open(t, map ? BinaryKind.MAP : BinaryKind.ARRAY, d + "(" + size + ")", children);
		return this;
	}

	/**
	 * Appends a map data type flag to the stream.
	 */
	MsgPackOutputStream startMap(int size) {
		// fixmap stores a map whose length is up to 15 elements
		// +--------+~~~~~~~~~~~~~~~~~+
		// |1000XXXX|   N*2 objects   |
		// +--------+~~~~~~~~~~~~~~~~~+
		//
		// map 16 stores a map whose length is up to (2^16)-1 elements
		// +--------+--------+--------+~~~~~~~~~~~~~~~~~+
		// |  0xde  |YYYYYYYY|YYYYYYYY|   N*2 objects   |
		// +--------+--------+--------+~~~~~~~~~~~~~~~~~+
		//
		// map 32 stores a map whose length is up to (2^32)-1 elements
		// +--------+--------+--------+--------+--------+~~~~~~~~~~~~~~~~~+
		// |  0xdf  |ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|ZZZZZZZZ|   N*2 objects   |
		// +--------+--------+--------+--------+--------+~~~~~~~~~~~~~~~~~+
		//
		// where
		// * XXXX is a 4-bit unsigned integer which represents N
		// * YYYYYYYY_YYYYYYYY is a 16-bit big-endian unsigned integer which represents N
		// * ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ_ZZZZZZZZ is a 32-bit big-endian unsigned integer which represents N
		// * N is the size of a map
		// * odd elements in objects are keys of a map
		// * the next element of a key is its associated value

		return head(size, true, size * 2);
	}
}
