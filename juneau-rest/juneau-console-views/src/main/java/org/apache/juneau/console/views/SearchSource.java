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
import java.util.function.*;

import org.apache.juneau.rest.server.*;

/**
 * One searchable collection behind the global search.
 *
 * <p>
 * The source owns its own row visibility: its {@link Finder} receives the {@link RestRequest} and must return only
 * records the requesting user may see in that collection's own list.  The search endpoint applies no additional
 * filtering, so it can never show a row the owning list would hide.
 *
 * @param id The group id.  Letters, digits and hyphens.
 * @param label The group heading (the default heading when {@code labeler} is absent).
 * @param labeler Resolves the heading for one request, such as in the caller's language.  May be <jk>null</jk>.
 * @param finder Finds the matches.
 */
public record SearchSource(String id, String label, Function<RestRequest,String> labeler, Finder finder) {

	/** Finds the matches of one query in one collection. */
	@FunctionalInterface
	public interface Finder {

		/**
		 * Finds matches.
		 *
		 * @param req The current request, for the viewer's identity and locale.
		 * @param query The trimmed query.  Never blank.
		 * @param limit The most hits to return.  The endpoint passes one more than it shows, so a source that returns
		 * 	{@code limit} hits tells it there are more.
		 * @return The matches, best first.  May be longer than {@code limit}; the endpoint trims it.
		 */
		List<SearchHit> find(RestRequest req, String query, int limit);
	}

	/** Validates the components. */
	public SearchSource {
		if (id == null || ! id.matches("[A-Za-z][A-Za-z0-9-]{0,31}"))
			throw iaex("SearchSource id must be letters, digits and hyphens: %s", id);
		if (ib(label))
			throw iaex("SearchSource label must not be blank.");
		if (finder == null)
			throw iaex("SearchSource finder must not be null.");
	}

	/**
	 * Creates a source.
	 *
	 * @param id The group id.
	 * @param label The group heading.
	 * @param finder Finds the matches.
	 * @return The source.
	 */
	public static SearchSource of(String id, String label, Finder finder) {
		return new SearchSource(id, label, null, finder);
	}

	/**
	 * Creates a source whose heading depends on the request, such as the caller's language.
	 *
	 * @param id The group id.
	 * @param label The default group heading, used when {@code labeler} returns nothing.
	 * @param labeler Resolves the heading for one request.
	 * @param finder Finds the matches.
	 * @return The source.
	 */
	public static SearchSource of(String id, String label, Function<RestRequest,String> labeler, Finder finder) {
		return new SearchSource(id, label, labeler, finder);
	}

	/**
	 * Returns the heading for a request.
	 *
	 * @param req The request.
	 * @return The heading in the request's language, or the default heading when there is no labeler or it returns nothing.
	 */
	public String label(RestRequest req) {
		var l = labeler == null ? null : labeler.apply(req);
		return ib(l) ? label : l;
	}
}
