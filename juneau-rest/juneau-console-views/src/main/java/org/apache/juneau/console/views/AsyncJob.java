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

import static java.nio.charset.StandardCharsets.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.*;

import org.apache.juneau.console.views.ActionResult.*;

/**
 * A single in-memory, one-shot async job &mdash; the streamed-progress + terminal-result unit of a future async write
 * variant.
 *
 * <h2 class='section'>The stream URL IS the capability</h2>
 * <p>
 * A job is addressed by its {@link #id() id}, an unguessable {@value AsyncJobRegistry#CAPABILITY_BITS}-bit
 * {@link java.security.SecureRandom} token minted by the {@link AsyncJobRegistry}, matching
 * {@link org.apache.juneau.rest.server.filter.SynchronizerToken}'s bar.  Because a browser {@code EventSource}
 * constructor cannot set an {@code X-Csrf-Token} header and cookies are unsound on a loopback port, the SSE GET that
 * streams a job's progress is Host-checked at the boundary and <b>capability-gated by the unguessability of the
 * id</b> &mdash; there is no session cookie and no token-on-GET.  Consequently the id is a secret:
 * {@link #toString()} never renders it.
 *
 * <h2 class='section'>Server-side hard limits (a data-egress disclosure bound)</h2>
 * <p>
 * A job caps its own streamed output at {@link #maxOutputBytes} bytes and terminates itself when that is exceeded,
 * and it terminates itself once past its {@link #deadline() hard-timeout deadline}.  Both are enforced <b>here</b>,
 * server-side &mdash; a client cannot be trusted to cancel &mdash; and both are disclosure bounds, not only heap
 * bounds: they cap how long, and how much, customer-adjacent triage content is streamed.  The number of concurrent
 * subscribers is capped at {@link #maxSubscribers} (a browser reload plus one straggler), enforced through
 * {@link #acquireSubscriber()} / {@link #releaseSubscriber()}.
 *
 * <h2 class='section'>Progress buffer and resume</h2>
 * <p>
 * Progress events are kept, in order, for the job's whole life (bounded by the output cap) and are never trimmed, so
 * the position of an event never changes: {@code events[i]} is streamed with SSE id {@code i+1}.  A subscriber that
 * reconnects with a {@code Last-Event-ID} resumes exactly after the last event it saw; a fresh subscriber is
 * live-only (see {@link #resumeCursor(String)}).
 *
 * <h2 class='section'>Terminal outcomes reuse the frozen {@link ActionResult} contract</h2>
 * <p>
 * A job settles exactly once, to an {@link ActionResult}: a producer-supplied {@link #complete(ActionResult)
 * success/failure/refusal/unknown}, a {@link #cancel() cancellation} (distinguishing {@link Outcome#CANCELLED
 * cancelled} from {@link Outcome#CANCELLED_AFTER_EFFECT cancelled-after-effect} via
 * {@link #markEffectStarted()}), an output-limit termination, or a timeout.  The reserved async outcomes are read
 * off the frozen {@link Outcome} enum via its public {@code outcome} field &mdash; this contract is reused, never
 * re-versioned.
 *
 * <h2 class='section'>Notes:</h2><ul>
 * 	<li class='note'>This class is thread-safe: a producer thread appends progress and settles the job while
 * 		subscriber threads drain it through {@link #awaitUpdate(int, Duration)}.
 * </ul>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link AsyncJobRegistry}
 * 	<li class='jc'>{@link AsyncJobsMixin}
 * 	<li class='jc'>{@link ActionResult}
 * </ul>
 */
public final class AsyncJob {

	/** A resume value after trimming: 1 to 10 ASCII digits (so {@link Long#parseLong(String)} cannot overflow). */
	private static final Pattern RESUME_VALUE = Pattern.compile("\\d{1,10}");

	/**
	 * Bytes charged toward the output cap for every progress event, on top of its payload.  Without it an empty
	 * event would cost nothing and a producer could grow the event buffer without bound; with it the event count is
	 * bounded by {@link #maxOutputBytes} (roughly one event per byte at worst).
	 */
	static final long EVENT_OVERHEAD_BYTES = 1;

