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

import static java.nio.file.LinkOption.*;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;
import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;

/**
 * Default {@link ExportArtifactStore}: finished exports live as files in one directory on the local disk.
 *
 * <p>
 * Files are named from the job id only (<c>juneau-export-&lt;jobId&gt;.part</c> while writing,
 * <c>juneau-export-&lt;jobId&gt;.dat</c> once published); the download filename is kept as metadata and never reaches the
 * file system.  The job id must match <c>[A-Za-z0-9_-]{1,100}</c>.  Only files with that exact name shape are ever
 * removed by the orphan sweep, so a directory shared with other files loses none of them.
 *
 * <p>
 * The directory must be a real directory (not a symbolic link) owned by the current user; a wider permission mask is
 * tightened to owner-only on POSIX systems.  Files are created with {@code CREATE_NEW}, so an existing path is never
 * truncated.
 *
 * <ul class='spaced-list'>
 * 	<li>An artifact becomes visible only when {@link ExportArtifactOutput#commit()} succeeds, and expires
 * 		{@link Builder#ttl(Duration) ttl} after that (default 15 minutes).  A stream that is closed or aborted without a
 * 		commit leaves nothing downloadable.
 * 	<li>The total size of everything on disk is capped (default 512 MiB): finished artifacts, files still being written
 * 		and removed artifacts a reader still holds.  A write that would pass the cap first evicts the oldest finished
 * 		artifacts, then fails.
 * 	<li>Expired artifacts are removed when the store is used and on a daemon timer.  The default directory is a stable
 * 		location under {@code java.io.tmpdir}, so a restarted process finds and removes the files an earlier one left.
 * 	<li>A download that is already open keeps its file until the stream is closed, even if the artifact expires meanwhile.
 * 	<li>State is in memory and the files are local, so this store suits a single node.  Apps behind a load balancer
 * 		supply their own {@link ExportArtifactStore}.
 * </ul>
 *
 * <p>
 * An artifact created with a <jk>null</jk> owner (an app with no authentication) opens only for a <jk>null</jk> requester;
 * the unguessable job id is then the only gate.
 */
@SuppressWarnings({
	"resource" // The store is returned to the caller who closes it, the default file system is never closed, and streams are handed to outputs or callers that close them.
})
public final class TempFileExportArtifactStore implements ExportArtifactStore, AutoCloseable {

	private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{1,100}");
	private static final String PREFIX = "juneau-export-";
	private static final Pattern OWN_FILE = Pattern.compile("juneau-export-([A-Za-z0-9_-]{1,100})\\.(?:part|dat)");
	private static final String PART = ".part";
	private static final String DAT = ".dat";

	/**
	 * Creates a builder.
	 *
	 * @return A new builder.
	 */
	public static Builder create() {
		return new Builder();
	}

	/**
	 * Builds a {@link TempFileExportArtifactStore}.
	 */
	public static final class Builder {
		private Path dir;
		private Duration ttl = Duration.ofMinutes(15);
		private long maxBytes = 512L << 20;
		private Clock clock = Clock.systemUTC();
		private Duration sweepInterval = Duration.ofMinutes(5);

		private Builder() {}

		/**
		 * Sets the directory.
		 *
		 * @param value The directory; created if missing.  Default is <c>juneau-export</c> under {@code java.io.tmpdir}.
		 * @return This object.
		 */
		public Builder dir(Path value) {
			this.dir = reqnn("dir", value);
			return this;
		}

		/**
		 * Sets how long a finished artifact stays available.
		 *
		 * @param value Must be positive.  Default 15 minutes.
		 * @return This object.
		 */
		public Builder ttl(Duration value) {
			if (value == null || value.isZero() || value.isNegative())
				throw iaex("ttl must be positive.");
			this.ttl = value;
			return this;
		}

		/**
		 * Sets the size cap for the total of finished artifacts, files being written and removed files still held by a reader.
		 *
		 * @param value Must be positive.  Default 512 MiB.
		 * @return This object.
		 */
		public Builder maxBytes(long value) {
			if (value < 1)
				throw iaex("maxBytes must be positive.");
			this.maxBytes = value;
			return this;
		}

		/**
		 * Sets the clock used for expiry (tests substitute their own).
		 *
		 * @param value The clock.
		 * @return This object.
		 */
		public Builder clock(Clock value) {
			this.clock = reqnn("clock", value);
			return this;
		}

