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
package org.apache.juneau.rest.server.management;

import java.io.*;

import org.apache.juneau.http.response.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.guard.*;
import org.apache.juneau.rest.server.servlet.*;

/**
 * Mixin flavor of the diagnostic dump endpoints ({@code /threaddump}, {@code /heapdump}).
 *
 * <p>
 * Composes into a host resource via {@link Rest#mixins() @Rest(mixins=DumpsMixin.class)} and delegates to a
 * shared {@link DumpsManager} worker so the mixin and {@link DumpsResource resource} flavors cannot drift.
 *
 * <p>
 * <b>Both dumps are deny-by-default.</b>  This class implements {@link ManagementEndpoint}, so both endpoints return
 * {@code 403 Forbidden} until the host sets {@link Rest#management() @Rest(management)} (see {@link ManagementEndpoint}).
 * {@code /heapdump} additionally degrades to {@code 501 Not Implemented} on a JVM without HotSpot heap-dump support.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='jc'>{@link DumpsResource}
 * 	<li class='jc'>{@link DumpsManager}
 * 	<li class='jc'>{@link ManagementEndpoint}
 * </ul>
 */
@Rest
@SuppressWarnings({
	"resource" // The heap dump InputStream is returned to the REST framework, which streams and closes it
})
public class DumpsMixin extends RestMixin implements ManagementEndpoint {

	private final DumpsManager defaultManager = new DumpsManager();

	/**
	 * Returns the {@link DumpsManager} worker, resolved from the host bean store when a consumer registers one,
	 * else a built-in default.  Resolving through the bean store lets consumers (and tests) supply an alternate
	 * worker without subclassing.
	 *
	 * @param req The HTTP request (its context's bean store is searched).
	 * @return The resolved manager; never <jk>null</jk>.
	 */
	protected DumpsManager manager(RestRequest req) {
		return req.getContext().getBeanStore().getBean(DumpsManager.class).orElse(defaultManager);
	}

	/**
	 * [GET /threaddump] - Full thread dump from the {@link java.lang.management.ThreadMXBean ThreadMXBean}.
	 *
	 * @param req The HTTP request.
	 * @return The thread dump text.
	 */
	@RestGet(
		path="/threaddump",
		summary="Thread dump",
		description="Renders a full thread dump from the JVM ThreadMXBean..  Denied unless the host sets @Rest(management)."
	)
	public String getThreadDump(RestRequest req) {
		return manager(req).threadDump();
	}

	/**
	 * [GET /heapdump] - HotSpot heap dump (hprof) stream.
	 *
	 * <p>
	 * Responds {@code 501} on a JVM without HotSpot heap-dump support.
	 *
	 * @param req The HTTP request.
	 * @param res The HTTP response.
	 * @return A self-deleting stream over the hprof file.
	 * @throws NotImplemented If this JVM has no HotSpot heap-dump support.
	 * @throws IOException If the dump could not be produced.
	 */
	@RestGet(
		path="/heapdump",
		summary="Heap dump",
		description="Produces a HotSpot heap dump (hprof)..  Denied unless the host sets @Rest(management)."
	)
	public InputStream getHeapDump(RestRequest req, RestResponse res) throws IOException {
		var manager = manager(req);
		var stream = manager.heapDumpStream(true);
		if (stream == null)  // HTT: null only on a non-HotSpot JVM — not reproducible on HotSpot CI.
			throw new NotImplemented("Heap dumps are not supported on this JVM (no HotSpotDiagnosticMXBean).");
		res.setHeader("Content-Type", "application/octet-stream");
		res.setHeader("Content-Disposition", "attachment; filename=\"heapdump.hprof\"");
		return stream;
	}
}
