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
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The contact row the Contacts table shows: the read-only viewer never receives a real email address or phone number,
 * on any of the endpoints that carry rows; a rep or manager sees the stored values.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class ContactView_Test extends TestBase {

	private static MockRestClient as(String token) {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer " + token).build();
	}

	private static PetStore store() {
		return PetstoreConsoleFixture.store();
	}

	private static JsonList rows(MockRestClient c) throws Exception {
		return new JsonList(c.get("/console/contacts/rows").run().assertStatus(200).getContent().asString());
	}

	@Test void a01_viewerNeverReceivesEmailOrPhone() throws Exception {
		var body = as("petstore-viewer").get("/console/contacts/rows").run().assertStatus(200).getContent().asString();
		var rows = new JsonList(body);
		assertFalse(rows.isEmpty());
		for (var row : rows.elements(JsonMap.class)) {
			assertEquals("\u2022\u2022\u2022@example.org", row.getString("email"));
			assertEquals("555-01\u2022\u2022", row.getString("phone"));
			assertEquals(false, row.getBoolean("canEdit"));
		}
		for (var c : store().getContacts()) {
			// other tests create contacts without an email or phone
			if (c.getEmail() != null)
				assertFalse(body.contains(c.getEmail()), c.getEmail());
			if (c.getPhone() != null)
				assertFalse(body.contains(c.getPhone() + "\""), c.getPhone());
		}
	}

	@Test void a02_repSeesRealValues() throws Exception {
		var real = new HashMap<Long,String>();
		for (var c : store().getContacts())
			real.put(c.getId(), c.getEmail() + "|" + c.getPhone());
		for (var token : new String[] {"petstore-rep", "petstore-manager"}) {
			var rows = rows(as(token));
			assertSize(real.size(), rows);
			for (var row : rows.elements(JsonMap.class))
				assertEquals(real.get(row.getLong("id")), row.getString("email") + "|" + row.getString("phone"), token);
		}
	}

	@Test void a03_viewerCacheSnapshotCarriesNoRealValues() throws Exception {
		var body = as("petstore-viewer").get("/console/contacts/cache/snapshot").run().assertStatus(200).getContent().asString();
		assertTrue(body.contains("example.org"));
		for (var c : store().getContacts())
			if (c.getEmail() != null)
				assertFalse(body.contains(c.getEmail()), c.getEmail());
	}

	@Test void a04_viewerCannotOpenTheEditForm() throws Exception {
		as("petstore-viewer").get("/console/contacts/form?id=1").run().assertStatus(403);
	}

	@Test void a05_viewerQueryRowsAreMasked() throws Exception {
		var body = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"email\"},{\"data\":\"phone\"}]}";
		var r = new JsonMap(as("petstore-viewer").post("/console/contacts/query", body).contentType("application/json").run().assertStatus(200).getContent().asString());
		for (var row : r.getList("data").elements(JsonMap.class))
			assertEquals("\u2022\u2022\u2022@example.org", row.getString("email"));
	}
}
