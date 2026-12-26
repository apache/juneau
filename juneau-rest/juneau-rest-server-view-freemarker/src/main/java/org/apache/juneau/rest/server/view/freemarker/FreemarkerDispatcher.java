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
package org.apache.juneau.rest.server.view.freemarker;

import static org.apache.juneau.commons.utils.FileUtils.resolveVirtualPathSafely;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.http.response.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.view.*;

import freemarker.core.*;
import freemarker.template.*;

/**
 * Flavor-neutral worker bean carrying the FreeMarker raw-template-dispatch logic shared by the
 * {@link FreemarkerMixin} mixin, the {@link FreemarkerServlet} servlet, and the
 * {@link FreemarkerResource} child flavors.
 *
 * <p>
 * This is the <i>flavor-neutral worker</i> for the FreeMarker capability: it is <b>not</b> one
 * of the three {@code @Rest} flavor classes &mdash; it is a plain bean that implements
 * {@link RawTemplateDispatcher} and holds the capability state ({@code basePath} /
 * {@code templateSuffix} / {@code cacheTemplates} / lazy default configuration) plus the raw-serve
 * and configuration-resolution logic. Each flavor independently holds an instance of this worker and
 * delegates to it, so no flavor is another flavor's worker.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link FreemarkerMixin}
 * 	<li class='jc'>{@link FreemarkerServlet}
 * 	<li class='jc'>{@link FreemarkerResource}
 * 	<li class='jic'>{@link RawTemplateDispatcher}
 * </ul>
 */
@SuppressWarnings({
	"resource" // Closeables here are framework-managed and not owned/closed by this class; not a real leak.
})
public class FreemarkerDispatcher implements RawTemplateDispatcher {

	/** Default base path applied when no {@link Builder#basePath(String)} call has been made. */
	@SuppressWarnings({
		"java:S1075" // Default for the configurable basePath setting, not a hardcoded location.
	})
	public static final String DEFAULT_BASE_PATH = "/templates/";

	/** Default template suffix &mdash; empty (literal template names, no implicit suffix). */
	public static final String DEFAULT_TEMPLATE_SUFFIX = "";

	/** Default template-cache flag &mdash; {@code true} (production-safe). */
	public static final boolean DEFAULT_CACHE_TEMPLATES = true;

	/**
	 * Default field-exposure flag &mdash; {@code true} (public-field DTOs render out of the box).
	 *
	 * <p>
	 * When {@code true}, the {@code public} fields of the objects placed in a view's attribute map are readable from
	 * templates in addition to their getters, so any public field of a model object is visible to the template author.
	 * Pass only view-model objects that are meant to be rendered, or set this to {@code false} through the builder's
	 * {@code exposeFields(false)} so templates see getters only.
	 */
	public static final boolean DEFAULT_EXPOSE_FIELDS = true;

	private final String basePath;
	private final String templateSuffix;
	private final boolean cacheTemplates;
	private final boolean exposeFields;
	private final ObjectWrapper objectWrapper;

	// Lazy bridge-default configuration. Built on first call to resolveConfiguration(...) when
	// no Configuration bean is registered in the request's BeanStore. Held in an AtomicReference so the
	// double-checked-locking idiom is safe under concurrent first-request load.
	private final AtomicReference<Configuration> defaultConfiguration = new AtomicReference<>();

	// Last user-supplied configuration that hardened(...) has applied its restrictions to.
	private final AtomicReference<Configuration> hardenedConfiguration = new AtomicReference<>();

	/**
	 * Creates a new builder.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Builder constructor.
	 *
	 * @param builder The builder. Must not be {@code null}.
	 */
	protected FreemarkerDispatcher(Builder builder) {
		basePath = builder.basePath;
		templateSuffix = builder.templateSuffix;
		cacheTemplates = builder.cacheTemplates;
		exposeFields = builder.exposeFields;
		objectWrapper = builder.objectWrapper;
	}

	/**
	 * Returns the base path under which template resources are resolved.
	 *
	 * @return The base path. Never {@code null}.
	 */
	public String getBasePath() {
		return basePath;
	}

