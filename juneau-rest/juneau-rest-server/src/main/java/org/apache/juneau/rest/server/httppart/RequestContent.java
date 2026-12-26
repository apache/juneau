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
package org.apache.juneau.rest.server.httppart;

import static org.apache.juneau.commons.utils.IoUtils.*;
import static org.apache.juneau.commons.utils.Shorts.*;
import static org.apache.juneau.commons.utils.StringUtils.*;
import static org.apache.juneau.commons.utils.ThrowableUtils.*;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;

import org.apache.juneau.commons.http.*;
import org.apache.juneau.commons.httppart.*;
import org.apache.juneau.commons.io.*;
import org.apache.juneau.http.header.*;
import org.apache.juneau.http.response.*;
import org.apache.juneau.marshall.*;
import org.apache.juneau.marshall.collections.*;
import org.apache.juneau.marshall.encoders.*;
import org.apache.juneau.marshall.httppart.*;
import org.apache.juneau.marshall.marshaller.*;
import org.apache.juneau.marshall.parser.*;
import org.apache.juneau.rest.server.*;
import org.apache.juneau.rest.server.util.*;

import jakarta.servlet.*;

/**
 * Contains the content of the HTTP request.
 *
 * <p>
 * 	The {@link RequestContent} object is the API for accessing the content of an HTTP request.
 * 	It can be accessed by passing it as a parameter on your REST Java method:
 * </p>
 * <p class='bjava'>
 * 	<ja>@RestPost</ja>(...)
 * 	<jk>public</jk> Object myMethod(RequestContent <jv>content</jv>) {...}
 * </p>
 *
 * <h2 class='figure'>Example:</h2>
 * <p class='bjava'>
 * 	<ja>@RestPost</ja>(...)
 * 	<jk>public void</jk> doPost(RequestContent <jv>content</jv>) {
 * 		<jc>// Convert content to a linked list of Person objects.</jc>
 * 		List&lt;Person&gt; <jv>list</jv> = <jv>content</jv>.as(LinkedList.<jk>class</jk>, Person.<jk>class</jk>);
 * 		...
 * 	}
 * </p>
 *
 * <p>
 * 	Some important methods on this class are:
 * </p>
 * <ul class='javatree'>
 * 	<li class='jc'>{@link RequestContent}
 * 	<ul class='spaced-list'>
 * 		<li>Methods for accessing the raw contents of the request content:
 * 		<ul class='javatreec'>
 * 			<li class='jm'>{@link RequestContent#asBytes() asBytes()}
 * 			<li class='jm'>{@link RequestContent#asHex() asHex()}
 * 			<li class='jm'>{@link RequestContent#asSpacedHex() asSpacedHex()}
 * 			<li class='jm'>{@link RequestContent#asString() asString()}
 * 			<li class='jm'>{@link RequestContent#getInputStream() getInputStream()}
 * 			<li class='jm'>{@link RequestContent#getReader() getReader()}
 * 		</ul>
 * 		<li>Methods for parsing the contents of the request content:
 * 		<ul class='javatreec'>
 * 			<li class='jm'>{@link RequestContent#as(Class) as(Class)}
 * 			<li class='jm'>{@link RequestContent#as(Type, Type...) as(Type, Type...)}
 * 			<li class='jm'>{@link RequestContent#setSchema(HttpPartSchema) setSchema(HttpPartSchema)}
 * 		</ul>
 * 		<li>Other methods:
 * 		<ul class='javatreec'>
 * 			<li class='jm'>{@link RequestContent#cache() cache()}
 * 			<li class='jm'>{@link RequestContent#getParserMatch() getParserMatch()}
 * 		</ul>
 * 	</ul>
 * </ul>
 *
 * <h2 class='section'>See Also:</h2><ul>
 * 	<li class='link'><a class="doclink" href="https://juneau.apache.org/docs/topics/RestServerHttpParts">HTTP parts in REST servers</a>
 * </ul>
 */
@SuppressWarnings({
	"resource", // Resource management handled externally
	"unchecked" // Type erasure requires unchecked casts in content parsing
})
public class RequestContent {

