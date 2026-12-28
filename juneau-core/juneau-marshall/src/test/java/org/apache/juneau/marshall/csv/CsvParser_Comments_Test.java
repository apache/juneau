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
package org.apache.juneau.marshall.csv;

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.commons.svl.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the {@link CsvParser.Builder#commentPrefix(String)} setting.
 */
@SuppressWarnings({
	"unchecked", // read() into List.class returns a raw List
	"resource" // Readers are in-memory fixtures.
})
class CsvParser_Comments_Test extends TestBase {

	private static final CsvParser HASH = CsvParser.create().commentPrefix("#").build();

	private static String rows(CsvParser p, String csv) throws Exception {
		return String.valueOf((List<Map<String,String>>)p.read(csv, List.class, Map.class));
	}

	private static String rows(String csv) throws Exception {
		return rows(HASH, csv);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - Basic behaviour
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_defaultOff_hashRowIsData() throws Exception {
		assertEquals("[{a=#x, b=1}]", rows(CsvParser.DEFAULT, "a,b\n#x,1\n"));
		assertNull(CsvParser.DEFAULT.getCommentPrefix());
	}

	@Test void a02_headerComment() throws Exception {
		assertEquals("[{a=1, b=2}]", rows("# header comment\n# another\na,b\n1,2\n"));
	}

	@Test void a03_commentBetweenValues() throws Exception {
		assertEquals("[{a=1, b=2}, {a=3, b=4}]", rows("a,b\n1,2\n# in the middle\n3,4\n"));
	}

	@Test void a04_trailingComment() throws Exception {
		assertEquals("[{a=1, b=2}]", rows("a,b\n1,2\n# trailing\n"));
	}

	@Test void a05_trailingCommentWithoutNewline() throws Exception {
		assertEquals("[{a=1, b=2}]", rows("a,b\n1,2\n# trailing"));
	}

	@Test void a06_commentCharactersInsideStringsLeftIntact() throws Exception {
		// Mid-row prefix is data; a quoted first cell is data; a prefix inside a quoted field is data.
		assertEquals("[{a=x#y, b=# z}]", rows("a,b\nx#y,# z\n"));
		assertEquals("[{a=#x, b=1}]", rows("a,b\n\"#x\",1\n"));
		assertEquals("[{a=#in quotes, b=1}]", rows("a,b\n\"#in quotes\",1\n"));
	}

	@Test void a07_leadingWhitespaceIsNotSkipped() throws Exception {
		assertEquals("[{a=  # x, b=1}]", rows("a,b\n  # x,1\n"));
	}

	@Test void a08_prefixInsideMultiLineQuotedFieldIsData() throws Exception {
		assertEquals("[{a=line1\n# not a comment\nline3, b=1}]", rows("a,b\n\"line1\n# not a comment\nline3\",1\n"));
	}

	@Test void a09_multiCharPrefix() throws Exception {
		var p = CsvParser.create().commentPrefix("//").build();
		assertEquals("[{a=1, b=2}, {a=/x, b=3}, {a=/, b=4}]", rows(p, "// c\na,b\n1,2\n// c\n/x,3\n/,4\n"));
		// A lone "/" at EOF is a partial prefix match and is data.
		assertEquals("[{a=1, b=2}, {a=/, b=null}]", rows(p, "a,b\n1,2\n/"));
	}

	@Test void a10_blankVersusComment() throws Exception {
		assertEquals("[{a=1, b=2}, {a=3, b=4}]", rows("\n#\n\na,b\n\n1,2\n#\n\n3,4\n"));
	}

	@Test void a11_crlf() throws Exception {
		assertEquals("[{a=1, b=2}, {a=3, b=4}]", rows("# c\r\na,b\r\n1,2\r\n# c\r\n3,4\r\n"));
	}

	@Test void a12_loneCr() throws Exception {
		assertEquals("[{a=1, b=2}, {a=3, b=4}]", rows("# c\ra,b\r1,2\r# c\r3,4\r"));
	}

	@Test void a13_onlyComments() throws Exception {
		assertNull(HASH.read("# a\n# b\n", List.class, Map.class));
	}

	@Test void a14_beanTarget() throws Exception {
		var l = (List<A>)HASH.read("# c\nname,age\nx,1\n# c\ny,2\n", List.class, A.class);
		assertEquals(2, l.size());
		assertEquals("y", l.get(1).name);
		assertEquals(2, l.get(1).age);
	}

	public static class A {
		public String name;
		public int age;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - Builder
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_nullAndEmptyDisable() throws Exception {
		assertNull(CsvParser.create().commentPrefix(null).build().getCommentPrefix());
		assertNull(CsvParser.create().commentPrefix("").build().getCommentPrefix());
		assertEquals("[{a=#x}]", rows(CsvParser.create().commentPrefix("#").commentPrefix("").build(), "a\n#x\n"));
	}

	@Test void b02_rejectsLineTerminators() {
		var b = CsvParser.create();
		assertThrows(IllegalArgumentException.class, () -> b.commentPrefix("#\n"));
		assertThrows(IllegalArgumentException.class, () -> b.commentPrefix("\r"));
	}

	@Test void b03_rejectsQuoteStart() {
		var b = CsvParser.create();
		assertThrows(IllegalArgumentException.class, () -> b.commentPrefix("\"#"));
	}

	@Test void b04_rejectsOverlong() {
		var b = CsvParser.create();
		var ok = "x".repeat(16);
		var tooLong = "x".repeat(17);
		assertDoesNotThrow(() -> b.commentPrefix(ok));
		assertThrows(IllegalArgumentException.class, () -> b.commentPrefix(tooLong));
	}

	@Test void b05_hashKeyAndCopy() {
		var on = CsvParser.create().commentPrefix("#");
		assertNotEquals(CsvParser.create().hashKey(), on.hashKey());
		assertNotEquals(CsvParser.create().commentPrefix(";").hashKey(), on.hashKey());
		assertEquals("#", on.copy().build().getCommentPrefix());
		assertEquals("#", on.build().copy().build().getCommentPrefix());
		assertNotSame(CsvParser.DEFAULT, on.build());
	}

	@Test void b06_session() throws Exception {
		var s = HASH.createSession().build();
		assertEquals("[{a=1}]", String.valueOf((List<Map<String,String>>)s.read("# c\na\n1\n", List.class, Map.class)));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - Annotation
	//-----------------------------------------------------------------------------------------------------------------

	static VarResolverSession sr = VarResolver.create().vars(XVar.class).build().createSession();

	@CsvConfig(commentPrefix="${X:#}")
	static class C {}
	static ClassInfo c = ClassInfo.of(C.class);

	@Test void c01_annotation() throws Exception {
		var al = AnnotationWorkList.of(sr, rstream(c.getAnnotations()));
		var p = CsvParser.create().apply(al).build();
		assertEquals("#", p.getCommentPrefix());
		assertEquals("[{a=1}]", rows(p, "# c\na\n1\n"));
	}

	@CsvConfig
	static class D {}
	static ClassInfo d = ClassInfo.of(D.class);

	@Test void c02_annotationDefaultLeavesDisabled() {
		var al = AnnotationWorkList.of(sr, rstream(d.getAnnotations()));
		assertNull(CsvParser.create().apply(al).build().getCommentPrefix());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - CsvReader
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_readerOverload() throws Exception {
		var r = CsvReader.from(new ParserPipe("# c\na,b\n# c\n1,2\n"), ',', '"', false, "#");
		assertEquals(List.of("a", "b"), r.readRow());
		assertEquals(List.of("1", "2"), r.readRow());
		assertNull(r.readRow());
		assertTrue(r.isEof());
	}

	@Test void d02_readerOverloadNullPrefix() throws Exception {
		var r = CsvReader.from(new ParserPipe("#a,b\n"), ',', '"', false, null);
		assertEquals(List.of("#a", "b"), r.readRow());
	}
}
