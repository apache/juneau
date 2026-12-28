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

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.marshall.collections.*;

/**
 * One datatable column's search configuration &mdash; its value {@link SearchType} and the optional
 * per-column {@link SearchOperatorSet}.
 *
 * <h2 class='section'>Operator gating</h2>
 * <p>
 * A column's offerable operators are modeled by a single {@link SearchOperatorSet}, never a string allow-list or a
 * separate custom-operator map.  A custom operator is simply a {@link SearchOperator} placed inside a set via
 * {@link SearchOperatorSet#standard()}, {@link SearchOperatorSet#with(SearchOperator)}, or
 * {@link SearchOperatorSet#of(SearchOperator...)}.
 * <ul>
 * 	<li><b>Set absent</b> (default): the column offers the entire type-applicable {@link SearchOperatorSet#standard()
 * 		standard} universe (or, when resolved against a table, the table-level set &mdash; see {@link ViewDef}).
 * 	<li><b>Set present</b> ({@link #operators(SearchOperatorSet)}): the column's set entirely <b>replaces</b> the
 * 		table-level set for this column; the effective operators are that set's
 * 		{@link SearchOperatorSet#forType(SearchType) type-applicable} members.
 * </ul>
 * <p>
 * An operator not on the effective set is a <b>reject</b> (the popup marks it invalid), never a silent rewrite
 * &mdash; see {@link #offers(String)}.
 *
 * <h2 class='section'>Mutability</h2>
 * <p>
 * Deliberately mutable, like {@link ViewDef} and {@link RegionDef}: a {@link Column} is a server-side authoring
 * bean built up once via fluent setters while constructing a view definition, not an
 * immutable value object.  Callers must not mutate one concurrently from more than one thread, and must not reuse
 * one across requests unless every request treats it as read-only after construction.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jc>// A searchable "status" column offering only $eq and $in, plus a custom "$mine" operator.</jc>
 * 	Column <jv>status</jv> = Column.<jsm>create</jsm>(<js>"status"</js>)
 * 		.label(<js>"Status"</js>)
 * 		.searchType(SearchType.<jsf>ID</jsf>)
 * 		.operators(SearchOperatorSet.<jsm>of</jsm>(
 * 			SearchOperatorSet.<jsm>standard</jsm>().get(<js>"$eq"</js>),
 * 			SearchOperatorSet.<jsm>standard</jsm>().get(<js>"$in"</js>),
 * 			SearchOperator.<jsm>create</jsm>(<js>"$mine"</js>, <js>"Assigned to me"</js>).types(SearchType.<jsf>ID</jsf>).build()));
 * </p>
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link SearchOperator}
 * 	<li class='jc'>{@link SearchOperatorSet}
 * 	<li class='jc'>{@link ViewDef}
 * </ul>
 */
@SuppressWarnings({
	"java:S1168", // null (not an empty map) is the wire contract: a non-searchable column omits the search block; an empty map would read as searchable.
	"java:S3776" // Validation and rendering chains many independent guards; splitting them adds no clarity.
})
public final class Column {

	/** The resize floor the client uses when {@link #minWidth(Integer)} is unset, in pixels. */
	public static final int DEFAULT_MIN_WIDTH = 48;

	private final String name;
	private String label;
	private String labelKey;
	private String derivedLabel;
	private String description;
	private SearchType searchType;
	private SearchOperatorSet operators;  // null means "inherit the table-level set".
	private Render render;
	private ExportFormat exportFormat;
	private String href;
	private String className;
	private boolean defaultVisible = true;
	private boolean html;
	private Integer width;
	private Integer minWidth;
	private Integer maxWidth;
	private boolean resizable = true;
	private Integer priority;
	private Aggregate aggregate;
	private String aggregateFormat;
	private boolean groupable;

	private Column(String name) {
		this.name = name;
	}

	/**
	 * Starts a new column definition.
	 *
	 * @param name The column name (matches the row-data key).  Must not be
	 * 	<jk>null</jk> or blank.
	 * @return A new column, not searchable until a {@link #searchType(SearchType)} is set.
	 * @throws IllegalArgumentException If {@code name} is <jk>null</jk> or blank.
	 */
	public static Column create(String name) {
		req(inb(name), "Column name must not be null or blank.");
		return new Column(name);
	}

