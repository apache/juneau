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

/**
 * The stream an {@link ExportArtifactStore} hands out for one artifact being written.
 *
 * <p>
 * Closing the stream only finishes the bytes; it does <b>not</b> make the artifact visible.  The writer calls
 * {@link #commit()} once the whole export succeeded, or {@link #abort()} (or just {@link ExportArtifactStore#delete deletes}
 * the id) when it did not, so a failed, cancelled or timed-out export never shows up as a downloadable file.
 */
public abstract class ExportArtifactOutput extends OutputStream {

	/**
	 * Publishes the artifact so {@link ExportArtifactStore#open} can find it.
	 *
	 * <p>
	 * Closes the stream first if it is still open.  Calling it again, or after {@link #abort()}, does nothing more.
	 *
	 * @throws IOException If the artifact cannot be published, or exceeded the store's size cap.
	 */
	public abstract void commit() throws IOException;

	/**
	 * Discards everything written.  Idempotent; never throws.
	 */
	public abstract void abort();
}
