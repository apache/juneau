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
package org.apache.juneau.rest.client.classic;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.concurrent.*;

import org.apache.http.*;
import org.apache.juneau.http.classic.entity.*;
import org.junit.jupiter.api.*;

import com.sun.net.httpserver.*;

/**
 * Exercises remaining {@link ResponseContent} branches not reached by {@code juneau-integration-tests}:
 * the {@code entity instanceof BasicHttpEntity} fast path in {@code asBytes()}, the
 * {@code UnsupportedOperationException}-to-{@code IOException} wrapping branch of {@code asInputStream()}, the
 * {@code asHex()}/{@code asSpacedHex()} convenience methods, and the {@code assertBytes()}/{@code assertObject(...)}/
 * {@code assertString()} fluent-assertion shortcuts.
 */
@SuppressWarnings({
	"resource" // Closeable resources in tests are intentionally unassigned; closing is handled by test infrastructure.
})
// SEPARATE_THREAD: a socket read blocked on a non-responding peer ignores interrupts, so SAME_THREAD would still hang.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ResponseContent_Coverage_Test {

	private static HttpServer server;
	private static ExecutorService executor;
	private static int port;

	@BeforeAll
	static void startServer() throws IOException {
		// Bind to (and connect via) the explicit IPv4 loopback, not the wildcard address + "localhost": a wildcard bind
		// can be handed an ephemeral port that another process already holds on 127.0.0.1 (SO_REUSEADDR), and that
		// more-specific listener then wins every "localhost" connection -- the client hangs on its response.
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		port = server.getAddress().getPort();
		// Without an explicit executor, exchanges run on HttpServer's single internal dispatch thread, which
		// is a bottleneck under -T1C parallel load. (The "server failed to respond" flake once blamed on starvation was most likely
		// the wildcard-bind port shadowing fixed by binding 127.0.0.1 above; the executor is kept as harmless.)
		executor = Executors.newCachedThreadPool();
		server.setExecutor(executor);
		server.createContext("/echo", exchange -> {
			exchange.getRequestBody().readAllBytes();
			var body = "hello".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/plain");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/badcs", exchange -> {
			exchange.getRequestBody().readAllBytes();
			var body = "hello".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/plain;charset=no-such-charset");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/truncated", exchange -> {
			exchange.getRequestBody().readAllBytes();
			var body = "hi".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "text/plain");
			// Declares a larger Content-Length than the bytes actually written, so reading the full declared length
			// triggers an IOException partway through -- exercises the IOException-handling branch of asString and toString.
			// The explicit flush() forces the partial body onto the wire before close() (which itself throws
			// because the declared length wasn't fully written); without it, some JDKs (e.g. 25) tear the
			// connection down before anything is sent, producing NoHttpResponseException instead.
			exchange.sendResponseHeaders(200, body.length + 1000);
			exchange.getResponseBody().write(body);
			exchange.getResponseBody().flush();
			exchange.close();
		});
		server.start();
	}

	@AfterAll
	static void stopServer() {
		if (server != null)
			server.stop(0);
		if (executor != null)
			executor.shutdownNow();
	}

	private static String url() {
		return "http://127.0.0.1:" + port + "/echo";
	}

	private static String truncatedUrl() {
		return "http://127.0.0.1:" + port + "/truncated";
	}

	@Test void a01_asBytes_basicHttpEntityFastPath() throws Exception {
		// An org.apache.http.HttpResponseInterceptor runs as part of the HttpClient's own response-processing
		// pipeline -- before RestClient wraps the raw HttpResponse into a RestResponse/ResponseContent -- so
		// replacing the entity here (unlike via a RestCallInterceptor#onConnect, which runs too late) is visible to
		// ResponseContent's captured `entity` field, exercising the `entity instanceof BasicHttpEntity<?>` fast path.
		var content = "fast-path".getBytes(StandardCharsets.UTF_8);
		HttpResponseInterceptor itcp = (response, context) -> response.setEntity(new ByteArrayEntity(null, content));
		try (var client = RestClient.create().interceptors(itcp).build();
				var req = client.get(url());
				var res = req.run()) {
			assertArrayEquals(content, res.getContent().asBytes());
		}
	}

	@Test void a02_asInputStream_unsupportedOperationException_wrappedAsIOException() throws Exception {
		// asInputStream()'s non-cached branch re-fetches the *live* entity from the raw HttpResponse on every call
		// (unlike asBytes(), which uses the field captured at construction), so a RestCallInterceptor#onConnect
		// substitution -- which runs after ResponseContent is constructed but before the caller reads the body --
		// is late enough to be visible here.
		var itcp = new BasicRestCallInterceptor() {
			@Override
			public void onConnect(RestRequest req, RestResponse res) {
				res.asHttpResponse().setEntity(new HttpEntity() {
					@Override public boolean isRepeatable() { return false; }
					@Override public boolean isChunked() { return false; }
					@Override public long getContentLength() { return -1; }
					@Override public Header getContentType() { return null; }
					@Override public Header getContentEncoding() { return null; }
					@Override public InputStream getContent() { throw new UnsupportedOperationException("Simulated: entity content not available."); }
					@Override public void writeTo(OutputStream outstream) { throw new UnsupportedOperationException("Not used by this test."); }
					@Override public boolean isStreaming() { return false; }
					@Override public void consumeContent() { /* no-op */ }
				});
			}
		};
		try (var client = RestClient.create().interceptors(itcp).build();
				var req = client.get(url());
				var res = req.run()) {
			assertThrows(IOException.class, () -> res.getContent().asInputStream());
		}
	}

	@Test void a03_asHex() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			assertEquals("68656C6C6F", res.getContent().asHex());
		}
	}

	@Test void a04_asSpacedHex() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			assertEquals("68 65 6C 6C 6F", res.getContent().asSpacedHex());
		}
	}

	@Test void a05_assertBytes() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			res.getContent().assertBytes().asHex().is("68656C6C6F");
		}
	}

	@Test void a06_assertObject_class() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			res.getContent().assertObject(String.class).is("hello");
		}
	}

	@Test void a07_assertObject_typeAndArgs() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			res.getContent().assertObject((java.lang.reflect.Type)String.class).is("hello");
		}
	}

	@Test void a08_assertString() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			res.getContent().assertString().is("hello");
		}
	}

	@Test void a09_toString_ioException_returnsLocalizedMessage() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(truncatedUrl());
				var res = req.run()) {
			var s = res.getContent().toString();
			assertNotNull(s);
			assertFalse(s.contains("hi"), "Expected an error message, not the (truncated) body content: " + s);
		}
	}

	@Test void a10_pipeTo_writer_byLines() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			var w = new StringWriter();
			res.getContent().pipeTo(w, StandardCharsets.UTF_8, true);
			// pipeLines() re-terminates each line it writes, even though the source line lacked a trailing newline.
			assertEquals("hello", w.toString().strip());
		}
	}

	@Test void a11_nullEntitySentinel_pipeToAndAsBytes_neverDelegateToItsWriteTo() throws Exception {
		// ResponseContent's NULL_ENTITY sentinel (used when the raw HttpResponse has no entity)
		// has its own writeTo(OutputStream) simplified to fail fast (it's never legitimately invoked -- see the
		// in-source comment). Forcing the sentinel into play via an HttpResponseInterceptor (which runs before
		// ResponseContent captures `entity`, same as a01 above) and exercising both read paths confirms neither
		// pipeTo (which goes through ResponseContent#writeTo, then pipeTo, asInputStream and entity.getContent) nor
		// asBytes ever reaches the sentinel's writeTo; if they did, this test would fail with an
		// UnsupportedOperationException instead of observing empty content.
		HttpResponseInterceptor itcp = (response, context) -> response.setEntity(null);
		try (var client = RestClient.create().interceptors(itcp).build();
				var req = client.get(url());
				var res = req.run()) {
			assertArrayEquals(new byte[0], res.getContent().asBytes());
		}
		try (var client = RestClient.create().interceptors(itcp).build();
				var req = client.get(url());
				var res = req.run()) {
			var os = new ByteArrayOutputStream();
			res.getContent().pipeTo(os);
			assertArrayEquals(new byte[0], os.toByteArray());
		}
	}

	@Test void a90_asReader_unsupportedCharset_fallsBackToUtf8() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get("http://127.0.0.1:" + port + "/badcs");
				var res = req.run()) {
			try (var r = res.getContent().asReader()) {
				assertEquals("hello", new BufferedReader(r).readLine());
			}
		}
	}

	@Test void a91_toCharset() {
		assertEquals(StandardCharsets.UTF_8, ResponseContent.toCharset(null));
		assertEquals(StandardCharsets.UTF_8, ResponseContent.toCharset("bogus"));
		assertEquals(StandardCharsets.UTF_8, ResponseContent.toCharset("a b!"));
		assertEquals(StandardCharsets.ISO_8859_1, ResponseContent.toCharset("\"ISO-8859-1\"; x=y"));
	}

	@Test void a92_maxLength_exceeded() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			var c = res.getContent().maxLength(3);
			assertThrows(RestCallException.class, c::asBytes);
		}
	}

	@Test void a93_maxLength_withinLimit() throws Exception {
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			assertEquals("hello", res.getContent().maxLength(5).asString());
		}
	}

	@Test void a94_maxLength_defaultIs256MiB() throws Exception {
		assertEquals(268_435_456, ResponseContent.DEFAULT_MAX_LENGTH);
		try (var client = RestClient.create().build();
				var req = client.get(url());
				var res = req.run()) {
			assertEquals("hello", res.getContent().maxLength(0).asString());
		}
	}
}
