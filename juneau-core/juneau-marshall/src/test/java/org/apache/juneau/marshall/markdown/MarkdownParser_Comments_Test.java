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
package org.apache.juneau.marshall.markdown;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for leading HTML comment handling in the Markdown parsers.
 */
@SuppressWarnings({
	"unchecked" // Parser returns Object; tests cast as needed.
})
class MarkdownParser_Comments_Test {

	public static class A {
		public String name;
		public int age;
	}

	private static final String TABLE = "| name | age |\n|---|---|\n| Alice | 30 |\n| Bob | 40 |";

	private static void checkTable(List<A> r) {
		assertEquals(2, r.size());
		assertEquals("Alice", r.get(0).name);
		assertEquals(40, r.get(1).age);
	}

	private static List<A> table(MarkdownParser p, String md) throws Exception {
		return (List<A>)p.read(md, List.class, A.class);
	}

	@Test void a01_baselineNoComment() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, TABLE));
	}

	@Test void a02_singleLineComment() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "<!-- header -->\n" + TABLE));
	}

	@Test void a03_multiLineComment() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "<!--\nline one\nline two\n-->\n" + TABLE));
	}

	@Test void a04_multipleComments() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "<!-- a -->\n<!-- b -->\n" + TABLE));
	}

	@Test void a05_blankSeparatedComments() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "\n<!-- a -->\n\n<!-- b -->\n\n" + TABLE));
	}

	@Test void a06_remainderAfterClose() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "<!-- a --> " + TABLE));
	}

	@Test void a07_unterminatedThrows() {
		var e = assertThrows(ParseException.class, () -> table(MarkdownParser.DEFAULT, "<!-- a\n" + TABLE));
		assertTrue(e.getMessage().contains("Unterminated HTML comment starting at line 1"), e.getMessage());
	}

	@Test void a08_commentBeforeList() throws Exception {
		var r = (List<String>)MarkdownParser.DEFAULT.read("<!-- c -->\n- a\n- b", List.class, String.class);
		assertEquals(List.of("a", "b"), r);
	}

	@Test void a09_commentBeforePlainText() throws Exception {
		assertEquals("hello", MarkdownParser.DEFAULT.read("<!-- c -->\nhello", String.class));
	}

	@Test void a10_commentOnlyInput() throws Exception {
		assertEquals("", MarkdownParser.DEFAULT.read("<!-- c -->", String.class));
	}

	@Test void a11_commentBetweenTableRowsIgnored() throws Exception {
		checkTable(table(MarkdownParser.DEFAULT, "| name | age |\n|---|---|\n| Alice | 30 |\n<!-- c -->\n| Bob | 40 |\n<!-- end -->"));
	}

	@Test void a12_commentInsideCellKeptAsText() throws Exception {
		var r = table(MarkdownParser.DEFAULT, "| name | age |\n|---|---|\n| a<!-- c -->b | 30 |");
		assertEquals("a<!-- c -->b", r.get(0).name);
	}

	@Test void a13_commentInsideListItemKept() throws Exception {
		var r = (List<String>)MarkdownParser.DEFAULT.read("- a <!-- c -->\n- b", List.class, String.class);
		assertEquals("a <!-- c -->", r.get(0));
	}

	@Test void b01_docParserSingleLine() throws Exception {
		var r = MarkdownDocParser.DEFAULT.read("<!-- c -->\n| Property | Value |\n|---|---|\n| name | Alice |\n| age | 30 |", A.class);
		assertEquals("Alice", r.name);
		assertEquals(30, r.age);
	}

	@Test void b02_docParserMultiLineAndMultiple() throws Exception {
		var r = MarkdownDocParser.DEFAULT.read("<!--\nx\n-->\n\n<!-- y -->\n| Property | Value |\n|---|---|\n| name | Alice |\n| age | 30 |", A.class);
		assertEquals("Alice", r.name);
	}

	@Test void b03_docParserTableFragment() throws Exception {
		checkTable((List<A>)MarkdownDocParser.DEFAULT.read("<!-- c -->\n" + TABLE, List.class, A.class));
	}

	@Test void b04_docParserUnterminatedThrows() {
		assertThrows(ParseException.class, () -> MarkdownDocParser.DEFAULT.read("<!-- c\n| Property | Value |", A.class));
	}
}
