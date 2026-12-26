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
import java.util.zip.*;

/**
 * Block compression codecs supported for Avro Object Container Files.
 *
 * <p>
 * Only the codecs that need nothing beyond the JDK are supported: <c>null</c> (no compression) and <c>deflate</c>
 * (raw DEFLATE, RFC 1951, with no zlib header).
 */
@SuppressWarnings({
	"java:S2093" // Deflater/Inflater are not AutoCloseable on the Java 17 baseline, so try/finally with end() is required.
})
public enum AvroCodec {

	/** No compression. */
	NULL("null"),

	/** Raw DEFLATE. */
	DEFLATE("deflate");

	private final String avroName;

	AvroCodec(String avroName) {
		this.avroName = avroName;
	}

	/**
	 * Returns the codec name as written to the <c>avro.codec</c> metadata entry.
	 *
	 * @return The codec name.
	 */
	public String getAvroName() { return avroName; }

	/**
	 * Returns the codec with the specified <c>avro.codec</c> name.
	 *
	 * @param name The codec name.
	 * @return The codec.
	 * @throws IOException If the codec is not supported.
	 */
	static AvroCodec forName(String name) throws IOException {
		for (var c : values())
			if (eq(c.avroName, name))
				return c;
		throw ioex("Unsupported Avro codec '%s'; supported: null, deflate", name);
	}

	/**
	 * Compresses a block.
	 *
	 * @param data The block data.
	 * @return The encoded block.
	 */
	byte[] compress(byte[] data) {
		if (this == NULL)
			return data;
		var d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
		try {
			d.setInput(data);
			d.finish();
			var out = new ByteArrayOutputStream(data.length / 2 + 16);
			var buf = new byte[8192];
			while (! d.finished())
				out.write(buf, 0, d.deflate(buf));
			return out.toByteArray();
		} finally {
			d.end();
		}
	}

	/**
	 * Decompresses a block.
	 *
	 * @param data The encoded block.
	 * @param max The maximum decompressed size.
	 * @return The block data.
	 * @throws IOException If the data is not valid or inflates beyond the maximum.
	 */
	byte[] decompress(byte[] data, int max) throws IOException {
		if (this == NULL)
			return data;
		var inf = new Inflater(true);
		try {
			inf.setInput(data);
			var out = new ByteArrayOutputStream(Math.min(Math.max(data.length * 2, 64), max));
			var buf = new byte[8192];
			while (! inf.finished()) {
				var n = inf.inflate(buf);
				if (n == 0 && ! inf.finished())
					throw ioex("Truncated or invalid deflate block");
				if (out.size() + (long)n > max)
					throw ioex("Decompressed block exceeds maximum allowed length %s", max);
				out.write(buf, 0, n);
			}
			return out.toByteArray();
		} catch (DataFormatException e) {
			throw ioex(e, "Invalid deflate block: %s", e.getMessage());
		} finally {
			inf.end();
		}
	}
}
