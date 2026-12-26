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

/** The {@code copy} ribbon item: copy as TSV / Markdown and the client CSV download. */
class RibbonItemCopy_Test extends TestBase {

	@Test void a01_noArgsMeansAllThreeFormatsInOrder() {
		var m = RibbonItem.copy().toMap();
		assertEquals("export", m.get("type"));
		assertEquals("copy", m.get("mode"));
		assertEquals("copy", m.get("id"));
		assertEquals(List.of("tsv", "markdown", "csv"), m.get("formats"));
		assertNull(m.get("buttons"));
	}

	@Test void a02_subsetKeepsDeclaredOrder() {
		assertEquals(List.of("markdown", "tsv"), RibbonItem.copy("markdown", "tsv").toMap().get("formats"));
	}

	@Test void a03_unknownFormatNamesTheOffenderAndTheAllowedSet() {
		var e = assertThrows(IllegalArgumentException.class, () -> RibbonItem.copy("excel"));
		assertTrue(e.getMessage().contains("excel"), e.getMessage());
		assertTrue(e.getMessage().contains("tsv") && e.getMessage().contains("markdown") && e.getMessage().contains("csv"), e.getMessage());
	}

	@Test void a04_duplicateFormatIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.copy("tsv", "tsv"));
	}

	@Test void a05_optionalIsRejected() {
		var copy = RibbonItem.copy();
		assertThrows(IllegalArgumentException.class, () -> copy.optional("excel"));
	}

	@Test void b01_needsNoExportUrlAndIsNotAServerExport() {
		var spec = TableSpec.create("orders").dataUrl("/orders/query").columns(Column.create("a")).ribbon(List.of(RibbonItem.copy()));
		assertDoesNotThrow(spec::validate);
		assertTrue(spec.serverExportFormats().isEmpty());
		assertFalse(RibbonItem.copy().isServerExport());
	}

	@Test void b02_coexistsWithServerExportUnderDifferentIds() {
		var ribbon = List.of(RibbonItem.export("csv"), RibbonItem.copy());
		assertDoesNotThrow(() -> RibbonItem.validateList("t", ribbon));
	}

	@Test void c01_authoredMapsAreValidated() {
		assertDoesNotThrow(() -> RibbonItem.validate(Map.of("type", "export", "mode", "copy", "formats", List.of("tsv", "csv"))));
		Map<String, Object> bad1 = Map.of("type", "export", "mode", "copy", "formats", List.of("xlsx"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad1));
		Map<String, Object> bad2 = Map.of("type", "export", "mode", "copy");
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad2));
		Map<String, Object> bad3 = Map.of("type", "export", "mode", "copy", "formats", List.of("tsv"), "buttons", List.of("copy"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(bad3));
	}

	@Test void c02_authoredMapWithRepeatedFormatsIsRejected() {
		Map<String, Object> repeated = Map.of("type", "export", "mode", "copy", "formats", List.of("tsv", "tsv"));
		assertThrows(IllegalArgumentException.class, () -> RibbonItem.validate(repeated));
	}

	@Test void d01_standardBuilderDefaultsToAllThreeFormatsAndHonorsWithout() {
		var all = Ribbons.standard().copy().build().stream().filter(x -> eq("copy", x.toMap().get("id"))).toList();
		assertEquals(1, all.size());
		assertEquals(List.of("tsv", "markdown", "csv"), all.get(0).toMap().get("formats"));
		var some = Ribbons.standard().copy("csv").build().stream().filter(x -> eq("copy", x.toMap().get("id"))).toList();
		assertEquals(List.of("csv"), some.get(0).toMap().get("formats"));
		assertTrue(Ribbons.standard().copy().without("copy").build().stream().noneMatch(x -> eq("copy", x.toMap().get("id"))));
		var standard = Ribbons.standard();
		assertThrows(IllegalArgumentException.class, () -> standard.copy("excel"));
	}
}