	/**
	 * Returns the configured template-name suffix.
	 *
	 * @return The template suffix. Never {@code null}.
	 */
	public String getTemplateSuffix() {
		return templateSuffix;
	}

	/**
	 * Returns the template-cache flag.
	 *
	 * @return The cache flag.
	 */
	public boolean isCacheTemplates() {
		return cacheTemplates;
	}

	/**
	 * Returns the field-exposure flag applied to the bridge-default object wrapper.
	 *
	 * @return The field-exposure flag. Ignored once {@link #getObjectWrapper()} returns non-{@code null}.
	 */
	public boolean isExposeFields() {
		return exposeFields;
	}

	/**
	 * Returns the user-supplied {@link ObjectWrapper} override, if any.
	 *
	 * @return The object wrapper override, or {@code null} if the bridge builds its own default
	 * 	(a {@link DefaultObjectWrapper} configured per {@link #isExposeFields() isExposeFields()}).
	 */
	public ObjectWrapper getObjectWrapper() {
		return objectWrapper;
	}

	/**
	 * Appends {@link #getTemplateSuffix()} to {@code name} if not already present (idempotent).
	 *
	 * @param name The template name. Must not be {@code null}.
	 * @return The template name with the configured suffix appended (if applicable).
	 */
	public String applyTemplateSuffix(String name) {
		if (isEmpty(templateSuffix))
			return name;
		if (name.endsWith(templateSuffix))
			return name;
		return name + templateSuffix;
	}

	/**
	 * Resolves the active {@link Configuration}.
	 *
	 * <p>
	 * Lookup order:
	 * <ol class='spaced-list'>
	 * 	<li>{@code req.getContext().getBeanStore().getBean(Configuration.class)} &mdash; any
	 * 		user-supplied bean (Spring {@code @Bean} including Spring Boot autoconfig, microservice
	 * 		{@code BasicBeanStore.put}, etc.). A registered configuration has its new-builtin class resolver set to
	 * 		allow nothing and the {@code ?api} built-in disabled, applied in place; configuring a
	 * 		{@code TemplateClassResolver} after registration is not supported. An application that needs
	 * 		{@code ?new} must supply its own dispatcher.
	 * 	<li>Lazy bridge default &mdash; constructed on first call when no configuration bean is
	 * 		registered. Anchored on a classpath resource root derived from
	 * 		{@link #getBasePath() basePath}, with {@code IncompatibleImprovements} pinned to the
	 * 		bridge-tested minor version.
	 * </ol>
	 *
	 * @param req The current REST request.
	 * @return The active FreeMarker configuration. Never {@code null}.
	 */
	public Configuration resolveConfiguration(RestRequest req) {
		var bean = req.getContext().getBeanStore().getBean(Configuration.class);
		if (bean.isPresent())
			return hardened(bean.get());
		var local = defaultConfiguration.get();
		if (local == null) {
			synchronized (this) {
				local = defaultConfiguration.get();
				if (local == null) {
					local = buildDefaultConfiguration();
					defaultConfiguration.set(local);
				}
			}
		}
		return local;
	}

	// Applies the built-in class resolver and API built-in restrictions to a user-supplied configuration (once per instance).
	private Configuration hardened(Configuration cfg) {
		if (hardenedConfiguration.get() != cfg) {
			synchronized (this) {
				cfg.setNewBuiltinClassResolver(TemplateClassResolver.ALLOWS_NOTHING_RESOLVER);
				cfg.setAPIBuiltinEnabled(false);
				hardenedConfiguration.set(cfg);
			}
		}
		return cfg;
	}

