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

import java.io.*;
import java.util.*;

/**
 * Where an export job parks its finished file until the browser downloads it.
 *
 * <p>
 * The interface is the whole contract: an app with several nodes or a read-only temp directory supplies its own
 * implementation.  Implementations must treat the job id as an untrusted path or key component, and must make an
 * artifact visible to {@link #open} only after {@link ExportArtifactOutput#commit()} succeeded: closing the stream, or
 * {@link ExportArtifactOutput#abort() aborting} it, never publishes a file.
 *
 * <p>
 * Owner rule: an artifact created with a named owner opens only for that principal.  An artifact created with a
 * <jk>null</jk> owner (an app with no authentication) opens only for a <jk>null</jk> requester, so the job id is then the
 * only gate.
 */
public interface ExportArtifactStore {

	/**
	 * Starts a new artifact.
	 *
	 * @param jobId The job id.
	 * @param filename The download filename (metadata only; never used as a path).
	 * @param contentType The response content type.
	 * @param owner The principal name, or <jk>null</jk> when the app has no authentication.
	 * @return A stream whose {@link ExportArtifactOutput#commit() commit} publishes the artifact.
	 * @throws IOException If the artifact cannot be created or exceeds the store's size cap.
	 * @throws IllegalArgumentException If the job id is not an acceptable key.
	 */
	ExportArtifactOutput create(String jobId, String filename, String contentType, String owner) throws IOException;

	/**
	 * Opens a finished artifact.
	 *
	 * @param jobId The job id.
	 * @param owner The requesting principal name, or <jk>null</jk>.
	 * @return The artifact, or empty if it is absent, unfinished, expired or owned by someone else.
	 */
	Optional<ExportArtifact> open(String jobId, String owner);

	/**
	 * Deletes an artifact (finished or partial).  Idempotent; never throws for an unknown or unacceptable id.
	 *
	 * @param jobId The job id.
	 */
	void delete(String jobId);
}
