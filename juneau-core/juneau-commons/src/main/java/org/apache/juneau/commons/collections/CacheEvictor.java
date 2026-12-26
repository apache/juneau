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

import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.*;

/**
 * Shared eviction engine for {@link Cache} and {@link Cache2}-{@link Cache5} (FIFO and CLOCK policies).
 *
 * <p>
 * Owns the backing map plus an array ring recording insertion order.  Every structural change to the map (insert,
 * evict, remove, put, clear) happens under {@link #lock}; reads and counters are lock-free.  The cache holds at most
 * <c>cap</c> entries at any instant because each insertion first frees <c>ring[hand]</c>.
 *
 * <p>
 * Keys must not call back into the cache from <c>hashCode</c>/<c>equals</c>; they run under the lock.
 */
final class CacheEvictor {

	/**
	 * CLOCK map value: carries the reference flag.
	 *
	 * <p>
	 * A new Slot is allocated per insertion and never reused for another key, so a reader that obtained a Slot just
	 * before it was evicted still sees that key's own value.
	 */
	private static final class Slot {
		final Object mk;
		// Accessed only through the opaque accessors below: readers on the lock-free hit path need eventual visibility
		// of updates but no ordering with other memory, and a volatile read is measurably dearer on the hot path.
		Object value;
		boolean ref;
		final int idx;   // ring index; a Slot never moves, a re-insert gets a new Slot

		Slot(Object mk, Object value, int idx) {
			this.mk = mk;
			this.value = value;
			this.idx = idx;
		}

		private static final VarHandle VALUE_HANDLE;
		private static final VarHandle REF_HANDLE;
		static {
			try {
				var l = MethodHandles.lookup();
				VALUE_HANDLE = l.findVarHandle(Slot.class, "value", Object.class);
				REF_HANDLE = l.findVarHandle(Slot.class, "ref", boolean.class);
			} catch (ReflectiveOperationException e) {
				throw new ExceptionInInitializerError(e);
			}
		}

		Object getValue() { return VALUE_HANDLE.getOpaque(this); }

		void setValue(Object v) { VALUE_HANDLE.setOpaque(this, v); }

		boolean isRef() { return (boolean)REF_HANDLE.getOpaque(this); }

		void setRef(boolean v) { REF_HANDLE.setOpaque(this, v); }
	}

	private static final int MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;
	private static final int INITIAL_RING_LENGTH = 16;

	private final Map<Object,Object> map = new ConcurrentHashMap<>();
	private final boolean clock;
	private final int cap;
	private final ReentrantLock lock;
	private final LongAdder evictions;

	/** Number of lock acquisitions; test hook. */
	final LongAdder lockAcquisitions = new LongAdder();

	/** Run after each CLOCK sweep step under the lock, to simulate hitters re-setting flags; test hook, normally <jk>null</jk>. */
	Runnable sweepStepHook;

	// Ring state: changed only under the lock.
	private Object[] ring = new Object[0];
	private int hand;
	private int count;   // live entries
	private int used;    // ring slots ever filled since the last clear (growth cursor)

	/**
	 * Constructor.
	 *
	 * @param policy {@link CacheEviction#FIFO} or {@link CacheEviction#CLOCK}.
	 * @param maxSize The maximum number of entries; must be at least 1.
	 * @param sync <jk>true</jk> to guard mutations with a lock (shared caches); <jk>false</jk> for single-thread use.
	 * @param evictions Counter incremented once per evicted entry.
	 */
	CacheEvictor(CacheEviction policy, int maxSize, boolean sync, LongAdder evictions) {
		if (policy == CacheEviction.CLEAR_ALL)
			throw new IllegalArgumentException("CacheEvictor does not implement CLEAR_ALL");
		if (maxSize < 1)
			throw new IllegalArgumentException("maxSize must be at least 1 for " + policy);
		this.clock = policy == CacheEviction.CLOCK;
		this.cap = Math.min(maxSize, MAX_ARRAY_LENGTH);
		this.lock = sync ? new ReentrantLock() : null;
		this.evictions = evictions;
	}

	// ---- lock-free reads ----

	Object get(Object mk) {
		var e = map.get(mk);
		if (e == null || ! clock)
			return e;
		var s = (Slot)e;
		if (! s.isRef())
			s.setRef(true);   // write only when clear, so repeat hits stay read-only
		return s.getValue();
	}

	boolean containsKey(Object mk) { return map.containsKey(mk); }

	boolean containsValue(Object value) {
		if (! clock)
			return map.containsValue(value);
		for (var e : map.values())
			if (eq(((Slot)e).getValue(), value))
				return true;
		return false;
	}

	int size() { return map.size(); }

	boolean isEmpty() { return map.isEmpty(); }

	// ---- locked mutations ----

	/**
	 * Inserts the value if the key is absent.
	 *
	 * @param mk The map key.
	 * @param v The value; never <jk>null</jk>.
	 * @return The value now stored for the key (the existing one if another thread won).
	 */
	Object putIfAbsent(Object mk, Object v) {
		lock();
		try {
			var prev = map.get(mk);
			if (prev != null)
				return unwrap(prev);
			admit(mk, v);
			return v;
		} finally {
			unlock();
		}
	}

	/**
	 * Stores the value.
	 *
	 * @param mk The map key.
	 * @param v The value; never <jk>null</jk>.
	 * @return The previous value, or <jk>null</jk>.
	 */
	Object put(Object mk, Object v) {
		lock();
		try {
			var cur = map.get(mk);
			if (cur != null)
				return replace(mk, cur, v);
			admit(mk, v);
			return null;
		} finally {
			unlock();
		}
	}

