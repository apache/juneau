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
package org.apache.juneau.petstore.dto;

import java.time.*;

import org.apache.juneau.commons.bean.*;

/**
 * <h2 class='section'>Deal</h2>
 * <p>
 * A sale moving through the pipeline.  Its product lines are {@link DealLine}s.
 * <p>
 * The <c>amount</c>, <c>lineCount</c>, <c>probability</c> and <c>pendingApprovals</c> properties are derived by the service.
 * They are serialized for clients and queries but ignored when parsed.
 */
@BeanType(ro="amount,lineCount,probability,pendingApprovals")
public class Deal {

	private long id;
	private long accountId;
	private long contactId;
	private String name;
	private DealStage stage;
	private double amount;
	private int lineCount;
	private int probability;
	private int pendingApprovals;
	private LocalDate expectedClose;
	private String owner;
	private boolean priority;
	private String lostReason;
	private Instant createdAt;
	private Instant stageChangedAt;

	/**
	 * Returns the deal ID.
	 *
	 * @return The deal ID.
	 */
	public long getId() {
		return id;
	}

	/**
	 * Sets the deal ID.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setId(long value) {
		id = value;
		return this;
	}

	/**
	 * Returns the ID of the account.
	 *
	 * @return The ID of the account.
	 */
	public long getAccountId() {
		return accountId;
	}

	/**
	 * Sets the ID of the account.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setAccountId(long value) {
		accountId = value;
		return this;
	}

	/**
	 * Returns the ID of the contact.
	 *
	 * @return The ID of the contact.
	 */
	public long getContactId() {
		return contactId;
	}

	/**
	 * Sets the ID of the contact.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setContactId(long value) {
		contactId = value;
		return this;
	}

	/**
	 * Returns the deal name.
	 *
	 * @return The deal name.
	 */
	public String getName() {
		return name;
	}

	/**
	 * Sets the deal name.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setName(String value) {
		name = value;
		return this;
	}

	/**
	 * Returns the pipeline stage.
	 *
	 * @return The pipeline stage.
	 */
	public DealStage getStage() {
		return stage;
	}

	/**
	 * Sets the pipeline stage.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setStage(DealStage value) {
		stage = value;
		return this;
	}

	/**
	 * Returns the amount, the sum of the line totals in US dollars.
	 *
	 * @return The amount, the sum of the line totals in US dollars.
	 */
	public double getAmount() {
		return amount;
	}

	/**
	 * Sets the amount, the sum of the line totals in US dollars.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setAmount(double value) {
		amount = value;
		return this;
	}

	/**
	 * Returns the number of lines.
	 *
	 * @return The number of lines.
	 */
	public int getLineCount() {
		return lineCount;
	}

	/**
	 * Sets the number of lines.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setLineCount(int value) {
		lineCount = value;
		return this;
	}

	/**
	 * Returns the win probability as a percentage, derived from the stage.
	 *
	 * @return The win probability as a percentage, derived from the stage.
	 */
	public int getProbability() {
		return probability;
	}

	/**
	 * Sets the win probability as a percentage, derived from the stage.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setProbability(int value) {
		probability = value;
		return this;
	}

	/**
	 * Returns the number of lines awaiting discount approval.
	 *
	 * @return The number of lines awaiting discount approval.
	 */
	public int getPendingApprovals() {
		return pendingApprovals;
	}

	/**
	 * Sets the number of lines awaiting discount approval.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setPendingApprovals(int value) {
		pendingApprovals = value;
		return this;
	}

	/**
	 * Returns the expected close date.
	 *
	 * @return The expected close date.
	 */
	public LocalDate getExpectedClose() {
		return expectedClose;
	}

	/**
	 * Sets the expected close date.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setExpectedClose(LocalDate value) {
		expectedClose = value;
		return this;
	}

	/**
	 * Returns the owner, a rep or manager principal.
	 *
	 * @return The owner, a rep or manager principal.
	 */
	public String getOwner() {
		return owner;
	}

	/**
	 * Sets the owner, a rep or manager principal.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setOwner(String value) {
		owner = value;
		return this;
	}

	/**
	 * Returns the priority flag; <jk>true</jk> if the deal is high priority.
	 *
	 * @return The priority flag; <jk>true</jk> if the deal is high priority.
	 */
	public boolean isPriority() {
		return priority;
	}

	/**
	 * Sets the priority flag; <jk>true</jk> if the deal is high priority.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setPriority(boolean value) {
		priority = value;
		return this;
	}

	/**
	 * Returns the reason the deal was lost, or <jk>null</jk>.
	 *
	 * @return The reason the deal was lost, or <jk>null</jk>.
	 */
	public String getLostReason() {
		return lostReason;
	}

	/**
	 * Sets the reason the deal was lost, or <jk>null</jk>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setLostReason(String value) {
		lostReason = value;
		return this;
	}

	/**
	 * Returns the creation time.
	 *
	 * @return The creation time.
	 */
	public Instant getCreatedAt() {
		return createdAt;
	}

	/**
	 * Sets the creation time.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setCreatedAt(Instant value) {
		createdAt = value;
		return this;
	}

	/**
	 * Returns the time of the last stage change.
	 *
	 * @return The time of the last stage change.
	 */
	public Instant getStageChangedAt() {
		return stageChangedAt;
	}

	/**
	 * Sets the time of the last stage change.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Deal setStageChangedAt(Instant value) {
		stageChangedAt = value;
		return this;
	}
}
