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
package org.apache.juneau.console.datatables;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;

/**
 * The DataTables server-side-processing response envelope.
 *
 * <p>
 * Serializes (via the normal negotiated serializer) to the JSON shape DataTables expects from a server-side source:
 * <p class='bjson'>
 * 	{
 * 		<jf>draw</jf>: 1,
 * 		<jf>recordsTotal</jf>: 57,
 * 		<jf>recordsFiltered</jf>: 12,
 * 		<jf>data</jf>: [ ... ]
 * 	}
 * </p>
 *
 * <ul class='spaced-list'>
 * 	<li>{@link #getDraw() draw} &mdash; the draw counter echoed back from the request (cast to a number by DataTables).
 * 	<li>{@link #getRecordsTotal() recordsTotal} &mdash; total records before filtering.
 * 	<li>{@link #getRecordsFiltered() recordsFiltered} &mdash; records after filtering (before paging).
 * 	<li>{@link #getData() data} &mdash; the page of rows.
 * 	<li>{@link #getError() error} &mdash; optional error message (omitted from the response when <jk>null</jk>).
 * </ul>
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// A normal page of results.</jc>
 * 	DataTablesResults&lt;Person&gt; <jv>results</jv> = DataTablesResults.&lt;Person&gt;<jsm>create</jsm>()
 * 		.setDraw(<jv>request</jv>.getDraw())
 * 		.setRecordsTotal(<jv>page</jv>.total().orElse(0))
 * 		.setRecordsFiltered(<jv>page</jv>.matched().orElse(0))
 * 		.setData(<jv>page</jv>.rows());
 *
 * 	<jc>// An explicit application-level error envelope (HTTP 200; DataTablesQuery itself no longer builds one).</jc>
 * 	DataTablesResults&lt;Person&gt; <jv>errorResults</jv> = DataTablesResults.<jsm>error</jsm>(<jv>request</jv>.getDraw(), <js>"Unknown column 'x'."</js>);
 * </p>
 *
 * @param <T> The row type.
 */
public class DataTablesResults<T> {

	private int draw;
	private long recordsTotal;
	private long recordsFiltered;
	private List<T> data;
	private String error;
	private Map<String,Object> aggregates;
	private Map<String,Object> aggregatesMeta;
	private List<Map<String,Object>> groups;
	private Map<String,Object> groupsMeta;

	/**
	 * Constructor.
	 */
	public DataTablesResults() { /* All fields are populated via the fluent setters below. */ }

	/**
	 * Static creator.
	 *
	 * @param <T> The row type.
	 * @return A new empty {@link DataTablesResults}.
	 */
	public static <T> DataTablesResults<T> create() {
		return new DataTablesResults<>();
	}

	/**
	 * Builds an error envelope: the draw counter echoed back, no rows, and no counts, with the caller's error message.
	 *
	 * <p>
	 * For an application-level failure an endpoint wants to report with HTTP 200 so DataTables surfaces {@link #getError()
	 * error} through its {@code errMode}.  Note that {@code DataTablesQuery} no longer uses this for a
	 * {@code BeanQuerySyntaxException} (unknown column, too many search clauses, ...): since 2026-10-05 that propagates
	 * and is mapped centrally to HTTP 400 with an {@code X-BeanQuery-Error} header.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>return</jk> DataTablesResults.<jsm>error</jsm>(<jv>request</jv>.getDraw(), <js>"Unknown column 'x'."</js>);
	 * </p>
	 *
	 * @param <T> The row type.
	 * @param draw The draw counter to echo back.
	 * @param message The error message to show.
	 * @return A new {@link DataTablesResults} with only {@code draw} and {@code error} set.
	 */
	public static <T> DataTablesResults<T> error(int draw, String message) {
		return DataTablesResults.<T>create().setDraw(draw).setError(message);
	}

	/**
	 * Returns the draw counter.
	 *
	 * @return The draw counter.
	 */
	public int getDraw() {
		return draw;
	}

	/**
	 * Sets the draw counter.
	 *
	 * @param value The value.
	 * @return This object.
	 */
	public DataTablesResults<T> setDraw(int value) {
		this.draw = value;
		return this;
	}

	/**
	 * Returns the total record count before filtering.
	 *
	 * @return The total record count.
	 */
	public long getRecordsTotal() {
		return recordsTotal;
	}

