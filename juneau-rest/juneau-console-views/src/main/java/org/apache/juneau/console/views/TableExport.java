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
import java.security.Principal;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.util.logging.*;
import java.util.regex.*;

import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.adapter.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.rest.server.*;

/**
 * Runs a table export: validates the envelope, counts the matching rows, then streams them to the response or starts a
 * background job that writes them to an {@link ExportArtifactStore}.
 *
 * <p>
 * The app endpoint stays in charge of authentication and of pre-filtering the underlying data, exactly as it does for
 * the table's query endpoint; this class makes the safe path the short one.
 * The file is a best-effort snapshot, not a transaction: rows can change while a large export pages through them.
 * Rows are ordered by the viewer's sort and then by the table's row-id column ascending, so rows with equal sort
 * values follow row id; the table's own query endpoint adds no such tiebreaker.  When the viewer's sort already uses
 * every allowed key the tiebreaker is left off, and equal rows keep their source order.  A source that pages a full
 * sort without a total order can therefore repeat or skip tied rows; give such a table a sort that ends in a unique
 * column, or raise the session's sort-key cap by one.
 *
 * <p>
 * An export larger than {@link TableSpec#exportAsyncAbove()} rows, or whose estimated size (rows times columns times
 * {@value #AVG_CELL_BYTES} bytes) exceeds the {@value #SYNC_BUFFER_MAX}-byte synchronous buffer, runs on a worker thread after {@link #run} returns, so
 * the {@link BeanQuerySession} passed to {@link #of} must stay usable until that job ends (do not close it with the
 * request when the export can go to the background).  Call {@link #ownSession()} to have this class close the session
 * exactly once when the export ends, whichever way it ends.
 *
 * <h2 class='section'>Failure behavior:</h2>
 * <p>
 * A synchronous export is assembled in a bounded in-memory buffer (up to {@value #SYNC_BUFFER_MAX} bytes) and sent only
 * once complete, so a failure part way through produces an error response rather than a truncated file that looks
 * successful.  Keep {@link TableSpec#exportAsyncAbove()} modest so large files take the background path, which streams to
 * the {@link ExportArtifactStore} and publishes the file only after the last row is written.
 *
 * <h2 class='section'>Memory:</h2>
 * <p>
 * The export reads through {@link BeanQuerySession#scanValues}: the in-memory engine filters and sorts once, then
 * converts one page of {@value #PAGE_SIZE} rows at a time, so work per export is one sort rather than one per page.  The
 * list of matching rows is still held for the life of the scan; a database-backed engine pages with offsets instead.
 * Either way, {@link TableSpec#exportMaxRows()} bounds the work.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@RestPost</ja>(path=<js>"/export"</js>)
 * 	<jk>public</jk> Object export(<ja>@Content</ja> ExportRequest <jv>body</jv>, RestRequest <jv>req</jv>, RestResponse <jv>res</jv>) <jk>throws</jk> IOException {
 * 		<jk>return</jk> TableExport.<jsm>of</jsm>(<jf>SESSION</jf>, <jf>SPEC</jf>).store(<jf>STORE</jf>).registry(<jf>JOBS</jf>).run(<jv>body</jv>, <jv>req</jv>, <jv>res</jv>);
 * 	}
 * </p>
 */
@SuppressWarnings({
	"java:S3776", // Branching in the row-writing loop and the job lifecycle (run, cancel, store, release) is inherent; splitting it hides the ordering.
	"resource" // Sessions, leases and artifact outputs are handed between the caller, the background job and finally blocks, which Eclipse cannot follow; the response stream belongs to the servlet container.
})
public final class TableExport {

	static final int PAGE_SIZE = 1000;

	/** Largest synchronous export held in memory before it is sent, in bytes. */
	static final long SYNC_BUFFER_MAX = 64L * 1024 * 1024;

	/** Average bytes per cell, used to guess a file's size from its row and column counts before it is written. */
	static final long AVG_CELL_BYTES = 16;

	/** Shared by every export that does not set its own limiter, so the cap holds across endpoints and instances. */
	private static final ExportLimiter DEFAULT_LIMITER = new ExportLimiter();

