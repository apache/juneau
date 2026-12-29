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

import java.security.*;
import java.util.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.commons.settings.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.petstore.auth.*;
import org.apache.juneau.petstore.console.pages.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.auth.*;

import jakarta.servlet.http.*;

/**
 * The console's write gate.  Console writes are open by default; with {@code -Dpetstore.secure=true} each one
 * needs a demo bearer token ({@link StubBearerTokenValidator}), and the token's user decides the roles ({@link PetstoreRoles}).  Also names the audit actor.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@RestPost</ja>(path=<js>"/"</js>)
 * 	<jk>public</jk> Pet create(RestRequest <jv>req</jv>, <ja>@Content</ja> Pet <jv>pet</jv>) {
 * 		<jk>return</jk> store().createPet(<jv>pet</jv>, ConsoleWrites.<jsm>actor</jsm>(<jv>req</jv>));
 * 	}
 * </p>
 */
public final class ConsoleWrites {

	/** Setting (system property, environment, or any registered source) that turns on the console write gate. */
	public static final String SECURE_PROPERTY = "petstore.secure";

	private static final StubBearerTokenValidator VALIDATOR = new StubBearerTokenValidator();

	private ConsoleWrites() {}

	/**
	 * The viewer's roles, for {@code <@facts>}, server-side omission of role-gated cards and the write checks.
	 *
	 * <p>
	 * Never an authorization check by itself: writes still go through {@link #actor(RestRequest)},
	 * {@link #requireEdit(RestRequest, String)} or {@link #requireRole(RestRequest, String)}.
	 *
	 * @param req The request.
	 * @return The roles of the bearer token's user ({@link PetstoreRoles#forUser(String, boolean)}).
	 * @throws Unauthorized If the request carries a bearer token that is not known, whether or not {@code petstore.secure} is on.
	 */
	public static List<String> roles(RestRequest req) {
		return PetstoreRoles.forUser(currentUser(req), secure());
	}

