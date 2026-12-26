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
package org.apache.juneau.marshaller;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.lang.reflect.Type;
import java.util.List;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.junit.jupiter.api.*;

/**
 * Tests for {@link Avro} marshaller.
 */
class Avro_Test extends TestBase {

	public static class Bean {
		public String x = "test";
		public int y = 42;
	}

	@Test
	void a01_of() throws Exception {
		var a = new Bean();
		var bytes = Avro.of(a);
		assertNotNull(bytes);
		assertTrue(bytes.length > 0);
	}

	@Test
	void a02_to() throws Exception {
		var a = new Bean();
		var bytes = Avro.of(a);
		var b = Avro.to(bytes, Bean.class);
		assertEquals(a.x, b.x);
		assertEquals(a.y, b.y);
	}

	@Test
	void a03_roundTrip() throws Exception {
		var a = new Bean();
		var bytes = Avro.of(a);
		var b = Avro.to(bytes, Bean.class);
		assertEquals("test", b.x);
		assertEquals(42, b.y);
	}

	@Test
	void f04_ofToOutputStream() throws Exception {
		var a = new Bean();
		var out = new ByteArrayOutputStream();
		Avro.DEFAULT.write(a, out);
		var bytes = out.toByteArray();
		assertTrue(bytes.length > 0);
		var b = Avro.to(bytes, Bean.class);
		assertEquals(a.x, b.x);
		assertEquals(a.y, b.y);
	}

	@Test
	void f05_toFromInputStream() throws Exception {
		var a = new Bean();
		var bytes = Avro.of(a);
		try (var is = new ByteArrayInputStream(bytes)) {
			var b = Avro.DEFAULT.read(is, Bean.class);
			assertEquals(a.x, b.x);
			assertEquals(a.y, b.y);
		}
	}

	@Test
	void g01_variants() throws Exception {
		var a = new Bean();
		var hex = AvroSpacedHex.of(a);
		assertEquals(a.x, AvroSpacedHex.to(hex, Bean.class).x);
		assertEquals(a.y, AvroSpacedHex.to(hex, Bean.class).y);
		var b64 = AvroBase64.of(a);
		assertEquals(a.x, AvroBase64.to(b64, Bean.class).x);
		assertEquals(a.y, AvroBase64.to(new ByteArrayInputStream(b64), Bean.class).y);
		var out = new ByteArrayOutputStream();
		AvroBase64.of(a, out);
		// The sync marker is random per write, so compare decoded content rather than bytes.
		assertEquals(a.x, AvroBase64.to(out.toByteArray(), Bean.class).x);
		assertEquals(b64.length, out.size());
	}

	@Test
	void g02_typedAndStreamShortcuts() throws Exception {
		var bytes = Avro.of(List.of(1, 2, 3));
		assertEquals(List.of(1, 2, 3), Avro.to(bytes, List.class, Integer.class));
		assertEquals(List.of(1, 2, 3), Avro.to(new ByteArrayInputStream(bytes), List.class, Integer.class));
		var out = new ByteArrayOutputStream();
		Avro.of(List.of(1, 2, 3), out);
		assertEquals(bytes.length, out.size());
		assertEquals(List.of(1, 2, 3), Avro.to(out.toByteArray(), List.class, Integer.class));
	}

	@Test
	void g03_streamFailuresBecomeUncheckedExceptions() {
		var failingIn = new InputStream() {
			@Override public int read() throws IOException { throw new IOException("boom"); }
		};
		var failingIn2 = new InputStream() {
			@Override public int read() throws IOException { throw new IOException("boom"); }
		};
		var noTypes = new Type[0];
		var failingOut = new OutputStream() {
			@Override public void write(int b) throws IOException { throw new IOException("boom"); }
		};
		var bean = new Bean();
		assertThrows(ParseException.class, () -> Avro.to(failingIn, Bean.class));
		assertThrows(ParseException.class, () -> Avro.to(failingIn2, Bean.class, noTypes));
		assertThrows(SerializeException.class, () -> Avro.of(bean, failingOut));
	}
}
