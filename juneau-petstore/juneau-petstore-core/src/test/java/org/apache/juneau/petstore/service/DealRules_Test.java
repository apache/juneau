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

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.junit.jupiter.api.*;

class DealRules_Test extends TestBase {

	private static DealLine line(long petId, int quantity) {
		return new DealLine().setPetId(petId).setQuantity(quantity);
	}

	private static String refusal(DealStage from, DealStage to, int lineCount, String reason) {
		var e = assertThrows(PetstoreConflictException.class, () -> DealRules.checkTransition(from, to, lineCount, reason));
		return e.getMessage();
	}

	//------------------------------------------------------------------------------------------------------------------
	// a - stage transitions
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_openStagesMoveFreelyWithLines() {
		for (var from : List.of(DealStage.LEAD, DealStage.QUALIFIED, DealStage.PROPOSAL, DealStage.NEGOTIATION))
			for (var to : DealStage.values())
				if (to != DealStage.LOST)
					assertDoesNotThrow(() -> DealRules.checkTransition(from, to, 1, null), from + " -> " + to);
	}

	@Test void a02_leavingLeadNeedsALine() {
		for (var to : List.of(DealStage.QUALIFIED, DealStage.PROPOSAL, DealStage.NEGOTIATION, DealStage.WON))
			assertEquals("A deal needs at least one line to leave LEAD", refusal(DealStage.LEAD, to, 0, null), "to " + to);
	}

	@Test void a03_leadMayBeLostWithoutLines() {
		assertDoesNotThrow(() -> DealRules.checkTransition(DealStage.LEAD, DealStage.LOST, 0, "no budget"));
	}

	@Test void a04_lostNeedsReason() {
		assertEquals("LOST requires a lost reason", refusal(DealStage.QUALIFIED, DealStage.LOST, 1, null));
		assertEquals("LOST requires a lost reason", refusal(DealStage.QUALIFIED, DealStage.LOST, 1, "  "));
		assertDoesNotThrow(() -> DealRules.checkTransition(DealStage.QUALIFIED, DealStage.LOST, 1, "price"));
	}

	@Test void a05_wonIsFinal() {
		for (var to : DealStage.values())
			if (to != DealStage.WON)
				assertEquals("A WON deal cannot change stage", refusal(DealStage.WON, to, 1, "x"), "to " + to);
	}

	@Test void a06_lostMayReopen() {
		assertDoesNotThrow(() -> DealRules.checkTransition(DealStage.LOST, DealStage.QUALIFIED, 1, null));
		assertDoesNotThrow(() -> DealRules.checkTransition(DealStage.LOST, DealStage.LEAD, 0, null));
		assertEquals("A deal needs at least one line to leave LEAD", refusal(DealStage.LOST, DealStage.QUALIFIED, 0, null));
	}

	@Test void a07_sameStageIsNotAMove() {
		for (var s : DealStage.values())
			assertDoesNotThrow(() -> DealRules.checkTransition(s, s, 0, null), "stage " + s);
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - money
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_round2Edges() {
		assertEquals(0.01, DealRules.round2(0.005));
		assertEquals(1.01, DealRules.round2(1.005));
		assertEquals(1e6, DealRules.round2(1e6));
		assertEquals(12.99, DealRules.round2(12.99f));
		assertEquals(0.0, DealRules.round2(0.0));
	}

	@Test void b02_lineTotalWithoutDiscount() {
		assertEquals(20.0, DealRules.lineTotal(2, 10.0, 0));
	}

	@Test void b03_fifteenIsNotPendingAboveIs() {
		assertEquals(15.0, DealRules.DISCOUNT_LIMIT);
		assertFalse(new DealLine().setDiscountPct(15.0).isPendingApproval());
		assertTrue(new DealLine().setDiscountPct(15.01).isPendingApproval());
	}

	@Test void b04_discountedTotalRoundsToCents() {
		assertEquals(26.22, DealRules.lineTotal(3, 9.99, 12.5));
	}

	@Test void b05_checkDiscountBounds() {
		assertDoesNotThrow(() -> DealRules.checkDiscount(0));
		assertDoesNotThrow(() -> DealRules.checkDiscount(100));
		assertDoesNotThrow(() -> DealRules.checkDiscount(15.01));
		for (var bad : new double[] { -1, -0.01, 100.01, Double.NaN }) {
			var e = assertThrows(PetstoreConflictException.class, () -> DealRules.checkDiscount(bad), "discount " + bad);
			assertEquals("Discount must be between 0 and 100", e.getMessage());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - demand
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_demandSumsLinesOfTheSamePet() {
		var m = DealRules.demandByPet(List.of(line(7, 2), line(3, 1), line(7, 2)));
		assertEquals(List.of(3L, 7L), List.copyOf(m.keySet()));
		assertEquals(1, m.get(3L));
		assertEquals(4, m.get(7L));
	}

	@Test void c02_demandOfNoLinesIsEmpty() {
		assertTrue(DealRules.demandByPet(List.of()).isEmpty());
	}
}