	private static final Logger LOG = Logger.getLogger(TableExport.class.getName());
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
	private static final Pattern SAFE_FILENAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");
	private static final String FAILED_MESSAGE = "Export failed.";
	private static final String BUSY_MESSAGE = "Too many exports are running; try again shortly.";

	private static final AtomicInteger POOL_SEQ = new AtomicInteger();

	/** One worker per concurrent export; the ninth is refused, matching {@link AsyncJobRegistry#MAX_CONCURRENT_JOBS}. */
	private static final ThreadPoolExecutor EXPORT_POOL = new ThreadPoolExecutor(0, AsyncJobRegistry.MAX_CONCURRENT_JOBS, 30, TimeUnit.SECONDS,
		new SynchronousQueue<>(), r -> {
			var t = new Thread(r, "juneau-export-" + POOL_SEQ.incrementAndGet());
			t.setDaemon(true);
			return t;
		});

	/**
	 * Holder so the default artifact store is created lazily and once.
	 */
	static final class DefaultStore {
		static final ExportArtifactStore INSTANCE = TempFileExportArtifactStore.create().build();

		private DefaultStore() {}
	}

	/**
	 * The {@link ActionResult#row} of a finished background export.
	 */
	public static class ExportResultRow {

		/** The servlet-relative download URL; embeds the job id. */
		@Uri
		public String downloadUrl;

		/** The number of rows written. */
		public long rows;

		/** The size of the file in bytes. */
		public long bytes;

		/** When the file stops being available (ISO-8601 instant). */
		public String expiresAt;

		/**
		 * Creates a result row.
		 *
		 * @param downloadUrl The download URL.
		 * @param rows The number of rows written.
		 * @param bytes The file size.
		 * @param expiresAt The expiry instant, as text.
		 */
		public ExportResultRow(String downloadUrl, long rows, long bytes, String expiresAt) {
			this.downloadUrl = downloadUrl;
			this.rows = rows;
			this.bytes = bytes;
			this.expiresAt = expiresAt;
		}

		/** Bean constructor. */
		public ExportResultRow() {}
	}

	/** A column as it stood when the export was planned, so a background write never reads a spec that changed since. */
	private record ExportColumn(String name, String label, ExportFormat format) {

		static ExportColumn of(Column c) {
			return new ExportColumn(c.name(), or(c.label(), c.name()), c.exportFormat());
		}

		boolean guardsFormulas() {
			return format == null || format.guardsFormulas();
		}
	}

	private record Plan(ExportFileFormat format, List<ExportColumn> columns, BeanQuery.Builder builder, long count) {}

	private final BeanQuerySession<?> session;
	private final TableSpec spec;
	private UnaryOperator<BeanQuery.Builder> tenantGuard = q -> q;
	private ExportArtifactStore store;
	private AsyncJobRegistry registry;
	private ExportLimiter limiter = DEFAULT_LIMITER;
	private boolean ownsSession;
	private final AtomicBoolean sessionClosed = new AtomicBoolean();
	private Clock clock = Clock.systemUTC();
	private Duration jobTimeout;
	private long syncBufferMax = SYNC_BUFFER_MAX;

	private TableExport(BeanQuerySession<?> session, TableSpec spec) {
		this.session = reqnn("session", session);
		this.spec = reqnn("spec", spec);
	}

	/**
	 * Creates an export over the given (already pre-filtered) session.
	 *
	 * @param session The session the table's own query endpoint uses.  Must not be <jk>null</jk>.
	 * @param spec The table.  Must not be <jk>null</jk>.
	 * @return A new export helper.
	 */
	public static TableExport of(BeanQuerySession<?> session, TableSpec spec) {
		return new TableExport(session, spec);
	}

	/**
	 * Adds a condition every export query must also satisfy, whatever the client sent (for example a tenant filter).
	 *
	 * @param guard Receives a builder seeded from the client's query and returns the narrowed builder.  <jk>null</jk> removes the guard.
	 * @return This object.
	 */
	public TableExport tenantGuard(UnaryOperator<BeanQuery.Builder> guard) {
		this.tenantGuard = guard == null ? q -> q : guard;
		return this;
	}

