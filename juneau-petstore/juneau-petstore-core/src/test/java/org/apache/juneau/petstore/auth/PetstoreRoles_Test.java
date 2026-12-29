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
package org.apache.juneau.petstore.auth;

import static org.apache.juneau.petstore.auth.PetstoreRoles.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

import org.apache.juneau.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.rest.server.auth.*;
import org.junit.jupiter.api.*;

class PetstoreRoles_Test extends TestBase {

	private static Deal deal(DealStage stage, String owner) {
		return new Deal().setStage(stage).setOwner(owner);
	}

	private static final List<String> REP = List.of(PetstoreRoles.REP);
	private static final List<String> MGR = List.of(MANAGER);
	private static final List<String> VIEW = List.of(VIEWER);

	//------------------------------------------------------------------------------------------------------------------
	// a - role table
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_roleTable() {
		assertEquals(List.of(ADMIN, MANAGER), forUser("admin", false));
		assertEquals(List.of(MANAGER), forUser("mgr01", true));
		assertEquals(List.of(MANAGER), forUser("mgr02", false));
		assertEquals(List.of(PetstoreRoles.REP), forUser("rep03", true));
		assertEquals(List.of(VIEWER), forUser("viewer", false));
	}

	@Test void a01b_roleNamesMatchExactly() {
		assertEquals(List.of(VIEWER), forUser("mgr", true));
		assertEquals(List.of(VIEWER), forUser("rep", true));
		assertEquals(List.of(VIEWER), forUser("repair01", true));
		assertEquals(List.of(VIEWER), forUser("mgr01x", true));
		assertEquals(List.of(VIEWER), forUser("rep-04", true));
	}

	@Test void a02_noTokenSecureOffIsManager() {
		assertEquals(List.of(MANAGER), forUser(null, false));
	}

	@Test void a03_noTokenSecureOnIsViewer() {
		assertEquals(List.of(VIEWER), forUser(null, true));
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - edit rights
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_canEditByRoleAndOwner() {
		assertTrue(canEdit(MGR, "mgr01", "rep02"));
		assertTrue(canEdit(forUser("admin", true), "admin", "rep02"));
		assertTrue(canEdit(REP, "rep02", "rep02"));
		assertFalse(canEdit(REP, "rep01", "rep02"));
		assertFalse(canEdit(VIEW, "viewer", "viewer"));
		assertFalse(canEdit(List.of(), "rep02", "rep02"));
	}

	@Test void b02_canEditDealNeedsAnOpenDeal() {
		assertTrue(canEditDeal(REP, "rep01", deal(DealStage.PROPOSAL, "rep01")));
		assertFalse(canEditDeal(REP, "rep01", deal(DealStage.WON, "rep01")));
		assertFalse(canEditDeal(REP, "rep01", deal(DealStage.LOST, "rep01")));
		assertFalse(canEditDeal(MGR, "mgr01", deal(DealStage.WON, "rep01")));
		assertFalse(canEditDeal(REP, "rep02", deal(DealStage.LEAD, "rep01")));
	}

	@Test void b03_canChangeStage() {
		assertFalse(canChangeStage(REP, "rep01", deal(DealStage.WON, "rep01")));
		assertFalse(canChangeStage(MGR, "mgr01", deal(DealStage.WON, "rep01")));
		assertTrue(canChangeStage(REP, "rep01", deal(DealStage.LOST, "rep01")));
		assertTrue(canChangeStage(MGR, "mgr01", deal(DealStage.LOST, "rep01")));
		assertFalse(canChangeStage(REP, "rep02", deal(DealStage.LOST, "rep01")));
		assertTrue(canChangeStage(REP, "rep01", deal(DealStage.LEAD, "rep01")));
	}

	@Test void b04_isManager() {
		assertTrue(isManager(MGR));
		assertTrue(isManager(forUser("admin", true)));
		assertFalse(isManager(REP));
		assertFalse(isManager(VIEW));
	}

	@Test void b05_canApproveNeedsManagerOpenDealAndPendingLine() {
		var pending = new DealLine().setDiscountPct(20).setDiscountApproved(false);
		var approved = new DealLine().setDiscountPct(20).setDiscountApproved(true);
		var none = new DealLine().setDiscountPct(5);
		assertTrue(canApprove(MGR, deal(DealStage.PROPOSAL, "rep01"), pending));
		assertFalse(canApprove(REP, deal(DealStage.PROPOSAL, "rep01"), pending));
		assertFalse(canApprove(MGR, deal(DealStage.WON, "rep01"), pending));
		assertFalse(canApprove(MGR, deal(DealStage.LOST, "rep01"), pending));
		assertFalse(canApprove(MGR, deal(DealStage.PROPOSAL, "rep01"), approved));
		assertFalse(canApprove(MGR, deal(DealStage.PROPOSAL, "rep01"), none));
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - tokens
	//------------------------------------------------------------------------------------------------------------------

	private static String user(String token) {
		return new StubBearerTokenValidator().validate(token).getName();
	}

	@Test void c01_tokensResolveToUsers() {
		assertEquals("rep01", user("petstore-rep"));
		assertEquals("rep01", user("petstore-rep-01"));
		assertEquals("rep06", user("petstore-rep-06"));
		assertEquals("mgr01", user("petstore-manager"));
		assertEquals("mgr02", user("petstore-manager-02"));
		assertEquals("viewer", user("petstore-viewer"));
		assertEquals("admin", user("petstore-admin"));
	}

	@Test void c02_otherSuffixesAreNotTokens() {
		for (var t : List.of("petstore-rep-07", "petstore-rep-00", "petstore-rep-1", "petstore-manager-03", "petstore-rep-001", "petstore-user", "petstore-viewer-01", "petstore-", "wrong-token"))
			assertThrows(AuthenticationException.class, () -> user(t), t);
	}
}
