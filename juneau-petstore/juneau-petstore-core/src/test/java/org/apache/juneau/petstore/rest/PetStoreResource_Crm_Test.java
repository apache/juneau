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
package org.apache.juneau.petstore.rest;

import static org.junit.jupiter.api.Assertions.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The contact, account and activity endpoints of {@link PetStoreResource}.
 *
 * <p>
 * Each test gets its own resource instance.  The classic rows are accounts 1-3, contacts 1-5 and activities 1-5.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close; Eclipse JDT @Owning warning is by design.
})
class PetStoreResource_Crm_Test extends TestBase {

	private static final String AUTH = "Authorization";

	private static MockRestClient client() {
		return MockRestClient.buildJsonLax(new PetStoreResource());
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - contacts
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_contactCrud() throws Exception {
		var c = client();
		assertEquals(5, c.get("/contacts").run().assertStatus(200).getContent().as(Contact[].class).length);
		var created = c.post("/contacts", new Contact().setAccountId(1).setFirstName("Ada").setLastName("Lovelace")).run().assertStatus(200).getContent().as(Contact.class);
		assertEquals("Lovelace", c.get("/contacts/" + created.getId()).run().getContent().as(Contact.class).getLastName());
		var updated = c.put("/contacts/" + created.getId(), new Contact().setTitle("Engineer")).run().assertStatus(200).getContent().as(Contact.class);
		assertEquals("Engineer", updated.getTitle());
		c.delete("/contacts/" + created.getId()).run().assertStatus(200);
		c.get("/contacts/" + created.getId()).run().assertStatus(404);
		c.get("/contacts/99999").run().assertStatus(404);
	}

	@Test void a02_deleteContactWithDealsIs409() throws Exception {
		var c = client();
		c.delete("/contacts/1").run().assertStatus(409);
	}

	@Test void a03_repCreatesOwnContactOnly() throws Exception {
		var c = client();
		var mine = c.post("/contacts", new Contact().setAccountId(1).setFirstName("A").setLastName("B")).header(AUTH, bearer("petstore-rep")).run().assertStatus(200).getContent().as(Contact.class);
		assertEquals("rep01", mine.getOwner());
		c.post("/contacts", new Contact().setAccountId(1).setFirstName("A").setLastName("B").setOwner("rep02")).header(AUTH, bearer("petstore-rep")).run().assertStatus(403);
		c.post("/contacts", new Contact().setAccountId(1).setFirstName("A").setLastName("B")).header(AUTH, bearer("petstore-viewer")).run().assertStatus(403);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - accounts
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_accountCrud() throws Exception {
		var c = client();
		assertEquals(3, c.get("/accounts").run().assertStatus(200).getContent().as(Account[].class).length);
		var created = c.post("/accounts", new Account().setName("Fresh Co")).run().assertStatus(200).getContent().as(Account.class);
		assertEquals("Fresh Co", c.get("/accounts/" + created.getId()).run().getContent().as(Account.class).getName());
		assertEquals("Reno", c.put("/accounts/" + created.getId(), new Account().setCity("Reno")).run().assertStatus(200).getContent().as(Account.class).getCity());
		c.delete("/accounts/" + created.getId()).run().assertStatus(200);
		c.get("/accounts/" + created.getId()).run().assertStatus(404);
	}

	@Test void b02_deleteAccountWithContactsIs409() throws Exception {
		var c = client();
		c.delete("/accounts/1").run().assertStatus(409);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - activities
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_activityCreateListGetDone() throws Exception {
		var c = client();
		var before = c.get("/activities").run().assertStatus(200).getContent().as(Activity[].class).length;
		var created = c.post("/activities", new Activity().setKind(ActivityKind.TASK).setSubject("Call back").setAccountId(1)).run().assertStatus(200).getContent().as(Activity.class);
		assertEquals(before + 1, c.get("/activities").run().getContent().as(Activity[].class).length);
		assertEquals("Call back", c.get("/activities/" + created.getId()).run().getContent().as(Activity.class).getSubject());
		var done = c.put("/activities/" + created.getId() + "/done").run().assertStatus(200).getContent().as(Activity.class);
		assertTrue(done.isDone());
		c.get("/activities/99999").run().assertStatus(404);
		c.put("/activities/99999/done").run().assertStatus(404);
	}

	@Test void c02_viewerActivityWriteIs403() throws Exception {
		var c = client();
		c.post("/activities", new Activity().setKind(ActivityKind.NOTE).setSubject("x").setAccountId(1)).header(AUTH, bearer("petstore-viewer")).run().assertStatus(403);
		c.get("/activities").header(AUTH, bearer("petstore-viewer")).run().assertStatus(200);
	}
}
