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
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.*;
import java.util.function.*;

import org.apache.juneau.console.datatables.*;
import org.apache.juneau.http.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;

/**
 * Test-only harness that runs a {@link TableExport} behind a one-endpoint servlet, so the export sees a real
 * {@link RestRequest} / {@link RestResponse} and a principal.
 */
@SuppressWarnings({
	"resource" // Test harness: the shared client, per-call responses and the servlet container live for the whole test run and are released by the JVM.
})
final class ExportHarness {

	/** A one-endpoint servlet that delegates to {@link #EXPORT}. */
	@Rest
	public static class R extends BasicRestServlet implements AsyncJobsMixin {
		private static final long serialVersionUID = 1L;

		static final AtomicReference<TableExport> EXPORT = new AtomicReference<>();
		static final AtomicReference<AsyncJobRegistry> REGISTRY = new AtomicReference<>();
		static final AtomicReference<ExportArtifactStore> STORE = new AtomicReference<>();

		@Override public AsyncJobRegistry asyncJobRegistry() { return REGISTRY.get(); }

		@Override public ExportArtifactStore exportArtifactStore() { return STORE.get(); }

		@RestPost("/export")
		public Object export(RestRequest req, RestResponse res, @Content ExportRequest body) throws IOException {
			return EXPORT.get().run(body, req, res);
		}
	}

	/** The outcome of one export call. */
	record Result(int status, String body, Map<String,String> headers) {
		String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }
	}

	private static final MockRestClient CLIENT = MockRestClient.buildLax(R.class);

	private ExportHarness() {}

	/** Sets the registry and store the servlet's mixin endpoints serve. */
	static void serve(AsyncJobRegistry registry, ExportArtifactStore store) {
		R.REGISTRY.set(registry);
		R.STORE.set(store);
	}

	/** Runs the export for a principal (null = anonymous) and returns the response. */
	static Result run(TableExport te, ExportRequest env, String principal) throws Exception {
		R.EXPORT.set(te);
		var req = CLIENT.post("/export", Json.of(env)).header("Content-Type", "application/json").header("Accept", "application/json");
		if (principal != null)
			req.userPrincipal(() -> principal);
		return result(req.run());
	}

	/** GETs a path for a principal (null = anonymous). */
	static Result get(String path, String principal) throws Exception {
		var req = CLIENT.get(path).header("Accept", "*/*");
		if (principal != null)
			req.userPrincipal(() -> principal);
		return result(req.run());
	}

	// Fully qualified: the client's RestResponse shares its simple name with the server's, which this file also uses.
	private static Result result(org.apache.juneau.rest.client.classic.RestResponse r) throws Exception {
		var headers = new HashMap<String,String>();
		for (var n : List.of("Content-Type", "Content-Disposition", "Cache-Control", "X-Content-Type-Options", "Content-Length", "Access-Control-Allow-Origin", "Vary"))
			r.getHeader(n).asString().ifPresent(v -> headers.put(n.toLowerCase(Locale.ROOT), v));
		return new Result(r.getStatusCode(), r.getContent().asString(), headers);
	}

	/** Extracts {@code jobId} from a 202 body. */
	static String jobId(String body) {
		return String.valueOf(Json.to(body, Map.class).get("jobId"));
	}

	/** Polls until the condition holds or the timeout passes. */
	static boolean await(BooleanSupplier cond, Duration timeout) {
		var end = System.nanoTime() + timeout.toNanos();
		while (System.nanoTime() < end) {
			if (cond.getAsBoolean())
				return true;
			LockSupport.parkNanos(20_000_000L);
		}
		return cond.getAsBoolean();
	}

	/** Builds a request envelope selecting every column of the spec, in DataTables form, plus the given paging. */
	static ExportRequest envelope(String format, List<String> columns, DataTablesRequest request) {
		return new ExportRequest().setFormat(format).setColumns(columns).setRequest(request);
	}
}