	/**
	 * Sets the human-readable column label.
	 *
	 * @param value The label.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public Column label(String value) {
		label = value;
		return this;
	}

	/**
	 * Sets the key segment this column's label is looked up under, when the table resolves labels from a prefix.
	 *
	 * <p>
	 * Only meaningful with {@link TableSpec#labels(LabelSource, String)}: the label is then read from
	 * <c>&lt;prefix&gt;.col.&lt;segment&gt;</c> instead of <c>&lt;prefix&gt;.col.&lt;name&gt;</c>.  The segment is
	 * authoring-time state and is not part of the catalog.  Combining it with {@link #label(String)} is rejected when
	 * the table is validated.
	 *
	 * @param segment The key segment.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code segment} is <jk>null</jk> or blank.
	 */
	public Column labelKey(String segment) {
		if (ib(segment))
			throw iaex("Column '%s' labelKey must not be null or blank.", name);
		labelKey = segment;
		return this;
	}

	/** @return The label key segment, or <jk>null</jk>. */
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
	 * Sets optional help text for this column, shown in the View Settings dialog's detail strip when the column is
	 * selected.
	 *
	 * @param value The help text.  Can be <jk>null</jk> (no help text).
	 * @return This object.
	 */
	public Column description(String value) {
		description = value;
		return this;
	}

	/**
	 * Sets the column's value type, which governs both leaf semantics and the offerable built-in operators.  A
	 * column with no search type is not searchable.
	 *
	 * @param value The value type.  Can be <jk>null</jk> to mark the column non-searchable.
	 * @return This object.
	 */
	public Column searchType(SearchType value) {
		searchType = value;
		return this;
	}

	/**
	 * Sets this column's own {@link SearchOperatorSet} &mdash; it entirely replaces the table-level
	 * set for this column.
	 *
	 * @param value The operator set.  A <jk>null</jk> value clears it back to <i>absent</i> (inherit the table-level
	 * 	set, or {@link SearchOperatorSet#standard()} when there is none).
	 * @return This object.
	 */
	public Column operators(SearchOperatorSet value) {
		operators = value;
		return this;
	}

	/**
	 * Sets this column's cell renderer from the compact {@code "id:field"} string sugar.
	 *
	 * @param spec The render-id string, e.g. {@code "tag:status"}.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 */
	public Column render(String spec) {
		render = Render.parse(spec);
		return this;
	}

	/**
	 * Sets this column's cell renderer.
	 *
	 * @param value The renderer.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column render(Render value) {
		render = value;
		return this;
	}

	/**
	 * Sets how this column's value is written by a server export.
	 *
	 * <p>
	 * Only the format's id reaches the client column catalog (the conversion itself never does), so the browser's copy
	 * and CSV download follow the same cell rules.  Unset means the server chooses from each value's type (see
	 * {@link ExportFormat#defaultFor(Class)}) and the catalog carries no id.  Renderers and display templates never affect it.
	 *
	 * @param value The export format.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column exportFormat(ExportFormat value) {
		exportFormat = value;
		return this;
	}

	/**
	 * Returns the export format.
	 *
	 * @return The export format, or <jk>null</jk> if unset (choose from the property type).
	 */
	public ExportFormat exportFormat() {
		return exportFormat;
	}

	/**
	 * Sets the row-data interpolation template this column's rendered cell links to.
	 *
	 * <p>
	 * An {@code href} with no {@link #render(String) render} implies {@code render("linked")}; the catalog entry
	 * ({@link #toCatalogMap()}) carries that render.  An explicit render always wins, whichever order the two are set in.
	 *
	 * @param template The href template, e.g. {@code "{incidentUrl}"}.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column href(String template) {
		href = template;
		return this;
	}

	/**
	 * Sets a CSS class applied to this column's cells.
	 *
	 * @param css The class name(s).  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column className(String css) {
		className = css;
		return this;
	}

	/**
	 * Sets whether this column's cell values are rendered as raw HTML.
	 *
	 * <p>
	 * Defaults to <jk>false</jk>: a column without a {@link #render(Render) renderer} displays its values as escaped
	 * text. Only set this for columns whose values are trusted markup.
	 *
	 * @param v Whether cell values are raw HTML.
	 * @return This object.
	 */
	public Column html(boolean v) {
		html = v;
		return this;
	}