		/**
		 * Sets how often the background timer sweeps expired files.
		 *
		 * @param value The interval; {@link Duration#ZERO} disables the timer.  Default 5 minutes.
		 * @return This object.
		 */
		public Builder sweepInterval(Duration value) {
			if (value == null || value.isNegative())
				throw iaex("sweepInterval must not be negative.");
			this.sweepInterval = value;
			return this;
		}

		/**
		 * Builds the store, creating the directory and removing files an earlier process left behind.
		 *
		 * @return A new store.
		 * @throws UncheckedIOException If the directory cannot be created.
		 */
		public TempFileExportArtifactStore build() {
			return new TempFileExportArtifactStore(this);
		}
	}

	private static final class Entry {
		final String jobId;
		final String filename;
		final String contentType;
		final String owner;
		final Path part;
		final Path dat;
		final long seq;
		final AtomicInteger readers = new AtomicInteger();
		boolean finished;
		boolean removed;
		long written;   // Bytes of the file while it is being written.
		long bytes;     // Bytes of the published file.
		Instant finishedAt;
		Instant expiresAt;

		Entry(String jobId, String filename, String contentType, String owner, Path dir, long seq) {
			this.jobId = jobId;
			this.filename = filename;
			this.contentType = contentType;
			this.owner = owner;
			this.part = dir.resolve(PREFIX + jobId + PART);
			this.dat = dir.resolve(PREFIX + jobId + DAT);
			this.seq = seq;
		}
	}

	private final Path dir;
	private final Duration ttl;
	private final long maxBytes;
	private final Clock clock;
	private final Object lock = new Object();
	private final Map<String,Entry> entries = new LinkedHashMap<>();
	private final Set<Entry> draining = new HashSet<>();   // Removed artifacts whose file a reader still holds open.
	private final ScheduledExecutorService timer;
	private long seq;
	private long inFlight;   // Bytes written so far to files that are not published yet.