	private byte[] content;
	private final RestRequest req;
	private EncoderSet encoders;
	private Encoder encoder;
	@SuppressWarnings({
		"java:S1450" // Field backs the public fluent parsers(ParserSet) setter; the value is set externally and consumed later in getParserMatch(), so it cannot be a local variable.
	})
	private ParserSet parsers;
	/** The default cap, in bytes, on the request content when no explicit limit has been set. */
	static final long DEFAULT_MAX_INPUT = 256L * 1024 * 1024;

	private long maxInput = DEFAULT_MAX_INPUT;
	private int contentLength;
	private MediaType mediaType;
	private Parser parser;
	private HttpPartSchema schema;

	/**
	 * Constructor.
	 *
	 * @param req The request creating this bean.
	 */
	public RequestContent(RestRequest req) {
		this.req = req;
	}

	/**
	 * Reads the input from the HTTP request parsed into a POJO.
	 *
	 * <p>
	 * The parser used is determined by the matching <c>Content-Type</c> header on the request.
	 *
	 * <p>
	 * If type is <jk>null</jk> or <code>Object.<jk>class</jk></code>, then the actual type will be determined
	 * automatically based on the following input:
	 * <table class='styled'>
	 * 	<caption>Input types and return types</caption>
	 * 	<tr><th>Type</th><th>JSON input</th><th>XML input</th><th>Return type</th></tr>
	 * 	<tr>
	 * 		<td>object</td>
	 * 		<td><js>"{...}"</js></td>
	 * 		<td><code><xt>&lt;object&gt;</xt>...<xt>&lt;/object&gt;</xt></code><br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'object'</xs><xt>&gt;</xt>...<xt>&lt;/x&gt;</xt></code></td>
	 * 		<td>{@link JsonMap}</td>
	 * 	</tr>
	 * 	<tr>
	 * 		<td>array</td>
	 * 		<td><js>"[...]"</js></td>
	 * 		<td><code><xt>&lt;array&gt;</xt>...<xt>&lt;/array&gt;</xt></code><br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'array'</xs><xt>&gt;</xt>...<xt>&lt;/x&gt;</xt></code></td>
	 * 		<td>{@link JsonList}</td>
	 * 	</tr>
	 * 	<tr>
	 * 		<td>string</td>
	 * 		<td><js>"'...'"</js></td>
	 * 		<td><code><xt>&lt;string&gt;</xt>...<xt>&lt;/string&gt;</xt></code><br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'string'</xs><xt>&gt;</xt>...<xt>&lt;/x&gt;</xt></code></td>
	 * 		<td>{@link String}</td>
	 * 	</tr>
	 * 	<tr>
	 * 		<td>number</td>
	 * 		<td><c>123</c></td>
	 * 		<td><code><xt>&lt;number&gt;</xt>123<xt>&lt;/number&gt;</xt></code><br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'number'</xs><xt>&gt;</xt>...<xt>&lt;/x&gt;</xt></code></td>
	 * 		<td>{@link Number}</td>
	 * 	</tr>
	 * 	<tr>
	 * 		<td>boolean</td>
	 * 		<td><jk>true</jk></td>
	 * 		<td><code><xt>&lt;boolean&gt;</xt>true<xt>&lt;/boolean&gt;</xt></code><br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'boolean'</xs><xt>&gt;</xt>...<xt>&lt;/x&gt;</xt></code></td>
	 * 		<td>{@link Boolean}</td>
	 * 	</tr>
	 * 	<tr>
	 * 		<td>null</td>
	 * 		<td><jk>null</jk> or blank</td>
	 * 		<td><code><xt>&lt;null/&gt;</xt></code> or blank<br><code><xt>&lt;x</xt> <xa>type</xa>=<xs>'null'</xs><xt>/&gt;</xt></code></td>
	 * 		<td><jk>null</jk></td>
	 * 	</tr>
	 * </table>
	 *
	 * <p>
	 * Refer to <a class="doclink" href="https://juneau.apache.org/docs/topics/PojoCategories">POJO Categories</a> for a complete definition of supported POJOs.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Parse into an integer.</jc>
	 * 	<jk>int</jk> <jv>content1</jv> = <jv>req</jv>.getContent().as(<jk>int</jk>.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into an int array.</jc>
	 * 	<jk>int</jk>[] <jv>content2</jv> = <jv>req</jv>.getContent().as(<jk>int</jk>[].<jk>class</jk>);
	 * 
	 * 	<jc>// Parse into a bean.</jc>
	 * 	MyBean <jv>content3</jv> = <jv>req</jv>.getContent().as(MyBean.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a linked-list of objects.</jc>
	 * 	List <jv>content4</jv> = <jv>req</jv>.getContent().as(LinkedList.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a map of object keys/values.</jc>
	 * 	Map <jv>content5</jv> = <jv>req</jv>.getContent().as(TreeMap.<jk>class</jk>);
	 * </p>
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		If {@code allowContentParam} init parameter is true, then first looks for {@code &content=xxx} in the URL query string.
	 * </ul>
	 *
	 * @param type
	 * 	The class type to instantiate.
	 * 	<br>Can be <jk>null</jk> or <code>Object.<jk>class</jk></code> to auto-detect the type based on the input.
	 * @param <T> The class type to instantiate.
	 * @return The input parsed to a POJO.
	 * @throws BadRequest Thrown if input could not be parsed or fails schema validation.
	 * @throws UnsupportedMediaType Thrown if the Content-Type header value is not supported by one of the parsers.
	 * @throws InternalServerError Thrown if an {@link IOException} occurs.
	 */
	public <T> T as(Class<T> type) throws BadRequest, UnsupportedMediaType, InternalServerError {
		return getInner(getClassMeta(type));
	}

