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

import java.io.*;

/**
 * Writes an Avro Object Container File: header, then data blocks.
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
	private final ByteArrayOutputStream buf = new ByteArrayOutputStream();
	private final AvroBinaryEncoder encoder = new AvroBinaryEncoder(buf);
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
		this.out = out;
		this.codec = codec;
		this.sync = sync;
		this.blockSize = blockSize;
	}

	/**
	 * Writes the header.
	 *
	 * @param schemaJson The schema JSON.
	 * @param root The root kind, <c>single</c> or <c>list</c>.
	 * @throws IOException Thrown by the output.
	 */
	void writeHeader(String schemaJson, String root) throws IOException {
		var h = new ByteArrayOutputStream();
		var e = new AvroBinaryEncoder(h);
		h.write(MAGIC);
		var entries = codec == AvroCodec.NULL ? 2 : 3;
		e.writeLong(entries);
		e.writeString(SCHEMA_KEY);
		e.writeBytes(schemaJson.getBytes(UTF_8));
		if (codec != AvroCodec.NULL) {
			e.writeString(CODEC_KEY);
			e.writeBytes(codec.getAvroName().getBytes(UTF_8));
		}
		e.writeString(ROOT_KEY);
		e.writeBytes(root.getBytes(UTF_8));
		e.writeLong(0);
		h.write(sync);
		h.writeTo(out);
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
		var h = new ByteArrayOutputStream();
		var e = new AvroBinaryEncoder(h);
		e.writeLong(count);
		e.writeLong(data.length);
		h.writeTo(out);
		out.write(data);
		out.write(sync);
		buf.reset();
		count = 0;
	}
}
