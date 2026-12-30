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

import org.apache.juneau.petstore.dto.*;

/**
 * <h2 class='section'>DealLineView</h2>
 * <p>
 * A deal line as read by {@link PetStoreClient}.
 * <p>
 * It carries the same properties as {@link DealLine}, including the values the server derives.  {@link DealLine}
 * marks those read-only so that a parser ignores them, which would leave a client with zeros.  This class has no
 * such marking, so the client reads what the server computed.
 */
public class DealLineView {

	/** The line ID. */
	public long id;

	/** The ID of the deal. */
	public long dealId;

	/** The ID of the pet. */
	public long petId;

	/** The quantity. */
	public int quantity;

	/** The unit price in US dollars. */
	public double unitPrice;

	/** The discount as a percentage. */
	public double discountPct;

	/** Whether a manager approved the discount. */
	public boolean discountApproved;

	/** The user who approved the discount. */
	public String approvedBy;

	/** The line total in US dollars, derived by the server. */
	public double lineTotal;

	/** Whether the line awaits discount approval, derived by the server. */
	public boolean pendingApproval;

	/** The name of the pet, for display. */
	public String petName;

	/** The species of the pet, for display. */
	public Species species;
}
