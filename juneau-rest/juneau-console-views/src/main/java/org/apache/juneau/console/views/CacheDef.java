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

import static org.apache.juneau.commons.utils.Shorts.*;

import java.time.*;
import java.util.*;

import org.apache.juneau.marshall.collections.*;

/**
 * The browser-side row cache settings of a {@link TableSpec} whose {@link TableSpec.DataMode#CACHED} data mode keeps a
 * local copy of the table's rows.
 *
 * <p>
 * The browser downloads the table once (see {@link CachedRows}), stores it in IndexedDB and answers paging, sorting and
 * search locally.  Every limit here is a safety valve: when the table is larger than {@link #maxRows()} or
 * {@link #maxBytes()} the page quietly uses server mode instead.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	CacheDef <jv>cache</jv> = CacheDef.<jsm>create</jsm>()
 * 		.maxRows(100_000)
 * 		.ttl(Duration.<jsm>ofHours</jsm>(4))
 * 		.syncTopic(<js>"orders.rows"</js>);
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link CachedRows}
 * 	<li class='jc'>{@link TableSpec}
 * </ul>
 */
public final class CacheDef {

	/** Default for {@link #maxRows(long)}. */
	public static final long DEFAULT_MAX_ROWS = 200_000L;

	/** Default for {@link #maxBytes(long)}: 150 million bytes of estimated JSON. */
	public static final long DEFAULT_MAX_BYTES = 150_000_000L;

	/** Default for {@link #ttl(Duration)}. */
	public static final Duration DEFAULT_TTL = Duration.ofHours(12);

	/** Default for {@link #loadChunkRows(int)}. */
	public static final int DEFAULT_LOAD_CHUNK_ROWS = 5_000;

	private long maxRows = DEFAULT_MAX_ROWS;
	private long maxBytes = DEFAULT_MAX_BYTES;
	private Duration ttl = DEFAULT_TTL;
	private int loadChunkRows = DEFAULT_LOAD_CHUNK_ROWS;
	private String syncTopic;
	private boolean worker;
	private boolean persist = true;
	private boolean urlStateKeyed = true;
	private String cacheUrl;

	private CacheDef() {}

	/**
	 * Creates a definition with every default.
	 *
	 * @return A new definition.
	 */
	public static CacheDef create() {
		return new CacheDef();
	}

	/**
	 * Sets the largest row count the browser caches.
	 *
	 * @param value The row cap.  Defaults to {@value #DEFAULT_MAX_ROWS}.  Must be positive.
	 * @return This object.
	 */
	public CacheDef maxRows(long value) {
		maxRows = value;
		return this;
	}

	/**
	 * Sets the largest estimated JSON size, in bytes, the browser caches.
	 *
	 * @param value The byte cap.  Defaults to {@value #DEFAULT_MAX_BYTES}.  Must be positive.
	 * @return This object.
	 */
	public CacheDef maxBytes(long value) {
		maxBytes = value;
		return this;
	}

	/**
	 * Sets how long a stored copy stays usable.
	 *
	 * @param value The time to live.  Defaults to 12 hours.  Must be positive.
	 * @return This object.
	 */
	public CacheDef ttl(Duration value) {
		ttl = value;
		return this;
	}

	/**
	 * Sets the rows per request when the browser loads the table in chunks instead of a stream.
	 *
	 * @param value The chunk size.  Defaults to {@value #DEFAULT_LOAD_CHUNK_ROWS}.  Must be positive.
	 * @return This object.
	 */
	public CacheDef loadChunkRows(int value) {
		loadChunkRows = value;
		return this;
	}

	/**
	 * Names the live-rows topic that keeps the cached copy current.
	 *
	 * <p>
	 * The card must also subscribe to the topic with the {@code rows} role.
	 *
	 * @param value The topic, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public CacheDef syncTopic(String value) {
		syncTopic = value;
		return this;
	}

	/**
	 * Sets whether the browser runs the cached query engine in a worker thread.
	 *
	 * @param value The flag.  Defaults to <jk>false</jk>.
	 * @return This object.
	 */
	public CacheDef worker(boolean value) {
		worker = value;
		return this;
	}

