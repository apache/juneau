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
package org.apache.juneau.petstore.service;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.math.*;
import java.util.*;

import org.apache.juneau.petstore.dto.*;

/**
 * <h2 class='section'>Deal rules</h2>
 *
 * <p>
 * Pure, stateless rules for {@link Deal}s and their {@link DealLine}s: money rounding, discount limits, stage
 * transitions and stock demand.  {@link PetStore} applies these under its store-wide lock.
 *
 * <p>
 * Rule violations are reported as {@link PetstoreConflictException}.
 */
public final class DealRules {

	/** Largest discount, in percent, a line may carry without manager approval. */
	public static final double DISCOUNT_LIMIT = 15.0;

	private DealRules() {}

	/**
	 * Rounds an amount to cents, rounding halves up.
	 *
	 * <p>
	 * The rounding goes through the shortest decimal text of the value, so <c>1.005</c> rounds to <c>1.01</c>.
	 *
	 * @param value The amount.
	 * @return The amount rounded to two decimal places.
	 */
	public static double round2(double value) {
		return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
	}

	/**
	 * Computes a line total.
	 *
	 * @param quantity The quantity.
	 * @param unitPrice The unit price.
	 * @param discountPct The discount in percent, 0 to 100.
	 * @return {@code quantity * unitPrice * (1 - discountPct / 100)}, rounded to cents.
	 */
	public static double lineTotal(int quantity, double unitPrice, double discountPct) {
		return round2(quantity * unitPrice * (1 - discountPct / 100));
	}

	/**
	 * Checks that a discount is within 0 to 100 percent.
	 *
	 * @param discountPct The discount in percent.
	 * @throws PetstoreConflictException If the value is outside 0 to 100, or is not a number.
	 */
	public static void checkDiscount(double discountPct) {
		if (Double.isNaN(discountPct) || discountPct < 0 || discountPct > 100)
			throw new PetstoreConflictException("Discount must be between 0 and 100");
	}

	/**
	 * Checks a stage move.
	 *
	 * <p>
	 * The rules are:
	 * <ul>
	 * 	<li>A {@link DealStage#WON} deal cannot change stage.
	 * 	<li>{@link DealStage#LOST} needs a lost reason.
	 * 	<li>A deal needs at least one line to be in any stage other than {@link DealStage#LEAD} and {@link DealStage#LOST}.
	 * 	<li>A {@link DealStage#LOST} deal may be reopened.
	 * </ul>
	 *
	 * <p>
	 * A move to the stage the deal is already in is always allowed; it changes nothing.
	 *
	 * @param from The current stage.
	 * @param to The target stage.
	 * @param lineCount The number of lines on the deal.
	 * @param lostReason The lost reason, used when moving to {@link DealStage#LOST}.
	 * @throws PetstoreConflictException If the move is refused.
	 */
	public static void checkTransition(DealStage from, DealStage to, int lineCount, String lostReason) {
		if (from == to)
			return;
		if (from == DealStage.WON)
			throw new PetstoreConflictException("A WON deal cannot change stage");
		if (to == DealStage.LOST && ib(lostReason))
			throw new PetstoreConflictException("LOST requires a lost reason");
		if (to != DealStage.LEAD && to != DealStage.LOST && lineCount < 1)
			throw new PetstoreConflictException("A deal needs at least one line to leave LEAD");
	}

	/**
	 * Sums the demand of a set of lines per pet.
	 *
	 * @param lines The lines.
	 * @return The total quantity per pet id, in pet-id order.
	 */
	public static Map<Long,Integer> demandByPet(List<DealLine> lines) {
		var m = new TreeMap<Long,Integer>();
		for (var line : lines)
			m.merge(line.getPetId(), line.getQuantity(), Integer::sum);
		return m;
	}
}
