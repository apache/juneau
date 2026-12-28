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

import static org.apache.juneau.bct.BctAssertions.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.settings.*;
import org.apache.juneau.http.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.mock.classic.*;
import org.junit.jupiter.api.*;

@SuppressWarnings({
	"resource" // MockRestClient is a no-op close.
})
class ConsoleWrites_Test extends TestBase {

	@Rest(path="/w")
	public static class Probe {
		@RestGet(path="/roles")
		public String roles(RestRequest req) {
			return String.join(",", ConsoleWrites.roles(req));
		}

		@RestGet(path="/actor")
		public String actor(RestRequest req) {
			return ConsoleWrites.actor(req);
		}

		@RestGet(path="/user")
		public String user(RestRequest req) {
			return String.valueOf(ConsoleWrites.currentUser(req));
		}

		@RestGet(path="/can/{owner}")
		public String can(RestRequest req, @Path("owner") String owner) {
			return String.valueOf(ConsoleWrites.canEdit(req, owner));
		}

		@RestPost(path="/edit/{owner}")
		public String edit(RestRequest req, @Path("owner") String owner) {
			ConsoleWrites.requireEdit(req, owner);
			return "ok";
		}

		@RestPost(path="/role/{role}")
		public String role(RestRequest req, @Path("role") String role) {
			ConsoleWrites.requireRole(req, role);
			return "ok";
		}
	}

	private static MockRestClient client() {
		return MockRestClient.create(Probe.class).noTrace().ignoreErrors().build();
	}

	private static String roles(String token) throws Exception {
		return client().get("/roles").header("Authorization", "Bearer " + token).run().assertStatus(200).getContent().asString();
	}

	private static void secure(boolean on, ThrowingRunnable r) throws Exception {
		Settings.get().setLocal(ConsoleWrites.SECURE_PROPERTY, String.valueOf(on));
		try {
			r.run();
		} finally {
			Settings.get().unsetLocal(ConsoleWrites.SECURE_PROPERTY);
		}
	}

	@FunctionalInterface
	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	//-----------------------------------------------------------------------------------------------------------------
	// a - roles
	//-----------------------------------------------------------------------------------------------------------------

	@Test void a01_adminTokenIsAdminAndManager() throws Exception {
		assertString("admin,manager", roles("petstore-admin"));
	}

	@Test void a02_repManagerViewerTokens() throws Exception {
		assertString("rep", roles("petstore-rep"));
		assertString("rep", roles("petstore-rep-04"));
		assertString("manager", roles("petstore-manager"));
		assertString("manager", roles("petstore-manager-02"));
		assertString("viewer", roles("petstore-viewer"));
	}

	@Test void a03_bearerPrefixIsCaseInsensitive() throws Exception {
		assertString("admin,manager", client().get("/roles").header("Authorization", "BEARER petstore-admin").run().assertStatus(200).getContent().asString());
	}

	@Test void a04_currentUserIsNullWithoutToken() throws Exception {
		assertString("null", client().get("/user").run().assertStatus(200).getContent().asString());
		assertString("rep02", client().get("/user").header("Authorization", "Bearer petstore-rep-02").run().assertStatus(200).getContent().asString());
	}

	//-----------------------------------------------------------------------------------------------------------------
	// b - unknown tokens and anonymous callers
	//-----------------------------------------------------------------------------------------------------------------

	@Test void b01_unknownTokenIs401WhenSecureOn() throws Exception {
		secure(true, () -> {
			client().get("/roles").header("Authorization", "Bearer nope").run().assertStatus(401);
			client().get("/actor").header("Authorization", "Bearer petstore-rep-07").run().assertStatus(401);
		});
	}

	@Test void b02_unknownTokenIs401WhenSecureOff() throws Exception {
		client().get("/roles").header("Authorization", "Bearer nope").run().assertStatus(401);
		client().get("/user").header("Authorization", "Bearer petstore-rep-07").run().assertStatus(401);
		client().post("/edit/rep01", "").header("Authorization", "Bearer petstore-user").run().assertStatus(401);
	}

	@Test void b03_noTokenSecureOnIsViewer() throws Exception {
		secure(true, () -> {
			assertString("viewer", client().get("/roles").run().assertStatus(200).getContent().asString());
			client().post("/edit/rep01", "").run().assertStatus(401);
			client().post("/role/manager", "").run().assertStatus(401);
		});
	}

	@Test void b04_noTokenSecureOffIsManager() throws Exception {
		assertString("manager", client().get("/roles").run().assertStatus(200).getContent().asString());
		assertString("true", client().get("/can/rep01").run().assertStatus(200).getContent().asString());
		client().post("/edit/rep01", "").run().assertStatus(200);
		client().post("/role/manager", "").run().assertStatus(200);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// c - edit rights
	//-----------------------------------------------------------------------------------------------------------------

	@Test void c01_repEditsOnlyOwn() throws Exception {
		var auth = "Bearer petstore-rep-02";
		assertString("true", client().get("/can/rep02").header("Authorization", auth).run().getContent().asString());
		assertString("false", client().get("/can/rep01").header("Authorization", auth).run().getContent().asString());
		client().post("/edit/rep02", "").header("Authorization", auth).run().assertStatus(200);
		client().post("/edit/rep01", "").header("Authorization", auth).run().assertStatus(403)
			.assertContent().isContains("rep02 cannot edit a deal owned by rep01");
	}

	@Test void c02_managerEditsAnyone() throws Exception {
		client().post("/edit/rep05", "").header("Authorization", "Bearer petstore-manager").run().assertStatus(200);
	}

	@Test void c03_viewerWriteIs403() throws Exception {
		var auth = "Bearer petstore-viewer";
		client().post("/edit/viewer", "").header("Authorization", auth).run().assertStatus(403);
		client().post("/role/manager", "").header("Authorization", auth).run().assertStatus(403);
		client().post("/role/viewer", "").header("Authorization", auth).run().assertStatus(200);
	}

	@Test void c04_requireRoleHonoursAdminImpliesManager() throws Exception {
		client().post("/role/manager", "").header("Authorization", "Bearer petstore-admin").run().assertStatus(200);
		client().post("/role/admin", "").header("Authorization", "Bearer petstore-manager").run().assertStatus(403);
	}

	//-----------------------------------------------------------------------------------------------------------------
	// d - the write gate
	//-----------------------------------------------------------------------------------------------------------------

	@Test void d01_gateIsOffByDefault() throws Exception {
		assertString("anonymous", ConsoleWrites.author(client().get("/actor").run().assertStatus(200).getContent().asString()));
		assertString("console", client().get("/actor").run().assertStatus(200).getContent().asString());
	}

	@Test void d02_settingTurnsGateOn() throws Exception {
		secure(true, () -> {
			var c = client();
			c.get("/actor").run().assertStatus(401);
			assertString("console:admin", c.get("/actor").header("Authorization", "Bearer petstore-admin").run().assertStatus(200).getContent().asString());
		});
		assertString("console", client().get("/actor").run().assertStatus(200).getContent().asString());
	}

	@Test void d03_settingFalseKeepsGateOff() throws Exception {
		secure(false, () -> assertString("console", client().get("/actor").run().assertStatus(200).getContent().asString()));
	}
}
