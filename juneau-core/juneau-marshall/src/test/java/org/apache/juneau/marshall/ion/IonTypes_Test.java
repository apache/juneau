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

import static org.apache.juneau.bct.BctAssertions.assertSize;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.math.*;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Type-coverage tests that run every case through both the text and the binary serializer and parser.
 */
@SuppressWarnings({
	"resource", // In-memory streams.
	"unchecked" // Parsers return raw types.
})
class IonTypes_Test extends TestBase {

	private static <T> T text(Object o, Class<T> c) throws Exception {
		return IonParser.DEFAULT.read(IonSerializer.DEFAULT.write(o), c);
	}

	private static <T> T bin(Object o, Class<T> c) throws Exception {
		return IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(o), c);
	}

	private static <T> T both(Object o, Class<T> c) throws Exception {
		var t = text(o, c);
		var b = bin(o, c);
		if (c.isArray() && t != null) {
			assertTrue(Objects.deepEquals(t, b), "text and binary results differ");
		} else {
			assertEquals(t, b);
		}
		return b;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Numbers
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_numbers() throws Exception {
		assertEquals((byte)5, both((byte)5, Byte.class));
		assertEquals((short)-7, both((short)-7, Short.class));
		assertEquals(Long.MAX_VALUE, both(Long.MAX_VALUE, Long.class));
		assertEquals(Long.MIN_VALUE, both(Long.MIN_VALUE, Long.class));
		assertEquals(1.5f, both(1.5f, Float.class));
		assertEquals(Double.MAX_VALUE, both(Double.MAX_VALUE, Double.class));
		assertEquals(new BigInteger("123456789012345678901234567890"), both(new BigInteger("123456789012345678901234567890"), BigInteger.class));
		assertEquals(new BigInteger("-123456789012345678901234567890"), both(new BigInteger("-123456789012345678901234567890"), BigInteger.class));
	}

	@Test void a01b_bigNumbersAndSpecialDoubles() throws Exception {
		assertEquals(new BigDecimal("123.4500"), both(new BigDecimal("123.4500"), BigDecimal.class));
		assertEquals(new BigDecimal("-0.001"), both(new BigDecimal("-0.001"), BigDecimal.class));
		assertEquals(new BigDecimal("1E+5"), both(new BigDecimal("1E+5"), BigDecimal.class));
		assertEquals(7, both(new AtomicInteger(7), Integer.class));
		assertEquals(8L, both(new AtomicLong(8), Long.class));
		assertTrue(Double.isNaN(both(Double.NaN, Double.class)));
		assertEquals(Double.POSITIVE_INFINITY, both(Double.POSITIVE_INFINITY, Double.class));
		assertEquals(Double.NEGATIVE_INFINITY, both(Double.NEGATIVE_INFINITY, Double.class));
		assertEquals(-0.0, both(-0.0, Double.class));
		assertEquals(0.0, both(0.0, Double.class));
		assertEquals(4, both(new DoubleAdder() {{ add(4); }}, Double.class).intValue());
	}

	//------------------------------------------------------------------------------------------------------------------
	// Scalars
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_charAndNullChar() throws Exception {
		assertEquals('x', both('x', Character.class));
		assertNull(both((char)0, Character.class));
	}

	@Test void b02_strings() throws Exception {
		var s = "a\"b\\c\n\t\r\u0001\u007f\u0080\u00e9\u20ac\ud83d\ude00 end";
		assertEquals(s, both(s, String.class));
		assertEquals("", both("", String.class));
	}

	@Test void b03_urisAndTime() throws Exception {
		assertEquals("http://x/y", both(URI.create("http://x/y"), String.class));
		var d = new Date(1700000000123L);
		assertEquals(d, both(d, Date.class));
		var c = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
		c.setTimeInMillis(1700000000123L);
		assertEquals(c.getTimeInMillis(), both(c, GregorianCalendar.class).getTimeInMillis());
		assertEquals(Instant.ofEpochSecond(1700000000L), both(Instant.ofEpochSecond(1700000000L), Instant.class));
		assertEquals(LocalDate.of(2020, 2, 29), both(LocalDate.of(2020, 2, 29), LocalDate.class));
		assertEquals(Duration.ofSeconds(90), both(Duration.ofSeconds(90), Duration.class));
		assertEquals(Period.of(1, 2, 3), both(Period.of(1, 2, 3), Period.class));
	}

	@Test void b04_durationFormats() throws Exception {
		for (var f : DurationFormat.values()) {
			var s = IonSerializer.create().durationFormat(f).build();
			var p = IonParser.create().durationFormat(f).build();
			var sb = IonBinarySerializer.create().durationFormat(f).build();
			var pb = IonBinaryParser.create().durationFormat(f).build();
			var d = Duration.ofSeconds(125);
			assertEquals(d, p.read(s.write(d), Duration.class), f.toString());
			assertEquals(d, pb.read(sb.write(d), Duration.class), f.toString());
		}
	}

	@Test void b05_enumAndOptional() throws Exception {
		assertEquals(TimeUnitX.B, both(TimeUnitX.B, TimeUnitX.class));
		assertEquals(Optional.of("x"), IonParser.DEFAULT.read(IonSerializer.DEFAULT.write(Optional.of("x")), Optional.class, String.class));
		assertEquals(Optional.of("x"), IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(Optional.of("x")), Optional.class, String.class));
	}

	enum TimeUnitX { A, B }

	//------------------------------------------------------------------------------------------------------------------
	// Containers
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_arraysAndStreams() throws Exception {
		assertArrayEquals(new int[] {1, 2, 3}, both(new int[] {1, 2, 3}, int[].class));
		assertArrayEquals(new String[] {"a", "b"}, both(new String[] {"a", "b"}, String[].class));
		assertEquals(List.of(1, 2, 3), text(Stream.of(1, 2, 3), List.class));
		assertEquals(List.of(1, 2, 3), bin(Stream.of(1, 2, 3), List.class));
		assertArrayEquals(new int[][] {{1}, {2, 3}}, both(new int[][] {{1}, {2, 3}}, int[][].class));
	}

	@Test void c02_sortedMapsAndCollections() throws Exception {
		var s = IonSerializer.create().sortMaps().sortCollections().build();
		var sb = IonBinarySerializer.create().sortMaps().sortCollections().build();
		var m = new HashMap<String,Object>();
		m.put("z", 1);
		m.put("a", List.of(3, 1, 2));
		assertEquals("{a:[1,2,3],z:1}", s.write(m));
		var pb = IonBinaryParser.DEFAULT.read(sb.write(m), JsonMap.class);
		assertEquals(List.of(1, 2, 3), pb.get("a"));
	}

	@Test void c03_mapKeys() throws Exception {
		var m = new LinkedHashMap<Object,Object>();
		m.put(1, "one");
		m.put(null, "nul");
		var t = (Map<Object,Object>)IonParser.DEFAULT.read(IonSerializer.DEFAULT.write(m), Map.class, Integer.class, String.class);
		assertEquals("one", t.get(1));
		assertEquals("nul", t.get(null));
		var b = (Map<Object,Object>)IonBinaryParser.DEFAULT.read(IonBinarySerializer.DEFAULT.write(m), Map.class, Integer.class, String.class);
		assertEquals("one", b.get(1));
		assertEquals("nul", b.get(null));
		assertTrue(IonSerializer.DEFAULT.write(m).contains("<NULL>"));
	}

	@Test void c04_symbolsAndAnnotationsFromText() throws Exception {
		var o = (List<Object>)IonParser.DEFAULT.read("[sym, a::b, 'quoted sym', (1 + 2), {{\"clob\"}}]", Object.class);
		assertEquals("sym", o.get(0));
		assertEquals("b", o.get(1));
		assertEquals("quoted sym", o.get(2));
		assertEquals(List.of(1, "+", 2), o.get(3));
	}

	@Test void c05_trimStrings() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put(" k ", " v ");
		var sb = IonBinarySerializer.create().trimStrings().build();
		var pb = IonBinaryParser.create().trimStrings().build();
		var r = pb.read(sb.write(m), JsonMap.class);
		assertEquals("v", r.get("k"));
		var s = IonSerializer.create().trimStrings().build();
		var p = IonParser.create().trimStrings().build();
		var r2 = p.read(s.write(m), JsonMap.class);
		assertEquals("v", r2.get("k"));
		var r3 = pb.read(IonBinarySerializer.DEFAULT.write(m), JsonMap.class);
		assertEquals("v", r3.get("k"));
		var r4 = p.read(IonSerializer.DEFAULT.write(m), JsonMap.class);
		assertEquals("v", r4.get("k"));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Beans
	//------------------------------------------------------------------------------------------------------------------

	@Marshalled(typeName="animal")
	public static class Animal {
		public String name = "x";
	}

	@Marshalled(typeName="dog")
	public static class Dog extends Animal {
		public int bark = 3;
	}

	public static class Zoo {
		public Object a = new Dog();
		public List<Object> list = new ArrayList<>(List.of(new Dog()));
		public Optional<String> opt = Optional.of("o");
	}

	@Test void d01_beanTypes() throws Exception {
		var s = IonSerializer.create().addBeanTypesIon().beanDictionary(Dog.class).build();
		var p = IonParser.create().beanDictionary(Dog.class).build();
		var out = s.write(new Zoo());
		assertTrue(out.contains("_type"), out);
		var z = p.read(out, Zoo.class);
		assertInstanceOf(Dog.class, z.a);
		var sb = IonBinarySerializer.create().addBeanTypesIon().beanDictionary(Dog.class).build();
		var pb = IonBinaryParser.create().beanDictionary(Dog.class).build();
		var zb = pb.read(sb.write(new Zoo()), Zoo.class);
		assertInstanceOf(Dog.class, zb.a);
		assertInstanceOf(Dog.class, zb.list.get(0));
		assertEquals("o", zb.opt.get());
	}

	public static class StreamBean {
		public Reader r = new StringReader("txt");
		public InputStream in = new ByteArrayInputStream(new byte[] {1, 2});
		public Object nul;
	}

	@Test void d02_streamProperties() throws Exception {
		var m = IonParser.DEFAULT.read(IonSerializer.create().keepNullProperties().build().write(new StreamBean()), JsonMap.class);
		assertEquals("txt", m.get("r"));
		assertNull(m.get("nul"));
		var mb = IonBinaryParser.DEFAULT.read(IonBinarySerializer.create().keepNullProperties().build().write(new StreamBean()), JsonMap.class);
		assertEquals("txt", mb.get("r"));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Writers/streams
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_streamsAndWriters() throws Exception {
		var sw = new StringWriter();
		IonSerializer.DEFAULT.write(JsonMap.of("a", 1), sw);
		assertEquals("{a:1}", sw.toString());
		var baos = new ByteArrayOutputStream();
		IonBinarySerializer.DEFAULT.write(JsonMap.of("a", 1), baos);
		assertEquals(1, IonBinaryParser.DEFAULT.read(new ByteArrayInputStream(baos.toByteArray()), JsonMap.class).getInt("a"));
		assertEquals(1, IonParser.DEFAULT.read(new StringReader(sw.toString()), JsonMap.class).getInt("a"));
	}

	@Test void e02_readable() throws Exception {
		var out = IonSerializer.DEFAULT_READABLE.write(JsonMap.of("a", List.of(1, 2), "b", JsonMap.of("c", 1)));
		assertTrue(out.contains("\n"), out);
		var m = IonParser.DEFAULT.read(out, JsonMap.class);
		assertSize(2, m.getList("a"));
	}

	@Test void e03_parseErrorsAreParseExceptions() {
		assertThrows(ParseException.class, () -> IonParser.DEFAULT.read("[1,", Object.class));
	}
}