	/**
	 * Sets whether this column starts visible.
	 *
	 * <p>
	 * Defaults to <jk>true</jk>; only {@code false} is ever emitted by {@link #toCatalogMap()}.
	 *
	 * <p>
	 * A {@code false} value only hides the column when the client's {@code columnConfig} (juneau-config.js) is on; without it
	 * the column stays visible.
	 *
	 * @param v Whether the column starts visible.
	 * @return This object.
	 */
	public Column defaultVisible(boolean v) {
		defaultVisible = v;
		return this;
	}

	/**
	 * Sets the initial width of this column, in pixels.
	 *
	 * <p>
	 * A width the user has stored through resizing wins over this value; this one is only the starting width.
	 * Unset (the default) leaves the column at its natural width.  Checked by {@link TableSpec#validate()}.
	 *
	 * @param px The width in pixels.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column width(Integer px) {
		width = px;
		return this;
	}

	/**
	 * Sets the narrowest width, in pixels, a user can resize this column to.
	 *
	 * <p>
	 * The client uses {@value #DEFAULT_MIN_WIDTH} when unset.  Checked by {@link TableSpec#validate()}.
	 *
	 * @param px The minimum width in pixels.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column minWidth(Integer px) {
		minWidth = px;
		return this;
	}

	/**
	 * Sets the widest width, in pixels, a user can resize this column to.
	 *
	 * <p>
	 * Unset (the default) leaves the width unbounded apart from the client's auto-fit ceiling.  Checked by
	 * {@link TableSpec#validate()}.
	 *
	 * @param px The maximum width in pixels.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column maxWidth(Integer px) {
		maxWidth = px;
		return this;
	}

	/**
	 * Sets whether a user can resize this column.
	 *
	 * <p>
	 * Defaults to <jk>true</jk>; only {@code false} is ever emitted by {@link #toCatalogMap()}.  The table-level
	 * {@link TableSpec#columnResize(boolean)} switch applies first.
	 *
	 * @param v Whether the column can be resized.
	 * @return This object.
	 */
	public Column resizable(boolean v) {
		resizable = v;
		return this;
	}

	/**
	 * Sets the responsive priority of this column.
	 *
	 * <p>
	 * Only used when the table sets {@link TableSpec#responsive(boolean) responsive}.  Priority 1 never folds into the
	 * row detail; a higher number folds earlier when the table is too narrow.  Unset columns fold in reverse
	 * declaration order, and the first column never folds.  Checked by {@link TableSpec#validate()}.
	 *
	 * @param value The priority, 1 or more.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column priority(Integer value) {
		priority = value;
		return this;
	}

	/**
	 * Sets the footer total this column shows.
	 *
	 * <p>
	 * Declaring one on any column gives the table a footer.  {@link Aggregate#SUM} and {@link Aggregate#AVG} need a
	 * {@link SearchType#NUMERIC} column; {@link Aggregate#MIN} and {@link Aggregate#MAX} also take
	 * {@link SearchType#TIMESTAMP} and {@link SearchType#VERSION}; {@link Aggregate#COUNT} takes any type.  Checked by
	 * {@link TableSpec#validate()}.
	 *
	 * @param value The aggregate.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column aggregate(Aggregate value) {
		aggregate = value;
		return this;
	}

	/**
	 * Returns the footer aggregate.
	 *
	 * @return The aggregate, or <jk>null</jk> if the column has no footer total.
	 */
	public Aggregate aggregate() {
		return aggregate;
	}

