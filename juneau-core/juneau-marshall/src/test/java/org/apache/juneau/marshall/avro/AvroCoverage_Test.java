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
package org.apache.juneau.marshall.avro;

import static org.apache.juneau.marshall.avro.AvroVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Additional parser and serializer path tests for the Avro format.
 */
class AvroCoverage_Test extends TestBase {

	private static byte[] one(String schema, byte[] data) {
		return container(schema, "single", 1, data);
	}

	@Test void a01_builderCopies() throws Exception {
		var p = AvroParser.create().maxLength(1000).maxElements(10).maxSchemaLength(10000).nullKeyString("N").build();
		var b = p.copy();
		assertNotNull(b.copy());
		var p2 = b.build();
		assertSame(p2, p2.copy().build());
		assertNotNull(AvroParser.DEFAULT.copy().build());
		assertEquals("x", AvroParser.DEFAULT.read(fixed().write("x"), String.class));
	}

	@Test void a02_intOutOfRange() throws Exception {
		var tooBig = one("\"int\"", lng(2147483648L));
		var tooSmall = one("\"int\"", lng(-2147483649L));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(tooBig, Integer.class));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(tooSmall, Integer.class));
		assertEquals(5, AvroParser.DEFAULT.read(one("\"int\"", lng(5)), Integer.class));
	}

	@Test void a03_emptyDeflate() throws Exception {
		assertEquals(0, AvroCodec.DEFLATE.decompress(h("03 00"), 100).length);
		var truncated = h("73");
		assertThrows(IOException.class, () -> AvroCodec.DEFLATE.decompress(truncated, 100));
	}

	@Test void a04_fixedAndEnum() throws Exception {
		var fx = one("{\"type\":\"fixed\",\"name\":\"F\",\"size\":3}", h("01 02 03"));
		assertArrayEquals(h("01 02 03"), AvroParser.DEFAULT.read(fx, byte[].class));
		assertNotNull(AvroParser.DEFAULT.read(fx, Object.class));
		var en = one("{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\",\"B\"]}", lng(1));
		assertEquals("B", AvroParser.DEFAULT.read(en, String.class));
		assertEquals("B", AvroParser.DEFAULT.read(en, Object.class));
	}

	@Test void a05_rootless() throws Exception {
		var list = container("\"int\"", null, 3, cat(lng(1), lng(2), lng(3)));
		assertEquals(List.of(1, 2, 3), AvroParser.DEFAULT.read(list, List.class, Integer.class));
		assertArrayEquals(new int[]{1, 2, 3}, AvroParser.DEFAULT.read(list, int[].class));
		var bin = container("\"bytes\"", null, 1, bytes(h("01 02")));
		assertArrayEquals(h("01 02"), AvroParser.DEFAULT.read(bin, byte[].class));
		var s = container("\"string\"", null, 1, str("x"));
		assertEquals("x", AvroParser.DEFAULT.read(s, String.class));
	}

	@Test void a06_unlimited() throws Exception {
		var p = AvroParser.create().maxLength(0).maxElements(0).maxSchemaLength(0).build();
		assertEquals("abc", p.read(fixed().write("abc"), String.class));
	}

	@Test void a07_stringTargets() throws Exception {
		var t = one("\"string\"", str("2020-01-02T03:04:05Z"));
		assertEquals(Instant.parse("2020-01-02T03:04:05Z"), AvroParser.DEFAULT.read(t, Instant.class));
		assertNotNull(AvroParser.DEFAULT.read(t, Date.class));
		assertNotNull(AvroParser.DEFAULT.read(t, Calendar.class));
		assertEquals(LocalDate.of(2020, 1, 2), AvroParser.DEFAULT.read(one("\"string\"", str("2020-01-02")), LocalDate.class));
		assertEquals(Duration.ofSeconds(5), AvroParser.DEFAULT.read(one("\"string\"", str("PT5S")), Duration.class));
		assertEquals(Period.ofDays(3), AvroParser.DEFAULT.read(one("\"string\"", str("P3D")), Period.class));
	}

	public static class A08_Bean {
		public byte[] b = {1, 2, 3};
	}

	@Test void a08_base64ParsedWithDefault() throws Exception {
		var out = fixed(b -> b.binaryFormat(BinaryFormat.BASE64)).write(new A08_Bean());
		try {
			var o = AvroParser.DEFAULT.read(out, A08_Bean.class);
			assertNotNull(o);
		} catch (ParseException e) {
			assertNotNull(e.getMessage());
		}
	}

	public static class A09_Bean {
		public char c = 0;
		public String s = "x";
	}

	@Test void a09_charZero() throws Exception {
		var out = fixed().write(new A09_Bean());
		var o = AvroParser.DEFAULT.read(out, A09_Bean.class);
		assertEquals(0, o.c);
		assertEquals("x", o.s);
	}

	@Test void a10_streamRoot() throws Exception {
		var out = fixed().write(Stream.of("a", "b"));
		assertEquals(List.of("a", "b"), AvroParser.DEFAULT.read(out, List.class, String.class));
		var out2 = fixed().write(new String[]{"a", "b"});
		assertEquals(List.of("a", "b"), AvroParser.DEFAULT.read(out2, List.class, String.class));
	}

	public static class A11_Wrapped {
		public List<String> items = List.of("p", "q");
	}

	public static class A11_Swap extends ObjectSwap<A11_Wrapped,List<String>> {
		@Override public List<String> swap(MarshallingSession session, A11_Wrapped o) { return o.items; }
	}

	@Test void a11_swapToList() throws Exception {
		var out = fixed(b -> b.swaps(A11_Swap.class)).write(new A11_Wrapped());
		assertEquals("single", rootOf(out));
	}

	private static String rootOf(byte[] out) {
		var s = new String(out, StandardCharsets.ISO_8859_1);
		if (s.contains("juneau.root") && s.contains("single"))
			return "single";
		return s.contains("list") ? "list" : "none";
	}

	@Test void a12_schemaNamespaceEmit() throws Exception {
		var s = AvroSchema.parse("{\"type\":\"record\",\"name\":\"R\",\"fields\":[{\"name\":\"f\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\"]}}]}");
		assertEquals(s.toJson(), AvroSchema.parse(s.toJson()).toJson());
		var t = AvroSchema.parse("{\"type\":\"record\",\"name\":\"R\",\"namespace\":\"a.b\",\"fields\":[{\"name\":\"f\",\"type\":{\"type\":\"fixed\",\"name\":\"F\",\"namespace\":\"\",\"size\":2}}]}");
		assertTrue(t.toJson().contains("\"namespace\":\"\""));
		assertEquals(t.toJson(), AvroSchema.parse(t.toJson()).toJson());
		assertNotNull(AvroSchema.parse("{\"type\":\"record\",\"name\":\"int\",\"namespace\":\"x\",\"fields\":[]}"));
		assertThrows(IOException.class, () -> AvroSchema.parse("{\"type\":\"record\",\"name\":\"int\",\"fields\":[]}"));
	}

	public static class A13_Value {
		public String v = "hello";
	}

	public static class A13_Swap extends ObjectSwap<A13_Value,Object> {
		@Override public Object swap(MarshallingSession session, A13_Value o) { return o.v; }
	}

	@Test void a13_swapToObject() throws Exception {
		var out = fixed(b -> b.swaps(A13_Swap.class)).write(new A13_Value());
		assertEquals("hello", AvroParser.DEFAULT.read(out, String.class));
	}

	@Test void a14_beanMapRoot() throws Exception {
		var out = fixed().write(AvroSerializer.DEFAULT.createSession().build().toBeanMap(new A09_Bean()));
		assertEquals("x", AvroParser.DEFAULT.read(out, A09_Bean.class).s);
	}

	public static class A15_Bean {
		@Uri public String u = "/foo";
	}

	@Test void a15_uriProperty() throws Exception {
		var out = fixed(b -> b.uriResolution(UriResolution.ABSOLUTE).uriContext(UriContext.of("http://host", "/ctx", "/path", "/info"))).write(new A15_Bean());
		assertTrue(AvroParser.DEFAULT.read(out, A15_Bean.class).u.endsWith("/foo"));
	}

	public static class A16_Node {
		public String name;
		public A16_Node next;
	}

	@Test void a16_ignoreRecursions() throws Exception {
		var n = new A16_Node();
		n.name = "n";
		n.next = n;
		var out = AvroSerializer.create().syncMarker(SYNC).detectRecursions().ignoreRecursions().build().write(n);
		assertEquals("n", AvroParser.DEFAULT.read(out, A16_Node.class).name);
	}
}
