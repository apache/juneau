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
import static org.apache.juneau.petstore.console.deals.DealsTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.security.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.bus.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * Tests that the Deals page patches its rows live: the builder contract wires the rows subscription and the write
 * endpoints publish row frames.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class DealsLiveRows_Test extends TestBase {

	private static final String TOPIC = "petstore.deals";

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

	/** A request with no container principal that presents a bearer token. */
	private static HttpServletRequest bearerReq(String token) {
		return (HttpServletRequest)Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getHeader" -> eq("Authorization", args[0]) ? "Bearer " + token : null;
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
		var bus = new DealsRest().serverBus();
		var session = bus.openSession(req(principal), JsonMap.of("v", 1, "bridge", "deals-feed", "transport", "sse", "downstream", List.of(TOPIC), "upstream", List.of()));
		var sink = new Sink();
		bus.connect(session, sink);
		sink.frames.clear();
		return sink;
	}

	private static List<Map<?,?>> of(Sink sink, String op, String id) {
		return sink.payloads().stream().filter(p -> eq(op, p.get("op")) && eq(id, p.get("key"))).toList();
	}

	@Test void a01_builderContractWiresTheRowsSubscription() throws Exception {
		var rsp = client().get("/console/deals?builder").accept("text/html").run().assertStatus(200);
		var json = assertPage(rsp.getContent().asString()).isValid().contract().toString();
		assertTrue(json.contains("rowIdField"), json);
		assertTrue(json.contains(TOPIC), json);
		assertTrue(json.contains("rows"), json);
		assertTrue(json.contains("deals-feed"), json);
	}

	@Test void a02_createPublishesAnUpsert() throws Exception {
		var sink = connect();
		var contact = someContact();
		var body = "{\"fields\":{\"accountId\":\"" + contact.getAccountId() + "\",\"contactId\":\"" + contact.getId() + "\",\"name\":\"Live Create\",\"petId\":\"1\",\"quantity\":\"1\"}}";
		var r = new JsonMap(client().post("/console/deals", body).contentType("application/json").run().assertStatus(200).getContent().asString());
		var id = String.valueOf(r.getMap("row").getLong("id"));
		var ups = of(sink, "upsert", id);
		assertEquals(1, ups.size(), "create publishes one upsert keyed by the deal id");
		assertEquals("LEAD", ((Map<?,?>)ups.get(0).get("row")).get("stage"));
	}

	@Test void a03_stageMoveThenDeletePublishUpsertThenRemove() throws Exception {
		var c = client();
		var id = String.valueOf(newDeal("rep01", "Live Move").getId());
		var sink = connect();
		c.put("/console/deals/" + id + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(200);
		var ups = of(sink, "upsert", id);
		assertEquals(1, ups.size(), "a stage move publishes one upsert keyed by the deal id");
		assertEquals("QUALIFIED", ((Map<?,?>)ups.get(0).get("row")).get("stage"));
		c.delete("/console/deals/" + id).run().assertStatus(200);
		assertEquals(1, of(sink, "remove", id).size(), "a delete publishes a remove keyed by the deal id");
	}

	@Test void a04_bulkReassignPublishesAnUpsertPerDeal() throws Exception {
		var a = String.valueOf(newDeal("rep01", "Live Bulk A").getId());
		var b = String.valueOf(newDeal("rep01", "Live Bulk B").getId());
		var sink = connect();
		client().post("/console/deals/bulk/owner", "{\"ids\":[\"" + a + "\",\"" + b + "\"],\"idempotencyKey\":\"" + UUID.randomUUID() + "\",\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(200);
		for (var id : List.of(a, b)) {
			var ups = of(sink, "upsert", id);
			assertEquals(1, ups.size(), id);
			assertEquals("rep02", ((Map<?,?>)ups.get(0).get("row")).get("owner"));
		}
	}

	private static Map<?,?> stageFrameFor(String principal, String id) throws Exception {
		var sink = connect(principal);
		as("petstore-rep").put("/console/deals/" + id + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(200);
		var ups = of(sink, "upsert", id);
		assertEquals(1, ups.size(), principal);
		return (Map<?,?>)ups.get(0).get("row");
	}

	@Test void a05_theOwningRepsFrameCarriesTheCallerFlags() throws Exception {
		var id = String.valueOf(newDeal("rep01", "Live Flags Owner").getId());
		var row = stageFrameFor("rep01", id);
		assertEquals(true, row.get("canEdit"));
		assertEquals(true, row.get("canChangeStage"));
	}

	@Test void a05b_aBearerCallerGetsTheFramesOfItsUser() throws Exception {
		var id = String.valueOf(newDeal("rep01", "Live Flags Bearer").getId());
		var bus = new DealsRest().serverBus();
		var session = bus.openSession(bearerReq("petstore-rep"), JsonMap.of("v", 1, "bridge", "deals-feed", "transport", "sse", "downstream", List.of(TOPIC), "upstream", List.of()));
		assertEquals("rep01", session.principalName());
		var sink = new Sink();
		bus.connect(session, sink);
		sink.frames.clear();
		as("petstore-rep").put("/console/deals/" + id + "/stage", "{\"fields\":{\"stage\":\"QUALIFIED\"}}").contentType("application/json").run().assertStatus(200);
		var ups = of(sink, "upsert", id);
		assertEquals(1, ups.size());
		assertEquals(true, ((Map<?,?>)ups.get(0).get("row")).get("canEdit"));
	}

	@Test void a06_anotherRepAndAViewerGetNoEditFlags() throws Exception {
		for (var principal : List.of("rep02", "viewer")) {
			var id = String.valueOf(newDeal("rep01", "Live Flags " + principal).getId());
			var row = stageFrameFor(principal, id);
			assertEquals(false, row.get("canEdit"), principal);
			assertEquals(false, row.get("canChangeStage"), principal);
		}
	}

	@Test void a07_aManagerGetsTheEditFlags() throws Exception {
		var id = String.valueOf(newDeal("rep01", "Live Flags Manager").getId());
		var row = stageFrameFor("mgr01", id);
		assertEquals(true, row.get("canEdit"));
		assertEquals(true, row.get("canChangeStage"));
	}

	@Test void a08_aLineWritePublishesTheFlagsToo() throws Exception {
		var deal = newDeal("rep01", "Live Flags Line");
		var id = String.valueOf(deal.getId());
		var sink = connect("rep01");
		var line = "{\"fields\":{\"petId\":\"1\",\"quantity\":\"1\"}}";
		as("petstore-rep").post("/console/deals/" + id + "/lines", line).contentType("application/json").run().assertStatus(200);
		var ups = of(sink, "upsert", id);
		assertFalse(ups.isEmpty());
		assertEquals(true, ((Map<?,?>)ups.get(ups.size() - 1).get("row")).get("canEdit"));
	}

	private static void assertFlagsAfterReassign(String id, Sink rep01, Sink rep02) {
		var before = of(rep01, "upsert", id);
		assertEquals(1, before.size(), "the previous owner gets one upsert");
		var prev = (Map<?,?>)before.get(0).get("row");
		assertEquals("rep02", prev.get("owner"));
		assertEquals(false, prev.get("canEdit"));
		assertEquals(false, prev.get("canChangeStage"));
		var after = of(rep02, "upsert", id);
		assertEquals(1, after.size(), "the new owner gets one upsert");
		var next = (Map<?,?>)after.get(0).get("row");
		assertEquals("rep02", next.get("owner"));
		assertEquals(true, next.get("canEdit"));
		assertEquals(true, next.get("canChangeStage"));
	}

	@Test void a09_reassignFlipsTheFlagsForThePreviousAndNewOwner() throws Exception {
		var id = String.valueOf(newDeal("rep01", "Live Reassign One").getId());
		var rep01 = connect("rep01");
		var rep02 = connect("rep02");
		put(as("petstore-manager"), "/console/deals/" + id + "/owner", "{\"owner\":\"rep02\"}");
		assertFlagsAfterReassign(id, rep01, rep02);
	}

	@Test void a10_bulkReassignFlipsTheFlagsForThePreviousAndNewOwner() throws Exception {
		var id = String.valueOf(newDeal("rep01", "Live Reassign Bulk").getId());
		var rep01 = connect("rep01");
		var rep02 = connect("rep02");
		as("petstore-manager").post("/console/deals/bulk/owner", "{\"ids\":[\"" + id + "\"],\"idempotencyKey\":\"" + UUID.randomUUID() + "\",\"fields\":{\"owner\":\"rep02\"}}").contentType("application/json").run().assertStatus(200);
		assertFlagsAfterReassign(id, rep01, rep02);
	}
}