	/**
	 * Sets the display format of this column's footer total, when it differs from the cells above it.
	 *
	 * <p>
	 * One of <js>"number"</js>, <js>"integer"</js>, <js>"percent"</js>, <js>"currency:CODE"</js> (for example
	 * <js>"currency:USD"</js>), <js>"date"</js>, <js>"datetime"</js> or <js>"raw"</js>.  The browser formats it in the
	 * reader's own locale; unset, a number shows with the locale's grouping.
	 *
	 * @param value The format token.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public Column aggregateFormat(String value) {
		aggregateFormat = value;
		return this;
	}

	/**
	 * Returns the footer total's display format.
	 *
	 * @return The format token, or <jk>null</jk> if unset.
	 */
	public String aggregateFormat() {
		return aggregateFormat;
	}

	/**
	 * Sets whether viewers can group the table's rows by this column.
	 *
	 * <p>
	 * A grouped table sorts by the group columns first, then by the viewer's own sort, and shows a collapsible header row
	 * where the group value changes.  {@link TableSpec#groupBy(String...)} must name only groupable columns.
	 *
	 * @param value <jk>true</jk> to allow grouping by this column.
	 * @return This object.
	 */
	public Column groupable(boolean value) {
		groupable = value;
		return this;
	}

	/**
	 * Returns whether viewers can group by this column.
	 *
	 * @return <jk>true</jk> if the column is groupable.
	 */
	public boolean groupable() {
		return groupable;
	}

	/**
	 * Builds this column's catalog entry: {@code key} and {@code label} (and {@code description} when set) plus the display ({@code render},
	 * {@code href}, {@code className}, {@code defaultVisible}) and search ({@code searchType},
	 * {@code searchOperators}, {@code customOperators}) metadata, flattened onto one entry, in the form the
	 * {@code datatables} card type resolves.
	 *
	 * <p>
	 * {@code searchOperators} is a list of operator <i>names</i> and {@code customOperators} a list of
	 * {@code {name,help}} maps for the custom ones.  Both are emitted only when this column has its own
	 * {@link #operators(SearchOperatorSet) operator set}; a column inheriting the table-level set emits just
	 * {@code searchType}, and a column with no search type emits neither.  See
	 * {@link #toCatalogMap(SearchOperatorSet)} to resolve the table-level set into the entry.
	 *
	 * <p>
	 * {@code label} falls back to {@link #name()} when unset.  A column with an {@code href} and no {@code render}
	 * emits {@code render} as the {@code linked} renderer.
	 *
	 * @return The catalog entry.
	 */
	public JsonMap toCatalogMap() {
		return toCatalogMap(null);
	}

	/**
	 * Builds this column's catalog entry like {@link #toCatalogMap()}, but emits the column's <i>effective</i>
	 * operator set: its own set if it has one, else {@code tableDefault}.
	 *
	 * <p>
	 * This is how a table-level set reaches the {@code datatables} card type, which reads operators per column.
	 * With no column set and a <jk>null</jk> {@code tableDefault}, only {@code searchType} is emitted.
	 *
	 * @param tableDefault The table-level operator set inherited by a column with none of its own.  Can be
	 * 	<jk>null</jk>.
	 * @return The catalog entry.
	 */
	public JsonMap toCatalogMap(SearchOperatorSet tableDefault) {
		var m = new JsonMap();
		m.put("key", name);
		m.put("label", label != null ? label : name);
		if (description != null)
			m.put("description", description);
		if (render != null)
			m.put("render", render);
		else if (href != null)
			m.put("render", Render.of("linked"));
		if (href != null)
			m.put("href", href);
		if (className != null)
			m.put("className", className);
		if (! defaultVisible)
			m.put("defaultVisible", false);
		if (html)
			m.put("html", true);
		if (width != null)
			m.put("width", width);
		if (minWidth != null)
			m.put("minWidth", minWidth);
		if (maxWidth != null)
			m.put("maxWidth", maxWidth);
		if (! resizable)
			m.put("resizable", false);
		if (priority != null)
			m.put("priority", priority);
		if (exportFormat != null)
			m.put("exportFormat", exportFormat.id());
		if (aggregate != null)
			m.put("aggregate", aggregate.wire());
		if (aggregateFormat != null)
			m.put("aggregateFormat", aggregateFormat);
		if (groupable)
			m.put("groupable", true);
		if (searchType != null) {
			m.put("searchType", searchType.wire());
			var effective = operators != null ? operators : tableDefault;
			if (effective != null) {
				var names = new ArrayList<String>();
				var customs = new ArrayList<Map<String,String>>();
				for (var op : effective.forType(searchType)) {
					names.add(op.name());
					if (op.isCustom()) {
						var cm = new LinkedHashMap<String,String>();
						cm.put("name", op.name());
						cm.put("help", op.help());
						customs.add(cm);
					}
				}
				m.put("searchOperators", names);
				if (! customs.isEmpty())
					m.put("customOperators", customs);
			}
		}
		return m;
	}

