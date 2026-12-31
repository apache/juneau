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
package org.apache.juneau.commons.beanquery;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.function.*;

/**
 * Describes a group-by over one or more fields, for {@link BeanQuerySession#group(BeanQuery, GroupBy)}.
 *
 * <p>
 * Instances are immutable: every setter returns a new instance.
 *
 * <h2 class='section'>Details</h2>
 * <ul>
 * 	<li>{@link #by(String...)} names the grouped fields; a group key has one entry per field.
 * 	<li>{@link #complete(int, List)} lists keys to emit even when no row has them.
 * 	<li>{@link #rows(int)} and {@link #rowsOffset(int)} keep a window of member rows per group.
 * 	<li>{@link #maxGroups(int)} and {@link #maxRows(long)} bound the work.
 * 	<li>{@link #reduce(Supplier, BiConsumer)} folds each group's rows into an accumulator.
 * </ul>
 *
 * <h2 class='section'>Example</h2>
 * <p class='bjava'>
 * 	GroupBy&lt;Void&gt; <jv>spec</jv> = GroupBy.<jsm>by</jsm>(<js>"stage"</js>, <js>"owner"</js>).complete(0, List.<jsm>of</jsm>(<js>"LEAD"</js>, <js>"WON"</js>)).rows(50);
 * 	Grouped&lt;Void&gt; <jv>out</jv> = <jv>session</jv>.group(<jv>query</jv>, <jv>spec</jv>);
 * </p>
 *
 * @param <A> The accumulator type; {@link Void} when no accumulator is used.
 */
public final class GroupBy<A> {

	/** The default value of {@link #maxGroups(int)}. */
	public static final int DEFAULT_MAX_GROUPS = 500;

	/** The default value of {@link #maxRows(long)}. */
	public static final long DEFAULT_MAX_ROWS = 100_000L;

	private final List<String> fields;
	private final Map<Integer,List<Object>> complete;
	private final int rows;
	private final int rowsOffset;
	private final int maxGroups;
	private final long maxRows;
	private final Supplier<A> init;
	private final BiConsumer<A,Map<String,Object>> add;

	private record Limits(int rows, int rowsOffset, int maxGroups, long maxRows) {}

	private GroupBy(List<String> fields, Map<Integer,List<Object>> complete, Limits limits, Supplier<A> init, BiConsumer<A,Map<String,Object>> add) {
		this.fields = fields;
		this.complete = complete;
		this.rows = limits.rows();
		this.rowsOffset = limits.rowsOffset();
		this.maxGroups = limits.maxGroups();
		this.maxRows = limits.maxRows();
		this.init = init;
		this.add = add;
	}

	/**
	 * Starts a spec grouping on the given fields.
	 *
	 * @param fields The fields, one or more.  Each must be non-blank and no field may repeat.
	 * @return A new spec with no accumulator, no member rows and the default limits.
	 * @throws IllegalArgumentException If no field is given, a field is blank, or a field repeats.
	 */
	public static GroupBy<Void> by(String...fields) {
		if (fields == null || fields.length == 0)
			throw iaex("GroupBy.by requires at least one field.");
		var l = new ArrayList<String>();
		for (var f : fields) {
			if (f == null || f.isBlank())
				throw iaex("GroupBy.by field must not be blank.");
			if (l.contains(f))
				throw iaex("GroupBy.by field is repeated: {0}.", f);
			l.add(f);
		}
		return new GroupBy<>(List.copyOf(l), Map.of(), new Limits(0, 0, DEFAULT_MAX_GROUPS, DEFAULT_MAX_ROWS), null, null);
	}

	/**
	 * Lists keys that are emitted even when no row has them.
	 *
	 * <p>
	 * A group is seeded only when every grouped field has a list; the seeded groups are the cross product of the lists.
	 *
	 * @param fieldIndex The index into {@link #fields()}.
	 * @param keys The keys.  A <jk>null</jk> entry stands for the blank key.
	 * @return A new spec.
	 * @throws IllegalArgumentException If {@code fieldIndex} is out of range or {@code keys} is <jk>null</jk>.
	 */
	public GroupBy<A> complete(int fieldIndex, List<?> keys) {
		if (fieldIndex < 0 || fieldIndex >= fields.size())
			throw iaex("GroupBy.complete fieldIndex is out of range: {0}.", fieldIndex);
		if (keys == null)
			throw iaex("GroupBy.complete keys must not be null.");
		var m = new TreeMap<>(complete);
		m.put(fieldIndex, Collections.unmodifiableList(new ArrayList<Object>(keys)));
		return new GroupBy<>(fields, Collections.unmodifiableMap(m), new Limits(rows, rowsOffset, maxGroups, maxRows), init, add);
	}

