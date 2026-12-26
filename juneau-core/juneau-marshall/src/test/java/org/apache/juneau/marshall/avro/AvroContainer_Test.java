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

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.marshall.avro.AvroVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.zip.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Container-level tests (header, blocks, codecs, sync markers) using hand-built bytes.
 */
class AvroContainer_Test extends TestBase {

	private static Object parse(byte[] b) throws Exception {
		return AvroParser.DEFAULT.read(b, Object.class);
	}

	private static void fails(String msg, byte[] b) {
		assertThrowsWithMessage(IOException.class, msg, () -> parse(b));
	}

	@Test void a01_headerBytesForRootInt() throws Exception {
		var w = new ByteArrayOutputStream();
		var c = new AvroContainerWriter(w, AvroCodec.NULL, SYNC, 1000);
		c.writeHeader("\"int\"", "single");
		c.encoder().writeInt(5);
		c.endDatum();
		c.flush();
		c.flush();
		assertEquals(
			"4F 62 6A 01 04 16 61 76 72 6F 2E 73 63 68 65 6D 61 0A 22 69 6E 74 22 16 6A 75 6E 65 61 75 2E 72 6F 6F 74 0C 73 69 6E 67 6C 65 00 "
			+ hex(SYNC) + " 02 02 0A " + hex(SYNC),
			hex(w.toByteArray()));
		assertEquals(5, parse(w.toByteArray()));
	}

	@Test void a02_deflateCodecWritesAndReads() throws Exception {
		var w = new ByteArrayOutputStream();
		var c = new AvroContainerWriter(w, AvroCodec.DEFLATE, SYNC, 20);
		c.writeHeader("\"long\"", "list");
		for (var i = 0; i < 30; i++) {
			c.encoder().writeLong(i * 1000L);
			c.endDatum();
		}
		c.flush();
		var out = w.toByteArray();
		assertTrue(new String(out, java.nio.charset.StandardCharsets.ISO_8859_1).contains("avro.codec"));
		var l = (List<?>)AvroParser.DEFAULT.read(out, Object.class);
		assertEquals(30, l.size());
		assertEquals(29000L, l.get(29));
	}

	@Test void a03_handBuiltDeflateBlock() throws Exception {
		var raw = cat(lng(1), lng(2), lng(3));
		var d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
		d.setInput(raw);
		d.finish();
		var buf = new byte[100];
		var n = d.deflate(buf);
		d.end();
		var comp = Arrays.copyOf(buf, n);
		var data = cat(header("\"int\"", "list", "deflate"), block(3, comp));
		assertEquals(List.of(1, 2, 3), parse(data));
	}

	@Test void a04_rootDefaultsFromTargetType() throws Exception {
		var noRoot = cat(header("\"int\"", null, null), block(2, cat(lng(1), lng(2))));
		assertEquals(List.of(1, 2), AvroParser.DEFAULT.read(noRoot, List.class));
		assertEquals(2, AvroParser.DEFAULT.read(noRoot, int[].class).length);
		var one = cat(header("\"int\"", null, null), block(1, lng(7)));
		assertEquals(7, AvroParser.DEFAULT.read(one, Integer.class));
		assertEquals(7, AvroParser.DEFAULT.read(one, Object.class));
	}

	@Test void a05_multipleBlocksAndEmptyBlock() throws Exception {
		var data = cat(header("\"int\"", "list", null), block(1, lng(1)), block(0, new byte[0]), block(2, cat(lng(2), lng(3))));
		assertEquals(List.of(1, 2, 3), parse(data));
	}

