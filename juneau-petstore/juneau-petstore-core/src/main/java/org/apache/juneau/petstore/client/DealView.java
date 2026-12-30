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

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.dto.*;

/**
 * <h2 class='section'>DealView</h2>
 * <p>
 * A deal with its lines as read by {@link PetStoreClient}.
 * <p>
 * It carries the same properties as {@link Deal}, including the amount, line count, probability and pending
 * approvals that the server derives.  {@link Deal} marks those read-only so that a parser ignores them, which would
 * leave a client with zeros.  This class has no such marking, so the client reads what the server computed.
 */
public class DealView {

	/** The deal ID. */
	public long id;

	/** The ID of the account. */
	public long accountId;

	/** The ID of the contact. */
	public long contactId;

	/** The deal name. */
	public String name;

	/** The pipeline stage. */
	public DealStage stage;

	/** The sum of the line totals in US dollars, derived by the server. */
	public double amount;

	/** The number of lines, derived by the server. */
	public int lineCount;

	/** The win probability as a percentage, derived by the server from the stage. */
	public int probability;

	/** The number of lines awaiting discount approval, derived by the server. */
	public int pendingApprovals;

	/** The expected close date. */
	public LocalDate expectedClose;

	/** The owner. */
	public String owner;

	/** Whether the deal is a priority. */
	public boolean priority;

	/** The reason the deal was lost. */
	public String lostReason;

	/** When the deal was created. */
	public Instant createdAt;

	/** When the stage last changed. */
	public Instant stageChangedAt;

	/** The lines of the deal. */
	public List<DealLineView> lines = new ArrayList<>();
}
