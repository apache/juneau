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
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

class MsgPackAnnotate_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
	}

	private static String hex(byte[] b) {
		return HexFormat.of().withUpperCase().formatHex(b);
	}

	@Test
	void a01_bean_golden() throws Exception {
		var ab = MsgPack.annotate(new Bean());
		assertEquals("msgpack", ab.format());
		// Properties are sorted, so age precedes name (the design sketch listed name first).
		assertEquals("82A36167651EA46E616D65A3426F62", hex(ab.bytes()));
		var expected = String.join("\n",
			"0000  82              fixmap(2)",
			"0001    A3 616765     fixstr(3) \"age\"    field name",
			"0005    1E            fixint 30          age",
			"0006    A4 6E616D65   fixstr(4) \"name\"   field name",
			"000B    A3 426F62     fixstr(3) \"Bob\"    name",
			"");
		assertEquals(expected, ab.toText());
		assertTiles(ab);
	}

	@Test
	void a02_hexdump_golden() throws Exception {
		assertEquals("00000000  82 A3 61 67 65 1E A4 6E  61 6D 65 A3 42 6F 62     |..age..name.Bob|\n", MsgPack.annotate(new Bean()).toHexDump());
	}

	@Test
	void a03_container_header_widths() throws Exception {
		var list = (Function<Integer,List<Object>>)n -> IntStream.range(0, n).boxed().collect(Collectors.toList());
		assertEquals(1, MsgPack.annotate(list.apply(15)).segments().get(0).length());
		assertEquals(3, MsgPack.annotate(list.apply(16)).segments().get(0).length());
		assertEquals(3, MsgPack.annotate(list.apply(65535)).segments().get(0).length());
		assertEquals(5, MsgPack.annotate(list.apply(65536)).segments().get(0).length());
		var m = new LinkedHashMap<String,Object>();
		for (var i = 0; i < 16; i++)
			m.put("k" + i, i);
		assertEquals(3, MsgPack.annotate(m).segments().get(0).length());
	}

	@Test
	void a04_string_and_binary_widths() throws Exception {
		assertEquals(1 + 31, MsgPack.annotate("x".repeat(31)).segments().get(0).length());
		assertEquals(2 + 32, MsgPack.annotate("x".repeat(32)).segments().get(0).length());
		assertEquals(3 + 256, MsgPack.annotate("x".repeat(256)).segments().get(0).length());
		assertEquals(2 + 10, MsgPack.annotate(new byte[10]).segments().get(0).length());
		assertEquals(3 + 300, MsgPack.annotate(new byte[300]).segments().get(0).length());
	}

	@Test
	void a05_integer_widths() throws Exception {
		assertEquals(1, MsgPack.annotate(127).segments().get(0).length());
		// The encoder uses a 16-bit signed form for 128..32767 and 32-bit above that.
		assertEquals(3, MsgPack.annotate(200).segments().get(0).length());
		assertEquals(5, MsgPack.annotate(40000).segments().get(0).length());
		assertEquals(5, MsgPack.annotate(Integer.MAX_VALUE).segments().get(0).length());
		assertEquals(9, MsgPack.annotate(Long.MAX_VALUE).segments().get(0).length());
	}

	@Test
	void a06_null_and_boolean() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("a", null);
		m.put("b", false);
		var s = MsgPack.annotate(m).segments();
		assertEquals(BinaryKind.NULL, s.get(2).kind());
		assertEquals(BinaryKind.BOOLEAN, s.get(4).kind());
	}
}
