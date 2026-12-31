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
package org.apache.juneau.rest.server.springboot;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.net.http.*;
import java.net.http.HttpResponse.*;
import java.util.*;

import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.autoconfigure.*;
import org.springframework.boot.builder.*;
import org.springframework.boot.context.event.*;
import org.springframework.boot.web.servlet.*;
import org.springframework.context.*;
import org.springframework.context.annotation.*;
import org.springframework.context.event.EventListener;

/**
 * Children added from Spring configuration: before the servlet is initialized, after the context refreshed (lazy and
 * eager servlet initialization), on application-ready, and through the programmatic facade with a Spring bean store.
 */
@org.apache.juneau.testing.SpringbootTest
@SuppressWarnings({
	"resource" // The JDK HttpClient is not a resource; each test closes its Spring context itself.
})
class SpringRestServletGroup_InstanceChildren_Test {

	public static class Greeter {
		final String text;
		public Greeter(String text) {
			this.text = text;
		}
	}

	@Rest(path="/alpha")
	public static class Alpha extends RestResource {
		private final Greeter greeter;
		public Alpha(Greeter greeter) {
			this.greeter = greeter;
		}
		@RestGet(path="/ping")
		public String ping() {
			return greeter.text;
		}
	}

	@Rest(path="/beta")
	public static class Beta extends RestResource {
		private final Greeter greeter;
		public Beta(Greeter greeter) {
			this.greeter = greeter;
		}
		@RestGet(path="/ping")
		public String ping() {
			return greeter.text;
		}
	}

	@Rest(paths="/root/*")
	public static class Root extends BasicSpringRestServletGroup {
		private static final long serialVersionUID = 1L;
	}

	/** A plain facade root (no Spring base class). */
	@Rest(paths="/root/*")
	public static class FacadeRoot extends RestServlet {
		private static final long serialVersionUID = 1L;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Group servlet: addChild from Spring
	//------------------------------------------------------------------------------------------------------------------

	@Configuration
	@EnableAutoConfiguration
	public static class PreInitConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public Root root(Greeter greeter) throws Exception {
			var root = new Root();
			root.addChild(new Alpha(greeter));     // the servlet has no context yet: queued
			return root;
		}
		@Bean public ServletRegistrationBean<Root> rootRegistration(Root root) { return JuneauServletRegistrations.forServlet(root, null); }
	}

	@Configuration
	@EnableAutoConfiguration
	public static class LazyConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public Root root() { return new Root(); }
		@Bean public ServletRegistrationBean<Root> rootRegistration(Root root) { return JuneauServletRegistrations.forServlet(root, null); }
	}

	@Configuration
	@EnableAutoConfiguration
	public static class EagerConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public Root root() { return new Root(); }
		@Bean public ServletRegistrationBean<Root> rootRegistration(Root root) {
			var reg = JuneauServletRegistrations.forServlet(root, null);
			reg.setLoadOnStartup(1);
			return reg;
		}
	}

	@Configuration
	@EnableAutoConfiguration
	public static class ReadyEventConfig extends EagerConfig {
		@EventListener(ApplicationReadyEvent.class)
		public void ready(ApplicationReadyEvent e) throws Exception {
			var ctx = e.getApplicationContext();
			ctx.getBean(Root.class).addChild(new Alpha(ctx.getBean(Greeter.class)));
		}
	}

	@Test void a01_addChildInBeanMethodBeforeInit() throws Exception {
		var ctx = start(PreInitConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	@Test void a02_addChildAfterRefreshWithLazyInit() throws Exception {
		var ctx = start(LazyConfig.class);
		try {
			ctx.getBean(Root.class).addChild(new Alpha(ctx.getBean(Greeter.class)));
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	@Test void a03_addChildAfterRefreshWithEagerInit() throws Exception {
		var ctx = start(EagerConfig.class);
		try {
			ctx.getBean(Root.class).addChild(new Alpha(ctx.getBean(Greeter.class)));
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	@Test void a04_addChildOnApplicationReady() throws Exception {
		var ctx = start(ReadyEventConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Facade roots
	//------------------------------------------------------------------------------------------------------------------

	@Configuration
	@EnableAutoConfiguration
	public static class FacadeBeanConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public FacadeRoot root(ApplicationContext ctx) {
			return JuneauRest.create(FacadeRoot.class)
				.beanStore(JuneauSpring.beanStore(ctx))
				.child(Alpha.class)
				.build();
		}
		@Bean public ServletRegistrationBean<FacadeRoot> rootRegistration(FacadeRoot root) { return JuneauServletRegistrations.forServlet(root, null); }
	}

	@Configuration
	@EnableAutoConfiguration
	public static class FacadeInstanceConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public Alpha alpha(Greeter greeter) { return new Alpha(greeter); }
		@Bean public FacadeRoot root(Alpha alpha) { return JuneauRest.create(FacadeRoot.class).child(alpha).build(); }
		@Bean public ServletRegistrationBean<FacadeRoot> rootRegistration(FacadeRoot root) { return JuneauServletRegistrations.forServlet(root, null); }
	}

	@Configuration
	@EnableAutoConfiguration
	public static class FacadeListConfig {
		@Bean public Greeter greeter() { return new Greeter("hello-from-spring"); }
		@Bean public Alpha alpha(Greeter greeter) { return new Alpha(greeter); }
		@Bean public Beta beta(Greeter greeter) { return new Beta(greeter); }
		@Bean public FacadeRoot root(List<RestResource> kids, ApplicationContext ctx) {
			return JuneauRest.create(FacadeRoot.class).beanStore(JuneauSpring.beanStore(ctx)).children(kids).build();
		}
		@Bean public ServletRegistrationBean<FacadeRoot> rootRegistration(FacadeRoot root) { return JuneauServletRegistrations.forServlet(root, null); }
	}

	@Test void b01_facadeWithSpringBeanStoreConstructsClassChild() throws Exception {
		var ctx = start(FacadeBeanConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	@Test void b02_facadeWithSpringManagedInstanceChild() throws Exception {
		var ctx = start(FacadeInstanceConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
		} finally {
			ctx.close();
		}
	}

	@Test void b03_springContextIsNotWrittenTo() throws Exception {
		var ctx = start(FacadeBeanConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
			assertNull(ctx.getBeanProvider(ResourceSupplier.class).getIfAvailable());
		} finally {
			ctx.close();
		}
	}

	@Test void b04_childrenListForm() throws Exception {
		var ctx = start(FacadeListConfig.class);
		try {
			assertPing(ctx, "/root/alpha/ping");
			assertPing(ctx, "/root/beta/ping");
		} finally {
			ctx.close();
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Helpers
	//------------------------------------------------------------------------------------------------------------------

	private static ConfigurableApplicationContext start(Class<?> config) {
		return new SpringApplicationBuilder(config).properties("server.port=0", "spring.main.banner-mode=off").run();
	}

	private static void assertPing(ConfigurableApplicationContext ctx, String path) throws Exception {
		var port = ctx.getEnvironment().getProperty("local.server.port");
		var res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(), BodyHandlers.ofString());
		assertEquals(200, res.statusCode(), res.body());
		assertTrue(res.body().contains("hello-from-spring"), res.body());
	}
}
