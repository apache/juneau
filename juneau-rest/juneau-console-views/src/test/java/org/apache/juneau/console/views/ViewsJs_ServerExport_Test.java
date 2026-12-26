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

import java.util.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * The server-side filtered export client: the ribbon's server export buttons, the export envelope, the synchronous
 * download, the asynchronous job following, error handling and accessibility behavior.
 *
 * <p>
 * Drives {@code server-export.cjs}, which loads the renders, views and ribbon scripts into one sandbox over the DOM
 * shim with scripted fetch, event-source, URL and abort-controller fakes.  Runs when {@code node} is on
 * {@code PATH}, skipped otherwise.
 */
class ViewsJs_ServerExport_Test extends TestBase {

	private static final String LIMIT_MESSAGE = "120,431 rows match; export is limited to 100,000. Narrow the filters.";

	private static Map<?,?> report() {
		var r = NodeHarness.report("server-export.cjs", ViewsMixin.RENDERS_JS_RESOURCE, ViewsMixin.VIEWS_JS_RESOURCE,
			ViewsMixin.RIBBON_JS_RESOURCE);
		assumeTrue(r != null, "node not available or server-export.cjs not found - behavioral layer skipped");
		assertNull(r.get("harnessError"), () -> "harness error: " + r.get("harnessError"));
		return r;
	}

	/** Walks nested maps and lists: String keys index maps, Integer keys index lists. */
	private static Object at(Object root, Object... path) {
		var cur = root;
		for (var p : path) {
			if (cur instanceof Map<?,?> m) cur = m.get(p instanceof Integer ? String.valueOf(p) : p);
			else if (cur instanceof List<?> l) cur = l.get((Integer)p);
			else fail("cannot walk into " + cur + " with " + p);
		}
		return cur;
	}

	private static String str(Object root, Object... path) { return String.valueOf(at(root, path)); }

	private static List<?> list(Object root, Object... path) { return (List<?>)at(root, path); }

	private static void assertAll(List<?> values, Object expected, String what) {
		for (var v : values) assertEquals(expected, v, what);
	}

	private static String asText(Object o) { return String.valueOf(o); }

	// ---- a: ribbon items ----

	@Test void a00_harnessLoaded() {
		assertEquals(true, report().get("hasSeams"));
	}

	@Test void a01_serverItem_rendersOneButtonPerFormat() {
		var r = list(report(), "a01");
		assertEquals(3, r.size());
		assertEquals("Export CSV", str(r, 0, "text"));
		assertEquals("Export NDJSON", str(r, 1, "text"));
		assertEquals("Export JSON", str(r, 2, "text"));
		assertEquals("csv", str(r, 0, "format"));
		assertEquals("ndjson", str(r, 1, "format"));
		assertEquals("json", str(r, 2, "format"));
	}

	@Test void a01b_serverItem_buttonsCarryTheStandardAttributes() {
		var r = list(report(), "a01");
		for (var i = 0; i < 3; i++) {
			assertEquals("BUTTON", str(r, i, "tag"));
			assertEquals("button", str(r, i, "type"));
			assertEquals("true", str(r, i, "iconAriaHidden"));
			assertEquals("SPAN", str(r, i, "iconTag"));
			assertEquals(false, at(r, i, "disabled"));
			assertTrue(str(r, i, "classes").contains("jc-export-btn"));
		}
	}

	@Test void a02_bufferedItem_keepsTheButtonsPathAndItsDisabledState() {
		var r = report().get("a02");
		assertEquals(0, ((Number)at(r, "serverButtons")).intValue());
		assertEquals("export-copy", str(r, "buttons", 0, "id"));
		assertEquals("excel", str(r, "buttons", 1, "id"));
		assertEquals(true, at(r, "buttons", 1, "disabled"));
		assertEquals(1, ((Number)at(r, "e69")).intValue());
	}

	@Test void a03_serverAndButtonsItemsCoexist() {
		var r = report().get("a03");
		assertAll(list(r, "serverIds"), "export", "server export buttons carry the item id");
		assertEquals(3, list(r, "serverIds").size());
		assertTrue(list(r, "allIds").contains("export-copy"));
		assertEquals(4, list(r, "allIds").size());
	}

	@Test void a04_missingModeIsButtons_unknownModeLogsOnceAndRendersNothing() {
		var r = report().get("a04");
		assertEquals(List.of("export-copy"), at(r, "noModeButtons"));
		assertEquals(0, ((Number)at(r, "noModeErrors")).intValue());
		assertEquals(List.of("refresh"), at(r, "weirdButtons"));
		assertEquals(1, ((Number)at(r, "weirdModeErrors")).intValue());
		assertEquals(true, at(r, "weirdFlag"));
	}

	// ---- b: the envelope ----

