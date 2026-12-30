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
import static org.apache.juneau.marshall.annotated.BinaryKind.*;

import java.io.*;
import java.util.*;

/**
 * Bookkeeping shared by every binary writer that reports a trace.
 *
 * <p>
 * Each writer owns one tracer (or none when tracing is off).  The tracer counts the bytes that pass through the
 * stream returned by {@link #wrap(OutputStream)}, so every byte is counted whichever route it took, and it turns the
 * calls the writer makes after each token into {@link BinarySegment} entries for the {@link BinaryTraceListener}.
 *
 * <h2 class='section'>How a writer uses it:</h2>
 * <p class='bjava'>
 * 	<jk>long</jk> <jv>start</jv> = <jv>tracer</jv>.begin();
 * 	<jc>// ... write the token's bytes to the wrapped stream ...</jc>
 * 	<jv>tracer</jv>.end(<jv>start</jv>, BinaryKind.<jsf>STRING</jsf>, <js>"text(4)"</js>, <jsm>text</jsm>(<jv>s</jv>));
 * </p>
 *
 * <h2 class='section'>Gaps:</h2>
 * <p>
 * Bytes written between two tokens without a typed call are reported as a {@link BinaryKind#RAW RAW} segment by the
 * next {@link #begin()}, {@link #label(BinaryRole, String)} or {@link #finish()}, so the segments always tile the output.
 *
 * <h2 class='section'>Depth:</h2>
 * <p>
 * The tracer keeps a stack of remaining-child counts.  {@link #open(long, BinaryKind, String, int)} pushes one; each
 * completed token decrements the top; a container that reaches zero pops and counts as one completed child of its parent.
 *
 * <h2 class='section'>Buffered writers:</h2>
 * <p>
 * A writer that builds a container body in a scratch buffer and writes the length header afterwards gives the buffer
 * its own tracer with {@link #fork(int)}.  Offsets in the fork are relative to the buffer start.  After the writer has
 * reported the header, {@link #merge(BinaryTracer, long)} replays the fork's segments rebased to where the body landed,
 * so the listener still sees increasing offsets.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe.
 * </ul>
 */
@SuppressWarnings({
	"resource" // The counting stream wraps a caller-owned stream; it is never closed here.
})
public final class BinaryTracer {

	/** The maximum length of a {@link BinarySegment#value() value} display string. */
	public static final int MAX_VALUE_LENGTH = 64;

	private static final char ELLIPSIS = '\u2026';
	private static final char[] HEX = "0123456789ABCDEF".toCharArray();

	private final BinaryTraceListener sink;
	private final int baseDepth;
	private final List<BinarySegment> collected;  // Non-null for forks.

	private long count;
	private long lastEnd;

	private boolean armed;
	private BinaryRole pendingRole = BinaryRole.STRUCTURE;
	private String pendingLabel;

	private int[] stack = new int[16];
	private int size;

	/**
	 * Constructor.
	 *
	 * @param sink Receives each segment.  Cannot be <jk>null</jk>.
	 */
	public BinaryTracer(BinaryTraceListener sink) {
		this(reqnn("sink", sink), 0, null);
	}

	private BinaryTracer(BinaryTraceListener sink, int baseDepth, List<BinarySegment> collected) {
		this.sink = sink;
		this.baseDepth = baseDepth;
		this.collected = collected;
	}

	/**
	 * Wraps a stream so that every byte written through the returned stream is counted.
	 *
	 * <p>
	 * Counting starts at zero.
	 *
	 * @param os The stream being wrapped.  Cannot be <jk>null</jk>.
	 * @return The counting stream.
	 */
	public OutputStream wrap(OutputStream os) {
		return wrap(os, 0);
	}

	/**
	 * Wraps a stream so that every byte written through the returned stream is counted, starting at the specified position.
	 *
	 * <p>
	 * Used by writers that create a new stream for each value over a buffer that already holds bytes.  Only one
	 * stream per tracer is expected to be in use at a time.
	 *
	 * @param os The stream being wrapped.  Cannot be <jk>null</jk>.
	 * @param startPosition The position of the first byte that will be written through the returned stream.
	 * @return The counting stream.
	 */
	public OutputStream wrap(OutputStream os, long startPosition) {
		reqnn("os", os);
		count = startPosition;
		return new CountingStream(os);
	}

