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
import static org.apache.juneau.console.views.ExportHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.apache.juneau.*;
import org.apache.juneau.commons.beanquery.*;
import org.apache.juneau.console.datatables.*;
import org.apache.juneau.marshall.marshaller.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/** The background path of {@link TableExport}: job lifecycle, ownership, cleanup and admission limits. */
@SuppressWarnings({
	"resource" // registries and sessions are test fixtures closed by the test or the JVM
})
class TableExportAsync_Test extends TestBase {

	public record Row(String id, String name) {}

	private static final List<String> ALL = List.of("id", "name");
	private static final InMemoryBeanQueryContext<Row> CTX = InMemoryBeanQueryContext.create(Row.class).build();
	private static final Duration WAIT = Duration.ofSeconds(20);

	@TempDir Path dir;

	private final ExportLimiter limiter = new ExportLimiter();
	private final AsyncJobRegistry registry = new AsyncJobRegistry();
	private TempFileExportArtifactStore store;

	private static TableSpec spec() {
		return TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.exportAsyncAbove(5).exportMaxRows(1000).columns(Column.create("id"), Column.create("name")).ribbon(List.of(RibbonItem.export()));
	}

	private static InMemoryBeanQuerySession<Row> session(int n) {
		var l = new ArrayList<Row>();
		for (var i = 0; i < n; i++)
			l.add(new Row(f("r%03d", i), "n" + i));
		return CTX.createSession().rows(l).build();
	}

	private static ExportRequest env() {
		var cols = new ArrayList<DataTablesRequest.Column>();
		for (var c : ALL)
			cols.add(new DataTablesRequest.Column().setData(c));
		return envelope("csv", ALL, new DataTablesRequest().setColumns(cols).setStart(0).setLength(25));
	}

