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
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Node behavioral checks for copy as TSV / Markdown and the client CSV download: the cell rules, the encoders, the scope
 * order, the row limit, the clipboard paths and the Ctrl/Cmd+C handler.
 */
class ViewsJs_Copy_Test extends TestBase {

	private static Map<?,?> report() {
		var r = NodeHarness.report("copy.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE);
		assumeTrue(r != null, "node (or copy.cjs) not available - behavioral layer skipped");
		return r;
	}

	private static Map<?,?> map(String key) { return (Map<?,?>)report().get(key); }

	@Test void a01_cellRules() {
		var a = map("a1");
		assertEquals("-5|false", a.get("numberUnset"));
		assertEquals("true|false", a.get("boolUnset"));
		assertEquals("x|true", a.get("stringUnset"));
		assertEquals("|false", a.get("nullUnset"));
		assertEquals("|false", a.get("undefUnset"));
		assertEquals("-5|true", a.get("rawNumber"));
		assertEquals("=SUM(A1)|true", a.get("rawFormula"));
		assertEquals("-5|false", a.get("numberFmt"));
		assertEquals("12.50|true", a.get("numberStr"));
		assertEquals("+3|true", a.get("plusStr"));
		assertEquals("-3|true", a.get("minusStr"));
		assertEquals(" -2|true", a.get("spaceStr"));
		assertEquals("1e21|true", a.get("expStr"));
		assertEquals("|false", a.get("numberNaN"));
		assertEquals("false|false", a.get("boolFmt"));
	}

	@Test void a01b_cellRulesFormats() {
		var a = map("a1");
		assertEquals("2026-12-22T10:15:00Z|true", a.get("isoFmt"));
		assertEquals("-5|false", a.get("unsafe"));
		assertEquals("1970-01-01T00:00:00Z|true", a.get("isoEpoch"));
		assertEquals("1970-01-01T00:00:01.500Z|true", a.get("isoMillis"));
		assertEquals("2026-12-22T10:15:00Z|true", a.get("isoDate"));
		assertEquals("NaN|true", a.get("isoBad"));
		assertEquals("1000000000000000000000|false", a.get("bigNumber"));
		assertEquals("0.0000001|false", a.get("smallNumber"));
		assertEquals("-0.00000015|false", a.get("negSmall"));
		assertEquals("+x|true", a.get("custom"));
		assertEquals("{\"a\":1}|true", a.get("object"));
		assertEquals("|false", a.get("infinity"));
	}

	@Test void a02_guardMatchesServerRule() {
		var expected = new ArrayList<String>();
		for (var s : List.of("=a", "+a", "-a", "@a", "\ta", "\ra", "\na", " =a", "a=", ""))
			expected.add(ExportWriters.guardCsv(s));
		assertEquals(expected, report().get("a1_guard"));
	}

	@Test void a03_tsv() {
		assertEquals("ID\tCus|tomer\t'=Qty\tNote\n1\tAnn\t5\t'=1+1\n2\tBob\t-3\ta|b\\c\n3\tCy, \"C\"\t7\ttwo lines tab\n4\tDi\ttrue\t",
			report().get("a2_tsv"));
	}

	@Test void a04_markdown() {
		assertEquals("""
			| ID | Cus\\|tomer | =Qty | Note |
			| --- | --- | --- | --- |
			| 1 | Ann | 5 | =1+1 |
			| 2 | Bob | -3 | a\\|b\\\\c |
			| 3 | Cy, "C" | 7 | two lines\ttab |
			| 4 | Di | true |  |""", report().get("a2_md"));
	}

	@Test void a05_csv() {
		assertEquals("ID,Cus|tomer,'=Qty,Note\r\n1,Ann,5,'=1+1\r\n2,Bob,-3,a|b\\c\r\n3,\"Cy, \"\"C\"\"\",7,\"two\nlines\ttab\"\r\n4,Di,true,\r\n",
			report().get("a2_csv"));
	}

	@Test void a06_csvMatchesServerWriterByteForByte() throws Exception {
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(ExportFileFormat.CSV, out, List.of(true, true, true, true))) {
			w.header(List.of("id", "name", "qty", "note"), List.of("ID", "Cus|tomer", "=Qty", "Note"));
			w.row(Arrays.asList(1, "Ann", 5, "=1+1"));
			w.row(Arrays.asList(2, "Bob", -3, "a|b\\c"));
			w.row(Arrays.asList(3, "Cy, \"C\"", 7, "two\nlines\ttab"));
			w.row(Arrays.asList(4, "Di", true, null));
		}
		assertEquals(out.toString("UTF-8"), report().get("a2_csv"));
	}

