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
package org.apache.juneau.console.bus;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.function.*;

/**
 * Builds and publishes row frames for a table card's {@code rows} role.
 *
 * <p>
 * A frame is <c>{schemaVersion:1, op:"upsert"|"remove", key, row?}</c>.  Frames are never retained: a late
 * subscriber starts from the table's own data URL, not from a replay.  The topic must be declared downstream (and not
 * retained) in the {@link BusPolicy}; a topic in a framework family cannot be declared, so it is refused here too.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	RowFrames <jv>rows</jv> = RowFrames.<jsm>create</jsm>(<jv>bus</jv>, <js>"app.orders"</js>);
 * 	<jv>rows</jv>.upsert(<js>"7"</js>, Map.<jsm>of</jsm>(<js>"id"</js>, <js>"7"</js>, <js>"status"</js>, <js>"SHIPPED"</js>));
 * 	<jv>rows</jv>.remove(<js>"7"</js>);
 * </p>
 */
public final class RowFrames {

	private static final int SCHEMA_VERSION = 1;

	private final ServerBus bus;
	private final String topic;

	private RowFrames(ServerBus bus, String topic) {
		this.bus = bus;
		this.topic = topic;
	}

	/**
	 * Creates a helper bound to one topic.
	 *
	 * @param bus The server bus.  Must not be <jk>null</jk>.
	 * @param topic The downstream topic the frames go to.
	 * @return A new helper.
	 * @throws IllegalArgumentException If the policy does not declare the topic downstream, or declares it retained.
	 */
	public static RowFrames create(ServerBus bus, String topic) {
		Objects.requireNonNull(bus, "bus");
		var retain = bus.policy().downstreamRetain(topic);
		if (retain.isEmpty())
			throw iaex("row-frame topic '%s' is not declared downstream in the policy (framework-family topics cannot be used)", topic);
		if (b(retain.get()))
			throw iaex("row-frame topic '%s' must not be retained", topic);
		return new RowFrames(bus, topic);
	}

	/**
	 * Publishes an upsert to every session granted the topic.
	 *
	 * @param key The row key.  Must be non-empty.
	 * @param row The full row.
	 * @return <jk>true</jk> if published.
	 * @throws IllegalArgumentException If the key is empty, or E-56 if the frame is larger than the policy's frame limit.
	 */
	public boolean upsert(String key, Map<String,Object> row) {
		return bus.publish(topic, frame("upsert", key, row));
	}

	/**
	 * Publishes a remove to every session granted the topic.
	 *
	 * @param key The row key.  Must be non-empty.
	 * @return <jk>true</jk> if published.
	 * @throws IllegalArgumentException If the key is empty.
	 */
	public boolean remove(String key) {
		return bus.publish(topic, frame("remove", key, null));
	}

	/**
	 * Publishes an upsert to the sessions the audience accepts.
	 *
	 * @param audience The session filter.
	 * @param key The row key.  Must be non-empty.
	 * @param row The full row.
	 * @return The number of sessions reached.
	 */
	public int upsertTo(Predicate<BusSession> audience, String key, Map<String,Object> row) {
		return bus.publishTo(audience, topic, frame("upsert", key, row));
	}

	/**
	 * Publishes a remove to the sessions the audience accepts.
	 *
	 * @param audience The session filter.
	 * @param key The row key.  Must be non-empty.
	 * @return The number of sessions reached.
	 */
	public int removeFrom(Predicate<BusSession> audience, String key) {
		return bus.publishTo(audience, topic, frame("remove", key, null));
	}

	private static Map<String,Object> frame(String op, String key, Map<String,Object> row) {
		if (ie(key))
			throw iaex("row-frame key must be non-empty");
		var m = new LinkedHashMap<String,Object>();
		m.put("schemaVersion", SCHEMA_VERSION);
		m.put("op", op);
		m.put("key", key);
		if (row != null)
			m.put("row", row);
		return m;
	}
}
