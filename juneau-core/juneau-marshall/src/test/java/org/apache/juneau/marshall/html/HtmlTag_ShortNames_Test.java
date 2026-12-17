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
package org.apache.juneau.marshall.html;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.*;

/**
 * Tests that {@link HtmlTag#forString(String, boolean)} tolerates short and unknown names.
 */
class HtmlTag_ShortNames_Test {

	@Test void a01_shortNames_returnNull() {
		for (var n : new String[]{"s", "b", "t", "n", "nu", ""})
			assertNull(HtmlTag.forString(n, false), n);
	}

	@Test void a02_knownNames_resolve() {
		assertEquals(HtmlTag.UL, HtmlTag.forString("ul", false));
		assertEquals(HtmlTag.NULL, HtmlTag.forString("null", false));
		assertEquals(HtmlTag.X_TR, HtmlTag.forString("tr", true));
	}

	@Test void a03_parseShortElementNames_doesNotThrowIndexError() {
		assertDoesNotThrow(() -> {
			try {
				HtmlParser.DEFAULT.read("<s>x</s>", Object.class);
			} catch (@SuppressWarnings("unused") org.apache.juneau.marshall.parser.ParseException e) {
				// Parse errors are acceptable; index errors are not.
			}
		});
	}
}
