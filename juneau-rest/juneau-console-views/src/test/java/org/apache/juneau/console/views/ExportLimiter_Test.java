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

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/** One running export per principal per table. */
@SuppressWarnings({
	"resource" // Leases are held on purpose to exercise the limiter; they own no external resource.
})
class ExportLimiter_Test extends TestBase {

	@Test void a01_secondAcquireForTheSamePrincipalAndTableIsRefusedUntilReleased() {
		var l = new ExportLimiter();
		var first = l.tryAcquire("alice", "orders").orElseThrow();
		assertTrue(l.tryAcquire("alice", "orders").isEmpty());
		first.close();
		assertTrue(l.tryAcquire("alice", "orders").isPresent());
	}

	@Test void a02_differentPrincipalOrTableIsIndependent() {
		var l = new ExportLimiter();
		l.tryAcquire("alice", "orders").orElseThrow();
		assertTrue(l.tryAcquire("bob", "orders").isPresent());
		assertTrue(l.tryAcquire("alice", "pets").isPresent());
	}

	@Test void a03_closeIsIdempotentAndCannotReleaseSomeoneElsesLease() {
		var l = new ExportLimiter();
		var first = l.tryAcquire("alice", "orders").orElseThrow();
		first.close();
		var second = l.tryAcquire("alice", "orders").orElseThrow();
		first.close();   // stale lease must not free the second one
		assertTrue(l.tryAcquire("alice", "orders").isEmpty());
		second.close();
		assertTrue(l.tryAcquire("alice", "orders").isPresent());
	}

	@Test void b01_nullPrincipalSharesOneAnonymousBucketPerTable() {
		var l = new ExportLimiter();
		l.tryAcquire(null, "orders").orElseThrow();
		assertTrue(l.tryAcquire(null, "orders").isEmpty());
		assertTrue(l.tryAcquire("alice", "orders").isPresent(), "a named principal is separate from the anonymous bucket");
		assertTrue(l.tryAcquire(null, "pets").isPresent());
	}

	@Test void b02_keyIsNotAmbiguousAcrossPrincipalAndTable() {
		var l = new ExportLimiter();
		l.tryAcquire("a:b", "c").orElseThrow();
		assertTrue(l.tryAcquire("a", "b:c").isPresent());
	}

	@Test void b03_aPrincipalNamedLikeTheAnonymousBucketIsStillSeparate() {
		var l = new ExportLimiter();
		l.tryAcquire(null, "orders").orElseThrow();
		assertTrue(l.tryAcquire("\u0000anonymous", "orders").isPresent());
	}

	@Test void c01_concurrentAcquiresAdmitExactlyOne() throws Exception {
		var l = new ExportLimiter();
		var admitted = new AtomicInteger();
		var pool = Executors.newFixedThreadPool(8);
		var latch = new CountDownLatch(1);
		var futures = new ArrayList<Future<?>>();
		for (var i = 0; i < 8; i++)
			futures.add(pool.submit(() -> {
				latch.await();
				l.tryAcquire("alice", "orders").ifPresent(x -> admitted.incrementAndGet());
				return null;
			}));
		latch.countDown();
		for (var f : futures)
			f.get();
		pool.shutdownNow();
		assertEquals(1, admitted.get());
	}
}
