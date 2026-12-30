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

import java.nio.charset.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.*;

/**
 * Makes an {@link RowAction.BulkMode#AGGREGATE aggregate} bulk action idempotent: a request that arrives twice with
 * the same {@link BulkRequest#idempotencyKey key} is applied once, and the second caller gets the first caller's
 * {@link BulkResult}.
 *
 * <p>
 * Unlike {@link JobKeyLedger}, which records keys the server minted, this ledger records keys the <b>client</b> chose,
 * since the browser sends a fresh key with every aggregate submit.
 *
 * <h2 class='section'>Rules</h2>
 * <ul class='spaced-list'>
 * 	<li><b>Scoped.</b>  An entry is addressed by {@code (principal, endpoint, key)}, so the same key text sent by another
 * 		caller, or to another endpoint, is a different entry and one caller can never read another's result.
 * 	<li><b>Same request only.</b>  An entry also records a fingerprint of the request (the ids, sorted and de-duplicated,
 * 		and the form fields).  The same key with a different fingerprint is refused with {@link Rejected#UNPROCESSABLE}.
 * 	<li><b>Run once.</b>  The first request runs its apply function outside the ledger's lock.  A second request with
 * 		that key while the first is still running is refused with {@link Rejected#CONFLICT}; the caller retries.  If the
 * 		apply function throws, the entry is dropped so a retry can run again.
 * 	<li><b>Bounded.</b>  An entry expires after the {@link #ttl(Duration) ttl}.  A principal holds at most
 * 		{@code maxPerPrincipal} entries and the ledger at most {@code maxEntries}; one more evicts the oldest finished entry (an entry still running is never
 * 		evicted, so the caps can be exceeded briefly).
 * 	<li><b>Valid keys.</b>  A key is 1 to {@value #MAX_KEY_LENGTH} characters from {@code [A-Za-z0-9._:-]}; anything else is
 * 		refused with {@link Rejected#BAD_REQUEST}.
 * </ul>
 *
 * <p>
 * In-memory and single-process.  Safe for concurrent use.  Authorize the caller <b>before</b> calling
 * {@link #run(String, String, BulkRequest, Supplier)}, so a refusal is never recorded and a replay cannot be used to read
 * a result the caller could not have produced.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>private final</jk> BulkReplayLedger <jv>replays</jv> = BulkReplayLedger.<jsm>create</jsm>();
 *
 * 	<ja>@RestPost</ja>(path=<js>"/changes/abort"</js>)
 * 	<jk>public</jk> BulkResult abortChanges(RestRequest <jv>req</jv>, <ja>@Content</ja> BulkRequest <jv>request</jv>) {
 * 		<jk>var</jk> <jv>outcome</jv> = <jv>replays</jv>.run(actor(<jv>req</jv>), <js>"abort"</js>, <jv>request</jv>, () -&gt; abort(<jv>request</jv>));
 * 		<jk>return</jk> <jv>outcome</jv>.result();
 * 	}
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link BulkRequest}
 * 	<li class='jc'>{@link BulkResult}
 * 	<li class='jc'>{@link JobKeyLedger}
 * </ul>
 */
public final class BulkReplayLedger {

	/** How long a key stays recorded by default. */
	public static final Duration DEFAULT_TTL = Duration.ofMinutes(30);

	/** The global entry cap by default. */
	public static final int DEFAULT_MAX_ENTRIES = 2_000;

	/** The per-principal entry cap by default. */
	public static final int DEFAULT_MAX_PER_PRINCIPAL = 100;

	/** The longest key accepted, in characters. */
	public static final int MAX_KEY_LENGTH = 128;

