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
package org.apache.juneau.marshall.hjson;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests multiline string writing and parsing in Hjson.
 */
class Hjson_Multiline_Test extends TestBase {

	private static void rt(String v) throws Exception {
		var m = Map.of("k", v);
		var out = HjsonSerializer.DEFAULT.write(m);
		var back = HjsonParser.DEFAULT.read(out, Map.class, String.class, String.class);
		assertEquals(m, back, out);
	}

	@Test void a01_plainMultiline() throws Exception {
		rt("line1\nline2");
	}

	@Test void a02_indentedContinuationLine() throws Exception {
		rt("line1\n  indented\nline3");
	}

	@Test void a03_leadingSpacesOnFirstLine() throws Exception {
		rt("  lead\nsecond");
	}


	@Test void a05_tabIndentedContinuationLine() throws Exception {
		rt("a\n\tb");
	}

	@Test void a06_tripleQuoteInsideValue() throws Exception {
		rt("a\n\'\'\'b");
	}

	@Test void a07_carriageReturn() throws Exception {
		rt("a\r\nb");
	}

	@Test void a08_parseTabIndentedMultiline() throws Exception {
		var m = (Map<?,?>)HjsonParser.DEFAULT.read("{\n  k:\n    \'\'\'\n    a\n\tb\n    \'\'\'\n}", Map.class, String.class, String.class);
		assertNotNull(m.get("k"));
	}


	@Test void b01_valueEndingWithNewlineIsWritten() throws Exception {
		assertFalse(HjsonSerializer.DEFAULT.write(Map.of("k", "a\nb\n")).isEmpty());
	}
}
