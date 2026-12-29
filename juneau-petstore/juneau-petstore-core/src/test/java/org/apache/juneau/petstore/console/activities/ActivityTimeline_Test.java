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
package org.apache.juneau.petstore.console.activities;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The activity timeline feeds and the scoped composer: ordering, paging, the kind filter, the scopes, the markdown
 * rendering, the role checks and the write validation.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class ActivityTimeline_Test extends TestBase {

	private static MockRestClient as(String token) {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer " + token).build();
	}

	private static PetStore store() {
		return PetstoreConsoleFixture.store();
	}

	private static Deal aDeal() {
		return store().dealsByAccount(1L).get(0);
	}

	private static Activity add(Deal d, ActivityKind kind, String subject, String body, Instant at, String actor) {
		var a = new Activity().setKind(kind).setSubject(subject).setBody(body).setAccountId(d.getAccountId()).setDealId(d.getId()).setAt(at);
		return store().addActivity(a, actor);
	}

	private static JsonMap feed(MockRestClient c, String path) throws Exception {
		return new JsonMap(c.get(path).run().assertStatus(200).getContent().asString());
	}

	private static List<String> subjects(JsonMap page) {
		var out = new ArrayList<String>();
		for (var m : page.getList("entries").elements(JsonMap.class))
			out.add(m.getString("title"));
		return out;
	}

	private static JsonMap entry(JsonMap page, String subject) {
		for (var m : page.getList("entries").elements(JsonMap.class))
			if (subject.equals(m.getString("title")))
				return m;
		return null;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the deal feed
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_theFeedIsNewestFirst() throws Exception {
		var d = aDeal();
		var base = Instant.parse("2031-03-01T10:00:00Z");
		add(d, ActivityKind.NOTE, "ord-old", null, base, "rep01");
		add(d, ActivityKind.NOTE, "ord-new", null, base.plusSeconds(60), "rep01");
		var s = subjects(feed(as("petstore-viewer"), "/console/deals/" + d.getId() + "/activities/timeline"));
		assertTrue(s.indexOf("ord-new") >= 0 && s.indexOf("ord-new") < s.indexOf("ord-old"), s.toString());
	}

	@Test void a02_pagingCrossesADayBoundary() throws Exception {
		var d = aDeal();
		var late = Instant.parse("2032-03-01T23:59:59Z");
		var early = Instant.parse("2032-03-02T00:00:01Z");
		add(d, ActivityKind.NOTE, "day-late", null, late, "rep01");
		add(d, ActivityKind.NOTE, "day-early", null, early, "rep01");
		var c = as("petstore-viewer");
		var base = "/console/deals/" + d.getId() + "/activities/timeline";
		var first = feed(c, base + "?kind=NOTE&limit=1");
		assertEquals("day-early", subjects(first).get(0));
		assertTrue(first.getBoolean("hasMore"));
		var second = feed(c, base + "?kind=NOTE&limit=1&before=" + first.getList("entries").getMap(0).getString("at"));
		assertEquals("day-late", subjects(second).get(0));
		assertNull(second.get("total"));
	}

	@Test void a03_theKindFilterKeepsOnlyThoseKinds() throws Exception {
		var d = aDeal();
		var at = Instant.parse("2033-03-01T10:00:00Z");
		add(d, ActivityKind.CALL, "kf-call", null, at, "rep01");
		add(d, ActivityKind.MEETING, "kf-meet", null, at.plusSeconds(5), "rep01");
		var page = feed(as("petstore-viewer"), "/console/deals/" + d.getId() + "/activities/timeline?kind=CALL");
		assertNotNull(entry(page, "kf-call"));
		assertNull(entry(page, "kf-meet"));
		for (var m : page.getList("entries").elements(JsonMap.class))
			assertEquals("CALL", m.getString("kind"));
	}

	@Test void a04_theDealFeedExcludesOtherDeals() throws Exception {
		var d = aDeal();
		var other = store().dealsByAccount(1L).stream().filter(x -> x.getId() != d.getId()).findFirst().orElse(null);
		if (other == null)
			other = store().dealsByAccount(2L).get(0);
		add(other, ActivityKind.NOTE, "elsewhere-only", null, Instant.parse("2034-03-01T10:00:00Z"), "rep01");
		assertNull(entry(feed(as("petstore-viewer"), "/console/deals/" + d.getId() + "/activities/timeline?limit=100"), "elsewhere-only"));
	}

	@Test void a05_theAccountFeedIncludesDealActivitiesWithASourceTag() throws Exception {
		var d = aDeal();
		add(d, ActivityKind.NOTE, "acct-sees-deal", null, Instant.parse("2035-03-01T10:00:00Z"), "rep01");
		var page = feed(as("petstore-viewer"), "/console/accounts/" + d.getAccountId() + "/activities/timeline?limit=100");
		var e = entry(page, "acct-sees-deal");
		assertNotNull(e);
		assertEquals(d.getName(), e.getMap("source").getString("label"));
		assertEquals("/console/deals/" + d.getId(), e.getMap("source").getString("href"));
	}

	@Test void a06_unknownRecordsAre404() throws Exception {
		var c = as("petstore-viewer");
		c.get("/console/deals/999999/activities/timeline").run().assertStatus(404);
		c.get("/console/accounts/999999/activities/timeline").run().assertStatus(404);
		c.get("/console/contacts/999999/activities/timeline").run().assertStatus(404);
	}

	@Test void a07_aMalformedCursorIs400() throws Exception {
		as("petstore-viewer").get("/console/deals/" + aDeal().getId() + "/activities/timeline?before=yesterday").run().assertStatus(400);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - the body
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_markdownRendersAndRawHtmlIsEscaped() throws Exception {
		var d = aDeal();
		add(d, ActivityKind.NOTE, "md-note", "**bold** and <script>alert(1)</script>\n\n- one\n- two", Instant.parse("2036-03-01T10:00:00Z"), "rep01");
		var e = entry(feed(as("petstore-viewer"), "/console/deals/" + d.getId() + "/activities/timeline?limit=100"), "md-note");
		var html = e.getString("bodyHtml");
		assertTrue(html.contains("<strong>bold</strong>"), html);
		assertTrue(html.contains("<li>"), html);
		assertFalse(html.contains("<script"), html);
	}

	@Test void b02_thePlainFallbackEscapesAndKeepsLineBreaks() {
		assertEquals("<p>a &lt;b&gt;<br>c</p>", PetstoreMarkdown.plain("a <b>\nc"));
		assertNull(PetstoreMarkdown.toHtml("  "));
		assertNull(PetstoreMarkdown.toHtml(null));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - roles
	//-----------------------------------------------------------------------------------------------------------------

	private static List<String> actionIds(JsonMap e) {
		var out = new ArrayList<String>();
		if (e.containsKey("actions"))
			for (var a : e.getList("actions").elements(JsonMap.class))
				out.add(a.getString("id"));
		return out;
	}

	@Test void c01_markDoneFollowsTheRole() throws Exception {
		var d = aDeal();
		add(d, ActivityKind.TASK, "role-task-own", null, Instant.parse("2037-03-01T10:00:00Z"), "rep01");
		add(d, ActivityKind.TASK, "role-task-other", null, Instant.parse("2037-03-01T10:00:01Z"), "someone-else");
		var path = "/console/deals/" + d.getId() + "/activities/timeline?kind=TASK&limit=100";
		var viewer = feed(as("petstore-viewer"), path);
		assertTrue(actionIds(entry(viewer, "role-task-own")).isEmpty());
		var rep = feed(as("petstore-rep"), path);
		assertEquals(List.of("done"), actionIds(entry(rep, "role-task-own")));
		assertTrue(actionIds(entry(rep, "role-task-other")).isEmpty());
		var mgr = feed(as("petstore-manager"), path);
		assertEquals(List.of("done"), actionIds(entry(mgr, "role-task-own")));
		assertEquals(List.of("done"), actionIds(entry(mgr, "role-task-other")));
	}

	@Test void c02_theComposerShowsOnlyForARepOrManager() {
		var labels = Labels.root();
		var viewer = ActivityTimeline.def(labels, ActivityTimeline.Scope.DEAL, "1", "/f", List.of("viewer"));
		assertNull(viewer.toMap().get("compose"));
		var mgr = ActivityTimeline.def(labels, ActivityTimeline.Scope.DEAL, "1", "/f", List.of("manager"));
		assertNotNull(mgr.toMap().get("compose"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the composer endpoint
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_composingOnADealCreatesAnEntryTheNextPageIncludes() throws Exception {
		var d = aDeal();
		var c = as("petstore-rep");
		var out = new JsonMap(c.post("/console/activities/for/deal/" + d.getId(), "{\"timeline\":true,\"kind\":\"NOTE\",\"subject\":\"composed-note\",\"body\":\"hello **there**\"}")
			.contentType("application/json").run().assertStatus(200).getContent().asString());
		assertEquals("composed-note", out.getMap("row").getString("title"));
		assertTrue(out.getMap("row").getString("bodyHtml").contains("<strong>there</strong>"));
		assertNotNull(entry(feed(c, "/console/deals/" + d.getId() + "/activities/timeline?limit=100"), "composed-note"));
		var stored = store().activitiesByDeal(d.getId()).stream().filter(a -> "composed-note".equals(a.getSubject())).findFirst().orElseThrow();
		assertEquals(d.getAccountId(), stored.getAccountId());
		assertEquals(Long.valueOf(d.getId()), stored.getDealId());
	}

	@Test void d02_aChangeEntryCannotBeComposed() throws Exception {
		as("petstore-rep").post("/console/activities/for/deal/" + aDeal().getId(), "{\"kind\":\"CHANGE\",\"subject\":\"x\"}")
			.contentType("application/json").run().assertStatus(400);
	}

	@Test void d03_anOverLongBodyIs400() throws Exception {
		var body = "x".repeat(ActivitiesRest.MAX_BODY + 1);
		as("petstore-rep").post("/console/activities/for/deal/" + aDeal().getId(), "{\"kind\":\"NOTE\",\"subject\":\"long\",\"body\":\"" + body + "\"}")
			.contentType("application/json").run().assertStatus(400).assertContent().isContains("too long");
	}

	@Test void d04_aViewerCannotCompose() throws Exception {
		var code = as("petstore-viewer").post("/console/activities/for/deal/" + aDeal().getId(), "{\"kind\":\"NOTE\",\"subject\":\"nope\"}")
			.contentType("application/json").run().getStatusCode();
		assertTrue(code == 401 || code == 403, "status " + code);
	}

	@Test void d05_unknownScopeOrRecordIs404() throws Exception {
		var c = as("petstore-rep");
		c.post("/console/activities/for/deal/999999", "{\"kind\":\"NOTE\",\"subject\":\"x\"}").contentType("application/json").run().assertStatus(404);
		c.post("/console/activities/for/planet/1", "{\"kind\":\"NOTE\",\"subject\":\"x\"}").contentType("application/json").run().assertStatus(404);
	}

	@Test void d06_theScopedFormOmitsTheAccountAndPreselectsTheKind() throws Exception {
		var c = as("petstore-rep");
		var scoped = c.get("/console/activities/form?scoped=true&kind=CALL").run().assertStatus(200).getContent().asString();
		assertFalse(scoped.contains("accountId"), scoped);
		assertTrue(scoped.contains("CALL"), scoped);
		var plain = c.get("/console/activities/form").run().assertStatus(200).getContent().asString();
		assertTrue(plain.contains("accountId"), plain);
		c.get("/console/activities/form?scoped=true&kind=CHANGE").run().assertStatus(400);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// e - the pet audit feed
	//-----------------------------------------------------------------------------------------------------------------

	@Test void e01_theAuditFeedHasThisPetsEntries() throws Exception {
		var p = store().createPet(new Pet().setName("Audited Aardvark"));
		var page = feed(as("petstore-viewer"), "/console/pets/" + p.getId() + "/history/timeline");
		assertEquals(1, page.getList("entries").size());
		assertEquals("CREATE", page.getList("entries").getMap(0).getString("kind"));
		assertEquals(1, page.getInt("total"));
	}
}
