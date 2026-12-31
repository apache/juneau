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

package org.apache.juneau.console.datatables.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.math.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/**
 * Footer totals engine: the five functions, null and blank handling, unreadable values, the row cap, filter parity with
 * the page query, the result cache, the tenant guard and the allow list.
 */
@SuppressWarnings({
	"java:S1192" // Column names and fixture values repeat across the cases; constants would obscure each scenario.
})
class DataTablesAggregates_Test extends TestBase {

	public static class Rec {
		private final int id;
		private final String name;
		private final String qty;
		private final String when;
		private final String tenant;

		Rec(int id, String name, String qty, String when, String tenant) {
			this.id = id;
			this.name = name;
			this.qty = qty;
			this.when = when;
			this.tenant = tenant;
		}

		public int getId() { return id; }
		public String getName() { return name; }
		public String getQty() { return qty; }
		public String getWhen() { return when; }
		public String getTenant() { return tenant; }
	}

	private static final List<Rec> ROWS = List.of(
		new Rec(1, "Ann", "5", "2026-12-01T10:00:00Z", "t1"),
		new Rec(2, "Bob", "7.25", "2026-12-03T10:00:00Z", "t1"),
		new Rec(3, "Cy", null, null, "t2"),
		new Rec(4, "Di", "  ", "", "t2"),
		new Rec(5, "Ed", "x", "2026-12-02T10:00:00Z", "t2"));

	@SuppressWarnings({
		"resource" // The in-memory session is returned to the caller and holds nothing to release.
	})
	private static BeanQuerySession<Rec> session() {
		return InMemoryBeanQueryContext.create(Rec.class).columns("id", "name", "qty", "when", "tenant").build().getSession(ROWS);
	}

	private static DataTablesRequest request(String search, String aggregates) throws Exception {
		var json = "{\"draw\":1,\"length\":10,\"search\":{\"value\":\"" + search + "\"},"
			+ "\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"qty\"},{\"data\":\"when\"},{\"data\":\"tenant\"}],"
			+ "\"juneau\":{\"aggregates\":" + aggregates + "}}";
		return Json5.to(json, DataTablesRequest.class);
	}

	private static DataTablesAggregates.Builder engine() {
		return DataTablesAggregates.create().rowIdField("id").cacheTtl(Duration.ZERO)
			.allow("qty", "sum").allow("qty", "avg").allow("qty", "min", "numeric").allow("qty", "max", "numeric").allow("qty", "count")
			.allow("when", "max", "timestamp").allow("name", "count");
	}

	private static Map<String,Object> totals(DataTablesAggregates e, String search, String aggregates) throws Exception {
		try (var s = session()) {
			var req = request(search, aggregates);
			return e.attach(req, s, DataTablesQuery.run(req, s), "p").getAggregates();
		}
	}