	/** @return The initial width in pixels, or <jk>null</jk> if unset. */
	public Integer width() {
		return width;
	}

	/** @return The minimum resize width in pixels, or <jk>null</jk> if unset. */
	public Integer minWidth() {
		return minWidth;
	}

	/** @return The maximum resize width in pixels, or <jk>null</jk> if unset. */
	public Integer maxWidth() {
		return maxWidth;
	}

	/** @return Whether a user can resize this column. */
	public boolean resizable() {
		return resizable;
	}

	/** @return The responsive priority, or <jk>null</jk> if unset. */
	public Integer priority() {
		return priority;
	}

	/** @return The column name. */
	public String name() {
		return name;
	}

	/** @return The column label, or <jk>null</jk>. */
	public String label() {
		return label;
	}

	/** @return The column help text, or <jk>null</jk>. */
	public String description() {
		return description;
	}

	/** @return The column value type, or <jk>null</jk> if the column is not searchable. */
	public SearchType searchType() {
		return searchType;
	}

	/**
	 * This column's own operator set, or <jk>null</jk> if absent (inherit the table-level set).
	 *
	 * @return The operator set, or <jk>null</jk>.
	 */
	public SearchOperatorSet operators() {
		return operators;
	}

	/** @return <jk>true</jk> if this column has a search type (and is therefore searchable). */
	public boolean searchable() {
		return searchType != null;
	}

	/**
	 * Resolves the effective operator set the header popup offers for this column, against the
	 * built-in {@link SearchOperatorSet#standard() standard} set as the fallback default.
	 *
	 * @return The effective operators, in the resolved set's order; empty when the column is not searchable.
	 */
	public List<SearchOperator> effectiveOperators() {
		return effectiveOperators(null);
	}

	/**
	 * Resolves the effective operator set the header popup offers for this column, inheriting the
	 * specified table-level set when this column has none of its own.
	 *
	 * @param tableDefault The table-level operator set to inherit when this column has none of its own.  Can be
	 * 	<jk>null</jk>, in which case {@link SearchOperatorSet#standard()} is used.
	 * @return The effective operators, in the resolved set's order; empty when the column is not searchable.
	 */
	public List<SearchOperator> effectiveOperators(SearchOperatorSet tableDefault) {
		if (searchType == null)
			return List.of();
		var inherited = tableDefault != null ? tableDefault : SearchOperatorSet.standard();
		var set = operators != null ? operators : inherited;
		return set.forType(searchType);
	}

	/**
	 * Whether the named operator is on this column's effective set &mdash; i.e. whether the popup offers it (and
	 * accepts it rather than rejecting it as invalid).
	 *
	 * @param opName The operator name, including the leading {@code $}.  Can be <jk>null</jk>.
	 * @return <jk>true</jk> if the operator is offered for this column.
	 */
	public boolean offers(String opName) {
		if (opName == null)
			return false;
		for (var op : effectiveOperators())
			if (eq(op.name(), opName))
				return true;
		return false;
	}

