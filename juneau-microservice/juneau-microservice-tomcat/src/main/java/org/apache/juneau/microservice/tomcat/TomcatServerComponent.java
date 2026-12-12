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
package org.apache.juneau.microservice.tomcat;

import static org.apache.juneau.commons.reflect.ReflectionUtils.*;
import static org.apache.juneau.commons.utils.FileUtils.*;
import static org.apache.juneau.commons.utils.ObjectUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;
import static org.apache.juneau.marshall.collections.JsonMap.*;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.*;

import org.apache.catalina.*;
import org.apache.catalina.startup.*;
import org.apache.coyote.*;
import org.apache.juneau.commons.inject.*;
import org.apache.juneau.commons.reflect.*;
import org.apache.juneau.config.event.*;
import org.apache.juneau.marshall.cp.*;
import org.apache.juneau.microservice.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.health.*;
import org.apache.juneau.rest.server.servlet.*;
import org.apache.tomcat.util.descriptor.web.*;

import jakarta.servlet.*;

/**
 * Drives the embedded Tomcat server lifecycle on behalf of the microservice via the {@link MicroserviceListener} fan-out.
 *
 * <p>
 * Contributed by {@link TomcatConfiguration} as a <c>@Bean</c>.  The microservice's {@link Microservice#start()}
 * call invokes {@link #onStart(Microservice)}, which:
 * <ol>
 * 	<li>Picks the first available port from the resolved {@link TomcatSettings#getPorts() ports} (falling back to
 * 		<c>Tomcat/port</c> config, then <c>Tomcat-Port</c> manifest, then <c>8000</c>).
 * 	<li>Resolves the {@link Tomcat} instance — preferring an externally-supplied <c>@Bean Tomcat</c>, otherwise
 * 		building one programmatically via the {@link TomcatServerFactory} against a writable base directory.
 * 	<li>Mounts servlets from {@code Tomcat/servlets}, {@code Tomcat/servletMap}, {@code Tomcat/servletAttributes}
 * 		config sections, plus auto-mounts every {@code @Bean Servlet} whose runtime class is annotated with
 * 		{@link Rest @Rest} (at {@link Rest#path()}, or <c>"/"</c> when no path is set).
 * 	<li>Mounts every <c>@Bean</c> {@link ServletFilterRegistration} (and the <c>@Bean</c> <c>AuthFilterChain</c>, at
 * 		<c>/*</c>, unless a registration already wraps it) in {@link ServletFilterRegistration#getOrder() order}.
 * 	<li>Materializes the connector via {@link Tomcat#getConnector()}, starts the server, and publishes the bound
 * 		port via the {@code availablePort} / {@code juneau.serverPort} system properties.
 * </ol>
 *
 * <p>
 * {@link #onStop(Microservice)} performs the inverse: stops and destroys the server gracefully in a worker thread,
 * then deletes the auto-created temp base directory (if one was created).
 *
 * <p>
 * External callers reach this component via
 * {@code Microservice.getInstance().getBeanStore().getBean(TomcatServerComponent.class).orElseThrow()}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauMicroserviceTomcat">juneau-microservice-tomcat</a>
 * </ul>
 *
 * @since 10.0.0
 */
@SuppressWarnings({
	"java:S115", // Constants use UPPER_SNAKE_CASE convention (e.g., ROOT_CONTEXT_PATH)
	"java:S3878", // Array wrapper required to dispatch to varargs overload; without it the call recurses infinitely back to this single-String overload.
	"resource" // The Tomcat server is held by this component and closed in onStop(); its lifecycle spans onStart/onStop, so it cannot be try-with-resources. Eclipse JDT @Owning warning is by design.
})
public class TomcatServerComponent implements MicroserviceListener {

	@SuppressWarnings({
		"java:S2245" // Non-security use: port-selection jitter only; not used for tokens, session IDs, or any security-sensitive purpose.
	})
	private static final Random RANDOM = new Random();
	private static final String ROOT_CONTEXT_PATH = "";
	private static final String ROOT_DOC_BASE = ".";

	/** Default bounded graceful-shutdown drain timeout applied when none is configured. */
	static final Duration DEFAULT_STOP_TIMEOUT = Duration.ofSeconds(30);

