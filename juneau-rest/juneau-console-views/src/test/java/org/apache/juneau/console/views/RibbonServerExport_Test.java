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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** The redefined {@code export} ribbon item (server mode) and the {@code exportButtons} opt-in. */
class RibbonServerExport_Test extends TestBase {

	private static Optional<RibbonItem> byId(List<RibbonItem> items, String id) {
		return items.stream().filter(i -> eq(id, i.toMap().get("id"))).findFirst();
	}

	@Test void a01_noArgsMeansAllThreeFormatsInOrder() {
		var m = RibbonItem.export().toMap();
		assertEquals("export", m.get("type"));
		assertEquals("server", m.get("mode"));
		assertEquals(List.of("csv", "ndjson", "json"), m.get("formats"));
		assertEquals("export", m.get("id"));
		assertNull(m.get("buttons"));
	}

	@Test void a02_oneFormat() {
		assertEquals(List.of("ndjson"), RibbonItem.export("ndjson").toMap().get("formats"));
	}

	@Test void a03_unknownFormatNamesTheOffenderAndTheAllowedSet() {
		var e = assertThrows(IllegalArgumentException.class, () -> RibbonItem.export("excel"));
		assertTrue(e.getMessage().contains("excel"), e.getMessage());
		assertTrue(e.getMessage().contains("csv") && e.getMessage().contains("ndjson") && e.getMessage().contains("json"), e.getMessage());
	}

	@Test void a04_duplicateFormatIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.export("csv", "csv"));
	}

	@Test void a05_optionalAppliesToExportButtonsOnly() {
		var csv = RibbonItem.export("csv");
		assertThrows(IllegalArgumentException.class, () -> csv.optional("excel"));
	}

	@Test void b01_exportButtonsIsTheFormerBehaviour() {
		var m = RibbonItem.exportButtons("export-copy", "csv", "print").optional("excel", "pdf").toMap();
		assertEquals("buttons", m.get("mode"));
		assertEquals(List.of("export-copy", "csv", "print"), m.get("buttons"));
		assertEquals(List.of("excel", "pdf"), m.get("optional"));
		assertEquals("export-buttons", m.get("id"));
		assertNull(m.get("formats"));
	}

	@Test void b02_exportButtonsRejectsServerOnlyIds() {
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.exportButtons("ndjson"));
	}

	@Test void c01_serverAndButtonsItemsCoexistWithDifferentIds() {
		var ribbon = List.of(RibbonItem.export("csv"), RibbonItem.exportButtons("export-copy"));
		assertDoesNotThrow(() -> ribbon.forEach(RibbonItem::toMap));
		assertDoesNotThrow(() -> RibbonItem.validateList("t", ribbon));
		assertNotEquals(ribbon.get(0).toMap().get("id"), ribbon.get(1).toMap().get("id"));
	}

	@Test void c02_authoredMapsAreValidatedByMode() {
		assertDoesNotThrow(() -> RibbonItem.validate(Map.of("type", "export", "mode", "server", "formats", List.of("csv", "json"))));
		assertDoesNotThrow(() -> RibbonItem.validate(Map.of("type", "export", "mode", "buttons", "buttons", List.of("export-copy"))));
		assertDoesNotThrow(() -> RibbonItem.validate(Map.of("type", "export", "buttons", List.of("export-copy"))), "a missing mode reads as buttons");
		Map<String, Object> bad1 = Map.of("type", "export", "mode", "server", "formats", List.of("xlsx"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad1));
		Map<String, Object> bad2 = Map.of("type", "export", "mode", "server");
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad2));
		Map<String, Object> bad3 = Map.of("type", "export", "mode", "server", "formats", List.of("csv"), "buttons", List.of("export-copy"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad3));
		Map<String, Object> bad4 = Map.of("type", "export", "mode", "buttons", "formats", List.of("csv"), "buttons", List.of("export-copy"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad4));
		Map<String, Object> bad5 = Map.of("type", "export", "mode", "bogus", "buttons", List.of("export-copy"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad5));
	}

	@Test void d01_standardPresetHasNoDefaultExportItem() {
		var items = Ribbons.standard().build();
		assertTrue(byId(items, "export").isEmpty());
		assertTrue(byId(items, "export-buttons").isEmpty());
	}

	@Test void d02_standardExportAddsTheServerCluster() {
		var item = byId(Ribbons.standard().export("csv", "json").build(), "export").orElseThrow();
		assertEquals("server", item.toMap().get("mode"));
		assertEquals(List.of("csv", "json"), item.toMap().get("formats"));
		assertEquals("export", item.toMap().get("group"));
	}

	@Test void d03_standardExportButtonsAddsTheButtonsCluster() {
		var item = byId(Ribbons.standard().exportButtons("export-copy", "csv").build(), "export-buttons").orElseThrow();
		assertEquals("buttons", item.toMap().get("mode"));
		assertEquals("export", item.toMap().get("group"));
	}

	@Test void d04_withoutExportRemovesTheCluster() {
		assertTrue(byId(Ribbons.standard().export().without("export").build(), "export").isEmpty());
	}

	@Test void d05_exportOptionalExtendsTheButtonsCluster() {
		var m = byId(Ribbons.standard().exportButtons("export-copy", "csv").exportOptional("excel", "pdf").build(), "export-buttons").orElseThrow().toMap();
		assertEquals(List.of("export-copy", "csv"), m.get("buttons"));
		assertEquals(List.of("excel", "pdf"), m.get("optional"));
	}

	@Test void d06_withoutDropsIndividualButtonsAndTheWholeButtonsCluster() {
		var m = byId(Ribbons.standard().exportButtons("export-copy", "csv").without("export-copy").build(), "export-buttons").orElseThrow().toMap();
		assertEquals(List.of("csv"), m.get("buttons"));
		assertTrue(byId(Ribbons.standard().exportButtons("export-copy", "csv").without("export-copy").without("csv").build(), "export-buttons").isEmpty());
		assertTrue(byId(Ribbons.standard().exportButtons("export-copy", "csv").without("export-buttons").build(), "export-buttons").isEmpty());
	}

	@Test void d07_bothClustersCoexistInTheStandardPreset() {
		var items = Ribbons.standard().export("csv").exportButtons("export-copy").build();
		assertTrue(byId(items, "export").isPresent());
		assertTrue(byId(items, "export-buttons").isPresent());
		assertDoesNotThrow(() -> RibbonItem.validateList("t", items));
	}
}