	/**
	 * Builds the per-column {@code search} block for the {@code VIEW_META} wire contract
	 * directly from author-catalog inputs, without the caller having to touch the search-engine beans.
	 *
	 * <p>
	 * This is the entry point the chrome/authoring layer uses: it takes only the wire token, the optional
	 * allowed-operator names, and the custom operators as plain {@code {name,help}} maps &mdash; so a chrome-only
	 * module that must not depend on the search engine can still emit a column's search block by calling here.
	 * Internally this builds a single {@link SearchOperatorSet}: an allow-list becomes
	 * {@link SearchOperatorSet#of(SearchOperator...)} with exactly the named operators (customs preferred over
	 * same-named built-ins), while an absent allow-list becomes {@link SearchOperatorSet#standard()} with each
	 * custom appended via {@link SearchOperatorSet#with(SearchOperator)}.
	 *
	 * @param name The column name (row-data key).  Must not be <jk>null</jk> or blank.
	 * @param searchTypeWire The wire {@link SearchType} token, or <jk>null</jk>.
	 * @param operatorAllowList The explicit allowed-operator names, or <jk>null</jk> for the default
	 * 	(the full type-applicable universe).
	 * @param customOperators Per-column custom operators as {@code {name,help}} maps; may be
	 * 	<jk>null</jk> or empty.
	 * @return The {@code {type, operators:[...]}} block, or <jk>null</jk> when {@code searchTypeWire} names no known
	 * 	type (a non-searchable column emits no search block).
	 */
	@SuppressWarnings({
		"java:S3776" // Allow-list vs. default branches with custom-operator merging read best inline.
	})
	public static JsonMap searchMeta(String name, String searchTypeWire, List<String> operatorAllowList, List<Map<String,String>> customOperators) {
		var type = SearchType.fromWire(searchTypeWire);
		if (type == null)
			return null;
		var customs = new LinkedHashMap<String,SearchOperator>();
		if (customOperators != null)
			for (var cm : customOperators)
				customs.put(cm.get("name"), SearchOperator.create(cm.get("name"), cm.get("help")).types(type).build());
		SearchOperatorSet set;
		if (operatorAllowList != null) {
			var ops = new ArrayList<SearchOperator>();
			for (var n : operatorAllowList) {
				var op = customs.get(n);
				if (op == null)
					op = SearchOperatorSet.standard().get(n);
				if (op != null)
					ops.add(op);
			}
			set = SearchOperatorSet.of(ops.toArray(new SearchOperator[0]));
		} else {
			set = SearchOperatorSet.standard();
			for (var op : customs.values())
				set = set.with(op);
		}
		return create(name).searchType(type).operators(set).searchMeta();
	}

	/**
	 * Serializes this column's effective search configuration to the {@code VIEW_META} {@code search} block: the wire
	 * {@link SearchType} token plus one entry per
	 * {@link #effectiveOperators() effective operator}, each carrying the metadata the header popup renders.
	 *
	 * <p>
	 * <c>help</c> is present only for custom operators; the popup supplies built-in help text from <c>juneau-search.js</c>.
	 *
	 * @return The {@code {type, operators:[{name,help,minArgs,maxArgs,combinator,custom}]}} block, or <jk>null</jk>
	 * 	if this column is not searchable.
	 */
	public JsonMap searchMeta() {
		return searchMeta(null);
	}

	/**
	 * Serializes this column's effective search configuration to the {@code VIEW_META} {@code search} block, inheriting
	 * the specified table-level operator set when this column has none of its
	 * own.
	 *
	 * @param tableDefault The table-level operator set to inherit when this column has none of its own.  Can be
	 * 	<jk>null</jk>, in which case {@link SearchOperatorSet#standard()} is used.
	 * @return The {@code {type, operators:[{name,help,minArgs,maxArgs,combinator,custom}]}} block, or <jk>null</jk>
	 * 	if this column is not searchable.
	 */
	public JsonMap searchMeta(SearchOperatorSet tableDefault) {
		if (searchType == null)
			return null;
		var operatorList = new JsonList();
		for (var op : effectiveOperators(tableDefault)) {
			var o = new JsonMap();
			o.put("name", op.name());
			if (op.help() != null)
				o.put("help", op.help());
			o.put("minArgs", op.minArgs());
			o.put("maxArgs", op.maxArgs());
			o.put("combinator", op.isCombinator());
			o.put("custom", op.isCustom());
			operatorList.add(o);
		}
		var search = new JsonMap();
		search.put("type", searchType.wire());
		search.put("operators", operatorList);
		return search;
	}
}
