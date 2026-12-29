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

import org.apache.juneau.console.widgets.*;

/**
 * The definition of an activity timeline: where its entries come from, how each kind looks, and which composer
 * actions a reader may use to add one.
 *
 * <p>
 * A timeline is a newest-first feed grouped by day.  The browser fetches {@link TimelinePage} documents from
 * {@link #endpoint} with the query parameters {@code limit}, {@code before} (the time of the oldest entry already
 * shown) and a repeatable {@code kind}.  Use it as a detail tab with {@link DetailTab#timeline(String, TimelineDef)},
 * or as a page card.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	TimelineDef <jv>def</jv> = TimelineDef.<jsm>of</jsm>(<js>"/console/deals/{id}/activities/timeline"</js>)
 * 		.kind(<js>"NOTE"</js>, <js>"note"</js>)
 * 		.kind(<js>"CALL"</js>, <js>"phone"</js>, StatusTone.<jsf>INFO</jsf>)
 * 		.compactKinds(<js>"CHANGE"</js>)
 * 		.filterChips(<jk>true</jk>)
 * 		.pageSize(25);
 * </p>
 *
 * <p>
 * A {@link #compose(RowAction...) composer} action opens its {@link RowAction#form form} in a dialog and submits it to
 * its {@link RowAction#endpoint endpoint}; an {@code {id}} in either is replaced by the parent row id.  An action
 * that returns a {@link TimelineEntry} as its result row is prepended to the feed.  Omit the composer to make the
 * feed read-only.
 */
@SuppressWarnings({
	"java:S1845", // Fluent-builder setters intentionally mirror field names (Juneau DSL convention).
	"java:S3776" // Branching is inherent to validate() and toMap(), which check and reshape every part of the definition.
})
public class TimelineDef {

	/** The default page size. */
	public static final int DEFAULT_PAGE_SIZE = 25;

	/** The largest page size. */
	public static final int MAX_PAGE_SIZE = 100;

