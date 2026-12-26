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
import java.time.*;

/**
 * A finished export file held by an {@link ExportArtifactStore} until it is downloaded or expires.
 */
public final class ExportArtifact {

	/**
	 * Supplies the artifact's content stream.
	 *
	 * @param <T> The supplied type.
	 */
	@FunctionalInterface
	public interface IOSupplier<T> {

		/**
		 * Supplies a value.
		 *
		 * @return The value.
		 * @throws IOException On an I/O failure.
		 */
		T get() throws IOException;
	}

	private final String jobId;
	private final String filename;
	private final String contentType;
	private final long bytes;
	private final Instant expiresAt;
	private final IOSupplier<InputStream> opener;

	private ExportArtifact(String jobId, String filename, String contentType, long bytes, Instant expiresAt, IOSupplier<InputStream> opener) {
		this.jobId = jobId;
		this.filename = filename;
		this.contentType = contentType;
		this.bytes = bytes;
		this.expiresAt = expiresAt;
		this.opener = opener;
	}

	/**
	 * Creates an artifact description.  Custom {@link ExportArtifactStore} implementations use this to hand back what they hold.
	 *
	 * @param jobId The job id.
	 * @param filename The download filename (metadata only).
	 * @param contentType The response content type.
	 * @param bytes The size in bytes.
	 * @param expiresAt When the artifact stops being available.
	 * @param opener Opens a fresh content stream on each call.  Must not be <jk>null</jk>.
	 * @return A new artifact.
	 */
	public static ExportArtifact of(String jobId, String filename, String contentType, long bytes, Instant expiresAt, IOSupplier<InputStream> opener) {
		return new ExportArtifact(jobId, filename, contentType, bytes, expiresAt, reqnn("opener", opener));
	}

	/** @return The job id. */
	public String jobId() { return jobId; }

	/** @return The download filename as recorded; callers re-validate it before it reaches a header. */
	public String filename() { return filename; }

	/** @return The response content type. */
	public String contentType() { return contentType; }

	/** @return The size in bytes. */
	public long bytes() { return bytes; }

	/** @return When the artifact stops being available. */
	public Instant expiresAt() { return expiresAt; }

	/**
	 * Opens the content.  Each call returns an independent stream; the caller closes it.
	 *
	 * @return A new stream.
	 * @throws IOException If the content is no longer available.
	 */
	@SuppressWarnings({
		"resource" // The stream is handed to the caller, who closes it.
	})
	public InputStream open() throws IOException {
		return opener.get();
	}
}
