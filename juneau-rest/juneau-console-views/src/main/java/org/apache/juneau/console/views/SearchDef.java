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

import java.util.*;

import org.apache.juneau.http.response.*;
import org.apache.juneau.rest.server.*;

/**
 * The configuration of a resource's global search, served by {@link SearchMixin}.
 *
 * <p>
 * It lists the {@link SearchSource sources} and the limits of the endpoint.  Build one with {@link #create()}:
 *
 * <p class='bjava'>
 * 	<jk>public</jk> SearchDef searchDef() {
 * 		<jk>return</jk> SearchDef.<jsm>create</jsm>()
 * 			.source(SearchSource.<jsm>of</jsm>(<js>"accounts"</js>, <js>"Accounts"</js>, (req, q, limit) -&gt; findAccounts(req, q, limit)))
 * 			.build();
 * 	}
 * </p>
 *
 * <h2 class='section'>Behavior:</h2>
 * <ul>
 * 	<li>The query is trimmed.  A query longer than {@link #MAX_QUERY} characters is a {@code 400}.  A query shorter
 * 		than {@link #minChars()} returns an empty result without calling any source.
 * 	<li>Each source is asked for one more hit than {@code limit}; a source that returns more than {@code limit}
 * 		hits sets the group's {@code more} flag.
 * 	<li>Hits are ordered best match first (title starts with the query, a word of the title starts with it, the
 * 		title contains it, the subtitle contains it), keeping the source's order among equals.
 * 	<li>A source that throws becomes an error group; the other groups are still returned.
 * </ul>
 */
public final class SearchDef {

	/** The longest accepted query, in characters. */
	public static final int MAX_QUERY = 100;

	private final List<SearchSource> sources;
	private final int minChars;
	private final int limit;

	private SearchDef(Builder b) {
		sources = List.copyOf(b.sources);
		minChars = b.minChars;
		limit = b.limit;
	}

	/**
	 * Starts a definition.
	 *
	 * @return A builder with {@code minChars} 2 and {@code limit} 5.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Returns the shortest query that is searched.
	 *
	 * @return The length, 1 to 10.
	 */
	public int minChars() {
		return minChars;
	}

	/**
	 * Returns the default and maximum hits per source.
	 *
	 * @return The limit, 1 to 10.
	 */
	public int limit() {
		return limit;
	}

	/**
	 * Returns the sources.
	 *
	 * @return The sources, in order.
	 */
	public List<SearchSource> sources() {
		return sources;
	}

	/**
	 * Runs a search with the default limit.
	 *
	 * @param req The current request, passed to every source.
	 * @param q The raw query, or <jk>null</jk>.
	 * @return The results.
	 * @throws BadRequest If the query is longer than {@link #MAX_QUERY}.
	 */
	public SearchResults run(RestRequest req, String q) {
		return run(req, q, null);
	}

	/**
	 * Runs a search.
	 *
	 * @param req The current request, passed to every source.
	 * @param q The raw query, or <jk>null</jk>.
	 * @param requestedLimit The caller's limit, or <jk>null</jk> for the default.  Clamped to 1 through {@link #limit()}.
	 * @return The results.
	 * @throws BadRequest If the query is longer than {@link #MAX_QUERY}.
	 */
	public SearchResults run(RestRequest req, String q, Integer requestedLimit) {
		var query = q == null ? "" : q.strip();
		if (query.length() > MAX_QUERY)
			throw new BadRequest("Query too long.");
		if (query.length() < minChars)
			return SearchResults.empty();
		var lim = requestedLimit == null ? limit : Math.max(1, Math.min(limit, requestedLimit));
		var groups = new ArrayList<SearchGroup>();
		for (var s : sources) {
			try {
				var found = s.finder().find(req, query, lim + 1);
				var hits = new ArrayList<SearchHit>(found == null ? List.<SearchHit>of() : found);
				if (hits.isEmpty())
					continue;
				hits.sort(Comparator.comparingInt(h -> rank(h, query)));
				var more = hits.size() > lim;
				groups.add(new SearchGroup(s.id(), s.label(req), more ? hits.subList(0, lim) : hits, more, false));
			} catch (RuntimeException e) {
				groups.add(new SearchGroup(s.id(), s.label(req), List.of(), false, true));
			}
		}
		return new SearchResults(groups);
	}

	/**
	 * Ranks a hit against a query; lower is better.
	 *
	 * @param h The hit.
	 * @param query The trimmed query.
	 * @return 0 if the title starts with the query, 1 if a word of the title does, 2 if the title contains it,
	 * 	3 if the subtitle contains it, otherwise 4.
	 */
	static int rank(SearchHit h, String query) {
		var q = query.toLowerCase(Locale.ROOT);
		var title = h.title().toLowerCase(Locale.ROOT);
		if (title.startsWith(q))
			return 0;
		var at = title.indexOf(q);
		for (var w : title.split("[^\\p{L}\\p{N}]+")) {
			if (w.startsWith(q))
				return 1;
		}
		if (at >= 0)
			return 2;
		if (h.subtitle() != null && h.subtitle().toLowerCase(Locale.ROOT).contains(q))
			return 3;
		return 4;
	}

	/** Builder for {@link SearchDef}. */
	public static final class Builder {
		private final List<SearchSource> sources = new ArrayList<>();
		private int minChars = 2;
		private int limit = 5;

		private Builder() {}

		/**
		 * Adds a source.
		 *
		 * @param s The source.  Ids must be distinct.
		 * @return This object.
		 */
		public Builder source(SearchSource s) {
			for (var e : sources) {
				if (eq(e.id(), s.id()))
					throw iaex("Duplicate search source id: %s", s.id());
			}
			sources.add(s);
			return this;
		}

		/**
		 * Sets the shortest query that is searched.
		 *
		 * @param value 1 to 10.  Default 2.
		 * @return This object.
		 */
		public Builder minChars(int value) {
			if (value < 1 || value > 10)
				throw iaex("minChars must be 1 to 10: %s", value);
			minChars = value;
			return this;
		}

		/**
		 * Sets the default and maximum hits per source.
		 *
		 * @param value 1 to 10.  Default 5.
		 * @return This object.
		 */
		public Builder limit(int value) {
			if (value < 1 || value > 10)
				throw iaex("limit must be 1 to 10: %s", value);
			limit = value;
			return this;
		}

		/**
		 * Builds the definition.
		 *
		 * @return The definition.
		 * @throws IllegalArgumentException If no source was added.
		 */
		public SearchDef build() {
			if (sources.isEmpty())
				throw iaex("SearchDef needs at least one source.");
			return new SearchDef(this);
		}
	}
}
