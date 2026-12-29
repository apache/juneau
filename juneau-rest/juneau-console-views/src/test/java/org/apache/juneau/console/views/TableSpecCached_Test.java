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

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** {@link TableSpec.DataMode#CACHED}: validation and the catalog form. */
class TableSpecCached_Test extends TestBase {

	private static TableSpec base() {
		return TableSpec.create("orders").dataUrl("/orders/query").rowIdField("id").columns(Column.create("id"), Column.create("name"));
	}

	private static TableSpec cached() {
		return base().dataMode(TableSpec.DataMode.CACHED).cache(CacheDef.create());
	}

	@Test void a01_wireNameIsCached() {
		assertEquals("cached", TableSpec.DataMode.CACHED.wire());
	}

	@Test void a02_validCachedSpec() {
		assertDoesNotThrow(() -> cached().validate());
		assertDoesNotThrow(() -> base().dataMode(TableSpec.DataMode.CACHED).validate());
	}

	@Test void a03_cacheOnNonCachedTableRejected() {
		var serverWithCache = base().dataMode(TableSpec.DataMode.SERVER).cache(CacheDef.create());
		var e = assertThrows(IllegalStateException.class, serverWithCache::validate);
		assertTrue(e.getMessage().contains("cache"), e.getMessage());
	}

	@Test void a04_cachedNeedsRowId() {
		var spec = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.CACHED).columns(Column.create("id"));
		assertThrows(IllegalStateException.class, spec::validate);
	}

	@Test void a05_badCacheValuesRejected() {
		var noRows = base().dataMode(TableSpec.DataMode.CACHED).cache(CacheDef.create().maxRows(0));
		var noTtl = base().dataMode(TableSpec.DataMode.CACHED).cache(CacheDef.create().ttl(Duration.ZERO));
		var blankTopic = base().dataMode(TableSpec.DataMode.CACHED).cache(CacheDef.create().syncTopic(" "));
		assertThrows(IllegalStateException.class, noRows::validate);
		assertThrows(IllegalStateException.class, noTtl::validate);
		assertThrows(IllegalStateException.class, blankTopic::validate);
	}

	@Test void a06_cardBodyCarriesCacheDefaults() {
		var body = cached().toCardBody();
		assertEquals("cached", body.get("dataMode"));
		var c = (Map<?,?>)body.get("cache");
		assertEquals(200_000, ((Number)c.get("maxRows")).intValue());
		assertEquals(12 * 3600_000L, ((Number)c.get("ttlMs")).longValue());
		assertEquals(true, c.get("persist"));
		assertEquals(true, c.get("urlStateKeyed"));
		assertFalse(c.containsKey("syncTopic"));
		assertNotNull(c.get("rowIdField"));
	}

	@Test void a07_cardBodyCarriesOverrides() {
		var body = base().dataMode(TableSpec.DataMode.CACHED)
			.cache(CacheDef.create().maxRows(10).syncTopic("orders-live").persist(false).cacheUrl("/x/cache")).toCardBody();
		var c = (Map<?,?>)body.get("cache");
		assertEquals(10, ((Number)c.get("maxRows")).intValue());
		assertEquals("orders-live", c.get("syncTopic"));
		assertEquals(false, c.get("persist"));
		assertEquals("/x/cache", c.get("cacheUrl"));
	}

	@Test void a08_serverBodyHasNoCache() {
		assertFalse(base().dataMode(TableSpec.DataMode.SERVER).toCardBody().containsKey("cache"));
	}

	@Test void a09_exportAllowedOnCached() {
		var spec = cached().exportUrl("/orders/export").ribbon(List.of(RibbonItem.export("csv")));
		assertDoesNotThrow(spec::validate);
	}

	@Test void a10_cachedCardBodyPassesPageSchema() {
		var card = Map.of("id", "u", "type", "datatables", "table", cached().cache(CacheDef.create().syncTopic("orders-live")).toCardBody());
		var contract = Map.of("contractVersion", "1", "title", "T", "nav", List.of(), "activeNav", List.of(), "cards", List.of(card));
		var errors = PageContractSchema.get().validate(Json.of(contract));
		assertTrue(errors.isEmpty(), String.join("\n", errors));
	}
}