	/**
	 * Constructs the bridge-default {@link Configuration}.
	 *
	 * <p>
	 * Anchored on a classpath resource root derived from {@link #getBasePath() basePath} (leading +
	 * trailing slashes trimmed). The default
	 * pins {@code IncompatibleImprovements} to {@link Configuration#VERSION_2_3_34} so behavior is
	 * stable across consumer upgrades of {@code org.freemarker:freemarker}; sets
	 * {@code DefaultEncoding} to {@code UTF-8} and {@code OutputFormat} to
	 * {@link HTMLOutputFormat#INSTANCE} so HTML escaping is the natural target; applies
	 * {@code TemplateUpdateDelayMilliseconds} per the configured
	 * {@link #isCacheTemplates() cacheTemplates} flag; and sets an {@code ObjectWrapper} &mdash;
	 * either the user-supplied {@link #getObjectWrapper() objectWrapper} override, or (by default)
	 * a {@link DefaultObjectWrapper} built with {@code exposeFields} set to
	 * {@link #isExposeFields() isExposeFields()}. Field exposure defaults to {@code true} (unlike
	 * FreeMarker's own version-default wrapper, which is getter-only): Juneau's own marshalling is
	 * comfortable with public-field beans elsewhere, so a view-model DTO written with public fields
	 * and no getters renders its field values here too, instead of silently resolving to
	 * {@code null}/missing.
	 *
	 * <p>
	 * Template exceptions are not logged by FreeMarker ({@code LogTemplateExceptions} is {@code false}):
	 * every caller rethrows them as an {@code InternalServerError} carrying the cause, so logging them
	 * as well would only duplicate the stack trace.
	 *
	 * <p>
	 * Subclasses may override to plug in custom loaders / encodings / output formats without
	 * registering a separate {@code @Bean Configuration}.
	 *
	 * @return A new {@link Configuration} instance.
	 */
	protected Configuration buildDefaultConfiguration() {
		var cfg = new Configuration(Configuration.VERSION_2_3_34);
		cfg.setClassLoaderForTemplateLoading(FreemarkerDispatcher.class.getClassLoader(), toResourceRoot(basePath));
		cfg.setDefaultEncoding("UTF-8");
		cfg.setLogTemplateExceptions(false);
		cfg.setOutputFormat(HTMLOutputFormat.INSTANCE);
		cfg.setTemplateUpdateDelayMilliseconds(cacheTemplates ? Long.MAX_VALUE : 0L);
		cfg.setNewBuiltinClassResolver(TemplateClassResolver.ALLOWS_NOTHING_RESOLVER);
		cfg.setAPIBuiltinEnabled(false);
		cfg.setObjectWrapper(objectWrapper != null ? objectWrapper : buildDefaultObjectWrapper());
		return cfg;
	}

	/**
	 * Builds the bridge-default {@link ObjectWrapper} &mdash; a {@link DefaultObjectWrapper} with
	 * {@code exposeFields} set per {@link #isExposeFields() isExposeFields()}. Only called when no
	 * {@link #getObjectWrapper() objectWrapper} override has been supplied.
	 *
	 * @return A new {@link DefaultObjectWrapper} instance.
	 */
	private ObjectWrapper buildDefaultObjectWrapper() {
		var b = new DefaultObjectWrapperBuilder(Configuration.VERSION_2_3_34);
		b.setExposeFields(exposeFields);
		return b.build();
	}

	/**
	 * Translates a virtual base path (e.g. {@code "/templates/"}) into a FreeMarker
	 * {@code ClassLoaderTemplateLoader} resource root (e.g. {@code "/templates"}).
	 *
	 * <p>
	 * FreeMarker's
	 * {@link Configuration#setClassLoaderForTemplateLoading(ClassLoader, String)
	 * setClassLoaderForTemplateLoading(ClassLoader, String basePackagePath)} expects a
	 * classpath-relative root with a leading {@code "/"}. We trim any trailing slash and ensure a
	 * single leading slash; a {@code null} / blank / {@code "/"} base yields {@code "/"} (root of
	 * classpath).
	 *
	 * @param base The virtual base path.
	 * @return The FreeMarker classloader resource root (never {@code null}; always starts with
	 * 	{@code "/"}).
	 */
	static String toResourceRoot(String base) {
		if (isBlank(base))
			return "/";
		var s = base;
		while (s.endsWith("/") && s.length() > 1)
			s = s.substring(0, s.length() - 1);
		if (! s.startsWith("/"))
			s = "/" + s;
		return s;
	}