	private final String id;
	private final Instant createdAt;
	private final Duration timeout;
	private final long maxOutputBytes;
	private final int maxSubscribers;

	private final Object lock = new Object();
	private final List<String> events = new ArrayList<>();
	private final List<Runnable> settledHooks = new ArrayList<>();
	private long outputBytes;
	private long chargedBytes;   // Payload plus per-event overhead; what the cap is enforced against.
	private boolean effectStarted;
	private int subscribers;
	private ActionResult result;   // Non-null iff terminal; the single settled outcome.
	private final AtomicReference<String> owner = new AtomicReference<>();   // The principal name bound to this job, or null when the job is not bound to a caller.

	/**
	 * Constructor.
	 *
	 * @param id The unguessable capability id.  Must not be <jk>null</jk> or blank.
	 * @param createdAt The instant the job was created (for the hard-timeout deadline).  Must not be <jk>null</jk>.
	 * @param timeout The hard timeout after which the job self-terminates.  Must not be <jk>null</jk>.
	 * @param maxOutputBytes The maximum number of streamed output bytes before the job self-terminates.
	 * @param maxSubscribers The maximum number of concurrent subscribers.
	 */
	AsyncJob(String id, Instant createdAt, Duration timeout, long maxOutputBytes, int maxSubscribers) {
		this.id = reqnn("id", id);
		this.createdAt = reqnn("createdAt", createdAt);
		this.timeout = reqnn("timeout", timeout);
		this.maxOutputBytes = maxOutputBytes;
		this.maxSubscribers = maxSubscribers;
	}

	/**
	 * The unguessable capability id &mdash; the whole of the job's access control (see the class javadoc).
	 *
	 * @return The id.  Never <jk>null</jk> or blank.
	 */
	public String id() { return id; }

	/**
	 * Binds the job to the principal that started it.
	 *
	 * <p>
	 * Once bound, {@link AsyncJobsMixin} serves the stream and the cancel endpoint only to the same principal; any other
	 * caller is answered {@code 404}, the same as an unknown id.  A job with no owner stays reachable by its id alone.
	 *
	 * @param principalName The principal name.  <jk>null</jk> leaves the job unbound.
	 * @return This object.
	 */
	public AsyncJob owner(String principalName) {
		owner.set(principalName);
		return this;
	}

	/** @return The principal name this job is bound to, or <jk>null</jk> when it is not bound to a caller. */
	public String owner() { return owner.get(); }

	/** @return The instant this job was created. */
	public Instant createdAt() { return createdAt; }

	/** @return The instant past which this job self-terminates on the next timeout check. */
	public Instant deadline() { return createdAt.plus(timeout); }

	/** @return The total number of streamed output bytes so far. */
	public long outputBytes() { synchronized (lock) { return outputBytes; } }

	/** @return The maximum streamed output bytes before self-termination. */
	public long maxOutputBytes() { return maxOutputBytes; }

	/** @return The maximum number of concurrent subscribers. */
	public int maxSubscribers() { return maxSubscribers; }

	/**
	 * Appends a progress event.
	 *
	 * <p>
	 * A no-op once the job is terminal.  Enforces the server-side output cap: if this event would push the total
	 * over {@link #maxOutputBytes}, the job is instead terminated with a {@link Outcome#FAILURE failure} carrying an
	 * {@code app:output-limit-exceeded} message and the event is dropped &mdash; the cap is a data-egress bound, so
	 * the excess content is never streamed.
	 *
	 * <p>
	 * Each event is charged its UTF-8 payload size plus a fixed {@value #EVENT_OVERHEAD_BYTES}-byte overhead toward
	 * the cap, so empty events cannot grow the buffer without bound.  {@link #outputBytes()} still reports payload
	 * bytes only.
	 *
	 * @param text The progress text.  Must not be <jk>null</jk>.
	 * @return <jk>true</jk> if the event was appended; <jk>false</jk> if the job was already terminal or the output
	 * 	cap was hit (which itself terminates the job).
	 */
	public boolean progress(String text) {
		reqnn("text", text);
		List<Runnable> hooks;
		synchronized (lock) {
			if (result != null)
				return false;
			var add = (long) text.getBytes(UTF_8).length;
			var charge = add + EVENT_OVERHEAD_BYTES;
			if (chargedBytes + charge > maxOutputBytes) {
				hooks = settle(ActionResult.failure().message("app:output-limit-exceeded"));
			} else {
				outputBytes += add;
				chargedBytes += charge;
				events.add(text);
				lock.notifyAll();
				return true;
			}
		}
		hooks.forEach(AsyncJob::runHook);
		return false;
	}

