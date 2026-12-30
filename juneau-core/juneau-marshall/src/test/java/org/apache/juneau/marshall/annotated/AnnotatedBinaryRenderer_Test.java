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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

class AnnotatedBinaryRenderer_Test extends TestBase {

	@Test
	void a01_html_escapes_values() throws Exception {
		var html = Cbor.annotate("<b>&\"</b>").toHtml();
		assertFalse(html.contains("<b>&"), html);
		assertTrue(html.contains("&lt;b&gt;&amp;"), html);
	}

	@Test
	void a02_json_escapes_values() throws Exception {
		var json = Cbor.annotate("a\"b\\c\n").toJson();
		assertTrue(json.contains("\\\""), json);
		assertTrue(json.contains("\\\\"), json);
		assertTrue(json.contains("\\n"), json);
	}

	@Test
	void a03_hexdump_rows_wrap_and_partial_row() throws Exception {
		var dump = Cbor.annotate(new byte[40]).toHexDump();
		// 40 data bytes plus a 2-byte header gives 42 bytes: rows of 16, 16 and 10.
		var lines = dump.split("\n");
		assertEquals(3, lines.length);
		assertTrue(lines[0].startsWith("00000000"));
		assertTrue(lines[1].startsWith("00000010"));
		assertTrue(lines[2].startsWith("00000020"));
		assertTrue(lines[2].contains("|"));
	}

	@Test
	void a04_custom_row_width() throws Exception {
		var dump = Cbor.annotate(new byte[40]).toHexDump(new BinaryRenderOptions(8, 2));
		assertEquals(6, dump.split("\n").length);
	}

	@Test
	void a05_text_long_payload_row_is_abbreviated() throws Exception {
		var text = Cbor.annotate("x".repeat(100)).toText();
		assertTrue(text.contains("\u2026"), text);
		assertEquals(1, text.split("\n").length);
	}

	@Test
	void a06_empty_payload() throws Exception {
		var ab = new AnnotatedBinary("test", new byte[0], List.of());
		assertEquals("", ab.toText());
		assertEquals("", ab.toHexDump());
		assertNotNull(ab.toJson());
		assertNotNull(ab.toHtml());
	}

	@Test
	void a07_appendable_overloads_match_string_forms() throws Exception {
		var ab = MsgPack.annotate(Map.of("k", 1));
		var sb = new StringBuilder();
		ab.toText(sb, BinaryRenderOptions.DEFAULT);
		assertEquals(ab.toText(), sb.toString());
		var sb2 = new StringBuilder();
		ab.toJson(sb2, BinaryRenderOptions.DEFAULT);
		assertEquals(ab.toJson(), sb2.toString());
	}

	@Test
	void a08_bytes_are_defensively_copied() throws Exception {
		var ab = MsgPack.annotate(1);
		var b = ab.bytes();
		b[0] = 0;
		assertEquals(1, ab.bytes()[0]);
		assertEquals(1, ab.bytesOf(ab.segments().get(0)).length);
	}
}
