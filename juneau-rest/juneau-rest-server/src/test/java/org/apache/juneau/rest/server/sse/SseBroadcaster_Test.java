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
package org.apache.juneau.rest.server.sse;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.junit.jupiter.api.*;

/**
 * Tests the subscriber limit of {@link SseBroadcaster}.
 */
@SuppressWarnings({
	"resource" // Subscriptions are intentionally left open to fill the subscriber limit.
})
class SseBroadcaster_Test {

	@Test void a01_subscribeUpToLimit() {
		var b = new SseBroadcaster(8, 2);
		assertDoesNotThrow(() -> b.subscribe("a"));
		assertDoesNotThrow(() -> b.subscribe("b"));
	}

	@Test void a02_subscribePastLimitFails() {
		var b = new SseBroadcaster(8, 2);
		b.subscribe("a");
		b.subscribe("b");
		assertThrows(IllegalStateException.class, () -> b.subscribe("c"));
	}

	@Test void a03_replacingExistingIdAllowedAtLimit() {
		var b = new SseBroadcaster(8, 2);
		var first = b.subscribe("a");
		b.subscribe("b");
		var second = b.subscribe("a");
		assertNotSame(first, second);
		assertTrue(first.isClosed());
		assertFalse(second.isClosed());
	}

	@Test void a04_closedSubscriberFreesSlot() {
		var b = new SseBroadcaster(8, 1);
		var a = b.subscribe("a");
		a.close();
		assertDoesNotThrow(() -> b.subscribe("b"));
	}

	@Test void a05_invalidLimitRejected() {
		assertThrows(IllegalArgumentException.class, () -> new SseBroadcaster(8, 0));
	}

	@Test void a06_defaultLimitIsPositive() {
		assertTrue(SseBroadcaster.DEFAULT_MAX_SUBSCRIBERS > 0);
		assertDoesNotThrow(() -> SseBroadcaster.create().subscribe("x"));
	}

	@Test void a07_concurrentSubscribesRespectLimit() throws Exception {
		var limit = 5;
		var b = new SseBroadcaster(8, limit);
		var pool = Executors.newFixedThreadPool(16);
		var accepted = new AtomicInteger();
		try {
			var start = new CountDownLatch(1);
			var futures = new ArrayList<Future<?>>();
			for (var i = 0; i < 64; i++) {
				var id = "s" + i;
				futures.add(pool.submit(() -> {
					start.await();
					try {
						b.subscribe(id);
						accepted.incrementAndGet();
					} catch (@SuppressWarnings("unused") IllegalStateException e) {
						// Expected once the limit is reached.
					}
					return null;
				}));
			}
			start.countDown();
			for (var f : futures)
				f.get(10, TimeUnit.SECONDS);
		} finally {
			pool.shutdownNow();
		}
		assertEquals(limit, accepted.get());
	}
}
