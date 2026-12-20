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
package org.apache.juneau.commons.collections;

import static org.apache.juneau.commons.utils.Shorts.*;

/**
 * Eviction policy applied by {@link Cache} and {@link Cache2}-{@link Cache5} when the cache is over its maximum size.
 *
 * <p>
 * Eviction is independent of {@link CacheMode}, which controls storage.  {@link #FIFO} and {@link #CLOCK} are not
 * available in {@link CacheMode#WEAK} mode.
 *
 * @since 10.0.1
 */
public enum CacheEviction {

	/** Clear the whole cache when it is over the maximum size.  This is the default and the historical behavior. */
	CLEAR_ALL,

	/** Evict the oldest-inserted entry.  Reads do not affect the order. */
	FIFO,

	/**
	 * FIFO with a second chance for entries read since the eviction hand last passed them.
	 *
	 * <p>
	 * Cost: on a hit-only microbenchmark, roughly 13% slower than {@link #CLEAR_ALL} at one thread and roughly 19% slower at four threads.
	 */
	CLOCK;

	/**
	 * Parses a policy name, ignoring case and surrounding whitespace.
	 *
	 * @param value The name.  Can be <jk>null</jk>.
	 * @return The matching policy, or {@link #CLEAR_ALL} when the value is <jk>null</jk> or not a policy name.
	 */
	public static CacheEviction parse(String value) {
		if (value == null)
			return CLEAR_ALL;
		var v = value.trim();
		for (var e : values())
			if (eqic(e.name(), v))
				return e;
		return CLEAR_ALL;
	}
}
