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
package org.apache.juneau.marshall.hocon;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.marshall.parser.*;
import org.junit.jupiter.api.*;

/**
 * Tests key-path bounds and base64 handling in the HOCON parser.
 */
class HoconParser_PathAndBase64_Test {

	public static class B {
		public byte[] data;
	}

	private static String dotted(int n) {
		return "a" + ".a".repeat(n - 1);
	}

	@Test void a01_longKeyPath_rejected() {
		var in = dotted(100_000) + " = 1\n";
		assertThrows(ParseException.class, () -> HoconParser.DEFAULT.read(in, Map.class));
	}

	@Test void a02_nestedKeyPath_rejected() {
		var in = "x { " + dotted(100_000) + " = 1 }\n";
		assertThrows(ParseException.class, () -> HoconParser.DEFAULT.read(in, Map.class));
	}

	@Test void a03_moderateKeyPath_parses() throws Exception {
		assertNotNull(HoconParser.DEFAULT.read(dotted(30) + " = 1\n", Map.class));
	}

	@Test void a04_invalidBase64_isParseException() {
		assertThrows(ParseException.class, () -> HoconParser.DEFAULT.read("data = \"!!not base64!!\"\n", B.class));
	}
}
