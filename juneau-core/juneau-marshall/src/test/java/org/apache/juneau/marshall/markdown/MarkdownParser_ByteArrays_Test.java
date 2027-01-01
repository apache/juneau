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
package org.apache.juneau.marshall.markdown;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.*;
import org.junit.jupiter.api.*;

/**
 * Tests for reading <c>byte[]</c> elements and values of lists and maps.
 */
@SuppressWarnings({
	"unchecked" // Generic results of the parser are cast to their element types.
})
class MarkdownParser_ByteArrays_Test extends TestBase {

	private static final byte[] ONE_TWO_THREE = {1, 2, 3};
	private static final byte[] FOUR_FIVE_SIX = {4, 5, 6};

	private static final MarkdownParser BASE64 = MarkdownParser.create().binaryFormat(BinaryFormat.BASE64).build();

	@Test void a01_list() throws Exception {
		var r = (List<byte[]>)BASE64.read("- AQID\n- BAUG\n- *null*\n", List.class, byte[].class);
		assertArrayEquals(ONE_TWO_THREE, r.get(0));
		assertArrayEquals(FOUR_FIVE_SIX, r.get(1));
		assertNull(r.get(2));
	}

	@Test void a02_array() throws Exception {
		var r = BASE64.read("- AQID\n- BAUG\n", byte[][].class);
		assertArrayEquals(ONE_TWO_THREE, r[0]);
		assertArrayEquals(FOUR_FIVE_SIX, r[1]);
	}

	@Test void a03_mapValues() throws Exception {
		var r = (Map<String,byte[]>)BASE64.read("| Key | Value |\n|---|---|\n| foo | AQID |\n| bar | *null* |\n", Map.class, String.class, byte[].class);
		assertArrayEquals(ONE_TWO_THREE, r.get("foo"));
		assertNull(r.get("bar"));
	}

	@Test void a04_noBinaryFormat_keepsText() throws Exception {
		var r = MarkdownParser.create().build().read("- AQID\n", byte[][].class);
		assertArrayEquals("AQID".getBytes(), r[0]);
	}
}
