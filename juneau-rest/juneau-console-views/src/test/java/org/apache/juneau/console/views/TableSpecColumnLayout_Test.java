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
import org.junit.jupiter.api.*;

/** Column layout settings on {@link TableSpec}: card body keys and the {@link TableSpec#validate()} rules. */
class TableSpecColumnLayout_Test extends TestBase {

	private static TableSpec base(Column...cols) {
		return TableSpec.create("orders").dataUrl("/orders/query").columns(cols.length == 0 ? new Column[]{Column.create("id")} : cols);
	}

	@Test void a01_defaultsEmitNothing() {
		var b = base().toCardBody();
		assertFalse(b.containsKey("freezeColumns"));
		assertFalse(b.containsKey("columnResize"));
		assertFalse(b.containsKey("responsive"));
	}

	@Test void a02_freezeColumnsEmittedWhenPositive() {
		assertEquals(2, base().freezeColumns(2).toCardBody().get("freezeColumns"));
		assertFalse(base().freezeColumns(0).toCardBody().containsKey("freezeColumns"));
	}

	@Test void a03_columnResizeEmittedOnlyWhenOff() {
		assertFalse(base().columnResize(true).toCardBody().containsKey("columnResize"));
		assertEquals(false, base().columnResize(false).toCardBody().get("columnResize"));
	}

	@Test void a04_responsiveEmittedOnlyWhenOn() {
		assertFalse(base().responsive(false).toCardBody().containsKey("responsive"));
		assertEquals(true, base().responsive(true).toCardBody().get("responsive"));
	}

	@Test void a05_columnKeysTravelInColumns() {
		var cols = (List<?>)base(Column.create("id").width(90).priority(1)).toCardBody().get("columns");
		var first = (Map<?,?>)cols.get(0);
		assertEquals(90, first.get("width"));
		assertEquals(1, first.get("priority"));
	}

	@Test void b01_validSettingsPass() {
		assertDoesNotThrow(() -> base(Column.create("id").width(100).minWidth(50).maxWidth(200).priority(1)).freezeColumns(1).responsive(true).validate());
	}

	@Test void b02_negativeFreezeRejected() {
		var t = base().freezeColumns(-1);
		assertTrue(assertThrows(IllegalStateException.class, t::validate).getMessage().contains("freezeColumns"));
	}

	@Test void b03_minWidthAboveWidthRejected() {
		var t = base(Column.create("id").width(50).minWidth(80));
		assertTrue(assertThrows(IllegalStateException.class, t::validate).getMessage().contains("minWidth"));
	}

	@Test void b04_widthAboveMaxWidthRejected() {
		var t = base(Column.create("id").width(300).maxWidth(200));
		assertTrue(assertThrows(IllegalStateException.class, t::validate).getMessage().contains("maxWidth"));
	}

	@Test void b05_minWidthAboveMaxWidthRejected() {
		var t = base(Column.create("id").minWidth(300).maxWidth(200));
		assertTrue(assertThrows(IllegalStateException.class, t::validate).getMessage().contains("maxWidth"));
	}

	@Test void b06_priorityBelowOneRejected() {
		var t = base(Column.create("id").priority(0));
		assertTrue(assertThrows(IllegalStateException.class, t::validate).getMessage().contains("priority"));
	}

	@Test void b07_nonPositiveWidthsRejected() {
		var zeroWidth = base(Column.create("id").width(0));
		var zeroMin = base(Column.create("id").minWidth(0));
		assertThrows(IllegalStateException.class, zeroWidth::validate);
		assertThrows(IllegalStateException.class, zeroMin::validate);
	}
}
