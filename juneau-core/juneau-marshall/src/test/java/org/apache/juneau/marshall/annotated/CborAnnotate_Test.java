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
import org.junit.jupiter.api.*;

class CborAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = Cbor.annotate(new Bean());
		assertEquals("cbor", ab.format());
		assertEquals("A263616765181E646E616D6563426F62", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  A2              map(2)",
			"0001    63 616765     text(3) \"age\"    field name",
			"0005    18 1E         uint 30          age",
			"0007    64 6E616D65   text(4) \"name\"   field name",
			"000C    63 426F62     text(3) \"Bob\"    name",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		var ab = Cbor.annotate(new Bean());
		assertEquals("00000000  A2 63 61 67 65 18 1E 64  6E 61 6D 65 63 42 6F 62  |.cage..dnamecBob|\n", ab.toHexDump());
	}

	@Test
	void a03_integer_widths() throws Exception {
		var cases = new Object[][] {{0, "A:1"}, {23, "A:1"}, {24, "A:2"}, {255, "A:2"}, {256, "A:3"}, {65535, "A:3"}, {65536, "A:5"}, {-1, "A:1"}, {-24, "A:1"}, {-25, "A:2"}, {Long.MAX_VALUE, "A:9"}};
		for (var c : cases) {
			var s = Cbor.annotate(c[0]).segments();
			assertEquals(1, s.size());
			assertEquals(BinaryKind.INTEGER, s.get(0).kind());
			assertEquals(Integer.parseInt(((String)c[1]).substring(2)), s.get(0).length(), String.valueOf(c[0]));
		}
	}

	@Test
	void a04_string_widths_and_utf8() throws Exception {
		assertEquals(1 + 23, Cbor.annotate("x".repeat(23)).segments().get(0).length());
		assertEquals(2 + 24, Cbor.annotate("x".repeat(24)).segments().get(0).length());
		assertEquals(3 + 256, Cbor.annotate("x".repeat(256)).segments().get(0).length());
		// 2-byte, 3-byte and 4-byte UTF-8 sequences: length is bytes, not chars.
		assertEquals(1 + 2 + 3 + 4, Cbor.annotate("\u00e9\u20ac\ud83d\ude00").segments().get(0).length());
		var unpaired = Cbor.annotate("a\ud800b");
		assertTiles(unpaired);
		assertEquals(1, unpaired.segments().size());
	}

	@Test
	void a05_byte_array() throws Exception {
		var s = Cbor.annotate(new byte[] {1, 2, (byte)0xAB}).segments().get(0);
		assertEquals(BinaryKind.BINARY, s.kind());
		assertEquals(4, s.length());
		assertEquals("0102AB", s.value());
	}

	@Test
	void a06_nested_bean_in_list_in_map() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("items", List.of(new Bean()));
		var s = Cbor.annotate(m).segments();
		// map, key, array, map(bean), then bean content at depth 3.
		assertEquals(0, s.get(0).depth());
		assertEquals(1, s.get(2).depth());
		assertEquals(BinaryKind.ARRAY, s.get(2).kind());
		assertEquals(2, s.get(3).depth());
		assertEquals("[0]", s.get(3).label());
		assertEquals(3, s.get(4).depth());
		assertEquals(BinaryRole.FIELD_NAME, s.get(4).role());
	}

	@Test
	void a07_null_and_boolean() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("b", true);
		var s = Cbor.annotate(m).segments();
		assertEquals(BinaryKind.NULL, s.get(2).kind());
		assertNull(s.get(2).value());
		assertEquals(BinaryKind.BOOLEAN, s.get(4).kind());
		assertEquals("b", s.get(4).label());
	}

	@Test
	void a08_empty_containers() throws Exception {
		assertEquals(1, Cbor.annotate(List.of()).segments().size());
		assertEquals(1, Cbor.annotate(Map.of()).segments().size());
	}
}
