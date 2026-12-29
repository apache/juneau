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
package org.apache.juneau.marshall.marshaller;

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.swap.spi.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the marshaller facade builders.
 */
class MarshallerBuilder_Test extends TestBase {

	/** A builder over the plain JSON serializer and parser, used to test the generic layer in isolation. */
	static class TestBuilder extends CharMarshaller.FormattedBuilder<TestBuilder,CharMarshaller,JsonSerializer.Builder<?>,JsonParser.Builder<?>> {
		TestBuilder() {
			super(JsonSerializer.create(), JsonParser.create());
		}

		@Override
		public CharMarshaller build() {
			return new CharMarshaller(sb.build(), pb.build());
		}
	}

	@Marshalled(typeName="animal")
	public static class Animal {}

	@Marshalled(typeName="dog")
	public static class Dog extends Animal {
		public String name = "rex";
	}

	public static class Holder {
		public Object pet;
	}

	public static class Point {
		public int x;
		public int y;

		public Point() {}

		public Point(int x, int y) {
			this.x = x;
			this.y = y;
		}
	}

	public static class PointSwap extends StringSwap<Point> {
		@Override
		public String swap(MarshallingSession session, Point o) {
			return o.x + "," + o.y;
		}

		@Override
		public Point unswap(MarshallingSession session, String f, ClassMeta<?> hint) {
			var parts = f.split(",");
			return new Point(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
		}
	}

	public static class PointHolder {
		public Point p;
	}

	@Test void a01_sharedRunsOncePerSide_serializerFirst() {
		var b = new TestBuilder();
		var seen = new ArrayList<Object>();
		b.shared(seen::add);
		assertEquals(2, seen.size());
		assertSame(b.sb, seen.get(0));
		assertSame(b.pb, seen.get(1));
	}

	@Test void a02_sharedDictionaryRoundTrips() throws Exception {
		var m = new TestBuilder().addBeanTypes().shared(x -> x.beanDictionary(Dog.class)).build();
		var h = new Holder();
		h.pet = new Dog();
		var json = m.write(h);
		assertEquals("{\"pet\":{\"_type\":\"dog\",\"name\":\"rex\"}}", json);
		assertInstanceOf(Dog.class, m.read(json, Holder.class).pet);
	}

	@Test void a02b_sharedSwapRoundTrips() throws Exception {
		var m = new TestBuilder().shared(x -> x.swaps(PointSwap.class)).build();
		var h = new PointHolder();
		h.p = new Point(1, 2);
		var json = m.write(h);
		assertEquals("{\"p\":\"1,2\"}", json);
		assertEquals(2, m.read(json, PointHolder.class).p.y);
	}

	/**
	 * A swap that writes a bean as a string, registered on the serializer only.
	 *
	 * <p>
	 * <c>Point</c> has no string constructor or creator, so the parser cannot rebuild it from the swapped string, which
	 * makes the failure deterministic.
	 */
	@Test void a03_serializerOnlySwapFailsToParse() throws Exception {
		var m = new TestBuilder().serializer(s -> s.swaps(PointSwap.class)).build();
		var h = new PointHolder();
		h.p = new Point(1, 2);
		var json = m.write(h);
		assertEquals("{\"p\":\"1,2\"}", json);
		assertThrows(ParseException.class, () -> m.read(json, PointHolder.class));
	}

	@Test void a04_trimStringsAndStreamCharsetReachBothSides() throws Exception {
		var m = new TestBuilder().trimStrings().build();
		assertEquals("\"a\"", m.write(" a "));
		assertEquals("a", m.read("\" a \"", String.class));

		var u = new TestBuilder().streamCharset(UTF_16).build();
		var out = new ByteArrayOutputStream();
		u.write("abc", out);
		assertEquals("\"abc\"", new String(out.toByteArray(), UTF_16));
		assertEquals("abc", u.read(out.toByteArray(), String.class));
	}

	@Test void a05_hooksReturnSameBuilder() {
		var b = new TestBuilder();
		assertSame(b, b.serializer(s -> {}));
		assertSame(b, b.parser(p -> {}));
		assertSame(b, b.shared(x -> {}));
		assertSame(b, b.ws().sq().addBeanTypes().keepNullProperties().sortMaps().trimStrings());
	}
	//------------------------------------------------------------------------------------------------------------------
	// Json and JsonR
	//------------------------------------------------------------------------------------------------------------------

	@Test void a10_json_createBuildEqualsDefaultOutput() throws Exception {
		var sample = Map.of("a", 1);
		assertTrue(eq(Json.of(sample), Json.create().build().write(sample)));
	}

	@Test void a11_jsonR_createBuildIsAJsonR() {
		assertEquals(JsonR.class, JsonR.create().build().getClass());
		assertEquals(JsonR.class, JsonR.create().ws().build().getClass());
		assertEquals(JsonR.Builder.class, JsonR.create().ws().sq().getClass());
	}

	@Test void a12_json_wsChangesOutput() throws Exception {
		var sample = Map.of("a", 1);
		assertTrue(neq(Json.of(sample), Json.create().ws().build().write(sample)));
	}

