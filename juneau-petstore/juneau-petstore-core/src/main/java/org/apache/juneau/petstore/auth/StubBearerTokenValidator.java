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

import java.security.*;
import java.util.regex.*;

import org.apache.juneau.rest.server.auth.*;

/**
 * Stub {@link TokenValidator} for the petstore demo — recognises a fixed family of opaque bearer tokens.
 *
 * <p>
 * <b>NOT FOR PRODUCTION USE.</b>  This is a sample/demo validator that maps fixed token strings to fixed user
 * principals.  Real deployments should plug in {@code JwtTokenValidator} from {@code juneau-rest-server-auth-jwt}
 * (signed JWTs against a JWKS), an opaque-token store backed by a database, or RFC 7662 introspection.
 *
 * <p>
 * Token table:
 * <ul>
 * 	<li>{@code petstore-rep} → principal {@code "rep01"}; {@code petstore-rep-NN} (01..06) → {@code "repNN"}
 * 	<li>{@code petstore-manager} → principal {@code "mgr01"}; {@code petstore-manager-NN} (01..02) → {@code "mgrNN"}
 * 	<li>{@code petstore-viewer} → principal {@code "viewer"}
 * 	<li>{@code petstore-admin} → principal {@code "admin"}
 * </ul>
 *
 * <p>
 * The numbered forms are matched by pattern.  Any other token string throws {@link AuthenticationException} carrying a
 * {@code WWW-Authenticate: Bearer realm="petstore"} challenge — the {@code AuthFilterChain} in turn returns {@code 401}.
 */
public class StubBearerTokenValidator implements TokenValidator {

	private static final Pattern REP = Pattern.compile("petstore-rep(?:-(0[1-6]))?");
	private static final Pattern MANAGER = Pattern.compile("petstore-manager(?:-(0[12]))?");

	@Override
	public Principal validate(String token) throws AuthenticationException {
		var name = userFor(token);
		if (name == null)
			throw new AuthenticationException("Unknown bearer token").wwwAuthenticate("Bearer realm=\"petstore\"");
		return () -> name;
	}

	private static String userFor(String token) {
		if (token == null)
			return null;
		var m = REP.matcher(token);
		if (m.matches())
			return "rep" + (m.group(1) == null ? "01" : m.group(1));
		m = MANAGER.matcher(token);
		if (m.matches())
			return "mgr" + (m.group(1) == null ? "01" : m.group(1));
		return switch (token) {
			case "petstore-viewer" -> "viewer";
			case "petstore-admin" -> "admin";
			default -> null;
		};
	}
}
