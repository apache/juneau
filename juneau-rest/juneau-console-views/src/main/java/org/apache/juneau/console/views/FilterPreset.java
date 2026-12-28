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

import java.util.*;
import java.util.regex.*;

import org.apache.juneau.console.views.TableSpec.*;
import org.apache.juneau.marshall.collections.*;

/**
 * An author-declared saved filter for a {@link TableSpec}: a named starting state (search text, column filters,
 * sort keys, visible columns and ribbon options) that users can apply, edit for themselves and reset.
 *
 * <p>
 * A preset is code only and is never stored by the browser; an edit a user makes is stored separately as a personal
 * override.  Column filter expressions use the same expression language as the {@code filter(...)} directive of the
 * shareable state URL and are not parsed on the server.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	table.filterPreset(
 * 		FilterPreset.<jsm>create</jsm>(<js>"open-orders"</js>)
 * 			.label(<js>"Open orders"</js>)
 * 			.search(<js>"rush"</js>)
 * 			.filter(<js>"status"</js>, <js>"$eq(open)"</js>)
 * 			.sort(<js>"total"</js>, Sort.<jsf>DESC</jsf>));
 * </p>
 *
 * <p>
 * Deliberately mutable, like {@link TableSpec}: build it once, then hand it to
 * {@link TableSpec#filterPreset(FilterPreset)}.
 */
public final class FilterPreset {

	/** Maximum number of sort keys. */
	static final int MAX_SORT_KEYS = 8;

	/** Maximum label length. */
	static final int MAX_LABEL_LENGTH = 128;

	private static final Pattern ID_PATTERN = Pattern.compile("^[a-z0-9-]{1,64}$");

	private final String id;
	private String label;
	private String labelKey;
	private String derivedLabel;
	private String search;
	private int revision = 1;
	private final Map<String,String> filters = new LinkedHashMap<>();
	private final List<String> sortColumns = new ArrayList<>();
	private final List<Sort> sortDirs = new ArrayList<>();
	private final List<String> visibleColumns = new ArrayList<>();
	private final Map<String,Object> options = new LinkedHashMap<>();

	private FilterPreset(String id) {
		this.id = id;
	}

	/**
	 * Creates a preset.
	 *
	 * @param id The stable id, matching {@code [a-z0-9-]{1,64}}.
	 * @return A new preset.
	 * @throws IllegalArgumentException If the id is <jk>null</jk> or not a valid id.
	 */
	public static FilterPreset create(String id) {
		if (id == null || ! ID_PATTERN.matcher(id).matches())
			throw iaex("FilterPreset id must be 1 to 64 characters of a-z, 0-9 and hyphen: '%s'.", id);
		return new FilterPreset(id);
	}

	/**
	 * Returns the id.
	 *
	 * @return The id.
	 */
	public String id() {
		return id;
	}

	/**
	 * Returns the label shown in the Saved filters list.
	 *
	 * @return The label, or <jk>null</jk> if not set.
	 */
	public String label() {
		return label;
	}

	/**
	 * Sets the label shown in the Saved filters list.
	 *
	 * @param v The label. Must not be blank.
	 * @return This object.
	 */
	public FilterPreset label(String v) {
		if (ib(v))
			throw iaex("FilterPreset '%s' label must not be blank.", id);
		label = v;
		return this;
	}

	/**
	 * Sets the key segment this preset's label is looked up under, when the table resolves labels from a prefix.
	 *
	 * <p>
	 * Only meaningful with {@link TableSpec#labels(LabelSource, String)}: the label is then read from
	 * <c>&lt;prefix&gt;.preset.&lt;segment&gt;</c> instead of <c>&lt;prefix&gt;.preset.&lt;id&gt;</c>.  The segment
	 * is authoring-time state and is not part of the serialized preset.  Combining it with {@link #label(String)} is
	 * rejected when the table is validated.
	 *
	 * @param segment The key segment.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code segment} is <jk>null</jk> or blank.
	 */
	public FilterPreset labelKey(String segment) {
		if (ib(segment))
			throw iaex("FilterPreset '%s' labelKey must not be null or blank.", id);
		labelKey = segment;
		return this;
	}

