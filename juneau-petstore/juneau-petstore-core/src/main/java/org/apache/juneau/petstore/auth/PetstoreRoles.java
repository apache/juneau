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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.regex.*;

import org.apache.juneau.petstore.dto.*;

/**
 * The demo roles and the edit rules that follow from them.
 *
 * <p>
 * A user is a {@code rep} (edits the records they own), a {@code manager} (edits anything and approves discounts),
 * a {@code viewer} (read-only) or the {@code admin} (also a manager).
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>roles</jv> = PetstoreRoles.<jsm>forUser</jsm>(<js>"rep02"</js>, <jk>true</jk>);  <jc>// ["rep"]</jc>
 * 	<jk>boolean</jk> <jv>mine</jv> = PetstoreRoles.<jsm>canEdit</jsm>(<jv>roles</jv>, <js>"rep02"</js>, <js>"rep02"</js>);  <jc>// true</jc>
 * </p>
 */
public final class PetstoreRoles {

	/** The role of a sales rep, who edits the records they own. */
	public static final String REP = "rep";

	/** The role of a manager, who edits any record and approves discounts. */
	public static final String MANAGER = "manager";

	/** The read-only role. */
	public static final String VIEWER = "viewer";

	/** The administrator role.  An administrator also holds {@link #MANAGER}. */
	public static final String ADMIN = "admin";

	/** The principal-name pattern of a manager user ({@code mgrNN}). */
	private static final Pattern MANAGER_USER = Pattern.compile("mgr\\d+");

	/** The principal-name pattern of a sales-rep user ({@code repNN}). */
	private static final Pattern REP_USER = Pattern.compile("rep\\d+");

	private PetstoreRoles() {}

	/**
	 * The roles of a user.
	 *
	 * @param user The principal name ({@code admin}, {@code mgrNN}, {@code repNN} or {@code viewer}), or <jk>null</jk> when the request has no token.
	 * @param secure Whether {@code petstore.secure} is on.
	 * @return The roles.  A missing user is a manager when {@code secure} is off, and a viewer when it is on.
	 */
	public static List<String> forUser(String user, boolean secure) {
		if (user == null)
			return List.of(secure ? VIEWER : MANAGER);
		if (eq(user, ADMIN))
			return List.of(ADMIN, MANAGER);
		if (MANAGER_USER.matcher(user).matches())
			return List.of(MANAGER);
		if (REP_USER.matcher(user).matches())
			return List.of(REP);
		return List.of(VIEWER);
	}

	/**
	 * Whether the roles may hold the manager powers.
	 *
	 * @param roles The caller's roles.
	 * @return <jk>true</jk> if the roles contain {@code manager}.
	 */
	public static boolean isManager(List<String> roles) {
		return roles.contains(MANAGER);
	}

	/**
	 * Whether a user may edit a record.
	 *
	 * @param roles The caller's roles.
	 * @param user The caller's principal name.
	 * @param owner The record's owner.
	 * @return <jk>true</jk> for a manager, or for a rep who owns the record.
	 */
	public static boolean canEdit(List<String> roles, String user, String owner) {
		return isManager(roles) || (roles.contains(REP) && eq(user, owner));
	}

	/**
	 * Whether a user may hand a record to another owner.
	 *
	 * <p>
	 * Kept apart from {@link #canEdit(List, String, String)}: a rep may edit the deals they own but only a manager
	 * reassigns them.
	 *
	 * @param roles The caller's roles.
	 * @return <jk>true</jk> for a manager.
	 */
	public static boolean canReassign(List<String> roles) {
		return isManager(roles);
	}

	/**
	 * Whether a user may edit the lines of a deal.
	 *
	 * @param roles The caller's roles.
	 * @param user The caller's principal name.
	 * @param d The deal.
	 * @return <jk>true</jk> if {@link #canEdit(List, String, String)} holds and the deal is open.
	 */
	public static boolean canEditDeal(List<String> roles, String user, Deal d) {
		return canEdit(roles, user, d.getOwner()) && d.getStage().isOpen();
	}

	/**
	 * Whether a user may change a deal's stage.
	 *
	 * <p>
	 * A lost deal may be reopened by its owner or a manager.  A won deal has no stage control.
	 *
	 * @param roles The caller's roles.
	 * @param user The caller's principal name.
	 * @param d The deal.
	 * @return <jk>true</jk> if {@link #canEdit(List, String, String)} holds and the deal is not won.
	 */
	public static boolean canChangeStage(List<String> roles, String user, Deal d) {
		return canEdit(roles, user, d.getOwner()) && d.getStage() != DealStage.WON;
	}

	/**
	 * Whether a user may approve a line's discount.
	 *
	 * @param roles The caller's roles.
	 * @param d The deal.
	 * @param l The line.
	 * @return <jk>true</jk> for a manager, on an open deal, when the line awaits approval.
	 */
	public static boolean canApprove(List<String> roles, Deal d, DealLine l) {
		return isManager(roles) && d.getStage().isOpen() && l.isPendingApproval();
	}
}
