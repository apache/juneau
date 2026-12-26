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
import java.util.*;

import org.apache.juneau.marshall.parser.*;

/**
 * Reads an Avro Object Container File: header, then data blocks.
 *
 * <p>
 * Every declared length is checked against the configured limits before it is used, and payloads are read in small
 * chunks so a declared length never drives an allocation larger than the data actually present.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Repeated error-message literals are clearer inline
	"java:S3776" // Branching is inherent to container-format decoding
})
final class AvroContainerReader extends ParserInputStream {

	private static final int CHUNK = 64 * 1024;

	private final int maxLength;
	private final int maxSchemaLength;
	private final int maxElements;

	private AvroSchema schema;
	private AvroCodec codec = AvroCodec.NULL;
	private String root;
	private byte[] sync;
	private long blockCount;
	private AvroBinaryDecoder blockDecoder;

	/**
	 * Constructor.
	 *
	 * @param pipe The input.
	 * @param maxLength The maximum length of any block, string or byte sequence.  0 for the stream default.
	 * @param maxSchemaLength The maximum length of the schema JSON.
	 * @param maxElements The maximum number of elements in a block, array or map.
	 * @throws IOException Thrown by the input.
	 */
	AvroContainerReader(ParserPipe pipe, int maxLength, int maxSchemaLength, int maxElements) throws IOException {
		super(pipe);
		this.maxLength = maxLength <= 0 ? Integer.MAX_VALUE : maxLength;
		this.maxSchemaLength = maxSchemaLength <= 0 ? Integer.MAX_VALUE : maxSchemaLength;
		this.maxElements = maxElements <= 0 ? Integer.MAX_VALUE : maxElements;
		setMaxLength(maxLength);
	}

	/**
	 * Returns the schema from the header.
	 *
	 * @return The schema.
	 */
	AvroSchema schema() { return schema; }

	/**
	 * Returns the value of the <c>juneau.root</c> metadata entry.
	 *
	 * @return The value, or <jk>null</jk> if absent.
	 */
	String root() { return root; }

	/**
	 * Returns the number of data in the current block.
	 *
	 * @return The count.
	 */
	long blockCount() { return blockCount; }

	/**
	 * Returns the decoder over the current block's (decompressed) data.
	 *
	 * @return The decoder.
	 */
	AvroBinaryDecoder blockDecoder() { return blockDecoder; }

	/**
	 * Reads and validates the header.
	 *
	 * @throws IOException If the header is missing, malformed or not supported.
	 */
	void readHeader() throws IOException {
		var magic = new byte[4];
		for (var i = 0; i < 4; i++) {
			var b = read();
			if (b < 0)
				throw ioex("Not an Avro Object Container File (missing magic bytes)");
			magic[i] = (byte)b;
		}
		if (! Arrays.equals(magic, AvroContainerWriter.MAGIC))
			throw ioex("Not an Avro Object Container File (bad magic bytes)");
		var meta = new HashMap<String,byte[]>();
		var entries = 0L;
		for (;;) {
			var n = readLong();
			if (n == 0)
				break;
			if (n < 0) {
				if (n == Long.MIN_VALUE)
					throw ioex("Invalid metadata block count");
				n = -n;
				readLong();
			}
			if (n > maxElements || entries > maxElements - n)
				throw ioex("Metadata entry count exceeds maximum allowed %s", maxElements);
			entries += n;
			for (long i = 0; i < n; i++) {
				var key = new String(readBytes(maxLength, "metadata key"), UTF_8);
				var limit = eq(AvroContainerWriter.SCHEMA_KEY, key) ? maxSchemaLength : maxLength;
				meta.put(key, readBytes(limit, "metadata value"));
			}
		}
		sync = readExact(16);
		var s = meta.get(AvroContainerWriter.SCHEMA_KEY);
		if (s == null)
			throw ioex("Avro container is missing the avro.schema metadata entry");
		var c = meta.get(AvroContainerWriter.CODEC_KEY);
		if (c != null)
			codec = AvroCodec.forName(new String(c, UTF_8));
		var r = meta.get(AvroContainerWriter.ROOT_KEY);
		if (r != null) {
			root = new String(r, UTF_8);
			if (! eqa(root, "single", "list"))
				throw ioex("Invalid juneau.root metadata value '%s'", root);
		}
		schema = AvroSchema.parse(new String(s, UTF_8));
	}

	/**
	 * Reads the next block.
	 *
	 * @param itemMinBytes The minimum encoded size of one datum.
	 * @return <jk>true</jk> if a block was read, <jk>false</jk> at the end of the data.
	 * @throws IOException If the block is malformed.
	 */
	boolean nextBlock(int itemMinBytes) throws IOException {
		var first = read();
		if (first < 0)
			return false;
		var count = readLong(first);
		var size = readLong();
		if (count < 0)
			throw ioex("Invalid block count (negative): %s", count);
		if (count > maxElements)
			throw ioex("Block count %s exceeds maximum allowed %s", count, maxElements);
		var len = checkLength(size, "block");
		var data = readExact(len);
		var marker = readExact(16);
		if (! Arrays.equals(marker, sync))
			throw ioex("Sync marker mismatch");
		data = codec.decompress(data, maxLength);
		if (itemMinBytes > 0 && count > data.length / itemMinBytes)
			throw ioex("Block count %s exceeds block size %s", count, data.length);
		blockCount = count;
		blockDecoder = new AvroBinaryDecoder(data, 0, data.length, maxElements);
		return true;
	}

	private long readLong() throws IOException {
		var b = read();
		if (b < 0)
			throw ioex("Unexpected end of data");
		return readLong(b);
	}

	private long readLong(int first) throws IOException {
		long result = first & 0x7F;
		var b = first;
		var shift = 7;
		while ((b & 0x80) != 0) {
			if (shift >= 70)
				throw ioex("Varint too long");
			b = read();
			if (b < 0)
				throw ioex("Unexpected end of data");
			if (shift == 63 && (b & 0x7E) != 0)
				throw ioex("Varint out of range");
			result |= (long)(b & 0x7F) << shift;
			shift += 7;
		}
		return (result >>> 1) ^ -(result & 1);
	}

	private byte[] readBytes(int limit, String what) throws IOException {
		var len = checkLength(readLong(), limit, what);
		return readExact(len);
	}

	private byte[] readExact(int len) throws IOException {
		var out = new ByteArrayOutputStream(Math.min(len, CHUNK));
		var remaining = len;
		var chunk = new byte[Math.min(len, CHUNK)];
		while (remaining > 0) {
			var want = Math.min(remaining, chunk.length);
			var n = 0;
			while (n < want) {
				var b = read();
				if (b < 0)
					throw ioex("Unexpected end of data");
				chunk[n++] = (byte)b;
			}
			out.write(chunk, 0, want);
			remaining -= want;
		}
		return out.toByteArray();
	}
}
