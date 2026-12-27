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
package org.apache.juneau.console.views;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.views.StringLiteralScanner.*;
import org.junit.jupiter.api.*;

/**
 * Pins the syntactic classification rules of {@link StringLiteralScanner} on synthetic snippets, so the ratchet in
 * {@link ShippedJs_StringLiteral_Test} cannot drift because the scanner changed meaning.
 */
class StringLiteralScanner_Test extends TestBase {

	private static int count(String js, Group group) {
		return (int)StringLiteralScanner.scan(js).stream().filter(h -> h.group() == group).count();
	}

	private static List<Hit> hits(String js) {
		return StringLiteralScanner.scan(js);
	}

	@Test void a01_textContentAssignment_isSink() {
		assertEquals(1, count("el.textContent = \"Save\";", Group.SINK));
	}

	@Test void a02_constantReachingSink_countsOnceOnTheConstLine() {
		var js = "const L = \"Copy link\";\nel.textContent = L;\nel.title = L;";
		var h = hits(js);
		assertEquals(1, h.stream().filter(x -> x.group() == Group.SINK && x.literal().equals("Copy link")).count());
		assertEquals(1, h.get(0).line());
	}

	@Test void a03_constantReachingThrow_isDeveloperNotSink() {
		var js = "const M = {a:\"bad thing\"}; throw new Error(M.a);";
		assertEquals(1, count(js, Group.DEVELOPER));
		assertEquals(0, count(js, Group.SINK));
	}

	@Test void a04_failCall_isDeveloperAndErrorCodeIsIgnored() {
		assertEquals(1, count("fail(doc, \"E-JS-9\", \"Bad thing\");", Group.DEVELOPER));
	}

	@Test void a05_catalogCall_isNeverCounted() {
		var js = "el.textContent = t(\"juneau.a.b\", \"Copy link\");\nel.title = tn(\"juneau.a.c\", n, {one:\"a row\", other:\"rows\"});";
		assertEquals(List.of(), hits(js));
	}

	@Test void a06_setAttributeAriaLabel_isSink() {
		assertEquals(1, count("btn.setAttribute(\"aria-label\", \"Close\");", Group.SINK));
		assertEquals(0, count("btn.setAttribute(\"class\", \"juneau btn\");", Group.SINK));
	}

	@Test void a07_htmlAttributeText_isSink() {
		assertEquals(1, count("var s = `<button aria-label=\"Close\">`;", Group.SINK));
		assertEquals(0, count("var s = `<button aria-label=\"${x}\">`;", Group.SINK));
	}

	@Test void a08_commentOnly_isZero() {
		assertEquals(List.of(), hits("// el.textContent = \"Save\"\n/* el.title = \"Save it\" */\nvar x = 1;"));
	}

	@Test void a09_objectPropertyLabel_isSink() {
		assertEquals(1, count("foo({ label: \"Views\", id: \"views\" });", Group.SINK));
	}

	@Test void a10_multiWordProse_outsideSink_isProse() {
		assertEquals(1, count("var s = \"Nothing to show here\";", Group.PROSE));
		assertEquals(0, count("var s = \"Nothing\";", Group.PROSE));
		assertEquals(0, count("el.className = \"juneau-card is-open\";", Group.PROSE));
		assertEquals(0, count("el.querySelector(\"div.card span\");", Group.PROSE));
	}

	@Test void a11_regexAndTemplateExpressions_dontConfuseTheLexer() {
		var js = "var r = /\"[a-z]+ x/g; el.textContent = `${a ? \"Yes\" : \"No\"} done`;";
		assertEquals(3, count(js, Group.SINK));
	}

	@Test void a12_functionReturningLiterals_boundToSinkConstant() {
		var js = "const A = { one: function (n) { return \"Searching \" + n; }, two: \"Link copied\" };\nannounce(A.one(1));";
		assertEquals(2, count(js, Group.SINK));
	}
}
