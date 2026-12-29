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
import org.apache.juneau.console.widgets.*;
import org.junit.jupiter.api.*;

/** {@link TimelineDef}: builder, validation and wire shape. */
@SuppressWarnings("unchecked")
class TimelineDef_Test extends TestBase {

	private static RowAction compose(String id) {
		return RowAction.create(id).label("Add").endpoint("/activities").form("/activities/form?kind=NOTE");
	}

	@Test void a01_blankEndpoint() {
		assertThrows(IllegalArgumentException.class, () -> TimelineDef.of(" "));
	}

	@Test void a02_defaults() {
		var m = TimelineDef.of("/t").toMap();
		assertEquals(25, m.get("pageSize"));
		assertEquals(false, m.get("filterChips"));
		assertEquals(List.of(), m.get("kinds"));
		assertFalse(m.containsKey("compose"));
		assertFalse(m.containsKey("emptyText"));
	}

	@Test void a03_kindsKeepDeclarationOrderAndTone() {
		var m = TimelineDef.of("/t").kind("B", "note").kind("A", "phone", StatusTone.WARNING).toMap();
		var k = (List<Map<String,Object>>)m.get("kinds");
		assertEquals("B", k.get(0).get("id"));
		assertFalse(k.get(0).containsKey("tone"));
		assertEquals("warning", k.get(1).get("tone"));
	}

	@Test void a04_undeclaredCompactKind() {
		var sut = TimelineDef.of("/t").kind("A", null).compactKinds("B");
		assertThrows(IllegalArgumentException.class, sut::validate);
	}

	@Test void a05_pageSizeRange() {
		var tooSmall = TimelineDef.of("/t").pageSize(-1);
		var tooBig = TimelineDef.of("/t").pageSize(101);
		assertThrows(IllegalArgumentException.class, tooSmall::validate);
		assertThrows(IllegalArgumentException.class, tooBig::validate);
		assertEquals(1, TimelineDef.of("/t").pageSize(1).toMap().get("pageSize"));
		assertEquals(100, TimelineDef.of("/t").pageSize(100).toMap().get("pageSize"));
	}

	@Test void a06_badKindAndIcon() {
		var badKind = TimelineDef.of("/t").kind("1x", null);
		var badIcon = TimelineDef.of("/t").kind("A", "Bad Icon");
		assertThrows(IllegalArgumentException.class, badKind::validate);
		assertThrows(IllegalArgumentException.class, badIcon::validate);
	}

	@Test void a07_unsafeEndpoints() {
		var offsite = TimelineDef.of("//host/x");
		var dotted = TimelineDef.of("/a/../b");
		assertThrows(IllegalArgumentException.class, offsite::validate);
		assertThrows(IllegalArgumentException.class, dotted::validate);
	}

	@Test void a08_composerSerialised() {
		var m = TimelineDef.of("/t/{id}").compose(compose("note")).toMap();
		var c = (List<Map<String,Object>>)m.get("compose");
		assertEquals("note", c.get(0).get("id"));
		assertEquals("POST", c.get(0).get("method"));
		assertEquals("/activities/form?kind=NOTE", c.get(0).get("form"));
	}

	@Test void a09_composerNeedsFormAndUniqueIds() {
		var noForm = TimelineDef.of("/t").compose(RowAction.create("x").label("X").endpoint("/a"));
		assertThrows(IllegalArgumentException.class, noForm::validate);
		var dup = TimelineDef.of("/t").compose(compose("a"), compose("a"));
		assertThrows(IllegalArgumentException.class, dup::validate);
		var bad = TimelineDef.of("/t").compose(RowAction.create("x").label("X").endpoint("https://e/a").form("/f"));
		assertThrows(IllegalArgumentException.class, bad::validate);
	}

	@Test void a10_emptyText() {
		assertEquals("None", TimelineDef.of("/t").emptyText("None").toMap().get("emptyText"));
	}

	@Test void a11_kindLabel() {
		var m = TimelineDef.of("/t").kind("A", null).kindLabel("A", "Alpha").toMap();
		assertEquals("Alpha", ((List<Map<String,Object>>)m.get("kinds")).get(0).get("label"));
		var sut = TimelineDef.of("/t").kindLabel("Z", "Zed");
		assertThrows(IllegalArgumentException.class, sut::validate);
	}
}
