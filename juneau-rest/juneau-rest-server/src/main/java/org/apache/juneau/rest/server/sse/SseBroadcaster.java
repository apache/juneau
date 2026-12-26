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

import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.*;

import org.apache.juneau.marshall.sse.*;

/**
 * In-memory server-side SSE broadcaster.
 */
@SuppressWarnings({
	"resource" // SseSubscription returned by subscribe() is owned by the caller; the broadcaster only closes replaced or removed ones in subscribe()
})
public class SseBroadcaster {

	private static final Logger LOGGER = Logger.getLogger(SseBroadcaster.class.getName());
	private static final int DEFAULT_QUEUE_SIZE = 1024;

	/**
	 * Default maximum number of concurrent subscribers.
	 */
	public static final int DEFAULT_MAX_SUBSCRIBERS = 10_000;

	/**
	 * Creates a broadcaster with the default queue size.
	 *
	 * @return A new broadcaster.
	 */
	public static SseBroadcaster create() {
		return new SseBroadcaster(DEFAULT_QUEUE_SIZE);
	}

	private final int queueSize;
	private final int maxSubscribers;
	private final ConcurrentMap<String,SseSubscription> subscriptions;
	private final AtomicInteger occupancy = new AtomicInteger();

	/**
	 * Constructor.
	 *
	 * @param queueSize The per-subscriber queue size.
	 */
	public SseBroadcaster(int queueSize) {
		this(queueSize, DEFAULT_MAX_SUBSCRIBERS);
	}

	/**
	 * Constructor.
	 *
	 * @param queueSize The per-subscriber queue size.
	 * @param maxSubscribers The maximum number of concurrent subscribers.  Subscribing with a new id once the limit is
	 * 	reached fails; replacing an existing id is always allowed.
	 */
	public SseBroadcaster(int queueSize, int maxSubscribers) {
		if (queueSize <= 0)
			throw iaex("queueSize must be greater than 0.");
		if (maxSubscribers <= 0)
			throw iaex("maxSubscribers must be greater than 0.");
		this.queueSize = queueSize;
		this.maxSubscribers = maxSubscribers;
		subscriptions = new ConcurrentHashMap<>();
	}

	/**
	 * Creates or replaces a subscriber.
	 *
	 * <p>
	 * The identifier must not be derived from request input (for example a header or query value), because each distinct
	 * identifier holds a subscriber until it is closed.  Use a server-generated identifier, such as a random value tied
	 * to the authenticated session.
	 *
	 * @param id The subscriber identifier. Must not be <jk>null</jk> or empty.
	 * @return A new subscription.
	 * @throws IllegalStateException If the subscriber limit has been reached and the identifier is not already subscribed.
	 */
	public SseSubscription subscribe(String id) {
		if (isEmpty(id))
			throw iaex("id cannot be null or empty.");
		var subscription = new SseSubscription(id, queueSize, this::removeSubscriber);
		var replaced = new SseSubscription[1];
		subscriptions.compute(id, (k, v) -> {
			if (v == null && occupancy.incrementAndGet() > maxSubscribers) {
				occupancy.decrementAndGet();
				throw isex("Maximum number of SSE subscribers reached (%s).", maxSubscribers);
			}
			replaced[0] = v;
			return subscription;
		});
		if (replaced[0] != null)
			replaced[0].close();
		return subscription;
	}

	/**
	 * Publishes an event to all active subscribers.
	 *
	 * @param event The event to publish. Can be <jk>null</jk> (ignored).
	 */
	public void publish(SseEvent event) {
		if (event == null)
			return;
		subscriptions.values().forEach(x -> {
			if (x.offer(event))
				LOGGER.fine(() -> "SSE queue overflow for subscriber " + x.getId() + ", dropped oldest event.");
		});
	}

	void removeSubscriber(String id) {
		// Called back from SseSubscription.close().  Only remove the entry when it is the closed subscription: when
		// subscribe(id) replaces a subscriber, the map already holds the new one, which must stay open.
		subscriptions.computeIfPresent(id, (k, v) -> {
			if (! v.isClosed())
				return v;
			occupancy.decrementAndGet();
			return null;
		});
	}
}
