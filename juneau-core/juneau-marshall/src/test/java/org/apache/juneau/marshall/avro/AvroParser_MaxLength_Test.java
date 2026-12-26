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
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Bounds-check tests for the configurable limits on {@link AvroParser}.
 */
class AvroParser_MaxLength_Test extends TestBase {

	private static byte[] one(String schema, byte[] data) {
		return container(schema, "single", 1, data);
	}

	@Test void a01_blockLargerThanMaxLength() {
		var cap = AvroParser.create().maxLength(16).build();
		var in = one("\"string\"", str("a".repeat(20)));
		assertThrowsWithMessage(IOException.class, "block length", () -> cap.read(in, String.class));
	}

	@Test void a02_shortStringWithinCapAccepted() throws Exception {
		var cap = AvroParser.create().maxLength(16).build();
		assertEquals("abc", cap.read(one("\"string\"", str("abc")), String.class));
	}

	@Test void a03_declaredStringLengthBeyondData() {
		var in = one("\"string\"", cat(lng(2000000000L), h("61")));
		assertThrowsWithMessage(IOException.class, "exceeds remaining", () -> AvroParser.DEFAULT.read(in, String.class));
	}

	@Test void a04_declaredBytesLengthNegative() {
		var in = one("\"bytes\"", lng(-5));
		assertThrowsWithMessage(IOException.class, "negative", () -> AvroParser.DEFAULT.read(in, byte[].class));
	}

	@Test void a05_deflateBeyondCap() throws Exception {
		var out = AvroSerializer.create().codec(AvroCodec.DEFLATE).build().write("a".repeat(100000));
		assertTrue(out.length < 2000);
		var cap = AvroParser.create().maxLength(1000).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(out, String.class));
		assertEquals(100000, AvroParser.DEFAULT.read(out, String.class).length());
	}

	@Test void a06_arrayCountBeyondCap() {
		var cap = AvroParser.create().maxElements(3).build();
		var ok = AvroSerializer.DEFAULT.write(List.of(1, 2, 3));
		var bad = AvroSerializer.DEFAULT.write(List.of(1, 2, 3, 4));
		assertDoesNotThrow(() -> cap.read(ok, List.class, Integer.class));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bad, List.class, Integer.class));
	}

	@Test void a07_nestedArrayCountBeyondCap() {
		var cap = AvroParser.create().maxElements(3).build();
		var bad = AvroSerializer.DEFAULT.write(Map.of("a", List.of(1, 2, 3, 4)));
		assertThrowsWithMessage(IOException.class, "maximum", () -> cap.read(bad, Map.class, String.class, List.class));
	}

	@Test void a08_mapCountBeyondCap() {
		var cap = AvroParser.create().maxElements(2).build();
		var m = new LinkedHashMap<String,Integer>();
		m.put("a", 1); m.put("b", 2); m.put("c", 3);
		var bad = AvroSerializer.create().build().write(Map.of("k", m));
		assertThrowsWithMessage(IOException.class, "maximum", () -> cap.read(bad, Map.class, String.class, Map.class));
	}

	@Test void a09_declaredArrayBlockCountBeyondData() {
		var schema = "{\"type\":\"array\",\"items\":\"long\"}";
		var in = one(schema, cat(lng(500000), h("01")));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(in, List.class, Long.class));
	}

	@Test void a10_schemaLargerThanCap() {
		var cap = AvroParser.create().maxSchemaLength(10).build();
		var in = one("{\"type\":\"record\",\"name\":\"R\",\"fields\":[]}", new byte[0]);
		assertThrows(IOException.class, () -> cap.read(in, Map.class));
		assertDoesNotThrow(() -> AvroParser.DEFAULT.read(in, Map.class));
	}

	@Test void a11_blockSizeBeyondData() {
		var in = cat(h("4F 62 6A 01"), header("\"int\"", "single", null), SYNC, lng(1), lng(1000000000L), h("02"));
		assertThrows(IOException.class, () -> AvroParser.DEFAULT.read(in, Integer.class));
	}

	@Test void a12_blockCountBeyondCap() {
		var cap = AvroParser.create().maxElements(2).build();
		var in = container("\"int\"", "list", 5, cat(lng(1), lng(2), lng(3), lng(4), lng(5)));
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(in, List.class, Integer.class));
	}
}
