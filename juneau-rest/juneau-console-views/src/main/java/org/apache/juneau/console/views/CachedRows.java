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

import java.io.*;
import java.nio.charset.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

import javax.crypto.*;
import javax.crypto.spec.*;

import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.rest.server.*;

/**
 * The server half of a {@link TableSpec.DataMode#CACHED cached} table: three read-only endpoints a browser uses to keep
 * a private copy of the table's rows.
 *
 * <ul>
 * 	<li>{@link #head} answers "what would I download?": the row count, an estimated size, a cache <i>scope</i> and <i>epoch</i>.
 * 	<li>{@link #snapshot} streams every row the viewer may see as one JSON object per line (NDJSON).
 * 	<li>{@link #since} streams the changes after a watermark, when a {@link ChangeSource} is set.
 * </ul>
 *
 * <p>
 * The app endpoint stays in charge of authentication and of pre-filtering the underlying data, exactly as it does for the
 * table's query endpoint; pass the same session.  {@link #tenantGuard} adds a condition to every read.  Every response is
 * sent with <c>Cache-Control: private, no-store</c>.
 *
 * <h2 class='section'>Scope and epoch:</h2>
 * <p>
 * The <i>scope</i> is a keyed hash of the principal, the tenant, the table id and an optional ACL tag.  The browser keeps
 * one copy per scope, so a different user, tenant or permission set never sees another's rows.  Set {@link #secret} to a
 * stable value to keep copies valid across restarts and nodes; by default the key is random per process.  The
 * <i>epoch</i> changes when the server's data changes in a way the change log cannot describe; call {@link #invalidate}
 * to make every browser reload.
 *
 * <h2 class='section'>Limits:</h2>
 * <p>
 * One snapshot at a time per principal and table, and {@value #DEFAULT_SNAPSHOTS_PER_HOUR} per hour by default.
 * The row cap and the estimated size come from the table's {@link CacheDef}; a table over the row cap is refused with
 * 413 and the browser stays on server mode.
 *
 * <h2 class='section'>See Also:</h2>
 * <ul>
 * 	<li class='jc'>{@link CacheDef}
 * 	<li class='jc'>{@link ChangeLog}
 * </ul>
 */
@SuppressWarnings({
	"java:S1192", // Repeated literals are wire-format keys; constants would obscure the response shapes.
	"java:S2093" // The session is closed only when this helper owns it, which a try-with-resources cannot express.
})
public final class CachedRows {

	/** Default for {@link #snapshotsPerHour(int)}. */
	public static final int DEFAULT_SNAPSHOTS_PER_HOUR = 6;

	/** Rows read per page while streaming. */
	private static final int PAGE_SIZE = 1_000;

	/** Rows sampled to estimate the download size. */
	private static final int SAMPLE_ROWS = 50;

	private static final long HOUR_MS = 3_600_000L;

	private static final ExportLimiter DEFAULT_LIMITER = new ExportLimiter();

	private static final long STARTED_AT = System.currentTimeMillis();

	private static final ConcurrentMap<String,AtomicLong> EPOCHS = new ConcurrentHashMap<>();

	private static final ConcurrentMap<List<String>,Deque<Long>> WINDOWS = new ConcurrentHashMap<>();

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final byte[] PROCESS_SECRET = randomSecret();

	private static byte[] randomSecret() {
		var b = new byte[32];
		RANDOM.nextBytes(b);
		return b;
	}

	private final BeanQuerySession<?> session;
	private final TableSpec spec;
	private final CacheDef cache;
	private UnaryOperator<BeanQuery.Builder> tenantGuard = q -> q;
	private Function<Principal,String> tenant = p -> "";
	private Function<Principal,String> aclTag = p -> "";
	private byte[] secret = PROCESS_SECRET;
	private ChangeSource changes;
	private Function<RestRequest,Principal> caller = RestRequest::getUserPrincipal;
	private ExportLimiter limiter = DEFAULT_LIMITER;
	private int snapshotsPerHour = DEFAULT_SNAPSHOTS_PER_HOUR;
	private BiConsumer<String,Map<String,Object>> audit = (event, details) -> {};
	private boolean ownsSession;
	private final AtomicBoolean sessionClosed = new AtomicBoolean();
	private Clock clock = Clock.systemUTC();

	private CachedRows(BeanQuerySession<?> session, TableSpec spec) {
		this.session = reqnn("session", session);
		this.spec = reqnn("spec", spec);
		if (! spec.cached())
			throw iaex("TableSpec '%s' is not dataMode cached.", spec.id());
		if (spec.effectiveRowIdField() == null)
			throw iaex("TableSpec '%s' needs a row id for a cached table.", spec.id());
		this.cache = spec.cacheDef();
	}

