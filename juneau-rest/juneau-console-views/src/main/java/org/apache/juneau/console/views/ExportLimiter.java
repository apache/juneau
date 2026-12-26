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

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Admits one running export per principal per table.
 *
 * <p>
 * State is in memory, so on a multi-node deployment the limit applies per node.  A <jk>null</jk> principal (no
 * authentication) shares one anonymous bucket per table.
 */
public final class ExportLimiter {

	/**
	 * A held slot.  Closing it twice, or after the slot was re-acquired by someone else, is harmless.
	 */
	public interface Lease extends AutoCloseable {

		/** Releases the slot. */
		@Override void close();
	}

	private static final String ANONYMOUS = "\u0000anonymous";

	private final ConcurrentMap<List<String>,Lease> held = new ConcurrentHashMap<>();

	/**
	 * Tries to take the slot.
	 *
	 * @param principal The principal name, or <jk>null</jk>.
	 * @param tableId The table id.
	 * @return The lease, or empty if this principal already has an export running on this table.
	 */
	@SuppressWarnings({
		"resource" // The lease is returned to the caller, who closes it to release the slot.
	})
	public Optional<Lease> tryAcquire(String principal, String tableId) {
		var key = Arrays.asList(principal == null ? ANONYMOUS : "p:" + principal, tableId);
		var released = new AtomicBoolean();
		var lease = new Lease() {
			@Override /* Lease */
			public void close() {
				if (released.compareAndSet(false, true))
					held.remove(key, this);
			}
		};
		return held.putIfAbsent(key, lease) == null ? Optional.of(lease) : Optional.empty();
	}
}