	@Test void a01_sumSkipsNullBlankAndUnreadable() throws Exception {
		var t = totals(engine().build(), "", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(t.get("qty")))));
	}

	@Test void a02_avgMinMaxCount() throws Exception {
		var e = engine().build();
		assertEquals(0, new BigDecimal("6.125").compareTo(new BigDecimal(String.valueOf(totals(e, "", "[{\"column\":\"qty\",\"fn\":\"avg\"}]").get("qty")))));
		assertEquals(0, new BigDecimal("5").compareTo(new BigDecimal(String.valueOf(totals(e, "", "[{\"column\":\"qty\",\"fn\":\"min\"}]").get("qty")))));
		assertEquals(0, new BigDecimal("7.25").compareTo(new BigDecimal(String.valueOf(totals(e, "", "[{\"column\":\"qty\",\"fn\":\"max\"}]").get("qty")))));
	}

	@Test void a03_countIsNonNullNonBlankValues() throws Exception {
		// Qty has "5", "7.25" and "x" counted; null and blank are not.
		var t = totals(engine().build(), "", "[{\"column\":\"qty\",\"fn\":\"count\"}]");
		assertEquals(3L, ((Number)t.get("qty")).longValue());
	}

	@Test void a04_maxTimestamp() throws Exception {
		var t = totals(engine().build(), "", "[{\"column\":\"when\",\"fn\":\"max\"}]");
		assertEquals("2026-12-03T10:00:00Z", String.valueOf(t.get("when")).replace(".000", ""));
	}

	@Test void a05_emptyIsNullButCountIsZero() throws Exception {
		var e = engine().build();
		var sum = totals(e, "no-such-row", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertNull(sum.get("qty"));
		assertTrue(sum.containsKey("qty"));
		var count = totals(e, "no-such-row", "[{\"column\":\"qty\",\"fn\":\"count\"}]");
		assertEquals(0L, ((Number)count.get("qty")).longValue());
	}

	@Test void a06_filterParityWithThePageQuery() throws Exception {
		// The global search keeps Ann only; the total covers the filtered rows, not the table.
		var t = totals(engine().build(), "Ann", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(0, new BigDecimal("5").compareTo(new BigDecimal(String.valueOf(t.get("qty")))));
	}

	@Test void a07_metaReportsRowsTruncationAndSkipped() throws Exception {
		try (var s = session()) {
			var req = request("", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
			var r = engine().build().attach(req, s, DataTablesQuery.run(req, s), null);
			assertEquals(5L, ((Number)r.getAggregatesMeta().get("rows")).longValue());
			assertEquals(false, r.getAggregatesMeta().get("truncated"));
			assertEquals(Map.of("qty", 1L), r.getAggregatesMeta().get("skipped"));
			var capped = engine().maxRows(2).build().attach(req, s, DataTablesQuery.run(req, s), null);
			assertEquals(2L, ((Number)capped.getAggregatesMeta().get("rows")).longValue());
			assertEquals(true, capped.getAggregatesMeta().get("truncated"));
			assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(capped.getAggregates().get("qty")))));
		}
	}

	@Test void a08_noKeyIsNoOp() throws Exception {
		try (var s = session()) {
			var req = Json5.to("{\"draw\":1,\"length\":10,\"columns\":[{\"data\":\"id\"}]}", DataTablesRequest.class);
			var r = engine().build().attach(req, s, DataTablesQuery.run(req, s), null);
			assertNull(r.getAggregates());
			assertNull(r.getAggregatesMeta());
		}
	}

	@Test void a09_unallowedPairIsRejected() {
		var e = engine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> totals(e, "", "[{\"column\":\"tenant\",\"fn\":\"sum\"}]"));
		assertThrows(BeanQuerySyntaxException.class, () -> totals(e, "", "[{\"column\":\"name\",\"fn\":\"sum\"}]"));
		assertThrows(BeanQuerySyntaxException.class, () -> totals(e, "", "[5]"));
	}

	@Test void a10_cacheReusesWithinTtl() throws Exception {
		var calls = new int[1];
		var e = engine().cacheTtl(Duration.ofMinutes(5)).tenantGuard(q -> { calls[0]++; return q; }).build();
		totals(e, "", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		totals(e, "", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(1, calls[0]);
		totals(e, "Ann", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(2, calls[0]);
	}

	@Test void a11_tenantGuardNarrowsTheScan() throws Exception {
		// The guard keeps tenant t1 only (Ann 5, Bob 7.25), even though the request itself asks for every row.
		var e = engine().tenantGuard(q -> q.eq("tenant", "t1")).build();
		var t = totals(e, "", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(t.get("qty")))));
		var count = totals(e, "", "[{\"column\":\"qty\",\"fn\":\"count\"}]");
		assertEquals(2L, ((Number)count.get("qty")).longValue());
	}

	@Test void a12_providerReplacesTheScan() throws Exception {
		var e = engine().provider(req -> new DataTablesAggregates.Result(Map.of("qty", 99), 1L, false, Map.of())).build();
		var t = totals(e, "", "[{\"column\":\"qty\",\"fn\":\"sum\"}]");
		assertEquals(99, t.get("qty"));
	}

	@Test void a13_resultsJsonShapeOmitsAggregatesWhenAbsent() throws Exception {
		try (var s = session()) {
			var req = request("", "[{\"column\":\"qty\",\"fn\":\"count\"}]");
			var with = Json.of(engine().build().attach(req, s, DataTablesQuery.run(req, s), null));
			assertTrue(with.contains("\"aggregates\""));
			assertTrue(with.contains("\"aggregatesMeta\""));
			var without = Json.of(DataTablesQuery.run(req, s));
			assertFalse(without.contains("aggregates"));
		}
	}
	private static DataTablesRequest groupRequest(String search, String groups) throws Exception {
		var json = "{\"draw\":1,\"length\":10,\"search\":{\"value\":\"" + search + "\"},"
			+ "\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"qty\"},{\"data\":\"when\"},{\"data\":\"tenant\"}],"
			+ "\"juneau\":{\"groups\":" + groups + "}}";
		return Json5.to(json, DataTablesRequest.class);
	}

	private static DataTablesAggregates.Builder groupEngine() {
		return engine().groupable("tenant", "name");
	}

	private static DataTablesResults<?> groups(DataTablesAggregates e, String search, String groups) throws Exception {
		try (var s = session()) {
			var req = groupRequest(search, groups);
			return e.attachGroups(req, s, DataTablesQuery.run(req, s));
		}
	}

	@Test void b01_groupsCountEveryRowOnceAndSumEachGroup() throws Exception {
		var r = groups(groupEngine().build(), "", "{\"by\":[\"tenant\"],\"aggregates\":[{\"column\":\"qty\",\"fn\":\"sum\"}]}");
		var g = r.getGroups();
		assertEquals(2, g.size());
		assertEquals(List.of("t1"), g.get(0).get("key"));
		assertEquals(2L, ((Number)g.get(0).get("count")).longValue());
		assertEquals(3L, ((Number)g.get(1).get("count")).longValue());
		var sum = (Map<?,?>)g.get(0).get("aggregates");
		assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(sum.get("qty")))));
		assertEquals(false, r.getGroupsMeta().get("overflow"));
		assertEquals(5L, ((Number)r.getGroupsMeta().get("rows")).longValue());
	}

	@Test void b02_filterParityKeepsOnlyMatchingGroups() throws Exception {
		var r = groups(groupEngine().build(), "Ann", "{\"by\":[\"tenant\"],\"aggregates\":[]}");
		assertEquals(1, r.getGroups().size());
		assertEquals(1L, ((Number)r.getGroups().get(0).get("count")).longValue());
	}

	@Test void b03_aBlankOrNullValueIsTheNullKey() throws Exception {
		var r = groups(groupEngine().build(), "", "{\"by\":[\"name\"],\"aggregates\":[]}");
		assertEquals(5, r.getGroups().size());
		var r2 = groups(groupEngine().build(), "", "{\"by\":[\"tenant\",\"name\"],\"aggregates\":[]}");
		assertEquals(5, r2.getGroups().size());
		assertEquals(List.of("t1", "Ann"), r2.getGroups().get(0).get("key"));
	}

	@Test void b04_overflowReturnsNoGroupsAndSaysSo() throws Exception {
		var r = groups(groupEngine().maxGroups(3).build(), "", "{\"by\":[\"name\"],\"aggregates\":[]}");
		assertTrue(r.getGroups().isEmpty());
		assertEquals(true, r.getGroupsMeta().get("overflow"));
	}

	@Test void b05_aColumnThatIsNotGroupableIsRejected() {
		var e = groupEngine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[\"qty\"],\"aggregates\":[]}"));
	}

	@Test void b06_badByListsAndBadAggregatesAreRejected() {
		var e = groupEngine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[],\"aggregates\":[]}"));
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[\"tenant\",\"name\",\"tenant\"],\"aggregates\":[]}"));
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[\"tenant\"],\"aggregates\":[{\"column\":\"name\",\"fn\":\"sum\"}]}"));
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[\"tenant\"],\"aggregates\":[7]}"));
	}

	@Test void b07_noGroupsKeyIsANoOp() throws Exception {
		try (var s = session()) {
			var req = request("", "[]");
			var r = groupEngine().build().attachGroups(req, s, DataTablesQuery.run(req, s));
			assertNull(r.getGroups());
			assertNull(r.getGroupsMeta());
		}
	}

	@Test void b08_tenantGuardNarrowsTheGroups() throws Exception {
		var e = groupEngine().tenantGuard(q -> q.eq("tenant", "t1")).build();
		var r = groups(e, "", "{\"by\":[\"tenant\"],\"aggregates\":[]}");
		assertEquals(1, r.getGroups().size());
		assertEquals(2L, ((Number)r.getGroups().get(0).get("count")).longValue());
	}

	@Test void b09_resultsJsonShapeOmitsGroupsWhenAbsent() throws Exception {
		try (var s = session()) {
			var req = groupRequest("", "{\"by\":[\"tenant\"],\"aggregates\":[]}");
			var with = Json.of(groupEngine().build().attachGroups(req, s, DataTablesQuery.run(req, s)));
			assertTrue(with.contains("\"groups\""));
			assertTrue(with.contains("\"groupsMeta\""));
			assertFalse(Json.of(DataTablesQuery.run(req, s)).contains("groups"));
		}
	}

	private static final String SUM_QTY = "[{\"column\":\"qty\",\"fn\":\"sum\"}]";

	private static Map<String,Object> scoped(DataTablesAggregates e, String principal, String scope) throws Exception {
		try (var s = session()) {
			var req = request("", SUM_QTY);
			return e.attach(req, s, DataTablesQuery.run(req, s), principal, scope).getAggregates();
		}
	}

	@Test void c01_cacheIsPerScope() throws Exception {
		var calls = new int[1];
		var e = engine().cacheTtl(Duration.ofMinutes(5)).tenantGuard(q -> { calls[0]++; return q; }).build();
		scoped(e, "p", "day=1");
		scoped(e, "p", "day=1");
		assertEquals(1, calls[0]);
		scoped(e, "p", "day=2");
		assertEquals(2, calls[0]);
		scoped(e, "q", "day=2");
		assertEquals(3, calls[0]);
	}

	@Test void c02_noPrincipalAndNoScopeIsNeverCached() throws Exception {
		var calls = new int[1];
		var e = engine().cacheTtl(Duration.ofMinutes(5)).tenantGuard(q -> { calls[0]++; return q; }).build();
		scoped(e, null, null);
		scoped(e, null, null);
		assertEquals(2, calls[0]);
		scoped(e, null, "s");
		scoped(e, null, "s");
		assertEquals(3, calls[0]);
	}

	@Test void c03_aNullPrincipalIsNotTheNameNull() throws Exception {
		var calls = new int[1];
		var e = engine().cacheTtl(Duration.ofMinutes(5)).tenantGuard(q -> { calls[0]++; return q; }).build();
		scoped(e, "null", "s");
		scoped(e, null, "s");
		assertEquals(2, calls[0]);
	}

	@Test void c04_keyDelimitersInValuesDoNotAlias() throws Exception {
		var calls = new int[1];
		var e = engine().cacheTtl(Duration.ofMinutes(5)).tenantGuard(q -> { calls[0]++; return q; }).build();
		scoped(e, "a", "b;1:c");
		scoped(e, "a;1:b", "c");
		scoped(e, "a|b", "c");
		scoped(e, "a", "b|c");
		assertEquals(4, calls[0]);
	}

	@Test void c05_resultMapsAreReadOnly() throws Exception {
		var e = engine().cacheTtl(Duration.ofMinutes(5)).build();
		var first = scoped(e, "p", "s");
		assertThrows(UnsupportedOperationException.class, () -> first.put("qty", 0));
		var second = scoped(e, "p", "s");
		assertEquals(String.valueOf(first.get("qty")), String.valueOf(second.get("qty")));
		var r = new DataTablesAggregates.Result(new HashMap<>(Map.of("qty", 1)), 1L, false, new HashMap<>());
		var values = r.values();
		assertThrows(UnsupportedOperationException.class, () -> values.put("x", 1));
		var skipped = r.skipped();
		assertThrows(UnsupportedOperationException.class, () -> skipped.put("x", 1L));
	}

	public static class Ts {
		private final int id;
		private final Object when;

		Ts(int id, Object when) {
			this.id = id;
			this.when = when;
		}

		public int getId() { return id; }
		public Object getWhen() { return when; }
	}

	private static Object tsMax(String fn, Object...values) throws Exception {
		var rows = new ArrayList<Ts>();
		for (var i = 0; i < values.length; i++)
			rows.add(new Ts(i + 1, values[i]));
		try (var s = InMemoryBeanQueryContext.create(Ts.class).columns("id", "when").build().getSession(rows)) {
			var req = Json5.to("{draw:1,length:10,columns:[{data:'id'},{data:'when'}],juneau:{aggregates:[{column:'when',fn:'" + fn + "'}]}}", DataTablesRequest.class);
			var e = DataTablesAggregates.create().rowIdField("id").cacheTtl(Duration.ZERO).allow("when", fn, "timestamp").build();
			return e.attach(req, s, DataTablesQuery.run(req, s), "p").getAggregates().get("when");
		}
	}

	@Test void d01_timestampMinMaxReadEveryShapeTheQueryEngineReads() throws Exception {
		// Offset, no offset, date only, epoch milliseconds, and the matching Java types, all on one timeline.
		var max = tsMax("max", "2026-12-01T10:00:00+02:00", "2026-12-01T09:30:00", LocalDate.parse("2026-12-02"),
			OffsetDateTime.parse("2026-12-01T20:00:00-05:00"), String.valueOf(Instant.parse("2026-12-02T02:00:00Z").toEpochMilli()), LocalDateTime.parse("2026-12-01T01:00:00"));
		assertEquals("2026-12-02T02:00:00Z", String.valueOf(max));
		var min = tsMax("min", "2026-12-01T10:00:00+02:00", "2026-12-01T09:30:00", "2026-11-30", LocalDateTime.parse("2026-12-01T01:00:00"));
		assertEquals("2026-11-30T00:00:00Z", String.valueOf(min));
		// An offset time and a local time compare by instant: 10:00+02:00 is 08:00Z, earlier than 09:30 local (read as UTC).
		assertEquals("2026-12-01T09:30:00Z", String.valueOf(tsMax("max", "2026-12-01T10:00:00+02:00", "2026-12-01T09:30:00")));
	}

	@Test void d02_unreadableTimestampIsSkipped() throws Exception {
		assertEquals("2026-12-02T00:00:00Z", String.valueOf(tsMax("max", "not a time", "-24h", "2026-12-02")));
	}

	@Test void d03_oneColumnUnderTwoFunctionsReportsBoth() throws Exception {
		var e = engine().build();
		try (var s = session()) {
			var req = request("", "[{\"column\":\"qty\",\"fn\":\"sum\"},{\"column\":\"qty\",\"fn\":\"max\"}]");
			var r = e.attach(req, s, DataTablesQuery.run(req, s), "p");
			// Backward compatible: the column's own entry is the first function's total.
			assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(r.getAggregates().get("qty")))));
			var fns = (Map<?,?>)r.getAggregatesMeta().get("functions");
			var qty = (Map<?,?>)fns.get("qty");
			assertEquals(0, new BigDecimal("12.25").compareTo(new BigDecimal(String.valueOf(qty.get("sum")))));
			assertEquals(0, new BigDecimal("7.25").compareTo(new BigDecimal(String.valueOf(qty.get("max")))));
		}
		// One function per column keeps the old shape with no functions entry.
		try (var s = session()) {
			var req = request("", SUM_QTY);
			assertFalse(e.attach(req, s, DataTablesQuery.run(req, s), "p").getAggregatesMeta().containsKey("functions"));
		}
	}

	@Test void d04_groupsCarryEveryFunctionToo() throws Exception {
		var r = groups(groupEngine().build(), "", "{\"by\":[\"tenant\"],\"aggregates\":[{\"column\":\"qty\",\"fn\":\"sum\"},{\"column\":\"qty\",\"fn\":\"count\"}]}");
		var item = r.getGroups().get(0);
		var fns = (Map<?,?>)((Map<?,?>)item.get("functions")).get("qty");
		assertEquals(2L, ((Number)fns.get("count")).longValue());
		assertNotNull(fns.get("sum"));
	}

	@Test void d05_groupProviderSuppliesTheGroupsUnderTheSameAllowList() throws Exception {
		var seen = new int[1];
		var e = groupEngine().groupProvider(req -> {
			seen[0]++;
			return new DataTablesAggregates.GroupResult(List.of(Map.of("key", List.of("t9"), "count", 7L, "aggregates", Map.of("qty", 3))), 7L, false, false);
		}).build();
		var r = groups(e, "", "{\"by\":[\"tenant\"],\"aggregates\":[{\"column\":\"qty\",\"fn\":\"sum\"}]}");
		assertEquals(1, seen[0]);
		assertEquals(List.of("t9"), r.getGroups().get(0).get("key"));
		assertEquals(7L, ((Number)r.getGroupsMeta().get("rows")).longValue());
		assertEquals(false, r.getGroupsMeta().get("partial"));
		// The allow list still applies before the provider runs.
		assertThrows(BeanQuerySyntaxException.class, () -> groups(e, "", "{\"by\":[\"qty\"],\"aggregates\":[]}"));
		assertEquals(1, seen[0]);
	}

	@Test void d06_aCappedGroupScanIsFlaggedPartial() throws Exception {
		var capped = groups(groupEngine().maxRows(2).build(), "", "{\"by\":[\"tenant\"],\"aggregates\":[]}");
		assertEquals(true, capped.getGroupsMeta().get("truncated"));
		assertEquals(true, capped.getGroupsMeta().get("partial"));
		var whole = groups(groupEngine().build(), "", "{\"by\":[\"tenant\"],\"aggregates\":[]}");
		assertEquals(false, whole.getGroupsMeta().get("partial"));
		var over = groups(groupEngine().maxGroups(3).build(), "", "{\"by\":[\"name\"],\"aggregates\":[]}");
		assertEquals(true, over.getGroupsMeta().get("partial"));
	}

	@Test void g00_golden_singleFieldEnvelopeUnchanged() throws Exception {
		var r = groups(groupEngine().build(), "", "{\"by\":[\"tenant\"],\"aggregates\":[{\"column\":\"qty\",\"fn\":\"sum\"}]}");
		assertEquals("[{\"key\":[\"t1\"],\"count\":2,\"aggregates\":{\"qty\":12.25}},{\"key\":[\"t2\"],\"count\":3,\"aggregates\":{\"qty\":null}}]"
			+ "|{\"rows\":5,\"truncated\":false,\"overflow\":false,\"partial\":false}", Json.of(r.getGroups()) + "|" + Json.of(r.getGroupsMeta()));
	}

	private static DataTablesRequest rowsRequest(String length, String order, String qtySearch, String groups) throws Exception {
		var json = "{\"draw\":1,\"length\":" + length + ",\"search\":{\"value\":\"\"},"
			+ "\"order\":[" + order + "],"
			+ "\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"qty\",\"search\":{\"value\":\"" + qtySearch + "\"}},{\"data\":\"when\"},{\"data\":\"tenant\"}],"
			+ "\"juneau\":{\"groups\":" + groups + "}}";
		return Json5.to(json, DataTablesRequest.class);
	}

	private static DataTablesResults<?> rowsGroups(DataTablesAggregates e, String length, String order, String qtySearch, String groups) throws Exception {
		try (var s = session()) {
			var req = rowsRequest(length, order, qtySearch, groups);
			return e.attachGroups(req, s, DataTablesQuery.run(req, s));
		}
	}

	private static final String BY_TENANT_ROWS2 = "{\"by\":[\"tenant\"],\"aggregates\":[],\"rows\":{\"limit\":2,\"offset\":0}}";

	@SuppressWarnings({
		"unchecked" // Group entries are JSON-shaped maps.
	})
	private static List<Map<String,Object>> rowsOf(Map<String,Object> group) {
		return (List<Map<String,Object>>)group.get("rows");
	}

	@Test void g01_twoFieldsWithRows() throws Exception {
		var r = rowsGroups(groupEngine().build(), "10", "", "", "{\"by\":[\"tenant\",\"name\"],\"aggregates\":[{\"column\":\"qty\",\"fn\":\"sum\"}],\"rows\":{\"limit\":2,\"offset\":0}}");
		assertEquals(5, r.getGroups().size());
		var first = r.getGroups().get(0);
		assertEquals(List.of("t1", "Ann"), first.get("key"));
		assertEquals(1, rowsOf(first).size());
		assertEquals(false, first.get("rowsTruncated"));
		assertNotNull(first.get("aggregates"));
		// Member rows carry every column, not only the grouped and totalled ones.
		assertEquals("2026-12-01T10:00:00Z", rowsOf(first).get(0).get("when"));
		var byTenant = rowsGroups(groupEngine().build(), "10", "", "", BY_TENANT_ROWS2);
		var t2 = byTenant.getGroups().get(1);
		assertEquals(2, rowsOf(t2).size());
		assertEquals(true, t2.get("rowsTruncated"));
		assertEquals(3L, ((Number)t2.get("count")).longValue());
	}

	@Test void g02_completeAddsEmptyGroups() throws Exception {
		var r = rowsGroups(groupEngine().build(), "10", "", "", "{\"by\":[\"tenant\"],\"aggregates\":[],\"complete\":{\"0\":[\"t0\",\"t1\"]}}");
		assertEquals(3, r.getGroups().size());
		assertEquals(List.of("t0"), r.getGroups().get(0).get("key"));
		assertEquals(0L, ((Number)r.getGroups().get(0).get("count")).longValue());
		assertEquals(2L, ((Number)r.getGroups().get(1).get("count")).longValue());
		assertFalse(r.getGroups().get(0).containsKey("rows"));
	}

	@Test void g03_lengthZeroReturnsNoPageRows() throws Exception {
		var r = rowsGroups(groupEngine().build(), "0", "", "", BY_TENANT_ROWS2);
		assertTrue(r.getData().isEmpty());
		assertEquals(2, r.getGroups().size());
	}

	@Test void g04_rowsRespectRequestSortWithRowIdTiebreak() throws Exception {
		// Sort tenant descending: all of one tenant tie on the sort key, so the row id decides.
		var r = rowsGroups(groupEngine().build(), "10", "{\"column\":4,\"dir\":\"desc\"}", "", "{\"by\":[\"tenant\"],\"aggregates\":[],\"rows\":{\"limit\":5,\"offset\":0}}");
		var t2 = r.getGroups().get(0);
		assertEquals(List.of("t2"), t2.get("key"));
		assertEquals(List.of(3, 4, 5), rowsOf(t2).stream().map(x -> x.get("id")).toList());
		var named = rowsGroups(groupEngine().build(), "10", "{\"column\":1,\"dir\":\"desc\"}", "", "{\"by\":[\"tenant\"],\"aggregates\":[],\"rows\":{\"limit\":5,\"offset\":0}}");
		var byName = named.getGroups().stream().filter(g -> g.get("key").equals(List.of("t2"))).findFirst().orElseThrow();
		assertEquals(List.of(5, 4, 3), rowsOf(byName).stream().map(x -> x.get("id")).toList());
	}

	@Test void g04b_rowIdTiebreakMatchesWholeKeysOnly() {
		assertFalse(DataTablesAggregates.sortsOn("valid", "id"));
		assertFalse(DataTablesAggregates.sortsOn("name,identifier:desc", "id"));
		assertTrue(DataTablesAggregates.sortsOn("id", "id"));
		assertTrue(DataTablesAggregates.sortsOn("name, id:desc", "id"));
		assertTrue(DataTablesAggregates.sortsOn("name,id-", "id"));
		assertTrue(DataTablesAggregates.sortsOn("id+", "id"));
	}

	@Test void g05_showMoreFilterOnNullKey() throws Exception {
		// A column filter of $blank() keeps only the rows whose qty is null or blank; that is the null-key filter the board sends.
		var r = rowsGroups(groupEngine().build(), "10", "", "$blank()", "{\"by\":[\"tenant\"],\"aggregates\":[],\"rows\":{\"limit\":5,\"offset\":0}}");
		assertEquals(1, r.getGroups().size());
		assertEquals(List.of("t2"), r.getGroups().get(0).get("key"));
		assertEquals(List.of(3, 4), rowsOf(r.getGroups().get(0)).stream().map(x -> x.get("id")).toList());
		var offset = rowsGroups(groupEngine().build(), "10", "", "$blank()", "{\"by\":[\"tenant\"],\"aggregates\":[],\"rows\":{\"limit\":5,\"offset\":1}}");
		assertEquals(List.of(4), rowsOf(offset.getGroups().get(0)).stream().map(x -> x.get("id")).toList());
	}

	@Test void g06_threeFieldsRejectedWithRows() {
		var e = groupEngine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> rowsGroups(e, "10", "", "", "{\"by\":[\"tenant\",\"name\",\"tenant\"],\"rows\":{\"limit\":1,\"offset\":0}}"));
	}

	@Test void g07_nonGroupableRejectedWithRows() {
		var e = groupEngine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> rowsGroups(e, "10", "", "", "{\"by\":[\"qty\"],\"rows\":{\"limit\":1,\"offset\":0}}"));
	}

	@Test void g08_groupProviderMayReturnRows() throws Exception {
		var e = groupEngine().groupProvider(req -> new DataTablesAggregates.GroupResult(
			List.of(Map.of("key", List.of("t9"), "count", 1L, "rows", List.of(Map.of("id", 9)), "rowsTruncated", false)), 1L, false, false)).build();
		var r = rowsGroups(e, "10", "", "", BY_TENANT_ROWS2);
		assertEquals(List.of(Map.of("id", 9)), r.getGroups().get(0).get("rows"));
	}

	@Test void g09_badRowsAndCompleteRejected() {
		var e = groupEngine().build();
		assertThrows(BeanQuerySyntaxException.class, () -> rowsGroups(e, "10", "", "", "{\"by\":[\"tenant\"],\"rows\":{\"limit\":501,\"offset\":0}}"));
		assertThrows(BeanQuerySyntaxException.class, () -> rowsGroups(e, "10", "", "", "{\"by\":[\"tenant\"],\"rows\":{\"limit\":1,\"offset\":-1}}"));
		assertThrows(BeanQuerySyntaxException.class, () -> rowsGroups(e, "10", "", "", "{\"by\":[\"tenant\"],\"complete\":{\"1\":[\"x\"]}}"));
	}
}
