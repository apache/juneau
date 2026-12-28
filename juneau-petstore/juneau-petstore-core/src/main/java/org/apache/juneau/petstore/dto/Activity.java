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

/**
 * <h2 class='section'>Activity</h2>
 * <p>
 * A call, email, meeting, note, task or system-written change record, attached to an account and optionally a contact and a deal.
 */
public class Activity {

	private long id;
	private ActivityKind kind;
	private String subject;
	private String body;
	private Instant at;
	private String actor;
	private long accountId;
	private Long contactId;
	private Long dealId;
	private Instant dueAt;
	private boolean done;

	/**
	 * Returns the activity ID.
	 *
	 * @return The activity ID.
	 */
	public long getId() {
		return id;
	}

	/**
	 * Sets the activity ID.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setId(long value) {
		id = value;
		return this;
	}

	/**
	 * Returns the kind of activity.
	 *
	 * @return The kind of activity.
	 */
	public ActivityKind getKind() {
		return kind;
	}

	/**
	 * Sets the kind of activity.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setKind(ActivityKind value) {
		kind = value;
		return this;
	}

	/**
	 * Returns the subject line.
	 *
	 * @return The subject line.
	 */
	public String getSubject() {
		return subject;
	}

	/**
	 * Sets the subject line.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setSubject(String value) {
		subject = value;
		return this;
	}

	/**
	 * Returns the body text, a markdown subset.
	 *
	 * @return The body text, a markdown subset.
	 */
	public String getBody() {
		return body;
	}

	/**
	 * Sets the body text, a markdown subset.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setBody(String value) {
		body = value;
		return this;
	}

	/**
	 * Returns the time the activity happened.
	 *
	 * @return The time the activity happened.
	 */
	public Instant getAt() {
		return at;
	}

	/**
	 * Sets the time the activity happened.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setAt(Instant value) {
		at = value;
		return this;
	}

	/**
	 * Returns the who performed the activity.
	 *
	 * @return The who performed the activity.
	 */
	public String getActor() {
		return actor;
	}

	/**
	 * Sets the who performed the activity.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setActor(String value) {
		actor = value;
		return this;
	}

	/**
	 * Returns the ID of the account the activity belongs to.
	 *
	 * @return The ID of the account the activity belongs to.
	 */
	public long getAccountId() {
		return accountId;
	}

	/**
	 * Sets the ID of the account the activity belongs to.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setAccountId(long value) {
		accountId = value;
		return this;
	}

	/**
	 * Returns the ID of the related contact, or <jk>null</jk>.
	 *
	 * @return The ID of the related contact, or <jk>null</jk>.
	 */
	public Long getContactId() {
		return contactId;
	}

	/**
	 * Sets the ID of the related contact, or <jk>null</jk>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setContactId(Long value) {
		contactId = value;
		return this;
	}

	/**
	 * Returns the ID of the related deal, or <jk>null</jk>.
	 *
	 * @return The ID of the related deal, or <jk>null</jk>.
	 */
	public Long getDealId() {
		return dealId;
	}

	/**
	 * Sets the ID of the related deal, or <jk>null</jk>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setDealId(Long value) {
		dealId = value;
		return this;
	}

	/**
	 * Returns the due time of a task, or <jk>null</jk>.
	 *
	 * @return The due time of a task, or <jk>null</jk>.
	 */
	public Instant getDueAt() {
		return dueAt;
	}

	/**
	 * Sets the due time of a task, or <jk>null</jk>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setDueAt(Instant value) {
		dueAt = value;
		return this;
	}

	/**
	 * Returns the completion flag; <jk>true</jk> if the task is done.
	 *
	 * @return The completion flag; <jk>true</jk> if the task is done.
	 */
	public boolean isDone() {
		return done;
	}

	/**
	 * Sets the completion flag; <jk>true</jk> if the task is done.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Activity setDone(boolean value) {
		done = value;
		return this;
	}
}
