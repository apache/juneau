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
package org.apache.juneau.marshall.annotated;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;

/**
 * The bytes a binary serializer wrote together with a trace of what each byte range means.
 *
 * <p>
 * The {@link #segments() segments} are sorted by offset and tile {@link #bytes()} exactly: the first starts at offset 0,
 * each starts where the previous one ended and the last ends at the length of the bytes.  An instance is immutable.
 *
 * <h2 class='section'>Examples:</h2>
 * <p class='bjava'>
 * 	<jc>// Annotate a small payload and print it as text rows.</jc>
 * 	AnnotatedBinary <jv>trace</jv> = Cbor.<jsm>annotate</jsm>(<jv>myBean</jv>);
 * 	System.<jsf>out</jsf>.println(<jv>trace</jv>.toText());
 * </p>
 *
 * <p>
 * The same trace renders four ways: {@link #toText()} for reading a payload, {@link #toHexDump()} for comparing against a
 * capture, {@link #toJson()} for tooling and {@link #toHtml()} for pages.  Each has an overload that takes
 * {@link BinaryRenderOptions} and one that writes to an {@link Appendable}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link BinaryAnnotatable}
 * 	<li class='jc'>{@link BinarySegment}
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Parameter-name literal repeated across the render overloads.
	"java:S6206" // Not a record: defensive byte[] copies, an identity-based equals and a toString that omits the bytes.
})
public final class AnnotatedBinary {

	private final String format;
	private final byte[] bytes;
	private final List<BinarySegment> segments;

	/**
	 * Constructor.
	 *
	 * @param format The name of the binary format, such as <js>"cbor"</js> or <js>"msgpack"</js>.  Cannot be <jk>null</jk>.
	 * @param bytes The serialized bytes.  Cannot be <jk>null</jk>.  The array is copied.
	 * @param segments The segments, sorted by offset.  Cannot be <jk>null</jk>.  The list is copied.
	 * @throws IllegalArgumentException If the segments do not tile the bytes exactly.
	 */
	public AnnotatedBinary(String format, byte[] bytes, List<BinarySegment> segments) {
		this.format = reqnn("format", format);
		this.bytes = reqnn("bytes", bytes).clone();
		this.segments = List.copyOf(reqnn("segments", segments));
		var pos = 0L;
		for (var s : this.segments) {
			req(s.offset() == pos, "Segments do not tile the bytes: expected a segment at offset %s but found one at %s.", pos, s.offset());
			pos = s.end();
		}
		req(pos == bytes.length, "Segments do not tile the bytes: they end at %s but there are %s bytes.", pos, bytes.length);
	}

	/**
	 * Returns the name of the binary format.
	 *
	 * @return The format name, such as <js>"cbor"</js> or <js>"msgpack"</js>.  Never <jk>null</jk>.
	 */
	public String format() {
		return format;
	}

	/**
	 * Returns the serialized bytes.
	 *
	 * @return A copy of the bytes.  Never <jk>null</jk>.
	 */
	public byte[] bytes() {
		return bytes.clone();
	}

	/**
	 * Returns the segments.
	 *
	 * @return An unmodifiable list sorted by offset that tiles {@link #bytes()} exactly.  Never <jk>null</jk>.
	 */
	public List<BinarySegment> segments() {
		return segments;
	}

	/**
	 * Returns the bytes covered by a segment.
	 *
	 * @param segment The segment.  Cannot be <jk>null</jk>.
	 * @return A copy of the bytes the segment covers.
	 */
	public byte[] bytesOf(BinarySegment segment) {
		reqnn("segment", segment);
		return Arrays.copyOfRange(bytes, (int)segment.offset(), (int)segment.end());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Renderers
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Renders annotated text rows using {@link BinaryRenderOptions#DEFAULT}.
	 *
	 * <p>
	 * One row per segment: the offset, the segment's bytes indented by depth, the encoding detail and value, then the slot it filled.
	 *
	 * @return The rows, separated by newlines.
	 */
	public String toText() {
		return toText(BinaryRenderOptions.DEFAULT);
	}

	/**
	 * Renders annotated text rows.
	 *
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @return The rows, separated by newlines.
	 */
	public String toText(BinaryRenderOptions options) {
		var sb = new StringBuilder();
		appendTo(sb, options, BinaryRenderers::text);
		return sb.toString();
	}

	/**
	 * Renders annotated text rows to an {@link Appendable}.
	 *
	 * @param out Where to write.  Cannot be <jk>null</jk>.
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @throws IOException If the appendable throws.
	 */
	public void toText(Appendable out, BinaryRenderOptions options) throws IOException {
		BinaryRenderers.text(this, reqnn("out", out), reqnn("options", options));
	}

	/**
	 * Renders a hex dump with an ASCII gutter using {@link BinaryRenderOptions#DEFAULT}.
	 *
	 * @return The rows, separated by newlines.  Empty if there are no bytes.
	 */
	public String toHexDump() {
		return toHexDump(BinaryRenderOptions.DEFAULT);
	}

	/**
	 * Renders a hex dump with an ASCII gutter.
	 *
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @return The rows, separated by newlines.  Empty if there are no bytes.
	 */
	public String toHexDump(BinaryRenderOptions options) {
		var sb = new StringBuilder();
		appendTo(sb, options, BinaryRenderers::hexDump);
		return sb.toString();
	}

	/**
	 * Renders a hex dump with an ASCII gutter to an {@link Appendable}.
	 *
	 * @param out Where to write.  Cannot be <jk>null</jk>.
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @throws IOException If the appendable throws.
	 */
	public void toHexDump(Appendable out, BinaryRenderOptions options) throws IOException {
		BinaryRenderers.hexDump(this, reqnn("out", out), reqnn("options", options));
	}

	/**
	 * Renders JSON using {@link BinaryRenderOptions#DEFAULT}.
	 *
	 * <p>
	 * The document has the members <c>format</c>, <c>length</c>, <c>hex</c> and <c>segments</c>.  Each segment has
	 * <c>offset</c>, <c>length</c>, <c>depth</c>, <c>kind</c>, <c>role</c>, <c>detail</c> and, when present, <c>label</c> and <c>value</c>.
	 *
	 * @return The JSON document.
	 */
	public String toJson() {
		return toJson(BinaryRenderOptions.DEFAULT);
	}

	/**
	 * Renders JSON.
	 *
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @return The JSON document.
	 */
	public String toJson(BinaryRenderOptions options) {
		var sb = new StringBuilder();
		appendTo(sb, options, (ab, out, o) -> BinaryRenderers.json(ab, out));
		return sb.toString();
	}

	/**
	 * Renders JSON to an {@link Appendable}.
	 *
	 * @param out Where to write.  Cannot be <jk>null</jk>.
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @throws IOException If the appendable throws.
	 */
	public void toJson(Appendable out, BinaryRenderOptions options) throws IOException {
		reqnn("options", options);
		BinaryRenderers.json(this, reqnn("out", out));
	}

	/**
	 * Renders an HTML table using {@link BinaryRenderOptions#DEFAULT}.
	 *
	 * <p>
	 * The table has the class <c>annotated-binary</c> and one row per segment.  Each row carries <c>data-offset</c>,
	 * <c>data-length</c> and <c>data-depth</c> attributes, and its kind and role as CSS classes.  All text is escaped
	 * and no inline styles are used, so the page supplies the CSS.
	 *
	 * @return The HTML fragment.
	 */
	public String toHtml() {
		return toHtml(BinaryRenderOptions.DEFAULT);
	}

	/**
	 * Renders an HTML table.
	 *
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @return The HTML fragment.
	 */
	public String toHtml(BinaryRenderOptions options) {
		var sb = new StringBuilder();
		appendTo(sb, options, (ab, out, o) -> BinaryRenderers.html(ab, out));
		return sb.toString();
	}

	/**
	 * Renders an HTML table to an {@link Appendable}.
	 *
	 * @param out Where to write.  Cannot be <jk>null</jk>.
	 * @param options The rendering options.  Cannot be <jk>null</jk>.
	 * @throws IOException If the appendable throws.
	 */
	public void toHtml(Appendable out, BinaryRenderOptions options) throws IOException {
		reqnn("options", options);
		BinaryRenderers.html(this, reqnn("out", out));
	}

	@Override /* Overridden from Object */
	public String toString() {
		return "AnnotatedBinary[format=" + format + ", length=" + bytes.length + ", segments=" + segments.size() + "]";
	}

	/** A renderer that writes to an Appendable. */
	@FunctionalInterface
	private interface Renderer {
		void render(AnnotatedBinary ab, Appendable out, BinaryRenderOptions options) throws IOException;
	}

	private void appendTo(StringBuilder sb, BinaryRenderOptions options, Renderer r) {
		reqnn("options", options);
		try {
			r.render(this, sb, options);
		} catch (IOException e) {
			throw new UncheckedIOException(e);  // StringBuilder never throws.
		}
	}

	/** Package-private access to the bytes without copying. */
	byte[] rawBytes() {
		return bytes;
	}
}
