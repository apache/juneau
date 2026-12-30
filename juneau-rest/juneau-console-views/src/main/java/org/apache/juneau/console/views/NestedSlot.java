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
import java.net.*;
import java.nio.charset.*;
import java.util.regex.*;

/**
 * Serializes a {@link TableSpec} into the nested-table slot a tabbed {@link RowDetail} carries.
 *
 * <p>
 * The slot holds the table shell ({@code view}), the sidecar metadata the client builds the nested table from
 * ({@code meta}) and, when declared, the nested table's selection and row detail.  A nested table sits at depth two;
 * a table that itself declares a nested-table tab would sit at depth three and is rejected.
 */
@SuppressWarnings({
	"java:S1192" // Map keys read more clearly inline than as constants.
})
final class NestedSlot {

	/** The deepest table nesting: the page table is depth one, a table inside its row detail is depth two. */
	static final int MAX_NESTED_DEPTH = 2;

	private NestedSlot() {}

	/**
	 * Builds the nested slot.
	 *
	 * @param view The nested table.  Must declare a rows data URL and at least one column.
	 * @param scopeParam The query parameter carrying the parent row id.
	 * @return The slot map, in fixed key order.
	 * @throws IllegalArgumentException If the table is unusable or would exceed {@link #MAX_NESTED_DEPTH}.
	 */
	@SuppressWarnings({
		"java:S3776" // Branching is inherent to of(), which validates and reshapes the nested table body.
	})
	static Map<String,Object> of(TableSpec view, String scopeParam) {
		if (view == null)
			throw iaex("A nested table is required.");
		var body = view.toCardBody();
		if (ib((String)body.get("dataUrl")))
			throw iaex("Nested table '%s' needs a rows data URL.", view.id());
		view.validate();
		var detail = body.get("detail");
		if (detail instanceof Map<?,?> dm && dm.get("tabs") instanceof List<?> tl)
			for (var t : tl)
				if (t instanceof Map<?,?> tm && "table".equals(tm.get("kind")))
					throw iaex("Nested table '%s' declares a nested-table tab; tables nest at most %s deep (MAX_NESTED_DEPTH).",
						view.id(), MAX_NESTED_DEPTH);

		var cols = new ArrayList<Map<String,Object>>();
		for (var c : (List<?>)body.get("columns")) {
			var cm = new LinkedHashMap<String,Object>();
			for (var e : ((Map<?,?>)c).entrySet()) {
				var k = (String)e.getKey();
				var renamed = k;
				if ("key".equals(k))
					renamed = "data";
				else if ("label".equals(k))
					renamed = "title";
				cm.put(renamed, e.getValue());
			}
			cols.add(cm);
		}

		var shell = new LinkedHashMap<String,Object>();
		shell.put("id", view.id());
		shell.put("columns", cols);

		var meta = new LinkedHashMap<String,Object>();
		meta.put("contractVersion", ViewsMixin.CONTRACT_VERSION);
		meta.put("id", view.id());
		for (var e : body.entrySet()) {
			var k = e.getKey();
			if (! NOT_META.contains(k) && ! "columns".equals(k))
				meta.put(k, e.getValue());
		}
		meta.put("columns", cols);

		var n = new LinkedHashMap<String,Object>();
		n.put("contractVersion", "2");
		n.put("parentScopeParam", scopeParam);
		n.put("view", shell);
		n.put("meta", meta);
		if (body.get("selection") != null)
			n.put("selection", body.get("selection"));
		if (detail != null)
			n.put("detail", detail);
		return n;
	}

	/** The page-level keys a related tab's nested copy never carries: they belong to the table the copy was made from. */
	private static final Set<String> RELATED_DROPPED_META = Set.of("ribbon", "primary", "cache", "exportUrl", "exportAsyncAbove", "exportMaxRows",
		"exportFilename", "urlState", "filterPresets", "defaultFilter", "savedFiltersInRibbon", "cleanAddress", "columnSearchHelpUrl", "copyLink",
		"pausePollingWhileEditing");

	/**
	 * Builds the nested slot of a related-records tab: the table is copied under a derived id and loses everything
	 * that belongs to the page table it came from.
	 *
	 * <p>
	 * The copy drops the selection, the bulk bar, the row detail, the ribbon, the saved filters, the url state, the
	 * export and the row cache, so none of them reach the page that hosts the tab.  It keeps the columns, the row
	 * actions and the footer.  A cached table becomes a server-mode table, since a nested table is always scoped on
	 * the server.
	 *
	 * @param view The child table.
	 * @param foreignKey The query parameter carrying the parent row id.
	 * @param viewId The id of the copy.  Must differ from the child table's own id.
	 * @param limit The most rows to show on a page, or <c>0</c> for the default page size.
	 * @param params Fixed query parameters added to the rows URL of the copy.  May be empty.
	 * @return The slot map, in fixed key order.
	 * @throws IllegalArgumentException If the table is unusable, or the id is not a fresh valid id.
	 */
	@SuppressWarnings({
		"java:S3776" // Branching is inherent to ofRelated(), which validates and reshapes the copied table.
	})
	static Map<String,Object> ofRelated(TableSpec view, String foreignKey, String viewId, int limit, Map<String,String> params) {
		if (view != null && eq(viewId, view.id()))
			throw iaex("A related copy of table '%s' needs its own view id.", viewId);
		if (viewId == null || ! VIEW_ID.matcher(viewId).matches())
			throw iaex("Related view id '%s' must match %s.", viewId, VIEW_ID.pattern());
		var n = new LinkedHashMap<>(of(view, foreignKey));
		n.remove("selection");
		n.remove("detail");
		var shell = new LinkedHashMap<String,Object>();
		for (var e : ((Map<?,?>)n.get("view")).entrySet())
			shell.put((String)e.getKey(), e.getValue());
		shell.put("id", viewId);
		n.put("view", shell);
		var meta = new LinkedHashMap<String,Object>();
		for (var e : ((Map<?,?>)n.get("meta")).entrySet()) {
			var k = (String)e.getKey();
			if (! RELATED_DROPPED_META.contains(k))
				meta.put(k, e.getValue());
		}
		meta.put("id", viewId);
		if (eq("cached", meta.get("dataMode")))
			meta.put("dataMode", "server");
		if (limit > 0)
			meta.put("pageLength", limit);
		if (! params.isEmpty() && meta.get("dataUrl") instanceof String url) {
			var sb = new StringBuilder(url);
			var sep = url.contains("?") ? '&' : '?';
			for (var e : params.entrySet()) {
				sb.append(sep).append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
				sep = '&';
			}
			meta.put("dataUrl", sb.toString());
		}
		n.put("meta", meta);
		return n;
	}

	private static final Pattern VIEW_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");

	private static final Set<String> NOT_META = Set.of("selection", "detail", "bulk", "model", "quickStats", "columnConfig",
		"pollIntervalMs");
}
