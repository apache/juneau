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

import java.util.function.*;

import org.apache.juneau.commons.inject.*;
import org.apache.juneau.marshall.encoders.*;
import org.apache.juneau.marshall.httppart.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.serializer.*;
import org.apache.juneau.rest.server.arg.*;
import org.apache.juneau.rest.server.auth.*;
import org.apache.juneau.rest.server.converter.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.openapi.*;
import org.apache.juneau.rest.server.processor.*;
import org.apache.juneau.rest.server.staticfile.*;
import org.apache.juneau.rest.server.swagger.*;

/**
 * Public, fluent, self-typed configuration surface for programmatically configuring a {@code @Rest} resource,
 * child resource, or mixin instead of (or in addition to) the {@link Rest @Rest} annotation.
 *
 * <p>
 * This is the user-facing builder surface introduced for programmatic resource/mixin configuration (e.g.
 * instantiating a configured resource bean in a Spring {@code @Bean} method).  Builder-supplied values take
 * <b>precedence</b> over {@link Rest @Rest} annotation values &mdash; they slot in as the highest-priority
 * (rung&nbsp;1) contributor of the runtime-override resolution chain documented on
 * {@link RestContext#getPaths()}, generalized to every {@code @Rest} member.
 *
 * <p class='bjava'>
 * 	<jc>// Configure a resource programmatically; builder values win over the class's @Rest annotation.</jc>
 * 	MyRest <jv>r</jv> = MyRest.<jsm>builder</jsm>().path(<js>"/foo"</js>).allowedHeaderParams(<js>"foo"</js>).build();
 * </p>
 *
 * <h2 class='section'>Self type (CRTP):</h2>
 *
 * <p>
 * The {@code SELF} type parameter is the concrete builder type, so every fluent setter returns the most-derived
 * builder type and bespoke setters added by a builder subclass chain with true covariant returns.  This mirrors
 * the project-wide {@code SELF}/{@code self()} self-type convention.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link AbstractRestBuilder}
 * 	<li class='jc'>{@link org.apache.juneau.rest.server.servlet.RestServlet.Builder}
 * 	<li class='jc'>{@link org.apache.juneau.rest.server.servlet.RestResource.Builder}
 * 	<li class='jc'>{@link org.apache.juneau.rest.server.servlet.RestMixin.Builder}
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/RestAnnotatedClasses">@Rest-Annotated Class</a>
 * </ul>
 *
 * @param <SELF> The concrete builder type (self type).
 */
@SuppressWarnings({
	"java:S119", // 'SELF' (CRTP self-type) is intentional and clearer than a single-letter name.
	"unchecked" // Generic varargs parameter; no heap pollution from this declaration.
})
public interface RestBuilder<SELF extends RestBuilder<SELF>> {

	//-----------------------------------------------------------------------------------------------------------------
	// Identity & mounting
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#path() path} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF path(String value);

	/**
	 * Specifies the {@link Rest#paths() top-level mount paths} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF paths(String... value);

	/**
	 * Specifies the {@link Rest#children() child resources} for this resource.
	 *
	 * <p>
	 * Appends on every call. The entries mount after the children declared through the {@code @Rest} chain, in call order.
	 * A class listed twice is a duplicate-path error.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF children(Class<?>... value);

	/**
	 * Adds children in call order.
	 *
	 * <p>
	 * A {@link Class} element is a class child (constructed through the bean store); any other element is a prebuilt
	 * instance. Like {@link #children(Class[])}, these entries are appended on every call and share one ordered
	 * list that mounts after the children declared through the {@code @Rest} chain.
	 *
	 * @param value The children.
	 * @return This object.
	 */
	SELF children(Object... value);

	/**
	 * Adds children from an iterable, in iteration order, with the same semantics as {@link #children(Object[])}.
	 *
	 * @param value The children. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	SELF children(Iterable<?> value);

	/**
	 * Adds one child (a {@link Class} or an instance).
	 *
	 * @param value The child.
	 * @return This object.
	 */
	SELF child(Object value);

	/**
	 * Adds one child mounted at an explicit path, overriding any {@code @Rest(path)} on the child.
	 *
	 * @param path The mount path.
	 * @param value The child (a {@link Class} or an instance).
	 * @return This object.
	 */
	SELF child(String path, Object value);