	/**
	 * Sets the total record count before filtering.
	 *
	 * @param value The value.
	 * @return This object.
	 */
	public DataTablesResults<T> setRecordsTotal(long value) {
		this.recordsTotal = value;
		return this;
	}

	/**
	 * Returns the record count after filtering (before paging).
	 *
	 * @return The filtered record count.
	 */
	public long getRecordsFiltered() {
		return recordsFiltered;
	}

	/**
	 * Sets the record count after filtering (before paging).
	 *
	 * @param value The value.
	 * @return This object.
	 */
	public DataTablesResults<T> setRecordsFiltered(long value) {
		this.recordsFiltered = value;
		return this;
	}

	/**
	 * Returns the page of rows.
	 *
	 * @return The page of rows.  Can be <jk>null</jk>.
	 */
	public List<T> getData() {
		return data;
	}

	/**
	 * Sets the page of rows.
	 *
	 * @param value The value.
	 * @return This object.
	 */
	public DataTablesResults<T> setData(List<T> value) {
		this.data = value;
		return this;
	}

	/**
	 * Returns the optional error message.
	 *
	 * @return The error message, or <jk>null</jk> if none.
	 */
	public String getError() {
		return error;
	}

	/**
	 * Sets the optional error message.
	 *
	 * @param value The value.
	 * @return This object.
	 */
	public DataTablesResults<T> setError(String value) {
		this.error = value;
		return this;
	}

	/**
	 * Returns the footer totals, keyed by column name.
	 *
	 * <p>
	 * Present only when the request asked for them (see {@code DataTablesAggregates}); a column with no countable
	 * values maps to <jk>null</jk>.
	 *
	 * @return The totals, or <jk>null</jk> when the request asked for none.
	 */
	public Map<String,Object> getAggregates() {
		return aggregates;
	}

	/**
	 * Sets the footer totals.
	 *
	 * @param value The totals, keyed by column name.  Can be <jk>null</jk> to omit the field.
	 * @return This object.
	 */
	public DataTablesResults<T> setAggregates(Map<String,Object> value) {
		this.aggregates = u(cp(value));
		return this;
	}

	/**
	 * Returns the facts about how the totals were computed: {@code rows} read, {@code truncated} when the scan hit its
	 * cap, and {@code skipped} per-column counts of values that could not be read as numbers.
	 *
	 * @return The totals metadata, or <jk>null</jk> when the request asked for none.
	 */
	public Map<String,Object> getAggregatesMeta() {
		return aggregatesMeta;
	}

	/**
	 * Sets the totals metadata.
	 *
	 * @param value The metadata.  Can be <jk>null</jk> to omit the field.
	 * @return This object.
	 */
	public DataTablesResults<T> setAggregatesMeta(Map<String,Object> value) {
		this.aggregatesMeta = value;
		return this;
	}

	/**
	 * Returns the per-group counts and totals of a grouped table.
	 *
	 * <p>
	 * Present only when the request asked for them (see {@code DataTablesAggregates#attachGroups}).  Each entry is
	 * {@code {key:[...], count:n, aggregates:{column:total}}}, where {@code key} lists the group value of each group column
	 * (<jk>null</jk> for an empty value) and {@code count} is the number of rows in the group.
	 *
	 * @return The groups, or <jk>null</jk> when the request asked for none.
	 */
	public List<Map<String,Object>> getGroups() {
		return groups;
	}

	/**
	 * Sets the groups.
	 *
	 * @param value The groups.  Can be <jk>null</jk> to omit the field.
	 * @return This object.
	 */
	public DataTablesResults<T> setGroups(List<Map<String,Object>> value) {
		this.groups = u(cp(value));
		return this;
	}

	/**
	 * Returns the facts about how the groups were computed: {@code rows} read, {@code truncated} when the scan hit its
	 * cap, and {@code overflow} when the filtered set holds more distinct groups than the limit (no groups are then
	 * returned).
	 *
	 * @return The groups metadata, or <jk>null</jk> when the request asked for none.
	 */
	public Map<String,Object> getGroupsMeta() {
		return groupsMeta;
	}

	/**
	 * Sets the groups metadata.
	 *
	 * @param value The metadata.  Can be <jk>null</jk> to omit the field.
	 * @return This object.
	 */
	public DataTablesResults<T> setGroupsMeta(Map<String,Object> value) {
		this.groupsMeta = value;
		return this;
	}
}
