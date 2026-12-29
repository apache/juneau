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
package org.apache.juneau.console.views;

import java.util.*;

import org.apache.juneau.marshall.collections.*;

/**
 * The response of a global search: one {@link SearchGroup} per source that matched or failed.
 *
 * @param groups The groups, in source order.  Sources with no hits and no error are omitted.
 */
public record SearchResults(List<SearchGroup> groups) {

	/** Copies the groups defensively. */
	public SearchResults {
		groups = List.copyOf(groups);
	}

	/**
	 * An empty result.
	 *
	 * @return No groups.
	 */
	public static SearchResults empty() {
		return new SearchResults(List.of());
	}

	/**
	 * Returns the wire form of this result.
	 *
	 * @return A map with one {@code groups} array.
	 */
	public JsonMap toMap() {
		var list = new ArrayList<JsonMap>();
		for (var g : groups)
			list.add(g.toMap());
		var m = new JsonMap();
		m.put("groups", list);
		return m;
	}
}