	/**
	 * Specifies the {@link Rest#mixins() mixins} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF mixins(Class<?>... value);

	/**
	 * Specifies the {@link Rest#mixinDefs() mixinDefs} (rich, host-overriding mixin definitions) for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF mixinDefs(Mixin... value);

	/**
	 * Attaches a mixin class together with per-mixin configuration.
	 *
	 * <p>
	 * Values set on the supplied {@link MixinBuilder} apply to that mixin's endpoints only.  They take precedence over
	 * the mixin class's own {@link Rest @Rest} annotation and are not merged into the host.
	 * {@code path}/{@code paths} re-mount the mixin and {@code mergeIntoHost} behaves as on {@link Mixin @Mixin}.
	 * Configuring {@code child}, {@code children} or {@code beanStore} on a mixin fails when the host context is built.
	 *
	 * <p>
	 * Configuring the same class twice, or by builder and by {@link Rest#mixinDefs() mixinDefs}, fails at build time.
	 *
	 * @param <M> The mixin type.
	 * @param type The mixin class.  Must not be <jk>null</jk>.
	 * @param config Callback that configures the mixin.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	<M> SELF mixin(Class<M> type, Consumer<MixinBuilder<M>> config);

	/**
	 * Attaches a mixin class together with a prepared per-mixin configuration.
	 *
	 * <p>
	 * Same as {@link #mixin(Class, Consumer)} with a pre-built {@link MixinBuilder}.
	 *
	 * @param <M> The mixin type.
	 * @param type The mixin class.  Must not be <jk>null</jk>.
	 * @param config The configuration, created for the same class.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	<M> SELF mixin(Class<M> type, MixinBuilder<M> config);

	/**
	 * Specifies the {@link Rest#uriAuthority() uriAuthority} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF uriAuthority(String value);

	/**
	 * Specifies the {@link Rest#uriContext() uriContext} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF uriContext(String value);

	/**
	 * Specifies the {@link Rest#uriRelativity() uriRelativity} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF uriRelativity(String value);

	/**
	 * Specifies the {@link Rest#uriResolution() uriResolution} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF uriResolution(String value);

	//-----------------------------------------------------------------------------------------------------------------
	// Marshalling
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#serializers() serializers} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF serializers(Class<? extends Serializer>... value);

	/**
	 * Adds serializer instances, registered after any serializer classes at the same level.
	 *
	 * <p>
	 * A no-argument or <jk>null</jk> call is ambiguous between this and {@link #serializers(Class[])}; pass a typed
	 * empty array if one is needed.
	 *
	 * @param value The serializers.
	 * @return This object.
	 */
	SELF serializers(Serializer... value);

	/**
	 * Specifies the {@link Rest#parsers() parsers} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF parsers(Class<?>... value);

	/**
	 * Adds parser instances, registered after any parser classes at the same level.
	 *
	 * <p>
	 * A no-argument or <jk>null</jk> call is ambiguous between this and {@link #parsers(Class[])}; pass a typed empty
	 * array if one is needed.
	 *
	 * @param value The parsers.
	 * @return This object.
	 */
	SELF parsers(Parser... value);

	/**
	 * Specifies the {@link Rest#encoders() encoders} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF encoders(Class<? extends Encoder>... value);

	/**
	 * Adds encoder instances, registered after any encoder classes at the same level.
	 *
	 * <p>
	 * A no-argument or <jk>null</jk> call is ambiguous between this and {@link #encoders(Class[])}; pass a typed empty
	 * array if one is needed.
	 *
	 * @param value The encoders.
	 * @return This object.
	 */
	SELF encoders(Encoder... value);

