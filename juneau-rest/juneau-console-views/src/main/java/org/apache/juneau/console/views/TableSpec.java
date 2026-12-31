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

import static org.apache.juneau.commons.utils.CollectionUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.util.*;
import java.util.logging.*;
import java.util.regex.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.marshaller.Json;
import org.apache.juneau.console.widgets.Op;

/**
 * Java description of one datatables view: data source, columns, ribbon, row styling, row actions, row detail,
 * selection and bulk actions. It replaces hand-written {@code <@card type="datatables">} JSON5
 * for apps that build pages in Java, and {@link #toCardBody()} serializes to exactly the card body the FTL path
 * produces. All behavior (paging, search, rendering, actions) stays in {@code juneau-views.js}; this type never
 * calls a card-type handler directly — see the class's rendering note on {@link #toCardBody()}.
 *
 * <p>
 * {@link Column#defaultVisible(boolean) Column.defaultVisible(false)} only hides a column when the client's
 * {@code columnConfig} (juneau-config.js) is on; it is a display preference, not an access rule.  A server export
 * accepts any column the spec lists, hidden by default or not, and a viewer can show or request it.  To keep a column
 * from a viewer, narrow the query session with
 * {@code BeanQuerySession.Builder.restrictColumns(String...)}: a column the session does not have is refused by the
 * table query and by the export alike.
 *
 * <p>
 * A server export orders rows by the viewer's sort and then by {@link #rowIdField(String) rowIdField} ascending, so
 * rows with equal sort values come out in row-id order.  The table's own query endpoint does not add that tiebreaker,
 * so ties can be ordered differently on screen.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	TableSpec <jv>t</jv> = TableSpec.<jsm>create</jsm>(<js>"slo"</js>)
 * 		.rowType(SloPod.<jk>class</jk>)
 * 		.dataUrl(<js>"/rest/slo/data"</js>)
 * 		.defaultOrder(<js>"pod"</js>, TableSpec.Sort.<jsf>ASC</jsf>)
 * 		.columns(
 * 			Column.<jsm>create</jsm>(<js>"pod"</js>).label(<js>"Pod"</js>).className(<js>"ssc-id-cell"</js>),
 * 			Column.<jsm>create</jsm>(<js>"incidentKey"</js>).label(<js>"Incident"</js>).render(<js>"linked"</js>).href(<js>"{incidentUrl}"</js>),
 * 			Column.<jsm>create</jsm>(<js>"rootCause"</js>).label(<js>"Root cause"</js>).defaultVisible(<jk>false</jk>))
 * 		.ribbon(RibbonItem.<jsm>refresh</jsm>(), RibbonItem.<jsm>exportButtons</jsm>(<js>"export-copy"</js>, <js>"csv"</js>))
 * 		.rowClass(<js>"analysisState"</js>, Op.<jsf>EQ</jsf>, <js>"degraded"</js>, <js>"row-degraded"</js>)
 * 		.rowActions(RowAction.<jsm>create</jsm>(<js>"analyze"</js>).label(<js>"Analyze pod"</js>)
 * 			.endpoint(<js>"/rest/slo/analyze"</js>).method(RowAction.Method.<jsf>POST</jsf>))
 * 		.detail(RowDetail.<jsm>create</jsm>(<js>"/rest/slo/data/{id}"</js>).title(<js>"{pod}"</js>)
 * 			.region(RegionDef.<jsm>create</jsm>(<js>"slo-detail"</js>).populate(<js>"slo-detail"</js>)));
 * 	<jv>t</jv>.validate();
 * 	Map&lt;String,Object&gt; <jv>body</jv> = <jv>t</jv>.toCardBody();   // the unwrapped catalog
 * </p>
 */
@SuppressWarnings({
	"java:S1192", // Duplicated literals read more clearly inline than as constants.
	"java:S3776" // Validation and rendering chains many independent guards; splitting them adds no clarity.
})
public final class TableSpec implements Handled<TableSpec> {

	/** Where a view's rows come from. Wire tokens are lowercase. */
	public enum DataMode {

		/** Paging, sorting and search run client-side, against the full {@code dataUrl} payload. */
		CLIENT("client"),

		/** Paging, sorting and search are delegated to {@code dataUrl} on every draw. */
		SERVER("server"),

		/**
		 * The browser keeps a local copy of every row (see {@link CacheDef} and {@link CachedRows}) and answers paging, sorting
		 * and search itself; {@code dataUrl} remains the server-mode fallback.
		 */
		CACHED("cached");

		private final String wire;

		DataMode(String wire) {
			this.wire = wire;
		}

		/** @return The lowercase wire token. */
		public String wire() {
			return wire;
		}
	}

	/** A default-sort direction. Wire tokens are lowercase. */
	public enum Sort {

		/** Ascending. */
		ASC("asc"),

		/** Descending. */
		DESC("desc");

		private final String wire;

		Sort(String wire) {
			this.wire = wire;
		}

		/** @return The lowercase wire token. */
		public String wire() {
			return wire;
		}
	}

