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
package org.apache.juneau.marshall.jsonl;

import static org.apache.juneau.BasicTestUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.junit.jupiter.api.*;

/**
 * Tests for comment handling in {@link JsonlParser} (the inherited {@code allowComments} setting).
 */
@SuppressWarnings({
	"unchecked" // Parser returns Object; cast to List<JsonMap> in tests
})
class JsonlParser_Comments_Test extends TestBase {

	private static final JsonParser ON = JsonlParser.create().allowComments().build();
	private static final JsonParser OFF = JsonlParser.DEFAULT;

	private static List<JsonMap> list(JsonParser p, String in) throws Exception {
		return (List<JsonMap>)p.read(in, List.class, JsonMap.class);
	}

	@Test void a01_headerComment() throws Exception {
		var l = list(ON, "// header\n{\"a\":1}\n{\"a\":2}");
		assertEquals(2, l.size());
		assertEquals(1, l.get(0).get("a"));
		assertEquals(2, l.get(1).get("a"));
		assertEquals(2, list(ON, "/* header */\n{\"a\":1}\n{\"a\":2}").size());
	}

	@Test void a02_commentBetweenValues() throws Exception {
		var l = list(ON, "{\"a\":1}\n// middle\n\n/* middle */\n{\"a\":2}");
		assertEquals(2, l.size());
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void a03_trailingCommentPerLine() throws Exception {
		var l = list(ON, "{\"a\":1} // one\n{\"a\":2} /* two */\n// end");
		assertEquals(2, l.size());
		assertEquals(1, l.get(0).get("a"));
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void a04_commentCharactersInsideStringsLeftIntact() throws Exception {
		var l = list(ON, "{\"a\":\"// x /* y */\"} // c\n{\"b\":\"it's // fine\"}");
		assertEquals("// x /* y */", l.get(0).get("a"));
		assertEquals("it's // fine", l.get(1).get("b"));
	}

	@Test void a05_blockSpanningLines() throws Exception {
		var l = list(ON, "{\"a\":1}\n/* start\n{\"a\":99}\nend */\n{\"a\":2}");
		assertEquals(2, l.size());
		assertEquals(2, l.get(1).get("a"));
	}

	@Test void a06_unterminatedBlock() {
		assertThrowsWithMessage(ParseException.class, "Unterminated block comment starting at line 2.", () -> list(ON, "{\"a\":1}\n/* never\nclosed"));
	}

	@Test void a07_singleValueTarget() throws Exception {
		assertEquals(1, ON.read("// c\n/* d\n e */\n{\"a\":1}\n{\"a\":2}", JsonMap.class).get("a"));
		assertNull(ON.read("// only a comment", JsonMap.class));
	}

	@Test void b01_offRejectsComments() {
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> list(OFF, "// header\n{\"a\":1}"));
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> list(OFF, "{\"a\":1}\n/* t */"));
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> OFF.read("// header\n{\"a\":1}", JsonMap.class));
	}

	@Test void b02_offKeepsBlankLineSkipping() throws Exception {
		assertEquals(2, list(OFF, "{\"a\":1}\n\n   \n{\"a\":2}\n").size());
	}

	@Test void c01_validateEndPerLine() throws Exception {
		var p = JsonlParser.create().allowComments().validateEnd().build();
		assertEquals(2, list(p, "{\"a\":1} // one\n{\"a\":2} /* two */").size());
		assertThrowsWithMessage(ParseException.class, "Remainder after parse", () -> list(p, "{\"a\":1} garbage"));
		var off = JsonlParser.create().validateEnd().build();
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> list(off, "{\"a\":1} // one"));
	}

	@Test void d01_builderInheritsSetting() throws Exception {
		assertEquals(1, list(JsonlParser.create().allowComments().build(), "// c\n{\"a\":1}").size());
		assertThrows(ParseException.class, () -> list(JsonlParser.DEFAULT, "// c\n{\"a\":1}"));
	}

	@Test void e01_tokenReaderHonorsSetting() throws Exception {
		try (var r = ON.readTokens("// c\n{\"a\":1}\n/* d */ {\"a\":2}")) {
			assertEquals(TokenType.START_OBJECT, r.next());
		}
		try (var r = OFF.readTokens("// c\n{\"a\":1}")) {
			assertThrowsWithMessage(ParseException.class, "Javascript comment detected", r::next);
		}
	}
}
