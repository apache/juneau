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
package org.apache.juneau.microservice.management;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.servlet.*;

/**
 * Mixin flavor of the {@code /info} endpoint:  renders the running application's manifest
 * (build/version/git metadata) resolved from the host bean store.
 *
 * <p>
 * Composes into a host resource via {@link Rest#mixins() @Rest(mixins=InfoMixin.class)} and delegates to a
 * shared {@link InfoManager} worker so the mixin and {@link InfoResource resource} flavors cannot drift.
 * When no {@link org.apache.juneau.commons.runtime.ManifestFile ManifestFile} bean is present the endpoint
 * degrades cleanly to an empty map.
 *
 * <h2 class='section'>Default-deny security posture:</h2>
 *
 * <p>
 * This class implements {@link ReadOnlyManagementEndpoint}, so it is reachable by default (the management level is
 * {@code DELEGATE}) and the application's own guards decide.  Set {@link Rest#management() @Rest(management)} to
 * <js>"DENY"</js>, <js>"AUTHENTICATED"</js> or <js>"ROLES"</js> to restrict it.  The management check runs in front of any
 * {@link RestGuardList} the application registers, and both must pass.  A refused request receives a bare
 * {@code 403 Forbidden}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link InfoResource}
 * 	<li class='jc'>{@link InfoManager}
 * </ul>
 */
@Rest
public class InfoMixin extends RestMixin implements ReadOnlyManagementEndpoint {

	private final InfoManager manager = new InfoManager();

	/**
	 * [GET /info] - Application build/version/git metadata from the manifest.
	 *
	 * @param req The HTTP request.
	 * @return The manifest main attributes as a sorted map (empty when no manifest is registered).
	 */
	@RestGet(
		path="/info",
		summary="Application info",
		description="Renders the running application's manifest main attributes (build/version/git metadata)."
	)
	public JsonMap getInfo(RestRequest req) {
		return manager.getInfo(manager.resolveManifest(req.getContext()));
	}
}