	/** The browser copy of dates, nested values, dotted keys and numeric-looking strings is the server writer's text. */
	@Test void a06b_csvMatchesServerThroughExportFormat() throws Exception {
		var formats = List.of(ExportFormat.NUMBER, ExportFormat.ISO, ExportFormat.ISO, ExportFormat.RAW, ExportFormat.RAW, ExportFormat.RAW,
			ExportFormat.NUMBER, ExportFormat.defaultFor(String.class));
		var nested1 = new LinkedHashMap<String,Object>();
		nested1.put("a", 1);
		nested1.put("b", Arrays.asList(2, "x"));
		var rows = List.of(
			Arrays.<Object>asList(1, new Date(1797934500000L), new Date(0), nested1, "flat", "deep", "+3", "ok"),
			Arrays.<Object>asList(2, new Date(1500L), new Date(86400000L), List.of(1, 2), "-x", "=1", " -2", "@at"),
			Arrays.<Object>asList(3, "text", null, null, null, null, "1e21", ""));
		var out = new ByteArrayOutputStream();
		try (var w = ExportWriters.of(ExportFileFormat.CSV, out, formats.stream().map(ExportFormat::guardsFormulas).toList())) {
			var keys = List.of("id", "when", "epoch", "nested", "flat.key", "c.d", "numStr", "plain");
			w.header(keys, keys);
			for (var row : rows) {
				var cells = new ArrayList<Object>();
				for (var i = 0; i < formats.size(); i++)
					cells.add(formats.get(i).apply(row.get(i)));
				w.row(cells);
			}
		}
		var a9 = map("a9");
		assertEquals(out.toString("UTF-8"), a9.get("csv"));
		assertEquals(8, ((Number)report().get("a9_allKeys")).intValue());
	}

	@Test void a07_emptyBodies() {
		assertEquals(List.of("A", "| A |\n| --- |", "A\r\n"), report().get("a2_empty"));
	}

	@Test void a08_scopeOrder() {
		var r = report();
		var f = (Map<?,?>)r.get("a3_filtered");
		assertEquals("filtered", f.get("scope"));
		assertEquals(List.of("2", "3"), f.get("ids"));
		assertEquals(List.of("ID", "Customer", "Qty", "Note"), f.get("labels"));
		assertEquals(true, r.get("a3_hiddenExcluded"));
		var s = (Map<?,?>)r.get("a3_selection");
		assertEquals("selection", s.get("scope"));
		assertEquals(List.of("4", "2"), s.get("ids"));
		var off = (Map<?,?>)r.get("a3_selectionOffPage");
		assertEquals("selection", off.get("scope"));
		assertEquals(List.of("4"), off.get("ids"));
		var m = (Map<?,?>)r.get("a3_missing");
		assertEquals(List.of("2"), m.get("ids"));
		assertEquals(1, ((Number)m.get("missing")).intValue());
		var p = (Map<?,?>)r.get("a3_server");
		assertEquals("page", p.get("scope"));
		assertEquals(List.of("1", "2"), p.get("ids"));
		assertEquals(List.of("ID", "Buyer", "Qty", "Note"), r.get("a3_renamed"));
	}

	@Test void a08b_liveRowsAndServerPagedSelection() {
		var r = report();
		var live = (Map<?,?>)r.get("a3_liveRow");
		assertEquals(List.of("2", "4"), live.get("ids"));
		var names = (List<?>)live.get("names");
		assertEquals("Bob (live)", names.get(0));
		var paged = (Map<?,?>)r.get("a3_serverSortedPage");
		assertEquals("selection", paged.get("scope"));
		assertEquals(List.of("1", "4"), paged.get("ids"));
		assertEquals(0, ((Number)paged.get("missing")).intValue());
	}