	/**
	 * The user named by the request's bearer token.
	 *
	 * @param req The request.
	 * @return The principal name, or <jk>null</jk> when the request has no bearer token.
	 * @throws Unauthorized If the request carries a bearer token that is not known, whether or not {@code petstore.secure} is on.
	 */
	public static String currentUser(RestRequest req) {
		var auth = req.getHeaderParam("Authorization").asString().orElse(null);
		var token = auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7) ? auth.substring(7).trim() : null;
		if (token == null)
			return null;
		return VALIDATOR.validate(token).getName();
	}

	/**
	 * The caller of a live-row session request, so the bus filters rows for the same user the page's row endpoint does.
	 *
	 * <p>
	 * The container principal when there is one, else the user named by a known bearer token.  A request with no token,
	 * or a token that is not known, is anonymous here.
	 *
	 * @param req The servlet request.
	 * @return The caller, or <jk>null</jk> when anonymous.
	 */
	public static Principal principalOf(HttpServletRequest req) {
		var p = req.getUserPrincipal();
		if (p != null)
			return p;
		var auth = req.getHeader("Authorization");
		if (auth == null || ! auth.regionMatches(true, 0, "Bearer ", 0, 7))
			return null;
		try {
			return VALIDATOR.validate(auth.substring(7).trim());
		} catch (@SuppressWarnings("unused") AuthenticationException e) {
			return null;
		}
	}

	/**
	 * Resolves the {@code $me} token in a table query to the request's user, in place.
	 *
	 * <p>
	 * Call it once before the query, totals, groups or export read the request, so each of them filters for the same
	 * viewer.
	 *
	 * @param query The DataTables request.
	 * @param req The request.
	 * @return The same request, with each column filter resolved.
	 * @throws BadRequest If a filter uses {@code $me} and the request has no signed-in user.
	 * @throws Unauthorized If the request carries a bearer token that is not known.
	 */
	public static DataTablesRequest resolveViewer(DataTablesRequest query, RestRequest req) {
		try {
			return DataTablesQuery.resolveViewer(query, currentUser(req));
		} catch (BeanQuerySyntaxException e) {
			if (e.code() == BeanQuerySyntaxException.Code.UNKNOWN_VIEWER)
				throw new BadRequest(e.getMessage());
			throw e;
		}
	}

	/**
	 * Checks the write gate and returns the audit actor.
	 *
	 * @param req The request.
	 * @return {@code "console:<user>"} when a valid bearer token is present, else {@code "console"}.
	 * @throws Unauthorized If the gate is on and the token is missing, or the token is not known.
	 */
	public static String actor(RestRequest req) {
		var user = currentUser(req);
		if (user == null && secure())
			throw unauthorized();
		return user == null ? "console" : "console:" + user;
	}

	/**
	 * Whether the caller may edit a record.
	 *
	 * @param req The request.
	 * @param owner The record's owner.
	 * @return <jk>true</jk> if {@link PetstoreRoles#canEdit(List, String, String)} holds for the caller.
	 */
	public static boolean canEdit(RestRequest req, String owner) {
		return PetstoreRoles.canEdit(roles(req), currentUser(req), owner);
	}

	/**
	 * Requires that the caller may edit a record.
	 *
	 * @param req The request.
	 * @param owner The record's owner.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller may not edit the record.
	 */
	public static void requireEdit(RestRequest req, String owner) {
		var user = currentUser(req);
		requireUser(user);
		if (! PetstoreRoles.canEdit(PetstoreRoles.forUser(user, secure()), user, owner))
			throw new Forbidden(Labels.root().text("petstore.write.cannotEdit"), who(user), owner);
	}

	/**
	 * Requires that the caller holds a role.
	 *
	 * @param req The request.
	 * @param role The required role, e.g. {@link PetstoreRoles#MANAGER}.
	 * @throws Unauthorized If the gate is on and the request has no bearer token.
	 * @throws Forbidden If the caller does not hold the role.
	 */
	public static void requireRole(RestRequest req, String role) {
		var user = currentUser(req);
		requireUser(user);
		if (! PetstoreRoles.forUser(user, secure()).contains(role))
			throw new Forbidden("%s needs the %s role", who(user), role);
	}

	private static void requireUser(String user) {
		if (user == null && secure())
			throw unauthorized();
	}

	private static Unauthorized unauthorized() {
		return (Unauthorized)new Unauthorized("Console writes need the demo bearer token").setHeader("WWW-Authenticate", "Bearer realm=\"petstore\"");
	}

	/**
	 * The roles of a principal name, for a caller that is not a request (a live-row subscriber).
	 *
	 * @param principal The principal name as the bus recorded it ({@code rep01} or {@code console:rep01}), or <jk>null</jk> when anonymous.
	 * @return The roles ({@link PetstoreRoles#forUser(String, boolean)}); an anonymous principal follows {@code petstore.secure}.
	 */
	public static List<String> rolesOf(String principal) {
		return PetstoreRoles.forUser(userOf(principal), secure());
	}

	/**
	 * The bare user of a principal name.
	 *
	 * @param principal The principal name as the bus recorded it, or <jk>null</jk>.
	 * @return The user without the {@code console:} prefix, or <jk>null</jk> when the principal is missing or blank.
	 */
	public static String userOf(String principal) {
		if (principal == null)
			return null;
		var a = principal.replaceFirst("^console:?", "");
		return a.isEmpty() ? null : a;
	}

	private static String who(String user) {
		return user == null ? "anonymous" : user;
	}

	// Resolved on every call, so a changed setting (or a test override) takes effect immediately.
	private static boolean secure() {
		return Settings.get().get(SECURE_PROPERTY).asBoolean().orElse(false);
	}

	/**
	 * The audit actor reduced to the staging author.
	 *
	 * @param actor A {@link #actor(RestRequest)} value.
	 * @return The bare user ({@code "admin"}), or {@code "anonymous"} when writes are unsecured.
	 */
	public static String author(String actor) {
		var a = actor.replaceFirst("^console:?", "");
		return a.isEmpty() ? "anonymous" : a;
	}
}
