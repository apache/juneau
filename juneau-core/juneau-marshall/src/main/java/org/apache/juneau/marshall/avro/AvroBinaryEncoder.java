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

import java.io.*;
import java.nio.charset.*;

/**
 * Avro binary datum writer.
 *
 * <p>
 * Implements the primitive encodings of the Avro binary encoding: zig-zag variable-length integers, little-endian
 * floating point, length-prefixed bytes and strings, and the block framing used for arrays and maps.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is not intended for external use.
 * </ul>
 */
final class AvroBinaryEncoder {

	private final ByteArrayOutputStream out;

	/**
	 * Constructor.
	 *
	 * @param out The stream to write to.
	 */
	AvroBinaryEncoder(ByteArrayOutputStream out) {
		this.out = out;
	}

	/**
	 * Writes an Avro long (zig-zag, variable length).
	 *
	 * @param v The value.
	 */
	void writeLong(long v) {
		var z = (v << 1) ^ (v >> 63);
		while ((z & ~0x7FL) != 0) {
			out.write((int)((z & 0x7F) | 0x80));
			z >>>= 7;
		}
		out.write((int)z);
	}

	/**
	 * Writes an Avro int.
	 *
	 * @param v The value.
	 */
	void writeInt(int v) {
		writeLong(v);
	}

	/**
	 * Writes an Avro boolean.
	 *
	 * @param b The value.
	 */
	void writeBoolean(boolean b) {
		out.write(b ? 1 : 0);
	}

	/**
	 * Writes an Avro float (4 bytes, little-endian).
	 *
	 * @param f The value.
	 */
	void writeFloat(float f) {
		var bits = Float.floatToRawIntBits(f);
		for (var i = 0; i < 4; i++)
			out.write((bits >>> (8 * i)) & 0xFF);
	}

	/**
	 * Writes an Avro double (8 bytes, little-endian).
	 *
	 * @param d The value.
	 */
	void writeDouble(double d) {
		var bits = Double.doubleToRawLongBits(d);
		for (var i = 0; i < 8; i++)
			out.write((int)((bits >>> (8 * i)) & 0xFF));
	}

	/**
	 * Writes Avro bytes (length followed by the data).
	 *
	 * @param b The value.
	 */
	void writeBytes(byte[] b) {
		writeLong(b.length);
		out.write(b, 0, b.length);
	}

	/**
	 * Writes raw bytes with no length prefix (Avro fixed).
	 *
	 * @param b The value.
	 */
	void writeFixed(byte[] b) {
		out.write(b, 0, b.length);
	}

	/**
	 * Writes an Avro string (UTF-8 length followed by the data).
	 *
	 * @param s The value.
	 */
	void writeString(String s) {
		writeBytes(s.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Writes the header of a single-block array or map.
	 *
	 * <p>
	 * Callers write the items next, then call {@link #endBlocks()}.
	 * A zero count writes nothing, so that the terminator written by {@link #endBlocks()} ends the empty collection.
	 *
	 * @param count The number of items in the block.
	 */
	void startBlock(long count) {
		if (count > 0)
			writeLong(count);
	}

	/**
	 * Writes the zero-count terminator of an array or map.
	 */
	void endBlocks() {
		out.write(0);
	}
}
