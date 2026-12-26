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
import java.util.*;

/**
 * Helpers for building Avro container bytes by hand from the specification.
 */
final class AvroVectors {

	/** A recognizable 16-byte sync marker. */
	static final byte[] SYNC = h("00 01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F");

	private AvroVectors() {}

	static byte[] h(String hex) {
		var s = hex.replace(" ", "");
		var b = new byte[s.length() / 2];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte)Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		return b;
	}

	static String hex(byte[] b) {
		var sb = new StringBuilder();
		for (var x : b)
			sb.append(String.format("%02X ", x));
		return sb.toString().trim();
	}

	static byte[] cat(byte[]... parts) {
		var o = new ByteArrayOutputStream();
		for (var p : parts)
			o.write(p, 0, p.length);
		return o.toByteArray();
	}

	static byte[] lng(long v) {
		var o = new ByteArrayOutputStream();
		new AvroBinaryEncoder(o).writeLong(v);
		return o.toByteArray();
	}

	static byte[] str(String s) {
		return bytes(s.getBytes(UTF_8));
	}

	static byte[] bytes(byte[] b) {
		return cat(lng(b.length), b);
	}

	/** Metadata map entry. */
	static byte[] entry(String k, byte[] v) {
		return cat(str(k), bytes(v));
	}

	/** Header with the given raw metadata entries. */
	static byte[] header(byte[]... entries) {
		return cat(h("4F 62 6A 01"), lng(entries.length), cat(entries), lng(0), SYNC);
	}

	static byte[] header(String schema, String root, String codec) {
		var l = new ArrayList<byte[]>();
		l.add(entry("avro.schema", schema.getBytes(UTF_8)));
		if (codec != null)
			l.add(entry("avro.codec", codec.getBytes(UTF_8)));
		if (root != null)
			l.add(entry("juneau.root", root.getBytes(UTF_8)));
		return header(l.toArray(new byte[0][]));
	}

	static byte[] block(long count, byte[] data) {
		return cat(lng(count), lng(data.length), data, SYNC);
	}

	/** A complete null-codec container with one block. */
	static byte[] container(String schema, String root, long count, byte[] data) {
		return cat(header(schema, root, null), block(count, data));
	}

	/** Returns the schema JSON from a container's header. */
	static String schemaOf(byte[] out) {
		var d = new AvroBinaryDecoder(out, 4, out.length - 4, 1000);
		try {
			var n = d.readLong();
			for (var i = 0; i < n; i++) {
				var k = d.readString();
				var v = d.readBytes();
				if (k.equals("avro.schema"))
					return new String(v, UTF_8);
			}
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return null;
	}

	/** Returns everything after the header (blocks including sync markers). */
	static byte[] blocksOf(byte[] out) {
		var d = new AvroBinaryDecoder(out, 4, out.length - 4, 1000);
		try {
			var n = d.readLong();
			for (var i = 0; i < n; i++) {
				d.readString();
				d.readBytes();
			}
			d.readLong();
			d.readFixed(16);
			return d.readFixed(d.remaining());
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Serializer with a fixed sync marker. */
	static AvroSerializer fixed() {
		return AvroSerializer.create().syncMarker(SYNC).build();
	}

	/** Serializer with a fixed sync marker, adding the specified customization. */
	static AvroSerializer fixed(java.util.function.UnaryOperator<AvroSerializer.Builder> f) {
		return f.apply(AvroSerializer.create().syncMarker(SYNC)).build();
	}
}
