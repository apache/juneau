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

import org.apache.juneau.commons.inject.*;
import org.springframework.context.*;

/**
 * Spring helpers for the {@code JuneauRest} facade.
 *
 * <h2 class='topic'>Overview</h2>
 * <p>
 * Bridges a Spring {@link ApplicationContext} into a Juneau {@link BeanStore} so that resources assembled with
 * {@code JuneauRest} construct their children and resolve constructor arguments from Spring beans.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@Bean</ja>
 * 	Root <jsm>root</jsm>(ApplicationContext <jv>ctx</jv>) {
 * 		<jk>return</jk> JuneauRest.<jsm>create</jsm>(Root.<jk>class</jk>)
 * 			.beanStore(JuneauSpring.<jsm>beanStore</jsm>(<jv>ctx</jv>))
 * 			.child(Kid.<jk>class</jk>)
 * 			.build();
 * 	}
 * </p>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/JuneauRestServerSpringboot">juneau-rest-server-springboot</a>
 * </ul>
 */
public final class JuneauSpring {

	private JuneauSpring() {}

	/**
	 * Wraps a Spring context as a bean store that falls back to the context for beans it does not hold itself.
	 *
	 * @param ctx The Spring application context.
	 * @return A new bean store backed by the context.
	 */
	@SuppressWarnings({
		"resource" // The store is owned by the resource that receives it; its Environment bridge is released when that store is cleared.
	})
	public static BeanStore beanStore(ApplicationContext ctx) {
		return new SpringBeanStore(ctx, null);
	}
}
