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
package org.apache.juneau.marshall.encoders;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;

/**
 * Tests that matching continues to work after many distinct header values have been seen.
 */
class EncoderSet_CacheBound_Test extends TestBase {

	@Test void a01_manyDistinctValuesStillMatch() {
		var s = EncoderSet.create().add(GzipEncoder.class, IdentityEncoder.class).build();
		for (var i = 0; i < 1000; i++)
			assertInstanceOf(GzipEncoder.class, s.getEncoder("gzip, x" + i), "i=" + i);
		assertNull(s.getEncoderMatch("unknown-coding"));
		assertInstanceOf(IdentityEncoder.class, s.getEncoder("identity"));
	}

	@Test void a02_cachedValueStable() {
		var s = EncoderSet.create().add(GzipEncoder.class).build();
		assertSame(s.getEncoderMatch("gzip").getEncoder(), s.getEncoderMatch("gzip").getEncoder());
	}

	@Test void a03_concurrentUse() throws Exception {
		var s = EncoderSet.create().add(GzipEncoder.class).build();
		var pool = Executors.newFixedThreadPool(4);
		try {
			var fs = new ArrayList<Future<Boolean>>();
			for (var t = 0; t < 4; t++) {
				var base = t * 1000;
				fs.add(pool.submit(() -> {
					for (var i = 0; i < 500; i++)
						if (s.getEncoder("gzip, x" + (base + i)) == null)
							return false;
					return true;
				}));
			}
			for (var f : fs)
				assertTrue(f.get());
		} finally {
			pool.shutdownNow();
		}
	}
}
