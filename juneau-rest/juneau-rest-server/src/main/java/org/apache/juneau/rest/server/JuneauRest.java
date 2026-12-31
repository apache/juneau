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

import org.apache.juneau.rest.server.servlet.*;

/**
 * Entry points for assembling REST resources in code.
 *
 * <h2 class='topic'>Overview</h2>
 * <p>
 * {@code JuneauRest} is a thin facade over the existing {@link RestServlet.DefaultBuilder} and
 * {@link RestResource.DefaultBuilder}.
 * Every {@link Rest} member has a matching builder setter (except the annotation-only class-level parameter definition
 * arrays), plus instance forms for guards, converters, serializers, parsers and encoders, ordered children and a
 * builder-supplied bean store.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>kid</jv> = JuneauRest.<jsm>createResource</jsm>(Kid.<jk>class</jk>).path(<js>"/kid"</js>).build();
 * 	<jk>var</jk> <jv>root</jv> = JuneauRest.<jsm>create</jsm>(Root.<jk>class</jk>).child(<jv>kid</jv>).build();
 * </p>
 */
public final class JuneauRest {

	private JuneauRest() {}

	/**
	 * Creates a builder for a servlet-based resource.
	 *
	 * @param <R> The resource type.
	 * @param type The resource class.
	 * @return A new builder.
	 */
	public static <R extends RestServlet> RestServlet.DefaultBuilder<R> create(Class<R> type) {
		return RestServlet.builder(type);
	}

	/**
	 * Creates a builder for a non-servlet resource (a child resource or a Spring-managed resource).
	 *
	 * @param <R> The resource type.
	 * @param type The resource class.
	 * @return A new builder.
	 */
	public static <R extends RestResource> RestResource.DefaultBuilder<R> createResource(Class<R> type) {
		return RestResource.builder(type);
	}
}
