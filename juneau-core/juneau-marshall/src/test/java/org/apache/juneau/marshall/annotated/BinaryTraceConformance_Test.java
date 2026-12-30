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
package org.apache.juneau.marshall.annotated;

import static org.apache.juneau.marshall.annotated.TraceAsserts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.avro.AvroCodec;
import org.apache.juneau.marshall.avro.AvroParser;
import org.apache.juneau.marshall.avro.AvroTraceSupport;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parquet.CompressionCodec;
import org.apache.juneau.marshall.parquet.ParquetParser;
import org.apache.juneau.marshall.parquet.ParquetSerializer;
import org.apache.juneau.marshall.smile.SmileParser;
import org.apache.juneau.marshall.smile.SmileSerializer;
import org.junit.jupiter.api.*;

/**
 * Invariants that must hold for every traced payload in both binary formats.
 */
class BinaryTraceConformance_Test extends TestBase {

	public static class Bean {
		public String name = "Bob";
		public int age = 30;
		public Bean() {}
		public Bean(String name, int age) {
			this.name = name;
			this.age = age;
		}
	}

	public static class Holder {
		public Map<String,List<Bean>> groups = new LinkedHashMap<>();
		public byte[] data = {1, 2, 3, (byte)0xFF};
		public String missing;
		public double ratio = 1.5;
		public float small = 2.5f;
		public long big = 5_000_000_000L;
		public boolean flag = true;
	}

	private static String repeat(int n) {
		return "x".repeat(n);
	}

	private static List<Object> ints(int n) {
		return IntStream.range(0, n).boxed().collect(Collectors.toList());
	}

	private static List<Object> samples() {
		var l = new ArrayList<Object>();
		l.add(new Bean());
		var h = new Holder();
		h.groups.put("a", List.of(new Bean("x", 1), new Bean("y", -1)));
		h.groups.put("b", List.of());
		l.add(h);
		for (var n : new int[] {0, 1, 23, 24, 31, 32, 255, 256, 65535, 65536})
			l.add(repeat(n));
		l.add("\u00e9\u20ac\ud83d\ude00");
		l.add("unpaired\ud800end");
		l.add(new byte[0]);
		l.add(new byte[300]);
		l.add(true);
		l.add(false);
		l.add(0);
		for (var v : new int[] {1, -1, -31, -32, -33, -64, -65, -127, -128, -129, 127, 128, 255, 256, 32767, 32768, 65535, 65536, Integer.MAX_VALUE, Integer.MIN_VALUE})
			l.add(v);
		for (var v : new long[] {Integer.MAX_VALUE + 1L, Integer.MIN_VALUE - 1L, Long.MAX_VALUE, Long.MIN_VALUE})
			l.add(v);
		l.add(1.5d);
		l.add(2.5f);
		for (var n : new int[] {0, 1, 15, 16, 65535, 65536})
			l.add(ints(n));
		for (var n : new int[] {0, 1, 15, 16}) {
			var m = new LinkedHashMap<String,Object>();
			for (var i = 0; i < n; i++)
				m.put("k" + i, i);
			l.add(m);
		}
		var nested = new LinkedHashMap<String,Object>();
		nested.put("list", List.of(new Bean(), Map.of("z", List.of(1, 2, List.of(3)))));
		nested.put("nul", null);
		l.add(nested);
		l.add(List.of(List.of(List.of(List.of()))));
		return l;
	}

	private static boolean hasNullProperty(Object o) {
		return o instanceof Map<?,?> m && m.containsValue(null);
	}

