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

import static org.apache.juneau.commons.utils.Shorts.*;

import org.apache.juneau.marshall.collections.*;

/**
 * One result of a global search: a record the user can open.
 *
 * <p>
 * The {@code href} is the same-origin path the palette navigates to.  It is validated with
 * {@link RegionDef#isSafeDetailEndpoint(String)} when the hit is built, so a source cannot hand the client a
 * navigation target that leaves the site.
 *
 * @param id The record id.  Not shown; used as the stable key of the entry.
 * @param title The primary text.  Required.
 * @param subtitle The secondary text, or <jk>null</jk>.
 * @param href The same-origin path to open.  Required.
 */
public record SearchHit(String id, String title, String subtitle, String href) {

	/** Validates the components. */
	public SearchHit {
		if (ib(id))
			throw iaex("SearchHit id must not be blank.");
		if (ib(title))
			throw iaex("SearchHit title must not be blank.");
		if (href == null || ! RegionDef.isSafeDetailEndpoint(href) || ! href.startsWith("/"))
			throw iaex("SearchHit href must be a same-origin path starting with '/': %s", href);
	}

	/**
	 * Returns the wire form of this hit.
	 *
	 * @return A map with {@code id}, {@code title}, {@code href} and, when present, {@code subtitle}.
	 */
	public JsonMap toMap() {
		var m = new JsonMap();
		m.put("id", id);
		m.put("title", title);
		if (! ib(subtitle))
			m.put("subtitle", subtitle);
		m.put("href", href);
		return m;
	}
}
