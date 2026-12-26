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
package org.apache.juneau.rest.server.view.thymeleaf;

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;

import java.util.concurrent.atomic.AtomicReference;
import org.apache.juneau.commons.utils.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.processor.*;
import org.apache.juneau.rest.server.view.*;
import org.thymeleaf.*;
import org.thymeleaf.context.*;

/**
 * {@link ResponseProcessor} that detects {@link ThymeleafView}-typed return values and asks the
 * configured {@link TemplateEngine} to render them directly onto the response writer.
 *
 * <p>
 * Auto-registered by {@link ThymeleafMixin} via
 * {@link Rest#responseProcessors() @Rest(responseProcessors=...)}
 * &mdash; callers who add the mixin don't need to wire up this class explicitly. Callers who want
 * to handle {@code ThymeleafView} returns <i>without</i> adopting the mixin can add this class to
 * their own
 * {@link Rest#responseProcessors() responseProcessors} list.
 *
 * <h2 class='section'>Behavior:</h2>
 *
 * <ol class='spaced-list'>
 * 	<li>Inspect the response content. If the value is not a {@link ThymeleafView}, return
 * 		{@link ResponseProcessor#NEXT NEXT} so the rest of the chain runs.
 * 	<li>Read the active {@link ThymeleafMixin} from the {@code RestContext} bean store to
 * 		discover the {@link TemplateEngine} (lazy default if no engine bean is registered).
 * 	<li>Reject a template name whose last segment has an extension other than {@code .html}
 * 		(extensionless names and {@code .html} names are accepted).
 * 	<li>Build a Thymeleaf {@link Context} populated with the view's attribute map.
 * 	<li>Apply every entry from {@link ThymeleafView#getResponseHeaders()} via
 * 		{@link jakarta.servlet.http.HttpServletResponse#setHeader(String, String)
 * 		res.setHeader(...)}.
 * 	<li>Default {@code Content-Type} to {@code text/html;charset=UTF-8} if the caller did not set
 * 		one explicitly (Thymeleaf's HTML template mode emits HTML; an explicit caller header wins).
 * 	<li>Call {@code templateEngine.process(view.getTemplateName(), context, res.getWriter())} to
 * 		stream the rendered output.
 * 	<li>When no Thymeleaf engine is on the classpath, the {@code TemplateEngine}-typed import here
 * 		fails to load at first use and surfaces {@link #NO_ENGINE_DIAGNOSTIC} naming the missing
 * 		dependency.
 * </ol>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link ThymeleafMixin}
 * 	<li class='jc'>{@link ThymeleafView}
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/ResponseProcessors">Response Processors</a>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/ThymeleafViewSupport">Thymeleaf View Support</a>
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // The ".html" suffix is inlined at its few uses; a constant would not make them clearer.
	"resource" // Closeables here are framework-managed and not owned/closed by this class; not a real leak.
})
public class ThymeleafViewRenderer implements ViewRenderer {

	/** Default {@code Content-Type} applied when the view does not specify one explicitly. */
	public static final String DEFAULT_CONTENT_TYPE = "text/html;charset=UTF-8";

	/**
	 * Diagnostic message emitted when no Thymeleaf engine can be found on the classpath at
	 * render-time.
	 *
	 * <p>
	 * Public so tests and consumer apps can pattern-match against the message text without
	 * depending on internal string literals.
	 */
	public static final String NO_ENGINE_DIAGNOSTIC = """
		No Thymeleaf engine is available on the classpath. Add one of:
		  - org.springframework.boot:spring-boot-starter-thymeleaf  (Spring Boot autoconfig)
		  - org.thymeleaf:thymeleaf                                  (Juneau microservice / Jetty)
		Or register a custom @Bean TemplateEngine that picks up your preferred resolvers.
		See https://juneau.apache.org/docs/topics/ThymeleafViewSupport for the full matrix.""";

	// Lazily-created fallback used when no ThymeleafMixin bean is registered.  Cached (double-checked) so
	// the bridge-default TemplateEngine and resolver are built once instead of rebuilt per render.  Created
	// lazily (not eagerly) so a missing Thymeleaf engine still surfaces at render time as
	// NO_ENGINE_DIAGNOSTIC rather than during RestContext construction.
	private final AtomicReference<ThymeleafMixin> fallbackMixin = new AtomicReference<>();

	@Override /* Overridden from ResponseProcessor */
	public int process(RestOpSession opSession) throws IOException, BasicHttpException {
		var req = opSession.getRequest();
		var res = opSession.getResponse();

		var content = res.getContent(Object.class);
		if (! (content instanceof ThymeleafView content2))
			return NEXT;

		// Resolve the bridge resource (carries TemplateEngine + cached default). Fall back to a
		// cached ThymeleafMixin when the renderer is used standalone without the mixin.
		var bridge = req.getContext().getBeanStore()
			.getBean(ThymeleafMixin.class)
			.orElseGet(this::fallbackMixin);

		// Apply caller-supplied response headers first so a caller-provided Content-Type wins
		// over the bridge's default below.
		content2.getResponseHeaders().forEach(res::setHeader);
		if (! res.containsHeader("Content-Type"))
			res.setHeader("Content-Type", DEFAULT_CONTENT_TYPE);

		// Apply the same traversal gate the raw /thymeleaf/* mount uses so a typed-View template name
		// assembled from user input (e.g. ThymeleafView.of(userInput)) cannot escape the configured base
		// path via '../' segments.  Mirrors the JSP bridge's typed-View gate.
		String safeName;
		try {
			safeName = stripHtmlSuffix(gateTemplateName(bridge.getBasePath(), content2.getTemplateName()));
		} catch (IllegalArgumentException ex) {
			throw new InternalServerError(ex, "Thymeleaf template name escapes configured base path: '%s'", content2.getTemplateName());
		}

		requireAllowedExtension(content2.getTemplateName());

		try {
			var engine = bridge.resolveTemplateEngine(req);
			var ctx = newContext(req, content2);
			engine.process(safeName, ctx, res.getWriter());
			return FINISHED;
		} catch (LinkageError ex) {
			throw new InternalServerError(ex, NO_ENGINE_DIAGNOSTIC);
		} catch (IOException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new InternalServerError(ex, "Thymeleaf render failed for '%s'",
				content2.getTemplateName());
		}
	}

	/**
	 * Builds a fresh Thymeleaf {@link Context} for the current request, populated with every
	 * entry from {@link ThymeleafView#getAttributes()}.
	 *
	 * <p>
	 * The {@code Context} inherits the request's {@link java.util.Locale Locale} so Thymeleaf's
	 * i18n machinery (`#messages`, `MessageSource`) picks it up automatically.
	 *
	 * @param req The current REST request.
	 * @param view The view being rendered.
	 * @return A new {@link Context} carrying the view's attributes.
	 */
	static Context newContext(RestRequest req, ThymeleafView view) {
		var ctx = new Context(req.getLocale());
		view.getAttributes().forEach(ctx::setVariable);
		return ctx;
	}

	// Rejects a typed-View template name whose last segment carries an extension other than .html.  The engine's
	// resolver appends ".html", so a name is either extensionless or already ends in ".html"; this is the
	// counterpart of the FreeMarker renderer's allowed-extension check.
	static void requireAllowedExtension(String templateName) {
		var name = ein(templateName);
		var lastSegment = name.substring(name.lastIndexOf('/') + 1);
		if (lastSegment.indexOf('.') >= 0 && ! ViewTemplateNames.hasAllowedExtension(lastSegment, ".html"))
			throw new InternalServerError("Thymeleaf template name does not have an allowed extension: '%s'", templateName);
	}

	// The engine resolver re-adds the ".html" suffix, so a name that already ends in it (any case) has it removed
	// before rendering; mirrors ThymeleafDispatcher.render.
	static String stripHtmlSuffix(String name) {
		return endsWithIgnoreCase(name, ".html") ? name.substring(0, name.length() - ".html".length()) : name;
	}

	// Rejects '../'-style traversal in a typed-View template name using the same virtual-path gate the raw
	// mount applies, returning the engine-relative template name.  Delegates to the shared
	// FileUtils.resolveVirtualPathSafely + ThymeleafDispatcher.stripBasePath used by the raw render path.
	static String gateTemplateName(String basePath, String templateName) {
		ViewTemplateNames.requirePlainName(templateName);
		var resolved = FileUtils.resolveVirtualPathSafely(basePath, templateName);
		return ThymeleafDispatcher.stripBasePath(basePath, resolved);
	}

	// Returns the cached fallback mixin, creating it once (double-checked) on first standalone render.
	private ThymeleafMixin fallbackMixin() {
		var local = fallbackMixin.get();
		if (local == null) {
			synchronized (this) {
				local = fallbackMixin.get();
				if (local == null) {
					local = new ThymeleafMixin();
					fallbackMixin.set(local);
				}
			}
		}
		return local;
	}
}
