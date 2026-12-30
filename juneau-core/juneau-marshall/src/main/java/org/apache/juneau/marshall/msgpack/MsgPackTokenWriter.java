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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.math.*;
import java.util.*;

import org.apache.juneau.marshall.annotated.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.marshall.stream.*;

/**
 * Reference implementation of the public {@link TokenWriter} surface for the MessagePack format.
 *
 * <p>
 * MessagePack containers are length-prefixed (no indefinite-length encoding); the writer therefore
 * <b>buffers</b> each open container's body bytes until {@link #endObject()} / {@link #endArray()}
 * is called, then writes the length-prefix header followed by the buffered bytes.  Memory cost
 * is O(largest open container).
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='warn'>This class is not thread safe.
 * 	<li>{@code byte[]} values dispatch to native MsgPack {@code bin}, not to a base64 string fallback.
 * </ul>
 */
@SuppressWarnings({
	"resource" // The writer's underlying OutputStream is owned by the caller via try-with-resources on the writer itself; Eclipse JDT flags the inner stream as unclosed but that's by design.
})
public class MsgPackTokenWriter implements TokenWriter {

	/**
	 * Cursor-level settings honored by {@link MsgPackTokenWriter}.
	 *
	 * @param walk The {@link PojoWalker.Options walk options} used by {@link #object(Object)}.
	 * @param trace Receives a {@link BinarySegment} for each byte range the writer produces.  <jk>null</jk> to turn tracing off.
	 */
	public record Settings(PojoWalker.Options walk, BinaryTraceListener trace) {

		/** Default canonical setting: default walk options and no tracing. */
		public static final Settings DEFAULT = new Settings(PojoWalker.Options.DEFAULT);

		/**
		 * Constructor with tracing off.
		 *
		 * @param walk The walk options.
		 */
		public Settings(PojoWalker.Options walk) {
			this(walk, null);
		}
	}

	/** One open container: its scratch buffer, its trace fork and the state needed to write its head. */
	private static final class Level {
		final ByteArrayOutputStream buf = new ByteArrayOutputStream();
		final boolean map;
		final BinaryTracer tracer;
		final BinaryRole role;
		final String label;
		int count;
		boolean awaitingKey;
		String field;

		Level(boolean map, BinaryTracer tracer, BinaryRole role, String label) {
			this.map = map;
			this.tracer = tracer;
			this.role = role;
			this.label = label;
			this.awaitingKey = map;
		}
	}

	private final OutputStream finalOut;
	private final Closeable owned;
	private final Settings settings;
	private final BinaryTracer rootTracer;

	// Open containers, innermost first.  The active write target is the innermost level's buffer;
	// if there is none we write directly to finalOut.
	private final ArrayDeque<Level> levels = new ArrayDeque<>();

	// Offset in finalOut of the next root-level byte.  Only maintained while tracing.
	private long rootPos;

	private boolean closed;

	/**
	 * Constructor with default settings.
	 *
	 * @param out The {@link OutputStream} to emit MsgPack to.  Must not be <jk>null</jk>.
	 */
	public MsgPackTokenWriter(OutputStream out) {
		this(out, null, Settings.DEFAULT);
	}

	/**
	 * Constructor with explicit settings.
	 *
	 * @param out The {@link OutputStream} to emit MsgPack to.  Must not be <jk>null</jk>.
	 * @param settings The settings.  Must not be <jk>null</jk>.
	 */
	public MsgPackTokenWriter(OutputStream out, Settings settings) {
		this(out, null, settings);
	}

	private MsgPackTokenWriter(OutputStream out, Closeable owned, Settings settings) {
		reqnn("out", out);
		reqnn("settings", settings);
		this.finalOut = out;
		this.owned = owned;
		this.settings = settings;
		this.rootTracer = nn(settings.trace()) ? new BinaryTracer(settings.trace()) : null;
	}

	/** The active write target for child bytes (top buffer or finalOut). */
	private OutputStream activeOut() {
		return levels.isEmpty() ? finalOut : levels.peek().buf;
	}

	/** The tracer for the active write target, or <jk>null</jk> if tracing is off. */
	private BinaryTracer activeTracer() {
		return levels.isEmpty() ? rootTracer : levels.peek().tracer;
	}

	/** The offset of the next byte in the active write target. */
	private long activePos() {
		return levels.isEmpty() ? rootPos : levels.peek().buf.size();
	}

	/** A new stream over the active write target. */
	private MsgPackOutputStream stream() {
		return new MsgPackOutputStream(activeOut(), activeTracer(), activePos());
	}

	/** Records where the next root-level byte lands after a root-level write. */
	private void track() {
		if (rootTracer != null && levels.isEmpty())
			rootPos = rootTracer.position();
	}

	/** Arms the role and label for a value or container about to be written in the active level. */
	private void armValue(MsgPackOutputStream s) {
		if (rootTracer == null)
			return;
		if (levels.isEmpty())
			s.label(BinaryRole.ROOT, null);
		else {
			var l = levels.peek();
			if (l.map)
				s.label(BinaryRole.VALUE, l.field);
			else
				s.label(BinaryRole.ELEMENT, "[" + l.count + "]");
		}
	}