	private TempFileExportArtifactStore(Builder b) {
		this.ttl = b.ttl;
		this.maxBytes = b.maxBytes;
		this.clock = b.clock;
		this.dir = or(b.dir, Path.of(System.getProperty("java.io.tmpdir"), "juneau-export"));
		try {
			prepareDir(dir);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		sweep();
		if (b.sweepInterval.isZero()) {
			timer = null;
		} else {
			timer = Executors.newSingleThreadScheduledExecutor(r -> {
				var t = new Thread(r, "juneau-export-sweep");
				t.setDaemon(true);
				return t;
			});
			var ms = Math.max(1, b.sweepInterval.toMillis());
			timer.scheduleWithFixedDelay(this::sweepQuietly, ms, ms, TimeUnit.MILLISECONDS);
		}
	}

	/** Creates the directory if needed, then insists it is a real directory the current user owns; tightens a wider mask. */
	private static void prepareDir(Path dir) throws IOException {
		if (! Files.exists(dir, NOFOLLOW_LINKS)) {
			if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
				Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
			else
				Files.createDirectories(dir);
		}
		if (Files.isSymbolicLink(dir) || ! Files.isDirectory(dir, NOFOLLOW_LINKS))
			throw ioex("Export directory must be a real directory, not a link or a file.");
		if (! FileSystems.getDefault().supportedFileAttributeViews().contains("posix"))
			return;
		var attrs = Files.readAttributes(dir, PosixFileAttributes.class, NOFOLLOW_LINKS);
		var me = dir.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name"));
		if (neq(attrs.owner(), me))
			throw ioex("Export directory must be owned by the current user.");
		var perms = attrs.permissions();
		if (perms.stream().anyMatch(p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_")))
			Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
	}

	@Override /* ExportArtifactStore */
	public ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException {
		var key = requireKey(jobId);
		Entry e;
		OutputStream out;
		synchronized (lock) {
			sweepExpired();
			var old = entries.get(key);
			if (old != null)
				remove(old);
			e = new Entry(key, filename, contentType, owner, dir, ++seq);
			out = Files.newOutputStream(e.part, CREATE_NEW, WRITE);   // Never truncates or follows an existing path.
			entries.put(key, e);
		}
		return new ArtifactOutput(e, out);
	}

	@Override /* ExportArtifactStore */
	public Optional<ExportArtifact> open(String jobId, String owner) {
		if (! isKey(jobId))
			return Optional.empty();
		synchronized (lock) {
			sweepExpired();
			var e = entries.get(jobId);
			if (e == null || ! e.finished || neq(e.owner, owner))
				return Optional.empty();
			return Optional.of(ExportArtifact.of(e.jobId, e.filename, e.contentType, e.bytes, e.expiresAt, () -> openReader(e)));
		}
	}

	@Override /* ExportArtifactStore */
	public void delete(String jobId) {
		if (! isKey(jobId))
			return;
		synchronized (lock) {
			var e = entries.get(jobId);
			if (e != null) {
				remove(e);
			} else {
				deleteQuietly(dir.resolve(PREFIX + jobId + PART));
				deleteQuietly(dir.resolve(PREFIX + jobId + DAT));
			}
		}
	}

	/**
	 * Stops the background sweep timer.  Files already written are left for the next store (or sweep) to remove.
	 */
	@Override /* AutoCloseable */
	public void close() {
		if (timer != null)
			timer.shutdownNow();
	}

	/**
	 * Returns <jk>true</jk> if any artifact is still being written, or an unfinished file is on disk.
	 *
	 * <p>
	 * Used by tests to prove that a failed or cancelled export leaves nothing behind.
	 *
	 * @return <jk>true</jk> if a partial artifact exists.
	 */
	boolean hasPartial() {
		synchronized (lock) {
			if (entries.values().stream().anyMatch(e -> ! e.finished))
				return true;
			try (var files = Files.list(dir)) {
				return files.anyMatch(p -> p.getFileName().toString().endsWith(PART));
			} catch (IOException e) {
				return false;
			}
		}
	}

	/** @return The bytes the store accounts for against its cap: published, being written, and held by readers after removal. */
	long usedBytes() {
		synchronized (lock) {
			return accounted();
		}
	}

	private long accounted() {
		var total = inFlight;
		for (var e : entries.values())
			if (e.finished)
				total += e.bytes;
		for (var e : draining)
			total += e.bytes;
		return total;
	}

	private InputStream openReader(Entry e) throws IOException {
		synchronized (lock) {
			if (e.removed)
				throw new NoSuchFileException("export artifact");   // Never name the id: it is a capability.
			e.readers.incrementAndGet();
		}
		try {
			return new FilterInputStream(Files.newInputStream(e.dat, NOFOLLOW_LINKS)) {
				private boolean closed;

				@Override /* InputStream */
				public void close() throws IOException {
					if (closed)
						return;
					closed = true;
					try {
						super.close();
					} finally {
						readerClosed(e);
					}
				}
			};
		} catch (NoSuchFileException x) {
			readerClosed(e);
			throw new NoSuchFileException("export artifact");   // The path carries the id: never surface it.
		} catch (IOException | RuntimeException x) {
			readerClosed(e);
			throw x;
		}
	}

	private void readerClosed(Entry e) {
		synchronized (lock) {
			if (e.readers.decrementAndGet() == 0 && e.removed) {
				draining.remove(e);
				if (! entries.containsKey(e.jobId))
					deleteQuietly(e.dat);
			}
		}
	}

	/** Drops the entry so no new reader can open it, and unlinks its files (the finished file waits for open readers). */
	private void remove(Entry e) {
		if (e.removed)
			return;
		entries.remove(e.jobId, e);
		e.removed = true;
		if (! e.finished) {
			inFlight -= e.written;
			e.written = 0;
		}
		deleteQuietly(e.part);
		if (e.readers.get() == 0)
			deleteQuietly(e.dat);
		else
			draining.add(e);
	}

	private void sweepExpired() {
		var now = clock.instant();
		for (var e : tl(entries.values()))
			if (e.finished && ! e.expiresAt.isAfter(now))
				remove(e);
	}

	/** Removes files this store's naming shape left in the directory by a process that no longer exists. */
	private void sweepOrphans() {
		var cutoff = clock.instant().minus(ttl);
		try (var files = Files.list(dir)) {
			for (var p : (Iterable<Path>)files::iterator) {
				var m = OWN_FILE.matcher(p.getFileName().toString());
				if (! m.matches() || entries.containsKey(m.group(1)) || isPinned(p) || ! Files.isRegularFile(p, NOFOLLOW_LINKS))
					continue;
				if (Files.getLastModifiedTime(p, NOFOLLOW_LINKS).toInstant().isBefore(cutoff))
					deleteQuietly(p);
			}
		} catch (IOException | UncheckedIOException e) {
			// Best effort: the next sweep tries again.
		}
	}

	private boolean isPinned(Path p) {
		for (var e : draining)
			if (eqa(p, e.dat, e.part))
				return true;
		return false;
	}

	private void sweep() {
		synchronized (lock) {
			sweepExpired();
			sweepOrphans();
		}
	}

	private void sweepQuietly() {
		try {
			sweep();
		} catch (RuntimeException e) {
			// Keep the timer alive; the next tick tries again.
		}
	}

	private static boolean isKey(String jobId) {
		return jobId != null && KEY.matcher(jobId).matches();
	}

	private static String requireKey(String jobId) {
		if (! isKey(jobId))
			throw iaex("Export artifact id must match [A-Za-z0-9_-]{1,100}.");
		return jobId;
	}

	private static void deleteQuietly(Path p) {
		try {
			Files.deleteIfExists(p);
		} catch (IOException e) {
			// Best effort: a later sweep removes what is left.
		}
	}

	private final class ArtifactOutput extends ExportArtifactOutput {
		private final Entry entry;
		private final OutputStream out;
		private volatile boolean closed;
		private boolean committed;   // Guarded by lock.

		ArtifactOutput(Entry e, OutputStream out) {
			this.entry = e;
			this.out = out;
		}

		@Override /* OutputStream */
		public void write(int b) throws IOException {
			reserve(1);
			out.write(b);
		}

		@Override /* OutputStream */
		public void write(byte[] b, int off, int len) throws IOException {
			reserve(len);
			out.write(b, off, len);
		}

		@Override /* OutputStream */
		public void flush() throws IOException {
			if (! closed)
				out.flush();
		}

		/** Evicts the oldest published artifacts until {@code need} more bytes fit under the cap; returns whether they do. */
		private boolean makeRoom(long need) {
			while (accounted() + need > maxBytes) {
				var oldest = entries.values().stream()
					.filter(e -> e.finished)
					.min(Comparator.comparing((Entry e) -> e.finishedAt).thenComparingLong(e -> e.seq))
					.orElse(null);
				if (oldest == null)
					return false;
				remove(oldest);
			}
			return true;
		}

		private void reserve(int n) throws IOException {
			synchronized (lock) {
				if (closed)
					throw ioex("Export artifact stream is closed.");
				if (entry.removed)
					throw ioex("Export artifact was deleted.");
				if (makeRoom(n)) {
					entry.written += n;
					inFlight += n;
					return;
				}
			}
			closed = true;
			try {
				out.close();
			} catch (IOException x) {
				// The size-cap failure below is the one that matters.
			}
			synchronized (lock) {
				remove(entry);
			}
			throw ioex("Export artifact exceeds the store size cap.");
		}

		/** Finishes the bytes; the artifact stays unpublished until {@link #commit()}. */
		@Override /* OutputStream */
		public void close() throws IOException {
			if (closed)
				return;
			closed = true;
			try {
				out.close();
			} catch (IOException x) {
				synchronized (lock) {
					remove(entry);
				}
				throw x;
			}
		}

		/**
		 * Publishes the file by an atomic move, which is atomic on POSIX file systems and may fail on Windows if the target is open.
		 */
		@Override /* ExportArtifactOutput */
		public void commit() throws IOException {
			close();
			synchronized (lock) {
				if (committed)
					return;
				if (entry.removed)
					throw ioex("Export artifact was deleted.");
				try {
					Files.move(entry.part, entry.dat, ATOMIC_MOVE);
				} catch (IOException x) {
					remove(entry);
					throw x;
				}
				inFlight -= entry.written;
				entry.bytes = entry.written;
				entry.finishedAt = clock.instant();
				entry.expiresAt = entry.finishedAt.plus(ttl);
				entry.finished = true;
				committed = true;
			}
		}

		@Override /* ExportArtifactOutput */
		public void abort() {
			synchronized (lock) {
				if (committed)
					return;
			}
			closed = true;
			try {
				out.close();
			} catch (IOException x) {
				// Discarding anyway.
			}
			synchronized (lock) {
				remove(entry);
			}
		}
	}
}
