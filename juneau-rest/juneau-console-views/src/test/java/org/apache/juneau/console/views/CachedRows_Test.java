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
import static org.apache.juneau.console.views.CachedRowsHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** {@link CachedRows}: head, snapshot, since, scope, limits and the response contract. */
@SuppressWarnings({
	"resource" // Sessions are in-memory and owned by the test for its duration.
})
class CachedRows_Test extends TestBase {

	public record Row(String id, String name, int price, boolean active, String tenant) {}

	private static final InMemoryBeanQueryContext<Row> CTX = InMemoryBeanQueryContext.create(Row.class).build();

	private static TableSpec spec(String id) {
		return TableSpec.create(id).dataUrl("/orders/query").dataMode(TableSpec.DataMode.CACHED).rowIdField("id")
			.cache(CacheDef.create().maxRows(500))
			.columns(Column.create("id"), Column.create("name"), Column.create("price"), Column.create("active"));
	}

	private static List<Row> rows(int n) {
		var l = new ArrayList<Row>();
		for (var i = n - 1; i >= 0; i--)
			l.add(new Row(f("r%04d", i), "name" + (i % 7), i % 5, i % 2 == 0, i % 3 == 0 ? "t1" : "t2"));
		return l;
	}

	private static CachedRows cr(int n, String id) {
		return CachedRows.of(CTX.createSession().rows(rows(n)).build(), spec(id));
	}

	@Test void a01_headReportsCountsAndScope() throws Exception {
		var r = get(cr(40, "a01"), "/head", "alice");
		assertEquals(200, r.status());
		assertEquals("private, no-store", r.header("Cache-Control"));
		var m = Json.to(r.body(), Map.class);
		assertEquals(1, ((Number)m.get("schemaVersion")).intValue());
		assertEquals(40, ((Number)m.get("rows")).intValue());
		assertEquals(22, String.valueOf(m.get("scope")).length());
		assertTrue(String.valueOf(m.get("epoch")).contains("#"));
		assertEquals(false, m.get("since"));
		assertEquals(12 * 3600_000L, ((Number)m.get("ttlMs")).longValue());
		assertTrue(((Number)m.get("estimatedBytes")).longValue() > 40);
	}

	@Test void a02_snapshotStreamsAllRowsSortedByIdWithEnvelope() throws Exception {
		var r = get(cr(30, "a02"), "/snapshot", "alice");
		assertEquals(200, r.status());
		assertEquals("private, no-store", r.header("Cache-Control"));
		assertTrue(r.header("Content-Type").startsWith("application/x-ndjson"));
		var lines = r.lines();
		assertEquals(32, lines.size());
		var first = Json.to(lines.get(0), Map.class);
		assertEquals(1, ((Number)first.get("juneauCache")).intValue());
		assertEquals(30, ((Number)first.get("rows")).intValue());
		var row0 = Json.to(lines.get(1), Map.class);
		assertEquals("r0000", row0.get("id"));
		assertFalse(row0.containsKey("tenant"));   // not a spec column
		assertEquals("r0029", Json.to(lines.get(30), Map.class).get("id"));
		var end = Json.to(lines.get(31), Map.class);
		assertEquals(30, ((Number)end.get("rows")).intValue());
	}

	@Test void a03_chunkedSnapshot() throws Exception {
		var c = cr(30, "a03");
		var r = get(c, "/snapshot?offset=10&limit=5", "alice");
		var lines = r.lines();
		assertEquals(7, lines.size());
		assertEquals("r0010", Json.to(lines.get(1), Map.class).get("id"));
		assertEquals(10, ((Number)Json.to(lines.get(0), Map.class).get("offset")).intValue());
		assertEquals(5, ((Number)Json.to(lines.get(6), Map.class).get("rows")).intValue());
		assertEquals(400, get(c, "/snapshot?offset=x", "alice").status());
	}

	@Test void a04_overRowCapIs413() throws Exception {
		assertEquals(413, get(cr(501, "a04"), "/snapshot", "alice").status());
	}

