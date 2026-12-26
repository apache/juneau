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
import static org.apache.juneau.console.views.ExportHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;

/** The synchronous path of {@link TableExport}: validation, filtering, ordering, paging and the response contract. */
@SuppressWarnings({
	"resource" // Sessions and exports are in-memory and owned by the test for its duration.
})
class TableExport_Test extends TestBase {

	public record Row(String id, String name, int price, boolean active, String tenant) {}

	private static final List<String> ALL = List.of("id", "name", "price", "active", "tenant");

	private static final InMemoryBeanQueryContext<Row> CTX = InMemoryBeanQueryContext.create(Row.class).build();

	private static final Instant NOW = Instant.parse("2026-12-21T10:20:30Z");

	private static TableSpec spec(String... formats) {
		return TableSpec.create("orders").dataUrl("/orders/query").dataMode(TableSpec.DataMode.SERVER).rowIdField("id")
			.exportUrl("/orders/export").exportAsyncAbove(5000).exportMaxRows(10000)
			.columns(Column.create("id").label("Order id"), Column.create("name"), Column.create("price"), Column.create("active"), Column.create("tenant"))
			.ribbon(List.of(RibbonItem.export(formats)));
	}

	private static List<Row> rows(int n) {
		var l = new ArrayList<Row>();
		for (var i = 0; i < n; i++)
			l.add(new Row(f("r%05d", i), "name" + (i % 7), i % 5, i % 2 == 0, i % 3 == 0 ? "t1" : "t2"));
		return l;
	}

	private static InMemoryBeanQuerySession<Row> session(List<Row> rows) {
		return CTX.createSession().rows(rows).build();
	}

	private static TableExport te(BeanQuerySession<?> s, TableSpec spec) {
		return TableExport.of(s, spec).clock(Clock.fixed(NOW, ZoneOffset.UTC));
	}

	/** A DataTables request that lists every column (searchable, orderable) with the given paging. */
	private static DataTablesRequest dt() {
		var cols = new ArrayList<DataTablesRequest.Column>();
		for (var c : ALL)
			cols.add(new DataTablesRequest.Column().setData(c));
		return new DataTablesRequest().setColumns(cols).setStart(0).setLength(25);
	}

	private static DataTablesRequest.Order order(String column, String dir) {
		return new DataTablesRequest.Order().setColumn(ALL.indexOf(column)).setDir(dir);
	}

	private static List<String> lines(String body) {
		return body.lines().filter(l -> ! l.isEmpty()).toList();
	}

	//------------------------------------------------------------------------------------------------------------------
	// a) Happy path and response contract
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_csvStreamsFilteredRowsWithTheResponseContract() throws Exception {
		try (var s = session(rows(30))) {
			var req = dt().setSearch(new DataTablesRequest.Search().setValue("name3")).setOrder(List.of(order("id", "asc")));
			var r = run(te(s, spec()), envelope("csv", List.of("id", "name"), req), "alice");
			assertEquals(200, r.status());
			var l = lines(r.body());
			assertEquals("Order id,name", l.get(0));
			assertEquals(1 + 4, l.size(), r.body());   // i % 7 == 3 for i in 3,10,17,24
			assertEquals("r00003,name3", l.get(1));
			assertTrue(r.header("Content-Type").startsWith("text/csv"), r.header("Content-Type"));
			assertEquals("attachment; filename=\"orders-20261221-102030.csv\"; filename*=UTF-8''orders-20261221-102030.csv", r.header("Content-Disposition"));
			assertEquals("private, no-store", r.header("Cache-Control"));
			assertEquals("nosniff", r.header("X-Content-Type-Options"));
			assertNull(r.header("Access-Control-Allow-Origin"), "the export response grants no cross-origin read");
		}
	}