	/**
	 * Creates the helper over the given (already pre-filtered) session.
	 *
	 * @param session The session the table's own query endpoint uses.  Must not be <jk>null</jk>.
	 * @param spec A table with {@link TableSpec.DataMode#CACHED} mode.  Must not be <jk>null</jk>.
	 * @return A new helper.
	 * @throws IllegalArgumentException If the table is not cached or has no row id.
	 */
	public static CachedRows of(BeanQuerySession<?> session, TableSpec spec) {
		return new CachedRows(session, spec);
	}

	/**
	 * Bumps the epoch of a table so every browser discards its copy and reloads.
	 *
	 * <p>
	 * Call it after a bulk change that the {@link ChangeSource} cannot describe (a migration, a restore, a schema change).
	 *
	 * @param tableId The table id.
	 */
	public static void invalidate(String tableId) {
		EPOCHS.computeIfAbsent(tableId, k -> new AtomicLong()).incrementAndGet();
	}

	/**
	 * Adds a condition every read must also satisfy (for example a tenant filter).
	 *
	 * @param guard Receives a builder and returns the narrowed builder.  <jk>null</jk> removes the guard.
	 * @return This object.
	 */
	public CachedRows tenantGuard(UnaryOperator<BeanQuery.Builder> guard) {
		this.tenantGuard = guard == null ? q -> q : guard;
		return this;
	}

	/**
	 * Sets the key that signs the cache scope.
	 *
	 * @param value At least 16 bytes.  Use a stable value to keep browser copies valid across restarts and nodes.
	 * @return This object.
	 * @throws IllegalArgumentException If the key is shorter than 16 bytes.
	 */
	public CachedRows secret(byte[] value) {
		if (value == null || value.length < 16)
			throw iaex("The cache secret must be at least 16 bytes.");
		this.secret = value.clone();
		return this;
	}

	/**
	 * Sets how the tenant is read from the principal, so one user in two tenants gets two copies.
	 *
	 * @param value Returns the tenant id, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public CachedRows tenant(Function<Principal,String> value) {
		this.tenant = reqnn("tenant", value);
		return this;
	}

	/**
	 * Sets a tag that changes whenever the principal's visibility of this table changes (a role, a permission set), so
	 * the browser drops a copy made under the old permissions.
	 *
	 * @param value Returns the tag, or <jk>null</jk> for none.
	 * @return This object.
	 */
	public CachedRows scope(Function<Principal,String> value) {
		this.aclTag = reqnn("scope", value);
		return this;
	}

	/**
	 * Sets how the caller is read from the request.
	 *
	 * <p>
	 * The default is the container principal ({@code getUserPrincipal()}).  Set it when the application authenticates
	 * callers some other way (a bearer token, say), so the scope, the audit trail and the {@link ChangeSource} audience
	 * all see the same caller the application's own row endpoint serves.
	 *
	 * @param value Returns the caller of a request, or <jk>null</jk> for an anonymous one.
	 * @return This object.
	 */
	public CachedRows principal(Function<RestRequest,Principal> value) {
		this.caller = reqnn("principal", value);
		return this;
	}

	private Principal principalOf(RestRequest req) {
		return caller.apply(req);
	}

	/**
	 * Sets the source of row changes that backs {@link #since}.
	 *
	 * @param value The source, or <jk>null</jk> for none (the browser then reloads instead of catching up).
	 * @return This object.
	 */
	public CachedRows changes(ChangeSource value) {
		this.changes = value;
		return this;
	}

	/**
	 * Sets the limiter that admits one running snapshot per principal per table.
	 *
	 * @param value The limiter.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public CachedRows limiter(ExportLimiter value) {
		this.limiter = reqnn("limiter", value);
		return this;
	}

	/**
	 * Sets how many snapshots one principal may start per hour on this table.
	 *
	 * @param value The cap.  Defaults to {@value #DEFAULT_SNAPSHOTS_PER_HOUR}.  Must be positive.
	 * @return This object.
	 */
	public CachedRows snapshotsPerHour(int value) {
		if (value < 1)
			throw iaex("snapshotsPerHour must be positive (was %s).", value);
		this.snapshotsPerHour = value;
		return this;
	}

	/**
	 * Sets a listener told of each request, for an audit trail.
	 *
	 * @param value Receives the event name (<js>"head"</js>, <js>"snapshot"</js> or <js>"since"</js>) and details (table, principal, row count).  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public CachedRows audit(BiConsumer<String,Map<String,Object>> value) {
		this.audit = reqnn("audit", value);
		return this;
	}

	/**
	 * Makes this helper close the session when each call ends.
	 *
	 * @return This object.
	 */
	public CachedRows ownSession() {
		this.ownsSession = true;
		return this;
	}

	/** Test seam. */
	CachedRows clock(Clock value) {
		this.clock = value;
		return this;
	}

	//------------------------------------------------------------------------------------------------------------------
	// Endpoints
	//------------------------------------------------------------------------------------------------------------------

