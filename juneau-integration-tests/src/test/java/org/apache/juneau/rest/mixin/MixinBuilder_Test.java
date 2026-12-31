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
package org.apache.juneau.rest.mixin;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.function.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * Tests for programmatic mixins with per-mixin configuration: {@code mixin(Class, Consumer)} and
 * {@code mixin(Class, MixinBuilder)} on the host builder.
 */
class MixinBuilder_Test extends TestBase {

	public static class AllowOnlyAdmin extends RestGuard {
		@Override public boolean isRequestAllowed(RestRequest req) {
			return eq(req.getHeaderParam("X-Admin").orElse(null), "yes");
		}
	}

	public static class TokenGuard extends RestGuard {
		private final String token;
		public TokenGuard(String token) {
			this.token = token;
		}
		@Override public boolean isRequestAllowed(RestRequest req) {
			return eq(token, req.getHeaderParam("X-Token").orElse(null));
		}
	}

	@Rest
	public static class PlainMixin {
		@RestGet(path="/plain") public String plain() { return "plain"; }
	}

	@Rest
	public static class SiblingMixin {
		@RestGet(path="/sibling") public String sibling() { return "sibling"; }
	}

	@Rest(noInherit="guards")
	public static class OpenMixin {
		@RestGet(path="/open") public String open() { return "open"; }
	}

	@Rest(defaultCharset="utf-16")
	public static class HeaderMixin {
		@RestGet(path="/hdr") public String hdr() { return "hdr"; }
	}

	@Rest(defaultResponseHeaders="X-M: class")
	public static class ClassHeaderMixin {
		@RestGet(path="/chm") public String chm() { return "chm"; }
	}

	@Rest(path="/alpha")
	public static class Alpha extends RestResource {
		@RestGet(path="/ping") public String ping() { return "alpha"; }
	}

	@Rest(mixins=Inner.class)
	public static class Outer {
		@RestGet(path="/outer") public String outer() { return "outer"; }
	}

	@Rest
	public static class Inner {
		@RestGet(path="/inner") public String inner() { return "inner"; }
	}