	@Test void a05_scopeDiffersByPrincipalTenantAndAclTag() throws Exception {
		var secret = "0123456789abcdef0123".getBytes();
		var a = Json.to(get(cr(3, "a05").secret(secret), "/head", "alice").body(), Map.class).get("scope");
		var a2 = Json.to(get(cr(3, "a05").secret(secret), "/head", "alice").body(), Map.class).get("scope");
		var b = Json.to(get(cr(3, "a05").secret(secret), "/head", "bob").body(), Map.class).get("scope");
		var t = Json.to(get(cr(3, "a05").secret(secret).tenant(p -> "t9"), "/head", "alice").body(), Map.class).get("scope");
		var g = Json.to(get(cr(3, "a05").secret(secret).scope(p -> "role2"), "/head", "alice").body(), Map.class).get("scope");
		var other = Json.to(get(cr(3, "a05b").secret(secret), "/head", "alice").body(), Map.class).get("scope");
		assertEquals(a, a2);
		assertEquals(5, new HashSet<>(List.of(a, b, t, g, other)).size());
		var helper = cr(3, "a05");
		var shortSecret = new byte[4];
		assertThrows(IllegalArgumentException.class, () -> helper.secret(shortSecret));
	}

	@Test void a06_invalidateBumpsEpoch() throws Exception {
		var e1 = Json.to(get(cr(3, "a06"), "/head", "alice").body(), Map.class).get("epoch");
		CachedRows.invalidate("a06");
		var e2 = Json.to(get(cr(3, "a06"), "/head", "alice").body(), Map.class).get("epoch");
		assertNotEquals(e1, e2);
	}

	@Test void a07_snapshotRateWindow() throws Exception {
		var clk = new AtomicLong(1_000_000L);
		var clock = new Clock() {
			@Override public ZoneId getZone() { return ZoneOffset.UTC; }
			@Override public Clock withZone(ZoneId z) { return this; }
			@Override public Instant instant() { return Instant.ofEpochMilli(clk.get()); }
		};
		var c = cr(3, "a07").snapshotsPerHour(2).clock(clock);
		assertEquals(200, get(c, "/snapshot", "rate").status());
		assertEquals(200, get(c, "/snapshot", "rate").status());
		assertEquals(429, get(c, "/snapshot", "rate").status());
		assertEquals(200, get(c, "/snapshot", "other").status());
		clk.addAndGet(3_600_001L);
		assertEquals(200, get(c, "/snapshot", "rate").status());
	}

	@Test void a08_concurrentSnapshotRefused() throws Exception {
		var limiter = new ExportLimiter();
		var held = limiter.tryAcquire("carol", "a08").orElseThrow();
		try {
			assertEquals(429, get(cr(3, "a08").limiter(limiter), "/snapshot", "carol").status());
		} finally {
			held.close();
		}
		assertEquals(200, get(cr(3, "a08").limiter(limiter), "/snapshot", "carol").status());
	}

	@Test void a09_tenantGuardNarrowsHeadAndSnapshot() throws Exception {
		var c = cr(30, "a09").tenantGuard(q -> q.search("active", "true"));
		var m = Json.to(get(c, "/head", "alice").body(), Map.class);
		assertEquals(15, ((Number)m.get("rows")).intValue());
		assertEquals(17, get(c, "/snapshot", "alice").lines().size());
	}

	@Test void a10_sinceReplaysChangesAndProjectsRows() throws Exception {
		var log = ChangeLog.create().build();
		var c = cr(5, "a10").changes(log);
		var head = Json.to(get(c, "/head", "alice").body(), Map.class);
		assertEquals(true, head.get("since"));
		var w = String.valueOf(head.get("watermark"));
		log.upsert("r0001", new Row("r0001", "renamed", 9, true, "secret")).remove("r0002");
		var r = get(c, "/since?watermark=" + w, "alice");
		assertEquals("private, no-store", r.header("Cache-Control"));
		var lines = r.lines();
		assertEquals(4, lines.size());
		assertEquals(false, Json.to(lines.get(0), Map.class).get("tooOld"));
		var up = Json.to(lines.get(1), Map.class);
		assertEquals("upsert", up.get("op"));
		assertEquals("r0001", up.get("key"));
		var row = (Map<?,?>)up.get("row");
		assertEquals("renamed", row.get("name"));
		assertFalse(row.containsKey("tenant"));
		assertEquals("remove", Json.to(lines.get(2), Map.class).get("op"));
		assertEquals(2, ((Number)Json.to(lines.get(3), Map.class).get("ops")).intValue());
	}