	@BeforeEach void setUp() {
		store = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(10)).sweepInterval(Duration.ZERO).build();
	}

	private TableExport te(BeanQuerySession<?> s, ExportArtifactStore st, AsyncJobRegistry r) {
		serve(r, st);
		return TableExport.of(s, spec()).store(st).registry(r).limiter(limiter);
	}

	private AsyncJob job(Result r) {
		return registry.get(jobId(r.body())).orElseThrow();
	}

	private long files() throws IOException {
		try (var f = Files.list(dir)) {
			return f.count();
		}
	}

	/** A store whose output blocks on a latch at the first write or at close, to hold a job mid-flight. */
	private static final class GatedStore implements ExportArtifactStore {
		final ExportArtifactStore delegate;
		final boolean onClose;
		final CountDownLatch release = new CountDownLatch(1);
		final AtomicInteger waiting = new AtomicInteger();

		GatedStore(ExportArtifactStore delegate, boolean onClose) {
			this.delegate = delegate;
			this.onClose = onClose;
		}

		private void gate() {
			waiting.incrementAndGet();
			try {
				release.await(30, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}

		@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
			var out = delegate.create(jobId, filename, contentType, owner);
			return new ExportArtifactOutput() {
				boolean gated;
				@Override public void write(byte[] b, int off, int len) throws IOException {
					if (! onClose && ! gated) {
						gated = true;
						gate();
					}
					out.write(b, off, len);
				}
				@Override public void write(int b) throws IOException {
					write(new byte[] {(byte)b}, 0, 1);
				}
				@Override public void close() throws IOException {
					if (onClose)
						gate();
					out.close();
				}
				@Override public void commit() throws IOException { out.commit(); }
				@Override public void abort() { out.abort(); }
			};
		}

		@Override public Optional<ExportArtifact> open(String jobId, String owner) { return delegate.open(jobId, owner); }
		@Override public void delete(String jobId) { delegate.delete(jobId); }
	}

	@Test void a01_aLargeExportReturns202ThenCompletesWithADownloadableFile() throws Exception {
		try (var s = session(12)) {
			var r = run(te(s, store, registry), env(), "alice");
			assertEquals(202, r.status());
			var body = Json.to(r.body(), Map.class);
			assertEquals(12, ((Number)body.get("rowsExpected")).intValue());
			var job = job(r);
			assertTrue(await(job::isTerminal, WAIT));
			var result = job.result();
			assertEquals("success", result.outcome);
			var row = Json.to(Json.of(result.row), Map.class);
			assertEquals(12, ((Number)row.get("rows")).intValue());
			assertTrue(String.valueOf(row.get("downloadUrl")).endsWith("/juneau-jobs/" + job.id() + "/download"), String.valueOf(row));
			assertNotNull(row.get("expiresAt"));
			assertTrue(result.message.startsWith("orders-"), result.message);

			var d = get(AsyncJobsMixin.downloadPath(job.id()), "alice");
			assertEquals(200, d.status());
			assertEquals(13, d.body().lines().count());
			assertEquals("id,name", d.body().lines().findFirst().orElseThrow());
		}
	}

	@Test void a02_theLimiterSlotIsReleasedWhenTheJobEnds() throws Exception {
		try (var s = session(12)) {
			var te = te(s, store, registry);
			var first = job(run(te, env(), "alice"));
			assertTrue(await(first::isTerminal, WAIT));
			assertTrue(await(() -> {
				var l = limiter.tryAcquire("alice", "orders");
				l.ifPresent(ExportLimiter.Lease::close);
				return l.isPresent();
			}, WAIT));
		}
	}

	@Test void a03_whileTheJobRunsASecondExportForThePrincipalIs429() throws Exception {
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var te = te(s, gated, registry);
			var job = job(run(te, env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			assertEquals(429, run(te, env(), "alice").status());
			gated.release.countDown();
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("success", job.result().outcome);
		}
	}

	@Test void b01_cancelWhileWritingStopsTheJobAndDeletesTheFile() throws Exception {
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			job.cancel();
			gated.release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(job.result().outcome.startsWith("cancelled"), job.result().outcome);
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
			assertEquals(404, get(AsyncJobsMixin.downloadPath(job.id()), "alice").status());
		}
	}

	@Test void b02_cancelAfterTheLastRowStillDeletesTheFile() throws Exception {
		var gated = new GatedStore(store, true);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			job.cancel();
			gated.release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
			assertEquals(404, get(AsyncJobsMixin.downloadPath(job.id()), "alice").status());
		}
	}

	@Test void b03_aJobThatSettlesBeforeTheFileOpensIsNotRevived() throws Exception {
		var gated = new GatedStore(store, true);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			job.complete(ActionResult.unknown());   // as a timeout sweep would
			gated.release.countDown();
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
			assertEquals("unknown", job.result().outcome);
		}
	}

	@Test void c01_aStoreFailureFailsTheJobWithAGenericMessage() throws Exception {
		var broken = new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				throw new IOException("disk /secret/path exploded");
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) { return Optional.empty(); }
			@Override public void delete(String jobId) { /* Nothing is stored, so there is nothing to delete. */ }
		};
		try (var s = session(12)) {
			var job = job(run(te(s, broken, registry), env(), "alice"));
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("failure", job.result().outcome);
			assertEquals("Export failed.", job.result().message);
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
		}
	}

	/** A row whose {@code name} cannot be read on an export worker thread. */
	public record Flaky(String id, String name) {
		@Override public String name() {
			if (Thread.currentThread().getName().startsWith("juneau-export-"))
				throw new IllegalStateException("boom");
			return name;
		}
	}

	@Test void c02_aQueryFailureWhilePagingFailsTheJob() throws Exception {
		var rows = new ArrayList<Flaky>();
		for (var i = 0; i < 12; i++)
			rows.add(new Flaky(f("r%03d", i), "n" + i));
		try (var s = InMemoryBeanQueryContext.create(Flaky.class).build().createSession().rows(rows).build()) {
			var job = job(run(te(s, store, registry), env(), "alice"));
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("failure", job.result().outcome);
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
		}
	}

	@Test void d01_aFullRegistryRefusesWith429AndFreesTheLimiterSlot() throws Exception {
		var full = new AsyncJobRegistry();
		for (var i = 0; i < AsyncJobRegistry.MAX_CONCURRENT_JOBS; i++)
			full.tryCreate().orElseThrow();
		try (var s = session(12)) {
			var te = te(s, store, full);
			assertEquals(429, run(te, env(), "alice").status());
			assertTrue(limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), "the lease was released");
		}
	}

	@Test void d02_aSaturatedWorkerPoolRefusesWith429AndCancelsTheJob() throws Exception {
		var gated = new GatedStore(store, false);
		var started = new ArrayList<AsyncJob>();
		try (var s = session(12)) {
			for (var i = 0; i < AsyncJobRegistry.MAX_CONCURRENT_JOBS; i++) {
				var reg = new AsyncJobRegistry();
				var r = run(te(s, gated, reg), env(), "user" + i);
				assertEquals(202, r.status());
				started.add(reg.get(jobId(r.body())).orElseThrow());
			}
			assertTrue(await(() -> gated.waiting.get() == AsyncJobRegistry.MAX_CONCURRENT_JOBS, WAIT));
			var extra = new AsyncJobRegistry();
			assertEquals(429, run(te(s, gated, extra), env(), "overflow").status());
			assertTrue(limiter.tryAcquire("overflow", "orders").map(l -> { l.close(); return true; }).orElse(false));
			gated.release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("user0", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			// Let every worker finish writing before the temp directory is closed.
			for (var j : started)
				assertTrue(await(j::isTerminal, WAIT));
		}
	}

	@Test void e01_aNullPrincipalExportIsDownloadableOnlyWithoutAPrincipal() throws Exception {
		try (var s = session(12)) {
			var job = job(run(te(s, store, registry), env(), null));
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("success", job.result().outcome);
			assertEquals(200, get(AsyncJobsMixin.downloadPath(job.id()), null).status());
			assertEquals(404, get(AsyncJobsMixin.downloadPath(job.id()), "bob").status());
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// f) Stopping a job at each checkpoint
	//------------------------------------------------------------------------------------------------------------------

	/** A row whose {@code name} waits on {@code hold} the first time an export worker reads it. */
	public record Slow(String id, String name) {
		static volatile CountDownLatch hold;
		static final AtomicInteger ENTERED = new AtomicInteger();

		@Override public String name() {
			var h = hold;
			if (h != null && Thread.currentThread().getName().startsWith("juneau-export-") && ENTERED.getAndIncrement() == 0) {
				try {
					h.await(30, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			return name;
		}
	}

	private static TableSpec bigSpec() {
		return TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.exportAsyncAbove(5).exportMaxRows(5000).columns(Column.create("id"), Column.create("name")).ribbon(List.of(RibbonItem.export()));
	}

	/** Runs a job that holds on its first page, settles it as the test asks, then lets it continue. */
	private void settleWhileReadingFirstPage(int rows, Clock clock) throws Exception {
		var data = new ArrayList<Slow>();
		for (var i = 0; i < rows; i++)
			data.add(new Slow(f("r%05d", i), "n" + i));
		var latch = new CountDownLatch(1);
		Slow.ENTERED.set(0);
		Slow.hold = latch;
		try (var s = InMemoryBeanQueryContext.create(Slow.class).build().createSession().rows(data).build()) {
			serve(registry, store);
			var te = TableExport.of(s, bigSpec()).store(store).registry(registry).limiter(limiter).clock(clock);
			var job = job(run(te, env(), "alice"));
			assertTrue(await(() -> Slow.ENTERED.get() > 0, WAIT));
			job.cancel();
			latch.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(job.result().outcome.startsWith("cancelled"), job.result().outcome);
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
		} finally {
			Slow.hold = null;
		}
	}

	@Test void f01_aCancelledJobStopsBeforeTheNextPage() throws Exception {
		settleWhileReadingFirstPage(1500, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
	}

	@Test void f02_aCancelledJobStopsAtTheProgressReport() throws Exception {
		settleWhileReadingFirstPage(12, Clock.systemUTC());
	}

	/** A store whose {@code create} waits for a latch, then either delegates or fails. */
	private static ExportArtifactStore gatedCreate(ExportArtifactStore delegate, CountDownLatch release, AtomicInteger waiting, boolean fail) {
		return new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				waiting.incrementAndGet();
				try {
					release.await(30, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				if (fail)
					throw new IOException("store unavailable");
				return delegate.create(jobId, filename, contentType, owner);
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) { return delegate.open(jobId, owner); }
			@Override public void delete(String jobId) { delegate.delete(jobId); }
		};
	}

	@Test void f03_aJobCancelledBeforeItsFileOpensProducesNothing() throws Exception {
		var release = new CountDownLatch(1);
		var waiting = new AtomicInteger();
		var gated = gatedCreate(store, release, waiting, false);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> waiting.get() == 1, WAIT));
			job.cancel();
			release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
			assertTrue(job.result().outcome.startsWith("cancelled"), job.result().outcome);
		}
	}

	@Test void f04_aStoreFailureAfterTheJobSettledKeepsTheSettledResult() throws Exception {
		var release = new CountDownLatch(1);
		var waiting = new AtomicInteger();
		var gated = gatedCreate(store, release, waiting, true);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> waiting.get() == 1, WAIT));
			job.cancel();
			release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(job.result().outcome.startsWith("cancelled"), job.result().outcome);
		}
	}

	@Test void f05_aLargeExportWithARegistryButNoStoreFailsLoudly() throws Exception {
		try (var s = session(12)) {
			var te = TableExport.of(s, spec()).registry(registry).limiter(limiter);
			assertEquals(500, run(te, env(), "alice").status());
			assertTrue(limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), "the lease was released");
		}
	}

	//------------------------------------------------------------------------------------------------------------------
	// g) Publication, shared admission, interrupt on settle
	//------------------------------------------------------------------------------------------------------------------

	@Test void g01_theFileIsNotDownloadableUntilTheJobHasFinishedWritingIt() throws Exception {
		var gated = new GatedStore(store, true);
		try (var s = session(12)) {
			var job = job(run(te(s, gated, registry), env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			assertEquals(404, get(AsyncJobsMixin.downloadPath(job.id()), "alice").status());
			gated.release.countDown();
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals(200, get(AsyncJobsMixin.downloadPath(job.id()), "alice").status());
		}
	}

	@Test void g02_aFailedExportLeavesNoDownloadBehind() throws Exception {
		var rows = new ArrayList<Flaky>();
		for (var i = 0; i < 12; i++)
			rows.add(new Flaky(f("r%03d", i), "n" + i));
		try (var s = InMemoryBeanQueryContext.create(Flaky.class).build().createSession().rows(rows).build()) {
			var job = job(run(te(s, store, registry), env(), "alice"));
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals(404, get(AsyncJobsMixin.downloadPath(job.id()), "alice").status());
			assertFalse(store.hasPartial());
		}
	}

	@Test void g03_exportsFromSeparateInstancesShareTheDefaultAdmissionLimit() throws Exception {
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			te(s, gated, registry);   // serves the registry and store for the download endpoint
			var first = TableExport.of(s, spec()).store(gated).registry(registry);
			var second = TableExport.of(s, spec()).store(gated).registry(registry);
			var job = job(run(first, env(), "shared-default-user"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			assertEquals(429, run(second, env(), "shared-default-user").status());
			gated.release.countDown();
			assertTrue(await(job::isTerminal, WAIT));
		}
	}

	@Test void g04_aRefusedExportDoesNotRunItsRowCountFirst() throws Exception {
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var te = te(s, gated, registry);
			var job = job(run(te, env(), "alice"));
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			var badEnv = envelope("csv", List.of("nope"), new DataTablesRequest().setColumns(new ArrayList<>()));
			assertEquals(429, run(te, badEnv, "alice").status(), "the busy answer comes before the envelope is examined");
			gated.release.countDown();
			assertTrue(await(job::isTerminal, WAIT));
		}
	}

	@Test void g05_cancellingAJobInterruptsAWorkerBlockedInTheDataSource() throws Exception {
		var data = new ArrayList<Slow>();
		for (var i = 0; i < 12; i++)
			data.add(new Slow(f("r%03d", i), "n" + i));
		Slow.hold = new CountDownLatch(1);
		Slow.ENTERED.set(0);
		try (var s = InMemoryBeanQueryContext.create(Slow.class).build().createSession().rows(data).build()) {
			var job = job(run(te(s, store, registry), env(), "alice"));
			assertTrue(await(() -> Slow.ENTERED.get() >= 1, WAIT));
			job.cancel();
			// The hold latch is never released: only the interrupt can free the worker (its wait would otherwise run 30 seconds).
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), Duration.ofSeconds(10)));
			assertTrue(job.result().outcome.startsWith("cancelled"), job.result().outcome);
		} finally {
			Slow.hold = null;
		}
	}

	// ---- h: registry timeout, output ceiling and logging with a real export job ----

	/** A clock that stands still until moved. */
	private static final class StepClock extends Clock {
		private volatile Instant now = Instant.parse("2026-12-21T10:00:00Z");
		void advance(Duration d) { now = now.plus(d); }
		@Override public Instant instant() { return now; }
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId z) { return this; }
	}

	@Test void h01_aRegistryTimeoutStopsTheExportAndLeavesNoDownload() throws Exception {
		var clock = new StepClock();
		var reg = new AsyncJobRegistry(clock, Duration.ofSeconds(120), AsyncJobRegistry.MAX_OUTPUT_BYTES, AsyncJobRegistry.MAX_SUBSCRIBERS_PER_JOB, null);
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var id = jobId(run(te(s, gated, reg), env(), "alice").body());
			var job = reg.get(id).orElseThrow();
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			clock.advance(Duration.ofSeconds(121));
			reg.sweepTimeouts();
			assertTrue(job.isTerminal());
			assertEquals("unknown", job.result().outcome);
			gated.release.countDown();
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(await(() -> {
				try { return files() == 0; } catch (IOException e) { return false; }
			}, WAIT));
			assertTrue(store.open(id, "alice").isEmpty());
		}
	}

	@Test void h02_theOutputCeilingEndsTheExportWithoutADownload() throws Exception {
		var reg = new AsyncJobRegistry(Clock.systemUTC(), Duration.ofSeconds(120), 5, AsyncJobRegistry.MAX_SUBSCRIBERS_PER_JOB, null);
		try (var s = session(12)) {
			var id = jobId(run(te(s, store, reg), env(), "alice").body());
			var job = reg.get(id).orElseThrow();
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("failure", job.result().outcome);
			assertEquals("app:output-limit-exceeded", job.result().message);
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertTrue(store.open(id, "alice").isEmpty());
		}
	}

	@Test void h03_theCapabilityIdIsNeverLogged() throws Exception {
		var records = new CopyOnWriteArrayList<LogRecord>();
		var handler = new Handler() {
			@Override public void publish(LogRecord r) { records.add(r); }
			@Override public void flush() { /* Nothing buffered. */ }
			@Override public void close() { /* Nothing to release. */ }
		};
		var logger = Logger.getLogger("org.apache.juneau.console.views");
		var oldLevel = logger.getLevel();
		logger.setLevel(Level.ALL);
		logger.addHandler(handler);
		var broken = new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				throw new IOException("disk exploded");
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) { return Optional.empty(); }
			@Override public void delete(String jobId) { /* Nothing is stored. */ }
		};
		try (var s = session(12)) {
			var job = job(run(te(s, broken, registry), env(), "alice"));
			assertTrue(await(job::isTerminal, WAIT));
			assertTrue(await(() -> limiter.tryAcquire("alice", "orders").map(l -> { l.close(); return true; }).orElse(false), WAIT));
			assertFalse(records.isEmpty(), "the failure was logged");
			for (var r : records) {
				var text = new StringBuilder(String.valueOf(r.getMessage()));
				for (var p : r.getParameters() == null ? new Object[0] : r.getParameters())
					text.append(p);
				for (var t = r.getThrown(); t != null; t = t.getCause())
					text.append(t.getMessage());
				assertFalse(text.toString().contains(job.id()), "a log record carried the capability id");
			}
		} finally {
			logger.removeHandler(handler);
			logger.setLevel(oldLevel);
		}
	}

	@Test void h01_theColumnsAreSnapshottedWhenTheExportIsPlanned() throws Exception {
		var latch = new CountDownLatch(1);
		var entered = new AtomicInteger();
		ExportArtifactStore blocking = new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				entered.incrementAndGet();
				try {
					latch.await(30, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return store.create(jobId, filename, contentType, owner);
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) { return store.open(jobId, owner); }
			@Override public void delete(String jobId) { store.delete(jobId); }
		};
		var name = Column.create("name").label("Name");
		var live = TableSpec.create("orders").dataUrl("/q").dataMode(TableSpec.DataMode.SERVER).rowIdField("id").exportUrl("/e")
			.exportAsyncAbove(5).exportMaxRows(1000).columns(Column.create("id"), name).ribbon(List.of(RibbonItem.export()));
		try (var s = session(12)) {
			serve(registry, blocking);
			var job = job(run(TableExport.of(s, live).store(blocking).registry(registry).limiter(limiter), env(), "alice"));
			assertTrue(await(() -> entered.get() == 1, WAIT));
			// The shared spec changes after planning but before the job writes; the file keeps the planned label and format.
			name.label("Changed").exportFormat(ExportFormat.defaultFor(String.class));
			latch.countDown();
			assertTrue(await(job::isTerminal, WAIT));
			assertEquals("success", job.result().outcome);
			assertEquals("id,Name", get(AsyncJobsMixin.downloadPath(job.id()), "alice").body().lines().findFirst().orElseThrow());
		}
	}

	// ---- i: size estimate (rows x columns x average cell bytes) chooses the path ----

	private static ExportRequest envFor(List<String> columns) {
		var cols = new ArrayList<DataTablesRequest.Column>();
		for (var c : ALL)
			cols.add(new DataTablesRequest.Column().setData(c));
		return envelope("csv", columns, new DataTablesRequest().setColumns(cols).setStart(0).setLength(25));
	}

	@Test void i01_aWideExportWithFewRowsGoesToTheBackground() throws Exception {
		// 3 rows (under the 5-row threshold) x 2 columns x 16 bytes = 96, over a 60-byte buffer.
		try (var s = session(3)) {
			var r = run(te(s, store, registry).syncBufferMax(60), envFor(ALL), "alice");
			assertEquals(202, r.status());
			assertTrue(await(job(r)::isTerminal, WAIT));
			assertEquals("success", job(r).result().outcome);
		}
	}

	@Test void i02_theSameRowsInANarrowExportStaySynchronous() throws Exception {
		// 3 rows x 1 column x 16 bytes = 48, within the same 60-byte buffer.
		try (var s = session(3)) {
			var r = run(te(s, store, registry).syncBufferMax(60), envFor(List.of("id")), "alice");
			assertEquals(200, r.status());
			assertEquals(4, r.body().lines().count());
		}
	}

	// ---- j: per-export timeout override ----

	@Test void j01_anExportTimeoutOverrideReplacesTheRegistryDefault() throws Exception {
		var clock = new StepClock();
		var reg = new AsyncJobRegistry(clock, Duration.ofSeconds(120), AsyncJobRegistry.MAX_OUTPUT_BYTES, AsyncJobRegistry.MAX_SUBSCRIBERS_PER_JOB, null);
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var id = jobId(run(te(s, gated, reg).timeout(Duration.ofSeconds(10)), env(), "alice").body());
			var job = reg.get(id).orElseThrow();
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			clock.advance(Duration.ofSeconds(11));
			reg.sweepTimeouts();
			assertTrue(job.isTerminal(), "the 10s override applies, though the registry default is 120s");
			assertEquals("unknown", job.result().outcome);
			gated.release.countDown();
		}
	}

	@Test void j02_withoutAnOverrideTheRegistryDefaultApplies() throws Exception {
		var clock = new StepClock();
		var reg = new AsyncJobRegistry(clock, Duration.ofSeconds(120), AsyncJobRegistry.MAX_OUTPUT_BYTES, AsyncJobRegistry.MAX_SUBSCRIBERS_PER_JOB, null);
		var gated = new GatedStore(store, false);
		try (var s = session(12)) {
			var id = jobId(run(te(s, gated, reg), env(), "alice").body());
			var job = reg.get(id).orElseThrow();
			assertTrue(await(() -> gated.waiting.get() == 1, WAIT));
			clock.advance(Duration.ofSeconds(11));
			reg.sweepTimeouts();
			assertFalse(job.isTerminal());
			gated.release.countDown();
			assertTrue(await(job::isTerminal, WAIT));
		}
	}

	@Test void j03_aNonPositiveExportTimeoutIsRejected() {
		try (var s = session(1)) {
			var te = TableExport.of(s, spec());
			var negative = Duration.ofSeconds(-1);
			assertThrows(IllegalArgumentException.class, () -> te.timeout(Duration.ZERO));
			assertThrows(IllegalArgumentException.class, () -> te.timeout(negative));
			assertSame(te, te.timeout(null));
		}
	}

	@Test void j04_theRegistryHonorsAPerJobTimeout() {
		var reg = new AsyncJobRegistry(Duration.ofSeconds(120));
		var shortJob = reg.tryCreateOwnedBy("alice", Duration.ofSeconds(5)).orElseThrow();
		var defaultJob = reg.tryCreateOwnedBy("alice", null).orElseThrow();
		assertTrue(shortJob.deadline().isBefore(defaultJob.deadline()));
		assertThrows(IllegalArgumentException.class, () -> reg.tryCreateOwnedBy("alice", Duration.ZERO));
		reg.close();
	}
}
