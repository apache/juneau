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
package org.apache.juneau.petstore.console.deals;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.security.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * The Lines tab of a deal: the line table and its actions per role, the line writes and the rules they enforce, the
 * discount approval flow, and the live row a line write publishes.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsRest_Lines_Test extends TestBase {

	private static final String REP = "petstore-rep";
	private static final String MANAGER = "petstore-manager";
	private static final String VIEWER = "petstore-viewer";

	private static Pet stocked;
	private static final List<Long> ADDED_PETS = new ArrayList<>();

	@BeforeAll static void createPet() {
		stocked = addPet(new Pet().setName("Lines Test Pet").setSpecies(Species.DOG).setPrice(10f).setStatus(PetStatus.AVAILABLE).setStock(1000));
	}

	/** Adds a pet to the shared store and remembers it, so the class can remove it again. */
	private static Pet addPet(Pet pet) {
		var created = store().createPet(pet);
		ADDED_PETS.add(created.getId());
		return created;
	}

	@AfterAll static void removePets() {
		for (var id : ADDED_PETS)
			store().deletePet(id);
		ADDED_PETS.clear();
	}

	/** A lead owned by {@code owner} with one line of 1 x the stocked pet, no discount; its amount is 10. */
	private static Deal deal(String owner) {
		var contact = someContact();
		return store().createDeal(new Deal().setAccountId(contact.getAccountId()).setContactId(contact.getId()).setName("Lines " + owner).setOwner(owner),
			List.of(new DealLine().setPetId(stocked.getId()).setQuantity(1)), "console:" + owner, false);
	}

	/** A lead owned by rep01 whose line carries a 20% discount that a manager has approved. */
	private static Deal approvedDeal() {
		var contact = someContact();
		return store().createDeal(new Deal().setAccountId(contact.getAccountId()).setContactId(contact.getId()).setName("Lines approved").setOwner("rep01"),
			List.of(new DealLine().setPetId(stocked.getId()).setQuantity(1).setDiscountPct(20)), "mgr01", true);
	}

	private static DealLine firstLine(Deal d) {
		return store().linesByDeal(d.getId()).get(0);
	}

	private static String linesPath(Deal d) {
		return "/console/deals/" + d.getId() + "/lines";
	}

	/** The page's JSON without its {@code strings} delta, which lists every label the adopter bundle defines, shown or not. */
	private static String withoutStrings(JsonMap contract) {
		var copy = new JsonMap(contract);
		copy.remove("strings");
		return copy.toString();
	}

	private static String tableJson(String token) throws Exception {
		return assertPage(page(as(token), "/console/deals")).card("deals").getMap("table").toString();
	}

	private static JsonMap post(MockRestClient c, String path, String fields) throws Exception {
		return new JsonMap(c.post(path, "{\"fields\":" + fields + "}").contentType("application/json").run().getContent().asString());
	}

	private static boolean anyApprovable(JsonList rows) {
		for (var r : rows.elements(JsonMap.class))
			if (r.getBoolean("canApprove"))
				return true;
		return false;
	}

	private static int count(String text, String part) {
		var n = 0;
		for (var i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length()))
			n++;
		return n;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the page contract, the rows and the writes
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_columnsAndFooter() throws Exception {
		var d = deal("rep01");
		var json = assertPage(page(as(MANAGER), "/console/deals/" + d.getId() + "/lines")).isValid().contract().toString();
		for (var column : new String[] {"petName", "species", "quantity", "unitPrice", "discountPct", "approval", "lineTotal"})
			assertTrue(json.contains("\"" + column + "\""), column);
		assertTrue(json.contains("/console/pets/{petId}"), json);
		assertTrue(json.contains("currency:USD"), json);
		var detail = tableJson(MANAGER);
		assertTrue(detail.contains("deal-lines") && detail.contains("lineTotal") && detail.contains("dealId"), detail);
	}

	@Test void a02_actionsAbsentForViewer() throws Exception {
		var t = tableJson(VIEWER);
		for (var part : new String[] {"edit-quantity", "Remove line", "Approve discount", "Add another line"})
			assertFalse(t.contains(part), part);
		var d = deal("rep01");
		var json = withoutStrings(assertPage(page(as(VIEWER), "/console/deals/" + d.getId() + "/lines")).isValid().contract());
		for (var part : new String[] {"edit-quantity", "Remove line", "Approve discount", "add-line"})
			assertFalse(json.contains(part), part);
	}

	@Test void a03_actionsAbsentOnWonDeal() throws Exception {
		var won = seeded(DealStage.WON);
		var rows = new JsonList(as(MANAGER).get("/console/deals/" + won.getId() + "/lines/rows").run().assertStatus(200).getContent().asString());
		assertFalse(rows.isEmpty());
		for (var r : rows.elements(JsonMap.class)) {
			assertFalse(r.getBoolean("canEdit"));
			assertFalse(r.getBoolean("canApprove"));
		}
	}

	@Test void a04_addEditRemoveRecomputesAmount() throws Exception {
		var d = deal("rep01");
		var c = as(REP);
		var added = post(c, linesPath(d), "{\"petId\":\"" + stocked.getId() + "\",\"quantity\":\"2\"}");
		assertEquals("success", added.getString("outcome"));
		var id = added.getMap("row").getLong("id");
		assertEquals(30.0, store().getDeal(d.getId()).getAmount());
		assertEquals(2, store().getDeal(d.getId()).getLineCount());
		put(c, linesPath(d) + "/" + id, "{\"quantity\":\"3\"}");
		assertEquals(40.0, store().getDeal(d.getId()).getAmount());
		c.delete(linesPath(d) + "/" + id).run().assertStatus(200);
		assertEquals(10.0, store().getDeal(d.getId()).getAmount());
		assertEquals(1, store().getDeal(d.getId()).getLineCount());
	}

	@Test void a05_wonDealLineWriteIs409() throws Exception {
		var won = seeded(DealStage.WON);
		var line = store().linesByDeal(won.getId()).get(0);
		var c = as(MANAGER);
		var path = linesPath(won);
		c.put(path + "/" + line.getId(), "{\"fields\":{\"quantity\":\"7\"}}").contentType("application/json").run().assertStatus(409);
		c.post(path, "{\"fields\":{\"petId\":\"" + stocked.getId() + "\"}}").contentType("application/json").run().assertStatus(409);
		c.delete(path + "/" + line.getId()).run().assertStatus(409);
		c.put(path + "/" + line.getId() + "/approve", "{}").contentType("application/json").run().assertStatus(409);
	}

	@Test void a06_otherDealsLineIs404() throws Exception {
		var a = deal("rep01");
		var b = deal("rep01");
		var otherLine = firstLine(b).getId();
		var c = as(MANAGER);
		c.put(linesPath(a) + "/" + otherLine, "{\"fields\":{\"quantity\":\"7\"}}").contentType("application/json").run().assertStatus(404);
		c.delete(linesPath(a) + "/" + otherLine).run().assertStatus(404);
		c.put(linesPath(a) + "/" + otherLine + "/approve", "{}").contentType("application/json").run().assertStatus(404);
		c.put(linesPath(a) + "/999999999", "{\"fields\":{\"quantity\":\"7\"}}").contentType("application/json").run().assertStatus(404);
		assertEquals(1, firstLine(b).getQuantity());
	}

	/** Collects the frames the deals topic carries. */
	private static final class Sink implements FrameSink {
		final List<String> frames = new ArrayList<>();
		@Override public boolean offer(String frame) { return frames.add(frame); }
		@Override public void close(int code, String reason) { /* nothing to release */ }
		List<Map<?,?>> payloads(String key) {
			var out = new ArrayList<Map<?,?>>();
			for (var f : frames) {
				try {
					var m = BusFrames.decode(f);
					if (eq("pub", m.get("type")) && eq("petstore.deals", m.get("topic")) && eq(key, ((Map<?,?>)m.get("payload")).get("key")))
						out.add((Map<?,?>)m.get("payload"));
				} catch (Exception e) {
					throw new AssertionError(e);
				}
			}
			return out;
		}
	}

	private static Sink connect() throws Exception {
		Principal principal = () -> "jb";
		var req = (HttpServletRequest)Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getUserPrincipal" -> principal;
				case "toString" -> "FakeRequest";
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> method.getReturnType() == boolean.class ? (Object)false : method.getReturnType() == int.class ? (Object)0 : null;
			});
		var bus = new DealsRest().serverBus();
		var session = bus.openSession(req, JsonMap.of("v", 1, "bridge", "deals-feed", "transport", "sse", "downstream", List.of("petstore.deals"), "upstream", List.of()));
		var sink = new Sink();
		bus.connect(session, sink);
		sink.frames.clear();
		return sink;
	}

	private static final Set<String> VIEWER_FIELDS = Set.of("canEdit", "canChangeStage", "canReassign", "stageOptions");

	@Test void a07_lineWritePublishesDealRow() throws Exception {
		var d = deal("rep01");
		var key = String.valueOf(d.getId());
		var sink = connect();
		var c = as(REP);
		post(c, linesPath(d), "{\"petId\":\"" + stocked.getId() + "\",\"quantity\":\"2\"}");
		var ups = sink.payloads(key);
		assertEquals(1, ups.size());
		assertEquals("upsert", ups.get(0).get("op"));
		assertEquals(30.0, ((Number)((Map<?,?>)ups.get(0).get("row")).get("amount")).doubleValue());
		// The pushed frame carries the same row the table's /rows data endpoint serves for the deal.
		// Only the viewer-specific permission fields differ: the frame is the same for every viewer.
		var frameRow = (Map<?,?>)ups.get(0).get("row");
		var tableRow = row(c, d.getId());
		for (var e : tableRow.entrySet())
			if (! VIEWER_FIELDS.contains(e.getKey()))
				assertEquals(e.getValue(), frameRow.get(e.getKey()), "field " + e.getKey());
		assertTrue(tableRow.getBoolean("canEdit"));
		assertFalse((Boolean)frameRow.get("canEdit"));
		put(c, linesPath(d) + "/" + firstLine(d).getId(), "{\"quantity\":\"4\"}");
		assertEquals(2, sink.payloads(key).size());
		c.delete(linesPath(d) + "/" + firstLine(d).getId()).run().assertStatus(200);
		assertEquals(3, sink.payloads(key).size());
	}

	@Test void a08_actionsUseRefreshDetail() throws Exception {
		var manager = tableJson(MANAGER);
		var rep = tableJson(REP);
		assertTrue(manager.contains("\"onSuccess\":\"refreshDetail\""), manager);
		// three inline edits, remove and add on a rep's detail, plus the copy of add-line the related tab's "+ New" button carries;
		// a manager's also carries approve
		assertEquals(6, count(rep, "refreshDetail"), rep);
		assertEquals(7, count(manager, "refreshDetail"), manager);
	}

	@Test void a09_approveActionAbsentForRep() throws Exception {
		assertFalse(tableJson(REP).contains("Approve discount"));
		assertTrue(tableJson(MANAGER).contains("Approve discount"));
		var d = deal("rep01");
		assertFalse(withoutStrings(assertPage(page(as(REP), "/console/deals/" + d.getId() + "/lines")).isValid().contract()).contains("Approve discount"));
	}

	@Test void a10_repTwentyPercentIsPending() throws Exception {
		var d = deal("rep01");
		var row = post(as(REP), linesPath(d), "{\"petId\":\"" + stocked.getId() + "\",\"discountPct\":\"20\"}").getMap("row");
		assertTrue(row.getBoolean("pendingApproval"));
		assertEquals("PENDING", row.getString("approval"));
		assertFalse(row.getBoolean("canApprove"));
		assertEquals(1, store().getDeal(d.getId()).getPendingApprovals());
		assertEquals(1, row(as(REP), d.getId()).getInt("pendingApprovals"));
		var manager = new JsonList(as(MANAGER).get(linesPath(d) + "/rows").run().assertStatus(200).getContent().asString());
		assertTrue(anyApprovable(manager));
	}

	@Test void a11_managerApprovesThenWonSucceeds() throws Exception {
		var d = deal("rep01");
		var line = store().addLine(d.getId(), stocked.getId(), 1, null, 20.0, "console:rep01", false);
		var m = as(MANAGER);
		m.put(linesPath(d) + "/" + line.getId() + "/approve", "{}").contentType("application/json").run().assertStatus(200);
		assertTrue(store().getLine(d.getId(), line.getId()).isDiscountApproved());
		assertEquals(0, store().getDeal(d.getId()).getPendingApprovals());
		put(m, "/console/deals/" + d.getId() + "/stage", "{\"stage\":\"WON\"}");
		assertEquals(DealStage.WON, store().getDeal(d.getId()).getStage());
	}

	@Test void a11b_approvingALineWithNoDiscountIs409() throws Exception {
		var d = deal("rep01");
		var line = firstLine(d);
		as(MANAGER).put(linesPath(d) + "/" + line.getId() + "/approve", "{}").contentType("application/json").run().assertStatus(409);
		assertFalse(store().getLine(d.getId(), line.getId()).isDiscountApproved());
	}

	@Test void a11c_approvingAPendingLineTwiceGives409TheSecondTime() throws Exception {
		var d = deal("rep01");
		var line = store().addLine(d.getId(), stocked.getId(), 1, null, 20.0, "console:rep01", false);
		var m = as(MANAGER);
		var path = linesPath(d) + "/" + line.getId() + "/approve";
		m.put(path, "{}").contentType("application/json").run().assertStatus(200);
		m.put(path, "{}").contentType("application/json").run().assertStatus(409);
		assertTrue(store().getLine(d.getId(), line.getId()).isDiscountApproved());
	}

	@Test void a12_repApproveIs403() throws Exception {
		var d = deal("rep01");
		var line = store().addLine(d.getId(), stocked.getId(), 1, null, 20.0, "console:rep01", false);
		as(REP).put(linesPath(d) + "/" + line.getId() + "/approve", "{}").contentType("application/json").run().assertStatus(403);
		as(VIEWER).put(linesPath(d) + "/" + line.getId() + "/approve", "{}").contentType("application/json").run().assertStatus(403);
		assertTrue(store().getLine(d.getId(), line.getId()).isPendingApproval());
	}

	@Test void a13_repPriceChangeClearsApproval() throws Exception {
		var d = approvedDeal();
		var line = firstLine(d);
		assertTrue(line.isDiscountApproved());
		put(as(REP), linesPath(d) + "/" + line.getId(), "{\"unitPrice\":\"11\"}");
		var after = store().getLine(d.getId(), line.getId());
		assertFalse(after.isDiscountApproved());
		assertTrue(after.isPendingApproval());
	}

	@Test void a14_repQuantityChangeKeepsApproval() throws Exception {
		var d = approvedDeal();
		var line = firstLine(d);
		put(as(REP), linesPath(d) + "/" + line.getId(), "{\"quantity\":\"4\"}");
		var after = store().getLine(d.getId(), line.getId());
		assertEquals(4, after.getQuantity());
		assertTrue(after.isDiscountApproved());
		assertEquals("mgr01", after.getApprovedBy());
	}

	@Test void a16_quantityOnlyInlineEditKeepsApproval() throws Exception {
		var d = approvedDeal();
		var line = firstLine(d);
		var by = line.getApprovedBy();
		put(as(REP), linesPath(d) + "/" + line.getId(), "{\"quantity\":\"5\",\"unitPrice\":\"" + line.getUnitPrice() + "\",\"discountPct\":\"" + line.getDiscountPct() + "\"}");
		var after = store().getLine(d.getId(), line.getId());
		assertEquals(5, after.getQuantity());
		assertTrue(after.isDiscountApproved());
		assertEquals(by, after.getApprovedBy());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - other rules
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_ruleViolationsAre409AndBadInputIs400() throws Exception {
		var d = deal("rep01");
		var c = as(REP);
		var line = firstLine(d).getId();
		c.put(linesPath(d) + "/" + line, "{\"fields\":{\"discountPct\":\"101\"}}").contentType("application/json").run().assertStatus(409);
		c.put(linesPath(d) + "/" + line, "{\"fields\":{\"quantity\":\"0\"}}").contentType("application/json").run().assertStatus(409);
		c.put(linesPath(d) + "/" + line, "{\"fields\":{\"quantity\":\"x\"}}").contentType("application/json").run().assertStatus(400);
		c.post(linesPath(d), "{\"fields\":{\"quantity\":\"2\"}}").contentType("application/json").run().assertStatus(400);
		c.post(linesPath(d), "{\"fields\":{\"petId\":\"999999999\"}}").contentType("application/json").run().assertStatus(404);
		c.post("/console/deals/999999999/lines", "{\"fields\":{\"petId\":\"1\"}}").contentType("application/json").run().assertStatus(404);
	}

	@Test void b02_lastLineOfAQualifiedDealStays() throws Exception {
		var d = deal("rep01");
		put(as(REP), "/console/deals/" + d.getId() + "/stage", "{\"stage\":\"QUALIFIED\"}");
		as(REP).delete(linesPath(d) + "/" + firstLine(d).getId()).run().assertStatus(409);
		assertEquals(1, store().getDeal(d.getId()).getLineCount());
	}

	@Test void b03_otherRepAndViewerWritesAreRefused() throws Exception {
		var d = deal("rep01");
		var line = firstLine(d).getId();
		for (var token : new String[] {"petstore-rep-02", VIEWER}) {
			var c = as(token);
			c.put(linesPath(d) + "/" + line, "{\"fields\":{\"quantity\":\"9\"}}").contentType("application/json").run().assertStatus(403);
			c.delete(linesPath(d) + "/" + line).run().assertStatus(403);
			c.post(linesPath(d), "{\"fields\":{\"petId\":\"1\"}}").contentType("application/json").run().assertStatus(403);
			c.get(linesPath(d) + "/add-form").run().assertStatus(403);
		}
		assertEquals(1, firstLine(d).getQuantity());
	}

	@Test void b04_addFormOffersOnlyPetsInStock() throws Exception {
		var d = deal("rep01");
		var out = new Pet().setName("Lines Out Of Stock").setSpecies(Species.CAT).setPrice(5f).setStatus(PetStatus.AVAILABLE).setStock(0);
		addPet(out);
		var form = as(REP).get(linesPath(d) + "/add-form").run().assertStatus(200).getContent().asString();
		assertTrue(form.contains("Lines Test Pet (USD 10.00, "), form);
		assertFalse(form.contains("Lines Out Of Stock"), form);
	}

	@Test void b05_scopedRowsCarryTheCallerFlags() throws Exception {
		var d = deal("rep01");
		var rep = new JsonList(as(REP).get("/console/deals/lines/rows?dealId=" + d.getId()).run().assertStatus(200).getContent().asString());
		assertTrue(rep.getMap(0).getBoolean("canEdit"));
		var other = new JsonList(as("petstore-rep-02").get("/console/deals/lines/rows?dealId=" + d.getId()).run().assertStatus(200).getContent().asString());
		assertFalse(other.getMap(0).getBoolean("canEdit"));
	}
}
