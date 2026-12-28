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

import java.net.*;
import java.net.http.*;
import java.net.http.HttpResponse.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.microservice.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.extension.*;

/**
 * The Deals row actions end to end in the real browser: Stage opens its server-built form dialog and redraws the row
 * into the new stage, Edit opens its form and sends the new name with its {@code PUT}, and Delete goes through the
 * petstore {@code typed} confirm renderer before it deletes.  The renderer's own rules are in
 * {@link PetstoreTypedConfirm_BrowserTest}.  The table's View Settings dialog offers only the tabs the page's
 * {@code columnConfig.tabs} names (a per-view tab restriction), not the ribbon's tabs.
 */
@Covers(value={"confirm-dialogs", "per-view-tab-restriction"}, pages="/console/deals")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstoreHooks_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	// Records every non-GET fetch the page makes, with its status and body.
	private static final String RECORD = "(() => { window.__writes = []; const f = window.fetch;"
		+ " window.fetch = async (u, o) => { const r = await f(u, o); const m = (o && o.method) || 'GET';"
		+ " if (m !== 'GET') window.__writes.push({url: String(u), method: m, status: r.status, sent: o.body || null, body: await r.clone().text()});"
		+ " return r; }; })()";
	private static final String DLG = "[role=dialog]";
	private static final String TYPED = "dialog.petstore-typed-confirm";
	private static final String MENU_ITEMS = "[...document.querySelectorAll('.juneau-view-action-item')].map(b => b.dataset.actionId)";

	// One far-future day for each deal, so the day directive leaves exactly that deal on the page.
	private static final String DAY_STAGE = "2033-03-01";
	private static final String DAY_EDIT = "2033-03-02";
	private static final String DAY_DELETE = "2033-03-03";

	private static String base;
	private static long staged, edited, deleted;
	private static Map<String,Map<String,Object>> report;

	private static Map<String,Object> wait(String js) {
		return Map.of("waitFor", js, "timeoutMs", 8000);
	}

	private static String row(long id) {
		return "#deals-body tr[data-juneau-row-id='" + id + "']";
	}

	private static String wrote(String method, long id) {
		return "(window.__writes || []).some(w => w.method === '" + method + "' && w.url.includes('/console/deals/" + id + "'))";
	}

	/** Opens a row's action menu and records which actions it offers. */
	private static List<Map<String,Object>> openMenu(long id) {
		return List.of(
			wait("document.querySelector(\"" + row(id) + " .juneau-view-action-trigger\")"),
			Map.of("evaluate", RECORD),
			Map.of("click", row(id) + " .juneau-view-action-trigger"),
			wait("document.querySelector('.juneau-view-action-item')"),
			Map.of("evaluate", "window.__menu = " + MENU_ITEMS));
	}

	@SafeVarargs
	private static List<Map<String,Object>> concat(List<Map<String,Object>> head, Map<String,Object>...tail) {
		var l = new ArrayList<>(head);
		l.addAll(List.of(tail));
		return l;
	}

	private static String page(String day) {
		return "/console/deals?state=day(" + day + ")";
	}

	@BeforeAll
	static void probe() throws Exception {
		base = PetstoreTestServer.awaitReady(server);
		staged = PetstoreTestServer.addDeal(base, null, "Hooks stage", DAY_STAGE);
		// A deal needs a line before it can leave the lead stage.
		PetstoreTestServer.consoleCall(base, "POST", "/console/deals/" + staged + "/lines", "{\"petId\":1,\"quantity\":1,\"unitPrice\":10}", null);
		edited = PetstoreTestServer.addDeal(base, null, "Hooks edit", DAY_EDIT);
		deleted = PetstoreTestServer.addDeal(base, null, "Hooks delete", DAY_DELETE);
		report = run("hooks", base, List.of(
			Map.of("name", "stage", "path", page(DAY_STAGE),
				"actions", concat(openMenu(staged),
					Map.of("click", ".juneau-view-action-item[data-action-id=stage]"),
					wait("document.querySelector('" + DLG + " [data-juneau-form-field=stage]')"),
					Map.of("evaluate", "window.__dialog = {title: document.querySelector('" + DLG + " .juneau-view-dialog-title').textContent,"
						+ " fields: [...document.querySelectorAll('" + DLG + " [data-juneau-form-field]')].map(f => f.getAttribute('data-juneau-form-field'))}"),
					Map.of("selectLabel", List.of(DLG + " [data-juneau-form-field=stage]", "Qualified")),
					Map.of("click", DLG + " .juneau-view-dialog-confirm"),
					wait(wrote("PUT", staged)),
					wait("document.querySelector(\"" + row(staged) + "\")?.textContent.toUpperCase().includes('QUALIFIED')")),
				"queries", Map.of("before", "window.__menu", "dialog", "window.__dialog", "writes", "window.__writes")),
			Map.of("name", "edit", "path", page(DAY_EDIT),
				"actions", concat(openMenu(edited),
					Map.of("click", ".juneau-view-action-item[data-action-id=edit]"),
					wait("document.querySelector('" + DLG + " [data-juneau-form-field=name]')"),
					Map.of("evaluate", "window.__dialog = {title: document.querySelector('" + DLG + " .juneau-view-dialog-title').textContent,"
						+ " fields: [...document.querySelectorAll('" + DLG + " [data-juneau-form-field]')].map(f => f.getAttribute('data-juneau-form-field'))}"),
					Map.of("fill", List.of(DLG + " [data-juneau-form-field=name]", "Hooks renamed")),
					Map.of("click", DLG + " .juneau-view-dialog-confirm"),
					wait(wrote("PUT", edited)),
					wait("document.querySelector(\"" + row(edited) + "\")?.textContent.includes('Hooks renamed')")),
				"queries", Map.of("dialog", "window.__dialog", "writes", "window.__writes")),
			Map.of("name", "delete", "path", page(DAY_DELETE),
				"actions", concat(openMenu(deleted),
					Map.of("click", ".juneau-view-action-item[data-action-id=delete]"),
					wait("document.querySelector('" + TYPED + "')"),
					Map.of("evaluate", "window.__label = document.querySelector('" + TYPED + " input').getAttribute('aria-label')"),
					Map.of("fill", List.of(TYPED + " input", String.valueOf(deleted))),
					Map.of("click", TYPED + " .petstore-typed-confirm-ok"),
					wait(wrote("DELETE", deleted)),
					wait("!document.querySelector(\"" + row(deleted) + "\")")),
				"queries", Map.of("label", "window.__label", "writes", "window.__writes")),
			Map.of("name", "settings", "path", "/console/deals",
				"actions", List.of(
					wait("document.querySelector('#deals-body .juneau-config-chooser-btn')"),
					Map.of("click", "#deals-body .juneau-config-chooser-btn"),
					wait("document.querySelector('.juneau-config-dialog [role=tab]')")),
				"queries", Map.of(
					"tabs", "[...document.querySelectorAll('.juneau-config-dialog [role=tab]')].map(t => t.textContent.trim())",
					"names", "[...document.querySelectorAll('.juneau-config-dialog [role=tab]')].map(t => t.dataset.tab)"))));
	}

	private static HttpResponse<String> get(String path) throws Exception {
		return HTTP.send(HttpRequest.newBuilder(URI.create(base + path)).header("Accept", "application/json").GET().build(), BodyHandlers.ofString());
	}

	@SuppressWarnings({
		"unchecked" // writes is a JSON array of {url, method, status, sent, body}.
	})
	private static Map<String,Object> theWrite(Map<String,Object> c, String method) {
		var w = ((List<Map<String,Object>>) query(c, "writes")).stream().filter(x -> method.equals(x.get("method"))).toList();
		assertSize(1, w);
		assertEquals(200, ((Number) w.get(0).get("status")).intValue(), () -> String.valueOf(w.get(0)));
		return w.get(0);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - stage dialog
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_theMenuOffersEditStageAndDeleteToAManager() {
		var c = assertClean(report, "stage");
		assertList(query(c, "before"), "edit", "stage", "delete");
	}

	@Test void a02_stageOpensTheServerForm() {
		assertBean(query(assertClean(report, "stage"), "dialog"), "title,fields", "Change stage of 'Hooks stage',[stage,lostReason]");
	}

	@Test void a03_stageRedrawsTheRow() throws Exception {
		theWrite(assertClean(report, "stage"), "PUT");
		assertString("QUALIFIED", new JsonMap(get("/petstore/deals/" + staged).body()).getString("stage"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - edit dialog
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_editOpensTheServerForm() {
		assertBean(query(assertClean(report, "edit"), "dialog"), "title,fields", "Edit 'Hooks edit',[name,contactId,expectedClose,priority]");
	}

	@Test void b02_editSendsTheNewName() throws Exception {
		var w = theWrite(assertClean(report, "edit"), "PUT");
		assertContains("Hooks renamed", w.get("sent"));
		assertString("Hooks renamed", new JsonMap(get("/petstore/deals/" + edited).body()).getString("name"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - typed confirm
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_deleteAsksForTheDealId() {
		assertString("Type " + deleted + " to confirm", query(assertClean(report, "delete"), "label"));
	}

	@Test void c02_deleteDeletesOnceConfirmed() throws Exception {
		theWrite(assertClean(report, "delete"), "DELETE");
		assertEquals(404, get("/petstore/deals/" + deleted).statusCode());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - View Settings tab restriction
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_viewSettingsOffersOnlyTheNamedTabs() {
		var c = assertClean(report, "settings");
		assertList(query(c, "tabs"), "View", "Sort");
		assertList(query(c, "names"), "view", "sort");
	}
}
