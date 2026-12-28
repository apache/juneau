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
package org.apache.juneau.marshall.json5l;

import static org.apache.juneau.BasicTestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.junit.jupiter.api.*;

/**
 * Tests for comment handling in {@link Json5lParser}, including block comments that span lines.
 */
@SuppressWarnings({
	"java:S5976", // Each case reads as its own named scenario; a shared parameterization would hide the intent.
	"unchecked" // Parser returns Object; cast to List<JsonMap> in tests
})
class Json5lParser_Comments_Test extends TestBase {

	private static List<JsonMap> list(String in) throws Exception {
		return (List<JsonMap>)Json5lParser.DEFAULT.read(in, List.class, JsonMap.class);
	}

	@Test void a01_headerComment() throws Exception {
		var l = list("// header\n{a:1}\n{a:2}");
		assertEquals(2, l.size());
		assertEquals(1, l.get(0).get("a"));
		assertEquals(2, list("/* header */\n{a:1}\n{a:2}").size());
		assertEquals(2, list("/* header\n   more header */\n{a:1}\n{a:2}").size());
	}

	@Test void a02_commentBetweenValues() throws Exception {
		var l = list("{a:1}\n// x\n/* y */\n\n{a:2}");
		assertEquals(2, l.size());
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void a03_trailingComment() throws Exception {
		var l = list("{a:1} // one\n{a:2} /* two */\n// end");
		assertEquals(2, l.size());
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void a04_commentCharactersInsideStringsLeftIntact() throws Exception {
		var l = list("{a:'// x /* y */'}\n{b:\"http://z\"} // c");
		assertEquals("// x /* y */", l.get(0).get("a"));
		assertEquals("http://z", l.get(1).get("b"));
	}

	@Test void a05_allowCommentsSettingMakesNoDifference() throws Exception {
		var p = Json5lParser.create().allowComments(false).build();
		var l = (List<JsonMap>)p.read("// c\n/* a\nb */\n{a:1}", List.class, JsonMap.class);
		assertEquals(1, l.size());
	}

	@Test void b01_multiLineBlockBetweenRecords() throws Exception {
		var l = list("{a:1}\n/* start\n{a:99}\nstill comment\nend */\n{a:2}");
		assertEquals(2, l.size());
		assertEquals(1, l.get(0).get("a"));
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void b02_blockOpenedAfterRecord() throws Exception {
		var l = list("{a:1} /* start\nend */\n{a:2}");
		assertEquals(2, l.size());
		assertEquals(1, l.get(0).get("a"));
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void b03_closingLineWithContent() throws Exception {
		var l = list("/* start\nend */ {a:2}\n{a:3}");
		assertEquals(2, l.size());
		assertEquals(2, l.get(0).get("a"));
		assertEquals(3, l.get(1).get("a"));
	}

	@Test void b04_filterEdgeCases() throws Exception {
		assertEquals(2, list("/* x **/ {a:1}\n/**/ {a:2}").size());
		assertEquals(1, list("/* // */ {a:1}").size());
		assertEquals("a", list("/* p */ {a:'a'} /* q */").get(0).get("a"));
		assertEquals("it's // z", list("{a:'it\\'s // z'}").get(0).get("a"));
		assertEquals("x\" // y", list("{a:\"x\\\" // y\"}").get(0).get("a"));
	}

	@Test void b05_unterminatedBlockAtEof() {
		var e = assertThrows(ParseException.class, () -> list("{a:1}\n{a:2}\n/* never closed\nmore"));
		assertTrue(e.getMessage().contains("Unterminated block comment starting at line 3."), e.getMessage());
	}

	@Test void b06_blockInsideRecordIsNotJoined() {
		assertThrows(ParseException.class, () -> list("{a: /* start\n 1 */}"));
	}

	@Test void b07_singleValueTarget() throws Exception {
		assertEquals(1, Json5lParser.DEFAULT.read("/* a\nb */\n{a:1}\n{a:2}", JsonMap.class).get("a"));
		assertNull(Json5lParser.DEFAULT.read("/* a\nb */\n// c\n", JsonMap.class));
	}

	@Test void b08_singleValueTargetUnterminated() {
		assertThrowsWithMessage(ParseException.class, "Unterminated block comment starting at line 1.", () -> Json5lParser.DEFAULT.read("/* never", JsonMap.class));
	}

	@Test void c01_streamParityWithTokenReader() throws Exception {
		var in = "// head\n{a:1}\n/* multi\nline */\n{a:2} // tail";
		var parsed = list(in);
		var seen = new ArrayList<Object>();
		try (var r = Json5lParser.DEFAULT.readTokens(in)) {
			TokenType t;
			while ((t = r.next()) != TokenType.END_OF_STREAM) {
				if (t == TokenType.VALUE_NUMBER)
					seen.add(r.getNumber().intValue());
			}
		}
		assertEquals(List.of(1, 2), seen);
		assertEquals(2, parsed.size());
	}
}
