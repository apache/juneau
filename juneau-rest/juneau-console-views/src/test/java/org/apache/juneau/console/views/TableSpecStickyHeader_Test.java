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
package org.apache.juneau.console.views;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Sticky-header setting on {@link TableSpec}: emission and length validation. */
class TableSpecStickyHeader_Test extends TestBase {

	private static TableSpec base() {
		return TableSpec.create("orders").dataUrl("/orders/query").columns(Column.create("id"));
	}

	@Test void a01_unsetEmitsNothing() {
		assertFalse(base().toCardBody().containsKey("stickyHeader"));
	}

	@Test void a02_booleanValuesAreEmitted() {
		assertEquals(true, base().stickyHeader(true).toCardBody().get("stickyHeader"));
		assertEquals(false, base().stickyHeader(false).toCardBody().get("stickyHeader"));
	}

	@Test void a03_lengthIsEmitted() {
		assertEquals("60vh", base().stickyHeader("60vh").toCardBody().get("stickyHeader"));
	}

	@Test void a04_lastCallWins() {
		assertEquals(false, base().stickyHeader("60vh").stickyHeader(false).toCardBody().get("stickyHeader"));
		assertEquals("40vh", base().stickyHeader(false).stickyHeader("40vh").toCardBody().get("stickyHeader"));
	}

	@Test void b01_validLengthsPass() {
		for (var v : new String[] { "480px", "60vh", "60.5vh", "30em", "30rem", "50dvh", "50svh", "50lvh", "80%", "0px" })
			assertDoesNotThrow(() -> base().stickyHeader(v).validate(), v);
	}

	@Test void b02_invalidLengthsFail() {
		for (var v : new String[] { "calc(1px)", "var(--x)", "-5px", "", " ", "10", "px", "60 vh", "60vh;color:red", "60VH2" }) {
			var spec = base().stickyHeader(v);
			var e = assertThrows(IllegalStateException.class, spec::validate, v);
			assertTrue(e.getMessage().contains("stickyHeader"), e.getMessage());
		}
	}

	@Test void b03_nullLengthIsRejectedEagerly() {
		var spec = base();
		assertThrows(IllegalArgumentException.class, () -> spec.stickyHeader((String)null));
	}

	@Test void b04_booleanNeverFailsValidation() {
		assertDoesNotThrow(() -> base().stickyHeader(true).validate());
		assertDoesNotThrow(() -> base().stickyHeader(false).validate());
	}
}
