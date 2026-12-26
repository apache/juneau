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
package org.apache.juneau.commons.svl;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.commons.*;
import org.junit.jupiter.api.*;

/** Tests for the default function allowlist of {@link VarResolver}. */
class VarResolver_DefaultAllowList_Test extends TestBase {

	/** A function outside the built-in catalog. */
	public static class Nums implements VarFunction {
		@Override public String name() { return "nums"; }
		@Override public int minArity() { return 0; }
		@Override public int maxArity() { return 0; }
		@Override public String invoke(VarResolverSession session, List<Object> args) { return "nums"; }
		@Override public Object invokeValue(VarResolverSession session, List<Object> args) { return List.of(1L, 2L, 3L); }
	}

	private static VarResolver.Builder base(boolean strict) {
		return VarResolver.create().defaultFunctions().functions(new Nums()).strict(strict);
	}

	private static String msg(VarResolver vr, String t) {
		return assertThrows(ExprException.class, () -> vr.resolve(t)).getMessage();
	}

	@Test void a01_defaultPermitsListedFunctions() {
		var vr = base(true).build();
		assertEquals("3", vr.resolve("#{1+2}"));
		assertEquals("A", vr.resolve("#{upper('a')}"));
		assertEquals("abc", vr.resolve("#{pathToken('abc')}"));
		assertEquals("2", vr.resolve("#{max(1, 2)}"));
	}

	@Test void a02_defaultDeniesUnlistedBuiltIns() {
		var vr = base(true).build();
		for (var t : new String[]{"#{now()}", "#{uuid()}", "#{rand()}", "#{repeat('a', 3)}", "#{replaceRegex('a', 'a', 'b')}", "#{match('a', 'a')}", "#{urlEncode('a b')}", "#{jsonPath('{}', 'a')}"})
			assertTrue(msg(vr, t).contains("is not permitted"), t);
	}

	@Test void a03_defaultDeniesUnlistedBuiltIns_lenient() {
		var vr = base(false).build();
		assertEquals("#{now()}", vr.resolve("#{now()}"));
		assertEquals("x #{uuid()} y", vr.resolve("x #{uuid()} y"));
	}

	@Test void a04_defaultDeniesRegisteredFunctions() {
		var vr = base(true).build();
		assertTrue(msg(vr, "#{nums()}").contains("function 'nums' is not permitted"));
		assertTrue(vr.createSession().isFunctionDenied("nums"));
	}

	@Test void a05_defaultResolverDeniesUnlisted() {
		assertEquals("#{now()}", VarResolver.DEFAULT.resolve("#{now()}"));
		assertEquals("A", VarResolver.DEFAULT.resolve("#{upper('a')}"));
	}

	@Test void b01_allowFunctionsAddsToDefaults() {
		var vr = base(true).allowFunctions("nums", "uuid").build();
		assertEquals("[2,3]", vr.resolve("#{nums().?[this > 1]}"));
		assertEquals(36, vr.resolve("#{uuid()}").length());
		assertEquals("A", vr.resolve("#{upper('a')}"));
		assertTrue(msg(vr, "#{now()}").contains("is not permitted"));
	}

	@Test void b02_allowAll() {
		var vr = base(true).allowFunctions("*").build();
		assertEquals("[1,2,3]", vr.resolve("#{nums()}"));
		assertEquals(36, vr.resolve("#{uuid()}").length());
	}

	@Test void b03_allowOnlyReplacesDefaults() {
		var vr = base(true).allowOnlyFunctions("nums").build();
		assertEquals("[1,2,3]", vr.resolve("#{nums()}"));
		assertTrue(msg(vr, "#{upper('a')}").contains("is not permitted"));
		assertTrue(msg(vr, "#{1+2}").contains("is not permitted"));
		var none = base(true).allowOnlyFunctions().build();
		assertTrue(msg(none, "#{upper('a')}").contains("is not permitted"));
	}

	@Test void b04_allowOnlyThenAllowIsAdditive() {
		var vr = base(true).allowOnlyFunctions("upper").allowFunctions("$op.*").build();
		assertEquals("A", vr.resolve("#{upper('a')}"));
		assertEquals("3", vr.resolve("#{1+2}"));
		assertTrue(msg(vr, "#{lower('A')}").contains("is not permitted"));
	}

	@Test void c01_copyPreservesDefault() {
		var c = base(true).build().copy().build();
		assertTrue(msg(c, "#{now()}").contains("is not permitted"));
		assertEquals("A", c.resolve("#{upper('a')}"));
	}

	@Test void c02_copyCanWidenDefaultResolver() {
		var vr = VarResolver.DEFAULT.copy().strict(true).allowFunctions("now").build();
		assertFalse(vr.resolve("#{now()}").isEmpty());
	}

	@Test void d01_defaultListNamesExist() {
		var s = VarResolver.create().defaultFunctions().allowFunctions("*").build().createSession();
		for (var n : VarResolver.DEFAULT_ALLOWED_FUNCTIONS)
			if (n.indexOf('*') < 0)
				assertNotNull(s.findFunction(n), n);
	}

	@Test void d02_defaultListUnmodifiable() {
		assertThrows(UnsupportedOperationException.class, () -> VarResolver.DEFAULT_ALLOWED_FUNCTIONS.add("now"));
	}

	@Test void d03_nullPatternsRejected() {
		var b = base(true);
		assertThrows(NullPointerException.class, () -> b.allowOnlyFunctions((String[])null));
		assertThrows(NullPointerException.class, () -> b.allowOnlyFunctions("a", null));
	}
}