	/**
	 * Sets how many member rows each group keeps, in the query's sort order.
	 *
	 * @param perGroup The row count; zero (the default) keeps no rows.
	 * @return A new spec.
	 * @throws IllegalArgumentException If negative.
	 */
	public GroupBy<A> rows(int perGroup) {
		if (perGroup < 0)
			throw iaex("GroupBy.rows must not be negative: {0}.", perGroup);
		return new GroupBy<>(fields, complete, new Limits(perGroup, rowsOffset, maxGroups, maxRows), init, add);
	}

	/**
	 * Sets how many leading rows of each group are skipped before the kept window starts.
	 *
	 * @param offset The offset.
	 * @return A new spec.
	 * @throws IllegalArgumentException If negative.
	 */
	public GroupBy<A> rowsOffset(int offset) {
		if (offset < 0)
			throw iaex("GroupBy.rowsOffset must not be negative: {0}.", offset);
		return new GroupBy<>(fields, complete, new Limits(rows, offset, maxGroups, maxRows), init, add);
	}

	/**
	 * Sets the most groups to build; rows with a further new key are dropped and flagged as overflow, while rows for the groups already built are still counted.
	 *
	 * @param n The limit.  Must be positive.
	 * @return A new spec.
	 * @throws IllegalArgumentException If not positive.
	 */
	public GroupBy<A> maxGroups(int n) {
		if (n < 1)
			throw iaex("GroupBy.maxGroups must be positive: {0}.", n);
		return new GroupBy<>(fields, complete, new Limits(rows, rowsOffset, n, maxRows), init, add);
	}

	/**
	 * Sets the most matching rows to read.
	 *
	 * @param n The limit.  Must not be negative.
	 * @return A new spec.
	 * @throws IllegalArgumentException If negative.
	 */
	public GroupBy<A> maxRows(long n) {
		if (n < 0)
			throw iaex("GroupBy.maxRows must not be negative: {0}.", n);
		return new GroupBy<>(fields, complete, new Limits(rows, rowsOffset, maxGroups, n), init, add);
	}

	/**
	 * Folds each group's rows into an accumulator.
	 *
	 * @param <B> The accumulator type.
	 * @param init Creates one accumulator per group.  Must not be <jk>null</jk>.
	 * @param add Folds one row into its group's accumulator.  Must not be <jk>null</jk>.
	 * @return A new spec.
	 */
	public <B> GroupBy<B> reduce(Supplier<B> init, BiConsumer<B,Map<String,Object>> add) {
		reqnn("init", init);
		reqnn("add", add);
		return new GroupBy<>(fields, complete, new Limits(rows, rowsOffset, maxGroups, maxRows), init, add);
	}

	/**
	 * Returns the grouped fields.
	 *
	 * @return An unmodifiable list, never empty.
	 */
	public List<String> fields() {
		return fields;
	}

	/**
	 * Returns the keys seeded for one field.
	 *
	 * @param fieldIndex The index into {@link #fields()}.
	 * @return The keys, or <jk>null</jk> when none were given for that field.
	 */
	public List<Object> completeKeys(int fieldIndex) {
		return complete.get(fieldIndex);
	}

	/**
	 * Returns the member rows kept per group.
	 *
	 * @return The row count, zero when no rows are kept.
	 */
	public int rows() {
		return rows;
	}

	/**
	 * Returns the number of leading rows skipped per group.
	 *
	 * @return The offset.
	 */
	public int rowsOffset() {
		return rowsOffset;
	}

	/**
	 * Returns the most groups built.
	 *
	 * @return The limit.
	 */
	public int maxGroups() {
		return maxGroups;
	}

	/**
	 * Returns the most rows read.
	 *
	 * @return The limit.
	 */
	public long maxRows() {
		return maxRows;
	}

	/**
	 * Returns the accumulator factory.
	 *
	 * @return The factory, or <jk>null</jk> when no accumulator is used.
	 */
	public Supplier<A> init() {
		return init;
	}

	/**
	 * Returns the accumulator fold.
	 *
	 * @return The fold, or <jk>null</jk> when no accumulator is used.
	 */
	public BiConsumer<A,Map<String,Object>> add() {
		return add;
	}
}