	@Test void a02_ndjsonAndJsonFormats() throws Exception {
		try (var s = session(rows(3))) {
			var o = dt().setOrder(List.of(order("id", "asc")));
			var nd = run(te(s, spec()), envelope("ndjson", List.of("id", "price"), o), null);
			assertEquals(200, nd.status());
			assertEquals(3, lines(nd.body()).size(), nd.body());
			assertEquals("r00000", Json.to(lines(nd.body()).get(0), Map.class).get("id"));
			assertTrue(nd.header("Content-Disposition").contains(".ndjson\""), nd.header("Content-Disposition"));
			var js = run(te(s, spec()), envelope("json", List.of("id", "price"), o), null);
			assertEquals(200, js.status());
			assertEquals(3, Json.to(js.body(), List.class).size());
		}
	}

	@Test void a03_sortDescending() throws Exception {
		try (var s = session(rows(10))) {
			var req = dt().setOrder(List.of(order("price", "desc")));
			var l = lines(run(te(s, spec()), envelope("csv", List.of("price", "id"), req), "a").body());
			assertEquals("4,r00004", l.get(1));   // price desc, ties broken by the ascending row id
		}
	}

	@Test void a04_allPagesAreExportedOnceInStableOrder() throws Exception {
		try (var s = session(rows(2500))) {
			var req = dt().setOrder(List.of(order("price", "asc")));
			var l = lines(run(te(s, spec()), envelope("csv", List.of("id"), req), "a").body());
			assertEquals(2501, l.size());
			assertEquals(2500, new HashSet<>(l.subList(1, l.size())).size(), "every row exactly once");
		}
	}

	@Test void a05_aSortThatFillsTheKeyCapStillExportsWithEveryUserKeyAndNoTiebreaker() throws Exception {
		try (var s = CTX.createSession().rows(rows(40)).maxSortKeys(4).build()) {
			var req = dt().setOrder(List.of(order("name", "asc"), order("price", "asc"), order("active", "asc"), order("tenant", "asc")));
			var r = run(te(s, spec()), envelope("csv", List.of("id"), req), "a");
			assertEquals(200, r.status(), r.body());
			assertEquals(41, lines(r.body()).size());
		}
	}

	@Test void a05b_aSortWithRoomForTheTiebreakerKeepsEveryUserKey() throws Exception {
		try (var s = CTX.createSession().rows(rows(40)).maxSortKeys(5).build()) {
			var req = dt().setOrder(List.of(order("name", "asc"), order("price", "asc"), order("active", "asc"), order("tenant", "asc")));
			var r = run(te(s, spec()), envelope("csv", List.of("id"), req), "a");
			assertEquals(200, r.status(), r.body());
			assertEquals(41, lines(r.body()).size());
		}
	}

	@Test void a07_aClearedSortDirectionDoesNotOrderTheExport() throws Exception {
		try (var s = session(rows(6))) {
			var req = dt().setOrder(List.of(order("price", "")));
			var l = lines(run(te(s, spec()), envelope("csv", List.of("id"), req), "a").body());
			assertEquals("r00000", l.get(1));
			assertEquals("r00005", l.get(6));
		}
	}

	@Test void a06_anExplicitRowIdSortKeyIsNotDuplicated() throws Exception {
		try (var s = CTX.createSession().rows(rows(5)).maxSortKeys(1).build()) {
			var req = dt().setOrder(List.of(order("id", "desc")));
			var l = lines(run(te(s, spec()), envelope("csv", List.of("id"), req), "a").body());
			assertEquals("r00004", l.get(1));
		}
	}

	@Test void a07_formulaLookingTextIsNeutralizedButNumbersAreNot() throws Exception {
		var data = List.of(new Row("r1", "=1+1", -5, true, "t"));
		try (var s = session(data)) {
			var l = lines(run(te(s, spec()), envelope("csv", List.of("name", "price"), dt()), "a").body());
			assertEquals("'=1+1,-5", l.get(1));
		}
	}

	@Test void a08_columnLabelFallsBackToTheName() throws Exception {
		try (var s = session(rows(1))) {
			assertEquals("name,Order id", lines(run(te(s, spec()), envelope("csv", List.of("name", "id"), dt()), "a").body()).get(0));
		}
	}

