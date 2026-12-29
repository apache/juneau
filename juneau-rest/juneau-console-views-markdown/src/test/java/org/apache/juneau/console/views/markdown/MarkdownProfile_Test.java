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
package org.apache.juneau.console.views.markdown;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Behavioural tests for {@link MarkdownProfile}: the short-text {@code NOTES} subset, and that {@code DOCUMENT} is
 * unchanged.
 */
class MarkdownProfile_Test extends TestBase {

	private static final CommonmarkMarkdownRenderer NOTES = new CommonmarkMarkdownRenderer(MarkdownProfile.NOTES);
	private static final CommonmarkMarkdownRenderer DOCUMENT = new CommonmarkMarkdownRenderer(MarkdownProfile.DOCUMENT);

	private static void assertContains(String html, String expected) {
		assertTrue(html.contains(expected), () -> "expected [" + expected + "] in:\n" + html);
	}

	private static void assertNotContains(String html, String unexpected) {
		assertFalse(html.contains(unexpected), () -> "did not expect [" + unexpected + "] in:\n" + html);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a) What NOTES renders
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_boldAndItalics() {
		assertEquals("<p><strong>bold</strong> and <em>soft</em></p>\n", NOTES.toHtml("**bold** and *soft*"));
	}

	@Test void a02_bulletList() {
		assertEquals("<ul>\n<li>one</li>\n<li>two</li>\n</ul>\n", NOTES.toHtml("- one\n- two"));
	}

	@Test void a03_numberedList() {
		assertEquals("<ol>\n<li>one</li>\n<li>two</li>\n</ol>\n", NOTES.toHtml("1. one\n2. two"));
	}

	@Test void a04_nestedList() {
		var html = NOTES.toHtml("- one\n  - inner\n- two");
		assertContains(html, "<li>one\n<ul>\n<li>inner</li>\n</ul>\n</li>");
		assertContains(html, "<li>two</li>");
	}

	@Test void a05_link_opensInNewTabWithRel() {
		var html = NOTES.toHtml("see [the deal](/console/deals/12/summary)");
		assertContains(html, "<a href=\"/console/deals/12/summary\" rel=\"noopener noreferrer\" target=\"_blank\">the deal</a>");
	}

	@Test void a06_paragraphs() {
		assertEquals("<p>one</p>\n<p>two</p>\n", NOTES.toHtml("one\n\ntwo"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b) What NOTES shows as text
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_heading() {
		var html = NOTES.toHtml("# Title");
		assertNotContains(html, "<h1");
		assertContains(html, "# Title");
	}

	@Test void b02_image_becomesAltText() {
		var html = NOTES.toHtml("before ![a cat](https://x/cat.png) after");
		assertNotContains(html, "<img");
		assertEquals("<p>before a cat after</p>\n", html);
	}

	@Test void b03_table() {
		var html = NOTES.toHtml("| A | B |\n| --- | --- |\n| 1 | 2 |");
		assertNotContains(html, "<table");
		assertContains(html, "| A | B |");
	}

	@Test void b04_fencedCode() {
		var html = NOTES.toHtml("```\ncode();\n```");
		assertNotContains(html, "<pre");
		assertContains(html, "code();");
	}

	@Test void b05_blockQuote() {
		var html = NOTES.toHtml("> quoted");
		assertNotContains(html, "<blockquote");
		assertContains(html, "&gt; quoted");
	}

	@Test void b06_rawInlineHtml() {
		var html = NOTES.toHtml("a <b>bold</b> b");
		assertNotContains(html, "<b>");
		assertContains(html, "&lt;b&gt;");
	}

	@Test void b07_rawHtmlBlock() {
		var html = NOTES.toHtml("<script>alert(1)</script>");
		assertNotContains(html, "<script");
		assertContains(html, "&lt;script&gt;");
	}

	@Test void b08_imageHandlerAttribute() {
		var html = NOTES.toHtml("<img src=x onerror=alert(1)>");
		assertNotContains(html, "<img");
		assertContains(html, "&lt;img");
	}

	@Test void b09_thematicBreak() {
		assertNotContains(NOTES.toHtml("one\n\n---\n\ntwo"), "<hr");
	}

	@Test void b10_indentedCode() {
		assertNotContains(NOTES.toHtml("para\n\n    indented"), "<pre");
	}

	@Test void b11_javascriptLink_hrefDropped() {
		var html = NOTES.toHtml("[x](javascript:alert(1))");
		assertNotContains(html, "javascript:");
		assertNotContains(html, "href=");
	}

	@Test void b12_dataLink_hrefDropped() {
		var html = NOTES.toHtml("[x](data:text/html;base64,AAAA)");
		assertNotContains(html, "data:");
		assertNotContains(html, "href=");
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c) Input cap and constructor
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_atCap_accepted() {
		assertDoesNotThrow(() -> NOTES.toHtml("a".repeat(CommonmarkMarkdownRenderer.NOTES_MAX_LENGTH)));
	}

	@Test void c02_overCap_rejected() {
		var big = "a".repeat(CommonmarkMarkdownRenderer.NOTES_MAX_LENGTH + 1);
		assertThrows(IllegalArgumentException.class, () -> NOTES.toHtml(big));
	}

	@Test void c03_documentHasNoCap() {
		assertDoesNotThrow(() -> DOCUMENT.toHtml("a".repeat(CommonmarkMarkdownRenderer.NOTES_MAX_LENGTH + 1)));
	}

	@Test void c04_nullProfile_rejected() {
		assertThrows(IllegalArgumentException.class, () -> new CommonmarkMarkdownRenderer(null));
	}

	@Test void c05_null_rejected() {
		assertThrows(IllegalArgumentException.class, () -> NOTES.toHtml(null));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d) DOCUMENT is unchanged
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_documentMatchesDefaultConstructor() {
		var plain = new CommonmarkMarkdownRenderer();
		var inputs = new String[]{
			"Hello world.", "# Runbook", "- one\n- two", "```\ncode();\n```", "*hi* [y](https://x)",
			"| A | B |\n| --- | --- |\n| 1 | 2 |", "![alt](https://x/y.png)", "<script>x</script>", "[x](javascript:alert(1))"
		};
		for (var in : inputs)
			assertEquals(plain.toHtml(in), DOCUMENT.toHtml(in), in);
	}

	@Test void d02_documentKeepsHeadingsTablesAndImages() {
		assertContains(DOCUMENT.toHtml("# H"), "<h1>H</h1>");
		assertContains(DOCUMENT.toHtml("| A |\n| --- |\n| 1 |"), "<table>");
		assertContains(DOCUMENT.toHtml("![a](https://x/y.png)"), "<img");
	}

	@Test void d03_documentLinksHaveNoTarget() {
		assertEquals("<p><a href=\"https://x\">y</a></p>\n", DOCUMENT.toHtml("[y](https://x)"));
	}
}
