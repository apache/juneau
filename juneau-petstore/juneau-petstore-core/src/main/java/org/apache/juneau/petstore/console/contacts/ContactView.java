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
package org.apache.juneau.petstore.console.contacts;

import static org.apache.juneau.petstore.auth.PetstoreRoles.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.dto.*;

/**
 * One contact row of the Contacts table.
 *
 * <p>
 * A read-only viewer never receives the stored email address or phone number: both are replaced by a fixed placeholder
 * before the row is built, so the real values are not in any response, frame or cached copy made for that viewer.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>row</jv> = ContactView.<jsm>of</jsm>(<jv>contact</jv>, <js>"Acme Pets"</js>, List.<jsm>of</jsm>(PetstoreRoles.<jsf>VIEWER</jsf>), <jk>null</jk>);
 * 	<jc>// row.email() is "&bull;&bull;&bull;@example.org"</jc>
 * </p>
 *
 * @param id The contact id.
 * @param accountId The account the contact belongs to.
 * @param accountName The account's name, or an empty string if the account is gone.
 * @param firstName The first name.
 * @param lastName The last name.
 * @param title The job title.
 * @param email The email address, or a placeholder for a viewer.
 * @param phone The phone number, or a placeholder for a viewer.
 * @param primary Whether this is the account's primary contact.
 * @param owner The owning rep.
 * @param status The status.
 * @param lastContactedAt When the contact was last reached, or <jk>null</jk>.
 * @param canEdit Whether the caller may edit this contact (server truth).
 */
public record ContactView(long id, long accountId, String accountName, String firstName, String lastName, String title, String email, String phone,
	boolean primary, String owner, ContactStatus status, Instant lastContactedAt, boolean canEdit) {

	/** The email shown in place of the real address. */
	public static final String MASKED_EMAIL = "\u2022\u2022\u2022@example.org";

	/** The phone number shown in place of the real number. */
	public static final String MASKED_PHONE = "555-01\u2022\u2022";

	/**
	 * Builds the row for a contact, as the caller's roles allow.
	 *
	 * @param c The contact.
	 * @param accountName The name of the contact's account.
	 * @param roles The caller's roles.
	 * @param user The caller's principal name, or <jk>null</jk>.
	 * @return The row.
	 */
	public static ContactView of(Contact c, String accountName, List<String> roles, String user) {
		return new ContactView(c.getId(), c.getAccountId(), accountName == null ? "" : accountName, c.getFirstName(), c.getLastName(), c.getTitle(),
			hides(roles) ? MASKED_EMAIL : c.getEmail(), hides(roles) ? MASKED_PHONE : c.getPhone(), c.isPrimary(), c.getOwner(), c.getStatus(),
			c.getLastContactedAt(), PetstoreRoles.canEdit(roles, user, c.getOwner()));
	}

	/**
	 * The row a live frame carries, as a map in column order.
	 *
	 * @return A new map.
	 */
	public Map<String,Object> frame() {
		var m = new LinkedHashMap<String,Object>();
		m.put("id", id);
		m.put("accountId", accountId);
		m.put("accountName", accountName);
		m.put("firstName", firstName);
		m.put("lastName", lastName);
		m.put("title", title);
		m.put("email", email);
		m.put("phone", phone);
		m.put("primary", primary);
		m.put("owner", owner);
		m.put("status", String.valueOf(status));
		m.put("lastContactedAt", lastContactedAt);
		m.put("canEdit", canEdit);
		return m;
	}

	private static boolean hides(List<String> roles) {
		return ! isManager(roles) && ! roles.contains(REP);
	}
}
