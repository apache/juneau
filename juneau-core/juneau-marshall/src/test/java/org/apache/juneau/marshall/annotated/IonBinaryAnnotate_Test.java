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

import java.math.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.ion.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

class IonBinaryAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	private static List<BinarySegment> values(AnnotatedBinary ab) {
		return ab.segments().stream().filter(x -> x.role() == BinaryRole.VALUE || x.role() == BinaryRole.ELEMENT || x.role() == BinaryRole.ROOT).toList();
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = IonBinary.annotate(new Bean());
		assertEquals("ion", ab.format());
		assertEquals("E00100EAEE8E8183DB87B983616765846E616D65D88A211E8B83426F62", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  E0 0100EA         ion 1.0 version marker",
			"0004  EE 8E             annotation wrapper(14)",
			"0006  81 83             annotation sid 3 ($ion_symbol_table)",
			"0008  DB                struct(11)",
			"0009    87              field name sid 7 \"symbols\"             field name",
			"000A    B9              list(9)                                symbols",
			"000B      83 616765     symbol sid 10 string(3) \"age\"          [0]",
			"000F      84 6E616D65   symbol sid 11 string(4) \"name\"         [1]",
			"0014  D8                struct(8)",
			"0015    8A              field name sid 10 \"age\"                field name",
			"0016    21 1E           posint(1) 30                           age",
			"0018    8B              field name sid 11 \"name\"               field name",
			"0019    83 426F62       string(3) \"Bob\"                        name",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
		assertEquals(BinaryWalkers.ion(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		var ab = IonBinary.annotate(new Bean());
		assertEquals("00000000  E0 01 00 EA EE 8E 81 83  DB 87 B9 83 61 67 65 84  |............age.|\n00000010  6E 61 6D 65 D8 8A 21 1E  8B 83 42 6F 62           |name..!...Bob|\n", ab.toHexDump());
	}

	@Test
	void a03_symbol_table_prelude_is_structural() throws Exception {
		var s = IonBinary.annotate(new Bean()).segments();
		assertEquals(BinaryKind.HEADER, s.get(0).kind());
		assertEquals(4, s.get(0).length());
		assertEquals(BinaryKind.HEADER, s.get(1).kind());
		assertEquals(BinaryKind.REFERENCE, s.get(2).kind());
		assertEquals(BinaryKind.MAP, s.get(3).kind());
		assertEquals(0, s.get(1).depth());
		assertEquals(0, s.get(3).depth());
		assertEquals(1, s.get(4).depth());
		assertEquals(BinaryKind.ARRAY, s.get(5).kind());
		assertEquals(2, s.get(6).depth());
		assertEquals(BinaryKind.STRING, s.get(6).kind());
		assertEquals(BinaryRole.ELEMENT, s.get(6).role());
		assertEquals("[1]", s.get(7).label());
		// The user data starts back at depth 0 and carries the root role.
		assertEquals(BinaryKind.MAP, s.get(8).kind());
		assertEquals(0, s.get(8).depth());
		assertEquals(BinaryRole.ROOT, s.get(8).role());
		// Prelude tokens carry no Java-side role.
		assertEquals(BinaryRole.STRUCTURE, s.get(1).role());
	}

	@Test
	void a04_no_symbols_no_prelude() throws Exception {
		var ab = IonBinary.annotate(List.of(1, 2, 3));
		assertEquals("E00100EAB6210121022103", hex(ab.bytes()));
		assertEquals(5, ab.segments().size());
		assertEquals(BinaryKind.HEADER, ab.segments().get(0).kind());
		assertEquals(BinaryKind.ARRAY, ab.segments().get(1).kind());
		assertEquals("list(6)", ab.segments().get(1).detail());
		assertEquals(BinaryRole.ROOT, ab.segments().get(1).role());
		assertEquals(BinaryRole.ELEMENT, ab.segments().get(2).role());
		assertEquals("[2]", ab.segments().get(4).label());
		assertTiles(ab);
	}

	@Test
	void a05_long_values_use_a_varuint_length() throws Exception {
		// 13 bytes still fits in the descriptor nibble; 14 and above add a VarUInt length.
		var s13 = IonBinary.annotate("x".repeat(13)).segments().get(1);
		assertEquals(1 + 13, s13.length());
		assertEquals("string(13)", s13.detail());
		var s14 = IonBinary.annotate("x".repeat(14)).segments().get(1);
		assertEquals(1 + 1 + 14, s14.length());
		assertEquals("string(14)", s14.detail());
		var s200 = IonBinary.annotate("x".repeat(200)).segments().get(1);
		assertEquals(1 + 2 + 200, s200.length());
		var blob = IonBinary.annotate(new byte[20]).segments().get(1);
		assertEquals(BinaryKind.BINARY, blob.kind());
		assertEquals("blob(20)", blob.detail());
		assertEquals(1 + 1 + 20, blob.length());
		// A list whose body is 14 bytes long has a two-byte head.
		var list = IonBinary.annotate(new ArrayList<>(Collections.nCopies(7, 1000))).segments();
		assertEquals("list(21)", list.get(1).detail());
		assertEquals(2, list.get(1).length());
		var ab = IonBinary.annotate(List.of("x".repeat(30), "y".repeat(300)));
		assertTiles(ab);
		assertEquals(BinaryWalkers.ion(ab.bytes()), BinaryWalkers.of(ab));
	}

	@Test
	void a06_nested_structs_and_lists() throws Exception {
		var inner = new LinkedHashMap<String,Object>();
		inner.put("list", List.of(new Bean(), Map.of("z", List.of(1, 2, List.of(3)))));
		inner.put("empty", List.of());
		inner.put("nul", null);
		var root = new LinkedHashMap<String,Object>();
		root.put("inner", inner);
		root.put("bean", new Bean());
		var ab = IonBinary.annotate(root);
		assertTiles(ab);
		assertEquals(BinaryWalkers.ion(ab.bytes()), BinaryWalkers.of(ab));
		var v = values(ab).stream().filter(x -> x.depth() < 2 && x.kind() == BinaryKind.MAP).toList();
		assertEquals(BinaryRole.ROOT, v.get(0).role());
		assertEquals("inner", v.get(1).label());
		assertTrue(ab.segments().stream().anyMatch(x -> x.role() == BinaryRole.ELEMENT && "[1]".equals(x.label()) && x.kind() == BinaryKind.MAP));
	}

	@Test
	void a07_scalar_kinds() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("b", true);
		m.put("c", false);
		m.put("d", 0);
		m.put("e", -5);
		m.put("f", 5_000_000_000L);
		m.put("g", 1.5d);
		m.put("h", 0.0d);
		m.put("i", new BigInteger("123456789012345678901234567890"));
		m.put("j", new BigDecimal("12.50"));
		var ab = IonBinary.annotate(m);
		assertTiles(ab);
		assertEquals(BinaryWalkers.ion(ab.bytes()), BinaryWalkers.of(ab));
		var byLabel = new LinkedHashMap<String,BinarySegment>();
		for (var x : ab.segments())
			if (x.role() == BinaryRole.VALUE && x.kind() != BinaryKind.ARRAY)
				byLabel.put(x.label(), x);
		assertEquals(BinaryKind.NULL, byLabel.get("a").kind());
		assertEquals("bool true", byLabel.get("b").detail());
		assertEquals("bool false", byLabel.get("c").detail());
		assertEquals("posint(0)", byLabel.get("d").detail());
		assertEquals("negint(1)", byLabel.get("e").detail());
		assertEquals("-5", byLabel.get("e").value());
		assertEquals("posint(5)", byLabel.get("f").detail());
		assertEquals("float(8)", byLabel.get("g").detail());
		assertEquals("float(0)", byLabel.get("h").detail());
		assertEquals("posint(13)", byLabel.get("i").detail());
		assertEquals(BinaryKind.FLOAT, byLabel.get("j").kind());
		assertEquals("12.50", byLabel.get("j").value());
	}

	@Test
	void a08_map_keys_share_symbols() throws Exception {
		var l = new ArrayList<Object>();
		for (var i = 0; i < 3; i++)
			l.add(new Bean());
		var ab = IonBinary.annotate(l);
		assertTiles(ab);
		// Two symbols are declared once; every use is a one-byte symbol id.
		var names = ab.segments().stream().filter(x -> x.role() == BinaryRole.FIELD_NAME && x.depth() == 2).toList();
		assertEquals(6, names.size());
		assertTrue(names.stream().allMatch(x -> x.length() == 1 && x.kind() == BinaryKind.REFERENCE));
		assertEquals("field name sid 10", names.get(0).detail());
		assertEquals("field name sid 11", names.get(1).detail());
		assertEquals("field name sid 10", names.get(2).detail());
	}

	@Test
	void a09_empty_containers() throws Exception {
		assertEquals(2, IonBinary.annotate(List.of()).segments().size());
		assertEquals(2, IonBinary.annotate(Map.of()).segments().size());
		assertEquals("struct(0)", IonBinary.annotate(Map.of()).segments().get(1).detail());
	}

	@Test
	void a10_configured_marshaller() throws Exception {
		var m = new IonBinary(IonBinarySerializer.create().nullKeyString("<none>").build(), IonBinaryParser.DEFAULT);
		var o = new LinkedHashMap<String,Object>();
		o.put(null, 1);
		var ab = m.writeAnnotated(o);
		assertArrayEquals(m.write(o), ab.bytes());
		assertTiles(ab);
		assertTrue(ab.segments().stream().anyMatch(x -> "\"<none>\"".equals(x.value())));
	}
}
