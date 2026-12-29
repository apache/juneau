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
 * The hits of one {@link SearchSource} in a {@link SearchResults}.
 *
 * @param id The source id.
 * @param label The group heading.
 * @param hits The hits, best first.
 * @param more <jk>true</jk> if the source has more matches than {@code hits} holds.
 * @param error <jk>true</jk> if the source failed; {@code hits} is then empty.
 */
public record SearchGroup(String id, String label, List<SearchHit> hits, boolean more, boolean error) {

	/** Copies the hits defensively. */
	public SearchGroup {
		hits = List.copyOf(hits);
	}

	/**
	 * Returns the wire form of this group.
	 *
	 * <p>
	 * {@code more} and {@code error} are emitted only when they are <jk>true</jk>.
	 *
	 * @return The map.
	 */
	public JsonMap toMap() {
		var m = new JsonMap();
		m.put("id", id);
		m.put("label", label);
		var list = new ArrayList<JsonMap>();
		for (var h : hits)
			list.add(h.toMap());
		m.put("hits", list);
		if (more)
			m.put("more", true);
		if (error)
			m.put("error", true);
		return m;
	}
}
