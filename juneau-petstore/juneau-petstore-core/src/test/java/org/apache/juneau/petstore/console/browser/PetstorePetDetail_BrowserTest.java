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
 * P4 in the real browser: the Summary pencil opens its inline editor, the row menu omits the inline-only actions,
 * a deal selects at nav depth 4, and a failed photo upload stays on the page with its error.  The pencil save and
 * a successful upload are in {@link PetstoreConsoleWrites_BrowserTest}.  The related list: a Deals-tab row's name link
 * opens that deal at depth 4.
 */
@Covers(value={"depth-4-nav","related-list"}, pages="/console/pets/1/deals")
@EnabledIfSystemProperty(named=PetstoreBrowser.GATE, matches="true", disabledReason=PetstoreBrowser.DISABLED)
class PetstorePetDetail_BrowserTest extends TestBase {

	@RegisterExtension
	static MicroserviceTestFixture server = PetstoreTestServer.fixture();

	private static final String CURRENT = "[...document.querySelectorAll('[data-juneau-nav-id][aria-current=\"page\"]')].map(a => a.getAttribute('data-juneau-nav-id'))";
	private static final String CHILD_ROWS = "document.querySelectorAll('.juneau-page-nav-children').length";
	private static final String PENCIL = "#pet-body [data-juneau-edit=\"rename\"]";
	private static final String MENU_ITEMS = "[...document.querySelectorAll('.juneau-view-action-item')].map(b => b.dataset.actionId)";

	// The PUT fails (a text file is not a photo); the form stays and shows the toolkit status line.  The form carries
	// the API's CSRF token, copied off the admin Photo page as the server stamps it, so the refusal is the resource's.
	private static final String UPLOAD_TEXT = """
		(async () => {
			const f = document.createElement('form');
			f.setAttribute('data-petstore-upload', '/petstore/pets/1/photo');
			f.innerHTML = '<input type="file"><button type="submit">Upload</button>';
			document.body.appendChild(f);
			const html = await fetch(location.pathname, { headers: { Authorization: 'Bearer petstore-admin', Accept: 'text/html' } }).then(r => r.text());
			f.setAttribute('data-petstore-csrf', /data-petstore-csrf="([0-9a-f]+)"/.exec(html)[1]);
			const dt = new DataTransfer();
			dt.items.add(new File(['not a photo'], 'notes.txt', { type: 'text/plain' }));
			f.querySelector('input').files = dt.files;
			f.querySelector('button').click();
		})()""";
	private static final String UPLOAD_STATUS = "document.querySelector('form[data-petstore-upload] [role=status]')?.textContent";

	private static final String RELATED = "#pet-deals-body";

	private static Map<String,Map<String,Object>> report;
	private static long petId, dealId;
	private static String petName;

	@BeforeAll
	static void probe() throws Exception {
		var base = PetstoreTestServer.awaitReady(server);
		var http = HttpClient.newHttpClient();
		var lines = http.send(HttpRequest.newBuilder(URI.create(base + "/petstore/deals/101/lines")).header("Accept", "application/json").build(), BodyHandlers.ofString());
		petId = new JsonList(lines.body()).getMap(0).getLong("petId");
		dealId = 101;
		var pet = http.send(HttpRequest.newBuilder(URI.create(base + "/petstore/pets/1")).header("Accept", "application/json").build(), BodyHandlers.ofString());
		petName = new JsonMap(pet.body()).getString("name");
		report = run("pet-detail", base, List.of(
			Map.of("name", "inline", "path", "/console/pets/1/summary",
				"actions", List.of(
					Map.of("waitFor", "document.querySelector('" + PENCIL + "')"),
					Map.of("click", PENCIL),
					Map.of("waitFor", "document.querySelector('#pet-body .juneau-edit-input')")),
				"queries", Map.of("current", CURRENT, "rows", CHILD_ROWS, "editing", "document.querySelector('#pet-body .juneau-edit-input').value")),
			Map.of("name", "menu", "path", "/console/pets/1/summary",
				"actions", List.of(
					Map.of("waitFor", "document.querySelector('#pet-body .juneau-view-action-trigger')"),
					Map.of("click", "#pet-body .juneau-view-action-trigger"),
					Map.of("waitFor", "document.querySelector('.juneau-view-action-item')")),
				"queries", Map.of("items", MENU_ITEMS)),
			Map.of("name", "deal", "waitUntil", "networkidle", "path", "/console/pets/" + petId + "/deals/" + dealId, "queries", Map.of("current", CURRENT, "rows", CHILD_ROWS)),
			Map.of("name", "upload-error", "waitUntil", "networkidle", "path", "/console/pets/1/photo", "allowFailedLoads", true,
				"actions", List.of(
					Map.of("evaluate", UPLOAD_TEXT),
					Map.of("waitFor", "(" + UPLOAD_STATUS + " || '').startsWith('Upload failed')")),
				"queries", Map.of("status", UPLOAD_STATUS, "path", "location.pathname")),
			Map.of("name", "related", "path", "/console/pets/" + petId + "/deals",
				"actions", List.of(
					Map.of("waitFor", "document.querySelector('" + RELATED + " tbody a[href$=\"/deals/" + dealId + "\"]')"),
					Map.of("click", RELATED + " tbody a[href$='/deals/" + dealId + "']"),
					Map.of("waitFor", "location.pathname.endsWith('/deals/" + dealId + "') && document.querySelector('#deal')")),
				"queries", Map.of("current", CURRENT, "deal", "document.querySelector('#deal').textContent"))));
	}

	@Test void a01_summaryIsDepthThree() {
		var c = assertClean(report, "inline");
		assertList(query(c, "current"), "pets", "p1", "summary");
		assertString("2", String.valueOf(query(c, "rows")));
	}

	@Test void a02_pencilOpensTheEditorOnTheName() {
		assertString(petName, query(assertClean(report, "inline"), "editing"));
	}

	@Test void a03_rowMenuOmitsTheInlineOnlyActions() {
		assertList(query(assertClean(report, "menu"), "items"), "sell");
	}

	@Test void a04_dealIsDepthFour() {
		var c = assertClean(report, "deal");
		assertList(query(c, "current"), "pets", "p" + petId, "deals", "d" + dealId);
		assertString("3", String.valueOf(query(c, "rows")));
	}

	@Test void a05_failedUploadShowsTheError() {
		var c = assertClean(report, "upload-error");
		assertContains("Upload failed (415)", query(c, "status"));
		assertString("/console/pets/1/photo", query(c, "path"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - related list
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_nameLinkOpensTheDealAtDepthFour() {
		var c = assertClean(report, "related");
		assertList(query(c, "current"), "pets", "p" + petId, "deals", "d" + dealId);
		assertContains("Stage", query(c, "deal"));
	}
}
