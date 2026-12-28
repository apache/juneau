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
package org.apache.juneau.marshall.ini;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests for comment handling in {@link IniParser}.
 */
@SuppressWarnings({
	"unchecked" // read() into Map.class returns a raw Map
})
class IniParser_Comments_Test extends TestBase {

	private static Map<String,Object> read(IniParser p, String ini) throws Exception {
		return (Map<String,Object>)p.read(ini, Map.class, String.class, Object.class);
	}

	private static Map<String,Object> read(String ini) throws Exception {
		return read(IniParser.DEFAULT, ini);
	}

	@Test void a01_hashAtLineStart() throws Exception {
		assertEquals("{a=1, b=2}", String.valueOf(read("# c\na = 1\n# c\nb = 2\n# c")));
	}

	@Test void a02_semicolonAtLineStart() throws Exception {
		assertEquals("{a=1, b=2}", String.valueOf(read("; c\na = 1\n; c\nb = 2\n; c")));
	}

	@Test void a03_semicolonLineThatLooksLikeKey() throws Exception {
		assertEquals("{a=1}", String.valueOf(read("; a = 2\na = 1\n;b=3\n")));
	}

	@Test void a04_indentedComments() throws Exception {
		assertEquals("{a=1}", String.valueOf(read("   ; c\n\t# c\na = 1\n")));
	}

	@Test void a05_headerBetweenAndTrailingComments() throws Exception {
		var ini = "; header\n# header 2\n[s]\n; between sections\nx = 1\n\n; before section\n[t]\ny = 2\n; trailing\n# trailing 2\n";
		var m = read(ini);
		assertEquals("{x=1}", String.valueOf(m.get("s")));
		assertEquals("{y=2}", String.valueOf(m.get("t")));
	}

	@Test void a06_inlineSemicolonStaysInValue() throws Exception {
		assertEquals("{url=a;b, c=x ; y}", String.valueOf(read("url=a;b\nc = x ; y\n")));
	}

	@Test void a07_inlineHashStillStripped() throws Exception {
		assertEquals("{a=1}", String.valueOf(read("a = 1 # note\n")));
	}

	@Test void a08_inlineSemicolonThenHash() throws Exception {
		assertEquals("{a=1;2}", String.valueOf(read("a = 1;2 # note\n")));
	}

	@Test void a09_quotedValuesIntact() throws Exception {
		assertEquals("{a=x;y, b=# z, c=; w}", String.valueOf(read("a = 'x;y'\nb = '# z'\nc = '; w'\n")));
		assertEquals("{a=x;y # not a comment}", String.valueOf(read("a = \"x;y # not a comment\"\n")));
	}

	@Test void a10_commentCharactersInsideStringsIntact() throws Exception {
		assertEquals("{a=x#y;z, b=p;q}", String.valueOf(read("a = 'x#y;z'\nb=p;q\n")));
	}

	@Test void a11_semicolonKvSeparatorDisablesSemicolonComments() throws Exception {
		var p = IniParser.create().kvSeparator(';').build();
		assertEquals("{a=1, b=2}", String.valueOf(read(p, "a;1\n; ignored\nb;2\n")));
		// '#' remains a comment.
		assertEquals("{a=1}", String.valueOf(read(p, "# c\na;1\n")));
	}

	@Test void a12_otherKvSeparatorKeepsSemicolonComments() throws Exception {
		var p = IniParser.create().kvSeparator('|').build();
		assertEquals("{a=1}", String.valueOf(read(p, "; c\na|1\n")));
	}

	@Test void a13_colonKeyValueAfterComment() throws Exception {
		assertEquals("{key=value}", String.valueOf(read("; c\nkey: value\n")));
	}

	@Test void a14_beanTarget() throws Exception {
		var b = IniParser.DEFAULT.read("; header\nname = Alice\n; mid\nage = 30\n# end\n", B.class);
		assertEquals("Alice", b.name);
		assertEquals(30, b.age);
	}

	public static class B {
		public String name;
		public int age;
	}

	@Test void a15_commentOnlyInput() throws Exception {
		assertEquals("{}", String.valueOf(read("; a\n# b\n")));
	}

	@Test void a16_serializerRoundTripKeepsSemicolonValue() throws Exception {
		var s = IniSerializer.DEFAULT.write(Map.of("a", "x;y"));
		assertEquals("{a=x;y}", String.valueOf(read(s)));
	}
}