	/**
	 * Reads the input from the HTTP request parsed into a POJO.
	 *
	 * <p>
	 * This is similar to {@link #as(Class)} but allows for complex collections of POJOs to be created.
	 *
	 * <h4 class='section'>Examples:</h4>
	 * <p class='bjava'>
	 * 	<jc>// Parse into a linked-list of strings.</jc>
	 * 	List&lt;String&gt; <jv>content1</jv> = <jv>req</jv>.getContent().as(LinkedList.<jk>class</jk>, String.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a linked-list of linked-lists of strings.</jc>
	 * 	List&lt;List&lt;String&gt;&gt; <jv>content2</jv> = <jv>req</jv>.getContent().as(LinkedList.<jk>class</jk>, LinkedList.<jk>class</jk>, String.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a map of string keys/values.</jc>
	 * 	Map&lt;String,String&gt; <jv>content3</jv> = <jv>req</jv>.getContent().as(TreeMap.<jk>class</jk>, String.<jk>class</jk>, String.<jk>class</jk>);
	 *
	 * 	<jc>// Parse into a map containing string keys and values of lists containing beans.</jc>
	 * 	Map&lt;String,List&lt;MyBean&gt;&gt; <jv>content4</jv> = <jv>req</jv>.getContent().as(TreeMap.<jk>class</jk>, String.<jk>class</jk>, List.<jk>class</jk>, MyBean.<jk>class</jk>);
	 * </p>
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		<c>Collections</c> must be followed by zero or one parameter representing the value type.
	 * 	<li class='note'>
	 * 		<c>Maps</c> must be followed by zero or two parameters representing the key and value types.
	 * 	<li class='note'>
	 * 		If {@code allowContentParam} init parameter is true, then first looks for {@code &content=xxx} in the URL query string.
	 * </ul>
	 *
	 * @param type
	 * 	The type of object to create.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * @param args
	 * 	The type arguments of the class if it's a collection or map.
	 * 	<br>Can be any of the following: {@link ClassMeta}, {@link Class}, {@link ParameterizedType}, {@link GenericArrayType}
	 * 	<br>Ignored if the main type is not a map or collection.
	 * @param <T> The class type to instantiate.
	 * @return The input parsed to a POJO.
	 * @throws BadRequest Thrown if input could not be parsed or fails schema validation.
	 * @throws UnsupportedMediaType Thrown if the Content-Type header value is not supported by one of the parsers.
	 * @throws InternalServerError Thrown if an {@link IOException} occurs.
	 */
	public <T> T as(Type type, Type...args) throws BadRequest, UnsupportedMediaType, InternalServerError {
		return getInner(this.<T>getClassMeta(type, args));
	}

