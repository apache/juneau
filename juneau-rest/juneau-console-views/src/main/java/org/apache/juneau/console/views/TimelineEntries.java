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

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.function.*;

/**
 * Builds a {@link TimelinePage} from a list of source objects: maps each to a {@link TimelineEntry}, orders newest
 * first, applies the {@code before} cursor and kind filter, and clamps the page size.
 *
 * <p>
 * Ordering is by time descending, ties broken by id descending, so a feed is stable across requests.  The
 * {@code before} cursor is exclusive: only entries strictly older than it are returned.  When a page boundary would
 * split entries that share one time, the page is extended to include all of them, so a later request with the
 * boundary time as its cursor never skips an entry.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>return</jk> TimelineEntries.<jsm>of</jsm>(<jv>activities</jv>)
 * 		.entry(<jv>a</jv> -&gt; TimelineEntry.<jsm>of</jsm>(<jv>a</jv>.id, <jv>a</jv>.at, <jv>a</jv>.kind, <jv>a</jv>.subject))
 * 		.page(<jv>before</jv>, <jv>limit</jv>, <jv>kinds</jv>);
 * </p>
 *
 * @param <T> The source object type.
 */
public class TimelineEntries<T> {

	/** The default page size. */
	public static final int DEFAULT_LIMIT = 25;

	/** The largest page size; a larger request is clamped to this. */
	public static final int MAX_LIMIT = 100;

	private final List<T> source;
	private Function<T,TimelineEntry> mapper;

	private TimelineEntries(List<T> source) {
		this.source = source;
	}

	/**
	 * Starts an adapter over a list of source objects.
	 *
	 * @param <T> The source type.
	 * @param source The objects.  Must not be <jk>null</jk>.
	 * @return A new adapter.
	 */
	public static <T> TimelineEntries<T> of(List<T> source) {
		Objects.requireNonNull(source, "source");
		return new TimelineEntries<>(source);
	}

	/**
	 * Sets the function that maps one source object to its entry.
	 *
	 * @param value The mapper.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineEntries<T> entry(Function<T,TimelineEntry> value) {
		mapper = Objects.requireNonNull(value, "value");
		return this;
	}

	/**
	 * Builds one page.
	 *
	 * @param before The exclusive cursor: an ISO-8601 instant, or <jk>null</jk> or blank for the first page.
	 * @param limit The requested page size.  Values below 1 give 1; values above {@link #MAX_LIMIT} give {@link #MAX_LIMIT}.
	 * @param kinds The kinds to keep; <jk>null</jk> or empty keeps all.
	 * @return The page.  {@link TimelinePage#total} is set only when there is no cursor.
	 * @throws IllegalArgumentException If no mapper was set, or {@code before} is not an ISO-8601 instant.
	 */
	public TimelinePage page(String before, int limit, Collection<String> kinds) {
		if (mapper == null)
			throw iaex("TimelineEntries needs an entry mapper.");
		var cursor = ib(before) ? null : parse(before);
		var size = Math.max(1, Math.min(MAX_LIMIT, limit));
		var all = new ArrayList<TimelineEntry>();
		for (var s : source) {
			var e = mapper.apply(s);
			if (e != null && (kinds == null || kinds.isEmpty() || kinds.contains(e.kind)))
				all.add(e);
		}
		all.sort(Comparator.comparing((TimelineEntry e) -> parse(e.at)).thenComparing(e -> e.id).reversed());
		var total = all.size();
		var from = 0;
		if (cursor != null)
			while (from < all.size() && ! parse(all.get(from).at).isBefore(cursor))
				from++;
		var to = Math.min(all.size(), from + size);
		while (to > from && to < all.size() && parse(all.get(to).at).equals(parse(all.get(to - 1).at)))
			to++;
		return TimelinePage.of(new ArrayList<>(all.subList(from, to)), to < all.size(), cursor == null ? Integer.valueOf(total) : null);
	}

	private static Instant parse(String s) {
		try {
			return Instant.parse(s);
		} catch (DateTimeParseException ex) {
			throw new IllegalArgumentException("'" + s + "' is not an ISO-8601 instant.", ex);
		}
	}
}
