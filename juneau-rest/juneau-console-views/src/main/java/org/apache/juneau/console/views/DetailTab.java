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
import java.util.function.*;
import java.util.regex.*;

import org.apache.juneau.console.*;
import org.apache.juneau.console.widgets.*;

/**
 * One tab of a tabbed {@link RowDetail}: a fields grid, a nested table, a chart, a month calendar or a client-rendered pane.
 *
 * <p>
 * The tab is loaded lazily: its content is fetched the first time the user opens it.  A tab id is the slug of its
 * title unless {@link #id(String)} is given.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	RowDetail.<jsm>inline</jsm>()
 * 		.tab(DetailTab.<jsm>fields</jsm>(<js>"Details"</js>, <js>"id"</js>, <js>"name"</js>, <js>"price"</js>).columns(3))
 * 		.tab(DetailTab.<jsm>client</jsm>(<js>"Labels"</js>, <js>"pet-labels"</js>).endpoint(<js>"/pets/{id}/labels"</js>));
 * </p>
 */
@SuppressWarnings({
	"java:S1192", // Map keys read more clearly inline than as constants.
	"java:S3776" // Branching is inherent to validate and toMap, which check many independent tab settings.
})
public final class DetailTab implements Handled<DetailTab> {

	/** The tab kinds. */
	public enum Kind {

		/** A label/value grid of row fields. */
		FIELDS("fields"),

		/** A nested table scoped to the parent row. */
		TABLE("table"),

		/** A chart fed by an endpoint. */
		CHART("chart"),

		/** A pane drawn by a client-side renderer. */
		CLIENT("client"),

		/** A month calendar of dated events. */
		CALENDAR("calendar"),

		/** A newest-first activity feed grouped by day. */
		TIMELINE("timeline");

		private final String wire;

		Kind(String wire) {
			this.wire = wire;
		}

		/**
		 * Returns the wire token.
		 *
		 * @return The lower-case token.
		 */
		public String wire() {
			return wire;
		}
	}

	/** How a row detail caches the content of its tabs. */
	public enum Cache {

		/** A tab is fetched once per expanded row (the default). */
		PER_ROW("per-row"),

		/** A tab is fetched again each time it is activated. */
		NONE("none");

		private final String wire;

		Cache(String wire) {
			this.wire = wire;
		}

		/**
		 * Returns the wire token.
		 *
		 * @return The token.
		 */
		public String wire() {
			return wire;
		}
	}

	private static final Pattern ID_GRAMMAR = Pattern.compile("[a-z][a-z0-9-]{0,31}");
	private static final Pattern RENDERER_GRAMMAR = Pattern.compile("[A-Za-z][A-Za-z0-9._-]{0,63}");

	private record Group(String title, List<String> fields) {}

	private final Kind kind;
	private final String title;
	private String id;
	private String icon;
	private String endpoint;
	private String emptyText;
	private String scopeParam = "parentId";
	private String renderer;
	private int columns;
	private boolean refreshOnPoll;
	private boolean countFromRows;
	private boolean autoFields;
	private boolean related;
	private int relatedLimit;
	private String viewAllPath;
	private String createId;
	private final Map<String,String> relatedFilters = new LinkedHashMap<>();
	private final List<String> fields = new ArrayList<>();
	private final List<Group> groups = new ArrayList<>();
	private TableSpec view;
	private RegionDef region;
	private CalendarDef calendar;
	private TimelineDef timeline;
	private Function<String,Integer> counter;
	private List<VisibilityRule> visibleWhen;
	private final ModelBlock model;

	private DetailTab(Kind kind, String title) {
		if (ib(title))
			throw iaex("DetailTab title must not be null or blank.");
		this.kind = kind;
		this.title = title;
		this.model = new ModelBlock("detailtab", title);
	}

	@Override /* Handled */
	public ModelBlock modelBlock() { return model; }

	@Override /* Handled */
	public DetailTab self() { return this; }

	/**
	 * Starts a fields-grid tab.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param fields The row field names shown, in order.  Unique within the tab.
	 * @return A new tab.
	 */
	public static DetailTab fields(String title, String...fields) {
		var t = new DetailTab(Kind.FIELDS, title);
		t.fields.addAll(Arrays.asList(fields));
		return t;
	}

	/** Starts the generated Details tab whose field list the owning table fills in. */
	static DetailTab autoFields(String title, List<String> fields) {
		var t = new DetailTab(Kind.FIELDS, title);
		t.autoFields = true;
		t.fields.addAll(fields);
		return t;
	}

