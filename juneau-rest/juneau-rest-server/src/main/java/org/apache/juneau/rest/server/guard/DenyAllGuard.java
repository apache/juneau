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

import org.apache.juneau.commons.inject.*;
import org.apache.juneau.rest.server.*;

/**
 * Deny-all {@link RestGuard} &mdash; rejects every request with {@code 403 Forbidden}.
 *
 * <p>
 * A general-purpose guard for operations or resources that must never be reachable.  Because it is listed
 * in {@link Rest#guards() @Rest(guards)} or {@link RestOp#guards() @RestOp(guards)}, a
 * {@link Bean @Bean} {@link RestGuardList} registered on the resource
 * <b>replaces</b> the annotation-derived list (including this guard).
 *
 * <p>
 * The management endpoints (admin, info, version, metrics, OpenAPI, stats, loggers) do not use this guard.  They are
 * governed by {@link ManagementGuard} and {@link Rest#management() @Rest(management)}, which an application
 * guard list cannot replace.
 *
 * <h2 class='figure'>Example:</h2>
 *
 * <p class='bjava'>
 * 	<jc>// An operation that is never reachable.</jc>
 * 	<ja>@RestGet</ja>(path=<js>"/disabled"</js>, guards=DenyAllGuard.<jk>class</jk>)
 * 	<jk>public</jk> String disabled() {...}
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link RestGuard}
 * 	<li class='jc'>{@link RestGuardList}
 * 	<li class='ja'>{@link Rest#guards()}
 * 	<li class='ja'>{@link RestOp#guards()}
 * </ul>
 */
public class DenyAllGuard extends RestGuard {

	@Override /* Overridden from RestGuard */
	public boolean isRequestAllowed(RestRequest req) {
		return false;
	}
}
