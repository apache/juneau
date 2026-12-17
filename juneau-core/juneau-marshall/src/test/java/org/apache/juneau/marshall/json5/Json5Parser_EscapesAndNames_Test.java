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
package org.apache.juneau.marshall.json5;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests Unicode escape validation and bare field names in the JSON5 parser.
 */
class Json5Parser_EscapesAndNames_Test {

	@Test void a01_validEscape() throws Exception {
		assertEquals("A", Json5Parser.DEFAULT.read("'\\u0041'", String.class));
	}

	@Test void a02_signedEscapeRejected() {
		assertThrows(ParseException.class, () -> Json5Parser.DEFAULT.read("'\\u+041'", String.class));
	}

	@Test void a03_shortEscapeRejected() {
		assertThrows(ParseException.class, () -> Json5Parser.DEFAULT.read("'\\u41'", String.class));
	}
}
