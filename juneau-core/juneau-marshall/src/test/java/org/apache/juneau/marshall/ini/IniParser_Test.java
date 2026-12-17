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
 * WITHOUT WARRANTIES OR CONDITIONS FOR A PARTICULAR PURPOSE.  See the
 * License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.juneau.marshall.ini;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link IniParser}.
 */
@SuppressWarnings({
	"unchecked"  // Unchecked cast required for generic test utility.
})
class IniParser_Test extends TestBase {

	//====================================================================================================
	// a - Simple flat parsing
	//====================================================================================================

	@Test
	void a01_simpleBean() throws Exception {
		var ini = "host = localhost\nport = 8080\ndebug = true";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "host,port,debug", "localhost,8080,true");
	}

	@Test
	void a02_nestedBean() throws Exception {
		var ini = "name = myapp\n\n[database]\nhost = localhost\nport = 5432";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "name,database{host,port}", "myapp,{localhost,5432}");
	}

	@Test
	void a03_nullValues() throws Exception {
		var ini = "name = Alice\nmiddle = null";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "name,middle", "Alice,<null>");
	}

	@Test
	void a04_quotedStrings() throws Exception {
		var ini = "a = 'hello'\nb = 'world'";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "a,b", "hello,world");
	}

	@Test
	void a05_numbersAndBooleans() throws Exception {
		var ini = "count = 42\nratio = 3.14\nflag = true";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "count,ratio,flag", "42,3.14,true");
	}

	@Test
	void a06_listOfStrings() throws Exception {
		var ini = "tags = ['a','b','c']";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "tags", "[a,b,c]");
	}

	@Test
	void a07_commentsIgnored() throws Exception {
		var ini = "# comment\nname = Alice\n# another";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "name", "Alice");
	}

	@Test
	void a08_blankLinesIgnored() throws Exception {
		var ini = "a = 1\n\n\nb = 2";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "a,b", "1,2");
	}

	@Test
	void a09_deeplyNestedBean() throws Exception {
		var ini = "name = John\n\n[employment]\ntitle = Engineer\n\n[employment/company]\nname = Acme\nticker = ACME";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "name,employment{title,company{name,ticker}}", "John,{Engineer,{Acme,ACME}}");
	}

	@Test
	void a10_emptyInput() throws Exception {
		var m = (Map<String,Object>) IniParser.DEFAULT.read("", Map.class, String.class, Object.class);
		assertNotNull(m);
		assertTrue(m.isEmpty());
	}

	@Test
	void a11_colonSeparator() throws Exception {
		var ini = "key: value";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "key", "value");
	}

	@Test
	void a12_noSpaceSeparator() throws Exception {
		var ini = "key=value";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "key", "value");
	}

	@Test
	void a13_topLevelCollectionThrows() {
		var ex = assertThrows(Exception.class, () ->
			IniParser.DEFAULT.read("[]", List.class, String.class));
		assertTrue(ex.getMessage().contains("not supported") || ex.getMessage().contains("bean")
			|| cns(ex).contains("Parse"));
	}

	//====================================================================================================
	// b - Malformed/edge-case input (IniParserSession#splitKeyValue / #readIniContent branches)
	//====================================================================================================

	@Test
	void b01_unterminatedSectionHeaderIgnored() throws Exception {
		// No closing ']' -- readIniContent's "end < 0" branch skips the line entirely (current section unchanged).
		var ini = "[section\nkey = value";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "key", "value");
		assertFalse(m.containsKey("section"));
	}

	@Test
	void b02_lineStartingWithEqualsIgnored() throws Exception {
		// splitKeyValue's "first == '='" guard rejects the line as not a key/value pair.
		var ini = "=badline\nkey = value";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "key", "value");
		assertSize(1, m);
	}

	@Test
	void b03_lineWithNoSeparatorIgnored() throws Exception {
		// No '=' or ':' present -- splitKeyValue's "idx < 1" guard rejects the line.
		var ini = "justtext\nkey = value";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "key", "value");
		assertSize(1, m);
	}

	@Test
	void b04_unknownBeanPropertyThrows() {
		var ini = "name = Alice\nfoo = bar";
		assertThrowsWithMessage(ParseException.class, "Unknown property 'foo'", () ->
			IniParser.DEFAULT.read(ini, IniRoundTrip_Test.Person.class));
	}

	@Test
	void b05_unknownBeanPropertyIgnoredWhenConfigured() throws Exception {
		var ini = "name = Alice\nage = 30\nfoo = bar";
		var p = IniParser.create().ignoreUnknownBeanProperties().build().read(ini, IniRoundTrip_Test.Person.class);
		assertBean(p, "name,age", "Alice,30");
	}

	@Test
	void b06_inlineCommentStrippedOutsideQuotesOnly() throws Exception {
		var ini = "a = 'has#hash'\nb = plain # comment";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertBean(m, "a,b", "has#hash,plain");
	}


	@Test
	void c01_manyFlatSectionsParseQuickly() throws Exception {
		var sb = new StringBuilder();
		for (var i = 0; i < 20_000; i++)
			sb.append("[s").append(i).append("]\nk = v\n");
		var start = System.nanoTime();
		var m = (Map<String,Object>) IniParser.DEFAULT.read(sb.toString(), Map.class, String.class, Object.class);
		assertEquals(20_000, m.size());
		assertTrue((System.nanoTime() - start) < 5_000_000_000L);
	}

	@Test
	void c02_nestedSectionsStillBuildTree() throws Exception {
		var ini = "[a]\nx = 1\n[a/b]\ny = 2\n[c/d]\nz = 3";
		var m = (Map<String,Object>) IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class);
		assertEquals("{a={x=1, b={y=2}}, c={d={z=3}}}", m.toString());
	}

	@Test
	void c03_deepSectionPathRejectedByDepthLimit() {
		var path = String.join("/", Collections.nCopies(600, "s"));
		var ini = "[" + path + "]\nk = v";
		assertThrowsWithMessage(ParseException.class, "Maximum parse depth exceeded", () ->
			IniParser.DEFAULT.read(ini, Map.class, String.class, Object.class));
	}

	public static class Z01_Leaf {
		public int v;
	}

	public static class Z01_Mid {
		static int created;
		public Z01_Leaf leaf;

		public Z01_Mid() {
			created++;
		}
	}

	public static class Z01_Top {
		public Z01_Mid mid;
	}

	@Test
	void z01_nestedBeanPopulatedOncePerLevel() throws Exception {
		var sb = new StringBuilder("[mid]\nx = 1\n[mid/leaf]\nv = 7\n");
		for (var i = 0; i < 30; i++)
			sb.append("[mid/leaf/extra").append(i).append("]\nk = 1\n");
		Z01_Mid.created = 0;
		var top = IniParser.create().ignoreUnknownBeanProperties().build().read(sb.toString(), Z01_Top.class);
		assertEquals(7, top.mid.leaf.v);
		assertEquals(1, Z01_Mid.created);
	}
}
