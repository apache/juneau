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

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.marshall.avro.AvroVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.net.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Serializer tests with byte-level expectations written from the Avro specification.
 */
class AvroSerializer_Test extends TestBase {

	private static byte[] ser(Object o) throws Exception {
		return fixed().write(o);
	}

	private static String body(Object o) throws Exception {
		return hex(blocksOf(ser(o)));
	}

	public static class Bean {
		public int a = 27;
		public String b = "foo";
	}

	@Marshalled(typeName="avroBean")
	public static class TypedBean {
		public int x = 1;
	}

	public enum Color { RED, GREEN }

	public enum Odd {
		A, B;
		@Override public String toString() { return name().toLowerCase(); }
	}

	@Test void a01_scalarRoots() throws Exception {
		assertEquals("\"int\"", schemaOf(ser(5)));
		assertEquals("02 02 0A " + hex(SYNC), body(5));
		assertEquals("\"long\"", schemaOf(ser(5L)));
		assertEquals("\"float\"", schemaOf(ser(1.5f)));
		assertEquals("02 08 00 00 C0 3F " + hex(SYNC), body(1.5f));
		assertEquals("\"double\"", schemaOf(ser(1.5d)));
		assertEquals("\"boolean\"", schemaOf(ser(true)));
		assertEquals("02 02 01 " + hex(SYNC), body(true));
		assertEquals("\"string\"", schemaOf(ser("foo")));
		assertEquals("02 08 06 66 6F 6F " + hex(SYNC), body("foo"));
		assertEquals("\"bytes\"", schemaOf(ser(new byte[]{1, 2})));
		assertEquals("\"null\"", schemaOf(ser(null)));
		assertEquals("02 00 " + hex(SYNC), body(null));
		assertEquals("\"string\"", schemaOf(ser(new BigDecimal("1.50"))));
		assertEquals("\"string\"", schemaOf(ser(BigInteger.TEN)));
		assertEquals("\"int\"", schemaOf(ser(new AtomicInteger(3))));
		assertEquals("\"long\"", schemaOf(ser(new AtomicLong(3))));
		assertEquals("\"int\"", schemaOf(ser((short)3)));
		assertEquals("\"int\"", schemaOf(ser((byte)3)));
		assertEquals("\"double\"", schemaOf(ser(new DoubleAdder())));
		assertEquals("\"string\"", schemaOf(ser('c')));
		assertEquals("\"string\"", schemaOf(ser(URI.create("http://x"))));
		assertEquals("\"string\"", schemaOf(ser(UUID.randomUUID())));
	}

	@Test void a02_record() throws Exception {
		var out = ser(new Bean());
		assertEquals(
			"{\"type\":\"record\",\"name\":\"AvroSerializer_Test_Bean\",\"namespace\":\"org.apache.juneau.marshall.avro\",\"fields\":[{\"name\":\"a\",\"type\":\"int\"},{\"name\":\"b\",\"type\":[\"null\",\"string\"]}]}",
			schemaOf(out));
		assertEquals("02 0C 36 02 06 66 6F 6F " + hex(SYNC), hex(blocksOf(out)));
	}

	@Test void a03_mapAndArray() throws Exception {
		assertEquals("{\"type\":\"map\",\"values\":[\"null\",\"int\"]}", schemaOf(ser(Map.of("a", 1))));
		assertEquals("02 0C 02 02 61 02 02 00 " + hex(SYNC), body(Map.of("a", 1)));
		assertEquals("\"int\"", schemaOf(ser(List.of(3, 27))));
		assertEquals("04 04 06 36 " + hex(SYNC), body(List.of(3, 27)));
		assertEquals(List.of(3, 27), ((Map<?,?>)AvroParser.DEFAULT.read(ser(Map.of("a", List.of(3, 27))), Map.class)).get("a"));
	}

	@Test void a04_emptyCollections() throws Exception {
		assertEquals("\"null\"", schemaOf(ser(new ArrayList<>())));
		assertEquals(0, ((List<?>)AvroParser.DEFAULT.read(ser(new ArrayList<String>()), List.class)).size());
		assertEquals(0, ((Map<?,?>)AvroParser.DEFAULT.read(ser(new HashMap<String,String>()), Map.class)).size());
	}

