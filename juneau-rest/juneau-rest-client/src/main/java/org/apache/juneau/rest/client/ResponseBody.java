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
package org.apache.juneau.rest.client;

import static org.apache.juneau.commons.utils.Shorts.*;

import java.io.*;
import java.nio.charset.*;

import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.marshall.sse.*;
import org.apache.juneau.marshall.stream.*;

/**
 * A fluent accessor for an HTTP response body returned by {@link RestResponse}.
 *
 * <p>
 * Provides convenient methods for reading the body as a string, byte array, or stream.
 * The body is read lazily; each method reads and returns the body content once.
 *
 * <p>
 * Obtain instances via {@link RestResponse#body()}.
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/NextGenRestClient">Next-Generation REST Client</a>
 * </ul>
 *
 * @since 9.2.1
 */
@SuppressWarnings({
	"resource" // Eclipse resource analysis: response is borrowed; caller closes it after reading body
})
public final class ResponseBody {

	/**
	 * The default cap, in bytes, on a body read fully into memory by {@link #asString()}, {@link #asString(Charset)}
	 * and {@link #asBytes()}.
	 *
	 * <p>
	 * Use {@link #asBytes(int)} for a different limit, or {@link #asStream()} to read without buffering.
	 */
	public static final long DEFAULT_MAX_BYTES = 256L * 1024 * 1024;

	private final RestResponse response;

	ResponseBody(RestResponse response) {
		this.response = response;
	}

	/**
	 * Returns the response body as a UTF-8 string.
	 *
	 * @return The body string, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body, or the body is longer than {@link #DEFAULT_MAX_BYTES}.
	 */
	public String asString() throws IOException {
		return response.getBodyAsString();
	}

	/**
	 * Returns the response body decoded with the given charset.
	 *
	 * @param charset The character set to use for decoding. Must not be <jk>null</jk>.
	 * @return The body string, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body.
	 */
	public String asString(Charset charset) throws IOException {
		var stream = response.getBodyStream();
		if (stream == null)
			return null;
		return new String(RestResponse.readBounded(stream, DEFAULT_MAX_BYTES), charset);
	}

	/**
	 * Returns the response body as a byte array.
	 *
	 * @return The body bytes, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body.
	 */
	@SuppressWarnings({
		"java:S1168" // 'null' is a documented sentinel distinguishing 'no response body' (e.g. HTTP 204) from an empty body; callers rely on it (see RestClientFeatures_Test.l04_responseBody_nullBody).
	})
	public byte[] asBytes() throws IOException {
		var stream = response.getBodyStream();
		if (stream == null)
			return null;
		return RestResponse.readBounded(stream, DEFAULT_MAX_BYTES);
	}

	/**
	 * Returns the response body as a byte array, refusing bodies longer than the given limit.
	 *
	 * @param maxBytes The maximum number of bytes to accept.  Must be positive.
	 * @return The body bytes, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body, or the body is longer than <c>maxBytes</c>.
	 */
	@SuppressWarnings({
		"java:S1168" // 'null' is the documented 'no response body' sentinel, as in asBytes().
	})
	public byte[] asBytes(int maxBytes) throws IOException {
		if (maxBytes <= 0)
			throw iaex("maxBytes must be positive.");
		var stream = response.getBodyStream();
		if (stream == null)
			return null;
		var b = stream.readNBytes(maxBytes + 1);
		if (b.length > maxBytes)
			throw ioex("Response body exceeds the maximum allowed length of %s bytes.", maxBytes);
		return b;
	}

	/**
	 * Returns the raw response body stream.
	 *
	 * <p>
	 * Callers should not close this stream directly; close the parent {@link RestResponse} instead.
	 *
	 * @return The body stream, or <jk>null</jk> if the response has no body.
	 */
	public InputStream asStream() {
		return response.getBodyStream();
	}

	/**
	 * Reads the response body into a byte array and returns it, or returns {@code null} if there is no body.
	 *
	 * <p>
	 * Equivalent to {@link #asBytes()}.
	 *
	 * @return The body bytes, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body.
	 */
	public byte[] readAllBytes() throws IOException {
		return asBytes();
	}

