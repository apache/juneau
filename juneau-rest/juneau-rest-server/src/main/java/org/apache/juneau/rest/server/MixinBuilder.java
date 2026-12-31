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

/**
 * Per-mixin configuration for a host built programmatically.
 *
 * <p>
 * Passed to the host builder's {@code mixin(Class, Consumer)} or {@code mixin(Class, MixinBuilder)} method.
 * Every {@link Rest @Rest}-member setter inherited from {@link AbstractRestBuilder} applies to the endpoints of that
 * one mixin only, with the same effect as declaring the value on the mixin class's own {@link Rest @Rest} annotation
 * but taking precedence over it.
 *
 * <h2 class='section'>Mount settings:</h2>
 *
 * <p>
 * {@link #path(String)}, {@link #paths(String...)} and {@link #mergeIntoHost(boolean)} are not {@link Rest @Rest}
 * members.  They are stored here and surface as the matching slots of the host-side {@code @Mixin} definition
 * (see {@link #toMixinDef()}).
 *
 * <h2 class='section'>Limitations:</h2>
 *
 * <p>
 * Children and a bean store cannot be configured on a mixin; the host rejects them when its context is built.
 * A mixin's own builder values are never merged into the host.
 *
 * @param <R> The mixin type this builder configures.
 */
public final class MixinBuilder<R> extends AbstractRestBuilder<R,MixinBuilder<R>> {

	private String mountPath = "";
	private String[] mountPaths = {};
	private boolean mergeIntoHost;

	private MixinBuilder(Class<R> type) {
		super(type);
	}

	/**
	 * Creates a configuration builder for the specified mixin class.
	 *
	 * @param <R> The mixin type.
	 * @param type The mixin class.  Must not be <jk>null</jk>.
	 * @return A new builder.
	 */
	public static <R> MixinBuilder<R> create(Class<R> type) {
		return new MixinBuilder<>(type);
	}

	/**
	 * Sets the mount path prefix the host uses for this mixin's endpoints.
	 *
	 * <p>
	 * Mirrors the {@code path} slot of the host-side {@code @Mixin} definition.
	 *
	 * @param value The mount path.
	 * @return This object.
	 */
	@Override /* RestBuilder */
	public MixinBuilder<R> path(String value) {
		mountPath = value == null ? "" : value;
		return this;
	}

	/**
	 * Sets multiple mount path prefixes the host uses for this mixin's endpoints.
	 *
	 * <p>
	 * Mirrors the {@code paths} slot of the host-side {@code @Mixin} definition.
	 *
	 * @param value The mount paths.
	 * @return This object.
	 */
	@Override /* RestBuilder */
	public MixinBuilder<R> paths(String... value) {
		mountPaths = value == null ? new String[0] : value.clone();
		return this;
	}

	/**
	 * Specifies whether the mixin class's own {@link Rest @Rest} contributions are also folded into the host's chain.
	 *
	 * <p>
	 * Mirrors the {@code mergeIntoHost} slot of the host-side {@code @Mixin} definition.  Values given to this builder
	 * are not folded into the host.
	 *
	 * @param value The new value.
	 * @return This object.
	 */
	public MixinBuilder<R> mergeIntoHost(boolean value) {
		mergeIntoHost = value;
		return this;
	}

	/**
	 * Returns the host-side {@code @Mixin} definition carrying this builder's mount settings.
	 *
	 * @return A {@code @Mixin} carrying the mixin type and the mount settings, or {@link MixinAnnotation#DEFAULT}
	 * 	when no mount setting was specified.
	 */
	public Mixin toMixinDef() {
		if (mountPath.isEmpty() && mountPaths.length == 0 && ! mergeIntoHost)
			return MixinAnnotation.DEFAULT;
		return MixinAnnotation.create().type(getResourceType()).path(mountPath).paths(mountPaths).mergeIntoHost(mergeIntoHost).build();
	}

	/**
	 * Not supported; a mixin configuration is passed to the host builder, never built on its own.
	 *
	 * @return Never returns normally.
	 * @throws UnsupportedOperationException Always.
	 */
	@Override /* AbstractRestBuilder */
	public R build() {
		throw new UnsupportedOperationException("A mixin configuration is not built; pass it to mixin(...).");
	}
}