	@Test void a08c_resultTextCountsRows() {
		var t = (Map<?,?>)report().get("a3_resultText");
		assertEquals("Copied 1 row as TSV.", t.get("one"));
		assertEquals("Downloaded 3 rows as CSV. 2 selected rows were not available.", t.get("many"));
		assertEquals("Copied first 2 of 5 rows.", t.get("cut"));
	}

	@Test void a09_rowLimit() {
		var r = report();
		var l = (Map<?,?>)r.get("a4_limited");
		assertEquals(10, ((Number)l.get("count")).intValue());
		assertEquals(25, ((Number)l.get("total")).intValue());
		assertEquals(true, l.get("truncated"));
		var b = (Map<?,?>)r.get("a4_bad");
		assertEquals(25, ((Number)b.get("count")).intValue());
		assertEquals(1, ((Number)b.get("warnings")).intValue());
		assertEquals(25, ((Number)r.get("a4_zero")).intValue());
		assertEquals(25, ((Number)r.get("a4_over")).intValue());
		assertEquals(List.of(10000, 5), r.get("a4_limitFn"));
	}

	@Test void a10_clipboardSecurePath() {
		var s = map("a5_secure");
		assertEquals(1, ((Number)s.get("clip")).intValue());
		assertEquals("ID\tCustomer\tQty\tNote\n1\tAnn\t5\t'=1+1\n2\tBob\t-3\ta|b", s.get("text"));
		assertEquals("Copied 2 rows as TSV.", s.get("toast"));
		assertEquals("Copied 2 rows as TSV.", s.get("announced"));
	}

	@Test void a11_rejectedWriteFallsBack() {
		var s = map("a5_rejected");
		assertEquals(1, ((Number)s.get("clip")).intValue());
		assertEquals(1, ((Number)s.get("exec")).intValue());
		assertTrue(String.valueOf(s.get("execValue")).startsWith("| ID |"));
		assertEquals(0, ((Number)s.get("taLeft")).intValue());
	}

	@Test void a12_nonSecureContextUsesOffScreenTextarea() {
		var s = map("a5_fallback");
		assertEquals(0, ((Number)s.get("clip")).intValue());
		assertEquals("copy", s.get("cmd"));
		assertEquals("readonly", s.get("readonly"));
		assertEquals("true", s.get("hidden"));
		assertEquals(true, s.get("startsWithLabels"));
		assertEquals(0, ((Number)s.get("taLeft")).intValue());
		assertEquals(true, s.get("focusRestored"));
		assertEquals("Copied 4 rows as TSV.", s.get("toast"));
	}

	@Test void a13_failureAndEmptyAndNotes() {
		var r = report();
		var f = (Map<?,?>)r.get("a5_failed");
		assertEquals("Copy failed. Use Download CSV instead.", f.get("toast"));
		assertEquals(true, f.get("error"));
		var e = (Map<?,?>)r.get("a5_empty");
		assertEquals(0, ((Number)e.get("clip")).intValue());
		assertEquals("Nothing to copy.", e.get("toast"));
		assertEquals("Copied 1 row as TSV. 1 selected row was not available.", r.get("a5_missingNote"));
		assertEquals("Copied first 10 of 25 rows.", r.get("a5_truncated"));
	}

	@Test void a14_csvDownload() {
		var r = report();
		var d = (Map<?,?>)r.get("a6");
		assertEquals(1, ((Number)d.get("blobs")).intValue());
		assertEquals("text/csv;charset=utf-8", d.get("type"));
		assertEquals("ID,Customer,Qty,Note\r\n1,Ann,5,'=1+1\r\n2,Bob,-3,a|b\r\n", d.get("text"));
		assertEquals(true, d.get("noBom"));
		assertEquals(1, ((Number)d.get("urls")).intValue());
		assertEquals(0, ((Number)d.get("clip")).intValue());
		assertEquals("Downloaded 2 rows as CSV.", d.get("toast"));
		assertEquals(0, ((Number)r.get("a6_anchorsLeft")).intValue());
		assertEquals("Orders-20261222-0905.csv", r.get("a6_name"));
		assertEquals("My_Orders_1-20260102-0304.csv", r.get("a6_nameSanitized"));
	}