	/**
	 * Specifies the {@link Rest#partSerializer() partSerializer} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF partSerializer(Class<? extends HttpPartSerializer> value);

	/**
	 * Specifies the {@link Rest#partParser() partParser} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF partParser(Class<? extends HttpPartParser> value);

	/**
	 * Specifies the {@link Rest#consumes() consumes} media types for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF consumes(String... value);

	/**
	 * Specifies the {@link Rest#produces() produces} media types for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF produces(String... value);

	/**
	 * Specifies the {@link Rest#responseProcessors() responseProcessors} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF responseProcessors(Class<? extends ResponseProcessor>... value);

	/**
	 * Specifies the {@link Rest#allowedSerializerOptions() allowedSerializerOptions} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedSerializerOptions(String... value);

	/**
	 * Specifies the {@link Rest#allowedParserOptions() allowedParserOptions} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedParserOptions(String... value);

	//-----------------------------------------------------------------------------------------------------------------
	// Request behavior / params
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#allowedHeaderParams() allowedHeaderParams} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedHeaderParams(String value);

	/**
	 * Specifies the {@link Rest#allowedMethodHeaders() allowedMethodHeaders} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedMethodHeaders(String value);

	/**
	 * Specifies the {@link Rest#allowedResponseHeaders() allowedResponseHeaders} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedResponseHeaders(String value);

	/**
	 * Specifies the {@link Rest#allowCrossSite() allowCrossSite} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowCrossSite(String value);

	/**
	 * Specifies the {@link Rest#allowedOrigins() allowedOrigins} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedOrigins(String value);

	/**
	 * Specifies the {@link Rest#trustForwardedHeaders() trustForwardedHeaders} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF trustForwardedHeaders(String value);

	/**
	 * Specifies the {@link Rest#management() management} level for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF management(String value);

	/**
	 * Specifies the {@link Rest#managementRoles() managementRoles} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF managementRoles(String... value);

	/**
	 * Specifies the {@link Rest#allowedMethodParams() allowedMethodParams} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowedMethodParams(String value);

	/**
	 * Specifies the {@link Rest#clientVersionHeader() clientVersionHeader} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF clientVersionHeader(String value);

	/**
	 * Specifies the {@link Rest#defaultAccept() defaultAccept} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultAccept(String value);

	/**
	 * Specifies the {@link Rest#defaultContentType() defaultContentType} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultContentType(String value);

	/**
	 * Specifies the {@link Rest#defaultCharset() defaultCharset} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultCharset(String value);

	/**
	 * Specifies the {@link Rest#defaultRequestAttributes() defaultRequestAttributes} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultRequestAttributes(String... value);

	/**
	 * Specifies the {@link Rest#defaultRequestHeaders() defaultRequestHeaders} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultRequestHeaders(String... value);

	/**
	 * Specifies the {@link Rest#defaultResponseHeaders() defaultResponseHeaders} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF defaultResponseHeaders(String... value);

	/**
	 * Specifies the {@link Rest#allowContentParam() allowContentParam} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF allowContentParam(String value);

	/**
	 * Specifies the {@link Rest#maxInput() maxInput} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF maxInput(String value);

	/**
	 * Specifies the {@link Rest#restOpArgs() restOpArgs} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF restOpArgs(Class<? extends RestOpArg>... value);

	//-----------------------------------------------------------------------------------------------------------------
	// Security
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#guards() guards} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF guards(Class<? extends RestGuard>... value);

	/**
	 * Adds guard instances, applied after any guard classes at the same level.
	 *
	 * <p>
	 * A no-argument or <jk>null</jk> call is ambiguous between this and {@link #guards(Class[])}; pass a typed empty
	 * array (for example <code><jk>new</jk> RestGuard[0]</code>) if one is needed.
	 *
	 * <p>
	 * Instances follow the same inheritance as guard classes: a host's instances also protect its mixins' operations
	 * unless the mixin declares {@code noInherit}, and regular child resources never inherit them.  They are ignored
	 * when the resource supplies a {@code RestGuardList} bean, which replaces the whole list.
	 *
	 * @param value The guards.
	 * @return This object.
	 */
	SELF guards(RestGuard... value);

	/**
	 * Specifies the {@link Rest#roleGuard() roleGuard} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF roleGuard(String value);

	/**
	 * Specifies the {@link Rest#rolesDeclared() rolesDeclared} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF rolesDeclared(String value);

	/**
	 * Specifies the {@link Rest#converters() converters} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF converters(Class<? extends RestConverter>... value);

	/**
	 * Adds converter instances, applied after any converter classes at the same level.
	 *
	 * <p>
	 * A no-argument or <jk>null</jk> call is ambiguous between this and {@link #converters(Class[])}; pass a typed
	 * empty array if one is needed.  Instances follow the same inheritance as converter classes.
	 *
	 * @param value The converters.
	 * @return This object.
	 */
	SELF converters(RestConverter... value);

	//-----------------------------------------------------------------------------------------------------------------
	// Lifecycle / perf
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#eagerInit() eagerInit} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF eagerInit(String value);