	/**
	 * Sets the store large exports are written to.
	 *
	 * @param value The store.  Needed only when an export can exceed {@link TableSpec#exportAsyncAbove()}.
	 * @return This object.
	 */
	public TableExport store(ExportArtifactStore value) {
		this.store = value;
		return this;
	}

	/**
	 * Sets the registry large exports run under.
	 *
	 * @param value The registry.  Needed only when an export can exceed {@link TableSpec#exportAsyncAbove()}.
	 * @return This object.
	 */
	public TableExport registry(AsyncJobRegistry value) {
		this.registry = value;
		return this;
	}

	/**
	 * Makes this export close the session when it ends.
	 *
	 * <p>
	 * The session is closed once: at the end of a synchronous export, when a background export finishes or fails, or when
	 * the export is refused before it starts.  Use it when the session was created for this one request.
	 *
	 * @return This object.
	 */
	public TableExport ownSession() {
		this.ownsSession = true;
		return this;
	}

	/**
	 * Sets the limiter that admits one running export per principal per table.
	 *
	 * <p>
	 * By default every export shares one limiter, so one principal runs one export of a given table at a time even when
	 * several endpoints or instances serve it.  Pass your own to cap a group of tables separately.  The cap is per node.
	 *
	 * @param value The limiter.  Must not be <jk>null</jk>.
	 * @return This object.
	 */
	public TableExport limiter(ExportLimiter value) {
		this.limiter = reqnn("limiter", value);
		return this;
	}

	/**
	 * Sets the hard timeout for a background export started by this object.
	 *
	 * <p>
	 * By default a background export times out after the registry's own timeout.  Raise it for a table whose exports
	 * routinely run longer, or lower it to cut off runaway exports sooner.
	 *
	 * @param value The timeout for each background export, or <jk>null</jk> for the registry default.  Must be positive when set.
	 * @return This object.
	 * @throws IllegalArgumentException If {@code value} is zero or negative.
	 */
	public TableExport timeout(Duration value) {
		if (value != null && (value.isZero() || value.isNegative()))
			throw iaex("Export timeout must be a positive duration, not %s.", value);
		this.jobTimeout = value;
		return this;
	}

	/** Test seam: the in-memory limit a synchronous export must fit within. */
	TableExport syncBufferMax(long value) {
		this.syncBufferMax = value;
		return this;
	}

	/** Test seam. */
	TableExport clock(Clock value) {
		this.clock = value;
		return this;
	}

	/**
	 * Executes the export.
	 *
	 * @param env The parsed envelope.
	 * @param httpReq The request (for the principal).
	 * @param res The response.
	 * @return <jk>null</jk> after a synchronous export has streamed to the response (the stream is obtained first, so the
	 * 	REST layer does not serialize the null as a second body), or the {@link ExportJobRef} to return with status 202.
	 * @throws BadRequest On an invalid envelope or query.
	 * @throws PayloadTooLarge If more than {@link TableSpec#exportMaxRows()} rows match.
	 * @throws TooManyRequests If this principal already has an export running on this table, or the job cap is reached.
	 * @throws IOException On a write failure.
	 */
	public Object run(ExportRequest env, RestRequest httpReq, RestResponse res) throws IOException {
		var principal = nm(httpReq.getUserPrincipal(), Principal::getName);
		// Take the slot before any counting so a second request cannot run its own count while the first export is active.
		ExportLimiter.Lease lease;
		try {
			lease = limiter.tryAcquire(principal, spec.id()).orElseThrow(
				() -> new TooManyRequests("An export of this table is already running; wait for it to finish."));
		} catch (RuntimeException e) {
			closeSession();
			throw e;
		}
		var handedOff = false;
		try {
			var plan = plan(env);
			if (plan.count() <= spec.exportAsyncAbove() && estimatedBytes(plan) <= syncBufferMax) {
				stream(plan, res);
				return null;
			}
			var ref = startJob(plan, principal, lease, httpReq, res);
			handedOff = true;   // the job now owns the lease and the session
			return ref;
		} finally {
			if (! handedOff) {
				lease.close();
				closeSession();
			}
		}
	}

