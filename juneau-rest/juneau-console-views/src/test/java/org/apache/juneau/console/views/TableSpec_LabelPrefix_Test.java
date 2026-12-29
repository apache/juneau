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

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** Label-prefix resolution of {@link TableSpec#labels(LabelSource, String)} and the {@code labelKey} setters. */
class TableSpec_LabelPrefix_Test extends TestBase {

	private static LabelSource src(String...kv) {
		var m = new HashMap<String,String>();
		for (var i = 0; i < kv.length; i += 2)
			m.put(kv[i], kv[i + 1]);
		return m::get;
	}

	private static TableSpec base() {
		return TableSpec.create("contacts").dataUrl("/d").columnConfig(true);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// labelKey on the elements
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_labelKey_column() {
		var c = Column.create("x").labelKey("y");
		assertEquals("y", c.labelKey());
		var bareColumn = Column.create("x");
		assertThrows(IllegalArgumentException.class, () -> bareColumn.labelKey(null));
		assertThrows(IllegalArgumentException.class, () -> bareColumn.labelKey(""));
		assertThrows(IllegalArgumentException.class, () -> bareColumn.labelKey("  "));
	}

	@Test void a02_labelKey_preset() {
		var p = FilterPreset.create("x").labelKey("y");
		assertEquals("y", p.labelKey());
		var barePreset = FilterPreset.create("x");
		assertThrows(IllegalArgumentException.class, () -> barePreset.labelKey(null));
		assertThrows(IllegalArgumentException.class, () -> barePreset.labelKey(""));
		assertThrows(IllegalArgumentException.class, () -> barePreset.labelKey("  "));
	}

	@Test void a03_labelKey_rowAction() {
		var a = RowAction.create("x").labelKey("y");
		assertEquals("y", a.labelKey());
		var bareAction = RowAction.create("x");
		assertThrows(IllegalArgumentException.class, () -> bareAction.labelKey(null));
		assertThrows(IllegalArgumentException.class, () -> bareAction.labelKey(""));
		assertThrows(IllegalArgumentException.class, () -> bareAction.labelKey("  "));
	}

	@Test void a04_labelKey_notInCatalog() {
		assertEquals(Column.create("x").toCatalogMap(), Column.create("x").labelKey("y").toCatalogMap());
		var json = Json.of(RowAction.create("x").label("X").labelKey("y"));
		assertFalse(json.contains("labelKey"), json);
		assertFalse(Json.of(FilterPreset.create("x").label("X").labelKey("y").toMap()).contains("labelKey"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// Resolution
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_resolveById() {
		var c = Column.create("a");
		var p = FilterPreset.create("x");
		var a = RowAction.create("e");
		base().labels(src("p.col.a", "A!", "p.preset.x", "X!", "p.action.e", "E!"), "p")
			.columns(c).filterPreset(p).rowActions(a);
		assertEquals("A!", c.label());
		assertEquals("X!", p.label());
		assertEquals("E!", a.label);
	}

	@Test void b02_labelKeyOverride() {
		var c = Column.create("accountName").labelKey("account");
		var p = FilterPreset.create("x").labelKey("other");
		var a = RowAction.create("edit-status").labelKey("edit");
		var t = base().labels(src("p.col.account", "Account", "p.preset.other", "Other", "p.action.edit", "Edit"), "p")
			.columns(c).filterPreset(p).rowActions(a);
		assertEquals("Account", c.label());
		assertEquals("Other", p.label());
		assertEquals("Edit", a.label);
		assertTrue(t.unresolvedLabelKeys().isEmpty());
	}

	@Test void b03_explicitLabelWins() {
		var c = Column.create("a").label("Literal");
		var p = FilterPreset.create("x").label("Literal");
		var a = RowAction.create("e").label("Literal");
		base().labels(src("p.col.a", "A!", "p.preset.x", "X!", "p.action.e", "E!"), "p")
			.columns(c).filterPreset(p).rowActions(a);
		assertEquals("Literal", c.label());
		assertEquals("Literal", p.label());
		assertEquals("Literal", a.label);
	}

	@Test void b04_labelAndLabelKeyRejected() {
		var t = base().labels(src(), "p").columns(Column.create("accountName").label("L").labelKey("account"));
		var e = assertThrows(IllegalStateException.class, t::validate);
		assertTrue(e.getMessage().contains("Column 'accountName'"), e.getMessage());
		var t2 = base().labels(src(), "p").columns(Column.create("c"))
			.rowActions(RowAction.create("e").label("L").labelKey("edit").endpoint("/e"));
		var e2 = assertThrows(IllegalStateException.class, t2::validate);
		assertTrue(e2.getMessage().contains("RowAction 'e'"), e2.getMessage());
		var t3 = base().labels(src(), "p").columns(Column.create("c"))
			.filterPreset(FilterPreset.create("x").label("L").labelKey("y"));
		var e3 = assertThrows(IllegalStateException.class, t3::validate);
		assertTrue(e3.getMessage().contains("FilterPreset 'x'"), e3.getMessage());
	}

	@Test void b05_missingKeyFallsBackToId() {
		var c = Column.create("a");
		var t = base().labels(src("p.preset.y", "Why"), "p").columns(c)
			.filterPreset(FilterPreset.create("x")).filterPreset(FilterPreset.create("y"))
			.rowActions(RowAction.create("e").endpoint("/e"));
		assertEquals("a", c.label());
		assertEquals(List.of("p.col.a", "p.preset.x", "p.action.e"), t.unresolvedLabelKeys());
		t.validate();

		var ok = base().labels(src("p.col.a", "A"), "p").columns(Column.create("a"));
		assertTrue(ok.unresolvedLabelKeys().isEmpty());
	}

	@Test void b06_orderIndependent() {
		var s = src("p.col.a", "A!", "p.col.b", "B!", "p.preset.x", "X!", "p.action.e", "E!");
		var first = base().labels(s, "p").columns(Column.create("a"), Column.create("b"))
			.filterPreset(FilterPreset.create("x")).rowActions(RowAction.create("e").endpoint("/e"));
		var middle = base().columns(Column.create("a"), Column.create("b")).labels(s, "p")
			.filterPreset(FilterPreset.create("x")).rowActions(RowAction.create("e").endpoint("/e"));
		var last = base().columns(Column.create("a"), Column.create("b"))
			.filterPreset(FilterPreset.create("x")).rowActions(RowAction.create("e").endpoint("/e")).labels(s, "p");
		assertEquals(first.toCardBody(), middle.toCardBody());
		assertEquals(first.toCardBody(), last.toCardBody());
	}

	@Test void b07_relabelOnSecondCall() {
		var derived = Column.create("a");
		var explicit = Column.create("b").label("Literal");
		var t = base().columns(derived, explicit).labels(src("p.col.a", "A1", "p.col.b", "B1"), "p");
		assertEquals("A1", derived.label());
		t.labels(src("q.col.a", "A2", "q.col.b", "B2"), "q");
		assertEquals("A2", derived.label());
		assertEquals("Literal", explicit.label());
		assertTrue(t.unresolvedLabelKeys().isEmpty());
	}

	@Test void b08_guards() {
		var t = base();
		var s = src();
		assertThrows(IllegalArgumentException.class, () -> t.labels(null, "p"));
		assertThrows(IllegalArgumentException.class, () -> t.labels(s, null));
		assertThrows(IllegalArgumentException.class, () -> t.labels(s, ""));
		assertThrows(IllegalArgumentException.class, () -> t.labels(s, "  "));
	}

	@Test void b09_labelKeyWithoutLabels() {
		var t = base().columns(Column.create("accountName").labelKey("account"));
		var e = assertThrows(IllegalStateException.class, t::validate);
		assertEquals("Column 'accountName' sets labelKey 'account' but TableSpec 'contacts' has no labels(...).", e.getMessage());

		var plain = base().columns(Column.create("a"));
		plain.validate();
	}

	@Test void b10_catalogParity() {
		var s = src("p.col.a", "Alpha", "p.col.b", "Beta", "p.preset.x", "Ex", "p.action.e", "Edit");
		var literal = base().columns(Column.create("a").label("Alpha"), Column.create("b").label("Beta"))
			.filterPreset(FilterPreset.create("x").label("Ex"))
			.rowActions(RowAction.create("e").label("Edit").endpoint("/e"));
		var convention = base().labels(s, "p").columns(Column.create("a"), Column.create("b"))
			.filterPreset(FilterPreset.create("x"))
			.rowActions(RowAction.create("e").endpoint("/e"));
		assertEquals(literal.toCardBody(), convention.toCardBody());
		assertFalse(Json.of(convention.toCardBody()).contains("labelKey"));
	}

	@Test void b11_bulkActionsResolve() {
		var s = src("p.action.go", "Go!", "p.action.other", "Other!");
		var bulk = BulkMutateDef.create(WritePermit.forCapability("x.go"), SelectionDef.create("id"))
			.actions(RowAction.create("go").endpoint("/g"), RowAction.create("zip").labelKey("other").endpoint("/z"));
		var t = base().labels(s, "p").bulk(bulk);
		assertEquals("Go!", bulk.actions.get(0).label);
		assertEquals("Other!", bulk.actions.get(1).label);
		assertEquals(List.of(), t.unresolvedLabelKeys());
	}
}