	@Test
	void a01_cbor_invariants() throws Exception {
		var count = 0;
		for (var o : samples()) {
			var ab = Cbor.annotate(o);
			var plain = Cbor.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.cbor(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(Cbor.of(Cbor.to(plain, Object.class)), Cbor.of(Cbor.to(ab.bytes(), Object.class)));
			count++;
		}
		assertTrue(count > 50);
	}

	@Test
	void a02_msgpack_invariants() throws Exception {
		for (var o : samples()) {
			var ab = MsgPack.annotate(o);
			var plain = MsgPack.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.msgpack(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(MsgPack.of(MsgPack.to(plain, Object.class)), MsgPack.of(MsgPack.to(ab.bytes(), Object.class)));
		}
	}

	@Test
	void a02b_bson_invariants() throws Exception {
		for (var o : samples()) {
			var ab = Bson.annotate(o);
			var plain = Bson.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.bson(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(Bson.of(Bson.to(plain, Object.class)), Bson.of(Bson.to(ab.bytes(), Object.class)));
		}
	}

	@Test
	void a02c_smile_invariants() throws Exception {
		var configured = new Smile(SmileSerializer.create().sharedStrings().endMarker().build(), SmileParser.DEFAULT);
		var rawBinary = new Smile(SmileSerializer.create().rawBinary().sharedNames(false).build(), SmileParser.DEFAULT);
		for (var o : samples()) {
			var ab = Smile.annotate(o);
			var plain = Smile.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.smile(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(Smile.of(Smile.to(plain, Object.class)), Smile.of(Smile.to(ab.bytes(), Object.class)));
			for (var m : List.of(configured, rawBinary)) {
				var ab2 = m.writeAnnotated(o);
				assertArrayEquals(m.write(o), ab2.bytes(), "bytes differ when traced for " + describe(o));
				assertTiles(ab2);
				assertEquals(BinaryWalkers.smile(ab2.bytes()), BinaryWalkers.of(ab2), "tokens differ for " + describe(o));
			}
		}
	}

	@Test
	void a02d_ion_binary_invariants() throws Exception {
		for (var o : samples()) {
			var ab = IonBinary.annotate(o);
			var plain = IonBinary.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.ion(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(IonBinary.of(IonBinary.to(plain, Object.class)), IonBinary.of(IonBinary.to(ab.bytes(), Object.class)));
		}
	}

	@Test
	void a02e_protobuf_invariants() throws Exception {
		var samples = new ArrayList<Object>();
		samples.add(new ProtobufAnnotate_Test.Bean());
		samples.add(ProtobufAnnotate_Test.outer());
		samples.add(new ProtobufAnnotate_Test.Outer());
		samples.add(new ProtobufAnnotate_Test.Sparse());
		samples.add(new ProtobufAnnotate_Test.Wrapper());
		for (var n : new int[] {0, 1, 127, 128, 16383, 16384, 70000}) {
			var o = ProtobufAnnotate_Test.outer();
			o.title = repeat(n);
			o.data = new byte[n];
			o.tags.add(repeat(n));
			samples.add(o);
		}
		for (var o : samples) {
			var ab = Protobuf.annotate(o);
			var plain = Protobuf.of(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			var shapes = o instanceof ProtobufAnnotate_Test.Outer ? ProtobufAnnotate_Test.OUTER_SHAPES : o instanceof ProtobufAnnotate_Test.Wrapper ? Map.of("1", "msg") : Map.<String,String>of();
			assertEquals(BinaryWalkers.protobuf(plain, shapes), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(plain, Protobuf.of(Protobuf.to(plain, o.getClass())));
		}
	}

	@Test
	void a02f_avro_invariants() throws Exception {
		var ser = AvroTraceSupport.serializer(AvroCodec.NULL, 65536);
		var samples = new ArrayList<Object>();
		samples.add(new AvroAnnotate_Test.Bean());
		samples.add(AvroAnnotate_Test.outer());
		samples.add(new AvroAnnotate_Test.Outer());
		for (var n : new int[] {0, 1, 63, 64, 8192, 70000}) {
			var o = AvroAnnotate_Test.outer();
			o.title = repeat(n);
			o.tags.add(repeat(n));
			samples.add(o);
		}
		for (var o : samples) {
			var ab = ser.annotate(o);
			var plain = (byte[])ser.write(o);
			assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
			assertTiles(ab);
			assertEquals(BinaryWalkers.avro(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
			assertArrayEquals(plain, (byte[])ser.write(AvroParser.DEFAULT.read(plain, o.getClass())));
		}
	}

	@Test
	void a02g_parquet_invariants() throws Exception {
		var samples = new ArrayList<Object>();
		samples.add(ParquetAnnotate_Test.people(1));
		samples.add(ParquetAnnotate_Test.people(2));
		samples.add(ParquetAnnotate_Test.people(70));
		samples.add(List.of(new ParquetAnnotate_Test.Rich(), new ParquetAnnotate_Test.Rich()));
		samples.add(new ArrayList<ParquetAnnotate_Test.Person>());
		samples.add(new ParquetAnnotate_Test.Person());
		var serializers = List.of(
			ParquetAnnotate_Test.ser(CompressionCodec.UNCOMPRESSED),
			ParquetAnnotate_Test.ser(CompressionCodec.GZIP),
			ParquetSerializer.create().compressionCodec(CompressionCodec.GZIP).rowGroupSize(1024).pageSize(1024).build());
		for (var ser : serializers) {
			var m = new Parquet(ser, ParquetParser.DEFAULT);
			for (var o : samples) {
				var ab = m.writeAnnotated(o);
				var plain = m.write(o);
				assertArrayEquals(plain, ab.bytes(), "bytes differ when traced for " + describe(o));
				assertTiles(ab);
				assertEquals(BinaryWalkers.parquet(plain), BinaryWalkers.of(ab), "tokens differ for " + describe(o));
				var type = o instanceof List ? List.class : o.getClass();
				assertEquals(Json.of(m.read(plain, type)), Json.of(m.read(ab.bytes(), type)), "round trip changed for " + describe(o));
			}
		}
	}

	@Test
	void a03_instance_form_matches_static_form() throws Exception {
		var o = new Bean();
		assertEquals(Cbor.annotate(o).toText(), Cbor.DEFAULT.annotate(o).toText());
		assertEquals(Cbor.annotate(o).toText(), Cbor.DEFAULT.writeAnnotated(o).toText());
		assertEquals(MsgPack.annotate(o).toText(), MsgPack.DEFAULT.writeAnnotated(o).toText());
		assertEquals(Bson.annotate(o).toText(), Bson.DEFAULT.annotate(o).toText());
		assertEquals(Bson.annotate(o).toText(), Bson.DEFAULT.writeAnnotated(o).toText());
		assertEquals(Smile.annotate(o).toText(), Smile.DEFAULT.annotate(o).toText());
		assertEquals(Smile.annotate(o).toText(), Smile.DEFAULT.writeAnnotated(o).toText());
		assertEquals(IonBinary.annotate(o).toText(), IonBinary.DEFAULT.annotate(o).toText());
		assertEquals(IonBinary.annotate(o).toText(), IonBinary.DEFAULT.writeAnnotated(o).toText());
		assertEquals(Protobuf.annotate(o).toText(), Protobuf.DEFAULT.annotate(o).toText());
		assertEquals(Protobuf.annotate(o).toText(), Protobuf.DEFAULT.writeAnnotated(o).toText());
		var avro = new Avro(AvroTraceSupport.serializer(AvroCodec.NULL, 65536), AvroParser.DEFAULT);
		assertEquals(AvroTraceSupport.serializer(AvroCodec.NULL, 65536).annotate(o).toText(), avro.writeAnnotated(o).toText());
		assertEquals(Parquet.annotate(o).toText(), Parquet.DEFAULT.annotate(o).toText());
		assertEquals(Parquet.annotate(o).toText(), Parquet.DEFAULT.writeAnnotated(o).toText());
	}

	@Test
	void a04_reader_value_is_traced_as_string() throws Exception {
		var m = new LinkedHashMap<String,Object>();
		m.put("r", new StringReader("abc"));
		var m2 = new LinkedHashMap<String,Object>();
		m2.put("r", new StringReader("abc"));
		for (var ab : List.of(Cbor.annotate(m), MsgPack.annotate(m2))) {
			assertTiles(ab);
			assertTrue(ab.segments().stream().noneMatch(TraceAsserts::isRaw), ab.toText());
			assertTrue(ab.toText().contains("abc"), ab.toText());
		}
	}

	@Test
	void a05_values_are_capped() throws Exception {
		var ab = Cbor.annotate(repeat(500));
		var v = ab.segments().get(0).value();
		assertEquals(BinaryTracer.MAX_VALUE_LENGTH, v.length());
		assertTrue(v.endsWith("\u2026"));
		var ab2 = MsgPack.annotate(new byte[100]);
		assertEquals(BinaryTracer.MAX_VALUE_LENGTH, ab2.segments().get(0).value().length());
	}

	@Test
	void a06_roles_and_labels() throws Exception {
		var o = new LinkedHashMap<String,Object>();
		o.put("list", List.of(7, 8));
		o.put("n", 1);
		for (Function<Object,AnnotatedBinary> f : List.<Function<Object,AnnotatedBinary>>of(x -> run(() -> Cbor.annotate(x)), x -> run(() -> MsgPack.annotate(x)))) {
			var s = f.apply(o).segments();
			assertEquals(BinaryRole.ROOT, s.get(0).role());
			assertEquals(BinaryRole.MAP_KEY, s.get(1).role());
			assertEquals("list", s.get(1).label());
			assertEquals(BinaryRole.VALUE, s.get(2).role());
			assertEquals("list", s.get(2).label());
			assertEquals(BinaryRole.ELEMENT, s.get(3).role());
			assertEquals("[0]", s.get(3).label());
			assertEquals("[1]", s.get(4).label());
			assertEquals("n", s.get(6).label());
		}
	}

	@Test
	void a07_bean_roles() throws Exception {
		var s = Cbor.annotate(new Bean()).segments();
		assertEquals(BinaryRole.FIELD_NAME, s.get(1).role());
		assertEquals("age", s.get(1).label());
		assertEquals(BinaryRole.VALUE, s.get(2).role());
		assertEquals("age", s.get(2).label());
	}

	@Test
	void a08_token_path_matches_session_path_msgpack() throws Exception {
		var o = new LinkedHashMap<String,Object>();
		o.put("name", "Bob");
		o.put("tags", List.of("a", "b", List.of(1, 2)));
		o.put("n", 300);
		o.put("deep", Map.of("z", List.of()));
		var expected = MsgPack.annotate(o);
		var segs = new ArrayList<BinarySegment>();
		var bos = new ByteArrayOutputStream();
		try (var w = new org.apache.juneau.marshall.msgpack.MsgPackTokenWriter(bos, new org.apache.juneau.marshall.msgpack.MsgPackTokenWriter.Settings(org.apache.juneau.marshall.stream.PojoWalker.Options.DEFAULT, segs::add))) {
			w.object(o);
		}
		assertArrayEquals(expected.bytes(), bos.toByteArray());
		var actual = new AnnotatedBinary("msgpack", bos.toByteArray(), segs);
		assertEquals(BinaryWalkers.msgpack(bos.toByteArray()), BinaryWalkers.of(actual));
		assertEquals(summary(expected), summary(actual));
	}

	@Test
	void a09_token_path_cbor() throws Exception {
		var o = new LinkedHashMap<String,Object>();
		o.put("name", "Bob");
		o.put("tags", List.of("a", "b", List.of(1, 2)));
		o.put("deep", Map.of("z", List.of()));
		var segs = new ArrayList<BinarySegment>();
		var bos = new ByteArrayOutputStream();
		try (var w = new org.apache.juneau.marshall.cbor.CborTokenWriter(bos, new org.apache.juneau.marshall.cbor.CborTokenWriter.Settings(org.apache.juneau.marshall.stream.PojoWalker.Options.DEFAULT, segs::add))) {
			w.object(o);
		}
		var actual = new AnnotatedBinary("cbor", bos.toByteArray(), segs);
		assertTiles(actual);
		assertEquals(BinaryWalkers.cbor(bos.toByteArray()), BinaryWalkers.of(actual));
		var brk = segs.stream().filter(x -> x.kind() == BinaryKind.BREAK).count();
		assertEquals(5, brk);
		assertEquals("name", segs.get(1).label());
		assertEquals(BinaryRole.FIELD_NAME, segs.get(1).role());
		assertEquals(BinaryRole.VALUE, segs.get(2).role());
	}

	@Test
	void a10_tracing_off_is_the_default() throws Exception {
		// The plain serializer keeps working and never allocates a tracer; bytes are unchanged.
		var o = new Bean();
		assertArrayEquals(Cbor.of(o), Cbor.annotate(o).bytes());
		assertArrayEquals(MsgPack.of(o), MsgPack.annotate(o).bytes());
		assertArrayEquals(Bson.of(o), Bson.annotate(o).bytes());
		assertArrayEquals(Smile.of(o), Smile.annotate(o).bytes());
		assertArrayEquals(IonBinary.of(o), IonBinary.annotate(o).bytes());
		assertArrayEquals(Protobuf.of(o), Protobuf.annotate(o).bytes());
		assertEquals(Avro.of(o).length, Avro.annotate(o).bytes().length);
		assertArrayEquals(Parquet.of(o), Parquet.annotate(o).bytes());
	}

	private static String describe(Object o) {
		var s = String.valueOf(o);
		return o == null ? "null" : o.getClass().getSimpleName() + ":" + (s.length() > 40 ? s.substring(0, 40) : s);
	}

	private interface Thrower {
		AnnotatedBinary get() throws Exception;
	}

	private static AnnotatedBinary run(Thrower t) {
		try {
			return t.get();
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
}