	/** Guesses the file size as rows times columns times {@link #AVG_CELL_BYTES}, so a wide table goes to the background path sooner. */
	private long estimatedBytes(Plan plan) {
		var perRow = Math.max(1L, plan.columns().size()) * AVG_CELL_BYTES;
		var rows = Math.min(plan.count(), spec.exportMaxRows());
		return rows > Long.MAX_VALUE / perRow ? Long.MAX_VALUE : rows * perRow;
	}

	private void closeSession() {
		if (ownsSession && sessionClosed.compareAndSet(false, true))
			session.close();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Planning
	//------------------------------------------------------------------------------------------------------------------

	private Plan plan(ExportRequest env) {
		// A table without a row-id column has no paging tiebreaker; say so plainly instead of failing on a null later.
		if (spec.effectiveRowIdField() == null)
			throw isex("TableSpec '%s' needs rowIdField (or a selection row id) to export.", spec.id());
		if (env == null)
			throw new BadRequest("Missing export request.");
		var format = ExportFileFormat.parse(env.getFormat());
		if (! spec.serverExportFormats().contains(format.id()))
			throw new BadRequest("This table does not offer the '%s' export.", format.id());
		var columns = columns(env.getColumns());
		if (env.getRequest() == null)
			throw new BadRequest("Missing table request.");
		try {
			var query = DataTablesQuery.toBeanQuery(env.getRequest(), session.getContext());
			query.setSort(withTiebreaker(query.getSort()));
			var builder = tenantGuard.apply(query.copy());
			builder.counts(CountRequest.NONE);
			var names = columns.stream().map(ExportColumn::name).toArray(String[]::new);
			builder.view(names);
			var count = session.count(builder.build()).matched();
			if (count > spec.exportMaxRows())
				throw new PayloadTooLarge("%s rows match; export is limited to %s. Narrow the filters.",
					f("%,d", count), f("%,d", spec.exportMaxRows()));
			return new Plan(format, columns, builder, count);
		} catch (BeanQuerySyntaxException e) {
			throw new BadRequest(e.getMessage());
		}
	}

	private List<ExportColumn> columns(List<String> keys) {
		if (ie(keys))
			throw new BadRequest("An export needs at least one column.");
		var byName = new HashMap<String,Column>();
		for (var c : spec.columns())
			byName.put(c.name(), c);
		var available = new HashSet<>(session.columns());
		var seen = new HashSet<String>();
		var out = new ArrayList<ExportColumn>();
		for (var k : keys) {
			if (k == null || ! seen.add(k))
				throw new BadRequest("Column '%s' is listed twice or is empty.", k);
			var c = byName.get(k);
			if (c == null || ! available.contains(k))
				throw new BadRequest("Unknown export column '%s'.", k);
			out.add(ExportColumn.of(c));
		}
		return out;
	}

	/**
	 * Appends the row-id as the last sort key so ties order the same way on every page.  A sort that already fills the
	 * session's key cap keeps every user key and gets no tiebreaker (the export reads one snapshot in a stable sort, so
	 * equal rows keep their source order).
	 */
	private String withTiebreaker(String sort) {
		var rowId = spec.effectiveRowIdField();
		var keys = new ArrayList<String>();
		if (sort != null)
			for (var raw : sort.split(",")) {
				var t = raw.strip();
				if (! t.isEmpty())
					keys.add(t);
			}
		for (var k : keys)
			if (eq(sortName(k), rowId))
				return String.join(",", keys);
		// A user key is never dropped to make room: that would change the order the grid shows.
		if (keys.size() >= session.getMaxSortKeys())
			return String.join(",", keys);
		keys.add(rowId);
		return String.join(",", keys);
	}

	private static String sortName(String key) {
		var t = key;
		var lower = t.toLowerCase(Locale.ROOT);
		if (lower.endsWith(":desc"))
			t = t.substring(0, t.length() - 5);
		else if (lower.endsWith(":asc"))
			t = t.substring(0, t.length() - 4);
		else if (t.endsWith("-") || t.endsWith("+"))
			t = t.substring(0, t.length() - 1);
		return t.strip();
	}

	//------------------------------------------------------------------------------------------------------------------
	// Synchronous path
	//------------------------------------------------------------------------------------------------------------------

	private void stream(Plan plan, RestResponse res) throws IOException {
		var filename = filename(plan.format());
		if (! SAFE_FILENAME.matcher(filename).matches())
			throw isex("Export filename is not header-safe.");
		// Build the whole file first: a failure here is still an ordinary error response, not a short file sent as a success.
		var buffer = new BoundedBuffer(syncBufferMax);
		try {
			writeRows(plan, buffer, () -> false, n -> {});
		} catch (UncheckedIOException e) {
			if (buffer.overflowed())
				throw tooLarge();
			throw e.getCause();
		}
		// Obtain the stream first: that marks the output as written, so a null return is not serialized as a second body.
		var out = res.getOutputStream();
		res.setContentType(plan.format().contentType());
		res.setHeader("Content-Disposition", contentDisposition(filename, filename));
		res.setHeader("Cache-Control", "private, no-store");
		res.setHeader("X-Content-Type-Options", "nosniff");
		buffer.writeTo(out);
	}

	private static PayloadTooLarge tooLarge() {
		return new PayloadTooLarge("The export is too large to send directly. Narrow the filters.");
	}

	/** An in-memory buffer that refuses bytes beyond its cap. */
	private static final class BoundedBuffer extends ByteArrayOutputStream {
		private final long max;
		private boolean overflowed;

		BoundedBuffer(long max) {
			this.max = max;
		}

		boolean overflowed() { return overflowed; }

		@Override /* ByteArrayOutputStream */
		public synchronized void write(int b) {
			check(1);
			super.write(b);
		}

		@Override /* ByteArrayOutputStream */
		public synchronized void write(byte[] b, int off, int len) {
			check(len);
			super.write(b, off, len);
		}

		private void check(int more) {
			if ((long)count + more > max) {
				overflowed = true;
				throw new UncheckedIOException(ioex("export buffer limit reached"));
			}
		}
	}

	private String filename(ExportFileFormat format) {
		return spec.exportFilename() + "-" + STAMP.format(clock.instant()) + "." + format.extension();
	}

	/**
	 * Builds a {@code Content-Disposition} value for a stored or generated filename.
	 *
	 * @param name The filename; used only if it matches {@code [A-Za-z0-9._-]{1,100}}.
	 * @param fallback The filename to use otherwise.  Must itself match that pattern.
	 * @return The header value.
	 */
	static String contentDisposition(String name, String fallback) {
		var n = name != null && SAFE_FILENAME.matcher(name).matches() ? name : fallback;
		return "attachment; filename=\"" + n + "\"; filename*=UTF-8''" + n;
	}

	/**
	 * Returns the filename extension for a stored content type.
	 *
	 * @param contentType The stored content type.
	 * @return The matching format's extension, or {@code bin} for an unrecognized value.
	 */
	static String extensionOf(String contentType) {
		for (var f : ExportFileFormat.values())
			if (eq(f.contentType(), contentType))
				return f.extension();
		return "bin";
	}

	/**
	 * Returns a stored content type if it is one of the export formats' own, else {@code application/octet-stream}.
	 *
	 * @param contentType The stored content type.
	 * @return A header-safe content type.
	 */
	static String safeContentType(String contentType) {
		for (var f : ExportFileFormat.values())
			if (eq(f.contentType(), contentType))
				return f.contentType();
		return "application/octet-stream";
	}

	/** Writes the plan's rows through the format's writer; returns the number written. */
	private long writeRows(Plan plan, OutputStream out, BooleanSupplier cancelled, LongConsumer progress) {
		var guard = plan.columns().stream().map(ExportColumn::guardsFormulas).toList();
		var names = plan.columns().stream().map(ExportColumn::name).toList();
		var labels = plan.columns().stream().map(ExportColumn::label).toList();
		var limit = Math.min(plan.count(), spec.exportMaxRows());
		var written = new long[] {0L};
		try (var w = ExportWriters.of(plan.format(), out, guard)) {
			w.header(names, labels);
			// One resolved query, one sort: the scan serves every page from the same snapshot of the match set.
			session.scanValues(plan.builder().position(0).build(), PAGE_SIZE, limit, rows -> {
				if (cancelled.getAsBoolean())
					throw new CancellationException();
				for (var row : rows) {
					var cells = plan.columns().stream().map(c -> cell(c, row.get(c.name()))).toList();
					w.row(cells);
					written[0]++;
				}
				progress.accept(written[0]);
				return true;
			});
		}
		return written[0];
	}

	private static Object cell(ExportColumn c, Object value) {
		var f = c.format();
		if (f == null) {
			Class<?> type = nm(value, Object::getClass);
			f = ExportFormat.defaultFor(type);
		}
		return f.apply(value);
	}

	//------------------------------------------------------------------------------------------------------------------
	// Background path
	//------------------------------------------------------------------------------------------------------------------

	private ExportJobRef startJob(Plan plan, String principal, ExportLimiter.Lease lease, RestRequest httpReq, RestResponse res) {
		if (registry == null || store == null)
			throw isex("TableExport needs registry(...) and store(...) for exports above exportAsyncAbove.");
		var job = registry.tryCreateOwnedBy(principal, jobTimeout).orElseThrow(() -> new TooManyRequests(BUSY_MESSAGE));
		var filename = filename(plan.format());
		var total = Math.min(plan.count(), spec.exportMaxRows());
		// The result event is sent as plain JSON, which does not rewrite "servlet:" URLs, so resolve the link against this request now.
		var downloadUrl = httpReq.getUriResolver().resolve("servlet:" + AsyncJobsMixin.downloadPath(job.id()));
		try {
			EXPORT_POOL.execute(() -> runJob(job, plan, filename, total, principal, lease, downloadUrl));
		} catch (RejectedExecutionException e) {
			job.cancel();
			throw new TooManyRequests(BUSY_MESSAGE);
		}
		res.setStatus(202);
		return ExportJobRef.of(job, plan.count());
	}

	private void runJob(AsyncJob job, Plan plan, String filename, long total, String principal, ExportLimiter.Lease lease, String downloadUrl) {
		var jobId = job.id();
		var lastProgress = new long[] {0L};
		var stored = false;
		var worker = Thread.currentThread();
		var running = new AtomicBoolean(true);
		// Cancel and timeout interrupt the worker so a call blocked in the data source can end early; the flag keeps a late
		// settle from interrupting whatever the pool thread runs next.
		job.onSettled(() -> {
			if (running.get())
				worker.interrupt();
		});
		try (lease) {
			ExportArtifactOutput out = null;
			try {
				out = store.create(jobId, filename, plan.format().contentType(), principal);
				if (! job.markEffectStarted())
					throw new CancellationException();   // already settled: nothing to produce
				var written = writeRows(plan, out, job::isTerminal, n -> {
					var now = clock.millis();
					if (now - lastProgress[0] >= 1000) {
						lastProgress[0] = now;
						if (! job.progress(f("%,d / %,d", n, total)))
							throw new CancellationException();   // the job already settled; stop and clean up
					}
				});
				if (job.isTerminal())
					return;   // cancelled or timed out while the last page was written; the finally block deletes the file
				out.commit();   // the file becomes visible to downloads only here
				var art = store.open(jobId, principal).orElseThrow(() -> ioex("artifact missing after write"));
				var row = new ExportResultRow(downloadUrl, written, art.bytes(), art.expiresAt().toString());
				stored = job.complete(ActionResult.success(row).message(filename));
			} finally {
				if (! stored && out != null)
					out.abort();
			}
		} catch (CancellationException e) {
			LOG.log(Level.FINER, "export job stopped");
		} catch (IOException | RuntimeException e) {
			if (! job.isTerminal())
				job.complete(ActionResult.failure().message(FAILED_MESSAGE));   // never leak internals to the client
			LOG.log(Level.FINE, "export job failed", e);
		} finally {
			running.set(false);
			Thread.interrupted();   // clear a pending interrupt so the pool thread starts its next task clean
			if (! stored)
				store.delete(jobId);
			closeSession();
		}
	}
}
