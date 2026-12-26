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
package org.apache.juneau.marshall.ion;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.util.function.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the Ion text writer {@link IonWriter}.
 */
@SuppressWarnings({
	"resource" // The fluent write methods return the writer itself, and it writes to an in-memory StringWriter that needs no release.
})
class IonWriter_Test extends TestBase {

	private static String w(boolean ws, int maxIndent, Consumer<IonWriter> c) {
		var sw = new StringWriter();
		var w = new IonWriter(sw, ws, maxIndent, false, null);
		c.accept(w);
		return sw.toString();
	}

	private static String w(Consumer<IonWriter> c) {
		return w(false, 100, c);
	}

	@Test void a01_scalars() {
		assertEquals("null", w(x -> x.writeNull()));
		assertEquals("true", w(x -> x.writeBoolean(true)));
		assertEquals("false", w(x -> x.writeBoolean(false)));
		assertEquals("-12", w(x -> x.writeLong(-12)));
		assertEquals("123456789012345678901234567890", w(x -> x.writeBigInteger(new BigInteger("123456789012345678901234567890"))));
	}

	@Test void a02_doubles() {
		assertEquals("1.5e0", w(x -> x.writeDouble(1.5)));
		assertEquals("-0.0e0", w(x -> x.writeDouble(-0.0)));
		assertEquals("1.0E10", w(x -> x.writeDouble(1e10)));
		assertEquals("nan", w(x -> x.writeDouble(Double.NaN)));
		assertEquals("+inf", w(x -> x.writeDouble(Double.POSITIVE_INFINITY)));
		assertEquals("-inf", w(x -> x.writeDouble(Double.NEGATIVE_INFINITY)));
	}

	@Test void a03_decimals() {
		assertEquals("12345.6789", w(x -> x.writeBigDecimal(new BigDecimal("12345.6789"))));
		assertEquals("5d1", w(x -> x.writeBigDecimal(new BigDecimal("5E+1"))));
		assertEquals("5d0", w(x -> x.writeBigDecimal(new BigDecimal("5"))));
	}

	@Test void a04_blobs() {
		assertEquals("{{ }}", w(x -> x.writeBlob(new byte[0])));
		assertEquals("{{ AQI= }}", w(x -> x.writeBlob(new byte[]{1, 2})));
	}

	@Test void b01_stringEscapes() {
		assertEquals("\"a\\\"b\\\\c\"", w(x -> x.writeString("a\"b\\c")));
		assertEquals("\"\\n\\r\\t\\0\\a\\b\\f\\v\"", w(x -> x.writeString("\n\r\t\0\u0007\b\f\u000B")));
		assertEquals("\"\\x01\\x1F\\x7F\\x9F\"", w(x -> x.writeString("\u0001\u001F\u007F\u009F")));
		assertEquals("\"\\u2028\\u2029\"", w(x -> x.writeString("\u2028\u2029")));
		assertEquals("\" é\"", w(x -> x.writeString(" é")));
	}

	@Test void b02_surrogates() {
		assertEquals("\"😀\"", w(x -> x.writeString("😀")));
		assertEquals("\"?\"", w(x -> x.writeString("\uD83D")));
		assertEquals("\"?a\"", w(x -> x.writeString("\uDE00a")));
		assertEquals("\"?a\"", w(x -> x.writeString("\uD83Da")));
	}

	@Test void c01_fieldNames() {
		for (var s : new String[]{"abc", "a1", "_x", "$", "$a", "$1a", "A_b$"})
			assertEquals("{" + s + ":1}", w(x -> x.startStruct().writeName(s).writeLong(1).endStruct()), s);
		for (var s : new String[]{"", "null", "true", "false", "nan", "1a", "$12", "a-b", "a b", "é"})
			assertEquals("{\"" + s + "\":1}", w(x -> x.startStruct().writeName(s).writeLong(1).endStruct()), s);
	}

	@Test void d01_compactContainers() {
		assertEquals("[]", w(x -> x.startList().endList()));
		assertEquals("{}", w(x -> x.startStruct().endStruct()));
		assertEquals("[1,[2],{a:3}]", w(x -> {
			x.startList().writeLong(1).startList().writeLong(2).endList().startStruct().writeName("a").writeLong(3).endStruct().endList();
		}));
		assertEquals("{a:1,b:[true,null]}", w(x -> {
			x.startStruct().writeName("a").writeLong(1).writeName("b").startList().writeBoolean(true).writeNull().endList().endStruct();
		}));
	}

	@Test void d02_readableContainers() {
		assertEquals("[]", w(true, 100, x -> x.startList().endList()));
		assertEquals("{}", w(true, 100, x -> x.startStruct().endStruct()));
		assertEquals("{\n  a: 1,\n  b: [\n    1,\n    2\n  ]\n}", w(true, 100, x -> {
			x.startStruct().writeName("a").writeLong(1).writeName("b").startList().writeLong(1).writeLong(2).endList().endStruct();
		}));
	}

	@Test void d03_maxIndent() {
		assertEquals("[\n  [\n  [\n  1\n  ]\n  ]\n]", w(true, 1, x -> {
			x.startList().startList().startList().writeLong(1).endList().endList().endList();
		}));
	}
}
