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

import static org.apache.juneau.BasicTestUtils.*;
import static org.apache.juneau.marshall.smile.SmileVectors.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Bounds-check tests for the configurable length maximum on {@link SmileParser}.
 */
@SuppressWarnings({
	"unchecked" // Parser returns Object; cast to Map in tests.
})
class SmileParser_MaxLength_Test extends TestBase {

	private static final String H = "3A290A00";

	@Test
	void a01_vintStringLengthBeyondCap() {
		// Long ASCII string token followed by a payload longer than the default cap is rejected before it is buffered.
		var cap = SmileParser.create().maxLength(8).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "E0" + "61".repeat(9) + "FC"), Object.class));
	}

	@Test
	void a02_shortStringWithinCapAccepted() throws Exception {
		var cap = SmileParser.create().maxLength(8).build();
		assertEquals("aaaaaaaa", cap.read(bytes(H + "E0" + "61".repeat(8) + "FC"), Object.class));
	}

	@Test
	void a03_binaryLengthBeyondCap() {
		// Raw binary declaring 16 MiB + 1 bytes (VInt 0x01 00 00 00 + 0x81 -> value 0x1000001)
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> SmileParser.DEFAULT.read(bytes("3A290A04FD" + "100000" + "81"), Object.class));
	}

	@Test
	void a04_sevenBitBinaryLengthBeyondCap() {
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> SmileParser.DEFAULT.read(bytes(H + "E8" + "100000" + "81"), Object.class));
	}

	@Test
	void a05_arrayElementCountBeyondCap() {
		var cap = SmileParser.create().maxLength(3).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "F8" + "C0C0C0C0" + "F9"), Object.class));
	}

	@Test
	void a06_objectMemberCountBeyondCap() {
		var cap = SmileParser.create().maxLength(2).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "FA" + "8061C0" + "8062C0" + "8063C0" + "FB"), Object.class));
	}

	@Test
	void a07_longNameBeyondCap() {
		var cap = SmileParser.create().maxLength(4).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "FA34" + "61".repeat(5) + "FCC0FB"), Object.class));
	}

	@Test
	void a08_unterminatedLongStringBeyondCap() {
		// No terminator: the scan stops at the cap instead of consuming the whole input.
		var cap = SmileParser.create().maxLength(8).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "E0" + "61".repeat(100)), Object.class));
	}

	@Test
	void a09_bigIntegerLengthBeyondCap() {
		var cap = SmileParser.create().maxLength(4).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> cap.read(bytes(H + "26" + "88" + "00".repeat(9)), Object.class));
	}

	@Test
	void b01_maxLengthAffectsCacheKey() {
		var p1 = SmileParser.create().maxLength(100).build();
		var p2 = SmileParser.create().maxLength(200).build();
		var p3 = SmileParser.create().maxLength(100).build();
		assertNotSame(p1, p2);
		assertSame(p1, p3);
		assertEquals(100, p1.getMaxLength());
		assertEquals(200, p2.getMaxLength());
	}

	@Test
	void b02_zeroDisablesCap() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(JsonMapOf("data", new byte[32]));
		var p = SmileParser.create().maxLength(0).build();
		var parsed = (Map<String,Object>)p.read(bytes, Map.class, String.class, Object.class);
		assertEquals(32, ((byte[])parsed.get("data")).length);
	}

	@Test
	void b03_configurableCapEnforcedEndToEnd() throws Exception {
		var bytes = SmileSerializer.DEFAULT.write(JsonMapOf("data", new byte[32]));
		var strict = SmileParser.create().maxLength(8).build();
		assertThrowsWithMessage(IOException.class, "exceeds maximum", () -> strict.read(bytes, Map.class, String.class, Object.class));
		var lenient = SmileParser.create().maxLength(1024).build();
		assertEquals(32, ((byte[])((Map<String,Object>)lenient.read(bytes, Map.class, String.class, Object.class)).get("data")).length);
	}

	private static Map<String,Object> JsonMapOf(String k, Object v) {
		var m = new LinkedHashMap<String,Object>();
		m.put(k, v);
		return m;
	}
}
