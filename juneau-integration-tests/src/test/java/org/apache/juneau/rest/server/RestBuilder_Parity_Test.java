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

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Reflection audit: every {@link Rest} member must have a same-named, same-typed setter on {@link RestBuilder},
 * unless it is on the explicit allow-list of annotation-only members.
 */
class RestBuilder_Parity_Test extends TestBase {

	/**
	 * Members that are intentionally annotation-only.
	 *
	 * <p>
	 * The four class-level parameter definition arrays are read by the runtime only from the declaring class's own
	 * {@code @Rest} (QueryArg, HeaderArg, PathArg, FormDataArg), so a builder setter would have no effect. Wiring them is
	 * a deferred follow-up; do not add a setter without it.
	 */
	private static final Set<String> ANNOTATION_ONLY = Set.of("queryParams", "headerParams", "pathParams", "formDataParams");

	@Test void a01_everyRestMemberHasABuilderSetterOrIsAllowListed() {
		var missing = new ArrayList<String>();
		for (var m : Rest.class.getDeclaredMethods()) {
			var name = m.getName();
			if (ANNOTATION_ONLY.contains(name))
				continue;
			var found = false;
			for (var b : RestBuilder.class.getMethods())
				if (eq(b.getName(), name) && b.getParameterCount() == 1 && eq(b.getParameterTypes()[0], m.getReturnType())) {
					found = true;
					break;
				}
			if (! found)
				missing.add(name + "(" + m.getReturnType().getSimpleName() + ")");
		}
		Collections.sort(missing);
		assertTrue(missing.isEmpty(), () -> "@Rest members with no RestBuilder setter and not allow-listed: " + missing);
	}

	@Test void a02_allowListEntriesStillHaveNoSetter() {
		// If someone adds a setter, the allow-list entry must be removed so the audit keeps its teeth.
		for (var name : ANNOTATION_ONLY)
			for (var b : RestBuilder.class.getMethods())
				assertNotEquals(name, b.getName(), "Allow-listed member '" + name + "' now has a setter; remove it from ANNOTATION_ONLY.");
	}
}