	/**
	 * Answers the head request.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @return The head document, serialized by the REST layer.
	 */
	public Map<String,Object> head(RestRequest req, RestResponse res) {
		try {
			var principal = nm(principalOf(req), Principal::getName);
			noStore(res);
			var builder = builder();
			var rows = session.count(builder.build()).matched();
			var out = new LinkedHashMap<String,Object>();
			out.put("schemaVersion", 1);
			out.put("scope", scope(principalOf(req)));
			out.put("epoch", epoch());
			out.put("rows", rows);
			out.put("estimatedBytes", estimatedBytes(builder, rows));
			out.put("watermark", changes == null ? null : changes.watermark());
			out.put("since", changes != null);
			out.put("ttlMs", cache.ttl().toMillis());
			audit("head", principal, rows);
			return out;
		} finally {
			closeSession();
		}
	}

	/**
	 * Streams the snapshot as NDJSON.
	 *
	 * <p>
	 * Query parameters <c>offset</c> and <c>limit</c> select a chunk, for a browser that loads a large table in parts.
	 *
	 * @param req The request.
	 * @param res The response.
	 * @return <jk>null</jk> once the rows are streamed (the stream is obtained first so the REST layer does not add a second body).
	 * @throws IOException On a write failure.
	 * @throws PayloadTooLarge If the table has more rows than {@link CacheDef#maxRows()}.
	 * @throws TooManyRequests If this principal already has a snapshot running, or took too many this hour.
	 */
	public Object snapshot(RestRequest req, RestResponse res) throws IOException {
		var principal = nm(principalOf(req), Principal::getName);
		var offset = longParam(req, "offset", 0);
		var chunkLimit = longParam(req, "limit", Long.MAX_VALUE);
		ExportLimiter.Lease lease;
		try {
			lease = limiter.tryAcquire(principal, spec.id()).orElseThrow(
				() -> new TooManyRequests("A snapshot of this table is already running; wait for it to finish."));
		} catch (RuntimeException e) {
			closeSession();
			throw e;
		}
		try (lease) {
			if (offset == 0)
				takeWindowSlot(principal);
			// The watermark comes first: a change made while the rows stream is then replayed by the next since call.
			var watermark = changes == null ? null : changes.watermark();
			var builder = builder();
			var total = session.count(builder.build()).matched();
			if (total > cache.maxRows())
				throw new PayloadTooLarge("%s rows match; a cached table is limited to %s.", f("%,d", total), f("%,d", cache.maxRows()));
			var limit = Math.max(0, Math.min(chunkLimit, total - offset));
			var out = res.getOutputStream();
			noStore(res);
			res.setContentType("application/x-ndjson");
			res.setHeader("X-Content-Type-Options", "nosniff");
			var w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
			var meta = new LinkedHashMap<String,Object>();
			meta.put("juneauCache", 1);
			meta.put("scope", scope(principalOf(req)));
			meta.put("epoch", epoch());
			meta.put("watermark", watermark);
			meta.put("rows", total);
			meta.put("offset", offset);
			line(w, meta);
			var written = new long[] {0L};
			if (limit > 0)
				session.scanValues(builder.position((int) offset).build(), PAGE_SIZE, limit, rows -> {
					for (var row : rows) {
						uncheckedLine(w, row);
						written[0]++;
					}
					return true;
				});
			var end = new LinkedHashMap<String,Object>();
			end.put("juneauCacheEnd", 1);
			end.put("rows", written[0]);
			line(w, end);
			w.flush();
			audit("snapshot", principal, written[0]);
			return null;
		} finally {
			closeSession();
		}
	}

