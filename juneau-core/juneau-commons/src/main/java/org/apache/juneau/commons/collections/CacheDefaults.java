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

/** Package-private helpers for resolving cache builder defaults. */
final class CacheDefaults {

	static final int DEFAULT_MAX_SIZE = 1000;

	private CacheDefaults() {}

	/** Parses a maxSize property value; <jk>null</jk> or non-integer values give {@link #DEFAULT_MAX_SIZE}. */
	static int parseMaxSize(String value) {
		if (value == null)
			return DEFAULT_MAX_SIZE;
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return DEFAULT_MAX_SIZE;
		}
	}

	/**
	 * Resolves the effective eviction policy.
	 *
	 * @param caller The policy the caller set in code, or <jk>null</jk>.
	 * @param env The property-sourced default, or <jk>null</jk> (also <jk>null</jk> while Builder statics are still initializing).
	 * @param mode The cache mode.
	 * @param modeSetByCaller Whether the caller set the mode in code (as opposed to taking the property default).
	 * @param maxSize The maximum size.
	 * @param maxSizeSetByCaller Whether the caller set the maximum size in code.
	 * @return The effective policy; never <jk>null</jk>.
	 * @throws IllegalArgumentException When the caller explicitly set a policy that conflicts with an explicit mode or maxSize.
	 */
	static CacheEviction resolveEviction(CacheEviction caller, CacheEviction env, CacheMode mode, boolean modeSetByCaller, int maxSize, boolean maxSizeSetByCaller) {
		if (mode == CacheMode.NONE)
			return CacheEviction.CLEAR_ALL;
		var fallback = or(env, CacheEviction.CLEAR_ALL);
		var eff = or(caller, fallback);
		if (eff == CacheEviction.CLEAR_ALL)
			return eff;
		if (mode == CacheMode.WEAK) {
			if (caller != null && modeSetByCaller)
				throw new IllegalArgumentException("Eviction " + caller + " cannot be combined with CacheMode.WEAK");
			return CacheEviction.CLEAR_ALL;
		}
		if (maxSize < 1) {
			if (caller != null && maxSizeSetByCaller)
				throw new IllegalArgumentException("Eviction " + caller + " requires maxSize >= 1 but was " + maxSize);
			return CacheEviction.CLEAR_ALL;
		}
		return eff;
	}
}
