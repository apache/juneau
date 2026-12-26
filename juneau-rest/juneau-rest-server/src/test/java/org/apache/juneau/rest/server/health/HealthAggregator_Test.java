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
package org.apache.juneau.rest.server.health;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.junit.jupiter.api.*;

class HealthAggregator_Test {

	@Test void a01_hungProbeIsNotStartedAgain() {
		var started = new AtomicInteger();
		var release = new CountDownLatch(1);
		HealthIndicator hung = () -> {
			started.incrementAndGet();
			try {
				release.await();
			} catch (InterruptedException e) {
				// Ignore the interrupt: a probe that never returns.
				try {
					release.await();
				} catch (InterruptedException e2) {
					Thread.currentThread().interrupt();
				}
			}
			return Health.up("hung").build();
		};
		try {
			var first = HealthAggregator.runIndicator("hung", hung, 50);
			assertEquals(HealthStatus.DOWN, first.getStatus());
			for (var i = 0; i < 20; i++) {
				var again = HealthAggregator.runIndicator("hung", hung, 50);
				assertEquals(HealthStatus.DOWN, again.getStatus());
			}
			assertEquals(1, started.get(), "a probe that is still running is not started a second time");
		} finally {
			release.countDown();
		}
	}

	@Test void a02_probesAreBoundedAcrossIndicators() {
		var release = new CountDownLatch(1);
		var rejected = new AtomicInteger();
		try {
			for (var i = 0; i < HealthAggregator.MAX_CONCURRENT_PROBES + 8; i++) {
				HealthIndicator hung = () -> {
					// Ignores interrupts, like a probe stuck in a blocking call.
					while (release.getCount() > 0) {
						try {
							release.await();
						} catch (InterruptedException e) {
							// keep waiting
						}
					}
					return Health.up("x").build();
				};
				var r = HealthAggregator.runIndicator("x" + i, hung, 20);
				assertEquals(HealthStatus.DOWN, r.getStatus());
				if (String.valueOf(r.getDetails().get("error")).contains("Too many"))
					rejected.incrementAndGet();
			}
			assertTrue(rejected.get() > 0, "probes past the cap are refused rather than queued");
		} finally {
			release.countDown();
		}
	}
}