	/**
	 * Renders a raw template through the FreeMarker engine onto the response.
	 *
	 * @param path The trailing path segment after the mount prefix (the template name relative to
	 * 	the configured {@link #getBasePath() base path}; configured suffix appended if missing).
	 * @param req The current REST request.
	 * @param res The current REST response.
	 * @throws IOException If the underlying response writer fails.
	 * @throws BasicHttpException On boundary violation (403), missing engine (500), or render
	 * 	failure (500).
	 */
	@Override /* RawTemplateDispatcher */
	public void render(String path, RestRequest req, RestResponse res)
			throws IOException, BasicHttpException {

		var template = (path == null) ? "" : path;

		// resolveVirtualPathSafely validates that the resolved virtual path stays inside the
		// configured basePath. The traversal check operates on basePath + template so a template
		// name like "../../etc/passwd" or "a/b/../../../secret" is rejected before reaching the
		// engine. We re-derive the configuration-relative template name from the safe result by
		// stripping the (already-normalized) basePath prefix.
		String safeTemplate;
		try {
			var resolved = resolveVirtualPathSafely(basePath, template);
			safeTemplate = stripBasePath(basePath, resolved);
		} catch (IllegalArgumentException ex) {
			throw new Forbidden("Path escapes configured base path.");
		}

		// Apply suffix idempotently so /freemarker/about resolves to about.ftlh (when
		// templateSuffix is configured), while /freemarker/about.ftlh stays as-is.
		safeTemplate = applyTemplateSuffix(safeTemplate);

		// Only template-extension names are served, and names carrying a scheme or backslash never are.
		if (! ViewTemplateNames.isPlainName(safeTemplate) || ! ViewTemplateNames.hasAllowedExtension(safeTemplate, ".ftlh", ".ftl"))
			throw new NotFound("Template not found.");

		try {
			var cfg = resolveConfiguration(req);
			if (! res.containsHeader("Content-Type"))
				res.setHeader("Content-Type", FreemarkerViewRenderer.DEFAULT_CONTENT_TYPE);
			var tpl = cfg.getTemplate(safeTemplate);
			tpl.process(Map.of(), res.getWriter());
			res.getWriter().flush();
		} catch (LinkageError ex) {
			throw new InternalServerError(ex, FreemarkerViewRenderer.NO_ENGINE_DIAGNOSTIC);
		} catch (IOException | BasicHttpException ex) {
			throw ex;
		} catch (TemplateException | RuntimeException ex) {
			throw new InternalServerError(ex, "FreeMarker render failed for '%s'", safeTemplate);
		}
	}

	/**
	 * Strips the normalized {@code basePath} prefix from a {@code resolveVirtualPathSafely}
	 * result so the leftover string is configuration-relative (the bridge's default configuration
	 * re-adds the configured resource-root prefix via its template loader).
	 *
	 * <p>
	 * Normalization mirrors {@code FileUtils.resolveVirtualPathSafely}: a {@code null} / empty
	 * base normalizes to {@code "/"}; otherwise the base is guaranteed to start with {@code "/"}
	 * and end with {@code "/"} once the helper has normalized it.
	 *
	 * @param base The configured base path (typically {@code "/templates/"}).
	 * @param resolved The output of {@code resolveVirtualPathSafely} (always starts with the
	 * 	normalized base).
	 * @return The configuration-relative template name (e.g. {@code "hello.ftlh"} for base
	 * 	{@code "/templates/"} and resolved {@code "/templates/hello.ftlh"}).
	 */
	static String stripBasePath(String base, String resolved) {
		var bp = isEmpty(base) ? "/" : base;
		if (! bp.endsWith("/"))
			bp = bp + "/";
		if (! bp.startsWith("/"))
			bp = "/" + bp;
		if (resolved.startsWith(bp))
			return resolved.substring(bp.length());
		throw iaex("Resolved path '%s' does not start with base '%s'", resolved, bp);
	}

	/**
	 * Builder for {@link FreemarkerDispatcher}.
	 */
	public static class Builder {

		String basePath = DEFAULT_BASE_PATH;
		String templateSuffix = DEFAULT_TEMPLATE_SUFFIX;
		boolean cacheTemplates = DEFAULT_CACHE_TEMPLATES;
		boolean exposeFields = DEFAULT_EXPOSE_FIELDS;
		ObjectWrapper objectWrapper;