	private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]+");

	/** The principal that stands in for an unauthenticated caller. */
	private static final String ANONYMOUS = "anonymous";

	/**
	 * The answer to {@link #run(String, String, BulkRequest, Supplier)}.
	 *
	 * @param result The result: freshly produced, or the one recorded for this key.
	 * @param replayed <jk>true</jk> if the result was recorded earlier and the apply function did not run.
	 */
	public record Outcome(BulkResult result, boolean replayed) {}

	/** A request the ledger refuses to run. */
	public static final class Rejected extends RuntimeException {

		private static final long serialVersionUID = 1L;

		/** The key is missing, too long or has characters outside {@code [A-Za-z0-9._:-]}. */
		public static final int BAD_REQUEST = 400;

		/** A request with this key is still running. */
		public static final int CONFLICT = 409;

		/** The key was already used for a different request. */
		public static final int UNPROCESSABLE = 422;

		private final int status;

		Rejected(int status, String message) {
			super(message);
			this.status = status;
		}

		/**
		 * The HTTP status that fits the refusal.
		 *
		 * @return {@link #BAD_REQUEST}, {@link #CONFLICT} or {@link #UNPROCESSABLE}.
		 */
		public int status() {
			return status;
		}
	}

	private static final class Entry {
		final String principal;
		final String fingerprint;
		final Instant expiresAt;
		BulkResult result;   // may be null for a finished request; guarded by the ledger's monitor
		boolean done;        // false while in flight; guarded by the ledger's monitor

		Entry(String principal, String fingerprint, Instant expiresAt) {
			this.principal = principal;
			this.fingerprint = fingerprint;
			this.expiresAt = expiresAt;
		}
	}

	private Duration ttl = DEFAULT_TTL;
	private int maxEntries = DEFAULT_MAX_ENTRIES;
	private int maxPerPrincipal = DEFAULT_MAX_PER_PRINCIPAL;
	private Clock clock = Clock.systemUTC();

	/** Address to entry, in insertion order: the eldest is the first. */
	private final LinkedHashMap<String,Entry> entries = new LinkedHashMap<>();

	private BulkReplayLedger() {}

	/**
	 * Creates a ledger with the default limits.
	 *
	 * @return A new ledger.
	 */
	public static BulkReplayLedger create() {
		return new BulkReplayLedger();
	}

	/**
	 * @param value How long a key stays recorded.  Must be positive.
	 * @return This object.
	 */
	public synchronized BulkReplayLedger ttl(Duration value) {
		if (value == null || value.isNegative() || value.isZero())
			throw iaex("BulkReplayLedger ttl must be positive.");
		ttl = value;
		return this;
	}

	/**
	 * @param value The global entry cap.  Must be positive.
	 * @return This object.
	 */
	public synchronized BulkReplayLedger maxEntries(int value) {
		if (value < 1)
			throw iaex("BulkReplayLedger maxEntries must be positive.");
		maxEntries = value;
		return this;
	}

	/**
	 * @param value The per-principal entry cap.  Must be positive.
	 * @return This object.
	 */
	public synchronized BulkReplayLedger maxPerPrincipal(int value) {
		if (value < 1)
			throw iaex("BulkReplayLedger maxPerPrincipal must be positive.");
		maxPerPrincipal = value;
		return this;
	}

	/**
	 * @param value The clock, for tests.
	 * @return This object.
	 */
	public synchronized BulkReplayLedger clock(Clock value) {
		clock = reqnn("clock", value);
		return this;
	}

	/**
	 * Runs {@code apply} once per key, or replays the result it produced.
	 *
	 * @param principal The caller; <jk>null</jk> or blank means the shared {@code anonymous} caller.
	 * @param endpoint The endpoint the request is for, so one key text can be used on two endpoints.
	 * @param body The request.  Its {@link BulkRequest#idempotencyKey key} is required.
	 * @param apply The write.  Runs at most once per key, outside the ledger's lock.
	 * @return The result, and whether it was replayed.
	 * @throws Rejected If the key is invalid, still running, or already used for a different request.
	 */
	public Outcome run(String principal, String endpoint, BulkRequest body, Supplier<BulkResult> apply) {
		var key = validKey(body.idempotencyKey);
		var who = ib(principal) ? ANONYMOUS : principal;
		var address = who + '\u0000' + endpoint + '\u0000' + key;
		var fingerprint = fingerprint(body);

		var begun = begin(who, address, fingerprint);
		var mine = begun.entry();
		if (begun.replay())
			return new Outcome(resultOf(mine), true);

		BulkResult result;
		var finished = false;
		try {
			result = apply.get();
			finished = true;
		} finally {
			if (! finished)
				abandon(address, mine);  // apply threw: drop the entry so a retry can run, and let the throwable propagate
		}
		finish(mine, result);
		return new Outcome(result, false);
	}

	private record Begun(Entry entry, boolean replay) {}

	/** Records a new in-flight entry, or finds the finished one this request replays. */
	private synchronized Begun begin(String principal, String address, String fingerprint) {
		var now = clock.instant();
		entries.values().removeIf(e -> ! e.expiresAt.isAfter(now));
		var known = entries.get(address);
		if (known != null) {
			if (neq(known.fingerprint, fingerprint))
				throw new Rejected(Rejected.UNPROCESSABLE, "This key was already used for a different request");
			if (! known.done)
				throw new Rejected(Rejected.CONFLICT, "A request with this key is still running");
			return new Begun(known, true);
		}
		var mine = new Entry(principal, fingerprint, now.plus(ttl));
		entries.put(address, mine);
		while (count(principal) > maxPerPrincipal) {
			if (! evictOldest(principal))
				break;
		}
		while (entries.size() > maxEntries) {
			if (! evictOldest(null))
				break;
		}
		return new Begun(mine, false);
	}

	private synchronized BulkResult resultOf(Entry e) {
		return e.result;
	}

	private synchronized void finish(Entry mine, BulkResult result) {
		mine.result = result;
		mine.done = true;
	}

	private synchronized void abandon(String address, Entry mine) {
		entries.remove(address, mine);
	}

	private int count(String principal) {
		var n = 0;
		for (var e : entries.values())
			if (eq(e.principal, principal))
				n++;
		return n;
	}

	/**
	 * Drops the oldest finished entry, of one principal or (when <jk>null</jk>) of any.
	 *
	 * <p>
	 * An in-flight entry is never evicted, since a retry would then run the apply function a second time while the first
	 * still runs.  If every candidate is in flight, nothing is dropped and the cap is exceeded until one finishes.
	 *
	 * @return <jk>true</jk> if an entry was dropped.
	 */
	private boolean evictOldest(String principal) {
		var it = entries.values().iterator();
		while (it.hasNext()) {
			var e = it.next();
			if (e.done && (principal == null || eq(e.principal, principal))) {
				it.remove();
				return true;
			}
		}
		return false;
	}

	private static String validKey(String key) {
		if (ib(key))
			throw new Rejected(Rejected.BAD_REQUEST, "Missing 'idempotencyKey'");
		if (key.length() > MAX_KEY_LENGTH || ! KEY.matcher(key).matches())
			throw new Rejected(Rejected.BAD_REQUEST, "Invalid 'idempotencyKey': use 1 to " + MAX_KEY_LENGTH + " characters from A-Z a-z 0-9 . _ : -");
		return key;
	}

	private static String fingerprint(BulkRequest body) {
		var sb = new StringBuilder("ids:");
		if (body.ids != null)
			new TreeSet<>(body.ids).forEach(id -> sb.append(id.length()).append(':').append(id).append(','));
		sb.append("|fields:");
		canonical(sb, body.fields);
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);  // every JRE has SHA-256
		}
	}

	/** Appends a form of {@code o} that does not depend on map order, with a type tag so {@code "1"} and {@code 1} differ. */
	private static void canonical(StringBuilder sb, Object o) {
		if (o instanceof Map<?,?> m) {
			sb.append('{');
			new TreeMap<String,Object>(toStringKeys(m)).forEach((k, v) -> {
				sb.append(k.length()).append(':').append(k).append('=');
				canonical(sb, v);
				sb.append(',');
			});
			sb.append('}');
		} else if (o instanceof Collection<?> c) {
			sb.append('[');
			c.forEach(v -> {
				canonical(sb, v);
				sb.append(',');
			});
			sb.append(']');
		} else if (o == null) {
			sb.append("null");
		} else {
			var s = String.valueOf(o);
			sb.append(o.getClass().getSimpleName()).append('(').append(s.length()).append(':').append(s).append(')');
		}
	}

	private static Map<String,Object> toStringKeys(Map<?,?> m) {
		var out = new HashMap<String,Object>();
		m.forEach((k, v) -> out.put(String.valueOf(k), v));
		return out;
	}
}
