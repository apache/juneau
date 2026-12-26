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

import static java.util.Collections.*;
import static org.apache.juneau.commons.collections.CacheMode.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.SystemUtils.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import org.apache.juneau.commons.function.*;

/**
 * Simple in-memory cache for storing and retrieving objects by key.
 *
 * <h2 class='section'>Overview:</h2>
 * <p>
 * This class uses {@link ConcurrentHashMap} internally to provide a thread-safe caching layer with automatic
 * value computation, cache eviction, and statistics tracking. It's designed for caching expensive-to-compute
 * or frequently-accessed objects to improve performance.
 *
 * <h2 class='section'>Features:</h2>
 * <ul class='spaced-list'>
 * 	<li>Thread-safe concurrent access without external synchronization
 * 	<li>Automatic cache eviction when maximum size is reached
 * 	<li>Lazy computation via {@link Supplier} pattern
 * 	<li>Default supplier support for simplified access
 * 	<li>Built-in hit/miss statistics tracking
 * 	<li>Optional logging of cache statistics on JVM shutdown
 * 	<li>Can be disabled entirely via builder or system property
 * 	<li><b>Array Support:</b> Arrays can be used as keys with proper content-based hashing and equality
 * </ul>
 *
 * <h2 class='section'>Usage:</h2>
 * <p class='bjava'>
 * 	<jc>// Create a cache with default supplier</jc>
 * 	Cache&lt;String,Pattern&gt; <jv>patternCache</jv> = Cache
 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
 * 		.maxSize(100)
 * 		.supplier(Pattern::compile)
 * 		.build();
 *
 * 	<jc>// Retrieve using default supplier</jc>
 * 	Pattern <jv>pattern1</jv> = <jv>patternCache</jv>.get(<js>"[a-z]+"</js>);
 *
 * 	<jc>// Or override the supplier</jc>
 * 	Pattern <jv>pattern2</jv> = <jv>patternCache</jv>.get(<js>"[0-9]+"</js>, () -&gt; Pattern.compile(<js>"[0-9]+"</js>, Pattern.CASE_INSENSITIVE));
 * </p>
 *
 * <h2 class='section'>Array Support:</h2>
 * <p>
 * Unlike standard {@link HashMap} which uses identity-based equality for array keys,
 * this class properly handles arrays using content-based comparison:
 *
 * <p class='bjava'>
 * 	<jc>// Arrays work correctly as keys</jc>
 * 	Cache&lt;String[],Result&gt; <jv>cache</jv> = Cache.<jsm>of</jsm>(String[].<jk>class</jk>, Result.<jk>class</jk>).build();
 * 	<jv>cache</jv>.get(<jk>new</jk> String[]{<js>"a"</js>, <js>"b"</js>}, () -&gt; computeResult());
 * 	Result <jv>r</jv> = <jv>cache</jv>.get(<jk>new</jk> String[]{<js>"a"</js>, <js>"b"</js>}, () -&gt; computeResult());  <jc>// Cache hit!</jc>
 * </p>
 *
 * <h2 class='section'>Cache Behavior:</h2>
 * <ul class='spaced-list'>
 * 	<li>When a key is requested:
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
 * 	<li>The {@link #get(Object, Supplier)} method uses {@link ConcurrentHashMap#putIfAbsent(Object, Object)}
 * 		to minimize redundant computation in concurrent scenarios
 * 	<li>When max size is exceeded, entries are evicted according to the configured {@link CacheEviction} policy
 * 	<li>Statistics tracking uses {@link LongAdder} for thread-safe counting without locking
 * 	<li>For arrays, content-based hashing via {@link Arrays#hashCode(Object[])} ensures proper cache hits
 * </ul>
 *
 * <h2 class='section'>Examples:</h2>
 * <p class='bjava'>
 * 	<jc>// Simple cache with defaults using of()</jc>
 * 	Cache&lt;String,Integer&gt; <jv>cache</jv> = Cache.<jsm>of</jsm>(String.<jk>class</jk>, Integer.<jk>class</jk>).build();
 *
 * 	<jc>// Cache with custom configuration using of()</jc>
 * 	Cache&lt;Class&lt;?&gt;,ClassMeta&gt; <jv>classMetaCache</jv> = Cache
 * 		.<jsm>of</jsm>(Class.<jk>class</jk>, ClassMeta.<jk>class</jk>)
 * 		.maxSize(500)
 * 		.logOnExit(<js>"ClassMeta"</js>)
 * 		.build();
 *
 * 	<jc>// Complex generics using create()</jc>
 * 	Cache&lt;Class&lt;?&gt;,List&lt;AnnotationInfo&lt;Annotation&gt;&gt;&gt; <jv>annotationsCache</jv> =
 * 		Cache.&lt;Class&lt;?&gt;,List&lt;AnnotationInfo&lt;Annotation&gt;&gt;&gt;<jsm>create</jsm>()
 * 			.supplier(<jk>this</jk>::findClassAnnotations)
 * 			.build();
 *
 * 	<jc>// Disabled cache for testing</jc>
 * 	Cache&lt;String,Object&gt; <jv>disabledCache</jv> = Cache
 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Object.<jk>class</jk>)
 * 		.disableCaching()
 * 		.build();
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='link'><a class="doclink" href="../../../../../index.html#juneau-commons">Overview &gt; juneau-commons</a>
 * </ul>
 *
 * @param <K> The key type. Can be an array type for content-based key matching.
 * @param <V> The value type.
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals (argument/property names) read more clearly inline than as constants
	"java:S3776", // Cognitive complexity is inherent to the multi-key cache lookup and eviction logic
	"java:S5164" // Cleanup method provided: cleanup()
})
public class Cache<K,V> {

	/**
	 * Builder for creating configured {@link Cache} instances.
	 *
	 * <h2 class='section'>Example:</h2>
	 * <p class='bjava'>
	 * 	<jc>// Using of() for simple types</jc>
	 * 	Cache&lt;String,Pattern&gt; <jv>cache1</jv> = Cache
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
	 * 		.maxSize(200)
	 * 		.logOnExit(<js>"Pattern"</js>)
	 * 		.build();
	 *
	 * 	<jc>// Using create() for complex generics</jc>
	 * 	Cache&lt;Class&lt;?&gt;,List&lt;Method&gt;&gt; <jv>cache2</jv> =
	 * 		Cache.&lt;Class&lt;?&gt;,List&lt;Method&gt;&gt;<jsm>create</jsm>()
	 * 			.supplier(<jk>this</jk>::findMethods)
	 * 			.build();
	 * </p>
	 *
	 * <h2 class='section'>See Also:</h2>
	 * <ul>
	 * 	<li class='jm'>{@link Cache#of(Class, Class)}
	 * 	<li class='jm'>{@link Cache#create()}
	 * </ul>
	 *
	 * @param <K> The key type.
	 * @param <V> The value type.
	 */
	public static class Builder<K,V> {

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
		Function<K,V> supplier;
		CacheEviction eviction;       // null = not set by the caller
		boolean cacheModeSet;
		boolean maxSizeSet;

		Builder() {
			cacheMode = DEFAULT_CACHE_MODE;
			maxSize = DEFAULT_MAX_SIZE;
			logOnExit = DEFAULT_LOG_ON_EXIT;
			id = "Cache";
		}

		/**
		 * Builds a new {@link Cache} instance with the configured settings.
		 *
		 * @return A new immutable {@link Cache} instance.
		 */
		public Cache<K,V> build() {
			return new Cache<>(this);
		}

		/**
		 * Sets the caching mode for this cache.
		 *
		 * <p>
		 * Available modes:
		 * <ul>
		 * 	<li>{@link CacheMode#NONE NONE} - No caching (always invoke supplier)
		 * 	<li>{@link CacheMode#WEAK WEAK} - Weak caching (uses {@link WeakHashMap})
		 * 	<li>{@link CacheMode#FULL FULL} - Full caching (uses {@link ConcurrentHashMap}, default)
		 * </ul>
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// No caching for testing</jc>
		 * 	Cache&lt;String,Object&gt; <jv>cache1</jv> = Cache.<jsm>of</jsm>(String.<jk>class</jk>, Object.<jk>class</jk>)
		 * 		.cacheMode(CacheMode.<jsf>NONE</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Weak caching for Class metadata</jc>
		 * 	Cache&lt;Class&lt;?&gt;,ClassMeta&gt; <jv>cache2</jv> = Cache.<jsm>of</jsm>(Class.<jk>class</jk>, ClassMeta.<jk>class</jk>)
		 * 		.cacheMode(CacheMode.<jsf>WEAK</jsf>)
		 * 		.build();
		 *
		 * 	<jc>// Full caching (default)</jc>
		 * 	Cache&lt;String,Pattern&gt; <jv>cache3</jv> = Cache.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
		 * 		.cacheMode(CacheMode.<jsf>FULL</jsf>)
		 * 		.build();
		 * </p>
		 *
		 * @param value The caching mode.
		 * @return This object for method chaining.
		 */
		public Builder<K,V> cacheMode(CacheMode value) {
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
		public Builder<K,V> logOnExit(boolean value, String idValue) {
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
		 * 	Pattern cache:  hits=1523, misses=47, evictions=0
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
		public Builder<K,V> logOnExit(String value) {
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
		public Builder<K,V> maxSize(int value) {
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
		public Builder<K,V> eviction(CacheEviction value) {
			eviction = value;
			return this;
		}

		/**
		 * Shortcut for <c>eviction(CacheEviction.FIFO)</c>.
		 *
		 * @return This object for method chaining.
		 */
		public Builder<K,V> fifo() { return eviction(CacheEviction.FIFO); }

		/**
		 * Shortcut for <c>eviction(CacheEviction.CLOCK)</c>.
		 *
		 * @return This object for method chaining.
		 */
		public Builder<K,V> clock() { return eviction(CacheEviction.CLOCK); }

		/**
		 * Specifies the default supplier function for computing values when keys are not found.
		 *
		 * <p>
		 * This supplier will be used by {@link Cache#get(Object)} when a key is not in the cache.
		 * Individual lookups can override this supplier using {@link Cache#get(Object, Supplier)}.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	Cache&lt;String,Pattern&gt; <jv>cache</jv> = Cache
		 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
		 * 		.supplier(Pattern::compile)
		 * 		.build();
		 *
		 * 	<jc>// Uses default supplier</jc>
		 * 	Pattern <jv>p</jv> = <jv>cache</jv>.get(<js>"[a-z]+"</js>);
		 * </p>
		 *
		 * @param value The default supplier function. Can be <jk>null</jk> (calls to {@link Cache#get(Object)} will then always return <jk>null</jk>).
		 * @return This object for method chaining.
		 */
		public Builder<K,V> supplier(Function<K,V> value) {
			supplier = value;
			return this;
		}

		/**
		 * Enables thread-local caching.
		 *
		 * <p>
		 * When enabled, each thread gets its own separate cache instance. This is useful for
		 * thread-unsafe objects like {@link java.text.MessageFormat} that need to be cached per thread.
		 *
		 * <p>
		 * This is a shortcut for wrapping a cache in a {@link ThreadLocal}, but provides a cleaner API.
		 *
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Thread-local cache for MessageFormat instances</jc>
		 * 	Cache&lt;String,MessageFormat&gt; <jv>cache</jv> = Cache
		 * 		.<jsm>of</jsm>(String.<jk>class</jk>, MessageFormat.<jk>class</jk>)
		 * 		.maxSize(100)
		 * 		.<jsm>threadLocal</jsm>()
		 * 		.build();
		 * </p>
		 *
		 * <p>
		 * This is equivalent to:
		 * <p class='bjava'>
		 * 	ThreadLocal&lt;Cache&lt;String,MessageFormat&gt;&gt; <jv>cache</jv> =
		 * 		ThreadLocal.<jsm>withInitial</jsm>(() -&gt; Cache
		 * 			.<jsm>of</jsm>(String.<jk>class</jk>, MessageFormat.<jk>class</jk>)
		 * 			.maxSize(100)
		 * 			.build());
		 * </p>
		 *
		 * @return This object for method chaining.
		 */
		public Builder<K,V> threadLocal() {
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
		 * <h4 class='section'>Example:</h4>
		 * <p class='bjava'>
		 * 	<jc>// Weak caching for Class metadata</jc>
		 * 	Cache&lt;Class&lt;?&gt;,ClassMeta&gt; <jv>cache</jv> = Cache.<jsm>of</jsm>(Class.<jk>class</jk>, ClassMeta.<jk>class</jk>)
		 * 		.<jsm>weak</jsm>()
		 * 		.build();
		 * </p>
		 *
		 * @return This object for method chaining.
		 * @see #cacheMode(CacheMode)
		 */
		public Builder<K,V> weak() {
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
	 * 	Cache&lt;Class&lt;?&gt;,List&lt;AnnotationInfo&lt;Annotation&gt;&gt;&gt; <jv>cache</jv> =
	 * 		Cache.&lt;Class&lt;?&gt;,List&lt;AnnotationInfo&lt;Annotation&gt;&gt;&gt;<jsm>create</jsm>()
	 * 			.supplier(<jv>key</jv> -&gt; findAnnotations(<jv>key</jv>))
	 * 			.build();
	 * </p>
	 *
	 * @param <K> The key type.
	 * @param <V> The value type.
	 * @return A new builder for configuring the cache.
	 */
	public static <K,V> Builder<K,V> create() {
		return new Builder<>();
	}

	/**
	 * Creates a new {@link Builder} for constructing a cache.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache&lt;String,Pattern&gt; <jv>cache</jv> = Cache
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
	 * 		.maxSize(100)
	 * 		.build();
	 * </p>
	 *
	 * @param <K> The key type.
	 * @param <V> The value type.
	 * @param key The key type class (used for type safety).
	 * @param type The value type class.
	 * @return A new builder for configuring the cache.
	 */
	@SuppressWarnings({
		"java:S1172" // Parameters required for type inference in public API
	})
	public static <K,V> Builder<K,V> of(Class<K> key, Class<V> type) {
		return new Builder<>();
	}

	// Internal map holding cached values.
	// In WEAK mode this is a WeakHashMap keyed DIRECTLY on K (see mapKey()) so entries honor the weak-key
	// contract; in all other modes array keys are wrapped in a Tuple1<K> (see mapKey()) that provides content-based
	// equality; other keys are used directly.  The static key type is therefore Object.
	// If threadLocal is true, this is null and threadLocalMap is used instead.
	private final Map<Object,V> map;
	private final ThreadLocal<Map<Object,V>> threadLocalMap;

	private final boolean isThreadLocal;

	private final boolean isWeak;

	private final int maxSize;

	private final boolean disableCaching;

	private final Function<K,V> supplier;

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
	protected Cache(Builder<K,V> builder) {
		this.maxSize = builder.maxSize;
		this.disableCaching = builder.cacheMode == NONE;
		this.supplier = builder.supplier != null ? builder.supplier : key -> null;
		this.isThreadLocal = builder.threadLocal;
		this.isWeak = builder.cacheMode == WEAK;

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
				if (isWeak) {
					// WEAK mode keys the map directly on K (no Tuple1 wrapper) so entries stay
					// reachable exactly as long as the caller's key does.  See mapKey().
					this.threadLocalMap = ThreadLocal.withInitial(() -> synchronizedMap(new WeakHashMap<>()));
				} else {
					this.threadLocalMap = ThreadLocal.withInitial(() -> new ConcurrentHashMap<>());
				}
				this.map = null;
			} else {
				// Normal mode: shared map across all threads
				if (isWeak) {
					// WEAK mode keys the map directly on K (no Tuple1 wrapper) so entries stay
					// reachable exactly as long as the caller's key does.  See mapKey().
					this.map = synchronizedMap(new WeakHashMap<>());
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
		if (isThreadLocal && threadLocalMap != null)
			threadLocalMap.remove();
		if (isThreadLocal && threadLocalEvictor != null)
			threadLocalEvictor.remove();
	}

	/**
	 * Returns <jk>true</jk> if the cache contains a mapping for the specified key.
	 *
	 * @param key The key to check. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return <jk>true</jk> if the cache contains the key.
	 */
	public boolean containsKey(K key) {
		return evicting ? ev().containsKey(mapKey(key)) : getMap().containsKey(mapKey(key));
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
	 * Retrieves a cached value by key using the default supplier.
	 *
	 * <p>
	 * This method uses the default supplier configured via {@link Builder#supplier(Function)}.
	 * If no default supplier was configured, this method will throw a {@link NullPointerException}.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache&lt;String,Pattern&gt; <jv>cache</jv> = Cache
	 * 		.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>)
	 * 		.supplier(Pattern::compile)
	 * 		.build();
	 *
	 * 	<jc>// Uses default supplier</jc>
	 * 	Pattern <jv>p</jv> = <jv>cache</jv>.get(<js>"[0-9]+"</js>);
	 * </p>
	 *
	 * @param key The cache key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return The cached or computed value. May be <jk>null</jk> if the supplier returns <jk>null</jk>.
	 * @throws NullPointerException if no default supplier was configured.
	 */
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	public V get(K key) {
		if (! disableCaching) {
			var mk = mapKey(key);
			V v = evicting ? (V)ev().get(mk) : getMap().get(mk);
			if (v != null) {
				cacheHits.increment();
				return v;
			}
		}
		return get(key, () -> supplier.apply(key));
	}

	/**
	 * Retrieves a cached value by key, computing it if necessary using the provided supplier.
	 *
	 * <p>
	 * This method implements the cache-aside pattern:
	 * <ol>
	 * 	<li>If the key exists in the cache, return the cached value (cache hit)
	 * 	<li>If the key doesn't exist, invoke the supplier to compute the value
	 * 	<li>Store the computed value in the cache using {@link ConcurrentHashMap#putIfAbsent(Object, Object)}
	 * 	<li>Return the value
	 * </ol>
	 *
	 * <h4 class='section'>Behavior:</h4>
	 * <ul class='spaced-list'>
	 * 	<li>If the cache is disabled, always invokes the supplier without caching
	 * 	<li>If the cache exceeds {@link Builder#maxSize(int)}, makes room according to the cache's {@link CacheEviction} policy before storing the new value
	 * 	<li>The supplier runs outside any lock; when two threads compute the same key, the first stored value wins and is returned to both callers
	 * 	<li>Thread-safe: Multiple threads can safely call this method concurrently
	 * 	<li>The supplier may be called multiple times for the same key in concurrent scenarios
	 * 		(due to {@link ConcurrentHashMap#putIfAbsent(Object, Object)} semantics)
	 * 	<li><b>Array Keys:</b> Arrays are matched by content, not identity
	 * </ul>
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	Cache&lt;String,Pattern&gt; <jv>cache</jv> = Cache.<jsm>of</jsm>(String.<jk>class</jk>, Pattern.<jk>class</jk>).build();
	 *
	 * 	<jc>// First call: compiles pattern and caches it</jc>
	 * 	Pattern <jv>p1</jv> = <jv>cache</jv>.get(<js>"[0-9]+"</js>, () -&gt; Pattern.compile(<js>"[0-9]+"</js>));
	 *
	 * 	<jc>// Second call: returns cached pattern instantly</jc>
	 * 	Pattern <jv>p2</jv> = <jv>cache</jv>.get(<js>"[0-9]+"</js>, () -&gt; Pattern.compile(<js>"[0-9]+"</js>));
	 *
	 * 	<jsm>assert</jsm> <jv>p1</jv> == <jv>p2</jv>;  <jc>// Same instance</jc>
	 * </p>
	 *
	 * @param key The cache key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param supplier The supplier to compute the value if it's not in the cache. Must not be <jk>null</jk> or an {@link IllegalArgumentException} is thrown.
	 * @return The cached or computed value. May be <jk>null</jk> if the supplier returns <jk>null</jk>.
	 */
	public V get(K key, Supplier<V> supplier) {
		reqnn("supplier", supplier);
		if (disableCaching)
			return supplier.get();
		return evicting ? getEvicting(key, supplier) : getClearAll(key, supplier);
	}

	// Separate from get(K, Supplier) so each policy's compiled body stays small enough for callers to inline.
	private V getClearAll(K key, Supplier<V> supplier) {
		var m = getMap();
		var wrapped = mapKey(key);
		V v = m.get(wrapped);
		if (v != null) {
			cacheHits.increment();
			return v;
		}
		return computeAndStore(m, wrapped, supplier);
	}

	// Kept out of get(K, Supplier) so the hit path stays small enough for the JIT to inline.
	private V computeAndStore(Map<Object,V> m, Object wrapped, Supplier<V> supplier) {
		misses.increment();
		var n = size();
		if (n > maxSize) {
			evictions.add(n);
			clear();
		}
		var v = supplier.get();
		if (v == null)
			m.remove(wrapped);
		else {
			var winner = m.putIfAbsent(wrapped, v);
			if (nn(winner))
				v = winner;
		}
		return v;
	}

	/**
	 * Returns the total number of cache hits since this cache was created.
	 *
	 * <p>
	 * A cache hit occurs when {@link #get(Object)} or {@link #get(Object, Supplier)} finds an existing
	 * cached value for the requested key, avoiding the need to invoke the supplier.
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
	 * Explicit {@link #clear()} and {@link #remove(Object)} calls are not counted.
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
	 * Associates the specified value with the specified key in this cache.
	 *
	 * <p>
	 * Under {@link CacheEviction#FIFO} and {@link CacheEviction#CLOCK} the cache stays within its maximum size, evicting another entry if needed.
	 * Under {@link CacheEviction#CLEAR_ALL} a <c>put</c> never clears the cache, so repeated puts can grow it past the maximum size.
	 *
	 * @param key The cache key. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @param value The value to associate with the key.
	 * @return The previous value associated with the key, or <jk>null</jk> if there was no mapping.
	 */
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	public V put(K key, V value) {
		if (evicting) {
			var e = ev();
			var mk = mapKey(key);
			return (V)(value == null ? e.remove(mk) : e.put(mk, value));
		}
		var m = getMap();
		if (value == null)
			return m.remove(mapKey(key));
		return m.put(mapKey(key), value);
	}

	/**
	 * Removes the entry for the specified key from the cache.
	 *
	 * <p>
	 * Under {@link CacheEviction#FIFO} this is O(n) in the number of cached entries.
	 *
	 * @param key The key to remove. Can be <jk>null</jk> (null keys are supported like any other key).
	 * @return The previous value associated with the key, or <jk>null</jk> if there was no mapping.
	 */
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	public V remove(K key) {
		if (evicting)
			return (V)ev().remove(mapKey(key));
		return getMap().remove(mapKey(key));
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
	private V getEvicting(K key, Supplier<V> supplier) {
		var e = ev();
		var mk = mapKey(key);
		var v = (V)e.get(mk);
		if (nn(v)) {
			cacheHits.increment();
			return v;
		}
		return evictingMiss(e, mk, supplier);
	}

	// Kept out of getEvicting so the hit path stays small enough for the JIT to inline.
	@SuppressWarnings({
		"unchecked" // The evictor stores Object; V is enforced by the public API
	})
	private V evictingMiss(CacheEvictor e, Object mk, Supplier<V> supplier) {
		misses.increment();
		var v = supplier.get();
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
	private Map<Object,V> getMap() { return isThreadLocal ? threadLocalMap.get() : map; }

	/**
	 * Computes the backing-map key for the given caller key.
	 *
	 * <p>
	 * In {@link CacheMode#WEAK WEAK} mode the key is used <b>directly</b> as the {@link WeakHashMap} key so that
	 * an entry stays reachable exactly as long as the caller's key {@code K} is strongly reachable elsewhere, and
	 * becomes GC-eligible the moment the caller drops it - the documented weak-key contract.
	 *
	 * <p>
	 * WEAK mode must <b>never</b> wrap the key in a {@link Tuple1}, nor retain such a wrapper in any shared map.
	 * A {@link Tuple1} strongly holds its own weak key {@code K}, so a cache-held wrapper creates a
	 * {@code Cache -> Tuple1 -> K} strong path that pins the weak key forever - a self-reference
	 * leak that silently turns WEAK mode into a never-evicting FULL cache.  Do not "optimize" the wrapper back in
	 * for WEAK mode.  (Consequently array keys are matched by identity, not content, in WEAK mode; that is
	 * inherent to weak keying, whose retention necessarily tracks the caller's exact key object.)
	 *
	 * <p>
	 * All other modes wrap array keys (and <jk>null</jk>, which {@link ConcurrentHashMap} rejects) in a
	 * {@link Tuple1} for content-based equality.  Any other key is used directly, so the common lookup path takes
	 * no lock and allocates nothing.
	 *
	 * @param key The caller's key.
	 * @return The object to use as the backing-map key.
	 */
	private Object mapKey(K key) {
		return isWeak || (key != null && ! key.getClass().isArray()) ? key : Tuple1.of(key);
	}
}