	/**
	 * Removes the key, leaving a hole in the ring that the hand reuses when it reaches it.
	 *
	 * @param mk The map key.
	 * @return The removed value, or <jk>null</jk>.
	 */
	Object remove(Object mk) {
		lock();
		try {
			var cur = map.get(mk);
			if (cur == null)
				return null;
			var i = indexOf(mk, cur);
			assert i >= 0 : "map entry missing from ring";
			if (i >= 0)
				ring[i] = null;
			map.remove(mk);
			count--;
			return unwrap(cur);
		} finally {
			unlock();
		}
	}

	/**
	 * Removes the key if present, without taking the lock when it is absent.
	 *
	 * @param mk The map key.
	 */
	void removeIfPresent(Object mk) {
		if (map.containsKey(mk))
			remove(mk);
	}

	/** Removes every entry and resets the ring. */
	void clear() {
		lock();
		try {
			map.clear();
			Arrays.fill(ring, 0, Math.min(used, ring.length), null);
			hand = 0;
			count = 0;
			used = 0;
		} finally {
			unlock();
		}
	}

	// ---- internals (call only under the lock) ----

	private void admit(Object mk, Object v) {
		int idx;
		if (used < cap) {
			if (used == ring.length)
				grow();
			idx = used++;
		} else {
			idx = victimIndex();
			hand = (idx + 1) % ring.length;
			if (ring[idx] != null)
				evictAt(idx);
		}
		var entry = entryFor(mk, v, idx);
		ring[idx] = ringFor(mk, entry);
		map.put(mk, entry);
		count++;
	}

	private void grow() {
		var len = ring.length == 0 ? Math.min(cap, INITIAL_RING_LENGTH) : (int)Math.min(cap, 2L * ring.length);
		ring = Arrays.copyOf(ring, len);
	}

	/**
	 * Picks the ring index the next insertion takes (steady state only).
	 *
	 * <p>
	 * FIFO: always <c>hand</c>.  CLOCK: advances past referenced entries, clearing their flags, and stops at the first
	 * hole or unreferenced entry.  The sweep is bounded to one revolution: hitters set <c>ref</c> lock-free, so an
	 * unbounded loop could spin forever under the lock on a small hot ring.  After one revolution the entry at
	 * <c>hand</c> is taken regardless of its flag.
	 */
	private int victimIndex() {
		if (clock) {
			var len = ring.length;
			for (var i = 0; i < len; i++) {
				var s = (Slot)ring[hand];
				if (s == null || ! s.isRef())
					break;
				s.setRef(false);
				hand = (hand + 1) % len;
				if (sweepStepHook != null)
					sweepStepHook.run();
			}
		}
		return hand;
	}

	private void evictAt(int idx) {
		var o = ring[idx];
		ring[idx] = null;
		map.remove(keyOf(o));
		count--;
		evictions.increment();
	}

	private int indexOf(Object mk, Object cur) {
		if (clock)
			return ((Slot)cur).idx;
		for (var i = 0; i < used; i++)
			if (ring[i] != null && eq(ring[i], mk))
				return i;
		return -1;
	}

	private Object entryFor(Object mk, Object v, int idx) {
		return clock ? new Slot(mk, v, idx) : v;
	}

	private Object ringFor(Object mk, Object entry) {
		return clock ? entry : mk;
	}

	private Object replace(Object mk, Object cur, Object v) {
		if (! clock) {
			map.put(mk, v);
			return cur;
		}
		var s = (Slot)cur;
		var old = s.getValue();
		s.setValue(v);
		s.setRef(true);
		return old;
	}

	private Object unwrap(Object entry) {
		return clock ? ((Slot)entry).getValue() : entry;
	}

	private void lock() {
		if (lock != null) {
			lock.lock();
			lockAcquisitions.increment();
		}
	}

	private void unlock() {
		if (lock != null)
			lock.unlock();
	}

	// ---- test hooks ----

	int ringLength() { return ring.length; }

	ReentrantLock lockForTest() { return lock; }

	/**
	 * Checks the ring/map invariants.
	 *
	 * @return <jk>null</jk> when the ring/map invariants hold, otherwise a description of the first violation.
	 */
	String checkInvariants() {
		lock();
		try {
			if (map.size() != count)
				return "map.size=" + map.size() + " count=" + count;
			if (count > cap || used > cap || ring.length > cap)
				return "bound exceeded: count=" + count + " used=" + used + " ring=" + ring.length + " cap=" + cap;
			var seen = new HashSet<>();
			var live = 0;
			for (var i = 0; i < ring.length; i++) {
				var o = ring[i];
				if (o == null)
					continue;
				if (i >= used)
					return "ring entry beyond used at " + i;
				live++;
				var k = keyOf(o);
				if (! seen.add(k))
					return "duplicate ring key " + k;
				if (! map.containsKey(k))
					return "ring key not in map: " + k;
				var bad = mismatch(o, map.get(k), i);
				if (bad != null)
					return bad;
			}
			if (live != count)
				return "live ring entries=" + live + " count=" + count;
			return null;
		} finally {
			unlock();
		}
	}

	private Object keyOf(Object ringObject) {
		return clock ? ((Slot)ringObject).mk : ringObject;
	}

	private String mismatch(Object ringObject, Object mapEntry, int idx) {
		if (! clock)
			return null;
		if (mapEntry != ringObject)
			return "ring slot " + idx + " is not the map's Slot";
		if (((Slot)ringObject).idx != idx)
			return "Slot.idx=" + ((Slot)ringObject).idx + " but ring index=" + idx;
		return null;
	}
}