	@Test void a09_customColumnFormatIsApplied() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id"), Column.create("name").exportFormat(ExportFormat.custom(v -> "<" + v + ">")))
			.ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(1))) {
			var l = lines(run(te(s, sp), envelope("csv", List.of("id", "name"), dt()), "a").body());
			assertEquals("r00000,<name0>", l.get(1));
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// b) Envelope validation
	//------------------------------------------------------------------------------------------------------------------

	private static Result bad(TableSpec sp, ExportRequest env) throws Exception {
		try (var s = session(rows(3))) {
			return run(te(s, sp), env, "a");
		}
	}

	@Test void b01_unknownColumnIsRejectedByName() throws Exception {
		var r = bad(spec(), envelope("csv", List.of("id", "nope"), dt()));
		assertEquals(400, r.status());
		assertTrue(r.body().contains("nope"), r.body());
	}

	@Test void b02_duplicateAndEmptyColumnsAreRejected() throws Exception {
		assertEquals(400, bad(spec(), envelope("csv", List.of("id", "id"), dt())).status());
		assertEquals(400, bad(spec(), envelope("csv", List.of(), dt())).status());
		assertEquals(400, bad(spec(), envelope("csv", null, dt())).status());
	}

	@Test void b03_missingTableRequestIsRejected() throws Exception {
		assertEquals(400, bad(spec(), envelope("csv", List.of("id"), null)).status());
	}

	@Test void b04_formatTheTableDoesNotOfferIsRejected() throws Exception {
		var r = bad(spec("csv"), envelope("json", List.of("id"), dt()));
		assertEquals(400, r.status());
		assertTrue(r.body().contains("json"), r.body());
	}

	@Test void b05_unknownOrMissingFormatIsRejected() throws Exception {
		assertEquals(400, bad(spec(), envelope("xlsx", List.of("id"), dt())).status());
		assertEquals(400, bad(spec(), envelope(null, List.of("id"), dt())).status());
	}

	@Test void b06_aColumnTheSpecDoesNotListIsRejectedEvenIfTheSessionHasIt() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id")).ribbon(List.of(RibbonItem.export()));
		assertEquals(400, bad(sp, envelope("csv", List.of("tenant"), dt())).status());
	}

	@Test void b06b_aColumnTheSessionRestrictsAwayIsRejectedEvenIfTheSpecListsIt() throws Exception {
		try (var s = CTX.createSession().rows(rows(3)).restrictColumns("id", "name").build()) {
			var te = te(s, spec());
			assertEquals(400, run(te, envelope("csv", List.of("id", "tenant"), dt()), "a").status());
			var ok = run(te, envelope("csv", List.of("id", "name"), dt()), "a");
			assertEquals(200, ok.status());
			assertFalse(ok.body().contains("t1"), ok.body());
		}
	}

	@Test void b06c_aClientFilterIsCombinedWithTheTenantGuard() throws Exception {
		try (var s = session(rows(30))) {
			var te = te(s, spec()).tenantGuard(q -> q.eq("tenant", "t1"));
			var cols = new ArrayList<DataTablesRequest.Column>();
			for (var c : ALL)
				cols.add(new DataTablesRequest.Column().setData(c));
			cols.get(1).setSearch(new DataTablesRequest.Search().setValue("name3"));
			var req = new DataTablesRequest().setColumns(cols).setStart(0).setLength(25).setOrder(List.of(order("id", "asc")));
			var l = lines(run(te, envelope("csv", List.of("id", "name", "tenant"), req), "a").body());
			// name3 rows are i = 3, 10, 17, 24; the guard keeps only tenant t1 (i % 3 == 0): i = 3 and 24.
			assertEquals(3, l.size(), String.valueOf(l));
			assertEquals("r00003,name3,t1", l.get(1));
			assertEquals("r00024,name3,t1", l.get(2));
		}
	}

	@Test void b07_aQuerySyntaxErrorBecomesBadRequest() throws Exception {
		try (var s = session(rows(3))) {
			var te = te(s, spec()).tenantGuard(q -> { throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.TOO_MANY_SORT_KEYS, "too many keys"); });
			var r = run(te, envelope("csv", List.of("id"), dt()), "a");
			assertEquals(400, r.status());
			assertTrue(r.body().contains("too many keys"), r.body());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// c) Row cap
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_moreMatchesThanTheCapIs413() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e").exportAsyncAbove(10).exportMaxRows(10)
			.columns(Column.create("id")).ribbon(List.of(RibbonItem.export()));
		sp.validate();   // the fixture is a valid spec: the async threshold sits at or below the row cap
		var r = bad(sp, envelope("csv", List.of("id"), dt()));
		try (var s = session(rows(11))) {
			var r2 = run(te(s, sp), envelope("csv", List.of("id"), dt()), "a");
			assertEquals(413, r2.status());
			assertTrue(r2.body().contains("11 rows match; export is limited to 10. Narrow the filters."), r2.body());
		}
		assertEquals(200, r.status());   // three rows fit
	}

	@Test void c02_exactlyTheCapIsAllowed() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e").exportAsyncAbove(10).exportMaxRows(10)
			.columns(Column.create("id")).ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(10))) {
			assertEquals(11, lines(run(te(s, sp), envelope("csv", List.of("id"), dt()), "a").body()).size());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// d) Tenant guard
	//------------------------------------------------------------------------------------------------------------------

	@Test void d01_theGuardNarrowsTheCountAndTheRows() throws Exception {
		try (var s = session(rows(30))) {
			var te = te(s, spec()).tenantGuard(q -> q.eq("tenant", "t1"));
			var l = lines(run(te, envelope("csv", List.of("tenant"), dt()), "a").body());
			assertEquals(1 + 10, l.size());
			assertTrue(l.subList(1, l.size()).stream().allMatch("t1"::equals), l.toString());
		}
	}

	@Test void d02_aNullGuardRemovesTheGuard() throws Exception {
		try (var s = session(rows(6))) {
			var te = te(s, spec()).tenantGuard(q -> q.eq("tenant", "none")).tenantGuard(null);
			assertEquals(7, lines(run(te, envelope("csv", List.of("id"), dt()), "a").body()).size());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// e) Per-principal limit
	//------------------------------------------------------------------------------------------------------------------

	@Test void e01_aSecondExportForTheSamePrincipalAndTableIs429() throws Exception {
		var limiter = new ExportLimiter();
		try (var s = session(rows(3)); var held = limiter.tryAcquire("alice", "orders").orElseThrow()) {
			var te = te(s, spec()).limiter(limiter);
			assertEquals(429, run(te, envelope("csv", List.of("id"), dt()), "alice").status());
			assertEquals(200, run(te, envelope("csv", List.of("id"), dt()), "bob").status());
		}
	}

	@Test void e02_theLeaseIsReleasedAfterASyncExport() throws Exception {
		var limiter = new ExportLimiter();
		try (var s = session(rows(3))) {
			var te = te(s, spec()).limiter(limiter);
			assertEquals(200, run(te, envelope("csv", List.of("id"), dt()), "alice").status());
			assertEquals(200, run(te, envelope("csv", List.of("id"), dt()), "alice").status());
			assertEquals(200, run(te, envelope("csv", List.of("id"), dt()), null).status());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// f) Misconfiguration
	//------------------------------------------------------------------------------------------------------------------

	@Test void f01_aLargeExportWithoutRegistryAndStoreFailsLoudly() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e").exportAsyncAbove(1)
			.columns(Column.create("id")).ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(3))) {
			assertEquals(500, run(te(s, sp), envelope("csv", List.of("id"), dt()), "a").status());
		}
	}

	@Test void f02_nullArgumentsAreRejected() {
		var sp = spec();
		assertThrows(RuntimeException.class, () -> TableExport.of(null, sp));
		try (var s = session(rows(1))) {
			assertThrows(RuntimeException.class, () -> TableExport.of(s, null));
			var te = TableExport.of(s, sp);
			assertThrows(RuntimeException.class, () -> te.limiter(null));
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// g) Header and content-type helpers
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_contentDispositionUsesASafeNameOrTheFallback() {
		assertEquals("attachment; filename=\"a-1.csv\"; filename*=UTF-8''a-1.csv", TableExport.contentDisposition("a-1.csv", "export.csv"));
		for (var bad : new String[] {null, "", "a\r\nX: y.csv", "a b.csv", "é.csv", "a\"b.csv", "x".repeat(101)})
			assertEquals("attachment; filename=\"export.csv\"; filename*=UTF-8''export.csv", TableExport.contentDisposition(bad, "export.csv"), String.valueOf(bad));
	}

	@Test void g02_contentTypeHelpers() {
		for (var f : ExportFileFormat.values()) {
			assertEquals(f.extension(), TableExport.extensionOf(f.contentType()));
			assertEquals(f.contentType(), TableExport.safeContentType(f.contentType()));
		}
		assertEquals("bin", TableExport.extensionOf("text/html"));
		assertEquals("application/octet-stream", TableExport.safeContentType("text/html\r\nX: y"));
		assertEquals("application/octet-stream", TableExport.safeContentType(null));
	}

	@Test void g03_serverExportFormatsReflectTheRibbonItems() {
		assertEquals(Set.of("csv", "ndjson", "json"), spec().serverExportFormats());
		assertEquals(Set.of("csv"), spec("csv").serverExportFormats());
		assertEquals(Set.of(), TableSpec.create("t").columns(Column.create("id")).serverExportFormats());
		assertEquals(List.of("csv"), RibbonItem.export("csv").formats());
	}

	@Test void g04_ribbonFormatsOfANonExportItemIsEmpty() {
		assertEquals(List.of(), RibbonItem.refresh().formats());
	}

	//------------------------------------------------------------------------------------------------------------------
	// h) Edge cases
	//------------------------------------------------------------------------------------------------------------------

	/** A row whose tenant can change while an export is running. */
	public static class Shifty {
		public String id;
		public String tenant;

		Shifty(String id, String tenant) {
			this.id = id;
			this.tenant = tenant;
		}
	}

	private static DataTablesRequest shiftyRequest() {
		var cols = new ArrayList<DataTablesRequest.Column>();
		for (var c : List.of("id", "tenant"))
			cols.add(new DataTablesRequest.Column().setData(c));
		return new DataTablesRequest().setColumns(cols).setStart(0).setLength(25);
	}

	/** Exports rows whose tenant changes the first time a cell is formatted; returns the number of data lines. */
	private static int exportWhileShifting(List<Shifty> data, Consumer<List<Shifty>> shift) throws Exception {
		var shifted = new AtomicBoolean();
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id").exportFormat(ExportFormat.custom(v -> {
				if (shifted.compareAndSet(false, true))
					shift.accept(data);
				return v;
			})), Column.create("tenant"))
			.ribbon(List.of(RibbonItem.export()));
		var ctx = InMemoryBeanQueryContext.create(Shifty.class).build();
		try (var s = ctx.createSession().rows(data).build()) {
			var te = te(s, sp).tenantGuard(q -> q.eq("tenant", "t1"));
			var r = run(te, envelope("csv", List.of("id"), shiftyRequest()), "a");
			assertEquals(200, r.status(), r.body());
			return lines(r.body()).size() - 1;
		}
	}

	private static List<Shifty> shifty(int matching, int others) {
		var l = new ArrayList<Shifty>();
		for (var i = 0; i < matching + others; i++)
			l.add(new Shifty(f("r%05d", i), i < matching ? "t1" : "t2"));
		return l;
	}

	@Test void h01_aMissingEnvelopeIsRejected() throws Exception {
		assertEquals(400, bad(spec(), null).status());
	}

	@Test void h02_aNullColumnEntryIsRejected() throws Exception {
		assertEquals(400, bad(spec(), envelope("csv", Arrays.asList("id", null), dt())).status());
	}

	@Test void h03_aSpecColumnTheSessionDoesNotHaveIsRejected() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id"), Column.create("extra")).ribbon(List.of(RibbonItem.export()));
		var r = bad(sp, envelope("csv", List.of("id", "extra"), dt()));
		assertEquals(400, r.status());
		assertTrue(r.body().contains("extra"), r.body());
	}

	@Test void h05_theConfiguredFilenameStartsTheDownloadName() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e").exportFilename("report.v2")
			.columns(Column.create("id")).ribbon(List.of(RibbonItem.export()));
		var r = bad(sp, envelope("csv", List.of("id"), dt()));
		assertEquals(200, r.status());
		assertTrue(r.header("Content-Disposition").contains("filename=\"report.v2-20261221-102030.csv\""), r.header("Content-Disposition"));
	}

	@Test void h06_aColumnFormatThatSkipsTheFormulaGuardLeavesTextAsIs() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id"), Column.create("name").exportFormat(ExportFormat.UNSAFE_RAW)).ribbon(List.of(RibbonItem.export()));
		try (var s = session(List.of(new Row("r1", "=1+1", 1, true, "t")))) {
			var l = lines(run(te(s, sp), envelope("csv", List.of("id", "name"), dt()), "a").body());
			assertEquals("r1,=1+1", l.get(1));
		}
	}

	@Test void h07_aNullCellIsWrittenEmpty() throws Exception {
		try (var s = session(List.of(new Row("r1", null, 1, true, "t")))) {
			var l = lines(run(te(s, spec()), envelope("csv", List.of("id", "name"), dt()), "a").body());
			assertEquals("r1,", l.get(1));
		}
	}

	@Test void h08_aWriteFailureWhileFormattingEndsTheResponseAsAServerError() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id").exportFormat(ExportFormat.custom(v -> { throw new UncheckedIOException(new IOException("stream closed")); })))
			.ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(3))) {
			assertEquals(500, run(te(s, sp), envelope("csv", List.of("id"), dt()), "a").status());
		}
	}

	@Test void h08b_aFailurePartWayThroughSendsNoFileAtAll() throws Exception {
		var calls = new int[] {0};
		var sp = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.columns(Column.create("id").exportFormat(ExportFormat.custom(v -> {
				if (++calls[0] == 3)
					throw new IllegalStateException("formatter failed");
				return String.valueOf(v);
			}))).ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(5))) {
			var r = run(te(s, sp), envelope("csv", List.of("id"), dt()), "a");
			assertEquals(500, r.status());
			assertFalse(r.body().contains("r00000"), "no rows from the failed export reach the client");
			assertNull(r.header("Content-Disposition"));
		}
	}

	@Test void h09_anExportReadsOneSnapshotEvenWhenRowsChangeAfterTheFirstPage() throws Exception {
		var n = exportWhileShifting(shifty(1500, 0), data -> data.forEach(d -> d.tenant = "t2"));
		assertEquals(1500, n, "the match set is resolved once, so later edits cannot drop or repeat rows");
	}

	@Test void h10_anExportStopsAtTheCountedRowsWhenAPageHasMore() throws Exception {
		var n = exportWhileShifting(shifty(1500, 1000), data -> data.forEach(d -> d.tenant = "t1"));
		assertEquals(1500, n);
	}

	@Test void h11_theResultRowHasABeanConstructor() {
		var row = new TableExport.ExportResultRow();
		assertEquals(0, row.rows);
		assertNull(row.downloadUrl);
	}

	@Test void h12_aTableWithoutARowIdColumnFailsWithAClearMessage() throws Exception {
		var sp = TableSpec.create("orders").dataUrl("/orders/query").dataMode(TableSpec.DataMode.SERVER)
			.exportUrl("/orders/export").columns(Column.create("id"), Column.create("name"))
			.ribbon(List.of(RibbonItem.export()));
		try (var s = session(rows(5))) {
			var r = run(te(s, sp), envelope("csv", List.of("id"), dt()), "a");
			assertEquals(500, r.status());
			assertFalse(r.body().contains("NullPointer"), r.body());
		}
	}
}