	private final Messages messages = Messages.of(TomcatServerComponent.class);
	private final AtomicReference<Tomcat> tomcat = new AtomicReference<>();
	private final AtomicReference<Microservice> microservice = new AtomicReference<>();
	private final AtomicReference<File> baseDir = new AtomicReference<>();
	private final AtomicBoolean ownsBaseDir = new AtomicBoolean(false);
	private final AtomicReference<Duration> stopTimeout = new AtomicReference<>(DEFAULT_STOP_TIMEOUT);
	private final AtomicReference<Duration> shutdownSettleDelay = new AtomicReference<>(Duration.ZERO);

	/**
	 * Env-driven sentinel for {@code availablePort}; {@link Optional#empty()} when unset (in which case
	 * {@link #onStart(Microservice)} publishes the bound port back as the {@code availablePort} system property).
	 */
	@Value("${availablePort}")
	Optional<String> availablePortEnv = oe();

	/**
	 * Env-driven sentinel for {@code juneau.serverPort}; {@link Optional#empty()} when unset (in which case
	 * {@link #onStart(Microservice)} publishes the bound port back as the {@code juneau.serverPort} system property).
	 */
	@Value("${juneau.serverPort}")
	Optional<String> serverPortEnv = oe();

	private static int[] parseIntArray(String csv) {
		if (ie(csv))
			return new int[0];
		var parts = csv.split(",");
		var out = new int[parts.length];
		for (var i = 0; i < parts.length; i++)
			out[i] = Integer.parseInt(parts[i].trim());
		return out;
	}

	private static int findOpenPort(int[] ports, String bindAddress) {
		for (var port : ports) {
			if (port == 0)
				port = RANDOM.nextInt((ports[0] > 32767 ? 65535 : 32767) - ports[0] + 1) + ports[0]; // Upper bound must not be below the lower bound.
			try (var ss = new ServerSocket(port, 50, InetAddress.getByName(bindAddress))) {
				return port;
			} catch (IOException e) {
				// Port is in use, try next port in array
			}
		}
		return 0;
	}

	private static String normalizePathSpec(String rawPath) {
		var p = rawPath == null ? "" : rawPath;
		if (p.isEmpty() || eq(p, "/"))
			return "/*";
		if (! p.startsWith("/"))
			p = "/" + p;
		if (! p.endsWith("/*"))
			p = trimTrailingSlashes(p) + "/*";
		return p;
	}

	private static String normalizeExactPathSpec(String rawPath) {
		var p = rawPath == null ? "" : trimTrailingSlashes(rawPath);
		if (p.isEmpty())
			return "/";
		if (! p.startsWith("/"))
			p = "/" + p;
		return p;
	}

	/**
	 * Resolves the top-level Tomcat mount path-specs for an auto-discovered {@code @Rest}-annotated servlet.
	 *
	 * <p>
	 * Delegates to {@link RestContext#resolveTopLevelPaths(Class, Object, BeanStore)} so the runtime-override
	 * resolution chain (programmatic &gt; {@code getPaths()} getter &gt; annotation default) is honored at
	 * mount time. The programmatic Builder rung is N/A for Tomcat auto-discovery (the {@code RestContext} does
	 * not exist yet at this point in the lifecycle); users can substitute by overriding {@code getPaths()} on
	 * the resource class, or by leaning on SVL inside {@code @Rest(paths=...)} elements (e.g.
	 * {@code paths={"${C:health.paths}"}}) so each element is resolved through {@code Config} /
	 * {@code ${E:...}} / {@code ${S:...}} before being comma-split.
	 *
	 * @return The normalized exact-match path-specs (for multi-mount), or the singular {@code @Rest(path)}-style
	 * 	{@code "/...&#47;*"} pathspec when no {@code paths} are resolved.
	 */
	private static String[] restPathsFor(Servlet servlet, BeanStore store) {
		var cls = servlet.getClass();
		var r = cls.getAnnotation(Rest.class);
		if (r == null)
			return new String[] {"/*"};
		var resolved = RestContext.resolveTopLevelPaths(cls, servlet, store);
		if (resolved.length > 0)
			return Arrays.stream(resolved).map(TomcatServerComponent::normalizeExactPathSpec).toArray(String[]::new);
		return new String[] {normalizePathSpec(r.path())};
	}

	/**
	 * Constructor.
	 */
	@SuppressWarnings({
		"java:S1186" // Empty constructor; all state is initialized via onStart(Microservice) when wired through the bean store.
	})
	public TomcatServerComponent() {}