	/**
	 * Starts a nested-table tab.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param view The nested table; it must declare a rows data URL.
	 * @return A new tab.
	 */
	public static DetailTab table(String title, TableSpec view) {
		var t = new DetailTab(Kind.TABLE, title);
		t.view = view;
		return t;
	}

	/**
	 * Starts a related-records tab: a child table scoped to the open row through a foreign key.
	 *
	 * <p>
	 * The child table is copied under a derived view id, so nothing of the page table it came from reaches the host
	 * page: the copy drops the selection, the bulk bar, the row detail, the ribbon and the page state, and keeps the
	 * columns, the row actions and the footer.  The tab sends the open row's id as the {@code foreignKey} request
	 * parameter, and the endpoint that serves the child table applies that scope on the server.  Its count shows in the
	 * tab label: set {@link #count(Function)} to show it before the tab opens, otherwise the tab shows its row count once
	 * it has loaded.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	DetailTab.<jsm>related</jsm>(<js>"Contacts"</js>, <jv>contactsTable</jv>, <js>"accountId"</js>)
	 * 		.limit(5).viewAll(<js>"/console/contacts"</js>).create(<js>"add-contact"</js>)
	 * </p>
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param child The child table; it must declare a rows data URL.
	 * @param foreignKey The request parameter, and the child column, that holds the parent row id.  Must not be blank.
	 * @return A new tab.
	 */
	public static DetailTab related(String title, TableSpec child, String foreignKey) {
		var t = new DetailTab(Kind.TABLE, title);
		t.view = child;
		t.related = true;
		t.scopeParam = foreignKey;
		return t;
	}

	/**
	 * Starts a chart tab.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param region The chart region.
	 * @return A new tab.
	 */
	public static DetailTab chart(String title, RegionDef region) {
		var t = new DetailTab(Kind.CHART, title);
		t.region = region;
		return t;
	}

	/**
	 * Starts a client-rendered tab.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param renderer The name of a renderer registered in the browser; letters, digits, {@code . _ -}, at most 64.
	 * @return A new tab.
	 */
	public static DetailTab client(String title, String renderer) {
		var t = new DetailTab(Kind.CLIENT, title);
		t.renderer = renderer;
		return t;
	}

	/**
	 * Starts a calendar tab.
	 *
	 * <p>
	 * The pane draws a month grid of the definition's events in the browser; the events a row carries travel with the
	 * tab, and a definition {@link CalendarDef#endpoint endpoint} (which may contain {@code {id}} for the row id) feeds
	 * the months a reader navigates to.  The tab carries no "today": the browser works out the civil date itself.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param def The calendar definition.  Must not be <jk>null</jk>.
	 * @return A new tab.
	 */
	public static DetailTab calendar(String title, CalendarDef def) {
		var t = new DetailTab(Kind.CALENDAR, title);
		t.calendar = def;
		return t;
	}

	/**
	 * Starts a timeline tab.
	 *
	 * <p>
	 * The pane shows the definition's feed for the row: entries grouped by day, a "Load older" button, optional kind
	 * filter chips and an optional composer.  The feed {@link TimelineDef#endpoint endpoint} may contain {@code {id}}
	 * for the row id.  Combine it with {@link #countFromRows()} to show the entry count on the tab.
	 *
	 * @param title The tab title.  Must not be blank.
	 * @param def The timeline definition.  Must not be <jk>null</jk>.
	 * @return A new tab.
	 */
	public static DetailTab timeline(String title, TimelineDef def) {
		var t = new DetailTab(Kind.TIMELINE, title);
		t.timeline = def;
		return t;
	}

	/**
	 * Sets the tab id (default: the slug of the title).
	 *
	 * @param value The id; lower-case letter first, then lower-case letters, digits and {@code -}, at most 32.
	 * @return This object.
	 */
	public DetailTab id(String value) {
		id = value;
		return this;
	}

	/**
	 * Sets the tab icon.
	 *
	 * @param value An icon name.
	 * @return This object.
	 */
	public DetailTab icon(String value) {
		icon = value;
		return this;
	}

	/**
	 * Sets the per-tab GET endpoint.
	 *
	 * @param value A same-origin path template; {@code {id}} is replaced by the row id.
	 * @return This object.
	 */
	public DetailTab endpoint(String value) {
		endpoint = value;
		return this;
	}

	/**
	 * Sets the text shown when the tab has nothing to show.
	 *
	 * @param value The text.
	 * @return This object.
	 */
	public DetailTab emptyText(String value) {
		emptyText = value;
		return this;
	}

	/**
	 * Sets the grid column count of a fields tab.
	 *
	 * @param n The count, 1 to 4; 0 inherits the detail's count.
	 * @return This object.
	 */
	public DetailTab columns(int n) {
		columns = n;
		return this;
	}