	/**
	 * Specifies the {@link Rest#lazyChildren() lazyChildren} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF lazyChildren(String value);

	/**
	 * Specifies the {@link Rest#virtualThreads() virtualThreads} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF virtualThreads(String value);

	/**
	 * Specifies the {@link Rest#asyncTimeoutMillis() asyncTimeoutMillis} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF asyncTimeoutMillis(String value);

	/**
	 * Specifies the {@link Rest#asyncCompletionExecutor() asyncCompletionExecutor} bean name for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF asyncCompletionExecutor(String value);

	//-----------------------------------------------------------------------------------------------------------------
	// Observability / logging / errors
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#observability() observability} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF observability(String value);

	/**
	 * Specifies the {@link Rest#renderResponseStackTraces() renderResponseStackTraces} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF renderResponseStackTraces(String value);

	/**
	 * Specifies the {@link Rest#problemDetails() problemDetails} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF problemDetails(String value);

	/**
	 * Specifies the {@link Rest#showCauseMessages() showCauseMessages} flag for this resource.
	 *
	 * <p>
	 * Overrides the <c>RestContext.showCauseMessages</c> system-property / environment default.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF showCauseMessages(String value);

	/**
	 * Specifies the {@link Rest#debugMarshalling() debugMarshalling} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF debugMarshalling(String value);

	//-----------------------------------------------------------------------------------------------------------------
	// Docs / metadata / i18n / static files
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies the {@link Rest#title() title} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF title(String... value);

	/**
	 * Specifies the {@link Rest#description() description} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF description(String... value);

	/**
	 * Specifies the {@link Rest#siteName() siteName} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF siteName(String value);

	/**
	 * Specifies the {@link Rest#authenticator() authenticator} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF authenticator(Class<? extends RestAuthenticator> value);

	/**
	 * Specifies the {@link Rest#childrenDefs() child declarations} that carry per-child path information.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF childrenDefs(Child... value);

	/**
	 * Specifies the {@link Rest#mergeResponseProcessorsIntoHost() mergeResponseProcessorsIntoHost} flag for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF mergeResponseProcessorsIntoHost(boolean value);

	/**
	 * Specifies the {@link Rest#swagger() swagger} annotation for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF swagger(Swagger value);

	/**
	 * Specifies the {@link Rest#swaggerProvider() swaggerProvider} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF swaggerProvider(Class<? extends SwaggerProvider> value);

	/**
	 * Specifies the {@link Rest#openApiProvider() openApiProvider} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF openApiProvider(Class<? extends OpenApiProvider> value);

	/**
	 * Specifies the {@link Rest#messages() messages} bundle location for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF messages(String value);

	/**
	 * Specifies the {@link Rest#config() config} location for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF config(String value);

	/**
	 * Specifies the {@link Rest#staticFiles() staticFiles} for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF staticFiles(Class<? extends StaticFiles> value);

	/**
	 * Specifies the {@link Rest#noInherit() noInherit} property names for this resource.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF noInherit(String... value);

	//-----------------------------------------------------------------------------------------------------------------
	// Programmatic-only knob (no @Rest member)
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Specifies whether MDC async propagation is enabled for this resource.
	 *
	 * <p>
	 * This is a <b>programmatic-only</b> knob &mdash; it has no {@link Rest @Rest} annotation member (its default is
	 * env-driven).  Setting it here overrides the {@code RestContext.mdcAsyncPropagation} env-driven default.
	 *
	 * @param value The new value for this property.
	 * @return This object.
	 */
	SELF mdcAsyncPropagation(boolean value);

	//-----------------------------------------------------------------------------------------------------------------
	// Forward-compat escape hatch
	//-----------------------------------------------------------------------------------------------------------------

	/**
	 * Generic forward-compatible override setter, keyed by the {@code @Rest} property name (e.g.
	 * {@code "allowContentParam"}, {@code "defaultRequestHeaders"}).
	 *
	 * <p>
	 * Use this escape hatch for members not yet exposed as a dedicated fluent method.  Keys reuse the existing
	 * {@code @Rest} member names.
	 *
	 * @param key The {@code @Rest} property name. Must not be <jk>null</jk>.
	 * @param value The override value.
	 * @return This object.
	 */
	SELF set(String key, Object value);

	/**
	 * Sets a bean store used as the regular parent of the root's bootstrap store.
	 *
	 * <p>
	 * Root resources only: a regular child or a mixin (any context with a parent) rejects it at context build. The
	 * framework never writes into the supplied store, and a {@code @Bean WritableBeanStore} factory on the resource is
	 * not consulted when this is set.
	 *
	 * @param value The bean store.
	 * @return This object.
	 */
	SELF beanStore(BeanStore value);
}