	/**
	 * Opens a token/record-streaming cursor over the response body using the parser negotiated from the response
	 * {@code Content-Type}.
	 *
	 * <p>
	 * Equivalent to {@link #asCursor(Parser, Class) asCursor(negotiatedParser, type)} where the parser is selected
	 * from the response {@code Content-Type} header; when no registered parser matches and no default parser is
	 * configured, a <c>415 Unsupported Media Type</c> is thrown.  Use {@link #asCursor(Parser, Class)} to read with an
	 * explicit parser.
	 *
	 * @param <T> The cursor type ({@link RecordReader}, {@link TokenReader}, or a concrete subtype).
	 * @param type The declared cursor type. Must not be <jk>null</jk>.
	 * @return A cursor over the live response body. Never <jk>null</jk>.
	 * @throws IOException If the body is missing, the parser does not support the requested cursor surface, or the
	 * 	produced cursor is not assignable to {@code type}.
	 */
	public <T> T asCursor(Class<T> type) throws IOException {
		return asCursor(negotiatedParser(), type);
	}

	/**
	 * Parses the response body to {@code type} using the parser negotiated from the response {@code Content-Type}.
	 *
	 * <p>
	 * When the header is absent or matches no registered parser and no default parser is configured, a
	 * <c>415 Unsupported Media Type</c> is thrown.  Use {@link #as(Parser, Class)} to force a specific parser,
	 * bypassing content negotiation.
	 *
	 * @param <T> The type to parse to.
	 * @param type The type to parse to. Must not be <jk>null</jk>.
	 * @return The parsed body, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body or the body could not be parsed.
	 */
	public <T> T as(Class<T> type) throws IOException {
		return as(negotiatedParser(), type);
	}

	/**
	 * Parses the response body to {@code type} using the given parser.
	 *
	 * <p>
	 * This forces the supplied parser, bypassing the {@code Content-Type} negotiation performed by {@link #as(Class)}.
	 *
	 * <p>
	 * A parse failure is surfaced strictly as an {@link IOException} wrapping the underlying {@link ParseException};
	 * the malformed body is never returned to the caller.
	 *
	 * @param <T> The type to parse to.
	 * @param parser The parser to use. Must not be <jk>null</jk>.
	 * @param type The type to parse to. Must not be <jk>null</jk>.
	 * @return The parsed body, or <jk>null</jk> if the response has no body.
	 * @throws IOException If an I/O error occurs reading the body or the body could not be parsed.
	 */
	public <T> T as(Parser parser, Class<T> type) throws IOException {
		reqnn("parser", parser);
		reqnn("type", type);
		var body = response.getBodyAsString();
		if (body == null)
			return null;
		try {
			return parser.read(body, type);
		} catch (ParseException e) {
			throw ioex(e);
		}
	}

	private Parser negotiatedParser() {
		var h = response.getFirstHeader("Content-Type");
		var ct = h == null ? null : h.value();
		return response.getClient().getMatchingParser(ct).orElseThrow(() -> new UnsupportedMediaType(
			"No parser matched the response Content-Type '%s' and no default parser is configured on the client.", ct));
	}