	/**
	 * Groups some of a fields tab's fields under a heading.  Fields in no group follow, under no heading.
	 *
	 * @param groupTitle The heading.
	 * @param groupFields The fields; each must be in the tab's field list and in no other group.
	 * @return This object.
	 */
	public DetailTab group(String groupTitle, String...groupFields) {
		groups.add(new Group(groupTitle, List.of(groupFields)));
		return this;
	}

	/**
	 * Sets the query parameter carrying the parent row id to a nested table.
	 *
	 * @param value The parameter name (default {@code parentId}).
	 * @return This object.
	 */
	public DetailTab scopeParam(String value) {
		scopeParam = value;
		return this;
	}

	/**
	 * Shows the nested table's row count in the tab label once the tab has loaded.  Table tabs only.
	 *
	 * @return This object.
	 */
	public DetailTab countFromRows() {
		countFromRows = true;
		return this;
	}

	/**
	 * Sets a server-side counter shown in the tab label.  The value travels in the detail's {@code counts}.
	 *
	 * @param f Maps a row id to a count.
	 * @return This object.
	 */
	public DetailTab count(Function<String,Integer> f) {
		counter = f;
		return this;
	}

	/**
	 * Shows only the first rows of a related tab, with no paging.  Related tabs only.
	 *
	 * @param n The most rows to show; at least 1.
	 * @return This object.
	 */
	public DetailTab limit(int n) {
		relatedLimit = n;
		return this;
	}

	/**
	 * Narrows a related tab to the child rows whose column matches an expression.  Related tabs only.
	 *
	 * <p>
	 * The pair travels with every request of the tab as the query parameter {@code column=expression}, next to the
	 * foreign key, and the "View all" link carries it as a column filter.  The endpoint serving the child table
	 * applies it.  A server-side counter set with {@link #count(Function)} must apply the same narrowing.
	 *
	 * @param column The child column.  Must not be blank.
	 * @param expression The filter expression, for example {@code $nin(WON,LOST)}.  Must not be blank.
	 * @return This object.
	 */
	public DetailTab filter(String column, String expression) {
		relatedFilters.put(column, expression);
		return this;
	}

	/**
	 * Adds a "View all" link to a related tab: the child page, filtered to the open row.  Related tabs only.
	 *
	 * <p>
	 * The link is the page path plus a shareable {@code state} parameter that holds a filter on the foreign key and on
	 * any {@link #filter(String, String)}.  The foreign key must be a column of the page's table.
	 *
	 * @param path A same-origin path.
	 * @return This object.
	 */
	public DetailTab viewAll(String path) {
		viewAllPath = path;
		return this;
	}

	/**
	 * Adds a create button to a related tab that opens one of the child table's own dialogs.  Related tabs only.
	 *
	 * <p>
	 * The id names a dialog item of the child table's ribbon, or a row action that has a form.  The button sends the
	 * open row's id with the dialog: a {@code {foreignKey}} token in the form or endpoint URL is replaced by it, and a
	 * form URL with no such token gets {@code foreignKey=<id>} as a query parameter so the form can prefill the field.
	 *
	 * @param id The ribbon dialog or row action id.
	 * @return This object.
	 */
	public DetailTab create(String id) {
		createId = id;
		return this;
	}

	/**
	 * Sets whether the tab reloads when the table polls.
	 *
	 * @param value The flag (default <jk>false</jk>).
	 * @return This object.
	 */
	public DetailTab refreshOnPoll(boolean value) {
		refreshOnPoll = value;
		return this;
	}

	/**
	 * Hides the tab unless every rule matches.  Presentation only; it never authorises.
	 *
	 * @param rules The rules.
	 * @return This object.
	 */
	public DetailTab visibleWhen(VisibilityRule...rules) {
		visibleWhen = l(rules);
		return this;
	}

	String resolvedId() {
		return id != null ? id : slug(title);
	}

	static String slug(String t) {
		var s = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
		var b = 0;
		var e = s.length();
		while (b < e && s.charAt(b) == '-')
			b++;
		while (e > b && s.charAt(e - 1) == '-')
			e--;
		return s.substring(b, e);
	}

	Kind kind() {
		return kind;
	}

	boolean hasCounter() {
		return counter != null;
	}

	Integer count(String rowId) {
		return counter == null ? null : counter.apply(rowId);
	}

	List<String> fieldNames() {
		return List.copyOf(fields);
	}

