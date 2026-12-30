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
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.smile.SmileParser;
import org.apache.juneau.marshall.smile.SmileSerializer;
import org.junit.jupiter.api.*;

class SmileAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	private static Smile smile(SmileSerializer s) {
		return new Smile(s, SmileParser.DEFAULT);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = Smile.annotate(new Bean());
		assertEquals("smile", ab.format());
		assertEquals("3A290A01FA8261676524BC836E616D6542426F62FB", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  3A 290A01       header shared-names",
			"0004  FA              object(*)",
			"0005    82 616765     name ascii(3) \"age\"    field name",
			"0009    24 BC         int32 30               age",
			"000B    83 6E616D65   name ascii(4) \"name\"   field name",
			"0010    42 426F62     ascii(3) \"Bob\"         name",
			"0014  FB              end object",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		var ab = Smile.annotate(new Bean());
		assertEquals("00000000  3A 29 0A 01 FA 82 61 67  65 24 BC 83 6E 61 6D 65  |:)....age$..name|\n00000010  42 42 6F 62 FB                                    |BBob.|\n", ab.toHexDump());
	}

	@Test
	void a03_shared_names_and_strings() throws Exception {
		var l = new ArrayList<Object>();
		for (var i = 0; i < 3; i++) {
			var m = new LinkedHashMap<String,Object>();
			m.put("status", "active");
			m.put("kind", "active");
			l.add(m);
		}
		var ab = smile(SmileSerializer.create().sharedStrings().build()).writeAnnotated(l);
		assertTiles(ab);
		var refs = ab.segments().stream().filter(x -> x.kind() == BinaryKind.REFERENCE).toList();
		assertEquals(4 + 5, refs.size());
		var nameRefs = refs.stream().filter(x -> x.detail().startsWith("shared name")).toList();
		assertEquals(4, nameRefs.size());
		assertEquals("shared name #0", nameRefs.get(0).detail());
		assertEquals("\"status\"", nameRefs.get(0).value());
		assertEquals("\"kind\"", nameRefs.get(1).value());
		assertEquals(1, nameRefs.get(0).length());
		assertEquals(BinaryRole.MAP_KEY, nameRefs.get(0).role());
		assertEquals("shared string #0", refs.get(0).detail());
		assertEquals(BinaryKind.STRING, ab.segments().stream().filter(x -> "status".equals(x.label()) && x.role() == BinaryRole.VALUE).findFirst().orElseThrow().kind());
		assertEquals(BinaryWalkers.smile(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a04_names_beyond_the_short_table() throws Exception {
		// 70 distinct names, each used twice: names 64 and above use the two-byte reference form.
		var l = new ArrayList<Object>();
		for (var r = 0; r < 2; r++) {
			var m = new LinkedHashMap<String,Object>();
			for (var i = 0; i < 70; i++)
				m.put(String.format("n%02d", i), i);
			l.add(m);
		}
		var ab = Smile.annotate(l);
		assertTiles(ab);
		var refs = ab.segments().stream().filter(x -> x.kind() == BinaryKind.REFERENCE).toList();
		assertEquals(70, refs.size());
		assertEquals(1, refs.get(63).length());
		assertEquals("shared name #63", refs.get(63).detail());
		assertEquals(2, refs.get(64).length());
		assertEquals("shared name #64", refs.get(64).detail());
		assertEquals(BinaryWalkers.smile(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a05_string_widths_and_unicode() throws Exception {
		var s = Smile.annotate(List.of("x".repeat(32), "x".repeat(33), "x".repeat(64), "x".repeat(65), "\u00e9\u20ac", "\u00e9".repeat(40))).segments();
		assertEquals(1 + 32, s.get(2).length());
		assertEquals(1 + 33, s.get(3).length());
		assertEquals(1 + 64, s.get(4).length());
		assertEquals("long ascii(65)", s.get(5).detail());
		assertEquals(1 + 65 + 1, s.get(5).length());
		assertEquals("unicode(5)", s.get(6).detail());
		assertEquals("long unicode(80)", s.get(7).detail());
	}

	@Test
	void a06_binary_encodings() throws Exception {
		var sevenBit = Smile.annotate(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}).segments().get(1);
		assertEquals(BinaryKind.BINARY, sevenBit.kind());
		assertEquals(1 + 1 + 8 + 2, sevenBit.length());
		assertEquals("7-bit binary(8)", sevenBit.detail());
		var raw = smile(SmileSerializer.create().rawBinary().build()).writeAnnotated(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}).segments().get(1);
		assertEquals(1 + 1 + 8, raw.length());
		assertEquals("raw binary(8)", raw.detail());
		assertEquals("0102030405060708", raw.value());
	}

	@Test
	void a07_end_marker_is_a_footer() throws Exception {
		var ab = smile(SmileSerializer.create().endMarker().build()).writeAnnotated(List.of(1));
		assertTiles(ab);
		var last = ab.segments().get(ab.segments().size() - 1);
		assertEquals(BinaryKind.FOOTER, last.kind());
		assertEquals(0, last.depth());
		assertEquals(0xFF, ab.bytes()[ab.bytes().length - 1] & 0xFF);
		assertEquals(BinaryKind.HEADER, ab.segments().get(0).kind());
		assertEquals(4, ab.segments().get(0).length());
	}

	@Test
	void a08_numbers_null_and_boolean() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("b", true);
		m.put("c", 5_000_000_000L);
		m.put("d", 1.5d);
		m.put("e", 2.5f);
		var ab = Smile.annotate(m);
		assertTiles(ab);
		var kinds = ab.segments().stream().filter(x -> x.role() == BinaryRole.VALUE).map(BinarySegment::kind).toList();
		assertEquals(List.of(BinaryKind.NULL, BinaryKind.BOOLEAN, BinaryKind.INTEGER, BinaryKind.FLOAT, BinaryKind.FLOAT), kinds);
	}

	@Test
	void a09_empty_containers() throws Exception {
		assertEquals(3, Smile.annotate(List.of()).segments().size());
		assertEquals(3, Smile.annotate(Map.of()).segments().size());
	}
}
