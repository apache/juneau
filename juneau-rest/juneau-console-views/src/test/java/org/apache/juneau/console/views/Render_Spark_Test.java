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
 * {@link Render#spark()} factory and its chainable meta: the canonical {@code {id:"spark",meta:...}} wire form,
 * the range checks, and the catalog entry of a column that carries it.
 */
class Render_Spark_Test extends TestBase {

	private static Map<?,?> wire(Render r) {
		return Json.to(Json.of(r), Map.class);
	}

	@Test void a01_bareSpark_hasNoMeta() {
		var r = Render.spark();
		assertEquals("spark", r.id);
		assertNull(r.meta);
		assertEquals(Map.of("id", "spark"), wire(r));
	}

	@Test void a02_fullyChained_emitsEveryMetaKey() {
		var r = Render.spark().kind("area").dots(true).lastDot(true).label("Orders").width(100).height(30).min(0).max(100).maxPoints(50);
		var meta = new LinkedHashMap<String,Object>();
		meta.put("kind", "area");
		meta.put("dots", true);
		meta.put("lastDot", true);
		meta.put("label", "Orders");
		meta.put("width", 100);
		meta.put("height", 30);
		meta.put("min", 0);
		meta.put("max", 100);
		meta.put("maxPoints", 50);
		assertEquals(Map.of("id", "spark", "meta", meta), wire(r));
	}

	@Test void a03_everyKindAccepted() {
		for (var kind : List.of("line", "area", "bar"))
			assertEquals(kind, Render.spark().kind(kind).meta.get("kind"));
	}

	@Test void a04_badKindRejected() {
		var r = Render.spark();
		assertThrows(IllegalArgumentException.class, () -> r.kind("spline"));
		assertThrows(IllegalArgumentException.class, () -> r.kind(null));
	}

	@Test void a05_sizeAndPointRangesEnforced() {
		var r = Render.spark();
		assertThrows(IllegalArgumentException.class, () -> r.width(15));
		assertThrows(IllegalArgumentException.class, () -> r.width(401));
		assertThrows(IllegalArgumentException.class, () -> r.height(7));
		assertThrows(IllegalArgumentException.class, () -> r.height(81));
		assertThrows(IllegalArgumentException.class, () -> r.maxPoints(1));
		assertThrows(IllegalArgumentException.class, () -> r.maxPoints(501));
		assertEquals(16, Render.spark().width(16).meta.get("width"));
		assertEquals(400, Render.spark().width(400).meta.get("width"));
		assertEquals(8, Render.spark().height(8).meta.get("height"));
		assertEquals(80, Render.spark().height(80).meta.get("height"));
		assertEquals(2, Render.spark().maxPoints(2).meta.get("maxPoints"));
		assertEquals(500, Render.spark().maxPoints(500).meta.get("maxPoints"));
	}

	@Test void a06_blankLabelRejected() {
		var r = Render.spark();
		assertThrows(IllegalArgumentException.class, () -> r.label(""));
		assertThrows(IllegalArgumentException.class, () -> r.label("  "));
		assertThrows(IllegalArgumentException.class, () -> r.label(null));
	}

	@Test void a07_minMustStayBelowMax() {
		var withMax = Render.spark().max(10);
		assertThrows(IllegalArgumentException.class, () -> withMax.min(10));
		var withMin = Render.spark().min(10);
		assertThrows(IllegalArgumentException.class, () -> withMin.max(10));
		var bare = Render.spark();
		assertThrows(IllegalArgumentException.class, () -> bare.min(Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> bare.max(Double.POSITIVE_INFINITY));
		assertEquals(5L, Render.spark().min(0).max(5).meta.get("max"));
		assertEquals(0.5, Render.spark().min(0.5).meta.get("min"));
	}

	@Test void a08_chainableMetaOnlyOnSpark() {
		var progress = Render.of("progress");
		var pill = Render.pill();
		var tag = Render.of("tag");
		assertThrows(IllegalStateException.class, () -> progress.kind("area"));
		assertThrows(IllegalStateException.class, () -> pill.dots(true));
		assertThrows(IllegalStateException.class, () -> tag.width(100));
	}

	@Test void a09_parseSugarKeepsTheField() {
		var r = Render.parse("spark:history");
		assertEquals("spark", r.id);
		assertEquals(Map.of("field", "history"), r.meta);
		assertEquals("history", r.kind("bar").meta.get("field"));
	}

	@Test void a10_sparkColumnCatalogHasNoServerFlags() {
		var plain = Column.create("history").toCatalogMap();
		var spark = Column.create("history").render(Render.spark()).toCatalogMap();
		assertFalse(spark.containsKey("orderable"), "the client, not the catalog, turns sort off on a server-side table");
		assertFalse(spark.containsKey("searchable"));
		var expected = new LinkedHashMap<>(plain);
		expected.put("render", spark.get("render"));
		assertEquals(expected, new LinkedHashMap<>(spark));
		assertEquals(Map.of("id", "spark"), Json.to(Json.of(spark.get("render")), Map.class));
	}
}