	/**
	 * Marks that this job's outbound effect has begun, so a subsequent {@link #cancel()} settles to
	 * {@link Outcome#CANCELLED_AFTER_EFFECT cancelled-after-effect} rather than {@link Outcome#CANCELLED cancelled}
	 * (the two are different outcomes and must not be collapsed).  A no-op once terminal.
	 *
	 * <p>
	 * The mark and the terminal check share one lock acquisition with {@link #cancel()} and
	 * {@link #enforceTimeout(Instant)}, so a producer that starts its effect only when this returns <jk>true</jk> can
	 * never start it on a job that has already been cancelled or timed out.
	 *
	 * @return <jk>true</jk> if the job is still running and is now marked; <jk>false</jk> if it was already terminal, in
	 * 	which case the producer must not start the effect.
	 */
	public boolean markEffectStarted() {
		synchronized (lock) {
			if (result != null)
				return false;
			effectStarted = true;
			return true;
		}
	}

	/** @return Whether the outbound effect has begun (see {@link #markEffectStarted()}). */
	public boolean effectStarted() { synchronized (lock) { return effectStarted; } }

	/**
	 * Settles the job to a producer-supplied terminal result (success/failure/refusal/unknown).
	 *
	 * @param value The terminal result.  Must not be <jk>null</jk>.
	 * @return <jk>true</jk> if this call settled the job; <jk>false</jk> if it was already terminal (first settle
	 * 	wins).
	 */
	public boolean complete(ActionResult value) {
		reqnn("value", value);
		List<Runnable> hooks;
		synchronized (lock) {
			if (result != null)
				return false;
			hooks = settle(value);
		}
		hooks.forEach(AsyncJob::runHook);
		return true;
	}

	/**
	 * Cancels the job, settling it to {@link Outcome#CANCELLED cancelled} &mdash; or
	 * {@link Outcome#CANCELLED_AFTER_EFFECT cancelled-after-effect} when {@link #markEffectStarted()} was called
	 * first.  Enforced server-side; a client cannot be trusted to stop the work itself.
	 *
	 * @return <jk>true</jk> if this call settled the job; <jk>false</jk> if it was already terminal.
	 */
	public boolean cancel() {
		List<Runnable> hooks;
		synchronized (lock) {
			if (result != null)
				return false;
			hooks = settle(cancelledResult(effectStarted));
		}
		hooks.forEach(AsyncJob::runHook);
		return true;
	}

	/**
	 * Terminates the job if it is past its {@link #deadline() hard-timeout deadline}, settling it to a non-optimistic
	 * {@link Outcome#UNKNOWN unknown} &mdash; the effect may or may not have completed in the time cut off.  This is
	 * the server-side timeout enforcement: it bounds both heap and, as a data-egress disclosure bound, how
	 * long triage keeps streaming customer-adjacent content.
	 *
	 * @param now The current instant.  Must not be <jk>null</jk>.
	 * @return <jk>true</jk> if this call timed the job out; <jk>false</jk> if it was already terminal or not yet past
	 * 	its deadline.
	 */
	public boolean enforceTimeout(Instant now) {
		reqnn("now", now);
		List<Runnable> hooks;
		synchronized (lock) {
			if (result != null || ! now.isAfter(deadline()))
				return false;
			hooks = settle(ActionResult.unknown().message("app:hard-timeout-exceeded"));
		}
		hooks.forEach(AsyncJob::runHook);
		return true;
	}

