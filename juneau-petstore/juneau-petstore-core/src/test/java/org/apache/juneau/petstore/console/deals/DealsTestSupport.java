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

import java.time.*;
import java.util.*;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.petstore.console.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;
import org.apache.juneau.rest.mock.classic.*;

/**
 * Shared set-up for the Deals tests: clients for each role, the shared store, and deals a test creates for itself so
 * that tests never depend on each other's rows.
 */
@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
final class DealsTestSupport {

	/** Every column the table asks for, so rows carry the caller flags. */
	static final String ALL = "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"stage\"},{\"data\":\"owner\"},"
		+ "{\"data\":\"pendingApprovals\"},{\"data\":\"canEdit\"},{\"data\":\"canChangeStage\"}]}";

	private DealsTestSupport() {}

	static MockRestClient client() {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json").build();
	}

	static MockRestClient as(String token) {
		return MockRestClient.create(PetstoreConsoleFixture.Host.class).noTrace().ignoreErrors().header("Accept", "application/json")
			.header("Authorization", "Bearer " + token).build();
	}

	static PetStore store() {
		return PetstoreConsoleFixture.store();
	}

	/** Runs a query and returns the answer. */
	static JsonMap query(MockRestClient c, String body) throws Exception {
		return new JsonMap(c.post("/console/deals/query", body).contentType("application/json").run().assertStatus(200).getContent().asString());
	}

	/** A query body with one column search: {@code column} matching {@code expression}. */
	static String where(String column, String expression) {
		return "{\"draw\":1,\"start\":0,\"length\":-1,\"columns\":[{\"data\":\"id\"},{\"data\":\"name\"},{\"data\":\"stage\"},{\"data\":\"owner\"},"
			+ "{\"data\":\"pendingApprovals\"},{\"data\":\"canEdit\"},{\"data\":\"canChangeStage\"},{\"data\":\"" + column + "\",\"search\":{\"value\":\"" + expression + "\"}}]}";
	}

	/** The row of a deal in the caller's view of the table, or <jk>null</jk>. */
	static JsonMap row(MockRestClient c, long id) throws Exception {
		for (var m : query(c, ALL).getList("data").elements(JsonMap.class))
			if (m.getLong("id") == id)
				return m;
		return null;
	}

	static Contact someContact() {
		return store().getContacts().iterator().next();
	}

	/** A new lead owned by {@code owner}, with one line (a deal needs one to leave the lead stage), expected to close on {@code close} (may be <jk>null</jk>). */
	static Deal newDeal(String owner, String name, LocalDate close) {
		var contact = someContact();
		return store().createDeal(new Deal().setAccountId(contact.getAccountId()).setContactId(contact.getId()).setName(name).setOwner(owner).setExpectedClose(close),
			List.of(new DealLine().setPetId(1).setQuantity(1)), "console:" + owner, false);
	}

	static Deal newDeal(String owner, String name) {
		return newDeal(owner, name, null);
	}

	/** A new lead owned by {@code owner} whose one line carries a discount above the limit a rep may give, so the line awaits approval. */
	static Deal newPendingDeal(String owner, String name) {
		var contact = someContact();
		return store().createDeal(new Deal().setAccountId(contact.getAccountId()).setContactId(contact.getId()).setName(name).setOwner(owner),
			List.of(new DealLine().setPetId(1).setQuantity(1).setDiscountPct(DealRules.DISCOUNT_LIMIT + 5)), "console:" + owner, false);
	}

	/** The first seeded deal in {@code stage}. */
	static Deal seeded(DealStage stage) {
		return store().getDeals().stream().filter(d -> d.getStage() == stage).findFirst().orElseThrow();
	}

	static String put(MockRestClient c, String path, String fields) throws Exception {
		return c.put(path, "{\"fields\":" + fields + "}").contentType("application/json").run().getContent().asString();
	}
}
