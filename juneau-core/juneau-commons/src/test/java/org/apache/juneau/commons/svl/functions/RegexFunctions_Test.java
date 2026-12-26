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
package org.apache.juneau.commons.svl.functions;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.commons.*;
import org.apache.juneau.commons.svl.*;
import org.junit.jupiter.api.*;

/** Tests for {@link RegexFunctions}. */
class RegexFunctions_Test extends TestBase {

	private final VarResolver vr = VarResolver.create().allowFunctions("*").functions(RegexFunctions.ALL).build();

	@Test void a01_match_true() { assertEquals("true", vr.resolve("#{match('hello123', '\\d+')}")); }
	@Test void a02_match_false() { assertEquals("false", vr.resolve("#{match('hello', '\\d+')}")); }

	@Test void a03_extract_full() { assertEquals("123", vr.resolve("#{extract('hello123world', '\\d+')}")); }
	@Test void a04_extract_group() {
		assertEquals("hello", vr.resolve("#{extract('name=hello;', 'name=([a-z]+);', 1)}"));
	}

	@Test void a05_replaceRegex() { assertEquals("hX", vr.resolve("#{replaceRegex('hello', 'e.lo', 'X')}")); }
}