	/** @return Whether the job has settled to a terminal result. */
	public boolean isTerminal() { synchronized (lock) { return result != null; } }

	/** @return The terminal result, or <jk>null</jk> if the job is still running. */
	public ActionResult result() { synchronized (lock) { return result; } }

	/** @return The number of progress events buffered so far. */
	public int eventCount() { synchronized (lock) { return events.size(); } }

	/**
	 * Snapshots the progress events at or after {@code fromIndex}.
	 *
	 * <p>
	 * Not the stream's resume path: this answers empty for an out-of-range index, whereas a past-the-end resume value
	 * is refused (see {@link #resumeCursor(String)}).
	 *
	 * @param fromIndex The zero-based index to start from.
	 * @return A copy of the events from {@code fromIndex} onward (empty if none/out of range).
	 */
	public List<String> eventsFrom(int fromIndex) {
		synchronized (lock) {
			if (fromIndex < 0 || fromIndex >= events.size())
				return List.of();
			return List.copyOf(events.subList(fromIndex, events.size()));
		}
	}

	/**
	 * Resolves the zero-based stream start position from a raw resume value (an SSE {@code Last-Event-ID} or the
	 * {@code lastEventId} query parameter, already chosen by the caller).
	 *
	 * <p>
	 * Progress event {@code events[i]} is always streamed with SSE id {@code i+1}, so a resume value {@code k} means
	 * "events {@code 0..k-1} were delivered" and the stream continues at {@code events[k]}.  The value is trimmed of
	 * SP/HTAB, must then match {@code ^[0-9]{1,10}$} (so {@code +1}, {@code -1}, {@code 1e2}, {@code 0x2} and the
	 * like are refused before any parsing) and must not be past the end of the buffer.  A <jk>null</jk> or empty value
	 * is a fresh attach: the current event count, so only progress produced from now on is streamed.
	 *
	 * <p>
	 * Runs under the job lock, so the bound cannot race {@link #progress(String)}.
	 *
	 * @param value The raw resume value, or <jk>null</jk> if none was supplied.
	 * @return The cursor to pass to {@link #awaitUpdate(int, Duration)}.
	 * @throws IllegalArgumentException If the value is malformed or past the end of the buffered events.
	 */
	int resumeCursor(String value) {
		var v = value == null ? "" : trimOws(value);
		synchronized (lock) {
			var size = events.size();
			if (v.isEmpty())
				return size;
			if (! RESUME_VALUE.matcher(v).matches())
				throw iaex("Malformed resume value '%s'.", v);
			var k = Long.parseLong(v);
			if (k > size)
				throw iaex("Resume value %s is past the end of the job's %s buffered events.", v, size);
			return (int) k;
		}
	}

	/** Trims HTTP optional whitespace (SP and HTAB only) from both ends. */
	static String trimOws(String value) {
		var b = 0;
		var e = value.length();
		while (b < e && isOws(value.charAt(b)))
			b++;
		while (e > b && isOws(value.charAt(e - 1)))
			e--;
		return value.substring(b, e);
	}

	private static boolean isOws(char c) {
		return c == ' ' || c == '\t';
	}