	@Test void a13_json_copyBuildsFromInstance() throws Exception {
		var sample = Map.of("a", 1);
		assertTrue(neq(Json.DEFAULT.write(sample), Json.DEFAULT.copy().ws().build().write(sample)));
		assertEquals(JsonR.class, JsonR.DEFAULT.copy().build().getClass());
		assertTrue(eq(JsonR.of(sample), JsonR.DEFAULT.copy().build().write(sample)));
	}

	@Test void a14_json_addBeanTypes_roundTrip() throws Exception {
		var m = Json.create().addBeanTypes().shared(x -> x.beanDictionary(Dog.class)).build();
		var h = new Holder();
		h.pet = new Dog();
		var json = m.write(h);
		assertTrue(json.contains("\"_type\":\"dog\""));
		assertInstanceOf(Dog.class, m.read(json, Holder.class).pet);
	}

	//------------------------------------------------------------------------------------------------------------------
	// All facades
	//------------------------------------------------------------------------------------------------------------------

	private static final Map<String,Object> SAMPLE = Map.of("a", 1);

	static Stream<String> bases() {
		return MarshallerBuilderSurface_Test.BASES.stream();
	}

	static Stream<String> variants() {
		return MarshallerBuilderSurface_Test.VARIANTS.keySet().stream().sorted();
	}

	/** The facade's serializer output for the sample, or the exception class when the format cannot write it. */
	private static String outputOf(Object facade) throws Exception {
		try {
			var o = ((Marshaller)facade).getSerializer().write(SAMPLE);
			// Avro container files carry a random sync marker, so only their size is comparable.
			if (o instanceof byte[] b)
				return facade.getClass().getSimpleName().startsWith("Avro") ? "length=" + b.length : Arrays.toString(b);
			return String.valueOf(o);
		} catch (SerializeException e) {
			return e.getClass().getName();
		}
	}

	private static Object defaultOf(Class<?> c) throws Exception {
		return c.getField("DEFAULT").get(null);
	}

	private static Object createBuild(Class<?> c) throws Exception {
		var builder = c.getMethod("create").invoke(null);
		return builder.getClass().getMethod("build").invoke(builder);
	}

	@ParameterizedTest @MethodSource("bases")
	void a20_baseFacade_createBuildMatchesDefault(String name) throws Exception {
		var c = MarshallerBuilderSurface_Test.facade(name);
		var built = createBuild(c);
		assertEquals(c, built.getClass());
		assertEquals(outputOf(defaultOf(c)), outputOf(built));
	}

	@ParameterizedTest @MethodSource("bases")
	void a21_baseFacade_copyBuildsFromInstance(String name) throws Exception {
		var c = MarshallerBuilderSurface_Test.facade(name);
		var builder = c.getMethod("copy").invoke(defaultOf(c));
		var built = builder.getClass().getMethod("build").invoke(builder);
		assertEquals(c, built.getClass());
		assertEquals(outputOf(defaultOf(c)), outputOf(built));
	}

	@Test void a22_xml_nsMatchesXmlNsOutput() throws Exception {
		assertEquals(outputOf(XmlNs.DEFAULT), outputOf(Xml.create().ns().build()));
	}

	@Test void a23_hoconAndHjson_compactMatchesCompactVariant() throws Exception {
		assertEquals(outputOf(HoconC.DEFAULT), outputOf(Hocon.create().useWhitespace(false).compact().build()));
		assertEquals(outputOf(HjsonC.DEFAULT), outputOf(Hjson.create().useWhitespace(false).compact().build()));
	}

	@Test void a24_jsonlAndJson5l_sqUsesSingleQuotes() throws Exception {
		assertTrue(Jsonl.create().sq().build().write(Map.of("a", "b")).contains("'"));
		assertTrue(Json5l.create().sq().build().write(Map.of("a", "b")).contains("'"));
	}

	@Test void a25_uon_quoteCharUonChains() throws Exception {
		assertEquals(Uon.class, Uon.create().quoteCharUon('\'').build().getClass());
	}

	@ParameterizedTest @MethodSource("variants")
	void a30_variantFacade_createBuildIsTheVariantAndMatchesItsDefault(String name) throws Exception {
		var c = MarshallerBuilderSurface_Test.facade(name);
		var built = createBuild(c);
		assertEquals(c, built.getClass());
		assertEquals(outputOf(defaultOf(c)), outputOf(built));
		var copy = c.getMethod("copy").invoke(defaultOf(c));
		assertEquals(c, copy.getClass().getMethod("build").invoke(copy).getClass());
	}

	@Test void a31_variant_chainEndsInTheVariant() {
		assertEquals(JsonR.class, JsonR.create().ws().sq().addBeanTypes().build().getClass());
		assertEquals(XmlNsSqR.class, XmlNsSqR.create().ns().sq().build().getClass());
		assertEquals(HoconC.class, HoconC.create().compact().build().getClass());
	}
}