	/** Id grammar shared with cards and nav nodes. Mirrors {@code $defs/id} in {@code juneau-page.schema.json}. */
	private static final Set<String> URL_STATE_BUILTINS = Set.of("day", "ids", "window");
	private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,63}$");

	private static final Logger LOG = Logger.getLogger(TableSpec.class.getName());

	/**
	 * Default matching-row count above which a server export runs as a background job.
	 */
	public static final long DEFAULT_EXPORT_ASYNC_ABOVE = 50_000L;

	/**
	 * Default hard cap on exported rows.
	 */
	public static final long DEFAULT_EXPORT_MAX_ROWS = 1_000_000L;

	/** Highest number of simultaneous sort keys; matches the server default and the URL-state codec. */
	public static final int MAX_SORT_KEYS_LIMIT = 8;

	/** The default for {@link #copyMaxRows(int)}. */
	public static final int COPY_MAX_ROWS_DEFAULT = 10_000;

	/** The default for {@link #aggregateMaxRows(int)}. */
	public static final int AGGREGATE_MAX_ROWS_DEFAULT = 100_000;

	/** The default for {@link #footerLabel(String)}. */
	public static final String FOOTER_LABEL_DEFAULT = "Total";

	/** The default for {@link #groupMaxGroups(int)}. */
	public static final int GROUP_MAX_GROUPS_DEFAULT = 500;

	/** The most columns {@link #groupBy(String...)} takes. */
	public static final int GROUP_COLUMNS_LIMIT = 2;

	/** The upper bound for {@link #copyMaxRows(int)}. */
	public static final int COPY_MAX_ROWS_LIMIT = 100_000;

	private static final Pattern STICKY_LENGTH = Pattern.compile("\\d+(\\.\\d+)?(px|em|rem|vh|dvh|svh|lvh|%)");

	private static final Pattern EXPORT_FILENAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

	private final String id;
	private String rowType;
	private Class<?> rowTypeClass;
	private String dataUrl;
	private DataMode dataMode;
	private CacheDef cache;
	private final List<JsonMap> defaultOrder = new ArrayList<>();
	private final List<Column> columns = new ArrayList<>();
	private LabelSource labelSource;
	private String labelPrefix;
	private final Set<String> unresolvedLabelKeys = new LinkedHashSet<>();
	private SearchOperatorSet operators;
	private boolean noSearchTypesWarned;
	private final List<RibbonItem> ribbon = new ArrayList<>();
	private final List<JsonMap> rowClassRules = new ArrayList<>();
	private final List<RowAction> rowActions = new ArrayList<>();
	private RowDetail detail;
	private SelectionDef selection;
	private String rowIdField;
	private String exportUrl;
	private Long exportAsyncAbove;
	private Long exportMaxRows;
	private String exportFilename;
	private BulkMutateDef bulk;
	private Long pollIntervalMs;
	private String columnSearchHelpUrl;
	private String quickStatsId;
	private List<QuickStat> quickStats;
	private boolean primary;
	private Object columnConfig;
	private Boolean copyLink;
	private Object stickyHeader;
	private Integer maxSortKeys;
	private Boolean keyboardGrid;
	private Integer freezeColumns;
	private Boolean columnResize;
	private Boolean responsive;
	private Integer copyMaxRows;
	private String footerLabel;
	private FooterScope footerScope;
	private Integer aggregateMaxRows;
	private final List<String> groupBy = new ArrayList<>();
	private Boolean groupCollapsedByDefault;
	private Boolean groupHeaderCount;
	private Integer groupMaxGroups;
	private BoardDef board;
	private View defaultView = View.TABLE;
	private Boolean savedFiltersInRibbon;
	private final List<FilterPreset> filterPresets = new ArrayList<>();
	private String defaultFilter;
	private Boolean cleanAddress;
	private Boolean pausePollingWhileEditing;
	private String cssClass;
	private final Map<String,Map<String,Object>> urlState = new LinkedHashMap<>();

	private final ModelBlock model;

	private TableSpec(String id) {
		this.id = id;
		this.model = new ModelBlock("table", id);
	}

	@Override /* Handled */
	public ModelBlock modelBlock() { return model; }

	@Override /* Handled */
	public TableSpec self() { return this; }

	/** @return Whether this table, its row detail or any of its ribbon items holds an inline handler reference. */
	public boolean hasInlineHandlers() {
		return model.hasInline() || ribbon.stream().anyMatch(r -> r.modelBlock().hasInline()) || (detail != null && detail.modelBlock().hasInline());
	}

	/**
	 * Starts a new table definition.
	 *
	 * @param id The table's card id. Must not be <jk>null</jk> or blank, and must match
	 * 	{@code ^[A-Za-z][A-Za-z0-9_-]{0,63}$}.
	 * @return A new {@link TableSpec}, with no columns or {@code dataUrl} yet set.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk>, blank, or malformed.
	 */
	public static TableSpec create(String id) {
		if (ib(id))
			throw iaex("TableSpec id must not be null or blank.");
		if (! ID_PATTERN.matcher(id).matches())
			throw iaex("TableSpec id '%s' must match ^[A-Za-z][A-Za-z0-9_-]{0,63}$.", id);
		return new TableSpec(id);
	}

	/**
	 * Sets the row type by its simple name, as {@code TableCatalog} did.  The name is documentation metadata; the class
	 * is also read by {@link #toCardBody()} to give a date column that sets no {@link Column#exportFormat(ExportFormat)}
	 * the {@code iso} export format, so the browser copy writes the same date text as the server export.
	 *
	 * @param type The row type. Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public TableSpec rowType(Class<?> type) {
		rowType = type == null ? null : type.getSimpleName();
		rowTypeClass = type;
		return this;
	}

	/**
	 * Sets the row type by name directly.
	 *
	 * @param name The row type name. Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public TableSpec rowType(String name) {
		rowType = name;
		rowTypeClass = null;
		return this;
	}

	/**
	 * Sets the table's data source URL.
	 *
	 * @param url The URL. Required by {@link #validate()}.
	 * @return This object.
	 */
	public TableSpec dataUrl(String url) {
		dataUrl = url;
		return this;
	}

	/**
	 * Sets whether paging/sorting/search run client-side or against {@code dataUrl} on every draw.
	 *
	 * @param mode The mode. Defaults to {@link DataMode#CLIENT} when never called (omitted from the wire, since
	 * 	{@code juneau-views.js} already defaults to client mode).
	 * @return This object.
	 */
	public TableSpec dataMode(DataMode mode) {
		dataMode = mode;
		return this;
	}

	/**
	 * Sets the browser row-cache settings used when {@link #dataMode(DataMode)} is {@link DataMode#CACHED}.
	 *
	 * @param value The cache settings.  <jk>null</jk> means every default.
	 * @return This object.
	 */
	public TableSpec cache(CacheDef value) {
		cache = value;
		return this;
	}

	/**
	 * Appends one default sort column. Repeatable — later calls add secondary sort keys.
	 *
	 * @param column The column name. Must not be <jk>null</jk> or blank.
	 * @param dir The sort direction. Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code column} is <jk>null</jk>/blank, or {@code dir} is <jk>null</jk>.
	 */
	public TableSpec defaultOrder(String column, Sort dir) {
		if (ib(column))
			throw iaex("TableSpec defaultOrder column must not be null or blank.");
		if (dir == null)
			throw iaex("TableSpec defaultOrder direction must not be null.");
		var m = new JsonMap();
		m.put("key", column);
		m.put("dir", dir.wire());
		defaultOrder.add(m);
		return this;
	}

	/**
	 * Appends columns, in display order.
	 *
	 * @param cols The columns. Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code cols} names a {@link Column#name()} already appended by an
	 * 	earlier call.
	 */
	public TableSpec columns(Column...cols) {
		for (var c : cols) {
			for (var existing : columns)
				if (eq(existing.name(), c.name()))
					throw iaex("TableSpec '%s' declares column '%s' twice.", id, c.name());
			columns.add(c);
			resolveLabel(c);
		}
		return this;
	}

	/**
	 * Resolves column, saved-filter and row-action labels from a label source by convention.
	 *
	 * <p>
	 * An element that has no explicit label takes its text from <c>&lt;prefix&gt;.col.&lt;id&gt;</c> (columns),
	 * <c>&lt;prefix&gt;.preset.&lt;id&gt;</c> (saved filters) or <c>&lt;prefix&gt;.action.&lt;id&gt;</c> (row
	 * actions).  An element's <c>labelKey(segment)</c> replaces the <c>&lt;id&gt;</c> part of its key; an explicit
	 * <c>label(...)</c> always wins.  A key the source does not have leaves the element's label at its id, and the
	 * missed key is listed by {@link #unresolvedLabelKeys()} so a test can fail on it.
	 *
	 * <p>
	 * The position of this call in the builder chain does not matter: elements already added are resolved now and
	 * later ones as they are added.  Calling it again re-resolves only the labels that an earlier call derived.
	 * Text that is not a column, preset or action label (confirm text, tabs, dialogs, titles) is not touched.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	TableSpec.<jsm>create</jsm>(<js>"contacts"</js>)
	 * 		.labels(<jv>source</jv>, <js>"app.contacts"</js>)
	 * 		.columns(Column.<jsm>create</jsm>(<js>"accountName"</js>).labelKey(<js>"account"</js>));  <jc>// app.contacts.col.account</jc>
	 * </p>
	 *
	 * @param source Where labels come from.  Must not be <jk>null</jk>.
	 * @param prefix The key prefix of this table.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code source} is <jk>null</jk> or {@code prefix} is <jk>null</jk> or blank.
	 */
	public TableSpec labels(LabelSource source, String prefix) {
		if (source == null)
			throw iaex("TableSpec '%s' labels source must not be null.", id);
		if (ib(prefix))
			throw iaex("TableSpec '%s' labels prefix must not be null or blank.", id);
		labelSource = source;
		labelPrefix = prefix;
		unresolvedLabelKeys.clear();
		columns.forEach(this::resolveLabel);
		filterPresets.forEach(this::resolveLabel);
		rowActions.forEach(this::resolveLabel);
		resolveBulkLabels();
		if (board != null)
			board.actions().forEach(this::resolveLabel);
		return this;
	}

	/**
	 * Returns the label keys that {@link #labels(LabelSource, String)} could not find in its source.
	 *
	 * <p>
	 * Each listed element kept its id as its label.  The list is empty when every key resolved or when no
	 * {@code labels(...)} was set.
	 *
	 * @return An unmodifiable list of full keys, in the order they were looked up.
	 */
	public List<String> unresolvedLabelKeys() {
		return List.copyOf(unresolvedLabelKeys);
	}

	private String lookupLabel(String family, String segment) {
		var key = labelPrefix + '.' + family + '.' + segment;
		var v = labelSource.find(key);
		if (ib(v)) {
			unresolvedLabelKeys.add(key);
			return null;
		}
		return v;
	}

	private void resolveLabel(Column c) {
		if (labelSource == null || c.labelIsExplicit())
			return;
		var v = lookupLabel("col", c.labelKey() != null ? c.labelKey() : c.name());
		c.derivedLabel(v != null ? v : c.name());
	}

	private void resolveLabel(FilterPreset p) {
		if (labelSource == null || p.labelIsExplicit())
			return;
		var v = lookupLabel("preset", p.labelKey() != null ? p.labelKey() : p.id());
		p.derivedLabel(v != null ? v : p.id());
	}

	private void resolveLabel(RowAction a) {
		if (labelSource == null || a.labelIsExplicit())
			return;
		var v = lookupLabel("action", a.labelKey() != null ? a.labelKey() : a.id);
		a.derivedLabel(v != null ? v : a.id);
	}

	private void resolveBulkLabels() {
		if (bulk != null && bulk.actions != null)
			bulk.actions.forEach(this::resolveLabel);
	}

	private void validateLabelKeys() {
		for (var c : columns)
			checkLabelKey("Column", c.name(), c.labelKey(), c.labelIsExplicit());
		for (var p : filterPresets)
			checkLabelKey("FilterPreset", p.id(), p.labelKey(), p.labelIsExplicit());
		for (var a : rowActions)
			checkLabelKey("RowAction", a.id, a.labelKey(), a.labelIsExplicit());
		if (bulk != null && bulk.actions != null)
			for (var a : bulk.actions)
				checkLabelKey("RowAction", a.id, a.labelKey(), a.labelIsExplicit());
		if (board != null)
			for (var a : board.actions())
				checkLabelKey("RowAction", a.id, a.labelKey(), a.labelIsExplicit());
	}

	private void checkLabelKey(String kind, String elementId, String labelKey, boolean explicitLabel) {
		if (labelKey == null)
			return;
		if (labelSource == null)
			throw isex("%s '%s' sets labelKey '%s' but TableSpec '%s' has no labels(...).", kind, elementId, labelKey, id);
		if (explicitLabel)
			throw isex("%s '%s' sets both label and labelKey '%s'; use one.", kind, elementId, labelKey);
	}

	/**
	 * Sets the table-level default {@link SearchOperatorSet}, inherited by any searchable column that declares
	 * none of its own.
	 *
	 * @param table The operator set. Can be <jk>null</jk> to clear it back to absent.
	 * @return This object.
	 */
	public TableSpec operators(SearchOperatorSet table) {
		operators = table;
		return this;
	}

	/**
	 * Appends ribbon (toolbar) items, in display order.
	 *
	 * @param items The items. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec ribbon(RibbonItem...items) {
		var next = new ArrayList<>(ribbon);
		next.addAll(List.of(items));
		RibbonItem.validateList(id, next);
		ribbon.addAll(List.of(items));
		return this;
	}

	/**
	 * Appends the ribbon items of a list, such as the result of {@link Ribbons.Standard#build()}.
	 *
	 * @param items The items.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec ribbon(List<RibbonItem> items) {
		return ribbon(items.toArray(RibbonItem[]::new));
	}

	/**
	 * Appends a value-based row-class rule ({@code juneau-views.js}'s {@code evaluateRowClassRules}):
	 * a row whose {@code field} is {@link Op#EQ eq}/{@link Op#NE ne} the given value gets {@code cssClass} added
	 * to its {@code <tr>}.
	 *
	 * @param field The row-data field to test. Must not be <jk>null</jk> or blank.
	 * @param op The operator. Must be {@link Op#EQ} or {@link Op#NE}.
	 * @param value The comparison value. Must not be <jk>null</jk>.
	 * @param cssClass The CSS class to add on a match (serialized as the wire key {@code class}). Must not be
	 * 	<jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If any argument is missing, or {@code op} does not take a value.
	 */
	public TableSpec rowClass(String field, Op op, Object value, String cssClass) {
		checkRowClassCommon(field, op, cssClass);
		if (! op.requiresValue())
			throw iaex("TableSpec '%s' rowClass on '%s': op '%s' takes no value.", id, field, op.wire());
		if (value == null)
			throw iaex("TableSpec '%s' rowClass on '%s': op '%s' requires a value.", id, field, op.wire());
		var m = new JsonMap();
		m.put("field", field);
		m.put("op", op.wire());
		m.put("value", value);
		m.put("class", cssClass);
		rowClassRules.add(m);
		return this;
	}

	/**
	 * Appends a presence-based row-class rule: a row whose {@code field} is {@link Op#PRESENT present}/
	 * {@link Op#ABSENT absent} gets {@code cssClass} added to its {@code <tr>}.
	 *
	 * @param field The row-data field to test. Must not be <jk>null</jk> or blank.
	 * @param op The operator. Must be {@link Op#PRESENT} or {@link Op#ABSENT}.
	 * @param cssClass The CSS class to add on a match (serialized as the wire key {@code class}). Must not be
	 * 	<jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If any argument is missing, or {@code op} requires a value.
	 */
	public TableSpec rowClass(String field, Op op, String cssClass) {
		checkRowClassCommon(field, op, cssClass);
		if (op.requiresValue())
			throw iaex("TableSpec '%s' rowClass on '%s': op '%s' requires a value.", id, field, op.wire());
		var m = new JsonMap();
		m.put("field", field);
		m.put("op", op.wire());
		m.put("class", cssClass);
		rowClassRules.add(m);
		return this;
	}

	private void checkRowClassCommon(String field, Op op, String cssClass) {
		if (ib(field))
			throw iaex("TableSpec '%s' rowClass field must not be null or blank.", id);
		if (op == null)
			throw iaex("TableSpec '%s' rowClass op must not be null.", id);
		if (op.isCollectionOp())
			throw iaex("TableSpec '%s' rowClass on '%s': op '%s' is not supported; use eq, ne, present or absent.", id, field, op.wire());
		if (ib(cssClass))
			throw iaex("TableSpec '%s' rowClass cssClass must not be null or blank.", id);
	}

	/**
	 * Appends row actions, in menu order.
	 *
	 * @param actions The actions. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec rowActions(RowAction...actions) {
		for (var a : actions) {
			rowActions.add(a);
			resolveLabel(a);
		}
		return this;
	}

	/**
	 * Appends row actions from a list, in menu order.
	 *
	 * @param actions The actions. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec rowActions(List<RowAction> actions) {
		for (var a : actions) {
			rowActions.add(a);
			resolveLabel(a);
		}
		return this;
	}

	/**
	 * Sets the per-row detail panel.
	 *
	 * @param value The detail config. Can be <jk>null</jk> to clear it.
	 * @return This object.
	 */
	public TableSpec detail(RowDetail value) {
		detail = value == null ? null : value.copy();
		return this;
	}

	/**
	 * Sets the row-selection opt-in.
	 *
	 * @param value The selection config. Can be <jk>null</jk> to clear it.
	 * @return This object.
	 */
	public TableSpec selection(SelectionDef value) {
		selection = value;
		return this;
	}

	/**
	 * Sets the row-id field without enabling selection.
	 *
	 * <p>
	 * Names the row-data key that identifies each row, so a {@link #detail(RowDetail) row detail} can address its row
	 * on a table that has no selection column.  The detail resolves its row id from this field first, then from the
	 * {@link #selection(SelectionDef) selection}'s row-id field, then from a column named <js>"id"</js> or
	 * <js>"name"</js>.  When a selection is also set, both must name the same field.
	 *
	 * @param value The row-data key. Can be <jk>null</jk> to clear it.
	 * @return This object.
	 */
	public TableSpec rowIdField(String value) {
		rowIdField = value;
		return this;
	}

	/**
	 * Sets the app endpoint that accepts the export envelope (typically a sibling of the query endpoint).
	 *
	 * @param value The endpoint URL.  Required when the ribbon has a server {@link RibbonItem#export(String...) export} item.
	 * @return This object.
	 */
	public TableSpec exportUrl(String value) {
		exportUrl = value;
		return this;
	}

	/**
	 * Sets the matching-row count above which an export runs as a background job.
	 *
	 * @param value Must be at least 1 and at most {@link #exportMaxRows(long)}.  Default {@value #DEFAULT_EXPORT_ASYNC_ABOVE}.
	 * @return This object.
	 */
	public TableSpec exportAsyncAbove(long value) {
		exportAsyncAbove = value;
		return this;
	}

	/**
	 * Sets the hard cap on exported rows; larger exports are refused with a 413.
	 *
	 * @param value Default {@value #DEFAULT_EXPORT_MAX_ROWS}.
	 * @return This object.
	 */
	public TableSpec exportMaxRows(long value) {
		exportMaxRows = value;
		return this;
	}

	/**
	 * Sets the base filename (no extension, no path characters); the server appends a UTC timestamp and extension.
	 *
	 * @param value Must match {@code [A-Za-z0-9._-]{1,64}}.  Default is the table id.
	 * @return This object.
	 */
	public TableSpec exportFilename(String value) {
		exportFilename = value;
		return this;
	}

	/**
	 * Returns the export endpoint.
	 *
	 * @return The export endpoint, or <jk>null</jk>.
	 */
	public String exportUrl() {
		return exportUrl;
	}

	/**
	 * Returns the async threshold.
	 *
	 * @return The async threshold, falling back to {@link #DEFAULT_EXPORT_ASYNC_ABOVE}.
	 */
	public long exportAsyncAbove() {
		return or(exportAsyncAbove, DEFAULT_EXPORT_ASYNC_ABOVE);
	}

	/**
	 * Returns the row cap.
	 *
	 * @return The row cap, falling back to {@link #DEFAULT_EXPORT_MAX_ROWS}.
	 */
	public long exportMaxRows() {
		return or(exportMaxRows, DEFAULT_EXPORT_MAX_ROWS);
	}

	/**
	 * Returns the base export filename.
	 *
	 * @return The base filename, falling back to the table id.
	 */
	public String exportFilename() {
		return or(exportFilename, id);
	}

	/**
	 * Sets the bulk-mutate opt-in. Requires {@link #selection(SelectionDef)} to also be set.
	 *
	 * @param value The bulk config. Can be <jk>null</jk> to clear it.
	 * @return This object.
	 */
	public TableSpec bulk(BulkMutateDef value) {
		bulk = value;
		resolveBulkLabels();
		return this;
	}

	/**
	 * Sets the help link shown in the column-search popover.
	 *
	 * @param v An {@code http(s)} URL or a root-relative path.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code v} is blank or uses any other scheme.
	 */
	public TableSpec columnSearchHelpUrl(String v) {
		if (ib(v) || ! (v.startsWith("https://") || v.startsWith("http://") || (v.startsWith("/") && ! v.startsWith("//"))))
			throw iaex("TableSpec '%s' columnSearchHelpUrl must be an http(s) URL or a root-relative path, not '%s'.", id, v);
		columnSearchHelpUrl = v;
		return this;
	}

	/**
	 * Sets the auto-refresh poll interval.
	 *
	 * @param ms The interval in milliseconds. Must be positive.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code ms} is not positive.
	 */
	public TableSpec pollIntervalMs(long ms) {
		if (ms <= 0)
			throw iaex("TableSpec '%s' pollIntervalMs must be positive.", id);
		pollIntervalMs = ms;
		return this;
	}

	/**
	 * Sets the table's quick-stats strip.
	 *
	 * @param id The strip's own id, serialized as {@code quickStats.id}. Must not be <jk>null</jk> or blank.
	 * @param items The tiles, in display order. Must not be empty.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk>/blank, or {@code items} is empty.
	 */
	public TableSpec quickStats(String id, QuickStat...items) {
		if (ib(id))
			throw iaex("TableSpec quickStats id must not be null or blank.");
		if (items.length == 0)
			throw iaex("TableSpec quickStats requires at least one item.");
		quickStatsId = id;
		quickStats = List.of(items);
		return this;
	}

	/**
	 * Declares URL-state directives this table's address bar carries, so their values reach the table's server requests.
	 *
	 * <p>
	 * Each name selects one of the built-in directives ({@code day}, {@code ids} or {@code window}); any other name is
	 * refused, because this method does not register codecs and the page contract only carries the built-ins.  A name
	 * not yet declared is emitted as an empty configuration object, which means the directive's defaults; a name already
	 * declared keeps its configuration (for example a {@code day} param set by {@link #urlStateDayParam(String)}).  This
	 * method never clears configuration.  Directives are emitted in the order they were first declared.  The call is
	 * atomic: every name is validated before any is declared, so if one is refused nothing is changed.
	 *
	 * @param names The directive names; each one of {@code day}, {@code ids} or {@code window}.
	 * @return This object.
	 * @throws IllegalArgumentException If a name is null, blank or not a built-in directive.
	 */
	public TableSpec urlState(String...names) {
		for (var n : names)
			checkUrlStateName(n);
		for (var n : names)
			urlState.putIfAbsent(n, new LinkedHashMap<>());
		return this;
	}

	/**
	 * Declares the {@code day} URL-state directive and names the request query parameter it sends the selected day under.
	 *
	 * <p>
	 * {@code urlState("day")} sends the day as a {@code day} parameter; this form is for a server whose parameter has
	 * another name.  The directive is emitted as {@code urlState.day.param}, in the position {@code day} was first
	 * declared.  Calling this again replaces the parameter name (the last call wins).
	 *
	 * @param param The query-parameter name; must match {@code ^[A-Za-z][A-Za-z0-9_-]{0,63}$}.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code param} is null, blank, or malformed.
	 */
	public TableSpec urlStateDayParam(String param) {
		if (ib(param))
			throw iaex("urlState day param must not be null or blank.");
		checkUrlStateParam("day param", param);
		urlState.computeIfAbsent("day", k -> new LinkedHashMap<>()).put("param", param);
		return this;
	}

	/**
	 * Declares a URL-state directive together with its options.
	 *
	 * <p>
	 * This is the configurable form of {@link #urlState(String...)} for the three built-in directives; every option the
	 * client's built-in codecs accept can be expressed, so a page needs no hand-written map to configure one:
	 * <ul>
	 * 	<li>{@code ids} &mdash; {@code param} (request parameter name, default {@code ids}) and {@code max} (an integer
	 * 		&gt;= 1, default 200).
	 * 	<li>{@code window} &mdash; {@code params}, a map that may hold {@code start} and/or {@code end} (the request
	 * 		parameter names, defaults {@code start}/{@code end}).
	 * 	<li>{@code day} &mdash; {@code param} (request parameter name, default {@code day}); same as
	 * 		{@link #urlStateDayParam(String)}.
	 * </ul>
	 * Any other directive name is refused: this method does not register codecs, and the page contract only carries the
	 * built-ins.
	 *
	 * <p>
	 * Restrictions (deliberate, so the wire contract and the builder agree): every parameter name must match
	 * {@code ^[A-Za-z][A-Za-z0-9_-]{0,63}$} (the same grammar as {@code day.param}), and {@code max} must be an integer
	 * (Integer, Long, Short or Byte) of at least 1.  The client's own fallbacks for a falsy, string or fractional
	 * {@code max}, or for an unusual parameter name, are refused here rather than reproduced.  The result is the same
	 * value an FTL page writes as {@code urlState: {ids:{param:'pid',max:50}}}.
	 *
	 * <p>
	 * <b>Merge, not replace.</b>  The options are merged into any entry already declared for {@code name}: each option
	 * given here overwrites the same option declared earlier (the last call wins, as with {@link #urlStateDayParam(String)}),
	 * options not named here are kept, and {@code window.params} is merged key by key.  Like {@link #urlState(String...)}
	 * this never clears configuration, and an empty map just declares the directive.  The directive keeps the position it
	 * was first declared in.  The call is atomic: if any option is refused, nothing is changed.
	 *
	 * @param name The directive name; one of {@code day}, {@code ids} or {@code window}.
	 * @param config The directive options; deep-copied, so later changes to the map have no effect.  Must not be null.
	 * @return This object.
	 * @throws IllegalArgumentException If the name is null, blank or not a built-in directive, the config is null, or an option is unknown for a
	 * 	built-in directive, mistyped, or out of range (a parameter name that is malformed, a {@code max} that is not a
	 * 	positive integer, a {@code window.params} key other than {@code start}/{@code end}).
	 */
	@SuppressWarnings({
		"unchecked" // the only nested values are the Map<String,Object> copies checkUrlStateOption builds for window.params
	})
	public TableSpec urlState(String name, Map<String,Object> config) {
		checkUrlStateName(name);
		if (config == null)
			throw iaex("urlState '%s' config must not be null.", name);
		var checked = new LinkedHashMap<String,Object>();
		for (var e : config.entrySet()) {
			var key = e.getKey();
			if (ib(key))
				throw iaex("urlState '%s' option name must not be blank.", name);
			checked.put(key, checkUrlStateOption(name, key, e.getValue()));
		}
		var target = urlState.computeIfAbsent(name, k -> new LinkedHashMap<>());
		checked.forEach((k, v) -> {
			if (eq("window", name) && eq("params", k) && target.get(k) instanceof Map<?,?> old) {
				var merged = new LinkedHashMap<String,Object>();
				old.forEach((ok, ov) -> merged.put((String)ok, ov));
				merged.putAll((Map<String,Object>)v);
				target.put(k, merged);
			} else {
				target.put(k, v);
			}
		});
		return this;
	}

	private static void checkUrlStateName(String name) {
		if (ib(name))
			throw iaex("urlState name must not be blank.");
		if (! URL_STATE_BUILTINS.contains(name))
			throw iaex("urlState '%s' is not a built-in directive; expected day, ids or window.", name);
	}

	private static JsonMap copyUrlStateConfig(Map<String,Object> cfg) {
		var out = new JsonMap();
		cfg.forEach((k, v) -> out.put(k, v instanceof Map<?,?> m ? new JsonMap(m) : v));
		return out;
	}

	private static Object checkUrlStateOption(String name, String key, Object value) {
		switch (name) {
			case "day":
				if (neq("param", key))
					throw iaex("urlState day: unknown option '%s'; expected param.", key);
				return checkUrlStateParam("day param", value);
			case "ids":
				if (eq("param", key))
					return checkUrlStateParam("ids param", value);
				if (eq("max", key)) {
					if (! (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) || ((Number)value).longValue() < 1)
						throw iaex("urlState ids max must be a positive integer but was %s.", value);
					return value;
				}
				throw iaex("urlState ids: unknown option '%s'; expected param or max.", key);
			case "window":
				if (neq("params", key))
					throw iaex("urlState window: unknown option '%s'; expected params.", key);
				if (! (value instanceof Map<?,?> m))
					throw iaex("urlState window params must be a map of start/end parameter names but was %s.", value);
				var out = new LinkedHashMap<String,Object>();
				for (var e : m.entrySet()) {
					var k = e.getKey();
					if (neq("start", k) && neq("end", k))
						throw iaex("urlState window params: unknown key '%s'; expected start or end.", k);
					out.put((String)k, checkUrlStateParam("window params." + k, e.getValue()));
				}
				return out;
			default:
				throw iaex("urlState '%s' is not a built-in directive; expected day, ids or window.", name);
		}
	}

	private static String checkUrlStateParam(String what, Object param) {
		if (! (param instanceof String s) || ! ID_PATTERN.matcher(s).matches())
			throw iaex("urlState %s '%s' must match ^[A-Za-z][A-Za-z0-9_-]{0,63}$.", what, param);
		return s;
	}

	/**
	 * Sets whether this table is the page's primary table (affects layout only).
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec primary(boolean v) {
		primary = v;
		return this;
	}

	/**
	 * Sets whether this table offers the View Settings dialog (column chooser, search and sort settings).
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec columnConfig(boolean v) {
		columnConfig = v;
		return this;
	}

	/**
	 * Sets the View Settings dialog options, serialized as the {@code columnConfig} object (for example
	 * {@code {"chooser": true}}).
	 *
	 * @param options The options, copied at call time. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec columnConfig(Map<String,Object> options) {
		columnConfig = new LinkedHashMap<>(rnn(options));
		return this;
	}

	/**
	 * Sets whether the table offers a copy-link control for its current view state.
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec copyLink(boolean v) {
		copyLink = v;
		return this;
	}

	/**
	 * Turns the keyboard grid model on or off for this table.
	 *
	 * <p>
	 * On by default.  When on, the table is one tab stop and the arrow, Home, End, PageUp, PageDown, Enter, F2,
	 * Space and {@code /} keys move around and act on it, and the table is described to assistive technology as an
	 * ARIA grid.  Pass <jk>false</jk> to keep the plain table markup and the browser tab order, for a table that
	 * is a simple read-only listing or that embeds its own widgets.
	 *
	 * @param on <jk>false</jk> to turn the keyboard grid off.
	 * @return This object.
	 */
	public TableSpec keyboardGrid(boolean on) {
		keyboardGrid = on;
		return this;
	}

	/**
	 * Freezes the first columns of this table so they stay in view while the rest scroll sideways.
	 *
	 * <p>
	 * The count covers data columns; the row detail and selection columns that lead the table freeze with them
	 * whenever the count is 1 or more.  The frozen block never takes more than half of the table's width, so a narrow
	 * window shows fewer frozen columns instead of none that scroll.  A user can change the count in the View
	 * Settings dialog; that choice is stored with the view.  0 (the default) freezes nothing.
	 *
	 * @param n The number of data columns to freeze.  Checked by {@link #validate()}: must not be negative.
	 * @return This object.
	 */
	public TableSpec freezeColumns(int n) {
		freezeColumns = n;
		return this;
	}

	/**
	 * Turns the column resize handles on or off for this table.
	 *
	 * <p>
	 * On by default.  A user can drag a header edge, or use the arrow keys on it, to change a column's width, and the
	 * width is stored with the view.  Pass <jk>false</jk> to remove the handles for every column of this table; a single
	 * column opts out with {@link Column#resizable(boolean)}.
	 *
	 * @param on <jk>false</jk> to turn resizing off.
	 * @return This object.
	 */
	public TableSpec columnResize(boolean on) {
		columnResize = on;
		return this;
	}

	/**
	 * Turns responsive column priority on or off for this table.
	 *
	 * <p>
	 * Off by default.  When on and the table is wider than its container, the lowest-priority columns fold into the row
	 * detail, one at a time, until the rest fit.  See {@link Column#priority(Integer)}.  Frozen columns and the
	 * leading selection and detail columns never fold.
	 *
	 * @param on <jk>true</jk> to fold columns that do not fit.
	 * @return This object.
	 */
	public TableSpec responsive(boolean on) {
		responsive = on;
		return this;
	}

	/**
	 * Turns the sticky table header on or off.
	 *
	 * <p>
	 * When on, a long table scrolls inside its own region and the header row stays visible at the top of that
	 * region.  When unset, top-level tables are sticky with a maximum height of {@code 75vh} and nested tables are not.
	 * A table inside a dashboard card that already bounds its own height should set a smaller
	 * {@link #stickyHeader(String) length} or pass <jk>false</jk> and let the card own the scroll.
	 *
	 * @param on <jk>true</jk> for the default maximum height, <jk>false</jk> to turn it off.
	 * @return This object.
	 */
	public TableSpec stickyHeader(boolean on) {
		stickyHeader = on;
		return this;
	}

	/**
	 * Turns the sticky table header on with an explicit maximum height for the scroll region.
	 *
	 * <p>
	 * The value is a non-negative number followed by {@code px}, {@code em}, {@code rem}, {@code vh}, {@code dvh},
	 * {@code svh}, {@code lvh} or {@code %}, for example {@code "60vh"} or {@code "480px"}.  It is checked by
	 * {@link #validate()}.
	 *
	 * @param maxHeight The maximum height of the scroll region.  Must not be <jk>null</jk>.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code maxHeight} is <jk>null</jk>.
	 */
	public TableSpec stickyHeader(String maxHeight) {
		if (maxHeight == null)
			throw iaex("TableSpec stickyHeader maxHeight must not be null.");
		stickyHeader = maxHeight;
		return this;
	}

	/**
	 * Sets the most columns a viewer can sort by at once (Shift-click adds a further key).
	 *
	 * <p>
	 * The range is 1 to {@value #MAX_SORT_KEYS_LIMIT}; {@code 1} turns multi-column sorting off for this table.
	 * The range is checked by {@link #validate()}.
	 *
	 * @param n The most sort keys.
	 * @return This object.
	 */
	public TableSpec maxSortKeys(int n) {
		maxSortKeys = n;
		return this;
	}

	/**
	 * Returns the most sort keys a viewer can use, {@value #MAX_SORT_KEYS_LIMIT} unless {@link #maxSortKeys(int)} set it.
	 *
	 * @return The limit.
	 */
	public int maxSortKeys() {
		return or(maxSortKeys, MAX_SORT_KEYS_LIMIT);
	}

	/**
	 * Sets the most rows one copy or CSV download from the ribbon's {@link RibbonItem#copy(String...) copy} item takes.
	 *
	 * <p>
	 * The range is 1 to {@value #COPY_MAX_ROWS_LIMIT}; a larger table copies its first rows and says so.  The range is
	 * checked by {@link #validate()}.
	 *
	 * @param n The most rows.
	 * @return This object.
	 */
	public TableSpec copyMaxRows(int n) {
		copyMaxRows = n;
		return this;
	}

	/**
	 * Sets the label in the footer row's first cell.
	 *
	 * @param label The label, {@value #FOOTER_LABEL_DEFAULT} by default.  Must not be blank.
	 * @return This object.
	 */
	public TableSpec footerLabel(String label) {
		footerLabel = label;
		return this;
	}

	/**
	 * Returns the footer label.
	 *
	 * @return The label, {@value #FOOTER_LABEL_DEFAULT} unless {@link #footerLabel(String)} set it.
	 */
	public String footerLabel() {
		return or(footerLabel, FOOTER_LABEL_DEFAULT);
	}

	/**
	 * Sets which rows the footer totals cover.
	 *
	 * @param scope The scope, {@link FooterScope#FILTERED} by default.
	 * @return This object.
	 */
	public TableSpec footerScope(FooterScope scope) {
		footerScope = scope;
		return this;
	}

	/**
	 * Returns the footer scope.
	 *
	 * @return The scope, {@link FooterScope#FILTERED} unless {@link #footerScope(FooterScope)} set it.
	 */
	public FooterScope footerScope() {
		return or(footerScope, FooterScope.FILTERED);
	}

	/**
	 * Sets the most rows a server-mode footer total reads.
	 *
	 * <p>
	 * A larger result is totalled over its first rows and the table marks the total as approximate.  Must be
	 * positive; checked by {@link #validate()}.
	 *
	 * @param n The most rows, {@value #AGGREGATE_MAX_ROWS_DEFAULT} by default.
	 * @return This object.
	 */
	public TableSpec aggregateMaxRows(int n) {
		aggregateMaxRows = n;
		return this;
	}

	/**
	 * Returns the most rows a server-mode footer total reads.
	 *
	 * @return The limit, {@value #AGGREGATE_MAX_ROWS_DEFAULT} unless {@link #aggregateMaxRows(int)} set it.
	 */
	public int aggregateMaxRows() {
		return or(aggregateMaxRows, AGGREGATE_MAX_ROWS_DEFAULT);
	}

	/**
	 * Sets the columns the table is grouped by when it first opens.
	 *
	 * <p>
	 * One or two columns, each declared {@link Column#groupable(boolean) groupable}; checked by {@link #validate()}.  Rows
	 * are ordered by these columns first, then by the viewer's own sort, and a collapsible header row shows where the group
	 * value changes.  Viewers can change or clear the grouping.  A server-mode table needs {@link #rowIdField(String)} and a
	 * {@link #maxSortKeys(int)} of at least one more than the group columns.
	 *
	 * @param columns The column names.  Empty for no default grouping.
	 * @return This object.
	 */
	public TableSpec groupBy(String...columns) {
		groupBy.clear();
		groupBy.addAll(Arrays.asList(columns));
		return this;
	}

	/**
	 * Returns the default group columns.
	 *
	 * @return The column names, empty when the table opens ungrouped.
	 */
	public List<String> groupBy() {
		return List.copyOf(groupBy);
	}

	/**
	 * Sets whether groups start collapsed.
	 *
	 * @param value <jk>true</jk> to start collapsed.  Default <jk>false</jk>.
	 * @return This object.
	 */
	public TableSpec groupCollapsedByDefault(boolean value) {
		groupCollapsedByDefault = value;
		return this;
	}

	/**
	 * Returns whether groups start collapsed.
	 *
	 * @return <jk>true</jk> if groups start collapsed.
	 */
	public boolean groupCollapsedByDefault() {
		return groupCollapsedByDefault != null && groupCollapsedByDefault;
	}

	/**
	 * Sets whether a group header shows the number of rows in the group.
	 *
	 * @param value <jk>false</jk> to leave the count out.  Default <jk>true</jk>.
	 * @return This object.
	 */
	public TableSpec groupHeaderCount(boolean value) {
		groupHeaderCount = value;
		return this;
	}

	/**
	 * Returns whether a group header shows the row count.
	 *
	 * @return <jk>true</jk> unless {@link #groupHeaderCount(boolean)} turned it off.
	 */
	public boolean groupHeaderCount() {
		return groupHeaderCount == null || groupHeaderCount;
	}

	/**
	 * Sets the most distinct groups one server request produces.
	 *
	 * <p>
	 * A request whose filtered rows fall into more groups gets no group counts or totals, and the table says so.  Must
	 * be positive; checked by {@link #validate()}.
	 *
	 * @param n The limit, {@value #GROUP_MAX_GROUPS_DEFAULT} by default.
	 * @return This object.
	 */
	public TableSpec groupMaxGroups(int n) {
		groupMaxGroups = n;
		return this;
	}

	/**
	 * Returns the most distinct groups one server request produces.
	 *
	 * @return The limit, {@value #GROUP_MAX_GROUPS_DEFAULT} unless {@link #groupMaxGroups(int)} set it.
	 */
	public int groupMaxGroups() {
		return or(groupMaxGroups, GROUP_MAX_GROUPS_DEFAULT);
	}

	/**
	 * Returns whether any column is {@link Column#groupable(boolean) groupable}.
	 *
	 * @return <jk>true</jk> if viewers can group this table.
	 */
	public boolean hasGrouping() {
		return columns.stream().anyMatch(Column::groupable);
	}

	/**
	 * Starts the server-side footer totals helper for this table, already allowing each declared aggregate and using
	 * {@link #aggregateMaxRows(int)} and the table's row-id field.
	 *
	 * <p>
	 * Build it once and keep it (it caches results for a few seconds), then call
	 * {@link DataTablesAggregates#attach} next to the page query.  Add a
	 * tenant guard ({@code DataTablesAggregates.Builder.tenantGuard}) when the page query has one.
	 *
	 * @return A builder; call <c>build()</c> on it.
	 */
	public DataTablesAggregates.Builder aggregateEngine() {
		var b = DataTablesAggregates.create().maxRows(aggregateMaxRows()).rowIdField(effectiveRowIdField());
		b.maxGroups(groupMaxGroups());
		for (var c : columns)
			if (c.groupable())
				b.groupable(c.name());
		for (var c : columns)
			if (c.aggregate() != null)
				b.allow(c.name(), c.aggregate().wire(), nm(c.searchType(), st -> lc(st.name())));
		return b;
	}

	/**
	 * Returns whether any column declares a footer {@link Column#aggregate(Aggregate) aggregate}.
	 *
	 * @return <jk>true</jk> if the table has a footer.
	 */
	public boolean hasFooter() {
		return columns.stream().anyMatch(c -> c.aggregate() != null);
	}

	/**
	 * Returns the most rows one copy takes, {@value #COPY_MAX_ROWS_DEFAULT} unless {@link #copyMaxRows(int)} set it.
	 *
	 * @return The limit.
	 */
	public int copyMaxRows() {
		return or(copyMaxRows, COPY_MAX_ROWS_DEFAULT);
	}

	/**
	 * Sets whether the ribbon shows the Saved filters drop-down (when the table has at least one entry besides
	 * Default); on by default.  The dialog bar always remains.
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec savedFiltersInRibbon(boolean v) {
		savedFiltersInRibbon = v;
		return this;
	}

	/**
	 * Adds an author-declared saved filter.  Call order is display order.  Requires
	 * {@link #columnConfig(boolean) columnConfig}, because the Saved filters control belongs to the View Settings
	 * feature.
	 *
	 * @param preset The preset. Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableSpec filterPreset(FilterPreset preset) {
		filterPresets.add(rnn(preset));
		resolveLabel(preset);
		return this;
	}

	/**
	 * Sets the preset applied on open when the user has made no choice of their own.
	 *
	 * @param presetId The id of a declared {@link #filterPreset(FilterPreset) preset}. Must not be blank.
	 * @return This object.
	 */
	public TableSpec defaultFilter(String presetId) {
		if (ib(presetId))
			throw iaex("TableSpec defaultFilter must not be null or blank.");
		defaultFilter = presetId;
		return this;
	}

	/**
	 * Sets whether the browser address bar is cleaned of the table's view-state parameters.
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec cleanAddress(boolean v) {
		cleanAddress = v;
		return this;
	}

	/**
	 * Sets whether polling pauses while an editing surface (an open detail row or action dialog) is bound to this table.
	 *
	 * @param v The new value.
	 * @return This object.
	 */
	public TableSpec pausePollingWhileEditing(boolean v) {
		pausePollingWhileEditing = v;
		return this;
	}

	/**
	 * Sets the CSS class applied to this table's card.  It is carried on the card placement, not in the card body
	 * returned by {@link #toCardBody()}.
	 *
	 * @param value The class list.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public TableSpec cssClass(String value) {
		cssClass = value;
		return this;
	}

	/** @return This table's id. */
	public String id() {
		return id;
	}

	/** @return The columns, in display order. */
	public List<Column> columns() {
		return Collections.unmodifiableList(columns);
	}

	/** @return The row actions, in menu order. */
	public List<RowAction> rowActions() {
		return Collections.unmodifiableList(rowActions);
	}

	/** @return The card CSS class, or <jk>null</jk>. */
	public String cssClass() {
		return cssClass;
	}

	/** @return The per-row detail panel, if set. */
	public Optional<RowDetail> detail() {
		return Optional.ofNullable(detail);
	}

	/**
	 * Validates this table.  A duplicate column and a rowClass op/value mismatch are checked eagerly by
	 * {@link #columns(Column...)} and {@link #rowClass(String,Op,Object,String) rowClass}, and an unknown export button
	 * by {@link RibbonItem#export(String...)}, so none of those can be seen here.
	 *
	 * @throws IllegalStateException If any check fails.
	 */
	public void validate() {
		if (ib(dataUrl))
			throw isex("TableSpec '%s' requires dataUrl.", id);
		if (columns.isEmpty())
			throw isex("TableSpec '%s' requires at least one column.", id);
		validateLabelKeys();
		var names = columns.stream().map(Column::name).toList();
		for (var o : defaultOrder)
			if (! names.contains(o.get("key")))
				throw isex("TableSpec '%s' defaultOrder column '%s' is not a column; columns: '%s'.",
					id, o.get("key"), String.join(", ", names));
		for (var item : ribbon) {
			var m = item.toMap();
			if (eq("dialog", m.get("type")) && (m.get("form") == null || m.get("endpoint") == null))
				throw isex("TableSpec '%s' ribbon dialog '%s' requires form and endpoint.", id, m.get("id"));
		}
		var actionIds = new HashSet<String>();
		for (var a : rowActions)
			if (! actionIds.add(a.id))
				throw isex("TableSpec '%s' declares row action '%s' twice.", id, a.id);
		if (bulk != null && selection == null)
			throw isex("TableSpec '%s' sets bulk without selection.", id);
		if (rowIdField != null && ib(rowIdField))
			throw isex("TableSpec '%s' rowIdField must not be blank.", id);
		if (rowIdField != null && selection != null && neq(rowIdField, selection.rowIdField()))
			throw isex("TableSpec '%s' rowIdField '%s' differs from selection rowIdField '%s'.", id, rowIdField, selection.rowIdField());
		if (bulk != null && (isEmpty(bulk.actions)))
			throw isex("TableSpec '%s' sets bulk with no actions.", id);
		for (var a : rowActions)
			if (a.href == null && (a.endpoint == null || a.endpoint.isBlank()))
				throw isex("TableSpec '%s' row action '%s' requires an endpoint.", id, a.id);
		if (bulk != null && bulk.actions != null)
			for (var a : bulk.actions)
				if (a.endpoint == null || a.endpoint.isBlank())
					throw isex("TableSpec '%s' bulk action '%s' requires an endpoint.", id, a.id);
		for (var c : columns)
			if (c.searchable() && serverQueried() && c.operators() == null && operators == null)
				throw isex("TableSpec '%s' column '%s' sets searchType but dataMode is '%s' and the table "
					+ "declares no operators.", id, c.name(), dataMode.wire());
		validateFilterPresets(names);
		validateSortAndSticky();
		validateColumnLayout();
		validateCache();
		validateExport();
		validateAggregates();
		validateGrouping();
		if (defaultView == View.BOARD && board == null)
			throw isex("TableSpec '%s' defaultView BOARD requires a board.", id);
		if (board != null)
			board.validate(this);
		warnIfSearchWithoutTypes();
	}

	private void validateSortAndSticky() {
		if (stickyHeader instanceof String stickyHeader2 && ! STICKY_LENGTH.matcher(stickyHeader2).matches())
			throw isex("TableSpec '%s' stickyHeader '%s' is not a length; use a number followed by px, em, rem, vh, dvh, svh, lvh or %%.", id, stickyHeader);
		if (maxSortKeys != null && (maxSortKeys < 1 || maxSortKeys > MAX_SORT_KEYS_LIMIT))
			throw isex("TableSpec '%s' maxSortKeys must be from 1 to %s (was %s).", id, MAX_SORT_KEYS_LIMIT, maxSortKeys);
		if (copyMaxRows != null && (copyMaxRows < 1 || copyMaxRows > COPY_MAX_ROWS_LIMIT))
			throw isex("TableSpec '%s' copyMaxRows must be from 1 to %s (was %s).", id, COPY_MAX_ROWS_LIMIT, copyMaxRows);
		if (defaultOrder.size() > maxSortKeys())
			throw isex("TableSpec '%s' defaultOrder has %s keys but maxSortKeys is %s.", id, defaultOrder.size(), maxSortKeys());
	}

	private void validateColumnLayout() {
		if (freezeColumns != null && freezeColumns < 0)
			throw isex("TableSpec '%s' freezeColumns must not be negative (was %s).", id, freezeColumns);
		for (var c : columns) {
			var w = c.width();
			var lo = c.minWidth();
			var hi = c.maxWidth();
			if (w != null && w < 1)
				throw isex("TableSpec '%s' column '%s' width must be at least 1 (was %s).", id, c.name(), w);
			if (lo != null && lo < 1)
				throw isex("TableSpec '%s' column '%s' minWidth must be at least 1 (was %s).", id, c.name(), lo);
			if (lo != null && w != null && lo > w)
				throw isex("TableSpec '%s' column '%s' minWidth (%s) must not exceed width (%s).", id, c.name(), lo, w);
			if (w != null && hi != null && w > hi)
				throw isex("TableSpec '%s' column '%s' width (%s) must not exceed maxWidth (%s).", id, c.name(), w, hi);
			if (lo != null && hi != null && lo > hi)
				throw isex("TableSpec '%s' column '%s' minWidth (%s) must not exceed maxWidth (%s).", id, c.name(), lo, hi);
			if (c.priority() != null && c.priority() < 1)
				throw isex("TableSpec '%s' column '%s' priority must be at least 1 (was %s).", id, c.name(), c.priority());
		}
	}

	private void validateAggregates() {
		if (footerLabel != null && footerLabel.isBlank())
			throw isex("TableSpec '%s' footerLabel must not be blank.", id);
		if (aggregateMaxRows != null && aggregateMaxRows < 1)
			throw isex("TableSpec '%s' aggregateMaxRows must be at least 1 (was %s).", id, aggregateMaxRows);
		for (var c : columns) {
			var a = c.aggregate();
			if (a == null)
				continue;
			var type = c.searchType();
			var numeric = type == SearchType.NUMERIC;
			var ordered = numeric || type == SearchType.TIMESTAMP || type == SearchType.VERSION;
			if ((a == Aggregate.SUM || a == Aggregate.AVG) && ! numeric)
				throw isex("TableSpec '%s' column '%s' aggregate %s needs a numeric column (searchType NUMERIC).", id, c.name(), a.wire());
			if ((a == Aggregate.MIN || a == Aggregate.MAX) && ! ordered)
				throw isex("TableSpec '%s' column '%s' aggregate %s needs a numeric, timestamp or version column.", id, c.name(), a.wire());
		}
		if (hasFooter() && serverQueried() && effectiveRowIdField() == null)
			throw isex("TableSpec '%s' footer totals in server mode require rowIdField (the paging tiebreaker).", id);
	}

	private void validateGrouping() {
		if (groupMaxGroups != null && groupMaxGroups < 1)
			throw isex("TableSpec '%s' groupMaxGroups must be at least 1 (was %s).", id, groupMaxGroups);
		if (groupBy.size() > GROUP_COLUMNS_LIMIT)
			throw isex("TableSpec '%s' groupBy takes at most %s columns (was %s).", id, GROUP_COLUMNS_LIMIT, groupBy.size());
		var seen = new HashSet<String>();
		for (var name : groupBy) {
			var col = columns.stream().filter(c -> eq(c.name(), name)).findFirst().orElse(null);
			if (col == null)
				throw isex("TableSpec '%s' groupBy column '%s' is not a column of the table.", id, name);
			if (! col.groupable())
				throw isex("TableSpec '%s' groupBy column '%s' is not groupable; call groupable(true) on it.", id, name);
			if (! seen.add(name))
				throw isex("TableSpec '%s' groupBy names column '%s' twice.", id, name);
		}
		if (! hasGrouping())
			return;
		var limit = Math.max(GROUP_COLUMNS_LIMIT, groupBy.size());
		if (serverQueried() && effectiveRowIdField() == null)
			throw isex("TableSpec '%s' grouping in server mode requires rowIdField (the paging tiebreaker).", id);
		if (serverQueried() && maxSortKeys() < limit + 1)
			throw isex("TableSpec '%s' grouping in server mode needs maxSortKeys of at least %s (was %s).", id, limit + 1, maxSortKeys());
	}

	private void validateExport() {
		if (exportAsyncAbove != null && exportAsyncAbove < 1)
			throw isex("TableSpec '%s' exportAsyncAbove must be at least 1 (was %s).", id, exportAsyncAbove);
		if (exportAsyncAbove() > exportMaxRows())
			throw isex("TableSpec '%s' exportAsyncAbove (%s) must not exceed exportMaxRows (%s).", id, exportAsyncAbove(), exportMaxRows());
		if (exportFilename != null && ! EXPORT_FILENAME.matcher(exportFilename).matches())
			throw isex("TableSpec '%s' exportFilename must match [A-Za-z0-9._-]{1,64}.", id);
		if (hasServerExport()) {
			if (ib(exportUrl))
				throw isex("TableSpec '%s' a server export ribbon item requires exportUrl.", id);
			if (! serverQueried())
				throw isex("TableSpec '%s' a server export ribbon item requires dataMode server or cached.", id);
			if (effectiveRowIdField() == null)
				throw isex("TableSpec '%s' a server export ribbon item requires rowIdField (the export paging tiebreaker).", id);
		}
	}

	/** Whether the server answers this table's queries (as the fallback, for a cached table). */
	boolean serverQueried() {
		return dataMode == DataMode.SERVER || dataMode == DataMode.CACHED;
	}

	private void validateCache() {
		if (dataMode != DataMode.CACHED) {
			if (cache != null)
				throw isex("TableSpec '%s' sets cache but dataMode is '%s'; use dataMode cached.", id, dataMode == null ? "client" : dataMode.wire());
			return;
		}
		if (effectiveRowIdField() == null)
			throw isex("TableSpec '%s' dataMode cached requires rowIdField (the row identity of the cached copy).", id);
		(cache == null ? CacheDef.create() : cache).validate(id);
	}

	boolean cached() {
		return dataMode == DataMode.CACHED;
	}

	/** @return The cache settings of a cached table (every default when none were set), or <jk>null</jk> for any other mode. */
	CacheDef cacheDef() {
		if (! cached())
			return null;
		return cache == null ? CacheDef.create() : cache;
	}

	private boolean hasServerExport() {
		return ribbon.stream().anyMatch(RibbonItem::isServerExport);
	}

	/** The file formats offered by this table's server export ribbon items, as wire ids (declaration order, no repeats). */
	Set<String> serverExportFormats() {
		var ids = new LinkedHashSet<String>();
		ribbon.stream().filter(RibbonItem::isServerExport).forEach(r -> ids.addAll(r.formats()));
		return ids;
	}

	/** The row-id column used as the export tiebreaker: {@code rowIdField}, else the selection's. */
	String effectiveRowIdField() {
		if (rowIdField != null)
			return rowIdField;
		return nm(selection, s -> s.rowIdField());
	}

	private void validateFilterPresets(List<String> names) {
		if ((ine(filterPresets) || defaultFilter != null) && columnConfig == null)
			throw isex("TableSpec '%s' filterPreset requires columnConfig (the Saved filters control lives with the View Settings feature).", id);
		var ids = new HashSet<String>();
		var labels = new HashSet<String>();
		for (var p : filterPresets) {
			var pid = p.id();
			if (p.label() == null)
				throw isex("TableSpec '%s' filterPreset '%s' needs a label.", id, pid);
			if (! ids.add(pid))
				throw isex("TableSpec '%s' declares duplicate filterPreset id '%s'.", id, pid);
			var label = p.label();
			if (label.length() > FilterPreset.MAX_LABEL_LENGTH)
				throw isex("TableSpec '%s' filterPreset '%s' label is longer than %s characters.", id, pid, FilterPreset.MAX_LABEL_LENGTH);
			if (eqic("default", label))
				throw isex("TableSpec '%s' filterPreset '%s' label must not be the reserved name 'Default'.", id, pid);
			if (! labels.add(lcr(label)))
				throw isex("TableSpec '%s' filterPreset '%s' label '%s' is already used by another preset.", id, pid, label);
			if (p.sortKeyCount() > FilterPreset.MAX_SORT_KEYS)
				throw isex("TableSpec '%s' filterPreset '%s' has more than %s sort keys.", id, pid, FilterPreset.MAX_SORT_KEYS);
			if (p.sortKeyCount() > maxSortKeys())
				throw isex("TableSpec '%s' filterPreset '%s' has %s sort keys but maxSortKeys is %s.", id, pid, p.sortKeyCount(), maxSortKeys());
			for (var c : p.referencedColumns())
				if (! names.contains(c))
					throw isex("TableSpec '%s' filterPreset '%s' references unknown column '%s'; columns: '%s'.",
						id, pid, c, String.join(", ", names));
		}
		if (defaultFilter != null && ! ids.contains(defaultFilter))
			throw isex("TableSpec '%s' defaultFilter '%s' is not a declared filterPreset.", id, defaultFilter);
	}

	// Dev-mode aid: a SERVER table with the search box but no typed column falls back to popover help that advertises
	// operators the server rejects.  Logged once per table; never throws and never runs outside dev mode.
	private void warnIfSearchWithoutTypes() {
		if (noSearchTypesWarned || ! serverQueried() || ! Boolean.getBoolean("juneau.console.devMode"))
			return;
		if (ribbon.stream().noneMatch(i -> eq("search", i.toMap().get("type"))) || columns.stream().anyMatch(Column::searchable))
			return;
		noSearchTypesWarned = true;
		LOG.log(Level.WARNING, () -> "TableSpec '" + id + "' is SERVER mode with search on but no column declares a search type or operators; "
			+ "the column-search help will advertise operators the server rejects.");
	}

	/**
	 * Builds this table's catalog-form card body, with no {@code contractVersion} anywhere (the client stamps every
	 * contract version).  This is the only place in this type that knows the datatables wire shape.  The result is
	 * the unwrapped catalog the {@code datatables} card type reads, and is rendered the same single way
	 * {@code <@card>} is, by the page mixin's {@code cardTypes.toCard(CardSource.create("datatables", id())
	 * .bodyMap(toCardBody()).build())}; this type never calls a card-type handler directly.
	 *
	 * <p>
	 * The body holds only plain data (maps, lists, strings, numbers, booleans), the same shape a parsed body has.
	 *
	 * <p>
	 * Each column carries its effective operator set (its own, else {@link #operators(SearchOperatorSet)}).
	 *
	 * @return The catalog, with keys in a fixed order and absent optional values omitted.
	 */
	public JsonMap toCardBody() {
		var t = new JsonMap();
		t.put("dataUrl", dataUrl);
		t.put("columns", plain(columns.stream().map(this::columnMap).toList()));
		if (dataMode != null)
			t.put("dataMode", dataMode.wire());
		if (cached()) {
			var cacheMap = cacheDef().toMap();
			cacheMap.put("rowIdField", effectiveRowIdField());
			t.put("cache", cacheMap);
		}
		if (! defaultOrder.isEmpty())
			t.put("defaultOrder", List.copyOf(defaultOrder));
		if (! ribbon.isEmpty())
			t.put("ribbon", ribbon.stream().map(RibbonItem::toMap).toList());
		if (rowType != null)
			t.put("rowType", rowType);
		if (pollIntervalMs != null)
			t.put("pollIntervalMs", pollIntervalMs);
		if (columnSearchHelpUrl != null)
			t.put("columnSearchHelpUrl", columnSearchHelpUrl);
		if (primary)
			t.put("primary", true);
		if (columnConfig != null)
			t.put("columnConfig", columnConfig);
		if (copyLink != null)
			t.put("copyLink", copyLink);
		if (stickyHeader != null)
			t.put("stickyHeader", stickyHeader);
		if (maxSortKeys != null)
			t.put("maxSortKeys", maxSortKeys);
		if (keyboardGrid != null && ! keyboardGrid)
			t.put("keyboardGrid", false);
		if (freezeColumns != null && freezeColumns > 0)
			t.put("freezeColumns", freezeColumns);
		if (columnResize != null && ! columnResize)
			t.put("columnResize", false);
		if (responsive != null && responsive)
			t.put("responsive", true);
		if (copyMaxRows != null)
			t.put("copyMaxRows", copyMaxRows);
		if (hasFooter()) {
			var f = new JsonMap();
			f.put("label", footerLabel());
			f.put("scope", footerScope().wire());
			f.put("maxRows", aggregateMaxRows());
			t.put("footer", f);
		}
		if (hasGrouping()) {
			var g = new JsonMap();
			if (ine(groupBy))
				g.put("by", List.copyOf(groupBy));
			if (groupCollapsedByDefault())
				g.put("collapsed", true);
			if (! groupHeaderCount())
				g.put("count", false);
			g.put("maxGroups", groupMaxGroups());
			t.put("group", g);
		}
		if (board != null)
			t.put("board", board.toCardBody());
		if (defaultView == View.BOARD)
			t.put("defaultView", "board");
		if (ine(filterPresets))
			t.put("filterPresets", filterPresets.stream().map(FilterPreset::toMap).toList());
		if (defaultFilter != null)
			t.put("defaultFilter", defaultFilter);
		if (savedFiltersInRibbon != null && ! savedFiltersInRibbon)
			t.put("savedFiltersInRibbon", false);
		if (cleanAddress != null)
			t.put("cleanAddress", cleanAddress);
		if (pausePollingWhileEditing != null)
			t.put("pausePollingWhileEditing", pausePollingWhileEditing);
		if (! urlState.isEmpty()) {
			var u = new JsonMap();
			urlState.forEach((n, cfg) -> u.put(n, copyUrlStateConfig(cfg)));
			t.put("urlState", u);
		}
		if (! rowClassRules.isEmpty())
			t.put("rowClassRules", List.copyOf(rowClassRules));
		if (rowActions.stream().anyMatch(a -> a.href == null))
			t.put("rowActions", plain(rowActions.stream().filter(a -> a.href == null).toList()));
		if (rowIdField != null)
			t.put("rowIdField", rowIdField);
		if (exportUrl != null)
			t.put("exportUrl", exportUrl);
		if (exportAsyncAbove != null)
			t.put("exportAsyncAbove", exportAsyncAbove);
		if (exportMaxRows != null)
			t.put("exportMaxRows", exportMaxRows);
		if (exportFilename != null)
			t.put("exportFilename", exportFilename);
		if (selection != null) {
			var s = new JsonMap();
			s.put("rowIdField", selection.rowIdField());
			s.put("selectAll", selection.selectAll());
			s.put("scope", selection.scope().wire());
			if (selection.labelField() != null)
				s.put("labelField", selection.labelField());
			if (selection.selectableWhen() != null)
				s.put("selectableWhen", plain(selection.selectableWhen()));
			t.put("selection", s);
		}
		if (bulk != null) {
			var b = new JsonMap();
			b.put("actions", plain(bulk.actions));
			t.put("bulk", b);
		}
		if (detail != null) {
			var detailRowIdField = rowIdField;
			if (detailRowIdField == null && selection != null)
				detailRowIdField = selection.rowIdField();
			t.put("detail", detail.toMap(id, columns, detailRowIdField));
		}
		var mm = model.toMap();
		if (mm != null)
			t.put("model", mm);
		if (quickStats != null) {
			var q = new JsonMap();
			q.put("id", quickStatsId);
			q.put("items", quickStats.stream().map(QuickStat::toMap).toList());
			t.put("quickStats", q);
		}
		return t;
	}

	/** The two ways a table with a {@link BoardDef board} can be viewed. */
	public enum View {

		/** Rows in a grid. */
		TABLE,

		/** Rows as cards in lanes. */
		BOARD
	}

	/**
	 * Adds a board view of this table.
	 *
	 * <p>
	 * The board reads the table's own data, filters, presets and search, and a toggle in the ribbon switches between it
	 * and the grid.  The board is copied; later changes to the argument do not affect this table.  See
	 * {@link BoardDef}.
	 *
	 * @param value The board, or <jk>null</jk> to remove it.
	 * @return This object.
	 */
	public TableSpec board(BoardDef value) {
		board = value == null ? null : value.copy();
		if (board != null && labelSource != null)
			board.actions().forEach(this::resolveLabel);
		return this;
	}

	/**
	 * Sets the view shown when the page opens with no {@code view} in its address.
	 *
	 * @param value The view.  {@link View#BOARD} needs a {@link #board(BoardDef) board}; checked by {@link #validate()}.
	 * @return This object.
	 */
	public TableSpec defaultView(View value) {
		defaultView = rnn(value);
		return this;
	}

	/** Converts a bean (or list of beans) to the plain maps, lists and scalars a parsed JSON body would hold. */
	private static Object plain(Object bean) {
		return Json.to(Json.of(bean), Object.class);
	}

	/** One column's catalog map; a date column with no export format of its own carries {@code iso}, read from the row type. */
	private Map<String,Object> columnMap(Column c) {
		var m = c.toCatalogMap(operators);
		if (c.exportFormat() == null && rowTypeClass != null && ExportFormat.defaultFor(propertyType(c.name())) == ExportFormat.ISO)
			m.put("exportFormat", ExportFormat.ISO.id());
		return m;
	}

	/** The declared type of the row type's readable bean property of that name, or <jk>null</jk> when it has none. */
	private Class<?> propertyType(String name) {
		var bm = MarshallingContext.DEFAULT.getBeanMeta(rowTypeClass);
		var pm = nm(bm, b -> b.getProperties().get(name));
		if (pm == null || ! pm.canRead())
			return null;
		// The declared type: the property's own bean info reports the swapped (serialized) type, which is Object for a date.
		if (pm.getGetter() != null)
			return pm.getGetter().inner().getReturnType();
		return nm(pm.getField(), f -> f.inner().getType());
	}
}
