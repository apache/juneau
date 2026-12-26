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
package org.apache.juneau.console.test;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"java:S1192" // Markup fixtures and expected values repeat across tests and read more clearly inline than as constants.
})
class A11yDom_Test extends TestBase {

	private static A11yDom.El first(A11yDom.El root, String tag) {
		return root.descendants().stream().filter(e -> eq(e.tag, tag)).findFirst().orElseThrow();
	}

	@Test void a01_parsesNestingAndAttributes() {
		var root = A11yDom.parse("<div id=\"a\" class='x y'><button type=button disabled>Go</button></div>");
		var div = first(root, "div");
		assertEquals("a", div.attr("id"));
		assertEquals("x y", div.attr("class"));
		var b = first(root, "button");
		assertEquals("button", b.attr("type"));
		assertTrue(b.has("disabled"));
		assertSame(div, b.parent);
	}

	@Test void a02_voidElementsDoNotNest() {
		var root = A11yDom.parse("<p>a<br>b<img alt=\"i\" src=x><input type=text>c</p>");
		var p = first(root, "p");
		assertEquals("a b i c", p.text().replace("  ", " "));
	}

	@Test void a03_commentsAndDoctypeAreSkipped() {
		var root = A11yDom.parse("<!DOCTYPE html><!-- <button>no</button> --><b>x</b>");
		assertEquals(1, root.descendants().size());
		assertEquals("x", root.text());
	}

	@Test void a04_scriptAndStyleBodiesAreRaw() {
		var root = A11yDom.parse("<script>if (a < b) { x = '<button>'; }</script><i>t</i>");
		assertEquals(2, root.descendants().size());
		assertEquals("t", root.text());
	}

	@Test void a05_quotedGreaterThanInAttribute() {
		var root = A11yDom.parse("<a href=\"/x\" title=\"a > b\">link</a>");
		assertEquals("a > b", first(root, "a").attr("title"));
		assertEquals("link", root.text());
	}

	@Test void a06_entitiesAreDecoded() {
		assertEquals("a & b < c d", A11yDom.parse("<p>a &amp; b &lt; c&nbsp;d</p>").text());
		assertEquals("A", A11yDom.parse("<p>&#65;</p>").text());
	}

	@Test void a07_unclosedTagsAreTolerated() {
		var root = A11yDom.parse("<ul><li>one<li>two</ul><p>after</p>");
		assertEquals("after", first(root, "p").text());
	}

	@Test void a08_textSkipsHiddenSubtrees() {
		var root = A11yDom.parse("<button>Go<span aria-hidden=\"true\">X</span><span hidden>Y</span></button>");
		assertEquals("Go", first(root, "button").text());
	}

	@Test void a09_imgAltAndSvgTitleCountAsText() {
		assertEquals("Logo", A11yDom.parse("<a href=x><img alt=\"Logo\" src=y></a>").text());
		assertEquals("Chart", A11yDom.parse("<svg><title>Chart</title><g></g></svg>").text());
	}

	@Test void a10_hiddenChecksAncestors() {
		var root = A11yDom.parse("<div aria-hidden=\"true\"><button>x</button></div><button>y</button>");
		var buttons = root.descendants().stream().filter(e -> eq(e.tag, "button")).toList();
		assertTrue(buttons.get(0).hidden());
		assertFalse(buttons.get(1).hidden());
	}

	@Test void a11_roleIsFirstLowercaseToken() {
		assertEquals("button", first(A11yDom.parse("<div role=\"Button other\"></div>"), "div").role());
		assertNull(first(A11yDom.parse("<div></div>"), "div").role());
	}

	@Test void a12_snippetIsTruncated() {
		var el = first(A11yDom.parse("<button class=\"" + "x".repeat(200) + "\">a</button>"), "button");
		assertTrue(el.snippet().length() <= 80);
		assertTrue(el.snippet().endsWith("..."));
	}

	@Test void a13_textExcludingTags() {
		var root = A11yDom.parse("<label>Name <input value=\"v\"><select><option>One</option></select></label>");
		assertEquals("Name", first(root, "label").text(Set.of("input", "select", "textarea", "option")));
	}

	@Test void a08_outOfRangeNumericReferencesBecomeReplacementCharacters() {
		assertEquals("\uFFFD", A11yDom.parse("<p>&#99999999999;</p>").text());
		assertEquals("\uFFFD", A11yDom.parse("<p>&#x110000;</p>").text());
		assertEquals("\uFFFD", A11yDom.parse("<p>&#0;</p>").text());
		assertEquals("\uFFFD", A11yDom.parse("<p>&#xD800;</p>").text());
		assertEquals("\uFFFD", A11yDom.parse("<p>&#1a;</p>").text());
		assertEquals("A", A11yDom.parse("<p>&#x41;</p>").text());
	}

	@Test void a09_attrsParsesStartTagText() {
		var a = A11yDom.attrs(" data-lang=\"fr\" lang='en' hidden");
		assertEquals("fr", a.get("data-lang"));
		assertEquals("en", a.get("lang"));
		assertEquals("", a.get("hidden"));
	}
}