	@Test void b01_envelope_formatVisibleColumnsAndUnlimitedLength() {
		var r = report().get("b01");
		assertEquals(1, ((Number)at(r, "count")).intValue());
		assertEquals("POST", str(r, "method"));
		assertEquals("/orders/export", str(r, "url"));
		assertEquals("csv", str(r, "format"));
		assertEquals(List.of("id", "name", "status"), at(r, "columns"));
		assertEquals(-1, ((Number)at(r, "length")).intValue());
		assertEquals(0, ((Number)at(r, "draw")).intValue());
		assertEquals(0, ((Number)at(r, "start")).intValue());
		assertEquals("foo", str(r, "search", "value"));
		assertEquals(2, ((Number)at(r, "order", 0, "column")).intValue());
		assertEquals("desc", str(r, "order", 0, "dir"));
		assertEquals("$contains(bar)", str(r, "colSearchValues", 2));
	}

	@Test void b02_syntheticAndHiddenColumnsAreOmitted() {
		var r = report().get("b02");
		assertEquals(List.of("id", "name", "status"), at(r, "columns"));
		assertEquals(6, ((Number)at(r, "requestColumnCount")).intValue(), "the request keeps every column slot");
	}

	@Test void b03_envelopeRequestEqualsTheTablesOwnRequest() {
		assertEquals(true, report().get("b03") instanceof Map<?,?> m ? m.get("equal") : null,
			() -> "own=" + at(report().get("b03"), "own") + "\nenvelope=" + at(report().get("b03"), "envelope"));
	}

	@Test void b04_ribbonColumnSearchesAreMergedIntoTheRequest() {
		var r = report().get("b04");
		assertEquals("open", str(r, "envStatusSearch"));
		assertEquals(str(r, "ownStatusSearch"), str(r, "envStatusSearch"));
		assertEquals("$contains(bar)", str(r, "envColumn2"));
		assertEquals(true, at(r, "statusSearchable"));
	}

	@Test void b05_urlParamsAndTokenHeaderMatchTheTablesOwnPost() {
		var r = report().get("b05");
		var tableUrl = str(r, "tableUrl");
		var exportUrl = str(r, "exportUrl");
		assertEquals(tableUrl.substring(tableUrl.indexOf('?')), exportUrl.substring(exportUrl.indexOf('?')));
		assertTrue(exportUrl.startsWith("/orders/export?"));
		assertEquals(at(r, "tableHeaders"), at(r, "exportRequestTokenHeaders"));
		assertEquals("tok-123", str(r, "exportRequestTokenHeaders", "X-Csrf-Token"));
		assertEquals("application/json", str(r, "contentType"));
		assertEquals("application/json", str(r, "accept"));
	}

	@Test void b06_unusableExportUrlDisablesTheButtonsAndLogsTheOriginCodeOnce() {
		var r = report().get("b06");
		assertEquals(false, at(r, "crossOriginUrlOk"));
		assertAll(list(r, "crossOriginDisabled"), true, "cross-origin url disables");
		assertAll(list(r, "missingUrlDisabled"), true, "missing url disables");
		assertAll(list(r, "standaloneDisabled"), true, "no runner disables");
		assertEquals(1, ((Number)at(r, "crossOriginErrors")).intValue());
		assertEquals(0, ((Number)at(r, "crossOriginFetches")).intValue());
		assertEquals("Export is not available here", str(r, "crossOriginTitles", 0));
	}

	@Test void b07_newCodesAppearOnceAndCollideWithNoOtherCode() {
		var r = report().get("b07");
		assertEquals(1, ((Number)at(r, "modeCount")).intValue());
		assertEquals(1, ((Number)at(r, "originCount")).intValue());
		assertEquals(1, ((Number)at(r, "modeAnyCount")).intValue());
		assertEquals(1, ((Number)at(r, "originAnyCount")).intValue());
		assertNotEquals(str(r, "mode"), str(r, "origin"));
		assertTrue(str(r, "mode").matches("E-JS-\\d+"));
		assertTrue(str(r, "origin").matches("E-JS-\\d+"));
	}

	// ---- c: sync ----

	@Test void c01_syncSavesTheBlobUnderTheServerFilename() {
		var r = report().get("c01");
		assertEquals(1, list(r, "anchors").size());
		assertEquals("orders-20261221-101500.csv", str(r, "anchors", 0, "download"));
		assertEquals("blob:fake/1", str(r, "anchors", 0, "href"));
		assertEquals("noopener", str(r, "anchors", 0, "rel"));
		assertEquals(List.of("blob:fake/1"), at(r, "revoked"));
		assertEquals(List.of("Exporting", "Export ready"), at(r, "announced"));
		assertEquals(0, ((Number)at(r, "anchorsInBody")).intValue(), "the temporary anchor is removed");
		assertEquals(false, at(r, "busyAfter"));
	}

