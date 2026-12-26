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
package org.apache.juneau.petstore.console.orders;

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
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * Tests that the Orders page patches its rows live: the builder contract wires the rows subscription and the
 * write endpoints publish row frames.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class OrdersLiveRows_Test extends TestBase {

	private static final String TOPIC = "petstore.orders";

	private static MockRestClient client() {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	private static HttpServletRequest req() {
		Principal principal = () -> "jb";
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
		var bus = new OrdersRest().serverBus();
		var session = bus.openSession(req(), JsonMap.of("v", 1, "bridge", "orders-feed", "transport", "sse", "downstream", List.of(TOPIC), "upstream", List.of()));
		var sink = new Sink();
		bus.connect(session, sink);
		sink.frames.clear();
		return sink;
	}

	@Test void a01_builderContractWiresTheRowsSubscription() throws Exception {
		var c = client();
		var rsp = c.get("/console/orders?builder").accept("text/html").run().assertStatus(200);
		var json = assertPage(rsp.getContent().asString()).isValid().contract().toString();
		assertTrue(json.contains("rowIdField"), json);
		assertTrue(json.contains(TOPIC), json);
		assertTrue(json.contains("rows"), json);
		assertTrue(json.contains("orders-feed"), json);
	}

	private static long created(MockRestClient c) throws Exception {
		var r = new JsonMap(c.post("/console/orders", "{\"fields\":{\"petId\":\"1\"}}").contentType("application/json").run().assertStatus(200).getContent().asString());
		return r.getMap("row").getLong("id");
	}

	@Test void a02_createPublishesAnUpsert() throws Exception {
		var sink = connect();
		var id = String.valueOf(created(client()));
		var ups = sink.payloads().stream().filter(p -> eq("upsert", p.get("op")) && eq(id, p.get("key"))).toList();
		assertEquals(1, ups.size(), "create publishes one upsert keyed by the order id");
		assertEquals("PLACED", ((Map<?,?>)ups.get(0).get("row")).get("status"));
	}

	@Test void a03_approveThenCancelPublishUpsertThenRemove() throws Exception {
		var c = client();
		var id = String.valueOf(created(c));
		var sink = connect();
		c.post("/console/orders/" + id + "/approve", "{}").contentType("application/json").run().assertStatus(200);
		var ups = sink.payloads().stream().filter(p -> eq("upsert", p.get("op")) && eq(id, p.get("key"))).toList();
		assertEquals(1, ups.size(), "approve publishes one upsert keyed by the order id");
		assertEquals("APPROVED", ((Map<?,?>)ups.get(0).get("row")).get("status"));
		c.delete("/console/orders/" + id).run().assertStatus(200);
		var rms = sink.payloads().stream().filter(p -> eq("remove", p.get("op")) && eq(id, p.get("key"))).toList();
		assertEquals(1, rms.size(), "cancel publishes a remove keyed by the order id");
	}
}
