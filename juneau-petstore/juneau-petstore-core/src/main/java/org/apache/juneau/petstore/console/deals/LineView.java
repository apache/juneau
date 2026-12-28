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
package org.apache.juneau.petstore.console.deals;

import java.util.*;

import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.petstore.dto.*;

/**
 * One line row of the Lines table of a deal.
 *
 * <p>
 * The row carries the line's own fields, the approval chip text, and two flags the server works out for the caller:
 * whether the line may be changed and whether its discount may be approved.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>row</jv> = LineView.<jsm>of</jsm>(<jv>deal</jv>, <jv>line</jv>, List.<jsm>of</jsm>(PetstoreRoles.<jsf>MANAGER</jsf>), <js>"mgr01"</js>);
 * 	<jc>// row.canApprove() is true only while the line's discount awaits approval</jc>
 * </p>
 *
 * @param id The line id.
 * @param dealId The deal the line belongs to.
 * @param petId The pet being sold.
 * @param petName The pet's name.
 * @param species The pet's species.
 * @param quantity The quantity.
 * @param unitPrice The unit price in US dollars.
 * @param discountPct The discount in percent.
 * @param approval The approval chip text: pending, approved, or the empty string for a line with no discount.
 * @param pendingApproval Whether the discount awaits a manager's approval.
 * @param lineTotal The line total in US dollars.
 * @param canEdit Whether the caller may change this line (server truth).
 * @param canApprove Whether the caller may approve this line's discount (server truth).
 */
public record LineView(long id, long dealId, long petId, String petName, Species species, int quantity, double unitPrice, double discountPct,
	String approval, boolean pendingApproval, double lineTotal, boolean canEdit, boolean canApprove) {

	/**
	 * Builds the row for a line, as the caller's roles allow.
	 *
	 * @param d The deal the line belongs to.
	 * @param l The line.
	 * @param roles The caller's roles.
	 * @param user The caller's principal name, or <jk>null</jk>.
	 * @return The row.
	 */
	public static LineView of(Deal d, DealLine l, List<String> roles, String user) {
		return new LineView(l.getId(), l.getDealId(), l.getPetId(), l.getPetName(), l.getSpecies(), l.getQuantity(), l.getUnitPrice(), l.getDiscountPct(),
			PillRenders.lineApprovalValue(l), l.isPendingApproval(), l.getLineTotal(), PetstoreRoles.canEditDeal(roles, user, d),
			PetstoreRoles.canApprove(roles, d, l));
	}
}
