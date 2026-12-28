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

import static org.apache.juneau.petstore.console.pages.PillRenders.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.dto.*;

/**
 * One deal row of the Deals table.
 *
 * <p>
 * The row carries the account and contact names beside their ids, the lines still awaiting discount approval, and two
 * flags the server works out for the caller: whether the deal may be edited and whether its stage may be changed.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>row</jv> = DealView.<jsm>of</jsm>(<jv>deal</jv>, <js>"Acme Pets"</js>, <js>"Ada Lovelace"</js>, List.<jsm>of</jsm>(PetstoreRoles.<jsf>REP</jsf>), <js>"rep01"</js>);
 * 	<jc>// row.canEdit() is true only when the deal is owned by rep01</jc>
 * </p>
 *
 * @param id The deal id.
 * @param accountId The account the deal belongs to.
 * @param accountName The account's name, or an empty string if the account is gone.
 * @param contactId The contact the deal is with.
 * @param contactName The contact's name, or an empty string if the contact is gone.
 * @param name The deal name.
 * @param stage The stage.
 * @param amount The total of the deal's lines.
 * @param lineCount The number of lines.
 * @param probability The win probability, in percent.
 * @param pendingApprovals The number of lines awaiting discount approval.
 * @param approval {@link org.apache.juneau.petstore.console.pages.PillRenders#APPROVAL_PENDING} while a line awaits approval, else the empty string.
 * @param owner The owning rep.
 * @param expectedClose The expected close date, or <jk>null</jk>.
 * @param priority Whether the deal is flagged as a priority.
 * @param lostReason The reason the deal was lost, or <jk>null</jk>.
 * @param canEdit Whether the caller may edit this deal (server truth).
 * @param canChangeStage Whether the caller may change this deal's stage (server truth).
 * @param canReassign Whether the caller may hand this deal to another owner (server truth, managers only).
 * @param stageOptions The stages the caller may move this deal to from the table, or an empty list when the stage may not be changed there.
 */
public record DealView(long id, long accountId, String accountName, long contactId, String contactName, String name, DealStage stage, double amount,
	int lineCount, int probability, int pendingApprovals, String approval, String owner, LocalDate expectedClose, boolean priority, String lostReason,
	boolean canEdit, boolean canChangeStage, boolean canReassign, List<String> stageOptions) {

	/** The stages offered inline: the open ones.  Won and lost go through the stage dialog, which asks for a reason. */
	private static final List<String> OPEN_STAGES = Arrays.stream(DealStage.values()).filter(DealStage::isOpen).map(Enum::name).toList();

	/**
	 * Builds the row for a deal, as the caller's roles allow.
	 *
	 * @param d The deal.
	 * @param accountName The name of the deal's account.
	 * @param contactName The name of the deal's contact.
	 * @param roles The caller's roles.
	 * @param user The caller's principal name, or <jk>null</jk>.
	 * @return The row.
	 */
	public static DealView of(Deal d, String accountName, String contactName, List<String> roles, String user) {
		var changeStage = PetstoreRoles.canChangeStage(roles, user, d);
		return new DealView(d.getId(), d.getAccountId(), accountName == null ? "" : accountName, d.getContactId(), contactName == null ? "" : contactName,
			d.getName(), d.getStage(), d.getAmount(), d.getLineCount(), d.getProbability(), d.getPendingApprovals(),
			d.getPendingApprovals() > 0 ? APPROVAL_PENDING : "", d.getOwner(), d.getExpectedClose(), d.isPriority(), d.getLostReason(),
			PetstoreRoles.canEdit(roles, user, d.getOwner()), changeStage, PetstoreRoles.canReassign(roles), changeStage ? OPEN_STAGES : List.of());
	}

	/**
	 * The row a live frame carries, including the two flags worked out for the caller this view was built for.
	 *
	 * @return A new map, in column order.
	 */
	public Map<String,Object> frame() {
		var m = new LinkedHashMap<String,Object>();
		m.put("id", id);
		m.put("accountId", accountId);
		m.put("accountName", accountName);
		m.put("contactId", contactId);
		m.put("contactName", contactName);
		m.put("name", name);
		m.put("stage", String.valueOf(stage));
		m.put("amount", amount);
		m.put("lineCount", lineCount);
		m.put("probability", probability);
		m.put("pendingApprovals", pendingApprovals);
		m.put("approval", approval);
		m.put("owner", owner);
		m.put("expectedClose", expectedClose == null ? null : expectedClose.toString());
		m.put("priority", priority);
		m.put("lostReason", lostReason);
		m.put("canEdit", canEdit);
		m.put("canChangeStage", canChangeStage);
		m.put("canReassign", canReassign);
		m.put("stageOptions", stageOptions);
		return m;
	}
}
