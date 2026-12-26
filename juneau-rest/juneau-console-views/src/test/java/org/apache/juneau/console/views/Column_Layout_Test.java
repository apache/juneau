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

/** Column layout properties on {@link Column}: each is emitted only when set to a non-default value. */
class Column_Layout_Test extends TestBase {

	@Test void a01_defaultsEmitNothing() {
		var m = Column.create("id").toCatalogMap();
		for (var k : new String[]{"width", "minWidth", "maxWidth", "resizable", "priority"})
			assertFalse(m.containsKey(k), k);
	}

	@Test void a02_widthsAreEmitted() {
		var m = Column.create("id").width(120).minWidth(60).maxWidth(300).toCatalogMap();
		assertEquals(120, m.get("width"));
		assertEquals(60, m.get("minWidth"));
		assertEquals(300, m.get("maxWidth"));
	}

	@Test void a03_resizableTrueEmitsNothingFalseIsEmitted() {
		assertFalse(Column.create("id").resizable(true).toCatalogMap().containsKey("resizable"));
		assertEquals(false, Column.create("id").resizable(false).toCatalogMap().get("resizable"));
	}

	@Test void a04_priorityIsEmitted() {
		assertEquals(3, Column.create("id").priority(3).toCatalogMap().get("priority"));
	}

	@Test void a05_nullUnsets() {
		var c = Column.create("id").width(100).minWidth(10).maxWidth(200).priority(2);
		c.width(null).minWidth(null).maxWidth(null).priority(null);
		var m = c.toCatalogMap();
		for (var k : new String[]{"width", "minWidth", "maxWidth", "priority"})
			assertFalse(m.containsKey(k), k);
	}

	@Test void a06_gettersReturnValues() {
		var c = Column.create("id").width(1).minWidth(2).maxWidth(3).priority(4).resizable(false);
		assertEquals(1, c.width());
		assertEquals(2, c.minWidth());
		assertEquals(3, c.maxWidth());
		assertEquals(4, c.priority());
		assertFalse(c.resizable());
		assertEquals(48, Column.DEFAULT_MIN_WIDTH);
	}
}