	/**
	 * Opens a token/record-streaming cursor over the response body using the given parser.
	 *
	 * <p>
	 * This forces the supplied parser, bypassing the {@code Content-Type} negotiation performed by
	 * {@link #asCursor(Class)}.
	 *
	 * <p>
	 * The cursor reads directly from the live response stream &mdash; the body is not buffered into memory.  The
	 * caller owns the returned cursor and the parent {@link RestResponse}; close them when done.
	 *
	 * <p>
	 * When {@code type} is (or extends) {@link TokenReader} the parser must implement {@link TokenReadable};
	 * otherwise it must implement {@link RecordReadable}.
	 *
	 * @param <T> The cursor type ({@link RecordReader}, {@link TokenReader}, or a concrete subtype).
	 * @param parser The parser that opens the cursor. Must not be <jk>null</jk>.
	 * @param type The declared cursor type. Must not be <jk>null</jk>.
	 * @return A cursor over the live response body. Never <jk>null</jk>.
	 * @throws IOException If the body is missing, the parser does not support the requested cursor surface, or the
	 * 	produced cursor is not assignable to {@code type}.
	 */
	@SuppressWarnings({
		"unchecked" // The produced cursor is verified assignable to 'type' before the cast.
	})
	public <T> T asCursor(Parser parser, Class<T> type) throws IOException {
		reqnn("parser", parser);
		reqnn("type", type);

		var isToken = TokenReader.class.isAssignableFrom(type);
		var supported = isToken ? parser instanceof TokenReadable : parser instanceof RecordReadable;
		if (! supported)
			throw ioex("Parser '%s' does not support the %s surface.", parser.getClass().getName(), isToken ? "token-reader" : "record-reader");

		var stream = response.getBodyStream();
		if (stream == null)
			throw new IOException("Response has no body to open a cursor over.");

		Object input = parser.isReaderParser() ? new InputStreamReader(stream, StandardCharsets.UTF_8) : stream;
		var cursor = isToken
			? ((TokenReadable) parser).readTokens(input)
			: ((RecordReadable) parser).readRecords(input);

		if (! type.isInstance(cursor))
			throw ioex("Parser '%s' produced cursor type '%s' which is not assignable to the declared type '%s'.", parser.getClass().getName(), cursor == null ? "null" : cursor.getClass().getName(), type.getName());

		return (T) cursor;
	}

	/**
	 * Opens a closeable, cancellable cursor over a <c>text/event-stream</c> response body.
	 *
	 * <p>
	 * Reads the live response body as UTF-8 and dispatches one {@link SseEvent} at a time via the returned
	 * {@link SseEventReader}. The stream is not buffered into memory &mdash; events are parsed incrementally as bytes
	 * arrive, which is required for a long-lived Streamable-HTTP channel (see {@code juneau-rest-client-mcp}).
	 *
	 * <p>
	 * Closing the returned reader first closes the parent {@link RestResponse} (transport-layer cancel / release),
	 * then closes the reader itself.  This ordering is what makes the cursor <i>cancellable</i>: callers can stop
	 * consuming an open SSE channel at any time by calling {@link SseEventReader#close()}, including from another
	 * thread, without waiting for the server to finish sending events.
	 *
	 * <p>
	 * Transport-specific release behavior varies: this API guarantees that both the response and reader are closed in
	 * the above order, but the exact connection-release mechanism is determined by the active transport.
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li>This cursor is not thread-safe, except for using {@link SseEventReader#close()} as a cancellation signal from another thread.
	 * 	<li>Mid-stream read failures are surfaced as {@link UncheckedIOException} from {@link SseEventReader#hasNext()} / {@link SseEventReader#next()} (per {@link SseEventReader} contract).
	 * 	<li>Iterating after close throws.
	 * </ul>
	 *
	 * @return A cursor over the live response body. Never <jk>null</jk>.
	 * @throws IOException If the response has no body to open a stream over.
	 */
	public SseEventReader asEventStream() throws IOException {
		var stream = response.getBodyStream();
		if (stream == null)
			throw ioex("Response has no body to open an event stream over.");
		return new ClosingSseEventReader(new InputStreamReader(stream, StandardCharsets.UTF_8), response);
	}

	/**
	 * An {@link SseEventReader} whose {@link #close()} also closes the parent {@link RestResponse}, so closing the
	 * cursor releases the underlying transport connection (cancellation) rather than merely stopping local reads.
	 */
	private static final class ClosingSseEventReader extends SseEventReader {

		private final RestResponse response;

		ClosingSseEventReader(Reader in, RestResponse response) {
			super(in);
			this.response = response;
		}

		@Override /* Overridden from SseEventReader */
		public void close() throws IOException {
			try {
				response.close();
			} finally {
				super.close();
			}
		}
	}
}
