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

import org.apache.juneau.commons.bean.*;
import org.apache.juneau.petstore.service.*;

/**
 * <h2 class='section'>DealLine</h2>
 * <p>
 * One product line of a {@link Deal}: a quantity of a {@link Pet} at a unit price, with an optional discount.
 * <p>
 * A discount above {@link DealRules#DISCOUNT_LIMIT} is pending until a manager approves it.
 * The <c>lineTotal</c> and <c>pendingApproval</c> properties are derived: they are serialized but ignored when parsed.
 * The <c>petName</c> and <c>species</c> properties are display-only copies from the pet.
 */
@BeanType(ro="lineTotal,pendingApproval")
public class DealLine {

	private long id;
	private long dealId;
	private long petId;
	private int quantity;
	private double unitPrice;
	private double discountPct;
	private boolean discountApproved;
	private String approvedBy;
	private double lineTotal;
	private String petName;
	private Species species;

	/**
	 * Returns the line ID.
	 *
	 * @return The line ID.
	 */
	public long getId() {
		return id;
	}

	/**
	 * Sets the line ID.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setId(long value) {
		id = value;
		return this;
	}

	/**
	 * Returns the ID of the owning deal.
	 *
	 * @return The ID of the owning deal.
	 */
	public long getDealId() {
		return dealId;
	}

	/**
	 * Sets the ID of the owning deal.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setDealId(long value) {
		dealId = value;
		return this;
	}

	/**
	 * Returns the ID of the pet being sold.
	 *
	 * @return The ID of the pet being sold.
	 */
	public long getPetId() {
		return petId;
	}

	/**
	 * Sets the ID of the pet being sold.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setPetId(long value) {
		petId = value;
		return this;
	}

	/**
	 * Returns the quantity, at least 1.
	 *
	 * @return The quantity, at least 1.
	 */
	public int getQuantity() {
		return quantity;
	}

	/**
	 * Sets the quantity, at least 1.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setQuantity(int value) {
		quantity = value;
		return this;
	}

	/**
	 * Returns the unit price in US dollars.
	 *
	 * @return The unit price in US dollars.
	 */
	public double getUnitPrice() {
		return unitPrice;
	}

	/**
	 * Sets the unit price in US dollars.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setUnitPrice(double value) {
		unitPrice = value;
		return this;
	}

	/**
	 * Returns the discount percentage, 0 to 100.
	 *
	 * @return The discount percentage, 0 to 100.
	 */
	public double getDiscountPct() {
		return discountPct;
	}

	/**
	 * Sets the discount percentage, 0 to 100.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setDiscountPct(double value) {
		discountPct = value;
		return this;
	}

	/**
	 * Returns the discount-approved flag; <jk>true</jk> if a manager approved the discount.
	 *
	 * @return The discount-approved flag; <jk>true</jk> if a manager approved the discount.
	 */
	public boolean isDiscountApproved() {
		return discountApproved;
	}

	/**
	 * Sets the discount-approved flag; <jk>true</jk> if a manager approved the discount.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setDiscountApproved(boolean value) {
		discountApproved = value;
		return this;
	}

	/**
	 * Returns the manager who approved the discount, or <jk>null</jk>.
	 *
	 * @return The manager who approved the discount, or <jk>null</jk>.
	 */
	public String getApprovedBy() {
		return approvedBy;
	}

	/**
	 * Sets the manager who approved the discount, or <jk>null</jk>.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setApprovedBy(String value) {
		approvedBy = value;
		return this;
	}

	/**
	 * Returns the line total in US dollars, discounted and rounded to cents.
	 *
	 * @return The line total in US dollars, discounted and rounded to cents.
	 */
	public double getLineTotal() {
		return lineTotal;
	}

	/**
	 * Sets the line total in US dollars, discounted and rounded to cents.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setLineTotal(double value) {
		lineTotal = value;
		return this;
	}

	/**
	 * Returns the name of the pet, for display.
	 *
	 * @return The name of the pet, for display.
	 */
	public String getPetName() {
		return petName;
	}

	/**
	 * Sets the name of the pet, for display.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setPetName(String value) {
		petName = value;
		return this;
	}

	/**
	 * Returns the species of the pet, for display.
	 *
	 * @return The species of the pet, for display.
	 */
	public Species getSpecies() {
		return species;
	}

	/**
	 * Sets the species of the pet, for display.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public DealLine setSpecies(Species value) {
		species = value;
		return this;
	}

	/**
	 * Returns whether this line awaits discount approval.
	 *
	 * @return <jk>true</jk> if the discount is above {@link DealRules#DISCOUNT_LIMIT} and has not been approved.
	 */
	public boolean isPendingApproval() {
		return discountPct > DealRules.DISCOUNT_LIMIT && ! discountApproved;
	}
}
