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
package org.apache.juneau.rest.server;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.encoders.*;
import org.apache.juneau.marshall.json.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.converter.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.ops.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the programmatic facade over the REST builders: instance forms, children, bean store and pending children.
 */
class JuneauRest_Test extends TestBase {

	//------------------------------------------------------------------------------------------------------------------
	// Instance forms
	//------------------------------------------------------------------------------------------------------------------

	public static class TokenGuard extends RestGuard {
		private final String token;
		public TokenGuard(String token) {
			this.token = token;
		}
		@Override
		public boolean isRequestAllowed(RestRequest req) {
			return eq(token, req.getHeaderParam("X-Token").orElse(null));
		}
	}

	public static class BangConverter implements RestConverter {
		@Override
		public Object convert(RestRequest req, Object res) {
			return res + "!";
		}
	}

	public static class Plain extends RestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/hi")
		public String hi() {
			return "hello";
		}
	}

	@Test void a01_guardInstanceWithCtorArg() throws Exception {
		var servlet = RestServlet.builder(Plain.class).guards(new TokenGuard("secret")).build();
		var client = MockRestClient.buildLax(servlet);
		client.get("/hi").run().assertStatus(403);
		client.get("/hi").header("X-Token", "secret").run().assertStatus(200).assertContent("hello");
	}

	@Test void a02_converterInstance() throws Exception {
		var servlet = RestServlet.builder(Plain.class).serializers(JsonSerializer.class).converters(new BangConverter()).build();
		MockRestClient.build(servlet).get("/hi").accept("application/json").run().assertStatus(200).assertContent("\"hello!\"");
	}

	@Test void a03_serializerParserInstances() {
		var ser = JsonSerializer.DEFAULT_READABLE;
		var par = JsonParser.DEFAULT;
		var servlet = RestServlet.builder(Plain.class).serializers(ser).parsers(par).build();
		MockRestClient.build(servlet);
		var ctx = servlet.getContext();
		assertTrue(ctx.getSerializers().getSerializers().contains(ser));
		assertTrue(ctx.getParsers().getParsers().contains(par));
	}

	@Test void a04_encoderInstance() {
		var servlet = RestServlet.builder(Plain.class).encoders(new GzipEncoder()).build();
		MockRestClient.build(servlet);
		assertTrue(servlet.getContext().getEncoders().getSupportedEncodings().contains("gzip"));
	}

	// Serializer sets prepend each addition, so the entry added later (the instance) takes precedence over the class entry.
	@Test void a05_instancesTakePrecedenceOverClassesWithinOneLevel() {
		var ser = JsonSerializer.DEFAULT_READABLE;
		var servlet = RestServlet.builder(Plain.class).serializers(JsonSerializer.class).serializers(ser).build();
		MockRestClient.build(servlet);
		var list = servlet.getContext().getSerializers().getSerializers();
		var classIdx = -1;
		for (var i = 0; i < list.size(); i++)
			if (list.get(i).getClass() == JsonSerializer.class && list.get(i) != ser) {
				classIdx = i;
				break;
			}
		assertTrue(classIdx >= 0, "Class entry not found: " + list);
		assertTrue(list.indexOf(ser) >= 0 && list.indexOf(ser) < classIdx, "Instances must precede class entries at the same level: " + list);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Instance forms through mixins (host-to-mixin chain)
	//------------------------------------------------------------------------------------------------------------------

	@Rest
	public static class ProbeMixin extends RestMixin {
		@RestGet(path="/probe")
		public String probe() {
			return "mixin";
		}
	}

	/** A mixin that opts out of inheriting the host's guards. */
	@Rest(noInherit="guards")
	public static class OpenProbeMixin extends RestMixin {
		@RestGet(path="/open")
		public String open() {
			return "open";
		}
	}

	@Rest(mixins={ProbeMixin.class, OpenProbeMixin.class})
	public static class MixHost extends RestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/own")
		public String own() {
			return "own";
		}
	}

	@Test void a06_hostInstanceGuardProtectsMixinEndpoint() throws Exception {
		var host = RestServlet.builder(MixHost.class).guards(new TokenGuard("t")).build();
		var c = MockRestClient.buildLax(host);
		c.get("/own").run().assertStatus(403);
		c.get("/probe").run().assertStatus(403);
		c.get("/probe").header("X-Token", "t").run().assertStatus(200).assertContent("mixin");
	}

	@Test void a07_noInheritOnMixinCutsHostInstanceGuard() throws Exception {
		var host = RestServlet.builder(MixHost.class).guards(new TokenGuard("t")).build();
		var c = MockRestClient.buildLax(host);
		c.get("/open").run().assertStatus(200).assertContent("open");
		c.get("/own").run().assertStatus(403);
	}

	@Test void a08_hostInstanceConverterReachesMixinEndpoint() throws Exception {
		var host = RestServlet.builder(MixHost.class).serializers(JsonSerializer.class).converters(new BangConverter()).build();
		MockRestClient.build(host).get("/probe").accept("application/json").run().assertStatus(200).assertContent("\"mixin!\"");
	}

	@Rest(mixins={NavigationMixin.class})
	public static class NavHost extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	@Test void a09_hostInstanceGuardProtectsNavigationMixin() throws Exception {
		var host = RestServlet.builder(NavHost.class).guards(new TokenGuard("t")).build();
		var c = MockRestClient.buildLax(host);
		c.get("/").run().assertStatus(403);
		assertNotEquals(403, c.get("/").header("X-Token", "t").run().getStatusCode());
	}

	@Rest(mixins={AdminMixin.class}, management="DELEGATE")
	public static class AdminHost extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	@Rest(mixins={EchoMixin.class}, management="DELEGATE")
	public static class EchoHost extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	// "DELEGATE" leaves the decision to the application guards, so the instance guard is what decides. Without the token
	// the guard answers 403 before the operation is consulted; with it the answer must be something other than 403.
	@Test void a10_hostInstanceGuardProtectsAdminMixin() throws Exception {
		var host = RestServlet.builder(AdminHost.class).guards(new TokenGuard("t")).build();
		var c = MockRestClient.buildLax(host);
		c.get("/admin/threads").run().assertStatus(403);
		assertNotEquals(403, c.get("/admin/threads").header("X-Token", "t").run().getStatusCode());
	}

	@Test void a11_hostInstanceGuardProtectsEchoMixin() throws Exception {
		var host = RestServlet.builder(EchoHost.class).guards(new TokenGuard("t")).build();
		var c = MockRestClient.buildLax(host);
		c.get("/echo/x").run().assertStatus(403);
		assertNotEquals(403, c.get("/echo/x").header("X-Token", "t").run().getStatusCode());
	}

	//------------------------------------------------------------------------------------------------------------------
	// Isolation of children from instance forms
	//------------------------------------------------------------------------------------------------------------------

	@Rest(path="/iso")
	public static class IsolatedKid extends RestResource {
		@RestGet(path="/hi")
		public String hi() {
			return "kid";
		}
	}

	@Test void a12_parentInstanceGuardDoesNotReachIsolatedChild() throws Exception {
		var host = RestServlet.builder(Plain.class).guards(new TokenGuard("t")).child(new IsolatedKid()).build();
		var c = MockRestClient.buildLax(host);
		c.get("/hi").run().assertStatus(403);
		c.get("/iso/hi").run().assertStatus(200).assertContent("kid");   // children stay isolated
	}

	@Test void a13_childInstanceGuardAppliesToThatChild() throws Exception {
		var kid = RestResource.builder(IsolatedKid.class).guards(new TokenGuard("k")).build();
		var host = RestServlet.builder(Plain.class).child(kid).build();
		var c = MockRestClient.buildLax(host);
		c.get("/iso/hi").run().assertStatus(403);
		c.get("/iso/hi").header("X-Token", "k").run().assertStatus(200);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Children
	//------------------------------------------------------------------------------------------------------------------

	@Rest(path="/alpha")
	public static class Alpha extends RestResource {
		@RestGet(path="/ping") public String ping() { return "alpha"; }
	}

	/** No @Rest at all. */
	public static class Bare extends RestResource {
		@RestGet(path="/ping") public String ping() { return "bare"; }
	}

	public static class Pojo {
		@RestGet(path="/ping") public String ping() { return "pojo"; }
	}

	public static class Root extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	@Rest(children={Alpha.class})
	public static class RootWithAnnoChild extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	/** Builds a root context directly so that init failures can be asserted on message and cause. */
	private static RestContext buildRootContext(RestServlet root, AbstractRestBuilder<?,?> b) throws Exception {
		return new RestContext(new RestContext.Args(root.getClass(), null, null, () -> root, "", null, null, null, new RestContext.ContextKind.Root(), b))
			.postInit();
	}

	/** All messages in the cause chain, joined. */
	private static String chain(Throwable t) {
		var sb = new StringBuilder();
		for (; t != null; t = t.getCause())
			sb.append(t.getMessage()).append(" | ");
		return sb.toString();
	}

	@Test void b01_instanceChildWithAnnotatedPath() throws Exception {
		var root = RestServlet.builder(Root.class).child(new Alpha()).build();
		MockRestClient.build(root).get("/alpha/ping").run().assertStatus(200).assertContent("alpha");
	}

	@Test void b02_classChild() throws Exception {
		var root = RestServlet.builder(Root.class).child(Alpha.class).build();
		MockRestClient.build(root).get("/alpha/ping").run().assertStatus(200).assertContent("alpha");
	}

	@Test void b03_childPathOverride() throws Exception {
		var root = RestServlet.builder(Root.class).child("/other", new Alpha()).build();
		var c = MockRestClient.buildLax(root);
		c.get("/other/ping").run().assertStatus(200).assertContent("alpha");
		c.get("/alpha/ping").run().assertStatus(404);
	}

	@Test void b04_childWithNoRestAnnotation_builderPath() throws Exception {
		var bare = RestResource.builder(Bare.class).path("/bare").build();
		var root = RestServlet.builder(Root.class).child(bare).build();
		MockRestClient.build(root).get("/bare/ping").run().assertStatus(200).assertContent("bare");
	}

	@Test void b05_pojoChildMountsWithExplicitPath() throws Exception {
		var root = RestServlet.builder(Root.class).child("/pojo", new Pojo()).build();
		MockRestClient.build(root).get("/pojo/ping").run().assertStatus(200).assertContent("pojo");
	}

	@Test void b06_mixedFormKeepsCallOrderAndKinds() {
		var b = RestServlet.builder(Root.class).children(Alpha.class, new Bare());
		var defs = b.getChildDefs();
		assertEquals(2, defs.size());
		assertFalse(defs.get(0).isInstance());
		assertTrue(defs.get(1).isInstance());
	}

	@Test void b07_duplicatePathRejectedWithBothOrigins() {
		var b = RestServlet.builder(Root.class).child(new Alpha()).child(Alpha.class);
		var e = assertThrows(Exception.class, () -> buildRootContext(b.build(), b));
		var msg = chain(e);
		assertTrue(msg.contains("Duplicate child path 'alpha'"), msg);
		assertTrue(msg.contains("builder child") && msg.contains(Alpha.class.getName()), msg);
	}

	@Test void b08_emptyPathRejectedWithClearMessage() {
		var b = RestServlet.builder(Root.class).child(new Bare());
		var e = assertThrows(Exception.class, () -> buildRootContext(b.build(), b));
		var msg = chain(e);
		assertTrue(msg.contains("has no path") && msg.contains(Bare.class.getName()), msg);
	}

	@Test void b09_claimPathMessageNamesBothOrigins() {
		var b = RestChildren.create(null, null, null);
		b.claimPath("/x", "first");
		var e = assertThrows(IllegalStateException.class, () -> b.claimPath("x", "second"));   // leading slash is normalised away
		assertTrue(e.getMessage().contains("first") && e.getMessage().contains("second"), e.getMessage());
	}

	@Test void b10_builderChildCollidesWithAnnotationChild() {
		var b = RestServlet.builder(RootWithAnnoChild.class).child(new Alpha());
		var e = assertThrows(Exception.class, () -> buildRootContext(b.build(), b));
		var msg = chain(e);
		assertTrue(msg.contains("Duplicate child path 'alpha'") && msg.contains("annotation child"), msg);
	}

	@Test void b11_annotationChildrenMountBeforeBuilderChildren() throws Exception {
		var root = RestServlet.builder(RootWithAnnoChild.class).child("/zed", new Pojo()).build();
		var c = MockRestClient.build(root);
		var keys = new ArrayList<>(root.getContext().getRestChildren().asMap().keySet());
		assertEquals(List.of("alpha", "zed"), keys);
		c.get("/alpha/ping").run().assertStatus(200);
		c.get("/zed/ping").run().assertStatus(200);
	}

	@Test void b12_legacyChildrenClassFormAppendsOnRepeat() {
		var b = RestServlet.builder(Root.class).children(Alpha.class).children(Bare.class);
		assertEquals(2, b.getChildDefs().size());
		assertEquals(Alpha.class, b.getChildDefs().get(0).type());
		assertEquals(Bare.class, b.getChildDefs().get(1).type());
		assertEquals(0, b.toRestAnnotation().children().length, "builder children no longer go to the annotation bag");
		b.children(new Class<?>[0]);    // no arguments: clears nothing
		assertEquals(2, b.getChildDefs().size());
	}

	/** Builds a {@code MixHost} root context and then a mixin sub-context for {@code ProbeMixin} configured by the given builder. */
	private static RestContext buildMixinContext(AbstractRestBuilder<?,?> mb) throws Exception {
		var hostBuilder = RestServlet.builder(MixHost.class);
		var hostCtx = buildRootContext(hostBuilder.build(), hostBuilder);
		var mixin = new ProbeMixin();
		var args = new RestContext.Args(ProbeMixin.class, hostCtx, null, () -> mixin, "", null, null, null,
			new RestContext.ContextKind.Mixin(RestContext.ResolvedMixin.ofBare(ProbeMixin.class)), mb);
		return new RestContext(args).postInit();
	}

	@Test void b13_mixinBuilderChildrenRejected() {
		var mb = RestMixin.builder(ProbeMixin.class).child(new Alpha());
		var e = assertThrows(Exception.class, () -> buildMixinContext(mb));
		assertTrue(chain(e).contains("cannot declare children"), chain(e));
	}

	@Test void b14_legacyAndInstanceFormsShareCallOrder() {
		var b = RestServlet.builder(Root.class).children(Alpha.class).child("/zed", new Pojo()).children(Bare.class);
		var defs = b.getChildDefs();
		assertEquals(3, defs.size());
		assertEquals(Alpha.class, defs.get(0).type());
		assertEquals(Pojo.class, defs.get(1).type());
		assertEquals(Bare.class, defs.get(2).type());
	}

	@Test void b15_legacyClassListedTwiceIsDuplicate() {
		var b = RestServlet.builder(Root.class).children(Alpha.class).children(Alpha.class);
		var e = assertThrows(Exception.class, () -> buildRootContext(b.build(), b));
		assertTrue(chain(e).contains("Duplicate child path 'alpha'"), chain(e));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Bean store
	//------------------------------------------------------------------------------------------------------------------

	public static class Greeting {
		final String text;
		public Greeting(String text) {
			this.text = text;
		}
	}

	@Rest(path="/g")
	public static class Needs extends RestResource {
		private final Greeting greeting;
		public Needs(Greeting greeting) {
			this.greeting = greeting;
		}
		@RestGet(path="/hi")
		public String hi() {
			return greeting.text;
		}
	}

	@Test void c01_builderBeanStoreFeedsChildConstruction() throws Exception {
		var store = new BasicBeanStore();
		store.addBean(Greeting.class, new Greeting("from-store"));
		var root = RestServlet.builder(Root.class).beanStore(store).child(Needs.class).build();
		MockRestClient.build(root).get("/g/hi").run().assertStatus(200).assertContent("from-store");
	}

	@Test void c02_beanStoreOnChildRejectedWithKindAndName() {
		var kidBuilder = RestResource.builder(Alpha.class).beanStore(new BasicBeanStore());
		var rootBuilder = RestServlet.builder(Root.class).child(kidBuilder.build());
		var e = assertThrows(Exception.class, () -> buildRootContext(rootBuilder.build(), rootBuilder));
		var msg = chain(e);
		assertTrue(msg.contains("only supported on a root resource") && msg.contains("child") && msg.contains(Alpha.class.getName()), msg);
	}

	@Test void c03_frameworkDoesNotWriteIntoSuppliedStore() {
		var store = new BasicBeanStore();
		var root = RestServlet.builder(Root.class).beanStore(store).build();
		MockRestClient.build(root);
		assertTrue(store.getBean(ResourceSupplier.class).isEmpty(), "ResourceSupplier must stay in the framework's own layer");
	}

	public static class StoreOwner extends RestServlet {
		private static final long serialVersionUID = 1L;
		@Bean
		public WritableBeanStore createBeanStore() {
			throw new IllegalStateException("The class's own @Bean WritableBeanStore factory must not run when a builder store is set.");
		}
	}

	@Test void c04_builderStoreWinsOverResourceBeanStoreFactory() {
		var root = RestServlet.builder(StoreOwner.class).beanStore(new BasicBeanStore()).build();
		MockRestClient.build(root);   // would throw if the factory were consulted
		assertNotNull(root.getContext());
	}

	@Test void c05_localBeanBeatsBuilderStoreEntry() {
		var store = new BasicBeanStore();
		store.addBean(Greeting.class, new Greeting("store"));
		var root = RestServlet.builder(Root.class).beanStore(store).build();
		MockRestClient.build(root);
		assertEquals("store", root.getContext().getBeanStore().getBean(Greeting.class).orElseThrow().text);
		// Documented order: per-resource entries are consulted before the builder store.
		root.getContext().getBeanStore().addBean(Greeting.class, new Greeting("local"));
		assertEquals("local", root.getContext().getBeanStore().getBean(Greeting.class).orElseThrow().text);
	}

	@Test void c06_beanStoreOnMixinRejected() {
		var mb = RestMixin.builder(ProbeMixin.class).beanStore(new BasicBeanStore());
		var e = assertThrows(Exception.class, () -> buildMixinContext(mb));
		var msg = chain(e);
		assertTrue(msg.contains("only supported on a root resource") && msg.contains("mixin"), msg);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Fully programmatic tree
	//------------------------------------------------------------------------------------------------------------------

	public static class NoAnnoRoot extends RestServlet {
		private static final long serialVersionUID = 1L;
		@RestGet(path="/root")
		public String root() {
			return "root";
		}
	}

	public static class NoAnnoKid extends RestResource {
		@RestGet(path="/hi")
		public String hi() {
			return "kid";
		}
	}

	public static class NoAnnoGrand extends RestResource {
		@RestGet(path="/deep")
		public String deep() {
			return "deep";
		}
	}

	@Test void d01_fullyProgrammaticTree() throws Exception {
		var grand = JuneauRest.createResource(NoAnnoGrand.class).path("/grand").build();
		var kid = JuneauRest.createResource(NoAnnoKid.class)
			.path("/kid")
			.guards(new TokenGuard("k"))
			.serializers(JsonSerializer.DEFAULT_READABLE)
			.child(grand)
			.build();
		var root = JuneauRest.create(NoAnnoRoot.class).child(kid).build();
		var c = MockRestClient.buildLax(root);
		c.get("/root").run().assertStatus(200).assertContent("root");
		c.get("/kid/hi").run().assertStatus(403);
		c.get("/kid/hi").header("X-Token", "k").run().assertStatus(200).assertContent("\"kid\"");   // the child's own JSON serializer applies
		// The grandchild is isolated from the child's guard (children never inherit a parent's @Rest definitions).
		c.get("/kid/grand/deep").run().assertStatus(200).assertContent("deep");
	}

	@Test void d02_createReturnsDefaultBuilders() {
		assertNotNull(JuneauRest.create(NoAnnoRoot.class));
		assertNotNull(JuneauRest.createResource(NoAnnoKid.class));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Pending children
	//------------------------------------------------------------------------------------------------------------------

	public static class Group extends BasicRestServletGroup {
		private static final long serialVersionUID = 1L;
	}

	@Test void e01_addChildBeforeInitIsQueuedThenMounted() throws Exception {
		var group = new Group();
		assertNull(group.addChild(new Alpha()));         // queued, no context yet
		assertEquals(1, group.pendingChildCount());
		MockRestClient.build(group).get("/alpha/ping").run().assertStatus(200).assertContent("alpha");
		assertEquals(0, group.pendingChildCount());
	}

	@Test void e02_addChildAfterInitMountsImmediately() throws Exception {
		var group = new Group();
		var c = MockRestClient.build(group);
		assertNotNull(group.addChild(new Alpha()));
		c.get("/alpha/ping").run().assertStatus(200).assertContent("alpha");
	}

	@Test void e03_queuedClassChildAtExplicitPathMountsAsClass() throws Exception {
		var group = new Group();
		assertNull(group.addChild("/cls", Alpha.class));    // addChild(String, Class), never routed through addChild(String, Object)
		MockRestClient.build(group).get("/cls/ping").run().assertStatus(200).assertContent("alpha");
	}

	@Test void e04_queuedChildFailureFailsInitAndClearsQueue() throws Exception {
		var group = new Group();
		group.addChild(new Alpha());
		group.addChild(new Alpha());          // duplicate path; both are queued
		// init fails fast on the first queued child that cannot be mounted; the mock client surfaces that failure.
		var e = assertThrows(Exception.class, () -> MockRestClient.build(group));
		assertTrue(chain(e).contains("already registered"), chain(e));
		assertEquals(0, group.pendingChildCount(), "queue must be cleared after a failed drain");
	}

	@Test void e05_queuedChildrenDrainWhenServletIsMountedAsChild() throws Exception {
		var inner = new Group();
		inner.addChild(new Alpha());          // queued: inner has no context yet
		var outer = new Group();
		outer.addChild("/inner", inner);      // queued on outer, then mounted: mounting calls inner.setContext(...), which must drain
		var c = MockRestClient.build(outer);
		c.get("/inner/alpha/ping").run().assertStatus(200).assertContent("alpha");
	}

	@Test void e06_addDuringInitIsNotLost() throws Exception {
		// init() and addChildOrQueue() synchronise on the servlet, so an add that races init either lands in the queue
		// (and is drained) or goes to the live context. Run many iterations to exercise the interleavings.
		for (var i = 0; i < 50; i++) {
			var group = new Group();
			var failure = new AtomicReference<Exception>();
			var t = new Thread(() -> {
				try {
					group.addChild(new Alpha());
				} catch (Exception e) {
					failure.set(e);
				}
			});
			t.start();
			var c = MockRestClient.build(group);
			t.join();
			assertNull(failure.get());
			c.get("/alpha/ping").run().assertStatus(200);
		}
	}

	@Test void e07_objectTypedClassIsMountedAsClassNotInstance() throws Exception {
		var group = new Group();
		var c = MockRestClient.build(group);
		Object cls = Alpha.class;
		assertNotNull(group.getChildResources().addChild("/typed", cls));
		c.get("/typed/ping").run().assertStatus(200).assertContent("alpha");
	}
}