	@Test void a05_enums() throws Exception {
		assertEquals("{\"type\":\"enum\",\"name\":\"AvroSerializer_Test_Color\",\"namespace\":\"org.apache.juneau.marshall.avro\",\"symbols\":[\"RED\",\"GREEN\"]}", schemaOf(ser(Color.GREEN)));
		assertEquals("02 02 02 " + hex(SYNC), body(Color.GREEN));
		assertEquals("\"string\"", schemaOf(ser(Odd.A)));
		assertEquals("a", AvroParser.DEFAULT.read(ser(Odd.A), String.class));
		assertEquals(Odd.B, AvroParser.DEFAULT.read(ser(Odd.B), Odd.class));
	}

	@Test void a06_listRootHeader() throws Exception {
		var out = ser(List.of(1, 2, 3));
		assertEquals("\"int\"", schemaOf(out));
		assertEquals("06 06 02 04 06 " + hex(SYNC), hex(blocksOf(out)));
		var rootOf = new String(out, StandardCharsets.ISO_8859_1);
		assertTrue(rootOf.contains("list"));
		assertEquals(List.of(1, 2, 3), AvroParser.DEFAULT.read(out, Object.class));
	}

	@Test void a07_listWithNulls() throws Exception {
		var out = ser(Arrays.asList(1, null, 3));
		assertEquals("[\"null\",\"int\"]", schemaOf(out));
		assertEquals(Arrays.asList(1, null, 3), AvroParser.DEFAULT.read(out, Object.class));
		var nulls = ser(Arrays.asList(null, null));
		assertEquals("\"null\"", schemaOf(nulls));
	}

	@Test void a08_blocksSplit() throws Exception {
		var s = fixed(b -> b.blockSize(5));
		var out = s.write(List.of(100000, 200000, 300000));
		assertEquals(List.of(100000, 200000, 300000), AvroParser.DEFAULT.read(out, Object.class));
		// a block is flushed once it holds at least blockSize bytes: two data, then one
		assertEquals((1 + 1 + 6 + 16) + (1 + 1 + 3 + 16), blocksOf(out).length);
	}

	@Test void a09_deflateOutput() throws Exception {
		var s = fixed(b -> b.codec(AvroCodec.DEFLATE));
		var list = new ArrayList<String>();
		for (var i = 0; i < 100; i++)
			list.add("value-" + i);
		var out = s.write(list);
		assertEquals(list, AvroParser.DEFAULT.read(out, List.class));
		assertTrue(out.length < fixed().write(list).length);
		assertNotNull(AvroSerializer.create().codec(null).build());
	}

