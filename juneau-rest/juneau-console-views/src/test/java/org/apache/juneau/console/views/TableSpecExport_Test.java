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

import java.time.Instant;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** Export settings on {@link TableSpec}: defaults, validation and contract emission. */
class TableSpecExport_Test extends TestBase {

	private static TableSpec base() {
		return TableSpec.create("orders").dataUrl("/orders/query").dataMode(TableSpec.DataMode.SERVER).rowIdField("id")
			.columns(Column.create("id"));
	}

	@Test void a01_defaultsAreNotEmitted() {
		var body = base().toCardBody();
		assertFalse(body.containsKey("exportUrl"));
		assertFalse(body.containsKey("exportAsyncAbove"));
		assertFalse(body.containsKey("exportMaxRows"));
		assertFalse(body.containsKey("exportFilename"));
	}

	@Test void a02_setValuesAreEmitted() {
		var body = base().exportUrl("/orders/export").exportAsyncAbove(1000).exportMaxRows(5000).exportFilename("orders.v2").toCardBody();
		assertEquals("/orders/export", body.get("exportUrl"));
		assertEquals(1000L, ((Number)body.get("exportAsyncAbove")).longValue());
		assertEquals(5000L, ((Number)body.get("exportMaxRows")).longValue());
		assertEquals("orders.v2", body.get("exportFilename"));
	}

	@Test void a03_accessorsFallBackToDefaults() {
		var t = base();
		assertNull(t.exportUrl());
		assertEquals(TableSpec.DEFAULT_EXPORT_ASYNC_ABOVE, t.exportAsyncAbove());
		assertEquals(TableSpec.DEFAULT_EXPORT_MAX_ROWS, t.exportMaxRows());
		assertEquals("orders", t.exportFilename());
	}

	@Test void b01_serverExportItemNeedsExportUrl() {
		var spec = base().ribbon(List.of(RibbonItem.export("csv")));
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("exportUrl"), e.getMessage());
	}

	@Test void b02_serverExportItemNeedsServerDataMode() {
		var spec = TableSpec.create("t").dataUrl("/d").rowIdField("id").columns(Column.create("id")).exportUrl("/e").ribbon(List.of(RibbonItem.export("csv")));
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("server"), e.getMessage());
	}

	@Test void b03_serverExportItemNeedsARowIdColumn() {
		var spec = TableSpec.create("t").dataUrl("/d").dataMode(TableSpec.DataMode.SERVER).columns(Column.create("id")).exportUrl("/e").ribbon(List.of(RibbonItem.export("csv")));
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("rowIdField"), e.getMessage());
	}

	@Test void b04_validServerExportPasses() {
		assertDoesNotThrow(() -> base().exportUrl("/e").ribbon(List.of(RibbonItem.export())).validate());
	}

	@Test void b05_selectionRowIdFieldSatisfiesTheRowIdRequirement() {
		var spec = TableSpec.create("t").dataUrl("/d").dataMode(TableSpec.DataMode.SERVER).columns(Column.create("id")).exportUrl("/e")
			.selection(SelectionDef.create("id")).ribbon(List.of(RibbonItem.export("csv")));
		assertDoesNotThrow(spec::validate);
	}

	@Test void c01_asyncAboveMustBePositiveAndNotAboveMax() {
		var zero = base().exportUrl("/e").exportAsyncAbove(0);
		var aboveMax = base().exportUrl("/e").exportAsyncAbove(10).exportMaxRows(5);
		assertThrows(IllegalStateException.class, zero::validate);
		assertThrows(IllegalStateException.class, aboveMax::validate);
		assertDoesNotThrow(() -> base().exportUrl("/e").exportAsyncAbove(5).exportMaxRows(5).validate());
	}

	@Test void c02_filenameMustMatchTheAllowedPattern() {
		for (var bad : List.of("", "a/b", "a b", "..\\x", "x\r\nSet-Cookie: a=b", "a".repeat(65), "é")) {
			var spec = base().exportUrl("/e").exportFilename(bad);
			assertThrows(IllegalStateException.class, spec::validate, bad);
		}
		for (var ok : List.of("orders", "orders.v2", "a_b-c", "a".repeat(64)))
			assertDoesNotThrow(() -> base().exportUrl("/e").exportFilename(ok).validate(), ok);
	}

	@Test void d01_buttonsExportKeepsItsOwnRules() {
		assertDoesNotThrow(() -> base().ribbon(List.of(RibbonItem.exportButtons("export-copy", "csv"))).validate());
	}

	@Test void a04_exportFilenameReturnsTheConfiguredName() {
		assertEquals("orders.v2", base().exportFilename("orders.v2").exportFilename());
	}

	public static class Row {
		public String id;
		public Date placed;
		public Instant shipped;
		public int qty;
		public Map<String,Object> extra;
	}

	@Test void a05_dateColumnsOfTheRowTypeCarryTheIsoFormat() {
		var spec = TableSpec.create("orders").dataUrl("/orders/query").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").rowType(Row.class)
			.columns(Column.create("id"), Column.create("placed"), Column.create("shipped"), Column.create("qty"), Column.create("extra"),
				Column.create("missing"), Column.create("custom").exportFormat(ExportFormat.UNSAFE_RAW));
		var cols = (List<?>)spec.toCardBody().get("columns");
		var formats = new ArrayList<Object>();
		for (var c : cols)
			formats.add(((Map<?,?>)c).get("exportFormat"));
		assertEquals(Arrays.asList(null, "iso", "iso", null, null, null, "unsafe-raw"), formats);
	}

	@Test void a06_withoutARowTypeClassNoFormatIsAdded() {
		var spec = TableSpec.create("orders").dataUrl("/orders/query").rowType("Row").columns(Column.create("placed"));
		assertNull(((Map<?,?>)((List<?>)spec.toCardBody().get("columns")).get(0)).get("exportFormat"));
	}

	@Test void e01_aFilterPresetWithoutALabelIsRejected() {
		var spec = base().columnConfig(true).filterPreset(FilterPreset.create("open"));
		var e = assertThrows(IllegalStateException.class, spec::validate);
		assertTrue(e.getMessage().contains("needs a label"), e.getMessage());
	}
}
