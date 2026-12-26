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

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Exercises the {@code integer} and {@code null} branches of {@link SchemaSubsetValidator#typeMatches}
 * directly. The shipped {@code juneau-page.schema.json} only ever uses {@code object}, {@code array},
 * {@code string} and {@code boolean}, so those two branches are otherwise never reached by
 * {@link PageContractSchema_Test}.
 */
@SuppressWarnings({
	"java:S1192" // Schema keywords and expected messages repeat across tests and read more clearly inline than as constants.
})
class SchemaSubsetValidator_Test extends TestBase {

	private static SchemaSubsetValidator validator(String type) {
		return new SchemaSubsetValidator(Map.of("type", type));
	}

	@Test void a01_integer_matchesIntegerAndLong() {
		assertEquals(List.of(), validator("integer").validate(1));
		assertEquals(List.of(), validator("integer").validate(1L));
	}

	@Test void a02_integer_rejectsNonIntegral() {
		assertEquals(List.of("$: expected integer"), validator("integer").validate("x"));
	}

	@Test void a02a_integer_acceptsNumbersWithNoFractionalPart() {
		for (var ok : new Object[]{1.0, 0.0, -3.0, 1e3f, new BigDecimal("2.00"), BigInteger.TEN, (short)2})
			assertEquals(List.of(), validator("integer").validate(ok), String.valueOf(ok));
		for (var bad : new Object[]{1.5, 0.1f, new BigDecimal("2.01"), Double.NaN, Double.POSITIVE_INFINITY})
			assertEquals(List.of("$: expected integer"), validator("integer").validate(bad), String.valueOf(bad));
	}

	@Test void a02b_minimum_rejectsSmallerNumbers_andIgnoresNonNumbers() {
		var v = new SchemaSubsetValidator(Map.of("type", "integer", "minimum", 1));
		assertEquals(List.of(), v.validate(1));
		assertEquals(List.of(), v.validate(2L));
		assertEquals(List.of("$: less than 1"), v.validate(0));
		assertEquals(List.of("$: less than 1"), v.validate(-5L));
	}

	@Test void a02c_minimum_withoutType_ignoresNonNumbers() {
		var v = new SchemaSubsetValidator(Map.of("minimum", 1));
		assertEquals(List.of(), v.validate("x"));
		assertEquals(List.of(), v.validate((Object)null));
		assertEquals(List.of("$: less than 1"), v.validate(0));
	}

	@Test void a02d_minimum_numberType_isInclusive_andAcceptsFractionsAboveIt() {
		var v = new SchemaSubsetValidator(Map.of("type", "number", "minimum", 1));
		assertEquals(List.of(), v.validate(1));
		assertEquals(List.of(), v.validate(1.5));
		assertEquals(List.of("$: less than 1"), v.validate(0));
		assertEquals(List.of("$: less than 1"), v.validate(0.5));
	}

	@Test void a02e_minimum_nonNumberInSchema_failsClearly() {
		var v = new SchemaSubsetValidator(Map.of("minimum", "1"));
		var e = assertThrows(IllegalStateException.class, () -> v.validate(5));
		assertTrue(e.getMessage().contains("'minimum' must be a number"), e.getMessage());
	}

	@Test void a02f_maximum_rejectsLargerNumbers_andIgnoresNonNumbers() {
		var v = new SchemaSubsetValidator(Map.of("type", "integer", "maximum", 8));
		assertEquals(List.of(), v.validate(8));
		assertEquals(List.of(), v.validate(1L));
		assertEquals(List.of("$: greater than 8"), v.validate(9));
		assertEquals(List.of("$: greater than 8"), v.validate(100000L));
	}

	@Test void a02g_maximum_withoutType_ignoresNonNumbers() {
		var v = new SchemaSubsetValidator(Map.of("maximum", 8));
		assertEquals(List.of(), v.validate("x"));
		assertEquals(List.of(), v.validate((Object)null));
		assertEquals(List.of("$: greater than 8"), v.validate(9));
	}

	@Test void a02h_maximum_nonNumberInSchema_failsClearly() {
		var v = new SchemaSubsetValidator(Map.of("maximum", "8"));
		var e = assertThrows(IllegalStateException.class, () -> v.validate(5));
		assertTrue(e.getMessage().contains("'maximum' must be a number"), e.getMessage());
	}

	@Test void a03_null_matchesNull() {
		assertEquals(List.of(), validator("null").validate(null));
	}

	@Test void a04_null_rejectsNonNull() {
		assertEquals(List.of("$: expected null"), validator("null").validate("x"));
	}

	@Test void a05_typeList_matchesAnyAlternative() {
		var v = new SchemaSubsetValidator(Map.of("type", List.of("string", "number")));
		assertEquals(List.of(), v.validate("x"));
		assertEquals(List.of(), v.validate(3));
		assertEquals(List.of("$: expected [string, number]"), v.validate(true));
	}

	@Test void a06_typeList_nonStringEntry_isUnsupportedType() {
		var v = new SchemaSubsetValidator(Map.of("type", List.of("string", 3)));
		var e = assertThrows(IllegalStateException.class, () -> v.validate(true));
		assertEquals("Unsupported type: 3", e.getMessage());
	}
}
