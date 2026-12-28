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
package org.apache.juneau.marshall.html;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;

/**
 * Tests for comment handling in the HTML parser.
 */
@SuppressWarnings({
	"java:S5976", // Each case reads as its own named scenario; a shared parameterization would hide the intent.
	"unchecked" // Parser returns Object; tests cast to List/String as needed.
})
class HtmlParser_Comments_Test {

	private static final HtmlParser PAR = HtmlParser.DEFAULT;

	private static List<String> list(String html) throws Exception {
		return (List<String>)PAR.read(html, List.class, String.class);
	}

	private static Object firstCell(String html) throws Exception {
		return ((List<Map<String,Object>>)PAR.read(html, List.class, Map.class)).get(0).get("a");
	}

	@Test void a01_headerCommentBeforeList() throws Exception {
		assertEquals(List.of("1", "2"), list("<!--c--><ul><li>1</li><li>2</li></ul>"));
	}

	@Test void a02_commentBetweenItems() throws Exception {
		assertEquals(List.of("1", "2"), list("<ul><li>1</li><!--c--><li>2</li></ul>"));
	}

	@Test void a03_trailingCommentInList() throws Exception {
		assertEquals(List.of("1", "2"), list("<ul><li>1</li><li>2</li><!--c--></ul>"));
	}

	@Test void a04_commentFirstChildOfLi() throws Exception {
		assertEquals(List.of("1", "2"), list("<ul><li><!--c-->1</li><li>2</li></ul>"));
	}

	@Test void a05_commentLeadingListChildren() throws Exception {
		assertEquals(List.of("1"), list("<ul><!--c--><li>1</li></ul>"));
	}

	@Test void a06_commentTrailingInLi() throws Exception {
		assertEquals(List.of("1"), list("<ul><li>1<!--c--></li></ul>"));
	}

	@Test void a07_commentFirstChildOfTd() throws Exception {
		var html = "<table _type='array'><tr><th>a</th></tr><tr><td><!--c-->1</td></tr></table>";
		assertEquals("1", String.valueOf(firstCell(html)));
	}

	@Test void a08_commentWithSurroundingWhitespaceInTd() throws Exception {
		var html = "<table _type='array'><tr><th>a</th></tr><tr><td> <!--c--> 1</td></tr></table>";
		assertEquals("1", String.valueOf(firstCell(html)));
	}

	@Test void a09_commentBeforeTypedElementInTd() throws Exception {
		var html = "<table _type='array'><tr><th>a</th></tr><tr><td><!--c--><number>1</number></td></tr></table>";
		assertEquals("1", String.valueOf(firstCell(html)));
	}

	@Test void a10_commentOnlyCellMatchesWhitespaceOnlyCell() throws Exception {
		var ws = "<table _type='array'><tr><th>a</th></tr><tr><td> </td></tr></table>";
		var cm = "<table _type='array'><tr><th>a</th></tr><tr><td><!--c--></td></tr></table>";
		assertNull(firstCell(ws));
		assertNull(firstCell(cm));
	}

	@Test void a11_commentCharsInsideStringLeftIntact() throws Exception {
		assertEquals(List.of("a<!--b-->c"), list("<ul><li>a&lt;!--b--&gt;c</li></ul>"));
	}

	@Test void a12_commentInsideStringElement() throws Exception {
		assertEquals("x", PAR.read("<string><!--c-->x</string>", String.class));
	}
}
