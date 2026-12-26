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

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;
import java.util.logging.*;
import java.util.regex.*;
import java.util.stream.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.auth.*;
import org.apache.juneau.rest.server.config.*;
import org.apache.juneau.rest.server.convention.*;
import org.apache.juneau.rest.server.docs.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.ops.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.*;
import org.junit.jupiter.params.provider.*;

/**
 * Additional regression tests for the management level guard: inheritance of operations, identity replacement,
 * method-scoped guard beans, the bare refusal, startup reporting, guard-list isolation and coverage of every
 * production {@link ManagementEndpoint}.
 */
class ManagementGuardRegression_Test extends TestBase {

	private static final Principal USER = () -> "user";

	private static MockRestClient client(Class<?> c) {
		return MockRestClient.buildLax(c);
	}

	/** A management class used to probe each level; one operation at {@code /probe}. */
	@Rest
	public static class ProbeMixin extends RestMixin implements ManagementEndpoint {
		@RestGet(path="/probe")
		public String probe() { return "ok"; }
	}

	// =================================================================================
	// A. Swagger document follows the management level
	// =================================================================================

	@Rest(mixins={SwaggerUiMixin.class})
	public static class ASwaggerUi extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={SwaggerMixin.class})
	public static class ASwagger extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={SwaggerUiMixin.class}, management="DELEGATE")
	public static class ASwaggerUiOpen extends RestServlet implements BasicUniversalConfig { private static final long serialVersionUID = 1L; }

	@Rest(mixins={SwaggerUiMixin.class}, management="AUTHENTICATED")
	public static class ASwaggerUiAuth extends RestServlet implements BasicUniversalConfig { private static final long serialVersionUID = 1L; }

	@Test void a01_swaggerDocumentDeniedByDefault() throws Exception {
		for (var host : List.of(ASwaggerUi.class, ASwagger.class)) {
			var c = client(host);
			c.get("/api").run().assertStatus(403);
			c.get("/api").accept("text/html").run().assertStatus(403);
			c.get("/api").accept("text/json").run().assertStatus(403);
		}
		client(ASwaggerUi.class).get("/swagger").run().assertStatus(403);
	}

	@Test void a02_swaggerUiAndDocumentAgreeAtEveryLevel() throws Exception {
		var open = client(ASwaggerUiOpen.class);
		open.get("/api").accept("application/json").run().assertStatus(200);
		open.get("/swagger").run().assertStatus(200);
		var auth = client(ASwaggerUiAuth.class);
		auth.get("/api").accept("text/json").run().assertStatus(403);
		auth.get("/swagger").run().assertStatus(403);
		auth.get("/api").accept("application/json").userPrincipal(USER).run().assertStatus(200);
		auth.get("/swagger").userPrincipal(USER).run().assertStatus(200);
	}

	// =================================================================================
	// B. Inherited operations are management operations
	// =================================================================================

	/** Unmarked base class that declares an operation. */
	public static class BBase extends RestResource {
		@RestGet(path="/inherited") public String inherited() { return "ok"; }
	}

	@Rest(path="/b")
	public static class BMarkedSub extends BBase implements ManagementEndpoint { /* no ops of its own */ }

	@Rest(path="/b", management="DELEGATE")
	public static class BMarkedSubOpen extends BBase implements ManagementEndpoint { /* no ops of its own */ }

	@Rest(path="/b")
	public static class BReadOnlySub extends BBase implements ReadOnlyManagementEndpoint { /* no ops of its own */ }

	/** Default interface that declares an operation. */
	public interface BOps {
		@RestGet(path="/fromInterface") default String fromInterface() { return "ok"; }
	}

	@Rest(path="/i")
	public static class BInterfaceSub extends RestResource implements BOps, ManagementEndpoint { /* no ops of its own */ }

	@Rest(children={BMarkedSub.class})
	public static class BHost extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(children={BReadOnlySub.class, BInterfaceSub.class})
	public static class BHost2 extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(children={BMarkedSubOpen.class})
	public static class BHost3 extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void b01_inheritedOperationIsGuarded() throws Exception {
		client(BHost.class).get("/b/inherited").run().assertStatus(403);
	}

	@Test void b02_inheritedOperationFollowsExplicitLevel() throws Exception {
		// A child resource resolves its own level; the opened child is reachable.
		var c = client(BHost3.class);
		c.get("/b/inherited").run().assertStatus(200);
	}

	@Test void b03_readOnlyMarkerAppliesToInheritedOperations() throws Exception {
		var c = client(BHost2.class);
		c.get("/b/inherited").run().assertStatus(200);
		c.get("/i/fromInterface").run().assertStatus(403);
	}

	// =================================================================================
	// C. A replaced identity does not keep the previous identity's roles
	// =================================================================================

	/** Replaces the upstream identity with one that has no roles. */
	public static class ReplaceNoRolesAuth extends RestAuthenticator {
		@Override public Optional<AuthResult> authenticate(RestRequest req) {
			return o(AuthResult.replacing(() -> "bob"));
		}
	}

	/** Replaces the upstream identity with one that holds the admin role. */
	public static class ReplaceAdminAuth extends RestAuthenticator {
		@Override public Optional<AuthResult> authenticate(RestRequest req) {
			return o(AuthResult.replacing(() -> "bob", "admin"));
		}
	}

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles="admin", authenticator=ReplaceNoRolesAuth.class)
	public static class CReplaceNoRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles="admin", authenticator=ReplaceAdminAuth.class)
	public static class CReplaceAdmin extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void c01_replacedIdentityDoesNotKeepPreviousRoles() throws Exception {
		client(CReplaceNoRoles.class).get("/probe").userPrincipal(() -> "alice").roles("admin").run().assertStatus(403);
	}

	@Test void c02_replacementIdentityRolesApply() throws Exception {
		client(CReplaceAdmin.class).get("/probe").userPrincipal(() -> "alice").run().assertStatus(200);
	}

	@Test void c03_sameIdentityKeepsUpstreamRoles() throws Exception {
		client(LRolesAugment.class).get("/probe").userPrincipal(() -> "alice").roles("admin").run().assertStatus(200);
	}

	/** Roles-only result that augments the upstream identity. */
	public static class AddRolesAuth extends RestAuthenticator {
		@Override public Optional<AuthResult> authenticate(RestRequest req) {
			return o(AuthResult.ofRoles("extra"));
		}
	}

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles="admin", authenticator=AddRolesAuth.class)
	public static class LRolesAugment extends RestServlet { private static final long serialVersionUID = 1L; }

	// =================================================================================
	// D. Method-scoped guard beans on the host reach mixin operations
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE")
	public static class DScopedReject extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean(methodScope="*")
		@SuppressWarnings({
			"unchecked" // Varargs of a generic Class type; every element is a RestGuard class.
		})
		public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs).append(DenyAllGuard.class).build();
		}
	}

	@Test void d01_hostMethodScopedGuardListAppliesToMixin() throws Exception {
		client(DScopedReject.class).get("/probe").run().assertStatus(403);
	}

	// =================================================================================
	// E. Bare refusal
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles={"admin"})
	public static class ERoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void e01_refusalHasNoBodyAndNoDetailHeaders() throws Exception {
		var r = client(ERoles.class).get("/probe").accept("text/json").run().assertStatus(403);
		assertEquals("", r.getContent().asString());
		assertFalse(r.getHeader("Content-Type").isPresent(), "content-type");
		assertFalse(r.getHeader("WWW-Authenticate").isPresent(), "challenge");
		var other = client(ERoles.class).get("/probe").accept("text/html").run().assertStatus(403);
		assertEquals("", other.getContent().asString());
	}

	// =================================================================================
	// F. Credential failures keep their own response
	// =================================================================================

	/** Rejects every request's credentials. */
	public static class RejectingAuth extends RestAuthenticator {
		@Override public Optional<AuthResult> authenticate(RestRequest req) {
			throw new AuthenticationException("rejected").wwwAuthenticate("Bearer realm=\"test\"");
		}
	}

	@Rest(mixins={ProbeMixin.class}, authenticator=RejectingAuth.class)
	public static class FRejecting extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void f01_credentialFailureKeepsChallenge() throws Exception {
		// Credentials that an authenticator rejects are answered by the authentication layer before the management level is evaluated.
		client(FRejecting.class).get("/probe").run().assertStatus(401);
	}

	// =================================================================================
	// G. Startup reporting happens at startup
	// =================================================================================

	@Rest(mixins={AdminMixin.class, LoggersMixin.class})
	public static class GDenied extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={AdminMixin.class, LoggersMixin.class})
	public static class GDenied2 extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class})
	public static class GProbeDenied extends RestServlet { private static final long serialVersionUID = 1L; }

	private static List<LogRecord> records(Class<?> host, boolean sendRequest) {
		var records = new ArrayList<LogRecord>();
		var h = new Handler() {
			@Override public void publish(LogRecord r) { records.add(r); }
			@Override public void flush() { /* no-op */ }
			@Override public void close() { /* no-op */ }
		};
		var logger = Logger.getLogger(host.getName());
		var ctxLogger = Logger.getLogger(RestContext.class.getName());
		ctxLogger.addHandler(h);
		var oldLevel = logger.getLevel();
		logger.setLevel(Level.ALL);
		logger.addHandler(h);
		try {
			var c = client(host);
			if (sendRequest)
				c.get("/nothing").run();
		} catch (Exception e) {
			throw new AssertionError(e);
		} finally {
			logger.removeHandler(h);
			ctxLogger.removeHandler(h);
			logger.setLevel(oldLevel);
		}
		return records;
	}

	@Test void g01_deniedClassesAreReportedBeforeAnyRequest() {
		var lines = records(GDenied.class, false).stream().filter(r -> co(r.getMessage(), "denied; set @Rest(management=")).toList();
		assertEquals(1, lines.size(), String.valueOf(lines));
		assertEquals(Level.INFO, lines.get(0).getLevel());
		assertTrue(lines.get(0).getMessage().contains("AdminMixin and LoggersMixin on GDenied are denied; set @Rest(management="), lines.get(0).getMessage());
	}

	@Test void g02_reportedOnceAcrossRequests() {
		var lines = records(GDenied2.class, true).stream().filter(r -> co(r.getMessage(), "denied; set @Rest(management=")).toList();
		assertEquals(1, lines.size(), String.valueOf(lines));
	}

	@Test void g03_ignoredRolesWarningNamesNoRoles() {
		var lines = records(GIgnoredRoles.class, false).stream().filter(r -> co(r.getMessage(), "is ignored")).toList();
		assertEquals(1, lines.size(), String.valueOf(lines));
		assertEquals(Level.WARNING, lines.get(0).getLevel());
		assertFalse(lines.get(0).getMessage().contains("secretrole"), lines.get(0).getMessage());
	}

	@Rest(mixins={ProbeMixin.class}, management="DELEGATE", managementRoles="secretrole")
	public static class GIgnoredRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	// =================================================================================
	// H. An inherited guard-list bean does not erase a child's own guards
	// =================================================================================

	@Rest(path="/guarded", guards=DenyAllGuard.class)
	public static class HGuardedChild extends RestResource {
		@RestGet(path="/x") public String x() { return "x"; }
	}

	@Rest(path="/opguarded")
	public static class HOpGuardedChild extends RestResource {
		@RestGet(path="/y", guards=DenyAllGuard.class) public String y() { return "y"; }
	}

	@Rest(children={HGuardedChild.class, HOpGuardedChild.class})
	public static class HParent extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean public RestGuardList guards(BeanStore bs) {
			return RestGuardList.create(bs).build();
		}
	}

	@Test void h01_parentGuardListDoesNotReplaceChildGuards() throws Exception {
		var c = client(HParent.class);
		c.get("/guarded/x").run().assertStatus(403);
		c.get("/opguarded/y").run().assertStatus(403);
	}

	// =================================================================================
	// I. Anonymous principal objects satisfy AUTHENTICATED
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="AUTHENTICATED")
	public static class IAuth extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void i01_authenticatedMeansAPrincipalIsPresent() throws Exception {
		var c = client(IAuth.class);
		c.get("/probe").run().assertStatus(403);
		// A principal object is enough, whatever name it carries; integrations must not supply one for unidentified callers.
		c.get("/probe").userPrincipal(() -> "anonymous").run().assertStatus(200);
	}

	// =================================================================================
	// J. Blank, whitespace-only and resolved values
	// =================================================================================

	@Rest(mixins={ProbeMixin.class}, management="   ")
	public static class JBlank extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="${ManagementGuardRegression_Test.unset:}")
	public static class JResolvesBlank extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="${ManagementGuardRegression_Test.unset:nonsense}")
	public static class JResolvesInvalid extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="ROLES", managementRoles={" ", ""})
	public static class JEmptyRoles extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={ProbeMixin.class}, management="  delegate  ")
	public static class JPadded extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void j01_blankValuesMeanNotSet() throws Exception {
		client(JBlank.class).get("/probe").run().assertStatus(403);
		client(JResolvesBlank.class).get("/probe").run().assertStatus(403);
	}

	@Test void j02_resolvedInvalidValueFailsAtInit() {
		var e = assertThrows(Exception.class, () -> client(JResolvesInvalid.class));
		assertTrue(String.valueOf(e.getMessage() + e.getCause()).contains("Invalid @Rest(management) value \"nonsense\""), String.valueOf(e));
	}

	@Test void j03_effectivelyEmptyRolesFailAtInit() {
		var e = assertThrows(Exception.class, () -> client(JEmptyRoles.class));
		assertTrue(String.valueOf(e.getMessage() + e.getCause()).contains("managementRoles"), String.valueOf(e));
	}

	@Test void j04_surroundingWhitespaceIsTrimmed() throws Exception {
		client(JPadded.class).get("/probe").run().assertStatus(200);
	}

	// =================================================================================
	// K. Operation-level guards and builder configuration
	// =================================================================================

	/** Management class whose operation declares its own guard. */
	@Rest
	public static class OpGuardMixin extends RestMixin implements ManagementEndpoint {
		@RestGet(path="/opguard", guards=DenyAllGuard.class)
		public String opguard() { return "ok"; }
	}

	@Rest(mixins={OpGuardMixin.class}, management="DELEGATE")
	public static class KOpGuardOpen extends RestServlet { private static final long serialVersionUID = 1L; }

	@Rest(mixins={OpGuardMixin.class}, management="DENY")
	public static class KOpGuardDeny extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void k01_operationGuardAndManagementLevelBothApply() throws Exception {
		client(KOpGuardOpen.class).get("/opguard").run().assertStatus(403);
		client(KOpGuardDeny.class).get("/opguard").run().assertStatus(403);
	}

	/** Application guard that records whether it ran. */
	public static class CountingGuard extends RestGuard {
		static int calls;
		@Override public boolean isRequestAllowed(RestRequest req) { calls++; return true; }
	}

	@Rest(mixins={ProbeMixin.class}, management="DENY", guards=CountingGuard.class)
	public static class KCounting extends RestServlet { private static final long serialVersionUID = 1L; }

	@Test void k02_refusedByManagementLevelNeverRunsApplicationGuards() throws Exception {
		CountingGuard.calls = 0;
		client(KCounting.class).get("/probe").run().assertStatus(403);
		assertEquals(0, CountingGuard.calls);
	}

	@Rest(mixins={ProbeMixin.class})
	public static class ProbeHostPlain extends RestServlet {
		private static final long serialVersionUID = 1L;
		public ProbeHostPlain(RestBuilder<?> b) { super(b); }
	}

	@Test void k03_builderConfiguredLevel() throws Exception {
		var c = MockRestClient.buildLax(RestServlet.builder(ProbeHostPlain.class).management("AUTHENTICATED").build());
		c.get("/probe").run().assertStatus(403);
		c.get("/probe").userPrincipal(USER).run().assertStatus(200);
		var r = MockRestClient.buildLax(RestServlet.builder(ProbeHostPlain.class).management("ROLES").managementRoles("ops").build());
		r.get("/probe").roles("ops").run().assertStatus(200);
		r.get("/probe").roles("other").run().assertStatus(403);
	}

	// =================================================================================
	// L. Every production management class is covered by the guard
	// =================================================================================

	/** Every production class that implements a management marker; the inventory test below keeps this list complete. */
	private static final Set<String> MANAGEMENT_CLASS_NAMES = Set.of(
		"AdminMixin", "AdminResource", "AdminServlet", "LoggersMixin", "LoggersResource",
		"OpenApiMixin", "RedocMixin", "SwaggerUiMixin", "SwaggerMixin",
		"StatsMixin", "VersionMixin", "VersionResource", "VersionServlet",
		"InfoMixin", "InfoResource", "MetricsMixin", "MetricsResource",
		"DumpsMixin", "DumpsResource"
	);

	@Test void l01_everyProductionMarkerImplementationIsListed() throws Exception {
		var found = new TreeSet<String>();
		var root = Path.of(System.getProperty("user.dir")).getParent();
		// Three single-purpose patterns: one combined pattern with two [^{;]* gaps backtracks super-linearly.
		var pattern = Pattern.compile("public\\s+(?:abstract\\s+)?class\\s+(\\w+)([^{;]*)");
		var implementsKeyword = Pattern.compile("\\bimplements\\b");
		var endpoint = Pattern.compile("\\b(?:ReadOnly)?ManagementEndpoint\\b");
		Files.walkFileTree(root, new SimpleFileVisitor<>() {
			@Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
				var n = d.getFileName() == null ? "" : d.getFileName().toString();
				return eq(n, "target") || eq(n, "node_modules") || n.startsWith(".") || eq(n, "test") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
			}
			@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
				if (f.toString().endsWith(".java") && f.toString().contains(File.separator + "main" + File.separator)) {
					var m = pattern.matcher(Files.readString(f));
					while (m.find()) {
						var tail = m.group(2);
						var im = implementsKeyword.matcher(tail);
						if (im.find() && endpoint.matcher(tail).region(im.end(), tail.length()).find())
							found.add(m.group(1));
					}
				}
				return FileVisitResult.CONTINUE;
			}
		});
		assertEquals(new TreeSet<>(MANAGEMENT_CLASS_NAMES), found);
	}

	private static final Set<Class<?>> READ_ONLY = Set.of(StatsMixin.class, VersionMixin.class, VersionResource.class, VersionServlet.class);
	private static final List<Class<?>> LOADABLE = List.of(
		AdminMixin.class, AdminResource.class, AdminServlet.class, LoggersMixin.class, LoggersResource.class,
		OpenApiMixin.class, RedocMixin.class, SwaggerUiMixin.class, SwaggerMixin.class,
		StatsMixin.class, VersionMixin.class, VersionResource.class, VersionServlet.class,
		DumpsMixin.class, DumpsResource.class);

	@Test void l02_markersMatchTheDocumentedDefaults() {
		for (var c : LOADABLE) {
			assertTrue(ManagementEndpoint.class.isAssignableFrom(c), c.getName());
			assertEquals(READ_ONLY.contains(c), ReadOnlyManagementEndpoint.class.isAssignableFrom(c), c.getName());
			assertTrue(MANAGEMENT_CLASS_NAMES.contains(c.getSimpleName()), c.getName());
		}
	}

	@Rest(mixins={AdminMixin.class})        public static class LAdmin extends RestServlet { private static final long serialVersionUID = 1L; public LAdmin(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={VersionMixin.class})      public static class LVersion extends RestServlet { private static final long serialVersionUID = 1L; public LVersion(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={OpenApiMixin.class})      public static class LOpenApi extends RestServlet { private static final long serialVersionUID = 1L; public LOpenApi(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={RedocMixin.class})        public static class LRedoc extends RestServlet { private static final long serialVersionUID = 1L; public LRedoc(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={SwaggerUiMixin.class})    public static class LSwaggerUi extends RestServlet { private static final long serialVersionUID = 1L; public LSwaggerUi(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={SwaggerMixin.class})      public static class LSwagger extends RestServlet { private static final long serialVersionUID = 1L; public LSwagger(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={StatsMixin.class})        public static class LStats extends RestServlet { private static final long serialVersionUID = 1L; public LStats(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={DumpsMixin.class})        public static class LDumps extends RestServlet { private static final long serialVersionUID = 1L; public LDumps(RestBuilder<?> b) { super(b); } }
	@Rest(mixins={LoggersMixin.class})      public static class LLoggers extends RestServlet { private static final long serialVersionUID = 1L; public LLoggers(RestBuilder<?> b) { super(b); } }

	/** Host class, path of one operation of the management class, and whether the class adopts through the host (the host level then applies). */
	private static Stream<Arguments> hosted() {
		return Stream.of(
			args(LAdmin.class, "/admin/threads"), args(LVersion.class, "/version"), args(LOpenApi.class, "/openapi.json"),
			args(LRedoc.class, "/redoc"), args(LSwaggerUi.class, "/swagger"), args(LSwagger.class, "/api"),
			args(LStats.class, "/stats"), args(LLoggers.class, "/loggers"), args(LDumps.class, "/threaddump"));
	}

	private static Arguments args(Class<?> c, String path) {
		return Arguments.of(c, path);
	}

	@SuppressWarnings({
		"rawtypes", // The builder factory takes a raw Class so one helper can build every hosted type.
		"unchecked" // The raw Class is a RestServlet subclass by construction of the callers.
	})
	private static MockRestClient atLevel(Class<?> host, String level) {
		return MockRestClient.buildLax(RestServlet.builder((Class)host).management(level).build());
	}

	@ParameterizedTest @MethodSource("hosted")
	void l03_explicitLevelAppliesToEveryManagementClass(Class<?> host, String path) throws Exception {
		atLevel(host, "DENY").get(path).userPrincipal(USER).roles("admin").run().assertStatus(403);
		var auth = atLevel(host, "AUTHENTICATED");
		auth.get(path).run().assertStatus(403);
		assertNotEquals(403, auth.get(path).userPrincipal(USER).run().getStatusCode(), host.getSimpleName());
	}
}
