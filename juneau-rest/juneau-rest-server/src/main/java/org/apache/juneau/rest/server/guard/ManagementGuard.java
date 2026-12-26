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
package org.apache.juneau.rest.server.guard;

import java.util.*;

import org.apache.juneau.http.response.*;
import org.apache.juneau.rest.server.*;

/**
 * {@link RestGuard} that applies a {@link ManagementLevel} to the operations of {@link ManagementEndpoint} classes.
 *
 * <p>
 * The framework places this guard in front of any other guard on a management operation, so both this guard and any
 * application guard must pass.  It is not meant to be listed in {@link Rest#guards() @Rest(guards)}; set
 * {@link Rest#management() @Rest(management)} instead.
 *
 * <p>
 * A refused request receives a 403 that carries no detail about the level, the roles or the guard.
 *
 * <ul>
 * 	<li>{@link ManagementLevel#DENY} - never allowed.
 * 	<li>{@link ManagementLevel#AUTHENTICATED} - allowed when the request has a user principal.
 * 	<li>{@link ManagementLevel#ROLES} - allowed when the request is in at least one of the configured roles.
 * 	<li>{@link ManagementLevel#DELEGATE} - always passes; the request is then decided only by the application's own guards.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link ManagementLevel}
 * 	<li class='jc'>{@link ManagementEndpoint}
 * </ul>
 */
public class ManagementGuard extends RestGuard {

	private final ManagementLevel level;
	private final Set<String> roles;

	/**
	 * Constructor.
	 *
	 * @param level The level to apply.  Must not be <jk>null</jk>.
	 * @param roles The roles used when the level is {@link ManagementLevel#ROLES}.  Can be <jk>null</jk>.
	 */
	public ManagementGuard(ManagementLevel level, Set<String> roles) {
		this.level = Objects.requireNonNull(level, "level");
		this.roles = roles == null ? Set.of() : Set.copyOf(roles);
	}

	/**
	 * Returns the level applied by this guard.
	 *
	 * @return The level applied by this guard.
	 */
	public ManagementLevel getLevel() { return level; }

	/**
	 * Returns the roles used when the level is {@link ManagementLevel#ROLES}.
	 *
	 * @return An unmodifiable set of roles.
	 */
	public Set<String> getRoles() { return roles; }

	@Override /* Overridden from RestGuard */
	public boolean guard(RestRequest req, RestResponse res) throws BasicHttpException {
		if (isRequestAllowed(req))
			return true;
		// Bare refusal: status only, no body and no detail about the level, the roles or the guard.
		res.setStatus(403);
		return false;
	}

	@Override /* Overridden from RestGuard */
	public boolean isRequestAllowed(RestRequest req) {
		return switch (level) {
			case DELEGATE -> true;
			case AUTHENTICATED -> req.getUserPrincipal() != null;
			case ROLES -> roles.stream().anyMatch(req::isUserInRole);
			case DENY -> false;
		};
	}
}
