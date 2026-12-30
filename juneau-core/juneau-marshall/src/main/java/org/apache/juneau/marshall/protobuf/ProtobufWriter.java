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
package org.apache.juneau.marshall.protobuf;

import static org.apache.juneau.commons.utils.IoUtils.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Low-level byte emitter for the protobuf binary wire format.
 *
 * <p>
 * Wraps an {@link OutputStream} and provides the primitive encodings that make up a protobuf message:
 * varints, zigzag varints, little-endian fixed32/fixed64, field tags, and length-delimited blocks.
 *
 * <p>
 * Length-delimited sub-messages and packed repeated fields require the length to precede the payload, so
 * callers encode the payload into a scratch buffer (e.g. a {@link ByteArrayOutputStream} wrapped in its own
 * {@code ProtobufWriter}) and then emit it via {@link #writeLenDelimited(byte[])}.
 *
 * <h2 class='section'>Tracing:</h2>
 * <p>
 * When a {@link BinaryTracer} is supplied, the tag, length, value and element bytes are reported as segments.  A
 * length-delimited block is built in a scratch buffer, so {@link #scratch(ByteArrayOutputStream)} gives the buffer
 * its own forked tracer; {@link #writeBlock(byte[], String, ProtobufWriter)} reports the length where the block
 * lands and then replays the buffer's segments rebased to that position.  Without a tracer none of this runs and the
 * bytes are written exactly as before.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * 	<li class='note'>This class is not thread-safe; each serialization session uses its own instance.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Protobuf">Protobuf Binary Format Basics</a>
 * 	<li class='link'><a class="doclink" href="https://protobuf.dev/programming-guides/encoding/">Protocol Buffers Encoding</a>
 * </ul>
 */
@SuppressWarnings({
	"resource" // The wrapped OutputStream is owned by the caller/session; the fluent writeXxx() methods return 'this' (a Closeable) by design, so Eclipse JDT's resource-leak/@Owning analysis flags them, but there is no resource for this writer to close.
})
public class ProtobufWriter extends OutputStream {

	private final OutputStream os;
	private final BinaryTracer tracer;  // null when tracing is off.
	private final int depth;            // Depth of the tokens written by this writer.
	private BinaryRole valueRole = BinaryRole.STRUCTURE;
	private String valueLabel;

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.  Must not be <jk>null</jk>.
	 */
	public ProtobufWriter(OutputStream os) {
		this(os, null);
	}

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.  Must not be <jk>null</jk>.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 */
	public ProtobufWriter(OutputStream os, BinaryTracer tracer) {
		this(tracer == null ? os : tracer.wrap(os), tracer, 0);
	}

	private ProtobufWriter(OutputStream os, BinaryTracer tracer, int depth) {
		this.os = os;
		this.tracer = tracer;
		this.depth = depth;
	}

	/**
	 * Returns <jk>true</jk> if this writer reports a trace.
	 *
	 * @return <jk>true</jk> if this writer reports a trace.
	 */
	boolean isTracing() {
		return tracer != null;
	}

	/**
	 * Arms the role and label for the next segment.  Does nothing when tracing is off.
	 *
	 * @param role The role of the next token.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void label(BinaryRole role, String label) {
		if (tracer != null) {
			valueRole = role;
			valueLabel = label;
			tracer.label(role, label);
		}
	}

	/**
	 * Marks the start of a token.  Returns <c>0</c> when tracing is off.
	 *
	 * @return The offset of the first byte of the token.
	 */
	long begin() {
		return tracer == null ? 0 : tracer.begin();
	}

	/**
	 * Reports a token that ended at the current position.  Does nothing when tracing is off.
	 *
	 * @param start The value returned by {@link #begin()}.
	 * @param kind The kind of token.
	 * @param detail The format-specific description.
	 * @param value The display form of the value.  May be <jk>null</jk>.
	 */
	void end(long start, BinaryKind kind, String detail, String value) {
		if (tracer != null)
			tracer.end(start, kind, detail, value);
	}

	/**
	 * Creates a writer for a scratch buffer that will be written as a length-delimited block of this writer.
	 *
	 * @param block The scratch buffer.
	 * @return A new writer.  Pass it to {@link #writeBlock(byte[], String, ProtobufWriter)} once the buffer is filled.
	 */
	ProtobufWriter scratch(ByteArrayOutputStream block) {
		if (tracer == null)
			return new ProtobufWriter(block);
		var fork = tracer.fork(depth + 1);
		return new ProtobufWriter(fork.wrap(block), fork, depth + 1);
	}

	/**
	 * Writes a length-delimited block built in a scratch buffer.
	 *
	 * @param body The bytes of the buffer.
	 * @param what A short description used in the length segment, such as <js>"message"</js> or <js>"packed"</js>.
	 * @param child The writer that filled the buffer, returned by {@link #scratch(ByteArrayOutputStream)}.
	 * @return This object.
	 */
	ProtobufWriter writeBlock(byte[] body, String what, ProtobufWriter child) {
		var t = begin();
		writeVarint(body.length);
		end(t, BinaryKind.LENGTH, what + " length", String.valueOf(body.length));
		if (tracer != null) {
			var at = tracer.position();
			write(body, 0, body.length);
			tracer.merge(child.tracer, at);
		} else {
			write(body, 0, body.length);
		}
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

	@Override /* Overridden from OutputStream */
	public void write(byte[] b, int off, int len) {
		try {
			os.write(b, off, len);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	@Override /* Overridden from OutputStream */
	public void flush() {
		try {
			os.flush();
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	/**
	 * Writes a base-128 varint (LEB128, unsigned interpretation of the bits).
	 *
	 * <p>
	 * The value's bits are treated as unsigned, so a negative {@code long} (e.g. a sign-extended int32
	 * {@code -1}) produces the canonical 10-byte form.
	 *
	 * @param value The value whose 64 bits are encoded.
	 * @return This object.
	 */
	public ProtobufWriter writeVarint(long value) {
		while ((value & ~0x7FL) != 0) {
			write((int)((value & 0x7F) | 0x80));
			value >>>= 7;
		}
		write((int)(value & 0x7F));
		return this;
	}

	/**
	 * Writes a 32-bit signed integer using zigzag encoding (maps small-magnitude negatives to small varints).
	 *
	 * @param value The value to encode.
	 * @return This object.
	 */
	public ProtobufWriter writeZigZag32(int value) {
		return writeVarint(((value << 1) ^ (value >> 31)) & 0xFFFFFFFFL);
	}

	/**
	 * Writes a 64-bit signed integer using zigzag encoding.
	 *
	 * @param value The value to encode.
	 * @return This object.
	 */
	public ProtobufWriter writeZigZag64(long value) {
		return writeVarint((value << 1) ^ (value >> 63));
	}

	/**
	 * Writes a 32-bit value as 4 little-endian bytes (fixed32/sfixed32/float).
	 *
	 * @param value The 32 bits to write.
	 * @return This object.
	 */
	public ProtobufWriter writeFixed32(int value) {
		write(value & 0xFF);
		write((value >> 8) & 0xFF);
		write((value >> 16) & 0xFF);
		write((value >> 24) & 0xFF);
		return this;
	}

	/**
	 * Writes a 64-bit value as 8 little-endian bytes (fixed64/sfixed64/double).
	 *
	 * @param value The 64 bits to write.
	 * @return This object.
	 */
	public ProtobufWriter writeFixed64(long value) {
		write((int)(value & 0xFF));
		write((int)((value >> 8) & 0xFF));
		write((int)((value >> 16) & 0xFF));
		write((int)((value >> 24) & 0xFF));
		write((int)((value >> 32) & 0xFF));
		write((int)((value >> 40) & 0xFF));
		write((int)((value >> 48) & 0xFF));
		write((int)((value >> 56) & 0xFF));
		return this;
	}

	/**
	 * Writes a field tag (<c>(fieldNumber &lt;&lt; 3) | wireType</c>) as a varint.
	 *
	 * @param fieldNumber The protobuf field number.
	 * @param wireType The wire type of the value that follows.
	 * @return This object.
	 */
	public ProtobufWriter writeTag(int fieldNumber, WireType wireType) {
		var t = begin();
		writeVarint(((long)fieldNumber << 3) | wireType.code());
		if (tracer != null)
			end(t, BinaryKind.FIELD_HEADER, "field " + fieldNumber + ", " + wireType.name().toLowerCase(Locale.ROOT), null);
		return this;
	}

	/**
	 * Writes a length-delimited block:  a varint length followed by the raw bytes.
	 *
	 * @param value The bytes to write.
	 * @return This object.
	 */
	public ProtobufWriter writeLenDelimited(byte[] value) {
		writeLenDelimited(value, BinaryKind.BINARY, "bytes", tracer == null ? null : BinaryTracer.bytes(value));
		return this;
	}

	private void writeLenDelimited(byte[] value, BinaryKind kind, String what, String display) {
		var t = begin();
		writeVarint(value.length);
		end(t, BinaryKind.LENGTH, what + " length", String.valueOf(value.length));
		if (tracer != null && value.length > 0)
			tracer.label(valueRole, valueLabel);  // The length consumed the label; the content carries it too.
		var t2 = begin();
		write(value, 0, value.length);
		if (value.length > 0)
			end(t2, kind, what + "(" + value.length + ")", display);
	}

	/**
	 * Writes a length-delimited UTF-8 string.
	 *
	 * @param value The string to write.
	 * @return This object.
	 */
	public ProtobufWriter writeString(String value) {
		writeLenDelimited(value.getBytes(UTF8), BinaryKind.STRING, "string", tracer == null ? null : BinaryTracer.text(value));
		return this;
	}
}
