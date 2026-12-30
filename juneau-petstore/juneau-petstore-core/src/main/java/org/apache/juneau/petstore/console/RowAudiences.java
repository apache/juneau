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
package org.apache.juneau.petstore.console;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.function.*;

import org.apache.juneau.console.bus.*;
import org.apache.juneau.console.views.*;
import org.apache.juneau.petstore.auth.*;

/**
 * Publishes a live-row frame once per kind of subscriber, so each subscriber gets the row it would get from the page's
 * own row endpoint.
 *
 * <p>
 * The browser replaces a whole row when a frame arrives, so a frame has to carry what that subscriber may see (real or
 * masked values) and what that subscriber may do (the edit flags).  Subscribers fall into four kinds: managers, the
 * rep who owns the record, other reps, and everyone else (viewers and, depending on {@code petstore.secure},
 * anonymous callers).  All subscribers of one kind get the same row.
 *
 * <p>
 * Audiences follow the bus session's container principal ({@code BusSession.principalName()}, taken from
 * {@code getUserPrincipal()}).  The demo UI opens its sessions without a principal, so they follow the anonymous rule,
 * the same rule {@code /rows} applies to a request that carries no token.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	RowAudiences.<jsm>upsert</jsm>(<jsf>ROWS</jsf>, <js>"7"</js>, <js>"rep01"</js>, (<jv>roles</jv>, <jv>user</jv>) -&gt; <jsm>frameFor</jsm>(<jv>contact</jv>, <jv>roles</jv>, <jv>user</jv>));
 * </p>
 */
public final class RowAudiences {

	private enum Kind { MANAGER, OWNER, OTHER_REP, VIEWER }

	private RowAudiences() {}

	/**
	 * Publishes an upsert to every audience, each with its own row.
	 *
	 * @param rows The frame publisher.
	 * @param key The row key.
	 * @param owner The record's owner.
	 * @param rowFor Builds the row for a subscriber of the given roles and user.
	 */
	public static void upsert(RowFrames rows, String key, String owner, BiFunction<List<String>,String,Map<String,Object>> rowFor) {
		for (var kind : Kind.values())
			rows.upsertTo(s -> kindOf(s, owner) == kind, key, rowFor.apply(rolesOf(kind), userOf(kind, owner)));
	}

	/**
	 * Publishes an upsert to every audience and records it in a change log, so a browser that missed the frame can catch
	 * up from the log.
	 *
	 * <p>
	 * The log gets one entry per audience, each limited to the principals of that kind and carrying the same row the
	 * frame carries, so a caught-up row never differs from a live one.
	 *
	 * @param rows The frame publisher.
	 * @param log The change log that backs the table's catch-up.
	 * @param key The row key.
	 * @param owner The record's owner.
	 * @param rowFor Builds the row for a subscriber of the given roles and user.
	 */
	public static void upsert(RowFrames rows, ChangeLog log, String key, String owner, BiFunction<List<String>,String,Map<String,Object>> rowFor) {
		for (var kind : Kind.values()) {
			var row = rowFor.apply(rolesOf(kind), userOf(kind, owner));
			rows.upsertTo(s -> kindOf(s, owner) == kind, key, row);
			log.upsertTo(p -> kindOf(p, owner) == kind, key, row);
		}
	}

	private static List<String> rolesOf(Kind kind) {
		return List.of(switch (kind) {
			case MANAGER -> PetstoreRoles.MANAGER;
			case OWNER, OTHER_REP -> PetstoreRoles.REP;
			case VIEWER -> PetstoreRoles.VIEWER;
		});
	}

	private static String userOf(Kind kind, String owner) {
		return switch (kind) {
			case OWNER -> owner;
			case OTHER_REP -> "\u0000not-" + owner;
			default -> null;
		};
	}

	private static Kind kindOf(BusSession s, String owner) {
		return kindOf(s.principalName(), owner);
	}

	private static Kind kindOf(String principal, String owner) {
		var roles = ConsoleWrites.rolesOf(principal);
		if (PetstoreRoles.isManager(roles))
			return Kind.MANAGER;
		if (roles.contains(PetstoreRoles.REP))
			return eq(owner, ConsoleWrites.userOf(principal)) ? Kind.OWNER : Kind.OTHER_REP;
		return Kind.VIEWER;
	}
}
