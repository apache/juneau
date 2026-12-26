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
package org.apache.juneau.marshall.smile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Targeted tests for builder/copy plumbing, shared-table accessors and rarely used encode/decode arms of the Smile
 * serializer and parser.
 */
@SuppressWarnings({
	"resource" // In-memory streams have no OS resources to close.
})
class SmileGaps_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// a. Builder / context copy plumbing.
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_serializerCopy() throws Exception {
		var s = SmileSerializer.create().sharedStrings().rawBinary().nullKeyString("N").build();
		var c1 = s.copy().build();
		var c2 = SmileSerializer.create().sharedNames().build().copy().build();
		var c3 = SmileSerializer.create().sharedNames().nullKeyString(null).build();
		assertNotNull(c2);
		assertNotNull(c3);
		var m = new LinkedHashMap<String,Object>();
		m.put(null, "v");
		assertEquals("v", ((Map<?,?>)SmileParser.create().nullKeyString("N").build().read(c1.write(m), Map.class)).get(null));
		var builderCopy = SmileSerializer.create().sharedStrings().build().copy().copy().build();
		assertNotNull(builderCopy);
	}

	@Test void a02_parserCopy() {
		var p = SmileParser.create().nullKeyString("N").maxLength(100).build();
		var c1 = p.copy().build();
		var c2 = p.copy().copy().nullKeyString(null).build();
		assertNotNull(c1);
		assertNotNull(c2);
	}

	@Test void a03_parserMetas() {
		assertSame(SmileBeanPropertyMeta.DEFAULT, SmileParser.DEFAULT.getSmileBeanPropertyMeta(null));
		var cm = MarshallingContext.DEFAULT.getClassMeta(A03_Bean.class);
		var bm = MarshallingContext.DEFAULT.getClassMeta(A03_Bean.class).getBeanMeta().getPropertyMeta("x");
		assertNotNull(SmileParser.DEFAULT.getSmileBeanPropertyMeta(bm));
		assertNotNull(SmileParser.DEFAULT.getSmileClassMeta(cm));
		assertSame(SmileBeanPropertyMeta.DEFAULT, SmileSerializer.DEFAULT.getSmileBeanPropertyMeta(null));
		assertNotNull(SmileSerializer.DEFAULT.getSmileBeanPropertyMeta(bm));
		assertNotNull(SmileSerializer.DEFAULT.getSmileClassMeta(cm));
	}

	public static class A03_Bean {
		public int x;
	}

	//------------------------------------------------------------------------------------------------------------------
	// b. Shared-table accessors.
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_sharedCounts() throws Exception {
		var baos = new ByteArrayOutputStream();
		var out = new SmileOutputStream(baos, true, true, false);
		out.writeHeader();
		out.writeStartObject();
		out.writeName("abc");
		out.writeString("hello");
		out.writeEndObject();
		assertEquals(1, out.sharedNameCount());
		assertEquals(1, out.sharedStringCount());

		var in = new SmileInputStream(new ParserPipe(baos.toByteArray()));
		in.readHeader();
		assertEquals(SmileInputStream.Kind.START_OBJECT, in.next());
		assertEquals("abc", in.nextName(0));
		assertEquals(SmileInputStream.Kind.STRING, in.next());
		assertNull(in.nextName(1));
		assertEquals(1, in.sharedNameCount());
		assertEquals(1, in.sharedStringCount());
	}

	@Test void b02_longValueNotShared() throws Exception {
		var s = SmileSerializer.create().sharedStrings().build();
		var v = "x".repeat(100);
		var m = new LinkedHashMap<String,Object>();
		m.put("a", v);
		m.put("b", v);
		var bytes = s.write(m);
		var p = SmileParser.DEFAULT.read(bytes, Map.class);
		assertEquals(v, p.get("a"));
		assertEquals(v, p.get("b"));
	}

	@Test void b03_largeBinary() throws Exception {
		var b = new byte[70000];
		for (var i = 0; i < b.length; i++)
			b[i] = (byte)(i * 31);
		for (var s : new SmileSerializer[]{SmileSerializer.DEFAULT, SmileSerializer.create().rawBinary().build()}) {
			var p = SmileParser.DEFAULT.read(s.write(b), byte[].class);
			assertArrayEquals(b, p);
		}
		var big = "y".repeat(70000);
		assertEquals(big, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(big), String.class));
	}

	@Test void b04_byteArrayFromStringNotSet() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write("abc");
		assertArrayEquals("abc".getBytes(UTF_8), SmileParser.DEFAULT.read(bytes, byte[].class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// c. Serializer scalar arms.
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_charZeroIsNull() throws Exception {
		assertNull(SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write('\0'), Object.class));
		assertEquals('a', SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write('a'), Character.class));
	}

	@Test void c02_numberTypes() throws Exception {
		assertEquals(5, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write((short)5), Integer.class));
		assertEquals(6, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write((byte)6), Integer.class));
		assertEquals(7, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(new AtomicInteger(7)), Integer.class));
		assertEquals(8L, SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(new AtomicLong(8)), Long.class));
	}

	@Test void c03_streamable() throws Exception {
		var l = SmileParser.DEFAULT.read(SmileSerializer.DEFAULT.write(Stream.of(1, 2, 3)), List.class);
		assertSize(3, l);
	}

	@Marshalled(typeName="c04")
	public static class C04_Bean {
		public int x = 1;
	}

	@Test void c04_typeName() throws Exception {
		var s = SmileSerializer.create().addBeanTypesSmile().addRootType().beanDictionary(C04_Bean.class).build();
		var p = SmileParser.create().beanDictionary(C04_Bean.class).build().read(s.write(new C04_Bean()), Object.class);
		assertTrue(p instanceof C04_Bean);
	}

	public static class C05_Bean {
		public int x = 1;
		private String w;
		public void setW(String w) { this.w = w; }
		public String w() { return w; }
	}

	@Test void c05_writeOnlyProperty() throws Exception {
		var s = SmileSerializer.create().keepNullProperties().build();
		var p = SmileParser.DEFAULT.read(s.write(new C05_Bean()), Map.class);
		assertEquals(1, p.get("x"));
		assertFalse(p.containsKey("w"));
	}

	@Test void c06_sharedStringsLongUnicodeToken() throws Exception {
		// 65-byte short-unicode string token (accepted on read only) is longer than a shareable value.
		var v = SmileParser.DEFAULT.read(SmileVectors.bytes("3A290A02BF" + "61".repeat(65)), Object.class);
		assertEquals("a".repeat(65), v);
	}

	@Test void d01_trimStringsAppliesToMapKeys() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(JsonMap.ofString("{\" foo \": \" bar \"}"));
		var p = SmileParser.create().trimStrings().build();
		assertEquals("{\"foo\":\"bar\"}", p.read(bytes, JsonMap.class).toString());
		var typed = (Map<?,?>)p.read(bytes, Map.class, String.class, String.class);
		assertEquals("bar", typed.get("foo"));
		var generic = (Map<?,?>)p.read(bytes, Object.class);
		assertEquals("bar", generic.get("foo"));
	}

	@Test void e01_containerForScalarTargetRejected() throws Exception {
		var array = SmileSerializer.DEFAULT.write(List.of(1, 2));
		var object = SmileSerializer.DEFAULT.write(JsonMap.of("a", 1));
		for (var type : new Class<?>[]{String.class, Integer.class, Boolean.class})
			for (var bytes : new byte[][]{array, object})
				assertThrows(ParseException.class, () -> SmileParser.DEFAULT.read(bytes, type));
	}
}
