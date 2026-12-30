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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;

import org.apache.juneau.marshall.annotated.*;

/**
 * Writes an Avro Object Container File: header, then data blocks.
 *
 * <h2 class='section'>Tracing:</h2>
 * <p>
 * When a {@link BinaryTracer} is supplied, the header, the object count and byte size of each block and the sync markers are
 * reported directly.  The datums of a block are written to a buffer first, so each block gets its own forked tracer
 * whose segments are merged where the block lands.  A compressed block is reported as one opaque segment.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
final class AvroContainerWriter {

	/** Container magic bytes: <c>Obj</c> followed by version 1. */
	static final byte[] MAGIC = {'O', 'b', 'j', 1};

	/** Metadata key holding the schema JSON. */
	static final String SCHEMA_KEY = "avro.schema";

	/** Metadata key holding the codec name. */
	static final String CODEC_KEY = "avro.codec";

	/** Metadata key holding the root kind (<c>single</c> or <c>list</c>). */
	static final String ROOT_KEY = "juneau.root";

	@SuppressWarnings({
		"resource" // The stream is owned by the caller; this writer only writes to it.
	})
	private final OutputStream out;
	private final AvroCodec codec;
	private final byte[] sync;
	private final int blockSize;
	private final BinaryTracer tracer;        // null when tracing is off.
	private final AvroBinaryEncoder head;     // Writes the header and the block prefixes; null when tracing is off.
	private final ByteArrayOutputStream buf = new ByteArrayOutputStream();
	private BinaryTracer blockTracer;         // Collects the datums of the current block; null when off or when the block is compressed.
	private AvroBinaryEncoder encoder;
	private long count;

	/**
	 * Constructor.
	 *
	 * @param out The output.
	 * @param codec The codec.
	 * @param sync The 16-byte sync marker.
	 * @param blockSize The uncompressed size at which a block is flushed.
	 */
	AvroContainerWriter(OutputStream out, AvroCodec codec, byte[] sync, int blockSize) {
		this(out, codec, sync, blockSize, null);
	}

	/**
	 * Constructor.
	 *
	 * @param out The output.
	 * @param codec The codec.
	 * @param sync The 16-byte sync marker.
	 * @param blockSize The uncompressed size at which a block is flushed.
	 * @param tracer The tracer that reports what each byte range means.  <jk>null</jk> to turn tracing off.
	 */
	@SuppressWarnings({
		"resource" // The counting stream wraps the caller's stream; it is never closed here.
	})
	AvroContainerWriter(OutputStream out, AvroCodec codec, byte[] sync, int blockSize, BinaryTracer tracer) {
		this.codec = codec;
		this.sync = sync;
		this.blockSize = blockSize;
		this.tracer = tracer;
		this.out = tracer == null ? out : tracer.wrap(out);
		this.head = tracer == null ? null : new AvroBinaryEncoder(this.out, tracer);
		newBlock();
	}

	private void newBlock() {
		// The contents of a compressed block are opaque, so there is nothing to trace inside it.
		blockTracer = nn(tracer) && codec == AvroCodec.NULL ? tracer.fork(1) : null;
		encoder = blockTracer == null ? new AvroBinaryEncoder(buf) : new AvroBinaryEncoder(blockTracer.wrap(buf), blockTracer);
	}

	/**
	 * Writes the header.
	 *
	 * @param schemaJson The schema JSON.
	 * @param root The root kind, <c>single</c> or <c>list</c>.
	 * @throws IOException Thrown by the output.
	 */
	void writeHeader(String schemaJson, String root) throws IOException {
		var h = tracer == null ? new ByteArrayOutputStream() : null;
		var e = h == null ? head : new AvroBinaryEncoder(h);
		e.writeRaw(MAGIC, BinaryKind.HEADER, "magic");
		var entries = codec == AvroCodec.NULL ? 2 : 3;
		e.at(BinaryRole.VALUE, "metadata");
		e.startBlock(entries, BinaryKind.MAP);
		writeMeta(e, SCHEMA_KEY, schemaJson);
		if (codec != AvroCodec.NULL)
			writeMeta(e, CODEC_KEY, codec.getAvroName());
		writeMeta(e, ROOT_KEY, root);
		e.endBlocks();
		e.writeRaw(sync, BinaryKind.HEADER, "sync marker");
		if (h != null)
			h.writeTo(out);
	}

	private static void writeMeta(AvroBinaryEncoder e, String key, String value) {
		e.at(BinaryRole.MAP_KEY, key);
		e.writeString(key);
		e.at(BinaryRole.VALUE, key);
		e.writeBytes(value.getBytes(UTF_8), e.isTracing() ? BinaryTracer.text(value) : null);
	}

	/**
	 * Returns the encoder for the datum currently being written.
	 *
	 * @return The encoder.
	 */
	AvroBinaryEncoder encoder() {
		return encoder;
	}

	/**
	 * Marks the end of one datum; flushes a block when it is full.
	 *
	 * @throws IOException Thrown by the output.
	 */
	void endDatum() throws IOException {
		count++;
		if (buf.size() >= blockSize)
			flush();
	}

	/**
	 * Writes any pending block.
	 *
	 * @throws IOException Thrown by the output.
	 */
	void flush() throws IOException {
		if (count == 0)
			return;
		var data = codec.compress(buf.toByteArray());
		if (tracer == null) {
			var h = new ByteArrayOutputStream();
			var e = new AvroBinaryEncoder(h);
			e.writeLong(count);
			e.writeLong(data.length);
			h.writeTo(out);
			out.write(data);
			out.write(sync);
		} else {
			head.writeCount(count, BinaryKind.INTEGER, "block object count");
			head.writeCount(data.length, BinaryKind.LENGTH, "block size");
			if (blockTracer == null) {
				head.writeRaw(data, BinaryKind.BINARY, "compressed block (" + codec.getAvroName() + ")");
			} else {
				var at = tracer.position();
				out.write(data);
				tracer.merge(blockTracer, at);
			}
			head.writeRaw(sync, BinaryKind.FOOTER, "sync marker");
		}
		buf.reset();
		count = 0;
		newBlock();
	}
}
