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
import java.util.*;

import org.apache.juneau.marshall.avro.AvroSchema.*;

/**
 * A pull reader that walks the data of an Avro container according to its schema.
 *
 * <p>
 * Exposes the same token-style interface used by the other binary parsers: {@link #next()} returns the kind of the next
 * value, containers are walked with {@link #nextName()} and {@link #hasNextElement()}.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"java:S1192" // Repeated error-message literals are clearer inline
})
final class AvroValueReader {

	/** Value kinds. */
	enum Kind {
		/** null */ NULL,
		/** true */ TRUE,
		/** false */ FALSE,
		/** 32-bit int */ INT,
		/** 64-bit long */ LONG,
		/** float */ FLOAT,
		/** double */ DOUBLE,
		/** string */ STRING,
		/** bytes */ BINARY,
		/** start of an array */ START_ARRAY,
		/** start of an object */ START_OBJECT
	}

	private sealed interface Frame permits RecordFrame, ArrayFrame, MapFrame, RootFrame {}

	private static final class RecordFrame implements Frame {
		final RecordDef def;
		int index;

		RecordFrame(RecordDef def) {
			this.def = def;
		}
	}

	private static final class ArrayFrame implements Frame {
		final Node items;
		final int minBytes;
		long remaining;
		long total;

		ArrayFrame(Node items, int minBytes) {
			this.items = items;
			this.minBytes = minBytes;
		}
	}

	private static final class MapFrame implements Frame {
		final Node values;
		final int minBytes;
		long remaining;
		long total;

		MapFrame(Node values, int minBytes) {
			this.values = values;
			this.minBytes = minBytes;
		}
	}

	private static final class RootFrame implements Frame {
		long remaining;
		long total;
	}

	@SuppressWarnings({
		"resource" // The container reader is owned by the caller; this reader only reads from it.
	})
	private final AvroContainerReader container;
	private final AvroSchema schema;
	private final int maxElements;
	private final int rootMinBytes;
	private final Deque<Frame> stack = new ArrayDeque<>();

	private AvroBinaryDecoder dec;
	private Node pending;
	private Object value;
	private boolean list;
	private boolean rootStart;

	/**
	 * Constructor.
	 *
	 * @param container The container whose header has been read.
	 * @param maxElements The maximum number of elements.
	 */
	AvroValueReader(AvroContainerReader container, int maxElements) {
		this.container = container;
		this.schema = container.schema();
		this.maxElements = maxElements <= 0 ? Integer.MAX_VALUE : maxElements;
		this.rootMinBytes = schema.minBytes(schema.root());
	}

	/**
	 * Positions the reader at the root.
	 *
	 * @param asList <jk>true</jk> to expose every datum as an element of a root array; <jk>false</jk> for exactly one datum.
	 * @throws IOException If the data is malformed.
	 */
	void open(boolean asList) throws IOException {
		list = asList;
		if (asList) {
			stack.push(new RootFrame());
			rootStart = true;
			return;
		}
		if (! advance())
			throw ioex("Avro container holds no data");
		if (container.blockCount() != 1)
			throw ioex("Expected one datum but the container holds %s", container.blockCount());
		pending = schema.root();
	}

	/**
	 * Verifies that nothing follows the root datum.
	 *
	 * @throws IOException If data remains.
	 */
	void finish() throws IOException {
		if (list)
			return;
		if (dec.remaining() != 0)
			throw ioex("Block size mismatch: %s unread bytes", dec.remaining());
		if (advance())
			throw ioex("Unexpected additional data after the root datum");
	}

	/**
	 * Returns the value read by the last call to {@link #next()}.
	 *
	 * @return The value.
	 */
	Object value() {
		return value;
	}

	/**
	 * Reads the next value.
	 *
	 * @return The value kind.
	 * @throws IOException If the data is malformed.
	 */
	Kind next() throws IOException {
		if (rootStart) {
			rootStart = false;
			return Kind.START_ARRAY;
		}
		var s = pending;
		pending = null;
		if (s instanceof Union u)
			s = u.branches().get(dec.readIndex(u.branches().size(), "Union branch"));
		if (s instanceof Ref r)
			return nextNamed(schema.named(r.name()));
		if (s instanceof Arr a) {
			stack.push(new ArrayFrame(a.items(), schema.minBytes(a.items())));
			return Kind.START_ARRAY;
		}
		if (s instanceof Mp m) {
			stack.push(new MapFrame(m.values(), 1 + schema.minBytes(m.values())));
			return Kind.START_OBJECT;
		}
		return nextPrim(((Prim)s).kind());
	}

	private Kind nextNamed(Named def) throws IOException {
		if (def instanceof RecordDef rd) {
			stack.push(new RecordFrame(rd));
			return Kind.START_OBJECT;
		}
		if (def instanceof EnumDef ed) {
			value = ed.symbols().get(dec.readIndex(ed.symbols().size(), "Enum symbol"));
			return Kind.STRING;
		}
		value = dec.readFixed(((FixedDef)def).size());
		return Kind.BINARY;
	}

	private Kind nextPrim(AvroSchema.Kind k) throws IOException {
		switch (k) {
			case NULL:
				value = null;
				return Kind.NULL;
			case BOOLEAN:
				var b = dec.readBoolean();
				value = b;
				return b ? Kind.TRUE : Kind.FALSE;
			case INT:
				value = dec.readInt();
				return Kind.INT;
			case LONG:
				value = dec.readLong();
				return Kind.LONG;
			case FLOAT:
				value = dec.readFloat();
				return Kind.FLOAT;
			case DOUBLE:
				value = dec.readDouble();
				return Kind.DOUBLE;
			case BYTES:
				value = dec.readBytes();
				return Kind.BINARY;
			default:
				value = dec.readString();
				return Kind.STRING;
		}
	}

	/**
	 * Returns the name of the next field or map key of the current object, or <jk>null</jk> at the end of the object.
	 *
	 * @return The name, or <jk>null</jk> if there are no more entries.
	 * @throws IOException If the data is malformed.
	 */
	String nextName() throws IOException {
		var f = stack.peek();
		if (f instanceof RecordFrame r) {
			if (r.index >= r.def.fields().size()) {
				stack.pop();
				return null;
			}
			var field = r.def.fields().get(r.index++);
			pending = field.schema();
			return field.name();
		}
		var m = (MapFrame)f;
		if (m.remaining == 0) {
			m.remaining = dec.readBlockCount(m.minBytes, m.total);
			if (m.remaining == 0) {
				stack.pop();
				return null;
			}
		}
		m.remaining--;
		m.total++;
		pending = m.values;
		return dec.readString();
	}

	/**
	 * Returns true if the current array has another element.
	 *
	 * @return <jk>true</jk> if there is another element; the next call to {@link #next()} reads it.
	 * @throws IOException If the data is malformed.
	 */
	boolean hasNextElement() throws IOException {
		var f = stack.peek();
		if (f instanceof RootFrame r)
			return nextRootElement(r);
		var a = (ArrayFrame)f;
		if (a.remaining == 0) {
			a.remaining = dec.readBlockCount(a.minBytes, a.total);
			if (a.remaining == 0) {
				stack.pop();
				return false;
			}
		}
		a.remaining--;
		a.total++;
		pending = a.items;
		return true;
	}

	private boolean nextRootElement(RootFrame r) throws IOException {
		while (r.remaining == 0) {
			if (dec != null && dec.remaining() != 0)
				throw ioex("Block size mismatch: %s unread bytes", dec.remaining());
			if (! advance()) {
				stack.pop();
				return false;
			}
			r.remaining = container.blockCount();
			r.total += r.remaining;
			if (rootMinBytes == 0 && r.total > maxElements)
				throw ioex("Collection size exceeds maximum allowed %s", maxElements);
		}
		r.remaining--;
		pending = schema.root();
		return true;
	}

	// Moves to the next non-empty block.
	private boolean advance() throws IOException {
		while (container.nextBlock(rootMinBytes)) {
			dec = container.blockDecoder();
			if (container.blockCount() > 0)
				return true;
			if (dec.remaining() != 0)
				throw ioex("Block size mismatch: %s unread bytes", dec.remaining());
		}
		return false;
	}
}
