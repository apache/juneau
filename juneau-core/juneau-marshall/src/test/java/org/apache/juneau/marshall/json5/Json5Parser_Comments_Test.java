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
package org.apache.juneau.marshall.json5;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.stream.*;
import org.junit.jupiter.api.*;

/**
 * Tests for comment handling in {@link Json5Parser}; comments are always accepted and the inherited
 * {@code allowComments} setting has no effect.
 */
class Json5Parser_Comments_Test extends TestBase {

	private static final List<Json5Parser> PARSERS = List.of(
		Json5Parser.DEFAULT,
		Json5Parser.create().allowComments(false).build(),
		Json5Parser.create().allowComments(true).build()
	);

	@Test void a01_headerComment() throws Exception {
		for (var p : PARSERS) {
			assertEquals(1, p.read("// header\n{a:1}", JsonMap.class).get("a"));
			assertEquals(1, p.read("/* header */ {a:1}", JsonMap.class).get("a"));
		}
	}

	@Test void a02_commentBetweenValues() throws Exception {
		for (var p : PARSERS) {
			var m = p.read("{a:/* x */1,// y\nb:2}", JsonMap.class);
			assertEquals(1, m.get("a"));
			assertEquals(2, m.get("b"));
		}
	}

	@Test void a03_trailingComment() throws Exception {
		for (var p : PARSERS) {
			assertEquals(1, p.read("{a:1} // trailer", JsonMap.class).get("a"));
			assertEquals(1, p.read("{a:1} /* trailer */", JsonMap.class).get("a"));
		}
	}

	@Test void a04_commentCharactersInsideStringsLeftIntact() throws Exception {
		for (var p : PARSERS) {
			var m = p.read("{a:'// not /* a */ comment',b:\"http://x\"}", JsonMap.class);
			assertEquals("// not /* a */ comment", m.get("a"));
			assertEquals("http://x", m.get("b"));
		}
	}

	@Test void a05_validateEndAcceptsTrailingComment() throws Exception {
		var p = Json5Parser.create().validateEnd().build();
		assertEquals(1, p.read("{a:1} /* x */", JsonMap.class).get("a"));
	}

	@Test void b01_tokenReaderAlwaysAcceptsComments() throws Exception {
		for (var p : PARSERS) {
			try (var r = p.readTokens("/* c */ [1 // x\n]")) {
				assertEquals(TokenType.START_ARRAY, r.next());
				assertEquals(TokenType.VALUE_NUMBER, r.next());
				assertEquals(TokenType.END_ARRAY, r.next());
			}
		}
	}
}