	@Test void c02_unsafeServerFilenameFallsBackToTheSpecNameAndFormat() {
		assertEquals("orders.ndjson", str(report().get("c02"), "anchors", 0, "download"));
	}

	@Test void c03_busyDisablesEveryExportButtonThenClears() {
		var r = report().get("c03");
		for (var i = 0; i < 3; i++) {
			assertEquals(true, at(r, "during", i, "disabled"));
			assertEquals("true", str(r, "during", i, "busy"));
			assertEquals(false, at(r, "after", i, "disabled"));
			assertNull(at(r, "after", i, "busy"));
		}
	}

	@Test void c04_secondClickWhileBusyIsIgnored() {
		var r = report().get("c04");
		assertEquals(1, ((Number)at(r, "fetchesWhileBusy")).intValue());
		assertEquals(1, ((Number)at(r, "fetchesAfter")).intValue());
	}

	// ---- d: async ----

	@Test void d01_asyncShowsStartedToastWithCancel() {
		var r = report().get("d01");
		assertEquals("Export started: 120,431 rows", str(r, "toast", "text"));
		assertEquals(true, at(r, "toast", "hasCancel"));
		assertNull(at(r, "toast", "downloadHref"));
		assertEquals(1, ((Number)at(r, "sources")).intValue());
		assertEquals("/juneau-jobs/j1/stream", str(r, "esUrl"));
		assertEquals(List.of("Exporting", "Export started"), at(r, "announced"));
		assertAll(list(r, "busy"), true, "buttons stay busy while the job runs");
		assertEquals(true, at(r, "jobActive"));
	}

	@Test void d02_progressUpdatesTheToastWithoutSpammingTheLiveRegion() {
		var r = report().get("d02");
		assertEquals("Exporting rows 2000 of 120431", str(r, "toast", "text"));
		assertEquals(List.of("Exporting", "Export started"), at(r, "announcedAfterProgress"));
	}

	@Test void d03_downloadLinkOnlyForATrustedUrl() {
		var ok = report().get("d03a");
		assertEquals("/juneau-jobs/j1/download", str(ok, "toast", "downloadHref"));
		assertEquals("Export ready: 120,431 rows", str(ok, "toast", "text"));
		assertEquals(List.of("Exporting", "Export started", "Export ready, download link available"), at(ok, "announced"));
		assertAll(list(ok, "busy"), false, "busy clears at the end");
		assertEquals(true, at(ok, "sourceClosed"));
		var bad = list(report(), "d03b");
		assertEquals(3, bad.size());
		for (var i = 0; i < 3; i++) {
			assertNull(at(bad, i, "toast", "downloadHref"));
			assertEquals(0, ((Number)at(bad, i, "links")).intValue());
			assertEquals("Export failed: unexpected download address", str(bad, i, "toast", "text"));
			assertEquals("Export failed: unexpected download address", asText(list(bad, i, "announced").get(2)));
		}
	}

	@Test void d04_cancelPostsTheCancelUrlWithTheToken() {
		var r = report().get("d04");
		assertEquals("/juneau-jobs/j1/cancel", str(r, "url"));
		assertEquals("POST", str(r, "method"));
		assertEquals(List.of("X-Csrf-Token"), at(r, "requestTokenValue"));
		assertEquals(true, at(r, "cancelDisabled"), "the Cancel button disables itself after one press");
		assertEquals("Export cancelled", str(r, "toast", "text"));
		assertEquals(List.of("Exporting", "Export started", "Export cancelled"), at(r, "announced"));
		assertAll(list(r, "busy"), false, "buttons are enabled again");
		var noToken = report().get("d04b");
		assertEquals(1, ((Number)at(noToken, "fetches")).intValue(), "no cancel request without a security token");
		assertEquals("The cancel request was not sent; the export is still running.", asText(list(noToken, "announced").get(2)));
	}

	@Test void d05_endOfJobClearsBusyAndDestroyAbortsTheController() {
		var r = report().get("d05");
		assertEquals(true, at(r, "signalAborted"));
		assertEquals(true, at(r, "sourceClosed"));
		assertEquals(false, at(r, "busyAfter"));
		assertEquals(false, at(r, "jobActiveAfter"));
		assertEquals(true, at(r, "abortCleared"));
		assertEquals(true, at(r, "toastGone"));
		var failed = report().get("d05b");
		assertEquals("Export failed: disk full", str(failed, "toast", "text"));
		assertAll(list(failed, "busy"), false, "failed job clears busy");
		var noEs = report().get("d05c");
		assertEquals("Export failed: the progress stream ended early", str(noEs, "toast", "text"));
		assertAll(list(noEs, "busy"), false, "missing event source clears busy");
	}

