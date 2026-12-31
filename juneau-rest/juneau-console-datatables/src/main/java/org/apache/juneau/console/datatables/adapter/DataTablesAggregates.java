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
package org.apache.juneau.console.datatables.adapter;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.math.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;

/**
 * Computes the footer totals a DataTables request asks for, over the whole filtered set.
 *
 * <p>
 * A table that declares footer totals sends {@code "juneau":{"aggregates":[{"column":"total","fn":"sum"}]}} with a
 * data request.  This helper reads that key, builds the filter exactly as {@link DataTablesQuery#toBeanQuery} does
 * (it ignores paging and ordering), reads the filtered rows in one pass, and attaches the totals to the response:
 *
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>results</jv> = DataTablesQuery.<jsm>run</jsm>(<jv>request</jv>, <jv>session</jv>);
 * 	<jsf>AGGREGATES</jsf>.attach(<jv>request</jv>, <jv>session</jv>, <jv>results</jv>, <jv>principalName</jv>);
 * </p>
 *
 * <p>
 * The request is a no-op without the key.  Only the (column, function) pairs the author declared with
 * {@link Builder#allow(String, String)} are honored; any other pair is rejected as an unknown column.
 *
 * <h2 class='topic'>Rules</h2>
 * <ul>
 * 	<li>Null and blank values are ignored by every function; <js>"count"</js> counts the remaining values.
 * 	<li>A sum, average, minimum or maximum over no values is <jk>null</jk>, never zero.
 * 	<li>Numeric functions add as {@link BigDecimal}, so a total has no floating-point drift.
 * 	<li>A value that cannot be read as a number is skipped and counted in {@code aggregatesMeta.skipped}.
 * 	<li>The scan stops at {@link Builder#maxRows(int)}; {@code aggregatesMeta.truncated} is then <jk>true</jk>.
 * 	<li>Results are cached per principal, scope and filter for {@link Builder#cacheTtl(Duration)} (5 seconds by
 * 		default) so a polling table does not rescan.  A call with neither a principal nor a scope is never cached,
 * 		because nothing then says which rows the session holds.
 * 	<li>The scan runs on the caller's session, inside {@link Builder#tenantGuard(UnaryOperator)}, so a total never
 * 		includes a row the table would not show.
 * </ul>
 *
 * <p>
 * An author with an indexed store replaces the scan with {@link Builder#provider(Function)}.
 */
@SuppressWarnings({
	"java:S1168", // A null 'functions' map means no column was asked for under more than one function; callers test for null.
	"java:S1192", // Duplicated literals are wire keys; constants would obscure the request and response shapes.
	"java:S3776" // Request parsing and accumulation chain independent guards; splitting them adds no clarity.
})
public final class DataTablesAggregates {

	/** The functions a footer total may use, as wire tokens. */
	public static final Set<String> FUNCTIONS = Set.of("sum", "avg", "min", "max", "count");

	/** The default scan cap. */
	public static final int DEFAULT_MAX_ROWS = 100_000;

	/** The default limit on distinct groups in one request. */
	public static final int DEFAULT_MAX_GROUPS = 500;

	private static final int PAGE_SIZE = 1000;
	private static final int MAX_GROUP_ROWS = 500;
	private static final int CACHE_LIMIT = 256;

	/** One requested total. */
	public record Spec(String column, String fn) {}

	/**
	 * The totals for one request.
	 *
	 * @param values Total per column; <jk>null</jk> when a column had no countable values.
	 * @param rows The rows read.
	 * @param truncated Whether the scan stopped at the cap.
	 * @param skipped Per column, the count of non-null values that could not be read as numbers.
	 * @param functions Per column, every requested total by function name; only columns asked for under more than one
	 * 	function appear.  <jk>null</jk> when no column was.  {@code values} keeps the first function's total for each column.
	 */
	public record Result(Map<String,Object> values, long rows, boolean truncated, Map<String,Long> skipped, Map<String,Map<String,Object>> functions) {

