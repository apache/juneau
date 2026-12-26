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

import org.apache.juneau.console.*;
import org.apache.juneau.marshall.collections.*;

/**
 * One ribbon (toolbar) entry above a table.
 *
 * <p>
 * The ribbon runtime ({@code juneau-ribbon.js}) implements every behavior; this type only names it and carries its
 * parameters.  {@link #toMap()} produces the same {@code {type, ...}} entry the runtime reads from {@code viewDef.ribbon}.
 *
 * <p>
 * Setters are not gated per item type, but {@link #toMap()} fails loudly rather than emit a key the runtime ignores
 * for that type (for example {@code form} on a {@code refresh}, or {@code symbol} on an {@code optionGroup}), and
 * checks the invariants the runtime cannot: a top-level {@code option} needs {@code column} or {@code param} (exactly
 * one) plus a {@code value}, and a group's {@code default} must name a member.  Group members take only
 * {@code id}, {@code title}, {@code symbol}, {@code column}, {@code param} and {@code value}.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jv>table</jv>.ribbon(
 * 		RibbonItem.<jsm>collapseAll</jsm>(),
 * 		RibbonItem.<jsm>export</jsm>(<js>"csv"</js>, <js>"json"</js>),
 * 		RibbonItem.<jsm>exportButtons</jsm>(<js>"export-copy"</js>, <js>"csv"</js>).optional(<js>"excel"</js>, <js>"pdf"</js>),
 * 		RibbonItem.<jsm>option</jsm>(<js>"dropped-only"</js>).title(<js>"Dropped only"</js>).column(<js>"status"</js>).value(<js>"$eq(DROPPED)"</js>).persist(<jk>true</jk>),
 * 		RibbonItem.<jsm>optionGroup</jsm>(<js>"phase"</js>,
 * 			RibbonItem.<jsm>option</jsm>(<js>"pending"</js>).column(<js>"phase"</js>).value(<js>"$in(Waiting)"</js>),
 * 			RibbonItem.<jsm>option</jsm>(<js>"done"</js>).column(<js>"phase"</js>).value(<js>"$in(Completed)"</js>)
 * 		).defaultOption(<js>"pending"</js>),
 * 		RibbonItem.<jsm>dialog</jsm>(<js>"add"</js>).title(<js>"Add repo"</js>).form(<js>"/rest/skill-repos/add-modal"</js>)
 * 			.endpoint(<js>"/rest/skill-repos/new"</js>).method(RowAction.Method.<jsf>POST</jsf>)
 * 			.onSuccess(RowAction.OnSuccess.<jsf>REDRAW</jsf>),
 * 		RibbonItem.<jsm>refresh</jsm>());
 *
 * 	RibbonItem.<jsm>refresh</jsm>().title(<js>"Refresh tasks"</js>).target(<js>"tasks"</js>);
 * 	RibbonItem.<jsm>publish</jsm>(<js>"Focus east"</js>, <js>"app.region-picked"</js>, Map.<jsm>of</jsm>(<js>"region"</js>, <js>"east"</js>));
 * </p>
 */
@SuppressWarnings({
	"java:S1192", // Repeated literals are contract wire keys; named constants would obscure the contract shape.
	"java:S3776" // Validation and rendering chains many independent guards; splitting them adds no clarity.
})
public final class RibbonItem implements Handled<RibbonItem> {

	private static final List<String> EXPORT_BUTTONS = List.of("export-copy", "csv", "print", "excel", "pdf");
	private static final List<String> EXPORT_OPTIONAL = List.of("excel", "pdf");
	private static final List<String> EXPORT_FORMATS = List.of("csv", "ndjson", "json");
	private static final List<String> EXPORT_MODES = List.of("server", "buttons", "copy");
	private static final List<String> COPY_FORMATS = List.of("tsv", "markdown", "csv");
	private static final List<String> APPEARANCES = List.of("icon");