	@Override /* Overridden from MicroserviceListener */
	@SuppressWarnings({
		"java:S3776" // Cognitive complexity acceptable for server creation logic
	})
	public void onStart(Microservice ms) {
		try {
			microservice.set(ms);
			var store = ms.getBeanStore();
			ClassInfo.of(this).inject(this, store);
			var cf = ms.getConfig();
			var mf = ms.getManifest();
			var settings = store.getBean(TomcatSettings.class).orElseGet(() -> TomcatSettings.create().build());

			// Port resolution: settings > Tomcat/port config > Tomcat-Port manifest > 8000
			var ports = settings.getPorts();
			if (ports == null)
				ports = cf.get("Tomcat/port").as(int[].class)
					.orElseGet(() -> mf.get("Tomcat-Port").map(TomcatServerComponent::parseIntArray).orElseGet(() -> ints(8000)));
			// Binds to the loopback interface by default; set the juneau.bindAddress system property to listen elsewhere.
			var bindAddress = System.getProperty("juneau.bindAddress", "127.0.0.1");
			var availablePort = findOpenPort(ports, bindAddress);

			if (availablePortEnv.isEmpty())
				// Intentional real-JVM-property publish: the bound port is exposed as a process-global system
				// property so external config/templates (e.g. the bundled jetty.xml's ${S:availablePort}) can read
				// it.  The ${S:...} SVL var resolves via raw System.getProperty (bypassing the Settings override
				// chain), so a Settings-based write would be invisible to those consumers.  The @Value-injected
				// availablePortEnv read side is already Settings-abstracted; only this publish must stay raw.
				System.setProperty("availablePort", String.valueOf(availablePort));

			// Prefer a @Bean-supplied Tomcat, else build one programmatically via the factory.
			var injectedTomcat = store.getBean(Tomcat.class).orElse(null);
			if (nn(injectedTomcat)) {
				tomcat.set(injectedTomcat);
			} else {
				var factory = store.getBean(TomcatServerFactory.class).orElseGet(BasicTomcatServerFactory::new);
				tomcat.set(createServer(factory, resolveBaseDir(settings)));
			}
			tomcat.get().setPort(availablePort);
			var connector = tomcat.get().getConnector();
			if (connector.getProtocolHandler() instanceof AbstractProtocol<?> ap)
				ap.setAddress(InetAddress.getByName(bindAddress));

			// Publish back to the store for downstream beans / lookups.
			store.addBean(Tomcat.class, tomcat.get());

			// Graceful-shutdown wiring (zero-downtime k8s rollouts), kept identical to the Jetty contract:
			//  - Resolve the bounded drain timeout (TomcatSettings > Tomcat/stopTimeout config > 30s default) so
			//    onStop() can wait for in-flight requests to complete before the server stops.
			//  - Remember the settle delay so onStop() can let the LB observe the /readyz 503 before draining.
			//  - Mark readiness ready so a freshly-(re)started service serves traffic.
			stopTimeout.set(coalesce(settings.getStopTimeout(), cf.get("Tomcat/stopTimeout").asLong().map(Duration::ofMillis).orElse(DEFAULT_STOP_TIMEOUT)));
			shutdownSettleDelay.set(coalesce(settings.getShutdownSettleDelay(), cf.get("Tomcat/shutdownSettleDelay").asLong().map(Duration::ofMillis).orElse(Duration.ZERO)));

			// Per-service readiness: reuse an app/test-supplied @Bean ReadinessState if present, else construct
			// one, and publish it into this microservice's bean store.  shared() is intentionally NOT used here:
			// it is one JVM-wide singleton, so falling back to it would leak this service's readiness into every
			// other default-configured microservice in the same JVM.  The health-probe servlet side of this
			// dual-store publish happens below, in the @Rest servlet auto-discovery loop.
			var readinessState = store.getBean(ReadinessState.class).orElseGet(ReadinessState::new);
			store.addBean(ReadinessState.class, readinessState);
			readinessState.markReady();

			// Track each servlet pathSpec with its declaring source so we can fail loudly on collisions.
			var mountedPaths = new LinkedHashMap<String,String>();

			for (var s : cf.get("Tomcat/servlets").asStringArray().orElse(new String[0]))
				mountConfiguredServlet(s, mountedPaths);

			cf.get("Tomcat/servletMap").asMap().orElse(EMPTY_MAP).forEach((k, v) -> mountMappedServlet(k, v, mountedPaths));

			cf.get("Tomcat/servletAttributes").asMap().orElse(EMPTY_MAP).forEach(this::addServletAttribute);

			// Mount the @Bean ServletFilterRegistration filters, plus the @Bean AuthFilterChain at /* unless a
			// registration already wraps it, outermost first.  Filter matching does not depend on whether the
			// servlets or the filters were added first, so mounting after the config-sourced servlets is fine.
			for (var registration : ServletFilterRegistration.collect(store))
				addFilter(registration);

			// Auto-discover @Rest servlets contributed via @Configuration/@Bean methods.
			// Path source precedence: @Rest(path=...) on the resource class, else "/".
			for (var e : store.getBeansOfType(Servlet.class).entrySet()) {
				var servlet = e.getValue();
				var cls = servlet.getClass();
				if (cls.getAnnotation(Rest.class) == null)
					continue;
				if (servlet instanceof HealthServlet hs)
					// Dual-store publish (READY-394): this probe's own RestContext bean store is not linked to
					// ms.getBeanStore(), so the lifecycle-owned instance must be handed to it explicitly before
					// it initializes; HealthServlet.initReadinessState() registers it into its own bean store.
					hs.publishReadinessState(readinessState);
				if (servlet instanceof ReadinessStateAware rsa)
					// Lets servlets holding long-lived streams (e.g. MCP subscriptions/listen) end them when shutdown
					// begins, so the graceful drain does not wait out the full stopTimeout for them.
					rsa.acceptReadinessState(readinessState);
				var pathSpecs = restPathsFor(servlet, store);
				var source = "@Bean " + cls.getName() + (ine(e.getKey()) ? "[" + e.getKey() + "]" : "");
				for (var pathSpec : pathSpecs)
					checkPathCollision(pathSpec, source, mountedPaths);
				addServlet(servlet, pathSpecs);
			}

			if (serverPortEnv.isEmpty())
				// Intentional real-JVM-property publish: juneau.serverPort is a documented cross-component/external
				// publication of the bound port, consumed via raw System.getProperty (and ${S:...} SVL).  A
				// Settings-based write would not be visible to those raw readers, so this is kept.  The
				// @Value-injected serverPortEnv read side is already Settings-abstracted.
				System.setProperty("juneau.serverPort", String.valueOf(availablePort));

			tomcat.get().start();
			ms.out(messages, "ServerStarted", getPort());
		} catch (Exception e) {
			throw toRex(e);
		}
	}

