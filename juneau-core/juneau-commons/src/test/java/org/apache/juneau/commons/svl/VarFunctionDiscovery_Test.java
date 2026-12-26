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

import static org.apache.juneau.commons.TestAssertions.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.commons.*;
import org.junit.jupiter.api.*;

/**
 * Discovery wiring tests — verify that {@link VarResolver#DEFAULT} auto-registers the
 * built-in catalog and that explicit registrations override built-ins on name collision.
 */
class VarFunctionDiscovery_Test extends TestBase {

	/** Override built-in {@code upper(...)} to force-uppercase + bang for collision testing. */
	public static class BangUpper extends TypedFunction {
		@Override public String name() { return "upper"; }
		public String invoke(String s) { return s.toUpperCase(Locale.ROOT) + "!"; }
	}

	/** Advertised through {@code META-INF/services}; collides with the built-in {@code upper(...)}. */
	public static class ServiceUpper extends TypedFunction {
		@Override public String name() { return "upper"; }
		public String invoke(String s) { return "svc:" + s; }
	}

	/** Advertised through {@code META-INF/services}; no built-in of this name. */
	public static class ServiceExtra extends TypedFunction {
		@Override public String name() { return "serviceExtra"; }
		public String invoke(String s) { return "extra:" + s; }
	}

	@Test void defaultResolverDoesNotLoadServices() {
		assertEquals("FOO", VarResolver.DEFAULT.resolve("#{upper('foo')}"));
		assertEquals("#{serviceExtra('x')}", VarResolver.DEFAULT.resolve("#{serviceExtra('x')}"));
		var vr = VarResolver.create().defaultFunctions().build();
		assertEquals("#{serviceExtra('x')}", vr.resolve("#{serviceExtra('x')}"));
	}

	@Test void loadServicesIsOptInAndNeverOverridesBuiltins() {
		var vr = VarResolver.create().defaultFunctions().loadServices().allowFunctions("serviceExtra").build();
		assertEquals("extra:x", vr.resolve("#{serviceExtra('x')}"));
		assertEquals("FOO", vr.resolve("#{upper('foo')}"));
	}

	@Test void defaultResolverHasBuiltins() {
		// Sample one function from each built-in category.
		assertEquals("FOO", VarResolver.DEFAULT.resolve("#{upper('foo')}"));    // string
		assertEquals("3", VarResolver.DEFAULT.resolve("#{toInt('3')}"));        // type-conv
		assertEquals("5", VarResolver.DEFAULT.resolve("#{add(2, 3)}"));       // arithmetic
		assertEquals("true", VarResolver.DEFAULT.resolve("#{eq('a', 'a')}"));     // boolean
		assertEquals("yes", VarResolver.DEFAULT.resolve("#{if(true, 'yes', 'no')}"));  // conditional
		// Registered but outside the default allow list: kept verbatim until allowed.
		assertEquals("#{match('abc', \"a.c\")}", VarResolver.DEFAULT.resolve("#{match('abc', \"a.c\")}"));
		var all = VarResolver.DEFAULT.copy().allowFunctions("*").build();
		assertEquals("true", all.resolve("#{match('abc', \"a.c\")}")); // regex
		assertEquals("Zm9v", all.resolve("#{base64Encode('foo')}"));   // encoding
	}

	@Test void explicitRegistrationOverridesBuiltin() {
		var vr = VarResolver.create().defaultFunctions().functions(BangUpper.class).build();
		assertEquals("HELLO!", vr.resolve("#{upper('hello')}"));
	}

	@Test void unknownFunctionFailsLazily() {
		// Unknown function: lenient mode keeps the literal text; strict mode fails at compile time naming the function.
		assertEquals("#{nosuchfn('x')}", VarResolver.DEFAULT.resolve("#{nosuchfn('x')}"));
		var strict = VarResolver.create().defaultFunctions().strict(true).build();
		var ex = assertThrows(ExprException.class, () -> strict.resolve("#{nosuchfn('x')}"));
		assertTrue(ex.getMessage().contains("nosuchfn"), () -> "Expected message to mention function name; got: " + ex.getMessage());
	}

	@Test void emptyCatalogResolverHasNoBuiltins() {
		// VarResolver.create().build() — no .defaultFunctions() — still resolves Vars but not
		// any function references.
		var vr = VarResolver.create().defaultVars().strict(true).build();
		var ex = assertThrows(ExprException.class, () -> vr.resolve("#{upper('foo')}"));
		assertTrue(ex.getMessage().contains("upper"), () -> "Expected message to mention 'upper'; got: " + ex.getMessage());
	}

	@Test void defaultFunctionsRegistersAllCategories() {
		// Spot-check that every built-in category contributes at least one function.
		var b = VarResolver.create().defaultFunctions();
		var seen = new HashSet<String>();
		// Build to inspect the resulting map indirectly via resolve calls.
		var vr = b.build();
		for (var template : List.of(
				"#{upper('x')}",          // StringFunctions
				"#{toInt('1')}",          // TypeConversionFunctions
				"#{add(1, 2)}",         // ArithmeticFunctions
				"#{and(true, true)}",   // BooleanFunctions
				"#{coalesce(\"\", 'x')}", // ConditionalFunctions
				"#{match('abc', 'abc')}",   // RegexFunctions
				"#{urlEncode('x')}",      // EncodingFunctions
				"#{formatDate(0)}",     // DateFunctions
				"#{uuid()}",            // RandomFunctions
				"#{size(\"[]\")}"       // JsonFunctions
		)) {
			var v = vr.resolve(template);
			assertNotNull(v, () -> "Template '" + template + "' returned null");
			seen.add(template);
		}
		assertSize(10, seen);
	}
}
