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
package org.apache.juneau.marshall.ion;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.nio.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Low-level Ion 1.0 binary reader: version marker validation, local symbol tables and value decoding.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * 	<li class='note'>Wire-declared lengths are bounded by {@link #setMaxLength(int)}, every read is bounded by the
 * 		enclosing container, and payloads are read incrementally so memory use tracks the bytes actually received.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline
	"java:S3776" // Cognitive complexity acceptable for wire-format decoding
})
final class IonBinaryReader extends ParserInputStream {

	private static final String[] SYSTEM_SYMBOLS = {
		null, "$ion", "$ion_1_0", "$ion_symbol_table", "name", "version", "imports", "symbols", "max_id", "$ion_shared_symbol_table"
	};

	private static final int MAX_ANNOTATIONS = 256;
	private static final int MAX_FRACTION_DIGITS = 100;
	private static final String EOF_MESSAGE = "Unexpected end of Ion input";
	private static final String WHAT_STRING = "string";

	/** An open container. */
	private static final class Frame {
		final long end;
		int count;

		Frame(long end) {
			this.end = end;
		}
	}

	private final Deque<Frame> frames = new ArrayDeque<>();
	private final List<String> symbols = new ArrayList<>();

	private long off;
	private long limit = Long.MAX_VALUE;
	private int pending = -1;
	private int maxSymbols = 1_000_000;
	private boolean negZero;
	private Object value;

	/**
	 * Constructor.
	 *
	 * @param pipe The parser input.
	 * @throws IOException Thrown by underlying stream.
	 */
	IonBinaryReader(ParserPipe pipe) throws IOException {
		super(pipe);
	}

	/**
	 * Sets the maximum number of symbols a local symbol table may declare.
	 *
	 * @param value The maximum; zero or less disables the cap.
	 */
	void setMaxSymbols(int value) {
		maxSymbols = value <= 0 ? Integer.MAX_VALUE : value;
	}

	private int rawRead() throws IOException {
		var b = super.read();
		if (b >= 0)
			off++;
		return b;
	}

	private int readByte() throws IOException {
		if (off >= limit)
			throw ioex("Container length mismatch");
		var b = rawRead();
		if (b == -1)
			throw ioex(EOF_MESSAGE);
		return b;
	}

	/**
	 * Reads and validates the leading version marker.
	 *
	 * @throws IOException On a malformed marker or truncated input.
	 */
	void readHeader() throws IOException {
		if (readByte() != 0xE0)
			throw ioex("Invalid Ion binary version marker");
		readIvm();
	}

	private void readIvm() throws IOException {
		var major = readByte();
		var minor = readByte();
		if (readByte() != 0xEA || major != 1)
			throw ioex("Invalid Ion binary version marker");
		if (minor != 0)
			throw ioex("Unsupported Ion version %s.%s", major, minor);
		symbols.clear();
	}

	/**
	 * Verifies that nothing but padding follows the root value.
	 *
	 * @throws IOException If other bytes follow.
	 */
	void readEnd() throws IOException {
		while (true) {
			var b = rawRead();
			if (b == -1)
				return;
			if ((b >> 4) != 0 || (b & 15) == 15)
				throw ioex("Unexpected data after Ion root value");
			skipPad(b);
		}
	}

	/**
	 * Returns the value read by the last call to {@link #next()}.
	 *
	 * @return The value; <jk>null</jk> for null and container starts.
	 */
	Object value() {
		return value;
	}

	private static boolean isPad(int b) {
		return (b >> 4) == 0 && (b & 15) != 15;
	}

	private void skipPad(int head) throws IOException {
		var len = readLength(head & 15);
		checkChild(len);
		for (long i = 0; i < len; i++)
			readByte();
	}

	private boolean peekHead() throws IOException {
		while (off < limit) {
			var b = readByte();
			if (isPad(b)) {
				skipPad(b);
				continue;
			}
			pending = b;
			return true;
		}
		return false;
	}

	private void checkChild(long len) throws IOException {
		if (len > limit - off)
			throw ioex("Value length %s exceeds enclosing container", len);
	}

	private long readVarUInt() throws IOException {
		long v = 0;
		while (true) {
			var b = readByte();
			if ((v >>> 56) != 0)
				throw ioex("Ion VarUInt too large");
			v = (v << 7) | (b & 0x7F);
			if ((b & 0x80) != 0)
				return v;
		}
	}

	private long readVarInt() throws IOException {
		var b = readByte();
		var neg = (b & 0x40) != 0;
		long v = b & 0x3F;
		var last = (b & 0x80) != 0;
		while (! last) {
			b = readByte();
			if ((v >>> 56) != 0)
				throw ioex("Ion VarInt too large");
			v = (v << 7) | (b & 0x7F);
			last = (b & 0x80) != 0;
		}
		negZero = neg && v == 0;
		return neg ? -v : v;
	}

