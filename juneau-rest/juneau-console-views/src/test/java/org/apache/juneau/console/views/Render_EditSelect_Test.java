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

/**
 * {@link Render#editSelect(String, String)} and its chainable meta: the canonical {@code {id:"edit",meta:...}} wire
 * form for a select, the label/value pairs, the per-row options field and the guards.
 */
class Render_EditSelect_Test extends TestBase {

	private static Map<?,?> wire(Render r) {
		return Json.to(Json.of(r), Map.class);
	}

	@Test void a01_bare_carriesActionColumnAndSelectInput() {
		var r = Render.editSelect("set-stage", "stage");
		assertEquals("edit", r.id);
		assertEquals(Map.of("id", "edit", "meta", Map.of("action", "set-stage", "column", "stage", "input", "select")), wire(r));
	}

	@Test void a02_options_emitsStrings() {
		var r = Render.editSelect("a", "c").options("ACTIVE", "INACTIVE");
		assertEquals(List.of("ACTIVE", "INACTIVE"), r.meta.get("options"));
		assertEquals(List.of("ACTIVE", "INACTIVE"), ((Map<?,?>)wire(r).get("meta")).get("options"));
	}

	@Test void a03_optionsMap_emitsValueLabelPairsInOrder() {
		var labels = new LinkedHashMap<String,String>();
		labels.put("LEAD", "Lead");
		labels.put("WON", "Won");
		var r = Render.editSelect("a", "c").options(labels);
		var options = (List<?>)((Map<?,?>)wire(r).get("meta")).get("options");
		assertEquals(List.of(Map.of("value", "LEAD", "label", "Lead"), Map.of("value", "WON", "label", "Won")), options);
	}

	@Test void a04_optionsField_emitsRowFieldName() {
		var r = Render.editSelect("a", "c").optionsField("stageOptions");
		assertEquals("stageOptions", r.meta.get("optionsField"));
		assertEquals("stageOptions", ((Map<?,?>)wire(r).get("meta")).get("optionsField"));
	}

	@Test void a05_optionsAndField_canBeCombined() {
		var r = Render.editSelect("a", "c").options("X").optionsField("f");
		assertEquals(List.of("X"), r.meta.get("options"));
		assertEquals("f", r.meta.get("optionsField"));
	}

	@Test void b01_blankActionOrColumnRejected() {
		assertThrows(IllegalArgumentException.class, () -> Render.editSelect(null, "c"));
		assertThrows(IllegalArgumentException.class, () -> Render.editSelect("a", " "));
	}

	@Test void b02_emptyOrNullOptionsRejected() {
		var r = Render.editSelect("a", "c");
		var noOptions = new String[0];
		var noMap = Map.<String,String>of();
		assertThrows(IllegalArgumentException.class, () -> r.options(noOptions));
		assertThrows(IllegalArgumentException.class, () -> r.options("a", null));
		assertThrows(IllegalArgumentException.class, () -> r.options(noMap));
		assertThrows(IllegalArgumentException.class, () -> r.optionsField(""));
	}

	@Test void b03_optionsOnANonEditRenderRejected() {
		var pill = Render.pill();
		var date = Render.of("date");
		assertThrows(IllegalStateException.class, () -> pill.options("a"));
		assertThrows(IllegalStateException.class, () -> date.optionsField("f"));
	}
}
