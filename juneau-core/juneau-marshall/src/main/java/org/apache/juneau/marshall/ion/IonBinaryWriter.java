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

import java.io.*;
import java.math.*;
import java.nio.charset.*;
import java.util.*;

/**
 * Low-level Ion 1.0 binary writer.
 *
 * <p>
 * Values are buffered so container lengths and the local symbol table can be emitted in front of the data
 * they describe.
 * Nothing reaches the underlying stream until {@link #finish()} is called.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Ion">Ion</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline
	"java:S3776" // Cognitive complexity is inherent to wire-format encoding
})
final class IonBinaryWriter {

	/** First symbol id available to a local symbol table (system symbols occupy 1 through 9). */
	static final int FIRST_LOCAL_SID = 10;

	/** System symbol id of <c>$ion_symbol_table</c>. */
	static final int SID_ION_SYMBOL_TABLE = 3;

	/** System symbol id of <c>symbols</c>. */
	static final int SID_SYMBOLS = 7;

	/** The Ion 1.0 binary version marker. */
	static final byte[] IVM = { (byte)0xE0, 0x01, 0x00, (byte)0xEA };

	/** A growable byte buffer. */
	private static final class Buf {
		byte[] a = new byte[64];
		int n;

		void put(int b) {
			if (n == a.length)
				a = Arrays.copyOf(a, n * 2);
			a[n++] = (byte)b;
		}

		void put(byte[] b, int len) {
			if (n + len > a.length)
				a = Arrays.copyOf(a, Math.max(a.length * 2, n + len));
			System.arraycopy(b, 0, a, n, len);
			n += len;
		}

		void put(Buf b) {
			put(b.a, b.n);
		}
	}

	@SuppressWarnings({
		"resource" // The stream is owned by the caller; this writer only writes to it.
	})
	private final OutputStream os;
	private final Deque<Buf> stack = new ArrayDeque<>();
	private final Deque<Integer> kinds = new ArrayDeque<>();
	private final Map<String,Integer> symbols = new LinkedHashMap<>();
	private Buf cur = new Buf();

	/**
	 * Constructor.
	 *
	 * @param os The output stream.
	 */
	IonBinaryWriter(OutputStream os) {
		this.os = os;
	}

	/** Writes a null. */
	void writeNull() {
		cur.put(0x0F);
	}

	/**
	 * Writes a boolean.
	 *
	 * @param v The value.
	 */
	void writeBoolean(boolean v) {
		cur.put(v ? 0x11 : 0x10);
	}

	/**
	 * Writes an integer.
	 *
	 * @param v The value.
	 */
	void writeLong(long v) {
		if (v == 0) {
			cur.put(0x20);
			return;
		}
		var mag = v < 0 ? -v : v;
		var len = 8;
		while (len > 1 && ((mag >>> ((len - 1) * 8)) & 0xFF) == 0)
			len--;
		header(v < 0 ? 0x30 : 0x20, len);
		for (var i = len - 1; i >= 0; i--)
			cur.put((int)(mag >>> (i * 8)));
	}

	/**
	 * Writes an arbitrary-size integer.
	 *
	 * @param v The value.
	 */
	void writeBigInteger(BigInteger v) {
		if (v.signum() == 0) {
			cur.put(0x20);
			return;
		}
		var b = v.abs().toByteArray();
		var off = b[0] == 0 ? 1 : 0;
		header(v.signum() < 0 ? 0x30 : 0x20, b.length - off);
		cur.put(Arrays.copyOfRange(b, off, b.length), b.length - off);
	}

	/**
	 * Writes a float (a 32-bit float is widened exactly).
	 *
	 * @param v The value.
	 */
	void writeDouble(double v) {
		var bits = Double.doubleToRawLongBits(v);
		if (bits == 0) {
			cur.put(0x40);
			return;
		}
		cur.put(0x48);
		for (var i = 7; i >= 0; i--)
			cur.put((int)(bits >>> (i * 8)));
	}

	/**
	 * Writes a decimal.
	 *
	 * @param v The value.
	 */
	void writeBigDecimal(BigDecimal v) {
		var body = new Buf();
		var exp = -(long)v.scale();
		var coef = v.unscaledValue();
		if (exp != 0 || coef.signum() != 0) {
			varInt(body, exp);
			if (coef.signum() != 0) {
				var b = coef.abs().toByteArray();
				var off = b[0] == 0 ? 1 : 0;
				var bytes = Arrays.copyOfRange(b, off, b.length);
				if ((bytes[0] & 0x80) != 0) {
					body.put(coef.signum() < 0 ? 0x80 : 0x00);
					body.put(bytes, bytes.length);
				} else {
					if (coef.signum() < 0)
						bytes[0] |= (byte)0x80;
					body.put(bytes, bytes.length);
				}
			}
		}
		header(0x50, body.n);
		cur.put(body);
	}

	/**
	 * Writes a string.
	 *
	 * @param v The value.
	 */
	void writeString(String v) {
		var b = v.getBytes(StandardCharsets.UTF_8);
		header(0x80, b.length);
		cur.put(b, b.length);
	}

	/**
	 * Writes a blob.
	 *
	 * @param v The value.
	 */
	void writeBlob(byte[] v) {
		header(0xA0, v.length);
		cur.put(v, v.length);
	}

	/** Starts a list. */
	void startList() {
		stack.push(cur);
		cur = new Buf();
		kinds.push(0xB0);
	}

	/** Ends a list. */
	void endList() {
		endContainer();
	}

	/** Starts a struct. */
	void startStruct() {
		stack.push(cur);
		cur = new Buf();
		kinds.push(0xD0);
	}

	/** Ends a struct. */
	void endStruct() {
		endContainer();
	}

	private void endContainer() {
		var body = cur;
		cur = stack.pop();
		header(kinds.pop(), body.n);
		cur.put(body);
	}

	/**
	 * Writes a struct field name.
	 *
	 * @param name The name.
	 */
	void writeName(String name) {
		var sid = symbols.computeIfAbsent(name, k -> FIRST_LOCAL_SID + symbols.size());
		varUInt(cur, sid);
	}

	/**
	 * Writes the version marker, the local symbol table (if any symbols were used) and the buffered value.
	 *
	 * @throws IOException Thrown by the underlying stream.
	 */
	void finish() throws IOException {
		os.write(IVM);
		if (! symbols.isEmpty()) {
			var list = new Buf();
			for (var s : symbols.keySet()) {
				var b = s.getBytes(StandardCharsets.UTF_8);
				var h = new Buf();
				lenHeader(h, 0x80, b.length);
				list.put(h);
				list.put(b, b.length);
			}
			var struct = new Buf();
			varUInt(struct, SID_SYMBOLS);
			lenHeader(struct, 0xB0, list.n);
			struct.put(list);
			var value = new Buf();
			lenHeader(value, 0xD0, struct.n);
			value.put(struct);
			var wrapped = new Buf();
			varUInt(wrapped, 1);
			varUInt(wrapped, SID_ION_SYMBOL_TABLE);
			wrapped.put(value);
			var out = new Buf();
			lenHeader(out, 0xE0, wrapped.n);
			out.put(wrapped);
			os.write(out.a, 0, out.n);
		}
		os.write(cur.a, 0, cur.n);
	}

	private void header(int type, int len) {
		lenHeader(cur, type, len);
	}

	private static void lenHeader(Buf b, int type, int len) {
		if (len < 14) {
			b.put(type | len);
		} else {
			b.put(type | 14);
			varUInt(b, len);
		}
	}

	private static void varUInt(Buf b, long v) {
		var n = 1;
		while ((v >>> (7 * n)) != 0)
			n++;
		for (var i = n - 1; i > 0; i--)
			b.put((int)((v >>> (7 * i)) & 0x7F));
		b.put((int)(v & 0x7F) | 0x80);
	}

	private static void varInt(Buf b, long v) {
		var mag = v < 0 ? -v : v;
		var n = 1;
		while ((mag >>> (6 + 7 * (n - 1))) != 0)
			n++;
		for (var i = 0; i < n; i++) {
			var bits = (int)((mag >>> (7 * (n - 1 - i))) & (i == 0 ? 0x3F : 0x7F));
			if (i == 0 && v < 0)
				bits |= 0x40;
			if (i == n - 1)
				bits |= 0x80;
			b.put(bits);
		}
	}
}