	/**
	 * Returns the HTTP content as a byte array.
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		If {@code allowContentParam} init parameter is true, then first looks for {@code &content=xxx} in the URL query string.
	 * </ul>
	 *
	 * @return The incoming input from the connection as a byte array.
	 * @throws IOException If a problem occurred trying to read from the reader.
	 */
	public byte[] asBytes() throws IOException {
		cache();
		return content;
	}

	/**
	 * Returns the HTTP content content as a simple hexadecimal character string.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bcode'>
	 * 	0123456789ABCDEF
	 * </p>
	 *
	 * @return The incoming input from the connection as a plain string.
	 * @throws IOException If a problem occurred trying to read from the reader.
	 */
	public String asHex() throws IOException {
		cache();
		return toHex(content);
	}

	/**
	 * Returns the HTTP content content as a simple space-delimited hexadecimal character string.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bcode'>
	 * 	01 23 45 67 89 AB CD EF
	 * </p>
	 *
	 * @return The incoming input from the connection as a plain string.
	 * @throws IOException If a problem occurred trying to read from the reader.
	 */
	public String asSpacedHex() throws IOException {
		cache();
		return toSpacedHex(content);
	}

	/**
	 * Returns the HTTP content content as a plain string.
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		If {@code allowContentParam} init parameter is true, then first looks for {@code &content=xxx} in the URL query string.
	 * </ul>
	 *
	 * @return The incoming input from the connection as a plain string.
	 * @throws IOException If a problem occurred trying to read from the reader.
	 */
	public String asString() throws IOException {
		cache();
		return new String(content, UTF8);
	}

	/**
	 * Caches the content in memory for reuse.
	 *
	 * @return This object.
	 * @throws IOException If error occurs while reading stream.
	 */
	public RequestContent cache() throws IOException {
		if (content == null)
			content = readBytes(getInputStream());
		return this;
	}

	/**
	 * Sets the contents of this content.
	 *
	 * @param value The new value for this setting.
	 * @return This object.
	 */
	public RequestContent content(byte[] value) {
		content = value;
		return this;
	}

	/**
	 * Sets the encoders to use for decoding this content.
	 *
	 * @param value The new value for this setting.
	 * @return This object.
	 */
	public RequestContent encoders(EncoderSet value) {
		encoders = value;
		return this;
	}

	/**
	 * Returns the content length of the content.
	 *
	 * @return The content length of the content in bytes.
	 */
	public int getContentLength() { return contentLength == 0 ? req.getHttpServletRequest().getContentLength() : contentLength; }

	/**
	 * Returns <jk>true</jk> if the request carries a body.
	 *
	 * <p>
	 * A request has no body when its declared content length is <c>0</c>, or when the content length is unknown
	 * (negative) and there is no <c>Transfer-Encoding</c> header.
	 * Otherwise a body is present.
	 *
	 * <p>
	 * This method only inspects request headers; it does not read the body and does not affect the behavior of
	 * {@link #as(Class)} for empty bodies.
	 *
	 * <h4 class='section'>Example:</h4>
	 * <p class='bjava'>
	 * 	<jk>if</jk> (<jv>content</jv>.hasContent())
	 * 		<jv>params</jv> = <jv>content</jv>.as(JsonMap.<jk>class</jk>);
	 * </p>
	 *
	 * @return <jk>true</jk> if the request carries a body.
	 */
	public boolean hasContent() {
		var r = req.getHttpServletRequest();
		return hasContent(r.getContentLengthLong(), r.getHeader("Transfer-Encoding") != null);
	}