	@Test void a11_sinceTooOldWhenNoSourceOrBadWatermark() throws Exception {
		var none = get(cr(3, "a11"), "/since?watermark=x.1", "alice");
		assertEquals(true, Json.to(none.lines().get(0), Map.class).get("tooOld"));
		var bad = get(cr(3, "a11").changes(ChangeLog.create().build()), "/since?watermark=zzz", "alice");
		assertEquals(true, Json.to(bad.lines().get(0), Map.class).get("tooOld"));
		var missing = get(cr(3, "a11").changes(ChangeLog.create().build()), "/since", "alice");
		assertEquals(true, Json.to(missing.lines().get(0), Map.class).get("tooOld"));
	}

	@Test void a12_snapshotWatermarkTakenBeforeRows() throws Exception {
		var log = ChangeLog.create().build();
		var c = cr(3, "a12").changes(log);
		var meta = Json.to(get(c, "/snapshot", "alice").lines().get(0), Map.class);
		assertEquals(log.watermark(), meta.get("watermark"));
	}

	@Test void a13_auditHearsEachCall() throws Exception {
		var events = new CopyOnWriteArrayList<String>();
		var c = cr(3, "a13").audit((e, d) -> events.add(e + ":" + d.get("principal")));
		get(c, "/head", "alice");
		get(c, "/snapshot", "alice");
		get(c, "/since?watermark=x", "alice");
		assertEquals(List.of("head:alice", "snapshot:alice", "since:alice"), events);
	}

	@Test void a14_rejectsNonCachedSpec() {
		var s = CTX.createSession().rows(rows(1)).build();
		var server = TableSpec.create("x").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").columns(Column.create("id"));
		assertThrows(IllegalArgumentException.class, () -> CachedRows.of(s, server));
	}
	@Test void a15_headAnswersSinceTrueAndWatermarkWithSource() throws Exception {
		var log = ChangeLog.create().build();
		var head = Json.to(get(cr(3, "a15").changes(log), "/head", null).body(), Map.class);
		assertEquals(true, head.get("since"));
		assertEquals(log.watermark(), head.get("watermark"));
		var plain = Json.to(get(cr(3, "a15"), "/head", null).body(), Map.class);
		assertEquals(false, plain.get("since"));
		assertNull(plain.get("watermark"));
	}

	@Test void a16_sinceWithNullPrincipalSeesOnlyPublicChanges() throws Exception {
		var log = ChangeLog.create().build();
		var c = cr(3, "a16").changes(log);
		var w = log.watermark();
		log.upsertTo("alice"::equals, "r0001", new Row("r0001", "secret", 1, true, "t")).upsert("r0002", new Row("r0002", "open", 1, true, "t"));
		var anon = get(c, "/since?watermark=" + w, null).lines();
		assertEquals(3, anon.size());
		assertEquals("r0002", Json.to(anon.get(1), Map.class).get("key"));
		assertEquals(4, get(c, "/since?watermark=" + w, "alice").lines().size());
	}

	@Test void a17_principalResolverDecidesTheAudience() throws Exception {
		var log = ChangeLog.create().build();
		var c = cr(3, "a17").changes(log).principal(req -> () -> "alice");
		var w = log.watermark();
		log.upsertTo("alice"::equals, "r0001", new Row("r0001", "secret", 1, true, "t"));
		// The request carries no container principal, but the resolver names alice.
		assertEquals(3, get(c, "/since?watermark=" + w, null).lines().size());
		var other = cr(3, "a17").changes(log).principal(req -> null);
		assertEquals(2, get(other, "/since?watermark=" + w, "alice").lines().size());
	}
}