	private void validate() {
		var rid = resolvedId();
		if (! ID_GRAMMAR.matcher(rid).matches())
			throw iaex("DetailTab '%s' id '%s' must match %s.", title, rid, ID_GRAMMAR.pattern());
		if (endpoint != null && ! RegionDef.isSafeDetailEndpoint(endpoint))
			throw iaex("DetailTab '%s' endpoint '%s' is not a same-origin path.", rid, endpoint);
		if (! related && (relatedLimit != 0 || viewAllPath != null || createId != null || ! relatedFilters.isEmpty()))
			throw iaex("DetailTab '%s' limit, filter, viewAll and create apply to related tabs only.", rid);
		if (related)
			validateRelated(rid);
		if (countFromRows && kind != Kind.TABLE && kind != Kind.TIMELINE)
			throw iaex("DetailTab '%s' countFromRows applies to table and timeline tabs only.", rid);
		switch (kind) {
			case FIELDS -> validateFields(rid);
			case TABLE -> {
				if (view == null)
					throw iaex("DetailTab '%s' needs a nested table.", rid);
				if (ib(scopeParam))
					throw iaex("DetailTab '%s' scopeParam must not be blank.", rid);
			}
			case CHART -> {
				if (region == null)
					throw iaex("DetailTab '%s' needs a chart region.", rid);
			}
			case CLIENT -> {
				if (renderer == null || ! RENDERER_GRAMMAR.matcher(renderer).matches())
					throw iaex("DetailTab '%s' renderer '%s' must match %s.", rid, renderer, RENDERER_GRAMMAR.pattern());
			}
			case CALENDAR -> {
				if (calendar == null)
					throw iaex("DetailTab '%s' needs a calendar definition.", rid);
				if (endpoint != null)
					throw iaex("DetailTab '%s' takes its endpoint from the calendar definition, not the tab.", rid);
				calendar.validate();
			}
			case TIMELINE -> {
				if (timeline == null)
					throw iaex("DetailTab '%s' needs a timeline definition.", rid);
				if (endpoint != null)
					throw iaex("DetailTab '%s' takes its endpoint from the timeline definition, not the tab.", rid);
				timeline.validate();
			}
		}
	}

	private void validateRelated(String rid) {
		if (relatedLimit < 0)
			throw iaex("DetailTab '%s' limit must be at least 1, was %s.", rid, relatedLimit);
		if (viewAllPath != null && ! RegionDef.isSafeDetailEndpoint(viewAllPath + "/{id}"))
			throw iaex("DetailTab '%s' viewAll '%s' is not a same-origin path.", rid, viewAllPath);
		for (var e : relatedFilters.entrySet())
			if (ib(e.getKey()) || ib(e.getValue()))
				throw iaex("DetailTab '%s' filter column and expression must not be blank.", rid);
		if (relatedFilters.containsKey(scopeParam))
			throw iaex("DetailTab '%s' filter column '%s' is the foreign key.", rid, scopeParam);
	}

	private void validateFields(String rid) {
		if (columns != 0 && (columns < 1 || columns > 4))
			throw iaex("DetailTab '%s' columns must be 1 to 4, was %s.", rid, columns);
		if (fields.isEmpty() && ! autoFields)
			throw iaex("DetailTab '%s' needs at least one field.", rid);
		var seen = new HashSet<String>();
		for (var f : fields)
			if (ib(f) || ! seen.add(f))
				throw iaex("DetailTab '%s' field '%s' is blank or repeated.", rid, f);
		var grouped = new HashSet<String>();
		for (var g : groups)
			for (var f : g.fields()) {
				if (! seen.contains(f))
					throw iaex("DetailTab '%s' group '%s' names field '%s' which is not in the tab.", rid, g.title(), f);
				if (! grouped.add(f))
					throw iaex("DetailTab '%s' field '%s' is in more than one group.", rid, f);
			}
	}

	private String relatedViewId() {
		return view.id() + "-in-" + resolvedId();
	}

	private Map<String,Object> relatedMap() {
		var r = new LinkedHashMap<String,Object>();
		r.put("foreignKey", scopeParam);
		if (relatedLimit > 0)
			r.put("limit", relatedLimit);
		if (! relatedFilters.isEmpty())
			r.put("filters", new LinkedHashMap<>(relatedFilters));
		if (viewAllPath != null)
			r.put("viewAll", viewAllPath);
		if (createId != null)
			r.put("create", createItem());
		return r;
	}

