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
package org.apache.juneau.marshall.bson;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.nio.charset.*;
import java.util.*;

import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;

/**
 * Specialized output stream for serializing BSON (Binary JSON) streams.
 *
 * <p>
 * BSON uses little-endian byte order for all multi-byte values. Documents are length-prefixed: the total
 * byte count (int32) must appear before the content. Since the size is unknown until all elements are written,
 * each document is buffered in a {@link ByteArrayOutputStream} child. When complete, the size is calculated
 * and <c>[int32 size][content][0x00]</c> is written to the parent stream.
 *
 * <h2 class='section'>Tracing:</h2>
 * <p>
 * When a {@link BinaryTracer} is supplied, each document gets a forked tracer for its buffered content, with offsets
 * relative to the first byte after the length prefix.  When the document is embedded in its parent, the parent reports
 * the length prefix at the position the document lands (so the length segment is complete only once the content is known)
 * and then merges the document's segments, so the listener still sees increasing offsets.  The terminator is reported by
 * the document itself.  Without a tracer none of this runs and the bytes are written exactly as before.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>
 * 		This class is not intended for external use.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/Bson">BSON</a>
 * </ul>
 */
@SuppressWarnings({
	"resource" // OutputStream resource managed by calling code
})
public class BsonOutputStream extends OutputStream {

	private static final Charset UTF8 = StandardCharsets.UTF_8;
	private static final byte BINARY_SUBTYPE_GENERIC = 0x00;
	private static final byte DOCUMENT_TERMINATOR = 0x00;

	private final OutputStream os;
	private ByteArrayOutputStream buffer;
	private boolean inDocument;

	// Tracing state.  All null/unused when tracing is off.
	private BinaryTracer outer;       // Tracer of the level that holds this document: the root tracer, or the parent document's tracer.
	private BinaryTracer docTracer;   // Forked tracer for the buffered content of the current (or last) document.
	private OutputStream docStream;   // Counting wrapper over the document buffer.
	private int depth = 1;            // Depth of the elements of this document.
	private BinaryRole headerRole;    // Role of the next element header.
	private BinaryRole valueRole;     // Role of the next element value.
	private String elementLabel;      // Label of the next element.

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.
	 */
	public BsonOutputStream(OutputStream os) {
		this(os, null);
	}

	/**
	 * Constructor.
	 *
	 * @param os The output stream being wrapped.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 */
	public BsonOutputStream(OutputStream os, BinaryTracer tracer) {
		this.os = tracer == null ? os : tracer.wrap(os);
		this.outer = tracer;
	}

	/**
	 * Returns <jk>true</jk> if this stream reports a trace.
	 *
	 * @return <jk>true</jk> if this stream reports a trace.
	 */
	boolean isTracing() {
		return outer != null;
	}