	// The keys juneau-ribbon.js reads for each item type (everything else is ignored there, so toMap() rejects it).
	private static final Set<String> COMMON = Set.of("type", "id", "title", "group", "appearance", "symbol", "visibleWhen", "model");
	private static final Map<String,Set<String>> ALLOWED = Map.ofEntries(
		Map.entry("refresh", union(COMMON, "target")),
		Map.entry("collapseAll", union(COMMON, "target")),
		Map.entry("pausePolling", union(COMMON, "target")),
		Map.entry("resetDefaults", COMMON),
		Map.entry("search", Set.of("type", "id", "title", "group", "visibleWhen", "model")),
		Map.entry("linkButton", COMMON),
		Map.entry("columnSettings", COMMON),
		Map.entry("dialog", union(COMMON, "form", "endpoint", "method", "onSuccess")),
		Map.entry("export", Set.of("type", "id", "group", "appearance", "mode", "formats", "buttons", "optional", "visibleWhen", "model")),
		Map.entry("option", union(COMMON, "column", "param", "value", "persist", "default", "target")),
		Map.entry("optionGroup", Set.of("type", "id", "title", "group", "appearance", "persist", "default", "deselectable", "options", "target", "visibleWhen", "model")),
		Map.entry("publish", union(COMMON, "topic", "payload")),
		Map.entry("action", Set.of("type", "id", "icon", "label", "title", "appearance", "optional", "visibleWhen", "model")),
		Map.entry("divider", Set.of("type", "visibleWhen", "model"))
	);
	private static final Pattern CARD_ID = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,63}$");
	private static final Set<String> MEMBER_ALLOWED = Set.of("id", "title", "symbol", "column", "param", "value");

	private final String type;
	private String id;
	private boolean idExplicit;
	private String icon;
	private String label;
	private final ModelBlock model;
	private String title;
	private String group;
	private String appearance;
	private String symbol;
	private String form;
	private String endpoint;
	private String method;
	private String onSuccess;
	private List<String> buttons;
	private List<String> optional;
	private List<String> formats;
	private boolean serverExport;
	private boolean copyExport;
	private String column;
	private String param;
	private String value;
	private Boolean persist;
	private Object dflt;  // Boolean for an option, String (member id) for an optionGroup.
	private Boolean deselectable;
	private List<RibbonItem> options;
	private String target;
	private List<VisibilityRule> visibleWhen;
	private String topic;
	private Map<String,Object> payload;

	private RibbonItem(String type) {
		this.type = type;
		this.model = new ModelBlock("ribbonitem", type);
	}

	/** The stock item types whose id defaults to the type name; the same map the client applies. */
	static Map<String,String> defaultIds() {
		var m = new LinkedHashMap<String,String>();
		for (var t : new String[]{"refresh", "collapseAll", "pausePolling", "resetDefaults", "export"})
			m.put(t, t);
		m.put("search", "search");
		m.put("linkButton", "link");
		m.put("columnSettings", "columns");
		return m;
	}

	private static RibbonItem stockAs(String type, String defaultId) {
		var r = new RibbonItem(type);
		r.id = defaultId;
		return r;
	}

	private static RibbonItem stock(String type) {
		var r = new RibbonItem(type);
		r.id = type;
		return r;
	}

	@Override /* Handled */
	public ModelBlock modelBlock() { return model; }

	@Override /* Handled */
	public RibbonItem self() { return this; }

	/**
	 * A custom button whose click runs a handler declared with {@link #action(String,String,String)} or
	 * {@link #on(String,String)}.
	 *
	 * @param id The item's id.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk> or blank.
	 */
	public static RibbonItem action(String id) {
		if (ib(id))
			throw iaex("RibbonItem action id must not be null or blank.");
		var r = new RibbonItem("action");
		r.id = id;
		r.idExplicit = true;
		return r;
	}

	/**
	 * Sets the icon of an {@code action} item.
	 *
	 * @param v The icon name.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem icon(String v) {
		icon = v;
		return this;
	}

	/**
	 * Sets the label of an {@code action} item.
	 *
	 * @param v The label.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem label(String v) {
		label = v;
		return this;
	}

	/**
	 * Validates a whole ribbon: every non-divider item has an id (a {@code publish} needs an explicit one), a second
	 * stock item of the same kind needs an explicit id, and ids are unique.
	 *
	 * @param tableId The owning table id, for messages.
	 * @param items The items, in order.
	 * @throws IllegalArgumentException If a rule is broken.
	 */
	static void validateList(String tableId, List<RibbonItem> items) {
		var seen = new HashMap<String,Integer>();
		for (var i = 0; i < items.size(); i++) {
			var it = items.get(i);
			if ("divider".equals(it.type))
				continue;
			if (it.id == null)
				throw iaex("table '%s' ribbon item %s: a %s item needs an explicit id(...).", tableId, i, it.type);
			var prev = seen.put(it.id, i);
			if (prev != null) {
				if (! it.idExplicit)
					throw iaex("table '%s' ribbon item %s: a second %s item (also item %s) needs an explicit id(...).", tableId, i, it.type, prev);
				throw iaex("table '%s' ribbon item %s: duplicate id '%s' (also item %s).", tableId, i, it.id, prev);
			}
		}
	}

	/**
	 * The table's search box.  A slot the runtime fills with the table's search field; it takes no symbol or appearance.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem search() {
		return stockAs("search", "search");
	}

	/**
	 * The copy-shareable-link button.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem linkButton() {
		return stockAs("linkButton", "link");
	}

	/**
	 * The button that opens the column chooser (View Settings).
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem columnSettings() {
		return stockAs("columnSettings", "columns");
	}

	/**
	 * A visual separator between ribbon items; it also closes any open item cluster.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem divider() {
		return new RibbonItem("divider");
	}

	/**
	 * The ribbon's reload-the-table button.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem refresh() {
		return stock("refresh");
	}

	/**
	 * The ribbon's collapse-all-detail-rows button.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem collapseAll() {
		return stock("collapseAll");
	}

	/**
	 * The ribbon's pause/resume auto-refresh toggle.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem pausePolling() {
		return stock("pausePolling");
	}

	/**
	 * The ribbon's reset-to-defaults button: puts the table back on its built-in "Default" view (columns, sort,
	 * search and options) and applies it at once, with no dialog.
	 *
	 * <p>
	 * Consumers declare it in the {@code page} group.  It acts on its own table only, so it takes no {@code target}.
	 *
	 * @return A new {@link RibbonItem}.
	 */
	public static RibbonItem resetDefaults() {
		return stock("resetDefaults");
	}

	/**
	 * The ribbon's server export: one button per format, each sending the table's current request (filters, search and
	 * sort) to the table's {@link TableSpec#exportUrl(String) exportUrl}.
	 *
	 * <p>
	 * Needs a {@code dataMode} of {@code server}, an {@code exportUrl} and a row-id field on the table, which
	 * {@link TableSpec#validate()} checks.  For the browser-side DataTables Buttons export, see
	 * {@link #exportButtons(String...)}.
	 *
	 * @param formats Any of {@code csv}, {@code ndjson} or {@code json}.  No arguments means all three, in that order.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If a format is unknown or repeated.
	 */
	public static RibbonItem export(String...formats) {
		var ids = formats.length == 0 ? EXPORT_FORMATS : List.of(formats);
		var seen = new LinkedHashSet<String>();
		for (var f : ids) {
			checkOneOf(f, EXPORT_FORMATS, "export format");
			if (! seen.add(f))
				throw iaex("RibbonItem export format '%s' is listed twice.", f);
		}
		var r = stock("export");
		r.serverExport = true;
		r.formats = List.copyOf(ids);
		return r;
	}

	/**
	 * The ribbon's browser-side export menu (DataTables Buttons), offering the named buttons.
	 *
	 * <p>
	 * This is an explicit opt-in; it exports the rows the browser holds.  Its id is {@code export-buttons}, so it can sit
	 * beside a server {@link #export(String...) export} item.  The page must list the {@code datatables-buttons}
	 * toolkit pack.
	 *
	 * <p>
	 * A button here is required: if its library is missing at runtime (JSZip for {@code excel}, pdfMake for
	 * {@code pdf}) it renders disabled and logs an error.  Use {@link #optional(String...)} for buttons that should
	 * simply be omitted when their library is absent.  The menu may consist of optional buttons alone, but
	 * {@link #toMap()} rejects one with no buttons at all.
	 *
	 * @param buttons The required buttons, each one of {@code export-copy}, {@code csv}, {@code print}, {@code excel} or
	 * 	{@code pdf}.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code buttons} names a button not in that set.
	 */
	public static RibbonItem exportButtons(String...buttons) {
		for (var b : buttons)
			checkOneOf(b, EXPORT_BUTTONS, "export button");
		var r = stockAs("export", "export-buttons");
		r.buttons = buttons.length == 0 ? null : List.of(buttons);
		return r;
	}

	/**
	 * The ribbon's copy item: copy the table's rows as TSV or Markdown, or download them as a CSV file, all in the browser.
	 *
	 * <p>
	 * The rows copied are the selected rows when any are selected, otherwise the rows the table currently shows
	 * (the filtered rows of a client table, the current page of a server table).  Needs no export URL.  Its id is
	 * {@code copy}, so it can sit beside a server {@link #export(String...) export} item.
	 *
	 * @param formats Any of {@code tsv}, {@code markdown} or {@code csv}.  No arguments means all three, in that order.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If a format is unknown or repeated.
	 */
	public static RibbonItem copy(String...formats) {
		var ids = formats.length == 0 ? COPY_FORMATS : List.of(formats);
		var seen = new LinkedHashSet<String>();
		for (var f : ids) {
			checkOneOf(f, COPY_FORMATS, "copy format");
			if (! seen.add(f))
				throw iaex("RibbonItem copy format '%s' is listed twice.", f);
		}
		var r = stockAs("export", "copy");
		r.copyExport = true;
		r.formats = List.copyOf(ids);
		return r;
	}

	boolean isServerExport() { return serverExport; }

	/** The file formats of a server export item, as wire ids; empty for any other item. */
	private String exportMode() {
		if (serverExport)
			return "server";
		return copyExport ? "copy" : "buttons";
	}

	List<String> formats() { return formats == null ? List.of() : List.copyOf(formats); }

	/**
	 * A ribbon button that opens a modal dialog.
	 *
	 * @param actionId This item's stable id (also the dialog's logical name).  Must not be <jk>null</jk> or blank.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code actionId} is <jk>null</jk> or blank.
	 */
	public static RibbonItem dialog(String actionId) {
		if (ib(actionId))
			throw iaex("RibbonItem dialog action id must not be null or blank.");
		var r = new RibbonItem("dialog");
		r.id = actionId;
		r.idExplicit = true;
		return r;
	}

	/**
	 * A server-query toggle button.
	 *
	 * <p>
	 * Set exactly one of {@link #column(String)} (a BeanQuery {@code $}-expression {@link #value(String) value}
	 * against that column) or {@link #param(String)} (a URL query parameter).  Checked by {@link #toMap()}.
	 *
	 * @param id The toggle's stable id.  Must not be <jk>null</jk> or blank.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk> or blank.
	 */
	public static RibbonItem option(String id) {
		if (ib(id))
			throw iaex("RibbonItem option id must not be null or blank.");
		var r = new RibbonItem("option");
		r.id = id;
		r.idExplicit = true;
		return r;
	}

	/**
	 * A group of mutually exclusive {@link #option(String) option} toggles.
	 *
	 * <p>
	 * A member may omit {@code column}/{@code param}/{@code value}; selecting it then applies no filter (an "All"
	 * member).
	 *
	 * @param id The group's stable id.  Must not be <jk>null</jk> or blank.
	 * @param members The members, each created by {@link #option(String)}.  Must not be empty.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code id} is <jk>null</jk> or blank, or {@code members} is empty or
	 * 	holds anything other than an {@code option}.
	 */
	public static RibbonItem optionGroup(String id, RibbonItem...members) {
		if (ib(id))
			throw iaex("RibbonItem optionGroup id must not be null or blank.");
		if (members.length == 0)
			throw iaex("RibbonItem optionGroup '%s' requires at least one option.", id);
		for (var m : members)
			if (! "option".equals(m.type))
				throw iaex("RibbonItem optionGroup '%s' member must be an option, not '%s'.", id, m.type);
		var r = new RibbonItem("optionGroup");
		r.id = id;
		r.idExplicit = true;
		r.options = List.of(members);
		return r;
	}

	/**
	 * A ribbon button that publishes a message when clicked.  The topic must be a custom topic declared in the
	 * page's {@code topics} or a card's {@code publishes}, or {@code cmd:<cardId>}; the console's wiring check
	 * enforces that.  Rendered only on a console page (no bus, no button).
	 *
	 * @param title The button label.
	 * @param topic The topic to publish.
	 * @param payload A JSON-serializable payload, or <jk>null</jk> for <code>{}</code>.
	 * @return A new {@link RibbonItem}.
	 * @throws IllegalArgumentException If {@code title} or {@code topic} is <jk>null</jk> or blank.
	 */
	public static RibbonItem publish(String title, String topic, Map<String,Object> payload) {
		if (ib(title))
			throw iaex("RibbonItem publish requires a title.");
		if (ib(topic))
			throw iaex("RibbonItem publish '%s' requires a topic.", title);
		var i = new RibbonItem("publish");
		i.title = title;
		i.topic = topic;
		i.payload = payload == null ? null : new LinkedHashMap<>(payload);
		return i;
	}

	/**
	 * Sends this item's command to another card instead of its own table.  Accepted on {@code refresh},
	 * {@code collapseAll}, {@code pausePolling}, {@code option} and {@code optionGroup}; {@link #toMap()} rejects it
	 * elsewhere.
	 *
	 * @param cardId The target card id; the console's wiring check verifies it names a card that handles the op.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code cardId} is not a valid card id.
	 */
	public RibbonItem target(String cardId) {
		if (cardId == null || ! CARD_ID.matcher(cardId).matches())
			throw iaex("RibbonItem target '%s' must match ^[A-Za-z][A-Za-z0-9_-]{0,63}$.", cardId);
		target = cardId;
		return this;
	}

	/**
	 * Hides this item unless every rule matches the console's facts.  Evaluated by the client; this only serializes the
	 * rules.  Accepted on every item type; not on an {@code optionGroup} member.
	 *
	 * @param rules The rules, ANDed together.  None clears them.
	 * @return This object.
	 */
	public RibbonItem visibleWhen(VisibilityRule...rules) {
		if (rules == null || Arrays.stream(rules).anyMatch(Objects::isNull))
			throw iaex("RibbonItem visibleWhen rules must not be null.");
		visibleWhen = rules.length == 0 ? null : List.of(rules);
		return this;
	}

	/**
	 * Sets this item's stable id.
	 *
	 * <p>
	 * The id is emitted on the item's ribbon entry, where it is scoped to its card (it is not stamped as a DOM id).
	 * {@link #toMap()} rejects an id on the types the runtime ignores it for
	 * ({@code divider}).
	 *
	 * @param v The id.  Must not be <jk>null</jk> or blank.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code v} is <jk>null</jk> or blank.
	 */
	public RibbonItem id(String v) {
		if (ib(v))
			throw iaex("RibbonItem %s id must not be null or blank.", type);
		id = v;
		idExplicit = true;
		return this;
	}

	/**
	 * Sets this item's title/label text.
	 *
	 * <p>
	 * On an {@code optionGroup} the title is not drawn; it becomes the group's accessible name
	 * ({@code role="group"} with {@code aria-label}).
	 *
	 * @param v The title.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem title(String v) {
		title = v;
		return this;
	}

	/**
	 * Clusters this item with adjacent items sharing the same group name.
	 *
	 * <p>
	 * The toolbar's canonical group ids are {@code search}, {@code entity}, {@code filter}, {@code export},
	 * {@code viewing}, {@code page} and {@code status}.  Groups using them are sorted into that order among the slots they already
	 * occupy; groups with any other name keep their declared position.  An ungrouped {@code refresh} joins the
	 * {@code page} group, last, when one exists.
	 *
	 * @param v The group name.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem group(String v) {
		group = v;
		return this;
	}

	/**
	 * Sets how this item's button is drawn.
	 *
	 * @param v The appearance; currently only {@code icon}.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code v} is not a known appearance.
	 */
	public RibbonItem appearance(String v) {
		if (v != null)
			checkOneOf(v, APPEARANCES, "appearance");
		appearance = v;
		return this;
	}

	/**
	 * Sets the icon name overriding this item's default icon.
	 *
	 * @param v The icon name.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem symbol(String v) {
		symbol = v;
		return this;
	}

	/**
	 * Sets the form-source URL supplying a dialog item's input fields.
	 *
	 * @param url The form URL.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem form(String url) {
		form = url;
		return this;
	}

	/**
	 * Sets the URL a dialog item's form submits to.
	 *
	 * @param url The endpoint URL.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem endpoint(String url) {
		endpoint = url;
		return this;
	}

	/**
	 * Sets the non-safe HTTP method a dialog item's form submits with.
	 *
	 * @param m The method.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public RibbonItem method(RowAction.Method m) {
		if (m == null)
			throw iaex("RibbonItem method must not be null.");
		method = m.wire();
		return this;
	}

	/**
	 * Sets what the runtime does with a successful dialog submission.
	 *
	 * @param s The success behavior.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public RibbonItem onSuccess(RowAction.OnSuccess s) {
		if (s == null)
			throw iaex("RibbonItem onSuccess must not be null.");
		onSuccess = s.wire();
		return this;
	}

	/**
	 * Adds export buttons that are omitted, rather than rendered disabled, when their library is absent.
	 *
	 * @param names The buttons, each {@code excel} or {@code pdf}.
	 * @return This object.
	 * @throws IllegalArgumentException If a name is not one of those, is already a required button, or this is a
	 * 	server {@link #export(String...) export} item.
	 */
	public RibbonItem optional(String...names) {
		if (serverExport || copyExport)
			throw iaex("RibbonItem export '%s' is a %s export; optional(...) applies to exportButtons(...) only.", id, copyExport ? "copy" : "server");
		for (var n : names) {
			checkOneOf(n, EXPORT_OPTIONAL, "optional export button");
			if (buttons != null && buttons.contains(n))
				throw iaex("RibbonItem export button '%s' is both required and optional.", n);
		}
		optional = names.length == 0 ? null : List.of(names);
		return this;
	}

	/**
	 * Scopes an {@code option} to a table column.
	 *
	 * @param name The row-data column name.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem column(String name) {
		column = name;
		return this;
	}

	/**
	 * Scopes an {@code option} to a URL query parameter.
	 *
	 * @param name The parameter name.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem param(String name) {
		param = name;
		return this;
	}

	/**
	 * Sets an {@code option}'s value: a BeanQuery {@code $}-expression for a {@link #column(String) column}-scoped
	 * option, or the raw parameter value for a {@link #param(String) param}-scoped one.
	 *
	 * @param v The value.  Can be <jk>null</jk> to unset.
	 * @return This object.
	 */
	public RibbonItem value(String v) {
		value = v;
		return this;
	}

	/**
	 * Sets whether this option's (or group's) state is remembered across page loads.
	 *
	 * @param v Whether to persist.
	 * @return This object.
	 */
	public RibbonItem persist(boolean v) {
		persist = v;
		return this;
	}

	/**
	 * Marks an {@code option} as on until the user (or persisted state) says otherwise.
	 *
	 * @return This object.
	 */
	public RibbonItem defaultOn() {
		dflt = Boolean.TRUE;
		return this;
	}

	/**
	 * Selects an {@code optionGroup} member until the user (or persisted state) says otherwise.
	 *
	 * @param memberId The member's id; checked against the members by {@link #toMap()}.
	 * @return This object.
	 * @throws IllegalArgumentException If this item is a plain {@code option} (use {@link #defaultOn()}).
	 */
	public RibbonItem defaultOption(String memberId) {
		if ("option".equals(type))
			throw iaex("RibbonItem option '%s' cannot take defaultOption(); use defaultOn().", id);
		dflt = memberId;
		return this;
	}

	/**
	 * Lets an {@code optionGroup}'s selected member be clicked again to deselect it.
	 *
	 * @param v Whether the group is deselectable.
	 * @return This object.
	 */
	public RibbonItem deselectable(boolean v) {
		deselectable = v;
		return this;
	}

	/**
	 * Builds this item's ribbon entry.
	 *
	 * @return The entry, {@code type} first, then only the keys that were set.
	 * @throws IllegalArgumentException If the item sets a key the runtime ignores for its type, a top-level
	 * 	{@code option} sets neither or both of {@code column} and {@code param} or no {@code value}, an
	 * 	{@code export} has no buttons (or, in server mode, no formats), or a {@code default} does not suit the item (an {@code option} takes
	 * 	{@link #defaultOn()}; an {@code optionGroup} takes {@link #defaultOption(String)} naming a member), or a
	 * 	{@code target} is set on a type the runtime does not route.
	 */
	public JsonMap toMap() {
		var m = toMap(true);
		check(m, null);
		return m;
	}

	private JsonMap toMap(boolean withType) {
		var m = new JsonMap();
		if (withType)
			m.put("type", type);
		if (id != null)
			m.put("id", id);
		if (icon != null)
			m.put("icon", icon);
		if (label != null)
			m.put("label", label);
		if (title != null)
			m.put("title", title);
		if (group != null)
			m.put("group", group);
		if (appearance != null)
			m.put("appearance", appearance);
		if (symbol != null)
			m.put("symbol", symbol);
		if (topic != null)
			m.put("topic", topic);
		if (payload != null)
			m.put("payload", payload);
		if (target != null)
			m.put("target", target);
		if (form != null)
			m.put("form", form);
		if (endpoint != null)
			m.put("endpoint", endpoint);
		if (method != null)
			m.put("method", method);
		if (onSuccess != null)
			m.put("onSuccess", onSuccess);
		if (eq("export", type))
			m.put("mode", exportMode());
		if (formats != null)
			m.put("formats", formats);
		if (buttons != null)
			m.put("buttons", buttons);
		if (optional != null)
			m.put("optional", optional);
		if (column != null)
			m.put("column", column);
		if (param != null)
			m.put("param", param);
		if (value != null)
			m.put("value", value);
		if (persist != null)
			m.put("persist", persist);
		if (dflt != null)
			m.put("default", dflt);
		if (deselectable != null)
			m.put("deselectable", deselectable);
		if (visibleWhen != null)
			m.put("visibleWhen", VisibilityRule.toMaps(visibleWhen));
		if (options != null) {
			m.put("options", new JsonList(options.stream().map(o -> o.toMap(false)).toList()));
		}
		var mm = model.toMap();
		if (mm != null)
			m.put("model", mm);
		return m;
	}

	/**
	 * Validates an authored ribbon item map (for example from a JSON5 card body) with exactly the rules
	 * {@link #toMap()} applies to a built item: a known {@code type}, only keys the runtime reads, an
	 * {@code export} with at least one valid button, an {@code option} with exactly one of {@code column} or
	 * {@code param} plus a {@code value}, a {@code default} that suits the item, a valid {@code appearance} and
	 * {@code target}, a well-formed {@code visibleWhen} (a list of {@code field}/{@code op} rules with a known op), and the same rules for each {@code optionGroup} member.
	 *
	 * @param item The authored item.  Must not be <jk>null</jk>.
	 * @throws IllegalArgumentException If the item is not valid.
	 */
	public static void validate(Map<?,?> item) {
		check(item, null);
	}

	// The one rule set behind toMap() and validate().  parentId is non-null only for an optionGroup member (a map with no 'type').
	private static void check(Map<?,?> m, String parentId) {
		var isMember = parentId != null;
		var t = m.get("type");
		var declaredType = t instanceof String ts ? ts : null;
		var type = isMember ? "option" : declaredType;
		if (! isMember && (type == null || ! ALLOWED.containsKey(type))) {
			if (t == null)
				throw iaex("RibbonItem requires a 'type'; one of '%s'.", String.join(", ", new TreeSet<>(ALLOWED.keySet())));
			if (! (t instanceof String))
				throw iaex("RibbonItem 'type' must be a string, not '%s'; one of '%s'.", t, String.join(", ", new TreeSet<>(ALLOWED.keySet())));
			throw iaex("RibbonItem type '%s' is not one of '%s'.", t, String.join(", ", new TreeSet<>(ALLOWED.keySet())));
		}
		var id = m.get("id");
		if (! isMember) {
			if (eq("export", type))
				checkExport(m);
			if (m.get("appearance") != null)
				checkOneOf(String.valueOf(m.get("appearance")), APPEARANCES, "appearance");
			if (m.get("target") != null && ! (m.get("target") instanceof String ts && CARD_ID.matcher(ts).matches()))
				throw iaex("RibbonItem target '%s' must match ^[A-Za-z][A-Za-z0-9_-]{0,63}$.", m.get("target"));
		}
		if (isMember || "option".equals(type))
			checkScope(m, id, ! isMember);
		if (! isMember && m.get("default") != null)
			checkDefault(m, type, id);
		if (! isMember && m.get("visibleWhen") != null)
			checkVisibleWhen(m.get("visibleWhen"), type, id);
		if ("optionGroup".equals(type) && m.get("options") != null) {
			if (! (m.get("options") instanceof List<?> members))
				throw iaex("RibbonItem optionGroup '%s' options must be a list.", id);
			for (var o : members) {
				if (! (o instanceof Map<?,?> mm))
					throw iaex("RibbonItem optionGroup '%s' each option must be an object.", id);
				check(mm, String.valueOf(id));
			}
		}
		var allowed = isMember ? MEMBER_ALLOWED : ALLOWED.get(type);
		for (var k : m.keySet())
			if (! allowed.contains(String.valueOf(k))) {
				if (isMember)
					throw iaex("RibbonItem optionGroup '%s' member '%s' does not accept '%s'.", parentId, id, k);
				throw iaex("RibbonItem %s%s does not accept '%s'.", type, id == null ? "" : " '" + id + "'", k);
			}
	}

	// A missing mode reads as 'buttons', so older authored items keep working.
	private static void checkExport(Map<?,?> m) {
		var mode = m.get("mode");
		if (mode != null && ! EXPORT_MODES.contains(String.valueOf(mode)))
			throw iaex("RibbonItem export mode '%s' is not one of '%s'.", mode, String.join(", ", EXPORT_MODES));
		if (eq("server", mode)) {
			if (m.get("buttons") != null || m.get("optional") != null)
				throw iaex("RibbonItem export mode 'server' takes formats, not buttons or optional.");
			if (! (m.get("formats") instanceof List<?> l) || l.isEmpty())
				throw iaex("RibbonItem export mode 'server' requires at least one format.");
			checkAll(m.get("formats"), EXPORT_FORMATS, "export format");
			if (new HashSet<>((List<?>)m.get("formats")).size() != ((List<?>)m.get("formats")).size())
				throw iaex("RibbonItem export formats must not repeat.");
		} else if (eq("copy", mode)) {
			if (m.get("buttons") != null || m.get("optional") != null)
				throw iaex("RibbonItem export mode 'copy' takes formats, not buttons or optional.");
			if (! (m.get("formats") instanceof List<?> l) || l.isEmpty())
				throw iaex("RibbonItem export mode 'copy' requires at least one format.");
			checkAll(m.get("formats"), COPY_FORMATS, "copy format");
			if (new HashSet<>(l).size() != l.size())
				throw iaex("RibbonItem copy formats must not repeat.");
		} else {
			if (m.get("formats") != null)
				throw iaex("RibbonItem export mode 'buttons' takes buttons, not formats.");
			if (m.get("buttons") == null && m.get("optional") == null)
				throw iaex("RibbonItem export requires at least one button.");
			checkAll(m.get("buttons"), EXPORT_BUTTONS, "export button");
			checkAll(m.get("optional"), EXPORT_OPTIONAL, "optional export button");
		}
	}

	private static void checkVisibleWhen(Object v, String type, Object id) {
		var ok = v instanceof List<?> l && l.stream().allMatch(r -> r instanceof Map<?,?> rm
			&& rm.get("field") instanceof String f && ! f.isBlank()
			&& rm.get("op") instanceof String op && VisibilityRule.KNOWN_OPS.contains(op));
		if (! ok)
			throw iaex("RibbonItem %s%s visibleWhen must be a list of {field, op[, value]} rules with a known op.", type, id == null ? "" : " '" + id + "'");
	}

	private static void checkAll(Object v, List<String> allowed, String what) {
		if (v == null)
			return;
		if (! (v instanceof List<?> l))
			throw iaex("RibbonItem %s list must be a list.", what);
		for (var b : l)
			checkOneOf(String.valueOf(b), allowed, what);
	}

	private static void checkScope(Map<?,?> m, Object id, boolean topLevel) {
		var column = m.get("column");
		var param = m.get("param");
		if (column != null && param != null)
			throw iaex("RibbonItem option '%s' sets both column '%s' and param '%s'.", id, column, param);
		if (topLevel && column == null && param == null)
			throw iaex("RibbonItem option '%s' sets neither column nor param.", id);
		if (topLevel && m.get("value") == null)
			throw iaex("RibbonItem option '%s' requires a value.", id);
	}

	private static void checkDefault(Map<?,?> m, String type, Object id) {
		var d = m.get("default");
		if ("optionGroup".equals(type)) {
			var ok = d instanceof String && m.get("options") instanceof List<?> l
				&& l.stream().anyMatch(o -> o instanceof Map<?,?> mm && d.equals(mm.get("id")));
			if (! ok)
				throw iaex("RibbonItem optionGroup '%s' default '%s' is not one of its options.", id, d);
		} else if ("option".equals(type) && ! Boolean.TRUE.equals(d)) {
			throw iaex("RibbonItem option '%s' default '%s' must be on; use defaultOn().", id, d);
		}
	}

	private static Set<String> union(Set<String> base, String...more) {
		var s = new LinkedHashSet<>(base);
		s.addAll(Arrays.asList(more));
		return Set.copyOf(s);
	}

	private static void checkOneOf(String v, List<String> allowed, String what) {
		if (! allowed.contains(v))
			throw iaex("RibbonItem %s '%s' is not one of '%s'.", what, v, String.join(", ", allowed));
	}
}
