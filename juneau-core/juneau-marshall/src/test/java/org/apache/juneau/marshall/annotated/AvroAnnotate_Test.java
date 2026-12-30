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
import org.apache.juneau.marshall.avro.AvroCodec;
import org.apache.juneau.marshall.avro.AvroParser;
import org.apache.juneau.marshall.avro.AvroSerializer;
import org.apache.juneau.marshall.avro.AvroTraceSupport;
import org.apache.juneau.marshall.marshaller.Avro;
import org.junit.jupiter.api.*;

class AvroAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
		public Bean() {}
		public Bean(String name, int age) {
			this.name = name;
			this.age = age;
		}
	}

	public enum Color { RED, GREEN, BLUE }

	public static class Outer {
		public long big = 5_000_000_000L;
		public Map<String,Integer> counts = new TreeMap<>();
		public List<Bean> members = new ArrayList<>();
		public List<Integer> nums = new ArrayList<>();
		public Bean owner = new Bean();
		public double ratio = 1.5;
		public List<String> tags = new ArrayList<>();
		public String title = "t";
		public String missing;
		public Color color = Color.GREEN;
		public boolean flag = true;
		public byte[] data = {1, 2, (byte)0xFF};
	}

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

	static AvroSerializer ser() {
		return AvroTraceSupport.serializer(AvroCodec.NULL, 65536);
	}

	private static byte[] plain(AvroSerializer s, Object o) throws Exception {
		return (byte[])s.write(o);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = ser().annotate(new Bean());
		assertEquals("avro", ab.format());
		var expected = String.join("\n",
			"0000  4F 626A01                        magic 4F626A01",
			"0004  04                               map block(2)                                                                  metadata",
			"0005    16                             string length 11                                                              map key",
			"0006    61 76726F2E736368656D61        string(11) \"avro.schema\"                                                      map key",
			"0011    E8 02                          bytes length 180                                                              avro.schema",
			"0013    7B 2274797065223A227265636F…   bytes(180) \"{\\\"type\\\":\\\"record\\\",\\\"name\\\":\\\"AvroAnnotate_Test_Bean\\\",\\\"nam…   avro.schema",
			"00C7    16                             string length 11                                                              map key",
			"00C8    6A 756E6561752E726F6F74        string(11) \"juneau.root\"                                                      map key",
			"00D3    0C                             bytes length 6                                                                juneau.root",
			"00D4    73 696E676C65                  bytes(6) \"single\"                                                             juneau.root",
			"00DA  00                               block end",
			"00DB  00 0102030405060708090A0B0C…     sync marker 000102030405060708090A0B0C0D0E0F",
			"00EB  02                               block object count 1",
			"00EC  0C                               block size 6",
			"00ED    3C                             int 30                                                                        age",
			"00EE    02                             union branch 1: string 1                                                      name",
			"00EF    06                             string length 3                                                               name",
			"00F0    42 6F62                        string(3) \"Bob\"                                                               name",
			"00F3  00 0102030405060708090A0B0C…     sync marker 000102030405060708090A0B0C0D0E0F",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		var expected = String.join("\n",
			"00000000  4F 62 6A 01 04 16 61 76  72 6F 2E 73 63 68 65 6D  |Obj...avro.schem|",
			"00000010  61 E8 02 7B 22 74 79 70  65 22 3A 22 72 65 63 6F  |a..{\"type\":\"reco|",
			"00000020  72 64 22 2C 22 6E 61 6D  65 22 3A 22 41 76 72 6F  |rd\",\"name\":\"Avro|",
			"00000030  41 6E 6E 6F 74 61 74 65  5F 54 65 73 74 5F 42 65  |Annotate_Test_Be|",
			"00000040  61 6E 22 2C 22 6E 61 6D  65 73 70 61 63 65 22 3A  |an\",\"namespace\":|",
			"00000050  22 6F 72 67 2E 61 70 61  63 68 65 2E 6A 75 6E 65  |\"org.apache.june|",
			"00000060  61 75 2E 6D 61 72 73 68  61 6C 6C 2E 61 6E 6E 6F  |au.marshall.anno|",
			"00000070  74 61 74 65 64 22 2C 22  66 69 65 6C 64 73 22 3A  |tated\",\"fields\":|",
			"00000080  5B 7B 22 6E 61 6D 65 22  3A 22 61 67 65 22 2C 22  |[{\"name\":\"age\",\"|",
			"00000090  74 79 70 65 22 3A 22 69  6E 74 22 7D 2C 7B 22 6E  |type\":\"int\"},{\"n|",
			"000000A0  61 6D 65 22 3A 22 6E 61  6D 65 22 2C 22 74 79 70  |ame\":\"name\",\"typ|",
			"000000B0  65 22 3A 5B 22 6E 75 6C  6C 22 2C 22 73 74 72 69  |e\":[\"null\",\"stri|",
			"000000C0  6E 67 22 5D 7D 5D 7D 16  6A 75 6E 65 61 75 2E 72  |ng\"]}]}.juneau.r|",
			"000000D0  6F 6F 74 0C 73 69 6E 67  6C 65 00 00 01 02 03 04  |oot.single......|",
			"000000E0  05 06 07 08 09 0A 0B 0C  0D 0E 0F 02 0C 3C 02 06  |.............<..|",
			"000000F0  42 6F 62 00 01 02 03 04  05 06 07 08 09 0A 0B 0C  |Bob.............|",
			"00000100  0D 0E 0F                                          |...|",
			"");
		assertEquals(expected, ser().annotate(new Bean()).toHexDump());
	}

	@Test
	void a03_traced_bytes_equal_untraced_and_walker_agrees() throws Exception {
		var s = ser();
		var samples = new ArrayList<Object>();
		samples.add(new Bean());
		samples.add(outer());
		samples.add(new Outer());
		samples.add(new ArrayList<>(Arrays.asList(new Bean(), null, new Bean("z", 9))));
		samples.add("plain");
		samples.add(List.of(1, 2, 3));
		samples.add(Map.of("k", 1));
		for (var n : new int[] {0, 1, 63, 64, 8191, 8192, 70000}) {
			var o = outer();
			o.title = "x".repeat(n);
			o.tags.add("y".repeat(n));
			o.data = new byte[n];
			samples.add(o);
		}
		for (var o : samples) {
			var ab = s.annotate(o);
			var bytes = plain(s, o);
			assertArrayEquals(bytes, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.avro(bytes), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
		}
	}

	@Test
	void a04_round_trip_is_unchanged() throws Exception {
		var ab = ser().annotate(outer());
		var back = AvroParser.DEFAULT.read(ab.bytes(), Outer.class);
		assertEquals(Color.GREEN, back.color);
		assertEquals(70000, back.nums.get(3));
		assertEquals("y", back.members.get(1).name);
		assertNull(back.missing);
	}

	@Test
	void a05_labels_come_from_property_names_and_branches_are_named() throws Exception {
		var segs = ser().annotate(outer()).segments();
		var branch = segs.stream().filter(x -> x.kind() == BinaryKind.TAG && "members".equals(x.label())).findFirst().orElseThrow();
		assertEquals("union branch 1: array", branch.detail());
		var nul = segs.stream().filter(x -> "missing".equals(x.label())).findFirst().orElseThrow();
		assertEquals(BinaryKind.NULL, nul.kind());
		assertEquals("union branch 0: null", nul.detail());
		var members = segs.stream().filter(x -> x.kind() == BinaryKind.ARRAY && "members".equals(x.label())).findFirst().orElseThrow();
		assertEquals("array block(2)", members.detail());
		var item = segs.stream().filter(x -> "[1]".equals(x.label())).findFirst().orElseThrow();
		assertEquals(members.depth() + 1, item.depth());
		var key = segs.stream().filter(x -> x.role() == BinaryRole.MAP_KEY && x.kind() == BinaryKind.STRING && "b".equals(x.label())).findFirst().orElseThrow();
		assertEquals(BinaryKind.STRING, key.kind());
		var color = segs.stream().filter(x -> "color".equals(x.label()) && x.kind() == BinaryKind.INTEGER).findFirst().orElseThrow();
		assertEquals("GREEN = 1", color.value());
		var big = segs.stream().filter(x -> "big".equals(x.label()) && x.kind() == BinaryKind.INTEGER).findFirst().orElseThrow();
		assertEquals(5, big.length());
	}

	@Test
	void a06_empty_collections_are_one_segment() throws Exception {
		var o = new Outer();
		var ab = ser().annotate(o);
		assertTiles(ab);
		var tags = ab.segments().stream().filter(x -> "tags".equals(x.label()) && x.kind() == BinaryKind.ARRAY).findFirst().orElseThrow();
		assertEquals("empty array", tags.detail());
		assertEquals(1, tags.length());
		var counts = ab.segments().stream().filter(x -> "counts".equals(x.label()) && x.kind() == BinaryKind.MAP).findFirst().orElseThrow();
		assertEquals("empty map", counts.detail());
	}

	@Test
	void a07_multibyte_length_varints() throws Exception {
		for (var e : Map.of(63, 1, 64, 2, 8191, 2, 8192, 3).entrySet()) {
			var b = new Bean("x".repeat(e.getKey()), 1);
			var ab = ser().annotate(b);
			assertTiles(ab);
			var len = ab.segments().stream().filter(x -> x.kind() == BinaryKind.LENGTH && "name".equals(x.label()) && x.depth() == 1).findFirst().orElseThrow();
			assertEquals((int)e.getValue(), len.length(), "length varint for " + e.getKey());
			var content = ab.segments().stream().filter(x -> x.kind() == BinaryKind.STRING && "name".equals(x.label())).findFirst().orElseThrow();
			assertEquals(e.getKey(), content.length());
		}
	}

	@Test
	void a08_compressed_block_is_one_opaque_segment() throws Exception {
		var s = AvroTraceSupport.serializer(AvroCodec.DEFLATE, 65536);
		var ab = s.annotate(outer());
		assertTiles(ab);
		assertArrayEquals(plain(s, outer()), ab.bytes());
		var bin = ab.segments().stream().filter(x -> x.kind() == BinaryKind.BINARY && x.detail() != null && x.detail().startsWith("compressed block")).toList();
		assertEquals(1, bin.size());
		assertEquals("compressed block (deflate)", bin.get(0).detail());
		assertEquals(0, bin.get(0).depth());
		assertEquals(BinaryWalkers.avro(ab.bytes()), BinaryWalkers.of(ab));
		var codec = ab.segments().stream().filter(x -> "avro.codec".equals(x.label()) && x.kind() == BinaryKind.BINARY).findFirst().orElseThrow();
		assertEquals("deflate", codec.value().replace("\"", ""));
	}

	@Test
	void a09_several_blocks() throws Exception {
		var s = AvroTraceSupport.serializer(AvroCodec.NULL, 1);
		var list = new ArrayList<Bean>();
		for (var i = 0; i < 4; i++)
			list.add(new Bean("n" + i, i));
		var ab = s.annotate(list);
		assertTiles(ab);
		assertArrayEquals(plain(s, list), ab.bytes());
		assertEquals(BinaryWalkers.avro(ab.bytes()), BinaryWalkers.of(ab));
		var footers = ab.segments().stream().filter(x -> x.kind() == BinaryKind.FOOTER).count();
		assertEquals(4, footers);
		assertEquals(4, AvroParser.DEFAULT.read(ab.bytes(), List.class).size());
	}

	@Test
	void a10_list_root_elements_are_labelled_by_index() throws Exception {
		var list = new ArrayList<Bean>(Arrays.asList(new Bean(), null));
		var ab = ser().annotate(list);
		assertTiles(ab);
		var last = ab.segments().get(ab.segments().size() - 2);
		assertEquals(BinaryKind.NULL, last.kind());
		assertEquals("[1]", last.label());
	}

	@Test
	void a11_instance_form_and_marshaller() throws Exception {
		var s = ser();
		assertEquals(s.annotate(new Bean()).toText(), s.annotate(new Bean()).toText());
		var m = new Avro(s, AvroParser.DEFAULT);
		assertEquals(s.annotate(new Bean()).toText(), m.writeAnnotated(new Bean()).toText());
		assertEquals("avro", Avro.annotate(new Bean()).format());
	}

	@Test
	void a12_tracing_off_is_the_default() throws Exception {
		var s = ser();
		var o = outer();
		assertArrayEquals(plain(s, o), plain(s, o));
		assertArrayEquals(plain(s, o), s.annotate(o).bytes());
	}

	private static String describe(Object o) {
		var s = String.valueOf(o);
		return o == null ? "null" : o.getClass().getSimpleName() + ":" + (s.length() > 40 ? s.substring(0, 40) : s);
	}
}