	/**
	 * Streams the changes since a watermark as NDJSON.
	 *
	 * <p>
	 * The first line says whether the watermark is still answerable (<c>tooOld</c>); the browser reloads the table when it is not.
	 * A principal sees only changes the {@link ChangeSource} allows it to see.
	 *
	 * @param req The request.  The <c>watermark</c> query parameter is the position the browser last saw.
	 * @param res The response.
	 * @return <jk>null</jk> once the changes are streamed.
	 * @throws IOException On a write failure.
	 */
	public Object since(RestRequest req, RestResponse res) throws IOException {
		try {
			var principal = nm(principalOf(req), Principal::getName);
			var mark = req.getQueryParam("watermark").asString().orElse(null);
			var found = changes == null || mark == null ? Optional.<List<ChangeSource.Change>>empty() : changes.since(mark, principal);
			var out = res.getOutputStream();
			noStore(res);
			res.setContentType("application/x-ndjson");
			res.setHeader("X-Content-Type-Options", "nosniff");
			var w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
			var meta = new LinkedHashMap<String,Object>();
			meta.put("juneauCache", 1);
			meta.put("scope", scope(principalOf(req)));
			meta.put("epoch", epoch());
			meta.put("tooOld", found.isEmpty());
			meta.put("watermark", found.isEmpty() ? null : changes.watermark());
			line(w, meta);
			var count = 0;
			if (found.isPresent()) {
				var names = names();
				for (var c : found.get()) {
					var op = new LinkedHashMap<String,Object>();
					op.put("op", c.remove() ? "remove" : "upsert");
					op.put("key", c.key());
					if (! c.remove())
						op.put("row", project(c.row(), names));
					line(w, op);
					count++;
				}
			}
			var end = new LinkedHashMap<String,Object>();
			end.put("juneauCacheEnd", 1);
			end.put("ops", count);
			line(w, end);
			w.flush();
			audit("since", principal, count);
			return null;
		} finally {
			closeSession();
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// Internals
	//------------------------------------------------------------------------------------------------------------------

	private static void noStore(RestResponse res) {
		res.setHeader("Cache-Control", "private, no-store");
	}

	private static long longParam(RestRequest req, String name, long dflt) {
		var v = req.getQueryParam(name).asString().orElse(null);
		if (v == null)
			return dflt;
		try {
			var n = Long.parseLong(v.strip());
			if (n < 0)
				throw new BadRequest("%s must not be negative.", name);
			return n;
		} catch (NumberFormatException e) {
			throw new BadRequest("%s is not a number.", name);
		}
	}

	private static void uncheckedLine(Writer w, Object value) {
		try {
			line(w, value);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void line(Writer w, Object value) throws IOException {
		w.write(Json.of(value));
		w.write('\n');
	}

	/** The column names a cached row carries: the spec's columns the session knows, plus the row id. */
	private List<String> names() {
		var available = new HashSet<>(session.columns());
		var out = new ArrayList<String>();
		for (var c : spec.columns())
			if (available.contains(c.name()) && ! out.contains(c.name()))
				out.add(c.name());
		var rowId = spec.effectiveRowIdField();
		if (! out.contains(rowId))
			out.add(rowId);
		return out;
	}

	private BeanQuery.Builder builder() {
		var b = tenantGuard.apply(BeanQuery.create().sort(spec.effectiveRowIdField()));
		b.counts(CountRequest.NONE);
		b.view(names().toArray(String[]::new));
		return b;
	}

	private long estimatedBytes(BeanQuery.Builder builder, long rows) {
		if (rows == 0)
			return 0;
		var sampled = new long[] {0L, 0L};
		session.scanValues(builder.position(0).build(), SAMPLE_ROWS, SAMPLE_ROWS, page -> {
			for (var row : page) {
				sampled[0] += Json.of(row).length() + 1L;
				sampled[1]++;
			}
			return false;
		});
		if (sampled[1] == 0)
			return 0;
		var perRow = Math.max(1L, sampled[0] / sampled[1]);
		return rows > Long.MAX_VALUE / perRow ? Long.MAX_VALUE : rows * perRow;
	}

	private Map<String,Object> project(Object row, List<String> names) {
		if (row == null)
			return new LinkedHashMap<>();
		var full = Json.to(Json.of(row), JsonMap.class);
		var out = new LinkedHashMap<String,Object>();
		for (var n : names)
			if (full.containsKey(n))
				out.put(n, full.get(n));
		return out;
	}

	private String epoch() {
		return STARTED_AT + "#" + EPOCHS.computeIfAbsent(spec.id(), k -> new AtomicLong()).get();
	}

	private String scope(Principal p) {
		var parts = new String[] {
			nm(p, Principal::getName) == null ? "" : p.getName(),
			or(tenant.apply(p), ""),
			spec.id(),
			or(aclTag.apply(p), "")
		};
		try {
			var mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret, "HmacSHA256"));
			var sb = new StringBuilder();
			for (var s : parts)
				sb.append(s.length()).append(':').append(s).append('|');
			var digest = mac.doFinal(sb.toString().getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, 22);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private void takeWindowSlot(String principal) {
		var key = List.of(principal == null ? "" : principal, spec.id());
		var q = WINDOWS.computeIfAbsent(key, k -> new ArrayDeque<>());
		var now = clock.millis();
		synchronized (q) {
			while (! q.isEmpty() && q.peekFirst() <= now - HOUR_MS)
				q.removeFirst();
			if (q.size() >= snapshotsPerHour)
				throw new TooManyRequests("Too many snapshots of this table this hour; try again later.");
			q.addLast(now);
		}
	}

	private void audit(String event, String principal, long rows) {
		var d = new LinkedHashMap<String,Object>();
		d.put("table", spec.id());
		d.put("principal", principal);
		d.put("rows", rows);
		audit.accept(event, d);
	}

	private void closeSession() {
		if (ownsSession && sessionClosed.compareAndSet(false, true))
			session.close();
	}
}
