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
import java.util.concurrent.atomic.*;

import org.apache.juneau.rest.mock.classic.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.servlet.*;

/** Test-only harness that serves a {@link CachedRows} from a three-endpoint servlet, so it sees a real request and principal. */
@SuppressWarnings({
	"resource" // Test harness: the shared client and per-call responses live for the whole test run and are released by the JVM.
})
final class CachedRowsHarness {

	/** A servlet that delegates to {@link #ROWS}. */
	@Rest
	public static class R extends BasicRestServlet {
		private static final long serialVersionUID = 1L;

		static final AtomicReference<CachedRows> ROWS = new AtomicReference<>();

		@RestGet("/head")
		public Map<String,Object> head(RestRequest req, RestResponse res) {
			return ROWS.get().head(req, res);
		}

		@RestGet("/snapshot")
		public Object snapshot(RestRequest req, RestResponse res) throws IOException {
			return ROWS.get().snapshot(req, res);
		}

		@RestGet("/since")
		public Object since(RestRequest req, RestResponse res) throws IOException {
			return ROWS.get().since(req, res);
		}
	}

	/** The outcome of one call. */
	record Result(int status, String body, Map<String,String> headers) {
		String header(String name) { return headers.get(name.toLowerCase(Locale.ROOT)); }

		/** The body split into lines. */
		List<String> lines() { return body.isEmpty() ? List.of() : List.of(body.split("\n")); }
	}

	private static final MockRestClient CLIENT = MockRestClient.buildLax(R.class);

	private CachedRowsHarness() {}

	/** GETs a path with the given rows helper for a principal (null = anonymous). */
	static Result get(CachedRows rows, String path, String principal) throws Exception {
		R.ROWS.set(rows);
		var req = CLIENT.get(path).header("Accept", "application/json");
		if (principal != null)
			req.userPrincipal(() -> principal);
		var r = req.run();
		var headers = new HashMap<String,String>();
		for (var n : List.of("Content-Type", "Cache-Control", "X-Content-Type-Options"))
			r.getHeader(n).asString().ifPresent(v -> headers.put(n.toLowerCase(Locale.ROOT), v));
		return new Result(r.getStatusCode(), r.getContent().asString(), headers);
	}
}
