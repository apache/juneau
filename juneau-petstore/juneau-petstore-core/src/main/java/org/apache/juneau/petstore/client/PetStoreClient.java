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

import java.util.*;

import org.apache.juneau.http.*;
import org.apache.juneau.http.remote.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.dto.Contact;
import org.apache.juneau.petstore.rest.*;

/**
 * Typed client view of the petstore pet and CRM surface, consumed via {@code org.apache.juneau.rest.client.RestClient#remote(Class)}.
 *
 * <p>
 * Mirrors the pet, deal, contact, account and activity endpoints of {@link org.apache.juneau.petstore.rest.PetStoreResource} (mounted at
 * {@code /petstore} in both the Jetty and Spring Boot deployments). Demonstrates Juneau's REST client consuming
 * a REST resource written with Juneau's REST server — the client interface and the server resource live in
 * different modules but share nothing but the wire protocol and the DTOs.  Requests carry no bearer token, so
 * the server treats them as an anonymous manager unless {@code petstore.secure} is on.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/RestProxies">REST Proxies</a>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauPetstore">juneau-petstore</a>
 * </ul>
 */
@Remote(path="/petstore")
public interface PetStoreClient {

	/**
	 * Lists all pets.
	 *
	 * @return All pets.
	 */
	@RemoteGet("/pets")
	List<Pet> getPets();

	/**
	 * Retrieves a pet by ID.
	 *
	 * @param id The pet ID.
	 * @return The pet.
	 */
	@RemoteGet("/pets/{id}")
	Pet getPet(@Path("id") long id);

	/**
	 * Creates a new pet.
	 *
	 * @param pet The pet to create.
	 * @return The created pet (with assigned ID).
	 */
	@RemotePost("/pets")
	Pet addPet(@Content Pet pet);

	/**
	 * Lists all deals.
	 *
	 * @return All deals, without their lines.
	 */
	@RemoteGet("/deals")
	List<Deal> getDeals();

	/**
	 * Retrieves a deal, with its lines.
	 *
	 * @param id The deal ID.
	 * @return The deal, including its derived amount, line count, probability and pending approvals.
	 */
	@RemoteGet("/deals/{id}")
	DealView getDeal(@Path("id") long id);

	/**
	 * Creates a deal, with optional first lines.
	 *
	 * @param deal The deal.  Its amount and other derived values are ignored.
	 * @return The created deal, with its lines and derived values.
	 */
	@RemotePost("/deals")
	DealView createDeal(@Content DealWithLines deal);

	/**
	 * Lists the lines of a deal.
	 *
	 * @param dealId The deal ID.
	 * @return The lines.
	 */
	@RemoteGet("/deals/{dealId}/lines")
	List<DealLineView> getLines(@Path("dealId") long dealId);

	/**
	 * Adds a line to an open deal.
	 *
	 * @param dealId The deal ID.
	 * @param line The line: pet, quantity and optionally unit price and discount.
	 * @return The new line.
	 */
	@RemotePost("/deals/{dealId}/lines")
	DealLineView addLine(@Path("dealId") long dealId, @Content DealLine line);

	/**
	 * Changes a line of an open deal.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @param line The new values.
	 * @return The line.
	 */
	@RemotePut("/deals/{dealId}/lines/{lineId}")
	DealLineView updateLine(@Path("dealId") long dealId, @Path("lineId") long lineId, @Content DealLine line);

	/**
	 * Removes a line from an open deal.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 */
	@RemoteDelete("/deals/{dealId}/lines/{lineId}")
	void removeLine(@Path("dealId") long dealId, @Path("lineId") long lineId);

	/**
	 * Approves the discount on a line.
	 *
	 * @param dealId The deal ID.
	 * @param lineId The line ID.
	 * @return The line.
	 */
	@RemotePut("/deals/{dealId}/lines/{lineId}/approve")
	DealLineView approveDiscount(@Path("dealId") long dealId, @Path("lineId") long lineId);

	/**
	 * Lists all contacts.
	 *
	 * @return All contacts.
	 */
	@RemoteGet("/contacts")
	List<Contact> getContacts();

	/**
	 * Lists all accounts.
	 *
	 * @return All accounts.
	 */
	@RemoteGet("/accounts")
	List<Account> getAccounts();

	/**
	 * Lists all activities.
	 *
	 * @return All activities.
	 */
	@RemoteGet("/activities")
	List<Activity> getActivities();
}