	/**
	 * Returns the number of bytes that have passed through the wrapper so far.
	 *
	 * @return The current position.
	 */
	public long position() {
		return count;
	}

	/**
	 * Arms a role and label for the next segment.
	 *
	 * <p>
	 * The label is one-shot: the next segment consumes it, after which the tracer returns to an unlabeled state.
	 * Bytes that were written since the last segment without a typed call are reported first, with the previous label.
	 *
	 * @param role The role of the next token.  Cannot be <jk>null</jk>.
	 * @param label The Java-side name of the slot.  May be <jk>null</jk>.
	 */
	public void label(BinaryRole role, String label) {
		reqnn("role", role);
		if (count > lastEnd)
			emitGap();
		pendingRole = role;
		pendingLabel = label;
		armed = true;
	}

	/**
	 * Marks the start of a token.
	 *
	 * @return The offset of the first byte of the token.
	 */
	public long begin() {
		if (count > lastEnd)
			emitGap();
		return count;
	}

	/**
	 * Reports a leaf token that ended at the current position.
	 *
	 * <p>
	 * A {@link BinaryKind#TAG TAG} prefixes the value that follows it, so it does not complete a slot and it leaves
	 * the armed label in place for that value.
	 *
	 * @param start The value returned by {@link #begin()}.
	 * @param kind The kind of token.  Cannot be <jk>null</jk>.
	 * @param detail The format-specific description.  Cannot be <jk>null</jk>.
	 * @param value The display form of the value.  May be <jk>null</jk>.
	 */
	public void end(long start, BinaryKind kind, String detail, String value) {
		var tag = kind == TAG;
		emit(start, kind, detail, value, ! tag);
		if (! tag)
			complete();
	}

	/**
	 * Reports a container head that ended at the current position.
	 *
	 * @param start The value returned by {@link #begin()}.
	 * @param kind The kind of container.  Cannot be <jk>null</jk>.
	 * @param detail The format-specific description.  Cannot be <jk>null</jk>.
	 * @param children The number of child tokens that will follow (twice the entry count for a map),
	 * 	<c>0</c> for an empty container or one whose children are delivered by {@link #merge(BinaryTracer, long)},
	 * 	or <c>-1</c> for an indefinite-length container that is closed with {@link #close(long, String)}.
	 */
	public void open(long start, BinaryKind kind, String detail, int children) {
		emit(start, kind, detail, null, true);
		if (children == 0) {
			complete();
			return;
		}
		if (size == stack.length)
			stack = Arrays.copyOf(stack, size * 2);
		stack[size++] = children < 0 ? -1 : children;
	}

	/**
	 * Reports the break that ends an indefinite-length container.
	 *
	 * <p>
	 * The segment is reported at the depth of the container it closes.
	 *
	 * @param start The value returned by {@link #begin()}.
	 * @param detail The format-specific description.  Cannot be <jk>null</jk>.
	 */
	public void close(long start, String detail) {
		var open = size > 0 && stack[size - 1] < 0;
		if (open)
			size--;
		emit(start, BREAK, detail, null, false);
		if (open)
			complete();
	}

	/**
	 * Creates a tracer that collects segments for a scratch buffer.
	 *
	 * <p>
	 * Offsets in the fork are relative to the start of the buffer.
	 *
	 * @param baseDepth The depth of the tokens written into the buffer.
	 * @return A new tracer.  Pass it to {@link #merge(BinaryTracer, long)} when the buffer has been written to its destination.
	 */
	public BinaryTracer fork(int baseDepth) {
		var list = new ArrayList<BinarySegment>();
		return new BinaryTracer(list::add, baseDepth, list);
	}

	/**
	 * Replays the segments collected by a {@link #fork(int)} into this tracer, rebased by the specified offset.
	 *
	 * @param child The tracer returned by {@link #fork(int)}.  Cannot be <jk>null</jk>.
	 * @param byteOffset The offset in this tracer's output where the child's first byte landed.
	 */
	public void merge(BinaryTracer child, long byteOffset) {
		reqnn("child", child);
		req(nn(child.collected), "Argument 'child' was not created by fork().");
		child.finish();
		for (var s : child.collected) {
			var r = new BinarySegment(s.offset() + byteOffset, s.length(), s.depth(), s.kind(), s.role(), s.label(), s.detail(), s.value());
			sink.segment(r);
			lastEnd = r.end();
		}
		child.collected.clear();
	}

