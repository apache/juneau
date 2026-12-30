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
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.marshall.annotated.*;

/**
 * Low-level Ion 1.0 binary writer.
 *
 * <p>
 * Values are buffered so container lengths and the local symbol table can be emitted in front of the data
 * they describe.
 * Nothing reaches the underlying stream until {@link #finish()} is called.
 *
 * <h2 class='section'>Tracing:</h2>
 * <p>
 * When a {@link BinaryTracer} is supplied, each buffer also records the tokens written into it (bytes, kind, detail,
 * label), in the order they will appear on the wire.  A container header is recorded in front of its body once the
 * body length is known.  {@link #finish()} then replays the version marker, the symbol-table prelude and the recorded
 * tokens through the tracer, so the listener sees them in offset order.  Without a tracer none of this runs and the
 * bytes are written exactly as before.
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

	/** A token recorded for tracing, in wire order. */
	@SuppressWarnings({
		"java:S6218" // Never compared or printed; the array is carried by reference on purpose
	})
	private record Tok(byte[] bytes, BinaryKind kind, String detail, String value, int children, BinaryRole role, String label) {}

	/** A growable byte buffer. */
	private static final class Buf {
		byte[] a = new byte[64];
		int n;
		final List<Tok> toks;   // null when tracing is off
		int children;           // Number of tokens (names and values) completed directly in this buffer.
		BinaryRole role;        // Role of the container whose body this buffer holds.
		String label;           // Label of the container whose body this buffer holds.

		Buf() {
			this(false);
		}

		Buf(boolean tracing) {
			toks = tracing ? new ArrayList<>() : null;
		}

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
	private final BinaryTracer tracer;
	private Buf cur;
	private boolean armed;
	private BinaryRole pendingRole;
	private String pendingLabel;

	/**
	 * Constructor.
	 *
	 * @param os The output stream.
	 */
	IonBinaryWriter(OutputStream os) {
		this(os, null);
	}

	/**
	 * Constructor.
	 *
	 * @param os The output stream.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 */
	IonBinaryWriter(OutputStream os, BinaryTracer tracer) {
		this.os = tracer == null ? os : tracer.wrap(os);
		this.tracer = tracer;
		this.cur = new Buf(tracer != null);
	}

	/**
	 * Sets the role and label of the next token.  Does nothing when tracing is off.
	 *
	 * @param role The role of the next token.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void label(BinaryRole role, String label) {
		if (tracer != null) {
			pendingRole = role;
			pendingLabel = label;
			armed = true;
		}
	}

	/** Records a leaf token whose bytes were written to the current buffer starting at the specified position. */
	private void leaf(int start, BinaryKind kind, String detail, String value) {
		cur.toks.add(new Tok(Arrays.copyOfRange(cur.a, start, cur.n), kind, detail, value, -1, armed ? pendingRole : null, armed ? pendingLabel : null));
		armed = false;
		cur.children++;
	}

	/** Writes a null. */
	void writeNull() {
		var s = cur.n;
		cur.put(0x0F);
		if (tracer != null)
			leaf(s, BinaryKind.NULL, "null", null);
	}

	/**
	 * Writes a boolean.
	 *
	 * @param v The value.
	 */
	void writeBoolean(boolean v) {
		var s = cur.n;
		cur.put(v ? 0x11 : 0x10);
		if (tracer != null)
			leaf(s, BinaryKind.BOOLEAN, "bool " + v, String.valueOf(v));
	}

	/**
	 * Writes an integer.
	 *
	 * @param v The value.
	 */
	void writeLong(long v) {
		var s = cur.n;
		if (v == 0) {
			cur.put(0x20);
			if (tracer != null)
				leaf(s, BinaryKind.INTEGER, "posint(0)", "0");
			return;
		}
		var mag = v < 0 ? -v : v;
		var len = 8;
		while (len > 1 && ((mag >>> ((len - 1) * 8)) & 0xFF) == 0)
			len--;
		header(v < 0 ? 0x30 : 0x20, len);
		for (var i = len - 1; i >= 0; i--)
			cur.put((int)(mag >>> (i * 8)));
		if (tracer != null)
			leaf(s, BinaryKind.INTEGER, (v < 0 ? "negint(" : "posint(") + len + ")", String.valueOf(v));
	}

	/**
	 * Writes an arbitrary-size integer.
	 *
	 * @param v The value.
	 */
	void writeBigInteger(BigInteger v) {
		var s = cur.n;
		if (v.signum() == 0) {
			cur.put(0x20);
			if (tracer != null)
				leaf(s, BinaryKind.INTEGER, "posint(0)", "0");
			return;
		}
		var b = v.abs().toByteArray();
		var off = b[0] == 0 ? 1 : 0;
		header(v.signum() < 0 ? 0x30 : 0x20, b.length - off);
		cur.put(Arrays.copyOfRange(b, off, b.length), b.length - off);
		if (tracer != null)
			leaf(s, BinaryKind.INTEGER, (v.signum() < 0 ? "negint(" : "posint(") + (b.length - off) + ")", BinaryTracer.cap(v.toString()));
	}

	/**
	 * Writes a float (a 32-bit float is widened exactly).
	 *
	 * @param v The value.
	 */
	void writeDouble(double v) {
		var s = cur.n;
		var bits = Double.doubleToRawLongBits(v);
		if (bits == 0) {
			cur.put(0x40);
			if (tracer != null)
				leaf(s, BinaryKind.FLOAT, "float(0)", "0.0");
			return;
		}
		cur.put(0x48);
		for (var i = 7; i >= 0; i--)
			cur.put((int)(bits >>> (i * 8)));
		if (tracer != null)
			leaf(s, BinaryKind.FLOAT, "float(8)", String.valueOf(v));
	}

	/**
	 * Writes a decimal.
	 *
	 * @param v The value.
	 */
	void writeBigDecimal(BigDecimal v) {
		var s = cur.n;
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
		if (tracer != null)
			leaf(s, BinaryKind.FLOAT, "decimal(" + body.n + ")", BinaryTracer.cap(v.toString()));
	}

	/**
	 * Writes a string.
	 *
	 * @param v The value.
	 */
	void writeString(String v) {
		var s = cur.n;
		var b = v.getBytes(StandardCharsets.UTF_8);
		header(0x80, b.length);
		cur.put(b, b.length);
		if (tracer != null)
			leaf(s, BinaryKind.STRING, "string(" + b.length + ")", BinaryTracer.text(v));
	}

	/**
	 * Writes a blob.
	 *
	 * @param v The value.
	 */
	void writeBlob(byte[] v) {
		var s = cur.n;
		header(0xA0, v.length);
		cur.put(v, v.length);
		if (tracer != null)
			leaf(s, BinaryKind.BINARY, "blob(" + v.length + ")", BinaryTracer.bytes(v));
	}

	/** Starts a list. */
	void startList() {
		startContainer(0xB0);
	}

	/** Ends a list. */
	void endList() {
		endContainer();
	}

	/** Starts a struct. */
	void startStruct() {
		startContainer(0xD0);
	}

	private void startContainer(int type) {
		stack.push(cur);
		cur = new Buf(tracer != null);
		kinds.push(type);
		if (tracer != null) {
			cur.role = armed ? pendingRole : null;
			cur.label = armed ? pendingLabel : null;
			armed = false;
		}
	}

	/** Ends a struct. */
	void endStruct() {
		endContainer();
	}

	private void endContainer() {
		var body = cur;
		cur = stack.pop();
		var type = kinds.pop();
		if (tracer != null) {
			var h = new Buf();
			lenHeader(h, type, body.n);
			var list = type == 0xB0;
			cur.toks.add(new Tok(Arrays.copyOf(h.a, h.n), list ? BinaryKind.ARRAY : BinaryKind.MAP, (list ? "list(" : "struct(") + body.n + ")", null, body.children, body.role, body.label));
			cur.toks.addAll(body.toks);
			cur.children++;
		}
		header(type, body.n);
		cur.put(body);
	}

	/**
	 * Writes a struct field name.
	 *
	 * @param name The name.
	 */
	void writeName(String name) {
		var sid = symbols.computeIfAbsent(name, k -> FIRST_LOCAL_SID + symbols.size());
		var s = cur.n;
		varUInt(cur, sid);
		if (tracer != null)
			leaf(s, BinaryKind.REFERENCE, "field name sid " + sid, BinaryTracer.text(name));
	}

	/**
	 * Writes the version marker, the local symbol table (if any symbols were used) and the buffered value.
	 *
	 * @throws IOException Thrown by the underlying stream.
	 */
	void finish() throws IOException {
		if (tracer != null) {
			finishTraced();
			return;
		}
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

	private void finishTraced() throws IOException {
		replay(List.of(new Tok(IVM, BinaryKind.HEADER, "ion 1.0 version marker", null, -1, null, null)));
		if (! symbols.isEmpty())
			replay(symbolTable());
		replay(cur.toks);
	}

	private void replay(List<Tok> toks) throws IOException {
		for (var t : toks) {
			if (nn(t.role()))
				tracer.label(t.role(), t.label());
			var start = tracer.begin();
			os.write(t.bytes());
			if (t.children() < 0)
				tracer.end(start, t.kind(), t.detail(), t.value());
			else
				tracer.open(start, t.kind(), t.detail(), t.children());
		}
	}

	/** Builds the tokens of the local symbol table: the annotation wrapper, the struct, the <c>symbols</c> field and the list of symbol strings. */
	private List<Tok> symbolTable() {
		var strings = new ArrayList<Tok>();
		var list = new Buf();
		var i = 0;
		for (var name : symbols.keySet()) {
			var b = name.getBytes(StandardCharsets.UTF_8);
			var t = new Buf();
			lenHeader(t, 0x80, b.length);
			t.put(b, b.length);
			strings.add(new Tok(Arrays.copyOf(t.a, t.n), BinaryKind.STRING, "symbol sid " + (FIRST_LOCAL_SID + i) + " string(" + b.length + ")", BinaryTracer.text(name), -1, BinaryRole.ELEMENT, "[" + i + "]"));
			list.put(t);
			i++;
		}
		var listHead = new Buf();
		lenHeader(listHead, 0xB0, list.n);
		var field = new Buf();
		varUInt(field, SID_SYMBOLS);
		var structHead = new Buf();
		lenHeader(structHead, 0xD0, field.n + listHead.n + list.n);
		var annot = new Buf();
		varUInt(annot, 1);
		varUInt(annot, SID_ION_SYMBOL_TABLE);
		var wrapperHead = new Buf();
		lenHeader(wrapperHead, 0xE0, annot.n + structHead.n + field.n + listHead.n + list.n);
		var out = new ArrayList<Tok>();
		out.add(new Tok(Arrays.copyOf(wrapperHead.a, wrapperHead.n), BinaryKind.HEADER, "annotation wrapper(" + (annot.n + structHead.n + field.n + listHead.n + list.n) + ")", null, -1, null, null));
		out.add(new Tok(Arrays.copyOf(annot.a, annot.n), BinaryKind.REFERENCE, "annotation sid " + SID_ION_SYMBOL_TABLE + " ($ion_symbol_table)", null, -1, null, null));
		out.add(new Tok(Arrays.copyOf(structHead.a, structHead.n), BinaryKind.MAP, "struct(" + (field.n + listHead.n + list.n) + ")", null, 2, null, null));
		out.add(new Tok(Arrays.copyOf(field.a, field.n), BinaryKind.REFERENCE, "field name sid " + SID_SYMBOLS, BinaryTracer.text("symbols"), -1, BinaryRole.FIELD_NAME, "symbols"));
		out.add(new Tok(Arrays.copyOf(listHead.a, listHead.n), BinaryKind.ARRAY, "list(" + list.n + ")", null, strings.size(), BinaryRole.VALUE, "symbols"));
		out.addAll(strings);
		return out;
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
