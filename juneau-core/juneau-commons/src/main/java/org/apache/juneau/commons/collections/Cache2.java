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

import static org.apache.juneau.commons.collections.CacheMode.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.commons.function.*;

/**
 * Simple in-memory cache for storing and retrieving objects by two-part keys.
 *
 * <h2 class='section'>Overview:</h2>
 * <p>
 * This class uses {@link ConcurrentHashMap} internally to provide a thread-safe caching layer with automatic
 * value computation, cache eviction, and statistics tracking for two-part composite keys. It's designed for
 * caching expensive-to-compute or frequently-accessed objects indexed by two keys.
 *
 * <h2 class='section'>Features:</h2>
 * <ul class='spaced-list'>
 * 	<li>Thread-safe concurrent access without external synchronization
 * 	<li>Two-part composite key support
 * 	<li>Automatic cache eviction when maximum size is reached
 * 	<li>Lazy computation via {@link Function2} supplier pattern
 * 	<li>Default supplier support for simplified access
 * 	<li>Built-in hit/miss statistics tracking
 * 	<li>Optional logging of cache statistics on JVM shutdown
 * 	<li>Can be disabled entirely via builder or system property
 * </ul>
 *
 * <h2 class='section'>WEAK Mode Semantics:</h2>
 * <p>
 * {@link CacheMode#WEAK} on this class is <b>best-effort</b>, not retention-guaranteed. Each lookup synthesizes
 * an internal {@code Tuple2} composite key that is never exposed to the caller, so that key is reachable only
 * from this cache's own backing {@link WeakHashMap}. Consequently a WEAK-mode entry becomes GC-eligible
 * <b>immediately</b> after insertion and may be reclaimed at the very next garbage collection - effectively
 * behaving like {@link CacheMode#NONE} once any GC has occurred. This differs from the single-key {@link Cache},
 * where WEAK mode keys directly on the caller's own key and therefore retains an entry for as long as that key
 * remains strongly reachable elsewhere. If guaranteed retention is required, use {@link CacheMode#FULL} (the
 * default mode) instead of WEAK. See {@link CacheMode#WEAK} for details.
 *
 * <h2 class='section'>Usage:</h2>
 * <p class='bjava'>
 * 	<jc>// Create a cache with default supplier</jc>
 * 	Cache2&lt;ClassLoader,Class&lt;?&gt;,ClassMeta&gt; <jv>metaCache</jv> = Cache2
 * 		.<jsm>of</jsm>(ClassLoader.<jk>class</jk>, Class.<jk>class</jk>, ClassMeta.<jk>class</jk>)
 * 		.maxSize(500)
 * 		.supplier((cl, c) -&gt; createClassMeta(cl, c))
 * 		.build();
 *
 * 	<jc>// Retrieve using default supplier</jc>
 * 	ClassMeta <jv>meta1</jv> = <jv>metaCache</jv>.get(<jv>classLoader</jv>, String.<jk>class</jk>);
 *
 * 	<jc>// Or override the supplier</jc>
 * 	ClassMeta <jv>meta2</jv> = <jv>metaCache</jv>.get(<jv>classLoader</jv>, Integer.<jk>class</jk>, () -&gt; customMeta);
 * </p>
 *
 * <h2 class='section'>Cache Behavior:</h2>
 * <ul class='spaced-list'>
 * 	<li>When a key pair is requested:
 * 		<ul>
 * 			<li>If the key exists in the cache, the cached value is returned (cache hit)
 * 			<li>If the key doesn't exist, the supplier is invoked to compute the value
 * 			<li>The computed value is stored in the cache and returned (cache miss)
 * 		</ul>
 * 	<li>When the cache exceeds {@link Builder#maxSize(int)}, entries are evicted according to its {@link CacheEviction} policy
 * 	<li>If the cache is disabled, the supplier is always invoked without caching
 * 	<li>Null keys always bypass the cache and invoke the supplier
 * </ul>
 *
 * <h2 class='section'>Eviction:</h2>
 * <p>
 * The policy used to make room when the cache exceeds its maximum size is chosen with
 * {@link Builder#eviction(CacheEviction)} (or the <c>fifo()</c> and <c>clock()</c> shortcuts):
 * <ul class='spaced-list'>
 * 	<li>{@link CacheEviction#CLEAR_ALL} (default) - the entire cache is cleared.  It may briefly hold <c>maxSize + 1</c> entries.
 * 	<li>{@link CacheEviction#FIFO} - the oldest entry is evicted.  Removing an entry by key is O(n).
 * 	<li>{@link CacheEviction#CLOCK} - an entry that has not been read since the last sweep is evicted.
 * </ul>
 *
 * <p>
 * Reads are lock-free under every policy.  A <c>put</c> is bounded under <c>FIFO</c> and <c>CLOCK</c> but not under
 * <c>CLEAR_ALL</c>, which only clears when a value is computed through <c>get</c>.  <c>FIFO</c> and <c>CLOCK</c> are rejected together with an
 * explicit {@link CacheMode#WEAK} mode or a <c>maxSize</c> below 1, and fall back to <c>CLEAR_ALL</c> when the
 * conflict comes from a system property.  When a policy other than <c>CLEAR_ALL</c> is used, keys must not call back
 * into the cache from <c>hashCode</c> or <c>equals</c>.
 *
 * <p>
 * The default policy can be set with the system property <c>juneau.cache.eviction</c> (<c>CLEAR_ALL</c>,
 * <c>FIFO</c> or <c>CLOCK</c>, case-insensitive; an invalid value falls back to <c>CLEAR_ALL</c>).
 *
 * <h2 class='section'>Environment Variables:</h2>
 * <p>
 * The following system properties can be used to configure default cache behavior:
 * <ul class='spaced-list'>
 * 	<li><c>juneau.cache.mode</c> - Cache mode: NONE/WEAK/FULL (default: FULL, case-insensitive; an invalid value falls back to FULL)
 * 	<li><c>juneau.cache.maxSize</c> - Maximum cache size before eviction (default: 1000)
 * 	<li><c>juneau.cache.eviction</c> - Eviction policy: CLEAR_ALL/FIFO/CLOCK (default: CLEAR_ALL, case-insensitive; an invalid value falls back to CLEAR_ALL)
 * 	<li><c>juneau.cache.logOnExit</c> - Log cache statistics on shutdown (default: <jk>false</jk>)
 * </ul>
 *
 * <h2 class='section'>Thread Safety:</h2>
 * <p>
 * This class is thread-safe and can be safely used from multiple threads without external synchronization.
 * However, note that the supplier runs outside any lock, so there's a small window where
 * multiple threads might compute the same value. This is acceptable for most use cases as it only affects
 * performance, not correctness.
 *
 * <h2 class='section'>Performance Considerations:</h2>
 * <ul class='spaced-list'>
 * 	<li>Cache operations are O(1) average time complexity
 * 	<li>The {@link #get(Object, Object, java.util.function.Supplier)} method uses
 * 		{@link ConcurrentHashMap#putIfAbsent(Object, Object)}
 * 		to minimize redundant computation in concurrent scenarios
 * 	<li>When max size is exceeded, entries are evicted according to the configured {@link CacheEviction} policy
 * 	<li>Statistics tracking uses {@link LongAdder} for thread-safe counting without locking
 * </ul>
 *
 * <h2 class='section'>Examples:</h2>
 * <p class='bjava'>
 * 	<jc>// Simple cache with defaults</jc>
 * 	Cache2&lt;String,String,Config&gt; <jv>cache</jv> = Cache2.<jsm>of</jsm>(String.<jk>class</jk>, String.<jk>class</jk>, Config.<jk>class</jk>).build();
 *
 * 	<jc>// Cache with custom configuration</jc>
 * 	Cache2&lt;String,Integer,User&gt; <jv>userCache</jv> = Cache2
 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>)
 * 		.maxSize(500)
 * 		.logOnExit()
 * 		.supplier((tenant, id) -&gt; userService.findUser(tenant, id))
 * 		.build();
 *
 * 	<jc>// Disabled cache for testing</jc>
 * 	Cache2&lt;String,String,Object&gt; <jv>disabledCache</jv> = Cache2
 * 		.<jsm>of</jsm>(String.<jk>class</jk>, String.<jk>class</jk>, Object.<jk>class</jk>)
 * 		.disableCaching()
 * 		.build();
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link Cache}
 * 	<li class='link'><a class="doclink" href="../../../../../index.html#juneau-commons">Overview &gt; juneau-commons</a>
 * </ul>
 *
 * @param <K1> The first key type. Can be an array type for content-based key matching.
 * @param <K2> The second key type. Can be an array type for content-based key matching.
 * @param <V> The value type.
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776" // Cognitive complexity is inherent to the multi-key cache lookup and eviction logic
})
public class Cache2<K1,K2,V> {

	/**
	 * Builder for creating configured {@link Cache2} instances.
	 *
	 * <h2 class='section'>Example:</h2>
	 * <p class='bjava'>
	 * 	Cache2&lt;String,Integer,User&gt; <jv>cache</jv> = Cache2
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>)
	 * 		.maxSize(200)
	 * 		.logOnExit()
	 * 		.build();
	 * </p>
	 *
	 * <h2 class='section'>See Also:</h2>
	 * <ul>
	 * 	<li class='jm'>{@link Cache2#of(Class, Class, Class)}
	 * </ul>
	 *
	 * @param <K1> The first key type.
	 * @param <K2> The second key type.
	 * @param <V> The value type.
	 */
	public static class Builder<K1,K2,V> {

		// Resolved once per JVM.  Looking these up per builder is expensive because Settings iterates every
		// registered PropertySource (including the manifest scanner), and Cache builders are created very frequently.
		// Read as strings and parsed so a bad value falls back to the default instead of failing class initialization.
		private static final CacheMode DEFAULT_CACHE_MODE = CacheMode.parse(env("juneau.cache.mode", "FULL"));
		private static final CacheEviction DEFAULT_EVICTION = CacheEviction.parse(env("juneau.cache.eviction", "CLEAR_ALL"));
		private static final int DEFAULT_MAX_SIZE = CacheDefaults.parseMaxSize(env("juneau.cache.maxSize", "1000"));
		private static final boolean DEFAULT_LOG_ON_EXIT = env("juneau.cache.logOnExit", false);

		CacheMode cacheMode;
		int maxSize;
		String id;
		boolean logOnExit;
		boolean threadLocal;
		Function2<K1,K2,V> supplier;
		CacheEviction eviction;       // null = not set by the caller
		boolean cacheModeSet;
		boolean maxSizeSet;

		Builder() {
			cacheMode = DEFAULT_CACHE_MODE;
			maxSize = DEFAULT_MAX_SIZE;
			logOnExit = DEFAULT_LOG_ON_EXIT;
			id = "Cache2";
		}

		/**
		 * Builds a new {@link Cache2} instance with the configured settings.
		 *
		 * @return A new immutable {@link Cache2} instance.
		 */
		public Cache2<K1,K2,V> build() {
			return new Cache2<>(this);
		}

		/**
		 * Sets the caching mode for this cache.
		 *
		 * <p>
		 * Available modes:
		 * <ul>
		 * 	<li>{@link CacheMode#NONE NONE} - No caching (always invoke supplier)
		 * 	<li>{@link CacheMode#WEAK WEAK} - Best-effort weak-key caching (uses {@link WeakHashMap}); on this
		 * 		composite-key cache an entry may be reclaimed at <b>any</b> GC, not only when the caller's keys
		 * 		become unreachable - see {@link CacheMode#WEAK} for why
		 * 	<li>{@link CacheMode#FULL FULL} - Full caching (uses {@link ConcurrentHashMap}, default); use this
		 * 		mode for guaranteed retention
		 * </ul>
		 *
		 * @param value The caching mode.
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> cacheMode(CacheMode value) {
			cacheMode = value;
			cacheModeSet = true;
			return this;
		}

		/**
		 * Conditionally enables logging of cache statistics when the JVM exits.
		 *
		 * <p>
		 * When enabled, the cache will register a shutdown hook that logs the cache name,
		 * total cache hits, misses and evictions to help analyze cache effectiveness.
		 *
		 * @param value Whether to enable logging on exit.
		 * @param idValue The identifier to use in the log message.
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> logOnExit(boolean value, String idValue) {
			id = idValue;
			logOnExit = value;
			return this;
		}

		/**
		 * Enables logging of cache statistics when the JVM exits.
		 *
		 * <p>
		 * When enabled, the cache will register a shutdown hook that logs the cache name,
		 * total cache hits, misses and evictions to help analyze cache effectiveness.
		 *
		 * <p>
		 * Example output:
		 * <p class='bconsole'>
		 * 	ClassMeta cache:  hits=1523, misses=47, evictions=0
		 * </p>
		 *
		 * <p>
		 * This is useful for:
		 * <ul>
		 * 	<li>Performance tuning and identifying caching opportunities
		 * 	<li>Determining optimal max size values
		 * 	<li>Monitoring cache efficiency in production
		 * </ul>
		 *
		 * @param value The identifier to use in the log message.
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> logOnExit(String value) {
			id = value;
			logOnExit = true;
			return this;
		}

		/**
		 * Specifies the maximum number of entries allowed in this cache.
		 *
		 * <p>
		 * When the cache size exceeds this value, entries are evicted according to the cache's {@link CacheEviction} policy.
		 * By default the <em>entire</em> cache is cleared, a simple strategy that avoids the overhead of LRU/LFU tracking.
		 *
		 * <p>
		 * Default value: 1000 (or value of system property <c>juneau.cache.maxSize</c>)
		 *
		 * <h4 class='section'>Notes:</h4>
		 * <ul>
		 * 	<li>Setting this too low may cause excessive evictions and reduce effectiveness
		 * 	<li>Setting this too high may consume excessive memory
		 * 	<li>For unbounded caching, use {@link Integer#MAX_VALUE} (not recommended for production)
		 * </ul>
		 *
		 * @param value The maximum number of cache entries. Must be at least 1 when an eviction policy other than {@link CacheEviction#CLEAR_ALL} is used.
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> maxSize(int value) {
			maxSize = value;
			maxSizeSet = true;
			return this;
		}

		/**
		 * Specifies the policy used to make room when the cache is over its maximum size.
		 *
		 * <p>
		 * Default value: {@link CacheEviction#CLEAR_ALL} (or value of system property <c>juneau.cache.eviction</c>).
		 * {@link CacheEviction#FIFO} and {@link CacheEviction#CLOCK} evict a single entry at a time and require a
		 * <c>maxSize</c> of at least 1.  The policy is ignored in {@link CacheMode#NONE NONE} mode.
		 *
		 * <p>
		 * {@link #build()} throws an {@link IllegalArgumentException} if a policy other than <c>CLEAR_ALL</c> was set in code
		 * together with an explicit {@link CacheMode#WEAK WEAK} mode or an explicit <c>maxSize</c> below 1.  When the
		 * conflicting value came from a system property instead, the cache falls back to <c>CLEAR_ALL</c>.
		 *
		 * @param value The eviction policy.  Can be <jk>null</jk> to use the default.
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> eviction(CacheEviction value) {
			eviction = value;
			return this;
		}

		/**
		 * Shortcut for <c>eviction(CacheEviction.FIFO)</c>.
		 *
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> fifo() { return eviction(CacheEviction.FIFO); }

		/**
		 * Shortcut for <c>eviction(CacheEviction.CLOCK)</c>.
		 *
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> clock() { return eviction(CacheEviction.CLOCK); }

		/**
		 * Specifies the default supplier function for computing values when keys are not found.
		 *
		 * <p>
		 * This supplier will be used by {@link Cache2#get(Object, Object)} when a key pair is not in the cache.
		 * Individual lookups can override this supplier using
		 * {@link Cache2#get(Object, Object, java.util.function.Supplier)}.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	Cache2&lt;String,Integer,User&gt; <jv>cache</jv> = Cache2
		 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>)
		 * 		.supplier((tenant, id) -&gt; userService.findUser(tenant, id))
		 * 		.build();
		 *
		 * 	<jc>// Uses default supplier</jc>
		 * 	User <jv>u</jv> = <jv>cache</jv>.get(<js>"tenant1"</js>, 123);
		 * </p>
		 *
		 * @param value The default supplier function. Can be <jk>null</jk>, in which case {@link Cache2#get(Object,Object)} will throw a {@link NullPointerException} (use {@link Cache2#get(Object, Object, java.util.function.Supplier)} instead to supply one per call).
		 * @return This object for method chaining.
		 */
		public Builder<K1,K2,V> supplier(Function2<K1,K2,V> value) {
			supplier = value;
			return this;
		}

		/**
		 * Enables thread-local caching.
		 *
		 * <p>
		 * When enabled, each thread gets its own separate cache instance. This is useful for
		 * thread-unsafe objects that need to be cached per thread.
		 *
		 * <p>
		 * This is a shortcut for wrapping a cache in a {@link ThreadLocal}, but provides a cleaner API.
		 *
		 * @return This object for method chaining.
		 * @see Cache.Builder#threadLocal()
		 */
		public Builder<K1,K2,V> threadLocal() {
			threadLocal = true;
			return this;
		}

		/**
		 * Sets the caching mode to {@link CacheMode#WEAK WEAK}.
		 *
		 * <p>
		 * This is a shortcut for calling <c>cacheMode(CacheMode.WEAK)</c>.
		 *
		 * <p>
		 * Weak caching uses {@link WeakHashMap} for storage, allowing cache entries to be
		 * garbage collected when keys are no longer strongly referenced elsewhere.
		 *
		 * <p>
		 * <b>Note:</b> on this composite-key cache, WEAK is best-effort only - the internal composite key is
		 * never caller-visible, so an entry may be reclaimed at any GC. See {@link CacheMode#WEAK} for details,
		 * and use {@link CacheMode#FULL} instead if guaranteed retention is required.
		 *
		 * @return This object for method chaining.
		 * @see #cacheMode(CacheMode)
		 */
		public Builder<K1,K2,V> weak() {
			return cacheMode(WEAK);
		}

	}

	/**
	 * Creates a new {@link Builder} for constructing a cache with explicit type parameters.
	 *
	 * <p>
	 * This variant allows you to specify the cache's generic types explicitly without passing
	 * the class objects, which is useful when working with complex parameterized types.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Working with complex generic types</jc>
	 * 	Cache2&lt;Class&lt;?&gt;,Class&lt;? extends Annotation&gt;,List&lt;Annotation&gt;&gt; <jv>cache</jv> =
	 * 		Cache2.&lt;Class&lt;?&gt;,Class&lt;? extends Annotation&gt;,List&lt;Annotation&gt;&gt;<jsm>create</jsm>()
	 * 			.supplier((k1, k2) -&gt; findAnnotations(k1, k2))
	 * 			.build();
	 * </p>
	 *
	 * @param <K1> The first key type.
	 * @param <K2> The second key type.
	 * @param <V> The value type.
	 * @return A new builder for configuring the cache.
	 */
	public static <K1,K2,V> Builder<K1,K2,V> create() {
		return new Builder<>();
	}

	/**
	 * Creates a new {@link Builder} for constructing a cache.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache2&lt;String,Integer,User&gt; <jv>cache</jv> = Cache2
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>)
	 * 		.maxSize(100)
	 * 		.build();
	 * </p>
	 *
	 * @param <K1> The first key type.
	 * @param <K2> The second key type.
	 * @param <V> The value type.
	 * @param key1 The first key type class (used for type safety).
	 * @param key2 The second key type class (used for type safety).
	 * @param type The value type class.
	 * @return A new builder for configuring the cache.
	 */
	@SuppressWarnings({
		"java:S1172" // Parameters required for type inference in public API
	})
	public static <K1,K2,V> Builder<K1,K2,V> of(Class<K1> key1, Class<K2> key2, Class<V> type) {
		return new Builder<>();
	}

	// Internal map with Tuple2 keys for content-based equality (especially for arrays)
	// If threadLocal is true, this is null and threadLocalMap is used instead
	private final Map<Tuple2<K1,K2>,V> map;

	@SuppressWarnings({
		"java:S5164" // Cleanup method provided: cleanup()
	})
	private final ThreadLocal<Map<Tuple2<K1,K2>,V>> threadLocalMap;

	private final boolean isThreadLocal;

	private final int maxSize;
	private final CacheMode cacheMode;
	private final Function2<K1,K2,V> supplier;
	private final LongAdder cacheHits = new LongAdder();
	private final LongAdder misses = new LongAdder();
	private final LongAdder evictions = new LongAdder();
	private final CacheEviction eviction;
	private final boolean evicting;

	// Non-null only when evicting (shared mode).
	private final CacheEvictor evictor;

	// Non-null only when evicting in thread-local mode.
	private final ThreadLocal<CacheEvictor> threadLocalEvictor;

	/**
	 * Constructor.
	 *
	 * @param builder The builder containing configuration settings.
	 */
	protected Cache2(Builder<K1,K2,V> builder) {
		this.maxSize = builder.maxSize;
		this.cacheMode = builder.cacheMode;
		this.supplier = builder.supplier;
		this.isThreadLocal = builder.threadLocal;

		this.eviction = CacheDefaults.resolveEviction(builder.eviction, Builder.DEFAULT_EVICTION, builder.cacheMode, builder.cacheModeSet, builder.maxSize, builder.maxSizeSet);
		this.evicting = this.eviction != CacheEviction.CLEAR_ALL;
		var policy = this.eviction;
		var max = this.maxSize;
		if (evicting) {
			this.evictor = isThreadLocal ? null : new CacheEvictor(policy, max, true, evictions);
			this.threadLocalEvictor = isThreadLocal ? ThreadLocal.withInitial(() -> new CacheEvictor(policy, max, false, evictions)) : null;
			this.map = null;
			this.threadLocalMap = null;
		} else {
			this.evictor = null;
			this.threadLocalEvictor = null;
			if (isThreadLocal) {
				// Thread-local mode: each thread gets its own map
				if (builder.cacheMode == WEAK) {
					this.threadLocalMap = ThreadLocal.withInitial(() -> Collections.synchronizedMap(new WeakHashMap<>()));
				} else {
					this.threadLocalMap = ThreadLocal.withInitial(() -> new ConcurrentHashMap<>());
				}
				this.map = null;
			} else {
				// Normal mode: shared map across all threads
				if (builder.cacheMode == WEAK) {
					this.map = Collections.synchronizedMap(new WeakHashMap<>());
				} else {
					this.map = new ConcurrentHashMap<>();
				}
				this.threadLocalMap = null;
			}
		}
		if (builder.logOnExit) {
			shutdownMessage(() -> builder.id + ":  hits=" + cacheHits.sum() + ", misses=" + misses.sum() + ", evictions=" + evictions.sum());
		}
	}

	/**
	 * Removes all entries from the cache.
	 */
	public void clear() {
		if (evicting) {
			ev().clear();
			return;
		}
		getMap().clear();
	}

	/**
	 * Cleans up thread-local storage for the current thread.
	 *
	 * <p>
	 * This method should be called when a thread is finished using this cache to prevent memory leaks
	 * in thread pool environments where threads are reused.
	 * Only has an effect if this cache was created with thread-local mode enabled.
	 */
	public void cleanup() {
		if (isThreadLocal && threadLocalMap != null) {
			threadLocalMap.remove();
		}
		if (isThreadLocal && threadLocalEvictor != null)
			threadLocalEvictor.remove();
	}

	/**
	 * Returns <jk>true</jk> if the cache contains a mapping for the specified key pair.
	 *
	 * @param key1 The first key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param key2 The second key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return <jk>true</jk> if the cache contains the key pair.
	 */
	public boolean containsKey(K1 key1, K2 key2) {
		var mk = Tuple2.of(key1, key2);
		return evicting ? ev().containsKey(mk) : getMap().containsKey(mk);
	}

	/**
	 * Returns <jk>true</jk> if the cache contains one or more entries with the specified value.
	 *
	 * @param value The value to check. Can be <jk>null</jk>, in which case this method returns <jk>false</jk> (the cache never stores <jk>null</jk> values).
	 * @return <jk>true</jk> if the cache contains the value.
	 */
	public boolean containsValue(V value) {
		// ConcurrentHashMap doesn't allow null values, so null can never be in the cache
		if (value == null)
			return false;
		return evicting ? ev().containsValue(value) : getMap().containsValue(value);
	}

	/**
	 * Retrieves a cached value by key pair using the default supplier.
	 *
	 * <p>
	 * This method uses the default supplier configured via {@link Builder#supplier(Function2)}.
	 * If no default supplier was configured, this method will throw a {@link NullPointerException}.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache2&lt;String,Integer,User&gt; <jv>cache</jv> = Cache2
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>)
	 * 		.supplier((tenant, id) -&gt; userService.findUser(tenant, id))
	 * 		.build();
	 *
	 * 	<jc>// Uses default supplier</jc>
	 * 	User <jv>u</jv> = <jv>cache</jv>.get(<js>"tenant1"</js>, 123);
	 * </p>
	 *
	 * @param key1 First key component. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param key2 Second key component. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return The cached or computed value. May be <jk>null</jk> if the supplier returns <jk>null</jk>.
	 * @throws NullPointerException if no default supplier was configured.
	 */
	public V get(K1 key1, K2 key2) {
		return get(key1, key2, () -> supplier.apply(key1, key2));
	}

	/**
	 * Retrieves a cached value by key pair, computing it if necessary using the provided supplier.
	 *
	 * <p>
	 * This method implements the cache-aside pattern:
	 * <ol>
	 * 	<li>If the key pair exists in the cache, return the cached value (cache hit)
	 * 	<li>If the key pair doesn't exist, invoke the supplier to compute the value
	 * 	<li>Store the computed value in the cache using
	 * 		{@link ConcurrentHashMap#putIfAbsent(Object, Object)}
	 * 	<li>Return the value
	 * </ol>
	 *
	 * <h4 class='section'>Behavior:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>If the cache is disabled, always invokes the supplier without caching
	 * 	<li>If the cache exceeds {@link Builder#maxSize(int)}, makes room according to the cache's {@link CacheEviction} policy before storing the new value
	 * 	<li>The supplier runs outside any lock; when two threads compute the same key, the first stored value wins and is returned to both callers
	 * 	<li>Thread-safe: Multiple threads can safely call this method concurrently
	 * 	<li>The supplier may be called multiple times for the same key pair in concurrent scenarios
	 * 		(due to {@link ConcurrentHashMap#putIfAbsent(Object, Object)} semantics)
	 * </ul>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache2&lt;String,Integer,User&gt; <jv>cache</jv> = Cache2.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>, User.<jk>class</jk>).build();
	 *
	 * 	<jc>// First call: fetches user and caches it</jc>
	 * 	User <jv>u1</jv> = <jv>cache</jv>.get(<js>"tenant1"</js>, 123, () -&gt; userService.findUser(<js>"tenant1"</js>, 123));
	 *
	 * 	<jc>// Second call: returns cached user instantly</jc>
	 * 	User <jv>u2</jv> = <jv>cache</jv>.get(<js>"tenant1"</js>, 123, () -&gt; userService.findUser(<js>"tenant1"</js>, 123));
	 *
	 * 	<jsm>assert</jsm> <jv>u1</jv> == <jv>u2</jv>;  <jc>// Same instance</jc>
	 * </p>
	 *
	 * @param key1 First key component. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param key2 Second key component. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param supplier The supplier to compute the value if it's not in the cache. Must not be <jk>null</jk> or an {@link IllegalArgumentException} is thrown.
	 * @return The cached or computed value. May be <jk>null</jk> if the supplier returns <jk>null</jk>.
	 */
	public V get(K1 key1, K2 key2, java.util.function.Supplier<V> supplier) {
		reqnn("supplier", supplier);
		if (cacheMode == NONE)
			return supplier.get();
		if (evicting)
			return getEvicting(key1, key2, supplier);
		var m = getMap();
		var wrapped = Tuple2.of(key1, key2);
		V v = m.get(wrapped);
		if (v == null) {
			misses.increment();
			var n = size();
			if (n > maxSize) {
				evictions.add(n);
				clear();
			}
			v = supplier.get();
			if (v == null)
				m.remove(wrapped);
			else {
				var winner = m.putIfAbsent(wrapped, v);
				if (nn(winner))
					v = winner;
			}
		} else {
			cacheHits.increment();
		}
		return v;
	}

	/**
	 * Returns the total number of cache hits since this cache was created.
	 *
	 * <p>
	 * A cache hit occurs when {@link #get(Object, Object)} or
	 * {@link #get(Object, Object, java.util.function.Supplier)} finds an existing cached value
	 * for the requested key pair, avoiding the need to invoke the supplier.
	 *
	 * <h4 class='section'>Cache Effectiveness:</h4>
	 * <p>
	 * Compare this counter with {@link #getCacheEvictions()} to judge whether the maximum size is large enough:
	 * <p class='bjava'>
	 * 	<jk>long</jk> <jv>hits</jv> = <jv>cache</jv>.getCacheHits();
	 * 	<jk>long</jk> <jv>evictions</jv> = <jv>cache</jv>.getCacheEvictions();
	 * </p>
	 *
	 * <p>
	 * A high eviction count relative to the hit count suggests the maximum size is too small.
	 * Misses are reported on exit when <c>logOnExit</c> is enabled.
	 *
	 * <h4 class='section'>Notes:</h4>
	 * <ul>
	 * 	<li>This counter is never reset, even when {@link #clear()} is called
	 * 	<li>Thread-safe using {@link LongAdder}
	 * 	<li>Returns 0 if the cache is disabled
	 * </ul>
	 *
	 * @return The total number of cache hits since creation.
	 */
	public long getCacheHits() { return cacheHits.sum(); }

	/**
	 * Returns the number of entries removed by the eviction policy since this cache was created.
	 *
	 * <p>
	 * Under {@link CacheEviction#CLEAR_ALL} this adds the number of entries cleared each time the cache is cleared for being over its maximum size (a best-effort count under concurrency).
	 * Explicit {@link #clear()} and remove calls are not counted.
	 *
	 * @return The eviction count.
	 */
	public long getCacheEvictions() { return evictions.sum(); }

	long missesForTest() { return misses.sum(); }

	CacheEviction evictionForTest() { return eviction; }

	CacheEvictor evictorForTest() { return evicting ? ev() : null; }

	/**
	 * Returns <jk>true</jk> if the cache contains no entries.
	 *
	 * @return <jk>true</jk> if the cache is empty.
	 */
	public boolean isEmpty() { return evicting ? ev().isEmpty() : getMap().isEmpty(); }

	/**
	 * Associates the specified value with the specified key pair.
	 *
	 * <p>
	 * Under {@link CacheEviction#FIFO} and {@link CacheEviction#CLOCK} the cache stays within its maximum size, evicting another entry if needed.
	 * Under {@link CacheEviction#CLEAR_ALL} a <c>put</c> never clears the cache, so repeated puts can grow it past the maximum size.
	 *
	 * @param key1 The first key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param key2 The second key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param value The value to associate with the key pair.
	 * @return The previous value associated with the key pair, or <jk>null</jk> if there was no mapping.
	 */
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	public V put(K1 key1, K2 key2, V value) {
		var mk = Tuple2.of(key1, key2);
		if (evicting) {
			var e = ev();
			return (V)(value == null ? e.remove(mk) : e.put(mk, value));
		}
		var m = getMap();
		if (value == null)
			return m.remove(mk);
		return m.put(mk, value);
	}

	/**
	 * Removes the entry for the specified key pair from the cache.
	 *
	 * <p>
	 * Under {@link CacheEviction#FIFO} this is O(n) in the number of cached entries.
	 *
	 * @param key1 The first key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param key2 The second key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return The previous value associated with the key pair, or <jk>null</jk> if there was no mapping.
	 */
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	public V remove(K1 key1, K2 key2) {
		var mk = Tuple2.of(key1, key2);
		if (evicting)
			return (V)ev().remove(mk);
		return getMap().remove(mk);
	}

	/**
	 * Returns the number of entries in the cache.
	 *
	 * @return The number of cached entries.
	 */
	public int size() {
		return evicting ? ev().size() : getMap().size();
	}

	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	private V getEvicting(K1 key1, K2 key2, java.util.function.Supplier<V> supplier) {
		var e = ev();
		var mk = Tuple2.of(key1, key2);
		var v = (V)e.get(mk);
		if (nn(v)) {
			cacheHits.increment();
			return v;
		}
		misses.increment();
		v = supplier.get();
		if (v == null) {
			e.removeIfPresent(mk);
			return null;
		}
		return (V)e.putIfAbsent(mk, v);
	}

	private CacheEvictor ev() { return isThreadLocal ? threadLocalEvictor.get() : evictor; }

	/**
	 * Gets the map for the current thread.
	 *
	 * @return The map for the current thread.
	 */
	private Map<Tuple2<K1,K2>,V> getMap() { return isThreadLocal ? threadLocalMap.get() : map; }
}
