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
package org.apache.juneau.marshall.json;

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.stream.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the {@code allowComments} setting on {@link JsonParser}.
 */
class JsonParser_Comments_Test extends TestBase {

	private static final JsonParser ON = JsonParser.create().allowComments().build();
	private static final JsonParser OFF = JsonParser.create().build();

	//-----------------------------------------------------------------------------------------------------------------
	// Setting on: comments accepted
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_headerComments() throws Exception {
		assertEquals(1, ON.read("// header\n{\"a\":1}", JsonMap.class).get("a"));
		assertEquals(1, ON.read("/* header */ {\"a\":1}", JsonMap.class).get("a"));
		assertEquals(1, ON.read("/* one\n two */\n// three\n{\"a\":1}", JsonMap.class).get("a"));
	}

	@Test void a02_commentsBetweenValues() throws Exception {
		var m = ON.read("{/*a*/\"a\"/*b*/:/*c*/1/*d*/,// e\n\"b\"://f\n2/*g*/}", JsonMap.class);
		assertEquals(1, m.get("a"));
		assertEquals(2, m.get("b"));
		var l = ON.read("[1/*x*/,// y\n2]", List.class, Integer.class);
		assertEquals(List.of(1, 2), l);
	}

	@Test void a03_trailingComments() throws Exception {
		assertEquals(1, ON.read("{\"a\":1} // trailer", JsonMap.class).get("a"));
		assertEquals(1, ON.read("{\"a\":1} /* trailer */", JsonMap.class).get("a"));
	}

	@Test void a04_commentCharactersInsideStringsLeftIntact() throws Exception {
		var m = ON.read("{\"a\":\"// not /* a */ comment\",\"b\":\"http://x\"}", JsonMap.class);
		assertEquals("// not /* a */ comment", m.get("a"));
		assertEquals("http://x", m.get("b"));
	}

	@Test void a05_unterminatedBlockComment() {
		assertThrowsWithMessage(ParseException.class, "Open ended comment", () -> ON.read("{\"a\":1 /* never closed", JsonMap.class));
	}

	@Test void a06_slashNotFollowedBySlashOrStar() {
		assertThrowsWithMessage(ParseException.class, "Open ended comment", () -> ON.read("{\"a\":1/x}", JsonMap.class));
	}

	@Test void a07_blockCommentEndingInMultipleStars() throws Exception {
		assertEquals(1, ON.read("/* banner **/ {\"a\":1}", JsonMap.class).get("a"));
		assertEquals(1, ON.read("/**/ {\"a\":1}", JsonMap.class).get("a"));
		assertEquals(1, ON.read("/*****/ {\"a\":1}", JsonMap.class).get("a"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Setting off (default): comments rejected
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_offRejectsHeaderComment() {
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> OFF.read("// header\n{\"a\":1}", JsonMap.class));
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> OFF.read("/* header */{\"a\":1}", JsonMap.class));
	}

	@Test void b02_offRejectsCommentBetweenValues() {
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> OFF.read("{\"a\":/*c*/1}", JsonMap.class));
	}

	@Test void b03_offLeavesStringsAlone() throws Exception {
		assertEquals("// x", OFF.read("{\"a\":\"// x\"}", JsonMap.class).get("a"));
	}

	@Test void b04_defaultIsOff() {
		assertFalse(JsonParser.DEFAULT.getSession().isAllowComments());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// validateEnd interaction
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_offOff() throws Exception {
		var p = JsonParser.create().build();
		assertEquals(1, p.read("{\"a\":1} /* x */", JsonMap.class).get("a"));
		assertEquals(1, p.read("{\"a\":1} garbage", JsonMap.class).get("a"));
	}

	@Test void c02_offOn() {
		var p = JsonParser.create().validateEnd().build();
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> p.read("{\"a\":1} /* x */", JsonMap.class));
		assertThrowsWithMessage(ParseException.class, "Remainder after parse", () -> p.read("{\"a\":1} garbage", JsonMap.class));
	}

	@Test void c03_onOff() throws Exception {
		var p = JsonParser.create().allowComments().build();
		assertEquals(1, p.read("{\"a\":1} /* x */", JsonMap.class).get("a"));
		assertEquals(1, p.read("{\"a\":1} garbage", JsonMap.class).get("a"));
	}

