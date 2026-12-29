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
package org.apache.juneau.console;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Schema rules for the contract's {@code header.search} member. */
class HeaderSearchSchema_Test extends TestBase {

	private static String base() throws IOException {
		try (var in = HeaderSearchSchema_Test.class.getResourceAsStream("/contracts/valid-switcher.json")) {
			assertNotNull(in);
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	private static String withSearch(String search) throws IOException {
		var b = base();
		assertFalse(b.contains("\"header\""), "fixture is expected to have no header");
		var i = b.indexOf('{');
		return b.substring(0, i + 1) + "\"header\":{\"search\":" + search + "}," + b.substring(i + 1);
	}

	private static boolean valid(String search) throws IOException {
		return PageContractSchema.get().validate(withSearch(search)).isEmpty();
	}

	@Test void a01_endpointOnlyIsValid() throws Exception {
		assertTrue(valid("{\"endpoint\":\"/console/search\"}"));
	}

	@Test void a02_optionsAreValid() throws Exception {
		assertTrue(valid("{\"endpoint\":\"/console/search\",\"minChars\":1,\"limit\":10}"));
	}

	@Test void b01_endpointRequired() throws Exception {
		assertFalse(valid("{\"limit\":5}"));
	}

	@Test void b02_endpointMustBeASingleSlashPath() throws Exception {
		assertFalse(valid("{\"endpoint\":\"//other.example/s\"}"));
		assertFalse(valid("{\"endpoint\":\"https://other.example/s\"}"));
		assertFalse(valid("{\"endpoint\":\"search\"}"));
	}

	@Test void b03_numbersAreBounded() throws Exception {
		assertFalse(valid("{\"endpoint\":\"/s\",\"minChars\":0}"));
		assertFalse(valid("{\"endpoint\":\"/s\",\"minChars\":11}"));
		assertFalse(valid("{\"endpoint\":\"/s\",\"limit\":0}"));
		assertFalse(valid("{\"endpoint\":\"/s\",\"limit\":11}"));
		assertFalse(valid("{\"endpoint\":\"/s\",\"limit\":\"5\"}"));
	}

	@Test void b04_unknownMemberRejected() throws Exception {
		assertFalse(valid("{\"endpoint\":\"/s\",\"extra\":1}"));
	}
}
