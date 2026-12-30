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

import static org.apache.juneau.petstore.console.deals.DealsTestSupport.as;
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.store;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

/**
 * A bulk reassignment or stage move that arrives twice with one idempotency key is applied once.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsBulkIdempotency_Test extends TestBase {

	private static final String MANAGER = "petstore-manager";

	/** Deals this class made; removed afterwards so other tests that count an account's deals see the seed data only. */
	private final List<Long> made = new ArrayList<>();

	private Deal newDeal(String owner, String name) {
		var d = DealsTestSupport.newDeal(owner, name);
		made.add(d.getId());
		return d;
	}

	@AfterEach void removeMadeDeals() {
		made.forEach(id -> store().deleteDeal(id, "console"));
		made.clear();
	}

	private static String body(String ids, String key, String fields) {
		return "{\"ids\":[" + ids + "]" + (key == null ? "" : ",\"idempotencyKey\":\"" + key + "\"") + ",\"fields\":" + fields + "}";
	}

	private static String key() {
		return UUID.randomUUID().toString();
	}

	private static int activities(long dealId) {
		return store().activitiesByDeal(dealId).size();
	}

	@Test void a01_bulkOwnerTwiceWithOneKeyWritesOneActivityPerDeal() throws Exception {
		var a = newDeal("rep01", "Idem Owner A");
		var b = newDeal("rep01", "Idem Owner B");
		var beforeA = activities(a.getId());
		var beforeB = activities(b.getId());
		var req = body("\"" + a.getId() + "\",\"" + b.getId() + "\"", key(), "{\"owner\":\"rep02\"}");
		var first = as(MANAGER).post("/console/deals/bulk/owner", req).contentType("application/json").run().assertStatus(200);
		var second = as(MANAGER).post("/console/deals/bulk/owner", req).contentType("application/json").run().assertStatus(200);
		assertFalse(first.getHeader("Idempotent-Replay").isPresent());
		assertEquals("true", second.getHeader("Idempotent-Replay").orElse(null));
		assertEquals(first.getContent().asString(), second.getContent().asString());
		assertEquals(beforeA + 1, activities(a.getId()));
		assertEquals(beforeB + 1, activities(b.getId()));
	}

	@Test void a02_bulkStageTwiceWithOneKeyWritesOneActivityPerDeal() throws Exception {
		var a = newDeal("rep01", "Idem Stage A");
		var before = activities(a.getId());
		var req = body("\"" + a.getId() + "\"", key(), "{\"stage\":\"QUALIFIED\"}");
		as(MANAGER).post("/console/deals/bulk/stage", req).contentType("application/json").run().assertStatus(200);
		var second = as(MANAGER).post("/console/deals/bulk/stage", req).contentType("application/json").run().assertStatus(200);
		assertEquals("true", second.getHeader("Idempotent-Replay").orElse(null));
		assertEquals(DealStage.QUALIFIED, store().getDeal(a.getId()).getStage());
		assertEquals(before + 1, activities(a.getId()));
	}

	@Test void b01_sameKeyOtherIdsIs422AndChangesNothing() throws Exception {
		var a = newDeal("rep01", "Idem Other A");
		var b = newDeal("rep01", "Idem Other B");
		var k = key();
		as(MANAGER).post("/console/deals/bulk/owner", body("\"" + a.getId() + "\"", k, "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(200);
		as(MANAGER).post("/console/deals/bulk/owner", body("\"" + b.getId() + "\"", k, "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(422);
		assertEquals("rep01", store().getDeal(b.getId()).getOwner());
	}

	@Test void b02_sameKeyOtherFieldsIs422() throws Exception {
		var a = newDeal("rep01", "Idem Fields");
		var k = key();
		as(MANAGER).post("/console/deals/bulk/owner", body("\"" + a.getId() + "\"", k, "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(200);
		as(MANAGER).post("/console/deals/bulk/owner", body("\"" + a.getId() + "\"", k, "{\"owner\":\"rep03\"}")).contentType("application/json").run().assertStatus(422);
		assertEquals("rep02", store().getDeal(a.getId()).getOwner());
	}

	@Test void b03_aMissingOrBadKeyIs400() throws Exception {
		var a = newDeal("rep01", "Idem No Key");
		var ids = "\"" + a.getId() + "\"";
		as(MANAGER).post("/console/deals/bulk/owner", body(ids, null, "{\"owner\":\"rep02\"}")).contentType("application/json").run()
			.assertStatus(400).assertContent().isContains("Missing 'idempotencyKey'");
		as(MANAGER).post("/console/deals/bulk/stage", body(ids, "has space", "{\"stage\":\"QUALIFIED\"}")).contentType("application/json").run().assertStatus(400);
		assertEquals("rep01", store().getDeal(a.getId()).getOwner());
	}

	@Test void c01_aRefusedWriteIsNotRecordedSoARetryRuns() throws Exception {
		var a = newDeal("rep01", "Idem Retry");
		var k = key();
		var ids = "\"" + a.getId() + "\",\"999999\"";
		as(MANAGER).post("/console/deals/bulk/owner", body(ids, k, "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(409);
		// Same key, same ids: the first attempt changed nothing and was not kept, so this one runs (and is refused again, not replayed).
		var again = as(MANAGER).post("/console/deals/bulk/owner", body(ids, k, "{\"owner\":\"rep02\"}")).contentType("application/json").run().assertStatus(409);
		assertFalse(again.getHeader("Idempotent-Replay").isPresent());
	}

	@Test void d01_aViewerReplayIsStillForbidden() throws Exception {
		var a = newDeal("rep01", "Idem Viewer");
		var req = body("\"" + a.getId() + "\"", key(), "{\"owner\":\"rep02\"}");
		as(MANAGER).post("/console/deals/bulk/owner", req).contentType("application/json").run().assertStatus(200);
		as("petstore-viewer").post("/console/deals/bulk/owner", req).contentType("application/json").run().assertStatus(403);
	}
}
