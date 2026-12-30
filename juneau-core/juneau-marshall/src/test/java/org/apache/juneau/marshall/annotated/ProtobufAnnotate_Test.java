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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.Protobuf;
import org.junit.jupiter.api.*;

class ProtobufAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
		public Bean() {}
		public Bean(String name, int age) {
			this.name = name;
			this.age = age;
		}
	}

	public static class Wrapper {
		public Sparse inner = new Sparse();
	}

	public static class Sparse {
		public String name;
		public Integer age;
	}

	/** Field numbers follow alphabetical property order: age=1, name=2. */
	public static class Outer {
		public long big = 5_000_000_000L;
		public Map<String,Integer> counts = new LinkedHashMap<>();
		public byte[] data = {1, 2, (byte)0xFF};
		public boolean flag = true;
		public List<Bean> members = new ArrayList<>();
		public List<Integer> nums = new ArrayList<>();
		public Bean owner = new Bean();
		public double ratio = 1.5;
		public float small = 2.5f;
		public List<String> tags = new ArrayList<>();
		public String title = "t";
		public String missing;
	}

	/** Shapes of the length-delimited and special fields of {@link Outer}. */
	static final Map<String,String> OUTER_SHAPES = Map.ofEntries(
		Map.entry("2", "msg"), Map.entry("2/2", "INTEGER"),
		Map.entry("3", "bytes"), Map.entry("4", "BOOLEAN"),
		Map.entry("5", "msg"), Map.entry("7", "packed:v:INTEGER"),
		Map.entry("8", "msg"));

	static Outer outer() {
		var o = new Outer();
		o.counts.put("a", 1);
		o.counts.put("b", 300);
		o.members.add(new Bean("x", 1));
		o.members.add(new Bean("y", -1));
		o.nums.addAll(List.of(1, 2, 300, 70000));
		o.tags.addAll(List.of("p", "q"));
		return o;
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = Protobuf.annotate(new Bean());
		assertEquals("protobuf", ab.format());
		assertEquals("081E1203426F62", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  08        field 1, varint   field name",
			"0001  1E        int32 30          age",
			"0002  12        field 2, len      field name",
			"0003  03        string length 3   name",
			"0004  42 6F62   string(3) \"Bob\"   name",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		assertEquals(String.join("\n",
			"00000000  08 1E 12 03 42 6F 62                              |....Bob|",
			""), Protobuf.annotate(new Bean()).toHexDump());
	}

	@Test
	void a03_empty_bean_has_no_segments() throws Exception {
		var empty = new Sparse();
		var ab = Protobuf.annotate(empty);
		assertTiles(ab);
		assertEquals(0, ab.bytes().length);
		assertTrue(ab.segments().isEmpty());
		// An empty message in a field is a tag and a zero length with no body.
		var ab2 = Protobuf.annotate(new Wrapper());
		assertTiles(ab2);
		assertEquals("0A00", hex(ab2.bytes()));
		assertEquals(2, ab2.segments().size());
		assertEquals(BinaryKind.LENGTH, ab2.segments().get(1).kind());
		assertEquals("0", ab2.segments().get(1).value());
	}

	@Test
	void a04_nested_message_length_is_its_own_segment() throws Exception {
		var ab = Protobuf.annotate(outer());
		assertTiles(ab);
		var segs = ab.segments();
		var ownerHeader = segs.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "owner".equals(x.label())).findFirst().orElseThrow();
		assertEquals("field 8, len", ownerHeader.detail());
		assertEquals(BinaryRole.FIELD_NAME, ownerHeader.role());
		var length = segs.get(segs.indexOf(ownerHeader) + 1);
		assertEquals(BinaryKind.LENGTH, length.kind());
		assertEquals("message length", length.detail());
		assertEquals(BinaryRole.VALUE, length.role());
		assertEquals("owner", length.label());
		assertEquals(ownerHeader.depth(), length.depth());
		// The body is one level deeper and spans exactly the declared length.
		var size = Integer.parseInt(length.value());
		var body = segs.stream().filter(x -> x.offset() >= length.end() && x.offset() < length.end() + size).toList();
		assertFalse(body.isEmpty());
		for (var x : body)
			assertEquals(ownerHeader.depth() + 1, x.depth());
		assertEquals(length.end() + size, body.get(body.size() - 1).end());
		assertEquals(BinaryWalkers.protobuf(ab.bytes(), OUTER_SHAPES), BinaryWalkers.of(ab));
	}

	@Test
	void a05_scalar_values() throws Exception {
		var ab = Protobuf.annotate(outer());
		var byLabel = new HashMap<String,BinarySegment>();
		for (var s : ab.segments())
			if (s.role() == BinaryRole.VALUE && s.kind() != BinaryKind.LENGTH && s.depth() == 0)
				byLabel.put(s.label(), s);
		var big = byLabel.get("big");
		assertEquals(BinaryKind.INTEGER, big.kind());
		assertEquals("int64", big.detail());
		assertEquals("5000000000", big.value());
		assertEquals(BinaryKind.BOOLEAN, byLabel.get("flag").kind());
		assertEquals("true", byLabel.get("flag").value());
		assertEquals(BinaryKind.FLOAT, byLabel.get("ratio").kind());
		assertEquals("double", byLabel.get("ratio").detail());
		assertEquals(8, byLabel.get("ratio").length());
		assertEquals("float", byLabel.get("small").detail());
		assertEquals(4, byLabel.get("small").length());
		assertEquals(BinaryKind.BINARY, byLabel.get("data").kind());
		assertEquals("0102FF", byLabel.get("data").value());
		assertEquals(BinaryKind.STRING, byLabel.get("title").kind());
		assertEquals("\"t\"", byLabel.get("title").value());
		assertFalse(byLabel.containsKey("missing"));
	}

	@Test
	void a06_packed_repeated() throws Exception {
		var ab = Protobuf.annotate(outer());
		var segs = ab.segments();
		var header = segs.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "nums".equals(x.label())).findFirst().orElseThrow();
		var length = segs.get(segs.indexOf(header) + 1);
		assertEquals("packed length", length.detail());
		assertEquals("7", length.value());  // 1 + 1 + 2 + 3 varint bytes.
		var elems = segs.subList(segs.indexOf(length) + 1, segs.indexOf(length) + 5);
		assertEquals(List.of(1, 1, 2, 3), elems.stream().map(BinarySegment::length).toList());
		for (var i = 0; i < 4; i++) {
			assertEquals(BinaryRole.ELEMENT, elems.get(i).role());
			assertEquals("[" + i + "]", elems.get(i).label());
			assertEquals(header.depth() + 1, elems.get(i).depth());
		}
		assertEquals("70000", elems.get(3).value());
	}

	@Test
	void a07_tagged_repeated_and_maps() throws Exception {
		var ab = Protobuf.annotate(outer());
		var segs = ab.segments();
		var tags = segs.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "tags".equals(x.label())).toList();
		assertEquals(2, tags.size());
		var q = segs.get(segs.indexOf(tags.get(1)) + 2);
		assertEquals(BinaryKind.STRING, q.kind());
		assertEquals(BinaryRole.ELEMENT, q.role());
		assertEquals("[1]", q.label());
		var members = segs.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "members".equals(x.label())).toList();
		assertEquals(2, members.size());
		var entries = segs.stream().filter(x -> x.kind() == BinaryKind.FIELD_HEADER && "counts".equals(x.label())).toList();
		assertEquals(2, entries.size());
		var keyHeader = segs.get(segs.indexOf(entries.get(1)) + 2);
		assertEquals(BinaryRole.MAP_KEY, keyHeader.role());
		assertEquals("b", keyHeader.label());
		var valueHeader = segs.get(segs.indexOf(entries.get(1)) + 5);
		assertEquals(BinaryRole.VALUE, valueHeader.role());
		assertEquals("b", valueHeader.label());
		assertEquals(BinaryWalkers.protobuf(ab.bytes(), OUTER_SHAPES), BinaryWalkers.of(ab));
	}

	@Test
	void a08_long_strings_have_multi_byte_length_varints() throws Exception {
		for (var n : new int[] {127, 128, 300, 16383, 16384}) {
			var b = new Bean("x".repeat(n), 1);
			var ab = Protobuf.annotate(b);
			assertTiles(ab);
			var length = ab.segments().stream().filter(x -> x.kind() == BinaryKind.LENGTH).findFirst().orElseThrow();
			assertEquals(n < 128 ? 1 : n < 16384 ? 2 : 3, length.length());
			assertEquals(String.valueOf(n), length.value());
			var str = ab.segments().get(ab.segments().indexOf(length) + 1);
			assertEquals(n, str.length());
			assertEquals(BinaryTracer.MAX_VALUE_LENGTH, str.value().length());
			assertEquals(BinaryWalkers.protobuf(ab.bytes(), Map.of()), BinaryWalkers.of(ab));
		}
	}

	@Test
	void a09_empty_string_and_bytes_have_a_length_only() throws Exception {
		var o = outer();
		o.title = "";
		o.data = new byte[0];
		var ab = Protobuf.annotate(o);
		assertTiles(ab);
		assertArrayEquals(Protobuf.of(o), ab.bytes());
		assertEquals(BinaryWalkers.protobuf(ab.bytes(), OUTER_SHAPES), BinaryWalkers.of(ab));
	}

	@Test
	void a10_round_trip_is_unchanged() throws Exception {
		var o = outer();
		var ab = Protobuf.annotate(o);
		var back = Protobuf.to(ab.bytes(), Outer.class);
		assertArrayEquals(ab.bytes(), Protobuf.of(back));
	}

	@Test
	void a11_instance_form() throws Exception {
		var o = outer();
		assertEquals(Protobuf.annotate(o).toText(), Protobuf.DEFAULT.writeAnnotated(o).toText());
		assertEquals(Protobuf.annotate(o).toText(), Protobuf.DEFAULT.annotate(o).toText());
	}
}
