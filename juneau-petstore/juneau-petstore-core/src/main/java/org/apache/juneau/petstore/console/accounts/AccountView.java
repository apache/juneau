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
package org.apache.juneau.petstore.console.accounts;

import java.time.*;

import org.apache.juneau.petstore.dto.*;

/**
 * One account row of the Accounts table: the account plus the viewer's {@code canEdit} flag.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>row</jv> = AccountView.<jsm>of</jsm>(<jv>account</jv>, <jk>true</jk>);
 * </p>
 *
 * @param id The account id.
 * @param name The account name.
 * @param industry The industry.
 * @param tier The tier.
 * @param city The city.
 * @param region The region.
 * @param owner The owning rep.
 * @param status The status.
 * @param annualRevenue The annual revenue, in dollars.
 * @param lastActivityAt When the account last saw an activity, or <jk>null</jk>.
 * @param canEdit Whether the viewer may edit this account (server truth; only a manager may).
 */
public record AccountView(long id, String name, AccountIndustry industry, AccountTier tier, String city, String region, String owner,
	AccountStatus status, double annualRevenue, Instant lastActivityAt, boolean canEdit) {

	/**
	 * Builds the row for an account.
	 *
	 * @param a The account.
	 * @param canEdit Whether the viewer may edit it.
	 * @return The row.
	 */
	public static AccountView of(Account a, boolean canEdit) {
		return new AccountView(a.getId(), a.getName(), a.getIndustry(), a.getTier(), a.getCity(), a.getRegion(), a.getOwner(), a.getStatus(),
			a.getAnnualRevenue(), a.getLastActivityAt(), canEdit);
	}
}