		/** Constructor &mdash; package access for {@link FreemarkerDispatcher#create()}. */
		protected Builder() {}

		/**
		 * Sets the classpath base path under which template resources are resolved.
		 *
		 * @param value The base path. {@code null} or blank values reset to the default
		 * 	{@link FreemarkerDispatcher#DEFAULT_BASE_PATH}.
		 * @return This object.
		 */
		public Builder basePath(String value) {
			basePath = isBlank(value) ? DEFAULT_BASE_PATH : value;
			return this;
		}

		/**
		 * Sets the suffix to append to template names that don't already end with it
		 * (idempotent).
		 *
		 * @param value The new suffix. {@code null} resets to
		 * 	{@link FreemarkerDispatcher#DEFAULT_TEMPLATE_SUFFIX}.
		 * @return This object.
		 */
		public Builder templateSuffix(String value) {
			templateSuffix = (value == null) ? DEFAULT_TEMPLATE_SUFFIX : value;
			return this;
		}

		/**
		 * Sets the template-cache flag for the bridge-default configuration.
		 *
		 * @param value The cache flag.
		 * @return This object.
		 */
		public Builder cacheTemplates(boolean value) {
			cacheTemplates = value;
			return this;
		}

		/**
		 * Sets whether the bridge-default {@code ObjectWrapper} exposes public fields (not just
		 * JavaBean getters) to templates.
		 *
		 * <p>
		 * Defaults to {@link FreemarkerDispatcher#DEFAULT_EXPOSE_FIELDS true} so simple view-model
		 * DTOs written with public fields and no getters render their field values instead of
		 * silently resolving to {@code null}/missing. Has no effect once {@link #objectWrapper}
		 * has been called with a non-{@code null} value &mdash; the explicit wrapper always wins.
		 *
		 * @param value The field-exposure flag.
		 * @return This object.
		 */
		public Builder exposeFields(boolean value) {
			exposeFields = value;
			return this;
		}

		/**
		 * Sets a fully custom {@code ObjectWrapper} for the bridge-default configuration,
		 * overriding {@link #exposeFields(boolean)} entirely.
		 *
		 * <p>
		 * Escape hatch for consumers who need full control (e.g. a {@code BeansWrapper} with
		 * custom method/property exposure, or a third-party wrapper) without hand-rolling and
		 * registering a whole replacement {@code Configuration} bean.
		 *
		 * @param value The object wrapper. {@code null} reverts to the bridge-built
		 * 	{@link DefaultObjectWrapper} (per {@link #exposeFields(boolean)}).
		 * @return This object.
		 */
		public Builder objectWrapper(ObjectWrapper value) {
			objectWrapper = value;
			return this;
		}

		/**
		 * Reads the current base path setting (test/inspection helper).
		 *
		 * @return The base path. Never {@code null}.
		 */
		public String getBasePath() {
			return basePath;
		}

		/**
		 * Reads the current template-suffix setting (test/inspection helper).
		 *
		 * @return The template suffix. Never {@code null}.
		 */
		public String getTemplateSuffix() {
			return templateSuffix;
		}

		/**
		 * Reads the current cache-templates setting (test/inspection helper).
		 *
		 * @return The cache flag.
		 */
		public boolean isCacheTemplates() {
			return cacheTemplates;
		}

		/**
		 * Reads the current field-exposure setting (test/inspection helper).
		 *
		 * @return The field-exposure flag.
		 */
		public boolean isExposeFields() {
			return exposeFields;
		}

		/**
		 * Reads the current object-wrapper override (test/inspection helper).
		 *
		 * @return The object wrapper override, or {@code null} if none has been set.
		 */
		public ObjectWrapper getObjectWrapper() {
			return objectWrapper;
		}

		/**
		 * Builds the {@link FreemarkerDispatcher}.
		 *
		 * @return A new {@link FreemarkerDispatcher} instance.
		 */
		public FreemarkerDispatcher build() {
			if (basePath == null)
				throw iaex("basePath must not be null");
			return new FreemarkerDispatcher(this);
		}
	}
}
