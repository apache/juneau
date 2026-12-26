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
package org.apache.juneau.console.bus;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.*;
import java.security.*;
import java.time.*;
import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.console.bus.ServerBus_Test.*;
import org.apache.juneau.marshall.collections.*;
import org.junit.jupiter.api.*;

import jakarta.servlet.http.*;

/**
 * Tests for {@link RowFrames}.
 */
class RowFrames_Test extends TestBase {

	private static final String TOPIC = "app.orders";

	private static ServerBus bus(boolean retain) {
		var policy = BusPolicy.create().anyCaller().downstream(TOPIC, retain).build();
		var b = new ServerBus(policy, Clock.systemUTC(), null);
		b.enableWebSocket("/juneau-bus/ws");
		return b;
	}

	private static HttpServletRequest req(String user) {
		Principal principal = () -> user;
		return (HttpServletRequest)Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class},
			(proxy, method, args) -> switch (method.getName()) {
				case "getUserPrincipal" -> principal;
				case "toString" -> "FakeRequest[" + user + "]";
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				default -> method.getReturnType() == boolean.class ? (Object)false : method.getReturnType() == int.class ? (Object)0 : null;
			});
	}

	private static RecordingSink connect(ServerBus bus, String user) throws Exception {
		var s = bus.openSession(req(user), JsonMap.of("v", 1, "bridge", "ops", "transport", "sse", "downstream", List.of(TOPIC), "upstream", List.of()));
		var sink = new RecordingSink();
		bus.connect(s, sink);
		sink.reset();
		return sink;
	}

	@Test void a01_upsert_publishesFrame() throws Exception {
		var bus = bus(false);
		var sink = connect(bus, "jb");
		assertTrue(RowFrames.create(bus, TOPIC).upsert("7", Map.of("id", "7", "status", "PLACED")));
		var f = sink.last();
		assertEquals("pub", f.get("type"));
		assertEquals(TOPIC, f.get("topic"));
		assertEquals(false, f.get("retained"));
		var p = (Map<?,?>)f.get("payload");
		assertEquals(1, ((Number)p.get("schemaVersion")).intValue());
		assertEquals("upsert", p.get("op"));
		assertEquals("7", p.get("key"));
		assertEquals(Map.of("id", "7", "status", "PLACED"), p.get("row"));
	}

	@Test void a02_remove_hasNoRow() throws Exception {
		var bus = bus(false);
		var sink = connect(bus, "jb");
		RowFrames.create(bus, TOPIC).remove("7");
		var p = (Map<?,?>)sink.last().get("payload");
		assertEquals("remove", p.get("op"));
		assertEquals("7", p.get("key"));
		assertFalse(p.containsKey("row"));
		assertTrue(bus.retainedJson(TOPIC).isEmpty(), "row frames are never retained");
	}

	@Test void a03_emptyKey_rejected() {
		var rf = RowFrames.create(bus(false), TOPIC);
		var noRow = Map.<String,Object>of();
		assertThrows(IllegalArgumentException.class, () -> rf.upsert("", noRow));
		assertThrows(IllegalArgumentException.class, () -> rf.remove(null));
	}

	@Test void a04_retainedTopic_rejected() {
		var retainedBus = bus(true);
		var e = assertThrows(IllegalArgumentException.class, () -> RowFrames.create(retainedBus, TOPIC));
		assertTrue(e.getMessage().contains("must not be retained"), e.getMessage());
	}

	@Test void a05_undeclaredAndFrameworkTopics_rejected() {
		var bus = bus(false);
		assertThrows(IllegalArgumentException.class, () -> RowFrames.create(bus, "bridge:orders"));
		assertThrows(IllegalArgumentException.class, () -> RowFrames.create(bus, "app.other"));
		assertThrows(IllegalArgumentException.class, () -> RowFrames.create(bus, null));
	}

	@Test void a06_oversizedRow_isRefusedWithE56() {
		var rf = RowFrames.create(bus(false), TOPIC);
		var big = Map.<String,Object>of("id", "1", "blob", "x".repeat(70_000));
		var e = assertThrows(IllegalArgumentException.class, () -> rf.upsert("1", big));
		assertTrue(e.getMessage().contains("E-56"), e.getMessage());
	}

	@Test void a07_upsertTo_andRemoveFrom_reachOnlyTheAudience() throws Exception {
		var bus = bus(false);
		var mine = connect(bus, "jb");
		var theirs = connect(bus, "eve");
		var rf = RowFrames.create(bus, TOPIC);
		assertEquals(1, rf.upsertTo(s -> eq(s.principalName(), "jb"), "7", Map.of("id", "7")));
		assertEquals(1, mine.frames.size());
		assertTrue(theirs.frames.isEmpty());
		assertEquals(1, rf.removeFrom(s -> eq(s.principalName(), "eve"), "7"));
		assertEquals(1, theirs.frames.size());
		assertEquals(1, mine.frames.size());
	}
}
