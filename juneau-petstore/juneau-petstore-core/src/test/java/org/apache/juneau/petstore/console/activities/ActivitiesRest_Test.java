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

import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.junit.jupiter.api.Assertions.*;

import java.security.*;
import java.time.*;
import java.util.concurrent.locks.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.console.data.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.rest.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.client.classic.RestResponse;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * The activities page endpoints: the server-mode query with the overdue flag and the preset filters, the create and
 * complete writes with their role checks, and the export that becomes a background job above the size threshold.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class ActivitiesRest_Test extends TestBase {

	private static final String Q = "/console/activities/query";
	private static final String TEST_TASKS = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"subject\",\"search\":{\"value\":\"$eq(Task for the activities test)\"}}]}";
	private static final String OPEN_TASKS = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"kind\",\"search\":{\"value\":\"$eq(TASK)\"}},{\"data\":\"done\",\"search\":{\"value\":\"$eq(false)\"}}]}";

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

	private static JsonMap query(MockRestClient c, String body) throws Exception {
		return new JsonMap(c.post(Q, body).contentType("application/json").run().assertStatus(200).getContent().asString());
	}

	private static JsonMap row(JsonMap result, long id) {
		for (var m : result.getList("data").elements(JsonMap.class))
			if (m.getLong("id") == id)
				return m;
		return null;
	}

	private static long task(Instant dueAt, boolean done) {
		var a = store().addActivity(new Activity().setKind(ActivityKind.TASK).setSubject("Task for the activities test").setAccountId(1L).setDueAt(dueAt), "rep01");
		return done ? store().completeTask(a.getId(), "rep01").getId() : a.getId();
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - the server-mode query
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_anOpenTaskPastItsDueDateIsOverdue() throws Exception {
		var late = task(Instant.now().minus(Duration.ofDays(2)), false);
		var soon = task(Instant.now().plus(Duration.ofDays(30)), false);
		var doneLate = task(Instant.now().minus(Duration.ofDays(2)), true);
		var r = query(client(), TEST_TASKS);
		assertEquals(true, row(r, late).getBoolean("overdue"));
		assertEquals(false, row(r, soon).getBoolean("overdue"));
		assertEquals(false, row(r, doneLate).getBoolean("overdue"));
	}

	@Test void a02_theOpenTasksFilterReturnsOnlyOpenTasks() throws Exception {
		var open = task(Instant.now().plus(Duration.ofDays(5)), false);
		var done = task(Instant.now().plus(Duration.ofDays(5)), true);
		var r = query(client(), OPEN_TASKS);
		assertNotNull(row(r, open));
		assertNull(row(r, done));
		var rows = r.getList("data").elements(JsonMap.class);
		assertTrue(rows.iterator().hasNext());
		for (var m : rows) {
			var a = store().getActivities().stream().filter(x -> x.getId() == m.getLong("id")).findFirst().orElseThrow();
			assertEquals(ActivityKind.TASK, a.getKind());
			assertFalse(a.isDone());
		}
	}

	@Test void a03_rowsCarryTheAccountNameAndDealName() throws Exception {
		var r = query(client(), "{\"draw\":1,\"start\":0,\"length\":5,\"columns\":[{\"data\":\"id\"}]}");
		assertEquals(5, r.getList("data").size());
		assertTrue(r.getInt("recordsTotal") >= SeedScale.SMALL.activities());
		for (var m : r.getList("data").elements(JsonMap.class))
			assertNotNull(m.getString("accountName"));
	}

	@Test void a04_malformedExpressionIs200WithError() throws Exception {
		client().post(Q, "{\"draw\":4,\"start\":0,\"length\":10,\"columns\":[{\"data\":\"kind\",\"search\":{\"value\":\"$nope(x)\"}}]}").contentType("application/json").run()
			.assertStatus(200).assertContent().isContains("\"draw\":4", "\"error\":");
	}

	@Test void a05_thePageDeclaresThePresetsTheOverdueClassAndTheExport() throws Exception {
		var json = assertPage(PetstoreConsoleFixture.page(client(), "/console/activities")).isValid().contract().toString();
		assertTrue(json.contains("Open tasks"), json);
		assertTrue(json.contains("Changes"), json);
		assertTrue(json.contains("is-overdue"), json);
		assertTrue(json.contains("/console/activities/export"), json);
	}

	@Test void a06_frenchPageCarriesTheActivityStrings() throws Exception {
		var html = MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept-Language", "fr").build()
			.get("/console/activities").accept("application/json").run().assertStatus(200).getContent().asString();
		assertTrue(html.contains("petstore.activities.title"));
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - writes
	//-----------------------------------------------------------------------------------------------------------------

	private static String newActivity(String subject) {
		return "{\"fields\":{\"accountId\":\"1\",\"kind\":\"CALL\",\"subject\":\"" + subject + "\"}}";
	}

	@Test void b01_aRepCreatesAnActivityAsItself() throws Exception {
		var r = new JsonMap(as("petstore-rep").post("/console/activities", newActivity("Rep call")).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = r.getMap("row").getLong("id");
		var a = store().getActivities().stream().filter(x -> x.getId() == id).findFirst().orElseThrow();
		assertEquals("console:rep01", a.getActor());
		assertEquals(ActivityKind.CALL, a.getKind());
	}

	@Test void b02_aViewerCannotCreateOrComplete() throws Exception {
		as("petstore-viewer").post("/console/activities", newActivity("Viewer call")).contentType("application/json").run().assertStatus(403);
		var id = task(Instant.now().plus(Duration.ofDays(3)), false);
		as("petstore-viewer").put("/console/activities/" + id + "/done", "{}").contentType("application/json").run().assertStatus(403);
		assertFalse(store().getActivities().stream().filter(x -> x.getId() == id).findFirst().orElseThrow().isDone());
	}

	@Test void b03_aCreateWithoutASubjectOrAnUnknownAccountFails() throws Exception {
		as("petstore-rep").post("/console/activities", "{\"fields\":{\"accountId\":\"1\",\"kind\":\"CALL\"}}").contentType("application/json").run().assertStatus(400);
		as("petstore-rep").post("/console/activities", "{\"fields\":{\"accountId\":\"99999999\",\"subject\":\"X\"}}").contentType("application/json").run().assertStatus(404);
		as("petstore-rep").post("/console/activities", "{\"fields\":{\"accountId\":\"abc\",\"subject\":\"X\"}}").contentType("application/json").run().assertStatus(400);
		as("petstore-rep").post("/console/activities", "{\"fields\":{\"accountId\":\"1\",\"kind\":\"CHANGE\",\"subject\":\"X\"}}").contentType("application/json").run().assertStatus(400);
	}

	@Test void b04_theAuthorCompletesATaskAndAnotherRepCannot() throws Exception {
		var id = new JsonMap(as("petstore-rep").post("/console/activities", "{\"fields\":{\"accountId\":\"1\",\"kind\":\"TASK\",\"subject\":\"Mine\",\"dueAt\":\"2030-01-02\"}}")
			.contentType("application/json").run().assertStatus(200).getContent().asString()).getMap("row").getLong("id");
		as("petstore-rep-02").put("/console/activities/" + id + "/done", "{}").contentType("application/json").run().assertStatus(403);
		as("petstore-rep").put("/console/activities/" + id + "/done", "{}").contentType("application/json").run().assertStatus(200);
		assertTrue(store().getActivities().stream().filter(x -> x.getId() == id).findFirst().orElseThrow().isDone());
	}

	@Test void b05_completingANonTaskIs409AndAnUnknownIdIs404() throws Exception {
		var id = new JsonMap(as("petstore-manager").post("/console/activities", newActivity("A call")).contentType("application/json").run().assertStatus(200).getContent().asString())
			.getMap("row").getLong("id");
		as("petstore-manager").put("/console/activities/" + id + "/done", "{}").contentType("application/json").run().assertStatus(409);
		as("petstore-manager").put("/console/activities/99999999/done", "{}").contentType("application/json").run().assertStatus(404);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - the export
	//-----------------------------------------------------------------------------------------------------------------

	/** A host over a store seeded at the full scale, so an export crosses the background-job threshold. */
	@Rest(children={PetStoreResource.class, PetstoreConsoleResource.class})
	public static class FullHost extends BasicRestServletGroup {
		private static final long serialVersionUID = 1L;

		private static PetStore full;

		private static synchronized PetStore full() {
			if (full == null)
				full = PetstoreSeed.create().scale(SeedScale.FULL).populate(new PetStore(PetstoreSeed.DEFAULT_CLOCK));
			return full;
		}

		/** @return The full-scale store every child shares. */
		@Bean public PetStore petStore() {
			return full();
		}
	}

	private static MockRestClient fullClient() {
		return MockRestClient.create(FullHost.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	private static Principal user(String name) {
		return () -> name;
	}

	private static String envelope(String format) {
		return "{\"format\":\"" + format + "\",\"columns\":[\"id\",\"kind\",\"subject\"],\"request\":{\"draw\":1,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"kind\"},{\"data\":\"subject\"}]}}";
	}

	@Test void c01_aSmallExportStreamsTheRows() throws Exception {
		var body = "{\"format\":\"csv\",\"columns\":[\"id\",\"kind\"],\"request\":{\"draw\":1,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"kind\",\"search\":{\"value\":\"$eq(CHANGE)\"}}]}}";
		var lines = client().post("/console/activities/export", body).contentType("application/json").run().assertStatus(200).getContent().asString().lines().toList();
		assertEquals("Id,Kind", lines.get(0));
		for (var line : lines.subList(1, lines.size()))
			assertTrue(line.endsWith(",CHANGE"), line);
	}

	@Test void c02_anExportAboveTheThresholdRunsAsAJob() throws Exception {
		var accepted = fullClient().post("/console/activities/export", envelope("csv")).contentType("application/json").userPrincipal(user("alice")).run().assertStatus(202);
		var ref = new JsonMap(accepted.getContent().asString());
		assertTrue(ref.getString("jobId") != null && ! ref.getString("jobId").isEmpty());
		assertTrue(ref.getInt("rowsExpected") > 5000, ref.toString());
		RestResponse r = null;
		for (var i = 0; i < 200; i++) {
			r = fullClient().get("/console/activities/juneau-jobs/" + ref.getString("jobId") + "/download").userPrincipal(user("alice")).run();
			if (r.getStatusCode() != 404)
				break;
			LockSupport.parkNanos(100_000_000L);
		}
		assertEquals(200, r.getStatusCode());
		assertEquals((long)ref.getInt("rowsExpected"), r.getContent().asString().lines().count() - 1);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// v - the viewer token
	//-----------------------------------------------------------------------------------------------------------------

	private static final String MINE = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"actor\",\"search\":{\"value\":\"$eq($me)\"}}]}";

	@Test void v01_meSelectsTheCallersActivities() throws Exception {
		var a = store().addActivity(new Activity().setKind(ActivityKind.TASK).setSubject("Viewer token task").setAccountId(1L), "rep02");
		var rows = query(as("petstore-rep-02"), MINE);
		assertNotNull(row(rows, a.getId()));
		for (var m : rows.getList("data").elements(JsonMap.class))
			assertEquals("rep02", m.getString("actor"));
		assertNull(row(query(as("petstore-rep"), MINE), a.getId()));
	}

	@Test void v02_meWithNoTokenIs400() throws Exception {
		client().post(Q, MINE).contentType("application/json").run().assertStatus(400);
	}

	@Test void v03_theMinePresetIsOfferedToASignedInCaller() throws Exception {
		assertTrue(assertPage(PetstoreConsoleFixture.page(as("petstore-rep"), "/console/activities")).contract().toString().contains("My open tasks"));
		assertFalse(assertPage(PetstoreConsoleFixture.page(client(), "/console/activities")).contract().toString().contains("My open tasks"));
	}
}