	/**
	 * Applies the body-presence rule used by {@link #hasContent()}.
	 *
	 * <p>
	 * Package-private so the rule can be exercised directly in unit tests independent of a live servlet request.
	 *
	 * @param contentLength The declared content length, or a negative value if unknown.
	 * @param hasTransferEncoding Whether the request has a <c>Transfer-Encoding</c> header.
	 * @return <jk>true</jk> if a body is present.
	 */
	static boolean hasContent(long contentLength, boolean hasTransferEncoding) {
		if (contentLength == 0)
			return false;
		return contentLength > 0 || hasTransferEncoding;
	}

	/**
	 * Returns the HTTP content content as an {@link InputStream}.
	 *
	 * @return The negotiated input stream.
	 * @throws IOException If any error occurred while trying to get the input stream or wrap it in the GZIP wrapper.
	 */
	public ServletInputStream getInputStream() throws IOException {

		if (nn(content))
			return new BoundedServletInputStream(content);

		var enc = getEncoder();

		var is = req.getHttpServletRequest().getInputStream();

		var limit = effectiveLimit(maxInput);

		if (enc == null)
			return new BoundedServletInputStream(is, limit);

		return new BoundedServletInputStream(enc.getInputStream(is), limit);
	}

	/**
	 * Returns the parser and media type matching the request <c>Content-Type</c> header.
	 *
	 * @return
	 * 	The parser matching the request <c>Content-Type</c> header, or {@link Optional#empty()} if no matching parser was
	 * 	found.
	 * 	Includes the matching media type.
	 */
	public Optional<ParserMatch> getParserMatch() {
		if (nn(mediaType) && nn(parser))
			return o(new ParserMatch(mediaType, parser));
		var mt = getMediaType();
		return o(mt).flatMap(parsers::getParserMatch);
	}

	/**
	 * Returns the HTTP content content as a {@link Reader}.
	 *
	 * <h4 class='section'>Notes:</h4><ul>
	 * 	<li class='note'>
	 * 		If {@code allowContentParam} init parameter is true, then first looks for {@code &content=xxx} in the URL query string.
	 * 	<li class='note'>
	 * 		Automatically handles GZipped input streams.
	 * 	<li class='note'>
	 * 		The initial buffer is sized off the request's declared {@code Content-Length}, but never past the
	 * 		effective {@code @Rest(maxInput)} ceiling &mdash; a client can send whatever length it likes in that
	 * 		header, regardless of how much (or little) content actually follows.
	 * </ul>
	 *
	 * @return The content contents as a reader.
	 * @throws IOException Thrown by underlying stream.
	 */
	public BufferedReader getReader() throws IOException {
		var r = getUnbufferedReader();
		if (r instanceof BufferedReader r2)
			return r2;
		int len = req.getHttpServletRequest().getContentLength();
		return new BufferedReader(r, computeReaderBufferSize(len, maxInput));
	}

	/**
	 * Computes the initial char-buffer size for {@link #getReader()}.
	 *
	 * <p>
	 * Package-private (rather than folded directly into {@link #getReader()}) so the sizing decision can be
	 * exercised directly in unit tests independent of a live servlet request.
	 *
	 * @param declaredContentLength The request's declared {@code Content-Length}, as returned by
	 * 	{@code HttpServletRequest.getContentLength()}. May be {@code <= 0} if absent/unparsable.
	 * @param maxInput The effective {@code @Rest(maxInput)} ceiling in bytes. Values {@code <= 0} are
	 * 	treated as "no additional ceiling beyond {@code Integer.MAX_VALUE}".
	 * @return The buffer size to use, at least the historical {@code 8192}-byte default and never past
	 * 	{@code min(maxInput, Integer.MAX_VALUE)}.
	 */
	static int computeReaderBufferSize(int declaredContentLength, long maxInput) {
		long ceiling = maxInput > 0 ? maxInput : Integer.MAX_VALUE;
		long buffSize = declaredContentLength <= 0 ? 8192 : Math.min(Math.max(declaredContentLength, 8192), ceiling);
		return (int)Math.min(buffSize, Integer.MAX_VALUE);
	}

