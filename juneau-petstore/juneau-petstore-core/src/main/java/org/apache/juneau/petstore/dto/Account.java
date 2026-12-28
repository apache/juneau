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
 * <h2 class='section'>Account</h2>
 * <p>
 * A business that buys pets and supplies: a shelter, breeder, vet clinic, pet shop or groomer.
 */
public class Account {

	private long id;
	private String name;
	private AccountIndustry industry;
	private AccountTier tier;
	private String city;
	private String region;
	private String owner;
	private AccountStatus status;
	private double annualRevenue;
	private Instant createdAt;
	private Instant lastActivityAt;

	/**
	 * Returns the account ID.
	 *
	 * @return The account ID.
	 */
	public long getId() {
		return id;
	}

	/**
	 * Sets the account ID.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setId(long value) {
		id = value;
		return this;
	}

	/**
	 * Returns the account name.
	 *
	 * @return The account name.
	 */
	public String getName() {
		return name;
	}

	/**
	 * Sets the account name.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setName(String value) {
		name = value;
		return this;
	}

	/**
	 * Returns the kind of business.
	 *
	 * @return The kind of business.
	 */
	public AccountIndustry getIndustry() {
		return industry;
	}

	/**
	 * Sets the kind of business.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setIndustry(AccountIndustry value) {
		industry = value;
		return this;
	}

	/**
	 * Returns the service tier.
	 *
	 * @return The service tier.
	 */
	public AccountTier getTier() {
		return tier;
	}

	/**
	 * Sets the service tier.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setTier(AccountTier value) {
		tier = value;
		return this;
	}

	/**
	 * Returns the city.
	 *
	 * @return The city.
	 */
	public String getCity() {
		return city;
	}

	/**
	 * Sets the city.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setCity(String value) {
		city = value;
		return this;
	}

	/**
	 * Returns the region or state.
	 *
	 * @return The region or state.
	 */
	public String getRegion() {
		return region;
	}

	/**
	 * Sets the region or state.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setRegion(String value) {
		region = value;
		return this;
	}

	/**
	 * Returns the owner, a rep or manager principal such as <c>rep01</c>.
	 *
	 * @return The owner, a rep or manager principal such as <c>rep01</c>.
	 */
	public String getOwner() {
		return owner;
	}

	/**
	 * Sets the owner, a rep or manager principal such as <c>rep01</c>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setOwner(String value) {
		owner = value;
		return this;
	}

	/**
	 * Returns the lifecycle status.
	 *
	 * @return The lifecycle status.
	 */
	public AccountStatus getStatus() {
		return status;
	}

	/**
	 * Sets the lifecycle status.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setStatus(AccountStatus value) {
		status = value;
		return this;
	}

	/**
	 * Returns the annual revenue in US dollars.
	 *
	 * @return The annual revenue in US dollars.
	 */
	public double getAnnualRevenue() {
		return annualRevenue;
	}

	/**
	 * Sets the annual revenue in US dollars.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setAnnualRevenue(double value) {
		annualRevenue = value;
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
	public Account setCreatedAt(Instant value) {
		createdAt = value;
		return this;
	}

	/**
	 * Returns the time of the most recent activity, or <jk>null</jk> if none.
	 *
	 * @return The time of the most recent activity, or <jk>null</jk> if none.
	 */
	public Instant getLastActivityAt() {
		return lastActivityAt;
	}

	/**
	 * Sets the time of the most recent activity, or <jk>null</jk> if none.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public Account setLastActivityAt(Instant value) {
		lastActivityAt = value;
		return this;
	}
}