	@Test void a06_nullSchemaListWithManyElements() throws Exception {
		var data = cat(header("\"null\"", "list", null), block(5, new byte[0]));
		assertEquals(5, ((List<?>)parse(data)).size());
		var p = AvroParser.create().maxElements(3).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> p.read(data, Object.class));
		var two = cat(header("\"null\"", "list", null), block(2, new byte[0]), block(2, new byte[0]));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> p.read(two, Object.class));
	}

	@Test void b01_magic() {
		fails("missing magic", new byte[0]);
		fails("missing magic", h("4F 62 6A"));
		fails("bad magic", h("4F 62 6A 02 00"));
	}

	@Test void b02_headerTruncatedAtEveryPrefix() {
		var full = container("\"int\"", "single", 1, lng(5));
		for (var i = 0; i < full.length; i++) {
			var prefix = Arrays.copyOf(full, i);
			assertThrows(IOException.class, () -> parse(prefix), "prefix " + prefix.length);
		}
	}

	@Test void b03_metadata() throws Exception {
		fails("missing the avro.schema", cat(header(entry("x", h("01"))), block(1, lng(1))));
		fails("Unsupported Avro codec", cat(header("\"int\"", null, "snappy"), block(1, lng(1))));
		fails("Invalid juneau.root", cat(header("\"int\"", "weird", null), block(1, lng(1))));
		fails("Invalid Avro schema JSON", cat(header("{not json", null, null), block(1, lng(1))));
		fails("Undefined Avro schema name", cat(header("\"nothing\"", null, null), block(1, lng(1))));
		// non-UTF-8 schema bytes
		fails("", cat(header(entry("avro.schema", h("22 C3 28 22"))), block(1, lng(1))));
		// null codec name accepted explicitly
		assertEquals(-1, parse(cat(header("\"int\"", null, "null"), block(1, lng(-1)))));
	}

	@Test void b04_metadataMapBlocks() throws Exception {
		// negative block count carries a byte size
		var entries = cat(entry("avro.schema", "\"int\"".getBytes()), entry("juneau.root", "single".getBytes()));
		var hdr = cat(h("4F 62 6A 01"), lng(-2), lng(entries.length), entries, lng(0), SYNC);
		assertEquals(-1, parse(cat(hdr, block(1, lng(-1)))));
		// entries split over two blocks
		var two = cat(h("4F 62 6A 01"), lng(1), entry("avro.schema", "\"int\"".getBytes()), lng(1), entry("x", h("00")), lng(0), SYNC);
		assertEquals(3, parse(cat(two, block(1, lng(3)))));
	}

	@Test void b05_metadataLimits() {
		var many = new ArrayList<byte[]>();
		many.add(entry("avro.schema", "\"int\"".getBytes()));
		for (var i = 0; i < 20; i++)
			many.add(entry("k" + i, h("00")));
		var data = cat(header(many.toArray(new byte[0][])), block(1, lng(1)));
		var p = AvroParser.create().maxElements(10).build();
		assertThrowsWithMessage(IOException.class, "Metadata entry count", () -> p.read(data, Object.class));
		var p2 = AvroParser.create().maxLength(8).build();
		var longKey = cat(header(entry("avro.schema", "\"int\"".getBytes()), entry("k".repeat(20), h("00"))), block(1, lng(1)));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> p2.read(longKey, Object.class));
		var longValue = cat(header(entry("avro.schema", "\"int\"".getBytes()), entry("k", new byte[20])), block(1, lng(1)));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> p2.read(longValue, Object.class));
		var p3 = AvroParser.create().maxSchemaLength(3).build();
		var bigSchema = cat(header("\"int\"", null, null), block(1, lng(1)));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> p3.read(bigSchema, Object.class));
	}

	@Test void b06_blockFailures() {
		var hdr = header("\"int\"", "single", null);
		fails("Sync marker mismatch", cat(hdr, lng(1), lng(1), lng(1), new byte[16]));
		fails("Invalid block count", cat(hdr, lng(-1), lng(1), lng(1), SYNC));
		fails("exceeds maximum", cat(hdr, lng(5_000_000), lng(1), lng(1), SYNC));
		fails("Invalid block length", cat(hdr, lng(1), lng(-1)));
		fails("exceeds", cat(hdr, lng(1), lng(1_000_000_000)));
		fails("Unexpected end", cat(hdr, lng(1), lng(5), h("02")));
		fails("Unexpected end", cat(hdr, h("80")));
		fails("Unexpected end", cat(hdr, lng(1)));
		fails("exceeds block size", cat(hdr, lng(100), lng(1), lng(1), SYNC));
		fails("Varint too long", cat(hdr, h("80 80 80 80 80 80 80 80 80 80 80 01")));
		fails("Varint out of range", cat(hdr, h("FF FF FF FF FF FF FF FF FF 7F")));
		fails("no data", hdr);
		fails("Expected one datum", cat(hdr, block(2, cat(lng(1), lng(2)))));
		fails("Block size mismatch", cat(hdr, block(1, cat(lng(1), lng(2)))));
		fails("additional data", cat(hdr, block(1, lng(1)), block(1, lng(2))));
		fails("Block size mismatch", cat(hdr, block(0, lng(1)), block(1, lng(1))));
	}

	@Test void b07_listBlockMismatch() {
		var hdr = header("\"int\"", "list", null);
		fails("Block size mismatch", cat(hdr, block(1, cat(lng(1), lng(2)))));
		fails("Block size mismatch", cat(hdr, block(0, lng(1))));
	}

	@Test void b08_deflateFailures() {
		var hdr = header("\"int\"", "list", "deflate");
		fails("deflate", cat(hdr, block(1, h("FF FF FF FF"))));
		fails("deflate", cat(hdr, block(1, new byte[0])));
		var d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
		d.setInput(new byte[100000]);
		d.finish();
		var buf = new byte[2000];
		var n = d.deflate(buf);
		d.end();
		var comp = Arrays.copyOf(buf, n);
		var p = AvroParser.create().maxLength(1000).build();
		var data = cat(hdr, block(1, comp));
		assertThrowsWithMessage(IOException.class, "Decompressed block exceeds", () -> p.read(data, Object.class));
		// truncated stream
		var trunc = Arrays.copyOf(comp, Math.max(1, comp.length / 2));
		fails("deflate", cat(hdr, block(1, trunc)));
	}

	@Test void b09_declaredSizeBeyondInputFailsCleanly() {
		var hdr = header("\"int\"", "single", null);
		// declares a 1 GiB block but only a few bytes follow: must fail on end of data, not allocate
		var p = AvroParser.create().maxLength(2_000_000_000).build();
		var data = cat(hdr, lng(1), lng(1L << 30), h("02"));
		assertThrowsWithMessage(IOException.class, "Unexpected end", () -> p.read(data, Object.class));
		fails("exceeds maximum", data);
	}

	@Test void c01_codecApi() throws Exception {
		assertEquals("deflate", AvroCodec.DEFLATE.getAvroName());
		assertEquals("null", AvroCodec.NULL.getAvroName());
		assertSame(AvroCodec.NULL, AvroCodec.forName("null"));
		assertSame(AvroCodec.DEFLATE, AvroCodec.forName("deflate"));
		assertThrows(IOException.class, () -> AvroCodec.forName("bzip2"));
		var data = "hello hello hello hello".getBytes();
		assertArrayEquals(data, AvroCodec.NULL.compress(data));
		assertArrayEquals(data, AvroCodec.NULL.decompress(data, 10));
		assertArrayEquals(data, AvroCodec.DEFLATE.decompress(AvroCodec.DEFLATE.compress(data), 1000));
		assertThrows(IOException.class, () -> AvroCodec.DEFLATE.decompress(AvroCodec.DEFLATE.compress(data), 5));
	}
}