	/**
	 * Resolves the byte limit applied to the content stream.
	 *
	 * @param maxInput The configured max input.  A value of <c>0</c> or less means unlimited.
	 * @return The limit to enforce.
	 */
	static long effectiveLimit(long maxInput) {
		return maxInput > 0 ? maxInput : Long.MAX_VALUE;
	}

	/**
	 * Sets the max input value for this content.
	 *
	 * @param value The new value for this setting.  A value of <c>0</c> or less means unlimited.  The default is 256 MiB.
	 * @return This object.
	 */
	public RequestContent maxInput(long value) {
		maxInput = value;
		return this;
	}

	/**
	 * Sets the media type of this content.
	 *
	 * @param value The new value for this setting.
	 * @return This object.
	 */
	public RequestContent mediaType(MediaType value) {
		mediaType = value;
		return this;
	}

	/**
	 * Sets the parser to use for this content.
	 *
	 * @param value The new value for this setting.
	 * @return This object.
	 */
	public RequestContent parser(Parser value) {
		parser = value;
		return this;
	}

	/**
	 * Sets the parsers to use for parsing this content.
	 *
	 * @param value The new value for this setting.
	 * @return This object.
	 */
	public RequestContent parsers(ParserSet value) {
		parsers = value;
		return this;
	}

	/**
	 * Sets the schema for this content.
	 *
	 * @param schema The new schema for this content.
	 * @return This object.
	 */
	public RequestContent setSchema(HttpPartSchema schema) {
		this.schema = schema;
		return this;
	}

	private <T> ClassMeta<T> getClassMeta(Class<T> type) {
		return req.getMarshallingSession().getClassMeta(type);
	}

	private <T> ClassMeta<T> getClassMeta(Type type, Type...args) {
		return req.getMarshallingSession().getClassMeta(type, args);
	}

	private Encoder getEncoder() throws UnsupportedMediaType {
		if (encoder == null) {
			var ce = req.getHeaderParam("content-encoding").orElse(null);
			if (ine(ce)) {
				ce = ce.trim();
				encoder = encoders.getEncoder(ce);
				if (encoder == null)
					throw new UnsupportedMediaType("Unsupported encoding in request header 'Content-Encoding': '%s'\n\tSupported codings: %s",
						req.getHeaderParam("content-encoding").orElse(null), Json5.of(encoders.getSupportedEncodings()));
			}

			if (nn(encoder))
				contentLength = -1;
		}
		// Note that if this is the identity encoder, we want to return null
		// so that we don't needlessly wrap the input stream.
		if (encoder == IdentityEncoder.INSTANCE)
			return null;
		return encoder;
	}

	private <T> T getInner(ClassMeta<T> cm) throws BadRequest, UnsupportedMediaType, InternalServerError {
		try {
			return parse(cm);
		} catch (UnsupportedMediaType e) {
			throw e;
		} catch (SchemaValidationException e) {
			throw new BadRequest("Validation failed on request content. " + localizedMessage(e));
		} catch (ParseException e) {
			throw new BadRequest(e, "Could not convert request content content to class type '%s'.", cm);
		} catch (IOException e) {
			throw new InternalServerError(e, "I/O exception occurred while parsing request content.");
		} catch (Exception e) {
			throw new InternalServerError(e, "Exception occurred while parsing request content.");
		}
	}

	private MediaType getMediaType() {
		if (nn(mediaType))
			return mediaType;
		var ct = req.getHeader(ContentType.class);
		if (! ct.isPresent() && nn(content))
			return MediaType.UON;
		return ct.isPresent() ? ct.get().asMediaType().orElse(null) : null;
	}

