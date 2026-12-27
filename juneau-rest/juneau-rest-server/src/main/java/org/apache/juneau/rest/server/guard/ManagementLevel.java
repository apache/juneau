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

/**
 * The access level applied to the management endpoints of a REST resource.
 *
 * <p>
 * Set with {@link org.apache.juneau.rest.server.Rest#management() @Rest(management)}, and with
 * {@link org.apache.juneau.rest.server.Rest#managementRoles() @Rest(managementRoles)} for {@link #ROLES}.
 * The level applies to every class that implements {@link ManagementEndpoint}.
 * When the setting is unset, each class uses its own default: {@link #DENY} for a plain {@link ManagementEndpoint}, and
 * {@link #DELEGATE} for a {@link ReadOnlyManagementEndpoint}.
 *
 * <p class='bjava'>
 * 	<ja>@Rest</ja>(mixins={AdminMixin.<jk>class</jk>, InfoMixin.<jk>class</jk>}, management=ManagementLevel.<jsf>ROLES_NAME</jsf>, managementRoles={<js>"admin"</js>,<js>"ops"</js>})
 * 	<jk>public class</jk> MyResource <jk>extends</jk> RestServlet {...}
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link ManagementGuard}
 * 	<li class='jc'>{@link ManagementEndpoint}
 * 	<li class='jc'>{@link ReadOnlyManagementEndpoint}
 * </ul>
 */
public enum ManagementLevel {

	/** Every management request is refused with 403.  This is the default for a plain {@link ManagementEndpoint}. */
	DENY,

	/** Management requests are allowed when the request has a user principal. */
	AUTHENTICATED,

	/** Management requests are allowed when the user holds one of the configured management roles. */
	ROLES,

	/** The default for a {@link ReadOnlyManagementEndpoint}.  The management check always passes; the request is then decided only by the application's own guards.  With no application guards, every caller is allowed. */
	DELEGATE;

	/** The name of {@link #DENY}, usable in annotation values. */
	public static final String DENY_NAME = "DENY";

	/** The name of {@link #AUTHENTICATED}, usable in annotation values. */
	public static final String AUTHENTICATED_NAME = "AUTHENTICATED";

	/** The name of {@link #ROLES}, usable in annotation values. */
	public static final String ROLES_NAME = "ROLES";

	/** The name of {@link #DELEGATE}, usable in annotation values. */
	public static final String DELEGATE_NAME = "DELEGATE";
}
