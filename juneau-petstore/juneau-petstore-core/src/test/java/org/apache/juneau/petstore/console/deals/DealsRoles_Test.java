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

import static org.apache.juneau.console.test.PageContractAssert.*;
import static org.apache.juneau.petstore.console.PetstoreConsoleFixture.page;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

/**
 * What each role may do on the Deals page: the page contract it receives and the writes it is allowed or refused.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsRoles_Test extends TestBase {

	private static String table(String token) throws Exception {
		return assertPage(page(as(token), "/console/deals")).card("deals").getMap("table").toString();
	}

	private static String stage(String stage) {
		return "{\"fields\":{\"stage\":\"" + stage + "\"}}";
	}

	private static String bulk(String ids, String fields) {
		return bulk(ids, fields, UUID.randomUUID().toString());
	}

	private static String bulk(String ids, String fields, String key) {
		var quoted = Arrays.stream(ids.split(",")).map(i -> "\"" + i + "\"").collect(Collectors.joining(","));
		return "{\"ids\":[" + quoted + "],\"idempotencyKey\":\"" + key + "\",\"fields\":" + fields + "}";
	}

	@Nested class Manager extends TestBase {

		private static final String TOKEN = "petstore-manager";

		@Test void a01_pageHasTheBulkBarAndTheCreateDialog() throws Exception {
			var t = table(TOKEN);
			assertTrue(t.contains("Reassign selected"), t);
			assertTrue(t.contains("Move to stage"), t);
			assertTrue(t.contains("add-deal"), t);
		}

		@Test void a02_canEditIsOnEveryRow() throws Exception {
			for (var m : query(as(TOKEN), ALL).getList("data").elements(JsonMap.class))
				assertEquals(true, m.getBoolean("canEdit"), String.valueOf(m));
		}

		@Test void a03_reassignsOneDeal() throws Exception {
			var d = newDeal("rep01", "Mgr Reassign One");
			put(as(TOKEN), "/console/deals/" + d.getId() + "/owner", "{\"owner\":\"rep02\"}");
			assertEquals("rep02", store().getDeal(d.getId()).getOwner());
		}

		@Test void a04_reassignsManyDeals() throws Exception {
			var a = newDeal("rep01", "Mgr Many A");
			var b = newDeal("rep03", "Mgr Many B");
			as(TOKEN).post("/console/deals/bulk/owner", bulk(a.getId() + "," + b.getId(), "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(200);
			assertEquals("rep02", store().getDeal(a.getId()).getOwner());
			assertEquals("rep02", store().getDeal(b.getId()).getOwner());
		}

		@Test void a05_bulkMoveToLostWithoutAReasonChangesNothing() throws Exception {
			var a = newDeal("rep01", "Mgr Lost A");
			var b = newDeal("rep01", "Mgr Lost B");
			as(TOKEN).post("/console/deals/bulk/stage", bulk(a.getId() + "," + b.getId(), "{\"stage\":\"LOST\"}")).contentType("application/json").run().assertStatus(409);
			assertEquals(DealStage.LEAD, store().getDeal(a.getId()).getStage());
			assertEquals(DealStage.LEAD, store().getDeal(b.getId()).getStage());
		}

		@Test void a06_bulkMixedSelectionChangesNothing() throws Exception {
			var a = newDeal("rep01", "Mixed A");
			var b = newDeal("rep01", "Mixed B");
			var won = seeded(DealStage.WON);
			var out = as(TOKEN).post("/console/deals/bulk/stage", bulk(a.getId() + "," + b.getId() + "," + won.getId(), "{\"stage\":\"PROPOSAL\"}"))
				.contentType("application/json").run().assertStatus(409).getContent().asString();
			assertTrue(out.contains(String.valueOf(won.getId())), out);
			assertEquals(DealStage.LEAD, store().getDeal(a.getId()).getStage());
			assertEquals(DealStage.LEAD, store().getDeal(b.getId()).getStage());
			assertEquals(DealStage.WON, store().getDeal(won.getId()).getStage());
		}

		@Test void a07_bulkMoveToWonIs400() throws Exception {
			var a = newDeal("rep01", "Bulk Won");
			as(TOKEN).post("/console/deals/bulk/stage", bulk(String.valueOf(a.getId()), "{\"stage\":\"WON\"}")).contentType("application/json").run().assertStatus(400);
			assertEquals(DealStage.LEAD, store().getDeal(a.getId()).getStage());
		}

		@Test void a08_bulkRejectsAMissingOrUnknownValue() throws Exception {
			var a = newDeal("rep01", "Bulk Bad");
			var ids = String.valueOf(a.getId());
			as(TOKEN).post("/console/deals/bulk/owner", bulk(ids, "{}")).contentType("application/json").run().assertStatus(400);
			as(TOKEN).post("/console/deals/bulk/owner", bulk(ids, "{\"owner\":\"nobody\"}")).contentType("application/json").run().assertStatus(400);
			as(TOKEN).post("/console/deals/bulk/stage", bulk(ids, "{\"stage\":\"NOPE\"}")).contentType("application/json").run().assertStatus(400);
		}
	}

	@Nested class ManagerBulkIds extends TestBase {

		private static final String TOKEN = "petstore-manager";

		@Test void a01_anUnknownIdInABulkOwnerChangeIs409NamingItAndChangesNothing() throws Exception {
			var a = newDeal("rep01", "Bulk Unknown Owner");
			var out = as(TOKEN).post("/console/deals/bulk/owner", bulk(a.getId() + ",999999", "{\"owner\":\"rep02\"}")).contentType("application/json").run()
				.assertStatus(409).getContent().asString();
			assertTrue(out.contains("999999"), out);
			assertEquals("rep01", store().getDeal(a.getId()).getOwner());
		}

		@Test void a02_anUnknownIdInABulkStageMoveIs409NamingItAndChangesNothing() throws Exception {
			var a = newDeal("rep01", "Bulk Unknown Stage");
			var out = as(TOKEN).post("/console/deals/bulk/stage", bulk(a.getId() + ",999999", "{\"stage\":\"QUALIFIED\"}")).contentType("application/json").run()
				.assertStatus(409).getContent().asString();
			assertTrue(out.contains("999999"), out);
			assertEquals(DealStage.LEAD, store().getDeal(a.getId()).getStage());
		}

		@Test void a03_aRepeatedIdIsReportedOnce() throws Exception {
			var a = newDeal("rep01", "Bulk Repeat");
			var id = String.valueOf(a.getId());
			var owner = as(TOKEN).post("/console/deals/bulk/owner", bulk(id + "," + id, "{\"owner\":\"rep02\"}")).contentType("application/json").run()
				.assertStatus(200).getContent().asString();
			assertEquals(1, owner.split("\"" + id + "\"", -1).length - 1, owner);
			var stage = as(TOKEN).post("/console/deals/bulk/stage", bulk(id + "," + id, "{\"stage\":\"QUALIFIED\"}")).contentType("application/json").run()
				.assertStatus(200).getContent().asString();
			assertEquals(1, stage.split("\"" + id + "\"", -1).length - 1, stage);
		}
	}

	@Nested class Rep extends TestBase {

		private static final String TOKEN = "petstore-rep";

		@Test void b01_pageHasNoBulkBarButHasTheCreateDialog() throws Exception {
			var t = table(TOKEN);
			assertFalse(t.contains("Reassign selected"), t);
			assertTrue(t.contains("add-deal"), t);
		}

		@Test void b02_movesItsOwnDeal() throws Exception {
			var d = newDeal("rep01", "Rep Own");
			put(as(TOKEN), "/console/deals/" + d.getId() + "/stage", "{\"stage\":\"QUALIFIED\"}");
			assertEquals(DealStage.QUALIFIED, store().getDeal(d.getId()).getStage());
		}

		@Test void b03_cannotMoveAnotherRepsDeal() throws Exception {
			var d = newDeal("rep02", "Rep Other");
			as(TOKEN).put("/console/deals/" + d.getId() + "/stage", stage("QUALIFIED")).contentType("application/json").run().assertStatus(403);
			assertEquals(DealStage.LEAD, store().getDeal(d.getId()).getStage());
		}

		@Test void b04_cannotReassign() throws Exception {
			var d = newDeal("rep01", "Rep Reassign");
			as(TOKEN).put("/console/deals/" + d.getId() + "/owner", "{\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(403);
			as(TOKEN).post("/console/deals/bulk/owner", bulk(String.valueOf(d.getId()), "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(403);
			as(TOKEN).post("/console/deals/bulk/stage", bulk(String.valueOf(d.getId()), "{\"stage\":\"QUALIFIED\"}")).contentType("application/json").run().assertStatus(403);
			assertEquals("rep01", store().getDeal(d.getId()).getOwner());
		}

		@Test void b05_cannotDelete() throws Exception {
			var d = newDeal("rep01", "Rep Delete");
			as(TOKEN).delete("/console/deals/" + d.getId()).run().assertStatus(403);
			assertNotNull(store().getDeal(d.getId()));
		}

		@Test void b06_canEditOnlyOnItsOwnRows() throws Exception {
			var mine = newDeal("rep01", "Rep Flag Own");
			var theirs = newDeal("rep02", "Rep Flag Other");
			assertEquals(true, row(as(TOKEN), mine.getId()).getBoolean("canEdit"));
			assertEquals(false, row(as(TOKEN), theirs.getId()).getBoolean("canEdit"));
		}
	}

	@Nested class Viewer extends TestBase {

		private static final String TOKEN = "petstore-viewer";

		@Test void c01_pageHasNeitherTheBulkBarNorTheCreateDialog() throws Exception {
			var t = table(TOKEN);
			assertFalse(t.contains("Reassign selected"), t);
			assertFalse(t.contains("add-deal"), t);
		}

		@Test void c02_canEditIsOffOnEveryRow() throws Exception {
			for (var m : query(as(TOKEN), ALL).getList("data").elements(JsonMap.class))
				assertEquals(false, m.getBoolean("canEdit"), String.valueOf(m));
		}

		@Test void c03_everyWriteIs403() throws Exception {
			var d = newDeal("rep01", "Viewer Writes");
			var c = as(TOKEN);
			var id = d.getId();
			var json = "application/json";
			var contact = someContact();
			c.post("/console/deals", "{\"fields\":{\"accountId\":\"" + contact.getAccountId() + "\",\"contactId\":\"" + contact.getId() + "\",\"name\":\"V\",\"petId\":\"1\",\"quantity\":\"1\"}}").contentType(json).run().assertStatus(403);
			c.put("/console/deals/" + id, "{\"fields\":{\"name\":\"V\"}}").contentType(json).run().assertStatus(403);
			c.put("/console/deals/" + id + "/stage", stage("QUALIFIED")).contentType(json).run().assertStatus(403);
			c.put("/console/deals/" + id + "/owner", "{\"fields\":{\"owner\":\"rep02\"}}").contentType(json).run().assertStatus(403);
			c.delete("/console/deals/" + id).run().assertStatus(403);
			c.post("/console/deals/bulk/owner", bulk(String.valueOf(id), "{\"owner\":\"rep02\"}")).contentType(json).run().assertStatus(403);
			c.post("/console/deals/bulk/stage", bulk(String.valueOf(id), "{\"stage\":\"QUALIFIED\"}")).contentType(json).run().assertStatus(403);
			var stored = store().getDeal(id);
			assertEquals("Viewer Writes", stored.getName());
			assertEquals(DealStage.LEAD, stored.getStage());
			assertEquals("rep01", stored.getOwner());
		}
	}
}