	/* Workhorse method */
	@SuppressWarnings({
		"java:S3776" // Cognitive complexity acceptable for content parsing/schema validation
	})
	private <T> T parse(ClassMeta<T> cm) throws SchemaValidationException, ParseException, UnsupportedMediaType, IOException {

		if (cm.isReader())
			return (T)getReader();

		if (cm.isInputStream())
			return (T)getInputStream();

		var timeZone = req.getTimeZone();
		var locale = req.getLocale();
		var pm = getParserMatch().orElse(null);

		if (schema == null)
			schema = HttpPartSchema.DEFAULT;

		if (nn(pm)) {
			var p = pm.getParser();
			var mediaType2 = pm.getMediaType();
			// @formatter:off
			var session = p
				.createSession()
				.properties(req.getParserSessionPropertyMap())
				.javaMethod(req.getOpContext().getJavaMethod())
				.locale(locale)
				.timeZone(timeZone.orElse(null))
				.mediaType(mediaType2)
				.apply(ReaderParser.Builder.class, x -> x.streamCharset(req.getCharset()))
				.schema(schema)
				.debug(req.isDebugMarshalling() ? true : null)
				.build();
			// @formatter:on

			try (Closeable in = session.isReaderParser() ? getUnbufferedReader() : getInputStream()) {
				var o = session.read(in, cm);
				drainQuietly(in);
				if (nn(schema))
					schema.validateOutput(o);
				return o;
			}
		}

		if (cm.hasReaderMutater())
			return convertUnparsed(getReader(), cm);

		if (cm.hasInputStreamMutater())
			return convertUnparsed(getInputStream(), cm);

		var mt = getMediaType();

		if ((isEmpty(s(mt)) || mt.toString().startsWith("text/plain")) && cm.hasStringMutater())
			return cm.basicConverter().to(asString(), cm.inner());

		throw unsupportedMediaType(null);
	}

	// Converts the unparsed content using the type's own Reader/InputStream constructor or factory method.
	//
	// When the request named a Content-Type that matched no parser, a conversion failure means the content was in a
	// media type nobody here understands (for example JSON5 into the strict-JSON JsonMap(Reader) constructor), so it is
	// reported as 415 rather than as a 500.  Without a Content-Type the failure propagates as before.
	private <T> T convertUnparsed(Object in, ClassMeta<T> cm) throws UnsupportedMediaType {
		try {
			return cm.basicConverter().to(in, cm.inner());
		} catch (RuntimeException e) {
			if (isEmpty(s(req.getHeader(ContentType.class).flatMap(ContentType::asMediaType).orElse(null))))
				throw e;
			throw unsupportedMediaType(e);
		}
	}

	private UnsupportedMediaType unsupportedMediaType(Throwable cause) {
		var ct = req.getHeader(ContentType.class);
		return new UnsupportedMediaType(cause, "Unsupported media-type in request header 'Content-Type': '%s'\n\tSupported media-types: %s",
			ct.isPresent() ? ct.get().asMediaType().orElse(null) : "not-specified", Json5.of(req.getOpContext().getParsers().getSupportedMediaTypes()));
	}

	// Reads and discards whatever remains of the request entity after a parser has returned.
	//
	// A parser stops as soon as the top-level value is complete, leaving the end of the entity unread: for a
	// Transfer-Encoding: chunked request, at least the zero-length terminating chunk whenever the client flushes it
	// separately from the content.  If that is still unread when the response completes, the container finds
	// unconsumed request content and aborts the connection.  By then the response is usually committed, so no
	// Connection: close can be added, and a client reusing the pooled keep-alive connection fails its next request
	// with an immediate EOF.  Draining here (blocking until end-of-stream) keeps the connection reusable.
	//
	// Best effort: the stream is still bounded by @Rest(maxInput), and any failure (limit exceeded, client gone)
	// just falls back to the container's own unconsumed-content handling.
	/**
	 * Same as {@link #getReader()}, but doesn't encapsulate the result in a {@link BufferedReader};
	 *
	 * @return An unbuffered reader.
	 * @throws IOException Thrown by underlying stream.
	 */
	protected Reader getUnbufferedReader() throws IOException {
		if (nn(content))
			return new CharSequenceReader(new String(content, UTF8));
		return new InputStreamReader(getInputStream(), req.getCharset());
	}

	boolean isLoaded() { return nn(content); }
}
