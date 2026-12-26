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

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests that malformed Avro input is reported as a {@link IOException} rather than as a raw runtime exception.
 */
class AvroParser_MalformedInput_Test extends TestBase {

	public static class Row {
		public String name;
		public int count;
		public List<String> tags;
		public Map<String,Double> scores;
		public byte[] blob;
	}

	private static byte[] valid(AvroSerializer s) {
		var rows = new ArrayList<Row>();
		for (var i = 0; i < 6; i++) {
			var r = new Row();
			r.name = "n" + i;
			r.count = i;
			r.tags = List.of("a", "b" + i);
			r.scores = new TreeMap<>(Map.of("x", i * 1.5, "y", 2.0));
			r.blob = new byte[]{1, 2, (byte)i};
			rows.add(r);
		}
		return s.write(rows);
	}

	private static void parseOrParseException(byte[] b) {
		try {
			AvroParser.DEFAULT.read(b, List.class, Row.class);
		} catch (IOException | ParseException e) {
			assertNotNull(e.getMessage());
		} catch (Exception e) {
			fail("Unexpected " + e.getClass().getName() + ": " + e.getMessage());
		}
	}

	@Test void a01_everyTruncationIsRejected() throws Exception {
		var base = valid(AvroSerializer.DEFAULT);
		assertEquals(6, ((List<?>)AvroParser.DEFAULT.read(base, List.class, Row.class)).size());
		var empties = 0;
		for (var n = 0; n < base.length; n++) {
			var cut = Arrays.copyOf(base, n);
			try {
				// A container that ends exactly after its header is a valid, empty list.
				assertTrue(((List<?>)AvroParser.DEFAULT.read(cut, List.class, Row.class)).isEmpty(), "len=" + n);
				empties++;
			} catch (IOException | ParseException e) {
				assertNotNull(e.getMessage());
			}
		}
		assertEquals(1, empties);
	}

	@Test void a02_everyTruncationOfDeflateIsHandled() throws Exception {
		var base = valid(AvroSerializer.create().codec(AvroCodec.DEFLATE).build());
		assertEquals(6, ((List<?>)AvroParser.DEFAULT.read(base, List.class, Row.class)).size());
		for (var n = 0; n < base.length; n++)
			parseOrParseException(Arrays.copyOf(base, n));
	}

	@Test void a03_corruptedBytesNeverEscapeAsRawExceptions() {
		var base = valid(AvroSerializer.DEFAULT);
		var rnd = new Random(12345);
		for (var n = 0; n < 2000; n++) {
			var b = base.clone();
			var flips = 1 + rnd.nextInt(4);
			for (var f = 0; f < flips; f++)
				b[rnd.nextInt(b.length)] = (byte)rnd.nextInt(256);
			parseOrParseException(b);
		}
	}

	@Test void a04_corruptedDeflateNeverEscapesAsRawExceptions() {
		var base = valid(AvroSerializer.create().codec(AvroCodec.DEFLATE).build());
		var rnd = new Random(777);
		for (var n = 0; n < 2000; n++) {
			var b = base.clone();
			var flips = 1 + rnd.nextInt(3);
			for (var f = 0; f < flips; f++)
				b[rnd.nextInt(b.length)] = (byte)rnd.nextInt(256);
			parseOrParseException(b);
		}
	}

	@Test void a05_badMagic() {
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(new byte[]{1, 2, 3, 4, 5}, Object.class));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(new byte[0], Object.class));
	}

	@Test void a06_trailingBytesInsideBlock() {
		var in = AvroVectors.container("\"int\"", "single", 1, AvroVectors.cat(AvroVectors.lng(1), AvroVectors.lng(2)));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(in, Integer.class));
	}
}