	private static final Pattern KIND = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,31}");
	private static final Pattern ICON = Pattern.compile("[a-z][a-z0-9_-]{0,31}");

	/** How one entry kind looks: its icon and tone. */
	public static class KindStyle {

		/** The icon name from the shared icon registry.  Can be <jk>null</jk>. */
		public String icon;

		/** The tone.  Can be <jk>null</jk> for the neutral look. */
		public StatusTone tone;
	}

	/** The same-origin feed URL; may contain {@code {id}}. */
	public String endpoint;

	/** The kind styles, in declaration order (the order of the filter chips). */
	public final Map<String,KindStyle> kinds = new LinkedHashMap<>();

	/** The chip texts by kind. */
	public final Map<String,String> labels = new LinkedHashMap<>();

	/** The kinds drawn as one-line rows. */
	public final Set<String> compact = new LinkedHashSet<>();

	/** Whether the kind filter chips are shown. */
	public boolean filterChips;

	/** The page size, or 0 for {@link #DEFAULT_PAGE_SIZE}. */
	public int pageSize;

	/** The empty-state text, or <jk>null</jk> for the built-in one. */
	public String emptyText;

	/** The composer actions. */
	public final List<RowAction> composer = new ArrayList<>();

	/**
	 * Starts a definition.
	 *
	 * @param endpoint The same-origin feed URL; may contain {@code {id}} for the parent row id.  Must not be blank.
	 * @return A new definition.
	 * @throws IllegalArgumentException If the endpoint is blank.
	 */
	public static TimelineDef of(String endpoint) {
		if (ib(endpoint))
			throw iaex("TimelineDef endpoint must not be blank.");
		var d = new TimelineDef();
		d.endpoint = endpoint;
		return d;
	}

	/**
	 * Declares a kind with an icon and no tone.
	 *
	 * @param kind The kind token (the value of {@link TimelineEntry#kind}).  Must not be blank.
	 * @param icon The icon name.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineDef kind(String kind, String icon) {
		return kind(kind, icon, null);
	}

	/**
	 * Declares a kind with an icon and a tone.
	 *
	 * @param kind The kind token (the value of {@link TimelineEntry#kind}).  Must not be blank.
	 * @param icon The icon name.  Can be <jk>null</jk>.
	 * @param tone The tone.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineDef kind(String kind, String icon, StatusTone tone) {
		var s = new KindStyle();
		s.icon = icon;
		s.tone = tone;
		kinds.put(kind, s);
		return this;
	}

	/**
	 * Sets the filter-chip text of a declared kind (default: the kind token).
	 *
	 * @param kind The kind token; it must also be declared with {@link #kind(String, String)}.
	 * @param label The chip text.  Can be <jk>null</jk>.
	 * @return This object.
	 */
	public TimelineDef kindLabel(String kind, String label) {
		labels.put(kind, label);
		return this;
	}

	/**
	 * Draws the specified kinds as one-line rows with no body.
	 *
	 * @param values The kind tokens; each must also be declared with {@link #kind(String, String)}.
	 * @return This object.
	 */
	public TimelineDef compactKinds(String...values) {
		compact.addAll(Arrays.asList(values));
		return this;
	}

	/**
	 * Shows or hides the kind filter chips (default <jk>false</jk>).
	 *
	 * @param value Whether to show the chips.
	 * @return This object.
	 */
	public TimelineDef filterChips(boolean value) {
		filterChips = value;
		return this;
	}

	/**
	 * Sets the page size.
	 *
	 * @param value A value from 1 to {@link #MAX_PAGE_SIZE}.
	 * @return This object.
	 */
	public TimelineDef pageSize(int value) {
		pageSize = value;
		return this;
	}

	/**
	 * Sets the empty-state text.
	 *
	 * @param value The text.  Can be <jk>null</jk> for the built-in one.
	 * @return This object.
	 */
	public TimelineDef emptyText(String value) {
		emptyText = value;
		return this;
	}

	/**
	 * Adds composer actions: buttons above the feed that open a form and create an entry.
	 *
	 * @param actions The actions.  Each needs an id, a label, an endpoint and a {@link RowAction#form form}.
	 * @return This object.
	 */
	public TimelineDef compose(RowAction...actions) {
		composer.addAll(Arrays.asList(actions));
		return this;
	}

	/**
	 * Checks the definition.
	 *
	 * @throws IllegalArgumentException If a value is out of range or a reference does not resolve.
	 */
	public void validate() {
		if (! RegionDef.isSafeDetailEndpoint(endpoint))
			throw iaex("TimelineDef endpoint '%s' is not a same-origin path.", endpoint);
		if (pageSize != 0 && (pageSize < 1 || pageSize > MAX_PAGE_SIZE))
			throw iaex("TimelineDef pageSize must be 1 to %s, was %s.", MAX_PAGE_SIZE, pageSize);
		for (var e : kinds.entrySet()) {
			if (! KIND.matcher(e.getKey()).matches())
				throw iaex("TimelineDef kind '%s' must match %s.", e.getKey(), KIND.pattern());
			var icon = e.getValue().icon;
			if (icon != null && ! ICON.matcher(icon).matches())
				throw iaex("TimelineDef kind '%s' icon '%s' must match %s.", e.getKey(), icon, ICON.pattern());
		}
		for (var k : labels.keySet())
			if (! kinds.containsKey(k))
				throw iaex("TimelineDef label kind '%s' is not declared.", k);
		for (var k : compact)
			if (! kinds.containsKey(k))
				throw iaex("TimelineDef compact kind '%s' is not declared.", k);
		var ids = new HashSet<String>();
		for (var a : composer) {
			if (a == null || ib(a.id) || ib(a.label) || ib(a.endpoint) || ib(a.form))
				throw iaex("TimelineDef composer actions need an id, a label, an endpoint and a form.");
			if (! ids.add(a.id))
				throw iaex("TimelineDef composer action id '%s' is repeated.", a.id);
			if (! RegionDef.isSafeDetailEndpoint(a.endpoint) || ! RegionDef.isSafeDetailEndpoint(a.form))
				throw iaex("TimelineDef composer action '%s' endpoint and form must be same-origin paths.", a.id);
		}
	}

	/**
	 * Serializes this definition to its wire shape.
	 *
	 * @return The map.
	 * @throws IllegalArgumentException If the definition is invalid.
	 */
	public Map<String,Object> toMap() {
		validate();
		var m = new LinkedHashMap<String,Object>();
		m.put("endpoint", endpoint);
		m.put("pageSize", pageSize == 0 ? DEFAULT_PAGE_SIZE : pageSize);
		m.put("filterChips", filterChips);
		var ks = new ArrayList<Map<String,Object>>();
		for (var e : kinds.entrySet()) {
			var km = new LinkedHashMap<String,Object>();
			km.put("id", e.getKey());
			if (e.getValue().icon != null)
				km.put("icon", e.getValue().icon);
			if (e.getValue().tone != null)
				km.put("tone", e.getValue().tone.wire());
			if (labels.get(e.getKey()) != null)
				km.put("label", labels.get(e.getKey()));
			if (compact.contains(e.getKey()))
				km.put("compact", true);
			ks.add(km);
		}
		m.put("kinds", ks);
		if (emptyText != null)
			m.put("emptyText", emptyText);
		if (! composer.isEmpty()) {
			var cs = new ArrayList<Map<String,Object>>();
			for (var a : composer) {
				var am = new LinkedHashMap<String,Object>();
				am.put("id", a.id);
				am.put("label", a.label);
				if (a.icon != null)
					am.put("icon", a.icon);
				am.put("endpoint", a.endpoint);
				am.put("method", a.method == null ? "POST" : a.method);
				am.put("form", a.form);
				cs.add(am);
			}
			m.put("compose", cs);
		}
		return m;
	}
}