	/**
	 * Sets the roles and label of the next element.  Does nothing when tracing is off.
	 *
	 * @param header The role of the element header (type byte and name).
	 * @param value The role of the element value.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void element(BinaryRole header, BinaryRole value, String label) {
		if (outer != null) {
			headerRole = header;
			valueRole = value;
			elementLabel = label;
		}
	}

	/**
	 * Arms the role and label for the length prefix of the root document.
	 *
	 * <p>
	 * Does nothing when tracing is off.
	 *
	 * @param role The role of the document.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	void labelRoot(BinaryRole role, String label) {
		if (outer != null)
			outer.label(role, label);
	}

	private BinaryTracer currentTracer() {
		return inDocument ? docTracer : outer;
	}

	private long begin() {
		return outer == null ? 0 : currentTracer().begin();
	}

	private void end(long start, BinaryKind kind, String detail, String value) {
		if (outer != null)
			currentTracer().end(start, kind, detail, value);
	}

	@Override /* Overridden from OutputStream */
	public void write(int b) {
		try {
			target().write(b);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	@Override /* Overridden from OutputStream */
	public void write(byte[] b) {
		if (b != null && b.length > 0)
			write(b, 0, b.length);
	}

	@Override /* Overridden from OutputStream */
	public void write(byte[] b, int off, int len) {
		try {
			target().write(b, off, len);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	private OutputStream target() {
		return nn(docStream) ? docStream : or(buffer, os);
	}

	/**
	 * Begin buffering a new document.
	 */
	public void startDocument() {
		buffer = new ByteArrayOutputStream();
		inDocument = true;
		if (outer != null) {
			docTracer = outer.fork(depth);
			docStream = docTracer.wrap(buffer);
		}
	}

	/**
	 * Finalize the current document and return the bytes (int32 size + content + 0x00).
	 *
	 * @return The complete document bytes.
	 */
	public byte[] endDocument() {
		if (buffer == null)
			return new byte[0];
		var t = begin();
		write(DOCUMENT_TERMINATOR);
		end(t, BinaryKind.PADDING, "terminator", null);
		docStream = null;
		var content = buffer.toByteArray();
		// size = 4 (int32) + content length
		var size = 4 + content.length;
		var result = new byte[size];
		writeLE4To(result, 0, size);
		System.arraycopy(content, 0, result, 4, content.length);
		buffer = null;
		inDocument = false;
		return result;
	}

	/**
	 * Finalize the current document and write it to the parent stream.
	 *
	 * @param parent The parent output stream.
	 */
	public void writeDocumentTo(OutputStream parent) {
		var bytes = endDocument();
		if (outer != null && nn(os)) {
			// Tracing: the root document lands on this stream's own counted output, whatever the parent is.
			writeDocumentBytes(bytes, "document", docTracer);
			return;
		}
		try {
			parent.write(bytes);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	/**
	 * Writes a BSON element header (type byte + cstring name).
	 *
	 * @param type The BSON type code.
	 * @param name The element name (cstring).
	 */
	public void writeElement(int type, String name) {
		if (outer == null) {
			write(type & 0xFF);
			writeCString(name);
			return;
		}
		var tracer = currentTracer();
		if (nn(headerRole))
			tracer.label(headerRole, elementLabel);
		var t = tracer.begin();
		write(type & 0xFF);
		writeCString(name);
		var dt = DataType.fromByte(type);
		tracer.end(t, BinaryKind.FIELD_HEADER, (dt == null ? "type(" + (type & 0xFF) + ")" : dt.name().toLowerCase(Locale.ROOT)) + " " + BinaryTracer.text(name), null);
		if (nn(valueRole) && type != DataType.NULL.value)
			tracer.label(valueRole, elementLabel);
		headerRole = null;
		valueRole = null;
		elementLabel = null;
	}

	/**
	 * Writes a 4-byte little-endian integer.
	 *
	 * @param value The 32-bit value.
	 */
	public void writeLE4(int value) {
		write(value & 0xFF);
		write((value >> 8) & 0xFF);
		write((value >> 16) & 0xFF);
		write((value >> 24) & 0xFF);
	}

	/**
	 * Writes a 4-byte little-endian integer to a byte array.
	 */
	static void writeLE4To(byte[] buf, int offset, int value) {
		buf[offset] = (byte)(value & 0xFF);
		buf[offset + 1] = (byte)((value >> 8) & 0xFF);
		buf[offset + 2] = (byte)((value >> 16) & 0xFF);
		buf[offset + 3] = (byte)((value >> 24) & 0xFF);
	}

	/**
	 * Writes an 8-byte little-endian long.
	 *
	 * @param value The 64-bit value.
	 */
	public void writeLE8(long value) {
		write((int)(value & 0xFF));
		write((int)((value >> 8) & 0xFF));
		write((int)((value >> 16) & 0xFF));
		write((int)((value >> 24) & 0xFF));
		write((int)((value >> 32) & 0xFF));
		write((int)((value >> 40) & 0xFF));
		write((int)((value >> 48) & 0xFF));
		write((int)((value >> 56) & 0xFF));
	}

	/**
	 * Writes an IEEE 754 double (8 bytes, little-endian).
	 *
	 * @param value The double value.
	 */
	public void writeDouble(double value) {
		var t = begin();
		writeLE8(Double.doubleToLongBits(value));
		if (outer != null)
			end(t, BinaryKind.FLOAT, "double", String.valueOf(value));
	}

	/**
	 * Writes a 32-bit integer (4 bytes, little-endian).
	 *
	 * @param value The integer value.
	 */
	public void writeInt32(int value) {
		var t = begin();
		writeLE4(value);
		if (outer != null)
			end(t, BinaryKind.INTEGER, "int32", String.valueOf(value));
	}

	/**
	 * Writes a 64-bit integer (8 bytes, little-endian).
	 *
	 * @param value The long value.
	 */
	public void writeInt64(long value) {
		var t = begin();
		writeLE8(value);
		if (outer != null)
			end(t, BinaryKind.INTEGER, "int64", String.valueOf(value));
	}

	/**
	 * Writes a boolean (1 byte: 0x00=false, 0x01=true).
	 *
	 * @param value The boolean value.
	 */
	public void writeBoolean(boolean value) {
		var t = begin();
		write(value ? 0x01 : 0x00);
		if (outer != null)
			end(t, BinaryKind.BOOLEAN, "boolean", String.valueOf(value));
	}

	/**
	 * Writes BSON null (no value bytes).
	 */
	public void writeNull() {
		// Type byte only, no value
	}

	/**
	 * Writes a BSON string (int32 length + UTF-8 bytes + 0x00).
	 *
	 * @param value The string to write (treated as empty if <jk>null</jk>).
	 */
	public void writeString(String value) {
		if (value == null)
			value = "";
		var t = begin();
		var bytes = value.getBytes(UTF8);
		// BSON string length includes trailing null
		writeLE4(bytes.length + 1);
		write(bytes);
		write(DOCUMENT_TERMINATOR);
		if (outer != null)
			end(t, BinaryKind.STRING, "string(" + bytes.length + ")", BinaryTracer.text(value));
	}

	/**
	 * Writes a cstring (UTF-8 bytes + 0x00, no length prefix).
	 *
	 * @param value The string to write (treated as empty if <jk>null</jk>).
	 */
	public void writeCString(String value) {
		if (value == null)
			value = "";
		for (var i = 0; i < value.length(); i++)
			if (value.charAt(i) == 0)
				throw new SerializeException("CString must not contain null bytes");
		write(value.getBytes(UTF8));
		write(DOCUMENT_TERMINATOR);
	}

	/**
	 * Writes BSON binary (int32 length + subtype byte + raw bytes).
	 *
	 * @param data The raw bytes (subtype 0x00 generic).
	 */
	public void writeBinary(byte[] data) {
		if (data == null)
			data = new byte[0];
		var t = begin();
		writeLE4(data.length);
		write(BINARY_SUBTYPE_GENERIC);
		write(data);
		if (outer != null)
			end(t, BinaryKind.BINARY, "binary(" + data.length + ")", BinaryTracer.bytes(data));
	}

	/**
	 * Writes BSON datetime (int64, UTC milliseconds since epoch).
	 *
	 * @param millis The UTC milliseconds since epoch.
	 */
	public void writeDateTime(long millis) {
		var t = begin();
		writeLE8(millis);
		if (outer != null)
			end(t, BinaryKind.INTEGER, "datetime", String.valueOf(millis));
	}

	/**
	 * Writes BSON decimal128 (16 bytes, IEEE 754-2008) from BigDecimal.
	 *
	 * @param value The decimal value.
	 */
	public void writeDecimal128(BigDecimal value) {
		if (value == null)
			value = BigDecimal.ZERO;
		BsonDecimal128 d128;
		try {
			d128 = BsonDecimal128.fromBigDecimal(value);
		} catch (NumberFormatException e) {
			// BSON Decimal128 (0x13) is bounded to 34 significant digits with exponent in [-6176,6111]; values
			// outside that range are an unavoidable lossy case, so fail cleanly instead of leaking an unchecked
			// NumberFormatException.  See the BsonSerializer limitations javadoc.
			var e2 = new SerializeException("Value out of BSON Decimal128 range (max 34 significant digits, exponent -6176..6111): %s", value);
			e2.initCause(e);
			throw e2;
		}
		var t = begin();
		writeLE8(d128.getLow());
		writeLE8(d128.getHigh());
		if (outer != null)
			end(t, BinaryKind.FLOAT, "decimal128", BinaryTracer.cap(value.toString()));
	}

	/**
	 * Creates a child BsonOutputStream for buffering a nested document.
	 *
	 * @return A new child stream (no parent; use {@link #writeChildDocument} to embed).
	 */
	public BsonOutputStream createChild() {
		var child = new BsonOutputStream(null);
		if (outer != null) {
			child.outer = currentTracer();
			child.depth = depth + 1;
		}
		return child;
	}

	/**
	 * Writes the child document's content as an embedded document to this stream.
	 *
	 * @param child The child stream (must have been finalized via endDocument).
	 */
	public void writeChildDocument(BsonOutputStream child) {
		writeChild(child, "document");
	}

	/**
	 * Writes the child document's content as an embedded array to this stream.
	 *
	 * <p>
	 * Identical to {@link #writeChildDocument(BsonOutputStream)} on the wire; the trace reports the length prefix as an array.
	 *
	 * @param child The child stream (must have been finalized via endDocument).
	 */
	public void writeChildArray(BsonOutputStream child) {
		writeChild(child, "array");
	}

	private void writeChild(BsonOutputStream child, String what) {
		// Child buffers to its own ByteArrayOutputStream; we need to write [size][content][0x00]
		// Child.endDocument() returns [size][content] with 0x00 already in content
		// So we just need to write the child's endDocument() result
		var bytes = child.endDocument();
		// bytes already has size prefix and terminator from endDocument
		writeDocumentBytes(bytes, what, child.docTracer);
	}

	private void writeDocumentBytes(byte[] bytes, String what, BinaryTracer content) {
		try {
			if (outer == null || content == null) {
				target().write(bytes);
				return;
			}
			// The length is only known now that the content is buffered, so it is reported here, where the document lands.
			var tracer = currentTracer();
			var t = tracer.begin();
			var out = target();
			out.write(bytes, 0, 4);
			tracer.end(t, BinaryKind.LENGTH, what + " length", String.valueOf(bytes.length));
			out.write(bytes, 4, bytes.length - 4);
			tracer.merge(content, t + 4);
		} catch (IOException e) {
			throw new SerializeException(e);
		}
	}

	/**
	 * Returns whether we are currently buffering a document.
	 *
	 * @return <jk>true</jk> if buffering, <jk>false</jk> otherwise.
	 */
	public boolean isInDocument() {
		return inDocument;
	}
}