	/**
	 * Sets whether the copy is written to IndexedDB.
	 *
	 * <p>
	 * When <jk>false</jk> the rows live in memory for the life of the page only.  Use it for tables whose rows should not
	 * outlive the tab.
	 *
	 * @param value The flag.  Defaults to <jk>true</jk>.
	 * @return This object.
	 */
	public CacheDef persist(boolean value) {
		persist = value;
		return this;
	}

	/**
	 * Sets whether the page's URL-state request parameters are part of the cache key.
	 *
	 * @param value The flag.  Defaults to <jk>true</jk>: a different window or selection loads (and stores) its own copy.
	 * @return This object.
	 */
	public CacheDef urlStateKeyed(boolean value) {
		urlStateKeyed = value;
		return this;
	}

	/**
	 * Overrides the base URL of the cache endpoints.
	 *
	 * <p>
	 * By default the browser derives {@code head}, {@code snapshot} and {@code since} from the table's data URL.
	 *
	 * @param value The base URL (the endpoints are {@code <base>/head}, {@code <base>/snapshot}, {@code <base>/since}), or <jk>null</jk> for the default.
	 * @return This object.
	 */
	public CacheDef cacheUrl(String value) {
		cacheUrl = value;
		return this;
	}

	/** @return The row cap. */
	public long maxRows() { return maxRows; }

	/** @return The byte cap. */
	public long maxBytes() { return maxBytes; }

	/** @return The time to live. */
	public Duration ttl() { return ttl; }

	/** @return The chunk size. */
	public int loadChunkRows() { return loadChunkRows; }

	/** @return The live-rows topic, or <jk>null</jk>. */
	public String syncTopic() { return syncTopic; }

	/** @return Whether the engine runs in a worker. */
	public boolean worker() { return worker; }

	/** @return Whether the copy is persisted. */
	public boolean persist() { return persist; }

	/** @return Whether URL-state parameters are part of the cache key. */
	public boolean urlStateKeyed() { return urlStateKeyed; }

	/** @return The cache base URL override, or <jk>null</jk>. */
	public String cacheUrl() { return cacheUrl; }

	/**
	 * Checks the values.
	 *
	 * @param tableId The owning table's id, for the message.
	 * @throws IllegalStateException If a value is out of range.
	 */
	void validate(String tableId) {
		if (maxRows < 1)
			throw isex("TableSpec '%s' cache maxRows must be positive (was %s).", tableId, maxRows);
		if (maxBytes < 1)
			throw isex("TableSpec '%s' cache maxBytes must be positive (was %s).", tableId, maxBytes);
		if (ttl == null || ttl.isZero() || ttl.isNegative())
			throw isex("TableSpec '%s' cache ttl must be a positive duration (was %s).", tableId, ttl);
		if (loadChunkRows < 1)
			throw isex("TableSpec '%s' cache loadChunkRows must be positive (was %s).", tableId, loadChunkRows);
		if (syncTopic != null && syncTopic.isBlank())
			throw isex("TableSpec '%s' cache syncTopic must not be blank.", tableId);
	}

	/**
	 * Returns the catalog form of this definition, with the keys in a fixed order and absent optional values omitted.
	 *
	 * @return The catalog map.
	 */
	JsonMap toMap() {
		var m = new JsonMap();
		m.put("maxRows", maxRows);
		m.put("maxBytes", maxBytes);
		m.put("ttlMs", ttl.toMillis());
		m.put("loadChunkRows", loadChunkRows);
		if (syncTopic != null)
			m.put("syncTopic", syncTopic);
		m.put("worker", worker);
		m.put("persist", persist);
		m.put("urlStateKeyed", urlStateKeyed);
		if (cacheUrl != null)
			m.put("cacheUrl", cacheUrl);
		return m;
	}

	@Override /* Object */
	public String toString() {
		return "CacheDef" + toMap();
	}

	@Override /* Object */
	public boolean equals(Object o) {
		return o instanceof CacheDef c && maxRows == c.maxRows && maxBytes == c.maxBytes && Objects.equals(ttl, c.ttl)
			&& loadChunkRows == c.loadChunkRows && Objects.equals(syncTopic, c.syncTopic) && worker == c.worker
			&& persist == c.persist && urlStateKeyed == c.urlStateKeyed && Objects.equals(cacheUrl, c.cacheUrl);
	}

	@Override /* Object */
	public int hashCode() {
		return Objects.hash(maxRows, maxBytes, ttl, loadChunkRows, syncTopic, worker, persist, urlStateKeyed, cacheUrl);
	}
}
