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
package org.apache.juneau.marshall.json;

import static org.junit.jupiter.api.Assertions.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;

import org.apache.juneau.marshall.json5.*;
import org.apache.juneau.marshall.json5l.*;
import org.apache.juneau.marshall.jsonl.*;
import org.apache.juneau.marshall.stream.*;
import org.junit.jupiter.api.*;

/**
 * Tests that token readers decode byte input strictly, like the databind path: malformed byte sequences are
 * reported rather than silently replaced.
 */
@SuppressWarnings({
	"resource" // Readers are closed via try-with-resources.
})
class JsonTokenReader_StrictDecoding_Test {

	private static final byte[] BAD = {'{', '"', 'a', '"', ':', '"', 'x', (byte)0xFF, 'y', '"', '}', '\n'};

	private static void drain(TokenReader r) throws Exception {
		while (r.next() != TokenType.END_OF_STREAM) { /* consume */ }
	}

	private static final byte[] GOOD = "{\"a\":\"xy\"}\n".getBytes(UTF_8);

	@Test void a01_json_malformedBytes_rejected() {
		assertThrows(Exception.class, () -> {
			try (var r = JsonParser.DEFAULT.readTokens(new ByteArrayInputStream(BAD))) { drain(r); }
		});
	}

	@Test void a02_json5_malformedBytes_rejected() {
		assertThrows(Exception.class, () -> {
			try (var r = Json5Parser.DEFAULT.readTokens(new ByteArrayInputStream(BAD))) { drain(r); }
		});
	}

	@Test void a03_json5l_malformedBytes_rejected() {
		assertThrows(Exception.class, () -> {
			try (var r = Json5lParser.DEFAULT.readTokens(new ByteArrayInputStream(BAD))) { drain(r); }
		});
	}

	@Test void a04_jsonl_malformedBytes_rejected() {
		assertThrows(Exception.class, () -> {
			try (var r = JsonlParser.DEFAULT.readTokens(new ByteArrayInputStream(BAD))) { drain(r); }
		});
	}

	@Test void b01_validBytes_stillRead() throws Exception {
		try (var r = JsonParser.DEFAULT.readTokens(new ByteArrayInputStream(GOOD))) { drain(r); }
		try (var r = Json5Parser.DEFAULT.readTokens(new ByteArrayInputStream(GOOD))) { drain(r); }
		try (var r = Json5lParser.DEFAULT.readTokens(new ByteArrayInputStream(GOOD))) { drain(r); }
		try (var r = JsonlParser.DEFAULT.readTokens(new ByteArrayInputStream(GOOD))) { drain(r); }
	}
}