	@Test void a10_nullKey() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put(null, 1);
		m.put("b", 2);
		var out = ser(m);
		var r = (Map<?,?>)AvroParser.DEFAULT.read(out, Map.class);
		assertEquals(1, r.get(null));
		var s = AvroSerializer.create().nullKeyString("NIL").build();
		var out2 = s.write(m);
		var r2 = (Map<?,?>)AvroParser.create().nullKeyString("NIL").build().read(out2, Map.class);
		assertEquals(1, r2.get(null));
		var r3 = (Map<?,?>)AvroParser.DEFAULT.read(out2, Map.class);
		assertEquals(1, r3.get("NIL"));
		assertNotNull(AvroSerializer.create().nullKeyString(null).build());
		assertNotNull(AvroParser.create().nullKeyString(null).build());
	}

	@Test void a11_binaryFormats() throws Exception {
		var raw = new byte[]{1, 2, 3};
		// Fixed printable sync marker: the default random marker can start or end with a whitespace byte.
		var printableSync = "AAAAAAAAAAAAAAAA".getBytes(StandardCharsets.US_ASCII);
		var s = AvroSerializer.create().binaryFormat(BinaryFormat.BASE64).syncMarker(printableSync).build().write(raw);
		var txt = new String(s);
		assertEquals(txt.trim(), txt);
		assertArrayEquals(raw, AvroParser.DEFAULT_BASE64.read(s, byte[].class));
		var sh = AvroSerializer.DEFAULT_SPACED_HEX.write(raw);
		assertArrayEquals(raw, AvroParser.DEFAULT_SPACED_HEX.read(sh, byte[].class));
		var bytesInBean = AvroSerializer.DEFAULT.write(Map.of("k", raw));
		var back = (Map<?,?>)AvroParser.DEFAULT.read(bytesInBean, Map.class);
		assertArrayEquals(raw, (byte[])back.get("k"));
		assertEquals("\"string\"", schemaOf(AvroSerializer.DEFAULT_BASE64.write(raw)));
	}

	@Test void a12_streams() throws Exception {
		assertEquals("\"string\"", schemaOf(ser(new StringReader("hello"))));
		assertEquals("\"bytes\"", schemaOf(ser(new ByteArrayInputStream(new byte[]{1}))));
		assertEquals("hello", AvroParser.DEFAULT.read(ser(new StringReader("hello")), String.class));
		assertEquals("\"string\"", schemaOf(ser(Optional.of("x"))));
		assertEquals("\"null\"", schemaOf(ser(Optional.empty())));
	}

	@Test void a13_temporals() throws Exception {
		assertEquals("\"string\"", schemaOf(ser(Instant.EPOCH)));
		assertEquals("\"string\"", schemaOf(ser(new Date(0))));
		assertEquals("\"string\"", schemaOf(ser(Calendar.getInstance())));
		assertEquals("\"string\"", schemaOf(ser(Period.ofDays(1))));
		assertEquals("\"string\"", schemaOf(ser(Duration.ofSeconds(3))));
		assertEquals("\"long\"", schemaOf(AvroSerializer.create().durationFormat(DurationFormat.NANOS).build().write(Duration.ofSeconds(3))));
		assertEquals("\"long\"", schemaOf(AvroSerializer.create().durationFormat(DurationFormat.MILLIS).build().write(Duration.ofSeconds(3))));
		assertEquals("\"double\"", schemaOf(AvroSerializer.create().durationFormat(DurationFormat.SECONDS).build().write(Duration.ofSeconds(3))));
		var map = new HashMap<String,Duration>();
		map.put("d", Duration.ofSeconds(3));
		assertEquals("{\"type\":\"map\",\"values\":[\"null\",\"long\"]}", schemaOf(AvroSerializer.create().durationFormat(DurationFormat.MILLIS).build().write(map)));
		assertEquals("{\"type\":\"map\",\"values\":[\"null\",\"double\"]}", schemaOf(AvroSerializer.create().durationFormat(DurationFormat.SECONDS).build().write(map)));
	}

	@Test void b01_builderSettings() {
		var b = AvroSerializer.create().addBeanTypesAvro().codec(AvroCodec.DEFLATE).blockSize(0).nullKeyString("x");
		var s = b.build();
		assertTrue(s.addBeanTypesAvro);
		assertEquals(1, s.blockSize);
		var c = s.copy().build();
		assertNotSame(AvroSerializer.DEFAULT, s);
		assertEquals(AvroCodec.DEFLATE, c.codec);
		assertNotNull(b.copy().addBeanTypesAvro(false).build());
		assertNotNull(AvroSerializer.create().syncMarker(SYNC).copy().build().getSyncMarker());
		assertNotNull(fixed().copy().build());
		assertNotNull(s.getSession());
		assertNotNull(s.toString());
	}

	@Test void b02_addBeanTypes() throws Exception {
		var s = AvroSerializer.create().addBeanTypesAvro().addRootType().beanDictionary(TypedBean.class).build();
		var out = s.write(new TypedBean());
		assertTrue(schemaOf(out).contains("\"_type\""));
		var p = AvroParser.create().beanDictionary(TypedBean.class).build();
		assertInstanceOf(TypedBean.class, p.read(out, Object.class));
		assertEquals(1, p.read(out, TypedBean.class).x);
		var s2 = AvroSerializer.create().addBeanTypes().addRootType().beanDictionary(TypedBean.class).build();
		assertTrue(schemaOf(s2.write(new TypedBean())).contains("\"_type\""));
	}

	@Test void c01_errors() {
		var priv = fixed(b -> b.beanClassVisibility(Visibility.PRIVATE));
		var localValue = local();
		assertThrowsWithMessage(SerializeException.class, "local classes", () -> priv.write(localValue));
		var m = new HashMap<String,Object>();
		m.put("a-b", 1);
		assertDoesNotThrow(() -> ser(m));
		assertThrowsWithMessage(SerializeException.class, "Avro name", () -> ser(new BadName()));
	}

	private static Object local() {
		@SuppressWarnings({
			"unused" // The field is read by the serializer through reflection.
		})
		class Local { public int x = 1; }
		return new Local();
	}

	public static class BadName {
		@SuppressWarnings({
			"java:S116" // a$b is deliberately not a valid Avro name
		})
		public int a$b = 1;
	}
}
