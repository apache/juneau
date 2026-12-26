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

import static org.apache.juneau.console.views.ExportHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/** The {@code GET /juneau-jobs/{jobId}/download} endpoint of {@link AsyncJobsMixin}. */
@SuppressWarnings({
	"resource" // the store and its streams are test fixtures closed by the test
})
class AsyncJobsMixinDownload_Test extends TestBase {

	private static final class MutableClock extends Clock {
		final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-21T00:00:00Z"));
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId z) { return this; }
		@Override public Instant instant() { return now.get(); }
		void advance(Duration d) { now.updateAndGet(i -> i.plus(d)); }
	}

	@TempDir Path dir;

	private final MutableClock clock = new MutableClock();
	private TempFileExportArtifactStore store;

	@BeforeEach void setUp() {
		store = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ZERO).build();
		serve(new AsyncJobRegistry(), store);
	}

	private void put(String id, String filename, String contentType, String owner, String body) throws IOException {
		var out = store.create(id, filename, contentType, owner);
		out.write(body.getBytes(StandardCharsets.UTF_8));
		out.commit();
	}

	@Test void a01_theOwnerDownloadsTheFileWithTheHardenedHeaders() throws Exception {
		put("job-1", "orders-1.csv", "text/csv; charset=UTF-8", "alice", "a,b\r\n1,2\r\n");
		var r = get(AsyncJobsMixin.downloadPath("job-1"), "alice");
		assertEquals(200, r.status());
		assertEquals("a,b\r\n1,2\r\n", r.body());
		assertTrue(r.header("Content-Type").startsWith("text/csv"), r.header("Content-Type"));
		assertEquals("attachment; filename=\"orders-1.csv\"; filename*=UTF-8''orders-1.csv", r.header("Content-Disposition"));
		assertEquals("private, no-store", r.header("Cache-Control"));
		assertEquals("nosniff", r.header("X-Content-Type-Options"));
		assertEquals("10", r.header("Content-Length"));
	}

	@Test void a02_unknownForeignAndAnonymousRequestsAllGet404() throws Exception {
		put("job-1", "o.csv", "text/csv; charset=UTF-8", "alice", "x");
		assertEquals(404, get(AsyncJobsMixin.downloadPath("nope"), "alice").status());
		assertEquals(404, get(AsyncJobsMixin.downloadPath("job-1"), "bob").status());
		assertEquals(404, get(AsyncJobsMixin.downloadPath("job-1"), null).status());
		assertEquals("", get(AsyncJobsMixin.downloadPath("job-1"), "bob").body());
	}

	@Test void b01_anExpiredFileIs404() throws Exception {
		put("job-1", "o.csv", "text/csv; charset=UTF-8", "alice", "x");
		clock.advance(Duration.ofMinutes(16));
		assertEquals(404, get(AsyncJobsMixin.downloadPath("job-1"), "alice").status());
	}

	@Test void b02_aFileWithoutAnOwnerOpensOnlyForARequestWithoutAPrincipal() throws Exception {
		put("job-1", "o.csv", "text/csv; charset=UTF-8", null, "x");
		assertEquals(200, get(AsyncJobsMixin.downloadPath("job-1"), null).status());
		assertEquals(404, get(AsyncJobsMixin.downloadPath("job-1"), "alice").status());
	}

	@Test void c01_aStoredFilenameWithControlCharactersFallsBackToAGenericName() throws Exception {
		put("job-1", "bad\r\nX-Extra: 1.csv", "text/csv; charset=UTF-8", "alice", "x");
		var r = get(AsyncJobsMixin.downloadPath("job-1"), "alice");
		assertEquals(200, r.status());
		assertEquals("attachment; filename=\"export.csv\"; filename*=UTF-8''export.csv", r.header("Content-Disposition"));
	}

	@Test void c02_anUnrecognizedContentTypeIsServedAsOctetStream() throws Exception {
		put("job-1", "o.dat", "text/html", "alice", "<b>x</b>");
		var r = get(AsyncJobsMixin.downloadPath("job-1"), "alice");
		assertEquals(200, r.status());
		assertTrue(r.header("Content-Type").startsWith("application/octet-stream"), r.header("Content-Type"));
		assertEquals("attachment; filename=\"o.dat\"; filename*=UTF-8''o.dat", r.header("Content-Disposition"));
		put("job-2", "bad name", "text/html", "alice", "x");
		assertEquals("attachment; filename=\"export.bin\"; filename*=UTF-8''export.bin", get(AsyncJobsMixin.downloadPath("job-2"), "alice").header("Content-Disposition"));
	}

	@Test void d01_downloadDoesNotNeedTheJobToStillBeInTheRegistry() throws Exception {
		put("0123", "o.csv", "text/csv; charset=UTF-8", "alice", "x");
		assertEquals(200, get(AsyncJobsMixin.downloadPath("0123"), "alice").status());
	}

	@Test void d02_aReaderAlreadyOpenFinishesEvenIfTheFileExpiresMidTransfer() throws Exception {
		put("job-1", "o.csv", "text/csv; charset=UTF-8", "alice", "payload");
		var delegate = store;
		serve(new AsyncJobRegistry(), new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				return delegate.create(jobId, filename, contentType, owner);
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) {
				return delegate.open(jobId, owner).map(a -> ExportArtifact.of(a.jobId(), a.filename(), a.contentType(), a.bytes(), a.expiresAt(), () -> {
					var in = a.open();
					return new FilterInputStream(in) {
						boolean swept;
						@Override public int read(byte[] b, int off, int len) throws IOException {
							if (! swept) {
								swept = true;
								clock.advance(Duration.ofMinutes(16));
								delegate.open("job-1", "alice");   // triggers the expiry sweep while this reader is open
							}
							return super.read(b, off, len);
						}
					};
				}));
			}
			@Override public void delete(String jobId) { delegate.delete(jobId); }
		});
		var r = get(AsyncJobsMixin.downloadPath("job-1"), "alice");
		assertEquals(200, r.status());
		assertEquals("payload", r.body());
	}

	@Test void e01_theDefaultStoreIsSharedAndEmpty() {
		var mixin = (AsyncJobsMixin)() -> null;
		assertNotNull(mixin.exportArtifactStore());
		assertSame(mixin.exportArtifactStore(), mixin.exportArtifactStore());
		assertTrue(mixin.exportArtifactStore().open("nothing-here", null).isEmpty());
	}

	@Test void e02_paths() {
		assertEquals("/juneau-jobs/abc/download", AsyncJobsMixin.downloadPath("abc"));
		assertEquals("/juneau-jobs/{jobId}/download", AsyncJobsMixin.DOWNLOAD_PATH);
	}

	@Test void e01_aFileThatVanishesBetweenLookupAndOpenIs404WithNoPartialHeaders() throws Exception {
		put("job-1", "o.csv", "text/csv; charset=UTF-8", "alice", "payload");
		var delegate = store;
		serve(new AsyncJobRegistry(), new ExportArtifactStore() {
			@Override public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
				return delegate.create(jobId, filename, contentType, owner);
			}
			@Override public Optional<ExportArtifact> open(String jobId, String owner) {
				return delegate.open(jobId, owner).map(a -> ExportArtifact.of(a.jobId(), a.filename(), a.contentType(), a.bytes(), a.expiresAt(), () -> {
					delegate.delete(jobId);   // the file goes away after the lookup, before the bytes are opened
					throw new NoSuchFileException("gone");
				}));
			}
			@Override public void delete(String jobId) { delegate.delete(jobId); }
		});
		var r = get(AsyncJobsMixin.downloadPath("job-1"), "alice");
		assertEquals(404, r.status());
		assertNull(r.header("Content-Disposition"));
		assertEquals("", r.body());
	}
}