	@Override /* Overridden from MicroserviceListener */
	public void onStop(Microservice ms) {
		final Logger logger = ms.getLogger();
		// Flip readiness out of service BEFORE the connector stops so /readyz returns 503 and the load balancer /
		// Kubernetes stops routing new traffic while in-flight requests drain.  /livez stays healthy so the pod is
		// not killed mid-drain.  The settle delay (default 0) gives the LB a window to observe the 503.
		ReadinessState.resolve(ms.getBeanStore()).markOutOfService();
		ms.out(messages, "DrainingRequests");
		sleepQuietly(shutdownSettleDelay.get());
		var t = new Thread("TomcatServerComponentStop") {
			@Override /* Overridden from Thread */
			public void run() {
				try {
					var t2 = tomcat.get();
					if (t2 == null)
						return;
					drainConnector(t2, stopTimeout.get(), logger);
					ms.out(messages, "StoppingServer");
					t2.stop();
					t2.destroy();
					ms.out(messages, "ServerStopped");
				} catch (Exception e) {
					logger.log(Level.WARNING, localizedMessage(e), e);
				} finally {
					cleanupBaseDir();
				}
			}
		};
		t.start();
		try {
			t.join();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Pauses the connector (stops accepting new connections) and waits up to {@code timeout} for in-flight requests
	 * to drain before the caller stops the server.  Best-effort: never throws out of the shutdown sequence.
	 */
	private static void drainConnector(Tomcat t2, Duration timeout, Logger logger) {
		try {
			var connector = t2.getConnector();
			if (connector == null)
				return;
			connector.pause();
			var executor = connector.getProtocolHandler() == null ? null : connector.getProtocolHandler().getExecutor();
			if (executor instanceof ThreadPoolExecutor executor2) {
				var deadline = System.nanoTime() + Math.max(0L, timeout.toNanos());
				while (executor2.getActiveCount() > 0 && System.nanoTime() < deadline) {
					if (sleepInterruptibly(50L))
						return;
				}
			}
		} catch (Exception e) {
			logger.log(Level.WARNING, localizedMessage(e), e);
		}
	}

	private static void sleepQuietly(Duration d) {
		if (d == null || d.isZero() || d.isNegative())
			return;
		try {
			Thread.sleep(d.toMillis());
		} catch (@SuppressWarnings("unused") InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static boolean sleepInterruptibly(long millis) {
		try {
			Thread.sleep(millis);
			return false;
		} catch (@SuppressWarnings("unused") InterruptedException e) {
			Thread.currentThread().interrupt();
			return true;
		}
	}

	@Override /* Overridden from MicroserviceListener */
	public void onConfigChange(Microservice ms, ConfigEvents events) {
		// No-op: Intentional empty implementation - this component is purely lifecycle-driven.
	}

	/**
	 * Adds an arbitrary servlet to this Tomcat server.
	 *
	 * @param servlet The servlet instance.
	 * @param pathSpec The context path of the servlet.
	 * @return This object.
	 */
	public TomcatServerComponent addServlet(Servlet servlet, String pathSpec) {
		return addServlet(servlet, new String[]{normalizePathSpec(pathSpec)});
	}

	/**
	 * Adds an arbitrary servlet to this Tomcat server at one or more context paths.
	 *
	 * <p>
	 * The servlet is registered async-capable (Tomcat's default is off), so that
	 * {@link jakarta.servlet.http.HttpServletRequest#startAsync()} and asynchronous REST operations work, matching Jetty.
	 *
	 * @param servlet The servlet instance.
	 * @param pathSpecs The context paths of the servlet.
	 * @return This object.
	 */
	@SuppressWarnings({
		"deprecation" // Context.addServletMappingDecoded is deprecated in Tomcat 11 in favor of Wrapper.addMapping, which does not populate Context.findServletMappings() during embed startup.
	})
	public TomcatServerComponent addServlet(Servlet servlet, String...pathSpecs) {
		var context = getContext();
		var servletName = cn(servlet) + "#" + UUID.randomUUID();
		var wrapper = Tomcat.addServlet(context, servletName, servlet);
		wrapper.setAsyncSupported(true);
		for (var pathSpec : pathSpecs)
			context.addServletMappingDecoded(pathSpec, servletName);
		return this;
	}

	/**
	 * Adds a servlet filter to this Tomcat server at the specified URL pattern.
	 *
	 * @param filter The filter instance.
	 * @param urlPattern The URL pattern the filter applies to (e.g. {@code "/*"}, {@code "/api/*"}).
	 * @return This object.
	 */
	public TomcatServerComponent addFilter(jakarta.servlet.Filter filter, String urlPattern) {
		return addFilter(filter, new String[]{urlPattern});
	}

	/**
	 * Adds a servlet filter to this Tomcat server at one or more URL patterns.
	 *
	 * @param filter The filter instance.
	 * @param urlPatterns The URL patterns the filter applies to.
	 * @return This object.
	 */
	public TomcatServerComponent addFilter(jakarta.servlet.Filter filter, String...urlPatterns) {
		var context = getContext();
		var filterName = cn(filter) + "#" + UUID.randomUUID();
		var fd = new FilterDef();
		fd.setFilter(filter);
		fd.setFilterName(filterName);
		context.addFilterDef(fd);
		for (var pattern : urlPatterns) {
			var fm = new FilterMap();
			fm.setFilterName(filterName);
			fm.addURLPattern(pattern);
			fm.setDispatcher(DispatcherType.REQUEST.name());
			context.addFilterMap(fm);
		}
		return this;
	}

	/**
	 * Adds a servlet filter registration to this Tomcat server.
	 *
	 * <p>
	 * Maps the filter on every URL pattern and dispatcher type of the registration with one filter map, and sets exactly
	 * the requested dispatcher types.  Mapping order is call order, so call this outermost first.
	 *
	 * <p>
	 * Applications contribute a {@link ServletFilterRegistration} <c>@Bean</c> instead; {@link #onStart(Microservice)}
	 * applies the beans through this method in {@link ServletFilterRegistration#getOrder() order}.  Calling it directly
	 * is only possible once the server object exists (during startup) and before the server runs.
	 *
	 * @param registration The registration.  Cannot be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If the registration is <jk>null</jk>.
	 * @throws IllegalStateException If the server has already started.
	 */
	public TomcatServerComponent addFilter(ServletFilterRegistration registration) {
		if (registration == null)
			throw iaex("registration must not be null.");
		var context = getContext();
		var state = context.getState();
		if (state != LifecycleState.NEW && state != LifecycleState.INITIALIZED)
			throw isex("Filters must be added before the server starts.");
		var filter = registration.getFilter();
		var filterName = registration.getName().orElseGet(() -> cn(filter) + "#" + UUID.randomUUID());
		var fd = new FilterDef();
		fd.setFilter(filter);
		fd.setFilterName(filterName);
		fd.setAsyncSupported(String.valueOf(registration.isAsyncSupported()));
		context.addFilterDef(fd);
		var fm = new FilterMap();
		fm.setFilterName(filterName);
		for (var pattern : registration.getUrlPatterns())
			fm.addURLPattern(pattern);
		for (var type : registration.getDispatcherTypes())
			fm.setDispatcher(type.name());
		context.addFilterMap(fm);
		return this;
	}

	/**
	 * Adds a servlet filter to this Tomcat server on the given dispatcher types and URL patterns.
	 *
	 * <p>
	 * Shorthand for {@link #addFilter(ServletFilterRegistration)} with the default order and async support, and the same
	 * validation.  The overloads without dispatcher types keep their {@code REQUEST}-only behavior.
	 *
	 * @param filter The filter instance.  Cannot be <jk>null</jk>.
	 * @param dispatcherTypes The dispatcher types.  Cannot be empty.
	 * @param urlPatterns The URL patterns.  At least one is required; see {@link org.apache.juneau.microservice.ServletFilterRegistration.Builder#urlPatterns(String...) ServletFilterRegistration.Builder#urlPatterns(String...)}.
	 * @return This object.
	 * @throws IllegalArgumentException If an argument is invalid.
	 * @throws IllegalStateException If the server has already started.
	 */
	public TomcatServerComponent addFilter(jakarta.servlet.Filter filter, Set<DispatcherType> dispatcherTypes, String...urlPatterns) {
		if (dispatcherTypes == null)
			throw iaex("dispatcherTypes must not be null.");
		return addFilter(ServletFilterRegistration.create(filter).urlPatterns(urlPatterns).dispatcherTypes(dispatcherTypes.toArray(DispatcherType[]::new)).build());
	}

	/**
	 * Adds an attribute to the root servlet context of the Tomcat server.
	 *
	 * @param name The attribute name.
	 * @param value The attribute value.
	 * @return This object.
	 */
	public TomcatServerComponent addServletAttribute(String name, Object value) {
		getContext().getServletContext().setAttribute(name, value);
		return this;
	}

	/**
	 * Returns the context path that this server is using.
	 *
	 * @return The context path.
	 */
	public String getContextPath() {
		return getContext().getPath();
	}

	/**
	 * Returns the root {@link Context} of the Tomcat server, creating it if necessary.
	 *
	 * @return The root context.
	 */
	public Context getContext() {
		var context = (Context)getServer().getHost().findChild(ROOT_CONTEXT_PATH);
		if (context != null)
			return context;
		return getServer().addContext(ROOT_CONTEXT_PATH, ROOT_DOC_BASE);
	}

	/**
	 * Returns the hostname of this microservice.
	 *
	 * @return The hostname.
	 */
	public String getHostName() {
		String hostname = "localhost";
		try {
			hostname = InetAddress.getLocalHost().getHostName();
		} catch (UnknownHostException e) {
			// Cannot determine hostname, use default "localhost"
		}
		return hostname;
	}

	/**
	 * Returns the port that this server is listening on.
	 *
	 * @return The port.
	 */
	public int getPort() {
		return getServer().getConnector().getLocalPort();
	}

	/**
	 * Returns whether this server is using <js>"http"</js> or <js>"https"</js>.
	 *
	 * @return The protocol.
	 */
	public String getProtocol() {
		return getServer().getConnector().getSecure() ? "https" : "http";
	}

	/**
	 * Returns the underlying Tomcat server.
	 *
	 * @return The underlying Tomcat server.
	 * @throws NullPointerException If the server has not been created yet.
	 */
	public Tomcat getServer() {
		return Objects.requireNonNull(tomcat.get(), "Tomcat not found.  Microservice has not been started yet.");
	}

	/**
	 * Returns the URI where this server is listening.
	 *
	 * @return The URI.
	 */
	public URI getURI() {
		var cp = getContextPath();
		try {
			return new URI(getProtocol(), null, getHostName(), getPort(), ie(cp) ? null : cp, null, null);
		} catch (URISyntaxException e) {
			throw toRex(e);
		}
	}

	private static Tomcat createServer(TomcatServerFactory factory, File dir) {
		try {
			return factory.create(dir);
		} catch (Exception e) {
			throw toRex(e);
		}
	}

	private File resolveBaseDir(TomcatSettings settings) {
		var configured = settings.getBaseDir();
		if (ine(configured)) {
			ownsBaseDir.set(false);
			var f = new File(configured);
			baseDir.set(f);
			return f;
		}
		try {
			var f = createTempBaseDir().toFile();
			ownsBaseDir.set(true);
			baseDir.set(f);
			return f;
		} catch (IOException e) {
			throw toRex(e);
		}
	}

	@SuppressWarnings({
		"java:S5443" // Temp dir created via Files.createTempDirectory with owner-only (rwx------) POSIX perms; non-POSIX fallback relies on OS-default owner-restricted temp dirs.
	})
	private static Path createTempBaseDir() throws IOException {
		try {
			// Explicitly restrict to owner-only access (rwx------) on POSIX file systems.
			Set<PosixFilePermission> ownerOnly = EnumSet.of(
				PosixFilePermission.OWNER_READ,
				PosixFilePermission.OWNER_WRITE,
				PosixFilePermission.OWNER_EXECUTE);
			return Files.createTempDirectory("juneau-tomcat",
				PosixFilePermissions.asFileAttribute(ownerOnly));
		} catch (UnsupportedOperationException e) {
			// Non-POSIX filesystem (e.g. Windows) — fall back to default temp-dir creation.
			return Files.createTempDirectory("juneau-tomcat");
		}
	}

	private void cleanupBaseDir() {
		if (ownsBaseDir.get()) {
			var f = baseDir.getAndSet(null);
			if (nn(f))
				deleteFile(f);
		}
	}

	private void mountConfiguredServlet(String className, Map<String,String> mountedPaths) {
		try {
			var c = info(Class.forName(className));
			if (c.isAssignableTo(RestServlet.class)) {
				var rs = (RestServlet)c.newInstance();
				mountWithCollisionCheck(rs, rs.getPath(), "Tomcat/servlets[" + className + "]", mountedPaths);
			} else {
				throw rex("Invalid servlet specified in Tomcat/servlets.  Must be a subclass of RestServlet: %s", className);
			}
		} catch (ClassNotFoundException e) {
			throw toRex(e);
		}
	}

	private void mountMappedServlet(String pathKey, Object className, Map<String,String> mountedPaths) {
		try {
			var c = info(Class.forName(className.toString()));
			if (c.isAssignableTo(Servlet.class)) {
				var rs = (Servlet)c.newInstance();
				mountWithCollisionCheck(rs, pathKey, "Tomcat/servletMap[" + pathKey + "]", mountedPaths);
			} else {
				throw rex("Invalid servlet specified in Tomcat/servletMap.  Must be a subclass of Servlet: %s", cn(className));
			}
		} catch (ClassNotFoundException e) {
			throw toRex(e);
		}
	}

	private void mountWithCollisionCheck(Servlet servlet, String rawPath, String source, Map<String,String> mountedPaths) {
		var pathSpec = normalizePathSpec(rawPath);
		checkPathCollision(pathSpec, source, mountedPaths);
		addServlet(servlet, pathSpec);
	}

	private void checkPathCollision(String pathSpec, String source, Map<String,String> mountedPaths) {
		var prior = mountedPaths.get(pathSpec);
		if (nn(prior))
			throw rex("Servlet mount path collision: '%s' is already mounted by %s; refused by %s.", pathSpec, prior, source);
		mountedPaths.put(pathSpec, source);
	}
}