	/**
	 * Blocks until there is a progress event at or after {@code fromIndex}, or the job is terminal, or {@code timeout}
	 * elapses &mdash; then returns whichever is available.
	 *
	 * <p>
	 * A terminal job returns immediately with any remaining buffered events plus its terminal result, so a single
	 * subscriber loop drains a completed (or re-attached) job in one pass.
	 *
	 * @param fromIndex The zero-based index the caller has already consumed up to.
	 * @param timeout The maximum time to wait for a new event.  Must not be <jk>null</jk>.
	 * @return The new events (possibly empty) and the terminal result (<jk>null</jk> while still running).
	 */
	public Update awaitUpdate(int fromIndex, Duration timeout) {
		reqnn("timeout", timeout);
		var deadlineNanos = System.nanoTime() + Math.max(0L, timeout.toNanos());
		synchronized (lock) {
			while (true) {
				if (fromIndex < events.size() || result != null) {
					var newEvents = fromIndex < events.size()
						? List.copyOf(events.subList(Math.max(0, fromIndex), events.size()))
						: List.<String>of();
					return new Update(newEvents, result);
				}
				var remaining = deadlineNanos - System.nanoTime();
				if (remaining <= 0L)
					return new Update(List.of(), null);
				try {
					lock.wait(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return new Update(List.of(), result);
				}
			}
		}
	}

	/**
	 * Attempts to register a subscriber, enforcing the {@link #maxSubscribers} cap.
	 *
	 * @return <jk>true</jk> if a subscriber slot was acquired; <jk>false</jk> if the cap is already reached.
	 */
	public boolean acquireSubscriber() {
		synchronized (lock) {
			if (subscribers >= maxSubscribers)
				return false;
			subscribers++;
			return true;
		}
	}

	/** Releases a subscriber slot previously acquired via {@link #acquireSubscriber()}. */
	public void releaseSubscriber() {
		synchronized (lock) {
			if (subscribers > 0)
				subscribers--;
		}
	}

	/** @return The current number of registered subscribers. */
	public int subscriberCount() { synchronized (lock) { return subscribers; } }

	/**
	 * Settles the terminal result and wakes every waiting subscriber.  Caller must hold {@link #lock}.
	 *
	 * @param value The terminal result.
	 * @return The hooks to run once the caller has released {@link #lock}.
	 */
	private List<Runnable> settle(ActionResult value) {
		result = value;
		var toRun = List.copyOf(settledHooks);
		settledHooks.clear();
		synchronized (lock) {   // Re-entrant: callers already hold it; stated here so the monitor requirement is explicit.
			lock.notifyAll();
		}
		return toRun;
	}

	/**
	 * Registers a hook that runs once when the job settles (cancel, timeout, output cap or producer completion).
	 *
	 * <p>
	 * Runs immediately on the calling thread if the job is already terminal.  Hooks run on the settling thread and
	 * must be quick and non-blocking; an exception from a hook is swallowed so it cannot keep the job from settling.
	 *
	 * @param hook The hook.  Must not be <jk>null</jk>.
	 */
	void onSettled(Runnable hook) {
		reqnn("hook", hook);
		var runNow = false;
		synchronized (lock) {
			if (result != null)
				runNow = true;
			else
				settledHooks.add(hook);
		}
		if (runNow)
			runHook(hook);
	}

	@SuppressWarnings({
		"java:S1181" // Catch Throwable: a failing hook must never prevent the job from settling.
	})
	private static void runHook(Runnable hook) {
		try {
			hook.run();
		} catch (Throwable t) {
			// Ignored: hooks are best-effort.
		}
	}

	/** Builds a terminal {@link ActionResult} for a cancellation, reusing the frozen contract's reserved outcomes. */
	private static ActionResult cancelledResult(boolean afterEffect) {
		var r = new ActionResult();
		r.outcome = (afterEffect ? Outcome.CANCELLED_AFTER_EFFECT : Outcome.CANCELLED).wire();
		return r;
	}

	/**
	 * Returns a description that does <b>not</b> include the capability id.
	 *
	 * <p>
	 * The id is the stream's whole access control (see the class javadoc); a bean-dumping logger or debug view that
	 * stringified it would write a live capability somewhere it can be read back and used to attach to the stream.
	 *
	 * @return A value-free description.
	 */
	@Override /* Object */
	public String toString() {
		return "AsyncJob(id=<redacted>,terminal=" + isTerminal() + ")";
	}

	/**
	 * The result of {@link AsyncJob#awaitUpdate(int, Duration)}: the newly-available progress events and the terminal
	 * result (<jk>null</jk> while the job is still running).
	 *
	 * @param events The new progress events since the caller's cursor.  Never <jk>null</jk>.
	 * @param result The terminal result, or <jk>null</jk> if the job is still running.
	 */
	public record Update(List<String> events, ActionResult result) {}
}