		/** Keeps read-only copies, so a cached result is never changed through a response that carries it. */
		public Result {
			values = u(cp(values));
			skipped = u(cp(skipped));
			functions = copyFunctions(functions);
		}

		private static Map<String,Map<String,Object>> copyFunctions(Map<String,Map<String,Object>> in) {
			if (ie(in))
				return null;
			var out = new LinkedHashMap<String,Map<String,Object>>();
			in.forEach((k, v) -> out.put(k, u(cp(v))));
			return u(out);
		}

		/**
		 * A result for a table that asks for one total per column.
		 *
		 * @param values Total per column.
		 * @param rows The rows read.
		 * @param truncated Whether the scan stopped at the cap.
		 * @param skipped Per column, the count of unreadable values.
		 */
		public Result(Map<String,Object> values, long rows, boolean truncated, Map<String,Long> skipped) {
			this(values, rows, truncated, skipped, null);
		}
	}

	/**
	 * The per-group counts and totals for one request, from a custom store.
	 *
	 * @param groups The groups, each {@code {key:[...], count:n, aggregates:{...}}} and optionally {@code functions}.
	 * @param rows The rows read.
	 * @param truncated Whether the grouping stopped before every matching row was read.
	 * @param overflow Whether there were more groups than allowed; no groups are then sent.
	 */
	public record GroupResult(List<Map<String,Object>> groups, long rows, boolean truncated, boolean overflow) {}

	/** Every function's total per column, for the columns asked for under more than one function; null when none. */
	private static Map<String,Map<String,Object>> multi(Map<Spec,Acc> accs) {
		var all = new LinkedHashMap<String,Map<String,Object>>();
		accs.forEach((s, a) -> all.computeIfAbsent(s.column(), k -> new LinkedHashMap<>()).put(s.fn(), a.result()));
		all.values().removeIf(m -> m.size() < 2);
		return all.isEmpty() ? null : all;
	}

	/** Builds a {@link DataTablesAggregates}. */
	public static final class Builder {

		private final Map<String,Set<String>> allowed = new LinkedHashMap<>();
		private final Map<String,String> types = new LinkedHashMap<>();
		private final Set<String> groupable = new LinkedHashSet<>();
		private int maxGroups = DEFAULT_MAX_GROUPS;
		private String rowIdField;
		private int maxRows = DEFAULT_MAX_ROWS;
		private Duration cacheTtl = Duration.ofSeconds(5);
		private UnaryOperator<BeanQuery.Builder> tenantGuard = q -> q;
		private Function<DataTablesRequest,Result> provider;
		private Function<DataTablesRequest,GroupResult> groupProvider;

		Builder() { /* Created through create(). */ }

		/**
		 * Allows one total.
		 *
		 * @param column The column (bean property) name.
		 * @param fn The function: <js>"sum"</js>, <js>"avg"</js>, <js>"min"</js>, <js>"max"</js> or <js>"count"</js>.
		 * @return This object.
		 */
		public Builder allow(String column, String fn) {
			if (! FUNCTIONS.contains(fn))
				throw iaex("Unknown aggregate function '%s'.", fn);
			allowed.computeIfAbsent(reqnn("column", column), k -> new LinkedHashSet<>()).add(fn);
			return this;
		}

		/**
		 * Allows one total and says how the column's values are read for <js>"min"</js> and <js>"max"</js>.
		 *
		 * @param column The column (bean property) name.
		 * @param fn The function.
		 * @param type <js>"numeric"</js>, <js>"timestamp"</js> or <js>"version"</js>; any other value, or <jk>null</jk>, reads
		 * 	numbers and times as they are and text as a dotted version.
		 * @return This object.
		 */
		public Builder allow(String column, String fn, String type) {
			allow(column, fn);
			if (type != null)
				types.put(column, type);
			return this;
		}

