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
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.marshall.annotated.*;

/**
 * Avro binary datum writer.
 *
 * <p>
 * Implements the primitive encodings of the Avro binary encoding: zig-zag variable-length integers, little-endian
 * floating point, length-prefixed bytes and strings, and the block framing used for arrays and maps.
 *
 * <h2 class='section'>Tracing:</h2>
 * <p>
 * When a {@link BinaryTracer} is supplied, each token is reported as a segment.  The stream passed to the
 * constructor must then be the one returned by {@link BinaryTracer#wrap(OutputStream)}.  The session names the slot
 * of the next value with {@link #at(BinaryRole, String)}; the encoder arms that name just before the value's first
 * byte and clears it once the value has been reported.  Without a tracer none of this runs and the bytes are
 * written exactly as before.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"resource" // The stream is owned by the caller; this writer only writes to it.
})
final class AvroBinaryEncoder {

	private final OutputStream out;
	private final BinaryTracer tracer;  // null when tracing is off.
	private BinaryRole role = BinaryRole.STRUCTURE;
	private String label;

	/**
	 * Constructor.
	 *
	 * @param out The stream to write to.
	 */
	AvroBinaryEncoder(OutputStream out) {
		this(out, null);
	}

	/**
	 * Constructor.
	 *
	 * @param out The stream to write to.  Must be the stream returned by {@link BinaryTracer#wrap(OutputStream)} when a tracer is supplied.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 */
	AvroBinaryEncoder(OutputStream out, BinaryTracer tracer) {
		this.out = out;
		this.tracer = tracer;
	}

	/**
	 * Returns <jk>true</jk> if this encoder reports a trace.
	 *
	 * @return <jk>true</jk> if this encoder reports a trace.
	 */
	boolean isTracing() {
		return nn(tracer);
	}

	/**
	 * Names the slot of the next value.  Does nothing when tracing is off.
	 *
	 * @param role The role of the next value.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void at(BinaryRole role, String label) {
		if (nn(tracer)) {
			this.role = role;
			this.label = label;
		}
	}

	/**
	 * Names the slot of the next value as an array element.  Does nothing when tracing is off.
	 *
	 * @param index The index of the element.
	 */
	void element(int index) {
		if (nn(tracer))
			at(BinaryRole.ELEMENT, "[" + index + "]");
	}

	private void put(int b) {
		try {
			out.write(b);
		} catch (IOException e) {
			throw new UncheckedIOException(e);  // HTT: the underlying streams are in-memory buffers or the counting wrapper over one.
		}
	}

	private void put(byte[] b) {
		try {
			out.write(b, 0, b.length);
		} catch (IOException e) {
			throw new UncheckedIOException(e);  // HTT: the underlying streams are in-memory buffers or the counting wrapper over one.
		}
	}

	/** Arms the current slot and returns the offset of the token about to be written; <c>0</c> when tracing is off. */
	private long begin() {
		if (tracer == null)
			return 0;
		tracer.label(role, label);
		return tracer.begin();
	}

	/** Reports a leaf token and clears the slot. */
	private void end(long start, BinaryKind kind, String detail, String value) {
		tracer.end(start, kind, detail, value);
		if (kind != BinaryKind.TAG) {
			role = BinaryRole.STRUCTURE;
			label = null;
		}
	}

	private void varint(long v) {
		var z = (v << 1) ^ (v >> 63);
		while ((z & ~0x7FL) != 0) {
			put((int)((z & 0x7F) | 0x80));
			z >>>= 7;
		}
		put((int)z);
	}

	/**
	 * Writes an Avro long (zig-zag, variable length).
	 *
	 * @param v The value.
	 */
	void writeLong(long v) {
		var t = begin();
		varint(v);
		if (nn(tracer))
			end(t, BinaryKind.INTEGER, "long", String.valueOf(v));
	}

	/**
	 * Writes an Avro int.
	 *
	 * @param v The value.
	 */
	void writeInt(int v) {
		var t = begin();
		varint(v);
		if (nn(tracer))
			end(t, BinaryKind.INTEGER, "int", String.valueOf(v));
	}

	/**
	 * Writes an Avro boolean.
	 *
	 * @param b The value.
	 */
	void writeBoolean(boolean b) {
		var t = begin();
		put(b ? 1 : 0);
		if (nn(tracer))
			end(t, BinaryKind.BOOLEAN, "boolean", String.valueOf(b));
	}

	/**
	 * Writes an Avro float (4 bytes, little-endian).
	 *
	 * @param f The value.
	 */
	void writeFloat(float f) {
		var t = begin();
		var bits = Float.floatToRawIntBits(f);
		for (var i = 0; i < 4; i++)
			put((bits >>> (8 * i)) & 0xFF);
		if (nn(tracer))
			end(t, BinaryKind.FLOAT, "float", String.valueOf(f));
	}

	/**
	 * Writes an Avro double (8 bytes, little-endian).
	 *
	 * @param d The value.
	 */
	void writeDouble(double d) {
		var t = begin();
		var bits = Double.doubleToRawLongBits(d);
		for (var i = 0; i < 8; i++)
			put((int)((bits >>> (8 * i)) & 0xFF));
		if (nn(tracer))
			end(t, BinaryKind.FLOAT, "double", String.valueOf(d));
	}

	/**
	 * Writes Avro bytes (length followed by the data).
	 *
	 * @param b The value.
	 */
	void writeBytes(byte[] b) {
		writeBytes(b, nn(tracer) ? BinaryTracer.bytes(b) : null);
	}

	/**
	 * Writes Avro bytes (length followed by the data), reporting the specified display form of the content.
	 *
	 * @param b The value.
	 * @param display The display form of the content.  Only used when tracing; may be <jk>null</jk> otherwise.
	 */
	void writeBytes(byte[] b, String display) {
		writeLengthed(b, BinaryKind.BINARY, "bytes", display);
	}

	/**
	 * Writes raw bytes with no length prefix (Avro fixed).
	 *
	 * @param b The value.
	 */
	void writeFixed(byte[] b) {
		put(b);
	}

	/**
	 * Writes raw bytes with no length prefix and reports them as one token.
	 *
	 * @param b The value.
	 * @param kind The kind of token.
	 * @param detail The format-specific description.
	 */
	void writeRaw(byte[] b, BinaryKind kind, String detail) {
		var t = begin();
		put(b);
		if (nn(tracer))
			end(t, kind, detail, BinaryTracer.bytes(b));
	}

	/**
	 * Writes an Avro string (UTF-8 length followed by the data).
	 *
	 * @param s The value.
	 */
	void writeString(String s) {
		writeLengthed(s.getBytes(StandardCharsets.UTF_8), BinaryKind.STRING, "string", nn(tracer) ? BinaryTracer.text(s) : null);
	}

	/** Writes a length and its content as two tokens that share the slot.  An empty value has no content token. */
	private void writeLengthed(byte[] b, BinaryKind kind, String what, String display) {
		var t = begin();
		var r = role;
		var l = label;
		varint(b.length);
		if (nn(tracer)) {
			end(t, BinaryKind.LENGTH, what + " length", String.valueOf(b.length));
			if (b.length == 0)
				return;
			role = r;
			label = l;
		}
		var t2 = begin();
		put(b);
		if (nn(tracer))
			end(t2, kind, what + "(" + b.length + ")", display);
	}

	/**
	 * Writes a number as one token of the specified kind.  Used for the object count and the byte size of a container block.
	 *
	 * @param v The value.
	 * @param kind The kind of token.
	 * @param detail The format-specific description.
	 */
	void writeCount(long v, BinaryKind kind, String detail) {
		var t = begin();
		varint(v);
		if (nn(tracer))
			end(t, kind, detail, String.valueOf(v));
	}

	/**
	 * Writes the branch index of a union.
	 *
	 * <p>
	 * A branch that holds a value is reported as a tag so that the value that follows keeps the slot.  The <c>null</c>
	 * branch holds no further bytes, so the index is the whole value.
	 *
	 * @param index The index of the branch.
	 * @param branch The name of the branch.  Only used when tracing; may be <jk>null</jk> otherwise.
	 * @param isNull <jk>true</jk> if the branch is <c>null</c>.
	 */
	void writeBranch(int index, String branch, boolean isNull) {
		var t = begin();
		varint(index);
		if (nn(tracer))
			end(t, isNull ? BinaryKind.NULL : BinaryKind.TAG, "union branch " + index + ": " + branch, isNull ? null : String.valueOf(index));
	}

	/**
	 * Writes the index of an enum symbol.
	 *
	 * @param index The index of the symbol.
	 * @param symbol The symbol.  Only used when tracing; may be <jk>null</jk> otherwise.
	 */
	void writeEnum(int index, String symbol) {
		var t = begin();
		varint(index);
		if (nn(tracer))
			end(t, BinaryKind.INTEGER, "enum", symbol + " = " + index);
	}

	/**
	 * Writes the header of a single-block array or map.
	 *
	 * <p>
	 * Callers write the items next, then call {@link #endBlocks()}.
	 * A zero count writes nothing, so that the terminator written by {@link #endBlocks()} ends the empty collection.
	 *
	 * @param count The number of items in the block.
	 */
	void startBlock(long count) {
		if (count > 0)
			varint(count);
	}

	/**
	 * Writes the header of a single-block array or map and reports it as the head of a container.
	 *
	 * <p>
	 * The count must be greater than zero; use {@link #writeEmptyBlock(BinaryKind)} for an empty collection.
	 *
	 * @param count The number of items in the block.
	 * @param kind The kind of container, {@link BinaryKind#ARRAY} or {@link BinaryKind#MAP}.
	 */
	void startBlock(long count, BinaryKind kind) {
		var t = begin();
		varint(count);
		if (nn(tracer)) {
			tracer.open(t, kind, kind.name().toLowerCase(Locale.ROOT) + " block(" + count + ")", -1);
			role = BinaryRole.STRUCTURE;
			label = null;
		}
	}

	/**
	 * Writes the zero-count terminator of an array or map.
	 */
	void endBlocks() {
		if (tracer == null) {
			put(0);
			return;
		}
		tracer.label(BinaryRole.STRUCTURE, null);  // Do not let a label armed by a tag leak onto the terminator.
		var t = tracer.begin();
		put(0);
		tracer.close(t, "block end");
	}

	/**
	 * Writes an empty array or map, which is the terminator alone.
	 *
	 * @param kind The kind of container, {@link BinaryKind#ARRAY} or {@link BinaryKind#MAP}.
	 */
	void writeEmptyBlock(BinaryKind kind) {
		var t = begin();
		put(0);
		if (nn(tracer)) {
			tracer.open(t, kind, "empty " + kind.name().toLowerCase(Locale.ROOT), 0);
			role = BinaryRole.STRUCTURE;
			label = null;
		}
	}
}
