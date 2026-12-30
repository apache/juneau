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

import static org.apache.juneau.marshall.annotated.TraceAsserts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.bson.BsonOutputStream;
import org.apache.juneau.marshall.marshaller.Bson;
import org.junit.jupiter.api.*;

class BsonAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
	}

	public static class Outer {
		public String title = "t";
		public Bean owner = new Bean();
		public List<Bean> members = new ArrayList<>(List.of(new Bean()));
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	private static int le4(byte[] b, int at) {
		return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8) | ((b[at + 2] & 0xFF) << 16) | ((b[at + 3] & 0xFF) << 24);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = Bson.annotate(new Bean());
		assertEquals("bson", ab.format());
		assertEquals("1C0000001061676500" + "1E000000" + "026E616D6500" + "04000000426F6200" + "00", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  1C 000000             document length 28",
			"0004    10 61676500         int32 \"age\"          field name",
			"0009    1E 000000           int32 30             age",
			"000D    02 6E616D6500       string \"name\"        field name",
			"0013    04 000000426F6200   string(3) \"Bob\"      name",
			"001B    00                  terminator",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		assertEquals(String.join("\n",
			"00000000  1C 00 00 00 10 61 67 65  00 1E 00 00 00 02 6E 61  |.....age......na|",
			"00000010  6D 65 00 04 00 00 00 42  6F 62 00 00              |me.....Bob..|",
			""), Bson.annotate(new Bean()).toHexDump());
	}

	@Test
	void a03_lengths_are_back_filled() throws Exception {
		var ab = Bson.annotate(new Outer());
		assertTiles(ab);
		var lengths = ab.segments().stream().filter(s -> s.kind() == BinaryKind.LENGTH).toList();
		// Root, members (array), the one member and owner (properties are sorted).
		assertEquals(4, lengths.size());
		var bytes = ab.bytes();
		var segs = ab.segments();
		for (var l : lengths) {
			var size = le4(bytes, (int)l.offset());
			assertEquals(String.valueOf(size), l.value());
			assertEquals(4, l.length());
			// The document ends with its terminator at offset + size - 1, reported as a PADDING segment at the same depth as its elements.
			var term = segs.stream().filter(s -> s.kind() == BinaryKind.PADDING && s.offset() == l.offset() + size - 1).findFirst().orElseThrow();
			assertEquals(l.depth() + 1, term.depth());
			assertEquals(0, bytes[(int)term.offset()]);
		}
		assertEquals("document length", lengths.get(0).detail());
		assertEquals("array length", lengths.get(1).detail());
		assertEquals("document length", lengths.get(2).detail());
		assertEquals(BinaryWalkers.bson(bytes), BinaryWalkers.of(ab));
	}

	@Test
	void a04_nested_documents_and_arrays() throws Exception {
		var ab = Bson.annotate(new Outer());
		var s = ab.segments();
		assertEquals(BinaryRole.ROOT, s.get(0).role());
		assertEquals(0, s.get(0).depth());
		// owner header and length.
		var ownerHeader = s.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "owner".equals(x.label())).findFirst().orElseThrow();
		assertEquals(BinaryRole.FIELD_NAME, ownerHeader.role());
		var ownerLength = s.get(s.indexOf(ownerHeader) + 1);
		assertEquals(BinaryKind.LENGTH, ownerLength.kind());
		assertEquals(BinaryRole.VALUE, ownerLength.role());
		assertEquals("owner", ownerLength.label());
		assertEquals(ownerHeader.depth(), ownerLength.depth());
		// First element of the members array is labeled by index at both header and length.
		var elem = s.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "[0]".equals(x.label())).findFirst().orElseThrow();
		assertEquals(BinaryRole.ELEMENT, elem.role());
		assertEquals(2, elem.depth());
		assertEquals(BinaryWalkers.bson(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a05_every_element_type() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("str", "h\u00e9llo");
		m.put("i32", 7);
		m.put("i64", 5_000_000_000L);
		m.put("dbl", 1.5d);
		m.put("flt", 2.5f);
		m.put("bool", true);
		m.put("bin", new byte[] {1, 2, (byte)0xFF});
		m.put("nul", null);
		m.put("dec", new BigDecimal("12.50"));
		m.put("date", new Date(1_000_000L));
		m.put("list", List.of(1, "a"));
		m.put("map", Map.of("k", false));
		var ab = Bson.annotate(m);
		assertTiles(ab);
		assertArrayEquals(Bson.of(m), ab.bytes());
		assertEquals(BinaryWalkers.bson(ab.bytes()), BinaryWalkers.of(ab));
		var byLabel = new HashMap<String,BinarySegment>();
		for (var s : ab.segments())
			if (s.role() == BinaryRole.VALUE && s.kind() != BinaryKind.LENGTH)
				byLabel.put(s.label(), s);
		assertEquals(BinaryKind.STRING, byLabel.get("str").kind());
		assertEquals("string(6)", byLabel.get("str").detail());
		assertEquals("\"h\u00e9llo\"", byLabel.get("str").value());
		assertEquals("int32", byLabel.get("i32").detail());
		assertEquals("7", byLabel.get("i32").value());
		assertEquals("int64", byLabel.get("i64").detail());
		assertEquals("double", byLabel.get("dbl").detail());
		assertEquals("double", byLabel.get("flt").detail());
		assertEquals(BinaryKind.BOOLEAN, byLabel.get("bool").kind());
		assertEquals(BinaryKind.BINARY, byLabel.get("bin").kind());
		assertEquals("0102FF", byLabel.get("bin").value());
		assertEquals(5 + 3, byLabel.get("bin").length());
		assertFalse(byLabel.containsKey("nul"));
		assertEquals(BinaryKind.FLOAT, byLabel.get("dec").kind());
		assertEquals(16, byLabel.get("dec").length());
		assertEquals("decimal128", byLabel.get("dec").detail());
		assertEquals("datetime", byLabel.get("date").detail());
		assertEquals("1000000", byLabel.get("date").value());
		// A null element is a header only.
		var nul = ab.segments().stream().filter(x -> "nul".equals(x.label())).toList();
		assertEquals(1, nul.size());
		assertEquals(BinaryKind.FIELD_HEADER, nul.get(0).kind());
		assertEquals(BinaryRole.MAP_KEY, nul.get(0).role());
	}

	@Test
	void a06_dates_as_strings_and_duration() throws Exception {
		var m = Bson.create().build();
		var o = new LinkedHashMap<String,Object>();
		o.put("d", Duration.ofSeconds(5));
		var ab = m.writeAnnotated(o);
		assertTiles(ab);
		assertArrayEquals(m.write(o), ab.bytes());
		assertEquals(BinaryWalkers.bson(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a07_root_scalar_is_wrapped() throws Exception {
		var ab = Bson.annotate("x");
		assertTiles(ab);
		var s = ab.segments();
		assertEquals("value", s.get(1).label());
		assertEquals(BinaryRole.FIELD_NAME, s.get(1).role());
		assertEquals(BinaryRole.VALUE, s.get(2).role());
		assertEquals("\"x\"", s.get(2).value());
	}

	@Test
	void a08_empty_documents() throws Exception {
		var ab = Bson.annotate(Map.of());
		assertEquals("0500000000", hex(ab.bytes()));
		assertEquals(2, ab.segments().size());
		assertEquals(BinaryKind.LENGTH, ab.segments().get(0).kind());
		assertEquals(BinaryKind.PADDING, ab.segments().get(1).kind());
		var nested = Bson.annotate(Map.of("a", List.of(), "b", Map.of()));
		assertTiles(nested);
		assertEquals(BinaryWalkers.bson(nested.bytes()), BinaryWalkers.of(nested));
	}

	@Test
	void a09_deep_nesting_offsets_increase() throws Exception {
		Object o = "leaf";
		for (var i = 0; i < 20; i++)
			o = Map.of("n", List.of(o));
		var ab = Bson.annotate(o);
		assertTiles(ab);
		assertEquals(BinaryWalkers.bson(ab.bytes()), BinaryWalkers.of(ab));
		assertArrayEquals(Bson.of(o), ab.bytes());
	}

	@Test
	void a10_round_trip_unchanged() throws Exception {
		var o = new Outer();
		var ab = Bson.annotate(o);
		assertArrayEquals(Bson.of(o), ab.bytes());
		var back = Bson.to(ab.bytes(), Outer.class);
		assertEquals("Bob", back.owner.name);
		assertEquals(30, back.members.get(0).age);
	}

	@Test
	void a11_stream_without_tracer_is_unchanged() throws Exception {
		var baos = new ByteArrayOutputStream();
		var out = new BsonOutputStream(baos);
		out.startDocument();
		out.writeElement(0x10, "a");
		out.writeInt32(1);
		out.writeDocumentTo(out);
		assertEquals("0C0000001061000100000000", hex(baos.toByteArray()));
	}
}