		/**
		 * Allows grouping by columns.
		 *
		 * @param columns The column (bean property) names.
		 * @return This object.
		 */
		public Builder groupable(String...columns) {
			for (var c : columns)
				groupable.add(reqnn("column", c));
			return this;
		}

		/**
		 * Sets the most distinct groups one request may produce.
		 *
		 * @param value The limit, 1 or more.  Default {@value #DEFAULT_MAX_GROUPS}.
		 * @return This object.
		 */
		public Builder maxGroups(int value) {
			if (value < 1)
				throw iaex("maxGroups must be positive.");
			maxGroups = value;
			return this;
		}

		/**
		 * Sets the row-id property used to keep the scan order stable.
		 *
		 * @param value The property name.  Can be <jk>null</jk> to read in the store's own order.
		 * @return This object.
		 */
		public Builder rowIdField(String value) {
			rowIdField = value;
			return this;
		}

		/**
		 * Sets the most rows one scan reads.
		 *
		 * @param value The cap, 1 or more.  Default {@value #DEFAULT_MAX_ROWS}.
		 * @return This object.
		 */
		public Builder maxRows(int value) {
			if (value < 1)
				throw iaex("maxRows must be positive.");
			maxRows = value;
			return this;
		}

		/**
		 * Sets how long a result is reused.
		 *
		 * @param value The time to live.  {@link Duration#ZERO} turns the cache off.  Default 5 seconds.
		 * @return This object.
		 */
		public Builder cacheTtl(Duration value) {
			cacheTtl = reqnn("cacheTtl", value);
			return this;
		}

		/**
		 * Narrows every scan to the rows the caller may see, the same way the page query is narrowed.
		 *
		 * @param guard The narrowing function.  Can be <jk>null</jk> for none.
		 * @return This object.
		 */
		public Builder tenantGuard(UnaryOperator<BeanQuery.Builder> guard) {
			tenantGuard = guard == null ? q -> q : guard;
			return this;
		}

		/**
		 * Replaces the scan, for example with an SQL aggregate query.
		 *
		 * <p>
		 * The function receives the full request and returns the totals; the cap and the tenant guard are then the
		 * provider's to apply.
		 *
		 * @param value The provider.  Can be <jk>null</jk> to scan.
		 * @return This object.
		 */
		public Builder provider(Function<DataTablesRequest,Result> value) {
			provider = value;
			return this;
		}

		/**
		 * Replaces the grouping scan, so group totals come from the same store as {@link #provider(Function)}.
		 *
		 * <p>
		 * The request's {@code by} columns and totals are checked against {@link #groupable(String...)} and
		 * {@link #allow(String, String)} before the function is called.  The function receives the full request and applies
		 * the cap and the caller's tenancy itself, under the same rules as the footer provider, so a group total and the
		 * footer total agree.  A table whose footer comes from a provider should set this too.
		 *
		 * @param value The provider.  Can be <jk>null</jk> to scan.
		 * @return This object.
		 */
		public Builder groupProvider(Function<DataTablesRequest,GroupResult> value) {
			groupProvider = value;
			return this;
		}

		/** @return A new helper. */
		public DataTablesAggregates build() {
			return new DataTablesAggregates(this);
		}
	}

	private record Cached(long expires, Result result) {}

	/** @return A new builder. */
	public static Builder create() {
		return new Builder();
	}

	private final Map<String,Set<String>> allowed;
	private final Map<String,String> types;
	private final Set<String> groupable;
	private final int maxGroups;
	private final String rowIdField;
	private final int maxRows;
	private final Duration cacheTtl;
	private final UnaryOperator<BeanQuery.Builder> tenantGuard;
	private final Function<DataTablesRequest,Result> provider;
	private final Function<DataTablesRequest,GroupResult> groupProvider;
	private final Map<String,Cached> cache = new ConcurrentHashMap<>();