	/**
	 * Reports any bytes written after the last segment as a {@link BinaryKind#RAW RAW} segment.
	 *
	 * <p>
	 * Call this once the writer has finished.
	 */
	public void finish() {
		if (count > lastEnd)
			emitGap();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Display helpers
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Returns the display form of a text value: quoted, escaped and capped at {@link #MAX_VALUE_LENGTH} characters.
	 *
	 * @param cs The text.  Cannot be <jk>null</jk>.
	 * @return The display string.
	 */
	public static String text(CharSequence cs) {
		reqnn("cs", cs);
		var s = cs.length() > MAX_VALUE_LENGTH ? cs.subSequence(0, MAX_VALUE_LENGTH) : cs;
		var sb = new StringBuilder(s.length() + 2).append('"');
		for (var i = 0; i < s.length(); i++) {
			var c = s.charAt(i);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20)
						sb.append("\\u00").append(HEX[c >> 4]).append(HEX[c & 15]);
					else
						sb.append(c);
				}
			}
		}
		if (cs.length() <= MAX_VALUE_LENGTH)
			sb.append('"');
		return cap(sb.toString());
	}

	/**
	 * Returns the display form of a byte string: upper-case hex, capped at {@link #MAX_VALUE_LENGTH} characters.
	 *
	 * @param data The bytes.  Cannot be <jk>null</jk>.
	 * @return The display string.
	 */
	public static String bytes(byte[] data) {
		reqnn("data", data);
		var n = Math.min(data.length, MAX_VALUE_LENGTH / 2);
		var sb = new StringBuilder(n * 2);
		for (var i = 0; i < n; i++)
			sb.append(HEX[(data[i] >> 4) & 15]).append(HEX[data[i] & 15]);
		return data.length > n ? cap(sb.append(ELLIPSIS).toString()) : sb.toString();
	}

	/**
	 * Caps a display string at {@link #MAX_VALUE_LENGTH} characters, replacing the tail with an ellipsis.
	 *
	 * @param s The string.  Cannot be <jk>null</jk>.
	 * @return The string, or its first {@link #MAX_VALUE_LENGTH} - 1 characters followed by an ellipsis.
	 */
	public static String cap(String s) {
		reqnn("s", s);
		return s.length() <= MAX_VALUE_LENGTH ? s : s.substring(0, MAX_VALUE_LENGTH - 1) + ELLIPSIS;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Internals
	//-----------------------------------------------------------------------------------------------------------------

	private void emitGap() {
		var start = lastEnd;
		var len = count - start;
		emit(start, RAW, "raw(" + len + ")", null, true, (int)len);
		complete();
	}

	private void emit(long start, BinaryKind kind, String detail, String value, boolean consume) {
		emit(start, kind, detail, value, consume, (int)(count - start));
	}

	private void emit(long start, BinaryKind kind, String detail, String value, boolean consume, int length) {
		var role = armed ? pendingRole : BinaryRole.STRUCTURE;
		var label = armed ? pendingLabel : null;
		if (consume)
			armed = false;
		var depth = baseDepth + size;
		sink.segment(new BinarySegment(start, length, depth, kind, role, label, detail, value));
		lastEnd = start + length;
	}

	private void complete() {
		while (size > 0) {
			var top = stack[size - 1];
			if (top < 0)
				return;
			if (top > 1) {
				stack[size - 1] = top - 1;
				return;
			}
			size--;
		}
	}

	private final class CountingStream extends OutputStream {

		private final OutputStream os;

		CountingStream(OutputStream os) {
			this.os = os;
		}

		@Override /* Overridden from OutputStream */
		public void write(int b) throws IOException {
			os.write(b);
			count++;
		}

		@Override /* Overridden from OutputStream */
		public void write(byte[] b, int off, int len) throws IOException {
			os.write(b, off, len);
			count += len;
		}

		@Override /* Overridden from OutputStream */
		public void flush() throws IOException {
			os.flush();
		}
	}
}