	private void startContainer(boolean map) {
		BinaryRole role = BinaryRole.STRUCTURE;
		String label = null;
		if (rootTracer != null) {
			if (levels.isEmpty())
				role = BinaryRole.ROOT;
			else {
				var l = levels.peek();
				role = l.map ? BinaryRole.VALUE : BinaryRole.ELEMENT;
				label = l.map ? l.field : "[" + l.count + "]";
			}
		}
		var fork = rootTracer == null ? null : activeTracer().fork(levels.size() + 1);
		levels.push(new Level(map, fork, role, label));
	}

	private void endContainer(boolean map) {
		var level = levels.pop();
		var tracer = activeTracer();
		var header = stream();
		if (tracer != null)
			header.label(level.role, level.label);
		if (map)
			header.startMapHead(level.count);
		else
			header.startArrayHead(level.count);
		var headerEnd = tracer == null ? 0 : tracer.position();
		try {
			level.buf.writeTo(activeOut());
		} catch (IOException e) {
			throw new SerializeException(e);
		}
		if (tracer != null) {
			tracer.merge(level.tracer, headerEnd);
			if (levels.isEmpty())
				rootPos = headerEnd + level.buf.size();
		}
	}

	@Override /* TokenWriter */
	public TokenWriter startObject() throws IOException {
		assertOpen();
		// Push a new buffer; child writes go there until endObject.
		startContainer(true);
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter endObject() throws IOException {
		assertOpen();
		if (levels.isEmpty() || !levels.peek().map)
			throw new IllegalStateException("endObject called with no matching startObject");
		// Write the map header to whatever is now the active stream, then the buffered body.
		endContainer(true);
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter startArray() throws IOException {
		assertOpen();
		startContainer(false);
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter endArray() throws IOException {
		assertOpen();
		if (levels.isEmpty() || levels.peek().map)
			throw new IllegalStateException("endArray called with no matching startArray");
		endContainer(false);
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter fieldName(String name) throws IOException {
		assertOpen();
		reqnn("name", name);
		if (levels.isEmpty() || !levels.peek().map)
			throw new IllegalStateException("field called outside an object");
		var l = levels.peek();
		if (!l.awaitingKey)
			throw new IllegalStateException("field called twice without an intervening value");
		var s = stream();
		if (rootTracer != null)
			s.label(BinaryRole.FIELD_NAME, name);
		s.appendString(name);
		l.field = name;
		// We just wrote the key; expect a value next.
		l.awaitingKey = false;
		// Increment pair count once (per pair) - happens at the field, not the value.
		l.count++;
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter string(String value) throws IOException {
		assertOpen();
		if (value == null)
			return nil();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendString(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter number(Number value) throws IOException {
		assertOpen();
		if (value == null)
			return nil();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendNumber(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter number(long value) throws IOException {
		assertOpen();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendLong(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter number(double value) throws IOException {
		assertOpen();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendDouble(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter number(BigDecimal value) throws IOException {
		assertOpen();
		if (value == null)
			return nil();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendDouble(value.doubleValue());
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter number(BigInteger value) throws IOException {
		assertOpen();
		if (value == null)
			return nil();
		preValueCheck();
		// Align with the databind serializer path (G4): long-range -> INT64, [2^63,2^64-1] -> UINT64,
		// otherwise throw - rather than the previous longValueExact() which threw on the representable
		// [2^63,2^64-1] range.
		var s = stream();
		armValue(s);
		s.appendBigInteger(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter bool(boolean value) throws IOException {
		assertOpen();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendBoolean(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter nil() throws IOException {
		assertOpen();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendNull();
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter binary(byte[] value) throws IOException {
		assertOpen();
		if (value == null)
			return nil();
		preValueCheck();
		var s = stream();
		armValue(s);
		s.appendBinary(value);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public MsgPackTokenWriter writeExt(int type, byte[] payload) throws IOException {
		assertOpen();
		if (payload == null)
			throw new IllegalArgumentException("ext payload must not be null");
		preValueCheck();
		var s = stream();
		armValue(s);
		s.writeExt(type, payload);
		track();
		afterValue();
		return this;
	}

	@Override /* TokenWriter */
	public TokenWriter object(Object value) throws IOException {
		assertOpen();
		PojoWalker.walk(this, value, settings.walk);
		return this;
	}

	@Override /* TokenWriter */
	public boolean isStreaming() { return true; }

	@Override /* TokenWriter */
	public void flush() throws IOException {
		if (rootTracer != null)
			rootTracer.finish();
		finalOut.flush();
	}

	@Override /* TokenWriter */
	public void close() throws IOException {
		if (closed)
			return;
		closed = true;
		try {
			if (rootTracer != null)
				rootTracer.finish();
			finalOut.flush();
		} finally {
			if (owned != null)
				owned.close();
		}
	}

	/**
	 * Throws an {@link IOException} if this writer has been {@link #close() closed}.
	 *
	 * @throws IOException If this writer is closed.
	 */
	private void assertOpen() throws IOException {
		if (closed)
			throw new IOException("Token writer is closed.");
	}

	private void preValueCheck() {
		// At map-key position, value emits are illegal - caller must call field() first.
		if (!levels.isEmpty() && levels.peek().map && levels.peek().awaitingKey)
			throw new IllegalStateException(
				"Value emitted at map-key position without preceding field(...).");
	}

	private void afterValue() {
		if (levels.isEmpty())
			return;
		// After emitting a value:
		// - In a map, flip awaitingKey back to true (next emit is the next pair's key).
		// - In an array, increment element count.
		var l = levels.peek();
		if (l.map)
			l.awaitingKey = true;
		else
			l.count++;
	}
}