	private DataTablesAggregates(Builder b) {
		var frozen = new HashMap<String,Set<String>>();
		b.allowed.forEach((k, v) -> frozen.put(k, Set.copyOf(v)));   // the builder's own sets stay private to it
		allowed = Map.copyOf(frozen);
		types = Map.copyOf(b.types);
		groupable = Set.copyOf(b.groupable);
		maxGroups = b.maxGroups;
		rowIdField = b.rowIdField;
		maxRows = b.maxRows;
		cacheTtl = b.cacheTtl;
		tenantGuard = b.tenantGuard;
		provider = b.provider;
		groupProvider = b.groupProvider;
	}

	/**
	 * The totals a request asks for.
	 *
	 * @param request The request.
	 * @return The requested totals in request order, or an empty list when the request carries none.
	 * @throws BeanQuerySyntaxException If a total names a column or function that was not allowed.
	 */
	public List<Spec> requested(DataTablesRequest request) {
		var extra = request.getExtra().get("juneau");
		if (! (extra instanceof Map<?,?> m) || ! (m.get("aggregates") instanceof List<?> list))
			return List.of();
		var out = new ArrayList<Spec>();
		for (var o : list) {
			if (! (o instanceof Map<?,?> e))
				throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "Aggregate entry is malformed.");
			var column = String.valueOf(e.get("column"));
			var fn = String.valueOf(e.get("fn"));
			if (! allowed.getOrDefault(column, Set.of()).contains(fn))
				throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "Column '%s' has no '%s' total.", column, fn);
			out.add(new Spec(column, fn));
		}
		return out;
	}

	/**
	 * Computes the totals the request asks for and sets them on the results.
	 *
	 * <p>
	 * The result is cached only when a principal is given.  Use {@link #attach(DataTablesRequest, BeanQuerySession, DataTablesResults, String, String)}
	 * when the session is pre-filtered by anything outside the request.
	 *
	 * @param request The data request.
	 * @param session The session the page query ran on.
	 * @param results The page results; gain {@code aggregates} and {@code aggregatesMeta}.
	 * @param principal The caller's name, part of the cache key.  Can be <jk>null</jk>, which turns the cache off for the call.
	 * @return The same results.
	 * @throws BeanQuerySyntaxException If the request names a column or function that was not allowed.
	 */
	public <T> DataTablesResults<T> attach(DataTablesRequest request, BeanQuerySession<T> session, DataTablesResults<T> results, String principal) {
		return attach(request, session, results, principal, null);
	}

	/**
	 * Computes the totals the request asks for and sets them on the results.
	 *
	 * <p>
	 * The scope names whatever narrows the session's rows outside the request (for example the URL parameters a page
	 * pre-filters by); two calls with different scopes never share a cached result.
	 *
	 * @param request The data request.
	 * @param session The session the page query ran on.
	 * @param results The page results; gain {@code aggregates} and {@code aggregatesMeta}.
	 * @param principal The caller's name, part of the cache key.  Can be <jk>null</jk>.
	 * @param scope A token for the rows the session holds.  Can be <jk>null</jk>.  When both the principal and the scope
	 * 	are <jk>null</jk> the cache is off for the call.
	 * @return The same results.
	 * @throws BeanQuerySyntaxException If the request names a column or function that was not allowed.
	 */
	public <T> DataTablesResults<T> attach(DataTablesRequest request, BeanQuerySession<T> session, DataTablesResults<T> results, String principal, String scope) {
		var specs = requested(request);
		if (specs.isEmpty())
			return results;
		var r = compute(request, session, specs, principal, scope);
		var meta = new LinkedHashMap<String,Object>();
		meta.put("rows", r.rows());
		meta.put("truncated", r.truncated());
		meta.put("skipped", r.skipped());
		if (r.functions() != null)
			meta.put("functions", r.functions());
		return results.setAggregates(r.values()).setAggregatesMeta(meta);
	}

	/**
	 * Computes the per-group counts and totals a grouped table asks for and sets them on the results.
	 *
	 * <p>
	 * The request carries {@code "juneau":{"groups":{"by":["status"],"aggregates":[{"column":"total","fn":"sum"}]}}}.
	 * Only columns allowed with {@link Builder#groupable(String...)} (at most two) and totals allowed with
	 * {@link Builder#allow(String, String)} are honored.  The filter is the request's own, as for {@link #attach}; the scan
	 * stops at {@link Builder#maxRows(int)}.  When the filtered rows fall into more than {@link Builder#maxGroups(int)}
	 * distinct groups, no groups are returned and {@code groupsMeta.overflow} is <jk>true</jk>.
	 *
	 * @param request The data request.
	 * @param session The session the page query ran on.
	 * @param results The page results; gain {@code groups} and {@code groupsMeta}.
	 * @return The same results.
	 * @throws BeanQuerySyntaxException If the request names a column that is not groupable or a total that was not allowed.
	 */
	public <T> DataTablesResults<T> attachGroups(DataTablesRequest request, BeanQuerySession<T> session, DataTablesResults<T> results) {
		var extra = request.getExtra().get("juneau");
		if (! (extra instanceof Map<?,?> m) || ! (m.get("groups") instanceof Map<?,?> g))
			return results;
		var by = new ArrayList<String>();
		if (g.get("by") instanceof List<?> l)
			for (var o : l)
				by.add(String.valueOf(o));
		if (by.isEmpty() || by.size() > 2)
			throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "A request groups by one or two columns.");
		for (var c : by)
			if (! groupable.contains(c))
				throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "Column '%s' is not groupable.", c);
		var specs = specs(g.get("aggregates"));
		if (groupProvider != null)
			return attachProvided(request, results);
		var rowsReq = g.get("rows") instanceof Map<?,?> rm ? rm : null;
		var rowLimit = 0;
		var rowOffset = 0;
		if (rowsReq != null) {
			rowLimit = intArg(rowsReq.get("limit"), "rows.limit", MAX_GROUP_ROWS);
			rowOffset = intArg(rowsReq.get("offset"), "rows.offset", Integer.MAX_VALUE);
		}
		var spec = GroupBy.by(by.toArray(String[]::new))
			.maxGroups(maxGroups)
			.maxRows(maxRows)
			.reduce(() -> new Group(specs, types), Group::add);
		if (rowsReq != null)
			spec = spec.rows(rowLimit).rowsOffset(rowOffset);
		if (g.get("complete") instanceof Map<?,?> cm)
			for (var e : cm.entrySet()) {
				int idx;
				try {
					idx = Integer.parseInt(String.valueOf(e.getKey()));
				} catch (NumberFormatException x) {
					throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "A complete key '%s' is not a column index.", e.getKey());
				}
				if (idx < 0 || idx >= by.size() || ! (e.getValue() instanceof List<?> vals))
					throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "A complete key '%s' does not name a grouped column.", e.getKey());
				spec = spec.complete(idx, vals);
			}
		var query = DataTablesQuery.toBeanQuery(request, session.getContext());
		if (rowsReq == null) {
			query.setSort(rowIdField);
		} else {
			// Member rows follow the request's own order; the row id breaks ties so the offset paging is stable.
			var sort = query.getSort();
			if (sort == null || sort.isBlank())
				query.setSort(rowIdField);
			else if (sortsOn(sort, rowIdField))
				query.setSort(sort);
			else
				query.setSort(sort + "," + rowIdField);
		}
		var builder = tenantGuard.apply(query.copy());
		builder.counts(CountRequest.NONE);
		if (rowsReq == null) {
			var names = new LinkedHashSet<>(by);
			for (var s : specs)
				names.add(s.column());
			builder.view(names.toArray(String[]::new));
		}
		var grouped = session.group(builder.position(0).build(), spec);
		var meta = new LinkedHashMap<String,Object>();
		meta.put("rows", grouped.rowsScanned());
		meta.put("truncated", grouped.truncated());
		meta.put("overflow", grouped.overflow());
		// A capped scan sees only some of the rows, so its groups and counts are incomplete; the client must not show them as whole.
		meta.put("partial", grouped.truncated() || grouped.overflow());
		var out = new ArrayList<Map<String,Object>>();
		if (! grouped.overflow())
			for (var gr : grouped.groups()) {
				var key = new ArrayList<String>(gr.key().size());
				for (var k : gr.key())
					key.add(k == null ? null : k.toString());
				var item = new LinkedHashMap<String,Object>();
				item.put("key", key);
				item.put("count", gr.count());
				var acc = gr.reduced();
				item.put("aggregates", acc.values());
				var fns = acc.functions();
				if (fns != null)
					item.put("functions", fns);
				if (rowsReq != null) {
					item.put("rows", gr.rows());
					item.put("rowsTruncated", gr.rowsTruncated());
				}
				out.add(item);
			}
		return results.setGroups(out).setGroupsMeta(meta);
	}

	private static int intArg(Object o, String name, int max) {
		var v = o instanceof Number n ? n.intValue() : -1;
		if (v < 0 || v > max)
			throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "'%s' must be between 0 and %s.", name, max);
		return v;
	}

	private <T> DataTablesResults<T> attachProvided(DataTablesRequest request, DataTablesResults<T> results) {
		var r = groupProvider.apply(request);
		var meta = new LinkedHashMap<String,Object>();
		meta.put("rows", r.rows());
		meta.put("truncated", r.truncated());
		meta.put("overflow", r.overflow());
		meta.put("partial", r.truncated() || r.overflow());
		return results.setGroups(r.overflow() || r.groups() == null ? new ArrayList<>() : new ArrayList<>(r.groups())).setGroupsMeta(meta);
	}

	private List<Spec> specs(Object list) {
		var out = new ArrayList<Spec>();
		if (list instanceof List<?> l)
			for (var o : l) {
				if (! (o instanceof Map<?,?> e))
					throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "Aggregate entry is malformed.");
				var column = String.valueOf(e.get("column"));
				var fn = String.valueOf(e.get("fn"));
				if (! allowed.getOrDefault(column, Set.of()).contains(fn))
					throw new BeanQuerySyntaxException(BeanQuerySyntaxException.Code.UNKNOWN_COLUMN, "Column '%s' has no '%s' total.", column, fn);
				out.add(new Spec(column, fn));
			}
		return out;
	}

	/** The rows and totals of one group. */
	private static final class Group {

		private final Map<Spec,Acc> accs = new LinkedHashMap<>();
		private long rows;

		Group(List<Spec> specs, Map<String,String> types) {
			for (var s : specs)
				accs.put(s, new Acc(s.fn(), types.get(s.column())));
		}

		void add(Map<String,Object> row) {
			rows++;
			for (var e : accs.entrySet())
				e.getValue().add(row.get(e.getKey().column()));
		}

		Map<String,Object> values() {
			var out = new LinkedHashMap<String,Object>();
			for (var e : accs.entrySet())
				out.putIfAbsent(e.getKey().column(), e.getValue().result());
			return out;
		}

		Map<String,Map<String,Object>> functions() {
			return multi(accs);
		}
	}

	private Result compute(DataTablesRequest request, BeanQuerySession<?> session, List<Spec> specs, String principal, String scope) {
		if (provider != null)
			return provider.apply(request);
		var cached = ! cacheTtl.isZero() && (principal != null || scope != null);
		var key = cached ? cacheKey(request, specs, principal, scope) : null;
		var now = System.nanoTime();
		if (cached) {
			var hit = cache.get(key);
			if (hit != null && now - hit.expires() < 0)
				return hit.result();
		}
		var result = scan(request, session, specs);
		if (cached) {
			if (cache.size() >= CACHE_LIMIT)
				cache.entrySet().removeIf(e -> now - e.getValue().expires() >= 0);
			if (cache.size() < CACHE_LIMIT)
				cache.put(key, new Cached(now + cacheTtl.toNanos(), result));
		}
		return result;
	}

	private Result scan(DataTablesRequest request, BeanQuerySession<?> session, List<Spec> specs) {
		var query = DataTablesQuery.toBeanQuery(request, session.getContext());
		// Order is irrelevant to a total; the row-id keeps the offset paging of a custom engine stable.
		query.setSort(rowIdField);
		var builder = tenantGuard.apply(query.copy());
		builder.counts(CountRequest.NONE);
		var names = specs.stream().map(Spec::column).distinct().toArray(String[]::new);
		builder.view(names);
		var built = builder.position(0).build();
		var matched = session.count(built).matched();
		var limit = Math.min(matched, maxRows);
		var accs = new LinkedHashMap<Spec,Acc>();
		for (var s : specs)
			accs.put(s, new Acc(s.fn(), types.get(s.column())));
		var read = session.scanValues(built, PAGE_SIZE, limit, rows -> {
			for (var row : rows)
				for (var e : accs.entrySet())
					e.getValue().add(row.get(e.getKey().column()));
			return true;
		});
		var values = new LinkedHashMap<String,Object>();
		var skipped = new LinkedHashMap<String,Long>();
		for (var e : accs.entrySet()) {
			// A column asked for under two functions reports its first total under the name; each function has its own accumulator.
			values.putIfAbsent(e.getKey().column(), e.getValue().result());
			if (e.getValue().skipped > 0)
				skipped.merge(e.getKey().column(), e.getValue().skipped, Math::max);
		}
		return new Result(values, read, matched > maxRows, skipped, multi(accs));
	}

	/** A length-prefixed key, so no value can read as part of its neighbour; <jk>null</jk> is its own marker. */
	private static String cacheKey(DataTablesRequest request, List<Spec> specs, String principal, String scope) {
		var sb = new StringBuilder();
		keyPart(sb, principal);
		keyPart(sb, scope);
		keyPart(sb, request.getSearch() == null ? null : request.getSearch().getValue());
		if (request.getColumns() != null)
			for (var c : request.getColumns()) {
				keyPart(sb, c.getData());
				keyPart(sb, c.isSearchable() ? "s" : "n");
				keyPart(sb, c.getSearch() == null ? null : c.getSearch().getValue());
			}
		sb.append('#');
		for (var s : specs) {
			keyPart(sb, s.column());
			keyPart(sb, s.fn());
		}
		return sb.toString();
	}

	private static void keyPart(StringBuilder sb, String value) {
		if (value == null)
			sb.append('~');
		else
			sb.append(value.length()).append(':').append(value);
		sb.append(';');
	}

	/** One single-pass accumulator. */
	private static final class Acc {

		private final String fn;
		private final String type;
		private BigDecimal sum = BigDecimal.ZERO;
		private long n;
		private long skipped;
		private Object best;

		Acc(String fn, String type) {
			this.fn = fn;
			this.type = type;
		}

		void add(Object value) {
			if (value == null || (value instanceof CharSequence cs && cs.toString().isBlank()))
				return;
			switch (fn) {
				case "count" -> n++;
				case "sum", "avg" -> {
					var d = decimal(value);
					if (d == null)
						skipped++;
					else {
						sum = sum.add(d);
						n++;
					}
				}
				default -> {
					var v = comparable(value, type);
					if (v == null)
						skipped++;
					else {
						n++;
						if (best == null || order(v, best) * (eq("min", fn) ? 1 : -1) < 0)
							best = v;
					}
				}
			}
		}

		Object result() {
			if (n == 0)
				return eq("count", fn) ? (Object)0L : null;
			return switch (fn) {
				case "count" -> n;
				case "sum" -> sum;
				case "avg" -> sum.divide(BigDecimal.valueOf(n), MathContext.DECIMAL64);
				default -> best instanceof InstantValue t ? t.text() : best;
			};
		}

		private static BigDecimal decimal(Object v) {
			try {
				if (v instanceof BigDecimal b)
					return b;
				if (v instanceof Double || v instanceof Float)
					return BigDecimal.valueOf(((Number)v).doubleValue());
				if (v instanceof Number num)
					return new BigDecimal(num.toString());
				return new BigDecimal(v.toString().strip());
			} catch (NumberFormatException e) {
				return null;
			}
		}

		private static Object comparable(Object v, String type) {
			if (v instanceof Instant i)
				return new InstantValue(i);
			if (v instanceof Date d)
				return new InstantValue(d.toInstant());
			if (v instanceof OffsetDateTime o)
				return new InstantValue(o.toInstant());
			if (v instanceof ZonedDateTime z)
				return new InstantValue(z.toInstant());
			if (v instanceof LocalDateTime l)
				return new InstantValue(l.toInstant(ZoneOffset.UTC));
			if (v instanceof LocalDate d)
				return new InstantValue(d.atStartOfDay(ZoneOffset.UTC).toInstant());
			if (eq("timestamp", type))
				return timestamp(v);
			if (v instanceof Number)
				return decimal(v);
			if (eq("numeric", type))
				return decimal(v);
			return v.toString().strip();
		}

		/** Reads a stored value the way the query engine reads a timestamp search value: offset, local, date only, or epoch milliseconds. */
		private static Object timestamp(Object v) {
			if (v instanceof Number n)
				return new InstantValue(Instant.ofEpochMilli(n.longValue()));
			var text = v.toString().strip();
			// A relative duration such as "-24h" means "now minus a day" in a query but is not a stored time.
			if (text.startsWith("+") || text.startsWith("P") || text.startsWith("p") || (text.startsWith("-") && ! text.isEmpty() && Character.isLetter(text.charAt(text.length() - 1))))
				return null;
			try {
				var parsed = SearchType.TIMESTAMP.parse(text);
				if (parsed instanceof OffsetDateTime o)
					return new InstantValue(o.toInstant());
				if (parsed instanceof LocalDateTime l)
					return new InstantValue(l.toInstant(ZoneOffset.UTC));
				if (parsed instanceof LocalDate d)
					return new InstantValue(d.atStartOfDay(ZoneOffset.UTC).toInstant());
				return null;
			} catch (BeanQuerySyntaxException | DateTimeException e) {
				return null;
			}
		}

		private static int order(Object a, Object b) {
			if (a instanceof BigDecimal x && b instanceof BigDecimal y)
				return x.compareTo(y);
			if (a instanceof InstantValue x && b instanceof InstantValue y)
				return x.instant().compareTo(y.instant());
			return version(a.toString(), b.toString());
		}

		/** Compares dotted versions segment by segment, numerically where both segments are numbers. */
		private static int version(String a, String b) {
			var x = a.split("\\.");
			var y = b.split("\\.");
			for (var i = 0; i < Math.max(x.length, y.length); i++) {
				var p = i < x.length ? x[i] : "0";
				var q = i < y.length ? y[i] : "0";
				var d = segment(p, q);
				if (d != 0)
					return d;
			}
			return 0;
		}

		private static int segment(String p, String q) {
			try {
				return new BigInteger(p).compareTo(new BigInteger(q));
			} catch (NumberFormatException e) {
				return p.compareTo(q);
			}
		}
	}

	/** An instant that prints as ISO text. */
	private record InstantValue(Instant instant) {
		String text() {
			return instant.toString();
		}
	}

	/** Whether the comma-separated sort names the column as one of its keys, ignoring any direction marker. */
	static boolean sortsOn(String sort, String column) {
		for (var token : sort.split(",")) {
			var key = token.strip();
			var colon = key.indexOf(':');
			if (colon >= 0)
				key = key.substring(0, colon).strip();
			if (key.endsWith("-") || key.endsWith("+"))
				key = key.substring(0, key.length() - 1).strip();
			if (eq(key, column))
				return true;
		}
		return false;
	}
}
