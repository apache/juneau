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

import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * An in-memory, per-process registry of {@link AsyncJob async jobs} &mdash; the single-process job store a future
 * async write variant runs on.
 *
 * <h2 class='section'>Single-process, by decision</h2>
 * <p>
 * Job state lives only in this object's heap, which is enough for a single-user loopback console and a documented
 * limitation for anything else: a process restart drops every in-flight job, exactly as a restart invalidates
 * every {@link org.apache.juneau.rest.server.filter.SynchronizerToken}.  There is deliberately no store abstraction.
 *
 * <h2 class='section'>The id is the capability; the caps are load-bearing</h2>
 * <p>
 * Each job is keyed by an unguessable {@value #CAPABILITY_BITS}-bit {@link SecureRandom} id
 * ({@value #CAPABILITY_BYTES} bytes, hex-encoded), matching
 * {@link org.apache.juneau.rest.server.filter.SynchronizerToken}'s width &mdash; the id <b>is</b> the stream's
 * access control.  {@link #get(String)} of an unknown id returns empty, so a miss is indistinguishable from
 * any other and the id space cannot be enumerated.
 * <p>
 * Because jobs keep running after the page navigates away and stream customer-adjacent content, the following
 * caps are enforced server-side and are security controls, not tuning knobs (a data-egress disclosure bound):
 * <ul class='spaced-list'>
 * 	<li>{@link #MAX_CONCURRENT_JOBS} concurrent (non-terminal) jobs &mdash; {@link #tryCreate()} refuses beyond it, and the
 * 		check-and-insert is atomic, so concurrent callers cannot overshoot it;
 * 	<li>{@link AsyncJobRegistry#HARD_TIMEOUT} hard per-job timeout &mdash; scheduled here and also swept by
 * 		{@link #sweepTimeouts()};
 * 	<li>{@link AsyncJob#maxOutputBytes()} of streamed output per job &mdash; enforced in {@link AsyncJob#progress};
 * 	<li>{@link AsyncJob#maxSubscribers()} concurrent subscribers per job &mdash; enforced in
 * 		{@link AsyncJob#acquireSubscriber()}.
 * </ul>
 *
 * <h2 class='section'>De-duplication by {@link IdempotencyKey}</h2>
 * <p>
 * {@link #tryCreate(IdempotencyKey)} / {@link #create(IdempotencyKey)} register a job under an idempotency key's
 * {@link IdempotencyKey#value() value}; submitting again with a key that is already registered returns the
 * <b>existing</b> job instead of creating a second one, so a double-click, an impatient re-submit or a browser retry
 * collapses to one job.  The lookup-or-create is atomic: concurrent submits with one key yield exactly one job.
 *
 * <p>
 * <b>A key whose job has finished replays that finished job</b> (the same replay-on-duplicate contract as
 * {@link IdempotencyKey}): the duplicate gets the terminal job and its {@link AsyncJob#result() result} back rather
 * than triggering a second run.  This holds for the job's retention window; once the terminal job is reaped from the
 * heap (see {@link #sweepTimeouts()}), its key is forgotten too, and the same key starts a fresh job.  A duplicate
 * never counts against {@link #MAX_CONCURRENT_JOBS}, since it creates nothing.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	AsyncJobRegistry <jv>registry</jv> = <jk>new</jk> AsyncJobRegistry();
 * 	IdempotencyKey <jv>key</jv> = IdempotencyKey.<jsm>mintSelfTargeted</jsm>(<js>"create"</js>);
 *
 * 	AsyncJob <jv>first</jv> = <jv>registry</jv>.create(<jv>key</jv>);
 * 	AsyncJob <jv>again</jv> = <jv>registry</jv>.create(<jv>key</jv>);  <jc>// Double-click: same job, nothing new started.</jc>
 * 	<jsm>assert</jsm> <jv>first</jv> == <jv>again</jv>;
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link AsyncJob}
 * 	<li class='jc'>{@link AsyncJobsMixin}
 * 	<li class='jc'>{@link IdempotencyKey}
 * 	<li class='jc'>{@link JobKeyLedger}
 * </ul>
 */
public final class AsyncJobRegistry implements AutoCloseable {

	/** Number of random bytes behind a capability id.  {@value #CAPABILITY_BITS} bits, matching {@code SynchronizerToken}. */
	public static final int CAPABILITY_BYTES = 32;

	/** Width of a capability id, in bits &mdash; well beyond the &ge;128-bit bar. */
	public static final int CAPABILITY_BITS = CAPABILITY_BYTES * 8;

	/** Maximum number of concurrent (non-terminal) jobs; {@link #tryCreate()} refuses beyond this. */
	public static final int MAX_CONCURRENT_JOBS = 8;

	/** Maximum number of concurrent subscribers per job (a reload plus one straggler). */
	public static final int MAX_SUBSCRIBERS_PER_JOB = 2;

	/** Maximum streamed output per job, in bytes (1 MiB); a data-egress bound, not only a heap bound. */
	public static final long MAX_OUTPUT_BYTES = 1024L * 1024L;

	/** Hard per-job timeout; caps how long triage keeps streaming customer-adjacent content. */
	public static final Duration HARD_TIMEOUT = Duration.ofSeconds(120);

	/** How long a terminal job is retained (for a page-reload re-attach) before it is reaped from the heap. */
	static final Duration RETENTION = Duration.ofSeconds(60);

	private final Map<String,AsyncJob> jobs = new ConcurrentHashMap<>();
	private final Map<String,AsyncJob> byKey = new ConcurrentHashMap<>();
	private final Object admission = new Object();
	private final SecureRandom random = new SecureRandom();
	private final Clock clock;
	private final Duration timeout;
	private final long maxOutputBytes;
	private final int maxSubscribers;
	private final ScheduledExecutorService scheduler;
	private final boolean ownsScheduler;

	/**
	 * Creates a registry with the production defaults: a system clock, the {@link #HARD_TIMEOUT} (120s) timeout,
	 * {@link #MAX_OUTPUT_BYTES} / {@link #MAX_SUBSCRIBERS_PER_JOB} caps, and a private daemon scheduler that enforces
	 * each job's hard timeout.
	 *
	 * <p>
	 * The 120s default is a disclosure bound for jobs that are not long-running agent dispatches.  Callers that need
	 * a longer bound (for example a Claude-length create) use {@link #AsyncJobRegistry(Duration)} rather than raising
	 * this global default.
	 * </p>
	 */
	public AsyncJobRegistry() {
		this(HARD_TIMEOUT);
	}

	/**
	 * Creates a registry with a caller-chosen hard per-job timeout and the production caps / scheduler.
	 *
	 * <p>
	 * Use this when a job may run longer than {@link #HARD_TIMEOUT} (120s).  The no-arg constructor keeps that
	 * default; this overload does not change it.
	 * </p>
	 *
	 * @param timeout The hard per-job timeout.  Must be a positive duration.
	 * @throws IllegalArgumentException If {@code timeout} is <jk>null</jk>, zero, or negative.
	 */
	public AsyncJobRegistry(Duration timeout) {
		this(Clock.systemUTC(), requirePositiveTimeout(timeout), MAX_OUTPUT_BYTES, MAX_SUBSCRIBERS_PER_JOB, defaultScheduler(), true);
	}

	/**
	 * Test/advanced constructor allowing an injected clock, timeout, caps and scheduler.
	 *
	 * @param clock The clock supplying job-creation and timeout-check instants.  Must not be <jk>null</jk>.
	 * @param timeout The hard per-job timeout.  Must be a positive duration.
	 * @param maxOutputBytes The per-job streamed-output cap, in bytes.
	 * @param maxSubscribers The per-job concurrent-subscriber cap.
	 * @param scheduler The scheduler that enforces each job's hard timeout, or <jk>null</jk> to rely solely on
	 * 	{@link #sweepTimeouts()} (used by deterministic tests).
	 */
	AsyncJobRegistry(Clock clock, Duration timeout, long maxOutputBytes, int maxSubscribers, ScheduledExecutorService scheduler) {
		this(clock, timeout, maxOutputBytes, maxSubscribers, scheduler, false);
	}

	private AsyncJobRegistry(Clock clock, Duration timeout, long maxOutputBytes, int maxSubscribers, ScheduledExecutorService scheduler, boolean ownsScheduler) {
		this.clock = reqnn("clock", clock);
		this.timeout = requirePositiveTimeout(timeout);
		this.maxOutputBytes = maxOutputBytes;
		this.maxSubscribers = maxSubscribers;
		this.scheduler = scheduler;
		this.ownsScheduler = ownsScheduler;
	}

	private static Duration requirePositiveTimeout(Duration timeout) {
		reqnn("timeout", timeout);
		if (timeout.isZero() || timeout.isNegative())
			throw iaex("AsyncJobRegistry timeout must be a positive duration, not %s.", timeout);
		return timeout;
	}

	private static ScheduledExecutorService defaultScheduler() {
		return Executors.newSingleThreadScheduledExecutor(r -> {
			var t = new Thread(r, "juneau-async-jobs");
			t.setDaemon(true);
			return t;
		});
	}

	/**
	 * Attempts to create and register a new job with a freshly-minted capability id.
	 *
	 * <p>
	 * Sweeps timeouts first (so a slot held only by an expired job is freed), then refuses when the running-job cap
	 * is already reached &mdash; an unbounded set of keep-running jobs would be unbounded egress of customer-adjacent
	 * content, so this refusal is load-bearing.
	 *
	 * @return The new job, or empty if {@link #MAX_CONCURRENT_JOBS} concurrent jobs are already running.
	 */
	public Optional<AsyncJob> tryCreate() {
		sweepTimeouts();
		return Optional.ofNullable(newJobIfRoom());
	}

	/**
	 * Attempts to create and register a new job that is already bound to the specified owner.
	 *
	 * <p>
	 * Behaves like {@link #tryCreate()}, except the owner is set <b>before</b> the job becomes visible to
	 * {@link #get(String)}, so no caller can observe the job without its owner (a job with no owner is reachable by its
	 * id alone).
	 *
	 * @param owner The principal name to bind the job to; <jk>null</jk> leaves it unbound, like {@link #tryCreate()}.
	 * @return The new job, or empty if {@link #MAX_CONCURRENT_JOBS} concurrent jobs are already running.
	 */
	public Optional<AsyncJob> tryCreateOwnedBy(String owner) {
		sweepTimeouts();
		return Optional.ofNullable(newJobIfRoom(owner, null));
	}

	/**
	 * Attempts to create and register a new owned job with its own hard timeout.
	 *
	 * <p>
	 * Behaves like {@link #tryCreateOwnedBy(String)}, except the job times out after {@code jobTimeout} instead of this
	 * registry's default.  The override is per job; other jobs keep the registry default.
	 *
	 * @param owner The principal name to bind the job to; <jk>null</jk> leaves it unbound.
	 * @param jobTimeout The hard timeout for this job, or <jk>null</jk> for the registry default.  Must be positive when set.
	 * @return The new job, or empty if {@link #MAX_CONCURRENT_JOBS} concurrent jobs are already running.
	 * @throws IllegalArgumentException If {@code jobTimeout} is zero or negative.
	 */
	public Optional<AsyncJob> tryCreateOwnedBy(String owner, Duration jobTimeout) {
		var t = jobTimeout == null ? null : requirePositiveTimeout(jobTimeout);
		sweepTimeouts();
		return Optional.ofNullable(newJobIfRoom(owner, t));
	}

	/**
	 * Atomically checks the running-job cap and registers a new job, or returns <jk>null</jk> when the cap is reached.
	 *
	 * <p>
	 * The check and the insert share {@link #admission}, so concurrent callers (unkeyed, or keyed with different keys)
	 * cannot all observe a free slot and overshoot {@link #MAX_CONCURRENT_JOBS}.  A slot is simply a non-terminal
	 * entry in {@link #jobs}, so there is no separate counter to release when a job settles, times out or is reaped.
	 * Lock order is key bucket ({@code byKey.compute}) then {@code admission}, never the reverse.
	 */
	private AsyncJob newJobIfRoom() {
		return newJobIfRoom(null, null);
	}

	private AsyncJob newJobIfRoom(String owner, Duration jobTimeout) {
		AsyncJob job;
		synchronized (admission) {
			if (runningCount() >= MAX_CONCURRENT_JOBS)
				return null;
			job = new AsyncJob(mintId(), clock.instant(), jobTimeout == null ? timeout : jobTimeout, maxOutputBytes, maxSubscribers);
			job.owner(owner);   // bound before the job becomes visible to get(...)
			jobs.put(job.id(), job);
		}
		scheduleTimeout(job);
		return job;
	}

	/**
	 * Creates and registers a new job, throwing when the concurrency cap is reached.
	 *
	 * @return The new job.
	 * @throws IllegalStateException If {@link #MAX_CONCURRENT_JOBS} concurrent jobs are already running.
	 */
	public AsyncJob create() {
		return tryCreate().orElseThrow(() -> new IllegalStateException(
			"Refusing to create an async job: the " + MAX_CONCURRENT_JOBS + "-concurrent-job cap is reached."));
	}

	/**
	 * Returns the job registered under the specified idempotency key, or atomically creates and registers one.
	 *
	 * <p>
	 * If the key's {@link IdempotencyKey#value() value} is already registered, the existing job is returned &mdash;
	 * running or finished (see the class Javadoc for the finished-key behavior) &mdash; and nothing new is created, so
	 * a duplicate is never refused by the concurrency cap.  Otherwise behaves like {@link #tryCreate()}.  Concurrent
	 * callers with one key observe exactly one job.
	 *
	 * @param key The idempotency key.  Must not be <jk>null</jk>.
	 * @return The existing or new job, or empty if the key is unregistered and {@link #MAX_CONCURRENT_JOBS} concurrent
	 * 	jobs are already running.
	 */
	public Optional<AsyncJob> tryCreate(IdempotencyKey key) {
		reqnn("key", key);
		sweepTimeouts();
		return Optional.ofNullable(byKey.compute(key.value(), (k, existing) -> {
			if (existing != null)
				return existing;
			return newJobIfRoom();
		}));
	}

	/**
	 * Returns the job registered under the specified idempotency key, or creates and registers one, throwing when the
	 * concurrency cap is reached.
	 *
	 * @param key The idempotency key.  Must not be <jk>null</jk>.
	 * @return The existing or new job.
	 * @throws IllegalStateException If the key is unregistered and {@link #MAX_CONCURRENT_JOBS} concurrent jobs are already running.
	 * @see #tryCreate(IdempotencyKey)
	 */
	public AsyncJob create(IdempotencyKey key) {
		return tryCreate(key).orElseThrow(() -> new IllegalStateException(
			"Refusing to create an async job: the " + MAX_CONCURRENT_JOBS + "-concurrent-job cap is reached."));
	}

	/**
	 * Looks up a job by its capability id.
	 *
	 * <p>
	 * An unknown id returns empty &mdash; a miss is indistinguishable from any other, so the unguessable id space
	 * cannot be enumerated.
	 *
	 * @param id The capability id.  Can be <jk>null</jk>/blank (returns empty).
	 * @return The job, or empty if no such id is registered.
	 */
	public Optional<AsyncJob> get(String id) {
		if (ib(id))
			return Optional.empty();
		return Optional.ofNullable(jobs.get(id));
	}

	/**
	 * Cancels the job with the given id (see {@link AsyncJob#cancel()}).
	 *
	 * @param id The capability id.  Can be <jk>null</jk>/blank.
	 * @return The (now terminal) job, or empty if no such id is registered.
	 */
	public Optional<AsyncJob> cancel(String id) {
		var job = get(id);
		job.ifPresent(AsyncJob::cancel);
		return job;
	}

	/** @return The number of concurrent (non-terminal) jobs currently registered. */
	public int runningCount() {
		var n = 0;
		for (var job : jobs.values())
			if (! job.isTerminal())
				n++;
		return n;
	}

	/** @return The total number of jobs currently registered (running plus retained-terminal). */
	public int size() { return jobs.size(); }

	/**
	 * Enforces the hard timeout on every job at the current clock instant and reaps terminal jobs past their
	 * retention window.  Called on every {@link #tryCreate()}, scheduled per-job by the private scheduler, and callable
	 * directly by deterministic tests (with a mutable clock) instead of waiting on wall time.
	 */
	public void sweepTimeouts() {
		var now = clock.instant();
		var reapBefore = now.minus(RETENTION);
		var it = jobs.values().iterator();
		while (it.hasNext()) {
			var job = it.next();
			job.enforceTimeout(now);
			if (job.isTerminal() && job.createdAt().isBefore(reapBefore)) {
				it.remove();
				byKey.values().remove(job);
			}
		}
	}

	private void scheduleTimeout(AsyncJob job) {
		if (scheduler == null)
			return;
		// Round up to the next millisecond past the deadline.  The scheduler may still fire on or a tick before it (timer
		// and clock granularity), and enforceTimeout only settles a job strictly past its deadline, so a task that fires
		// early re-arms itself rather than letting the job run past its hard timeout.
		var nanos = Duration.between(clock.instant(), job.deadline()).toNanos();
		var delay = Math.max(1L, nanos / 1_000_000L + 1L);
		try {
			scheduler.schedule(() -> {
				if (! job.enforceTimeout(clock.instant()) && ! job.isTerminal())
					scheduleTimeout(job);
			}, delay, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			// Scheduler shut down (registry closed); the sweep on the next tryCreate() still enforces the timeout.
		}
	}

	private String mintId() {
		var bytes = new byte[CAPABILITY_BYTES];
		random.nextBytes(bytes);
		return HexFormat.of().formatHex(bytes);
	}

	/** Shuts down the private scheduler (if this registry created one).  Registered jobs are left as-is. */
	@Override /* AutoCloseable */
	public void close() {
		if (ownsScheduler && scheduler != null)
			scheduler.shutdownNow();
	}
}
