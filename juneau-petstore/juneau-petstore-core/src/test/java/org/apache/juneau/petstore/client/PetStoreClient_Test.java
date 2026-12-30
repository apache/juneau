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
package org.apache.juneau.petstore.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.rest.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

/**
 * The {@link PetStoreClient} remote interface against an in-process {@link PetStoreResource}.
 */
class PetStoreClient_Test extends TestBase {

	private static PetStoreResource resource() {
		return new PetStoreResource();
	}

	private static PetStoreClient client(PetStoreResource resource, String token) {
		var b = MockRestClient.create(resource).json().allowPrivateUrls(true);
		if (token != null)
			b.header("Authorization", "Bearer " + token);
		return b.build().getRemote(PetStoreClient.class, "http://localhost");
	}

	private static PetStoreClient client() {
		return client(resource(), null);
	}

	@Test void a01_linesRoundTrip() {
		var c = client();
		var deal = c.getDeal(101);
		assertEquals(2, deal.lines.size());
		var added = c.addLine(101, new DealLine().setPetId(4).setQuantity(1).setDiscountPct(5));
		assertEquals(5.0, added.discountPct);
		assertEquals(3, c.getLines(101).size());
		var changed = c.updateLine(101, added.id, new DealLine().setQuantity(2).setDiscountPct(7.5));
		assertEquals(2, changed.quantity);
		assertEquals(7.5, changed.discountPct);
		c.removeLine(101, added.id);
		assertEquals(2, c.getLines(101).size());
		assertEquals(3, c.getDeals().size());
		assertEquals(5, c.getContacts().size());
		assertEquals(3, c.getAccounts().size());
		assertEquals(5, c.getActivities().size());
	}

	@Test void a02_approveDiscount() {
		// Without a token the caller is treated as a manager; the rep token makes the discount pending.
		var r = resource();
		var line = client(r, "petstore-rep").addLine(101, new DealLine().setPetId(4).setQuantity(1).setDiscountPct(20));
		assertTrue(line.pendingApproval);
		var approved = client(r, "petstore-manager").approveDiscount(101, line.id);
		assertFalse(approved.pendingApproval);
		assertTrue(approved.discountApproved);
	}

	@Test void a03_createDealWithLines() {
		var c = client();
		var body = new DealWithLines();
		body.setAccountId(1).setContactId(1).setName("Via client").setOwner("rep01");
		body.setLines(List.of(new DealLine().setPetId(1).setQuantity(1)));
		var created = c.createDeal(body);
		assertEquals(1, c.getDeal(created.id).lines.size());
	}

	@Test void a04_derivedDealFieldsAreReadable() {
		var deal = client().getDeal(101);
		assertEquals(deal.lines.size(), deal.lineCount);
		assertEquals(deal.lines.stream().mapToDouble(l -> l.lineTotal).sum(), deal.amount, 0.001);
		assertTrue(deal.amount > 0);
		assertTrue(deal.probability > 0);
		assertEquals(deal.lines.stream().filter(l -> l.pendingApproval).count(), deal.pendingApprovals);
		assertTrue(deal.lines.stream().allMatch(l -> l.lineTotal > 0));
	}
}
