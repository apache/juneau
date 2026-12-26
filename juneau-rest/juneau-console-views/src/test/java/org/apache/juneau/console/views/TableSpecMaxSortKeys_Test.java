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

/** Multi-column sort limit on {@link TableSpec}: emission and range validation. */
class TableSpecMaxSortKeys_Test extends TestBase {

	private static TableSpec base() {
		return TableSpec.create("orders").dataUrl("/orders/query").columns(Column.create("a"), Column.create("b"), Column.create("c"));
	}

	@Test void a01_unsetEmitsNothing() {
		assertFalse(base().toCardBody().containsKey("maxSortKeys"));
	}

	@Test void a02_valueIsEmitted() {
		assertEquals(3, ((Number)base().maxSortKeys(3).toCardBody().get("maxSortKeys")).intValue());
	}

	@Test void b01_oneThroughEightPass() {
		for (var n = 1; n <= 8; n++) {
			var v = n;
			assertDoesNotThrow(() -> base().maxSortKeys(v).validate(), "n=" + n);
		}
	}

	@Test void b02_outOfRangeFails() {
		for (var n : new int[] { 0, 9, -1, 100 }) {
			var spec = base().maxSortKeys(n);
			var e = assertThrows(IllegalStateException.class, spec::validate, "n=" + n);
			assertTrue(e.getMessage().contains("maxSortKeys"), e.getMessage());
		}
	}

	@Test void c01_defaultOrderLongerThanLimitFails() {
		var spec = base().maxSortKeys(1).defaultOrder("a", TableSpec.Sort.ASC).defaultOrder("b", TableSpec.Sort.DESC);
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("maxSortKeys"), e.getMessage());
	}

	@Test void c02_defaultOrderWithinLimitPasses() {
		assertDoesNotThrow(() -> base().maxSortKeys(2).defaultOrder("a", TableSpec.Sort.ASC).defaultOrder("b", TableSpec.Sort.DESC).validate());
		assertDoesNotThrow(() -> base().defaultOrder("a", TableSpec.Sort.ASC).defaultOrder("b", TableSpec.Sort.DESC).defaultOrder("c", TableSpec.Sort.ASC).validate());
	}

	@Test void d01_effectiveLimitDefaultsToEight() {
		assertEquals(8, base().maxSortKeys());
		assertEquals(2, base().maxSortKeys(2).maxSortKeys());
	}

	@Test void e01_presetWithMoreSortKeysThanTheLimitFails() {
		var preset = FilterPreset.create("late").label("Late").sort("a", TableSpec.Sort.ASC).sort("b", TableSpec.Sort.DESC);
		var spec = base().maxSortKeys(1).columnConfig(true).filterPreset(preset);
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("maxSortKeys"), e.getMessage());
		assertDoesNotThrow(() -> base().maxSortKeys(2).columnConfig(true).filterPreset(preset).validate());
	}
}
