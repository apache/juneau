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
 * <h2 class='section'>Contact</h2>
 * <p>
 * A person at an {@link Account}.
 */
public class Contact {

	private long id;
	private long accountId;
	private String firstName;
	private String lastName;
	private String title;
	private String email;
	private String phone;
	private boolean primary;
	private String owner;
	private ContactStatus status;
	private Instant lastContactedAt;

	/**
	 * Returns the contact ID.
	 *
	 * @return The contact ID.
	 */
	public long getId() {
		return id;
	}

	/**
	 * Sets the contact ID.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setId(long value) {
		id = value;
		return this;
	}

	/**
	 * Returns the ID of the owning account.
	 *
	 * @return The ID of the owning account.
	 */
	public long getAccountId() {
		return accountId;
	}

	/**
	 * Sets the ID of the owning account.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setAccountId(long value) {
		accountId = value;
		return this;
	}

	/**
	 * Returns the first name.
	 *
	 * @return The first name.
	 */
	public String getFirstName() {
		return firstName;
	}

	/**
	 * Sets the first name.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setFirstName(String value) {
		firstName = value;
		return this;
	}

	/**
	 * Returns the last name.
	 *
	 * @return The last name.
	 */
	public String getLastName() {
		return lastName;
	}

	/**
	 * Sets the last name.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setLastName(String value) {
		lastName = value;
		return this;
	}

	/**
	 * Returns the job title.
	 *
	 * @return The job title.
	 */
	public String getTitle() {
		return title;
	}

	/**
	 * Sets the job title.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setTitle(String value) {
		title = value;
		return this;
	}

	/**
	 * Returns the email address.
	 *
	 * @return The email address.
	 */
	public String getEmail() {
		return email;
	}

	/**
	 * Sets the email address.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setEmail(String value) {
		email = value;
		return this;
	}

	/**
	 * Returns the phone number.
	 *
	 * @return The phone number.
	 */
	public String getPhone() {
		return phone;
	}

	/**
	 * Sets the phone number.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setPhone(String value) {
		phone = value;
		return this;
	}

	/**
	 * Returns the primary-contact flag; <jk>true</jk> if this is the account's primary contact.
	 *
	 * @return The primary-contact flag; <jk>true</jk> if this is the account's primary contact.
	 */
	public boolean isPrimary() {
		return primary;
	}

	/**
	 * Sets the primary-contact flag; <jk>true</jk> if this is the account's primary contact.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setPrimary(boolean value) {
		primary = value;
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
	public Contact setOwner(String value) {
		owner = value;
		return this;
	}

	/**
	 * Returns the lifecycle status.
	 *
	 * @return The lifecycle status.
	 */
	public ContactStatus getStatus() {
		return status;
	}

	/**
	 * Sets the lifecycle status.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setStatus(ContactStatus value) {
		status = value;
		return this;
	}

	/**
	 * Returns the time this contact was last reached, or <jk>null</jk> if never.
	 *
	 * @return The time this contact was last reached, or <jk>null</jk> if never.
	 */
	public Instant getLastContactedAt() {
		return lastContactedAt;
	}

	/**
	 * Sets the time this contact was last reached, or <jk>null</jk> if never.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Contact setLastContactedAt(Instant value) {
		lastContactedAt = value;
		return this;
	}
}