	/** The child table's dialog the create button opens: a ribbon dialog item first, then a row action that has a form. */
	private Map<String,Object> createItem() {
		var body = view.toCardBody();
		for (var o : listOf(body.get("ribbon")))
			if (o instanceof Map<?,?> m && eq(createId, m.get("id")) && eq("dialog", m.get("type")))
				return item(m);
		for (var o : listOf(body.get("rowActions")))
			if (o instanceof Map<?,?> m && eq(createId, m.get("id")) && m.get("form") != null)
				return item(m);
		throw iaex("DetailTab '%s' create '%s' names no ribbon dialog or row action with a form on table '%s'.", resolvedId(), createId, view.id());
	}

	private static List<?> listOf(Object o) {
		return o instanceof List<?> l ? l : List.of();
	}

	private static Map<String,Object> item(Map<?,?> m) {
		var out = new LinkedHashMap<String,Object>();
		for (var e : m.entrySet())
			if (! eq("visibleWhen", e.getKey()))
				out.put((String)e.getKey(), e.getValue());
		out.putIfAbsent("title", out.get("label"));
		out.put("type", "dialog");
		return out;
	}

	/** The wire shape of a calendar tab's definition: no "today", so the serialization is deterministic. */
	private static Map<String,Object> calendarMap(CalendarDef def) {
		var c = new LinkedHashMap<String,Object>();
		c.put("id", def.id);
		if (def.endpoint != null)
			c.put("endpoint", def.endpoint);
		c.put("view", def.effectiveView().name().toLowerCase(Locale.ROOT));
		c.put("weekStart", def.effectiveWeekStart().token());
		c.put("maxPerDay", def.effectiveMaxPerDay());
		c.put("laneBudget", def.effectiveLaneBudget());
		if (def.initialYear != null)
			c.put("initialYear", def.initialYear);
		if (def.initialMonth != null)
			c.put("initialMonth", def.initialMonth);
		var cats = new ArrayList<Map<String,Object>>();
		if (def.categories != null)
			for (var cat : def.categories) {
				var cm = new LinkedHashMap<String,Object>();
				cm.put("id", cat.id);
				cm.put("label", cat.label);
				cm.put("color", cat.effectiveColor().token());
				if (cat.description != null && ! cat.description.isBlank())
					cm.put("description", cat.description);
				cats.add(cm);
			}
		c.put("categories", cats);
		var events = new ArrayList<Map<String,Object>>();
		for (var e : def.wellFormedEvents())
			events.add(CalendarEmitter.eventMap(e));
		c.put("events", events);
		return c;
	}

	/**
	 * Serializes this tab to its wire shape.
	 *
	 * @return The tab map.
	 * @throws IllegalArgumentException If the tab is invalid.
	 */
	public Map<String,Object> toMap() {
		validate();
		var m = new LinkedHashMap<String,Object>();
		m.put("id", resolvedId());
		m.put("kind", kind.wire());
		m.put("title", title);
		if (icon != null)
			m.put("icon", icon);
		if (kind == Kind.FIELDS) {
			if (columns != 0)
				m.put("columns", columns);
			m.put("fields", List.copyOf(fields));
			if (! groups.isEmpty()) {
				var gl = new ArrayList<Map<String,Object>>();
				for (var g : groups) {
					var gm = new LinkedHashMap<String,Object>();
					gm.put("title", g.title());
					gm.put("fields", g.fields());
					gl.add(gm);
				}
				m.put("groups", gl);
			}
		}
		if (kind == Kind.TABLE && related)
			m.put("nested", NestedSlot.ofRelated(view, scopeParam, relatedViewId(), relatedLimit, relatedFilters));
		else if (kind == Kind.TABLE)
			m.put("nested", NestedSlot.of(view, scopeParam));
		if (related)
			m.put("related", relatedMap());
		if (related && ! hasCounter())
			m.put("count", "rows");
		if (countFromRows)
			m.put("count", "rows");
		if (emptyText != null)
			m.put("emptyText", emptyText);
		if (endpoint != null)
			m.put("endpoint", endpoint);
		if (renderer != null && kind == Kind.CLIENT)
			m.put("renderer", renderer);
		if (refreshOnPoll)
			m.put("refreshOnPoll", true);
		if (kind == Kind.CHART) {
			var r = new LinkedHashMap<>(region.toContractMap());
			r.remove("contractVersion");
			m.put("region", r);
		}
		if (kind == Kind.CALENDAR)
			m.put("calendar", calendarMap(calendar));
		if (kind == Kind.TIMELINE)
			m.put("timeline", timeline.toMap());
		if (visibleWhen != null && ! visibleWhen.isEmpty())
			m.put("visibleWhen", VisibilityRule.toMaps(visibleWhen));
		model.validate();
		var mm = model.toMap();
		if (mm != null)
			m.put("model", mm);
		return m;
	}
}
