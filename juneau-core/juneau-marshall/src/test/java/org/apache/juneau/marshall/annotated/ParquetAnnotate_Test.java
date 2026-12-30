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
import org.apache.juneau.marshall.marshaller.Parquet;
import org.apache.juneau.marshall.parquet.*;
import org.junit.jupiter.api.*;

class ParquetAnnotate_Test extends TestBase {

	public static class Person {
		public String name = "Bob";
		public int age = 30;
		public Double score;
		public Person() {}
		public Person(String name, int age, Double score) {
			this.name = name;
			this.age = age;
			this.score = score;
		}
	}

	public static class Rich {
		public String title = "t";
		public List<Integer> nums = new ArrayList<>(List.of(1, 2, 3));
		public Map<String,Integer> counts = new TreeMap<>(Map.of("a", 1, "b", 2));
		public Person owner = new Person();
	}

	static ParquetSerializer ser(CompressionCodec codec) {
		return ParquetSerializer.create().compressionCodec(codec).build();
	}

	static List<Person> people(int n) {
		var l = new ArrayList<Person>();
		for (var i = 0; i < n; i++)
			l.add(new Person("n" + i, i, i % 2 == 0 ? null : i * 1.5));
		return l;
	}

	@Test
	void a01_two_beans_golden() throws Exception {
		var ab = ser(CompressionCodec.UNCOMPRESSED).annotate(people(2));
		assertEquals("parquet", ab.format());
		var expected = String.join("\n",
			"0000  50 415231                      opening magic \"PAR1\"",
			"0004  15 00151C151C2C150415001506…   thrift page header: row group 0 page 0, DATA_PAGE, 2 values, 14 bytes (14 stored)                                                                                                                                                      root.age",
			"0015  02 000000030300000000010000…   page data: row group 0 page 0, UNCOMPRESSED, PLAIN values, RLE levels 0200000003030000000001000000                                                                                                                                     root.age",
			"0023  15 00152415242C150415001506…   thrift page header: row group 0 page 0, DATA_PAGE, 2 values, 18 bytes (18 stored)                                                                                                                                                      root.name",
			"0034  02 0000000303020000006E3002…   page data: row group 0 page 0, UNCOMPRESSED, PLAIN values, RLE levels 020000000303020000006E30020000006E31                                                                                                                             root.name",
			"0046  15 00151A151A2C150415001506…   thrift page header: row group 0 page 0, DATA_PAGE, 2 values, 13 bytes (13 stored)                                                                                                                                                      root.score",
			"0057  02 000000030203000000312E35    page data: row group 0 page 0, UNCOMPRESSED, PLAIN values, RLE levels 02000000030203000000312E35                                                                                                                                       root.score",
			"0064  15 02194C4804726F6F74150600…   thrift FileMetaData: 2 rows, 4 schema elements, 1 row groups, codec UNCOMPRESSED; schema [root.age:INT32, root.name:BYTE_ARRAY, root.score:BYTE_ARRAY]; row group 0: 2 rows, 3 column chunks, 45 bytes uncompressed, 96 stored, at 4",
			"011D  B9 000000                      footer length 185",
			"0121  50 415231                      closing magic \"PAR1\"",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
		assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		var expected = String.join("\n",
			"00000000  50 41 52 31 15 00 15 1C  15 1C 2C 15 04 15 00 15  |PAR1......,.....|",
			"00000010  06 15 06 00 00 02 00 00  00 03 03 00 00 00 00 01  |................|",
			"00000020  00 00 00 15 00 15 24 15  24 2C 15 04 15 00 15 06  |......$.$,......|",
			"00000030  15 06 00 00 02 00 00 00  03 03 02 00 00 00 6E 30  |..............n0|",
			"00000040  02 00 00 00 6E 31 15 00  15 1A 15 1A 2C 15 04 15  |....n1......,...|",
			"00000050  00 15 06 15 06 00 00 02  00 00 00 03 02 03 00 00  |................|",
			"00000060  00 31 2E 35 15 02 19 4C  48 04 72 6F 6F 74 15 06  |.1.5...LH.root..|",
			"00000070  00 15 02 25 02 18 03 61  67 65 25 22 00 15 0C 25  |...%...age%\"...%|",
			"00000080  02 18 04 6E 61 6D 65 25  00 00 15 0C 25 02 18 05  |...name%....%...|",
			"00000090  73 63 6F 72 65 25 00 00  16 04 19 1C 19 3C 26 08  |score%.......<&.|",
			"000000A0  1C 15 02 19 25 00 06 19  28 04 72 6F 6F 74 03 61  |....%...(.root.a|",
			"000000B0  67 65 15 00 16 04 16 1C  16 3E 26 08 00 00 26 46  |ge.......>&...&F|",
			"000000C0  1C 15 0C 19 25 00 06 19  28 04 72 6F 6F 74 04 6E  |....%...(.root.n|",
			"000000D0  61 6D 65 15 00 16 04 16  24 16 46 26 46 00 00 26  |ame.....$.F&F..&|",
			"000000E0  8C 01 1C 15 0C 19 25 00  06 19 28 04 72 6F 6F 74  |......%...(.root|",
			"000000F0  05 73 63 6F 72 65 15 00  16 04 16 1A 16 3C 26 8C  |.score.......<&.|",
			"00000100  01 00 00 16 5A 16 04 26  08 16 C0 01 00 28 0D 41  |....Z..&.....(.A|",
			"00000110  70 61 63 68 65 20 4A 75  6E 65 61 75 00 B9 00 00  |pache Juneau....|",
			"00000120  00 50 41 52 31                                    |.PAR1|",
			"");
		assertEquals(expected, ser(CompressionCodec.UNCOMPRESSED).annotate(people(2)).toHexDump());
	}

	@Test
	void a03_segment_list_and_labels() throws Exception {
		var ab = ser(CompressionCodec.UNCOMPRESSED).annotate(people(2));
		var kinds = ab.segments().stream().map(BinarySegment::kind).toList();
		assertEquals(List.of(BinaryKind.HEADER,
			BinaryKind.HEADER, BinaryKind.BINARY, BinaryKind.HEADER, BinaryKind.BINARY, BinaryKind.HEADER, BinaryKind.BINARY,
			BinaryKind.FOOTER, BinaryKind.LENGTH, BinaryKind.FOOTER), kinds);
		var labels = ab.segments().stream().map(BinarySegment::label).toList();
		assertEquals(Arrays.asList(null, "root.age", "root.age", "root.name", "root.name", "root.score", "root.score", "FileMetaData", null, null), labels);
		var meta = ab.segments().get(7).detail();
		assertTrue(meta.contains("2 rows"), meta);
		assertTrue(meta.contains("1 row groups"), meta);
		assertTrue(meta.contains("root.age:INT32"), meta);
		assertTrue(meta.contains("row group 0: 2 rows, 3 column chunks"), meta);
		assertEquals("footer length " + ab.segments().get(7).length(), ab.segments().get(8).detail());
		assertTrue(ab.segments().stream().allMatch(s -> s.depth() == 0));
	}

	@Test
	void a04_codecs_compressed_pages_are_opaque() throws Exception {
		for (var codec : List.of(CompressionCodec.UNCOMPRESSED, CompressionCodec.GZIP)) {
			var s = ser(codec);
			var ab = s.annotate(people(40));
			assertTiles(ab);
			assertArrayEquals((byte[])s.write(people(40)), ab.bytes());
			assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab), codec.name());
			var data = ab.segments().stream().filter(x -> x.kind() == BinaryKind.BINARY).toList();
			assertEquals(3, data.size());
			for (var d : data)
				assertTrue(d.detail().contains(codec.name()), d.detail());
			assertTrue(ab.segments().get(ab.segments().size() - 3).detail().contains("codec " + codec.name()));
			assertEquals(40, Parquet.DEFAULT.read(ab.bytes(), List.class).size());
		}
	}

	@Test
	void a05_several_row_groups() throws Exception {
		// 3 leaf columns at 32 bytes per column per row give 96 bytes per row, so the 1024 byte minimum budget is 10 rows per group.
		var s = ParquetSerializer.create().compressionCodec(CompressionCodec.UNCOMPRESSED).rowGroupSize(1024).build();
		var ab = s.annotate(people(25));
		assertTiles(ab);
		assertArrayEquals((byte[])s.write(people(25)), ab.bytes());
		assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
		var headers = ab.segments().stream().filter(x -> x.kind() == BinaryKind.HEADER && x.detail().startsWith("thrift page header")).toList();
		assertEquals(9, headers.size());
		for (var g = 0; g < 3; g++) {
			var gg = g;
			assertEquals(3, headers.stream().filter(x -> x.detail().contains("row group " + gg + " page 0")).count());
		}
		var meta = ab.segments().get(ab.segments().size() - 3).detail();
		assertTrue(meta.contains("3 row groups"), meta);
		assertTrue(meta.contains("row group 2: 5 rows, 3 column chunks"), meta);
	}

	@Test
	void a06_several_pages_per_chunk() throws Exception {
		// The 1024 byte minimum page size is 32 rows per page.
		var s = ParquetSerializer.create().compressionCodec(CompressionCodec.GZIP).pageSize(1024).build();
		var ab = s.annotate(people(70));
		assertTiles(ab);
		assertArrayEquals((byte[])s.write(people(70)), ab.bytes());
		assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
		var pages = ab.segments().stream().filter(x -> x.kind() == BinaryKind.HEADER && "root.age".equals(x.label())).toList();
		assertEquals(3, pages.size());
		assertTrue(pages.get(2).detail().contains("page 2"), pages.get(2).detail());
	}

	@Test
	void a07_nested_list_and_map_columns() throws Exception {
		var s = ser(CompressionCodec.UNCOMPRESSED);
		var o = List.of(new Rich(), new Rich());
		var ab = s.annotate(o);
		assertTiles(ab);
		assertArrayEquals((byte[])s.write(o), ab.bytes());
		assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
		var labels = ab.segments().stream().map(BinarySegment::label).filter(x -> x != null && x.contains("list")).toList();
		assertFalse(labels.isEmpty());
		assertEquals(2, Parquet.DEFAULT.read(ab.bytes(), List.class).size());
	}

	@Test
	void a08_empty_input() throws Exception {
		var ab = ser(CompressionCodec.UNCOMPRESSED).annotate(new ArrayList<Person>());
		assertTiles(ab);
		assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
		assertEquals(4, ab.segments().size());
		assertTrue(ab.segments().get(1).detail().contains("0 rows"), ab.segments().get(1).detail());
	}

	@Test
	void a09_single_bean_and_map_roots() throws Exception {
		for (var o : List.of(new Person(), new LinkedHashMap<>(Map.of("a", 1)), Map.of(1, "x", 2, "y"))) {
			var ab = Parquet.annotate(o);
			assertTiles(ab);
			assertArrayEquals(Parquet.of(o), ab.bytes());
			assertEquals(BinaryWalkers.parquet(ab.bytes()), BinaryWalkers.of(ab));
		}
	}

	@Test
	void a10_instance_form_and_marshaller() throws Exception {
		var s = ser(CompressionCodec.UNCOMPRESSED);
		var m = new Parquet(s, ParquetParser.DEFAULT);
		assertEquals(s.annotate(people(2)).toText(), m.writeAnnotated(people(2)).toText());
		assertEquals("parquet", Parquet.annotate(people(2)).format());
	}

	@Test
	void a11_tracing_off_is_the_default() throws Exception {
		var s = ser(CompressionCodec.GZIP);
		var first = (byte[])s.write(people(5));
		var second = (byte[])s.write(people(5));
		assertArrayEquals(first, second);
		assertArrayEquals((byte[])s.write(people(5)), s.annotate(people(5)).bytes());
		assertArrayEquals(Parquet.of(people(5)), Parquet.annotate(people(5)).bytes());
	}
}
