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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.json.*;
import org.junit.jupiter.api.*;

/**
 * Cross-checks the serializer and parser against an independent, test-local reader and writer written straight from
 * the Avro 1.12 specification (Object Container Files, binary encoding, schema declaration).
 *
 * <p>
 * Nothing in this class uses the production reader or writer, so agreement between the two is meaningful.
 */
@SuppressWarnings({
	"unchecked", // Schema nodes are untyped JSON maps and lists.
	"rawtypes" // Same.
})
class AvroConformance_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Independent reader
	//------------------------------------------------------------------------------------------------------------------

	private static class In {
		final byte[] b;
		int p;
		In(byte[] b) { this.b = b; }
		long lng() {
			long n = 0;
			int shift = 0;
			int x;
			do {
				x = b[p++] & 0xFF;
				n |= (long)(x & 0x7F) << shift;
				shift += 7;
			} while ((x & 0x80) != 0);
			return (n >>> 1) ^ -(n & 1);
		}
		byte[] bytes() {
			var n = (int)lng();
			var r = Arrays.copyOfRange(b, p, p + n);
			p += n;
			return r;
		}
		String str() { return new String(bytes(), StandardCharsets.UTF_8); }
	}

	/** Decodes a container into {rootMode, datums...}. */
	private static List<Object> readContainer(byte[] file) throws Exception {
		var in = new In(file);
		assertArrayEquals(new byte[]{'O', 'b', 'j', 1}, Arrays.copyOf(file, 4));
		in.p = 4;
		var meta = new HashMap<String,byte[]>();
		for (long n = in.lng(); n != 0; n = in.lng()) {
			if (n < 0) {
				n = -n;
				in.lng();
			}
			for (long i = 0; i < n; i++)
				meta.put(in.str(), in.bytes());
		}
		var sync = Arrays.copyOfRange(file, in.p, in.p + 16);
		in.p += 16;
		var schema = JsonParser.DEFAULT.read(new String(meta.get("avro.schema"), StandardCharsets.UTF_8), Object.class);
		var codec = meta.containsKey("avro.codec") ? new String(meta.get("avro.codec"), StandardCharsets.UTF_8) : "null";
		var result = new ArrayList<Object>();
		result.add(meta.containsKey("juneau.root") ? new String(meta.get("juneau.root"), StandardCharsets.UTF_8) : null);
		while (in.p < file.length) {
			var count = in.lng();
			var data = in.bytes();
			assertArrayEquals(sync, Arrays.copyOfRange(file, in.p, in.p + 16));
			in.p += 16;
			if (eq("deflate", codec)) {
				var inf = new Inflater(true);
				inf.setInput(data);
				var out = new ByteArrayOutputStream();
				var buf = new byte[1024];
				while (! inf.finished())
					out.write(buf, 0, inf.inflate(buf));
				data = out.toByteArray();
			}
			var d = new In(data);
			var names = new HashMap<String,Object>();
			for (var i = 0; i < count; i++)
				result.add(decode(schema, d, names));
			assertEquals(data.length, d.p);
		}
		return result;
	}

	private static Object decode(Object schema, In in, Map<String,Object> names) {
		if (schema instanceof List u)
			return decode(u.get((int)in.lng()), in, names);
		if (schema instanceof String s) {
			switch (s) {
				case "null": return null;
				case "boolean": return in.b[in.p++] != 0;
				case "int", "long": return in.lng();
				case "float": {
					var bits = (in.b[in.p] & 0xFF) | (in.b[in.p + 1] & 0xFF) << 8 | (in.b[in.p + 2] & 0xFF) << 16 | (in.b[in.p + 3] & 0xFF) << 24;
					in.p += 4;
					return (double)Float.intBitsToFloat(bits);
				}
				case "double": {
					long bits = 0;
					for (var i = 7; i >= 0; i--)
						bits = (bits << 8) | (in.b[in.p + i] & 0xFF);
					in.p += 8;
					return Double.longBitsToDouble(bits);
				}
				case "bytes": return in.bytes();
				case "string": return in.str();
				default: return decode(names.get(s), in, names);
			}
		}
		var m = (Map)schema;
		var type = m.get("type");
		if (type instanceof String t) {
			switch (t) {
				case "record": {
					names.put(String.valueOf(m.get("name")), m);
					if (m.get("namespace") != null)
						names.put(m.get("namespace") + "." + m.get("name"), m);
					var r = new LinkedHashMap<String,Object>();
					for (var f : (List<Map>)m.get("fields"))
						r.put((String)f.get("name"), decode(f.get("type"), in, names));
					return r;
				}
				case "enum": {
					names.put(String.valueOf(m.get("name")), m);
					return ((List)m.get("symbols")).get((int)in.lng());
				}
				case "fixed": {
					names.put(String.valueOf(m.get("name")), m);
					var n = ((Number)m.get("size")).intValue();
					var r = Arrays.copyOfRange(in.b, in.p, in.p + n);
					in.p += n;
					return r;
				}
				case "array": {
					var r = new ArrayList<Object>();
					for (var n = in.lng(); n != 0; n = in.lng()) {
						if (n < 0) {
							n = -n;
							in.lng();
						}
						for (var i = 0; i < n; i++)
							r.add(decode(m.get("items"), in, names));
					}
					return r;
				}
				case "map": {
					var r = new LinkedHashMap<String,Object>();
					for (var n = in.lng(); n != 0; n = in.lng()) {
						if (n < 0) {
							n = -n;
							in.lng();
						}
						for (var i = 0; i < n; i++) {
							var k = in.str();
							r.put(k, decode(m.get("values"), in, names));
						}
					}
					return r;
				}
				default:
					return decode(t, in, names);
			}
		}
		return decode(type, in, names);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Independent writer
	//------------------------------------------------------------------------------------------------------------------

	private static void lng(ByteArrayOutputStream o, long v) {
		var n = (v << 1) ^ (v >> 63);
		while ((n & ~0x7FL) != 0) {
			o.write((int)((n & 0x7F) | 0x80));
			n >>>= 7;
		}
		o.write((int)n);
	}

	private static void str(ByteArrayOutputStream o, String s) {
		var b = s.getBytes(StandardCharsets.UTF_8);
		lng(o, b.length);
		o.writeBytes(b);
	}

	private static byte[] file(String schema, String codec, String root, int count, byte[] data) {
		var o = new ByteArrayOutputStream();
		o.writeBytes(new byte[]{'O', 'b', 'j', 1});
		var entries = new LinkedHashMap<String,String>();
		entries.put("avro.schema", schema);
		if (codec != null)
			entries.put("avro.codec", codec);
		if (root != null)
			entries.put("juneau.root", root);
		lng(o, entries.size());
		for (var e : entries.entrySet()) {
			str(o, e.getKey());
			str(o, e.getValue());
		}
		lng(o, 0);
		var sync = new byte[16];
		new Random(42).nextBytes(sync);
		o.writeBytes(sync);
		if (count > 0) {
			if (eq("deflate", String.valueOf(codec))) {
				var def = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
				def.setInput(data);
				def.finish();
				var out = new ByteArrayOutputStream();
				var buf = new byte[1024];
				while (! def.finished())
					out.write(buf, 0, def.deflate(buf));
				data = out.toByteArray();
			}
			lng(o, count);
			lng(o, data.length);
			o.writeBytes(data);
			o.writeBytes(sync);
		}
		return o.toByteArray();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Tests
	//------------------------------------------------------------------------------------------------------------------

	public static class Person {
		public String name;
		public int age;
		public long id;
		public boolean active;
		public double score;
		public List<String> tags;
		public Map<String,Integer> counts;
		public byte[] photo;
		public Person next;
	}

	private static Person person(int i) {
		var p = new Person();
		p.name = "name-" + i + "-é中";
		p.age = i * 17 - 40;
		p.id = (long)i << 40;
		p.active = i % 2 == 0;
		p.score = i / 3.0;
		p.tags = List.of("a", "b" + i);
		p.counts = new TreeMap<>(Map.of("x", i, "y", -i));
		p.photo = new byte[]{(byte)i, 0, (byte)0xFF};
		return p;
	}

	@Test void a01_serializerOutputReadByIndependentReader() throws Exception {
		for (var codec : new AvroCodec[]{AvroCodec.NULL, AvroCodec.DEFLATE}) {
			var s = AvroSerializer.create().codec(codec).build();
			var c = readContainer(s.write(person(3)));
			assertEquals("single", c.get(0));
			var m = (Map<String,Object>)c.get(1);
			assertEquals("name-3-é中", m.get("name"));
			assertEquals(11L, m.get("age"));
			assertEquals(3L << 40, m.get("id"));
			assertEquals(false, m.get("active"));
			assertEquals(1.0, m.get("score"));
			assertEquals(List.of("a", "b3"), m.get("tags"));
			assertEquals(Map.of("x", 3L, "y", -3L), m.get("counts"));
			assertArrayEquals(new byte[]{3, 0, (byte)0xFF}, (byte[])m.get("photo"));
			assertNull(m.get("next"));
		}
	}

	@Test void a02_listRootOneDatumPerElement() throws Exception {
		var rows = new ArrayList<Person>();
		for (var i = 0; i < 25; i++)
			rows.add(person(i));
		var s = AvroSerializer.create().blockSize(200).build();
		var c = readContainer(s.write(rows));
		assertEquals("list", c.get(0));
		assertEquals(26, c.size());
		for (var i = 0; i < 25; i++)
			assertEquals("name-" + i + "-é中", ((Map<String,Object>)c.get(i + 1)).get("name"));
	}

	@Test void a03_scalarsAndFloatingPoint() throws Exception {
		assertEquals(List.of("single", -5L), readContainer(AvroSerializer.DEFAULT.write(-5)));
		assertEquals(List.of("single", Long.MIN_VALUE), readContainer(AvroSerializer.DEFAULT.write(Long.MIN_VALUE)));
		assertEquals(List.of("single", Long.MAX_VALUE), readContainer(AvroSerializer.DEFAULT.write(Long.MAX_VALUE)));
		assertEquals(List.of("single", true), readContainer(AvroSerializer.DEFAULT.write(true)));
		assertEquals(List.of("single", "héllo"), readContainer(AvroSerializer.DEFAULT.write("héllo")));
		assertEquals(List.of("single", 1.25), readContainer(AvroSerializer.DEFAULT.write(1.25)));
		assertEquals(List.of("single", 1.5), readContainer(AvroSerializer.DEFAULT.write(1.5f)));
	}

	@Test void a04_independentWriterReadByParser() throws Exception {
		var schema = "{\"type\":\"record\",\"name\":\"Person\",\"fields\":["
			+ "{\"name\":\"name\",\"type\":\"string\"},"
			+ "{\"name\":\"age\",\"type\":\"int\"},"
			+ "{\"name\":\"id\",\"type\":\"long\"},"
			+ "{\"name\":\"active\",\"type\":\"boolean\"},"
			+ "{\"name\":\"score\",\"type\":\"double\"},"
			+ "{\"name\":\"tags\",\"type\":{\"type\":\"array\",\"items\":\"string\"}},"
			+ "{\"name\":\"counts\",\"type\":{\"type\":\"map\",\"values\":\"int\"}},"
			+ "{\"name\":\"photo\",\"type\":\"bytes\"},"
			+ "{\"name\":\"next\",\"type\":[\"null\",\"Person\"]}]}";
		for (var codec : new String[]{null, "null", "deflate"}) {
			var d = new ByteArrayOutputStream();
			for (var i = 0; i < 3; i++) {
				var p = person(i);
				str(d, p.name);
				lng(d, p.age);
				lng(d, p.id);
				d.write(p.active ? 1 : 0);
				d.writeBytes(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(p.score).array());
				lng(d, 2);
				str(d, p.tags.get(0));
				str(d, p.tags.get(1));
				lng(d, 0);
				lng(d, -2);
				lng(d, 2 + 2 + 2);
				str(d, "x");
				lng(d, p.counts.get("x"));
				str(d, "y");
				lng(d, p.counts.get("y"));
				lng(d, 0);
				lng(d, p.photo.length);
				d.writeBytes(p.photo);
				lng(d, 0);
			}
			var bytes = file(schema, codec, "list", 3, d.toByteArray());
			var rows = (List<Person>)AvroParser.DEFAULT.read(bytes, List.class, Person.class);
			assertEquals(3, rows.size());
			for (var i = 0; i < 3; i++) {
				var e = person(i);
				var a = rows.get(i);
				assertEquals(e.name, a.name);
				assertEquals(e.age, a.age);
				assertEquals(e.id, a.id);
				assertEquals(e.active, a.active);
				assertEquals(e.score, a.score);
				assertEquals(e.tags, a.tags);
				assertEquals(e.counts, a.counts);
				assertArrayEquals(e.photo, a.photo);
				assertNull(a.next);
			}
		}
	}

	@Test void a05_independentWriterNullableAndRecursive() throws Exception {
		var schema = "{\"type\":\"record\",\"name\":\"Person\",\"fields\":["
			+ "{\"name\":\"name\",\"type\":\"string\"},{\"name\":\"next\",\"type\":[\"null\",\"Person\"]}]}";
		var d = new ByteArrayOutputStream();
		str(d, "a");
		lng(d, 1);
		str(d, "b");
		lng(d, 0);
		var p = AvroParser.DEFAULT.read(file(schema, null, "single", 1, d.toByteArray()), Person.class);
		assertEquals("a", p.name);
		assertEquals("b", p.next.name);
		assertNull(p.next.next);
	}

	@Test void a06_independentWriterEnumFixedAndDefaults() throws Exception {
		var schema = "{\"type\":\"record\",\"name\":\"R\",\"fields\":["
			+ "{\"name\":\"e\",\"type\":{\"type\":\"enum\",\"name\":\"E\",\"symbols\":[\"A\",\"B\",\"C\"]}},"
			+ "{\"name\":\"f\",\"type\":{\"type\":\"fixed\",\"name\":\"F\",\"size\":2}},"
			+ "{\"name\":\"g\",\"type\":\"float\"}]}";
		var d = new ByteArrayOutputStream();
		lng(d, 2);
		d.writeBytes(new byte[]{9, 8});
		d.writeBytes(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(2.5f).array());
		var m = (Map<String,Object>)AvroParser.DEFAULT.read(file(schema, null, "single", 1, d.toByteArray()), Map.class, String.class, Object.class);
		assertEquals("C", m.get("e"));
		assertArrayEquals(new byte[]{9, 8}, (byte[])m.get("f"));
		assertEquals(2.5, ((Number)m.get("g")).doubleValue());
	}

	@Test void a07_blockedArraysAndNegativeCounts() throws Exception {
		var schema = "{\"type\":\"array\",\"items\":\"int\"}";
		var d = new ByteArrayOutputStream();
		lng(d, 2);
		lng(d, 10);
		lng(d, 20);
		lng(d, -1);
		lng(d, 1);
		lng(d, 30);
		lng(d, 0);
		var l = (List<?>)AvroParser.DEFAULT.read(file(schema, null, "single", 1, d.toByteArray()), List.class, Integer.class);
		assertEquals(List.of(10, 20, 30), l);
	}

	@Test void a08_independentRoundTripThroughBothDirections() throws Exception {
		var p = person(7);
		p.next = person(8);
		var again = AvroParser.DEFAULT.read(AvroSerializer.DEFAULT.write(p), Person.class);
		var c = readContainer(AvroSerializer.DEFAULT.write(again));
		var m = (Map<String,Object>)c.get(1);
		assertEquals(p.name, m.get("name"));
		assertEquals(p.next.name, ((Map<String,Object>)m.get("next")).get("name"));
	}
}