	@Test void a15_copyHandler() {
		var r = report();
		var sel = (Map<?,?>)r.get("a7_selected");
		assertEquals(true, sel.get("prevented"));
		assertEquals("ID\tCustomer\tQty\tNote\n1\tAnn\t5\t'=1+1\n2\tBob\t-3\ta|b", sel.get("text"));
		assertEquals(false, ((Map<?,?>)r.get("a7_inInput")).get("prevented"));
		assertEquals(0, ((Number)((Map<?,?>)r.get("a7_inInput")).get("set")).intValue());
		assertEquals(false, ((Map<?,?>)r.get("a7_textSelected")).get("prevented"));
		assertEquals(false, ((Map<?,?>)r.get("a7_noSelection")).get("prevented"));
		assertEquals(false, ((Map<?,?>)r.get("a7_noCopyItem")).get("prevented"));
		assertEquals(false, ((Map<?,?>)r.get("a7_noCopyItem")).get("installed"));
		assertEquals(true, ((Map<?,?>)r.get("a7_afterRelease")).get("fromReleased"));
	}

	@Test void a15b_shortcutBelongsToTheTableWithTheFocus() {
		var o = map("a10_owner");
		assertEquals(true, o.get("t2Prevented"));
		assertEquals("ID\tCustomer\tQty\tNote\n2\tBob\t-3\ta|b", o.get("t2Text"));
		assertEquals(false, o.get("outsidePrevented"));
		assertEquals(false, o.get("noTargetPrevented"));
		assertEquals(true, o.get("t1Prevented"));
		assertEquals("ID\tCustomer\tQty\tNote\n1\tAnn\t5\t'=1+1", o.get("t1Text"));
		assertEquals(false, map("a10_nested").get("prevented"));
		assertEquals(0, ((Number)map("a10_alreadyHandled").get("set")).intValue());
	}

	@Test void a15c_menusListboxesAndEmptyTextSelectionsKeepTheirOwnCopy() {
		var l = map("a10_layers");
		assertEquals(false, l.get("menu"));
		assertEquals(false, l.get("listbox"));
		assertEquals(false, l.get("emptySelection"));
	}

	@Test void a15d_unavailableSelectedRowsAreReported() {
		var s = map("a10_missingShortcut");
		assertEquals(true, s.get("prevented"));
		assertEquals(0, ((Number)s.get("set")).intValue());
		assertEquals("The selected row is not available.", s.get("toast"));
		assertEquals("2 selected rows are not available.", report().get("a10_missingButton"));
	}

	@Test void a15e_clipboardFailuresFallBackAndAreReported() {
		var sync = map("a10_throwsSync");
		assertEquals(1, ((Number)sync.get("exec")).intValue());
		assertEquals("Copied 1 row as TSV.", sync.get("toast"));
		var getter = map("a10_throwsGetter");
		assertEquals(1, ((Number)getter.get("exec")).intValue());
		assertEquals("Copied 1 row as TSV.", getter.get("toast"));
		var fallback = map("a10_throwsFallback");
		assertEquals("Copy failed. Use Download CSV instead.", fallback.get("toast"));
		assertEquals(true, fallback.get("error"));
	}

	@Test void a16_buttonNamesFollowSelectionAndMode() {
		var a = map("a8");
		assertEquals(Map.of("label", "Copy as TSV", "aria", "Copy as TSV (3 selected rows)"), a.get("tsvSel"));
		assertEquals(Map.of("label", "Copy as Markdown", "aria", "Copy as Markdown (3 selected rows)"), a.get("mdSel"));
		assertEquals(Map.of("label", "Download CSV", "aria", "Download CSV (3 selected rows)"), a.get("csvSel"));
		assertEquals(Map.of("label", "Copy as TSV", "aria", "Copy as TSV (1 selected row)"), a.get("one"));
		assertEquals(Map.of("label", "Copy as TSV", "aria", "Copy as TSV"), a.get("clientNone"));
		assertEquals(Map.of("label", "Copy page as TSV", "aria", "Copy page as TSV"), a.get("serverNone"));
		assertEquals(Map.of("label", "Download page as CSV", "aria", "Download page as CSV"), a.get("serverCsv"));
	}
}