	/**
	 * Returns the label key segment.
	 *
	 * @return The segment, or <jk>null</jk> if not set.
	 */
	public String labelKey() {
		return labelKey;
	}

	boolean labelIsExplicit() {
		return label != null && ! (derivedLabel != null && eq(label, derivedLabel));
	}

	void derivedLabel(String value) {
		label = value;
		derivedLabel = value;
	}

	/**
	 * Sets the global search text.
	 *
	 * @param v The search text. <jk>null</jk> or empty means no search text.
	 * @return This object.
	 */
	public FilterPreset search(String v) {
		search = v;
		return this;
	}

	/**
	 * Sets the filter expression of one column.
	 *
	 * @param column The column key. Must not be blank.
	 * @param expression The filter expression, in the state URL's {@code filter(...)} language. Must not be blank.
	 * @return This object.
	 */
	public FilterPreset filter(String column, String expression) {
		if (ib(column) || ib(expression))
			throw iaex("FilterPreset '%s' filter column and expression must not be blank.", id);
		filters.put(column, expression);
		return this;
	}

	/**
	 * Appends one sort key.  Repeatable; later calls add secondary keys.
	 *
	 * @param column The column key. Must not be blank.
	 * @param dir The direction. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public FilterPreset sort(String column, Sort dir) {
		if (ib(column) || dir == null)
			throw iaex("FilterPreset '%s' sort column and direction are required.", id);
		sortColumns.add(column);
		sortDirs.add(dir);
		return this;
	}

	/**
	 * Sets the visible columns, in display order.  Only visibility and order are part of a preset's view.
	 *
	 * @param columns The column keys. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public FilterPreset visibleColumns(String...columns) {
		visibleColumns.clear();
		visibleColumns.addAll(List.of(rnn(columns)));
		return this;
	}

	/**
	 * Sets one ribbon option.
	 *
	 * @param name The option name. Must not be blank.
	 * @param value The value. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public FilterPreset option(String name, Object value) {
		if (ib(name) || value == null)
			throw iaex("FilterPreset '%s' option name and value are required.", id);
		options.put(name, value);
		return this;
	}

	/**
	 * Sets the revision.  Raise it when the preset changes, so users with an edited copy are told.
	 *
	 * @param v The revision. Must be at least 1.
	 * @return This object.
	 */
	public FilterPreset revision(int v) {
		if (v < 1)
			throw iaex("FilterPreset '%s' revision must be at least 1.", id);
		revision = v;
		return this;
	}

	/**
	 * Returns the column keys this preset refers to in filters, sort keys and visible columns.
	 *
	 * @return The column keys, in a stable order.
	 */
	List<String> referencedColumns() {
		var l = tl(filters.keySet());
		l.addAll(sortColumns);
		l.addAll(visibleColumns);
		return l;
	}

	int sortKeyCount() {
		return sortColumns.size();
	}

	/**
	 * Serializes this preset to its contract-body map.
	 *
	 * <p>
	 * Only the parts that were set are present.
	 *
	 * @return The map.
	 * @throws IllegalStateException If no label was set.
	 */
	public JsonMap toMap() {
		if (ib(label))
			throw isex("FilterPreset '%s' needs a label.", id);
		var m = new JsonMap();
		m.put("id", id);
		m.put("label", label);
		if (revision != 1)
			m.put("revision", revision);
		var f = new JsonMap();
		if (! ib(search))
			f.put("search", search);
		if (! filters.isEmpty())
			f.put("columns", cp(filters));
		if (! options.isEmpty())
			f.put("options", cp(options));
		if (! f.isEmpty())
			m.put("filter", f);
		if (! sortColumns.isEmpty()) {
			var s = new ArrayList<JsonMap>();
			for (var i = 0; i < sortColumns.size(); i++) {
				var e = new JsonMap();
				e.put("column", sortColumns.get(i));
				e.put("dir", sortDirs.get(i).wire());
				s.add(e);
			}
			m.put("sort", s);
		}
		if (! visibleColumns.isEmpty()) {
			var v = new JsonMap();
			v.put("visible", List.copyOf(visibleColumns));
			v.put("order", List.copyOf(visibleColumns));
			m.put("view", v);
		}
		return m;
	}
}
