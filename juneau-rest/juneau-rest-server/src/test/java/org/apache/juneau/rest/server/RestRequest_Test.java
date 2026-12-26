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
package org.apache.juneau.rest.server;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.*;

import org.apache.juneau.rest.server.staticfile.*;
import org.junit.jupiter.api.*;

/**
 * Tests for the {@code content} URL-parameter body-override method restriction in {@link RestRequest}, exercised
 * via the package-private {@link RestRequest#isContentParamMethod(String)} helper, and for small
 * {@code getContext().getXxx()}-style convenience delegates on {@link RestRequest}.
 */
class RestRequest_Test {

	@Test void a01_put_isAllowed() {
		assertTrue(RestRequest.isContentParamMethod("PUT"));
		assertTrue(RestRequest.isContentParamMethod("put"));
	}

	@Test void a02_post_isAllowed() {
		assertTrue(RestRequest.isContentParamMethod("POST"));
		assertTrue(RestRequest.isContentParamMethod("post"));
	}

	@Test void a03_get_isRejected() {
		assertFalse(RestRequest.isContentParamMethod("GET"));
	}

	@Test void a04_otherMethods_areRejected() {
		assertFalse(RestRequest.isContentParamMethod("DELETE"));
		assertFalse(RestRequest.isContentParamMethod("HEAD"));
		assertFalse(RestRequest.isContentParamMethod("OPTIONS"));
		assertFalse(RestRequest.isContentParamMethod("PATCH"));
	}

	@Test void a05_null_isRejected() {
		assertFalse(RestRequest.isContentParamMethod(null));
	}

	// -----------------------------------------------------------------------------------------
	// b — getStaticFiles() (delegate to RestContext#getStaticFiles())
	// -----------------------------------------------------------------------------------------

	@Test void b01_getStaticFiles_delegatesToContext() throws Exception {
		var context = mock(RestContext.class);
		var staticFiles = mock(StaticFiles.class);
		when(context.getStaticFiles()).thenReturn(staticFiles);

		var req = mock(RestRequest.class, CALLS_REAL_METHODS);
		Field f = RestRequest.class.getDeclaredField("context");
		f.setAccessible(true);
		f.set(req, context);

		assertSame(staticFiles, req.getStaticFiles());
	}

	@Test void a90_parseCharset_valid() {
		assertEquals("ISO-8859-1", RestRequest.parseCharset("text/plain;charset=ISO-8859-1").name());
		assertEquals("UTF-8", RestRequest.parseCharset("text/plain;charset=\"utf-8\"; x=y").name());
		assertEquals("UTF-8", RestRequest.parseCharset("application/json; charset=UTF-8").name());
		assertEquals("ISO-8859-1", RestRequest.parseCharset("text/plain ;  Charset = ISO-8859-1").name());
	}

	@Test void a91_parseCharset_unusableNames() {
		assertNull(RestRequest.parseCharset("text/plain;charset=no-such-charset"));
		assertNull(RestRequest.parseCharset("text/plain;charset=a b!"));
		assertNull(RestRequest.parseCharset("text/plain;charset="));
		assertNull(RestRequest.parseCharset("text/plain"));
		assertNull(RestRequest.parseCharset(null));
	}

	@Test void a92_safeHost() {
		assertEquals("example.com", RestRequest.safeHost("example.com", "x"));
		assertEquals("[::1]", RestRequest.safeHost("[::1]", "x"));
		assertEquals("[::1]", RestRequest.safeHost("::1", "x"));
		assertEquals("[fe80::1%eth0]", RestRequest.safeHost("fe80::1%eth0", "x"));
		assertEquals("fallback", RestRequest.safeHost("a/b@c", "fallback"));
		assertEquals("localhost", RestRequest.safeHost("a b", "c/d"));
		assertEquals("localhost", RestRequest.safeHost(null, null));
		assertEquals("fallback", RestRequest.safeHost("host?x=1#", "fallback"));
	}

	@Test void a93_headerLine_redactsCredentials() {
		assertEquals("Authorization: [REDACTED]", RestRequest.headerLine("Authorization", "Bearer abc"));
		assertEquals("X-Auth-Token: [REDACTED]", RestRequest.headerLine("X-Auth-Token", "abc"));
		assertEquals("Accept: text/plain", RestRequest.headerLine("Accept", "text/plain"));
	}
}
