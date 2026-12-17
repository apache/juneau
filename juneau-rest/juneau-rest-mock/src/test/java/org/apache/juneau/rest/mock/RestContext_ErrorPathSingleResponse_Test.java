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
package org.apache.juneau.rest.mock;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.concurrent.atomic.*;

import org.apache.juneau.rest.server.*;
import org.junit.jupiter.api.*;

/**
 * Tests that a request failing during routing is handled exactly once and is not dispatched to an operation afterwards.
 *
 * @since 10.0.0
 */
class RestContext_ErrorPathSingleResponse_Test {

	@Rest(path="/f/{a}")
	public static class A_Resource {
		@RestGet(path="/foo") public String foo() { return "OK"; }
	}

	/** Context that counts how many times the error handler runs. */
	private static class CountingContext extends RestContext {
		final AtomicInteger errors = new AtomicInteger();

		CountingContext(RestContext.Args args) throws Exception {
			super(args);
		}

		@Override /* RestContext */
		protected void handleError(RestSession session, Throwable e) throws IOException {
			errors.incrementAndGet();
			super.handleError(session, e);
		}
	}

	@Test void a01_invalidPathSuffix_handledOnce() throws Exception {
		var resource = new A_Resource();
		var ctx = new CountingContext(new RestContext.Args(A_Resource.class, null, null, () -> resource, "", null, null, null, RestContext.ContextKind.ROOT));
		ctx.postInit().postInitChildFirst();
		var req = MockServletRequest.create("GET", "/f/x/%zz/foo").header("Accept", "text/plain");
		var res = new MockServletResponse();
		ctx.execute(resource, req, res);
		assertEquals(1, ctx.errors.get());
		assertTrue(res.getStatus() >= 400);
	}

	@Test void a02_validRequest_noErrors() throws Exception {
		var resource = new A_Resource();
		var ctx = new CountingContext(new RestContext.Args(A_Resource.class, null, null, () -> resource, "", null, null, null, RestContext.ContextKind.ROOT));
		ctx.postInit().postInitChildFirst();
		var req = MockServletRequest.create("GET", "/f/x/foo").header("Accept", "text/plain");
		var res = new MockServletResponse();
		ctx.execute(resource, req, res);
		assertEquals(0, ctx.errors.get());
		assertEquals(200, res.getStatus());
	}
}
