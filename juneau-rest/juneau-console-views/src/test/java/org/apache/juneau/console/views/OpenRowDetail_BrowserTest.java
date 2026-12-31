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

import static org.apache.juneau.console.views.ConsoleBrowserFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;

/** {@code JuneauViews.openRowDetail} in Chromium: the detail opens in a modal dialog, closes on Escape and refuses an unknown source. */
@EnabledIfSystemProperty(named=ConsoleBrowserFixture.GATE, matches="true",
	disabledReason="JS-execution harness is opt-in; run with `mvn -Pjs-tests -pl juneau-rest/juneau-console-views -am test` from the repo root")
class OpenRowDetail_BrowserTest extends org.apache.juneau.TestBase {

	private static final String PAGE = """
		{"contractVersion":"1","title":"Pets","cards":[
		 {"id":"t1","type":"datatables","table":{
		   "rows":[{"id":"p1","name":"Rex","species":"dog"},{"id":"p2","name":"Tom","species":"cat"}],
		   "columns":[{"key":"id","label":"Id"},{"key":"name","label":"Name"},{"key":"species","label":"Species"}],
		   "detail":{"mode":"inline","title":"Pet {id}","tabs":[
		     {"id":"main","kind":"fields","title":"Main","fields":["name","species"]}]}}}]}
		""";

	private static final String PROBE = """
		(async function () {
		  var p = window.__probe = window.__probe || {};
		  try {
		    var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };
		    var src = document.querySelector('#t1-body');
		    var btn = document.createElement('button'); btn.id = 'back'; document.body.appendChild(btn); btn.focus();
		    await window.JuneauViews.openRowDetail(src, 'p1', { returnFocus: btn });
		    for (var i = 0; i < 100 && !document.querySelector('dialog.juneau-detail-dialog .juneau-view-detail-field'); i++) await wait(50);
		    var d = document.querySelector('dialog.juneau-detail-dialog');
		    p.open = !!d && d.open;
		    p.modal = !!d && d.matches(':modal');
		    p.labelledBy = d && d.getAttribute('aria-labelledby');
		    p.labelTarget = !!(p.labelledBy && document.getElementById(p.labelledBy));
		    p.fieldCount = d ? d.querySelectorAll('.juneau-view-detail-field').length : -1;
		    p.rowId = d && d.querySelector('[data-juneau-row-id]').getAttribute('data-juneau-row-id');
		    d.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
		    await wait(50);
		    p.dialogsAfterEsc = document.querySelectorAll('dialog.juneau-detail-dialog').length;
		    p.focusBack = document.activeElement && document.activeElement.id;
		    try { await window.JuneauViews.openRowDetail(document.body, 'p1', {}); p.unknown = 'resolved'; }
		    catch (e) { p.unknown = String(e.message); }
		    p.done = true;
		  } catch (e) { p.err = String(e && e.stack || e); }
		})();
		""";

	private static Map<String,Map<String,Object>> report;

	@BeforeAll
	static void run() throws Exception {
		var views = viewsPack();
		report = ConsoleBrowserFixture.create("open-row-detail")
			.page("dlg", ORIGIN + "/dlg", contractPage(PAGE, "", "", views))
			.waitFor("#t1-body tbody td.sorting_1")
			.eval(PROBE)
			.waitFor("body")
			.run();
	}

	private static Map<String,Object> p() {
		var r = report.get("dlg");
		assertNoShellErrors(r);
		var p = probe(r);
		assertEquals(Boolean.TRUE, p.get("done"), () -> p.get("err") + " " + p);
		return p;
	}

	@Test void a01_opensAModalDialogWithTheDetail() {
		var p = p();
		assertEquals(Boolean.TRUE, p.get("open"), p::toString);
		assertEquals(Boolean.TRUE, p.get("modal"), p::toString);
		assertEquals(Boolean.TRUE, p.get("labelTarget"), p::toString);
		assertEquals("p1", p.get("rowId"), p::toString);
		assertEquals(2, ((Number)p.get("fieldCount")).intValue(), p::toString);
	}

	@Test void a02_escapeClosesAndReturnsFocus() {
		var p = p();
		assertEquals(0, ((Number)p.get("dialogsAfterEsc")).intValue(), p::toString);
		assertEquals("back", p.get("focusBack"), p::toString);
	}

	@Test void a03_unknownSourceRejectsLoudly() {
		var p = p();
		assertTrue(String.valueOf(p.get("unknown")).contains("not inside a Juneau view card"), p::toString);
	}
}