	public static class HostA extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/h") public String h() { return "h"; }
	}

	@Rest(mixinDefs=@Mixin(type=PlainMixin.class, guards=AllowOnlyAdmin.class))
	public static class HostWithDef extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/h") public String h() { return "h"; }
	}

	@Rest(mixins=PlainMixin.class)
	public static class HostWithBare extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/h") public String h() { return "h"; }
	}

	public static class HostWithBean extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/h") public String h() { return "h"; }
		@Bean public PlainMixin plainMixin() { return new PlainMixin(); }
	}

	@Rest(messages="HostMessages")
	public static class HostMessagesA extends BasicRestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/h") public String h() { return "h"; }
	}

	@Rest(noInherit="messages", messages="MixinMessages")
	public static class NoInheritMessagesMixin {
		@RestGet(path="/my") public String my() { return "my"; }
	}

	/** All messages in the cause chain, joined. */
	private static String chain(Throwable t) {
		var sb = new StringBuilder();
		for (; t != null; t = t.getCause())
			sb.append(t.getMessage()).append(" | ");
		return sb.toString();
	}

	/** Builds a root context directly so that init failures surface with their message chain. */
	private static void buildRootContext(RestServlet root, AbstractRestBuilder<?,?> b) throws Exception {
		new RestContext(new RestContext.Args(root.getClass(), null, null, () -> root, "", null, null, null, new RestContext.ContextKind.Root(), b)).postInit().getMixinContexts();
	}

	private static RestServlet.DefaultBuilder<HostA> host() {
		return RestServlet.builder(HostA.class);
	}

	//------------------------------------------------------------------------------------------------------------------
	// a - builder API
	//------------------------------------------------------------------------------------------------------------------

	@Test void a01_mixinRecordsConfigInCallOrder() {
		var b = host().mixin(PlainMixin.class, x -> x.guards(AllowOnlyAdmin.class));
		assertEquals(1, b.getMixinConfigs().size());
		var cfg = b.getMixinConfigs().get(0);
		assertSame(PlainMixin.class, cfg.getResourceType());
		assertEquals(1, cfg.toRestAnnotation().guards().length);
		assertSame(AllowOnlyAdmin.class, cfg.toRestAnnotation().guards()[0]);
	}

	@Test void a02_pathAndMergeStayOffTheRestAnnotation() {
		var cfg = MixinBuilder.create(PlainMixin.class);
		assertSame(MixinAnnotation.DEFAULT, cfg.toMixinDef());
		cfg.path("/admin").mergeIntoHost(true);
		assertEquals("", cfg.toRestAnnotation().path());
		assertEquals("/admin", cfg.toMixinDef().path());
		assertTrue(cfg.toMixinDef().mergeIntoHost());
	}

	@Test void a03_duplicateClassRejected() {
		var b = host().mixin(PlainMixin.class, x -> {});
		var e = assertThrows(IllegalArgumentException.class, () -> b.mixin(PlainMixin.class, x -> {}));
		assertTrue(e.getMessage().contains("PlainMixin") && e.getMessage().contains("already configured"), e.getMessage());
	}

	@Test void a04_nullsRejected() {
		var b = host();
		assertThrows(IllegalArgumentException.class, () -> b.mixin(null, x -> {}));
		assertThrows(IllegalArgumentException.class, () -> b.mixin(PlainMixin.class, (Consumer<MixinBuilder<PlainMixin>>)null));
		assertThrows(IllegalArgumentException.class, () -> b.mixin(PlainMixin.class, (MixinBuilder<PlainMixin>)null));
	}

	@SuppressWarnings({
		"rawtypes", // Deliberately bypasses generics to hit the runtime type check.
		"unchecked" // Deliberately bypasses generics to hit the runtime type check.
	})
	@Test void a05_typeMismatchRejected() {
		var b = host();
		MixinBuilder raw = MixinBuilder.create(SiblingMixin.class);
		assertThrows(IllegalArgumentException.class, () -> b.mixin((Class)PlainMixin.class, raw));
	}

	@Test void a06_facadeForwards() {
		var b = JuneauRest.create(HostA.class);
		assertSame(b, b.mixin(PlainMixin.class, x -> {}));
	}

	@Test void a07_builderIsNotBuildable() {
		var b = MixinBuilder.create(PlainMixin.class);
		assertThrows(UnsupportedOperationException.class, () -> b.build());
	}

	//------------------------------------------------------------------------------------------------------------------
	// b - applying the builder to the mixin sub-context
	//------------------------------------------------------------------------------------------------------------------

	@Test void b01_guardInstanceAppliesToMixinOnly() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(PlainMixin.class, b -> b.guards(new TokenGuard("m"))).build());
		c.get("/plain").run().assertStatus(403);
		c.get("/plain").header("X-Token", "m").run().assertStatus(200);
		c.get("/h").run().assertStatus(200);
	}

	@Test void b02_guardClassAppliesToMixinOnly() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(PlainMixin.class, b -> b.guards(AllowOnlyAdmin.class)).build());
		c.get("/plain").run().assertStatus(403);
		c.get("/plain").header("X-Admin", "yes").run().assertStatus(200);
		c.get("/h").run().assertStatus(200);
	}

	@Test void b03_builderBeatsClassRest() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(HeaderMixin.class, b -> b.defaultCharset("iso-8859-1")).build());
		c.get("/hdr").accept("text/plain").run().assertStatus(200).assertHeader("Content-Type").asString().asString().isContains("ISO-8859-1");
	}

	@Test void b04_parityWithAnnotatedHost() throws Exception {
		var annotated = MockRestClient.buildLax(HostWithDef.class);
		var programmatic = MockRestClient.buildLax(host().mixin(PlainMixin.class, b -> b.guards(AllowOnlyAdmin.class)).build());
		for (var c : new MockRestClient[]{annotated, programmatic}) {
			c.get("/plain").run().assertStatus(403);
			c.get("/plain").header("X-Admin", "yes").run().assertStatus(200);
		}
	}

	@Test void b05_builderValuesDoNotLeakToSiblingMixin() throws Exception {
		var c = MockRestClient.buildLax(host()
			.mixin(PlainMixin.class, b -> b.guards(AllowOnlyAdmin.class))
			.mixin(SiblingMixin.class, b -> {})
			.build());
		c.get("/plain").run().assertStatus(403);
		c.get("/sibling").run().assertStatus(200);
		c.get("/h").run().assertStatus(200);
	}

	@Test void b06_mixinClassNoInheritStillCutsHostChain() throws Exception {
		var c = MockRestClient.buildLax(host()
			.guards(new TokenGuard("h"))
			.mixin(OpenMixin.class, b -> b.defaultResponseHeaders("X-B: 1"))
			.build());
		c.get("/open").run().assertStatus(200);
		c.get("/h").run().assertStatus(403);
	}

	@Test void b07_builderNoInheritCutsHostChain() throws Exception {
		var c = MockRestClient.buildLax(host()
			.guards(new TokenGuard("h"))
			.mixin(PlainMixin.class, b -> b.noInherit("guards"))
			.build());
		c.get("/plain").run().assertStatus(200);
		c.get("/h").run().assertStatus(403);
	}

	private static String resolved(Messages m, String key) {
		var v = m.getString(key);
		return (v == null || v.startsWith("{!")) ? null : v;
	}

	@Test void b08_classNoInheritMessagesStillCutsWithBuilder() {
		var host = RestServlet.builder(HostMessagesA.class)
			.mixin(NoInheritMessagesMixin.class, b -> b.defaultResponseHeaders("X-B: 1"))
			.build();
		MockRestClient.buildLax(host);
		var mixinCtx = host.getContext().getMixinContexts().get(NoInheritMessagesMixin.class);
		assertNotNull(mixinCtx);
		assertNull(resolved(mixinCtx.getMessages(), "host.key"));
		assertEquals("mixin-value", resolved(mixinCtx.getMessages(), "mixin.key"));
		assertEquals("host-value", resolved(host.getContext().getMessages(), "host.key"));
	}

	@Test void b09_prebuiltBeanMixinStillConfigured() throws Exception {
		var c = MockRestClient.buildLax(RestServlet.builder(HostWithBean.class).mixin(PlainMixin.class, b -> b.guards(AllowOnlyAdmin.class)).build());
		c.get("/plain").run().assertStatus(403);
		c.get("/plain").header("X-Admin", "yes").run().assertStatus(200);
	}

	//------------------------------------------------------------------------------------------------------------------
	// c - mount path, merge, duplicates, rejections
	//------------------------------------------------------------------------------------------------------------------

	@Test void c01_pathRemount() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(PlainMixin.class, b -> b.path("/admin")).build());
		c.get("/admin/plain").run().assertStatus(200);
		c.get("/plain").run().assertStatus(404);
	}

	@Test void c02_pathsRemountNormalizes() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(PlainMixin.class, b -> b.paths("/p1", "/p2/")).build());
		c.get("/p1/plain").run().assertStatus(200);
		c.get("/p2/plain").run().assertStatus(200);
	}

	@Test void c03_mergeIntoHostFoldsClassRestOnly() throws Exception {
		var merged = MockRestClient.buildLax(host().mixin(ClassHeaderMixin.class, b -> b.mergeIntoHost(true).defaultResponseHeaders("X-B: builder")).build());
		var r = merged.get("/h").run().assertStatus(200);
		r.assertHeader("X-M").is("class");
		r.assertHeader("X-B").isNull();
		var plain = MockRestClient.buildLax(host().mixin(ClassHeaderMixin.class, b -> b.defaultResponseHeaders("X-B: builder")).build());
		var r2 = plain.get("/h").run().assertStatus(200);
		r2.assertHeader("X-M").isNull();
		r2.assertHeader("X-B").isNull();
	}

	@Test void c04_bareMixinsUpgradedByBuilder() throws Exception {
		var host = RestServlet.builder(HostWithBare.class).mixin(PlainMixin.class, b -> b.guards(AllowOnlyAdmin.class)).build();
		var c = MockRestClient.buildLax(host);
		assertNotNull(host.getContext().getMixinContexts().get(PlainMixin.class));
		c.get("/plain").run().assertStatus(403);
		c.get("/plain").header("X-Admin", "yes").run().assertStatus(200);
	}

	@Test void c05_builderAndMixinDefConflictFailsFast() {
		var b = RestServlet.builder(HostWithDef.class).mixin(PlainMixin.class, x -> x.guards(AllowOnlyAdmin.class));
		var host = b.build();
		var e = assertThrows(Exception.class, () -> buildRootContext(host, b));
		assertTrue(chain(e).contains("configured both by builder and by @Mixin"), chain(e));
	}

	@Test void c06_childRejected() {
		var hb = host().mixin(PlainMixin.class, b -> b.child(new Alpha()));
		var host = hb.build();
		var e = assertThrows(Exception.class, () -> buildRootContext(host, hb));
		assertTrue(chain(e).contains("cannot declare children"), chain(e));
	}

	@Test void c07_childrenRejected() {
		var hb = host().mixin(PlainMixin.class, b -> b.children(Alpha.class));
		var host = hb.build();
		var e = assertThrows(Exception.class, () -> buildRootContext(host, hb));
		assertTrue(chain(e).contains("cannot declare children"), chain(e));
	}

	@Test void c08_beanStoreRejected() {
		var hb = host().mixin(PlainMixin.class, b -> b.beanStore(new BasicBeanStore()));
		var host = hb.build();
		var e = assertThrows(Exception.class, () -> buildRootContext(host, hb));
		assertTrue(chain(e).contains("only supported on a root resource"), chain(e));
	}

	@Test void c09_nestedMixinsOfConfiguredMixinStillCollected() throws Exception {
		var c = MockRestClient.buildLax(host().mixin(Outer.class, b -> {}).build());
		c.get("/outer").run().assertStatus(200);
		c.get("/inner").run().assertStatus(200);
	}
}
