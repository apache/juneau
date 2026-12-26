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
package org.apache.juneau.rest.server.ops;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.security.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.auth.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * End-to-end integration test for the {@link AdminMixin} management level crossed with an application
 * {@link BearerTokenGuard}.
 *
 * <p>
 * The management level guard and the application's {@code @Bean RestGuardList} are independent: a request
 * must pass both. A host that opens the management level still gets the bearer-token check on the admin paths,
 * and an application guard list that would allow the request never opens a denied management level.
 */
class AdminMixin_AuthIntegration_Test extends TestBase {

	private static final Principal ADMIN = () -> "admin";

	/** Accepts only "secret-token"; throws for anything else. */
	private static final TokenValidator FIXED_TOKEN = token -> {
		if (eq(token, "secret-token"))
			return ADMIN;
		throw new AuthenticationException("Invalid token");
	};

	@Rest(mixins=AdminMixin.class, management="DELEGATE")
	public static class A extends RestServlet {
		private static final long serialVersionUID = 1L;

		@Bean
		public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs)
				.append(BearerTokenGuard.create().realm("admin").validator(FIXED_TOKEN).build())
				.build();
		}

		@RestGet(path="/items") public String items() { return "items"; }
	}

	private static final MockRestClient ca = MockRestClient.buildLax(A.class);

	// -----------------------------------------------------------------------------------------
	// Missing token: 401 with bearer challenge - the management level is open, so the application's
	// AuthN guard is the one gating /admin/*.
	// -----------------------------------------------------------------------------------------

	@Test void a01_missingTokenReturns401OnAdminThreads() throws Exception {
		ca.get("/admin/threads")
			.run()
			.assertStatus(401)
			.assertHeader("WWW-Authenticate").is("Bearer realm=\"admin\"");
	}

	@Test void a02_missingTokenReturns401OnAdminHeap() throws Exception {
		ca.get("/admin/heap")
			.run()
			.assertStatus(401)
			.assertHeader("WWW-Authenticate").is("Bearer realm=\"admin\"");
	}

	@Test void a03_missingTokenReturns401OnCacheFlush() throws Exception {
		ca.post("/admin/cache/flush", "")
			.run()
			.assertStatus(401);
	}

	// -----------------------------------------------------------------------------------------
	// Invalid token: validator throws -> 401.
	// -----------------------------------------------------------------------------------------

	@Test void b01_invalidTokenReturns401() throws Exception {
		ca.get("/admin/threads").header("Authorization", "Bearer wrong-token")
			.run()
			.assertStatus(401)
			.assertHeader("WWW-Authenticate").is("Bearer realm=\"admin\"")
			.assertContent().asString().isContains("Invalid token");
	}

	// -----------------------------------------------------------------------------------------
	// Valid token: admin paths serve.
	// -----------------------------------------------------------------------------------------

	@Test void c01_validTokenServesThreads() throws Exception {
		ca.get("/admin/threads").header("Authorization", "Bearer secret-token")
			.run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("application/json");
	}

	@Test void c02_validTokenServesHeap() throws Exception {
		ca.get("/admin/heap").header("Authorization", "Bearer secret-token")
			.run()
			.assertStatus(200)
			.assertHeader("Content-Type").isContains("application/json");
	}

	@Test void c03_validTokenServesCacheFlush() throws Exception {
		ca.post("/admin/cache/flush", "").header("Authorization", "Bearer secret-token")
			.run()
			.assertStatus(200);
	}

	@Test void c04_validTokenServesHostEndpoint() throws Exception {
		ca.get("/items").header("Authorization", "Bearer secret-token")
			.run()
			.assertStatus(200)
			.assertContent().asString().isContains("items");
	}

	// -----------------------------------------------------------------------------------------
	// Both must pass: a valid token does not open a denied management level.
	// -----------------------------------------------------------------------------------------

	@Rest(mixins=AdminMixin.class)
	public static class D extends RestServlet {
		private static final long serialVersionUID = 1L;

		@Bean
		public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs)
				.append(BearerTokenGuard.create().realm("admin").validator(FIXED_TOKEN).build())
				.build();
		}
	}

	private static final MockRestClient cd = MockRestClient.buildLax(D.class);

	@Test void d01_validTokenDoesNotOpenDeniedManagementLevel() throws Exception {
		cd.get("/admin/threads").header("Authorization", "Bearer secret-token")
			.run()
			.assertStatus(403);
	}

	@Rest(mixins=AdminMixin.class, management="ROLES", managementRoles="admin")
	public static class E extends RestServlet {
		private static final long serialVersionUID = 1L;

		@Bean
		public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs)
				.append(BearerTokenGuard.create().realm("admin").validator(FIXED_TOKEN).build())
				.build();
		}
	}

	private static final MockRestClient ce = MockRestClient.buildLax(E.class);

	@Test void e01_rolesLevelAndTokenBothRequired() throws Exception {
		ce.get("/admin/threads").header("Authorization", "Bearer secret-token").roles("admin").run().assertStatus(200);
		ce.get("/admin/threads").header("Authorization", "Bearer secret-token").run().assertStatus(403);
		ce.get("/admin/threads").roles("admin").run().assertStatus(401);
	}
}
