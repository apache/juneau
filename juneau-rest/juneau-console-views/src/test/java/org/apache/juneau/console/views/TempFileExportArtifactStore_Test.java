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
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.*;

import org.apache.juneau.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.*;

/** Temp-file artifact store: owner binding, expiry, size cap, key safety and reader safety. */
@SuppressWarnings({
	"resource" // Stores and streams are rooted in a JUnit temp directory that is deleted after each test.
})
class TempFileExportArtifactStore_Test extends TestBase {

	@TempDir Path dir;

	private static final class MutableClock extends Clock {
		final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-21T00:00:00Z"));
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId z) { return this; }
		@Override public Instant instant() { return now.get(); }
		void advance(Duration d) { now.updateAndGet(i -> i.plus(d)); }
	}

	private final MutableClock clock = new MutableClock();

	private TempFileExportArtifactStore store(long maxBytes) {
		return TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).maxBytes(maxBytes).clock(clock).sweepInterval(Duration.ZERO).build();
	}

	private static void pause(long millis) {
		var end = System.nanoTime() + millis * 1_000_000L;
		long left;
		while ((left = end - System.nanoTime()) > 0)
			LockSupport.parkNanos(left);
	}

	private static void createAndWrite(ExportArtifactStore s, String id) throws IOException {
		s.create(id, "f.csv", "text/csv", "u").write(1);
	}

	private static void put(ExportArtifactStore s, String id, String owner, String body) throws IOException {
		var out = s.create(id, "orders.csv", "text/csv; charset=UTF-8", owner);
		out.write(body.getBytes(StandardCharsets.UTF_8));
		out.commit();
	}

	private static String read(ExportArtifact a) throws IOException {
		try (var in = a.open()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private long fileCount() throws IOException {
		try (var files = Files.list(dir)) {
			return files.count();
		}
	}

	@Test void a01_roundTripForTheOwner() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "alice", "a,b\r\n");
		var a = s.open("job-1", "alice").orElseThrow();
		assertEquals("a,b\r\n", read(a));
		assertEquals(5, a.bytes());
		assertEquals("job-1", a.jobId());
		assertEquals("orders.csv", a.filename());
		assertEquals("text/csv; charset=UTF-8", a.contentType());
		assertEquals(clock.instant().plus(Duration.ofMinutes(15)), a.expiresAt());
	}

	@Test void a02_aSecondDownloadStillWorks() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "alice", "x");
		assertEquals("x", read(s.open("job-1", "alice").orElseThrow()));
		assertEquals("x", read(s.open("job-1", "alice").orElseThrow()));
	}

	@Test void a03_ttlRunsFromCompletionNotCreation() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		clock.advance(Duration.ofMinutes(10));
		out.commit();
		clock.advance(Duration.ofMinutes(10));
		assertTrue(s.open("job-1", "u").isPresent(), "20 minutes after creation but only 10 after completion");
	}

	@Test void a04_closingTheStreamTwiceIsHarmless() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(new byte[] { 1, 2, 3 }, 0, 3);
		out.close();
		out.close();
		out.commit();
		assertEquals(3, s.open("job-1", "u").orElseThrow().bytes());
	}

	@Test void a05_recreatingAnIdReplacesTheOldArtifact() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "first");
		put(s, "job-1", "u", "second");
		assertEquals("second", read(s.open("job-1", "u").orElseThrow()));
		assertEquals(1, fileCount());
	}

	@Test void b01_otherOwnerGetsEmptyNotAnError() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "alice", "x");
		assertTrue(s.open("job-1", "bob").isEmpty());
		assertTrue(s.open("job-1", null).isEmpty());
	}

	@Test void b02_nullOwnerArtifactOpensOnlyForANullRequester() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", null, "x");
		assertTrue(s.open("job-1", null).isPresent());
		assertTrue(s.open("job-1", "bob").isEmpty(), "a named principal never reads an unauthenticated artifact");
	}

	@Test void b03_unknownJobIdIsEmpty() {
		assertTrue(store(1 << 20).open("nope", "alice").isEmpty());
	}

	@Test void c01_expiresAfterTheTtlAndTheFileIsRemoved() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "alice", "x");
		clock.advance(Duration.ofMinutes(15).minusSeconds(1));
		assertTrue(s.open("job-1", "alice").isPresent());
		clock.advance(Duration.ofSeconds(2));
		assertTrue(s.open("job-1", "alice").isEmpty());
		assertEquals(0, fileCount());
	}

	@Test void c02_createSweepsExpiredArtifacts() throws Exception {
		var s = store(1 << 20);
		put(s, "old", "alice", "x");
		clock.advance(Duration.ofMinutes(16));
		put(s, "new", "alice", "y");
		assertEquals(1, fileCount());
	}

	@Test void d01_capEvictsOldestFirst() throws Exception {
		var s = store(10);
		put(s, "a", "u", "123456");
		clock.advance(Duration.ofSeconds(1));
		put(s, "b", "u", "123456");
		assertTrue(s.open("a", "u").isEmpty(), "oldest evicted to make room");
		assertTrue(s.open("b", "u").isPresent());
	}

	@Test void d02_singleArtifactOverTheCapFailsTheWriteAndLeavesNothing() throws Exception {
		var s = store(4);
		assertThrows(IOException.class, () -> put(s, "big", "u", "12345"));
		assertTrue(s.open("big", "u").isEmpty());
		assertEquals(0, fileCount());
		assertFalse(s.hasPartial());
	}

	@Test void d03_theCapAlsoCountsSingleByteWrites() throws Exception {
		var s = store(2);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		out.write(2);
		assertThrows(IOException.class, () -> out.write(3));
		assertEquals(0, fileCount());
	}

	@Test void d04_aTotalExactlyAtTheCapIsKept() throws Exception {
		var s = store(10);
		put(s, "a", "u", "12345");
		clock.advance(Duration.ofSeconds(1));
		put(s, "b", "u", "12345");
		assertTrue(s.open("a", "u").isPresent(), "10 bytes total is exactly at the cap");
		assertTrue(s.open("b", "u").isPresent());
	}

	@Test void e01_deleteRemovesTheArtifactAndIsIdempotent() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "x");
		s.delete("job-1");
		s.delete("job-1");
		assertTrue(s.open("job-1", "u").isEmpty());
	}

	@Test void e02_deleteRemovesAPartialWrite() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		assertTrue(s.hasPartial());
		s.delete("job-1");
		out.close();
		assertTrue(s.open("job-1", "u").isEmpty());
		assertEquals(0, fileCount());
		assertFalse(s.hasPartial());
	}

	@Test void e03_aPartialWriteIsNotOpenableUntilClosed() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		assertTrue(s.open("job-1", "u").isEmpty());
		out.close();
		assertTrue(s.open("job-1", "u").isEmpty(), "closing the bytes does not publish the file");
		out.commit();
		assertTrue(s.open("job-1", "u").isPresent());
		assertFalse(s.hasPartial());
	}

	@Test void e04_writingToADeletedPartialFails() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		s.delete("job-1");
		assertThrows(IOException.class, () -> out.write(1));
		assertThrows(IOException.class, () -> out.write(new byte[] { 1 }, 0, 1));
		out.close();
		assertEquals(0, fileCount());
	}

	@Test void f01_jobIdsThatCouldEscapeTheDirectoryAreRefused() {
		var s = store(1 << 20);
		for (var bad : new String[]{"../x", "a/b", "a\\b", "", ".", "..", "a\u0000b", "x".repeat(200), "a.b"}) {
			assertThrows(IllegalArgumentException.class, () -> s.create(bad, "f.csv", "text/csv", "u"), bad);
			assertTrue(s.open(bad, "u").isEmpty(), bad);
			assertDoesNotThrow(() -> s.delete(bad), bad);
		}
		assertTrue(s.open(null, "u").isEmpty());
		assertDoesNotThrow(() -> s.delete(null));
		assertThrows(IllegalArgumentException.class, () -> s.create(null, "f.csv", "text/csv", "u"));
	}

	@Test void f02_filenameNeverInfluencesTheOnDiskName() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "../../etc/passwd", "text/csv", "u");
		out.write(1);
		out.commit();
		try (var files = Files.walk(dir)) {
			assertTrue(files.allMatch(p -> p.startsWith(dir)));
		}
		assertEquals("../../etc/passwd", s.open("job-1", "u").orElseThrow().filename(), "stored as metadata only; the endpoint re-validates before it reaches a header");
	}

	@Test void g01_createWritesOnlyUnderTheConfiguredDirectory() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "x");
		assertTrue(fileCount() >= 1);
	}

	@Test void g02_aSweepDuringADownloadDoesNotRemoveTheFileUnderTheReader() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "alice", "hello");
		var artifact = s.open("job-1", "alice").orElseThrow();
		try (var in = artifact.open()) {
			clock.advance(Duration.ofMinutes(16));
			put(s, "job-2", "alice", "y");
			assertTrue(s.open("job-1", "alice").isEmpty(), "expired artifacts cannot be opened again");
			assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8), "the reader that already opened it finishes");
		}
		assertEquals(1, fileCount(), "the expired file is removed once its last reader closes");
	}

	@Test void g03_aNewStoreOnTheSameDirectorySweepsLeftoversFromAnEarlierProcess() throws Exception {
		Files.writeString(dir.resolve("juneau-export-old-job.part"), "x");
		Files.writeString(dir.resolve("juneau-export-older-job.dat"), "x");
		Files.writeString(dir.resolve("juneau-export-fresh-job.dat"), "x");
		Files.writeString(dir.resolve("unrelated.txt"), "keep");
		Files.setLastModifiedTime(dir.resolve("juneau-export-old-job.part"), FileTime.from(clock.instant().minus(Duration.ofHours(2))));
		Files.setLastModifiedTime(dir.resolve("juneau-export-older-job.dat"), FileTime.from(clock.instant().minus(Duration.ofHours(2))));
		Files.setLastModifiedTime(dir.resolve("juneau-export-fresh-job.dat"), FileTime.from(clock.instant()));
		Files.setLastModifiedTime(dir.resolve("unrelated.txt"), FileTime.from(clock.instant().minus(Duration.ofHours(2))));
		store(1 << 20);
		try (var files = Files.list(dir)) {
			var names = new TreeSet<>(files.map(p -> p.getFileName().toString()).toList());
			assertEquals(new TreeSet<>(List.of("juneau-export-fresh-job.dat", "unrelated.txt")), names);
		}
	}

	@Test void g04_aScheduledSweepRemovesExpiredFilesWithoutAnyRequest() throws Exception {
		try (var s = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ofMillis(50)).build()) {
			put(s, "job-1", "u", "x");
			clock.advance(Duration.ofMinutes(16));
			var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			long left;
			do {
				left = fileCount();
				if (left == 0)
					break;
				pause(10);
			} while (System.nanoTime() < deadline);
			assertEquals(0, left);
		}
	}

	@Test void g05_aScheduledSweepAlsoRemovesOrphanedFiles() throws Exception {
		try (var s = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ofMillis(50)).build()) {
			var orphan = dir.resolve("juneau-export-late-job.dat");
			Files.writeString(orphan, "x");
			Files.setLastModifiedTime(orphan, FileTime.from(clock.instant().minus(Duration.ofHours(1))));
			var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (Files.exists(orphan) && System.nanoTime() < deadline)
				pause(10);
			assertFalse(Files.exists(orphan));
		}
	}

	@Test void h01_defaultsUseAStableTempDirectory() throws Exception {
		var jobId = "default-dir-job-" + UUID.randomUUID();   // The default directory is shared by the whole machine.
		try (var s = TempFileExportArtifactStore.create().sweepInterval(Duration.ZERO).build()) {
			put(s, jobId, "u", "x");
			assertTrue(s.open(jobId, "u").isPresent());
			s.delete(jobId);
		}
		assertTrue(Files.isDirectory(Path.of(System.getProperty("java.io.tmpdir"), "juneau-export")));
	}

	@Test void h02_builderRejectsBadSettings() {
		var builder1 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder1.ttl(Duration.ZERO));
		var builder2 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder2.ttl(null));
		var builder3 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder3.maxBytes(0));
		var builder4 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder4.dir(null));
		var builder5 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder5.clock(null));
		var builder6 = TempFileExportArtifactStore.create();
		var negative = Duration.ofSeconds(-1);
		assertThrows(IllegalArgumentException.class, () -> builder6.sweepInterval(negative));
	}

	@Test void h03_buildFailsWhenTheDirectoryCannotBeCreated() throws Exception {
		var file = dir.resolve("a-file");
		Files.writeString(file, "x");
		var b = TempFileExportArtifactStore.create().dir(file.resolve("child"));
		assertThrows(UncheckedIOException.class, b::build);
	}

	@Test void h04_artifactFactoryCarriesItsMetadata() throws Exception {
		var exp = clock.instant();
		var a = ExportArtifact.of("j", "f.csv", "text/csv", 3, exp, () -> new ByteArrayInputStream(new byte[] { 1, 2, 3 }));
		assertEquals("j", a.jobId());
		assertEquals(3, a.bytes());
		assertEquals(exp, a.expiresAt());
		try (var in = a.open()) {
			assertEquals(3, in.readAllBytes().length);
		}
	}

	@Test void a06_writingAfterTheStreamIsClosedFailsAndFlushIsHarmless() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		out.close();
		assertThrows(IOException.class, () -> out.write(2));
		assertDoesNotThrow(out::flush);
		out.commit();
		assertEquals(1, s.open("job-1", "u").orElseThrow().bytes());
	}

	@Test void a07_closingAReplacedStreamLeavesTheNewArtifactAlone() throws Exception {
		var s = store(1 << 20);
		var first = s.create("job-1", "f.csv", "text/csv", "u");
		first.write(1);
		var second = s.create("job-1", "f.csv", "text/csv", "u");
		first.close();
		second.write("new".getBytes(StandardCharsets.UTF_8));
		second.commit();
		assertEquals("new", read(s.open("job-1", "u").orElseThrow()));
	}

	@Test void a08_aStoreFailureWhenFinishingRemovesTheArtifact() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		Files.delete(dir.resolve("juneau-export-job-1.part"));
		assertThrows(IOException.class, out::commit);
		assertTrue(s.open("job-1", "u").isEmpty());
		assertFalse(s.hasPartial());
	}

	@Test void d05_unfinishedArtifactsAreNotEvictedByTheCap() throws Exception {
		var s = store(10);
		put(s, "a", "u", "123456");
		var pending = s.create("c", "f.csv", "text/csv", "u");
		pending.write(1);
		clock.advance(Duration.ofSeconds(1));
		put(s, "b", "u", "123456");
		assertTrue(s.open("a", "u").isEmpty());
		assertTrue(s.open("b", "u").isPresent());
		pending.commit();
		assertTrue(s.open("c", "u").isPresent());
	}

	@Test void e05_deleteToleratesAnUndeletableLeftover() throws Exception {
		var s = store(1 << 20);
		var blocker = Files.createDirectory(dir.resolve("juneau-export-job-1.dat"));
		Files.writeString(blocker.resolve("inner"), "x");
		assertDoesNotThrow(() -> s.delete("job-1"));
		assertTrue(Files.isDirectory(blocker));
	}

	@Test void g06_aReaderOpenedAfterDeleteIsRefused() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "x");
		var artifact = s.open("job-1", "u").orElseThrow();
		s.delete("job-1");
		assertThrows(NoSuchFileException.class, artifact::open);
	}

	@Test void g07_aReaderOpenedWhenTheFileIsGoneFailsCleanly() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "x");
		var artifact = s.open("job-1", "u").orElseThrow();
		Files.delete(dir.resolve("juneau-export-job-1.dat"));
		assertThrows(IOException.class, artifact::open);
		s.delete("job-1");
		assertTrue(s.open("job-1", "u").isEmpty());
	}

	@Test void g08_closingAReaderTwiceIsHarmless() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "x");
		var in = s.open("job-1", "u").orElseThrow().open();
		in.close();
		assertDoesNotThrow(in::close);
		s.delete("job-1");
		assertEquals(0, fileCount());
	}

	@Test void g09_aReplacedArtifactKeepsItsNewFileWhenTheOldReaderCloses() throws Exception {
		var s = store(1 << 20);
		put(s, "job-1", "u", "old");
		var in = s.open("job-1", "u").orElseThrow().open();
		put(s, "job-1", "u", "newer");
		in.close();
		assertEquals("newer", read(s.open("job-1", "u").orElseThrow()));
	}

	@Test void g10_aSweepOfAMissingDirectoryIsBestEffort() throws Exception {
		var sub = dir.resolve("gone");
		try (var s = TempFileExportArtifactStore.create().dir(sub).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ofMillis(20)).build()) {
			Files.delete(sub);
			pause(200);
			assertFalse(s.hasPartial());
		}
	}

	@Test void g11_aScheduledSweepKeepsFilesOfAnArtifactStillBeingWritten() throws Exception {
		try (var s = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ofMillis(20)).build()) {
			var out = s.create("job-1", "f.csv", "text/csv", "u");
			out.write(1);
			Files.setLastModifiedTime(dir.resolve("juneau-export-job-1.part"), FileTime.from(clock.instant().minus(Duration.ofHours(2))));
			pause(200);
			assertTrue(Files.exists(dir.resolve("juneau-export-job-1.part")));
			out.commit();
			assertTrue(s.open("job-1", "u").isPresent());
		}
	}

	@Test void g12_aFailingSweepDoesNotStopTheTimer() throws Exception {
		var broken = new AtomicBoolean();
		var flaky = new Clock() {
			@Override public ZoneId getZone() { return ZoneOffset.UTC; }
			@Override public Clock withZone(ZoneId z) { return this; }
			@Override public Instant instant() {
				if (broken.get() && eq("juneau-export-sweep", Thread.currentThread().getName()))
					throw new IllegalStateException("clock unavailable");
				return clock.instant();
			}
		};
		try (var s = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(flaky).sweepInterval(Duration.ofMillis(20)).build()) {
			put(s, "job-1", "u", "x");
			broken.set(true);
			pause(150);
			broken.set(false);
			clock.advance(Duration.ofHours(2));
			var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (fileCount() > 0 && System.nanoTime() < deadline)
				pause(10);
			assertEquals(0, fileCount());
		}
	}

	@Test void h05_buildCreatesAMissingDirectory() {
		var sub = dir.resolve("made").resolve("here");
		store0(sub);
		assertTrue(Files.isDirectory(sub));
	}

	private void store0(Path sub) {
		TempFileExportArtifactStore.create().dir(sub).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ZERO).build().close();
	}

	@Test void h06_builderRejectsANullSweepIntervalAndNegativeTtl() {
		var builder1 = TempFileExportArtifactStore.create();
		assertThrows(IllegalArgumentException.class, () -> builder1.sweepInterval(null));
		var builder2 = TempFileExportArtifactStore.create();
		var negative = Duration.ofSeconds(-1);
		assertThrows(IllegalArgumentException.class, () -> builder2.ttl(negative));
	}

	//------------------------------------------------------------------------------------------------------------------
	// Commit / abort, aggregate cap, directory safety, orphan scope
	//------------------------------------------------------------------------------------------------------------------

	@Test void i01_closingWithoutCommitPublishesNothing() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(new byte[] { 1, 2, 3 });
		out.close();
		assertTrue(s.open("job-1", "u").isEmpty());
		assertTrue(s.hasPartial());
	}

	@Test void i02_abortRemovesThePartialAndNothingIsPublished() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(new byte[] { 1, 2, 3 });
		out.abort();
		assertTrue(s.open("job-1", "u").isEmpty());
		assertFalse(s.hasPartial());
		assertEquals(0, fileCount());
		assertEquals(0, s.usedBytes());
		assertThrows(IOException.class, out::commit);
	}

	@Test void i03_abortAfterCommitKeepsTheArtifact() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		out.commit();
		out.abort();
		assertTrue(s.open("job-1", "u").isPresent());
	}

	@Test void i04_commitIsIdempotent() throws Exception {
		var s = store(1 << 20);
		var out = s.create("job-1", "f.csv", "text/csv", "u");
		out.write(1);
		out.commit();
		assertDoesNotThrow(out::commit);
		assertEquals(1, s.usedBytes());
	}

	@Test void j01_bytesBeingWrittenCountTowardTheCapAcrossArtifacts() throws Exception {
		var s = store(10);
		var a = s.create("a", "f.csv", "text/csv", "u");
		var b = s.create("b", "f.csv", "text/csv", "u");
		a.write(new byte[6]);
		assertThrows(IOException.class, () -> b.write(new byte[6]), "6 + 6 in flight is over the 10 byte cap");
		assertEquals(6, s.usedBytes());
		a.commit();
		assertTrue(s.open("a", "u").isPresent(), "the first writer is unaffected by the second one failing");
		assertEquals(6, s.usedBytes());
	}

	@Test void j02_aRemovedFileStillHeldByAReaderStillCounts() throws Exception {
		var s = store(10);
		put(s, "a", "u", "123456");
		var in = s.open("a", "u").orElseThrow().open();
		s.delete("a");
		assertEquals(6, s.usedBytes());
		in.close();
		assertEquals(0, s.usedBytes());
	}

	@Test void k01_aLinkInsteadOfADirectoryIsRefused() throws Exception {
		var target = Files.createDirectory(dir.resolve("real"));
		var link = dir.resolve("link");
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException e) {
			assumeTrue(false, "This platform cannot make links.");
		}
		assertThrows(UncheckedIOException.class, () -> store0(link));
	}

	@Test void k02_aDirectoryOthersCanWriteIsTightenedToTheOwner() throws Exception {
		if (! FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
			return;
		var wide = Files.createDirectory(dir.resolve("wide"));
		Files.setPosixFilePermissions(wide, PosixFilePermissions.fromString("rwxrwxrwx"));
		store0(wide);
		assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(wide));
	}

	@Test void k03_aNewFileNeverReplacesOneAlreadyAtThatPath() throws Exception {
		var s = store(1 << 20);
		var planted = dir.resolve("juneau-export-job-1.part");
		Files.writeString(planted, "planted");
		Files.delete(planted);
		var target = dir.resolve("elsewhere.txt");
		Files.writeString(target, "keep");
		try {
			Files.createSymbolicLink(planted, target);
		} catch (UnsupportedOperationException e) {
			assumeTrue(false, "This platform cannot make links.");
		}
		assertThrows(IOException.class, () -> createAndWrite(s, "job-1"));
		assertEquals("keep", Files.readString(target), "the file behind the link is untouched");
	}

	@Test void l01_theOrphanSweepOnlyTouchesFilesNamedLikeTheStoresOwn() throws Exception {
		var old = FileTime.from(clock.instant().minus(Duration.ofHours(2)));
		for (var name : List.of("report.dat", "other.part", "juneau-export-.dat", "juneau-export-a.b.dat", "juneau-export-job-1.txt")) {
			Files.writeString(dir.resolve(name), "x");
			Files.setLastModifiedTime(dir.resolve(name), old);
		}
		var inner = Files.createDirectory(dir.resolve("juneau-export-dir.dat"));
		Files.setLastModifiedTime(inner, old);
		store(1 << 20);
		try (var files = Files.list(dir)) {
			assertEquals(6, files.count(), "none of these match the store's own file shape, or they are not regular files");
		}
	}

	@Test void l02_aReaderOpenFileSurvivesTheOrphanSweepAfterDelete() throws Exception {
		try (var s = TempFileExportArtifactStore.create().dir(dir).ttl(Duration.ofMinutes(15)).clock(clock).sweepInterval(Duration.ofMillis(20)).build()) {
			put(s, "job-1", "u", "payload");
			var in = s.open("job-1", "u").orElseThrow().open();
			s.delete("job-1");
			clock.advance(Duration.ofHours(2));
			pause(150);
			assertEquals("payload", new String(in.readAllBytes(), StandardCharsets.UTF_8));
			in.close();
		}
	}

	@Test void l03_aMissingFileOnOpenDoesNotNameTheId() throws Exception {
		var s = store(1 << 20);
		put(s, "secret-job-id", "u", "x");
		var artifact = s.open("secret-job-id", "u").orElseThrow();
		Files.delete(dir.resolve("juneau-export-secret-job-id.dat"));   // The entry stays live, so open() reaches the file system.
		var e = assertThrows(NoSuchFileException.class, artifact::open);
		assertFalse(String.valueOf(e.getMessage()).contains("secret-job-id"));
		assertFalse(String.valueOf(e.getFile()).contains("secret-job-id"));
	}
}
