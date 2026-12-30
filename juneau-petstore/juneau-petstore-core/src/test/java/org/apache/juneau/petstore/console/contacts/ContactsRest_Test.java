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
package org.apache.juneau.petstore.console.contacts;

import static org.apache.juneau.bct.BctAssertions.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.security.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * The contacts page endpoints: the cached rows, the live-row frames a write publishes, the rep-own write checks, and
 * the delete rules.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class ContactsRest_Test extends TestBase {

	private static final String TOPIC = "petstore.contacts";

	private static MockRestClient client() {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	private static MockRestClient as(String token) {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer " + token).build();
	}

	private static PetStore store() {
		return PetstoreConsoleFixture.store();
	}

	private static HttpServletRequest req(String name) {
		Principal principal = name == null ? null : () -> name;
		return (HttpServletRequest)Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getUserPrincipal" -> principal;
				case "toString" -> "FakeRequest";
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> method.getReturnType() == boolean.class ? (Object)false : method.getReturnType() == int.class ? (Object)0 : null;
			});
	}

	private static final class Sink implements FrameSink {
		final List<String> frames = new ArrayList<>();
		@Override public boolean offer(String frame) { return frames.add(frame); }
		@Override public void close(int code, String reason) { /* nothing to release */ }
		List<Map<?,?>> payloads() {
			var out = new ArrayList<Map<?,?>>();
			for (var f : frames) {
				try {
					var m = BusFrames.decode(f);
					if (eq("pub", m.get("type")) && eq(TOPIC, m.get("topic")))
						out.add((Map<?,?>)m.get("payload"));
				} catch (Exception e) {
					throw new AssertionError(e);
				}
			}
			return out;
		}
	}

	private static Sink connect() throws Exception {
		return connect("jb");
	}

	private static Sink connect(String principal) throws Exception {
		var bus = new ContactsRest().serverBus();
		var session = bus.openSession(req(principal), JsonMap.of("v", 1, "bridge", "contacts-feed", "transport", "sse", "downstream", List.of(TOPIC), "upstream", List.of()));
		var sink = new Sink();
		bus.connect(session, sink);
		sink.frames.clear();
		return sink;
	}

	/** A stored contact owned by the given user. */
	private static Contact ownedBy(String owner) {
		return store().getContacts().stream().filter(c -> eq(owner, c.getOwner())).findFirst().orElseThrow();
	}

	private static String newContact(String last) {
		return "{\"fields\":{\"accountId\":\"1\",\"firstName\":\"Pat\",\"lastName\":\"" + last + "\",\"email\":\"pat@example.org\",\"status\":\"ACTIVE\"}}";
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the cached rows
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_cachedRowsCoverEveryContact() throws Exception {
		var rows = new JsonList(client().get("/console/contacts/rows").run().assertStatus(200).getContent().asString());
		// Other tests in this class add contacts to the shared store, so the count can only be bounded below by the seed total.
		assertTrue(rows.size() >= SeedScale.SMALL.contacts());
		assertSize(store().getContacts().size(), rows);
		var head = new JsonMap(client().get("/console/contacts/cache/head").run().assertStatus(200).getContent().asString());
		assertEquals(rows.size(), head.getInt("rows"));
	}

	@Test void a02_rowsCarryTheAccountNameAndTheEditFlag() throws Exception {
		var mgr = new JsonList(as("petstore-manager").get("/console/contacts/rows").run().assertStatus(200).getContent().asString());
		for (var row : mgr.elements(JsonMap.class)) {
			assertNotNull(row.getString("accountName"));
			assertEquals(true, row.getBoolean("canEdit"));
		}
		var own = ownedBy("rep01");
		for (var row : new JsonList(as("petstore-rep").get("/console/contacts/rows").run().assertStatus(200).getContent().asString()).elements(JsonMap.class))
			assertEquals(eq("rep01", row.getString("owner")), row.getBoolean("canEdit"), "contact " + row.getLong("id") + " (own " + own.getId() + ")");
	}

	@Test void a03_serverFallbackQueryFiltersByStatus() throws Exception {
		var body = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"status\",\"search\":{\"value\":\"$eq(INACTIVE)\"}}]}";
		var r = new JsonMap(client().post("/console/contacts/query", body).contentType("application/json").run().assertStatus(200).getContent().asString());
		for (var row : r.getList("data").elements(JsonMap.class))
			assertEquals("INACTIVE", row.getString("status"));
		client().post("/console/contacts/query", "{\"draw\":4,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"status\",\"search\":{\"value\":\"$nope(x)\"}}]}")
			.contentType("application/json").run().assertStatus(200).assertContent().isContains("\"draw\":4", "\"error\":");
	}

	@Test void a04_thePageIsCachedAndSubscribedToTheTopic() throws Exception {
		var json = assertPage(PetstoreConsoleFixture.page(client(), "/console/contacts")).isValid().contract().toString();
		assertTrue(json.contains("cached"), json);
		assertTrue(json.contains(TOPIC), json);
		assertTrue(json.contains("contacts-feed"), json);
	}

	@Test void a05_theTabFeedsMatchTheIndexes() throws Exception {
		var c = client();
		for (var id : new long[] {1L, 2L, 3L}) {
			assertEquals(store().dealsByContact(id).size(), new JsonList(c.get("/console/contacts/deals/rows?contactId=" + id).run().assertStatus(200).getContent().asString()).size());
			assertEquals(store().activitiesByContact(id).size(), new JsonMap(c.get("/console/contacts/" + id + "/activities/timeline").run().assertStatus(200).getContent().asString()).getInt("total"));
		}
		c.get("/console/contacts/deals/rows?contactId=99999999").run().assertStatus(404);
		c.get("/console/contacts/99999999/activities/timeline").run().assertStatus(404);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - writes
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_anEditPublishesAnUpsertOnTheSyncTopic() throws Exception {
		var own = ownedBy("rep01");
		var sink = connect();
		as("petstore-rep").put("/console/contacts/" + own.getId(), "{\"fields\":{\"title\":\"Head of Testing\"}}").contentType("application/json").run().assertStatus(200);
		var key = String.valueOf(own.getId());
		var ups = sink.payloads().stream().filter(p -> eq("upsert", p.get("op")) && eq(key, p.get("key"))).toList();
		assertEquals(1, ups.size());
		var row = (Map<?,?>)ups.get(0).get("row");
		assertEquals("Head of Testing", row.get("title"));
		assertEquals("\u2022\u2022\u2022@example.org", row.get("email"), "live frames never carry the real email");
	}

	private static Map<?,?> editFrameFor(String principal, String token, Contact own, String title) throws Exception {
		var sink = connect(principal);
		as(token).put("/console/contacts/" + own.getId(), "{\"fields\":{\"title\":\"" + title + "\"}}").contentType("application/json").run().assertStatus(200);
		var key = String.valueOf(own.getId());
		var ups = sink.payloads().stream().filter(p -> eq("upsert", p.get("op")) && eq(key, p.get("key"))).toList();
		assertEquals(1, ups.size(), principal);
		var row = (Map<?,?>)ups.get(0).get("row");
		assertEquals(title, row.get("title"));
		return row;
	}

	@Test void b01a_theOwningRepsFrameCarriesRealValuesAndTheEditFlag() throws Exception {
		var own = ownedBy("rep01");
		for (var principal : List.of("rep01", "console:rep01")) {
			var row = editFrameFor(principal, "petstore-rep", own, "Own " + principal);
			assertEquals(own.getEmail(), row.get("email"), principal);
			assertEquals(own.getPhone(), row.get("phone"), principal);
			assertEquals(true, row.get("canEdit"), principal);
		}
	}

	@Test void b01b_anotherRepSeesRealValuesButCannotEdit() throws Exception {
		var own = ownedBy("rep01");
		var row = editFrameFor("rep02", "petstore-rep", own, "Seen by rep02");
		assertEquals(own.getEmail(), row.get("email"));
		assertEquals(own.getPhone(), row.get("phone"));
		assertEquals(false, row.get("canEdit"));
	}

	@Test void b01c_aViewerSeesMaskedValuesAndCannotEdit() throws Exception {
		var row = editFrameFor("viewer", "petstore-rep", ownedBy("rep01"), "Seen by viewer");
		assertEquals(ContactView.MASKED_EMAIL, row.get("email"));
		assertEquals(ContactView.MASKED_PHONE, row.get("phone"));
		assertEquals(false, row.get("canEdit"));
	}

	@Test void b01d_aManagerSeesRealValuesAndCanEdit() throws Exception {
		var own = ownedBy("rep01");
		var row = editFrameFor("mgr01", "petstore-rep", own, "Seen by manager");
		assertEquals(own.getEmail(), row.get("email"));
		assertEquals(true, row.get("canEdit"));
	}

	@Test void b01e_anAnonymousSubscriberFollowsTheUnsecuredDefault() throws Exception {
		// With petstore.secure off an anonymous caller holds the manager role, exactly as /rows treats it.
		var own = ownedBy("rep01");
		var row = editFrameFor(null, "petstore-rep", own, "Seen by anonymous");
		assertEquals(own.getEmail(), row.get("email"));
		assertEquals(true, row.get("canEdit"));
	}

	@Test void b02_anEditWritesAChangeActivity() throws Exception {
		var own = ownedBy("rep01");
		var before = store().activitiesByContact(own.getId()).size();
		as("petstore-rep").put("/console/contacts/" + own.getId(), "{\"fields\":{\"title\":\"Director of Testing\"}}").contentType("application/json").run().assertStatus(200);
		var after = store().activitiesByContact(own.getId());
		assertEquals(before + 1, after.size());
		assertTrue(after.stream().anyMatch(a -> a.getKind() == ActivityKind.CHANGE && a.getSubject().contains("title")));
	}

	@Test void b03_aRepCannotEditAnotherRepsContact() throws Exception {
		var other = ownedBy("rep02");
		as("petstore-rep").put("/console/contacts/" + other.getId(), "{\"fields\":{\"title\":\"Nope\"}}").contentType("application/json").run().assertStatus(403);
		assertNotEquals("Nope", store().getContact(other.getId()).getTitle());
		as("petstore-rep").delete("/console/contacts/" + other.getId()).run().assertStatus(403);
		as("petstore-rep").get("/console/contacts/form?id=" + other.getId()).run().assertStatus(403);
	}

	@Test void b04_aRepCannotReassignAContactToAnotherRep() throws Exception {
		var own = ownedBy("rep01");
		as("petstore-rep").put("/console/contacts/" + own.getId(), "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(403);
		assertEquals("rep01", store().getContact(own.getId()).getOwner());
		as("petstore-manager").put("/console/contacts/" + own.getId(), "{\"fields\":{\"owner\":\"rep01\"}}").contentType("application/json").run().assertStatus(200);
	}

	@Test void b05_viewerWritesAre403AndUnknownContactsAre404() throws Exception {
		as("petstore-viewer").post("/console/contacts", newContact("Viewer")).contentType("application/json").run().assertStatus(403);
		as("petstore-viewer").put("/console/contacts/1", "{}").contentType("application/json").run().assertStatus(403);
		as("petstore-manager").put("/console/contacts/99999999", "{}").contentType("application/json").run().assertStatus(404);
		as("petstore-manager").delete("/console/contacts/99999999").run().assertStatus(404);
	}

	@Test void b06_aRepCreatesAContactItOwns() throws Exception {
		var r = new JsonMap(as("petstore-rep").post("/console/contacts", newContact("Created")).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = r.getMap("row").getLong("id");
		assertEquals("rep01", store().getContact(id).getOwner());
		assertEquals("pat@example.org", store().getContact(id).getEmail());
	}

	@Test void b07_aCreateWithoutAFirstOrLastNameIs400() throws Exception {
		as("petstore-manager").post("/console/contacts", "{\"fields\":{\"accountId\":\"1\",\"firstName\":\"Pat\"}}").contentType("application/json").run().assertStatus(400);
		as("petstore-manager").post("/console/contacts", "{\"fields\":{\"accountId\":\"abc\",\"firstName\":\"Pat\",\"lastName\":\"X\"}}").contentType("application/json").run().assertStatus(400);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - delete
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_deletingAContactWithDealsIs409() throws Exception {
		var withDeals = store().getContacts().stream().filter(c -> ! store().dealsByContact(c.getId()).isEmpty()).findFirst().orElseThrow();
		as("petstore-manager").delete("/console/contacts/" + withDeals.getId()).run().assertStatus(409);
		assertNotNull(store().getContact(withDeals.getId()));
	}

	@Test void c02_deletingAContactWithoutDealsRemovesItsActivitiesAndPublishesARemove() throws Exception {
		var r = new JsonMap(as("petstore-manager").post("/console/contacts", newContact("Doomed")).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = r.getMap("row").getLong("id");
		store().addActivity(new Activity().setKind(ActivityKind.NOTE).setSubject("A note").setAccountId(1L).setContactId(id), "test");
		assertFalse(store().activitiesByContact(id).isEmpty());
		var sink = connect();
		as("petstore-manager").delete("/console/contacts/" + id).run().assertStatus(200);
		assertNull(store().getContact(id));
		assertTrue(store().activitiesByContact(id).isEmpty());
		var key = String.valueOf(id);
		assertEquals(1, sink.payloads().stream().filter(p -> eq("remove", p.get("op")) && eq(key, p.get("key"))).count());
		as("petstore-manager").get("/console/contacts/" + id + "/activities/timeline").run().assertStatus(404);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// e - catching up after a gap
	//-----------------------------------------------------------------------------------------------------------------

	/** The callers whose catch-up rows must match their {@code /rows}: manager, owning rep, other rep, viewer and anonymous. */
	private static final List<String> CALLERS = Arrays.asList("petstore-manager", "petstore-rep", "petstore-rep-02", "petstore-viewer", null);

	private static MockRestClient asOrAnonymous(String token) {
		return token == null ? client() : as(token);
	}

	private static String watermark() throws Exception {
		return new JsonMap(client().get("/console/contacts/cache/head").run().assertStatus(200).getContent().asString()).getString("watermark");
	}

	/** The parsed NDJSON lines of a catch-up call. */
	private static List<JsonMap> since(String token, String watermark) throws Exception {
		var body = asOrAnonymous(token).get("/console/contacts/cache/since?watermark=" + watermark).run().assertStatus(200).getContent().asString();
		var out = new ArrayList<JsonMap>();
		for (var line : body.split("\n"))
			if (! line.isBlank())
				out.add(new JsonMap(line));
		return out;
	}

	/** The ops of a catch-up call that name a key, in order. */
	private static List<JsonMap> opsFor(String token, String watermark, String key) throws Exception {
		return since(token, watermark).stream().filter(l -> eq("upsert", l.getString("op")) || eq("remove", l.getString("op"))).filter(l -> eq(key, l.getString("key"))).toList();
	}

	private static JsonMap rowsRow(String token, String key) throws Exception {
		for (var r : new JsonList(asOrAnonymous(token).get("/console/contacts/rows").run().assertStatus(200).getContent().asString()).elements(JsonMap.class))
			if (eq(key, String.valueOf(r.getLong("id"))))
				return r;
		return null;
	}

	private static String createFor(String owner, String last) throws Exception {
		var body = "{\"fields\":{\"accountId\":\"1\",\"firstName\":\"Gap\",\"lastName\":\"" + last + "\",\"email\":\"gap@example.org\",\"phone\":\"555-0100\",\"owner\":\"" + owner + "\",\"status\":\"ACTIVE\"}}";
		var r = new JsonMap(as("petstore-manager").post("/console/contacts", body).contentType("application/json").run().assertStatus(200).getContent().asString());
		return String.valueOf(r.getMap("row").getLong("id"));
	}

	/** The row the caller's cached copy holds for a key after a snapshot, or <jk>null</jk>. */
	private static JsonMap snapshotRow(String token, String key) throws Exception {
		var body = asOrAnonymous(token).get("/console/contacts/cache/snapshot").run().assertStatus(200).getContent().asString();
		for (var line : body.split("\n")) {
			if (line.isBlank())
				continue;
			var m = new JsonMap(line);
			if (eq(key, String.valueOf(m.get("id"))))
				return m;
		}
		return null;
	}

	/** Every field the catch-up row carries equals the same field of {@code /rows} and of the snapshot for that caller. */
	private static void assertSameRow(String token, JsonMap caughtUp, String key) throws Exception {
		var live = rowsRow(token, key);
		var snap = snapshotRow(token, key);
		assertNotNull(live, "no /rows row for " + token);
		assertNotNull(snap, "no snapshot row for " + token);
		assertFalse(caughtUp.getMap("row").isEmpty());
		for (var e : caughtUp.getMap("row").entrySet()) {
			assertEquals(live.get(e.getKey()), e.getValue(), "caller " + token + " field " + e.getKey() + " vs /rows");
			assertEquals(snap.get(e.getKey()), e.getValue(), "caller " + token + " field " + e.getKey() + " vs snapshot");
		}
	}

	@Test void e01_headNowOffersACatchUp() throws Exception {
		var head = new JsonMap(client().get("/console/contacts/cache/head").run().assertStatus(200).getContent().asString());
		assertEquals(true, head.getBoolean("since"));
		assertNotNull(head.getString("watermark"));
	}

	@Test void e02_aCreateIsCaughtUpAsEachCallersOwnRow() throws Exception {
		var mark = watermark();
		var key = createFor("rep01", "GapCreate");
		for (var token : CALLERS) {
			var ops = opsFor(token, mark, key);
			assertEquals(1, ops.size(), "caller " + token);
			assertEquals("upsert", ops.get(0).getString("op"));
			assertSameRow(token, ops.get(0), key);
		}
		// Masking really differs by audience, so the match above is not vacuous.
		assertNotEquals(opsFor("petstore-manager", mark, key).get(0).getMap("row").get("email"), opsFor("petstore-viewer", mark, key).get(0).getMap("row").get("email"));
	}

	@Test void e03_anOwnerReassignedInsideTheGapGivesEachAudienceItsOwnRow() throws Exception {
		var key = createFor("rep01", "GapReassign");
		var mark = watermark();
		as("petstore-manager").put("/console/contacts/" + key, "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(200);
		for (var token : CALLERS) {
			var ops = opsFor(token, mark, key);
			assertEquals(1, ops.size(), "caller " + token);
			assertSameRow(token, ops.get(0), key);
		}
		for (var token : CALLERS)
			assertEquals("rep02", opsFor(token, mark, key).get(0).getMap("row").get("owner"), "caller " + token);
	}

	@Test void e04_anUpsertThenARemoveReplayInOrderAndTheRowEndsAbsent() throws Exception {
		var mark = watermark();
		var key = createFor("rep01", "GapDelete");
		as("petstore-manager").put("/console/contacts/" + key, "{\"fields\":{\"title\":\"Edited\"}}").contentType("application/json").run().assertStatus(200);
		as("petstore-manager").delete("/console/contacts/" + key).run().assertStatus(200);
		for (var token : CALLERS) {
			var ops = opsFor(token, mark, key);
			assertEquals(List.of("upsert", "upsert", "remove"), ops.stream().map(o -> o.getString("op")).toList(), "caller " + token);
			assertNull(rowsRow(token, key));
		}
	}

	@Test void e05_aWatermarkFromAnotherRunOrALostPositionIsTooOld() throws Exception {
		var other = since("petstore-manager", "restarted.1");
		assertEquals(true, other.get(0).getBoolean("tooOld"));
		assertNull(other.get(0).get("watermark"));
		var garbage = since(null, "nonsense");
		assertEquals(true, garbage.get(0).getBoolean("tooOld"));
		var fresh = since("petstore-manager", watermark());
		assertEquals(false, fresh.get(0).getBoolean("tooOld"));
		assertEquals(0, fresh.get(fresh.size() - 1).getInt("ops"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the page
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_frenchPageCarriesTheContactStrings() throws Exception {
		var html = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept-Language", "fr").build()
			.get("/console/contacts").accept("application/json").run().assertStatus(200).getContent().asString();
		assertTrue(html.contains("petstore.contacts.title"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// v - the inline selects
	//-----------------------------------------------------------------------------------------------------------------

	@Test void v01_aSelectEditSendsOnlyTheChangedField() throws Exception {
		var own = ownedBy("rep01");
		var before = own.getTitle();
		as("petstore-rep").put("/console/contacts/" + own.getId(), "{\"fields\":{\"status\":\"INACTIVE\"}}").contentType("application/json").run().assertStatus(200);
		assertEquals(ContactStatus.INACTIVE, store().getContact(own.getId()).getStatus());
		assertEquals(before, store().getContact(own.getId()).getTitle(), "the other fields are left alone");
		assertEquals("rep01", store().getContact(own.getId()).getOwner());
	}

	@Test void v02_aRepCannotHandAContactToAnotherOwner() throws Exception {
		var own = ownedBy("rep01");
		as("petstore-rep").put("/console/contacts/" + own.getId(), "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(403);
		assertEquals("rep01", store().getContact(own.getId()).getOwner());
	}

	@Test void v03_aWriterGetsTheSelectsAndAViewerDoesNot() throws Exception {
		var writer = assertPage(PetstoreConsoleFixture.page(as("petstore-rep"), "/console/contacts")).contract().toString();
		assertTrue(writer.contains("edit-status"), writer);
		assertTrue(writer.contains("edit-owner"), writer);
		assertFalse(assertPage(PetstoreConsoleFixture.page(as("petstore-viewer"), "/console/contacts")).contract().toString().contains("edit-status"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// w - the add/edit form's account lookup
	//-----------------------------------------------------------------------------------------------------------------

	private static List<JsonMap> maps(JsonList l) {
		var out = new ArrayList<JsonMap>();
		l.elements(JsonMap.class).forEach(out::add);
		return out;
	}

	private static JsonMap field(JsonMap modal, String name) {
		return maps(modal.getMap("form").getList("fields")).stream().filter(f -> eq(name, f.getString("name"))).findFirst().orElseThrow();
	}

	private static JsonMap form(MockRestClient c, String query) throws Exception {
		return new JsonMap(c.get("/console/contacts/form" + query).run().assertStatus(200).getContent().asString());
	}

	@Test void w01_theAddFormOffersTheAccountAsARequiredLookupWithNoPrefill() throws Exception {
		var f = field(form(as("petstore-manager"), ""), "accountId");
		assertEquals("lookup", f.getString("type"));
		assertEquals("/console/accounts/lookup", f.getString("lookupUrl"));
		assertEquals(true, f.getBoolean("required"));
		assertNull(f.getString("value"));
		assertNull(f.getString("valueLabel"));
		assertEquals("Account", f.getString("label"));
	}

	@Test void w02_theEditFormPrefillsTheAccountIdAndName() throws Exception {
		var c = ownedBy("rep01");
		var f = field(form(as("petstore-rep"), "?id=" + c.getId()), "accountId");
		assertEquals("lookup", f.getString("type"));
		assertEquals(String.valueOf(c.getAccountId()), f.getString("value"));
		assertEquals(store().getAccount(c.getAccountId()).getName(), f.getString("valueLabel"));
	}

	@Test void w03_theFormLabelsFollowTheRequestLanguage() throws Exception {
		var c = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer petstore-manager").header("Accept-Language", "fr").build();
		var m = form(c, "");
		assertEquals("Compte", field(m, "accountId").getString("label"));
		assertEquals("Pr\u00e9nom", field(m, "firstName").getString("label"));
		assertEquals("Statut", field(m, "status").getString("label"));
	}
}
