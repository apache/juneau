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
package org.apache.juneau.rest.server.auth.oidc.rp;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.rest.server.auth.*;

import jakarta.servlet.http.*;

/**
 * {@link AuthFilter} that resolves the OIDC Relying Party session cookie into a {@link ClaimsPrincipal}
 * on each request, so {@code RoleBasedRestGuard} and {@code @Auth Principal} injection see the
 * filter-resolved identity (via {@link AuthenticatedRequestWrapper}) with zero downstream changes.
 *
 * <p>
 * Resolution is fail-open to <i>unauthenticated</i> (not 401): a request with no session cookie, or with
 * an expired / tampered / unknown cookie, returns {@link Optional#empty()} so the chain passes through
 * and the application's normal "not logged in" handling (typically a redirect to the login endpoint)
 * applies.  A valid session returns {@link AuthResult} carrying the session principal and roles.
 *
 * <p>
 * Like all {@link AuthFilter}s, this is usable standalone or composed inside an {@code AuthFilterChain}.
 * Note that Juneau's {@code MockRest} does not execute servlet filters, so integration tests drive
 * {@link #authenticate(HttpServletRequest)} / {@code doFilter} directly.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link OidcRelyingParty}
 * 	<li class='jc'>{@link AuthFilter}
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/OidcRelyingParty">OIDC Relying Party Login (juneau-rest-server-auth-oidc-rp)</a>
 * </ul>
 *
 * @since 10.0.0
 */
public class OidcSessionAuthFilter extends AuthFilter {

	private final SessionStore sessionStore;
	private final String cookieName;
	private final Clock clock;

	/**
	 * Constructor.
	 *
	 * @param sessionStore The session store to resolve cookies against.  Must not be <jk>null</jk>.
	 * @param cookieName The session cookie name.  Must not be <jk>null</jk> or blank.
	 */
	public OidcSessionAuthFilter(SessionStore sessionStore, String cookieName) {
		this(sessionStore, cookieName, Clock.systemUTC());
	}

	/**
	 * Constructor with an explicit clock.
	 *
	 * <p>
	 * The filter re-checks session expiry against this clock after the store lookup, so a custom
	 * {@link SessionStore} that does not apply expiry itself cannot yield a session that has already expired.
	 *
	 * @param sessionStore The session store to resolve cookies against.  Must not be <jk>null</jk>.
	 * @param cookieName The session cookie name.  Must not be <jk>null</jk> or blank.
	 * @param clock The clock used for the expiry check.  Must not be <jk>null</jk>.
	 */
	public OidcSessionAuthFilter(SessionStore sessionStore, String cookieName, Clock clock) {
		this.sessionStore = reqnn("sessionStore", sessionStore);
		this.cookieName = reqnb("cookieName", cookieName);
		this.clock = reqnn("clock", clock);
	}

	@Override /* Overridden from AuthFilter */
	public Optional<AuthResult> authenticate(HttpServletRequest req) throws AuthenticationException {
		var cookies = req.getCookies();
		if (cookies == null)
			return oe();
		String value = null;
		for (var c : cookies) {
			if (eq(cookieName, c.getName())) {
				value = c.getValue();
				break;
			}
		}
		if (isBlank(value))
			return oe();
		var session = sessionStore.lookup(value);
		if (session.isEmpty())
			return oe();
		var s = session.get();
		if (s.isExpired(clock.instant()))
			return oe();
		return o(AuthResult.of(s.principal(), s.roles()));
	}
}