	private long readLength(int l) throws IOException {
		return l == 14 ? readVarUInt() : l;
	}

	private byte[] readBytes(long len) throws IOException {
		var bos = new ByteArrayOutputStream((int)Math.min(len, 64L * 1024));
		for (long i = 0; i < len; i++)
			bos.write(readByte());
		return bos.toByteArray();
	}

	private String symbolText(long sid) throws IOException {
		if (sid == 0)
			throw ioex("Symbol id 0 has unknown text");
		if (sid < FIRST_LOCAL)
			return SYSTEM_SYMBOLS[(int)sid];
		if (sid - FIRST_LOCAL >= symbols.size())
			throw ioex("Unknown symbol id %s", sid);
		return symbols.get((int)(sid - FIRST_LOCAL));
	}

	private long readSid(long len) throws IOException {
		if (len > 4)
			throw ioex("Invalid symbol id length %s", len);
		var v = 0L;
		for (long i = 0; i < len; i++)
			v = (v << 8) | readByte();
		return v;
	}

	private static final int FIRST_LOCAL = IonBinaryWriter.FIRST_LOCAL_SID;

	private static String decode(byte[] b) throws IOException {
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(b)).toString();
		} catch (CharacterCodingException e) {
			throw ioex("Invalid UTF-8 in Ion string");
		}
	}

	/**
	 * Reads the next value in the current context.
	 *
	 * <p>
	 * Inside a list call {@link #hasNextElement()} first; inside a struct call {@link #nextName()} first.
	 *
	 * @return The kind of value read.
	 * @throws IOException On malformed or truncated input.
	 */
	IonKind next() throws IOException {
		if (frames.isEmpty()) {
			while (true) {
				peekHead();
				var h = pending;
				pending = -1;
				if (h == 0xE0) {
					readIvm();
					continue;
				}
				var k = readValue(h, true);
				if (k != null)
					return k;
			}
		}
		var h = pending;
		pending = -1;
		return readValue(h, false);
	}

	/**
	 * Advances to the next list element.
	 *
	 * @return <jk>true</jk> if an element follows; <jk>false</jk> (after closing the list) at its end.
	 * @throws IOException On malformed or truncated input.
	 */
	boolean hasNextElement() throws IOException {
		if (peekHead()) {
			var f = frames.peek();
			f.count++;
			checkLength(f.count, "element count");
			return true;
		}
		closeFrame();
		return false;
	}

	/**
	 * Advances to the next struct field.
	 *
	 * @return The field name, or <jk>null</jk> (after closing the struct) at its end.
	 * @throws IOException On malformed or truncated input.
	 */
	String nextName() throws IOException {
		while (off < limit) {
			var sid = readVarUInt();
			var h = readByte();
			if (isPad(h)) {
				skipPad(h);
				continue;
			}
			var name = symbolText(sid);
			pending = h;
			var f = frames.peek();
			f.count++;
			checkLength(f.count, "field count");
			return name;
		}
		closeFrame();
		return null;
	}

	private void closeFrame() {
		frames.pop();
		limit = frames.isEmpty() ? Long.MAX_VALUE : frames.peek().end;
	}

	private void openFrame(long len) {
		var f = new Frame(off + len);
		frames.push(f);
		limit = f.end;
	}

	// Returns null only for a top-level symbol table (which is consumed and not reported).
	private IonKind readValue(int head, boolean top) throws IOException {
		var type = head >> 4;
		var l = head & 15;
		if (type == 0xE) {
			if (l < 3 || l == 15)
				throw ioex("Invalid annotation wrapper");
			var wlen = readLength(l);
			checkChild(wlen);
			var wend = off + wlen;
			var saved = limit;
			limit = wend;
			var annotLen = readVarUInt();
			if (annotLen == 0 || annotLen > wend - off - 1)
				throw ioex("Invalid annotation length");
			var annotEnd = off + annotLen;
			var count = 0;
			long first = -1;
			while (off < annotEnd) {
				var sid = readVarUInt();
				if (off > annotEnd)
					throw ioex("Container length mismatch");
				symbolText(sid);
				if (first < 0)
					first = sid;
				if (++count > MAX_ANNOTATIONS)
					throw ioex("Too many annotations (maximum %s)", MAX_ANNOTATIONS);
			}
			var ih = readByte();
			var itype = ih >> 4;
			if (itype == 0xE)
				throw ioex("Nested annotation wrapper");
			if (isPad(ih))
				throw ioex("Padding inside annotation wrapper");
			var il = ih & 15;
			if (top && first == IonBinaryWriter.SID_ION_SYMBOL_TABLE && itype == 0xD && il != 15) {
				var slen = readLength(il);
				checkChild(slen);
				if (off + slen != wend)
					throw ioex("Container length mismatch");
				readSymbolTable(slen);
				limit = saved;
				return null;
			}
			var k = readScalarOrOpen(ih, wend);
			if (k != IonKind.START_LIST && k != IonKind.START_STRUCT)
				limit = saved;
			return k;
		}
		return readScalarOrOpen(head, -1);
	}

	// wrapperEnd >= 0 means the value must end exactly there.
	private IonKind readScalarOrOpen(int head, long wrapperEnd) throws IOException {
		var type = head >> 4;
		var l = head & 15;
		value = null;
		if (type == 0xF)
			throw ioex("Invalid Ion type code 0xF");
		if (l == 15) {
			expectEnd(wrapperEnd);
			return IonKind.NULL;
		}
		switch (type) {
			case 1:
				if (l > 1)
					throw ioex("Invalid bool length %s", l);
				value = l == 1;
				expectEnd(wrapperEnd);
				return IonKind.BOOL;
			case 2, 3: {
				var len = scalarLen(l, wrapperEnd, "integer");
				value = readInt(len, type == 3);
				return IonKind.INT;
			}
			case 4: {
				if (l != 0 && l != 4 && l != 8)
					throw ioex("Invalid float length %s", l);
				expectLen(l, wrapperEnd);
				if (l == 0) {
					value = 0.0d;
				} else if (l == 4) {
					var bits = 0;
					for (var i = 0; i < 4; i++)
						bits = (bits << 8) | readByte();
					value = (double)Float.intBitsToFloat(bits);
				} else {
					var bits = 0L;
					for (var i = 0; i < 8; i++)
						bits = (bits << 8) | readByte();
					value = Double.longBitsToDouble(bits);
				}
				return IonKind.FLOAT;
			}
			case 5: {
				var len = scalarLen(l, wrapperEnd, "decimal");
				value = readDecimal(len);
				return IonKind.DECIMAL;
			}
			case 6: {
				var len = scalarLen(l, wrapperEnd, "timestamp");
				value = readTimestamp(len);
				return IonKind.STRING;
			}
			case 7: {
				var len = scalarLen(l, wrapperEnd, "symbol");
				value = symbolText(readSid(len));
				return IonKind.STRING;
			}
			case 8: {
				var len = scalarLen(l, wrapperEnd, WHAT_STRING);
				value = decode(readBytes(len));
				return IonKind.STRING;
			}
			case 9, 0xA: {
				var len = scalarLen(l, wrapperEnd, "blob");
				value = readBytes(len);
				return IonKind.BLOB;
			}
			case 0xB, 0xC: {
				var len = readLength(l);
				checkChild(len);
				expectLen(len, wrapperEnd);
				openFrame(len);
				return IonKind.START_LIST;
			}
			default: {
				long len;
				if (l == 1) {
					len = readVarUInt();
					if (len == 0)
						throw ioex("Invalid sorted struct length");
				} else
					len = readLength(l);
				checkChild(len);
				expectLen(len, wrapperEnd);
				openFrame(len);
				return IonKind.START_STRUCT;
			}
		}
	}

	private long scalarLen(int l, long wrapperEnd, String what) throws IOException {
		var len = readLength(l);
		checkChild(len);
		checkLength(len, what);
		expectLen(len, wrapperEnd);
		return len;
	}

	// The value body (len bytes starting at the current offset) must end at the wrapper end.
	private void expectLen(long len, long wrapperEnd) throws IOException {
		if (wrapperEnd >= 0 && off + len != wrapperEnd)
			throw ioex("Container length mismatch");
	}

	private void expectEnd(long wrapperEnd) throws IOException {
		expectLen(0, wrapperEnd);
	}

	private Number readInt(long len, boolean neg) throws IOException {
		var b = readBytes(len);
		var big = new BigInteger(1, b);
		if (neg) {
			if (big.signum() == 0)
				throw ioex("Negative zero integer");
			big = big.negate();
		}
		if (big.bitLength() < 32)
			return big.intValue();
		if (big.bitLength() < 64)
			return big.longValue();
		return big;
	}

	private static BigInteger signMagnitude(byte[] b) {
		if (b.length == 0)
			return BigInteger.ZERO;
		var neg = (b[0] & 0x80) != 0;
		var m = b.clone();
		m[0] &= 0x7F;
		var v = new BigInteger(1, m);
		return neg ? v.negate() : v;
	}

	private BigDecimal readDecimal(long len) throws IOException {
		if (len == 0)
			return BigDecimal.ZERO;
		var end = off + len;
		var saved = limit;
		limit = end;
		var exp = readVarInt();
		if (exp > Integer.MAX_VALUE || exp < -Integer.MAX_VALUE)
			throw ioex("Decimal exponent out of range");
		var coef = signMagnitude(readBytes(end - off));
		limit = saved;
		return new BigDecimal(coef, (int)-exp);
	}

	private String readTimestamp(long len) throws IOException {
		var end = off + len;
		var saved = limit;
		limit = end;
		var offset = readVarInt();
		var unknownOffset = negZero;
		if (Math.abs(offset) > 1439)
			throw ioex("Invalid timestamp offset");
		var year = readVarUInt();
		if (year < 1 || year > 9999)
			throw ioex("Invalid timestamp year %s", year);
		long month = 0;
		long day = 0;
		long hour = 0;
		long minute = 0;
		long second = 0;
		var precision = 0;
		if (off < end) {
			month = readVarUInt();
			precision = 1;
			if (month < 1 || month > 12)
				throw ioex("Invalid timestamp month %s", month);
		}
		if (off < end) {
			day = readVarUInt();
			precision = 2;
		}
		if (off < end) {
			hour = readVarUInt();
			if (off >= end)
				throw ioex("Timestamp has an hour without a minute");
			minute = readVarUInt();
			precision = 3;
			if (hour > 23 || minute > 59)
				throw ioex("Invalid timestamp time");
		}
		if (off < end) {
			second = readVarUInt();
			precision = 4;
			if (second > 59)
				throw ioex("Invalid timestamp second %s", second);
		}
		var fraction = "";
		if (off < end) {
			var exp = readVarInt();
			var coef = signMagnitude(readBytes(end - off));
			if (exp > 0 || -exp > MAX_FRACTION_DIGITS || coef.signum() < 0 || coef.compareTo(BigInteger.TEN.pow((int)-exp)) >= 0)
				throw ioex("Invalid timestamp fraction");
			if (exp < 0) {
				var digits = coef.toString();
				fraction = "." + "0".repeat((int)(-exp) - digits.length()) + digits;
			}
		}
		limit = saved;
		if (precision == 0)
			return f("%04dT", year);
		if (precision == 1)
			return f("%04d-%02dT", year, month);
		LocalDateTime t;
		try {
			t = LocalDateTime.of((int)year, (int)month, (int)day, (int)hour, (int)minute, (int)second);
		} catch (DateTimeException e) {
			throw ioex("Invalid timestamp date: %s", e.getMessage());
		}
		if (precision == 2)
			return f("%04d-%02d-%02d", year, month, day);
		t = t.plusMinutes(offset);
		if (t.getYear() < 1 || t.getYear() > 9999)
			throw ioex("Invalid timestamp year %s", t.getYear());
		var sb = new StringBuilder(f("%04d-%02d-%02dT%02d:%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth(), t.getHour(), t.getMinute()));
		if (precision == 4)
			sb.append(f(":%02d", t.getSecond())).append(fraction);
		if (unknownOffset)
			sb.append("-00:00");
		else if (offset == 0)
			sb.append('Z');
		else
			sb.append(offset < 0 ? '-' : '+').append(f("%02d:%02d", Math.abs(offset) / 60, Math.abs(offset) % 60));
		return sb.toString();
	}

	// Consumes a local symbol table struct body of the given length.
	private void readSymbolTable(long len) throws IOException {
		var end = off + len;
		var saved = limit;
		limit = end;
		var append = false;
		var newSymbols = new ArrayList<String>();
		while (off < end) {
			var sid = readVarUInt();
			var h = readByte();
			if (isPad(h)) {
				skipPad(h);
				continue;
			}
			var type = h >> 4;
			var l = h & 15;
			if (sid == 7 && type == 0xB && l != 15) {
				var llen = readLength(l);
				checkChild(llen);
				var lend = off + llen;
				while (off < lend) {
					var eh = readByte();
					if ((eh >> 4) != 8 || (eh & 15) == 15)
						throw ioex("Invalid symbol table entry");
					var slen = readLength(eh & 15);
					checkChild(slen);
					checkLength(slen, WHAT_STRING);
					if (symbols.size() + newSymbols.size() >= maxSymbols)
						throw ioex("Symbol table size exceeds maximum allowed %s", maxSymbols);
					newSymbols.add(decode(readBytes(slen)));
				}
			} else if (sid == 6 && type == 7 && l != 15) {
				var slen = readLength(l);
				checkChild(slen);
				if (readSid(slen) == IonBinaryWriter.SID_ION_SYMBOL_TABLE)
					append = true;
			} else if (sid == 6 && type == 0xB && l != 15) {
				throw ioex("Shared symbol table imports are not supported");
			} else {
				long flen;
				if (l == 15 || type == 1)
					flen = 0;
				else if (type == 0xD && l == 1)
					flen = readVarUInt();
				else
					flen = readLength(l);
				checkChild(flen);
				for (long i = 0; i < flen; i++)
					readByte();
			}
		}
		limit = saved;
		if (! append)
			symbols.clear();
		symbols.addAll(newSymbols);
	}
}
