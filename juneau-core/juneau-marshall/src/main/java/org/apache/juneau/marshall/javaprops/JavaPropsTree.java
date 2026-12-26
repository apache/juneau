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
package org.apache.juneau.marshall.javaprops;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.util.*;
import java.util.function.*;

/**
 * Accumulates path/value entries and builds the nested map/list structure.
 *
 * <p>
 * Names create {@link LinkedHashMap} nodes (document order is kept) and list positions create {@link ArrayList}
 * nodes.  Positions must be exactly <c>0..n-1</c> with no gaps.  A path cannot be both a value and a container, and a
 * repeated leaf path takes the last value.  Leaves are {@link String} or <jk>null</jk>.
 *
 * <p>
 * The tree is bounded by the number of entries times the path depth, which the parser's input and depth limits
 * already bound.  Gaps are rejected, so a large position such as <c>a[999999999]</c> never allocates a large list.
 */
@SuppressWarnings({
	"java:S3776" // Branching is inherent to tree construction from flat keys
})
final class JavaPropsTree {

	private static final class Node {
		LinkedHashMap<String,Node> fields;
		TreeMap<Integer,Node> items;
		String leaf;
		boolean hasLeaf;
	}

	private final Node root = new Node();
	private final Supplier<Map<String,Object>> mapFactory;

	/**
	 * Constructor producing {@link LinkedHashMap} instances for map nodes.
	 */
	JavaPropsTree() {
		this(LinkedHashMap::new);
	}

	/**
	 * Constructor.
	 *
	 * @param mapFactory Creates the map for each map node.  Must not be <jk>null</jk>.
	 */
	JavaPropsTree(Supplier<Map<String,Object>> mapFactory) {
		this.mapFactory = mapFactory;
	}

	/**
	 * Returns <jk>true</jk> if no entries have been added.
	 *
	 * @return <jk>true</jk> if no entries have been added.
	 */
	boolean isEmpty() {
		return ! (root.hasLeaf || root.items != null || root.fields != null);
	}

	/**
	 * Adds an entry.
	 *
	 * @param path The path segments.  Empty for the root value.
	 * @param value The leaf value.  <jk>null</jk> for a key with no value.
	 * @throws IOException If the path conflicts with an earlier entry.
	 */
	void put(List<Object> path, String value) throws IOException {
		var n = root;
		for (var seg : path) {
			if (n.hasLeaf)
				throw ioex("Key path conflicts with a value already set at '%s'", JavaPropsPath.join(path));
			if (seg instanceof Integer idx) {
				if (n.fields != null)
					throw ioex("Key '%s' mixes list and map entries", JavaPropsPath.join(path));
				if (n.items == null)
					n.items = new TreeMap<>();
				n = n.items.computeIfAbsent(idx, k -> new Node());
			} else {
				if (n.items != null)
					throw ioex("Key '%s' mixes list and map entries", JavaPropsPath.join(path));
				if (n.fields == null)
					n.fields = new LinkedHashMap<>();
				n = n.fields.computeIfAbsent((String)seg, k -> new Node());
			}
		}
		if (n.fields != null || n.items != null)
			throw ioex("Key '%s' is both a value and a container", JavaPropsPath.join(path));
		n.hasLeaf = true;
		n.leaf = value;
	}

	/**
	 * Builds the structure.
	 *
	 * @return A {@link Map}, {@link List} or {@link String} (or <jk>null</jk>); an empty map if there were no entries.
	 * @throws IOException If list positions are not contiguous from 0.
	 */
	Object build() throws IOException {
		if (isEmpty())
			return mapFactory.get();
		return build(root);
	}

	private Object build(Node n) throws IOException {
		if (n.hasLeaf)
			return n.leaf;
		if (n.items != null) {
			List<Object> l = los(n.items.size());
			var expect = 0;
			for (var e : n.items.entrySet()) {
				if (e.getKey() != expect)
					throw ioex("List indices must be contiguous from 0: expected [%s] but found [%s]", expect, e.getKey());
				l.add(build(e.getValue()));
				expect++;
			}
			return l;
		}
		var m = mapFactory.get();
		for (var e : n.fields.entrySet())
			m.put(e.getKey(), build(e.getValue()));
		return m;
	}
}
