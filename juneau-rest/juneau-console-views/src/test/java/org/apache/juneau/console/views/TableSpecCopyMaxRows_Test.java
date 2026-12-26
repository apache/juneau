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

/** The client copy row limit on {@link TableSpec}, and the column export format id in the client catalog. */
class TableSpecCopyMaxRows_Test extends TestBase {

	private static TableSpec base() {
		return TableSpec.create("orders").dataUrl("/orders/query").columns(Column.create("a"), Column.create("b"));
	}

	@Test void a01_unsetEmitsNothing() {
		assertFalse(base().toCardBody().containsKey("copyMaxRows"));
	}

	@Test void a02_valueIsEmitted() {
		assertEquals(500, ((Number)base().copyMaxRows(500).toCardBody().get("copyMaxRows")).intValue());
	}

	@Test void a03_effectiveDefaultIsTenThousand() {
		assertEquals(10_000, base().copyMaxRows());
		assertEquals(25, base().copyMaxRows(25).copyMaxRows());
	}

	@Test void b01_edgesPass() {
		assertDoesNotThrow(() -> base().copyMaxRows(1).validate());
		assertDoesNotThrow(() -> base().copyMaxRows(100_000).validate());
	}

	@Test void b02_outOfRangeFails() {
		for (var n : new int[] { 0, -1, 100_001 }) {
			var spec = base().copyMaxRows(n);
			var e = assertThrows(IllegalStateException.class, spec::validate, "n=" + n);
			assertTrue(e.getMessage().contains("copyMaxRows"), e.getMessage());
		}
	}

	@Test void c01_catalogCarriesTheExplicitFormatId() {
		assertEquals("number", Column.create("a").exportFormat(ExportFormat.NUMBER).toCatalogMap().get("exportFormat"));
		assertEquals("iso", Column.create("a").exportFormat(ExportFormat.ISO).toCatalogMap().get("exportFormat"));
		assertEquals("bool", Column.create("a").exportFormat(ExportFormat.BOOL).toCatalogMap().get("exportFormat"));
		assertEquals("raw", Column.create("a").exportFormat(ExportFormat.RAW).toCatalogMap().get("exportFormat"));
		assertEquals("unsafe-raw", Column.create("a").exportFormat(ExportFormat.UNSAFE_RAW).toCatalogMap().get("exportFormat"));
		assertEquals("custom", Column.create("a").exportFormat(ExportFormat.custom(v -> v)).toCatalogMap().get("exportFormat"));
	}

	@Test void c02_catalogOmitsTheKeyWhenUnset() {
		assertFalse(Column.create("a").toCatalogMap().containsKey("exportFormat"));
	}

	@Test void c03_catalogNeverCarriesTheConversionItself() {
		var s = String.valueOf(Column.create("a").exportFormat(ExportFormat.custom(v -> "secret")).toCatalogMap());
		assertFalse(s.contains("secret") || s.contains("Lambda"), s);
	}
}
