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
package org.apache.juneau.rest.server.management;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.security.*;
import java.util.*;
import java.util.logging.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.convention.*;
import org.apache.juneau.rest.server.docs.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.ops.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Tests for the management level guard: {@link ManagementLevel}, {@link ManagementEndpoint}, {@link ManagementGuard},
 * and the {@code @Rest(management, managementRoles)} attributes.
 */
class ManagementGuard_Test extends TestBase {

	private static final Principal USER = () -> "user";

	/** A management class used to probe each level; one operation at {@code /probe}. */
	@Rest
	public static class ProbeMixin extends RestMixin implements ManagementEndpoint {
		@RestGet(path="/probe")
		public String probe() { return "ok"; }
	}

	/** A non-management mixin that must never be gated. */
	@Rest
	public static class PlainMixin extends RestMixin {
		@RestGet(path="/plain")
		public String plain() { return "plain"; }
	}

	private static MockRestClient client(Class<?> c) {
		return MockRestClient.buildLax(c);
	}

	// =================================================================================
	// A. Default deny, parameterized over every management class
	// =================================================================================

	@Rest(mixins={AdminMixin.class})        public static class HAdmin extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={VersionMixin.class})      public static class HVersion extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={OpenApiMixin.class})      public static class HOpenApi extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={RedocMixin.class})        public static class HRedoc extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={SwaggerUiMixin.class})    public static class HSwaggerUi extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={StatsMixin.class})        public static class HStats extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(mixins={LoggersMixin.class})      public static class HLoggers extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(children={AdminResource.class})   public static class HAdminRes extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(children={VersionResource.class}) public static class HVersionRes extends RestServlet { private static final long serialVersionUID = 1L; }
	@Rest(children={LoggersResource.class}) public static class HLoggersRes extends RestServlet { private static final long serialVersionUID = 1L; }

	static Stream<Arguments> deniedByDefault() {
		return Stream.of(
			Arguments.of(HAdmin.class, "/admin/threads"),
			Arguments.of(HOpenApi.class, "/openapi.json"),
			Arguments.of(HRedoc.class, "/redoc"),
			Arguments.of(HSwaggerUi.class, "/swagger"),
			Arguments.of(HLoggers.class, "/loggers"),
			Arguments.of(HAdminRes.class, "/admin/threads"),
			Arguments.of(HLoggersRes.class, "/loggers"),
			Arguments.of(AdminServlet.class, "/threads")
		);
	}

	@ParameterizedTest @MethodSource("deniedByDefault")
	void a01_deniedByDefault(Class<?> host, String path) throws Exception {
		var c = client(host);
		c.get(path).run().assertStatus(403);
		c.get(path).userPrincipal(USER).roles("admin").run().assertStatus(403);
	}

	static Stream<Arguments> openByDefault() {
		return Stream.of(
			Arguments.of(HVersion.class, "/version"),
			Arguments.of(HStats.class, "/stats"),
			Arguments.of(HVersionRes.class, "/version"),
			Arguments.of(VersionServlet.class, "/version")
		);
	}

	@ParameterizedTest @MethodSource("openByDefault")
	void a01b_readOnlyClassesReachableByDefault(Class<?> host, String path) throws Exception {
		client(host).get(path).run().assertStatus(200);
	}

	@Rest(mixins={VersionMixin.class}, management="DENY")
	public static class HVersionDeny extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={VersionMixin.class, AdminMixin.class}, management="DELEGATE")
	public static class HAllDelegate extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={VersionMixin.class, AdminMixin.class}, management="AUTHENTICATED")
	public static class HAllAuth extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={VersionMixin.class, AdminMixin.class, OpenApiMixin.class, RedocMixin.class})
	public static class HMixed extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void a01c_explicitLevelOverridesEveryClass() throws Exception {
		client(HVersionDeny.class).get("/version").run().assertStatus(403);
		var d = client(HAllDelegate.class);
		d.get("/version").run().assertStatus(200);
		d.get("/admin/threads").run().assertStatus(200);
		var a = client(HAllAuth.class);
		a.get("/version").run().assertStatus(403);
		a.get("/admin/threads").run().assertStatus(403);
		a.get("/version").userPrincipal(USER).run().assertStatus(200);
		a.get("/admin/threads").userPrincipal(USER).run().assertStatus(200);
	}

	@Test void a01d_unsetUsesPerClassDefaultsOnOneHost() throws Exception {
		var c = client(HMixed.class);
		c.get("/version").run().assertStatus(200);
		c.get("/admin/threads").run().assertStatus(403);
		c.get("/openapi.json").run().assertStatus(403);
		c.get("/redoc").run().assertStatus(403);
	}

	@Test void a01e_uiAgreesWithDocumentAtEveryLevel() throws Exception {
		// Default (DENY): document and page are both refused.
		var denied = client(HOpenApiRedoc.class);
		denied.get("/openapi.json").run().assertStatus(403);
		denied.get("/redoc").run().assertStatus(403);
		// AUTHENTICATED: refused without a principal, served with one.
		var auth = client(HOpenApiRedocAuth.class);
		auth.get("/openapi.json").run().assertStatus(403);
		auth.get("/redoc").run().assertStatus(403);
		auth.get("/openapi.json").userPrincipal(USER).run().assertStatus(200);
		// The page needs an HTML serializer this host does not register, so only check that the guard let it through.
		assertNotEquals(403, auth.get("/redoc").userPrincipal(USER).run().getStatusCode());
		// DELEGATE: both served.
		var open = client(HOpenApiRedocDelegate.class);
		open.get("/openapi.json").run().assertStatus(200);
		assertNotEquals(403, open.get("/redoc").run().getStatusCode());
	}

	@Rest(mixins={OpenApiMixin.class, RedocMixin.class})
	public static class HOpenApiRedoc extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={OpenApiMixin.class, RedocMixin.class}, management="AUTHENTICATED")
	public static class HOpenApiRedocAuth extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={OpenApiMixin.class, RedocMixin.class}, management="DELEGATE")
	public static class HOpenApiRedocDelegate extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void a02_everyManagementClassCarriesTheMarker() {
		for (var c : List.of(AdminMixin.class, AdminResource.class, AdminServlet.class, VersionMixin.class,
				VersionResource.class, VersionServlet.class, OpenApiMixin.class, RedocMixin.class, SwaggerUiMixin.class,
				StatsMixin.class, LoggersMixin.class, LoggersResource.class))
			assertTrue(ManagementEndpoint.class.isAssignableFrom(c), c.getName());
	}

	// =================================================================================
	// B. Each level
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE")
	public static class LOpen extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="AUTHENTICATED")
	public static class LAuth extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles={"admin", "ops"})
	public static class LRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="DENY")
	public static class LDeny extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="delegate")
	public static class LLower extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class, PlainMixin.class})
	public static class LDefault extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management=ManagementLevel.DELEGATE_NAME)
	public static class LConst extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void b01_open() throws Exception {
		client(LOpen.class).get("/probe").run().assertStatus(200).assertContent("ok");
	}

	@Test void b02_authenticated() throws Exception {
		var c = client(LAuth.class);
		c.get("/probe").run().assertStatus(403);
		c.get("/probe").userPrincipal(USER).run().assertStatus(200);
	}

	@Test void b03_roles() throws Exception {
		var c = client(LRoles.class);
		c.get("/probe").run().assertStatus(403);
		c.get("/probe").userPrincipal(USER).run().assertStatus(403);
		c.get("/probe").roles("other").run().assertStatus(403);
		c.get("/probe").roles("admin").run().assertStatus(200);
		c.get("/probe").roles("ops").run().assertStatus(200);
	}

	@Test void b04_denyExplicit() throws Exception {
		client(LDeny.class).get("/probe").run().assertStatus(403);
	}

	@Test void b05_caseInsensitiveAndConstant() throws Exception {
		client(LLower.class).get("/probe").run().assertStatus(200);
		client(LConst.class).get("/probe").run().assertStatus(200);
	}

	@Test void b06_nonManagementOpsAreNotGated() throws Exception {
		var c = client(LDefault.class);
		c.get("/probe").run().assertStatus(403);
		c.get("/plain").run().assertStatus(200).assertContent("plain");
	}

	// =================================================================================
	// C. Both must pass with an application guard list
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE")
	public static class CRejecting extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean
		@SuppressWarnings({
			"unchecked" // Varargs of a generic Class type; every element is a RestGuard class.
		})
		public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs).append(DenyAllGuard.class).build();
		}
	}

	@Rest(mixins={ProbeMixin.class}, management="DENY")
	public static class CAllowAll extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs).build();
		}
	}

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE")
	public static class CBothOk extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs).build();
		}
	}

	@Test void c01_appGuardRejectsWhenManagementOpen() throws Exception {
		client(CRejecting.class).get("/probe").run().assertStatus(403);
	}

	@Test void c02_allowAllGuardListDoesNotOpenManagement() throws Exception {
		client(CAllowAll.class).get("/probe").run().assertStatus(403);
	}

	@Test void c03_bothPermissive() throws Exception {
		client(CBothOk.class).get("/probe").run().assertStatus(200);
	}

	// =================================================================================
	// D. Roles configuration
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="ROLES")
	public static class DNoRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE", managementRoles={"admin"})
	public static class DIgnoredRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void d01_rolesWithoutRolesFailsAtInit() {
		var e = assertThrows(Exception.class, () -> client(DNoRoles.class));
		assertTrue(String.valueOf(e.getMessage()).contains("managementRoles") || String.valueOf(e.getCause()).contains("managementRoles"), String.valueOf(e));
	}

	@Test void d02_rolesIgnoredForOtherLevels() throws Exception {
		var c = client(DIgnoredRoles.class);
		c.get("/probe").run().assertStatus(200);
	}

	// =================================================================================
	// E. Startup log hint
	// =================================================================================

	@Rest(mixins={AdminMixin.class, VersionMixin.class, LoggersMixin.class})
	public static class EDenied extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={AdminMixin.class, VersionMixin.class}, management="AUTHENTICATED")
	public static class EAuth extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={AdminMixin.class}, management="ROLES", managementRoles="admin")
	public static class ERoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={AdminMixin.class}, management="DELEGATE")
	public static class EOpen extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={VersionMixin.class, StatsMixin.class})
	public static class EReadOnly extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={PlainMixin.class})
	public static class ENone extends RestServlet { private static final long serialVersionUID = 1L; }

	private static List<String> infoLines(Class<?> host) {
		var records = new ArrayList<LogRecord>();
		var h = new Handler() {
			@Override public void publish(LogRecord r) { records.add(r); }
			@Override public void flush() { /* no-op */ }
			@Override public void close() { /* no-op */ }
		};
		var logger = Logger.getLogger(host.getName());
		var oldLevel = logger.getLevel();
		logger.setLevel(Level.ALL);
		logger.addHandler(h);
		try {
			client(host);
		} catch (Exception e) {
			throw new AssertionError(e);
		} finally {
			logger.removeHandler(h);
			logger.setLevel(oldLevel);
		}
		return records.stream().map(LogRecord::getMessage).filter(m -> co(m, "denied; set @Rest(management=")).toList();
	}

	@Test void e01_exactlyOneHintForDeniedHost() {
		var lines = infoLines(EDenied.class);
		assertEquals(1, lines.size(), String.valueOf(lines));
		assertTrue(lines.get(0).contains("AdminMixin and LoggersMixin on EDenied are denied; set @Rest(management="), lines.get(0));
	}

	@Test void e02_noHintForOtherLevels() {
		assertEquals(List.of(), infoLines(EAuth.class));
		assertEquals(List.of(), infoLines(ERoles.class));
		assertEquals(List.of(), infoLines(EOpen.class));
	}

	@Test void e04_noHintWhenOnlyReadOnlyClasses() {
		assertEquals(List.of(), infoLines(EReadOnly.class));
	}

	@Test void e03_noHintWithoutManagementOps() {
		assertEquals(List.of(), infoLines(ENone.class));
	}

	// =================================================================================
	// F. Inheritance
	// =================================================================================

	@Rest(management="DELEGATE")
	public static class FBase extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class})
	public static class FSubInherits extends FBase { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="DENY")
	public static class FSubOverrides extends FBase { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, noInherit={"management"})
	public static class FSubNoInherit extends FBase { private static final long serialVersionUID = 1L; }

	@Rest(management="DELEGATE")
	public static class FChild extends RestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/own") public String own() { return "own"; }
	}

	/** Management class (child form) that declares no level; a child does not inherit the parent's. */
	@Rest(path="/mgmt")
	public static class FMgmtChild extends RestResource implements ManagementEndpoint {
		@RestGet(path="/x") public String x() { return "x"; }
	}

	@Rest(children={FMgmtChild.class}, management="DELEGATE")
	public static class FParent extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="${ManagementGuard_Test.level:DELEGATE}")
	public static class FSvl extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="BOGUS")
	public static class FInvalid extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles="${ManagementGuard_Test.roles:admin}")
	public static class FSvlRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(management="ROLES", managementRoles={"a"})
	public static class FRolesBase extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, managementRoles={"b"})
	public static class FRolesSub extends FRolesBase { private static final long serialVersionUID = 1L; }

	@Test void f01_hostLevelReachesMixins() throws Exception {
		client(FSubInherits.class).get("/probe").run().assertStatus(200);
	}

	@Test void f02_subclassOverrideWins() throws Exception {
		client(FSubOverrides.class).get("/probe").run().assertStatus(403);
	}

	@Test void f03_noInheritRestoresDeny() throws Exception {
		client(FSubNoInherit.class).get("/probe").run().assertStatus(403);
	}

	@Test void f04_childDoesNotInheritParentLevel() throws Exception {
		client(FParent.class).get("/mgmt/x").run().assertStatus(403);
	}

	@Test void f05_svlResolves() throws Exception {
		client(FSvl.class).get("/probe").run().assertStatus(200);
		client(FSvlRoles.class).get("/probe").roles("admin").run().assertStatus(200);
	}

	@Test void f06_invalidValueFailsAtInit() {
		var e = assertThrows(Exception.class, () -> client(FInvalid.class));
		assertTrue(String.valueOf(e.getMessage() + e.getCause()).contains("Invalid @Rest(management) value \"BOGUS\" on FInvalid; allowed values are DENY, AUTHENTICATED, ROLES, DELEGATE."), String.valueOf(e));
	}

	@Test void f07_rolesResolveIndependentlyOfLevel() throws Exception {
		var c = client(FRolesSub.class);
		c.get("/probe").roles("b").run().assertStatus(200);
		c.get("/probe").roles("a").run().assertStatus(403);
	}

	// =================================================================================
	// G. Bare 403
	// =================================================================================

	@Test void g01_bare403() throws Exception {
		var r = client(LRoles.class).get("/probe").run().assertStatus(403);
		var body = r.getContent().asString();
		assertEquals("", body);
		var all = (body + r.getHeader("WWW-Authenticate").asString() + r.getHeader("Content-Type").asString()).toLowerCase();
		for (var s : List.of("roles", "admin", "ops", "authenticated", "management", "level", "deny"))
			assertFalse(all.contains(s), s + " in " + all);
	}

	// =================================================================================
	// H. ManagementGuard unit
	// =================================================================================

	@Test void h01_guardLevels() throws Exception {
		var principal = USER;
		assertTrue(check(ManagementLevel.DELEGATE, Set.of(), null, Set.of()));
		assertFalse(check(ManagementLevel.DENY, Set.of(), principal, Set.of("admin")));
		assertFalse(check(ManagementLevel.AUTHENTICATED, Set.of(), null, Set.of()));
		assertTrue(check(ManagementLevel.AUTHENTICATED, Set.of(), principal, Set.of()));
		assertFalse(check(ManagementLevel.ROLES, Set.of("admin"), principal, Set.of("x")));
		assertTrue(check(ManagementLevel.ROLES, Set.of("admin", "ops"), principal, Set.of("ops")));
		assertFalse(check(ManagementLevel.ROLES, Set.of(), principal, Set.of("admin")));
	}

	@Test void h02_guardAccessors() {
		var g = new ManagementGuard(ManagementLevel.ROLES, Set.of("a"));
		assertEquals(ManagementLevel.ROLES, g.getLevel());
		assertEquals(Set.of("a"), g.getRoles());
		assertEquals(Set.of(), new ManagementGuard(ManagementLevel.DELEGATE, null).getRoles());
		Set<String> noRoles = Set.of();
		assertThrows(NullPointerException.class, () -> new ManagementGuard(null, noRoles));
	}

	@Test void h03_levelNames() {
		assertEquals(ManagementLevel.DENY_NAME, ManagementLevel.DENY.name());
		assertEquals(ManagementLevel.AUTHENTICATED_NAME, ManagementLevel.AUTHENTICATED.name());
		assertEquals(ManagementLevel.ROLES_NAME, ManagementLevel.ROLES.name());
		assertEquals(ManagementLevel.DELEGATE_NAME, ManagementLevel.DELEGATE.name());
		assertEquals(4, ManagementLevel.values().length);
	}

	/** Runs a guard against a request served by a probe host that reports the guard's decision. */
	private static boolean check(ManagementLevel level, Set<String> guardRoles, Principal principal, Set<String> userRoles) throws Exception {
		var guard = new ManagementGuard(level, guardRoles);
		var c = MockRestClient.buildLax(DecisionHost.class);
		var req = c.get("/decide").header("X-Decision", "1");
		if (principal != null)
			req.userPrincipal(principal);
		req.roles(userRoles.toArray(new String[0]));
		DecisionHost.guard = guard;
		return eq("true", req.run().getContent().asString());
	}

	@Rest
	public static class DecisionHost extends RestServlet {
		private static final long serialVersionUID = 1L;
		static ManagementGuard guard;
		@RestGet(path="/decide")
		public String decide(RestRequest req) { return String.valueOf(guard.isRequestAllowed(req)); }
	}
}
