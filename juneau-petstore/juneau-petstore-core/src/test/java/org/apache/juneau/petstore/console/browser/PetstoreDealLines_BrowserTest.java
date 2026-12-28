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
package org.apache.juneau.petstore.console.browser;

import static org.apache.juneau.petstore.console.browser.PetstoreBrowser.*;
import static org.apache.juneau.bct.BctAssertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The deal lines in the real browser: a rep adds, edits and removes a line in the expanded row detail and both the
 * Lines footer and the deal's amount follow; a rep's 20% discount shows the pending pill, and a manager's
 * "Approve discount" clears the pill and leaves the deal's amount as it was.
 */
@Covers(value="inline-edit", pages={"/console/deals", "/console/deals/101/lines"})
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreDealLines_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String REP = "petstore-rep";
	private static final String MANAGER = "petstore-manager";
	private static final String DAY_REP = "2033-04-01";
	private static final String DAY_MANAGER = "2033-04-02";

	private static final String RECORD = "(() => { window.__writes = []; const f = window.fetch;"
		+ " window.fetch = async (u, o) => { const r = await f(u, o); const m = (o && o.method) || 'GET';"
		+ " if (m !== 'GET') window.__writes.push({url: String(u), method: m, status: r.status}); return r; }; })()";
	private static final String LINE_ROWS = "document.querySelectorAll('.juneau-view-detail-nested tbody tr[data-juneau-row-id]')";
	private static final String FOOTER = "(document.querySelector('.juneau-view-detail-nested tfoot.juneau-view-foot')?.textContent ?? '').replace(/\\s+/g, ' ').trim()";
	private static final String DLG = ".juneau-view-dialog";
	private static final String INPUT = ".juneau-edit-input";

	private static long repDeal, managerDeal;
	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 10000);
	}

	private static Map<String,Object> eval(String js) {
		return Map.of("evaluate", js);
	}

	/** JS: the deal's amount in its table row, read by the column whose header starts with "Amount". */
	private static String amount(long deal) {
		return "(() => { const i = [...document.querySelectorAll('#deals thead th')].findIndex(h => h.textContent.trim().startsWith('Amount'));"
			+ " const r = document.querySelector(\"#deals-body tr[data-juneau-row-id='" + deal + "']\"); return r && i >= 0 ? r.children[i].textContent.trim() : null; })()";
	}

	private static String wrote(String method, int count) {
		return "(window.__writes || []).filter(w => w.method === '" + method + "' && w.status === 200).length >= " + count;
	}

	/** Expands the deal's row detail and opens its Lines tab. */
	private static List<Map<String,Object>> openLines(long deal) {
		var toggle = "#deals-body tr[data-juneau-row-id='" + deal + "'] .juneau-view-detail-toggle";
		return List.of(
			wait("document.querySelector(\"" + toggle + "\")"),
			eval(RECORD),
			Map.of("click", toggle),
			wait("document.querySelectorAll('#deals-body [role=tab]').length >= 2"),
			Map.of("click", "#deals-body [role=tab] >> nth=1"),
			wait(LINE_ROWS + ".length > 0"),
			eval("window.__amount0 = " + amount(deal)),
			eval("window.__footer0 = " + FOOTER));
	}

	/** Types {@code value} into the inline editor opened by the pencil of {@code action}, then presses Enter. */
	private static List<Map<String,Object>> inline(String action, String value) {
		var pencil = ".juneau-view-detail-nested tbody tr[data-juneau-row-id] [data-juneau-edit=\"" + action + "\"]";
		return List.of(
			wait("document.querySelector('" + pencil + "')"),
			Map.of("click", pencil + " >> nth=0"),
			wait("document.querySelector('" + INPUT + "')"),
			Map.of("fill", List.of(INPUT, value)),
			Map.of("press", List.of(INPUT, "Enter")),
			wait("!document.querySelector('" + INPUT + "')"));
	}

	private static List<Map<String,Object>> join(List<Map<String,Object>> a, List<Map<String,Object>> b) {
		var l = new ArrayList<>(a);
		l.addAll(b);
		return l;
	}

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		repDeal = PetstoreTestServer.addDeal(base, REP, "Rep lines", DAY_REP);
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + repDeal + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":100}", REP);
		managerDeal = PetstoreTestServer.addDeal(base, REP, "Manager lines", DAY_MANAGER);
		var line = PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + managerDeal + "/lines", "{\"petId\":1,\"quantity\":2,\"unitPrice\":100,\"discountPct\":20}", REP);
		assertTrue(line.getMap("row").getBoolean("pendingApproval"), () -> "a rep's 20% discount awaits approval: " + line);

		var repHeaders = Map.of("Authorization", "Bearer " + REP);
		var managerHeaders = Map.of("Authorization", "Bearer " + MANAGER);

		var repActions = new ArrayList<>(openLines(repDeal));
		// Edit the quantity: the line total, the footer and the deal's amount follow.
		repActions.addAll(inline("edit-quantity", "3"));
		repActions.add(wait(wrote("PUT", 1)));
		repActions.add(wait(amount(repDeal) + " !== window.__amount0"));
		repActions.add(eval("window.__amount1 = " + amount(repDeal)));
		repActions.add(wait(FOOTER + " !== window.__footer0"));
		repActions.add(eval("window.__footer1 = " + FOOTER));
		// A 20% discount awaits a manager.
		repActions.addAll(inline("edit-discount", "20"));
		repActions.add(wait(wrote("PUT", 2)));
		repActions.add(wait("[..." + LINE_ROWS + "].some(r => /pending/i.test(r.textContent))"));
		repActions.add(eval("window.__pending = [..." + LINE_ROWS + "].map(r => r.textContent).join('|')"));
		// Add a second line through the row action, then remove it again.
		repActions.add(eval("window.__beforeAdd = " + FOOTER));
		repActions.add(Map.of("click", ".juneau-view-detail-nested tbody tr[data-juneau-row-id] .juneau-view-action-trigger >> nth=0"));
		repActions.add(wait("document.querySelector('.juneau-view-action-item[data-action-id=add-line]')"));
		repActions.add(Map.of("click", ".juneau-view-action-item[data-action-id=add-line]"));
		repActions.add(wait("document.querySelector('" + DLG + " [data-juneau-form-field=petId]')"));
		repActions.add(eval("(() => { const set = (n, v) => { const f = document.querySelector('" + DLG + " [data-juneau-form-field=' + n + ']'); f.value = v;"
			+ " f.dispatchEvent(new Event('input', {bubbles: true})); f.dispatchEvent(new Event('change', {bubbles: true})); };"
			+ " set('petId', '2'); set('quantity', '1'); set('unitPrice', '50'); })()"));
		repActions.add(Map.of("click", DLG + " .juneau-view-dialog-confirm"));
		repActions.add(wait(wrote("POST", 1)));
		repActions.add(wait(LINE_ROWS + ".length === 2"));
		repActions.add(eval("window.__twoLines = " + FOOTER));
		repActions.add(Map.of("click", ".juneau-view-detail-nested tbody tr[data-juneau-row-id]:has-text(\"50.00\") .juneau-view-action-trigger"));
		repActions.add(wait("document.querySelector('.juneau-view-action-item[data-action-id=remove]')"));
		repActions.add(Map.of("click", ".juneau-view-action-item[data-action-id=remove]"));
		repActions.add(wait("document.querySelector('" + DLG + " .juneau-view-dialog-confirm')"));
		repActions.add(Map.of("click", DLG + " .juneau-view-dialog-confirm"));
		repActions.add(wait(wrote("DELETE", 1)));
		repActions.add(wait(LINE_ROWS + ".length === 1"));
		repActions.add(wait(FOOTER + " === window.__beforeAdd"));

		var managerActions = new ArrayList<>(openLines(managerDeal));
		managerActions.add(eval("window.__pendingBefore = [..." + LINE_ROWS + "].map(r => r.textContent).join('|')"));
		managerActions.add(Map.of("click", ".juneau-view-detail-nested tbody tr[data-juneau-row-id] .juneau-view-action-trigger >> nth=0"));
		managerActions.add(wait("document.querySelector('.juneau-view-action-item[data-action-id=approve]')"));
		managerActions.add(Map.of("click", ".juneau-view-action-item[data-action-id=approve]"));
		managerActions.add(wait("document.querySelector('" + DLG + " .juneau-view-dialog-confirm')"));
		managerActions.add(eval("window.__prompt = document.querySelector('" + DLG + " .juneau-view-dialog-title').textContent"));
		managerActions.add(Map.of("click", DLG + " .juneau-view-dialog-confirm"));
		managerActions.add(wait(wrote("PUT", 1)));
		managerActions.add(wait("![..." + LINE_ROWS + "].some(r => /pending/i.test(r.textContent))"));

		report = run("deal-lines", base, List.of(
			Map.of("name", "rep", "path", "/console/deals?state=day(" + DAY_REP + ")", "headers", repHeaders,
				"actions", repActions,
				"queries", Map.of("amount0", "window.__amount0", "amount1", "window.__amount1", "footer0", "window.__footer0", "footer1", "window.__footer1",
					"pending", "window.__pending", "twoLines", "window.__twoLines", "beforeAdd", "window.__beforeAdd", "footerEnd", FOOTER, "amountEnd", amount(repDeal), "lines", LINE_ROWS + ".length")),
			Map.of("name", "manager", "path", "/console/deals?state=day(" + DAY_MANAGER + ")", "headers", managerHeaders,
				"actions", managerActions,
				"queries", Map.of("amount0", "window.__amount0", "pendingBefore", "window.__pendingBefore", "prompt", "window.__prompt",
					"amountEnd", amount(managerDeal), "rows", "[..." + LINE_ROWS + "].map(r => r.textContent).join('|')"))));
	}

	@Test void a01_editingTheQuantityMovesTheFooterAndTheAmount() {
		var c = assertClean(report, "rep");
		assertNotEquals(query(c, "footer0"), query(c, "footer1"));
		assertNotNull(query(c, "amount1"), "the deal row shows an amount");
		assertNotEquals(query(c, "amount0"), query(c, "amount1"));
		assertContains("300", String.valueOf(query(c, "footer1")));
	}

	@Test void a02_aRepDiscountOfTwentyPercentShowsThePendingPill() {
		assertTrue(String.valueOf(query(assertClean(report, "rep"), "pending")).toLowerCase().contains("pending"));
	}

	@Test void a03_addingALineMovesTheFooterAndRemovingItRestoresIt() {
		var c = assertClean(report, "rep");
		assertNotEquals(query(c, "pending"), query(c, "twoLines"));
		assertEquals(1, ((Number)query(c, "lines")).intValue());
		assertEquals(query(c, "beforeAdd"), query(c, "footerEnd"));
	}

	@Test void b01_aManagerApprovalClearsThePillAndKeepsTheAmount() {
		var c = assertClean(report, "manager");
		assertTrue(String.valueOf(query(c, "pendingBefore")).toLowerCase().contains("pending"));
		assertTrue(! String.valueOf(query(c, "rows")).toLowerCase().contains("pending"), () -> String.valueOf(query(c, "rows")));
		assertContains("Approve", String.valueOf(query(c, "prompt")));
		assertNotNull(query(c, "amountEnd"), "the deal row shows an amount");
		assertEquals(query(c, "amount0"), query(c, "amountEnd"));
	}
}