	@Test void c04_onOn() throws Exception {
		var p = JsonParser.create().allowComments().validateEnd().build();
		assertEquals(1, p.read("{\"a\":1} /* x */ // y\n", JsonMap.class).get("a"));
		assertThrowsWithMessage(ParseException.class, "Remainder after parse", () -> p.read("{\"a\":1} /* x */ garbage", JsonMap.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Configuration: annotation, property, builder, hash key
	//-----------------------------------------------------------------------------------------------------------------

	static VarResolverSession sr = VarResolver.create().vars(XVar.class).build().createSession();

	@JsonConfig(allowComments="${X:true}")
	static class A {}
	static ClassInfo a = ClassInfo.of(A.class);

	@JsonConfig()
	static class B {}
	static ClassInfo b = ClassInfo.of(B.class);

	@Test void d01_annotation() {
		var al = AnnotationWorkList.of(sr, rstream(a.getAnnotations()));
		var x = JsonParser.create().apply(al).build().getSession();
		assertTrue(x.isAllowComments());
	}

	@Test void d02_annotationNoValue() {
		var al = AnnotationWorkList.of(sr, rstream(b.getAnnotations()));
		var x = JsonParser.create().apply(al).build().getSession();
		assertFalse(x.isAllowComments());
	}

	@Test void d03_sessionProperty() throws Exception {
		var s = JsonParser.DEFAULT.createSession().property("allowComments", true).build();
		assertEquals(1, s.read("/* x */{\"a\":1}", JsonMap.class).get("a"));
		var s2 = JsonParser.DEFAULT.createSession().property("JsonParserSession.allowComments", "true").build();
		assertEquals(1, s2.read("/* x */{\"a\":1}", JsonMap.class).get("a"));
	}

	@Test void d04_hashKeyDiffersOnOff() {
		assertNotEquals(JsonParser.create().allowComments(true).hashKey(), JsonParser.create().allowComments(false).hashKey());
		assertNotSame(JsonParser.create().allowComments(true).build(), JsonParser.create().allowComments(false).build());
	}

	@Test void d05_copyPreservesSetting() {
		assertTrue(JsonParser.create().allowComments().copy().build().getSession().isAllowComments());
		assertTrue(ON.copy().build().getSession().isAllowComments());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Wrapper attribute
	//-----------------------------------------------------------------------------------------------------------------

	@Json(wrapperAttr="w")
	public static class Wrapped {
		public int x;
	}

	@Test void e01_wrapperAttrEndComment() throws Exception {
		var w = ON.read("{\"w\":{\"x\":1} /* c */ }", Wrapped.class);
		assertEquals(1, w.x);
		assertThrowsWithMessage(ParseException.class, "Javascript comment detected", () -> OFF.read("{\"w\":{\"x\":1} /* c */ }", Wrapped.class));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Token reader honors the setting
	//-----------------------------------------------------------------------------------------------------------------

	@Test void f01_tokenReaderStrictByDefault() throws Exception {
		try (var r = OFF.readTokens("/* c */ {}")) {
			assertThrowsWithMessage(ParseException.class, "Javascript comment detected", r::next);
		}
		try (var r = OFF.readTokens("{\"a\":1 // c\n}")) {
			assertEquals(TokenType.START_OBJECT, r.next());
			assertEquals(TokenType.FIELD_NAME, r.next());
			assertEquals(TokenType.VALUE_NUMBER, r.next());
			assertThrowsWithMessage(ParseException.class, "Javascript comment detected", r::next);
		}
	}

	@Test void f02_tokenReaderLenientWhenAllowed() throws Exception {
		try (var r = ON.readTokens("/* c */ {\"a\"// x\n:1}")) {
			assertEquals(TokenType.START_OBJECT, r.next());
			assertEquals(TokenType.FIELD_NAME, r.next());
			assertEquals(TokenType.VALUE_NUMBER, r.next());
			assertEquals(TokenType.END_OBJECT, r.next());
			assertEquals(TokenType.END_OF_STREAM, r.next());
		}
	}

	@Test void f03_tokenReaderUnterminatedBlock() throws Exception {
		try (var r = ON.readTokens("/* c {}")) {
			assertThrowsWithMessage(ParseException.class, "Unterminated block comment", r::next);
		}
	}

	@Test void f04_standaloneConstructorsStrictUnlessSettingEnabled() throws Exception {
		try (var pipe = new ParserPipe("/* c */ []"); var r = new JsonTokenReader(pipe)) {
			assertThrowsWithMessage(ParseException.class, "Javascript comment detected", r::next);
		}
		try (var pipe = new ParserPipe("/* c */ []"); var r = new JsonTokenReader(pipe, new JsonTokenReader.Settings(false))) {
			assertThrowsWithMessage(ParseException.class, "Javascript comment detected", r::next);
		}
		try (var pipe = new ParserPipe("/* c */ []"); var r = new JsonTokenReader(pipe, new JsonTokenReader.Settings(false, true))) {
			assertEquals(TokenType.START_ARRAY, r.next());
		}
	}
}
