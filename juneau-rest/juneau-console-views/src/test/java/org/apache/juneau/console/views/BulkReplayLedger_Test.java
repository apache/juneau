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

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * {@link BulkReplayLedger}: run once per key, replay, scoping, fingerprint, in-flight refusal, expiry, caps and key checks.
 */
class BulkReplayLedger_Test extends TestBase {

	/** A clock the test moves by hand. */
	private static final class StepClock extends Clock {
		Instant now = Instant.parse("2026-12-30T00:00:00Z");
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { return now; }
	}

	private static BulkRequest req(String key, String...ids) {
		var r = new BulkRequest();
		r.idempotencyKey = key;
		r.ids = new ArrayList<>(List.of(ids));
		return r;
	}

	private static BulkResult ok(String...ids) {
		return BulkResult.create().succeeded(ids).build();
	}

	private static int rejectedStatus(Runnable r) {
		return assertThrows(BulkReplayLedger.Rejected.class, r::run).status();
	}

	@Test void a01_secondRequestReplaysAndApplyRunsOnce() {
		var l = BulkReplayLedger.create();
		var runs = new AtomicInteger();
		var first = l.run("ann", "x", req("k1", "1", "2"), () -> { runs.incrementAndGet(); return ok("1", "2"); });
		var second = l.run("ann", "x", req("k1", "1", "2"), () -> { runs.incrementAndGet(); return ok(); });
		assertFalse(first.replayed());
		assertTrue(second.replayed());
		assertSame(first.result(), second.result());
		assertEquals(1, runs.get());
	}

	@Test void a02_idOrderAndDuplicatesDoNotChangeTheRequest() {
		var l = BulkReplayLedger.create();
		l.run("ann", "x", req("k1", "1", "2"), () -> ok("1", "2"));
		assertTrue(l.run("ann", "x", req("k1", "2", "1", "2"), () -> ok()).replayed());
	}

	@Test void a03_fieldsAreAPartOfTheRequestAndTheirOrderIsNot() {
		var l = BulkReplayLedger.create();
		var a = req("k1", "1");
		a.fields = new LinkedHashMap<>();
		a.fields.put("owner", "rep02");
		a.fields.put("stage", "LOST");
		l.run("ann", "x", a, () -> ok("1"));

		var same = req("k1", "1");
		same.fields = new LinkedHashMap<>();
		same.fields.put("stage", "LOST");
		same.fields.put("owner", "rep02");
		assertTrue(l.run("ann", "x", same, () -> ok()).replayed());

		var other = req("k1", "1");
		other.fields = Map.of("owner", "rep03", "stage", "LOST");
		assertEquals(BulkReplayLedger.Rejected.UNPROCESSABLE, rejectedStatus(() -> l.run("ann", "x", other, () -> ok())));
	}

	@Test void a04_sameKeyOtherIdsIs422() {
		var l = BulkReplayLedger.create();
		l.run("ann", "x", req("k1", "1"), () -> ok("1"));
		assertEquals(BulkReplayLedger.Rejected.UNPROCESSABLE, rejectedStatus(() -> l.run("ann", "x", req("k1", "2"), () -> ok("2"))));
	}

	@Test void a05_otherPrincipalOrEndpointIsAnIndependentEntry() {
		var l = BulkReplayLedger.create();
		var runs = new AtomicInteger();
		l.run("ann", "x", req("k1", "1"), () -> { runs.incrementAndGet(); return ok("1"); });
		assertFalse(l.run("bob", "x", req("k1", "1"), () -> { runs.incrementAndGet(); return ok("1"); }).replayed());
		assertFalse(l.run("ann", "y", req("k1", "1"), () -> { runs.incrementAndGet(); return ok("1"); }).replayed());
		assertEquals(3, runs.get());
	}

	@Test void a06_aNullOrBlankPrincipalIsOneSharedCaller() {
		var l = BulkReplayLedger.create();
		l.run(null, "x", req("k1", "1"), () -> ok("1"));
		assertTrue(l.run(" ", "x", req("k1", "1"), () -> ok()).replayed());
	}

	@Test void b01_aThrowingApplyClearsTheEntry() {
		var l = BulkReplayLedger.create();
		var body = req("k1", "1");
		assertThrows(IllegalStateException.class, () -> l.run("ann", "x", body, () -> { throw new IllegalStateException("boom"); }));
		var again = l.run("ann", "x", body, () -> ok("1"));
		assertFalse(again.replayed());
	}