	// ---- e: errors ----

	@Test void e01_clientErrorsShowTheServerMessage() {
		var r = report().get("e01");
		var expected = "Export failed: " + LIMIT_MESSAGE;
		for (var status : List.of("400", "413", "429")) {
			assertEquals(expected, str(r, status, "toast", "text"), status);
			assertEquals(List.of("Exporting", expected), at(r, status, "announced"), status);
			assertAll(list(r, status, "busy"), false, "busy clears after " + status);
		}
		assertEquals(expected, str(r, "plainText", "text"), "a plain-text body works too");
		assertTrue(((Number)at(r, "longLen")).intValue() <= "Export failed: ".length() + 301, "long messages are capped");
	}

	@Test void e02_serverErrorShowsOnlyTheStatus() {
		var r = report().get("e02");
		assertEquals("Export failed: HTTP 500", str(r, "toast", "text"));
		assertEquals(List.of("Exporting", "Export failed: HTTP 500"), at(r, "announced"));
		assertEquals(false, at(r, "bodyLeaked"));
		assertEquals("Export failed: unexpected response", str(r, "json200Toast", "text"));
		assertEquals(0, ((Number)at(r, "json200Anchors")).intValue());
	}

	@Test void e03_networkFailureAnnouncesAndClearsBusy() {
		var r = report().get("e03");
		assertEquals(List.of("Exporting", "Export failed: Failed to fetch"), at(r, "announced"));
		assertEquals("Export failed: Failed to fetch", str(r, "toast", "text"));
		assertAll(list(r, "busy"), false, "busy clears");
		assertEquals(false, at(r, "exportBusy"));
		var none = report().get("e03b");
		assertEquals(0, ((Number)at(none, "fetches")).intValue());
		assertEquals(List.of("Export failed: no columns to export"), at(none, "announced"));
	}

	// ---- f: accessibility and hardening ----

	@Test void f01_focusMovesToTheDownloadLinkOnlyAfterAKeyboardStart() {
		var r = report().get("f01");
		assertEquals(true, at(r, "keyboardFlag"));
		assertEquals(true, at(r, "keyboardFocused"));
		assertEquals(false, at(r, "mouseFlag"));
		assertEquals(true, at(r, "mouseFocusUnchanged"));
	}

	// ---- g: review follow-ups ----

	@Test void g01_aClearedSortIsNotSent() {
		var order = list(report(), "g01");
		assertEquals(1, order.size());
		assertEquals("asc", str(order, 0, "dir"));
	}

	@Test void g02_aCancelFailureAfterSuccessKeepsTheDownloadLink() {
		assertEquals("/juneau-jobs/j1/download", str(report(), "g02", "toast", "downloadHref"));
	}

	@Test void g02b_aCancelFailureWhileRunningKeepsTheToastAndLetsCancelBeRetried() {
		var r = report();
		assertEquals(true, at(r, "g02b", "cancelEnabled"));
		assertEquals(true, at(r, "g02b", "toast", "hasCancel"));
	}

	@Test void g03_completionDoesNotReenableAButtonTheApplicationDisabled() {
		var r = report();
		assertAll(list(r, "g03", "during"), true, "busy disables every button");
		assertEquals(List.of(false, true, false), list(r, "g03", "after"));
	}

	@Test void g04_focusIsNotStolenWhenTheUserMovedOn() {
		assertEquals(true, at(report(), "g04", "focusStayed"));
	}

	@Test void g05_anUndismissedDownloadLinkSurvivesANewExportAndARebuild() {
		var r = report();
		assertEquals(1, ((Number)at(r, "g05", "keptAfterSecondStartAndRebuildRelease")).intValue());
		assertEquals(0, ((Number)at(r, "g05", "afterFinalTeardown")).intValue());
	}

	@Test void f02_toastTextIsPlainText() {
		var r = report().get("f02");
		assertEquals("Export failed: <img src=x onerror=alert(1)>", str(r, "text"));
		assertEquals(0, ((Number)at(r, "imgCount")).intValue());
		assertEquals(List.of("SPAN", "BUTTON"), at(r, "toastChildTags"));
		assertEquals("Exporting <img src=x onerror=alert(1)>", str(r, "progressText"));
	}

	@Test void f03_theTablesOwnRequestIsUnchangedByTheRefactor() {
		var r = report().get("f03");
		assertEquals(true, at(r, "same"));
		assertEquals("open", str(r, "statusValue"));
		assertEquals(true, at(r, "statusSearchable"));
		assertEquals("$gt(1)", str(r, "idValue"));
		assertEquals(2, ((Number)at(r, "drawKept")).intValue());
		assertEquals(10, ((Number)at(r, "lengthKept")).intValue());
		assertEquals(true, at(r, "hasUrlHeaderHook"));
	}
}
