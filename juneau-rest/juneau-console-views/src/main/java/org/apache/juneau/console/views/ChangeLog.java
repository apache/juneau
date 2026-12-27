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
import java.util.*;
import java.util.function.*;

/**
 * A bounded in-memory {@link ChangeSource}: a ring of the most recent row changes.
 *
 * <p>
 * Call {@link #upsert} and {@link #remove} wherever the application changes a row (the same places it publishes live
 * row frames).  The log keeps at most {@link Builder#maxEntries(int) maxEntries} changes for at most
 * {@link Builder#maxAge(Duration) maxAge}; a watermark older than that, or from another run of the process, answers
 * "too old" and the browser reloads the table.
 *
 * <p>
 * A change can be limited to an audience with {@link #upsertTo}; {@link CachedRows#since} then sends it only to
 * principals the predicate accepts.  A removal is not limited: it names only a row id, and a browser that never held the
 * row ignores it.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	ChangeLog <jv>log</jv> = ChangeLog.<jsm>create</jsm>().build();
 * 	<jv>log</jv>.upsert(<js>"1001"</js>, <jv>order</jv>);
 * 	<jv>log</jv>.remove(<js>"1002"</js>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link CachedRows}
 * </ul>
 */
public final class ChangeLog implements ChangeSource {

	/** Default for {@link Builder#maxEntries(int)}. */
	public static final int DEFAULT_MAX_ENTRIES = 10_000;

	/** Default for {@link Builder#maxAge(Duration)}. */
	public static final Duration DEFAULT_MAX_AGE = Duration.ofMinutes(15);

	/**
	 * Builds a {@link ChangeLog}.
	 */
	public static final class Builder {
		private int maxEntries = DEFAULT_MAX_ENTRIES;
		private Duration maxAge = DEFAULT_MAX_AGE;
		private Clock clock = Clock.systemUTC();

		private Builder() {}

		/**
		 * Sets how many changes the log keeps.
		 *
		 * @param value The cap.  Defaults to {@value ChangeLog#DEFAULT_MAX_ENTRIES}.  Must be positive.
		 * @return This object.
		 */
		public Builder maxEntries(int value) {
			maxEntries = value;
			return this;
		}

		/**
		 * Sets how long a change is kept.
		 *
		 * @param value The age cap.  Defaults to 15 minutes.  Must be positive.
		 * @return This object.
		 */
		public Builder maxAge(Duration value) {
			maxAge = value;
			return this;
		}

		/** Test seam. */
		Builder clock(Clock value) {
			clock = value;
			return this;
		}

		/**
		 * Builds the log.
		 *
		 * @return A new, empty log.
		 * @throws IllegalArgumentException If a limit is not positive.
		 */
		public ChangeLog build() {
			if (maxEntries < 1)
				throw iaex("maxEntries must be positive (was %s).", maxEntries);
			if (maxAge == null || maxAge.isZero() || maxAge.isNegative())
				throw iaex("maxAge must be a positive duration (was %s).", maxAge);
			return new ChangeLog(this);
		}
	}

	private record Entry(long seq, long at, Change change, Predicate<String> audience) {}

	private final int maxEntries;
	private final long maxAgeMs;
	private final Clock clock;
	private final String logId = Long.toString(System.nanoTime() ^ new Random().nextLong() & 0xFFFFFFFFL, 36);
	private final ArrayDeque<Entry> entries = new ArrayDeque<>();
	private long seq;
	/** The sequence number of the newest change that was dropped; a watermark below it cannot be answered. */
	private long droppedThrough;

	private ChangeLog(Builder b) {
		maxEntries = b.maxEntries;
		maxAgeMs = b.maxAge.toMillis();
		clock = b.clock;
	}

	/**
	 * Starts a builder.
	 *
	 * @return A new builder with the defaults.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Records an insert or update that every principal may see.
	 *
	 * @param key The row id.
	 * @param row The new row.
	 * @return This object.
	 */
	public ChangeLog upsert(String key, Object row) {
		return add(Change.upsert(key, row), null);
	}

	/**
	 * Records an insert or update that only some principals may see.
	 *
	 * @param audience Receives the principal's name (or <jk>null</jk> when unauthenticated) and returns whether it may see the row.
	 * @param key The row id.
	 * @param row The new row.
	 * @return This object.
	 */
	public ChangeLog upsertTo(Predicate<String> audience, String key, Object row) {
		return add(Change.upsert(key, row), reqnn("audience", audience));
	}

	/**
	 * Records a deletion.
	 *
	 * @param key The row id.
	 * @return This object.
	 */
	public ChangeLog remove(String key) {
		return add(Change.remove(key), null);
	}

	private synchronized ChangeLog add(Change c, Predicate<String> audience) {
		reqnn("key", c.key());
		entries.addLast(new Entry(++seq, clock.millis(), c, audience));
		trim();
		return this;
	}

	private void trim() {
		var cutoff = clock.millis() - maxAgeMs;
		while (! entries.isEmpty() && (entries.size() > maxEntries || entries.peekFirst().at() < cutoff))
			droppedThrough = entries.removeFirst().seq();
	}

	@Override /* ChangeSource */
	public synchronized String watermark() {
		trim();
		return logId + "." + seq;
	}

	@Override /* ChangeSource */
	public synchronized Optional<List<Change>> since(String watermark, String principal) {
		trim();
		var dot = watermark == null ? -1 : watermark.lastIndexOf('.');
		if (dot < 1 || ! eq(watermark.substring(0, dot), logId))
			return Optional.empty();
		long from;
		try {
			from = Long.parseLong(watermark.substring(dot + 1));
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
		if (from > seq || from < droppedThrough)
			return Optional.empty();
		var out = new ArrayList<Change>();
		for (var e : entries)
			if (e.seq() > from && (e.audience() == null || e.audience().test(principal)))
				out.add(e.change());
		return Optional.of(out);
	}
}