	@Test void b02_aSecondThreadWhileTheFirstRunsGets409AndApplyRunsOnce() throws Exception {
		var l = BulkReplayLedger.create();
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var runs = new AtomicInteger();
		var pool = Executors.newSingleThreadExecutor();
		try {
			var first = pool.submit(() -> l.run("ann", "x", req("k1", "1"), () -> {
				runs.incrementAndGet();
				entered.countDown();
				await(release);
				return ok("1");
			}));
			assertTrue(entered.await(10, TimeUnit.SECONDS));
			assertEquals(BulkReplayLedger.Rejected.CONFLICT, rejectedStatus(() -> l.run("ann", "x", req("k1", "1"), () -> { runs.incrementAndGet(); return ok(); })));
			release.countDown();
			assertFalse(first.get(10, TimeUnit.SECONDS).replayed());
			assertTrue(l.run("ann", "x", req("k1", "1"), () -> ok()).replayed());
			assertEquals(1, runs.get());
		} finally {
			release.countDown();
			pool.shutdownNow();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	@Test void b03_aNullResultIsReplayedNotConflict() {
		var l = BulkReplayLedger.create();
		var runs = new AtomicInteger();
		var body = req("k1", "1");
		l.run("ann", "x", body, () -> { runs.incrementAndGet(); return null; });
		var again = l.run("ann", "x", body, () -> { runs.incrementAndGet(); return ok(); });
		assertTrue(again.replayed());
		assertNull(again.result());
		assertEquals(1, runs.get());
	}

	@Test void b04_anInFlightEntryIsNeverEvictedByTheCap() throws Exception {
		var l = BulkReplayLedger.create().maxEntries(1);
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var runs = new AtomicInteger();
		var pool = Executors.newSingleThreadExecutor();
		try {
			var first = pool.submit(() -> l.run("ann", "x", req("k1", "1"), () -> {
				runs.incrementAndGet();
				entered.countDown();
				await(release);
				return ok("1");
			}));
			assertTrue(entered.await(10, TimeUnit.SECONDS));
			l.run("bob", "x", req("k2", "2"), () -> ok("2"));   // would have evicted k1 before the fix
			var retry = req("k1", "1");
			assertEquals(BulkReplayLedger.Rejected.CONFLICT, rejectedStatus(() -> l.run("ann", "x", retry, () -> { runs.incrementAndGet(); return ok(); })));
			release.countDown();
			first.get(10, TimeUnit.SECONDS);
			assertEquals(1, runs.get());
		} finally {
			release.countDown();
			pool.shutdownNow();
		}
	}

	@Test void c01_anEntryExpiresAfterTheTtl() {
		var clock = new StepClock();
		var l = BulkReplayLedger.create().clock(clock).ttl(Duration.ofMinutes(30));
		l.run("ann", "x", req("k1", "1"), () -> ok("1"));
		clock.now = clock.now.plus(Duration.ofMinutes(29));
		assertTrue(l.run("ann", "x", req("k1", "1"), () -> ok()).replayed());
		clock.now = clock.now.plus(Duration.ofMinutes(2));
		assertFalse(l.run("ann", "x", req("k1", "1"), () -> ok("1")).replayed());
	}

	@Test void c02_theGlobalCapEvictsTheOldest() {
		var l = BulkReplayLedger.create().maxEntries(2);
		l.run("a", "x", req("k1", "1"), () -> ok("1"));
		l.run("b", "x", req("k2", "1"), () -> ok("1"));
		l.run("c", "x", req("k3", "1"), () -> ok("1"));
		assertFalse(l.run("a", "x", req("k1", "1"), () -> ok("1")).replayed(), "k1 was the oldest");
		assertTrue(l.run("c", "x", req("k3", "1"), () -> ok()).replayed());
	}

	@Test void c03_thePrincipalCapEvictsThatPrincipalsOldestOnly() {
		var l = BulkReplayLedger.create().maxPerPrincipal(2);
		l.run("ann", "x", req("k1", "1"), () -> ok("1"));
		l.run("bob", "x", req("b1", "1"), () -> ok("1"));
		l.run("ann", "x", req("k2", "1"), () -> ok("1"));
		l.run("ann", "x", req("k3", "1"), () -> ok("1"));
		assertTrue(l.run("bob", "x", req("b1", "1"), () -> ok()).replayed(), "bob is under his cap");
		assertTrue(l.run("ann", "x", req("k3", "1"), () -> ok()).replayed());
		assertFalse(l.run("ann", "x", req("k1", "1"), () -> ok("1")).replayed(), "ann's oldest was evicted");
	}

	@Test void d01_keyChecks() {
		var l = BulkReplayLedger.create();
		for (var bad : new String[] {null, "", "  ", "a b", "k/1", "é", "x".repeat(129)})
			assertEquals(BulkReplayLedger.Rejected.BAD_REQUEST, rejectedStatus(() -> l.run("ann", "x", req(bad, "1"), () -> ok())), String.valueOf(bad));
		assertFalse(l.run("ann", "x", req("x".repeat(128), "1"), () -> ok("1")).replayed());
		assertFalse(l.run("ann", "x", req("A-z_0.9:1", "1"), () -> ok("1")).replayed());
	}

	@Test void d02_aMissingKeyMessageNamesTheField() {
		var e = assertThrows(BulkReplayLedger.Rejected.class, () -> BulkReplayLedger.create().run("ann", "x", req(null, "1"), () -> ok()));
		assertEquals("Missing 'idempotencyKey'", e.getMessage());
	}

	@Test void e01_limitsMustBePositive() {
		var l = BulkReplayLedger.create();
		assertThrows(IllegalArgumentException.class, () -> l.ttl(Duration.ZERO));
		assertThrows(IllegalArgumentException.class, () -> l.maxEntries(0));
		assertThrows(IllegalArgumentException.class, () -> l.maxPerPrincipal(0));
	}
}
