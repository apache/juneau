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
package org.apache.juneau.petstore.console.pages;

import java.util.*;

/**
 * Builds the {@code viewer} fact every Petstore page carries: the caller's roles, and the caller's id and name when a
 * user is signed in.
 *
 * <p>
 * The {@code $me} token in a filter resolves against {@code facts.viewer.id}, so a preset such as "My open deals" is
 * the same text for every viewer.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>facts</jv> = Map.<jsm>of</jsm>(<js>"viewer"</js>, ViewerFacts.<jsm>of</jsm>(<jv>roles</jv>, <js>"rep01"</js>));
 * </p>
 */
final class ViewerFacts {

	private ViewerFacts() {}

	/**
	 * The viewer fact.
	 *
	 * @param roles The viewer's roles.
	 * @param user The viewer's principal name, or <jk>null</jk> when nobody is signed in.
	 * @return A new map with {@code roles}, and {@code id} and {@code name} when the user is known.
	 */
	static Map<String,Object> of(List<String> roles, String user) {
		var m = new LinkedHashMap<String,Object>();
		m.put("roles", roles);
		if (user != null && ! user.isBlank()) {
			m.put("id", user);
			m.put("name", user);
		}
		return m;
	}
}
